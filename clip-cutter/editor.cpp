/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#ifdef _WIN32
#ifndef NOMINMAX
#define NOMINMAX
#endif
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <mmsystem.h>
#endif

#include "editor.hpp"
#include "cutter-engine.hpp"
#include "booth-lists.hpp"
#include "ui-kit.hpp"

#include <QApplication>
#include <QFrame>
#include <QHBoxLayout>
#include <QJsonDocument>
#include <QKeyEvent>
#include <QLabel>
#include <QLineEdit>
#include <QMenu>
#include <QMessageBox>
#include <QPainter>
#include <QPainterPath>
#include <QPushButton>
#include <QShortcut>
#include <QStyle>
#include <QVBoxLayout>

#include <algorithm>
#include <cmath>

/* ---- the sound, through Windows' wave player ---- */

#ifdef _WIN32
class WaveSink {
public:
	~WaveSink() { stop(); }
	bool start()
	{
		stop();
		WAVEFORMATEX f{};
		f.wFormatTag = WAVE_FORMAT_PCM;
		f.nChannels = 2;
		f.nSamplesPerSec = 48000;
		f.wBitsPerSample = 16;
		f.nBlockAlign = 4;
		f.nAvgBytesPerSec = 48000 * 4;
		return waveOutOpen(&h, WAVE_MAPPER, &f, 0, 0, CALLBACK_NULL) == MMSYSERR_NOERROR;
	}
	void write(const QByteArray &d)
	{
		if (!h || d.isEmpty())
			return;
		reap();
		auto *b = new Block;
		b->data = d;
		b->hdr.lpData = b->data.data();
		b->hdr.dwBufferLength = static_cast<DWORD>(b->data.size());
		waveOutPrepareHeader(h, &b->hdr, sizeof(WAVEHDR));
		waveOutWrite(h, &b->hdr, sizeof(WAVEHDR));
		blocks.append(b);
	}
	void stop()
	{
		if (!h)
			return;
		waveOutReset(h);
		for (Block *b : blocks) {
			waveOutUnprepareHeader(h, &b->hdr, sizeof(WAVEHDR));
			delete b;
		}
		blocks.clear();
		waveOutClose(h);
		h = nullptr;
	}

private:
	struct Block {
		WAVEHDR hdr{};
		QByteArray data;
	};
	void reap()
	{
		while (!blocks.isEmpty() && (blocks.first()->hdr.dwFlags & WHDR_DONE)) {
			Block *b = blocks.takeFirst();
			waveOutUnprepareHeader(h, &b->hdr, sizeof(WAVEHDR));
			delete b;
		}
	}
	HWAVEOUT h = nullptr;
	QList<Block *> blocks;
};
#else
/* no sound on other systems: the picture still plays */
class WaveSink {
public:
	bool start() { return false; }
	void write(const QByteArray &) {}
	void stop() {}
};
#endif

namespace {

/* the app's colours, dark or light (Kit::applyTheme sets them) */
const QColor &kGround = Kit::edGround, &kSunken = Kit::field, &kSurface = Kit::surface, &kControl = Kit::control,
	     &kLine = Kit::line, &kText = Kit::text, &kMuted = Kit::muted, &kBlue = Kit::blue, &kKeptBar = Kit::kept,
	     &kWave = Kit::wave, &kPanel = Kit::edBand, &kRec = Kit::rec, &kRecTint = Kit::redBg;

/* {name} is one of the colours above, filled in by editorStyle() */
const char *kStyle = R"(
QDialog#clipEditor { background: {edDialog}; }
QFrame#rightPanel { background: {edPanel}; border-left: 1px solid {divider}; }
QLabel[muted="true"] { color: {muted}; }
QLineEdit#time { font-size: 15px; font-weight: 700; border: none; background: transparent; padding: 4px 0;
	color: {text}; }
QLineEdit#time:focus { border-bottom: 2px solid {blue}; }
QLineEdit#title { font-size: 13px; font-weight: 700; border: none; background: transparent; padding: 2px 2px; }
QLineEdit#title:focus { border-bottom: 2px solid {blue}; }
QPushButton[chip="true"] { border-radius: 16px; padding: 0 12px; }
QPushButton[warn="true"] { background: {redBg}; color: {onRedBg}; }
QPushButton[round="true"] { border-radius: 18px; min-width: 36px; max-width: 36px; min-height: 36px;
	max-height: 36px; padding: 0; }
QPushButton[k="p"][splitL="true"] { min-height: 44px; max-height: 44px; font-size: 15px;
	border-radius: 22px; border-top-right-radius: 6px; border-bottom-right-radius: 6px; }
QPushButton[k="p"][splitR="true"] { min-height: 44px; max-height: 44px; min-width: 44px; max-width: 44px;
	padding: 0; border-radius: 22px; border-top-left-radius: 6px; border-bottom-left-radius: 6px; }
QPushButton[k="link"] { background: transparent; color: {blue}; padding: 0 4px; min-height: 22px;
	max-height: 22px; font-size: 13px; font-weight: 700; }
QPushButton[k="link"]:hover { text-decoration: underline; }
)";

QLabel *muted(const QString &text, QWidget *parent)
{
	auto *l = new QLabel(text, parent);
	l->setProperty("muted", true);
	return l;
}

/* "36:52", "1:02:03" */
QString shortLen(qint64 ms)
{
	const qint64 t = (ms + 500) / 1000;
	if (t >= 3600)
		return QStringLiteral("%1:%2:%3")
			.arg(t / 3600)
			.arg(t / 60 % 60, 2, 10, QChar('0'))
			.arg(t % 60, 2, 10, QChar('0'));
	return QStringLiteral("%1:%2").arg(t / 60).arg(t % 60, 2, 10, QChar('0'));
}

/* a time with its milliseconds only when they matter */
QString shortTime(qint64 ms, bool fine)
{
	const QString s = hmsMs(ms);
	return fine ? s.mid(3) : s.left(8);
}

