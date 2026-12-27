/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "page-parts.hpp"
#include "cutter-engine.hpp"
#include "ui-kit.hpp"

#include "booth-lists.hpp"

#include <QApplication>
#include <QCoreApplication>
#include <QCryptographicHash>
#include <QDateTime>
#include <QDesktopServices>
#include <QDir>
#include <QFileDialog>
#include <QFileInfo>
#include <QHBoxLayout>
#include <QLabel>
#include <QLineEdit>
#include <QLocale>
#include <QMenu>
#include <QMessageBox>
#include <QPainter>
#include <QPainterPath>
#include <QProcess>
#include <QRegularExpression>
#include <QPushButton>
#include <QKeyEvent>
#include <QResizeEvent>
#include <QScrollBar>
#include <QStandardPaths>
#include <QTextLayout>
#include <QHash>
#include <QThreadPool>
#include <QUrl>
#include <QVBoxLayout>

#include <algorithm>
#include <cmath>
#include <limits>

namespace Pages {

qint64 lengthOf(const QJsonObject &c)
{
	qint64 len = c.value("to").toInteger() - c.value("from").toInteger();
	for (const QJsonValue &k : c.value("skips").toArray())
		len -= k.toArray().at(1).toInteger() - k.toArray().at(0).toInteger();
	return len;
}

QString shortLen(qint64 ms)
{
	const qint64 s = (ms + 500) / 1000;
	if (s >= 3600)
		return QStringLiteral("%1:%2:%3")
			.arg(s / 3600)
			.arg(s / 60 % 60, 2, 10, QChar('0'))
			.arg(s % 60, 2, 10, QChar('0'));
	return QStringLiteral("%1:%2").arg(s / 60).arg(s % 60, 2, 10, QChar('0'));
}

qint64 jobLength(const QJsonObject &j)
{
	qint64 len = 0;
	for (const QJsonValue &s : j.value("sources").toArray())
		len += lengthOf(s.toObject());
	return len;
}

QString clipName(const QJsonObject &o)
{
	const int n = o.value("n").toInt();
	QString name = n > 0 ? QCoreApplication::translate("MainWindow", "Clip %1").arg(n)
			     : QCoreApplication::translate("MainWindow", "Clip");
	if (!o.value("title").toString().isEmpty())
		name += " · " + o.value("title").toString();
	const QString kind = o.value("kind").toString();
	if (kind == "phone")
		name = QCoreApplication::translate("MainWindow", "Copy for a phone, %1p · %2")
			       .arg(o.value("height").toInt(720))
			       .arg(name);
	else if (kind == "piece")
		name = QCoreApplication::translate("MainWindow", "Missing part · %1").arg(name);
	return name;
}

QString clipTitle(const QJsonObject &o)
{
	QString t = o.value("title").toString();
	/* only the clips on the booth list have a number */
	if (t.isEmpty())
		t = o.value("n").toInt() > 0
			    ? QCoreApplication::translate("MainWindow", "Clip %1").arg(o.value("n").toInt())
			    : QCoreApplication::translate("MainWindow", "Clip");
	const QString kind = o.value("kind").toString();
	if (kind == "phone")
		t = QCoreApplication::translate("MainWindow", "Copy for a phone · %1").arg(t);
	else if (kind == "piece")
		t = QCoreApplication::translate("MainWindow", "Missing part · %1").arg(t);
	return t;
}

QString bytes(qint64 b)
{
	return QLocale().formattedDataSize(b, b >= 1024LL * 1024 * 1024 ? 1 : 0, QLocale::DataSizeTraditionalFormat);
}

bool queued(const QJsonObject &j)
{
	const QString st = j.value("state").toString();
	return st == "waiting" || st == "paused" || st == "cutting" || st == "checking";
}

QString queueWords(const QJsonObject &j, const QJsonArray &jobs, bool stream, bool held)
{
	auto tr = [](const char *s) {
		return QCoreApplication::translate("MainWindow", s);
	};
	auto running = [](const QJsonObject &o) {
		const QString st = o.value("state").toString();
		return st == "cutting" || st == "checking";
	};
	const QString st = j.value("state").toString();
	if (running(j))
		return (j.value("kind").toString() == "phone" ? tr("Making %1%") : tr("Extracting %1%"))
			.arg(int(std::clamp(j.value("progress").toDouble(), 0.0, 1.0) * 100));
	if (st == "paused" || held)
		return tr("In the queue · paused");
	if (j.value("errorCode").toString() == "disk_full")
		return tr("In the queue · waiting for space");
	if (stream)
		return tr("Waiting · OBS is streaming");
	if (j.value("errorCode").toString() == "still_recording")
		return tr("In the queue · waiting for OBS to save this moment");
	/* how many go before it: being made, or waiting and taken earlier ([jobs] is in the engine's
	 * order: those moved, then the oldest) */
	int ahead = 0;
	bool passed = false;
	for (const QJsonValue &v : jobs) {
		const QJsonObject o = v.toObject();
		if (o.value("id") == j.value("id")) {
			passed = true;
			continue;
		}
		if (running(o) || (!passed && o.value("state").toString() == "waiting"))
			ahead++;
	}
	if (ahead <= 1)
		return tr("In the queue · next");
	const int n = ahead + 1;
	const QString place = n % 100 >= 11 && n % 100 <= 13 ? tr("%1th")
			      : n % 10 == 1                  ? tr("%1st")
			      : n % 10 == 2                  ? tr("%1nd")
			      : n % 10 == 3                  ? tr("%1rd")
							     : tr("%1th");
	return tr("In the queue · %1").arg(place.arg(n));
}

/* sentences written for phones say where a key is pressed; here that is this program */
static QString pcWords(QString words)
{
	static const QRegularExpression there(QStringLiteral("(press Find recording…|look at Details) on the PC"));
	return words.replace(there, QStringLiteral("\\1"));
}

bool hopeless(const QJsonObject &job, const QJsonObject &clip)
{
	if (job.value("errorCode").toString() != "nothing_captured")
		return false;
	/* the clip as the list has it, under the name it had when asked for */
	QJsonObject asJob = clip;
	asJob["title"] = job.value("title");
	const QString sig = job.value("sig").toString();
	return clip.isEmpty() || sig.isEmpty() || sig == BoothLists::signature(asJob);
}

QString failureWords(const QJsonObject &j)
{
	auto tr = [](const char *s) {
		return QCoreApplication::translate("MainWindow", s);
	};
	const QString code = j.value("errorCode").toString(), error = pcWords(j.value("error").toString().trimmed());
	/* a PC that names what went wrong also wrote one plain sentence */
	const bool plain = !error.isEmpty() && !error.contains('\n') && error.size() <= (code.isEmpty() ? 160 : 400);
	if (!code.isEmpty() && plain)
		return error;
	if (code == "recording_missing" || j.value("state").toString() == "missing")
		return tr("The PC can't find this recording. Check it's in OBS's recordings folder.");
	if (code == "disk_full")
		return tr("The PC is out of space. Free some there, then try Extract again.");
	if (code == "tools_missing")
		return tr("The PC app is missing a part it needs. Install OBS Director again.");
	if (plain)
		return error;
	return tr("The PC couldn't make this video. Try Extract again.");
}

QString missingWords(const QJsonObject &j)
{
	if (j.value("state").toString() != "done")
		return {};
	qint64 gone = 0;
	for (const QJsonValue &v : j.value("missing").toArray())
		gone += std::max<qint64>(0,
					 v.toObject().value("to").toInteger() - v.toObject().value("from").toInteger());
	return gone > 0 ? QCoreApplication::translate("MainWindow", "%1 missing").arg(shortLen(gone)) : QString();
}

QString warningWords(const QJsonObject &j)
{
	return j.value("state").toString() == "done" ? pcWords(j.value("warning").toString().trimmed()) : QString();
}

QHash<QString, QJsonObject> latestJobs(const QJsonArray &jobs)
{
	QHash<QString, QJsonObject> latest;
	for (const QJsonValue &v : jobs) {
		const QJsonObject j = v.toObject();
		const QString kind = j.value("kind").toString();
		if (kind == "phone" || kind == "piece")
			continue;
		const QString key = j.value("file").toString() + "|" + j.value("clipId").toString();
		if (!latest.contains(key) || latest[key].value("created").toInteger() < j.value("created").toInteger())
			latest[key] = j;
	}
	return latest;
}

bool openFile(const QString &path)
{
	if (path.isEmpty() || !QFileInfo::exists(path))
		return false;
	QDesktopServices::openUrl(QUrl::fromLocalFile(path));
	return true;
}

void showInFolder(const QString &path)
{
	QDesktopServices::openUrl(QUrl::fromLocalFile(QFileInfo(path).absolutePath()));
}

void openVideosFolder(CutterEngine *engine)
{
	QDir().mkpath(engine->settings.videosDir());
	QDesktopServices::openUrl(QUrl::fromLocalFile(engine->settings.videosDir()));
}

bool makeVideo(CutterEngine *engine, QWidget *parent, const QString &file, const QString &path, const QString &clipId)
{
	auto tr = [](const char *s) {
		return QCoreApplication::translate("MainWindow", s);
	};
	BoothLists booth; /* fresh: the plugin may have changed the list */
	booth.resolve = [&](const QString &) {
		return engine->locate(path);
	};
	QJsonObject out;
	const QString err = booth.request(file, BoothActor{"clip-cutter", tr("The booth PC"), true}, clipId, {}, &out);
	if (err == "unknown_recording")
		QMessageBox::warning(parent, tr("Recording not found"),
				     tr("%1 isn't where OBS saved it. Extract the video, then use Find recording… in "
					"its ⋮.")
					     .arg(file));
	else if (!err.isEmpty())
		QMessageBox::warning(parent, tr("Couldn't add the video"), err);
	engine->tick(); /* says changed: every page shows the new state */
	return err.isEmpty();
}

void findRecording(CutterEngine *engine, QWidget *parent, const QJsonObject &j)
{
	const QJsonArray src = j.value("sources").toArray();
	if (src.isEmpty())
		return;
	const QString was = src[0].toObject().value("path").toString();
	const QString now = QFileDialog::getOpenFileName(
		parent, QCoreApplication::translate("MainWindow", "Where is %1 now?").arg(QFileInfo(was).fileName()),
		QFileInfo(was).absolutePath(),
		QCoreApplication::translate("MainWindow",
					    "Recordings (*.mkv *.mp4 *.mov *.flv *.ts *.m4v);;All files (*)"));
	if (!now.isEmpty()) {
		engine->setMoved(was, now);
		engine->retry(j.value("id").toString());
	}
}

void showDetails(QWidget *parent, const QJsonObject &j)
{
	QMessageBox box(QMessageBox::Information, clipTitle(j), pcWords(j.value("error").toString()), QMessageBox::Ok,
			parent);
	box.setDetailedText(j.value("detail").toString());
	box.exec();
}

QPushButton *key(const QString &text, const char *kind, QWidget *parent, const QString &glyph)
{
	QPushButton *b = Kit::button(text, kind, parent, glyph);
	b->setFocusPolicy(Qt::TabFocus);
	return b;
}

QPushButton *more(QWidget *parent, const QString &name, std::function<void(QMenu &)> fill)
{
	QPushButton *b = Kit::kebab(parent);
	b->setFocusPolicy(Qt::TabFocus);
	b->setAccessibleName(name);
	QObject::connect(b, &QPushButton::clicked, b, [b, fill] {
		/* the menu isn't the key's child: an entry may build the page again, key and all */
		QMenu m;
		fill(m);
		if (!m.isEmpty())
			m.exec(b->mapToGlobal(QPoint(0, b->height())));
	});
	return b;
}

QFrame *empty(const QString &title, const QString &line, QWidget *parent, QPushButton **keyOut, const QString &keyText)
{
	auto *f = new QFrame(parent);
	f->setObjectName("emptyState");
	auto *v = new QVBoxLayout(f);
	v->setContentsMargins(24, 48, 24, 48);
	v->setSpacing(8);
	auto *t = Kit::label(title, "b18", f);
	t->setAlignment(Qt::AlignCenter);
	v->addWidget(t);
	auto *l = Kit::label(line, "sub13", f);
	l->setAlignment(Qt::AlignCenter);
	l->setWordWrap(true);
	/* at most 440 wide, narrower in a narrow column; no alignment flag, so its height follows its width */
	l->setMaximumWidth(440);
	l->setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Preferred);
	auto *centre = new QHBoxLayout;
	centre->setContentsMargins(0, 0, 0, 0);
	centre->addStretch(1);
	centre->addWidget(l, 100);
	centre->addStretch(1);
	v->addLayout(centre);
	if (!keyText.isEmpty()) {
		QPushButton *k = key(keyText, "p", f);
		v->addSpacing(8);
		v->addWidget(k, 0, Qt::AlignHCenter);
		if (keyOut)
			*keyOut = k;
	}
	v->addStretch(1); /* room to spare goes under it, not between its lines */
	return f;
}

