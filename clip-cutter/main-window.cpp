/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "main-window.hpp"
#include "editor.hpp"
#include "notify.hpp"
#include "sys-stats.hpp"
#include "users-page.hpp"

#include "booth-lists.hpp"

#include <QApplication>
#include <QCheckBox>
#include <QCloseEvent>
#include <QComboBox>
#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QDoubleSpinBox>
#include <QFileDialog>
#include <QFile>
#include <QFileInfo>
#include <QFormLayout>
#include <QHBoxLayout>
#include <QHeaderView>
#include <QLabel>
#include <QLineEdit>
#include <QListWidget>
#include <QMenu>
#include <QMessageBox>
#include <QPainter>
#include <QPainterPath>
#include <QProcess>
#include <QPushButton>
#include <QLocale>
#include <QSet>
#include <QSettings>
#include <QStackedWidget>
#include <QStatusBar>
#include <QStyle>
#include <QTableWidget>
#include <QTimer>
#include <QTreeWidget>
#include <QUrl>
#include <QVBoxLayout>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <shobjidl.h>
#endif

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

QString words(const QJsonObject &j)
{
	const QString st = j.value("state").toString();
	if (st == "cutting") {
		QString w = MainWindow::tr("Making %1%").arg(qRound(j.value("progress").toDouble() * 100));
		const QString enc = j.value("encoder").toString();
		if (enc.contains("nvenc") || enc.contains("qsv") || enc.contains("amf"))
			w += MainWindow::tr(" · on the graphics card");
		else if (!enc.isEmpty() && enc != "copy")
			w += MainWindow::tr(" · on the processor");
		return w;
	}
	if (st == "checking")
		return MainWindow::tr("Checking");
	if (st == "done")
		return MainWindow::tr("Ready");
	if (st == "failed")
		return MainWindow::tr("Didn't work");
	if (st == "missing")
		return MainWindow::tr("Recording not found");
	if (st == "paused")
		return MainWindow::tr("Paused");
	if (st == "cancelled")
		return MainWindow::tr("Cancelled");
	return j.value("when").toString() == "after" ? MainWindow::tr("After the service") : MainWindow::tr("Waiting");
}

QTableWidgetItem *cell(const QString &text, const QString &tip = {})
{
	auto *i = new QTableWidgetItem(text);
	i->setFlags(Qt::ItemIsSelectable | Qt::ItemIsEnabled);
	if (!tip.isEmpty())
		i->setToolTip(tip);
	return i;
}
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

