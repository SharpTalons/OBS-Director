/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "main-window.hpp"
#include "booth-backup.hpp"
#include "editor.hpp"
#include "notify.hpp"
#include "sys-stats.hpp"
#include "ui-kit.hpp"
#include "users-page.hpp"
#include "booth-link.hpp"
#include "pc-tools.hpp"

#include "booth-lists.hpp"

#include <QApplication>
#include <QLayout>
#include <QCloseEvent>
#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFile>
#include <QFileDialog>
#include <QFileInfo>
#include <QHBoxLayout>
#include <QLabel>
#include <QLocale>
#include <QMenu>
#include <QMessageBox>
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QPointer>
#include <QProcess>
#include <QPushButton>
#include <QRegularExpression>
#include <QScrollArea>
#include <QScrollBar>
#include <QSettings>
#include <QStackedWidget>
#include <QStyle>
#include <QTimer>
#include <QUrl>
#include <QVBoxLayout>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <shobjidl.h>
#endif

#include <limits>

namespace {
const QString kRunKey = "HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";

/* OBS Director starts with Windows (in the tray) so videos left over finish */
void applyRunKey(bool on)
{
#ifdef Q_OS_WIN
	QSettings run(kRunKey, QSettings::NativeFormat);
	run.remove("OBS Director Clip Cutter"); /* its name before 0.23 */
	if (on)
		run.setValue("OBS Director",
			     "\"" + QDir::toNativeSeparators(QApplication::applicationFilePath()) + "\" --background");
	else
		run.remove("OBS Director");
#else
	Q_UNUSED(on);
#endif
}

bool onGpu(const QString &enc)
{
	return enc.contains("nvenc") || enc.contains("qsv") || enc.contains("amf");
}

/* the graphics card's name, for Settings */
QString gpuName()
{
#ifdef Q_OS_WIN
	DISPLAY_DEVICEW dd;
	dd.cb = sizeof(dd);
	for (DWORD i = 0; EnumDisplayDevicesW(nullptr, i, &dd, 0); i++)
		if (dd.StateFlags & DISPLAY_DEVICE_PRIMARY_DEVICE)
			return QString::fromWCharArray(dd.DeviceString).trimmed();
#endif
	return {};
}

qint64 lengthOf(const QJsonObject &c)
{
	qint64 len = c.value("to").toInteger() - c.value("from").toInteger();
	for (const QJsonValue &k : c.value("skips").toArray())
		len -= k.toArray().at(1).toInteger() - k.toArray().at(0).toInteger();
	return len;
}

/* "37:40", "1:10" */
QString shortLen(qint64 ms)
{
	const qint64 s = (ms + 500) / 1000;
	if (s >= 3600)
		return QStringLiteral("%1:%2:%3")
			.arg(s / 3600)
			.arg(s / 60 % 60, 2, 10, QChar('0'))
			.arg(s % 60, 2, 10, QChar('0'));
	return QStringLiteral("%1:%2").arg(s / 60).arg(s % 60, 2, 10, QChar('0'));
}

qint64 jobLength(const QJsonObject &j)
{
	qint64 len = 0;
	for (const QJsonValue &s : j.value("sources").toArray())
		len += lengthOf(s.toObject());
	return len;
}

QString clipName(const QJsonObject &o)
{
	const int n = o.value("n").toInt();
	QString name = n > 0 ? MainWindow::tr("Clip %1").arg(n) : MainWindow::tr("Clip");
	if (!o.value("title").toString().isEmpty())
		name += " · " + o.value("title").toString();
	const QString kind = o.value("kind").toString();
	if (kind == "phone")
		name = MainWindow::tr("Phone copy (720p) · %1").arg(name);
	else if (kind == "piece")
		name = MainWindow::tr("Missing part · %1").arg(name);
	return name;
}

QString bytes(qint64 b)
{
	return QLocale().formattedDataSize(b, b >= 1024LL * 1024 * 1024 ? 1 : 0, QLocale::DataSizeTraditionalFormat);
}

/* a row of a card: margins and spacing as the mock-ups */
/* Keeps a page's place while its list is built again (a video starts, moves on or finishes): the row
 * at the top stays at the top, also when a row above it changed height. Without it the old rows went
 * at once and Qt showed the new ones later, so a layout in between saw an empty page and the scroll
 * dropped to the top. Made just before the list is cleared; puts the place back when it goes. */
class PlaceKeeper {
public:
	explicit PlaceKeeper(QLayout *list) : box(list)
	{
		for (QWidget *w = list->parentWidget(); w; w = w->parentWidget())
			if (auto *sa = qobject_cast<QScrollArea *>(w)) {
				scroll = sa;
				break;
			}
		if (!scroll || !scroll->isVisible() || !scroll->widget())
			return;
		QWidget *page = scroll->widget();
		top = scroll->verticalScrollBar()->value();
		lowest = page->minimumHeight();
		page->setMinimumHeight(page->height()); /* nothing shrinks while the rows are swapped */
		int best = std::numeric_limits<int>::max();
		for (QWidget *w : page->findChildren<QWidget *>()) {
			const QString key = keyOf(w);
			if (key.isEmpty() || !w->isVisible())
				continue;
			const int y = w->mapTo(page, QPoint(0, 0)).y();
			if (y + w->height() > top && y < best) {
				best = y;
				anchor = key;
				offset = y - top;
			}
		}
	}
	~PlaceKeeper()
	{
		if (!scroll || !scroll->widget())
			return;
		QWidget *page = scroll->widget();
		showAll(box);
		page->setMinimumHeight(lowest);
		/* laid out now, not later from the queue, so the rows are where they are drawn */
		if (page->layout())
			page->layout()->activate();
		QEvent request(QEvent::LayoutRequest);
		QCoreApplication::sendEvent(scroll, &request);
		int to = top;
		if (!anchor.isEmpty())
			for (QWidget *w : page->findChildren<QWidget *>())
				if (w->isVisible() && keyOf(w) == anchor) {
					to = w->mapTo(page, QPoint(0, 0)).y() - offset;
					break;
				}
		scroll->verticalScrollBar()->setValue(to);
	}
	PlaceKeeper(const PlaceKeeper &) = delete;
	PlaceKeeper &operator=(const PlaceKeeper &) = delete;

private:
	static QString keyOf(const QWidget *w)
	{
		for (const char *p : {"clipKey", "foldName", "placeKey"}) {
			const QString v = w->property(p).toString();
			if (!v.isEmpty())
				return QLatin1String(p) + ":" + v;
		}
		return {};
	}
	static void showAll(QLayout *l)
	{
		for (int i = 0; i < l->count(); i++) {
			QLayoutItem *it = l->itemAt(i);
			if (QWidget *w = it->widget();
			    w && w->isHidden() && !w->testAttribute(Qt::WA_WState_ExplicitShowHide))
				w->show();
			else if (it->layout())
				showAll(it->layout());
		}
	}
	QLayout *box;
	QPointer<QScrollArea> scroll;
	QString anchor;
	int top = 0, offset = 0, lowest = 0;
};

QHBoxLayout *rowLayout(QWidget *row, int left = 16)
{
	auto *h = new QHBoxLayout(row);
	h->setContentsMargins(left, 10, 16, 10);
	h->setSpacing(14);
	return h;
}

QWidget *twoLines(const QString &a, const QString &b, QWidget *parent, const char *roleA = "b14",
		  const char *roleB = "sub")
{
	auto *w = new QWidget(parent);
	auto *v = new QVBoxLayout(w);
	v->setContentsMargins(0, 0, 0, 0);
	v->setSpacing(1);
	auto *l1 = Kit::label(a, roleA, w);
	v->addWidget(l1);
	if (!b.isEmpty())
		v->addWidget(Kit::label(b, roleB, w));
	w->setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Preferred);
	l1->setMinimumWidth(80);
	return w;
}

QLabel *numberBox(int n, QWidget *parent)
{
	auto *l = new QLabel(n > 0 ? QString::number(n) : QStringLiteral("·"), parent);
	l->setFixedSize(34, 34);
	l->setAlignment(Qt::AlignCenter);
	l->setStyleSheet(QString("background:%1;color:%2;border-radius:10px;font-weight:700;font-size:13px;")
				 .arg(Kit::lvClip.name(), Kit::lvClipInk.name())); /* a clip: lavender */
	return l;
}

/* a session: a blue tile with the film icon (red while OBS records), as in the app */
QLabel *sessionTile(bool recording, QWidget *parent)
{
	auto *l = new QLabel(parent);
	l->setFixedSize(36, 36);
	l->setAlignment(Qt::AlignCenter);
	l->setPixmap(Kit::glyph("movie", recording ? Kit::rec : Kit::lvSessionInk, 20));
	l->setStyleSheet(
		QString("background:%1;border-radius:10px;").arg((recording ? Kit::redBg : Kit::lvSession).name()));
	return l;
}

