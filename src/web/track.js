/*
 * OBS Director: subject tracking for Clip Studio's "Fill" crop. Finds the people in a video (MediaPipe
 * Tasks object detector, on this device only), follows one of them, and works out where the crop goes so
 * that the person's head and shoulders never leave it. The zoom isn't changed, only the crop's place.
 *
 * The maths (chooseSubject, cropPath) is pure, a port of the phone app's core/SubjectTrack.kt with the
 * same numbers. The file is three things, loaded only when first needed: a page script
 * (window.SubjectTrack), its own worker (new Worker('track.js')), and a node module for the checks.
 *
 *   const found = await SubjectTrack.find({ url, name, size }, { onProgress, signal });
 *   const subject = SubjectTrack.chooseSubject(found.looks, { width, height, durationMs, tap: { t, x, y } });  // tap optional
 *   const path = SubjectTrack.cropPath(subject, { width, height, canvasW: 9, canvasH: 16 });
 *   path.at(ms) -> { x, y }   the crop's centre, 0..1 of the picture
 *   path.rect(ms) -> { x, y, w, h }
 *   path.lost -> [{ fromMs, toMs }]   where nobody was found for over 2 s
 *   path.cuts -> [ms]                  where the picture cuts, and the crop jumps
 */
'use strict';
(function () {

/* ------------------------------------------------------------------ the numbers */

const N = Object.freeze({
	/* the finder */
	LOOK_MS: 200,        // about 5 looks a second
	MAX_SIDE: 640,       // the pictures looked at are at most this long
	MIN_SCORE: 0.35,     // the detector's "person" boxes under this are dropped
	MAX_BOXES: 8,
	BIG_H: 0.5,          // unless someone at least this tall...
	BIG_SCORE: 0.5,      // ...and this sure is found, the two ends are looked at again, larger
	TILE_SHAPE: 1.3,     // only for a picture at least this long for its width
	TILE_EDGE: 2,        // a box this close (px) to a tile's inner edge is a person cut in half
	/* linking people from look to look */
	LOST_MS: 2000,       // longer unseen than this is a loss
	GATE: 0.8,           // how far (in their own heights) a person may be from where expected
	GATE_PER_S: 0.6,     // ...and how much further for each second unseen
	SIZE_GATE: 2.0,      // the same person's height changes less than this
	START_MS: 1000,      // the subject is picked over the first second
	/* what the detector is run on (as the phone app's core/SubjectLooker.kt) */
	FULL_EVERY_MS: 1000, // once somebody is followed, the whole picture is looked at again this often
	CUT_CHANGE: 28,      // the grey values of a small picture changing this much on average is a picture cut
	REACH: 0.5,          // a person, in their own heights, can move this far each way between two looks
	SMALLEST: 160,       // the smallest square (px) looked at
	/* a picture cut: nothing is near anything that was there before */
	CUT_NEAR: 0.7,       // in heights
	CUT_NEAR_MIN: 0.15,  // in picture heights
	CUT_SIZE: 1.8,
	/* the crop's path */
	MARGIN: 0.08,        // of the crop: room to spare round head and shoulders
	DEAD: 0.05,          // of the crop: swaying this far doesn't move it
	STEP_MS: 50,         // the path's own samples
	STILL_MS: 1500,      // standing at least this long holds the crop dead still
	STILL_DRIFT: 0.6,    // of DEAD: more drift than this between halves is walking
	SMOOTH_R: 10,        // samples each side in the smoothing
	SMOOTH_PASSES: 2,
	GLIDE_MS: 1000,      // the way over to where they come back takes at least this long
	GLIDE_SPEED: 0.5,    // ... and longer, so that it is never quicker than this (picture widths or heights a second)
	/* a finder that says nothing for this long, with the page in sight, has failed; the first loading takes longer */
	QUIET_MS: 60000,
	LOAD_MS: 120000,
});

/* ------------------------------------------------------------------ choosing the subject */

/* A port of core/SubjectTrack.kt as it was. The phone app is ahead now (it knows people by their looks and takes out the camera's movement); the path's sums are still the same. */

const cx = (b) => b.x + b.w / 2;
const cy = (b) => b.y + b.h / 2;
const clamp = (v, a, b) => (v < a ? a : v > b ? b : v);
/** The first of [list] with the smallest [of]. */
const least = (list, of) => { let best = null, m = Infinity; for (const v of list) { const s = of(v); if (s < m) { m = s; best = v; } } return best; };

function overlap(a, b) {
	const w = Math.min(a.x + a.w, b.x + b.w) - Math.max(a.x, b.x), h = Math.min(a.y + a.h, b.y + b.h) - Math.max(a.y, b.y);
	return w <= 0 || h <= 0 ? 0 : w * h;
}
function iou(a, b) {
	const o = overlap(a, b);
	return o ? o / (a.w * a.h + b.w * b.h - o) : 0;
}

/** Distance between two middles, in picture heights. */
const apart = (a, b, aspect) => Math.hypot((cx(a) - cx(b)) * aspect, cy(a) - cy(b));
const ratio = (a, b) => Math.max(a.h, b.h) / Math.max(1e-6, Math.min(a.h, b.h));
const near = (a, b, aspect) => ratio(a, b) < N.CUT_SIZE && (iou(a, b) > 0.05 || apart(a, b, aspect) < Math.max(N.CUT_NEAR * Math.max(a.h, b.h), N.CUT_NEAR_MIN));

/** The looks split where the picture cuts: all of this look and the next are away from all just before. */
function split(looks, aspect) {
	const out = [];
	let from = 0, before = []; // the last second's looks with someone in them
	for (let i = 0; i < looks.length; i++) {
		const l = looks[i];
		if (!l.boxes.length) continue;
		before = before.filter((b) => l.t - b.t <= N.START_MS);
		const old = before.flatMap((b) => b.boxes);
		const jumped = (x) => !x.boxes.some((b) => old.some((o) => near(o, b, aspect)));
		const next = looks[i + 1];
		if (old.length && jumped(l) && (!next || !next.boxes.length || jumped(next))) {
			out.push(looks.slice(from, i));
			from = i;
			before = [];
		}
		before.push(l);
	}
	out.push(looks.slice(from));
	return out;
}

const prominence = (b) => b.w * b.h * (1 - Math.abs(cx(b) - 0.5));

/**
 * Follows one person through [looks] (in either direction of time). Everyone is linked at once, so someone
 * crossing keeps their own track and doesn't take over the subject's. [start] picks the subject in the first
 * look; null picks the biggest, most central one. Returns [[t, box]].
 */
function follow(looks, aspect, start) {
	let walkers = [];
	const matched = []; // for each look, who was matched to what
	for (const l of looks) {
		walkers = walkers.filter((p) => Math.abs(l.t - p.t) <= N.LOST_MS);
		const pairs = [];
		walkers.forEach((p, wi) => {
			const dt = Math.abs(l.t - p.t) / 1000, ahead = Math.min(dt, 1);
			const want = { x: p.box.x + p.vx * ahead, y: p.box.y + p.vy * ahead, w: p.box.w, h: p.box.h };
			l.boxes.forEach((b, bi) => {
				const d = apart(want, b, aspect) / Math.max(p.box.h, 0.1);
				if (d > N.GATE + N.GATE_PER_S * dt || ratio(p.box, b) > N.SIZE_GATE) return;
				pairs.push([d + Math.abs(Math.log(b.h / p.box.h)) + (1 - iou(want, b)), wi, bi]);
			});
		});
		pairs.sort((a, b) => a[0] - b[0] || a[1] - b[1] || a[2] - b[2]);
		const usedW = new Set(), usedB = new Set(), now = [];
		for (const [, wi, bi] of pairs) {
			if (usedW.has(wi) || usedB.has(bi)) continue;
			usedW.add(wi); usedB.add(bi);
			const p = walkers[wi], b = l.boxes[bi], dt = Math.abs(l.t - p.t) / 1000;
			if (dt > 0) {
				p.vx = 0.5 * p.vx + 0.5 * (cx(b) - cx(p.box)) / dt;
				p.vy = 0.5 * p.vy + 0.5 * (cy(b) - cy(p.box)) / dt;
			}
			p.box = b; p.t = l.t;
			now.push([p, b]);
		}
		l.boxes.forEach((b, bi) => {
			if (usedB.has(bi)) return;
			const p = { box: b, t: l.t, born: l.t, vx: 0, vy: 0 };
			walkers.push(p);
			now.push([p, b]);
		});
		matched.push(now);
	}

	const first = looks.findIndex((l) => l.boxes.length);
	if (first < 0) return [];
	const t0 = looks[first].t;
	let who = null;
	if (start) who = matched[first].find((m) => m[1] === start)[0];
	else {
		const sum = new Map();
		for (let i = first; i < looks.length && Math.abs(looks[i].t - t0) <= N.START_MS; i++)
			for (const [p, b] of matched[i]) sum.set(p, (sum.get(p) || 0) + prominence(b));
		who = least(sum.keys(), (p) => -sum.get(p));
	}

	/* if the chosen one only appears a little later in that second, the track starts there */
	const out = [];
	let last = null, lastT = 0;
	for (let i = first; i < looks.length; i++) {
		const t = looks[i].t;
		let mine = (matched[i].find((m) => m[0] === who) || [])[1];
		if (!mine && last) {
			const gap = Math.abs(t - lastT);
			/* within the loss, only someone who has just appeared can be the subject again */
			const best = least(matched[i].filter(([p, b]) => ratio(last, b) <= N.SIZE_GATE && (gap > N.LOST_MS ||
				(Math.abs(p.born - lastT) > 0 && Math.abs(p.born - t0) > Math.abs(lastT - t0) && apart(last, b, aspect) / Math.max(last.h, 0.1) <= 1.5 + gap / 1000))),
				([, b]) => apart(last, b, aspect) / Math.max(last.h, 0.1) + Math.abs(Math.log(b.h / last.h)));
			if (best) [who, mine] = best;
		}
		if (mine) {
			out.push([t, mine]);
			last = mine;
			lastT = t;
		}
	}
	return out;
}

/**
 * The person to follow in each shot (between two picture cuts). [looks]: [{ t, boxes: [{ x, y, w, h, score }] }].
 * [width], [height]: the picture's size; [durationMs]: the video's length; [tap]: { t, x, y } the person tapped,
 * followed both ways within that shot, else the biggest and most central of the first second.
 * Returns { durationMs, shots: [{ fromMs, toMs, seen: [[t, box]] }] }.
 */
function chooseSubject(looks, { width = 16, height = 9, durationMs, tap = null } = {}) {
	const aspect = width / height;
	const sorted = looks.slice().sort((a, b) => a.t - b.t);
	const end = durationMs === undefined ? (sorted.length ? sorted[sorted.length - 1].t : 0) : durationMs;
	const parts = split(sorted, aspect);
	const starts = parts.map((p, i) => (i ? Math.trunc((parts[i - 1][parts[i - 1].length - 1].t + p[0].t) / 2) : 0));
	const shots = parts.map((part, i) => {
		const from = starts[i], to = i + 1 < parts.length ? starts[i + 1] : Math.max(end, from);
		let seen = null;
		if (tap && tap.t >= from && (tap.t < to || i === parts.length - 1)) {
			const found = least(part.map((l, at) => at).filter((at) => part[at].boxes.length), (at) => Math.abs(part[at].t - tap.t));
			if (found !== null) {
				const boxes = part[found].boxes;
				const inside = boxes.filter((b) => tap.x >= b.x && tap.x <= b.x + b.w && tap.y >= b.y && tap.y <= b.y + b.h);
				const chosen = least(inside, (b) => b.w * b.h) || least(boxes, (b) => Math.hypot((cx(b) - tap.x) * aspect, cy(b) - tap.y));
				const on = follow(part.slice(found), aspect, chosen);
				const back = follow(part.slice(0, found + 1).reverse(), aspect, chosen);
				seen = back.reverse().filter((s) => s[0] < part[found].t).concat(on);
			}
		}
		return { fromMs: from, toMs: to, seen: seen || follow(part, aspect, null) };
	});
	return { durationMs: end, shots };
}

/* ------------------------------------------------------------------ the crop's path */

/** The share of the picture's width and height that "Fill" keeps on a canvas of this shape. */
function cropSize(width, height, canvasW, canvasH) {
	const picture = width / height, canvas = canvasW / canvasH;
	return { w: Math.min(1, canvas / picture), h: Math.min(1, picture / canvas) };
}

/**
 * One direction of one shot's path. [size] is the crop's share of the picture that way. Where the person is lost, the crop
 * stays where they were and then goes over to where they come back, so that it is there when they are: each stretch they
 * are seen in is worked out on its own, and the way from one to the next is laid between.
 */
function axis(shot, times, size, before, across) {
	const n = times.length;
	if (size >= 1 - 1e-9) return new Float64Array(n).fill(0.5);
	const low = size / 2, high = 1 - size / 2, seen = shot.seen;
	if (!seen.length) return new Float64Array(n).fill(clamp(before, low, high));

	/* the stretches without a loss between their sightings */
	const runs = [];
	let from = 0;
	for (let i = 1; i <= seen.length; i++) if (i === seen.length || seen[i][0] - seen[i - 1][0] > N.LOST_MS) {
		runs.push(seen.slice(from, i));
		from = i;
	}
	const out = new Float64Array(n);
	let end = -1; // the last sample laid
	runs.forEach((run, k) => {
		const first = run[0][0], last = run[run.length - 1][0];
		/* the samples of this run: from the one at or before the first sighting to the one at or after the last */
		let a = k === 0 && first - shot.fromMs <= N.LOST_MS ? 0 : clamp(Math.trunc((first - shot.fromMs) / N.STEP_MS), 0, n - 1);
		const b = k === runs.length - 1 && shot.toMs - last <= N.LOST_MS ? n - 1 : clamp(Math.ceil((last - shot.fromMs) / N.STEP_MS), a, n - 1);
		a = Math.min(Math.max(a, end + 1), b);
		const here = through(run, times.subarray(a, b + 1), size, across);
		if (end < 0) out.fill(here[0], 0, a);
		else glide(out, times, end, a, here[0]);
		out.set(here, a);
		end = b;
	});
	out.fill(out[end], end + 1, n);
	return out;
}

/** From the sample [from] to the sample [to], where the crop is at [value]: still, then over, easing in and out. */
function glide(out, times, from, to, value) {
	if (to <= from + 1) return;
	const was = out[from];
	/* (an eased way is 1.5 times as quick at its middle as on average) */
	const takes = Math.min(Math.max(N.GLIDE_MS, 1500 * Math.abs(value - was) / N.GLIDE_SPEED), times[to] - times[from]);
	for (let i = from + 1; i < to; i++) {
		const u = clamp((times[i] - (times[to] - takes)) / takes, 0, 1);
		out[i] = was + (value - was) * u * u * (3 - 2 * u);
	}
}

/** The path through [times] while the person is seen ([seen], with no loss in it). */
function through(seen, times, size, across) {
	const n = times.length, low = size / 2, high = 1 - size / 2;

	/* where the middle may be with this box in the picture: head and shoulders inside, with room */
	const bounds = (b) => {
		const from = across ? b.x + 0.2 * b.w : b.y, to = across ? b.x + 0.8 * b.w : b.y + b.h / 3;
		let lo = to + N.MARGIN * size - size / 2, hi = from - N.MARGIN * size + size / 2;
		if (lo > hi) lo = hi = across ? (from + to) / 2 : hi; // too big for the crop: the middle across, the top of the head downwards
		return [clamp(lo, low, high), clamp(hi, low, high)];
	};

	/* the box at any moment: evenly between the looks; held where it was through a loss */
	let at = 0;
	const boxAt = (t) => {
		while (at + 1 < seen.length && seen[at + 1][0] <= t) at++;
		const [ta, a] = seen[at];
		if (t <= ta || at + 1 >= seen.length) return a;
		const [tb, b] = seen[at + 1];
		const f = (t - ta) / (tb - ta);
		return { x: a.x + (b.x - a.x) * f, y: a.y + (b.y - a.y) * f, w: a.w + (b.w - a.w) * f, h: a.h + (b.h - a.h) * f };
	};
	const hardLo = new Float64Array(n).fill(low), hardHi = new Float64Array(n).fill(high);
	const softLo = new Float64Array(n), softHi = new Float64Array(n), aim = new Float64Array(n);
	const limit = (i, [lo, hi]) => { hardLo[i] = Math.max(hardLo[i], lo); hardHi[i] = Math.min(hardHi[i], hi); };
	let k = 0; // the next sighting not yet passed
	for (let i = 0; i < n; i++) {
		const t = times[i], b = boxAt(t), two = bounds(b), [lo, hi] = two;
		/* this sample's limits also hold for the steps on each side of it */
		limit(i, two);
		if (i > 0) limit(i - 1, two);
		if (i + 1 < n) limit(i + 1, two);
		/* a sighting between two samples limits both */
		for (; k < seen.length && seen[k][0] <= t; k++) {
			if (i > 0 && seen[k][0] > times[i - 1]) {
				const two = bounds(seen[k][1]);
				limit(i - 1, two);
				limit(i, two);
			}
		}
		aim[i] = clamp(clamp(across ? cx(b) : cy(b), low, high), lo, hi);
		softLo[i] = Math.max(lo, aim[i] - N.DEAD * size);
		softHi[i] = Math.min(hi, aim[i] + N.DEAD * size);
	}
	for (let i = 0; i < n; i++) {
		if (hardLo[i] > hardHi[i]) hardLo[i] = hardHi[i] = (hardLo[i] + hardHi[i]) / 2;
		softLo[i] = clamp(softLo[i], hardLo[i], hardHi[i]);
		softHi[i] = clamp(softHi[i], hardLo[i], hardHi[i]);
	}

	holdStill(softLo, softHi, aim, N.DEAD * size);
	let path = taut(softLo, softHi);
	for (let pass = 0; pass < N.SMOOTH_PASSES; pass++) {
		path = smooth(smooth(path));
		for (let i = 0; i < n; i++) path[i] = clamp(path[i], hardLo[i], hardHi[i]);
	}
	return path;
}

/** Where the person stands about for a while, narrows the way to one value: the crop doesn't stir. */
function holdStill(lo, hi, aim, dead) {
	const n = lo.length;
	for (let i = 0; i < n;) {
		let a = lo[i], b = hi[i], j = i + 1;
		for (; j < n && Math.max(a, lo[j]) <= Math.min(b, hi[j]); j++) {
			a = Math.max(a, lo[j]);
			b = Math.min(b, hi[j]);
		}
		/* a run as long as the whole shot is still however short */
		if ((j - i) * N.STEP_MS >= N.STILL_MS || (i === 0 && j === n)) {
			const half = Math.trunc((j - i) / 2);
			let first = 0, second = 0;
			for (let m = 0; m < half; m++) {
				first += aim[i + m];
				second += aim[j - half + m];
			}
			if (half === 0 || Math.abs(second - first) / half <= N.STILL_DRIFT * dead) {
				const sorted = aim.slice(i, j).sort();
				const v = clamp(sorted[Math.trunc(sorted.length / 2)], a, b);
				lo.fill(v, i, j);
				hi.fill(v, i, j);
			}
		}
		i = j;
	}
}

/** The shortest way through the tube [lo]..[hi]: straight wherever it can be, turning only at its sides. */
function taut(lo, hi) {
	const n = lo.length, out = new Float64Array(n);
	/* the start: level for as long as one value fits */
	let a = lo[0], b = hi[0], aAt = 0, bAt = 0, j = 1;
	for (; j < n && lo[j] <= b && hi[j] >= a; j++) {
		if (lo[j] >= a) { a = lo[j]; aAt = j; }
		if (hi[j] <= b) { b = hi[j]; bAt = j; }
	}
	if (j === n) return out.fill((a + b) / 2);
	let i0 = lo[j] > b ? bAt : aAt, y0 = lo[j] > b ? b : a;
	out.fill(y0, 0, i0 + 1);
	const line = (to, slope) => { for (let m = i0 + 1; m <= to; m++) out[m] = y0 + slope * (m - i0); };
	while (i0 < n - 1) {
		let sMin = -Infinity, sMax = Infinity, minAt = i0, maxAt = i0, turned = false;
		for (j = i0 + 1; j < n; j++) {
			const down = (lo[j] - y0) / (j - i0), up = (hi[j] - y0) / (j - i0);
			if (down > sMax) { // must climb more than allowed so far: turn at the roof
				line(maxAt, sMax);
				i0 = maxAt;
				y0 = hi[maxAt];
				turned = true;
				break;
			}
			if (up < sMin) {
				line(minAt, sMin);
				i0 = minAt;
				y0 = lo[minAt];
				turned = true;
				break;
			}
			if (down >= sMin) { sMin = down; minAt = j; }
			if (up <= sMax) { sMax = up; maxAt = j; }
		}
		if (!turned) {
			line(n - 1, Math.max(sMin, Math.min(sMax, 0)));
			break;
		}
	}
	return out;
}

function smooth(v) {
	const n = v.length, out = new Float64Array(n);
	for (let i = 0; i < n; i++) {
		const here = v[i];
		let sum = 0; // of differences, so that a level stretch stays exactly level
		for (let j = i - N.SMOOTH_R; j <= i + N.SMOOTH_R; j++) sum += v[j < 0 ? 0 : j >= n ? n - 1 : j] - here;
		out[i] = here + sum / (2 * N.SMOOTH_R + 1);
	}
	return out;
}

/**
 * Where the crop goes. [subject]: chooseSubject's answer; [width], [height]: the picture; [canvasW],
 * [canvasH]: the canvas shape. At a cut it jumps.
 */
function cropPath(subject, { width, height, canvasW, canvasH }) {
	const crop = cropSize(width, height, canvasW, canvasH);
	const lost = [];
	const lose = (from, to) => {
		if (to - from <= N.LOST_MS) return;
		const last = lost[lost.length - 1];
		if (last && last.toMs >= from) last.toMs = to;
		else lost.push({ fromMs: from, toMs: to });
	};
	for (const s of subject.shots) {
		if (!s.seen.length) { lose(s.fromMs, s.toMs); continue; }
		lose(s.fromMs, s.seen[0][0]);
		for (let i = 1; i < s.seen.length; i++) lose(s.seen[i - 1][0], s.seen[i][0]);
		lose(s.seen[s.seen.length - 1][0], s.toMs);
	}
	let lastX = 0.5, lastY = 0.5;
	const parts = subject.shots.map((s) => {
		const n = Math.ceil((s.toMs - s.fromMs) / N.STEP_MS) + 1;
		const times = new Float64Array(n);
		for (let i = 0; i < n; i++) times[i] = Math.min(s.fromMs + i * N.STEP_MS, s.toMs);
		const x = axis(s, times, crop.w, lastX, true), y = axis(s, times, crop.h, lastY, false);
		lastX = x[n - 1];
		lastY = y[n - 1];
		return { fromMs: s.fromMs, times, x, y };
	});
	const at = (ms) => {
		let a = 0, b = parts.length - 1;
		while (a < b) { const m = (a + b + 1) >> 1; if (parts[m].fromMs <= ms) a = m; else b = m - 1; }
		const { fromMs, times, x, y } = parts[a], n = times.length;
		if (ms <= times[0]) return { x: x[0], y: y[0] };
		if (ms >= times[n - 1]) return { x: x[n - 1], y: y[n - 1] };
		const i = Math.min(n - 2, Math.floor((ms - fromMs) / N.STEP_MS)), f = (ms - times[i]) / (times[i + 1] - times[i]);
		return { x: x[i] + (x[i + 1] - x[i]) * f, y: y[i] + (y[i + 1] - y[i]) * f };
	};
	const rect = (ms) => { const c = at(ms); return { x: c.x - crop.w / 2, y: c.y - crop.h / 2, w: crop.w, h: crop.h }; };
	return { cropW: crop.w, cropH: crop.h, at, rect, lost, cuts: parts.slice(1).map((p) => p.fromMs) };
}

/** The boxes of one look, from the whole picture and its tiles, each person once. */
function merge(boxes) {
	const kept = [];
	for (const b of boxes.slice().sort((p, q) => q.score - p.score)) {
		if (!kept.some((k) => iou(k, b) > 0.5 || (overlap(k, b) / Math.min(k.w * k.h, b.w * b.h) > 0.8 && ratio(k, b) < 1.3))) kept.push(b);
	}
	return kept;
}

/* ------------------------------------------------------------------ what the detector is run on */

/*
 * As the phone app's core/SubjectLooker.kt was; the phone is ahead now. A full look is the whole picture and, for people
 * far off, two square halves of it. Once somebody is followed, most looks are one run on a square round where they were: a
 * full look is made only in the first second, about once a second, at a hard cut of the picture, and at once when the single
 * run doesn't find them. Boxes here are in pixels of the [w] x [h] picture.
 *
 * In three steps, so two pictures can be on their way at once: [plan] as a picture is taken, [run] where the detector is,
 * [take] with the answers in the pictures' order. Step by step, in turn, it does just what the phone does.
 */
const looker = (w, h) => ({ w, h, started: -1, fullAt: 0, lookedAt: 0, before: null, them: null, seenAt: 0, epoch: 0 });

const hardCut = (a, b) => a.length === b.length && a.length > 0 && a.reduce((sum, v, i) => sum + Math.abs(v - b[i]), 0) / a.length > N.CUT_CHANGE;

/** What to do with the picture at [t] ms; [thumb]: it as a few grey values (0..255), to tell when it cuts. */
function plan(l, t, thumb) {
	if (l.started < 0 || t < l.lookedAt) { l.started = t; l.them = null; l.epoch++; }
	const cut = !!l.before && hardCut(l.before, thumb);
	l.before = thumb;
	l.lookedAt = t;
	/* gone at a cut, or too long to be where they were */
	if (cut || (l.them && t - l.seenAt > N.LOST_MS)) { l.them = null; l.epoch++; }
	const due = cut || t - l.started <= N.START_MS || t - l.fullAt >= N.FULL_EVERY_MS;
	if (due) l.fullAt = t;
	return { t, due, them: l.them, seenAt: l.seenAt, epoch: l.epoch, w: l.w, h: l.h };
}

/** Two squares [left, top, width, height] at the ends of a long picture: a small person is twice as big in them. */
function tiles(w, h) {
	const side = Math.min(w, h);
	if (Math.max(w, h) < side * N.TILE_SHAPE) return [];
	return w > h ? [[0, 0, side, side], [w - side, 0, side, side]] : [[0, 0, side, side], [0, h - side, side, side]];
}
/** A box ending at a part's inner edge is part of someone; the other looks have them whole. */
const cutByTile = (b, [left, top, width, height], w, h) => (left > 0 && b.x <= left + N.TILE_EDGE) || (left + width < w && b.x + b.w >= left + width - N.TILE_EDGE) ||
	(top > 0 && b.y <= top + N.TILE_EDGE) || (top + height < h && b.y + b.h >= top + height - N.TILE_EDGE);

/** The square looked at for someone at [b]: all of them, and REACH round them. */
function lookWindow(b, w, h) {
	/* large already: the whole picture is as close a look as they need */
	if (b.h >= N.BIG_H * h) return [0, 0, w, h];
	const short = Math.min(w, h), side = clamp(Math.round(Math.max(b.h * (1 + 2 * N.REACH), b.w + 2 * N.REACH * b.h)), Math.min(N.SMALLEST, short), short);
	return [clamp(Math.round(cx(b) - side / 2), 0, w - side), clamp(Math.round(cy(b) - side / 2), 0, h - side), side, side];
}

/** Of [found], who is where [was] was: the nearest of about their size, within reach. */
function nearest(found, was, t, seenAt, h) {
	const gate = N.GATE + N.GATE_PER_S * (t - seenAt) / 1000;
	const fit = found.filter((b) => Math.max(b.h, was.h) / Math.max(1, Math.min(b.h, was.h)) <= N.SIZE_GATE)
		.map((b) => [b, Math.hypot(cx(b) - cx(was), cy(b) - cy(was)) / Math.max(was.h, 0.1 * h)]).filter((x) => x[1] <= gate);
	const best = least(fit, (x) => x[1]);
	return best ? best[0] : null;
}

/** The detector run as [job] says: [detect](part) gives the people in that part, in its own pixels. */
function run(job, detect) {
	const { t, due, them, seenAt, w, h } = job;
	let runs = 0;
	const at = (part) => { runs++; return detect(part).map((b) => ({ x: b.x + part[0], y: b.y + part[1], w: b.w, h: b.h, score: b.score })); };
	const full = () => {
		let found = at([0, 0, w, h]);
		/* someone filling much of the frame needs no closer look; a small figure far off does */
		if (!found.some((b) => b.h >= N.BIG_H * h && b.score >= N.BIG_SCORE))
			for (const tile of tiles(w, h)) found = found.concat(at(tile).filter((b) => !cutByTile(b, tile, w, h)));
		return merge(found);
	};
	if (!due && them) {
		const part = lookWindow(them, w, h), found = merge(at(part).filter((b) => !cutByTile(b, part, w, h)));
		const again = nearest(found, them, t, seenAt, h);
		if (again) return { found, again, full: false, runs };
		return { found: full(), full: true, runs };
	}
	/* nobody to follow: the whole picture, once, until the next full look */
	if (!due) return { found: merge(at([0, 0, w, h])), full: false, runs };
	return { found: full(), full: true, runs };
}

/** The answer of [job] taken in: who is followed now. Gives the look, in fractions of the picture. */
function take(l, job, result) {
	const { t } = job, { w, h } = l;
	const follow = (b) => { if (job.epoch === l.epoch) { l.them = b; l.seenAt = t; } };
	if (result.full) {
		l.fullAt = Math.max(l.fullAt, t);
		const was = l.them, again = was && job.epoch === l.epoch ? nearest(result.found, was, t, l.seenAt, h) : null;
		/* in the first second (and with nobody yet) the biggest, most central one, as the path picks them */
		if (again && t - l.started > N.START_MS) follow(again);
		else if (!was || t - l.started <= N.START_MS) {
			const best = least(result.found, (b) => -(b.w * b.h * (1 - Math.abs(cx(b) / w - 0.5))));
			if (best) follow(best);
		}
	} else if (result.again) follow(result.again);
	const r = (v) => Math.round(v * 10000) / 10000;
	return { t, boxes: result.found.map((b) => {
		const x = clamp(b.x / w, 0, 1), y = clamp(b.y / h, 0, 1);
		return { x: r(x), y: r(y), w: r(clamp(b.w / w, 0, 1 - x)), h: r(clamp(b.h / h, 0, 1 - y)), score: r(b.score) };
	}) };
}

/* ------------------------------------------------------------------ stretches of a video */

/** [ranges] ([from, to] in ms) in order, those that touch or nearly do made one. */
function joined(ranges) {
	const out = [];
	for (const [from, to] of ranges.slice().sort((a, b) => a[0] - b[0])) {
		const last = out[out.length - 1];
		if (last && from <= last[1] + N.LOOK_MS) last[1] = Math.max(last[1], to);
		else out.push([from, to]);
	}
	return out;
}
/** The stretches of [need] not in [covered]; slivers shorter than a look are nothing. */
function missing(need, covered) {
	const out = [];
	for (const [from, to] of joined(need)) {
		let at = from;
		for (const [a, b] of covered) {
			if (b <= at || a >= to) continue;
			if (a - at >= N.LOOK_MS) out.push([at, a]);
			at = Math.max(at, b);
		}
		if (to - at >= N.LOOK_MS) out.push([at, to]);
	}
	return out;
}

/* ------------------------------------------------------------------ over a Clip Studio project */

/* As the phone app's core/SubjectPlan.kt: what the crop, the picture's marks and the timeline say for one video file. */
const NEAR_MS = 600, GLIDE_HALF = 500;

/**
 * The crop's path in a video, from what is known so far. [known]: { looks, covered, width, height }; [follows]: the people
 * chosen by a tap, [{ fromMs (from where on: a part's start), atMs, x, y }]. Gives { path, shots, lost, covered }.
 */
function planTrack(known, canvasW, canvasH, follows = []) {
	const { looks, covered, width, height } = known;
	const durationMs = Math.max(covered.reduce((m, c) => Math.max(m, c[1]), 0), looks.reduce((m, l) => Math.max(m, l.t), 0));
	const sorted = looks.slice().sort((a, b) => a.t - b.t), with_ = (tap) => chooseSubject(sorted, { width, height, durationMs, tap });
	const subject = with_(null);
	let shots = subject.shots;
	for (const f of follows) {
		const i = shots.findIndex((s, n) => f.atMs >= s.fromMs && (f.atMs < s.toMs || n === shots.length - 1));
		if (i < 0) continue;
		const theirs = (with_({ t: f.atMs, x: f.x, y: f.y }).shots[i] || {}).seen;
		if (!theirs) continue;
		/* the person before is left a moment early and the new one taken a moment late: the crop goes over, it doesn't jump */
		const shot = shots[i], half = f.fromMs - shot.fromMs < GLIDE_HALF ? 0 : GLIDE_HALF;
		const seen = shot.seen.filter((x) => x[0] < f.fromMs - half).concat(theirs.filter((x) => x[0] >= f.fromMs + half));
		shots = shots.map((s, n) => (n === i ? Object.assign({}, s, { seen }) : s));
	}
	const path = cropPath({ durationMs, shots }, { width, height, canvasW, canvasH });
	const lost = [];
	for (const l of path.lost) for (const [a, b] of covered) { const from = Math.max(l.fromMs, a), to = Math.min(l.toMs, b); if (to - from > 200) lost.push([from, to]); }
	return { path, shots, lost, covered };
}

/** Who is followed at [t], in fractions of the picture; null when nobody is known to be there. */
function subjectAt(track, t) {
	const shot = track.shots.find((s) => t >= s.fromMs && t < s.toMs) || track.shots[track.shots.length - 1], seen = shot ? shot.seen : [];
	if (!seen.length) return null;
	const i = seen.findIndex((x) => x[0] >= t);
	if (i >= 0 && seen[i][0] === t) return seen[i][1];
	const a = i < 0 ? seen[seen.length - 1] : seen[i - 1], b = i < 0 ? null : seen[i];
	if (!a) return b[0] - t <= NEAR_MS ? b[1] : null;
	if (!b) return t - a[0] <= NEAR_MS ? a[1] : null;
	if (b[0] - a[0] > N.LOST_MS) return t - a[0] <= NEAR_MS ? a[1] : b[0] - t <= NEAR_MS ? b[1] : null;
	const f = (t - a[0]) / (b[0] - a[0]), mix = (p, q) => p + (q - p) * f;
	return { x: mix(a[1].x, b[1].x), y: mix(a[1].y, b[1].y), w: mix(a[1].w, b[1].w), h: mix(a[1].h, b[1].h) };
}
const lookedAt = (track, t) => track.covered.some(([a, b]) => t >= a && t <= b);

/** What the picture says at [t]: nobody found here, else where the person followed is in the frame (0..1), if known. */
function mark(track, t) {
	if (!track || !lookedAt(track, t)) return { lost: false, box: null };
	if (track.lost.some(([a, b]) => t > a && t < b)) return { lost: true, box: null };
	const b = subjectAt(track, t);
	if (!b) return { lost: false, box: null };
	const r = track.path.rect(t), x = clamp((b.x - r.x) / r.w, 0, 1), y = clamp((b.y - r.y) / r.h, 0, 1);
	const w = clamp((b.x + b.w - r.x) / r.w, 0, 1) - x, h = clamp((b.y + b.h - r.y) / r.h, 0, 1) - y;
	return { lost: false, box: w > 0.01 && h > 0.01 ? { x, y, w, h } : null };
}

/** The stretches of the project's time (its [parts] end to end) where nobody is found. */
function lostSpans(parts, track) {
	const out = [];
	let at = 0;
	for (const p of parts) {
		for (const [from, to] of track ? track.lost : []) { const a = Math.max(from, p.fromMs), b = Math.min(to, p.toMs); if (b > a) out.push([at + a - p.fromMs, at + b - p.fromMs]); }
		at += p.toMs - p.fromMs;
	}
	return out;
}

/**
 * A tap at ([fx], [fy]) of the frame at [t] of the file, in the part starting at [partFromMs]: the person there, to follow
 * from that part's start on; null when nobody but the one already followed is under the finger.
 */
function tapped(known, track, partFromMs, t, fx, fy) {
	const r = track.path.rect(t), x = r.x + fx * r.w, y = r.y + fy * r.h;
	const inside = (b) => x >= b.x && x <= b.x + b.w && y >= b.y && y <= b.y + b.h;
	const look = least(known.looks.filter((l) => Math.abs(l.t - t) <= 1000 && l.boxes.some(inside)), (l) => Math.abs(l.t - t));
	if (!look) return null;
	const who = least(look.boxes.filter(inside), (b) => b.w * b.h), now = subjectAt(track, look.t);
	if (now && iou(now, who) > 0.5) return null;
	return { fromMs: partFromMs, atMs: look.t, x, y };
}
/** [follows] with [f] added: what was chosen from there on is replaced. */
const followed = (follows, f) => follows.filter((x) => x.fromMs < f.fromMs).concat([f]);

/* The stretches a project's parts use, a little more at each end. */
const needs = (parts) => joined(parts.map((p) => [Math.max(0, p.fromMs - 500), p.toMs + 500]));
/** Whether there is anybody at all in what the parts use. */
const anyone = (parts, looks) => parts.some((p) => looks.some((l) => l.boxes.length && l.t >= p.fromMs - 500 && l.t <= p.toMs + 500));

/* ------------------------------------------------------------------ finding the people */

const FILES = {
	loader: 'track/vision_wasm_internal.js',
	wasm: 'track/vision_wasm_internal.wasm',
	library: 'track/vision_bundle.js',
	model: 'track/efficientdet_lite0_int8.tflite',
};

/** Can this browser do it? { ok, why }. Plain http is enough: nothing here needs a secure page. */
function can() {
	/* the smallest module using SIMD, which the library's wasm needs */
	const simd = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 96, 0, 1, 123, 3, 2, 1, 0, 10, 10, 1, 8, 0, 65, 0, 253, 15, 253, 98, 11]);
	const ok = typeof WebAssembly === 'object' && WebAssembly.validate(simd) && typeof Worker === 'function' &&
		typeof createImageBitmap === 'function' && typeof OffscreenCanvas === 'function' && typeof indexedDB === 'object';
	return ok ? { ok, why: '' } : { ok, why: 'This browser can’t follow a person in a video.' };
}

