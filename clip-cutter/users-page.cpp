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
#include "page-parts.hpp"
#include "ui-kit.hpp"

#include "booth-lists.hpp"
#include "qr-image.hpp"

#include <QApplication>
#include <QClipboard>
#include <QDateTime>
#include <QDialog>
#include <QDir>
#include <QFileInfo>
#include <QFrame>
#include <QGuiApplication>
#include <QHBoxLayout>
#include <QKeyEvent>
#include <QLabel>
#include <QMenu>
#include <QMessageBox>
#include <QMouseEvent>
#include <QPainter>
#include <QPushButton>
#include <QRegularExpression>
#include <QResizeEvent>
#include <QScrollArea>
#include <QScrollBar>
#include <QSettings>
#include <QTimer>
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

/* a row that opens something when clicked (or Enter) anywhere but its buttons */
class ClickRow : public QFrame {
public:
	ClickRow(QWidget *parent, QObject *context, const char *name, std::function<void()> fn)
		: QFrame(parent),
		  context(context),
		  fn(std::move(fn))
	{
		setObjectName(name);
		setProperty("accRow", true);
		setCursor(Qt::PointingHandCursor);
		setFocusPolicy(Qt::StrongFocus);
	}

protected:
	void mouseReleaseEvent(QMouseEvent *e) override
	{
		if (e->button() == Qt::LeftButton && rect().contains(e->position().toPoint()) && fn)
			later();
	}
	void keyPressEvent(QKeyEvent *e) override
	{
		if ((e->key() == Qt::Key_Return || e->key() == Qt::Key_Enter || e->key() == Qt::Key_Space) && fn)
			later();
		else if (e->key() == Qt::Key_Up || e->key() == Qt::Key_Down)
			focusNextPrevChild(e->key() == Qt::Key_Down);
		else
			QFrame::keyPressEvent(e);
	}
	void focusInEvent(QFocusEvent *e) override
	{
		keyFocus = e->reason() == Qt::TabFocusReason || e->reason() == Qt::BacktabFocusReason;
		QFrame::focusInEvent(e);
	}
	void paintEvent(QPaintEvent *e) override
	{
		QFrame::paintEvent(e);
		if (hasFocus() && keyFocus) {
			QPainter p(this);
			p.setRenderHint(QPainter::Antialiasing);
			Kit::focusRing(p, QRectF(rect()), 12);
		}
	}

private:
	/* after the event: what it does builds the list again, this row too */
	void later() { QMetaObject::invokeMethod(context, fn, Qt::QueuedConnection); }
	QObject *context; /* the page: nothing runs once it is gone */
	std::function<void()> fn;
	bool keyFocus = false;
};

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
	s->setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
	return s;
}

QVBoxLayout *newPage(QScrollArea *scroll, const char *name = "page")
{
	/* a new page each time: setWidget deletes the old one with everything in it */
	auto *page = new QWidget;
	page->setObjectName(name);
	page->setProperty("pcpage", true);
	auto *v = new QVBoxLayout(page);
	v->setContentsMargins(0, 0, 8, 16);
	v->setSpacing(4);
	scroll->setWidget(page);
	return v;
}

QString personName(const QJsonObject &o)
{
	return o.value("name").toString(UsersPage::tr("Unnamed phone"));
}

/* how many lists a person sent that aren't on the booth list and weren't looked at */
int freshLists(const QString &id, qint64 seen)
{
	int n = 0;
	for (const QJsonValue &l : BoothFiles::readJson(UsersPage::userFile(id)).value("lists").toArray())
		if (!l.toObject().value("added").toBool() && l.toObject().value("sent").toInteger() > seen)
			n++;
	return n;
}
} // namespace

