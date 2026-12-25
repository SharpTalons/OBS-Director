/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "services-page.hpp"
#include "cutter-engine.hpp"
#include "main-window.hpp"
#include "ui-kit.hpp"

#include "booth-lists.hpp"

#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFileInfo>
#include <QHBoxLayout>
#include <QKeyEvent>
#include <QLabel>
#include <QLineEdit>
#include <QLocale>
#include <QPainterPath>
#include <QMenu>
#include <QMouseEvent>
#include <QPainter>
#include <QPushButton>
#include <QScrollBar>
#include <QTimer>
#include <QUrl>
#include <QVBoxLayout>

#include <algorithm>

using namespace Pages;

namespace {
bool keyReason(Qt::FocusReason r)
{
	return r == Qt::TabFocusReason || r == Qt::BacktabFocusReason || r == Qt::ShortcutFocusReason;
}
} // namespace

/* the day's number and month, in the day's hue; today's is filled with the bright tone */
class DateTile : public QWidget {
public:
	explicit DateTile(QWidget *parent) : QWidget(parent) { setFixedSize(44, 46); }
	void setDay(const QDate &d)
	{
		day = d;
		setVisible(d.isValid()); /* a recording with no known date has no tile */
		update();
	}

protected:
	void paintEvent(QPaintEvent *) override
	{
		if (!day.isValid())
			return;
		const Kit::DayTone tone = Kit::dayTone(day);
		const bool today = day == MainWindow::now().date();
		QPainter p(this);
		p.setRenderHint(QPainter::Antialiasing);
		p.setPen(Qt::NoPen);
		p.setBrush(today ? tone.bright : tone.fill);
		p.drawRoundedRect(QRectF(rect()), 12, 12);
		p.setPen(today ? tone.onBright : tone.onFill);
		QFont f = font();
		f.setPixelSize(19);
		f.setWeight(QFont::Bold);
		p.setFont(f);
		p.drawText(QRect(0, 4, width(), 24), Qt::AlignCenter, QString::number(day.day()));
		f.setPixelSize(10);
		p.setFont(f);
		p.drawText(QRect(0, 27, width(), 14), Qt::AlignCenter,
			   QLocale().standaloneMonthName(day.month(), QLocale::ShortFormat).toUpper().left(3));
	}

private:
	QDate day;
};

/* one service: its head, then its clips; while open the head is tinted with the day's hue and a
 * rail runs down beside the clips */
class ServiceCard : public QFrame {
public:
	using QFrame::QFrame;
	void setDay(const QDate &d)
	{
		day = d;
		update();
	}
	QWidget *head = nullptr, *rows = nullptr;

protected:
	void paintEvent(QPaintEvent *e) override
	{
		QFrame::paintEvent(e);
		if (rows->isHidden() || !day.isValid())
			return;
		const Kit::DayTone tone = Kit::dayTone(day);
		QPainter p(this);
		p.setRenderHint(QPainter::Antialiasing);
		QPainterPath inside;
		inside.addRoundedRect(QRectF(rect()).adjusted(1, 1, -1, -1), 15, 15);
		p.setClipPath(inside);
		p.fillRect(QRect(0, 0, width(), head->geometry().bottom() + 1),
			   Kit::mix(Kit::serviceCard, tone.fill, 0.14));
		p.fillRect(QRect(1, rows->y(), 4, rows->height()), tone.bright);
	}

private:
	QDate day;
};

/* a day's head: the arrow, the date tile, "Today, 09:30", "5 clips · 2 videos made", its one bright
 * key and ⋮; a click (or Enter, Space, ← →) folds it */
