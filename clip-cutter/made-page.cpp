/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "made-page.hpp"
#include "cutter-engine.hpp"
#include "main-window.hpp"
#include "ui-kit.hpp"

#include <QDateTime>
#include <QFileInfo>
#include <QFontMetrics>
#include <QHBoxLayout>
#include <QKeyEvent>
#include <QLabel>
#include <QLineEdit>
#include <QLocale>
#include <QMenu>
#include <QMouseEvent>
#include <QTimer>
#include <QPainter>
#include <QPushButton>
#include <QSettings>
#include <QVBoxLayout>

#include <algorithm>

using namespace Pages;

namespace {
/* a video: picture, name and "2.8 GB · made 11:02", ⋮; a double click or Enter opens it */
class Tile : public QFrame {
public:
	Tile(QWidget *parent, const QString &video) : QFrame(parent), video(video)
	{
		setObjectName("tile");
		setProperty("accRow", true);
		setFocusPolicy(Qt::StrongFocus);
		setCursor(Qt::PointingHandCursor);
		QSizePolicy sp(QSizePolicy::Expanding, QSizePolicy::Preferred);
		sp.setHeightForWidth(true);
		setSizePolicy(sp);
	}
	bool hasHeightForWidth() const override { return true; }
	int heightForWidth(int w) const override
	{
		int h = (w - 12) * 9 / 16 + Kit::px(62);
		if (from) /* which recording, when the heading is the day it was made */
			h += from->heightForWidth(std::max(80, w - 52));
		/* what says that part is missing takes its own room */
		if (missing)
			h += missing->sizeHint().height();
		if (warning)
			h += warning->heightForWidth(std::max(80, w - 52));
		if (folder) /* beside the ⋮, inside the tile's margins */
			h += folder->heightForWidth(std::max(80, w - 16 - (kebab ? kebab->sizeHint().width() : 40)));
		return h;
	}
	QLabel *missing = nullptr, *warning = nullptr, *from = nullptr;
	Pages::FileFacts *folder = nullptr;
	QWidget *kebab = nullptr;
	std::function<void()> gone; /* its file went since the page was made */
	QSize sizeHint() const override { return {220, heightForWidth(220)}; }
	QString video;

protected:
	void mouseDoubleClickEvent(QMouseEvent *) override { open(); }
	void mousePressEvent(QMouseEvent *e) override
	{
		setFocus(Qt::MouseFocusReason);
		QFrame::mousePressEvent(e);
	}
	void keyPressEvent(QKeyEvent *e) override
	{
		if (e->key() == Qt::Key_Return || e->key() == Qt::Key_Enter)
			open();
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
	void open()
	{
		if (!openFile(video) && gone)
			gone();
	}
	bool keyFocus = false;
};
} // namespace

MadePage::MadePage(CutterEngine *e, QWidget *parent) : PageScroll(tr("Videos"), parent), engine(e)
{
	auto *find = addSearch(tr("Find a video"));
	connect(find, &QLineEdit::textChanged, this, [this] { filter(); });
	auto *folder = key(tr("Videos folder"), "o", this, "folder");
	folder->setAccessibleName(tr("Open videos folder"));
	connect(folder, &QPushButton::clicked, this, [this] { openVideosFolder(engine); });
	addAction(folder);
	order = new Kit::Segmented({tr("By date made"), tr("By recording")}, widget());
	order->setAccessibleName(tr("Group videos"));
	for (int i = 0; i < 2; i++) {
		order->key(i)->setFocusPolicy(Qt::StrongFocus);
		QPushButton *k = order->key(i);
		Kit::style(k, "min-height: 48px; max-height: 48px; border-radius: 24px;");
		/* room for the words in the chosen key's bold, so neither is cut */
		QFont bold = k->font();
		bold.setBold(true);
		Kit::minSize(k, QFontMetrics(bold).horizontalAdvance(k->text()) + 40, 48);
	}
	order->setChosen(QSettings().value("videosBy").toString() == "recording" ? 1 : 0);
	connect(order, &Kit::Segmented::picked, this, [this](int i) {
		QSettings().setValue("videosBy", i == 1 ? "recording" : "made");
		refresh(engine->jobs(), true);
	});
	body()->addWidget(order, 0, Qt::AlignLeft);
	goneBox = new QWidget(widget());
	auto *gone = new QVBoxLayout(goneBox);
	gone->setContentsMargins(0, 10, 0, 0);
	gone->setSpacing(4);
	auto *goneLine = new QHBoxLayout;
	goneLine->setSpacing(12);
	goneCount = Kit::label(QString(), "sub", goneBox);
	goneLine->addWidget(goneCount);
	goneShow = key(tr("Show"), "o", goneBox);
	Kit::style(goneShow, "min-height: 48px; max-height: 48px; border-radius: 24px; padding: 0 24px;");
	Kit::minSize(goneShow, 88, 48);
	connect(goneShow, &QPushButton::clicked, this, [this] {
		goneNames->setVisible(goneNames->isHidden());
		goneShow->setText(goneNames->isHidden() ? tr("Show") : tr("Hide"));
	});
	goneLine->addWidget(goneShow);
	goneLine->addStretch(1);
	gone->addLayout(goneLine);
	goneNames = Kit::label(QString(), "sub", goneBox);
	goneNames->setTextFormat(Qt::PlainText);
	goneNames->setWordWrap(true);
	goneNames->setTextInteractionFlags(Qt::TextSelectableByMouse);
	goneNames->hide();
	gone->addWidget(goneNames);
	goneBox->hide();
	body()->addWidget(goneBox);
	auto *box = new QWidget(widget());
	groups = new QVBoxLayout(box);
	groups->setContentsMargins(0, 0, 0, 0);
	groups->setSpacing(0);
	body()->addWidget(box);
	QPushButton *toServices = nullptr;
	nothing = empty(tr("No videos yet"),
			tr("A clip's video shows here once it is made. Ask for one with Extract video on Sessions."),
			widget(), &toServices, tr("Go to Sessions"));
	connect(toServices, &QPushButton::clicked, this, &MadePage::goToServices);
	QPushButton *clear = nullptr;
	noMatch = empty(tr("Nothing found"), tr("No video's name or day matches what you typed."), widget(), &clear,
			tr("Clear search"));
	connect(clear, &QPushButton::clicked, this, [this] { search->clear(); });
	body()->addWidget(nothing);
	body()->addWidget(noMatch);
	nothing->hide();
	noMatch->hide();
}

void MadePage::refresh(const QJsonArray &jobs, bool force)
{
	QList<QJsonObject> done, lost;
	QSet<QString> there; /* clips with a video that is there */
	const bool byMade = order->chosen() == 0;
	const QDate today = MainWindow::now().date();
	/* "Today" moves on at midnight, so the day is part of what is shown */
	QStringList sig{QString::number(byMade), today.toString(Qt::ISODate)};
	for (const QJsonValue &v : jobs) {
		QJsonObject j = v.toObject();
		const QString kind = j.value("kind").toString();
		if (j.value("state").toString() != "done" || kind == "phone" || kind == "piece")
			continue;
		const QString at = engine->locateVideo(j);
		if (at.isEmpty()) {
			lost << j;
			continue;
		}
		j["output"] = at;
		there.insert(j.value("file").toString() + "|" + j.value("clipId").toString());
		const QFileInfo fi(at);
		done << j;
		sig << j.value("id").toString() + fi.absoluteFilePath() +
				QString::number(fi.lastModified().toMSecsSinceEpoch()) + missingWords(j) +
				warningWords(j);
	}
	/* made again since: that clip's video isn't gone */
	QStringList goneList;
	for (const QJsonObject &j : std::as_const(lost))
		if (!there.contains(j.value("file").toString() + "|" + j.value("clipId").toString()))
			goneList << tr("%1 · from %2")
					    .arg(clipTitle(j), MainWindow::serviceName(j.value("file").toString()));
	sig << goneList;
	if (!force && sig.join('/') == signature) {
		filter();
		return;
	}
	signature = sig.join('/');
	/* each file's date read once, not in every comparison */
	QHash<QString, QDateTime> made;
	for (const QJsonObject &j : done)
		made.insert(j.value("id").toString(), QFileInfo(j.value("output").toString()).lastModified());
	std::sort(done.begin(), done.end(), [&made](const QJsonObject &a, const QJsonObject &b) {
		return made.value(a.value("id").toString()) > made.value(b.value("id").toString());
	});
	goneCount->setText(goneList.size() == 1 ? tr("1 video is no longer on this PC")
						: tr("%1 videos are no longer on this PC").arg(goneList.size()));
	goneNames->setText(goneList.join('\n'));
	goneShow->setAccessibleName(tr("Show or hide their names"));
	goneBox->setVisible(!goneList.isEmpty());
	/* the groups: the day each was made, or its recording */
	QStringList groupKeys;
	QHash<QString, QList<QJsonObject>> byKey;
	for (const QJsonObject &j : done) {
		const QString k = byMade ? made.value(j.value("id").toString()).date().toString(Qt::ISODate)
					 : j.value("file").toString();
		if (!byKey.contains(k))
			groupKeys << k;
		byKey[k] << j;
	}
	/* the newest first (a recording's name starts with its date) */
	std::stable_sort(groupKeys.begin(), groupKeys.end(), [](const QString &a, const QString &b) { return a > b; });
	const PlaceKeeper place(groups);
	Kit::clear(groups);
	for (const QString &k : groupKeys) {
		auto *group = new QWidget(groups->parentWidget());
		group->setProperty("placeKey", "made:" + k);
		auto *gv = new QVBoxLayout(group);
		gv->setContentsMargins(0, 14, 0, 6);
		gv->setSpacing(8);
		auto *day = Kit::label(QString(), "section", group);
		day->setProperty("day", true);
		if (byMade) {
			const QDate d = QDate::fromString(k, Qt::ISODate);
			day->setText(d == today               ? tr("Today")
				     : d == today.addDays(-1) ? tr("Yesterday")
							      : QLocale().toString(d, "dddd, d MMMM yyyy"));
		} else {
			MainWindow::sayService(day, k);
		}
		gv->addWidget(day);
		auto *grid = new QWidget(group);
		auto *flow = new TileFlow(grid);
		flow->setContentsMargins(0, 0, 0, 0);
		flow->setSpacing(12);
		for (const QJsonObject &j : byKey.value(k)) {
			const QFileInfo fi(j.value("output").toString());
			const QString p = fi.absoluteFilePath();
			auto *t = new Tile(grid, p);
			t->setProperty("placeKey", j.value("id").toString());
			t->gone = [this] {
				QTimer::singleShot(0, this, [this] { refresh(engine->jobs()); });
			};
			const QString vf = j.value("file").toString(), vid = j.value("clipId").toString(),
				      vpath = j.value("sources").toArray().at(0).toObject().value("path").toString();
			t->setProperty("clipKey", vf + "|" + vid);
			auto *tv = new QVBoxLayout(t);
			tv->setContentsMargins(6, 6, 6, 6);
			tv->setSpacing(6);
			auto *pic = new Picture(0, shortLen(jobLength(j)), t);
			pic->setFluid(true);
			pic->setRadius(12);
			tv->addWidget(pic);
			auto *line = new QHBoxLayout;
			line->setSpacing(4);
			auto *words = new QVBoxLayout;
			words->setSpacing(0);
			words->addWidget(new ElideLabel(clipTitle(j), "b14", t));
			/* under a day's heading the time says enough */
			words->addWidget(
				new ElideLabel(bytes(fi.size()) + " · " +
						       tr("made %1").arg(QLocale().toString(
							       fi.lastModified(), byMade ? "HH:mm" : "d MMM HH:mm")),
					       "sub", t));
			if (byMade) {
				auto *from = Kit::label(tr("From %1").arg(MainWindow::serviceName(vf)), "sub", t);
				from->setTextFormat(Qt::PlainText);
				from->setWordWrap(true);
				words->addWidget(t->from = from);
			}
			t->folder = new FileFacts(t);
			t->folder->set(QString(), fi.absolutePath());
			words->addWidget(t->folder);
			if (!missingWords(j).isEmpty())
				words->addWidget(t->missing = new ElideLabel(missingWords(j), "warn", t));
			if (const QString warning = warningWords(j); !warning.isEmpty()) {
				auto *all = Kit::label(warning, "warn", t);
				all->setWordWrap(true);
				words->addWidget(t->warning = all);
			}
			line->addLayout(words, 1);
			QPushButton *kebab =
				more(t, tr("More for %1").arg(clipTitle(j)), [this, p, vf, vid, vpath](QMenu &m) {
					m.addAction(tr("Open"), this, [this, p] {
						if (!openFile(p)) /* gone since: it leaves the page */
							refresh(engine->jobs());
					});
					m.addAction(tr("Show in folder"), this, [p] { showInFolder(p); });
					if (!vid.isEmpty())
						m.addAction(tr("Edit clip…"), this,
							    [this, vf, vid, vpath] { emit editClip(vf, vpath, vid); });
				});
			t->kebab = kebab;
			line->addWidget(kebab, 0, Qt::AlignTop);
			tv->addLayout(line);
			t->setProperty("title", clipTitle(j).toLower());
			t->setProperty("file", vf);
			t->setProperty("madeDay",
				       byMade ? day->text().toLower() + "\n" +
							QLocale()
								.toString(made.value(j.value("id").toString()).date(),
									  "dddd, d MMMM yyyy")
								.toLower()
					      : QString());
			flow->addWidget(t);
			Thumbs::get().ask(p, std::min<qint64>(1000, jobLength(j) / 2), pic,
					  [pic](const QImage &img) { pic->setImage(img); });
		}
		gv->addWidget(grid);
		groups->addWidget(group);
	}
	filter();
}

void MadePage::filter()
{
	const QString q = search->text().trimmed().toLower();
	int groupsShown = 0, any = 0;
	for (int i = 0; i < groups->count(); i++) {
		QWidget *g = groups->itemAt(i)->widget();
		if (!g)
			continue;
		int n = 0;
		for (QFrame *t : g->findChildren<QFrame *>("tile")) {
			/* the day's words as they are now ("Today" moves on) */
			const bool on = q.isEmpty() || t->property("title").toString().contains(q) ||
					MainWindow::serviceSearch(t->property("file").toString()).contains(q) ||
					t->property("madeDay").toString().contains(q);
			t->setVisible(on);
			n += on;
			any++;
		}
		g->setVisible(n > 0);
		groupsShown += n > 0;
	}
	nothing->setVisible(any == 0 && goneBox->isHidden());
	order->setVisible(any > 0);
	noMatch->setVisible(any > 0 && groupsShown == 0);
}

void MadePage::refreshNow()
{
	refresh(engine->jobs(), true);
}

void MadePage::reveal(const QString &jobId)
{
	if (!search->text().isEmpty())
		search->clear();
	widget()->layout()->activate();
	for (QWidget *w : widget()->findChildren<QWidget *>())
		if (w->property("placeKey").toString() == jobId) {
			ensureWidgetVisible(w, 0, 60);
			Kit::flash(w);
			return;
		}
}
