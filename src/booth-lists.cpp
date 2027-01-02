/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "booth-lists.hpp"

#include <QCryptographicHash>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonDocument>
#include <QLockFile>
#include <QRandomGenerator>
#include <QRegularExpression>
#include <QSaveFile>
#include <QStandardPaths>
#include <QTemporaryDir>
#include <QUrl>
#include <QUuid>

#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <numeric>

/* ---------------- the shared folder ---------------- */

namespace {
QString &rootOverride()
{
	static QString r;
	return r;
}

qint64 now()
{
	return QDateTime::currentMSecsSinceEpoch();
}

QString shortId()
{
	return QUuid::createUuid().toString(QUuid::WithoutBraces).left(12);
}

/* a recording's file name, as phones name it: no folders, nothing odd */
bool goodFile(const QString &file)
{
	return !file.isEmpty() && file.size() <= 200 && file == QFileInfo(file).fileName() && !file.startsWith('.');
}

QString listPath(const QString &file)
{
	return QDir(BoothFiles::lists()).filePath(file + ".json");
}

bool overlaps(const QJsonObject &a, const QJsonObject &b, qint64 *by)
{
	const qint64 s = std::max(a.value("from").toInteger(), b.value("from").toInteger());
	const qint64 e = std::min(a.value("to").toInteger(), b.value("to").toInteger());
	if (by)
		*by = e - s;
	return e > s;
}
} // namespace

