/*
Clip Cutter (OBS Director)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#pragma once

/*
 * Clip Cutter's engine, in plain Qt (QtCore) so tests/cutter-test.cpp can run it with any ffmpeg.
 *
 * It works through the waiting list the OBS Director plugin writes (BoothFiles::jobs()), one video
 * at a time, and writes its word on each to BoothFiles::status(). A video is cut from the OBS
 * recording in pieces of at most 10 seconds, each finished piece kept, so a power cut or a crash
 * loses at most the piece that was being made: when Clip Cutter starts again it carries on from
 * the next one. The pieces are then joined, the sound encoded once, and the result checked
 * (length, picture and sound present) before it is called done.
 *
 * No two runs of ffmpeg ever write one file (each has a name of its own), ffmpeg ends with this
 * app however the app ends, and no piece is used until ffprobe has read it through: a bad one is
 * made again another way. What goes wrong is told in one or two plain sentences with the exact
 * reason, found by looking (never guessed from ffmpeg's words); those go to the status' "detail"
 * and to cutter/work/log.txt. What was captured is made: a clip that runs past the end of its
 * recording, or has a gap in it, gets "missing" and "warning" in its status. That is told from a
 * list of the source's packets which each cut writes beside its piece, so a recording is not read
 * a second time.
 *
 * A finished video's name is never taken from another clip's: that one gets " (2)". An earlier
 * video of the same clip is renamed " (earlier 1)", and every job that had it follows.
 *
 * Videos are made while OBS records; no new one starts while OBS streams, if Settings say so
 * (state.json, which the plugin rewrites every 2 s; older than 15 s means OBS isn't running).
 *
 * Beside that, one at a time and whatever the list is doing, ffprobe finds the size and frame
 * rate of each job's recording, of the recordings devices ask about (media/wanted) and of
 * finished videos. One that can't be read yet (still being written) is tried again.
 */

#include <QJsonArray>
#include <QHash>
#include <QJsonObject>
#include <QObject>
#include <QPointer>
#include <QProcess>
#include <QSet>
#include <QStringList>
#include <QThread>
#include <QTimer>

#include <atomic>
#include <functional>
#include <limits>
#include <memory>

/* [p], not yet started, is ended by Windows when this app ends, also when it crashes or is ended
 * from outside: an ffmpeg left behind would write on into files the next app is making */
void endWithApp(QProcess *p);

struct CutterSettings {
	bool exact = true;      /* re-encode so the video starts on the exact frame; else copy (Fast) */
	double marginSec = 0.5; /* extra time before and after each clip */
	QString outputDir;      /* "<Videos>/OBS Director" when empty */
	bool pauseWhileStreaming = true;
	bool useGpu = true; /* NVENC, Quick Sync or AMF when the PC has one */
	bool keepAwake = true;
	bool shutdownWhenDone = false;
	bool lowPriority = true;
	bool phoneMessages = true;    /* a chat message to the desk pops up (the plugin reads it too) */
	bool startWithWindows = true; /* kept in step with startWhen, for older plugins */
	/* when this app starts, in the taskbar: "windows" (with Windows), "obs" (when OBS starts; the
	 * plugin starts it) or "manual" (only when opened, or when OBS needs a video made) */
	QString startWhen = "windows";
	bool pausedAll = false;
	/* the daily backup (booth-backup.hpp): where, empty for "<Documents>/OBS Director backups",
	 * and when the last one was made */
	QString backupDir;
	qint64 lastBackup = 0;
	QJsonObject moved; /* recording path -> where it is now (Find recording…) */
	QStringList order; /* job ids in the order the person put them */

	static QString path();
	static CutterSettings load();
	/* [orderMoved]: [order] is the person's new one; else the file keeps its own */
	void save(bool orderMoved = false) const;
	/* save() without taking the lock (BoothFiles::settingsLock): for who holds it already */
	void write(bool orderMoved) const;
	QString videosDir() const;
	QString backupsDir() const;
};

