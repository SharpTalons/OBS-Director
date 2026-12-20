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
#include <QRandomGenerator>
#include <QRegularExpression>
#include <QSaveFile>
#include <QStandardPaths>
#include <QUuid>

#include <algorithm>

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
QString cutterLock()
{
	return QDir(root()).filePath("cutter/clip-cutter.lock");
}
bool writeJson(const QString &path, const QJsonObject &o)
{
	QDir().mkpath(QFileInfo(path).absolutePath());
	QSaveFile f(path);
	if (!f.open(QIODevice::WriteOnly))
		return false;
	const QByteArray bytes = QJsonDocument(o).toJson(QJsonDocument::Indented);
	return f.write(bytes) == bytes.size() && f.commit();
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
	return n;
}

void forgetMissingCopy(const QString &copyId)
{
	if (QFileInfo::exists(QDir(phoneCopies()).filePath(copyId + ".mp4")))
		return;
	const QString st = readJson(QDir(status()).filePath(copyId + ".json")).value("state").toString();
	if (st == "done" || st == "failed" || st == "cancelled") {
		QFile::remove(QDir(jobs()).filePath(copyId + ".json"));
		QFile::remove(QDir(status()).filePath(copyId + ".json"));
	}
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

QString BoothLists::request(const QString &file, const BoothActor &who, const QString &clipId, const QString &when,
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
	req["when"] = when == "now" ? "now" : "after";
	req["by"] = who.name;
	req["byId"] = who.id;
	req["at"] = now();
	/* "piece": a missing part of a phone's video, cut with no extra time at the ends */
	if (!kind.isEmpty())
		req["kind"] = kind;
	if (who.controller || !needApproval) {
		QJsonObject job;
		const QString err = createJob(req, &job);
		if (!err.isEmpty())
			return err;
		*out = QJsonObject{{"state", "queued"}, {"job", job}};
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
		const QString err = createJob(r, &job);
		if (!err.isEmpty())
			return err;
		*out = QJsonObject{{"state", "queued"}, {"job", job}};
		return {};
	}
	return "unknown_request";
}

QString BoothLists::createJob(const QJsonObject &req, QJsonObject *job)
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
	j["when"] = req.value("when");
	j["file"] = file;
	j["date"] = date;
	j["clipId"] = clip.value("id");
	j["n"] = clip.value("n").toInt();
	j["title"] = clip.value("title");
	j["by"] = req.value("by");
	j["byId"] = req.value("byId");
	j["sig"] = signature(clip);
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
	if (!BoothFiles::writeJson(QDir(BoothFiles::jobs()).filePath(j.value("id").toString() + ".json"), j))
		return "write_failed";
	*job = j;
	return {};
}

QJsonArray BoothLists::jobs()
{
	QDir dir(BoothFiles::jobs());
	QList<QJsonObject> all;
	for (const QString &name : dir.entryList({"*.json"}, QDir::Files)) {
		QJsonObject j = BoothFiles::readJson(dir.filePath(name));
		if (j.isEmpty())
			continue;
		const QJsonObject s = BoothFiles::readJson(QDir(BoothFiles::status()).filePath(name));
		QJsonObject o;
		for (const char *k : {"id", "created", "when", "file", "date", "clipId", "n", "title", "by", "byId",
				      "sig", "note", "from", "to", "skips", "kind", "of"})
			if (j.contains(k))
				o[k] = j.value(k);
		o["state"] = s.value("state").toString("waiting");
		for (const char *k :
		     {"progress", "output", "error", "updated", "reason", "margin", "encoder", "length"})
			if (s.contains(k))
				o[k] = s.value(k);
		all << o;
	}
	std::sort(all.begin(), all.end(), [](const QJsonObject &a, const QJsonObject &b) {
		return a.value("created").toInteger() > b.value("created").toInteger();
	});
	QJsonArray arr;
	for (const QJsonObject &o : all)
		arr.append(o);
	return arr;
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

void BoothLists::writeState(bool recording, bool streaming)
{
	BoothFiles::writeJson(BoothFiles::stateFile(),
			      QJsonObject{{"recording", recording}, {"streaming", streaming}, {"at", now()}});
}