namespace BoothFiles {
QString root()
{
	if (!rootOverride().isEmpty())
		return rootOverride();
	return QDir(QStandardPaths::writableLocation(QStandardPaths::GenericDataLocation)).filePath("OBS Director");
}
void setRoot(const QString &dir)
{
	rootOverride() = dir;
}
QString lists()
{
	return QDir(root()).filePath("lists");
}
QString jobs()
{
	return QDir(root()).filePath("cutter/jobs");
}
QString status()
{
	return QDir(root()).filePath("cutter/status");
}
QString stateFile()
{
	return QDir(root()).filePath("cutter/state.json");
}
QString requestsFile()
{
	return QDir(root()).filePath("requests.json");
}
QString settingsFile()
{
	return QDir(root()).filePath("cutter/settings.json");
}
QString settingsLock()
{
	return settingsFile() + ".lock";
}
bool lockSettings(QLockFile &lock)
{
	QDir().mkpath(QFileInfo(settingsFile()).absolutePath());
	/* one left by a program that crashed doesn't stand in the way */
	lock.setStaleLockTime(5000);
	return lock.tryLock(500);
}
void sortForMaking(QList<QJsonObject> &jobs, const QStringList &order)
{
	QHash<QString, qsizetype> place;
	for (qsizetype i = order.size() - 1; i >= 0; i--)
		place.insert(order[i], i);
	std::sort(jobs.begin(), jobs.end(), [&](const QJsonObject &a, const QJsonObject &b) {
		const QString x = a.value("id").toString(), y = b.value("id").toString();
		const qsizetype ia = place.value(x, order.size()), ib = place.value(y, order.size());
		if (ia != ib)
			return ia < ib;
		const qint64 ca = a.value("created").toInteger(), cb = b.value("created").toInteger();
		return ca != cb ? ca < cb : x < y;
	});
}
QString cutterLock()
{
	return QDir(root()).filePath("cutter/clip-cutter.lock");
}
namespace {
/* Whether the app that wrote the lock is still there: a crash leaves the file behind. QLockFile's
 * own rules (its process gone, or its number another program's by now) are asked of a copy, so the
 * app's lock is never taken or broken, not even for a moment. */
bool lockOwnerAlive()
{
	qint64 pid = 0;
	QString host, app;
	if (!QLockFile(cutterLock()).getLockInfo(&pid, &host, &app))
		return false;
	const QTemporaryDir dir;
	const QString copy = dir.filePath("probe.lock");
	if (!dir.isValid() || !QFile::copy(cutterLock(), copy))
		return true;
	QLockFile probe(copy);
	probe.setStaleLockTime(0); /* however old: only its owner counts */
	return !probe.tryLock(0);
}
} // namespace

QJsonObject cutterState(bool streaming)
{
	const QJsonObject s = readJson(settingsFile());
	/* the lock is only looked at: taking it, even for a moment, could keep the app from starting */
	const bool running = lockOwnerAlive();
	const bool byHand = s.value("pausedAll").toBool();
	const bool byStream = streaming && s.value("pauseWhileStreaming").toBool(true);
	QJsonObject state{{"running", running}, {"paused", byHand || byStream}};
	/* why, where OBS's stream is what holds the list (paused by hand says so itself) */
	if (running && byStream && !byHand)
		state["waitsFor"] = "stream";
	return state;
}
bool writeJson(const QString &path, const QJsonObject &o)
{
	QDir().mkpath(QFileInfo(path).absolutePath());
	QSaveFile f(path);
	if (!f.open(QIODevice::WriteOnly))
		return false;
	const QByteArray bytes = QJsonDocument(o).toJson(QJsonDocument::Indented);
	/* flush first: a full disk shows there, and commit() alone can miss it */
	return f.write(bytes) == bytes.size() && f.flush() && f.commit();
}
QJsonObject readJson(const QString &path)
{
	QFile f(path);
	if (!f.open(QIODevice::ReadOnly))
		return {};
	return QJsonDocument::fromJson(f.readAll()).object();
}
QString phoneCopies()
{
	return QDir(root()).filePath("phone");
}

void dropPhoneCopy(const QString &path)
{
	const QFileInfo fi(path);
	/* only ever a copy in the phone folder, never an extracted video */
	if (QDir::cleanPath(fi.absolutePath()) != QDir::cleanPath(phoneCopies()) || fi.suffix() != "mp4")
		return;
	const QString id = fi.completeBaseName();
	QFile::remove(fi.absoluteFilePath());
	QFile::remove(QDir(jobs()).filePath(id + ".json"));
	QFile::remove(QDir(status()).filePath(id + ".json"));
}

int prunePhoneCopies(qint64 maxAgeMs)
{
	int n = 0;
	const QDateTime before = QDateTime::currentDateTime().addMSecs(-maxAgeMs);
	for (const QFileInfo &fi : QDir(phoneCopies()).entryInfoList({"*.mp4"}, QDir::Files))
		if (fi.lastModified() < before) {
			dropPhoneCopy(fi.absoluteFilePath());
			n++;
		}
	/* and the jobs that needed no copy */
	for (const QString &name : QDir(status()).entryList({"*.json"}, QDir::Files)) {
		const QJsonObject s = readJson(QDir(status()).filePath(name));
		if (s.value("original").toBool() && s.value("updated").toInteger() < before.toMSecsSinceEpoch()) {
			QFile::remove(QDir(jobs()).filePath(name));
			QFile::remove(QDir(status()).filePath(name));
		}
	}
	return n;
}

void forgetMissingCopy(const QString &copyId)
{
	if (QFileInfo::exists(QDir(phoneCopies()).filePath(copyId + ".mp4")))
		return;
	const QJsonObject s = readJson(QDir(status()).filePath(copyId + ".json"));
	const QString st = s.value("state").toString();
	/* "original": no copy was needed, so there is no file to miss */
	if ((st == "done" && !s.value("original").toBool()) || st == "failed" || st == "cancelled") {
		QFile::remove(QDir(jobs()).filePath(copyId + ".json"));
		QFile::remove(QDir(status()).filePath(copyId + ".json"));
	}
}

/* ---- the picture of a video ---- */

const char *const kProbeEntries = "format=duration:stream=codec_type,width,height,r_frame_rate,avg_frame_rate:"
				  "stream_tags=rotate:stream_side_data=rotation";

QJsonObject videoOf(const QByteArray &probe)
{
	for (const QJsonValue &v : QJsonDocument::fromJson(probe).object().value("streams").toArray()) {
		const QJsonObject s = v.toObject();
		if (s.value("codec_type").toString() != "video")
			continue;
		int w = s.value("width").toInt(), h = s.value("height").toInt();
		/* a phone held upright: the picture is stored on its side and says how to turn it */
		double turned = s.value("tags").toObject().value("rotate").toString().toDouble();
		for (const QJsonValue &d : s.value("side_data_list").toArray())
			if (d.toObject().contains("rotation"))
				turned = d.toObject().value("rotation").toDouble();
		if (qAbs(qRound(turned)) % 180 == 90)
			std::swap(w, h);
		/* the nominal rate; the average one when that is nonsense (a time base, say 1000/1) */
		qint64 num = 0, den = 0;
		for (const char *key : {"r_frame_rate", "avg_frame_rate"}) {
			const QStringList rate = s.value(QLatin1String(key)).toString().split('/');
			num = rate.value(0).toLongLong();
			den = rate.value(1).toLongLong();
			if (num > 0 && den > 0 && num <= 240 * den)
				break;
			num = den = 0;
		}
		if (w <= 0 || h <= 0 || !num)
			return {};
		const qint64 by = std::gcd(num, den);
		num /= by;
		den /= by;
		return QJsonObject{{"w", w},
				   {"h", h},
				   {"fps", std::round(1000.0 * double(num) / double(den)) / 1000.0},
				   {"fpsNum", num},
				   {"fpsDen", den}};
	}
	return {};
}

QString media()
{
	return QDir(root()).filePath("media");
}

QString mediaWanted()
{
	return QDir(root()).filePath("media/wanted");
}

QJsonObject recordingVideo(const QString &file)
{
	if (file.isEmpty() || file != QFileInfo(file).fileName())
		return {};
	return readJson(QDir(media()).filePath(file + ".json")).value("video").toObject();
}

void wantVideo(const QString &file, const QString &path)
{
	const QString note = QDir(mediaWanted()).filePath(file + ".json");
	if (readJson(note).value("path").toString() != path)
		writeJson(note, QJsonObject{{"path", path}});
}

/* ---- videos for a phone ---- */

int copySize(const QString &quality)
{
	for (int size : {1440, 1080, 720, 480, 360})
		if (quality == QString::number(size))
			return size;
	return 0;
}

QString phoneVideo(const QJsonObject &job, const QString &quality, const QString &device, const QString &deviceId,
		   PhoneVideo *out)
{
	const QString made = job.value("output").toString();
	if (job.value("state").toString() != "done" || made.isEmpty() || !QFileInfo::exists(made))
		return "not_ready";
	out->path = made;
	out->name = QFileInfo(made).fileName();
	const int size = copySize(quality);
	const QJsonObject video = job.value("video").toObject();
	const int own = std::min(video.value("w").toInt(), video.value("h").toInt());
	/* at or above the video's own size: the video itself, never enlarged */
	if (!size || (own > 0 && size >= own))
		return {};
	const QString jobId = job.value("id").toString();
	const QString copyId = jobId + "-" + QString::number(size);
	/* a copy already sent and dropped: made again */
	forgetMissingCopy(copyId);
	const QString copy = QDir(phoneCopies()).filePath(copyId + ".mp4");
	if (QFileInfo::exists(copy)) {
		out->path = copy;
		return {};
	}
	/* Clip Cutter found the video no larger than that (its size wasn't known here) */
	const QJsonObject s = readJson(QDir(status()).filePath(copyId + ".json"));
	if (s.value("state").toString() == "done" && s.value("original").toBool())
		return {};
	out->path.clear();
	out->copyId = copyId;
	const QString jobPath = QDir(jobs()).filePath(copyId + ".json");
	if (QFileInfo::exists(jobPath))
		return {};
	QDir().mkpath(phoneCopies());
	const QJsonObject j{{"id", copyId},
			    {"kind", "phone"},
			    {"of", jobId},
			    {"input", made},
			    {"output", copy},
			    {"height", size}, /* the shorter side's length */
			    {"when", "now"},
			    {"file", job.value("file")},
			    {"clipId", job.value("clipId")},
			    {"n", job.value("n")},
			    {"title", job.value("title")},
			    {"by", device},
			    {"byId", deviceId},
			    {"created", now()}};
	if (!writeJson(jobPath, j))
		return "write_failed";
	out->added = true;
	return {};
}

/* ---- whose video is it ---- */

QString pathKey(const QString &path)
{
	return QDir::cleanPath(path).toLower();
}

double mp4Seconds(const QString &path)
{
	QFile f(path);
	if (!f.open(QIODevice::ReadOnly))
		return 0;
	const auto number = [&f](int bytes) {
		quint64 v = 0;
		for (const char c : f.read(bytes))
			v = (v << 8) | quint8(c);
		return v;
	};
	/* the boxes of the file, into "moov", to "mvhd" */
	qint64 at = 0, end = f.size();
	while (at + 8 <= end && f.seek(at)) {
		quint64 size = number(4);
		const QByteArray type = f.read(4);
		qint64 head = 8;
		if (size == 1) {
			size = number(8);
			head = 16;
		}
		if (type == "mvhd") {
			const bool wide = number(1) == 1;
			f.skip(wide ? 3 + 16 : 3 + 8);
			const quint64 scale = number(4), length = number(wide ? 8 : 4);
			return scale ? double(length) / double(scale) : 0;
		}
		if (size < quint64(head) || size > quint64(end - at))
			return 0;
		if (type == "moov") {
			end = at + qint64(size);
			at += head;
		} else {
			at += qint64(size);
		}
	}
	return 0;
}

QSet<QString> lostVideos()
{
	struct Claim {
		QString id, clip;
		qint64 finished, bytes;
		double length;
		bool done;
	};
	QHash<QString, QList<Claim>> claims;
	QHash<QString, QString> paths;  /* key -> the path as written */
	QHash<QString, QString> copies; /* phone job -> the job it copies */
	const QDir dir(jobs());
	for (const QString &name : dir.entryList({"*.json"}, QDir::Files)) {
		const QJsonObject j = readJson(dir.filePath(name));
		const QString id = j.value("id").toString(), kind = j.value("kind").toString();
		if (kind == "phone")
			copies.insert(id, j.value("of").toString());
		if (!kind.isEmpty())
			continue;
		const QJsonObject s = readJson(QDir(status()).filePath(name));
		const QString output = s.value("output").toString();
		if (output.isEmpty())
			continue;
		paths.insert(pathKey(output), output);
		/* "finished" is written with the video; before 0.34.0 the last write was the finish */
		claims[pathKey(output)].append({id, j.value("file").toString() + '/' + j.value("clipId").toString(),
						s.value(s.contains("finished") ? "finished" : "updated").toInteger(),
						s.value("video").toObject().value("bytes").toInteger(),
						s.value("length").toDouble(), s.value("state").toString() == "done"});
	}
	const auto clipsOf = [](const QList<Claim> &list) {
		QSet<QString> clips;
		for (const Claim &c : list)
			clips.insert(c.clip);
		return clips;
	};
	QSet<QString> lost;
	for (auto it = claims.cbegin(); it != claims.cend(); ++it) {
		const QFileInfo file(paths.value(it.key()));
		if (clipsOf(*it).size() < 2 || !file.exists())
			continue;
		/* a job that finished before the file was written didn't write it; if that rules out
		 * all of them (the file's time was changed), any may have */
		const qint64 written = file.lastModified().toMSecsSinceEpoch();
		QList<Claim> may;
		for (const Claim &c : *it)
			if (c.finished >= written)
				may.append(c);
		if (may.isEmpty())
			may = *it;
		if (clipsOf(may).size() > 1) {
			/* told apart by what each made */
			const double seconds = mp4Seconds(file.filePath());
			QList<Claim> fits;
			for (const Claim &c : may)
				if (c.bytes ? c.bytes == file.size()
					    : seconds > 0 && c.length > 0 &&
						      std::abs(c.length - seconds) <= std::max(0.6, c.length * 0.02))
					fits.append(c);
			may = fits;
		}
		const QSet<QString> owner = clipsOf(may);
		for (const Claim &c : *it)
			if (c.done && !(owner.size() == 1 && owner.contains(c.clip)))
				lost.insert(c.id);
	}
	for (auto it = copies.cbegin(); it != copies.cend(); ++it)
		if (lost.contains(it.value()))
			lost.insert(it.key());
	return lost;
}

QJsonObject asLost(QJsonObject s)
{
	s["state"] = "missing";
	s["reason"] = "video";
	s["errorCode"] = "other";
	s["error"] = "The video of this clip can't be found. Extract it again.";
	s["output"] = QJsonValue();
	s["video"] = QJsonValue();
	s["missing"] = QJsonValue();
	s["warning"] = QJsonValue();
	return s;
}

void dropReplaced(QList<QJsonObject> &jobs)
{
	QSet<QString> replaced;
	for (const QJsonObject &j : std::as_const(jobs))
		replaced.insert(j.value("replaces").toString());
	jobs.removeIf([&replaced](const QJsonObject &j) { return replaced.contains(j.value("id").toString()); });
}

QString plainError(const QString &code, qint64 atMs)
{
	const QString at = atMs < 0 ? QString()
				    /* as the apps' lists write a place in a recording: 01:11:40 */
				    : QString(" at %1:%2:%3")
					      .arg(atMs / 3600000, 2, 10, QChar('0'))
					      .arg(atMs / 60000 % 60, 2, 10, QChar('0'))
					      .arg(atMs / 1000 % 60, 2, 10, QChar('0'));
	if (code == "piece_damaged")
		return "The PC couldn't make a clean copy of this part of the recording. Extract again, and if it "
		       "fails again, play the recording" +
		       at + " on the PC to see if it's damaged there.";
	if (code == "recording_unreadable")
		return "The PC couldn't read this part of the recording. Play the recording" + at +
		       " on the PC to see if it's damaged there, then extract again.";
	if (code == "disk_full")
		return "There isn't enough free space on the PC for this video. Free some space, then extract again.";
	if (code == "recording_missing")
		return "The PC can't find the recording this clip is from. Check it's still in OBS's recordings "
		       "folder.";
	if (code == "wrong_length")
		return "The video came out the wrong length. Extract again, and if it fails again, check that the "
		       "recording plays properly on the PC.";
	if (code == "no_sound")
		return "The video came out without sound. Check that the recording has sound, then extract again.";
	if (code == "tools_missing")
		return "The PC app is missing a part it needs. Install OBS Director again.";
	if (code == "save_failed")
		return "The PC couldn't save the video. Check the folder videos are saved in, then extract again.";
	return "The PC's video maker stopped without saying why. Extract it again, and if it happens again, look at "
	       "Details on the PC.";
}

QJsonObject plainStatus(QJsonObject s)
{
	const QString was = s.value("error").toString();
	if (was.isEmpty() || s.value("errorCode").isString())
		return s;
	const QString code = was.startsWith("Recording not found") ? "recording_missing" : "other";
	s["errorCode"] = code;
	s["error"] = plainError(code);
	s["detail"] = was;
	return s;
}

QString fileStamp(const QString &path)
{
	const QFileInfo fi(path);
	return QString("%1-%2").arg(fi.size()).arg(fi.lastModified().toMSecsSinceEpoch());
}

QJsonObject tooLargeMessage()
{
	return {{"type", "error"}, {"code", "too_large"}, {"message", "That was too much to send to the PC at once."}};
}

bool mayHold(bool letIn, qint64 mine, qint64 others)
{
	return mine <= (letIn ? kMaxLine : kMaxNewLine) && (mine <= kMaxNewLine || mine + others <= kMaxHeld);
}

/* ---- clip lists beside a recording ---- */

QString fileUrl(const QString &path, bool premiere)
{
	const auto encoded = [](const QString &s) {
		return QString::fromLatin1(QUrl::toPercentEncoding(s, "/"));
	};
	QString p = path;
	p.replace('\\', '/');
	if (p.startsWith("//")) /* a network share: its server is the host */
		return "file:" + QString("//") + encoded(p.mid(2));
	if (p.size() > 2 && p[0].isLetter() && p[1] == ':') {
		const QString rest = encoded(p.mid(2));
		if (premiere)
			return "file://localhost/" + p.left(1) + "%3a" + rest;
		return "file:///" + p.left(2) + rest;
	}
	return (premiere ? "file://localhost" : "file://") + encoded(p);
}

QJsonArray clipFileKinds()
{
	return {"edl", "csv", "xml", "fcpxml"};
}

QString writeClipFiles(const QString &recording, const QJsonObject &args, QJsonObject *written)
{
	const QFileInfo rec(recording);
	QList<QPair<QString, QByteArray>> files;
	for (const QJsonValue &v : clipFileKinds()) {
		const QString ext = v.toString();
		QString text = args.value(ext).toString();
		if (text.isEmpty())
			continue;
		const bool xml = ext == "xml" || ext == "fcpxml";
		if (text.toUtf8().size() > (xml ? 4 : 1) * 1024 * 1024)
			return "too_large";
		if (xml)
			text.replace("{{RECORDING_URL}}",
				     fileUrl(rec.absoluteFilePath(), ext == "xml").toHtmlEscaped());
		files.append({ext, text.toUtf8()});
	}
	for (const auto &file : files) {
		const QString out = rec.absolutePath() + "/" + rec.completeBaseName() + "." + file.first;
		QSaveFile f(out);
		if (!f.open(QIODevice::WriteOnly) || f.write(file.second) != file.second.size() || !f.flush() ||
		    !f.commit())
			return "write_failed";
		(*written)[file.first] = QFileInfo(out).fileName();
	}
	return {};
}

} // namespace BoothFiles

