/*
Clip Cutter (OBS Director)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "cutter-engine.hpp"

#include "booth-backup.hpp"
#include "booth-lists.hpp"

#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonDocument>
#include <QLockFile>
#include <QRegularExpression>
#include <QStandardPaths>
#include <QStorageInfo>
#include <QUuid>

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdio>
#include <filesystem>
#include <iterator>
#include <memory>

#ifdef Q_OS_WIN
#define NOMINMAX
#include <windows.h>
#endif

namespace {
qint64 now()
{
	return QDateTime::currentMSecsSinceEpoch();
}
QString num(double v)
{
	return QString::number(v, 'f', 3);
}
/* for the name of a file one run of ffmpeg writes */
QString token()
{
	return QUuid::createUuid().toString(QUuid::Id128).left(8);
}
bool noSpace(const QString &err)
{
	return err.contains("No space left") || err.contains("not enough space", Qt::CaseInsensitive);
}

/* ---- words for what went wrong ---- */

/* a place in a recording, 01:20:15 */
QString at(double sec)
{
	return BoothLists::hms(qint64(sec * 1000));
}
/* where a gap is over: up to the next second, but not for a few frames' worth */
QString upTo(double sec)
{
	return at(std::ceil(sec - 0.15));
}
/* a length, 0:45 */
QString lengthOf(double sec)
{
	const qint64 s = qRound64(sec);
	if (s >= 3600)
		return QString("%1:%2:%3")
			.arg(s / 3600)
			.arg(s / 60 % 60, 2, 10, QChar('0'))
			.arg(s % 60, 2, 10, QChar('0'));
	return QString("%1:%2").arg(s / 60).arg(s % 60, 2, 10, QChar('0'));
}
QString gigabytes(double tenths)
{
	return QString::number(std::max(1.0, tenths) / 10.0, 'f', 1) + " GB";
}
/* what a video needs, rounded up, and what is free, rounded down */
QString needed(qint64 bytes)
{
	return gigabytes(std::ceil(bytes * 10.0 / (1LL << 30)));
}
QString freeWords(qint64 bytes)
{
	return bytes < (1LL << 30) / 10 ? QString("less than 0.1 GB")
					: gigabytes(std::floor(bytes * 10.0 / (1LL << 30)));
}
/* a file's or folder's own name, short enough for a sentence */
QString shortName(const QString &path)
{
	QString name = QFileInfo(QDir::cleanPath(path)).fileName();
	if (name.isEmpty())
		name = path.left(2);
	return name.size() > 60 ? name.left(57) + "…" : name;
}
/* "E:" of a path on a Windows drive, else empty */
QString driveOf(const QString &path)
{
	return path.size() > 1 && path[1] == ':' && path[0].isLetter() ? path.left(2).toUpper() : QString();
}

/* ---- real checks on files ---- */

enum class Trouble { None, NotAllowed, InUse, Other };

/* why [path] can't be opened for reading */
Trouble openTrouble(const QString &path)
{
#ifdef Q_OS_WIN
	/* untested: Windows only */
	const std::wstring name = QDir::toNativeSeparators(path).toStdWString();
	HANDLE h = CreateFileW(name.c_str(), GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
			       nullptr, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
	if (h != INVALID_HANDLE_VALUE) {
		CloseHandle(h);
		return Trouble::None;
	}
	const DWORD e = GetLastError();
	if (e == ERROR_SHARING_VIOLATION || e == ERROR_LOCK_VIOLATION)
		return Trouble::InUse;
	return e == ERROR_ACCESS_DENIED ? Trouble::NotAllowed : Trouble::Other;
#else
	if (FILE *f = std::fopen(QFile::encodeName(path).constData(), "rb")) {
		std::fclose(f);
		return Trouble::None;
	}
	return errno == EACCES || errno == EPERM ? Trouble::NotAllowed : Trouble::Other;
#endif
}

/* whether some program is writing [path] now */
bool beingWritten(const QString &path)
{
#ifdef Q_OS_WIN
	/* untested: Windows only. Opening it while refusing other writers fails while one has it */
	const std::wstring name = QDir::toNativeSeparators(path).toStdWString();
	HANDLE h = CreateFileW(name.c_str(), GENERIC_READ, FILE_SHARE_READ, nullptr, OPEN_EXISTING,
			       FILE_ATTRIBUTE_NORMAL, nullptr);
	if (h == INVALID_HANDLE_VALUE)
		return GetLastError() == ERROR_SHARING_VIOLATION;
	CloseHandle(h);
	return false;
#else
	return QFileInfo(path).lastModified().msecsTo(QDateTime::currentDateTime()) < 30000;
#endif
}

/* errno of making a file in [folder], 0 if it could be */
int writeError(const QString &folder)
{
	const QString path = QDir(folder).filePath("obs-director-" + token() + ".tmp");
#ifdef Q_OS_WIN
	/* untested: Windows only */
	const std::wstring name = QDir::toNativeSeparators(path).toStdWString();
	HANDLE h = CreateFileW(name.c_str(), GENERIC_WRITE, 0, nullptr, CREATE_NEW,
			       FILE_ATTRIBUTE_NORMAL | FILE_FLAG_DELETE_ON_CLOSE, nullptr);
	if (h != INVALID_HANDLE_VALUE) {
		CloseHandle(h);
		return 0;
	}
	const DWORD e = GetLastError();
	if (e == ERROR_ACCESS_DENIED)
		return EACCES;
	if (e == ERROR_WRITE_PROTECT)
		return EROFS;
	return e == ERROR_DISK_FULL ? ENOSPC : EIO;
#else
	FILE *f = std::fopen(QFile::encodeName(path).constData(), "wb");
	if (!f)
		return errno ? errno : EIO;
	std::fclose(f);
	QFile::remove(path);
	return 0;
#endif
}

/* an mp4 or mov has its index ("moov") written when the recording is finished */
bool hasIndex(const QString &path)
{
	QFile f(path);
	if (!f.open(QIODevice::ReadOnly))
		return false;
	for (qint64 pos = 0; pos + 8 <= f.size();) {
		if (!f.seek(pos))
			break;
		const QByteArray head = f.read(16);
		if (head.size() < 8)
			break;
		const auto number = [&head](int from, int bytes) {
			quint64 v = 0;
			for (int i = from; i < from + bytes; i++)
				v = v << 8 | quint8(head[i]);
			return v;
		};
		quint64 size = number(0, 4);
		if (head.mid(4, 4) == "moov")
			return true;
		if (size == 1 && head.size() == 16)
			size = number(8, 8);
		if (size < 8 || size > quint64(f.size()))
			break;
		pos += qint64(size);
	}
	return false;
}

/* the stretches of [from, to] that [have] (sorted by start) leaves out for more than a second */
QList<QPair<double, double>> gapsIn(const QList<QPair<double, double>> &have, double from, double to)
{
	QList<QPair<double, double>> gaps;
	double reached = from;
	for (const auto &h : have) {
		if (h.first - reached > 1.0 && reached < to)
			gaps.append({reached, std::min(h.first, to)});
		reached = std::max(reached, h.second);
	}
	if (to - reached > 1.0)
		gaps.append({reached, to});
	return gaps;
}
bool overlap(const QPair<double, double> &a, const QPair<double, double> &b)
{
	return a.first < b.second && b.first < a.second;
}

/* where packets are, sorted, touching ones joined */
using Spans = QList<QPair<double, double>>;
/* a piece whose last picture and sound end this close to its end, in seconds, is whole */
constexpr double kEndSlack = 0.1;
Spans joinedUp(Spans spans, double near_enough = 0.1)
{
	std::sort(spans.begin(), spans.end());
	Spans out;
	for (const auto &s : spans) {
		if (!out.isEmpty() && s.first <= out.last().second + near_enough)
			out.last().second = std::max(out.last().second, s.second);
		else
			out.append(s);
	}
	return out;
}
/* a hole in the sound: more than rounded times, less than one missing frame */
constexpr double kSoundHole = 0.015;
/* what of [spans] lies in [from, to] */
Spans within(const Spans &spans, double from, double to)
{
	Spans out;
	for (const auto &s : spans)
		if (std::min(s.second, to) > std::max(s.first, from))
			out.append({std::max(s.first, from), std::min(s.second, to)});
	return out;
}
double total(const Spans &spans)
{
	double sum = 0;
	for (const auto &s : spans)
		sum += s.second - s.first;
	return sum;
}
QString timesOf(const QString &piece)
{
	return piece.chopped(4) + ".times";
}

} // namespace

/* the packets the source had where a piece was cut: the second output of that very run (framecrc:
 * "stream, dts, pts, duration, ..." from the piece's start, before it for the frames a fast copy
 * leads in with). Read a slice at a time, so a long clip's list doesn't hold the window */
struct PacketList {
	double start = 0, len = 0;
	qint64 pos = 0, had = 0; /* read so far; the recording's size at the cut */
	QHash<int, double> base;
	QHash<int, bool> video;
	QList<QPair<double, double>> picture, sound; /* joined as they come */
	double heard = -1e9;                         /* where the sound has got to */
	bool soundHole = false;                      /* also in what a fast copy leads in with */

	/* 1: more to read; 0: all read; -1: there is no list */
	int read(const QString &file)
	{
		QFile f(file);
		if (!f.open(QIODevice::ReadOnly) || !f.seek(pos))
			return -1;
		for (int i = 0; i < 4000 && !f.atEnd(); i++)
			line(f.readLine().trimmed());
		pos = f.pos();
		if (!f.atEnd())
			return 1;
		picture = joinedUp(picture);
		sound = joinedUp(sound, kSoundHole);
		return 0;
	}
	void line(const QByteArray &line)
	{
		if (line.startsWith('#')) {
			if (line.startsWith("#had "))
				had = line.mid(5).toLongLong();
			const QList<QByteArray> w = line.split(' ');
			if (w.size() < 3)
				return;
			const int stream = w[1].chopped(1).toInt();
			if (w[0] == "#tb")
				base[stream] = w[2].split('/').value(0).toDouble() /
					       std::max(1.0, w[2].split('/').value(1).toDouble());
			else if (w[0] == "#media_type")
				video[stream] = w[2] == "video";
			return;
		}
		const QList<QByteArray> w = line.split(',');
		if (w.size() < 4)
			return;
		const int stream = w[0].toInt();
		const double t = w[2].trimmed().toDouble() * base.value(stream);
		const double d = w[3].trimmed().toDouble() * base.value(stream);
		if (t >= len - 0.001)
			return;
		const bool seen = video.value(stream);
		if (!seen) {
			soundHole |= heard > -1e8 && t - heard > kSoundHole;
			heard = t + d;
		}
		if (t + d <= 0)
			return;
		auto &spans = seen ? picture : sound;
		spans.append({start + std::max(0.0, t), start + std::min(len, t + d)});
		/* pictures aren't stored in the order they are shown: joined now and then */
		if (spans.size() >= 512)
			spans = joinedUp(spans, seen ? 0.1 : kSoundHole);
	}
};

namespace {
} // namespace

void endWithApp(QProcess *p)
{
#ifdef Q_OS_WIN
	/* one group for this app's life: Windows ends what is in it when the last handle to it
	 * closes, which is when this app is gone */
	static const HANDLE group = [] {
		HANDLE g = CreateJobObjectW(nullptr, nullptr);
		if (g) {
			JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits{};
			limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
			SetInformationJobObject(g, JobObjectExtendedLimitInformation, &limits, sizeof(limits));
		}
		return g;
	}();
	QObject::connect(p, &QProcess::started, p, [p] {
		HANDLE h = OpenProcess(PROCESS_SET_QUOTA | PROCESS_TERMINATE, FALSE, DWORD(p->processId()));
		if (h) {
			AssignProcessToJobObject(group, h);
			CloseHandle(h);
		}
	});
#else
	(void)p;
#endif
}

/* ---------------- settings ---------------- */

QString CutterSettings::path()
{
	return BoothFiles::settingsFile();
}

CutterSettings CutterSettings::load()
{
	const QJsonObject o = BoothFiles::readJson(path());
	CutterSettings s;
	s.exact = o.value("mode").toString("exact") != "fast";
	s.marginSec = std::clamp(o.value("margin").toDouble(0.5), 0.0, 5.0);
	s.outputDir = o.value("outputDir").toString();
	s.pauseWhileStreaming = o.value("pauseWhileStreaming").toBool(true);
	s.useGpu = o.value("useGpu").toBool(true);
	s.keepAwake = o.value("keepAwake").toBool(true);
	s.shutdownWhenDone = o.value("shutdownWhenDone").toBool(false);
	s.lowPriority = o.value("lowPriority").toBool(true);
	s.phoneMessages = o.value("phoneMessages").toBool(true);
	s.startWithWindows = o.value("startWithWindows").toBool(true);
	s.startWhen = o.value("startWhen").toString(s.startWithWindows ? "windows" : "manual");
	if (s.startWhen != "windows" && s.startWhen != "obs" && s.startWhen != "manual")
		s.startWhen = "windows";
	s.startWithWindows = s.startWhen == "windows";
	s.pausedAll = o.value("pausedAll").toBool(false);
	s.backupDir = o.value("backupDir").toString();
	s.lastBackup = o.value("lastBackup").toInteger(0);
	s.moved = o.value("moved").toObject();
	for (const QJsonValue &v : o.value("order").toArray())
		s.order << v.toString();
	return s;
}

