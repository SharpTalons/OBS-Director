/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#pragma once

#include <obs-frontend-api.h>
#include <util/platform.h>

#include <QElapsedTimer>
#include <QHostAddress>
#include <QHash>
#include <QSet>
#include <QJsonObject>
#include <QList>
#include <QObject>
#include <QPointer>
#include <QStringList>

#include "recording-catalog.hpp"
#include "booth-lists.hpp"
#include <QTimer>

#include <memory>

class QTcpServer;
class QTcpSocket;
class QUdpSocket;
class DeskDock;
class QMessageBox;
class UdpAudio;
class VideoPreview;
class AacExport;

/*
 * The plugin's side of OBS Director (see docs/PROTOCOL.md):
 *   - TCP 4466: newline-delimited JSON control channel; a phone is approved once in OBS
 *   - UDP 4467: discovery beacon, broadcast every 2 s, and answers to probes
 *   - UDP to the device: program mix as PCM (UdpAudio)
 *   - TCP 4468: H.264 live output frames, opened with a token from video.start
 *   - TCP 4470: the browser version: the page itself over HTTP, then a WebSocket on /ws that
 *     carries the same JSON messages, and the mix and live output as binary frames
 */
class DirectorServer : public QObject {
	Q_OBJECT

public:
	static constexpr quint16 kControlPort = 4466;
	static constexpr quint16 kBeaconPort = 4467;
	static constexpr quint16 kVideoPort = 4468;
	static constexpr quint16 kWebPort = 4470;
	static constexpr int kProtocol = 2; /* 2: approve-once pairing (deviceId), no PIN */

	explicit DirectorServer(DeskDock *dock, QObject *parent = nullptr);
	~DirectorServer() override;

	void handleFrontendEvent(enum obs_frontend_event event);

	/* a phone someone pressed Allow for; it connects without asking again */
	struct TrustedDevice {
		QString id;
		QString name;
		qint64 approvedAt = 0;
		/* may send its clip list to the booth (a listener; the controller always may) */
		bool lists = false;
	};
	/* a device the booth said no to: it isn't asked about again until the booth allows it */
	struct DeniedDevice {
		QString id;
		QString name;
		qint64 at = 0;
	};
	QList<TrustedDevice> trustedDevices() const { return trusted; }
	void forgetDevice(const QString &id);
	/* The one device that may start, stop, pause and resume the recording and end the stream,
	 * chosen in Tools, OBS Director. Empty until one is chosen: then every allowed device may. */
	QString controller() const { return controllerId; }
	void setController(const QString &id);
	void forgetAllDevices();
	/* the one address to show and advertise: the one phones have reached this PC on,
	 * or before any phone has, the PC's main LAN address */
	QString advertisedAddress() const;
	QString primaryAddress() const;
	QString pcName() const;
	/* Tools, OBS Director: how long AAC copies are kept (days, 0 = for ever) and the space they take */
	int keepAacDays() const { return catalog.keepDays; }
	void setKeepAacDays(int days);
	qint64 aacCopiesBytes() const { return catalog.copiesBytes(); }
	/* where to open the browser version, e.g. http://192.168.1.24:4470 */
	QString webAddress() const;

signals:
	void devicesChanged();
	void addressChanged();

private slots:
	void onNewConnection();
	void onBeaconReadyRead();
	void onVideoConnection();
	void onWebConnection();
	void sendStatus();
	void sendBeacon();

private:
	struct Client {
		QTcpSocket *sock = nullptr;
		bool authed = false;
		bool pending = false; /* waiting for Allow or Deny in OBS */
		QPointer<QMessageBox> prompt;
		QString device;
		QString deviceId;
		QString ip;
		quint16 audioPort = 0;
		bool listening = false;
		QString videoToken;
		QTcpSocket *videoSock = nullptr;
		qint64 connectedAt = 0;
		/* a browser: messages are WebSocket frames, and the mix and live output come over
		 * the same connection instead of UDP and TCP 4468 */
		bool ws = false;
		QByteArray wsBuf;
		bool wsAudio = false;
		bool wsVideo = false;
		bool wsVideoNeedKey = true;
	};

