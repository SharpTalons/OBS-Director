/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "users-page.hpp"

#include "booth-lists.hpp"

#include <QCheckBox>
#include <QDateTime>
#include <QDialog>
#include <QDialogButtonBox>
#include <QDir>
#include <QFileInfo>
#include <QFrame>
#include <QHBoxLayout>
#include <QHeaderView>
#include <QLabel>
#include <QMessageBox>
#include <QPushButton>
#include <QRegularExpression>
#include <QScrollArea>
#include <QSettings>
#include <QSplitter>
#include <QTableWidget>
#include <QTreeWidget>
#include <QUuid>
#include <QVBoxLayout>

namespace {
QString when(qint64 ms)
{
	if (ms <= 0)
		return {};
	const QDateTime t = QDateTime::fromMSecsSinceEpoch(ms);
	const QDate d = t.date(), today = QDate::currentDate();
	if (d == today)
		return t.toString("HH:mm");
	if (d == today.addDays(-1))
		return UsersPage::tr("yesterday %1").arg(t.toString("HH:mm"));
	return t.toString("d MMM HH:mm");
}

QLabel *heading(const QString &text, QWidget *parent)
{
	auto *l = new QLabel(text, parent);
	QFont f = l->font();
	f.setBold(true);
	l->setFont(f);
	l->setContentsMargins(0, 12, 0, 2);
	return l;
}

QFrame *rule(QWidget *parent)
{
	auto *f = new QFrame(parent);
	f->setFrameShape(QFrame::HLine);
	f->setFrameShadow(QFrame::Sunken);
	return f;
}
} // namespace