struct PacketList; /* the packets a cut found, cutter-engine.cpp */

class CutterEngine : public QObject {
	Q_OBJECT

public:
	/* OBS is open: the plugin rewrote state.json within the last 15 s */
	bool obsRunning() const;
	explicit CutterEngine(QObject *parent = nullptr);
	~CutterEngine() override;

	CutterSettings settings;
	QString ffmpeg = "ffmpeg";
	QString ffprobe = "ffprobe";
	/* a piece's length; tests make it short */
	double pieceSec = 10.0;
	/* how long before a video that couldn't be read is tried again */
	qint64 probeRetryMs = 15000;
	/* how long a recording may stand still, OBS saying it records, before a clip that waits for
	 * it is made from what there is */
	qint64 stallMs = 120000;
	/* the free bytes on the drive of a folder, -1 if not known; tests say otherwise */
	std::function<qint64(const QString &)> freeBytes;
	std::function<qint64(const QString &)> totalBytes;
	/* whether a file can be renamed from one folder to the other; empty: by their drives */
	std::function<bool(const QString &, const QString &)> sameDrive;
	/* whether a drive ("E:") is connected; tests say otherwise */
	std::function<bool(const QString &)> driveThere;
	/* how long ffprobe may take over a job's file, plus its size at half of 5 MB/s */
	qint64 probeBaseMs = 60000;

	void start(); /* checks every 2 s */
	void stop();
	/* one look at the waiting list; starts the next video if one may go */
	void tick();
	bool busy() const { return !current.isEmpty(); }
	QString currentJob() const { return current; }

	/* every job with its status, in the order they'll be made */
	QJsonArray jobs() const;
	/* what the engine is doing, in words, for the window and the tray */
	QString line() const { return statusLine; }

	/* the person's actions */
	void cancel(const QString &id);
	void setPaused(const QString &id, bool paused);
	void moveJob(const QString &id, int delta);
	/* a dragged row: right after [above], last when nothing is [below] it, first when nothing is
	 * above; against the order as it is now */
	void moveJobTo(const QString &id, const QString &above, const QString &below);
	void retry(const QString &id);
	void setMoved(const QString &oldPath, const QString &newPath);
	void setPausedAll(bool paused);
	/* a line in cutter/work/log.txt */
	void log(const QString &line);

