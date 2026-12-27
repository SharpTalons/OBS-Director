/*
 * OBS Director: checks of the browser version (src/web) in a real browser, against a stand-in PC (pc.js). Run by CI
 * (.github/workflows/plugin-tests.yaml) on every pull request and before every release:
 *
 *   cd tests/web && npm ci && npx playwright install chromium && npm test
 *
 * Each check has a browser of its own, with nothing kept from another. Any error on the page fails it.
 */
'use strict';
const { test, describe, before, after } = require('node:test');
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { Pc, HOST } = require('./pc.js');

const MIN = 60000;
/** a moment of December 2026; London is on UTC then */
const dec = (day, hour, min) => Date.UTC(2026, 11, day, hour, min);
const NOW = dec(28, 12, 0);

let browser;
before(async () => { browser = await chromium.launch(); });
after(async () => { await browser.close(); });

/** A session of this browser: [obs] its OBS stretches, [clips] its clips, both in minutes from its start. */
const session = (id, startedAt, minutes, obs, clips = []) => ({
	file: 'session-' + id, session: true, startedAt, durationMs: minutes * MIN, live: false, savedOnPc: null,
	obs: obs.map(([file, from, to, inFile = 0]) => ({ file, fromMs: from * MIN, toMs: to * MIN, fileStartMs: inFile * MIN })),
	clips: clips.map(([cid, from, to, note], i) => ({ id: cid, startMs: from * MIN, endMs: to * MIN, note, number: i + 1, createdAt: startedAt + to * MIN })),
});

/** One check: a page with [recordings] kept from before, and a PC; [first]: a browser that never opened it. */
const checks = [];
function check(name, { recordings = [], first = false, pc: setup = () => {} }, body) {
	checks.push([name, async () => {
		const context = await browser.newContext({ viewport: { width: 412, height: 900 }, timezoneId: 'Europe/London', locale: 'en-GB', reducedMotion: 'reduce' });
		const pc = new Pc(), errors = [];
		try {
			setup(pc);
			await pc.attach(context);
			const page = await context.newPage();
			page.setDefaultTimeout(10000);
			page.on('pageerror', (e) => errors.push(String(e.stack || e)));
			await page.clock.install({ time: NOW });
			if (!first) await page.addInitScript((kept) => {
				if (localStorage.getItem('obsdirector.settings')) return;
				localStorage.setItem('obsdirector.settings', JSON.stringify({ nameChosen: true, deviceName: 'Check', walkthroughSeen: true, pcClipLists: true }));
				localStorage.setItem('obsdirector.recordings', JSON.stringify(kept));
			}, recordings);
			await page.goto(`http://${HOST}/`);
			await body(page, pc);
			assert.deepEqual(errors, [], 'errors on the page');
		} finally {
			pc.stop();
			await context.close();
		}
	}]);
}

const tab = (page, name) => page.getByRole('navigation', { name: 'Main' }).getByRole('button', { name: new RegExp('^' + name) }).click();
const connected = (page) => page.getByText('Connected to BOOTH-PC', { exact: true }).waitFor();
/** The dates on Recordings, newest first, each as its heading and the line under it: "26 Dec, 2 recordings · 1 clip". */
const boxes = (page) => page.locator('section.day-box').evaluateAll((all) => all.map((b) => b.querySelector('h2').textContent.replace(/^\D*(\d+ Dec).*$/, '$1') + ', ' + b.querySelector('.day-head p').textContent));
const rows = (page) => page.getByRole('button', { name: /^Clip info: / });
const kept = (page) => page.evaluate(() => JSON.parse(localStorage.getItem('obsdirector.recordings')));
/** Waits until [read] gives something [ok] takes, and returns it. */
async function until(read, ok, what) {
	let last;
	for (const end = Date.now() + 10000; Date.now() < end;) {
		last = await read();
		if (ok(last)) return last;
		await new Promise((r) => setTimeout(r, 50));
	}
	assert.fail(what + ': ' + JSON.stringify(last));
}
const showsBoxes = async (page, want) => {
	await tab(page, 'Recordings');
	await until(() => boxes(page), (b) => JSON.stringify(b) === JSON.stringify(want), 'date boxes, wanted ' + JSON.stringify(want));
};

/* ---------------- connecting ---------------- */

check('the first visit asks for a name, waits for Allow, then connects', { first: true, pc: (pc) => { pc.answer = 'pending'; } }, async (page, pc) => {
	const name = page.getByRole('textbox');
	await name.waitFor();
	assert.equal(pc.got.length, 0, 'nothing is sent before a name is chosen');
	await name.fill('Balcony');
	await name.press('Enter');
	const hello = await until(() => pc.got.find((m) => m.type === 'hello'), Boolean, 'hello');
	assert.equal(hello.device, 'Balcony');
	assert.match(hello.deviceId, /^[A-Za-z0-9-]{16,64}$/);
	await page.getByText(/Allow/).first().waitFor();
	pc.allow();
	await connected(page);
});

check('a lost connection is said, and comes back by itself', {}, async (page, pc) => {
	await connected(page);
	await pc.drop();
	await page.getByText('Connected to BOOTH-PC', { exact: true }).waitFor({ state: 'hidden' });
	await connected(page);
	assert.equal(pc.got.filter((m) => m.type === 'hello').length, 2);
});

check('every page opens, connected or not', { recordings: [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 60]], [['c1', 5, 6, 'Welcome']])] }, async (page, pc) => {
	await connected(page);
	for (const go of ['connected', 'not connected']) {
		for (const [name, heading] of [['Recordings', 'Recordings'], ['Desk', 'Desk'], ['Settings', 'Settings'], ['Monitor', 'Monitor']]) {
			await tab(page, name);
			await page.getByRole('heading', { name: heading, level: 1, exact: true }).waitFor({ state: 'attached' });
		}
		if (go === 'connected') { pc.answer = 'denied'; await pc.drop(); await page.getByText('Connected to BOOTH-PC', { exact: true }).waitFor({ state: 'hidden' }); }
	}
});

/* ---------------- sessions on Recordings ---------------- */

const evening = (minutes) => session('eve', dec(26, 21, 30), minutes, [['eve.mkv', 0, minutes]], [['c1', 5, 6, 'Welcome']]);
const night = (min) => session('night', dec(27, 0, min), 30, [['night.mkv', 0, 30]], [['c2', 5, 6, 'Closing']]);

check('a recording 10 minutes after the last one, past midnight, is the same session', { recordings: [night(5), evening(145)] }, async (page) => {
	await showsBoxes(page, ['26 Dec, 2 recordings · 2 clips']);
});

check('a recording 11 minutes after the last one, past midnight, is its own session', { recordings: [night(6), evening(145)] }, async (page) => {
	await showsBoxes(page, ['27 Dec, Yesterday · 1 recording · 1 clip', '26 Dec, 1 recording · 1 clip']);
});

/* an hour's pause: 21:30 to 23:55, with 1 h 25 min in the file */
check('a pause this browser saw doesn’t split a session', {
	recordings: [night(0), session('eve', dec(26, 21, 30), 145, [['eve.mkv', 0, 30], ['eve.mkv', 90, 145, 30]], [['c1', 5, 6, 'Welcome']])],
}, async (page) => {
	await showsBoxes(page, ['26 Dec, 2 recordings · 2 clips']);
});

check('a pause only the PC saw doesn’t split a session', {
	recordings: [night(0), session('eve', dec(26, 21, 30), 20, [['eve.mkv', 0, 20]], [['c1', 5, 6, 'Welcome']])],
	pc: (pc) => { pc.recordings = [{ file: 'eve.mkv', startedAt: dec(26, 21, 30), durationMs: 85 * MIN, endedAt: dec(26, 23, 55), aac: { state: 'none' } }]; },
}, async (page, pc) => {
	await connected(page);
	await showsBoxes(page, ['26 Dec, 2 recordings · 2 clips']);
	/* what the PC said is kept while it is away */
	pc.answer = 'denied';
	await page.reload();
	await showsBoxes(page, ['26 Dec, 2 recordings · 2 clips']);
});

check('a PC from before 0.40, which doesn’t say when a recording ended, goes by its length', {
	recordings: [night(5), session('eve', dec(26, 21, 30), 20, [['eve.mkv', 0, 20]])],
	pc: (pc) => { pc.recordings = [{ file: 'eve.mkv', startedAt: dec(26, 21, 30), durationMs: 145 * MIN, aac: { state: 'none' } }]; },
}, async (page) => {
	await connected(page);
	await showsBoxes(page, ['26 Dec, 2 recordings · 1 clip']);
});

check('a clip that runs from one recording into the next is listed once', {
	recordings: [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 30], ['two.mkv', 30, 60]], [['c1', 29, 33, 'Offering']])],
}, async (page) => {
	await tab(page, 'Recordings');
	await rows(page).first().waitFor();
	assert.equal(await rows(page).count(), 1);
	/* in the one that holds most of it, from where that takes it up */
	assert.match(await page.locator('.rl-sess', { has: rows(page) }).getByRole('button', { name: /two/ }).first().getAttribute('aria-label'), /1 clip/);
	assert.match(await rows(page).getAttribute('aria-label'), /00:00:00/);
	const words = await page.locator('main, .main').first().innerText();
	assert.doesNotMatch(words, /Morning|Afternoon|Evening|Night/);
});

/* ---------------- clips ---------------- */

const service = () => [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 60]], [['c1', 5, 7, 'Welcome'], ['c2', 20, 25, 'Sermon']])];

check('the search narrows the list and can be cleared', { recordings: service() }, async (page) => {
	await tab(page, 'Recordings');
	await page.getByRole('searchbox').fill('serm');
	await page.getByText('1 of 2 clips', { exact: true }).waitFor();
	assert.equal(await rows(page).count(), 1);
	await page.getByRole('button', { name: 'Clear search and filters' }).click();
	await until(() => rows(page).count(), (n) => n === 2, 'both clips again');
});

async function openEditor(page, clip) {
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: new RegExp('^Clip info: ' + clip) }).click();
	await page.getByRole('dialog').getByRole('button', { name: 'Edit audio' }).click();
	const editor = page.getByRole('dialog', { name: new RegExp(clip) });
	await editor.getByRole('button', { name: 'Save as copy' }).waitFor();
	return editor;
}
const clipTimes = async (page) => (await kept(page))[0].clips.map((c) => [c.note, c.startMs, c.endMs]);
/** Moves the playhead 5 s on and starts the clip there. */
async function startLater(editor) {
	await editor.getByRole('button', { name: 'On 5 seconds' }).click();
	await editor.getByRole('button', { name: 'Start here' }).click();
}