UsersPage::UsersPage(QWidget *parent) : QWidget(parent)
{
	auto *v = new QVBoxLayout(this);
	v->setContentsMargins(0, 0, 0, 0);
	hint = new QLabel(this);
	hint->setWordWrap(true);
	v->addWidget(hint);
	auto *split = new QSplitter(this);
	people = new QTreeWidget(split);
	people->setColumnCount(2);
	people->setHeaderHidden(true);
	people->setRootIsDecorated(false);
	people->header()->setStretchLastSection(false);
	people->header()->setSectionResizeMode(0, QHeaderView::Stretch);
	people->header()->setSectionResizeMode(1, QHeaderView::ResizeToContents);
	scroll = new QScrollArea(split);
	scroll->setWidgetResizable(true);
	scroll->setFrameShape(QFrame::NoFrame);
	split->addWidget(people);
	split->addWidget(scroll);
	split->setStretchFactor(0, 2);
	split->setStretchFactor(1, 3);
	split->setSizes({400, 600});
	split->setChildrenCollapsible(false);
	people->setMinimumWidth(320);
	scroll->setMinimumWidth(340);
	people->setStyleSheet("QTreeWidget::item{padding:5px 2px}");
	v->addWidget(split, 1);
	connect(people, &QTreeWidget::currentItemChanged, this, [this](QTreeWidgetItem *it) {
		const QString id = it ? it->data(0, Qt::UserRole).toString() : QString();
		if (id.isEmpty() || id == current)
			return;
		current = id;
		showPerson();
	});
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
	fill();
	showPerson();
	emit changed();
	return true;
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

void UsersPage::fill()
{
	const bool obsOn = data.value("at").toInteger() > 0;
	const QString controller = data.value("controller").toString();
	QStringList lines;
	if (!obsOn)
		lines << tr("Open OBS to see who is connected. Changes made here are kept and take effect when "
			    "OBS opens.");
	else if (controller.isEmpty())
		lines << tr("No controller yet. Nobody can send clip lists until you choose one: open a person and "
			    "press Make controller.");
	else
		lines << tr("The controller does everything. Listeners can listen, and send a clip list if you let "
			    "them.");
	hint->setText(lines.join('\n'));

	people->clear();
	auto group = [&](const QString &title) {
		auto *g = new QTreeWidgetItem(people, {title});
		QFont f = g->font(0);
		f.setBold(true);
		g->setFont(0, f);
		g->setFlags(Qt::ItemIsEnabled);
		g->setFirstColumnSpanned(true);
		return g;
	};
	auto row = [&](QTreeWidgetItem *g, const QJsonObject &o, const QString &line) {
		auto *it = new QTreeWidgetItem(g, {o.value("name").toString(tr("Unnamed phone")) + "\n" + line});
		it->setData(0, Qt::UserRole, o.value("id").toString());
		if (o.value("id").toString() == current)
			people->setCurrentItem(it);
		return it;
	};
	auto buttons = [&](QTreeWidgetItem *it, const QList<QPair<QString, std::function<void()>>> &list) {
		auto *w = new QWidget(people);
		auto *h = new QHBoxLayout(w);
		h->setContentsMargins(0, 2, 4, 2);
		for (const auto &b : list) {
			auto *p = new QPushButton(b.first, w);
			const auto fn = b.second;
			connect(p, &QPushButton::clicked, this, [fn] { fn(); });
			h->addWidget(p);
		}
		people->setItemWidget(it, 1, w);
	};

	const QJsonArray waiting = data.value("waiting").toArray();
	auto *gw = group(tr("Waiting for your OK (%1)").arg(waiting.size()));
	for (const QJsonValue &v : waiting) {
		const QJsonObject o = v.toObject();
		const QString id = o.value("id").toString();
		auto *it = row(gw, o,
			       (o.value("browser").toBool() ? tr("Web browser") : tr("Phone")) + " · " +
				       tr("asked at %1").arg(when(o.value("at").toInteger())));
		buttons(it, {{tr("Allow"),
			      [id] {
				      act("allow", id);
			      }},
			     {tr("Deny"), [id] {
				      act("deny", id);
			      }}});
	}
	if (waiting.isEmpty())
		new QTreeWidgetItem(gw, {tr("Nobody is waiting")});

	QJsonArray allowed;
	QJsonObject ctl;
	for (const QJsonValue &v : data.value("devices").toArray()) {
		if (v.toObject().value("controller").toBool())
			ctl = v.toObject();
		else
			allowed.append(v);
	}
	auto *gc = group(tr("Controller"));
	if (ctl.isEmpty())
		new QTreeWidgetItem(gc, {tr("Nobody yet")});
	else
		row(gc, ctl,
		    (ctl.value("online").toBool() ? tr("Online") : tr("Offline")) + " · " + tr("Can do everything"));

	auto *ga = group(tr("Allowed (%1)").arg(allowed.size()));
	for (const QJsonValue &v : allowed) {
		const QJsonObject o = v.toObject();
		QString line = o.value("online").toBool() ? tr("Online") : tr("Offline");
		line += " · " + (o.value("lists").toBool() ? tr("Can send clip lists") : tr("Listens only"));
		const int n = o.value("listCount").toInt();
		if (n > 0)
			line += " · " + (n == 1 ? tr("1 list") : tr("%1 lists").arg(n));
		row(ga, o, line);
	}
	if (allowed.isEmpty())
		new QTreeWidgetItem(ga, {tr("Nobody yet")});

	const QJsonArray denied = data.value("denied").toArray();
	auto *gd = group(tr("Denied (%1)").arg(denied.size()));
	for (const QJsonValue &v : denied) {
		const QJsonObject o = v.toObject();
		const QString id = o.value("id").toString();
		auto *it = row(gd, o, tr("Denied %1").arg(when(o.value("at").toInteger())));
		buttons(it, {{tr("Allow instead"), [id] {
				      act("allow", id);
			      }}});
	}
	people->expandAll();
}

void UsersPage::openPerson(const QString &id)
{
	current = id;
	refresh(true);
}

void UsersPage::showPerson()
{
	/* a new panel each time: setWidget deletes the old one with everything in it */
	panel = new QWidget;
	panelLayout = new QVBoxLayout(panel);
	panelLayout->setContentsMargins(16, 4, 8, 8);
	scroll->setWidget(panel);
	const QJsonObject p = person(current);
	if (p.isEmpty()) {
		auto *l = new QLabel(tr("Pick a person to see what they can do and the clip lists they sent."), panel);
		l->setWordWrap(true);
		panelLayout->addWidget(l);
		panelLayout->addStretch(1);
		return;
	}
	const QString id = current, name = p.value("name").toString(tr("Unnamed phone"));
	const QString grp = p.value("group").toString();
	const bool isCtl = p.value("controller").toBool();
	const bool hasCtl = !data.value("controller").toString().isEmpty();

	auto *title = new QLabel(name, panel);
	QFont f = title->font();
	f.setPointSizeF(f.pointSizeF() * 1.5);
	f.setBold(true);
	title->setFont(f);
	title->setTextFormat(Qt::PlainText);
	panelLayout->addWidget(title);
	QString state;
	if (grp == "waiting")
		state = tr("Waiting for your OK");
	else if (grp == "denied")
		state = tr("Denied");
	else
		state = (isCtl ? tr("Controller") : tr("Allowed")) + " · " +
			(p.value("online").toBool() ? tr("online now") : tr("offline")) + " · " +
			tr("allowed %1").arg(when(p.value("approvedAt").toInteger()));
	panelLayout->addWidget(new QLabel(state, panel));

	auto *btns = new QHBoxLayout;
	auto add = [&](const QString &t, std::function<void()> fn) {
		auto *b = new QPushButton(t, panel);
		connect(b, &QPushButton::clicked, this, [fn] { fn(); });
		btns->addWidget(b);
		return b;
	};
	if (grp == "waiting") {
		add(tr("Allow"), [id] { act("allow", id); });
		add(tr("Deny"), [id] { act("deny", id); });
	} else if (grp == "denied") {
		add(tr("Allow instead"), [id] { act("allow", id); });
		add(tr("Forget"), [id] { act("remove", id); });
	} else {
		if (isCtl)
			add(tr("Stop being the controller"), [id] { act("controller", id, {{"on", false}}); });
		else
			add(tr("Make controller"), [id] { act("controller", id, {{"on", true}}); });
		add(tr("Deny"), [this, id, name] {
			if (QMessageBox::question(this, tr("Deny %1?").arg(name),
						  tr("%1 is disconnected and can't connect again unless you press Allow "
						     "instead.")
							  .arg(name)) == QMessageBox::Yes)
				act("deny", id);
		});
		add(tr("Remove"), [this, id, name] {
			if (QMessageBox::question(this, tr("Remove %1?").arg(name),
						  tr("%1 is disconnected. Next time it connects, the booth is asked "
						     "again.")
							  .arg(name)) == QMessageBox::Yes)
				act("remove", id);
		});
	}
	btns->addStretch(1);
	panelLayout->addLayout(btns);

	if (grp == "devices") {
		panelLayout->addWidget(rule(panel));
		panelLayout->addWidget(heading(tr("What %1 can do").arg(name), panel));
		auto right = [&](const QString &text, bool on, bool canChange, const QString &note) {
			auto *c = new QCheckBox(text, panel);
			c->setChecked(on);
			c->setEnabled(canChange);
			if (!note.isEmpty())
				c->setToolTip(note);
			panelLayout->addWidget(c);
			if (!note.isEmpty()) {
				auto *l = new QLabel(note, panel);
				l->setContentsMargins(24, 0, 0, 4);
				l->setStyleSheet("color:palette(mid)");
				l->setWordWrap(true);
				panelLayout->addWidget(l);
			}
			return c;
		};
		right(tr("Listen to the service"), true, false, tr("Everyone who is allowed can listen."));
		auto *lists =
			right(tr("Send clip lists to the booth"), isCtl || p.value("lists").toBool(), !isCtl && hasCtl,
			      isCtl    ? tr("The controller writes the booth list itself.")
			      : hasCtl ? tr("Their lists appear here, under their name. Nothing is added to the booth "
					    "list until you add it.")
				       : tr("Choose a controller first."));
		connect(lists, &QCheckBox::toggled, this, [id](bool on) { act("lists", id, {{"on", on}}); });
		right(tr("Get video from the PC"), isCtl, false, tr("Only the controller."));
		right(tr("Write the booth's clip list"), isCtl, false, tr("Only the controller."));

		panelLayout->addWidget(rule(panel));
		panelLayout->addWidget(heading(tr("Clip lists from %1").arg(name), panel));
		const QJsonArray ls = BoothFiles::readJson(userFile(id)).value("lists").toArray();
		if (ls.isEmpty())
			panelLayout->addWidget(new QLabel(tr("None yet."), panel));
		for (int i = 0; i < ls.size(); i++) {
			const QJsonObject l = ls[i].toObject();
			auto *h = new QHBoxLayout;
			const int n = int(l.value("clips").toArray().size());
			auto *t = new QLabel(l.value("file").toString() + "\n" +
						     (n == 1 ? tr("1 clip") : tr("%1 clips").arg(n)) + " · " +
						     tr("sent %1").arg(when(l.value("sent").toInteger())),
					     panel);
			t->setTextFormat(Qt::PlainText);
			h->addWidget(t, 1);
			auto *open = new QPushButton(tr("Open"), panel);
			connect(open, &QPushButton::clicked, this, [this, id, l] { openList(id, l); });
			h->addWidget(open);
			if (l.value("added").toBool()) {
				h->addWidget(new QLabel(tr("✓ On the booth list"), panel));
			} else {
				auto *b = new QPushButton(tr("Add to the booth list"), panel);
				b->setDefault(true);
				connect(b, &QPushButton::clicked, this, [this, id, name, i] { addList(id, name, i); });
				h->addWidget(b);
			}
			panelLayout->addLayout(h);
		}
		markSeen(id);
	}
	panelLayout->addStretch(1);
}

void UsersPage::openList(const QString &id, const QJsonObject &list)
{
	Q_UNUSED(id);
	QDialog d(this);
	d.setWindowTitle(tr("Clip list · %1").arg(list.value("file").toString()));
	d.resize(560, 380);
	auto *v = new QVBoxLayout(&d);
	const QJsonArray clips = list.value("clips").toArray();
	auto *t = new QTableWidget(int(clips.size()), 3, &d);
	t->setHorizontalHeaderLabels({tr("Clip"), tr("Times"), tr("Length")});
	t->horizontalHeader()->setSectionResizeMode(0, QHeaderView::Stretch);
	t->verticalHeader()->hide();
	t->setEditTriggers(QAbstractItemView::NoEditTriggers);
	for (int r = 0; r < clips.size(); r++) {
		const QJsonObject c = clips[r].toObject();
		const qint64 from = c.value("from").toInteger(), to = c.value("to").toInteger();
		qint64 len = to - from;
		for (const QJsonValue &k : c.value("skips").toArray())
			len -= k.toArray().at(1).toInteger() - k.toArray().at(0).toInteger();
		const QString title = c.value("title").toString();
		t->setItem(r, 0, new QTableWidgetItem(title.isEmpty() ? tr("Clip %1").arg(r + 1) : title));
		t->setItem(r, 1, new QTableWidgetItem(BoothLists::hms(from) + " – " + BoothLists::hms(to)));
		t->setItem(r, 2, new QTableWidgetItem(BoothLists::hms(len)));
	}
	v->addWidget(t, 1);
	auto *bb = new QDialogButtonBox(QDialogButtonBox::Close, &d);
	connect(bb, &QDialogButtonBox::rejected, &d, &QDialog::reject);
	v->addWidget(bb);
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
				    .arg(name, file) +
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
}
