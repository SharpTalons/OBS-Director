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

#include <QButtonGroup>
#include <QClipboard>
#include <QDateTime>
#include <QDialog>
#include <QDir>
#include <QFileInfo>
#include <QGuiApplication>
#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QMainWindow>
#include <QMenu>
#include <QMessageBox>
#include <QPointer>
#include <QProcess>
#include <QPushButton>
#include <QScrollArea>
#include <QStyle>
#include <QTextDocument>
#include <QTimer>
#include <QVBoxLayout>

OBS_DECLARE_MODULE()
OBS_MODULE_USE_DEFAULT_LOCALE(PLUGIN_NAME, "en-US")

static DirectorServer *server = nullptr;
static DeskDock *dock = nullptr;
static UpdateCheck *updates = nullptr;
/* OBS is closing: no more boxes or dock lines */
static bool exiting = false;

/* A string from data/locale, so the Tools window can be translated like the rest of OBS. */
static QString text(const char *key)
{
	return QString::fromUtf8(obs_module_text(key));
}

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

static void openPcApp()
{
	const QString exe = pcAppExe();
	if (exe.isEmpty() || !QProcess::startDetached(exe, {})) {
		obs_log(LOG_WARNING, "could not open the OBS Director PC app (%s)", qUtf8Printable(exe));
		/* said in a box that doesn't hold OBS up */
		auto *box = new QMessageBox(static_cast<QMainWindow *>(obs_frontend_get_main_window()));
		box->setWindowTitle(text("OBSDirector"));
		box->setTextFormat(Qt::PlainText);
		box->setText(text("OBSDirector.Tools.NoPcApp"));
		QPushButton *ok = box->addButton(text("OBSDirector.Tools.Ok"), QMessageBox::AcceptRole);
		ObsLook::dressBox(box, QStringLiteral("pc"), false, ok);
		box->setAttribute(Qt::WA_DeleteOnClose);
		box->show();
	}
}

/* The plugin's own windows: the PC app's style sheet, in OBS's grounds and text (ObsLook), plus
 * the parts only the Tools window uses. */
static QString lookSheet()
{
	/* one size, OBS's own (atObsSize): headings are told apart by weight and colour */
	return ObsLook::atObsSize(Kit::appSheet() + Kit::sheet(R"(
QWidget { font-size: 1px; }
QMenu::item { font-size: 1px; }
QToolTip { font-size: 1px; }
QDialog, QWidget#page { background: {ground}; }
QLabel[r="h1"] { font-weight: 700; }
QLabel[r="sect"] { font-weight: 600; color: {text2}; }
QFrame#connect { background: {bt}; border-radius: 20px; }
QFrame#connect QLabel { color: {onBt}; }
QFrame#connect QLabel[r="b18"] { font-weight: 600; }
QFrame#connect QLabel[r="addr"] { color: {blue}; font-weight: 700; }
QFrame#connect QPushButton { background: {sec}; color: {onSec}; min-height: {key}px; max-height: {key}px; border-radius: {half}px;
	padding: 0 16px; }
QFrame#connect QPushButton:disabled { background: {control}; color: {muted}; }
QLabel#qr { background: #ffffff; border-radius: 16px; }
QFrame#row { background: transparent; border-top: 1px solid {divider}; }
QLabel[r="ctl"] { color: {blue}; font-weight: 700; }
QLabel[r="wait"] { font-weight: 400; }
QPushButton { min-height: {key}px; max-height: {key}px; border-radius: {half}px; padding: 0 16px; }
QPushButton[k="p"] { padding: 0 20px; }
QPushButton[k="crumb"] { color: {blue}; font-weight: 600; }
QPushButton[k="kb"] { min-width: {key}px; max-width: {key}px; }
QPushButton[seg] { background: {surface2}; color: {text}; border-radius: 0; padding: 0 16px; font-weight: 500; }
QPushButton[seg]:hover { background: {control}; }
QPushButton[seg]:checked { background: {sec}; color: {onSec}; font-weight: 700; }
QPushButton[seg="first"] { border-top-left-radius: {half}px; border-bottom-left-radius: {half}px; }
QPushButton[seg="last"] { border-top-right-radius: {half}px; border-bottom-right-radius: {half}px; }
QPushButton:focus { border: 2px solid {text}; }
)"));
}

/* Enter in the window presses nothing by itself: every key is pressed on purpose */
static void noDefaultKeys(QWidget *w)
{
	for (QPushButton *b : w->findChildren<QPushButton *>())
		b->setAutoDefault(false);
}

