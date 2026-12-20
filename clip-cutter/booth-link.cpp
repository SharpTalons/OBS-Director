/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "booth-link.hpp"
#include "cutter-engine.hpp"

#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QHostInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QNetworkInterface>
#include <QSaveFile>
#include <QStandardPaths>
#include <QTcpServer>
#include <QTcpSocket>
#include <QUdpSocket>
#include <QUuid>

#ifndef OBSD_VERSION
#define OBSD_VERSION "0.0.0"
#endif

namespace {

qint64 now()
{
	return QDateTime::currentMSecsSinceEpoch();
}

/* OBS has been closed this long before the app answers for it, so a restart of OBS doesn't
 * see two answering at once */
constexpr qint64 kTakeOverMs = 5000;

} // namespace

BoothLink::BoothLink(CutterEngine *e, QObject *parent) : QObject(parent), engine(e)
{
	booth.resolve = [this](const QString &file) {
		return recordingPath(file);
	};
	booth.load();
	connect(&timer, &QTimer::timeout, this, &BoothLink::tick);
	timer.start(2000);
	connect(&statusTimer, &QTimer::timeout, this, [this] {
		const QJsonObject s = status();
		for (auto it = clients.begin(); it != clients.end(); ++it)
			if (it->authed)
				send(it->sock, s);
	});
	QTimer::singleShot(0, this, &BoothLink::tick);
}

BoothLink::~BoothLink()
{
	stop();
}

int BoothLink::phones() const
{
	int n = 0;
	for (const Client &c : clients)
		if (c.authed)
			n++;
	return n;
}

void BoothLink::tick()
{
	/* answer only while OBS has been closed for a moment; step aside the moment it is open */
	if (engine->obsRunning()) {
		obsGoneSince = 0;
		if (on)
			stop();
		return;
	}
	if (!obsGoneSince)
		obsGoneSince = now();
	if (!on && now() - obsGoneSince >= kTakeOverMs)
		start();
	if (!on)
		return;
	sendBeacon();
	/* the waiting list changed: everyone sees it, and who asked is told a video is ready */
	const QJsonArray jobs = booth.jobs();
	const QString json = QString::fromUtf8(QJsonDocument(jobs).toJson(QJsonDocument::Compact));
	if (json != lastJobs) {
		lastJobs = json;
		event("video.jobs", QJsonObject{{"jobs", jobs}});
	}
	for (const QJsonValue &v : booth.newlyDone())
		event("video.ready", v.toObject());
	for (const QString &file : booth.reloadChanged())
		event("list.changed", booth.list(file));
}

void BoothLink::start()
{
	control = new QTcpServer(this);
	web = new QTcpServer(this);
	if (!control->listen(QHostAddress::AnyIPv4, kControlPort) || !web->listen(QHostAddress::AnyIPv4, kWebPort)) {
		qWarning("BoothLink: couldn't listen on %d/%d", kControlPort, kWebPort);
		delete control;
		delete web;
		control = web = nullptr;
		return;
	}
	connect(control, &QTcpServer::newConnection, this, &BoothLink::onConnection);
	connect(web, &QTcpServer::newConnection, this, &BoothLink::onHttp);
	/* the browser version, where browsers already look for it; if something else holds the
	 * port, phones are still answered */
	page = new QTcpServer(this);
	if (page->listen(QHostAddress::AnyIPv4, kPagePort)) {
		connect(page, &QTcpServer::newConnection, this, &BoothLink::onPage);
	} else {
		qWarning("BoothLink: couldn't listen on %d for the browser version", kPagePort);
		delete page;
		page = nullptr;
	}
	beacon = new QUdpSocket(this);
	booth.load();
	on = true;
	statusTimer.start(1000);
	emit changed();
}

void BoothLink::stop()
{
	statusTimer.stop();
	for (auto it = clients.begin(); it != clients.end(); ++it)
		if (it->sock)
			it->sock->disconnectFromHost();
	clients.clear();
	delete control;
	delete web;
	delete page; /* at once, so the plugin can take 4470 */
	delete beacon;
	control = web = page = nullptr;
	beacon = nullptr;
	if (on) {
		on = false;
		emit changed();
	}
}

