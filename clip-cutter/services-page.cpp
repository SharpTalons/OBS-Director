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

#include <QApplication>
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
#include <QSet>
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

/* the date's number and month, in its box's hue; today's is filled with the bright tone. It grows
 * with the text rather than cutting */
class DateTile : public QWidget {
public:
	explicit DateTile(QWidget *parent) : QWidget(parent) { Kit::fixedSize(this, 52, 56); }
	void set(const QDate &d, const Kit::DayTone &t)
	{
		day = d;
		tone = t;
		setVisible(d.isValid()); /* a recording with no known date has no tile */
		update();
	}

protected:
	void paintEvent(QPaintEvent *) override
	{
		if (!day.isValid())
			return;
		const bool today = day == MainWindow::now().date();
		QPainter p(this);
		p.setRenderHint(QPainter::Antialiasing);
		p.setPen(Qt::NoPen);
		p.setBrush(today ? tone.bright : tone.fill);
		p.drawRoundedRect(QRectF(rect()), 16, 16);
		p.setPen(today ? tone.onBright : tone.onFill);
		QFont f = font();
		f.setPixelSize(Kit::px(22));
		f.setWeight(QFont::Bold);
		p.setFont(f);
		p.drawText(QRectF(0, height() * 0.08, width(), height() * 0.55), Qt::AlignCenter,
			   QString::number(day.day()));
		f.setPixelSize(Kit::px(11));
		f.setWeight(QFont::DemiBold);
		p.setFont(f);
		p.drawText(QRectF(0, height() * 0.6, width(), height() * 0.3), Qt::AlignCenter,
			   QLocale().standaloneMonthName(day.month(), QLocale::ShortFormat).toUpper().left(3));
	}

private:
	QDate day;
	Kit::DayTone tone;
};

/* a service's start time in a pill of its date's colour */
class TimePill : public QWidget {
public:
	explicit TimePill(QWidget *parent) : QWidget(parent) { setSizePolicy(QSizePolicy::Fixed, QSizePolicy::Fixed); }
	/* [day]: "27 Dec" under the time, for a recording in the box of the day before */
	void set(const QString &t, const Kit::DayTone &of, const QString &day = {})
	{
		text = t;
		date = t.isEmpty() ? QString() : day;
		tone = of;
		setAccessibleName(t);
		setVisible(!t.isEmpty());
		updateGeometry();
		update();
	}
	QSize sizeHint() const override
	{
		const int wide = std::max(QFontMetrics(bold()).horizontalAdvance(text),
					  QFontMetrics(tiny()).horizontalAdvance(date));
		const int high = date.isEmpty() ? 0 : QFontMetrics(bold()).height() + QFontMetrics(tiny()).height() + 4;
		return {std::max(Kit::px(60), wide + 18), std::max(Kit::px(36), high)};
	}

protected:
	void paintEvent(QPaintEvent *) override
	{
		QPainter p(this);
		p.setRenderHint(QPainter::Antialiasing);
		p.setPen(Qt::NoPen);
		p.setBrush(tone.fill);
		p.drawRoundedRect(QRectF(rect()), 14, 14);
		p.setPen(tone.onFill);
		p.setFont(bold());
		if (date.isEmpty()) {
			p.drawText(rect(), Qt::AlignCenter, text);
			return;
		}
		const int top = QFontMetrics(bold()).height(), under = QFontMetrics(tiny()).height();
		const int y = (height() - top - under) / 2;
		p.drawText(QRect(0, y, width(), top), Qt::AlignCenter, text);
		p.setFont(tiny());
		p.drawText(QRect(0, y + top, width(), under), Qt::AlignCenter, date);
	}

private:
	QFont bold() const
	{
		QFont f = font();
		f.setPixelSize(Kit::px(15));
		f.setWeight(QFont::Bold);
		return f;
	}
	QFont tiny() const
	{
		QFont f = font();
		f.setPixelSize(Kit::px(11));
		f.setWeight(QFont::DemiBold);
		return f;
	}
	QString text, date;
	Kit::DayTone tone;
};

/* a date's box: its colour softly over the page, one ring in its bright colour round it, holding the
 * heading and its services */
class DateFrame : public QFrame {
public:
	using QFrame::QFrame;
	void setTone(const Kit::DayTone &t)
	{
		tone = t;
		update();
	}

protected:
	void paintEvent(QPaintEvent *) override
	{
		QPainter p(this);
		p.setRenderHint(QPainter::Antialiasing);
		p.setPen(Qt::NoPen);
		p.setBrush(tone.fill.isValid() ? Kit::mix(Kit::ground, tone.fill, Kit::isLight() ? 0.14 : 0.22)
					       : Kit::surface2);
		p.drawRoundedRect(QRectF(rect()), 22, 22);
		p.setBrush(Qt::NoBrush);
		p.setPen(QPen(tone.bright.isValid() ? tone.bright : Kit::blue, 2));
		p.drawRoundedRect(QRectF(rect()).adjusted(1, 1, -1, -1), 21, 21);
	}

private:
	Kit::DayTone tone;
};

