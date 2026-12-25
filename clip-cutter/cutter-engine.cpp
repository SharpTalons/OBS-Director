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
#include <QUuid>

#include <algorithm>
#include <cmath>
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
	freeBytes = [](const QString &folder) {
		return QStorageInfo(folder).bytesAvailable();
	};
	totalBytes = [](const QString &folder) {
		return QStorageInfo(folder).bytesTotal();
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
		j["when"] = BoothFiles::whenOf(j, s);
		all << j;
	}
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
			const double upTo = std::min(k.first, b); /* one may start past the end */
			if (upTo > at)
				out.append({path, at, upTo});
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
	/* first: nothing may rename or look into a video that isn't the job's */
	settleLost();
	probeNext();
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
	bool noSpaceYet = false;
	for (const QJsonValue &v : list) {
		const QJsonObject j = v.toObject();
		const QString st = j.value("state").toString();
		if (st != "waiting" && st != "cutting" && st != "checking")
			continue;
		if (j.value("when").toString() == "after" && live) {
			waitingForService++;
			continue;
		}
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
	QString missing;
	parts = ranges(j, &missing);
	if (!missing.isEmpty() || parts.isEmpty()) {
		const QString code = missing.isEmpty() ? "other" : "recording_missing";
		log(missing.isEmpty() ? QString("nothing left to extract") : "recording not found: " + missing);
		writeStatus(current, QJsonObject{{"state", "missing"},
						 {"reason", QJsonValue()},
						 {"errorCode", code},
						 {"error", BoothFiles::plainError(code)},
						 {"detail", missing}});
		current.clear();
		return;
	}
	expected = 0;
	pieces.clear();
	checkedPieces.clear();
	tries.clear();
	sources.clear();
	joinedAgain = false;
	for (const Range &r : parts) {
		expected += r.end - r.start;
		if (!exact) {
			pieces.append({r.path, r.start, r.end - r.start, true});
			continue;
		}
		for (double t = r.start; t < r.end - 0.04; t += pieceSec)
			pieces.append({r.path, t, std::min(pieceSec, r.end - t), t + pieceSec >= r.end - 0.04});
	}
	QDir().mkpath(workDir(current));
	/* what another run left half written; one still held stays, and is never looked at */
	const QDir work(workDir(current));
	for (const QString &name : work.entryList({"*.part", "video*.mp4"}, QDir::Files))
		QFile::remove(work.filePath(name));
	statusLine = tr("Extracting %1")
			     .arg(j.value("title").toString().isEmpty() ? tr("a clip") : j.value("title").toString());
	emit changed(); /* the window shows the new line now, not at the next progress */
	QStringList paths;
	for (const Range &r : parts)
		if (!paths.contains(r.path))
			paths << r.path;
	probeSources(paths);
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
					 {"detail", QJsonValue()}});
	pieceIndex = 0;
	didWork = true;
	if (settings.keepAwake)
		keepAwake(true);
	nextStep();
}