QJsonObject BoothLink::users() const
{
	return BoothFiles::readJson(QDir(BoothFiles::root()).filePath("users.json"));
}

void BoothLink::sendBeacon()
{
	const QJsonObject u = users();
	const QString pcId = u.value("pcId").toString();
	if (!beacon || pcId.isEmpty())
		return; /* a plugin before 0.28.0 hasn't said which PC this is */
	QJsonObject b{{"obsdirector", 2},
		      {"id", pcId},
		      {"name", u.value("pc").toString(QHostInfo::localHostName())},
		      {"address", u.value("address").toString()},
		      {"port", int(kControlPort)},
		      {"obs", ""},
		      {"plugin", QStringLiteral(OBSD_VERSION)},
		      {"pcApp", true}};
	const QByteArray payload = QJsonDocument(b).toJson(QJsonDocument::Compact);
	for (const QNetworkInterface &iface : QNetworkInterface::allInterfaces()) {
		if (!(iface.flags() & QNetworkInterface::IsUp) || (iface.flags() & QNetworkInterface::IsLoopBack))
			continue;
		for (const QNetworkAddressEntry &e : iface.addressEntries())
			if (e.ip().protocol() == QAbstractSocket::IPv4Protocol && !e.broadcast().isNull())
				beacon->writeDatagram(payload, e.broadcast(), kBeaconPort);
	}
}

QString BoothLink::recordingPath(const QString &file) const
{
	if (file.isEmpty() || file != QFileInfo(file).fileName())
		return {};
	/* where the plugin last saw it, from the booth list; then where Find recording… put it */
	const QString listed =
		BoothFiles::readJson(QDir(BoothFiles::lists()).filePath(file + ".json")).value("path").toString();
	if (!listed.isEmpty()) {
		const QString found = engine->locate(listed);
		if (QFileInfo::exists(found))
			return found;
	}
	return {};
}

void BoothLink::send(QTcpSocket *sock, const QJsonObject &msg)
{
	if (!sock || sock->state() != QAbstractSocket::ConnectedState)
		return;
	const QByteArray json = QJsonDocument(msg).toJson(QJsonDocument::Compact);
	const auto it = clients.constFind(sock);
	if (it != clients.constEnd() && it->ws)
		wsWrite(sock, 0x1, json); /* a browser: one message per text frame */
	else
		sock->write(json + "\n");
}

void BoothLink::result(Client &c, int id, bool ok, const QJsonObject &data, const QString &error)
{
	QJsonObject msg{{"type", "result"}, {"id", id}, {"ok", ok}};
	if (!data.isEmpty())
		msg["data"] = data;
	if (!error.isEmpty())
		msg["error"] = error;
	send(c.sock, msg);
}

void BoothLink::event(const QString &name, const QJsonObject &data)
{
	const QJsonObject msg{{"type", "event"}, {"event", name}, {"data", data}};
	for (auto it = clients.begin(); it != clients.end(); ++it)
		if (it->authed)
			send(it->sock, msg);
}

QJsonObject BoothLink::status() const
{
	/* OBS is closed: nothing records or streams; the phone shows that the PC app is answering */
	return QJsonObject{{"type", "status"},
			   {"t", now()},
			   {"rec", QJsonObject{{"active", false}, {"paused", false}, {"diskFreeMB", -1}}},
			   {"stream", QJsonObject{{"active", false}}},
			   {"pc", QJsonObject{}},
			   {"obsClosed", true}};
}

bool BoothLink::isController(const Client &c) const
{
	const QString id = users().value("controller").toString();
	return !id.isEmpty() && id == c.deviceId;
}

bool BoothLink::maySendLists(const Client &c) const
{
	for (const QJsonValue &v : users().value("devices").toArray())
		if (v.toObject().value("id").toString() == c.deviceId)
			return v.toObject().value("lists").toBool();
	return false;
}

void BoothLink::onConnection()
{
	while (QTcpSocket *sock = control->nextPendingConnection())
		addClient(sock, false);
}