MainWindow::MainWindow(CutterEngine *e, QWidget *parent) : QMainWindow(parent), engine(e)
{
	setWindowTitle(tr("OBS Director"));
	setWindowIcon(appIcon());
	resize(1040, 620);

	auto *central = new QWidget(this);
	auto *h = new QHBoxLayout(central);
	h->setContentsMargins(0, 0, 0, 0);
	h->setSpacing(0);
	side = new QListWidget(central);
	side->setFrameShape(QFrame::NoFrame);
	side->setIconSize(QSize(20, 20));
	side->setFixedWidth(190);
	side->setSpacing(2);
	side->setStyleSheet(
		"QListWidget{background:palette(window);padding:10px 8px}"
		"QListWidget::item{padding:9px 10px;border-radius:18px}"
		"QListWidget::item:selected{background:palette(highlight);color:palette(highlighted-text)}");
	const QList<QPair<QString, QStyle::StandardPixmap>> items = {
		{tr("Services"), QStyle::SP_DirIcon},
		{tr("Waiting list"), QStyle::SP_BrowserReload},
		{tr("Made videos"), QStyle::SP_MediaPlay},
		{tr("Users"), QStyle::SP_DirHomeIcon},
		{tr("Settings"), QStyle::SP_FileDialogDetailedView},
	};
	for (const auto &it : items)
		new QListWidgetItem(style()->standardIcon(it.second), it.first, side);
	h->addWidget(side);

	auto *right = new QWidget(central);
	auto *v = new QVBoxLayout(right);
	v->setContentsMargins(14, 10, 14, 6);
	line = new QLabel(right);
	line->setWordWrap(true);
	QFont f = line->font();
	f.setPointSizeF(f.pointSizeF() * 1.15);
	line->setFont(f);
	v->addWidget(line);
	pages = new QStackedWidget(right);
	users = new UsersPage(right);
	pages->addWidget(buildLibrary());
	pages->addWidget(buildWaiting());
	pages->addWidget(buildMade());
	pages->addWidget(users);
	pages->addWidget(buildSettings());
	v->addWidget(pages, 1);
	h->addWidget(right, 1);
	setCentralWidget(central);
	connect(side, &QListWidget::currentRowChanged, this, &MainWindow::showPage);
	connect(users, &UsersPage::changed, this, &MainWindow::usersChanged);

	/* what OBS and this app use of the PC, along the bottom */
	obsUse = new QLabel(this);
	appUse = new QLabel(this);
	diskUse = new QLabel(this);
	for (QLabel *l : {obsUse, appUse, diskUse})
		l->setContentsMargins(8, 0, 8, 0);
	statusBar()->addWidget(obsUse);
	statusBar()->addWidget(appUse);
	statusBar()->addPermanentWidget(diskUse);
	stats = new SysStats;
	auto *every2s = new QTimer(this);
	connect(every2s, &QTimer::timeout, this, [this] {
		if (isVisible())
			updateUse();
		readInbox();
		users->refresh();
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
		line->setText(engine->line());
		tray.setToolTip(tr("OBS Director: %1").arg(engine->line()));
		refreshWaiting();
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
	line->setText(engine->line());
	refreshWaiting();
	side->setCurrentRow(Services);
	readInbox();
}

MainWindow::~MainWindow()
{
	delete stats;
}

void MainWindow::showPage(int page)
{
	pages->setCurrentIndex(page);
	if (page == Services)
		refreshLibrary();
	else if (page == Made)
		refreshMade();
	else if (page == Users)
		users->refresh(true);
}

void MainWindow::showEvent(QShowEvent *e)
{
	QMainWindow::showEvent(e);
	updateUse();
	badge = -1; /* a new taskbar button needs its number again */
	QTimer::singleShot(0, this, &MainWindow::updateBadge);
}

void MainWindow::showFront()
{
	showNormal();
	raise();
	activateWindow();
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
				 tr("It keeps making videos and answering phones. Right-click this icon to quit."),
				 appIcon(), 4000);
	}
}

/* ---- waiting list ---- */

QWidget *MainWindow::buildWaiting()
{
	auto *w = new QWidget(this);
	auto *v = new QVBoxLayout(w);
	waiting = new QTableWidget(0, 5, w);
	waiting->setHorizontalHeaderLabels({tr("Video"), tr("Service"), tr("Length"), tr("From"), tr("Status")});
	waiting->horizontalHeader()->setSectionResizeMode(QHeaderView::ResizeToContents);
	waiting->horizontalHeader()->setSectionResizeMode(0, QHeaderView::Stretch);
	waiting->verticalHeader()->hide();
	waiting->setSelectionBehavior(QAbstractItemView::SelectRows);
	waiting->setSelectionMode(QAbstractItemView::SingleSelection);
	v->addWidget(waiting, 1);

	auto *row = new QHBoxLayout;
	auto add = [&](const QString &text, std::function<void()> fn) {
		auto *b = new QPushButton(text, w);
		connect(b, &QPushButton::clicked, this, fn);
		row->addWidget(b);
		return b;
	};
	add(tr("Up"), [this] { engine->moveJob(selectedJob(), -1); });
	add(tr("Down"), [this] { engine->moveJob(selectedJob(), 1); });
	add(tr("Start now"), [this] { engine->startNow(selectedJob()); });
	add(tr("Pause or resume"), [this] {
		const QJsonObject j = jobById(selectedJob());
		if (!j.isEmpty())
			engine->setPaused(j.value("id").toString(), j.value("state").toString() != "paused");
	});
	add(tr("Try again"), [this] { engine->retry(selectedJob()); });
	add(tr("Find recording…"), [this] {
		const QJsonObject j = jobById(selectedJob());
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
	});
	add(tr("Cancel"), [this] {
		const QJsonObject j = jobById(selectedJob());
		if (j.isEmpty())
			return;
		if (QMessageBox::question(this, tr("Cancel this video?"),
					  tr("“%1” won't be made. You can ask for it again from the phone.")
						  .arg(j.value("title").toString())) == QMessageBox::Yes)
			engine->cancel(j.value("id").toString());
	});
	row->addStretch(1);
	add(tr("Open the videos folder"), [this] {
		const QJsonObject j = jobById(selectedJob());
		const QString out = j.value("output").toString();
		const QString dir = out.isEmpty() ? engine->settings.videosDir() : QFileInfo(out).absolutePath();
		QDir().mkpath(dir);
		QDesktopServices::openUrl(QUrl::fromLocalFile(dir));
	});
	v->addLayout(row);
	connect(waiting, &QTableWidget::cellDoubleClicked, this, [this](int r, int) {
		const QString out = shown.at(r).toObject().value("output").toString();
		if (!out.isEmpty() && QFileInfo::exists(out))
			QDesktopServices::openUrl(QUrl::fromLocalFile(out));
	});
	return w;
}

