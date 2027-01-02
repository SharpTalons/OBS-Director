/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "director-server.hpp"

#include <utility>

#include "desk-dock.hpp"
#include "udp-audio.hpp"
#include "video-preview.hpp"
#include "aac-export.hpp"
#include "booth-lists.hpp"

#include <obs-module.h>
#include <obs.h>
#include <plugin-support.h>
#include <util/bmem.h>
#include <util/platform.h>
#include <util/config-file.h>
#include <obs-frontend-api.h>

#include <algorithm>
#include <cstring>

#include <QDateTime>
#include <QFile>
#include <QSet>
#include <QLockFile>
#include <QProcess>
#include <QDir>
#include <QFileInfo>
#include <QSaveFile>
#include <QHostAddress>
#include <QHostInfo>
#include <QApplication>
#include <QJsonArray>
#include <QJsonDocument>
#include <QMainWindow>
#include <QMessageBox>
#include <QPushButton>
#include <QRegularExpression>
#include <QSystemTrayIcon>
#include <QUuid>
#include <QNetworkDatagram>
#include <QNetworkInterface>
#include <QRandomGenerator>
#include <QTcpServer>
#include <QTcpSocket>
#include <QUdpSocket>

namespace {

QString ipv4Of(const QHostAddress &addr)
{
	bool ok = false;
	quint32 v4 = addr.toIPv4Address(&ok);
	return ok ? QHostAddress(v4).toString() : addr.toString();
}

QString outputPath(obs_output_t *out)
{
	if (!out)
		return QString();
	obs_data_t *s = obs_output_get_settings(out);
	/* Only a file path: a custom FFmpeg "url" output can hold a stream key. */
	QString p = QString::fromUtf8(obs_data_get_string(s, "path"));
	obs_data_release(s);
	return p;
}

void putLen(QByteArray &b, quint32 v)
{
	for (int i = 0; i < 4; i++)
		b.append(char((v >> (8 * i)) & 0xff));
}

void put64(QByteArray &b, qint64 v)
{
	for (int i = 0; i < 8; i++)
		b.append(char((quint64(v) >> (8 * i)) & 0xff));
}

/* Compares without stopping at the first difference, so timing says nothing about a phone ID. */
bool sameSecret(const QString &a, const QString &b)
{
	const QByteArray x = a.toUtf8(), y = b.toUtf8();
	if (x.size() != y.size())
		return false;
	unsigned char diff = 0;
	for (int i = 0; i < x.size(); i++)
		diff |= static_cast<unsigned char>(x[i] ^ y[i]);
	return diff == 0;
}

constexpr int kMaxUnpaired = 8;
constexpr int kMaxPrompts = 3;              /* Allow/Deny prompts open at once */
constexpr int kMaxTrusted = 50;             /* approved phones remembered */
constexpr qint64 kApprovalWaitMs = 120000;  /* how long a phone waits for an answer */
constexpr qint64 kDeniedWaitMs = 60000;     /* after Deny, before that address may ask again */
constexpr int kPinTries = 5;                /* wrong PINs from one address before it must wait */
constexpr qint64 kPinWaitMs = 5 * 60000;    /* and how long */
constexpr qint64 kUnansweredWaitMs = 30000; /* after no answer */
constexpr int kMaxProbeRepliesPerSec = 20;

} // namespace

/* Takes an Allow box away without it counting as an answer, whatever Qt does on close: the
 * timeout, the phone giving up, an answer from the PC app, OBS closing. */
static void closePrompt(QPointer<QMessageBox> &prompt)
{
	QMessageBox *box = prompt;
	prompt = nullptr;
	ObsLook::dismissBox(box);
}

DirectorServer::DirectorServer(DeskDock *d, QObject *parent)
	: QObject(parent),
	  dock(d),
	  server(new QTcpServer(this)),
	  videoServer(new QTcpServer(this)),
	  beacon(new QUdpSocket(this)),
	  audio(std::make_unique<UdpAudio>())
{
	loadConfig();
	loadRecordings();

	/* the booth list and Clip Cutter: a recording's path from its name, as for clips.write */
	booth.resolve = [this](const QString &file) {
		return recordingPath(file);
	};
	booth.load();
	connect(&boothTimer, &QTimer::timeout, this, &DirectorServer::pollBooth);
	boothTimer.start(2000);
	connect(this, &DirectorServer::devicesChanged, this, &DirectorServer::writeUsers);
	/* The PC app starts in the taskbar when OBS opens, unless it is set to start only when opened
	 * (its Settings, "Start OBS Director"); then only if videos are still waiting to be made */
	QTimer::singleShot(8000, this, [this]() {
		const QJsonObject s = BoothFiles::readJson(QDir(BoothFiles::root()).filePath("cutter/settings.json"));
		if (s.value("startWhen").toString() == "manual") {
			bool waiting = false;
			for (const QJsonValue &v : booth.jobs()) {
				const QString st = v.toObject().value("state").toString();
				waiting |= st.isEmpty() || st == "waiting" || st == "cutting" || st == "checking";
			}
			if (!waiting)
				return;
		}
		startCutter();
	});

	aac = new AacExport(this);
	connect(aac, &AacExport::progress, this, [this](const QString &file, int pct) {
		event("aac.progress", QJsonObject{{"file", file}, {"percent", pct}});
	});
	connect(aac, &AacExport::finished, this, &DirectorServer::onAacFinished);
	/* copies that were being made when OBS closed are made again; old ones go after their time */
	for (CatalogEntry *e : catalog.all())
		if (e->aac.state == "making")
			queueAac(e->file);
	connect(&retentionTimer, &QTimer::timeout, this, &DirectorServer::applyRetention);
	retentionTimer.start(3600 * 1000);
	QTimer::singleShot(30 * 1000, this, [this]() {
		applyRetention();
		pumpAac();
	});

	preview = std::make_unique<VideoPreview>([this](const uint8_t *data, size_t size, int64_t ptsUs, bool key,
							bool config) {
		/* Called on the encoder thread: frame it here, write it on the Qt thread. */
		QByteArray frame;
		frame.reserve(int(size) + 17);
		frame.append("ODV1", 4);
		putLen(frame, quint32(size));
		frame.append(char((config ? 1 : 0) | (key ? 2 : 0)));
		put64(frame, ptsUs);
		frame.append(reinterpret_cast<const char *>(data), int(size));
		QMetaObject::invokeMethod(this, [this, frame]() { sendVideoFrame(frame); }, Qt::QueuedConnection);
	});

	connect(server, &QTcpServer::newConnection, this, &DirectorServer::onNewConnection);
	if (!server->listen(QHostAddress::AnyIPv4, kControlPort))
		obs_log(LOG_ERROR, "could not listen on TCP %d: %s", kControlPort,
			server->errorString().toUtf8().constData());

	/* Browsers get the mix over their WebSocket; the tap runs on the audio thread. */
	audio->setTap([this](const uint8_t *packet, size_t size) {
		QByteArray p(reinterpret_cast<const char *>(packet), int(size));
		QMetaObject::invokeMethod(this, [this, p]() { sendAudioToBrowsers(p); }, Qt::QueuedConnection);
	});

	webServer = new QTcpServer(this);
	connect(webServer, &QTcpServer::newConnection, this, &DirectorServer::onWebConnection);
	if (!webServer->listen(QHostAddress::AnyIPv4, kWebPort)) {
		/* The PC app serves the browser version here while OBS is closed, and lets go of the
		 * port within a few seconds of OBS opening: keep trying until it is free. */
		obs_log(LOG_INFO, "TCP %d for the browser version is busy (the PC app?); trying again", kWebPort);
		auto *retryWeb = new QTimer(this);
		connect(retryWeb, &QTimer::timeout, this, [this, retryWeb]() {
			if (!webServer->listen(QHostAddress::AnyIPv4, kWebPort))
				return;
			obs_log(LOG_INFO, "listening on TCP %d for the browser version", kWebPort);
			retryWeb->deleteLater();
		});
		retryWeb->start(1000);
	}

	connect(videoServer, &QTcpServer::newConnection, this, &DirectorServer::onVideoConnection);
	if (!videoServer->listen(QHostAddress::AnyIPv4, kVideoPort))
		obs_log(LOG_WARNING, "could not listen on TCP %d for video", kVideoPort);

	cpu = os_cpu_usage_info_start();

	connect(&statusTimer, &QTimer::timeout, this, &DirectorServer::sendStatus);
	statusTimer.start(250);
	/* Phones can also ask "who's there?" on the beacon port, to name a PC typed in by
	 * address and to answer a Search at once. */
	if (beacon->bind(QHostAddress::AnyIPv4, kBeaconPort, QUdpSocket::ShareAddress | QUdpSocket::ReuseAddressHint))
		connect(beacon, &QUdpSocket::readyRead, this, &DirectorServer::onBeaconReadyRead);
	else
		obs_log(LOG_WARNING, "could not listen on UDP %d for probes; the beacon still works", kBeaconPort);
	connect(&beaconTimer, &QTimer::timeout, this, &DirectorServer::sendBeacon);
	beaconTimer.start(2000);
	sendBeacon();

	if (obs_frontend_recording_active()) {
		audio->recordingStarted();
		audio->recordingPaused(obs_frontend_recording_paused());
	}
	if (obs_frontend_streaming_active())
		streamStartMs = QDateTime::currentMSecsSinceEpoch();

	updatePresence();
	/* the desk writes in the chat */
	connect(dock, &DeskDock::sent, this, &DirectorServer::postDesk);
	/* the desk has read these: their senders' ticks turn blue */
	connect(dock, &DeskDock::seen, this,
		[this](const QStringList &ids) { markSeen(ids, tr("OBS desk"), QString()); });

	obs_log(LOG_INFO, "listening on TCP %d (control), %d (video), %d (browser); beacon on UDP %d", kControlPort,
		kVideoPort, kWebPort, kBeaconPort);
}

DirectorServer::~DirectorServer()
{
	statusTimer.stop();
	beaconTimer.stop();
	/* first the timer, so nothing writes the state fresh again */
	boothTimer.stop();
	booth.writeClosed();
	preview->stop();
	audio->setTapEnabled(false);
	audio->setTap(nullptr);
	audio->clearDestinations();
	for (auto it = clients.begin(); it != clients.end(); ++it) {
		/* no Allow box left on the screen with nobody behind it */
		closePrompt(it->prompt);
		if (it->videoSock)
			it->videoSock->close();
		it->sock->close();
	}
	if (cpu)
		os_cpu_usage_info_destroy(cpu);
}

/* ---------------- config: approved phones ---------------- */

