/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "users-page.hpp"
#include "main-window.hpp"
#include "ui-kit.hpp"

#include "booth-lists.hpp"
#include "qr-image.hpp"

#include <QClipboard>
#include <QDateTime>
#include <QGuiApplication>
#include <QDialog>
#include <QDir>
#include <QFileInfo>
#include <QFrame>
#include <QHBoxLayout>
#include <QLabel>
#include <QMenu>
#include <QMessageBox>
#include <QMouseEvent>
#include <QPushButton>
#include <QRegularExpression>
#include <QScrollArea>
#include <QSettings>
#include <QStackedWidget>
#include <QUuid>
#include <QVBoxLayout>

#include <algorithm>
#include <functional>

namespace {
/* "11:02", "yesterday 18:40", "Sunday", "13 December" */
QString when(qint64 ms, bool withTime = true)
{
	if (ms <= 0)
		return {};
	const QDateTime t = QDateTime::fromMSecsSinceEpoch(ms);
	const QDate d = t.date(), today = QDate::currentDate();
	if (d == today)
		return withTime ? UsersPage::tr("today %1").arg(t.toString("HH:mm")) : UsersPage::tr("today");
	if (d == today.addDays(-1))
		return withTime ? UsersPage::tr("yesterday %1").arg(t.toString("HH:mm")) : UsersPage::tr("yesterday");
	if (d > today.addDays(-7))
		return QLocale().toString(d, "dddd");
	return QLocale().toString(d, "d MMMM");
}

/* a row that opens something when clicked anywhere but its buttons */
class ClickRow : public QFrame {
public:
	ClickRow(QWidget *parent, std::function<void()> fn) : QFrame(parent), fn(std::move(fn))
	{
		setObjectName("cardRow");
		setCursor(Qt::PointingHandCursor);
	}

protected:
	void mouseReleaseEvent(QMouseEvent *e) override
	{
		if (e->button() == Qt::LeftButton && rect().contains(e->position().toPoint()) && fn)
			fn();
	}

private:
	std::function<void()> fn;
};

/* the columns of the people cards, so they line up from card to card */
enum Col { Who = 228, Badge = 120, State = 140, Switch = 120, Lists = 56, End = 48, Gap = 8 };

QWidget *fixed(QWidget *w, int width, Qt::Alignment a = Qt::AlignLeft | Qt::AlignVCenter)
{
	auto *box = new QWidget(w->parentWidget());
	box->setFixedWidth(width);
	auto *h = new QHBoxLayout(box);
	h->setContentsMargins(0, 0, 0, 0);
	h->setSpacing(8);
	h->addWidget(w, 0, a);
	w->setParent(box);
	if (a & Qt::AlignLeft)
		h->addStretch(1);
	return box;
}

QWidget *dash(QWidget *parent, int width)
{
	auto *l = Kit::label(QStringLiteral("—"), "sub13", parent);
	return fixed(l, width, Qt::AlignCenter);
}

QLabel *listIcon(QWidget *parent)
{
	auto *l = new QLabel(parent);
	l->setFixedSize(34, 34);
	l->setAlignment(Qt::AlignCenter);
	l->setPixmap(Kit::glyph("list", Kit::onSec, 20));
	l->setStyleSheet(QString("background:%1;border-radius:10px;").arg(Kit::sec.name()));
	return l;
}

QScrollArea *pageScroll(QWidget *parent)
{
	auto *s = new QScrollArea(parent);
	s->setWidgetResizable(true);
	s->setFrameShape(QFrame::NoFrame);
	return s;
}

QVBoxLayout *newPage(QScrollArea *scroll)
{
	/* a new page each time: setWidget deletes the old one with everything in it */
	auto *page = new QWidget;
	page->setObjectName("page");
	auto *v = new QVBoxLayout(page);
	v->setContentsMargins(20, 16, 20, 20);
	v->setSpacing(12);
	scroll->setWidget(page);
	return v;
}
} // namespace

UsersPage::UsersPage(QWidget *parent) : QWidget(parent)
{
	auto *v = new QVBoxLayout(this);
	v->setContentsMargins(0, 0, 0, 0);
	stack = new QStackedWidget(this);
	listScroll = pageScroll(stack);
	personScroll = pageScroll(stack);
	stack->addWidget(listScroll);
	stack->addWidget(personScroll);
	v->addWidget(stack);
	refresh(true);
}

QString UsersPage::userFile(const QString &id)
{
	/* the same name the plugin gives it (director-server.cpp, userFile) */
	static const QRegularExpression bad(QStringLiteral("[^A-Za-z0-9-]"));
	QString safe = id;
	safe.replace(bad, "_");
	return QDir(QDir(BoothFiles::root()).filePath("users")).filePath(safe.left(64) + ".json");
}

void UsersPage::act(const QString &action, const QString &id, const QJsonObject &extra)
{
	QJsonObject a = extra;
	a["action"] = action;
	a["id"] = id;
	a["at"] = QDateTime::currentMSecsSinceEpoch();
	const QString dir = QDir(BoothFiles::root()).filePath("actions");
	QDir().mkpath(dir);
	BoothFiles::writeJson(QDir(dir).filePath(QUuid::createUuid().toString(QUuid::Id128) + ".json"), a);
}

