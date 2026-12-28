/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "settings-page.hpp"
#include "booth-backup.hpp"
#include "cutter-engine.hpp"
#include "pc-tools.hpp"
#include "ui-kit.hpp"

#include "booth-lists.hpp"

#include <QApplication>
#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFileDialog>
#include <QFileInfo>
#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QLocale>
#include <QMessageBox>
#include <QProcess>
#include <QPushButton>
#include <QSettings>
#include <QTimer>
#include <QUrl>
#include <QVBoxLayout>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#endif

#include <algorithm>

using namespace Pages;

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

/* the steps of Extra time, in seconds */
const double kMargins[] = {0.0, 0.5, 1.0, 2.0, 3.0, 5.0};

QString marginWords(double sec)
{
	return sec <= 0 ? SettingsPage::tr("None") : SettingsPage::tr("%1 s").arg(QLocale().toString(sec));
}

int nearestMargin(double sec)
{
	int best = 0;
	for (int i = 1; i < int(std::size(kMargins)); i++)
		if (std::abs(kMargins[i] - sec) < std::abs(kMargins[best] - sec))
			best = i;
	return best;
}

QStringList sizeNames()
{
	return {SettingsPage::tr("Smallest"), SettingsPage::tr("Smaller"), SettingsPage::tr("Normal"),
		SettingsPage::tr("Larger"), SettingsPage::tr("Largest")};
}

/* the words found, lit, in a title */
QString lit(const QString &text, const QString &q)
{
	if (q.isEmpty())
		return text.toHtmlEscaped();
	const int at = int(text.toLower().indexOf(q));
	if (at < 0)
		return text.toHtmlEscaped();
	return text.left(at).toHtmlEscaped() +
	       QStringLiteral("<span style=\"background:%1;color:%2\">%3</span>")
		       .arg(Kit::bt.name(), Kit::onBt.name(), text.mid(at, q.size()).toHtmlEscaped()) +
	       text.mid(at + q.size()).toHtmlEscaped();
}
} // namespace

