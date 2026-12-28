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
#include "peaks.hpp"
#include "cutter-engine.hpp"
#include "page-parts.hpp"
#include "booth-lists.hpp"
#include "ui-kit.hpp"

#include <QAccessible>
#include <QApplication>
#include <QBoxLayout>
#include <QDateTime>
#include <QDir>
#include <QFileDialog>
#include <QFileInfo>
#include <QFrame>
#include <QJsonArray>
#include <QJsonDocument>
#include <QKeyEvent>
#include <QLabel>
#include <QLineEdit>
#include <QMenu>
#include <QMessageBox>
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QPushButton>
#include <QScrollArea>
#include <QShortcut>
#include <QWheelEvent>

#include <algorithm>
#include <cmath>
#include <cstdlib>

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
		if (waveOutOpen(&h, WAVE_MAPPER, &f, 0, 0, CALLBACK_NULL) != MMSYSERR_NOERROR) {
			h = nullptr; /* no device: nothing to close later */
			return false;
		}
		return true;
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
		if (waveOutPrepareHeader(h, &b->hdr, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
			/* the device went (unplugged): nothing piles up, the sink closes */
			delete b;
			stop();
			return;
		}
		if (waveOutWrite(h, &b->hdr, sizeof(WAVEHDR)) != MMSYSERR_NOERROR) {
			waveOutUnprepareHeader(h, &b->hdr, sizeof(WAVEHDR));
			delete b;
			stop();
			return;
		}
		blocks.append(b);
	}
	bool isOpen() const { return h != nullptr; }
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
	bool isOpen() const { return false; }
};
#endif

namespace {
/* a read that ends this much before what was asked for came up short */
constexpr qint64 kShortMs = 500;

/* {name} is one of the Kit's colours, filled in by Kit::sheet() */
const char *kStyle = R"(
QDialog#clipEditor { background: {edDialog}; }
QFrame#panelCard { background: {edPanel}; border-radius: 16px; }
QScrollArea#panel, QScrollArea#panel QWidget#qt_scrollarea_viewport, QWidget#panelBody { background: transparent; }
QFrame#timeBox { background: transparent; border: 1px solid {line}; border-radius: 12px; }
QLabel#boxName { font-size: 13px; color: {text2}; }
QLineEdit#time { font-size: 17px; font-weight: 600; border: none; border-radius: 0; background: transparent;
	padding: 2px 0; color: {text}; }
QLineEdit#time:focus { border-bottom: 2px solid {blue}; }
QLineEdit#title { font-size: 17px; font-weight: 500; border: none; border-radius: 0; background: transparent;
	padding: 0 2px; color: {text}; }
QLineEdit#title:focus { border-bottom: 2px solid {blue}; }
QLabel#clipNumber { font-size: 17px; font-weight: 500; }
QLabel#place { font-size: 14px; color: {text}; }
QLabel#now { font-size: 20px; font-weight: 600; }
QLabel#kept { font-size: 30px; font-weight: 700; }
QLabel#where { font-size: 13px; color: {text2}; }
QLabel#status { font-size: 13px; color: {text2}; }
QLabel#head { font-size: 15px; font-weight: 600; }
QLabel#rowLen { font-size: 14px; font-weight: 600; }
QLabel#rowAt, QLabel#empty { font-size: 13px; color: {text2}; }
QPushButton[k="crumb"] { font-size: 12px; padding: 0 2px; min-height: 18px; max-height: 18px; }
QPushButton:focus { border: 2px solid {text}; }
QPushButton[k="link"] { background: transparent; color: {blue}; padding: 0 6px; min-height: 30px; max-height: 30px;
	font-size: 13px; font-weight: 700; border-radius: 8px; }
QPushButton[k="link"]:hover { background: {oHover}; }
QPushButton[k="link"]:disabled { background: transparent; color: {muted}; }
QPushButton[k="row"] { background: transparent; padding: 0 4px; min-height: 32px; max-height: 32px; border-radius: 8px; }
QPushButton[k="row"]:hover { background: {oHover}; }
QFrame#listRow { border-radius: 8px; }
QFrame#listRow[sel="true"] { background: {selRow}; }
QPushButton[k="p"][splitL="true"] { min-height: 44px; max-height: 44px; font-size: 15px; padding: 0 20px;
	border-radius: 22px; border-top-right-radius: 6px; border-bottom-right-radius: 6px; }
QPushButton[k="p"][splitR="true"] { min-height: 44px; max-height: 44px; min-width: 44px; max-width: 44px;
	padding: 0; border-radius: 22px; border-top-left-radius: 6px; border-bottom-left-radius: 6px; }
)";

/* the sound's bars, the phone's (ui/Bars.kt): 1.5 wide every 2.5 with round ends, 1 every 2 on the
 * thin strip, all on whole screen pixels so their edges stay crisp. [level] is 0…1 of the slice
 * [x0, x1], below 0 where no sound is read; [colour] at its middle */
template<typename Level, typename Colour>
void soundBars(QPainter &p, const QRectF &r, double half, bool thin, Level level, Colour colour)
{
	const double dpr = p.device()->devicePixelRatioF();
	const int width = std::max(1, qRound((thin ? 1.0 : 1.5) * dpr));
	const int pitch = std::max(width + 1, qRound((thin ? 2.0 : 2.5) * dpr));
	const int count = std::max(1, int(r.width() * dpr / pitch));
	const double left = std::floor(r.left() * dpr + (r.width() * dpr - (count - 1) * pitch - width) / 2);
	const double mid = r.center().y();
	p.setPen(Qt::NoPen);
	for (int i = 0; i < count; i++) {
		const double x = (left + i * pitch) / dpr, centre = x + width / dpr / 2;
		const double v = level(centre - pitch / dpr / 2, centre + pitch / dpr / 2);
		if (v < 0)
			continue;
		const double tall = std::max(width, qRound(v * half * 2 * dpr)) / dpr;
		p.setBrush(colour(centre));
		p.drawRoundedRect(QRectF(x, std::round((mid - tall / 2) * dpr) / dpr, width / dpr, tall),
				  width / dpr / 2, width / dpr / 2);
	}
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

/* "2.4 s", "12 s", "1:12": how long a cut-out or a quiet part is */
QString lenWords(qint64 ms)
{
	if (ms < 10000)
		return QCoreApplication::translate("ClipEditor", "%1 s")
			.arg(QString::number(double(ms) / 1000.0, 'f', 1));
	if (ms < 60000)
		return QCoreApplication::translate("ClipEditor", "%1 s").arg((ms + 500) / 1000);
	return shortLen(ms);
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

/* how much of the clip plays before [t]: its cut-outs don't count */
qint64 keptBefore(const ClipEdit &e, qint64 t)
{
	qint64 k = std::clamp(t, e.from, e.to) - e.from;
	for (const auto &s : e.skips)
		if (s.first < t)
			k -= std::min(t, s.second) - s.first;
	return std::max<qint64>(0, k);
}

/* buttons take the keys only when Tab brings them there: a click leaves Space with Play */
void tabOnly(QWidget *root)
{
	for (QAbstractButton *b : root->findChildren<QAbstractButton *>()) {
		b->setFocusPolicy(Qt::TabFocus);
		if (auto *pb = qobject_cast<QPushButton *>(b))
			pb->setAutoDefault(false);
	}
}

QPushButton *link(const QString &text, const QString &name, QWidget *parent)
{
	auto *b = Kit::button(text, "link", parent);
	b->setAccessibleName(name.isEmpty() ? text : name);
	return b;
}

} // namespace

/* ---- the picture ---- */

PictureView::PictureView(QWidget *parent) : QWidget(parent)
{
	setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Expanding);
	setMinimumSize(280, 96);
	setAccessibleName(tr("Picture"));
	setCursor(Qt::PointingHandCursor);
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

void PictureView::setAction(QPushButton *b)
{
	action = b;
	b->setParent(this);
	resizeEvent(nullptr);
}

void PictureView::resizeEvent(QResizeEvent *)
{
	if (action) {
		const QSize s = action->sizeHint();
		action->setGeometry((width() - s.width()) / 2, height() / 2 + 44, s.width(), s.height());
	}
}

void PictureView::mousePressEvent(QMouseEvent *e)
{
	if (e->button() == Qt::LeftButton)
		emit clicked();
}

void PictureView::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	QPainterPath clip;
	clip.addRoundedRect(QRectF(rect()), 16, 16);
	p.setClipPath(clip);
	p.fillRect(rect(), Kit::edPicture);
	if (!image.isNull() && note.isEmpty()) {
		const QSize s = image.size().scaled(size(), Qt::KeepAspectRatio);
		const QRect r(QPoint((width() - s.width()) / 2, (height() - s.height()) / 2), s);
		p.setRenderHint(QPainter::SmoothPixmapTransform);
		p.drawImage(r, image);
	}
	if (!note.isEmpty()) {
		QFont f = font();
		f.setPixelSize(Kit::px(14));
		p.setFont(f);
		p.setPen(Kit::onPicture);
		const QRect r = action && action->isVisible() ? QRect(24, 0, width() - 48, height() / 2 + 32)
							      : rect().adjusted(24, 0, -24, 0);
		p.drawText(r,
			   (action && action->isVisible() ? Qt::AlignHCenter | Qt::AlignBottom : Qt::AlignCenter) |
				   Qt::TextWordWrap,
			   note);
	}
}

/* ---- the timeline ---- */

TimelineView::TimelineView(QWidget *parent) : QWidget(parent)
{
	setMouseTracking(true);
	setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Expanding);
	setMinimumHeight(84);
	setMaximumHeight(180);
	setFocusPolicy(Qt::StrongFocus);
	setAccessibleName(tr("Timeline"));
	setAccessibleDescription(tr("Click to move the playhead, drag the blue ends to move the start and end, drag "
				    "elsewhere or Shift and the wheel to move along, the wheel zooms"));
}

void TimelineView::setPlayhead(qint64 ms)
{
	playhead = ms;
	/* for screen readers: whole seconds, told when they change */
	const qint64 second = ms / 1000;
	if (second != property("now").toLongLong() || !property("now").isValid()) {
		setProperty("now", second);
		QAccessibleValueChangeEvent changed(this, second);
		QAccessible::updateAccessibility(&changed);
	}
	update();
}

void TimelineView::setLimits(qint64 a, qint64 b)
{
	limitA = a;
	limitB = std::max(a + 1000, b);
	setProperty("min", limitA / 1000);
	setProperty("max", limitB / 1000);
	/* (up to half a view past an end is where "Center playhead" may have put it) */
	const qint64 half = (viewB - viewA) / 2;
	if (viewA < limitA - half || viewB > limitB + half || viewB - viewA < 500 || viewB - viewA > limitB - limitA)
		showWhole();
	else
		setView(viewA, viewB);
	update();
}

void TimelineView::setView(qint64 a, qint64 b)
{
	place(a, b, true);
}

void TimelineView::place(qint64 a, qint64 b, bool past)
{
	const qint64 span = std::clamp<qint64>(b - a, std::min<qint64>(1500, limitB - limitA), limitB - limitA);
	/* zooming, that room is the same share of the view, so nothing moves under the pointer */
	const double share = double(span) / double(std::max<qint64>(1, viewB - viewA));
	const auto room = [&](qint64 by) {
		return past ? std::clamp<qint64>(std::llround(double(by) * share), 0, span / 2) : 0;
	};
	const qint64 left = room(limitA - viewA), right = room(viewB - limitB);
	viewA = std::clamp(a, limitA - left, limitB + right - span);
	viewB = viewA + span;
	update();
	emit viewChanged();
}

void TimelineView::centre()
{
	const qint64 span = viewB - viewA;
	viewA = std::clamp(playhead - span / 2, limitA - span / 2, limitB - span + span / 2);
	viewB = viewA + span;
	update();
	emit viewChanged();
}

void TimelineView::reveal(qint64 ms)
{
	const qint64 span = viewB - viewA;
	if (ms < viewA || ms > viewB)
		place(ms - span * 15 / 100, ms - span * 15 / 100 + span, false);
}

QPair<qint64, qint64> TimelineView::clipView() const
{
	const qint64 len = edit.to - edit.from;
	const qint64 span = std::max<qint64>(4000, len + len / 3 + 4000);
	const qint64 centre = (edit.from + edit.to) / 2;
	return {centre - span / 2, centre - span / 2 + span};
}

bool TimelineView::atClip() const
{
	/* as setView would show it, within what is read */
	const auto want = clipView();
	const qint64 room = limitB - limitA;
	const qint64 span = std::clamp<qint64>(want.second - want.first, std::min<qint64>(1500, room), room);
	const qint64 a = std::clamp(want.first, limitA, limitB - span);
	return std::llabs(viewA - a) < 50 && std::llabs(viewB - viewA - span) < 50;
}