/* what has been found is kept per file, in a database of its own */
function store(mode, work) {
	return new Promise((resolve) => {
		let open;
		try { open = indexedDB.open('obsdirector-track', 1); } catch { return resolve(null); }
		open.onupgradeneeded = () => open.result.createObjectStore('files', { keyPath: 'key' });
		open.onerror = () => resolve(null);
		open.onsuccess = () => {
			const db = open.result;
			try {
				const tx = db.transaction('files', mode), q = work(tx.objectStore('files'));
				tx.oncomplete = () => { db.close(); resolve(q.result || null); };
				tx.onerror = tx.onabort = () => { db.close(); resolve(null); };
			} catch { db.close(); resolve(null); }
		};
	});
}

/** One event of a video, or its error. */
function once(video, name, start) {
	return new Promise((resolve, reject) => {
		const done = (e) => { video.removeEventListener(name, done); video.removeEventListener('error', done); clearTimeout(timer); e && e.type === name ? resolve() : reject(new Error('The video can’t be read here.')); };
		const timer = setTimeout(done, 20000);
		video.addEventListener(name, done);
		video.addEventListener('error', done);
		start();
	});
}

/* [heard]: called at every answer */
function startWorker(heard) {
	const worker = new Worker('track.js'), waiting = [];
	let ended = false;
	const fail = (why) => { for (const w of waiting.splice(0)) w.reject(new Error(why)); };
	worker.onmessage = (e) => { const w = waiting.shift(); if (!w) return; heard(); e.data.error ? w.reject(new Error(e.data.error)) : w.resolve(e.data); };
	worker.onerror = () => fail('The person finder didn’t start.');
	return {
		ask: (message, transfer) => new Promise((resolve, reject) => {
			if (ended) { if (message.picture) message.picture.close(); return reject(new Error('Stopped')); }
			waiting.push({ resolve, reject });
			worker.postMessage(message, transfer || []);
		}),
		owes: () => waiting.length,
		end: () => { ended = true; worker.terminate(); fail('Stopped'); },
	};
}