check('Edit audio saves the new start, also after the page is opened again', { recordings: service(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	const editor = await openEditor(page, 'Welcome');
	assert.equal(await editor.getByRole('button', { name: 'Save', exact: true }).isDisabled(), true, 'nothing to save yet');
	await startLater(editor);
	await editor.getByRole('button', { name: 'Save', exact: true }).click();
	const want = JSON.stringify([['Welcome', 5 * MIN + 5000, 7 * MIN], ['Sermon', 20 * MIN, 25 * MIN]]);
	await until(() => clipTimes(page), (t) => JSON.stringify(t) === want, 'the new start');
	await page.reload();
	await page.getByRole('navigation', { name: 'Main' }).waitFor();
	assert.equal(JSON.stringify(await clipTimes(page)), want);
});

check('Save as copy makes a new clip and leaves the first as it was', { recordings: service(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	const editor = await openEditor(page, 'Sermon');
	await startLater(editor);
	await editor.getByRole('button', { name: 'Save as copy' }).click();
	const times = await until(() => clipTimes(page), (t) => t.length === 3, 'a third clip');
	assert.deepEqual(times.map((t) => t.slice(1)), [[5 * MIN, 7 * MIN], [20 * MIN, 25 * MIN], [20 * MIN + 5000, 25 * MIN]]);
	const ids = (await kept(page))[0].clips.map((c) => c.id);
	assert.equal(new Set(ids).size, 3, 'an id of its own');
});

check('the editor’s view sums: a press that plays, following, and centring past an end', {}, async (page) => {
	const got = await page.evaluate(() => {
		const E = EditView, D = 600000, out = {};
		const v = [100000, 200000];
		out.inView = [E.reveal(v, 100000, D), E.reveal(v, 199000, D)];
		out.left = E.reveal(v, 50000, D);
		out.right = E.reveal(v, 400000, D);
		out.nearStart = E.reveal(v, 1000, D);
		out.nearEnd = E.reveal(v, 599000, D);
		out.whole = E.reveal(E.whole(D), 0, D);
		out.turn = [E.follow(v, 184000, D), E.follow(v, 186000, D), E.follow(v, 20000, D)];
		/* centred on each end, then scrolled, zoomed and played from there */
		const end = E.centre(v, D), start = E.centre(v, 0);
		out.centred = [start, end];
		out.still = [E.clamp(end[0], 100000, D, end), E.clamp(start[0], 100000, D, start)];
		out.noFurther = [E.clamp(end[0] + 9000, 100000, D, end), E.clamp(start[0] - 9000, 100000, D, start)];
		out.back = E.clamp(end[0] - 20000, 100000, D, end);
		out.zoomIn = E.zoom(end, 0.5, D, D);
		out.zoomOut = E.zoom(end, 2, D, D);
		out.wholeCentred = E.centre(E.whole(D), D);
		out.aheadPastEnd = E.follow(E.centre(v, 560000), 596000, D);
		return out;
	});
	assert.deepEqual(got.inView, [null, null]);
	assert.deepEqual(got.left, [35000, 135000]);
	assert.deepEqual(got.right, [385000, 485000]);
	assert.deepEqual(got.nearStart, [-9000, 91000]);
	assert.deepEqual(got.nearEnd, [509000, 609000]);
	assert.equal(got.whole, null);
	assert.deepEqual(got.turn, [null, [171000, 271000], [5000, 105000]]);
	assert.deepEqual(got.centred, [[-50000, 50000], [550000, 650000]]);
	assert.deepEqual(got.still, [[550000, 650000], [-50000, 50000]]);
	assert.deepEqual(got.noFurther, [[550000, 650000], [-50000, 50000]]);
	assert.deepEqual(got.back, [530000, 630000]);
	assert.deepEqual(got.zoomIn, [575000, 625000]);
	assert.deepEqual(got.zoomOut, [500000, 700000], 'the end stays in the middle');
	assert.ok(Math.abs((got.wholeCentred[0] + got.wholeCentred[1]) / 2 - 600000) <= 1);
	assert.equal(got.aheadPastEnd, null, 'no page backwards near the end');
});

/** Silence in place of saved sound, so the editor plays here. */
const withSound = (page) => page.evaluate(() => {
	savedAudio = async (file, from, to) => {
		const rate = 8000, ctx = new OfflineAudioContext(1, 1, rate);
		return { pieces: [{ buffer: ctx.createBuffer(1, Math.ceil((to - from) / 1000 * rate), rate), atMs: from, offsetS: 0, durS: (to - from) / 1000 }] };
	};
});
/** where the playhead is across the view: 0 the left side, 1 the right */
const headAt = (page) => page.evaluate(() => { const t = view.edit; return (t.head - t.aim[0]) / (t.aim[1] - t.aim[0]); });
const aim = (page) => page.evaluate(() => view.edit.aim.join());

check('Edit audio brings the playhead into view when it plays, and Center playhead puts it in the middle', { recordings: service(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	const editor = await openEditor(page, 'Sermon');
	await withSound(page);
	const strip = editor.locator('[data-key=ex-over]'), play = editor.locator('[data-key=ex-play]');
	const away = async () => {
		await strip.focus();
		for (let i = 0; i < 12; i++) await strip.press('ArrowRight');
		assert.ok(await headAt(page) < 0, 'scrolled away from the playhead');
	};
	await away();
	/* (the zoom keys zoom about the playhead, as before; the wheel zooms about the pointer) */
	await editor.locator('[data-key=ex-sound]').hover();
	await page.mouse.wheel(0, 50);
	await page.mouse.wheel(0, -50);
	await page.clock.runFor(1000);
	assert.ok(await headAt(page) < 0, 'not playing: scrolling and zooming leave it away');
	await play.click();
	assert.ok(Math.abs(await headAt(page) - 0.15) < 0.01, 'in view on the press, 15% from the left');
	await editor.getByRole('button', { name: 'Pause' }).waitFor();
	/* scrolled away while playing: it comes back */
	await strip.focus();
	for (let i = 0; i < 12; i++) await strip.press('ArrowRight');
	await until(() => headAt(page), (at) => at >= 0 && at <= 0.85, 'back to the playhead');
	/* a held mouse is not fought; let go, and the view goes back */
	const box = await strip.boundingBox();
	await page.mouse.move(box.x + box.width * 0.5, box.y + box.height / 2);
	await page.mouse.down();
	await page.mouse.move(box.x + box.width - 2, box.y + box.height / 2, { steps: 4 });
	await page.clock.runFor(1000);
	assert.ok(await headAt(page) < 0, 'held: it stays where it is held');
	await page.mouse.up();
	await until(() => headAt(page), (at) => at >= 0 && at <= 0.85, 'back once let go');
	await play.click();
	await away();
	const held = await aim(page);
	await page.clock.runFor(1500);
	assert.equal(await aim(page), held, 'paused: it stays where it was put');
	const before = await page.evaluate(() => JSON.stringify([view.edit.start, view.edit.end, view.edit.skips, view.edit.mode, view.edit.past]));
	await editor.getByRole('button', { name: 'Center playhead' }).click();
	assert.ok(Math.abs(await headAt(page) - 0.5) < 0.001, 'in the middle');
	assert.equal(await page.evaluate(() => JSON.stringify([view.edit.start, view.edit.end, view.edit.skips, view.edit.mode, view.edit.past])), before);
	await away();
	await play.click();
	assert.ok(Math.abs(await headAt(page) - 0.15) < 0.01, 'resuming brings it into view too');
});

check('Extract video asks the PC at once, and the clip says it is in the queue', { recordings: service() }, async (page, pc) => {
	await connected(page);
	await tab(page, 'Recordings');
	await until(() => pc.commands('list.sync').length, Boolean, 'the clip list goes to the PC');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	await page.getByRole('dialog').getByRole('button', { name: /^Extract video/ }).click();
	const asked = await until(() => pc.commands('video.request')[0], Boolean, 'the request');
	assert.equal(asked.args.file, 'one.mkv');
	assert.equal(asked.args.clipId, 'c1');
	await page.getByRole('dialog').getByText(/^(In the queue|Next)/).first().waitFor();
});

check('a clip marked while OBS records is saved, in that recording', { pc: (pc) => { pc.rec = { active: true, paused: false, fileTimeMs: 600000, file: 'live.mkv', nextName: '' }; } }, async (page) => {
	await connected(page);
	await page.getByRole('button', { name: /^Start clip/ }).click();
	await page.clock.runFor(5000);
	await page.getByRole('button', { name: /^End/ }).first().click();
	const list = await until(() => kept(page), (r) => r[0] && r[0].clips.length === 1, 'the clip');
	const c = list[0].clips[0];
	assert.ok(c.endMs - c.startMs >= 4000, 'about 5 s long: ' + (c.endMs - c.startMs));
	await tab(page, 'Recordings');
	await until(() => rows(page).count(), (n) => n === 1, 'the clip on Recordings');
	await page.getByRole('button', { name: /live/ }).first().waitFor();
});

/* ---------------- dates and rings ---------------- */

check('each date is headed in full above its ring, and the ring goes round its recordings only', {
	recordings: [session('b', dec(27, 10, 0), 30, [['two.mkv', 0, 30]], [['c2', 5, 6, 'Closing']]), session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 60]], [['c1', 5, 6, 'Welcome']])],
}, async (page) => {
	await tab(page, 'Recordings');
	await page.getByRole('heading', { level: 2, name: 'Sunday, 27 December 2026' }).waitFor();
	await page.getByRole('heading', { level: 2, name: 'Saturday, 26 December 2026' }).waitFor();
	assert.equal(await page.getByRole('heading', { name: 'December 2026', exact: true }).count(), 0, 'no month heading');
	/* found and measured in one step: a redraw between the two would leave boxes that are no longer on the page */
	const shape = await page.evaluate(() => [...document.querySelectorAll('section.day-box')].map((b) => {
		const head = b.querySelector('.day-head'), ring = b.querySelector('.day-ring'), o = ring.getBoundingClientRect(), i = ring.firstElementChild.getBoundingClientRect();
		return { inRing: ring.contains(head), above: head.getBoundingClientRect().bottom <= o.top, gaps: [i.left - o.left, i.top - o.top, o.right - i.right, o.bottom - i.bottom].map(Math.round), inside: [...ring.children].map((x) => x.className) };
	}));
	for (const one of shape) assert.deepEqual(one, { inRing: false, above: true, gaps: [8, 8, 8, 8], inside: ['day-cards'] });
});

/* ---------------- a clip's files ---------------- */

/** Keeps [wav] (made in the page) as the saved sound of session [file] from its start. */
const keepSound = (page, file, { rate = 48000, seconds = 30, channels = 1, hz = 1000, right = 1, at = 0 } = {}) => page.evaluate(async (o) => {
	const n = o.rate * o.seconds, size = n * o.channels * 2, v = new DataView(new ArrayBuffer(44 + size));
	const str = (at, t) => { for (let i = 0; i < t.length; i++) v.setUint8(at + i, t.charCodeAt(i)); };
	str(0, 'RIFF'); v.setUint32(4, 36 + size, true); str(8, 'WAVEfmt '); v.setUint32(16, 16, true); v.setUint16(20, 1, true); v.setUint16(22, o.channels, true);
	v.setUint32(24, o.rate, true); v.setUint32(28, o.rate * o.channels * 2, true); v.setUint16(32, o.channels * 2, true); v.setUint16(34, 16, true); str(36, 'data'); v.setUint32(40, size, true);
	for (let i = 0; i < n; i++) for (let c = 0; c < o.channels; c++) v.setInt16(44 + (i * o.channels + c) * 2, Math.round(Math.sin((2 * Math.PI * o.hz * i) / o.rate) * 32767 * (c ? o.right : 1)), true);
	await idb.put({ id: o.file + ':' + o.at, file: o.file, startMs: o.at, durMs: o.seconds * 1000, mime: 'audio/wav', blob: new Blob([v.buffer], { type: 'audio/wav' }), at: Date.now() });
}, { file, rate, seconds, channels, hz, right, at });
const short = () => [session('a', dec(26, 10, 0), 1, [['one.mkv', 0, 1]], [['c1', 0, 0.25, 'Welcome']])];
const video = (pc) => { pc.jobs = [{ id: 'j', file: 'one.mkv', clipId: 'c1', n: 1, title: 'Welcome', state: 'done', created: 1, output: 'C:\\Videos\\Service\\Welcome.mp4', video: { w: 1920, h: 1080, bytes: 398458880 } }]; };
async function clipPage(page) {
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	return page.locator('.ci-files');
}

check('the clip page says how big the sound and the video are, and where', { recordings: short(), pc: video }, async (page) => {
	await connected(page);
	await keepSound(page, 'session-a');
	const files = await clipPage(page);
	await files.getByText('Video · 380 MB').waitFor();
	await files.getByText('C:\\Videos\\Service', { exact: true }).waitFor();
	await files.getByText('Welcome.mp4', { exact: true }).waitFor();
	await files.getByText('In this browser’s own storage').waitFor();
	/* the size said is the size of the file Share makes */
	const real = await page.evaluate(async () => { const r = recordings.find((x) => x.file === 'session-a'), c = r.clips[0]; return { made: (await clipWav(r, c)).blob.size, said: wavBytes(c, audio.ctx.sampleRate), text: mb(wavBytes(c, audio.ctx.sampleRate)) }; });
	assert.equal(real.said, real.made);
	await files.getByText('Sound · ' + real.text + ' when shared').waitFor();
});

check('a clip with no sound here says so, and only the controller is shown the PC’s folder', { recordings: short(), pc: (pc) => { video(pc); pc.welcome = { canSendClipList: false, canControl: false }; } }, async (page) => {
	await connected(page);
	const files = await clipPage(page);
	await files.getByText('Sound · not saved in this browser').waitFor();
	await files.getByText('On the PC', { exact: true }).waitFor();
	assert.doesNotMatch(await files.innerText(), /Service|C:/);
});

/* ---------------- the spectrum ---------------- */

check('the spectrum’s maths: level, place, tilt, fall and silence', {}, async (page) => {
	const got = await page.evaluate(() => {
		const S = Spectrum, N = S.SIZE, columns = 716;
		const sine = (hz, rate, amp = 1) => Float32Array.from({ length: N }, (_, i) => amp * Math.sin((2 * Math.PI * hz * i) / rate));
		const power = (x) => S.addPower(x, new Float64Array(N / 2 + 1));
		const out = {};
		for (const rate of [44100, 48000]) {
			out[rate] = [100, 1000, 10000].map((want) => {
				const bin = Math.round((want * N) / rate), hz = (bin * rate) / N, p = power(sine(hz, rate)), cols = S.columns(p, rate, new Float32Array(columns));
				let top = 0;
				for (let i = 1; i < columns; i++) if (cols[i] > cols[top]) top = i;
				/* between bins the Hann window reads a little low, never more than 1.43 dB */
				const off = power(sine(hz + rate / N / 2, rate));
				return { db: 10 * Math.log10(Math.max(...p)), shown: cols[top] - S.tilt(hz), away: Math.abs((top + 0.5) - S.across(hz) * columns), off: 10 * Math.log10(Math.max(...off)) };
			});
			out['above' + rate] = S.columns(power(sine(1000, rate)), rate, new Float32Array(columns)).every((v, i) => S.at(i / columns) <= rate / 2 || v === -Infinity);
		}
		out.tilt = [S.tilt(500), S.tilt(1000), S.tilt(2000), S.tilt(4000)];
		out.fall = S.FALLS.map(([rate]) => [60, 120].map((fps) => {
			const l = Float32Array.of(0);
			for (let i = 0; i < fps / 2; i++) S.fall(l, null, rate, 1 / fps);
			return [rate, l[0]];
		}));
		const rise = S.fall(Float32Array.of(-80), Float32Array.of(-3), 8, 1 / 60)[0];
		const silent = S.columns(power(new Float32Array(N)), 48000, new Float32Array(columns));
		out.rise = rise;
		out.silent = Math.max(...S.fall(new Float32Array(columns).fill(S.FLOOR), silent, 30, 1));
		return out;
	});
	for (const rate of [44100, 48000]) {
		for (const x of got[rate]) {
			assert.ok(Math.abs(x.db) < 0.01, rate + ' level ' + x.db);
			assert.ok(Math.abs(x.shown) < 0.1, rate + ' shown ' + x.shown);
			assert.ok(x.away <= 1, rate + ' place, columns away ' + x.away);
			assert.ok(x.off < 0 && x.off > -1.43, rate + ' between bins ' + x.off);
		}
		assert.ok(got['above' + rate], 'nothing above half of ' + rate);
	}
	assert.deepEqual(got.tilt.map((v) => Math.round(v * 100) / 100), [-4.5, 0, 4.5, 9]);
	for (const both of got.fall) for (const [rate, db] of both) assert.ok(Math.abs(db - Math.max(-90, -rate / 2)) < 0.001, rate + ' dB a second: ' + db);
	assert.equal(got.rise, -3, 'rises at once');
	assert.equal(got.silent, -90, 'silence is empty');
});

check('a full-scale sine reads 0 dB before tilt between two bins too, and noise is not raised', {}, async (page) => {
	const got = await page.evaluate(() => {
		const S = Spectrum, N = S.SIZE, tilt = S.TILT;
		const power = (x) => S.addPower(x, new Float64Array(N / 2 + 1));
		const out = { half: [] };
		S.TILT = 0;
		for (const rate of [44100, 48000, 96000]) for (const bin of [4, 17, 170, 1707]) {
			const hz = ((bin + 0.5) * rate) / N, p = power(Float32Array.from({ length: N }, (_, i) => Math.sin((2 * Math.PI * hz * i) / rate + 0.3)));
			for (const columns of [300, 716, 1472]) out.half.push({ rate, hz, raw: 10 * Math.log10(Math.max(...p)), read: Math.max(...S.columns(p, rate, new Float32Array(columns))) });
		}
		/* white noise, always the same. Now and then a bin of it stands 12 dB clear by chance and is moved, as on the phone:
		   what must not happen is the noise as a whole reading louder */
		let seed = 7, moved = 0, bins = 0, was = 0, is = 0;
		for (let frame = 0; frame < 20; frame++) {
			const p = power(Float32Array.from({ length: N }, () => ((seed = (seed * 16807) % 2147483647) / 2147483647) * 2 - 1));
			const { x, y } = S.curve(p, 48000);
			for (let k = 2; k <= N / 2 - 2; k++) { bins++; was += p[k]; is += 10 ** (y[k] / 10); if (x[k] !== k) moved++; }
		}
		out.noise = 10 * Math.log10(is / was);
		out.moved = moved / bins;
		S.TILT = tilt;
		return out;
	});
	for (const x of got.half) {
		assert.ok(x.raw < -1.4, 'the bins alone read low: ' + x.raw);
		assert.ok(Math.abs(x.read) <= 0.1, x.hz.toFixed(1) + ' Hz at ' + x.rate + ' read ' + x.read);
	}
	assert.ok(got.noise < 0.02 && got.moved < 0.01, 'noise raised by ' + got.noise + ' dB, ' + got.moved + ' of its bins moved');
});

