/*
 * OBS Director: checks of OBS's sound taking its place in a session (src/web/swap.js and its part of app.js). The first
 * checks are the reckoning alone, in node; the rest run the page in a real browser with real encoded sound.
 */
'use strict';
const fs = require('fs');
const path = require('path');
const { test, before, after } = require('node:test');
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { Pc, HOST } = require('./pc.js');
const S = require('../../src/web/swap.js');
const swapMaster = require('./media/swap-master.js');

/* ---------------- the reckoning ---------------- */
const span = (file, fromMs, toMs, fileStartMs, more) => Object.assign({ file, fromMs, toMs, fileStartMs }, more);
const own = (id, startMs, durMs) => ({ id, startMs, durMs });
const brief = (parts) => parts.map((p) => [p.fromMs, p.toMs, p.file || p.seg.id, Math.round(p.atMs)]);

test('the copy is the sound where the session is swapped, this browser’s own everywhere else', () => {
	const spans = [span('a', 5000, 20000, 1000, { swapped: true, alignMs: 100 })], segs = [own('s0', 0, 10000), own('s1', 10000, 10000), own('s2', 20000, 10000)];
	assert.deepEqual(brief(S.plan(spans, { a: 60000 }, segs, 0, 30000)), [[0, 5000, 's0', 0], [5000, 20000, 'a', 1100], [20000, 30000, 's2', 0]]);
	assert.deepEqual(S.removable(spans, { a: 60000 }, segs).map((s) => s.id), ['s1'], 'a piece reaching outside stays whole');
	assert.deepEqual(brief(S.plan(spans, {}, segs, 4000, 12000)), [[4000, 10000, 's0', 4000], [10000, 12000, 's1', 0]], 'no copy: what is left of its own');
	assert.deepEqual(brief(S.plan(spans, { a: 9100 }, segs, 0, 20000)).map((p) => p.slice(0, 3)), [[0, 5000, 's0'], [5000, 13000, 'a'], [13000, 20000, 's1']], 'a copy that ends early');
});

test('a hole one file runs straight through is filled; one where OBS was off is not', () => {
	const spans = [span('a', 0, 10000, 2000), span('a', 16000, 30000, 18000)];
	const lined = new Map([[0, [{ fromMs: 0, toMs: 10000, alignMs: 50 }]], [1, [{ fromMs: 16000, toMs: 30000, alignMs: 55 }]]]);
	assert.deepEqual(S.apply(spans, lined).map((x) => [x.fromMs, x.toMs]), [[0, 30000]]);
	lined.set(1, [{ fromMs: 16000, toMs: 30000, alignMs: 400 }]);
	assert.deepEqual(S.apply(spans, lined).map((x) => [x.fromMs, x.toMs, x.alignMs]), [[0, 16000, 50], [16000, 30000, 400]], 'filled, each with its own offset');
	const paused = [spans[0], span('a', 16000, 30000, 12000)];
	assert.equal(S.apply(paused, lined).length, 2);
	assert.equal(S.apply(paused, lined)[0].toMs, 10000);
	const other = [spans[0], span('b', 16000, 30000, 0)];
	assert.equal(S.apply(other, lined)[0].toMs, 10000, 'another recording');
});

test('an offset that changes half way splits the stretch; one that can’t be told fails it', async () => {
	const heard = (offset) => ({ gapped: () => false, measure: async (from, len) => offset(from + len / 2), quietest: async (ms) => ms });
	assert.deepEqual(await S.lineUp(0, 60000, heard(() => 120)), { stretches: [{ fromMs: 0, toMs: 60000, alignMs: 120 }] });
	const got = await S.lineUp(0, 120000, heard((at) => (at < 60000 ? 100 : 400)));
	assert.deepEqual(got.stretches.map((s) => s.alignMs), [100, 400]);
	assert.ok(Math.abs(got.stretches[0].toMs - 60000) <= 10000, JSON.stringify(got));
	assert.deepEqual(await S.lineUp(0, 60000, heard(() => null)), { failed: true });
	assert.deepEqual(await S.lineUp(0, 4000, heard(() => 0)), { tooShort: true });
});

