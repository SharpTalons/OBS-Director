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
#include <QRegularExpression>
#include <QStandardPaths>
#include <QStorageInfo>

#include <algorithm>
#include <cmath>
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
} // namespace

/* ---------------- settings ---------------- */

QString CutterSettings::path()
{
	return QDir(BoothFiles::root()).filePath("cutter/settings.json");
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

void CutterSettings::save() const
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
	o["startWithWindows"] = startWhen == "windows";
	o["startWhen"] = startWhen;
	o["pausedAll"] = pausedAll;
	o["backupDir"] = backupDir;
	o["lastBackup"] = lastBackup;
	o["moved"] = moved;
	o["order"] = QJsonArray::fromStringList(order);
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
	connect(&timer, &QTimer::timeout, this, &CutterEngine::tick);
}

CutterEngine::~CutterEngine()
{
	if (proc) {
		proc->kill();
		proc->waitForFinished(2000);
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
		for (const char *k : {"progress", "output", "error", "reason", "updated", "attempt", "encoder"})
			if (s.contains(k))
				j[k] = s.value(k);
		if (s.contains("when"))
			j["when"] = s.value("when");
		all << j;
	}
	const QStringList order = settings.order;
	std::sort(all.begin(), all.end(), [&order](const QJsonObject &a, const QJsonObject &b) {
		const qsizetype ia = order.indexOf(a.value("id").toString()),
				ib = order.indexOf(b.value("id").toString());
		if (ia != ib)
			return (ia < 0 ? qsizetype(INT_MAX) : ia) < (ib < 0 ? qsizetype(INT_MAX) : ib);
		return a.value("created").toInteger() < b.value("created").toInteger();
	});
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
	connect(p, &QProcess::errorOccurred, this, [done](QProcess::ProcessError e) {
		if (e == QProcess::FailedToStart)
			done(false);
	});
	p->start(ffmpeg, {"-hide_banner", "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i",
			  "color=c=black:s=320x240:d=0.3", "-c:v", kGpuEncoders[i], "-f", "null", "-"});
	limit->start(20000);
}