namespace BoothPin {

namespace {
QString file()
{
	return QDir(BoothFiles::root()).filePath("pin.json");
}

QByteArray hashOf(const QByteArray &salt, const QString &pin)
{
	/* a few thousand rounds: four digits can't be made strong, but the file shows nothing at a glance */
	QByteArray h = salt + pin.toUtf8();
	for (int i = 0; i < 5000; i++)
		h = QCryptographicHash::hash(h + salt, QCryptographicHash::Sha256);
	return h.toHex();
}
} // namespace

bool valid(const QString &pin)
{
	static const QRegularExpression four(QStringLiteral("^[0-9]{4}$"));
	return four.match(pin).hasMatch();
}

bool isSet()
{
	return !BoothFiles::readJson(file()).value("hash").toString().isEmpty();
}

bool check(const QString &pin)
{
	const QJsonObject o = BoothFiles::readJson(file());
	const QByteArray want = o.value("hash").toString().toLatin1();
	if (want.isEmpty() || !valid(pin))
		return false;
	const QByteArray got = hashOf(QByteArray::fromHex(o.value("salt").toString().toLatin1()), pin);
	/* the same time whatever matches */
	int diff = got.size() ^ want.size();
	for (int i = 0; i < std::min(got.size(), want.size()); i++)
		diff |= got[i] ^ want[i];
	return diff == 0;
}

bool set(const QString &pin)
{
	if (!valid(pin))
		return false;
	QByteArray salt(16, Qt::Uninitialized);
	for (char &c : salt)
		c = char(QRandomGenerator::system()->bounded(256));
	return BoothFiles::writeJson(file(), QJsonObject{{"salt", QString::fromLatin1(salt.toHex())},
							 {"hash", QString::fromLatin1(hashOf(salt, pin))},
							 {"set", QDateTime::currentMSecsSinceEpoch()}});
}

void clear()
{
	QFile::remove(file());
}

} // namespace BoothPin

