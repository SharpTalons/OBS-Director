/*
 * OBS Director: checks of subject tracking (src/web/track.js): the maths in node, then the person finder
 * for real in a browser, served as the PC serves it: plain http by a name (not a secure context), its
 * Content-Security-Policy, and no internet.
 *
 * media/male_full_height_hands.jpg is MediaPipe's own test picture (Apache-2.0,
 * storage.googleapis.com/mediapipe-assets). media/walk.webm is that picture moved across a plain wall:
 *   ffmpeg -f lavfi -i color=c=0xcfcabc:s=1280x720:r=25:d=8 -loop 1 -i male_full_height_hands.jpg \
 *     -filter_complex "[1]scale=-2:420[p];[0][p]overlay=x='60+(W-w-120)*t/8':y=150:shortest=1" \
 *     -t 8 -c:v libvpx-vp9 -b:v 0 -crf 45 -g 50 -an walk.webm
 */
'use strict';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const http = require('node:http');
const path = require('node:path');
const T = require('../../src/web/track.js');

const W = 1920, H = 1080;
const NINE = { width: W, height: H, canvasW: 9, canvasH: 16 };

/** A standing person: centre [x] 0..1, [w] wide, [h] tall, their top at [y]. */
const person = (x, w = 0.1, h = 0.5, y = 0.3, score = 0.8) => ({ x: x - w / 2, y, w, h, score });
/** Looks every 200 ms; [at](seconds) says who is there. */
const film = (seconds, at) => Array.from({ length: Math.max(1, Math.ceil(seconds * 5 - 1e-9)) }, (_, i) => ({ t: i * 200, boxes: at(i / 5).filter(Boolean) }));

function run(looks, durationMs, shape = NINE, tap = null) {
	const subject = T.chooseSubject(looks, { width: shape.width, height: shape.height, durationMs, tap });
	return { subject, path: T.cropPath(subject, shape) };
}

/** Everyone followed, as [{ x: their middle }]. */
const followed = (subject) => subject.shots.flatMap((s) => s.seen.map(([, b]) => ({ x: b.x + b.w / 2 })));

/** At every frame (60 a second) the head and shoulders of [truth](seconds) are inside, as far as the picture allows. */
function holds(p, truth, durationMs, skip = () => false) {
	const clamp = (v, size) => Math.max(size / 2, Math.min(1 - size / 2, v));
	for (let f = 0; f * 1000 / 60 <= durationMs; f++) {
		const ms = f * 1000 / 60, c = p.at(ms);
		assert.ok(c.x >= p.cropW / 2 - 1e-6 && c.x <= 1 - p.cropW / 2 + 1e-6 && c.y >= p.cropH / 2 - 1e-6 && c.y <= 1 - p.cropH / 2 + 1e-6, `past the picture's edge at ${ms}`);
		const b = skip(ms) ? null : truth(ms / 1000);
		if (!b) continue;
		for (const [axis, size, from, to] of [['x', p.cropW, b.x + 0.2 * b.w, b.x + 0.8 * b.w], ['y', p.cropH, b.y, b.y + b.h / 3]]) {
			const lo = clamp(to - 0.42 * size, size), hi = clamp(from + 0.42 * size, size);
			assert.ok(c[axis] >= lo - 1e-5 && c[axis] <= hi + 1e-5, `${axis} ${c[axis].toFixed(4)} outside ${lo.toFixed(4)}..${hi.toFixed(4)} at ${(ms / 1000).toFixed(3)} s`);
		}
	}
}

/** The fastest the crop moves (picture widths a second) and changes speed (a second squared), at 60 a second. */
function motion(p, fromMs, toMs, axis = 'x') {
	let speed = 0, change = 0, a = null, v = null;
	for (let ms = fromMs; ms <= toMs; ms += 1000 / 60) {
		const c = p.at(ms)[axis], now = a === null ? null : (c - a) * 60;
		if (now !== null) speed = Math.max(speed, Math.abs(now));
		if (v !== null) change = Math.max(change, Math.abs(now - v) * 60);
		a = c; v = now;
	}
	return { speed, change };
}

const noise = (i) => (Math.sin(i * 12.9898) * 43758.5453 % 1) * 0.004;

test('standing still: a perfectly still crop, whatever the detector jitters or the person sways', () => {
	const cw = T.cropSize(W, H, 9, 16).w;
	const sway = (s) => person(0.4 + 0.035 * cw * Math.sin(s * 2));
	for (const truth of [sway, (s) => person(0.4 + noise(Math.round(s * 5)), 0.1 + noise(Math.round(s * 5) + 7))]) {
		const { path: p } = run(film(60, (s) => [truth(s)]), 60000);
		const m = motion(p, 0, 60000);
		assert.equal(m.speed, 0);
		assert.equal(m.change, 0);
		assert.ok(Math.abs(p.at(30000).x - 0.4) < 0.04 * cw + 0.004);
		holds(p, truth, 60000);
		assert.deepEqual(p.lost, []);
	}
});

test('a slow walk is followed smoothly', () => {
	const truth = (s) => person(0.2 + 0.03 * Math.max(0, Math.min(20, s - 5)));
	const { path: p } = run(film(30, (s) => [truth(s)]), 30000);
	holds(p, truth, 30000);
	const m = motion(p, 0, 30000);
	assert.ok(m.speed < 0.04, 'speed ' + m.speed);
	assert.ok(m.change < 0.08, 'change ' + m.change);
	assert.equal(motion(p, 0, 3000).speed, 0);
	assert.equal(motion(p, 28000, 30000).speed, 0);
});