class DayHead : public QFrame {
public:
	DayHead(QWidget *parent, std::function<void(int)> fold) : QFrame(parent), fold(std::move(fold))
	{
		setObjectName("dayHead");
		setCursor(Qt::PointingHandCursor);
		setFocusPolicy(Qt::StrongFocus);
	}

protected:
	void mousePressEvent(QMouseEvent *e) override
	{
		if (e->button() == Qt::LeftButton)
			fold(0);
	}
	void keyPressEvent(QKeyEvent *e) override
	{
		if (e->key() == Qt::Key_Return || e->key() == Qt::Key_Enter || e->key() == Qt::Key_Space)
			fold(0);
		else if (e->key() == Qt::Key_Right)
			fold(1);
		else if (e->key() == Qt::Key_Left)
			fold(-1);
		else
			QFrame::keyPressEvent(e);
	}
	void focusInEvent(QFocusEvent *e) override
	{
		keyFocus = keyReason(e->reason());
		QFrame::focusInEvent(e);
	}
	void paintEvent(QPaintEvent *e) override
	{
		QFrame::paintEvent(e);
		if (hasFocus() && keyFocus) {
			QPainter p(this);
			p.setRenderHint(QPainter::Antialiasing);
			Kit::focusRing(p, QRectF(rect()), 15);
		}
	}

private:
	std::function<void(int)> fold;
	bool keyFocus = false;
};

/* a clip: picture, number and length; name; time · who; its state in words; one key; ⋮ */
class ClipRow : public QFrame {
public:
	ClipRow(ServicesPage *owner, const QString &recording, const QString &recordingPath, const QJsonObject &c,
		const QDate &day, QWidget *parent)
		: QFrame(parent),
		  file(recording),
		  path(recordingPath),
		  id(c.value("id").toString()),
		  clip(c),
		  page(owner)
	{
		key = file + "|" + id;
		setObjectName("clipRow");
		setProperty("clipKey", key);
		setProperty("clipFile", file);
		setProperty("clipPath", path);
		setProperty("clipId", id);
		setFocusPolicy(Qt::StrongFocus);
		setFixedHeight(66);
		auto *h = new QHBoxLayout(this);
		h->setContentsMargins(8, 7, 4, 7);
		h->setSpacing(14);
		pic = new Picture(c.value("n").toInt(), shortLen(lengthOf(c)), this);
		pic->setFixedSize(88, 50);
		pic->setDay(day);
		h->addWidget(pic);
		auto *words = new QVBoxLayout;
		words->setSpacing(1);
		QString who = c.value("by").toString();
		if (who.isEmpty() || c.value("byId").toString() == "clip-cutter")
			who = MainWindow::tr("Booth");
		auto *t = new ElideLabel(clipTitle(c), "b14", this);
		t->setToolTip(clipTitle(c) + "\n" + BoothLists::hms(c.value("from").toInteger()) + " – " +
			      BoothLists::hms(c.value("to").toInteger()) + " · " + shortLen(lengthOf(c)));
		words->addWidget(t);
		words->addWidget(
			new ElideLabel(BoothLists::hms(c.value("from").toInteger()) + " · " + who, "sub", this));
		h->addLayout(words, 1);
		h->addWidget(column(200, this, &stateLay, Qt::AlignHCenter));
		h->addWidget(column(150, this, &keyLay, Qt::AlignRight));
		h->addWidget(
			more(this, MainWindow::tr("More for %1").arg(clipTitle(c)), [this](QMenu &m) { fillMore(m); }));
		setAccessibleName(clipTitle(c));
		search = (clipTitle(c) + " " + who).toLower();
	}