const loudest = (page) => page.evaluate(() => Math.max(...(Spectrum.levels || [Spectrum.FLOOR])));
async function playWelcome(page) {
	await (await clipPage(page)).waitFor();
	await page.getByRole('button', { name: 'Play audio' }).click();
	await page.locator('canvas.pl-spectrum').waitFor();
}

for (const [name, sound, db] of [['a mono clip reads full scale', {}, 0], ['one side of two reads 3 dB down', { channels: 2, right: 0 }, -3]]) {
	check('the spectrum hears the clip playing: ' + name, { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
		await keepSound(page, 'session-a', sound);
		await playWelcome(page);
		/* the page's clock stands for the frames */
		const heard = await until(async () => { await page.clock.runFor(100); return loudest(page); }, (v) => v >= db - 1.5, 'the sine');
		assert.ok(heard <= db + 0.1 && heard >= db - 1.5, 'read ' + heard);
		await page.evaluate(() => player.pause());
		await until(async () => { await page.clock.runFor(1000); return loudest(page); }, (v) => v === -90, 'fallen to the floor');
		/* the live mix is not in it */
		await page.evaluate(() => { const o = audio.ctx.createOscillator(); o.connect(audio.liveGain); o.start(); player.resume(); player.stopSources(); });
		await page.clock.runFor(1000);
		assert.equal(await loudest(page), -90);
	});
}

check('Spectrum smoothing is found by the search, and kept', {}, async (page) => {
	await tab(page, 'Settings');
	await page.getByRole('searchbox').fill('spectrum');
	await page.clock.runFor(500);
	await page.getByRole('combobox', { name: 'Spectrum smoothing' }).selectOption('Very slow');
	await until(() => page.evaluate(() => settings.spectrumFall), (v) => v === 8, 'kept');
	await page.reload();
	await page.getByRole('navigation', { name: 'Main' }).waitFor();
	assert.equal(await page.evaluate(() => settings.spectrumFall), 8);
});

/** The player's picture: the boxes on the page, and where the spectrum's graph and numbers are. */
const playerShape = (page) => page.evaluate(() => {
	const box = (q) => { const r = document.querySelector(q).getBoundingClientRect(); return { x: r.x, y: r.y, w: r.width, h: r.height }; };
	const wrap = getComputedStyle(document.querySelector('.pl-pic-wrap')), pad = (side) => parseFloat(wrap['padding' + side]), outer = box('.pl-pic-wrap');
	/* the place inside its margins */
	const room = { x: outer.x + pad('Left'), y: outer.y + pad('Top'), w: outer.w - pad('Left') - pad('Right'), h: outer.h - pad('Top') - pad('Bottom') };
	return { pic: box('.pl-pic'), place: outer, room, under: ['.pl-side .pl-heading', '.pl-side .pl-seek', '.pl-side .pl-keys'].map(box), ground: getComputedStyle(document.querySelector('.pl-pic')).backgroundColor, area: Spectrum.area, levels: Spectrum.levels.length, dpr: devicePixelRatio };
});

for (const [width, height] of [[360, 740], [412, 900], [412, 600], [1280, 800], [844, 390]]) {
	check('the spectrum’s box is 16:9 in the middle of its place, its numbers beside the graph, at ' + width + ' × ' + height, { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
		await page.setViewportSize({ width, height });
		await keepSound(page, 'session-a');
		await playWelcome(page);
		await page.clock.runFor(1000);
		const got = await playerShape(page), { pic, place, room, area } = got;
		assert.ok(Math.abs(pic.w / pic.h - 16 / 9) < 0.02, 'shape ' + pic.w + ' × ' + pic.h);
		assert.ok(Math.abs((pic.x - room.x) - (room.x + room.w - pic.x - pic.w)) <= 1 && Math.abs((pic.y - room.y) - (room.y + room.h - pic.y - pic.h)) <= 1, 'in the middle: ' + JSON.stringify([pic, room]));
		assert.ok(pic.w <= room.w + 0.5 && pic.h <= room.h + 0.5, 'inside its place');
		/* as large as fits: the whole width between the margins, or the whole height */
		assert.ok(pic.w >= room.w - 1 || pic.h >= room.h - 1, 'as large as fits: ' + JSON.stringify([pic, room]));
		assert.equal(got.ground, 'rgb(17, 19, 24)');
		assert.ok(area.right + 4 <= area.numbers, 'the graph ends before the numbers');
		assert.equal(got.levels, Math.round(area.right * got.dpr));
		assert.ok((area.bottom - area.top) / 9 * area.every >= area.line, 'the numbers don’t touch');
		/* nothing that sounds reaches the strip between the graph and the numbers */
		const over = await page.evaluate(() => {
			const c = Spectrum.canvas, a = Spectrum.area, k = c.width / c.clientWidth;
			return c.getContext('2d').getImageData(Math.ceil(a.right * k) + 1, 0, Math.floor((a.numbers - a.right) * k) - 2, c.height).data.filter((v, i) => i % 4 === 3 && v).length;
		});
		assert.equal(over, 0, 'pixels between the graph and the numbers');
		/* a swipe down over the place, beside or above the box, makes the player small */
		await page.mouse.move(place.x + 6, place.y + 4);
		await page.mouse.down();
		await page.mouse.move(place.x + 6, place.y + 400, { steps: 8 });
		await page.mouse.up();
		await page.clock.runFor(1000);
		await page.locator('canvas.pl-spectrum').waitFor({ state: 'detached' });
	});
}

check('switching to the video and back moves nothing under the picture', { recordings: short(), pc: (pc) => { video(pc); pc.on['video.fetch'] = () => ({ state: 'ready', token: 't' }); } }, async (page) => {
	await connected(page);
	await keepSound(page, 'session-a');
	await playWelcome(page);
	await page.clock.runFor(1000);
	const sound = await playerShape(page);
	await page.getByRole('button', { name: 'Video', exact: true }).click();
	await page.locator('.pl-pic.video').waitFor();
	await page.clock.runFor(500);
	const then = await page.evaluate(() => ['.pl-side .pl-heading', '.pl-side .pl-seek', '.pl-side .pl-keys'].map((q) => Math.round(document.querySelector(q).getBoundingClientRect().y)));
	assert.deepEqual(then, sound.under.map((b) => Math.round(b.y)));
	await page.getByRole('button', { name: 'Sound', exact: true }).click();
	await page.locator('canvas.pl-spectrum').waitFor();
	await page.clock.runFor(500);
	assert.deepEqual((await playerShape(page)).pic, sound.pic);
});

check('the Next card at a clip’s end lies inside the graph, clear of the pitches and the levels', { recordings: [session('a', dec(26, 10, 0), 1, [['one.mkv', 0, 1]], [['c1', 0, 0.1, 'Welcome'], ['c2', 0.2, 0.3, 'Sermon']])], pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await page.setViewportSize({ width: 360, height: 740 });
	await keepSound(page, 'session-a');
	await playWelcome(page);
	await page.evaluate(() => player.finish());
	await page.clock.runFor(1000);
	const got = await page.evaluate(() => {
		const b = document.querySelector('.pl-pic').getBoundingClientRect(), n = document.querySelector('.pl-pic .pl-next').getBoundingClientRect(), a = Spectrum.area;
		return { top: n.top - b.top, right: n.right - b.left, foot: b.bottom - n.bottom, numbers: a.numbers, line: a.line };
	});
	assert.ok(got.top >= 0 && got.right <= got.numbers && got.foot >= got.line + 5, JSON.stringify(got));
});

/** A saved .m4a of an OBS recording (a WAV stands for it) playing in the full player, the <audio>'s copy made by [copy]. */
const keepFile = (page) => page.evaluate(async () => {
	const [seg] = await idb.forFile('session-a');
	await idb.aacPut({ file: 'one.mkv', blob: seg.blob, at: Date.now() });
});
const playFile = (page) => page.evaluate(async () => { view.fullPlayer = true; await player.playAac('one.mkv'); render(); });
const noSpectrum = (page) => page.getByText('No spectrum for this file in this browser');

check('a file’s copy that gets its sound late is heard, and the notice never shows before or after', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a');
	await keepFile(page);
	/* a copy with no track yet */
	await page.evaluate(() => { HTMLMediaElement.prototype.captureStream = function () { return (window.copyStream = new MediaStream()); }; });
	await playFile(page);
	await page.locator('canvas.pl-spectrum').waitFor();
	assert.equal(await page.evaluate(() => player.heardEl), null);
	assert.equal(await noSpectrum(page).count(), 0);
	await page.evaluate(() => {
		const track = audio.ctx.createMediaStreamDestination().stream.getAudioTracks()[0];
		copyStream.addTrack(track);
		copyStream.dispatchEvent(new MediaStreamTrackEvent('addtrack', { track }));
	});
	assert.equal(await page.evaluate(() => player.heardEl), true);
	assert.equal(await noSpectrum(page).count(), 0);
});

check('no copy at all is said once that is known, and not carried to the next file as it starts', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a');
	await keepFile(page);
	await page.evaluate(() => { window.real = HTMLMediaElement.prototype.captureStream; delete HTMLMediaElement.prototype.captureStream; });
	await playFile(page);
	await noSpectrum(page).waitFor();
	/* the next one is held while it starts */
	await page.evaluate(() => {
		HTMLMediaElement.prototype.captureStream = window.real;
		const play = HTMLMediaElement.prototype.play;
		window.gate = new Promise((res) => { window.go = res; });
		HTMLMediaElement.prototype.play = function () { return window.gate.then(() => play.call(this)); };
		window.started = player.playAac('one.mkv');
	});
	await until(() => page.evaluate(() => !!player.el), Boolean, 'the file is starting');
	await page.evaluate(() => { view.fullPlayer = true; render(); });
	assert.equal(await noSpectrum(page).count(), 0);
	await page.evaluate(async () => { go(); await started; });
	assert.equal(await noSpectrum(page).count(), 0);
});

check('a clip’s size is found without setting up the live sound, and is what Share makes', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a');
	const got = await page.evaluate(async () => {
		const r = recordings.find((x) => x.file === 'session-a'), c = r.clips[0], el = soundPlace(h('div'), r, c);
		while (!el.firstChild) await new Promise((res) => requestAnimationFrame(res));
		const made = !!audio.ctx, said = el.firstChild.textContent;
		return { made, said, real: 'Sound · ' + mb((await clipWav(r, c)).blob.size) + ' when shared', bytes: [soundSizes.values().next().value, (await clipWav(r, c)).blob.size] };
	});
	assert.equal(got.made, false, 'no audio was set up');
	assert.equal(got.said, got.real);
	assert.equal(got.bytes[0], got.bytes[1]);
});

check('a size that can’t be looked up leaves a quiet line and no error', { recordings: short(), pc: video }, async (page) => {
	await connected(page);
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).waitFor();
	await page.evaluate(() => { idb.forFile = () => Promise.reject(new Error('closed')); });
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	await page.locator('.ci-files').getByText('Sound · size not known').waitFor();
});

check('the sound is analysed at most 30 times a second, and not at all with the player small', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a');
	await playWelcome(page);
	await until(async () => { await page.clock.runFor(100); return loudest(page); }, (v) => v > -20, 'the sine');
	await page.evaluate(() => { window.looks = 0; const add = Spectrum.addPower; Spectrum.addPower = function (...a) { looks++; return add.apply(this, a); }; });
	await page.clock.runFor(2000);
	/* two sides each time */
	const looks = await page.evaluate(() => looks / 2);
	assert.ok(looks >= 40 && looks <= 61, looks + ' in 2 s');
	await page.getByRole('button', { name: 'Mini player' }).click();
	await page.clock.runFor(100);
	await page.evaluate(() => { window.looks = 0; });
	await page.clock.runFor(1000);
	assert.equal(await page.evaluate(() => looks), 0);
});

/* ---------------- the spectrum in full screen ---------------- */

const pair = () => [session('a', dec(26, 10, 0), 1, [['one.mkv', 0, 1]], [['c1', 0, 0.25, 'Welcome'], ['c2', 0.3, 0.45, 'Sermon']])];
const denied = (pc) => { pc.answer = 'denied'; };
const rtaKey = (page, name) => page.locator('.pl-rta').getByRole('button', { name, exact: true });
const focused = (page) => page.evaluate(() => document.activeElement.getAttribute('aria-label'));
async function playLoud(page, size) {
	await keepSound(page, 'session-a', { seconds: 60 });
	await playWelcome(page);
	/* sized once it plays: a very short window's list is hard to tap */
	if (size) await page.setViewportSize(size);
	await until(async () => { await page.clock.runFor(100); return loudest(page); }, (v) => v > -20, 'the sine');
}
async function fullSpectrum(page) {
	await page.locator('.pl-spec-full').click();
	await page.locator('.pl-rta').waitFor();
	await page.clock.runFor(500);
}
/** Where things are in the full screen: boxes on the page, and what the picture was told. */
const rtaShape = (page) => page.evaluate(() => {
	const box = (q) => { const e = document.querySelector(q); if (!e) return null; const r = e.getBoundingClientRect(); return { x: r.x, y: r.y, w: r.width, h: r.height, right: r.right, bottom: r.bottom }; };
	const keys = [...document.querySelectorAll('.pl-rta-panel button')].map((e) => { const r = e.getBoundingClientRect(); return { x: r.x, w: r.width, h: r.height, right: r.right }; });
	const c = Spectrum.canvas, panel = document.querySelector('.pl-rta-panel');
	return { layer: box('.pl-rta'), canvas: box('.pl-rta canvas'), pixels: [c.width, c.height], dpr: devicePixelRatio, head: box('.pl-rta-head'), exit: box('.pl-rta-exit'), panel: box('.pl-rta-panel'), wave: box('.pl-rta .pl-seek'), hide: box('.pl-rta-hide'), show: box('.pl-rta-show:not([hidden])'), card: box('.pl-rta .pl-next:not([hidden])'), keys,
		two: panel.classList.contains('two'), radius: getComputedStyle(panel).borderRadius, ground: getComputedStyle(panel).backgroundColor, area: Spectrum.area, marks: Spectrum.levelMarks(Spectrum.area).map((m) => m.db), levels: Spectrum.levels.length, window: [innerWidth, innerHeight], native: !!document.fullscreenElement };
});