QString seconds(qint64 ms)
{
	return QString::number(double(ms) / 1000.0, 'f', 3);
}

} // namespace

/* ---- the picture ---- */

PictureView::PictureView(QWidget *parent) : QWidget(parent)
{
	setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Expanding);
	setMinimumSize(320, 180);
}

void PictureView::setImage(const QImage &img)
{
	image = img;
	note.clear();
	update();
}

void PictureView::setNote(const QString &n)
{
	note = n;
	update();
}

void PictureView::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	QPainterPath clip;
	clip.addRoundedRect(QRectF(rect()), 14, 14);
	p.setClipPath(clip);
	p.fillRect(rect(), Qt::black);
	if (!image.isNull()) {
		const QSize s = image.size().scaled(size(), Qt::KeepAspectRatio);
		const QRect r(QPoint((width() - s.width()) / 2, (height() - s.height()) / 2), s);
		p.setRenderHint(QPainter::SmoothPixmapTransform);
		p.drawImage(r, image);
	}
	if (!note.isEmpty()) {
		p.setPen(kMuted);
		p.drawText(rect(), Qt::AlignCenter | Qt::TextWordWrap, note);
	}
}

/* ---- the timeline ---- */

TimelineView::TimelineView(QWidget *parent) : QWidget(parent)
{
	setMouseTracking(true);
	setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Fixed);
	setFixedHeight(118);
	setFocusPolicy(Qt::NoFocus);
}

void TimelineView::setLimits(qint64 a, qint64 b)
{
	limitA = a;
	limitB = std::max(a + 1000, b);
	if (viewA < limitA || viewB > limitB || viewB - viewA < 500)
		showWhole();
	update();
}

void TimelineView::showWhole()
{
	const qint64 len = edit.to - edit.from;
	const qint64 span = std::min(limitB - limitA, std::max<qint64>(4000, len + len / 3 + 4000));
	const qint64 centre = (edit.from + edit.to) / 2;
	viewA = std::clamp(centre - span / 2, limitA, limitB - span);
	viewB = viewA + span;
	update();
}

void TimelineView::zoom(double factor)
{
	/* the clip stays in the middle as it zooms */
	const qint64 span =
		std::clamp<qint64>(static_cast<qint64>(double(viewB - viewA) * factor), 1500, limitB - limitA);
	const qint64 centre = (edit.from + edit.to) / 2;
	viewA = std::clamp(centre - span / 2, limitA, limitB - span);
	viewB = viewA + span;
	update();
}

QRectF TimelineView::waveRect() const
{
	return QRectF(rect()).adjusted(0, 4, 0, -30);
}

double TimelineView::xOf(qint64 ms) const
{
	const QRectF r = waveRect();
	return r.left() + double(ms - viewA) / double(std::max<qint64>(1, viewB - viewA)) * r.width();
}

qint64 TimelineView::msAt(double x) const
{
	const QRectF r = waveRect();
	return viewA + static_cast<qint64>((x - r.left()) / r.width() * double(viewB - viewA));
}

void TimelineView::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	const QRectF r = waveRect();
	QPainterPath box;
	box.addRoundedRect(r, 12, 12);
	p.fillPath(box, kSunken);
	p.save();
	p.setClipPath(box);

	/* the kept part, and the cut-outs hatched */
	const double x0 = xOf(edit.from), x1 = xOf(edit.to);
	p.fillRect(QRectF(x0, r.top(), x1 - x0, r.height()), kPanel);
	for (const auto &s : edit.skips) {
		const QRectF cut(xOf(s.first), r.top(), xOf(s.second) - xOf(s.first), r.height());
		p.fillRect(cut, kRecTint);
		QColor hatch = kRec;
		hatch.setAlpha(70);
		p.fillRect(cut, QBrush(hatch, Qt::BDiagPattern));
	}

	/* the sound */
	const double mid = r.center().y(), half = r.height() / 2 - 8;
	p.setPen(Qt::NoPen);
	if (outline) {
		for (double x = r.left(); x < r.right(); x += 3) {
			const qint64 a = msAt(x), b = msAt(x + 3);
			if (b < outline->startMs || a > outline->endMs())
				continue;
			const double level = std::sqrt(double(outline->peak(a, b)));
			const double h = std::max(1.0, level * half);
			const qint64 m = (a + b) / 2;
			QColor c = kWave;
			if (m >= edit.from && m <= edit.to)
				c = edit.skipAt(m) >= 0 ? Kit::skipBar : kKeptBar;
			p.setBrush(c);
			p.drawRoundedRect(QRectF(x, mid - h, 2, h * 2), 1, 1);
		}
	}
	p.setPen(QPen(Kit::wash(18), 1));
	p.drawLine(QPointF(r.left(), mid), QPointF(r.right(), mid));

	/* where a cut-out begins, while one is being made */
	if (cutFrom >= 0) {
		p.setPen(QPen(kRec, 1.5, Qt::DashLine));
		p.drawLine(QPointF(xOf(cutFrom), r.top()), QPointF(xOf(cutFrom), r.bottom()));
		const double a = std::min(xOf(cutFrom), xOf(playhead)), b = std::max(xOf(cutFrom), xOf(playhead));
		QColor t = kRec;
		t.setAlpha(40);
		p.fillRect(QRectF(a, r.top(), b - a, r.height()), t);
	}

	/* the start and end handles */
	for (const double x : {x0, x1}) {
		p.setPen(QPen(kBlue, 2));
		p.drawLine(QPointF(x, r.top()), QPointF(x, r.bottom()));
		p.setPen(Qt::NoPen);
		p.setBrush(kBlue);
		p.drawRoundedRect(QRectF(x - 5, mid - 16, 10, 32), 5, 5);
		p.setBrush(Kit::onBlue);
		for (int i = -1; i <= 1; i++)
			p.drawRect(QRectF(x - 2, mid + i * 5 - 0.5, 4, 1));
	}
	p.restore();

	/* the playhead */
	const double px = xOf(playhead);
	if (px >= r.left() - 1 && px <= r.right() + 1) {
		p.setPen(QPen(kText, 2));
		p.drawLine(QPointF(px, r.top()), QPointF(px, r.bottom()));
		QPainterPath tri;
		tri.moveTo(px - 6, r.top());
		tri.lineTo(px + 6, r.top());
		tri.lineTo(px, r.top() + 8);
		tri.closeSubpath();
		p.fillPath(tri, kText);
	}

	/* time marks under it */
	static const qint64 steps[] = {100,   200,   500,    1000,   2000,   5000,   10000,   15000,
				       30000, 60000, 120000, 300000, 600000, 900000, 1800000, 3600000};
	const double perMs = r.width() / double(std::max<qint64>(1, viewB - viewA));
	qint64 step = steps[15];
	for (qint64 s : steps)
		if (double(s) * perMs >= 96) {
			step = s;
			break;
		}
	const qint64 minor = step / 5;
	QFont f = font();
	f.setPointSizeF(8.5);
	p.setFont(f);
	for (qint64 t = (viewA / minor) * minor; t <= viewB; t += minor) {
		const double x = xOf(t);
		if (x < r.left() || x > r.right())
			continue;
		const bool major = t % step == 0;
		p.setPen(QPen(major ? kMuted : kLine, 1));
		p.drawLine(QPointF(x, r.bottom() + 3), QPointF(x, r.bottom() + (major ? 10 : 6)));
		if (major) {
			const QString label = shortTime(t, step < 1000);
			const QRectF tr(x - 50, r.bottom() + 11, 100, 16);
			if (tr.left() > r.left() - 20 && tr.right() < r.right() + 20)
				p.drawText(tr, Qt::AlignHCenter | Qt::AlignTop, label);
		}
	}
}

