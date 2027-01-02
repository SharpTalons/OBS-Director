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
 *  - the picture of each recording (size, frame rate), which Clip Cutter finds with ffprobe and
 *    keeps in media/<recording>.json; a note in media/wanted asks for one.
 *
 * Everything lives in one folder both programs find on their own: BoothFiles::root(), which is
 * "%LOCALAPPDATA%\OBS Director" on Windows.
 */

#include <QHash>
#include <QJsonArray>
#include <QJsonObject>
#include <QSet>
#include <QString>
#include <QStringList>

#include <functional>
#include <optional>

class QLockFile;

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
/* {running, paused}: whether the PC app is open, and whether it holds its list just now
 * (paused by hand, or while OBS streams) */
QJsonObject cutterState(bool streaming);
/* The smaller copies made to send a video to a phone or browser (phone/<job>-<height>.mp4). Only
 * the extracted video is kept: a copy goes once it has been sent, or after a day if nobody came
 * for it, with its job and status, so asking again makes it afresh. */
QString phoneCopies();
void dropPhoneCopy(const QString &path);
/* drops copies older than maxAgeMs; how many went */
int prunePhoneCopies(qint64 maxAgeMs);
/* a copy whose file is gone but whose job says done: forgotten, so it can be made again */
void forgetMissingCopy(const QString &copyId);
/* writes atomically; false if it couldn't */
bool writeJson(const QString &path, const QJsonObject &o);
QJsonObject readJson(const QString &path);

/* ---- the PC app's settings, which the plugin writes too (the order of the videos) ---- */

QString settingsFile();
/* held from reading settings.json to writing it: a QLockFile of this path */
QString settingsLock();
/* takes it, waiting a moment; false if another still holds it */
bool lockSettings(QLockFile &lock);
/* the order videos are made in: those in [order] first, as it says, then the oldest */
void sortForMaking(QList<QJsonObject> &jobs, const QStringList &order);

/* ---- the picture of a video: {w, h (as shown), fps, fpsNum, fpsDen[, bytes]} ---- */

/* from ffprobe's JSON (kProbeEntries); empty if it has no picture it can tell */
QJsonObject videoOf(const QByteArray &probe);
extern const char *const kProbeEntries;
/* media/<recording>.json and media/wanted/<recording>.json */
QString media();
QString mediaWanted();
/* what is known of a recording's picture; empty while unknown */
QJsonObject recordingVideo(const QString &file);
/* asks Clip Cutter to find it */
void wantVideo(const QString &file, const QString &path);

/* ---- videos for a phone (video.fetch) ---- */

/* "1440", "1080", "720", "480", "360": that size, counted on the picture's shorter side;
 * anything else ("original", "full"): 0, as extracted */
int copySize(const QString &quality);
struct PhoneVideo {
	QString path;       /* the file to send; empty while a copy is being made */
	QString name;       /* what the phone calls it */
	QString copyId;     /* the job making the copy */
	bool added = false; /* that job is new */
};
/* The finished video of [job] (as BoothLists::jobs() gives it) in [quality]; the copy's job is
 * added to the waiting list when it isn't made yet. Answers an error code. */
QString phoneVideo(const QJsonObject &job, const QString &quality, const QString &device, const QString &deviceId,
		   PhoneVideo *out);

/* ---- whose video is it ---- */

/* a path as a key: Windows doesn't tell upper case from lower in file names */
QString pathKey(const QString &path);
/* Jobs whose "video" may be another clip's: before 0.34.0 two clips could get one file name, and
 * the earlier one's job went on pointing at it. The job that wrote the file as it is now keeps
 * it, as told by when each finished, then by the size and length each made; where that can't
 * decide, and for the others (and their phone copies), it is lost. */
QSet<QString> lostVideos();
/* the length an .mp4 says it has, in seconds; 0 if it doesn't say */
double mp4Seconds(const QString &path);
/* [jobs] without those another of them names in "replaces": their files are about to go */
void dropReplaced(QList<QJsonObject> &jobs);
/* [status] of such a job: "missing", with no video */
QJsonObject asLost(QJsonObject status);
/* a file's size and time: a video.fetch token is for that file only */
QString fileStamp(const QString &path);

/* ---- what went wrong, for people ---- */

/* The general sentence for a status' "errorCode" (piece_damaged, disk_full, recording_unreadable,
 * recording_missing, wrong_length, no_sound, save_failed, other): no paths, no program's words.
 * The PC app writes exact ones itself (cutter-engine.cpp); these are for when it has none.
 * [atMs] is the place in the recording, when one is known. */