test('a fast run across never leaves the crop', () => {
	const truth = (s) => person(0.08 + 0.6 * Math.max(0, Math.min(1.4, s - 4)));
	const { path: p, subject } = run(film(10, (s) => [truth(s)]), 10000);
	assert.deepEqual(p.cuts, []);
	holds(p, truth, 10000);
	/* it looks ahead: it sets off before the run and never has to outrun it */
	assert.ok(motion(p, 0, 10000).speed < 0.75);
	assert.ok(p.at(3900).x > p.at(0).x);
});

test('a stranger crossing does not take the crop, seen beside or hiding the speaker', () => {
	const me = () => person(0.3);
	const them = (s) => (s > 3 && s < 9 ? person(0.95 - 0.15 * (s - 3), 0.11, 0.55, 0.28) : null);
	const hidden = (s) => them(s) && Math.abs(them(s).x - me().x) < 0.07;
	for (const looks of [film(12, (s) => [me(), them(s)]), film(12, (s) => [them(s), hidden(s) ? null : me()])]) {
		const { path: p, subject } = run(looks, 12000);
		assert.ok(followed(subject).every((q) => Math.abs(q.x - 0.3) < 1e-9), 'followed the stranger');
		assert.equal(motion(p, 0, 12000).speed, 0);
		holds(p, me, 12000);
	}
});

/** The crop's largest step in 100 ms: FAST is more than it ever takes following someone who runs. */
const step = (p, ms) => { let most = 0; for (let t = 0; t <= ms - 100; t += 10) most = Math.max(most, Math.abs(p.at(t + 100).x - p.at(t).x)); return most; };
const FAST = 0.06;

test('lost and back: within 2 s the gap is filled, longer is "lost", and the crop stays, then glides there in time', () => {
	const short = run(film(10, (s) => [s > 4 && s < 5.5 ? null : person(0.2 + 0.05 * s)]), 10000);
	assert.deepEqual(short.path.lost, []);
	holds(short.path, (s) => person(0.2 + 0.05 * s), 9800);

	/* gone, and back at another place: in frame from the first look, and no quicker on the way than in following */
	for (const [from, there, gone, back] of [[0.25, 0.7, 4, 12], [0.2, 0.8, 6, 12.2], [0.5, 0.06, 6, 12.2], [0.5, 0.94, 6, 12.2], [0.12, 0.88, 6, 8]]) {
		const truth = (s) => (s < gone ? person(from) : s >= back ? person(there) : null);
		const { path: p } = run(film(20, (s) => [truth(s)]), 20000);
		assert.equal(p.lost.length, 1);
		holds(p, truth, 20000, (ms) => ms > gone * 1000 - 200 && ms < back * 1000);
		assert.ok(step(p, 20000) <= FAST, 'a step of ' + step(p, 20000) + ' from ' + from + ' to ' + there);
		if (back - gone > 4) assert.ok(Math.abs(p.at(gone * 1000).x - p.at(gone * 1000 + 500).x) < 1e-9, 'it stays where they were until it goes over');
		assert.ok(Math.abs(p.at(18000).x - p.at(back * 1000).x) < 0.1);
	}
});

test('lost at the very start and end, or back only for a moment: there before and after, and never a snap', () => {
	const only = run(film(20, (s) => [s >= 5 && s <= 9 ? person(0.75) : null]), 20000).path;
	for (let t = 0; t <= 20000; t += 16) assert.ok(Math.abs(only.at(t).x - 0.75) < 0.02, 'at ' + t);
	const moment = run(film(20, (s) => [s < 5 || s >= 15 ? person(0.25) : s === 10 ? person(0.75) : null]), 20000).path;
	holds(moment, (s) => (s < 4.8 ? person(0.25) : s === 10 ? person(0.75) : s >= 15 ? person(0.25) : null), 20000, (ms) => (ms > 4600 && ms < 15000 && ms !== 10000));
	assert.ok(step(moment, 20000) <= FAST, 'a step of ' + step(moment, 20000));
});

test('what is not known yet is not looked ahead: still being looked through, it stays', () => {
	const soFar = run(film(11, (s) => [s >= 6 ? null : person(0.2)]), 11000).path;
	for (let t = 6000; t <= 11000; t += 100) assert.ok(Math.abs(soFar.at(t).x - soFar.at(6000).x) < 1e-9);
});

test('the same paths as the phone app, to the millionth', () => {
	const numbers = require('./media/track-numbers.json');
	for (const [name, value] of Object.entries(numbers.maths)) assert.equal(T.N[name], value, name);
	assert.equal(numbers.cases.length, 5);
	for (const c of numbers.cases) {
		const [width, height] = c.picture;
		const p = T.cropPath(T.chooseSubject(c.looks, { width, height, durationMs: c.durationMs }), { width, height, canvasW: c.canvas, canvasH: 1 });
		assert.ok(Math.abs(p.cropW - c.cropW) < 1e-6 && Math.abs(p.cropH - c.cropH) < 1e-6, c.name);
		assert.deepEqual(p.lost.map((l) => [l.fromMs, l.toMs]), c.lost, c.name);
		assert.deepEqual(p.cuts, c.cuts, c.name);
		for (const q of c.path) { const got = p.at(q.t); assert.ok(Math.abs(got.x - q.x) < 1e-6 && Math.abs(got.y - q.y) < 1e-6, c.name + ' at ' + q.t + ': ' + got.x + ',' + got.y + ' not ' + q.x + ',' + q.y); }
	}
});