bool UsersPage::refresh(bool force)
{
	const QString path = QDir(BoothFiles::root()).filePath("users.json");
	QFileInfo fi(path);
	qint64 s = fi.exists() ? fi.lastModified().toMSecsSinceEpoch() : 0;
	/* a person's lists change without users.json changing when only the count is the same */
	if (!current.isEmpty()) {
		QFileInfo uf(userFile(current));
		if (uf.exists())
			s ^= uf.lastModified().toMSecsSinceEpoch();
	}
	if (!force && s == stamp)
		return false;
	stamp = s;
	data = BoothFiles::readJson(path);
	fillList();
	if (stack->currentWidget() == personScroll)
		fillPerson();
	emit changed();
	return true;
}

void UsersPage::showList()
{
	current.clear();
	stack->setCurrentWidget(listScroll);
	refresh(true);
}

void UsersPage::openPerson(const QString &id)
{
	current = id;
	/* lists sent since the last visit stay marked new while the page is open */
	seenBefore = QSettings().value("seenLists/" + id).toLongLong();
	stack->setCurrentWidget(personScroll);
	refresh(true);
}

QJsonObject UsersPage::person(const QString &id) const
{
	for (const char *k : {"devices", "waiting", "denied"})
		for (const QJsonValue &v : data.value(k).toArray())
			if (v.toObject().value("id").toString() == id) {
				QJsonObject o = v.toObject();
				o["group"] = QString::fromLatin1(k);
				return o;
			}
	return {};
}

int UsersPage::needsYou() const
{
	int n = int(data.value("waiting").toArray().size());
	QSettings seen;
	for (const QJsonValue &v : data.value("devices").toArray()) {
		const QJsonObject d = v.toObject();
		if (d.value("listCount").toInt() <= 0)
			continue;
		const qint64 last = seen.value("seenLists/" + d.value("id").toString()).toLongLong();
		for (const QJsonValue &l :
		     BoothFiles::readJson(userFile(d.value("id").toString())).value("lists").toArray())
			if (!l.toObject().value("added").toBool() && l.toObject().value("sent").toInteger() > last)
				n++;
	}
	return n;
}

void UsersPage::markSeen(const QString &id)
{
	if (!isVisible())
		return; /* seen only once the booth has looked at the page */
	QSettings().setValue("seenLists/" + id, QDateTime::currentMSecsSinceEpoch());
	emit changed();
}

/* ---------------- everyone ---------------- */