/* a group's heading ("Allowed to connect", "This PC"), with room on its right */
static QHBoxLayout *sectionHead(QVBoxLayout *root, QWidget *page, const QString &title)
{
	auto *h = new QHBoxLayout;
	h->setContentsMargins(0, 10, 0, 6);
	auto *label = Kit::label(title, "sect", page);
	label->setIndent(0); /* its words start where the rows' words do */
	h->addWidget(label, 1, Qt::AlignVCenter);
	root->addLayout(h);
	return h;
}

/* one row of a group: a title, the line under it, and what sits on the right */
static QFrame *settingRow(QVBoxLayout *root, QWidget *page, const QString &title, QLabel *under, QLayout *right)
{
	auto *r = new QFrame(page);
	r->setObjectName("row");
	auto *h = new QHBoxLayout(r);
	h->setContentsMargins(0, 12, 0, 12);
	h->setSpacing(12);
	auto *words = new QVBoxLayout;
	words->setSpacing(2);
	words->addWidget(Kit::label(title, "b15", r));
	under->setParent(r);
	under->setWordWrap(true);
	words->addWidget(under);
	h->addLayout(words, 1);
	h->addLayout(right);
	root->addWidget(r);
	return r;
}

/* the date a device was allowed: "18 December", with the year when it isn't this one */
static QString allowedDay(qint64 ms)
{
	const QDate d = QDateTime::fromMSecsSinceEpoch(ms).date();
	return QLocale().toString(d, d.year() == QDate::currentDate().year() ? QStringLiteral("d MMMM")
									     : QStringLiteral("d MMMM yyyy"));
}

/* the open Tools window: Tools, OBS Director again brings it forward */
static QPointer<QDialog> toolsWindow;

/* Tools > OBS Director: the version and updates, how to connect, the devices allowed to connect
 * and who controls the recording, and this PC's settings. Not modal: OBS goes on working. */
