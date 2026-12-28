/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "desk-dock.hpp"
#include "ui-kit.hpp"

#include <obs-frontend-api.h>
#include <obs-module.h>

#include <QAccessible>
#include <QApplication>
#include <QDateTime>
#include <QDialog>
#include <QFrame>
#include <QGridLayout>
#include <QHBoxLayout>
#include <QKeyEvent>
#include <QLabel>
#include <QLayout>
#include <QMessageBox>
#include <QPainter>
#include <QPainterPath>
#include <QPlainTextEdit>
#include <QPushButton>
#include <QRegularExpression>
#include <QScreen>
#include <QScrollArea>
#include <QScrollBar>
#include <QTextDocument>
#include <QTimer>
#include <QVBoxLayout>
#include <QWindow>

namespace {

/* As many lines as the PC side keeps (500 messages), plus room for day lines and notes. */
constexpr int kMaxRows = 600;
/* the same sender again within this long: no name over the bubble */
constexpr qint64 kRunMs = 5 * 60 * 1000;
/* what a line in the chat is */
enum Kind { Bubble = 1, Note = 2, ClipRun = 3, Day = 4 };

QString text(const char *key)
{
	return QString::fromUtf8(obs_module_text(key));
}

QColor mix(const QColor &a, const QColor &b, double t)
{
	return QColor::fromRgbF(float(a.redF() + (b.redF() - a.redF()) * t),
				float(a.greenF() + (b.greenF() - a.greenF()) * t),
				float(a.blueF() + (b.blueF() - a.blueF()) * t));
}

bool lightNow = false;

/* a stable number for a name, so it has the same colour in every window and after a restart */
uint nameHash(const QString &name)
{
	uint h = 2166136261u;
	for (const QChar c : name.trimmed())
		h = (h ^ c.unicode()) * 16777619u;
	return h;
}

/* The arrow on the send key (Material "send"). */
QPixmap sendGlyph(const QColor &c, int size, qreal dpr)
{
	QPixmap pm(QSize(size, size) * dpr);
	pm.setDevicePixelRatio(dpr);
	pm.fill(Qt::transparent);
	QPainter p(&pm);
	p.setRenderHint(QPainter::Antialiasing);
	p.scale(size / 24.0, size / 24.0);
	QPainterPath path;
	path.moveTo(3.4, 20.4);
	path.lineTo(20.85, 12.92);
	path.cubicTo(21.66, 12.57, 21.66, 11.43, 20.85, 11.08);
	path.lineTo(3.4, 3.6);
	path.cubicTo(2.74, 3.31, 2.01, 3.8, 2.01, 4.51);
	path.lineTo(2.0, 9.12);
	path.cubicTo(2.0, 9.62, 2.37, 10.05, 2.87, 10.11);
	path.lineTo(17.0, 12.0);
	path.lineTo(2.87, 13.88);
	path.cubicTo(2.37, 13.95, 2.0, 14.38, 2.0, 14.88);
	path.lineTo(2.01, 19.49);
	path.cubicTo(2.01, 20.2, 2.74, 20.69, 3.4, 20.4);
	path.closeSubpath();
	p.fillPath(path, c);
	return pm;
}

/* OBS's main window: its screen, and where the font is read */
QWidget *obsWindow()
{
	return static_cast<QWidget *>(obs_frontend_get_main_window());
}

/* "10pt" or "13px", as the font gives it, scaled (never under 7) */
QString sizeText(const QFont &f, double scale = 1.0)
{
	if (f.pixelSize() > 0)
		return QString::number(qMax(7, qRound(f.pixelSize() * scale))) + QStringLiteral("px");
	const double pt = f.pointSizeF() > 0 ? f.pointSizeF() : 9.0;
	return QString::number(scale < 1.0 ? qMax(qMin(7.0, pt), pt * scale) : pt, 'g', 4) + QStringLiteral("pt");
}

/* Keeps one window of ours within the free part of its screen (without the taskbar), title bar and
 * frame included: when it shows, changes size, moves to another screen or the screen changes. */
class OnScreen : public QObject {
public:
	/* how far a fit may move the window: not at all, up or down (while it is being dragged), or both ways */
	enum Move { Stay, UpDown, Both };

	OnScreen(QWidget *w, const QSize &l) : QObject(w), least(l) { w->installEventFilter(this); }

	void fit(Move move, QScreen *screen = nullptr)
	{
		auto *w = static_cast<QWidget *>(parent());
		if (!screen)
			screen = w->screen();
		if (!screen || busy)
			return;
		busy = true;
		const QRect free = screen->availableGeometry();
		const QRect frame = w->frameGeometry();
		const QSize edges = (frame.size() - w->size()).expandedTo(QSize(0, 0));
		const QSize room = free.size() - edges;
		if (least.isValid())
			w->setMinimumSize(least.boundedTo(room));
		const QSize size = w->size().boundedTo(room);
		if (size != w->size()) {
			/* a question box fixes its own size */
			if (w->minimumSize() == w->maximumSize())
				w->setFixedSize(size);
			else
				w->resize(size);
		}
		if (move != Stay) {
			const QSize outer = size + edges;
			QPoint to = frame.topLeft();
			if (move == Both)
				to.setX(qBound(free.left(), to.x(), free.left() + free.width() - outer.width()));
			to.setY(qBound(free.top(), to.y(), free.top() + free.height() - outer.height()));
			if (to != frame.topLeft())
				w->move(to);
		}
		busy = false;
	}