void CutterEngine::probeSources(QStringList paths)
{
	if (paths.isEmpty()) {
		if (roomFor())
			startCutting();
		return;
	}
	const QString path = paths.takeFirst();
	probeJob({"-v", "error", "-show_entries", "format=duration:stream=codec_type,codec_name", "-of", "json", path},
		 [this, path, paths](bool, const QByteArray &out, const QString &) {
			 const QJsonObject o = QJsonDocument::fromJson(out).object();
			 Source source;
			 source.duration = o.value("format").toObject().value("duration").toString().toDouble();
			 source.size = QFileInfo(path).size();
			 for (const QJsonValue &v : o.value("streams").toArray()) {
				 const QJsonObject st = v.toObject();
				 source.sound |= st.value("codec_type").toString() == "audio";
				 source.h264 |= st.value("codec_name").toString() == "h264";
			 }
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
		const QString said = QString("needs %1 MB; the drive holds %2 MB").arg(work >> 20).arg(allWork >> 20);
		log(said);
		writeStatus(current,
			    QJsonObject{{"state", "failed"},
					{"errorCode", "disk_full"},
					{"error", "This clip needs more space than the PC's drive has, even when "
						  "it's empty. Make the clip shorter, or use a bigger drive."},
					{"detail", said}});
		current.clear();
		QTimer::singleShot(0, this, &CutterEngine::tick);
		return false;
	}
	/* what is cut already takes no more */
	for (const QFileInfo &piece : QDir(folder).entryInfoList({"p*.mkv"}, QDir::Files))
		work -= piece.size();
	const qint64 atWork = freeBytes(folder), atVideos = freeBytes(videos);
	/* and 2 GB stays free where the videos are saved */
	const qint64 floor = 2LL * 1024 * 1024 * 1024;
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
	putOff("disk_full", "Waiting for space on the PC. Free some space, and it carries on by itself.", detail,
	       30000);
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
		if (!QFileInfo::exists(name))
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
	joinPieces();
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
	QStringList a{"-hide_banner", "-nostdin", "-y",       "-loglevel", "error", "-ss",  num(p.start), "-i",
		      p.path,         "-t",       num(p.len), "-map",      "0:v:0", "-map", "0:a:0?"};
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
	runFfmpeg(a, [this, p, tmp, name, how](bool ok, const QString &err) {
		if (!ok) {
			QFile::remove(tmp);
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
		if (!QFile::rename(tmp, name))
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
	finishJob(false, code, detail, qint64(pieces[pieceIndex].start * 1000));
}

void CutterEngine::checkPiece(const QString &file, const Piece &piece, std::function<void(const QString &)> then)
{
	/* every packet is read (nothing is decoded), so damage further in shows too */
	probeJob({"-v", "error", "-count_packets", "-show_entries", "format=duration:stream=codec_type,nb_read_packets",
		  "-of", "json", file},
		 [this, piece, then](bool ok, const QByteArray &out, const QString &err) {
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
			 const Source source = sources.value(piece.path);
			 double want = piece.len;
			 if (source.duration > 0)
				 want = std::clamp(source.duration - piece.start, 0.0, piece.len);
			 const double slack = std::max(0.6, piece.len * 0.02);
			 /* fast copies start at the key frame before: the slack check() gives them */
			 const double under = exact ? slack : 1.0, over = exact ? slack : 11.0;
			 /* "[matroska…" is the container complaining; a decoder's grumbles are not damage */
			 if (!ok || err.contains("[matroska"))
				 return then("it can't be read: " + err);
			 if (!picture || (!frames && want >= 0.5))
				 return then("it has no picture");
			 if (source.sound && !sound)
				 return then("it has no sound");
			 /* the last piece may stop where the recording does, when that isn't known */
			 if ((got < want - under && (source.duration > 0 || !piece.last)) || got > want + over)
				 return then(QString("it is %1 s long; it should be %2 s").arg(num(got), num(want)));
			 then({});
		 });
}

void CutterEngine::joinPieces()
{
	/* every piece is there: join them into the video */
	const QDir work(workDir(current));
	QFile list(work.filePath("list.txt"));
	if (!list.open(QIODevice::WriteOnly | QIODevice::Truncate))
		return finishJob(false, "save_failed", "couldn't write in " + work.path());
	for (int i = 0; i < pieces.size(); i++)
		list.write(QString("file 'p%1.mkv'\n").arg(i, 4, 10, QChar('0')).toUtf8());
	list.close();
	out = outputFor(job);
	QDir().mkpath(QFileInfo(out).absolutePath());
	joined = work.filePath("video." + token() + ".mp4");
	QStringList a{"-hide_banner", "-nostdin",      "-y",   "-loglevel", "error", "-f",     "concat", "-safe", "0",
		      "-i",           list.fileName(), "-map", "0:v:0",     "-map",  "0:a:0?", "-c:v",   "copy"};
	if (exact)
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
			finishJob(false, "other", "joining failed: " + err);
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
			return finishJob(false, "other", said);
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
		return finishJob(false, "other", "the video has no picture");
	if (!sound)
		return finishJob(false, "no_sound", "the video has no sound");
	if (got < expected - under || got > expected + over) {
		/* ffmpeg may join past a bad piece and only warn */
		if (!joinAgain(length))
			finishJob(false, "wrong_length", length);
		return;
	}
	madeVideo = BoothFiles::videoOf(probe);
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

void CutterEngine::finishJob(bool ok, const QString &code, const QString &detail, qint64 atMs)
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
		/* once more from the start, unless that can't help */
		const bool again = attempt == 0 && code != "piece_damaged" && code != "recording_unreadable" &&
				   code != "tools_missing";
		QDir(workDir(id)).removeRecursively();
		QJsonObject s{{"state", again ? "waiting" : "failed"},
			      {"error", BoothFiles::plainError(code, atMs)},
			      {"errorCode", code},
			      {"detail", detail}};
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

void CutterEngine::startNow(const QString &id)
{
	QJsonObject s{{"when", "now"}, {"whenAt", now()}};
	if (id != current) /* the one being made goes on being made */
		s["state"] = "waiting";
	writeStatus(id, s);
	QTimer::singleShot(0, this, &CutterEngine::tick);
}

void CutterEngine::retry(const QString &id)
{
	later.remove(id);
	unanswered.remove(id);
	writeStatus(id, QJsonObject{{"state", "waiting"},
				    {"attempt", 0},
				    {"error", QJsonValue()},
				    {"errorCode", QJsonValue()},
				    {"detail", QJsonValue()},
				    {"reason", QJsonValue()}});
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
		const int own = std::min(video.value("w").toInt(), video.value("h").toInt());
		if (own <= 0 || job.value("height").toInt(720) < own)
			return makePhoneCopy();
		/* no larger than asked for: the video itself goes to the phone, never an enlarged one */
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

void CutterEngine::makePhoneCopy()
{
	/* a smaller copy of a finished video, for a phone: on the graphics card where it can */
	const QString in = job.value("input").toString();
	out = job.value("output").toString();
	if (in.isEmpty() || !QFileInfo::exists(in) || out.isEmpty()) {
		writeStatus(current, QJsonObject{{"state", "missing"},
						 {"errorCode", "other"},
						 {"error", BoothFiles::plainError("other")},
						 {"detail", "the video to copy is gone: " + in}});
		current.clear();
		return;
	}
	QDir().mkpath(QFileInfo(out).absolutePath());
	didWork = true;
	const int size = job.value("height").toInt(720); /* the shorter side's length */
	statusLine = tr("Making a %1p copy of %2").arg(size).arg(job.value("title").toString());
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
			writeStatus(current, QJsonObject{{"state", "failed"},
							 {"errorCode", code},
							 {"error", BoothFiles::plainError(code)},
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