test('a picture cut: the crop jumps, and is still on each side', () => {
	const truth = (s) => (s < 5 ? person(0.2) : person(0.8, 0.2, 0.8, 0.15));
	const { path: p } = run(film(10, (s) => [truth(s)]), 10000);
	assert.deepEqual(p.cuts, [4900]);
	holds(p, truth, 10000, (ms) => ms > 4800 && ms < 5000);
	assert.equal(motion(p, 0, 4899).speed, 0);
	assert.equal(motion(p, 4901, 10000).speed, 0);
	assert.ok(p.at(4901).x - p.at(4899).x > 0.4);
});

test('one missed person and one false box are not a cut', () => {
	/* (looks as the finder makes them, saying what each one looks like: the false box is like nobody) */
	const red = Uint8Array.from({ length: 36 }, (_, i) => (i % 12 ? 0 : 255)), blue = Uint8Array.from({ length: 36 }, (_, i) => (i % 12 === 5 ? 255 : 0));
	const speaker = () => Object.assign(person(0.3), { sig: red }), speck = () => Object.assign(person(0.85, 0.05, 0.2), { sig: blue });
	const { subject, path: p } = run(film(6, (s) => [Math.abs(s - 3) < 0.05 ? speck() : speaker()]), 6000);
	assert.deepEqual(p.cuts, []);
	assert.ok(followed(subject).every((q) => Math.abs(q.x - 0.3) < 1e-9));
});

test('two people: the bigger, more central one, or the one tapped', () => {
	const looks = film(8, () => [person(0.15, 0.08, 0.4), person(0.55, 0.12, 0.6, 0.25)]);
	const big = () => person(0.55, 0.12, 0.6, 0.25);
	const { path: p } = run(looks, 8000);
	holds(p, big, 8000);
	const tapped = run(looks, 8000, NINE, { t: 3000, x: 0.15, y: 0.5 });
	holds(tapped.path, () => person(0.15, 0.08, 0.4), 8000);
	assert.equal(followed(tapped.subject).length, 40);
});

test('at the edge of the picture the crop stops at the edge', () => {
	for (const x of [0.02, 0.98]) {
		const truth = () => person(x, 0.04);
		const { path: p } = run(film(5, () => [truth()]), 5000);
		holds(p, truth, 5000);
		assert.ok(Math.abs(p.at(2000).x - (x < 0.5 ? p.cropW / 2 : 1 - p.cropW / 2)) < 1e-6);
	}
});

test('a canvas wider than the picture moves up and down; a tall person keeps the top of their head', () => {
	const shape = { width: 1080, height: 1920, canvasW: 1, canvasH: 1 };
	const truth = (s) => person(0.5, 0.3, 0.45, 0.02 + 0.05 * s);
	const { path: p } = run(film(10, (s) => [truth(s)]), 10000, shape);
	assert.equal(p.cropW, 1);
	holds(p, truth, 9800);
	const tall = run(film(3, () => [person(0.5, 0.9, 0.98, 0.01)]), 3000, { ...NINE, canvasW: 64, canvasH: 9 });
	assert.ok(tall.path.rect(1000).y <= 0.01);
});

test('nobody at all, nobody looked at, and a very short clip', () => {
	for (const looks of [film(10, () => []), []]) {
		const { path: p } = run(looks, 10000);
		assert.deepEqual(p.at(5000), { x: 0.5, y: 0.5 });
		assert.deepEqual(p.lost, [{ fromMs: 0, toMs: 10000 }]);
	}
	for (const ms of [0, 1, 40, 300]) {
		const { path: p } = run(film(ms / 1000, () => [person(0.8)]), ms);
		holds(p, () => person(0.8), ms);
		assert.deepEqual(p.lost, []);
	}
});

test('3 hours are worked out in seconds', () => {
	const truth = (s) => person(0.5 + 0.35 * Math.sin(s / 20), 0.08);
	const looks = film(3 * 3600, (s) => [truth(s), person(0.9, 0.05, 0.3, 0.6)]);
	const started = performance.now();
	const { path: p } = run(looks, 3 * 3600000);
	const took = performance.now() - started;
	console.log(`# 3 hours: ${Math.round(took)} ms`);
	assert.ok(took < 15000, took + ' ms');
	holds(p, truth, 3 * 3600000 - 200);
});

/* ---------------- keeping to the same person: the phone app's SubjectIdentityTest ---------------- */

const PW = 640, PH = 360, RED = [192, 32, 32], BLUE = [32, 48, 192];
/** A picture with a plain wall and, on it, people: a box in pixels and the colour they wear, with some cloth to it. */
function picture(...people) {
	const d = new Uint8ClampedArray(PW * PH * 4);
	for (let i = 0; i < PW * PH; i++) {
		const x = i % PW, y = Math.floor(i / PW);
		const on = people.find(([b]) => x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h);
		/* (an uneven pattern, fixed to them) */
		const dark = on && ((Math.floor((x - Math.trunc(on[0].x)) / 7) * 131 + Math.floor((y - Math.trunc(on[0].y)) / 9)) * 2654435761 >>> 7) % 4 === 0;
		d.set(on ? (dark ? [16, 16, 16] : on[1]) : [128, 128, 128], i * 4);
		d[i * 4 + 3] = 255;
	}
	return { w: PW, h: PH, d };
}
const boxed = { x: 100, y: 50, w: 80, h: 250 };
const sig = (colour) => T.signature(picture([boxed, colour]), boxed);
const me = sig(RED), other = sig(BLUE);
/** In fractions of the picture: someone whose middle is at [cx], [tall] high. */
const at = (cx, tall = 0.6, who = me, score = 0.9) => ({ x: cx - tall * 0.12, y: 0.25, w: tall * 0.24, h: tall, score, sig: who });
const still = { dx: 0, dy: 0, s: 1 };
const looked = (ms, who, cuts = []) => Array.from({ length: ms / 100 + 1 }, (_, i) => ({ t: i * 100, boxes: who(i * 100), cut: cuts.includes(i * 100), motion: still }));
const pathOf = (looks, ms, tap = null) => run(looks, ms, { ...NINE, width: PW, height: PH }, tap).path;
const close_ = (a, b, e, what = '') => assert.ok(Math.abs(a - b) <= e, `${what} ${a} not ${b}`);
const lostAt = (p, t) => p.lost.some((l) => t > l.fromMs && t < l.toMs);