check('the spectrum’s places with a foot and safe edges given: the pitches above the foot, no level’s number under it', {}, async (page) => {
	const got = await page.evaluate(() => {
		const S = Spectrum, g = document.createElement('canvas').getContext('2d'), safe = { top: 30, right: 40, bottom: 20, left: 25 };
		const shown = (fit) => { const a = S.layout(g, 800, 600, fit); return { a, marks: S.levelMarks(a) }; };
		return { plain: shown(), open: shown({ safe, foot: 112 }), hidden: shown({ safe, foot: 0, cover: [500, 548] }) };
	});
	const { plain, open, hidden } = got, line = plain.a.line;
	assert.equal(plain.a.pitch, 600 - line - 5);
	assert.equal(plain.marks.length, 10);
	assert.equal(open.a.pitch, 600 - 112 - line - 5, 'the pitches stand just above the controls');
	assert.equal(hidden.a.pitch, 600 - 20 - line - 5, 'and go down to the foot, clear of the system bar');
	assert.equal(open.a.bottom, hidden.a.bottom, 'the graph’s scale stays: it runs on behind the controls');
	assert.equal(open.a.bottom, 600 - 20 - line - 9);
	assert.equal(open.a.top, plain.a.top + 30);
	assert.equal(open.a.numbers, plain.a.numbers - 40, 'the levels keep clear of a cut-out');
	assert.ok(open.marks.length < 10 && open.marks.every((m) => m.y + line / 2 <= 600 - 112), JSON.stringify(open.marks));
	assert.ok(hidden.marks.every((m) => m.y + line / 2 <= 500 || m.y - line / 2 >= 548), 'none meets the key that brings them back');
});

check('the Full screen key is at the box’s top left, and a tap elsewhere on the graph does nothing', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page);
	const got = await page.evaluate(() => {
		const b = document.querySelector('.pl-pic').getBoundingClientRect(), k = document.querySelector('.pl-spec-full').getBoundingClientRect();
		return { x: k.x - b.x, y: k.y - b.y, w: k.width, h: k.height, right: k.right - b.x, foot: k.bottom - b.y, numbers: Spectrum.area.numbers, pitch: Spectrum.area.pitch };
	});
	assert.deepEqual([got.x, got.y, got.w, got.h].map(Math.round), [8, 8, 48, 48]);
	assert.ok(got.right < got.numbers && got.foot < got.pitch, 'over no number: ' + JSON.stringify(got));
	await page.locator('.pl-pic').click({ position: { x: 200, y: 100 } });
	assert.equal(await page.locator('.pl-rta').count(), 0);
	assert.equal(await page.evaluate(() => player.paused), false);
});

for (const [width, height] of [[360, 740], [640, 320]]) {
	check('the Next card doesn’t cover the Full screen key at ' + width + ' × ' + height, { recordings: pair(), pc: denied }, async (page) => {
		await playLoud(page, { width, height });
		await page.evaluate(() => player.finish());
		await page.clock.runFor(500);
		const [card, key] = await Promise.all(['.pl-pic .pl-next', '.pl-spec-full'].map((q) => page.locator(q).boundingBox()));
		assert.ok(card.x >= key.x + key.width || card.y >= key.y + key.height, JSON.stringify([card, key]));
	});
}

check('full screen fills the screen, the sound plays on and the graph goes on; Exit, Escape, the browser’s own leaving and Back all come back', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	const before = await page.evaluate(() => ({ el: (window.wasCanvas = Spectrum.canvas, true), at: player.posMs(), pic: document.querySelector('.pl-pic').getBoundingClientRect().toJSON() }));
	await page.locator('.pl-spec-full').click();
	await page.locator('.pl-rta').waitFor();
	await page.clock.runFor(40);
	assert.ok(await loudest(page) > -20, 'the graph didn’t start again from nothing');
	await page.clock.runFor(1000);
	const got = await rtaShape(page);
	assert.ok(got.native, 'the browser’s full screen');
	assert.deepEqual([got.layer.x, got.layer.y, got.layer.w, got.layer.h], [0, 0, ...got.window]);
	assert.deepEqual([got.canvas.w, got.canvas.h], got.window);
	assert.deepEqual(got.pixels, got.window.map((v) => v * got.dpr));
	assert.equal(got.levels, Math.min(2048, Math.round(got.area.right * got.dpr)));
	assert.ok(await page.evaluate(() => Spectrum.canvas === wasCanvas && !player.paused), 'the same picture, still playing');
	assert.ok(await page.evaluate((at) => player.posMs() > at, before.at));
	assert.equal(await page.locator('.pl-rta-title').textContent(), 'Clip 1 – Welcome');
	assert.deepEqual([got.exit.w, got.exit.h], [48, 48]);
	assert.ok(got.head.x <= 12 && got.head.y <= 12 && got.head.right < got.area.numbers);
	assert.equal(await focused(page), 'Pause');

	const back = async (how) => {
		await page.locator('.pl-rta').waitFor({ state: 'detached' });
		await page.clock.runFor(500);
		assert.equal(await page.evaluate(() => !!document.fullscreenElement), false, how);
		assert.equal(await page.locator('dialog.pl-page[open] .pl-pic canvas.pl-spectrum').count(), 1, how);
		assert.deepEqual(await page.evaluate(() => document.querySelector('.pl-pic').getBoundingClientRect().toJSON()), before.pic, how);
		assert.equal(await page.evaluate(() => player.paused), false, how);
		await until(() => page.evaluate(() => !history.state.rta), Boolean, how + ': its step in the history is gone');
		assert.equal(await page.evaluate(() => [...document.querySelector('dialog.pl-page').children].some((x) => x.inert)), false, how);
	};
	await rtaKey(page, 'Exit full screen').click();
	await back('Exit');
	assert.equal(await focused(page), 'Full screen');
	await fullSpectrum(page);
	await page.keyboard.press('Escape');
	await back('Escape');
	await fullSpectrum(page);
	await page.evaluate(() => document.exitFullscreen());
	await back('the browser’s own leaving');
	await fullSpectrum(page);
	await page.goBack();
	await back('Back');
});

check('the panel: one row from 700 wide, 12 from the edges, about 80 high, see-through', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	await fullSpectrum(page);
	const got = await rtaShape(page), { panel, wave, area } = got;
	assert.deepEqual([got.two, panel.x, 1280 - panel.right, 720 - panel.bottom, panel.h, wave.h], [false, 12, 12, 12, 80, 48]);
	assert.equal(got.radius, '24px');
	assert.equal(got.ground, 'rgba(40, 42, 47, 0.4)');
	assert.ok(wave.w > 600, 'the waveform takes the room left: ' + wave.w);
	assert.deepEqual(await page.locator('.pl-rta-panel button').evaluateAll((all) => all.map((x) => x.getAttribute('aria-label'))), ['Previous clip', 'Back 5 seconds', 'Pause', 'Forward 5 seconds', 'Next clip', 'Hide the controls']);
	/* the pitches just above it, no level's number under it, and the graph behind it to the foot */
	assert.ok(area.pitch + area.line <= panel.y && area.pitch + area.line > panel.y - 12, 'pitches at ' + area.pitch);
	assert.ok(area.bottom > panel.y && got.marks.every((db) => area.top + (-db / 90) * (area.bottom - area.top) + area.line / 2 <= panel.y), JSON.stringify(got.marks));
	await page.emulateMedia({ reducedMotion: 'reduce', contrast: null });
	const solid = await page.evaluate(() => [...document.styleSheets[0].cssRules].some((r) => r.media && /reduced-transparency/.test(r.media.mediaText) && /--pl-rta-see: var\(--surface\)/.test(r.cssText)));
	assert.ok(solid, 'solid where less transparency is asked for');
});

for (const [width, height, text] of [[320, 640, 4], [390, 844, 2], [640, 320, 2], [640, 320, 4], [700, 500, 4], [760, 420, 'twice'], [1280, 720, 'twice']]) {
	check('no key is cut and the waveform keeps 120 at ' + width + ' × ' + height + ', text ' + text, { recordings: pair(), pc: denied }, async (page) => {
		await page.evaluate((text) => { if (text === 'twice') document.documentElement.style.fontSize = '200%'; else { settings.textSize = text; applyTextSize(); } }, text);
		await playLoud(page, { width, height });
		await fullSpectrum(page);
		const got = await rtaShape(page);
		assert.ok(got.wave.w >= 120, 'waveform ' + got.wave.w);
		if (width < 700) assert.ok(got.two, 'two rows');
		assert.equal(got.keys.length, 6);
		for (const k of got.keys) assert.ok(k.w >= 48 && k.h >= 48 && k.x >= got.panel.x && k.right <= got.panel.right, JSON.stringify([k, got.panel]));
		assert.ok(got.panel.y > got.head.bottom, 'clear of the top keys');
		await page.evaluate(() => player.finish());
		await page.clock.runFor(500);
		const then = await rtaShape(page);
		assert.ok(then.card.y >= then.head.bottom && then.card.bottom <= then.panel.y && then.card.w <= 520 && then.card.right <= then.area.numbers, JSON.stringify([then.card, then.head, then.panel]));
	});
}

check('the controls slide away to the right and come back; focus goes to the key in their place, and it is remembered', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	await fullSpectrum(page);
	const open = await rtaShape(page);
	await rtaKey(page, 'Hide the controls').click();
	await page.clock.runFor(500);
	assert.equal(await focused(page), 'Show the controls');
	assert.equal(await page.locator('.pl-rta-panel').isVisible(), false);
	const got = await rtaShape(page);
	assert.ok(got.panel.x >= 1280, 'gone to the right');
	assert.deepEqual([got.show.w, got.show.h, 1280 - got.show.right, got.show.y], [48, 48, 12, open.hide.y]);
	assert.equal(got.area.pitch, 720 - got.area.line - 5, 'the pitches are at the foot');
	assert.ok(got.marks.every((db) => { const y = got.area.top + (-db / 90) * (got.area.bottom - got.area.top); return y + got.area.line / 2 <= got.show.y || y - got.area.line / 2 >= got.show.bottom; }), 'no number under the key');
	/* it never comes or goes by itself */
	await page.clock.runFor(20000);
	assert.equal(await page.locator('.pl-rta-show').isVisible(), true);
	assert.equal(await page.evaluate(() => JSON.parse(localStorage.getItem('obsdirector.settings')).spectrumPanelHidden), true);
	await page.keyboard.press('Escape');
	await fullSpectrum(page);
	assert.equal(await page.locator('.pl-rta-panel').isVisible(), false, 'as it was left');
	await rtaKey(page, 'Show the controls').click();
	await page.clock.runFor(500);
	assert.equal(await focused(page), 'Hide the controls');
	assert.deepEqual((await rtaShape(page)).panel, open.panel);
	/* 250 ms on the usual easing; none with reduced motion */
	const slide = () => page.evaluate(() => { const c = getComputedStyle(document.querySelector('.pl-rta-panel')); return c.transitionDuration + ' ' + c.transitionTimingFunction; });
	assert.match(await slide(), /^0s/);
	await page.emulateMedia({ reducedMotion: 'no-preference' });
	assert.equal(await slide(), '0.25s cubic-bezier(0.2, 0, 0, 1)');
	await rtaKey(page, 'Hide the controls').click();
	assert.equal(await focused(page), 'Show the controls');
	await page.clock.runFor(100);
	const mid = (await rtaShape(page)).area.pitch;
	assert.ok(mid > open.area.pitch && mid < got.area.pitch, 'the numbers glide: ' + mid);
	await page.clock.runFor(500);
	await rtaKey(page, 'Show the controls').click();
	assert.equal(await focused(page), 'Hide the controls');
});

check('a rebuild of the page ends neither the full screen, a drag on the waveform nor the focus; Space plays and pauses', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	await fullSpectrum(page);
	await page.keyboard.press('ArrowRight');
	const wave = await page.locator('.pl-rta .pl-seek').boundingBox(), y = wave.y + wave.height / 2;
	await page.mouse.move(wave.x + 20, y);
	await page.mouse.down();
	await page.mouse.move(wave.x + wave.width / 2, y, { steps: 4 });
	const kept = await page.evaluateHandle(() => [document.querySelector('.pl-rta'), document.querySelector('.pl-rta .pl-seek')]);
	/* something the page under it shows has changed */
	await page.evaluate(() => { settings.duckPct = 90; render(); });
	await page.clock.runFor(100);
	assert.ok(await page.evaluate(([el, seek]) => el === document.fullscreenElement && seek === document.querySelector('.pl-rta .pl-seek'), kept));
	await page.mouse.move(wave.x + wave.width * 0.8, y, { steps: 4 });
	await page.mouse.up();
	await until(() => page.evaluate(() => player.posMs() - player.fromMs), (ms) => ms > 11000 && ms < 13500, 'sought to 80% of 15 s');
	await rtaKey(page, 'Back 5 seconds').focus();
	await page.evaluate(() => { settings.duckPct = 100; render(); });
	await page.clock.runFor(100);
	assert.equal(await focused(page), 'Back 5 seconds');
	await page.locator('.pl-rta').focus();
	await page.keyboard.press(' ');
	assert.equal(await page.evaluate(() => player.paused), true);
	await page.keyboard.press(' ');
	assert.equal(await page.evaluate(() => player.paused), false);
});

check('the next and previous clip stay in full screen; the Next card comes at the end; stopping leaves it', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	await fullSpectrum(page);
	const el = await page.evaluateHandle(() => document.querySelector('.pl-rta'));
	const title = (name) => until(async () => { await page.clock.runFor(200); return page.locator('.pl-rta-title').textContent(); }, (t) => t === name, name);
	await rtaKey(page, 'Next clip').click();
	await title('Clip 2 – Sermon');
	assert.ok(await page.evaluate((el) => el === document.fullscreenElement && !player.paused, el));
	await rtaKey(page, 'Previous clip').click();
	await title('Clip 1 – Welcome');
	await page.evaluate(() => player.finish());
	await page.clock.runFor(500);
	const got = await rtaShape(page);
	assert.ok(got.card.w <= 520 && got.card.bottom <= got.panel.y, JSON.stringify(got.card));
	await page.locator('.pl-rta .pl-next').click();
	await title('Clip 2 – Sermon');
	assert.ok(await page.evaluate((el) => el === document.fullscreenElement, el));
	await page.evaluate(() => plStop());
	await page.locator('.pl-rta').waitFor({ state: 'detached' });
	assert.equal(await page.evaluate(() => !!document.fullscreenElement), false);
});

