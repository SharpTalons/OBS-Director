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
 * The Video queue (27-rest-pc-app, 24): the video being made now in a card with its picture,
 * progress and time left (only once it is known) and Pause; then Next (drag a row by its handle
 * to change the order, Make next, ⋮), Needs you (a moved
 * recording or a video that didn't work, with the fix on the row). Cancel always asks. The card
 * changes in place while the video is made; the rows are built again only when the list changes.
 */

#include "page-parts.hpp"

#include <memory>

class CutterEngine;
class QLabel;
namespace Kit {
class Progress;
}

class WaitingPage : public Pages::PageScroll {
	Q_OBJECT

public:
	WaitingPage(CutterEngine *engine, Pages::Clock *clock, QWidget *parent = nullptr);
	void refresh(const QJsonArray &jobs, bool force = false);
	void refreshNow() override;
	/* lights the row of a job */
	void reveal(const QString &jobId);
	/* the order of the rows under Next, by job id (for the tests and the drag) */
	QStringList nextIds() const { return nextOrder; }

signals:
	void goToServices();

private:
	void moveTo(const QString &id, int to);
	CutterEngine *engine;
	Pages::Clock *clock;
	QString signature;
	/* a row is held by its handle; shared with the handle, which may outlive the page's members */
	std::shared_ptr<bool> dragging = std::make_shared<bool>(false);
	QStringList order, nextOrder;
	QFrame *making = nullptr, *nothing = nullptr;
	QVBoxLayout *rowsBox = nullptr;
	QPointer<QLabel> nowOver, nowTitle, nowSub, nowLeft, nowWith;
	QPointer<Kit::Progress> nowBar;
	QPointer<Pages::Picture> nowPicture;
	QPushButton *pauseAllKey = nullptr, *nowPause = nullptr;
	QString nowId, nowPictureOf;
	QHash<QString, QPointer<QLabel>> etas; /* job id -> its "About 4 min" */
};