void TimelineView::mousePressEvent(QMouseEvent *e)
{
	const double x = e->position().x();
	if (std::abs(x - xOf(edit.from)) <= 9)
		drag = Drag::Start;
	else if (std::abs(x - xOf(edit.to)) <= 9)
		drag = Drag::End;
	else {
		drag = Drag::Playhead;
		emit seek(std::clamp(msAt(x), limitA, limitB));
	}
}

void TimelineView::mouseMoveEvent(QMouseEvent *e)
{
	const double x = e->position().x();
	if (drag == Drag::None) {
		const bool onHandle = std::abs(x - xOf(edit.from)) <= 9 || std::abs(x - xOf(edit.to)) <= 9;
		setCursor(onHandle ? Qt::SizeHorCursor : Qt::ArrowCursor);
		return;
	}
	qint64 ms = std::clamp(msAt(x), limitA, limitB);
	if (drag == Drag::Playhead) {
		emit seek(ms);
		return;
	}
	/* a handle lands on a pause close by, unless Alt is held */
	if (outline && !(e->modifiers() & Qt::AltModifier))
		ms = outline->snap(
			ms, static_cast<qint64>(12.0 / std::max(1e-6, waveRect().width() / double(viewB - viewA))));
	if (drag == Drag::Start)
		edit.from = std::min(ms, edit.to - 1000);
	else
		edit.to = std::max(ms, edit.from + 1000);
	update();
	emit edgesMoved(edit.from, edit.to, false);
}

void TimelineView::mouseReleaseEvent(QMouseEvent *)
{
	if (drag == Drag::Start || drag == Drag::End)
		emit edgesMoved(edit.from, edit.to, true);
	drag = Drag::None;
}

void TimelineView::wheelEvent(QWheelEvent *e)
{
	const int d = e->angleDelta().y() ? e->angleDelta().y() : e->angleDelta().x();
	if (e->modifiers() & Qt::ShiftModifier) {
		/* Shift and the wheel move along */
		const qint64 span = viewB - viewA;
		viewA = std::clamp(viewA - span * d / 1200, limitA, limitB - span);
		viewB = viewA + span;
		update();
	} else {
		zoom(std::pow(1.25, -double(d) / 120.0));
	}
	e->accept();
}

/* ---- the editor ---- */

