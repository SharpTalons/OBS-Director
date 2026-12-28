/*
 * OBS Director: subject tracking for Clip Studio's "Fill" crop. Finds the people in a video (MediaPipe
 * Tasks object and face detectors, on this device only), follows one of them, and works out where the crop goes so
 * that the person's head and shoulders never leave it. The zoom isn't changed, only the crop's place.
 *
 * The rules are a port of the phone app's core/Subject*.kt, with the same numbers. The file is three things, loaded only when first needed: a page script
 * (window.SubjectTrack), its own worker (new Worker('track.js')), and a node module for the checks.
 *
 *   const found = await SubjectTrack.find({ url, name, size }, { onProgress, signal });
 *   const subject = SubjectTrack.chooseSubject(found.looks, { width, height, durationMs, tap: { t, x, y } });  // tap optional
 *   const path = SubjectTrack.cropPath(subject, { width, height, canvasW: 9, canvasH: 16 });
 *   (find(..., { tap }) looks again for the person a tap chose; follows go to planTrack)
 *   path.at(ms) -> { x, y }   the crop's centre, 0..1 of the picture
 *   path.rect(ms) -> { x, y, w, h }
 *   path.lost -> [{ fromMs, toMs }]   where nobody was found for over 2 s
 *   path.cuts -> [ms]                  where the picture cuts, and the crop jumps
 */
