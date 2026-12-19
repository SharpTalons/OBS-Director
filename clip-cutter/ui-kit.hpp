/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#pragma once

/*
 * The look of the PC app, as in the approved mock-ups: the dark Material colours of the phone
 * app, Roboto Flex, the same icons, and the small parts every page is built from (cards, pills,
 * buttons, switches, side bar items). Pages set a role on a widget ("k" on buttons, "r" on
 * labels, "pill" on pills) and the app's style sheet (install) does the rest.
 */

#include <QAbstractButton>
#include <QColor>
#include <QFrame>
#include <QIcon>
#include <QLabel>
#include <QPushButton>

class QApplication;
class QBoxLayout;
class QLayout;

namespace Kit {
/* colours */
inline const QColor ground{0x16, 0x18, 0x1c}, side{0x11, 0x13, 0x17}, surface{0x1d, 0x20, 0x24},
	surface2{0x23, 0x26, 0x2b}, control{0x33, 0x35, 0x3a}, line{0x44, 0x47, 0x4e}, divider{0x2b, 0x2e, 0x33},
	text{0xe2, 0xe2, 0xe9}, text2{0xc4, 0xc6, 0xd0}, muted{0xa3, 0xa5, 0xae}, blue{0xa6, 0xc8, 0xff},
	onBlue{0x00, 0x31, 0x5f}, sec{0x3c, 0x47, 0x58}, onSec{0xd8, 0xe3, 0xf8}, bt{0x00, 0x47, 0x87},
	onBt{0xd5, 0xe3, 0xff}, ok{0x8f, 0xe3, 0xb4}, online{0x6d, 0xd6, 0x9c}, rec{0xff, 0xb4, 0xab},
	amber{0xf2, 0xc4, 0x6b};

/* fonts, palette and the style sheet for the whole app */
void install(QApplication &app);
/* the window's title bar in dark, as the mock-ups (Windows 10 20H1 and later) */
void darkTitleBar(QWidget *window);

/* an icon from the mock-ups' set: list, clock, movie, person, tune, folder, play, pause, more,
 * chev, expand, back, drag, lock, check, close, edit, … */
QPixmap glyph(const QString &name, const QColor &color, int size = 24, qreal dpr = 2.0);
QIcon icon(const QString &name, const QColor &color, int size = 24);
QLabel *glyphLabel(const QString &name, const QColor &color, int size, QWidget *parent);

/* label roles: h1 (page title), b (bold 14), b15, b18, sub (12, second colour), sub13, muted,
 * over (the small blue heading over a card, "MAKING NOW"), mono */
QLabel *label(const QString &text, const char *role, QWidget *parent);
/* pills: ok (green), wait (amber), blue, grey, red */
QLabel *pill(const QString &text, const char *kind, QWidget *parent);
/* buttons: p (filled blue), o (outlined), t (tonal), danger (red tonal), kb (round ⋮) */
QPushButton *button(const QString &text, const char *kind, QWidget *parent, const QString &glyphName = {});
QPushButton *kebab(QWidget *parent);
/* a rounded card; head() is its lighter top row */
QFrame *card(QWidget *parent);
QFrame *cardHead(QWidget *parent, bool alone = false);
/* a row inside a card, with the thin line above it */
QFrame *cardRow(QWidget *parent, bool selected = false);
/* the round person (or list) picture */
QLabel *avatar(const QString &glyphName, const QColor &bg, const QColor &fg, int size, QWidget *parent);
/* "● Online" */
QWidget *dotLabel(const QString &text, const QColor &dot, QWidget *parent, const QColor &textColor = text2);
/* removes and deletes everything in a layout, nested layouts too */
void clear(QLayout *layout);

/* the Material switch */
class Toggle : public QAbstractButton {
	Q_OBJECT

public:
	explicit Toggle(QWidget *parent = nullptr);
	QSize sizeHint() const override { return {52, 32}; }

protected:
	void paintEvent(QPaintEvent *) override;
	void enterEvent(QEnterEvent *) override { update(); }
	void leaveEvent(QEvent *) override { update(); }
};

/* a side bar entry: icon, name and a count on the right */
class NavItem : public QAbstractButton {
	Q_OBJECT

public:
	NavItem(const QString &glyphName, const QString &text, QWidget *parent = nullptr);
	void setCount(int n);
	QSize sizeHint() const override { return {200, 44}; }

protected:
	void paintEvent(QPaintEvent *) override;
	void enterEvent(QEnterEvent *) override { update(); }
	void leaveEvent(QEvent *) override { update(); }

private:
	QString glyphName;
	int count = 0;
};

/* a thin progress bar (4 px, blue on grey) */
class Progress : public QWidget {
	Q_OBJECT

public:
	explicit Progress(QWidget *parent = nullptr);
	void setValue(double v)
	{
		value = v;
		update();
	}
	QSize sizeHint() const override { return {200, 4}; }

protected:
	void paintEvent(QPaintEvent *) override;

private:
	double value = 0;
};
} // namespace Kit