ClipEditor::ClipEditor(CutterEngine *eng, const QString &f, const QString &rec, const QJsonObject &c, QWidget *parent)
	: QDialog(parent),
	  engine(eng),
	  file(f),
	  recording(rec),
	  clip(c)
{
	setObjectName("clipEditor");
	setStyleSheet(Kit::sheet(kStyle));
	setAttribute(Qt::WA_DeleteOnClose);
	resize(1100, 860);
	original = ClipEdit::fromJson(clip);
	history.reset(original);
	playhead = original.from;
	sink = std::make_unique<WaveSink>();

	/* as the mock-up: the picture, play and the sound on the left; the times, the tools and
	 * saving on the right; the way back to Services along the top */
	auto *outer = new QHBoxLayout(this);
	outer->setContentsMargins(0, 0, 0, 0);
	outer->setSpacing(0);
	auto *left = new QVBoxLayout;
	left->setContentsMargins(20, 14, 20, 16);
	left->setSpacing(12);
	outer->addLayout(left, 1);

	/* ← Services › Sunday 20 December › Clip 2 · its name */
	auto *crumbs = new QHBoxLayout;
	crumbs->setSpacing(2);
	auto *backArrow = Kit::button(QString(), "crumb", this);
	backArrow->setIcon(Kit::icon("back", Kit::text2, 20));
	backArrow->setIconSize(QSize(20, 20));
	backArrow->setToolTip(tr("Back without saving (Esc)"));
	crumbA = Kit::button(tr("Services"), "crumb", this);
	crumbB = Kit::button(file, "crumb", this);
	auto chev = [this] {
		return Kit::glyphLabel("chev", Kit::text2, 18, this);
	};
	auto *number = Kit::label(tr("Clip %1 ·").arg(clip.value("n").toInt()), "b", this);
	number->setStyleSheet("font-size: 13px; font-weight: 700; padding-left: 4px;");
	titleEdit = new QLineEdit(original.title, this);
	titleEdit->setObjectName("title");
	titleEdit->setPlaceholderText(tr("Name this clip"));
	titleEdit->setMaxLength(120);
	titleEdit->setToolTip(tr("The clip's name: click to change it"));
	crumbs->addWidget(backArrow);
	crumbs->addWidget(crumbA);
	crumbs->addWidget(chev());
	crumbs->addWidget(crumbB);
	crumbs->addWidget(chev());
	crumbs->addWidget(number);
	crumbs->addWidget(titleEdit, 1);
	left->addLayout(crumbs);
	for (QPushButton *b : {backArrow, crumbA, crumbB})
		connect(b, &QPushButton::clicked, this, &ClipEditor::reject);

	picture = new PictureView(this);
	picture->setNote(tr("Loading the picture…"));
	left->addWidget(picture, 1);

	/* play and step */
	auto *transport = new QHBoxLayout;
	transport->setSpacing(8);
	auto *back = Kit::button(QString(), "", this);
	back->setProperty("round", true);
	back->setIcon(Kit::icon("play", Kit::onSec, 20).pixmap(20, 20).transformed(QTransform().scale(-1, 1)));
	back->setToolTip(tr("One frame back (←). Shift+← for a second."));
	playButton = Kit::button(tr("Play"), "p", this, "play");
	playButton->setMinimumWidth(72);
	auto *fwd = Kit::button(QString(), "", this);
	fwd->setProperty("round", true);
	fwd->setIcon(Kit::icon("play", Kit::onSec, 20));
	fwd->setToolTip(tr("One frame on (→). Shift+→ for a second."));
	timeLabel = Kit::label(QString(), "", this);
	timeLabel->setStyleSheet(QString("font-size: 13px; color: %1;").arg(Kit::text2.name()));
	keptLabel = muted(QString(), this);
	keptLabel->hide();
	auto *zoomOut = Kit::button(QString(), "", this);
	auto *zoomIn = Kit::button(QString(), "", this);
	zoomOut->hide(); /* the wheel zooms the sound */
	zoomIn->hide();
	transport->addWidget(back);
	transport->addWidget(playButton);
	transport->addWidget(fwd);
	transport->addStretch(1);
	transport->addWidget(timeLabel);
	left->addLayout(transport);

	timeline = new TimelineView(this);
	timeline->setOutline(&outline);
	timeline->setEdit(original);
	timeline->setToolTip(tr("Drag the blue edges to move the start and end · the wheel shows more or less"));
	left->addWidget(timeline);

	/* the right panel */
	auto *panel = new QFrame(this);
	panel->setObjectName("rightPanel");
	panel->setFixedWidth(280);
	auto *rv = new QVBoxLayout(panel);
	rv->setContentsMargins(16, 14, 16, 16);
	rv->setSpacing(4);
	outer->addWidget(panel);
	auto timeRow = [&](const QString &caption, QLineEdit *&edit) {
		auto *h = new QHBoxLayout;
		h->addWidget(Kit::label(caption, "", panel));
		edit = new QLineEdit(panel);
		edit->setObjectName("time");
		edit->setAlignment(Qt::AlignRight | Qt::AlignVCenter);
		edit->setToolTip(tr("Type a time, like 01:02:03.500"));
		h->addWidget(edit, 1);
		rv->addLayout(h);
	};
	timeRow(tr("Start"), startEdit);
	timeRow(tr("End"), endEdit);
	timeRow(tr("Length"), lengthEdit);
	lengthEdit->setReadOnly(true);
	lengthEdit->setFocusPolicy(Qt::NoFocus);
	lengthEdit->setToolTip(tr("How long the video plays, and how much is cut out"));
	rv->addSpacing(10);

	/* tools, two to a row */
	auto *startHere = Kit::button(tr("Start here · I"), "", panel);
	startHere->setToolTip(tr("The clip starts at the playhead (I)"));
	auto *endHere = Kit::button(tr("End here · O"), "", panel);
	endHere->setToolTip(tr("The clip ends at the playhead (O)"));
	cutButton = Kit::button(tr("Cut out · X"), "", panel);
	cutButton->setToolTip(tr("Marks where a part to leave out begins; then move on and press To here (X)"));
	auto *tighten = Kit::button(tr("Tighten"), "", panel);
	tighten->setToolTip(tr("Trims the quiet at the start and the end"));
	backButton = Kit::button(tr("Bring back"), "", panel);
	backButton->setToolTip(tr("Puts back the cut-out under the playhead"));
	for (QPushButton *b : {startHere, endHere, cutButton, tighten, backButton})
		b->setProperty("chip", true);
	auto *r1 = new QHBoxLayout;
	r1->setSpacing(8);
	r1->addWidget(startHere);
	r1->addWidget(endHere);
	r1->addStretch(1);
	auto *r2 = new QHBoxLayout;
	r2->setSpacing(8);
	r2->addWidget(cutButton);
	r2->addWidget(tighten);
	r2->addWidget(backButton);
	r2->addStretch(1);
	rv->addLayout(r1);
	rv->addSpacing(4);
	rv->addLayout(r2);
	rv->addSpacing(10);

	/* pauses worth cutting out: "3 silences over 1.5 s inside · Show me" */
	auto *sf = new QWidget(panel);
	silenceRow = sf;
	auto *sl = new QVBoxLayout(sf);
	sl->setContentsMargins(0, 0, 0, 0);
	sl->setSpacing(2);
	silenceLabel = Kit::label(QString(), "", sf);
	silenceLabel->setWordWrap(true);
	silenceLabel->setTextFormat(Qt::RichText);
	silenceLabel->setStyleSheet(QString("font-size: 13px; color: %1;").arg(Kit::text2.name()));
	auto *links = new QHBoxLayout;
	links->setSpacing(4);
	auto *goThere = Kit::button(tr("Show me"), "link", sf);
	auto *nextOne = Kit::button(tr("Next"), "link", sf);
	auto *cutSilence = Kit::button(tr("Cut it out"), "link", sf);
	links->addWidget(goThere);
	links->addWidget(nextOne);
	links->addWidget(cutSilence);
	links->addStretch(1);
	sl->addWidget(silenceLabel);
	sl->addLayout(links);
	sf->hide();
	rv->addWidget(sf);
	note = Kit::label(QString(), "sub13", panel);
	note->setWordWrap(true);
	rv->addWidget(note);
	rv->addStretch(1);

	/* undo, and the split save button */
	auto *foot = new QHBoxLayout;
	foot->setSpacing(8);
	undoButton = Kit::button(tr("Undo"), "o", panel);
	redoButton = Kit::button(tr("Redo"), "o", panel);
	resetButton = Kit::button(tr("Reset"), "o", panel);
	resetButton->setToolTip(tr("Back to the clip as the booth list had it"));
	foot->addWidget(undoButton);
	foot->addWidget(redoButton);
	foot->addWidget(resetButton);
	foot->addStretch(1);
	rv->addLayout(foot);
	rv->addSpacing(10);
	auto *split = new QHBoxLayout;
	split->setSpacing(2);
	makeButton = Kit::button(tr("Save and extract video"), "p", panel);
	makeButton->setProperty("splitL", true);
	auto *more = Kit::button(QString(), "p", panel);
	more->setProperty("splitR", true);
	more->setIcon(Kit::icon("expand", Kit::onBlue, 22));
	more->setIconSize(QSize(22, 22));
	more->setToolTip(tr("Save only, or leave without saving"));
	split->addWidget(makeButton, 1);
	split->addWidget(more);
	rv->addLayout(split);
	/* the menu's two choices, as buttons the keys can press too */
	saveButton = new QPushButton(this);
	saveButton->hide();
	auto *cancel = new QPushButton(this);
	cancel->hide();
	connect(more, &QPushButton::clicked, this, [this, more, cancel] {
		QMenu m(this);
		auto *only = m.addAction(tr("Save only · Ctrl+S"), saveButton, &QPushButton::click);
		only->setEnabled(saveButton->isEnabled());
		m.addAction(tr("Cancel · Esc"), cancel, &QPushButton::click);
		m.exec(more->mapToGlobal(QPoint(more->width() - m.sizeHint().width(), -m.sizeHint().height() - 4)));
	});

	/* what it all does */
	connect(back, &QPushButton::clicked, this, [this] { step(-1); });
	connect(fwd, &QPushButton::clicked, this, [this] { step(1); });
	connect(playButton, &QPushButton::clicked, this, &ClipEditor::play);
	connect(zoomIn, &QPushButton::clicked, this, [this] { timeline->zoom(1 / 1.6); });
	connect(zoomOut, &QPushButton::clicked, this, [this] { timeline->zoom(1.6); });
	connect(timeline, &TimelineView::seek, this, [this](qint64 ms) { seek(ms); });
	connect(timeline, &TimelineView::edgesMoved, this, [this](qint64 from, qint64 to, bool done) {
		if (!done) {
			startEdit->setText(hmsMs(from));
			endEdit->setText(hmsMs(to));
			lengthEdit->setText(hmsMs(to - from));
			/* the picture follows the handle being dragged */
			showFrame(from != history.current().from ? from : to);
			return;
		}
		ClipEdit e = history.current();
		e.from = from;
		e.to = to;
		apply(e);
	});
	auto typed = [this](QLineEdit *which) {
		const qint64 ms = parseHms(which->text());
		ClipEdit e = history.current();
		if (ms >= 0) {
			if (which == startEdit)
				e.from = ms;
			else if (which == endEdit)
				e.to = ms;
			else
				e.to = e.from + ms;
		}
		if (ms < 0 || e.to - e.from < 1000 || (duration > 0 && e.to > duration)) {
			note->setText(ms < 0 ? tr("Type a time like 01:02:03.500")
					     : tr("That leaves less than a second"));
			refresh();
			return;
		}
		apply(e);
		seek(which == endEdit ? e.to : e.from);
	};
	for (QLineEdit *le : {startEdit, lengthEdit, endEdit})
		connect(le, &QLineEdit::editingFinished, this, [typed, le] {
			if (le->isModified()) {
				le->setModified(false);
				typed(le);
			}
		});
	connect(titleEdit, &QLineEdit::editingFinished, this, [this] {
		ClipEdit e = history.current();
		e.title = titleEdit->text().trimmed();
		apply(e);
	});
	connect(startHere, &QPushButton::clicked, this, [this] {
		ClipEdit e = history.current();
		if (playhead > e.to - 1000) {
			note->setText(tr("The start must be before the end"));
			return;
		}
		e.from = playhead;
		apply(e);
	});
	connect(endHere, &QPushButton::clicked, this, [this] {
		ClipEdit e = history.current();
		if (playhead < e.from + 1000) {
			note->setText(tr("The end must be after the start"));
			return;
		}
		e.to = playhead;
		apply(e);
	});
	connect(cutButton, &QPushButton::clicked, this, [this] {
		if (cutFrom < 0) {
			if (playhead < history.current().from || playhead > history.current().to) {
				note->setText(tr("Move the playhead inside the clip first"));
				return;
			}
			cutFrom = playhead;
			note->setText(tr("Cutting from %1 · move on, then press To here").arg(hmsMs(cutFrom)));
		} else {
			ClipEdit e = history.current();
			if (e.cutOut(cutFrom, playhead)) {
				note->setText(tr("Cut out %1 s").arg(seconds(std::abs(playhead - cutFrom))));
				apply(e);
			} else {
				note->setText(tr("Nothing to cut there"));
			}
			cutFrom = -1;
		}
		timeline->setCutFrom(cutFrom);
		refresh();
	});
	connect(backButton, &QPushButton::clicked, this, [this] {
		ClipEdit e = history.current();
		if (e.bringBack(playhead))
			apply(e);
	});
	connect(tighten, &QPushButton::clicked, this, [this] {
		const ClipEdit e = outline.tighten(history.current());
		if (e == history.current())
			note->setText(tr("Already tight"));
		else {
			note->setText(tr("Trimmed %1 s of quiet").arg(seconds(history.current().kept() - e.kept())));
			apply(e);
			seek(e.from);
		}
	});
	connect(cutSilence, &QPushButton::clicked, this, [this] {
		if (silenceIndex >= silenceList.size())
			return;
		const auto s = silenceList[silenceIndex];
		ClipEdit e = history.current();
		if (e.cutOut(s.first, s.second))
			apply(e);
	});
	connect(nextOne, &QPushButton::clicked, this, [this] { nextSilence(false); });
	connect(goThere, &QPushButton::clicked, this, [this] {
		if (silenceIndex < silenceList.size())
			seek(std::max<qint64>(0, silenceList[silenceIndex].first - 1500));
	});
	connect(undoButton, &QPushButton::clicked, this, [this] { apply(history.undo(), false); });
	connect(redoButton, &QPushButton::clicked, this, [this] { apply(history.redo(), false); });
	connect(resetButton, &QPushButton::clicked, this, [this] {
		apply(original);
		titleEdit->setText(original.title);
	});
	connect(cancel, &QPushButton::clicked, this, &ClipEditor::reject);
	connect(saveButton, &QPushButton::clicked, this, [this] {
		if (save(false))
			accept();
	});
	connect(makeButton, &QPushButton::clicked, this, [this] {
		if (save(true))
			accept();
	});

	/* keys */
	auto key = [this](const QKeySequence &k, std::function<void()> fn) {
		auto *s = new QShortcut(k, this);
		connect(s, &QShortcut::activated, this, fn);
	};
	key(Qt::Key_Space, [this] { play(); });
	key(Qt::Key_Left, [this] { step(-1); });
	key(Qt::Key_Right, [this] { step(1); });
	key(Qt::SHIFT | Qt::Key_Left, [this] { seek(playhead - 1000); });
	key(Qt::SHIFT | Qt::Key_Right, [this] { seek(playhead + 1000); });
	key(Qt::Key_I, [startHere] { startHere->click(); });
	key(Qt::Key_O, [endHere] { endHere->click(); });
	key(Qt::Key_X, [this] { cutButton->click(); });
	key(QKeySequence::Undo, [this] { undoButton->click(); });
	key(QKeySequence::Redo, [this] { redoButton->click(); });
	key(Qt::CTRL | Qt::Key_Y, [this] { redoButton->click(); });
	key(QKeySequence::Save, [this] { saveButton->click(); });

	playTimer.setInterval(30);
	connect(&playTimer, &QTimer::timeout, this, &ClipEditor::tickPlay);

	probe();
	const qint64 len = original.to - original.from;
	const qint64 pad = std::max<qint64>(20000, len / 6);
	loadOutline(std::max<qint64>(0, original.from - pad),
		    duration > 0 ? std::min(duration, original.to + pad) : original.to + pad);
	seek(original.from);
	refresh();
	setWindowTitle(tr("Edit clip %1").arg(clip.value("n").toInt()));
}