	/* over the middle of OBS's window, on its screen */
	void place()
	{
		auto *w = static_cast<QWidget *>(parent());
		QWidget *main = obsWindow();
		QScreen *screen = main ? main->screen() : w->screen();
		if (main && screen) {
			fit(Stay, screen);
			const QRect over = main->isVisible() ? main->frameGeometry() : screen->availableGeometry();
			w->move(over.center() - QPoint(w->frameGeometry().width(), w->frameGeometry().height()) / 2);
		}
		fit(Both, screen);
	}

protected:
	bool eventFilter(QObject *obj, QEvent *event) override
	{
		if (obj != parent())
			return false;
		if (event->type() == QEvent::Show) {
			watch();
			/* placed when it opens, not again when it comes back from the taskbar */
			later(Both, !shown);
			shown = true;
		} else if (event->type() == QEvent::Resize) {
			/* a question box grows by itself: up if it now reaches past the bottom */
			auto *w = static_cast<QWidget *>(parent());
			later(w->minimumSize() == w->maximumSize() ? UpDown : Stay);
		}
		return false;
	}

private:
	void later(Move move, bool opening = false)
	{
		QMetaObject::invokeMethod(
			this,
			[this, move, opening] {
				if (opening)
					place();
				else
					fit(move);
			},
			Qt::QueuedConnection);
	}
	void watch()
	{
		QWindow *window = static_cast<QWidget *>(parent())->windowHandle();
		if (!window || watched)
			return;
		watched = true;
		connect(window, &QWindow::screenChanged, this, [this](QScreen *s) {
			watchScreen(s);
			later(UpDown);
		});
		watchScreen(window->screen());
	}
	/* its free part or the display scaling changes */
	void watchScreen(QScreen *s)
	{
		for (const QMetaObject::Connection &c : std::as_const(screenSignals))
			disconnect(c);
		screenSignals.clear();
		if (!s)
			return;
		screenSignals << connect(s, &QScreen::availableGeometryChanged, this, [this] { later(Both); })
			      << connect(s, &QScreen::logicalDotsPerInchChanged, this, [this] { later(Both); });
	}

	QSize least;
	QList<QMetaObject::Connection> screenSignals;
	bool watched = false;
	bool shown = false;
	bool busy = false;
};

/* Watches one window for OBS changing its theme, and restyles it once the palette has changed. */
class Follower : public QObject {
public:
	Follower(QWidget *w, std::function<void()> r) : QObject(w), restyle(std::move(r)), last(signature())
	{
		w->installEventFilter(this);
	}

protected:
	bool eventFilter(QObject *obj, QEvent *event) override
	{
		const QEvent::Type t = event->type();
		if (obj == parent() && !pending &&
		    (t == QEvent::ApplicationPaletteChange || t == QEvent::ThemeChange || t == QEvent::StyleChange ||
		     t == QEvent::FontChange || t == QEvent::ApplicationFontChange)) {
			/* OBS sets its palette and its style sheet one after the other: look once both are in */
			pending = true;
			QMetaObject::invokeMethod(this, [this] { check(); }, Qt::QueuedConnection);
		}
		return false;
	}

private:
	static QString signature()
	{
		const QPalette p = QApplication::palette();
		return p.color(QPalette::Window).name() + p.color(QPalette::WindowText).name() +
		       p.color(QPalette::Base).name() + p.color(QPalette::Text).name() + ObsLook::font().toString();
	}
	void check()
	{
		pending = false;
		const QString now = signature();
		if (now == last)
			return;
		last = now;
		ObsLook::sync();
		restyle();
	}

	std::function<void()> restyle;
	QString last;
	bool pending = false;
};

/* The title bar's ✕ on a question box answers as its Escape key (Deny): Qt closes the box without
 * saying so. A box the server takes away (dismissBox) answers nothing. */
class CloseIsEscape : public QObject {
public:
	explicit CloseIsEscape(QMessageBox *box) : QObject(box) { box->installEventFilter(this); }

protected:
	bool eventFilter(QObject *obj, QEvent *event) override
	{
		auto *box = static_cast<QMessageBox *>(parent());
		if (obj == box && event->type() == QEvent::Close && !box->clickedButton() &&
		    !box->property("answered").toBool()) {
			box->setProperty("answered", true);
			if (QAbstractButton *escape = box->escapeButton())
				emit box->buttonClicked(escape);
		}
		return false;
	}
};

/* Lays its keys out in rows, starting a new row when the next one doesn't fit (the quick replies
 * in a narrow dock). */
class FlowLayout : public QLayout {
public:
	explicit FlowLayout(QWidget *parent) : QLayout(parent) { setContentsMargins(0, 0, 0, 0); }
	~FlowLayout() override
	{
		while (QLayoutItem *i = takeAt(0))
			delete i;
	}
	void addItem(QLayoutItem *item) override { items << item; }
	int count() const override { return int(items.size()); }
	QLayoutItem *itemAt(int i) const override { return i >= 0 && i < items.size() ? items.at(i) : nullptr; }
	QLayoutItem *takeAt(int i) override { return i >= 0 && i < items.size() ? items.takeAt(i) : nullptr; }
	Qt::Orientations expandingDirections() const override { return {}; }
	bool hasHeightForWidth() const override { return true; }
	int heightForWidth(int w) const override { return place(QRect(0, 0, w, 0), false); }
	void setGeometry(const QRect &r) override
	{
		QLayout::setGeometry(r);
		place(r, true);
	}
	QSize sizeHint() const override { return minimumSize(); }
	QSize minimumSize() const override
	{
		QSize s;
		for (QLayoutItem *i : items)
			s = s.expandedTo(i->minimumSize());
		return s;
	}

private:
	int place(const QRect &r, bool apply) const
	{
		const int gap = 6;
		int x = r.x(), y = r.y(), rowH = 0;
		for (QLayoutItem *i : items) {
			const QSize s = i->sizeHint();
			if (x > r.x() && x + s.width() > r.right() + 1) {
				x = r.x();
				y += rowH + gap;
				rowH = 0;
			}
			if (apply)
				i->setGeometry(QRect(QPoint(x, y), s));
			x += s.width() + gap;
			rowH = qMax(rowH, s.height());
		}
		return y + rowH - r.y();
	}

