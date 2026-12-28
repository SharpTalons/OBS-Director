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
 * A notification in the bottom right corner of the screen with its own buttons, for things the
 * booth must answer (a new phone wants to connect, a clip list arrived, videos are ready). Windows'
 * own tray balloons can't carry buttons, so this is a small window of ours that stays on top
 * without taking the keyboard from OBS. One card style (27-rest-pc-app, 30): a coloured round
 * icon, a title, one line, two equal keys and ✕. Several stack, the newest at the bottom; showing
 * one under a key already shown changes it in place, which is how several of one kind join
 * ("2 videos are ready"). A click on the card leads to what it is about. A message to the desk is
 * one of these too: its words cut after four lines, keys of 48, no click on the card, and a line
 * to type a reply in.
 */

#include <QPointer>
#include <QWidget>

class QLineEdit;
class QTimer;

#include <functional>

class Notice : public QWidget {
	Q_OBJECT

public:
	struct Button {
		QString text;
		std::function<void()> act;
		bool main = false;
		bool keep = false; /* the notice stays after it */
	};
	/* shows it at once; it closes itself after [ms] (0: stays until a button is pressed) */
	/* glyph: the picture in the round on the left ("phone", "list", "movie", "failed"); [open]: a click on
	 * the card, away from its keys */
	static Notice *show(const QString &key, const QString &glyph, const QString &title, const QString &text,
			    const QList<Button> &buttons, int ms = 0, std::function<void()> open = {});
	/* a message: stays until answered or ✕; [more] is a line over the words ("3 new messages") */
	static Notice *message(const QString &key, const QString &title, const QString &more, const QString &text,
			       const QList<Button> &buttons);
	/* a line to type in instead of the keys, with Send; [send] says whether it went ([why] not) */
	void askReply(std::function<bool(const QString &text, QString *why)> send);
	/* every notice shown now, oldest first (the tests) */
	static QList<Notice *> all();
	QString keyName() const { return key; }
	QString title() const { return titleText; }
	QString line() const { return lineText; }
	/* runs once when it closes, however it closes (a join forgets what it held) */
	std::function<void()> gone;
	/* closes the notice shown under [key], if any (answered somewhere else) */
	static void dismiss(const QString &key);
	static bool showing(const QString &key);

protected:
	bool event(QEvent *e) override;
	void paintEvent(QPaintEvent *e) override;
	void closeEvent(QCloseEvent *e) override;
	void keyPressEvent(QKeyEvent *e) override;
	void mouseReleaseEvent(QMouseEvent *e) override;

private:
	Notice(const QString &key);
	void fill();
	void sizeToWords();
	void sendReply();
	static void place();
	QString key, titleText, lineText, moreText, glyphName, replyWhy;
	QList<Button> keys;
	bool isMessage = false;
	std::function<bool(const QString &, QString *)> reply; /* set while the reply line is open */
	QPointer<QLineEdit> replyLine;
	std::function<void()> onOpen;
	QTimer *timer = nullptr;
};