ClipEditor::~ClipEditor()
{
	stopPlaying();
	for (QProcess *p : {grabber.data(), wave.data()})
		if (p) {
			p->disconnect(this);
			p->kill();
			p->waitForFinished(1000);
		}
}

void ClipEditor::probe()
{
	QProcess p;
	p.start(engine->ffprobe, {"-v", "error", "-select_streams", "v:0", "-show_entries",
				  "stream=width,height,avg_frame_rate:format=duration", "-of", "json", recording});
	if (!p.waitForFinished(10000)) {
		p.kill();
		return;
	}
	const QJsonObject o = QJsonDocument::fromJson(p.readAllStandardOutput()).object();
	duration = static_cast<qint64>(o.value("format").toObject().value("duration").toString().toDouble() * 1000.0);
	const QJsonObject s = o.value("streams").toArray().at(0).toObject();
	srcW = std::max(16, s.value("width").toInt(1920));
	srcH = std::max(16, s.value("height").toInt(1080));
	const QStringList rate = s.value("avg_frame_rate").toString().split('/');
	if (rate.size() == 2 && rate[1].toDouble() > 0) {
		const double r = rate[0].toDouble() / rate[1].toDouble();
		if (r >= 5 && r <= 240)
			fps = r;
	}
	playH = std::max(2, static_cast<int>(std::lround(double(playW) * srcH / srcW / 2.0)) * 2);
}