QString plainError(const QString &code, qint64 atMs = -1);
/* a status written before 0.34.0 has ffmpeg's words or a path in "error": they move to "detail" */
QJsonObject plainStatus(QJsonObject status);

/* ---- how much a connection may send before a whole message is there ---- */

/* one message from a phone that was let in: room for clips.write's two 4 MB files, escaped */
constexpr qint64 kMaxLine = 12 * 1024 * 1024;
/* one that wasn't yet */
constexpr qint64 kMaxNewLine = 256 * 1024;
/* all connections' unfinished messages together */
constexpr qint64 kMaxHeld = 32 * 1024 * 1024;
/* what a sender is told when it went past them, before it is closed */
QJsonObject tooLargeMessage();
/* whether a connection may go on holding [mine] bytes while the others hold [others] */
bool mayHold(bool letIn, qint64 mine, qint64 others);

/* ---- clip lists beside a recording (clips.write) ---- */

/* the recording's file URL, percent-encoded: the form Premiere writes (file://localhost/C%3a/…),
 * else Final Cut's (file:///C:/…) */
QString fileUrl(const QString &path, bool premiere);
/* Saves args' "edl", "csv", "xml" and "fcpxml" as <name>.<ext> beside [recording], with
 * {{RECORDING_URL}} in the last two made the recording's URL. *written: {ext: file name}.
 * Answers an error code. */
QString writeClipFiles(const QString &recording, const QJsonObject &args, QJsonObject *written);
/* {"edl", "csv", "xml", "fcpxml"}, for welcome */
QJsonArray clipFileKinds();
} // namespace BoothFiles

/* The booth's 4-digit PIN (0.28): a phone or browser OBS hasn't allowed yet must give it before
 * OBS asks someone to press Allow. Kept in pin.json in the booth folder, salted and hashed, so the
 * plugin and the PC app read and set the same one. */
namespace BoothPin {
bool isSet();
/* true when pin is exactly four digits and matches */
bool check(const QString &pin);
/* four digits sets it; false if pin isn't four digits or it couldn't be saved */
bool set(const QString &pin);
void clear();
/* "1234"-style: exactly four digits */
bool valid(const QString &pin);
} // namespace BoothPin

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
	QString request(const QString &file, const BoothActor &who, const QString &clipId, const QJsonObject &personal,
			QJsonObject *out, const QString &kind = QString());
	QString decide(const QString &rid, const BoothActor &who, bool approve, QJsonObject *out);
	QJsonArray pending();
	/* every job with Clip Cutter's word on it, newest first */
	QJsonArray jobs();
	/* controller: the waiting and paused jobs in [ids], first to be made first, take the places
	 * they hold now in that order; every other job stays where it is. *out: {jobs} */
	QString setOrder(const BoothActor &who, const QJsonArray &ids, QJsonObject *out);
	/* jobs that finished since the last call (for "Videos ready") */
	QJsonArray newlyDone();
	/* [paused]: the recording is paused; left out where the caller doesn't say */
	void writeState(bool recording, bool streaming, std::optional<bool> paused = {});
	/* OBS is closing: says so at once, so the PC app needn't wait for the state to grow old */
	void writeClosed();

	/* the clip's fingerprint: changes when its times, cut-outs or title change */
	static QString signature(const QJsonObject &clip);
	/* "00:01:05" */
	static QString hms(qint64 ms);

	void load(); /* settings and pending requests */

	/* Lists another program (Clip Cutter's editor) changed on disk since this one last read or
	 * wrote them, and those whose recording's picture has been found since list() was asked:
	 * read again, and answered so the plugin can tell the devices (list.changed). */
	QStringList reloadChanged();

private:
	QHash<QString, QJsonObject> cache; /* file -> list */
	QHash<QString, qint64> stamps;     /* file -> the list file's time when last read or written */
	QSet<QString> awaitingVideo;       /* lists answered without "video" */
	QJsonObject &listFor(const QString &file);
	void save(const QString &file);
	QJsonObject clean(const QJsonObject &in, QString *error) const;
	/* The one way a job is made. The same video still waiting or being made is answered as it
	 * is (*already), with "when" changed if it hasn't started; a clip changed since takes the
	 * place of its job that hasn't started. */
	QString createJob(const QJsonObject &req, QJsonObject *job, bool *already);
	void saveRequests();
	bool needApproval = true;
	QJsonArray requests;
	QHash<QString, QString> lastState; /* job id -> state, for newlyDone */
	bool statesPrimed = false;
};