/* the video picture's stand-in: a dark teal tile with the film icon (a video is teal, as in the app) */
QLabel *thumb(int w, int h, int glyph, QWidget *parent)
{
	const qreal dpr = 2.0;
	QPixmap pm(QSize(w, h) * dpr);
	pm.setDevicePixelRatio(dpr);
	pm.fill(Qt::transparent);
	{
		QPainter p(&pm);
		p.setRenderHint(QPainter::Antialiasing);
		QLinearGradient g(0, 0, w, h);
		g.setColorAt(0, Kit::lvVideoTop);
		g.setColorAt(1, Kit::lvVideoEnd);
		QPainterPath r;
		r.addRoundedRect(QRectF(0, 0, w, h), 10, 10);
		p.fillPath(r, g);
		p.drawPixmap(QPointF((w - glyph) / 2.0, (h - glyph) / 2.0),
			     Kit::glyph("movie", Kit::lvVideoInk, glyph, dpr));
	}
	auto *l = new QLabel(parent);
	l->setPixmap(pm);
	l->setFixedSize(w, h);
	return l;
}

/* the drag handle of a waiting row: drag it up or down to move the video in the list */
class DragHandle : public QLabel {
public:
	DragHandle(QWidget *parent, std::function<void(int rows)> moved) : QLabel(parent), moved(std::move(moved))
	{
		setPixmap(Kit::glyph("drag", Kit::muted, 24));
		setFixedSize(24, 24);
		setCursor(Qt::SizeVerCursor);
		setToolTip(MainWindow::tr("Drag to change the order"));
	}

protected:
	void mousePressEvent(QMouseEvent *e) override { y0 = e->globalPosition().y(); }
	void mouseReleaseEvent(QMouseEvent *e) override
	{
		const int rows = qRound((e->globalPosition().y() - y0) / 54.0);
		if (rows != 0 && moved)
			moved(rows);
	}

private:
	double y0 = 0;
	std::function<void(int)> moved;
};
} // namespace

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

QString MainWindow::serviceName(const QString &file)
{
	static const QRegularExpression stamp(QStringLiteral("^(\\d{4})-(\\d{2})-(\\d{2})"));
	const auto m = stamp.match(file);
	if (!m.hasMatch())
		return QFileInfo(file).completeBaseName();
	const QDate d(m.captured(1).toInt(), m.captured(2).toInt(), m.captured(3).toInt());
	return d.isValid() ? QLocale().toString(d, "dddd d MMMM") : QFileInfo(file).completeBaseName();
}

MainWindow::MainWindow(CutterEngine *e, QWidget *parent) : QMainWindow(parent), engine(e)
{
	setWindowTitle(tr("OBS Director"));
	setWindowIcon(appIcon());
	Kit::themeFollowed = [this] {
		retheme();
	};
	resize(1060, 680);
	setMinimumSize(900, 560);

	auto *central = new QWidget(this);
	auto *outer = new QVBoxLayout(central);
	outer->setContentsMargins(0, 0, 0, 0);
	outer->setSpacing(0);
	auto *body = new QHBoxLayout;
	body->setSpacing(0);
	outer->addLayout(body, 1);

	/* side bar */
	auto *side = new QWidget(central);
	side->setObjectName("side");
	side->setAttribute(Qt::WA_StyledBackground);
	side->setFixedWidth(220);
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
	app->addWidget(Kit::label(tr("OBS Director"), "app", side), 1);
	sv->addLayout(app);
	const QList<QPair<QString, QString>> items = {{"list", tr("Services")},
						      {"clock", tr("Waiting list")},
						      {"movie", tr("Made videos")},
						      {"person", tr("Users")},
						      {"tune", tr("Settings")}};
	for (int i = 0; i < items.size(); i++) {
		nav[i] = new Kit::NavItem(items[i].first, items[i].second, side);
		connect(nav[i], &QAbstractButton::clicked, this, [this, i] { showPage(i); });
		sv->addWidget(nav[i]);
	}
	sv->addStretch(1);
	sideFoot = Kit::label(QString(), "muted", side);
	sideFoot->setContentsMargins(10, 10, 10, 0);
	sideFoot->setWordWrap(true);
	sv->addWidget(sideFoot);
	body->addWidget(side);
	sideBar = side;

	/* the page, with the status line over it */
	auto *content = new QWidget(central);
	content->setObjectName("content");
	content->setAttribute(Qt::WA_StyledBackground);
	auto *cv = new QVBoxLayout(content);
	cv->setContentsMargins(0, 0, 0, 0);
	cv->setSpacing(0);
	strip = new QFrame(content);
	strip->setObjectName("strip");
	auto *sh = new QHBoxLayout(strip);
	sh->setContentsMargins(20, 12, 20, 12);
	sh->setSpacing(12);
	recPill = Kit::pill(QStringLiteral("● ") + tr("OBS is recording"), "red", strip);
	line = Kit::label(QString(), "", strip);
	line->setWordWrap(true);
	auto *folderButton = Kit::button(tr("Open videos folder"), "o", strip, "folder");
	connect(folderButton, &QPushButton::clicked, this, [this] {
		QDir().mkpath(engine->settings.videosDir());
		QDesktopServices::openUrl(QUrl::fromLocalFile(engine->settings.videosDir()));
	});
	/* OBS is closed: open it from here (OBS Director carries on making videos either way) */
	openObs = Kit::button(tr("Open OBS"), "p", strip, "play");
	openObs->setVisible(false);
	connect(openObs, &QPushButton::clicked, this, [this] {
		if (!ObsLauncher::open())
			QMessageBox::information(
				this, tr("OBS Director"),
				tr("OBS Studio isn't installed on this PC, or Windows didn't start it."));
		else
			openObs->setText(tr("Opening OBS…"));
	});
	/* OBS is closed: this app answers the phones and browsers OBS already allowed (clip lists and videos) */
	phonePill = Kit::pill(tr("Phones and browsers answered here"), "blue", strip);
	phonePill->setToolTip(tr("OBS is closed. Phones and browsers OBS already allowed can still send clip lists, "
				 "ask for videos and download them from this app. The browser version opens at the "
				 "same address as when OBS is open."));
	phonePill->setVisible(false);
	link = new BoothLink(engine, this);
	connect(link, &BoothLink::changed, this, &MainWindow::refreshTop);
	sh->addWidget(recPill);
	sh->addWidget(phonePill);
	sh->addWidget(line, 1);
	sh->addWidget(openObs);
	sh->addWidget(folderButton);
	cv->addWidget(strip);

	pages = new QStackedWidget(content);
	users = new UsersPage(content);
	pages->addWidget(buildServices());
	pages->addWidget(buildWaiting());
	pages->addWidget(buildMade());
	pages->addWidget(users);
	pages->addWidget(buildSettings());
	editorPage = new QWidget(content);
	auto *ev = new QVBoxLayout(editorPage);
	ev->setContentsMargins(0, 0, 0, 0);
	pages->addWidget(editorPage);
	cv->addWidget(pages, 1);
	body->addWidget(content, 1);
	connect(users, &UsersPage::changed, this, &MainWindow::usersChanged);

	/* what OBS and this app use of the PC, along the bottom */
	auto *sys = new QFrame(central);
	sysBar = sys;
	sys->setObjectName("sysbar");
	sys->setFixedHeight(26);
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
		l->setFixedSize(8, 8);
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
	diskUse = Kit::label(QString(), "", sys);
	bh->addWidget(diskUse);
	bh->addStretch(1);
	outer->addWidget(sys);
	setCentralWidget(central);

	stats = new SysStats;
	auto *every2s = new QTimer(this);
	connect(every2s, &QTimer::timeout, this, [this] {
		if (isVisible())
			updateUse();
		readInbox();
		users->refresh();
		refreshTop();
	});
	every2s->start(2000);

	auto *menu = new QMenu(this);
	menu->addAction(tr("Open OBS Director"), this, &MainWindow::showFront);
	pauseAll = menu->addAction(tr("Pause all"));
	pauseAll->setCheckable(true);
	pauseAll->setChecked(engine->settings.pausedAll);
	connect(pauseAll, &QAction::toggled, this, [this](bool on) { engine->setPausedAll(on); });
	menu->addAction(tr("Open the videos folder"), this, [this] {
		QDir().mkpath(engine->settings.videosDir());
		QDesktopServices::openUrl(QUrl::fromLocalFile(engine->settings.videosDir()));
	});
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
		refreshTop();
		tray.setToolTip(tr("OBS Director: %1").arg(engine->line()));
		refreshWaiting();
		if (pages->currentIndex() == Services)
			refreshServices();
		refreshSide();
		updateBadge();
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

	refreshTop();
	refreshSide();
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
	strip->setVisible(page == Services || page == Waiting || page == Made);
	if (page == Services)
		refreshServices();
	else if (page == Waiting)
		refreshWaiting(true);
	else if (page == Made)
		refreshMade();
	else if (page == Users)
		users->showList();
}

