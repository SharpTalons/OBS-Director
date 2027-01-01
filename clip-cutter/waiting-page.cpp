/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "waiting-page.hpp"
#include "cutter-engine.hpp"
#include "main-window.hpp"
#include "ui-kit.hpp"

#include "booth-lists.hpp"

#include <QHBoxLayout>
#include <QKeyEvent>
#include <QLabel>
#include <QMenu>
#include <QMessageBox>
#include <QMouseEvent>
#include <QPainter>
#include <QPushButton>
#include <QScopeGuard>
#include <QTimer>
#include <QVBoxLayout>

#include <algorithm>
#include <memory>

using namespace Pages;

namespace {
/* the handle of a row under Next: drag it up or down; the row follows the mouse and lands where it
 * is let go. [dragging] is shared with the page, which holds still meanwhile; [ended] is said however
 * the drag ends, also when no release comes */
class DragHandle : public QLabel {
public:
	DragHandle(QWidget *row, std::shared_ptr<bool> dragging, std::function<void(int centreY)> dropped,
		   std::function<void()> ended)
		: QLabel(row),
		  row(row),
		  dragging(std::move(dragging)),
		  dropped(std::move(dropped)),
		  ended(std::move(ended))
	{
		setPixmap(Kit::glyph("drag", Kit::muted, 24));
		setFixedSize(24, 24);
		setCursor(Qt::SizeVerCursor);
		setToolTip(MainWindow::tr("Drag to change the order"));
		setAccessibleName(MainWindow::tr("Drag to change the order"));
	}
	~DragHandle() override
	{
		if (held) {
			*dragging = false;
			ended();
		}
	}

protected:
	void mousePressEvent(QMouseEvent *e) override
	{
		y0 = e->globalPosition().y();
		top = row->y();
		row->raise();
		held = *dragging = true;
	}
	void mouseMoveEvent(QMouseEvent *e) override
	{
		if (held && (e->buttons() & Qt::LeftButton))
			row->move(row->x(), top + int(e->globalPosition().y() - y0));
	}
	void mouseReleaseEvent(QMouseEvent *e) override
	{
		if (!held)
			return;
		const int centre = top + int(e->globalPosition().y() - y0) + row->height() / 2;
		const auto drop = dropped; /* the move may build this row away */
		letGo();
		drop(centre);
	}
	bool event(QEvent *e) override
	{
		/* another page or window, or the mouse taken away: no release will come */
		if (held && (e->type() == QEvent::Hide || e->type() == QEvent::UngrabMouse ||
			     e->type() == QEvent::WindowDeactivate))
			letGo();
		return QLabel::event(e);
	}

private:
	void letGo()
	{
		held = *dragging = false;
		row->move(row->x(), top);
		ended();
	}
	QWidget *row;
	std::shared_ptr<bool> dragging;
	bool held = false;
	double y0 = 0;
	int top = 0;
	std::function<void(int)> dropped;
	std::function<void()> ended;
};

/* a row: Up and Down move along, Alt+Up and Alt+Down move the video in the list, Enter its key */
class WaitRow : public QFrame {
public:
	WaitRow(QWidget *parent, std::function<void(int)> moved) : QFrame(parent), moved(std::move(moved))
	{
		setObjectName("clipRow");
		setProperty("accRow", false); /* true once it has a key for Enter */
		setFocusPolicy(Qt::StrongFocus);
		Kit::minSize(this, 0, 64);
	}
	QPushButton *act = nullptr;

protected:
	void keyPressEvent(QKeyEvent *e) override
	{
		const bool alt = e->modifiers() & Qt::AltModifier;
		if ((e->key() == Qt::Key_Up || e->key() == Qt::Key_Down) && alt && moved) {
			moved(e->key() == Qt::Key_Up ? -1 : 1);
			return;
		}
		if (e->key() == Qt::Key_Up || e->key() == Qt::Key_Down) {
			focusNextPrevChild(e->key() == Qt::Key_Down);
			return;
		}
		if ((e->key() == Qt::Key_Return || e->key() == Qt::Key_Enter || e->key() == Qt::Key_Space) && act) {
			act->click();
			return;
		}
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
			Kit::focusRing(p, QRectF(rect()), 10);
		}
	}

private:
	std::function<void(int)> moved;
	bool keyFocus = false;
};

QString aboutText(double ms)
{
	const int min = int((ms / 1000.0 + 59) / 60);
	return min <= 1 ? MainWindow::tr("About 1 min") : MainWindow::tr("About %1 min").arg(min);
}
} // namespace