QWidget *column(int width, QWidget *parent, QHBoxLayout **inner, Qt::Alignment align)
{
	auto *box = new QWidget(parent);
	Kit::fixedSize(box, width, 0);
	auto *h = new QHBoxLayout(box);
	h->setContentsMargins(0, 0, 0, 0);
	h->setSpacing(8);
	if (align & (Qt::AlignRight | Qt::AlignHCenter))
		h->addStretch(1);
	*inner = h;
	return box;
}

/* ---- the time left ---- */

QString Clock::left(const QJsonObject &job)
{
	const QString jid = job.value("id").toString();
	const double p = job.value("progress").toDouble();
	const qint64 t = QDateTime::currentMSecsSinceEpoch();
	if (jid != id || (!samples.isEmpty() && p < samples.last().second)) {
		id = jid;
		samples.clear();
		made = 0;
	}
	if (samples.isEmpty() || p != samples.last().second)
		samples.append({t, p});
	/* the recent stretch: half a minute, but always the two newest */
	while (samples.size() > 2 && t - samples.at(1).first > 30000)
		samples.removeFirst();
	const auto first = samples.first();
	if (p <= first.second + 0.02 || t <= first.first)
		return {};
	const double rate = (p - first.second) / double(t - first.first);
	made = rate * double(jobLength(job));
	const int secs = int((1.0 - p) / rate / 1000.0);
	return secs < 60 ? QCoreApplication::translate("MainWindow", "about %1 s left")
				   .arg(std::max(5, (secs + 4) / 5 * 5))
			 : QCoreApplication::translate("MainWindow", "about %1 min left").arg((secs + 30) / 60);
}