check('switching to the video leaves full screen', { recordings: short(), pc: (pc) => { video(pc); pc.on['video.fetch'] = () => ({ state: 'ready', token: 't' }); } }, async (page) => {
	await connected(page);
	await playLoud(page);
	await fullSpectrum(page);
	await page.evaluate(() => { const r = recordings.find((x) => x.file === 'session-a'); plOpen(r, r.clips[0], true); });
	await page.locator('.pl-pic.video').waitFor();
	await page.clock.runFor(500);
	assert.equal(await page.locator('.pl-rta').count(), 0);
	assert.equal(await page.evaluate(() => !!document.fullscreenElement), false);
});

check('where a part of a page can’t go full screen, the graph fills the window, upright stays upright, and Exit works the same', { recordings: pair(), pc: denied }, async (page) => {
	await page.evaluate(() => { delete Element.prototype.requestFullscreen; delete Element.prototype.webkitRequestFullscreen; Element.prototype.requestFullscreen = undefined; Element.prototype.webkitRequestFullscreen = undefined; });
	await playLoud(page, { width: 390, height: 844 });
	await fullSpectrum(page);
	const got = await rtaShape(page);
	assert.equal(got.native, false);
	assert.deepEqual([got.layer.x, got.layer.y, got.layer.w, got.layer.h], [0, 0, 390, 844]);
	assert.ok(got.two && got.wave.bottom <= got.hide.y, 'the waveform over the keys');
	assert.ok(await page.evaluate(() => [[5, 5], [385, 300], [200, 840]].every(([x, y]) => document.querySelector('.pl-rta').contains(document.elementFromPoint(x, y)))), 'above everything');
	await rtaKey(page, 'Exit full screen').click();
	await page.locator('.pl-rta').waitFor({ state: 'detached' });
	assert.equal(await page.locator('.pl-pic canvas.pl-spectrum').count(), 1);
});

check('a file with no spectrum says so in full screen too', { recordings: short(), pc: denied }, async (page) => {
	await keepSound(page, 'session-a');
	await keepFile(page);
	await page.evaluate(() => { delete HTMLMediaElement.prototype.captureStream; });
	await playFile(page);
	await noSpectrum(page).waitFor();
	await fullSpectrum(page);
	assert.equal(await page.locator('.pl-rta').getByText('No spectrum for this file in this browser').isVisible(), true);
	await rtaKey(page, 'Exit full screen').click();
	await page.locator('.pl-rta').waitFor({ state: 'detached' });
});

check('the grounds are plainly see-through, and words, icons and bars read over the loudest curve', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	await fullSpectrum(page);
	/* the loudest there can be, 0 dB at every pitch: the fill is under all of the panel */
	await page.evaluate(() => { Spectrum.columns = (power, rate, out) => out.fill(0); });
	await page.clock.runFor(200);
	const got = await page.evaluate(() => {
		const css = (q) => getComputedStyle(document.querySelector(q));
		return { grounds: ['.pl-rta-panel', '.pl-rta-head'].map((q) => css(q).backgroundColor), well: css('.pl-rta .pl-seek').backgroundColor,
			edges: ['.pl-rta-title', '.pl-rta-time'].map((q) => css(q).textShadow).concat(['.pl-rta-exit > span', '.pl-rta .pl-five > span', '.pl-rta-hide > span', '.pl-rta .pl-seek-canvas'].map((q) => css(q).filter)) };
	});
	assert.deepEqual(got.grounds, ['rgba(40, 42, 47, 0.4)', 'rgba(40, 42, 47, 0.4)']);
	assert.equal(got.well, 'rgba(0, 0, 0, 0)', 'no darker box behind the waveform');
	for (const e of got.edges) assert.match(e, /rgba\(0, 0, 0, 0\.9\)/);
	/* the ground as it is drawn, with what stands on it taken away: its lightest pixel behind the panel and behind the name */
	const boxes = await page.evaluate(() => {
		const out = ['.pl-rta-panel', '.pl-rta-head'].map((q) => { const r = document.querySelector(q).getBoundingClientRect(); return { x: r.x + 20, y: r.y + 14, width: r.width - 40, height: r.height - 28 }; });
		for (const x of document.querySelectorAll('.pl-rta-panel > *, .pl-rta-head > *')) x.style.visibility = 'hidden';
		return out;
	});
	const shots = [];
	for (const clip of boxes) shots.push((await page.screenshot({ clip })).toString('base64'));
	const ratios = await page.evaluate(async (shots) => {
		const light = (c) => [0, 1, 2].reduce((sum, i) => { const v = c[i] / 255; return sum + [0.2126, 0.7152, 0.0722][i] * (v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4); }, 0);
		const hex = (c) => c.slice(1).match(/../g).map((x) => parseInt(x, 16));
		let ground = 0;
		for (const data of shots) {
			const img = new Image();
			img.src = 'data:image/png;base64,' + data;
			await img.decode();
			const c = Object.assign(document.createElement('canvas'), { width: img.width, height: img.height }), g = c.getContext('2d');
			g.drawImage(img, 0, 0);
			const p = g.getImageData(0, 0, c.width, c.height).data;
			for (let i = 0; i < p.length; i += 4) ground = Math.max(ground, light([p[i], p[i + 1], p[i + 2]]));
		}
		const over = (colour) => Math.round(((light(hex(colour)) + 0.05) / (ground + 0.05)) * 10) / 10;
		return { white: over('#ffffff'), played: over(tokenColour('--blue-ink')), toCome: over(tokenColour('--pl-rta-unlit')) };
	}, shots);
	assert.ok(ratios.white >= 4.5 && ratios.played >= 3 && ratios.toCome >= 3, JSON.stringify(ratios));
	console.log('contrast over the loudest curve: ' + JSON.stringify(ratios));
});

check('the graph’s ground is the page’s own, the box and the see-through grounds edged with the line colour', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	const bg = (q) => page.evaluate((q) => getComputedStyle(document.querySelector(q)).backgroundColor, q);
	assert.equal(await bg('.pl-pic.sound'), await bg('dialog.pl-page'));
	assert.equal(await page.evaluate(() => { const c = getComputedStyle(document.querySelector('.pl-pic'), '::after'); return c.borderTopWidth + ' ' + c.borderTopColor; }), '1px rgb(68, 71, 78)');
	const contrast = await page.evaluate(() => {
		const light = (c) => c.slice(1).match(/../g).map((x) => parseInt(x, 16) / 255).reduce((sum, v, i) => sum + [0.2126, 0.7152, 0.0722][i] * (v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4), 0);
		return (light(tokenColour('--muted')) + 0.05) / (light(tokenColour('--ground')) + 0.05);
	});
	assert.ok(contrast >= 4.5, 'numbers ' + contrast);
	await fullSpectrum(page);
	assert.equal(await bg('.pl-rta'), await bg('dialog.pl-page'));
	const edge = (q) => page.evaluate((q) => { const c = getComputedStyle(document.querySelector(q)); return c.borderTopWidth + ' ' + c.borderTopColor; }, q);
	for (const q of ['.pl-rta-panel', '.pl-rta-head', '.pl-rta-show']) assert.equal(await edge(q), '1px rgb(68, 71, 78)', q);
});

check('the part of the waveform played is light blue, the part to come clearly fainter', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	await fullSpectrum(page);
	await page.evaluate(() => { player.pause(); player.seek(player.fromMs + 7500); });
	await page.clock.runFor(500);
	/* the colours of the bars' solid pixels, a way in from each end */
	const got = await until(() => page.evaluate(() => {
		const c = document.querySelector('.pl-rta .pl-seek-canvas'), g = c.getContext('2d');
		return [0.25, 0.75].map((at) => {
			const p = g.getImageData(Math.round(c.width * at), Math.round(c.height * 0.7), 40, 1).data, seen = new Set();
			for (let i = 0; i < p.length; i += 4) if (p[i + 3] === 255) seen.add('#' + [p[i], p[i + 1], p[i + 2]].map((v) => v.toString(16).padStart(2, '0')).join(''));
			return [...seen];
		});
	}), (x) => x[0].length && x[1].length, 'bars');
	assert.deepEqual(got, [['#a6c8ff'], ['#999ba3']]);
});

/* ---------------- where Edit audio's playhead starts ---------------- */

const two = () => [session('a', dec(26, 10, 0), 1, [['one.mkv', 0, 1]], [['c1', 0, 0.25, 'Welcome'], ['c2', 0.3, 0.45, 'Sermon']])];
const editorNow = (page) => page.evaluate(() => ({ head: view.edit.head, from: view.edit.from, to: view.edit.to, start: view.edit.start, end: view.edit.end }));
/** The three ways into Edit audio; each leaves the clip playing as it was. */
const ways = {
	'the full player': async (page) => { await page.locator('.pl-tool', { hasText: 'Edit audio' }).click(); },
	'Clip info, with the mini player': async (page) => {
		await page.getByRole('button', { name: 'Mini player' }).click();
		/* its Clip info page is what the player was opened from */
		await page.locator('dialog.ci-page').getByRole('button', { name: 'Edit audio' }).click();
	},
	'a row’s menu': async (page) => {
		await page.getByRole('button', { name: 'Mini player' }).click();
		if (await page.locator('dialog.ci-page').count()) await page.locator('dialog.ci-page').getByRole('button', { name: 'Back' }).click();
		await page.locator('[data-key="more:c1"]').click();
		await page.locator('dialog.sp-menu').getByRole('button', { name: 'Edit audio' }).click();
	},
};
async function playingAt(page, seconds, paused) {
	await keepSound(page, 'session-a', { seconds: 60 });
	await playWelcome(page);
	await page.evaluate(([ms, paused]) => { player.seek(ms); if (paused) player.pause(); }, [seconds * 1000, paused]);
}