void DirectorServer::loadConfig()
{
	char *path = obs_module_config_path("config.json");
	obs_data_t *data = path ? obs_data_create_from_json_file_safe(path, "bak") : nullptr;
	bfree(path);
	/* OBS reinstalled, or a backup put back by the PC app: the booth folder keeps a copy of this
	 * list, used while OBS's own has no devices in it */
	auto deviceCount = [](obs_data_t *d) {
		obs_data_array_t *a = d ? obs_data_get_array(d, "devices") : nullptr;
		const size_t n = a ? obs_data_array_count(a) : 0;
		obs_data_array_release(a);
		return n;
	};
	if (deviceCount(data) == 0) {
		const QByteArray mirror = QDir(BoothFiles::root()).filePath("plugin-config.json").toUtf8();
		obs_data_t *copy = obs_data_create_from_json_file_safe(mirror.constData(), "bak");
		if (deviceCount(copy) > 0) {
			obs_data_release(data);
			data = copy;
			obs_log(LOG_INFO, "allowed devices taken from the booth folder's copy");
		} else {
			obs_data_release(copy);
		}
	}
	if (data) {
		pcId = QString::fromUtf8(obs_data_get_string(data, "pcId"));
		controllerId = QString::fromUtf8(obs_data_get_string(data, "controller"));
	}
	if (pcId.isEmpty()) {
		pcId = QUuid::createUuid().toString(QUuid::WithoutBraces);
		saveConfig();
	}
	if (!data)
		return;
	obs_data_array_t *arr = obs_data_get_array(data, "devices");
	for (size_t i = 0, n = arr ? obs_data_array_count(arr) : 0; i < n; i++) {
		obs_data_t *d = obs_data_array_item(arr, i);
		TrustedDevice t;
		t.id = QString::fromUtf8(obs_data_get_string(d, "id"));
		t.name = QString::fromUtf8(obs_data_get_string(d, "name"));
		t.approvedAt = obs_data_get_int(d, "approvedAt");
		t.lists = obs_data_get_bool(d, "lists");
		if (!t.id.isEmpty())
			trusted << t;
		obs_data_release(d);
	}
	obs_data_array_release(arr);
	obs_data_array_t *den = obs_data_get_array(data, "denied");
	for (size_t i = 0, n = den ? obs_data_array_count(den) : 0; i < n; i++) {
		obs_data_t *d = obs_data_array_item(den, i);
		DeniedDevice x;
		x.id = QString::fromUtf8(obs_data_get_string(d, "id"));
		x.name = QString::fromUtf8(obs_data_get_string(d, "name"));
		x.at = obs_data_get_int(d, "at");
		if (!x.id.isEmpty())
			denied << x;
		obs_data_release(d);
	}
	obs_data_array_release(den);
	obs_data_release(data);
}

void DirectorServer::saveConfig()
{
	char *dir = obs_module_config_path("");
	if (dir) {
		os_mkdirs(dir);
		bfree(dir);
	}
	char *path = obs_module_config_path("config.json");
	if (!path)
		return;
	obs_data_t *data = obs_data_create();
	obs_data_set_string(data, "pcId", pcId.toUtf8().constData());
	obs_data_set_string(data, "controller", controllerId.toUtf8().constData());
	obs_data_array_t *arr = obs_data_array_create();
	for (const TrustedDevice &t : trusted) {
		obs_data_t *d = obs_data_create();
		obs_data_set_string(d, "id", t.id.toUtf8().constData());
		obs_data_set_string(d, "name", t.name.toUtf8().constData());
		obs_data_set_int(d, "approvedAt", t.approvedAt);
		obs_data_set_bool(d, "lists", t.lists);
		obs_data_array_push_back(arr, d);
		obs_data_release(d);
	}
	obs_data_set_array(data, "devices", arr);
	obs_data_array_release(arr);
	obs_data_array_t *den = obs_data_array_create();
	for (const DeniedDevice &x : denied) {
		obs_data_t *d = obs_data_create();
		obs_data_set_string(d, "id", x.id.toUtf8().constData());
		obs_data_set_string(d, "name", x.name.toUtf8().constData());
		obs_data_set_int(d, "at", x.at);
		obs_data_array_push_back(den, d);
		obs_data_release(d);
	}
	obs_data_set_array(data, "denied", den);
	obs_data_array_release(den);
	obs_data_save_json_safe(data, path, "tmp", "bak");
	/* a copy in the booth folder, which the PC app backs up and survives reinstalling OBS */
	if (QDir().mkpath(BoothFiles::root())) {
		const QByteArray mirror = QDir(BoothFiles::root()).filePath("plugin-config.json").toUtf8();
		obs_data_save_json_safe(data, mirror.constData(), "tmp", "bak");
	}
	obs_data_release(data);
	bfree(path);
}

bool DirectorServer::mayControl(const Client &c) const
{
	return controllerId.isEmpty() || c.deviceId == controllerId;
}

bool DirectorServer::maySendClipList(const Client &c) const
{
	/* the clip list beside the recording is the booth's: only the chosen controller writes it,
	 * and while every device may control, nobody does, so phones don't overwrite each other */
	return !controllerId.isEmpty() && c.deviceId == controllerId;
}

void DirectorServer::sendControl()
{
	for (auto it = clients.begin(); it != clients.end(); ++it) {
		if (!it->authed)
			continue;
		QJsonObject m;
		m["type"] = "event";
		m["event"] = "control";
		m["data"] = QJsonObject{{"canControl", mayControl(*it)},
					{"canSendClipList", maySendClipList(*it)},
					{"canSendLists", maySendLists(*it)},
					{"hasController", !controllerId.isEmpty()}};
		send(it->sock, m);
	}
}

void DirectorServer::setController(const QString &id)
{
	if (controllerId == id)
		return;
	controllerId = id;
	saveConfig();
	QString name;
	for (const TrustedDevice &t : trusted)
		if (t.id == id)
			name = t.name;
	dock->addFeed(id.isEmpty() ? tr("Every allowed device may start and stop the recording")
				   : tr("%1 now controls the recording").arg(name));
	sendControl();
	emit devicesChanged();
}

void DirectorServer::forgetDevice(const QString &id)
{
	for (int i = trusted.size() - 1; i >= 0; i--)
		if (trusted[i].id == id)
			trusted.removeAt(i);
	const bool wasController = controllerId == id;
	if (wasController)
		controllerId.clear();
	saveConfig();
	if (wasController)
		sendControl();
	/* a forgotten phone that's connected now is let go at once */
	for (auto it = clients.begin(); it != clients.end(); ++it)
		if (it->authed && it->deviceId == id)
			it->sock->disconnectFromHost();
	emit devicesChanged();
}

void DirectorServer::forgetAllDevices()
{
	trusted.clear();
	controllerId.clear();
	saveConfig();
	for (auto it = clients.begin(); it != clients.end(); ++it)
		if (it->authed)
			it->sock->disconnectFromHost();
	emit devicesChanged();
}

namespace {

bool isUsableLan(const QHostAddress &a)
{
	if (a.protocol() != QAbstractSocket::IPv4Protocol || a.isLoopback() || a.isNull())
		return false;
	/* 169.254.x.x is what Windows gives an adapter with no network: never useful */
	return !a.isInSubnet(QHostAddress(QStringLiteral("169.254.0.0")), 16);
}

bool isPrivate(const QHostAddress &a)
{
	return a.isInSubnet(QHostAddress(QStringLiteral("192.168.0.0")), 16) ||
	       a.isInSubnet(QHostAddress(QStringLiteral("10.0.0.0")), 8) ||
	       a.isInSubnet(QHostAddress(QStringLiteral("172.16.0.0")), 12);
}

/* Hyper-V, WSL, VPN and VM adapters: a phone on the Wi-Fi can't reach these. */
bool isVirtual(const QNetworkInterface &iface)
{
	if (iface.type() == QNetworkInterface::Virtual || iface.type() == QNetworkInterface::Loopback)
		return true;
	const QString n = (iface.humanReadableName() + QLatin1Char(' ') + iface.name()).toLower();
	static const char *const kVirtual[] = {"vethernet", "hyper-v",   "wsl",      "virtualbox", "vmware",
					       "vpn",       "tailscale", "zerotier", "hamachi",    "bluetooth",
					       "tap-",      "tun",       "docker"};
	for (const char *k : kVirtual)
		if (n.contains(QLatin1String(k)))
			return true;
	return false;
}

} // namespace

QString DirectorServer::primaryAddress() const
{
	/* The address Windows would send through to reach the network: connecting a UDP
	 * socket only picks a route, it sends nothing. */
	QUdpSocket probe;
	probe.connectToHost(QHostAddress(QStringLiteral("8.8.8.8")), 53);
	if (probe.waitForConnected(300) && isUsableLan(probe.localAddress()) && isPrivate(probe.localAddress()))
		return ipv4Of(probe.localAddress());

	/* No route out (a LAN without internet): the first real, private adapter address. */
	QString fallback;
	for (const QNetworkInterface &iface : QNetworkInterface::allInterfaces()) {
		if (!(iface.flags() & QNetworkInterface::IsUp) || !(iface.flags() & QNetworkInterface::IsRunning) ||
		    isVirtual(iface))
			continue;
		for (const QNetworkAddressEntry &e : iface.addressEntries()) {
			if (!isUsableLan(e.ip()))
				continue;
			if (isPrivate(e.ip()))
				return e.ip().toString();
			if (fallback.isEmpty())
				fallback = e.ip().toString();
		}
	}
	return fallback;
}

QString DirectorServer::advertisedAddress() const
{
	/* Keep showing the address phones reached us on while this PC still has it. */
	if (!phoneAddress.isEmpty())
		for (const QHostAddress &a : QNetworkInterface::allAddresses())
			if (ipv4Of(a) == phoneAddress)
				return phoneAddress;
	return primaryAddress();
}

void DirectorServer::notePhoneSeen(const QHostAddress &phone, const QHostAddress &local)
{
	/* Which of this PC's addresses is on the phone's network? */
	QString mine = local.isNull() ? QString() : ipv4Of(local);
	if (mine.isEmpty() || mine == QLatin1String("0.0.0.0")) {
		QHostAddress p(ipv4Of(phone));
		for (const QNetworkInterface &iface : QNetworkInterface::allInterfaces())
			for (const QNetworkAddressEntry &e : iface.addressEntries())
				if (e.ip().protocol() == QAbstractSocket::IPv4Protocol && e.prefixLength() > 0 &&
				    p.isInSubnet(e.ip(), e.prefixLength()))
					mine = e.ip().toString();
	}
	if (mine.isEmpty() || mine == phoneAddress)
		return;
	phoneAddress = mine;
	emit addressChanged();
	writeUsers(); /* the PC app shows the browser link from users.json */
}

QString DirectorServer::pcName() const
{
	QString n = QHostInfo::localHostName();
	return n.isEmpty() ? QStringLiteral("OBS PC") : n;
}

/* ---------------- pairing: approve once in OBS ---------------- */

bool DirectorServer::lockedOut(const QString &ip)
{
	auto it = lockouts.find(ip);
	return it != lockouts.end() && QDateTime::currentMSecsSinceEpoch() < it.value();
}

void DirectorServer::lockOut(const QString &ip, qint64 ms)
{
	qint64 now = QDateTime::currentMSecsSinceEpoch();
	lockouts[ip] = now + ms;
	if (lockouts.size() > 256) {
		/* forget addresses whose wait has passed, so the table can't grow without end */
		for (auto it = lockouts.begin(); it != lockouts.end();)
			it = (it.value() < now) ? lockouts.erase(it) : std::next(it);
	}
}

int DirectorServer::openPrompts() const
{
	int n = 0;
	for (auto it = clients.constBegin(); it != clients.constEnd(); ++it)
		if (it->pending)
			n++;
	return n;
}

bool DirectorServer::isTrusted(const QString &id) const
{
	bool found = false;
	for (const TrustedDevice &t : trusted)
		found |= sameSecret(t.id, id); /* no early exit: timing says nothing about the list */
	return found;
}