void BoothLink::addClient(QTcpSocket *sock, bool ws)
{
	Client c;
	c.sock = sock;
	c.ws = ws;
	clients.insert(sock, c);
	connect(sock, &QTcpSocket::readyRead, this, [this, sock] { onRead(sock); });
	connect(sock, &QTcpSocket::disconnected, this, [this, sock] {
		clients.remove(sock);
		sock->deleteLater();
		emit changed();
	});
	/* a hello within 10 seconds, as with the plugin */
	QTimer::singleShot(10000, sock, [this, sock] {
		if (clients.contains(sock) && !clients[sock].authed)
			sock->disconnectFromHost();
	});
}

void BoothLink::onRead(QTcpSocket *sock)
{
	if (!clients.contains(sock))
		return;
	Client &c = clients[sock];
	if (c.ws)
		return readWebSocket(sock);
	c.buffer += sock->readAll();
	if (c.buffer.size() > 4 * 1024 * 1024) {
		sock->disconnectFromHost();
		return;
	}
	int nl;
	while ((nl = c.buffer.indexOf('\n')) >= 0) {
		const QByteArray line = c.buffer.left(nl).trimmed();
		c.buffer.remove(0, nl + 1);
		if (line.isEmpty())
			continue;
		const QJsonObject msg = QJsonDocument::fromJson(line).object();
		if (!msg.isEmpty())
			handle(c, msg);
		if (!clients.contains(sock))
			return;
	}
}

void BoothLink::handle(Client &c, const QJsonObject &msg)
{
	const QString type = msg.value("type").toString();
	if (type == "hello") {
		c.deviceId = msg.value("deviceId").toString().left(64);
		c.device = msg.value("device").toString().left(60);
		bool known = false;
		const QJsonObject u = users();
		for (const QJsonValue &v : u.value("devices").toArray())
			if (v.toObject().value("id").toString() == c.deviceId)
				known = true;
		if (!known) {
			/* only OBS can let a new phone in */
			send(c.sock,
			     QJsonObject{
				     {"type", "error"},
				     {"code", "obs_closed"},
				     {"message",
				      (c.ws ? tr("OBS is closed on %1. Open OBS there to allow this browser the first time.")
					    : tr("OBS is closed on %1. Open OBS there to allow this phone the first time."))
					      .arg(u.value("pc").toString(QHostInfo::localHostName()))}});
			c.sock->disconnectFromHost();
			return;
		}
		c.authed = true;
		const bool controller = isController(c);
		send(c.sock, QJsonObject{{"type", "welcome"},
					 {"proto", 2},
					 {"pc", u.value("pc").toString(QHostInfo::localHostName())},
					 {"obs", ""},
					 {"plugin", QStringLiteral(OBSD_VERSION)},
					 {"audioRate", 48000},
					 {"videoPort", 0},
					 {"canControl", false},
					 {"canSendClipList", controller},
					 {"canSendLists", !controller && maySendLists(c)},
					 {"hasController", !u.value("controller").toString().isEmpty()},
					 {"users", true},
					 {"videoApproval", booth.approval()},
					 {"cutter", true},
					 {"obsClosed", true}});
		send(c.sock, status());
		emit changed();
		return;
	}
	if (!c.authed)
		return;
	if (type == "ping")
		send(c.sock, QJsonObject{{"type", "pong"}, {"t", msg.value("t")}});
	else if (type == "cmd")
		command(c, msg.value("id").toInt(), msg.value("cmd").toString(), msg.value("args").toObject());
}

