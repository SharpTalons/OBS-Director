/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "main-window.hpp"
#include "booth-link.hpp"
#include "editor.hpp"
#include "made-page.hpp"
#include "notify.hpp"
#include "peaks.hpp"
#include "pc-tools.hpp"
#include "services-page.hpp"
#include "settings-page.hpp"
#include "sys-stats.hpp"
#include "ui-kit.hpp"
#include "users-page.hpp"
#include "waiting-page.hpp"

#include "booth-lists.hpp"

#include <QApplication>
#include <QCloseEvent>
#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFileInfo>
#include <QHBoxLayout>
#include <QLabel>
#include <QLayout>
#include <QLocale>
#include <QMenu>
#include <QMessageBox>
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QProcess>
#include <QPushButton>
#include <QRegularExpression>
#include <QScrollArea>
#include <QSettings>
#include <QScrollBar>
#include <QShortcut>
#include <QStackedWidget>
#include <QStyle>
#include <QTimer>
#include <QUuid>
#include <QUrl>
#include <QVBoxLayout>

#include <algorithm>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <shobjidl.h>
#endif

QIcon MainWindow::appIcon()
{
	/* a play button on a blue tile with a red "recording" dot, as obs-director.ico (the .exe's) */
	QIcon icon;
	for (int size : {16, 20, 24, 32, 48, 64, 256}) {
		QPixmap pm(size, size);
		pm.fill(Qt::transparent);
		QPainter p(&pm);
		p.setRenderHint(QPainter::Antialiasing);
		const double k = size / 48.0;
		QLinearGradient g(0, 0, size, size);
		g.setColorAt(0, QColor(0xa6, 0xc8, 0xff));
		g.setColorAt(1, QColor(0x2f, 0x4f, 0x8f));
		QPainterPath tile;
		tile.addRoundedRect(QRectF(2 * k, 2 * k, 44 * k, 44 * k), 12 * k, 12 * k);
		p.fillPath(tile, g);
		QPainterPath screen;
		screen.addRoundedRect(QRectF(9 * k, 13 * k, 30 * k, 22 * k), 4 * k, 4 * k);
		p.fillPath(screen, QColor(0x0f, 0x1a, 0x2e));
		QPainterPath play;
		play.moveTo(20 * k, 19 * k);
		play.lineTo(20 * k, 29 * k);
		play.lineTo(28 * k, 24 * k);
		play.closeSubpath();
		p.fillPath(play, Qt::white);
		p.setPen(Qt::NoPen);
		p.setBrush(QColor(0xff, 0x54, 0x49));
		p.drawEllipse(QRectF(32 * k, 6 * k, 12 * k, 12 * k));
		icon.addPixmap(pm);
	}
	return icon;
}

std::function<QDateTime()> MainWindow::now = [] {
	return QDateTime::currentDateTime();
};

namespace {
struct Known {
	MainWindow::Start at;
	bool listed = false;
};
QHash<QString, Known> &known()
{
	static QHash<QString, Known> all;
	return all;
}

MainWindow::Start nameStart(const QString &file)
{
	static const QRegularExpression stamp(QStringLiteral(
		"^(\\d{4})[._-](\\d{2})[._-](\\d{2})(?:[ _T.-]+(\\d{2})[._-](\\d{2})(?:[._-](\\d{2}))?)?"));
	static const QRegularExpression lead(QStringLiteral("^[\\s_.·-]+"));
	const QString base = QFileInfo(file).completeBaseName();
	const auto m = stamp.match(base);
	if (!m.hasMatch())
		return {};
	const QDate d(m.captured(1).toInt(), m.captured(2).toInt(), m.captured(3).toInt());
	if (!d.isValid())
		return {};
	const QTime t = m.captured(4).isEmpty()
				? QTime()
				: QTime(m.captured(4).toInt(), m.captured(5).toInt(), m.captured(6).toInt());
	/* digits that are no time stay part of what the name says */
	return {d, t, base.mid(t.isValid() ? m.capturedEnd() : m.capturedEnd(3)).remove(lead)};
}
} // namespace

MainWindow::Start MainWindow::serviceStart(const QString &file)
{
	const auto it = known().constFind(file);
	return it != known().constEnd() ? it->at : nameStart(file);
}

bool MainWindow::keepService(const QString &file, const QString &path, bool listed)
{
	Start at = nameStart(file);
	if (!at.date.isValid()) {
		/* a name without a date: the recording's own start, unless the file is a later copy
		 * (made after it was last written), which says nothing about the service */
		const QFileInfo rec(path);
		const QDateTime born = rec.birthTime();
		if (rec.exists() && born.isValid() && born <= rec.lastModified())
			at = {born.date(), born.time(), {}};
	}
	const auto it = known().constFind(file);
	const bool changed = it == known().constEnd() || it->listed != listed || it->at.date != at.date ||
			     it->at.time != at.time;
	known()[file] = {at, listed};
	return changed;
}

void MainWindow::dropService(const QString &file)
{
	known().remove(file);
}

void MainWindow::sayService(QLabel *label, const QString &file, const QString &rest)
{
	label->setProperty("dayFile", file);
	label->setProperty("dayRest", rest);
	if (auto *one = qobject_cast<Pages::ElideLabel *>(label))
		one->setFullText(serviceName(file) + rest);
	else
		label->setText(serviceName(file) + rest);
}