test('after a loss nobody else is taken for them, and they are taken up again wherever they come back', () => {
	assert.ok(T.likeSig(me, sig(RED)) > 0.99 && T.likeSig(me, other) < T.N.UNLIKE);
	const p = pathOf(looked(20000, (t) => (t < 5000 ? [at(0.3)] : t >= 8000 && t <= 11000 ? [at(0.75, 0.6, other)] : [])), 20000);
	for (let t = 0; t <= 20000; t += 100) close_(p.at(t).x, 0.3, 0.01, 'at ' + t);
	assert.ok(lostAt(p, 12000));
	close_(pathOf(looked(20000, (t) => (t < 5000 ? [at(0.25)] : t < 9000 ? [] : [at(0.45, 0.62, other), at(0.8)])), 20000).at(18000).x, 0.8, 0.02);
});

test('someone missed as others appear is no picture cut', () => {
	const p = pathOf(looked(8000, (t) => (t >= 3000 && t <= 3900 ? [at(0.85, 0.6, other), at(0.1, 0.6, other)] : [at(0.45)])), 8000);
	assert.deepEqual(p.cuts, []);
	close_(p.at(3500).x, 0.45, 0.01);
});

test('after a cut the same person, not the largest; with nobody alike the prominent one, only without a tap', () => {
	close_(pathOf(looked(20000, (t) => (t < 8000 ? [at(0.3)] : [at(0.5, 0.7, other), at(0.82, 0.45)]), [8000]), 20000).at(15000).x, 0.82, 0.02);
	const l = looked(20000, (t) => (t < 8000 ? [at(0.3)] : [at(0.6, 0.7, other)]), [8000]);
	close_(pathOf(l, 20000).at(15000).x, 0.6, 0.02);
	const tapped = pathOf(l, 20000, { t: 2000, x: 0.3, y: 0.5 });
	close_(tapped.at(15000).x, 0.3, 0.02, 'a chosen person: the crop holds still');
	assert.ok(lostAt(tapped, 15000));
});

test('a chosen person stays chosen through every shot, in the project too', () => {
	const l = looked(20000, (t) => (t < 6000 ? [at(0.3, 0.65, other), at(0.75, 0.45)] : t < 12000 ? [at(0.2, 0.45), at(0.6, 0.65, other)] : [at(0.45, 0.65, other), at(0.85, 0.45)]), [6000, 12000]);
	const p = pathOf(l, 20000, { t: 2000, x: 0.75, y: 0.4 });
	close_(p.at(3000).x, 0.75, 0.02); close_(p.at(9000).x, 0.2, 0.02); close_(p.at(18000).x, 0.84, 0.03);
	const plan = T.planTrack({ width: PW, height: PH, looks: l, covered: [[0, 20000]] }, 9, 16, [{ fromMs: 0, atMs: 2000, x: 0.75, y: 0.4 }]);
	close_(plan.path.at(18000).x, 0.84, 0.03, 'and in the project');
});

test('a weak find goes on with them but starts nobody', () => {
	const p = pathOf(looked(8000, (t) => [at(0.3 + 0.3 * t / 8000, 0.6, me, t < 1000 ? 0.9 : 0.15)]), 8000);
	assert.deepEqual(p.lost, []);
	close_(p.at(8000).x, 0.6, 0.03);
	close_(pathOf(looked(8000, () => [at(0.8, 0.6, me, 0.2)]), 8000).at(4000).x, 0.5, 0.01);
});

test('the camera\'s pan is taken out before linking', () => {
	const l = Array.from({ length: 41 }, (_, i) => i * 100).map((t) => { const x = t < 2000 ? 0.3 : 0.62; return { t, boxes: [at(x), at(x + 0.3)], cut: false, motion: { dx: t === 2000 ? 0.32 : 0, dy: 0, s: 1 } }; });
	close_(pathOf(l, 4000, { t: 500, x: 0.3, y: 0.5 }).at(3500).x, 0.62, 0.02);
});

test('a second box mostly inside is a part of them, and someone near is aimed at by their face', () => {
	const whole = { x: 100, y: 20, w: 200, h: 330, score: 0.9 };
	assert.deepEqual(T.merge([{ x: 220, y: 30, w: 110, h: 320, score: 0.5 }, whole]), [whole]);
	close_(pathOf(looked(4000, () => [{ x: 0.2, y: 0.1, w: 0.7, h: 0.9, score: 0.9, sig: me, head: 0.35 }]), 4000).at(2000).x, 0.35, 0.05);
});

/** A signature made by hand: the same shares of its colours ([bin, share]) for head, upper and lower body. */
const made = (...parts) => Uint8Array.from({ length: 36 }, (_, i) => Math.trunc(Math.sqrt((parts.find((p) => p[0] === i % 12) || [0, 0])[1]) * 255));