void Clock::stopped()
{
	id.clear();
	samples.clear();
	made = 0;
}

/* ---- pictures ---- */

Thumbs &Thumbs::get()
{
	static Thumbs *one = new Thumbs; /* never deleted: a worker may still answer while the app quits */
	return *one;
}

void Thumbs::ask(const QString &video, qint64 atMs, QObject *who, std::function<void(const QImage &)> got)
{
	const QFileInfo fi(video);
	if (video.isEmpty() || !fi.exists())
		return;
	const QString key = QStringLiteral("%1|%2|%3")
				    .arg(fi.absoluteFilePath())
				    .arg(fi.lastModified().toMSecsSinceEpoch())
				    .arg(atMs);
	if (failed.contains(key))
		return;
	if (const QImage *img = memory.object(key)) {
		got(*img);
		return;
	}
	if (who)
		who->setProperty("wantsImage", true); /* a picture is on its way (the tests wait for it) */
	waiting[key].append({who, std::move(got)});
	if (waiting[key].size() > 1)
		return;
	const QString dir = QStandardPaths::writableLocation(QStandardPaths::CacheLocation) + "/thumbs";
	QDir().mkpath(dir);
	/* BMP, which Qt always reads itself: JPEG needs a plugin the installed app doesn't have */
	const QString file =
		dir + "/" + QCryptographicHash::hash(key.toUtf8(), QCryptographicHash::Md5).toHex() + ".bmp";
	if (QFileInfo::exists(file)) {
		load(key, file);
		return;
	}
	queue.append({key, fi.absoluteFilePath(), file, atMs});
	pump();
}

