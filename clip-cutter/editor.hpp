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
 * Clip Cutter's editor: changes a booth clip on the PC, with the recording's picture and sound.
 *
 * The picture at the playhead comes from FFmpeg (one frame, the latest asked for wins), the sound's
 * outline from FFmpeg's sound as numbers, and playing runs FFmpeg at the recording's own pace
 * (picture into the window; sound through Windows' wave player). Saving writes the clip to the
 * booth list as the controller would, so the plugin sends it to every phone, and the video made
 * from it uses the new times.
 */

#include "clip-model.hpp"

#include <QDialog>
#include <QElapsedTimer>
#include <QHash>
#include <QImage>
#include <QJsonObject>
#include <QPointer>
#include <QProcess>
#include <QTimer>
#include <QWidget>

#include <functional>
#include <memory>

class QLabel;
class QLineEdit;
class QPushButton;
class CutterEngine;
class WaveSink;

/* the picture, letterboxed on black */
class PictureView : public QWidget {
	Q_OBJECT
public:
	explicit PictureView(QWidget *parent = nullptr);
	void setImage(const QImage &img);
	void setNote(const QString &note);
	QSize sizeHint() const override { return {960, 540}; }
	bool hasHeightForWidth() const override { return true; }
	int heightForWidth(int w) const override { return w * 9 / 16; }

protected:
	void paintEvent(QPaintEvent *) override;

private:
	QImage image;
	QString note;
};

/* the sound's outline with the clip's start and end, its cut-outs, the playhead and time marks */
class TimelineView : public QWidget {
	Q_OBJECT
public:
	explicit TimelineView(QWidget *parent = nullptr);
	void setOutline(const Outline *o)
	{
		outline = o;
		update();
	}
	void setEdit(const ClipEdit &e)
	{
		edit = e;
		update();
	}
	void setPlayhead(qint64 ms)
	{
		playhead = ms;
		update();
	}
	void setLimits(qint64 a, qint64 b); /* what may be shown: the loaded outline */
	void setCutFrom(qint64 ms)
	{
		cutFrom = ms;
		update();
	}
	void showWhole(); /* the clip with some room either side */
	void zoom(double factor);
	QSize sizeHint() const override { return {960, 150}; }
	QSize minimumSizeHint() const override { return {320, 130}; }

signals:
	void seek(qint64 ms);
	/* a handle moved; [done] when it was let go */
	void edgesMoved(qint64 from, qint64 to, bool done);

protected:
	void paintEvent(QPaintEvent *) override;
	void mousePressEvent(QMouseEvent *e) override;
	void mouseMoveEvent(QMouseEvent *e) override;
	void mouseReleaseEvent(QMouseEvent *e) override;
	void wheelEvent(QWheelEvent *e) override;
	void resizeEvent(QResizeEvent *) override { update(); }

private:
	double xOf(qint64 ms) const;
	qint64 msAt(double x) const;
	QRectF waveRect() const;

	const Outline *outline = nullptr;
	ClipEdit edit;
	qint64 playhead = 0, cutFrom = -1;
	qint64 limitA = 0, limitB = 1000, viewA = 0, viewB = 1000;
	enum class Drag { None, Start, End, Playhead } drag = Drag::None;
};

class ClipEditor : public QDialog {
	Q_OBJECT
public:
	/* [file] is the recording's name in the booth list, [clip] the clip as the list has it */
	ClipEditor(CutterEngine *engine, const QString &file, const QString &recording, const QJsonObject &clip,
		   QWidget *parent = nullptr);
	~ClipEditor() override;
	/* the way back along the top: "← Services › Sunday 20 December › Clip 2 · …" */
	void setCrumbs(const QString &page, const QString &service);
	/* leaves (asking first if there are changes) */
	void reject() override;

protected:
	void keyPressEvent(QKeyEvent *e) override;

private:
	void probe();
	void loadOutline(qint64 a, qint64 b);
	void showFrame(qint64 ms);
	void grabNext();
	void seek(qint64 ms, bool picture = true);
	void step(int frames);
	void apply(const ClipEdit &e, bool record = true);
	void refresh();
	void nextSilence(bool fromStart);
	bool save(bool makeVideo);

	void play();
	void stopPlaying();
	void playFrom(qint64 ms);
	void onVideo();
	void onAudio();
	void tickPlay();
	bool playing() const { return playTimer.isActive(); }

	CutterEngine *engine;
	QString file, recording;
	QJsonObject clip;
	ClipEdit original;
	EditHistory history;
	Outline outline;
	qint64 duration = 0; /* the recording's length, ms */
	double fps = 30;
	int srcW = 1920, srcH = 1080;
	qint64 playhead = 0;
	qint64 loadA = 0, loadB = 0; /* the part of the recording whose sound is read */
	qint64 cutFrom = -1;
	QList<QPair<qint64, qint64>> silenceList;
	int silenceIndex = 0;
	bool saved = false;

	/* pictures */
	QPointer<QProcess> grabber;
	qint64 grabbing = -1, wanted = -1;
	QHash<qint64, QImage> frames;
	QList<qint64> frameOrder;

	/* the outline */
	QPointer<QProcess> wave;
	int carry = 0;
	float carryPeak = 0;

	/* playing */
	QPointer<QProcess> video, audio;
	QByteArray videoBuf;
	int playW = 640, playH = 360;
	qint64 playStart = 0;
	QElapsedTimer clock;
	QTimer playTimer;
	std::unique_ptr<WaveSink> sink;

	PictureView *picture = nullptr;
	TimelineView *timeline = nullptr;
	QLineEdit *titleEdit = nullptr, *startEdit = nullptr, *lengthEdit = nullptr, *endEdit = nullptr;
	QLabel *timeLabel = nullptr, *keptLabel = nullptr, *silenceLabel = nullptr, *note = nullptr;
	QWidget *silenceRow = nullptr;
	QPushButton *crumbA = nullptr, *crumbB = nullptr;
	QPushButton *playButton = nullptr, *cutButton = nullptr, *backButton = nullptr, *undoButton = nullptr,
		    *redoButton = nullptr, *resetButton = nullptr, *saveButton = nullptr, *makeButton = nullptr;
};