/* one service: its head, then its clips, on a card; the cards of a date box read as one, so only the
 * box's first has the big corners at its top and its last at its foot. Open, the head is softly tinted */
class ServiceCard : public QFrame {
public:
	using QFrame::QFrame;
	void setTone(const Kit::DayTone &t)
	{
		tone = t;
		update();
	}
	/* first, last of the cards its date box shows */
	void setEnds(bool isFirst, bool isLast)
	{
		first = isFirst;
		last = isLast;
		update();
	}
	QWidget *head = nullptr, *rows = nullptr;

protected:
	void paintEvent(QPaintEvent *) override
	{
		QPainter p(this);
		p.setRenderHint(QPainter::Antialiasing);
		const QRectF r(rect());
		const qreal t = first ? 16 : 4, b = last ? 16 : 4;
		QPainterPath shape;
		shape.moveTo(r.left(), r.top() + t);
		shape.arcTo(r.left(), r.top(), 2 * t, 2 * t, 180, -90);
		shape.arcTo(r.right() - 2 * t, r.top(), 2 * t, 2 * t, 90, -90);
		shape.arcTo(r.right() - 2 * b, r.bottom() - 2 * b, 2 * b, 2 * b, 0, -90);
		shape.arcTo(r.left(), r.bottom() - 2 * b, 2 * b, 2 * b, 270, -90);
		shape.closeSubpath();
		p.fillPath(shape, Kit::surface);
		if (rows->isHidden() || !tone.fill.isValid())
			return;
		p.setClipPath(shape);
		QColor tint = tone.fill;
		tint.setAlphaF(0.14f);
		p.fillRect(QRect(0, 0, width(), head->geometry().bottom() + 1), tint);
	}

private:
	Kit::DayTone tone;
	bool first = true, last = true;
};

/* a service's head: its time, "4 clips · 2 videos", ⋮ and the chevron; a
 * click (or Enter, Space, ← →) folds it */
class DayHead : public QFrame {
public:
	DayHead(QWidget *parent, std::function<void(int)> fold) : QFrame(parent), fold(std::move(fold))
	{
		setObjectName("dayHead");
		setProperty("accRow", true);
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
		const Kit::DayTone &tone, QWidget *parent)
		: QFrame(parent),
		  file(recording),
		  path(recordingPath),
		  id(c.value("id").toString()),
		  clip(c),
		  page(owner)
	{
		key = file + "|" + id;
		setObjectName("clipRow");
		setProperty("accRow", true);
		setProperty("clipKey", key);
		setProperty("clipFile", file);
		setProperty("clipPath", path);
		setProperty("clipId", id);
		setFocusPolicy(Qt::StrongFocus);
		Kit::minSize(this, 0, 66);
		auto *h = new QHBoxLayout(this);
		h->setContentsMargins(8, 7, 4, 7);
		h->setSpacing(14);
		pic = new Picture(c.value("n").toInt(), shortLen(lengthOf(c)), this);
		Kit::fixedSize(pic, 96, 54);
		pic->setTone(tone);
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
		/* the video's state under the name, as on the phone; a failed one says why, with Details */
		stateLay = new QHBoxLayout;
		stateLay->setContentsMargins(0, 2, 0, 0);
		stateLay->setSpacing(8);
		words->addLayout(stateLay);
		why = new QLabel(this);
		why->setProperty("r", "sub");
		why->setTextFormat(Qt::PlainText);
		why->setWordWrap(true);
		why->hide();
		words->addWidget(why);
		details = Pages::key(MainWindow::tr("Details"), "text", this);
		details->hide();
		connect(details, &QPushButton::clicked, this, [this] { Pages::showDetails(page, job); });
		words->addWidget(details, 0, Qt::AlignLeft);
		h->addLayout(words, 1);
		h->addWidget(column(150, this, &keyLay, Qt::AlignRight));
		h->addWidget(
			more(this, MainWindow::tr("More for %1").arg(clipTitle(c)), [this](QMenu &m) { fillMore(m); }));
		search = (clipTitle(c) + " " + who).toLower();
	}