void Thumbs::pump()
{
	if (running || queue.isEmpty())
		return;
	const Job job = queue.takeFirst();
	running = true;
	auto *p = new QProcess(this);
	auto done = [this, p, job] {
		p->deleteLater();
		running = false;
		if (QFileInfo(job.file).size() > 0) {
			load(job.key, job.file);
		} else {
			failed.insert(job.key);
			for (const Wait &w : waiting.take(job.key))
				if (w.who)
					w.who->setProperty("wantsImage", false);
		}
		pump();
	};
	connect(p, &QProcess::finished, this, done);
	connect(p, &QProcess::errorOccurred, this, [done](QProcess::ProcessError e) {
		if (e == QProcess::FailedToStart)
			done();
	});
	endWithApp(p);
	p->start(ffmpeg, {"-hide_banner", "-loglevel", "error", "-ss", QString::number(job.at / 1000.0, 'f', 3), "-i",
			  job.video, "-frames:v", "1", "-vf", "scale=320:-2", "-c:v", "bmp", "-y", job.file});
}

void Thumbs::load(const QString &key, const QString &file)
{
	/* the file is read and decoded on a worker thread; only the finished picture comes back */
	QThreadPool::globalInstance()->start([this, key, file] {
		QImage img(file);
		if (img.width() > 320)
			img = img.scaledToWidth(320, Qt::SmoothTransformation);
		QMetaObject::invokeMethod(this, [this, key, img] { deliver(key, img); }, Qt::QueuedConnection);
	});
}