void MainWindow::refreshWaiting()
{
	const QString keep = selectedJob();
	shown = engine->jobs();
	waiting->setRowCount(int(shown.size()));
	for (int r = 0; r < shown.size(); r++) {
		const QJsonObject j = shown[r].toObject();
		const QString title = j.value("title").toString();
		const int n = j.value("n").toInt();
		double len = 0;
		for (const QJsonValue &s : j.value("sources").toArray()) {
			const QJsonObject o = s.toObject();
			len += (o.value("to").toDouble() - o.value("from").toDouble()) / 1000.0;
			for (const QJsonValue &k : o.value("skips").toArray())
				len -= (k.toArray().at(1).toDouble() - k.toArray().at(0).toDouble()) / 1000.0;
		}
		QString name = n > 0 ? tr("Clip %1").arg(n) : tr("Clip");
		if (!title.isEmpty())
			name += " · " + title;
		const QString kind = j.value("kind").toString();
		if (kind == "phone")
			name = tr("Phone copy (720p) · %1").arg(name);
		else if (kind == "piece")
			name = tr("Missing part · %1").arg(name);
		waiting->setItem(r, 0, cell(name, j.value("note").toString()));
		waiting->setItem(r, 1, cell(j.value("date").toString()));
		waiting->setItem(r, 2, cell(BoothLists::hms(qint64(len * 1000))));
		waiting->setItem(r, 3, cell(j.value("by").toString()));
		waiting->setItem(r, 4, cell(words(j), j.value("error").toString()));
		if (j.value("id").toString() == keep)
			waiting->selectRow(r);
	}
}

QString MainWindow::selectedJob() const
{
	const int r = waiting->currentRow();
	return r >= 0 && r < shown.size() ? shown[r].toObject().value("id").toString() : QString();
}

QJsonObject MainWindow::jobById(const QString &id) const
{
	for (const QJsonValue &v : shown)
		if (v.toObject().value("id").toString() == id)
			return v.toObject();
	return {};
}

void MainWindow::videoReady(const QJsonObject &job)
{
	if (QSystemTrayIcon::supportsMessages())
		tray.showMessage(tr("Video ready"), QFileInfo(job.value("output").toString()).fileName(), appIcon(),
				 6000);
	if (pages->currentIndex() == Services)
		refreshLibrary();
	else if (pages->currentIndex() == Made)
		refreshMade();
}

/* ---- services ---- */