namespace {
/* "Today", "Yesterday", else the date in [format]; then the time and what else the name says */
QString words(const QString &file, const QString &format, bool yearApart)
{
	const MainWindow::Start at = MainWindow::serviceStart(file);
	if (!at.date.isValid())
		return QFileInfo(file).completeBaseName();
	const QDate today = MainWindow::now().date();
	const bool recent = at.date == today || at.date == today.addDays(-1);
	QString out = at.date == today               ? MainWindow::tr("Today")
		      : at.date == today.addDays(-1) ? MainWindow::tr("Yesterday")
						     : QLocale().toString(at.date, format);
	const bool otherYear = !recent && at.date.year() != today.year();
	if (otherYear && !yearApart)
		out += " " + QString::number(at.date.year());
	/* another service shown that would read the same (this minute, and the same besides): the
	 * seconds tell them apart, and if even those are the same, the file's name */
	bool minute = false, same = false;
	for (auto it = known().constBegin(); it != known().constEnd(); ++it) {
		const MainWindow::Start &o = it->at;
		if (it.key() == file || !it->listed || o.date != at.date || o.rest != at.rest ||
		    o.time.isValid() != at.time.isValid() ||
		    (at.time.isValid() && (o.time.hour() != at.time.hour() || o.time.minute() != at.time.minute())))
			continue;
		minute = true;
		same = same || !at.time.isValid() || o.time.second() == at.time.second();
	}
	if (at.time.isValid())
		out += ", " + at.time.toString(minute ? "HH:mm:ss" : "HH:mm");
	if (otherYear && yearApart)
		out += " · " + QString::number(at.date.year());
	if (!at.rest.isEmpty())
		out += " · " + at.rest;
	if (same)
		out += " · " + file;
	return out;
}
} // namespace

QString MainWindow::serviceName(const QString &file)
{
	return words(file, QStringLiteral("dddd d MMMM"), false);
}

QString MainWindow::serviceTitle(const QString &file)
{
	return words(file, QStringLiteral("dddd"), true);
}

QString MainWindow::serviceSearch(const QString &file)
{
	const QDate d = serviceStart(file).date;
	return (serviceName(file) + "\n" + serviceTitle(file) + "\n" + file + "\n" +
		(d.isValid() ? QLocale().toString(d, "dddd d MMMM yyyy") : QString()))
		.toLower();
}

