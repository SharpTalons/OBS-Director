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
 * What OBS and this app are using of the PC, for the strip along the bottom of the window:
 * processor and graphics card (percent of the whole PC), memory, and the free space where
 * the videos are saved. On Windows it reads the process times, the "GPU Engine" counters
 * (the ones Task Manager shows) and the working set; elsewhere only the disk is known.
 */

#include <QString>
#include <QtGlobal>

#include <memory>

struct ProcessUse {
	bool running = false;
	double cpu = -1; /* percent of all the PC's cores; -1 unknown */
	double gpu = -1; /* percent of the busiest graphics engine; -1 unknown */
	qint64 memory = -1;
};

struct PcUse {
	ProcessUse obs, app;
	qint64 diskFree = -1;
};

class SysStats {
public:
	SysStats();
	~SysStats();
	/* call every second or two: percentages are measured between two calls */
	PcUse sample(const QString &diskPath);

private:
	struct Impl;
	std::unique_ptr<Impl> d;
};
