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
 * Settings (27-rest-pc-app, 28): the categories on the left, the chosen one's rows on the right,
 * and a search across all of them that lists the matching rows under their category's name with
 * the words found lit. The categories stand under small headings, as on the phone. Choices of 2 to
 * 3 are button groups; amounts (text size, extra time) are sliders.
 * Every setting keeps its stored key and default (CutterSettings, and "appearance").
 */

#include "page-parts.hpp"

class CutterEngine;
class PcUpdate;
namespace Kit {
class Toggle;
class Segmented;
class AmountSlider;
} // namespace Kit

class SettingsPage : public Pages::PageScroll {
	Q_OBJECT

public:
	/* the pages, in the order the left list shows them */
	enum Page { Extracting, Files, Finished, Obs, Look, Starting, Backups, Updates };
	explicit SettingsPage(CutterEngine *engine, QWidget *parent = nullptr);
	void loadSettings();
	void saveSettings();
	/* OBS open or closed, for the OBS Studio row */
	void setObsState(const QString &text, bool open);
	void showCategory(int i);
	int category() const { return current; }
	PcUpdate *updater() const { return pcUpdate; }

signals:
	void themeChanged();
	void textSizeChanged();
	void saved();
	/* a backup was put back: the app starts again */
	void restart();

private:
	struct Row {
		QFrame *frame;
		QLabel *title;
		QLabel *sub;
		QString text;
		int section;
		Kit::AmountSlider *amount;
	};
	QLabel *row(int section, const QString &title, QWidget *right, const QString &sub = {});
	void slider(int section, Kit::AmountSlider *s);
	void filter();
	void restoreBackup(const QString &file);
	/* while a video is being made, the same question as Quit; true to go on */
	bool okToQuit();

	CutterEngine *engine;
	PcUpdate *pcUpdate = nullptr;
	QList<Row> rows;
	QStringList sections;
	QList<QPushButton *> cats;
	QList<QLabel *> sectionTitles;
	QVBoxLayout *rowsBox = nullptr;
	int current = Extracting;
	Kit::Toggle *gpu = nullptr, *pauseStreaming = nullptr, *lowPriority = nullptr, *awake = nullptr,
		    *shutdown = nullptr, *messages = nullptr;
	Kit::AmountSlider *textSize = nullptr, *margin = nullptr;
	Kit::Segmented *look = nullptr, *quality = nullptr, *start = nullptr;
	QLabel *gpuSub = nullptr, *qualitySub = nullptr, *folderSub = nullptr, *startSub = nullptr,
	       *backupSub = nullptr, *obsSub = nullptr, *lookSub = nullptr;
	QFrame *noMatch = nullptr;
	QPushButton *obsButton = nullptr;
};
