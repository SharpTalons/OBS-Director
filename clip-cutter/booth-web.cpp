/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

/*
 * The browser version, served by the PC app on TCP 4470 while OBS is closed (the plugin serves it
 * there while OBS runs; see src/web-server.cpp and docs/PROTOCOL.md):
 *
 *   GET /, /app.js, /app.css, ...   the same page, from the same files (src/web/web.qrc)
 *   GET /ws (Upgrade: websocket)    the control channel: the PC app's messages, one per text frame
 *   GET /video/<token>              a finished video that video.fetch gave a token for
 *
 * As with the plugin, the page is only served under a name this PC answers to (an IP address,
 * localhost or its computer name), and only the page itself may open /ws.
 */

#include "booth-link.hpp"

#include <QCryptographicHash>
#include <QFile>
#include <QHostAddress>
#include <QHostInfo>
#include <QJsonDocument>
#include <QTcpServer>
#include <QTcpSocket>
#include <QTimer>

#ifndef OBSD_VERSION
#define OBSD_VERSION "0.0.0"
#endif

namespace {

constexpr int kMaxRequestBytes = 8 * 1024;
constexpr qint64 kMaxFramePayload = 64 * 1024;

struct PageFile {
	const char *path;
	const char *resource;
	const char *type;
};

const PageFile kFiles[] = {
	{"/", ":/web/index.html", "text/html; charset=utf-8"},
	{"/index.html", ":/web/index.html", "text/html; charset=utf-8"},
	{"/app.js", ":/web/app.js", "text/javascript; charset=utf-8"},
	{"/swap.js", ":/web/swap.js", "text/javascript; charset=utf-8"},
	{"/app.css", ":/web/app.css", "text/css; charset=utf-8"},
	{"/icon.svg", ":/web/icon.svg", "image/svg+xml"},
	{"/apple-touch-icon.png", ":/web/apple-touch-icon.png", "image/png"},
	{"/tap.wav", ":/web/tap.wav", "audio/wav"},
	/* subject tracking (MediaPipe Tasks Vision, EfficientDet-Lite0 and BlazeFace, Apache 2.0), fetched only when used */
	{"/track.js", ":/web/track.js", "text/javascript; charset=utf-8"},
	{"/track/vision_bundle.js", ":/web/track/vision_bundle.js", "text/javascript; charset=utf-8"},
	{"/track/vision_wasm_internal.js", ":/web/track/vision_wasm_internal.js", "text/javascript; charset=utf-8"},
	{"/track/vision_wasm_internal.wasm", ":/web/track/vision_wasm_internal.wasm", "application/wasm"},
	{"/track/efficientdet_lite0_int8.tflite", ":/web/track/efficientdet_lite0_int8.tflite",
	 "application/octet-stream"},
	{"/track/blaze_face_short_range.tflite", ":/web/track/blaze_face_short_range.tflite",
	 "application/octet-stream"},
	{"/fonts/roboto-flex-regular.ttf", ":/web/fonts/roboto-flex-regular.ttf", "font/ttf"},
	{"/fonts/roboto-flex-medium.ttf", ":/web/fonts/roboto-flex-medium.ttf", "font/ttf"},
	{"/fonts/roboto-flex-semibold.ttf", ":/web/fonts/roboto-flex-semibold.ttf", "font/ttf"},
	{"/fonts/roboto-flex-bold.ttf", ":/web/fonts/roboto-flex-bold.ttf", "font/ttf"},
};

void respond(QTcpSocket *sock, const QByteArray &status, const QByteArray &type, const QByteArray &body,
	     const QByteArray &extraHeaders = QByteArray())
{
	QByteArray out = "HTTP/1.1 " + status + "\r\n";
	out += "Content-Type: " + type + "\r\n";
	out += "Content-Length: " + QByteArray::number(body.size()) + "\r\n";
	out += "Cache-Control: no-cache\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n"
	       "X-Frame-Options: DENY\r\n";
	out += extraHeaders;
	out += "Connection: close\r\n\r\n";
	out += body;
	sock->write(out);
	sock->disconnectFromHost();
}

QByteArray hostName(const QByteArray &host)
{
	if (host.startsWith('['))
		return host.mid(1, host.indexOf(']') - 1);
	const int colon = host.lastIndexOf(':');
	return colon >= 0 ? host.left(colon) : host;
}

} // namespace

