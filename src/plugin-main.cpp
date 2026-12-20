/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License along
with this program. If not, see <https://www.gnu.org/licenses/>
*/

#include <obs-frontend-api.h>
#include <obs-module.h>
#include <plugin-support.h>

#include "desk-dock.hpp"
#include "update-check.hpp"
#include "director-server.hpp"
#include "video-preview.hpp"
#include "qr-image.hpp"
#include "booth-lists.hpp"
#include "ui-kit.hpp"

#include <QClipboard>
#include <QDir>
#include <QFileInfo>
#include <QProcess>
#include <QDateTime>
#include <QGuiApplication>
#include <QPainter>
#include <QScrollArea>
#include <QCheckBox>
#include <QComboBox>
#include <QDialog>
#include <QFormLayout>
#include <QHBoxLayout>
#include <QLabel>
#include <QListWidget>
#include <QMainWindow>
#include <QMessageBox>
#include <QPushButton>
#include <QVBoxLayout>

OBS_DECLARE_MODULE()
OBS_MODULE_USE_DEFAULT_LOCALE(PLUGIN_NAME, "en-US")

static DirectorServer *server = nullptr;
static DeskDock *dock = nullptr;
static UpdateCheck *updates = nullptr;

/* A string from data/locale, so the Tools window can be translated like the rest of OBS. */
static QString text(const char *key)
{
	return QString::fromUtf8(obs_module_text(key));
}

/* the PC app's look for the plugin's own windows: its style sheet, plus the parts only they use */
static QString lookSheet()
{
	return Kit::appSheet() + Kit::sheet(R"(
QListWidget#devices { background: transparent; border: none; outline: none; }
QListWidget#devices::item { padding: 8px 12px; border-top: 1px solid {divider}; color: {text}; }
QListWidget#devices::item:selected { background: {selRow}; color: {text}; }
QComboBox { background: {field}; color: {text}; border: 1px solid {line}; border-radius: 8px; padding: 4px 10px;
	min-height: 24px; }
QComboBox QAbstractItemView { background: {menu}; color: {text}; selection-background-color: {control}; }
QLabel a { color: {blue}; }
)");
}

/* a round picture: a person's phone or browser, or the app's own mark */
static QIcon roundIcon(const QString &glyph, const QColor &bg, const QColor &fg, int size = 36)
{
	return QIcon(Kit::roundGlyph(glyph, bg, fg, size));
}

/* a card with its title row; rows go in the returned layout */
static QVBoxLayout *toolCard(QVBoxLayout *root, QWidget *parent, const QString &title, QLabel **count = nullptr)
{
	auto *c = Kit::card(parent);
	auto *v = new QVBoxLayout(c);
	v->setContentsMargins(0, 0, 0, 0);
	v->setSpacing(0);
	auto *head = Kit::cardHead(c);
	auto *h = new QHBoxLayout(head);
	h->setContentsMargins(16, 11, 16, 11);
	h->addWidget(Kit::label(title, "b15", head));
	if (count) {
		*count = Kit::label(QString(), "cnt", head);
		h->addWidget(*count);
	}
	h->addStretch(1);
	v->addWidget(head);
	root->addWidget(c);
	return v;
}

/* one row of a card: a title, the line under it, and what sits on the right */
static QFrame *toolRow(QVBoxLayout *card, const QString &title, QWidget *under, QLayout *right = nullptr,
		       bool last = false)
{
	auto *r = Kit::cardRow(card->parentWidget());
	if (last)
		r->setProperty("last", true);
	auto *h = new QHBoxLayout(r);
	h->setContentsMargins(16, 10, 16, 10);
	h->setSpacing(10);
	auto *words = new QVBoxLayout;
	words->setSpacing(1);
	words->addWidget(Kit::label(title, "b14", r));
	if (under) {
		under->setParent(r);
		words->addWidget(under);
	}
	h->addLayout(words, 1);
	if (right)
		h->addLayout(right);
	card->addWidget(r);
	return r;
}