'use strict';
(function () {

/* ------------------------------------------------------------------ the numbers */

const N = Object.freeze({
	/* the finder: about 10 looks a second, 5 where this device can't keep up with that */
	LOOK_MS: 200,        // how far apart looks are at most
	QUICK_MS: 100,       // ... and where the device keeps up
	MAX_SIDE: 640,       // the pictures looked at are at most this long
	MIN_SCORE: 0.12,     // finds this weak only go on with somebody already followed
	MAX_BOXES: 25,
	BIG_H: 0.5,          // unless someone at least this tall...
	BIG_SCORE: 0.5,      // ...and this sure is found, the two ends are looked at again, larger
	TILE_SHAPE: 1.3,     // only for a picture at least this long for its width
	TILE_EDGE: 2,        // a box this close (px) to a tile's inner edge is a person cut in half
	/* what the detector is run on (as the phone app's core/SubjectLooker.kt) */
	FULL_EVERY_MS: 1000, // once somebody is followed, the whole picture is looked at again this often
	WINDOW_EVERY_MS: 200, // ... and the square round them this often; the picture fills in between
	LOST_AFTER_MS: 500,  // missed this long: every look searches one more part
	HOLD_MS: 1500,       // how long the picture alone may carry them
	LEARN: 0.08,         // how fast what they look like is learnt
	NEAR_TALL: 0.6,      // so near that their face is asked where they are
	NEAR_WIDE: 0.28,
	ARM_TALL: 0.4,
	ARM_WIDE: 0.55,
	SIGNED: 0.2,         // finds less sure than this are kept without a signature
	CUT_CHANGE: 28,      // the grey values of a small picture changing this much on average is a picture cut
	CUT_LEFT: 22,        // ... or this much left over after the camera's movement, with some change of the whole
	REACH: 0.5,          // a person, in their own heights, can move this far each way between two looks
	SMALLEST: 160,       // the smallest square (px) looked at
	/* linking people from look to look */
	LOST_MS: 2000,       // longer unseen than this is a loss
	GATE: 0.8,           // how far (in their own heights) a person may be from where expected
	GATE_PER_S: 0.6,     // ...and how much further for each second unseen
	SIZE_GATE: 2.0,      // the same person's height changes less than this
	STEP_GATE: 0.3,      // between looks close in time: this far, in heights
	STEP_GATE_PER_S: 1.5, // ... and this much more for each second between them
	START_MS: 1000,      // whoever is there in the first second counts for more
	START_SCORE: 0.4,    // a find this sure starts someone; a weaker one only goes on with them
	/* looking alike */
	UNTOLD: 0.55,        // one of the two can't be told
	UNLIKE: 0.5,         // below this a find is not the one being followed, unless it covers them
	NEAR_LIKE: 0.6,      // enough for going on where they left off
	SAME_LIKE: 0.8,      // enough for the same person anywhere
	TAPPED_LIKE: 0.78,   // ... when a tap chose them
	SOME_LIKE: 0.65,     // enough in a new shot when nothing else is better
	MARGIN_LIKE: 0.03,   // this much more like somebody else: it is somebody else
	PROMINENT: 0.03,     // how much being large and central counts beside looking alike
	SHOT_LIKE: 0.78,     // enough for coming back within the same shot
	WEAK_OVER: 0.5,      // how much a weak find must cover where they are expected (intersection over union)
	WEAK_SIZE: 1.3,      // ... and how like in height; also what "the same size" is
	FAR_MORE: 3.0,       // this much more of the video (size and time together) is far more substantial
	ABOUT_LIKE: 0.1,     // about as good a match
	SAME_PLACE: 0.3,     // in heights
	NEXT_MS: 1200,       // about a second
	SHARED_MS: 300,      // one person can't be two for longer than this
	KEPT_LOOKS: 12,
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

/* A port of the phone app's core/SubjectTrack.kt: the same rules and numbers, in the same order. */

const cx = (b) => b.x + b.w / 2;
const cy = (b) => b.y + b.h / 2;
const clamp = (v, a, b) => (v < a ? a : v > b ? b : v);
/** The first of [list] with the smallest [of]. */
const least = (list, of) => { let best = null, m = Infinity; for (const v of list) { const s = of(v); if (s < m) { m = s; best = v; } } return best; };
/** The first of [list] with the largest [of]. */
const most = (list, of) => least(list, (v) => -of(v));
const scoreOf = (b) => (b.score === undefined ? 1 : b.score);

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

/** [b] where the camera's movement [m] ({ dx, dy, s }) takes it. */
const moved = (b, m) => Object.assign({}, b, {
	x: (cx(b) - 0.5) * m.s + 0.5 + m.dx - b.w * m.s / 2, y: (cy(b) - 0.5) * m.s + 0.5 + m.dy - b.h * m.s / 2, w: b.w * m.s, h: b.h * m.s,
	head: b.head == null ? b.head : (b.head - 0.5) * m.s + 0.5 + m.dx,
});

/* What a person looks like (a signature): the colours of their head, upper and lower body, a histogram each of 8 hues and 4
 * greys, kept as the square roots of the shares (0..255). */
const GREYS = 4, HUES = 8, BINS = HUES + GREYS, SHARE = [0.1, 0.55, 0.35], DOWN = [[0, 0.16], [0.18, 0.48], [0.52, 0.85]];

/** How alike two signatures are, 0..1. */
function likeSig(a, b) {
	let sum = 0;
	for (let i = 0; i < a.length; i++) sum += a[i] * b[i] * SHARE[Math.trunc(i / BINS)];
	return Math.min(1, sum / (255 * 255));
}
/** [a], [share] of the way to [b]. */
const mixSig = (a, b, share) => Uint8Array.from(a, (v, i) => { const p = v / 255, q = b[i] / 255; return Math.min(255, Math.round(Math.sqrt(p * p * (1 - share) + q * q * share) * 255)); });
/** Looks made without a picture are all alike; one that can't be told beside one that can is neither. */
const like = (a, b) => (!a ? (!b ? 1 : N.UNTOLD) : !b ? N.UNTOLD : likeSig(a, b));

/** The looks split where the picture cuts: what each look says, or, where it says nothing, what the people show. */
function split(looks, aspect) {
	const out = [];
	let from = 0, before = []; // the last second's looks with someone in them
	const fades = looks.filter((l) => l.faded != null).map((l) => l.faded).sort((a, b) => a - b);
	let fade = 0;
	for (let i = 0; i < looks.length; i++) {
		const l = looks[i];
		let faded = false;
		while (fade < fades.length && l.t >= fades[fade]) { fade++; faded = true; }
		if ((l.cut === true || faded) && i > from) {
			out.push(looks.slice(from, i));
			from = i;
			before = [];
		}
		if (!l.boxes.length || l.cut != null) continue;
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

/** One person followed from look to look without a break, in one shot. */
const piece = (shot) => ({ shot, seen: [], finds: 0, weight: 0, look: null, told: 0, from: 0, to: 0 });
function addPiece(p, t, b) {
	if (!p.seen.length) p.from = t;
	p.to = t;
	p.seen.push([t, b]);
	if (b.tracked) return;
	p.finds++;
	p.weight += prominence(b) * scoreOf(b);
	if (!b.sig) return;
	p.told++;
	p.look = p.look ? mixSig(p.look, b.sig, Math.max(1 / p.told, 0.03)) : b.sig;
}

/** Everyone of one shot linked from look to look, so someone crossing keeps their own track. */
function pieces(looks, aspect, shot) {
	let walkers = [];
	const out = [];
	for (const l of looks) {
		walkers = walkers.filter((p) => l.t - p.t <= N.LOST_MS);
		if (l.motion) for (const p of walkers) p.box = moved(p.box, l.motion);
		const usedW = new Set(), usedB = new Set();
		/* the detector's finds are linked first; where the picture says someone went only fills in for them */
		for (const tracked of [false, true]) {
			const pairs = [];
			walkers.forEach((p, wi) => {
				if (usedW.has(p)) return;
				const dt = (l.t - p.t) / 1000, ahead = Math.min(dt, 1);
				const want = { x: p.box.x + p.vx * ahead, y: p.box.y + p.vy * ahead, w: p.box.w, h: p.box.h };
				l.boxes.forEach((b, bi) => {
					if (!!b.tracked !== tracked || usedB.has(bi)) return;
					const d = apart(want, b, aspect) / Math.max(p.box.h, 0.1);
					/* (from one look to the next, nobody gets as far as after a loss) */
					if (d > Math.min(N.GATE + N.GATE_PER_S * dt, N.STEP_GATE + N.STEP_GATE_PER_S * dt) || ratio(p.box, b) > N.SIZE_GATE) return;
					const alike = like(p.piece.look, b.sig), over = iou(want, b);
					if (alike < N.UNLIKE && over < 0.5) return;
					/* a weak find only goes on with someone when it is truly where they are expected, and their size */
					if (!b.tracked && scoreOf(b) < N.START_SCORE && (over < N.WEAK_OVER || ratio(p.box, b) > N.WEAK_SIZE)) return;
					pairs.push([d + Math.abs(Math.log(b.h / p.box.h)) + (1 - over) + 1.5 * (1 - alike) + 0.5 * (1 - scoreOf(b)), wi, bi]);
				});
			});
			pairs.sort((a, b) => a[0] - b[0] || a[1] - b[1] || a[2] - b[2]);
			for (const [, wi, bi] of pairs) {
				const p = walkers[wi];
				if (usedW.has(p) || usedB.has(bi)) continue;
				usedW.add(p); usedB.add(bi);
				const b = l.boxes[bi], dt = (l.t - p.t) / 1000;
				if (dt > 0) {
					p.vx = 0.5 * p.vx + 0.5 * (cx(b) - cx(p.box)) / dt;
					p.vy = 0.5 * p.vy + 0.5 * (cy(b) - cy(p.box)) / dt;
				}
				p.box = b;
				/* (only the detector keeps someone: the picture alone can't for longer than a loss) */
				if (!b.tracked) p.t = l.t;
				addPiece(p.piece, l.t, b);
			}
		}
		l.boxes.forEach((b, bi) => {
			if (usedB.has(bi) || b.tracked || scoreOf(b) < N.START_SCORE) return;
			const one = piece(shot);
			addPiece(one, l.t, b);
			out.push(one);
			walkers.push({ box: b, t: l.t, piece: one, vx: 0, vy: 0 });
		});
	}
	return out;
}

/** The pieces that are the one person, growing from a first one: by going on where one ends, and by looking alike. */
function chooser(all, byShot, aspect) {
	const taken = []; // in order of [from], one for each
	let seed = null;
	const took = new Map(); // how alike each was when it was taken, and the look it added
	const looks = [];
	const others = []; // what people seen beside them look like: certainly somebody else

	const free = (p) => taken.every((c) => c.from !== p.from && (c.from > p.from
		? !(c.from <= p.to && Math.min(c.to, p.to) - c.from > N.SHARED_MS)
		: true)) && !taken.some((c, i) => c.from <= p.from && !(taken[i + 1] && taken[i + 1].from <= p.from) && Math.min(c.to, p.to) - p.from > N.SHARED_MS);

	/** How alike [p] looks to the person, as they have been seen so far. */
	const alike = (p) => (looks.length ? Math.max(...looks.map((s) => like(s, p.look))) : like(null, p.look));

	/** Whether [p] starts where one of theirs ends (or ends where it starts): the same place and size, within a second. */
	function goesOn(p) {
		const same = (a, b) => b[0] - a[0] >= -N.SHARED_MS && b[0] - a[0] <= N.NEXT_MS && ratio(a[1], b[1]) < N.WEAK_SIZE && apart(a[1], b[1], aspect) < N.SAME_PLACE * a[1].h;
		return taken.some((c) => c !== p && c.shot === p.shot && ((p.from > c.from && same(c.seen[c.seen.length - 1], p.seen[0])) || (p.to < c.to && same(p.seen[p.seen.length - 1], c.seen[0]))));
	}

	/** Whether [p] is more like somebody else than like them. */
	const another = (p) => !!p.look && !goesOn(p) && others.length > 0 && Math.max(...others.map((s) => likeSig(s, p.look))) > alike(p) + N.MARGIN_LIKE;

	/** Where [p] is kept out only by pieces that account for far less of the video, they are let go for it. */
	function displaces(p, a) {
		const inTheWay = taken.filter((c) => Math.min(c.to, p.to) - Math.max(c.from, p.from) > N.SHARED_MS || c.from === p.from);
		if (!inTheWay.length || inTheWay.includes(seed) || p.weight < N.FAR_MORE * Math.max(...inTheWay.map((c) => c.weight))) return;
		if (a < Math.max(...inTheWay.map((c) => took.get(c)[0])) - N.ABOUT_LIKE) return;
		for (const c of inTheWay) {
			taken.splice(taken.indexOf(c), 1);
			const added = took.get(c)[1];
			took.delete(c);
			if (added) for (let i = looks.length - 1; i >= 0; i--) if (looks[i] === added) looks.splice(i, 1);
		}
	}

	/** Whoever is beside [p] at the same moment, and apart from them. */
	function learnOthers(p) {
		for (const q of byShot[p.shot] || []) {
			const s = q.look;
			if (!s) continue;
			if (q === p || q.finds < 3 || others.length >= N.KEPT_LOOKS || Math.min(p.to, q.to) - Math.max(p.from, q.from) <= N.SHARED_MS) continue;
			/* a scrap taken for them says nothing against somebody who is in far more of the video */
			if (p !== seed && q.weight > N.FAR_MORE * p.weight) continue;
			/* somebody who looks just like them can't be told apart by looks */
			if (p.look && likeSig(p.look, s) >= N.SAME_LIKE) continue;
			const mine = new Map(p.seen);
			if (q.seen.filter(([t, b]) => mine.has(t) && iou(mine.get(t), b) < 0.1).length >= 3 && !others.some((o) => likeSig(o, s) > 0.9)) others.push(s);
		}
	}

	function take(first) {
		const queue = [];
		const put = (p) => {
			if (!seed) seed = p;
			const before = alike(p);
			let added = null;
			let at = 0;
			while (at < taken.length && taken[at].from < p.from) at++;
			taken.splice(at, taken[at] && taken[at].from === p.from ? 1 : 0, p);
			learnOthers(p);
			/* a few different looks of them are kept: from the front, the side, another camera */
			const s = p.look;
			if (((s && p.finds >= 3) || !looks.length) && looks.length < N.KEPT_LOOKS && !looks.some((o) => like(o, s) > 0.9)) { looks.push(s); added = s; }
			took.set(p, [before, added]);
			queue.push(p);
		};
		put(first);
		while (queue.length) {
			const c = queue.shift();
			/* who goes on where this one ends, and who came before it starts */
			for (const after of [true, false]) {
				let best = null, m = Infinity;
				for (const p of byShot[c.shot] || []) {
					const gap = after ? p.from - c.to : c.from - p.to;
					if (gap < -N.SHARED_MS || gap > N.LOST_MS || (after ? p.from <= c.from : p.to >= c.to) || !free(p)) continue;
					const here = (after ? c.seen[c.seen.length - 1] : c.seen[0])[1], there = (after ? p.seen[0] : p.seen[p.seen.length - 1])[1];
					const d = apart(here, there, aspect) / Math.max(here.h, 0.1), a = alike(p);
					if (d > 1.5 + Math.max(0, gap) / 1000 || ratio(here, there) > N.SIZE_GATE || a < N.NEAR_LIKE || another(p)) continue;
					if (d + 2 * (1 - a) < m) { m = d + 2 * (1 - a); best = p; }
				}
				if (best) put(best);
			}
		}
	}

	/** Takes in every piece that looks like the person, the most alike first. */
	function gather(atLeast) {
		/* among those about as alike, the one large and in the middle before a figure at the back */
		const top = byShot.map((v) => v.filter((p) => p.finds >= 3).reduce((m, p) => Math.max(m, p.weight / p.finds), 0));
		for (let round = 0; round < 2; round++) {
			const list = all.filter((p) => (p.finds >= 3 || !p.look) && !took.has(p)).map((p) => [p, alike(p)])
				.map(([p, a]) => [p, a, a + N.PROMINENT * p.weight / p.finds / Math.max(1e-9, top[p.shot])])
				.sort((a, b) => b[2] - a[2]);
			for (const [p, a] of list) {
				if (a < atLeast || took.has(p)) continue;
				if (!free(p) && !another(p)) displaces(p, a);
				if (free(p) && !another(p)) take(p);
			}
		}
	}

	return { free, alike, another, take, gather, of: (shot) => taken.filter((p) => p.shot === shot) };
}

/** Where to begin without a tap: whoever, with all who look like them, is the most seen; more so when there at the start. */
function mostSeen(all, start) {
	const best = all.slice().sort((a, b) => b.weight - a.weight).slice(0, 40);
	return most(best, (p) => {
		const theirs = all.reduce((sum, q) => sum + (q !== p && (q.to <= p.from || q.from >= p.to) && p.look && like(p.look, q.look) >= N.SAME_LIKE ? q.weight : 0), 0);
		return (p.weight + theirs) * (p.from - start <= N.START_MS ? 1.5 : 1);
	});
}

/** Between looks that found the face, it is where it last sat in the box: turned away, or not looked for, they keep their place. */
function headed(seen) {
	const out = seen.slice();
	for (const back of [false, true]) {
		let at = null; // [when, where in the box]
		for (let n = 0; n < out.length; n++) {
			const i = back ? out.length - 1 - n : n, [t, b] = out[i];
			if (b.head != null) at = [t, (b.head - cx(b)) / b.w];
			else if (at && Math.abs(t - at[0]) <= N.LOST_MS) out[i] = [t, Object.assign({}, b, { head: cx(b) + at[1] * b.w })];
		}
	}
	return out;
}

/**
 * The person to follow in each shot (between two picture cuts). [looks]: [{ t, boxes: [{ x, y, w, h, score, sig?,
 * tracked?, head? }], cut?, motion?, faded? }], in fractions of the picture. [width], [height]: the picture's size;
 * [durationMs]: the video's length. Who it is: the person at [tap] ({ t, x, y }), else whoever is there the most and the
 * largest. They are then found again by what they look like, in every shot and after every loss. In a shot where nobody
 * is like them it is the most prominent one, unless a tap chose.
 * Returns { durationMs, shots: [{ fromMs, toMs, seen: [[t, box]] }] }.
 */
function chooseSubject(looks, { width = 16, height = 9, durationMs, tap = null } = {}) {
	const aspect = width / height;
	const sorted = looks.slice().sort((a, b) => a.t - b.t);
	const end = durationMs === undefined ? (sorted.length ? sorted[sorted.length - 1].t : 0) : durationMs;
	const parts = split(sorted, aspect);
	const starts = parts.map((p, i) => (i ? Math.trunc((parts[i - 1][parts[i - 1].length - 1].t + p[0].t) / 2) : 0));
	const byShot = parts.map((p, i) => pieces(p, aspect, i));
	const all = byShot.flat();
	const chosen = chooser(all, byShot, aspect);

	let first = null;
	if (tap) {
		let shot = 0;
		starts.forEach((from, i) => { if (tap.t >= from) shot = i; });
		const part = parts[shot];
		const at = least(part.map((l, i) => i).filter((i) => part[i].boxes.some((b) => !b.tracked)), (i) => Math.abs(part[i].t - tap.t));
		if (at !== null) {
			const there = byShot[shot].map((p) => [p, p.seen.find((s) => s[0] === part[at].t)]).filter((x) => x[1]).map(([p, s]) => [p, s[1]]);
			const inside = there.filter(([, b]) => tap.x >= b.x && tap.x <= b.x + b.w && tap.y >= b.y && tap.y <= b.y + b.h);
			first = (least(inside, ([, b]) => b.w * b.h) || least(there, ([, b]) => Math.hypot((cx(b) - tap.x) * aspect, cy(b) - tap.y)) || [null])[0];
		}
	} else {
		const someone = sorted.find((l) => l.boxes.length);
		first = mostSeen(all, someone ? someone.t : 0);
	}

	if (first) {
		chosen.take(first);
		chosen.gather(tap ? N.TAPPED_LIKE : N.SAME_LIKE);
	}
	/* shots with nobody of theirs yet, and stretches of a shot without them */
	for (let i = 0; i < parts.length; i++) {
		const here = byShot[i], open = here.filter((p) => chosen.free(p));
		if (!open.length) continue;
		const top = Math.max(...open.map((p) => p.weight));
		const substantial = here.filter((p) => p.weight >= 0.25 * top && p.finds >= 3);
		/* nobody else of any size is there while they are */
		const only = (p) => !substantial.some((q) => q !== p && q.weight >= 0.4 * p.weight && Math.min(p.to, q.to) - Math.max(p.from, q.from) > N.SHARED_MS);
		if (!chosen.of(i).length) {
			const alike = most(here.filter((p) => chosen.free(p) && !chosen.another(p)).map((p) => [p, chosen.alike(p)]).filter((x) => x[1] >= (tap ? N.TAPPED_LIKE : N.SOME_LIKE)), (x) => x[1]);
			const pick = (alike && alike[0]) || most(substantial.filter((p) => chosen.free(p) && !chosen.another(p) && only(p) && chosen.alike(p) >= N.SOME_LIKE), (p) => p.weight)
				|| (tap ? null : most(here.filter((p) => chosen.free(p)), (p) => p.weight));
			if (pick) chosen.take(pick);
		}
		/* the same camera and light: what they looked like earlier in this shot, or nobody else being there, is enough */
		for (const p of here.slice().sort((a, b) => b.weight - a.weight)) {
			const theirs = chosen.of(i);
			if (!theirs.length) break;
			if (p.finds < 3 || !chosen.free(p) || chosen.another(p)) continue;
			const local = Math.max(...theirs.map((c) => like(c.look, p.look)));
			if (local >= N.SHOT_LIKE || (local >= N.SOME_LIKE && only(p))) chosen.take(p);
		}
	}

	const shots = parts.map((part, i) => {
		const to = i + 1 < parts.length ? starts[i + 1] : Math.max(end, starts[i]);
		const every = chosen.of(i).flatMap((p) => p.seen).sort((a, b) => a[0] - b[0] || !!a[1].tracked - !!b[1].tracked);
		return { fromMs: starts[i], toMs: to, seen: headed(every.filter((s, n) => !n || s[0] !== every[n - 1][0])) };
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
		const head = across ? b.head : null;
		const from = head != null ? head - 0.2 * b.w : across ? b.x + 0.2 * b.w : b.y;
		const to = head != null ? head + 0.2 * b.w : across ? b.x + 0.8 * b.w : b.y + b.h / 3;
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
		const from = a.head != null ? a.head : cx(a), head = a.head == null && b.head == null ? null : from + ((b.head != null ? b.head : cx(b)) - from) * f;
		return { x: a.x + (b.x - a.x) * f, y: a.y + (b.y - a.y) * f, w: a.w + (b.w - a.w) * f, h: a.h + (b.h - a.h) * f, head };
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
		aim[i] = clamp(clamp(across ? (b.head != null ? b.head : cx(b)) : cy(b), low, high), lo, hi);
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

/** One box a person, the surest first: a second box mostly inside one of about its height is a part of them. */
function merge(boxes) {
	const kept = [];
	for (const b of boxes.slice().sort((p, q) => q.score - p.score)) {
		if (!kept.some((k) => iou(k, b) > 0.5 || (overlap(k, b) / Math.min(k.w * k.h, b.w * b.h) > 0.65 && Math.max(k.h, b.h) < 1.3 * Math.min(k.h, b.h)))) kept.push(b);
	}
	return kept;
}

/* ------------------------------------------------------------------ what the picture itself says */

/* A port of the phone app's core/SubjectPicture.kt. A picture is { w, h, d: its RGBA bytes }. */

/** One pixel into the histogram: as much as it has colour, to the two hues next to it; the rest, to the two greys. */
function count(r, g, b, into) {
	const hi = Math.max(r, g, b), lo = Math.min(r, g, b), d = hi - lo;
	const colour = hi === 0 ? 0 : clamp((d / hi - 0.1) / 0.25, 0, 1) * clamp((hi - 25) / 35, 0, 1);
	if (colour > 0) {
		const hue = (hi === r ? ((g - b) / d + 6) % 6 : hi === g ? (b - r) / d + 2 : (r - g) / d + 4) / 6;
		const at = hue * HUES - 0.5, i = Math.floor(at), f = at - i;
		into[(i + HUES) % HUES] += colour * (1 - f);
		into[(i + 1 + HUES) % HUES] += colour * f;
	}
	const light = clamp(hi / 256 * GREYS - 0.5, 0, GREYS - 1), i = Math.trunc(light), f = light - i;
	into[HUES + i] += (1 - colour) * (1 - f);
	into[HUES + Math.min(i + 1, GREYS - 1)] += (1 - colour) * f;
}

/** The signature of who is in [box] (pixels of [p]); null when too little of them is in the picture to tell. */
function signature(p, box) {
	const out = new Uint8Array(3 * BINS), middle = box.head == null ? 0 : box.head - cx(box);
	for (let part = 0; part < 3; part++) {
		const x0 = box.x + 0.28 * box.w + middle, x1 = box.x + 0.72 * box.w + middle;
		const y0 = box.y + DOWN[part][0] * box.h, y1 = box.y + DOWN[part][1] * box.h;
		const counts = new Float64Array(BINS);
		let n = 0;
		for (let j = 0; j < 16; j++) for (let i = 0; i < 12; i++) {
			const x = Math.trunc(x0 + (x1 - x0) * (i + 0.5) / 12), y = Math.trunc(y0 + (y1 - y0) * (j + 0.5) / 16);
			if (x < 0 || y < 0 || x >= p.w || y >= p.h) continue;
			const at = 4 * (y * p.w + x);
			count(p.d[at], p.d[at + 1], p.d[at + 2], counts);
			n++;
		}
		if (n < 20) return null;
		for (let k = 0; k < BINS; k++) out[part * BINS + k] = Math.min(255, Math.round(Math.sqrt(counts[k] / n) * 255));
	}
	return out;
}

const grey = (d, at) => Math.trunc((d[at] * 3 + d[at + 1] * 6 + d[at + 2]) / 10);
/** The picture as 32 x 18 grey values, to tell when it cuts. */
const thumbOf = (p) => Array.from({ length: 32 * 18 }, (_, i) => grey(p.d, 4 * (Math.trunc((Math.trunc(i / 32) * 2 + 1) * p.h / 36) * p.w + Math.trunc((i % 32 * 2 + 1) * p.w / 64))));
const change = (a, b) => (a.length !== b.length || !a.length ? 0 : Math.trunc(a.reduce((sum, v, i) => sum + Math.abs(v - b[i]), 0) / a.length));

/**
 * Tells a cross-fade, which changes too little from look to look to be a cut: a second and a half on, the picture is a
 * different one, and every picture in between was a mix of the two, more of the new one each time.
 */
function fadeWatch() {
	const SPAN_MS = 1600, LEAST = 18, DIFFERENT = 0.6, OFF_MIX = 0.3;
	let kept = [], quietUntil = 0;
	/** The correlation of two pictures. */
	const alike = (a, b) => {
		const mean = (v) => v.reduce((s, x) => s + x, 0) / v.length, ma = mean(a), mb = mean(b);
		let ab = 0, aa = 0, bb = 0;
		for (let i = 0; i < a.length; i++) { const x = a[i] - ma, y = b[i] - mb; ab += x * y; aa += x * x; bb += y * y; }
		return aa * bb < 1 ? 1 : ab / Math.sqrt(aa * bb);
	};
	return {
		forget() { kept = []; quietUntil = 0; },
		/** A hard cut at [t]: nothing before it is part of a fade. */
		cut(t) { kept = []; quietUntil = t; },
		/** When the picture changed, once a fade is seen to have happened; else null. */
		look(t, thumb) {
			kept.push([t, thumb]);
			while (kept.length > 1 && kept[1][0] <= t - SPAN_MS) kept.shift();
			const [t0, from] = kept[0];
			if (t - t0 < SPAN_MS || t - t0 > SPAN_MS + 300 || t < quietUntil || from.length !== thumb.length) return null;
			const way = thumb.map((v, i) => v - from[i]);
			const length = way.reduce((s, v) => s + v * v, 0);
			if (way.reduce((s, v) => s + Math.abs(v), 0) / way.length <= LEAST || alike(from, thumb) >= DIFFERENT) return null;
			let last = -0.1, first = null;
			for (let quarter = 1; quarter <= 3; quarter++) {
				const at = t0 + Math.trunc((t - t0) * quarter / 4), mid = least(kept, (k) => Math.abs(k[0] - at))[1];
				let dot = 0;
				for (let i = 0; i < mid.length; i++) dot += (mid[i] - from[i]) * way[i];
				const share = dot / length; // of the new picture in this one
				let left = 0;
				for (let i = 0; i < mid.length; i++) { const v = mid[i] - from[i] - share * way[i]; left += v * v; }
				if (Math.sqrt(left / length) > OFF_MIX || share < last || share > 1.1) return null;
				last = share;
				if (first === null) first = share;
			}
			if (last - first <= 0.25) return null;
			/* the middle of it: from here on there is more of the new picture than of the old */
			const middle = kept.find(([, p]) => p.reduce((s, v, i) => s + (v - from[i]) * way[i], 0) >= length / 2)[0];
			quietUntil = t + SPAN_MS;
			return middle;
		},
	};
}

/** How the whole picture moved from one look to the next (the camera's pan and zoom), and how unlike they still are. */
function pictureMotion() {
	const BLOCK = 12, REACH = 8;
	let before = null, bw = 0, bh = 0;
	const small = (p) => {
		const gw = 96, gh = clamp(Math.trunc(gw * p.h / p.w), 24, 192);
		bw = gw; bh = gh;
		const out = new Int32Array(gw * gh);
		for (let i = 0; i < out.length; i++) {
			const col = i % gw, row = Math.trunc(i / gw);
			const x0 = Math.trunc(col * p.w / gw), y0 = Math.trunc(row * p.h / gh);
			const x1 = Math.max(x0 + 1, Math.trunc((col + 1) * p.w / gw)), y1 = Math.max(y0 + 1, Math.trunc((row + 1) * p.h / gh));
			let sum = 0, n = 0;
			for (let y = y0; y < y1; y += 2) for (let x = x0; x < x1; x += 2) { sum += grey(p.d, 4 * (y * p.w + x)); n++; }
			out[i] = Math.trunc(sum / n);
		}
		return out;
	};
	const median = (v) => v.sort((a, b) => a - b)[v.length >> 1];
	const still = () => ({ dx: 0, dy: 0, s: 1 });
	return {
		/** Blocks of the last picture are looked for in this one; the middle of their ways is the camera's. */
		step(p) {
			const was = before, w0 = bw, h0 = bh, now = small(p);
			before = now;
			if (!was || w0 !== bw || h0 !== bh) return { motion: still(), left: 0 };
			const found = []; // [middle x, middle y, moved x, moved y]
			let left = 0, blocks = 0;
			for (let by = 0; by < 4; by++) for (let bx = 0; bx < 6; bx++) {
				const x = REACH + Math.trunc(bx * (bw - 2 * REACH - BLOCK) / 5), y = REACH + Math.trunc(by * (bh - 2 * REACH - BLOCK) / 3);
				if (y < 0 || y + BLOCK > bh) continue;
				const off = (dx, dy) => {
					let s = 0;
					for (let j = 0; j < BLOCK; j++) for (let i = 0; i < BLOCK; i++) s += Math.abs(was[(y + j) * bw + x + i] - now[(y + dy + j) * bw + x + dx + i]);
					return s;
				};
				let best = off(0, 0), mx = 0, my = 0;
				for (let dy = -REACH; dy <= REACH; dy++) if (y + dy >= 0 && y + dy + BLOCK <= bh) for (let dx = -REACH; dx <= REACH; dx++) {
					const s = off(dx, dy);
					/* a little in favour of standing still, so that a flat wall doesn't wander */
					if (s + BLOCK * BLOCK < best) { best = s; mx = dx; my = dy; }
				}
				left += Math.trunc(best / (BLOCK * BLOCK));
				blocks++;
				let mean = 0;
				for (let j = 0; j < BLOCK; j++) for (let i = 0; i < BLOCK; i++) mean += was[(y + j) * bw + x + i];
				mean = Math.trunc(mean / (BLOCK * BLOCK));
				let spread = 0;
				for (let j = 0; j < BLOCK; j++) for (let i = 0; i < BLOCK; i++) spread += Math.abs(was[(y + j) * bw + x + i] - mean);
				if (Math.trunc(spread / (BLOCK * BLOCK)) >= 5) found.push([x + BLOCK / 2, y + BLOCK / 2, mx, my]);
			}
			const rest = blocks === 0 ? 0 : Math.trunc(left / blocks);
			if (found.length < 6) return { motion: still(), left: rest };
			const dx = median(found.map((f) => f[2])), dy = median(found.map((f) => f[3]));
			/* zoomed: blocks further out move further */
			const slopes = found.filter((f) => Math.abs(f[0] - bw / 2) >= bw / 6).map((f) => (f[2] - dx) / (f[0] - bw / 2));
			const s = slopes.length < 4 ? 1 : clamp(1 + median(slopes), 0.85, 1.18);
			return { motion: { dx: dx / bw, dy: dy / bh, s }, left: rest };
		},
	};
}

/**
 * Follows the followed person in the picture itself between the detector's finds: a template of their head and body,
 * looked for round where they were. It only answers when one place clearly fits best.
 */
function patchTracker() {
	const G = 20, R = 7, SCALES = [1, 0.94, 1.06], SURE = 0.7, SHARP = 0.08;
	let template = null;
	/** A side x side grid of brightness and two colour differences, a step of (sx, sy) pixels from (x, y). */
	const patch = (p, x, y, sx, sy, side) => {
		const out = new Float32Array(3 * side * side);
		for (let j = 0; j < side; j++) {
			const row = clamp(Math.trunc(y + (j + 0.5) * sy), 0, p.h - 1);
			for (let i = 0; i < side; i++) {
				const at = 4 * (row * p.w + clamp(Math.trunc(x + (i + 0.5) * sx), 0, p.w - 1));
				const luma = grey(p.d, at);
				out[j * side + i] = luma;
				out[side * side + j * side + i] = p.d[at + 2] - luma;
				out[2 * side * side + j * side + i] = p.d[at] - luma;
			}
		}
		return out;
	};
	/** Each channel about its own middle, the whole of length one. */
	const normalise = (t) => {
		const n = t.length / 3;
		let all = 0;
		for (let c = 0; c < 3; c++) {
			let sum = 0;
			for (let i = c * n; i < (c + 1) * n; i++) sum += t[i];
			const mean = sum / n;
			for (let i = c * n; i < (c + 1) * n; i++) { t[i] -= mean; all += t[i] * t[i]; }
		}
		const len = Math.sqrt(all);
		if (len > 0) for (let i = 0; i < t.length; i++) t[i] /= len;
		return t;
	};
	/** The normalised correlation of t with the part of area (wide across) at (dx, dy). */
	const fit = (t, area, wide, dx, dy) => {
		let dot = 0, spread = 0;
		for (let c = 0; c < 3; c++) {
			let sum = 0, square = 0, cross = 0;
			for (let j = 0; j < G; j++) {
				let a = c * wide * wide + (j + dy) * wide + dx, b = c * G * G + j * G;
				for (let i = 0; i < G; i++) {
					const v = area[a++];
					sum += v;
					square += v * v;
					cross += v * t[b++];
				}
			}
			dot += cross;
			spread += square - sum * sum / (G * G);
		}
		return spread < 1 ? -1 : dot / Math.sqrt(spread);
	};
	return {
		forget() { template = null; },
		/** The detector has them at [box] (pixels). */
		learn(p, box) {
			const t = normalise(patch(p, box.x + 0.15 * box.w, box.y, 0.7 * box.w / G, 0.55 * box.h / G, G));
			template = template ? normalise(t.map((v, i) => 0.5 * template[i] + 0.5 * v)) : t;
		},
		/** Where the one last seen at [box] is in [p]: the box moved (and a little resized). Null when unsure. */
		find(p, box) {
			if (!template) return null;
			let best = -1, bestX = 0, bestY = 0, bestScale = 1, rival = -1;
			const across = 2 * R + 1, scores = new Float64Array(across * across);
			for (const scale of SCALES) {
				const sx = 0.7 * box.w * scale / G, sy = 0.55 * box.h * scale / G;
				const mid = box.x + 0.5 * box.w, top = box.y + 0.275 * box.h * (1 - scale), wide = G + 2 * R;
				const area = patch(p, mid - 0.5 * wide * sx, top - R * sy, sx, sy, wide);
				let here = -1, hx = 0, hy = 0;
				for (let dy = 0; dy < across; dy++) for (let dx = 0; dx < across; dx++) {
					const v = fit(template, area, wide, dx, dy);
					scores[dy * across + dx] = v;
					if (v > here) { here = v; hx = dx; hy = dy; }
				}
				let other = -1;
				for (let dy = 0; dy < across; dy++) for (let dx = 0; dx < across; dx++) if (Math.abs(dx - hx) > Math.trunc(R / 2) || Math.abs(dy - hy) > Math.trunc(R / 2)) other = Math.max(other, scores[dy * across + dx]);
				/* (a change of size must fit clearly better than none) */
				if (here > best + (scale === 1 ? 0 : 0.01)) {
					best = here; rival = other; bestScale = scale;
					bestX = (hx - R) * sx; bestY = (hy - R) * sy;
				}
			}
			if (best < SURE || best - rival < SHARP) return null;
			const w = box.w * bestScale, h = box.h * bestScale;
			return { x: box.x + box.w / 2 + bestX - w / 2, y: box.y + 0.275 * box.h * (1 - bestScale) + bestY, w, h, score: best };
		},
	};
}

/* ------------------------------------------------------------------ what the detector is run on */

/** Two squares [left, top, width, height] at the ends of a long picture: a small person is twice as big in them. */
function tiles(w, h) {
	const side = Math.min(w, h);
	if (Math.max(w, h) < side * N.TILE_SHAPE) return [];
	return w > h ? [[0, 0, side, side], [w - side, 0, side, side]] : [[0, 0, side, side], [0, h - side, side, side]];
}
/** Smaller squares over all of the picture, overlapping: someone tiny or half hidden is larger in them. */
function close(w, h) {
	const side = Math.trunc(Math.min(w, h) * 2 / 3), step = Math.trunc(side * 4 / 5);
	const places = (length) => {
		const n = Math.trunc((length - side + step - 1) / step) + 1;
		return n <= 1 ? [0] : Array.from({ length: n }, (_, i) => Math.trunc(i * (length - side) / (n - 1)));
	};
	return places(h).flatMap((y) => places(w).map((x) => [x, y, side, side]));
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

/**
 * A port of the phone app's core/SubjectLooker.kt, over a [w] x [h] picture. A full look is the whole picture and, for people
 * far off, two square halves of it: in the first second, about once a second, and at a hard cut. In between, while somebody
 * is followed, the detector looks at a square round them, and where it misses them the picture itself says where they went.
 * Once they are lost, every look searches one more part of the picture, until they are found. [detect](part) gives the
 * people in that part ([left, top, width, height]), in its own pixels, and [face](part) the faces, likewise; [person]: the signature of who was chosen, when somebody was.
 */
function looker(w, h, { detect, face = null, person = null }) {
	let runs = 0, started = -1, fullAt = 0, windowAt = 0, lookedAt = 0, before = null, swept = 0;
	/* the person followed, in pixels; when the detector last had them, and when they were last placed at all */
	let them = null, seenAt = 0, heldAt = 0, model = person;
	const camera = pictureMotion(), fades = fadeWatch(), patch = patchTracker();

	const run = (part) => {
		runs++;
		return detect(part).map((b) => Object.assign({}, b, { x: b.x + part[0], y: b.y + part[1] }));
	};
	const whole = (part) => merge(run(part).filter((b) => !cutByTile(b, part, w, h)));
	const full = (t) => {
		fullAt = t;
		windowAt = t;
		let found = run([0, 0, w, h]);
		/* the followed one filling much of the frame needs no closer look; a small figure far off does */
		const at = them, big = (b) => b.h >= N.BIG_H * h && b.score >= N.BIG_SCORE;
		const large = at ? at.h >= N.BIG_H * h && found.some((b) => big(b) && Math.hypot(cx(b) - cx(at), cy(b) - cy(at)) < at.h / 2) : found.some(big);
		if (!large) for (const tile of tiles(w, h)) found = found.concat(run(tile).filter((b) => !cutByTile(b, tile, w, h)));
		return merge(found);
	};
	/** Lost: one part of the picture a look, round and round, each closer than the whole. */
	const sweep = () => {
		const parts = [[0, 0, w, h]].concat(tiles(w, h), close(w, h));
		return whole(parts[swept++ % parts.length]);
	};

	const signed = (found, picture) => (!picture ? found : found.map((b) => (b.sig ? b : Object.assign({}, b, { sig: signature(picture, b) }))));
	/** A box this near is wider than an upright crop, and its middle may be an arm: their face says where they are. */
	const faced = (found) => (!face ? found : found.map((b) => {
		if (!(b.h >= N.NEAR_TALL * h && b.w >= N.NEAR_WIDE * w) && !(b.h >= N.ARM_TALL * h && b.w >= N.ARM_WIDE * b.h && b.score >= N.START_SCORE)) return b;
		const left = clamp(Math.trunc(b.x), 0, w - 2), top = clamp(Math.trunc(b.y), 0, h - 2);
		const part = [left, top, clamp(Math.trunc(b.w), 2, w - left), clamp(Math.trunc(b.h * 0.75), 2, h - top)];
		const there = most(face(part), (f) => f.score * f.w * f.h);
		return there ? Object.assign({}, b, { head: part[0] + there.x + there.w / 2 }) : b;
	}));

	const follow = (b, t, picture) => {
		them = b; seenAt = t; heldAt = t;
		if (b.score < N.START_SCORE) return;
		if (b.sig) {
			if (!model) model = b.sig;
			else if (likeSig(model, b.sig) >= N.SOME_LIKE) model = mixSig(model, b.sig, N.LEARN);
		}
		if (picture) patch.learn(picture, b);
	};

	/** Which of [found] is the one followed: near where they were and not unlike them, or, anywhere, clearly like them. */
	const pick = (found, t) => {
		const was = them;
		const alike = (b) => (!model || !b.sig ? null : likeSig(model, b.sig));
		if (was) {
			const gate = N.GATE + N.GATE_PER_S * (t - seenAt) / 1000;
			let best = null, m = Infinity;
			for (const b of found) {
				if (Math.max(b.h, was.h) / Math.max(1, Math.min(b.h, was.h)) > N.SIZE_GATE) continue;
				const d = Math.hypot(cx(b) - cx(was), cy(b) - cy(was)) / Math.max(was.h, 0.1 * h), a = alike(b);
				if (d > gate || (a !== null && a < N.NEAR_LIKE)) continue;
				const s = d + (1 - (a === null ? N.UNTOLD : a)) + 0.5 * (1 - b.score);
				if (s < m) { m = s; best = b; }
			}
			if (best) return best;
		}
		const same = found.filter((b) => b.score >= N.START_SCORE && alike(b) !== null && alike(b) >= N.SAME_LIKE);
		return most(same, alike);
	};

	/** Nobody of theirs: the most prominent is followed, until the path is worked out over the whole. */
	const begin = (found, t, picture) => {
		if (them && t - started > N.START_MS) return;
		const best = most(found.filter((b) => b.score >= N.START_SCORE), (b) => b.w * b.h * (1 - Math.abs((b.x + b.w / 2) / w - 0.5)));
		if (!best) return;
		patch.forget();
		follow(best, t, picture);
	};

	/**
	 * The look at [t] ms. [thumb]: the picture as a few grey values, to tell when it cuts; [picture]: the small picture
	 * itself, without which nobody is known by their looks and nothing is followed between finds.
	 */
	function look(t, thumb, picture = null) {
		if (started < 0 || t < lookedAt) { started = t; them = null; model = person; patch.forget(); fades.forget(); }
		const shift = picture ? camera.step(picture) : null;
		const changed = before ? change(before, thumb) : 0;
		/* two cameras on the same stage are alike on the whole, and unlike block by block */
		const cut = !!before && t > lookedAt && (changed > N.CUT_CHANGE || (!!shift && shift.left > N.CUT_LEFT && changed > Math.trunc(N.CUT_CHANGE / 3)));
		before = thumb;
		lookedAt = t;
		if (cut) { them = null; patch.forget(); fades.cut(t); }
		const faded = fades.look(t, thumb);
		/* gone too long to be where they were */
		if (them && t - seenAt > N.LOST_MS) { them = null; patch.forget(); }
		const motion = cut || !shift ? null : shift.motion;
		if (motion && them) {
			const at = moved({ x: them.x / w, y: them.y / h, w: them.w / w, h: them.h / h }, motion);
			them = Object.assign({}, them, { x: at.x * w, y: at.y * h, w: at.w * w, h: at.h * h });
		}

		const was = them, lost = !was || t - heldAt > N.LOST_AFTER_MS;
		let found = [], looked = false, searched = false;
		if (cut || t - started <= N.START_MS || t - fullAt >= N.FULL_EVERY_MS) { found = full(t); looked = true; searched = true; }
		else if (lost) { found = sweep(); looked = true; }
		else if (t - windowAt >= N.WINDOW_EVERY_MS) { found = whole(lookWindow(was, w, h)); windowAt = t; looked = true; }
		found = faced(signed(found, picture));
		let mine = looked ? pick(found, t) : null;

		let guessed = null;
		const at = them;
		if (!mine && at && picture && t - seenAt <= N.HOLD_MS) {
			const box = patch.find(picture, at);
			if (box) {
				them = box; heldAt = t;
				guessed = Object.assign({}, box, { sig: signature(picture, box), tracked: true, head: at.head == null ? null : cx(box) + (at.head - cx(at)) * box.w / at.w });
			}
		}
		/* the close look missed them and the picture doesn't say: the whole of it, at once */
		if (!mine && !guessed && looked && !searched && was && !lost) {
			found = faced(signed(full(t), picture));
			mine = pick(found, t);
		}
		if (mine) follow(mine, t, picture);
		else if (looked && !person) begin(found, t, picture);

		return { t, boxes: (guessed ? found.concat([guessed]) : found).map((b) => {
			const x = clamp(b.x / w, 0, 1), y = clamp(b.y / h, 0, 1);
			const out = { x, y, w: clamp(b.w / w, 0, 1 - x), h: clamp(b.h / h, 0, 1 - y), score: b.score };
			if (b.sig && (b.tracked || b.score >= N.SIGNED)) out.sig = b.sig;
			if (b.tracked) out.tracked = true;
			if (b.head != null) out.head = clamp(b.head / w, 0, 1);
			return out;
		}), cut, motion, faded };
	}

	return { look, get runs() { return runs; } };
}

/* ------------------------------------------------------------------ what was found of a video */

/**
 * What the person [tap] ({ atMs, x, y }) chose looks like, from the find under the finger at the look nearest the tap that has
 * one (most looks have only the person followed); null when none within a second says.
 */
function personOf(looks, tap) {
	const under = (l) => l.boxes.filter((b) => b.sig && tap.x >= b.x && tap.x <= b.x + b.w && tap.y >= b.y && tap.y <= b.y + b.h);
	const at = least(looks.filter((l) => Math.abs(l.t - tap.atMs) <= 1000 && under(l).length), (l) => Math.abs(l.t - tap.atMs));
	return at ? least(under(at), (b) => b.w * b.h).sig : null;
}

/** What a second look found at a time joins the look kept of it in [looks]: its finds that weren't there. */
function secondLook(looks, l) {
	const at = least(looks.map((x, i) => i), (i) => Math.abs(looks[i].t - l.t));
	const kept = at === null ? null : looks[at];
	if (!kept || Math.abs(kept.t - l.t) >= N.QUICK_MS) { looks.push(Object.assign({}, l, { cut: null, motion: null, faded: null })); return; }
	/* (the detector's find of someone takes the place of where the picture alone said they were) */
	const real = (b) => !b.tracked, boxes = merge(kept.boxes.filter(real).concat(l.boxes.filter(real)));
	const guessed = kept.boxes.concat(l.boxes).filter((g) => g.tracked && !boxes.some((b) => merge([b, g]).length === 1)).slice(0, 1);
	looks[at] = Object.assign({}, kept, { boxes: boxes.concat(guessed) });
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
	for (const f of follows.slice().sort((a, b) => a.fromMs - b.fromMs)) {
		/* the chosen person, found again by what they look like through the whole file, from this part's start on */
		const theirs = with_({ t: f.atMs, x: f.x, y: f.y }).shots;
		shots = shots.map((shot, n) => {
			const there = theirs[n] && theirs[n].seen;
			if (!there || (f.fromMs >= shot.toMs && n !== shots.length - 1)) return shot;
			/* the person before is left a moment early and the new one taken a moment late: the crop goes over, it doesn't jump */
			const half = f.fromMs - shot.fromMs < GLIDE_HALF ? 0 : GLIDE_HALF;
			return Object.assign({}, shot, { seen: shot.seen.filter((x) => x[0] < f.fromMs - half).concat(there.filter((x) => x[0] >= f.fromMs + half)) });
		});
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
	faces: 'track/blaze_face_short_range.tflite',
};

/** Can this browser do it? { ok, why }. Plain http is enough: nothing here needs a secure page. */
function can() {
	/* the smallest module using SIMD, which the library's wasm needs */
	const simd = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 96, 0, 1, 123, 3, 2, 1, 0, 10, 10, 1, 8, 0, 65, 0, 253, 15, 253, 98, 11]);
	const ok = typeof WebAssembly === 'object' && WebAssembly.validate(simd) && typeof Worker === 'function' &&
		typeof createImageBitmap === 'function' && typeof OffscreenCanvas === 'function' && typeof indexedDB === 'object';
	return ok ? { ok, why: '' } : { ok, why: 'This browser can’t follow a person in a video.' };
}

/* What has been found is kept per file, in a database of its own. Version 2: looks say what people look like; the ones
 * of version 1 don't, so they are let go and the video is looked through again. */
function store(mode, work) {
	return new Promise((resolve) => {
		let open;
		try { open = indexedDB.open('obsdirector-track', 2); } catch { return resolve(null); }
		open.onupgradeneeded = () => {
			if (open.result.objectStoreNames.contains('files')) open.result.deleteObjectStore('files');
			open.result.createObjectStore('files', { keyPath: 'key' });
		};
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
 * Plays [video] fast from [from] ms and calls [look](ms) about every [step]() ms of it, on the frame then showing;
 * pauses while [busy](), and plays slower if looks come late. Ends true at the video's end or when stopped,
 * false if this browser stops handing over frames (a hidden tab, say): stepping carries on from there.
 * Looks up to [to] ms, and ends true there too.
 */
function play(video, from, look, busy, stopped, to = Infinity, step = () => N.LOOK_MS) {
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
			if (ms - next >= step() && !video.seeking) {
				/* a busy machine showed the pictures faster than they came here: back to the moment missed, and slower */
				rate = Math.max(1, rate / 2);
				video.playbackRate = rate;
				video.currentTime = next / 1000;
			} else if (ms >= next) {
				/* a 60 Hz screen shows a frame every 17 ms: faster than this and looks would be passed over */
				rate = ms - next > step() / 2 ? Math.max(1, rate * 0.7) : Math.min(step() / 25, rate * 1.05);
				video.playbackRate = rate;
				next = (Math.floor(ms / step()) + 1) * step();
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
 * The people in a video, about 10 looks a second (5 where this device can't keep up with that). [source]: { url, name, size }. A second, unseen <video> is
 * played fast through it (stepped, where a browser can't). Kept on this device by name, size and length, so
 * a stretch is done once; stopped with [signal] (an AbortSignal) it answers with what it has (done: false) and
 * carries on from there next time. [need]: the stretches ([from, to] in ms) wanted, else the whole video.
 * A finder that stops answering ([quietMs], while loading [loadMs], of the page being in sight) is a failure.
 * [tap] ({ atMs, x, y }): looks through [need] again for the person chosen there, so that they are followed closely and not
 * only seen at the full looks; what is found joins the looks kept, and a stretch is done once for each person.
 * [onProgress](fraction of what is wanted, looks, covered). Returns { looks, covered (the stretches looked
 * through), width, height, durationMs, done, runs (of the detector, this time) }.
 */
async function find({ url, name, size = 0 }, { onProgress = () => {}, signal, need = null, quietMs = N.QUIET_MS, loadMs = N.LOAD_MS, tap = null } = {}) {
	const able = can();
	if (!able.ok) throw new Error(able.why);
	const video = document.createElement('video');
	video.muted = true; video.playsInline = true; video.preload = 'auto';
	const workers = [];
	/* why there are no finders any more (stopped, or one stopped answering) */
	let dead = null, watch = 0, quiet = 0, limit = loadMs;
	const halt = (why) => {
		if (dead) return;
		dead = why;
		for (const x of workers) x.end();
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
		let covered = kept ? kept.covered : [];
		const again = kept && kept.again ? kept.again : {};
		const person = tap ? personOf(looks, tap) : null, who = tap ? tap.atMs + ',' + tap.x + ',' + tap.y : '';
		const sofar = () => (tap ? again[who] || [] : covered);
		const wanted = joined(need ? need.map(([a, b]) => [Math.max(0, a), Math.min(durationMs, b)]) : [[0, durationMs]]);
		const length = (list) => list.reduce((sum, [a, b]) => sum + b - a, 0);
		/* (nobody under the finger at that look: there is no one to look for) */
		const todo = () => (tap && !person ? [] : missing(wanted, sofar()));
		const fraction = () => (length(wanted) ? Math.max(0, 1 - length(todo()) / length(wanted)) : 1);
		let runs = 0;
		const result = () => ({ looks: looks.sort((a, b) => a.t - b.t), covered, width, height, durationMs, done: !todo().length, runs });
		if (!todo().length) { onProgress(1, looks, covered); return result(); }
		const keep = () => store('readwrite', (s) => s.put({ key, looks, covered, again, width, height, durationMs }));
		const stopped = () => !!(signal && signal.aborted);
		if (stopped()) return result();

		/* one worker: each look follows from the one before (who is followed, where the picture moved) */
		workers.push(startWorker(() => { quiet = 0; }));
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
		/* the time a look takes, evened out: whether this device keeps up with the quick rate */
		let takes = 0, apart = N.QUICK_MS;
		for (const [from, to] of todo()) {
			const worker = workers[0];
			await worker.ask({ stretch: { w, h, person } });
			let saved = Date.now(), tail = Promise.resolve(), failed = null, last = -1, waiting = 0;
			/* the frame showing now, at [t]: taken at once, looked at in turn */
			const look = (t) => {
				if (dead) return;
				waiting++;
				const picture = createImageBitmap(video, small);
				tail = tail.then(async () => {
					const p = await picture;
					if (dead) { p.close(); return; }
					const got = await worker.ask({ picture: p, t }, [p]);
					waiting--;
					runs += got.runs;
					takes = 0.95 * takes + 0.05 * got.ms;
					apart = takes > N.QUICK_MS ? N.LOOK_MS : N.QUICK_MS;
					const found = got.look;
					if (tap) secondLook(looks, found);
					else {
						const at = looks.findIndex((x) => x.t === found.t);
						if (at < 0) looks.push(found); else looks[at] = found;
					}
					last = Math.max(last, t);
					const stretch = [from, Math.min(to, t + N.LOOK_MS)];
					if (tap) again[who] = joined((again[who] || []).concat([stretch]));
					else covered = joined(covered.concat([stretch]));
					onProgress(Math.min(1, fraction()), looks, covered);
					if (Date.now() - saved > 10000) { saved = Date.now(); await keep(); }
				}).catch((e) => { failed = failed || e; });
			};
			const busy = () => waiting >= 3 || !!failed || !!dead;
			const next = () => (last < 0 ? from : (Math.floor(last / apart) + 1) * apart);
			const seek = async (ms) => { if (video.currentTime !== ms / 1000) await once(video, 'seeked', () => { video.currentTime = ms / 1000; }); };
			let through = false;
			if (video.requestVideoFrameCallback) {
				await seek(from);
				through = await play(video, from, look, busy, () => stopped() || !!failed || !!dead, to, () => apart);
				await tail;
				through = through && !stopped();
			}
			for (let at = next(); !through && !failed && !dead && !stopped(); at += apart) {
				if (at >= to) { through = true; break; }
				await seek(at);
				look(at);
				/* pictures are looked at while the next are fetched */
				if (busy()) await tail;
			}
			await tail;
			if (!stopped() && (dead || failed)) throw dead ? new Error(dead) : failed;
			if (through && !stopped()) {
				if (tap) again[who] = joined((again[who] || []).concat([[from, to]]));
				else covered = joined(covered.concat([[from, to]]));
			}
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
	let detector = null, faces = null, canvas = null, pen = null, looking = null, picture = null;
	const image = ([left, top, width, height]) => pen.getImageData(left, top, width, height);
	const boxOf = (d) => ({ x: d.boundingBox.originX, y: d.boundingBox.originY, w: d.boundingBox.width, h: d.boundingBox.height, score: d.categories[0].score });
	const detect = (part) => detector.detect(image(part)).detections.map(boxOf);
	/* the faces in one part, in that part's own pixels, as [detect] gives people */
	const face = (part) => faces.detect(image(part)).detections.map(boxOf);
	self.onmessage = async (e) => {
		try {
			if (e.data.load) {
				const files = e.data.load;
				self.importScripts(files.library);
				const where = { wasmLoaderPath: files.loader, wasmBinaryPath: files.wasm };
				detector = await self.Vision.ObjectDetector.createFromOptions(where, {
					baseOptions: { modelAssetPath: files.model, delegate: 'CPU' },
					runningMode: 'IMAGE', categoryAllowlist: ['person'], scoreThreshold: N.MIN_SCORE, maxResults: N.MAX_BOXES,
				});
				faces = await self.Vision.FaceDetector.createFromOptions(where, {
					baseOptions: { modelAssetPath: files.faces, delegate: 'CPU' }, runningMode: 'IMAGE', minDetectionConfidence: 0.5,
				});
				self.postMessage({ ready: true });
				return;
			}
			if (e.data.stretch) {
				looking = looker(e.data.stretch.w, e.data.stretch.h, { detect, face, person: e.data.stretch.person });
				self.postMessage({ ready: true });
				return;
			}
			const began = performance.now(), bitmap = e.data.picture, w = bitmap.width, h = bitmap.height;
			if (!canvas || canvas.width !== w || canvas.height !== h) {
				canvas = new OffscreenCanvas(w, h);
				pen = canvas.getContext('2d', { willReadFrequently: true });
			}
			pen.drawImage(bitmap, 0, 0);
			bitmap.close();
			picture = { w, h, d: pen.getImageData(0, 0, w, h).data };
			const before = looking.runs, look = looking.look(e.data.t, thumbOf(picture), picture);
			self.postMessage({ look, runs: looking.runs - before, ms: performance.now() - began });
		} catch (err) {
			self.postMessage({ error: 'The person finder failed: ' + (err && err.message || err) });
		}
	};
}

const SubjectTrack = { N, iou, merge, chooseSubject, cropSize, cropPath, can, find, looker, lookWindow, tiles, close, cutByTile, signature, likeSig, mixSig, fadeWatch, pictureMotion, personOf, secondLook, joined, missing, planTrack, mark, lostSpans, tapped, followed, needs, anyone, subjectAt };
if (typeof module === 'object' && module.exports) module.exports = SubjectTrack;
else if (typeof window === 'object') window.SubjectTrack = SubjectTrack;
else work();
})();
