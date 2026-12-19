/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#pragma once

/*
 * The booth's side of clipping with several devices (docs/PROTOCOL.md, "Booth list" and "Videos"),
 * in plain Qt so tests/booth-test.cpp can run it anywhere:
 *
 *  - the official clip list of each OBS recording, kept on the PC in lists/<recording>.json: the
 *    controller's clips, and others' clips once the controller accepts their suggestion. The
 *    plugin numbers them, so numbers never clash, and keeps who made each one.
 *  - requests for the real video of a clip, which wait for the controller's approval unless the
 *    controller made them or turned approval off.
 *  - the job files Clip Cutter works through (jobs/<id>.json, written here) and the status it
 *    writes back (status/<id>.json), and state.json, which tells Clip Cutter whether OBS is
 *    recording or streaming.
 *
 * Everything lives in one folder both programs find on their own: BoothFiles::root(), which is
 * "%LOCALAPPDATA%\OBS Director" on Windows.
 */

#include <QHash>
#include <QJsonArray>
#include <QJsonObject>
#include <QString>
#include <QStringList>

#include <functional>

namespace BoothFiles {
/* "<generic data>/OBS Director", or the folder a test set */
QString root();
void setRoot(const QString &dir);
QString lists();
QString jobs();
QString status();
QString stateFile();
QString requestsFile();
/* the lock Clip Cutter holds while it runs */
QString cutterLock();
/* writes atomically; false if it couldn't */
bool writeJson(const QString &path, const QJsonObject &o);
QJsonObject readJson(const QString &path);
} // namespace BoothFiles

/* who is asking: a connected phone or browser */
struct BoothActor {
	QString id;   /* deviceId */
	QString name; /* its name in OBS */
	bool controller = false;
};

class BoothLists {
public:
	/* the recording's full path on this PC, from its file name; empty if unknown */
	std::function<QString(const QString &file)> resolve;

	/* Each call answers an error code ("" when it worked) and fills *out. */

	/* {file, clips}: every clip of the recording's list, official, suggested and hidden */
	QJsonObject list(const QString &file);
	/* The controller's own clips in this recording, all of them: added or updated, and its
	 * official clips that aren't in [clips] any more taken off. */
	QString sync(const QString &file, const BoothActor &who, const QJsonArray &clips, QJsonObject *out);
	/* Anyone's clip offered to the booth (from the controller it goes straight on the list). The
	 * one who made a clip may change it later, also after it was accepted. */
	QString suggest(const QString &file, const BoothActor &who, const QJsonObject &clip, QJsonObject *out);
	/* controller: "official" (accept), "hidden" (Keep only the other one), "dismissed" (drop a
	 * suggestion), "removed" (take it off for good) */
	QString setState(const QString &file, const BoothActor &who, const QString &id, const QString &state,
			 QJsonObject *out);
	/* controller: one clip from the first's start to the last's end; the others are hidden */
	QString join(const QString &file, const BoothActor &who, const QStringList &ids, QJsonObject *out);

	/* ---- videos ---- */
	bool approval() const { return needApproval; }
	void setApproval(bool on);
	/* the real video of a clip of the list, or of [personal] (a clip not on the list) */
	QString request(const QString &file, const BoothActor &who, const QString &clipId, const QString &when,
			const QJsonObject &personal, QJsonObject *out, const QString &kind = QString());
	QString decide(const QString &rid, const BoothActor &who, bool approve, QJsonObject *out);
	QJsonArray pending();
	/* every job with Clip Cutter's word on it, newest first */
	QJsonArray jobs();
	/* jobs that finished since the last call (for "Videos ready") */
	QJsonArray newlyDone();
	void writeState(bool recording, bool streaming);

	/* the clip's fingerprint: changes when its times, cut-outs or title change */
	static QString signature(const QJsonObject &clip);
	/* "00:01:05" */
	static QString hms(qint64 ms);

	void load(); /* settings and pending requests */

	/* Lists another program (Clip Cutter's editor) changed on disk since this one last read or
	 * wrote them: read again, and answered so the plugin can tell the devices (list.changed). */
	QStringList reloadChanged();

private:
	QHash<QString, QJsonObject> cache; /* file -> list */
	QHash<QString, qint64> stamps;     /* file -> the list file's time when last read or written */
	QJsonObject &listFor(const QString &file);
	void save(const QString &file);
	QJsonObject clean(const QJsonObject &in, QString *error) const;
	QString createJob(const QJsonObject &req, QJsonObject *job);
	void saveRequests();
	bool needApproval = true;
	QJsonArray requests;
	QHash<QString, QString> lastState; /* job id -> state, for newlyDone */
	bool statesPrimed = false;
};