/* Tools > OBS Director: how to connect, this PC's address, and the phones allowed to connect. */
/* The OBS Director PC app, installed next to the plugin (obs-director\clip-cutter). Started
 * without --background it opens its window; if it already runs, it brings that window forward. */
static QString pcAppExe()
{
	const char *bin = obs_get_module_binary_path(obs_current_module());
	if (!bin)
		return {};
	const QString exe = QFileInfo(QString::fromUtf8(bin)).absoluteDir().filePath("clip-cutter/clip-cutter.exe");
	return QFileInfo::exists(exe) ? exe : QString();
}

static void openPcApp(void * = nullptr)
{
	const QString exe = pcAppExe();
	if (exe.isEmpty() || !QProcess::startDetached(exe, {})) {
		obs_log(LOG_WARNING, "could not open the OBS Director PC app (%s)", qUtf8Printable(exe));
		QMessageBox::warning(static_cast<QMainWindow *>(obs_frontend_get_main_window()), text("OBSDirector"),
				     text("OBSDirector.Tools.NoPcApp"));
	}
}

static void showConnectInfo(void *)
{
	if (!server)
		return;
	auto *main = static_cast<QMainWindow *>(obs_frontend_get_main_window());
	QDialog dlg(main);
	dlg.setWindowTitle(text("OBSDirector"));
	dlg.setStyleSheet(lookSheet());
	dlg.setMinimumWidth(680);
	auto *outer = new QVBoxLayout(&dlg);
	outer->setContentsMargins(0, 0, 0, 0);
	auto *scrollArea = new QScrollArea(&dlg);
	scrollArea->setWidgetResizable(true);
	scrollArea->setFrameShape(QFrame::NoFrame);
	scrollArea->setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
	auto *page = new QWidget(scrollArea);
	page->setObjectName("page");
	auto *root = new QVBoxLayout(page);
	root->setContentsMargins(20, 18, 20, 12);
	root->setSpacing(12);
	scrollArea->setWidget(page);
	outer->addWidget(scrollArea, 1);

	/* the app's mark, its name and version */
	{
		auto *head = new QHBoxLayout;
		head->setSpacing(12);
		auto *mark = new QLabel(page);
		mark->setPixmap(roundIcon("movie", Kit::lvSession, Kit::lvSessionInk, 44).pixmap(44, 44));
		head->addWidget(mark);
		auto *words = new QVBoxLayout;
		words->setSpacing(0);
		words->addWidget(Kit::label(text("OBSDirector"), "h1", page));
		auto *version =
			new QLabel(QStringLiteral("%1 %2 &nbsp;·&nbsp; <a href=\"%3\">%4</a>")
					   .arg(text("OBSDirector.Tools.Plugin").toHtmlEscaped(),
						QString::fromUtf8(PLUGIN_VERSION),
						QStringLiteral("https://github.com/SharpTalons/OBS-Director/releases"),
						text("OBSDirector.Tools.Releases").toHtmlEscaped()),
				   page);
		version->setProperty("r", "sub13");
		version->setTextFormat(Qt::RichText);
		version->setOpenExternalLinks(true);
		version->setToolTip(QStringLiteral("https://github.com/SharpTalons/OBS-Director/releases"));
		words->addWidget(version);
		head->addLayout(words, 1);
		/* the PC app: videos, the waiting list and users, in its own window */
		auto *pcApp = Kit::button(text("OBSDirector.Tools.OpenPcApp"), "p", page);
		pcApp->setEnabled(!pcAppExe().isEmpty());
		QObject::connect(pcApp, &QPushButton::clicked, &dlg, [] { openPcApp(); });
		head->addWidget(pcApp, 0, Qt::AlignVCenter);
		root->addLayout(head);
		auto *intro = Kit::label(text("OBSDirector.Tools.Intro"), "sub13", page);
		intro->setWordWrap(true);
		root->addWidget(intro);
	}

	/* connect: this PC, its address and the browser link with its QR code */
	{
		QVBoxLayout *card = toolCard(root, page, text("OBSDirector.Tools.Connect"));
		auto *addr = Kit::label(QString(), "sub", nullptr);
		addr->setTextInteractionFlags(Qt::TextSelectableByMouse);
		auto showAddress = [addr]() {
			const QString a = server->advertisedAddress();
			addr->setText(server->pcName() + QStringLiteral("  ·  ") +
				      (a.isEmpty() ? text("OBSDirector.Tools.NoNetwork") : a));
		};
		showAddress();
		QObject::connect(server, &DirectorServer::addressChanged, &dlg, showAddress);
		toolRow(card, text("OBSDirector.Tools.ThisPc"), addr);

		auto *web = Kit::label(QString(), "link", nullptr);
		web->setTextInteractionFlags(Qt::TextSelectableByMouse);
		auto *buttons = new QHBoxLayout;
		buttons->setSpacing(8);
		auto *copy = Kit::button(text("OBSDirector.Tools.Copy"), "o", page);
		auto *qrButton = Kit::button(text("OBSDirector.Tools.QrCode"), "p", page, "qr");
		buttons->addWidget(copy);
		buttons->addWidget(qrButton);
		auto showWeb = [web, copy, qrButton]() {
			const QString w = server->webAddress();
			web->setText(w.isEmpty() ? text("OBSDirector.Tools.NoNetwork") : w);
			copy->setEnabled(!w.isEmpty());
			qrButton->setEnabled(!w.isEmpty());
		};
		showWeb();
		QObject::connect(server, &DirectorServer::addressChanged, &dlg, showWeb);
		QObject::connect(copy, &QPushButton::clicked, &dlg, [copy] {
			QGuiApplication::clipboard()->setText(server->webAddress());
			copy->setText(text("OBSDirector.Tools.Copied"));
		});
		/* the link as a QR code: a phone's camera scans it to open the browser version */
		QObject::connect(qrButton, &QPushButton::clicked, &dlg, [&dlg] {
			const QString w = server->webAddress();
			if (w.isEmpty())
				return;
			QDialog q(&dlg);
			q.setWindowTitle(text("OBSDirector.Tools.QrTitle"));
			q.setStyleSheet(lookSheet());
			auto *qv = new QVBoxLayout(&q);
			qv->setContentsMargins(24, 20, 24, 20);
			qv->setSpacing(12);
			qv->addWidget(Kit::label(text("OBSDirector.Tools.QrTitle"), "h1", &q));
			auto *how = Kit::label(text("OBSDirector.Tools.QrHow"), "sub13", &q);
			how->setWordWrap(true);
			how->setMaximumWidth(320);
			qv->addWidget(how);
			auto *code = new QLabel(&q);
			code->setPixmap(qrPixmap(w, 320, q.devicePixelRatioF()));
			code->setFixedSize(320, 320);
			code->setAccessibleName(w);
			qv->addWidget(code, 0, Qt::AlignHCenter);
			auto *link = Kit::label(w, "link", &q);
			link->setAlignment(Qt::AlignCenter);
			link->setTextInteractionFlags(Qt::TextSelectableByMouse);
			qv->addWidget(link);
			auto *close = Kit::button(text("OBSDirector.Tools.Close"), "o", &q);
			QObject::connect(close, &QPushButton::clicked, &q, &QDialog::accept);
			qv->addWidget(close, 0, Qt::AlignRight);
			q.exec();
		});
		toolRow(card, text("OBSDirector.Tools.InBrowser"), web, buttons);

		/* the booth's PIN: a new phone or browser gives it before OBS asks to allow it; the PC app
		 * sets the same one (both keep it in the booth folder) */
		auto *pinLine = Kit::label(QString(), "sub", nullptr);
		pinLine->setWordWrap(true);
		auto *pinButtons = new QHBoxLayout;
		pinButtons->setSpacing(8);
		auto *pinOff = Kit::button(text("OBSDirector.Tools.PinOff"), "o", page);
		auto *pinSet = Kit::button(text("OBSDirector.Tools.SetPin"), "p", page, "lock");
		pinButtons->addWidget(pinOff);
		pinButtons->addWidget(pinSet);
		auto showPin = [pinLine, pinOff, pinSet]() {
			const bool on = BoothPin::isSet();
			pinLine->setText(Kit::pinState(on));
			pinOff->setVisible(on);
			pinSet->setText(text(on ? "OBSDirector.Tools.ChangePin" : "OBSDirector.Tools.SetPin"));
		};
		showPin();
		QObject::connect(pinSet, &QPushButton::clicked, &dlg, [&dlg, showPin] {
			const QString pin = Kit::askNewPin(&dlg);
			if (!pin.isEmpty() && BoothPin::set(pin))
				obs_log(LOG_INFO, "the booth PIN was set");
			showPin();
		});
		QObject::connect(pinOff, &QPushButton::clicked, &dlg, [showPin] {
			BoothPin::clear();
			obs_log(LOG_INFO, "the booth PIN was turned off");
			showPin();
		});
		toolRow(card, text("OBSDirector.Tools.Pin"), pinLine, pinButtons, true);
	}

	/* the phones and browsers allowed to connect, and who controls the recording */
	QLabel *count = nullptr;
	QVBoxLayout *devCard = toolCard(root, page, text("OBSDirector.Tools.Allowed"), &count);
	auto *list = new QListWidget(page);
	list->setObjectName("devices");
	list->setIconSize(QSize(32, 32));
	list->setSelectionMode(QAbstractItemView::ExtendedSelection);
	list->setMinimumHeight(120);
	devCard->addWidget(list);
	auto *empty = Kit::label(text("OBSDirector.Tools.NoneYet"), "sub13", page);
	empty->setWordWrap(true);
	empty->setContentsMargins(16, 12, 16, 12);
	devCard->addWidget(empty);
	auto *noController = Kit::label(text("OBSDirector.Tools.NoControllerClipList"), "wait", page);
	noController->setWordWrap(true);
	noController->setContentsMargins(16, 4, 16, 4);
	noController->setStyleSheet("font-size: 13px;");
	devCard->addWidget(noController);
	auto *actions = Kit::cardRow(page);
	actions->setProperty("last", true);
	auto *removeRow = new QHBoxLayout(actions);
	removeRow->setContentsMargins(12, 10, 12, 12);
	removeRow->setSpacing(8);
	/* one device at a time may start and stop the recording: chosen here, on the desk */
	auto *makeController = Kit::button(text("OBSDirector.Tools.MakeController"), "", page, "star");
	auto *anyoneControls = Kit::button(text("OBSDirector.Tools.AnyoneControls"), "o", page);
	auto *remove = Kit::button(text("OBSDirector.Tools.Remove"), "danger", page);
	auto *removeAll = Kit::button(text("OBSDirector.Tools.RemoveAll"), "danger", page);
	removeRow->addWidget(makeController);
	removeRow->addWidget(anyoneControls);
	removeRow->addStretch(1);
	removeRow->addWidget(remove);
	removeRow->addWidget(removeAll);
	devCard->addWidget(actions);

	auto refresh = [list, empty, count, remove, removeAll, makeController, anyoneControls, noController]() {
		list->clear();
		const QString controller = server->controller();
		const auto devices = server->trustedDevices();
		for (const auto &t : devices) {
			QString when = t.approvedAt ? QDateTime::fromMSecsSinceEpoch(t.approvedAt)
							      .toString(QStringLiteral("d MMM yyyy"))
						    : QString();
			QString line = t.name;
			if (t.id == controller)
				line += QStringLiteral("  ·  ") + text("OBSDirector.Tools.Controls");
			if (!when.isEmpty())
				line += QStringLiteral("\n") + text("OBSDirector.Tools.AllowedOn").arg(when);
			auto *item = new QListWidgetItem(line, list);
			const bool ctl = t.id == controller;
			item->setIcon(roundIcon(ctl ? "star" : "person", ctl ? Kit::lvSession : Kit::sec,
						ctl ? Kit::lvSessionInk : Kit::onSec));
			item->setData(Qt::UserRole, t.id);
			item->setData(Qt::AccessibleTextRole, line);
		}
		count->setText(devices.isEmpty() ? QString() : QString::number(devices.size()));
		bool none = list->count() == 0;
		list->setVisible(!none);
		list->setFixedHeight(qBound(120, list->count() * 54 + 4, 300));
		empty->setVisible(none);
		remove->setEnabled(false);
		removeAll->setEnabled(!none);
		makeController->setEnabled(false);
		anyoneControls->setEnabled(!controller.isEmpty());
		noController->setVisible(!none && controller.isEmpty());
	};
	refresh();
	QObject::connect(server, &DirectorServer::devicesChanged, &dlg, refresh);
	QObject::connect(list, &QListWidget::itemSelectionChanged, &dlg, [list, remove, makeController]() {
		const auto sel = list->selectedItems();
		remove->setEnabled(!sel.isEmpty());
		makeController->setEnabled(sel.size() == 1 &&
					   sel.first()->data(Qt::UserRole).toString() != server->controller());
	});
	QObject::connect(makeController, &QPushButton::clicked, &dlg, [list]() {
		const auto sel = list->selectedItems();
		if (sel.size() == 1)
			server->setController(sel.first()->data(Qt::UserRole).toString());
	});
	QObject::connect(anyoneControls, &QPushButton::clicked, &dlg, []() { server->setController(QString()); });
	QObject::connect(remove, &QPushButton::clicked, &dlg, [list]() {
		for (auto *item : list->selectedItems())
			server->forgetDevice(item->data(Qt::UserRole).toString());
	});
	QObject::connect(removeAll, &QPushButton::clicked, &dlg, [&dlg]() {
		if (QMessageBox::question(&dlg, text("OBSDirector"), text("OBSDirector.Tools.RemoveAllQuestion")) ==
		    QMessageBox::Yes)
			server->forgetAllDevices();
	});

	/* recordings and updates */
	{
		QVBoxLayout *card = toolCard(root, page, text("OBSDirector.Tools.Settings"));
		/* the AAC copies made when recordings stop: how long they are kept, and the space they take */
		auto *keep = new QComboBox(page);
		const int days[] = {7, 30, 0};
		keep->addItem(text("OBSDirector.Tools.Keep7"), 7);
		keep->addItem(text("OBSDirector.Tools.Keep30"), 30);
		keep->addItem(text("OBSDirector.Tools.KeepForever"), 0);
		for (int i = 0; i < 3; i++)
			if (days[i] == server->keepAacDays())
				keep->setCurrentIndex(i);
		auto *space = Kit::label(QString(), "sub", nullptr);
		space->setWordWrap(true);
		auto showSpace = [space]() {
			const double mb = double(server->aacCopiesBytes()) / (1024.0 * 1024.0);
			space->setText(mb >= 1024 ? text("OBSDirector.Tools.KeepSpaceGB").arg(mb / 1024.0, 0, 'f', 1)
						  : text("OBSDirector.Tools.KeepSpaceMB").arg(mb, 0, 'f', 0));
		};
		showSpace();
		QObject::connect(keep, &QComboBox::currentIndexChanged, &dlg, [keep, showSpace](int) {
			server->setKeepAacDays(keep->currentData().toInt());
			showSpace();
		});
		auto *keepRight = new QHBoxLayout;
		keepRight->addWidget(keep);
		toolRow(card, text("OBSDirector.Tools.Keep"), space, keepRight, !updates);
		if (updates) {
			/* updates: how the last check went, Check now, and the daily check on or off */
			auto *updateStatus = Kit::label(updates->status(), "sub", nullptr);
			updateStatus->setWordWrap(true);
			auto *checkNow = Kit::button(text("OBSDirector.Update.CheckNow"), "o", page);
			auto *updRight = new QHBoxLayout;
			updRight->addWidget(checkNow);
			toolRow(card, text("OBSDirector.Update.Row"), updateStatus, updRight);
			auto *autoCheck = new Kit::Toggle(page);
			autoCheck->setChecked(updates->autoCheck());
			autoCheck->setAccessibleName(text("OBSDirector.Update.Auto"));
			auto *autoRight = new QHBoxLayout;
			autoRight->addWidget(autoCheck);
			auto *autoWords = Kit::label(text("OBSDirector.Update.Auto"), "sub", nullptr);
			autoWords->setWordWrap(true);
			toolRow(card, text("OBSDirector.Update.AutoRow"), autoWords, autoRight, true);
			QObject::connect(updates, &UpdateCheck::statusChanged, updateStatus, &QLabel::setText);
			QObject::connect(checkNow, &QPushButton::clicked, &dlg, []() { updates->checkNow(); });
			QObject::connect(autoCheck, &QAbstractButton::toggled, &dlg,
					 [](bool on) { updates->setAutoCheck(on); });
		}
	}

	auto *note = Kit::label(text("OBSDirector.Tools.Note"), "sub13", page);
	note->setWordWrap(true);
	root->addWidget(note);
	root->addStretch(1);

	auto *buttons = new QHBoxLayout();
	buttons->setContentsMargins(20, 10, 20, 16);
	auto *close = Kit::button(text("OBSDirector.Tools.Close"), "p", &dlg);
	buttons->addStretch(1);
	buttons->addWidget(close);
	outer->addLayout(buttons);
	QObject::connect(close, &QPushButton::clicked, &dlg, &QDialog::accept);
	dlg.resize(720, 820);
	Kit::darkTitleBar(&dlg);
	dlg.exec();
}