void MainWindow::refreshTop()
{
	bool streaming = false;
	const bool live = engine->serviceLive(&streaming);
	recPill->setText(QStringLiteral("● ") + (streaming ? tr("OBS is streaming") : tr("OBS is recording")));
	recPill->setVisible(live);
	line->setText(engine->line());
	const bool obs = engine->obsRunning();
	if (openObs) {
		if (obs || !openObs->isVisible())
			openObs->setText(tr("Open OBS"));
		openObs->setVisible(!obs && !ObsLauncher::exe().isEmpty());
	}
	if (phonePill) {
		const int n = link ? link->phones() : 0;
		phonePill->setText(n ? tr("%n device(s) answered here", nullptr, n)
				     : tr("Phones and browsers answered here"));
		phonePill->setVisible(link && link->active());
	}
	if (obsSettingSub)
		obsSettingSub->setText(obs ? tr("Open")
					   : (link && link->active()
						      ? tr("Closed · clip lists and videos still work from here")
						      : tr("Closed · videos are still made from here")));
}

void MainWindow::refreshSide()
{
	int waitingCount = 0;
	for (const QJsonValue &v : engine->jobs()) {
		const QString st = v.toObject().value("state").toString();
		if (st != "done" && st != "cancelled")
			waitingCount++;
	}
	nav[Waiting]->setCount(waitingCount);
	const CutterSettings &s = engine->settings;
	QString where = s.outputDir.isEmpty() ? tr("Videos › OBS Director") : QDir::toNativeSeparators(s.outputDir);
	QStringList foot{tr("Saves to %1").arg(where)};
	if (s.startWhen == "windows")
		foot << tr("Starts with Windows");
	else if (s.startWhen == "obs")
		foot << tr("Starts with OBS");
	sideFoot->setText(foot.join('\n'));
}

QWidget *MainWindow::scrollPage(QVBoxLayout *&bodyLayout, const QString &title, QWidget *action)
{
	auto *scroll = new QScrollArea(this);
	scroll->setWidgetResizable(true);
	scroll->setFrameShape(QFrame::NoFrame);
	auto *page = new QWidget(scroll);
	page->setObjectName("page");
	auto *v = new QVBoxLayout(page);
	v->setContentsMargins(20, 16, 20, 20);
	v->setSpacing(12);
	auto *head = new QHBoxLayout;
	head->addWidget(Kit::label(title, "h1", page), 1);
	if (action)
		head->addWidget(action);
	v->addLayout(head);
	bodyLayout = new QVBoxLayout;
	bodyLayout->setSpacing(12);
	v->addLayout(bodyLayout);
	v->addStretch(1);
	scroll->setWidget(page);
	return scroll;
}

QJsonObject MainWindow::jobById(const QString &id) const
{
	for (const QJsonValue &v : engine->jobs())
		if (v.toObject().value("id").toString() == id)
			return v.toObject();
	return {};
}

QHash<QString, QJsonObject> MainWindow::latestJobs() const
{
	/* the newest video of each clip (not the phone copies and missing parts) */
	QHash<QString, QJsonObject> latest;
	for (const QJsonValue &v : engine->jobs()) {
		const QJsonObject j = v.toObject();
		const QString kind = j.value("kind").toString();
		if (kind == "phone" || kind == "piece")
			continue;
		const QString key = j.value("file").toString() + "|" + j.value("clipId").toString();
		if (!latest.contains(key) || latest[key].value("created").toInteger() < j.value("created").toInteger())
			latest[key] = j;
	}
	return latest;
}

void MainWindow::openFile(const QString &path)
{
	if (!path.isEmpty() && QFileInfo::exists(path))
		QDesktopServices::openUrl(QUrl::fromLocalFile(path));
}

/* ---------------- services ---------------- */

QWidget *MainWindow::buildServices()
{
	auto *refresh = Kit::button(tr("Refresh"), "o", this);
	connect(refresh, &QPushButton::clicked, this, [this] {
		servicesSignature.clear();
		refreshServices();
	});
	return scrollPage(servicesBox, tr("Services"), refresh);
}