UsersPage::UsersPage(QWidget *parent) : QWidget(parent)
{
	setProperty("pcpage", true);
	auto *v = new QVBoxLayout(this);
	v->setContentsMargins(24, 14, 24, 16);
	v->setSpacing(12);
	auto *head = new QHBoxLayout;
	head->setSpacing(10);
	auto *title = Kit::label(tr("Users"), "h1", this);
	Kit::style(title, "font-size: 22px;");
	head->addWidget(title, 1);
	auto *rolesButton = Pages::key(tr("What each role can do"), "o", this);
	connect(rolesButton, &QPushButton::clicked, this, &UsersPage::roles);
	head->addWidget(rolesButton);
	connectKey = Pages::key(tr("Connect a device"), "p", this, "add");
	connect(connectKey, &QPushButton::clicked, this, &UsersPage::connectDevice);
	head->addWidget(connectKey);
	v->addLayout(head);
	auto *sides = new QHBoxLayout;
	sides->setSpacing(20);
	listSide = new QWidget(this);
	auto *lv = new QVBoxLayout(listSide);
	lv->setContentsMargins(0, 0, 0, 0);
	listScroll = pageScroll(listSide);
	lv->addWidget(listScroll);
	personSide = new QFrame(this);
	personSide->setObjectName("personPanel");
	auto *pv = new QVBoxLayout(personSide);
	pv->setContentsMargins(4, 4, 4, 4);
	personScroll = pageScroll(personSide);
	personScroll->viewport()->setAutoFillBackground(false);
	pv->addWidget(personScroll);
	sides->addWidget(listSide, 0);
	sides->addWidget(personSide, 1);
	v->addLayout(sides, 1);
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
	fillPerson();
	layoutSides();
	emit changed();
	return true;
}

void UsersPage::showList()
{
	current.clear();
	refresh(true);
}

void UsersPage::openPerson(const QString &id)
{
	if (id != current)
		/* lists sent since the last visit stay marked new while the person is shown */
		seenBefore = QSettings().value("seenLists/" + id).toLongLong();
	current = id;
	refresh(true);
}

void UsersPage::resizeEvent(QResizeEvent *e)
{
	QWidget::resizeEvent(e);
	layoutSides();
}

bool UsersPage::isWide() const
{
	return !window() || window()->width() >= std::max(1100, Kit::px(1100));
}