MainWindow::MainWindow(CutterEngine *e, QWidget *parent) : QMainWindow(parent), engine(e)
{
	setWindowTitle(tr("OBS Director"));
	setWindowIcon(appIcon());
	Kit::themeFollowed = [this] {
		retheme();
	};
	Pages::Thumbs::get().setFfmpeg(engine->ffmpeg);
	resize(1280, 820);
	setMinimumSize(900, 560);

	auto *central = new QWidget(this);
	auto *outer = new QVBoxLayout(central);
	outer->setContentsMargins(0, 0, 0, 0);
	outer->setSpacing(0);
	auto *body = new QHBoxLayout;
	body->setSpacing(0);
	outer->addLayout(body, 1);

	/* the rail */
	auto *side = new QWidget(central);
	side->setObjectName("side");
	side->setAttribute(Qt::WA_StyledBackground);
	Kit::fixedSize(side, 220, 0);
	auto *sv = new QVBoxLayout(side);
	sv->setContentsMargins(10, 14, 10, 14);
	sv->setSpacing(4);
	auto *app = new QHBoxLayout;
	app->setContentsMargins(10, 4, 10, 16);
	app->setSpacing(10);
	auto *logo = new QLabel(side);
	logo->setPixmap(appIcon().pixmap(28, 28));
	logo->setFixedSize(28, 28);
	app->addWidget(logo);
	appTitle = Kit::label(tr("OBS Director"), "app", side);
	app->addWidget(appTitle, 1);
	sv->addLayout(app);
	const QList<QPair<QString, QString>> items = {{"list", tr("Sessions")},
						      {"clock", tr("Video queue")},
						      {"movie", tr("Videos")},
						      {"person", tr("Users")},
						      {"tune", tr("Settings")}};
	for (int i = 0; i < items.size(); i++) {
		nav[i] = new Kit::NavItem(items[i].first, items[i].second, side);
		nav[i]->setFocusPolicy(Qt::TabFocus);
		connect(nav[i], &QAbstractButton::clicked, this, [this, i] { showPage(i); });
		sv->addWidget(nav[i]);
	}
	sv->addStretch(1);
	/* what is being made now; a click goes to the Video queue */
	foot = new QFrame(side);
	foot->setObjectName("railFoot");
	foot->setCursor(Qt::PointingHandCursor);
	foot->installEventFilter(this);
	auto *fv = new QVBoxLayout(foot);
	fv->setContentsMargins(10, 8, 10, 4);
	fv->setSpacing(3);
	footOver = Kit::label(tr("Extracting"), "muted", foot);
	footTitle = new Pages::ElideLabel(QString(), "b", foot);
	Kit::style(footTitle, "font-size: 12px;");
	footBar = new Kit::Progress(foot);
	footLine = Kit::label(QString(), "muted", foot);
	footLine->setWordWrap(false);
	fv->setAlignment(Qt::AlignBottom);
	fv->addWidget(footOver);
	fv->addWidget(footTitle);
	fv->addWidget(footBar);
	fv->addWidget(footLine);
	sv->addWidget(foot);
	body->addWidget(side);
	sideBar = side;

	/* the pages */
	link = new BoothLink(engine, this);
	connect(link, &BoothLink::changed, this, &MainWindow::refreshTop);
	pages = new QStackedWidget(central);
	services = new ServicesPage(engine, pages);
	waiting = new WaitingPage(engine, &clock, pages);
	made = new MadePage(engine, pages);
	users = new UsersPage(pages);
	settings = new SettingsPage(engine, pages);
	pages->addWidget(services);
	pages->addWidget(waiting);
	pages->addWidget(made);
	pages->addWidget(users);
	pages->addWidget(settings);
	editorPage = new QWidget(pages);
	auto *ev = new QVBoxLayout(editorPage);
	ev->setContentsMargins(0, 0, 0, 0);
	pages->addWidget(editorPage);
	body->addWidget(pages, 1);
	/* the banner about OBS on the three pages of videos */
	for (Pages::PageScroll *pg : std::initializer_list<Pages::PageScroll *>{services, waiting, made}) {
		auto *b = new Pages::Banner;
		pg->setBanner(b);
		banners << b;
		QPushButton *open = Pages::key(tr("Open OBS"), "p", pg, "play");
		connect(open, &QPushButton::clicked, this, [this, open] {
			if (!ObsLauncher::open())
				QMessageBox::information(
					this, tr("OBS Director"),
					tr("OBS Studio isn't installed on this PC, or Windows didn't start it."));
			else
				open->setText(tr("Opening OBS…"));
		});
		open->hide();
		pg->addAction(open);
		openKeys << open;
	}
	connect(users, &UsersPage::changed, this, &MainWindow::usersChanged);
	/* queued: Services is still reading its lists when it says so */
	connect(services, &ServicesPage::namesChanged, this, &MainWindow::sayDaysAgain, Qt::QueuedConnection);
	connect(users, &UsersPage::showService, this, [this](const QString &file) {
		showPage(Services);
		services->revealDay(file);
	});
	connect(services, &ServicesPage::editClip, this,
		[this](const QString &f, const QString &p, const QString &id) { editClip(f, p, id, Services); });
	connect(services, &ServicesPage::goToUsers, this, [this] { showPage(Users); });
	connect(services, &ServicesPage::goToWaiting, this, [this](const QString &job) {
		showPage(Waiting);
		waiting->reveal(job);
	});
	connect(made, &MadePage::editClip, this,
		[this](const QString &f, const QString &p, const QString &id) { editClip(f, p, id, Made); });
	connect(made, &MadePage::goToServices, this, [this] { showPage(Services); });
	connect(waiting, &WaitingPage::goToServices, this, [this] { showPage(Services); });
	connect(settings, &SettingsPage::themeChanged, this, &MainWindow::retheme);
	/* a new text size: every widget follows by itself; the rail and what is painted anew */
	connect(settings, &SettingsPage::textSizeChanged, this, [this] {
		foldRail(width() < railNeeds());
		retheme();
	});
	connect(settings, &SettingsPage::saved, this, [this] { refreshSide(engine->jobs()); });
	connect(settings, &SettingsPage::restart, this, [this] {
		quitting = true;
		qApp->quit();
	});

	/* what OBS and this app use of the PC, along the bottom */
	auto *sys = new QFrame(central);
	sysBar = sys;
	sys->setObjectName("sysbar");
	Kit::minSize(sys, 0, 26);
	auto *bh = new QHBoxLayout(sys);
	bh->setContentsMargins(14, 0, 14, 0);
	bh->setSpacing(8);
	auto sep = [&] {
		auto *s = new QFrame(sys);
		s->setObjectName("vsep");
		s->setFixedSize(1, 14);
		bh->addSpacing(6);
		bh->addWidget(s);
		bh->addSpacing(6);
	};
	auto dot = [&](QLabel *&l) {
		l = new QLabel(sys);
		Kit::fixedSize(l, 8, 8);
		l->setObjectName("dot"); /* green, or grey when off: the app's style sheet */
		bh->addWidget(l);
	};
	dot(obsDot);
	obsName = Kit::label(tr("OBS"), "g", sys);
	obsUse = Kit::label(QString(), "", sys);
	bh->addWidget(obsName);
	bh->addWidget(obsUse);
	sep();
	QLabel *appDot = nullptr;
	dot(appDot);
	appName = Kit::label(tr("OBS Director"), "g", sys);
	appUse = Kit::label(QString(), "", sys);
	bh->addWidget(appName);
	bh->addWidget(appUse);
	sep();
	dot(devicesDot);
	devicesUse = Kit::label(QString(), "", sys);
	bh->addWidget(devicesUse);
	bh->addStretch(1);
	diskUse = Kit::label(QString(), "", sys);
	bh->addWidget(diskUse);
	outer->addWidget(sys);
	setCentralWidget(central);

	/* the keys of the whole window: F5 reads everything again, Ctrl+F the page's search */
	auto *f5 = new QShortcut(QKeySequence(Qt::Key_F5), this);
	connect(f5, &QShortcut::activated, this, [this] {
		const int at = pages->currentIndex();
		if (at == Users)
			users->refresh(true);
		else if (auto *pg = qobject_cast<Pages::PageScroll *>(pages->currentWidget()))
			pg->refreshNow();
	});
	auto *find = new QShortcut(QKeySequence::Find, this);
	connect(find, &QShortcut::activated, this, [this] {
		if (auto *pg = qobject_cast<Pages::PageScroll *>(pages->currentWidget()))
			pg->focusSearch();
	});

	stats = new SysStats;
	peaks = new PeakMaker(engine, this);
	auto *every2s = new QTimer(this);
	connect(every2s, &QTimer::timeout, this, [this] {
		if (isVisible())
			updateUse();
		readInbox();
		peaks->tick();
		users->refresh();
		/* past midnight: every "Today" and date heading follows together */
		if (const QDate today = now().date(); today != shownDay) {
			shownDay = today;
			sayDaysAgain();
		}
		refreshTop();
	});
	every2s->start(2000);

	auto *menu = new QMenu(this);
	menu->addAction(tr("Open OBS Director"), this, &MainWindow::showFront);
	pauseAll = menu->addAction(tr("Pause all"));
	pauseAll->setCheckable(true);
	pauseAll->setChecked(engine->settings.pausedAll);
	connect(pauseAll, &QAction::toggled, this, [this](bool on) { engine->setPausedAll(on); });
	menu->addAction(tr("Open the videos folder"), this, [this] { Pages::openVideosFolder(engine); });
	menu->addSeparator();
	menu->addAction(tr("Quit"), qApp, [this] {
		if (engine->busy() &&
		    QMessageBox::question(this, tr("Quit OBS Director?"),
					  tr("A video is being made. If you quit, it carries on from where it was "
					     "the next time OBS Director starts.")) != QMessageBox::Yes)
			return;
		quitting = true; /* Qt closes every window first: let ours close */
		qApp->quit();
	});
	tray.setIcon(appIcon());
	tray.setToolTip(tr("OBS Director"));
	tray.setContextMenu(menu);
	connect(&tray, &QSystemTrayIcon::activated, this, [this](QSystemTrayIcon::ActivationReason r) {
		if (r == QSystemTrayIcon::Trigger || r == QSystemTrayIcon::DoubleClick)
			showFront();
	});
	connect(&tray, &QSystemTrayIcon::messageClicked, this,
		[this] { QDesktopServices::openUrl(QUrl::fromLocalFile(engine->settings.videosDir())); });
	tray.show();

	connect(engine, &CutterEngine::changed, this, [this] {
		pauseAll->blockSignals(true);
		pauseAll->setChecked(engine->settings.pausedAll);
		pauseAll->blockSignals(false);
		refreshAll();
	});
	connect(engine, &CutterEngine::finished, this, &MainWindow::videoReady);
	connect(engine, &CutterEngine::allDone, this, [this] {
		if (!engine->settings.shutdownWhenDone)
			return;
#ifdef Q_OS_WIN
		/* a minute's warning; "shutdown /a" stops it */
		QProcess::startDetached("shutdown",
					{"/s", "/t", "60", "/c",
					 tr("OBS Director has finished the videos. The PC shuts down in a minute.")});
#endif
	});

	shownDay = now().date();
	refreshAll();
	showPage(Services);
	readInbox();
}