void MainWindow::refreshServices()
{
	const QHash<QString, QJsonObject> latest = latestJobs();
	QDir dir(BoothFiles::lists());
	QStringList names = dir.entryList({"*.json"}, QDir::Files, QDir::Name);
	/* newest service first, by when its OBS recording began (the name when the recording isn't
	 * here), so a service never drops out of date order */
	QHash<QString, qint64> began;
	for (const QString &n : names) {
		const QFileInfo rec(BoothFiles::readJson(dir.filePath(n)).value("path").toString());
		const QDateTime at = rec.exists() ? (rec.birthTime().isValid() ? rec.birthTime() : rec.lastModified())
						  : QDateTime();
		began[n] = at.isValid() ? at.toMSecsSinceEpoch() : 0;
	}
	std::stable_sort(names.begin(), names.end(), [&began](const QString &a, const QString &b) {
		const qint64 x = began.value(a), y = began.value(b);
		if (x && y && x != y)
			return x > y;
		return a > b;
	});
	if (!names.isEmpty() && !open.contains(names.first()))
		open[names.first()] = true; /* the newest one starts unfolded */

	/* rebuild only when something other than a percentage changed */
	QStringList sig;
	for (const QString &n : names)
		sig << n + QString::number(QFileInfo(dir.filePath(n)).lastModified().toMSecsSinceEpoch()) +
				(open.value(n) ? "+" : "-");
	for (auto it = latest.constBegin(); it != latest.constEnd(); ++it)
		sig << it.key() + it->value("state").toString() + it->value("when").toString();
	const bool live = engine->serviceLive();
	sig << (live ? "live" : "");
	const QString signature = sig.join('/');
	if (signature == servicesSignature) {
		for (auto it = makingPills.constBegin(); it != makingPills.constEnd(); ++it)
			if (it.value()) {
				const QJsonObject j = jobById(it.key());
				it.value()->setText(
					tr("Extracting %1%").arg(qRound(j.value("progress").toDouble() * 100)));
			}
		return;
	}
	servicesSignature = signature;
	makingPills.clear();
	const PlaceKeeper place(servicesBox);
	Kit::clear(servicesBox);

	bool first = true;
	for (const QString &name : names) {
		const QJsonObject list = BoothFiles::readJson(dir.filePath(name));
		const QString file = list.value("file").toString(QFileInfo(name).completeBaseName());
		const QString path = list.value("path").toString();
		QList<QJsonObject> clips;
		for (const QJsonValue &cv : list.value("clips").toArray())
			if (cv.toObject().value("state").toString() == "official")
				clips << cv.toObject();
		if (clips.isEmpty())
			continue;
		std::sort(clips.begin(), clips.end(), [](const QJsonObject &a, const QJsonObject &b) {
			return a.value("n").toInt() < b.value("n").toInt();
		});
		int made = 0, waitingNoVideo = 0;
		for (const QJsonObject &c : clips) {
			const QJsonObject j = latest.value(file + "|" + c.value("id").toString());
			if (j.value("state").toString() == "done")
				made++;
			else if (j.isEmpty() || j.value("state").toString() == "cancelled")
				waitingNoVideo++;
		}
		const bool isOpen = open.value(name);
		const bool recordingNow = first && live;
		first = false;

		auto *c = Kit::card(nullptr);
		auto *cv = new QVBoxLayout(c);
		cv->setContentsMargins(0, 0, 0, 0);
		cv->setSpacing(0);
		auto *head = Kit::cardHead(c, !isOpen);
		auto *hh = new QHBoxLayout(head);
		hh->setContentsMargins(10, 12, 16, 12);
		hh->setSpacing(8);
		auto *fold = Kit::button(QString(), "kb", head);
		fold->setIcon(Kit::icon(isOpen ? "expand" : "chev", Kit::blue, 24));
		fold->setIconSize(QSize(24, 24));
		fold->setToolTip(isOpen ? tr("Fold the clips") : tr("Show the clips"));
		connect(fold, &QPushButton::clicked, this, [this, name, isOpen] {
			open[name] = !isOpen;
			refreshServices();
		});
		hh->addWidget(fold);
		hh->addWidget(sessionTile(recordingNow, head));
		hh->addSpacing(4);
		hh->addWidget(Kit::label(serviceName(file), "b15", head));
		QString sub;
		if (isOpen) {
			sub = file;
			if (recordingNow)
				sub += " · " + tr("recording now");
		} else {
			sub = clips.size() == 1 ? tr("1 clip") : tr("%1 clips").arg(clips.size());
			sub += " · " + (made == clips.size() ? tr("all videos made")
					: made == 1          ? tr("1 video made")
							     : tr("%1 videos made").arg(made));
		}
		hh->addWidget(Kit::label(sub, "sub13", head), 1);
		if (isOpen && waitingNoVideo > 0) {
			auto *all = Kit::button(live ? tr("Extract all after the service") : tr("Extract all now"), "t",
						head);
			connect(all, &QPushButton::clicked, this, [this, file, path, clips, latest, live] {
				for (const QJsonObject &cl : clips) {
					const QJsonObject j = latest.value(file + "|" + cl.value("id").toString());
					if (j.isEmpty() || j.value("state").toString() == "cancelled")
						makeVideo(file, path, cl.value("id").toString(), !live);
				}
			});
			hh->addWidget(all);
		}
		head->setCursor(Qt::PointingHandCursor);
		head->setProperty("foldName", name);
		head->installEventFilter(this);
		cv->addWidget(head);

		if (isOpen) {
			for (int i = 0; i < clips.size(); i++) {
				const QJsonObject cl = clips[i];
				const QString id = cl.value("id").toString();
				const QString key = file + "|" + id;
				auto *row = Kit::cardRow(c, key == selectedClip);
				if (i == clips.size() - 1)
					row->setProperty("last", true);
				row->setProperty("clipKey", key);
				row->setProperty("clipFile", file);
				row->setProperty("clipPath", path);
				row->setProperty("clipId", id);
				row->installEventFilter(this);
				auto *h = rowLayout(row, key == selectedClip ? 13 : 16);
				h->addWidget(numberBox(cl.value("n").toInt(), row));
				const qint64 from = cl.value("from").toInteger(), to = cl.value("to").toInteger();
				QString t = cl.value("title").toString();
				if (t.isEmpty())
					t = tr("Clip %1").arg(cl.value("n").toInt());
				QString who = cl.value("by").toString();
				if (who.isEmpty() || cl.value("byId").toString() == "clip-cutter")
					who = tr("Booth");
				h->addWidget(twoLines(t,
						      BoothLists::hms(from) + " – " + BoothLists::hms(to) + " · " +
							      shortLen(lengthOf(cl)) + " · " + who,
						      row),
					     1);

				const QJsonObject j = latest.value(key);
				const QString st = j.value("state").toString();
				const QString out = j.value("output").toString();
				const QString jid = j.value("id").toString();
				QLabel *pl = nullptr;
				QPushButton *act = nullptr;
				if (j.isEmpty() || st == "cancelled") {
					pl = Kit::pill(tr("No video yet"), "grey", row);
					act = Kit::button(tr("Extract video using clip"), "p", row, "movie");
					connect(act, &QPushButton::clicked, this,
						[this, file, path, id, live] { makeVideo(file, path, id, !live); });
				} else if (st == "done") {
					if (j.value("sig").toString() != BoothLists::signature(cl)) {
						pl = Kit::pill(tr("Changed since the video"), "grey", row);
						act = Kit::button(tr("Extract again"), "p", row);
						connect(act, &QPushButton::clicked, this, [this, file, path, id, live] {
							makeVideo(file, path, id, !live);
						});
					} else {
						pl = Kit::pill(tr("Ready"), "ok", row);
						act = Kit::button(tr("Open"), "o", row, "play");
						connect(act, &QPushButton::clicked, this,
							[this, out] { openFile(out); });
					}
				} else if (st == "cutting" || st == "checking") {
					pl = Kit::pill(
						tr("Extracting %1%").arg(qRound(j.value("progress").toDouble() * 100)),
						"blue", row);
					makingPills[jid] = pl;
				} else if (st == "failed") {
					pl = Kit::pill(tr("Didn't work"), "red", row);
					pl->setToolTip(j.value("error").toString());
					act = Kit::button(tr("Try again"), "p", row);
					connect(act, &QPushButton::clicked, this, [this, jid] { engine->retry(jid); });
				} else if (st == "missing") {
					pl = Kit::pill(tr("Recording not found"), "red", row);
					act = Kit::button(tr("Find recording…"), "p", row);
					connect(act, &QPushButton::clicked, this, [this, j] { findRecording(j); });
				} else if (st == "paused") {
					pl = Kit::pill(tr("Paused"), "grey", row);
					act = Kit::button(tr("Resume"), "o", row);
					connect(act, &QPushButton::clicked, this,
						[this, jid] { engine->setPaused(jid, false); });
				} else if (j.value("when").toString() == "after") {
					pl = Kit::pill(tr("After the service"), "wait", row);
					act = Kit::button(tr("Start now"), "o", row);
					connect(act, &QPushButton::clicked, this,
						[this, jid] { engine->startNow(jid); });
				} else {
					pl = Kit::pill(tr("Waiting"), "grey", row);
				}
				h->addWidget(pl);
				if (act)
					h->addWidget(act);
				auto *more = Kit::kebab(row);
				connect(more, &QPushButton::clicked, this, [this, more, file, path, id, j, out, live] {
					QMenu m(this);
					m.addAction(tr("Edit clip…"), this,
						    [this, file, path, id] { editClip(file, path, id); });
					m.addAction(tr("Extract video using clip now"), this,
						    [this, file, path, id] { makeVideo(file, path, id, true); });
					if (live)
						m.addAction(tr("Extract it after the service"), this,
							    [this, file, path, id] {
								    makeVideo(file, path, id, false);
							    });
					if (!out.isEmpty() && QFileInfo::exists(out)) {
						m.addSeparator();
						m.addAction(tr("Open the video"), this, [this, out] { openFile(out); });
						m.addAction(tr("Show in folder"), this, [out] {
							QDesktopServices::openUrl(
								QUrl::fromLocalFile(QFileInfo(out).absolutePath()));
						});
					}
					if (!j.isEmpty()) {
						m.addSeparator();
						m.addAction(tr("Find recording…"), this,
							    [this, j] { findRecording(j); });
					}
					m.exec(more->mapToGlobal(QPoint(0, more->height())));
				});
				h->addWidget(more);
				cv->addWidget(row);
			}
		}
		servicesBox->addWidget(c);
	}
	if (servicesBox->count() == 0) {
		auto *c = Kit::card(nullptr);
		auto *v = new QVBoxLayout(c);
		v->setContentsMargins(20, 20, 20, 20);
		auto *l = Kit::label(tr("No booth lists yet. They appear when the controller's phone sends its clips."),
				     "sub13", c);
		l->setWordWrap(true);
		v->addWidget(l);
		servicesBox->addWidget(c);
	}
}

bool MainWindow::eventFilter(QObject *o, QEvent *e)
{
	if (e->type() == QEvent::MouseButtonPress || e->type() == QEvent::MouseButtonDblClick) {
		const QString fold = o->property("foldName").toString();
		if (!fold.isEmpty()) {
			if (e->type() == QEvent::MouseButtonPress) {
				open[fold] = !open.value(fold);
				QTimer::singleShot(0, this, &MainWindow::refreshServices);
			}
			return true;
		}
		const QString key = o->property("clipKey").toString();
		if (!key.isEmpty()) {
			if (e->type() == QEvent::MouseButtonDblClick) {
				const QString f = o->property("clipFile").toString(),
					      p = o->property("clipPath").toString(),
					      id = o->property("clipId").toString();
				QTimer::singleShot(0, this, [this, f, p, id] { editClip(f, p, id); });
				return true;
			}
			if (selectedClip != key) {
				/* the rows are lit in place: building the list again here put the second click of
				 * a double-click on a new row */
				selectedClip = key;
				for (QWidget *r : pages->widget(Services)->findChildren<QWidget *>()) {
					const QString k = r->property("clipKey").toString();
					if (k.isEmpty() || r->property("sel").toBool() == (k == selectedClip))
						continue;
					r->setProperty("sel", k == selectedClip);
					if (QLayout *l = r->layout()) {
						QMargins m = l->contentsMargins();
						m.setLeft(k == selectedClip ? 13 : 16);
						l->setContentsMargins(m);
					}
					r->style()->unpolish(r);
					r->style()->polish(r);
					r->update();
				}
			}
		}
	}
	return QMainWindow::eventFilter(o, e);
}