	/* the clip's video: its state in words and its one key, built again only when the state changes */
	void setJob(const QJsonObject &j, bool live)
	{
		const QString st = j.value("state").toString();
		const bool changed = st == "done" && j.value("sig").toString() != BoothLists::signature(clip);
		const QString sig = j.isEmpty() ? QStringLiteral("none")
						: st + "|" + j.value("when").toString() + "|" + (changed ? "c" : "") +
							  "|" + j.value("id").toString() + (live ? "|live" : "");
		job = j;
		isLive = live;
		const int pct = qRound(j.value("progress").toDouble() * 100);
		if (sig == shown) {
			if (bar) {
				bar->setValue(j.value("progress").toDouble());
				state->setText(QStringLiteral("%1%").arg(pct));
				state->setAccessibleName(MainWindow::tr("Extracting %1%").arg(pct));
			}
			return;
		}
		shown = sig;
		clearColumn(stateLay);
		clearColumn(keyLay);
		bar = nullptr;
		act = nullptr;
		const QString out = j.value("output").toString(), jid = j.value("id").toString();
		ServicesPage *p = page;
		const QString f = file, pa = path, cid = id;
		auto say = [&](const QString &text, const char *tone) {
			state = Kit::pill(text, tone, this);
			state->setAccessibleName(text);
			stateLay->addWidget(state);
		};
		auto keyOf = [&](const QString &text, const char *kind, std::function<void()> fn) {
			act = Pages::key(text, kind, this);
			connect(act, &QPushButton::clicked, this, fn);
			keyLay->addWidget(act);
		};
		if (j.isEmpty() || st == "cancelled") {
			say(MainWindow::tr("No video yet"), "say");
			keyOf(MainWindow::tr("Extract video"), "",
			      [p, f, pa, cid, live] { Pages::makeVideo(p->engine, p, f, pa, cid, !live); });
			act->setAccessibleName(MainWindow::tr("Extract video using clip"));
		} else if (st == "done" && changed) {
			say(MainWindow::tr("Changed since the video"), "sayWait");
			keyOf(MainWindow::tr("Extract again"), "amber",
			      [p, f, pa, cid, live] { Pages::makeVideo(p->engine, p, f, pa, cid, !live); });
		} else if (st == "done") {
			say(MainWindow::tr("Video ready"), "sayOk");
			keyOf(MainWindow::tr("Open"), "", [out] { openFile(out); });
			act->setAccessibleName(MainWindow::tr("Open the video"));
		} else if (st == "cutting" || st == "checking") {
			bar = new Kit::Progress(this);
			bar->setFixedWidth(90);
			bar->setValue(j.value("progress").toDouble());
			stateLay->addWidget(bar);
			say(QStringLiteral("%1%").arg(pct), "sayBlue");
			state->setAccessibleName(MainWindow::tr("Extracting %1%").arg(pct));
			keyOf(MainWindow::tr("Pause"), "", [p, jid] { p->engine->setPaused(jid, true); });
		} else if (st == "failed") {
			say(MainWindow::tr("Didn't work"), "sayRed");
			state->setToolTip(j.value("error").toString());
			keyOf(MainWindow::tr("Try again"), "amber", [p, jid] { p->engine->retry(jid); });
		} else if (st == "missing" && j.value("reason").toString() == "video") {
			say(MainWindow::tr("Video not found"), "sayRed");
			keyOf(MainWindow::tr("Try again"), "amber", [p, jid] { p->engine->retry(jid); });
		} else if (st == "missing") {
			say(MainWindow::tr("Recording not found"), "sayRed");
			keyOf(MainWindow::tr("Find recording…"), "amber",
			      [p, j] { Pages::findRecording(p->engine, p, j); });
		} else if (st == "paused") {
			say(MainWindow::tr("Paused"), "say");
			keyOf(MainWindow::tr("Resume"), "", [p, jid] { p->engine->setPaused(jid, false); });
		} else if (j.value("errorCode").toString() == "disk_full") {
			say(MainWindow::tr("Waiting for space on the PC"), "sayRed");
			state->setToolTip(j.value("error").toString());
		} else if (j.value("when").toString() == "after") {
			say(MainWindow::tr("Starts after the service"), "say");
			keyOf(MainWindow::tr("Start now"), "", [p, jid] { p->engine->startNow(jid); });
		} else {
			say(MainWindow::tr("Waiting"), "say");
		}
		stateLay->addStretch(1); /* the state stands in the middle of its column */
		if (st == "done" && !out.isEmpty() && out != pictureOf && QFileInfo::exists(out)) {
			pictureOf = out;
			Thumbs::get().ask(out, std::min<qint64>(1000, jobLength(j) / 2), this,
					  [this](const QImage &img) { pic->setImage(img); });
		}
	}

	bool matches(const QString &q) const { return search.contains(q); }