	void onReadyRead(QTcpSocket *sock);
	void onDisconnected(QTcpSocket *sock);
	void handleMessage(Client &c, const QJsonObject &msg);
	void handleCommand(Client &c, int id, const QString &cmd, const QJsonObject &args);
	void send(QTcpSocket *sock, const QJsonObject &msg);
	void broadcast(const QJsonObject &msg);
	void event(const QString &name, const QJsonObject &data = QJsonObject());
	void result(Client &c, int id, bool ok, const QJsonObject &data = QJsonObject(),
		    const QString &error = QString());
	QJsonObject buildStatus();
	void updatePresence();
	void updateVideo();
	void sendVideoFrame(const QByteArray &frame);
	void loadConfig();
	void saveConfig();
	QString controllerId;
	QList<DeniedDevice> denied;
	bool isDenied(const QString &id) const;
	void deny(const QString &id, const QString &name);
	/* a listener the booth lets send its clip list (the controller syncs the official list instead) */
	bool maySendLists(const Client &c) const;
	void setLists(const QString &id, bool on);
	/* Users, for the OBS Director app on the PC: users.json in BoothFiles::root() says who is
	 * allowed, waiting or denied and who is online; the app answers with files in actions/, and
	 * gets word of new things to show (a phone asking to connect, a clip list) in inbox/. */
	void writeUsers();
	void readUserActions();
	void inbox(const QJsonObject &note);
	/* a phone's or browser's message the desk hasn't seen: a note for the OBS Director app, or,
	 * while that isn't running, OBS's own tray icon */
	void tellDesk(const QString &id);
	QSet<QString> notedMessages; /* the app was told of these: it hears when they're read */
	/* the desk writes, from the dock or from the app */
	void postDesk(const QString &text);
	QString submitList(Client &c, const QJsonObject &args, QJsonObject *out);
	/* Videos for a phone: video.fetch gives a token, GET /video/<token> sends the file (Range works);
	 * a 720p copy is made first by the PC app when asked for */
	struct VideoAsk {
		QString path;
		qint64 made = 0;
		QString stamp; /* the file as it was: one renamed over it isn't sent */
	};
	QHash<QString, VideoAsk> videoAsks;
	QString fetchVideo(const Client &c, const QJsonObject &args, QJsonObject *out);
	void serveVideo(QTcpSocket *sock, const QByteArray &token, const QHash<QByteArray, QByteArray> &headers);
	bool mayControl(const Client &c) const;
	bool maySendClipList(const Client &c) const;
	void sendControl(); /* tells every device whether it may control the recording */

	/* the browser version (web-server.cpp) */
	void acceptClient(QTcpSocket *sock, bool ws);
	void onHttpReadyRead(QTcpSocket *sock);
	void serveFile(QTcpSocket *sock, const QByteArray &path, const QByteArray &host);
	void upgradeToWebSocket(QTcpSocket *sock, const QByteArray &key, const QByteArray &rest);
	/* tells a sender it sent too much, and closes it; what still arrives is thrown away */
	void tooLarge(QTcpSocket *sock);
	void readWebSocket(QTcpSocket *sock);
	void wsWrite(QTcpSocket *sock, quint8 opcode, const QByteArray &payload);
	void sendAudioToBrowsers(const QByteArray &packet);
	void sendVideoToBrowsers(const QByteArray &frame);
	void updateBrowserAudio();
	bool allowedHost(const QByteArray &host) const;
	QTcpServer *webServer = nullptr;
	QHash<QTcpSocket *, QByteArray> httpPending;

	DeskDock *dock;
	QTcpServer *server;
	QTcpServer *videoServer;
	QUdpSocket *beacon;
	QTimer statusTimer;
	QTimer beaconTimer;
	QHash<QTcpSocket *, Client> clients;
	std::unique_ptr<UdpAudio> audio;
	std::unique_ptr<VideoPreview> preview;
	QList<TrustedDevice> trusted;
	QString pcId;         /* stable, so a phone can tell one PC heard on two adapters is one PC */
	QString phoneAddress; /* this PC's address on the network phones are on */
	void notePhoneSeen(const QHostAddress &phone, const QHostAddress &local = QHostAddress());