void UsersPage::fillList()
{
	QVBoxLayout *v = newPage(listScroll);
	QWidget *page = listScroll->widget();
	const bool obsOn = data.value("at").toInteger() > 0;
	const bool hasCtl = !data.value("controller").toString().isEmpty();

	auto *head = new QHBoxLayout;
	head->addWidget(Kit::label(tr("Users"), "h1", page), 1);
	auto *rolesButton = Kit::button(tr("What each role can do"), "o", page, "lock");
	connect(rolesButton, &QPushButton::clicked, this, &UsersPage::roles);
	head->addWidget(rolesButton);
	v->addLayout(head);
	if (!obsOn || !hasCtl) {
		auto *l = Kit::label(!obsOn ? tr("Open OBS to see who is connected. Answers given here wait until "
						 "OBS opens.")
					    : tr("No controller yet. Nobody can send clip lists until you choose one: "
						 "open a person and press Make controller."),
				     "sub13", page);
		l->setWordWrap(true);
		v->addWidget(l);
	}

	/* the browser link: anyone on the booth's network opens it, or scans its QR code, to connect */
	const QString web = obsOn ? data.value("web").toString() : QString();
	if (!web.isEmpty()) {
		auto *c = Kit::card(page);
		auto *cv = new QVBoxLayout(c);
		cv->setContentsMargins(0, 0, 0, 0);
		cv->setSpacing(0);
		auto *h = Kit::cardHead(c, true);
		auto *hh = new QHBoxLayout(h);
		hh->setContentsMargins(16, 12, 12, 12);
		hh->setSpacing(10);
		auto *words = new QVBoxLayout;
		words->setSpacing(1);
		words->addWidget(Kit::label(tr("Connect in a browser"), "b15", h));
		auto *link = Kit::label(web, "link", h);
		link->setTextInteractionFlags(Qt::TextSelectableByMouse);
		link->setCursor(Qt::IBeamCursor);
		words->addWidget(link);
		hh->addLayout(words, 1);
		auto *copy = Kit::button(tr("Copy"), "o", h);
		connect(copy, &QPushButton::clicked, this, [web, copy] {
			QGuiApplication::clipboard()->setText(web);
			copy->setText(tr("Copied"));
		});
		auto *qr = Kit::button(tr("QR code"), "p", h, "qr");
		connect(qr, &QPushButton::clicked, this, [this, web] { showQr(web); });
		hh->addWidget(copy);
		hh->addWidget(qr);
		cv->addWidget(h);
		v->addWidget(c);
	}

	/* the booth's PIN: a new phone or browser enters it before OBS asks to allow it (the plugin
	 * sets the same one under Tools, OBS Director; both keep it in the booth folder) */
	{
		const bool on = BoothPin::isSet();
		auto *c = Kit::card(page);
		auto *cv = new QVBoxLayout(c);
		cv->setContentsMargins(0, 0, 0, 0);
		cv->setSpacing(0);
		auto *h = Kit::cardHead(c, true);
		auto *hh = new QHBoxLayout(h);
		hh->setContentsMargins(16, 12, 12, 12);
		hh->setSpacing(10);
		hh->addWidget(Kit::glyphLabel("lock", on ? Kit::blue : Kit::text2, 20, h));
		auto *words = new QVBoxLayout;
		words->setSpacing(1);
		words->addWidget(Kit::label(tr("Booth PIN"), "b15", h));
		auto *state = Kit::label(Kit::pinState(on), "sub13", h);
		state->setWordWrap(true);
		words->addWidget(state);
		hh->addLayout(words, 1);
		if (on) {
			auto *off = Kit::button(tr("Turn off"), "o", h);
			connect(off, &QPushButton::clicked, this, [this] {
				BoothPin::clear();
				showList();
			});
			hh->addWidget(off);
		}
		auto *set = Kit::button(on ? tr("Change PIN") : tr("Set PIN"), "p", h, "lock");
		connect(set, &QPushButton::clicked, this, [this] {
			const QString pin = Kit::askNewPin(this);
			if (!pin.isEmpty() && !BoothPin::set(pin))
				QMessageBox::warning(this, tr("Booth PIN"), tr("The PIN couldn't be saved."));
			showList();
		});
		hh->addWidget(set);
		cv->addWidget(h);
		v->addWidget(c);
	}

	/* one card per group, with an optional row of column names */
	auto card = [&](const QString &title, const QString &sub, bool wait, bool columns, bool alone) {
		auto *c = Kit::card(page);
		auto *cv = new QVBoxLayout(c);
		cv->setContentsMargins(0, 0, 0, 0);
		cv->setSpacing(0);
		auto *h = Kit::cardHead(c, alone);
		if (wait)
			h->setProperty("tone", "wait");
		auto *hh = new QHBoxLayout(h);
		hh->setContentsMargins(16, 14, 16, 14);
		hh->setSpacing(12);
		hh->addWidget(Kit::label(title, wait ? "wait" : "b15", h));
		if (!sub.isEmpty())
			hh->addWidget(Kit::label(sub, "sub13", h));
		hh->addStretch(1);
		if (columns) {
			/* over the rows' columns: the same widths and gaps */
			auto *cols = new QWidget(h);
			auto *ch = new QHBoxLayout(cols);
			ch->setContentsMargins(0, 0, 0, 0);
			ch->setSpacing(Gap);
			ch->addWidget(
				fixed(Kit::label(tr("Can send clip lists"), "sub13", cols), Switch, Qt::AlignCenter));
			ch->addWidget(fixed(Kit::label(tr("Lists"), "sub13", cols), Lists, Qt::AlignCenter));
			ch->addSpacing(End);
			hh->addWidget(cols);
		}
		cv->addWidget(h);
		v->addWidget(c);
		return cv;
	};
	auto row = [&](QVBoxLayout *cv, const QJsonObject &o, const QString &sub, const QString &badge,
		       const char *badgeKind, bool last) {
		const QString id = o.value("id").toString();
		auto *r = new ClickRow(cv->parentWidget(), [this, id] { openPerson(id); });
		if (last)
			r->setProperty("last", true);
		auto *h = new QHBoxLayout(r);
		h->setContentsMargins(16, 10, 16, 10);
		h->setSpacing(Gap);
		h->addWidget(Kit::avatar("person", Kit::sec, Kit::onSec, 36, r));
		h->addSpacing(4);
		auto *who = new QWidget(r);
		auto *wv = new QVBoxLayout(who);
		wv->setContentsMargins(0, 0, 0, 0);
		wv->setSpacing(0);
		auto *name = Kit::label(o.value("name").toString(tr("Unnamed phone")), "b14", who);
		auto *subLabel = Kit::label(sub, "sub", who);
		subLabel->setWordWrap(true);
		wv->addWidget(name);
		wv->addWidget(subLabel);
		who->setFixedWidth(Who - 48);
		h->addSpacing(4);
		h->addWidget(who);
		h->addWidget(fixed(Kit::pill(badge, badgeKind, r), Badge));
		cv->addWidget(r);
		return h;
	};
	auto status = [&](QHBoxLayout *h, const QJsonObject &o, QWidget *r) {
		const bool on = o.value("online").toBool();
		QString text = on ? tr("Online") : tr("Offline");
		h->addWidget(fixed(Kit::dotLabel(text, on ? Kit::online : Kit::muted, r), State));
		h->addStretch(1);
	};

	/* waiting for the booth's OK */
	const QJsonArray waiting = data.value("waiting").toArray();
	if (!waiting.isEmpty()) {
		QVBoxLayout *cv = card(tr("Waiting for your OK"), {}, true, false, false);
		for (int i = 0; i < waiting.size(); i++) {
			const QJsonObject o = waiting[i].toObject();
			const QString id = o.value("id").toString();
			auto *h = row(cv, o,
				      (o.value("browser").toBool() ? tr("Web browser") : tr("Phone")) + " · " +
					      tr("asked at %1")
						      .arg(QDateTime::fromMSecsSinceEpoch(o.value("at").toInteger())
								   .toString("HH:mm")),
				      tr("New"), "grey", i == waiting.size() - 1);
			QWidget *r = h->parentWidget();
			QJsonObject on = o;
			on["online"] = true;
			status(h, on, r);
			auto *end = new QWidget(r);
			auto *eh = new QHBoxLayout(end);
			eh->setContentsMargins(0, 0, 0, 0);
			eh->setSpacing(8);
			eh->addStretch(1);
			auto *allow = Kit::button(tr("Allow"), "p", end);
			auto *deny = Kit::button(tr("Deny"), "", end);
			connect(allow, &QPushButton::clicked, this, [id] { act("allow", id); });
			connect(deny, &QPushButton::clicked, this, [id] { act("deny", id); });
			eh->addWidget(allow);
			eh->addWidget(deny);
			h->addWidget(end);
		}
	}

	QJsonArray allowed;
	QJsonObject ctl;
	for (const QJsonValue &d : data.value("devices").toArray()) {
		if (d.toObject().value("controller").toBool())
			ctl = d.toObject();
		else
			allowed.append(d);
	}
	auto deviceRow = [&](QVBoxLayout *cv, const QJsonObject &o, bool last) {
		const QString id = o.value("id").toString(), name = o.value("name").toString(tr("Unnamed phone"));
		const bool isCtl = o.value("controller").toBool();
		QString sub = o.value("browser").toBool() ? tr("Web browser") : tr("OBS Director app");
		if (!o.contains("browser"))
			sub = tr("allowed %1").arg(when(o.value("approvedAt").toInteger(), false));
		auto *h = row(cv, o, sub, isCtl ? tr("Controller") : tr("Listener"), isCtl ? "blue" : "grey", last);
		QWidget *r = h->parentWidget();
		status(h, o, r);
		auto *t = new Kit::Toggle(r);
		t->setChecked(isCtl || o.value("lists").toBool());
		if (isCtl) {
			/* always on for the controller: shown, not changed */
			t->setAttribute(Qt::WA_TransparentForMouseEvents);
			t->setFocusPolicy(Qt::NoFocus);
		} else {
			t->setEnabled(hasCtl);
		}
		t->setToolTip(isCtl    ? tr("The controller writes the booth list itself")
			      : hasCtl ? tr("Let %1 send clip lists to the booth").arg(name)
				       : tr("Choose a controller first"));
		connect(t, &QAbstractButton::toggled, this, [id](bool on) { act("lists", id, {{"on", on}}); });
		h->addWidget(fixed(t, Switch, Qt::AlignCenter));
		const int n = o.value("listCount").toInt();
		if (isCtl) {
			h->addWidget(dash(r, Lists));
		} else if (n > 0) {
			auto *b = Kit::button(QStringLiteral("%1 ›").arg(n), "crumb", r);
			b->setStyleSheet(QString("color:%1;font-weight:700;font-size:14px;").arg(Kit::blue.name()));
			b->setToolTip(tr("See the clip lists from %1").arg(name));
			connect(b, &QPushButton::clicked, this, [this, id] { openPerson(id); });
			h->addWidget(fixed(b, Lists, Qt::AlignCenter));
		} else {
			h->addWidget(fixed(Kit::label(QStringLiteral("0"), "", r), Lists, Qt::AlignCenter));
		}
		auto *more = Kit::kebab(r);
		connect(more, &QPushButton::clicked, this, [this, more, id, name, isCtl] {
			QMenu m(this);
			m.addAction(tr("Open"), this, [this, id] { openPerson(id); });
			if (isCtl)
				m.addAction(tr("Stop being the controller"), this,
					    [id] { act("controller", id, {{"on", false}}); });
			else
				m.addAction(tr("Make controller"), this,
					    [id] { act("controller", id, {{"on", true}}); });
			m.addSeparator();
			m.addAction(tr("Deny…"), this, [this, id, name] {
				if (QMessageBox::question(
					    this, tr("Deny %1?").arg(name),
					    tr("%1 is disconnected and can't connect again unless you press "
					       "Allow instead.")
						    .arg(name)) == QMessageBox::Yes)
					act("deny", id);
			});
			m.addAction(tr("Remove…"), this, [this, id, name] {
				if (QMessageBox::question(this, tr("Remove %1?").arg(name),
							  tr("%1 is disconnected. Next time it connects, the booth is "
							     "asked again.")
								  .arg(name)) == QMessageBox::Yes)
					act("remove", id);
			});
			m.exec(more->mapToGlobal(QPoint(0, more->height())));
		});
		h->addWidget(fixed(more, End, Qt::AlignRight | Qt::AlignVCenter));
	};

	/* the controller */
	{
		QVBoxLayout *cv = card(tr("Controller"), tr("can do everything"), false, false, ctl.isEmpty());
		if (!ctl.isEmpty())
			deviceRow(cv, ctl, true);
	}

	/* allowed */
	{
		QVBoxLayout *cv =
			card(tr("Allowed"), tr("listen to the service"), false, !allowed.isEmpty(), allowed.isEmpty());
		for (int i = 0; i < allowed.size(); i++)
			deviceRow(cv, allowed[i].toObject(), i == allowed.size() - 1);
	}

	/* denied */
	const QJsonArray denied = data.value("denied").toArray();
	if (!denied.isEmpty()) {
		QVBoxLayout *cv = card(tr("Denied"), {}, false, false, false);
		for (int i = 0; i < denied.size(); i++) {
			const QJsonObject o = denied[i].toObject();
			const QString id = o.value("id").toString();
			auto *h = row(cv, o, tr("denied %1").arg(when(o.value("at").toInteger(), false)), tr("Denied"),
				      "red", i == denied.size() - 1);
			QWidget *r = h->parentWidget();
			status(h, o, r);
			auto *again = Kit::button(tr("Allow instead"), "o", r);
			connect(again, &QPushButton::clicked, this, [id] { act("allow", id); });
			h->addWidget(again);
		}
	}
	v->addStretch(1);
}