void DirectorServer::trust(const Client &c)
{
	if (isTrusted(c.deviceId))
		return;
	TrustedDevice t;
	t.id = c.deviceId;
	t.name = c.device;
	t.approvedAt = QDateTime::currentMSecsSinceEpoch();
	trusted << t;
	while (trusted.size() > kMaxTrusted)
		trusted.removeFirst();
	saveConfig();
	emit devicesChanged();
}

void DirectorServer::refuse(Client &c, const char *code, const QString &message, qint64 lockMs)
{
	QJsonObject e;
	e["type"] = "error";
	e["code"] = code;
	e["message"] = message;
	send(c.sock, e);
	if (lockMs > 0)
		lockOut(c.ip, lockMs);
	c.pending = false;
	closePrompt(c.prompt);
	c.sock->disconnectFromHost();
	QTimer::singleShot(0, this, &DirectorServer::writeUsers);
}

void DirectorServer::askApproval(Client &c)
{
	for (auto it = clients.constBegin(); it != clients.constEnd(); ++it)
		if (it->pending && (it->ip == c.ip || it->deviceId == c.deviceId))
			return refuse(c, "busy", tr("This phone is already waiting for someone to press Allow in OBS."),
				      0);
	if (openPrompts() >= kMaxPrompts)
		return refuse(c, "busy", tr("OBS is already asking about other phones. Try again in a moment."), 0);

	c.pending = true;
	QJsonObject p;
	p["type"] = "pending";
	p["message"] = tr("Waiting for someone to press Allow in OBS on %1.").arg(pcName());
	send(c.sock, p);

	auto *main = static_cast<QWidget *>(obs_frontend_get_main_window());
	QPushButton *allow = nullptr;
	QMessageBox *box = ObsLook::allowBox(main, c.device, c.ip, c.ws, controllerId.isEmpty(), &allow);
	c.prompt = box;

	QTcpSocket *sock = c.sock;
	connect(box, &QMessageBox::buttonClicked, this, [this, sock, allow](QAbstractButton *b) {
		auto it = clients.find(sock);
		if (it == clients.end() || !it->pending)
			return;
		it->prompt = nullptr;
		if (b == allow) {
			trust(*it);
			admit(*it);
		} else {
			dock->addFeed(tr("%1 was not allowed to connect").arg(it->device));
			deny(it->deviceId, it->device);
			refuse(*it, "denied",
			       tr("OBS on this PC said no. Ask the person at the PC to allow this phone."),
			       kDeniedWaitMs);
		}
	});
	QTimer::singleShot(kApprovalWaitMs, this, [this, sock]() {
		auto it = clients.find(sock);
		if (it != clients.end() && it->pending)
			refuse(*it, "approval_timeout",
			       tr("Nobody pressed Allow in OBS. Try again when someone is at the PC."),
			       kUnansweredWaitMs);
	});

	box->show();
	box->raise();
	box->activateWindow();
	QApplication::alert(main);
	inbox(QJsonObject{{"kind", "connect"}, {"id", c.deviceId}, {"name", c.device}, {"ws", c.ws}});
	writeUsers();
	obs_log(LOG_INFO, "a phone at %s asks to connect", c.ip.toUtf8().constData());
}

void DirectorServer::admit(Client &c)
{
	c.pending = false;
	c.authed = true;
	lockouts.remove(c.ip);
	for (TrustedDevice &t : trusted)
		if (t.id == c.deviceId && t.name != c.device) {
			t.name = c.device; /* the phone was renamed */
			saveConfig();
			emit devicesChanged();
		}

	QJsonObject w;
	w["type"] = "welcome";
	w["proto"] = kProtocol;
	w["pc"] = pcName();
	w["obs"] = QString::fromUtf8(obs_get_version_string());
	w["plugin"] = QString::fromUtf8(PLUGIN_VERSION);
	w["audioRate"] = int(UdpAudio::kSampleRate);
	w["videoPort"] = kVideoPort;
	w["canControl"] = mayControl(c);
	w["canSendClipList"] = maySendClipList(c);
	w["canSendLists"] = maySendLists(c);
	w["hasController"] = !controllerId.isEmpty();
	w["users"] = true; /* listeners send their clip list with list.submit; videos come with video.fetch */
	w["videoApproval"] = booth.approval();
	/* one job per video: asking again answers it (0.34) */
	w["videoOnce"] = true;
	/* jobs and lists say the picture's size; video.fetch knows every size (0.34) */
	w["videoSizes"] = true;
	w["videoOrder"] = true;                       /* video.order */
	w["clipFiles"] = BoothFiles::clipFileKinds(); /* what clips.write takes */
	w["cutter"] = true; /* this plugin keeps the booth list and passes video requests to Clip Cutter */
	send(c.sock, w);
	send(c.sock, buildStatus());
	updatePresence();
	writeUsers();
	dock->addFeed(tr("%1 connected").arg(c.device));
}

int DirectorServer::unpairedCount() const
{
	int n = 0;
	for (auto it = clients.constBegin(); it != clients.constEnd(); ++it)
		if (!it->authed)
			n++;
	return n;
}

/* ---------------- connections ---------------- */

void DirectorServer::onNewConnection()
{
	while (QTcpSocket *sock = server->nextPendingConnection())
		acceptClient(sock, false);
}

void DirectorServer::acceptClient(QTcpSocket *sock, bool ws)
{
	/* too many half-open pairings at once: refuse, so nobody can tie up the server */
	if (unpairedCount() >= kMaxUnpaired) {
		sock->abort();
		sock->deleteLater();
		return;
	}
	sock->setSocketOption(QAbstractSocket::LowDelayOption, 1);
	Client c;
	c.sock = sock;
	c.ws = ws;
	c.ip = ipv4Of(sock->peerAddress());
	notePhoneSeen(sock->peerAddress(), sock->localAddress());
	c.connectedAt = QDateTime::currentMSecsSinceEpoch();
	clients.insert(sock, c);
	connect(sock, &QTcpSocket::readyRead, this, [this, sock]() { onReadyRead(sock); });
	connect(sock, &QTcpSocket::disconnected, this, [this, sock]() { onDisconnected(sock); });
	/* unpaired sockets get 10 s to say hello (a device waiting for Allow has its own timer) */
	QTimer::singleShot(10000, this, [this, sock]() {
		auto it = clients.find(sock);
		if (it != clients.end() && !it->authed && !it->pending)
			sock->disconnectFromHost();
	});
}

void DirectorServer::onDisconnected(QTcpSocket *sock)
{
	auto it = clients.find(sock);
	if (it == clients.end())
		return;
	if (it->listening && !it->wsAudio)
		audio->removeDestination(it->ip.toStdString(), it->audioPort);
	if (it->videoSock)
		it->videoSock->close();
	if (it->prompt) {
		/* the phone gave up waiting: take the question away (not counted as Deny) */
		it->pending = false;
		closePrompt(it->prompt);
	}
	QString device = it->device;
	bool authed = it->authed;
	clients.erase(it);
	sock->deleteLater();
	updateVideo();
	updateBrowserAudio();
	updatePresence();
	if (authed)
		dock->addFeed(tr("%1 disconnected").arg(device));
	writeUsers();
}

void DirectorServer::onReadyRead(QTcpSocket *sock)
{
	auto it = clients.find(sock);
	if (it == clients.end())
		return;
	if (it->ws)
		return readWebSocket(sock);
	while (sock->canReadLine()) {
		const qint64 most = it->authed ? BoothFiles::kMaxLine : BoothFiles::kMaxNewLine;
		QByteArray line = sock->readLine(most + 1);
		if (!line.endsWith('\n'))
			return tooLarge(sock);
		line = line.trimmed();
		if (line.isEmpty())
			continue;
		QJsonParseError err;
		QJsonDocument doc = QJsonDocument::fromJson(line, &err);
		if (err.error != QJsonParseError::NoError || !doc.isObject())
			continue;
		handleMessage(*it, doc.object());
		it = clients.find(sock);
		if (it == clients.end())
			return;
	}
	qint64 others = 0;
	for (auto o = clients.constBegin(); o != clients.constEnd(); ++o)
		if (o.key() != sock)
			others += o.key()->bytesAvailable();
	if (!BoothFiles::mayHold(it->authed, sock->bytesAvailable(), others))
		tooLarge(sock);
}

void DirectorServer::tooLarge(QTcpSocket *sock)
{
	send(sock, BoothFiles::tooLargeMessage());
	/* read on and drop it: closing on unread bytes would lose the answer on its way */
	disconnect(sock, &QTcpSocket::readyRead, this, nullptr);
	connect(sock, &QTcpSocket::readyRead, sock, [sock] { sock->readAll(); });
	sock->readAll();
	QTimer::singleShot(1000, sock, [sock] { sock->disconnectFromHost(); });
}

void DirectorServer::send(QTcpSocket *sock, const QJsonObject &msg)
{
	if (!sock || sock->state() != QAbstractSocket::ConnectedState)
		return;
	QByteArray out = QJsonDocument(msg).toJson(QJsonDocument::Compact);
	auto it = clients.constFind(sock);
	if (it != clients.constEnd() && it->ws)
		return wsWrite(sock, 0x1, out);
	out.append('\n');
	sock->write(out);
}

void DirectorServer::broadcast(const QJsonObject &msg)
{
	for (auto it = clients.begin(); it != clients.end(); ++it)
		if (it->authed)
			send(it->sock, msg);
}

void DirectorServer::event(const QString &name, const QJsonObject &data)
{
	QJsonObject msg;
	msg["type"] = "event";
	msg["event"] = name;
	msg["data"] = data;
	broadcast(msg);
}

void DirectorServer::result(Client &c, int id, bool ok, const QJsonObject &data, const QString &error)
{
	QJsonObject msg;
	msg["type"] = "result";
	msg["id"] = id;
	msg["ok"] = ok;
	if (!data.isEmpty())
		msg["data"] = data;
	if (!error.isEmpty())
		msg["error"] = error;
	send(c.sock, msg);
}

void DirectorServer::handleMessage(Client &c, const QJsonObject &msg)
{
	const QString type = msg.value("type").toString();

	if (!c.authed) {
		if (type != "hello" || c.pending)
			return;
		if (lockedOut(c.ip))
			return refuse(
				c, "locked_out",
				tr("This phone was turned away a moment ago (a Deny in OBS, or too many wrong PINs). Wait a few minutes, then try again."),
				0);
		c.device = msg.value("device").toString().trimmed().left(40);
		if (c.device.isEmpty())
			c.device = tr("A phone");
		c.deviceId = msg.value("deviceId").toString();
		static const QRegularExpression idPattern(QStringLiteral("^[A-Za-z0-9-]{16,64}$"));
		if (!idPattern.match(c.deviceId).hasMatch())
			return refuse(c, "update_app",
				      tr("Update the OBS Director app on this phone to connect to this PC."), 0);
		if (isTrusted(c.deviceId))
			admit(c);
		else if (isDenied(c.deviceId))
			refuse(c, "denied",
			       tr("The booth said no to this phone. Ask the person at the PC to allow it in OBS Director's Users."),
			       kDeniedWaitMs);
		else if (BoothPin::isSet() && !BoothPin::check(msg.value("pin").toString())) {
			/* a new phone or browser gives the booth's PIN before OBS asks anyone to press Allow */
			if (msg.value("pin").toString().isEmpty())
				return refuse(c, "pin_needed",
					      tr("Enter the booth's 4-digit PIN to connect to %1.").arg(pcName()), 0);
			const qint64 now = QDateTime::currentMSecsSinceEpoch();
			auto &f = pinFails[c.ip];
			if (now - f.second > kPinWaitMs)
				f = {0, now};
			if (++f.first >= kPinTries) {
				pinFails.remove(c.ip);
				dock->addFeed(tr("%1 gave a wrong PIN %2 times").arg(c.device).arg(kPinTries));
				return refuse(c, "locked_out",
					      tr("Too many wrong PINs. Wait 5 minutes, then try again."), kPinWaitMs);
			}
			refuse(c, "pin_wrong", tr("That PIN is wrong. Ask the person at the PC for the booth's PIN."),
			       0);
		} else {
			pinFails.remove(c.ip);
			askApproval(c);
		}
		return;
	}

	if (type == "cmd")
		handleCommand(c, msg.value("id").toInt(), msg.value("cmd").toString(), msg.value("args").toObject());
	else if (type == "ping") {
		QJsonObject p;
		p["type"] = "pong";
		p["t"] = msg.value("t");
		send(c.sock, p);
	}
}