void CutterSettings::save(bool orderMoved) const
{
	/* the plugin writes this file too; without the lock in time it is saved all the same */
	QLockFile lock(BoothFiles::settingsLock());
	BoothFiles::lockSettings(lock);
	write(orderMoved);
}

void CutterSettings::write(bool orderMoved) const
{
	QJsonObject o;
	o["mode"] = exact ? "exact" : "fast";
	o["margin"] = marginSec;
	o["outputDir"] = outputDir;
	o["pauseWhileStreaming"] = pauseWhileStreaming;
	o["useGpu"] = useGpu;
	o["keepAwake"] = keepAwake;
	o["shutdownWhenDone"] = shutdownWhenDone;
	o["lowPriority"] = lowPriority;
	o["phoneMessages"] = phoneMessages;
	o["startWithWindows"] = startWhen == "windows";
	o["startWhen"] = startWhen;
	o["pausedAll"] = pausedAll;
	o["backupDir"] = backupDir;
	o["lastBackup"] = lastBackup;
	o["moved"] = moved;
	/* the plugin writes the order too (a new job in a replaced one's place): the file's stays,
	 * unless the person has just moved something */
	const QJsonObject kept = BoothFiles::readJson(path());
	o["order"] = !orderMoved && kept.contains("order") ? kept.value("order").toArray()
							   : QJsonArray::fromStringList(order);
	BoothFiles::writeJson(path(), o);
}

QString CutterSettings::videosDir() const
{
	if (!outputDir.isEmpty())
		return outputDir;
	return QDir(QStandardPaths::writableLocation(QStandardPaths::MoviesLocation)).filePath("OBS Director");
}

QString CutterSettings::backupsDir() const
{
	return backupDir.isEmpty() ? BoothBackup::defaultFolder() : backupDir;
}

/* ---------------- the engine ---------------- */

CutterEngine::CutterEngine(QObject *parent) : QObject(parent)
{
	settings = CutterSettings::load();
	freeBytes = [](const QString &folder) {
		return QStorageInfo(folder).bytesAvailable();
	};
	totalBytes = [](const QString &folder) {
		return QStorageInfo(folder).bytesTotal();
	};
	driveThere = [](const QString &drive) {
		return QFileInfo::exists(drive + "/");
	};
	drives = [] {
		QStringList roots;
		for (const QFileInfo &d : QDir::drives())
			roots << d.absoluteFilePath();
		return roots;
	};
	connect(&timer, &QTimer::timeout, this, &CutterEngine::tick);
}

CutterEngine::~CutterEngine()
{
	if (copier) {
		stopCopy->store(true);
		copier->wait();
	}
	for (QProcess *p : {proc.data(), checkProc.data(), mediaProc.data()})
		if (p) {
			p->disconnect(this);
			p->kill();
			p->waitForFinished(2000);
		}
	keepAwake(false);
}

void CutterEngine::start()
{
	timer.start(2000);
	tick();
}

void CutterEngine::stop()
{
	timer.stop();
}

QJsonObject CutterEngine::status(const QString &id) const
{
	return BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
}

void CutterEngine::writeStatus(const QString &id, const QJsonObject &s)
{
	QJsonObject o = status(id);
	/* a video finished before 0.34.0: "updated" is still when it was, until this write */
	if (o.value("state").toString() == "done" && !o.contains("finished"))
		o["finished"] = o.value("updated");
	for (auto it = s.begin(); it != s.end(); ++it)
		o[it.key()] = it.value();
	o["updated"] = now();
	BoothFiles::writeJson(QDir(BoothFiles::status()).filePath(id + ".json"), o);
	emit changed();
}

QString CutterEngine::workDir(const QString &id) const
{
	return QDir(BoothFiles::root()).filePath("cutter/work/" + id);
}

QJsonArray CutterEngine::jobs() const
{
	QDir dir(BoothFiles::jobs());
	QList<QJsonObject> all;
	for (const QString &name : dir.entryList({"*.json"}, QDir::Files)) {
		QJsonObject j = BoothFiles::readJson(dir.filePath(name));
		if (j.value("id").toString().isEmpty())
			continue;
		const QJsonObject s = status(j.value("id").toString());
		j["state"] = s.value("state").toString("waiting");
		for (const char *k :
		     {"progress", "output", "error", "errorCode", "detail", "reason", "updated", "attempt", "encoder"})
			if (s.contains(k))
				j[k] = s.value(k);
		for (const char *k : {"missing", "warning"}) /* absent when nothing is */
			if (!s.value(k).isNull() && !s.value(k).isUndefined())
				j[k] = s.value(k);
		j["when"] = "now"; /* also a job from before 0.37 that says "after" */
		all << j;
	}
	BoothFiles::dropReplaced(all);
	for (QJsonObject &j : all)
		if (!j.value("error").toString().isEmpty())
			j = BoothFiles::plainStatus(j);
	const QSet<QString> lost = BoothFiles::lostVideos();
	for (QJsonObject &j : all)
		if (lost.contains(j.value("id").toString())) {
			j = BoothFiles::asLost(j);
			j.remove("output");
			j.remove("video");
		}
	BoothFiles::sortForMaking(all, settings.order);
	QJsonArray arr;
	for (const QJsonObject &o : all)
		arr.append(o);
	return arr;
}

bool CutterEngine::obsRunning() const
{
	return now() - BoothFiles::readJson(BoothFiles::stateFile()).value("at").toInteger() < 15000;
}

bool CutterEngine::serviceLive(bool *streaming) const
{
	const QJsonObject s = BoothFiles::readJson(BoothFiles::stateFile());
	const bool fresh = now() - s.value("at").toInteger() < 15000;
	if (streaming)
		*streaming = fresh && s.value("streaming").toBool();
	return fresh && (s.value("recording").toBool() || s.value("streaming").toBool());
}

bool CutterEngine::heldByStream() const
{
	bool streaming = false;
	serviceLive(&streaming);
	return streaming && settings.pauseWhileStreaming && !settings.pausedAll;
}

QString CutterEngine::locate(const QString &path) const
{
	const QString moved = settings.moved.value(path).toString();
	if (!moved.isEmpty() && QFileInfo::exists(moved))
		return moved;
	if (QFileInfo::exists(path))
		return path;
	/* OBS can remux a recording to .mp4 when it stops, and the .mkv goes */
	const QFileInfo fi(path);
	for (const char *ext : {"mp4", "mkv", "mov", "m4v", "flv", "ts"}) {
		const QString other = fi.absoluteDir().filePath(fi.completeBaseName() + "." + ext);
		if (QFileInfo::exists(other))
			return other;
	}
	return {};
}

QString CutterEngine::locateVideo(const QJsonObject &j) const
{
	const QString output = j.value("output").toString();
	if (output.isEmpty())
		return {};
	if (QFileInfo::exists(output))
		return output;
	const QFileInfo was(output);
	const QString name = was.fileName(), day = was.absoluteDir().dirName();
	QStringList candidates{settings.moved.value(output).toString()};
	CutterSettings usual; /* no folder chosen: the OBS Director folder in Videos */
	for (const QString &folder : {settings.videosDir(), usual.videosDir()}) {
		/* in the folder itself, or in one of its day folders */
		candidates << QDir(folder).filePath(day + "/" + name) << QDir(folder).filePath(name);
		for (const QString &sub : QDir(folder).entryList(QDir::Dirs | QDir::NoDotAndDotDot))
			candidates << QDir(folder).filePath(sub + "/" + name);
	}
	if (!driveOf(output).isEmpty())
		for (QString root : drives()) {
			while (root.endsWith('/'))
				root.chop(1);
			candidates << root + output.mid(2);
		}
	/* never another job's video, nor one of another size under the same name */
	const qint64 bytes = status(j.value("id").toString()).value("video").toObject().value("bytes").toInteger();
	/* the other jobs are read only once there is a file it could be */
	auto anothers = [&j, this](const QString &path) {
		const QDir dir(BoothFiles::jobs());
		for (const QString &file : dir.entryList({"*.json"}, QDir::Files)) {
			const QString id = file.chopped(5), theirs = status(id).value("output").toString();
			if (id != j.value("id").toString() && !theirs.isEmpty() &&
			    BoothFiles::pathKey(theirs) == BoothFiles::pathKey(path))
				return true;
		}
		return false;
	};
	for (const QString &c : std::as_const(candidates))
		if (!c.isEmpty() && QFileInfo(c).isFile() && (bytes <= 0 || QFileInfo(c).size() == bytes) &&
		    !anothers(c))
			return c;
	return {};
}

namespace {
const char *const kGpuEncoders[] = {"h264_nvenc", "h264_qsv", "h264_amf"};
}

QString CutterEngine::encoder()
{
	/* begin() has found out the graphics card's encoder already (probeEncoders) */
	if (!chosenEncoder.isEmpty())
		return chosenEncoder;
	if (!settings.useGpu)
		chosenEncoder = "libx264";
	return chosenEncoder.isEmpty() ? QStringLiteral("libx264") : chosenEncoder;
}

void CutterEngine::resetEncoder()
{
	encoderRun++;
	chosenEncoder.clear();
	if (probeProc)
		probeProc->kill();
}

void CutterEngine::probeEncoders(int i, std::function<void()> then)
{
	/* each encoder gets a short test video, up to 20 s, without stopping the window. An answer
	 * counts only while the setting is on and the encoder wasn't reset meanwhile; then the next
	 * tick decides (Pause all, OBS streaming) */
	const quint64 mine = encoderRun;
	if (i >= int(std::size(kGpuEncoders))) {
		if (mine == encoderRun && settings.useGpu)
			chosenEncoder = "libx264";
		return then();
	}
	auto *p = new QProcess(this);
	probeProc = p;
	auto *limit = new QTimer(p);
	limit->setSingleShot(true);
	connect(limit, &QTimer::timeout, p, [p] { p->kill(); });
	auto answered = std::make_shared<bool>(false);
	auto done = [this, p, i, then, answered, mine](bool ok) {
		if (*answered)
			return;
		*answered = true;
		p->deleteLater();
		if (mine != encoderRun || !settings.useGpu)
			return then(); /* switched off or reset meanwhile: this test no longer counts */
		if (ok) {
			chosenEncoder = kGpuEncoders[i];
			then();
		} else {
			probeEncoders(i + 1, then);
		}
	};
	connect(p, &QProcess::finished, this,
		[done](int code, QProcess::ExitStatus st) { done(st == QProcess::NormalExit && code == 0); });
	connect(
		p, &QProcess::errorOccurred, this,
		[done](QProcess::ProcessError e) {
			if (e == QProcess::FailedToStart)
				done(false);
		},
		Qt::QueuedConnection);
	endWithApp(p);
	p->start(ffmpeg, {"-hide_banner", "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i",
			  "color=c=black:s=320x240:d=0.3", "-c:v", kGpuEncoders[i], "-f", "null", "-"});
	limit->start(20000);
}

QList<CutterEngine::Range> CutterEngine::ranges(const QJsonObject &j, double margin, QString *missing) const
{
	QList<Range> out;
	const QJsonArray sources = j.value("sources").toArray();
	for (int i = 0; i < sources.size(); i++) {
		const QJsonObject s = sources[i].toObject();
		const QString path = locate(s.value("path").toString());
		if (path.isEmpty()) {
			*missing = s.value("path").toString();
			return {};
		}
		double a = s.value("from").toInteger() / 1000.0, b = s.value("to").toInteger() / 1000.0;
		/* the extra time goes only on the video's two ends, not where two files join */
		if (i == 0)
			a = std::max(0.0, a - margin);
		if (i == sources.size() - 1)
			b += margin;
		QList<QPair<double, double>> skips;
		for (const QJsonValue &v : s.value("skips").toArray())
			skips.append({v.toArray().at(0).toInteger() / 1000.0, v.toArray().at(1).toInteger() / 1000.0});
		std::sort(skips.begin(), skips.end());
		double at = a;
		for (const auto &k : skips) {
			const double upTo = std::min(k.first, b); /* one may start past the end */
			if (upTo > at)
				out.append({path, at, upTo, i});
			at = std::max(at, k.second);
		}
		if (b - at > 0.05)
			out.append({path, at, b, i});
	}
	return out;
}

QString CutterEngine::outputFor(const QJsonObject &j) const
{
	static const QRegularExpression bad(QStringLiteral("[\\\\/:*?\"<>|\\x00-\\x1f]"));
	const QString date = j.value("date").toString(QDateTime::currentDateTime().toString("yyyy-MM-dd"));
	QString title = j.value("title").toString().trimmed();
	title.replace(bad, " ");
	title = title.simplified().left(80);
	const int n = j.value("n").toInt();
	QString name;
	if (n > 0)
		name = QString("%1 %2 %3").arg(date).arg(n, 2, 10, QChar('0')).arg(title.isEmpty() ? "Clip" : title);
	else
		name = QString("%1 %2 %3")
			       .arg(date)
			       .arg(j.value("by").toString().replace(bad, " ").simplified().left(30))
			       .arg(title.isEmpty() ? "Clip" : title);
	if (j.value("kind").toString() == "piece") /* only for the phone that asked: not in Videos */
		return QDir(QDir(BoothFiles::root()).filePath("pieces")).filePath(j.value("id").toString() + ".mp4");
	return QDir(QDir(settings.videosDir()).filePath(date)).filePath(name.trimmed() + ".mp4");
}

