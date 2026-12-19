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
 * OBS Director on the PC (it was called Clip Cutter): a side bar with Services (every recording
 * that has a booth list, its clips folded under it), the Waiting list, Made videos, Users and
 * Settings, and a strip along the bottom with what OBS and this app use of the PC. Things the
 * booth must answer pop up in the corner of the screen (notify.hpp). Closing the window hides
 * it to the tray: the work carries on.
 */

#include "cutter-engine.hpp"

#include <QMainWindow>
#include <QSystemTrayIcon>

class QCheckBox;
class QComboBox;
class QDoubleSpinBox;
class QLabel;
class QLineEdit;
class QListWidget;
class QStackedWidget;
class QTableWidget;
class QTreeWidget;
class SysStats;
class UsersPage;

class MainWindow : public QMainWindow {
	Q_OBJECT

public:
	explicit MainWindow(CutterEngine *engine, QWidget *parent = nullptr);
	~MainWindow() override;
	void showFront();
	static QIcon appIcon();

protected:
	void closeEvent(QCloseEvent *e) override;
	void showEvent(QShowEvent *e) override;

private:
	QWidget *buildWaiting();
	QWidget *buildLibrary();
	QWidget *buildSettings();
	QWidget *buildMade();
	void refreshMade();
	void showPage(int page);
	void readInbox();
	void updateUse();
	void updateBadge();
	void usersChanged();
	void refreshWaiting();
	void refreshLibrary();
	void loadSettings();
	void saveSettings();
	QString selectedJob() const;
	QJsonObject jobById(const QString &id) const;
	void makeVideo(bool now);
	void editClip();
	void videoReady(const QJsonObject &job);

	CutterEngine *engine;
	QSystemTrayIcon tray;
	enum Page { Services, Waiting, Made, Users, Settings };
	QListWidget *side = nullptr;
	QStackedWidget *pages = nullptr;
	UsersPage *users = nullptr;
	QTreeWidget *made = nullptr;
	QLabel *obsUse = nullptr, *appUse = nullptr, *diskUse = nullptr;
	SysStats *stats = nullptr;
	int badge = -1;
	bool quitting = false;
	QLabel *line = nullptr;
	QTableWidget *waiting = nullptr;
	QTreeWidget *library = nullptr;
	QJsonArray shown;

	QComboBox *quality = nullptr;
	QDoubleSpinBox *margin = nullptr;
	QLineEdit *folder = nullptr;
	QCheckBox *pauseStreaming = nullptr, *gpu = nullptr, *awake = nullptr, *lowPriority = nullptr,
		  *withWindows = nullptr, *shutdown = nullptr;
	QAction *pauseAll = nullptr;
};