/* ---------------- helpers ---------------- */

QString BoothLists::hms(qint64 ms)
{
	const qint64 s = std::max<qint64>(0, (ms + 500) / 1000);
	return QString("%1:%2:%3")
		.arg(s / 3600, 2, 10, QChar('0'))
		.arg((s / 60) % 60, 2, 10, QChar('0'))
		.arg(s % 60, 2, 10, QChar('0'));
}

QString BoothLists::signature(const QJsonObject &clip)
{
	QByteArray b;
	b += QByteArray::number(clip.value("from").toInteger()) + ',';
	b += QByteArray::number(clip.value("to").toInteger()) + ',';
	for (const QJsonValue &s : clip.value("skips").toArray())
		b += QByteArray::number(s.toArray().at(0).toInteger()) + '-' +
		     QByteArray::number(s.toArray().at(1).toInteger()) + ',';
	b += clip.value("title").toString().toUtf8();
	return QString::fromLatin1(QCryptographicHash::hash(b, QCryptographicHash::Sha1).toHex().left(12));
}

/* A clip as a device sent it, checked: times in the recording's own milliseconds, cut-outs
 * inside the clip and in order, a short title and a few tags. */
QJsonObject BoothLists::clean(const QJsonObject &in, QString *error) const
{
	static const QRegularExpression idPattern(QStringLiteral("^[A-Za-z0-9_-]{1,64}$"));
	const QString id = in.value("id").toString();
	const qint64 from = in.value("from").toInteger(-1);
	const qint64 to = in.value("to").toInteger(-1);
	if (!idPattern.match(id).hasMatch()) {
		*error = "bad_clip";
		return {};
	}
	if (from < 0 || to <= from + 100 || to - from > 6LL * 3600 * 1000) {
		*error = "bad_times";
		return {};
	}
	QList<QPair<qint64, qint64>> skips;
	for (const QJsonValue &v : in.value("skips").toArray()) {
		const QJsonArray p = v.toArray();
		qint64 a = std::max(from, p.at(0).toInteger()), b = std::min(to, p.at(1).toInteger());
		if (b - a >= 100)
			skips.append({a, b});
	}
	std::sort(skips.begin(), skips.end());
	QJsonArray merged;
	qint64 kept = to - from;
	for (int i = 0; i < skips.size(); i++) {
		auto cur = skips[i];
		while (i + 1 < skips.size() && skips[i + 1].first <= cur.second)
			cur.second = std::max(cur.second, skips[++i].second);
		kept -= cur.second - cur.first;
		merged.append(QJsonArray{cur.first, cur.second});
	}
	if (kept < 100 || merged.size() > 50) {
		*error = "bad_times";
		return {};
	}
	QJsonArray tags;
	for (const QJsonValue &t : in.value("tags").toArray())
		if (tags.size() < 10 && !t.toString().trimmed().isEmpty())
			tags.append(t.toString().trimmed().left(30));
	QJsonObject c;
	c["id"] = id;
	c["from"] = from;
	c["to"] = to;
	c["skips"] = merged;
	c["title"] = in.value("title").toString().trimmed().left(200);
	c["tags"] = tags;
	if (in.contains("align"))
		c["align"] = std::clamp(in.value("align").toDouble(), 0.0, 1.0);
	c["sig"] = signature(c);
	return c;
}

