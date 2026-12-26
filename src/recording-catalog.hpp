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

#pragma once

#include <QHash>
#include <QJsonObject>
#include <QString>
#include <QStringList>

/*
 * Every recording OBS made while the plugin ran, kept in catalog.json in the plugin's config
 * folder so it survives OBS restarting: where it is, how long it ran, and the AAC copy of its
 * sound that the plugin makes when it stops (where, how big, its SHA-256, the token a phone
 * fetches it with, which track it came from) and which phones want that copy and have it.
 *
 * Plain Qt, no OBS calls: the server owns one and saves it after each change.
 */

struct CatalogAac {
	/* none, making, ready, failed, deleted */
	QString state = QStringLiteral("none");
	QString path;
	qint64 bytes = 0;
	QString sha256;
	QString token;
	/* the OBS track (1-6) the sound came from, and whether that is the mix the phones hear */
	int track = 0;
	bool trackMatchesLive = false;
	qint64 madeAt = 0;
	QString error;
};

struct CatalogEntry {
	QString file;
	QString path;
	qint64 startedAt = 0;
	qint64 durationMs = 0;
	/* when OBS stopped it (0: not known, from before 0.40); later than its start and length say
	 * when it was paused */
	qint64 endedAt = 0;
	/* the recording's audio tracks, as OBS's RecTracks bitmask (bit 0 = track 1) */
	int recTracks = 1;
	CatalogAac aac;
	/* device IDs: marked "Sync when it stops", and holding a verified copy */
	QStringList syncWanted;
	QStringList syncedBy;
	qint64 updatedAt = 0;
};

class RecordingCatalog {
public:
	static constexpr int kMaxEntries = 500;

	/* Reads catalog.json from [dir]; from an older plugin's recordings.json when there is none. */
	void load(const QString &dir);
	/* Writes catalog.json, whole or not at all. */
	bool save() const;

	CatalogEntry *find(const QString &file);
	const CatalogEntry *find(const QString &file) const;
	/* The entry for [file] at [path], made if new; the newest kMaxEntries are kept, apart from
	 * any whose copy a phone still wants. */
	CatalogEntry &upsert(const QString &file, const QString &path);
	QList<CatalogEntry *> all();

	/* The .m4a for a token, or empty. */
	QString aacPathForToken(const QString &token) const;
	/* A token for the entry's copy: 128 random bits, kept for good. */
	QString ensureToken(CatalogEntry &e);

	/* How long copies are kept, in days; 0 = for ever. */
	int keepDays = 30;
	qint64 keepUntil(const CatalogEntry &e) const;
	/* Whether a phone that marked it is still waiting for a verified copy. */
	static bool stillWanted(const CatalogEntry &e);
	/* Copies past their keep-until that no phone is waiting for. */
	QList<CatalogEntry *> expired(qint64 nowMs);
	/* The space the copies that are there take. */
	qint64 copiesBytes() const;

	/* What a device is told about an entry: never paths; whether it marked it and has it. */
	QJsonObject forDevice(const CatalogEntry &e, const QString &deviceId) const;

	/* The OBS track number (1-6) of the [ordinal]th recorded track in [recTracks], or 0. */
	static int trackForOrdinal(int recTracks, int ordinal);

private:
	QString dir;
	QHash<QString, CatalogEntry> entries;
	QStringList order; /* file names, oldest first */
	void prune(const QString &keep);
};