void Thumbs::deliver(const QString &key, const QImage &img)
{
	const QList<Wait> waits = waiting.take(key);
	for (const Wait &w : waits)
		if (w.who)
			w.who->setProperty("wantsImage", false);
	if (img.isNull()) {
		failed.insert(key);
		return;
	}
	memory.insert(key, new QImage(img), int(img.sizeInBytes()));
	for (const Wait &w : waits)
		if (w.who)
			w.got(img);
}

Picture::Picture(int n, const QString &len, QWidget *parent) : QWidget(parent), number(n), length(len)
{
	setProperty("said", len); /* drawn here, so a row's name has it from this */
	setAttribute(Qt::WA_OpaquePaintEvent, false);
}

void Picture::setImage(const QImage &img)
{
	image = img;
	update();
}

void Picture::setFluid(bool on)
{
	fluid = on;
	QSizePolicy sp(QSizePolicy::Expanding, QSizePolicy::Preferred);
	sp.setHeightForWidth(on);
	setSizePolicy(sp);
	updateGeometry();
}

void Picture::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	p.setRenderHint(QPainter::SmoothPixmapTransform);
	const QRectF r(rect());
	QPainterPath clip;
	clip.addRoundedRect(r, radius, radius);
	p.setClipPath(clip);
	if (!image.isNull()) {
		/* the frame fills the tile, cut to its shape */
		const QSizeF s = QSizeF(image.size()).scaled(r.size(), Qt::KeepAspectRatioByExpanding);
		p.drawImage(QRectF(r.center().x() - s.width() / 2, r.center().y() - s.height() / 2, s.width(),
				   s.height()),
			    image);
	} else {
		/* no picture known: a plain tile */
		p.fillRect(r, Kit::lvSession);
		const int g = std::min(28, int(r.height() / 2.4));
		QColor ink = Kit::lvSessionInk;
		ink.setAlpha(110);
		p.drawPixmap(QPointF(r.center().x() - g / 2.0, r.center().y() - g / 2.0),
			     Kit::glyph("movie", ink, g, devicePixelRatioF()));
	}
	QFont f = font();
	f.setPixelSize(Kit::px(r.height() >= Kit::px(90) ? 12 : 10));
	f.setWeight(QFont::Bold);
	p.setFont(f);
	const QFontMetrics fm(f);
	if (number > 0) {
		const QString n = QString::number(number);
		const qreal d = std::max<qreal>(fm.height() + 2, fm.horizontalAdvance(n) + 8);
		const QRectF c(4, 4, d, d);
		p.setPen(Qt::NoPen);
		p.setBrush(tone.bright.isValid() ? tone.bright : Kit::blue);
		p.drawEllipse(c);
		p.setPen(tone.onBright.isValid() ? tone.onBright : Kit::onBlue);
		p.drawText(c, Qt::AlignCenter, n);
	}
	if (!length.isEmpty()) {
		const qreal w = fm.horizontalAdvance(length) + 10, h = fm.height() + 2;
		const QRectF c(r.right() - w - 4, r.bottom() - h - 4, w, h);
		QColor shade = Kit::edPicture;
		shade.setAlpha(170);
		p.setPen(Qt::NoPen);
		p.setBrush(shade);
		p.drawRoundedRect(c, 4, 4);
		p.setPen(Kit::onPicture);
		p.drawText(c, Qt::AlignCenter, length);
	}
}

/* ---- the page's place ---- */

PlaceKeeper::PlaceKeeper(QLayout *list) : box(list)
{
	for (QWidget *w = list->parentWidget(); w; w = w->parentWidget())
		if (auto *sa = qobject_cast<QScrollArea *>(w)) {
			scroll = sa;
			break;
		}
	if (!scroll || !scroll->widget())
		return;
	QWidget *page = scroll->widget();
	/* a hidden page keeps its place too: its rows count by where they were laid out last */
	top = scroll->verticalScrollBar()->value();
	lowest = page->minimumHeight();
	page->setMinimumHeight(page->height()); /* nothing shrinks while the rows are swapped */
	int best = std::numeric_limits<int>::max();
	for (QWidget *w : page->findChildren<QWidget *>()) {
		const QString key = keyOf(w);
		if (key.isEmpty() || !w->isVisibleTo(page))
			continue;
		const int y = w->mapTo(page, QPoint(0, 0)).y();
		if (y + w->height() > top && y < best) {
			best = y;
			anchor = key;
			offset = y - top;
		}
	}
}

