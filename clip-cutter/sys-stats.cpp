/*
OBS Director (PC app)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "sys-stats.hpp"

#include <QCoreApplication>
#include <QDir>
#include <QElapsedTimer>
#include <QFileInfo>
#include <QHash>
#include <QStorageInfo>
#include <QThread>

#ifdef Q_OS_WIN
#ifndef NOMINMAX
#define NOMINMAX
#endif
#include <windows.h>
#include <pdh.h>
#include <pdhmsg.h>
#include <psapi.h>
#include <tlhelp32.h>
#include <vector>
#endif

#include <algorithm>

struct SysStats::Impl {
	QElapsedTimer wall;
	qint64 lastWallNs = 0;
	QHash<quint32, quint64> lastCpu; /* pid -> kernel + user time, 100 ns */
	int cores = std::max(1, QThread::idealThreadCount());
#ifdef Q_OS_WIN
	PDH_HQUERY query = nullptr;
	PDH_HCOUNTER gpuCounter = nullptr;
	bool gpuPrimed = false;

	quint32 findObs()
	{
		HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
		if (snap == INVALID_HANDLE_VALUE)
			return 0;
		PROCESSENTRY32W e;
		e.dwSize = sizeof(e);
		quint32 pid = 0;
		for (BOOL ok = Process32FirstW(snap, &e); ok; ok = Process32NextW(snap, &e))
			if (_wcsicmp(e.szExeFile, L"obs64.exe") == 0 || _wcsicmp(e.szExeFile, L"obs.exe") == 0) {
				pid = e.th32ProcessID;
				break;
			}
		CloseHandle(snap);
		return pid;
	}

	void process(quint32 pid, double secs, ProcessUse &u)
	{
		HANDLE h = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, pid);
		if (!h)
			return;
		u.running = true;
		FILETIME c, x, k, us;
		if (GetProcessTimes(h, &c, &x, &k, &us)) {
			const quint64 t = (quint64(k.dwHighDateTime) << 32 | k.dwLowDateTime) +
					  (quint64(us.dwHighDateTime) << 32 | us.dwLowDateTime);
			if (lastCpu.contains(pid) && secs > 0.2)
				u.cpu = std::clamp(double(t - lastCpu.value(pid)) / 1e7 / secs / cores * 100.0, 0.0,
						   100.0);
			lastCpu[pid] = t;
		}
		PROCESS_MEMORY_COUNTERS m;
		if (GetProcessMemoryInfo(h, &m, sizeof(m)))
			u.memory = qint64(m.WorkingSetSize);
		CloseHandle(h);
	}

	/* pid -> percent of its busiest engine type, as Task Manager's GPU column */
	QHash<quint32, double> gpu()
	{
		QHash<quint32, double> out;
		if (!query) {
			if (PdhOpenQueryW(nullptr, 0, &query) != ERROR_SUCCESS) {
				query = nullptr;
				return out;
			}
			if (PdhAddEnglishCounterW(query, L"\\GPU Engine(*)\\Utilization Percentage", 0, &gpuCounter) !=
			    ERROR_SUCCESS)
				gpuCounter = nullptr;
		}
		if (!gpuCounter || PdhCollectQueryData(query) != ERROR_SUCCESS)
			return out;
		if (!gpuPrimed) { /* a rate needs two readings */
			gpuPrimed = true;
			return out;
		}
		DWORD size = 0, count = 0;
		if (PdhGetFormattedCounterArrayW(gpuCounter, PDH_FMT_DOUBLE, &size, &count, nullptr) != PDH_MORE_DATA)
			return out;
		std::vector<BYTE> buf(size);
		auto *items = reinterpret_cast<PDH_FMT_COUNTERVALUE_ITEM_W *>(buf.data());
		if (PdhGetFormattedCounterArrayW(gpuCounter, PDH_FMT_DOUBLE, &size, &count, items) != ERROR_SUCCESS)
			return out;
		QHash<QString, double> byEngine; /* "pid|engtype" -> sum */
		for (DWORD i = 0; i < count; i++) {
			/* "pid_1234_luid_0x0_0x0000D1A2_phys_0_eng_0_engtype_3D" */
			const QString name = QString::fromWCharArray(items[i].szName);
			const int p = name.indexOf("pid_"), t = name.indexOf("engtype_");
			if (p < 0 || t < 0 || items[i].FmtValue.CStatus != ERROR_SUCCESS)
				continue;
			const QString pid = name.mid(p + 4, name.indexOf('_', p + 4) - p - 4);
			byEngine[pid + "|" + name.mid(t + 8)] += items[i].FmtValue.doubleValue;
		}
		for (auto it = byEngine.constBegin(); it != byEngine.constEnd(); ++it) {
			const quint32 pid = it.key().section('|', 0, 0).toUInt();
			out[pid] = std::min(100.0, std::max(out.value(pid), it.value()));
		}
		return out;
	}
#endif
};

SysStats::SysStats() : d(std::make_unique<Impl>())
{
	d->wall.start();
}

SysStats::~SysStats()
{
#ifdef Q_OS_WIN
	if (d->query)
		PdhCloseQuery(d->query);
#endif
}

PcUse SysStats::sample(const QString &diskPath)
{
	PcUse u;
	/* the videos folder may not exist yet: measure the nearest folder above it that does */
	QDir dir(diskPath.isEmpty() ? QDir::homePath() : diskPath);
	while (!dir.exists() && !dir.isRoot())
		dir.setPath(QFileInfo(dir.absolutePath()).absolutePath());
	const QStorageInfo disk(dir.exists() ? dir.absolutePath() : QDir::homePath());
	if (disk.isValid())
		u.diskFree = disk.bytesAvailable();

	const qint64 ns = d->wall.nsecsElapsed();
	const double secs = (ns - d->lastWallNs) / 1e9;
	d->lastWallNs = ns;
#ifdef Q_OS_WIN
	const quint32 self = quint32(QCoreApplication::applicationPid());
	const quint32 obs = d->findObs();
	d->process(self, secs, u.app);
	if (obs)
		d->process(obs, secs, u.obs);
	const QHash<quint32, double> g = d->gpu();
	if (!g.isEmpty() || d->gpuPrimed) {
		u.app.gpu = g.value(self, 0);
		if (obs)
			u.obs.gpu = g.value(obs, 0);
	}
#else
	Q_UNUSED(secs);
	u.app.running = true;
#endif
	return u;
}