	QString key, file, path, id;
	QJsonObject clip;

protected:
	void mousePressEvent(QMouseEvent *e) override
	{
		if (e->button() == Qt::LeftButton)
			page->choose(key);
		QFrame::mousePressEvent(e);
	}
	void mouseDoubleClickEvent(QMouseEvent *e) override
	{
		if (e->button() != Qt::LeftButton)
			return;
		ServicesPage *p = page;
		const QString f = file, pa = path, cid = id;
		QTimer::singleShot(0, p, [p, f, pa, cid] { emit p->editClip(f, pa, cid); });
	}
	void keyPressEvent(QKeyEvent *e) override
	{
		switch (e->key()) {
		case Qt::Key_Return:
		case Qt::Key_Enter:
			emit page->editClip(file, path, id);
			return;
		case Qt::Key_Space:
			if (act)
				act->click();
			return;
		case Qt::Key_Up:
			page->stepFrom(this, -1);
			return;
		case Qt::Key_Down:
			page->stepFrom(this, 1);
			return;
		case Qt::Key_Menu:
			for (QPushButton *b : findChildren<QPushButton *>())
				if (b->property("k").toString() == "kb")
					b->click();
			return;
		default:
			QFrame::keyPressEvent(e);
		}
	}
	void focusInEvent(QFocusEvent *e) override
	{
		keyFocus = keyReason(e->reason());
		if (keyFocus)
			page->choose(key);
		QFrame::focusInEvent(e);
	}
	void paintEvent(QPaintEvent *e) override
	{
		QFrame::paintEvent(e);
		if (hasFocus() && keyFocus) {
			QPainter p(this);
			p.setRenderHint(QPainter::Antialiasing);
			Kit::focusRing(p, QRectF(rect()), 10);
		}
	}

private:
	static void clearColumn(QHBoxLayout *l)
	{
		Kit::clear(l);
		l->addStretch(1);
	}
	void fillMore(QMenu &m)
	{
		ServicesPage *p = page;
		const QString f = file, pa = path, cid = id, out = job.value("output").toString();
		const QJsonObject j = job;
		const bool live = isLive;
		m.addAction(MainWindow::tr("Edit clip…"), p, [p, f, pa, cid] { emit p->editClip(f, pa, cid); });
		m.addAction(MainWindow::tr("Extract video using clip now"), p,
			    [p, f, pa, cid] { Pages::makeVideo(p->engine, p, f, pa, cid, true); });
		if (live)
			m.addAction(MainWindow::tr("Extract it after the service"), p,
				    [p, f, pa, cid] { Pages::makeVideo(p->engine, p, f, pa, cid, false); });
		if (!out.isEmpty() && QFileInfo::exists(out)) {
			m.addSeparator();
			m.addAction(MainWindow::tr("Open the video"), p, [out] { openFile(out); });
			m.addAction(MainWindow::tr("Show in folder"), p, [out] { showInFolder(out); });
		}
		if (!j.isEmpty()) {
			m.addSeparator();
			m.addAction(MainWindow::tr("Find recording…"), p,
				    [p, j] { Pages::findRecording(p->engine, p, j); });
			if (!j.value("detail").toString().isEmpty())
				m.addAction(MainWindow::tr("Details"), p, [p, j] { Pages::showDetails(p, j); });
		}
	}

	ServicesPage *page;
	Picture *pic = nullptr;
	QHBoxLayout *stateLay = nullptr, *keyLay = nullptr;
	QLabel *state = nullptr;
	Kit::Progress *bar = nullptr;
	QPushButton *act = nullptr;
	QString shown, pictureOf, search;
	QJsonObject job;
	bool isLive = false, keyFocus = false;
};

struct ServicesPage::Day {
	QString name, file, path;
	qint64 stamp = -1, began = 0;
	QDate date; /* the service's, not valid when nothing says it */
	QList<QJsonObject> clips;
	QWidget *box = nullptr, *rows = nullptr;
	ServiceCard *card = nullptr;
	DateTile *tile = nullptr;
	QLabel *month = nullptr;
	ElideLabel *fileName = nullptr;
	QVBoxLayout *rowsLay = nullptr;
	DayHead *head = nullptr;
	QLabel *chev = nullptr, *recPill = nullptr;
	ElideLabel *title = nullptr, *sub = nullptr;
	QPushButton *all = nullptr, *more = nullptr;
	QList<ClipRow *> list;
	bool built = false, recording = false;
};

