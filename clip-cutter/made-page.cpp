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
		/* what says that part is missing takes its own room */
		if (missing)
			h += missing->sizeHint().height();
		if (warning)
			h += warning->heightForWidth(std::max(80, w - 52));
		if (folder) /* beside the ⋮, inside the tile's margins */
			h += folder->heightForWidth(std::max(80, w - 16 - (kebab ? kebab->sizeHint().width() : 40)));
		return h;
	}
	QLabel *missing = nullptr, *warning = nullptr;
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
	QList<QJsonObject> done;
	QStringList sig;
	for (const QJsonValue &v : jobs) {
		const QJsonObject j = v.toObject();
		const QString kind = j.value("kind").toString();
		if (j.value("state").toString() != "done" || kind == "phone" || kind == "piece")
			continue;
		const QFileInfo fi(j.value("output").toString());
		if (!fi.exists())
			continue;
		done << j;
		sig << j.value("id").toString() + fi.absoluteFilePath() +
				QString::number(fi.lastModified().toMSecsSinceEpoch()) + missingWords(j) +
				warningWords(j);
	}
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
	QStringList files;
	QHash<QString, QList<QJsonObject>> byFile;
	for (const QJsonObject &j : done) {
		const QString f = j.value("file").toString();
		if (!byFile.contains(f))
			files << f;
		byFile[f] << j;
	}
	/* by service, the newest first (a recording's name starts with its date) */
	std::stable_sort(files.begin(), files.end(), [](const QString &a, const QString &b) { return a > b; });
	const PlaceKeeper place(groups);
	Kit::clear(groups);
	for (const QString &f : files) {
		auto *group = new QWidget(groups->parentWidget());
		group->setProperty("placeKey", "made:" + f);
		auto *gv = new QVBoxLayout(group);
		gv->setContentsMargins(0, 14, 0, 6);
		gv->setSpacing(8);
		auto *day = Kit::label(QString(), "section", group);
		MainWindow::sayService(day, f);
		gv->addWidget(day);
		auto *grid = new QWidget(group);
		auto *flow = new TileFlow(grid);
		flow->setContentsMargins(0, 0, 0, 0);
		flow->setSpacing(12);
		for (const QJsonObject &j : byFile.value(f)) {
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
			words->addWidget(new ElideLabel(
				bytes(fi.size()) + " · " +
					tr("made %1").arg(QLocale().toString(fi.lastModified(), "d MMM HH:mm")),
				"sub", t));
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
			t->setProperty("file", f);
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
					MainWindow::serviceSearch(t->property("file").toString()).contains(q);
			t->setVisible(on);
			n += on;
			any++;
		}
		g->setVisible(n > 0);
		groupsShown += n > 0;
	}
	nothing->setVisible(any == 0);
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