void ClipEditor::loadOutline(qint64 a, qint64 b)
{
	if (wave) {
		wave->disconnect(this);
		wave->kill();
		wave->deleteLater();
	}
	loadA = a;
	loadB = b;
	outline.startMs = a;
	outline.peaks.clear();
	carry = 0;
	carryPeak = 0;
	timeline->setLimits(a, b);
	wave = new QProcess(this);
	connect(wave, &QProcess::readyReadStandardOutput, this, [this] {
		const QByteArray d = wave->read(wave->bytesAvailable() & ~qint64(1));
		outline.addPcm(d, 8000, &carry, &carryPeak);
		timeline->update();
	});
	connect(wave, &QProcess::finished, this, [this] {
		refresh();
		nextSilence(true);
	});
	wave->start(engine->ffmpeg, {"-hide_banner", "-loglevel", "error", "-ss", seconds(a), "-t", seconds(b - a),
				     "-i", recording, "-vn", "-ac", "1", "-ar", "8000", "-f", "s16le", "-"});
}

void ClipEditor::showFrame(qint64 ms)
{
	const qint64 key = std::llround(double(ms) * fps / 1000.0);
	if (frames.contains(key)) {
		picture->setImage(frames.value(key));
		return;
	}
	wanted = ms;
	if (!grabber)
		grabNext();
}