/**
 * Plays [video] fast from [from] ms and calls [look](ms) about every 200 ms of it, on the frame then showing;
 * pauses while [busy](), and plays slower if looks come late. Ends true at the video's end or when stopped,
 * false if this browser stops handing over frames (a hidden tab, say): stepping carries on from there.
 * Looks up to [to] ms, and ends true there too.
 */
function play(video, from, look, busy, stopped, to = Infinity) {
	return new Promise((resolve) => {
		let next = from, rate = 4, heard = Date.now(), over = false, ask = 0;
		const done = (all) => {
			if (over) return;
			over = true;
			clearInterval(watch);
			video.removeEventListener('ended', ended);
			video.cancelVideoFrameCallback(ask);
			video.pause();
			resolve(all);
		};
		/* the end of the file may have gone by unlooked: then stepping takes the rest */
		const ended = () => done(next >= Math.min(to, (video.duration || 0) * 1000 - N.LOOK_MS));
		const go = () => { heard = Date.now(); video.play().catch(() => done(false)); };
		const frame = (now, meta) => {
			if (over) return;
			heard = Date.now();
			const ms = Math.round(meta.mediaTime * 1000);
			if (ms >= to && next >= to) return done(true);
			if (ms - next >= N.LOOK_MS && !video.seeking) {
				/* a busy machine showed the pictures faster than they came here: back to the moment missed, and slower */
				rate = Math.max(1, rate / 2);
				video.playbackRate = rate;
				video.currentTime = next / 1000;
			} else if (ms >= next) {
				rate = ms - next > 100 ? Math.max(1, rate * 0.7) : Math.min(8, rate * 1.05);
				video.playbackRate = rate;
				next = (Math.floor(ms / N.LOOK_MS) + 1) * N.LOOK_MS;
				look(ms);
			}
			ask = video.requestVideoFrameCallback(frame);
		};
		const watch = setInterval(() => {
			if (stopped()) return done(true);
			if (busy()) { video.pause(); heard = Date.now(); }
			else if (video.paused && !video.ended) go();
			else if (Date.now() - heard > 3000) done(false);
		}, 20);
		video.addEventListener('ended', ended);
		video.playbackRate = rate;
		ask = video.requestVideoFrameCallback(frame);
		go();
	});
}