	/* after Deny (or no answer), an address waits before it may ask again */
	QHash<QString, qint64> lockouts;
	bool lockedOut(const QString &ip);
	void lockOut(const QString &ip, qint64 ms);
	/* wrong PINs from each address: (how many, since when) */
	QHash<QString, QPair<int, qint64>> pinFails;
	int unpairedCount() const;
	int openPrompts() const;
	bool isTrusted(const QString &id) const;
	void askApproval(Client &c);
	void trust(const Client &c);
	void admit(Client &c);
	void refuse(Client &c, const char *code, const QString &message, qint64 lockMs);
	QByteArray beaconPayload() const;
	qint64 probeWindowStart = 0;
	int probeReplies = 0;

	/* who last asked to start or stop the recording, so the app can tell "it wasn't you" */
	QString pendingRecordBy;
	QString lastStopBy;

	qint64 streamStartMs = 0;
	uint64_t lastStreamBytes = 0;
	qint64 lastStreamBytesAt = 0;
	double streamKbps = 0;
	os_cpu_usage_info_t *cpu = nullptr;
	double cpuUsage = 0;
	QString lastFile;
	/* Every recording OBS made while the plugin ran, and the AAC copy of its sound made when it
	 * stopped (catalog.json, kept across restarts). clips.write may only write next to one of these. */
	RecordingCatalog catalog;
	/* the official clip lists, video requests and Clip Cutter's jobs (booth-lists.cpp) */
	BoothLists booth;
	QTimer boothTimer;
	QString lastJobsJson;
	QHash<QString, qint64> orderSaid; /* device id -> when its new order was last logged */
	bool handleBoothCommand(Client &c, int id, const QString &cmd, const QJsonObject &args);
	void pollBooth();
	void startCutter();
	CatalogEntry &rememberRecording(const QString &path);
	void loadRecordings();
	void saveRecordings();
	/* the recording that is running: when it started and its tracks, for its catalog entry */
	qint64 recStartedAt = 0;
	int recTracks = 1;
	static int recordingTracks();
	/* The full path of a recording OBS made, by its file name: one this plugin saw made (kept
	 * across OBS restarts), or one in OBS's recording folder. Empty if neither. */
	QString recordingPath(const QString &file);
	/* the name OBS would give a recording started now, without its extension */
	QString nextRecordingName() const;

	/* The AAC copy: when a recording stops, OBS's FFmpeg takes its sound (the track the phones
	 * hear) out into <name>.m4a next to it, one at a time, never while OBS records; a phone or
	 * browser fetches it from GET /aac/<token> on the web port, resuming with Range. */
	AacExport *aac = nullptr;
	QStringList aacQueue;
	void queueAac(const QString &file, bool first = false);
	void pumpAac();
	void onAacFinished(const QString &file, bool ok, const QString &error, const QString &sha256, qint64 bytes,
			   int ordinal);
	QJsonObject aacReady(CatalogEntry &e);
	void serveAac(QTcpSocket *sock, const QByteArray &token, const QHash<QByteArray, QByteArray> &headers);
	/* Stills from a recording, for Clip Studio on a phone: recording.frames gives a token for each
	 * moment, and GET /frame/<token> answers that frame as a JPEG, made by FFmpeg (Clip Cutter's). */
	struct FrameAsk {
		QString path;
		qint64 atMs = 0;
		int width = 1080;
		qint64 made = 0;
	};
	QHash<QString, FrameAsk> frameAsks;
	void serveFrame(QTcpSocket *sock, const QByteArray &token);
	/* copies past Tools, OBS Director's keep-for are deleted (never one a phone still waits for) */
	QTimer retentionTimer;
	void applyRetention();

	/* the desk chat: everyone connected sees every message (kept for this OBS session) */
	struct ChatMessage {
		QString id;
		QString from;
		QString fromDevice; /* the sender's deviceId, never sent out; empty for the desk */
		QString text;
		qint64 at = 0;
		bool seen = false; /* seen by someone: the desk, or another phone or browser with Desk open */
		struct Seer {
			QString name;
			QString deviceId; /* empty for the desk */
			qint64 at = 0;
		};
		QList<Seer> seenBy; /* who has seen it, first look only, oldest first */
	};
	QList<ChatMessage> chat;
	/* [name] (the desk when [deviceId] is empty) has these on screen: their senders' ticks turn blue */
	void markSeen(const QStringList &ids, const QString &name, const QString &deviceId);
	QJsonObject chatJson(const ChatMessage &m, const Client &to) const;
	void postChat(const ChatMessage &m);
};
