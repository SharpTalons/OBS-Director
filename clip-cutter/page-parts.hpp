/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#pragma once

/*
 * What the PC app's pages share (27-rest-pc-app): the page itself, whose head (title, search,
 * actions) stays put while the rest scrolls under it; the slim banner about OBS; the small
 * picture of a clip, read from a video by ffmpeg and loaded off the UI thread; the guess of the
 * time left; and the booth's actions every page offers (make a video, find a moved recording).
 */

#include "ui-kit.hpp"

#include <QCache>
#include <QFrame>
#include <QHash>
#include <QImage>
#include <QJsonArray>
#include <QJsonObject>
#include <QLabel>
#include <QLayout>
#include <QPointer>
#include <QScrollArea>
#include <QSet>

#include <functional>

class CutterEngine;
class QHBoxLayout;
class QLabel;
class QLineEdit;
class QMenu;
class QPushButton;
class QVBoxLayout;

namespace Pages {
/* a clip's kept length: to − from − its cut-outs */
qint64 lengthOf(const QJsonObject &clip);
/* "37:40", "1:10:10" */
QString shortLen(qint64 ms);
qint64 jobLength(const QJsonObject &job);
/* "Clip 2 · Sermon", "Phone copy (720p) · Clip 2" */
QString clipName(const QJsonObject &job);
/* the clip's own name: its title, else "Clip 2" */
QString clipTitle(const QJsonObject &job);
QString bytes(qint64 b);
/* asked for and still to come: waiting, paused or being made */
bool queued(const QJsonObject &job);
/* a video's state in the phone's words while it is on the list (core/VideoQueue.kt): "Extracting
 * 45%", "In the queue · next", "In the queue · 3rd", "Waiting · OBS is streaming", … [stream]: the
 * list waits because OBS streams (CutterEngine::heldByStream); [held]: Pause all */
QString queueWords(const QJsonObject &job, const QJsonArray &jobs, bool stream, bool held);
/* nothing of the clip was recorded, and its start and end are as they were asked for: asking
 * again gives the same, so no key offers it. [clip] as the booth list has it, empty when not on it */
bool hopeless(const QJsonObject &job, const QJsonObject &clip);
/* one plain sentence for a video that didn't work (the phone's, ui/PageLogic.kt failure) */
QString failureWords(const QJsonObject &job);
/* a finished video that lacks part of its clip ("missing": [{from, to}] and "warning" on the job):
 * "0:45 missing" for lists and the PC's whole sentence; both empty when nothing is missing */
QString missingWords(const QJsonObject &job);
QString warningWords(const QJsonObject &job);
/* the newest video of each clip, by "file|clipId" (not the phone copies and missing parts) */
QHash<QString, QJsonObject> latestJobs(const QJsonArray &jobs);

/* false when the file isn't there */
bool openFile(const QString &path);
void showInFolder(const QString &path);
void openVideosFolder(CutterEngine *engine);
/* asks for the clip's video as the booth would; says why it can't */
bool makeVideo(CutterEngine *engine, QWidget *parent, const QString &file, const QString &path, const QString &clipId);
/* asks where a moved recording is now and tries its video again */
void findRecording(CutterEngine *engine, QWidget *parent, const QJsonObject &job);
/* what went wrong, with ffmpeg's own words behind "Show Details…" */
void showDetails(QWidget *parent, const QJsonObject &job);

/* a page's key: a Kit button a click doesn't take the keyboard with (Tab still reaches it) */
QPushButton *key(const QString &text, const char *kind, QWidget *parent, const QString &glyph = {});
/* a ⋮ whose menu is filled when it is pressed; [name] is what it says to a screen reader */
QPushButton *more(QWidget *parent, const QString &name, std::function<void(QMenu &)> fill);
/* what an empty page says: a title, a line and the key that does something about it */
QFrame *empty(const QString &title, const QString &line, QWidget *parent, QPushButton **keyOut = nullptr,
	      const QString &keyText = {});
/* one fixed-width column of a row, so the rows line up */
QWidget *column(int width, QWidget *parent, QHBoxLayout **inner, Qt::Alignment align = Qt::AlignLeft);

/* the time left of the video being made, from how fast it went over the last half minute. A new
 * measurement starts when another video is made, when its progress goes back (Try again, a
 * restart) and after it stopped (paused, Pause all, waiting while OBS streams). */
class Clock {
public:
	/* "about 2 min left", empty while it isn't known */
	QString left(const QJsonObject &job);
	/* nothing is being made now */
	void stopped();
	/* milliseconds of video made per millisecond, 0 while it isn't known */
	double speed() const { return made; }

private:
	QString id;
	QList<QPair<qint64, double>> samples; /* (when, progress), the oldest first */
	double made = 0;
};

/* small pictures of videos: one frame read by ffmpeg (one at a time, in the background), kept on
 * disk 320 px wide, and loaded on a worker thread; a few dozen stay in memory */
class Thumbs : public QObject {
	Q_OBJECT

public:
	static Thumbs &get();
	void setFfmpeg(const QString &path) { ffmpeg = path; }
	/* calls [got] with the frame of [video] at [atMs] when it is ready, if [who] is still there */
	void ask(const QString &video, qint64 atMs, QObject *who, std::function<void(const QImage &)> got);

private:
	struct Wait {
		QPointer<QObject> who;
		std::function<void(const QImage &)> got;
	};
	struct Job {
		QString key, video, file;
		qint64 at;
	};
	Thumbs() = default;
	void pump();
	void load(const QString &key, const QString &file);
	void deliver(const QString &key, const QImage &img);
	QString ffmpeg = QStringLiteral("ffmpeg");
	QHash<QString, QList<Wait>> waiting;
	QList<Job> queue;
	QCache<QString, QImage> memory{24 * 1024 * 1024};
	QSet<QString> failed;
	bool running = false;
};

/* a clip's small picture: a frame when there is one, else a plain tile; its number on the top left
 * and its length on the bottom right, as 27-rest-pc-app */
class Picture : public QWidget {
	Q_OBJECT

public:
	Picture(int number, const QString &length, QWidget *parent = nullptr);
	void setImage(const QImage &img);
	bool hasImage() const { return !image.isNull(); }
	void setRadius(int r) { radius = r; }
	/* a service's clip: its number takes its date box's bright tone */
	void setTone(const Kit::DayTone &t)
	{
		tone = t;
		update();
	}
	/* tiles: as wide as they are given, 16:9 */
	bool hasHeightForWidth() const override { return fluid; }
	int heightForWidth(int w) const override { return w * 9 / 16; }
	void setFluid(bool on);

protected:
	void paintEvent(QPaintEvent *) override;

private:
	QImage image;
	int number;
	QString length;
	int radius = 8;
	Kit::DayTone tone;
	bool fluid = false;
};

/* gives the keyboard to a key just built */
void focusBuilt(QWidget *to);

/* which key of which row had the keyboard, to give it back after the rows are built again */
class KeyFocus {
public:
	explicit KeyFocus(const QWidget *rows);
	void restore(QWidget *rows) const;

private:
	QString row, kind;
};

/* keeps a page's place while some of its rows are built again: the row at the top stays at the top.
 * Made just before the rows are cleared; puts the place back when it goes. */
class PlaceKeeper {
public:
	explicit PlaceKeeper(QLayout *list);
	~PlaceKeeper();
	PlaceKeeper(const PlaceKeeper &) = delete;
	PlaceKeeper &operator=(const PlaceKeeper &) = delete;

private:
	static QString keyOf(const QWidget *w);
	static void showAll(QLayout *l);
	QLayout *box;
	QPointer<QScrollArea> scroll;
	QString anchor;
	int top = 0, offset = 0, lowest = 0;
};

/* tiles in rows of 4 (3, then 2 when narrow), all as wide, for Made videos */
class TileFlow : public QLayout {
public:
	explicit TileFlow(QWidget *parent = nullptr) : QLayout(parent) {}
	~TileFlow() override;
	void addItem(QLayoutItem *item) override { items << item; }
	int count() const override { return int(items.size()); }
	QLayoutItem *itemAt(int i) const override { return items.value(i); }
	QLayoutItem *takeAt(int i) override { return i >= 0 && i < items.size() ? items.takeAt(i) : nullptr; }
	QSize sizeHint() const override { return {600, heightForWidth(600)}; }
	QSize minimumSize() const override { return {200, 0}; }
	bool hasHeightForWidth() const override { return true; }
	int heightForWidth(int w) const override;
	void setGeometry(const QRect &r) override;
	static int columns(int width) { return width >= Kit::px(760) ? 4 : width >= Kit::px(540) ? 3 : 2; }

private:
	QList<QLayoutItem *> items;
};

/* one line of text that ends in "…" when there is no room, with the whole of it as its tip */
class ElideLabel : public QLabel {
	Q_OBJECT

public:
	ElideLabel(const QString &text, const char *role, QWidget *parent = nullptr);
	void setFullText(const QString &text);
	QSize minimumSizeHint() const override;
	QSize sizeHint() const override;

protected:
	void paintEvent(QPaintEvent *) override;
};

/* where a file is, in the quiet colour: "Video · 380 MB" and under it its whole path, or the path
 * alone. It wraps (inside a word too) and is never cut. The size is the file's own, read on a worker
 * thread, its place kept from the start; one that isn't known is left out */
class FileFacts : public QLabel {
	Q_OBJECT

public:
	explicit FileFacts(QWidget *parent = nullptr);
	/* [kind] "Video" reads the size of [path]; empty shows [path] as it is (a folder). [version]
	 * changes when the file may have */
	void set(const QString &kind, const QString &path, const QString &version = {});
	bool hasHeightForWidth() const override { return true; }
	int heightForWidth(int w) const override;
	QSize sizeHint() const override;
	QSize minimumSizeHint() const override;
	std::function<void()> arrived; /* the words changed with the size */

protected:
	void paintEvent(QPaintEvent *) override;

private:
	void say(const QString &kind, const QString &path, qint64 size);
	QString asked;
};

/* the slim line over a page while OBS records or streams (closed, the status line says it) */
class Banner : public QFrame {
	Q_OBJECT

public:
	explicit Banner(QWidget *parent = nullptr);
	void set(bool live, bool streaming, const QString &line);

private:
	QLabel *pill = nullptr, *words = nullptr;
};

/* a page: a head with its title, a search where there is one and its actions, then the rest, which
 * scrolls under the head */
class PageScroll : public QScrollArea {
	Q_OBJECT

public:
	explicit PageScroll(const QString &title, QWidget *parent = nullptr);
	QLineEdit *addSearch(const QString &placeholder);
	void addAction(QWidget *w);
	/* the line under the title (the Video queue's state) */
	void setSub(const QString &text);
	void setBanner(Banner *b);
	QVBoxLayout *body() const { return bodyLayout; }
	QWidget *head() const { return headBox; }
	QLineEdit *searchField() const { return search; }
	/* Ctrl+F: to the search, everything in it chosen */
	virtual void focusSearch();
	/* F5 */
	virtual void refreshNow() {}

protected:
	void resizeEvent(QResizeEvent *e) override;
	bool eventFilter(QObject *o, QEvent *e) override;
	void placeHead();
	QHBoxLayout *headRow = nullptr;
	QLineEdit *search = nullptr;

private:
	QWidget *headBox = nullptr;
	QVBoxLayout *headLayout = nullptr;
	QLabel *sub = nullptr;
	QVBoxLayout *bodyLayout = nullptr;
};
} // namespace Pages