PlaceKeeper::~PlaceKeeper()
{
	if (!scroll || !scroll->widget())
		return;
	QWidget *page = scroll->widget();
	showAll(box);
	page->setMinimumHeight(lowest);
	/* laid out now, not later from the queue, so the rows are where they are drawn */
	if (page->layout())
		page->layout()->activate();
	QEvent request(QEvent::LayoutRequest);
	QCoreApplication::sendEvent(scroll, &request);
	int to = top;
	if (!anchor.isEmpty())
		for (QWidget *w : page->findChildren<QWidget *>())
			if (w->isVisibleTo(page) && keyOf(w) == anchor) {
				to = w->mapTo(page, QPoint(0, 0)).y() - offset;
				break;
			}
	scroll->verticalScrollBar()->setValue(to);
}

QString PlaceKeeper::keyOf(const QWidget *w)
{
	for (const char *p : {"clipKey", "foldName", "placeKey"}) {
		const QString v = w->property(p).toString();
		if (!v.isEmpty())
			return QLatin1String(p) + ":" + v;
	}
	return {};
}

void PlaceKeeper::showAll(QLayout *l)
{
	for (int i = 0; i < l->count(); i++) {
		QLayoutItem *it = l->itemAt(i);
		if (QWidget *w = it->widget(); w && w->isHidden() && !w->testAttribute(Qt::WA_WState_ExplicitShowHide))
			w->show();
		else if (it->layout())
			showAll(it->layout());
	}
}

/* ---- the keyboard's place ---- */

namespace {
QString rowName(const QWidget *w)
{
	const QString clip = w->property("clipKey").toString();
	return clip.isEmpty() ? w->property("placeKey").toString() : clip;
}
/* the row itself, its ⋮, its Details, or its one key */
QString keyKind(const QWidget *w, const QWidget *row)
{
	if (w == row)
		return QStringLiteral("row");
	const QString k = w->property("k").toString();
	return k == "kb" ? QStringLiteral("kb") : k == "text" ? QStringLiteral("text") : QStringLiteral("key");
}
/* meant to be seen: not hidden on purpose (one just built isn't shown yet) */
bool wanted(const QWidget *w, const QWidget *top)
{
	for (; w && w != top; w = w->parentWidget())
		if (w->isHidden() && w->testAttribute(Qt::WA_WState_ExplicitShowHide))
			return false;
	return true;
}
} // namespace

void focusBuilt(QWidget *to)
{
	/* shown now, from the outside in: a key not yet shown can't take the keyboard */
	QList<QWidget *> chain;
	for (QWidget *w = to; w && !w->isVisible(); w = w->parentWidget())
		chain.prepend(w);
	for (QWidget *w : chain)
		w->show();
	to->setFocus(Qt::TabFocusReason);
}

KeyFocus::KeyFocus(const QWidget *rows)
{
	const QWidget *on = QApplication::focusWidget();
	if (!on || !rows->isAncestorOf(on))
		return;
	for (const QWidget *w = on; w && w != rows; w = w->parentWidget())
		if (!rowName(w).isEmpty()) {
			row = rowName(w);
			kind = keyKind(on, w);
			return;
		}
}

void KeyFocus::restore(QWidget *rows) const
{
	if (row.isEmpty())
		return;
	for (QWidget *w : rows->findChildren<QWidget *>()) {
		if (rowName(w) != row || !wanted(w, rows))
			continue;
		QWidget *to = w;
		for (QPushButton *b : w->findChildren<QPushButton *>())
			if (wanted(b, rows) && keyKind(b, w) == kind) {
				to = b;
				break;
			}
		focusBuilt(to);
		return;
	}
}

/* ---- tiles ---- */

TileFlow::~TileFlow()
{
	while (QLayoutItem *i = takeAt(0))
		delete i;
}

int TileFlow::heightForWidth(int w) const
{
	int n = 0;
	for (QLayoutItem *i : items)
		if (!i->isEmpty())
			n++;
	if (!n)
		return 0;
	const int cols = columns(w), gap = spacing() < 0 ? 16 : spacing();
	const int tw = (w - gap * (cols - 1)) / cols;
	int th = 0;
	for (QLayoutItem *i : items)
		if (!i->isEmpty())
			th = std::max(th, i->hasHeightForWidth() ? i->heightForWidth(tw) : i->sizeHint().height());
	const int rows = (n + cols - 1) / cols;
	return rows * th + (rows - 1) * gap;
}