void MainWindow::makeVideo(const QString &file, const QString &path, const QString &clipId, bool now)
{
	BoothLists booth; /* fresh: the plugin may have changed the list */
	booth.resolve = [&](const QString &) {
		return engine->locate(path);
	};
	QJsonObject out;
	const QString err = booth.request(file, BoothActor{"clip-cutter", tr("The booth PC"), true}, clipId,
					  now ? "now" : "after", {}, &out);
	if (err == "unknown_recording")
		QMessageBox::warning(this, tr("Recording not found"),
				     tr("%1 isn't where OBS saved it. Extract the video, then use Find recording… in "
					"its ⋮.")
					     .arg(file));
	else if (!err.isEmpty())
		QMessageBox::warning(this, tr("Couldn't add the video"), err);
	engine->tick();
	refreshServices();
	refreshWaiting(true);
	refreshSide();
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
			auto *scroll = qobject_cast<QScrollArea *>(pages->widget(from));
			editorScroll = scroll ? scroll->verticalScrollBar()->value() : 0;
			editor = new ClipEditor(engine, file, path, v.toObject(), editorPage);
			editor->setWindowFlags(Qt::Widget);
			editor->setCrumbs(from == Made ? tr("Made videos") : tr("Services"), serviceName(file));
			editorPage->layout()->addWidget(editor);
			connect(editor, &ClipEditor::closing, this, [this, file](const QString &id, bool video) {
				QTimer::singleShot(0, this,
						   [this, file, id, video] { backFromEditor(file, id, video); });
			});
			editor->show();
			pages->setCurrentIndex(Editor);
			strip->hide();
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
	if (to == Services) {
		/* its service unfolded and the clip chosen, so its row (and its progress) can be seen */
		selectedClip = file + "|" + clipId;
		QDir dir(BoothFiles::lists());
		for (const QString &n : dir.entryList({"*.json"}, QDir::Files))
			if (BoothFiles::readJson(dir.filePath(n))
				    .value("file")
				    .toString(QFileInfo(n).completeBaseName()) == file)
				open[n] = true;
		servicesSignature.clear();
	}
	pages->setCurrentIndex(to);
	showPage(to);
	refreshWaiting(true);
	auto *scroll = qobject_cast<QScrollArea *>(pages->widget(to));
	if (!scroll)
		return;
	const int keep = to == editorFrom ? editorScroll : scroll->verticalScrollBar()->value();
	const QString key = file + "|" + clipId;
	QTimer::singleShot(0, this, [this, scroll, keep, key] {
		scroll->widget()->layout()->activate();
		scroll->verticalScrollBar()->setValue(keep);
		for (QWidget *w : scroll->widget()->findChildren<QWidget *>())
			if (w->property("clipKey").toString() == key) {
				scroll->ensureWidgetVisible(w, 0, 40);
				break;
			}
	});
}

void MainWindow::findRecording(const QJsonObject &j)
{
	const QJsonArray src = j.value("sources").toArray();
	if (src.isEmpty())
		return;
	const QString was = src[0].toObject().value("path").toString();
	const QString now = QFileDialog::getOpenFileName(
		this, tr("Where is %1 now?").arg(QFileInfo(was).fileName()), QFileInfo(was).absolutePath(),
		tr("Recordings (*.mkv *.mp4 *.mov *.flv *.ts *.m4v);;All files (*)"));
	if (!now.isEmpty()) {
		engine->setMoved(was, now);
		engine->retry(j.value("id").toString());
	}
}

void MainWindow::videoReady(const QJsonObject &job)
{
	if (QSystemTrayIcon::supportsMessages() && job.value("kind").toString() != "piece")
		tray.showMessage(tr("Video ready"), QFileInfo(job.value("output").toString()).fileName(), appIcon(),
				 6000);
	servicesSignature.clear();
	if (pages->currentIndex() == Services)
		refreshServices();
	else if (pages->currentIndex() == Made)
		refreshMade();
}

/* ---------------- waiting list ---------------- */

QWidget *MainWindow::buildWaiting()
{
	return scrollPage(waitingBox, tr("Waiting list"));
}

void MainWindow::refreshWaiting(bool force)
{
	shown = engine->jobs();
	QJsonObject now;
	QList<QJsonObject> next;
	for (const QJsonValue &v : shown) {
		const QJsonObject j = v.toObject();
		const QString st = j.value("state").toString();
		if (st == "cutting" || st == "checking") {
			if (now.isEmpty())
				now = j;
		} else if (st != "done" && st != "cancelled") {
			next << j;
		}
	}
	/* time left from how fast it went since it was first seen */
	QString left;
	if (!now.isEmpty()) {
		const QString id = now.value("id").toString();
		const double p = now.value("progress").toDouble();
		const qint64 t = QDateTime::currentMSecsSinceEpoch();
		if (!progressSeen.contains(id))
			progressSeen[id] = {t, p};
		const auto seen = progressSeen.value(id);
		if (p > seen.second + 0.02) {
			const double rate = (p - seen.second) / double(t - seen.first);
			const int secs = int((1.0 - p) / rate / 1000.0);
			left = secs < 60 ? tr("about %1 s left").arg(std::max(5, (secs + 4) / 5 * 5))
					 : tr("about %1 min left").arg((secs + 30) / 60);
		}
	}
	QStringList sig;
	sig << now.value("id").toString();
	for (const QJsonObject &j : next)
		sig << j.value("id").toString() + j.value("state").toString() + j.value("when").toString();
	const QString signature = sig.join('/');

	auto nowLine = [&] {
		QStringList parts{serviceName(now.value("file").toString()), shortLen(jobLength(now))};
		const QString enc = now.value("encoder").toString(engine->usedEncoder());
		if (onGpu(enc))
			parts << tr("on the graphics card");
		else if (!enc.isEmpty() && enc != "copy")
			parts << tr("on the processor");
		if (!left.isEmpty())
			parts << left;
		return parts.join(" · ");
	};
	if (!force && signature == waitingSignature) {
		if (nowBar)
			nowBar->setValue(now.value("progress").toDouble());
		if (nowSub)
			nowSub->setText(nowLine());
		return;
	}
	waitingSignature = signature;
	const PlaceKeeper place(waitingBox);
	Kit::clear(waitingBox);
	nowBar = nullptr;
	nowSub = nullptr;

	if (!now.isEmpty()) {
		auto *c = Kit::card(nullptr);
		auto *h = new QHBoxLayout(c);
		h->setContentsMargins(16, 16, 16, 16);
		h->setSpacing(16);
		h->addWidget(thumb(160, 90, 28, c));
		auto *mid = new QVBoxLayout;
		mid->setSpacing(4);
		mid->addWidget(Kit::label(tr("MAKING NOW"), "over", c));
		nowTitle = Kit::label(clipName(now), "b18", c);
		mid->addWidget(nowTitle);
		nowSub = Kit::label(nowLine(), "sub13", c);
		mid->addWidget(nowSub);
		nowBar = new Kit::Progress(c);
		nowBar->setValue(now.value("progress").toDouble());
		mid->addSpacing(4);
		mid->addWidget(nowBar);
		h->addLayout(mid, 1);
		auto *pause = Kit::button(tr("Pause"), "o", c, "pause");
		const QString id = now.value("id").toString();
		connect(pause, &QPushButton::clicked, this, [this, id] { engine->setPaused(id, true); });
		h->addWidget(pause);
		waitingBox->addWidget(c);
	}

	auto *c = Kit::card(nullptr);
	auto *cv = new QVBoxLayout(c);
	cv->setContentsMargins(0, 0, 0, 0);
	cv->setSpacing(0);
	auto *head = Kit::cardHead(c, next.isEmpty());
	auto *hh = new QHBoxLayout(head);
	hh->setContentsMargins(16, 12, 16, 12);
	hh->setSpacing(12);
	hh->addWidget(Kit::label(tr("Next"), "b15", head));
	hh->addWidget(Kit::label(next.isEmpty() ? tr("nothing waiting") : tr("in this order"), "sub13", head), 1);
	cv->addWidget(head);
	QStringList order, visible;
	for (const QJsonValue &v : shown)
		order << v.toObject().value("id").toString();
	for (const QJsonObject &n : next)
		visible << n.value("id").toString();
	for (int i = 0; i < next.size(); i++) {
		const QJsonObject j = next[i];
		const QString id = j.value("id").toString(), st = j.value("state").toString();
		auto *row = Kit::cardRow(c);
		row->setProperty("placeKey", id);
		if (i == next.size() - 1)
			row->setProperty("last", true);
		auto *h = rowLayout(row, 14);
		h->setSpacing(12);
		h->addWidget(new DragHandle(row, [this, id, visible, order](int rows) {
			/* moved among the rows shown: the same move in the whole list */
			const int at = int(visible.indexOf(id));
			const int to = std::clamp(at + rows, 0, int(visible.size()) - 1);
			if (to != at)
				engine->moveJob(id, int(order.indexOf(visible[to]) - order.indexOf(id)));
		}));
		QString sub;
		if (st == "missing")
			sub = tr("The recording was moved");
		else if (st == "failed")
			sub = j.value("error").toString().left(90);
		else {
			sub = shortLen(jobLength(j));
			const QString by = j.value("by").toString();
			sub += " · " + (by.isEmpty() || j.value("byId").toString() == "clip-cutter"
						? tr("Booth")
						: tr("asked by %1").arg(by));
		}
		h->addWidget(twoLines(clipName(j), sub, row), 1);
		QLabel *pl = nullptr;
		QPushButton *act = nullptr;
		if (st == "missing") {
			pl = Kit::pill(tr("Recording not found"), "red", row);
			act = Kit::button(tr("Find recording…"), "p", row);
			connect(act, &QPushButton::clicked, this, [this, j] { findRecording(j); });
		} else if (st == "failed") {
			pl = Kit::pill(tr("Didn't work"), "red", row);
			act = Kit::button(tr("Try again"), "p", row);
			connect(act, &QPushButton::clicked, this, [this, id] { engine->retry(id); });
		} else if (st == "paused") {
			pl = Kit::pill(tr("Paused"), "grey", row);
			act = Kit::button(tr("Resume"), "o", row);
			connect(act, &QPushButton::clicked, this, [this, id] { engine->setPaused(id, false); });
		} else if (j.value("when").toString() == "after") {
			pl = Kit::pill(tr("After the service"), "wait", row);
			act = Kit::button(tr("Start now"), "o", row);
			connect(act, &QPushButton::clicked, this, [this, id] { engine->startNow(id); });
		} else {
			pl = Kit::pill(tr("Next"), "grey", row);
		}
		h->addWidget(pl);
		if (act)
			h->addWidget(act);
		auto *more = Kit::kebab(row);
		const int n = int(next.size());
		connect(more, &QPushButton::clicked, this, [this, more, id, st, j, i, n] {
			QMenu m(this);
			if (i > 0)
				m.addAction(tr("Move up"), this, [this, id] { engine->moveJob(id, -1); });
			if (i < n - 1)
				m.addAction(tr("Move down"), this, [this, id] { engine->moveJob(id, 1); });
			if (st != "missing" && st != "failed")
				m.addAction(st == "paused" ? tr("Resume") : tr("Pause"), this,
					    [this, id, st] { engine->setPaused(id, st != "paused"); });
			m.addAction(tr("Find recording…"), this, [this, j] { findRecording(j); });
			m.addSeparator();
			m.addAction(tr("Cancel this video…"), this, [this, id, j] {
				if (QMessageBox::question(
					    this, tr("Cancel this video?"),
					    tr("“%1” won't be made. You can ask for it again.").arg(clipName(j))) ==
				    QMessageBox::Yes)
					engine->cancel(id);
			});
			m.exec(more->mapToGlobal(QPoint(0, more->height())));
		});
		h->addWidget(more);
		cv->addWidget(row);
	}
	waitingBox->addWidget(c);
}