	QList<QLayoutItem *> items;
};

/* The initials of who is connected, overlapping, in each person's colour. */
class Faces : public QWidget {
public:
	explicit Faces(QWidget *parent) : QWidget(parent) { setAttribute(Qt::WA_TransparentForMouseEvents); }
	void setNames(const QStringList &n)
	{
		names = n;
		updateGeometry();
		update();
	}
	QSize sizeHint() const override
	{
		const int n = int(qMin<qsizetype>(names.size(), 3));
		return {n ? kSize + (n - 1) * kStep + 2 : 0, kSize + 2};
	}

protected:
	void paintEvent(QPaintEvent *) override
	{
		QPainter p(this);
		p.setRenderHint(QPainter::Antialiasing);
		const int n = int(qMin<qsizetype>(names.size(), 3));
		for (int i = 0; i < n; i++) {
			const QRectF r(1 + i * kStep, 1, kSize, kSize);
			/* a ring in the ground's colour keeps overlapping initials apart */
			p.setPen(QPen(Kit::surface, 2));
			p.setBrush(Qt::NoBrush);
			p.drawEllipse(r.adjusted(-1, -1, 1, 1));
			if (i == 2 && names.size() > 3) {
				/* more than three: the last says how many more */
				p.setPen(Qt::NoPen);
				p.setBrush(Kit::control);
				p.drawEllipse(r);
				QFont f = font();
				f.setBold(true);
				p.setFont(f);
				p.setPen(Kit::text);
				p.drawText(r, Qt::AlignCenter, QStringLiteral("+%1").arg(names.size() - 2));
			} else {
				p.drawPixmap(r.topLeft(), ObsLook::face(names.at(i), kSize, devicePixelRatioF()));
			}
		}
	}

private:
	static constexpr int kSize = 28;
	static constexpr int kStep = 19;
	QStringList names;
};

QString dayLabel(const QDate &d)
{
	const QDate today = QDate::currentDate();
	if (d == today)
		return text("OBSDirector.Desk.Today");
	if (d == today.addDays(-1))
		return text("OBSDirector.Desk.Yesterday");
	return QLocale().toString(d, QStringLiteral("d MMMM yyyy"));
}

/*
 * The chat's style: grounds and text from OBS's palette (via Kit's colours, set by ObsLook), the
 * blue only on the desk's own bubbles and the keys. Every word is OBS's own size; only the times
 * and the day lines are a little smaller.
 */
QString chatStyle()
{
	const QFont f = ObsLook::font();
	/* {key} and {half} first, then the two sizes */
	return ObsLook::atObsSize(Kit::sheet(R"(
QWidget { font-size: %1; }
QMenu::item { font-size: %1; }
QToolTip { font-size: %1; }
DeskDock { background: {ground}; }
QWidget#head { background: {surface}; border-bottom: 1px solid {divider}; }
QLabel#count { color: {text}; font-weight: 600; font-size: %1; }
QLabel#who { color: {text2}; font-size: %1; }
QScrollArea, QWidget#chat { background: {ground}; border: none; }
QLabel#empty { color: {text2}; font-size: %1; }
QFrame#in { background: {surface2}; border: 1px solid {cardEdge}; border-radius: 14px; border-bottom-left-radius: 4px; }
QFrame#out { background: {bt}; border: none; border-radius: 14px; border-bottom-right-radius: 4px; }
QLabel#name { font-weight: 600; font-size: %1; background: transparent; }
QLabel#body { color: {text}; font-size: %1; background: transparent; }
QFrame#out QLabel#body { color: {onBt}; }
QLabel#time { color: {muted}; font-size: %2; background: transparent; }
QFrame#out QLabel#time { color: {onBt}; }
QLabel#note { color: {muted}; font-size: %1; background: transparent; padding: 2px 8px; }
QLabel#day { color: {muted}; font-size: %2; font-weight: 600; background: transparent; padding: 2px 8px; }
QPushButton#fold { background: transparent; color: {blue}; border: none; font-size: %1; font-weight: 600;
	padding: 2px 8px; min-height: 0; }
QPushButton#fold:hover { text-decoration: underline; }
QPushButton#newer { background: {blue}; color: {onBlue}; border: none; border-radius: {half}px; padding: 0 14px;
	min-height: {key}px; max-height: {key}px;
	font-size: %1; font-weight: 700; }
QWidget#bar { background: {ground}; }
QPushButton#reply { background: transparent; color: {text}; border: 1px solid {line}; border-radius: 10px;
	padding: 5px 11px; font-size: %1; }
QPushButton#reply:hover { background: {control}; }
QPlainTextEdit#input { background: {field}; color: {text}; border: 1px solid {line}; border-radius: 20px;
	padding: 5px 12px; font-size: %1; selection-background-color: {bt}; selection-color: {onBt}; }
QPlainTextEdit#input:focus { border-color: {blue}; }
QPushButton#send { background: {blue}; border: none; border-radius: 20px; min-width: 40px; max-width: 40px;
	min-height: 40px; max-height: 40px; }
QPushButton#send:hover { background: {blueHover}; }
QPushButton#send:disabled { background: {control}; }
QPushButton:focus { outline: none; border: 2px solid {text}; }
QScrollBar:vertical { background: transparent; width: 10px; margin: 2px; }
QScrollBar::handle:vertical { background: {line}; border-radius: 3px; min-height: 30px; }
QScrollBar::add-line, QScrollBar::sub-line { height: 0; width: 0; }
QScrollBar::add-page, QScrollBar::sub-page { background: transparent; }
)"))
		.arg(sizeText(f), sizeText(f, 0.85));
}

/* a line in the chat, centred */
QWidget *centred(QWidget *parent, QWidget *middle)
{
	auto *row = new QWidget(parent);
	auto *h = new QHBoxLayout(row);
	h->setContentsMargins(0, 0, 0, 0);
	h->addStretch(1);
	middle->setParent(row);
	h->addWidget(middle);
	h->addStretch(1);
	return row;
}

QLabel *noteLabel(const QString &words, const char *role, QWidget *parent)
{
	auto *label = new QLabel(words, parent);
	label->setObjectName(role);
	label->setTextFormat(Qt::PlainText); /* notes may carry a phone's name: never HTML */
	label->setWordWrap(true);
	label->setAlignment(Qt::AlignCenter);
	return label;
}

} // namespace

/* ---- the plugin's look inside OBS ---- */