SettingsPage::SettingsPage(CutterEngine *e, QWidget *parent) : PageScroll(tr("Settings"), parent), engine(e)
{
	auto *find = addSearch(tr("Search settings"));
	connect(find, &QLineEdit::textChanged, this, [this] { filter(); });
	sections = {tr("Extracting videos"),
		    tr("Files"),
		    tr("When it's finished"),
		    tr("OBS"),
		    tr("Look and text"),
		    tr("Starting"),
		    tr("Backups"),
		    tr("Updates")};
	/* the small headings over them, as the phone groups its settings */
	const QMap<int, QString> groups = {{Extracting, tr("Videos")},
					   {Obs, tr("OBS and phones")},
					   {Look, tr("This PC")},
					   {Backups, tr("Keeping and help")}};
	auto *split = new QHBoxLayout;
	split->setSpacing(24);
	auto *catBox = new QVBoxLayout;
	catBox->setSpacing(2);
	for (int i = 0; i < sections.size(); i++) {
		if (groups.contains(i)) {
			auto *g = Kit::label(groups[i], "role", widget());
			g->setObjectName("catHead");
			g->setContentsMargins(12, i ? 12 : 4, 0, 2);
			catBox->addWidget(g);
		}
		auto *b = key(sections[i], "cat", widget());
		b->setCheckable(true);
		b->setAutoExclusive(true);
		Kit::fixedSize(b, 170, 0);
		connect(b, &QPushButton::clicked, this, [this, i] { showCategory(i); });
		cats << b;
		catBox->addWidget(b);
	}
	catBox->addStretch(1);
	split->addLayout(catBox);
	rowsBox = new QVBoxLayout;
	rowsBox->setSpacing(0);
	split->addLayout(rowsBox, 1);
	body()->addLayout(split);
	for (int i = 0; i < sections.size(); i++) {
		auto *t = Kit::label(sections[i], "h2", widget());
				sectionTitles << t;
	}
	auto toggle = [this](Kit::Toggle *&t) {
		t = new Kit::Toggle(nullptr);
		t->setFocusPolicy(Qt::TabFocus);
		connect(t, &QAbstractButton::toggled, this, &SettingsPage::saveSettings);
		return t;
	};

	/* Extracting videos */
	gpuSub = row(Extracting, tr("Use the graphics card when it can"), toggle(gpu));
	quality = new Kit::Segmented({tr("Same as OBS"), tr("Fast copy")});
	qualitySub = row(Extracting, tr("Quality"), quality);
	connect(quality, &Kit::Segmented::picked, this, [this](int i) {
		engine->settings.exact = i == 0;
		saveSettings();
	});
	QStringList amounts;
	for (double sec : kMargins)
		amounts << marginWords(sec);
	margin = new Kit::AmountSlider(tr("Extra time before and after"), amounts, amounts.first(), amounts.last());
	slider(Extracting, margin);
	connect(margin, &Kit::AmountSlider::picked, this, [this](int i) {
		engine->settings.marginSec = kMargins[i];
		saveSettings();
	});
	row(Extracting, tr("Wait while OBS streams"), toggle(pauseStreaming), tr("So the stream keeps full power"));
	row(Extracting, tr("Let OBS go first"), toggle(lowPriority),
	    tr("Videos are made at low priority, so OBS never waits"));
	row(Extracting, tr("Keep the PC awake while extracting videos"), toggle(awake), tr("So a long list finishes"));
	row(Extracting, tr("If the graphics card can't"), Kit::pill(tr("Automatic"), "sayOk", nullptr),
	    tr("The processor does it instead, without asking"));

	/* Files */
	auto *change = key(tr("Change…"), "o", nullptr, "folder");
	folderSub = row(Files, tr("Save videos to"), change);
	connect(change, &QPushButton::clicked, this, [this] {
		const QString d =
			QFileDialog::getExistingDirectory(this, tr("Save videos in"), engine->settings.videosDir());
		if (!d.isEmpty()) {
			engine->settings.outputDir = d;
			saveSettings();
		}
	});
	auto *shared = key(tr("Open"), "o", nullptr, "folder");
	connect(shared, &QPushButton::clicked, this,
		[] { QDesktopServices::openUrl(QUrl::fromLocalFile(BoothFiles::root())); });
	row(Files, tr("Shared with OBS"), shared, QDir::toNativeSeparators(BoothFiles::root()));

	/* When it's finished */
	row(Finished, tr("Shut down the PC when every video is done"), toggle(shutdown), tr("With a minute's warning"));

	/* OBS */
	obsButton = key(tr("Open OBS"), "o", nullptr, "play");
	connect(obsButton, &QPushButton::clicked, this, [this] {
		if (!ObsLauncher::open())
			QMessageBox::information(
				this, tr("OBS Director"),
				tr("OBS Studio isn't installed on this PC, or Windows didn't start it."));
	});
	obsSub = row(Obs, tr("OBS Studio"), obsButton);
	row(Obs, tr("Messages from phones"), toggle(messages),
	    tr("A note pops up when a phone or browser writes to the desk"));
	/* Look and text */
	look = new Kit::Segmented({tr("Same as Windows"), tr("Light"), tr("Dark")});
	lookSub = row(Look, tr("Light or dark"), look);
	connect(look, &Kit::Segmented::picked, this, [this](int i) {
		Kit::saveTheme(i == 1 ? Kit::Theme::Light : i == 2 ? Kit::Theme::Dark : Kit::Theme::System);
		Kit::applySavedTheme();
		loadSettings();
		emit themeChanged();
	});
	/* the phone's five steps; the sample follows the slider, saving waits until it is let go */
	textSize = new Kit::AmountSlider(tr("Text size"), sizeNames(), tr("Smaller"), tr("Larger"));
	textSize->sub()->setText(tr("On top of Windows' own scaling"));
	auto *sample = Kit::label(tr("10:00 · Sunday, 3 clips"), "", nullptr);
	sample->setObjectName("sample");
	sample->setWordWrap(true);
	sample->setContentsMargins(0, 8, 0, 0);
	textSize->addBelow(sample);
	connect(textSize, &Kit::AmountSlider::moved, this, [sample](int i) {
		/* the size body text has at that step */
		const double factors[] = {0.8, 0.9, 1.0, 1.15, 1.3};
		sample->setStyleSheet(QStringLiteral("font-size: %1px;").arg(qRound(14 * factors[i])));
	});
	slider(Look, textSize);
	connect(textSize, &Kit::AmountSlider::picked, this, [this](int i) {
		Kit::setTextStep(i);
		loadSettings();
		emit textSizeChanged();
	});

	/* Starting: with Windows, when OBS starts (the plugin starts it), or only by hand */
	start = new Kit::Segmented({tr("With Windows"), tr("With OBS"), tr("When I open it")});
	startSub = row(Starting, tr("Start OBS Director"), start);
	connect(start, &Kit::Segmented::picked, this, [this](int i) {
		engine->settings.startWhen = i == 0 ? "windows" : i == 1 ? "obs" : "manual";
		saveSettings();
	});

	/* Backups: one a day of the settings, allowed devices, PIN and lists, outside the booth folder */
	auto *now = key(tr("Back up now"), "o", nullptr, "backup");
	backupSub = row(Backups, tr("Back up settings and devices"), now);
	connect(now, &QPushButton::clicked, this, [this] {
		QString why;
		if (BoothBackup::make(engine->settings.backupsDir(), &why).isEmpty()) {
			QMessageBox::warning(this, tr("Couldn't back up"), why);
			return;
		}
		engine->settings.lastBackup = QDateTime::currentMSecsSinceEpoch();
		saveSettings();
	});
	auto *folder = key(tr("Change…"), "o", nullptr, "folder");
	row(Backups, tr("Keep backups in another folder"), folder, tr("The next backup is made there at once"));
	connect(folder, &QPushButton::clicked, this, [this] {
		const QString d =
			QFileDialog::getExistingDirectory(this, tr("Keep backups in"), engine->settings.backupsDir());
		if (!d.isEmpty()) {
			engine->settings.backupDir = d;
			engine->settings.lastBackup = 0; /* a first one there on the next look */
			saveSettings();
		}
	});
	auto *openBackups = key(tr("Open"), "o", nullptr, "folder");
	row(Backups, tr("Open the backups folder"), openBackups);
	connect(openBackups, &QPushButton::clicked, this, [this] {
		QDir().mkpath(engine->settings.backupsDir());
		QDesktopServices::openUrl(QUrl::fromLocalFile(engine->settings.backupsDir()));
	});
	auto *restore = key(tr("Restore…"), "danger", nullptr);
	row(Backups, tr("Restore from a backup"), restore,
	    tr("Puts back settings, devices, PIN and lists; the app starts again"));
	connect(restore, &QPushButton::clicked, this, [this] {
		if (!okToQuit()) /* restoring starts the app again */
			return;
		const QString file = QFileDialog::getOpenFileName(this, tr("Restore from a backup"),
								  engine->settings.backupsDir(),
								  tr("OBS Director backups (*.obsdbackup)"));
		if (!file.isEmpty())
			restoreBackup(file);
	});

	/* Updates: OBS Director (the plugin and this app) from here */
	pcUpdate = new PcUpdate(this);
	auto *updateButton = key(tr("Check now"), "o", nullptr);
	QLabel *updateSub = row(Updates, tr("OBS Director plugin and app"), updateButton);
	auto showUpdate = [this, updateSub, updateButton] {
		updateSub->setText(pcUpdate->status());
		updateButton->setText(pcUpdate->available() ? tr("Update") : tr("Check now"));
		updateButton->setProperty("k", pcUpdate->available() ? "p" : "o");
		Kit::repolish(updateButton);
		updateButton->setEnabled(!pcUpdate->busy());
	};
	showUpdate();
	connect(pcUpdate, &PcUpdate::changed, this, showUpdate);
	connect(pcUpdate, &PcUpdate::tell, this,
		[this](const QString &t) { QMessageBox::information(this, tr("OBS Director"), t); });
	/* the installer replaces this app too: close it, and OBS starts it again */
	connect(pcUpdate, &PcUpdate::installing, this, [] { QTimer::singleShot(500, qApp, &QCoreApplication::quit); });
	connect(updateButton, &QPushButton::clicked, this, [this] {
		if (pcUpdate->available()) {
			if (okToQuit()) /* the installer closes this app */
				pcUpdate->install(engine->obsRunning());
		} else
			pcUpdate->check();
	});
	QTimer::singleShot(3000, pcUpdate, &PcUpdate::check);

	QPushButton *clear = nullptr;
	noMatch = empty(tr("Nothing found"), tr("No setting has those words."), widget(), &clear, tr("Clear search"));
	connect(clear, &QPushButton::clicked, this, [this] { search->clear(); });
	rowsBox->addWidget(noMatch);
	rowsBox->addStretch(1); /* a short page stays at the top beside the longer left list */
	noMatch->hide();
	loadSettings();
	showCategory(Extracting);
}