ServicesPage::ServicesPage(CutterEngine *e, QWidget *parent) : PageScroll(tr("Services"), parent), engine(e)
{
	auto *find = addSearch(tr("Find a clip, person or day"));
	connect(find, &QLineEdit::textChanged, this, [this] { filter(); });
	auto *refreshKey = key(QString(), "kb", this, "replay");
	refreshKey->setToolTip(tr("Refresh (F5)"));
	refreshKey->setAccessibleName(tr("Refresh"));
	connect(refreshKey, &QPushButton::clicked, this, &ServicesPage::refreshNow);
	addAction(refreshKey);
	auto *folder = key(tr("Videos folder"), "o", this, "folder");
	folder->setAccessibleName(tr("Open videos folder"));
	connect(folder, &QPushButton::clicked, this, [this] { openVideosFolder(engine); });
	addAction(folder);

	QPushButton *toUsers = nullptr;
	nothing = empty(tr("No services yet"),
			tr("A service shows here when the controller's phone sends its booth list. Choose a "
			   "controller on Users."),
			widget(), &toUsers, tr("Go to Users"));
	connect(toUsers, &QPushButton::clicked, this, &ServicesPage::goToUsers);
	QPushButton *clear = nullptr;
	noMatch = empty(tr("Nothing found"), QString(), widget(), &clear, tr("Clear search"));
	noMatchLine = noMatch->findChildren<QLabel *>().value(1);
	connect(clear, &QPushButton::clicked, this, [this] { search->clear(); });
	body()->addWidget(nothing);
	body()->addWidget(noMatch);
	nothing->hide();
	noMatch->hide();
}

ServicesPage::~ServicesPage()
{
	qDeleteAll(days);
}

ServicesPage::Day *ServicesPage::dayOf(const QString &file) const
{
	for (Day *d : days)
		if (d->file == file)
			return d;
	return nullptr;
}