void TimelineView::showWhole()
{
	const auto want = clipView();
	place(want.first, want.second, false);
}

void TimelineView::zoomAbout(double factor, qint64 anchor)
{
	const qint64 span = viewB - viewA;
	const double at = double(anchor - viewA) / double(std::max<qint64>(1, span));
	const qint64 next = std::clamp<qint64>(static_cast<qint64>(double(span) * factor),
					       std::min<qint64>(1500, limitB - limitA), limitB - limitA);
	const qint64 a = anchor - static_cast<qint64>(at * double(next));
	setView(a, a + next);
}

void TimelineView::follow(qint64 ms, bool ahead)
{
	/* playing, it turns the page a little before the edge */
	const qint64 span = viewB - viewA;
	if (ms < viewA || ms > viewB - (ahead ? span / 20 : 0))
		setView(ms - span / 10, ms - span / 10 + span);
}

QRectF TimelineView::waveRect() const
{
	return QRectF(rect()).adjusted(0, kRuler, 0, 0);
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

	/* the ruler on top */
	static const qint64 steps[] = {100,   200,   500,    1000,   2000,   5000,   10000,   15000,
				       30000, 60000, 120000, 300000, 600000, 900000, 1800000, 3600000};
	const double perMs = r.width() / double(std::max<qint64>(1, viewB - viewA));
	qint64 step = steps[15];
	for (qint64 s : steps)
		if (double(s) * perMs >= 110) {
			step = s;
			break;
		}
	const qint64 minor = std::max<qint64>(1, step / 5);
	QFont f = font();
	f.setPixelSize(Kit::px(11));
	p.setFont(f);
	for (qint64 t = (viewA / minor) * minor; t <= viewB; t += minor) {
		const double x = xOf(t);
		if (x < r.left() || x > r.right() || t < limitA || t > limitB)
			continue;
		const bool major = t % step == 0;
		p.setPen(QPen(major ? Kit::muted : Kit::line, 1));
		p.drawLine(QPointF(x, kRuler - (major ? 6 : 3)), QPointF(x, kRuler));
		if (major) {
			const QRectF tr(x - 50, 0, 100, kRuler - 6);
			if (tr.left() > r.left() - 30 && tr.right() < r.right() + 30)
				p.drawText(tr, Qt::AlignHCenter | Qt::AlignVCenter, shortTime(t, step < 1000));
		}
	}

	/* past an end of the recording (after "Center playhead") is plain empty ground */
	const QRectF there(QPointF(std::max(r.left(), xOf(limitA)), r.top()),
			   QPointF(std::min(r.right(), xOf(limitB)), r.bottom()));
	QPainterPath box;
	box.addRoundedRect(there, 10, 10);
	p.fillPath(box, Kit::field);
	p.save();
	p.setClipPath(box);

	/* the clip in blue, and its cut-outs hatched red */
	const double x0 = xOf(edit.from), x1 = xOf(edit.to);
	p.fillRect(QRectF(x0, r.top(), x1 - x0, r.height()), Kit::edClip);
	for (const auto &s : edit.skips) {
		const QRectF cut(xOf(s.first), r.top(), xOf(s.second) - xOf(s.first), r.height());
		p.fillRect(cut, Kit::redBg);
		QColor hatch = Kit::rec;
		hatch.setAlpha(90);
		p.fillRect(cut, QBrush(hatch, Qt::BDiagPattern));
	}

	/* the sound */
	const double mid = r.center().y(), half = r.height() / 2 - 8;
	if (outline && !outline->peaks.isEmpty())
		soundBars(
			p, r, half, false,
			[this](double x0, double x1) {
				const qint64 a = msAt(x0), b = msAt(x1);
				if (b < outline->startMs || a > outline->endMs())
					return -1.0;
				return std::sqrt(double(outline->peak(a, b)));
			},
			[this](double x) {
				const qint64 m = msAt(x);
				if (m < edit.from || m > edit.to)
					return Kit::wave;
				return edit.skipAt(m) >= 0 ? Kit::skipBar : Kit::blue;
			});
	p.setPen(QPen(Kit::wash(18), 1));
	p.drawLine(QPointF(there.left(), mid), QPointF(there.right(), mid));
	if (!soundNote.isEmpty()) {
		QFont nf = font();
		nf.setPixelSize(Kit::px(13));
		p.setFont(nf);
		p.setPen(Kit::text2);
		p.drawText(r.adjusted(12, 0, -12, -r.height() / 2 - 4), Qt::AlignCenter, soundNote);
	}

	/* the cut-outs' edges and their length */
	QFont lf = font();
	lf.setPixelSize(Kit::px(13));
	lf.setWeight(QFont::DemiBold);
	p.setFont(lf);
	for (int i = 0; i < edit.skips.size(); i++) {
		const auto &s = edit.skips[i];
		const QRectF cut(xOf(s.first), r.top(), xOf(s.second) - xOf(s.first), r.height());
		p.setBrush(Qt::NoBrush);
		p.setPen(QPen(i == chosen ? Kit::text : Kit::rec, i == chosen ? 2.5 : 1.2));
		p.drawRoundedRect(cut.adjusted(1, 1, -1, -1), 4, 4);
		const QString full = tr("%1 cut out").arg(lenWords(s.second - s.first)),
			      shortL = lenWords(s.second - s.first);
		const QFontMetrics fm(lf);
		const QString label = fm.horizontalAdvance(full) + 12 < cut.width()    ? full
				      : fm.horizontalAdvance(shortL) + 8 < cut.width() ? shortL
										       : QString();
		if (!label.isEmpty()) {
			const QRectF tr = fm.boundingRect(label).adjusted(-6, -2, 6, 2);
			const QRectF pill(cut.center().x() - tr.width() / 2, mid - tr.height() / 2, tr.width(),
					  tr.height());
			p.setPen(Qt::NoPen);
			p.setBrush(Kit::redBg);
			p.drawRoundedRect(pill, 6, 6);
			p.setPen(Kit::onRedBg);
			p.drawText(pill, Qt::AlignCenter, label);
		}
	}

	/* an end: a thin line the height of the sound, with a small bar on it to hold */
	bool behind = false; /* the playhead passes behind such a bar, which stays whole to hold */
	const auto end = [&](double x, const QColor &c) {
		p.setBrush(Qt::NoBrush);
		p.setPen(QPen(c, 2));
		p.drawLine(QPointF(x, r.top()), QPointF(x, r.bottom()));
		p.setPen(QPen(Kit::edPicture, 1.5));
		p.setBrush(c);
		p.drawRoundedRect(QRectF(x - 4, mid - 18, 8, 36), 4, 4);
		if (std::abs(x - xOf(playhead)) < 6)
			behind = true;
	};
	end(x0, Kit::blue);
	end(x1, Kit::blue);
	/* the chosen cut-out's two ends, to drag */
	if (chosen >= 0 && chosen < edit.skips.size()) {
		end(xOf(edit.skips[chosen].first), Kit::rec);
		end(xOf(edit.skips[chosen].second), Kit::rec);
	}
	p.restore();

	/* the playhead, with its knob on the ruler */
	const double px = xOf(playhead);
	if (px >= r.left() - 1 && px <= r.right() + 1) {
		p.setPen(QPen(Kit::text, 2));
		if (behind) {
			p.drawLine(QPointF(px, kRuler - 4), QPointF(px, mid - 19));
			p.drawLine(QPointF(px, mid + 19), QPointF(px, r.bottom()));
		} else {
			p.drawLine(QPointF(px, kRuler - 4), QPointF(px, r.bottom()));
		}
		p.setPen(Qt::NoPen);
		p.setBrush(Kit::text);
		p.drawEllipse(QPointF(px, kRuler - 4), 6, 6);
	}
	if (hasFocus() && keyFocus)
		Kit::focusRing(p, r, 10);
}

void TimelineView::mousePressEvent(QMouseEvent *e)
{
	if (e->button() != Qt::LeftButton)
		return;
	const double x = e->position().x();
	const bool onRuler = e->position().y() < kRuler;
	const bool cut = !onRuler && chosen >= 0 && chosen < edit.skips.size();
	if (cut && std::abs(x - xOf(edit.skips[chosen].first)) <= 8)
		drag = Drag::CutFrom;
	else if (cut && std::abs(x - xOf(edit.skips[chosen].second)) <= 8)
		drag = Drag::CutTo;
	else if (!onRuler && std::abs(x - xOf(edit.to)) <= 10 && x >= xOf(edit.from))
		drag = Drag::End;
	else if (!onRuler && std::abs(x - xOf(edit.from)) <= 10)
		drag = Drag::Start;
	else if (onRuler || std::abs(x - xOf(playhead)) <= 6) {
		drag = Drag::Playhead;
		emit seek(std::clamp(msAt(x), limitA, limitB));
	} else {
		drag = Drag::Maybe;
		pressX = x;
		pressViewA = viewA;
	}
}

void TimelineView::mouseMoveEvent(QMouseEvent *e)
{
	const double x = e->position().x();
	if (drag == Drag::None) {
		const bool onCut = chosen >= 0 && chosen < edit.skips.size() &&
				   (std::abs(x - xOf(edit.skips[chosen].first)) <= 8 ||
				    std::abs(x - xOf(edit.skips[chosen].second)) <= 8);
		const bool onHandle = e->position().y() >= kRuler &&
				      (onCut || std::abs(x - xOf(edit.from)) <= 10 || std::abs(x - xOf(edit.to)) <= 10);
		setCursor(onHandle ? Qt::SizeHorCursor : Qt::ArrowCursor);
		return;
	}
	if (drag == Drag::Maybe && std::abs(x - pressX) > 4) {
		drag = Drag::Pan;
		setCursor(Qt::ClosedHandCursor);
	}
	if (drag == Drag::Pan) {
		const qint64 span = viewB - viewA;
		const qint64 a = pressViewA + static_cast<qint64>((pressX - x) / waveRect().width() * double(span));
		setView(a, a + span);
		return;
	}
	if (drag == Drag::Maybe)
		return;
	qint64 ms = std::clamp(msAt(x), limitA, limitB);
	if (drag == Drag::Playhead) {
		emit seek(ms);
		return;
	}
	/* a handle lands on the playhead or a pause close by, unless Alt is held */
	if (!(e->modifiers() & Qt::AltModifier)) {
		if (std::abs(x - xOf(playhead)) <= 8)
			ms = playhead;
		else if (outline && !outline->peaks.isEmpty())
			ms = outline->snap(ms, static_cast<qint64>(12.0 * double(viewB - viewA) /
								   std::max(1.0, waveRect().width())));
	}
	if (drag == Drag::CutFrom || drag == Drag::CutTo) {
		emit cutDragged(drag == Drag::CutFrom, ms, false);
		return;
	}
	if (drag == Drag::Start)
		edit.from = std::min(ms, edit.to - 1000);
	else
		edit.to = std::max(ms, edit.from + 1000);
	update();
	emit edgesMoved(edit.from, edit.to, false);
}

void TimelineView::mouseReleaseEvent(QMouseEvent *e)
{
	const Drag was = drag;
	drag = Drag::None;
	setCursor(Qt::ArrowCursor);
	if (was == Drag::CutFrom || was == Drag::CutTo) {
		emit cutDragged(was == Drag::CutFrom, -1, true);
		return;
	}
	if (was == Drag::Start || was == Drag::End)
		emit edgesMoved(edit.from, edit.to, true);
	else if (was == Drag::Maybe) {
		/* a click: the playhead goes there, and a cut-out under it is chosen */
		const qint64 ms = std::clamp(msAt(e->position().x()), limitA, limitB);
		emit seek(ms);
		emit cutChosen(edit.skipAt(ms));
	}
}

void TimelineView::wheelEvent(QWheelEvent *e)
{
	wheeled.start();
	const QPoint a = e->angleDelta();
	const bool along = (e->modifiers() & Qt::ShiftModifier) || std::abs(a.x()) > std::abs(a.y());
	const int d = a.y() ? a.y() : a.x();
	if (along) {
		/* Shift and the wheel move along */
		const qint64 span = viewB - viewA;
		const qint64 from = viewA - span * d / 1200;
		setView(from, from + span);
	} else {
		/* the wheel zooms at the mouse */
		zoomAbout(std::pow(1.25, -double(d) / 120.0), msAt(e->position().x()));
	}
	e->accept();
}

/* ---- the overview ---- */

OverviewView::OverviewView(TimelineView *t, QWidget *parent) : QWidget(parent), timeline(t)
{
	setFixedHeight(30);
	setSizePolicy(QSizePolicy::Expanding, QSizePolicy::Fixed);
	setFocusPolicy(Qt::StrongFocus);
	setCursor(Qt::OpenHandCursor);
	setAccessibleName(tr("Overview of the sound"));
	setAccessibleDescription(tr("Drag the window to show another part on the timeline"));
	connect(timeline, &TimelineView::viewChanged, this, qOverload<>(&QWidget::update));
}