test('two sounds are matched to the sample’s millisecond', async () => {
	const x = swapMaster(), live = x.subarray(48000 * 10, 48000 * 16), copy = x.subarray(48000 * 10 - 48 * 500 - 48 * 137, 48000 * 16 + 48 * 500);
	const got = await S.find(live, copy, 48000, 500);
	assert.ok(Math.abs(got.alignMs - 137) < 0.1 && got.confidence > 0.99, JSON.stringify(got));
	assert.equal(await S.find(live, swapMaster(9).subarray(0, 48000 * 7), 48000, 500), null);
});

/* ---------------- in the browser ---------------- */
let browser;
before(async () => { browser = await chromium.launch(); });
after(async () => { await browser.close(); });

const MASTER = fs.readFileSync(path.join(__dirname, 'media', 'swap-master.js'), 'utf8').replace(/if \(typeof module[\s\S]*$/, 'window.swapMaster = swapMaster;');
const COPY = fs.readFileSync(path.join(__dirname, 'media', 'swap-master.m4a')).toString('base64');
const session = (id, obs, clips = []) => ({ file: id, session: true, startedAt: Date.UTC(2026, 11, 27, 10), durationMs: 30000, live: false, savedOnPc: null, obs, clips });
/** OBS's stretch [from]..[to] (ms) of a session whose time t is the mix's M + t, its clock [off] ms out. */
const obs = (file, from, to, off = 0, M = 2000) => ({ file, fromMs: from, toMs: to, fileStartMs: M + from - off });

function check(name, recordings, body) {
	test(name, async () => {
		const context = await browser.newContext({ viewport: { width: 412, height: 900 }, locale: 'en-GB' });
		const pc = new Pc(), errors = [];
		try {
			pc.answer = 'denied';
			await pc.attach(context);
			const page = await context.newPage();
			page.setDefaultTimeout(20000);
			page.on('pageerror', (e) => errors.push(String(e.stack || e)));
			await page.addInitScript((kept) => {
				if (localStorage.getItem('obsdirector.settings')) return;
				localStorage.setItem('obsdirector.settings', JSON.stringify({ nameChosen: true, deviceName: 'Check', walkthroughSeen: true }));
				localStorage.setItem('obsdirector.recordings', JSON.stringify(kept));
			}, recordings);
			await page.addInitScript(MASTER);
			/* the made-up mix's own rate, so that samples can be compared */
			await page.addInitScript(() => { window.AudioContext = class extends AudioContext { constructor(o) { super(Object.assign({}, o, { sampleRate: 48000 })); } }; });
			await page.goto(`http://${HOST}/`);
			await page.waitForFunction(() => render.ready);
			await body(page);
			assert.deepEqual(errors, [], 'errors on the page');
		} finally {
			await context.close();
			pc.stop();
		}
	});
}

/** This browser's own pieces of [file]: 5 s WAVs of the mix, session time t being the mix's M + t. [holes]: not heard. */
const keepOwn = (page, file, { from = 0, to = 30000, M = 2000, holes = [], seed = 1, shift = null } = {}) => page.evaluate(async (o) => {
	const x = swapMaster(o.seed);
	for (let at = o.from; at < o.to; at += 5000) {
		if (o.holes.some(([a, b]) => at >= a && at < b)) continue;
		const M = o.shift && at >= o.shift[0] ? o.shift[1] : o.M, start = Math.round((M + at) * 48), n = Math.min(5000, o.to - at) * 48;
		const L = x.slice(start, start + n);
		await idb.put({ id: o.file + '-' + at, file: o.file, startMs: at, durMs: n / 48, mime: 'audio/wav', blob: wavBlob(48000, L, L), at: Date.now() });
	}
}, { file, from, to, M, holes, seed, shift });
const putCopy = (page, file, more = {}) => page.evaluate(async ([file, b64, more]) => {
	await idb.aacPut(Object.assign({ file, blob: new Blob([Uint8Array.from(atob(b64), (c) => c.charCodeAt(0))], { type: 'audio/mp4' }), at: Date.now() }, more));
	aacSizes[file] = 1;
}, [file, COPY, more]);
const entry = (page, file = 'session-a') => page.evaluate((f) => recordings.find((r) => r.file === f), file);
const state = (page, file = 'session-a') => page.evaluate((f) => (swapStates[f] ? swapStates[f].kind : null), file);
const pieces = (page, file = 'session-a') => page.evaluate(async (f) => (await idb.forFile(f)).map((s) => s.startMs), file);
async function until(read, ok, what) {
	let last;
	for (const end = Date.now() + 30000; Date.now() < end;) {
		last = await read();
		if (ok(last)) return last;
		await new Promise((r) => setTimeout(r, 100));
	}
	assert.fail(what + ': ' + JSON.stringify(last));
}
const swapped = (page, file) => until(async () => { await page.evaluate(() => swapPass()); return entry(page, file); }, (r) => r.obs.some((x) => x.swapped) && r.obs.every((x) => x.swapped), 'swapped');
const failed = (page) => until(async () => { await page.evaluate(() => swapPass()); return state(page); }, (s) => s === 'failed', 'failed');

/**
 * How far (in samples) what [file] plays round session time [at] is from the mix at [at] + M, and how alike they are there:
 * {lag, like}. Silence gives like 0.
 */
const where = (page, at, M = 2000, file = 'session-a') => page.evaluate(async ([at, M, file]) => {
	const got = await savedAudio(file, at - 100, at + 100);
	if (!got) return { lag: null, like: 0 };
	if (got.sampleRate !== 48000) throw new Error('rate ' + got.sampleRate);
	const heard = new Float32Array(9600), from = at - 100;
	for (const p of got.pieces) {
		const d = p.buffer.getChannelData(0), o = Math.round(p.offsetS * 48000), to = Math.round((p.atMs - from) * 48), n = Math.round(p.durS * 48000);
		for (let i = 0; i < n && to + i < heard.length; i++) if (to + i >= 0) heard[to + i] = d[o + i] || 0;
	}
	const x = swapMaster(), base = (from + M) * 48;
	let best = { lag: null, like: 0 };
	for (let lag = -100; lag <= 100; lag++) {
		let num = 0, a = 0, b = 0;
		for (let i = 200; i < 9400; i++) { const u = heard[i], v = x[base + i + lag]; num += u * v; a += u * u; b += v * v; }
		const like = a > 0 ? num / Math.sqrt(a * b) : 0;
		if (like > best.like) best = { lag, like };
	}
	return best;
}, [at, M, file]);
const exact = async (page, at, M, file) => { const got = await where(page, at, M, file); assert.ok(got.like > 0.75 && Math.abs(got.lag) <= 2, 'at ' + at + ': ' + JSON.stringify(got)); };
/* the mix claps at 1250 + 2500 k ms: so at these session times, M being 2000 */
const CLAPS = [1750, 4250, 9250, 14250];

for (const [words, off] of [['later', 180], ['earlier', -240]]) {
	check('OBS ' + words + ' than the session: its sound goes in where it was heard, to the sample', [session('session-a', [obs('one.mkv', 5000, 20000, off)])], async (page) => {
		await keepOwn(page, 'session-a');
		await putCopy(page, 'one.mkv');
		const r = await swapped(page);
		assert.equal(r.obs.length, 1);
		assert.ok(Math.abs(r.obs[0].alignMs - off) <= 1, JSON.stringify(r.obs));
		assert.deepEqual([r.obs[0].fromMs, r.obs[0].toMs], [5000, 20000], 'no time of the session moves');
		await until(() => pieces(page), (p) => p.join() === '0,20000,25000', 'own pieces inside go');
		for (const at of [...CLAPS, 4995, 5005, 19995, 20005, 26750]) await exact(page, at);
		assert.equal(await page.evaluate(() => obsClips('one.mkv') && forObsFile(recordings[0], 'one.mkv').clips.length), 0);
		assert.equal(await page.evaluate(() => toObsFile(recordings[0], 10000)[1]), 12000, 'the file’s time matches the sound');
		await until(() => page.evaluate(() => Wave.loadRange('session-a', 0, 30000).then(() => Wave.bar('session-a', 8000, 12000))), (v) => v > 0.02, 'the outline');
		assert.equal(await state(page), null);
		assert.ok(await page.evaluate(() => idb.aacGet('one.mkv').then(Boolean)));
		const wav = await page.evaluate(async () => (await clipWav(recordings[0], { id: 'x', startMs: 4000, endMs: 21000 })).blob.size);
		assert.equal(wav, 44 + 17 * 48000 * 4);
	});
}

check('two recordings, and a drop with OBS off between them', [session('session-a', [obs('one.mkv', 0, 10000, 100), obs('two.mkv', 16000, 30000, -100)])], async (page) => {
	await keepOwn(page, 'session-a', { holes: [[10000, 15000]] });
	await putCopy(page, 'one.mkv');
	await putCopy(page, 'two.mkv');
	const r = await swapped(page);
	assert.deepEqual(r.obs.map((x) => [x.file, x.fromMs, x.toMs]), [['one.mkv', 0, 10000], ['two.mkv', 16000, 30000]]);
	for (const at of [1750, 9250, 15500, 19250]) await exact(page, at);
	assert.equal((await where(page, 12000)).like, 0, 'what OBS did not record stays silent');
});

check('a drop inside one recording is filled with OBS’s sound, and clips don’t move', [session('session-a', [obs('one.mkv', 0, 10000, 100), obs('one.mkv', 16000, 30000, 100)], [{ id: 'c1', startMs: 8000, endMs: 18000, number: 1, note: '' }])], async (page) => {
	await keepOwn(page, 'session-a', { holes: [[10000, 15000]] });
	await putCopy(page, 'one.mkv');
	const r = await swapped(page);
	assert.deepEqual(r.obs.map((x) => [x.fromMs, x.toMs]), [[0, 30000]]);
	assert.deepEqual([r.clips[0].startMs, r.clips[0].endMs], [8000, 18000]);
	for (const at of [9250, 11750, 14250, 16750]) await exact(page, at);
});

check('the offset changing half way: each part has its own', [session('session-a', [obs('one.mkv', 0, 50000, 0)])], async (page) => {
	await keepOwn(page, 'session-a', { to: 50000, shift: [25000, 2300] });
	await putCopy(page, 'one.mkv');
	const r = await swapped(page);
	assert.equal(r.obs.length, 2, JSON.stringify(r.obs));
	assert.ok(Math.abs(r.obs[0].alignMs) <= 2 && Math.abs(r.obs[1].alignMs - 300) <= 2, JSON.stringify(r.obs));
	await exact(page, 4250);
	await exact(page, 45000, 2300);
});

check('a copy that can’t be lined up changes nothing, and Try again tries again', [session('session-a', [obs('one.mkv', 0, 30000, 100)])], async (page) => {
	await keepOwn(page, 'session-a', { seed: 5 });
	await putCopy(page, 'one.mkv');
	await failed(page);
	const r = await entry(page);
	assert.ok(r.obs[0].swapFailed && !r.obs[0].swapped);
	assert.equal((await pieces(page)).length, 6);
	assert.ok(await page.evaluate(() => idb.aacGet('one.mkv').then(Boolean)));
	await page.evaluate(async () => { for (const s of await idb.forFile('session-a')) await idb.removePieces([s.id]); });
	await keepOwn(page, 'session-a');
	await page.evaluate(() => retrySwap('session-a'));
	await swapped(page);
});

check('a copy that isn’t the mix this browser hears is left out', [session('session-a', [obs('one.mkv', 0, 30000)])], async (page) => {
	await keepOwn(page, 'session-a');
	await putCopy(page, 'one.mkv', { matchesLive: false });
	await failed(page);
	assert.equal((await pieces(page)).length, 6);
});

check('nowhere to write it down: says so, and nothing is lost', [session('session-a', [obs('one.mkv', 0, 30000, 100)])], async (page) => {
	await keepOwn(page, 'session-a');
	await page.evaluate(() => {
		const set = Storage.prototype.setItem;
		window.freed = () => { Storage.prototype.setItem = set; };
		Storage.prototype.setItem = function (k, v) { if (k === 'obsdirector.recordings' && v.includes('"swapped"')) throw new Error('full'); return set.call(this, k, v); };
	});
	await putCopy(page, 'one.mkv');
	await until(async () => { await page.evaluate(() => swapPass()); return state(page); }, (s) => s === 'room', 'room');
	assert.ok(!(await entry(page)).obs[0].swapped);
	assert.equal((await pieces(page)).length, 6);
	await page.evaluate(() => { window.freed(); retrySwap('session-a'); });
	await swapped(page);
});

check('a page closed at any step loses nothing', [session('session-a', [obs('one.mkv', 0, 30000, 100)])], async (page) => {
	await keepOwn(page, 'session-a');
	/* closed while lining up: nothing was touched */
	await putCopy(page, 'one.mkv');
	await page.reload();
	await page.waitForFunction(() => render.ready);
	/* closed after the session was written down, before its own pieces went */
	await page.evaluate(() => { idb.removePieces = () => new Promise(() => {}); swapPass(); });
	await until(() => page.evaluate(() => store.get('recordings')[0].obs[0].swapped), Boolean, 'written down');
	assert.equal((await pieces(page)).length, 6);
	await page.reload();
	await page.waitForFunction(() => render.ready);
	await page.evaluate(() => { localStorage.removeItem('obsdirector.swapping'); swapPass(); });
	await until(() => pieces(page), (p) => !p.length, 'finished on the next start');
	await exact(page, 4250);
});

check('a session still going waits, and so does one being listened to from another tab', [session('session-a', [obs('one.mkv', 0, 30000)])], async (page) => {
	await keepOwn(page, 'session-a');
	await page.evaluate(() => localStorage.setItem('obsdirector.live.session-a', JSON.stringify({ tab: 'other', at: Date.now() })));
	await putCopy(page, 'one.mkv');
	await until(async () => { await page.evaluate(() => swapPass()); return state(page); }, (s) => s === 'after', 'after');
	assert.ok(!(await entry(page)).obs[0].swapped);
	await page.evaluate(() => localStorage.removeItem('obsdirector.live.session-a'));
	await swapped(page);
});

check('one recording over two sessions: the copy goes only with the last of them', [session('session-a', [obs('one.mkv', 0, 15000, 0)]), session('session-b', [obs('one.mkv', 0, 15000, 0, 20000)])], async (page) => {
	await keepOwn(page, 'session-a', { to: 15000 });
	await keepOwn(page, 'session-b', { to: 15000, M: 20000 });
	await putCopy(page, 'one.mkv');
	await swapped(page, 'session-a');
	await swapped(page, 'session-b');
	await exact(page, 6750, 2000, 'session-a');
	await exact(page, 8750, 20000, 'session-b');
	const here = () => page.evaluate(() => idb.aacGet('one.mkv').then(Boolean));
	await page.evaluate(async () => { removeObs('one.mkv'); await idb.aacDelete('one.mkv'); });
	assert.ok(await here(), 'neither removing it from the list nor asking to delete it takes a session’s sound');
	await page.evaluate(() => { const [a] = recordings.splice(0, 1); releaseCopies([a]); });
	assert.ok(await here());
	await page.evaluate(() => releaseCopies(recordings.splice(0, 1)));
	await until(here, (v) => !v, 'gone with the last');
});

check('a copy the browser threw away: the session opens, says where the sound is, and plays again once it is back', [session('session-a', [obs('one.mkv', 0, 30000, 100)], [{ id: 'c1', startMs: 4000, endMs: 9000, number: 1, note: 'Welcome' }])], async (page) => {
	await keepOwn(page, 'session-a');
	await putCopy(page, 'one.mkv');
	await swapped(page);
	await until(() => pieces(page), (p) => !p.length, 'own pieces go');
	await page.evaluate(async () => { const db = await idb.open(); db.transaction('aac', 'readwrite').objectStore('aac').delete('one.mkv'); });
	await page.reload();
	await page.waitForFunction(() => render.ready);
	await page.evaluate(() => player.play('k', 'session-a', 4000, 9000));
	await page.getByText('This sound is on the PC. Sync the recording to hear it here again.').waitFor();
	assert.ok((await entry(page)).obs[0].swapped);
	await putCopy(page, 'one.mkv');
	await exact(page, 6750);
});

check('the few milliseconds of lining up don’t make anything look changed', [session('session-a', [obs('one.mkv', 0, 30000, 180)], [{ id: 'c1', startMs: 4000, endMs: 9000, number: 1, note: 'Welcome' }])], async (page) => {
	await keepOwn(page, 'session-a');
	await page.evaluate(() => { markSent('one.mkv', ClipLists.of('one.mkv')); window.was = Queue.cut(ClipLists.of('one.mkv')[0]); });
	await putCopy(page, 'one.mkv');
	await swapped(page);
	const got = await page.evaluate(() => {
		const c = ClipLists.of('one.mkv')[0], job = { clipId: 'c1', title: 'Welcome', state: 'done', sig: Queue.signature(window.was, 'Welcome') };
		return { moved: Queue.cut(c) !== window.was, sent: sentList('one.mkv').sigs.c1 === ClipLists.signature(c), same: Queue.sameCut(job, Queue.cut(c)),
			words: videoWords(job, Queue.signature(Queue.cut(c), 'Welcome'))[0], trimmed: Queue.sameCut(job, Queue.cut(Object.assign({}, c, { endMs: c.endMs + 300 }))) };
	});
	assert.deepEqual(got, { moved: true, sent: true, same: true, words: 'Video ready', trimmed: false });
});

check('a backup holds the sound of clips that only the copy has, once, and it plays in another browser', [session('session-a', [obs('one.mkv', 0, 30000, 100)], [{ id: 'c1', startMs: 12000, endMs: 14000, number: 1, note: '' }, { id: 'c2', startMs: 15000, endMs: 17000, number: 2, note: '' }])], async (page) => {
	await keepOwn(page, 'session-a');
	await putCopy(page, 'one.mkv');
	await swapped(page);
	await until(() => pieces(page), (p) => !p.length, 'own pieces go');
	const [download] = await Promise.all([page.waitForEvent('download'), page.evaluate(() => backupAll())]);
	const got = JSON.parse(fs.readFileSync(await download.path(), 'utf8'));
	assert.deepEqual(got.audio.map((a) => [a.startMs, a.durMs]), [[2000, 25000]]);
});

check('a copy shorter than its stretch leaves the stretch as long as it was', [session('session-a', [obs('one.mkv', 0, 70000, 100)])], async (page) => {
	await keepOwn(page, 'session-a', { to: 55000 });
	await putCopy(page, 'one.mkv');
	const r = await swapped(page);
	assert.deepEqual([r.obs[0].fromMs, r.obs[r.obs.length - 1].toMs], [0, 70000]);
});

test('a lost connection in the middle of a short stretch: shorter windows are matched either side of it', async () => {
	const sound = { gapped: (a, b) => a < 20000 && b > 15000, measure: async () => 120, quietest: async (ms) => ms };
	assert.deepEqual(await S.lineUp(5000, 33000, sound), { stretches: [{ fromMs: 5000, toMs: 33000, alignMs: 120 }] });
});