QWidget *MainWindow::buildLibrary()
{
	auto *w = new QWidget(this);
	auto *v = new QVBoxLayout(w);
	auto *hint = new QLabel(tr("Every service with a booth list. Pick a clip to make its video here, "
				   "without a phone."),
				w);
	hint->setWordWrap(true);
	v->addWidget(hint);
	library = new QTreeWidget(w);
	library->setColumnCount(4);
	library->setHeaderLabels({tr("Clip"), tr("Times"), tr("From"), tr("Video")});
	library->header()->setStretchLastSection(false);
	library->header()->setSectionResizeMode(QHeaderView::ResizeToContents);
	library->header()->setSectionResizeMode(0, QHeaderView::Stretch);
	v->addWidget(library, 1);
	auto *row = new QHBoxLayout;
	auto *now = new QPushButton(tr("Make the video now"), w);
	auto *after = new QPushButton(tr("Make it after the service"), w);
	auto *edit = new QPushButton(tr("Edit clip…"), w);
	edit->setToolTip(tr("Change the clip's start, end and cut-outs, with its picture and sound"));
	auto *open = new QPushButton(tr("Open the video"), w);
	auto *refresh = new QPushButton(tr("Refresh"), w);
	connect(now, &QPushButton::clicked, this, [this] { makeVideo(true); });
	connect(after, &QPushButton::clicked, this, [this] { makeVideo(false); });
	connect(open, &QPushButton::clicked, this, [this] {
		auto *it = library->currentItem();
		const QString out = it ? it->data(3, Qt::UserRole).toString() : QString();
		if (!out.isEmpty() && QFileInfo::exists(out))
			QDesktopServices::openUrl(QUrl::fromLocalFile(out));
	});
	connect(refresh, &QPushButton::clicked, this, &MainWindow::refreshLibrary);
	connect(edit, &QPushButton::clicked, this, &MainWindow::editClip);
	connect(library, &QTreeWidget::itemDoubleClicked, this, [this](QTreeWidgetItem *it) {
		if (it && it->parent())
			editClip();
	});
	row->addWidget(edit);
	row->addWidget(now);
	row->addWidget(after);
	row->addWidget(open);
	row->addStretch(1);
	row->addWidget(refresh);
	v->addLayout(row);
	return w;
}

void MainWindow::refreshLibrary()
{
	library->clear();
	/* the newest video of each clip */
	QHash<QString, QJsonObject> latest;
	for (const QJsonValue &v : engine->jobs()) {
		const QJsonObject j = v.toObject();
		const QString key = j.value("file").toString() + "|" + j.value("clipId").toString();
		if (!latest.contains(key) || latest[key].value("created").toInteger() < j.value("created").toInteger())
			latest[key] = j;
	}
	QDir dir(BoothFiles::lists());
	QStringList names = dir.entryList({"*.json"}, QDir::Files, QDir::Name);
	std::reverse(names.begin(), names.end()); /* newest service first */
	for (const QString &name : names) {
		const QJsonObject list = BoothFiles::readJson(dir.filePath(name));
		const QString file = list.value("file").toString(QFileInfo(name).completeBaseName());
		auto *top = new QTreeWidgetItem(library, {file});
		top->setData(0, Qt::UserRole + 1, list.value("path").toString());
		top->setFirstColumnSpanned(false);
		int count = 0;
		for (const QJsonValue &cv : list.value("clips").toArray()) {
			const QJsonObject c = cv.toObject();
			if (c.value("state").toString() != "official")
				continue;
			count++;
			const qint64 from = c.value("from").toInteger(), to = c.value("to").toInteger();
			QString title = tr("Clip %1").arg(c.value("n").toInt());
			if (!c.value("title").toString().isEmpty())
				title += " · " + c.value("title").toString();
			QString video = tr("No video yet");
			QString out;
			const QJsonObject j = latest.value(file + "|" + c.value("id").toString());
			if (!j.isEmpty()) {
				video = words(j);
				if (j.value("state").toString() == "done") {
					out = j.value("output").toString();
					if (j.value("sig").toString() != BoothLists::signature(c))
						video = tr("Changed since the video · make it again");
				}
			}
			auto *it = new QTreeWidgetItem(top, {title, BoothLists::hms(from) + " – " + BoothLists::hms(to),
							     c.value("by").toString(), video});
			it->setData(0, Qt::UserRole, c.value("id").toString());
			it->setData(3, Qt::UserRole, out);
		}
		top->setText(3, count == 1 ? tr("1 clip") : tr("%1 clips").arg(count));
		top->setExpanded(library->topLevelItemCount() <= 2);
	}
	if (!library->topLevelItemCount())
		new QTreeWidgetItem(library, {tr("No booth lists yet. They appear when the controller's phone sends "
						 "its clips.")});
}

