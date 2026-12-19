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
 * Clip Cutter's window: the waiting list, the library of services (every recording that has a
 * booth list, with its clips and their videos) and the settings. Closing it hides it to the
 * tray: the cutting carries on.
 */

#include "cutter-engine.hpp"

#include <QMainWindow>
#include <QSystemTrayIcon>

class QCheckBox;
class QComboBox;
class QDoubleSpinBox;
class QLabel;
class QLineEdit;
class QTabWidget;
class QTableWidget;
class QTreeWidget;

class MainWindow : public QMainWindow {
	Q_OBJECT

public:
	explicit MainWindow(CutterEngine *engine, QWidget *parent = nullptr);
	void showFront();
	static QIcon appIcon();

protected:
	void closeEvent(QCloseEvent *e) override;

private:
	QWidget *buildWaiting();
	QWidget *buildLibrary();
	QWidget *buildSettings();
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
	QTabWidget *tabs = nullptr;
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