void DirectorServer::handleCommand(Client &c, int id, const QString &cmd, const QJsonObject &args)
{
	/* only the chosen device starts, stops or pauses the recording, or ends the stream */
	if ((cmd == "record.start" || cmd == "record.stop" || cmd == "record.pause" || cmd == "record.resume" ||
	     cmd == "stream.stop") &&
	    !mayControl(c))
		return result(c, id, false, {}, "not_controller");
	if (cmd == "record.start") {
		if (obs_frontend_recording_active())
			return result(c, id, true);
		pendingRecordBy = c.device;
		obs_frontend_recording_start();
		return result(c, id, true);
	}
	if (cmd == "record.stop") {
		if (!obs_frontend_recording_active())
			return result(c, id, true);
		lastStopBy = c.device;
		obs_frontend_recording_stop();
		return result(c, id, true);
	}
	if (cmd == "record.pause" || cmd == "record.resume") {
		if (!obs_frontend_recording_active())
			return result(c, id, false, {}, "not_recording");
		obs_frontend_recording_pause(cmd == "record.pause");
		return result(c, id, true);
	}
	if (cmd == "stream.stop") {
		if (obs_frontend_streaming_active())
			obs_frontend_streaming_stop();
		dock->addFeed(tr("%1 ended the stream").arg(c.device));
		return result(c, id, true);
	}
	if (cmd == "audio.start" && c.ws) {
		/* a browser: the mix comes over this connection */
		if (c.listening && !c.wsAudio)
			audio->removeDestination(c.ip.toStdString(), c.audioPort);
		c.listening = true;
		c.wsAudio = true;
		updateBrowserAudio();
		updatePresence();
		QJsonObject d;
		d["rate"] = int(UdpAudio::kSampleRate);
		d["channels"] = int(UdpAudio::kChannels);
		d["frames"] = int(UdpAudio::kFramesPerPacket);
		d["resend"] = true;
		return result(c, id, true, d);
	}
	if (cmd == "audio.start") {
		int port = args.value("port").toInt();
		if (port <= 0 || port > 65535)
			return result(c, id, false, {}, "bad_port");
		if (c.listening)
			audio->removeDestination(c.ip.toStdString(), c.audioPort);
		c.audioPort = quint16(port);
		c.listening = true;
		audio->addDestination(c.ip.toStdString(), c.audioPort);
		updatePresence();
		QJsonObject d;
		d["rate"] = int(UdpAudio::kSampleRate);
		d["channels"] = int(UdpAudio::kChannels);
		d["frames"] = int(UdpAudio::kFramesPerPacket);
		d["resend"] = true;
		return result(c, id, true, d);
	}
	if (cmd == "audio.resend") {
		/* Packets of the mix this device lost on the network, sent again from the last 30 s so
		 * its saved copy (the one clips are cut from) stays whole. At most 400 (2 s) a time. */
		if (!c.listening)
			return result(c, id, false, {}, "not_listening");
		const qint64 from = args.value("from").toVariant().toLongLong();
		const int count = args.value("count").toInt();
		if (from < 0 || from > 0xffffffffLL || count <= 0 || count > 400)
			return result(c, id, false, {}, "bad_range");
		std::vector<uint8_t> packets = audio->resend(uint32_t(from), uint32_t(count));
		QJsonObject d;
		d["from"] = from;
		d["packets"] = QString::fromLatin1(
			QByteArray(reinterpret_cast<const char *>(packets.data()), qsizetype(packets.size()))
				.toBase64());
		return result(c, id, true, d);
	}
	if (cmd == "audio.stop") {
		if (c.listening && !c.wsAudio)
			audio->removeDestination(c.ip.toStdString(), c.audioPort);
		c.listening = false;
		c.wsAudio = false;
		updateBrowserAudio();
		updatePresence();
		return result(c, id, true);
	}
	if (cmd == "video.start" && c.ws) {
		/* a browser: frames come over this connection, starting from the next keyframe */
		c.wsVideo = true;
		c.wsVideoNeedKey = true;
		updateVideo();
		QJsonObject d;
		d["width"] = 640;
		d["height"] = 360;
		return result(c, id, true, d);
	}
	if (cmd == "video.start") {
		c.videoToken = QString::number(QRandomGenerator::global()->generate64(), 16);
		QJsonObject d;
		d["token"] = c.videoToken;
		d["port"] = kVideoPort;
		d["width"] = 640;
		d["height"] = 360;
		return result(c, id, true, d);
	}
	if (cmd == "video.stop") {
		c.wsVideo = false;
		c.videoToken.clear();
		if (c.videoSock)
			c.videoSock->close();
		c.videoSock = nullptr;
		updateVideo();
		return result(c, id, true);
	}
	/* apps before 0.34 marked clips inside the recording: answered, and nothing is written */
	if (cmd == "chapter.add")
		return result(c, id, true);
	if (cmd == "recordings.list") {
		/* The catalog, for this device: each recording, its AAC copy (never a path), and whether
		 * this device marked it and has it. [since] (ms) gives only what changed after it. */
		const qint64 since = qint64(args.value("since").toDouble());
		QJsonArray list;
		for (CatalogEntry *e : catalog.all())
			if (since <= 0 || e->updatedAt >= since || e->startedAt >= since)
				list.append(catalog.forDevice(*e, c.deviceId));
		return result(c, id, true, QJsonObject{{"recordings", list}, {"port", int(kWebPort)}});
	}
	if (cmd == "recording.sync.want") {
		/* "Sync when it stops": marks a recording for this device, also while it is still running.
		 * A copy kept for a device that wants it is never deleted before it has it. */
		const QString file = args.value("file").toString();
		if (file.isEmpty() || file != QFileInfo(file).fileName())
			return result(c, id, false, {}, "unknown_recording");
		CatalogEntry *e = catalog.find(file);
		if (!e && obs_frontend_recording_active() && QFileInfo(lastFile).fileName() == file)
			e = &rememberRecording(lastFile);
		if (!e && !recordingPath(file).isEmpty())
			e = catalog.find(file);
		if (!e)
			return result(c, id, false, {}, "unknown_recording");
		const bool want = args.value("want").toBool(true);
		e->syncWanted.removeAll(c.deviceId);
		if (want)
			e->syncWanted.append(c.deviceId);
		e->updatedAt = QDateTime::currentMSecsSinceEpoch();
		saveRecordings();
		/* marked after it stopped, and no copy yet (made before 0.10.0, or it failed): make one */
		const bool running = obs_frontend_recording_active() && QFileInfo(lastFile).fileName() == file;
		if (want && !running && e->aac.state != "ready" && e->aac.state != "making")
			queueAac(file, true);
		return result(c, id, true, catalog.forDevice(*e, c.deviceId));
	}
	if (cmd == "recording.sync.done") {
		/* this device has the copy, and its SHA-256 matched */
		const QString file = args.value("file").toString();
		CatalogEntry *e = catalog.find(file);
		if (!e)
			return result(c, id, false, {}, "unknown_recording");
		if (e->aac.sha256.isEmpty() || args.value("sha256").toString().toLower() != e->aac.sha256)
			return result(c, id, false, {}, "sha256_mismatch");
		if (!e->syncedBy.contains(c.deviceId))
			e->syncedBy.append(c.deviceId);
		e->updatedAt = QDateTime::currentMSecsSinceEpoch();
		saveRecordings();
		return result(c, id, true);
	}
	if (cmd == "recording.aac" || cmd == "recording.aac.cancel") {
		/* The sound of a finished recording as AAC (.m4a). Since 0.10.0 the plugin makes it when
		 * the recording stops, so this usually answers "ready" with the token at once; otherwise
		 * "converting", and aac.progress and aac.ready or aac.failed follow, to everyone. */
		if (!maySendClipList(c))
			return result(c, id, false, {}, controllerId.isEmpty() ? "no_controller" : "not_controller");
		QString file = args.value("file").toString();
		const QString known = file.isEmpty() || file != QFileInfo(file).fileName() ? QString()
											   : recordingPath(file);
		if (known.isEmpty())
			return result(c, id, false, {}, "unknown_recording");
		CatalogEntry *e = catalog.find(file);
		if (!e)
			e = &rememberRecording(known);
		if (cmd == "recording.aac.cancel") {
			if (aac->busy() && aac->file() == file)
				aac->cancel();
			else if (aacQueue.removeAll(file) > 0) {
				e->aac.state = QStringLiteral("none");
				saveRecordings();
			}
			return result(c, id, true);
		}
		if (obs_frontend_recording_active() && QFileInfo(lastFile).fileName() == file)
			return result(c, id, false, {}, "still_recording");
		if (!QFileInfo::exists(known))
			return result(c, id, false, {}, "recording_missing");
		if (e->aac.state == "ready" && QFileInfo::exists(e->aac.path)) {
			QJsonObject d = aacReady(*e);
			d["state"] = "ready";
			return result(c, id, true, d);
		}
		if (!AacExport::available())
			return result(c, id, false, {}, "aac_unavailable");
		queueAac(file, true);
		return result(c, id, true, QJsonObject{{"state", "converting"}});
	}
	if (cmd == "clips.write") {
		/* The phone's clip list for one recording, saved next to it as <name>.edl, .csv, .xml
		 * and .fcpxml so the editor finds it. Only for recordings OBS made while this plugin
		 * was running, only those four extensions, and within their size limits. */
		QString file = args.value("file").toString();
		const QString known = file.isEmpty() || file != QFileInfo(file).fileName() ? QString()
											   : recordingPath(file);
		if (known.isEmpty())
			return result(c, id, false, {}, "unknown_recording");
		QJsonObject written;
		const QString err = BoothFiles::writeClipFiles(known, args, &written);
		if (!err.isEmpty())
			return result(c, id, false, {}, err);
		QJsonObject d;
		d["files"] = written;
		d["pc"] = QHostInfo::localHostName();
		return result(c, id, true, d);
	}
	if (handleBoothCommand(c, id, cmd, args))
		return;
	if (cmd == "desk.send") {
		/* a chat message from a phone or browser, up to 1000 characters, lines kept */
		const QString text = args.value("text").toString().trimmed().left(1000);
		static const QRegularExpression idPattern(QStringLiteral("^[A-Za-z0-9-]{1,64}$"));
		QString mid = args.value("id").toString();
		if (!idPattern.match(mid).hasMatch())
			mid = QString::number(QRandomGenerator::global()->generate64(), 16);
		if (text.isEmpty())
			return result(c, id, false, {}, "empty");
		for (const ChatMessage &m : chat)
			if (m.id == mid) /* sent twice (a retry after a reconnect): already posted */
				return result(c, id, true, QJsonObject{{"id", mid}, {"at", double(m.at)}});
		ChatMessage m;
		m.id = mid;
		m.from = c.device;
		m.fromDevice = c.deviceId;
		m.text = text;
		m.at = QDateTime::currentMSecsSinceEpoch();
		postChat(m);
		tellDesk(mid);
		return result(c, id, true, QJsonObject{{"id", mid}, {"at", double(m.at)}});
	}
	if (cmd == "desk.seen") {
		/* a phone or browser has the Desk open with these messages on screen */
		QStringList ids;
		for (const QJsonValue &v : args.value("ids").toArray())
			if (ids.size() < 500)
				ids << v.toString().left(64);
		markSeen(ids, c.device, c.deviceId);
		return result(c, id, true);
	}
	if (cmd == "desk.history") {
		/* the chat so far, for a phone or browser that just connected */
		QJsonArray list;
		for (const ChatMessage &m : chat)
			list.append(chatJson(m, c));
		QJsonObject d;
		d["messages"] = list;
		return result(c, id, true, d);
	}
	if (cmd == "desk.feed") {
		dock->addFeed(args.value("text").toString().left(120));
		return result(c, id, true);
	}
	result(c, id, false, {}, "unknown_command");
}