test('a weak find beside them does not take them away', () => {
	const p = pathOf(looked(8000, (t) => [t < 3000 ? at(0.25) : at(0.36 + 0.3 * (t - 3000) / 5000, 0.6, me, 0.16)]), 8000);
	close_(p.at(8000).x, 0.25, 0.02);
});

test('a scrap does not shut out someone far more in the video', () => {
	const nearly = T.mixSig(me, other, 0.2);
	assert.ok(T.likeSig(me, nearly) >= T.N.SAME_LIKE && T.likeSig(me, nearly) <= 0.97);
	const l = looked(20000, (t) => (t < 5000 ? [at(0.3)] : [at(0.75, 0.6, nearly)].concat(t < 7000 ? [at(0.15, 0.2)] : [])), [5000]);
	close_(pathOf(l, 20000).at(15000).x, 0.75, 0.03);
});

test('who goes on where they left off is not taken for somebody else', () => {
	const learnt = made([0, 0.62], [1, 0.38]), facing = made([0, 1]), turned = made([1, 1]), beside = made([1, 0.9], [2, 0.1]);
	const l = looked(14000, (t) => (t < 6000 ? [at(0.3, 0.6, learnt)] : t <= 10000 ? [at(0.3, 0.6, facing), at(0.75, 0.6, beside)] : t < 10500 ? [at(0.75, 0.6, beside)] : [at(0.37, 0.5, turned), at(0.75, 0.6, beside)]), [6000]);
	const shots = T.chooseSubject(l, { width: PW, height: PH, durationMs: 14000, tap: { t: 2000, x: 0.3, y: 0.5 } }).shots;
	assert.ok(shots.at(-1).seen.some(([t, b]) => t > 12000 && b.x + b.w / 2 < 0.5), 'still them after turning');
});

/** The small grey picture of a look: a scene of blocks, one for each [seed]. */
const scene = (seed) => { let v = seed * 2654435761 >>> 0; const block = Array.from({ length: 48 }, () => { v = (Math.imul(v, 1664525) + 1013904223) >>> 0; return 20 + (v >>> 16) % 200; }); return Array.from({ length: 576 }, (_, i) => block[Math.floor(i % 32 / 4) + Math.floor(Math.floor(i / 32) / 3) * 8]); };
const watched = (thumbs) => { const w = T.fadeWatch(), out = []; for (let t = 0; t <= 6000; t += 100) { const found = w.look(t, thumbs(t)); if (found !== null) out.push(found); } return out; };

test('a cross-fade is one cut in its middle; a pan, a walker or a change of light is none', () => {
	const a = scene(1), b = scene(9);
	const found = watched((t) => { const k = Math.max(0, Math.min(1, (t - 2000) / 1000)); return a.map((v, i) => Math.trunc(v + k * (b[i] - v))); });
	assert.equal(found.length, 1);
	close_(found[0], 2500, 200);
	assert.deepEqual(watched((t) => a.map((v) => Math.trunc(v * (t < 3000 ? 1 : 0.5)))), [], 'light');
	assert.deepEqual(watched((t) => a.map((v, i) => a[Math.floor(i / 32) * 32 + (i % 32 + Math.floor(t / 100)) % 32])), [], 'pan');
	assert.deepEqual(watched((t) => a.map((v, i) => (i % 32 >= Math.floor(t / 200) && i % 32 < Math.floor(t / 200) + 10 ? 250 : v))), [], 'walker');
});

test('the shot ends where the fade was', () => {
	/* (nothing about the person says so: only the fade) */
	const l = looked(8000, () => [at(0.3)]).map((x) => (x.t === 4800 ? Object.assign(x, { faded: 4000 }) : x));
	assert.deepEqual(pathOf(l, 8000).cuts, [3950]);
});

/* ---------------- what the detector is run on: the phone app's SubjectLookerTest ---------------- */

const flat = new Array(576).fill(100);
/** A detector that sees those of [people] wholly inside the part it is given, and only in a part as small as [tiny]. */
const inPart = (people, part, tiny = PW) => people.filter((p) => p.x >= part[0] && p.y >= part[1] && p.x + p.w <= part[0] + part[2] && p.y + p.h <= part[1] + part[3] && part[2] <= tiny)
	.map((p) => Object.assign({}, p, { x: p.x - part[0], y: p.y - part[1] }));

test('once lost, every look searches closer until they are found', () => {
	const far = { x: 40, y: 30, w: 12, h: 40, score: 0.9 };
	let t = 0, found = 0;
	const looker = T.looker(PW, PH, { detect: (part) => (t >= 3000 ? inPart([far], part, 240) : []) });
	for (; t < 8000 && !found; t += 100) if (looker.look(t, flat).boxes.length) found = t;
	assert.ok(found >= 3000 && found <= 4500, 'found by ' + found);
});

test('where the detector misses them, the picture says where they went', () => {
	let t = 0;
	const where = (ms) => ({ x: 200 + ms / 20, y: 90, w: 60, h: 200, score: 0.9 });
	const looker = T.looker(PW, PH, { detect: (part) => (t >= 2000 && t <= 2900 ? [] : inPart([where(t)], part)) });
	for (; t <= 2900; t += 100) {
		const got = looker.look(t, flat, picture([where(t), RED]));
		if (t >= 2100) {
			const b = got.boxes.filter((x) => x.tracked);
			assert.equal(b.length, 1, 'at ' + t);
			close_(b[0].x + b[0].w / 2, (where(t).x + 30) / PW, 0.03, 'at ' + t);
		}
	}
});

