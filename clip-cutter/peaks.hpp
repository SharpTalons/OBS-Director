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
 * The sound's outlines, kept as small files in the app's own folder, so a recording's waveform is
 * there as soon as it is opened. A file is named by the recording (path, size and date) and the
 * range it holds; past 200 MB the oldest go. PeakMaker makes them in the background, one at a
 * time at low priority, while the PC isn't recording, streaming or extracting.
 */

#include "clip-model.hpp"

#include <QObject>
#include <QPointer>
#include <QSet>
#include <QString>

class CutterEngine;
class QProcess;

namespace Peaks {
/* "to the end": the range of a whole recording */
constexpr qint64 kWhole = 1LL << 50;
constexpr qint64 kLimit = 200LL * 1024 * 1024;
QString folder();
/* the recording as it is now; empty when it isn't there */
QString key(const QString &recording);
/* the outline of [a, b] from what is kept; false when it isn't (a damaged file is removed) */
bool load(const QString &key, qint64 a, qint64 b, Outline *out);
/* keeps [o], which holds the sound from o.startMs to [b] */
void save(const QString &key, qint64 b, const Outline &o, qint64 limit = kLimit);
/* removes the oldest until the folder holds no more than [limit] */
void trim(qint64 limit);
} // namespace Peaks

class PeakMaker : public QObject {
public:
	explicit PeakMaker(CutterEngine *engine, QObject *parent = nullptr);
	~PeakMaker() override;
	/* looks for a listed recording with no outline yet, and makes it */
	void tick();
	bool busy() const;

private:
	void stop();
	CutterEngine *engine;
	QPointer<QProcess> proc;
	QString making;      /* the key of the one being made */
	QSet<QString> tried; /* made, or couldn't be: once each while the app runs */
	Outline outline;
	int carry = 0;
	float carryPeak = 0;
};
