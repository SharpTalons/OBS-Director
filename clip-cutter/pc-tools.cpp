/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "pc-tools.hpp"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QPointer>
#include <QProcess>
#include <QSettings>
#include <QStandardPaths>

#include <functional>
#include <thread>

#ifdef _WIN32
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <shellapi.h>
#include <winhttp.h>
#else
#include <QEventLoop>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#endif

#ifndef OBSD_VERSION
#define OBSD_VERSION "0.0.0"
#endif

namespace {

const char *kRepo = "SharpTalons/OBS-Director";

/* GET https://<host><path>, following redirects, into body or, with out set, into that file
 * (progress 0..100 as it comes). Blocking: run it off the main thread. Returns the HTTP status,
 * 0 when it never got through. */
int httpsGet(const QString &host, const QString &path, QByteArray *body, QFile *out,
	     const std::function<void(int)> &progress)
{
#ifdef _WIN32
	HINTERNET session = WinHttpOpen(L"OBS-Director-pc-app", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
					WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
	if (!session)
		session = WinHttpOpen(L"OBS-Director-pc-app", WINHTTP_ACCESS_TYPE_DEFAULT_PROXY, WINHTTP_NO_PROXY_NAME,
				      WINHTTP_NO_PROXY_BYPASS, 0);
	if (!session)
		return 0;
	WinHttpSetTimeouts(session, 10000, 10000, 15000, 30000);
	HINTERNET connect = WinHttpConnect(session, reinterpret_cast<const wchar_t *>(host.utf16()),
					   INTERNET_DEFAULT_HTTPS_PORT, 0);
	HINTERNET request =
		connect ? WinHttpOpenRequest(connect, L"GET", reinterpret_cast<const wchar_t *>(path.utf16()), nullptr,
					     WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES, WINHTTP_FLAG_SECURE)
			: nullptr;
	int status = 0;
	if (request &&
	    WinHttpSendRequest(request, L"Accept: application/vnd.github+json\r\n", DWORD(-1L), WINHTTP_NO_REQUEST_DATA,
			       0, 0, 0) &&
	    WinHttpReceiveResponse(request, nullptr)) {
		DWORD code = 0, size = sizeof(code);
		WinHttpQueryHeaders(request, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
				    WINHTTP_HEADER_NAME_BY_INDEX, &code, &size, WINHTTP_NO_HEADER_INDEX);
		DWORD length = 0;
		size = sizeof(length);
		WinHttpQueryHeaders(request, WINHTTP_QUERY_CONTENT_LENGTH | WINHTTP_QUERY_FLAG_NUMBER,
				    WINHTTP_HEADER_NAME_BY_INDEX, &length, &size, WINHTTP_NO_HEADER_INDEX);
		status = int(code);
		qint64 got = 0;
		QByteArray chunk(64 * 1024, Qt::Uninitialized);
		for (;;) {
			DWORD read = 0;
			if (!WinHttpReadData(request, chunk.data(), DWORD(chunk.size()), &read) || read == 0)
				break;
			if (out)
				out->write(chunk.constData(), read);
			else if (body)
				body->append(chunk.constData(), int(read));
			got += read;
			if (progress && length > 0)
				progress(int(got * 100 / length));
		}
	}
	if (request)
		WinHttpCloseHandle(request);
	if (connect)
		WinHttpCloseHandle(connect);
	WinHttpCloseHandle(session);
	return status;
#else
	QNetworkAccessManager net;
	QNetworkRequest req(QUrl(QStringLiteral("https://%1%2").arg(host, path)));
	req.setRawHeader("Accept", "application/vnd.github+json");
	req.setRawHeader("User-Agent", "OBS-Director-pc-app");
	req.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::NoLessSafeRedirectPolicy);
	QNetworkReply *reply = net.get(req);
	QEventLoop loop;
	QObject::connect(reply, &QNetworkReply::downloadProgress, [&](qint64 a, qint64 b) {
		if (progress && b > 0)
			progress(int(a * 100 / b));
	});
	QObject::connect(reply, &QNetworkReply::finished, &loop, &QEventLoop::quit);
	loop.exec();
	const int code = reply->error() == QNetworkReply::NoError
				 ? reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt()
				 : 0;
	const QByteArray all = reply->readAll();
	if (out)
		out->write(all);
	else if (body)
		*body = all;
	reply->deleteLater();
	return code;
#endif
}

} // namespace

QString ObsLauncher::exe()
{
#ifdef _WIN32
	/* the installer of OBS writes where it went */
	for (const char *key :
	     {"HKEY_LOCAL_MACHINE\\SOFTWARE\\OBS Studio", "HKEY_CURRENT_USER\\SOFTWARE\\OBS Studio"}) {
		const QString dir = QSettings(QString::fromLatin1(key), QSettings::NativeFormat).value(".").toString();
		const QString e = QDir(dir).filePath("bin/64bit/obs64.exe");
		if (!dir.isEmpty() && QFileInfo::exists(e))
			return e;
	}
	const QString def = QStringLiteral("C:/Program Files/obs-studio/bin/64bit/obs64.exe");
	return QFileInfo::exists(def) ? def : QString();
#else
	return QStandardPaths::findExecutable("obs");
#endif
}