/* ---------------- made videos ---------------- */

QWidget *MainWindow::buildMade()
{
	return scrollPage(madeBox, tr("Made videos"));
}

void MainWindow::refreshMade()
{
	const PlaceKeeper place(madeBox);
	Kit::clear(madeBox);
	QList<QJsonObject> done;
	for (const QJsonValue &v : engine->jobs()) {
		const QJsonObject j = v.toObject();
		const QString kind = j.value("kind").toString();
		if (j.value("state").toString() != "done" || kind == "phone" || kind == "piece")
			continue;
		if (!QFileInfo::exists(j.value("output").toString()))
			continue;
		done << j;
	}
	std::sort(done.begin(), done.end(), [](const QJsonObject &a, const QJsonObject &b) {
		return QFileInfo(a.value("output").toString()).lastModified() >
		       QFileInfo(b.value("output").toString()).lastModified();
	});
	QStringList files;
	QHash<QString, QList<QJsonObject>> byFile;
	for (const QJsonObject &j : done) {
		const QString f = j.value("file").toString();
		if (!byFile.contains(f))
			files << f;
		byFile[f] << j;
	}
	for (const QString &f : files) {
		const QList<QJsonObject> vids = byFile.value(f);
		auto *c = Kit::card(nullptr);
		auto *cv = new QVBoxLayout(c);
		cv->setContentsMargins(0, 0, 0, 0);
		cv->setSpacing(0);
		auto *head = Kit::cardHead(c);
		auto *hh = new QHBoxLayout(head);
		hh->setContentsMargins(16, 12, 16, 12);
		hh->setSpacing(12);
		hh->addWidget(Kit::label(serviceName(f), "b15", head));
		hh->addWidget(Kit::label(vids.size() == 1 ? tr("1 video") : tr("%1 videos").arg(vids.size()), "sub13",
					 head),
			      1);
		cv->addWidget(head);
		for (int i = 0; i < vids.size(); i++) {
			const QJsonObject j = vids[i];
			const QFileInfo fi(j.value("output").toString());
			auto *row = Kit::cardRow(c);
			if (i == vids.size() - 1)
				row->setProperty("last", true);
			auto *h = rowLayout(row);
			h->addWidget(thumb(64, 36, 18, row));
			h->addWidget(twoLines(clipName(j),
					      tr("made %1").arg(QLocale().toString(fi.lastModified(), "d MMM HH:mm")) +
						      " · " + shortLen(jobLength(j)) + " · " + bytes(fi.size()),
					      row),
				     1);
			auto *openB = Kit::button(tr("Open"), "o", row, "play");
			const QString p = fi.absoluteFilePath();
			connect(openB, &QPushButton::clicked, this, [this, p] { openFile(p); });
			h->addWidget(openB);
			const QString vf = j.value("file").toString(), vid = j.value("clipId").toString(),
				      vpath = j.value("sources").toArray().at(0).toObject().value("path").toString();
			row->setProperty("clipKey", vf + "|" + vid);
			auto *more = Kit::kebab(row);
			connect(more, &QPushButton::clicked, this, [this, more, p, vf, vid, vpath] {
				QMenu m(this);
				if (!vid.isEmpty())
					m.addAction(tr("Edit clip…"), this,
						    [this, vf, vid, vpath] { editClip(vf, vpath, vid, Made); });
				m.addAction(tr("Show in folder"), this, [p] {
					QDesktopServices::openUrl(QUrl::fromLocalFile(QFileInfo(p).absolutePath()));
				});
				m.exec(more->mapToGlobal(QPoint(0, more->height())));
			});
			h->addWidget(more);
			cv->addWidget(row);
		}
		madeBox->addWidget(c);
	}
	if (done.isEmpty()) {
		auto *c = Kit::card(nullptr);
		auto *v = new QVBoxLayout(c);
		v->setContentsMargins(20, 20, 20, 20);
		v->addWidget(Kit::label(tr("No videos yet. They appear here once they're made."), "sub13", c));
		madeBox->addWidget(c);
	}
}

/* ---------------- settings ---------------- */

/* after a switch between light and dark: the style sheet already changed; the pages build their
 * rows again so the icons and tiles drawn in colour change too */
void MainWindow::retheme()
{
	Kit::darkTitleBar(this);
	servicesSignature.clear();
	refreshServices();
	refreshWaiting(true);
	refreshMade();
	refreshTop();
	refreshSide();
	users->refresh(true);
	for (QWidget *w : findChildren<QWidget *>())
		w->update();
}

