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
 * "After the service" videos wait until OBS has stopped both recording and streaming
 * (state.json, which the plugin rewrites every 2 s; older than 15 s means OBS isn't running),
 * and everything pauses while OBS streams, if Settings say so.
 */

#include <QJsonArray>
#include <QJsonObject>
#include <QObject>
#include <QPointer>
#include <QProcess>
#include <QStringList>
#include <QTimer>

#include <functional>

struct CutterSettings {
	bool exact = true;      /* re-encode so the video starts on the exact frame; else copy (Fast) */
	double marginSec = 0.5; /* extra time before and after each clip */
	QString outputDir;      /* "<Videos>/OBS Director" when empty */
	bool pauseWhileStreaming = true;
	bool useGpu = true; /* NVENC, Quick Sync or AMF when the PC has one */
	bool keepAwake = true;
	bool shutdownWhenDone = false;
	bool lowPriority = true;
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
	void save() const;
	QString videosDir() const;
	QString backupsDir() const;
};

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
	void startNow(const QString &id); /* an "after the service" video, made now */
	void retry(const QString &id);
	void setMoved(const QString &oldPath, const QString &newPath);
	void setPausedAll(bool paused);

	/* the service is on: OBS recording or streaming, as state.json says */
	bool serviceLive(bool *streaming = nullptr) const;
	/* the H.264 encoder to use: a graphics card's if it works here, else libx264 */
	QString encoder();
	/* the graphics-card setting changed: the encoder is found out again; a test still running
	 * doesn't count */
	void resetEncoder();
	/* the encoder the last video used, for the window ("on the graphics card") */
	QString usedEncoder() const { return chosenEncoder; }
	/* the recording at [path], or where it went (moved by hand, or remuxed by OBS to .mp4) */
	QString locate(const QString &path) const;

signals:
	void changed();
	void finished(const QJsonObject &job); /* a video is ready */
	void allDone();                        /* the list emptied after work */

private:
	struct Range {
		QString path;
		double start, end; /* seconds in that file */
	};
	QList<Range> ranges(const QJsonObject &job, QString *missing) const;
	void begin(const QJsonObject &job);
	void makePhoneCopy();
	void nextStep();
	void runFfmpeg(const QStringList &args, std::function<void(bool ok, const QString &err)> done);
	void finishJob(bool ok, const QString &error);
	void check();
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
	QPointer<QProcess> checkProc, probeProc;
	QJsonObject status(const QString &id) const;
	void writeStatus(const QString &id, const QJsonObject &s);
	QString workDir(const QString &id) const;
	QString outputFor(const QJsonObject &job) const;
	void keepAwake(bool on);

	QTimer timer;
	qint64 lastPrune = 0; /* when copies made for sending were last tidied */
	QString current;
	QJsonObject job;
	QList<Range> parts;
	struct Piece {
		QString path;
		double start, len;
	};
	QList<Piece> pieces;
	int pieceIndex = 0;
	int attempt = 0;
	double expected = 0;
	QString out;
	QPointer<QProcess> proc;
	QString statusLine;
	QString chosenEncoder;
	bool didWork = false;
	bool cancelling = false;
};