bool BoothLink::allowedHost(const QByteArray &host) const
{
	const QString name = QString::fromLatin1(hostName(host)).toLower();
	if (name.isEmpty())
		return false;
	QHostAddress ip;
	if (ip.setAddress(name))
		return true;
	const QString pc = users().value("pc").toString(QHostInfo::localHostName()).toLower();
	const QString here = QHostInfo::localHostName().toLower();
	for (const QString &n : {pc, here})
		if (!n.isEmpty() && (name == n || name == n + ".local" || name == n + ".lan" || name == n + ".home"))
			return true;
	return name == QLatin1String("localhost");
}

void BoothLink::onPage()
{
	while (QTcpSocket *sock = page->nextPendingConnection()) {
		auto *buf = new QByteArray;
		connect(sock, &QTcpSocket::disconnected, sock, [sock, buf] {
			delete buf;
			sock->deleteLater();
		});
		connect(sock, &QTcpSocket::readyRead, this, [this, sock, buf] {
			*buf += sock->readAll();
			const int end = buf->indexOf("\r\n\r\n");
			if (end < 0) {
				if (buf->size() > kMaxRequestBytes)
					respond(sock, "400 Bad Request", "text/plain", "Request too large\n");
				return;
			}
			const QByteArray head = buf->left(end);
			const QByteArray rest = buf->mid(end + 4);
			buf->clear();
			disconnect(sock, &QTcpSocket::readyRead, this, nullptr);
			servePage(sock, head, rest);
		});
		/* a request has 10 s to arrive */
		QTimer::singleShot(10000, sock, [this, sock] {
			if (!clients.contains(sock) && sock->bytesToWrite() == 0 &&
			    sock->state() == QAbstractSocket::ConnectedState && !sock->property("busy").toBool())
				sock->abort();
		});
	}
}

void BoothLink::servePage(QTcpSocket *sock, const QByteArray &head, const QByteArray &rest)
{
	sock->setProperty("busy", true);
	const QList<QByteArray> lines = head.split('\n');
	const QList<QByteArray> request = lines.value(0).trimmed().split(' ');
	if (request.size() != 3 || !request[2].startsWith("HTTP/1."))
		return respond(sock, "400 Bad Request", "text/plain", "Bad request\n");
	QHash<QByteArray, QByteArray> headers;
	for (int i = 1; i < lines.size(); i++) {
		const QByteArray l = lines[i].trimmed();
		const int colon = l.indexOf(':');
		if (colon > 0)
			headers.insert(l.left(colon).trimmed().toLower(), l.mid(colon + 1).trimmed());
	}
	QByteArray path = request[1];
	if (const int q = path.indexOf('?'); q >= 0)
		path = path.left(q);
	const QByteArray host = headers.value("host");
	if (!allowedHost(host))
		return respond(sock, "421 Misdirected Request", "text/plain",
			       "Open OBS Director by the address the PC app shows.\n");
	if (request[0] != "GET")
		return respond(sock, "405 Method Not Allowed", "text/plain", "Only GET\n", "Allow: GET\r\n");

	if (path == "/ws") {
		const QByteArray origin = headers.value("origin");
		if (!origin.isEmpty() && origin != "http://" + host)
			return respond(sock, "403 Forbidden", "text/plain", "Not from this page\n");
		const QByteArray key = headers.value("sec-websocket-key");
		if (headers.value("upgrade").toLower() != "websocket" ||
		    !headers.value("connection").toLower().contains("upgrade") ||
		    headers.value("sec-websocket-version") != "13" || key.isEmpty())
			return respond(sock, "400 Bad Request", "text/plain", "WebSocket only\n");
		const QByteArray accept =
			QCryptographicHash::hash(key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11", QCryptographicHash::Sha1)
				.toBase64();
		sock->write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
			    "Sec-WebSocket-Accept: " +
			    accept + "\r\n\r\n");
		/* from here it is a client like a phone, speaking in frames */
		addClient(sock, true);
		if (!rest.isEmpty()) {
			clients[sock].wsBuf = rest;
			readWebSocket(sock);
		}
		return;
	}
	if (path.startsWith("/video/"))
		return serveVideo(sock, head);
	for (const PageFile &f : kFiles) {
		if (path != f.path)
			continue;
		QFile file(QString::fromLatin1(f.resource));
		if (!file.open(QIODevice::ReadOnly))
			return respond(sock, "500 Internal Server Error", "text/plain", "Missing\n");
		/* track.js is also the person finder's worker: it alone may compile WebAssembly */
		const QByteArray wasm = path == "/track.js" ? " 'wasm-unsafe-eval'" : "";
		const QByteArray csp =
			"Content-Security-Policy: default-src 'none'; script-src 'self'" + wasm +
			"; style-src 'self'; "
			"img-src 'self' data: blob:; font-src 'self'; media-src 'self' blob:; connect-src 'self' ws://" +
			host + "; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n";
		QByteArray body = file.readAll();
		if (path == "/app.js")
			body.replace("@PLUGIN_VERSION@", QByteArray(OBSD_VERSION));
		return respond(sock, "200 OK", f.type, body, csp);
	}
	/* the recordings' sound and stills need OBS */
	respond(sock, "404 Not Found", "text/plain", "Not found\n");
}