	/* the service is on: OBS recording or streaming, as state.json says */
	bool serviceLive(bool *streaming = nullptr) const;
	/* no video starts: OBS streams, Settings say to wait, and nobody paused the list by hand */
	bool heldByStream() const;
	/* the H.264 encoder to use: a graphics card's if it works here, else libx264 */
	QString encoder();
	/* the graphics-card setting changed: the encoder is found out again; a test still running
	 * doesn't count */
	void resetEncoder();
	/* the encoder the last video used, for the window ("on the graphics card") */
	QString usedEncoder() const { return chosenEncoder; }
	/* the recording at [path], or where it went (moved by hand, or remuxed by OBS to .mp4) */
	QString locate(const QString &path) const;
	/* a finished job's video where it is now: where it was saved, or the same name in the videos
	 * folder or on another drive letter; empty when it is nowhere to be found */
	QString locateVideo(const QJsonObject &job) const;
	/* the drives' roots ("E:/"); tests say otherwise */
	std::function<QStringList()> drives;

signals:
	void changed();
	void finished(const QJsonObject &job); /* a video is ready */
	void allDone();                        /* the list emptied after work */

private:
	struct Range {
		QString path;
		double start, end; /* seconds in that file */
		int part;          /* which of the job's recordings */
	};
	/* the stretches of the recordings the job asks for, [margin] seconds more at its two ends */
	QList<Range> ranges(const QJsonObject &job, double margin, QString *missing) const;
	void begin(const QJsonObject &job);
	/* looks at each recording (length, sound, codec), then surveys them */
	void probeSources(QStringList paths);
	/* cuts the parts to what the files say they hold, and starts; nothing more is read first */
	void plan();
	/* where [path] really ends, read from [low] on: only when a cut came out without the end */
	void readEnd(const QString &path, double low, std::function<void(double reach)> then);
	QString stops(const QString &path) const;
	/* something of the clip that isn't there */
	struct Lack {
		QString path;
		double from, to;
		enum Kind { End, Gap, Damage, Picture, Sound } kind;
	};
	/* "missing" and "warning" from [lacks] */
	bool tell(const QList<Lack> &lacks);
	/* every piece is made: what they hold against what was asked, then join() */
	void account();
	void join();
	void waitForPieces(const QString &path, double lacking);
	/* the job ends here, nothing retried */
	void fail(const QString &state, const QString &code, const QString &words, const QString &detail);
	/* a recording that is there but can't be read: finds out why */
	void cantOpen(const QString &path, const QString &said);
	/* OBS records into [path] now */
	bool stillRecording(const QString &path) const;
	/* whether a clip that needs [lacking] seconds more of [path] than are in it should wait */
	bool keepWaiting(const QString &path, double lacking);
	void waitForRecording(const QString &path, double lacking, const QString &detail, const QString &words = {});
	/* the recordings of the parts, each once */
	QStringList recordings() const;
	/* a piece failed every way: finds out why, then ends the job */
	void whyPiece(const QString &code, const QString &detail);
	/* why a recording isn't where it was */
	QString whyGone(const QString &path) const;
	/* why nothing can be saved in [folder] (the app's [ours], or for videos); empty if it can.
	 * Looks at the disk: only after a failure */
	QString whyNoSave(const QString &folder, bool ours) const;
	QString whySaveFailed() const;
	void copyMissing();
	/* whether there is room for this video; if not, the job waits, or fails if it never can */
	bool roomFor();
	bool oneDrive(const QString &a, const QString &b) const;
	/* the job goes back to waiting, its pieces kept, and is looked at again later */
	void putOff(const QString &code, const QString &words, const QString &detail, qint64 ms);
	void waitForSpace(const QString &detail);
	/* copies the joined video to the videos' drive in the background, then [then] */
	void copyAcross(const QString &to, std::function<void()> then);
	/* writes the job's status as being cut, and cuts */
	void startCutting();
	/* reads the video to copy first: one no larger than asked for needs no copy */
	void startPhoneCopy();
	void makePhoneCopy();
	void nextStep();
	void runFfmpeg(const QStringList &args, std::function<void(bool ok, const QString &err)> done);
	/* [detail] the program's words, [words] the sentence; empty: the code's own */
	void finishJob(bool ok, const QString &code = {}, const QString &detail = {}, const QString &words = {});
	struct Piece {
		QString path;
		double start, len;
	};
	/* what the source had where a piece was cut (empty: nothing), as seconds in that file */
	struct Made {
		QList<QPair<double, double>> picture, sound;
		bool damaged = false; /* no playable piece could be made: left out */
		bool leadsIn = false; /* a fast copy with a picture from before the clip */
		bool soundHole = false;
		qint64 had = 0; /* the recording's size when the piece was cut */
		double reach() const
		{
			return std::max(picture.isEmpty() ? 0.0 : picture.last().second,
					sound.isEmpty() ? 0.0 : sound.last().second);
		}
	};
	QHash<int, Made> made;
	/* how piece [i] may be made, in the order they're tried */
	QStringList ways();
	void makePiece();
	void checkPiece(const QString &file, const Piece &piece, std::function<void(const QString &why)> then,
			std::shared_ptr<PacketList> list = {});
	void pieceFailed(const QString &code, const QString &detail);
	/* checks every piece again, remakes the bad ones and joins once more; false if done already */
	bool joinAgain(const QString &why);
	/* stops the video being made; its ffmpeg is waited for before the job starts again */
	void stopRun();
	void check();
	enum class Probe { Ok, Bad, TooLong, Missing };
	/* ffprobe with [args], the last one the file, in the background */
	QProcess *runProbe(const QStringList &args,
			   std::function<void(Probe, const QByteArray &out, const QString &err)> then);
	/* the same for the job being made: [then] only for this run, and only with an answer. No
	 * ffprobe fails the job; one that took too long leaves it for later, nothing judged. */
	void probeJob(const QStringList &args, std::function<void(bool ok, const QByteArray &, const QString &)> then);
	/* finds one picture still unknown, if none is being looked for */
	void probeNext();
	/* the checked video takes its name */
	void save();
	/* what check() decides from ffprobe's answer */
	void checked(const QByteArray &probe);
	/* tries the graphics card's encoders from [i] on, in the background; then [then] */
	void probeEncoders(int i, std::function<void()> then);
	bool probing = false;
	/* raised at each start of a video and each pause or cancel: a background answer counts only
	 * for the run that asked */
	quint64 run = 0;
	/* raised when the encoder is reset: a graphics-card test from before doesn't count */
	quint64 encoderRun = 0;
	QPointer<QProcess> checkProc, probeProc, mediaProc;
	struct Unread {
		int times = 0;
		qint64 next = 0;
		QString stamp; /* the file as it was */
	};
	QHash<QString, Unread> unread; /* videos ffprobe couldn't read */
	bool exact = true;             /* the job being made: its own mode, not the setting */
	QJsonObject madeVideo;         /* the picture of the video just made */
	QJsonObject status(const QString &id) const;
	void writeStatus(const QString &id, const QJsonObject &s);
	QString workDir(const QString &id) const;
	QString outputFor(const QJsonObject &job) const;
	/* moves the video just made to its name; where it went, empty if it couldn't */
	QString place(const QString &made);
	/* writes down, once, the videos that may be another clip's (BoothFiles::lostVideos) */
	void settleLost();
	void keepAwake(bool on);

