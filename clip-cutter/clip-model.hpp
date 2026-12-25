/*
Clip Cutter (OBS Director)
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#pragma once

/*
 * What Clip Cutter's editor changes, and the sums behind its tools, in plain Qt (QtCore) so
 * tests/cutter-test.cpp can check them: a clip's start, end and cut-outs; the sound's outline
 * (loudest sample in every 10 ms); snapping to a pause; Tighten; silences worth cutting out; and
 * undo/redo.
 */

#include <QByteArray>
#include <QJsonArray>
#include <QJsonObject>
#include <QList>
#include <QPair>
#include <QVector>

/* one step of the outline: 10 ms */
constexpr int kPeakMs = 10;

struct ClipEdit {
	qint64 from = 0, to = 0;            /* ms in the recording */
	QList<QPair<qint64, qint64>> skips; /* cut-outs, sorted, apart, inside [from, to] */
	QString title;

	static ClipEdit fromJson(const QJsonObject &clip);
	/* the clip with this edit's times, title and cut-outs; everything else kept */
	QJsonObject applyTo(QJsonObject clip) const;
	qint64 kept() const; /* length without the cut-outs */
	bool operator==(const ClipEdit &o) const
	{
		return from == o.from && to == o.to && skips == o.skips && title == o.title;
	}
	bool operator!=(const ClipEdit &o) const { return !(*this == o); }

	/* tidies cut-outs: inside the clip, merged, at least 100 ms each */
	void tidy();
	/* cut [a, b] out; false when it would leave less than a second */
	bool cutOut(qint64 a, qint64 b);
	/* the phone's Cut out: from [head], a tenth of what is shown ([span]) but 1 to 20 s, kept
	 * inside the clip. The cut-out's index; -1 outside the clip, -2 when nothing would be left */
	int newCut(qint64 head, qint64 span);
	/* moves one side of cut-out [i] to [to], at least 0.3 s from the other and inside the clip.
	 * Its index afterwards; -2 when that would leave too little */
	int moveCut(int i, bool start, qint64 to);
	/* puts back the cut-out at [at]; false when none is there */
	bool bringBack(qint64 at);
	/* the cut-out that holds [at], or -1 */
	int skipAt(qint64 at) const;
};

/* the sound's outline: the loudest sample (0..1) of every 10 ms, starting at [startMs] */
struct Outline {
	qint64 startMs = 0;
	QVector<float> peaks;
	mutable float quietKept = 0;
	mutable qsizetype quietFor = -1; /* how many peaks quietKept is for */
	mutable qint64 quietFrom = -1;

	/* from 16-bit mono PCM at [rate] samples a second */
	void addPcm(const QByteArray &pcm, int rate, int *carry, float *carryPeak);
	qint64 endMs() const { return startMs + qint64(peaks.size()) * kPeakMs; }
	float at(qint64 ms) const;
	/* the loudest sample between two times */
	float peak(qint64 a, qint64 b) const;
	/* below this is a pause: a little above the room's quiet (its 15th loudest percent); worked out
	   once for the peaks there are, not on every call (snap runs on every mouse move) */
	float quietLevel() const;

	/* the quietest moment within [reach] ms of [ms] that sits in a pause; [ms] when none */
	qint64 snap(qint64 ms, qint64 reach) const;
	/* the edit with its quiet start and end trimmed to [lead] ms before the first sound and after
	   the last; looks at most [look] ms in */
	ClipEdit tighten(const ClipEdit &e, qint64 lead = 150, qint64 look = 4000) const;
	/* pauses of at least [minMs] inside the kept part, as [start, end] trimmed by [keep] ms each
	   side so the speech still breathes */
	QList<QPair<qint64, qint64>> silences(const ClipEdit &e, qint64 minMs = 1500, qint64 keep = 200) const;
};

class EditHistory {
public:
	void reset(const ClipEdit &e)
	{
		undoStack.clear();
		redoStack.clear();
		cur = e;
	}
	/* records [e] as the new state; nothing when it equals the current one */
	void push(const ClipEdit &e);
	bool canUndo() const { return !undoStack.isEmpty(); }
	bool canRedo() const { return !redoStack.isEmpty(); }
	ClipEdit undo();
	ClipEdit redo();
	const ClipEdit &current() const { return cur; }

private:
	QList<ClipEdit> undoStack, redoStack;
	ClipEdit cur;
};

/* 01:02:03.456 */
QString hmsMs(qint64 ms);
/* reads 1:02:03.456, 02:03.4, 75.5 or 75; -1 when it can't */
qint64 parseHms(const QString &text);
