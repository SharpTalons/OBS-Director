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
 * Services (27-rest-pc-app, 23): every OBS recording with its official booth list, newest first,
 * under one heading per date (the phone's). Each recording is its own card with its own ring, holding
 * its head and all its clips. A service folds open and shut; its clips are rows with their picture, name, time and who,
 * ONE state in words under the name and ONE matching key, the rest in ⋮; a double click opens
 * the editor. Rows change in place as videos move on: a day is built again only when its list
 * changed, so the place, the open days and the keyboard's place stay while videos are made.
 */

#include "page-parts.hpp"

#include <QDate>
#include <QElapsedTimer>
#include <QHash>
#include <QJsonArray>
#include <QPair>

class CutterEngine;
class ClipRow;
class DayHead;

class ServicesPage : public Pages::PageScroll {
	Q_OBJECT

public:
	explicit ServicesPage(CutterEngine *engine, QWidget *parent = nullptr);
	~ServicesPage() override;
	/* reads the lists that changed and puts every video's state on its row */
	void refresh(const QJsonArray &jobs);
	/* unfolds the clip's day, chooses its row and brings it into view; [light] lights it 2 s */
	void reveal(const QString &file, const QString &clipId, bool light);
	/* unfolds a day (by its recording's name) and lights its head */
	void revealDay(const QString &file);
	void choose(const QString &key);
	QString chosen() const { return selected; }
	void refreshNow() override;
	/* the folded state of each day, by its list's file name */
	bool isOpen(const QString &listName) const { return open.value(listName); }

	/* a recording that starts this soon after the one before it ends (or before that) is the same
	 * session, past midnight too */
	static constexpr qint64 kSessionJoinMs = 10 * 60 * 1000;
	struct RecTimes {
		QString base;              /* the recording's name without its ending */
		qint64 startedAt, endedAt; /* ms; endedAt -1: not known */
	};
	/* for each recording, by name: the date it stands under, the day of the recording its session began with */
	static QHash<QString, QDate> sessionDays(QList<RecTimes> all);

signals:
	void editClip(const QString &file, const QString &path, const QString &clipId);
	void goToUsers();
	/* a queued video's key: to the Video queue */
	void goToWaiting(const QString &jobId);
	/* a list came, went or changed in a way that changes a service's name */
	void namesChanged();

private:
	friend class ClipRow;
	friend class DayHead;
	struct Day;
	struct DateBox;
	void regroup();
	void sayBox(DateBox *b);
	QList<QPair<QString, QString>> listFiles(const Day *d) const;
	QString listWords(Day *d);
	qint64 folderStamp(const QString &folder);
	QHash<QString, qint64> folders; /* each folder's stamp, for this refresh */
	/* when every recording the app can see began and stopped: the listed ones and the others
	 * beside them */
	QList<RecTimes> recordingTimes() const;
	/* what sessionDays last said, for which lists, and when */
	QHash<QString, QDate> carried;
	QString carriedFor;
	QElapsedTimer carriedAt;
	void readLists();
	void build(Day *d);
	void setOpen(Day *d, bool on);
	void updateDay(Day *d, bool recording);
	void showUnfolded(Day *d, bool on);
	void filter();
	void stepFrom(ClipRow *row, int by);
	Day *dayOf(const QString &file) const;

	CutterEngine *engine;
	QList<Day *> days;
	QHash<QString, DateBox *> boxes;
	QJsonArray jobs;
	QHash<QString, bool> open; /* list file -> unfolded */
	QHash<QString, QJsonObject> latest;
	QString selected; /* "file|clipId" */
	bool live = false;
	QFrame *nothing = nullptr, *noMatch = nullptr;
	QLabel *noMatchLine = nullptr;
};
