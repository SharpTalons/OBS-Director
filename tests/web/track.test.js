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

test('lost and back: within 2 s the gap is filled, longer is "lost" and the crop waits, then is there in time', () => {
	const short = run(film(10, (s) => [s > 4 && s < 5.5 ? null : person(0.2 + 0.05 * s)]), 10000);
	assert.deepEqual(short.path.lost, []);
	holds(short.path, (s) => person(0.2 + 0.05 * s), 9800);

	const truth = (s) => (s < 4 ? person(0.25) : s >= 12 ? person(0.7) : null);
	const { path: p } = run(film(20, (s) => [truth(s)]), 20000);
	assert.deepEqual(p.lost, [{ fromMs: 3800, toMs: 12000 }]);
	holds(p, truth, 20000, (ms) => ms > 3800 && ms < 12000);
	assert.ok(Math.abs(p.at(4000).x - p.at(10000).x) < 1e-4);
	assert.ok(Math.abs(p.at(10000).x - 0.25) < 0.02);
	/* still until a second before they are back, then on its way; the last of the way is quick (as the phone
	 * app's: the smoothing lags, and the rule pulls the crop the rest of it as they appear) */
	assert.equal(motion(p, 4000, 9900).speed < 0.001, true);
	const back = motion(p, 0, 20000).speed;
	assert.ok(back < 2.5, 'speed ' + back);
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
			return { secure: isSecureContext, can: SubjectTrack.can(), stopped, found, took, progress, again: again.looks.length };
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