test('the person chosen is the one looked round; the camera\'s way is told', () => {
	const large = { x: 60, y: 60, w: 80, h: 250, score: 0.9 }, little = { x: 480, y: 120, w: 40, h: 110, score: 0.9 }, parts = [];
	const looker = T.looker(PW, PH, { person: T.signature(picture([little, RED]), little), detect: (part) => { parts.push(part); return inPart([large, little], part); } });
	for (let t = 0; t <= 4000; t += 100) looker.look(t, flat, picture([large, BLUE], [little, RED]));
	const windows = parts.filter((p) => p[2] < PH);
	assert.ok(windows.length > 5 && windows.every((p) => p[0] <= little.x && p[0] + p[2] >= little.x + little.w), 'round the chosen one');
	let v = 3;
	const grid = Array.from({ length: 30 * 60 }, () => { v = (Math.imul(v, 1664525) + 1013904223) >>> 0; return (v >>> 16) % 200; });
	const from = (left) => { const d = new Uint8ClampedArray(PW * PH * 4); for (let y = 0; y < PH; y++) for (let x = 0; x < PW; x++) d.fill(grid[Math.floor(y / 12) * 60 + Math.floor((x + left) / 12)], (y * PW + x) * 4, (y * PW + x) * 4 + 3); return { w: PW, h: PH, d }; };
	const m = T.pictureMotion();
	m.step(from(40));
	const moved = m.step(from(20)).motion;
	close_(moved.dx, 20 / PW, 0.008, 'the picture went right');
	close_(moved.dy, 0, 0.01);
});

test('the face of someone near is placed where it is in the picture', () => {
	/* a box reaching out to a hand on the right; the face is near its left side, told in the pixels of the part asked about */
	const wide = { x: 200, y: 20, w: 300, h: 330, score: 0.9 };
	const looker = T.looker(PW, PH, { detect: (part) => inPart([wide], part), face: () => [{ x: 40, y: 20, w: 50, h: 60, score: 0.9 }] });
	close_(looker.look(0, flat).boxes[0].head, (200 + 40 + 25) / PW, 0.001);
});

test('a second look adds to the looks kept, and a tap says what the person looks like', () => {
	const looks = [{ t: 200, boxes: [at(0.3)], cut: false, motion: still }];
	assert.equal(T.personOf(looks, { atMs: 200, x: 0.3, y: 0.5 }), me);
	assert.equal(T.personOf(looks, { atMs: 200, x: 0.9, y: 0.5 }), null);
	/* the look just after has only the one followed, as most have */
	const near = [{ t: 200, boxes: [at(0.3), at(0.8, 0.6, other)] }, { t: 280, boxes: [at(0.3)] }];
	assert.equal(T.personOf(near, { atMs: 200, x: 0.8, y: 0.5 }), other);
	T.secondLook(looks, { t: 200, boxes: [at(0.3), at(0.8, 0.6, other)] });
	assert.equal(looks.length, 1);
	assert.equal(looks[0].boxes.length, 2);
});

/** A 640 x 360 video watched with three runs at every look, or as the looker does it: the same path for far fewer runs. */
const walker = (cx, tall, feet = 320) => ({ x: cx - tall * 0.19, y: feet - tall, w: tall * 0.38, h: tall, score: 0.9 });
const walk = (t, from, to, a, b) => a + (b - a) * Math.max(0, Math.min(1, (t - from) / (to - from)));
function sees(people, part) {
	const out = [];
	for (const p of people) {
		const x = Math.max(p.x, part[0]), y = Math.max(p.y, part[1]), r = Math.min(p.x + p.w, part[0] + part[2]), b = Math.min(p.y + p.h, part[1] + part[3]);
		if (r <= x || b <= y || (r - x) * (b - y) < 0.75 * p.w * p.h || p.h < part[3] / 7 || (part[2] === PW && p.h < PH / 4.5)) continue;
		out.push({ x: x - part[0], y: y - part[1], w: r - x, h: b - y, score: p.score });
	}
	return out;
}

test('looking once round the person followed finds the path three looks at every look would, for far fewer runs', () => {
	const scenes = {
		walking: [24000, (t) => [walker(walk(t, 3000, 19000, 70, 570), 110)]],
		crossing: [24000, (t) => [walker(walk(t, 3000, 19000, 120, 500), 120)].concat(t >= 6000 && t <= 18000 ? [walker(walk(t, 6000, 18000, 600, 60), 80, 340)] : [])],
		cut: [20000, (t) => [t < 10000 ? walker(150, 110) : walker(480, 90, 300)], (t) => (t < 10000 ? 100 : 180)],
		running: [8000, (t) => [walker(walk(t, 2000, 4000, 80, 560), 120)], () => 100, 0.03],
		gone: [20000, (t) => (t >= 6000 && t <= 13000 ? [] : [walker(t < 6000 ? 200 : 420, 110)])],
	};
	for (const [name, [ms, people, shade = () => 100, within = 0.02]] of Object.entries(scenes)) {
		let runs = 0, now = 0;
		const three = [], once = [];
		const looker = T.looker(PW, PH, { detect: (part) => sees(people(now), part) });
		for (now = 0; now <= ms; now += 200) {
			const part = (p) => (runs++, sees(people(now), p).map((b) => Object.assign(b, { x: b.x + p[0], y: b.y + p[1] })));
			let found = part([0, 0, PW, PH]);
			if (!found.some((b) => b.h >= 0.5 * PH)) for (const tile of T.tiles(PW, PH)) found = found.concat(part(tile).filter((b) => !T.cutByTile(b, tile, PW, PH)));
			three.push({ t: now, boxes: T.merge(found).map((b) => ({ x: b.x / PW, y: b.y / PH, w: b.w / PW, h: b.h / PH, score: b.score })) });
			once.push(looker.look(now, new Array(576).fill(shade(now))));
		}
		for (const canvas of [9 / 16, 1]) {
			const shape = { width: PW, height: PH, canvasW: canvas, canvasH: 1 }, p = run(three, ms, shape).path, q = run(once, ms, shape).path;
			for (let t = 0; t <= ms; t += 50) close_(q.at(t).x, p.at(t).x, within, `${name}: the paths part at ${t}:`);
			assert.deepEqual(q.lost, p.lost, name);
		}
		assert.ok(looker.runs < runs * 0.6, `${name}: runs ${runs} -> ${looker.runs}`);
	}
	assert.equal(T.lookWindow(walker(300, 100), PW, PH)[2], 200);
	assert.deepEqual(T.lookWindow(walker(300, 250), PW, PH), [0, 0, PW, PH]);
});