void ServicesPage::readLists()
{
	QDir dir(BoothFiles::lists());
	const QStringList names = dir.entryList({"*.json"}, QDir::Files, QDir::Name);
	bool renamed = false;
	/* gone lists go */
	for (int i = int(days.size()) - 1; i >= 0; i--)
		if (!names.contains(days[i]->name)) {
			MainWindow::dropService(days[i]->file);
			renamed = true;
			body()->removeWidget(days[i]->box);
			days[i]->box->deleteLater();
			delete days.takeAt(i);
		}
	for (const QString &n : names) {
		const qint64 stamp = QFileInfo(dir.filePath(n)).lastModified().toMSecsSinceEpoch();
		Day *d = nullptr;
		for (Day *x : days)
			if (x->name == n)
				d = x;
		if (d && d->stamp == stamp)
			continue;
		const QJsonObject list = BoothFiles::readJson(dir.filePath(n));
		if (!d) {
			d = new Day;
			d->name = n;
			days << d;
		}
		d->stamp = stamp;
		d->file = list.value("file").toString(QFileInfo(n).completeBaseName());
		d->path = list.value("path").toString();
		d->clips.clear();
		for (const QJsonValue &cv : list.value("clips").toArray())
			if (cv.toObject().value("state").toString() == "official")
				d->clips << cv.toObject();
		std::sort(d->clips.begin(), d->clips.end(), [](const QJsonObject &a, const QJsonObject &b) {
			return a.value("n").toInt() < b.value("n").toInt();
		});
		/* newest service first, by when it began (nothing known: last, by name) */
		renamed = MainWindow::keepService(d->file, d->path, !d->clips.isEmpty()) || renamed;
		const MainWindow::Start at = MainWindow::serviceStart(d->file);
		d->date = at.date;
		d->began = at.date.isValid()
				   ? QDateTime(at.date, at.time.isValid() ? at.time : QTime(0, 0)).toMSecsSinceEpoch()
				   : 0;
		if (!d->box) {
			d->box = new QWidget(widget());
			auto *bv = new QVBoxLayout(d->box);
			bv->setContentsMargins(0, 0, 0, 12);
			bv->setSpacing(0);
			d->month = Kit::label(QString(), "section", d->box);
			d->month->setContentsMargins(0, 4, 0, 8);
			bv->addWidget(d->month);
			d->card = new ServiceCard(d->box);
			d->card->setObjectName("serviceCard");
			bv->addWidget(d->card);
			auto *v = new QVBoxLayout(d->card);
			v->setContentsMargins(1, 1, 1, 1);
			v->setSpacing(0);
			d->head = new DayHead(d->card, [this, d](int how) {
				setOpen(d, how == 0 ? !open.value(d->name) : how > 0);
			});
			d->head->setProperty("foldName", n);
			auto *hh = new QHBoxLayout(d->head);
			hh->setContentsMargins(10, 8, 6, 8);
			hh->setSpacing(10);
			d->chev = new QLabel(d->head);
			d->chev->setFixedSize(24, 24);
			hh->addWidget(d->chev);
			d->tile = new DateTile(d->head);
			hh->addWidget(d->tile);
			auto *words = new QVBoxLayout;
			words->setSpacing(2);
			d->title = new ElideLabel(QString(), "b15", d->head);
			d->sub = new ElideLabel(QString(), "sub", d->head);
			d->fileName = new ElideLabel(QString(), "muted", d->head);
			words->addWidget(d->title);
			words->addWidget(d->sub);
			words->addWidget(d->fileName);
			hh->addLayout(words);
			d->recPill = Kit::pill(QStringLiteral("● ") + tr("Recording now"), "red", d->head);
			hh->addWidget(d->recPill);
			hh->addStretch(1);
			d->all = key(QString(), "p", d->head);
			connect(d->all, &QPushButton::clicked, this, [this, d] {
				for (const QJsonObject &cl : d->clips) {
					const QJsonObject j = latest.value(d->file + "|" + cl.value("id").toString());
					if (j.isEmpty() || j.value("state").toString() == "cancelled")
						Pages::makeVideo(engine, this, d->file, d->path,
								 cl.value("id").toString(), !live);
				}
			});
			hh->addWidget(d->all);
			d->more = more(d->head, tr("More for this service"), [this, d](QMenu &m) {
				bool someWithout = false;
				for (const QJsonObject &cl : d->clips) {
					const QJsonObject j = latest.value(d->file + "|" + cl.value("id").toString());
					someWithout = someWithout || j.isEmpty() ||
						      j.value("state").toString() == "cancelled";
				}
				if (someWithout && live)
					m.addAction(tr("Extract all now"), this, [this, d] {
						for (const QJsonObject &cl : d->clips) {
							const QJsonObject j =
								latest.value(d->file + "|" + cl.value("id").toString());
							if (j.isEmpty() || j.value("state").toString() == "cancelled")
								Pages::makeVideo(engine, this, d->file, d->path,
										 cl.value("id").toString(), true);
						}
					});
				m.addAction(open.value(d->name) ? tr("Fold the clips") : tr("Show the clips"), this,
					    [this, d] { setOpen(d, !open.value(d->name)); });
				if (QFileInfo::exists(d->path))
					m.addAction(tr("Show the recording in its folder"), this,
						    [d] { showInFolder(d->path); });
				m.addAction(tr("Open videos folder"), this, [this] { openVideosFolder(engine); });
			});
			hh->addWidget(d->more);
			v->addWidget(d->head);
			d->rows = new QWidget(d->card);
			d->rowsLay = new QVBoxLayout(d->rows);
			d->rowsLay->setContentsMargins(10, 0, 8, 12); /* clear of the rail; a little under the last */
			d->rowsLay->setSpacing(0);
			d->rows->hide();
			v->addWidget(d->rows);
			d->card->head = d->head;
			d->card->rows = d->rows;
		}
		if (d->built) {
			/* its list changed: its rows again, the page staying where it was */
			const PlaceKeeper place(d->rowsLay);
			Kit::clear(d->rowsLay);
			d->list.clear();
			d->built = false;
			build(d);
		}
	}
	std::stable_sort(days.begin(), days.end(), [](const Day *a, const Day *b) {
		if (a->began != b->began)
			return a->began > b->began;
		return a->name > b->name;
	});
	for (int i = 0; i < days.size(); i++)
		if (body()->indexOf(days[i]->box) != i) {
			body()->removeWidget(days[i]->box);
			body()->insertWidget(i, days[i]->box);
		}
	for (Day *d : days)
		if (!d->clips.isEmpty()) {
			if (!open.contains(d->name))
				open[d->name] = true; /* the newest one starts unfolded */
			break;
		}
	if (renamed)
		emit namesChanged();
}