void UsersPage::layoutSides()
{
	/* wide: the list and the person side by side; narrow: the person slides over the list */
	const bool wide = isWide();
	listSide->setFixedWidth(wide ? std::clamp(width() / 2 - 40, Kit::px(320), Kit::px(420)) : QWIDGETSIZE_MAX);
	if (!wide)
		listSide->setMinimumWidth(0);
	listSide->setVisible(wide || current.isEmpty());
	personSide->setVisible(wide || !current.isEmpty());
	for (QPushButton *b : personScroll->findChildren<QPushButton *>())
		if (b->objectName() == "back")
			b->setVisible(!wide);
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
		n += freshLists(d.value("id").toString(),
				seen.value("seenLists/" + d.value("id").toString()).toLongLong());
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

void UsersPage::light(const QString &id)
{
	for (QFrame *f : listScroll->widget()->findChildren<QFrame *>())
		if (f->property("personId").toString() == id) {
			listScroll->ensureWidgetVisible(f, 0, 40);
			Kit::flash(f);
			return;
		}
}

/* ---------------- everyone ---------------- */

void UsersPage::fillList()
{
	/* the place and the keyboard's place stay while the list is built again */
	const int keep = listScroll->verticalScrollBar()->value();
	QString focused;
	if (QWidget *f = QApplication::focusWidget();
	    f && listScroll->widget() && listScroll->widget()->isAncestorOf(f))
		focused = f->property("personId").toString();
	QVBoxLayout *v = newPage(listScroll);
	QWidget *page = listScroll->widget();
	const bool obsOn = data.value("at").toInteger() > 0;
	const bool hasCtl = !data.value("controller").toString().isEmpty();
	const QString web = obsOn ? data.value("web").toString() : QString();
	connectKey->setEnabled(!web.isEmpty());
	connectKey->setToolTip(web.isEmpty() ? tr("Open OBS first: it gives the address devices connect to") : web);

	if (!obsOn || !hasCtl) {
		auto *l = Kit::label(!obsOn ? tr("Open OBS to see who is connected. Answers given here wait until "
						 "OBS opens.")
					    : tr("No controller yet. Nobody can send clip lists until you choose one: "
						 "choose a person and press Make controller."),
				     "sub13", page);
		l->setWordWrap(true);
		l->setContentsMargins(4, 0, 4, 8);
		v->addWidget(l);
	}

	/* who asks to connect: amber cards on top */
	const QJsonArray waiting = data.value("waiting").toArray();
	for (const QJsonValue &wv : waiting) {
		const QJsonObject o = wv.toObject();
		const QString id = o.value("id").toString();
		auto *c = new ClickRow(page, this, "ask", [this, id] { openPerson(id); });
		c->setProperty("personId", id);
		auto *h = new QHBoxLayout(c);
		h->setContentsMargins(14, 10, 10, 10);
		h->setSpacing(8);
		auto *words = new QVBoxLayout;
		words->setSpacing(0);
		words->addWidget(new Pages::ElideLabel(tr("%1 wants to connect").arg(personName(o)), "wait", c));
		words->addWidget(
			Kit::label((o.value("browser").toBool() ? tr("Browser") : tr("Phone")) + " · " +
					   tr("asked at %1")
						   .arg(QDateTime::fromMSecsSinceEpoch(o.value("at").toInteger())
								.toString("HH:mm")),
				   "sub", c));
		h->addLayout(words, 1);
		auto *allow = Pages::key(tr("Allow"), "amber", c);
		auto *deny = Pages::key(tr("Deny"), "", c);
		allow->setAccessibleName(tr("Allow %1").arg(personName(o)));
		deny->setAccessibleName(tr("Deny %1").arg(personName(o)));
		connect(allow, &QPushButton::clicked, this, [id] { act("allow", id); });
		connect(deny, &QPushButton::clicked, this, [id] { act("deny", id); });
		h->addWidget(allow);
		h->addWidget(deny);
		c->setAccessibleName(tr("%1 wants to connect").arg(personName(o)));
		v->addWidget(c);
		v->addSpacing(4);
	}

	/* the controller first, then the allowed */
	QList<QJsonObject> people;
	for (const QJsonValue &d : data.value("devices").toArray())
		people << d.toObject();
	std::stable_sort(people.begin(), people.end(), [](const QJsonObject &a, const QJsonObject &b) {
		return a.value("controller").toBool() && !b.value("controller").toBool();
	});
	QSettings seen;
	for (const QJsonObject &o : people) {
		const QString id = o.value("id").toString(), name = personName(o);
		const bool isCtl = o.value("controller").toBool(), on = o.value("online").toBool();
		auto *r = new ClickRow(page, this, "personRow", [this, id] { openPerson(id); });
		r->setProperty("personId", id);
		if (id == current)
			r->setProperty("sel", true);
		auto *h = new QHBoxLayout(r);
		h->setContentsMargins(10, 8, 12, 8);
		h->setSpacing(12);
		h->addWidget(Kit::initialAvatar(name, id, 36, r));
		auto *words = new QVBoxLayout;
		words->setSpacing(0);
		words->addWidget(new Pages::ElideLabel(name, "b14", r));
		QString state = on ? tr("Online") : tr("Offline");
		if (on && o.value("since").toInteger() > 0)
			state = tr("Online since %1")
					.arg(QDateTime::fromMSecsSinceEpoch(o.value("since").toInteger())
						     .toString("HH:mm"));
		if (o.value("browser").toBool())
			state = tr("Browser") + " · " + (on ? tr("online") : tr("offline"));
		words->addWidget(Kit::dotLabel(state, on ? Kit::online : Kit::muted, r, Kit::text2, 12));
		h->addLayout(words, 1);
		const int fresh = o.value("listCount").toInt() > 0
					  ? freshLists(id, seen.value("seenLists/" + id).toLongLong())
					  : 0;
		if (fresh > 0)
			h->addWidget(
				Kit::pill(fresh == 1 ? tr("1 new list") : tr("%1 new lists").arg(fresh), "blue", r));
		h->addWidget(Kit::label(isCtl ? tr("Controller") : tr("Listener"), isCtl ? "roleCtl" : "role", r));
		r->setAccessibleName(name + ", " + (isCtl ? tr("Controller") : tr("Listener")) + ", " + state);
		v->addWidget(r);
	}
	if (people.isEmpty() && waiting.isEmpty()) {
		QPushButton *k = nullptr;
		v->addWidget(
			Pages::empty(tr("Nobody yet"),
				     tr("Phones and browsers ask to connect here. Connect a device shows the address "
					"and the QR code to scan."),
				     page, &k, tr("Connect a device")));
		connect(k, &QPushButton::clicked, this, &UsersPage::connectDevice);
		k->setEnabled(!web.isEmpty());
	}

	/* the booth's PIN: a new phone or browser enters it before OBS asks to allow it (the plugin
	 * sets the same one under Tools, OBS Director; both keep it in the booth folder) */
	{
		const bool on = BoothPin::isSet();
		auto *line = new QFrame(page);
		line->setObjectName("sentList");
		auto *h = new QHBoxLayout(line);
		h->setContentsMargins(12, 14, 8, 8);
		h->setSpacing(10);
		h->addWidget(Kit::glyphLabel("lock", on ? Kit::blue : Kit::text2, 20, line));
		auto *words = new QVBoxLayout;
		words->setSpacing(0);
		words->addWidget(Kit::label(on ? tr("Booth PIN is on") : tr("Booth PIN is off"), "b14", line));
		auto *state = Kit::label(on ? tr("New devices type 4 numbers first")
					    : tr("Anyone on the network can ask to connect"),
					 "sub", line);
		state->setWordWrap(true);
		state->setToolTip(Kit::pinState(on));
		words->addWidget(state);
		h->addLayout(words, 1);
		if (on) {
			auto *off = Pages::key(tr("Turn off"), "text", line);
			off->setAccessibleName(tr("Turn off the booth PIN"));
			connect(off, &QPushButton::clicked, this, [this] {
				later([this] {
					BoothPin::clear();
					refresh(true);
				});
			});
			h->addWidget(off);
		}
		auto *set = Pages::key(on ? tr("Change PIN") : tr("Set PIN"), "", line);
		connect(set, &QPushButton::clicked, this, [this] {
			later([this] {
				const QString pin = Kit::askNewPin(this);
				if (!pin.isEmpty() && !BoothPin::set(pin))
					QMessageBox::warning(this, tr("Booth PIN"), tr("The PIN couldn't be saved."));
				refresh(true);
			});
		});
		h->addWidget(set);
		v->addSpacing(8);
		v->addWidget(line);
	}

	/* the denied, folded at the end */
	const QJsonArray denied = data.value("denied").toArray();
	if (!denied.isEmpty()) {
		auto *fold = new ClickRow(page, this, "personRow", [this] {
			deniedOpen = !deniedOpen;
			fillList();
		});
		auto *h = new QHBoxLayout(fold);
		h->setContentsMargins(8, 8, 12, 8);
		h->setSpacing(8);
		h->addWidget(Kit::glyphLabel(deniedOpen ? "expand" : "chev", Kit::text2, 20, fold));
		h->addWidget(Kit::label(tr("Denied · %1").arg(denied.size()), "section", fold), 1);
		fold->setAccessibleName(
			tr("Denied, %1, %2").arg(denied.size()).arg(deniedOpen ? tr("open") : tr("folded")));
		fold->setProperty("personId", "denied-fold");
		fold->setProperty("expanded", deniedOpen);
		v->addSpacing(8);
		v->addWidget(fold);
		if (deniedOpen)
			for (const QJsonValue &dv : denied) {
				const QJsonObject o = dv.toObject();
				const QString id = o.value("id").toString();
				auto *r = new ClickRow(page, this, "personRow", [this, id] { openPerson(id); });
				r->setProperty("personId", id);
				if (id == current)
					r->setProperty("sel", true);
				auto *rh = new QHBoxLayout(r);
				rh->setContentsMargins(10, 8, 12, 8);
				rh->setSpacing(12);
				rh->addWidget(Kit::initialAvatar(personName(o), id, 36, r));
				auto *words = new QVBoxLayout;
				words->setSpacing(0);
				words->addWidget(new Pages::ElideLabel(personName(o), "b14", r));
				words->addWidget(Kit::label(tr("denied %1").arg(when(o.value("at").toInteger(), false)),
							    "sub", r));
				rh->addLayout(words, 1);
				auto *again = Pages::key(tr("Allow instead"), "", r);
				connect(again, &QPushButton::clicked, this, [id] { act("allow", id); });
				rh->addWidget(again);
				r->setAccessibleName(personName(o) + ", " + tr("Denied"));
				v->addWidget(r);
			}
	}
	v->addStretch(1);
	page->layout()->activate();
	listScroll->verticalScrollBar()->setValue(keep);
	if (!focused.isEmpty())
		for (QFrame *f : page->findChildren<QFrame *>())
			if (f->property("personId").toString() == focused)
				f->setFocus(Qt::OtherFocusReason);
}

/* ---------------- one person ---------------- */

void UsersPage::fillPerson()
{
	QVBoxLayout *v = newPage(personScroll, "personPage");
	v->setContentsMargins(20, 16, 20, 16);
	v->setSpacing(6);
	QWidget *page = personScroll->widget();
	if (current.isEmpty()) {
		v->addWidget(Pages::empty(tr("Choose a person"),
					  tr("What they may do and the clip lists they sent show here."), page));
		v->addStretch(1);
		return;
	}
	const QJsonObject p = person(current);
	const QString id = current, name = personName(p);
	auto *back = Pages::key(tr("Users"), "crumb", page, "back");
	back->setObjectName("back");
	back->setAccessibleName(tr("Back to Users"));
	connect(back, &QPushButton::clicked, this, &UsersPage::showList);
	v->addWidget(back, 0, Qt::AlignLeft);
	if (p.isEmpty()) {
		v->addWidget(Kit::label(tr("This person is no longer on the list."), "sub13", page));
		v->addStretch(1);
		return;
	}
	const QString grp = p.value("group").toString();
	const bool isCtl = p.value("controller").toBool();
	const bool hasCtl = !data.value("controller").toString().isEmpty();
	const bool online = grp == "waiting" || p.value("online").toBool();

	/* the name, with what to do to them on the right */
	auto *head = new QHBoxLayout;
	head->setSpacing(14);
	head->addWidget(Kit::initialAvatar(name, id, 52, page), 0, Qt::AlignTop);
	auto *words = new QVBoxLayout;
	words->setSpacing(2);
	auto *big = Kit::label(name, "", page);
	Kit::style(big, "font-size: 22px; font-weight: 600;");
	big->setWordWrap(true);
	words->addWidget(big);
	QString kind;
	if (grp == "waiting")
		kind = (p.value("browser").toBool() ? tr("Web browser") : tr("Phone")) + " · " +
		       tr("waiting for your OK");
	else if (grp == "denied")
		kind = tr("Denied %1").arg(when(p.value("at").toInteger()));
	else
		kind = (p.value("browser").toBool() ? tr("Web browser") : tr("OBS Director app")) +
		       (p.value("approvedAt").toInteger() > 0 /* when it was allowed, if known */
				? " · " + tr("allowed %1").arg(when(p.value("approvedAt").toInteger(), false))
				: QString());
	QString state = online ? tr("Online") : tr("Offline");
	if (online && p.value("since").toInteger() > 0)
		state = tr("Online since %1")
				.arg(QDateTime::fromMSecsSinceEpoch(p.value("since").toInteger()).toString("HH:mm"));
	auto *kindLabel = Kit::label(kind, "sub13", page);
	kindLabel->setWordWrap(true);
	words->addWidget(kindLabel);
	words->addWidget(Kit::dotLabel(state, online ? Kit::online : Kit::muted, page, Kit::text2, 13));
	head->addLayout(words, 1);
	auto askRemove = [this, id, name] {
		if (QMessageBox::question(
			    this, tr("Remove %1?").arg(name),
			    tr("%1 is disconnected. Next time it connects, the booth is asked again.").arg(name)) !=
		    QMessageBox::Yes)
			return;
		act("remove", id);
		later([this] { showList(); });
	};
	if (grp == "waiting") {
		auto *allow = Pages::key(tr("Allow"), "amber", page);
		auto *deny = Pages::key(tr("Deny"), "", page);
		connect(allow, &QPushButton::clicked, this, [id] { act("allow", id); });
		connect(deny, &QPushButton::clicked, this, [id] { act("deny", id); });
		head->addWidget(allow, 0, Qt::AlignTop);
		head->addWidget(deny, 0, Qt::AlignTop);
	} else if (grp == "denied") {
		auto *again = Pages::key(tr("Allow instead"), "", page);
		connect(again, &QPushButton::clicked, this, [id] { act("allow", id); });
		head->addWidget(again, 0, Qt::AlignTop);
		head->addWidget(Pages::more(page, tr("More for %1").arg(name),
					    [this, id](QMenu &m) {
						    m.addAction(tr("Forget"), this, [this, id] {
							    act("remove", id);
							    later([this] { showList(); });
						    });
					    }),
				0, Qt::AlignTop);
	} else {
		if (!isCtl) {
			auto *ctlButton = Pages::key(tr("Make controller"), "", page);
			connect(ctlButton, &QPushButton::clicked, this, [this, id, name] {
				if (QMessageBox::question(this, tr("Make %1 the controller?").arg(name),
							  tr("%1 can then do everything: write the booth list and get "
							     "video from this PC. The controller there now becomes a "
							     "listener.")
								  .arg(name)) != QMessageBox::Yes)
					return;
				act("controller", id, {{"on", true}});
			});
			head->addWidget(ctlButton, 0, Qt::AlignTop);
		}
		head->addWidget(
			Pages::more(
				page, tr("More for %1").arg(name),
				[this, id, name, isCtl, askRemove](QMenu &m) {
					if (isCtl)
						m.addAction(tr("Stop being the controller"), this,
							    [id] { act("controller", id, {{"on", false}}); });
					m.addAction(tr("Deny…"), this, [this, id, name] {
						if (QMessageBox::question(
							    this, tr("Deny %1?").arg(name),
							    tr("%1 is disconnected and can't connect again unless you press "
							       "Allow instead.")
								    .arg(name)) == QMessageBox::Yes)
							act("deny", id);
					});
					m.addAction(tr("Remove…"), this, askRemove);
				}),
			0, Qt::AlignTop);
	}
	v->addLayout(head);
	v->addSpacing(10);

	auto section = [&](const QString &title) {
		auto *l = Kit::label(title, "section", page);
		l->setWordWrap(true); /* a long name never makes the page wider than its column */
		l->setContentsMargins(0, 10, 0, 4);
		v->addWidget(l);
	};
	auto rightRow = [&](const QString &title, const QString &sub, QWidget *right) {
		auto *r = new QFrame(page);
		r->setObjectName("rightRow");
		auto *h = new QHBoxLayout(r);
		h->setContentsMargins(0, 10, 0, 10);
		h->setSpacing(12);
		auto *wv = new QVBoxLayout;
		wv->setSpacing(1);
		auto *t = Kit::label(title, "b14", r);
		t->setWordWrap(true);
		auto *s = Kit::label(sub, "sub", r);
		s->setWordWrap(true);
		wv->addWidget(t);
		wv->addWidget(s);
		h->addLayout(wv, 1);
		if (right) {
			right->setParent(r);
			right->setAccessibleName(title + ": " + sub);
			h->addWidget(right);
		}
		v->addWidget(r);
	};
	/* a right everyone has is a tick, not a switch */
	auto tick = [&] {
		return Kit::glyphLabel("check", Kit::ok, 22, page);
	};
	section(tr("What %1 can do").arg(name));
	if (grp != "devices") {
		rightRow(grp == "waiting" ? tr("Nothing yet") : tr("Nothing"),
			 grp == "waiting" ? tr("Once allowed, %1 can listen to the service.").arg(name)
					  : tr("%1 can't connect unless you press Allow instead.").arg(name),
			 nullptr);
		v->addStretch(1);
		return;
	}
	rightRow(tr("Listen to the service"), tr("Every allowed device can"), tick());
	if (isCtl) {
		rightRow(tr("Send clip lists to the booth"), tr("The controller writes the booth list itself"), tick());
	} else {
		auto *lists = new Kit::Toggle(page);
		lists->setFocusPolicy(Qt::TabFocus);
		lists->setChecked(p.value("lists").toBool());
		lists->setEnabled(hasCtl);
		connect(lists, &QAbstractButton::toggled, this, [id](bool on) { act("lists", id, {{"on", on}}); });
		rightRow(tr("Send clip lists to the booth"),
			 hasCtl ? tr("They show here, under %1's name").arg(name) : tr("Choose a controller first"),
			 lists);
	}
	rightRow(tr("Get video from the PC, send the official clip list"),
		 isCtl ? tr("%1 is the controller").arg(name) : tr("Only the controller"),
		 isCtl ? tick() : Kit::glyphLabel("lock", Kit::muted, 20, page));

	/* the clip lists they sent, newest first */
	const QJsonArray ls = BoothFiles::readJson(userFile(id)).value("lists").toArray();
	section(tr("Clip lists from %1").arg(name));
	if (ls.isEmpty())
		rightRow(
			tr("None yet"),
			isCtl ? tr("The controller writes the booth list itself.")
			      : tr("When %1 sends a clip list, it shows here. Nothing goes on the booth list until you "
				   "add it.")
					.arg(name),
			nullptr);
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
		auto *r = new QFrame(page);
		r->setObjectName("sentList");
		r->setProperty("listIndex", k);
		auto *h = new QHBoxLayout(r);
		h->setContentsMargins(0, 10, 0, 10);
		h->setSpacing(12);
		h->addWidget(listIcon(r));
		const int n = int(l.value("clips").toArray().size());
		QString sub = n == 1 ? tr("1 clip") : tr("%1 clips").arg(n);
		if (added)
			sub += " · " + tr("added to the booth list %1").arg(when(l.value("addedAt").toInteger()));
		else
			sub += " · " + tr("sent %1").arg(when(l.value("sent").toInteger()));
		if (fresh)
			sub += " · " + tr("new");
		const QString file = l.value("file").toString();
		auto *w = new QVBoxLayout;
		w->setSpacing(0);
		auto *day = new Pages::ElideLabel(QString(), "b14", r);
		MainWindow::sayService(day, file);
		w->addWidget(day);
		w->addWidget(new Pages::ElideLabel(sub, "sub", r));
		h->addLayout(w, 1);
		auto *openB = Pages::key(tr("Open"), "o", r);
		openB->setAccessibleName(tr("Open the clip list"));
		const qint64 sent = l.value("sent").toInteger();
		connect(openB, &QPushButton::clicked, this,
			[this, id, file, sent, name] { openListOf(id, file, sent, name); });
		h->addWidget(openB);
		if (added) {
			h->addWidget(Kit::pill(tr("Added"), "sayOk", r));
			auto *show = Pages::key(tr("Show in Sessions"), "text", r);
			connect(show, &QPushButton::clicked, this, [this, file] { emit showService(file); });
			h->addWidget(show);
		} else {
			auto *add = Pages::key(tr("Add to booth list"), "p", r);
			add->setAccessibleName(tr("Add to the booth list"));
			connect(add, &QPushButton::clicked, this, [this, id, name, file, sent] {
				later([this, id, name, file, sent] { addList(id, name, file, sent); });
			});
			h->addWidget(add);
		}
		v->addWidget(r);
	}
	v->addStretch(1);
	markSeen(id);
}

