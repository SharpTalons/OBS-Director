/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "update-check.hpp"
#include "desk-dock.hpp"

#include <obs-frontend-api.h>
#include <obs-module.h>
#include <plugin-support.h>

#include <QCoreApplication>
#include <QDateTime>
#include <QDesktopServices>
#include <QFile>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QLabel>
#include <QMessageBox>
#include <QNetworkReply>
#include <QPushButton>
#include <QTimer>
#include <QUrl>
#include <QPointer>

#include <thread>

#ifdef _WIN32
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <winhttp.h>
#endif

namespace {

const char *kRepo = "SharpTalons/OBS-Director";
constexpr qint64 kDayMs = 24LL * 60 * 60 * 1000;

QString text(const char *key)
{
	return QString::fromUtf8(obs_module_text(key));
}

QString configFile()
{
	char *p = obs_module_config_path("update.json");
	QString path = p ? QString::fromUtf8(p) : QString();
	bfree(p);
	return path;
}

#ifdef _WIN32
/* GET https://<host><path> with Windows' own HTTPS stack and proxy settings. Blocking: run it
 * off the main thread. Returns the HTTP status (0 when it never got through, with error set). */
int winHttpsGet(const wchar_t *host, const wchar_t *path, QByteArray &body, QString &error)
{
	auto fail = [&error](const char *what) {
		error = QStringLiteral("%1 failed (%2)").arg(QLatin1String(what)).arg(GetLastError());
		return 0;
	};
	HINTERNET session = WinHttpOpen(L"OBS-Director-plugin", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,
					WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
	if (!session) /* before Windows 8.1 */
		session = WinHttpOpen(L"OBS-Director-plugin", WINHTTP_ACCESS_TYPE_DEFAULT_PROXY, WINHTTP_NO_PROXY_NAME,
				      WINHTTP_NO_PROXY_BYPASS, 0);
	if (!session)
		return fail("WinHttpOpen");
	WinHttpSetTimeouts(session, 10000, 10000, 10000, 10000);
	int status = 0;
	HINTERNET connect = WinHttpConnect(session, host, INTERNET_DEFAULT_HTTPS_PORT, 0);
	HINTERNET request = connect ? WinHttpOpenRequest(connect, L"GET", path, nullptr, WINHTTP_NO_REFERER,
							 WINHTTP_DEFAULT_ACCEPT_TYPES, WINHTTP_FLAG_SECURE)
				    : nullptr;
	if (!connect)
		fail("WinHttpConnect");
	else if (!request)
		fail("WinHttpOpenRequest");
	else if (!WinHttpSendRequest(request, L"Accept: application/vnd.github+json\r\n", (DWORD)-1L,
				     WINHTTP_NO_REQUEST_DATA, 0, 0, 0) ||
		 !WinHttpReceiveResponse(request, nullptr))
		fail("The request");
	else {
		DWORD code = 0, size = sizeof(code);
		WinHttpQueryHeaders(request, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
				    WINHTTP_HEADER_NAME_BY_INDEX, &code, &size, WINHTTP_NO_HEADER_INDEX);
		status = int(code);
		for (;;) {
			DWORD avail = 0;
			if (!WinHttpQueryDataAvailable(request, &avail) || avail == 0)
				break;
			/* a release's JSON is a few kB; stop at 4 MB whatever happens */
			if (body.size() + qint64(avail) > 4 * 1024 * 1024)
				break;
			QByteArray chunk(int(avail), Qt::Uninitialized);
			DWORD got = 0;
			if (!WinHttpReadData(request, chunk.data(), avail, &got) || got == 0)
				break;
			body.append(chunk.constData(), int(got));
		}
	}
	if (request)
		WinHttpCloseHandle(request);
	if (connect)
		WinHttpCloseHandle(connect);
	WinHttpCloseHandle(session);
	return status;
}
#endif

} // namespace

UpdateCheck::UpdateCheck(std::function<void(const QString &)> n, QObject *parent) : QObject(parent), note(std::move(n))
{
	load();
	setStatus(text("OBSDirector.Update.NotChecked"));
}

bool UpdateCheck::newer(const QString &a, const QString &b)
{
	const QStringList x = a.split(QLatin1Char('.')), y = b.split(QLatin1Char('.'));
	for (int i = 0; i < qMax(x.size(), y.size()); ++i) {
		/* "1-beta" counts as 1 */
		const int p = i < x.size() ? x[i].section(QLatin1Char('-'), 0, 0).toInt() : 0;
		const int q = i < y.size() ? y[i].section(QLatin1Char('-'), 0, 0).toInt() : 0;
		if (p != q)
			return p > q;
	}
	return false;
}

void UpdateCheck::load()
{
	QFile f(configFile());
	if (!f.open(QIODevice::ReadOnly))
		return;
	const QJsonObject o = QJsonDocument::fromJson(f.readAll()).object();
	enabled = o.value("auto").toBool(true);
	lastCheck = qint64(o.value("lastCheck").toDouble());
	skipped = o.value("skip").toString();
}

void UpdateCheck::save() const
{
	QFile f(configFile());
	if (!f.open(QIODevice::WriteOnly | QIODevice::Truncate))
		return;
	QJsonObject o;
	o["auto"] = enabled;
	o["lastCheck"] = double(lastCheck);
	o["skip"] = skipped;
	f.write(QJsonDocument(o).toJson());
}

void UpdateCheck::setAutoCheck(bool on)
{
	enabled = on;
	save();
}

void UpdateCheck::setStatus(const QString &s)
{
	statusText = s;
	emit statusChanged(s);
}

void UpdateCheck::checkSoon()
{
	if (!enabled || QDateTime::currentMSecsSinceEpoch() - lastCheck < kDayMs)
		return;
	/* give OBS a moment to finish starting first */
	QTimer::singleShot(15000, this, [this]() { fetch(false); });
}

void UpdateCheck::checkNow()
{
	fetch(true);
}

void UpdateCheck::fetch(bool manual)
{
	if (busy)
		return;
	busy = true;
	setStatus(text("OBSDirector.Update.Checking"));
#ifdef _WIN32
	/* Off the main thread. The answer goes back through the application, which outlives this
	 * object; the QPointer is only moved along here and looked at on the main thread, so an UpdateCheck
	 * deleted meanwhile (the plugin unloaded) is skipped. Nothing is sent once OBS is closing. */
	const QString path = QStringLiteral("/repos/%1/releases/latest").arg(QLatin1String(kRepo));
	QPointer<UpdateCheck> guard(this);
	std::thread([self = std::move(guard), manual, path]() mutable {
		QByteArray body;
		QString error;
		const int code =
			winHttpsGet(L"api.github.com", reinterpret_cast<const wchar_t *>(path.utf16()), body, error);
		QCoreApplication *app = QCoreApplication::instance();
		if (!app || QCoreApplication::closingDown())
			return;
		QMetaObject::invokeMethod(
			app,
			[target = std::move(self), manual, code, reply = std::move(body), why = std::move(error)]() {
				if (target)
					target->handleReply(manual, code, reply, why);
			},
			Qt::QueuedConnection);
	}).detach();
#else
	QNetworkRequest req(
		QUrl(QStringLiteral("https://api.github.com/repos/%1/releases/latest").arg(QLatin1String(kRepo))));
	req.setRawHeader("Accept", "application/vnd.github+json");
	req.setRawHeader("User-Agent", "OBS-Director-plugin");
	req.setTransferTimeout(10000);
	QNetworkReply *reply = net.get(req);
	connect(reply, &QNetworkReply::finished, this, [this, reply, manual]() {
		reply->deleteLater();
		const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
		handleReply(manual, reply->error() == QNetworkReply::NoError ? code : 0, reply->readAll(),
			    reply->error() == QNetworkReply::NoError ? QString() : reply->errorString());
	});
#endif
}

void UpdateCheck::handleReply(bool manual, int code, const QByteArray &body, const QString &error)
{
	busy = false;
	if (code != 200) {
		obs_log(LOG_INFO, "update check failed: %s",
			(error.isEmpty() ? QStringLiteral("HTTP %1").arg(code) : error).toUtf8().constData());
		setStatus(text("OBSDirector.Update.Failed"));
		return;
	}
	const QJsonObject o = QJsonDocument::fromJson(body).object();
	const QString tag = o.value("tag_name").toString();
	if (tag.isEmpty()) {
		setStatus(text("OBSDirector.Update.Failed"));
		return;
	}
	lastCheck = QDateTime::currentMSecsSinceEpoch();
	save();
	latest = tag.startsWith(QLatin1Char('v')) ? tag.mid(1) : tag;
	page = o.value("html_url")
		       .toString(QStringLiteral("https://github.com/%1/releases/latest").arg(QLatin1String(kRepo)));
	installer = page;
	/* the Windows installer on the release, if it is there */
	for (const auto &a : o.value("assets").toArray()) {
		const QJsonObject asset = a.toObject();
		if (asset.value("name").toString().endsWith(QStringLiteral("-Windows-Setup.exe"))) {
			installer = asset.value("browser_download_url").toString(page);
			break;
		}
	}
	if (!newer(latest, QString::fromUtf8(PLUGIN_VERSION))) {
		setStatus(text("OBSDirector.Update.UpToDate").arg(QString::fromUtf8(PLUGIN_VERSION)));
		return;
	}
	setStatus(text("OBSDirector.Update.Available").arg(latest));
	/* a version the desk chose to skip only comes up again when someone checks by hand */
	if (manual || latest != skipped)
		offer(manual);
}

void UpdateCheck::stop()
{
	stopped = true;
	held = false;
	if (box)
		box->close();
}

void UpdateCheck::obsIdle()
{
	if (stopped)
		return;
	if (held && !obs_frontend_streaming_active() && !obs_frontend_recording_active()) {
		held = false;
		offer(false);
	}
}

void UpdateCheck::offer(bool manual)
{
	if (stopped)
		return;
	/* never in the middle of a stream or recording: a note now, the question afterwards */
	if (!manual && (obs_frontend_streaming_active() || obs_frontend_recording_active())) {
		if (!held && note)
			note(text("OBSDirector.Update.Note").arg(latest));
		held = true;
		return;
	}
	if (stopped)
		return;
	/* one box at a time: Check now again brings the open one forward */
	if (box) {
		box->show();
		box->raise();
		box->activateWindow();
		return;
	}
	auto *main = static_cast<QWidget *>(obs_frontend_get_main_window());
	box = new QMessageBox(main);
	box->setWindowTitle(text("OBSDirector"));
	box->setTextFormat(Qt::PlainText);
	box->setText(text("OBSDirector.Update.Title").arg(latest));
	/* what to do, and the release's own page for what is new in it */
	box->setInformativeText(
		QStringLiteral("%1<br><a href=\"%2\">%3</a>")
			.arg(text("OBSDirector.Update.How").arg(QString::fromUtf8(PLUGIN_VERSION)).toHtmlEscaped(),
			     page.toHtmlEscaped(), text("OBSDirector.Update.WhatsNew").toHtmlEscaped()));
	if (auto *info = box->findChild<QLabel *>(QStringLiteral("qt_msgbox_informativelabel"))) {
		info->setTextFormat(Qt::RichText);
		info->setOpenExternalLinks(true);
	}
	QPushButton *download = box->addButton(text("OBSDirector.Update.Download"), QMessageBox::AcceptRole);
	QPushButton *skip = box->addButton(text("OBSDirector.Update.Skip"), QMessageBox::DestructiveRole);
	QPushButton *later = box->addButton(text("OBSDirector.Update.Later"), QMessageBox::RejectRole);
	skip->setProperty("k", "crumb"); /* the quiet choice, out of the way */
	ObsLook::dressBox(box, QStringLiteral("down"), true, download);
	box->setDefaultButton(download);
	box->setEscapeButton(later);
	box->setAttribute(Qt::WA_DeleteOnClose);
	box->setWindowModality(Qt::NonModal);
	const QString version = latest, url = installer;
	connect(box, &QMessageBox::buttonClicked, this, [this, download, skip, version, url](QAbstractButton *b) {
		if (b == download) {
			QDesktopServices::openUrl(QUrl(url));
		} else if (b == skip) {
			skipped = version;
			save();
		}
	});
	box->show();
}