void BoothLink::wsWrite(QTcpSocket *sock, quint8 opcode, const QByteArray &payload)
{
	if (!sock || sock->state() != QAbstractSocket::ConnectedState)
		return;
	QByteArray frame;
	frame.reserve(payload.size() + 10);
	frame.append(char(0x80 | opcode));
	const qint64 n = payload.size();
	if (n < 126) {
		frame.append(char(n));
	} else if (n <= 0xffff) {
		frame.append(char(126));
		frame.append(char((n >> 8) & 0xff));
		frame.append(char(n & 0xff));
	} else {
		frame.append(char(127));
		for (int i = 7; i >= 0; i--)
			frame.append(char((quint64(n) >> (8 * i)) & 0xff));
	}
	frame.append(payload);
	sock->write(frame);
}

void BoothLink::readWebSocket(QTcpSocket *sock)
{
	if (!clients.contains(sock))
		return;
	clients[sock].wsBuf.append(sock->readAll());
	for (;;) {
		auto it = clients.find(sock);
		if (it == clients.end())
			return;
		QByteArray &buf = it->wsBuf;
		if (buf.size() < 2)
			return;
		const quint8 b0 = quint8(buf[0]), b1 = quint8(buf[1]);
		const bool fin = b0 & 0x80;
		const quint8 op = b0 & 0x0f;
		qint64 len = b1 & 0x7f;
		int pos = 2;
		if (!(b1 & 0x80))
			return sock->abort(); /* a browser always masks what it sends */
		if (len == 126) {
			if (buf.size() < 4)
				return;
			len = (qint64(quint8(buf[2])) << 8) | quint8(buf[3]);
			pos = 4;
		} else if (len == 127) {
			len = kMaxFramePayload + 1; /* nothing the page sends is that large */
		}
		if (len > kMaxFramePayload) {
			buf.clear();
			return tooLarge(sock);
		}
		if (buf.size() < pos + 4 + len)
			return;
		const QByteArray mask = buf.mid(pos, 4);
		QByteArray payload = buf.mid(pos + 4, int(len));
		for (int i = 0; i < payload.size(); i++)
			payload[i] = char(payload[i] ^ mask[i % 4]);
		buf.remove(0, pos + 4 + int(len));
		if (!fin)
			return sock->abort();
		if (op == 0x8) {
			wsWrite(sock, 0x8, payload.left(2));
			sock->disconnectFromHost();
			return;
		}
		if (op == 0x9) {
			wsWrite(sock, 0xA, payload);
			continue;
		}
		if (op == 0xA)
			continue;
		if (op != 0x1)
			return sock->abort();
		const QJsonObject msg = QJsonDocument::fromJson(payload).object();
		if (!msg.isEmpty())
			handle(clients[sock], msg);
	}
}