MainWindow::~MainWindow()
{
	delete stats;
}

void MainWindow::showFront()
{
	showNormal();
	raise();
	activateWindow();
}

void MainWindow::showEvent(QShowEvent *e)
{
	QMainWindow::showEvent(e);
	Kit::darkTitleBar(this);
	updateUse();
	badge = -1; /* a new taskbar button needs its number again */
	QTimer::singleShot(0, this, &MainWindow::updateBadge);
}

void MainWindow::resizeEvent(QResizeEvent *e)
{
	QMainWindow::resizeEvent(e);
	foldRail(width() < railNeeds());
	showStrip();
}

/* the window narrower than this folds the rail: more with larger text */
int MainWindow::railNeeds()
{
	return std::max(1000, Kit::px(1000));
}

void MainWindow::foldRail(bool on)
{
	const int wide = on ? 72 : Kit::px(220);
	if (on == folded && sideBar->width() == wide)
		return;
	folded = on;
	sideBar->setProperty("textFixed", on ? QVariant() : QVariant(QSize(220, 0)));
	sideBar->setFixedWidth(wide);
	appTitle->setVisible(!on);
	for (Kit::NavItem *n : nav)
		n->setCompact(on);
	footOver->setVisible(!on);
	footLine->setVisible(!on);
	footTitle->setVisible(!on && making); /* the name only while a video is being made */
}

void MainWindow::closeEvent(QCloseEvent *e)
{
	if (quitting) {
		e->accept();
		return;
	}
	/* the work goes on in the tray */
	hide();
	e->ignore();
	static bool told = false;
	if (!told && QSystemTrayIcon::supportsMessages()) {
		told = true;
		tray.showMessage(tr("OBS Director is still on"),
				 tr("It keeps extracting videos and answering phones. Right-click this icon to quit."),
				 appIcon(), 4000);
	}
}

int MainWindow::page() const
{
	return pages->currentIndex();
}

void MainWindow::showPage(int page)
{
	if (pages->currentIndex() == Editor && page != Editor && editor) {
		/* asks first if there are changes, and may stay; else backFromEditor shows [page] */
		const int was = editorFrom, wasScroll = editorScroll;
		editorFrom = page;
		auto *scroll = qobject_cast<QScrollArea *>(pages->widget(page));
		editorScroll = scroll ? scroll->verticalScrollBar()->value() : 0;
		editor->reject();
		if (editor && editor->isVisible()) {
			editorFrom = was;
			editorScroll = wasScroll;
		}
		return;
	}
	pages->setCurrentIndex(page);
	const int navIndex = page == Editor ? int(Services) : page;
	if (nav[navIndex])
		nav[navIndex]->setChecked(true);
	const QJsonArray jobs = engine->jobs();
	if (page == Services)
		services->refresh(jobs);
	else if (page == Waiting)
		waiting->refresh(jobs, true);
	else if (page == Made)
		made->refresh(jobs);
	else if (page == Users)
		users->refresh(true);
}

void MainWindow::refreshAll()
{
	/* the booth list moves a replaced video's place in the order; the engine itself reads it
	 * again only between videos */
	engine->settings.order = CutterSettings::load().order;
	const QJsonArray jobs = engine->jobs();
	refreshTop();
	/* rows change in place: nothing is built again while a video is made */
	services->refresh(jobs);
	waiting->refresh(jobs);
	if (pages->currentIndex() == Made)
		made->refresh(jobs);
	refreshSide(jobs);
	updateBadge();
	updateTray();
	checkFailures(jobs);
}

void MainWindow::updateTray()
{
	/* the things to answer first, else what the list is doing */
	const int n = users->needsYou();
	tray.setToolTip(n == 1  ? tr("OBS Director: 1 thing to answer")
			: n > 1 ? tr("OBS Director: %1 things to answer").arg(n)
				: tr("OBS Director: %1").arg(engine->line()));
}

MainWindow::ObsNow MainWindow::obsNow() const
{
	ObsNow o;
	o.live = engine->serviceLive(&o.streaming);
	o.open = o.live || engine->obsRunning() || use.obs.running;
	return o;
}