void MainWindow::editClip()
{
	auto *it = library->currentItem();
	if (!it || !it->parent())
		return;
	const QString clipId = it->data(0, Qt::UserRole).toString();
	const QString file = it->parent()->text(0);
	const QString path = engine->locate(it->parent()->data(0, Qt::UserRole + 1).toString());
	if (path.isEmpty() || !QFileInfo::exists(path)) {
		QMessageBox::warning(this, tr("Recording not found"),
				     tr("%1 isn't where OBS saved it, so its picture can't be shown.").arg(file));
		return;
	}
	BoothLists booth; /* fresh: the plugin may have changed the list */
	booth.resolve = [&](const QString &) {
		return path;
	};
	for (const QJsonValue &v : booth.list(file).value("clips").toArray())
		if (v.toObject().value("id").toString() == clipId) {
			auto *editor = new ClipEditor(engine, file, path, v.toObject(), this);
			connect(editor, &QDialog::accepted, this, [this] {
				refreshLibrary();
				refreshWaiting();
			});
			editor->show();
			return;
		}
}

void MainWindow::makeVideo(bool now)
{
	auto *it = library->currentItem();
	if (!it || !it->parent())
		return;
	const QString clipId = it->data(0, Qt::UserRole).toString();
	const QString file = it->parent()->text(0);
	const QString path = it->parent()->data(0, Qt::UserRole + 1).toString();
	BoothLists booth; /* fresh: the plugin may have changed the list */
	booth.resolve = [&](const QString &) {
		return engine->locate(path);
	};
	QJsonObject out;
	const QString err = booth.request(file, BoothActor{"clip-cutter", tr("The booth PC"), true}, clipId,
					  now ? "now" : "after", {}, &out);
	if (err == "unknown_recording")
		QMessageBox::warning(this, tr("Recording not found"),
				     tr("%1 isn't where OBS saved it. Make the video, then use Find recording… in "
					"the waiting list.")
					     .arg(file));
	else if (!err.isEmpty())
		QMessageBox::warning(this, tr("Couldn't add the video"), err);
	engine->tick();
	refreshLibrary();
	refreshWaiting();
}

/* ---- settings ---- */

QWidget *MainWindow::buildSettings()
{
	auto *w = new QWidget(this);
	auto *form = new QFormLayout(w);
	quality = new QComboBox(w);
	quality->addItem(tr("Exact: starts on the very frame (re-encodes)"));
	quality->addItem(tr("Fast: copies, may start up to a few seconds early"));
	form->addRow(tr("Cutting"), quality);
	margin = new QDoubleSpinBox(w);
	margin->setRange(0, 10);
	margin->setSingleStep(0.5);
	margin->setSuffix(tr(" s"));
	form->addRow(tr("Extra time before and after"), margin);
	auto *fr = new QHBoxLayout;
	folder = new QLineEdit(w);
	folder->setPlaceholderText(CutterSettings().videosDir());
	auto *browse = new QPushButton(tr("Choose…"), w);
	connect(browse, &QPushButton::clicked, this, [this] {
		const QString d =
			QFileDialog::getExistingDirectory(this, tr("Save videos in"), engine->settings.videosDir());
		if (!d.isEmpty()) {
			folder->setText(d);
			saveSettings();
		}
	});
	fr->addWidget(folder, 1);
	fr->addWidget(browse);
	form->addRow(tr("Save videos in"), fr);
	pauseStreaming = new QCheckBox(tr("Pause while OBS streams, so the stream stays smooth"), w);
	gpu = new QCheckBox(tr("Use the graphics card when it can (the processor takes over by itself if it fails)"),
			    w);
	lowPriority = new QCheckBox(tr("Let OBS go first (low priority)"), w);
	awake = new QCheckBox(tr("Keep the PC awake while cutting"), w);
	withWindows = new QCheckBox(tr("Start with Windows, in the tray, to finish videos left over"), w);
	shutdown = new QCheckBox(tr("Shut down the PC when every video is done"), w);
	for (QCheckBox *c : {pauseStreaming, gpu, lowPriority, awake, withWindows, shutdown})
		form->addRow(QString(), c);
	auto *where = new QLabel(tr("Shared folder: %1").arg(QDir::toNativeSeparators(BoothFiles::root())), w);
	where->setTextInteractionFlags(Qt::TextSelectableByMouse);
	where->setWordWrap(true);
	form->addRow(QString(), where);
	loadSettings();
	connect(quality, &QComboBox::currentIndexChanged, this, &MainWindow::saveSettings);
	connect(margin, &QDoubleSpinBox::valueChanged, this, &MainWindow::saveSettings);
	connect(folder, &QLineEdit::editingFinished, this, &MainWindow::saveSettings);
	for (QCheckBox *c : {pauseStreaming, gpu, lowPriority, awake, withWindows, shutdown})
		connect(c, &QCheckBox::toggled, this, &MainWindow::saveSettings);
	return w;
}