for (const [way, open] of Object.entries(ways)) for (const paused of [false, true]) {
	check('Edit audio from ' + way + ' starts where the sound was, ' + (paused ? 'paused' : 'playing'), { recordings: two(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
		await playingAt(page, 6, paused);
		await open(page);
		await page.getByRole('button', { name: 'Save as copy' }).waitFor();
		const got = await editorNow(page);
		assert.ok(paused ? Math.abs(got.head - 6000) <= 100 : got.head >= 6000 && got.head < 12000, 'head ' + got.head);
		/* the view is still the whole clip */
		assert.ok(got.from <= got.start && got.to >= got.end);
	});
}

check('Edit audio after the clip has played to its end starts at its start', { recordings: two(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await playingAt(page, 6, false);
	await page.evaluate(() => player.finish());
	await ways['the full player'](page);
	await page.getByRole('button', { name: 'Save as copy' }).waitFor();
	assert.equal((await editorNow(page)).head, 0);
});

check('Edit audio of another clip than the one playing starts at its start', { recordings: two(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await playingAt(page, 6, false);
	await page.getByRole('button', { name: 'Mini player' }).click();
	if (await page.locator('dialog.ci-page').count()) await page.locator('dialog.ci-page').getByRole('button', { name: 'Back' }).click();
	await page.locator('[data-key="more:c2"]').click();
	await page.locator('dialog.sp-menu').getByRole('button', { name: 'Edit audio' }).click();
	await page.getByRole('button', { name: 'Save as copy' }).waitFor();
	const got = await editorNow(page);
	assert.equal(got.head, got.start);
});

/* the clip is 0:00 to 0:15 now; the video was made from 0:02 to 0:12 with 0:05 to 0:07 cut out and 1 s extra at each end,
   so 6 s into it is 9 s into the recording */
const videoCases = [
	['by the parts it was made with, though the clip has changed since', { from: 2000, to: 12000, skips: [[5000, 7000]], margin: 1 }, 6, 9000],
	['taken as the clip stands when the PC doesn’t say its parts', {}, 6, 6000],
	['at the start once it has played to the end', { from: 2000, to: 12000, margin: 1 }, 'end', 0],
];
for (const [name, parts, at, want] of videoCases) {
	check('Edit audio from the video starts at the same moment of the sound, ' + name, { recordings: two(), pc: (pc) => {
		pc.jobs = [Object.assign({ id: 'j', file: 'one.mkv', clipId: 'c1', n: 1, title: 'Welcome', state: 'done', created: 1 }, parts)];
		pc.on['video.fetch'] = () => ({ state: 'ready', token: 't' });
	} }, async (page) => {
		await connected(page);
		await tab(page, 'Recordings');
		await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
		await page.getByRole('dialog').getByRole('button', { name: 'Play video' }).click();
		await page.locator('.pl-pic.video').waitFor();
		/* the stand-in sends no picture: where the video stands is set here */
		await page.evaluate((at) => {
			const v = watching.v;
			Object.defineProperty(v, 'currentTime', { configurable: true, get: () => (at === 'end' ? 12 : at), set: () => {} });
			if (at === 'end') Object.defineProperty(v, 'ended', { configurable: true, get: () => true });
		}, at);
		await ways['the full player'](page);
		await page.getByRole('button', { name: 'Save as copy' }).waitFor();
		assert.equal((await editorNow(page)).head, want);
	});
}

/* ================= Clip Studio: a clip's projects ================= */

const studio = (page) => page.locator('dialog.studio');
const list = (page) => page.locator('dialog.cs-projects');
const rowsOf = (page) => list(page).locator('.pj-row');
/** Each row as it is read out, without the time of day. */
const rowNames = (page) => page.locator('dialog.cs-projects .pj-open').evaluateAll((all) => all.map((b) => b.getAttribute('aria-label').replace(/ at \d\d:\d\d/, '')));
/** Send to Clip Studio from the Welcome clip's page (which stays open under it): the list of its projects. */
async function openList(page) {
	if (!await page.locator('dialog.ci-page').count()) { await tab(page, 'Recordings'); await page.getByRole('button', { name: /^Clip info: Welcome/ }).click(); }
	await page.locator('dialog.ci-page').getByRole('button', { name: /^Send to Clip Studio/ }).click();
	await list(page).locator('.pj-h').waitFor();
}
async function openRow(page, name) {
	await list(page).locator('.pj-open', { hasText: name }).click();
	await studio(page).waitFor();
}
/** New project; [kind] chooses where the clip has both ('sound' or 'video'). */
async function newProject(page, kind) {
	await list(page).getByRole('button', { name: 'New project' }).click();
	if (kind) await list(page).getByRole('button', { name: kind === 'video' ? /^With the video/ : /^With the sound/ }).click();
	await studio(page).waitFor();
}
/** Leaves the editor by [how] and waits for the list to be read again. */
async function leaveToList(page, how) {
	const before = await list(page).getAttribute('data-read');
	await how();
	await studio(page).waitFor({ state: 'detached' });
	await until(() => list(page).getAttribute('data-read'), (now) => now !== before, 'the list read again');
}
const backToList = (page) => leaveToList(page, () => studio(page).getByRole('button', { name: 'Close the project' }).click());
const closeList = async (page) => { await list(page).getByRole('button', { name: 'Close Clip Studio' }).click(); await list(page).waitFor({ state: 'detached' }); };
async function addWords(page, text) {
	await studio(page).getByRole('tab', { name: 'Words' }).click();
	await studio(page).getByRole('button', { name: 'Text', exact: true }).click();
	await studio(page).getByRole('textbox', { name: 'Words' }).fill(text);
	await studio(page).getByRole('button', { name: 'Add', exact: true }).click();
}
const wordsIn = (page) => page.evaluate(() => document.querySelector('dialog.studio').studio.p.words.map((w) => w.text));
const storedKeys = (page) => page.evaluate(async () => (await Projects.all()).map((x) => x.job).sort());
const withVideo = (pc) => { video(pc); pc.on['video.fetch'] = () => ({ state: 'ready', token: 't' }); };
const csCheck = (name, pc, body) => check('Clip Studio: ' + name, { recordings: two(), pc }, async (page, thePc) => {
	await connected(page);
	await keepSound(page, 'session-a', { seconds: 60 });
	await body(page, thePc);
});
const sound = () => {};

csCheck('words added and left without exporting are there when it is opened again', sound, async (page) => {
	await openList(page);
	await newProject(page);
	await addWords(page, 'My words');
	await backToList(page);
	await closeList(page);
	await openList(page);
	assert.deepEqual(await rowNames(page), ['Project 1, sound, 15 seconds, changed today, not exported yet']);
	await openRow(page, 'Project 1');
	assert.deepEqual(await wordsIn(page), ['Welcome', 'My words']);
});

csCheck('words are there when the clip’s video has come in between', withVideo, async (page) => {
	const jobs = await page.evaluate(() => { const j = booth.jobs; booth.jobs = []; return j; });
	await openList(page);
	await newProject(page);
	await addWords(page, 'My words');
	await backToList(page);
	await closeList(page);
	await page.evaluate((j) => { booth.jobs = j; render(); }, jobs);
	await openList(page);
	assert.equal(await rowsOf(page).count(), 1);
	await openRow(page, 'Project 1');
	assert.deepEqual(await wordsIn(page), ['Welcome', 'My words']);
});

/* as the released version (0.40) writes them: two records a clip at most, no name, no time of making */
const released = (extra) => Object.assign({ kind: 'sound', clipStart: 0, clipEnd: 15000, clipSkips: [], parts: [{ path: '', fromMs: 0, toMs: 15000, fileMs: 0 }],
	words: [{ id: 'n', kind: 'text', text: 'Welcome', line2: '', look: 'plain', fromMs: 0, toMs: 4000, x: -1, y: 0.86, scale: 1 }],
	shots: [], photos: [], music: null, shape: 'tall', fill: true, zoom: true, between: 'dissolve', soundVolume: 1, cover: '',
	layers: ['WORDS', 'PHOTOS', 'VIDEO', 'VIDEO_SOUND', 'MUSIC'].map((kind, i) => ({ id: i + 1, kind })), fileName: 'Welcome 26 Dec', small: false, playheadMs: 0, dirty: false, updatedAt: dec(26, 11, 0) }, extra);
const releasedVideo = (extra) => released(Object.assign({ kind: 'video', parts: [], words: [], shape: null }, extra));
const mine = { id: 'm', text: 'My words', line2: '', x: -1, y: -1, scale: 1, kind: 'text', look: 'plain', fromMs: 0, toMs: 4000 };
const keepRecords = (page, records) => page.evaluate(async (records) => {
	const db = await idb.open();
	await new Promise((res) => { const tx = db.transaction('studio', 'readwrite'); for (const [job, p] of records) tx.objectStore('studio').put({ job, v: 2, at: p.updatedAt, p: Object.assign({ key: job }, p) }); tx.oncomplete = res; });
}, records);
const worked = () => [['session-a|c1', released({ words: [...released().words, mine], dirty: true })]];

csCheck('what the released version kept is all listed, with its work; one never changed isn’t, and stays', withVideo, async (page) => {
	await keepRecords(page, [
		['session-a|c1', released({ words: [...released().words, mine], dirty: true, updatedAt: dec(26, 11, 0) })],
		/* the empty video project it opened once the video had come: never changed */
		['one.mkv|c1', releasedVideo({ updatedAt: dec(27, 9, 0) })],
	]);
	await openList(page);
	assert.deepEqual(await rowNames(page), ['Project 1, sound, 15 seconds, changed on 26 December 2026, not exported yet']);
	assert.deepEqual(await storedKeys(page), ['one.mkv|c1', 'session-a|c1'], 'nothing deleted');
	await openRow(page, 'Project 1');
	assert.deepEqual(await wordsIn(page), ['Welcome', 'My words']);
});

csCheck('old records of both kinds are named by their age, exported and trimmed ones too', withVideo, async (page) => {
	await keepRecords(page, [
		['one.mkv|c1', releasedVideo({ parts: [{ path: 'v', fromMs: 3000, toMs: 15000, fileMs: 3000 }], updatedAt: dec(27, 9, 0) })],
		['session-a|c1', released({ shape: 'square', updatedAt: dec(26, 11, 0) })],
	]);
	await openList(page);
	assert.deepEqual(await rowNames(page), ['Project 2, video, 12 seconds, changed yesterday', 'Project 1, sound, 15 seconds, changed on 26 December 2026']);
	/* opened and left, the name and the work stay */
	await openRow(page, 'Project 1');
	await backToList(page);
	assert.equal((await rowNames(page)).length, 2);
	assert.equal(await page.evaluate(async () => (await Projects.load('session-a|c1')).shape), 'square');
});

csCheck('what the older video studio kept is a project too', withVideo, async (page) => {
	await page.evaluate(() => VS.keep('j', { words: [{ id: 'w', kind: 'text', text: 'Long ago', from: 0, to: 4000 }], photos: [] }));
	await openList(page);
	assert.match((await rowNames(page))[0], /^Project 1, video/);
	await openRow(page, 'Project 1');
	assert.equal(await page.evaluate(() => document.querySelector('dialog.studio').studio.p.key), 'one.mkv|c1');
});

csCheck('several projects each keep their own work, the one worked on last first', sound, async (page) => {
	await openList(page);
	await list(page).getByText('No projects yet', { exact: true }).waitFor();
	await list(page).getByText('Start one with this clip. It saves by itself as you work.').waitFor();
	for (const words of ['First', 'Second']) { await newProject(page); await addWords(page, words); await page.clock.runFor(61000); await backToList(page); }
	assert.deepEqual((await rowNames(page)).map((n) => n.split(',')[0]), ['Project 2', 'Project 1']);
	/* left without any change: not kept, and its number is free again */
	await newProject(page);
	await backToList(page);
	assert.equal(await rowsOf(page).count(), 2);
	await openRow(page, 'Project 1');
	assert.deepEqual(await wordsIn(page), ['Welcome', 'First']);
	await addWords(page, 'More');
	await backToList(page);
	assert.deepEqual((await rowNames(page)).map((n) => n.split(',')[0]), ['Project 1', 'Project 2']);
	assert.equal(await page.evaluate(() => document.activeElement.getAttribute('aria-label').split(',')[0]), 'Project 1', 'focus on the row left');
	assert.equal((await storedKeys(page)).length, 2);
	assert.ok((await storedKeys(page)).every((k) => /^session-a\|c1\|.+/.test(k)));
});

csCheck('New project asks video or sound when the clip has both, and both are kept', withVideo, async (page) => {
	await openList(page);
	await list(page).getByRole('button', { name: 'New project' }).click();
	await list(page).getByRole('button', { name: /^With the sound.*Photos, words and music over the sound/ }).click();
	await studio(page).waitFor();
	await addWords(page, 'On the sound');
	await backToList(page);
	await newProject(page, 'video');
	assert.equal(await page.evaluate(() => document.querySelector('dialog.studio').studio.p.kind), 'video');
	await studio(page).getByRole('button', { name: 'More' }).click();
	await studio(page).getByRole('menuitem', { name: 'Rename project' }).click();
	await page.getByRole('textbox', { name: 'Project name' }).fill('For the screen');
	await page.getByRole('button', { name: 'Save', exact: true }).click();
	await studio(page).getByRole('heading', { name: 'For the screen' }).waitFor();
	await backToList(page);
	assert.deepEqual((await rowNames(page)).map((n) => n.split(',').slice(0, 2).join()).sort(), ['For the screen, video', 'Project 1, sound']);
});

csCheck('Rename starts with the name selected, takes 60 characters and no empty one', sound, async (page) => {
	await keepRecords(page, worked());
	await openList(page);
	await list(page).getByRole('button', { name: 'More about Project 1' }).click();
	await page.getByRole('menuitem', { name: 'Rename' }).click();
	const field = page.getByRole('textbox', { name: 'Project name' });
	assert.deepEqual(await field.evaluate((f) => [f.value.slice(f.selectionStart, f.selectionEnd), f.maxLength]), ['Project 1', 60]);
	await field.fill('   ');
	assert.equal(await page.getByRole('button', { name: 'Save', exact: true }).isDisabled(), true);
	await field.fill('Christmas welcome');
	await field.press('Enter');
	await list(page).locator('.pj-words b', { hasText: 'Christmas welcome' }).waitFor();
	/* the next new one still counts from the highest number in use */
	await newProject(page);
	await studio(page).getByRole('heading', { name: 'Project 1' }).waitFor();
});

csCheck('Delete project goes at once with Undo, and for good after that', sound, async (page) => {
	await keepRecords(page, worked());
	const remove = async () => { await list(page).getByRole('button', { name: 'More about Project 1' }).click(); await page.getByRole('menuitem', { name: 'Delete project' }).click(); };
	await openList(page);
	await remove();
	await list(page).getByText('No projects yet', { exact: true }).waitFor();
	await list(page).getByRole('button', { name: 'Undo' }).click();
	await list(page).locator('.pj-row').waitFor();
	await remove();
	await list(page).getByText('No projects yet', { exact: true }).waitFor();
	assert.deepEqual(await storedKeys(page), ['session-a|c1'], 'still kept while Undo is offered');
	await page.clock.runFor(7000);
	await until(() => storedKeys(page), (k) => !k.length, 'deleted');
});

check('Clip Studio: the list opens without the PC, and a video project says why it can’t be opened', { recordings: two(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a', { seconds: 60 });
	await keepRecords(page, [...worked(), ['one.mkv|c1', releasedVideo({ words: [mine], dirty: true })]]);
	await openList(page);
	assert.equal(await rowsOf(page).count(), 2);
	await list(page).locator('.pj-open', { hasText: 'Video' }).click();
	await page.getByText(/Couldn't open the video|Couldn’t open the video/).waitFor();
	assert.equal(await studio(page).count(), 0);
	/* only the sound is possible: a new one starts at once */
	await newProject(page);
});

csCheck('projects of a clip that still exists are never cleared away', sound, async (page) => {
	await keepRecords(page, [...worked(), ['session-a|c1|abc', released({ name: 'Another', createdAt: dec(27, 8, 0), words: [mine], dirty: true })], ['elsewhere.mkv|c2|x', releasedVideo({ words: [mine] })], ['session-a|gone', released({ dirty: true })]]);
	await page.reload();
	await page.getByRole('navigation', { name: 'Main' }).waitFor();
	await until(() => storedKeys(page), (k) => JSON.stringify(k) === JSON.stringify(['elsewhere.mkv|c2|x', 'session-a|c1', 'session-a|c1|abc']), 'only the gone clip’s is cleared');
});

csCheck('Close on the list goes back to where Clip Studio was opened from, the player too', sound, async (page) => {
	await playWelcome(page);
	await page.locator('.pl-tool', { hasText: 'Send to Clip Studio' }).click();
	await list(page).locator('.pj-h').waitFor();
	await newProject(page);
	await backToList(page);
	await closeList(page);
	await page.clock.runFor(1000);
	await page.locator('dialog.pl-page').waitFor();
});

csCheck('Edit audio from a project comes back into it, also one not yet kept', sound, async (page) => {
	await openList(page);
	await newProject(page);
	const key = () => page.evaluate(() => document.querySelector('dialog.studio').studio.p.key);
	const there = async () => { await studio(page).getByRole('tab', { name: 'Sound' }).click(); await studio(page).getByRole('button', { name: /^Edit audio/ }).click(); await page.getByRole('button', { name: 'Save as copy' }).waitFor(); await page.getByRole('button', { name: 'Close the editor' }).click(); await studio(page).waitFor(); };
	const first = await key();
	await there();
	assert.equal(await key(), first);
	assert.deepEqual(await storedKeys(page), []);
	await addWords(page, 'Kept');
	await there();
	assert.equal(await key(), first);
	assert.deepEqual(await wordsIn(page), ['Welcome', 'Kept']);
	await backToList(page);
	assert.equal(await rowsOf(page).count(), 1);
});

csCheck('the list is centred and 720 wide at most, and nothing is cut with large text', sound, async (page) => {
	await keepRecords(page, [['session-a|c1|abc', released({ name: 'A long name for the welcome and the notices at Christmas', createdAt: 1, words: [mine], dirty: true })]]);
	await page.setViewportSize({ width: 1280, height: 800 });
	await openList(page);
	const col = await list(page).locator('.pj-col').boundingBox();
	assert.ok(col.width <= 720 && Math.abs(col.x - (1280 - col.width) / 2) < 2, JSON.stringify(col));
	await page.setViewportSize({ width: 360, height: 740 });
	await page.evaluate(() => { document.documentElement.style.fontSize = '32px'; });
	const got = await list(page).evaluate((d) => ({ wide: d.querySelector('.pj-body').scrollWidth <= d.querySelector('.pj-body').clientWidth, lines: [...d.querySelectorAll('.pj-words small')].every((x) => x.scrollWidth <= x.clientWidth + 1),
		keys: ['.pj-more', '.pj-open', '.pj-foot .btn'].map((q) => d.querySelector(q).getBoundingClientRect()).every((r) => r.width >= 48 && r.height >= 48), row: d.querySelector('.pj-row').offsetHeight >= 72 }));
	assert.deepEqual(got, { wide: true, lines: true, keys: true, row: true });
});

/* ---- coming back where it was left, saving, and every way of leaving ---- */

const inStudio = (page) => page.evaluate(() => { const d = document.querySelector('dialog.studio'), p = d.studio.p, S = d.studio.S; return { words: p.words.map((w) => w.text), t: Math.round(S.t), tab: S.tab, pps: Math.round(S.pps * 100) / 100 }; });
/** What is stored of the clip's one project. */
const stored = (page) => page.evaluate(async () => { const all = await Projects.all(); return all.length ? { words: all[0].p.words.map((w) => w.text), music: all[0].p.music && all[0].p.music.name, at: all[0].p.words.map((w) => w.fromMs) } : null; });
const openNew = async (page) => { await openList(page); await newProject(page); };

csCheck('a project comes back to the words, the playhead, the tab and the zoom; a tab asked for wins', sound, async (page) => {
	await openNew(page);
	await addWords(page, 'Kept words');
	await studio(page).locator('.cs-tl-canvas').press('Shift+ArrowRight');
	await studio(page).getByRole('button', { name: 'Zoom the timeline in' }).click();
	await page.clock.runFor(100);
	const left = await inStudio(page), key = await page.evaluate(() => document.querySelector('dialog.studio').studio.p.key);
	await backToList(page);
	await openRow(page, 'Project 1');
	await page.clock.runFor(100);
	assert.deepEqual(await inStudio(page), left);
	await backToList(page);
	await page.evaluate((key) => { const r = recordings.find((x) => x.file === 'session-a'); return openStudio(r, r.clips[0], 'sound', { key }); }, key);
	assert.equal((await inStudio(page)).tab, 'sound');
});

csCheck('a save that fails is said, and tried again', sound, async (page) => {
	await openNew(page);
	await page.evaluate(() => { const put = IDBObjectStore.prototype.put; window.full = true; IDBObjectStore.prototype.put = function (...a) { if (window.full && this.name === 'studio') throw new DOMException('full', 'QuotaExceededError'); return put.apply(this, a); }; });
	await addWords(page, 'No room');
	await page.getByText('Your work couldn’t be saved. Free up some space, then change something to try again.').first().waitFor();
	await page.evaluate(() => { window.full = false; });
	await backToList(page);
	assert.ok((await stored(page)).words.includes('No room'));
});

csCheck('a song that can’t be played here stays in the project', sound, async (page) => {
	await keepRecords(page, [['session-a|c1', released({ dirty: true, music: { name: 'song.mp3', blob: null, only: false, volume: 0.3, duck: true, fade: true, lengthMs: 30000, startMs: 0 } })]]);
	await page.evaluate(async () => { const p = await Projects.load('session-a|c1'); p.music.blob = new Blob(['not a song'], { type: 'audio/mpeg' }); await Projects.save(p); });
	await openList(page);
	await openRow(page, 'Project 1');
	await page.getByText(/can’t play the song/).first().waitFor();
	await addWords(page, 'More');
	await backToList(page);
	assert.equal((await stored(page)).music, 'song.mp3');
});

const leaves = {
	'Close': backToList,
	/* Back first lets go of what is chosen, then leaves */
	'Back (Escape)': async (page) => { await leaveToList(page, async () => { await page.keyboard.press('Escape'); await page.keyboard.press('Escape'); }); },
	'the page being put away and reloaded at once': async (page) => { await page.reload(); await page.getByRole('navigation', { name: 'Main' }).waitFor(); },
};
for (const [how, leave] of Object.entries(leaves)) {
	csCheck('what was just done is kept, left by ' + how, sound, async (page) => {
		await openNew(page);
		await addWords(page, 'Just done');
		await leave(page);
		await until(() => stored(page), (p) => p && p.words.includes('Just done'), 'kept');
	});
}

/** As when another app comes to the front. */
const hide = (page) => page.evaluate(() => { Object.defineProperty(document, 'hidden', { configurable: true, get: () => true }); document.dispatchEvent(new Event('visibilitychange')); });
const takeAway = (page) => page.evaluate(() => window.dispatchEvent(new PointerEvent('pointercancel', { pointerId: window.pid })));
for (const [how, first, after] of [['still held', null, null], ['taken away by the system just after', null, takeAway], ['taken away by the system just before', takeAway, null]]) {
	csCheck('a drag ' + how + ' when the app is switched is kept', sound, async (page) => {
		await openNew(page);
		await addWords(page, 'Dragged');
		await page.clock.runFor(1000);
		const at = () => page.evaluate(() => document.querySelector('dialog.studio').studio.p.words.find((w) => w.text === 'Dragged').fromMs);
		const before = await at();
		/* the chosen words' block on the timeline, taken by its middle */
		const spot = await page.evaluate(() => { const d = document.querySelector('dialog.studio'), w = d.studio.p.words.find((x) => x.text === 'Dragged'), box = d.querySelector('.cs-tl-box').getBoundingClientRect();
			addEventListener('pointerdown', (e) => { window.pid = e.pointerId; }, { capture: true, once: true });
			return { x: box.x + box.width / 2 - 22 + ((w.fromMs + w.toMs) / 2 - d.studio.S.t) / 1000 * d.studio.S.pps, y: box.y + 26 + 18 }; });
		await page.mouse.move(spot.x, spot.y);
		await page.mouse.down();
		await page.mouse.move(spot.x + 60, spot.y, { steps: 5 });
		const moved = await at();
		assert.notEqual(moved, before, 'the drag took hold');
		if (first) await first(page);
		await hide(page);
		if (after) await after(page);
		await page.clock.runFor(1000);
		assert.equal((await stored(page)).at[1], moved);
	});
}

/* ---- words still being typed, things still being read, a page about to go ---- */

const sheetText = (page) => studio(page).getByRole('textbox', { name: 'Words' });
async function typeWords(page, text) {
	await studio(page).getByRole('tab', { name: 'Words' }).click();
	await studio(page).getByRole('button', { name: 'Text', exact: true }).click();
	await sheetText(page).fill(text);
}
const reopen = async (page) => { await page.reload(); await page.getByRole('navigation', { name: 'Main' }).waitFor(); await openList(page); await openRow(page, 'Project 1'); };
const draftKept = (page) => page.evaluate(async () => { const all = await Projects.all(); const d = all.length && all[0].p.draft; return d ? d.word.text : null; });

csCheck('words being typed are kept, and the sheet comes back with them', sound, async (page) => {
	await openNew(page);
	await typeWords(page, 'Half a sen');
	await sheetText(page).pressSequentially('tence');
	await page.clock.runFor(600);
	await until(() => draftKept(page), (t) => t === 'Half a sentence', 'kept in the project');
	assert.equal(await page.evaluate(() => document.querySelector('dialog.studio').studio.steps()[0]), 0, 'typing makes no Undo step');
	await reopen(page);
	assert.equal(await sheetText(page).inputValue(), 'Half a sentence');
	await studio(page).getByRole('button', { name: 'Add', exact: true }).click();
	assert.deepEqual(await wordsIn(page), ['Welcome', 'Half a sentence']);
	await until(() => draftKept(page), (t) => t === null, 'gone once added');
});

csCheck('words typed just before a reload are there, also a change to words already on', sound, async (page) => {
	await openNew(page);
	await addWords(page, 'First go');
	await studio(page).getByRole('button', { name: 'Edit', exact: true }).click();
	await sheetText(page).fill('Second g');
	await sheetText(page).pressSequentially('o');
	await reopen(page);
	assert.equal(await sheetText(page).inputValue(), 'Second go');
	await studio(page).getByRole('button', { name: 'Done', exact: true }).last().click();
	assert.deepEqual(await wordsIn(page), ['Welcome', 'Second go']);
});

for (const [how, cancel] of [['its ×', (page) => studio(page).locator('.st-sheet').getByRole('button', { name: 'Close' }).click()], ['Back', (page) => page.keyboard.press('Escape')]]) {
	csCheck('words cancelled with ' + how + ' are thrown away', sound, async (page) => {
		await openNew(page);
		await addWords(page, 'Stays');
		await typeWords(page, 'Never mind');
		await page.clock.runFor(600);
		await cancel(page);
		await reopen(page);
		assert.equal(await studio(page).locator('.st-sheet').count(), 0);
		assert.deepEqual(await wordsIn(page), ['Welcome', 'Stays']);
	});
}

/** Holds back the reading of photos (and of songs) until [go]. */
const holdReading = (page) => page.evaluate(() => {
	window.gate = new Promise((res) => { window.go = res; });
	const blob = HTMLCanvasElement.prototype.toBlob, decode = BaseAudioContext.prototype.decodeAudioData;
	HTMLCanvasElement.prototype.toBlob = function (cb, ...a) { window.gate.then(() => blob.call(this, cb, ...a)); };
	BaseAudioContext.prototype.decodeAudioData = function (...a) { return window.gate.then(() => decode.apply(this, a)); };
});
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhWpVdAAAAABJRU5ErkJggg==', 'base64');
const wav = () => { const b = Buffer.alloc(44 + 16000); b.write('RIFF', 0); b.writeUInt32LE(36 + 16000, 4); b.write('WAVEfmt ', 8); b.writeUInt32LE(16, 16); b.writeUInt16LE(1, 20); b.writeUInt16LE(1, 22); b.writeUInt32LE(8000, 24); b.writeUInt32LE(16000, 28); b.writeUInt16LE(2, 32); b.writeUInt16LE(16, 34); b.write('data', 36); b.writeUInt32LE(16000, 40); return b; };
async function choose(page, button, name, mimeType, buffer) {
	const chooser = page.waitForEvent('filechooser');
	await studio(page).getByRole('button', { name: button, exact: true }).first().click();
	await (await chooser).setFiles({ name, mimeType, buffer });
}
const photoTool = async (page) => { await studio(page).getByRole('tab', { name: 'Picture' }).click(); };
const kept1 = (page) => page.evaluate(async () => (await Projects.all()).map((x) => ({ shots: x.p.shots.length, music: x.p.music && x.p.music.name, words: x.p.words.length })));

for (const [what, give] of [
	['a photo', async (page) => { await photoTool(page); await choose(page, 'Add photos', 'p.png', 'image/png', PNG); }],
	['a song', async (page) => { await studio(page).getByRole('tab', { name: 'Sound' }).click(); await choose(page, 'Add music', 'song.wav', 'audio/wav', wav()); }],
]) {
	csCheck(what + ' still being read when Clip Studio closes lands in its project, once', sound, async (page) => {
		await openNew(page);
		await holdReading(page);
		await give(page);
		await backToList(page);
		await closeList(page);
		assert.deepEqual(await storedKeys(page), []);
		await page.evaluate(() => go());
		await until(() => kept1(page), (k) => k.length === 1 && (what === 'a photo' ? k[0].shots === 1 : k[0].music === 'song.wav'), 'landed');
		await openList(page);
		assert.equal(await rowsOf(page).count(), 1);
	});

	csCheck(what + ' still being read lands also in the project opened again meanwhile', sound, async (page) => {
		await openNew(page);
		await addWords(page, 'Kept');
		await holdReading(page);
		await give(page);
		await backToList(page);
		/* the words are there, the sound of the clip has been read: only the new file is held */
		await page.evaluate(() => { const g = window.gate; BaseAudioContext.prototype.decodeAudioData = ((held) => function (...a) { return a[0].byteLength === 16044 ? g.then(() => held.apply(this, a)) : held.apply(this, a); })(BaseAudioContext.prototype.decodeAudioData); window.gate = Promise.resolve(); });
		await openRow(page, 'Project 1');
		await page.evaluate(() => go());
		await until(() => page.evaluate(() => { const p = document.querySelector('dialog.studio').studio.p; return [p.shots.length, p.music && p.music.name]; }), (v) => v[0] === 1 || v[1] === 'song.wav', 'in the open editor');
		await addWords(page, 'After');
		await backToList(page);
		const [k] = await kept1(page);
		assert.deepEqual([k.shots + (k.music ? 1 : 0), k.words], [1, 3]);
	});
}

csCheck('a photo that can’t be read is said, also with Clip Studio closed', sound, async (page) => {
	await openNew(page);
	await photoTool(page);
	await choose(page, 'Add photos', 'bad.png', 'image/png', Buffer.from('not a picture'));
	await page.getByText('Some of those couldn’t be opened as pictures.').first().waitFor();
});

const asks = (page) => page.evaluate(() => { const e = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(e); return e.defaultPrevented; });
const full = (page, how = 'throw') => page.evaluate((how) => {
	const put = IDBObjectStore.prototype.put;
	window.full = true;
	IDBObjectStore.prototype.put = function (...a) {
		if (!window.full || this.name !== 'studio') return put.apply(this, a);
		if (how === 'throw') throw new DOMException('full', 'QuotaExceededError');
		const q = put.apply(this, a);
		this.transaction.abort();
		return q;
	};
}, how);

csCheck('leaving the page is asked about only while work couldn’t be saved', sound, async (page) => {
	await openNew(page);
	await addWords(page, 'Saved');
	await until(() => stored(page), (p) => p && p.words.includes('Saved'), 'written');
	assert.equal(await asks(page), false);
	await full(page);
	await addWords(page, 'Not yet');
	await page.getByText(/couldn’t be saved/).first().waitFor();
	await backToList(page);
	assert.equal(await asks(page), true);
	const dialog = page.waitForEvent('dialog');
	await page.close({ runBeforeUnload: true });
	const d = await dialog;
	assert.equal(d.type(), 'beforeunload');
	await d.dismiss();
	await page.evaluate(() => { window.full = false; });
	await openRow(page, 'Project 1');
	await addWords(page, 'Now');
	await backToList(page);
	assert.equal(await asks(page), false);
});

for (const how of ['throw', 'abort']) {
	csCheck('a write that fails (' + how + ') leaves the last good version, is said and tried again', sound, async (page) => {
		await openNew(page);
		await addWords(page, 'Good');
		await until(() => stored(page), (p) => p && p.words.includes('Good'), 'the good version written');
		await full(page, how);
		await addWords(page, 'Later');
		await page.getByText(/couldn’t be saved/).first().waitFor();
		assert.equal((await stored(page)).words.join(), 'Welcome,Good');
		await page.evaluate(() => { window.full = false; });
		await backToList(page);
		assert.equal((await stored(page)).words.join(), 'Welcome,Good,Later');
	});
}

csCheck('a drag taken over by the system is kept, however long after that the app is left', sound, async (page) => {
	await openNew(page);
	await addWords(page, 'Dragged');
	await page.clock.runFor(1000);
	const at = () => page.evaluate(() => document.querySelector('dialog.studio').studio.p.words.find((w) => w.text === 'Dragged').fromMs);
	const before = await at();
	const spot = await page.evaluate(() => { const d = document.querySelector('dialog.studio'), w = d.studio.p.words.find((x) => x.text === 'Dragged'), box = d.querySelector('.cs-tl-box').getBoundingClientRect();
		addEventListener('pointerdown', (e) => { window.pid = e.pointerId; }, { capture: true, once: true });
		return { x: box.x + box.width / 2 - 22 + ((w.fromMs + w.toMs) / 2 - d.studio.S.t) / 1000 * d.studio.S.pps, y: box.y + 26 + 18 }; });
	await page.mouse.move(spot.x, spot.y);
	await page.mouse.down();
	await page.mouse.move(spot.x + 60, spot.y, { steps: 5 });
	const moved = await at();
	assert.notEqual(moved, before);
	await takeAway(page);
	await page.clock.runFor(120000);
	assert.equal(await at(), moved);
	assert.equal((await stored(page)).at[1], moved);
});

/* ---- work that must not be thrown away: during an export, in a second tab, from the list, and after a delete ---- */

const project = (page) => page.evaluate(async () => { const all = await Projects.all(); return all.length ? { name: all[0].p.name, words: all[0].p.words.map((w) => w.text), dirty: all[0].p.dirty, shape: all[0].p.shape } : null; });
const addInStore = (page, text) => page.evaluate(async (text) => { const [x] = await Projects.all(); await Projects.save(Object.assign({}, x.p, { words: x.p.words.concat([{ id: text, kind: 'text', text, line2: '', look: 'plain', fromMs: 0, toMs: 500, x: -1, y: -1, scale: 1 }]), updatedAt: Date.now() + 1, dirty: true })); }, text);
const brief = () => [session('a', dec(26, 10, 0), 1, [['one.mkv', 0, 1]], [['c1', 0, 0.03, 'Welcome']])];

for (const meanwhile of [false, true]) {
	check('Clip Studio: an export ' + (meanwhile ? 'with something added meanwhile isn’t marked as exported' : 'marks the project exported'), { recordings: brief(), pc: sound }, async (page) => {
		await connected(page);
		await keepSound(page, 'session-a');
		await openNew(page);
		await addWords(page, 'In it');
		await studio(page).getByRole('button', { name: 'Export', exact: true }).click();
		await studio(page).getByRole('button', { name: 'Export video' }).click();
		await studio(page).getByRole('button', { name: 'Stop' }).waitFor();
		if (meanwhile) await page.evaluate(() => Studios.land(document.querySelector('dialog.studio').studio.p.key, (p) => Object.assign({}, p, { shape: 'square' }), () => null));
		await until(async () => { await page.clock.runFor(500); return studio(page).getByRole('button', { name: 'Share' }).count(); }, Boolean, 'the video made');
		await until(() => project(page), (p) => p.dirty === meanwhile, 'exported or not');
		assert.equal((await project(page)).shape, meanwhile ? 'square' : 'tall');
	});
}

/** A second tab of the same browser, on the clip's list. */
async function secondTab(page, deaf) {
	const two = await page.context().newPage();
	if (deaf) await two.addInitScript(() => { delete window.BroadcastChannel; });
	await two.goto(`http://${HOST}/`);
	await two.getByText('Connected to BOOTH-PC', { exact: true }).waitFor();
	await openList(two);
	return two;
}
const CHANGED = 'This project was changed in another tab';

for (const deaf of [false, true]) {
	csCheck('a second tab’s older copy never overwrites the newer one' + (deaf ? ', even when it hears nothing' : ''), sound, async (page) => {
		await openNew(page);
		await addWords(page, 'Start');
		const two = await secondTab(page, deaf);
		await openRow(two, 'Project 1');
		await addWords(page, 'From the first');
		if (!deaf) await two.getByText(CHANGED).first().waitFor();
		if (deaf) {
			/* the second changes something on its older copy */
			const shapeThere = () => two.evaluate(() => document.querySelector('dialog.studio').studio.p.shape);
			await studio(two).getByRole('tab', { name: 'Canvas' }).click();
			await studio(two).getByRole('button', { name: 'Shape 1:1' }).click();
			await two.getByText(CHANGED).first().waitFor();
			assert.deepEqual([(await project(page)).shape, (await project(page)).words.includes('From the first')], ['tall', true], 'the newer one stays');
			assert.ok((await wordsIn(two)).includes('From the first'), 'it loads it');
			/* what the second had is one Undo away, not gone */
			await studio(two).getByRole('button', { name: 'Undo' }).click();
			assert.equal(await shapeThere(), 'square');
		} else {
			await addWords(two, 'From the second');
			const words = (await project(page)).words;
			assert.ok(words.includes('From the first') && words.includes('From the second'), words.join());
		}
		await two.close();
	});
}

csCheck('Rename changes the name only, in what is stored now', sound, async (page) => {
	await keepRecords(page, worked());
	await openList(page);
	/* changed behind the list, as another tab would */
	await addInStore(page, 'Behind');
	await list(page).getByRole('button', { name: 'More about Project 1' }).click();
	await page.getByRole('menuitem', { name: 'Rename' }).click();
	await page.getByRole('textbox', { name: 'Project name' }).fill('New name');
	await page.keyboard.press('Enter');
	await until(() => project(page), (p) => p.name === 'New name', 'renamed');
	assert.ok((await project(page)).words.includes('Behind'));
});

csCheck('a rename in another tab stays when the open project saves', sound, async (page) => {
	await openNew(page);
	await addWords(page, 'One');
	const two = await secondTab(page);
	await two.locator('dialog.cs-projects').getByRole('button', { name: 'More about Project 1' }).click();
	await two.getByRole('menuitem', { name: 'Rename' }).click();
	await two.getByRole('textbox', { name: 'Project name' }).fill('Named elsewhere');
	await two.keyboard.press('Enter');
	await until(() => project(page), (p) => p.name === 'Named elsewhere', 'renamed');
	await addWords(page, 'Two');
	assert.deepEqual([(await project(page)).name, (await project(page)).words.length], ['Named elsewhere', 3]);
	await two.close();
});

csCheck('what two tabs add to one project at the same time is all there', sound, async (page) => {
	await keepRecords(page, worked());
	const two = await secondTab(page);
	const add = (p, who) => p.evaluate((who) => Promise.all(Array.from({ length: 15 }, (_, i) => Studios.land('session-a|c1', (x) => Object.assign({}, x, { words: x.words.concat([{ id: who + i }]) }), () => null))), who);
	await Promise.all([add(page, 'a'), add(two, 'b')]);
	assert.equal(await page.evaluate(async () => (await Projects.all())[0].p.words.length), 32);
	await two.close();
});

csCheck('a record that can’t be read doesn’t stop the list, and isn’t cleared away', sound, async (page) => {
	await keepRecords(page, worked());
	await page.evaluate(async () => {
		const db = await idb.open();
		await new Promise((res) => { const tx = db.transaction('studio', 'readwrite'), s = tx.objectStore('studio');
			s.put({ job: 'session-a|c1|broken', v: 2, p: { parts: 'x', words: 5 } });
			s.put({ job: 'odd', v: 2, p: 'nonsense' });
			s.put({ job: 'session-a|gone|broken', v: 2, p: { key: 'session-a|gone|broken' } });
			tx.oncomplete = res; });
	});
	await openList(page);
	assert.equal(await rowsOf(page).count(), 1);
	await page.reload();
	await page.getByRole('navigation', { name: 'Main' }).waitFor();
	await openList(page);
	assert.deepEqual(await storedKeys(page), ['odd', 'session-a|c1', 'session-a|c1|broken', 'session-a|gone|broken']);
});

csCheck('a project deleted isn’t brought back by anything late; Undo brings it back whole', sound, async (page) => {
	await keepRecords(page, worked());
	await openList(page);
	const remove = async () => { await list(page).getByRole('button', { name: 'More about Project 1' }).click(); await page.getByRole('menuitem', { name: 'Delete project' }).click(); await list(page).getByText('No projects yet', { exact: true }).waitFor(); };
	const land = () => page.evaluate(() => Studios.land('session-a|c1', (p) => Object.assign({}, p, { shape: 'square' }), () => null));
	await remove();
	await land();
	await list(page).getByRole('button', { name: 'Undo' }).click();
	await list(page).locator('.pj-row').waitFor();
	assert.deepEqual([(await project(page)).shape, (await project(page)).words], ['square', ['Welcome', 'My words']]);
	await remove();
	await page.clock.runFor(7000);
	await until(() => storedKeys(page), (k) => !k.length, 'deleted');
	await land();
	await page.evaluate(() => Projects.save({ key: 'session-a|c1', dirty: true, updatedAt: Date.now(), parts: [], words: [], shots: [], photos: [] }));
	assert.deepEqual(await storedKeys(page), []);
});

csCheck('a project deleted in another tab isn’t brought back by the one still open', sound, async (page) => {
	await openNew(page);
	await addWords(page, 'Here');
	const two = await secondTab(page);
	await two.locator('dialog.cs-projects').getByRole('button', { name: 'More about Project 1' }).click();
	await two.getByRole('menuitem', { name: 'Delete project' }).click();
	await two.clock.runFor(7000).catch(() => {});
	await until(() => storedKeys(page), (k) => !k.length, 'deleted', );
	await addWords(page, 'Late');
	await page.getByText('This project was deleted in another tab').first().waitFor();
	assert.deepEqual(await storedKeys(page), []);
	await two.close();
});

/* ---- the stored projects and those still waiting to be written ---- */

const listed = () => { const r = recordings.find((x) => x.file === 'session-a'); return Projects.forClip(r, r.clips[0]).then((got) => got.list.map((e) => e.p.words.map((w) => w.text).join())); };

csCheck('a project written while the list is being read isn’t missed', sound, async (page) => {
	await openList(page);
	await full(page);
	await newProject(page);
	await addWords(page, 'Waiting');
	await until(() => page.evaluate(() => Projects.unsaved.size), (n) => n === 1, 'waiting to be written');
	await page.evaluate(() => {
		window.full = false;
		/* a record that can't be read: the list then reads them one at a time, and a write can finish part way */
		IDBObjectStore.prototype.getAll = function () { throw new DOMException('unreadable', 'DataError'); };
		const all = Projects.all;
		Projects.all = async function () { const got = await all.call(this); Projects.all = all; this.retry(); while (this.unsaved.size) await new Promise((res) => requestAnimationFrame(res)); return got; };
	});
	assert.deepEqual(await page.evaluate(listed), ['Welcome,Waiting']);
});

csCheck('a waiting copy older than the stored one neither hides it nor is written over it', sound, async (page) => {
	await openNew(page);
	await addWords(page, 'Old');
	await until(() => stored(page), Boolean, 'stored');
	await full(page);
	await addWords(page, 'Unwritten');
	await until(() => page.evaluate(() => Projects.unsaved.size), (n) => n === 1, 'waiting to be written');
	await backToList(page);
	await closeList(page);
	/* something newer is stored by another tab */
	await page.evaluate(async () => {
		window.full = false;
		const [x] = await Projects.all(), db = await idb.open();
		const p = Object.assign({}, x.p, { words: x.p.words.concat([Object.assign({}, x.p.words[0], { id: 'n', text: 'Newer' })]), updatedAt: Date.now() + 1000 });
		await new Promise((res) => { const tx = db.transaction('studio', 'readwrite'); tx.objectStore('studio').put({ job: x.job, v: 2, at: Date.now(), p }); tx.oncomplete = res; });
	});
	assert.deepEqual(await page.evaluate(listed), ['Welcome,Old,Newer']);
	const key = await page.evaluate(async () => (await Projects.all())[0].job);
	assert.equal(await page.evaluate(async (key) => (await Projects.load(key)).words.map((w) => w.text).join(), key), 'Welcome,Old,Newer');
});

/* ---------------- the editor's waveform ---------------- */

for (const from of ['the player', 'the session’s card']) {
	check('Edit audio from ' + from + ' draws the whole sound, again and again', { recordings: [session('a', dec(26, 10, 0), 10, [['one.mkv', 0, 10]], [['c1', 8, 9, 'Welcome']])], pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
		for (let k = 0; k < 10; k++) await keepSound(page, 'session-a', { at: k * 60000, seconds: 60, rate: 8000 });
		await page.evaluate(() => {
			/* a slow device: the list's reading is still going when the editor opens */
			const slow = BaseAudioContext.prototype.decodeAudioData;
			BaseAudioContext.prototype.decodeAudioData = function (...a) { return new Promise((res) => setTimeout(res, 100)).then(() => slow.apply(this, a)); };
			window.filled = [];
			const fill = Wave.fill;
			Wave.fill = function (file, at, buf) { filled.push(at); return fill.call(this, file, at, buf); };
			let paint = null;
			Object.defineProperty(Wave, 'repaint', { configurable: true, get: () => paint && (() => { window.painted = Wave.version; paint(); }), set: (f) => { paint = f; } });
		});
		for (let go = 0; go < 2; go++) {
			await page.evaluate(() => { Wave.read.clear(); Wave.chunks.clear(); Wave.tried.clear(); Wave.scales.clear(); filled.length = 0; window.painted = -1; });
			await tab(page, 'Monitor');
			await tab(page, 'Recordings');
			if (from === 'the player') {
				await page.evaluate(() => { const r = recordings.find((x) => x.file === 'session-a'), c = r.clips[0]; return player.play(clipKey(r, c), r.file, c.startMs, c.endMs, c.startMs, c.skips, true).then(() => { view.fullPlayer = true; render(); }); });
				await page.locator('.pl-tool', { hasText: 'Edit audio' }).click();
			} else {
				await page.locator('[data-key="more:c1"]').click();
				await page.locator('dialog.sp-menu').getByRole('button', { name: 'Edit audio' }).click();
			}
			await page.getByRole('button', { name: 'Save as copy' }).waitFor();
			await until(async () => { await page.clock.runFor(500); return page.evaluate(() => [Wave.read.size, window.painted === Wave.version]); }, (v) => v[0] === 10 && v[1], 'the whole sound, drawn (time ' + go + ')');
			const filled = await page.evaluate(() => window.filled.slice().sort((a, b) => a - b));
			assert.equal(new Set(filled).size, filled.length, 'no piece read twice');
			await page.getByRole('button', { name: 'Close the editor' }).click();
			await page.evaluate(() => { view.sheet = null; player.stop(); view.fullPlayer = false; render(); });
		}
	});
}


/* a few at a time, each in a browser context of its own: the set takes about a minute */
describe('the browser version', { concurrency: 3 }, () => {
	for (const [name, run] of checks) test(name, { timeout: 90000 }, run);
});