void CutterEngine::keepAwake(bool on)
{
#ifdef Q_OS_WIN
	SetThreadExecutionState(on ? (ES_CONTINUOUS | ES_SYSTEM_REQUIRED) : ES_CONTINUOUS);
#else
	(void)on;
#endif
}

void CutterEngine::tick()
{
	/* copies made for sending that nobody came for go after a day; the extracted videos stay */
	if (now() - lastPrune > 3600 * 1000) {
		lastPrune = now();
		BoothFiles::prunePhoneCopies(24 * 3600 * 1000);
	}
	/* a backup of the settings, devices, PIN and lists once a day, kept outside the booth folder */
	if (now() - settings.lastBackup > 24 * 3600 * 1000 && !BoothBackup::boothIsEmpty()) {
		settings.lastBackup = now();
		QString why;
		if (BoothBackup::make(settings.backupsDir(), &why).isEmpty())
			settings.lastBackup = now() - 23 * 3600 * 1000; /* try again in an hour */
		CutterSettings saved = CutterSettings::load();
		saved.lastBackup = settings.lastBackup;
		saved.save();
	}
	/* first: nothing may rename or look into a video that isn't the job's */
	settleLost();
	probeNext();
	if (!current.isEmpty() || probing)
		return;
	settings.order = CutterSettings::load().order; /* the window or a phone may have moved one */
	const QJsonArray list = jobs();
	int waiting = 0;
	for (const QJsonValue &v : list) {
		const QString st = v.toObject().value("state").toString();
		if (st == "waiting" || st == "cutting" || st == "checking")
			waiting++;
	}
	if (settings.pausedAll) {
		statusLine = waiting ? (waiting == 1 ? tr("Paused. 1 video waiting.")
						     : tr("Paused. %1 videos waiting.").arg(waiting))
				     : tr("Paused.");
		emit changed();
		return;
	}
	/* a video already being made was carried on to its end; no other one starts */
	if (heldByStream() && waiting) {
		statusLine = (waiting == 1 ? tr("Waiting while OBS streams. 1 video waiting.")
					   : tr("Waiting while OBS streams. %1 videos waiting.").arg(waiting));
		emit changed();
		return;
	}
	bool noSpaceYet = false, notRecordedYet = false;
	for (const QJsonValue &v : list) {
		const QJsonObject j = v.toObject();
		const QString st = j.value("state").toString();
		if (st != "waiting" && st != "cutting" && st != "checking")
			continue;
		const QString id = j.value("id").toString();
		/* its killed ffmpeg is still going, or it was put off a moment ago */
		const auto going = [](const QPointer<QProcess> &p) {
			return p && p->state() != QProcess::NotRunning;
		};
		const QList<QPointer<QProcess>> ended = killed.values(id);
		if (std::any_of(ended.begin(), ended.end(), going))
			continue;
		killed.remove(id);
		if (now() < later.value(id)) {
			noSpaceYet |= j.value("errorCode").toString() == "disk_full";
			notRecordedYet |= j.value("errorCode").toString() == "still_recording";
			continue;
		}
		begin(j);
		return;
	}
	if (didWork) {
		didWork = false;
		keepAwake(false);
		emit allDone();
	}
	statusLine = tr("Nothing waiting.");
	if (notRecordedYet)
		statusLine = tr("Waiting for OBS to record the end of a clip.");
	if (noSpaceYet)
		statusLine = tr("Waiting for space on the PC.");
	emit changed();
}

void CutterEngine::begin(const QJsonObject &j)
{
	/* the mode a job was begun in stays with it, so its pieces still fit */
	const QString mode = status(j.value("id").toString()).value("mode").toString();
	const bool wantExact = mode.isEmpty() ? settings.exact : mode == "exact";
	/* the graphics card's encoder is found out first, in the background; then the list again */
	if (chosenEncoder.isEmpty() && settings.useGpu && (wantExact || j.value("kind").toString() == "phone")) {
		probing = true;
		probeEncoders(0, [this] {
			probing = false;
			tick();
		});
		return;
	}
	job = j;
	current = j.value("id").toString();
	run++;
	exact = wantExact;
	attempt = j.value("attempt").toInt(0);
	if (j.value("kind").toString() == "phone")
		return startPhoneCopy();
	/* a missing part of a phone's video ("piece") has no extra time, so it fits exactly */
	const double margin = j.contains("margin") ? j.value("margin").toDouble() : settings.marginSec;
	QString gone;
	parts = ranges(j, margin, &gone);
	own = ranges(j, 0.0, &gone);
	if (!gone.isEmpty())
		return fail("missing", "recording_missing", whyGone(gone), "recording not found: " + gone);
	if (own.isEmpty())
		return fail("failed", "nothing_left",
			    "Nothing is left of this clip once its cut-out parts are taken out. Bring some back, "
			    "then extract again.",
			    "nothing left to extract");
	sources.clear();
	/* what another run left half written; one still held stays, and is never looked at */
	const QDir work(workDir(current));
	for (const QString &name : work.entryList({"*.part", "video*.mp4"}, QDir::Files))
		QFile::remove(work.filePath(name));
	/* put off for OBS, and nothing has been written since: not cut again for nothing */
	if (held.contains(current)) {
		const Held h = held.take(current);
		if (QFileInfo(h.path).size() == h.size && keepWaiting(h.path, h.lacking))
			return waitForRecording(h.path, h.lacking, "nothing more is written: " + h.path);
	}
	statusLine = tr("Extracting %1")
			     .arg(j.value("title").toString().isEmpty() ? tr("a clip") : j.value("title").toString());
	emit changed(); /* the window shows the new line now, not at the next progress */
	probedAgain = false;
	probeSources(recordings());
}