QWidget *MainWindow::buildSettings()
{
	QVBoxLayout *body = nullptr;
	QWidget *page = scrollPage(body, tr("Settings"));
	auto section = [&](const QString &title) {
		auto *c = Kit::card(nullptr);
		auto *v = new QVBoxLayout(c);
		v->setContentsMargins(0, 0, 0, 0);
		v->setSpacing(0);
		auto *head = Kit::cardHead(c);
		auto *hh = new QHBoxLayout(head);
		hh->setContentsMargins(16, 11, 16, 11);
		hh->addWidget(Kit::label(title, "b15", head));
		v->addWidget(head);
		body->addWidget(c);
		return c;
	};
	auto row = [&](QFrame *c, const QString &title, QLabel *&sub, QWidget *right) {
		auto *r = Kit::cardRow(c);
		auto *h = rowLayout(r);
		h->setContentsMargins(16, 10, 16, 10); // the mock-up's settings row: 14 px title, 12 px line under it
		auto *w = new QWidget(r);
		auto *v = new QVBoxLayout(w);
		v->setContentsMargins(0, 0, 0, 0);
		v->setSpacing(1);
		v->addWidget(Kit::label(title, "b14", w));
		sub = Kit::label(QString(), "sub", w);
		sub->setWordWrap(true);
		v->addWidget(sub);
		h->addWidget(w, 1);
		if (right)
			h->addWidget(right);
		static_cast<QVBoxLayout *>(c->layout())->addWidget(r);
		return r;
	};
	auto toggle = [&](Kit::Toggle *&t) {
		t = new Kit::Toggle(nullptr);
		connect(t, &QAbstractButton::toggled, this, &MainWindow::saveSettings);
		return t;
	};
	auto lastRow = [](QFrame *c) {
		const auto rows = c->findChildren<QFrame *>("cardRow");
		if (!rows.isEmpty())
			rows.last()->setProperty("last", true);
	};

	QFrame *look = section(tr("Appearance"));
	QLabel *lookSub = nullptr;
	auto *lookButton = Kit::button(tr("Change"), "o", nullptr);
	row(look, tr("Light or dark"), lookSub, lookButton);
	auto showLook = [lookSub] {
		const Kit::Theme t = Kit::savedTheme();
		lookSub->setText(t == Kit::Theme::Light  ? tr("Light")
				 : t == Kit::Theme::Dark ? tr("Dark")
							 : (Kit::isLight() ? tr("Same as Windows · light now")
									   : tr("Same as Windows · dark now")));
	};
	showLook();
	connect(lookButton, &QPushButton::clicked, this, [this, lookButton, showLook] {
		QMenu m(this);
		const Kit::Theme now = Kit::savedTheme();
		auto add = [&](const QString &text, Kit::Theme t) {
			auto *a = m.addAction(text);
			a->setCheckable(true);
			a->setChecked(now == t);
			a->setData(int(t));
		};
		add(tr("Same as Windows"), Kit::Theme::System);
		add(tr("Light"), Kit::Theme::Light);
		add(tr("Dark"), Kit::Theme::Dark);
		QAction *a = m.exec(lookButton->mapToGlobal(QPoint(0, lookButton->height())));
		if (!a)
			return;
		Kit::saveTheme(Kit::Theme(a->data().toInt()));
		Kit::applySavedTheme();
		showLook();
		retheme();
	});
	lastRow(look);

	QFrame *making = section(tr("Extracting videos"));
	row(making, tr("Use the graphics card when it can"), gpuSub, toggle(gpu));
	QLabel *fallbackSub = nullptr;
	row(making, tr("If the graphics card can't"), fallbackSub, Kit::pill(tr("Automatic"), "ok", nullptr));
	fallbackSub->setText(tr("Use the processor instead, without asking"));
	QLabel *streamSub = nullptr;
	row(making, tr("While OBS streams"), streamSub, toggle(pauseStreaming));
	streamSub->setText(tr("Wait, so the stream keeps full power"));
	auto *quality = Kit::button(tr("Change"), "o", nullptr);
	row(making, tr("Quality"), qualitySub, quality);
	connect(quality, &QPushButton::clicked, this, [this, quality] {
		QMenu m(this);
		auto *exact = m.addAction(tr("Same as the OBS recording · starts on the exact frame"));
		auto *fast = m.addAction(tr("Fast copy · may start up to a few seconds early"));
		exact->setCheckable(true);
		fast->setCheckable(true);
		exact->setChecked(engine->settings.exact);
		fast->setChecked(!engine->settings.exact);
		QAction *a = m.exec(quality->mapToGlobal(QPoint(0, quality->height())));
		if (a) {
			engine->settings.exact = a == exact;
			saveSettings();
		}
	});
	auto *margin = Kit::button(tr("Change"), "o", nullptr);
	row(making, tr("Extra time before and after"), marginSub, margin);
	connect(margin, &QPushButton::clicked, this, [this, margin] {
		QMenu m(this);
		for (double s : {0.0, 0.5, 1.0, 2.0, 3.0, 5.0}) {
			auto *a = m.addAction(s == 0 ? tr("None") : tr("%1 s").arg(QLocale().toString(s)));
			a->setCheckable(true);
			a->setChecked(qFuzzyCompare(engine->settings.marginSec + 1, s + 1));
			a->setData(s);
		}
		QAction *a = m.exec(margin->mapToGlobal(QPoint(0, margin->height())));
		if (a) {
			engine->settings.marginSec = a->data().toDouble();
			saveSettings();
		}
	});
	QLabel *lowSub = nullptr;
	row(making, tr("Let OBS go first"), lowSub, toggle(lowPriority));
	lowSub->setText(tr("Videos are made at low priority, so OBS never waits"));
	QLabel *awakeSub = nullptr;
	row(making, tr("Keep the PC awake while extracting videos"), awakeSub, toggle(awake));
	awakeSub->setText(tr("So a long list finishes"));
	lastRow(making);

	QFrame *files = section(tr("Files"));
	auto *change = Kit::button(tr("Change"), "o", nullptr, "folder");
	row(files, tr("Save videos to"), folderSub, change);
	connect(change, &QPushButton::clicked, this, [this] {
		const QString d =
			QFileDialog::getExistingDirectory(this, tr("Save videos in"), engine->settings.videosDir());
		if (!d.isEmpty()) {
			engine->settings.outputDir = d;
			saveSettings();
		}
	});
	/* when this app starts: with Windows, when OBS starts (the plugin starts it), or only by hand */
	auto *startButton = Kit::button(tr("Change"), "o", nullptr);
	row(files, tr("Start OBS Director"), startSub, startButton);
	connect(startButton, &QPushButton::clicked, this, [this, startButton] {
		QMenu m(this);
		const QList<QPair<QString, QString>> choices{{"windows",
							      tr("When Windows starts · quietly in the taskbar")},
							     {"obs", tr("When OBS starts · quietly in the taskbar")},
							     {"manual", tr("Only when I open it")}};
		for (const auto &[key, label] : choices) {
			QAction *a = m.addAction(label);
			a->setCheckable(true);
			a->setChecked(engine->settings.startWhen == key);
			a->setData(key);
		}
		QAction *a = m.exec(startButton->mapToGlobal(QPoint(0, startButton->height())));
		if (a) {
			engine->settings.startWhen = a->data().toString();
			saveSettings();
		}
	});
	/* a backup a day of the settings, allowed devices, PIN and lists, outside the booth folder */
	auto *backupButton = Kit::button(tr("Backups"), "o", nullptr, "backup");
	row(files, tr("Back up settings and devices"), backupSub, backupButton);
	connect(backupButton, &QPushButton::clicked, this, [this, backupButton] {
		QMenu m(this);
		QAction *now = m.addAction(tr("Back up now"));
		QAction *restore = m.addAction(tr("Restore from a backup…"));
		m.addSeparator();
		QAction *folder = m.addAction(tr("Keep backups in another folder…"));
		QAction *open = m.addAction(tr("Open the backups folder"));
		QAction *a = m.exec(backupButton->mapToGlobal(QPoint(0, backupButton->height())));
		CutterSettings &s = engine->settings;
		if (a == now) {
			QString why;
			if (BoothBackup::make(s.backupsDir(), &why).isEmpty()) {
				QMessageBox::warning(this, tr("Couldn't back up"), why);
				return;
			}
			s.lastBackup = QDateTime::currentMSecsSinceEpoch();
			saveSettings();
		} else if (a == restore) {
			const QString file = QFileDialog::getOpenFileName(this, tr("Restore from a backup"),
									  s.backupsDir(),
									  tr("OBS Director backups (*.obsdbackup)"));
			if (!file.isEmpty())
				restoreBackup(file);
		} else if (a == folder) {
			const QString d =
				QFileDialog::getExistingDirectory(this, tr("Keep backups in"), s.backupsDir());
			if (!d.isEmpty()) {
				s.backupDir = d;
				s.lastBackup = 0; /* a first one there on the next look */
				saveSettings();
			}
		} else if (a == open) {
			QDir().mkpath(s.backupsDir());
			QDesktopServices::openUrl(QUrl::fromLocalFile(s.backupsDir()));
		}
	});
	QLabel *offSub = nullptr;
	row(files, tr("Shut down the PC when every video is done"), offSub, toggle(shutdown));
	offSub->setText(tr("With a minute's warning"));
	QLabel *sharedSub = nullptr;
	auto *shared = Kit::button(tr("Open"), "o", nullptr, "folder");
	connect(shared, &QPushButton::clicked, this,
		[] { QDesktopServices::openUrl(QUrl::fromLocalFile(BoothFiles::root())); });
	row(files, tr("Shared with OBS"), sharedSub, shared);
	sharedSub->setText(QDir::toNativeSeparators(BoothFiles::root()));
	lastRow(files);

	/* OBS, and updating OBS Director (the plugin and this app) from here */
	QFrame *obsCard = section(tr("OBS and updates"));
	auto *obsButton = Kit::button(tr("Open OBS"), "o", nullptr, "play");
	connect(obsButton, &QPushButton::clicked, this, [this] {
		if (!ObsLauncher::open())
			QMessageBox::information(
				this, tr("OBS Director"),
				tr("OBS Studio isn't installed on this PC, or Windows didn't start it."));
	});
	row(obsCard, tr("OBS Studio"), obsSettingSub, obsButton);
	pcUpdate = new PcUpdate(this);
	QLabel *updateSub = nullptr;
	auto *updateButton = Kit::button(tr("Check now"), "o", nullptr);
	row(obsCard, tr("OBS Director plugin and app"), updateSub, updateButton);
	auto showUpdate = [this, updateSub, updateButton] {
		updateSub->setText(pcUpdate->status());
		updateButton->setText(pcUpdate->available() ? tr("Update") : tr("Check now"));
		updateButton->setProperty("k", pcUpdate->available() ? "p" : "o");
		updateButton->style()->polish(updateButton);
		updateButton->setEnabled(!pcUpdate->busy());
	};
	showUpdate();
	connect(pcUpdate, &PcUpdate::changed, this, showUpdate);
	connect(pcUpdate, &PcUpdate::tell, this,
		[this](const QString &t) { QMessageBox::information(this, tr("OBS Director"), t); });
	/* the installer replaces this app too: close it, and OBS starts it again */
	connect(pcUpdate, &PcUpdate::installing, this, [] { QTimer::singleShot(500, qApp, &QCoreApplication::quit); });
	connect(updateButton, &QPushButton::clicked, this, [this] {
		if (pcUpdate->available())
			pcUpdate->install(engine->obsRunning());
		else
			pcUpdate->check();
	});
	lastRow(obsCard);
	QTimer::singleShot(3000, pcUpdate, &PcUpdate::check);

	loadSettings();
	return page;
}