void MainWindow::loadSettings()
{
	const CutterSettings &s = engine->settings;
	quality->setCurrentIndex(s.exact ? 0 : 1);
	margin->setValue(s.marginSec);
	folder->setText(s.outputDir);
	pauseStreaming->setChecked(s.pauseWhileStreaming);
	gpu->setChecked(s.useGpu);
	lowPriority->setChecked(s.lowPriority);
	awake->setChecked(s.keepAwake);
	withWindows->setChecked(s.startWithWindows);
	shutdown->setChecked(s.shutdownWhenDone);
#ifndef Q_OS_WIN
	withWindows->setEnabled(false);
	shutdown->setEnabled(false);
#endif
}

void MainWindow::saveSettings()
{
	CutterSettings &s = engine->settings;
	s.exact = quality->currentIndex() == 0;
	s.marginSec = margin->value();
	s.outputDir = folder->text().trimmed();
	s.pauseWhileStreaming = pauseStreaming->isChecked();
	s.useGpu = gpu->isChecked();
	s.lowPriority = lowPriority->isChecked();
	s.keepAwake = awake->isChecked();
	s.startWithWindows = withWindows->isChecked();
	s.shutdownWhenDone = shutdown->isChecked();
	s.save();
	applyRunKey(s.startWithWindows);
}

/* ---- made videos ---- */

QWidget *MainWindow::buildMade()
{
	auto *w = new QWidget(this);
	auto *v = new QVBoxLayout(w);
	v->setContentsMargins(0, 0, 0, 0);
	auto *hint = new QLabel(tr("Every video made here, under the service it came from, newest first."), w);
	hint->setWordWrap(true);
	v->addWidget(hint);
	made = new QTreeWidget(w);
	made->setColumnCount(3);
	made->setHeaderLabels({tr("Video"), tr("Made"), tr("Size")});
	made->header()->setStretchLastSection(false);
	made->header()->setSectionResizeMode(QHeaderView::ResizeToContents);
	made->header()->setSectionResizeMode(0, QHeaderView::Stretch);
	v->addWidget(made, 1);
	auto *row = new QHBoxLayout;
	auto *open = new QPushButton(tr("Play"), w);
	auto *folder = new QPushButton(tr("Show in folder"), w);
	auto path = [this] {
		auto *it = made->currentItem();
		return it ? it->data(0, Qt::UserRole).toString() : QString();
	};
	connect(open, &QPushButton::clicked, this, [path] {
		const QString p = path();
		if (!p.isEmpty() && QFileInfo::exists(p))
			QDesktopServices::openUrl(QUrl::fromLocalFile(p));
	});
	connect(folder, &QPushButton::clicked, this, [this, path] {
		const QString p = path();
		const QString dir = p.isEmpty() ? engine->settings.videosDir() : QFileInfo(p).absolutePath();
		QDir().mkpath(dir);
		QDesktopServices::openUrl(QUrl::fromLocalFile(dir));
	});
	connect(made, &QTreeWidget::itemDoubleClicked, this, [](QTreeWidgetItem *it) {
		const QString p = it ? it->data(0, Qt::UserRole).toString() : QString();
		if (!p.isEmpty() && QFileInfo::exists(p))
			QDesktopServices::openUrl(QUrl::fromLocalFile(p));
	});
	row->addWidget(open);
	row->addWidget(folder);
	row->addStretch(1);
	v->addLayout(row);
	return w;
}