/* ---------------- video ---------------- */

QJsonObject DirectorServer::chatJson(const ChatMessage &m, const Client &to) const
{
	QJsonObject o;
	o["id"] = m.id;
	o["from"] = m.from;
	o["text"] = m.text;
	o["at"] = double(m.at);
	o["desk"] = m.fromDevice.isEmpty();
	o["mine"] = !m.fromDevice.isEmpty() && m.fromDevice == to.deviceId;
	o["seen"] = m.seen;
	QJsonArray by;
	for (const ChatMessage::Seer &s : m.seenBy)
		by.append(QJsonObject{{"name", s.name}, {"desk", s.deviceId.isEmpty()}, {"at", double(s.at)}});
	o["seenBy"] = by;
	return o;
}

void DirectorServer::markSeen(const QStringList &ids, const QString &name, const QString &deviceId)
{
	const qint64 now = QDateTime::currentMSecsSinceEpoch();
	QJsonArray seenIds;
	for (ChatMessage &m : chat) {
		if (!ids.contains(m.id))
			continue;
		/* your own messages, and the desk's own at the desk, aren't "seen" by their sender */
		if (deviceId.isEmpty() ? m.fromDevice.isEmpty() : m.fromDevice == deviceId)
			continue;
		bool already = false;
		for (const ChatMessage::Seer &s : m.seenBy)
			if (s.deviceId == deviceId && (!deviceId.isEmpty() || s.name == name))
				already = true;
		if (already)
			continue;
		m.seen = true;
		m.seenBy.append({name, deviceId, now});
		seenIds.append(m.id);
	}
	if (seenIds.isEmpty())
		return;
	/* a phone or browser saw the desk's own: two ticks in the dock */
	if (!deviceId.isEmpty()) {
		QStringList read;
		for (const auto &v : seenIds)
			read << v.toString();
		dock->markRead(read);
	}
	QJsonObject d;
	d["ids"] = seenIds;
	d["by"] = name;
	d["desk"] = deviceId.isEmpty();
	d["at"] = double(now);
	event("desk.seen", d);
	/* read in the dock: the app's pop-up for them goes */
	if (deviceId.isEmpty()) {
		QJsonArray gone;
		for (const auto &v : std::as_const(seenIds))
			if (notedMessages.remove(v.toString()))
				gone.append(v);
		if (!gone.isEmpty())
			inbox(QJsonObject{{"kind", "seen"}, {"id", gone.first()}, {"ids", gone}});
	}
}

void DirectorServer::tellDesk(const QString &id)
{
	for (const ChatMessage &m : std::as_const(chat)) {
		if (m.id != id)
			continue;
		/* the dock was showing with OBS in front: the desk has seen it there */
		for (const ChatMessage::Seer &s : m.seenBy)
			if (s.deviceId.isEmpty())
				return;
		const QJsonObject settings =
			BoothFiles::readJson(QDir(BoothFiles::root()).filePath("cutter/settings.json"));
		if (!settings.value("phoneMessages").toBool(true))
			return;
		if (BoothFiles::cutterState(false).value("running").toBool()) {
			notedMessages.insert(id);
			inbox(QJsonObject{{"kind", "message"}, {"id", id}, {"name", m.from}, {"text", m.text}});
		} else if (auto *tray = static_cast<QSystemTrayIcon *>(obs_frontend_get_system_tray())) {
			if (tray->isVisible())
				tray->showMessage(tr("Message from %1").arg(m.from), m.text);
		}
		return;
	}
}

void DirectorServer::postDesk(const QString &text)
{
	ChatMessage m;
	m.id = QString::number(QRandomGenerator::global()->generate64(), 16);
	m.from = tr("Desk");
	m.text = text;
	m.at = QDateTime::currentMSecsSinceEpoch();
	m.seen = true;
	postChat(m);
}

void DirectorServer::postChat(const ChatMessage &m)
{
	chat.append(m);
	while (chat.size() > 500)
		chat.removeFirst();
	/* each device is told which messages are its own; then the dock, which may mark it seen */
	for (auto it = clients.begin(); it != clients.end(); ++it) {
		if (!it->authed)
			continue;
		QJsonObject msg;
		msg["type"] = "event";
		msg["event"] = "desk.message";
		msg["data"] = chatJson(m, *it);
		send(it->sock, msg);
	}
	dock->addMessage(m.id, m.from, m.text, m.at, m.fromDevice.isEmpty());
}

QJsonObject DirectorServer::aacReady(CatalogEntry &e)
{
	QJsonObject d;
	d["file"] = e.file;
	d["token"] = catalog.ensureToken(e);
	d["port"] = int(kWebPort);
	d["bytes"] = double(e.aac.bytes);
	d["name"] = QFileInfo(e.aac.path).fileName();
	d["sha256"] = e.aac.sha256;
	d["track"] = e.aac.track;
	d["trackMatchesLive"] = e.aac.trackMatchesLive;
	d["durationMs"] = double(e.durationMs);
	return d;
}

void DirectorServer::queueAac(const QString &file, bool first)
{
	if (aac->busy() && aac->file() == file)
		return;
	aacQueue.removeAll(file);
	if (first)
		aacQueue.prepend(file);
	else
		aacQueue.append(file);
	if (CatalogEntry *e = catalog.find(file)) {
		e->aac.state = QStringLiteral("making");
		e->aac.error.clear();
		saveRecordings();
	}
	pumpAac();
}

void DirectorServer::pumpAac()
{
	/* one at a time, and never while OBS records: the copy waits for the recording to stop */
	if (aac->busy() || aacQueue.isEmpty() || obs_frontend_recording_active())
		return;
	if (!AacExport::available()) {
		/* take the queue first: onAacFinished pumps again, and with the queue still full that
		 * recursed without end and crashed OBS */
		const QStringList failed = std::exchange(aacQueue, QStringList());
		for (const QString &file : failed)
			onAacFinished(file, false, QStringLiteral("aac_unavailable"), QString(), 0, -1);
		return;
	}
	const QString file = aacQueue.takeFirst();
	CatalogEntry *e = catalog.find(file);
	if (!e || !QFileInfo::exists(e->path)) {
		if (e) {
			e->aac.state = QStringLiteral("failed");
			e->aac.error = QStringLiteral("recording_missing");
			saveRecordings();
		}
		event("aac.failed", QJsonObject{{"file", file}, {"error", "recording_missing"}});
		return pumpAac();
	}
	QFileInfo rec(e->path);
	/* still being written (OBS finishing it, or remuxing): try again in a moment */
	if (rec.lastModified().msecsTo(QDateTime::currentDateTime()) < 3000) {
		aacQueue.prepend(file);
		QTimer::singleShot(2000, this, &DirectorServer::pumpAac);
		return;
	}
	const QString out = rec.absolutePath() + "/" + rec.completeBaseName() + ".m4a";
	/* the mix the phones hear is OBS's track 1; it is the first audio stream when track 1 is recorded */
	const int ordinal = (e->recTracks & 1) ? 0 : -1;
	if (!aac->start(file, rec.absoluteFilePath(), out, ordinal))
		aacQueue.prepend(file);
	else
		blog(LOG_INFO, "[obs-director] making the AAC copy of %s", file.toUtf8().constData());
}

void DirectorServer::onAacFinished(const QString &file, bool ok, const QString &error, const QString &sha256,
				   qint64 bytes, int ordinal)
{
	CatalogEntry *e = catalog.find(file);
	if (ok)
		blog(LOG_INFO, "[obs-director] AAC copy of %s made (%lld bytes)", file.toUtf8().constData(),
		     (long long)bytes);
	else
		blog(error.startsWith("crashed") ? LOG_ERROR : LOG_WARNING, "[obs-director] AAC copy of %s failed: %s",
		     file.toUtf8().constData(), error.toUtf8().constData());
	if (e && ok) {
		QFileInfo rec(e->path);
		e->aac.state = QStringLiteral("ready");
		e->aac.path = rec.absolutePath() + "/" + rec.completeBaseName() + ".m4a";
		e->aac.bytes = bytes;
		e->aac.sha256 = sha256;
		e->aac.track = RecordingCatalog::trackForOrdinal(e->recTracks, ordinal);
		e->aac.trackMatchesLive = e->aac.track == 1;
		e->aac.madeAt = QDateTime::currentMSecsSinceEpoch();
		e->aac.error.clear();
		e->updatedAt = e->aac.madeAt;
		catalog.ensureToken(*e);
		saveRecordings();
		/* to everyone: a phone that marked it starts fetching straight away */
		event("aac.ready", aacReady(*e));
	} else {
		if (e) {
			e->aac.state = QStringLiteral("failed");
			e->aac.error = error.isEmpty() ? QStringLiteral("failed") : error;
			e->updatedAt = QDateTime::currentMSecsSinceEpoch();
			saveRecordings();
		}
		event("aac.failed",
		      QJsonObject{{"file", file}, {"error", ok ? QStringLiteral("unknown_recording") : error}});
	}
	pumpAac();
}

void DirectorServer::applyRetention()
{
	/* Only the .m4a the plugin made goes, never the recording, and never a copy a phone that
	 * marked it hasn't got yet. */
	bool changed = false;
	for (CatalogEntry *e : catalog.expired(QDateTime::currentMSecsSinceEpoch())) {
		if (!e->aac.path.isEmpty() && e->aac.path.endsWith(".m4a"))
			QFile::remove(e->aac.path);
		e->aac.state = QStringLiteral("deleted");
		e->updatedAt = QDateTime::currentMSecsSinceEpoch();
		changed = true;
	}
	if (changed)
		saveRecordings();
}

void DirectorServer::setKeepAacDays(int days)
{
	catalog.keepDays = qMax(0, days);
	saveRecordings();
	applyRetention();
}