double OverviewView::xOf(qint64 ms) const
{
	const qint64 a = timeline->limitStart(), b = timeline->limitEnd();
	return 2 + double(ms - a) / double(std::max<qint64>(1, b - a)) * (width() - 4);
}

qint64 OverviewView::msAt(double x) const
{
	const qint64 a = timeline->limitStart(), b = timeline->limitEnd();
	return a + static_cast<qint64>((x - 2) / std::max(1.0, double(width() - 4)) * double(b - a));
}

void OverviewView::paintEvent(QPaintEvent *)
{
	QPainter p(this);
	p.setRenderHint(QPainter::Antialiasing);
	const QRectF r = QRectF(rect()).adjusted(0, 2, 0, -2);
	p.setPen(Qt::NoPen);
	p.setBrush(Kit::field);
	p.drawRoundedRect(r, 8, 8);
	const ClipEdit &e = timeline->shown();
	p.setBrush(Kit::edClip);
	p.drawRect(QRectF(xOf(e.from), r.top(), xOf(e.to) - xOf(e.from), r.height()));
	if (outline && !outline->peaks.isEmpty())
		soundBars(
			p, r.adjusted(2, 0, -2, 0), r.height() / 2 - 3, true,
			[this](double x0, double x1) {
				const qint64 a = msAt(x0), b = msAt(x1);
				if (b < outline->startMs || a > outline->endMs())
					return -1.0;
				return std::sqrt(double(outline->peak(a, b)));
			},
			[this, &e](double x) {
				const qint64 m = msAt(x);
				if (m < e.from || m > e.to)
					return Kit::wave;
				return e.skipAt(m) >= 0 ? Kit::skipBar : Kit::blue;
			});
	/* the part the timeline shows */
	/* (the part past an end has nothing to show here) */
	const double from = std::max(r.left(), xOf(timeline->viewStart())),
		     to = std::min(r.right(), xOf(timeline->viewEnd()));
	const QRectF win(from, r.top() + 1, std::max(6.0, to - from), r.height() - 2);
	p.setBrush(Kit::wash(22));
	p.setPen(QPen(Kit::text, 2));
	p.drawRoundedRect(win, 6, 6);
	if (hasFocus() && keyFocus)
		Kit::focusRing(p, QRectF(rect()), 9);
}

void OverviewView::mousePressEvent(QMouseEvent *e)
{
	const qint64 ms = msAt(e->position().x());
	const qint64 a = timeline->viewStart(), span = timeline->viewEnd() - a;
	grab = ms >= a && ms <= a + span ? double(ms - a) : double(span) / 2;
	const qint64 from = ms - static_cast<qint64>(grab);
	timeline->setHeld(true);
	timeline->setView(from, from + span);
	setCursor(Qt::ClosedHandCursor);
}

void OverviewView::mouseMoveEvent(QMouseEvent *e)
{
	if (grab < 0)
		return;
	const qint64 span = timeline->viewEnd() - timeline->viewStart();
	const qint64 from = msAt(e->position().x()) - static_cast<qint64>(grab);
	timeline->setView(from, from + span);
}

/* ---- the editor ---- */