/**
 * The people in a video, about 5 looks a second. [source]: { url, name, size }. A second, unseen <video> is
 * played fast through it (stepped, where a browser can't). Kept on this device by name, size and length, so
 * a stretch is done once; stopped with [signal] (an AbortSignal) it answers with what it has (done: false) and
 * carries on from there next time. [need]: the stretches ([from, to] in ms) wanted, else the whole video.
 * A finder that stops answering ([quietMs], while loading [loadMs], of the page being in sight) is a failure.
 * [onProgress](fraction of what is wanted, looks, covered). Returns { looks, covered (the stretches looked
 * through), width, height, durationMs, done, runs (of the detector, this time) }.
 */
async function find({ url, name, size = 0 }, { onProgress = () => {}, signal, need = null, quietMs = N.QUIET_MS, loadMs = N.LOAD_MS } = {}) {
	const able = can();
	if (!able.ok) throw new Error(able.why);
	const video = document.createElement('video');
	video.muted = true; video.playsInline = true; video.preload = 'auto';
	const workers = [];
	/* the pictures not yet with a finder; and why there are no finders any more (stopped, or one stopped answering) */
	const waiting = [];
	let dead = null, watch = 0, quiet = 0, limit = loadMs;
	const drain = () => {
		for (const x of waiting.splice(0)) {
			x.picture.then((p) => p.close(), () => {});
			x.go(Promise.reject(new Error(dead)));
		}
	};
	const halt = (why) => {
		if (dead) return;
		dead = why;
		for (const x of workers) x.end();
		drain();
	};
	const onStop = () => halt('Stopped');
	try {
		await once(video, 'loadeddata', () => { video.src = url; video.load(); });
		/* a browser's own recording says it has no length until it is sought to its end */
		if (!isFinite(video.duration)) await once(video, 'seeked', () => { video.currentTime = 1e9; });
		const durationMs = Math.round(video.duration * 1000), width = video.videoWidth, height = video.videoHeight;
		if (!width || !(durationMs > 0)) throw new Error('The video can’t be read here.');
		const key = name + '|' + size + '|' + durationMs;
		const kept = await store('readonly', (s) => s.get(key));
		const looks = kept ? kept.looks : [];
		/* one kept before stretches were noted: done is all of it, else from the start to its last look */
		let covered = !kept ? [] : kept.covered || (kept.done ? [[0, durationMs]] : looks.length ? [[0, looks[looks.length - 1].t + N.LOOK_MS]] : []);
		const wanted = joined(need ? need.map(([a, b]) => [Math.max(0, a), Math.min(durationMs, b)]) : [[0, durationMs]]);
		const length = (list) => list.reduce((sum, [a, b]) => sum + b - a, 0);
		const fraction = () => (length(wanted) ? Math.max(0, 1 - length(missing(wanted, covered)) / length(wanted)) : 1);
		let runs = 0;
		const result = () => ({ looks: looks.sort((a, b) => a.t - b.t), covered, width, height, durationMs, done: !missing(wanted, covered).length, runs });
		if (!missing(wanted, covered).length) { onProgress(1, looks, covered); return result(); }
		const keep = () => store('readwrite', (s) => s.put({ key, looks, covered, done: !missing([[0, durationMs]], covered).length, width, height, durationMs }));
		const stopped = () => !!(signal && signal.aborted);
		if (stopped()) return result();

		/* two look at once where the device has the cores: each has its own copy of the finder */
		for (let i = (navigator.hardwareConcurrency || 1) >= 4 ? 2 : 1; i > 0; i--) workers.push(startWorker(() => { quiet = 0; }));
		if (signal) signal.addEventListener('abort', onStop);
		/* counted only while the page is in sight: a hidden one is slowed down, not stuck */
		let counted = Date.now();
		watch = setInterval(() => {
			const now = Date.now(), passed = Math.min(1000, now - counted);
			counted = now;
			if (!workers.some((x) => x.owes())) quiet = 0;
			else if (!document.hidden) quiet += passed;
			if (quiet >= limit) halt('The person finder stopped answering.');
		}, 250);
		const scale = Math.min(1, N.MAX_SIDE / Math.max(width, height));
		const w = Math.round(width * scale), h = Math.round(height * scale), small = { resizeWidth: w, resizeHeight: h };
		try { await Promise.all(workers.map((x) => x.ask({ load: FILES }))); } catch (e) {
			if (stopped()) return result();
			throw dead ? new Error(dead) : e;
		}
		limit = quietMs;
		const grey = typeof OffscreenCanvas === 'function' ? new OffscreenCanvas(32, 18).getContext('2d', { willReadFrequently: true }) : null;
		/** the frame as 32 x 18 grey values */
		const thumb = () => {
			grey.drawImage(video, 0, 0, 32, 18);
			const d = grey.getImageData(0, 0, 32, 18).data, out = new Array(32 * 18);
			for (let i = 0; i < out.length; i++) out[i] = (d[4 * i] * 3 + d[4 * i + 1] * 6 + d[4 * i + 2]) / 10;
			return out;
		};
		for (const [from, to] of missing(wanted, covered)) {
			const state = looker(w, h);
			let saved = Date.now(), tail = Promise.resolve(), failed = null, last = -1;
			const idle = workers.slice();
			/* pictures are taken ahead, so a finder never waits for one; what to run on a picture is decided only when a finder
			   takes it, knowing all but the answer the other is still on */
			const pump = () => {
				if (dead) return drain();
				while (idle.length && waiting.length && !failed) {
					const next = waiting.shift(), worker = idle.shift();
					const job = plan(state, next.t, next.thumb);
					next.go(next.picture.then((p) => worker.ask({ picture: p, job }, [p])).then((got) => ({ job, got })).finally(() => { idle.push(worker); setTimeout(pump); }));
				}
			};
			/* the frame showing now, at [t]: taken at once, looked at in turn */
			const look = (t) => {
				if (dead) return;
				const one = { t, thumb: thumb(), picture: createImageBitmap(video, small) };
				const answer = new Promise((go) => { one.go = go; });
				waiting.push(one);
				tail = tail.then(async () => {
					const { job, got } = await answer;
					runs += got.result.runs;
					const found = take(state, job, got.result);
					const at = looks.findIndex((x) => x.t === found.t);
					if (at < 0) looks.push(found); else looks[at] = found;
					last = Math.max(last, t);
					covered = joined(covered.concat([[from, Math.min(to, t + N.LOOK_MS)]]));
					onProgress(Math.min(1, fraction()), looks, covered);
					if (Date.now() - saved > 10000) { saved = Date.now(); await keep(); }
				}).catch((e) => { failed = failed || e; });
				pump();
			};
			const busy = () => waiting.length >= 3 * workers.length || !!failed || !!dead;
			const next = () => (last < 0 ? from : (Math.floor(last / N.LOOK_MS) + 1) * N.LOOK_MS);
			const seek = async (ms) => { if (video.currentTime !== ms / 1000) await once(video, 'seeked', () => { video.currentTime = ms / 1000; }); };
			let through = false;
			if (video.requestVideoFrameCallback) {
				await seek(from);
				through = await play(video, from, look, busy, () => stopped() || !!failed || !!dead, to);
				await tail;
				through = through && !stopped();
			}
			for (let at = next(); !through && !failed && !dead && !stopped(); at += N.LOOK_MS) {
				if (at >= to) { through = true; break; }
				await seek(at);
				look(at);
				/* pictures are looked at while the next are fetched */
				if (busy()) await tail;
			}
			await tail;
			if (!stopped() && (dead || failed)) throw dead ? new Error(dead) : failed;
			if (through && !stopped()) covered = joined(covered.concat([[from, to]]));
			await keep();
			if (stopped()) break;
		}
		const out = result();
		if (out.done) onProgress(1, looks, covered);
		return out;
	} finally {
		clearInterval(watch);
		if (signal) signal.removeEventListener('abort', onStop);
		halt('Stopped');
		video.removeAttribute('src');
		video.load();
	}
}

