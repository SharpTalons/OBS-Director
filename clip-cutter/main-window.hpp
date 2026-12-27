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
 * left (Sessions, Video queue, Videos, Users, Settings, with counts, and what is being made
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

#include <QDateTime>
#include <QHash>
#include <QJsonArray>
#include <QMainWindow>
#include <QPointer>
#include <QSet>
#include <QSystemTrayIcon>

#include <functional>

class QFrame;
class QLabel;
class QPushButton;
class QStackedWidget;
class PeakMaker;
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
	/* when a service began, from its recording's name ("2026-12-20 10-00-00.mkv", or with . or _
	 * between the parts), else the recording file's own start; no date when neither says. [rest]
	 * is what the name has besides */
	struct Start {
		QDate date;
		QTime time;
		QString rest;
	};
	/* from what was kept when the lists were read (else from the name alone) */
	static Start serviceStart(const QString &file);
	/* Services keeps each list as it reads it: its start, and whether it holds a service shown
	 * (two of those in one minute are told apart); true if that changed a name */
	static bool keepService(const QString &file, const QString &path, bool listed);
	static void dropService(const QString &file);
	/* writes a service's name on a label, and again when the day or the services change */
	static void sayService(QLabel *label, const QString &file, const QString &rest = {});
	/* a service named for a person: "Sunday 20 December, 10:00", "Today, 09:30", "Yesterday, 19:00";
	 * two services of one day are told apart. Never for a file or folder name */
	static QString serviceName(const QString &file);
	/* the same beside a date tile: "Today, 09:30", "Sunday, 10:00", "Sunday, 10:00 · 2025" */
	static QString serviceTitle(const QString &file);
	/* everything a search may type to find a service */
	static QString serviceSearch(const QString &file);
	/* the date and time the words follow (the tests move it past midnight) */
	static std::function<QDateTime()> now;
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
	/* the day words, date tiles and headings anew, in place: nothing is built again */
	void sayDaysAgain();
	void refreshTop();
	void refreshSide(const QJsonArray &jobs);
	void retheme();
	/* opens the editor over the whole window; [from] is the page it goes back to */
	void editClip(const QString &file, const QString &path, const QString &clipId, int from = Services);
	/* back from the editor: to the page it came from (Services after Save and extract video), at
	 * the same place, with the clip it showed last in view */
	void backFromEditor(const QString &file, const QString &clipId, bool extracting);
	void videoReady(const QJsonObject &job);
	/* "Video didn't work", once for each failure, learned from the job list */
	void checkFailures(const QJsonArray &jobs);
	void showFailureNotice(const QJsonArray &jobs);
	void usersChanged();
	void showConnectNotice();
	void showListNotice();
	/* the desk's unread messages from phones: the newest, and how many */
	void showMessageNotice();
	void sawMessages();
	void updateUse();
	void showStrip();
	void updateTray();
	void updateBadge();
	void foldRail(bool on);
	static int railNeeds();

	CutterEngine *engine;
	QSystemTrayIcon tray;
	SysStats *stats = nullptr;
	PeakMaker *peaks = nullptr;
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
	QList<QPushButton *> openKeys; /* "Open OBS" on those pages, while it is closed */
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
	QString editorFile;
	QDate shownDay; /* the day the words on the pages were made for */

	/* notices waiting for an answer, joined by kind */
	QStringList connectIds, readyJobs, failedJobs;
	QHash<QString, QString> connectNames;
	QList<QJsonObject> listNotes;
	QList<QJsonObject> messageNotes; /* unread, oldest first */

	QAction *pauseAll = nullptr;
	int badge = -1;
	bool quitting = false;
};