void MainWindow::refreshTop()
{
	const ObsNow o = obsNow();
	const bool live = o.live, streaming = o.streaming, obs = o.open;
	const bool canOpen = !ObsLauncher::exe().isEmpty();
	/* over the queue, while something waits there for the stream: the whole of why, once */
	bool queued = false;
	for (const QJsonValue &v : engine->jobs())
		queued = queued || v.toObject().value("state").toString() == "waiting";
	const QString why = tr("OBS is streaming, so the PC waits. It carries on by itself when the stream ends.");
	for (Pages::Banner *b : banners)
		b->set(live, streaming,
		       b == banners.value(1) && queued && engine->heldByStream() ? why : engine->line());
	for (QPushButton *k : openKeys) {
		if (obs)
			k->setText(tr("Open OBS"));
		k->setVisible(!obs && canOpen);
	}
	settings->setObsState(obs ? tr("Open")
				  : (link && link->active() ? tr("Closed · clip lists and videos still work from here")
							    : tr("Closed · videos are still made from here")),
			      obs);
	/* who is connected: the plugin's list while OBS is open, this app's own while it is closed */
	int n = 0;
	if (link && link->active())
		n = link->phones();
	else if (obs)
		for (const QJsonValue &v : users->users().value("devices").toArray())
			n += v.toObject().value("online").toBool();
	if (link && link->active()) {
		devicesUse->setText(n == 1 ? tr("1 device answered here")
				    : n    ? tr("%1 devices answered here").arg(n)
					   : tr("Phones and browsers answered here"));
		devicesUse->setToolTip(tr("OBS is closed. Phones and browsers OBS already allowed can still send clip "
					  "lists, ask for videos and download them from this app. The browser version "
					  "opens at the same address as when OBS is open."));
	} else {
		devicesUse->setText(n == 1 ? tr("1 device connected") : tr("%1 devices connected").arg(n));
		devicesUse->setToolTip({});
	}
	devicesDot->setProperty("off", n == 0);
	Kit::repolish(devicesDot);
	showStrip();
}

void MainWindow::refreshSide(const QJsonArray &jobs)
{
	int waitingCount = 0;
	QJsonObject now;
	for (const QJsonValue &v : jobs) {
		const QJsonObject j = v.toObject();
		const QString st = j.value("state").toString();
		if (st != "done" && st != "cancelled")
			waitingCount++;
		if ((st == "cutting" || st == "checking") && now.isEmpty())
			now = j;
	}
	nav[Waiting]->setCount(waitingCount);
	making = !now.isEmpty();
	if (now.isEmpty())
		clock.stopped();
	if (!now.isEmpty()) {
		const int pct = qRound(now.value("progress").toDouble() * 100);
		const QString left = clock.left(now);
		footOver->setText(now.value("kind").toString() == "phone" ? tr("Making") : tr("Extracting"));
		footTitle->setFullText(Pages::clipTitle(now));
		footBar->setValue(now.value("progress").toDouble());
		footBar->show();
		footLine->setText(left.isEmpty() ? tr("%1%").arg(pct) : tr("%1% · %2").arg(pct).arg(left));
		foot->setToolTip(Pages::clipTitle(now) + " · " + footLine->text());
		footTitle->setVisible(!folded);
	} else {
		/* nothing being made: where the videos go and when the app starts */
		const CutterSettings &s = engine->settings;
		footOver->setText(s.outputDir.isEmpty() ? tr("Saves to Videos › OBS Director")
							: tr("Saves to %1").arg(QDir::toNativeSeparators(s.outputDir)));
		footTitle->hide();
		footBar->hide();
		footLine->setText(s.startWhen == "windows" ? tr("Starts with Windows")
				  : s.startWhen == "obs"   ? tr("Starts with OBS")
							   : QString());
		foot->setToolTip(footOver->text());
	}
}

bool MainWindow::eventFilter(QObject *o, QEvent *e)
{
	if (o == foot && e->type() == QEvent::MouseButtonRelease)
		showPage(Waiting);
	return QMainWindow::eventFilter(o, e);
}

void MainWindow::sayDaysAgain()
{
	const QJsonArray jobs = engine->jobs();
	/* each changes its own rows in place; Users and Settings have nothing to build again */
	services->refresh(jobs);
	waiting->refresh(jobs);
	made->refresh(jobs);
	for (QLabel *l : findChildren<QLabel *>())
		if (const QString file = l->property("dayFile").toString(); !file.isEmpty())
			sayService(l, file, l->property("dayRest").toString());
	if (editor)
		editor->setCrumbs(editorFrom == Made ? tr("Videos") : tr("Sessions"), serviceName(editorFile));
}

/* after a switch between light and dark: the style sheet already changed; what is drawn in colour
 * once (avatars, glyphs) is drawn again */
void MainWindow::retheme()
{
	Kit::darkTitleBar(this);
	const QJsonArray jobs = engine->jobs();
	services->refresh(jobs);
	waiting->refresh(jobs, true);
	made->refresh(jobs, true);
	refreshTop();
	refreshSide(jobs);
	users->refresh(true);
	settings->loadSettings();
	for (QWidget *w : findChildren<QWidget *>())
		w->update();
}

void MainWindow::editClip(const QString &file, const QString &path, const QString &clipId, int from)
{
	if (editor)
		return;
	BoothLists booth; /* fresh: the plugin may have changed the list */
	booth.resolve = [&](const QString &) {
		return engine->locate(path);
	};
	for (const QJsonValue &v : booth.list(file).value("clips").toArray())
		if (v.toObject().value("id").toString() == clipId) {
			/* the editor takes the whole window; a recording that isn't here opens it too, saying so */
			editorFrom = from;
			editorFile = file;
			auto *scroll = qobject_cast<QScrollArea *>(pages->widget(from));
			editorScroll = scroll ? scroll->verticalScrollBar()->value() : 0;
			editor = new ClipEditor(engine, file, path, v.toObject(), editorPage);
			editor->setWindowFlags(Qt::Widget);
			editor->setCrumbs(from == Made ? tr("Videos") : tr("Sessions"), serviceName(file));
			editorPage->layout()->addWidget(editor);
			connect(editor, &ClipEditor::closing, this, [this, file](const QString &id, bool video) {
				QTimer::singleShot(0, this,
						   [this, file, id, video] { backFromEditor(file, id, video); });
			});
			editor->show();
			pages->setCurrentIndex(Editor);
			sideBar->hide();
			sysBar->hide();
			editor->setFocus();
			return;
		}
	QMessageBox::warning(this, tr("Clip not found"), tr("This clip isn't on the booth list any more."));
}