/* ------------------------------------------------------------------ inside the worker */

function work() {
	/* The library reports its own use to Google; nothing leaves this device: only this page's own files
	 * can be fetched (the page's Content-Security-Policy says the same). */
	const real = self.fetch.bind(self);
	self.fetch = (what, how) => (new URL(what.url || what, self.location.href).origin === self.location.origin
		? real(what, how) : Promise.reject(new TypeError('Nothing is sent anywhere')));
	let detector = null, canvas = null, pen = null;
	self.onmessage = async (e) => {
		try {
			if (e.data.load) {
				const files = e.data.load;
				self.importScripts(files.library);
				detector = await self.Vision.ObjectDetector.createFromOptions({ wasmLoaderPath: files.loader, wasmBinaryPath: files.wasm }, {
					baseOptions: { modelAssetPath: files.model, delegate: 'CPU' },
					runningMode: 'IMAGE', categoryAllowlist: ['person'], scoreThreshold: N.MIN_SCORE, maxResults: N.MAX_BOXES,
				});
				self.postMessage({ ready: true });
				return;
			}
			const picture = e.data.picture, w = picture.width, h = picture.height;
			if (!canvas || canvas.width !== w || canvas.height !== h) {
				canvas = new OffscreenCanvas(w, h);
				pen = canvas.getContext('2d', { willReadFrequently: true });
			}
			pen.drawImage(picture, 0, 0);
			picture.close();
			const detect = ([left, top, width, height]) => detector.detect(pen.getImageData(left, top, width, height)).detections
				.map((d) => ({ x: d.boundingBox.originX, y: d.boundingBox.originY, w: d.boundingBox.width, h: d.boundingBox.height, score: d.categories[0].score }));
			self.postMessage({ result: run(e.data.job, detect) });
		} catch (err) {
			self.postMessage({ error: 'The person finder failed: ' + (err && err.message || err) });
		}
	};
}

const SubjectTrack = { N, iou, merge, chooseSubject, cropSize, cropPath, can, find, looker, plan, run, take, lookWindow, joined, missing, planTrack, mark, lostSpans, tapped, followed, needs, anyone, subjectAt };
if (typeof module === 'object' && module.exports) module.exports = SubjectTrack;
else if (typeof window === 'object') window.SubjectTrack = SubjectTrack;
else work();
})();