	/* the clip's video: its state in words and its one key, built again only when the state changes */
	void setJob(const QJsonObject &j, const QJsonArray &jobs, bool stream, bool held)
	{
		const QString st = j.value("state").toString();
		/* made, or asked for, of other times than the clip has now (the title alone doesn't
		 * count while it waits) */
		QJsonObject asJob = clip;
		asJob["title"] = j.value("title");
		const QString warning = Pages::warningWords(j), missing = Pages::missingWords(j);
		const bool gone = st == "done" && !there(j.value("output").toString());
		const bool changed = (st == "done" && j.value("sig").toString() != BoothLists::signature(clip)) ||
				     ((st == "waiting" || st == "paused") && !j.value("sig").toString().isEmpty() &&
				      j.value("progress").toDouble() <= 0 &&
				      j.value("sig").toString() != BoothLists::signature(asJob));
		const QString words = Pages::queued(j) ? Pages::queueWords(j, jobs, stream, held) : QString();
		const bool running = st == "cutting" || st == "checking";
		const QString sig = j.isEmpty()
					    ? QStringLiteral("none")
					    : st + "|" + (changed ? "c" : "") + "|" + j.value("id").toString() + "|" +
						      (running ? QString() : words) + j.value("error").toString() +
						      warning + missing + (gone ? "|gone" : "");
		job = j;
		isHeld = held;
		if (sig == shown) {
			if (bar) {
				bar->setValue(j.value("progress").toDouble());
				state->setText(words);
				state->setAccessibleName(words);
				Kit::sayRow(this);
			}
			return;
		}
		shown = sig;
		/* the keyboard stays on the same kind of key when they are made again */
		QWidget *const on = QApplication::focusWidget();
		const bool onKey = on && on == act, onDetails = on && on == details;
		Kit::clear(stateLay);
		Kit::clear(keyLay);
		keyLay->addStretch(1);
		why->hide();
		why->setProperty("r", "sub");
		Kit::repolish(why);
		details->hide();
		bar = nullptr;
		act = nullptr;
		state = nullptr;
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
		/* a queued video's own key: never Extract */
		auto toList = [&] {
			keyOf(MainWindow::tr("Video queue"), "o", [p, jid] { emit p->goToWaiting(jid); });
			act->setAccessibleName(MainWindow::tr("Go to the Video queue"));
		};
		auto extractAgain = [&] {
			keyOf(MainWindow::tr("Extract again"), "amber",
			      [p, f, pa, cid] { Pages::makeVideo(p->engine, p, f, pa, cid); });
		};
		if (j.isEmpty() || st == "cancelled") {
			say(MainWindow::tr("No video yet"), "say");
			keyOf(MainWindow::tr("Extract video"), "",
			      [p, f, pa, cid] { Pages::makeVideo(p->engine, p, f, pa, cid); });
			act->setAccessibleName(MainWindow::tr("Extract video using clip"));
		} else if (gone) {
			say(MainWindow::tr("Video not found"), "sayRed");
			extractAgain();
		} else if (st == "done" && changed) {
			say(MainWindow::tr("Changed since the video"), "sayWait");
			extractAgain();
		} else if (st == "done") {
			say(MainWindow::tr("Video ready"), "sayOk");
			keyOf(MainWindow::tr("Open"), "", [p, out] {
				if (!openFile(out)) /* gone since it was shown: said so */
					p->refresh(p->engine->jobs());
			});
			act->setAccessibleName(MainWindow::tr("Open the video"));
		} else if (running) {
			say(words, "blue");
			bar = new Kit::Progress(this);
			Kit::fixedSize(bar, 120, 0);
			bar->setValue(j.value("progress").toDouble());
			stateLay->addWidget(bar);
			keyOf(MainWindow::tr("Pause"), "", [p, jid] { p->engine->setPaused(jid, true); });
		} else if (st == "failed" || st == "missing") {
			const bool video = st == "missing" && j.value("reason").toString() == "video";
			const bool none = st == "failed" && j.value("errorCode").toString() == "nothing_captured";
			say(none             ? MainWindow::tr("This clip has no video")
			    : st == "failed" ? MainWindow::tr("The video didn't work")
			    : video          ? MainWindow::tr("Video not found")
					     : MainWindow::tr("Recording not found"),
			    "sayRed");
			why->setText(Pages::failureWords(j));
			why->show();
			details->setVisible(!j.value("detail").toString().isEmpty());
			if (st == "missing" && !video)
				keyOf(MainWindow::tr("Find recording…"), "amber",
				      [p, j] { Pages::findRecording(p->engine, p, j); });
			else if (!none)
				keyOf(MainWindow::tr("Extract again"), "amber", [p, jid] { p->engine->retry(jid); });
			else if (!Pages::hopeless(j, clip))
				extractAgain(); /* of the start and end it has now */
		} else {
			say(words, j.value("errorCode").toString() == "disk_full" ? "sayRed" : "grey");
			if (changed)
				extractAgain();
			else if (st == "paused")
				keyOf(MainWindow::tr("Resume"), "", [p, jid] { p->engine->setPaused(jid, false); });
			else
				toList();
		}
		/* made, but part of the clip isn't in it: said in amber, never as a failure */
		if (!missing.isEmpty())
			say(missing, "sayWait");
		if (!warning.isEmpty()) {
			why->setText(warning);
			why->setProperty("r", "warn");
			Kit::repolish(why);
			why->show();
		}
		stateLay->addStretch(1);
		Kit::sayRow(this);
		if (onKey || onDetails) {
			QWidget *to = onDetails && !details->isHidden() ? details : static_cast<QWidget *>(act);
			Pages::focusBuilt(to ? to : this);
		}
		if (st == "done" && !out.isEmpty() && out != pictureOf && QFileInfo::exists(out)) {
			pictureOf = out;
			Thumbs::get().ask(out, std::min<qint64>(1000, jobLength(j) / 2), this,
					  [this](const QImage &img) { pic->setImage(img); });
		}
	}