static void onFrontendEvent(enum obs_frontend_event event, void *)
{
	switch (event) {
	case OBS_FRONTEND_EVENT_FINISHED_LOADING: {
		auto *main = static_cast<QMainWindow *>(obs_frontend_get_main_window());
		dock = new DeskDock(main);
		if (!obs_frontend_add_dock_by_id("obs-director-desk", obs_module_text("OBSDirector.Dock"), dock))
			obs_log(LOG_WARNING, "could not add the desk dock");
		server = new DirectorServer(dock);
		obs_frontend_add_tools_menu_item(obs_module_text("OBSDirector.Tools"), showConnectInfo, nullptr);
		obs_frontend_add_tools_menu_item(obs_module_text("OBSDirector.Tools.OpenPcApp"), openPcApp, nullptr);
		updates = new UpdateCheck(
			[](const QString &line) {
				if (dock)
					dock->addFeed(line);
			},
			main);
		updates->checkSoon();
		break;
	}
	case OBS_FRONTEND_EVENT_EXIT:
		delete server;
		server = nullptr;
		break;
	default:
		if (server)
			server->handleFrontendEvent(event);
		/* an update held back during a stream or recording is offered once both have stopped */
		if (updates &&
		    (event == OBS_FRONTEND_EVENT_RECORDING_STOPPED || event == OBS_FRONTEND_EVENT_STREAMING_STOPPED))
			updates->obsIdle();
		break;
	}
}

bool obs_module_load(void)
{
	VideoPreview::registerOutput();
	obs_frontend_add_event_callback(onFrontendEvent, nullptr);
	obs_log(LOG_INFO, "plugin loaded (version %s)", PLUGIN_VERSION);
	return true;
}

void obs_module_unload(void)
{
	obs_frontend_remove_event_callback(onFrontendEvent, nullptr);
	delete server;
	server = nullptr;
	obs_log(LOG_INFO, "plugin unloaded");
}