/* the address and its QR code, for a phone's camera */
void UsersPage::connectDevice()
{
	const QString web = data.value("at").toInteger() > 0 ? data.value("web").toString() : QString();
	if (web.isEmpty())
		return;
	QDialog d(this);
	d.setWindowTitle(tr("Connect a device"));
	d.setProperty("pcpage", true);
	auto *v = new QVBoxLayout(&d);
	v->setContentsMargins(24, 20, 24, 20);
	v->setSpacing(12);
	v->addWidget(Kit::label(tr("Connect a device"), "h1", &d));
	auto *how =
		Kit::label(tr("On the booth's network, point a phone's camera at the code, or type the address in a "
			      "browser. OBS Director opens and asks the booth to let it in."),
			   "sub13", &d);
	how->setWordWrap(true);
	how->setMaximumWidth(320);
	v->addWidget(how);
	auto *code = new QLabel(&d);
	code->setPixmap(qrPixmap(web, 260, d.devicePixelRatioF()));
	code->setFixedSize(260, 260);
	code->setStyleSheet("background:white;border-radius:16px;");
	code->setAccessibleName(tr("QR code for %1").arg(web));
	v->addWidget(code, 0, Qt::AlignHCenter);
	auto *row = new QHBoxLayout;
	auto *link = Kit::label(web, "link", &d);
	link->setTextInteractionFlags(Qt::TextSelectableByMouse);
	row->addWidget(link, 1);
	auto *copy = Pages::key(tr("Copy"), "o", &d);
	copy->setAccessibleName(tr("Copy the address"));
	connect(copy, &QPushButton::clicked, &d, [web, copy] {
		QGuiApplication::clipboard()->setText(web);
		copy->setText(tr("Copied"));
	});
	row->addWidget(copy);
	v->addLayout(row);
	auto *close = Pages::key(tr("Close"), "p", &d);
	connect(close, &QPushButton::clicked, &d, &QDialog::accept);
	v->addWidget(close, 0, Qt::AlignRight);
	close->setDefault(true);
	close->setFocus(); /* Enter closes it; the ring isn't on Copy */
	Kit::darkTitleBar(&d);
	d.exec();
}

