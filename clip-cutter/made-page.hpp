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
 * Made videos (27-rest-pc-app, 25): the finished videos by the day they were made ("Today",
 * "Yesterday", then full dates) or by recording, as the switch says, newest first, as tiles 4
 * across (3, then 2 when narrow) with their picture, length, size and name. Videos no longer on the PC are
 * counted, their names shown when asked. A double click (or
 * Enter) opens one; ⋮ has Open, Show in folder and Edit clip…. Search finds by name and day. The
 * tiles are built again only when the set of videos changes; pictures load in the background.
 */

#include "page-parts.hpp"

class CutterEngine;
class QLabel;
class QPushButton;
namespace Kit {
class Segmented;
} // namespace Kit

class MadePage : public Pages::PageScroll {
	Q_OBJECT

public:
	explicit MadePage(CutterEngine *engine, QWidget *parent = nullptr);
	void refresh(const QJsonArray &jobs, bool force = false);
	void refreshNow() override;
	/* lights the tile of a job's video */
	void reveal(const QString &jobId);

signals:
	void editClip(const QString &file, const QString &path, const QString &clipId);
	void goToServices();

private:
	void filter();
	CutterEngine *engine;
	QString signature;
	QVBoxLayout *groups = nullptr;
	QFrame *nothing = nullptr, *noMatch = nullptr;
	Kit::Segmented *order = nullptr; /* "By date made | By recording", remembered */
	QWidget *goneBox = nullptr;
	QLabel *goneCount = nullptr, *goneNames = nullptr;
	QPushButton *goneShow = nullptr;
};