void SettingsPage::slider(int section, Kit::AmountSlider *s)
{
	if (rows.isEmpty() || rows.last().section != section)
		rowsBox->addWidget(sectionTitles[section]);
	auto *f = new QFrame(widget());
	f->setObjectName("setRow");
	auto *v = new QVBoxLayout(f);
	v->setContentsMargins(0, 12, 0, 12);
	v->addWidget(s);
	s->title()->setTextFormat(Qt::RichText);
	rowsBox->addWidget(f);
	rows << Row{f, s->title(), s->sub(), s->title()->text(), section, s};
}

QLabel *SettingsPage::row(int section, const QString &title, QWidget *right, const QString &subText)
{
	if (rows.isEmpty() || rows.last().section != section)
		rowsBox->addWidget(sectionTitles[section]);
	auto *f = new QFrame(widget());
	f->setObjectName("setRow");
	auto *h = new QHBoxLayout(f);
	h->setContentsMargins(0, 12, 0, 12);
	h->setSpacing(16);
	auto *v = new QVBoxLayout;
	v->setSpacing(2);
	auto *t = Kit::label(title, "b14", f);
	t->setTextFormat(Qt::RichText);
	t->setText(title.toHtmlEscaped());
	t->setWordWrap(true);
	auto *s = Kit::label(subText, "sub", f);
	s->setWordWrap(true); /* a value stands under its name and may take two lines: never cut */
	v->addWidget(t);
	v->addWidget(s);
	h->addLayout(v, 1);
	if (right) {
		right->setParent(f);
		right->setAccessibleName(title);
		h->addWidget(right, 0, Qt::AlignVCenter);
	}
	rowsBox->addWidget(f);
	rows << Row{f, t, s, title, section, nullptr};
	return s;
}

