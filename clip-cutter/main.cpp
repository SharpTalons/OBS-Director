/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

/*
 * OBS Director on the PC (called Clip Cutter before 0.23; the file is still clip-cutter.exe, which
 * the plugin starts): makes the real videos of the booth's clips from OBS's recordings, on the booth PC,
 * apart from OBS so a slow cut never slows the stream. The OBS Director plugin starts it (with
 * --background, into the tray) when OBS loads; it also starts with Windows so videos left over
 * get finished. One copy runs at a time: starting it again shows the first copy's window.
 */

#include "booth-lists.hpp"
#include "cutter-engine.hpp"
#include "booth-backup.hpp"
#include "main-window.hpp"
#include "ui-kit.hpp"

#include <QApplication>
#include <QDir>
#include <QFileInfo>
#include <QLocale>
#include <QMessageBox>
#include <QPushButton>
#include <QLocalServer>
#include <QLocalSocket>
#include <QLockFile>

int main(int argc, char **argv)
{
	QApplication app(argc, argv);
	QApplication::setApplicationName("Clip Cutter"); /* kept: its saved settings live under this name */
	QApplication::setOrganizationName("OBS Director");
	Kit::install(app); /* the mock-ups' look: colours, Roboto Flex, icons, light or dark as set */
	QApplication::setQuitOnLastWindowClosed(false);
	const bool background = app.arguments().contains("--background");
	const QString pipe = "obs-director-clip-cutter";

	QDir().mkpath(QFileInfo(BoothFiles::cutterLock()).absolutePath());
	QLockFile lock(BoothFiles::cutterLock());
	lock.setStaleLockTime(0);
	if (!lock.tryLock(200)) {
		/* already running: bring its window up, unless OBS started us */
		if (!background) {
			QLocalSocket s;
			s.connectToServer(pipe);
			if (s.waitForConnected(1000)) {
				s.write("show\n");
				s.waitForBytesWritten(1000);
			}
		}
		return 0;
	}

	/* a fresh install on a PC that had OBS Director: offer the newest backup before anything new is saved */
	if (BoothBackup::boothIsEmpty()) {
		const QStringList found = BoothBackup::list(BoothBackup::defaultFolder());
		if (!found.isEmpty()) {
			QMessageBox box;
			box.setWindowTitle(QObject::tr("OBS Director"));
			box.setText(QObject::tr("Put back your settings from a backup?"));
			box.setInformativeText(
				QObject::tr("This PC has a backup from %1: the settings, allowed phones and browsers, "
					    "PIN, users and their lists. Restart OBS afterwards so it sees them too.")
					.arg(QLocale().toString(QFileInfo(found.first()).lastModified(),
								QLocale::ShortFormat)));
			QPushButton *yes = box.addButton(QObject::tr("Put them back"), QMessageBox::AcceptRole);
			box.addButton(QObject::tr("Start fresh"), QMessageBox::RejectRole);
			Kit::dressBox(&box, "backup", Kit::okBg, Kit::ok, yes);
			box.exec();
			QString why;
			if (box.clickedButton() == yes && !BoothBackup::restore(found.first(), &why))
				QMessageBox::warning(nullptr, QObject::tr("Couldn't restore"), why);
		}
	}

	CutterEngine engine;
	engine.settings = CutterSettings::load();
	if (!QFileInfo::exists(CutterSettings::path()))
		engine.settings.save(); /* asked once: "Start fresh" isn't asked again */
#ifdef Q_OS_WIN
	/* shipped beside clip-cutter.exe by the installer */
	const QString here = QApplication::applicationDirPath();
	if (QFileInfo::exists(here + "/ffmpeg.exe")) {
		engine.ffmpeg = here + "/ffmpeg.exe";
		engine.ffprobe = here + "/ffprobe.exe";
	}
#endif

	MainWindow window(&engine);
	QLocalServer::removeServer(pipe);
	QLocalServer server;
	QObject::connect(&server, &QLocalServer::newConnection, &window, [&] {
		while (QLocalSocket *s = server.nextPendingConnection()) {
			QObject::connect(s, &QLocalSocket::readyRead, &window, [s, &window] {
				if (s->readAll().startsWith("show"))
					window.showFront();
				s->disconnectFromServer();
			});
			QObject::connect(s, &QLocalSocket::disconnected, s, &QObject::deleteLater);
		}
	});
	server.listen(pipe);

	if (!background)
		window.showFront();
	engine.start();
	const int code = app.exec();
	engine.stop();
	return code;
}