void MainWindow::refreshMade()
{
	made->clear();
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
		return a.value("updated").toInteger(a.value("created").toInteger()) >
		       b.value("updated").toInteger(b.value("created").toInteger());
	});
	QHash<QString, QTreeWidgetItem *> groups;
	for (const QJsonObject &j : done) {
		const QString file = j.value("file").toString();
		QTreeWidgetItem *g = groups.value(file);
		if (!g) {
			g = new QTreeWidgetItem(made, {file});
			g->setExpanded(groups.size() < 3);
			groups[file] = g;
		}
		const QFileInfo fi(j.value("output").toString());
		const int n = j.value("n").toInt();
		QString name = n > 0 ? tr("Clip %1").arg(n) : tr("Clip");
		if (!j.value("title").toString().isEmpty())
			name += " · " + j.value("title").toString();
		auto *it = new QTreeWidgetItem(g, {name, QLocale().toString(fi.lastModified(), QLocale::ShortFormat),
						   QLocale().formattedDataSize(fi.size())});
		it->setData(0, Qt::UserRole, fi.absoluteFilePath());
		it->setToolTip(0, QDir::toNativeSeparators(fi.absoluteFilePath()));
	}
	for (QTreeWidgetItem *g : groups) {
		const int c = g->childCount();
		g->setText(2, c == 1 ? tr("1 video") : tr("%1 videos").arg(c));
	}
	if (done.isEmpty())
		new QTreeWidgetItem(made, {tr("No videos yet. They appear here once they're made.")});
}

/* ---- things the booth must answer ---- */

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
			Notice::show("connect:" + id, tr("%1 wants to connect").arg(who),
				     n.value("ws").toBool()
					     ? tr("A web browser on the church network. Allow it to "
						  "listen and send messages to the booth?")
					     : tr("A phone on the church network. Allow it to listen and "
						  "send messages to the booth?"),
				     {{tr("Deny"), [id] { UsersPage::act("deny", id); }, false},
				      {tr("Allow"), [id] { UsersPage::act("allow", id); }, true}},
				     120000);
		} else if (kind == "list") {
			const int c = n.value("clips").toInt();
			Notice::show("list:" + id, tr("%1 sent a clip list").arg(who),
				     (c == 1 ? tr("1 clip for %1.") : tr("%1 clips for %2.").arg(c))
						     .arg(n.value("file").toString()) +
					     " " + tr("Nothing is added to the booth list until you add it."),
				     {{tr("Later"), nullptr, false},
				      {tr("Look at it"),
				       [this, id] {
					       showFront();
					       side->setCurrentRow(Users);
					       users->openPerson(id);
				       },
				       true}},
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
		return b < 0 ? QStringLiteral("–") : QLocale().formattedDataSize(b, 1);
	};
	auto use = [&](const QString &who, const ProcessUse &p) {
		return tr("%1 · processor %2 · graphics %3 · memory %4").arg(who, pct(p.cpu), pct(p.gpu), mem(p.memory));
	};
	obsUse->setText(u.obs.running ? use(tr("OBS"), u.obs) : tr("OBS · not open"));
	appUse->setText(use(tr("OBS Director"), u.app));
	diskUse->setText(u.diskFree < 0 ? QString()
					: tr("Free for videos: %1").arg(QLocale().formattedDataSize(u.diskFree, 0)));
	const bool low = u.diskFree >= 0 && u.diskFree < 5LL * 1024 * 1024 * 1024;
	diskUse->setStyleSheet(low ? "color:#ff5449;font-weight:600" : QString());
}

void MainWindow::updateBadge()
{
	/* a red number on the taskbar button and in the side bar: people waiting for an OK and clip
	 * lists nobody looked at yet */
	const int n = users->needsYou();
	if (QListWidgetItem *it = side->item(Users))
		it->setText(n > 0 ? tr("Users  (%1)").arg(n) : tr("Users"));
	if (n == badge)
		return;
	badge = n;
	tray.setToolTip(n > 0 ? (n == 1 ? tr("OBS Director: 1 thing to answer")
					: tr("OBS Director: %1 things to answer").arg(n))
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
		p.setBrush(QColor(0xd3, 0x2f, 0x2f));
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
	if (SUCCEEDED(bar->HrInit()))
		bar->SetOverlayIcon(
			reinterpret_cast<HWND>(winId()), icon,
			n > 0 ? reinterpret_cast<LPCWSTR>(
					(n == 1 ? tr("1 thing to answer") : tr("%1 things to answer").arg(n)).utf16())
			      : L"");
	if (icon)
		DestroyIcon(icon);
	bar->Release();
#endif
}