ClipEditor::ClipEditor(CutterEngine *eng, const QString &f, const QString &p, const QJsonObject &c, QWidget *parent)
	: QDialog(parent),
	  engine(eng),
	  file(f),
	  path(p)
{
	setObjectName("clipEditor");
	Kit::style(this, QString::fromUtf8(kStyle));
	setAttribute(Qt::WA_DeleteOnClose);
	setFocusPolicy(Qt::StrongFocus);
	resize(1280, 800);
	sink = std::make_unique<WaveSink>();

	auto *outer = new QVBoxLayout(this);
	outer->setContentsMargins(16, 4, 16, 4);
	outer->setSpacing(5);
	buildTop(outer);

	/* the picture, with the times and lists on its right */
	auto *mid = new QHBoxLayout;
	mid->setSpacing(12);
	picture = new PictureView(this);
	picture->setNote(tr("Loading the picture…"));
	findButton = Kit::button(tr("Find recording…"), "p", this, "folder");
	findButton->setAccessibleName(tr("Find the recording on this PC"));
	findButton->hide();
	picture->setAction(findButton);
	mid->addWidget(picture, 1);
	mid->addWidget(buildPanel());
	outer->addLayout(mid, 6);

	/* the transport: the time at the playhead on the left, the keys in the middle */
	auto *transport = new QHBoxLayout;
	transport->setSpacing(6);
	auto *left = new QWidget(this);
	auto *lv = new QVBoxLayout(left);
	lv->setContentsMargins(4, 0, 0, 0);
	lv->setSpacing(0);
	timeLabel = new QLabel(left);
	timeLabel->setObjectName("now");
	whereLabel = new QLabel(left);
	whereLabel->setObjectName("where");
	lv->addWidget(timeLabel);
	lv->addWidget(whereLabel);
	auto *back5 = new Kit::RoundKey("replay", tr("Back 5 seconds"), 44, false, this);
	back5->setBadge("5");
	auto *frameBack = new Kit::RoundKey("frameBack", tr("One frame back (←)"), 44, false, this);
	playKey = new Kit::RoundKey("play", tr("Play (Space)"), 56, true, this);
	auto *frameOn = new Kit::RoundKey("frameOn", tr("One frame on (→)"), 44, false, this);
	auto *on5 = new Kit::RoundKey("onward", tr("Forward 5 seconds"), 44, false, this);
	on5->setBadge("5");
	/* the same width either side, so Play sits in the middle */
	Kit::fixedSize(left, 220, 0);
	auto *right = new QWidget(this);
	Kit::fixedSize(right, 220, 0);
	transport->addWidget(left);
	transport->addStretch(1);
	for (QWidget *w :
	     {static_cast<QWidget *>(back5), static_cast<QWidget *>(frameBack), static_cast<QWidget *>(playKey),
	      static_cast<QWidget *>(frameOn), static_cast<QWidget *>(on5)})
		transport->addWidget(w);
	transport->addStretch(1);
	transport->addWidget(right);

	/* as on the phone, top to bottom: the clip's length, large, with Reset, undo and redo and
	 * Whole recording; the sound; the keys that play; Start here, Cut out, End here */
	auto *kept = new QHBoxLayout;
	kept->setSpacing(8);
	keptLabel = new QLabel(this);
	keptLabel->setObjectName("kept");
	wasLabel = new QLabel(this);
	wasLabel->setObjectName("where");
	resetButton = link(tr("Reset"), tr("Reset to the clip as the booth list has it"), this);
	resetButton->setToolTip(tr("Back to the clip as the booth list has it"));
	undoKey = new Kit::RoundKey("undo", tr("Undo (Ctrl+Z)"), 36, false, this);
	redoKey = new Kit::RoundKey("redo", tr("Redo (Ctrl+Y)"), 36, false, this);
	auto *centreButton = Kit::button(tr("Center playhead"), "o", this);
	centreButton->setObjectName("centre");
	centreButton->setToolTip(tr("Move the view so the playhead is in the middle"));
	centreButton->setFocusPolicy(Qt::TabFocus);
	connect(centreButton, &QPushButton::clicked, this, &ClipEditor::centrePlayhead);
	wholeButton = Kit::button(tr("Whole recording"), "o", this);
	wholeButton->setFocusPolicy(Qt::TabFocus);
	kept->addWidget(keptLabel);
	kept->addWidget(wasLabel, 0, Qt::AlignVCenter);
	kept->addStretch(1);
	kept->addWidget(resetButton);
	kept->addWidget(undoKey);
	kept->addWidget(redoKey);
	kept->addSpacing(12);
	kept->addWidget(centreButton);
	kept->addWidget(wholeButton);
	outer->addLayout(kept);

	/* the overview of the read sound, zoom at its ends, and the timeline */
	timeline = new TimelineView(this);
	timeline->setOutline(&outline);
	overview = new OverviewView(timeline, this);
	overview->setOutline(&outline);
	auto *zoomOut = new Kit::RoundKey("zoomOut", tr("Zoom out (− or Ctrl+−)"), 32, false, this);
	auto *zoomIn = new Kit::RoundKey("zoomIn", tr("Zoom in (+ or Ctrl++)"), 32, false, this);
	auto *strip = new QHBoxLayout;
	strip->setSpacing(6);
	strip->addWidget(zoomOut);
	strip->addWidget(overview, 1);
	strip->addWidget(zoomIn);
	outer->addLayout(strip);
	outer->addWidget(timeline, 1);
	outer->addLayout(transport);

	/* the tool row, with the one status line in the middle */
	auto *tools = new QHBoxLayout;
	tools->setSpacing(8);
	startKey = new Kit::ToolKey("startHere", tr("Start here"), "I", this);
	startKey->setToolTip(tr("The clip starts at the playhead (I)"));
	endKey = new Kit::ToolKey("endHere", tr("End here"), "O", this);
	endKey->setToolTip(tr("The clip ends at the playhead (O)"));
	cutKeyB = new Kit::ToolKey("cut", tr("Cut out"), "X", this);
	cutKeyB->setToolTip(tr("Cuts out a short part from the playhead on; drag its ends to fit (X)"));
	backKey = new Kit::ToolKey("undo", tr("Put back"), QString(), this);
	backKey->setToolTip(tr("Puts back the chosen cut-out, or the one under the playhead"));
	tightenKey = new Kit::ToolKey("between", tr("Tighten"), QString(), this);
	tightenKey->setToolTip(tr("Trims the quiet at the start and the end"));
	status = new QLabel(this);
	status->setObjectName("status");
	status->setAlignment(Qt::AlignCenter);
	status->setWordWrap(true);
	status->setMinimumWidth(80);
	status->setSizePolicy(QSizePolicy::Ignored, QSizePolicy::Preferred);
	status->setAccessibleName(tr("Status"));
	/* the page's three main keys, as on the phone; the others stand quieter beside them */
	startKey->setTint(Kit::ToolKey::Tint::Blue);
	cutKeyB->setTint(Kit::ToolKey::Tint::Red);
	endKey->setTint(Kit::ToolKey::Tint::Blue);
	tools->addStretch(1);
	for (Kit::ToolKey *k : {startKey, cutKeyB, endKey})
		tools->addWidget(k);
	tools->addSpacing(14);
	for (Kit::ToolKey *k : {backKey, tightenKey})
		tools->addWidget(k, 0, Qt::AlignVCenter);
	tools->addStretch(1);
	/* what each did, said beside the keys that play */
	auto *said = new QVBoxLayout(right);
	said->setContentsMargins(0, 0, 4, 0);
	said->addWidget(status);
	outer->addLayout(tools);
	for (Kit::ToolKey *k : {startKey, cutKeyB, endKey, backKey, tightenKey})
		k->setAccessibleName(k->text());

	/* what it all does */
	connect(back5, &QAbstractButton::clicked, this, [this] { seek(playhead - 5000); });
	connect(on5, &QAbstractButton::clicked, this, [this] { seek(playhead + 5000); });
	connect(frameBack, &QAbstractButton::clicked, this, [this] { step(-1); });
	connect(frameOn, &QAbstractButton::clicked, this, [this] { step(1); });
	connect(playKey, &QAbstractButton::clicked, this, &ClipEditor::play);
	connect(picture, &PictureView::clicked, this, [this] {
		if (!recording.isEmpty())
			play();
	});
	connect(undoKey, &QAbstractButton::clicked, this, [this] {
		if (history.canUndo())
			stepHistory(false);
	});
	connect(redoKey, &QAbstractButton::clicked, this, [this] {
		if (history.canRedo())
			stepHistory(true);
	});
	connect(resetButton, &QPushButton::clicked, this, [this] {
		apply(original);
		say(tr("Back to the clip as the booth list has it"));
	});
	connect(startKey, &QAbstractButton::clicked, this, &ClipEditor::startHere);
	connect(endKey, &QAbstractButton::clicked, this, &ClipEditor::endHere);
	connect(cutKeyB, &QAbstractButton::clicked, this, &ClipEditor::cutKey);
	connect(timeline, &TimelineView::cutDragged, this, &ClipEditor::dragCut);
	connect(backKey, &QAbstractButton::clicked, this, &ClipEditor::bringBack);
	connect(tightenKey, &QAbstractButton::clicked, this, &ClipEditor::tighten);
	connect(zoomOut, &QAbstractButton::clicked, this, [this] { zoomBy(1.6); });
	connect(zoomIn, &QAbstractButton::clicked, this, [this] { zoomBy(1 / 1.6); });
	connect(wholeButton, &QPushButton::clicked, this, &ClipEditor::toggleWhole);
	connect(timeline, &TimelineView::viewChanged, this, &ClipEditor::sayView);
	connect(timeline, &TimelineView::seek, this, [this](qint64 ms) { seek(ms); });
	connect(timeline, &TimelineView::cutChosen, this, [this](int i) {
		chosenCut = i;
		if (i >= 0) {
			const auto s = current().skips.value(i);
			say(tr("Cut-out of %1 at %2 · Put back puts it back")
				    .arg(lenWords(s.second - s.first), hmsMs(s.first).left(8)));
		}
		refresh();
	});
	connect(timeline, &TimelineView::edgesMoved, this, [this](qint64 from, qint64 to, bool done) {
		if (!done) {
			ClipEdit dragged = current();
			dragged.from = from;
			dragged.to = to;
			keptLabel->setText(shortLen(dragged.kept()));
			startEdit->setText(hmsMs(from));
			endEdit->setText(hmsMs(to));
			lengthEdit->setText(shortLen(to - from));
			/* the picture follows the handle being dragged */
			showFrame(from != current().from ? from : to);
			return;
		}
		ClipEdit e = current();
		const bool startMoved = from != e.from;
		e.from = from;
		e.to = to;
		apply(e);
		say(startMoved ? tr("The clip starts at %1").arg(hmsMs(current().from))
			       : tr("The clip ends at %1").arg(hmsMs(current().to)));
	});
	for (QLineEdit *le : {startEdit, lengthEdit, endEdit})
		connect(le, &QLineEdit::editingFinished, this, [this, le] {
			if (le->isModified()) {
				le->setModified(false);
				typed(le);
			}
		});
	connect(titleEdit, &QLineEdit::editingFinished, this, [this] {
		if (titleEdit->text().trimmed() == current().title)
			return;
		ClipEdit e = current();
		e.title = titleEdit->text().trimmed();
		apply(e);
		say(e.title.isEmpty() ? tr("The clip has no name now") : tr("Renamed: %1").arg(e.title));
	});
	connect(findButton, &QPushButton::clicked, this, [this] {
		const QString was = path.isEmpty() ? file : path;
		const QString now = QFileDialog::getOpenFileName(
			this, tr("Where is %1 now?").arg(QFileInfo(was).fileName()), QFileInfo(was).absolutePath(),
			tr("Recordings (*.mkv *.mp4 *.mov *.flv *.ts *.m4v);;All files (*)"));
		if (now.isEmpty())
			return;
		engine->setMoved(was, now);
		locateRecording();
		const ClipEdit &e = current();
		const qint64 pad = std::max<qint64>(20000, (e.to - e.from) / 6);
		loadOutline(std::max<qint64>(0, e.from - pad), e.to + pad);
		seek(playhead, true, false);
		refresh();
	});

	/* keys: none of them while typing in a field (the field has them) */
	auto key = [this](const QKeySequence &k, std::function<void()> fn) {
		auto *s = new QShortcut(k, this);
		connect(s, &QShortcut::activated, this, [this, fn] {
			if (!typing())
				fn();
		});
	};
	key(Qt::Key_Space, [this] {
		/* Space presses the key Tab brought the keyboard to, as everywhere; else it plays */
		auto *b = qobject_cast<QAbstractButton *>(QApplication::focusWidget());
		if (b && isAncestorOf(b) && b->isEnabled())
			b->animateClick();
		else
			play();
	});
	key(Qt::Key_Left, [this] { step(-1); });
	key(Qt::Key_Right, [this] { step(1); });
	key(Qt::SHIFT | Qt::Key_Left, [this] { seek(playhead - 1000); });
	key(Qt::SHIFT | Qt::Key_Right, [this] { seek(playhead + 1000); });
	key(Qt::Key_I, [this] { startHere(); });
	key(Qt::Key_O, [this] { endHere(); });
	key(Qt::Key_X, [this] { cutKey(); });
	key(QKeySequence::Undo, [this] { undoKey->click(); });
	key(Qt::CTRL | Qt::Key_Y, [this] { redoKey->click(); });
	key(Qt::CTRL | Qt::SHIFT | Qt::Key_Z, [this] { redoKey->click(); });
	for (const QKeySequence &k : {QKeySequence(Qt::Key_Plus), QKeySequence(Qt::Key_Equal),
				      QKeySequence(Qt::CTRL | Qt::Key_Plus), QKeySequence(Qt::CTRL | Qt::Key_Equal)})
		key(k, [this] { zoomBy(1 / 1.6); });
	for (const QKeySequence &k : {QKeySequence(Qt::Key_Minus), QKeySequence(Qt::CTRL | Qt::Key_Minus)})
		key(k, [this] { zoomBy(1.6); });
	for (const QKeySequence &k : {QKeySequence(Qt::Key_0), QKeySequence(Qt::CTRL | Qt::Key_0)})
		key(k, [this] { timeline->showWhole(); });
	/* Ctrl+S isn't a key anyone types: in a field it keeps what was typed, then saves */
	auto *saveKey = new QShortcut(QKeySequence::Save, this);
	connect(saveKey, &QShortcut::activated, this, [this] {
		if (typing())
			setFocus();
		saveOnly();
	});

	playTimer.setInterval(30);
	connect(&playTimer, &QTimer::timeout, this, &ClipEditor::tickPlay);
	/* the outline arrives in pieces: draw it at most ten times a second */
	paintSoon.setSingleShot(true);
	paintSoon.setInterval(100);
	connect(&paintSoon, &QTimer::timeout, this, [this] {
		timeline->update();
		overview->update();
	});
	/* a recording OBS is still writing grows: look again now and then */
	growTimer.setInterval(10000);
	connect(&growTimer, &QTimer::timeout, this, &ClipEditor::checkGrowing);

	tabOnly(this);
	qApp->installEventFilter(this);
	QTimer::singleShot(0, this, [this] { setFocus(); });
	locateRecording();
	readSiblings();
	load(c);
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

void ClipEditor::buildTop(QVBoxLayout *outer)
{
	auto *top = new QHBoxLayout;
	top->setSpacing(8);
	closeKey = new Kit::RoundKey("close", tr("Close (Esc)"), 44, false, this);
	top->addWidget(closeKey);
	auto *names = new QVBoxLayout;
	names->setSpacing(0);
	names->setContentsMargins(4, 4, 0, 4);
	crumbButton = Kit::button(QString(), "crumb", this);
	crumbButton->setToolTip(tr("Back to the list (Esc)"));
	auto *nameRow = new QHBoxLayout;
	nameRow->setSpacing(4);
	numberLabel = new QLabel(this);
	numberLabel->setObjectName("clipNumber");
	titleEdit = new QLineEdit(this);
	titleEdit->setObjectName("title");
	titleEdit->setPlaceholderText(tr("Name this clip"));
	titleEdit->setMaxLength(120);
	titleEdit->setAccessibleName(tr("Clip name"));
	titleEdit->setToolTip(tr("The clip's name: click to change it"));
	auto *pencil = Kit::glyphLabel("edit", Kit::text2, 18, this);
	pencil->setToolTip(titleEdit->toolTip());
	nameRow->addWidget(numberLabel);
	nameRow->addWidget(titleEdit);
	nameRow->addWidget(pencil);
	nameRow->addStretch(1);
	names->addWidget(crumbButton, 0, Qt::AlignLeft);
	names->addLayout(nameRow);
	top->addLayout(names, 1);
	connect(titleEdit, &QLineEdit::textChanged, this, [this](const QString &t) {
		QFont f = titleEdit->font();
		f.setPixelSize(Kit::px(17)); /* the style sheet's size, which may not be on it yet */
		f.setWeight(QFont::Medium);
		const int w = QFontMetrics(f).horizontalAdvance(t.isEmpty() ? titleEdit->placeholderText() : t);
		/* the whole name where there is room, less in a narrow window */
		titleEdit->setMinimumWidth(std::min(w + 24, std::clamp(width() - Kit::px(1000), 160, 460)));
		titleEdit->setMaximumWidth(std::max(w + 24, 160));
		if (!titleEdit->hasFocus())
			titleEdit->setCursorPosition(0); /* a long name is read from its start */
	});

	/* ‹ Clip 2 of 4 › */
	prevKey = new Kit::RoundKey("chevL", tr("Previous clip of this session"), 40, false, this);
	placeLabel = new QLabel(this);
	placeLabel->setObjectName("place");
	placeLabel->setAlignment(Qt::AlignCenter);
	Kit::minSize(placeLabel, 84, 0);
	nextKey = new Kit::RoundKey("chev", tr("Next clip of this session"), 40, false, this);
	top->addWidget(prevKey);
	top->addWidget(placeLabel);
	top->addWidget(nextKey);
	top->addStretch(1);

	/* Save and extract video, and its menu */
	saveButton = Kit::button(tr("Save and extract video"), "p", this);
	saveButton->setProperty("splitL", true);
	saveButton->setToolTip(tr("Saves the new times to the booth list and extracts the clip's video"));
	moreButton = Kit::button(QString(), "p", this);
	moreButton->setProperty("splitR", true);
	moreButton->setIcon(Kit::icon("expand", Kit::onBlue, 22));
	moreButton->setIconSize(QSize(22, 22));
	moreButton->setAccessibleName(tr("More ways to save"));
	moreButton->setToolTip(tr("Save only, Save and next clip, or Cancel"));
	auto *split = new QHBoxLayout;
	split->setSpacing(3);
	split->addWidget(saveButton);
	split->addWidget(moreButton);
	top->addLayout(split);
	outer->addLayout(top);

	connect(closeKey, &QAbstractButton::clicked, this, &ClipEditor::reject);
	connect(crumbButton, &QPushButton::clicked, this, &ClipEditor::reject);
	connect(prevKey, &QAbstractButton::clicked, this, [this] { goTo(index - 1); });
	connect(nextKey, &QAbstractButton::clicked, this, [this] { goTo(index + 1); });
	connect(saveButton, &QPushButton::clicked, this, &ClipEditor::saveAndExtract);
	connect(moreButton, &QPushButton::clicked, this, &ClipEditor::openMenu);
}

QWidget *ClipEditor::buildPanel()
{
	auto *card = new QFrame(this);
	card->setObjectName("panelCard");
	auto *cv = new QVBoxLayout(card);
	cv->setContentsMargins(0, 8, 0, 8);
	panelScroll = new QScrollArea(card);
	panelScroll->setObjectName("panel");
	panelScroll->setWidgetResizable(true);
	panelScroll->setFrameShape(QFrame::NoFrame);
	panelScroll->setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
	cv->addWidget(panelScroll);
	auto *body = new QWidget(panelScroll);
	body->setObjectName("panelBody");
	auto *v = new QVBoxLayout(body);
	v->setContentsMargins(12, 4, 12, 8);
	v->setSpacing(8);

	/* Start, End and Length as big times: − and + move one frame (held, they repeat) */
	auto timeBox = [&](const QString &name, QLineEdit *&edit, bool keys, bool start) {
		auto *box = new QFrame(body);
		box->setObjectName("timeBox");
		auto *h = new QHBoxLayout(box);
		h->setContentsMargins(12, 6, 6, 6);
		h->setSpacing(2);
		auto *l = new QLabel(name, box);
		l->setObjectName("boxName");
		Kit::fixedSize(l, 48, 0);
		edit = new QLineEdit(box);
		edit->setObjectName("time");
		edit->setAccessibleName(name);
		edit->setToolTip(tr("Type a time, like 01:02:03.500, and press Enter"));
		l->setBuddy(edit);
		h->addWidget(l);
		h->addWidget(edit, 1);
		if (keys) {
			auto *minus = new Kit::RoundKey("minus", tr("%1 one frame earlier").arg(name), 32, false, box);
			auto *plus = new Kit::RoundKey("add", tr("%1 one frame later").arg(name), 32, false, box);
			for (Kit::RoundKey *k : {minus, plus}) {
				k->setAutoRepeat(true);
				k->setAutoRepeatDelay(400);
				k->setAutoRepeatInterval(70);
				h->addWidget(k);
			}
			connect(minus, &QAbstractButton::clicked, this, [this, start] { nudge(start, -1); });
			connect(plus, &QAbstractButton::clicked, this, [this, start] { nudge(start, 1); });
		} else {
			h->addSpacing(68);
		}
		v->addWidget(box);
	};
	timeBox(tr("Start"), startEdit, true, true);
	timeBox(tr("End"), endEdit, true, false);
	timeBox(tr("Length"), lengthEdit, false, false);
	lengthEdit->setToolTip(tr("How long the video plays, without its cut-outs: type a length to move the end"));
	v->addSpacing(6);

	auto *cutHead = new QHBoxLayout;
	auto *cutTitle = new QLabel(tr("Cut-outs"), body);
	cutTitle->setObjectName("head");
	cutCount = new QLabel(body);
	cutCount->setObjectName("head");
	cutHead->addWidget(cutTitle, 1);
	cutHead->addWidget(cutCount);
	v->addLayout(cutHead);
	cutList = new QVBoxLayout;
	cutList->setSpacing(0);
	v->addLayout(cutList);
	v->addSpacing(6);

	/* Quiet parts, with Tighten ends and Cut out all beside (under, when the panel is narrow) */
	quietHead = new QBoxLayout(QBoxLayout::LeftToRight);
	quietHead->setSpacing(2);
	auto *quietTitle = new QLabel(tr("Quiet parts"), body);
	quietTitle->setObjectName("head");
	tightenLink = link(tr("Tighten ends"), tr("Tighten the ends: trim the quiet at the start and the end"), body);
	cutAllLink = link(tr("Cut out all"), tr("Cut out all the quiet parts"), body);
	auto *links = new QHBoxLayout;
	links->setSpacing(2);
	links->addWidget(tightenLink);
	links->addWidget(cutAllLink);
	quietHead->addWidget(quietTitle, 1);
	quietHead->addLayout(links);
	v->addLayout(quietHead);
	quietList = new QVBoxLayout;
	quietList->setSpacing(0);
	v->addLayout(quietList);
	v->addStretch(1);
	panelScroll->setWidget(body);
	connect(tightenLink, &QPushButton::clicked, this, &ClipEditor::tighten);
	connect(cutAllLink, &QPushButton::clicked, this, [this] {
		ClipEdit e = current();
		int n = 0;
		for (const auto &s : silenceList)
			if (e.cutOut(s.first, s.second))
				n++;
		if (n == 0)
			return;
		apply(e);
		say(n == 1 ? tr("Cut out 1 quiet part") : tr("Cut out %1 quiet parts").arg(n));
	});
	return card;
}

bool ClipEditor::event(QEvent *e)
{
	if (e->type() == static_cast<QEvent::Type>(Kit::TextSizeChanged)) {
		QResizeEvent same(size(), size());
		resizeEvent(&same); /* the panel's width and the title's room */
	}
	return QDialog::event(e);
}

void ClipEditor::resizeEvent(QResizeEvent *e)
{
	QDialog::resizeEvent(e);
	if (titleEdit)
		emit titleEdit->textChanged(titleEdit->text()); /* its room follows the window */
	/* the panel narrows on a small window; its lists scroll */
	const bool narrow = width() < 1200;
	if (panelScroll)
		panelScroll->parentWidget()->setFixedWidth(std::max(narrow ? 272 : 316, Kit::px(narrow ? 272 : 316)));
	if (quietHead)
		quietHead->setDirection(narrow ? QBoxLayout::TopToBottom : QBoxLayout::LeftToRight);
}

bool ClipEditor::eventFilter(QObject *o, QEvent *e)
{
	/* a click anywhere else in the editor leaves a field, keeping what was typed */
	if (e->type() == QEvent::MouseButtonPress) {
		auto *w = qobject_cast<QWidget *>(o);
		auto *field = qobject_cast<QLineEdit *>(QApplication::focusWidget());
		if (w && field && w != field && isAncestorOf(field) && (w == this || isAncestorOf(w)) &&
		    !qobject_cast<QLineEdit *>(w))
			setFocus();
	}
	return QDialog::eventFilter(o, e);
}

void ClipEditor::regainKeys()
{
	/* after a question or a menu the keys come back to the editor, so Space, I, O, X… work at once */
	if (!isVisible())
		return;
	window()->activateWindow();
	if (!hasFocus() && !isAncestorOf(QApplication::focusWidget()))
		setFocus();
}

bool ClipEditor::typing() const
{
	auto *f = qobject_cast<QLineEdit *>(QApplication::focusWidget());
	return f && !f->isReadOnly();
}

void ClipEditor::setCrumbs(const QString &page, const QString &service)
{
	crumbPage = page;
	crumbService = service;
	crumbButton->setText(page + QStringLiteral(" › ") + service);
	crumbButton->setAccessibleName(tr("Back to %1").arg(page));
}

void ClipEditor::readSiblings()
{
	/* the service's clips as Services lists them: the official ones, by number */
	BoothLists booth;
	booth.resolve = [this](const QString &) {
		return recording;
	};
	siblings.clear();
	for (const QJsonValue &v : booth.list(file).value("clips").toArray())
		if (v.toObject().value("state").toString() == "official")
			siblings << v.toObject();
	std::sort(siblings.begin(), siblings.end(), [](const QJsonObject &a, const QJsonObject &b) {
		return a.value("n").toInt() < b.value("n").toInt();
	});
}

void ClipEditor::load(const QJsonObject &c)
{
	stopPlaying();
	clip = c;
	original = ClipEdit::fromJson(clip);
	history.reset(original);
	chosenCut = -1;
	nudgeEdge = -1;
	madeVideo = false;
	listsSignature.clear();
	quietShown = 50;
	index = 0;
	bool found = false;
	for (int i = 0; i < siblings.size(); i++)
		if (siblings[i].value("id").toString() == clipId()) {
			index = i;
			found = true;
		}
	if (!found) {
		/* not official (any more): it is shown alone */
		siblings = {clip};
		index = 0;
	}
	titleEdit->setText(original.title);
	numberLabel->setText(tr("Clip %1 –").arg(clip.value("n").toInt()));
	setWindowTitle(tr("Edit clip %1").arg(clip.value("n").toInt()));
	playhead = original.from;
	timeline->setEdit(original);
	const qint64 len = original.to - original.from;
	const qint64 pad = std::max<qint64>(20000, len / 6);
	const qint64 a = std::max<qint64>(0, original.from - pad);
	const qint64 b = duration > 0 ? std::min(duration, original.to + pad) : original.to + pad;
	if (original.from < loadA || original.to > loadB || (!wave && outline.peaks.isEmpty()))
		loadOutline(a, b);
	timeline->showWhole();
	status->clear();
	if (recording.isEmpty())
		say(tr("The recording isn't on this PC: type new times, or find it"));
	else if (growing)
		say(tr("Still being recorded: what's saved so far can be edited"));
	seek(original.from);
	refresh();
}

void ClipEditor::locateRecording()
{
	recording = path.isEmpty() ? QString() : engine->locate(path);
	frames.clear();
	frameOrder.clear();
	frameBytes = 0;
	if (recording.isEmpty()) {
		duration = 0;
		hasSound = false;
		hasPicture = false;
		growing = false;
		growTimer.stop();
		picture->setNote(
			tr("The recording isn't where OBS saved it:\n%1\n\nNew times can still be typed and saved.")
				.arg(QDir::toNativeSeparators(path.isEmpty() ? file : path)));
		findButton->show();
		timeline->setSoundNote(tr("No sound to show: the recording isn't on this PC"));
		picture->resize(picture->size());
		return;
	}
	findButton->hide();
	picture->setNote(tr("Loading the picture…"));
	probe();
	growing = QFileInfo(recording).lastModified().msecsTo(QDateTime::currentDateTime()) < 30000;
	if (growing)
		growTimer.start();
	timeline->setSoundNote(hasSound ? QString() : tr("This recording has no sound track"));
	if (!hasPicture)
		picture->setNote(tr("This recording has no picture"));
}

void ClipEditor::probe()
{
	QProcess p;
	endWithApp(&p);
	p.start(engine->ffprobe,
		{"-v", "error", "-show_entries", "stream=codec_type,width,height,avg_frame_rate:format=duration", "-of",
		 "json", recording});
	if (!p.waitForFinished(10000)) {
		p.kill();
		return;
	}
	const QJsonObject o = QJsonDocument::fromJson(p.readAllStandardOutput()).object();
	duration = static_cast<qint64>(o.value("format").toObject().value("duration").toString().toDouble() * 1000.0);
	hasSound = false;
	hasPicture = false;
	for (const QJsonValue &v : o.value("streams").toArray()) {
		const QJsonObject s = v.toObject();
		const QString type = s.value("codec_type").toString();
		if (type == "audio")
			hasSound = true;
		if (type != "video" || hasPicture)
			continue;
		hasPicture = true;
		srcW = std::max(16, s.value("width").toInt(1920));
		srcH = std::max(16, s.value("height").toInt(1080));
		const QStringList rate = s.value("avg_frame_rate").toString().split('/');
		if (rate.size() == 2 && rate[1].toDouble() > 0) {
			const double r = rate[0].toDouble() / rate[1].toDouble();
			if (r >= 5 && r <= 240)
				fps = r;
		}
	}
	playH = std::max(2, static_cast<int>(std::lround(double(playW) * srcH / srcW / 2.0)) * 2);
}

void ClipEditor::checkGrowing()
{
	if (recording.isEmpty()) {
		growTimer.stop();
		return;
	}
	const qint64 was = duration;
	probe();
	/* the sound was read to the old end: read on to the new one */
	if (duration > was && hasSound && was > 0 && loadB >= was - 1000)
		readMore(loadA, duration); /* only the new tail; what is drawn stays */
	const bool still = QFileInfo(recording).lastModified().msecsTo(QDateTime::currentDateTime()) < 30000;
	if (growing && !still) {
		growTimer.stop();
		say(tr("The recording has finished: all of it can be edited now"));
	}
	growing = still;
}

void ClipEditor::loadOutline(qint64 a, qint64 b)
{
	for (QProcess *p : {wave.data(), more.data()})
		if (p) {
			p->disconnect(this);
			p->kill();
			p->waitForFinished(1000);
			p->deleteLater();
		}
	wave = nullptr;
	more = nullptr;
	pieces.clear();
	loadA = a;
	loadB = b;
	outline.startMs = a;
	outline.peaks.clear();
	carry = 0;
	carryPeak = 0;
	timeline->setLimits(a, b);
	listsSignature.clear();
	soundKey.clear();
	soundBroken = false;
	if (recording.isEmpty() || !hasSound) {
		overview->update();
		return;
	}
	/* a recording still being written isn't kept: it is another one every few seconds */
	if (!growing)
		soundKey = Peaks::key(recording);
	if (Peaks::load(soundKey, a, b, &outline)) {
		/* after load() has had its say */
		QTimer::singleShot(0, this, [this] { soundDone(); });
		return;
	}
	wave = new QProcess(this);
	connect(wave, &QProcess::readyReadStandardOutput, this, [this] {
		const QByteArray d = wave->read(wave->bytesAvailable() & ~qint64(1));
		outline.addPcm(d, 8000, &carry, &carryPeak);
		if (!paintSoon.isActive())
			paintSoon.start();
	});
	connect(wave, &QProcess::errorOccurred, this, [this](QProcess::ProcessError error) {
		if (error != QProcess::FailedToStart || !wave)
			return;
		wave->deleteLater();
		wave = nullptr;
		pieces.clear();
		soundBroken = true;
		timeline->setSoundNote(tr("No sound to show: FFmpeg couldn't be started (%1)").arg(engine->ffmpeg));
		refresh();
	});
	connect(wave, &QProcess::finished, this, [this, b](int code, QProcess::ExitStatus how) {
		if (!wave)
			return;
		wave->deleteLater();
		wave = nullptr;
		soundBroken = soundBroken || code != 0 || how != QProcess::NormalExit || outline.endMs() < b - kShortMs;
		soundDone();
	});
	endWithApp(wave);
	wave->start(engine->ffmpeg, {"-hide_banner", "-loglevel", "error", "-ss", seconds(a), "-t", seconds(b - a),
				     "-i", recording, "-vn", "-ac", "1", "-ar", "8000", "-f", "s16le", "-"});
}

void ClipEditor::soundDone()
{
	nextPiece();
	timeline->update();
	overview->update();
	refresh();
	keepSound();
	if (status->text().isEmpty()) {
		const qsizetype n = silenceList.size();
		say(n == 0   ? tr("No quiet parts over 1.5 s inside this clip")
		    : n == 1 ? tr("1 quiet part over 1.5 s inside this clip")
			     : tr("%1 quiet parts over 1.5 s inside this clip").arg(n));
	}
}

void ClipEditor::keepSound()
{
	/* all that was asked for has been read, and of the recording as it still is */
	if (wave || more || !pieces.isEmpty() || soundBroken || soundKey.isEmpty() || soundKey != Peaks::key(recording))
		return;
	Outline there;
	if (!Peaks::load(soundKey, loadA, loadB, &there))
		Peaks::save(soundKey, loadB, outline);
}

void ClipEditor::readMore(qint64 a, qint64 b)
{
	/* only the part not read yet, on the side that needs it; what is drawn stays drawn */
	if (a < loadA) {
		pieces.append({a, loadA});
		loadA = a;
	}
	if (b > loadB) {
		pieces.append({loadB, b});
		loadB = b;
	}
	timeline->setLimits(loadA, loadB);
	overview->update();
	if (recording.isEmpty() || !hasSound)
		pieces.clear();
	nextPiece();
}

void ClipEditor::nextPiece()
{
	/* one at a time, and after the first read: its sound goes on the end of the outline */
	if (more || wave || pieces.isEmpty())
		return;
	const auto part = pieces.takeFirst();
	Outline kept;
	if (Peaks::load(soundKey, part.first, part.second, &kept)) {
		addPiece(part.first, part.second, kept.peaks);
		return;
	}
	piece = Outline();
	piece.startMs = part.first;
	pieceCarry = 0;
	pieceCarryPeak = 0;
	more = new QProcess(this);
	connect(more, &QProcess::readyReadStandardOutput, this, [this] {
		piece.addPcm(more->read(more->bytesAvailable() & ~qint64(1)), 8000, &pieceCarry, &pieceCarryPeak);
	});
	connect(more, &QProcess::errorOccurred, this, [this](QProcess::ProcessError error) {
		if (error != QProcess::FailedToStart || !more)
			return;
		more->deleteLater();
		more = nullptr;
		pieces.clear();
		soundBroken = true;
		say(tr("FFmpeg couldn't be started (%1): no more of the sound can be read").arg(engine->ffmpeg));
	});
	connect(more, &QProcess::finished, this, [this, part](int code, QProcess::ExitStatus how) {
		if (!more)
			return;
		more->deleteLater();
		more = nullptr;
		soundBroken = soundBroken || code != 0 || how != QProcess::NormalExit ||
			      piece.endMs() < part.second - kShortMs;
		addPiece(part.first, part.second, piece.peaks);
	});
	endWithApp(more);
	more->start(engine->ffmpeg, {"-hide_banner", "-loglevel", "error", "-ss", seconds(part.first), "-t",
				     seconds(part.second - part.first), "-i", recording, "-vn", "-ac", "1", "-ar",
				     "8000", "-f", "s16le", "-"});
}

void ClipEditor::addPiece(qint64 from, qint64 to, QVector<float> peaks)
{
	/* exactly the piece's length, then before or after what is there */
	const qsizetype n = (to - from) / kPeakMs;
	peaks.resize(n);
	if (outline.peaks.isEmpty()) {
		outline.startMs = from;
		outline.peaks = peaks;
	} else if (to <= outline.startMs) {
		const qsizetype gap = (outline.startMs - to) / kPeakMs;
		QVector<float> joined = peaks;
		joined.resize(n + gap);
		joined += outline.peaks;
		outline.peaks = joined;
		outline.startMs = from;
	} else {
		outline.peaks.resize((from - outline.startMs) / kPeakMs);
		outline.peaks += peaks;
	}
	timeline->update();
	overview->update();
	listsSignature.clear();
	refresh();
	keepSound();
	nextPiece();
}

void ClipEditor::showFrame(qint64 ms)
{
	if (recording.isEmpty() || !hasPicture)
		return;
	const qint64 key = frameOf(ms);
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
	if (wanted < 0 || recording.isEmpty())
		return;
	grabbing = wanted;
	wanted = -1;
	grabber = new QProcess(this);
	/* FFmpeg not there (or not startable): no finished() comes, so the grabber is let go here, or no
	 * picture would ever be asked for again */
	connect(grabber, &QProcess::errorOccurred, this, [this](QProcess::ProcessError error) {
		if (error != QProcess::FailedToStart || !grabber)
			return;
		grabber->deleteLater();
		grabber = nullptr;
		picture->setNote(tr("No picture: FFmpeg couldn't be started (%1)").arg(engine->ffmpeg));
	});
	connect(grabber, &QProcess::finished, this, [this](int code) {
		QProcess *p = grabber;
		if (!p)
			return;
		grabber = nullptr;
		const QImage img = QImage::fromData(p->readAllStandardOutput(), "BMP");
		p->deleteLater();
		const qint64 key = frameOf(grabbing);
		if (code == 0 && !img.isNull()) {
			frames.insert(key, img);
			frameOrder.append(key);
			frameBytes += img.sizeInBytes();
			/* about 150 MB of pictures beside OBS, the oldest go first */
			while (frameBytes > kFrameBytes && frameOrder.size() > 1)
				frameBytes -= frames.take(frameOrder.takeFirst()).sizeInBytes();
			if (!playing() && key == frameOf(playhead))
				picture->setImage(img);
		} else if (frames.isEmpty() && !(duration > 0 && grabbing >= duration)) {
			picture->setNote(
				tr("No picture: FFmpeg couldn't read %1").arg(QDir::toNativeSeparators(recording)));
		}
		if (!playing())
			grabNext();
	});
	endWithApp(grabber);
	grabber->start(engine->ffmpeg,
		       {"-hide_banner", "-loglevel", "error", "-ss", seconds(grabbing), "-i", recording, "-frames:v",
			"1", "-vf", "scale='min(1280,iw)':-2", "-c:v", "bmp", "-f", "image2pipe", "-"});
}

qint64 ClipEditor::frameOf(qint64 ms) const
{
	return std::llround(double(ms) * fps / 1000.0);
}

qint64 ClipEditor::frameMs(qint64 frame) const
{
	return std::llround(double(frame) * 1000.0 / fps);
}

void ClipEditor::seek(qint64 ms, bool showPicture, bool show)
{
	ms = std::max<qint64>(0, duration > 0 ? std::min(ms, duration) : ms);
	playhead = ms;
	if (playing())
		playFrom(ms);
	else if (showPicture)
		showFrame(ms);
	timeline->setPlayhead(ms);
	if (show)
		timeline->follow(ms);
	const ClipEdit &e = current();
	timeLabel->setText(hmsMs(ms));
	sayKeys();
	whereLabel->setText(e.skipAt(ms) >= 0 ? tr("in a cut-out")
			    : ms < e.from     ? tr("%1 before the clip").arg(shortLen(e.from - ms))
			    : ms > e.to       ? tr("%1 after the clip").arg(shortLen(ms - e.to))
					      : tr("%1 into the clip").arg(shortLen(keptBefore(e, ms))));
	backKey->setEnabled(chosenCut >= 0 || e.skipAt(ms) >= 0);
}

/* which of the three can do something at the playhead (the phone's rule, ui/ClipEditor.kt) */
void ClipEditor::sayKeys()
{
	const ClipEdit &e = current();
	startKey->setCan(playhead <= e.to - 1000);
	endKey->setCan(playhead >= e.from + 1000);
	cutKeyB->setCan(playhead >= e.from && playhead < e.to);
}

void ClipEditor::step(int n)
{
	if (playing())
		stopPlaying();
	seek(frameMs(frameOf(playhead) + n));
}

void ClipEditor::nudge(bool start, int frames)
{
	ClipEdit e = current();
	qint64 &edge = start ? e.from : e.to;
	edge = std::max<qint64>(0, frameMs(frameOf(edge) + frames));
	if (e.to - e.from < 1000) {
		say(start ? tr("The start must be a second before the end")
			  : tr("The end must be a second after the start"));
		return;
	}
	if (duration > 0 && e.to > duration) {
		say(tr("The recording ends at %1").arg(hmsMs(duration)));
		return;
	}
	/* holding − or + makes one step to undo, not one a frame */
	const bool merge = nudgeClock.isValid() && nudgeClock.elapsed() < 800 && nudgeEdge == int(start) &&
			   history.canUndo() && !history.canRedo();
	if (merge)
		history.undo();
	const qint64 at = edge;
	apply(e);
	nudgeEdge = int(start);
	nudgeClock.restart();
	seek(at);
	say(start ? tr("Start %1").arg(hmsMs(current().from)) : tr("End %1").arg(hmsMs(current().to)));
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
	nudgeEdge = -1;
	if (record)
		history.push(e);
	if (chosenCut >= current().skips.size())
		chosenCut = -1;
	timeline->setEdit(current());
	/* near the edge of the read sound: read more, so the handle can go further */
	const ClipEdit &cur = current();
	const qint64 pad = 20000;
	qint64 a = loadA, b = loadB;
	if (cur.from < loadA + 2000 && loadA > 0)
		a = std::max<qint64>(0, cur.from - pad);
	if (cur.to > loadB - 2000 && (duration <= 0 || loadB < duration))
		b = duration > 0 ? std::min(duration, cur.to + pad) : cur.to + pad;
	if (a != loadA || b != loadB)
		readMore(a, b);
	seek(playhead, false, false);
	refresh();
}

void ClipEditor::refresh()
{
	const ClipEdit &e = current();
	if (!startEdit->hasFocus())
		startEdit->setText(hmsMs(e.from));
	if (!endEdit->hasFocus())
		endEdit->setText(hmsMs(e.to));
	if (!lengthEdit->hasFocus())
		lengthEdit->setText(shortLen(e.kept()));
	if (!titleEdit->hasFocus() && titleEdit->text().trimmed() != e.title)
		titleEdit->setText(e.title);
	placeLabel->setText(tr("Clip %1 of %2").arg(index + 1).arg(siblings.size()));
	prevKey->setEnabled(index > 0);
	nextKey->setEnabled(index + 1 < siblings.size());
	undoKey->setEnabled(history.canUndo());
	redoKey->setEnabled(history.canRedo());
	resetButton->setVisible(e != original);
	keptLabel->setText(shortLen(e.kept()));
	const bool resized = e.from != original.from || e.to != original.to || e.skips != original.skips;
	wasLabel->setText(resized ? tr("was %1").arg(shortLen(original.kept())) : tr("length of the clip"));
	keptLabel->setAccessibleName(tr("Clip length %1").arg(shortLen(e.kept())));
	sayKeys();
	backKey->setEnabled(chosenCut >= 0 || e.skipAt(playhead) >= 0);
	const bool reading = wave && wave->state() != QProcess::NotRunning;
	tightenKey->setEnabled(hasSound && !recording.isEmpty() && !reading);
	tightenLink->setEnabled(tightenKey->isEnabled());
	playKey->setEnabled(!recording.isEmpty());
	timeline->setEdit(e);
	timeline->setChosen(chosenCut);
	overview->update();
	sayView();
	/* pauses worth cutting out, once the sound is read */
	if (!reading)
		silenceList = hasSound && !recording.isEmpty() ? outline.silences(e) : QList<QPair<qint64, qint64>>();
	cutAllLink->setEnabled(!reading && !silenceList.isEmpty());
	rebuildLists();
}

void ClipEditor::rebuildLists()
{
	/* a held or focused fine step stays under the hand when the list is made again */
	const QWidget *on = QApplication::focusWidget();
	const QString stepKey = on ? on->property("cutKey").toString() : QString();
	const ClipEdit &e = current();
	const bool reading = wave && wave->state() != QProcess::NotRunning;
	QStringList sig{QString::number(chosenCut), QString::number(quietShown), reading ? "r" : "",
			recording.isEmpty() ? "m" : "", hasSound ? "s" : ""};
	for (const auto &s : e.skips)
		sig << QString::number(s.first) + "-" + QString::number(s.second);
	sig << "|";
	for (const auto &s : silenceList)
		sig << QString::number(s.first) + "-" + QString::number(s.second);
	const QString signature = sig.join(',');
	if (signature == listsSignature)
		return;
	listsSignature = signature;
	/* a key Tab is on stays where it was */
	QWidget *had = QApplication::focusWidget();
	const bool inLists = had && panelScroll->isAncestorOf(had) && !qobject_cast<QLineEdit *>(had);
	Kit::clear(cutList);
	Kit::clear(quietList);
	QWidget *body = panelScroll->widget();
	auto row = [&](QVBoxLayout *list, const QString &len, const QString &at, const QString &name, bool sel) {
		auto *r = new QFrame(body);
		r->setObjectName("listRow");
		r->setProperty("sel", sel);
		auto *h = new QHBoxLayout(r);
		h->setContentsMargins(0, 2, 0, 2);
		h->setSpacing(2);
		auto *go = Kit::button(QString(), "row", r);
		go->setAccessibleName(name);
		go->setToolTip(tr("Go there"));
		auto *gh = new QHBoxLayout(go);
		gh->setContentsMargins(4, 0, 4, 0);
		gh->setSpacing(8);
		auto *l1 = new QLabel(len, go);
		l1->setObjectName("rowLen");
		Kit::minSize(l1, 48, 0);
		auto *l2 = new QLabel(at, go);
		l2->setObjectName("rowAt");
		for (QLabel *l : {l1, l2})
			l->setAttribute(Qt::WA_TransparentForMouseEvents);
		gh->addWidget(l1);
		gh->addWidget(l2, 1);
		go->setMinimumWidth(l1->sizeHint().width() + l2->sizeHint().width() + 24);
		h->addWidget(go, 1);
		list->addWidget(r);
		return std::make_pair(r, go);
	};
	auto empty = [&](QVBoxLayout *list, const QString &words) {
		auto *l = new QLabel(words, body);
		l->setObjectName("empty");
		l->setWordWrap(true);
		l->setContentsMargins(4, 4, 4, 4);
		list->addWidget(l);
	};

	cutCount->setText(e.skips.isEmpty() ? QString() : QString::number(e.skips.size()));
	if (e.skips.isEmpty())
		empty(cutList, tr("None. Press Cut out (X) at a part to leave out."));
	for (int i = 0; i < e.skips.size(); i++) {
		const auto s = e.skips[i];
		const QString len = shortLen(s.second - s.first), at = tr("at %1").arg(hmsMs(s.first).left(8));
		auto [r, go] = row(cutList, len, at, tr("Cut-out of %1 %2: go there").arg(len, at), i == chosenCut);
		auto *bring = link(tr("Put back"), tr("Put back the cut-out of %1 %2").arg(len, at), r);
		r->layout()->addWidget(bring);
		connect(go, &QPushButton::clicked, this, [this, i, s] {
			chosenCut = i;
			seek(s.first);
			say(tr("Cut-out of %1 at %2 · Put back puts it back")
				    .arg(lenWords(s.second - s.first), hmsMs(s.first).left(8)));
			refresh();
		});
		connect(bring, &QPushButton::clicked, this, [this, i] {
			chosenCut = i;
			bringBack();
		});
		if (i == chosenCut)
			for (const bool start : {true, false}) {
				const QString name = start ? tr("Its start") : tr("Its end");
				auto *line = new QWidget(cutList->parentWidget());
				auto *h = new QHBoxLayout(line);
				h->setContentsMargins(8, 0, 4, 0);
				h->setSpacing(4);
				auto *l = new QLabel(name + "  " + hmsMs(start ? s.first : s.second).left(10), line);
				l->setObjectName("rowAt");
				h->addWidget(l, 1);
				for (const int by : {-1, 1}) {
					auto *k = new Kit::RoundKey(by < 0 ? "minus" : "add",
								    by < 0 ? tr("%1 one frame earlier").arg(name)
									   : tr("%1 one frame later").arg(name),
								    32, false, line);
					k->setAutoRepeat(true);
					k->setAutoRepeatDelay(400);
					k->setAutoRepeatInterval(70);
					k->setProperty("cutKey", QString::number(start) + QString::number(by));
					connect(k, &QAbstractButton::clicked, this,
						[this, start, by] { nudgeCut(start, by); });
					h->addWidget(k);
				}
				cutList->addWidget(line);
			}
	}

	if (recording.isEmpty())
		empty(quietList, tr("The recording isn't on this PC, so its quiet parts can't be found."));
	else if (!hasSound)
		empty(quietList, tr("This recording has no sound track, so there are no quiet parts."));
	else if (reading)
		empty(quietList, tr("Reading the sound…"));
	else if (silenceList.isEmpty())
		empty(quietList, tr("No quiet parts over 1.5 s inside the clip."));
	/* a long recording can have hundreds: fifty at a time, so the list (and Tab) stays short */
	for (int i = 0; i < std::min<int>(int(silenceList.size()), quietShown); i++) {
		const auto s = silenceList[i];
		const QString len = lenWords(s.second - s.first), at = tr("at %1").arg(hmsMs(s.first).left(8));
		auto [r, go] = row(quietList, len, at, tr("Quiet part of %1 %2: go there").arg(len, at), false);
		auto *listen = link(tr("Listen"), tr("Listen to the quiet part %1").arg(at), r);
		auto *cut = link(tr("Cut out"), tr("Cut out the quiet part %1").arg(at), r);
		r->layout()->addWidget(listen);
		r->layout()->addWidget(cut);
		connect(go, &QPushButton::clicked, this, [this, s] { seek(std::max<qint64>(0, s.first - 1500)); });
		connect(listen, &QPushButton::clicked, this, [this, s] {
			/* from a moment before it, so it is heard as it plays */
			if (playing())
				stopPlaying();
			seek(std::max(current().from, s.first - 1500), true, false); /* play() brings it into view */
			play();
		});
		connect(cut, &QPushButton::clicked, this, [this, s] {
			ClipEdit e = current();
			if (e.cutOut(s.first, s.second)) {
				apply(e);
				say(tr("Cut out %1 of quiet").arg(lenWords(s.second - s.first)));
			}
		});
	}
	if (silenceList.size() > quietShown) {
		auto *more = link(tr("Show %1 more").arg(std::min<qsizetype>(50, silenceList.size() - quietShown)),
				  tr("Show more quiet parts"), body);
		quietList->addWidget(more, 0, Qt::AlignLeft);
		connect(more, &QPushButton::clicked, this, [this] {
			quietShown += 50;
			listsSignature.clear();
			rebuildLists();
		});
	}
	/* shown now, not later from the queue: the rows are there as soon as the lists are */
	for (QVBoxLayout *l : {cutList, quietList})
		for (int i = 0; i < l->count(); i++)
			if (QWidget *wd = l->itemAt(i)->widget(); wd && wd->isHidden())
				wd->show();
	tabOnly(body);
	if (inLists)
		setFocus();
	if (!stepKey.isEmpty())
		for (QWidget *w : cutList->parentWidget()->findChildren<QWidget *>())
			if (w->property("cutKey").toString() == stepKey && !w->isHidden())
				w->setFocus(Qt::TabFocusReason);
}

void ClipEditor::say(const QString &message)
{
	status->setText(message);
	status->setToolTip(message);
}

void ClipEditor::startHere()
{
	ClipEdit e = current();
	if (playhead > e.to - 1000) {
		say(tr("The start must be a second before the end"));
		return;
	}
	e.from = playhead;
	apply(e);
	say(tr("The clip starts at %1").arg(hmsMs(current().from)));
}

void ClipEditor::endHere()
{
	ClipEdit e = current();
	if (playhead < e.from + 1000) {
		say(tr("The end must be a second after the start"));
		return;
	}
	e.to = playhead;
	apply(e);
	say(tr("The clip ends at %1").arg(hmsMs(current().to)));
}

void ClipEditor::cutKey()
{
	ClipEdit e = current();
	const int i = e.newCut(playhead, timeline->viewEnd() - timeline->viewStart());
	if (i < 0) {
		say(i == -1 ? tr("The playhead is outside the clip. Move it into the clip first.")
			    : tr("That would leave almost nothing of the clip."));
		return;
	}
	const auto cut = e.skips[i];
	if (e != current())
		apply(e);
	chosenCut = i;
	refresh();
	say(tr("Cut out %1 · the clip is now %2").arg(lenWords(cut.second - cut.first), shortLen(current().kept())));
}

/* a side of the chosen cut-out dragged to [ms]; let go ([done]), it is one step to undo */
void ClipEditor::dragCut(bool start, qint64 ms, bool done)
{
	if (done) {
		if (dragged && dragged->first != current()) {
			const ClipEdit e = dragged->first;
			const int i = dragged->second;
			dragged.reset();
			apply(e);
			chosenCut = i;
			refresh();
		}
		dragged.reset();
		return;
	}
	ClipEdit e = current();
	const int i = e.moveCut(chosenCut, start, ms);
	if (i < 0)
		return;
	dragged = std::make_unique<QPair<ClipEdit, int>>(e, i);
	timeline->setEdit(e);
	timeline->setChosen(i);
	keptLabel->setText(shortLen(e.kept()));
	showFrame(start ? e.skips[i].first : e.skips[i].second);
}

/* one side of the chosen cut-out, a frame earlier or later */
void ClipEditor::nudgeCut(bool start, int frames)
{
	ClipEdit e = current();
	if (chosenCut < 0 || chosenCut >= e.skips.size())
		return;
	const qint64 was = start ? e.skips[chosenCut].first : e.skips[chosenCut].second;
	const int i = e.moveCut(chosenCut, start, frameMs(frameOf(was) + frames));
	if (i < 0 || e == current())
		return;
	apply(e);
	chosenCut = i;
	refresh();
	seek(start ? current().skips[i].first : current().skips[i].second);
}

void ClipEditor::stepHistory(bool on)
{
	const auto chosen = current().skips.value(chosenCut, {-1, -1});
	const bool had = chosenCut >= 0;
	const ClipEdit e = on ? history.redo() : history.undo();
	chosenCut = -1;
	if (had)
		for (int i = 0; i < e.skips.size(); i++)
			if (e.skips[i].first < chosen.second && e.skips[i].second > chosen.first)
				chosenCut = i;
	apply(e, false);
}

void ClipEditor::bringBack()
{
	ClipEdit e = current();
	const qint64 at = chosenCut >= 0 && chosenCut < e.skips.size()
				  ? (e.skips[chosenCut].first + e.skips[chosenCut].second) / 2
				  : playhead;
	const int i = e.skipAt(at);
	if (i < 0) {
		say(tr("Choose a cut-out first: click it, or move the playhead onto it"));
		return;
	}
	const qint64 len = e.skips[i].second - e.skips[i].first;
	if (e.bringBack(at)) {
		chosenCut = -1;
		apply(e);
		say(tr("Put back · the clip is now %1").arg(shortLen(current().kept())));
	}
}

void ClipEditor::tighten()
{
	const ClipEdit e = outline.tighten(current());
	if (e == current()) {
		say(tr("Already tight"));
		return;
	}
	const qint64 cut = current().kept() - e.kept();
	apply(e);
	seek(current().from);
	say(tr("Trimmed %1 of quiet at the ends").arg(lenWords(cut)));
}

/* "Whole recording" from the clip, "Whole clip" from anywhere else (the phone's one chip) */
void ClipEditor::sayView()
{
	const bool clipShown = timeline->atClip();
	wholeButton->setText(clipShown ? tr("Whole recording") : tr("Whole clip"));
	wholeButton->setEnabled(!clipShown || (!recording.isEmpty() && duration > 0));
}

void ClipEditor::toggleWhole()
{
	if (!timeline->atClip() || recording.isEmpty() || duration <= 0) {
		timeline->showWhole();
		return;
	}
	readMore(0, duration);
	timeline->setView(0, duration);
}

void ClipEditor::centrePlayhead()
{
	/* the sound either side of the playhead is read first, where the recording has it */
	const qint64 span = timeline->viewEnd() - timeline->viewStart();
	const qint64 a = std::max<qint64>(0, playhead - span / 2), end = playhead + (span - span / 2);
	const qint64 b = duration > 0 ? std::min(duration, end) : loadB;
	if (!recording.isEmpty() && (a < loadA || b > loadB))
		readMore(a, b);
	timeline->centre();
}

void ClipEditor::zoomBy(double factor)
{
	/* about the playhead when it can be seen, else about the middle */
	const qint64 a = timeline->viewStart(), b = timeline->viewEnd();
	timeline->zoomAbout(factor, playhead >= a && playhead <= b ? playhead : (a + b) / 2);
}

void ClipEditor::typed(QLineEdit *which)
{
	const qint64 ms = parseHms(which->text());
	ClipEdit e = current();
	/* the field shows the clip's time again, in full, whatever was typed */
	auto shown = [this, which] {
		const ClipEdit &c = current();
		which->setText(which == startEdit ? hmsMs(c.from)
			       : which == endEdit ? hmsMs(c.to)
						  : shortLen(c.kept()));
	};
	if (ms < 0) {
		say(tr("Type a time like 01:02:03.500"));
		shown();
		return;
	}
	if (which == startEdit)
		e.from = ms;
	else if (which == endEdit)
		e.to = ms;
	else
		e.to = e.from + ms + (e.to - e.from - e.kept()); /* the length plays; its cut-outs stay */
	if (e.to - e.from < 1000) {
		say(tr("That leaves less than a second"));
		shown();
		return;
	}
	if (duration > 0 && e.to > duration) {
		say(tr("The recording is only %1 long").arg(hmsMs(duration)));
		shown();
		return;
	}
	apply(e);
	shown();
	seek(which == startEdit ? e.from : e.to);
	say(which == startEdit ? tr("The clip starts at %1").arg(hmsMs(current().from))
			       : tr("The clip ends at %1").arg(hmsMs(current().to)));
}

int ClipEditor::askToSave(const QString &question)
{
	if (!changed())
		return QMessageBox::Discard;
	stopPlaying();
	QMessageBox box(this);
	box.setWindowTitle(tr("Unsaved changes"));
	box.setText(question);
	box.setInformativeText(tr("Its new times and name aren't saved to the booth list yet."));
	auto *yes = box.addButton(tr("Save"), QMessageBox::AcceptRole);
	auto *no = box.addButton(tr("Don't save"), QMessageBox::DestructiveRole);
	auto *stay = box.addButton(tr("Stay"), QMessageBox::RejectRole);
	box.setDefaultButton(yes);
	box.setEscapeButton(stay);
	Kit::dressBox(&box, "edit", Kit::sec, Kit::onSec, yes);
	box.exec();
	regainKeys();
	return box.clickedButton() == yes  ? QMessageBox::Save
	       : box.clickedButton() == no ? QMessageBox::Discard
					   : QMessageBox::Cancel;
}

int ClipEditor::askWhichToKeep(const ClipEdit &theirs)
{
	stopPlaying();
	QMessageBox box(this);
	box.setWindowTitle(tr("This clip was changed on another device"));
	box.setText(tr("This clip was changed on another device"));
	QString words = tr("It now runs from %1 to %2.").arg(hmsMs(theirs.from).left(8), hmsMs(theirs.to).left(8));
	if (theirs.title != current().title)
		words = tr("It is now called “%1” and runs from %2 to %3.")
				.arg(theirs.title, hmsMs(theirs.from).left(8), hmsMs(theirs.to).left(8));
	box.setInformativeText(words + " " + tr("Which one do you want to keep?"));
	auto *mine = box.addButton(tr("Keep mine"), QMessageBox::AcceptRole);
	auto *other = box.addButton(tr("Use theirs"), QMessageBox::DestructiveRole);
	auto *stay = box.addButton(tr("Stay"), QMessageBox::RejectRole);
	box.setDefaultButton(mine);
	box.setEscapeButton(stay);
	Kit::dressBox(&box, "phone", Kit::sec, Kit::onSec, mine);
	box.exec();
	regainKeys();
	return box.clickedButton() == mine    ? QMessageBox::Save
	       : box.clickedButton() == other ? QMessageBox::Discard
					      : QMessageBox::Cancel;
}

bool ClipEditor::save(bool makeVideo)
{
	stopPlaying();
	/* no video without the recording: asked before anything is written */
	if (makeVideo && (path.isEmpty() || engine->locate(path).isEmpty())) {
		QMessageBox::warning(this, tr("Couldn't save"),
				     tr("The recording isn't where OBS saved it, so its video can't be extracted. Use "
					"Find recording… first; Save only keeps the new times."));
		regainKeys();
		return false;
	}
	BoothLists booth; /* fresh: the plugin or a phone may have changed the list */
	booth.resolve = [this](const QString &) {
		return recording;
	};
	const QString id = clipId();
	QJsonObject now;
	for (const QJsonValue &v : booth.list(file).value("clips").toArray())
		if (v.toObject().value("id").toString() == id)
			now = v.toObject();
	if (now.isEmpty()) {
		QMessageBox::warning(this, tr("Clip not found"),
				     tr("This clip isn't on the booth list any more, so it can't be saved."));
		regainKeys();
		return false;
	}
	/* changed on a phone while open here (only what the editor edits counts: times, name, cut-outs) */
	const ClipEdit theirs = ClipEdit::fromJson(now);
	bool write = current() != original;
	if (theirs != original && theirs == current()) {
		/* the same change made there: nothing to ask, nothing to write */
		original = theirs;
		clip = now;
		write = false;
	} else if (theirs != original) {
		if (current() == original) {
			/* nothing edited here: theirs is taken as it is, and nothing of ours is written */
			original = theirs;
			clip = now;
			history.reset(theirs);
			timeline->setEdit(theirs);
			seek(playhead, false, false);
			refresh();
			say(tr("This clip was changed on another device: the newer times are used"));
			write = false;
		} else {
			const int answer = askWhichToKeep(theirs);
			if (answer == QMessageBox::Cancel)
				return false;
			if (answer == QMessageBox::Discard) {
				/* theirs, as one step to undo; nothing is saved until save is pressed again */
				original = theirs;
				clip = now;
				apply(theirs);
				say(tr("Their times are shown: press save to keep them, or undo for yours"));
				return false;
			}
		}
	}
	const BoothActor me{"clip-cutter", tr("Clip Cutter"), true};
	QJsonObject out;
	QString err;
	if (write)
		err = booth.suggest(file, me, current().applyTo(now), &out);
	if (!err.isEmpty()) {
		QMessageBox::warning(this, tr("Couldn't save"),
				     err == "unknown_recording"
					     ? tr("The recording isn't where OBS saved it. Use Find recording… first.")
					     : tr("The booth list said: %1").arg(err));
		regainKeys();
		return false;
	}
	if (write) {
		original = current();
		clip = original.applyTo(now);
	}
	if (makeVideo)
		err = booth.request(file, me, id, {}, &out);
	engine->tick();
	if (!err.isEmpty()) {
		/* the times are on the list now; only the video didn't happen, and that is what is said */
		if (write)
			emit saved(id, false);
		QMessageBox::warning(
			this, tr("Video not extracted"),
			(write ? tr("The new times are saved, but the video couldn't be extracted: %1")
			       : tr("The video couldn't be extracted: %1"))
				.arg(err == "unknown_recording" ? tr("the recording isn't where OBS saved it") : err));
		regainKeys();
		refresh();
		return false;
	}
	emit saved(id, makeVideo);
	return true;
}

void ClipEditor::saveOnly()
{
	if (!changed()) {
		say(tr("Nothing to save: nothing has changed"));
		return;
	}
	if (save(false))
		accept();
}

void ClipEditor::saveAndNext()
{
	if (index + 1 >= siblings.size()) {
		say(tr("This is the session's last clip"));
		return;
	}
	if (changed() && !save(false))
		return;
	readSiblings();
	goTo(index + 1);
}

void ClipEditor::saveAndExtract()
{
	if (save(true)) {
		madeVideo = true;
		accept();
	}
}

void ClipEditor::goTo(int place)
{
	if (place < 0 || place >= siblings.size() || place == index)
		return;
	const QString target = siblings[place].value("id").toString();
	const int answer = askToSave(tr("Save the changes to clip %1 first?").arg(clip.value("n").toInt()));
	if (answer == QMessageBox::Cancel || (answer == QMessageBox::Save && !save(false)))
		return;
	readSiblings();
	for (const QJsonObject &s : siblings)
		if (s.value("id").toString() == target) {
			load(s);
			emit moved(clipId());
			return;
		}
}

void ClipEditor::openMenu()
{
	QMenu m(this);
	auto *only = m.addAction(tr("Save only") + "\t" +
					 QKeySequence(QKeySequence::Save).toString(QKeySequence::NativeText),
				 this, &ClipEditor::saveOnly);
	only->setEnabled(changed());
	auto *next = m.addAction(tr("Save and next clip"), this, &ClipEditor::saveAndNext);
	next->setEnabled(index + 1 < siblings.size());
	m.addSeparator();
	m.addAction(tr("Cancel") + "\t" + tr("Esc"), this, &ClipEditor::reject);
	const QSize s = m.sizeHint();
	m.exec(moreButton->mapToGlobal(QPoint(moreButton->width() - s.width(), moreButton->height() + 4)));
	regainKeys();
}

void ClipEditor::reject()
{
	const int answer = askToSave(tr("Save the changes to clip %1?").arg(clip.value("n").toInt()));
	if (answer == QMessageBox::Cancel || (answer == QMessageBox::Save && !save(false)))
		return;
	QDialog::reject();
}

void ClipEditor::done(int r)
{
	stopPlaying();
	emit closing(clipId(), madeVideo);
	QDialog::done(r);
}

void ClipEditor::keyPressEvent(QKeyEvent *e)
{
	auto *field = qobject_cast<QLineEdit *>(QApplication::focusWidget());
	if (e->key() == Qt::Key_Return || e->key() == Qt::Key_Enter) {
		/* Enter keeps what was typed in a field, and presses a key Tab is on */
		if (field)
			setFocus();
		else if (auto *b = qobject_cast<QAbstractButton *>(QApplication::focusWidget()); b && isAncestorOf(b))
			b->animateClick();
		return;
	}
	if (e->key() == Qt::Key_Escape) {
		/* Esc puts a field back, lets go of a chosen cut-out, then closes */
		if (field) {
			if (field == titleEdit)
				titleEdit->setText(current().title);
			field->setModified(false);
			setFocus();
			refresh();
		} else if (chosenCut >= 0) {
			chosenCut = -1;
			refresh();
		} else {
			reject();
		}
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
	if (recording.isEmpty()) {
		say(tr("Nothing to play: the recording isn't on this PC"));
		return;
	}
	const ClipEdit &e = current();
	qint64 from = playhead;
	if (from < e.from || from >= e.to - 100)
		from = e.from;
	playKey->setGlyph("pause");
	playKey->setAccessibleName(tr("Pause (Space)"));
	playKey->setToolTip(playKey->accessibleName());
	playTimer.start();
	playFrom(from);
	/* in view on the press itself, before the picture and sound have come */
	timeline->setPlayhead(playhead);
	timeline->reveal(playhead);
}

void ClipEditor::playFrom(qint64 ms)
{
	/* a cut-out is skipped */
	const int s = current().skipAt(ms);
	if (s >= 0)
		ms = current().skips[s].second;
	/* at the end (a cut-out reaching it): nothing more to play; FFmpeg would give no picture there */
	if (ms >= current().to) {
		stopPlaying();
		seek(current().to);
		return;
	}
	for (QProcess *p : {video.data(), audio.data()})
		if (p) {
			p->disconnect(this);
			p->kill();
			p->waitForFinished(500);
			p->deleteLater();
		}
	video = nullptr;
	audio = nullptr;
	sink->stop();
	videoBuf.clear();
	playStart = ms;
	playhead = ms;
	clock.invalidate();
	/* the sound first, so a picture that never comes can fall back on it */
	if (hasSound && sink->start()) {
		audio = new QProcess(this);
		connect(audio, &QProcess::readyReadStandardOutput, this, &ClipEditor::onAudio);
		connect(audio, &QProcess::errorOccurred, this, [this](QProcess::ProcessError error) {
			if (error != QProcess::FailedToStart || !audio)
				return;
			audio->deleteLater();
			audio = nullptr;
			sink->stop(); /* the picture plays on; with none, the time already runs */
		});
		endWithApp(audio);
		audio->start(engine->ffmpeg, {"-hide_banner", "-loglevel", "error", "-re", "-ss", seconds(ms), "-i",
					      recording, "-vn", "-ac", "2", "-ar", "48000", "-f", "s16le", "-"});
	} else if (hasSound) {
#ifdef _WIN32
		say(tr("No sound device: the picture plays without sound"));
#else
		say(tr("Sound plays on Windows only"));
#endif
	}
	if (!playing())
		return;
	if (hasPicture) {
		video = new QProcess(this);
		connect(video, &QProcess::readyReadStandardOutput, this, &ClipEditor::onVideo);
		/* the picture ended or never started without a frame: the time runs on the sound, or
		 * playing stops; it never waits for ever */
		auto noPicture = [this] {
			if (!video)
				return;
			video->deleteLater();
			video = nullptr;
			if (clock.isValid() || !playing())
				return;
			if (audio && audio->state() != QProcess::NotRunning) {
				clock.start();
			} else {
				stopPlaying();
				say(tr("Nothing to play from here: FFmpeg gave no picture"));
			}
		};
		connect(video, &QProcess::finished, this, noPicture);
		connect(video, &QProcess::errorOccurred, this, [noPicture](QProcess::ProcessError error) {
			if (error == QProcess::FailedToStart)
				noPicture();
		});
		endWithApp(video);
		video->start(engine->ffmpeg,
			     {"-hide_banner", "-loglevel", "error", "-re", "-ss", seconds(ms), "-i", recording, "-an",
			      "-vf", QString("fps=25,scale=%1:%2").arg(playW).arg(playH), "-pix_fmt", "rgb24", "-f",
			      "rawvideo", "-"});
	} else {
		clock.start(); /* nothing to wait for: the time runs from now */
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
	if (!sink->isOpen()) {
		/* the sound device went: the picture plays on without it */
		audio->disconnect(this);
		audio->kill();
		audio->deleteLater();
		audio = nullptr;
		say(tr("No sound device: the picture plays without sound"));
		if (!video && !clock.isValid())
			stopPlaying();
	}
}

void ClipEditor::tickPlay()
{
	if (!clock.isValid())
		return;
	const ClipEdit &e = current();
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
	if (!timeline->busy())
		timeline->follow(t, true);
	timeLabel->setText(hmsMs(t));
	sayKeys();
	whereLabel->setText(tr("%1 into the clip").arg(shortLen(keptBefore(e, t))));
}

void ClipEditor::stopPlaying()
{
	if (!playTimer.isActive() && !video && !audio)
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
	if (playKey) {
		playKey->setGlyph("play");
		playKey->setAccessibleName(tr("Play (Space)"));
		playKey->setToolTip(playKey->accessibleName());
	}
	if (picture)
		showFrame(playhead);
}