void UsersPage::roles()
{
	QDialog d(this);
	d.setWindowTitle(tr("What each role can do"));
	d.setMinimumWidth(Kit::px(520));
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
		Kit::fixedSize(num, 34, 34);
		num->setAlignment(Qt::AlignCenter);
		Kit::style(num, QString("background:%1;color:%2;border-radius: 10px;font-weight:700;font-size: 13px;")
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

/* a person's list by what it is: the plugin keeps one list per recording, a newer one in its place
 * when the phone sends that day again, so the recording and when it was sent name it */
static int findList(const QJsonArray &ls, const QString &file, qint64 sent)
{
	for (int i = 0; i < ls.size(); i++)
		if (ls[i].toObject().value("file").toString() == file &&
		    ls[i].toObject().value("sent").toInteger() == sent)
			return i;
	return -1;
}

void UsersPage::openListOf(const QString &id, const QString &file, qint64 sent, const QString &name)
{
	/* as it is now: sent again since, the newer one of that day */
	const QJsonArray ls = BoothFiles::readJson(userFile(id)).value("lists").toArray();
	int i = findList(ls, file, sent);
	for (int k = 0; i < 0 && k < ls.size(); k++)
		if (ls[k].toObject().value("file").toString() == file)
			i = k;
	if (i < 0) {
		QMessageBox::information(this, tr("Clip list"), tr("This clip list isn't there any more."));
		refresh(true);
		return;
	}
	openList(ls[i].toObject(), name);
}

void UsersPage::addList(const QString &id, const QString &name, const QString &file, qint64 sent)
{
	const QString path = userFile(id);
	/* the list read fresh, before and again after the question: the plugin may write meanwhile */
	auto fresh = [&](QJsonObject *list) {
		const QJsonArray ls = BoothFiles::readJson(path).value("lists").toArray();
		const int i = findList(ls, file, sent);
		if (i < 0) {
			QMessageBox::information(this, tr("Add to the booth list"),
						 tr("%1 sent this day again since: look at the newer list.").arg(name));
			return false;
		}
		*list = ls[i].toObject();
		if (list->value("added").toBool()) {
			QMessageBox::information(this, tr("Add to the booth list"),
						 tr("This clip list is on the booth list already."));
			return false;
		}
		return true;
	};
	QJsonObject l;
	if (!fresh(&l)) {
		refresh(true);
		return;
	}
	const int count = int(l.value("clips").toArray().size());
	if (QMessageBox::question(
		    this, tr("Add to the booth list?"),
		    (count == 1 ? tr("1 clip from %1 goes on the booth list for %2, under their name.")
				: tr("%1 clips from %2 go on the booth list for %3, under their name.").arg(count))
				    .arg(name, MainWindow::serviceName(file)) +
			    " " + tr("The controller can still change or remove them.")) != QMessageBox::Yes)
		return;
	if (!fresh(&l)) {
		refresh(true);
		return;
	}
	/* the booth adds them by hand, as if the controller had: official, numbered, by this person. A
	 * clip already there (an earlier try that went part of the way) is updated, not added twice. */
	const QJsonArray clips = l.value("clips").toArray();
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
		/* marked on the same list read once more: a list that arrived meanwhile stays */
		QJsonObject u = BoothFiles::readJson(path);
		QJsonArray ls = u.value("lists").toArray();
		const int i = findList(ls, file, sent);
		if (i >= 0) {
			QJsonObject now = ls[i].toObject();
			now["added"] = true;
			now["addedAt"] = QDateTime::currentMSecsSinceEpoch();
			ls[i] = now;
			u["lists"] = ls;
			BoothFiles::writeJson(path, u);
		}
	}
	if (!err.isEmpty())
		QMessageBox::warning(
			this, tr("Some clips weren't added"),
			tr("%1 of %2 clips went on the booth list (%3).").arg(added).arg(clips.size()).arg(err));
	refresh(true);
}
