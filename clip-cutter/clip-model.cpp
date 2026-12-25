/*
Clip Cutter (OBS Director)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#include "clip-model.hpp"

#include <QRegularExpression>
#include <QStringList>

#include <algorithm>
#include <cmath>

ClipEdit ClipEdit::fromJson(const QJsonObject &clip)
{
	ClipEdit e;
	e.from = clip.value("from").toInteger();
	e.to = clip.value("to").toInteger();
	e.title = clip.value("title").toString();
	for (const QJsonValue &v : clip.value("skips").toArray()) {
		const QJsonArray p = v.toArray();
		e.skips.append({p.at(0).toInteger(), p.at(1).toInteger()});
	}
	e.tidy();
	return e;
}

QJsonObject ClipEdit::applyTo(QJsonObject clip) const
{
	clip["from"] = from;
	clip["to"] = to;
	clip["title"] = title;
	QJsonArray s;
	for (const auto &p : skips)
		s.append(QJsonArray{p.first, p.second});
	clip["skips"] = s;
	return clip;
}

qint64 ClipEdit::kept() const
{
	qint64 k = to - from;
	for (const auto &p : skips)
		k -= p.second - p.first;
	return k;
}

void ClipEdit::tidy()
{
	QList<QPair<qint64, qint64>> in;
	for (auto p : skips) {
		p.first = std::max(p.first, from);
		p.second = std::min(p.second, to);
		if (p.second - p.first >= 100)
			in.append(p);
	}
	std::sort(in.begin(), in.end());
	skips.clear();
	for (const auto &p : in) {
		if (!skips.isEmpty() && p.first <= skips.last().second)
			skips.last().second = std::max(skips.last().second, p.second);
		else
			skips.append(p);
	}
}

bool ClipEdit::cutOut(qint64 a, qint64 b)
{
	if (a > b)
		std::swap(a, b);
	ClipEdit next = *this;
	next.skips.append({a, b});
	next.tidy();
	if (next.skips == skips || next.kept() < 1000)
		return false;
	skips = next.skips;
	return true;
}

int ClipEdit::newCut(qint64 head, qint64 span)
{
	if (head < from || head >= to)
		return -1;
	const qint64 length = std::clamp<qint64>(span / 10, 1000, 20000);
	const qint64 b = std::min(to, head + length), a = std::max(from, b - length);
	ClipEdit next = *this;
	next.skips.append({a, b});
	next.tidy();
	if (next.kept() < 1000)
		return -2;
	skips = next.skips;
	return skipAt((a + b) / 2);
}

int ClipEdit::moveCut(int i, bool start, qint64 at)
{
	if (i < 0 || i >= skips.size())
		return -1;
	const auto cut = skips[i];
	ClipEdit next = *this;
	auto &side = start ? next.skips[i].first : next.skips[i].second;
	side = start ? std::clamp(at, from, std::max(from, cut.second - 300))
		     : std::clamp(at, std::min(to, cut.first + 300), to);
	const qint64 inside = (next.skips[i].first + next.skips[i].second) / 2;
	std::sort(next.skips.begin(), next.skips.end());
	next.tidy();
	if (next.kept() < 1000)
		return -2;
	skips = next.skips;
	return skipAt(inside);
}

int ClipEdit::skipAt(qint64 at) const
{
	for (int i = 0; i < skips.size(); i++)
		if (at >= skips[i].first && at <= skips[i].second)
			return i;
	return -1;
}

bool ClipEdit::bringBack(qint64 at)
{
	const int i = skipAt(at);
	if (i < 0)
		return false;
	skips.removeAt(i);
	return true;
}

/* ---- the outline ---- */

void Outline::addPcm(const QByteArray &pcm, int rate, int *carry, float *carryPeak)
{
	const int per = std::max(1, rate * kPeakMs / 1000);
	const auto *s = reinterpret_cast<const qint16 *>(pcm.constData());
	const int n = int(pcm.size() / 2);
	for (int i = 0; i < n; i++) {
		*carryPeak = std::max(*carryPeak, std::abs(float(s[i])) / 32768.f);
		if (++*carry >= per) {
			peaks.append(std::min(1.f, *carryPeak));
			*carry = 0;
			*carryPeak = 0;
		}
	}
}

float Outline::at(qint64 ms) const
{
	const qint64 i = (ms - startMs) / kPeakMs;
	return i >= 0 && i < peaks.size() ? peaks[int(i)] : 0.f;
}

float Outline::peak(qint64 a, qint64 b) const
{
	const int i0 = int(std::clamp<qint64>((a - startMs) / kPeakMs, 0, peaks.size()));
	const int i1 = int(std::clamp<qint64>((b - startMs) / kPeakMs + 1, 0, peaks.size()));
	float p = 0;
	for (int i = i0; i < i1; i++)
		p = std::max(p, peaks[i]);
	return p;
}

