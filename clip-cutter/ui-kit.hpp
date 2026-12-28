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
#include <algorithm>
#include <QColor>
#include <QDate>
#include <functional>
#include <QFrame>
#include <QIcon>
#include <QList>
#include <QLabel>
#include <QPushButton>
#include <QSlider>

class QApplication;
class QDialog;
class QPainter;
class QBoxLayout;
class QLayout;

class QMessageBox;
class QPushButton;
class QLineEdit;

namespace Kit {
/* colours: the dark set by default; applyTheme switches every one of them to the light set and back.
 * Pages read them when they build, so a page is rebuilt after a switch. */
inline QColor ground{0x16, 0x18, 0x1c}, side{0x11, 0x13, 0x17}, surface{0x1d, 0x20, 0x24}, surface2{0x23, 0x26, 0x2b},
	control{0x33, 0x35, 0x3a}, line{0x44, 0x47, 0x4e}, divider{0x2b, 0x2e, 0x33}, text{0xe2, 0xe2, 0xe9},
	text2{0xc4, 0xc6, 0xd0}, muted{0xa3, 0xa5, 0xae}, blue{0xa6, 0xc8, 0xff}, onBlue{0x00, 0x31, 0x5f},
	sec{0x3c, 0x47, 0x58}, onSec{0xd8, 0xe3, 0xf8}, bt{0x00, 0x47, 0x87}, onBt{0xd5, 0xe3, 0xff},
	ok{0x8f, 0xe3, 0xb4}, online{0x6d, 0xd6, 0x9c}, rec{0xff, 0xb4, 0xab}, amber{0xf2, 0xc4, 0x6b};
/* the tinted backgrounds behind them, and the smaller parts */
inline QColor waitBg{0x3a, 0x2f, 0x17}, okBg{0x17, 0x36, 0x28}, redBg{0x4a, 0x1a, 0x1c}, redHover{0x5a, 0x22, 0x24},
	onRedBg{0xff, 0xda, 0xd6}, sysbar{0x0f, 0x11, 0x14}, vsep{0x3a, 0x3d, 0x43}, secHover{0x46, 0x53, 0x6a},
	blueHover{0xbc, 0xd5, 0xff}, menu{0x28, 0x2a, 0x2f}, field{0x19, 0x1c, 0x20}, outline{0x8e, 0x90, 0x99},
	selRow{0xa6, 0xc8, 0xff, 18}, oHover{0xa6, 0xc8, 0xff, 20}, toast{0x24, 0x27, 0x2d},
	toastEdge{0x34, 0x37, 0x3d}, edGround{0x11, 0x13, 0x18}, edDialog{0x16, 0x18, 0x1c}, edPanel{0x1a, 0x1c, 0x20},
	kept{0xd5, 0xe3, 0xff}, wave{0x5c, 0x5f, 0x66}, skipBar{0x7a, 0x52, 0x54}, edBand{0x3c, 0x47, 0x58, 140},
	personBg{0x3a, 0x2f, 0x55}, cardEdge{0x34, 0x37, 0x3c}, serviceCard; /* set by applyTheme */
/* the PC editor: the clip's band on the sound, the picture's black and words over it (both looks) */
inline QColor edClip{0x12, 0x2b, 0x4c}, edPicture{0x00, 0x00, 0x00}, onPicture{0xc4, 0xc6, 0xd0};
/* one colour for each level: session (blue), clip (lavender), video (teal) */
inline QColor lvSession{0x00, 0x31, 0x5f}, lvSessionInk{0xa6, 0xc8, 0xff}, lvClip{0x4f, 0x37, 0x8b},
	lvClipInk{0xea, 0xdd, 0xff}, lvVideoTop{0x1f, 0x5a, 0x54}, lvVideoEnd{0x0c, 0x1f, 0x1d},
	lvVideoInk{0x9c, 0xf2, 0xe8};

/* the appearance setting: follow Windows, or always light, or always dark */
enum class Theme { System, Light, Dark };
Theme savedTheme();
void saveTheme(Theme t);
/* true when the app is showing its light colours */
bool isLight();
/* sets every colour above for light or dark and puts the style sheet back on the app */
void applyTheme(bool light);
/* applyTheme for the saved setting, asking Windows when it follows Windows */
void applySavedTheme();
/* called after the colours change by themselves, when Windows switches and the app follows it */
inline std::function<void()> themeFollowed;
/* a style sheet with {name} for any colour above, filled in with the colours shown now */
QString sheet(const char *withNames);
/* the whole app's style sheet in the colours shown now: the OBS plugin puts it on its own
 * windows only, so they look like the PC app without changing OBS */
QString appSheet();
/* one hue for the day a service is on: Sunday blue, Saturday teal, Monday to Friday violet
 * (green, amber and red stay for states). [fill] with [onFill] is its date tile; [bright] with
 * [onBright] today's tile, the rail and the clip numbers */
struct DayTone {
	QColor fill, onFill, bright, onBright;
};
DayTone dayTone(const QDate &day);
/* a day's hue; Other (rose) is only a neighbour's way out */
enum class Hue { Sunday, Saturday, Weekday, Other };
Hue dayHue(const QDate &day);
DayTone hueTone(Hue hue);
/* a colour for each date box, [days] newest first: the day's own, unless that would sit by a box
 * of the same or a look-alike colour (the phone's rule, chosen from the oldest up) */
QList<Hue> boxHues(const QList<QDate> &days);

/* sent to every widget after the text size changed, for those that size themselves */
constexpr int TextSizeChanged = 1000 + 41; /* QEvent::User + 41 */

/* Settings, Text size: the phone's five steps (core/TextSize.kt), 0 Smallest … 2 Normal … 4
 * Largest. The style sheet's sizes, what is painted and what is given through the helpers below
 * follow it at once */
int textStep();
void setTextStep(int step);
double textScale();
/* [n] pixels at the chosen text size (words never drawn under 10 because of it) */
int px(int n);
/* a size at Normal that grows and shrinks with the text; 0 leaves that side free */
void fixedSize(QWidget *w, int width, int height);
void minSize(QWidget *w, int width, int height);
/* an inline style sheet whose sizes follow the text size and whose {colours} follow the look */
void style(QWidget *w, const QString &withNames);
/* [over] on [under], [share] of it */
QColor mix(const QColor &under, const QColor &over, double share);
/* the text colour, see-through: hover and faint lines on either background */
QColor wash(int alpha);

/* fonts, palette and the style sheet for the whole app */
void install(QApplication &app);
/* the window's title bar in the app's colours, dark or light (Windows 10 20H1 and later) */
void darkTitleBar(QWidget *window);

/* an icon from the mock-ups' set: list, clock, movie, person, tune, folder, play, pause, more,
 * chev, expand, back, drag, lock, check, close, edit, … */
QPixmap glyph(const QString &name, const QColor &color, int size = 24, qreal dpr = 2.0);
QIcon icon(const QString &name, const QColor &color, int size = 24);
QLabel *glyphLabel(const QString &name, const QColor &color, int size, QWidget *parent);
/* a glyph on a round coloured disc: a person, a phone, the app's own mark */
QPixmap roundGlyph(const QString &name, const QColor &bg, const QColor &fg, int size = 36, qreal dpr = 2.0);
/* a question box in the app's look: its colours, a round picture in place of Qt's icon, and
 * `main` as the blue button (the others outlined) */
void dressBox(QMessageBox *box, const QString &glyphName, const QColor &bg, const QColor &fg, QPushButton *main);

/* Asks for the booth's new 4-digit PIN, typed twice; empty if cancelled. Shared by the plugin
 * (Tools, OBS Director) and the PC app (Users), which both keep it in the booth folder.
 * [dress]: the plugin fits the box to OBS before it opens. */
QString askNewPin(QWidget *parent, const std::function<void(QDialog *)> &dress = {});
/* how the PIN setting reads: "Off" or "On · …" */
QString pinState(bool on);

/* label roles: h1 (page title), b (bold 14), b15, b18, sub (12, second colour), sub13, muted,
 * over (the small blue heading over a card, "MAKING NOW"), mono */
QLabel *label(const QString &text, const char *role, QWidget *parent);
/* pills: ok (green), wait (amber), blue, grey, red */
QLabel *pill(const QString &text, const char *kind, QWidget *parent);
/* buttons: p (filled blue), o (outlined), t (tonal), danger (red tonal), kb (round ⋮) */
QPushButton *button(const QString &text, const char *kind, QWidget *parent, const QString &glyphName = {});
QPushButton *kebab(QWidget *parent);
/* sets a Kit button's icon again in the colours shown now */
void reIcon(QPushButton *b);
/* a rounded card; head() is its lighter top row */
QFrame *card(QWidget *parent);
QFrame *cardHead(QWidget *parent, bool alone = false);
/* a row inside a card, with the thin line above it */
QFrame *cardRow(QWidget *parent, bool selected = false);
/* the round person (or list) picture */
QLabel *avatar(const QString &glyphName, const QColor &bg, const QColor &fg, int size, QWidget *parent);
/* "● Online" */
/* [size]: its text's size, 0 for the label's own */
QWidget *dotLabel(const QString &text, const QColor &dot, QWidget *parent, const QColor &textColor = text2,
		  int size = 0);
/* removes and deletes everything in a layout, nested layouts too */
void clear(QLayout *layout);
/* the round initial of a person ("A" for Ama), in one of five colour pairs chosen by [key], so a
 * person keeps the same colour everywhere */
QLabel *initialAvatar(const QString &name, const QString &key, int size, QWidget *parent);
/* a page's search field: the magnifier in front, a clear key, rounded */
QLineEdit *searchField(const QString &placeholder, QWidget *parent);
/* lights [w] for [ms] (the row a notification or a link leads to): its "lit" role in the sheet */
void flash(QWidget *w, int ms = 2000);
/* the style sheet reads a role again after it changed */
void repolish(QWidget *w);

/* 2 to 4 short choices side by side, one chosen (Settings' Quality, Appearance) */
class Segmented : public QWidget {
	Q_OBJECT

public:
	Segmented(const QStringList &labels, QWidget *parent = nullptr);
	void setChosen(int i);
	int chosen() const;
	QPushButton *key(int i) const { return keys.value(i); }

signals:
	/* chosen by a click or the keys, not by setChosen */
	void picked(int i);

private:
	QList<QPushButton *> keys;
};

/* The track of an AmountSlider: a few steps with a tick each. Arrows, Home and End move it, the
 * wheel is left to the page, and [picked] comes when the mouse or the key is let go */
class StepTrack : public QSlider {
	Q_OBJECT

public:
	explicit StepTrack(QWidget *parent = nullptr);
	/* from the program: nothing is picked */
	void setStep(int i);
	/* from a person who has no key or mouse to let go of (a screen reader) */
	void pick(int i);
	/* never under 48 high, the size of a touch target, however small the text */
	QSize sizeHint() const override { return {200, std::max(48, px(48))}; }
	QSize minimumSizeHint() const override { return {120, sizeHint().height()}; }

signals:
	void picked(int i);

protected:
	void paintEvent(QPaintEvent *) override;
	void mousePressEvent(QMouseEvent *e) override;
	void mouseMoveEvent(QMouseEvent *e) override;
	void mouseReleaseEvent(QMouseEvent *e) override;
	void keyReleaseEvent(QKeyEvent *e) override;
	void wheelEvent(QWheelEvent *e) override;
	void focusInEvent(QFocusEvent *e) override;
	void focusOutEvent(QFocusEvent *e) override;

private:
	int stepAt(const QPointF &at) const;
	void commit();
	int kept = 0; /* the step last picked or set */
	bool keyFocus = false;
};

/* An amount on a slider: its name on the left, its value on the right in words, a line under the
 * name, the steps, and the words for both ends */
class AmountSlider : public QWidget {
	Q_OBJECT

public:
	AmountSlider(const QString &name, const QStringList &words, const QString &low, const QString &high,
		     QWidget *parent = nullptr);
	/* [said]: the words for a stored value that sits between two steps */
	void setStep(int i, const QString &said = {});
	QLabel *title() const { return nameLabel; }
	QLabel *sub() const { return subLabel; }
	QString value() const { return valueLabel->text(); }
	/* a line under the slider */
	void addBelow(QWidget *w);

signals:
	/* while it is being moved */
	void moved(int i);
	/* let go: the step to keep */
	void picked(int i);

private:
	void say(const QString &words);
	QStringList words;
	StepTrack *track;
	QLabel *nameLabel, *valueLabel, *subLabel;
};

/* Screen readers. A row that is opened or chosen says so with its "accRow" property: true makes
 * it a button (Windows offers to press it, which does what Enter does), false a list item with
 * nothing to press. "sel" says chosen, "expanded" what folds. Its name is what it shows, unless it
 * was given one; its own keys stay reachable, its words and pictures aren't read twice */
void sayRow(QWidget *row); /* the name again from what the row shows now, told only if it changed */
void installFaces();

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
	/* the ring shows when the keys brought the focus, not after a click */
	void focusInEvent(QFocusEvent *e) override;

private:
	bool keyFocus = false;
};