WaitingPage::WaitingPage(CutterEngine *e, Clock *c, QWidget *parent)
	: PageScroll(tr("Video queue"), parent),
	  engine(e),
	  clock(c)
{
	pauseAllKey = key(QString(), "o", this, "pause");
	connect(pauseAllKey, &QPushButton::clicked, this,
		[this] { engine->setPausedAll(!engine->settings.pausedAll); });
	addAction(pauseAllKey);

	/* the video being made: one card, changed in place */
	making = new QFrame(widget());
	making->setObjectName("making");
	auto *h = new QHBoxLayout(making);
	h->setContentsMargins(16, 16, 16, 16);
	h->setSpacing(18);
	nowPicture = new Picture(0, QString(), making);
	Kit::fixedSize(nowPicture, 192, 108);
	nowPicture->setRadius(12);
	h->addWidget(nowPicture);
	auto *mid = new QVBoxLayout;
	mid->setSpacing(3);
	nowOver = Kit::label(tr("Extracting"), "onMaking", making);
	mid->addWidget(nowOver);
	nowTitle = new ElideLabel(QString(), "b18", making);
	mid->addWidget(nowTitle);
	nowSub = Kit::label(QString(), "sub13", making);
	mid->addWidget(nowSub);
	mid->addSpacing(6);
	nowBar = new Kit::Progress(making);
	mid->addWidget(nowBar);
	auto *under = new QHBoxLayout;
	nowLeft = Kit::label(QString(), "sub", making);
	nowWith = Kit::label(QString(), "sub", making);
	under->addWidget(nowLeft, 1);
	under->addWidget(nowWith);
	mid->addLayout(under);
	h->addLayout(mid, 1);
	nowPause = key(tr("Pause"), "p", making, "pause");
	connect(nowPause, &QPushButton::clicked, this, [this] {
		if (!nowId.isEmpty())
			engine->setPaused(nowId, true);
	});
	h->addWidget(nowPause, 0, Qt::AlignVCenter);
	h->addWidget(more(making, tr("More for the video being made"),
			  [this](QMenu &m) {
				  const QString id = nowId;
				  if (id.isEmpty())
					  return;
				  const QString name = nowTitle ? nowTitle->text() : QString();
				  m.addAction(tr("Cancel this video…"), this, [this, id, name] {
					  if (QMessageBox::question(
						      this, tr("Cancel this video?"),
						      tr("“%1” won't be made. You can ask for it again.").arg(name)) ==
					      QMessageBox::Yes)
						  engine->cancel(id);
				  });
			  }),
		     0, Qt::AlignVCenter);
	making->hide();
	body()->addWidget(making);

	auto *rows = new QWidget(widget());
	rowsBox = new QVBoxLayout(rows);
	rowsBox->setContentsMargins(0, 0, 0, 0);
	rowsBox->setSpacing(0);
	body()->addWidget(rows);

	QPushButton *toServices = nullptr;
	nothing = empty(tr("Nothing waiting"),
			tr("Videos asked for from a phone, or with Extract video on Sessions, wait here and are made "
			   "one at a time, the first at the top."),
			widget(), &toServices, tr("Go to Sessions"));
	connect(toServices, &QPushButton::clicked, this, &WaitingPage::goToServices);
	nothing->hide();
	body()->addWidget(nothing);
}

void WaitingPage::moveTo(const QString &id, int to)
{
	const int at = int(nextOrder.indexOf(id));
	to = std::clamp(to, 0, int(nextOrder.size()) - 1);
	if (at < 0 || to == at)
		return;
	/* moved among the rows shown: the same move in the whole list */
	engine->moveJob(id, int(order.indexOf(nextOrder[to]) - order.indexOf(id)));
}

namespace {
/* the job's clip as the booth list has it now, empty when it isn't on it */
QJsonObject listClip(const QJsonObject &j)
{
	const QJsonObject list = BoothFiles::readJson(BoothFiles::lists() + "/" + j.value("file").toString() + ".json");
	for (const QJsonValue &c : list.value("clips").toArray())
		if (c.toObject().value("id") == j.value("clipId") &&
		    c.toObject().value("state").toString() == "official")
			return c.toObject();
	return {};
}
} // namespace