int DirectorServer::recordingTracks()
{
	/* which of OBS's six audio tracks the recording carries, as its RecTracks bitmask */
	if (!obs_initialized())
		return 1;
	config_t *cfg = obs_frontend_get_profile_config();
	if (!cfg)
		return 1;
	int tracks = 1;
	const char *mode = config_get_string(cfg, "Output", "Mode");
	if (mode && strcmp(mode, "Advanced") == 0) {
		const char *type = config_get_string(cfg, "AdvOut", "RecType");
		tracks = int(config_get_int(cfg, "AdvOut",
					    type && strcmp(type, "FFmpeg") == 0 ? "FFAudioMixes" : "RecTracks"));
	} else {
		/* Simple mode records only track 1 at "Same as stream", else its own RecTracks */
		const char *quality = config_get_string(cfg, "SimpleOutput", "RecQuality");
		if (quality && strcmp(quality, "Stream") != 0)
			tracks = int(config_get_int(cfg, "SimpleOutput", "RecTracks"));
	}
	return tracks > 0 ? (tracks & 0x3f) : 1;
}

QString DirectorServer::nextRecordingName() const
{
	/* Settings, Advanced, Recording: Filename Formatting, and whether spaces are allowed */
	if (!obs_initialized())
		return QString();
	config_t *cfg = obs_frontend_get_profile_config();
	const char *format = cfg ? config_get_string(cfg, "Output", "FilenameFormatting") : nullptr;
	const char *mode = cfg ? config_get_string(cfg, "Output", "Mode") : nullptr;
	const bool advanced = mode && strcmp(mode, "Advanced") == 0;
	const bool noSpace = cfg && config_get_bool(cfg, advanced ? "AdvOut" : "SimpleOutput", "FileNameWithoutSpace");
	char *name = os_generate_formatted_filename("mkv", !noSpace,
						    format && *format ? format : "%CCYY-%MM-%DD %hh-%mm-%ss");
	QString out = name ? QString::fromUtf8(name) : QString();
	bfree(name);
	if (out.endsWith(".mkv"))
		out.chop(4);
	return out;
}

CatalogEntry &DirectorServer::rememberRecording(const QString &path)
{
	const QString name = QFileInfo(path).fileName(), full = QFileInfo(path).absoluteFilePath();
	CatalogEntry &e = catalog.upsert(name, full);
	saveRecordings();
	return e;
}

void DirectorServer::loadRecordings()
{
	char *dir = obs_module_config_path("");
	catalog.load(dir ? QString::fromUtf8(dir) : QString());
	bfree(dir);
}

void DirectorServer::saveRecordings()
{
	if (!catalog.save())
		blog(LOG_WARNING, "[obs-director] couldn't save catalog.json");
}

QString DirectorServer::recordingPath(const QString &file)
{
	if (file.isEmpty() || file != QFileInfo(file).fileName())
		return QString();
	const CatalogEntry *e = catalog.find(file);
	if (e && QFileInfo::exists(e->path))
		return e->path;
	/* Not one this plugin saw being made (it was made before the plugin was installed, or the
	 * list was lost): look for it by name in the folder OBS records to, and nowhere else. Only
	 * the video files OBS writes count. */
	static const QStringList kinds = {"mp4", "mkv", "mov", "flv", "ts", "m4v"};
	if (!kinds.contains(QFileInfo(file).suffix().toLower()) || !obs_initialized())
		return QString();
	config_t *cfg = obs_frontend_get_profile_config();
	if (!cfg)
		return QString();
	const char *mode = config_get_string(cfg, "Output", "Mode");
	QStringList folders;
	if (mode && strcmp(mode, "Advanced") == 0) {
		for (const char *key : {"RecFilePath", "FFFilePath"}) {
			const char *f = config_get_string(cfg, "AdvOut", key);
			if (f && *f)
				folders << QString::fromUtf8(f);
		}
	} else {
		const char *f = config_get_string(cfg, "SimpleOutput", "FilePath");
		if (f && *f)
			folders << QString::fromUtf8(f);
	}
	for (const QString &folder : folders) {
		const QString candidate = QDir(folder).absoluteFilePath(file);
		if (QFileInfo(candidate).isFile() && QFileInfo(candidate).fileName() == file) {
			rememberRecording(candidate);
			return QFileInfo(candidate).absoluteFilePath();
		}
	}
	return QString();
}

void DirectorServer::onVideoConnection()
{
	while (QTcpSocket *vs = videoServer->nextPendingConnection()) {
		vs->setSocketOption(QAbstractSocket::LowDelayOption, 1);
		connect(vs, &QTcpSocket::readyRead, this, [this, vs]() {
			if (!vs->canReadLine())
				return;
			QString token = QString::fromUtf8(vs->readLine(128)).trimmed();
			for (auto it = clients.begin(); it != clients.end(); ++it) {
				if (it->authed && !it->videoToken.isEmpty() && it->videoToken == token) {
					if (it->videoSock && it->videoSock != vs)
						it->videoSock->close();
					it->videoSock = vs;
					vs->setProperty("bound", true);
					disconnect(vs, &QTcpSocket::readyRead, this, nullptr);
					updateVideo();
					return;
				}
			}
			vs->close();
		});
		connect(vs, &QTcpSocket::disconnected, this, [this, vs]() {
			for (auto it = clients.begin(); it != clients.end(); ++it)
				if (it->videoSock == vs)
					it->videoSock = nullptr;
			vs->deleteLater();
			updateVideo();
		});
		/* a video socket that hasn't presented a token within 5 s is closed */
		QTimer::singleShot(5000, vs, [vs]() {
			if (!vs->property("bound").toBool())
				vs->close();
		});
	}
}

void DirectorServer::updateVideo()
{
	bool want = false;
	for (auto it = clients.begin(); it != clients.end(); ++it)
		if (it->videoSock || (it->authed && it->wsVideo))
			want = true;
	if (want && !preview->active())
		preview->start();
	else if (!want && preview->active())
		preview->stop();
}

void DirectorServer::sendVideoFrame(const QByteArray &frame)
{
	sendVideoToBrowsers(frame);
	for (auto it = clients.begin(); it != clients.end(); ++it) {
		QTcpSocket *vs = it->videoSock;
		if (!vs || vs->state() != QAbstractSocket::ConnectedState)
			continue;
		/* a slow phone drops frames instead of building up delay */
		if (vs->bytesToWrite() > 512 * 1024 && !(frame.size() > 8 && (frame.at(8) & 3)))
			continue;
		vs->write(frame);
	}
}

/* ---------------- status, beacon, events ---------------- */

QJsonObject DirectorServer::buildStatus()
{
	QJsonObject rec;
	bool recording = obs_frontend_recording_active();
	rec["active"] = recording;
	rec["paused"] = recording && obs_frontend_recording_paused();
	rec["fileTimeMs"] = double(audio->fileTimeUs() / 1000);
	obs_output_t *ro = obs_frontend_get_recording_output();
	QString path = outputPath(ro);
	if (!path.isEmpty()) {
		lastFile = path;
		if (recording)
			rememberRecording(path);
	}
	/* file name only: the full path can contain the PC's account name */
	rec["file"] = QFileInfo(lastFile).fileName();
	rec["nextName"] = nextRecordingName();
	rec["container"] = QFileInfo(lastFile).suffix().toLower();
	rec["bytes"] = ro ? double(obs_output_get_total_bytes(ro)) : 0.0;
	QString dir = QFileInfo(lastFile).absolutePath();
	rec["diskFreeMB"] = dir.isEmpty() ? -1.0
					  : double(os_get_free_disk_space(dir.toUtf8().constData()) / (1024 * 1024));
	if (ro)
		obs_output_release(ro);

	QJsonObject stream;
	bool live = obs_frontend_streaming_active();
	stream["active"] = live;
	qint64 now = QDateTime::currentMSecsSinceEpoch();
	stream["durationMs"] = live && streamStartMs ? double(now - streamStartMs) : 0.0;
	obs_output_t *so = obs_frontend_get_streaming_output();
	if (so) {
		uint64_t bytes = obs_output_get_total_bytes(so);
		if (lastStreamBytesAt && now > lastStreamBytesAt && bytes >= lastStreamBytes) {
			double kbps = double(bytes - lastStreamBytes) * 8.0 / double(now - lastStreamBytesAt);
			streamKbps = streamKbps * 0.7 + kbps * 0.3;
		}
		lastStreamBytes = bytes;
		lastStreamBytesAt = now;
		stream["kbps"] = live ? streamKbps : 0.0;
		stream["dropped"] = obs_output_get_frames_dropped(so);
		stream["total"] = obs_output_get_total_frames(so);
		stream["congestion"] = double(obs_output_get_congestion(so));
		obs_output_release(so);
	}

	QJsonObject pc;
	if (cpu)
		cpuUsage = cpuUsage * 0.8 + os_cpu_usage_info_query(cpu) * 0.2;
	pc["cpu"] = cpuUsage;
	pc["fps"] = obs_get_active_fps();
	pc["renderLag"] = double(obs_get_lagged_frames());
	pc["encodeLag"] = double(video_output_get_skipped_frames(obs_get_video()));

	QJsonObject st;
	st["type"] = "status";
	st["t"] = double(now);
	st["rec"] = rec;
	st["stream"] = stream;
	st["pc"] = pc;
	obs_source_t *scene = obs_frontend_get_current_scene();
	if (scene) {
		st["scene"] = QString::fromUtf8(obs_source_get_name(scene));
		obs_source_release(scene);
	}
	return st;
}

void DirectorServer::sendStatus()
{
	bool any = false;
	for (auto it = clients.begin(); it != clients.end(); ++it)
		if (it->authed)
			any = true;
	if (any)
		broadcast(buildStatus());
}

QByteArray DirectorServer::beaconPayload() const
{
	QJsonObject b;
	b["obsdirector"] = kProtocol;
	b["id"] = pcId;
	b["name"] = pcName();
	b["address"] = advertisedAddress();
	b["port"] = kControlPort;
	b["obs"] = QString::fromUtf8(obs_get_version_string());
	b["plugin"] = QString::fromUtf8(PLUGIN_VERSION);
	return QJsonDocument(b).toJson(QJsonDocument::Compact);
}

void DirectorServer::onBeaconReadyRead()
{
	while (beacon->hasPendingDatagrams()) {
		QNetworkDatagram d = beacon->receiveDatagram(512);
		/* only {"obsdirector":"probe"}; our own beacons (and other PCs') arrive here too */
		QJsonObject o = QJsonDocument::fromJson(d.data()).object();
		if (o.value("obsdirector").toString() != QLatin1String("probe"))
			continue;
		QHostAddress from(ipv4Of(d.senderAddress()));
		if (!isUsableLan(from) || !isPrivate(from))
			continue; /* answer the local network only */
		qint64 now = QDateTime::currentMSecsSinceEpoch();
		if (now - probeWindowStart > 1000) {
			probeWindowStart = now;
			probeReplies = 0;
		}
		if (++probeReplies > kMaxProbeRepliesPerSec)
			continue;
		notePhoneSeen(from);
		beacon->writeDatagram(beaconPayload(), from, quint16(d.senderPort()));
	}
}