namespace {
qint64 stampOf(const QString &path)
{
	const QFileInfo fi(path);
	return fi.exists() ? fi.lastModified().toMSecsSinceEpoch() * 1000 + fi.size() % 1000 : 0;
}
} // namespace

QJsonObject &BoothLists::listFor(const QString &file)
{
	auto it = cache.find(file);
	/* kept in memory, unless another program (Clip Cutter's editor) wrote it since */
	if (it != cache.end() && stamps.value(file) == stampOf(listPath(file)))
		return *it;
	stamps[file] = stampOf(listPath(file));
	QJsonObject l = BoothFiles::readJson(listPath(file));
	l["file"] = file;
	if (!l.contains("clips"))
		l["clips"] = QJsonArray();
	return cache[file] = l;
}

void BoothLists::save(const QString &file)
{
	QJsonObject &l = listFor(file);
	if (resolve) {
		const QString path = resolve(file);
		if (!path.isEmpty())
			l["path"] = path;
	}
	l["updated"] = now();
	BoothFiles::writeJson(listPath(file), l);
	stamps[file] = stampOf(listPath(file));
}

QStringList BoothLists::reloadChanged()
{
	QStringList changed;
	for (auto it = cache.cbegin(); it != cache.cend(); ++it)
		if (stamps.value(it.key()) != stampOf(listPath(it.key())))
			changed << it.key();
	for (const QString &file : changed)
		listFor(file);
	for (auto it = awaitingVideo.begin(); it != awaitingVideo.end();) {
		if (BoothFiles::recordingVideo(*it).isEmpty()) {
			++it;
			continue;
		}
		if (!changed.contains(*it))
			changed << *it;
		it = awaitingVideo.erase(it);
	}
	return changed;
}

QJsonObject BoothLists::list(const QString &file)
{
	if (!goodFile(file))
		return {};
	QJsonObject l = listFor(file);
	l.remove("path");
	/* edited: the one who made it changed it after the controller accepted it (the time of the
	 * last change stays on the PC as "changedAt") */
	QJsonArray clips = l.value("clips").toArray();
	for (qsizetype i = 0; i < clips.size(); i++) {
		QJsonObject c = clips[i].toObject();
		c["changedAt"] = c.value("edited");
		c["edited"] = c.value("changedAfterAccept").toBool();
		c.remove("changedAfterAccept");
		clips[i] = c;
	}
	l["clips"] = clips;
	/* the recording's picture, or a note that it is wanted */
	const QJsonObject video = BoothFiles::recordingVideo(file);
	if (!video.isEmpty()) {
		l["video"] = video;
	} else if (resolve) {
		const QString path = resolve(file);
		if (!path.isEmpty()) {
			BoothFiles::wantVideo(file, path);
			awaitingVideo.insert(file);
		}
	}
	return l;
}

namespace {
int nextNumber(const QJsonArray &clips)
{
	int n = 0;
	for (const QJsonValue &v : clips)
		n = std::max(n, v.toObject().value("n").toInt());
	return n + 1;
}
int indexOf(const QJsonArray &clips, const QString &id)
{
	for (int i = 0; i < clips.size(); i++)
		if (clips[i].toObject().value("id").toString() == id)
			return i;
	return -1;
}
} // namespace

/* ---------------- the list ---------------- */

QString BoothLists::sync(const QString &file, const BoothActor &who, const QJsonArray &in, QJsonObject *out)
{
	if (!goodFile(file))
		return "unknown_recording";
	if (!who.controller)
		return "not_controller";
	if (in.size() > 500)
		return "too_many";
	QJsonObject &l = listFor(file);
	QJsonArray clips = l.value("clips").toArray();
	QStringList sent;
	for (const QJsonValue &v : in) {
		QString err;
		QJsonObject c = clean(v.toObject(), &err);
		if (!err.isEmpty())
			continue;
		sent << c.value("id").toString();
		const int i = indexOf(clips, c.value("id").toString());
		if (i >= 0) {
			QJsonObject old = clips[i].toObject();
			/* the controller's own clip: its times and title; who made it, its number and
			 * whether it is hidden stay */
			for (const char *k : {"from", "to", "skips", "title", "tags", "align", "sig"})
				if (c.contains(k))
					old[k] = c.value(k);
			if (old.value("state").toString() == "suggested")
				old["state"] = "official";
			if (old.value("n").toInt() <= 0)
				old["n"] = nextNumber(clips);
			old["edited"] = now();
			clips[i] = old;
		} else {
			c["state"] = "official";
			c["n"] = nextNumber(clips);
			c["by"] = who.name;
			c["byId"] = who.id;
			c["at"] = now();
			c["edited"] = now();
			clips.append(c);
		}
	}
	/* the controller's clips it doesn't have any more (deleted on the phone) go */
	for (qsizetype i = clips.size() - 1; i >= 0; i--) {
		const QJsonObject c = clips[i].toObject();
		if (c.value("byId").toString() == who.id && !sent.contains(c.value("id").toString()))
			clips.removeAt(i);
	}
	l["clips"] = clips;
	save(file);
	*out = list(file);
	return {};
}

QString BoothLists::suggest(const QString &file, const BoothActor &who, const QJsonObject &clip, QJsonObject *out)
{
	if (!goodFile(file))
		return "unknown_recording";
	QString err;
	QJsonObject c = clean(clip, &err);
	if (!err.isEmpty())
		return err;
	QJsonObject &l = listFor(file);
	QJsonArray clips = l.value("clips").toArray();
	const int i = indexOf(clips, c.value("id").toString());
	if (i >= 0) {
		QJsonObject old = clips[i].toObject();
		if (old.value("byId").toString() != who.id && !who.controller)
			return "not_yours";
		/* its maker changed it after it was accepted: the booth sees "Changed by …" */
		if (old.value("byId").toString() == who.id && !who.controller &&
		    old.value("state").toString() == "official" &&
		    (old.value("from") != c.value("from") || old.value("to") != c.value("to") ||
		     old.value("skips") != c.value("skips") || old.value("title") != c.value("title")))
			old["changedAfterAccept"] = true;
		for (const char *k : {"from", "to", "skips", "title", "tags", "align", "sig"})
			if (c.contains(k))
				old[k] = c.value(k);
		/* a dismissed suggestion offered again waits again */
		if (old.value("state").toString() == "dismissed")
			old["state"] = who.controller ? "official" : "suggested";
		if (old.value("state").toString() == "official" && old.value("n").toInt() <= 0)
			old["n"] = nextNumber(clips);
		old["edited"] = now();
		clips[i] = old;
	} else {
		c["state"] = who.controller ? "official" : "suggested";
		if (who.controller)
			c["n"] = nextNumber(clips);
		c["by"] = who.name;
		c["byId"] = who.id;
		c["at"] = now();
		c["edited"] = now();
		clips.append(c);
	}
	l["clips"] = clips;
	save(file);
	*out = list(file);
	return {};
}