/* ---------------- one person ---------------- */

void UsersPage::fillPerson()
{
	QVBoxLayout *v = newPage(personScroll);
	QWidget *page = personScroll->widget();
	const QJsonObject p = person(current);
	const QString id = current, name = p.value("name").toString(tr("Unnamed phone"));

	/* ← Users › Ama */
	auto *crumbs = new QHBoxLayout;
	crumbs->setSpacing(2);
	auto *back = Kit::button(QString(), "crumb", page);
	back->setIcon(Kit::icon("back", Kit::text2, 20));
	back->setIconSize(QSize(20, 20));
	auto *usersCrumb = Kit::button(tr("Users"), "crumb", page);
	connect(back, &QPushButton::clicked, this, &UsersPage::showList);
	connect(usersCrumb, &QPushButton::clicked, this, &UsersPage::showList);
	crumbs->addWidget(back);
	crumbs->addWidget(usersCrumb);
	crumbs->addWidget(Kit::glyphLabel("chev", Kit::text2, 18, page));
	auto *here = Kit::label(name, "b", page);
	here->setStyleSheet("font-size:13px;font-weight:700;padding-left:4px;");
	crumbs->addWidget(here);
	crumbs->addStretch(1);
	v->addLayout(crumbs);

	if (p.isEmpty()) {
		v->addWidget(Kit::label(tr("This person is no longer on the list."), "sub13", page));
		v->addStretch(1);
		return;
	}
	const QString grp = p.value("group").toString();
	const bool isCtl = p.value("controller").toBool();
	const bool hasCtl = !data.value("controller").toString().isEmpty();
	const bool online = grp == "waiting" || p.value("online").toBool();

	/* the big name, with what to do to them on the right */
	auto *head = new QHBoxLayout;
	head->setSpacing(16);
	head->addWidget(Kit::avatar("person", Kit::sec, Kit::onSec, 56, page));
	auto *words = new QVBoxLayout;
	words->setSpacing(0);
	auto *big = Kit::label(name, "", page);
	big->setStyleSheet("font-size:28px;font-weight:500;");
	words->addWidget(big);
	auto *subRow = new QHBoxLayout;
	subRow->setSpacing(6);
	QString kind;
	if (grp == "waiting")
		kind = (p.value("browser").toBool() ? tr("Web browser") : tr("Phone")) + " · " +
		       tr("waiting for your OK");
	else if (grp == "denied")
		kind = tr("Denied %1").arg(when(p.value("at").toInteger()));
	else
		kind = (p.value("browser").toBool() ? tr("Web browser") : tr("OBS Director app")) + " · " +
		       tr("allowed %1").arg(when(p.value("approvedAt").toInteger(), false));
	subRow->addWidget(Kit::label(kind + " ·", "sub13", page));
	QString state = online ? tr("online") : tr("offline");
	if (online && p.value("since").toInteger() > 0)
		state = tr("online since %1")
				.arg(QDateTime::fromMSecsSinceEpoch(p.value("since").toInteger()).toString("HH:mm"));
	subRow->addWidget(Kit::dotLabel(state, online ? Kit::online : Kit::muted, page));
	subRow->addStretch(1);
	words->addLayout(subRow);
	head->addLayout(words, 1);
	if (grp == "waiting") {
		auto *allow = Kit::button(tr("Allow"), "p", page);
		auto *deny = Kit::button(tr("Deny"), "", page);
		connect(allow, &QPushButton::clicked, this, [id] { act("allow", id); });
		connect(deny, &QPushButton::clicked, this, [id] { act("deny", id); });
		head->addWidget(allow);
		head->addWidget(deny);
	} else if (grp == "denied") {
		auto *again = Kit::button(tr("Allow instead"), "o", page);
		auto *forget = Kit::button(tr("Forget"), "danger", page);
		connect(again, &QPushButton::clicked, this, [id] { act("allow", id); });
		connect(forget, &QPushButton::clicked, this, [this, id] {
			act("remove", id);
			showList();
		});
		head->addWidget(again);
		head->addWidget(forget);
	} else {
		auto *ctlButton =
			Kit::button(isCtl ? tr("Stop being the controller") : tr("Make controller"), "o", page);
		connect(ctlButton, &QPushButton::clicked, this, [this, id, name, isCtl] {
			if (!isCtl &&
			    QMessageBox::question(this, tr("Make %1 the controller?").arg(name),
						  tr("%1 can then do everything: write the booth list and get "
						     "video from this PC. The controller there now becomes a "
						     "listener.")
							  .arg(name)) != QMessageBox::Yes)
				return;
			act("controller", id, {{"on", !isCtl}});
		});
		auto *remove = Kit::button(tr("Remove"), "danger", page);
		connect(remove, &QPushButton::clicked, this, [this, id, name] {
			if (QMessageBox::question(this, tr("Remove %1?").arg(name),
						  tr("%1 is disconnected. Next time it connects, the booth is asked "
						     "again.")
							  .arg(name)) != QMessageBox::Yes)
				return;
			act("remove", id);
			showList();
		});
		head->addWidget(ctlButton);
		head->addWidget(remove);
	}
	v->addLayout(head);
	v->addSpacing(4);

	auto cardWith = [&](const QString &title, const QString &count) {
		auto *c = Kit::card(page);
		auto *cv = new QVBoxLayout(c);
		cv->setContentsMargins(0, 0, 0, 0);
		cv->setSpacing(0);
		auto *h = Kit::cardHead(c);
		auto *hh = new QHBoxLayout(h);
		hh->setContentsMargins(16, 14, 16, 14);
		hh->setSpacing(12);
		hh->addWidget(Kit::label(title, "b15", h));
		if (!count.isEmpty())
			hh->addWidget(Kit::label(count, "sub13", h));
		hh->addStretch(1);
		cv->addWidget(h);
		v->addWidget(c);
		return cv;
	};
	auto rightRow = [&](QVBoxLayout *cv, const QString &title, const QString &sub, bool last) {
		auto *r = Kit::cardRow(cv->parentWidget());
		if (last)
			r->setProperty("last", true);
		auto *h = new QHBoxLayout(r);
		h->setContentsMargins(16, 12, 16, 12);
		h->setSpacing(12);
		auto *w = new QWidget(r);
		auto *wv = new QVBoxLayout(w);
		wv->setContentsMargins(0, 0, 0, 0);
		wv->setSpacing(0);
		wv->addWidget(Kit::label(title, "b15", w));
		auto *s = Kit::label(sub, "sub13", w);
		s->setWordWrap(true);
		wv->addWidget(s);
		h->addWidget(w, 1);
		cv->addWidget(r);
		return h;
	};

	if (grp != "devices") {
		QVBoxLayout *cv = cardWith(tr("What %1 can do").arg(name), {});
		rightRow(cv, grp == "waiting" ? tr("Nothing yet") : tr("Nothing"),
			 grp == "waiting" ? tr("Once allowed, %1 can listen to the service.").arg(name)
					  : tr("%1 can't connect unless you press Allow instead.").arg(name),
			 true);
		v->addStretch(1);
		return;
	}

	/* what they may do */
	{
		QVBoxLayout *cv = cardWith(tr("What %1 can do").arg(name), {});
		QHBoxLayout *h = rightRow(cv, tr("Listen to the service"), tr("Every allowed device can"), false);
		QWidget *r = h->parentWidget();
		h->addWidget(Kit::glyphLabel("lock", Kit::text2, 20, r));
		auto *listen = new Kit::Toggle(r);
		listen->setChecked(true);
		listen->setAttribute(Qt::WA_TransparentForMouseEvents);
		listen->setFocusPolicy(Qt::NoFocus);
		listen->setToolTip(tr("Every allowed device can listen"));
		h->addWidget(listen);

		h = rightRow(cv, tr("Send clip lists to the booth"),
			     isCtl    ? tr("The controller writes the booth list itself")
			     : hasCtl ? tr("They show here, under %1's name").arg(name)
				      : tr("Choose a controller first"),
			     false);
		r = h->parentWidget();
		auto *lists = new Kit::Toggle(r);
		lists->setChecked(isCtl || p.value("lists").toBool());
		if (isCtl) {
			lists->setAttribute(Qt::WA_TransparentForMouseEvents);
			lists->setFocusPolicy(Qt::NoFocus);
		} else {
			lists->setEnabled(hasCtl);
		}
		connect(lists, &QAbstractButton::toggled, this, [id](bool on) { act("lists", id, {{"on", on}}); });
		h->addWidget(lists);

		h = rightRow(cv, tr("Get video from the PC, send the official clip list"),
			     isCtl ? tr("%1 is the controller").arg(name) : tr("Only the controller"), true);
		r = h->parentWidget();
		h->addWidget(isCtl ? Kit::pill(tr("Yes"), "ok", r) : Kit::pill(tr("Controller only"), "grey", r));
	}

	/* the clip lists they sent */
	const QJsonArray ls = BoothFiles::readJson(userFile(id)).value("lists").toArray();
	{
		QVBoxLayout *cv = cardWith(tr("Clip lists from %1").arg(name), QString::number(ls.size()));
		if (ls.isEmpty()) {
			rightRow(cv, tr("None yet"),
				 isCtl ? tr("The controller writes the booth list itself.")
				       : tr("When %1 sends a clip list, it shows here. Nothing goes on the booth list "
					    "until you add it.")
						 .arg(name),
				 true);
		}
		/* newest first */
		QList<int> order;
		for (int k = 0; k < ls.size(); k++)
			order << k;
		std::sort(order.begin(), order.end(), [&ls](int a, int b) {
			return ls[a].toObject().value("sent").toInteger() > ls[b].toObject().value("sent").toInteger();
		});
		for (int k : order) {
			const QJsonObject l = ls[k].toObject();
			const bool added = l.value("added").toBool();
			const bool fresh = !added && l.value("sent").toInteger() > seenBefore;
			auto *r = Kit::cardRow(cv->parentWidget(), fresh);
			if (k == order.last())
				r->setProperty("last", true);
			auto *h = new QHBoxLayout(r);
			h->setContentsMargins(fresh ? 13 : 16, 10, 16, 10);
			h->setSpacing(14);
			h->addWidget(listIcon(r));
			const int n = int(l.value("clips").toArray().size());
			QString sub = n == 1 ? tr("1 clip") : tr("%1 clips").arg(n);
			if (added)
				sub += " · " +
				       tr("added to the booth list %1").arg(when(l.value("addedAt").toInteger()));
			else
				sub += " · " + tr("sent %1").arg(when(l.value("sent").toInteger()));
			if (fresh)
				sub += " · " + tr("new");
			auto *w = new QWidget(r);
			auto *wv = new QVBoxLayout(w);
			wv->setContentsMargins(0, 0, 0, 0);
			wv->setSpacing(0);
			wv->addWidget(Kit::label(MainWindow::serviceName(l.value("file").toString()), "b15", w));
			wv->addWidget(Kit::label(sub, "sub13", w));
			h->addWidget(w, 1);
			auto *openB = Kit::button(tr("Open"), "o", r);
			connect(openB, &QPushButton::clicked, this, [this, l, name] { openList(l, name); });
			if (added) {
				h->addWidget(Kit::pill(tr("Added"), "ok", r));
				h->addWidget(openB);
			} else {
				h->addWidget(openB);
				auto *add = Kit::button(tr("Add to the booth list"), "p", r);
				connect(add, &QPushButton::clicked, this,
					[this, id, name, k] { addList(id, name, k); });
				h->addWidget(add);
			}
			cv->addWidget(r);
		}
	}
	v->addStretch(1);
	markSeen(id);
}

