/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "peaks.hpp"
#include "booth-lists.hpp"
#include "cutter-engine.hpp"

#include <QCryptographicHash>
#include <QDateTime>
#include <QDir>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonObject>
#include <QProcess>
#include <QSaveFile>
#include <QtEndian>

#include <algorithm>

#ifdef Q_OS_WIN
#include <windows.h>
#else
#include <unistd.h>
#endif

namespace {
const QByteArray kMagic = QByteArrayLiteral("OBSDPK1\n");
constexpr int kSumBytes = 16; /* MD5: a file cut short or written over is noticed */

struct Kept {
	QString path;
	qint64 a, b;
};

/* what is kept of this recording, by the ranges in the names */
QList<Kept> keptOf(const QString &key)
{
	QList<Kept> out;
	const QDir dir(Peaks::folder());
	for (const QString &name : dir.entryList({key + "_*.pk"}, QDir::Files)) {
		const QStringList p = name.chopped(3).split('_');
		if (p.size() == 3)
			out << Kept{dir.filePath(name), p[1].toLongLong(), p[2].toLongLong()};
	}
	return out;
}
} // namespace

namespace Peaks {
QString folder()
{
	return QDir(BoothFiles::root()).filePath("cutter/peaks");
}

QString key(const QString &recording)
{
	const QFileInfo fi(recording);
	if (recording.isEmpty() || !fi.isFile())
		return {};
	const QString what = fi.absoluteFilePath() + '|' + QString::number(fi.size()) + '|' +
			     QString::number(fi.lastModified().toMSecsSinceEpoch());
	return QString::fromLatin1(QCryptographicHash::hash(what.toUtf8(), QCryptographicHash::Sha1).toHex());
}

bool load(const QString &key, qint64 a, qint64 b, Outline *out)
{
	if (key.isEmpty())
		return false;
	for (const Kept &k : keptOf(key)) {
		if (k.a > a || k.b < b)
			continue;
		QFile f(k.path);
		if (!f.open(QIODevice::ReadOnly))
			continue;
		const QByteArray all = f.readAll();
		f.close();
		const qsizetype n = all.size() - kMagic.size() - kSumBytes;
		const QByteArray data = n > 0 ? all.mid(kMagic.size(), n) : QByteArray();
		if (n <= 0 || n % 2 || !all.startsWith(kMagic) ||
		    all.right(kSumBytes) != QCryptographicHash::hash(data, QCryptographicHash::Md5)) {
			QFile::remove(k.path); /* our own file, damaged: it is made again */
			continue;
		}
		const qsizetype from = (a - k.a) / kPeakMs;
		qsizetype count = n / 2 - from;
		if (b != kWhole)
			count = std::min<qsizetype>(count, (b - a) / kPeakMs);
		if (count <= 0)
			continue;
		out->startMs = a;
		out->peaks.resize(count);
		for (qsizetype i = 0; i < count; i++)
			out->peaks[i] = qFromLittleEndian<quint16>(data.constData() + (from + i) * 2) / 32768.f;
		out->quietFor = -1;
		return true;
	}
	return false;
}

void save(const QString &key, qint64 b, const Outline &o, qint64 limit)
{
	if (key.isEmpty() || o.peaks.isEmpty() || !QDir().mkpath(folder()))
		return;
	QByteArray data(o.peaks.size() * 2, Qt::Uninitialized);
	for (qsizetype i = 0; i < o.peaks.size(); i++)
		qToLittleEndian<quint16>(quint16(qRound(o.peaks[i] * 32768.f)), data.data() + i * 2);
	const QString path = QDir(folder()).filePath(QString("%1_%2_%3.pk").arg(key).arg(o.startMs).arg(b));
	QSaveFile f(path);
	if (!f.open(QIODevice::WriteOnly))
		return;
	f.write(kMagic);
	f.write(data);
	f.write(QCryptographicHash::hash(data, QCryptographicHash::Md5));
	if (!f.commit())
		return;
	for (const Kept &k : keptOf(key)) /* what the new one holds as well */
		if (k.path != path && k.a >= o.startMs && k.b <= b)
			QFile::remove(k.path);
	trim(limit);
}

void trim(qint64 limit)
{
	const QDir dir(folder());
	const QFileInfoList files = dir.entryInfoList({"*.pk"}, QDir::Files, QDir::Time | QDir::Reversed);
	qint64 total = 0;
	for (const QFileInfo &fi : files)
		total += fi.size();
	for (const QFileInfo &fi : files) {
		if (total <= limit)
			break;
		if (QFile::remove(fi.filePath()))
			total -= fi.size();
	}
}
} // namespace Peaks

PeakMaker::PeakMaker(CutterEngine *e, QObject *parent) : QObject(parent), engine(e) {}

PeakMaker::~PeakMaker()
{
	stop();
}

bool PeakMaker::busy() const
{
	return !proc.isNull();
}

void PeakMaker::stop()
{
	if (!proc)
		return;
	proc->disconnect(this);
	proc->kill();
	proc->waitForFinished(2000);
	delete proc;
}

void PeakMaker::tick()
{
	/* the service and the videos come first: a half-made one is dropped and made later */
	if (engine->busy() || engine->serviceLive()) {
		stop();
		return;
	}
	if (proc)
		return;
	const QDir lists(BoothFiles::lists());
	/* a recording's name starts with its date: the newest first, and not the whole year */
	const QStringList names = lists.entryList({"*.json"}, QDir::Files, QDir::Name | QDir::Reversed);
	for (const QString &name : names.mid(0, 20)) {
		const QJsonObject list = BoothFiles::readJson(lists.filePath(name));
		if (list.value("clips").toArray().isEmpty())
			continue;
		const QString recording = engine->locate(list.value("path").toString());
		const QString key = Peaks::key(recording);
		if (key.isEmpty() || tried.contains(key))
			continue;
		/* still being written: once it has stood a while */
		if (QFileInfo(recording).lastModified().msecsTo(QDateTime::currentDateTime()) < 30000)
			continue;
		Outline there;
		if (Peaks::load(key, 0, Peaks::kWhole, &there)) {
			tried.insert(key);
			continue;
		}
		making = key;
		outline = Outline();
		carry = 0;
		carryPeak = 0;
		proc = new QProcess(this);
#ifdef Q_OS_WIN
		proc->setCreateProcessArgumentsModifier(
			[](QProcess::CreateProcessArguments *a) { a->flags |= IDLE_PRIORITY_CLASS; });
#else
		proc->setChildProcessModifier([] { (void)!nice(19); });
#endif
		connect(proc.data(), &QProcess::readyReadStandardOutput, this, [this] {
			outline.addPcm(proc->read(proc->bytesAvailable() & ~qint64(1)), 8000, &carry, &carryPeak);
		});
		connect(proc.data(), &QProcess::errorOccurred, this, [this](QProcess::ProcessError error) {
			if (error != QProcess::FailedToStart || !proc)
				return;
			proc->deleteLater();
			proc = nullptr;
			tried.insert(making); /* not again every 2 seconds */
		});
		connect(proc.data(), &QProcess::finished, this, [this, recording](int code, QProcess::ExitStatus how) {
			proc->deleteLater();
			proc = nullptr;
			tried.insert(making);
			if (code == 0 && how == QProcess::NormalExit && Peaks::key(recording) == making)
				Peaks::save(making, Peaks::kWhole, outline);
			outline = Outline();
		});
		proc->start(engine->ffmpeg, {"-hide_banner", "-loglevel", "error", "-threads", "1", "-i", recording,
					     "-vn", "-ac", "1", "-ar", "8000", "-f", "s16le", "-"});
		return;
	}
}