QString BoothLists::setState(const QString &file, const BoothActor &who, const QString &id, const QString &state,
			     QJsonObject *out)
{
	if (!goodFile(file))
		return "unknown_recording";
	if (!who.controller)
		return "not_controller";
	static const QStringList states = {"official", "hidden", "dismissed", "removed"};
	if (!states.contains(state))
		return "bad_state";
	QJsonObject &l = listFor(file);
	QJsonArray clips = l.value("clips").toArray();
	const int i = indexOf(clips, id);
	if (i < 0)
		return "unknown_clip";
	if (state == "removed") {
		clips.removeAt(i);
	} else {
		QJsonObject c = clips[i].toObject();
		c["state"] = state;
		if (state == "official")
			c.remove("changedAfterAccept"); /* accepted as it is now */
		if (state == "official" && c.value("n").toInt() <= 0)
			c["n"] = nextNumber(clips);
		c["edited"] = now();
		clips[i] = c;
	}
	l["clips"] = clips;
	save(file);
	*out = list(file);
	return {};
}

QString BoothLists::join(const QString &file, const BoothActor &who, const QStringList &ids, QJsonObject *out)
{
	if (!goodFile(file))
		return "unknown_recording";
	if (!who.controller)
		return "not_controller";
	if (ids.size() < 2)
		return "bad_clip";
	QJsonObject &l = listFor(file);
	QJsonArray clips = l.value("clips").toArray();
	QList<int> at;
	for (const QString &id : ids) {
		const int i = indexOf(clips, id);
		if (i < 0)
			return "unknown_clip";
		at << i;
	}
	QJsonObject keep = clips[at.first()].toObject();
	qint64 from = keep.value("from").toInteger(), to = keep.value("to").toInteger();
	QJsonArray skips;
	for (int i : at) {
		const QJsonObject c = clips[i].toObject();
		from = std::min(from, c.value("from").toInteger());
		to = std::max(to, c.value("to").toInteger());
	}
	/* a part cut out of one stays cut only where no other joined clip keeps it */
	for (int i : at)
		for (const QJsonValue &s : clips[i].toObject().value("skips").toArray()) {
			const qint64 a = s.toArray().at(0).toInteger(), b = s.toArray().at(1).toInteger();
			bool keptElsewhere = false;
			for (int j : at)
				if (j != i) {
					const QJsonObject o = clips[j].toObject();
					if (o.value("from").toInteger() < b && o.value("to").toInteger() > a)
						keptElsewhere = true;
				}
			if (!keptElsewhere)
				skips.append(s);
		}
	keep["from"] = from;
	keep["to"] = to;
	keep["skips"] = skips;
	keep["state"] = "official";
	if (keep.value("n").toInt() <= 0)
		keep["n"] = nextNumber(clips);
	QStringList joined;
	for (int k = 1; k < at.size(); k++) {
		QJsonObject c = clips[at[k]].toObject();
		c["state"] = "hidden";
		c["joinedInto"] = keep.value("id");
		joined << c.value("id").toString();
		clips[at[k]] = c;
	}
	keep["joined"] = QJsonArray::fromStringList(joined);
	keep["sig"] = signature(keep);
	keep["edited"] = now();
	clips[at.first()] = keep;
	l["clips"] = clips;
	save(file);
	*out = list(file);
	return {};
}

/* ---------------- videos ---------------- */

void BoothLists::load()
{
	const QJsonObject r = BoothFiles::readJson(BoothFiles::requestsFile());
	needApproval = r.value("approval").toBool(true);
	requests = r.value("pending").toArray();
	/* one asked before every video was made at once may say "after" */
	for (qsizetype i = 0; i < requests.size(); i++) {
		QJsonObject q = requests[i].toObject();
		q["when"] = "now";
		requests[i] = q;
	}
}

void BoothLists::saveRequests()
{
	BoothFiles::writeJson(BoothFiles::requestsFile(),
			      QJsonObject{{"approval", needApproval}, {"pending", requests}});
}

void BoothLists::setApproval(bool on)
{
	needApproval = on;
	saveRequests();
}

QJsonArray BoothLists::pending()
{
	return requests;
}

QString BoothLists::request(const QString &file, const BoothActor &who, const QString &clipId,
			    const QJsonObject &personal, QJsonObject *out, const QString &kind)
{
	if (!goodFile(file) || !resolve || resolve(file).isEmpty())
		return "unknown_recording";
	QJsonObject clip;
	const QJsonArray clips = listFor(file).value("clips").toArray();
	const int i = indexOf(clips, clipId);
	if (i >= 0) {
		clip = clips[i].toObject();
	} else if (!personal.isEmpty()) {
		QString err;
		clip = clean(personal, &err);
		if (!err.isEmpty())
			return err;
		clip["by"] = who.name;
		clip["byId"] = who.id;
	} else {
		return "unknown_clip";
	}
	QJsonObject req;
	req["rid"] = shortId();
	req["file"] = file;
	req["clip"] = clip;
	req["when"] = "now"; /* for phones from before 0.37 */
	req["by"] = who.name;
	req["byId"] = who.id;
	req["at"] = now();
	/* "piece": a missing part of a phone's video, cut with no extra time at the ends */
	if (!kind.isEmpty())
		req["kind"] = kind;
	if (who.controller || !needApproval) {
		QJsonObject job;
		bool already = false;
		const QString err = createJob(req, &job, &already);
		if (!err.isEmpty())
			return err;
		*out = QJsonObject{{"state", "queued"}, {"already", already}, {"job", job}};
		return {};
	}
	/* the same clip asked for again while it waits: one request */
	for (const QJsonValue &v : requests) {
		const QJsonObject r = v.toObject();
		if (r.value("file").toString() == file && r.value("clip").toObject().value("id") == clip.value("id")) {
			*out = QJsonObject{{"state", "waiting_approval"}, {"request", r}};
			return {};
		}
	}
	requests.append(req);
	saveRequests();
	*out = QJsonObject{{"state", "waiting_approval"}, {"request", req}};
	return {};
}