void ClipEditor::grabNext()
{
	if (wanted < 0)
		return;
	grabbing = wanted;
	wanted = -1;
	grabber = new QProcess(this);
	connect(grabber, &QProcess::finished, this, [this](int code) {
		QProcess *p = grabber;
		grabber = nullptr;
		const QImage img = QImage::fromData(p->readAllStandardOutput(), "BMP");
		p->deleteLater();
		const qint64 key = std::llround(double(grabbing) * fps / 1000.0);
		if (code == 0 && !img.isNull()) {
			frames.insert(key, img);
			frameOrder.append(key);
			while (frameOrder.size() > 150)
				frames.remove(frameOrder.takeFirst());
			if (!playing() && key == std::llround(double(playhead) * fps / 1000.0))
				picture->setImage(img);
		} else if (frames.isEmpty()) {
			picture->setNote(tr("No picture: FFmpeg couldn't read %1").arg(recording));
		}
		if (!playing())
			grabNext();
	});
	grabber->start(engine->ffmpeg,
		       {"-hide_banner", "-loglevel", "error", "-ss", seconds(grabbing), "-i", recording, "-frames:v",
			"1", "-vf", "scale='min(1280,iw)':-2", "-c:v", "bmp", "-f", "image2pipe", "-"});
}

void ClipEditor::seek(qint64 ms, bool showPicture)
{
	ms = std::max<qint64>(0, duration > 0 ? std::min(ms, duration) : ms);
	playhead = ms;
	if (playing())
		playFrom(ms);
	else if (showPicture)
		showFrame(ms);
	timeline->setPlayhead(ms);
	timeLabel->setText(hmsMs(ms));
	backButton->setEnabled(history.current().skipAt(ms) >= 0);
}

void ClipEditor::step(int n)
{
	if (playing())
		stopPlaying();
	const qint64 frame = std::llround(double(playhead) * fps / 1000.0) + n;
	seek(std::llround(double(frame) * 1000.0 / fps));
}

void ClipEditor::apply(const ClipEdit &in, bool record)
{
	ClipEdit e = in;
	e.from = std::max<qint64>(0, e.from);
	if (duration > 0)
		e.to = std::min(e.to, duration);
	if (e.to - e.from < 1000)
		return;
	e.tidy();
	if (record)
		history.push(e);
	timeline->setEdit(history.current());
	/* typed or set beyond the outline: load more of it */
	const ClipEdit &cur = history.current();
	/* near the edge of the read sound: read more, so the handle can go further */
	if ((cur.from < loadA + 2000 && loadA > 0) || (cur.to > loadB - 2000 && (duration <= 0 || loadB < duration))) {
		const qint64 pad = 20000;
		loadOutline(std::max<qint64>(0, std::min(cur.from, loadA) - pad),
			    duration > 0 ? std::min(duration, std::max(cur.to, loadB) + pad)
					 : std::max(cur.to, loadB) + pad);
	}
	refresh();
}

void ClipEditor::refresh()
{
	const ClipEdit &e = history.current();
	if (!startEdit->hasFocus())
		startEdit->setText(hmsMs(e.from));
	if (!endEdit->hasFocus())
		endEdit->setText(hmsMs(e.to));
	if (!lengthEdit->hasFocus())
		lengthEdit->setText(
			e.skips.isEmpty()
				? shortLen(e.kept())
				: tr("%1 (cut-out %2)").arg(shortLen(e.kept()), shortLen(e.to - e.from - e.kept())));
	if (!titleEdit->hasFocus() && titleEdit->text().trimmed() != e.title)
		titleEdit->setText(e.title);
	QString kept = tr("Plays %1").arg(hmsMs(e.kept()));
	if (!e.skips.isEmpty())
		kept += " · " + (e.skips.size() == 1 ? tr("1 cut-out") : tr("%1 cut-outs").arg(e.skips.size()));
	keptLabel->setText(kept);
	undoButton->setEnabled(history.canUndo());
	redoButton->setEnabled(history.canRedo());
	resetButton->setEnabled(e != original);
	saveButton->setEnabled(e != original);
	backButton->setVisible(e.skipAt(playhead) >= 0);
	cutButton->setText(cutFrom >= 0 ? tr("To here · X") : tr("Cut out · X"));
	cutButton->setProperty("warn", cutFrom >= 0);
	cutButton->style()->unpolish(cutButton);
	cutButton->style()->polish(cutButton);
	timeline->setEdit(e);

	/* pauses worth cutting out, once the sound is read */
	if (!wave || wave->state() == QProcess::NotRunning) {
		silenceList = outline.silences(e);
		if (silenceIndex >= silenceList.size())
			silenceIndex = 0;
	}
	if (silenceList.isEmpty()) {
		silenceRow->hide();
	} else {
		const auto s = silenceList[silenceIndex];
		const QString len = QString::number(double(s.second - s.first + 400) / 1000.0, 'f', 1);
		silenceLabel->setText(
			(silenceList.size() == 1 ? tr("1 silence over 1.5 s inside")
						 : tr("%1 silences over 1.5 s inside").arg(silenceList.size())) +
			"<br><span style='color:" + Kit::muted.name() + "'>" +
			tr("Now: %1 s at %2").arg(len, hmsMs(s.first).left(8)).toHtmlEscaped() + "</span>");
		silenceRow->show();
	}
}

void ClipEditor::nextSilence(bool fromStart)
{
	silenceIndex = fromStart ? 0 : silenceIndex + 1;
	refresh();
}

