/*
Clip Cutter (OBS Director)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "main-window.hpp"
#include "editor.hpp"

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
#include <QFileInfo>
#include <QFormLayout>
#include <QHBoxLayout>
#include <QHeaderView>
#include <QLabel>
#include <QLineEdit>
#include <QMenu>
#include <QMessageBox>
#include <QPainter>
#include <QPainterPath>
#include <QProcess>
#include <QPushButton>
#include <QSettings>
#include <QTabWidget>
#include <QTableWidget>
#include <QTreeWidget>
#include <QUrl>
#include <QVBoxLayout>

namespace {
const QString kRunKey = "HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";

/* Clip Cutter starts with Windows (minimised to the tray) so videos left over finish */
void applyRunKey(bool on)
{
#ifdef Q_OS_WIN
	QSettings run(kRunKey, QSettings::NativeFormat);
	if (on)
		run.setValue("OBS Director Clip Cutter",
			     "\"" + QDir::toNativeSeparators(QApplication::applicationFilePath()) + "\" --background");
	else
		run.remove("OBS Director Clip Cutter");
#else
	Q_UNUSED(on);
#endif
}

QString words(const QJsonObject &j)
{
	const QString st = j.value("state").toString();
	if (st == "cutting")
		return MainWindow::tr("Cutting %1%").arg(qRound(j.value("progress").toDouble() * 100));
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
	/* a red rounded square with two white cut marks: no image files to ship */
	QIcon icon;
	for (int size : {16, 24, 32, 48, 64, 256}) {
		QPixmap pm(size, size);
		pm.fill(Qt::transparent);
		QPainter p(&pm);
		p.setRenderHint(QPainter::Antialiasing);
		QPainterPath r;
		r.addRoundedRect(QRectF(0.5, 0.5, size - 1, size - 1), size * 0.22, size * 0.22);
		p.fillPath(r, QColor(0xE5, 0x39, 0x35));
		p.setPen(QPen(Qt::white, std::max(1.5, size / 11.0), Qt::SolidLine, Qt::RoundCap));
		p.drawLine(QPointF(size * 0.36, size * 0.24), QPointF(size * 0.36, size * 0.76));
		p.drawLine(QPointF(size * 0.64, size * 0.24), QPointF(size * 0.64, size * 0.76));
		p.setPen(QPen(QColor(255, 255, 255, 150), std::max(1.0, size / 16.0)));
		p.drawLine(QPointF(size * 0.42, size * 0.5), QPointF(size * 0.58, size * 0.5));
		icon.addPixmap(pm);
	}
	return icon;
}

MainWindow::MainWindow(CutterEngine *e, QWidget *parent) : QMainWindow(parent), engine(e)
{
	setWindowTitle(tr("Clip Cutter"));
	setWindowIcon(appIcon());
	resize(860, 540);

	auto *central = new QWidget(this);
	auto *v = new QVBoxLayout(central);
	line = new QLabel(central);
	line->setWordWrap(true);
	QFont f = line->font();
	f.setPointSizeF(f.pointSizeF() * 1.15);
	line->setFont(f);
	v->addWidget(line);
	tabs = new QTabWidget(central);
	tabs->addTab(buildWaiting(), tr("Waiting list"));
	tabs->addTab(buildLibrary(), tr("Services"));
	tabs->addTab(buildSettings(), tr("Settings"));
	v->addWidget(tabs, 1);
	setCentralWidget(central);

	auto *menu = new QMenu(this);
	menu->addAction(tr("Open Clip Cutter"), this, &MainWindow::showFront);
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
		    QMessageBox::question(this, tr("Quit Clip Cutter?"),
					  tr("A video is being cut. If you quit, it carries on from where it was "
					     "the next time Clip Cutter starts.")) != QMessageBox::Yes)
			return;
		qApp->quit();
	});
	tray.setIcon(appIcon());
	tray.setToolTip(tr("Clip Cutter"));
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
		tray.setToolTip(tr("Clip Cutter: %1").arg(engine->line()));
		refreshWaiting();
	});
	connect(engine, &CutterEngine::finished, this, &MainWindow::videoReady);
	connect(engine, &CutterEngine::allDone, this, [this] {
		if (!engine->settings.shutdownWhenDone)
			return;
#ifdef Q_OS_WIN
		/* a minute's warning; "shutdown /a" stops it */
		QProcess::startDetached("shutdown",
					{"/s", "/t", "60", "/c",
					 tr("Clip Cutter has finished the videos. The PC shuts down in a minute.")});
#endif
	});
	connect(tabs, &QTabWidget::currentChanged, this, [this](int i) {
		if (i == 1)
			refreshLibrary();
	});
	line->setText(engine->line());
	refreshWaiting();
}

void MainWindow::showFront()
{
	showNormal();
	raise();
	activateWindow();
}

void MainWindow::closeEvent(QCloseEvent *e)
{
	/* the cutting goes on in the tray */
	hide();
	e->ignore();
	static bool told = false;
	if (!told && QSystemTrayIcon::supportsMessages()) {
		told = true;
		tray.showMessage(tr("Clip Cutter is still on"),
				 tr("It keeps cutting videos here. Right-click this icon to quit."), appIcon(), 4000);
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
	if (tabs->currentIndex() == 1)
		refreshLibrary();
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
	const QString err = booth.request(file, BoothActor{"clip-cutter", tr("Clip Cutter"), true}, clipId,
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
	gpu = new QCheckBox(tr("Use the graphics card when the PC has one"), w);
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