QList<CutterEngine::Range> CutterEngine::ranges(const QJsonObject &j, QString *missing) const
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
		/* the extra time goes only on the video's two ends, not where two files join; a missing
		 * part of a phone's video ("piece") has none, so it fits exactly */
		const double margin = j.contains("margin") ? j.value("margin").toDouble() : settings.marginSec;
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
			if (k.first > at)
				out.append({path, at, std::min(k.first, b)});
			at = std::max(at, k.second);
		}
		if (b - at > 0.05)
			out.append({path, at, b});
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
	if (!current.isEmpty() || probing)
		return;
	settings.order = CutterSettings::load().order; /* the window may have moved one */
	bool streaming = false;
	const bool live = serviceLive(&streaming);
	const QJsonArray list = jobs();
	int waitingForService = 0, waiting = 0;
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
	if (streaming && settings.pauseWhileStreaming && waiting) {
		statusLine = (waiting == 1 ? tr("Paused while OBS streams. 1 video waiting.")
					   : tr("Paused while OBS streams. %1 videos waiting.").arg(waiting));
		emit changed();
		return;
	}
	const QString videos = settings.videosDir();
	QDir().mkpath(videos);
	if (waiting && QStorageInfo(videos).bytesAvailable() < 2LL * 1024 * 1024 * 1024) {
		statusLine = tr("Waiting for disk space: less than 2 GB free where videos are saved.");
		emit changed();
		return;
	}
	for (const QJsonValue &v : list) {
		const QJsonObject j = v.toObject();
		const QString st = j.value("state").toString();
		if (st != "waiting" && st != "cutting" && st != "checking")
			continue;
		if (j.value("when").toString() == "after" && live) {
			waitingForService++;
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
	statusLine = waitingForService ? (waitingForService == 1
						  ? tr("1 video waits for the service to end.")
						  : tr("%1 videos wait for the service to end.").arg(waitingForService))
				       : tr("Nothing waiting.");
	emit changed();
}

void CutterEngine::begin(const QJsonObject &j)
{
	/* the graphics card's encoder is found out first, in the background; then the list again */
	if (chosenEncoder.isEmpty() && settings.useGpu && (settings.exact || j.value("kind").toString() == "phone")) {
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
	cancelling = false;
	attempt = j.value("attempt").toInt(0);
	if (j.value("kind").toString() == "phone")
		return makePhoneCopy();
	QString missing;
	parts = ranges(j, &missing);
	if (!missing.isEmpty() || parts.isEmpty()) {
		writeStatus(current,
			    QJsonObject{{"state", "missing"},
					{"error", missing.isEmpty() ? tr("Nothing left to extract.")
								    : tr("Recording not found: %1").arg(missing)}});
		current.clear();
		return;
	}
	expected = 0;
	pieces.clear();
	for (const Range &r : parts) {
		expected += r.end - r.start;
		if (!settings.exact) {
			pieces.append({r.path, r.start, r.end - r.start});
			continue;
		}
		for (double t = r.start; t < r.end - 0.04; t += pieceSec)
			pieces.append({r.path, t, std::min(pieceSec, r.end - t)});
	}
	QDir().mkpath(workDir(current));
	/* the job's settings at the start of work stay with it, so a resumed job isn't half exact */
	QJsonObject s{{"state", "cutting"}, {"progress", 0.0}, {"attempt", attempt}};
	const QJsonObject old = status(current);
	if (old.contains("mode"))
		settings.exact = old.value("mode").toString() == "exact";
	else
		s["mode"] = settings.exact ? "exact" : "fast";
	s["encoder"] = settings.exact ? encoder() : QString("copy");
	writeStatus(current, s);
	pieceIndex = 0;
	didWork = true;
	if (settings.keepAwake)
		keepAwake(true);
	statusLine = tr("Extracting %1")
			     .arg(j.value("title").toString().isEmpty() ? tr("a clip") : j.value("title").toString());
	emit changed(); /* the window shows the new line now, not at the next progress */
	nextStep();
}

void CutterEngine::runFfmpeg(const QStringList &args, std::function<void(bool, const QString &)> done)
{
	/* the answer only counts for the job that asked: one cancelled or paused meanwhile is let go */
	QProcess *p = new QProcess(this);
	proc = p;
	const QString owner = current;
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
	auto settle = [this, p, owner, done](bool ok, const QString &err) {
		p->deleteLater();
		if (proc == p)
			proc = nullptr;
		if (owner != current || cancelling)
			return;
		done(ok, err);
	};
	connect(p, &QProcess::finished, this, [p, settle](int code, QProcess::ExitStatus st) {
		settle(st == QProcess::NormalExit && code == 0,
		       QString::fromUtf8(p->readAllStandardError()).right(600).trimmed());
	});
	connect(p, &QProcess::errorOccurred, this, [settle](QProcess::ProcessError e) {
		if (e == QProcess::FailedToStart)
			settle(false, QObject::tr("ffmpeg could not be started"));
	});
	p->start(ffmpeg, args);
}

void CutterEngine::nextStep()
{
	if (cancelling)
		return;
	const QDir work(workDir(current));
	while (pieceIndex < pieces.size() &&
	       QFileInfo::exists(work.filePath(QString("p%1.mkv").arg(pieceIndex, 4, 10, QChar('0')))))
		pieceIndex++;
	if (pieceIndex < pieces.size()) {
		const Piece p = pieces[pieceIndex];
		const QString name = work.filePath(QString("p%1.mkv").arg(pieceIndex, 4, 10, QChar('0')));
		const QString tmp = name + ".part";
		QStringList a{"-hide_banner", "-nostdin", "-y",       "-loglevel", "error", "-ss",  num(p.start), "-i",
			      p.path,         "-t",       num(p.len), "-map",      "0:v:0", "-map", "0:a:0?"};
		if (settings.exact) {
			const QString enc = encoder();
			a << "-c:v" << enc;
			if (enc == "libx264")
				a << "-preset" << "veryfast" << "-crf" << "18";
			else if (enc == "h264_nvenc")
				a << "-preset" << "p5" << "-rc" << "vbr" << "-cq" << "19" << "-b:v" << "0";
			else if (enc == "h264_qsv")
				a << "-global_quality" << "20";
			else if (enc == "h264_amf")
				a << "-rc" << "cqp" << "-qp_i" << "18" << "-qp_p" << "20";
			/* the sound stays uncompressed in the pieces and is encoded once at the end,
			 * so the joins make no clicks */
			a << "-pix_fmt" << "yuv420p" << "-c:a" << "pcm_s16le" << "-ar" << "48000" << "-ac" << "2";
		} else {
			a << "-c" << "copy" << "-avoid_negative_ts" << "make_zero";
		}
		a << "-f" << "matroska" << tmp;
		runFfmpeg(a, [this, tmp, name](bool ok, const QString &err) {
			if (!ok && settings.exact && chosenEncoder != "libx264") {
				/* the graphics card couldn't (busy, or its driver said no): the processor
				 * carries on with this piece and the rest */
				QFile::remove(tmp);
				chosenEncoder = "libx264";
				writeStatus(current, QJsonObject{{"encoder", chosenEncoder}});
				return nextStep();
			}
			if (!ok || !QFile::rename(tmp, name))
				return finishJob(false, err.isEmpty() ? tr("A piece could not be extracted.") : err);
			pieceIndex++;
			writeStatus(current, QJsonObject{{"progress",
							  0.9 * pieceIndex / std::max<qsizetype>(1, pieces.size())}});
			nextStep();
		});
		return;
	}
	/* every piece is there: join them into the video */
	QFile list(work.filePath("list.txt"));
	if (!list.open(QIODevice::WriteOnly | QIODevice::Truncate))
		return finishJob(false, tr("Could not write in %1").arg(work.path()));
	for (int i = 0; i < pieces.size(); i++)
		list.write(QString("file 'p%1.mkv'\n").arg(i, 4, 10, QChar('0')).toUtf8());
	list.close();
	out = outputFor(job);
	QDir().mkpath(QFileInfo(out).absolutePath());
	const QString tmp = work.filePath("video.mp4");
	QStringList a{"-hide_banner", "-nostdin",      "-y",   "-loglevel", "error", "-f",     "concat", "-safe", "0",
		      "-i",           list.fileName(), "-map", "0:v:0",     "-map",  "0:a:0?", "-c:v",   "copy"};
	if (settings.exact)
		a << "-c:a" << "aac" << "-b:a" << "192k";
	else
		a << "-c:a" << "copy";
	a << "-movflags" << "+faststart" << "-metadata" << ("title=" + job.value("title").toString());
	if (job.contains("note"))
		a << "-metadata" << ("comment=" + job.value("note").toString());
	a << "-f" << "mp4" << tmp;
	writeStatus(current, QJsonObject{{"state", "checking"}, {"progress", 0.95}});
	runFfmpeg(a, [this](bool ok, const QString &err) {
		if (!ok)
			return finishJob(false, err.isEmpty() ? tr("The pieces could not be joined.") : err);
		check();
	});
}

void CutterEngine::check()
{
	const QString tmp = QDir(workDir(current)).filePath("video.mp4");
	/* ffprobe answers in the background (up to 60 s); the window carries on meanwhile */
	auto *p = new QProcess(this);
	auto *limit = new QTimer(p);
	limit->setSingleShot(true);
	connect(limit, &QTimer::timeout, p, [p] { p->kill(); });
	checkProc = p;
	const quint64 mine = run;
	auto answered = std::make_shared<bool>(false);
	auto done = [this, p, mine, answered] {
		if (*answered)
			return;
		*answered = true;
		p->deleteLater();
		/* only for the run that asked: a pause and resume of the same video is another run */
		if (mine == run && !current.isEmpty())
			checked(p->readAllStandardOutput());
	};
	connect(p, &QProcess::finished, this, done);
	connect(p, &QProcess::errorOccurred, this, [done](QProcess::ProcessError e) {
		if (e == QProcess::FailedToStart)
			done();
	});
	p->start(ffprobe, {"-v", "error", "-show_entries", "format=duration:stream=codec_type", "-of", "json", tmp});
	limit->start(60000);
}

void CutterEngine::checked(const QByteArray &probe)
{
	const QString tmp = QDir(workDir(current)).filePath("video.mp4");
	const QJsonObject o = QJsonDocument::fromJson(probe).object();
	const double got = o.value("format").toObject().value("duration").toString().toDouble();
	bool video = false, sound = false;
	for (const QJsonValue &s : o.value("streams").toArray()) {
		video |= s.toObject().value("codec_type").toString() == "video";
		sound |= s.toObject().value("codec_type").toString() == "audio";
	}
	/* Fast copies start at the key frame before the clip, so they may run a few seconds long */
	const double under = settings.exact ? std::max(0.6, expected * 0.02) : 1.0;
	const double over = settings.exact ? std::max(0.6, expected * 0.02) : 10.0 * parts.size() + 1.0;
	QString problem;
	if (!video)
		problem = tr("The video has no picture.");
	else if (!sound)
		problem = tr("The video has no sound.");
	else if (got < expected - under || got > expected + over)
		problem = tr("The video is %1 s long; it should be %2 s.").arg(got, 0, 'f', 1).arg(expected, 0, 'f', 1);
	if (!problem.isEmpty())
		return finishJob(false, problem);
	/* an earlier video of the same clip is kept, renamed, not overwritten */
	if (QFileInfo::exists(out)) {
		const QFileInfo fi(out);
		for (int k = 1; k < 100; k++) {
			const QString older = fi.absoluteDir().filePath(
				QString("%1 (earlier %2).mp4").arg(fi.completeBaseName()).arg(k));
			if (!QFileInfo::exists(older)) {
				QFile::rename(out, older);
				break;
			}
		}
	}
	if (!QFile::rename(tmp, out))
		return finishJob(false, tr("Could not save %1").arg(out));
	finishJob(true, {});
}

void CutterEngine::finishJob(bool ok, const QString &error)
{
	const QString id = current;
	if (ok) {
		QDir(workDir(id)).removeRecursively();
		const double margin = job.contains("margin") ? job.value("margin").toDouble() : settings.marginSec;
		writeStatus(id, QJsonObject{{"state", "done"},
					    {"progress", 1.0},
					    {"output", out},
					    {"error", QJsonValue()},
					    {"length", expected},
					    {"margin", margin}});
		QJsonObject j = job;
		j["output"] = out;
		current.clear();
		emit finished(j);
	} else if (attempt == 0) {
		/* once more from the start: a bad piece is made again */
		QDir(workDir(id)).removeRecursively();
		writeStatus(id, QJsonObject{{"state", "waiting"}, {"attempt", 1}, {"error", error}});
		current.clear();
	} else {
		QDir(workDir(id)).removeRecursively();
		writeStatus(id, QJsonObject{{"state", "failed"}, {"error", error}});
		current.clear();
	}
	settings.exact = CutterSettings::load().exact;
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

/* ---------------- the person's actions ---------------- */

void CutterEngine::cancel(const QString &id)
{
	if (id == current) {
		cancelling = true;
		if (proc)
			proc->kill();
		/* a check still under way is let go: its answer was for this run */
		run++;
		if (checkProc)
			checkProc->kill();
		current.clear();
	}
	QDir(workDir(id)).removeRecursively();
	writeStatus(id, QJsonObject{{"state", "cancelled"}});
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::setPaused(const QString &id, bool paused)
{
	if (paused && id == current) {
		cancelling = true;
		if (proc)
			proc->kill();
		/* a check still under way is let go: its answer was for this run */
		run++;
		if (checkProc)
			checkProc->kill();
		current.clear();
		/* its finished pieces stay: it carries on from there */
	}
	writeStatus(id, QJsonObject{{"state", paused ? "paused" : "waiting"}});
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::startNow(const QString &id)
{
	writeStatus(id, QJsonObject{{"when", "now"}, {"state", "waiting"}});
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::retry(const QString &id)
{
	writeStatus(id, QJsonObject{{"state", "waiting"}, {"attempt", 0}, {"error", QJsonValue()}});
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::moveJob(const QString &id, int delta)
{
	QStringList order;
	for (const QJsonValue &v : jobs())
		order << v.toObject().value("id").toString();
	const int i = int(order.indexOf(id));
	const int to = std::clamp(i + delta, 0, int(order.size()) - 1);
	if (i < 0 || to == i)
		return;
	order.move(i, to);
	settings.order = order;
	settings.save();
	emit changed();
}

void CutterEngine::setMoved(const QString &oldPath, const QString &newPath)
{
	settings.moved[oldPath] = newPath;
	settings.save();
	for (const QJsonValue &v : jobs()) {
		const QJsonObject j = v.toObject();
		if (j.value("state").toString() == "missing")
			writeStatus(j.value("id").toString(),
				    QJsonObject{{"state", "waiting"}, {"error", QJsonValue()}});
	}
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::setPausedAll(bool paused)
{
	settings.pausedAll = paused;
	settings.save();
	if (paused && !current.isEmpty()) {
		cancelling = true;
		if (proc)
			proc->kill();
		/* a check still under way is let go: its answer was for this run */
		run++;
		if (checkProc)
			checkProc->kill();
		writeStatus(current, QJsonObject{{"state", "waiting"}});
		current.clear();
	}
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::makePhoneCopy()
{
	/* a 720p or 1080p copy of a finished video, for a phone: on the graphics card where it can */
	const QString in = job.value("input").toString();
	out = job.value("output").toString();
	if (in.isEmpty() || !QFileInfo::exists(in) || out.isEmpty()) {
		writeStatus(current, QJsonObject{{"state", "missing"}, {"error", tr("The video to copy is gone.")}});
		current.clear();
		return;
	}
	QDir().mkpath(QFileInfo(out).absolutePath());
	didWork = true;
	statusLine =
		tr("Making a %1p copy of %2").arg(job.value("height").toInt(720)).arg(job.value("title").toString());
	const QString enc = encoder();
	writeStatus(current, QJsonObject{{"state", "cutting"}, {"progress", 0.1}, {"encoder", enc}});
	const QString tmp = out + ".part.mp4";
	QStringList a{"-hide_banner",
		      "-nostdin",
		      "-y",
		      "-loglevel",
		      "error",
		      "-i",
		      in,
		      "-map",
		      "0:v:0",
		      "-map",
		      "0:a:0?",
		      "-vf",
		      QString("scale=-2:'min(%1,ih)'").arg(job.value("height").toInt(720)),
		      "-c:v",
		      enc};
	if (enc == "libx264")
		a << "-preset" << "veryfast" << "-crf" << "23";
	else if (enc == "h264_nvenc")
		a << "-preset" << "p5" << "-rc" << "vbr" << "-cq" << "24" << "-b:v" << "0";
	else if (enc == "h264_qsv")
		a << "-global_quality" << "25";
	else if (enc == "h264_amf")
		a << "-rc" << "cqp" << "-qp_i" << "23" << "-qp_p" << "25";
	a << "-pix_fmt" << "yuv420p" << "-c:a" << "aac" << "-b:a" << "128k" << "-movflags" << "+faststart" << tmp;
	runFfmpeg(a, [this, tmp, enc](bool ok, const QString &err) {
		if (!ok && enc != "libx264") {
			QFile::remove(tmp);
			chosenEncoder = "libx264";
			return makePhoneCopy();
		}
		QFile::remove(out);
		if (!ok || !QFile::rename(tmp, out)) {
			QFile::remove(tmp);
			writeStatus(current,
				    QJsonObject{{"state", "failed"},
						{"error", err.isEmpty() ? tr("The phone copy failed.") : err}});
			current.clear();
			QTimer::singleShot(0, this, &CutterEngine::tick);
			return;
		}
		writeStatus(
			current,
			QJsonObject{{"state", "done"}, {"progress", 1.0}, {"output", out}, {"error", QJsonValue()}});
		QJsonObject j = job;
		j["output"] = out;
		current.clear();
		emit finished(j);
		QTimer::singleShot(0, this, &CutterEngine::tick);
	});
}