test('stretches: what is wanted and not yet looked through', () => {
	assert.deepEqual(T.joined([[5000, 6000], [0, 1000], [1100, 2000]]), [[0, 2000], [5000, 6000]]);
	assert.deepEqual(T.missing([[0, 8000]], [[2000, 4000]]), [[0, 2000], [4000, 8000]]);
	assert.deepEqual(T.missing([[2100, 3900]], [[2000, 4000]]), []);
});

test('over a project: the label and corners, the stretches with nobody, and a tap on another person', () => {
	const box = (x) => ({ x, y: 0.3, w: 0.1, h: 0.5, score: 0.8 });
	/* two stand still for 4 s, then both are gone */
	const known = { width: 1280, height: 720, covered: [[0, 10000]], looks: film(10, (s) => (s < 4 ? [box(0.3), box(0.62)] : [])) };
	const one = T.planTrack(known, 4, 3);
	const here = T.mark(one, 1000);
	assert.ok(!here.lost && here.box.x >= 0 && here.box.x + here.box.w <= 1);
	assert.deepEqual(T.mark(one, 8000), { lost: true, box: null });
	assert.deepEqual(T.mark(one, 20000), { lost: false, box: null }, 'not looked through yet: nothing is claimed');
	assert.deepEqual(T.mark(null, 0), { lost: false, box: null });
	assert.equal(one.lost.length, 1);
	/* on the project's own time: two parts, the second from 6 s of the file */
	assert.deepEqual(T.lostSpans([{ fromMs: 1000, toMs: 2000 }, { fromMs: 6000, toMs: 7000 }], one), [[1000, 2000]]);
	/* the other one, tapped, from 2 s on; tapping who is followed already does nothing */
	const r = one.path.rect(2000), followedOne = T.subjectAt(one, 2000);
	const other = followedOne.x < 0.45 ? box(0.62) : box(0.3);
	const tap = T.tapped(known, one, 2000, 2000, (other.x + 0.05 - r.x) / r.w, (0.55 - r.y) / r.h);
	assert.equal(tap.fromMs, 2000);
	assert.equal(T.tapped(known, one, 2000, 2000, (followedOne.x + 0.05 - r.x) / r.w, (0.55 - r.y) / r.h), null);
	const two = T.planTrack(known, 4, 3, T.followed([{ fromMs: 3000, atMs: 3000, x: 0, y: 0 }], tap));
	assert.ok(Math.abs(T.subjectAt(two, 3000).x - other.x) < 0.02 && Math.abs(T.subjectAt(two, 500).x - followedOne.x) < 0.02);
	assert.deepEqual(T.followed([{ fromMs: 0 }, { fromMs: 3000 }], { fromMs: 2000 }), [{ fromMs: 0 }, { fromMs: 2000 }]);
	assert.deepEqual(T.needs([{ fromMs: 200, toMs: 1000 }, { fromMs: 1100, toMs: 2000 }]), [[0, 2500]]);
	assert.ok(T.anyone([{ fromMs: 0, toMs: 1000 }], known.looks) && !T.anyone([{ fromMs: 6000, toMs: 9000 }], known.looks));
});

/* ---------------- the finder, in a browser ---------------- */