	void setTone(const Kit::DayTone &t) { pic->setTone(t); }
	bool there(const QString &out)
	{
		if (out.isEmpty())
			return false;
		const qint64 stamp = page->folderStamp(QFileInfo(out).absolutePath());
		if (out != seen || stamp != seenAt) {
			seen = out;
			seenAt = stamp;
			isThere = QFileInfo::exists(out);
		}
		return isThere;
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
	void fillMore(QMenu &m)
	{
		ServicesPage *p = page;
		const QString f = file, pa = path, cid = id, out = job.value("output").toString();
		const QJsonObject j = job;
		m.addAction(MainWindow::tr("Edit clip…"), p, [p, f, pa, cid] { emit p->editClip(f, pa, cid); });
		if (!Pages::queued(j) && Pages::hopeless(j, clip)) {
			/* nothing to ask for */
		} else if (!Pages::queued(j)) {
			m.addAction(MainWindow::tr("Extract video using clip"), p,
				    [p, f, pa, cid] { Pages::makeVideo(p->engine, p, f, pa, cid); });
		} else {
			const QString jid = j.value("id").toString();
			m.addAction(MainWindow::tr("Video queue"), p, [p, jid] { emit p->goToWaiting(jid); });
		}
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
	QLabel *state = nullptr, *why = nullptr;
	QPushButton *details = nullptr;
	bool isHeld = false, isThere = false;
	QString seen;
	qint64 seenAt = 0;
	Kit::Progress *bar = nullptr;
	QPushButton *act = nullptr;
	QString shown, pictureOf, search;
	QJsonObject job;
	bool keyFocus = false;
};

struct ServicesPage::DateBox {
	QWidget *outer = nullptr;
	QLabel *month = nullptr;
	DateFrame *frame = nullptr;
	DateTile *tile = nullptr;
	ElideLabel *name = nullptr, *facts = nullptr;
	QVBoxLayout *cards = nullptr;
	QList<Day *> list;
	QDate date;
	Kit::DayTone tone;
};

struct ServicesPage::Day {
	QString name, file, path;
	qint64 stamp = -1, began = 0;
	QDate date;    /* the service's, not valid when nothing says it */
	QDate boxDate; /* its date box's: the day its session began */
	QList<QJsonObject> clips;
	QWidget *box = nullptr, *rows = nullptr; /* box: the card */
	ServiceCard *card = nullptr;
	TimePill *time = nullptr;
	Kit::DayTone tone;
	ElideLabel *fileName = nullptr, *listLine = nullptr, *mark = nullptr;
	QString listFrom; /* "Clip list saved 10:42", empty when no files stand beside the recording */
	QString folder;   /* where the recording is, as last found */
	qint64 lookedAt = -1, folderAt = -1, savedAt = 0;
	QVBoxLayout *rowsLay = nullptr;
	DayHead *head = nullptr;
	QLabel *chev = nullptr;
	ElideLabel *title = nullptr, *sub = nullptr;
	QPushButton *all = nullptr, *more = nullptr;
	QList<ClipRow *> list;
	bool built = false, recording = false;
};

ServicesPage::ServicesPage(CutterEngine *e, QWidget *parent) : PageScroll(tr("Sessions"), parent), engine(e)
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
	nothing = empty(tr("No sessions yet"),
			tr("A session shows here when the controller's phone sends its booth list. Choose a "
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
	qDeleteAll(boxes);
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
			days[i]->box->hide();
			days[i]->box->setParent(widget()); /* its date box may go with it */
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
			d->card = new ServiceCard(widget());
			d->card->setObjectName("serviceCard");
			d->box = d->card;
			auto *v = new QVBoxLayout(d->card);
			v->setContentsMargins(2, 2, 2, 2);
			v->setSpacing(0);
			d->head = new DayHead(d->card, [this, d](int how) {
				setOpen(d, how == 0 ? !open.value(d->name) : how > 0);
			});
			d->head->setProperty("foldName", n);
			auto *hh = new QHBoxLayout(d->head);
			hh->setContentsMargins(10, 8, 6, 8);
			hh->setSpacing(10);
			d->time = new TimePill(d->head);
			hh->addWidget(d->time);
			auto *words = new QVBoxLayout;
			words->setSpacing(2);
			d->title = new ElideLabel(QString(), "b15", d->head);
			d->sub = new ElideLabel(QString(), "sub", d->head);
			d->mark = new ElideLabel(QStringLiteral("● ") + tr("Recording now"), "sub", d->head);
			Kit::style(d->mark, "color: {rec}; font-weight: 600;");
			d->listLine = new ElideLabel(QString(), "sub", d->head);
			d->fileName = new ElideLabel(QString(), "muted", d->head);
			for (QWidget *w : {d->title, d->sub, d->mark, d->listLine, d->fileName})
				words->addWidget(w);
			hh->addLayout(words, 1);
			d->all = key(QString(), "p", d->head);
			connect(d->all, &QPushButton::clicked, this, [this, d] {
				for (const QJsonObject &cl : d->clips) {
					const QJsonObject j = latest.value(d->file + "|" + cl.value("id").toString());
					if (j.isEmpty() || j.value("state").toString() == "cancelled")
						Pages::makeVideo(engine, this, d->file, d->path,
								 cl.value("id").toString());
				}
			});
			hh->addWidget(d->all);
			d->more = more(d->head, tr("More for this session"), [this, d](QMenu &m) {
				m.addAction(open.value(d->name) ? tr("Fold the clips") : tr("Show the clips"), this,
					    [this, d] { setOpen(d, !open.value(d->name)); });
				/* the files the phone had saved beside the recording for video editors */
				const QList<QPair<QString, QString>> files = listFiles(d);
				if (!files.isEmpty()) {
					QMenu *sub = m.addMenu(tr("Show the clip list files"));
					for (const auto &one : files) {
						const QString at = one.second;
						sub->addAction(one.first, this, [at] { showInFolder(at); });
					}
				}
				if (QFileInfo::exists(d->path))
					m.addAction(tr("Show the recording in its folder"), this,
						    [d] { showInFolder(d->path); });
				m.addAction(tr("Open videos folder"), this, [this] { openVideosFolder(engine); });
			});
			hh->addWidget(d->more);
			d->chev = new QLabel(d->head);
			d->chev->setFixedSize(24, 24);
			hh->addWidget(d->chev);
			v->addWidget(d->head);
			d->rows = new QWidget(d->card);
			d->rowsLay = new QVBoxLayout(d->rows);
			d->rowsLay->setContentsMargins(10, 0, 8, 10);
			d->rowsLay->setSpacing(0);
			d->rows->hide();
			v->addWidget(d->rows);
			d->card->head = d->head;
			d->card->rows = d->rows;
		}
		if (d->built) {
			/* its list changed: its rows again, the page staying where it was */
			const PlaceKeeper place(d->rowsLay);
			const Pages::KeyFocus at(d->rows);
			Kit::clear(d->rowsLay);
			d->list.clear();
			d->built = false;
			build(d);
			at.restore(d->rows);
		}
	}
	std::stable_sort(days.begin(), days.end(), [](const Day *a, const Day *b) {
		if (a->began != b->began)
			return a->began > b->began;
		return a->name > b->name;
	});
	regroup();
	for (Day *d : days)
		if (!d->clips.isEmpty()) {
			if (!open.contains(d->name))
				open[d->name] = true; /* the newest one starts unfolded */
			break;
		}
	if (renamed)
		emit namesChanged();
}

QHash<QString, QDate> ServicesPage::sessionDays(QList<RecTimes> all)
{
	std::sort(all.begin(), all.end(), [](const RecTimes &a, const RecTimes &b) {
		return a.startedAt != b.startedAt ? a.startedAt < b.startedAt : a.base < b.base;
	});
	QHash<QString, QDate> days;
	qint64 end = -1;
	QDate began;
	for (const RecTimes &r : all) {
		if (end < 0 || r.startedAt - end > kSessionJoinMs)
			began = QDateTime::fromMSecsSinceEpoch(r.startedAt).date();
		days.insert(r.base, began);
		end = r.endedAt;
	}
	return days;
}

QList<ServicesPage::RecTimes> ServicesPage::recordingTimes() const
{
	const qint64 now = QDateTime::currentMSecsSinceEpoch();
	/* a file last written when OBS stopped; still growing, it runs until now; one written long
	 * after, or before it began, says nothing */
	auto stopped = [now](const QFileInfo &file, qint64 began) -> qint64 {
		if (!file.exists())
			return -1;
		const qint64 at = file.lastModified().toMSecsSinceEpoch();
		if (at < began || at - began > 24 * 3600 * 1000)
			return -1;
		return std::abs(now - at) < 60000 ? now : at;
	};
	auto beganAt = [](const QString &file) -> qint64 {
		const MainWindow::Start at = MainWindow::serviceStart(file);
		return at.date.isValid() && at.time.isValid() ? QDateTime(at.date, at.time).toMSecsSinceEpoch() : -1;
	};
	QHash<QString, RecTimes> all;
	QSet<QString> dirs;
	for (const Day *d : days) {
		if (d->path.isEmpty())
			continue;
		const QString found = engine->locate(d->path);
		dirs << QFileInfo(found.isEmpty() ? d->path : found).absolutePath();
		const qint64 began = beganAt(d->file);
		const QString base = QFileInfo(d->file).completeBaseName();
		if (began >= 0)
			all.insert(base, {base, began, found.isEmpty() ? -1 : stopped(QFileInfo(found), began)});
	}
	/* recordings no list speaks of (no clips were marked in them) join their neighbours too */
	for (const QString &dir : dirs)
		for (const QFileInfo &file :
		     QDir(dir).entryInfoList({"*.mkv", "*.mp4", "*.mov", "*.m4v", "*.flv", "*.ts"}, QDir::Files)) {
			const QString base = file.completeBaseName();
			const qint64 began = all.contains(base) ? -1 : beganAt(file.fileName());
			if (began >= 0)
				all.insert(base, {base, began, stopped(file, began)});
		}
	return all.values();
}

/* the cards into their date boxes, newest first, each box in its colour. A card already in its
 * place isn't touched, so the keyboard's place stays */
void ServicesPage::regroup()
{
	QList<QDate> dates;
	QList<QString> keys;
	QHash<QString, QList<Day *>> in;
	/* from every recording, whatever a search shows. This comes with each step of a video being made:
	 * the folders are read again only when a list changed, or now and then */
	QString lists;
	for (const Day *d : days)
		lists += d->name + "|" + QString::number(d->stamp) + "\n";
	if (lists != carriedFor || !carriedAt.isValid() || carriedAt.elapsed() > 30000) {
		carried = sessionDays(recordingTimes());
		carriedFor = lists;
		carriedAt.start();
	}
	for (Day *d : days) {
		d->boxDate = d->date.isValid() ? carried.value(QFileInfo(d->file).completeBaseName(), d->date)
					       : QDate();
		if (d->clips.isEmpty()) {
			/* out of its date box, which may go with this */
			d->box->hide();
			d->box->setParent(widget());
			continue;
		}
		const QString k = d->boxDate.isValid() ? d->boxDate.toString(Qt::ISODate) : "?" + d->name;
		if (!in.contains(k)) {
			keys << k;
			if (d->boxDate.isValid())
				dates << d->boxDate;
		}
		in[k] << d;
	}
	const QList<Kit::Hue> hues = Kit::boxHues(dates);
	int dated = 0, at = 0;
	for (const QString &k : keys) {
		DateBox *&b = boxes[k];
		if (!b) {
			b = new DateBox;
			b->outer = new QWidget(widget());
			auto *o = new QVBoxLayout(b->outer);
			o->setContentsMargins(0, 0, 0, 14);
			o->setSpacing(0);
			b->month = Kit::label(QString(), "section", b->outer);
			b->month->setContentsMargins(0, 4, 0, 8);
			o->addWidget(b->month);
			b->frame = new DateFrame(b->outer);
			o->addWidget(b->frame);
			auto *v = new QVBoxLayout(b->frame);
			v->setContentsMargins(8, 12, 8, 8);
			v->setSpacing(8);
			auto *head = new QHBoxLayout;
			head->setContentsMargins(8, 0, 8, 4);
			head->setSpacing(14);
			b->tile = new DateTile(b->frame);
			head->addWidget(b->tile);
			auto *words = new QVBoxLayout;
			words->setSpacing(1);
			b->name = new ElideLabel(QString(), "h2", b->frame);
			b->facts = new ElideLabel(QString(), "sub13", b->frame);
			words->addWidget(b->name);
			words->addWidget(b->facts);
			head->addLayout(words, 1);
			v->addLayout(head);
			b->cards = new QVBoxLayout;
			b->cards->setSpacing(2);
			v->addLayout(b->cards);
		}
		b->list = in.value(k);
		b->date = b->list.first()->boxDate;
		const Kit::Hue hue = b->date.isValid() ? hues.value(dated++) : Kit::Hue::Weekday;
		b->tone = b->date.isValid() ? Kit::hueTone(hue) : Kit::DayTone();
		for (int i = 0; i < b->list.size(); i++) {
			Day *d = b->list[i];
			if (b->cards->indexOf(d->box) != i) {
				b->cards->insertWidget(i, d->box);
				d->box->show();
			}
			const bool recoloured = d->tone.fill != b->tone.fill;
			d->tone = b->tone;
			if (recoloured && d->built)
				for (ClipRow *r : d->list)
					r->setTone(d->tone);
		}
		if (body()->indexOf(b->outer) != at) {
			body()->removeWidget(b->outer);
			body()->insertWidget(at, b->outer);
		}
		at++;
	}
	for (auto it = boxes.begin(); it != boxes.end();) {
		if (keys.contains(it.key())) {
			++it;
			continue;
		}
		body()->removeWidget(it.value()->outer);
		it.value()->outer->hide();
		it.value()->outer->deleteLater();
		delete it.value();
		it = boxes.erase(it);
	}
}

/* "Today", "2 recordings · 6 clips" and the date tile */
void ServicesPage::sayBox(DateBox *b)
{
	int clips = 0;
	for (const Day *d : b->list)
		clips += int(d->clips.size());
	const QDate today = MainWindow::now().date();
	QString name;
	if (!b->date.isValid())
		name = tr("Date not known");
	else if (b->date == today)
		name = tr("Today");
	else if (b->date == today.addDays(-1))
		name = tr("Yesterday");
	else
		name = QLocale().toString(b->date, "dddd") +
		       (b->date.year() != today.year() ? " · " + QString::number(b->date.year()) : QString());
	b->name->setFullText(name);
	const int n = int(b->list.size());
	b->facts->setFullText((n == 1 ? tr("1 recording") : tr("%1 recordings").arg(n)) + " · " +
			      (clips == 1 ? tr("1 clip") : tr("%1 clips").arg(clips)));
	const QString ink = b->tone.bright.isValid() ? "color: " + b->tone.bright.name() + ";"
						     : QStringLiteral("color: {text2};");
	if (b->facts->property("textStyle").toString() != ink) /* refreshed with every step of a video */
		Kit::style(b->facts, ink);
	b->tile->set(b->date, b->tone);
	b->frame->setTone(b->tone);
	b->month->setText(b->date.isValid() ? QLocale().standaloneMonthName(b->date.month()) + " " +
						      QString::number(b->date.year())
					    : QString());
}

/* the files for video editors that are beside the recording: (editor, path) */
QList<QPair<QString, QString>> ServicesPage::listFiles(const Day *d) const
{
	QList<QPair<QString, QString>> out;
	const QFileInfo rec(engine->locate(d->path));
	if (rec.filePath().isEmpty() || d->path.isEmpty())
		return out;
	for (const auto &kind :
	     {QPair<QString, QString>{tr("DaVinci Resolve"), "edl"}, QPair<QString, QString>{tr("Premiere Pro"), "xml"},
	      QPair<QString, QString>{tr("Final Cut Pro"), "fcpxml"}}) {
		const QString at = rec.absolutePath() + "/" + rec.completeBaseName() + "." + kind.second;
		if (QFileInfo::exists(at))
			out << qMakePair(kind.first, at);
	}
	return out;
}

/* one look at each folder a refresh: what is in it is asked for again only when it changed */
qint64 ServicesPage::folderStamp(const QString &folder)
{
	auto it = folders.constFind(folder);
	if (it == folders.constEnd())
		it = folders.insert(folder, QFileInfo(folder).lastModified().toMSecsSinceEpoch());
	return it.value();
}

/* "Clip list saved 10:42" (with the date when it isn't today), from the files beside the
 * recording; empty when there are none. Looked for only when the booth list or the recording's
 * folder changed */
QString ServicesPage::listWords(Day *d)
{
	const QString folder = d->folder.isEmpty() ? QFileInfo(d->path).absolutePath() : d->folder;
	if (d->path.isEmpty())
		return QString();
	if (d->lookedAt != d->stamp || d->folderAt != folderStamp(folder)) {
		const QFileInfo rec(engine->locate(d->path));
		d->folder = rec.filePath().isEmpty() ? folder : rec.absolutePath();
		d->lookedAt = d->stamp;
		d->folderAt = folderStamp(d->folder);
		d->savedAt = 0;
		if (!rec.filePath().isEmpty())
			for (const char *kind : {"edl", "xml", "fcpxml", "csv"}) {
				const QFileInfo f(rec.absolutePath() + "/" + rec.completeBaseName() + "." + kind);
				if (f.exists())
					d->savedAt = std::max(d->savedAt, f.lastModified().toMSecsSinceEpoch());
			}
	}
	if (d->savedAt <= 0)
		return QString();
	const QDateTime at = QDateTime::fromMSecsSinceEpoch(d->savedAt);
	return tr("Clip list saved %1")
		.arg(at.date() == MainWindow::now().date() ? at.toString("HH:mm")
							   : QLocale().toString(at, "d MMM, HH:mm"));
}

void ServicesPage::build(Day *d)
{
	if (d->built)
		return;
	d->built = true;
	for (const QJsonObject &cl : d->clips) {
		auto *row = new ClipRow(this, d->file, d->path, cl, d->tone, d->rows);
		if (row->key == selected)
			row->setProperty("sel", true);
		row->setJob(latest.value(row->key), jobs, engine->heldByStream(), engine->settings.pausedAll);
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
	d->chev->setPixmap(Kit::glyph(on ? "expand" : "chev", Kit::text2, 24));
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
	if (made > 0)
		sub += " · " + (made == 1 ? tr("1 video") : tr("%1 videos").arg(made));
	d->mark->setVisible(recording);
	d->listFrom = listWords(d);
	d->listLine->setFullText(d->listFrom);
	d->listLine->setVisible(!d->listFrom.isEmpty());
	/* the time in its pill (with seconds when two would read the same); beside it the heading: what the
	 * name says besides the date, else the counts. A file without a date is headed by its name. */
	const MainWindow::Start at = MainWindow::serviceStart(d->file);
	QString time;
	if (at.time.isValid()) {
		const bool seconds = MainWindow::serviceName(d->file).contains(at.time.toString("HH:mm:ss"));
		time = at.time.toString(seconds ? "HH:mm:ss" : "HH:mm");
	}
	const bool countsHead = at.date.isValid() && at.rest.isEmpty();
	d->title->setFullText(countsHead ? sub : at.date.isValid() ? at.rest : QFileInfo(d->file).completeBaseName());
	d->sub->setFullText(sub);
	d->sub->setVisible(!countsHead);
	d->time->set(time, d->tone, d->date != d->boxDate ? QLocale().toString(d->date, "d MMM") : QString());
	d->card->setTone(d->tone);
	const bool isOpen = open.value(d->name);
	/* the service's name has the date, the time and the rest (or the file's name), so no heading here */
	const QString said = MainWindow::serviceName(d->file) + ", " +
			     QString(sub).replace(QStringLiteral(" · "), QStringLiteral(", ")) +
			     (recording ? ", " + tr("Recording now") : QString()) +
			     (d->listFrom.isEmpty() ? QString() : ", " + d->listFrom) +
			     (isOpen ? tr(", open") : tr(", folded"));
	if (said != d->head->accessibleName())
		d->head->setAccessibleName(said);
	d->head->setProperty("expanded", isOpen);
	d->all->setText(tr("Extract all"));
	d->all->setVisible(isOpen && without > 0);
	for (ClipRow *r : d->list)
		r->setJob(latest.value(r->key), jobs, engine->heldByStream(), engine->settings.pausedAll);
}

void ServicesPage::refresh(const QJsonArray &all)
{
	jobs = all;
	folders.clear();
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
	for (DateBox *b : boxes)
		sayBox(b);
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
	/* a date box shows while one of its services does; a month heads its first one shown; the last
	 * clip shown in a card has no hairline */
	QString month;
	for (int i = 0; i < body()->count(); i++) {
		QWidget *w = body()->itemAt(i)->widget();
		for (DateBox *b : boxes) {
			if (b->outer != w)
				continue;
			bool any = false;
			for (const Day *d : b->list)
				any = any || !d->box->isHidden();
			b->outer->setVisible(any);
			if (!any)
				continue;
			QList<ServiceCard *> cards;
			for (const Day *d : b->list)
				if (!d->box->isHidden())
					cards << d->card;
			for (ServiceCard *c : cards)
				c->setEnds(c == cards.first(), c == cards.last());
			b->month->setVisible(!b->month->text().isEmpty() && b->month->text() != month);
			month = b->month->text();
		}
	}
	for (Day *d : days) {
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
	int y = d->box->mapTo(widget(), QPoint(0, 0)).y();
	/* the newest of its date: its date's heading comes too */
	for (DateBox *b : boxes)
		if (b->list.value(0) == d)
			y = b->outer->mapTo(widget(), QPoint(0, 0)).y();
	verticalScrollBar()->setValue(y);
	Kit::flash(d->head);
}

void ServicesPage::refreshNow()
{
	for (Day *d : days)
		d->stamp = -1; /* every list read again */
	carriedAt.invalidate();
	refresh(engine->jobs());
}