void MainWindow::loadSettings()
{
	const CutterSettings &s = engine->settings;
	for (Kit::Toggle *t : {gpu, pauseStreaming, lowPriority, awake, shutdown})
		t->blockSignals(true);
	gpu->setChecked(s.useGpu);
	pauseStreaming->setChecked(s.pauseWhileStreaming);
	lowPriority->setChecked(s.lowPriority);
	awake->setChecked(s.keepAwake);
	shutdown->setChecked(s.shutdownWhenDone);
	for (Kit::Toggle *t : {gpu, pauseStreaming, lowPriority, awake, shutdown})
		t->blockSignals(false);
#ifndef Q_OS_WIN
	shutdown->setEnabled(false);
#endif
	startSub->setText(s.startWhen == "windows" ? tr("When Windows starts · quietly in the taskbar")
			  : s.startWhen == "obs"   ? tr("When OBS starts · quietly in the taskbar")
						   : tr("Only when you open it, or when OBS needs a video made"));
	const QString enc = engine->usedEncoder();
	const QString card = gpuName();
	if (!s.useGpu)
		gpuSub->setText(tr("Off · the processor extracts the videos"));
	else if (enc.isEmpty())
		gpuSub->setText(card.isEmpty() ? tr("Checked when the first video is made")
					       : tr("%1 · checked when the first video is made").arg(card));
	else if (onGpu(enc))
		gpuSub->setText(tr("%1 found · much faster than the processor")
					.arg(!card.isEmpty()         ? card
					     : enc.contains("nvenc") ? tr("An NVIDIA graphics card")
					     : enc.contains("qsv")   ? tr("Intel graphics")
								     : tr("An AMD graphics card")));
	else
		gpuSub->setText(tr("No graphics card that can extract videos was found · the processor does it"));
	qualitySub->setText(s.exact ? tr("Same as the OBS recording") : tr("Fast copy · may start a little early"));
	marginSub->setText(s.marginSec <= 0
				   ? tr("None")
				   : tr("%1 s before and after each clip").arg(QLocale().toString(s.marginSec)));
	folderSub->setText(QDir::toNativeSeparators(s.videosDir()));
	const QString where = QDir::toNativeSeparators(s.backupsDir());
	backupSub->setText(
		s.lastBackup <= 0 ? tr("Every day, to %1").arg(where)
				  : tr("Every day, to %1 · last one %2")
					    .arg(where, QLocale().toString(QDateTime::fromMSecsSinceEpoch(s.lastBackup),
									   QLocale::ShortFormat)));
}

void MainWindow::restoreBackup(const QString &file)
{
	auto *box = new QMessageBox(this);
	box->setAttribute(Qt::WA_DeleteOnClose);
	box->setWindowTitle(tr("Restore from a backup"));
	box->setText(tr("Put back the settings in this backup?"));
	box->setInformativeText(
		tr("The settings, allowed phones and browsers, PIN, users and their lists, and the videos waiting to be "
		   "made come back as they were in %1. The videos themselves aren't in a backup. OBS Director restarts "
		   "to use them; restart OBS too.")
			.arg(QFileInfo(file).completeBaseName()));
	QPushButton *go = box->addButton(tr("Restore"), QMessageBox::AcceptRole);
	box->addButton(tr("Cancel"), QMessageBox::RejectRole);
	Kit::dressBox(box, "backup", Kit::okBg, Kit::ok, go);
	connect(box, &QMessageBox::buttonClicked, this, [this, box, go, file](QAbstractButton *b) {
		if (b != go)
			return;
		QString why;
		if (!BoothBackup::restore(file, &why)) {
			QMessageBox::warning(this, tr("Couldn't restore"), why);
			return;
		}
		/* start afresh on what came back */
		QProcess::startDetached(QApplication::applicationFilePath(), {});
		quitting = true;
		qApp->quit();
	});
	box->open();
}

void MainWindow::saveSettings()
{
	CutterSettings &s = engine->settings;
	s.useGpu = gpu->isChecked();
	s.pauseWhileStreaming = pauseStreaming->isChecked();
	s.lowPriority = lowPriority->isChecked();
	s.keepAwake = awake->isChecked();
	s.startWithWindows = s.startWhen == "windows";
	s.shutdownWhenDone = shutdown->isChecked();
	s.save();
	applyRunKey(s.startWithWindows);
	loadSettings();
	refreshSide();
}

/* ---------------- things the booth must answer ---------------- */

void MainWindow::readInbox()
{
	/* the plugin drops a note here when someone asks to connect or sends a clip list */
	QDir dir(QDir(BoothFiles::root()).filePath("inbox"));
	if (!dir.exists())
		return;
	const qint64 now = QDateTime::currentMSecsSinceEpoch();
	for (const QString &name : dir.entryList({"*.json"}, QDir::Files, QDir::Time | QDir::Reversed)) {
		const QJsonObject n = BoothFiles::readJson(dir.filePath(name));
		QFile::remove(dir.filePath(name));
		const QString kind = n.value("kind").toString(), id = n.value("id").toString();
		const QString who = n.value("name").toString(tr("A phone"));
		if (id.isEmpty() || now - n.value("at").toInteger() > 10 * 60 * 1000)
			continue; /* from long ago (the PC app wasn't running): the Users page has it */
		if (kind == "connect") {
			Notice::show("connect:" + id, "person", tr("“%1” wants to connect").arg(who),
				     tr("It will be able to listen to the service."),
				     {{tr("Allow"), [id] { UsersPage::act("allow", id); }, true},
				      {tr("Deny"), [id] { UsersPage::act("deny", id); }, false}},
				     120000);
		} else if (kind == "list") {
			const int c = n.value("clips").toInt();
			const QString from = serviceName(n.value("file").toString());
			Notice::show("list:" + id, "list", tr("%1 sent a clip list").arg(who),
				     c == 1 ? tr("1 clip from %1").arg(from) : tr("%1 clips from %2").arg(c).arg(from),
				     {{tr("Look at it"),
				       [this, id] {
					       showFront();
					       showPage(Users);
					       users->openPerson(id);
				       },
				       true},
				      {tr("Later"), nullptr, false}},
				     30000);
		}
	}
}

void MainWindow::usersChanged()
{
	/* a phone that was answered in OBS (or gave up) no longer needs its notice */
	QSet<QString> waitingIds;
	for (const QJsonValue &v : users->users().value("waiting").toArray())
		waitingIds.insert(v.toObject().value("id").toString());
	for (const QJsonValue &v : users->users().value("devices").toArray())
		if (!waitingIds.contains(v.toObject().value("id").toString()))
			Notice::dismiss("connect:" + v.toObject().value("id").toString());
	for (const QJsonValue &v : users->users().value("denied").toArray())
		Notice::dismiss("connect:" + v.toObject().value("id").toString());
	updateBadge();
}

void MainWindow::updateUse()
{
	const PcUse u = stats->sample(engine->settings.videosDir());
	auto pct = [](double v) {
		return v < 0 ? QStringLiteral("–") : QStringLiteral("%1%").arg(qRound(v));
	};
	auto mem = [](qint64 b) {
		return b < 0 ? QStringLiteral("–") : bytes(b);
	};
	auto use = [&](const ProcessUse &p, bool making) {
		QString g = tr("graphics %1").arg(pct(p.gpu));
		if (making)
			g += " " + tr("(extracting a video)");
		return tr("processor %1").arg(pct(p.cpu)) + " · " + g + " · " + tr("memory %1").arg(mem(p.memory));
	};
	obsDot->setProperty("off", !u.obs.running);
	obsDot->style()->unpolish(obsDot);
	obsDot->style()->polish(obsDot);
	obsName->setProperty("r", u.obs.running ? "g" : "");
	obsName->style()->unpolish(obsName);
	obsName->style()->polish(obsName);
	obsUse->setText(u.obs.running ? use(u.obs, false) : tr("not open"));
	appUse->setText(use(u.app, engine->busy()));
	diskUse->setText(u.diskFree < 0 ? QString() : tr("Disk %1 free").arg(bytes(u.diskFree)));
	const bool low = u.diskFree >= 0 && u.diskFree < 5LL * 1024 * 1024 * 1024;
	diskUse->setStyleSheet(low ? QString("color:%1;font-weight:600").arg(Kit::rec.name()) : QString());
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
	tray.setToolTip(n == 1  ? tr("OBS Director: 1 thing to answer")
			: n > 1 ? tr("OBS Director: %1 things to answer").arg(n)
				: tr("OBS Director: %1").arg(engine->line()));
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