void TileFlow::setGeometry(const QRect &r)
{
	QLayout::setGeometry(r);
	const int cols = columns(r.width()), gap = spacing() < 0 ? 16 : spacing();
	const int tw = (r.width() - gap * (cols - 1)) / cols;
	int th = 0;
	for (QLayoutItem *i : items)
		if (!i->isEmpty())
			th = std::max(th, i->hasHeightForWidth() ? i->heightForWidth(tw) : i->sizeHint().height());
	int k = 0;
	for (QLayoutItem *i : items) {
		if (i->isEmpty())
			continue;
		i->setGeometry(QRect(r.x() + (k % cols) * (tw + gap), r.y() + (k / cols) * (th + gap), tw, th));
		k++;
	}
}

/* ---- one line ---- */

ElideLabel::ElideLabel(const QString &text, const char *role, QWidget *parent) : QLabel(parent)
{
	setTextFormat(Qt::PlainText);
	if (role && *role)
		setProperty("r", role);
	setFullText(text);
}

void ElideLabel::setFullText(const QString &text)
{
	setText(text);
	setToolTip(text);
	setAccessibleName(text);
	updateGeometry();
}

QSize ElideLabel::minimumSizeHint() const
{
	return {40, fontMetrics().height()};
}

QSize ElideLabel::sizeHint() const
{
	return {fontMetrics().horizontalAdvance(text()) + 2, fontMetrics().height()};
}

void ElideLabel::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setPen(palette().color(foregroundRole()));
	p.setFont(font());
	p.drawText(rect(), Qt::AlignLeft | Qt::AlignVCenter, fontMetrics().elidedText(text(), Qt::ElideRight, width()));
}

/* ---- where a file is ---- */

namespace {
/* lays [text] out in [width], breaking inside a word where it must; draws it with [p], else only
 * says how high it is */
int wrapped(const QString &text, const QFont &font, int width, QPainter *p)
{
	qreal y = 0;
	QTextOption option;
	option.setWrapMode(QTextOption::WrapAtWordBoundaryOrAnywhere);
	for (const QString &line : text.split('\n')) {
		QTextLayout layout(line, font);
		layout.setTextOption(option);
		layout.beginLayout();
		for (QTextLine l = layout.createLine(); l.isValid(); l = layout.createLine()) {
			l.setLineWidth(std::max(1, width));
			l.setPosition(QPointF(0, y));
			y += l.height();
		}
		layout.endLayout();
		if (p)
			layout.draw(p, QPointF(0, 0));
	}
	return int(std::ceil(y));
}
/* the sizes last read, so rows built again don't show theirs late */
QHash<QString, qint64> sizes;
} // namespace

FileFacts::FileFacts(QWidget *parent) : QLabel(parent)
{
	setTextFormat(Qt::PlainText);
	setProperty("r", "muted");
	setWordWrap(true); /* with a row's sentences, not its name */
	QSizePolicy sp(QSizePolicy::Preferred, QSizePolicy::Preferred);
	sp.setHeightForWidth(true);
	setSizePolicy(sp);
}

void FileFacts::say(const QString &kind, const QString &path, qint64 size)
{
	QString words = QDir::toNativeSeparators(path);
	if (!kind.isEmpty())
		words = (size < 0 ? kind : kind + " · " + bytes(size)) + "\n" + words;
	if (words == text())
		return;
	setText(words);
	updateGeometry();
	update();
}

void FileFacts::set(const QString &kind, const QString &path, const QString &version)
{
	const QString want = kind + "|" + path + "|" + version;
	if (want == asked)
		return;
	asked = want;
	say(kind, path, sizes.value(path, -1));
	if (kind.isEmpty())
		return;
	QPointer<FileFacts> to(this);
	QThreadPool::globalInstance()->start([to, want, kind, path] {
		const QFileInfo file(path);
		const qint64 size = file.isFile() ? file.size() : -1;
		QMetaObject::invokeMethod(
			qApp,
			[to, want, kind, path, size] {
				sizes.insert(path, size);
				if (!to || to->asked != want)
					return;
				to->say(kind, path, size);
				if (to->arrived)
					to->arrived();
			},
			Qt::QueuedConnection);
	});
}

int FileFacts::heightForWidth(int w) const
{
	ensurePolished();
	return wrapped(text(), font(), w, nullptr);
}

QSize FileFacts::sizeHint() const
{
	return {200, heightForWidth(width() > 0 ? width() : 200)};
}

QSize FileFacts::minimumSizeHint() const
{
	return {40, fontMetrics().height()};
}

void FileFacts::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setPen(palette().color(foregroundRole()));
	wrapped(text(), font(), width(), &p);
}

/* ---- the banner ---- */

