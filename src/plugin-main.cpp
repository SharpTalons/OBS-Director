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

#include <QDateTime>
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

/* Tools > OBS Director: how to connect, this PC's address, and the phones allowed to connect. */
static void showConnectInfo(void *)
{
	if (!server)
		return;
	auto *main = static_cast<QMainWindow *>(obs_frontend_get_main_window());
	QDialog dlg(main);
	dlg.setWindowTitle(text("OBSDirector"));
	dlg.setMinimumWidth(420);
	auto *root = new QVBoxLayout(&dlg);

	auto *intro = new QLabel(text("OBSDirector.Tools.Intro"), &dlg);
	intro->setWordWrap(true);
	root->addWidget(intro);

	auto *form = new QFormLayout();
	form->addRow(text("OBSDirector.Tools.PcName"), new QLabel(server->pcName(), &dlg));
	auto *addr = new QLabel(&dlg);
	addr->setTextInteractionFlags(Qt::TextSelectableByMouse);
	auto showAddress = [addr]() {
		const QString a = server->advertisedAddress();
		addr->setText(a.isEmpty() ? text("OBSDirector.Tools.NoNetwork") : a);
	};
	showAddress();
	QObject::connect(server, &DirectorServer::addressChanged, &dlg, showAddress);
	form->addRow(text("OBSDirector.Tools.Address"), addr);
	auto *web = new QLabel(&dlg);
	web->setTextFormat(Qt::RichText);
	web->setOpenExternalLinks(true);
	web->setTextInteractionFlags(Qt::TextBrowserInteraction);
	auto showWeb = [web]() {
		const QString w = server->webAddress();
		web->setText(w.isEmpty() ? text("OBSDirector.Tools.NoNetwork")
					 : QStringLiteral("<a href=\"%1\">%1</a>").arg(w.toHtmlEscaped()));
	};
	showWeb();
	QObject::connect(server, &DirectorServer::addressChanged, &dlg, showWeb);
	/* the link as a QR code: a phone's camera scans it to open the browser version */
	auto *qrButton = new QPushButton(text("OBSDirector.Tools.QrCode"), &dlg);
	qrButton->setEnabled(!server->webAddress().isEmpty());
	QObject::connect(server, &DirectorServer::addressChanged, qrButton,
			 [qrButton] { qrButton->setEnabled(!server->webAddress().isEmpty()); });
	QObject::connect(qrButton, &QPushButton::clicked, &dlg, [&dlg] {
		const QString w = server->webAddress();
		if (w.isEmpty())
			return;
		QDialog q(&dlg);
		q.setWindowTitle(text("OBSDirector.Tools.QrTitle"));
		auto *qv = new QVBoxLayout(&q);
		qv->setSpacing(10);
		auto *how = new QLabel(text("OBSDirector.Tools.QrHow"), &q);
		how->setWordWrap(true);
		how->setMaximumWidth(300);
		qv->addWidget(how);
		auto *code = new QLabel(&q);
		code->setPixmap(qrPixmap(w, 300, q.devicePixelRatioF()));
		code->setFixedSize(300, 300);
		code->setAccessibleName(w);
		qv->addWidget(code, 0, Qt::AlignHCenter);
		auto *link = new QLabel(w, &q);
		link->setAlignment(Qt::AlignCenter);
		link->setTextInteractionFlags(Qt::TextSelectableByMouse);
		qv->addWidget(link);
		auto *close = new QPushButton(text("OBSDirector.Tools.Close"), &q);
		QObject::connect(close, &QPushButton::clicked, &q, &QDialog::accept);
		qv->addWidget(close, 0, Qt::AlignRight);
		q.exec();
	});
	auto *webRow = new QHBoxLayout();
	webRow->addWidget(web, 1);
	webRow->addWidget(qrButton);
	form->addRow(text("OBSDirector.Tools.InBrowser"), webRow);
	{
		/* the version, and every release (installers, phone app, what changed) on GitHub */
		auto *version =
			new QLabel(QStringLiteral("%1 &nbsp;·&nbsp; <a href=\"%2\">%3</a>")
					   .arg(QString::fromUtf8(PLUGIN_VERSION),
						QStringLiteral("https://github.com/SharpTalons/OBS-Director/releases"),
						text("OBSDirector.Tools.Releases").toHtmlEscaped()),
				   &dlg);
		version->setTextFormat(Qt::RichText);
		version->setOpenExternalLinks(true);
		version->setToolTip(QStringLiteral("https://github.com/SharpTalons/OBS-Director/releases"));
		form->addRow(text("OBSDirector.Tools.Plugin"), version);
	}
	{
		/* the AAC copies made when recordings stop: how long they are kept, and the space they take */
		auto *keepRow = new QHBoxLayout();
		auto *keep = new QComboBox(&dlg);
		const int days[] = {7, 30, 0};
		keep->addItem(text("OBSDirector.Tools.Keep7"), 7);
		keep->addItem(text("OBSDirector.Tools.Keep30"), 30);
		keep->addItem(text("OBSDirector.Tools.KeepForever"), 0);
		for (int i = 0; i < 3; i++)
			if (days[i] == server->keepAacDays())
				keep->setCurrentIndex(i);
		auto *space = new QLabel(&dlg);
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
		keepRow->addWidget(keep);
		keepRow->addWidget(space, 1);
		form->addRow(text("OBSDirector.Tools.Keep"), keepRow);
	}
	if (updates) {
		/* updates: how the last check went, Check now, and the daily check on or off */
		auto *updateRow = new QHBoxLayout();
		auto *updateStatus = new QLabel(updates->status(), &dlg);
		updateStatus->setWordWrap(true);
		auto *checkNow = new QPushButton(text("OBSDirector.Update.CheckNow"), &dlg);
		updateRow->addWidget(updateStatus, 1);
		updateRow->addWidget(checkNow);
		form->addRow(text("OBSDirector.Update.Row"), updateRow);
		auto *autoCheck = new QCheckBox(text("OBSDirector.Update.Auto"), &dlg);
		autoCheck->setChecked(updates->autoCheck());
		form->addRow(QString(), autoCheck);
		QObject::connect(updates, &UpdateCheck::statusChanged, updateStatus, &QLabel::setText);
		QObject::connect(checkNow, &QPushButton::clicked, &dlg, []() { updates->checkNow(); });
		QObject::connect(autoCheck, &QCheckBox::toggled, &dlg, [](bool on) { updates->setAutoCheck(on); });
	}
	root->addLayout(form);

	auto *heading = new QLabel(text("OBSDirector.Tools.Allowed"), &dlg);
	heading->setStyleSheet("font-weight: 600; margin-top: 8px;");
	root->addWidget(heading);
	auto *list = new QListWidget(&dlg);
	list->setMinimumHeight(110);
	root->addWidget(list);
	auto *empty = new QLabel(text("OBSDirector.Tools.NoneYet"), &dlg);
	empty->setWordWrap(true);
	root->addWidget(empty);

	auto *removeRow = new QHBoxLayout();
	auto *remove = new QPushButton(text("OBSDirector.Tools.Remove"), &dlg);
	auto *removeAll = new QPushButton(text("OBSDirector.Tools.RemoveAll"), &dlg);
	/* one device at a time may start and stop the recording: chosen here, on the desk */
	auto *makeController = new QPushButton(text("OBSDirector.Tools.MakeController"), &dlg);
	auto *anyoneControls = new QPushButton(text("OBSDirector.Tools.AnyoneControls"), &dlg);
	removeRow->addWidget(makeController);
	removeRow->addWidget(anyoneControls);
	removeRow->addWidget(remove);
	removeRow->addWidget(removeAll);
	removeRow->addStretch(1);
	root->addLayout(removeRow);
	/* with no controller chosen, nobody's clip list is saved beside the recording */
	auto *noController = new QLabel(text("OBSDirector.Tools.NoControllerClipList"), &dlg);
	noController->setWordWrap(true);
	root->addWidget(noController);

	auto refresh = [list, empty, remove, removeAll, makeController, anyoneControls, noController]() {
		list->clear();
		const QString controller = server->controller();
		for (const auto &t : server->trustedDevices()) {
			QString when = t.approvedAt ? QDateTime::fromMSecsSinceEpoch(t.approvedAt)
							      .toString(QStringLiteral("d MMM yyyy"))
						    : QString();
			QString line = when.isEmpty() ? t.name
						      : t.name + QStringLiteral("  ·  ") +
								text("OBSDirector.Tools.AllowedOn").arg(when);
			if (t.id == controller)
				line += QStringLiteral("  ·  ") + text("OBSDirector.Tools.Controls");
			auto *item = new QListWidgetItem(line, list);
			item->setData(Qt::UserRole, t.id);
			item->setData(Qt::AccessibleTextRole, line);
		}
		bool none = list->count() == 0;
		list->setVisible(!none);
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

	/* normal text colour: OBS's dark themes make palette(mid) too faint to read */
	auto *note = new QLabel(text("OBSDirector.Tools.Note"), &dlg);
	note->setWordWrap(true);
	root->addWidget(note);

	auto *buttons = new QHBoxLayout();
	auto *close = new QPushButton(text("OBSDirector.Tools.Close"), &dlg);
	buttons->addStretch(1);
	buttons->addWidget(close);
	root->addLayout(buttons);
	QObject::connect(close, &QPushButton::clicked, &dlg, &QDialog::accept);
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
