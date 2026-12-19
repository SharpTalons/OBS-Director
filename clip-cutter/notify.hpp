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
 * booth must answer (a new phone wants to connect, a clip list arrived). Windows' own tray
 * balloons can't carry buttons, so this is a small window of ours that stays on top without
 * taking the keyboard from OBS. Several stack upwards.
 */

#include <QPointer>
#include <QWidget>

#include <functional>

class Notice : public QWidget {
	Q_OBJECT

public:
	struct Button {
		QString text;
		std::function<void()> act;
		bool main = false;
	};
	/* shows it at once; it closes itself after [ms] (0: stays until a button is pressed) */
	/* glyph: the picture in the round on the left ("person", "list") */
	static Notice *show(const QString &key, const QString &glyph, const QString &title, const QString &text,
			    const QList<Button> &buttons, int ms = 0);
	/* closes the notice shown under [key], if any (answered somewhere else) */
	static void dismiss(const QString &key);
	static bool showing(const QString &key);

protected:
	void paintEvent(QPaintEvent *e) override;
	void closeEvent(QCloseEvent *e) override;

private:
	Notice(const QString &key);
	static void place();
	QString key;
};
