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
	GLIDE_MS: 1000,      // the way back after a loss starts this long before
});

/* ------------------------------------------------------------------ choosing the subject */

/* A line for line port of core/SubjectTrack.kt, so both cut alike: change both. */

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

/** One direction of one shot's path. [size] is the crop's share of the picture that way. */
function axis(shot, times, size, before, across) {
	const n = times.length;
	if (size >= 1 - 1e-9) return new Float64Array(n).fill(0.5);
	const low = size / 2, high = 1 - size / 2, seen = shot.seen;
	if (!seen.length) return new Float64Array(n).fill(clamp(before, low, high));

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
		if (tb - ta > N.LOST_MS) return a;
		const f = (t - ta) / (tb - ta);
		return { x: a.x + (b.x - a.x) * f, y: a.y + (b.y - a.y) * f, w: a.w + (b.w - a.w) * f, h: a.h + (b.h - a.h) * f };
	};
	/* whether anyone has to be in frame at [t]: not in the middle of a loss */
	const held = (t) => {
		const ta = seen[at][0];
		if (t <= ta || at + 1 >= seen.length) return t - ta <= N.LOST_MS && ta - t <= N.LOST_MS;
		return seen[at + 1][0] - ta <= N.LOST_MS;
	};

	const hardLo = new Float64Array(n).fill(low), hardHi = new Float64Array(n).fill(high);
	const softLo = new Float64Array(n), softHi = new Float64Array(n), aim = new Float64Array(n);
	const limit = (i, [lo, hi]) => { hardLo[i] = Math.max(hardLo[i], lo); hardHi[i] = Math.min(hardHi[i], hi); };
	let k = 0; // the next sighting not yet passed
	for (let i = 0; i < n; i++) {
		const t = times[i], b = boxAt(t), must = held(t);
		let lo = low, hi = high;
		if (must) {
			const two = bounds(b);
			[lo, hi] = two;
			/* this sample's limits also hold for the steps on each side of it */
			limit(i, two);
			if (i > 0) limit(i - 1, two);
			if (i + 1 < n) limit(i + 1, two);
		}
		/* a sighting between two samples limits both */
		for (; k < seen.length && seen[k][0] <= t; k++) {
			if (i > 0 && seen[k][0] > times[i - 1]) {
				const two = bounds(seen[k][1]);
				limit(i - 1, two);
				limit(i, two);
			}
		}
		aim[i] = clamp(clamp(across ? cx(b) : cy(b), low, high), lo, hi);
		const free = !must && k < seen.length && seen[k][0] - t <= N.GLIDE_MS;
		softLo[i] = free ? low : Math.max(lo, aim[i] - N.DEAD * size);
		softHi[i] = free ? high : Math.min(hi, aim[i] + N.DEAD * size);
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

function startWorker() {
	const worker = new Worker('track.js'), waiting = [];
	const fail = (why) => { for (const w of waiting.splice(0)) w.reject(new Error(why)); };
	worker.onmessage = (e) => { const w = waiting.shift(); if (!w) return; e.data.error ? w.reject(new Error(e.data.error)) : w.resolve(e.data); };
	worker.onerror = () => fail('The person finder didn’t start.');
	return {
		ask: (message, transfer) => new Promise((resolve, reject) => { waiting.push({ resolve, reject }); worker.postMessage(message, transfer || []); }),
		end: () => { worker.terminate(); fail('Stopped'); },
	};
}

/**
 * Plays [video] fast from [from] ms and calls [look](ms) about every 200 ms of it, on the frame then showing;
 * pauses while [busy](), and plays slower if looks come late. Ends true at the video's end or when stopped,
 * false if this browser stops handing over frames (a hidden tab, say): stepping carries on from there.
 */
function play(video, from, look, busy, stopped) {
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
		const ended = () => done(true);
		const go = () => { heard = Date.now(); video.play().catch(() => done(false)); };
		const frame = (now, meta) => {
			if (over) return;
			heard = Date.now();
			const ms = Math.round(meta.mediaTime * 1000);
			if (ms >= next) {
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
 * it is done once; stopped with [signal] (an AbortSignal) it answers with what it has (done: false) and
 * carries on from there next time. [onProgress](fraction, looksSoFar). Returns { looks, width, height, durationMs, done }.
 */
async function find({ url, name, size = 0 }, { onProgress = () => {}, signal } = {}) {
	const able = can();
	if (!able.ok) throw new Error(able.why);
	const video = document.createElement('video');
	video.muted = true; video.playsInline = true; video.preload = 'auto';
	const workers = [];
	try {
		await once(video, 'loadeddata', () => { video.src = url; video.load(); });
		/* a browser's own recording says it has no length until it is sought to its end */
		if (!isFinite(video.duration)) await once(video, 'seeked', () => { video.currentTime = 1e9; });
		const durationMs = Math.round(video.duration * 1000), width = video.videoWidth, height = video.videoHeight;
		if (!width || !(durationMs > 0)) throw new Error('The video can’t be read here.');
		const key = name + '|' + size + '|' + durationMs;
		const kept = await store('readonly', (s) => s.get(key));
		const looks = kept ? kept.looks : [];
		const result = (done) => ({ looks, width, height, durationMs, done });
		if (kept && kept.done) { onProgress(1, looks); return result(true); }
		const keep = (done) => store('readwrite', (s) => s.put({ key, looks, done, width, height, durationMs }));
		const stopped = () => !!(signal && signal.aborted);
		if (stopped()) return result(false);

		/* two look at once where the device has the cores: each has its own copy of the finder */
		for (let i = (navigator.hardwareConcurrency || 1) >= 4 ? 2 : 1; i > 0; i--) workers.push(startWorker());
		const scale = Math.min(1, N.MAX_SIDE / Math.max(width, height));
		const small = { resizeWidth: Math.round(width * scale), resizeHeight: Math.round(height * scale) };
		await Promise.all(workers.map((w) => w.ask({ load: FILES })));
		let saved = Date.now(), asked = 0, flying = 0, tail = Promise.resolve(), failed = null;
		/* the frame showing now, at [t]: taken at once, looked at in turn */
		const look = (t) => {
			const picture = createImageBitmap(video, small);
			flying++;
			const worker = workers[asked++ % workers.length];
			const answer = picture.then((p) => worker.ask({ picture: p }, [p]));
			answer.catch(() => {});
			tail = tail.then(async () => {
				const { boxes } = await answer;
				flying--;
				looks.push({ t, boxes });
				onProgress(Math.min(1, (t + N.LOOK_MS) / durationMs), looks);
				if (Date.now() - saved > 10000) { saved = Date.now(); await keep(false); }
			}).catch((e) => { failed = failed || e; });
		};
		const resume = () => (looks.length ? (Math.floor(looks[looks.length - 1].t / N.LOOK_MS) + 1) * N.LOOK_MS : 0);
		const seek = async (ms) => { if (video.currentTime !== ms / 1000) await once(video, 'seeked', () => { video.currentTime = ms / 1000; }); };
		let done = false;
		if (video.requestVideoFrameCallback && resume() < durationMs) {
			await seek(resume());
			const through = await play(video, resume(), look, () => flying >= 2 * workers.length || !!failed, () => stopped() || !!failed);
			await tail;
			done = through && !stopped();
		}
		for (let at = resume(); !done && !failed && !stopped(); at += N.LOOK_MS) {
			if (at >= durationMs) { done = true; break; }
			await seek(at);
			look(at);
			/* pictures are looked at while the next are fetched */
			if (flying >= 2 * workers.length) await tail;
		}
		await tail;
		if (failed) throw failed;
		await keep(done);
		if (done) onProgress(1, looks);
		return result(done);
	} finally {
		for (const w of workers) w.end();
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
			/* the people in the part of the picture from (left, top) of this size, as fractions of the whole;
			 * one touching the edge [inner] (-1 the near side, 1 the far side of the long way) is dropped */
			const r = (v) => Math.round(v * 10000) / 10000;
			const find = (left, top, width, height, inner) => detector.detect(pen.getImageData(left, top, width, height)).detections.flatMap((d) => {
				const b = d.boundingBox, from = w > h ? b.originX : b.originY, to = from + (w > h ? b.width : b.height);
				if ((inner < 0 && from <= N.TILE_EDGE) || (inner > 0 && to >= (w > h ? width : height) - N.TILE_EDGE)) return [];
				const x = clamp((left + b.originX) / w, 0, 1), y = clamp((top + b.originY) / h, 0, 1);
				return [{ x: r(x), y: r(y), w: r(clamp((left + b.originX + b.width) / w, 0, 1) - x), h: r(clamp((top + b.originY + b.height) / h, 0, 1) - y), score: r(d.categories[0].score) }];
			});
			let boxes = find(0, 0, w, h, 0); // merged below, tiles or not, as the phone does
			const side = Math.min(w, h);
			if (!boxes.some((b) => b.h >= N.BIG_H && b.score >= N.BIG_SCORE) && Math.max(w, h) / side >= N.TILE_SHAPE)
				boxes = boxes.concat(find(0, 0, side, side, 1), find(w - side, h - side, side, side, -1));
			boxes = merge(boxes);
			self.postMessage({ boxes });
		} catch (err) {
			self.postMessage({ error: 'The person finder failed: ' + (err && err.message || err) });
		}
	};
}

const SubjectTrack = { N, iou, merge, chooseSubject, cropSize, cropPath, can, find };
if (typeof module === 'object' && module.exports) module.exports = SubjectTrack;
else if (typeof window === 'object') window.SubjectTrack = SubjectTrack;
else work();
})();