/* a side bar entry: icon, name and a count on the right */
class NavItem : public QAbstractButton {
	Q_OBJECT

public:
	NavItem(const QString &glyphName, const QString &text, QWidget *parent = nullptr);
	void setCount(int n);
	int countShown() const { return count; }
	/* the icon alone (a narrow window): the name becomes its tip */
	void setCompact(bool on);
	bool isCompact() const { return compact; }
	QSize sizeHint() const override { return {compact ? 52 : px(200), px(44)}; }

protected:
	void paintEvent(QPaintEvent *) override;
	void enterEvent(QEnterEvent *) override { update(); }
	void leaveEvent(QEvent *) override { update(); }
	void focusInEvent(QFocusEvent *e) override;

private:
	QString glyphName;
	int count = 0;
	bool compact = false;
	bool keyFocus = false;
};

/* the ring round whatever has the keyboard, drawn by the parts that paint themselves */
void focusRing(QPainter &p, const QRectF &r, qreal radius);

/* an editor's tool: icon over its name, and the key that does the same in a small key cap
 * ("Cut out [X]"); [main] fills it blue (the tool being used) */
class ToolKey : public QAbstractButton {
	Q_OBJECT

public:
	ToolKey(const QString &glyphName, const QString &label, const QString &key = {}, QWidget *parent = nullptr);
	void setMain(bool on);
	bool isMain() const { return main; }
	void setGlyph(const QString &name);
	void setKey(const QString &key);
	/* one of the editor's three main keys: large and filled, blue or red */
	enum class Tint { None, Blue, Red };
	void setTint(Tint t);
	/* greyed, though still pressable: it then says why it can't */
	void setCan(bool on);
	bool can() const { return possible; }
	QSize sizeHint() const override;

protected:
	void paintEvent(QPaintEvent *) override;
	void enterEvent(QEnterEvent *) override { update(); }
	void leaveEvent(QEvent *) override { update(); }

private:
	QString glyphName, key;
	bool main = false, possible = true;
	Tint tint = Tint::None;
};

/* a round icon key ([name] is what a screen reader and the tip say); [filled] is the one blue Play */
class RoundKey : public QAbstractButton {
	Q_OBJECT

public:
	RoundKey(const QString &glyphName, const QString &name, int size = 40, bool filled = false,
		 QWidget *parent = nullptr);
	void setGlyph(const QString &name);
	void setBadge(const QString &badge);

protected:
	void paintEvent(QPaintEvent *) override;
	void enterEvent(QEnterEvent *) override { update(); }
	void leaveEvent(QEvent *) override { update(); }

private:
	QString glyphName, badge;
	int diameter;
	bool filled;
};

/* a thin progress bar (4 px, blue on grey) */
class Progress : public QWidget {
	Q_OBJECT

public:
	explicit Progress(QWidget *parent = nullptr);
	void setValue(double v);
	QSize sizeHint() const override { return {200, 4}; }

protected:
	void paintEvent(QPaintEvent *) override;

private:
	double value = 0;
};
} // namespace Kit