/* the browser link as a big QR code, for a phone's camera */
void UsersPage::showQr(const QString &web)
{
	QDialog d(this);
	d.setWindowTitle(tr("Scan to connect"));
	auto *v = new QVBoxLayout(&d);
	v->setContentsMargins(24, 20, 24, 20);
	v->setSpacing(12);
	v->addWidget(Kit::label(tr("Scan to connect"), "h1", &d));
	auto *how = Kit::label(tr("Point a phone's camera at the code, then tap the link it shows. OBS Director "
				  "opens in the phone's browser and asks the booth to let it in."),
			       "sub13", &d);
	how->setWordWrap(true);
	how->setMaximumWidth(320);
	v->addWidget(how);
	auto *code = new QLabel(&d);
	code->setPixmap(qrPixmap(web, 320, d.devicePixelRatioF()));
	code->setFixedSize(320, 320);
	code->setStyleSheet("background:white;border-radius:16px;");
	code->setAccessibleName(tr("QR code for %1").arg(web));
	v->addWidget(code, 0, Qt::AlignHCenter);
	auto *link = Kit::label(web, "link", &d);
	link->setAlignment(Qt::AlignCenter);
	link->setTextInteractionFlags(Qt::TextSelectableByMouse);
	v->addWidget(link);
	auto *close = Kit::button(tr("Close"), "o", &d);
	connect(close, &QPushButton::clicked, &d, &QDialog::accept);
	v->addWidget(close, 0, Qt::AlignRight);
	Kit::darkTitleBar(&d);
	d.exec();
}