float Outline::quietLevel() const
{
	if (peaks.isEmpty())
		return 0.02f;
	if (quietFor == peaks.size() && quietFrom == startMs)
		return quietKept;
	QVector<float> sorted = peaks;
	const int k = int(sorted.size() * 0.15);
	std::nth_element(sorted.begin(), sorted.begin() + k, sorted.end());
	/* the room's hum plus a little; never so high that soft speech reads as a pause */
	quietKept = std::clamp(sorted[k] * 2.f + 0.01f, 0.015f, 0.12f);
	quietFor = peaks.size();
	quietFrom = startMs;
	return quietKept;
}

qint64 Outline::snap(qint64 ms, qint64 reach) const
{
	if (peaks.isEmpty())
		return ms;
	const float quiet = quietLevel();
	qint64 best = -1;
	float bestLevel = quiet;
	for (qint64 t = ms - reach; t <= ms + reach; t += kPeakMs) {
		if (t < startMs || t >= endMs())
			continue;
		/* a pause: quiet across 60 ms either side */
		const float level = peak(t - 60, t + 60);
		if (level < bestLevel || (level == bestLevel && best >= 0 && std::abs(t - ms) < std::abs(best - ms))) {
			bestLevel = level;
			best = t;
		}
	}
	return best < 0 ? ms : best;
}

ClipEdit Outline::tighten(const ClipEdit &e, qint64 lead, qint64 look) const
{
	ClipEdit out = e;
	const float quiet = quietLevel();
	/* the first sound after the start */
	for (qint64 t = e.from; t < std::min(e.to, e.from + look); t += kPeakMs)
		if (at(t) >= quiet) {
			out.from = std::max(e.from, t - lead);
			break;
		}
	for (qint64 t = e.to; t > std::max(out.from, e.to - look); t -= kPeakMs)
		if (at(t) >= quiet) {
			out.to = std::min(e.to, t + lead);
			break;
		}
	if (out.to - out.from < 1000)
		return e;
	out.tidy();
	return out;
}

QList<QPair<qint64, qint64>> Outline::silences(const ClipEdit &e, qint64 minMs, qint64 keep) const
{
	QList<QPair<qint64, qint64>> found;
	const float quiet = quietLevel();
	qint64 runStart = -1;
	const qint64 a = std::max(e.from, startMs), b = std::min(e.to, endMs());
	for (qint64 t = a; t <= b; t += kPeakMs) {
		const bool still = t < b && at(t) < quiet && e.skipAt(t) < 0;
		if (still && runStart < 0)
			runStart = t;
		if (!still && runStart >= 0) {
			/* not at the clip's very edges: Tighten does those */
			if (t - runStart >= minMs && runStart > e.from && t < e.to)
				found.append({runStart + keep, t - keep});
			runStart = -1;
		}
	}
	return found;
}

/* ---- undo ---- */

void EditHistory::push(const ClipEdit &e)
{
	if (e == cur)
		return;
	undoStack.append(cur);
	if (undoStack.size() > 200)
		undoStack.removeFirst();
	redoStack.clear();
	cur = e;
}

ClipEdit EditHistory::undo()
{
	if (!undoStack.isEmpty()) {
		redoStack.append(cur);
		cur = undoStack.takeLast();
	}
	return cur;
}

ClipEdit EditHistory::redo()
{
	if (!redoStack.isEmpty()) {
		undoStack.append(cur);
		cur = redoStack.takeLast();
	}
	return cur;
}

/* ---- times ---- */

QString hmsMs(qint64 ms)
{
	ms = std::max<qint64>(0, ms);
	return QString("%1:%2:%3.%4")
		.arg(ms / 3600000, 2, 10, QChar('0'))
		.arg((ms / 60000) % 60, 2, 10, QChar('0'))
		.arg((ms / 1000) % 60, 2, 10, QChar('0'))
		.arg(ms % 1000, 3, 10, QChar('0'));
}

qint64 parseHms(const QString &text)
{
	static const QRegularExpression shape(
		QStringLiteral("^\\s*(?:(\\d+):)?(?:(\\d+):)?(\\d+)(?:[.,](\\d{1,3}))?\\s*$"));
	const auto m = shape.match(text);
	if (!m.hasMatch())
		return -1;
	/* with one colon the first number is minutes, with two it is hours */
	qint64 h = 0, min = 0;
	if (!m.captured(2).isEmpty()) {
		h = m.captured(1).toLongLong();
		min = m.captured(2).toLongLong();
	} else if (!m.captured(1).isEmpty()) {
		min = m.captured(1).toLongLong();
	}
	const qint64 s = m.captured(3).toLongLong();
	const QString frac = m.captured(4).leftJustified(3, '0');
	return ((h * 60 + min) * 60 + s) * 1000 + (m.captured(4).isEmpty() ? 0 : frac.toLongLong());
}