Banner::Banner(QWidget *parent) : QFrame(parent)
{
	setObjectName("banner");
	auto *h = new QHBoxLayout(this);
	h->setContentsMargins(14, 6, 8, 6);
	h->setSpacing(10);
	pill = Kit::pill(QString(), "red", this);
	words = Kit::label(QString(), "sub13", this);
	words->setWordWrap(true);
	h->addWidget(pill);
	h->addWidget(words, 1);
	hide();
}

void Banner::set(bool live, bool streaming, const QString &line)
{
	pill->setText(QStringLiteral("● ") + (streaming
						      ? QCoreApplication::translate("MainWindow", "OBS is streaming")
						      : QCoreApplication::translate("MainWindow", "OBS is recording")));
	words->setText(line);
	setVisible(live);
}

/* ---- the page ---- */

PageScroll::PageScroll(const QString &title, QWidget *parent) : QScrollArea(parent)
{
	setWidgetResizable(true);
	setFrameShape(QFrame::NoFrame);
	setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
	setFocusPolicy(Qt::NoFocus); /* the page itself is no stop for Tab: its keys and rows are */
	setProperty("pcpage", true);
	auto *page = new QWidget(this);
	page->setObjectName("page");
	page->setProperty("pcpage", true);
	auto *v = new QVBoxLayout(page);
	v->setContentsMargins(24, 4, 24, 24);
	v->setSpacing(0);
	bodyLayout = new QVBoxLayout;
	bodyLayout->setSpacing(0);
	v->addLayout(bodyLayout);
	v->addStretch(1);
	setWidget(page);

	/* the head is the scroll area's own child, over the rows: it stays while they scroll */
	headBox = new QWidget(this);
	headBox->setObjectName("pageHead");
	headBox->setAttribute(Qt::WA_StyledBackground);
	headBox->setProperty("pcpage", true);
	headLayout = new QVBoxLayout(headBox);
	headLayout->setContentsMargins(24, 14, 24, 10);
	headLayout->setSpacing(8);
	headRow = new QHBoxLayout;
	headRow->setSpacing(10);
	auto *titles = new QVBoxLayout;
	titles->setSpacing(0);
	auto *t = Kit::label(title, "h1", headBox);
	Kit::style(t, "font-size: 22px;");
	t->setAccessibleName(title);
	titles->addWidget(t);
	sub = Kit::label(QString(), "sub13", headBox);
	sub->hide();
	titles->addWidget(sub);
	headRow->addLayout(titles, 1);
	headLayout->addLayout(headRow);
	headBox->installEventFilter(this);
	placeHead();
}

QLineEdit *PageScroll::addSearch(const QString &placeholder)
{
	search = Kit::searchField(placeholder, headBox);
	Kit::fixedSize(search, 240, 0);
	headRow->addWidget(search);
	search->installEventFilter(this);
	return search;
}

void PageScroll::addAction(QWidget *w)
{
	w->setParent(headBox);
	headRow->addWidget(w);
}

void PageScroll::setSub(const QString &text)
{
	sub->setText(text);
	sub->setVisible(!text.isEmpty());
}

void PageScroll::setBanner(Banner *b)
{
	b->setParent(headBox);
	headLayout->addWidget(b);
}

void PageScroll::focusSearch()
{
	if (!search)
		return;
	search->setFocus(Qt::ShortcutFocusReason);
	search->selectAll();
}

void PageScroll::resizeEvent(QResizeEvent *e)
{
	QScrollArea::resizeEvent(e);
	placeHead();
}

bool PageScroll::eventFilter(QObject *o, QEvent *e)
{
	if (o == headBox && e->type() == QEvent::LayoutRequest)
		QMetaObject::invokeMethod(this, [this] { placeHead(); }, Qt::QueuedConnection);
	if (o == search && e->type() == QEvent::KeyPress && static_cast<QKeyEvent *>(e)->key() == Qt::Key_Escape &&
	    !search->text().isEmpty()) {
		search->clear();
		return true;
	}
	return QScrollArea::eventFilter(o, e);
}

void PageScroll::placeHead()
{
	const int w = width();
	const int h = headLayout->hasHeightForWidth() ? headLayout->totalHeightForWidth(w)
						      : headLayout->totalSizeHint().height();
	if (headBox->geometry() != QRect(0, 0, w, h))
		headBox->setGeometry(0, 0, w, h);
	if (viewportMargins().top() != h)
		setViewportMargins(0, h, 0, 0);
	headBox->raise();
}
} // namespace Pages