void UsersPage::roles()
{
	QDialog d(this);
	d.setWindowTitle(tr("What each role can do"));
	d.setMinimumWidth(520);
	auto *v = new QVBoxLayout(&d);
	v->setContentsMargins(20, 18, 20, 18);
	v->setSpacing(12);
	v->addWidget(Kit::label(tr("What each role can do"), "h1", &d));
	auto *c = Kit::card(&d);
	auto *cv = new QVBoxLayout(c);
	cv->setContentsMargins(0, 0, 0, 0);
	cv->setSpacing(0);
	const QList<QPair<QString, QString>> rows = {
		{tr("Controller"), tr("Does everything: writes the booth list, gets video from this PC and saves "
				      "it to the phone. There is one.")},
		{tr("Listener"), tr("Listens to the service. If you switch it on, also sends a clip list, which "
				    "shows here under their name. Nothing goes on the booth list until you add it.")},
		{tr("Waiting"), tr("Asked to connect. Can do nothing until you press Allow.")},
		{tr("Denied"), tr("Can't connect, and isn't asked about again, unless you press Allow instead.")}};
	for (int i = 0; i < rows.size(); i++) {
		auto *r = i == 0 ? static_cast<QFrame *>(Kit::cardHead(c)) : Kit::cardRow(c);
		if (i == rows.size() - 1)
			r->setProperty("last", true);
		auto *rv = new QVBoxLayout(r);
		rv->setContentsMargins(16, 12, 16, 12);
		rv->setSpacing(2);
		rv->addWidget(Kit::label(rows[i].first, "b15", r));
		auto *s = Kit::label(rows[i].second, "sub13", r);
		s->setWordWrap(true);
		rv->addWidget(s);
		cv->addWidget(r);
	}
	v->addWidget(c);
	auto *foot = new QHBoxLayout;
	foot->addStretch(1);
	auto *ok = Kit::button(tr("Close"), "p", &d);
	connect(ok, &QPushButton::clicked, &d, &QDialog::accept);
	foot->addWidget(ok);
	v->addLayout(foot);
	d.exec();
}

