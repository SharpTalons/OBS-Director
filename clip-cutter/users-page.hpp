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
 * Users, as the approved mock-ups: every phone and browser that asked to connect to OBS Director,
 * in four cards (waiting for the booth's OK, the controller, allowed, denied), and a person's page
 * with what they may do and the clip lists they sent. The plugin in OBS keeps the truth: it writes
 * users.json and users/<id>.json in the shared folder; this page writes its answers to
 * actions/<id>.json, which the plugin reads within two seconds (or when OBS next opens).
 */

#include <QJsonArray>
#include <QJsonObject>
#include <QWidget>

class QScrollArea;
class QStackedWidget;

class UsersPage : public QWidget {
	Q_OBJECT

public:
	explicit UsersPage(QWidget *parent = nullptr);
	/* reads users.json again if it changed; true if it did */
	bool refresh(bool force = false);
	/* the list of everyone, or one person's page */
	void showList();
	void openPerson(const QString &id);
	/* people waiting for an answer, and clip lists nobody looked at yet: the taskbar number */
	int needsYou() const;
	QJsonObject users() const { return data; }

	/* the booth's answer for the plugin: allow, deny, lists, controller, remove */
	static void act(const QString &action, const QString &id, const QJsonObject &extra = {});
	static QString userFile(const QString &id);

signals:
	void changed();

private:
	void fillList();
	void fillPerson();
	QJsonObject person(const QString &id) const;
	void openList(const QJsonObject &list, const QString &name);
	void addList(const QString &id, const QString &name, int index);
	void markSeen(const QString &id);
	void roles();
	void showQr(const QString &web);

	QStackedWidget *stack = nullptr;
	QScrollArea *listScroll = nullptr, *personScroll = nullptr;
	QJsonObject data;
	qint64 stamp = -1;
	QString current;       /* the person shown, if any */
	qint64 seenBefore = 0; /* when their lists were last looked at, before this visit */
};
