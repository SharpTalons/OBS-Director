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
 * OBS Director on the PC (it was called Clip Cutter), laid out as 27-rest-pc-app: a rail on the
 * left (Services, Waiting list, Made videos, Users, Settings, with counts, and what is being made
 * now at its foot; below 1000 px it folds to icons), the page (each in its own file: services-page,
 * waiting-page, made-page, users-page, settings-page), and a strip along the bottom with what OBS
 * and this app use of the PC. The clip editor opens in the window itself. Things the booth must
 * answer pop up in the corner of the screen (notify.hpp), several of one kind joined, and lead to
 * the exact row or person, lit for two seconds. Closing the window hides it to the tray: the work
 * carries on. F5 reads everything again; Ctrl+F goes to the page's search.
 */

#include "cutter-engine.hpp"
#include "page-parts.hpp"
#include "sys-stats.hpp"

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
class SysStats;
class BoothLink;
class UsersPage;
class ClipEditor;
class ServicesPage;
class WaitingPage;
class MadePage;
class SettingsPage;
namespace Kit {
class NavItem;
class Progress;
} // namespace Kit

class MainWindow : public QMainWindow {
	Q_OBJECT

public:
	enum Page { Services, Waiting, Made, Users, Settings, Editor };

	explicit MainWindow(CutterEngine *engine, QWidget *parent = nullptr);
	~MainWindow() override;
	void showFront();
	static QIcon appIcon();
	/* "Sunday 20 December" from a recording's name ("2026-12-20 10-00-00.mkv") */
	static QString serviceName(const QString &file);
	void showPage(int page);
	int page() const;
	ServicesPage *servicesPage() const { return services; }
	WaitingPage *waitingPage() const { return waiting; }
	MadePage *madePage() const { return made; }
	UsersPage *usersPage() const { return users; }
	SettingsPage *settingsPage() const { return settings; }
	/* the rail shows icons only (a narrow window) */
	bool railFolded() const { return folded; }
	/* what the tray icon's tip says now */
	QString trayTip() const { return tray.toolTip(); }
	/* one truth for OBS, used by the strip, the banners and the pills: open (its booth file is
	 * fresh, or its process runs), recording or streaming */
	struct ObsNow {
		bool open = false, live = false, streaming = false;
	};
	ObsNow obsNow() const;
	/* reads the booth's inbox now (it is read every 2 s) */
	void readInbox();

protected:
	void closeEvent(QCloseEvent *e) override;
	void showEvent(QShowEvent *e) override;
	void resizeEvent(QResizeEvent *e) override;
	bool eventFilter(QObject *o, QEvent *e) override;

private:
	void refreshAll();
	void refreshTop();
	void refreshSide(const QJsonArray &jobs);
	void retheme();
	/* opens the editor over the whole window; [from] is the page it goes back to */
	void editClip(const QString &file, const QString &path, const QString &clipId, int from = Services);
	/* back from the editor: to the page it came from (Services after Save and extract video), at
	 * the same place, with the clip it showed last in view */
	void backFromEditor(const QString &file, const QString &clipId, bool extracting);
	void videoReady(const QJsonObject &job);
	void usersChanged();
	void showConnectNotice();
	void showListNotice();
	void updateUse();
	void showStrip();
	void updateTray();
	void updateBadge();
	void foldRail(bool on);

	CutterEngine *engine;
	QSystemTrayIcon tray;
	SysStats *stats = nullptr;
	Pages::Clock clock;

	Kit::NavItem *nav[5] = {};
	QStackedWidget *pages = nullptr;
	QWidget *sideBar = nullptr, *sysBar = nullptr; /* put away while the editor shows */
	QLabel *appTitle = nullptr, *footLine = nullptr, *footOver = nullptr;
	Pages::ElideLabel *footTitle = nullptr;
	QFrame *foot = nullptr;
	Kit::Progress *footBar = nullptr;
	bool folded = false, making = false;
	PcUse use;
	BoothLink *link = nullptr; /* answers the phones while OBS is closed */
	QList<Pages::Banner *> banners;
	QLabel *obsName = nullptr, *obsUse = nullptr, *appName = nullptr, *appUse = nullptr, *diskUse = nullptr,
	       *devicesUse = nullptr;
	QLabel *obsDot = nullptr, *devicesDot = nullptr;

	ServicesPage *services = nullptr;
	WaitingPage *waiting = nullptr;
	MadePage *made = nullptr;
	UsersPage *users = nullptr;
	SettingsPage *settings = nullptr;

	/* editor */
	QWidget *editorPage = nullptr;
	QPointer<ClipEditor> editor;
	int editorFrom = Services, editorScroll = 0;

	/* notices waiting for an answer, joined by kind */
	QStringList connectIds, readyJobs;
	QHash<QString, QString> connectNames;
	QList<QJsonObject> listNotes;

	QAction *pauseAll = nullptr;
	int badge = -1;
	bool quitting = false;
};