void MainWindow::backFromEditor(const QString &file, const QString &clipId, bool extracting)
{
	sideBar->show();
	sysBar->show();
	const int to = extracting ? int(Services) : editorFrom;
	pages->setCurrentIndex(to);
	showPage(to);
	refreshAll();
	auto *scroll = qobject_cast<QScrollArea *>(pages->widget(to));
	if (!scroll)
		return;
	const int keep = to == editorFrom ? editorScroll : scroll->verticalScrollBar()->value();
	if (to == Services)
		/* its service unfolded and the clip chosen, so its row (and its progress) can be seen */
		services->reveal(file, clipId, false);
	const QString key = file + "|" + clipId;
	QTimer::singleShot(0, this, [scroll, keep, key] {
		scroll->widget()->layout()->activate();
		scroll->verticalScrollBar()->setValue(keep);
		for (QWidget *w : scroll->widget()->findChildren<QWidget *>())
			if (w->property("clipKey").toString() == key && w->isVisible()) {
				scroll->ensureWidgetVisible(w, 0, 40);
				break;
			}
	});
}

/* ---------------- things the booth must answer ---------------- */

void MainWindow::videoReady(const QJsonObject &job)
{
	if (job.value("kind").toString() == "piece")
		return;
	if (pages->currentIndex() == Made)
		made->refresh(engine->jobs());
	/* several join: "2 videos are ready" */
	readyJobs << job.value("id").toString();
	QStringList names;
	QString warning;
	for (const QJsonValue &v : engine->jobs())
		if (readyJobs.contains(v.toObject().value("id").toString())) {
			names << Pages::clipTitle(v.toObject());
			/* part of a clip that isn't in its video is said with it */
			if (const QString w = Pages::warningWords(v.toObject()); !w.isEmpty())
				warning += "\n" + (readyJobs.size() > 1 ? names.last() + ": " + w : w);
		}
	if (names.isEmpty())
		names << QFileInfo(job.value("output").toString()).completeBaseName();
	const int n = int(readyJobs.size());
	const QString last = readyJobs.last();
	Notice *note = Notice::show(
		"ready", "movie", n == 1 ? tr("A video is ready") : tr("%1 videos are ready").arg(n),
		(n == 1 ? names.first() : tr("%1, and %n more", nullptr, n - 1).arg(names.first())) + warning,
		{{tr("Open the folder"), [this] { Pages::openVideosFolder(engine); }, true},
		 {tr("Later"), nullptr, false}},
		15000, [this, last] {
			showFront();
			showPage(Made);
			made->reveal(last);
		});
	note->gone = [this] {
		readyJobs.clear();
	};
}

void MainWindow::checkFailures(const QJsonArray &jobs)
{
	/* a clip's own video, the latest asked for, that has come to rest as failed or missing */
	QStringList now;
	const QHash<QString, QJsonObject> latest = Pages::latestJobs(jobs);
	for (const QJsonObject &j : latest) {
		const QString st = j.value("state").toString();
		/* a made video that has since been deleted or moved is no news: its rows say it */
		if (st == "failed" || (st == "missing" && j.value("reason").toString() != "video"))
			now << j.value("id").toString();
	}
	QSettings settings;
	const bool first = !settings.contains("failedTold");
	const QStringList before = settings.value("failedTold").toStringList();
	/* one seen any other way is forgotten: failing again is a new failure */
	QStringList told, fresh;
	for (const QString &id : before)
		if (now.contains(id))
			told << id;
	for (const QString &id : now)
		if (!told.contains(id)) {
			told << id;
			if (!first) /* the first time with this version: old news stays quiet */
				fresh << id;
		}
	if (first || told != before)
		settings.setValue("failedTold", told);
	/* the message follows: what no longer fails leaves it */
	const qsizetype shown = failedJobs.size();
	failedJobs.removeIf([&now](const QString &id) { return !now.contains(id); });
	const bool changed = failedJobs.size() != shown || !fresh.isEmpty();
	failedJobs << fresh;
	if (changed)
		showFailureNotice(jobs);
}

void MainWindow::showFailureNotice(const QJsonArray &jobs)
{
	QList<QJsonObject> failed;
	for (const QString &id : failedJobs)
		for (const QJsonValue &v : jobs)
			if (v.toObject().value("id").toString() == id)
				failed << v.toObject();
	if (failed.isEmpty()) {
		Notice::dismiss("failed");
		return;
	}
	const int n = int(failed.size());
	QStringList names;
	for (const QJsonObject &j : failed)
		names << Pages::clipTitle(j);
	const QJsonObject one = failed.first();
	/* one: the clip, where the reason and Extract again stand; several: the Video queue */
	auto look = [this, n, one] {
		showFront();
		const QString file = one.value("file").toString(), clip = one.value("clipId").toString();
		bool onList = false;
		for (const QJsonValue &c :
		     BoothFiles::readJson(BoothFiles::lists() + "/" + file + ".json").value("clips").toArray())
			onList = onList || (c.toObject().value("id").toString() == clip &&
					    c.toObject().value("state").toString() == "official");
		if (n == 1 && onList) {
			showPage(Services);
			services->reveal(file, clip, true);
		} else {
			showPage(Waiting);
			waiting->reveal(one.value("id").toString());
		}
	};
	Notice *note = Notice::show("failed", "failed",
				    n > 1 ? tr("%1 videos didn't work").arg(n)
				    : one.value("errorCode").toString() == "nothing_captured"
					    ? tr("This clip has no video: %1").arg(names.first())
					    : tr("Video didn't work: %1").arg(names.first()),
				    n == 1 ? Pages::failureWords(one) : names.join(", "),
				    {{tr("Show"), look, true}, {tr("Later"), nullptr, false}}, 0, look);
	note->gone = [this] {
		failedJobs.clear();
	};
}