void DirectorServer::sendBeacon()
{
	QByteArray payload = beaconPayload();

	bool sent = false;
	for (const QNetworkInterface &iface : QNetworkInterface::allInterfaces()) {
		if (!(iface.flags() & QNetworkInterface::IsUp) || (iface.flags() & QNetworkInterface::IsLoopBack))
			continue;
		for (const QNetworkAddressEntry &e : iface.addressEntries()) {
			if (e.ip().protocol() != QAbstractSocket::IPv4Protocol || e.broadcast().isNull())
				continue;
			beacon->writeDatagram(payload, e.broadcast(), kBeaconPort);
			sent = true;
		}
	}
	if (!sent)
		beacon->writeDatagram(payload, QHostAddress::Broadcast, kBeaconPort);
}

void DirectorServer::updatePresence()
{
	QStringList listening, connected;
	for (auto it = clients.begin(); it != clients.end(); ++it) {
		if (!it->authed)
			continue;
		connected << it->device;
		if (it->listening)
			listening << it->device;
	}
	dock->setPeople(connected, listening);
}

void DirectorServer::handleFrontendEvent(enum obs_frontend_event e)
{
	QJsonObject d;
	switch (e) {
	case OBS_FRONTEND_EVENT_RECORDING_STARTED:
		audio->recordingStarted();
		/* for the catalog entry: when it started and which tracks it carries */
		recStartedAt = QDateTime::currentMSecsSinceEpoch();
		recTracks = recordingTracks();
		d["by"] = pendingRecordBy;
		if (!pendingRecordBy.isEmpty())
			dock->addFeed(tr("%1 started the recording").arg(pendingRecordBy));
		pendingRecordBy.clear();
		event("record.started", d);
		break;
	case OBS_FRONTEND_EVENT_RECORDING_STOPPED: {
		const qint64 lengthMs = qint64(audio->fileTimeUs() / 1000);
		audio->recordingStopped();
		char *last = obs_frontend_get_last_recording();
		if (last) {
			lastFile = QString::fromUtf8(last);
			bfree(last);
			/* into the catalog, and its AAC copy made now, so a phone can sync it now or later */
			CatalogEntry &e = rememberRecording(lastFile);
			e.startedAt = recStartedAt ? recStartedAt : QDateTime::currentMSecsSinceEpoch() - lengthMs;
			e.durationMs = lengthMs;
			e.endedAt = QDateTime::currentMSecsSinceEpoch();
			e.recTracks = recTracks;
			e.updatedAt = QDateTime::currentMSecsSinceEpoch();
			/* A few seconds after OBS has stopped, so it has finished writing the file; and only
			 * while copies haven't failed inside FFmpeg this session (then only on request). */
			const QString file = e.file;
			if (AacExport::faulted) {
				blog(LOG_WARNING,
				     "[obs-director] not making the AAC copy of %s: an earlier copy failed "
				     "inside FFmpeg this session; Sync to this phone still asks for one",
				     file.toUtf8().constData());
			} else {
				blog(LOG_INFO, "[obs-director] recording stopped: the AAC copy of %s starts shortly",
				     file.toUtf8().constData());
				QTimer::singleShot(4000, this, [this, file]() { queueAac(file); });
			}
		}
		d["by"] = lastStopBy;
		d["file"] = QFileInfo(lastFile).fileName();
		if (!lastStopBy.isEmpty())
			dock->addFeed(tr("%1 stopped the recording").arg(lastStopBy));
		lastStopBy.clear();
		event("record.stopped", d);
		break;
	}
	case OBS_FRONTEND_EVENT_RECORDING_PAUSED:
		audio->recordingPaused(true);
		event("record.paused");
		break;
	case OBS_FRONTEND_EVENT_RECORDING_UNPAUSED:
		audio->recordingPaused(false);
		event("record.resumed");
		break;
	case OBS_FRONTEND_EVENT_STREAMING_STARTED:
		streamStartMs = QDateTime::currentMSecsSinceEpoch();
		event("stream.started");
		break;
	case OBS_FRONTEND_EVENT_STREAMING_STOPPED:
		streamStartMs = 0;
		event("stream.stopped");
		break;
	case OBS_FRONTEND_EVENT_SCENE_CHANGED: {
		obs_source_t *scene = obs_frontend_get_current_scene();
		if (scene) {
			d["scene"] = QString::fromUtf8(obs_source_get_name(scene));
			obs_source_release(scene);
		}
		event("scene.changed", d);
		break;
	}
	default:
		break;
	}
}

/* ---------------- the booth list and Clip Cutter ---------------- */

bool DirectorServer::handleBoothCommand(Client &c, int id, const QString &cmd, const QJsonObject &args)
{
	if (!cmd.startsWith("list.") && !cmd.startsWith("video.") && cmd != "recording.frames")
		return false;
	const BoothActor who{c.deviceId, c.device, maySendClipList(c)};
	const QString file = args.value("file").toString();
	QJsonObject out;
	QString err;
	bool listChanged = false, requestsChanged = false, orderChanged = false;
	if (cmd == "list.get") {
		out = booth.list(file);
		if (out.isEmpty())
			err = "unknown_recording";
	} else if (cmd == "list.sync") {
		err = booth.sync(file, who, args.value("clips").toArray(), &out);
		listChanged = true;
	} else if (cmd == "list.submit") {
		err = submitList(c, args, &out);
	} else if (cmd == "list.suggest") {
		if (!who.controller && !maySendLists(c))
			err = "not_allowed";
		else
			err = booth.suggest(file, who, args.value("clip").toObject(), &out);
		listChanged = true;
		if (err.isEmpty() && !who.controller)
			dock->addFeed(tr("%1 suggested a clip for the booth list").arg(c.device), true);
	} else if (cmd == "list.set") {
		err = booth.setState(file, who, args.value("id").toString(), args.value("state").toString(), &out);
		listChanged = true;
	} else if (cmd == "list.join") {
		QStringList ids;
		for (const QJsonValue &v : args.value("ids").toArray())
			ids << v.toString();
		err = booth.join(file, who, ids, &out);
		listChanged = true;
	} else if (cmd == "video.fetch") {
		err = fetchVideo(c, args, &out);
	} else if (cmd == "video.request") {
		/* only the controller asks the PC for video (listeners listen and send clip lists) */
		if (!who.controller)
			err = controllerId.isEmpty() ? "no_controller" : "not_controller";
		else
			err = booth.request(file, who, args.value("clipId").toString(), args.value("clip").toObject(),
					    &out, args.value("piece").toBool() ? "piece" : "");
		requestsChanged = true;
		if (err.isEmpty() && out.value("state") == "waiting_approval")
			dock->addFeed(tr("%1 asked for the video of a clip").arg(c.device), true);
	} else if (cmd == "video.order") {
		if (!who.controller)
			err = controllerId.isEmpty() ? "no_controller" : "not_controller";
		else
			err = booth.setOrder(who, args.value("ids").toArray(), &out);
		orderChanged = true;
	} else if (cmd == "video.decide") {
		err = booth.decide(args.value("rid").toString(), who, args.value("approve").toBool(), &out);
		requestsChanged = true;
	} else if (cmd == "video.settings") {
		if (args.contains("approval")) {
			if (!who.controller)
				err = "not_controller";
			else
				booth.setApproval(args.value("approval").toBool(true));
		}
		out = QJsonObject{{"approval", booth.approval()}};
		if (err.isEmpty())
			event("video.settings", out);
	} else if (cmd == "recording.frames") {
		/* a token for each moment asked for (at most 24); the frames are made when fetched */
		const QString path = recordingPath(file);
		const QJsonArray times = args.value("times").toArray();
		if (path.isEmpty() || !QFileInfo::exists(path))
			err = "unknown_recording";
		else if (times.isEmpty() || times.size() > 24)
			err = "bad_range";
		else {
			const qint64 now = QDateTime::currentMSecsSinceEpoch();
			/* tokens last an hour, and no more than 500 are kept */
			for (auto it = frameAsks.begin(); it != frameAsks.end();) {
				if (now - it->made > 3600 * 1000 || frameAsks.size() > 500)
					it = frameAsks.erase(it);
				else
					++it;
			}
			QJsonArray frames;
			for (const QJsonValue &v : times) {
				FrameAsk a;
				a.path = path;
				a.atMs = std::max<qint64>(0, v.toInteger());
				a.width = std::clamp(args.value("width").toInt(1080), 160, 3840);
				a.made = now;
				const QString token = QUuid::createUuid().toString(QUuid::Id128);
				frameAsks.insert(token, a);
				frames.append(QJsonObject{{"at", a.atMs}, {"token", token}});
			}
			out = QJsonObject{{"port", int(kWebPort)}, {"frames", frames}};
		}
	} else if (cmd == "video.list") {
		out = QJsonObject{{"requests", booth.pending()},
				  {"jobs", booth.jobs()},
				  {"app", BoothFiles::cutterState(obs_frontend_streaming_active())},
				  {"approval", booth.approval()}};
	} else {
		err = "unknown_command";
	}
	if (!err.isEmpty()) {
		result(c, id, false, {}, err);
		return true;
	}
	result(c, id, true, out);
	if (listChanged)
		event("list.changed", out);
	if (requestsChanged) {
		event("video.requests", QJsonObject{{"requests", booth.pending()}});
		pollBooth();
	}
	if (orderChanged) {
		pollBooth();
		/* once for the drags of a minute */
		const qint64 now = QDateTime::currentMSecsSinceEpoch();
		if (now - orderSaid.value(c.deviceId) > 60000) {
			orderSaid.insert(c.deviceId, now);
			dock->addFeed(tr("%1 changed the order of the videos").arg(c.device));
		}
	}
	return true;
}

void DirectorServer::pollBooth()
{
	readUserActions();
	/* tells Clip Cutter whether OBS records (a recording still being written) or streams (it
	 * waits); it counts this as gone once it is 15 s old */
	booth.writeState(obs_frontend_recording_active(), obs_frontend_streaming_active(),
			 obs_frontend_recording_paused());
	const QJsonObject videos{{"jobs", booth.jobs()},
				 {"app", BoothFiles::cutterState(obs_frontend_streaming_active())}};
	const QString json = QString::fromUtf8(QJsonDocument(videos).toJson(QJsonDocument::Compact));
	if (json != lastJobsJson) {
		lastJobsJson = json;
		event("video.jobs", videos);
	}
	/* lists Clip Cutter's editor changed: everyone sees the new times */
	for (const QString &file : booth.reloadChanged())
		event("list.changed", booth.list(file));
	for (const QJsonValue &v : booth.newlyDone()) {
		event("video.ready", v.toObject());
		dock->addFeed(tr("Video ready: %1").arg(v.toObject().value("title").toString()), true);
	}
}

void DirectorServer::startCutter()
{
	/* Clip Cutter sits next to the plugin (installer: obs-director\clip-cutter); if it already
	 * runs, it holds its lock and there's nothing to do */
	const char *bin = obs_get_module_binary_path(obs_current_module());
	if (!bin)
		return;
	const QString exe = QFileInfo(QString::fromUtf8(bin)).absoluteDir().filePath("clip-cutter/clip-cutter.exe");
	if (!QFileInfo::exists(exe))
		return;
	QDir().mkpath(QFileInfo(BoothFiles::cutterLock()).absolutePath());
	QLockFile lock(BoothFiles::cutterLock());
	if (!lock.tryLock(0))
		return;
	lock.unlock();
	if (QProcess::startDetached(exe, {"--background"}))
		obs_log(LOG_INFO, "started Clip Cutter for its waiting list");
}

