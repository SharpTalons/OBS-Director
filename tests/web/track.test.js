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
	const { subject, path: p } = run(film(6, (s) => [Math.abs(s - 3) < 0.05 ? person(0.85, 0.05, 0.2) : person(0.3)]), 6000);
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

/* ---------------- what the detector is run on ---------------- */

/** A 640 x 360 video watched: [who](t) the boxes there (px). Each part run is noted. */
function watch(times, who, thumb = () => new Array(576).fill(100)) {
	const l = T.looker(640, 360), ran = [], looks = [];
	for (const t of times) {
		const job = T.plan(l, t, thumb(t)), parts = [];
		const result = T.run(job, ([x, y, w, h]) => {
			parts.push([x, y, w, h]);
			return who(t).filter((b) => b.x + b.w / 2 >= x && b.x + b.w / 2 <= x + w && b.y + b.h / 2 >= y && b.y + b.h / 2 <= y + h).map((b) => Object.assign({}, b, { x: b.x - x, y: b.y - y }));
		});
		assert.equal(result.runs, parts.length);
		looks.push(T.take(l, job, result));
		ran.push(parts);
	}
	return { l, ran, looks, runs: (t) => ran[times.indexOf(t)].length };
}
const every = (to) => Array.from({ length: to / 200 + 1 }, (_, i) => i * 200);
const small = (x) => ({ x, y: 120, w: 30, h: 100, score: 0.8 });

test('once somebody is followed, one run on a square round them; all the picture at the start and about once a second', () => {
	const got = watch(every(3000), (t) => [small(100 + t / 100)]);
	for (const t of every(1000)) assert.equal(got.runs(t), 3, 'the first second, the whole picture and both ends, at ' + t);
	assert.deepEqual(every(3000).slice(6).map(got.runs), [1, 1, 1, 1, 3, 1, 1, 1, 1, 3]);
	/* the square: the person and half their height round them, never under 160 */
	const [x, y, w, h] = got.ran[6][0];
	assert.deepEqual([w, h], [200, 200]);
	assert.ok(x <= 112 && x + w >= 142 && y <= 120 && y + h >= 220);
	assert.ok(got.looks.every((l) => l.boxes.length === 1));
});

test('someone large needs no closer look, and a missed person is looked for in all of it at once', () => {
	const big = watch(every(2000), () => [{ x: 200, y: 60, w: 90, h: 280, score: 0.9 }]);
	assert.deepEqual(every(2000).map(big.runs), every(2000).map(() => 1));
	/* at 1400 they are suddenly at the other end: seen there at once; the old place is given up after 2 s unseen */
	const jumped = watch(every(5000), (t) => [small(t < 1400 ? 100 : 500)]);
	assert.equal(jumped.runs(1400), 4, 'the square, then the whole picture and both ends');
	assert.ok(Math.abs(jumped.looks[7].boxes[0].x * 640 - 500) < 1);
	assert.equal(jumped.runs(3600), 1, 'followed again, one run');
});

test('a picture cut is looked at whole, nobody to follow costs one run, and a long absence starts again', () => {
	const cut = watch(every(2400), () => [small(100)], (t) => new Array(576).fill(t < 1600 ? 100 : 180));
	assert.equal(cut.runs(1400), 1);
	assert.equal(cut.runs(1600), 3);
	const empty = watch(every(2400), () => []);
	assert.deepEqual([empty.runs(1000), empty.runs(1200), empty.runs(1400), empty.runs(2000)], [3, 1, 1, 3]);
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
		assert.ok(!got.stopped.done && got.stopped.looks > 5 && got.stopped.looks < 30, JSON.stringify(got.stopped));
		assert.equal(got.found.done, true);
		/* about 5 a second, the whole way, on the frames that were showing */
		const times = got.found.looks.map((l) => l.t);
		assert.ok(times.length >= 36 && times.length <= 41, times.length + ' looks');
		assert.ok(times.every((t, i) => t - (i ? times[i - 1] : 0) >= 0 && t - (i ? times[i - 1] : 0) <= 400) && times.at(-1) >= 7600, times.join());
		assert.equal(got.progress.at(-1), 1);
		assert.ok(got.progress[0] > 0.3, 'it started over');
		assert.equal(got.again, got.found.looks.length);
		assert.equal(got.part.covered, '[[2000,4000]]');
		assert.ok(got.part.done && got.part.looks >= 8 && got.part.looks <= 11, JSON.stringify(got.part));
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
		assert.ok(asked.includes('/track/vision_wasm_internal.wasm'));
	} finally {
		await browser.close();
		listening.close();
	}
});