void BoothLink::command(Client &c, int id, const QString &cmd, const QJsonObject &args)
{
	const BoothActor who{c.deviceId, c.device, isController(c)};
	const QString file = args.value("file").toString();
	QJsonObject out;
	QString err;
	bool listChanged = false, requestsChanged = false;
	if (cmd == "clips.write") {
		/* the clip list beside the recording, as the plugin writes it */
		if (!who.controller)
			return result(c, id, false, {}, "not_controller");
		const QString known = recordingPath(file);
		if (known.isEmpty())
			return result(c, id, false, {}, "unknown_recording");
		const QFileInfo rec(known);
		QJsonObject written;
		for (const char *ext : {"edl", "csv"}) {
			const QByteArray bytes = args.value(QString::fromLatin1(ext)).toString().toUtf8();
			if (bytes.isEmpty())
				continue;
			if (bytes.size() > 1024 * 1024)
				return result(c, id, false, {}, "too_large");
			const QString path = rec.absolutePath() + "/" + rec.completeBaseName() + "." + ext;
			QSaveFile f(path);
			if (!f.open(QIODevice::WriteOnly) || f.write(bytes) != bytes.size() || !f.commit())
				return result(c, id, false, {}, "write_failed");
			written[QString::fromLatin1(ext)] = QFileInfo(path).fileName();
		}
		return result(c, id, true, QJsonObject{{"files", written}, {"pc", QHostInfo::localHostName()}});
	}
	if (cmd == "list.get") {
		out = booth.list(file);
		if (out.isEmpty())
			err = "unknown_recording";
	} else if (cmd == "list.sync") {
		err = booth.sync(file, who, args.value("clips").toArray(), &out);
		listChanged = true;
	} else if (cmd == "list.suggest") {
		if (!who.controller && !maySendLists(c))
			err = "not_allowed";
		else
			err = booth.suggest(file, who, args.value("clip").toObject(), &out);
		listChanged = true;
	} else if (cmd == "list.set") {
		err = booth.setState(file, who, args.value("id").toString(), args.value("state").toString(), &out);
		listChanged = true;
	} else if (cmd == "list.join") {
		QStringList ids;
		for (const QJsonValue &v : args.value("ids").toArray())
			ids << v.toString();
		err = booth.join(file, who, ids, &out);
		listChanged = true;
	} else if (cmd == "video.request") {
		if (!who.controller)
			err = users().value("controller").toString().isEmpty() ? "no_controller" : "not_controller";
		else
			err = booth.request(file, who, args.value("clipId").toString(), args.value("when").toString(),
					    args.value("clip").toObject(), &out,
					    args.value("piece").toBool() ? "piece" : "");
		requestsChanged = true;
	} else if (cmd == "video.fetch") {
		err = fetchVideo(c, args, &out);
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
	} else if (cmd == "video.list") {
		out = QJsonObject{{"requests", booth.pending()},
				  {"jobs", booth.jobs()},
				  {"approval", booth.approval()}};
	} else {
		/* recording, streaming, listening, the desk: those need OBS */
		err = "obs_closed";
	}
	if (!err.isEmpty())
		return result(c, id, false, {}, err);
	result(c, id, true, out);
	if (listChanged)
		event("list.changed", out);
	if (requestsChanged)
		event("video.requests", QJsonObject{{"requests", booth.pending()}});
}

QString BoothLink::fetchVideo(const Client &c, const QJsonObject &args, QJsonObject *out)
{
	/* as the plugin does it: full size as made, or a 720p copy this app makes first */
	if (!isController(c))
		return users().value("controller").toString().isEmpty() ? "no_controller" : "not_controller";
	const QString jobId = args.value("job").toString();
	/* "720" or "1080": a copy that size, made first; anything else ("original", "full"): as extracted */
	const QString quality = args.value("quality").toString();
	const int height = quality == "720" ? 720 : quality == "1080" ? 1080 : 0;
	const bool small = height > 0;
	QJsonObject job;
	for (const QJsonValue &v : booth.jobs())
		if (v.toObject().value("id").toString() == jobId)
			job = v.toObject();
	if (job.isEmpty())
		return "unknown_job";
	const QString made = job.value("output").toString();
	if (job.value("state").toString() != "done" || made.isEmpty() || !QFileInfo::exists(made))
		return "not_ready";
	QString path = made;
	if (small) {
		const QString copyId = jobId + "-" + QString::number(height);
		/* a copy already sent and dropped: made again */
		BoothFiles::forgetMissingCopy(copyId);
		const QString copy = QDir(QDir(BoothFiles::root()).filePath("phone")).filePath(copyId + ".mp4");
		if (!QFileInfo::exists(copy)) {
			const QString jobPath = QDir(BoothFiles::jobs()).filePath(copyId + ".json");
			if (!QFileInfo::exists(jobPath)) {
				QDir().mkpath(QFileInfo(copy).absolutePath());
				const QJsonObject j{{"id", copyId},
						    {"kind", "phone"},
						    {"of", jobId},
						    {"input", made},
						    {"output", copy},
						    {"height", height},
						    {"when", "now"},
						    {"file", job.value("file")},
						    {"clipId", job.value("clipId")},
						    {"n", job.value("n")},
						    {"title", job.value("title")},
						    {"by", c.device},
						    {"byId", c.deviceId},
						    {"created", now()}};
				if (!BoothFiles::writeJson(jobPath, j))
					return "write_failed";
			}
			*out = QJsonObject{{"state", "making"}, {"job", copyId}};
			return {};
		}
		path = copy;
	}
	for (auto it = videoAsks.begin(); it != videoAsks.end();)
		it = (now() - it->made > 6 * 3600 * 1000) ? videoAsks.erase(it) : std::next(it);
	const QString token = QUuid::createUuid().toString(QUuid::Id128);
	videoAsks.insert(token, VideoAsk{path, now()});
	*out = QJsonObject{{"state", "ready"},
			   {"token", token},
			   {"port", int(kWebPort)},
			   {"size", QFileInfo(path).size()},
			   {"name", QFileInfo(made).fileName()}};
	return {};
}

