/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#pragma once

#include <QColor>
#include <QDate>
#include <QFont>
#include <QHash>
#include <QList>
#include <QPixmap>
#include <QPointer>
#include <QStringList>
#include <QWidget>

#include <functional>

class QLabel;
class QMessageBox;
class QPlainTextEdit;
class QPushButton;
class QScrollArea;
class QTimer;
class QVBoxLayout;

/*
 * The plugin's look inside OBS: grounds and text come from OBS's own palette, so the dock, the
 * Tools window and the boxes sit in whichever theme OBS has (light or dark); OBS Director's blue
 * is only on keys, bubbles and names. It sets the PC app's colours (Kit) from that palette.
 */
namespace ObsLook {
/* Kit's colours from OBS's palette as it is now */
void sync();
bool light();
/* a person's colour, the same in the dock and the Tools window: for their name as text, and for
 * the round initial behind dark letters */
QColor nameColour(const QString &name);
QPixmap face(const QString &name, int size, qreal dpr);
/* OBS's own font, as it really draws it: its theme's style sheet and Settings, Appearance, Font size
 * set it, so it is read from a polished label of its main window */
QFont font();
/* a style sheet of ours in OBS's size: every font-size becomes that one, in the unit OBS gives it,
 * and {key} and {half} become a key's height (from the font) and half of it, in px */
QString atObsSize(QString sheet);
/* keeps a window or box of the plugin no bigger than the free part of its screen and on it, opened
 * on the screen of OBS's main window; `least`: its smallest size where the screen has the room */
void keepOnScreen(QWidget *w, const QSize &least = {});
/* over the middle of OBS's main window, wholly on that screen */
void placeOnScreen(QWidget *w);
/* calls restyle (after sync) when OBS's theme or font size changes while w exists */
void follow(QWidget *w, std::function<void()> restyle);
/* a question box in the plugin's look: a round icon, the question as the title, `main` filled;
 * green = the update's colours, else the blue. It follows OBS's theme while it is open. */
void dressBox(QMessageBox *box, const QString &glyph, bool green, QPushButton *main);
/* The box asking whether a new phone or browser may connect. Deny is the default (Enter) and
 * Escape, so a stray key lets nobody in. mayControl: no controller is chosen, so it could start
 * and stop the recording. */
/* takes a box away without it counting as an answer: nothing hears its keys any more */
void dismissBox(QMessageBox *box);
QMessageBox *allowBox(QWidget *parent, const QString &device, const QString &ip, bool browser, bool mayControl,
		      QPushButton **allow);
} // namespace ObsLook

/*
 * The dock the volunteers see in OBS: a group chat with everyone connected, laid out like a
 * messaging app. Who is connected sits at the top as initials; messages from phones and browsers
 * sit on the left with the sender's name, the desk's own on the right with ticks (two once a
 * phone or browser has seen it). Connections and recording events are quiet centred lines; notes
 * about clips next to each other fold into one line. Quick replies put their words in the box;
 * Enter starts a new line, Ctrl+Enter or the send key sends.
 *
 * The dock never plays a sound: OBS may be capturing the PC's audio. A new message while OBS
 * is in the background flashes OBS in the taskbar instead.
 */
class DeskDock : public QWidget {
	Q_OBJECT

public:
	explicit DeskDock(QWidget *parent = nullptr);

	/* who is connected now, and which of them listen to the mix (names as their devices give them) */
	void setPeople(const QStringList &connected, const QStringList &listening);
	/* a chat message; mine = sent from this dock */
	void addMessage(const QString &id, const QString &from, const QString &text, qint64 at, bool mine);
	/* a quiet centred line in the chat (connected, recording started, ...); clip = about a clip:
	 * runs of those next to each other fold into one line */
	void addFeed(const QString &text, bool clip = false);
	/* a phone or browser has seen these of the desk's own messages */
	void markRead(const QStringList &ids);

signals:
	/* the desk wrote a message */
	void sent(const QString &text);
	/* the desk has seen these messages (the dock is showing and OBS is in front) */
	void seen(const QStringList &ids);

protected:
	bool eventFilter(QObject *obj, QEvent *event) override;
	void showEvent(QShowEvent *event) override;
	void resizeEvent(QResizeEvent *event) override;
	void hideEvent(QHideEvent *event) override;

private:
	void send();
	void quickReply(const QString &words);
	void addDateIfNew(const QDate &day);
	QWidget *addNote(const QString &text, const QString &role);
	void addRow(QWidget *row, int kind);
	void pruneRows();
	void fitBubble(QLabel *body) const;
	void fitRow(QWidget *row, bool force = false);
	void fitVisible();
	void fitAll();
	int bubbleRoom() const;
	void applyStyle();
	void showPeople();
	void placeNewer();
	void followOrFlag(bool forced);
	void scrollToEnd();
	void markSeen();
	void announce(const QString &text);

	QWidget *head = nullptr;
	QWidget *faces = nullptr;
	QLabel *count = nullptr;
	QLabel *who = nullptr;
	QScrollArea *scroll = nullptr;
	QWidget *inner = nullptr;
	QVBoxLayout *list = nullptr;
	QLabel *empty = nullptr;
	QPushButton *newer = nullptr;
	QWidget *replies = nullptr;
	QPlainTextEdit *input = nullptr;
	QPushButton *sendKey = nullptr;
	QTimer *refit = nullptr;
	QStringList connectedNow, listeningNow;
	QDate lastDay;
	QStringList unseen;
	QList<QWidget *> rows; /* every line in the chat, oldest first */
	int lastKind = 0;      /* what the newest line is: see addRow */
	QString lastFrom;      /* the newest bubble's sender, its side and time: a run needs no name again */
	bool lastMine = false;
	qint64 lastAt = 0;
	QHash<QString, QPointer<QLabel>> stamps; /* the desk's own messages' times and ticks, by id */
	bool followEnd = true;                   /* the chat is scrolled to the newest message */
};