namespace ObsLook {

void sync()
{
	const QPalette p = QApplication::palette();
	const QColor win = p.color(QPalette::Window), ink = p.color(QPalette::WindowText);
	const bool light = win.lightnessF() > 0.5;
	lightNow = light;
	/* grounds, lines and text: OBS's own, and steps between its ground and its text */
	Kit::ground = win;
	Kit::side = win;
	Kit::sysbar = win;
	Kit::surface = light ? mix(win, Qt::white, 0.6) : mix(win, ink, 0.05);
	Kit::surface2 = mix(win, ink, light ? 0.05 : 0.09);
	Kit::toast = Kit::surface2;
	Kit::menu = Kit::surface;
	Kit::control = mix(win, ink, light ? 0.11 : 0.16);
	Kit::divider = mix(win, ink, light ? 0.10 : 0.12);
	Kit::cardEdge = Kit::divider;
	Kit::line = mix(win, ink, light ? 0.30 : 0.32);
	Kit::vsep = Kit::line;
	Kit::field = p.color(QPalette::Base);
	Kit::text = ink;
	Kit::text2 = mix(ink, win, 0.2);
	Kit::muted = mix(ink, win, 0.32);
	Kit::outline = Kit::muted;
	/* OBS Director's blue and the state colours: the PC app's own, dark or light */
	struct Accent {
		QColor *c;
		QColor dark, light;
	};
	const Accent accents[] = {
		{&Kit::blue, {0xaa, 0xc9, 0xff}, {0x00, 0x5f, 0xb8}},
		{&Kit::onBlue, {0x00, 0x30, 0x5f}, {0xff, 0xff, 0xff}},
		{&Kit::blueHover, {0xc2, 0xd8, 0xff}, {0x19, 0x6e, 0xbf}},
		{&Kit::sec, {0x3f, 0x4a, 0x5c}, {0xdb, 0xe6, 0xf5}},
		{&Kit::onSec, {0xe0, 0xe9, 0xfb}, {0x0b, 0x3a, 0x6e}},
		{&Kit::secHover, {0x4b, 0x58, 0x70}, {0xcb, 0xdb, 0xf0}},
		{&Kit::bt, {0x0b, 0x4a, 0x8a}, {0xd3, 0xe4, 0xfd}},
		{&Kit::onBt, {0xe0, 0xea, 0xff}, {0x00, 0x30, 0x66}},
		{&Kit::ok, {0x95, 0xe8, 0xb9}, {0x0f, 0x7b, 0x0f}},
		{&Kit::okBg, {0x1c, 0x3e, 0x2f}, {0xdf, 0xf6, 0xdd}},
		{&Kit::online, {0x74, 0xdc, 0xa3}, {0x13, 0x8a, 0x38}},
		{&Kit::rec, {0xff, 0xb7, 0xae}, {0xb3, 0x26, 0x1a}},
		{&Kit::redBg, {0x55, 0x20, 0x1f}, {0xfd, 0xe7, 0xe9}},
		{&Kit::redHover, {0x65, 0x28, 0x29}, {0xf9, 0xd5, 0xd9}},
		{&Kit::onRedBg, {0xff, 0xda, 0xd6}, {0x5c, 0x0b, 0x08}},
		{&Kit::amber, {0xf5, 0xc9, 0x6f}, {0x7a, 0x49, 0x00}},
		{&Kit::waitBg, {0x44, 0x38, 0x1c}, {0xff, 0xf4, 0xce}},
		{&Kit::selRow, {0xaa, 0xc9, 0xff, 22}, {0x00, 0x5f, 0xb8, 20}},
		{&Kit::oHover, {0xaa, 0xc9, 0xff, 24}, {0x00, 0x5f, 0xb8, 18}},
		{&Kit::lvSession, {0x00, 0x31, 0x5f}, {0xd3, 0xe4, 0xfd}},
		{&Kit::lvSessionInk, {0xa6, 0xc8, 0xff}, {0x00, 0x3e, 0x7e}},
	};
	for (const Accent &a : accents)
		*a.c = light ? a.light : a.dark;
}

bool light()
{
	return lightNow;
}

QColor nameColour(const QString &name)
{
	/* light inks on a dark ground, dark inks on a light one: at least 4.5:1 on a bubble either way */
	static const QColor dark[] = {QColor("#7fd0f5"), QColor("#ffe08a"), QColor("#c6d35a"), QColor("#ffa3b1"),
				      QColor("#cbb8ff"), QColor("#7fe0f0"), QColor("#ffbb80"), QColor("#8ee8bb")};
	static const QColor lightInk[] = {QColor("#00639a"), QColor("#755300"), QColor("#4c5e00"), QColor("#a2304a"),
					  QColor("#6146a8"), QColor("#00687a"), QColor("#8f4c00"), QColor("#006c3d")};
	const uint i = nameHash(name) % 8;
	return lightNow ? lightInk[i] : dark[i];
}

QPixmap face(const QString &name, int size, qreal dpr)
{
	static const QColor discs[] = {QColor("#7fd0f5"), QColor("#ffe08a"), QColor("#c6d35a"), QColor("#ffa3b1"),
				       QColor("#cbb8ff"), QColor("#7fe0f0"), QColor("#ffbb80"), QColor("#8ee8bb")};
	QPixmap pm(QSize(size, size) * dpr);
	pm.setDevicePixelRatio(dpr);
	pm.fill(Qt::transparent);
	QPainter p(&pm);
	p.setRenderHint(QPainter::Antialiasing);
	p.setPen(Qt::NoPen);
	p.setBrush(discs[nameHash(name) % 8]);
	p.drawEllipse(QRectF(0, 0, size, size));
	QFont f = font();
	f.setBold(true);
	p.setFont(f);
	p.setPen(QColor("#16181c")); /* dark letters on the light discs, in both themes */
	p.drawText(QRectF(0, 0, size, size), Qt::AlignCenter, name.trimmed().left(1).toUpper());
	return pm;
}

QFont font()
{
	QWidget *main = obsWindow();
	if (!main)
		return QApplication::font();
	QLabel probe(main);
	probe.ensurePolished();
	return probe.font();
}

QString atObsSize(QString sheet)
{
	const QFont f = font();
	static const QRegularExpression size(QStringLiteral("font-size:\\s*[0-9.]+(px|pt)"));
	sheet.replace(size, QStringLiteral("font-size: ") + sizeText(f));
	/* about the height of OBS's own buttons at the usual size, and growing with its text */
	const int key = QFontMetrics(f).height() + 12;
	sheet.replace(QStringLiteral("{key}"), QString::number(key));
	sheet.replace(QStringLiteral("{half}"), QString::number(key / 2));
	return sheet;
}

void keepOnScreen(QWidget *w, const QSize &least)
{
	new OnScreen(w, least);
}

void placeOnScreen(QWidget *w)
{
	for (QObject *c : w->children())
		if (auto *o = dynamic_cast<OnScreen *>(c))
			o->place();
}

void follow(QWidget *w, std::function<void()> restyle)
{
	new Follower(w, std::move(restyle));
}

void dressBox(QMessageBox *box, const QString &glyph, bool green, QPushButton *main)
{
	auto dress = [box, glyph, green, main]() {
		/* the roles first: the style sheet reads them when it is put on */
		for (QAbstractButton *b : box->buttons()) {
			if (b->property("k").isNull())
				b->setProperty("k", b == main ? "p" : "o");
			b->setCursor(Qt::PointingHandCursor);
		}
		box->setIconPixmap(Kit::roundGlyph(glyph, green ? Kit::okBg : Kit::lvSession,
						   green ? Kit::ok : Kit::lvSessionInk, 56));
		box->setStyleSheet(atObsSize(Kit::appSheet() + Kit::sheet(R"(
QWidget { font-size: 1px; }
QMessageBox { background: {surface}; }
QMessageBox QLabel { color: {text2}; font-size: 1px; }
QMessageBox QLabel#qt_msgbox_label { color: {text}; font-weight: 700; }
QMessageBox QPushButton { min-height: {key}px; max-height: {key}px; border-radius: {half}px; padding: 0 16px; }
QMessageBox QPushButton[k="crumb"] { color: {text}; }
QMessageBox QPushButton[k="p"], QMessageBox QPushButton[k="crumb"] { border: 2px solid transparent; }
QMessageBox QPushButton:focus { border: 2px solid {text}; }
)")));
		if (!lightNow)
			Kit::darkTitleBar(box);
	};
	sync();
	dress();
	follow(box, dress);
	keepOnScreen(box);
	/* as wide as the drawing, so the question reads in a few lines (the box still fits small screens) */
	const QWidget *obs = obsWindow();
	const int wide = obs ? qMin(480, obs->screen()->availableGeometry().width() / 2) : 480;
	if (auto *grid = qobject_cast<QGridLayout *>(box->layout()))
		grid->addItem(new QSpacerItem(wide, 0, QSizePolicy::Minimum, QSizePolicy::Fixed), grid->rowCount(), 0,
			      1, grid->columnCount());
}

void dismissBox(QMessageBox *box)
{
	if (!box)
		return;
	/* whatever Qt does on close, nothing hears it as an answer */
	box->setProperty("answered", true);
	QObject::disconnect(box, &QMessageBox::buttonClicked, nullptr, nullptr);
	box->close();
}

QMessageBox *allowBox(QWidget *parent, const QString &device, const QString &ip, bool browser, bool mayControl,
		      QPushButton **allow)
{
	auto *box = new QMessageBox(parent);
	box->setWindowTitle(text("OBSDirector"));
	box->setTextFormat(Qt::PlainText); /* the name comes from the phone */
	/* a very long name from a phone is cut short: the box must fit the screen */
	box->setText(
		text("OBSDirector.Allow.Title").arg(device.size() > 80 ? device.left(79) + QChar(0x2026) : device));
	const QString can = text(mayControl ? "OBSDirector.Allow.CanControl" : "OBSDirector.Allow.Can");
	const QString where = text(browser ? "OBSDirector.Allow.Browser" : "OBSDirector.Allow.Phone").arg(ip);
	box->setInformativeText(QStringLiteral("%1<div style=\"margin-top:8px\">%2</div>")
					.arg(can.toHtmlEscaped(), where.toHtmlEscaped()));
	if (auto *info = box->findChild<QLabel *>(QStringLiteral("qt_msgbox_informativelabel")))
		info->setTextFormat(Qt::RichText);
	QPushButton *yes = box->addButton(text("OBSDirector.Allow.Allow"), QMessageBox::AcceptRole);
	QPushButton *no = box->addButton(text("OBSDirector.Allow.Deny"), QMessageBox::RejectRole);
	/* blue Allow, the main choice; Enter and Escape still mean Deny, so a stray key lets nobody in */
	dressBox(box, browser ? QStringLiteral("pc") : QStringLiteral("phone"), false, yes);
	box->setDefaultButton(no);
	box->setEscapeButton(no);
	new CloseIsEscape(box);
	box->setAttribute(Qt::WA_DeleteOnClose);
	box->setWindowModality(Qt::NonModal);
	if (allow)
		*allow = yes;
	return box;
}

} // namespace ObsLook

/* ---- the dock ---- */

DeskDock::DeskDock(QWidget *parent) : QWidget(parent)
{
	setAccessibleName(text("OBSDirector.Desk.Name"));
	setAttribute(Qt::WA_StyledBackground);
	ObsLook::sync();
	auto *root = new QVBoxLayout(this);
	root->setContentsMargins(0, 0, 0, 0);
	root->setSpacing(0);

	/* the head: who is connected, and who listens */
	head = new QWidget(this);
	head->setObjectName("head");
	head->setAttribute(Qt::WA_StyledBackground);
	auto *hh = new QHBoxLayout(head);
	hh->setContentsMargins(12, 8, 12, 8);
	hh->setSpacing(10);
	faces = new Faces(head);
	hh->addWidget(faces, 0, Qt::AlignVCenter);
	auto *words = new QVBoxLayout;
	words->setSpacing(0);
	count = new QLabel(head);
	count->setObjectName("count");
	count->setTextFormat(Qt::PlainText);
	count->setWordWrap(true);
	who = new QLabel(head);
	who->setObjectName("who");
	who->setTextFormat(Qt::PlainText); /* names come from the phones */
	who->setWordWrap(true);
	words->addWidget(count);
	words->addWidget(who);
	hh->addLayout(words, 1);
	root->addWidget(head);

	scroll = new QScrollArea(this);
	scroll->setWidgetResizable(true);
	scroll->setFrameShape(QFrame::NoFrame);
	scroll->setHorizontalScrollBarPolicy(Qt::ScrollBarAlwaysOff);
	scroll->setAccessibleName(text("OBSDirector.Desk.Messages"));
	inner = new QWidget(scroll);
	inner->setObjectName("chat");
	list = new QVBoxLayout(inner);
	list->setContentsMargins(10, 12, 10, 12);
	list->setSpacing(6);
	list->addStretch(1); /* messages sit at the bottom, newest last, like a chat */
	empty = new QLabel(text("OBSDirector.Desk.Empty") + QLatin1Char('\n') + text("OBSDirector.Desk.EmptyHow"),
			   inner);
	empty->setObjectName("empty");
	empty->setAlignment(Qt::AlignCenter);
	empty->setWordWrap(true);
	list->addWidget(empty);
	scroll->setWidget(inner);
	root->addWidget(scroll, 1);
	/* stay at the newest message while new lines are laid out, unless the desk scrolled up to read */
	auto *bar0 = scroll->verticalScrollBar();
	connect(bar0, &QScrollBar::rangeChanged, this, [this, bar0](int, int max) {
		if (followEnd)
			bar0->setValue(max);
	});
	connect(bar0, &QScrollBar::valueChanged, this, [this, bar0](int v) {
		followEnd = v >= bar0->maximum() - 4;
		/* lines coming into view fit the width now (while resizing, the fit after it does) */
		if (!refit->isActive())
			fitVisible();
		if (followEnd)
			newer->hide();
	});
	/* scrolled up to read when a message comes: a key over the chat goes down to it */
	newer = new QPushButton(text("OBSDirector.Desk.NewMessages") + QStringLiteral("  ↓"), scroll);
	newer->setObjectName("newer");
	newer->setCursor(Qt::PointingHandCursor);
	newer->hide();
	connect(newer, &QPushButton::clicked, this, [this] {
		scrollToEnd();
		newer->hide();
	});
	scroll->installEventFilter(this);
	scroll->viewport()->installEventFilter(this);

	/* the foot: quick replies, the text box and send */
	auto *bar = new QWidget(this);
	bar->setObjectName("bar");
	bar->setAttribute(Qt::WA_StyledBackground);
	auto *barLayout = new QVBoxLayout(bar);
	barLayout->setContentsMargins(10, 6, 10, 10);
	barLayout->setSpacing(8);
	replies = new QWidget(bar);
	replies->setAccessibleName(text("OBSDirector.Desk.Replies"));
	auto *flow = new FlowLayout(replies);
	for (const char *key : {"OBSDirector.Desk.Reply1", "OBSDirector.Desk.Reply2", "OBSDirector.Desk.Reply3"}) {
		auto *r = new QPushButton(text(key), replies);
		r->setObjectName("reply");
		r->setCursor(Qt::PointingHandCursor);
		r->setToolTip(text("OBSDirector.Desk.ReplyTip"));
		connect(r, &QPushButton::clicked, this, [this, r] { quickReply(r->text()); });
		flow->addWidget(r);
	}
	barLayout->addWidget(replies);

	auto *row = new QHBoxLayout();
	row->setSpacing(8);
	input = new QPlainTextEdit(bar);
	input->setObjectName("input");
	input->setAccessibleName(text("OBSDirector.Desk.Box"));
	input->setAccessibleDescription(text("OBSDirector.Desk.BoxHow"));
	input->setPlaceholderText(text("OBSDirector.Desk.Placeholder"));
	input->setTabChangesFocus(true);
	input->setVerticalScrollBarPolicy(Qt::ScrollBarAsNeeded);
	input->installEventFilter(this);
	sendKey = new QPushButton(bar);
	sendKey->setObjectName("send");
	sendKey->setToolTip(text("OBSDirector.Desk.SendTip"));
	sendKey->setAccessibleName(text("OBSDirector.Desk.Send"));
	sendKey->setCursor(Qt::PointingHandCursor);
	sendKey->setIconSize(QSize(20, 20));
	sendKey->setEnabled(false);
	connect(sendKey, &QPushButton::clicked, this, &DeskDock::send);
	/* the box grows with the text, up to five lines, then scrolls; Send is bright only with text */
	connect(input, &QPlainTextEdit::textChanged, this, [this]() {
		sendKey->setEnabled(!input->toPlainText().trimmed().isEmpty());
		const int lines = qBound(1, int(input->document()->size().height()), 5);
		input->setFixedHeight(lines * input->fontMetrics().lineSpacing() + 26);
	});
	row->addWidget(input, 1);
	row->addWidget(sendKey, 0, Qt::AlignBottom);
	barLayout->addLayout(row);
	root->addWidget(bar);

	/* fitting the rest of the bubbles once resizing has stopped */
	refit = new QTimer(this);
	refit->setSingleShot(true);
	refit->setInterval(250);
	connect(refit, &QTimer::timeout, this, &DeskDock::fitAll);
	applyStyle();
	showPeople();
	ObsLook::follow(this, [this] { applyStyle(); });

	/* seen when OBS comes to the front with the dock showing */
	connect(qApp, &QApplication::applicationStateChanged, this, [this](Qt::ApplicationState s) {
		if (s == Qt::ApplicationActive)
			markSeen();
	});
}

void DeskDock::applyStyle()
{
	if (!input)
		return;
	setStyleSheet(chatStyle());
	/* each sender's name in their colour, which differs between light and dark */
	for (QLabel *name : inner->findChildren<QLabel *>(QStringLiteral("name")))
		name->setStyleSheet(
			QStringLiteral("color: %1;").arg(ObsLook::nameColour(name->property("who").toString()).name()));
	QIcon icon;
	const qreal dpr = qMax<qreal>(2.0, devicePixelRatioF());
	icon.addPixmap(sendGlyph(Kit::onBlue, 20, dpr), QIcon::Normal);
	icon.addPixmap(sendGlyph(Kit::muted, 20, dpr), QIcon::Disabled);
	sendKey->setIcon(icon);
	{
		/* the hint in the empty box, readable on either ground */
		QPalette pal = input->palette();
		pal.setColor(QPalette::PlaceholderText, Kit::muted);
		input->setPalette(pal);
	}
	input->ensurePolished();
	const int lines = qBound(1, int(input->document()->size().height()), 5);
	input->setFixedHeight(lines * input->fontMetrics().lineSpacing() + 26);
	faces->update();
	/* text sizes changed: every line is measured again, what shows first */
	for (QWidget *r : std::as_const(rows))
		r->setProperty("fitW", 0);
	fitVisible();
	refit->start();
}

bool DeskDock::eventFilter(QObject *obj, QEvent *event)
{
	if (obj == input && event->type() == QEvent::KeyPress) {
		auto *k = static_cast<QKeyEvent *>(event);
		if ((k->key() == Qt::Key_Return || k->key() == Qt::Key_Enter) &&
		    (k->modifiers() & Qt::ControlModifier)) {
			send();
			return true;
		}
	}
	if (obj == scroll && event->type() == QEvent::Resize)
		placeNewer();
	/* the chat's new width, just before it is laid out: what shows fits now (one layout, not two);
	 * the rest when it comes into view or when resizing stops */
	if (obj == scroll->viewport() && event->type() == QEvent::Resize && refit) {
		fitVisible();
		refit->start();
	}
	return QWidget::eventFilter(obj, event);
}

void DeskDock::showEvent(QShowEvent *event)
{
	QWidget::showEvent(event);
	markSeen();
	refit->start(); /* lines resized while hidden */
}

void DeskDock::resizeEvent(QResizeEvent *event)
{
	QWidget::resizeEvent(event);
	/* narrow: the initials give their room to the words */
	faces->setVisible(width() >= 260 && !connectedNow.isEmpty());
	const QString full = text("OBSDirector.Desk.PlaceholderLong");
	input->setPlaceholderText(input->fontMetrics().horizontalAdvance(full) + 110 < width()
					  ? full
					  : text("OBSDirector.Desk.Placeholder"));
}

void DeskDock::hideEvent(QHideEvent *event)
{
	QWidget::hideEvent(event);
	refit->stop();
}

void DeskDock::fitRow(QWidget *row, bool force)
{
	/* fitted for this width already: nothing to measure */
	const int width = scroll->viewport()->width();
	if (!force && row->property("fitW").toInt() == width)
		return;
	for (QLabel *label : row->findChildren<QLabel *>())
		fitBubble(label);
	row->setProperty("fitW", width);
}

void DeskDock::fitVisible()
{
	/* the lines on screen and a screenful either side */
	const int top = scroll->verticalScrollBar()->value(), h = scroll->viewport()->height();
	for (QWidget *r : std::as_const(rows))
		if (r->y() + r->height() >= top - h && r->y() <= top + 2 * h)
			fitRow(r);
}

void DeskDock::fitAll()
{
	for (QWidget *r : std::as_const(rows))
		fitRow(r);
}

void DeskDock::send()
{
	const QString words = input->toPlainText().trimmed();
	if (words.isEmpty())
		return;
	input->clear();
	emit sent(words.left(1000));
}

void DeskDock::quickReply(const QString &words)
{
	/* the words go in the box; one more press sends them. Words already typed stay. */
	const QString now = input->toPlainText();
	if (now.trimmed().isEmpty())
		input->setPlainText(words);
	else
		input->setPlainText(now.endsWith(QLatin1Char(' ')) || now.endsWith(QLatin1Char('\n'))
					    ? now + words
					    : now + QLatin1Char(' ') + words);
	input->moveCursor(QTextCursor::End);
	input->setFocus();
}

void DeskDock::setPeople(const QStringList &connected, const QStringList &listening)
{
	connectedNow = connected;
	listeningNow = listening;
	showPeople();
}

void DeskDock::showPeople()
{
	const auto n = connectedNow.size();
	if (n == 0)
		count->setText(text("OBSDirector.Desk.Nobody"));
	else
		count->setText(text("OBSDirector.Desk.Connected").arg(n));
	QString line;
	if (listeningNow.size() == 1)
		line = text("OBSDirector.Desk.ListeningOne").arg(listeningNow.first());
	else if (listeningNow.size() > 1)
		line = text("OBSDirector.Desk.ListeningMany").arg(listeningNow.join(QStringLiteral(", ")));
	else
		line = connectedNow.join(QStringLiteral(", "));
	who->setText(line);
	who->setVisible(!line.isEmpty());
	static_cast<Faces *>(faces)->setNames(connectedNow);
	faces->setVisible(width() >= 260 && n > 0);
	/* every name, for when the line is cut short */
	QStringList all;
	for (const QString &name : connectedNow)
		all << (listeningNow.contains(name) ? text("OBSDirector.Desk.NameListening").arg(name) : name);
	/* names are never HTML */
	head->setToolTip(Qt::convertFromPlainText(all.join(QLatin1Char('\n')), Qt::WhiteSpaceNormal));
	head->setAccessibleName(count->text() + QStringLiteral(". ") + line);
}

void DeskDock::addRow(QWidget *row, int kind)
{
	empty->hide();
	/* under the stretch at the top: the newest line sits right above the box */
	list->addWidget(row);
	rows << row;
	lastKind = kind;
	fitRow(row, true);
	pruneRows();
}

void DeskDock::pruneRows()
{
	/* the oldest lines go once the chat is long, so a week-long OBS session stays light */
	while (rows.size() > kMaxRows) {
		QWidget *old = rows.takeFirst();
		list->removeWidget(old);
		old->hide();
		old->deleteLater();
	}
	for (auto it = stamps.begin(); it != stamps.end();)
		it = it.value() ? std::next(it) : stamps.erase(it);
}

int DeskDock::bubbleRoom() const
{
	/* most of the dock's width, less the bubble's padding and the chat's margins */
	return scroll ? qMax(80, scroll->viewport()->width() * 4 / 5 - 24) : 240;
}

void DeskDock::fitBubble(QLabel *body) const
{
	/* measured in the size it will be drawn in */
	body->ensurePolished();
	/* a note: one line while it fits, wrapped in a narrow dock */
	if (body->objectName() == QLatin1String("note") || body->objectName() == QLatin1String("day")) {
		const int room = scroll ? qMax(60, scroll->viewport()->width() - 24) : 200;
		body->setMinimumWidth(qMin(body->fontMetrics().horizontalAdvance(body->text()) + 20, room));
		return;
	}
	if (body->objectName() != QLatin1String("body"))
		return;
	/* as wide as the text needs, up to most of the dock: narrowing the dock rewraps the text
	 * rather than cutting it off; measured each time, so a bigger text size widens it too */
	const int room = bubbleRoom();
	int widest = 0;
	for (const QString &line : body->text().split(QLatin1Char('\n')))
		widest = qMax(widest, body->fontMetrics().horizontalAdvance(line));
	body->setMinimumWidth(qMin(widest + 4, room));
	if (auto *bubble = body->parentWidget())
		bubble->setMaximumWidth(room + 26);
}

void DeskDock::addDateIfNew(const QDate &day)
{
	if (day == lastDay)
		return;
	lastDay = day;
	addRow(centred(inner, noteLabel(dayLabel(day), "day", nullptr)), Day);
}

void DeskDock::addMessage(const QString &id, const QString &from, const QString &words, qint64 at, bool mine)
{
	const QDateTime when = QDateTime::fromMSecsSinceEpoch(at);
	addDateIfNew(when.date());
	const QString time = when.toString(QStringLiteral("HH:mm"));
	/* the same sender again soon after: one run, no name again */
	const bool run = lastKind == Bubble && lastMine == mine && (mine || lastFrom == from) && at - lastAt < kRunMs;
	lastFrom = from;
	lastMine = mine;
	lastAt = at;

	auto *row = new QWidget(inner);
	auto *h = new QHBoxLayout(row);
	h->setContentsMargins(0, run ? -3 : 2, 0, 0);
	auto *bubble = new QFrame(row);
	bubble->setObjectName(mine ? "out" : "in");
	/* a screen reader reads the bubble as one line: who, when and what */
	bubble->setAccessibleName(mine ? text("OBSDirector.Desk.YouSaid").arg(time, words)
				       : text("OBSDirector.Desk.TheySaid").arg(from, time, words));
	auto *v = new QVBoxLayout(bubble);
	v->setContentsMargins(12, 7, 12, 6);
	v->setSpacing(1);
	if (!mine && !run) {
		auto *name = new QLabel(from, bubble);
		name->setObjectName("name");
		name->setTextFormat(Qt::PlainText); /* names come from the phones: never HTML */
		name->setProperty("who", from);
		name->setStyleSheet(QStringLiteral("color: %1;").arg(ObsLook::nameColour(from).name()));
		v->addWidget(name);
	}
	auto *body = new QLabel(words, bubble);
	body->setObjectName("body");
	body->setTextFormat(Qt::PlainText); /* text from the phone: never rendered as HTML */
	body->setWordWrap(true);
	body->setTextInteractionFlags(Qt::TextSelectableByMouse);
	v->addWidget(body);
	/* the time, and for the desk's own a tick: two once a phone or browser has seen it */
	auto *stamp = new QLabel(mine ? time + QStringLiteral("  ✓") : time, bubble);
	stamp->setObjectName("time");
	stamp->setAlignment(Qt::AlignRight);
	v->addWidget(stamp);
	if (mine && !id.isEmpty())
		stamps.insert(id, stamp);

	if (mine)
		h->addStretch(1);
	h->addWidget(bubble);
	if (!mine)
		h->addStretch(1);
	addRow(row, Bubble);
	fitBubble(body);

	if (!mine) {
		unseen << id;
		announce(text("OBSDirector.Desk.Says").arg(from, words));
		/* no sound: OBS may be capturing the PC's audio. Flash OBS in the taskbar instead. */
		if (!isVisible() || QApplication::applicationState() != Qt::ApplicationActive)
			QApplication::alert(window());
	}
	followOrFlag(mine);
	markSeen();
}

void DeskDock::markRead(const QStringList &ids)
{
	for (const QString &id : ids) {
		QLabel *stamp = stamps.value(id);
		if (!stamp || stamp->text().endsWith(QStringLiteral("✓✓")))
			continue;
		stamp->setText(stamp->text() + QStringLiteral("✓"));
		if (auto *bubble = stamp->parentWidget())
			bubble->setAccessibleName(bubble->accessibleName() + QStringLiteral(" · ") +
						  text("OBSDirector.Desk.Seen"));
	}
}

QWidget *DeskDock::addNote(const QString &words, const QString &role)
{
	addDateIfNew(QDate::currentDate());
	return noteLabel(QTime::currentTime().toString(QStringLiteral("HH:mm")) + QStringLiteral("  ") + words,
			 role.toUtf8().constData(), nullptr);
}

void DeskDock::addFeed(const QString &words, bool clip)
{
	QWidget *note = addNote(words, QStringLiteral("note"));
	if (!clip) {
		addRow(centred(inner, note), Note);
		followOrFlag(false);
		return;
	}
	/* notes about clips next to each other are one line: "3 clip notes · Show", and the newest */
	QWidget *runBox = lastKind == ClipRun && !rows.isEmpty() ? rows.last() : nullptr;
	if (!runBox) {
		runBox = new QWidget(inner);
		auto *v = new QVBoxLayout(runBox);
		v->setContentsMargins(0, 0, 0, 0);
		v->setSpacing(2);
		auto *fold = new QPushButton(runBox);
		fold->setObjectName("fold");
		fold->setCursor(Qt::PointingHandCursor);
		fold->hide();
		v->addWidget(fold, 0, Qt::AlignHCenter);
		connect(fold, &QPushButton::clicked, runBox, [runBox, fold] {
			const bool open = !fold->property("open").toBool();
			fold->setProperty("open", open);
			const auto notes = runBox->findChildren<QLabel *>(QStringLiteral("note"));
			for (int i = 0; i < notes.size() - 1; i++)
				notes[i]->setVisible(open);
			fold->setText(text("OBSDirector.Desk.ClipNotes").arg(notes.size()) + QStringLiteral(" · ") +
				      text(open ? "OBSDirector.Desk.Hide" : "OBSDirector.Desk.Show"));
		});
		addRow(runBox, ClipRun);
	}
	auto *fold = runBox->findChild<QPushButton *>(QStringLiteral("fold"));
	const bool open = fold->property("open").toBool();
	const auto before = runBox->findChildren<QLabel *>(QStringLiteral("note"));
	if (!before.isEmpty())
		before.last()->setVisible(open);
	note->setParent(runBox);
	runBox->layout()->addWidget(note);
	fitBubble(static_cast<QLabel *>(note));
	const auto notes = before.size() + 1;
	fold->setVisible(notes > 1);
	fold->setText(text("OBSDirector.Desk.ClipNotes").arg(notes) + QStringLiteral(" · ") +
		      text(open ? "OBSDirector.Desk.Hide" : "OBSDirector.Desk.Show"));
	followOrFlag(false);
}

void DeskDock::announce(const QString &words)
{
	/* screen readers read new messages out, as the phone app and browser version do */
#if QT_VERSION >= QT_VERSION_CHECK(6, 8, 0)
	if (!QAccessible::isActive())
		return;
	QAccessibleAnnouncementEvent event(scroll, words);
	event.setPoliteness(QAccessible::AnnouncementPoliteness::Polite);
	QAccessible::updateAccessibility(&event);
#else
	Q_UNUSED(words);
#endif
}

void DeskDock::followOrFlag(bool forced)
{
	/* at the newest line (or the desk's own message): follow it; scrolled up to read: the key */
	if (forced || followEnd) {
		scrollToEnd();
		return;
	}
	if (lastKind == Bubble && !lastMine) {
		newer->show();
		newer->raise();
		placeNewer();
	}
}

void DeskDock::placeNewer()
{
	newer->adjustSize();
	newer->move((scroll->width() - newer->width()) / 2, scroll->height() - newer->height() - 10);
}

void DeskDock::scrollToEnd()
{
	/* rangeChanged keeps it there once the new lines are laid out */
	followEnd = true;
	newer->hide();
	scroll->verticalScrollBar()->setValue(scroll->verticalScrollBar()->maximum());
}

void DeskDock::markSeen()
{
	if (unseen.isEmpty() || !isVisible() || QApplication::applicationState() != Qt::ApplicationActive)
		return;
	emit seen(unseen);
	unseen.clear();
}