void WaitingPage::refresh(const QJsonArray &jobs, bool force)
{
	pauseAllKey->setText(engine->settings.pausedAll ? tr("Resume all") : tr("Pause all"));
	pauseAllKey->setProperty("glyph", engine->settings.pausedAll ? "play" : "pause");
	Kit::reIcon(pauseAllKey);
	const bool live = engine->serviceLive(), stream = engine->heldByStream();
	/* the engine's line once: in the banner while it shows (OBS records or streams), else here */
	setSub(live ? QString() : engine->line());
	QJsonObject now;
	QList<QJsonObject> next, needs;
	order.clear();
	for (const QJsonValue &v : jobs) {
		const QJsonObject j = v.toObject();
		order << j.value("id").toString();
		const QString st = j.value("state").toString();
		if (st == "cutting" || st == "checking") {
			if (now.isEmpty())
				now = j;
		} else if (st == "missing" || st == "failed") {
			needs << j;
		} else if (st != "done" && st != "cancelled") {
			next << j;
		}
	}

	/* the card */
	making->setVisible(!now.isEmpty());
	const QString left = now.isEmpty() ? QString() : clock->left(now);
	if (!now.isEmpty()) {
		nowId = now.value("id").toString();
		nowTitle->setText(clipTitle(now));
		const int n = now.value("n").toInt(); /* 0: not on the booth list */
		MainWindow::sayService(nowSub, now.value("file").toString(),
				       (n > 0 ? " · " + tr("clip %1").arg(n) : QString()) + " · " +
					       shortLen(jobLength(now)));
		const int pct = qRound(now.value("progress").toDouble() * 100);
		nowBar->setValue(now.value("progress").toDouble());
		/* a phone's copy is made, not extracted (the phone's words) */
		const bool copy = now.value("kind").toString() == "phone";
		nowOver->setText(copy ? tr("Making") : tr("Extracting"));
		nowLeft->setText(left.isEmpty() ? tr("%1%").arg(pct) : tr("%1% · %2").arg(pct).arg(left));
		const QString enc = now.value("encoder").toString(engine->usedEncoder());
		nowWith->setText(enc.contains("nvenc") || enc.contains("qsv") || enc.contains("amf")
					 ? tr("with the graphics card")
				 : !enc.isEmpty() && enc != "copy" ? tr("with the processor")
								   : QString());
		/* its picture: the recording's frame where the clip starts */
		const QJsonObject src = now.value("sources").toArray().at(0).toObject();
		const QString rec = engine->locate(src.value("path").toString());
		const QString want = rec + "@" + QString::number(src.value("from").toInteger());
		if (want != nowPictureOf) {
			nowPictureOf = want;
			nowPicture->setImage({});
			QPointer<Picture> pic = nowPicture;
			Thumbs::get().ask(rec, src.value("from").toInteger(), nowPicture, [pic](const QImage &img) {
				if (pic)
					pic->setImage(img);
			});
		}
	} else {
		nowId.clear();
		clock->stopped();
	}

	QStringList sig;
	for (const auto *list : {&next, &needs}) {
		sig << "|";
		for (const QJsonObject &j : *list)
			sig << j.value("id").toString() + j.value("state").toString() + (stream ? "s" : "") +
					j.value("errorCode").toString() + (engine->settings.pausedAll ? "h" : "") +
					(j.value("errorCode").toString() == "nothing_captured" &&
							 !hopeless(j, listClip(j))
						 ? "k"
						 : "");
	}
	const QString signature2 = sig.join('/');
	/* the guesses of when each one starts change in place */
	auto etaUpdate = [&] {
		/* no guess while nothing is being made (paused, Pause all, waiting while OBS streams) */
		const double speed = now.isEmpty() ? 0 : clock->speed();
		double ahead = now.isEmpty() ? 0 : jobLength(now) * (1.0 - now.value("progress").toDouble());
		for (const QJsonObject &j : next) {
			QLabel *l = etas.value(j.value("id").toString());
			if (!l)
				continue;
			const auto say = qScopeGuard([l] { Kit::sayRow(l->parentWidget()); });
			const QString words = queueWords(j, jobs, stream, engine->settings.pausedAll);
			if (j.value("state").toString() == "paused" || speed <= 0 || stream) {
				l->setText(words);
				continue;
			}
			l->setText(words + " · " + aboutText(ahead / speed));
			ahead += jobLength(j);
		}
	};
	/* a row held by the mouse isn't built away under it (a phone may move videos meanwhile) */
	if (*dragging || (!force && signature2 == signature)) {
		etaUpdate();
		return;
	}
	signature = signature2;
	nextOrder.clear();
	for (const QJsonObject &j : next)
		nextOrder << j.value("id").toString();
	const PlaceKeeper place(rowsBox);
	QWidget *const holder = rowsBox->parentWidget();
	const KeyFocus focused(holder);
	Kit::clear(rowsBox);
	etas.clear();

	auto section = [&](const QString &title) {
		auto *l = Kit::label(title, "section", rowsBox->parentWidget());
		l->setContentsMargins(4, 16, 0, 6);
		rowsBox->addWidget(l);
	};
	auto row = [&](const QJsonObject &j, bool draggable, int index, int count) {
		const QString id = j.value("id").toString(), st = j.value("state").toString();
		auto *r = new WaitRow(
			rowsBox->parentWidget(),
			draggable ? std::function<void(int)>([this, id, index](int by) { moveTo(id, index + by); })
				  : std::function<void(int)>());
		r->setProperty("placeKey", id);
		auto *h = new QHBoxLayout(r);
		h->setContentsMargins(6, 7, 4, 7);
		h->setSpacing(12);
		if (draggable) {
			QWidget *rw = r;
			h->addWidget(new DragHandle(
				r, dragging,
				[this, id, rw](int centre) {
					/* where it was let go among the other rows under Next */
					int to = 0;
					for (QWidget *o : rw->parentWidget()->findChildren<QWidget *>(
						     QString(), Qt::FindDirectChildrenOnly))
						if (o != rw && nextOrder.contains(o->property("placeKey").toString()) &&
						    o->geometry().center().y() < centre)
							to++;
					if (to == nextOrder.indexOf(id))
						return;
					/* by its neighbours: a phone may have moved things since these rows
					 * were built */
					QStringList others = nextOrder;
					others.removeOne(id);
					engine->moveJobTo(id, to > 0 ? others.value(to - 1) : QString(),
							  others.value(to));
				},
				/* what arrived while the row was held is shown now */
				[this] { QTimer::singleShot(0, this, &WaitingPage::refreshNow); }));
		} else {
			auto *gap = new QWidget(r); /* where the handle stands on the rows under Next */
			gap->setFixedSize(24, 24);
			h->addWidget(gap);
		}
		auto *pic = new Picture(j.value("n").toInt(), shortLen(jobLength(j)), r);
		Kit::fixedSize(pic, 80, 45);
		h->addWidget(pic);
		auto *words = new QVBoxLayout;
		words->setSpacing(1);
		words->addWidget(new ElideLabel(clipTitle(j), "b14", r));
		/* the service's name (written again past midnight), then the rest */
		auto *line = new ElideLabel(QString(), "sub", r);
		const QString file = j.value("file").toString();
		if (st == "missing") {
			MainWindow::sayService(line, file,
					       " · " + (j.value("reason").toString() == "video"
								? tr("its video can't be found")
								: tr("the recording was moved")));
		} else {
			const int n = j.value("n").toInt(); /* 0: not on the booth list */
			QString rest = n > 0 ? " · " + tr("clip %1").arg(n) : QString();
			const QString by = j.value("by").toString();
			if (!by.isEmpty() && j.value("byId").toString() != "clip-cutter")
				rest += " · " + tr("asked by %1").arg(by);
			MainWindow::sayService(line, file, rest);
		}
		words->addWidget(line);
		/* the state stands under the name, as on the phone and on Services */
		auto *sl = new QHBoxLayout;
		sl->setContentsMargins(0, 2, 0, 0);
		words->addLayout(sl);
		if (st == "missing" && !j.value("error").toString().isEmpty()) {
			auto *why = Kit::label(failureWords(j), "sub", r);
			why->setWordWrap(true);
			words->addWidget(why);
		}
		h->addLayout(words, 1);
		QHBoxLayout *kl = nullptr;
		h->addWidget(column(130, r, &kl, Qt::AlignRight));
		QLabel *say = nullptr;
		QPushButton *act = nullptr;
		if (st == "missing" && j.value("reason").toString() == "video") {
			say = Kit::pill(tr("Video not found"), "sayRed", r);
			act = key(tr("Extract again"), "amber", r);
			connect(act, &QPushButton::clicked, this, [this, id] { engine->retry(id); });
		} else if (st == "missing") {
			say = Kit::pill(tr("Recording not found"), "sayRed", r);
			act = key(tr("Find recording…"), "amber", r);
			connect(act, &QPushButton::clicked, this, [this, j] { findRecording(engine, this, j); });
		} else if (st == "failed") {
			const bool none = j.value("errorCode").toString() == "nothing_captured";
			say = Kit::pill(none ? tr("This clip has no video") : tr("The video didn't work"), "sayRed", r);
			auto *why = Kit::label(failureWords(j), "sub", r);
			why->setWordWrap(true);
			words->addWidget(why);
			if (!j.value("detail").toString().isEmpty()) {
				auto *details = key(tr("Details"), "text", r);
				connect(details, &QPushButton::clicked, this,
					[this, j] { Pages::showDetails(this, j); });
				words->addWidget(details, 0, Qt::AlignLeft);
			}
			if (!none) {
				act = key(tr("Extract again"), "amber", r);
				connect(act, &QPushButton::clicked, this, [this, id] { engine->retry(id); });
			} else if (!hopeless(j, listClip(j))) {
				/* of the start and end it has now; the old job leaves the list */
				act = key(tr("Extract again"), "amber", r);
				connect(act, &QPushButton::clicked, this, [this, j, id] {
					const QString path =
						j.value("sources").toArray().at(0).toObject().value("path").toString();
					if (makeVideo(engine, this, j.value("file").toString(), path,
						      j.value("clipId").toString()))
						engine->cancel(id);
				});
			}
		} else if (st == "paused") {
			say = Kit::pill(queueWords(j, jobs, stream, engine->settings.pausedAll), "say", r);
			act = key(tr("Resume"), "", r);
			connect(act, &QPushButton::clicked, this, [this, id] { engine->setPaused(id, false); });
		} else if (j.value("errorCode").toString() == "disk_full") {
			say = Kit::pill(queueWords(j, jobs, stream, engine->settings.pausedAll), "sayRed", r);
			say->setToolTip(j.value("error").toString());
		} else {
			say = Kit::label(queueWords(j, jobs, stream, engine->settings.pausedAll), "sub", r);
			say->setProperty("words", say->text());
			etas[id] = say;
			if (index > 0) {
				act = key(tr("Make next"), "", r);
				connect(act, &QPushButton::clicked, this, [this, id] { moveTo(id, 0); });
			}
		}
		sl->addWidget(say);
		sl->addStretch(1);
		if (act)
			kl->addWidget(act);
		r->act = act;
		const QString name = clipName(j);
		h->addWidget(more(
			r, tr("More for %1").arg(clipTitle(j)),
			[this, id, st, j, index, count, draggable, name](QMenu &m) {
				if (draggable && index > 0)
					m.addAction(tr("Move up"), this, [this, id, index] { moveTo(id, index - 1); });
				if (draggable && index < count - 1)
					m.addAction(tr("Move down"), this,
						    [this, id, index] { moveTo(id, index + 1); });
				if (st != "missing" && st != "failed")
					m.addAction(st == "paused" ? tr("Resume") : tr("Pause"), this,
						    [this, id, st] { engine->setPaused(id, st != "paused"); });
				m.addAction(tr("Find recording…"), this, [this, j] { findRecording(engine, this, j); });
				if (!j.value("detail").toString().isEmpty())
					m.addAction(tr("Details"), this, [this, j] { Pages::showDetails(this, j); });
				m.addSeparator();
				m.addAction(tr("Cancel this video…"), this, [this, id, name] {
					if (QMessageBox::question(
						    this, tr("Cancel this video?"),
						    tr("“%1” won't be made. You can ask for it again.").arg(name)) ==
					    QMessageBox::Yes)
						engine->cancel(id);
				});
			}));
		r->setProperty("accRow", act != nullptr);
		Kit::sayRow(r);
		rowsBox->addWidget(r);
	};
	if (!next.isEmpty()) {
		section(next.size() > 1 ? tr("Next · drag to change the order") : tr("Next"));
		for (int i = 0; i < next.size(); i++)
			row(next[i], true, i, int(next.size()));
	}
	if (!needs.isEmpty()) {
		section(tr("Needs you"));
		for (int i = 0; i < needs.size(); i++)
			row(needs[i], false, i, int(needs.size()));
	}
	nothing->setVisible(now.isEmpty() && next.isEmpty() && needs.isEmpty());
	etaUpdate();
	focused.restore(holder);
}

void WaitingPage::refreshNow()
{
	refresh(engine->jobs(), true);
}

void WaitingPage::reveal(const QString &jobId)
{
	for (QWidget *w : widget()->findChildren<QWidget *>())
		if (w->property("placeKey").toString() == jobId) {
			ensureWidgetVisible(w, 0, 60);
			Kit::flash(w);
			return;
		}
	if (jobId == nowId)
		Kit::flash(making);
}