void BoothLink::onHttp()
{
	while (QTcpSocket *sock = web->nextPendingConnection()) {
		auto *buf = new QByteArray;
		connect(sock, &QTcpSocket::disconnected, sock, [sock, buf] {
			delete buf;
			sock->deleteLater();
		});
		connect(sock, &QTcpSocket::readyRead, this, [this, sock, buf] {
			if (buf->size() < 0)
				return;
			*buf += sock->readAll();
			if (buf->size() > 16 * 1024) {
				sock->disconnectFromHost();
				return;
			}
			if (!buf->contains("\r\n\r\n"))
				return;
			const QByteArray req = *buf;
			buf->clear();
			disconnect(sock, &QTcpSocket::readyRead, this, nullptr);
			serveVideo(sock, req);
		});
	}
}

void BoothLink::serveVideo(QTcpSocket *sock, const QByteArray &request)
{
	auto fail = [sock](const char *head) {
		sock->write(QByteArray("HTTP/1.1 ") + head + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
		sock->disconnectFromHost();
	};
	const QList<QByteArray> lines = request.split('\n');
	const QList<QByteArray> first = lines.value(0).trimmed().split(' ');
	if (first.size() < 2 || first[0] != "GET" || !first[1].startsWith("/video/"))
		return fail("404 Not Found");
	const QString token = QString::fromLatin1(first[1].mid(7));
	if (!videoAsks.contains(token))
		return fail("404 Not Found");
	const QString path = videoAsks.value(token).path;
	auto *file = new QFile(path, sock);
	if (!file->open(QIODevice::ReadOnly))
		return fail("404 Not Found");
	const qint64 size = file->size();
	qint64 from = 0;
	for (const QByteArray &l : lines) {
		const QByteArray t = l.trimmed();
		if (t.toLower().startsWith("range: bytes=")) {
			bool ok = false;
			const QByteArray spec = t.mid(13);
			const qint64 n = spec.left(spec.indexOf('-')).toLongLong(&ok);
			if (ok && n >= 0) {
				if (n >= size)
					return fail("416 Range Not Satisfiable");
				from = n;
			}
		}
	}
	file->seek(from);
	const QByteArray head =
		(from > 0 ? "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes " + QByteArray::number(from) + "-" +
				    QByteArray::number(size - 1) + "/" + QByteArray::number(size) + "\r\n"
			  : QByteArray("HTTP/1.1 200 OK\r\n")) +
		"Content-Type: video/mp4\r\nContent-Length: " + QByteArray::number(size - from) +
		"\r\nAccept-Ranges: bytes\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
	sock->write(head);
	auto pump = [this, sock, file, path]() {
		while (sock->bytesToWrite() < 1024 * 1024 && !file->atEnd()) {
			const QByteArray chunk = file->read(256 * 1024);
			if (chunk.isEmpty())
				break;
			sock->write(chunk);
		}
		if (file->atEnd() && sock->bytesToWrite() == 0 && sock->state() == QAbstractSocket::ConnectedState) {
			sock->disconnectFromHost();
			/* a smaller copy made for sending goes a minute after it has all gone; only the
			 * extracted video is kept */
			QTimer::singleShot(60000, this, [path] { BoothFiles::dropPhoneCopy(path); });
		}
	};
	connect(sock, &QTcpSocket::bytesWritten, sock, pump);
	pump();
}