void SettingsPage::showCategory(int i)
{
	current = std::clamp(i, 0, int(sections.size()) - 1);
	cats[current]->setChecked(true);
	if (search && !search->text().isEmpty())
		search->clear(); /* filter() shows the category */
	else
		filter();
}

void SettingsPage::filter()
{
	const QString q = search ? search->text().trimmed().toLower() : QString();
	QSet<int> seen;
	for (const Row &r : rows) {
		const bool on = q.isEmpty() ? r.section == current
					    : r.text.toLower().contains(q) || r.sub->text().toLower().contains(q) ||
						      sections[r.section].toLower().contains(q) ||
						      (r.amount && r.amount->value().toLower().contains(q));
		r.frame->setVisible(on);
		r.title->setText(lit(r.text, q));
		if (on)
			seen.insert(r.section);
	}
	bool first = true;
	for (int i = 0; i < sectionTitles.size(); i++) {
		sectionTitles[i]->setVisible(seen.contains(i));
		/* the first one shown starts at the top, whichever it is */
		sectionTitles[i]->setContentsMargins(0, first ? 4 : 18, 0, 6);
		first = first && !seen.contains(i);
	}
	/* while searching no category is chosen: the rows come from all of them */
	for (int i = 0; i < cats.size(); i++) {
		cats[i]->setAutoExclusive(false);
		cats[i]->setChecked(q.isEmpty() && i == current);
		cats[i]->setAutoExclusive(true);
		cats[i]->setEnabled(q.isEmpty());
	}
	noMatch->setVisible(!q.isEmpty() && seen.isEmpty());
}