void MainWindow::showConnectNotice()
{
	if (connectIds.isEmpty()) {
		Notice::dismiss("connect");
		return;
	}
	Notice *note = nullptr;
	const QString first = connectIds.first();
	auto look = [this, first] {
		showFront();
		showPage(Users);
		if (!users->isWide())
			users->showList(); /* narrow, a person shown over the list: back to the list */
		users->light(first);
	};
	if (connectIds.size() == 1) {
		const QString id = first, who = connectNames.value(id);
		note = Notice::show("connect", "phone", tr("%1 wants to connect").arg(who),
				    tr("It will be able to listen to the service."),
				    {{tr("Allow"), [id] { UsersPage::act("allow", id); }, true},
				     {tr("Deny"), [id] { UsersPage::act("deny", id); }, false}},
				    120000, look);
	} else {
		QStringList who;
		for (const QString &id : connectIds)
			who << connectNames.value(id);
		note = Notice::show("connect", "phone", tr("%1 devices want to connect").arg(connectIds.size()),
				    who.join(", "), {{tr("Look at them"), look, true}, {tr("Later"), nullptr, false}},
				    120000, look);
	}
	note->gone = [this] {
		connectIds.clear();
		connectNames.clear();
	};
}

void MainWindow::showListNotice()
{
	if (listNotes.isEmpty())
		return;
	const QJsonObject first = listNotes.first();
	const QString id = first.value("id").toString();
	auto look = [this, id] {
		showFront();
		showPage(Users);
		users->openPerson(id);
		users->light(id);
	};
	Notice *note = nullptr;
	if (listNotes.size() == 1) {
		const int c = first.value("clips").toInt();
		const QString from = serviceName(first.value("file").toString());
		note = Notice::show("list", "list",
				    tr("%1 sent a clip list").arg(first.value("name").toString(tr("A phone"))),
				    c == 1 ? tr("1 clip from %1").arg(from) : tr("%1 clips from %2").arg(c).arg(from),
				    {{tr("Look at it"), look, true}, {tr("Later"), nullptr, false}}, 30000, look);
	} else {
		QStringList who;
		for (const QJsonObject &n : listNotes)
			if (!who.contains(n.value("name").toString(tr("A phone"))))
				who << n.value("name").toString(tr("A phone"));
		note = Notice::show("list", "list", tr("%1 clip lists arrived").arg(listNotes.size()),
				    tr("From %1").arg(who.join(", ")),
				    {{tr("Look at them"), look, true}, {tr("Later"), nullptr, false}}, 30000, look);
	}
	note->gone = [this] {
		listNotes.clear();
	};
}

void MainWindow::sawMessages()
{
	/* the plugin turns the sender's ticks (director-server.cpp, readUserActions) */
	QJsonArray ids;
	for (const QJsonObject &n : std::as_const(messageNotes))
		ids.append(n.value("id").toString());
	if (!ids.isEmpty())
		UsersPage::act("seen", ids.first().toString(), QJsonObject{{"ids", ids}});
	messageNotes.clear();
}

void MainWindow::showMessageNotice()
{
	if (messageNotes.isEmpty()) {
		Notice::dismiss("message");
		return;
	}
	const QJsonObject newest = messageNotes.last();
	const int n = int(messageNotes.size());
	auto answer = [this](const QString &words, QString *why) {
		/* only the plugin can post it, and it runs inside OBS */
		if (!obsNow().open) {
			*why = tr("OBS is closed, so it can't be sent.");
			return false;
		}
		sawMessages();
		UsersPage::act("reply", QUuid::createUuid().toString(QUuid::Id128), QJsonObject{{"text", words}});
		return true;
	};
	auto openReply = [answer] {
		for (Notice *note : Notice::all())
			if (note->keyName() == "message")
				note->askReply(answer);
	};
	Notice *note = Notice::message(
		"message", tr("Message from %1").arg(newest.value("name").toString(tr("A phone"))),
		n > 1 ? tr("%1 new messages").arg(n) : QString(), newest.value("text").toString(),
		{{tr("Got it"), [this] { sawMessages(); }, true}, {tr("Reply"), openReply, false, true}});
	note->gone = [this] {
		messageNotes.clear();
	};
}

void MainWindow::readInbox()
{
	/* the plugin drops a note here when someone asks to connect, sends a clip list or writes to the desk */
	QDir dir(QDir(BoothFiles::root()).filePath("inbox"));
	if (!dir.exists())
		return;
	const qint64 now = QDateTime::currentMSecsSinceEpoch();
	bool connects = false, lists = false, messages = false;
	QSet<QString> readThere; /* messages the desk has read in OBS */
	for (const QString &name : dir.entryList({"*.json"}, QDir::Files, QDir::Time | QDir::Reversed)) {
		const QJsonObject n = BoothFiles::readJson(dir.filePath(name));
		QFile::remove(dir.filePath(name));
		const QString kind = n.value("kind").toString(), id = n.value("id").toString();
		if (id.isEmpty() || now - n.value("at").toInteger() > 10 * 60 * 1000)
			continue; /* from long ago (the PC app wasn't running): the Users page has it */
		if (kind == "connect") {
			if (!connectIds.contains(id))
				connectIds << id;
			connectNames[id] = n.value("name").toString(tr("A phone"));
			connects = true;
		} else if (kind == "list") {
			listNotes << n;
			lists = true;
		} else if (kind == "message") {
			messageNotes << n;
			messages = true;
		} else if (kind == "seen") {
			for (const QJsonValue &v : n.value("ids").toArray())
				readThere.insert(v.toString());
			messages = true;
		}
	}
	if (connects)
		showConnectNotice();
	if (lists)
		showListNotice();
	if (!engine->settings.phoneMessages) {
		messageNotes.clear();
		Notice::dismiss("message");
	} else if (messages) {
		messageNotes.removeIf(
			[&readThere](const QJsonObject &n) { return readThere.contains(n.value("id").toString()); });
		std::stable_sort(messageNotes.begin(), messageNotes.end(),
				 [](const QJsonObject &a, const QJsonObject &b) {
					 return a.value("at").toInteger() < b.value("at").toInteger();
				 });
		showMessageNotice();
	}
}

