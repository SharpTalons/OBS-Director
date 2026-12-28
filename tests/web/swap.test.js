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

function check(name, recordings, body, setup = () => {}) {
	test(name, async () => {
		const context = await browser.newContext({ viewport: { width: 412, height: 900 }, locale: 'en-GB' });
		const pc = new Pc(), errors = [];
		try {
			pc.answer = 'denied';
			setup(pc);
			await pc.attach(context);
			await context.route(`http://${HOST}/aac/**`, async (route) => { await pc.copyWait; return route.fulfill({ status: 200, body: Buffer.from(COPY, 'base64'), headers: { 'Content-Type': 'audio/mp4' } }); });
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
			await body(page, pc);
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

/* ---------------- the list and OBS's sound together ---------------- */
/** A PC that gives the recording's sound when asked, as the real one does. */
function aacFromPc(pc) {
	pc.on['recording.aac'] = () => ({ state: 'ready', token: 't', bytes: 0, trackMatchesLive: true });
}
const toList = async (page) => { await page.getByRole('navigation', { name: 'Main' }).getByRole('button', { name: /^Recordings/ }).click(); };
const cards = (page) => page.locator('.rl-card.rl-sess');
const copyHere = (page) => page.evaluate(() => idb.aacGet('one.mkv').then(Boolean));
const evict = (page) => page.evaluate(async () => { const db = await idb.open(); await new Promise((ok) => { const tx = db.transaction('aac', 'readwrite'); tx.objectStore('aac').delete('one.mkv'); tx.oncomplete = ok; }); });
const reopen = async (page) => { await page.reload(); await page.waitForFunction(() => render.ready); await toList(page); };
/** A session OBS's sound replaced altogether: no piece of this browser's own is left. */
async function replaced(page) {
	await keepOwn(page, 'session-a');
	await putCopy(page, 'one.mkv');
	await swapped(page);
	await until(() => pieces(page), (p) => !p.length, 'own pieces go');
}
const whole = (clips) => [session('session-a', [obs('one.mkv', 0, 30000, 100)], clips)];

check('a session whose sound is all OBS’s keeps its card, Play and delete words; its copy goes only once Undo has run out', whole(), async (page) => {
	await replaced(page);
	await reopen(page);
	await cards(page).waitFor();
	await page.getByRole('button', { name: 'Play the session' }).click();
	await until(() => page.evaluate(() => player.key), (k) => k === 'session:session-a', 'plays');
	await page.evaluate(() => player.stop());
	await page.getByRole('button', { name: /^More about/ }).click();
	await page.getByRole('dialog').getByRole('button', { name: 'Delete this session' }).click();
	const ask = page.getByRole('dialog').filter({ hasText: 'Its 1 minute of sound is deleted from this browser.' });
	await ask.getByRole('button', { name: 'Delete', exact: true }).click();
	await until(() => cards(page).count(), (n) => n === 0, 'gone');
	assert.ok(await copyHere(page), 'the copy waits for Undo');
	await page.getByRole('button', { name: 'Undo' }).click();
	await until(() => cards(page).count(), (n) => n === 1, 'back');
	assert.ok(await copyHere(page));
	await page.getByRole('button', { name: /^More about/ }).click();
	await page.getByRole('dialog').getByRole('button', { name: 'Delete this session' }).click();
	await ask.getByRole('button', { name: 'Delete', exact: true }).click();
	await until(() => copyHere(page), (v) => !v, 'gone after Undo');
});

check('with OBS’s copy thrown away and no sound of its own left, the card stays and Sync brings the sound back to its place', whole(), async (page, pc) => {
	await replaced(page);
	await evict(page);
	pc.answer = 'welcome';
	await reopen(page);
	await page.getByText('OBS’s sound is on the PC').first().waitFor();
	await page.locator('.rl-sess .swap-act', { hasText: 'Sync' }).click();
	await until(() => copyHere(page), Boolean, 'copied again');
	await page.locator('.rl-sess .swap-words', { hasText: 'OBS’s sound is in' }).waitFor();
	await exact(page, 6750);
}, aacFromPc);

check('keeping sound for days: an old session with no clips lets its copy go, one with clips keeps it', [
	session('session-a', [obs('one.mkv', 0, 30000, 100)]), session('session-b', [obs('two.mkv', 0, 30000, 100)], [{ id: 'c1', startMs: 4000, endMs: 9000, number: 1, note: '' }])].map((r) => Object.assign(r, { startedAt: Date.now() - 90 * 86400000 })), async (page) => {
	await keepOwn(page, 'session-a');
	await keepOwn(page, 'session-b');
	await putCopy(page, 'one.mkv');
	await putCopy(page, 'two.mkv');
	await swapped(page, 'session-a');
	await swapped(page, 'session-b');
	await page.evaluate(async () => { for (const f of ['one.mkv', 'two.mkv']) { const rec = await idb.aacGet(f); rec.at -= 40 * 86400000; await idb.aacPut(rec); } settings.keepDays = 30; saveSettings(); });
	await page.reload();
	await page.waitForFunction(() => render.ready);
	await until(() => copyHere(page), (v) => !v, 'released');
	assert.ok(await page.evaluate(() => idb.aacGet('two.mkv').then(Boolean)));
	assert.ok(!(await entry(page)).obs[0].swapped);
});

check('storage that can’t be read just now is not a copy that is gone: the session keeps its sound', [Object.assign(session('session-a', [obs('one.mkv', 0, 30000, 100)]), { startedAt: Date.now() - 90 * 86400000 })], async (page) => {
	await replaced(page);
	const swappedStill = () => page.evaluate(() => recordings[0].obs[0].swapped === true);
	await page.evaluate(async () => { const rec = await idb.aacGet('one.mkv'); rec.at -= 40 * 86400000; await idb.aacPut(rec); });
	await page.evaluate(async () => { const open = idb.open; idb.open = async () => null; await pruneCopies(30); idb.open = open; });
	assert.ok(await swappedStill());
	assert.ok(await copyHere(page));
	await page.evaluate(() => pruneCopies(30));
	assert.ok(!(await swappedStill()), 'and once it can be read, it goes as before');
});

check('a piece being decoded at one rate is never handed to a reader at another', whole(), async (page) => {
	await keepOwn(page, 'session-a');
	const rates = await page.evaluate(async () => {
		const seg = (await idb.forFile('session-a'))[0], of = (rate) => decodePiece(new OfflineAudioContext(1, 1, rate), seg, true);
		return (await Promise.all([of(44100), of(48000), of(48000)])).map((b) => b.sampleRate);
	});
	assert.deepEqual(rates, [44100, 48000, 48000]);
});

/* ---------------- playing hours of sound ---------------- */
const LONG = 20 * 60000;
const long = [Object.assign(session('session-a', []), { durationMs: LONG })];
/** [LONG] of sound in 30 s pieces, at a low rate to keep the check quick. */
const keepLong = (page) => page.evaluate(async (ms) => {
	const x = new Float32Array(8000 * 30).map((_, i) => Math.sin(i / 3) * 0.3), blob = wavBlob(8000, x, x);
	for (let at = 0; at < ms; at += 30000) await idb.put({ id: 'session-a-' + at, file: 'session-a', startMs: at, durMs: 30000, mime: 'audio/wav', blob, at: Date.now() });
}, LONG);
/** Notes what is scheduled, and how much decoded sound the player holds (in seconds). */
const spy = () => {
	const start = AudioBufferSourceNode.prototype.start;
	window.sounds = [];
	AudioBufferSourceNode.prototype.start = function (when, offset, dur) { window.sounds.push({ when, offset, dur }); return start.call(this, when, offset, dur); };
	window.held = () => new Set(player.sources.map((s) => s.buffer).concat(((player.got && player.got.pieces) || []).map((p) => p.buffer))).size && [...new Set(player.sources.map((s) => s.buffer).concat(((player.got && player.got.pieces) || []).map((p) => p.buffer)))].reduce((sum, b) => sum + b.duration, 0);
};
/** The scheduled sounds follow one another with no hole and no overlap. */
const gapless = (sounds) => {
	const sorted = sounds.filter((s) => s.dur > 0).sort((a, b) => a.when - b.when);
	for (let i = 1; i < sorted.length; i++) assert.ok(Math.abs(sorted[i].when - (sorted[i - 1].when + sorted[i - 1].dur)) < 0.003, 'seam ' + i + ': ' + JSON.stringify(sorted.slice(i - 1, i + 1)));
	return sorted.reduce((sum, s) => sum + s.dur, 0);
};

check('a long session plays in stretches: a minute or two held, seeking, pausing, and on to its end', long, async (page) => {
	await keepLong(page);
	await page.evaluate(spy);
	await page.evaluate((ms) => player.play('session:session-a', 'session-a', 0, ms), LONG);
	await until(() => page.evaluate(() => held()), (s) => s >= 60, 'a minute ahead');
	assert.ok(await page.evaluate(() => held()) <= 150, 'held ' + await page.evaluate(() => held()));
	assert.ok(gapless(await page.evaluate(() => sounds)) >= 60);
	await page.evaluate(() => { sounds.length = 0; player.seek(10 * 60000 + 15000); });
	await until(() => page.evaluate(() => held()), (s) => s >= 60, 'there');
	assert.ok(Math.abs(await page.evaluate(() => player.posMs()) - (10 * 60000 + 15000)) < 3000);
	gapless(await page.evaluate(() => sounds));
	await page.evaluate(() => player.pause());
	const at = await page.evaluate(() => player.posMs());
	assert.equal(await page.evaluate(() => player.sources.length), 0);
	await page.evaluate(() => { sounds.length = 0; player.resume(); });
	await until(() => page.evaluate(() => held()), (s) => s >= 60, 'again');
	assert.ok(await page.evaluate(() => player.posMs()) >= at);
	await page.evaluate((ms) => player.seek(ms - 2000), LONG);
	await until(() => page.evaluate(() => player.key), (k) => !k, 'ends');
});

check('a stretch at a time, the whole of it is scheduled without a seam, however slow the first decode', long, async (page) => {
	await keepLong(page);
	await page.evaluate(() => { const d = BaseAudioContext.prototype.decodeAudioData; let first = true; AudioContext.prototype.decodeAudioData = function (...a) { if (!first) return d.apply(this, a); first = false; return new Promise((ok) => setTimeout(ok, 1500)).then(() => d.apply(this, a)); }; });
	await page.evaluate(spy);
	await page.evaluate((ms) => { player.AHEAD = ms; return player.play('session:session-a', 'session-a', 0, ms); }, LONG);
	await until(() => page.evaluate(() => sounds.reduce((sum, s) => sum + s.dur, 0)), (s) => s > LONG / 1000 - 0.1, 'all of it');
	gapless(await page.evaluate(() => sounds));
});

/* ---------------- the waveforms ---------------- */
const NO_SOUND = 'No sound in this browser', MAKING = 'Making the waveform…', UNREADABLE = 'Couldn’t read its sound';
const clip = (id, from, to) => ({ id, startMs: from, endMs: to, number: 1, note: id });
const three = [session('session-a', [], [clip('Welcome', 4000, 9000)]), session('session-b', [], [clip('Silent', 4000, 9000)]), session('session-c', [], [clip('Broken', 4000, 9000)])];
const keepThree = (page) => page.evaluate(async () => {
	/* nothing is read before the page is opened again */
	Wave.hold();
	const x = swapMaster().slice(0, 48000 * 30);
	await idb.put({ id: 'a0', file: 'session-a', startMs: 0, durMs: 30000, mime: 'audio/wav', blob: wavBlob(48000, x, x), at: Date.now() });
	await idb.put({ id: 'c0', file: 'session-c', startMs: 0, durMs: 30000, mime: 'audio/wav', blob: new Blob(['not sound at all'], { type: 'audio/wav' }), at: Date.now() });
});
const waveLog = (page) => page.evaluate(() => JSON.stringify(applog).match(/Waveforms: [^"]*/g) || []);

check('every clip and session without a waveform gets one made after the page opens, without a tap, and it is kept', three, async (page) => {
	await keepThree(page);
	await page.reload();
	await page.waitForFunction(() => render.ready);
	await until(() => waveLog(page), (l) => l.some((x) => x === 'Waveforms: 1 made, 1 with no sound, 1 unreadable'), 'one line at the end');
	assert.ok(await page.evaluate(() => Wave.bar('session-a', 4000, 9000) > 0.02));
	await toList(page);
	const card = (id) => page.locator('.rl-sess[data-sess="' + id + '"]');
	await card('session-b').getByText(NO_SOUND).first().waitFor();
	await card('session-c').getByText(UNREADABLE).first().waitFor();
	assert.equal(await card('session-a').locator('.wave-say').count(), 0);
	assert.match(await card('session-b').locator('.sp-wave').getAttribute('aria-label'), new RegExp(NO_SOUND));
	assert.match(await card('session-b').locator('.sp-thumb').getAttribute('aria-label'), new RegExp(NO_SOUND));
	await page.getByRole('button', { name: /^Clip info: Silent/ }).click();
	await page.locator('dialog.ci-page .ci-pic').getByText(NO_SOUND).waitFor();
	/* kept: nothing is decoded a second time */
	await new Promise((r) => setTimeout(r, 2000));
	await page.addInitScript(() => { const d = BaseAudioContext.prototype.decodeAudioData; window.sizes = []; BaseAudioContext.prototype.decodeAudioData = function (...a) { window.sizes.push(a[0].byteLength); return d.apply(this, a); }; });
	await reopen(page);
	await card('session-a').locator('.sp-wave').waitFor();
	assert.equal(await card('session-a').locator('.wave-say').count(), 0);
	await new Promise((r) => setTimeout(r, 4000));
	/* (the small decodes are the app's own taps) */
	assert.deepEqual(await page.evaluate(() => sizes.filter((n) => n > 100000)), [], 'a kept waveform is not made again');
});

check('while a waveform is being made it says so', three, async (page) => {
	await keepThree(page);
	await page.evaluate(() => { Wave.hold(); Wave.forget('session-a'); });
	await toList(page);
	await page.locator('.rl-sess[data-sess="session-a"]').getByText(MAKING).first().waitFor();
});

check('no waveform is made while a running recording is listened to', three, async (page) => {
	await page.getByText('Connected to BOOTH-PC', { exact: true }).waitFor();
	await until(() => page.evaluate(() => !!(state.status && state.status.recActive)), Boolean, 'recording');
	await page.evaluate(() => { state.listening = true; });
	await keepThree(page);
	await page.evaluate(async () => { Wave.held = 0; Wave.waiting.splice(0).forEach((go) => go()); await Wave.sweep(); });
	assert.equal(await page.evaluate(() => Wave.bar('session-a', 4000, 9000)), null);
}, (pc) => { pc.answer = 'welcome'; pc.rec.active = true; });

/* ---------------- the whole way through ---------------- */
/** A picture of the screen as it is, at a phone's and a desktop's width, when SHOTS names a folder for them. */
async function shot(page, name, top = true) {
	if (!process.env.SHOTS) return;
	if (top) await page.evaluate(() => { const m = document.querySelector('.main'); if (m) m.scrollTop = 0; });
	for (const width of [412, 1280]) {
		await page.setViewportSize({ width, height: 900 });
		await page.waitForTimeout(500);
		await page.screenshot({ path: path.join(process.env.SHOTS, name + '-' + width + '.png') });
	}
	await page.setViewportSize({ width: 412, height: 900 });
}
/* OBS records one file right through; this browser lost the Wi-Fi from 10 to 15 s */
const gap = [obs('one.mkv', 0, 10000, 100), obs('one.mkv', 16000, 30000, 100)];
const through = [
	Object.assign(session('session-a', gap, [{ id: 'c1', startMs: 8000, endMs: 18000, number: 1, note: 'Welcome' }]), { startedAt: Date.UTC(2026, 11, 27, 10) }),
	Object.assign(session('session-b', [], [{ id: 'c2', startMs: 4000, endMs: 9000, number: 1, note: 'Notices' }]), { startedAt: Date.UTC(2026, 11, 20, 10) }),
	Object.assign(session('session-c', [], [{ id: 'c3', startMs: 4000, endMs: 9000, number: 1, note: 'Prayer' }]), { startedAt: Date.UTC(2026, 11, 13, 10) }),
];
let letCopy;
const copyHeld = () => new Promise((ok) => { letCopy = ok; });

check('from Sync on the card to delete and Undo: a session with a Wi-Fi gap gets OBS’s sound', through, async (page, pc) => {
	await page.getByText('Connected to BOOTH-PC', { exact: true }).waitFor();
	await keepOwn(page, 'session-a', { holes: [[10000, 15000]] });
	await page.evaluate(() => idb.put({ id: 'c0', file: 'session-c', startMs: 0, durMs: 30000, mime: 'audio/wav', blob: new Blob(['not sound at all'], { type: 'audio/wav' }), at: Date.now() }));
	await reopen(page);
	const card = page.locator('.rl-sess[data-sess="session-a"]');
	const says = (words) => card.locator('.swap-words', { hasText: words }).waitFor();
	await says('OBS’s sound is on the PC');
	for (const [id, words] of [['session-c', UNREADABLE], ['session-b', NO_SOUND]]) {
		await page.waitForFunction((x) => { const el = document.querySelector('.rl-sess[data-sess="' + x + '"] .sp-wave'); if (el) el.scrollIntoView(); return el; }, id);
		await page.locator('.rl-sess[data-sess="' + id + '"] .sp-wave').getByText(words).waitFor();
	}
	await card.evaluate((el) => el.scrollIntoView());
	await until(() => page.evaluate(() => Wave.bar('session-a', 2000, 8000)), (v) => v > 0.02, 'the waveform before');
	assert.equal(await card.locator('.obs-mark').count(), 0);
	await shot(page, '1-before');
	await page.evaluate(() => document.querySelector('.rl-sess[data-sess="session-b"]').scrollIntoView());
	await shot(page, '2-no-sound-and-unreadable', false);
	/* one being made */
	await page.evaluate(() => { window.freed = Wave.hold(); Wave.forget('session-a'); render(); });
	await card.getByText(MAKING).first().waitFor();
	await shot(page, '3-being-made');
	await page.evaluate(() => freed());
	/* the words at their tightest: 320 px, the largest text, Liquid Glass */
	if (process.env.SHOTS) {
		const fonts = await page.context().newCDPSession(page);
		await fonts.send('Page.enable');
		await fonts.send('Page.setFontSizes', { fontSizes: { standard: 32 } });
		await page.evaluate(() => { window.freed = Wave.hold(); Wave.forget('session-a'); settings.textSize = 2; settings.look = 'glass'; applyTextSize(); applyLook(); });
		await page.setViewportSize({ width: 320, height: 900 });
		for (const [name, id] of [['8-making', 'session-a'], ['9-none', 'session-b'], ['10-unreadable', 'session-c']]) {
			await page.evaluate((x) => { render(); document.querySelector('.rl-sess[data-sess="' + x + '"] .sp-wave').scrollIntoView({ block: 'center' }); }, id);
			await page.waitForTimeout(700);
			await page.screenshot({ path: path.join(process.env.SHOTS, name + '-320-200-glass.png') });
		}
		await fonts.send('Page.setFontSizes', { fontSizes: { standard: 16 } });
		await page.evaluate(() => { freed(); settings.textSize = 2; settings.look = 'auto'; applyTextSize(); applyLook(); render(); });
		await page.setViewportSize({ width: 412, height: 900 });
	}
	/* every word the line says on the way */
	await page.evaluate(() => {
		window.said = [];
		new MutationObserver(() => { for (const el of document.querySelectorAll('.rl-sess[data-sess="session-a"] .swap-words')) { const t = el.textContent.replace(/\d+%/, 'n%'); if (said[said.length - 1] !== t) said.push(t); } }).observe(document.body, { subtree: true, childList: true, characterData: true });
	});
	await card.locator('.swap-act', { hasText: 'Sync' }).click();
	await says(/Waiting for the PC|Getting OBS’s sound/);
	await shot(page, '4-working');
	letCopy();
	await says('OBS’s sound is in');
	const said = await page.evaluate(() => window.said);
	assert.ok(said.some((t) => t.startsWith('Putting in OBS’s sound')), JSON.stringify(said));
	const r = await entry(page);
	assert.deepEqual(r.obs.map((x) => [x.fromMs, x.toMs, x.swapped]), [[0, 30000, true]], 'the gap is filled');
	/* the mark, the waveform made anew (with the gap now in it), Play across the borders */
	assert.equal(await card.locator('.obs-mark').count(), 1);
	assert.match(await card.locator('.sp-wave').getAttribute('aria-label'), /OBS sound from 0:00:00 to 0:00:30$/);
	await until(() => page.evaluate(() => Wave.bar('session-a', 11000, 14000)), (v) => v > 0.02, 'the gap in the picture');
	await until(() => card.locator('.wave-say').count(), (n) => n === 0, 'a waveform again');
	await shot(page, '5-after');
	await page.evaluate(spy);
	await card.getByRole('button', { name: 'Play the session' }).click();
	await until(() => page.evaluate(() => sounds.filter((s) => s.dur).length), (n) => n > 0, 'playing');
	assert.ok(Math.abs(gapless(await page.evaluate(() => sounds.filter((s) => s.dur))) - 30) < 0.1);
	await page.evaluate(() => player.stop());
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	const info = page.locator('dialog.ci-page');
	await info.locator('.swap-words', { hasText: 'OBS’s sound' }).waitFor();
	await info.locator('.ci-wave canvas').waitFor();
	await shot(page, '6-clip-info', false);
	await info.getByRole('button', { name: /^(Back|Close)$/ }).filter({ visible: true }).click();
	await page.getByRole('button', { name: /^More about .*27 Dec/ }).click();
	await page.getByRole('dialog').getByRole('button', { name: 'Delete this session' }).click();
	await shot(page, '7-delete', false);
	await page.getByRole('dialog').getByRole('button', { name: 'Delete', exact: true }).click();
	await until(() => card.count(), (n) => n === 0, 'deleted');
	await page.getByRole('button', { name: 'Undo' }).click();
	await says('OBS’s sound is in');
	assert.ok(await copyHere(page));
	await exact(page, 12000);
}, (pc) => {
	pc.answer = 'welcome';
	pc.on['recording.aac'] = () => ({ state: 'ready', token: 't', bytes: 0, trackMatchesLive: true });
	pc.copyWait = copyHeld();
});