bool ClipEditor::save(bool makeVideo)
{
	stopPlaying();
	BoothLists booth; /* fresh: the plugin or a phone may have changed the list */
	booth.resolve = [this](const QString &) {
		return engine->locate(recording);
	};
	const QString id = clip.value("id").toString();
	QJsonObject now;
	for (const QJsonValue &v : booth.list(file).value("clips").toArray())
		if (v.toObject().value("id").toString() == id)
			now = v.toObject();
	if (now.isEmpty()) {
		QMessageBox::warning(this, tr("Clip not found"),
				     tr("This clip isn't on the booth list any more, so it can't be saved."));
		return false;
	}
	const BoothActor me{"clip-cutter", tr("Clip Cutter"), true};
	QJsonObject out;
	QString err;
	if (history.current() != original || ClipEdit::fromJson(now) != original)
		err = booth.suggest(file, me, history.current().applyTo(now), &out);
	if (err.isEmpty() && makeVideo)
		err = booth.request(file, me, id, "now", {}, &out);
	if (!err.isEmpty()) {
		QMessageBox::warning(this, tr("Couldn't save"),
				     err == "unknown_recording"
					     ? tr("The recording isn't where OBS saved it. Use Find recording… in the "
						  "waiting list.")
					     : tr("The booth list said: %1").arg(err));
		return false;
	}
	saved = true;
	engine->tick();
	return true;
}

void ClipEditor::setCrumbs(const QString &page, const QString &service)
{
	crumbA->setText(page);
	crumbB->setText(service);
}

void ClipEditor::reject()
{
	stopPlaying();
	if (!saved && history.current() != original) {
		const auto answer = QMessageBox::question(
			this, tr("Save your changes?"), tr("The clip's new times aren't saved yet."),
			QMessageBox::Save | QMessageBox::Discard | QMessageBox::Cancel, QMessageBox::Save);
		if (answer == QMessageBox::Cancel)
			return;
		if (answer == QMessageBox::Save && !save(false))
			return;
	}
	QDialog::reject();
}

void ClipEditor::keyPressEvent(QKeyEvent *e)
{
	/* Enter in a time box shouldn't close the editor */
	if (e->key() == Qt::Key_Return || e->key() == Qt::Key_Enter) {
		if (QWidget *w = focusWidget())
			w->clearFocus();
		return;
	}
	QDialog::keyPressEvent(e);
}

/* ---- playing ---- */

void ClipEditor::play()
{
	if (playing()) {
		stopPlaying();
		return;
	}
	const ClipEdit &e = history.current();
	qint64 from = playhead;
	if (from < e.from || from >= e.to - 100)
		from = e.from;
	playButton->setText(tr("Pause"));
	playTimer.start();
	playFrom(from);
}

void ClipEditor::playFrom(qint64 ms)
{
	/* a cut-out is skipped */
	const int s = history.current().skipAt(ms);
	if (s >= 0)
		ms = history.current().skips[s].second;
	for (QProcess *p : {video.data(), audio.data()})
		if (p) {
			p->disconnect(this);
			p->kill();
			p->deleteLater();
		}
	sink->stop();
	videoBuf.clear();
	playStart = ms;
	playhead = ms;
	clock.invalidate();
	video = new QProcess(this);
	connect(video, &QProcess::readyReadStandardOutput, this, &ClipEditor::onVideo);
	video->start(engine->ffmpeg,
		     {"-hide_banner", "-loglevel", "error", "-re", "-ss", seconds(ms), "-i", recording, "-an", "-vf",
		      QString("fps=25,scale=%1:%2").arg(playW).arg(playH), "-pix_fmt", "rgb24", "-f", "rawvideo", "-"});
	if (sink->start()) {
		audio = new QProcess(this);
		connect(audio, &QProcess::readyReadStandardOutput, this, &ClipEditor::onAudio);
		audio->start(engine->ffmpeg, {"-hide_banner", "-loglevel", "error", "-re", "-ss", seconds(ms), "-i",
					      recording, "-vn", "-ac", "2", "-ar", "48000", "-f", "s16le", "-"});
	} else {
		note->setText(tr("Sound plays on Windows only"));
	}
}

void ClipEditor::onVideo()
{
	videoBuf += video->readAllStandardOutput();
	const qsizetype size = qsizetype(playW) * playH * 3;
	if (videoBuf.size() < size)
		return;
	/* only the newest whole frame is shown */
	const qsizetype whole = videoBuf.size() / size;
	const QImage img(reinterpret_cast<const uchar *>(videoBuf.constData() + (whole - 1) * size), playW, playH,
			 playW * 3, QImage::Format_RGB888);
	picture->setImage(img.copy());
	videoBuf.remove(0, whole * size);
	if (!clock.isValid())
		clock.start();
}

void ClipEditor::onAudio()
{
	const QByteArray d = audio->read(audio->bytesAvailable() & ~qint64(3));
	sink->write(d);
}

void ClipEditor::tickPlay()
{
	if (!clock.isValid())
		return;
	const ClipEdit &e = history.current();
	const qint64 t = playStart + clock.elapsed();
	if (t >= e.to) {
		stopPlaying();
		seek(e.to);
		return;
	}
	if (e.skipAt(t) >= 0) {
		playFrom(t);
		return;
	}
	playhead = t;
	timeline->setPlayhead(t);
	timeLabel->setText(hmsMs(t));
}

void ClipEditor::stopPlaying()
{
	if (!playTimer.isActive() && !video)
		return;
	playTimer.stop();
	for (QProcess *p : {video.data(), audio.data()})
		if (p) {
			p->disconnect(this);
			p->kill();
			p->waitForFinished(500);
			p->deleteLater();
		}
	video = nullptr;
	audio = nullptr;
	if (sink)
		sink->stop();
	if (playButton)
		playButton->setText(tr("Play"));
	if (picture)
		showFrame(playhead);
}