/* ---------------- users: rights, listener lists, the PC app ---------------- */

bool DirectorServer::isDenied(const QString &id) const
{
	for (const DeniedDevice &x : denied)
		if (x.id == id)
			return true;
	return false;
}

void DirectorServer::deny(const QString &id, const QString &name)
{
	if (id.isEmpty() || isDenied(id))
		return;
	denied << DeniedDevice{id, name, QDateTime::currentMSecsSinceEpoch()};
	while (denied.size() > kMaxTrusted)
		denied.removeFirst();
	saveConfig();
	writeUsers();
}

bool DirectorServer::maySendLists(const Client &c) const
{
	if (controllerId.isEmpty() || c.deviceId == controllerId)
		return false; /* nobody sends lists until a controller is chosen; the controller syncs */
	for (const TrustedDevice &t : trusted)
		if (t.id == c.deviceId)
			return t.lists;
	return false;
}

void DirectorServer::setLists(const QString &id, bool on)
{
	for (TrustedDevice &t : trusted)
		if (t.id == id && t.lists != on) {
			t.lists = on;
			saveConfig();
			sendControl();
			emit devicesChanged();
		}
}

static QString userFile(const QString &id)
{
	static const QRegularExpression bad(QStringLiteral("[^A-Za-z0-9-]"));
	QString safe = id;
	safe.replace(bad, "_");
	return QDir(QDir(BoothFiles::root()).filePath("users")).filePath(safe.left(64) + ".json");
}

void DirectorServer::writeUsers()
{
	QSet<QString> online;
	QHash<QString, QPair<qint64, bool>> since; /* online device -> (connected at, in a browser) */
	QJsonArray waiting;
	for (auto it = clients.constBegin(); it != clients.constEnd(); ++it) {
		if (it->authed) {
			online.insert(it->deviceId);
			if (!since.contains(it->deviceId) || since[it->deviceId].first > it->connectedAt)
				since[it->deviceId] = {it->connectedAt, it->ws};
		} else if (it->pending)
			waiting.append(QJsonObject{{"id", it->deviceId},
						   {"name", it->device},
						   {"browser", it->ws},
						   {"at", it->connectedAt}});
	}
	QJsonArray devices;
	for (const TrustedDevice &t : trusted) {
		const QJsonObject u = BoothFiles::readJson(userFile(t.id));
		QJsonObject d{{"id", t.id},
			      {"name", t.name},
			      {"approvedAt", t.approvedAt},
			      {"controller", t.id == controllerId},
			      {"lists", t.lists},
			      {"online", online.contains(t.id)},
			      {"listCount", u.value("lists").toArray().size()}};
		if (since.contains(t.id)) {
			d["since"] = since[t.id].first;
			d["browser"] = since[t.id].second;
		}
		devices.append(d);
	}
	QJsonArray den;
	for (const DeniedDevice &x : denied)
		den.append(QJsonObject{{"id", x.id}, {"name", x.name}, {"at", x.at}});
	BoothFiles::writeJson(QDir(BoothFiles::root()).filePath("users.json"),
			      QJsonObject{{"controller", controllerId},
					  {"devices", devices},
					  {"waiting", waiting},
					  {"denied", den},
					  {"pc", pcName()},
					  /* the PC app answers phones under the same id while OBS is closed */
					  {"pcId", pcId},
					  {"address", advertisedAddress()},
					  {"web", webAddress()},
					  {"at", QDateTime::currentMSecsSinceEpoch()}});
}

void DirectorServer::inbox(const QJsonObject &note)
{
	QJsonObject n = note;
	n["at"] = QDateTime::currentMSecsSinceEpoch();
	const QString dir = QDir(BoothFiles::root()).filePath("inbox");
	QDir().mkpath(dir);
	BoothFiles::writeJson(QDir(dir).filePath(QUuid::createUuid().toString(QUuid::Id128) + ".json"), n);
}

void DirectorServer::readUserActions()
{
	/* the PC app's answers: allow, deny, lists on/off, make controller, remove */
	QDir dir(QDir(BoothFiles::root()).filePath("actions"));
	if (!dir.exists())
		return;
	for (const QString &name : dir.entryList({"*.json"}, QDir::Files, QDir::Time | QDir::Reversed)) {
		const QJsonObject a = BoothFiles::readJson(dir.filePath(name));
		QFile::remove(dir.filePath(name));
		const QString act = a.value("action").toString(), id = a.value("id").toString();
		if (id.isEmpty())
			continue;
		if (act == "seen" || act == "reply") {
			/* from the app's message pop-up; one left from long ago (OBS was closed) is dropped */
			if (QDateTime::currentMSecsSinceEpoch() - a.value("at").toInteger() > 10 * 60 * 1000)
				continue;
			if (act == "seen") {
				QStringList ids;
				for (const QJsonValue &v : a.value("ids").toArray()) {
					ids << v.toString();
					notedMessages.remove(v.toString()); /* the app knows: no note back */
				}
				markSeen(ids, tr("OBS desk"), QString());
			} else if (const QString text = a.value("text").toString().trimmed().left(1000);
				   !text.isEmpty()) {
				postDesk(text);
			}
			continue;
		}
		if (act == "allow" || act == "deny") {
			bool handled = false;
			for (auto it = clients.begin(); it != clients.end(); ++it) {
				if (!it->pending || it->deviceId != id)
					continue;
				handled = true;
				/* answered in the PC app: the box goes, and its closing is no answer of its own */
				closePrompt(it->prompt);
				if (act == "allow") {
					trust(*it);
					admit(*it);
				} else {
					dock->addFeed(tr("%1 was not allowed to connect").arg(it->device));
					deny(it->deviceId, it->device);
					refuse(*it, "denied",
					       tr("The booth said no. Ask the person at the PC to allow this phone."),
					       kDeniedWaitMs);
				}
				break;
			}
			if (handled)
				continue;
			if (act == "allow") {
				/* "Allow instead" on a denied device: it may ask again, and is let in at once */
				for (int i = denied.size() - 1; i >= 0; i--)
					if (denied[i].id == id) {
						TrustedDevice t;
						t.id = id;
						t.name = denied[i].name;
						t.approvedAt = QDateTime::currentMSecsSinceEpoch();
						trusted << t;
						denied.removeAt(i);
					}
				/* the same limit as Allow in OBS */
				while (trusted.size() > kMaxTrusted)
					trusted.removeFirst();
				saveConfig();
				emit devicesChanged();
			} else {
				QString nm;
				for (const TrustedDevice &t : trusted)
					if (t.id == id)
						nm = t.name;
				forgetDevice(id);
				deny(id, nm);
			}
		} else if (act == "lists") {
			setLists(id, a.value("on").toBool());
		} else if (act == "controller") {
			setController(a.value("on").toBool(true) ? id : QString());
		} else if (act == "remove") {
			forgetDevice(id);
			for (int i = denied.size() - 1; i >= 0; i--)
				if (denied[i].id == id)
					denied.removeAt(i);
			saveConfig();
			writeUsers();
		}
	}
}

QString DirectorServer::submitList(Client &c, const QJsonObject &args, QJsonObject *out)
{
	/* a listener's own clips for one recording, kept under its name for the booth to look at;
	 * nothing goes on the official list until the booth adds it */
	if (maySendClipList(c))
		return "use_sync";
	if (!maySendLists(c))
		return controllerId.isEmpty() ? "no_controller" : "not_allowed";
	const QString file = args.value("file").toString();
	if (file.isEmpty() || file.size() > 200 || file.contains('/') || file.contains('\\'))
		return "unknown_recording";
	QJsonArray clips;
	for (const QJsonValue &v : args.value("clips").toArray()) {
		const QJsonObject o = v.toObject();
		const qint64 from = o.value("from").toInteger(), to = o.value("to").toInteger();
		if (to <= from || from < 0 || clips.size() >= 200)
			continue;
		QJsonObject k{{"id", o.value("id").toString().left(64)},
			      {"from", from},
			      {"to", to},
			      {"title", o.value("title").toString().left(200)},
			      {"tags", o.value("tags")},
			      {"skips", o.value("skips")}};
		clips.append(k);
	}
	/* none left on the phone: what was kept of this recording goes. A list with nothing usable in it is refused */
	const bool emptied = args.value("clips").isArray() && args.value("clips").toArray().isEmpty();
	if (clips.isEmpty() && !emptied)
		return "empty_list";
	const QString path = userFile(c.deviceId);
	QDir().mkpath(QFileInfo(path).absolutePath());
	QJsonObject u = BoothFiles::readJson(path);
	QJsonArray lists = u.value("lists").toArray(), kept;
	const qint64 now = QDateTime::currentMSecsSinceEpoch();
	for (const QJsonValue &v : lists)
		if (v.toObject().value("file").toString() != file)
			kept.append(v);
	if (!emptied)
		kept.prepend(QJsonObject{{"file", file}, {"clips", clips}, {"sent", now}, {"added", false}});
	while (kept.size() > 30)
		kept.removeLast();
	u["id"] = c.deviceId;
	u["name"] = c.device;
	u["lists"] = kept;
	if (!BoothFiles::writeJson(path, u))
		return "write_failed";
	*out = QJsonObject{{"file", file}, {"sent", now}, {"clips", int(clips.size())}};
	if (emptied) {
		writeUsers();
		return {};
	}
	dock->addFeed(tr("%1 sent a clip list (%2 clips)").arg(c.device).arg(clips.size()), true);
	inbox(QJsonObject{{"kind", "list"},
			  {"id", c.deviceId},
			  {"name", c.device},
			  {"file", file},
			  {"clips", int(clips.size())}});
	writeUsers();
	return {};
}

QString DirectorServer::fetchVideo(const Client &c, const QJsonObject &args, QJsonObject *out)
{
	/* a finished video for the controller's phone: full size as made, or a smaller copy the PC
	 * app makes first (the phone asks again once that job is done) */
	if (!maySendClipList(c))
		return controllerId.isEmpty() ? "no_controller" : "not_controller";
	const QString jobId = args.value("job").toString();
	QJsonObject job;
	for (const QJsonValue &v : booth.jobs())
		if (v.toObject().value("id").toString() == jobId)
			job = v.toObject();
	if (job.isEmpty())
		return "unknown_job";
	BoothFiles::PhoneVideo video;
	const QString err = BoothFiles::phoneVideo(job, args.value("quality").toString(), c.device, c.deviceId, &video);
	if (!err.isEmpty())
		return err;
	if (video.path.isEmpty()) {
		if (video.added)
			startCutter();
		*out = QJsonObject{{"state", "making"}, {"job", video.copyId}};
		return {};
	}
	const qint64 now = QDateTime::currentMSecsSinceEpoch();
	for (auto it = videoAsks.begin(); it != videoAsks.end();)
		it = (now - it->made > 6 * 3600 * 1000) ? videoAsks.erase(it) : std::next(it);
	const QString token = QUuid::createUuid().toString(QUuid::Id128);
	videoAsks.insert(token, VideoAsk{video.path, now, BoothFiles::fileStamp(video.path)});
	*out = QJsonObject{{"state", "ready"},
			   {"token", token},
			   {"port", int(kWebPort)},
			   {"size", QFileInfo(video.path).size()},
			   {"name", video.name}};
	return {};
}