bool ObsLauncher::open()
{
	const QString e = exe();
	/* OBS looks for its files next to itself, so it starts in its own folder */
	return !e.isEmpty() && QProcess::startDetached(e, {}, QFileInfo(e).absolutePath());
}

PcUpdate::PcUpdate(QObject *parent) : QObject(parent)
{
	statusText = tr("OBS Director %1").arg(current());
}

QString PcUpdate::current()
{
	return QString::fromLatin1(OBSD_VERSION);
}

bool PcUpdate::newer(const QString &a, const QString &b)
{
	const QStringList x = a.split(QLatin1Char('.')), y = b.split(QLatin1Char('.'));
	for (int i = 0; i < qMax(x.size(), y.size()); ++i) {
		const int p = i < x.size() ? x[i].section(QLatin1Char('-'), 0, 0).toInt() : 0;
		const int q = i < y.size() ? y[i].section(QLatin1Char('-'), 0, 0).toInt() : 0;
		if (p != q)
			return p > q;
	}
	return false;
}

void PcUpdate::setStatus(const QString &s)
{
	statusText = s;
	emit changed();
}

void PcUpdate::check()
{
	if (working)
		return;
	working = true;
	setStatus(tr("Checking…"));
	QPointer<PcUpdate> self(this);
	std::thread([self]() {
		QByteArray body;
		const int code = httpsGet(QStringLiteral("api.github.com"),
					  QStringLiteral("/repos/%1/releases/latest").arg(QLatin1String(kRepo)), &body,
					  nullptr, {});
		QMetaObject::invokeMethod(
			self.data(),
			[self, code, body]() {
				if (!self)
					return;
				self->working = false;
				const QJsonObject o = QJsonDocument::fromJson(body).object();
				const QString tag = o.value("tag_name").toString();
				if (code != 200 || tag.isEmpty())
					return self->setStatus(tr("Couldn't check for updates. Is this PC online?"));
				self->latest = tag.startsWith(QLatin1Char('v')) ? tag.mid(1) : tag;
				self->installer.clear();
				for (const QJsonValue &v : o.value("assets").toArray()) {
					const QJsonObject a = v.toObject();
					if (a.value("name").toString().endsWith(QStringLiteral("-Windows-Setup.exe")))
						self->installer = a.value("browser_download_url").toString();
				}
				self->setStatus(
					self->available()
						? tr("%1 is available (this PC has %2)").arg(self->latest, current())
						: tr("Up to date · %1").arg(current()));
			},
			Qt::QueuedConnection);
	}).detach();
}

void PcUpdate::install(bool obsRunning)
{
	if (working || !available())
		return;
	if (obsRunning) {
		emit tell(
			tr("Close OBS first: the update replaces the plugin OBS has loaded. Then press Update again."));
		return;
	}
	if (installer.isEmpty()) {
		emit tell(tr("This release has no Windows installer yet. Try again in a few minutes."));
		return;
	}
	working = true;
	setStatus(tr("Downloading %1…").arg(latest));
	const QUrl url(installer);
	const QString path = QDir(QStandardPaths::writableLocation(QStandardPaths::TempLocation))
				     .filePath(QStringLiteral("OBS-Director-%1-Windows-Setup.exe").arg(latest));
	QPointer<PcUpdate> self(this);
	std::thread([self, url, path]() {
		QFile f(path);
		int code = 0;
		if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
			int last = -1;
			code = httpsGet(url.host(), url.path(QUrl::FullyEncoded), nullptr, &f, [self, &last](int p) {
				if (p == last)
					return;
				last = p;
				QMetaObject::invokeMethod(
					self.data(),
					[self, p]() {
						if (self)
							self->setStatus(
								tr("Downloading %1 · %2%").arg(self->latest).arg(p));
					},
					Qt::QueuedConnection);
			});
			f.close();
		}
		QMetaObject::invokeMethod(
			self.data(),
			[self, code, path]() {
				if (!self)
					return;
				self->working = false;
				if (code != 200 || QFileInfo(path).size() < 1024 * 1024) {
					QFile::remove(path);
					return self->setStatus(
						tr("The download didn't finish. Press Update to try again."));
				}
				self->setStatus(tr("Installing %1…").arg(self->latest));
#ifdef _WIN32
				/* through the shell, so Windows can ask for the administrator's OK */
				const auto r = reinterpret_cast<INT_PTR>(ShellExecuteW(
					nullptr, L"open",
					reinterpret_cast<const wchar_t *>(QDir::toNativeSeparators(path).utf16()),
					nullptr, nullptr, SW_SHOWNORMAL));
				const bool started = r > 32;
#else
				const bool started = QProcess::startDetached(path, {});
#endif
				if (!started)
					return self->setStatus(tr("Windows didn't start the installer. It is in %1.")
								       .arg(QDir::toNativeSeparators(path)));
				emit self->installing();
			},
			Qt::QueuedConnection);
	}).detach();
}
