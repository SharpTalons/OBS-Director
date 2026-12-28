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
 *
 * Laid out as the phone's Edit audio, for mouse and keys: the top bar (close, the way back, the
 * clip's name, ‹ Clip 2 of 4 ›, Save and extract video with its menu), the picture with the times
 * and lists on its right; then in the phone's order the clip's length (with Reset, undo, redo,
 * Center playhead and Whole recording), the overview of the read sound, the timeline, the transport, and Start here,
 * Cut out, End here with the one status line.
 */

#include "clip-model.hpp"

#include <QDialog>
#include <QElapsedTimer>
#include <QFocusEvent>
#include <QHash>
#include <QImage>
#include <QJsonObject>
#include <QPointer>
#include <QProcess>
#include <QTimer>
#include <QWidget>

#include <functional>
#include <memory>

class QBoxLayout;
class QFrame;
class QLabel;
class QLineEdit;
class QPushButton;
class QScrollArea;
class QVBoxLayout;
class CutterEngine;
class WaveSink;
namespace Kit {
class ToolKey;
class RoundKey;
} // namespace Kit

/* the picture, letterboxed on black; a click plays or pauses */
class PictureView : public QWidget {
	Q_OBJECT
public:
	explicit PictureView(QWidget *parent = nullptr);
	void setImage(const QImage &img);
	void setNote(const QString &note);
	QString noteText() const { return note; }
	/* a button shown under the note (Find recording…) */
	void setAction(QPushButton *button);
	QSize sizeHint() const override { return {960, 540}; }
	QSize minimumSizeHint() const override { return {280, 96}; }

signals:
	void clicked();

protected:
	void paintEvent(QPaintEvent *) override;
	void resizeEvent(QResizeEvent *) override;
	void mousePressEvent(QMouseEvent *e) override;

private:
	QImage image;
	QString note;
	QPointer<QPushButton> action;
};

/* the sound's outline with the ruler on top, the clip in blue with its two handles, the cut-outs
 * hatched red with their length, and the playhead */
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
	void setPlayhead(qint64 ms);
	void setLimits(qint64 a, qint64 b); /* what may be shown: the read sound */
	void setChosen(int cut)
	{
		chosen = cut;
		update();
	}
	/* said across the sound when there is none to show */
	void setSoundNote(const QString &n)
	{
		soundNote = n;
		update();
	}
	void showWhole(); /* the clip with some room either side */
	/* that is what is shown */
	bool atClip() const;
	/* "Center playhead": the same zoom with the playhead exactly in the middle, past an end of what
	 * may be shown if need be (up to half a view) */
	void centre();
	/* a press that plays: [ms] in view at once, 15% from the left; in view already, nothing moves */
	void reveal(qint64 ms);
	/* a mouse holds the view or a handle, or the wheel turned a moment ago: playing doesn't move it */
	bool busy() const
	{
		return drag != Drag::None || held || (wheeled.isValid() && wheeled.elapsed() < kWheelRest);
	}
	void setHeld(bool on) { held = on; } /* the overview has the view in hand */
	static constexpr int kWheelRest = 600;
	/* shows [factor] times as much, keeping [anchor] where it is on the screen */
	void zoomAbout(double factor, qint64 anchor);
	void setView(qint64 a, qint64 b);
	/* moves the view so [ms] can be seen; [ahead]: a little before it would go off (playing) */
	void follow(qint64 ms, bool ahead = false);
	qint64 viewStart() const { return viewA; }
	qint64 viewEnd() const { return viewB; }
	qint64 limitStart() const { return limitA; }
	qint64 limitEnd() const { return limitB; }
	const ClipEdit &shown() const { return edit; }
	/* where a time is drawn, in this widget's pixels (the tests drag from there) */
	double xOf(qint64 ms) const;
	qint64 msAt(double x) const;
	QRectF waveRect() const;
	static constexpr int kRuler = 22;
	QSize sizeHint() const override { return {960, 132}; }
	QSize minimumSizeHint() const override { return {320, 84}; }

signals:
	void seek(qint64 ms);
	/* a handle moved; [done] when it was let go */
	void edgesMoved(qint64 from, qint64 to, bool done);
	/* a cut-out was clicked (-1: somewhere else) */
	void cutChosen(int index);
	/* a side of the chosen cut-out is dragged; [done] when it was let go */
	void cutDragged(bool start, qint64 ms, bool done);
	void viewChanged();

