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
 * The PC app answering the phones while OBS is closed (docs/PROTOCOL.md, "The PC app without
 * OBS"). The plugin is the phones' way in while OBS runs; once OBS has been closed for a while
 * (5 seconds), this takes over the part that doesn't need OBS:
 *
 *  - the beacon on UDP 4467, with "obs":"" and "pcApp":true and this app's own ports, so phones
 *    find the PC as before (the same PC id the plugin uses, from users.json);
 *  - the control channel on TCP 4476, for phones OBS already allowed (users.json): the booth
 *    list (list.*), the clip list beside the recording (clips.write), videos (video.request,
 *    video.fetch, video.list, video.decide, video.settings) and their events. Anything that
 *    needs OBS answers error "obs_closed";
 *  - the finished videos on TCP 4478 (GET /video/<token>, resuming with Range).
 *
 * It stops as soon as OBS is open again, and never listens on the plugin's ports, so the two
 * never get in each other's way. A phone OBS has never allowed is told to open OBS.
 */

#include "booth-lists.hpp"

#include <QHash>
#include <QJsonObject>
#include <QObject>
#include <QPointer>
#include <QTimer>

class CutterEngine;
class QTcpServer;
class QTcpSocket;
class QUdpSocket;

class BoothLink : public QObject {
	Q_OBJECT

public:
	static constexpr quint16 kControlPort = 4476;
	static constexpr quint16 kWebPort = 4478;
	static constexpr quint16 kBeaconPort = 4467;

	explicit BoothLink(CutterEngine *engine, QObject *parent = nullptr);
	~BoothLink() override;

	/* answering phones now (OBS is closed) */
	bool active() const { return on; }
	/* phones connected to this app now */
	int phones() const;

signals:
	void changed();

private:
	struct Client {
		QPointer<QTcpSocket> sock;
		QByteArray buffer;
		QString deviceId;
		QString device;
		bool authed = false;
	};
	struct VideoAsk {
		QString path;
		qint64 made = 0;
	};

	void tick();
	void start();
	void stop();
	void sendBeacon();
	void onConnection();
	void onHttp();
	void onRead(QTcpSocket *sock);
	void handle(Client &c, const QJsonObject &msg);
	void command(Client &c, int id, const QString &cmd, const QJsonObject &args);
	void send(QTcpSocket *sock, const QJsonObject &msg);
	void result(Client &c, int id, bool ok, const QJsonObject &data = {}, const QString &error = {});
	void event(const QString &name, const QJsonObject &data);
	QJsonObject status() const;
	QJsonObject users() const;
	bool isController(const Client &c) const;
	bool maySendLists(const Client &c) const;
	QString recordingPath(const QString &file) const;
	QString fetchVideo(const Client &c, const QJsonObject &args, QJsonObject *out);
	void serveVideo(QTcpSocket *sock, const QByteArray &request);

	CutterEngine *engine;
	BoothLists booth;
	QTcpServer *control = nullptr;
	QTcpServer *web = nullptr;
	QUdpSocket *beacon = nullptr;
	QTimer timer;
	QTimer statusTimer;
	bool on = false;
	qint64 obsGoneSince = 0;
	QHash<QTcpSocket *, Client> clients;
	QHash<QString, VideoAsk> videoAsks;
	QString lastJobs;
};