void CutterEngine::fail(const QString &state, const QString &code, const QString &words, const QString &detail)
{
	log(code + ": " + detail);
	/* a recording that is only missing may come back: the pieces made from it stay */
	if (state != "missing")
		QDir(workDir(current)).removeRecursively();
	writeStatus(current, QJsonObject{{"state", state},
					 {"reason", QJsonValue()},
					 {"errorCode", code},
					 {"error", words},
					 {"detail", detail},
					 {"missing", QJsonValue()},
					 {"warning", QJsonValue()}});
	unanswered.remove(current);
	current.clear();
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

QString CutterEngine::whyGone(const QString &path) const
{
	const QString name = shortName(path), drive = driveOf(path);
	if (!drive.isEmpty() && !driveThere(drive))
		return QString("The drive %1 with this recording isn't connected. Connect it, then extract again.")
			.arg(drive);
	const QString plain = QDir::fromNativeSeparators(path);
	/* untested: a Windows network share */
	if (plain.startsWith("//") && !QFileInfo::exists(plain.section('/', 0, 3)))
		return "The network folder with this recording can't be reached. Check the network, then extract "
		       "again.";
	std::error_code ec;
	(void)std::filesystem::status(QFileInfo(path).filesystemAbsoluteFilePath(), ec);
	if (ec == std::errc::permission_denied)
		return QString("The PC isn't allowed to open the folder with the recording %1. Allow it, then "
			       "extract again.")
			.arg(name);
	const QString folder = QFileInfo(path).absolutePath();
	if (!QFileInfo(folder).isDir())
		return QString("The folder with this recording is gone, so the recording %1 can't be found. If it was "
			       "moved, press Find recording… on the PC.")
			.arg(name);
	return QString("The recording %1 was moved, renamed or deleted. If you still have it, press Find "
		       "recording… on the PC.")
		.arg(name);
}

QString CutterEngine::whyNoSave(const QString &folder, bool ours) const
{
	/* no folder is named: its name may be a person's. "detail" has the path */
	const QString drive = driveOf(ours ? folder : settings.videosDir());
	if (!drive.isEmpty() && !driveThere(drive))
		return QString("The drive %1 that videos are saved on isn't connected. Connect it, then extract again.")
			.arg(drive);
	const bool made = QDir().mkpath(folder);
	/* the folder itself, or the nearest one that is there */
	QString there = QDir::cleanPath(folder);
	while (!QFileInfo::exists(there) && there != QFileInfo(there).absolutePath())
		there = QFileInfo(there).absolutePath();
	const int e = QFileInfo(there).isDir() ? writeError(there) : ENOTDIR;
	if (made && (!e || e == ENOSPC))
		return {};
	if (ours)
		return "The PC app can't write in its own folder. Check that the folder isn't read-only.";
	if (e == EACCES || e == EPERM || e == EROFS)
		return "The PC isn't allowed to save in the videos folder. Allow it, or choose another videos folder "
		       "in the PC app's settings.";
	if (!made)
		return "The videos folder is gone and can't be made again. Choose another videos folder in the PC app's "
		       "settings.";
	return "The PC can't write anything in the videos folder. Choose another videos folder in the PC app's "
	       "settings.";
}

QString CutterEngine::whySaveFailed() const
{
	/* a phone's copy or piece is kept in the app's own folder, not among the videos */
	const bool ours = !job.value("kind").toString().isEmpty();
	const QString folder = out.isEmpty() ? settings.videosDir() : QFileInfo(out).absolutePath();
	const QString why = whyNoSave(folder, ours);
	if (!why.isEmpty())
		return why;
	const QString work = workDir(current);
	if (QFileInfo(work).isDir() && writeError(work) != 0)
		return "The PC app can't write its own work files. Check that its folder on the PC isn't read-only.";
	/* untested: Windows only, another program holding the new video */
	if (!joined.isEmpty() && QFileInfo::exists(joined) && openTrouble(joined) == Trouble::InUse)
		return "Another program has the new video open, a virus scanner for instance, so it couldn't be saved. "
		       "Close it, then extract again.";
	if (ours)
		return "The PC couldn't save the video in the app's own folder. Extract again, and if it fails again, "
		       "look at Details on the PC.";
	return "The PC couldn't save the video in the videos folder. Extract again, and if it fails again, choose "
	       "another videos folder in the PC app's settings.";
}

bool CutterEngine::stillRecording(const QString &path) const
{
	const QJsonObject s = BoothFiles::readJson(BoothFiles::stateFile());
	return now() - s.value("at").toInteger() < 15000 && s.value("recording").toBool() && beingWritten(path);
}

bool CutterEngine::keepWaiting(const QString &path, double lacking)
{
	if (!stillRecording(path))
		return false;
	const QJsonObject state = BoothFiles::readJson(BoothFiles::stateFile());
	const qint64 size = QFileInfo(path).size();
	Growth &g = growth[path];
	const bool told = state.contains("paused"), paused = state.value("paused").toBool();
	/* standing still while paused is no stall: the two minutes start when it goes on */
	if (size != g.size || paused)
		g = {size, now()};
	const bool stalled = now() - g.since >= stallMs;
	/* a plugin that doesn't say whether the recording is paused: a long pause and a hung OBS look
	 * the same */
	/* only the last moments aren't in the file: a clip that has ended, its end still on the way */
	if (lacking <= 15)
		return !paused && !stalled;
	/* more than that: the clip goes on past what is recorded, so it hasn't ended. A pause is
	 * never cut short; a file that stands still while OBS says it records is given up on */
	return paused || !stalled || !told;
}

void CutterEngine::waitForRecording(const QString &path, double lacking, const QString &detail, const QString &words)
{
	held.insert(current, {path, QFileInfo(path).size(), lacking});
	writeStatus(current, QJsonObject{{"missing", QJsonValue()}, {"warning", QJsonValue()}});
	const bool paused = BoothFiles::readJson(BoothFiles::stateFile()).value("paused").toBool();
	putOff("still_recording",
	       !words.isEmpty() ? words
	       : paused ? "OBS's recording is paused before the end of this clip. It is extracted once the recording "
			  "goes on, or is stopped."
			: "OBS is still recording, and the end of this clip isn't in the file yet. It is extracted by "
			  "itself once it is.",
	       detail, probeRetryMs);
}

QStringList CutterEngine::recordings() const
{
	QStringList paths;
	for (const Range &r : parts)
		if (!paths.contains(r.path))
			paths << r.path;
	return paths;
}

void CutterEngine::cantOpen(const QString &path, const QString &said)
{
	const QString name = shortName(path), detail = path + ": " + said;
	if (!QFileInfo::exists(path))
		return fail("missing", "recording_missing", whyGone(path), detail);
	const Trouble trouble = openTrouble(path);
	if (trouble == Trouble::NotAllowed)
		return fail("failed", "recording_locked",
			    QString("The PC isn't allowed to open the recording %1. Allow it, then extract again.")
				    .arg(name),
			    detail);
	if (trouble == Trouble::InUse)
		return fail("failed", "recording_locked",
			    QString("Another program has the recording %1 open and won't share it. Close it, then "
				    "extract again.")
				    .arg(name),
			    detail);
	static const QStringList indexed{"mp4", "mov", "m4v"};
	const bool noIndex = indexed.contains(QFileInfo(path).suffix().toLower()) && !hasIndex(path);
	if (keepWaiting(path, std::numeric_limits<double>::infinity()))
		return waitForRecording(path, std::numeric_limits<double>::infinity(), detail,
					noIndex ? QString("This recording is a plain MP4, which can't be read until "
							  "OBS stops recording. The video is extracted by itself then.")
						: QString());
	if (QFileInfo(path).size() == 0)
		return fail("failed", "recording_empty",
			    QString("The recording file %1 is empty: nothing was written into it.").arg(name), detail);
	if (noIndex)
		return fail("failed", "recording_unfinished",
			    "The recording was never finished: OBS or the PC stopped suddenly while recording, so its "
			    "file can't be opened.",
			    detail);
	fail("failed", "recording_unreadable",
	     QString("The PC can't read the recording %1. Try playing it on the PC to see if it's damaged.").arg(name),
	     detail);
}

void CutterEngine::readEnd(const QString &path, double low, std::function<void(double)> then)
{
	/* the packets from [low] to the file's end; nothing is decoded. It can be hours of them: each
	 * line is taken as it comes, and only the furthest is kept */
	const double offset = sources.value(path).startTime;
	const QString interval = (low > 0 ? num(low + offset) : QString()) + "%";
	struct End {
		QByteArray rest; /* a line not yet whole */
		double reach = -1;
	};
	auto end = std::make_shared<End>();
	const auto take = [end, offset](const QByteArray &out) {
		const QByteArray all = end->rest + out;
		const qsizetype whole = all.lastIndexOf('\n') + 1;
		end->rest = all.mid(whole);
		for (const QByteArray &line : all.left(whole).split('\n')) {
			double pts = NAN, dts = NAN, len = 0.04;
			for (const QByteArray &field : line.trimmed().split('|')) {
				const int eq = field.indexOf('=');
				const QByteArray key = field.left(eq);
				bool ok = false;
				const double v = field.mid(eq + 1).toDouble(&ok);
				if (!ok)
					continue;
				if (key == "pts_time")
					pts = v;
				else if (key == "dts_time")
					dts = v;
				else if (key == "duration_time")
					len = v;
			}
			const double t = (std::isnan(pts) ? dts : pts) - offset;
			if (!std::isnan(t))
				end->reach = std::max(end->reach, t + len);
		}
	};
	probeJob({"-v", "error", "-read_intervals", interval, "-show_entries", "packet=pts_time,dts_time,duration_time",
		  "-of", "compact=p=0", path},
		 [this, path, low, then, take, end](bool, const QByteArray &out, const QString &err) {
			 take(out + '\n');
			 if (end->reach >= 0)
				 return then(end->reach);
			 /* nothing where the seek landed: from the file's start */
			 if (low > 0)
				 return readEnd(path, 0, then);
			 cantOpen(path, "no packets: " + err);
		 });
	if (QProcess *p = checkProc)
		connect(p, &QProcess::readyReadStandardOutput, p, [p, take] { take(p->readAllStandardOutput()); });
}

void CutterEngine::plan()
{
	/* only what the file says of its length is used before cutting: nothing is read for it */
	double kept = 0;
	for (const Range &r : own) {
		const Source &source = sources[r.path];
		kept += std::max(0.0, std::min(r.end, source.end) - r.start);
		if (r.end <= source.end + 0.5)
			continue;
		/* OBS has not written that far yet */
		if (keepWaiting(r.path, r.end - source.end))
			return waitForRecording(r.path, r.end - source.end,
						QString("written up to %1 s of %2").arg(num(source.end), r.path));
		/* the length was read while it was being written, or it has grown: read it again */
		if (!probedAgain &&
		    (QFileInfo(r.path).size() != source.size || (source.writing && !stillRecording(r.path)))) {
			probedAgain = true;
			sources.clear();
			return probeSources(recordings());
		}
	}
	if (kept < 0.1)
		return fail("failed", "nothing_captured",
			    QString("There is nothing to extract: the recording stopped at %1, before this clip began "
				    "at %2.")
				    .arg(at(sources[own.first().path].end), at(own.first().start)),
			    "the recording ends before the clip");

	/* the parts to cut: only up to where the recordings end; extra time past that is left off */
	QList<Range> cut;
	for (Range r : parts) {
		r.end = std::min(r.end, sources[r.path].end);
		const bool some = std::any_of(own.cbegin(), own.cend(), [&r](const Range &o) {
			return o.path == r.path && std::max(r.start, o.start) < std::min(r.end, o.end);
		});
		if (some && r.end - r.start > 0.05)
			cut.append(r);
	}
	parts = cut;

	expected = 0;
	pieces.clear();
	checkedPieces.clear();
	made.clear();
	recut.clear();
	realEnd.clear();
	tries.clear();
	joinedAgain = false;
	joined.clear();
	missingNow = {};
	warningNow.clear();
	for (const Range &r : parts) {
		expected += r.end - r.start;
		if (!exact) {
			pieces.append({r.path, r.start, r.end - r.start});
			continue;
		}
		for (double t = r.start; t < r.end - 0.04; t += pieceSec)
			pieces.append({r.path, t, std::min(pieceSec, r.end - t)});
	}
	/* what the file's length already tells is shown from the start */
	QList<Lack> past;
	for (const Range &r : own)
		if (r.end > sources[r.path].end)
			past.append({r.path, std::max(r.start, sources[r.path].end), r.end, Lack::End});
	if (!tell(past))
		return;
	/* where it goes is only looked into if saving fails: on a sleeping disk or a network folder
	 * that would hold the window */
	out = outputFor(job);
	QDir().mkpath(workDir(current));
	if (roomFor())
		startCutting();
}

/* "stopped" where the file says so itself, else "stops": it was only found out */
QString CutterEngine::stops(const QString &path) const
{
	const Source source = sources.value(path);
	const bool stated = source.saidSo && (!realEnd.contains(path) || realEnd.value(path) >= source.duration - 1);
	return stated ? "stopped" : "stops";
}

bool CutterEngine::tell(const QList<Lack> &lacks)
{
	const bool piece = job.value("kind").toString() == "piece";
	QStringList inOrder;
	for (const Range &r : own)
		if (!inOrder.contains(r.path))
			inOrder << r.path;
	double lost = 0, first = -1, last = 0;
	QStringList ended;
	bool onlyEnd = true, partly = false;
	for (const Lack &l : lacks) {
		lost += l.to - l.from;
		first = first < 0 ? l.from : std::min(first, l.from);
		last = std::max(last, l.to);
		onlyEnd &= l.kind == Lack::End;
		partly |= l.kind == Lack::Picture || l.kind == Lack::Sound;
		if (l.kind == Lack::End && !ended.contains(l.path))
			ended << l.path;
	}
	missingNow = {};
	warningNow.clear();
	if (lost < 1.0 && !(piece && lost > 0.5))
		return true;
	const bool several = job.value("sources").toArray().size() > 1;
	for (const Lack &l : lacks) {
		QJsonObject gap{{"from", qRound64(l.from * 1000)}, {"to", qRound64(l.to * 1000)}};
		/* the places are in that recording's own time */
		for (const Range &r : own)
			if (several && r.path == l.path) {
				gap["part"] = r.part;
				break;
			}
		missingNow.append(gap);
	}

	const qsizetype many = inOrder.size();
	const QString length = lengthOf(lost), thing = piece ? "part" : "clip", in = piece ? "recording" : "video";
	const QString from = at(first), to = upTo(last);
	const auto endOf = [this](const QString &path) {
		return at(realEnd.value(path, sources[path].end));
	};
	if (onlyEnd) {
		const auto which = [&inOrder](const QString &path) {
			static const char *const words[] = {"first", "second", "third", "fourth", "fifth"};
			const qsizetype i = inOrder.indexOf(path);
			return i < 5 ? QString(words[i]) : QString("%1th").arg(i + 1);
		};
		const bool tail = many == 1 || (ended.size() == 1 && ended.first() == inOrder.last());
		QString why;
		if (many == 1)
			why = QString("the recording %1 at %2").arg(stops(ended.first()), endOf(ended.first()));
		else if (tail)
			why = QString("the last of its %1 recordings %2 at %3")
				      .arg(many)
				      .arg(stops(ended.first()), endOf(ended.first()));
		else
			for (const QString &path : ended)
				why += why.isEmpty() ? QString("its %1 recording %2 at %3")
							       .arg(which(path), stops(path), endOf(path))
						     : QString(" and its %1 at %2").arg(which(path), endOf(path));
		warningNow = QString("%1 %2 of this %3 isn't in the %4: %5.")
				     .arg(tail ? "The last" : "In all,", length, thing, in, why);
		/* a part for a phone's video is never made shorter */
		if (piece) {
			fail("failed", "not_captured", warningNow, "part of the piece is past the recording's end");
			return false;
		}
	} else if (lacks.size() == 1) {
		const Lack::Kind kind = lacks.first().kind;
		if (kind == Lack::Gap)
			warningNow = QString("%1 of this %2 isn't in the %3: the recording has a gap between %4 and "
					     "%5.")
					     .arg(length, thing, in, from, to);
		else if (kind == Lack::Damage)
			warningNow = QString("%1 of this %2 isn't in the %3: the recording is damaged between %4 and "
					     "%5.")
					     .arg(length, thing, in, from, to);
		else
			warningNow = QString("%1 of this %2 has no %3: the recording has none between %4 and %5.")
					     .arg(length, thing, kind == Lack::Picture ? "picture" : "sound", from, to);
	} else if (std::any_of(lacks.cbegin(), lacks.cend(),
			       [&lacks](const Lack &l) { return l.path != lacks.first().path; })) {
		/* each recording has its own times: no span across them */
		warningNow =
			QString("In all, %1 of this %2 %3: its recordings have %4 gaps.")
				.arg(length, thing, partly ? QString("lacks picture or sound") : "isn't in the " + in)
				.arg(lacks.size());
	} else {
		warningNow =
			QString("In all, %1 of this %2 %3: the recording has %4 gaps between %5 and %6.")
				.arg(length, thing, partly ? QString("lacks picture or sound") : "isn't in the " + in)
				.arg(lacks.size())
				.arg(from, to);
	}
	return true;
}

void CutterEngine::account()
{
	/* a piece that came out short, of a recording that has grown since and is finished: OBS was
	 * still writing it. Cut again before it is trusted */
	bool again = false;
	for (int i = 0; i < pieces.size(); i++) {
		const Piece &p = pieces[i];
		if (made[i].reach() >= p.start + p.len - kEndSlack || recut.contains(i) ||
		    QFileInfo(p.path).size() <= made[i].had || made[i].had <= 0 || stillRecording(p.path))
			continue;
		const QString name = QDir(workDir(current)).filePath(QString("p%1.mkv").arg(i, 4, 10, QChar('0')));
		QFile::remove(name);
		QFile::remove(timesOf(name));
		made.remove(i);
		checkedPieces.remove(i);
		recut.insert(i);
		again = true;
	}
	if (again) {
		pieceIndex = 0;
		return nextStep();
	}
	/* what the pieces say the recordings had, against what the clip asked for */
	QHash<QString, Spans> picture, sound, damaged;
	for (int i = 0; i < pieces.size(); i++) {
		const Made &m = made[i];
		picture[pieces[i].path] += m.picture;
		sound[pieces[i].path] += m.sound;
		if (m.damaged)
			damaged[pieces[i].path].append({pieces[i].start, pieces[i].start + pieces[i].len});
	}
	for (auto it = picture.begin(); it != picture.end(); ++it)
		*it = joinedUp(*it);
	for (auto it = sound.begin(); it != sound.end(); ++it)
		*it = joinedUp(*it, kSoundHole);

	QList<Lack> lacks;
	for (const Range &r : own) {
		const double stop = std::min(r.end, sources[r.path].end);
		if (stop > r.start) {
			const Spans noPicture = gapsIn(picture[r.path], r.start, stop);
			const Spans noSound = gapsIn(sound[r.path], r.start, stop);
			/* less than a gap is missing, but only because OBS hasn't written it yet */
			double reached = r.start;
			for (const auto &h : picture[r.path] + sound[r.path])
				if (h.first < stop)
					reached = std::max(reached, h.second);
			if (stop - reached > kEndSlack && stop - reached <= 1.0 && !realEnd.contains(r.path) &&
			    keepWaiting(r.path, stop - reached))
				return waitForPieces(r.path, stop - reached);
			QList<Lack> here;
			for (const auto &g : noPicture) {
				Lack l{r.path, g.first, g.second, Lack::Picture};
				for (const auto &q : noSound)
					if (overlap(g, q))
						l = {r.path, std::min(l.from, q.first), std::max(l.to, q.second),
						     Lack::Gap};
				here.append(l);
			}
			for (const auto &q : noSound)
				if (std::none_of(noPicture.begin(), noPicture.end(),
						 [&q](const auto &g) { return overlap(g, q); }))
					here.append({r.path, q.first, q.second, Lack::Sound});
			std::sort(here.begin(), here.end(),
				  [](const Lack &a, const Lack &b) { return a.from < b.from; });
			for (Lack l : here) {
				for (const auto &d : damaged[r.path])
					if (l.kind == Lack::Gap && overlap({l.from, l.to}, d))
						l.kind = Lack::Damage;
				/* nothing from there to the clip's end: does the recording go on? */
				if (l.kind == Lack::Gap && l.to >= stop - 0.05) {
					if (!realEnd.contains(r.path)) {
						if (keepWaiting(r.path, stop - l.from))
							return waitForPieces(r.path, stop - l.from);
						const QString path = r.path;
						/* near the end the file states, else from where they stopped */
						const double stated = sources[path].duration;
						return readEnd(path,
							       std::max(0.0, stated > 0 ? stated - 5 : l.from - 10),
							       [this, path](double reach) {
								       realEnd[path] = reach;
								       account();
							       });
					}
					if (realEnd[r.path] < stop - 0.5) {
						l.from = std::max(r.start, std::min(l.from, realEnd[r.path]));
						l.to = r.end;
						l.kind = Lack::End;
					}
				}
				lacks.append(l);
			}
		}
		if (r.end > sources[r.path].end) {
			const double from = std::max(r.start, sources[r.path].end);
			if (!lacks.isEmpty() && lacks.last().path == r.path && lacks.last().to >= from - 0.05) {
				lacks.last().to = r.end;
				lacks.last().kind = Lack::End;
			} else {
				lacks.append({r.path, from, r.end, Lack::End});
			}
		}
	}

	bool anyPicture = false, anyPacket = false;
	for (const Made &m : std::as_const(made)) {
		anyPicture |= !m.picture.isEmpty() || m.leadsIn;
		anyPacket |= !m.picture.isEmpty() || !m.sound.isEmpty();
	}
	const Range &start = own.first();
	if (!anyPacket) {
		/* nothing at all of the clip */
		if (std::any_of(lacks.cbegin(), lacks.cend(), [](const Lack &l) { return l.kind == Lack::Damage; }))
			return finishJob(false, "piece_damaged", "no piece of the clip could be made",
					 QString("The recording is damaged between %1 and %2.")
						 .arg(at(lacks.first().from), upTo((lacks.last().to))));
		if (realEnd.contains(start.path) && realEnd[start.path] <= start.start + 0.1)
			return fail("failed", "nothing_captured",
				    QString("There is nothing to extract: the recording %1 at %2, before this clip "
					    "began at %3.")
					    .arg(stops(start.path), at(realEnd[start.path]), at(start.start)),
				    "the recording ends before the clip");
		return fail("failed", "nothing_captured",
			    QString("There is nothing to extract: the recording has a gap where this clip is, from %1 "
				    "to %2.")
				    .arg(at(start.start), upTo((own.last().end))),
			    "no packets where the clip is");
	}
	if (!anyPicture)
		return fail("failed", "recording_no_picture",
			    QString("The recording has no picture between %1 and %2.")
				    .arg(at(start.start), upTo((own.last().end))),
			    "no picture where the clip is");
	if (!tell(lacks))
		return;
	join();
}

void CutterEngine::waitForPieces(const QString &path, double lacking)
{
	/* what is cut short is cut again once more has been written; whole pieces stay */
	const QDir work(workDir(current));
	for (int i = 0; i < pieces.size(); i++) {
		if (made[i].reach() < pieces[i].start + pieces[i].len - kEndSlack) {
			const QString name = work.filePath(QString("p%1.mkv").arg(i, 4, 10, QChar('0')));
			QFile::remove(name);
			QFile::remove(timesOf(name));
		}
	}
	waitForRecording(path, lacking, "the clip's end isn't written yet: " + path);
}

void CutterEngine::startCutting()
{
	writeStatus(current, QJsonObject{{"state", "cutting"},
					 {"progress", 0.0},
					 {"attempt", attempt},
					 {"mode", exact ? "exact" : "fast"},
					 {"encoder", exact ? encoder() : QString("copy")},
					 {"error", QJsonValue()},
					 {"errorCode", QJsonValue()},
					 {"detail", QJsonValue()},
					 {"missing", missingNow.isEmpty() ? QJsonValue() : QJsonValue(missingNow)},
					 {"warning", warningNow.isEmpty() ? QJsonValue() : QJsonValue(warningNow)}});
	pieceIndex = 0;
	didWork = true;
	if (settings.keepAwake)
		keepAwake(true);
	nextStep();
}

void CutterEngine::probeSources(QStringList paths)
{
	if (paths.isEmpty()) {
		return plan();
	}
	const QString path = paths.takeFirst();
	const qint64 size = QFileInfo(path).size(); /* as it was when read: it may still grow */
	probeJob({"-v", "error", "-show_entries", "format=duration,start_time:stream=codec_type,codec_name", "-of",
		  "json", path},
		 [this, path, paths, size](bool ok, const QByteArray &out, const QString &err) {
			 const QJsonObject o = QJsonDocument::fromJson(out).object();
			 const QJsonObject format = o.value("format").toObject();
			 Source source;
			 source.duration = format.value("duration").toString().toDouble();
			 source.startTime = format.value("start_time").toString().toDouble();
			 source.size = size;
			 bool picture = false;
			 for (const QJsonValue &v : o.value("streams").toArray()) {
				 const QJsonObject st = v.toObject();
				 const QString type = st.value("codec_type").toString();
				 source.sound |= type == "audio";
				 picture |= type == "video";
				 source.h264 |= st.value("codec_name").toString() == "h264";
			 }
			 double needed = 0;
			 for (const Range &r : std::as_const(parts))
				 if (r.path == path)
					 needed = std::max(needed, r.end);
			 source.saidSo = source.duration > 0;
			 if (source.saidSo && source.duration < needed)
				 source.end = source.duration;
			 source.writing = std::isfinite(source.end) && stillRecording(path);
			 if (!ok || (!picture && !source.sound))
				 return cantOpen(path, err);
			 if (!picture)
				 return fail("failed", "recording_no_picture",
					     QString("The recording %1 has no picture, so there is no video to "
						     "extract.")
						     .arg(shortName(path)),
					     path);
			 if (!source.sound)
				 return fail("failed", "recording_no_sound",
					     QString("The recording %1 has no sound at all, so there is no video with "
						     "sound to extract.")
						     .arg(shortName(path)),
					     path);
			 sources.insert(path, source);
			 probeSources(paths);
		 });
}

bool CutterEngine::oneDrive(const QString &a, const QString &b) const
{
	return sameDrive ? sameDrive(a, b) : QStorageInfo(a).rootPath() == QStorageInfo(b).rootPath();
}

bool CutterEngine::roomFor()
{
	/* from the recording's own bit rate; an exact cut can come out larger, and keeps the sound
	 * unpacked until the join */
	double rate = 0;
	for (const Source &source : sources)
		rate = std::max(rate, source.duration > 0 ? double(source.size) / source.duration : 4e6);
	const double perSec = exact ? std::max(rate * 1.5, 2.5e6) + 192000 : rate * 1.2;
	const qint64 spare = 200LL * 1024 * 1024;
	const QString folder = workDir(current), videos = settings.videosDir();
	QDir().mkpath(videos);
	const bool one = oneDrive(folder, videos);
	/* the pieces and the joined video are both in the work folder for a while */
	qint64 work = qint64(expected * perSec * 2) + spare;
	const qint64 video = qint64(expected * perSec) + spare;

	const qint64 allWork = totalBytes(folder), allVideos = totalBytes(videos);
	if ((allWork > 0 && work > allWork) || (!one && allVideos > 0 && video > allVideos)) {
		const bool atWork = allWork > 0 && work > allWork;
		fail("failed", "disk_full",
		     QString("This clip needs about %1, more than the PC's drive holds even when it's empty (%2). "
			     "Make the clip shorter, or use a bigger drive.")
			     .arg(needed(atWork ? work : video), needed(atWork ? allWork : allVideos)),
		     QString("needs %1 MB; the drive holds %2 MB").arg(work >> 20).arg(allWork >> 20));
		return false;
	}
	/* what is cut already takes no more */
	for (const QFileInfo &piece : QDir(folder).entryInfoList({"p*.mkv"}, QDir::Files))
		work -= piece.size();
	const qint64 atWork = freeBytes(folder), atVideos = freeBytes(videos);
	/* and 2 GB stays free where the videos are saved */
	const qint64 floor = 2LL * 1024 * 1024 * 1024;
	/* what to say if it runs out: the drive that is short */
	const bool shortThere = atVideos >= 0 && atVideos < std::max(floor, one ? 0 : video);
	needBytes = shortThere && (atWork < 0 || atWork >= work) ? std::max(floor, one ? 0 : video) : work;
	needFolder = needBytes == work ? folder : videos;
	if ((atWork < 0 || atWork >= work) && (atVideos < 0 || atVideos >= std::max(floor, one ? 0 : video)))
		return true;
	waitForSpace(QString("%1 MB needed in the work folder, %2 MB free; %3 MB free where videos are saved")
			     .arg(work >> 20)
			     .arg(atWork >> 20)
			     .arg(atVideos >> 20));
	return false;
}

void CutterEngine::putOff(const QString &code, const QString &words, const QString &detail, qint64 ms)
{
	log(detail);
	writeStatus(current, QJsonObject{{"state", "waiting"},
					 {"errorCode", code.isEmpty() ? QJsonValue() : QJsonValue(code)},
					 {"error", words.isEmpty() ? QJsonValue() : QJsonValue(words)},
					 {"detail", detail}});
	later.insert(current, now() + ms);
	current.clear();
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::waitForSpace(const QString &detail)
{
	const qint64 room = needFolder.isEmpty() ? -1 : freeBytes(needFolder);
	QString words = "Waiting for space on the PC";
	if (needBytes > 0 && room >= 0 && room < needBytes)
		words += QString(": this video needs about %1 free and there is %2")
				 .arg(needed(needBytes), freeWords(room));
	else if (needBytes > 0)
		words += QString(": the drive filled up, and this video needs about %1").arg(needed(needBytes));
	putOff("disk_full", words + ". Free some space, and it carries on by itself.", detail, 30000);
}

void CutterEngine::runFfmpeg(const QStringList &args, std::function<void(bool, const QString &)> done)
{
	/* the answer only counts for the run that asked: one cancelled or paused meanwhile is let go,
	 * also when the same video has started again since */
	QProcess *p = new QProcess(this);
	proc = p;
	const QString owner = current, output = args.last();
	const quint64 mine = run;
	p->setProcessChannelMode(QProcess::SeparateChannels);
	connect(p, &QProcess::started, this, [this, p]() {
#ifdef Q_OS_WIN
		if (settings.lowPriority) {
			HANDLE h = OpenProcess(PROCESS_SET_INFORMATION, FALSE, DWORD(p->processId()));
			if (h) {
				SetPriorityClass(h, BELOW_NORMAL_PRIORITY_CLASS);
				CloseHandle(h);
			}
		}
#else
		(void)this;
		(void)p;
#endif
	});
	auto settle = [this, p, owner, output, mine, done](bool ok, const QString &err) {
		p->deleteLater();
		if (proc == p)
			proc = nullptr;
		if (mine != run) {
			/* gone now: what it wrote goes, and its job may start again */
			if (output != "-") /* "-f null -" writes nothing */
				QFile::remove(output);
			if (status(owner).value("state").toString() == "cancelled")
				QDir(workDir(owner)).removeRecursively();
			QTimer::singleShot(0, this, &CutterEngine::tick);
			return;
		}
		done(ok, err);
	};
	connect(p, &QProcess::finished, this, [p, settle](int code, QProcess::ExitStatus st) {
		settle(st == QProcess::NormalExit && code == 0,
		       QString::fromUtf8(p->readAllStandardError()).right(2000).trimmed());
	});
	/* queued: never from inside start(), before the caller has what it keeps of this run */
	connect(
		p, &QProcess::errorOccurred, this,
		[this, p, mine](QProcess::ProcessError e) {
			if (e != QProcess::FailedToStart)
				return;
			p->deleteLater();
			if (mine == run)
				finishJob(false, "tools_missing", "ffmpeg could not be started: " + p->errorString());
		},
		Qt::QueuedConnection);
	endWithApp(p);
	p->start(ffmpeg, args);
}

void CutterEngine::nextStep()
{
	const QDir work(workDir(current));
	for (; pieceIndex < pieces.size(); pieceIndex++) {
		const QString name = work.filePath(QString("p%1.mkv").arg(pieceIndex, 4, 10, QChar('0')));
		if (made.value(pieceIndex).damaged)
			continue;
		if (!QFileInfo::exists(name) || !QFileInfo::exists(timesOf(name)))
			return makePiece();
		if (checkedPieces.contains(pieceIndex))
			continue;
		/* from before a pause or a restart: read through before it is used */
		return checkPiece(name, pieces[pieceIndex], [this, name](const QString &why) {
			if (why.isEmpty()) {
				checkedPieces.insert(pieceIndex);
			} else {
				log("piece " + QString::number(pieceIndex) + " from before is bad: " + why);
				if (!QFile::remove(name))
					return finishJob(false, "save_failed", "couldn't delete " + name);
			}
			nextStep();
		});
	}
	account();
}

QStringList CutterEngine::ways()
{
	/* the graphics card, then the processor; a fast copy that fails is cut exactly instead,
	 * where the recording is H.264, so the pieces still join */
	const QString enc = encoder();
	if (exact)
		return {enc, "libx264"};
	if (sources.value(pieces[pieceIndex].path).h264)
		return {"copy", enc, "libx264"};
	return {"copy", "copy"};
}

void CutterEngine::makePiece()
{
	const Piece p = pieces[pieceIndex];
	const QString name = QDir(workDir(current)).filePath(QString("p%1.mkv").arg(pieceIndex, 4, 10, QChar('0')));
	/* a name no other run of ffmpeg has */
	const QString tmp = name + "." + token() + ".part";
	const QStringList all = ways();
	const QString how = all.value(std::min<qsizetype>(tries.value(pieceIndex), all.size() - 1));
	const QString times = timesOf(name) + "." + token() + ".part";
	/* two outputs of one reading: the list of the source's packets (readTimes), and the piece */
	QStringList a{"-hide_banner", "-nostdin", "-y", "-loglevel", "error", "-ss", num(p.start), "-i", p.path};
	a << "-map" << "0:v:0" << "-map" << "0:a:0?" << "-c" << "copy" << "-t" << num(p.len) << "-avoid_negative_ts"
	  << "disabled" << "-f" << "framecrc" << times;
	a << "-t" << num(p.len) << "-map" << "0:v:0" << "-map" << "0:a:0?";
	if (how != "copy") {
		a << "-c:v" << how;
		if (how == "libx264")
			a << "-preset" << "veryfast" << "-crf" << "18";
		else if (how == "h264_nvenc")
			a << "-preset" << "p5" << "-rc" << "vbr" << "-cq" << "19" << "-b:v" << "0";
		else if (how == "h264_qsv")
			a << "-global_quality" << "20";
		else if (how == "h264_amf")
			a << "-rc" << "cqp" << "-qp_i" << "18" << "-qp_p" << "20";
		a << "-pix_fmt" << "yuv420p";
		/* the sound stays uncompressed in the pieces and is encoded once at the end, so the
		 * joins make no clicks; among fast copies it stays as recorded, like theirs */
		if (exact)
			a << "-c:a" << "pcm_s16le" << "-ar" << "48000" << "-ac" << "2";
		else
			a << "-c:a" << "copy";
	} else {
		a << "-c" << "copy" << "-avoid_negative_ts" << "make_zero";
	}
	a << "-f" << "matroska" << tmp;
	const qint64 had = QFileInfo(p.path).size(); /* the recording's size when it was read */
	runFfmpeg(a, [this, p, tmp, times, name, how, had](bool ok, const QString &err) {
		if (!ok) {
			QFile::remove(tmp);
			QFile::remove(times);
			if (noSpace(err))
				return finishJob(false, "disk_full", err);
			if (how != "copy" && how != "libx264") {
				/* the graphics card couldn't (busy, or its driver said no): the processor
				 * carries on with this piece and the rest */
				log("graphics card failed: " + err);
				chosenEncoder = "libx264";
				writeStatus(current, QJsonObject{{"encoder", chosenEncoder}});
				tries[pieceIndex]++;
				return nextStep();
			}
			return pieceFailed("recording_unreadable", err);
		}
		/* to its name before it is checked: if the check can't finish, it is checked next
		 * time, like any piece found there */
		QFile::remove(name);
		QFile::remove(timesOf(name));
		QFile list(times);
		if (list.open(QIODevice::WriteOnly | QIODevice::Append))
			list.write("#had " + QByteArray::number(had) + "\n");
		list.close();
		if (!QFile::rename(times, timesOf(name)) || !QFile::rename(tmp, name))
			return finishJob(false, "save_failed", "couldn't rename " + tmp);
		checkPiece(name, p, [this, name, how](const QString &why) {
			if (!why.isEmpty()) {
				QFile::remove(name);
				return pieceFailed("piece_damaged", how + ": " + why);
			}
			checkedPieces.insert(pieceIndex);
			pieceIndex++;
			writeStatus(current, QJsonObject{{"progress",
							  0.9 * pieceIndex / std::max<qsizetype>(1, pieces.size())}});
			nextStep();
		});
	});
}

void CutterEngine::pieceFailed(const QString &code, const QString &detail)
{
	log("piece " + QString::number(pieceIndex) + " failed: " + detail);
	if (++tries[pieceIndex] < ways().size())
		return nextStep();
	const bool h264 = std::all_of(sources.cbegin(), sources.cend(), [](const Source &s) { return s.h264; });
	if (!exact && !h264) {
		/* an exact piece wouldn't join with copies of another codec: all of them, exactly */
		log("this recording can't be copied; the whole clip is cut exactly");
		QDir(workDir(current)).removeRecursively();
		writeStatus(current, QJsonObject{{"state", "waiting"}, {"mode", "exact"}});
		current.clear();
		QTimer::singleShot(0, this, &CutterEngine::tick);
		return;
	}
	whyPiece(code, detail);
}

void CutterEngine::whyPiece(const QString &code, const QString &detail)
{
	/* every way failed: find out what it is before saying anything */
	const Piece p = pieces[pieceIndex];
	if (!QFileInfo::exists(p.path))
		return fail("missing", "recording_missing", whyGone(p.path), detail);
	if (openTrouble(p.path) != Trouble::None)
		return cantOpen(p.path, detail);
	if (writeError(workDir(current)) != 0)
		return finishJob(false, "save_failed", detail);
	if (keepWaiting(p.path, std::numeric_limits<double>::infinity()))
		return waitForRecording(p.path, std::numeric_limits<double>::infinity(), detail);
	/* the recording itself, decoded where the piece is */
	runFfmpeg({"-hide_banner", "-nostdin", "-v", "error", "-ss", num(p.start), "-i", p.path, "-t", num(p.len),
		   "-map", "0:v:0", "-map", "0:a:0?", "-f", "null", "-"},
		  [this, p, code, detail](bool ok, const QString &err) {
			  bool bad = !ok;
			  for (const QString &line : err.split('\n', Qt::SkipEmptyParts))
				  bad |= !line.contains("File ended prematurely") && !line.contains("Last message");
			  const QString from = at(p.start), to = upTo((p.start + p.len));
			  if (bad) {
				  /* left out, and said; the video fails only if nothing else is left */
				  log("damaged, left out: " + err);
				  made[pieceIndex] = {};
				  made[pieceIndex].damaged = true;
				  return nextStep();
			  }
			  if (code != "piece_damaged")
				  return finishJob(false, "other", detail);
			  finishJob(false, code, detail,
				    QString("The PC couldn't make a clean copy of the recording between %1 and %2, "
					    "though that part plays. Extract again, and if it fails again, look at "
					    "Details on the PC.")
					    .arg(from, to));
		  });
}

void CutterEngine::checkPiece(const QString &file, const Piece &piece, std::function<void(const QString &)> then,
			      std::shared_ptr<PacketList> list)
{
	/* what the source had there: a gap in it is not the piece's fault */
	if (!list) {
		list = std::make_shared<PacketList>();
		list->start = piece.start;
		list->len = piece.len;
	}
	const int more = list->read(timesOf(file));
	if (more > 0) {
		QTimer::singleShot(0, this, [this, file, piece, then, list, mine = run] {
			if (mine == run && !current.isEmpty())
				checkPiece(file, piece, then, list);
		});
		return;
	}
	if (more < 0)
		return then("there is no list of what was there");
	Made source;
	source.picture = list->picture;
	source.sound = list->sound;
	source.had = list->had;
	source.soundHole = list->soundHole;
	double reach = 0;
	for (const Spans &spans : {source.picture, source.sound})
		if (!spans.isEmpty())
			reach = std::max(reach, spans.last().second - piece.start);
	const int index = pieceIndex;
	if (total(source.picture) < 0.1 && total(source.sound) < 0.1) {
		/* nothing was recorded there: no piece to join */
		made[index] = {};
		return then({});
	}
	/* every packet is read (nothing is decoded), so damage further in shows too */
	probeJob({"-v", "error", "-count_packets", "-show_entries", "format=duration:stream=codec_type,nb_read_packets",
		  "-of", "json", file},
		 [this, piece, source, reach, index, then](bool ok, const QByteArray &out, const QString &err) {
			 const QJsonObject o = QJsonDocument::fromJson(out).object();
			 const double got = o.value("format").toObject().value("duration").toString().toDouble();
			 int frames = 0;
			 bool picture = false, sound = false;
			 for (const QJsonValue &v : o.value("streams").toArray()) {
				 const QJsonObject st = v.toObject();
				 if (st.value("codec_type").toString() == "video") {
					 picture = true;
					 frames = st.value("nb_read_packets").toString().toInt();
				 }
				 sound |= st.value("codec_type").toString() == "audio";
			 }
			 const double slack = std::max(0.6, piece.len * 0.02);
			 /* fast copies start at the key frame before: the slack check() gives them */
			 const double under = exact ? slack : 1.0, over = exact ? slack : 11.0;
			 /* "[matroska…" is the container complaining; a decoder's grumbles are not damage */
			 if (!ok || err.contains("[matroska"))
				 return then("it can't be read: " + err);
			 if (!picture || (!frames && total(source.picture) >= 0.5))
				 return then("it has no picture");
			 if (!source.sound.isEmpty() && !sound)
				 return then("it has no sound");
			 /* a fast copy with no picture there leads in from however far back the last one was */
			 if (got < reach - under || (got > piece.len + over && (exact || !source.picture.isEmpty())))
				 return then(QString("it is %1 s long; it should be %2 s").arg(num(got), num(reach)));
			 made[index] = source;
			 /* a fast copy leads in with the last picture there is, and holds it */
			 made[index].leadsIn = !exact && frames > 0 && got <= piece.len + over;
			 then({});
		 });
}

void CutterEngine::join()
{
	/* every piece is there: join them into the video */
	const QDir work(workDir(current));
	QFile list(work.filePath("list.txt"));
	if (!list.open(QIODevice::WriteOnly | QIODevice::Truncate))
		return finishJob(false, "save_failed", "couldn't write in " + work.path());
	for (int i = 0; i < pieces.size(); i++)
		if (!made[i].picture.isEmpty() || !made[i].sound.isEmpty())
			list.write(QString("file 'p%1.mkv'\n").arg(i, 4, 10, QChar('0')).toUtf8());
	list.close();
	/* the stretches of the parts with nothing in them; a hole in the sound with more after it is
	 * filled with silence, or a player would run the rest early. Also a short one: they add up */
	allowance = 0;
	bool soundGap = std::any_of(made.cbegin(), made.cend(), [](const Made &m) { return m.soundHole; });
	for (const Range &r : parts) {
		Spans any, sound;
		for (int i = 0; i < pieces.size(); i++)
			if (pieces[i].path == r.path) {
				any += made[i].picture;
				any += made[i].sound;
				sound += made[i].sound;
			}
		any = within(joinedUp(any), r.start, r.end);
		allowance += std::max(0.0, r.end - r.start - total(any) - 0.1);
		const Spans heard = within(joinedUp(sound, kSoundHole), r.start, r.end);
		double reached = r.start;
		for (const auto &h : heard) {
			/* the sound may start a little after the part does */
			soundGap |= h.first - reached > (reached == r.start ? 0.1 : kSoundHole);
			reached = h.second;
		}
	}
	out = outputFor(job);
	QDir().mkpath(QFileInfo(out).absolutePath());
	joined = work.filePath("video." + token() + ".mp4");
	QStringList a{"-hide_banner", "-nostdin",      "-y",   "-loglevel", "error", "-f",     "concat", "-safe", "0",
		      "-i",           list.fileName(), "-map", "0:v:0",     "-map",  "0:a:0?", "-c:v",   "copy"};
	if (soundGap)
		a << "-af" << "aresample=async=1:min_hard_comp=0.01:first_pts=0";
	if (exact || soundGap)
		a << "-c:a" << "aac" << "-b:a" << "192k";
	else
		a << "-c:a" << "copy";
	a << "-movflags" << "+faststart" << "-metadata" << ("title=" + job.value("title").toString());
	if (job.contains("note"))
		a << "-metadata" << ("comment=" + job.value("note").toString());
	a << "-f" << "mp4" << joined;
	writeStatus(current, QJsonObject{{"state", "checking"}, {"progress", 0.95}});
	runFfmpeg(a, [this](bool ok, const QString &err) {
		if (ok && !err.contains("[matroska"))
			return check();
		QFile::remove(joined);
		if (noSpace(err))
			return finishJob(false, "disk_full", err);
		if (!joinAgain(err))
			finishJob(false, writeError(workDir(current)) ? "save_failed" : "other",
				  "joining failed: " + err);
	});
}

bool CutterEngine::joinAgain(const QString &why)
{
	if (joinedAgain)
		return false;
	joinedAgain = true;
	log("joining failed, every piece is checked: " + why);
	checkedPieces.clear();
	pieceIndex = 0;
	writeStatus(current, QJsonObject{{"state", "cutting"}});
	nextStep();
	return true;
}

void CutterEngine::log(const QString &line)
{
	const QString path = QDir(BoothFiles::root()).filePath("cutter/work/log.txt");
	QDir().mkpath(QFileInfo(path).absolutePath());
	QFile f(path);
	/* kept to half a megabyte: the newer half stays */
	if (f.size() > 512 * 1024 && f.open(QIODevice::ReadOnly)) {
		f.seek(f.size() - 256 * 1024);
		const QByteArray rest = f.readAll();
		f.close();
		if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
			f.write(rest);
			f.close();
		}
	}
	if (f.open(QIODevice::WriteOnly | QIODevice::Append))
		f.write(QString("%1 job %2: %3\n")
				.arg(QDateTime::currentDateTime().toString("yyyy-MM-dd HH:mm:ss"), current, line)
				.toUtf8());
}

QProcess *CutterEngine::runProbe(const QStringList &args,
				 std::function<void(Probe, const QByteArray &, const QString &)> then)
{
	auto *p = new QProcess(this);
	/* counting a long piece's packets reads all of it: time enough even at 5 MB/s, twice over */
	auto *limit = new QTimer(p);
	limit->setSingleShot(true);
	auto tooLong = std::make_shared<bool>(false);
	connect(limit, &QTimer::timeout, p, [p, tooLong] {
		*tooLong = true;
		p->kill();
	});
	auto done = [p, then, tooLong] {
		p->deleteLater();
		const Probe how = p->error() == QProcess::FailedToStart                           ? Probe::Missing
				  : *tooLong                                                      ? Probe::TooLong
				  : p->exitStatus() == QProcess::NormalExit && p->exitCode() == 0 ? Probe::Ok
												  : Probe::Bad;
		then(how, p->readAllStandardOutput(),
		     how == Probe::Missing ? p->errorString()
					   : QString::fromUtf8(p->readAllStandardError()).right(2000).trimmed());
	};
	connect(p, &QProcess::finished, this, done);
	/* queued: never from inside start(), before the caller has the process */
	connect(
		p, &QProcess::errorOccurred, this,
		[done](QProcess::ProcessError e) {
			if (e == QProcess::FailedToStart)
				done();
		},
		Qt::QueuedConnection);
	endWithApp(p);
	const qint64 size = QFileInfo(args.last()).size();
	p->start(ffprobe, args);
	limit->start(int(std::min<qint64>(probeBaseMs + size / 2500, 24 * 3600 * 1000)));
	return p;
}

void CutterEngine::probeJob(const QStringList &args,
			    std::function<void(bool, const QByteArray &, const QString &)> then)
{
	const quint64 mine = run;
	checkProc = runProbe(args, [this, mine, then, args](Probe how, const QByteArray &out, const QString &err) {
		/* only for the run that asked: a pause and resume of the same video is another run */
		if (mine != run || current.isEmpty())
			return;
		if (how == Probe::Missing)
			return finishJob(false, "tools_missing", "ffprobe could not be started: " + err);
		if (how == Probe::TooLong) {
			const QString said = "reading took too long, tried again later: " + args.last();
			if (++unanswered[current] < 3)
				return putOff({}, {}, said, 60000);
			return fail("failed", "too_slow",
				    "Reading the recording took too long three times, so the PC gave up. Check the "
				    "drive it is on, then extract again.",
				    said);
		}
		then(how == Probe::Ok, out, err);
	});
}

/* the picture of a finished video, as ffprobe is asked for it */
static QStringList pictureOf(const QString &file)
{
	return {"-v", "error", "-show_entries", BoothFiles::kProbeEntries, "-of", "json", file};
}

void CutterEngine::check()
{
	probeJob(pictureOf(joined), [this](bool, const QByteArray &probe, const QString &) { checked(probe); });
}

namespace {
/* a video's picture with the file's size */
QJsonObject withBytes(QJsonObject video, const QString &path)
{
	if (!video.isEmpty())
		video["bytes"] = QFileInfo(path).size();
	return video;
}
} // namespace

void CutterEngine::probeNext()
{
	if (mediaProc)
		return;
	/* one that couldn't be read is tried again after a while, each time longer; after five it is
	 * left alone until the file changes */
	auto may = [this](const QString &path) {
		if (path.isEmpty() || !QFileInfo::exists(path))
			return false;
		const Unread u = unread.value(path);
		return !u.times || (now() >= u.next && (u.times < 5 || u.stamp != BoothFiles::fileStamp(path)));
	};
	/* [use] gets the picture and size of [path] as it was asked about */
	auto look = [this](const QString &path, std::function<bool(const QJsonObject &)> use) {
		const QString stamp = BoothFiles::fileStamp(path);
		const qint64 size = QFileInfo(path).size();
		mediaProc = runProbe(pictureOf(path),
				     [this, path, stamp, size, use](Probe, const QByteArray &probe, const QString &) {
					     mediaProc = nullptr;
					     /* another file at that name by now: the answer isn't about it */
					     if (BoothFiles::fileStamp(path) != stamp)
						     return;
					     QJsonObject video = BoothFiles::videoOf(probe);
					     if (!video.isEmpty())
						     video["bytes"] = size;
					     if (video.isEmpty() || !use(video)) {
						     Unread &u = unread[path];
						     u.times++;
						     u.stamp = stamp;
						     u.next = now() + (probeRetryMs << std::min(u.times - 1, 6));
						     return;
					     }
					     unread.remove(path);
					     probeNext();
				     });
	};
	/* a recording's picture, kept by its name */
	auto recording = [&](const QString &file, const QString &path) {
		if (!may(path))
			return false;
		look(path, [this, file](QJsonObject video) {
			video.remove("bytes");
			if (!BoothFiles::writeJson(QDir(BoothFiles::media()).filePath(file + ".json"),
						   QJsonObject{{"video", video}}))
				return false;
			QFile::remove(QDir(BoothFiles::mediaWanted()).filePath(file + ".json"));
			emit changed();
			return true;
		});
		return true;
	};
	const QDir wanted(BoothFiles::mediaWanted());
	for (const QString &name : wanted.entryList({"*.json"}, QDir::Files)) {
		const QString file = name.chopped(5);
		if (!BoothFiles::recordingVideo(file).isEmpty()) {
			QFile::remove(wanted.filePath(name));
			continue;
		}
		if (recording(file, locate(BoothFiles::readJson(wanted.filePath(name)).value("path").toString())))
			return;
	}
	for (const QJsonValue &v : jobs()) {
		const QJsonObject j = v.toObject();
		const QString id = j.value("id").toString(), state = j.value("state").toString();
		if (state == "cancelled")
			continue;
		if (j.value("kind").toString() != "phone") {
			const QJsonObject source = j.value("sources").toArray().at(0).toObject();
			const QString file = j.value("file").toString();
			if (!file.isEmpty() && BoothFiles::recordingVideo(file).isEmpty() &&
			    recording(file, locate(source.value("path").toString())))
				return;
		}
		/* a video finished before its size was noted */
		const QString output = j.value("output").toString();
		if (state != "done" || status(id).value("video").toObject().contains("bytes") || !may(output))
			continue;
		look(output, [this, id](const QJsonObject &video) {
			if (status(id).value("state").toString() == "done" &&
			    QFileInfo::exists(QDir(BoothFiles::jobs()).filePath(id + ".json")))
				writeStatus(id, QJsonObject{{"video", video}});
			return true;
		});
		return;
	}
}

void CutterEngine::checked(const QByteArray &probe)
{
	const QJsonObject o = QJsonDocument::fromJson(probe).object();
	const double got = o.value("format").toObject().value("duration").toString().toDouble();
	bool video = false, sound = false;
	for (const QJsonValue &s : o.value("streams").toArray()) {
		video |= s.toObject().value("codec_type").toString() == "video";
		sound |= s.toObject().value("codec_type").toString() == "audio";
	}
	/* Fast copies start at the key frame before the clip, so they may run a few seconds long */
	const double under = exact ? std::max(0.6, expected * 0.02) : 1.0 * parts.size();
	const double over = exact ? std::max(0.6, expected * 0.02) : 10.0 * parts.size() + 1.0;
	const QString length = QString("the video is %1 s long; it should be %2 s").arg(num(got), num(expected));
	if (!video)
		return finishJob(false, "no_picture", "the video has no picture",
				 "The video came out without a picture, though the recording has one there. Extract "
				 "again, and if it happens again, look at Details on the PC.");
	if (!sound)
		return finishJob(false, "no_sound", "the video has no sound",
				 "The video came out without sound, though the recording has sound there. Extract "
				 "again, and if it happens again, look at Details on the PC.");
	/* a video may be shorter by what the recording didn't have; a piece for a phone's video must
	 * be that piece */
	if (job.value("kind").toString() == "piece" && got < expected - under && allowance > 0)
		return fail("failed", "not_captured",
			    warningNow.isEmpty() ? QString("Part of this piece isn't in the recording.") : warningNow,
			    length);
	if (got < expected - under - allowance || got > expected + over) {
		/* ffmpeg may join past a bad piece and only warn */
		if (!joinAgain(length))
			finishJob(false, "wrong_length", length,
				  QString("The video came out %1 long instead of %2. Extract again, and if it happens "
					  "again, look at Details on the PC.")
					  .arg(lengthOf(got), lengthOf(expected)));
		return;
	}
	madeVideo = BoothFiles::videoOf(probe);
	if (allowance > 0.5)
		expected = got; /* the length noted is the made video's */
	const QString folder = QFileInfo(out).absolutePath();
	if (!oneDrive(workDir(current), folder) && QFileInfo(joined).absolutePath() != folder) {
		/* a rename can't cross drives, and a copy here would hold the window: it is copied in
		 * the background to a name beside its own, then renamed there */
		const QDir videos(folder);
		for (const QString &name : videos.entryList({QFileInfo(out).fileName() + ".*.part"}, QDir::Files))
			QFile::remove(videos.filePath(name));
		return copyAcross(out + "." + token() + ".part", [this] { save(); });
	}
	save();
}

void CutterEngine::copyAcross(const QString &to, std::function<void()> then)
{
	const QString from = joined;
	const quint64 mine = run;
	auto stop = std::make_shared<std::atomic<bool>>(false);
	auto said = std::make_shared<QString>(); /* empty: copied whole */
	stopCopy = stop;
	copier = QThread::create([from, to, stop, said] {
		QFile in(from), copy(to);
		if (!in.open(QIODevice::ReadOnly) || !copy.open(QIODevice::WriteOnly)) {
			*said = copy.errorString();
			return;
		}
		while (!in.atEnd() && !stop->load()) {
			const QByteArray chunk = in.read(4 * 1024 * 1024);
			if (chunk.isEmpty() || copy.write(chunk) != chunk.size())
				break;
		}
		if (!copy.flush() || copy.size() != in.size())
			*said = "copied " + QString::number(copy.size()) + " bytes of " + QString::number(in.size()) +
				": " + copy.errorString();
	});
	copier->setParent(this);
	connect(copier, &QThread::finished, this, [this, t = copier.data(), mine, to, said, then] {
		t->deleteLater();
		if (mine != run) {
			QFile::remove(to);
			return;
		}
		if (!said->isEmpty()) {
			const qint64 room = freeBytes(QFileInfo(to).absolutePath()), need = QFileInfo(joined).size();
			QFile::remove(to);
			return finishJob(false,
					 noSpace(*said) || (room >= 0 && room < need) ? "disk_full" : "save_failed",
					 *said);
		}
		joined = to;
		then();
	});
	copier->start();
}

void CutterEngine::save()
{
	const QString to = place(joined);
	if (to.isEmpty()) {
		if (!joined.startsWith(workDir(current)))
			QFile::remove(joined);
		return finishJob(false, "save_failed", "couldn't save " + out);
	}
	out = to;
	finishJob(true);
}

QString CutterEngine::place(const QString &made)
{
	namespace fs = std::filesystem;
	/* every job that has a video, by where it says it is */
	struct Claim {
		QString id;
		bool sameClip;
	};
	QHash<QString, QList<Claim>> claims;
	const QDir dir(BoothFiles::jobs());
	for (const QString &name : dir.entryList({"*.json"}, QDir::Files)) {
		const QJsonObject j = BoothFiles::readJson(dir.filePath(name));
		const QString id = j.value("id").toString(), output = status(id).value("output").toString();
		if (!output.isEmpty())
			claims[BoothFiles::pathKey(output)].append(
				{id, j.value("file") == job.value("file") && j.value("clipId") == job.value("clipId")});
	}
	const auto anothers = [&claims](const QString &path) {
		for (const Claim &c : claims.value(BoothFiles::pathKey(path)))
			if (!c.sameClip)
				return true;
		return false;
	};
	const auto free = [&anothers](const QString &path) {
		return !QFileInfo::exists(path) && !anothers(path);
	};
	const auto on = [](const QString &path) {
		return QFileInfo(path).filesystemAbsoluteFilePath();
	};
	const QFileInfo plain(out);
	const auto numbered = [&plain](int k) {
		return k < 2 ? plain.absoluteFilePath()
			     : plain.absoluteDir().filePath(
				       QString("%1 (%2).mp4").arg(plain.completeBaseName()).arg(k));
	};
	/* the second name of the video at [path], if it was given one and stopped there */
	const auto earlier = [](const QString &path, int k) {
		const QFileInfo fi(path);
		return fi.absoluteDir().filePath(QString("%1 (earlier %2).mp4").arg(fi.completeBaseName()).arg(k));
	};
	const auto same = [&on](const QString &a, const QString &b) {
		std::error_code ec;
		return QFileInfo::exists(a) && QFileInfo::exists(b) && fs::equivalent(on(a), on(b), ec);
	};

	/* this clip's name: the first that no other clip's job has, and no file of unknown origin */
	QString to, older;
	bool named = false; /* the video there has its second name already */
	for (int k = 1; k < 1000 && to.isEmpty(); k++) {
		const QString name = numbered(k);
		if (anothers(name))
			continue;
		for (int e = 1; e < 100 && !named; e++)
			if (same(name, earlier(name, e))) {
				older = earlier(name, e);
				named = true;
			}
		if (!QFileInfo::exists(name) || named || claims.contains(BoothFiles::pathKey(name)))
			to = name;
	}
	if (to.isEmpty())
		return {};

	/* An earlier video of this clip makes room. It gets its second name first, then the jobs
	 * are told, and only then the first name goes: stopped anywhere, every job still finds it. */
	if (QFileInfo::exists(to)) {
		for (int e = 1; e < 100 && older.isEmpty(); e++)
			if (free(earlier(to, e)))
				older = earlier(to, e);
		std::error_code ec;
		if (!named && !older.isEmpty()) {
			fs::create_hard_link(on(to), on(older), ec);
			named = !ec; /* a disk without them (FAT): the earlier video stays as it is */
		}
		bool told = named;
		for (const Claim &c : claims.value(BoothFiles::pathKey(to))) {
			if (!told)
				break;
			QJsonObject s = status(c.id);
			s["output"] = older;
			told = BoothFiles::writeJson(QDir(BoothFiles::status()).filePath(c.id + ".json"), s);
		}
		if (!told || !QFile::remove(to)) {
			/* it stays where it is; the new one takes another name */
			for (int k = 2; k < 1000 && !free(to); k++)
				to = numbered(k);
		}
	}
	return free(to) && QFile::rename(made, to) ? to : QString();
}

void CutterEngine::settleLost()
{
	for (const QString &id : BoothFiles::lostVideos()) {
		if (id == current)
			continue;
		const QString jobFile = QDir(BoothFiles::jobs()).filePath(id + ".json");
		if (BoothFiles::readJson(jobFile).value("kind").toString() == "phone") {
			/* a copy made from it may show the other clip: made again when asked for */
			QFile::remove(QDir(BoothFiles::phoneCopies()).filePath(id + ".mp4"));
			QFile::remove(jobFile);
			QFile::remove(QDir(BoothFiles::status()).filePath(id + ".json"));
			emit changed();
		} else {
			/* copies whose job is gone already */
			const QDir copies(BoothFiles::phoneCopies());
			for (const QString &name : copies.entryList({id + "-*.mp4"}, QDir::Files))
				QFile::remove(copies.filePath(name));
			writeStatus(id, BoothFiles::asLost(status(id)));
		}
	}
}

void CutterEngine::finishJob(bool ok, const QString &code, const QString &detail, const QString &words)
{
	const QString id = current;
	if (ok) {
		QDir(workDir(id)).removeRecursively();
		const double margin = job.contains("margin") ? job.value("margin").toDouble() : settings.marginSec;
		writeStatus(id, QJsonObject{{"state", "done"},
					    {"progress", 1.0},
					    {"output", out},
					    {"video", withBytes(madeVideo, out)},
					    {"error", QJsonValue()},
					    {"errorCode", QJsonValue()},
					    {"detail", QJsonValue()},
					    {"missing", missingNow.isEmpty() ? QJsonValue() : QJsonValue(missingNow)},
					    {"warning", warningNow.isEmpty() ? QJsonValue() : QJsonValue(warningNow)},
					    {"length", expected},
					    {"margin", margin},
					    /* when this video was written; later writes leave it alone */
					    {"finished", now()}});
		unanswered.remove(id);
		QJsonObject j = job;
		j["output"] = out;
		current.clear();
		emit finished(j);
	} else if (code == "disk_full") {
		return waitForSpace(detail);
	} else {
		log(code + ": " + detail);
		/* once more from the start, where that can help */
		static const QStringList mayPass{"save_failed", "wrong_length", "no_sound", "no_picture", "other"};
		const bool again = attempt == 0 && mayPass.contains(code);
		const QString said = !words.isEmpty()        ? words
				     : code == "save_failed" ? whySaveFailed()
							     : BoothFiles::plainError(code);
		QDir(workDir(id)).removeRecursively();
		QJsonObject s{{"state", again ? "waiting" : "failed"},
			      {"error", said},
			      {"errorCode", code},
			      {"detail", detail},
			      {"missing", QJsonValue()},
			      {"warning", QJsonValue()}};
		if (again)
			s["attempt"] = 1;
		writeStatus(id, s);
		current.clear();
	}
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::stopRun()
{
	/* whatever still answers was asked by this run, which is over */
	run++;
	for (QProcess *p : {proc.data(), checkProc.data()})
		if (p && p->state() != QProcess::NotRunning) {
			killed.insert(current, p);
			p->kill();
		}
	if (stopCopy)
		stopCopy->store(true);
	current.clear();
}

/* ---------------- the person's actions ---------------- */

void CutterEngine::cancel(const QString &id)
{
	if (id == current) {
		stopRun();
	}
	QDir(workDir(id)).removeRecursively();
	writeStatus(id, QJsonObject{{"state", "cancelled"}});
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::setPaused(const QString &id, bool paused)
{
	if (paused && id == current) {
		stopRun();
		/* its finished pieces stay: it carries on from there */
	}
	writeStatus(id, QJsonObject{{"state", paused ? "paused" : "waiting"}});
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::retry(const QString &id)
{
	later.remove(id);
	unanswered.remove(id);
	held.remove(id);
	writeStatus(id, QJsonObject{{"state", "waiting"},
				    {"attempt", 0},
				    {"error", QJsonValue()},
				    {"errorCode", QJsonValue()},
				    {"detail", QJsonValue()},
				    {"reason", QJsonValue()},
				    {"missing", QJsonValue()},
				    {"warning", QJsonValue()}});
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::moveJob(const QString &id, int delta)
{
	{
		/* from reading the order to writing it, so a phone's can't come in between */
		QLockFile lock(BoothFiles::settingsLock());
		BoothFiles::lockSettings(lock);
		settings.order = CutterSettings::load().order; /* from where it is now */
		QStringList order;
		for (const QJsonValue &v : jobs())
			order << v.toObject().value("id").toString();
		const int i = int(order.indexOf(id));
		const int to = std::clamp(i + delta, 0, int(order.size()) - 1);
		if (i < 0 || to == i)
			return;
		order.move(i, to);
		settings.order = order;
		settings.write(true);
	}
	emit changed();
}

void CutterEngine::moveJobTo(const QString &id, const QString &above, const QString &below)
{
	{
		QLockFile lock(BoothFiles::settingsLock());
		BoothFiles::lockSettings(lock);
		settings.order = CutterSettings::load().order; /* a phone may have moved things */
		QStringList order, waiting;
		for (const QJsonValue &v : jobs()) {
			const QJsonObject j = v.toObject();
			const QString st = j.value("state").toString();
			order << j.value("id").toString();
			if (st == "waiting" || st == "paused")
				waiting << j.value("id").toString();
		}
		if (!waiting.removeOne(id))
			return; /* being made, done or gone meanwhile */
		QStringList moved = order;
		moved.removeOne(id);
		qsizetype to = moved.size(); /* let go below them all */
		if (!below.isEmpty()) {
			if (above.isEmpty())
				to = waiting.isEmpty() ? to : moved.indexOf(waiting.first());
			else if (moved.contains(above))
				to = moved.indexOf(above) + 1;
			else if (moved.contains(below))
				to = moved.indexOf(below);
			else
				return;
		}
		moved.insert(to, id);
		if (moved == order)
			return;
		settings.order = moved;
		settings.write(true);
	}
	emit changed();
}

void CutterEngine::setMoved(const QString &oldPath, const QString &newPath)
{
	settings.moved[oldPath] = newPath;
	settings.save();
	for (const QJsonValue &v : jobs()) {
		const QJsonObject j = v.toObject();
		if (j.value("state").toString() == "missing")
			writeStatus(j.value("id").toString(), QJsonObject{{"state", "waiting"},
									  {"error", QJsonValue()},
									  {"errorCode", QJsonValue()},
									  {"detail", QJsonValue()},
									  {"reason", QJsonValue()}});
	}
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::setPausedAll(bool paused)
{
	settings.pausedAll = paused;
	settings.save();
	if (paused && !current.isEmpty()) {
		const QString id = current;
		stopRun();
		writeStatus(id, QJsonObject{{"state", "waiting"}});
	}
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::startPhoneCopy()
{
	/* where the video is now, not where it was when the copy was asked for */
	const QJsonObject of = status(job.value("of").toString());
	if (!of.isEmpty())
		job["input"] = of.value("output").toString();
	const QString in = job.value("input").toString();
	out = job.value("output").toString();
	probeJob(pictureOf(in), [this, in](bool, const QByteArray &probe, const QString &) {
		const QJsonObject video = BoothFiles::videoOf(probe);
		const int side = std::min(video.value("w").toInt(), video.value("h").toInt());
		if (side <= 0 && QFileInfo::exists(in))
			return fail("failed", "video_unreadable",
				    "The PC can't read the video this copy is made from. Extract the video again.", in);
		if (side <= 0 || job.value("height").toInt(720) < side)
			return makePhoneCopy();
		/* no larger than asked for: the video itself goes to the phone, never an enlarged one */
		copyMissing();
		writeStatus(current, QJsonObject{{"state", "done"},
						 {"progress", 1.0},
						 {"output", in},
						 {"original", true},
						 {"video", withBytes(video, in)},
						 {"error", QJsonValue()},
						 {"errorCode", QJsonValue()}});
		QJsonObject j = job;
		j["output"] = in;
		current.clear();
		emit finished(j);
		QTimer::singleShot(0, this, &CutterEngine::tick);
	});
}

void CutterEngine::copyMissing()
{
	/* a smaller copy lacks what the video it is made from lacks */
	const QJsonObject of = status(job.value("of").toString());
	writeStatus(
		current,
		QJsonObject{{"missing", of.value("missing").toArray().isEmpty() ? QJsonValue() : of.value("missing")},
			    {"warning", of.value("warning").isString() ? of.value("warning") : QJsonValue()}});
}

void CutterEngine::makePhoneCopy()
{
	/* a smaller copy of a finished video, for a phone: on the graphics card where it can */
	const QString in = job.value("input").toString();
	out = job.value("output").toString();
	if (in.isEmpty() || !QFileInfo::exists(in) || out.isEmpty()) {
		return fail("missing", "video_missing",
			    "The video this copy is made from was moved or deleted. Extract the video again.",
			    "the video to copy is gone: " + in);
	}
	needBytes = QFileInfo(in).size();
	needFolder = QFileInfo(out).absolutePath();
	copyMissing();
	didWork = true;
	const int size = job.value("height").toInt(720); /* the shorter side's length */
	statusLine = tr("Making a copy for a phone, %1p: %2").arg(size).arg(job.value("title").toString());
	const QString enc = encoder();
	writeStatus(current, QJsonObject{{"state", "cutting"},
					 {"progress", 0.1},
					 {"encoder", enc},
					 {"error", QJsonValue()},
					 {"errorCode", QJsonValue()},
					 {"detail", QJsonValue()}});
	/* a name of its own; what an earlier run left goes, unless it is still held */
	const QDir folder(QFileInfo(out).absolutePath());
	for (const QString &name : folder.entryList({QFileInfo(out).fileName() + ".*part.mp4"}, QDir::Files))
		QFile::remove(folder.filePath(name));
	const QString tmp = out + "." + token() + ".part.mp4";
	QStringList a{
		"-hide_banner", "-nostdin", "-y", "-loglevel", "error", "-i", in, "-map", "0:v:0", "-map", "0:a:0?",
		/* the size counts on the shorter side (an upright video's width); even numbers,
		       * never enlarged */
		"-vf",
		QString("scale='if(gte(iw,ih),-2,trunc(min(%1,iw)/2)*2)':'if(gte(iw,ih),trunc(min(%1,ih)/2)*2,-2)'")
			.arg(size),
		"-c:v", enc};
	if (enc == "libx264")
		a << "-preset" << "veryfast" << "-crf" << "23";
	else if (enc == "h264_nvenc")
		a << "-preset" << "p5" << "-rc" << "vbr" << "-cq" << "24" << "-b:v" << "0";
	else if (enc == "h264_qsv")
		a << "-global_quality" << "25";
	else if (enc == "h264_amf")
		a << "-rc" << "cqp" << "-qp_i" << "23" << "-qp_p" << "25";
	/* quality as above, within what suits the size, so a busy picture can't make a huge file */
	const int kbps = size >= 1440 ? 12000 : size >= 1080 ? 8000 : size >= 720 ? 4000 : size >= 480 ? 2000 : 1000;
	a << "-maxrate" << QString("%1k").arg(kbps) << "-bufsize" << QString("%1k").arg(2 * kbps);
	a << "-pix_fmt" << "yuv420p" << "-c:a" << "aac" << "-b:a"
	  << (size >= 1080  ? "160k"
	      : size >= 720 ? "128k"
			    : "96k")
	  << "-movflags" << "+faststart" << tmp;
	runFfmpeg(a, [this, tmp, enc](bool ok, const QString &err) {
		const auto failed = [this, tmp, enc](const QString &code, const QString &detail) {
			QFile::remove(tmp);
			if (code == "disk_full")
				return waitForSpace(detail);
			if (enc != "libx264") {
				chosenEncoder = "libx264";
				return makePhoneCopy();
			}
			log("phone copy failed: " + detail);
			writeStatus(current,
				    QJsonObject{{"state", "failed"},
						{"errorCode", code},
						{"error", code == "save_failed" ? whySaveFailed()
										: BoothFiles::plainError(code)},
						{"detail", detail}});
			current.clear();
			QTimer::singleShot(0, this, &CutterEngine::tick);
		};
		if (!ok)
			return failed(noSpace(err) ? "disk_full" : "other", err);
		/* read before it is used; done once its picture and size are known, so "video ready"
		 * says them */
		probeJob(pictureOf(tmp), [this, tmp, failed](bool, const QByteArray &probe, const QString &) {
			const QJsonObject video = BoothFiles::videoOf(probe);
			if (video.isEmpty())
				return failed("other", "the copy can't be read");
			QFile::remove(out);
			if (!QFile::rename(tmp, out))
				return failed("save_failed", "couldn't rename " + tmp);
			writeStatus(current, QJsonObject{{"state", "done"},
							 {"progress", 1.0},
							 {"output", out},
							 {"video", withBytes(video, out)},
							 {"error", QJsonValue()},
							 {"errorCode", QJsonValue()},
							 {"detail", QJsonValue()}});
			QJsonObject j = job;
			j["output"] = out;
			current.clear();
			emit finished(j);
			QTimer::singleShot(0, this, &CutterEngine::tick);
		});
	});
}