static void showConnectInfo(void *)
{
	if (!server)
		return;
	if (toolsWindow) {
		toolsWindow->show();
		toolsWindow->raise();
		toolsWindow->activateWindow();
		return;
	}
	ObsLook::sync();
	auto *main = static_cast<QMainWindow *>(obs_frontend_get_main_window());
	auto *dlg = new QDialog(main);
	toolsWindow = dlg;
	dlg->setAttribute(Qt::WA_DeleteOnClose);
	dlg->setWindowTitle(text("OBSDirector"));
	dlg->setStyleSheet(lookSheet());
	auto *outer = new QVBoxLayout(dlg);
	outer->setContentsMargins(0, 0, 0, 0);
	auto *scrollArea = new QScrollArea(dlg);
	scrollArea->setWidgetResizable(true);
	scrollArea->setFrameShape(QFrame::NoFrame);
	auto *page = new QWidget(scrollArea);
	page->setObjectName("page");
	auto *root = new QVBoxLayout(page);
	root->setContentsMargins(28, 22, 28, 24);
	root->setSpacing(8);
	scrollArea->setWidget(page);
	outer->addWidget(scrollArea, 1);

	/* the name, the version and how the update check stands, and the PC app */
	auto *versionLine = Kit::label(QString(), "sub13", page);
	auto showVersion = [versionLine]() {
		QString line = text("OBSDirector.Tools.PluginLine").arg(QString::fromUtf8(PLUGIN_VERSION));
		if (updates)
			line += QStringLiteral(" · ") + updates->status();
		versionLine->setText(line);
	};
	showVersion();
	{
		auto *head = new QHBoxLayout;
		head->setSpacing(12);
		auto *words = new QVBoxLayout;
		words->setSpacing(2);
		words->addWidget(Kit::label(text("OBSDirector"), "h1", page));
		versionLine->setWordWrap(true);
		words->addWidget(versionLine);
		head->addLayout(words, 1);
		/* the PC app: videos, the waiting list and users, in its own window */
		auto *pcApp = Kit::button(text("OBSDirector.Tools.OpenPcApp"), "p", page);
		pcApp->setEnabled(!pcAppExe().isEmpty());
		if (!pcApp->isEnabled())
			pcApp->setToolTip(text("OBSDirector.Tools.NoPcApp"));
		QObject::connect(pcApp, &QPushButton::clicked, dlg, [] { openPcApp(); });
		head->addWidget(pcApp, 0, Qt::AlignTop);
		root->addLayout(head);
		root->addSpacing(10);
	}

	/* connect: the QR code at once, the address to type, and Copy */
	{
		auto *card = new QFrame(page);
		card->setObjectName("connect");
		auto *h = new QHBoxLayout(card);
		h->setContentsMargins(20, 20, 24, 20);
		h->setSpacing(24);
		auto *qr = new QLabel(card);
		qr->setObjectName("qr");
		qr->setFixedSize(168, 168);
		qr->setAlignment(Qt::AlignCenter);
		h->addWidget(qr, 0, Qt::AlignVCenter);
		auto *v = new QVBoxLayout;
		v->setSpacing(8);
		v->addStretch(1);
		auto *connectTitle = Kit::label(text("OBSDirector.Tools.Connect"), "b18", card);
		connectTitle->setWordWrap(true);
		v->addWidget(connectTitle);
		auto *how = Kit::label(QString(), "sub13", card);
		how->setWordWrap(true);
		v->addWidget(how);
		auto *addrRow = new QHBoxLayout;
		addrRow->setSpacing(12);
		auto *addr = Kit::label(QString(), "addr", card);
		addr->setTextInteractionFlags(Qt::TextSelectableByMouse);
		auto *copy = Kit::button(text("OBSDirector.Tools.Copy"), "", card);
		addrRow->addWidget(addr, 0, Qt::AlignVCenter);
		addrRow->addWidget(copy, 0, Qt::AlignVCenter);
		addrRow->addStretch(1);
		v->addLayout(addrRow);
		v->addStretch(1);
		h->addLayout(v, 1);
		root->addWidget(card);
		auto showAddress = [qr, how, addr, copy, card]() {
			const QString w = server->webAddress();
			/* no network: no code to scan yet, so say what comes first */
			how->setText(w.isEmpty() ? text("OBSDirector.Tools.ConnectHowNoNetwork")
						 : text("OBSDirector.Tools.ConnectHow").arg(server->pcName()));
			/* typed into a browser, the address works without http:// */
			addr->setText(w.isEmpty() ? text("OBSDirector.Tools.NoNetwork")
						  : QString(w).remove(QStringLiteral("http://")));
			/* no network: plain words, no key that can't do anything */
			addr->setProperty("r", w.isEmpty() ? "sub13" : "addr");
			addr->style()->unpolish(addr);
			addr->style()->polish(addr);
			copy->setVisible(!w.isEmpty());
			copy->setEnabled(!w.isEmpty());
			qr->setVisible(!w.isEmpty());
			if (!w.isEmpty()) {
				qr->setPixmap(qrPixmap(w, 148, qMax<qreal>(2.0, card->devicePixelRatioF())));
				qr->setAccessibleName(text("OBSDirector.Tools.QrName").arg(w));
			}
		};
		showAddress();
		QObject::connect(server, &DirectorServer::addressChanged, dlg, showAddress);
		QObject::connect(copy, &QPushButton::clicked, dlg, [copy] {
			QGuiApplication::clipboard()->setText(server->webAddress());
			copy->setText(text("OBSDirector.Tools.Copied"));
			QTimer::singleShot(2000, copy, [copy] { copy->setText(text("OBSDirector.Tools.Copy")); });
		});
	}

	/* the phones and browsers allowed to connect, and the one that controls the recording */
	QHBoxLayout *allowedHead = sectionHead(root, page, text("OBSDirector.Tools.Allowed"));
	auto *removeAll = Kit::button(text("OBSDirector.Tools.RemoveAll"), "crumb", page);
	allowedHead->addWidget(removeAll, 0, Qt::AlignVCenter);
	auto *devices = new QVBoxLayout;
	devices->setSpacing(0);
	root->addLayout(devices);
	auto *empty = Kit::label(text("OBSDirector.Tools.NoneYet"), "sub13", page);
	empty->setWordWrap(true);
	empty->setContentsMargins(0, 8, 0, 8);
	root->addWidget(empty);
	/* who may start and stop the recording, and the way back to everyone */
	auto *controlRow = new QFrame(page);
	controlRow->setObjectName("row");
	auto *controlLayout = new QHBoxLayout(controlRow);
	controlLayout->setContentsMargins(0, 10, 0, 10);
	controlLayout->setSpacing(12);
	auto *controlWords = Kit::label(QString(), "sub13", controlRow);
	controlWords->setWordWrap(true);
	auto *anyoneControls = Kit::button(text("OBSDirector.Tools.AnyoneControls"), "o", controlRow);
	controlLayout->addWidget(controlWords, 1);
	controlLayout->addWidget(anyoneControls, 0, Qt::AlignVCenter);
	root->addWidget(controlRow);
	QObject::connect(anyoneControls, &QPushButton::clicked, dlg, [] { server->setController(QString()); });
	QObject::connect(removeAll, &QPushButton::clicked, dlg, [dlg] {
		/* asked first; Cancel is the default */
		auto *box = new QMessageBox(dlg);
		box->setWindowTitle(text("OBSDirector"));
		box->setTextFormat(Qt::PlainText);
		box->setText(text("OBSDirector.Tools.RemoveAllQuestion"));
		QPushButton *yes = box->addButton(text("OBSDirector.Tools.RemoveAll"), QMessageBox::DestructiveRole);
		QPushButton *no = box->addButton(text("OBSDirector.Tools.Cancel"), QMessageBox::RejectRole);
		yes->setProperty("k", "danger");
		ObsLook::dressBox(box, QStringLiteral("person"), false, no);
		no->setProperty("k", "o");
		box->setDefaultButton(no);
		box->setEscapeButton(no);
		box->setAttribute(Qt::WA_DeleteOnClose);
		QObject::connect(box, &QMessageBox::buttonClicked, dlg, [yes](QAbstractButton *b) {
			if (b == yes && server)
				server->forgetAllDevices();
		});
		box->open();
	});

	auto refresh = [dlg, page, devices, empty, removeAll, controlRow, controlWords, anyoneControls]() {
		Kit::clear(devices);
		const QString controller = server->controller();
		const auto list = server->trustedDevices();
		QString controllerName;
		for (const auto &t : list) {
			const bool ctl = t.id == controller;
			if (ctl)
				controllerName = t.name;
			auto *row = new QFrame(page);
			row->setObjectName("row");
			auto *h = new QHBoxLayout(row);
			h->setContentsMargins(0, 12, 0, 12);
			h->setSpacing(14);
			auto *face = new QLabel(row);
			face->setPixmap(ObsLook::face(t.name, 40, qMax<qreal>(2.0, row->devicePixelRatioF())));
			face->setFixedSize(40, 40);
			h->addWidget(face);
			auto *words = new QVBoxLayout;
			words->setSpacing(2);
			words->addWidget(Kit::label(t.name, "b15", row));
			const QString line = ctl ? text("OBSDirector.Tools.Controls")
					     : t.approvedAt
						     ? text("OBSDirector.Tools.AllowedOn").arg(allowedDay(t.approvedAt))
						     : QString();
			if (!line.isEmpty())
				words->addWidget(Kit::label(line, "sub13", row));
			h->addLayout(words, 1);
			if (ctl) {
				h->addWidget(Kit::label(text("OBSDirector.Tools.Controller"), "ctl", row));
			} else {
				auto *make = Kit::button(text("OBSDirector.Tools.MakeController"), "", row);
				make->setAccessibleName(text("OBSDirector.Tools.MakeController") +
							QStringLiteral(": ") + t.name);
				const QString id = t.id;
				QObject::connect(make, &QPushButton::clicked, dlg, [id] { server->setController(id); });
				h->addWidget(make);
			}
			/* ⋮: Remove, and for the controller the way back to every device */
			auto *more = Kit::kebab(row);
			more->setAccessibleName(text("OBSDirector.Tools.More").arg(t.name));
			more->setToolTip(Qt::convertFromPlainText(more->accessibleName(), Qt::WhiteSpaceNormal));
			const QString id = t.id;
			QObject::connect(more, &QPushButton::clicked, dlg, [dlg, more, id, ctl] {
				auto *menu = new QMenu(dlg);
				menu->setAttribute(Qt::WA_DeleteOnClose);
				if (ctl)
					menu->addAction(text("OBSDirector.Tools.AnyoneControls"), dlg,
							[] { server->setController(QString()); });
				menu->addAction(text("OBSDirector.Tools.Remove"), dlg,
						[id] { server->forgetDevice(id); });
				menu->popup(more->mapToGlobal(QPoint(0, more->height())));
			});
			h->addWidget(more);
			row->setAccessibleName(t.name + QStringLiteral(". ") + line);
			devices->addWidget(row);
		}
		const bool none = list.isEmpty();
		empty->setVisible(none);
		removeAll->setVisible(!none);
		controlRow->setVisible(!none);
		/* no controller: every device may control, but no clip list is saved beside the recording */
		controlWords->setProperty("r", controller.isEmpty() ? "wait" : "sub13");
		controlWords->setText(controller.isEmpty()
					      ? text("OBSDirector.Tools.NoControllerClipList")
					      : text("OBSDirector.Tools.OnlyController").arg(controllerName));
		controlWords->style()->unpolish(controlWords);
		controlWords->style()->polish(controlWords);
		anyoneControls->setVisible(!controller.isEmpty());
		noDefaultKeys(page);
	};
	refresh();
	QObject::connect(server, &DirectorServer::devicesChanged, dlg, refresh);

	/* this PC: the booth's PIN, how long AAC copies stay, and updates */
	sectionHead(root, page, text("OBSDirector.Tools.ThisPc"));
	{
		/* the booth's PIN: a new phone or browser gives it before OBS asks to allow it; the PC app
		 * sets the same one (both keep it in the booth folder) */
		auto *pinLine = Kit::label(QString(), "sub13", nullptr);
		auto *pinButtons = new QHBoxLayout;
		pinButtons->setSpacing(8);
		auto *pinOff = Kit::button(text("OBSDirector.Tools.PinOff"), "crumb", page);
		auto *pinSet = Kit::button(text("OBSDirector.Tools.SetPin"), "", page);
		pinButtons->addWidget(pinOff, 0, Qt::AlignVCenter);
		pinButtons->addWidget(pinSet, 0, Qt::AlignVCenter);
		auto showPin = [pinLine, pinOff, pinSet]() {
			const bool on = BoothPin::isSet();
			pinLine->setText(Kit::pinState(on));
			pinOff->setVisible(on);
			pinSet->setText(text(on ? "OBSDirector.Tools.ChangePin" : "OBSDirector.Tools.SetPin"));
		};
		showPin();
		QObject::connect(pinSet, &QPushButton::clicked, dlg, [dlg, showPin] {
			const QString pin = Kit::askNewPin(dlg, [](QDialog *d) {
				/* the fields have a sheet of their own: OBS's size for them too */
				auto size = [d] {
					for (QLineEdit *e : d->findChildren<QLineEdit *>())
						e->setStyleSheet(ObsLook::atObsSize(e->styleSheet()));
				};
				size();
				ObsLook::follow(d, size);
				/* wide enough for its words at OBS's size */
				d->setMinimumWidth(QFontMetrics(ObsLook::font()).height() * 22);
				for (QLabel *l : d->findChildren<QLabel *>())
					l->setMaximumWidth(QWIDGETSIZE_MAX);
				ObsLook::keepOnScreen(d);
			});
			if (!pin.isEmpty() && BoothPin::set(pin))
				obs_log(LOG_INFO, "the booth PIN was set");
			showPin();
		});
		QObject::connect(pinOff, &QPushButton::clicked, dlg, [showPin] {
			BoothPin::clear();
			obs_log(LOG_INFO, "the booth PIN was turned off");
			showPin();
		});
		settingRow(root, page, text("OBSDirector.Tools.Pin"), pinLine, pinButtons);
	}
	{
		/* the AAC copies made when recordings stop: how long they are kept, and the space they take */
		auto *space = Kit::label(QString(), "sub13", nullptr);
		auto showSpace = [space]() {
			const double mb = double(server->aacCopiesBytes()) / (1024.0 * 1024.0);
			space->setText(mb >= 1024 ? text("OBSDirector.Tools.KeepSpaceGB").arg(mb / 1024.0, 0, 'f', 1)
						  : text("OBSDirector.Tools.KeepSpaceMB").arg(mb, 0, 'f', 0));
		};
		showSpace();
		auto *keys = new QHBoxLayout;
		keys->setSpacing(2);
		auto *group = new QButtonGroup(page);
		const struct {
			const char *key;
			int days;
			const char *seg;
		} choices[] = {{"OBSDirector.Tools.Keep7", 7, "first"},
			       {"OBSDirector.Tools.Keep30", 30, "mid"},
			       {"OBSDirector.Tools.KeepForever", 0, "last"}};
		for (const auto &c : choices) {
			auto *b = Kit::button(text(c.key), "", page);
			b->setProperty("seg", c.seg);
			b->setCheckable(true);
			b->setChecked(server->keepAacDays() == c.days);
			group->addButton(b, c.days);
			keys->addWidget(b, 0, Qt::AlignVCenter);
		}
		group->setExclusive(true);
		QObject::connect(group, &QButtonGroup::idClicked, dlg, [showSpace](int days) {
			if (server->keepAacDays() == days)
				return;
			server->setKeepAacDays(days);
			showSpace();
		});
		settingRow(root, page, text("OBSDirector.Tools.Keep"), space, keys);
	}
	if (updates) {
		/* updates: how the last check went and Check now; the daily check on or off */
		auto *status = new QLabel(page);
		status->setProperty("r", "sub13");
		status->setTextFormat(Qt::RichText);
		status->setOpenExternalLinks(true);
		auto *checkNow = Kit::button(text("OBSDirector.Update.CheckNow"), "", page);
		auto showStatus = [status, checkNow, showVersion]() {
			const QString releases = QStringLiteral("https://github.com/SharpTalons/OBS-Director/releases");
			status->setText(QStringLiteral("%1 · <a href=\"%2\">%3</a>")
						.arg(updates->status().toHtmlEscaped(), releases,
						     text("OBSDirector.Tools.Releases").toHtmlEscaped()));
			status->setToolTip(releases);
			/* one check at a time */
			checkNow->setEnabled(updates->status() != text("OBSDirector.Update.Checking"));
			showVersion();
		};
		showStatus();
		auto *updRight = new QHBoxLayout;
		updRight->addWidget(checkNow, 0, Qt::AlignVCenter);
		settingRow(root, page, text("OBSDirector.Update.Row"), status, updRight);
		auto *autoCheck = new Kit::Toggle(page);
		autoCheck->setChecked(updates->autoCheck());
		autoCheck->setAccessibleName(text("OBSDirector.Update.AutoRow"));
		autoCheck->setAccessibleDescription(text("OBSDirector.Update.Auto"));
		auto *autoRight = new QHBoxLayout;
		autoRight->addWidget(autoCheck, 0, Qt::AlignVCenter);
		settingRow(root, page, text("OBSDirector.Update.AutoRow"),
			   Kit::label(text("OBSDirector.Update.Auto"), "sub13", nullptr), autoRight);
		QObject::connect(updates, &UpdateCheck::statusChanged, dlg, showStatus);
		QObject::connect(checkNow, &QPushButton::clicked, dlg, [] { updates->checkNow(); });
		QObject::connect(autoCheck, &QAbstractButton::toggled, dlg, [](bool on) { updates->setAutoCheck(on); });
	}

	auto *note = Kit::label(text("OBSDirector.Tools.Note"), "muted", page);
	note->setWordWrap(true);
	note->setContentsMargins(0, 14, 0, 0);
	root->addWidget(note);
	root->addStretch(1);
	noDefaultKeys(page);

	/* OBS's theme changed while the window is open: its colours, and the rows drawn in them */
	ObsLook::follow(dlg, [dlg, refresh]() {
		dlg->setStyleSheet(lookSheet());
		for (QPushButton *b : dlg->findChildren<QPushButton *>())
			if (b->property("glyph").isValid())
				Kit::reIcon(b);
		refresh();
		if (!ObsLook::light())
			Kit::darkTitleBar(dlg);
	});
	/* as wide as its words ask and as tall as its contents, never more than the screen leaves free:
	 * the rest scrolls */
	const int width = QFontMetrics(ObsLook::font()).height() * 37;
	ObsLook::keepOnScreen(dlg, QSize(560, 420));
	dlg->resize(width, 420);
	if (!ObsLook::light())
		Kit::darkTitleBar(dlg);
	dlg->show();
	ObsLook::placeOnScreen(dlg);
	root->activate();
	dlg->resize(dlg->width(), root->hasHeightForWidth() ? root->totalHeightForWidth(dlg->width())
							    : root->totalSizeHint().height());
	ObsLook::placeOnScreen(dlg);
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
				if (dock && !exiting)
					dock->addFeed(line);
			},
			main);
		updates->checkSoon();
		break;
	}
	case OBS_FRONTEND_EVENT_EXIT:
		exiting = true;
		/* no update question while OBS shuts down, and an open one goes */
		if (updates)
			updates->stop();
		/* the Tools window works on the server: it goes first */
		delete toolsWindow;
		delete server;
		server = nullptr;
		break;
	default:
		if (server)
			server->handleFrontendEvent(event);
		/* an update held back during a stream or recording is offered once both have stopped */
		if (updates && !exiting &&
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
	delete toolsWindow;
	delete server;
	server = nullptr;
	obs_log(LOG_INFO, "plugin unloaded");
}
