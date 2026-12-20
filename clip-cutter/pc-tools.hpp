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
 * Two things the PC app does for OBS and the plugin:
 *  - ObsLauncher opens OBS Studio (where Windows says it is installed), for the "Open OBS"
 *    button the status line shows while OBS is closed.
 *  - PcUpdate updates OBS Director (the plugin and this app, one installer) from here: it asks
 *    GitHub for the newest release, downloads its Windows installer and runs it. OBS must be
 *    closed first, since the installer replaces the plugin OBS has loaded; this app closes
 *    itself as the installer starts, and the plugin starts it again with OBS.
 */

#include <QObject>
#include <QString>

namespace ObsLauncher {
/* obs64.exe, or empty when OBS isn't installed */
QString exe();
/* starts OBS; false if it couldn't */
bool open();
} // namespace ObsLauncher

class PcUpdate : public QObject {
	Q_OBJECT

public:
	explicit PcUpdate(QObject *parent = nullptr);
	/* the version of this app and the plugin it came with ("0.28.0") */
	static QString current();
	/* is version a newer than b */
	static bool newer(const QString &a, const QString &b);

	void check();
	/* downloads the installer and runs it; obsRunning: OBS must be closed first */
	void install(bool obsRunning);

	/* "Up to date", "0.28.1 is available", "Downloading 40%", "Couldn't check" */
	QString status() const { return statusText; }
	bool available() const { return !latest.isEmpty() && newer(latest, current()); }
	bool busy() const { return working; }

signals:
	void changed();
	/* the installer is running: the app should close so it can be replaced */
	void installing();
	/* a message for the person, e.g. "Close OBS first" */
	void tell(const QString &text);

private:
	void setStatus(const QString &s);
	QString statusText;
	QString latest;
	QString installer;
	bool working = false;
};