void UsersPage::openList(const QJsonObject &list, const QString &name)
{
	QDialog d(this);
	d.setWindowTitle(tr("Clip list from %1").arg(name));
	d.resize(600, 440);
	auto *v = new QVBoxLayout(&d);
	v->setContentsMargins(20, 18, 20, 18);
	v->setSpacing(12);
	v->addWidget(Kit::label(MainWindow::serviceName(list.value("file").toString()), "h1", &d));
	v->addWidget(Kit::label(tr("From %1 · sent %2").arg(name, when(list.value("sent").toInteger())), "sub13", &d));
	auto *scroll = pageScroll(&d);
	auto *inner = new QWidget;
	inner->setObjectName("page");
	auto *iv = new QVBoxLayout(inner);
	iv->setContentsMargins(0, 0, 0, 0);
	auto *c = Kit::card(inner);
	auto *cv = new QVBoxLayout(c);
	cv->setContentsMargins(0, 0, 0, 0);
	cv->setSpacing(0);
	const QJsonArray clips = list.value("clips").toArray();
	for (int i = 0; i < clips.size(); i++) {
		const QJsonObject cl = clips[i].toObject();
		auto *r = Kit::cardRow(c);
		if (i == 0)
			r->setStyleSheet("border-top: none;");
		if (i == clips.size() - 1)
			r->setProperty("last", true);
		auto *h = new QHBoxLayout(r);
		h->setContentsMargins(16, 10, 16, 10);
		h->setSpacing(14);
		auto *num = new QLabel(QString::number(i + 1), r);
		num->setFixedSize(34, 34);
		num->setAlignment(Qt::AlignCenter);
		num->setStyleSheet(QString("background:%1;color:%2;border-radius:10px;font-weight:700;font-size:13px;")
					   .arg(Kit::lvClip.name(), Kit::lvClipInk.name()));
		h->addWidget(num);
		const qint64 from = cl.value("from").toInteger(), to = cl.value("to").toInteger();
		qint64 len = to - from;
		for (const QJsonValue &k : cl.value("skips").toArray())
			len -= k.toArray().at(1).toInteger() - k.toArray().at(0).toInteger();
		const QString title = cl.value("title").toString();
		auto *w = new QWidget(r);
		auto *wv = new QVBoxLayout(w);
		wv->setContentsMargins(0, 0, 0, 0);
		wv->setSpacing(0);
		wv->addWidget(Kit::label(title.isEmpty() ? tr("Clip %1").arg(i + 1) : title, "b", w));
		wv->addWidget(
			Kit::label(BoothLists::hms(from) + " – " + BoothLists::hms(to) + " · " + BoothLists::hms(len),
				   "sub13", w));
		h->addWidget(w, 1);
		cv->addWidget(r);
	}
	iv->addWidget(c);
	iv->addStretch(1);
	scroll->setWidget(inner);
	v->addWidget(scroll, 1);
	auto *foot = new QHBoxLayout;
	foot->addStretch(1);
	auto *close = Kit::button(tr("Close"), "", &d);
	connect(close, &QPushButton::clicked, &d, &QDialog::accept);
	foot->addWidget(close);
	v->addLayout(foot);
	d.exec();
}