protected:
	void paintEvent(QPaintEvent *) override;
	void mousePressEvent(QMouseEvent *e) override;
	void mouseMoveEvent(QMouseEvent *e) override;
	void mouseReleaseEvent(QMouseEvent *e) override;
	void wheelEvent(QWheelEvent *e) override;
	void resizeEvent(QResizeEvent *) override { update(); }
	/* the ring shows when the keyboard brought the focus, not after a click */
	void focusInEvent(QFocusEvent *e) override
	{
		keyFocus = e->reason() == Qt::TabFocusReason || e->reason() == Qt::BacktabFocusReason;
		update();
	}
	void focusOutEvent(QFocusEvent *) override { update(); }

private:
	const Outline *outline = nullptr;
	bool keyFocus = false;
	ClipEdit edit;
	QString soundNote;
	qint64 playhead = 0;
	int chosen = -1;
	qint64 limitA = 0, limitB = 1000, viewA = 0, viewB = 1000;
	QPair<qint64, qint64> clipView() const;
	/* [past]: a view already beyond an end of the limits may stay that far, and no further */
	void place(qint64 a, qint64 b, bool past);
	bool held = false;
	QElapsedTimer wheeled;
	enum class Drag { None, Start, End, CutFrom, CutTo, Playhead, Maybe, Pan } drag = Drag::None;
	double pressX = 0;
	qint64 pressViewA = 0;
};

/* the whole read sound as a thin strip, with the timeline's window on it to drag */
class OverviewView : public QWidget {
	Q_OBJECT
public:
	OverviewView(TimelineView *timeline, QWidget *parent = nullptr);
	void setOutline(const Outline *o)
	{
		outline = o;
		update();
	}
	double xOf(qint64 ms) const;
	QSize sizeHint() const override { return {960, 30}; }

protected:
	void paintEvent(QPaintEvent *) override;
	void mousePressEvent(QMouseEvent *e) override;
	void mouseMoveEvent(QMouseEvent *e) override;
	void mouseReleaseEvent(QMouseEvent *) override
	{
		grab = -1;
		timeline->setHeld(false);
	}
	/* the ring shows when the keyboard brought the focus, not after a click */
	void focusInEvent(QFocusEvent *e) override
	{
		keyFocus = e->reason() == Qt::TabFocusReason || e->reason() == Qt::BacktabFocusReason;
		update();
	}
	void focusOutEvent(QFocusEvent *) override { update(); }

private:
	qint64 msAt(double x) const;
	TimelineView *timeline;
	const Outline *outline = nullptr;
	bool keyFocus = false;
	double grab = -1; /* where in the window it was taken hold of, ms */
};

class ClipEditor : public QDialog {
	Q_OBJECT
public:
	/* [file] is the recording's name in the booth list, [path] where OBS saved it (the list's
	 * "path"), [clip] the clip as the list has it */
	ClipEditor(CutterEngine *engine, const QString &file, const QString &path, const QJsonObject &clip,
		   QWidget *parent = nullptr);
	~ClipEditor() override;
	/* the way back along the top: "Services › Sunday 20 December" */
	void setCrumbs(const QString &page, const QString &service);
	/* leaves (asking first if there are changes) */
	void reject() override;
	void done(int r) override;

	QString fileName() const { return file; }
	QString clipId() const { return clip.value("id").toString(); }
	/* the clip shown now, with the changes not saved yet */
	const ClipEdit &current() const { return history.current(); }
	bool changed() const { return current() != original; }
	/* this clip's place among the service's clips, and how many there are */
	int place() const { return index; }
	int count() const { return int(siblings.size()); }
	qint64 playheadMs() const { return playhead; }
	bool isPlaying() const { return playing(); }
	/* the sound read so far (what the timeline and overview draw) */
	const Outline &soundRead() const { return outline; }
	/* the last way out was Save and extract video */
	bool extracting() const { return madeVideo; }

signals:
	/* the clip was written to the booth list ([video]: and its video asked for) */
	void saved(const QString &clipId, bool video);
	/* another clip of the service is shown now */
	void moved(const QString &clipId);
	/* about to close, showing [clipId] */
	void closing(const QString &clipId, bool video);

protected:
	void keyPressEvent(QKeyEvent *e) override;
	void resizeEvent(QResizeEvent *e) override;
	bool event(QEvent *e) override;
	bool eventFilter(QObject *o, QEvent *e) override;

private:
	void buildTop(QVBoxLayout *outer);
	QWidget *buildPanel();
	void readSiblings();
	void load(const QJsonObject &clip);
	void locateRecording();
	void probe();
	void checkGrowing();
	void loadOutline(qint64 a, qint64 b);
	/* widens what is read to [a, b], reading only the parts missing */
	void readMore(qint64 a, qint64 b);
	void nextPiece();
	void addPiece(qint64 from, qint64 to, QVector<float> peaks);
	/* the first read is in (or was kept from before) */
	void soundDone();
	void keepSound();
	void showFrame(qint64 ms);
	void grabNext();
	/* [show]: the view is moved to the playhead if it can't be seen */
	void seek(qint64 ms, bool picture = true, bool show = true);
	void step(int frames);
	void nudge(bool start, int frames);
	void apply(const ClipEdit &e, bool record = true);
	void refresh();
	void rebuildLists();
	void say(const QString &message);
	void startHere();
	void endHere();
	void cutKey();
	void dragCut(bool start, qint64 ms, bool done);
	void nudgeCut(bool start, int frames);
	void stepHistory(bool on);
	void bringBack();
	void tighten();
	void zoomBy(double factor);
	void sayView();
	void toggleWhole();
	void centrePlayhead();
	void sayKeys();
	void typed(QLineEdit *which);
	/* Save, Discard or Cancel (stay) when there are changes; Discard when there are none */
	int askToSave(const QString &question);
	bool save(bool makeVideo);
	/* Keep mine (Save), Use theirs (Discard) or Stay (Cancel) */
	int askWhichToKeep(const ClipEdit &theirs);
	void saveOnly();
	void saveAndNext();
	void saveAndExtract();
	void goTo(int place);
	bool typing() const;
	void regainKeys();
	void openMenu();
	qint64 frameMs(qint64 frame) const;
	qint64 frameOf(qint64 ms) const;

