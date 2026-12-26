/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License along
with this program. If not, see <https://www.gnu.org/licenses/>
*/

#include "recording-catalog.hpp"

#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QRandomGenerator>
#include <QSaveFile>

namespace {

QJsonObject aacToJson(const CatalogAac &a)
{
	return QJsonObject{{"state", a.state},
			   {"path", a.path},
			   {"bytes", double(a.bytes)},
			   {"sha256", a.sha256},
			   {"token", a.token},
			   {"track", a.track},
			   {"trackMatchesLive", a.trackMatchesLive},
			   {"madeAt", double(a.madeAt)},
			   {"error", a.error}};
}

CatalogAac aacFromJson(const QJsonObject &o)
{
	CatalogAac a;
	a.state = o.value("state").toString(QStringLiteral("none"));
	a.path = o.value("path").toString();
	a.bytes = qint64(o.value("bytes").toDouble());
	a.sha256 = o.value("sha256").toString();
	a.token = o.value("token").toString();
	a.track = o.value("track").toInt();
	a.trackMatchesLive = o.value("trackMatchesLive").toBool();
	a.madeAt = qint64(o.value("madeAt").toDouble());
	a.error = o.value("error").toString();
	return a;
}

QJsonArray toArray(const QStringList &l)
{
	QJsonArray a;
	for (const QString &s : l)
		a.append(s);
	return a;
}

QStringList fromArray(const QJsonValue &v)
{
	QStringList l;
	for (const QJsonValue &x : v.toArray())
		if (x.isString())
			l << x.toString();
	return l;
}

} // namespace

void RecordingCatalog::load(const QString &d)
{
	dir = d;
	entries.clear();
	order.clear();
	QFile f(QDir(dir).filePath(QStringLiteral("catalog.json")));
	if (f.open(QIODevice::ReadOnly)) {
		const QJsonObject root = QJsonDocument::fromJson(f.readAll()).object();
		keepDays = root.value("keepDays").toInt(30);
		for (const QJsonValue &v : root.value("recordings").toArray()) {
			const QJsonObject o = v.toObject();
			CatalogEntry e;
			e.file = o.value("file").toString();
			e.path = o.value("path").toString();
			if (e.file.isEmpty() || e.path.isEmpty())
				continue;
			e.startedAt = qint64(o.value("startedAt").toDouble());
			e.durationMs = qint64(o.value("durationMs").toDouble());
			e.endedAt = qint64(o.value("endedAt").toDouble());
			e.recTracks = o.value("recTracks").toInt(1);
			e.aac = aacFromJson(o.value("aac").toObject());
			e.syncWanted = fromArray(o.value("syncWanted"));
			e.syncedBy = fromArray(o.value("syncedBy"));
			e.updatedAt = qint64(o.value("updatedAt").toDouble());
			/* a copy that was being made when OBS closed stays "making": the server makes it again */
			entries.insert(e.file, e);
			order.removeAll(e.file);
			order.append(e.file);
		}
		return;
	}
	/* 0.9.3 kept only the recordings' paths, in recordings.json */
	QFile old(QDir(dir).filePath(QStringLiteral("recordings.json")));
	if (!old.open(QIODevice::ReadOnly))
		return;
	for (const QJsonValue &v : QJsonDocument::fromJson(old.readAll()).object().value("recordings").toArray()) {
		const QString path = v.toObject().value("path").toString();
		if (path.isEmpty() || !QFileInfo::exists(path))
			continue;
		upsert(QFileInfo(path).fileName(), QFileInfo(path).absoluteFilePath());
	}
	save();
}

bool RecordingCatalog::save() const
{
	if (dir.isEmpty())
		return false;
	QDir().mkpath(dir);
	QJsonArray list;
	for (const QString &name : order) {
		const CatalogEntry &e = entries[name];
		list.append(QJsonObject{{"file", e.file},
					{"path", e.path},
					{"startedAt", double(e.startedAt)},
					{"durationMs", double(e.durationMs)},
					{"endedAt", double(e.endedAt)},
					{"recTracks", e.recTracks},
					{"aac", aacToJson(e.aac)},
					{"syncWanted", toArray(e.syncWanted)},
					{"syncedBy", toArray(e.syncedBy)},
					{"updatedAt", double(e.updatedAt)}});
	}
	QJsonObject root{{"version", 1}, {"keepDays", keepDays}, {"recordings", list}};
	/* written to a temporary file and renamed over the old one, so a crash leaves one or the other */
	QSaveFile f(QDir(dir).filePath(QStringLiteral("catalog.json")));
	if (!f.open(QIODevice::WriteOnly))
		return false;
	f.write(QJsonDocument(root).toJson(QJsonDocument::Indented));
	return f.commit();
}