void ServicesPage::build(Day *d)
{
	if (d->built)
		return;
	d->built = true;
	for (const QJsonObject &cl : d->clips) {
		auto *row = new ClipRow(this, d->file, d->path, cl, d->date, d->rows);
		if (row->key == selected)
			row->setProperty("sel", true);
		row->setJob(latest.value(row->key), live);
		d->rowsLay->addWidget(row);
		d->list << row;
	}
}

void ServicesPage::setOpen(Day *d, bool on)
{
	open[d->name] = on;
	if (on)
		build(d);
	updateDay(d, d->recording);
	filter();
}

/* how a card looks with its clips showing or not (a search shows them in folded days too) */
void ServicesPage::showUnfolded(Day *d, bool on)
{
	d->chev->setPixmap(Kit::glyph(on ? "expand" : "chev", Kit::blue, 24));
	/* OBS's own file name, small and quiet, while open (unless it is the title already) */
	const QString base = QFileInfo(d->file).completeBaseName();
	d->fileName->setFullText(base);
	d->fileName->setVisible(on && d->title->text() != base);

	d->card->update();
}

void ServicesPage::updateDay(Day *d, bool recording)
{
	d->recording = recording;
	int made = 0, without = 0;
	for (const QJsonObject &c : d->clips) {
		const QJsonObject j = latest.value(d->file + "|" + c.value("id").toString());
		if (j.value("state").toString() == "done")
			made++;
		else if (j.isEmpty() || j.value("state").toString() == "cancelled")
			without++;
	}
	const int n = int(d->clips.size());
	QString sub = n == 1 ? tr("1 clip") : tr("%1 clips").arg(n);
	sub += " · " + (made == n && n > 0 ? tr("all videos made")
			: made == 1        ? tr("1 video made")
					   : tr("%1 videos made").arg(made));
	d->sub->setFullText(sub);
	d->recPill->setVisible(recording);
	/* the words follow the day the app is in now */
	d->title->setFullText(MainWindow::serviceTitle(d->file));
	d->tile->setDay(d->date);
	d->card->setDay(d->date);
	d->month->setText(d->date.isValid() ? QLocale().standaloneMonthName(d->date.month()) + " " +
						      QString::number(d->date.year())
					    : QString());
	const bool isOpen = open.value(d->name);
	d->head->setAccessibleName(MainWindow::serviceName(d->file) + ", " + sub +
				   (isOpen ? tr(", open") : tr(", folded")));
	d->all->setText(live ? tr("Extract all after the service") : tr("Extract all now"));
	d->all->setVisible(isOpen && without > 0);
	for (ClipRow *r : d->list)
		r->setJob(latest.value(r->key), live);
}

void ServicesPage::refresh(const QJsonArray &jobs)
{
	latest = latestJobs(jobs);
	live = engine->serviceLive();
	readLists();
	/* "Recording now" only on the service OBS is writing: its recording grew in the last minute */
	const QDateTime now = QDateTime::currentDateTime();
	bool found = false;
	for (Day *d : days) {
		if (d->clips.isEmpty())
			continue;
		bool recording = false;
		if (live && !found) {
			const QFileInfo rec(engine->locate(d->path));
			recording = rec.exists() && rec.lastModified().secsTo(now) < 60;
			found = recording;
		}
		updateDay(d, recording);
	}
	filter();
}

