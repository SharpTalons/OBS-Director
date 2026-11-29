/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License along
with this program. If not, see <https://www.gnu.org/licenses/>
*/

#pragma once

#include <QObject>
#include <QString>

#include <atomic>
#include <functional>
#include <string>
#include <thread>

/**
 * Takes an OBS recording's sound out into an AAC file (.m4a), with the FFmpeg that OBS itself
 * ships. OBS records AAC, so the first audio track is normally copied as it is: no re-encoding,
 * no loss, and an hour takes seconds. Any other sound (Opus, say) is encoded to AAC at 192 kb/s.
 *
 * [extractAac] does the work and is plain C++, so it can be tested on its own. [AacExport] runs one
 * at a time on its own thread and reports back on the main thread.
 */

/**
 * Writes the sound of [in] to an .m4a at [out]. [progress] gets 0..1 and returns false to stop.
 * [audioOrdinal] picks the audio stream by its place among the file's audio streams (0 = the
 * first); -1, or one the file doesn't have, takes FFmpeg's best. [usedOrdinal] says which was taken.
 */
bool extractAac(const std::string &in, const std::string &out, const std::function<bool(double)> &progress,
		std::string &error, int audioOrdinal = -1, int *usedOrdinal = nullptr);

class AacExport : public QObject {
	Q_OBJECT

public:
	explicit AacExport(QObject *parent = nullptr);
	~AacExport() override;

	/** A copy failed inside FFmpeg in this OBS session (caught): copies are then only made on request. */
	static std::atomic<bool> faulted;

	/** Whether OBS's FFmpeg is there to use (on Windows, the exact DLLs this was built for). */
	static bool available();

	bool busy() const { return running; }
	/** The recording being worked on (its file name). */
	QString file() const { return name; }
	/** Starts taking [inPath]'s sound out to [outPath]; [fileName] names it in progress reports.
	 *  [audioOrdinal] is the audio stream to take (see extractAac). */
	bool start(const QString &fileName, const QString &inPath, const QString &outPath, int audioOrdinal = -1);
	void cancel() { stop = true; }

signals:
	void progress(const QString &fileName, int percent);
	/* [sha256] (hex) and [bytes] describe the finished .m4a; [ordinal] is the audio stream taken. */
	void finished(const QString &fileName, bool ok, const QString &error, const QString &sha256, qint64 bytes,
		      int ordinal);

private:
	std::thread worker;
	std::atomic<bool> running{false};
	std::atomic<bool> stop{false};
	QString name;
};