void MainWindow::usersChanged()
{
	/* a phone that was answered in OBS (or gave up) no longer needs its notice */
	QSet<QString> waitingIds;
	for (const QJsonValue &v : users->users().value("waiting").toArray())
		waitingIds.insert(v.toObject().value("id").toString());
	bool gone = false;
	for (const QString &id : QStringList(connectIds))
		if (!waitingIds.contains(id) && !users->users().value("at").isUndefined()) {
			bool known = false;
			for (const char *k : {"devices", "denied"})
				for (const QJsonValue &v : users->users().value(k).toArray())
					known = known || v.toObject().value("id").toString() == id;
			if (known) {
				connectIds.removeAll(id);
				gone = true;
			}
		}
	if (gone)
		showConnectNotice();
	updateBadge();
}

void MainWindow::updateUse()
{
	use = stats->sample(engine->settings.videosDir());
	showStrip();
}

void MainWindow::showStrip()
{
	const PcUse &u = use;
	const ObsNow o = obsNow();
	auto pct = [](double v) {
		return v < 0 ? QStringLiteral("–") : QStringLiteral("%1%").arg(qRound(v));
	};
	auto mem = [](qint64 b) {
		return b < 0 ? QStringLiteral("–") : Pages::bytes(b);
	};
	auto useOf = [&](const ProcessUse &p, bool extracting) {
		QString g = tr("graphics %1").arg(pct(p.gpu));
		if (extracting)
			g += " " + tr("(extracting a video)");
		return tr("processor %1").arg(pct(p.cpu)) + " · " + g + " · " + tr("memory %1").arg(mem(p.memory));
	};
	obsDot->setProperty("off", !o.open);
	Kit::repolish(obsDot);
	obsName->setText(o.live ? (o.streaming ? tr("OBS streaming") : tr("OBS recording")) : tr("OBS"));
	obsName->setProperty("r", o.open ? "g" : "");
	Kit::repolish(obsName);
	/* its use when its process is seen, nothing more while it is open, "not open" only when closed */
	obsUse->setText(u.obs.running ? useOf(u.obs, false) : o.open ? QString() : tr("not open"));
	appUse->setText(useOf(u.app, engine->busy()));
	devicesUse->setText(devicesUse->text().replace('\n', QStringLiteral(" · ")));
	diskUse->setText(u.diskFree < 0 ? QString() : tr("%1 free").arg(Pages::bytes(u.diskFree)));
	const bool low = u.diskFree >= 0 && u.diskFree < 5LL * 1024 * 1024 * 1024;
	diskUse->setStyleSheet(low ? QString("color:%1;font-weight:600").arg(Kit::rec.name()) : QString());
	/* too long for one line (large text, a narrow window): each use takes two, nothing is cut */
	auto tooLong = [this] {
		sysBar->layout()->invalidate();
		return sysBar->layout()->sizeHint().width() > width();
	};
	if (tooLong())
		for (QLabel *l : {obsUse, appUse}) {
			QString t = l->text();
			const qsizetype at = t.lastIndexOf(QStringLiteral(" · "));
			if (at >= 0)
				l->setText(t.replace(at, 3, QStringLiteral("\n")));
		}
	if (tooLong())
		for (QLabel *l : {obsUse, appUse, devicesUse})
			l->setText(l->text().replace(QStringLiteral(" · "), QStringLiteral("\n")));
}

void MainWindow::updateBadge()
{
	/* a red number on the taskbar button and in the side bar: people waiting for an OK and clip
	 * lists nobody looked at yet */
	const int n = users->needsYou();
	nav[Users]->setCount(n);
	if (n == badge)
		return;
	badge = n;
	updateTray();
#ifdef Q_OS_WIN
	if (!isVisible())
		return;
	ITaskbarList3 *bar = nullptr;
	if (FAILED(CoCreateInstance(CLSID_TaskbarList, nullptr, CLSCTX_INPROC_SERVER, IID_ITaskbarList3,
				    reinterpret_cast<void **>(&bar))) ||
	    !bar)
		return;
	HICON icon = nullptr;
	if (n > 0) {
		QImage img(32, 32, QImage::Format_ARGB32_Premultiplied);
		img.fill(Qt::transparent);
		QPainter p(&img);
		p.setRenderHint(QPainter::Antialiasing);
		p.setPen(Qt::NoPen);
		p.setBrush(QColor(0xff, 0x54, 0x49));
		p.drawEllipse(QRectF(1, 1, 30, 30));
		QFont f = p.font();
		f.setBold(true);
		f.setPixelSize(n > 9 ? 15 : 20);
		p.setFont(f);
		p.setPen(Qt::white);
		p.drawText(QRect(0, 0, 32, 32), Qt::AlignCenter, n > 9 ? QStringLiteral("9+") : QString::number(n));
		p.end();
		icon = img.toHICON();
	}
	const QString what = n == 1 ? tr("1 thing to answer") : tr("%1 things to answer").arg(n);
	if (SUCCEEDED(bar->HrInit()))
		bar->SetOverlayIcon(reinterpret_cast<HWND>(winId()), icon,
				    n > 0 ? reinterpret_cast<LPCWSTR>(what.utf16()) : L"");
	if (icon)
		DestroyIcon(icon);
	bar->Release();
#endif
}