QString BoothLists::decide(const QString &rid, const BoothActor &who, bool approve, QJsonObject *out)
{
	if (!who.controller)
		return "not_controller";
	for (int i = 0; i < requests.size(); i++) {
		const QJsonObject r = requests[i].toObject();
		if (r.value("rid").toString() != rid)
			continue;
		requests.removeAt(i);
		saveRequests();
		if (!approve) {
			*out = QJsonObject{{"state", "denied"}, {"request", r}};
			return {};
		}
		QJsonObject job;
		bool already = false;
		const QString err = createJob(r, &job, &already);
		if (!err.isEmpty())
			return err;
		*out = QJsonObject{{"state", "queued"}, {"already", already}, {"job", job}};
		return {};
	}
	return "unknown_request";
}

/* a job as the devices see it: what was asked, with the PC app's word on it */
static QJsonObject jobView(const QJsonObject &j, const QJsonObject &s)
{
	QJsonObject o;
	for (const char *k : {"id", "created", "file", "date", "clipId", "n", "title", "by", "byId", "sig", "note",
			      "from", "to", "skips", "kind", "of", "height"})
		if (j.contains(k))
			o[k] = j.value(k);
	o["when"] = "now";
	o["state"] = s.value("state").toString("waiting");
	for (const char *k : {"progress", "output", "error", "errorCode", "updated", "finished", "reason", "margin",
			      "encoder", "length", "missing", "warning"})
		if (s.contains(k) && !s.value(k).isNull())
			o[k] = s.value(k);
	/* the finished video's picture and size, else the recording's picture (a smaller copy's is
	 * known once it is made) */
	QJsonObject video = s.value("video").toObject();
	if (o.value("state").toString() != "done")
		video.remove("bytes");
	if (video.isEmpty() && j.value("kind").toString() != "phone")
		video = BoothFiles::recordingVideo(j.value("file").toString());
	if (!video.isEmpty())
		o["video"] = video;
	return o;
}

QString BoothLists::createJob(const QJsonObject &req, QJsonObject *job, bool *already)
{
	const QString file = req.value("file").toString();
	const QJsonObject clip = req.value("clip").toObject();
	const QString path = resolve ? resolve(file) : QString();
	if (path.isEmpty())
		return "unknown_recording";
	QJsonArray sources{QJsonObject{{"path", path},
				       {"file", file},
				       {"from", clip.value("from")},
				       {"to", clip.value("to")},
				       {"skips", clip.value("skips")}}};
	/* A clip that runs on into the next file (OBS split the recording) is on that file's list
	 * too, under the same id: its parts are joined into one video. */
	QDir dir(BoothFiles::lists());
	QStringList others = dir.entryList({"*.json"}, QDir::Files, QDir::Name);
	for (const QString &name : others) {
		const QString other = name.chopped(5);
		if (other == file || other <= file)
			continue;
		const QJsonArray oc = listFor(other).value("clips").toArray();
		const int k = indexOf(oc, clip.value("id").toString());
		if (k < 0)
			continue;
		const QJsonObject part = oc[k].toObject();
		const QString otherPath = resolve(other);
		if (otherPath.isEmpty() || part.value("byId") != clip.value("byId"))
			continue;
		sources.append(QJsonObject{{"path", otherPath},
					   {"file", other},
					   {"from", part.value("from")},
					   {"to", part.value("to")},
					   {"skips", part.value("skips")}});
	}
	/* a waiting video of this clip that the new one takes the place of */
	QJsonObject replaced, replacedStatus;
	QStringList gone;
	/* the same video still to come, or being made: that one job */
	const QString sig = signature(clip), kind = req.value("kind").toString();
	QDir jobDir(BoothFiles::jobs());
	for (const QString &name : jobDir.entryList({"*.json"}, QDir::Files)) {
		QJsonObject j = BoothFiles::readJson(jobDir.filePath(name));
		if (j.value("file").toString() != file || j.value("clipId") != clip.value("id") ||
		    j.value("kind").toString() != kind)
			continue;
		const QString statusPath = QDir(BoothFiles::status()).filePath(name);
		const QJsonObject s = BoothFiles::readJson(statusPath);
		const QString state = s.value("state").toString("waiting");
		const bool working = state == "cutting" || state == "checking";
		if (!working && state != "waiting" && state != "paused")
			continue; /* done, failed, cancelled or gone: none of them stands in the way */
		const bool started = working || s.value("progress").toDouble() > 0;
		if (j.value("sig").toString() == sig && j.value("sources").toArray() == sources) {
			*job = jobView(j, BoothFiles::plainStatus(s));
			*already = true;
			return {};
		}
		/* the clip changed since (pieces with other times are simply other videos): the one not
		 * yet started would be made for nothing */
		if (kind.isEmpty() && !started) {
			replaced = j;
			replacedStatus = s;
			/* gone only once the new one is written */
			gone << name;
		}
	}
	/* what it shares with other clips on the list, for the video's details */
	QStringList notes;
	for (const QJsonValue &v : listFor(file).value("clips").toArray()) {
		const QJsonObject o = v.toObject();
		qint64 by = 0;
		if (o.value("id") == clip.value("id") || o.value("state").toString() != "official" ||
		    !overlaps(o, clip, &by))
			continue;
		notes << QString("Overlaps Clip %1 by %2").arg(o.value("n").toInt()).arg(hms(by));
	}
	/* the service's date: from OBS's file name ("2026-12-20 10-02-00.mkv"), else today */
	static const QRegularExpression datePattern(QStringLiteral("(\\d{4}-\\d{2}-\\d{2})"));
	const auto m = datePattern.match(file);
	const QString date = m.hasMatch() ? m.captured(1) : QDateTime::currentDateTime().toString("yyyy-MM-dd");

	QJsonObject j;
	j["id"] = shortId();
	j["created"] = now();
	j["when"] = "now";
	j["file"] = file;
	j["date"] = date;
	j["clipId"] = clip.value("id");
	j["n"] = clip.value("n").toInt();
	j["title"] = clip.value("title");
	j["by"] = req.value("by");
	j["byId"] = req.value("byId");
	j["sig"] = sig;
	j["sources"] = sources;
	j["from"] = clip.value("from");
	j["to"] = clip.value("to");
	j["skips"] = clip.value("skips");
	if (req.contains("kind")) {
		j["kind"] = req.value("kind");
		if (req.value("kind").toString() == "piece")
			j["margin"] = 0;
	}
	if (clip.contains("align"))
		j["align"] = clip.value("align");
	if (!notes.isEmpty())
		j["note"] = notes.join(". ");
	const QString id = j.value("id").toString();
	QString state = QStringLiteral("waiting");
	if (!replaced.isEmpty()) {
		/* in the old one's place: among the oldest first, in the order the person gave the list,
		 * and still paused if that was */
		j["created"] = replaced.value("created");
		if (replacedStatus.value("state").toString() == "paused") {
			state = QStringLiteral("paused");
			/* before the job file: the PC app must not see it unpaused */
			if (!BoothFiles::writeJson(QDir(BoothFiles::status()).filePath(id + ".json"),
						   QJsonObject{{"state", state}, {"updated", now()}}))
				return "write_failed";
		}
	}
	/* in the new job itself: from the moment it is there, the old one is no job (dropReplaced),
	 * so the PC app never takes both */
	if (!replaced.isEmpty())
		j["replaces"] = replaced.value("id");
	if (!BoothFiles::writeJson(jobDir.filePath(id + ".json"), j))
		return "write_failed";
	for (const QString &name : std::as_const(gone)) {
		QFile::remove(jobDir.filePath(name));
		QFile::remove(QDir(BoothFiles::status()).filePath(name));
	}
	if (!replaced.isEmpty()) {
		/* the other program may be writing the order: waited for up to 2 s (500 ms a try), and
		 * without the lock even then it is written all the same: the place matters more */
		QLockFile lock(BoothFiles::settingsLock());
		for (int i = 0; i < 4 && !BoothFiles::lockSettings(lock); i++) {
		}
		QJsonObject settings = BoothFiles::readJson(BoothFiles::settingsFile());
		QJsonArray order = settings.value("order").toArray();
		for (int i = 0; i < order.size(); i++)
			if (order[i] == replaced.value("id")) {
				order[i] = id;
				settings["order"] = order;
				BoothFiles::writeJson(BoothFiles::settingsFile(),
						      settings); /* if not: it keeps its age's place */
				break;
			}
	}
	*job = j;
	job->insert("state", state);
	const QJsonObject video = BoothFiles::recordingVideo(file);
	if (!video.isEmpty())
		job->insert("video", video);
	return {};
}