void ServicesPage::filter()
{
	const QString q = search ? search->text().trimmed().toLower() : QString();
	int shown = 0, withClips = 0;
	for (Day *d : days) {
		if (d->clips.isEmpty()) {
			d->box->hide();
			continue;
		}
		withClips++;
		if (q.isEmpty()) {
			if (open.value(d->name))
				build(d);
			d->box->show();
			for (ClipRow *r : d->list)
				r->show();
			d->rows->setVisible(open.value(d->name));
			showUnfolded(d, open.value(d->name));
			shown++;
			continue;
		}
		/* a search finds clips by name and person, and whole days by any of their names */
		const bool dayMatch = MainWindow::serviceSearch(d->file).contains(q);
		int found = 0;
		for (const QJsonObject &c : d->clips) {
			QString who = c.value("by").toString();
			if (dayMatch || clipTitle(c).toLower().contains(q) || who.toLower().contains(q))
				found++;
		}
		if (!found) {
			d->box->hide();
			continue;
		}
		build(d);
		for (ClipRow *r : d->list)
			r->setVisible(dayMatch || r->matches(q));
		d->rows->show();
		showUnfolded(d, true);
		d->box->show();
		shown++;
	}
	/* a month heads its first card shown; the last clip shown in a card has no hairline */
	QString month;
	for (Day *d : days) {
		if (d->box->isHidden())
			continue;
		d->month->setVisible(!d->month->text().isEmpty() && d->month->text() != month);
		month = d->month->text();
		ClipRow *last = nullptr;
		for (ClipRow *r : d->list)
			if (!r->isHidden())
				last = r;
		for (ClipRow *r : d->list)
			if (r->property("last").toBool() != (r == last)) {
				r->setProperty("last", r == last);
				Kit::repolish(r);
			}
	}
	nothing->setVisible(withClips == 0);
	noMatch->setVisible(withClips > 0 && shown == 0);
	if (noMatchLine)
		noMatchLine->setText(
			tr("No clip, person or day matches “%1”.").arg(search ? search->text().trimmed() : QString()));
}

void ServicesPage::choose(const QString &k)
{
	selected = k;
	for (Day *d : days)
		for (ClipRow *r : d->list)
			if (r->property("sel").toBool() != (r->key == k)) {
				r->setProperty("sel", r->key == k);
				Kit::repolish(r);
			}
}

void ServicesPage::stepFrom(ClipRow *row, int by)
{
	QList<ClipRow *> seen;
	for (Day *d : days)
		if (d->box->isVisible() && d->rows->isVisible())
			for (ClipRow *r : d->list)
				if (r->isVisible())
					seen << r;
	const int at = int(seen.indexOf(row));
	if (at < 0)
		return;
	if (ClipRow *to = seen.value(at + by)) {
		to->setFocus(Qt::TabFocusReason);
		ensureWidgetVisible(to, 0, 40);
	}
}

void ServicesPage::reveal(const QString &file, const QString &clipId, bool light)
{
	if (search && !search->text().isEmpty())
		search->clear();
	readLists();
	Day *d = dayOf(file);
	if (!d)
		return;
	setOpen(d, true);
	choose(file + "|" + clipId);
	widget()->layout()->activate();
	for (ClipRow *r : d->list)
		if (r->id == clipId) {
			ensureWidgetVisible(r, 0, 60);
			if (light)
				Kit::flash(r);
			break;
		}
}

void ServicesPage::revealDay(const QString &file)
{
	if (search && !search->text().isEmpty())
		search->clear();
	readLists();
	Day *d = dayOf(file);
	if (!d)
		return;
	setOpen(d, true);
	widget()->layout()->activate();
	verticalScrollBar()->setValue(d->box->mapTo(widget(), QPoint(0, 0)).y());
	Kit::flash(d->head);
}

void ServicesPage::refreshNow()
{
	for (Day *d : days)
		d->stamp = -1; /* every list read again */
	refresh(engine->jobs());
}