	void play();
	void stopPlaying();
	void playFrom(qint64 ms);
	void onVideo();
	void onAudio();
	void tickPlay();
	bool playing() const { return playTimer.isActive(); }

	CutterEngine *engine;
	QString file, path, recording; /* recording: where it is now; empty when it isn't on this PC */
	QJsonObject clip;
	QList<QJsonObject> siblings;
	int index = 0;
	ClipEdit original;
	EditHistory history;
	Outline outline;
	QString soundKey;         /* the recording as it was read, for keeping its outline (peaks.hpp) */
	bool soundBroken = false; /* a read failed or came up short: nothing is kept */
	qint64 duration = 0;      /* the recording's length, ms; 0 when not known */
	double fps = 30;
	int srcW = 1920, srcH = 1080;
	bool hasSound = true, hasPicture = true, growing = false;
	qint64 playhead = 0;
	qint64 loadA = 0, loadB = 0;                   /* the part of the recording whose sound is read */
	std::unique_ptr<QPair<ClipEdit, int>> dragged; /* a cut-out's side in the hand */
	int chosenCut = -1;
	QList<QPair<qint64, qint64>> silenceList;
	QString listsSignature;
	int quietShown = 50;
	bool madeVideo = false;
	QString crumbPage, crumbService;
	QElapsedTimer nudgeClock;
	int nudgeEdge = -1;
	QTimer growTimer, paintSoon;

	/* pictures */
	QPointer<QProcess> grabber;
	qint64 grabbing = -1, wanted = -1;
	QHash<qint64, QImage> frames;
	QList<qint64> frameOrder;
	qint64 frameBytes = 0;
	static constexpr qint64 kFrameBytes = 150LL * 1024 * 1024;

	/* the outline */
	QPointer<QProcess> wave, more; /* more: a piece added before or after what was read */
	int carry = 0, pieceCarry = 0;
	float carryPeak = 0, pieceCarryPeak = 0;
	Outline piece;
	QList<QPair<qint64, qint64>> pieces; /* waiting to be read */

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
	OverviewView *overview = nullptr;
	QScrollArea *panelScroll = nullptr;
	QBoxLayout *quietHead = nullptr;
	QVBoxLayout *cutList = nullptr, *quietList = nullptr;
	QLineEdit *titleEdit = nullptr, *startEdit = nullptr, *lengthEdit = nullptr, *endEdit = nullptr;
	QPushButton *wholeButton = nullptr;
	QLabel *keptLabel = nullptr, *wasLabel = nullptr;
	QLabel *numberLabel = nullptr, *placeLabel = nullptr, *timeLabel = nullptr, *whereLabel = nullptr,
	       *status = nullptr, *cutCount = nullptr;
	QPushButton *crumbButton = nullptr, *findButton = nullptr, *saveButton = nullptr, *moreButton = nullptr,
		    *resetButton = nullptr, *tightenLink = nullptr, *cutAllLink = nullptr;
	Kit::RoundKey *closeKey = nullptr, *prevKey = nullptr, *nextKey = nullptr, *playKey = nullptr,
		      *undoKey = nullptr, *redoKey = nullptr;
	Kit::ToolKey *startKey = nullptr, *endKey = nullptr, *cutKeyB = nullptr, *backKey = nullptr,
		     *tightenKey = nullptr;
};