QJsonArray BoothLists::jobs()
{
	QDir dir(BoothFiles::jobs());
	QList<QJsonObject> all;
	/* the order the person gave the PC app's list: its jobs go first, in it, then the oldest */
	const QJsonArray order = BoothFiles::readJson(BoothFiles::settingsFile()).value("order").toArray();
	QHash<QString, int> place;
	for (int i = 0; i < order.size(); i++)
		place.insert(order[i].toString(), i);
	const QSet<QString> lost = BoothFiles::lostVideos();
	for (const QString &name : dir.entryList({"*.json"}, QDir::Files)) {
		const QJsonObject j = BoothFiles::readJson(dir.filePath(name));
		if (j.isEmpty())
			continue;
		QJsonObject s = BoothFiles::readJson(QDir(BoothFiles::status()).filePath(name));
		if (lost.contains(j.value("id").toString()))
			s = BoothFiles::asLost(s);
		QJsonObject o = jobView(j, BoothFiles::plainStatus(s));
		const auto at = place.constFind(o.value("id").toString());
		if (at != place.constEnd())
			o["order"] = at.value();
		if (j.contains("replaces"))
			o["replaces"] = j.value("replaces");
		all << o;
	}
	BoothFiles::dropReplaced(all);
	std::sort(all.begin(), all.end(), [](const QJsonObject &a, const QJsonObject &b) {
		return a.value("created").toInteger() > b.value("created").toInteger();
	});
	QJsonArray arr;
	for (const QJsonObject &o : all)
		arr.append(o);
	return arr;
}

QString BoothLists::setOrder(const BoothActor &who, const QJsonArray &ids, QJsonObject *out)
{
	if (!who.controller)
		return "not_controller";
	if (ids.isEmpty() || ids.size() > 500)
		return "bad_order";
	QStringList asked;
	for (const QJsonValue &v : ids) {
		if (!v.isString())
			return "bad_order";
		if (!asked.contains(v.toString()))
			asked << v.toString();
	}
	{
		QLockFile lock(BoothFiles::settingsLock());
		if (!BoothFiles::lockSettings(lock))
			return "busy";
		/* the PC app's other settings are in this file too: one that can't be read stays */
		QJsonObject settings;
		QFile f(BoothFiles::settingsFile());
		if (f.exists()) {
			if (!f.open(QIODevice::ReadOnly))
				return "write_failed";
			const QJsonDocument doc = QJsonDocument::fromJson(f.readAll());
			f.close();
			if (!doc.isObject())
				return "write_failed";
			settings = doc.object();
		}
		QStringList order;
		for (const QJsonValue &v : settings.value("order").toArray())
			order << v.toString();
		QList<QJsonObject> all;
		for (const QJsonValue &v : jobs())
			all << v.toObject();
		BoothFiles::sortForMaking(all, order);
		/* what is being made, finished or gone isn't moved: the list may have changed while
		 * the finger was down */
		QHash<QString, qsizetype> held; /* waiting or paused: id -> its place */
		for (qsizetype i = 0; i < all.size(); i++) {
			const QString state = all[i].value("state").toString();
			if (state == "waiting" || state == "paused")
				held.insert(all[i].value("id").toString(), i);
		}
		QList<qsizetype> places;
		QList<QJsonObject> moved;
		for (const QString &id : std::as_const(asked))
			if (held.contains(id)) {
				places << held.value(id);
				moved << all[held.value(id)];
			}
		std::sort(places.begin(), places.end());
		for (qsizetype i = 0; i < places.size(); i++)
			all[places[i]] = moved[i];
		/* the whole list, so that no job is left to its age */
		QJsonArray written;
		for (const QJsonObject &j : std::as_const(all))
			written.append(j.value("id"));
		settings["order"] = written;
		if (!BoothFiles::writeJson(BoothFiles::settingsFile(), settings))
			return "write_failed";
	}
	*out = QJsonObject{{"jobs", jobs()}};
	return {};
}

QJsonArray BoothLists::newlyDone()
{
	QJsonArray done;
	QHash<QString, QString> states;
	for (const QJsonValue &v : jobs()) {
		const QJsonObject j = v.toObject();
		const QString id = j.value("id").toString(), st = j.value("state").toString();
		states[id] = st;
		if (statesPrimed && st == "done" && lastState.value(id) != "done")
			done.append(j);
	}
	lastState = states;
	statesPrimed = true;
	return done;
}

void BoothLists::writeState(bool recording, bool streaming, std::optional<bool> paused)
{
	QJsonObject state{{"recording", recording}, {"streaming", streaming}, {"at", now()}};
	if (paused)
		state["paused"] = *paused;
	BoothFiles::writeJson(BoothFiles::stateFile(), state);
}

void BoothLists::writeClosed()
{
	/* "at" 0 is older than any reader allows, an older PC app too */
	BoothFiles::writeJson(BoothFiles::stateFile(),
			      QJsonObject{{"recording", false}, {"streaming", false}, {"paused", false}, {"at", 0}});
}
