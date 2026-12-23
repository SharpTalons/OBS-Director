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
 * OBS Director on the PC (it was called Clip Cutter), laid out as the approved mock-ups: a side
 * bar (Services, Waiting list, Made videos, Users, Settings), a status line across the top, the
 * page, and a strip along the bottom with what OBS and this app use of the PC. Services lists
 * each recording as a card whose arrow folds its clips; each clip has one button for its next
 * step and the rest in its ⋮. The clip editor opens in the window itself. Things the booth must
 * answer pop up in the corner of the screen (notify.hpp). Closing the window hides it to the
 * tray: the work carries on.
 */

#include "cutter-engine.hpp"

#include <QHash>
#include <QJsonArray>
#include <QMainWindow>
#include <QPointer>
#include <QSet>
#include <QSystemTrayIcon>

class QFrame;
class QLabel;
class QPushButton;
class QStackedWidget;
class QVBoxLayout;
class SysStats;
class PcUpdate;
class BoothLink;
class UsersPage;
class ClipEditor;
namespace Kit {
class NavItem;
class Toggle;
class Progress;
} // namespace Kit

class MainWindow : public QMainWindow {
	Q_OBJECT

public:
	explicit MainWindow(CutterEngine *engine, QWidget *parent = nullptr);
	~MainWindow() override;
	void showFront();
	static QIcon appIcon();
	/* "Sunday 20 December" from a recording's name ("2026-12-20 10-00-00.mkv") */
	static QString serviceName(const QString &file);

protected:
	void closeEvent(QCloseEvent *e) override;
	void showEvent(QShowEvent *e) override;
	bool eventFilter(QObject *o, QEvent *e) override;

private:
	enum Page { Services, Waiting, Made, Users, Settings, Editor };

	QWidget *scrollPage(QVBoxLayout *&body, const QString &title, QWidget *action = nullptr);
	QWidget *buildServices();
	QWidget *buildWaiting();
	QWidget *buildMade();
	QWidget *buildSettings();
	void showPage(int page);
	void refreshServices();
	void refreshWaiting(bool force = false);
	void refreshMade();
	void refreshTop();
	void refreshSide();
	void loadSettings();
	/* asks, puts a backup back and restarts the app */
	void restoreBackup(const QString &file);
	void saveSettings();
	void retheme();

	QJsonObject jobById(const QString &id) const;
	QHash<QString, QJsonObject> latestJobs() const;
	void makeVideo(const QString &file, const QString &path, const QString &clipId, bool now);
	/* opens the editor over the whole window; [from] is the page it goes back to */
	void editClip(const QString &file, const QString &path, const QString &clipId, int from = Services);
	/* back from the editor: to the page it came from (Services after Save and extract video), at
	 * the same place, with the clip it showed last in view */
	void backFromEditor(const QString &file, const QString &clipId, bool extracting);
	void findRecording(const QJsonObject &job);
	void openFile(const QString &path);
	void videoReady(const QJsonObject &job);
	void readInbox();
	void usersChanged();
	void updateUse();
	void updateBadge();

	CutterEngine *engine;
	QSystemTrayIcon tray;
	SysStats *stats = nullptr;

	Kit::NavItem *nav[5] = {};
	QStackedWidget *pages = nullptr;
	QFrame *strip = nullptr;
	QLabel *recPill = nullptr, *line = nullptr, *sideFoot = nullptr;
	QPushButton *openObs = nullptr;
	PcUpdate *pcUpdate = nullptr;
	BoothLink *link = nullptr; /* answers the phones while OBS is closed */
	QLabel *phonePill = nullptr;
	QLabel *obsSettingSub = nullptr;
	QLabel *obsName = nullptr, *obsUse = nullptr, *appName = nullptr, *appUse = nullptr, *diskUse = nullptr;
	QLabel *obsDot = nullptr;

	/* services */
	QVBoxLayout *servicesBox = nullptr;
	QHash<QString, bool> open;                    /* recording -> unfolded */
	QString selectedClip;                         /* "file|clipId" */
	QString servicesSignature;                    /* rebuilt only when a job's state changes */
	QHash<QString, QPointer<QLabel>> makingPills; /* job id -> its "Making 64%" pill */

	/* waiting list */
	QVBoxLayout *waitingBox = nullptr;
	QString waitingSignature;
	QJsonArray shown;
	QPointer<QLabel> nowSub, nowTitle;
	QPointer<Kit::Progress> nowBar;
	QHash<QString, QPair<qint64, double>> progressSeen; /* job id -> (first seen at, progress then) */

	/* made videos */
	QVBoxLayout *madeBox = nullptr;

	UsersPage *users = nullptr;

	/* editor */
	QWidget *editorPage = nullptr;
	QPointer<ClipEditor> editor;
	QWidget *sideBar = nullptr, *sysBar = nullptr; /* put away while the editor shows */
	int editorFrom = Services, editorScroll = 0;

	/* settings */
	Kit::Toggle *gpu = nullptr, *pauseStreaming = nullptr, *lowPriority = nullptr, *awake = nullptr,
		    *shutdown = nullptr;
	QLabel *gpuSub = nullptr, *qualitySub = nullptr, *marginSub = nullptr, *folderSub = nullptr,
	       *startSub = nullptr, *backupSub = nullptr;
	QAction *pauseAll = nullptr;

	int badge = -1;
	bool quitting = false;
};