void UsersPage::addList(const QString &id, const QString &name, int index)
{
	const QString path = userFile(id);
	QJsonObject u = BoothFiles::readJson(path);
	QJsonArray ls = u.value("lists").toArray();
	if (index < 0 || index >= ls.size())
		return;
	QJsonObject l = ls[index].toObject();
	const QString file = l.value("file").toString();
	const QJsonArray clips = l.value("clips").toArray();
	if (QMessageBox::question(
		    this, tr("Add to the booth list?"),
		    (clips.size() == 1
			     ? tr("1 clip from %1 goes on the booth list for %2, under their name.")
			     : tr("%1 clips from %2 go on the booth list for %3, under their name.").arg(clips.size()))
				    .arg(name, MainWindow::serviceName(file)) +
			    " " + tr("The controller can still change or remove them.")) != QMessageBox::Yes)
		return;
	/* the booth adds them by hand, as if the controller had: official, numbered, by this person */
	BoothLists booth;
	const BoothActor who{id, name, true};
	int added = 0;
	QString err;
	for (const QJsonValue &c : clips) {
		QJsonObject out;
		const QString e = booth.suggest(file, who, c.toObject(), &out);
		if (e.isEmpty())
			added++;
		else
			err = e;
	}
	if (added > 0) {
		l["added"] = true;
		l["addedAt"] = QDateTime::currentMSecsSinceEpoch();
		ls[index] = l;
		u["lists"] = ls;
		BoothFiles::writeJson(path, u);
	}
	if (!err.isEmpty())
		QMessageBox::warning(
			this, tr("Some clips weren't added"),
			tr("%1 of %2 clips went on the booth list (%3).").arg(added).arg(clips.size()).arg(err));
	refresh(true);
	fillPerson();
}