	QTimer timer;
	qint64 lastPrune = 0; /* when copies made for sending were last tidied */
	QString current;
	QJsonObject job;
	QList<Range> parts;
	QList<Piece> pieces;
	struct Source {
		double duration = 0; /* 0: not known */
		double startTime = 0;
		qint64 size = 0;
		bool sound = false, h264 = false;
		/* where it stops, when the file says that is before the clip does */
		double end = std::numeric_limits<double>::infinity();
		bool saidSo = false;  /* the file states that length itself */
		bool writing = false; /* it ended too soon, and was being written when that was read */
	};
	QHash<QString, Source> sources;
	QList<Range> own; /* the clip itself, without the extra time */
	QJsonArray missingNow;
	QString warningNow;
	QSet<int> recut; /* pieces cut a second time in this run */
	bool probedAgain = false;
	struct Held {
		QString path;
		qint64 size;
		double lacking;
	};
	QHash<QString, Held> held; /* job -> what it waits for OBS to write */
	struct Growth {
		qint64 size = -1, since = 0;
	};
	QHash<QString, Growth> growth;  /* recording -> when it last grew */
	QHash<QString, double> realEnd; /* where a recording was found to end */
	double allowance = 0;           /* how much shorter than asked the video may come out */
	qint64 needBytes = 0;           /* free space the job wants, in needFolder */
	QString needFolder;
	QSet<int> checkedPieces; /* read through in this run */
	QHash<int, int> tries;   /* piece -> ways that failed */
	bool joinedAgain = false;
	QString joined;                                 /* the video just joined */
	QMultiHash<QString, QPointer<QProcess>> killed; /* job -> its ffmpeg and ffprobe, told to end */
	QHash<QString, qint64> later;                   /* job -> when to look at it again */
	QHash<QString, int> unanswered;                 /* job -> probes that took too long */
	std::shared_ptr<std::atomic<bool>> stopCopy;
	QPointer<QThread> copier;
	int pieceIndex = 0;
	int attempt = 0;
	double expected = 0;
	QString out;
	QPointer<QProcess> proc;
	QString statusLine;
	QString chosenEncoder;
	bool didWork = false;
};