CatalogEntry *RecordingCatalog::find(const QString &file)
{
	auto it = entries.find(file);
	return it == entries.end() ? nullptr : &it.value();
}

const CatalogEntry *RecordingCatalog::find(const QString &file) const
{
	auto it = entries.constFind(file);
	return it == entries.constEnd() ? nullptr : &it.value();
}

CatalogEntry &RecordingCatalog::upsert(const QString &file, const QString &path)
{
	auto it = entries.find(file);
	if (it == entries.end()) {
		CatalogEntry e;
		e.file = file;
		e.path = path;
		e.updatedAt = QDateTime::currentMSecsSinceEpoch();
		it = entries.insert(file, e);
		order.append(file);
		prune(file);
		it = entries.find(file);
	} else if (!path.isEmpty()) {
		it->path = path;
	}
	return it.value();
}

QList<CatalogEntry *> RecordingCatalog::all()
{
	QList<CatalogEntry *> out;
	for (const QString &name : order)
		out << &entries[name];
	return out;
}

void RecordingCatalog::prune(const QString &keep)
{
	/* the oldest go first, but never one whose copy a phone still waits for, nor [keep] */
	for (int i = 0; order.size() > kMaxEntries && i < order.size();) {
		const QString name = order.at(i);
		if (name == keep || stillWanted(entries[name])) {
			i++;
			continue;
		}
		entries.remove(name);
		order.removeAt(i);
	}
}

QString RecordingCatalog::aacPathForToken(const QString &token) const
{
	if (token.isEmpty())
		return QString();
	for (const CatalogEntry &e : entries)
		if (e.aac.token == token && e.aac.state == "ready")
			return e.aac.path;
	return QString();
}

QString RecordingCatalog::ensureToken(CatalogEntry &e)
{
	if (e.aac.token.isEmpty()) {
		const quint64 a = QRandomGenerator::system()->generate64(),
			      b = QRandomGenerator::system()->generate64();
		e.aac.token = QStringLiteral("%1%2").arg(a, 16, 16, QChar('0')).arg(b, 16, 16, QChar('0'));
	}
	return e.aac.token;
}

qint64 RecordingCatalog::keepUntil(const CatalogEntry &e) const
{
	if (keepDays <= 0 || e.aac.madeAt <= 0)
		return 0;
	return e.aac.madeAt + qint64(keepDays) * 24 * 3600 * 1000;
}

bool RecordingCatalog::stillWanted(const CatalogEntry &e)
{
	for (const QString &d : e.syncWanted)
		if (!e.syncedBy.contains(d))
			return true;
	return false;
}

QList<CatalogEntry *> RecordingCatalog::expired(qint64 nowMs)
{
	QList<CatalogEntry *> out;
	for (CatalogEntry &e : entries) {
		const qint64 until = keepUntil(e);
		if (e.aac.state == "ready" && until > 0 && nowMs > until && !stillWanted(e))
			out << &e;
	}
	return out;
}

qint64 RecordingCatalog::copiesBytes() const
{
	qint64 n = 0;
	for (const CatalogEntry &e : entries)
		if (e.aac.state == "ready")
			n += e.aac.bytes;
	return n;
}

QJsonObject RecordingCatalog::forDevice(const CatalogEntry &e, const QString &deviceId) const
{
	QJsonObject aac{{"state", e.aac.state},
			{"bytes", double(e.aac.bytes)},
			{"sha256", e.aac.sha256},
			{"track", e.aac.track},
			{"trackMatchesLive", e.aac.trackMatchesLive},
			{"madeAt", double(e.aac.madeAt)},
			{"keepUntil", double(keepUntil(e))}};
	if (e.aac.state == "ready")
		aac["token"] = e.aac.token;
	if (!e.aac.error.isEmpty())
		aac["error"] = e.aac.error;
	return QJsonObject{{"file", e.file},
			   {"startedAt", double(e.startedAt)},
			   {"durationMs", double(e.durationMs)},
			   {"endedAt", double(e.endedAt)},
			   {"aac", aac},
			   {"syncWanted", e.syncWanted.contains(deviceId)},
			   {"synced", e.syncedBy.contains(deviceId)}};
}

int RecordingCatalog::trackForOrdinal(int recTracks, int ordinal)
{
	if (ordinal < 0)
		return 0;
	int n = 0;
	for (int bit = 0; bit < 6; bit++) {
		if (!(recTracks & (1 << bit)))
			continue;
		if (n == ordinal)
			return bit + 1;
		n++;
	}
	return 0;
}