test('the finder follows a real person in a video: plain http, the PC\'s policy, no internet', { timeout: 180000 }, async () => {
	const { chromium } = require('playwright');
	const web = path.join(__dirname, '../../src/web');
	const server = fs.readFileSync(path.join(__dirname, '../../src/web-server.cpp'), 'utf8');
	const types = new Map([...server.matchAll(/\{"(\/[^"]*)",\s*":\/web\/[^"]+",\s*"([^"]+)"\}/g)].map((m) => [m[1], m[2]]));
	const qrc = fs.readFileSync(path.join(web, 'web.qrc'), 'utf8');
	assert.match(server, /path == "\/track\.js" \? " 'wasm-unsafe-eval'" : ""/);
	const asked = [];
	const listening = http.createServer((req, res) => {
		const url = req.url.split('?')[0];
		asked.push(url);
		if (url === '/walk.webm') {
			const file = fs.readFileSync(path.join(__dirname, 'media/walk.webm'));
			const from = Number((req.headers.range || 'bytes=0-').slice(6).split('-')[0]);
			res.writeHead(req.headers.range ? 206 : 200, { 'Content-Type': 'video/webm', 'Accept-Ranges': 'bytes', 'Content-Length': file.length - from, ...(req.headers.range ? { 'Content-Range': `bytes ${from}-${file.length - 1}/${file.length}` } : {}) });
			return res.end(file.subarray(from));
		}
		const type = url === '/' ? 'text/html' : types.get(url);
		if (!type) { res.writeHead(404); return res.end(); }
		if (url !== '/') assert.ok(qrc.includes('>' + url.slice(1) + '</file>'), url + ' is not in web.qrc');
		const csp = `default-src 'none'; script-src 'self'${url === '/track.js' ? " 'wasm-unsafe-eval'" : ''}; style-src 'self'; img-src 'self' data: blob:; font-src 'self'; media-src 'self' blob:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`;
		res.writeHead(200, { 'Content-Type': type, 'Content-Security-Policy': csp, 'X-Content-Type-Options': 'nosniff' });
		res.end(url === '/' ? '<!doctype html><title>t</title>' : fs.readFileSync(path.join(web, url.slice(1))));
	});
	await new Promise((r) => listening.listen(0, '127.0.0.1', r));
	/* the only name there is */
	const browser = await chromium.launch({ args: ['--host-resolver-rules=MAP booth-pc 127.0.0.1, MAP * ~NOTFOUND'] });
	try {
		const page = await browser.newPage(), errors = [];
		page.on('pageerror', (e) => errors.push(String(e)));
		await page.goto(`http://booth-pc:${listening.address().port}/`);
		await page.addScriptTag({ url: 'track.js' });
		const got = await page.evaluate(async () => {
			const source = { url: 'walk.webm', name: 'walk.webm', size: 1 };
			const stop = new AbortController(), progress = [];
			const first = await SubjectTrack.find(source, { signal: stop.signal, onProgress: (p) => { if (p > 0.3) stop.abort(); } });
			const stopped = { looks: first.looks.length, done: first.done };
			const started = performance.now();
			const found = await SubjectTrack.find(source, { onProgress: (p) => progress.push(p) });
			const took = performance.now() - started;
			const again = await SubjectTrack.find(source);
			/* only the stretches wanted, then the rest */
			const part = await SubjectTrack.find({ url: 'walk.webm', name: 'part', size: 1 }, { need: [[2000, 4000]] });
			const covered = JSON.stringify(part.covered), first2 = part.looks.length;
			const rest = await SubjectTrack.find({ url: 'walk.webm', name: 'part', size: 1 });
			return { part: { covered, looks: first2, done: part.done }, rest: { covered: rest.covered, looks: rest.looks.length, times: rest.looks.map((l) => l.t) }, secure: isSecureContext, can: SubjectTrack.can(), stopped, found, took, progress, again: again.looks.length };
		});
		assert.equal(got.secure, false);
		assert.equal(got.can.ok, true);
		assert.ok(!got.stopped.done && got.stopped.looks > 5 && got.stopped.looks < 60, JSON.stringify(got.stopped));
		assert.equal(got.found.done, true);
		/* about 5 a second, the whole way, on the frames that were showing */
		const times = got.found.looks.map((l) => l.t);
		/* (10 a second; this machine may be busy with other work, then 5) */
		assert.ok(times.length >= 36 && times.length <= 81, times.length + ' looks');
		assert.ok(times.every((t, i) => t - (i ? times[i - 1] : 0) >= 0 && t - (i ? times[i - 1] : 0) <= 400) && times.at(-1) >= 7600, times.join());
		assert.equal(got.progress.at(-1), 1);
		assert.ok(got.progress[0] > 0.3, 'it started over');
		assert.equal(got.again, got.found.looks.length);
		assert.equal(got.part.covered, '[[2000,4000]]');
		assert.ok(got.part.done && got.part.looks >= 8 && got.part.looks <= 21, JSON.stringify(got.part));
		assert.deepEqual(got.rest.covered, [[0, got.found.durationMs]]);
		assert.equal(new Set(got.rest.times).size, got.rest.times.length, 'no moment twice');
		/* most looks are one run, not the whole picture and both ends */
		assert.ok(got.found.runs <= 2 * (got.found.looks.length - got.stopped.looks), got.found.runs + ' runs');
		console.log(`# ${got.found.looks.length - got.stopped.looks} looks of 1280x720 in ${Math.round(got.took)} ms; people in ${got.found.looks.filter((l) => l.boxes.length).length} of ${got.found.looks.length}`);
		/* the person is 259 px wide at 420 tall and goes from x = 60 to 961 of 1280 */
		const truth = (s) => ({ x: (60 + (1280 - 265 - 120) * s / 8 + 0.15 * 265) / 1280, y: (150 + 0.08 * 420) / 720, w: 0.56 * 265 / 1280, h: 0.86 * 420 / 720 });
		const { path: p, subject } = run(got.found.looks, got.found.durationMs, { ...NINE, width: 1280, height: 720 });
		assert.ok(followed(subject).length >= got.found.looks.length - 2, 'found in only ' + followed(subject).length);
		holds(p, truth, 7800);
		assert.deepEqual(errors, []);
		assert.ok(asked.includes('/track/vision_wasm_internal.wasm') && asked.includes('/track/blaze_face_short_range.tflite'));
		/* the real clip-cutter and plugin serve the same files */
		const booth = fs.readFileSync(path.join(__dirname, '../../clip-cutter/booth-web.cpp'), 'utf8');
		for (const file of asked.filter((u) => u.startsWith('/track/'))) assert.ok(booth.includes('"' + file + '"'), file + ' is not served by the PC app');
	} finally {
		await browser.close();
		listening.close();
	}
});