void SettingsPage::setObsState(const QString &text, bool open)
{
	if (obsSub)
		obsSub->setText(text);
	if (obsButton)
		obsButton->setVisible(!open); /* offered only while OBS is closed */
}

void SettingsPage::loadSettings()
{
	textSize->setStep(Kit::textStep());
	const CutterSettings &s = engine->settings;
	for (Kit::Toggle *t : {gpu, pauseStreaming, lowPriority, awake, shutdown, messages})
		t->blockSignals(true);
	gpu->setChecked(s.useGpu);
	pauseStreaming->setChecked(s.pauseWhileStreaming);
	lowPriority->setChecked(s.lowPriority);
	awake->setChecked(s.keepAwake);
	shutdown->setChecked(s.shutdownWhenDone);
	messages->setChecked(s.phoneMessages);
	for (Kit::Toggle *t : {gpu, pauseStreaming, lowPriority, awake, shutdown, messages})
		t->blockSignals(false);
#ifndef Q_OS_WIN
	shutdown->setEnabled(false);
#endif
	const Kit::Theme t = Kit::savedTheme();
	look->setChosen(t == Kit::Theme::Light ? 1 : t == Kit::Theme::Dark ? 2 : 0);
	lookSub->setText(t == Kit::Theme::Light  ? tr("Light")
			 : t == Kit::Theme::Dark ? tr("Dark")
						 : (Kit::isLight() ? tr("Same as Windows · light now")
								   : tr("Same as Windows · dark now")));
	start->setChosen(s.startWhen == "windows" ? 0 : s.startWhen == "obs" ? 1 : 2);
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
	quality->setChosen(s.exact ? 0 : 1);
	qualitySub->setText(s.exact ? tr("Same as the OBS recording · starts on the exact frame")
				    : tr("Fast copy · may start a little early"));
	margin->setStep(nearestMargin(s.marginSec), marginWords(s.marginSec));
	margin->sub()->setText(s.marginSec <= 0
				       ? tr("Clips start and end where you marked them")
				       : tr("%1 s before and after each clip").arg(QLocale().toString(s.marginSec)));
	folderSub->setText(QDir::toNativeSeparators(s.videosDir()));
	const QString where = QDir::toNativeSeparators(s.backupsDir());
	backupSub->setText(
		s.lastBackup <= 0 ? tr("Every day, to %1").arg(where)
				  : tr("Every day, to %1 · last one %2")
					    .arg(where, QLocale().toString(QDateTime::fromMSecsSinceEpoch(s.lastBackup),
									   QLocale::ShortFormat)));
}

void SettingsPage::saveSettings()
{
	CutterSettings &s = engine->settings;
	const bool gpuChanged = s.useGpu != gpu->isChecked();
	s.useGpu = gpu->isChecked();
	if (gpuChanged)
		engine->resetEncoder(); /* found out again; a test still running doesn't count */
	s.pauseWhileStreaming = pauseStreaming->isChecked();
	s.lowPriority = lowPriority->isChecked();
	s.keepAwake = awake->isChecked();
	s.startWithWindows = s.startWhen == "windows";
	s.shutdownWhenDone = shutdown->isChecked();
	s.phoneMessages = messages->isChecked();
	s.save();
	applyRunKey(s.startWithWindows);
	loadSettings();
	emit saved();
}

bool SettingsPage::okToQuit()
{
	return !engine->busy() ||
	       QMessageBox::question(this, tr("Quit OBS Director?"),
				     tr("A video is being made. If you quit, it carries on from where it was "
					"the next time OBS Director starts.")) == QMessageBox::Yes;
}

void SettingsPage::restoreBackup(const QString &file)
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
	connect(box, &QMessageBox::buttonClicked, this, [this, go, file](QAbstractButton *b) {
		if (b != go)
			return;
		QString why;
		if (!BoothBackup::restore(file, &why)) {
			QMessageBox::warning(this, tr("Couldn't restore"), why);
			return;
		}
		/* start afresh on what came back */
		QProcess::startDetached(QApplication::applicationFilePath(), {});
		emit restart();
	});
	box->open();
}
