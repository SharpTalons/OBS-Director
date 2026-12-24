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
 * Users (27-rest-pc-app, 26 and 27): the list of every phone and browser on the left (who asks to
 * connect on top as amber cards with Allow and Deny, then the controller and the allowed ones, the
 * booth's PIN, and the denied folded at the end) and the chosen person on the right, with what
 * they may do (a tick for what everyone has, a switch only for what can be changed) and the clip
 * lists they sent (Open, Add to booth list, then Added and Show in Services). Below 1100 px wide
 * the person slides over the list, with Back. The plugin in OBS keeps the truth: it writes
 * users.json and users/<id>.json in the shared folder; this page writes its answers to
 * actions/<id>.json, which the plugin reads within two seconds (or when OBS next opens).
 */

#include <QJsonArray>
#include <QJsonObject>
#include <QWidget>

#include <functional>

class QScrollArea;
class QResizeEvent;
class QFrame;
class QPushButton;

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

	/* who is shown on the right, empty when nobody */
	QString shownPerson() const { return current; }
	/* the list and the person side by side (1100 px and wider) */
	bool isWide() const;
	/* lights a person's row (or their asking card) for two seconds */
	void light(const QString &id);
	/* the box with the QR code and the address */
	void connectDevice();

	/* the booth's answer for the plugin: allow, deny, lists, controller, remove */
	static void act(const QString &action, const QString &id, const QJsonObject &extra = {});
	static QString userFile(const QString &id);

signals:
	void changed();
	/* a clip list went on the booth list: its day on Services */
	void showService(const QString &file);

protected:
	void resizeEvent(QResizeEvent *e) override;

private:
	void layoutSides();
	void fillList();
	void fillPerson();
	QJsonObject person(const QString &id) const;
	void openList(const QJsonObject &list, const QString &name);
	/* by what the list is (its recording and when it was sent), read fresh */
	void openListOf(const QString &id, const QString &file, qint64 sent, const QString &name);
	void addList(const QString &id, const QString &name, const QString &file, qint64 sent);
	/* after the event that asks for it, on this page (it builds the page again, the key too) */
	void later(std::function<void()> fn) { QMetaObject::invokeMethod(this, std::move(fn), Qt::QueuedConnection); }
	void markSeen(const QString &id);
	void roles();

	QWidget *listSide = nullptr;
	QFrame *personSide = nullptr;
	QScrollArea *listScroll = nullptr, *personScroll = nullptr;
	QPushButton *connectKey = nullptr;
	bool deniedOpen = false;
	QJsonObject data;
	qint64 stamp = -1;
	QString current;       /* the person shown, if any */
	qint64 seenBefore = 0; /* when their lists were last looked at, before this visit */
};
