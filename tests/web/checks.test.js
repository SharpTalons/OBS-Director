/*
 * OBS Director: checks of the browser version (src/web) in a real browser, against a stand-in PC (pc.js). Run by CI
 * (.github/workflows/plugin-tests.yaml) on every pull request and before every release:
 *
 *   cd tests/web && npm ci && npx playwright install chromium && npm test
 *
 * Each check has a browser of its own, with nothing kept from another. Any error on the page fails it.
 */
'use strict';
const fs = require('fs');
const path = require('path');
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
function check(name, { recordings = [], first = false, settings = {}, moved = {}, pc: setup = () => {} }, body) {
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
			if (!first) await page.addInitScript(({ recordings: kept, settings, moved }) => {
				if (localStorage.getItem('obsdirector.settings')) return;
				localStorage.setItem('obsdirector.settings', JSON.stringify(Object.assign({ nameChosen: true, deviceName: 'Check', walkthroughSeen: true, pcClipLists: true }, settings)));
				localStorage.setItem('obsdirector.recordings', JSON.stringify(kept));
				localStorage.setItem('obsdirector.movedCuts', JSON.stringify(moved));
			}, { recordings, settings, moved });
			await page.goto(`http://${HOST}/`);
			await body(page, pc);
			assert.deepEqual(errors, [], 'errors on the page');
		} finally {
			/* the page goes first: one still connecting would otherwise start the stand-in's clock again after it was stopped */
			await context.close();
			pc.stop();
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
async function until(read, ok, what, ms = 10000) {
	let last;
	for (const end = Date.now() + ms; Date.now() < end;) {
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
	await page.getByRole('dialog', { name: 'Name the copy' }).getByRole('button', { name: 'Save', exact: true }).click();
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
	/* (none while the page is being rebuilt) */
	const box = await until(() => strip.boundingBox(), Boolean, 'the strip');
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

check('a tap is not lost when the page is rebuilt under the finger, and the rebuild comes after it', { recordings: service() }, async (page) => {
	await connected(page);
	await tab(page, 'Recordings');
	const row = page.getByRole('button', { name: /^Clip info: Welcome/ });
	const press = async () => {
		const box = await until(() => row.boundingBox(), Boolean, 'the row');
		await page.mouse.move(box.x + 80, box.y + 20);
		await page.mouse.down();
		await page.evaluate(() => { window.was = document.querySelector('.sp-open'); render(); });
		assert.equal(await page.evaluate(() => was.isConnected), true, 'it waits');
	};
	const rebuilt = () => until(() => page.evaluate(() => !was.isConnected), Boolean, 'rebuilt');
	await press();
	await page.mouse.up();
	await page.locator('dialog.ci-page').waitFor();
	await rebuilt();
	await page.keyboard.press('Escape');
	await page.locator('dialog.ci-page').waitFor({ state: 'detached' });
	/* moved away, or held: no tap, and the page doesn't wait for it */
	await press();
	await page.mouse.move(5, 500);
	await rebuilt();
	await page.mouse.up();
	await press();
	await page.clock.runFor(600);
	await rebuilt();
	await page.mouse.up();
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

/* ---------------- a video made before the sound was edited ---------------- */

/** what the plugin calls a video's cut: the times, then the title */
const sigOf = (from, to, title = 'Welcome') => require('crypto').createHash('sha1').update(from + ',' + to + ',' + title).digest('hex').slice(0, 12);
/** The list holds Welcome from [from]; the video (if [made]) was cut so. The PC takes a suggestion, or refuses with [refuse]. */
const onPc = ({ from = 5 * MIN, made = true, refuse } = {}) => (pc) => {
	const on = (f, t) => ({ id: 'c1', from: f, to: t, skips: [], title: 'Welcome', tags: [], state: 'official', n: 1, sig: sigOf(f, t) });
	pc.lists['one.mkv'] = [on(from, 7 * MIN)];
	if (made) pc.jobs = [{ id: 'old', file: 'one.mkv', clipId: 'c1', n: 1, title: 'Welcome', state: 'done', progress: 1, created: 1, sig: sigOf(from, 7 * MIN), output: 'C:\\Videos\\Welcome.mp4', video: { w: 1920, h: 1080, bytes: 398458880 } }];
	pc.on['list.suggest'] = ({ file, clip }) => (refuse ? { refused: refuse } : { file, clips: pc.lists[file] = [on(clip.from, clip.to)] });
	pc.on['video.request'] = ({ file, clipId }) => {
		const c = pc.lists[file][0], job = { id: 'new', file, clipId, n: 1, title: 'Welcome', state: 'waiting', progress: 0, created: Date.now(), sig: sigOf(c.from, c.to) };
		pc.jobs = pc.jobs.concat(job);
		return { state: 'queued', already: false, job };
	};
};
/** Welcome now starts 30 s later here, and the list is sent by hand only, so the PC still has the old start */
const edited = (setup) => ({ recordings: [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 60]], [['c1', 5.5, 7, 'Welcome']])], settings: { pcClipLists: false }, pc: setup });
/** Clip info's video card, once the list and the videos have come */
async function videoCardOf(page) {
	await connected(page);
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	return page.getByRole('region', { name: 'Video', exact: true });
}
const videoAsks = (pc) => pc.got.filter((m) => m.type === 'cmd' && (m.cmd === 'list.suggest' || m.cmd === 'video.request')).map((m) => m.cmd);

check('a video made before the sound was edited: Update sends the new times, then asks for it', edited(onPc()), async (page, pc) => {
	const card = await videoCardOf(page);
	await card.getByText('Doesn’t match the sound', { exact: true }).waitFor();
	await card.getByText('The sound was edited after this video was made', { exact: true }).waitFor();
	assert.match(await card.getAttribute('class'), /tone-warn/);
	assert.equal(await card.getByRole('button', { name: 'Extract video again' }).count(), 0);
	assert.equal(await card.getByRole('button', { name: 'Download as it is' }).count(), 1);
	await card.getByRole('button', { name: 'Update the video' }).click();
	const asked = await until(() => pc.commands('video.request')[0], Boolean, 'the request');
	assert.deepEqual(videoAsks(pc), ['list.suggest', 'video.request']);
	const sent = pc.commands('list.suggest')[0].args;
	assert.deepEqual([sent.file, sent.clip.id, sent.clip.from, sent.clip.to], ['one.mkv', 'c1', 5.5 * MIN, 7 * MIN]);
	assert.equal(asked.args.clipId, 'c1');
	assert.equal(await page.locator('dialog.studio').count(), 0, 'no other page');
	await card.getByText(/^(In the queue|Next)/).first().waitFor();
	pc.jobs[1].state = 'done';
	pc.event('video.jobs', { jobs: pc.jobs });
	await card.getByText('Ready on the PC', { exact: true }).first().waitFor();
	assert.equal(await card.getByRole('button', { name: /^Download/ }).count(), 1);
});

check('Extract video sends a clip’s new times first too', edited(onPc({ made: false })), async (page, pc) => {
	const card = await videoCardOf(page);
	await card.getByRole('button', { name: /^Extract video/ }).click();
	await until(() => pc.commands('video.request')[0], Boolean, 'the request');
	assert.deepEqual(videoAsks(pc), ['list.suggest', 'video.request']);
});

for (const [name, from, moved] of [['has the same times', 5, {}], ['was only lined up', 5 + 100 / MIN, { c1: [[5 * MIN + ',' + 7 * MIN + ',', 5 * MIN + 100 + ',' + 7 * MIN + ',']] }]]) {
	check('a clip that ' + name + ' is not sent before its video is asked for', {
		recordings: [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 60]], [['c1', from, 7, 'Welcome']])], settings: { pcClipLists: false }, pc: onPc(), moved,
	}, async (page, pc) => {
		const card = await videoCardOf(page);
		await card.getByText('Ready on the PC', { exact: true }).first().waitFor();
		await page.evaluate(() => requestVideo({ file: 'one.mkv', clipId: 'c1', fileClip: ClipLists.of('one.mkv')[0] }));
		await until(() => pc.commands('video.request')[0], Boolean, 'the request');
		assert.deepEqual(videoAsks(pc), ['video.request']);
	});
}

check('new times the PC refuses are said, and no video is asked for', edited(onPc({ refuse: 'bad_times' })), async (page, pc) => {
	const card = await videoCardOf(page);
	await card.getByRole('button', { name: 'Update the video' }).click();
	await page.getByText('The clip is too short or too long for a video.', { exact: true }).waitFor();
	await card.getByRole('button', { name: 'Update the video' }).waitFor();
	assert.deepEqual(videoAsks(pc), ['list.suggest']);
});

check('“Download as it is” offers the old video and changes nothing', edited(onPc()), async (page, pc) => {
	const card = await videoCardOf(page);
	await card.getByRole('button', { name: 'Download as it is' }).click();
	await page.getByRole('dialog', { name: 'Download to this device' }).waitFor();
	assert.deepEqual(videoAsks(pc), []);
});

check('the row’s button and menu update the video too', edited(onPc()), async (page, pc) => {
	await connected(page);
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Welcome.*Doesn’t match the sound/ }).waitFor();
	await page.getByRole('button', { name: /^More for / }).click();
	const menu = page.getByRole('dialog');
	await menu.getByRole('button', { name: 'Download as it is' }).waitFor();
	assert.equal(await menu.getByRole('button', { name: 'Extract video again' }).count(), 0);
	assert.equal(await menu.getByRole('button', { name: 'Update the video' }).count(), 1);
	await page.keyboard.press('Escape');
	await menu.waitFor({ state: 'detached' });
	await page.getByRole('button', { name: 'Update the video' }).click();
	await until(() => pc.commands('video.request')[0], Boolean, 'the request');
	assert.deepEqual(videoAsks(pc), ['list.suggest', 'video.request']);
});

check('others see that the video doesn’t match, with no key to update it', edited((pc) => { onPc()(pc); pc.welcome = { canSendClipList: false }; }), async (page) => {
	const card = await videoCardOf(page);
	await card.getByText('Doesn’t match the sound', { exact: true }).waitFor();
	await card.getByText('Only the controller can update it', { exact: true }).waitFor();
	assert.equal(await card.getByRole('button').count(), 0);
});

/* ---------------- dates and rings ---------------- */


check('each date is headed in full above its recordings, and each recording and its clips has a ring of its own', {
	recordings: [session('b', dec(27, 10, 0), 30, [['two.mkv', 0, 30]], [['c2', 5, 6, 'Closing']]),
		session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 30], ['three.mkv', 40, 60]], [['c1', 5, 6, 'Welcome'], ['c3', 45, 46, 'Choir']]),
		session('l', dec(26, 8, 0), 5, [], [['c4', 1, 2, 'Practice']])],
}, async (page) => {
	await tab(page, 'Recordings');
	await page.getByRole('heading', { level: 2, name: 'Sunday, 27 December 2026' }).waitFor();
	await page.getByRole('heading', { level: 2, name: 'Saturday, 26 December 2026' }).waitFor();
	assert.equal(await page.getByRole('heading', { name: 'December 2026', exact: true }).count(), 0, 'no month heading');
	/* found and measured in one step: a redraw between the two would leave boxes that are no longer on the page */
	const shape = () => page.evaluate(() => [...document.querySelectorAll('section.day-box')].map((b) => {
		const head = b.querySelector('.day-head'), cards = [...b.querySelectorAll('.rl-card')];
		const rect = cards.map((c) => c.getBoundingClientRect());
		return {
			above: head.getBoundingClientRect().bottom <= Math.min(...rect.map((r) => r.top)),
			rings: cards.map((c) => { const s = getComputedStyle(c); return [s.borderTopWidth, s.borderRightWidth, s.borderBottomWidth, s.borderLeftWidth, s.borderTopStyle, parseFloat(s.borderTopLeftRadius) >= 16 && s.borderTopLeftRadius === s.borderBottomRightRadius].join(); }),
			colours: new Set(cards.map((c) => getComputedStyle(c).borderTopColor)).size,
			gaps: rect.slice(1).map((r, i) => Math.round(r.top - rect[i].bottom)),
			/* nothing round them all */
			around: [...b.querySelectorAll('*')].filter((x) => !x.matches('.rl-card') && x.querySelectorAll('.rl-card').length).map((x) => { const s = getComputedStyle(x), after = getComputedStyle(x, '::after'); return s.borderTopWidth === '0px' && after.borderTopWidth === '0px' && s.backgroundColor === 'rgba(0, 0, 0, 0)'; }),
			rows: cards.map((c) => c.querySelectorAll('.sp-row').length),
		};
	}));
	const ring = '2px,2px,2px,2px,solid,true';
	for (const fold of [false, true]) {
		if (fold) for (const chev of await page.locator('.rl-chev.up').all()) await page.evaluate(() => document.querySelector('.rl-chev.up').click());
		const [sun, sat] = await shape();
		assert.deepEqual([sun.above, sun.rings, sat.above, sat.colours], [true, [ring], true, 1], JSON.stringify([sun, sat]));
		/* session a's two recordings are one card; the session OBS never recorded has its own */
		assert.deepEqual(sat.rings, [ring, ring]);
		assert.ok(sat.gaps.every((g) => g >= 12 && g <= 16), 'gaps ' + sat.gaps);
		assert.ok([...sun.around, ...sat.around].every(Boolean), 'something joins them');
		if (!fold) assert.deepEqual(sat.rows, [2, 1], 'each clip once, in its own ring');
	}
});

/* ---------------- a recording's waveform ---------------- */

const oneRecording = () => [session('a', dec(26, 10, 0), 1, [['one.mkv', 0, 1]], [['c1', 0, 0.2, 'Welcome']])];
/** The solidity of the list's waveform, at the left and at the right: the tallest drawn there, and how solid the faintest. */
const drawn = (page) => page.evaluate(() => {
	const c = document.querySelector('.rl-sess .sp-bars canvas');
	if (!c || !c.width) return null;
	const g = c.getContext('2d'), side = (from, to) => {
		const d = g.getImageData(Math.floor(c.width * from), 0, Math.floor(c.width * (to - from)), c.height).data, w = Math.floor(c.width * (to - from));
		let tall = 0, solid = 0;
		for (let x = 0; x < w; x++) { let n = 0; for (let y = 0; y < c.height; y++) { const a = d[(y * w + x) * 4 + 3]; if (a) n++; solid = Math.max(solid, a); } tall = Math.max(tall, n / c.height); }
		return { tall, solid };
	};
	return { left: side(0.05, 0.4), right: side(0.6, 0.95) };
});

check('a recording’s waveform draws what is saved, and what isn’t known is a thin dim line', { recordings: oneRecording(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a', { seconds: 30 });
	await tab(page, 'Recordings');
	const got = await until(async () => { await page.clock.runFor(1000); return drawn(page); }, (v) => v && v.left.tall > 0.5, 'bars');
	assert.ok(got.right.tall > 0 && got.right.tall <= 0.1 && got.right.solid < 160 && got.left.solid > 200, JSON.stringify(got));
});

check('a recording whose own sound is saved here (its AAC file) has its waveform', { recordings: oneRecording(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	const bytes = fs.readFileSync(path.join(__dirname, 'media', 'tone.m4a')).toString('base64');
	await page.evaluate((b64) => idb.aacPut({ file: 'one.mkv', blob: new Blob([Uint8Array.from(atob(b64), (c) => c.charCodeAt(0))], { type: 'audio/mp4' }), at: Date.now() }), bytes);
	await page.reload();
	await tab(page, 'Recordings');
	await until(async () => { await page.clock.runFor(1000); return page.evaluate(() => Wave.bar('aac:one.mkv', 0, 4000)); }, (v) => v > 0.05, 'read');
	/* the 4 s of the file, at the start of the minute */
	await until(async () => { await page.clock.runFor(1000); return drawn(page); }, (v) => v && v.left.solid > 200, 'drawn');
	assert.ok(await page.evaluate(() => Wave.bar('aac:one.mkv', 4200, 9000) === null || Wave.bar('aac:one.mkv', 4200, 9000) < 0.02));
	await page.evaluate(() => idb.aacDelete('one.mkv'));
	assert.equal(await page.evaluate(() => Wave.bar('aac:one.mkv', 0, 4000)), null, 'gone with the file');
});

check('sound that couldn’t be read is tried again later', { recordings: oneRecording(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await page.addInitScript(() => {
		const decode = BaseAudioContext.prototype.decodeAudioData;
		BaseAudioContext.prototype.decodeAudioData = function (bytes, ...more) { if (bytes.byteLength > 100000 && !window.mayRead) { window.failed = true; return Promise.reject(new Error('not now')); } return decode.call(this, bytes, ...more); };
	});
	await page.reload();
	await keepSound(page, 'session-a');
	await tab(page, 'Recordings');
	await until(async () => { await page.clock.runFor(1000); return page.evaluate(() => !!window.failed); }, Boolean, 'tried');
	await page.evaluate(() => { window.mayRead = true; });
	await until(async () => { await page.clock.runFor(30000); return page.evaluate(() => Wave.bar('session-a', 0, 15000)); }, (v) => v > 0.3, 'read later');
});

check('sound kept while OBS was recording is never a session of its own beside that recording, also after a reload', { pc: (pc) => { pc.rec = { active: true, paused: false, fileTimeMs: 100000, file: 'now.mkv', nextName: '' }; } }, async (page) => {
	await connected(page);
	/* in real time: the stand-in PC's file time runs by its own clock */
	await page.waitForTimeout(3000);
	await page.locator('.mo-fab').click();
	await page.waitForTimeout(2000);
	await page.locator('.mo-fab').click();
	await page.reload();
	await connected(page);
	await tab(page, 'Recordings');
	await rows(page).first().waitFor();
	assert.deepEqual([await page.locator('.rl-card.loose').count(), await page.locator('.rl-card.rl-sess').count()], [0, 1]);
});

/* ---------------- a clip's files ---------------- */

/** Keeps [wav] (made in the page) as the saved sound of session [file] from its start. */
const keepSound = (page, file, { rate = 48000, seconds = 30, channels = 1, hz = 1000, right = 1, at = 0, tones = null } = {}) => page.evaluate(async (o) => {
	const n = o.rate * o.seconds, size = n * o.channels * 2, v = new DataView(new ArrayBuffer(44 + size));
	const str = (at, t) => { for (let i = 0; i < t.length; i++) v.setUint8(at + i, t.charCodeAt(i)); };
	str(0, 'RIFF'); v.setUint32(4, 36 + size, true); str(8, 'WAVEfmt '); v.setUint32(16, 16, true); v.setUint16(20, 1, true); v.setUint16(22, o.channels, true);
	v.setUint32(24, o.rate, true); v.setUint32(28, o.rate * o.channels * 2, true); v.setUint16(32, o.channels * 2, true); v.setUint16(34, 16, true); str(36, 'data'); v.setUint32(40, size, true);
	for (let i = 0; i < n; i++) for (let c = 0; c < o.channels; c++) {
		/* one tone, or [tones] added: [hz, dB on the left, dB on the right] */
		const x = o.tones ? o.tones.reduce((sum, t) => sum + (t[1 + c] === null ? 0 : 10 ** (t[1 + c] / 20) * Math.sin((2 * Math.PI * t[0] * i) / o.rate)), 0) : Math.sin((2 * Math.PI * o.hz * i) / o.rate) * (c ? o.right : 1);
		v.setInt16(44 + (i * o.channels + c) * 2, Math.round(x * 32767), true);
	}
	await idb.put({ id: o.file + ':' + o.at, file: o.file, startMs: o.at, durMs: o.seconds * 1000, mime: 'audio/wav', blob: new Blob([v.buffer], { type: 'audio/wav' }), at: Date.now() });
}, { file, rate, seconds, channels, hz, right, at, tones });
const short = () => [session('a', dec(26, 10, 0), 1, [['one.mkv', 0, 1]], [['c1', 0, 0.25, 'Welcome']])];
/* ---------------- the list goes by session ---------------- */

/** Keeps [seconds] of quiet-rate sound for session [id] and, for [aac] recordings, a saved copy of OBS's; then opens the page again. */
async function keepFor(page, { sound = {}, aac = [] }) {
	for (const [id, seconds] of Object.entries(sound)) await keepSound(page, 'session-' + id, { rate: 8000, seconds });
	const bytes = fs.readFileSync(path.join(__dirname, 'media', 'tone.m4a')).toString('base64');
	for (const file of aac) await page.evaluate(([f, b64]) => idb.aacPut({ file: f, blob: new Blob([Uint8Array.from(atob(b64), (c) => c.charCodeAt(0))], { type: 'audio/mp4' }), at: Date.now() }), [file, bytes]);
	await page.reload();
	await tab(page, 'Recordings');
}
const sessCards = (page) => page.locator('.rl-card.rl-sess');
const cardNames = (page) => page.locator('.rl-card .rl-name').evaluateAll((all) => all.map((b) => b.getAttribute('aria-label') || b.textContent));
const offline = (pc) => { pc.answer = 'denied'; };

check('a session OBS never recorded has its own card, with its clips; a minute of sound is enough for one without clips', {
	recordings: [session('clips', dec(26, 10, 0), 20, [], [['c1', 5, 6, 'Welcome']]), session('long', dec(26, 12, 0), 2, []), session('short', dec(26, 14, 0), 1, []), session('none', dec(26, 16, 0), 30, [])], pc: offline,
}, async (page) => {
	await keepFor(page, { sound: { long: 70, short: 20 } });
	await until(() => sessCards(page).count(), (n) => n === 2, 'two cards');
	assert.equal(await page.locator('.rl-card.loose').count(), 0, 'no loose card');
	const names = await cardNames(page);
	assert.match(names[0], /^12:00, 2:00 · no clips|^12:00, 0:02:00 · no clips/, names[0]);
	assert.match(names[1], /^10:00, .*1 clip/);
	assert.deepEqual(await boxes(page), ['26 Dec, 2 recordings · 1 clip']);
});

check('one session with two recordings is one card, its clips numbered in its order, and each recording has its own keys', {
	recordings: [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 30], ['two.mkv', 30, 60]], [['c2', 40, 41, 'Second'], ['c1', 5, 6, 'First']])],
}, async (page, pc) => {
	await connected(page);
	await tab(page, 'Recordings');
	await until(() => sessCards(page).count(), (n) => n === 1, 'one card');
	assert.deepEqual(await page.locator('.sp-tnum').allTextContents(), ['1', '2']);
	assert.match(await page.locator('.rl-file').textContent(), /one · two/);
	await page.getByRole('button', { name: /^More about/ }).click();
	const sheet = page.getByRole('dialog');
	await sheet.getByRole('button', { name: 'Sync · one', exact: true }).waitFor();
	for (const name of ['Sync · one', 'Sync · two', 'Clip list']) assert.equal(await sheet.getByRole('button', { name, exact: true }).count(), 1, name);
	await sheet.getByRole('button', { name: 'Sync · two', exact: true }).click();
	await until(() => pc.commands('recording.aac').map((m) => m.args.file).join(), (f) => f === 'two.mkv', 'asked for the second');
});

check('Sync on a session with two recordings asks the PC for one, then the other', {
	recordings: [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 30], ['two.mkv', 30, 60]], [['c1', 5, 6, 'First']])],
}, async (page, pc) => {
	await connected(page);
	await keepFor(page, { sound: { a: 70 } });
	await until(() => page.evaluate(() => state.link), (l) => l === 'connected', 'connected again');
	const asked = () => pc.commands('recording.aac').map((m) => m.args.file).join();
	await swapLineIn(page).getByRole('button', { name: 'Sync' }).click();
	await until(asked, (f) => f === 'one.mkv', 'the first');
	await page.clock.runFor(3000);
	assert.equal(asked(), 'one.mkv', 'not both at once');
	/* the first is here */
	await page.evaluate(() => { delete state.aacJobs['one.mkv']; aacSizes['one.mkv'] = 1; delete settings.syncWant['one.mkv']; syncPending(); });
	await page.clock.runFor(3000);
	await until(asked, (f) => f === 'one.mkv,two.mkv', 'then the second');
});

check('a recording a session holds has no card of its own; one older entries hold still has', {
	recordings: [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 60]], [['c1', 5, 6, 'Welcome']]),
		{ file: 'old.mkv', startedAt: dec(20, 10, 0), durationMs: 30 * MIN, live: false, clips: [{ id: 'o1', startMs: MIN, endMs: 2 * MIN, note: 'Old', number: 1, createdAt: dec(20, 10, 5) }], savedOnPc: null }], pc: offline,
}, async (page) => {
	await tab(page, 'Recordings');
	await until(() => sessCards(page).count(), (n) => n === 2, 'two cards');
	assert.deepEqual(await page.locator('.rl-file').allTextContents(), ['one', 'old']);
	/* a link by the recording's name or the session's own goes to the session */
	for (const id of ['one.mkv', 'session-a']) {
		await page.evaluate(() => { view.closedClips = new Set(['session-a']); render(); });
		await page.evaluate((x) => openSession(x), id);
		await page.locator('.rl-sess[data-sess="session-a"] .rl-open').waitFor();
	}
});

check('deleting a session says what goes, its recording doesn’t come up by itself, and Undo brings it back', {
	recordings: [session('a', dec(26, 10, 0), 2, [['one.mkv', 0, 2]], [['c1', 0, 1, 'Welcome']])], pc: offline,
}, async (page) => {
	await keepFor(page, { sound: { a: 70 } });
	const remove = async () => {
		await page.getByRole('button', { name: /^More about/ }).click();
		await page.getByRole('dialog').getByRole('button', { name: 'Delete this session' }).click();
		const ask = page.getByRole('dialog').filter({ hasText: 'Its 2 minutes of sound and its 1 clip are deleted from this browser. The recording stays on the PC.' });
		await ask.getByRole('button', { name: 'Delete', exact: true }).click();
		await until(() => page.locator('.rl-card').count(), (n) => n === 0, 'no card at all');
	};
	await remove();
	await page.getByRole('button', { name: 'Undo' }).click();
	await until(() => sessCards(page).count(), (n) => n === 1, 'back');
	assert.equal((await kept(page)).length, 1);
	await remove();
	await page.clock.runFor(7000);
	await until(() => page.evaluate(async () => (await idb.forFile('session-a')).length), (n) => n === 0, 'sound gone');
	await page.reload();
	await tab(page, 'Recordings');
	assert.equal(await page.locator('.rl-card').count(), 0);
});

check('the card’s Play plays the whole session, and its sound is said', {
	recordings: [session('a', dec(26, 10, 0), 2, [], [['c1', 0, 1, 'Welcome']])], pc: offline,
}, async (page) => {
	await keepFor(page, { sound: { a: 70 } });
	await page.getByRole('button', { name: 'Play the session' }).click();
	await until(() => page.evaluate(() => player.key), (k) => k === 'session:session-a', 'playing');
	await page.locator('.mini-open').click();
	await page.locator('.pl-sub', { hasText: 'Session sound' }).waitFor();
});

/** A session of [minutes] with one recording, OBS's sound in from 0 to [upTo] minutes. */
const swapped = (minutes, upTo) => {
	const r = session('a', dec(26, 10, 0), minutes, [['one.mkv', 0, upTo], ['two.mkv', upTo, minutes]], [['c1', 1, 2, 'In'], ['c2', upTo - 1, upTo + 1, 'Across'], ['c3', upTo + 2, upTo + 3, 'Out']]);
	Object.assign(r.obs[0], { swapped: true, alignMs: 20 });
	if (upTo >= minutes) r.obs = [r.obs[0]];
	return [r];
};
const swapLineIn = (page) => page.locator('.rl-sess .swap-line');
const swapSays = (page, words, act) => until(async () => [await swapLineIn(page).locator('.swap-words').textContent(), (await swapLineIn(page).locator('.swap-act').allTextContents()).join()],
	(v) => v[0] === words && v[1] === (act || ''), words);

check('a session with all of OBS’s sound says so, marks it and has the legend', { recordings: swapped(10, 10).map((r) => Object.assign(r, { clips: r.clips.slice(0, 1) })), pc: offline }, async (page) => {
	await keepFor(page, { sound: { a: 70 }, aac: ['one.mkv'] });
	await swapSays(page, 'OBS’s sound is in');
	assert.equal(await page.locator('.sp-wave .obs-mark').count(), 1);
	assert.match(await page.locator('.sp-wave').getAttribute('aria-label'), /OBS sound from 0:00:00 to 0:10:00$/);
	await page.locator('.obs-legend', { hasText: 'OBS sound' }).waitFor();
});

check('OBS’s sound in part says how much, and a copy gone from this browser offers Sync', { recordings: swapped(196, 7), pc: offline }, async (page) => {
	await keepFor(page, { sound: { a: 70 }, aac: ['one.mkv'] });
	await swapSays(page, 'OBS’s sound is in for 7 of 196 min', 'Sync');
	/* the browser's own clearing, not the app's delete (which never takes a copy a session uses) */
	await page.evaluate(async () => { const db = await idb.open(); db.transaction('aac', 'readwrite').objectStore('aac').delete('one.mkv'); });
	await page.reload();
	await tab(page, 'Recordings');
	await swapSays(page, 'OBS’s sound is on the PC', 'Sync');
	assert.equal(await page.locator('.obs-mark').count(), 0);
});

check('each state of the line has its words and button', { recordings: [session('a', dec(26, 10, 0), 10, [['one.mkv', 0, 10]], [['c1', 1, 2, 'Welcome']])] }, async (page, pc) => {
	await connected(page);
	await keepFor(page, { sound: { a: 70 } });
	await until(() => page.evaluate(() => state.link), (l) => l === 'connected', 'connected again');
	await swapSays(page, 'OBS’s sound is on the PC', 'Sync');
	await swapLineIn(page).getByRole('button', { name: 'Sync' }).click();
	await until(() => pc.commands('recording.aac').length, (n) => n === 1, 'asked');
	await swapSays(page, 'Waiting for the PC', 'Cancel');
	await page.evaluate(() => { state.aacJobs['one.mkv'] = { stage: 'copying', percent: 50 }; render(); });
	await swapSays(page, 'Getting OBS’s sound… 60%', 'Cancel');
	await swapLineIn(page).getByRole('button', { name: 'Cancel' }).click();
	await swapSays(page, 'OBS’s sound is on the PC', 'Sync');
	await page.evaluate(() => { failAac('one.mkv', 'error'); });
	await swapSays(page, 'Couldn’t get OBS’s sound', 'Try again');
	await page.evaluate(() => { failAac('one.mkv', 'recording_missing'); });
	await swapSays(page, 'The PC no longer has OBS’s sound', 'Try again');
	await page.evaluate(() => { syncFailed.clear(); syncGone.clear(); aacSizes['one.mkv'] = 1000; });
	for (const [swap, words, act] of [[{ kind: 'after' }, 'OBS’s sound goes in when this session ends'], [{ kind: 'working', pct: 40 }, 'Putting in OBS’s sound… 40%'],
		[{ kind: 'room', needMb: 90 }, 'Not enough room: free 90 MB', 'Try again'], [{ kind: 'failed' }, 'Couldn’t line up OBS’s sound, so it keeps the browser’s', 'Try again'], [null, 'OBS’s sound is on this browser']]) {
		await page.evaluate((s) => { if (s) swapStates['session-a'] = s; else delete swapStates['session-a']; render(); }, swap);
		await swapSays(page, words, act);
	}
});

check('Clip info says whose sound a clip has', { recordings: swapped(20, 10), pc: offline }, async (page) => {
	await keepFor(page, { sound: { a: 70 }, aac: ['one.mkv'] });
	for (const [clip, words, act] of [['In', 'Using OBS’s sound', 0], ['Across', 'Using OBS’s and the browser’s sound', 0], ['Out', 'Using the browser’s sound', 0]]) {
		await page.getByRole('button', { name: new RegExp('^Clip info: ' + clip) }).click();
		const page1 = page.locator('dialog.ci-page');
		await page1.locator('.swap-words', { hasText: words }).waitFor();
		assert.equal(await page1.locator('.swap-words').textContent(), words);
		await page1.getByRole('button', { name: /^(Back|Close)$/ }).filter({ visible: true }).click();
	}
});

check('a search keeps the session’s card with the clips that match', { recordings: [session('a', dec(26, 10, 0), 60, [], [['c1', 5, 6, 'Welcome'], ['c2', 20, 25, 'Sermon']])], pc: offline }, async (page) => {
	await tab(page, 'Recordings');
	await page.getByRole('searchbox').fill('serm');
	await page.getByText('1 of 2 clips', { exact: true }).waitFor();
	assert.equal(await sessCards(page).count(), 1);
	await page.locator('.rl-sess .rl-name').click();
	await until(() => rows(page).count(), (n) => n === 2, 'opened');
});

const video = (pc) => { pc.jobs = [{ id: 'j', file: 'one.mkv', clipId: 'c1', n: 1, title: 'Welcome', state: 'done', created: 1, output: 'C:\\Videos\\Service\\Welcome.mp4', video: { w: 1920, h: 1080, bytes: 398458880 } }]; };
async function clipPage(page) {
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	/* the files are folded in one line until it is opened */
	await page.locator('[data-key=ci-files]').click();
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

/** Puts into the page what the maths' checks share: one analysis of made sound, and what was made of it. */
const analyser = (page) => page.evaluate(() => {
	window.look = (left, right, rate, octaves, count) => {
		const power = Spectrum.sizes(rate).map((n) => Spectrum.power(left, right, new Float64Array(n / 2 + 1)));
		return Spectrum.columns(power, rate, new Float32Array(count), octaves);
	};
	window.sine = (hz, rate, db = 0, n = Spectrum.sizes(rate)[0]) => { const amp = 10 ** (db / 20); return Float32Array.from({ length: n }, (_, i) => amp * Math.sin((2 * Math.PI * hz * i) / rate + 0.7)); };
	window.middle = (j, count) => Spectrum.at((j + 0.5) / count);
});

check('the spectrum’s maths: full scale, one side, silence, half the rate and the fall', {}, async (page) => {
	await analyser(page);
	const got = await page.evaluate(() => {
		const S = Spectrum, columns = 716, out = { rates: [] };
		for (const rate of [8000, 22050, 44100, 48000, 96000, 192000]) {
			const sizes = S.sizes(rate), x = sine(1000, rate), none = new Float32Array(sizes[0]);
			const both = look(x, x, rate, 1 / 12, columns), one = look(x, none, rate, 1 / 12, columns);
			out.rates.push({ rate, sizes, top: Math.max(...both), one: Math.max(...both) - Math.max(...one),
				above: both.every((v, i) => (S.at(i / columns) < rate / 2 ? v > -Infinity || S.at((i + 1) / columns) > rate / 2 : v === -Infinity)) });
		}
		const none = new Float32Array(16384), silent = look(none, none, 48000, 1 / 12, columns);
		out.silent = Math.max(...S.fall(new Float32Array(columns).fill(S.FLOOR), silent, 30, 1));
		out.fall = S.FALLS.map(([rate]) => [60, 120].map((fps) => {
			const l = Float32Array.of(0);
			for (let i = 0; i < fps / 2; i++) S.fall(l, null, rate, 1 / fps);
			return [rate, l[0]];
		}));
		out.rise = S.fall(Float32Array.of(-80), Float32Array.of(-3), 8, 1 / 60)[0];
		return out;
	});
	for (const x of got.rates) {
		assert.ok(Math.abs(x.top) <= 0.1, 'full scale at ' + x.rate + ' reads ' + x.top);
		assert.ok(Math.abs(x.one - 3.0103) < 0.01, 'one side at ' + x.rate + ' is ' + x.one + ' lower');
		assert.ok(x.above, 'nothing above half of ' + x.rate);
	}
	assert.deepEqual(got.rates.map((x) => x.sizes), [[8192, 4096, 2048], [8192, 4096, 2048], [16384, 8192, 4096], [16384, 8192, 4096], [32768, 16384, 8192], [32768, 32768, 16384]]);
	for (const both of got.fall) for (const [rate, db] of both) assert.ok(Math.abs(db - Math.max(-90, -rate / 2)) < 0.001, rate + ' dB a second: ' + db);
	assert.equal(got.rise, -3, 'rises at once');
	assert.equal(got.silent, -90, 'silence is empty');
});

check('a sine reads its true level at its true pitch, at every averaging step, at 44.1 and 48 kHz', {}, async (page) => {
	await analyser(page);
	const got = await page.evaluate(() => {
		const bad = [];
		let level = 0, pitch = 0;
		for (const rate of [44100, 48000]) for (const hz of [31.5, 41.2, 55, 82.4, 110, 220, 331, 440, 650, 1000, 1777, 2637, 5000, 9999, 15000]) {
			const x = sine(hz, rate, -24), power = Spectrum.sizes(rate).map((n) => Spectrum.power(x, x, new Float64Array(n / 2 + 1)));
			for (const count of [400, 1024]) for (const [octaves, name] of Spectrum.AVERAGES) {
				const cols = Spectrum.columns(power, rate, new Float32Array(count), octaves);
				let j = 0;
				for (let i = 1; i < count; i++) if (cols[i] > cols[j]) j = i;
				const off = cols[j] + 24, away = 12 * Math.log2(middle(j, count) / hz), half = (6 * Math.log2(Spectrum.HI / Spectrum.LO)) / count;
				level = Math.max(level, Math.abs(off)); pitch = Math.max(pitch, Math.abs(away));
				if (Math.abs(off) > 0.1 || Math.abs(away) > half + 0.05) bad.push(hz + ' at ' + rate + ', ' + count + ', ' + name + ': ' + off.toFixed(2) + ' dB, ' + away.toFixed(2) + ' semitones');
			}
		}
		return { bad, level, pitch };
	});
	console.log('spectrum sines: worst level error ' + got.level.toFixed(3) + ' dB, worst pitch error ' + got.pitch.toFixed(3) + ' semitones');
	assert.deepEqual(got.bad.slice(0, 12), [], got.bad.length + ' wrong');
});

check('the sine’s level holds where one FFT hands over to the next', {}, async (page) => {
	await analyser(page);
	const got = await page.evaluate(() => {
		let low = 0, high = 0;
		for (const rate of [44100, 48000]) for (const from of [250, 2000]) for (let i = 0; i <= 40; i++) {
			const x = sine(from * 2 ** (i / 40), rate, -24);
			for (const [octaves] of Spectrum.AVERAGES) {
				const off = Math.max(...look(x, x, rate, octaves, 1024)) + 24;
				low = Math.min(low, off); high = Math.max(high, off);
			}
		}
		return { low, high };
	});
	console.log('spectrum cross-over: ' + got.low.toFixed(3) + ' to ' + got.high.toFixed(3) + ' dB');
	assert.ok(got.low >= -0.1 && got.high <= 0.1, JSON.stringify(got));
});

check('one note is a rounded bell, with no flat top', {}, async (page) => {
	await analyser(page);
	const got = await page.evaluate(() => {
		const x = sine(650, 48000, -24), cols = Array.from(look(x, x, 48000, 1 / 3, 1024));
		return { cols, octaves: Math.log2(Spectrum.HI / Spectrum.LO) / 1024 };
	});
	const { cols, octaves } = got, top = Math.max(...cols), peak = cols.indexOf(top);
	/* the bell of a third octave: exp(-pi u^2), u the distance in bands; the band is so much of the frequency */
	const spread = 2 ** (1 / 6) - 2 ** (-1 / 6), u = (db) => Math.sqrt(-Math.log(10 ** (db / 10)) / Math.PI);
	const most = 2 * Math.floor((u(-0.02) * spread) / Math.LN2 / octaves) + 1;
	assert.ok(cols.filter((v) => v > top - 0.02).length <= most && most <= 3, 'at the top: ' + cols.filter((v) => v > top - 0.02).length + ' of ' + most);
	const widths = [-1, 1].map((way) => {
		let i = peak, half = null;
		while (cols[i] > top - 20) {
			assert.ok(cols[i + way] < cols[i], 'falls all the way, column ' + i);
			if (cols[i + way] <= top - 3) half = half ?? Math.abs(i - peak) + (cols[i] - (top - 3)) / (cols[i] - cols[i + way]);
			i += way;
		}
		return half;
	});
	const wide = (widths[0] + widths[1]) * octaves, want = Math.log2((1 + u(-3) * spread) / (1 - u(-3) * spread));
	assert.ok(Math.abs(wide / want - 1) <= 0.1, '3 dB down it is ' + wide + ' of an octave, not ' + want);
});

check('two notes a whole tone apart stand apart at 1/12 octave', {}, async (page) => {
	await analyser(page);
	const got = await page.evaluate(() => [44100, 48000].flatMap((rate) => [400, 1024].map((count) => {
		const a = sine(440, rate, -20), b = sine(493.9, rate, -26.02), x = a.map((v, i) => v + b[i]), cols = look(x, x, rate, 1 / 12, count);
		const at = (hz) => Math.floor(Spectrum.across(hz) * count), near = (hz) => Math.max(...cols.slice(at(hz) - 2, at(hz) + 3));
		return { rate, count, a: near(440), b: near(493.9), dip: Math.min(...cols.slice(at(440), at(493.9) + 1)) };
	})));
	for (const x of got) {
		assert.ok(Math.abs(x.a + 20) <= 0.3 && Math.abs(x.b + 26.02) <= 0.3, JSON.stringify(x));
		assert.ok(x.b - x.dip >= 4, JSON.stringify(x));
	}
});

check('white and pink noise read the power in the band, at 1/3, 1/6 and 1/12 octave', {}, async (page) => {
	await analyser(page);
	const got = await page.evaluate(() => {
		const size = 1 << 21, rate = 48000, rms = 0.1, frames = 120, count = 400, out = [];
		const cos = Float64Array.from({ length: size / 2 }, (_, i) => Math.cos((2 * Math.PI * i) / size)), sin = Float64Array.from({ length: size / 2 }, (_, i) => Math.sin((2 * Math.PI * i) / size));
		for (const kind of ['white', 'pink']) {
			/* made in the frequencies, from 5 Hz to half the rate, then turned into sound by one long transform */
			const re = new Float64Array(size), im = new Float64Array(size);
			let seed = 21;
			for (let k = Math.ceil((5 * size) / rate); k < size / 2; k++) {
				seed = (seed * 16807) % 2147483647;
				const a = kind === 'pink' ? 1 / Math.sqrt(k) : 1, ph = (seed / 2147483647) * 2 * Math.PI;
				re[k] = a * Math.cos(ph); im[k] = a * Math.sin(ph); re[size - k] = re[k]; im[size - k] = -im[k];
			}
			for (let i = 1, j = 0; i < size; i++) {
				let bit = size >> 1;
				for (; j & bit; bit >>= 1) j ^= bit;
				j |= bit;
				if (i < j) { [re[i], re[j]] = [re[j], re[i]]; [im[i], im[j]] = [im[j], im[i]]; }
			}
			for (let len = 2; len <= size; len *= 2) for (let i = 0; i < size; i += len) for (let j = 0; j < len / 2; j++) {
				const c = cos[(j * size) / len], s = sin[(j * size) / len], a = i + j, b = a + len / 2, x = re[b] * c - im[b] * s, y = re[b] * s + im[b] * c;
				re[b] = re[a] - x; im[b] = im[a] - y; re[a] += x; im[a] += y;
			}
			let sq = 0;
			for (let i = 0; i < size; i++) sq += re[i] * re[i];
			const k = rms / Math.sqrt(sq / size), sound = Float32Array.from(re, (v) => v * k);
			const steps = Spectrum.AVERAGES.slice(0, 3), sums = steps.map(() => new Float64Array(count));
			const power = Spectrum.sizes(rate).map((n) => new Float64Array(n / 2 + 1)), cols = new Float32Array(count);
			for (let f = 0; f < frames; f++) {
				const x = sound.subarray(f * 16384, (f + 1) * 16384);
				for (const p of power) Spectrum.power(x, x, p);
				steps.forEach(([octaves], a) => { Spectrum.columns(power, rate, cols, octaves); for (let j = 0; j < count; j++) sums[a][j] += 10 ** (cols[j] / 10); });
			}
			steps.forEach(([octaves, name], a) => {
				for (const hz of [200, 500, 1000, 3000, 8000]) {
					const j = Math.floor(Spectrum.across(hz) * count), f = middle(j, count), band = f * (2 ** (octaves / 2) - 2 ** (-octaves / 2));
					/* the mean square in the band, and a full-scale sine's is a half */
					const share = kind === 'white' ? band / (rate / 2 - 5) : band / f / Math.log(rate / 2 / 5);
					out.push({ kind, name, hz, off: 10 * Math.log10(sums[a][j] / frames) - 10 * Math.log10(2 * rms * rms * share) });
				}
			});
		}
		return out;
	});
	console.log('spectrum noise: worst error ' + Math.max(...got.map((x) => Math.abs(x.off))).toFixed(2) + ' dB');
	assert.deepEqual(got.filter((x) => Math.abs(x.off) > 1), []);
});

check('a frame of the spectrum’s maths allocates nothing, and its time is printed', {}, async (page) => {
	const cdp = await page.context().newCDPSession(page);
	await page.evaluate(() => {
		const S = Spectrum, rate = 48000;
		const sound = Float32Array.from({ length: 16384 }, (_, i) => Math.sin(i / 3) * 0.5 + Math.sin(i / 41) * 0.3), power = S.sizes(rate).map((n) => new Float64Array(n / 2 + 1)), out = new Float32Array(1024);
		window.frames_ = (count, octaves) => { for (let i = 0; i < count; i++) { for (let k = 0; k < 3; k++) S.power(sound, sound, power[k]); S.columns(power, rate, out, octaves ?? (i % 2 ? 1 / 12 : 0)); } };
		window.frames_(600);
	});
	/* the page's clock stands still, so the time is taken here */
	const times = [];
	for (const [octaves, name] of [[1 / 3, '1/3'], [1 / 12, '1/12'], [0, 'Off']]) {
		await page.evaluate((o) => window.frames_(5, o), octaves);
		const from = Date.now();
		await page.evaluate((o) => window.frames_(200, o), octaves);
		times.push(name + ' ' + ((Date.now() - from) / 200).toFixed(2) + ' ms');
	}
	console.log('spectrum: one analysis, 1024 columns: ' + times.join(', '));
	await cdp.send('HeapProfiler.startSampling', { samplingInterval: 256, includeObjectsCollectedByMajorGC: true, includeObjectsCollectedByMinorGC: true });
	await page.evaluate(() => window.frames_(300));
	const { profile } = await cdp.send('HeapProfiler.stopSampling');
	const mine = ['power', 'columns', 'planFor', 'setUp', 'sizes', 'shares', 'sineGain', 'at', 'db'], got = {};
	const walk = (node, inside) => {
		const name = node.callFrame.functionName, now = inside || (mine.includes(name) ? name : null);
		if (now) got[now] = (got[now] || 0) + node.selfSize;
		node.children.forEach((c) => walk(c, now));
	};
	walk(profile.head, null);
	const total = Object.values(got).reduce((a, b) => a + b, 0);
	/* what is left is the engine boxing a number now and then; one array of columns alone would be 4,096 */
	assert.ok(total / 300 < 2000, 'bytes a frame: ' + JSON.stringify(got));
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
		const heard = await until(async () => { await page.clock.runFor(100); return loudest(page); }, (v) => v >= db - 0.5, 'the sine');
		assert.ok(Math.abs(heard - db) <= 0.5, 'read ' + heard);
		await page.evaluate(() => player.pause());
		await until(async () => { await page.clock.runFor(1000); return loudest(page); }, (v) => v === -90, 'fallen to the floor');
		/* the live mix is not in it */
		await page.evaluate(() => { const o = audio.ctx.createOscillator(); o.connect(audio.liveGain); o.start(); player.resume(); player.stopSources(); });
		await page.clock.runFor(1000);
		assert.equal(await loudest(page), -90);
	});
}

check('a saved clip’s sines are read off the player’s spectrum at their true level and pitch', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	/* one on both sides, one only on the left, one only on the right: the line is the mean of both sides' power */
	const tones = [[440, -12, -12], [2637, -20, null], [82.4, null, -18]], want = [[440, -12], [2637, -23.01], [82.4, -21.01]];
	await keepSound(page, 'session-a', { channels: 2, tones });
	await playWelcome(page);
	/* in real time until the longest FFT has nothing but the tones */
	await page.waitForTimeout(1500);
	const read = () => page.evaluate((want) => want.map(([hz]) => {
		const l = Spectrum.levels, n = l.length, at = Math.floor(Spectrum.across(hz) * n);
		let j = at - 8;
		for (let i = j; i <= at + 8; i++) if (l[i] > l[j]) j = i;
		return { db: l[j], semitones: 12 * Math.log2(Spectrum.at((j + 0.5) / n) / hz), half: (6 * Math.log2(Spectrum.HI / Spectrum.LO)) / n };
	}), want);
	const good = (got) => got.every((x, i) => Math.abs(x.db - want[i][1]) <= 0.5 && Math.abs(x.semitones) <= x.half + 0.05);
	const got = await until(async () => { await page.clock.runFor(100); return read(); }, good, 'the three sines');
	console.log('spectrum in the player: ' + got.map((x, i) => want[i][0] + ' Hz ' + x.db.toFixed(2) + ' dB (true ' + want[i][1] + '), ' + x.semitones.toFixed(2) + ' semitones').join('; '));
});

check('Speed is found by the search as spectrum smoothing, slid with the keys, and kept', {}, async (page) => {
	await tab(page, 'Settings');
	await page.getByRole('searchbox').fill('spectrum smoothing');
	await page.clock.runFor(500);
	const speed = page.getByRole('slider', { name: 'Speed' });
	assert.equal(await speed.getAttribute('aria-valuetext'), 'Medium');
	await speed.focus();
	await page.keyboard.press('ArrowLeft');
	await page.keyboard.press('ArrowLeft');
	await until(() => page.evaluate(() => settings.spectrumFall), (v) => v === 8, 'kept');
	assert.equal(await speed.getAttribute('aria-valuetext'), 'Very slow');
	await page.reload();
	await page.getByRole('navigation', { name: 'Main' }).waitFor();
	assert.equal(await page.evaluate(() => settings.spectrumFall), 8);
});

const logSettings = async (page) => {
	await tab(page, 'Settings');
	await page.getByRole('searchbox').fill('troubleshooting');
	await page.clock.runFor(500);
	await page.getByRole('button', { name: /Save the log/ }).waitFor();
	assert.equal(await page.getByRole('button', { name: /Share the log/ }).count(), 0, 'one log button');
};
/** A browser that can share files: what it is asked to share is kept. */
const canShare = (page) => page.evaluate(() => {
	window.shared = [];
	navigator.canShare = () => true;
	navigator.share = async (d) => { window.shared.push(d.files[0].name); };
});

check('Save the log is the one log button; its message sends it', {}, async (page) => {
	await logSettings(page);
	await canShare(page);
	const download = page.waitForEvent('download');
	await page.getByRole('button', { name: /Save the log/ }).click();
	assert.match((await download).suggestedFilename(), /^OBS Director log .*\.txt$/);
	await page.locator('#toast').getByText(/Saved to Downloads as OBS Director log/).waitFor();
	await page.locator('#toast').getByRole('button', { name: 'Send' }).click();
	await until(() => page.evaluate(() => window.shared.length), (n) => n === 1, 'sent');
});

check('Where an installed page cannot download, Save the log hands the file over', {}, async (page) => {
	await page.evaluate(() => {
		Object.defineProperty(navigator, 'userAgent', { get: () => 'iPhone' });
		Object.defineProperty(navigator, 'standalone', { get: () => true });
	});
	await logSettings(page);
	await canShare(page);
	await page.getByRole('button', { name: /Save the log/ }).click();
	await until(() => page.evaluate(() => window.shared), (s) => s.length === 1 && s[0].startsWith('OBS Director log '), 'handed over');
});

for (const [how, share] of [['can’t share files', () => { navigator.canShare = () => false; }],
	['fails to share', () => { navigator.canShare = () => true; navigator.share = async () => { throw new Error('no'); }; }]]) {
	check('An installed iPhone page that ' + how + ' shows the log with Copy', {}, async (page) => {
		await page.evaluate(() => {
			Object.defineProperty(navigator, 'userAgent', { get: () => 'iPhone' });
			Object.defineProperty(navigator, 'standalone', { get: () => true });
			window.copied = [];
			Object.defineProperty(navigator, 'clipboard', { get: () => ({ writeText: async (t) => { window.copied.push(t); } }) });
		});
		await logSettings(page);
		await page.evaluate(share);
		let downloads = 0;
		page.on('download', () => downloads++);
		await page.getByRole('button', { name: /Save the log/ }).click();
		const box = page.getByRole('dialog', { name: 'The log' });
		assert.match(await box.getByRole('textbox').inputValue(), /Written /);
		await box.getByRole('button', { name: 'Copy' }).click();
		await until(() => page.evaluate(() => window.copied), (c) => c.length === 1 && c[0].includes('Written '), 'copied');
		assert.equal(downloads, 0);
		assert.equal(await page.getByText(/Saved to Downloads/).count(), 0);
	});
}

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
/* the full player is opened once the file has a player, as the app does it: opened before, any redraw while the file is still
   being fetched closes it again (there is nothing to show), which a busy machine is slow enough for */
const playFile = (page) => page.evaluate(async () => { await player.playAac('one.mkv'); view.fullPlayer = true; render(); });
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
	await page.locator('[data-key=ci-files]').click();
	await page.locator('.ci-files').getByText('Sound · size not known').waitFor();
});

check('the spectrum reads the clip at its full level, whatever the volume here and the lowering of the mix', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await page.evaluate(() => { settings.duckPct = 100; });
	await keepSound(page, 'session-a');
	await playWelcome(page);
	await page.evaluate(() => audio.setVolume(1));
	const heard = await until(async () => { await page.clock.runFor(100); return loudest(page); }, (v) => v > -20, 'the sine');
	await page.clock.runFor(500);
	assert.ok(Math.abs(await loudest(page)) <= 0.5, 'read ' + heard + ' then ' + await loudest(page));
});

check('the sound is analysed at most 30 times a second, and not at all with the player small', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a');
	await playWelcome(page);
	await until(async () => { await page.clock.runFor(100); return loudest(page); }, (v) => v > -20, 'the sine');
	await page.evaluate(() => { window.looks = 0; const add = Spectrum.power; Spectrum.power = function (...a) { looks++; return add.apply(this, a); }; });
	await page.clock.runFor(2000);
	/* three FFT lengths each time */
	const looks = await page.evaluate(() => looks / 3);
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

check('the panel: one row from 700 wide, 12 from the sides and 8 from the foot, 53 high under a 32 name pill, see-through', { recordings: pair(), pc: denied }, async (page) => {
	await playLoud(page, { width: 1280, height: 720 });
	await fullSpectrum(page);
	const got = await rtaShape(page), { panel, wave, area } = got;
	/* two thirds of the 80 and 50 they were */
	assert.deepEqual([got.two, panel.x, 1280 - panel.right, 720 - panel.bottom, panel.h, wave.h, got.head.h], [false, 12, 12, 8, 53, 48, 48]);
	assert.equal(await page.evaluate(() => getComputedStyle(document.querySelector('.pl-rta-head'), '::before').height), '32px');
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
		const css = (q, part) => getComputedStyle(document.querySelector(q), part);
		/* the name's pill is drawn inside what is touched */
		return { grounds: [css('.pl-rta-panel'), css('.pl-rta-head', '::before')].map((c) => c.backgroundColor), well: css('.pl-rta .pl-seek').backgroundColor,
			edges: ['.pl-rta-title', '.pl-rta-time'].map((q) => css(q).textShadow).concat(['.pl-rta-exit > span', '.pl-rta .pl-five > span', '.pl-rta-hide > span', '.pl-rta .pl-seek-canvas'].map((q) => css(q).filter)) };
	});
	assert.deepEqual(got.grounds, ['rgba(40, 42, 47, 0.4)', 'rgba(40, 42, 47, 0.4)']);
	assert.equal(got.well, 'rgba(0, 0, 0, 0)', 'no darker box behind the waveform');
	for (const e of got.edges) assert.match(e, /rgba\(0, 0, 0, 0\.9\)/);
	/* the ground as it is drawn, with what stands on it taken away: its lightest pixel behind the panel and behind the name */
	const boxes = await page.evaluate(() => {
		/* where the keys and words are; the name's 32 pill is lower than what is touched, and its top edge lies on the 0 dB line */
		const out = [['.pl-rta-panel', 14], ['.pl-rta-head', 17]].map(([q, in_]) => { const r = document.querySelector(q).getBoundingClientRect(); return { x: r.x + 20, y: r.y + in_, width: r.width - 40, height: r.height - 2 * in_ }; });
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
	const edge = (q, part) => page.evaluate(([q, part]) => { const c = getComputedStyle(document.querySelector(q), part); return c.borderTopWidth + ' ' + c.borderTopColor; }, [q, part]);
	/* the pill and the circle are drawn inside what is touched */
	for (const [q, part] of [['.pl-rta-panel'], ['.pl-rta-head', '::before'], ['.pl-rta-show', '::before']]) assert.equal(await edge(q, part), '1px rgb(68, 71, 78)', q);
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
/** Delete clip, from the ⋮ at the top of the clip's page. */
async function deleteClip(info) {
	await info.getByRole('button', { name: 'More for this clip' }).click();
	await info.getByRole('menuitem', { name: 'Delete clip' }).click();
}
/** Clip Studio from the Welcome clip's page (which stays open under it): the list of its projects. */
async function openList(page) {
	if (!await page.locator('dialog.ci-page').count()) { await tab(page, 'Recordings'); await page.getByRole('button', { name: /^Clip info: Welcome/ }).click(); }
	await page.locator('dialog.ci-page').getByRole('button', { name: /^Clip Studio/ }).click();
	await list(page).locator('.pj-h').waitFor();
}
async function openRow(page, name) {
	await list(page).locator('.pj-open', { hasText: name }).click();
	await studio(page).waitFor();
}
/** The editor on a project not stored yet, as a new one was (the browser starts none any more; the editor still can). */
const newEditor = (page, { clip = 'c1', name = 'Project 1' } = {}) => page.evaluate(async ({ clip, name }) => {
	const r = recordings.find((x) => x.clips.some((c) => c.id === clip)), c = r.clips.find((x) => x.id === clip);
	await openStudio(r, c, null, { key: r.file + '|' + c.id + '|' + newId(), name, isNew: true });
}, { clip, name });
/** A saved project of the clip, as the editor first makes one, kept from before. */
async function savedProject(page, { clip = 'c1', name = 'Project 1' } = {}) {
	await newEditor(page, { clip, name });
	await page.evaluate(async () => {
		const at = Date.now();
		await Projects.save(Object.assign({}, document.querySelector('dialog.studio').studio.p, { createdAt: at, updatedAt: at }));
	});
	await studio(page).getByRole('button', { name: 'Close the project' }).click();
	await studio(page).waitFor({ state: 'detached' });
}
/** The page reads what a test put in the database behind its back. */
const seen = (page) => page.evaluate(async () => { await Projects.records(); render(); });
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
	await openNew(page);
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
	await openNew(page);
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
	await Projects.records();
	render();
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
	await seen(page);
	await openList(page);
	assert.match((await rowNames(page))[0], /^Project 1, video/);
	await openRow(page, 'Project 1');
	assert.equal(await page.evaluate(() => document.querySelector('dialog.studio').studio.p.key), 'one.mkv|c1');
});

/* a recording that isn't a session is its own OBS file: its sound's one-per-clip key is the video's too */
const oneFile = () => [{ file: 'one.mkv', startedAt: dec(26, 10, 0), durationMs: MIN, live: false, savedOnPc: null, clips: [{ id: 'c1', startMs: 0, endMs: 15000, note: 'Welcome', number: 1, createdAt: dec(26, 10, 1) }] }];
/** What the older video studio kept for the PC's job: words and a photo. */
const keepOld = (page) => page.evaluate(async () => {
	const c = Object.assign(document.createElement('canvas'), { width: 40, height: 30 });
	c.getContext('2d').fillRect(0, 0, 40, 30);
	const blob = await new Promise((ok) => c.toBlob(ok, 'image/png'));
	await VS.keep('j', { words: [{ id: 'w', kind: 'text', text: 'Long ago', from: 0, to: 4000 }], photos: [{ id: 'ph', blob, look: 'corner', corner: 'tr', size: 'm', from: 0, to: 4000 }] });
	await Projects.records();
	render();
});
const oneCheck = (name, pc, body) => check('Clip Studio: ' + name, { recordings: oneFile(), pc }, async (page, thePc) => {
	await serveVideo(page, 'walk.webm');
	await connected(page);
	await keepSound(page, 'one.mkv', { seconds: 60 });
	await body(page, thePc);
});
/** What is open in the editor, once its video (and with it the old work) is read. */
const inEditor = async (page) => { await until(() => page.evaluate(() => document.querySelector('dialog.studio').studio.S.vlen), (v) => v > 0, 'the video'); return read(page); };
const read = (page) => page.evaluate(() => { const p = document.querySelector('dialog.studio').studio.p; return { key: p.key, kind: p.kind, words: p.words.map((w) => w.text), photos: p.photos.length }; });
const kinds = async (page) => (await rowNames(page)).map((n) => n.split(', ')[1]).sort();
async function deleteRow(page, kind) {
	const row = rowsOf(page).filter({ has: page.locator('.pj-open[aria-label*=", ' + kind + ', "]') });
	await row.locator('.pj-more').click();
	await list(page).getByRole('menuitem', { name: 'Delete project' }).click();
}
/** Undo is let go: what was deleted goes for good. */
const forGood = async (page) => { await page.clock.runFor(61000); await list(page).locator('.undo-snack').waitFor({ state: 'detached' }); };
const oldJob = (page) => page.evaluate(async () => !!(await VS.load('j')));

oneCheck('old video work isn’t hidden by a sound project never changed, under the very same key', withVideo, async (page) => {
	await keepRecords(page, [['one.mkv|c1', released()]]);
	await keepOld(page);
	await openList(page);
	assert.deepEqual(await kinds(page), ['video']);
	await openRow(page, 'Project 1');
	assert.deepEqual(await inEditor(page), { key: 'one.mkv|c1|j', kind: 'video', words: ['Long ago'], photos: 1 });
	await backToList(page);
	assert.equal((await storedKeys(page)).includes('one.mkv|c1'), true, 'the sound project stays');
});

oneCheck('old video work beside a sound project has a row of its own, and neither takes the other along', withVideo, async (page) => {
	await keepRecords(page, [['one.mkv|c1', released({ words: [mine], dirty: true })]]);
	await keepOld(page);
	await openList(page);
	assert.deepEqual(await kinds(page), ['sound', 'video']);
	/* renamed, opened with its words and photo, saved under its own key: still one row */
	await rowsOf(page).filter({ has: page.locator('.pj-open[aria-label*=", video, "]') }).locator('.pj-more').click();
	await list(page).getByRole('menuitem', { name: 'Rename' }).click();
	await page.getByRole('textbox', { name: 'Project name' }).fill('From before');
	await page.keyboard.press('Enter');
	await list(page).locator('.pj-open', { hasText: 'From before' }).waitFor();
	await openRow(page, 'From before');
	assert.deepEqual(await inEditor(page), { key: 'one.mkv|c1|j', kind: 'video', words: ['Long ago'], photos: 1 });
	await addWords(page, 'Now');
	await backToList(page);
	assert.deepEqual(await kinds(page), ['sound', 'video']);
	assert.deepEqual(await storedKeys(page), ['j', 'one.mkv|c1', 'one.mkv|c1|j']);
	await openRow(page, 'From before');
	assert.deepEqual((await inEditor(page)).words, ['Long ago', 'Now']);
	await backToList(page);
	/* the sound project deleted: Undo brings it back; for good, the video work is untouched */
	await deleteRow(page, 'sound');
	await until(() => kinds(page), (k) => k.join() === 'video', 'gone from the list');
	await list(page).getByRole('button', { name: 'Undo' }).click();
	await until(() => rowsOf(page).count(), (n) => n === 2, 'back');
	await deleteRow(page, 'sound');
	await forGood(page);
	assert.deepEqual(await kinds(page), ['video']);
	assert.deepEqual(await storedKeys(page), ['j', 'one.mkv|c1|j']);
	assert.ok(await oldJob(page));
});

oneCheck('the old video work’s own row deletes, with Undo, without touching the sound project', withVideo, async (page) => {
	await keepRecords(page, [['one.mkv|c1', released({ words: [mine], dirty: true })]]);
	await keepOld(page);
	await openList(page);
	await deleteRow(page, 'video');
	await until(() => kinds(page), (k) => k.join() === 'sound', 'gone from the list');
	await list(page).getByRole('button', { name: 'Undo' }).click();
	await until(() => rowsOf(page).count(), (n) => n === 2, 'back');
	await deleteRow(page, 'video');
	await forGood(page);
	assert.deepEqual(await storedKeys(page), ['one.mkv|c1']);
	assert.deepEqual(await kinds(page), ['sound']);
});

/** The Welcome clip's page, open. */
async function welcomePage(page) {
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	await page.locator('dialog.ci-page').waitFor();
}
const studioKeyOn = (page) => page.locator('dialog.ci-page').getByRole('button', { name: /^Clip Studio/ });

check('Clip Studio: old video work alone is a way in only once the PC says whose it is', { recordings: oneFile(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'one.mkv', { seconds: 60 });
	await keepOld(page);
	await welcomePage(page);
	assert.equal(await studioKeyOn(page).count(), 0);
	await page.evaluate(() => { booth.jobs = [{ id: 'j', file: 'one.mkv', clipId: 'c1', n: 1, state: 'done', created: 1 }]; render(); });
	await studioKeyOn(page).click();
	await list(page).locator('.pj-row').waitFor();
	assert.deepEqual(await storedKeys(page), ['j']);
});

csCheck('old work of a job the PC no longer has is no way in, and is kept', sound, async (page) => {
	await keepOld(page);
	await welcomePage(page);
	assert.equal(await studioKeyOn(page).count(), 0);
	assert.deepEqual(await storedKeys(page), ['j']);
});

/* ---------------- the Fill key ---------------- */
csCheck('the Fill key is lit while the picture fills the frame, and not as Fit', sound, async (page) => {
	await openNew(page);
	await studio(page).getByRole('tab', { name: 'Canvas' }).click();
	const key = studio(page).locator('.ex-key[data-key="fill"]');
	const look = () => key.evaluate((k) => [k.textContent, k.classList.contains('on'), k.getAttribute('aria-pressed')]);
	assert.deepEqual(await look(), ['Fill', true, 'true']);
	await key.click();
	assert.deepEqual(await look(), ['Fit', false, 'false']);
	await key.click();
	assert.deepEqual(await look(), ['Fill', true, 'true']);
});

csCheck('several projects each keep their own work, the one worked on last first', sound, async (page) => {
	for (const [name, words] of [['Project 1', 'First'], ['Project 2', 'Second']]) {
		await savedProject(page, { name });
		if (!await list(page).count()) await openList(page);
		await until(() => rowsOf(page).filter({ hasText: name }).count(), (n) => n === 1, 'listed');
		await openRow(page, name);
		await addWords(page, words);
		await page.clock.runFor(61000);
		await backToList(page);
	}
	assert.deepEqual((await rowNames(page)).map((n) => n.split(',')[0]), ['Project 2', 'Project 1']);
	/* a new one left without any change isn't kept */
	await newEditor(page, { name: 'Project 3' });
	await studio(page).waitFor();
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

csCheck('a clip’s sound and video projects both open, and are renamed in the editor', withVideo, async (page) => {
	await keepRecords(page, [...worked(), ['one.mkv|c1', releasedVideo({ words: [mine], dirty: true, updatedAt: dec(27, 9, 0) })]]);
	await openList(page);
	await list(page).locator('.pj-open[aria-label*=", sound, "]').click();
	await studio(page).waitFor();
	await addWords(page, 'On the sound');
	await backToList(page);
	await list(page).locator('.pj-open[aria-label*=", video, "]').click();
	await studio(page).waitFor();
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
});

csCheck('Delete project goes at once with Undo, and for good after that', sound, async (page) => {
	await keepRecords(page, worked());
	const remove = async () => { await list(page).getByRole('button', { name: 'More about Project 1' }).click(); await page.getByRole('menuitem', { name: 'Delete project' }).click(); };
	await openList(page);
	await remove();
	await list(page).locator('.pj-row').waitFor({ state: 'detached' });
	await list(page).getByRole('button', { name: 'Undo' }).click();
	await list(page).locator('.pj-row').waitFor();
	await remove();
	await list(page).locator('.pj-row').waitFor({ state: 'detached' });
	assert.deepEqual(await storedKeys(page), ['session-a|c1'], 'still kept while Undo is offered');
	await page.clock.runFor(7000);
	await until(() => storedKeys(page), (k) => !k.length, 'deleted');
	/* the last one: the page closes, and the clip's page under it has no key for it */
	await list(page).waitFor({ state: 'detached' });
	await page.locator('dialog.ci-page').waitFor();
	assert.equal(await studioKeyOn(page).count(), 0);
});

check('Clip Studio: the list opens without the PC, and a video project says why it can’t be opened', { recordings: two(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a', { seconds: 60 });
	await keepRecords(page, [...worked(), ['one.mkv|c1', releasedVideo({ words: [mine], dirty: true })]]);
	await openList(page);
	assert.equal(await rowsOf(page).count(), 2);
	await list(page).locator('.pj-open', { hasText: 'Video' }).click();
	await page.getByText(/Couldn't open the video|Couldn’t open the video/).waitFor();
	assert.equal(await studio(page).count(), 0);
});

csCheck('projects of a clip that still exists are never cleared away', sound, async (page) => {
	await keepRecords(page, [...worked(), ['session-a|c1|abc', released({ name: 'Another', createdAt: dec(27, 8, 0), words: [mine], dirty: true })], ['elsewhere.mkv|c2|x', releasedVideo({ words: [mine] })], ['session-a|gone', released({ dirty: true })]]);
	await page.reload();
	await page.getByRole('navigation', { name: 'Main' }).waitFor();
	await until(() => storedKeys(page), (k) => JSON.stringify(k) === JSON.stringify(['elsewhere.mkv|c2|x', 'session-a|c1', 'session-a|c1|abc']), 'only the gone clip’s is cleared');
});

csCheck('Close on the list goes back to where Clip Studio was opened from, the player too', sound, async (page) => {
	await savedProject(page);
	await playWelcome(page);
	await page.locator('.pl-tool', { hasText: 'Clip Studio' }).click();
	await list(page).locator('.pj-h').waitFor();
	await openRow(page, 'Project 1');
	await backToList(page);
	await closeList(page);
	await page.clock.runFor(1000);
	await page.locator('dialog.pl-page').waitFor();
});

for (const kept of [true, false]) {
	csCheck('Edit audio from a project comes back into it' + (kept ? '' : ', also one not yet kept'), sound, async (page) => {
		if (kept) await openNew(page); else { await savedProject(page, { name: 'Other' }); await openList(page); await newEditor(page); await studio(page).waitFor(); }
		const key = () => page.evaluate(() => document.querySelector('dialog.studio').studio.p.key);
		const there = async () => { await studio(page).getByRole('tab', { name: 'Sound' }).click(); await studio(page).getByRole('button', { name: /^Edit audio/ }).click(); await page.getByRole('button', { name: 'Save as copy' }).waitFor(); await page.getByRole('button', { name: 'Close the editor' }).click(); await studio(page).waitFor(); };
		const first = await key();
		await there();
		assert.equal(await key(), first);
		assert.equal((await storedKeys(page)).length, 1);
		await addWords(page, 'Kept');
		await there();
		assert.equal(await key(), first);
		assert.deepEqual(await wordsIn(page), ['Welcome', 'Kept']);
		await backToList(page);
		assert.equal(await rowsOf(page).count(), kept ? 1 : 2);
	});
}

csCheck('the list is centred and 720 wide at most, and nothing is cut with large text', sound, async (page) => {
	await keepRecords(page, [['session-a|c1|abc', released({ name: 'A long name for the welcome and the notices at Christmas', createdAt: 1, words: [mine], dirty: true })]]);
	await page.setViewportSize({ width: 1280, height: 800 });
	await openList(page);
	const col = await list(page).locator('.pj-col').boundingBox();
	assert.ok(col.width <= 720 && Math.abs(col.x - (1280 - col.width) / 2) < 2, JSON.stringify(col));
	await page.setViewportSize({ width: 360, height: 740 });
	await page.evaluate(() => { document.documentElement.style.fontSize = '32px'; });
	const got = await list(page).evaluate((d) => ({ wide: d.querySelector('.pj-body').scrollWidth <= d.querySelector('.pj-body').clientWidth, lines: [...d.querySelectorAll('.pj-words small')].every((x) => x.scrollWidth <= x.clientWidth + 1),
		keys: ['.pj-more', '.pj-open', '.ex-top button'].map((q) => d.querySelector(q).getBoundingClientRect()).every((r) => r.width >= 48 && r.height >= 48), row: d.querySelector('.pj-row').offsetHeight >= 72 }));
	assert.deepEqual(got, { wide: true, lines: true, keys: true, row: true });
});

/* ---- coming back where it was left, saving, and every way of leaving ---- */

const inStudio = (page) => page.evaluate(() => { const d = document.querySelector('dialog.studio'), p = d.studio.p, S = d.studio.S; return { words: p.words.map((w) => w.text), t: Math.round(S.t), tab: S.tab, pps: Math.round(S.pps * 100) / 100 }; });
/** What is stored of the clip's one project. */
const stored = (page) => page.evaluate(async () => { const all = await Projects.all(); return all.length ? { words: all[0].p.words.map((w) => w.text), music: all[0].p.music && all[0].p.music.name, at: all[0].p.words.map((w) => w.fromMs) } : null; });
/** A saved project, open in the editor over the clip's list. */
const openNew = async (page) => { await savedProject(page); await openList(page); await openRow(page, 'Project 1'); };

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

/* ---------------- the journal: what a page on its way out couldn't get into the database is there all the same ---------------- */

/**
 * The database's writes never finish, as when the page goes before it has had its turn: each is given up at its end
 * ([how] 'abort'), or its answer never comes ('hold': nothing is ever put).
 */
const never = (page, how = 'abort') => page.evaluate((how) => {
	const get = IDBObjectStore.prototype.get;
	IDBObjectStore.prototype.get = function (...a) {
		if (this.name !== 'studio' || this.transaction.mode !== 'readwrite') return get.apply(this, a);
		if (how === 'hold') {
			/* one request after another keeps the transaction open; the one asked for is never answered */
			const store = this, again = () => { get.call(store, 'nothing').onsuccess = again; };
			again();
			return {};
		}
		const q = get.apply(this, a);
		this.transaction.abort();
		return q;
	};
}, how);
const reload = async (page) => { await page.reload(); await page.getByRole('navigation', { name: 'Main' }).waitFor(); };
const notes = (page) => page.evaluate(() => Notes.keys());
const all = (page) => page.evaluate(async () => (await Projects.all()).filter((x) => x.v === 2).map((x) => ({ name: x.p.name, words: x.p.words.map((w) => w.text), photos: x.p.photos.length + x.p.shots.length, blobs: [...x.p.photos, ...x.p.shots].every((y) => y.blob instanceof Blob) })));
/** A project with 'First' in the database, open again. */
async function withFirst(page) {
	await openNew(page);
	await addWords(page, 'First');
	await until(() => all(page), (p) => p.length === 1 && p[0].words.includes('First'), 'stored');
}

for (const how of ['abort', 'hold']) {
	csCheck('words whose write never finishes (' + how + ') are there after a reload', sound, async (page) => {
		await withFirst(page);
		await never(page, how);
		await addWords(page, 'Just done');
		assert.equal((await notes(page)).length, 1, 'noted');
		await reload(page);
		await until(() => all(page), (p) => p[0].words.join() === 'Welcome,First,Just done', 'back');
		assert.deepEqual(await notes(page), [], 'written, and the note gone');
		await openList(page);
		await openRow(page, 'Project 1');
		assert.deepEqual(await wordsIn(page), ['Welcome', 'First', 'Just done']);
		await addWords(page, 'On we go');
		await until(() => all(page), (p) => p[0].words.includes('On we go'), 'saves as ever');
		assert.equal(await page.getByText('This project was changed in another tab').count(), 0);
	});
}

csCheck('a new project that never reached the database comes back, name and all', sound, async (page) => {
	await never(page);
	await newEditor(page);
	await studio(page).waitFor();
	await addWords(page, 'Brand new');
	await studio(page).getByRole('button', { name: 'More' }).click();
	await studio(page).getByRole('menuitem', { name: 'Rename project' }).click();
	await page.getByRole('textbox', { name: 'Project name' }).fill('For Sunday');
	await page.getByRole('button', { name: 'Save', exact: true }).click();
	await reload(page);
	await openList(page);
	assert.deepEqual((await rowNames(page)).map((n) => n.split(', ')[0]), ['For Sunday']);
	await openRow(page, 'For Sunday');
	assert.deepEqual(await wordsIn(page), ['Welcome', 'Brand new']);
});

csCheck('a photo already stored stays with the new words; one that was never stored is left out, not shown broken', sound, async (page) => {
	const photo = async (name) => {
		const bytes = Buffer.from(await page.evaluate(() => Object.assign(document.createElement('canvas'), { width: 8, height: 8 }).toDataURL('image/png').split(',')[1]), 'base64');
		const chooser = page.waitForEvent('filechooser');
		await studio(page).getByRole('button', { name: 'Add photos', exact: true }).first().click();
		await (await chooser).setFiles({ name, mimeType: 'image/png', buffer: bytes });
	};
	await withFirst(page);
	await studio(page).getByRole('tab', { name: 'Picture' }).click();
	await photo('one.png');
	await until(() => all(page), (p) => p[0].photos === 1, 'the photo stored');
	await studio(page).getByRole('button', { name: /^Done/ }).click().catch(() => {});
	await never(page);
	await addWords(page, 'After the photo');
	await studio(page).getByRole('tab', { name: 'Picture' }).click();
	await photo('two.png');
	await until(() => page.evaluate(() => document.querySelector('dialog.studio').studio.p.shots.length), (n) => n === 2, 'the second shown');
	await reload(page);
	await until(() => all(page), (p) => p[0].words.includes('After the photo'), 'back');
	assert.deepEqual((await all(page)).map((p) => [p.photos, p.blobs]), [[1, true]]);
});

csCheck('a note never brings back a project deleted for good in another tab, or goes over what that tab wrote', sound, async (page) => {
	await withFirst(page);
	await never(page);
	await addWords(page, 'Never stored');
	const [key] = await notes(page);
	const two = await page.context().newPage();
	await two.goto(`http://${HOST}/nothing`).catch(() => {});
	await two.goto(`http://${HOST}/`);
	await two.getByRole('navigation', { name: 'Main' }).waitFor();
	/* the other tab's own start wrote what was noted; then it is deleted there, and this page types on */
	await until(() => notes(two), (n) => !n.length, 'recovered by the other tab');
	await two.evaluate((key) => Projects.delete(key), key);
	await addWords(page, 'Typed after it was deleted');
	await reload(page);
	assert.deepEqual(await all(page), []);
	assert.deepEqual(await notes(page), []);

	/* and one written elsewhere since stays */
	await page.evaluate(async () => {
		await Projects.save({ key: 'session-a|c1|w', kind: 'sound', name: 'Theirs', updatedAt: 2000, parts: [], words: [], shots: [], photos: [] });
		Notes.put({ key: 'session-a|c1|w', kind: 'sound', name: 'Mine', updatedAt: 3000, parts: [], words: [], shots: [], photos: [] }, { seen: [1000], had: true });
		/* one of a clip that is no more, and one that isn't readable */
		Notes.put({ key: 'session-a|gone|x', kind: 'sound', updatedAt: 1, parts: [], words: [], shots: [], photos: [] });
		store.set('studioNote:session-a|c1|bad', { p: 'nonsense' });
		/* one never stored, deleted all the same */
		await Projects.delete('session-a|c1|t');
		Notes.put({ key: 'session-a|c1|t', kind: 'sound', name: 'Deleted', updatedAt: 1, parts: [], words: [], shots: [], photos: [] });
	});
	assert.deepEqual((await all(page)).map((p) => p.name), ['Theirs']);
	assert.deepEqual(await notes(page), []);
});

csCheck('with localStorage full or blocked, saving works as it did', sound, async (page) => {
	await savedProject(page);
	await openList(page);
	await page.evaluate(() => {
		const set = Storage.prototype.setItem;
		Storage.prototype.setItem = function (k, v) { if (k.includes('studio')) throw new DOMException('full', 'QuotaExceededError'); return set.call(this, k, v); };
	});
	await openRow(page, 'Project 1');
	await addWords(page, 'No room');
	await backToList(page);
	assert.deepEqual((await all(page)).map((p) => p.words), [['Welcome', 'No room']]);
	assert.deepEqual(await notes(page), []);
	await reload(page);
	assert.equal((await all(page)).length, 1);
});

csCheck('the bottom bar fits 320 wide with large text, and is as it was elsewhere', sound, async (page) => {
	await openNew(page);
	const look = () => page.evaluate(() => {
		const d = document.querySelector('dialog.studio'), labels = Array.from(d.querySelectorAll('.cs-tabs-host .ex-tab-l'));
		d.scrollLeft = 99;
		return { aside: d.scrollLeft, over: d.scrollWidth > d.clientWidth, cut: labels.filter((l) => l.scrollWidth > l.clientWidth + 1 || l.scrollHeight > l.clientHeight + 1).map((l) => l.textContent), size: parseFloat(getComputedStyle(labels[0]).fontSize), bar: d.querySelector('.ex-tabs').offsetHeight };
	});
	for (const [width, font, size] of [[412, '', 12], [320, '', 12], [390, '32px', 23.985], [320, '32px', 19.68]]) {
		await page.setViewportSize({ width, height: 800 });
		await page.evaluate((f) => { document.documentElement.style.fontSize = f; }, font);
		await studio(page).getByRole('tab', { name: 'Trim' }).click();
		await studio(page).getByRole('tab', { name: 'Canvas' }).click();
		const got = await look(), said = width + ' ' + font + ' ' + JSON.stringify(got);
		assert.deepEqual([got.aside, got.over, got.cut], [0, false, []], said);
		assert.ok(Math.abs(got.size - size) < 0.1, said);
		if (!font) assert.equal(got.bar, 60, said);
	}
});

for (const junk of ['null', '{}', '"abc"', '[null]', '{"session-a|c1|zz":"abc"}']) {
	csCheck('junk in localStorage (' + junk + ') stops nothing: a project saves and closes', sound, async (page) => {
		await page.evaluate((junk) => { for (const k of ['studioGone', 'studioDrafts', 'studioNote:session-a|c1|zz']) localStorage.setItem('obsdirector.' + k, junk); }, junk);
		await openNew(page);
		await addWords(page, 'Still saved');
		await backToList(page);
		assert.deepEqual((await all(page)).map((p) => p.words), [['Welcome', 'Still saved']]);
		assert.deepEqual(await notes(page), []);
		await openRow(page, 'Project 1');
		assert.deepEqual(await wordsIn(page), ['Welcome', 'Still saved']);
	});
}

csCheck('work waiting to be written isn’t written back once another tab has deleted the project', sound, async (page) => {
	await withFirst(page);
	await full(page);
	await addWords(page, 'Waiting');
	await until(() => page.evaluate(() => Projects.unsaved.size), (n) => n === 1, 'waiting to be written');
	const key = await page.evaluate(() => [...Projects.unsaved.keys()][0]);
	await backToList(page);
	const two = await secondTab(page);
	await two.evaluate((key) => Projects.delete(key), key);
	await two.close();
	await page.evaluate(() => { window.full = false; });
	/* what waits is tried again, as the list does when it is read (it may have closed itself: nothing left) */
	await page.evaluate(() => Projects.retry());
	await until(() => page.evaluate(() => Projects.unsaved.size), (n) => !n, 'let go');
	assert.deepEqual(await all(page), []);
	assert.equal(await page.evaluate((key) => Notes.isGone(key), key), true, 'still known to be deleted');
	await page.evaluate((key) => Projects.patch(key, (p) => p || { key, kind: 'sound', name: 'Back', updatedAt: Date.now(), parts: [], words: [], shots: [], photos: [] }), key);
	assert.deepEqual(await all(page), [], 'nor by a later change');
});

for (const [age, at] of [['newer', 5000], ['older', 1500]]) {
	csCheck('a note that gives way to a ' + age + ' version from another tab is said', sound, async (page) => {
		await page.evaluate(async (at) => {
			await Projects.save({ key: 'session-a|c1|w', kind: 'sound', name: 'Theirs', updatedAt: at, parts: [], words: [], shots: [], photos: [] });
			Notes.put({ key: 'session-a|c1|w', kind: 'sound', name: 'Mine', updatedAt: 3000, parts: [], words: [], shots: [], photos: [] }, { seen: [1000], had: true });
		}, at);
		assert.equal(await page.getByText('This project was changed in another tab').count(), 0);
		assert.deepEqual((await all(page)).map((p) => p.name), ['Theirs']);
		await page.getByText('This project was changed in another tab').first().waitFor();
	});
}

const twoJobs = (pc) => { withVideo(pc); pc.jobs.push(Object.assign({}, pc.jobs[0], { id: 'j2', created: 2 })); };
csCheck('two older records of one clip have a row each, and deleting one keeps the other', twoJobs, async (page) => {
	await page.evaluate(async () => { for (const [job, text] of [['j', 'First job'], ['j2', 'Second job']]) await VS.keep(job, { words: [{ id: 'w', kind: 'text', text, from: 0, to: 4000 }], photos: [] }); });
	await seen(page);
	await openList(page);
	assert.equal(await rowsOf(page).count(), 2);
	const opened = [];
	for (const name of ['Project 1', 'Project 2']) {
		await openRow(page, name);
		opened.push(await page.evaluate(() => document.querySelector('dialog.studio').studio.p.key));
		await backToList(page);
	}
	assert.deepEqual(opened.sort(), ['one.mkv|c1|j', 'one.mkv|c1|j2']);
	await rowsOf(page).filter({ hasText: 'Project 1' }).locator('.pj-more').click();
	await list(page).getByRole('menuitem', { name: 'Delete project' }).click();
	await page.clock.runFor(61000);
	await list(page).locator('.undo-snack').waitFor({ state: 'detached' });
	await until(() => rowsOf(page).count(), (n) => n === 1, 'one left');
	assert.equal(await page.evaluate(async () => (await Projects.records()).filter((x) => x.v !== 2).length), 1);
});

csCheck('two older records a video project under the old key has taken in stay on its one row', twoJobs, async (page) => {
	await keepRecords(page, [['one.mkv|c1', releasedVideo({ words: [mine], dirty: true })]]);
	await page.evaluate(async () => { for (const job of ['j', 'j2']) await VS.keep(job, { words: [{ id: 'w', kind: 'text', text: job, from: 0, to: 4000 }], photos: [] }); });
	await openList(page);
	assert.equal(await rowsOf(page).count(), 1);
});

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
		assert.deepEqual((await kept1(page)).map((k) => [k.shots, k.music]), [[0, null]]);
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
	const remove = async () => { await list(page).getByRole('button', { name: 'More about Project 1' }).click(); await page.getByRole('menuitem', { name: 'Delete project' }).click(); await list(page).locator('.pj-row').waitFor({ state: 'detached' }); };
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
	await full(page);
	await newEditor(page);
	await studio(page).waitFor();
	await addWords(page, 'Waiting');
	/* with the words: an earlier copy without them can be waiting first */
	await until(() => page.evaluate(() => [...Projects.unsaved.values()].some((p) => (p.words || []).some((w) => w.text === 'Waiting'))), Boolean, 'waiting to be written');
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
		/* read as it is stored: that tab never saw what was still waiting here */
		const [x] = await Projects.records(), db = await idb.open();
		const p = Object.assign({}, x.p, { words: x.p.words.concat([Object.assign({}, x.p.words[0], { id: 'n', text: 'Newer' })]), updatedAt: Date.now() + 1000 });
		await new Promise((res) => { const tx = db.transaction('studio', 'readwrite'); tx.objectStore('studio').put({ job: x.job, v: 2, at: Date.now(), p }); tx.oncomplete = res; });
	});
	assert.deepEqual(await page.evaluate(listed), ['Welcome,Old,Newer']);
	const key = await page.evaluate(async () => (await Projects.all())[0].job);
	assert.equal(await page.evaluate(async (key) => (await Projects.load(key)).words.map((w) => w.text).join(), key), 'Welcome,Old,Newer');
	assert.deepEqual(await page.evaluate(() => Notes.keys()), [], 'its note was older, and is gone');
});

/* ---------------- Track subject ---------------- */

/** The stand-in PC sends this video (tests/web/media) for every clip's video, in parts as a browser asks. */
const serveVideo = (page, name) => page.context().route('**/video/**', (route) => {
	const file = fs.readFileSync(path.join(__dirname, 'media', name)), range = route.request().headers().range, from = Number((range || 'bytes=0-').slice(6).split('-')[0]);
	return route.fulfill({ status: range ? 206 : 200, body: file.subarray(from), headers: Object.assign({ 'Content-Type': 'video/webm', 'Accept-Ranges': 'bytes', 'Content-Length': String(file.length - from) }, range ? { 'Content-Range': 'bytes ' + from + '-' + (file.length - 1) + '/' + file.length } : {}) });
});
const videoClip = () => [session('a', dec(26, 10, 0), 1, [['one.mkv', 0, 1]], [['c1', 0, 8 / 60, 'Welcome']])];
const tracking = (page) => page.evaluate(() => { const d = document.querySelector('dialog.studio'), p = d.studio.p; return { track: p.track, follows: p.follows.length, label: d.querySelector('.cs-tracking').hidden ? '' : d.querySelector('.cs-tracking').textContent, finding: d.querySelector('.cs-finding').hidden ? '' : d.querySelector('.cs-finding-row span').textContent, undo: d.studio.steps()[0] }; });
const trackKey = (page) => studio(page).getByRole('button', { name: /^Track subject/ });
const trackCheck = (name, media, body) => check('Track subject: ' + name, { recordings: videoClip(), pc: withVideo }, async (page, pc) => {
	await serveVideo(page, media);
	await connected(page);
	await keepSound(page, 'session-a');
	await keepRecords(page, [['one.mkv|c1|p', releasedVideo({ name: 'Project 1' })]]);
	await openList(page);
	await openRow(page, 'Project 1');
	await until(() => page.evaluate(() => document.querySelector('dialog.studio').studio.S.vlen), (v) => v > 0, 'the video');
	await studio(page).getByRole('tab', { name: 'Canvas' }).click();
	await body(page, pc);
});
const shape = (page, name) => studio(page).getByRole('button', { name: 'Shape ' + name }).click();
const until20 = async (page, read, ok, what) => { for (let i = 0; i < 3; i++) { try { return await until(read, ok, what); } catch (e) { if (i === 2) throw e; } } return null; };
/** Until what the parts use has been looked through. */
const found = (page) => until20(page, () => page.evaluate(() => { const S = document.querySelector('dialog.studio').studio.S; return !!S.known && S.finding == null && S.known.covered.some((c) => c[1] > 3000); }), Boolean, 'looked through');
/** Moves the playhead to [ms] and waits for the picture there. */
async function at(page, ms) {
	await page.evaluate((ms) => { const d = document.querySelector('dialog.studio').studio; d.S.t = ms; document.querySelector('dialog.studio .cs-tl-canvas').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true })); d.S.t = ms; }, ms - 1000);
	await page.waitForTimeout(400);
}

trackCheck('where the whole picture shows it says why, else it is on as one Undo step and stays with the project', 'walk.webm', async (page) => {
	await trackKey(page).click();
	await page.getByText('The whole picture shows, so there is nothing to follow. Choose another shape, or Fill.').first().waitFor();
	assert.equal((await tracking(page)).track, false);
	await shape(page, '9:16');
	await studio(page).getByRole('button', { name: /^Fill the frame/ }).click();
	await trackKey(page).click();
	assert.equal((await tracking(page)).track, false, 'Fit shows it all');
	await studio(page).getByRole('button', { name: /^Fit the whole picture/ }).click();
	const steps = (await tracking(page)).undo;
	await trackKey(page).click();
	await until(() => tracking(page), (t) => t.track && t.label === 'Tracking', 'on');
	assert.equal((await tracking(page)).undo, steps + 1, 'one step');
	assert.deepEqual(await trackKey(page).evaluate((k) => [k.getAttribute('aria-label'), k.getAttribute('aria-pressed')]), ['Track subject: on', 'true']);
	await found(page);
	await studio(page).getByRole('button', { name: 'Undo' }).click();
	await until(() => tracking(page), (t) => !t.track && !t.label, 'off');
	await studio(page).getByRole('button', { name: 'Redo' }).click();
	await backToList(page);
	await openRow(page, 'Project 1');
	await until(() => tracking(page), (t) => t.track && t.label === 'Tracking', 'still on');
});

check('Track subject: a sound project has no key, and one kept before has it off', { recordings: videoClip(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a');
	await keepRecords(page, worked());
	await openList(page);
	await openRow(page, 'Project 1');
	await studio(page).getByRole('tab', { name: 'Canvas' }).click();
	assert.equal(await trackKey(page).count(), 0);
	assert.equal(await studio(page).locator('.cs-shapes').evaluate((bar) => Array.from(bar.children, (k) => (k.matches('.cs-line') ? '|' : k.textContent)).join()), 'Fill,|,9:16,3:4,1:1,4:3,16:9');
	assert.deepEqual(await page.evaluate(() => { const p = document.querySelector('dialog.studio').studio.p; return [p.track, p.follows]; }), [false, []]);
});

trackCheck('the Canvas keys have one height, one line of icons and an even gap, also with large text and 320 wide', 'walk.webm', async (page) => {
	const row = () => page.evaluate(() => {
		const bar = document.querySelector('dialog.studio .cs-shapes'), keys = Array.from(bar.querySelectorAll('.ex-key')), r = keys.map((k) => k.getBoundingClientRect()), round = (v) => Math.round(v * 2) / 2;
		return { fit: bar.classList.contains('fit'), count: keys.length, heights: new Set(r.map((x) => round(x.height))).size, icons: new Set(keys.map((k) => { const i = k.firstElementChild.getBoundingClientRect(); return Math.round(i.top + i.height / 2); })).size, labels: new Set(keys.map((k) => round(k.lastElementChild.getBoundingClientRect().top))).size,
			gaps: new Set(r.slice(1).flatMap((x, i) => (keys[i].nextElementSibling === keys[i + 1] ? [round(x.left - r[i].right)] : []))).size, cut: r.some((x, i) => keys[i].scrollHeight > x.height + 1), over: bar.scrollWidth > bar.clientWidth + 1, page: document.documentElement.scrollWidth > innerWidth };
	});
	const even = { count: 8, heights: 1, icons: 1, labels: 1, gaps: 1, cut: false, page: false };
	const redraw = async () => { await studio(page).getByRole('tab', { name: 'Trim' }).click(); await studio(page).getByRole('tab', { name: 'Canvas' }).click(); };
	for (const [width, font, fit] of [[1280, '', true], [640, '', true], [390, '', false], [320, '', false], [640, '32px', false], [320, '32px', false]]) {
		await page.setViewportSize({ width, height: 760 });
		await page.evaluate((f) => { document.documentElement.style.fontSize = f; }, font);
		await redraw();
		const got = await row();
		assert.deepEqual(got, Object.assign({ fit, over: !fit }, even), width + ' ' + font);
		/* what isn't a shape is first, then the line, and both are in sight as the row opens */
		const order = await page.evaluate(() => { const bar = document.querySelector('dialog.studio .cs-shapes'), line = bar.querySelector('.cs-line'), box = line.getBoundingClientRect(), of = getComputedStyle(line);
			return { names: Array.from(bar.children, (k) => (k === line ? '|' : k.lastElementChild.textContent)).join(), hidden: line.getAttribute('aria-hidden'), size: [box.width, box.height], left: box.left >= 0 && box.right <= innerWidth, scrolled: bar.scrollLeft }; });
		if (width >= 390 && !font) assert.ok(order.left, 'the line is in sight at ' + width);
		assert.deepEqual([order.names, order.hidden, order.size, order.scrolled], ['Fill,Track subject,|,As filmed,9:16,3:4,1:1,4:3,16:9', 'true', [1, 32], 0], width + ' ' + font);
		if (!fit) { await trackKey(page).scrollIntoViewIfNeeded(); await trackKey(page).click({ trial: true }); }
	}
	/* a choice further along leaves the row where it was */
	await page.setViewportSize({ width: 320, height: 760 });
	await page.evaluate(() => { document.documentElement.style.fontSize = ''; });
	await redraw();
	await shape(page, '16:9');
	assert.ok(await page.evaluate(() => document.querySelector('dialog.studio .cs-shapes').scrollLeft > 0));
	await shape(page, '3:4');
	assert.deepEqual(await page.evaluate(() => { const p = document.querySelector('dialog.studio').studio; return [p.p.shape, Studio.size(p.p.shape, false), Studio.size(p.p.shape, true)]; }), ['portrait', { w: 1080, h: 1440, bitrate: 7e6 }, { w: 720, h: 960, bitrate: 1.3e6 }]);
});

trackCheck('the looking shows how far it is, and Stop turns it off', 'walk.webm', async (page) => {
	await shape(page, '9:16');
	await page.evaluate(() => loadTracking());
	await page.evaluate(() => { SubjectTrack.find = (source, { onProgress, signal, need }) => new Promise((ok) => { window.asked = need; onProgress(0.42, [], []); signal.addEventListener('abort', () => ok({ looks: [], covered: [], done: false })); }); });
	await trackKey(page).click();
	await until(() => tracking(page), (t) => t.finding === 'Finding the person · 42%', 'the line');
	assert.deepEqual(await page.evaluate(() => window.asked), [[0, 8500]], 'only what the parts use, a little more');
	await studio(page).getByRole('button', { name: 'Stop', exact: true }).click();
	/* the picture, with its label, is drawn again at the next frame */
	await until(() => tracking(page), (t) => !t.track && !t.finding && !t.label, 'off');
});

trackCheck('a new finding that changes the path moves the preview there smoothly, not at once', 'walk.webm', async (page) => {
	await shape(page, '9:16');
	await page.evaluate(() => loadTracking());
	await page.evaluate(() => {
		SubjectTrack.find = (source, { onProgress, signal }) => new Promise((ok) => {
			window.say = (x) => onProgress(0.5, Array.from({ length: 41 }, (_, i) => ({ t: i * 200, boxes: [{ x: x - 0.05, y: 0.25, w: 0.1, h: 0.5, score: 0.9 }] })), [[0, 8000]]);
			signal.addEventListener('abort', () => ok({ looks: [], covered: [], done: false }));
		});
		/* where the preview draws the video, across */
		const draw = CanvasRenderingContext2D.prototype.drawImage, prev = document.querySelector('dialog.studio .cs-canvas');
		window.drawn = [];
		CanvasRenderingContext2D.prototype.drawImage = function (img, x) { if (this.canvas === prev && img instanceof HTMLVideoElement) window.drawn.push(x / this.canvas.width); return draw.apply(this, arguments); };
	});
	await trackKey(page).click();
	await until(() => page.evaluate(() => !!window.say), Boolean, 'looking');
	const move = async (x) => {
		await page.waitForTimeout(1100); // the path is worked out again once a second
		await page.evaluate((x) => { window.drawn.length = 0; window.say(x); }, x);
		await page.waitForTimeout(900);
		return page.evaluate(() => window.drawn.slice());
	};
	await move(0.75);
	const got = await move(0.25), from = got[0], to = got[got.length - 1];
	assert.ok(Math.abs(to - from) > 0.5, 'it moved: ' + from + ' to ' + to);
	assert.ok(got.filter((v) => Math.abs(v - from) > 0.05 && Math.abs(v - to) > 0.05).length >= 3, 'by way of places between: ' + got.join(' '));
});

trackCheck('an export whose finding fails says the export stopped, not that the middle is shown', 'walk.webm', async (page) => {
	await shape(page, '9:16');
	await page.evaluate(() => loadTracking());
	await page.evaluate(() => { SubjectTrack.find = () => new Promise((ok, no) => { window.breakIt = () => no(new Error('broken')); }); });
	await trackKey(page).click();
	await studio(page).getByRole('button', { name: 'Export', exact: true }).click();
	await studio(page).getByRole('button', { name: 'Export video' }).click();
	await until(() => page.evaluate(() => !!window.breakIt), Boolean, 'looking');
	await page.evaluate(() => window.breakIt());
	await page.getByText('Export stopped. Track subject was turned off.', { exact: true }).waitFor();
	await studio(page).getByText('The export didn’t finish, so nothing was saved.').waitFor();
	assert.equal(await page.getByText('The middle is shown.').count(), 0);
});

/** Workers that load (unless [silent]) and then never answer; what became of them and of the pictures taken. */
const deafWorkers = (page, silent) => page.evaluate((silent) => {
	window.deaf = { made: 0, ended: 0, taken: 0, handed: 0, closed: 0 };
	window.Worker = class {
		constructor() { deaf.made++; }
		postMessage(m) { if (m.picture) deaf.handed++; else if (!silent) setTimeout(() => this.onmessage({ data: { ready: true } })); }
		terminate() { deaf.ended++; }
	};
	const take = window.createImageBitmap, close = ImageBitmap.prototype.close;
	window.createImageBitmap = (...a) => take(...a).then((b) => { deaf.taken++; return b; });
	ImageBitmap.prototype.close = function () { deaf.closed++; return close.call(this); };
}, silent);
const finding = (page, how) => page.evaluate(async (how) => {
	const abort = new AbortController();
	if (how === 'stop') setTimeout(() => abort.abort(), 1500);
	const source = { url: '/video/t', name: 'deaf-' + how, size: 1 };
	const limits = how === 'stop' ? {} : { quietMs: 1500, loadMs: 1500 };
	const end = SubjectTrack.find(source, Object.assign({ signal: abort.signal }, limits)).then((got) => 'done ' + got.done, (e) => e.message);
	const said = await Promise.race([end, new Promise((ok) => setTimeout(() => ok('still waiting'), 8000))]);
	await new Promise((ok) => setTimeout(ok, 300));
	return Object.assign({ said }, deaf);
}, how);
for (const [what, silent, how] of [['while loading', true, 'load'], ['on a picture', false, 'picture'], ['and Stop is pressed', false, 'stop']]) {
	trackCheck('a finder that never answers ' + what + ' ends, with its workers and pictures let go', 'walk.webm', async (page) => {
		await page.evaluate(() => loadTracking());
		await deafWorkers(page, silent);
		const got = await finding(page, how);
		assert.equal(got.said, how === 'stop' ? 'done false' : 'The person finder stopped answering.', JSON.stringify(got));
		assert.equal(got.ended, got.made);
		assert.equal(got.closed, got.taken - got.handed, 'every picture not handed over is closed: ' + JSON.stringify(got));
	});
}

trackCheck('a video with nobody in it says so and turns it off', 'empty.webm', async (page) => {
	await shape(page, '9:16');
	await trackKey(page).click();
	/* the real finder looks through the whole video first: slow on a busy machine */
	await page.getByText('No person found in this video. The middle is shown.').first().waitFor({ timeout: 60000 });
	assert.equal((await tracking(page)).track, false);
});

trackCheck('where the person can’t be found the label says so, with the stretch marked', 'leaves.webm', async (page) => {
	await shape(page, '9:16');
	await trackKey(page).click();
	await until(() => tracking(page), (t) => t.track, 'on');
	await found(page);
	await at(page, 1000);
	await until(() => tracking(page), (t) => t.label === 'Tracking', 'there');
	await at(page, 6000);
	await until(() => tracking(page), (t) => t.label === 'Not found here', 'gone');
	const spans = await page.evaluate(() => SubjectTrack.lostSpans(document.querySelector('dialog.studio').studio.p.parts, SubjectTrack.planTrack({ looks: [], covered: [[0, 8000]], width: 1280, height: 720 }, 9, 16)));
	assert.equal(spans.length, 1);
});

trackCheck('a tap on another person follows them; a tap on nobody does what it did', 'two.webm', async (page) => {
	await shape(page, '9:16');
	await trackKey(page).click();
	await until(() => tracking(page), (t) => t.track, 'on');
	await found(page);
	/* 4:3 of this video is three quarters of it: the first person is followed, the other is at its right side */
	await shape(page, '4:3');
	await at(page, 1000);
	const canvas = studio(page).locator('.cs-canvas'), box = await canvas.boundingBox();
	const middle = () => page.evaluate(() => SubjectTrack.planTrack(document.querySelector('dialog.studio').studio.S.known, 4, 3, document.querySelector('dialog.studio').studio.p.follows).path.at(3000).x);
	const before = await middle(), steps = (await tracking(page)).undo;
	/* the one tapped is then looked for again, from their part on */
	await page.evaluate(() => { const find = SubjectTrack.find; window.again = []; SubjectTrack.find = async (source, how) => { const got = await find(source, how); if (how.tap) window.again.push({ from: how.need[0][0], runs: got.runs, done: got.done }); return got; }; });
	await canvas.click({ position: { x: box.width * 0.92, y: box.height * 0.48 } });
	await page.getByText('Following this person').first().waitFor();
	assert.deepEqual(await tracking(page).then((t) => [t.follows, t.undo]), [1, steps + 1]);
	assert.ok((await middle()) > before + 0.05, 'the crop goes over to them');
	const again = await until(() => page.evaluate(() => window.again), (a) => a.length > 0, 'looked for again', 60000);
	assert.ok(again[0].done && again[0].runs > 0, JSON.stringify(again));
	/* and an empty part of the picture plays, as before */
	await canvas.click({ position: { x: box.width * 0.05, y: box.height * 0.05 } });
	await until(() => page.evaluate(() => document.querySelector('dialog.studio').studio.S.playing), Boolean, 'plays');
});

/** The finished video's frames: where the figure's dark clothes are in each (rows of head and shoulders), as shares of the width. */
const framesOf = (page) => page.evaluate(async () => {
	const blob = window.made, v = document.createElement('video');
	v.muted = true; v.src = URL.createObjectURL(blob);
	await new Promise((ok) => v.addEventListener('loadeddata', ok, { once: true }));
	if (!isFinite(v.duration)) { await new Promise((ok) => { v.addEventListener('seeked', ok, { once: true }); v.currentTime = 1e9; }); }
	const out = [], length = v.duration, c = document.createElement('canvas');
	c.width = 108; c.height = 192;
	const g = c.getContext('2d', { willReadFrequently: true });
	for (let t = 0.3; t < length - 0.2; t += 0.4) {
		await new Promise((ok) => { v.addEventListener('seeked', ok, { once: true }); v.currentTime = t; });
		g.drawImage(v, 0, 0, 108, 192);
		const d = g.getImageData(0, 50, 108, 30).data;
		let from = 108, to = -1, dark = 0;
		for (let i = 0; i < 108 * 30; i++) if (d[4 * i] + d[4 * i + 1] + d[4 * i + 2] < 120) { const x = i % 108; from = Math.min(from, x); to = Math.max(to, x); dark++; }
		out.push({ t: +t.toFixed(1), dark, from: from / 108, to: (to + 1) / 108 });
	}
	return out;
});
const inside = (f) => f.dark > 40 && f.from > 0.01 && f.to < 0.99;

for (const on of [true, false]) {
	trackCheck('the exported video ' + (on ? 'keeps the walking person inside at every frame' : 'loses them without it'), 'walk.webm', async (page) => {
		await page.evaluate(() => { const make = URL.createObjectURL; URL.createObjectURL = (b) => { if (b && /video/.test(b.type)) window.made = b; return make.call(URL, b); }; });
		await shape(page, '9:16');
		if (on) await trackKey(page).click();
		await studio(page).getByRole('button', { name: 'Export', exact: true }).click();
		await studio(page).getByRole('button', { name: 'Export video' }).click();
		await until20(page, async () => page.evaluate(() => !!window.made), Boolean, 'the video made');
		const frames = await framesOf(page);
		assert.ok(frames.length >= 15, 'frames ' + frames.length);
		if (on) assert.deepEqual(frames.filter((f) => !inside(f)), [], 'out of the picture');
		else assert.ok(frames.filter((f) => !inside(f)).length >= 4, 'went out: ' + JSON.stringify(frames));
	});
}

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


/* ---------------- the floating Start clip button ---------------- */

const rolling = (pc) => { pc.rec = { active: true, paused: false, fileTimeMs: 100000, file: 'now.mkv', nextName: '2026-12-28 12-00-00' }; };
const fab = (page) => page.locator('.mo-fab');
/* to the nearest 10 ms */
const made = (page) => page.evaluate(() => recordings.flatMap((r) => r.clips).map((c) => Math.round((c.endMs - c.startMs) / 10) * 10));
const running = (page) => page.evaluate(() => store.get('runningClip', null));
/** A page connected to a recording OBS, two minutes into its session. */
async function ready(page) {
	await connected(page);
	await page.clock.runFor(120000);
	await fab(page).waitFor();
}
async function middle(loc) { const b = await loc.boundingBox(); return [b.x + b.width / 2, b.y + b.height / 2]; }

check('one Start clip button floats above the tabs, with no bar behind it', { pc: rolling }, async (page) => {
	await ready(page);
	assert.equal(await page.locator('.mo-dock').count(), 0);
	const b = await fab(page).boundingBox(), nav = await page.locator('.nav').boundingBox();
	assert.ok(b.height >= 48 && b.width >= 48 && b.x + b.width <= 412 - 8 && b.x > 200 && b.y + b.height <= nav.y, JSON.stringify([b, nav]));
	assert.equal(await fab(page).innerText().then((t) => t.replace(/\s+/g, ' ')), 'Start clip Hold: last 30 s');
	for (const width of [320, 1280]) {
		await page.setViewportSize({ width, height: 800 });
		await page.clock.runFor(500);
		const r = await fab(page).boundingBox();
		assert.ok(r.x + r.width <= width - 8 && r.x + r.width >= width - 40 && r.y + r.height <= 800, width + ': ' + JSON.stringify(r));
	}
});

check('a tap starts a clip and the button becomes End with its time', { pc: rolling }, async (page) => {
	await ready(page);
	await fab(page).click();
	await page.clock.runFor(83000);
	await until(() => fab(page).innerText(), (t) => /^End 1:2\d$/.test(t.trim()), 'End with the time');
	await fab(page).click();
	assert.equal((await made(page)).length, 1);
});

check('holding Start clip for 1 second clips that: the last 30 s', { pc: rolling }, async (page) => {
	await ready(page);
	await page.mouse.move(...await middle(fab(page)));
	await page.mouse.down();
	await page.clock.runFor(600);
	assert.equal(await page.locator('.mo-fab.holding').count(), 1, 'the edge fills');
	assert.deepEqual(await made(page), []);
	await page.clock.runFor(600);
	await page.mouse.up();
	await page.clock.runFor(1000);
	assert.deepEqual(await made(page), [30000]);
	assert.equal(await running(page), null, 'letting go starts nothing');
});

check('let go before 1 second, the clip starts where the finger went down', { pc: rolling }, async (page) => {
	await ready(page);
	await page.mouse.move(...await middle(fab(page)));
	const at = await page.evaluate(() => heardMs());
	await page.mouse.down();
	await page.clock.runFor(800);
	await page.mouse.up();
	const run = await running(page);
	assert.ok(run && Math.abs(run.startMs - at) < 150, JSON.stringify([run, at]));
	assert.deepEqual(await made(page), []);
});

check('sliding off the button cancels both, and it shows no menu', { pc: rolling }, async (page) => {
	await ready(page);
	await page.mouse.move(...await middle(fab(page)));
	await page.mouse.down();
	await page.clock.runFor(300);
	await page.mouse.move(20, 300);
	await page.clock.runFor(1500);
	await page.mouse.up();
	assert.deepEqual([await made(page), await running(page)], [[], null]);
	assert.equal(await fab(page).evaluate((b) => b.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true }))), false);
});

for (const key of ['Enter', ' ']) {
	check('from the keyboard ' + (key === ' ' ? 'Space' : key) + ' starts, and held it clips that, once', { pc: rolling }, async (page) => {
		await ready(page);
		await fab(page).focus();
		await page.keyboard.down(key);
		for (let i = 0; i < 4; i++) { await page.clock.runFor(400); await page.keyboard.down(key); }
		await page.keyboard.up(key);
		await page.clock.runFor(1000);
		assert.deepEqual([await made(page), await running(page)], [[30000], null]);
		await fab(page).focus();
		await page.keyboard.press(key);
		assert.ok(await running(page), 'a tap starts');
	});
}

check('Clip that is as long as was set on a slow computer too: its end is the moment of the press', { pc: rolling }, async (page) => {
	await ready(page);
	await page.evaluate(() => { let at = heardMs(); heardMs = () => (at += 10); });
	await page.getByRole('button', { name: /^Clip that, last 30 s/ }).evaluate((b) => b.click());
	assert.deepEqual(await made(page), [30000]);
});

check('a screen reader has Clip that as a key of its own, and Stage mode’s key takes the hold', { pc: rolling }, async (page) => {
	await ready(page);
	await page.getByRole('button', { name: /^Clip that, last 30 s/ }).evaluate((b) => b.click());
	assert.deepEqual(await made(page), [30000]);
	await page.clock.runFor(2000);
	await page.getByRole('button', { name: /stage/i }).click();
	await page.mouse.move(...await middle(page.locator('.sg-key')));
	await page.mouse.down();
	await page.clock.runFor(1200);
	await page.mouse.up();
	assert.equal((await made(page)).length, 2);
	assert.equal(await running(page), null);
	assert.match(await page.locator('.sg-second').innerText(), /Clip that · last 30 s/, 'Stage mode keeps its own Clip that key');
});

check('the player and its full screen show only the spectrum, whatever was chosen before', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await page.evaluate(() => { settings.playerView = 'wave'; saveSettings(); });
	await page.reload();
	await keepSound(page, 'session-a', { seconds: 60 });
	await playWelcome(page);
	await page.locator('.pl-pic canvas.pl-spectrum').waitFor();
	assert.equal(await page.getByRole('button', { name: /^(RTA|Waveform)$/ }).count(), 0);
	await fullSpectrum(page);
	await page.locator('.pl-rta canvas.pl-spectrum').waitFor();
	assert.equal(await page.locator('.pl-rta').getByRole('button', { name: /^(RTA|Waveform)$/ }).count(), 0);
	assert.equal(await page.locator('.pl-rta .pl-seek').count(), 1);
});

/* ---------------- waveforms kept beforehand ---------------- */

/** How many 10 s pieces of a file's loudness are kept in this browser. */
const keptWaves = (page, file) => page.evaluate((file) => new Promise((res) => {
	const q = indexedDB.open('obsdirector-waves', 1);
	q.onupgradeneeded = () => q.result.createObjectStore('wave', { keyPath: 'id' }).createIndex('file', 'file');
	q.onsuccess = () => { const all = q.result.transaction('wave').objectStore('wave').index('file').getAll(file); all.onsuccess = () => { res(all.result.filter((x) => x.bytes).length); q.result.close(); }; };
}), file);
const settle = async (page, file, n) => until(async () => { await page.clock.runFor(1000); return keptWaves(page, file); }, (v) => v >= n, 'loudness kept');

check('the loudness of saved sound is kept, so after a reload it is drawn at once without reading the sound again', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a', { seconds: 30 });
	/* made while idle, with no tap */
	await settle(page, 'session-a', 3);
	await page.addInitScript(() => {
		window.decodes = 0;
		for (const C of [window.BaseAudioContext, window.AudioContext, window.OfflineAudioContext]) if (C && Object.prototype.hasOwnProperty.call(C.prototype, 'decodeAudioData')) { const decode = C.prototype.decodeAudioData; C.prototype.decodeAudioData = function (bytes, ...more) { /* the tap sound is small */ if (bytes.byteLength < 100000) return decode.call(this, bytes, ...more); window.decodes++; return new Promise(() => {}); }; }
		/* what the very first paint of the list could draw */
		new MutationObserver(() => { if (window.first === undefined && document.querySelector('#view .app')) window.first = Wave.bar('session-a', 0, 15000); }).observe(document, { childList: true, subtree: true });
	});
	await page.reload();
	await tab(page, 'Recordings');
	await rows(page).first().waitFor();
	const got = await page.evaluate(() => ({ first: window.first, decodes, flat: document.querySelectorAll('.sp-tbars.flat').length, env: waveFor('session-a', 0, 15000) }));
	assert.ok(got.first > 0.3, 'at first paint: ' + got.first);
	assert.deepEqual([got.decodes, got.flat, !!got.env], [0, 0, true]);
	/* gone with its recording */
	await page.evaluate(() => idb.remove('session-a'));
	await until(() => keptWaves(page, 'session-a'), (v) => v === 0, 'removed');
});

check('sound being saved gets its loudness as it comes in', { pc: rolling }, async (page) => {
	await connected(page);
	await page.evaluate(() => {
		audio.ensure();
		audio.segment = { file: session.id, started: performance.now() };
		audio.maybeSegment = () => {};
		state.stream = true;
		const u = new Uint8Array(24 + 960 * 4), v = new DataView(u.buffer);
		v.setUint16(20, 960, true); u[22] = 2;
		for (let i = 0; i < 960; i++) { v.setInt16(24 + i * 4, 16000, true); v.setInt16(26 + i * 4, 16000, true); }
		audio.onPacket(u);
	});
	const file = await page.evaluate(() => session.id);
	await settle(page, file, 1);
});

check('where nothing can be kept (private browsing, a full disk) the waveforms are read as before', { recordings: short(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await page.addInitScript(() => { const open = indexedDB.open.bind(indexedDB); indexedDB.open = (name, v) => { if (name === 'obsdirector-waves') throw new DOMException('no', 'QuotaExceededError'); return open(name, v); }; });
	await page.reload();
	await keepSound(page, 'session-a');
	await tab(page, 'Recordings');
	await until(async () => { await page.clock.runFor(1000); return page.evaluate(() => Wave.bar('session-a', 0, 15000)); }, (v) => v > 0.3, 'read');
});

/* ---------------- playing goes first ---------------- */

/** Eight recordings with a clip each, their sound saved and none of it read. Each piece has a length of its own, so a
 * decode says which piece it was. */
const eight = () => Array.from({ length: 8 }, (_, i) => session('p' + i, dec(20 + i, 10, 0), 1, [['p' + i + '.mkv', 0, 1]], [['c' + i, 0, 1, 'Long ' + (i + 1)]]));
const slowDecodes = () => {
	window.decodes = [];
	window.busy = 0;
	const decode = BaseAudioContext.prototype.decodeAudioData;
	BaseAudioContext.prototype.decodeAudioData = function (bytes, ...more) {
		if (bytes.byteLength < 100000) return decode.call(this, bytes, ...more);
		const d = { size: bytes.byteLength, at: performance.now(), busy: busy };
		decodes.push(d);
		busy++;
		return new Promise((res) => setTimeout(res, 300)).then(() => decode.call(this, bytes, ...more)).finally(() => { busy--; d.end = performance.now(); });
	};
	const start = AudioBufferSourceNode.prototype.start;
	AudioBufferSourceNode.prototype.start = function (...a) { if (!window.soundAt && this.buffer && this.buffer.duration > 5) window.soundAt = performance.now(); return start.apply(this, a); };
};

check('a tap on play goes before the waveforms being read, one piece at a time, and no piece is read twice', { recordings: eight(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	/* real time: the decodes are timed against each other */
	await page.addInitScript(slowDecodes);
	for (let i = 0; i < 8; i++) for (let k = 0; k < 2; k++) await keepSound(page, 'session-p' + i, { rate: 8000, seconds: 20 + i * 2 + k, at: k * 30000 });
	await page.setViewportSize({ width: 412, height: 2600 });
	await page.reload();
	await tab(page, 'Recordings');
	await page.locator('.sp-thumb').first().waitFor();
	await until(() => page.evaluate(() => decodes.length), (n) => n >= 1, 'reading under way');
	const tapped = await page.evaluate(() => { const t = performance.now(); document.querySelector('.sp-thumb').click(); return t; });
	await until(() => page.evaluate(() => window.soundAt || 0), Boolean, 'sound');
	const got = await page.evaluate(() => ({ decodes, soundAt, i: Number(player.key.match(/^session-p(\d)/)[1]) }));
	/* the clip's own two pieces, by their lengths */
	const mine = [0, 1].map((k) => 44 + 16000 * (20 + got.i * 2 + k));
	for (const d of got.decodes) d.play = mine.includes(d.size);
	/* from the tap to the sound, nothing but the clip's own pieces is started */
	assert.deepEqual(got.decodes.filter((d) => !d.play && d.at > tapped && d.at < got.soundAt), [], 'background reads started while play waited');
	const behind = got.decodes.filter((d) => !d.play);
	assert.ok(behind.every((d, n) => !n || behind[n - 1].end <= d.at), 'one background read at a time');
	/* the player and the clip's page draw the same sound from what is read, not from a second reading */
	await page.locator('.mini-open').click();
	await page.locator('.pl-seek').waitFor();
	await until(() => page.evaluate(() => Wave.read.size), (n) => n === 16, 'all read');
	await until(() => page.evaluate(() => busy), (n) => n === 0, 'done');
	const sizes = await page.evaluate(() => decodes.map((d) => d.size));
	assert.equal(sizes.length, new Set(sizes).size, 'a piece decoded twice: ' + sizes.sort().join());
});

/* ---------------- Videos ---------------- */

const made3 = (pc) => {
	pc.jobs = [
		{ id: 'old', file: 'one.mkv', clipId: 'c1', n: 1, title: 'Welcome', state: 'done', created: dec(20, 9, 0), finished: dec(20, 10, 0), updated: dec(28, 9, 0), length: 62, output: 'C:\\V\\a.mp4', video: { w: 1920, h: 1080, bytes: 398458880 } },
		{ id: 'y', file: 'one.mkv', clipId: 'c2', n: 2, title: 'Sermon', state: 'done', created: dec(20, 9, 0), updated: dec(27, 10, 0), output: 'C:\\V\\b.mp4' },
		{ id: 'gone', file: 'other.mkv', clipId: 'x', n: 4, title: 'From another phone', state: 'done', created: dec(28, 8, 0), finished: dec(28, 9, 0), output: 'C:\\V\\c.mp4' },
		{ id: 'w', file: 'one.mkv', clipId: 'c3', n: 3, title: 'Not yet', state: 'waiting', created: dec(28, 9, 0) },
	];
};
const videoPair = () => [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 60]], [['c1', 5, 6, 'Welcome'], ['c2', 20, 25, 'Sermon']])];

check('Videos lists every finished video under the day it was made, newest first', { recordings: videoPair(), pc: made3 }, async (page) => {
	await connected(page);
	await keepRecords(page, [['one.mkv|c1', releasedVideo({ words: [mine], dirty: true })]]);
	await tab(page, 'Recordings');
	const key = page.getByRole('button', { name: /^Videos, 3/ });
	await until(() => key.boundingBox(), (b) => b && b.height >= 48, 'a key at least 48 tall');
	await key.click();
	await page.getByRole('heading', { name: 'Videos', level: 1 }).waitFor({ state: 'attached' });
	assert.deepEqual(await page.locator('.vd-day h2').allTextContents(), ['Today', 'Yesterday', 'Sunday, 20 December 2026']);
	const names = await page.locator('.vd-row b').allTextContents();
	assert.deepEqual(names, ['Clip 4 – From another phone', 'Clip 2 – Sermon', 'Clip 1 – Welcome']);
	const last = page.locator('.vd-row').last();
	assert.match(await last.innerText(), /1:02 · 380 MB/);
	assert.match(await last.innerText(), /26 Dec/);
	/* the controller gets play, Download, Show in Recordings and Clip Studio; a clip that isn't here has no Recordings */
	for (const name of [/^Play video/, /^Download/, /^Show in Recordings/, /^Clip Studio/]) assert.equal(await last.getByRole('button', { name }).count(), 1, String(name));
	assert.equal(await page.locator('.vd-row').first().getByRole('button', { name: /^Show in Recordings/ }).count(), 0);
	await last.getByRole('button', { name: /^Show in Recordings/ }).click();
	await page.getByRole('heading', { name: 'Recordings', level: 1 }).waitFor({ state: 'attached' });
	await page.locator('.sp-row.flash').waitFor();
});

check('Videos without the controller’s rights can’t download, and with none says so in plain words', { recordings: videoPair(), pc: (pc) => { made3(pc); pc.welcome = { canSendClipList: false }; } }, async (page, pc) => {
	await connected(page);
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Videos, 3/ }).click();
	await page.locator('.vd-row').first().waitFor();
	assert.equal(await page.getByRole('button', { name: /^(Download|Play video)/ }).count(), 0);
	pc.event('video.jobs', { jobs: [] });
	await page.getByText('No videos yet', { exact: true }).waitFor();
});

/* a few at a time, each in a browser context of its own: the set takes about a minute */
/* ---------------- Settings: groups and sliders ---------------- */

const openPage = async (page, name) => { await tab(page, 'Settings'); await page.locator('.se-page', { has: page.locator('.se-name', { hasText: new RegExp('^' + name + '$') }) }).click(); };
const store = (page) => page.evaluate(() => JSON.parse(localStorage.getItem('obsdirector.settings')));
const slider = (page, name) => page.getByRole('slider', { name, exact: true });
/** A browser that kept [more] among its settings before. */
const keptBefore = async (page, more) => {
	/* through the page's own settings: its saves (the PC's name, on connecting) can't then write over them */
	await page.evaluate((more) => { Object.assign(settings, more); saveSettings(); }, more);
	await page.reload();
	await page.getByRole('navigation', { name: 'Main' }).waitFor();
};

check('Settings has its ten pages under four headings', {}, async (page) => {
	await tab(page, 'Settings');
	const got = await page.locator('.se-pages').evaluate((nav) => [...nav.querySelectorAll('.se-group-head, .se-page .se-name')].map((x) => x.textContent));
	assert.deepEqual(got, ['Sound', 'Listening', 'Spectrum', 'Clips and recording', 'Clips', 'OBS recordings', 'Booth', 'This browser', 'Warnings', 'Look and feel', 'This browser',
		'Keeping and help', 'Storage and backup', 'Help and about']);
	const last = async (name) => { await openPage(page, name); const rows = page.locator('.se-list > .se-row'); return rows.last().locator('.se-name').textContent(); };
	assert.equal(await last('This browser'), 'Forget this browser');
});

check('an amount kept between two steps shows at the nearest and stays as it is until it is slid', {}, async (page) => {
	await keptBefore(page, { clipLastSec: 37, holdMs: 1200, duckPct: 90 });
	await openPage(page, 'Clips');
	const clip = slider(page, 'Clip that saves the last');
	assert.equal(await clip.getAttribute('aria-valuetext'), '30 seconds');
	await page.getByRole('switch', { name: /^Show tags/ }).click();
	assert.equal((await store(page)).clipLastSec, 37);
	await clip.focus();
	for (let i = 0; i < 3; i++) await page.keyboard.press('ArrowRight');
	await until(() => store(page), (s) => s.clipLastSec === 90, 'kept');
	assert.equal(await clip.getAttribute('aria-valuetext'), '90 seconds');
	await until(() => focused(page), (v) => v === 'Clip that saves the last', 'focus stays on the slider');
	await page.keyboard.press('End');
	await until(() => store(page), (s) => s.clipLastSec === 120, 'two minutes');
	assert.equal(await page.evaluate(() => lastSecWords()), '2 min');
	const st = await store(page);
	assert.deepEqual([st.holdMs, st.duckPct], [1200, 90]);
});

check('a slider shows while it is slid, saves on letting go, and a rebuild of the page doesn’t break the drag', {}, async (page) => {
	await openPage(page, 'Look and feel');
	const size = slider(page, 'Text size');
	await size.scrollIntoViewIfNeeded();
	const box = await size.boundingBox(), y = box.y + box.height / 2;
	assert.ok(box.height >= 48, 'to touch: ' + box.height);
	await page.mouse.move(box.x + box.width / 2, y);
	await page.mouse.down();
	await page.mouse.move(box.x + box.width - 2, y, { steps: 4 });
	const held = await size.elementHandle();
	await page.evaluate(() => { settings.duckPct = 85; view.listFor = 'x'; render(); view.listFor = null; });
	assert.ok(await held.evaluate((el) => el.isConnected), 'the same slider');
	assert.equal(await size.getAttribute('aria-valuetext'), 'Largest');
	assert.equal((await store(page)).textSize, 2, 'not saved yet');
	assert.ok(await page.locator('.se-amount .se-example').evaluate((el) => parseFloat(el.style.fontSize) > 1.2), 'the sample shows it');
	await page.mouse.up();
	await page.clock.runFor(100);
	await until(() => store(page), (s) => s.textSize === 4, 'saved on letting go');
	assert.ok(await page.evaluate(() => textScale() > 1.2));
});

check('a finger swiping up from a slider scrolls the page and changes nothing; a sideways one slides it', {}, async (page) => {
	const cdp = await page.context().newCDPSession(page);
	await cdp.send('Emulation.setTouchEmulationEnabled', { enabled: true });
	await page.setViewportSize({ width: 390, height: 520 });
	await openPage(page, 'Warnings');
	const size = slider(page, 'Warn if the mix is silent for');
	const box = await size.boundingBox(), y = box.y + box.height / 2;
	const swipe = async (x0, y0, x1, y1) => {
		await cdp.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: [{ x: x0, y: y0 }] });
		for (let i = 1; i <= 8; i++) await cdp.send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: [{ x: x0 + ((x1 - x0) * i) / 8, y: y0 + ((y1 - y0) * i) / 8 }] });
		await cdp.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
		await page.clock.runFor(200);
	};
	const scrolled = () => page.evaluate(() => document.querySelector('.main').scrollTop);
	await swipe(box.x + box.width * 0.7, y, box.x + box.width * 0.7, y - 160);
	await until(scrolled, (v) => v > 0, 'the page scrolled');
	assert.equal(await size.getAttribute('aria-valuetext'), '10 seconds');
	assert.equal((await store(page)).silenceSeconds ?? 10, 10);
	/* a finger put down while the page still coasts only stops it */
	await new Promise((r) => setTimeout(r, 1500));
	await size.evaluate((el) => el.scrollIntoView({ block: 'center' }));
	const now = await size.boundingBox(), at = now.y + now.height / 2;
	await swipe(now.x + now.width * 0.3, at, now.x + now.width - 2, at);
	await until(() => store(page), (s) => s.silenceSeconds === 60, 'slid');
});

check('Averaging and Speed stand on the Spectrum page with its example', {}, async (page) => {
	await openPage(page, 'Spectrum');
	await page.getByRole('img', { name: 'Example of the spectrum' }).waitFor();
	await page.clock.runFor(200);
	assert.ok(await page.evaluate(() => SpecPreview.spec.levels.some((v) => v > -60)), 'the example draws');
	const average = slider(page, 'Averaging');
	assert.equal(await average.getAttribute('aria-valuetext'), '1/12 octave');
	await page.getByText('How wide a band each point of the line covers. A clear note shows its true level at every step. A full-level tone reads 0 dB.').waitFor();
	await average.focus();
	await page.keyboard.press('End');
	await until(() => store(page), (s) => s.spectrumAverage === 5, 'kept');
	assert.equal(await average.getAttribute('aria-valuetext'), 'Off');
	await tab(page, 'Monitor');
	await page.clock.runFor(200);
	assert.equal(await page.evaluate(() => SpecPreview.running), false, 'stopped when gone');
});

/* ---------------- deleting a clip with Clip Studio projects, and a copy's name ---------------- */

check('deleting a clip that has Clip Studio projects asks about them: Delete or Keep', { recordings: two(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await keepSound(page, 'session-a', { seconds: 60 });
	await openNew(page);
	await addWords(page, 'First');
	await backToList(page);
	await closeList(page);
	const info = page.locator('dialog.ci-page');
	await deleteClip(info);
	const ask = page.getByRole('dialog', { name: 'Delete this clip and its 1 Clip Studio project?' });
	await ask.getByText('Project 1. It goes with the clip and can\u2019t be opened after. Videos already exported stay.').waitFor();
	await ask.getByRole('button', { name: 'Keep', exact: true }).click();
	assert.equal((await kept(page))[0].clips.length, 2);
	await page.keyboard.press('Escape');
	/* several at once, and every clip */
	await page.evaluate(() => { view.selected = new Set(recordings[0].clips.map((c) => clipKey(recordings[0], c))); askDeleteSelected(); });
	await page.getByRole('dialog', { name: 'Delete 2 clips and their 1 Clip Studio project?' }).getByRole('button', { name: 'Keep' }).click();
	await page.evaluate(() => { view.selected = null; askDeleteAll(); });
	const all = page.getByRole('dialog', { name: 'Delete 2 clips and their 1 Clip Studio project?' });
	await all.getByRole('button', { name: 'Delete', exact: true }).click();
	await until(() => kept(page), (r) => r.every((x) => !x.clips.length), 'gone');
});

check('a clip without projects is deleted as before, and more than three projects are counted', { recordings: service(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Sermon/ }).click();
	await deleteClip(page.locator('dialog.ci-page'));
	await page.getByRole('dialog', { name: /^Delete Clip 2/ }).getByRole('button', { name: 'Cancel' }).waitFor();
	assert.equal(await page.evaluate(() => projectsQuestion('this clip', false, ['A', 'B', 'C', 'D', 'E']).body.split('.')[0]), 'A, B, C and 2 more');
});

check('Save as copy asks for a name: filled in and all chosen, not empty, Enter saves; the name shows and is kept', { recordings: service(), pc: (pc) => { pc.answer = 'denied'; } }, async (page) => {
	const editor = await openEditor(page, 'Sermon');
	await startLater(editor);
	await editor.getByRole('button', { name: 'Save as copy' }).click();
	const ask = page.getByRole('dialog', { name: 'Name the copy' }), field = ask.getByRole('textbox', { name: 'Name of the copy' });
	await until(() => field.evaluate((el) => [el.value, el.selectionStart, el.selectionEnd, document.activeElement === el]), (v) => JSON.stringify(v) === '["Sermon copy",0,11,true]', 'filled and chosen');
	await field.fill('  ');
	assert.equal(await ask.getByRole('button', { name: 'Type a name' }).isDisabled(), true);
	await field.press('Enter');
	assert.equal((await kept(page))[0].clips.length, 2);
	await field.fill('The long part');
	await page.evaluate(() => render());
	await page.clock.runFor(100);
	assert.equal(await focused(page), 'Name of the copy', 'focus stays in the field through a rebuild');
	await field.press('Enter');
	await until(() => kept(page), (r) => r[0].clips.length === 3, 'a third clip');
	const copy = (await kept(page))[0].clips.find((c) => c.title === 'The long part');
	assert.equal(copy.note, 'Sermon');
	const got = await page.evaluate((id) => { const r = recordings[0], c = r.clips.find((x) => x.id === id); return [shortName(c), clipName(c, r), boothClipJson(c).title, Exporter.nameOf(c, 0), copyName(c)]; }, copy.id);
	assert.deepEqual(got, ['The long part', 'The long part', 'The long part', 'The long part', 'The long part copy']);
	await page.getByRole('button', { name: 'Close the editor' }).click();
	/* the clip's page opens again under it, a moment later, and closes with Escape */
	const info = page.locator('dialog.ci-page[open]');
	await info.waitFor();
	await page.keyboard.press('Escape');
	await info.waitFor({ state: 'detached' });
	await page.getByRole('searchbox').fill('long part');
	await page.getByText('1 of 3 clips', { exact: true }).waitFor();
});

check('a box’s title keeps its lines apart at large text', {}, async (page) => {
	/* a box of its own, measured in one go: a rebuild of the page can't take it away halfway */
	const got = await page.evaluate(() => {
		document.documentElement.style.fontSize = '200%';
		const el = box({ title: 'Delete this clip and its 2 Clip Studio projects?', sub: 'x', body: 'x' });
		document.body.append(el);
		return ['.box-title', '.box-sub'].map((q) => { const css = getComputedStyle(el.querySelector(q)); return [parseFloat(css.fontSize), parseFloat(css.lineHeight)]; });
	});
	for (const [size, line] of got) assert.ok(line >= size * 1.2, 'font and line: ' + got);
});

/* ---------------- one clip list line for a session ---------------- */

const FIVE = ['walk-in', 'songs', 'reading', 'talk', 'goodbye'];
/** One session over five OBS recordings of ten minutes, a clip in each. */
const five = () => [session('a', dec(26, 10, 0), 50, FIVE.map((n, i) => [n + '.mkv', i * 10, i * 10 + 10]), FIVE.map((n, i) => ['c' + i, i * 10 + 2, i * 10 + 3, 'Part ' + (i + 1)]))];
const listLine = (page) => page.locator('.rl-sess .cl-line');
const lineSays = (page, words, key) => until(async () => [await listLine(page).locator('.cl-words').textContent(), (await listLine(page).locator('.cp-btn').allTextContents()).join()],
	(v) => v[0] === words && v[1] === key, words);
const lastSent = (files) => files.map((f, i) => [f, { at: dec(26, 20, 3 + i), clips: 1 }]);
/** [sent] recordings are noted as sent at 20:07 and on, [older] of them with a clip that has changed since. */
async function noteSent(page, sent, older = []) {
	await page.evaluate(([list, old]) => {
		for (const [file, { at }] of list) {
			markSent(file, ClipLists.of(file));
			settings.sentLists[file].at = at;
			if (old.includes(file)) for (const id of settings.sentLists[file].ids) settings.sentLists[file].sigs[id] = 'before';
		}
		saveSettings();
		render();
	}, [lastSent(sent), older]);
}
async function openFive(page) {
	await connected(page);
	await tab(page, 'Recordings');
	await listLine(page).first().waitFor();
}

check('a session of five recordings has one clip list line, with no file name', { recordings: five() }, async (page) => {
	await openFive(page);
	await until(() => listLine(page).locator('.cl-words').allTextContents(), (w) => w.length === 1 && /^The PC has your latest clip lists · \d\d:\d\d$/.test(w[0]), 'one line, all sent');
	assert.doesNotMatch(await listLine(page).textContent(), /walk-in|goodbye/);
	await lineSays(page, await listLine(page).locator('.cl-words').textContent(), 'Clip list');
	await page.getByRole('button', { name: /^More about/ }).click();
	const sheet = page.getByRole('dialog');
	await sheet.getByRole('button', { name: /^Clip list/ }).first().waitFor();
	assert.equal(await sheet.getByRole('button', { name: /^Clip list/ }).count(), 1);
	await sheet.getByRole('button', { name: 'Clip list', exact: true }).click();
	await page.getByRole('dialog', { name: 'Clip lists' }).waitFor();
});

check('the states of a session’s clip lists are said as one', {}, async (page) => {
	const got = await page.evaluate(() => {
		const sum = (kinds, controller = true, o = {}) => {
			const s = clipListsState(kinds.map((kind, i) => ({ at: new Date(2026, 11, 26, 20, 3 + i).getTime(),
				st: clipListState({ connected: kind !== 'locked', controller, hasController: true, canSend: true, sending: kind === 'sending', failed: kind === 'failed' ? "The PC didn't answer." : null,
					now: { c: 'now' }, ids: ['c'], sigs: { c: kind === 'changed' ? 'before' : 'now' }, sentAt: kind === 'new' ? null : '20:0' + (3 + i), ...o }) })), controller);
			return [s.words, s.key, s.keyName || ''];
		};
		return {
			locked: sum(['latest', 'locked']), sending: sum(['failed', 'sending', 'new']),
			failed: sum(['new', 'failed', 'latest']), failedMore: sum(['failed', 'failed', 'changed']),
			none: sum(['new', 'new', 'new']), one: sum(['latest', 'new']), some: sum(['latest', 'new', 'new']),
			older: sum(['changed', 'latest']), olderMore: sum(['changed', 'changed', 'latest']),
			mix: sum(['new', 'changed', 'latest']), latest: sum(['latest', 'latest', 'latest', 'latest', 'latest']),
			boothNone: sum(['new', 'new'], false), boothSome: sum(['new', 'new', 'latest'], false), boothOlder: sum(['changed', 'latest'], false), boothLatest: sum(['latest', 'latest'], false),
		};
	});
	assert.deepEqual(got, {
		locked: ['Connect to the PC to send the clip list.', '', ''], sending: ['Updating…', '', ''],
		failed: ["The PC didn't answer.", 'Try again', 'Try sending 2 clip lists to the PC again'], failedMore: ["2 clip lists couldn't be sent", 'Try again', 'Try sending 3 clip lists to the PC again'],
		none: ['Not on the PC yet', 'Send', 'Send 3 clip lists to the PC'], one: ["1 clip list isn't on the PC yet", 'Send', 'Send 1 clip list to the PC'],
		some: ["2 clip lists aren't on the PC yet", 'Send', 'Send 2 clip lists to the PC'],
		older: ['The PC has 1 older clip list', 'Update the PC', 'Update 1 clip list on the PC'], olderMore: ['The PC has 2 older clip lists', 'Update the PC', 'Update 2 clip lists on the PC'],
		mix: ['2 clip lists to send', 'Send', 'Send 2 clip lists to the PC'], latest: ['The PC has your latest clip lists · 20:07', '', ''],
		boothNone: ["The booth doesn't have it yet", 'Send', 'Send 2 clip lists to the booth'], boothSome: ["2 clip lists aren't on the booth yet", 'Send', 'Send 2 clip lists to the booth'],
		boothOlder: ['The booth has 1 older clip list', 'Update the booth', 'Update 1 clip list on the booth'], boothLatest: ['The booth has your latest clip lists · 20:04', '', ''],
	});
});

check('Send on the one line sends only the lists that need it, and says so once', { recordings: five(), settings: { pcClipLists: false } }, async (page, pc) => {
	await openFive(page);
	await noteSent(page, ['walk-in.mkv', 'songs.mkv', 'reading.mkv'], ['reading.mkv']);
	await lineSays(page, '3 clip lists to send', 'Send');
	await page.evaluate(() => { const was = toast; window.said = []; toast = (words, act) => { window.said.push(words); was(words, act); }; });
	await page.getByRole('button', { name: 'Send 3 clip lists to the PC', exact: true }).click();
	await lineSays(page, await page.evaluate(() => 'The PC has your latest clip lists · ' + pad2(new Date().getHours()) + ':' + pad2(new Date().getMinutes())), 'Clip list');
	assert.deepEqual(pc.commands('clips.write').map((m) => m.args.file), ['reading.mkv', 'talk.mkv', 'goodbye.mkv']);
	assert.deepEqual(await page.evaluate(() => window.said), ['Clip lists saved beside the recordings on BOOTH-PC.']);
});

check('when some of the lists don’t go, the reason is said once', { recordings: five(), settings: { pcClipLists: false },
	pc: (pc) => { pc.on['clips.write'] = ({ file }) => (file === 'songs.mkv' || file === 'talk.mkv' ? { refused: 'unknown_recording' } : {}); } }, async (page) => {
	await openFive(page);
	await page.evaluate(() => { const was = toast; window.said = []; toast = (words, act) => { window.said.push(words); was(words, act); }; });
	await page.getByRole('button', { name: 'Send 5 clip lists to the PC', exact: true }).click();
	await lineSays(page, "2 clip lists couldn't be sent", 'Try again');
	assert.deepEqual(await page.evaluate(() => window.said), ["The PC doesn't know this recording, so it can't save the clip list beside it."]);
});

check('the box of a session’s clip lists opens one recording’s, and comes back', { recordings: five(), settings: { pcClipLists: false } }, async (page) => {
	await openFive(page);
	await noteSent(page, ['walk-in.mkv', 'songs.mkv'], ['songs.mkv']);
	const key = page.locator('.rl-sess .cl-line .cp-btn'), words = page.getByRole('button', { name: /\. Open the clip lists$/ });
	const lists = page.getByRole('dialog', { name: 'Clip lists' }), one = page.getByRole('dialog', { name: 'Clip list', exact: true });
	const focused = (locator) => until(() => locator.evaluate((el) => el === document.activeElement), Boolean, 'focus');
	await words.click();
	await lists.waitFor();
	assert.equal(await lists.locator('.box-sub').textContent(), await page.evaluate((at) => sessionDate(at), dec(26, 10, 0)));
	assert.deepEqual(await lists.locator('.ci-row b').allTextContents(), FIVE);
	assert.deepEqual(await lists.locator('.ci-row small').allTextContents(), ['1 clip · on the PC, 20:03', '1 clip · older on the PC', ...Array(3).fill('1 clip · not on the PC yet')]);
	const row = lists.getByRole('button', { name: /^reading/ });
	await row.click();
	await one.waitFor();
	await lists.waitFor({ state: 'detached' });
	assert.equal(await one.locator('.cl-name').textContent(), 'reading.mkv');
	await page.keyboard.press('Escape');
	await one.waitFor({ state: 'detached' });
	await lists.waitFor();
	await focused(row);
	/* the browser's Back does the same */
	await row.click();
	await one.waitFor();
	await page.goBack();
	await one.waitFor({ state: 'detached' });
	await focused(row);
	await page.keyboard.press('Escape');
	await lists.waitFor({ state: 'detached' });
	await focused(words);
	assert.equal(await key.textContent(), 'Send');
});

check('with a list in only one of its recordings, a session keeps that one’s line and box', { recordings: [session('a', dec(26, 10, 0), 60, [['one.mkv', 0, 30], ['two.mkv', 30, 60]], [['c1', 5, 6, 'Welcome']])], settings: { pcClipLists: false } }, async (page) => {
	await openFive(page);
	await lineSays(page, 'Not on the PC yet', 'Send');
	await page.getByRole('button', { name: 'Not on the PC yet. Open the clip list', exact: true }).click();
	await page.getByRole('dialog', { name: 'Clip list', exact: true }).waitFor();
	assert.equal(await page.getByRole('dialog', { name: 'Clip lists' }).count(), 0);
});

/* ---------------- the clip's page, Tighten, and sharing with the note ---------------- */

/** A session with one clip of 31 s. */
const talk = () => [{ file: 'session-a', session: true, startedAt: dec(26, 10, 0), durationMs: MIN, live: false, savedOnPc: null,
	obs: [{ file: 'one.mkv', fromMs: 0, toMs: MIN, fileStartMs: 0 }], clips: [{ id: 'c1', startMs: 0, endMs: 31000, note: 'Welcome', number: 1, createdAt: dec(26, 10, 1) }] }];
/** Its sound: quiet at both ends (1 s), pauses of 2 s, 1 s and 2 s, tone between. */
async function keepTalk(page, hz = 1000) {
	for (const [at, seconds, loud] of [[0, 1, 0], [1, 6, 1], [7, 2, 0], [9, 6, 1], [15, 1, 0], [16, 6, 1], [22, 2, 0], [24, 6, 1], [30, 1, 0]]) await keepSound(page, 'session-a', { at: at * 1000, seconds, rate: 8000, hz: loud ? hz : 0 });
}
async function talkPage(page, { sound = true } = {}) {
	if (sound) { await keepTalk(page); await page.reload(); }
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	/* open, not only built: it opens a moment later */
	const bar = page.locator('dialog.ci-page[open] .cp-bar');
	await bar.waitFor();
	/* the page draws itself anew as its sound and size are read: what is measured next is the one that stays */
	await until(async () => {
		const el = await bar.elementHandle();
		await new Promise((r) => setTimeout(r, 300));
		return el.evaluate((e) => e.isConnected);
	}, Boolean, 'a clip page that stays');
	return page.locator('dialog.ci-page');
}
const theClip = async (page) => (await kept(page))[0].clips[0];
const near = (got, want) => assert.ok(Math.abs(got - want) <= 30, got + ', wanted about ' + want);
const sheetOf = (page) => page.getByRole('dialog', { name: 'Tighten' });
async function tighten(page, info) {
	await info.getByRole('button', { name: 'Tighten', exact: true }).click();
	await sheetOf(page).getByRole('button', { name: 'Tighten', exact: true }).click();
	await info.getByText('Tightened', { exact: true }).waitFor();
}

check('a phone’s clip page floats its keys over the tabs, has no play circle, and keeps Delete under ⋮', { recordings: talk(), pc: offline }, async (page) => {
	await page.setViewportSize({ width: 390, height: 844 });
	const info = await talkPage(page);
	/* both at once, and again if the page was drawing itself anew just then */
	const [bar, tabs] = await until(() => Promise.all([info.locator('.cp-bar').boundingBox(), info.getByRole('navigation', { name: 'Main' }).boundingBox()]), (b) => b.every(Boolean), 'the keys and the tabs');
	assert.deepEqual([Math.round(bar.x), Math.round(390 - bar.x - bar.width)], [12, 12]);
	const gap = tabs.y - bar.y - bar.height;
	assert.ok(gap >= 8 && gap <= 11, 'gap ' + gap);
	assert.equal(Math.round(tabs.height), 65, '64 px and its line');
	assert.equal(await info.locator('.cp-bar').evaluate((el) => getComputedStyle(el).backgroundColor), 'rgb(36, 64, 95)');
	assert.equal(await info.locator('.ci-pic-play').count(), 0);
	assert.equal(await info.getByRole('button', { name: 'Delete clip' }).count(), 0, 'not on the page');
	const tops = await info.locator('.ci-pic, .ci-pills, .ci-title, .ci-line, .ci-tighten, .ci-folder').evaluateAll((all) => all.map((e) => e.className.split(/[ .]/)[0]));
	assert.deepEqual(tops, ['ci-pic', 'ci-pills', 'ci-title', 'ci-line', 'ci-tighten', 'ci-folder']);
	const files = info.getByRole('button', { name: /^Files/ });
	assert.equal(await files.getAttribute('aria-expanded'), 'false');
	assert.equal(await info.locator('.ci-files').isVisible(), false);
	await files.click();
	assert.equal(await files.getAttribute('aria-expanded'), 'true');
	await info.locator('.ci-files').getByText('In this browser’s own storage').waitFor();
	await info.getByRole('button', { name: 'More for this clip' }).click();
	await info.getByRole('menuitem', { name: 'Delete clip' }).click();
	await page.getByRole('dialog', { name: /^Delete / }).getByRole('button', { name: 'Cancel' }).click();
	/* a tab closes the page and goes there */
	await info.getByRole('navigation', { name: 'Main' }).getByRole('button', { name: /^Desk/ }).click();
	await info.waitFor({ state: 'detached' });
	await page.getByRole('heading', { name: 'Desk', level: 1 }).first().waitFor({ state: 'attached' });
});

check('a clip’s own sound is said as the browser’s, and its key gets OBS’s', { recordings: talk() }, async (page) => {
	await connected(page);
	const info = await talkPage(page);
	await info.locator('.swap-words', { hasText: 'Using the browser’s sound' }).waitFor();
	await info.getByRole('button', { name: 'Get OBS’s sound', exact: true }).waitFor();
});

check('Tighten cuts the quiet out, and Undo puts back exactly what was', { recordings: talk(), pc: offline }, async (page) => {
	const info = await talkPage(page);
	await info.getByRole('button', { name: 'Tighten', exact: true }).click();
	const sheet = sheetOf(page);
	await sheet.getByText('2 pauses · 0:03 in all').waitFor();
	assert.equal(await sheet.locator('.ti-lengths').innerText().then((t) => t.replace(/\s+/g, ' ')), '0:31 → 0:26 0:05 shorter');
	await sheet.getByText('0:02 of quiet').waitFor();
	const slider = sheet.getByRole('slider', { name: 'Cut pauses longer than' });
	await slider.fill('0.5');
	await sheet.getByText(/^3 pauses · /).waitFor();
	await slider.fill('1.5');
	await sheet.getByRole('switch', { name: /Pauses in the middle/ }).click();
	assert.match(await sheet.locator('.ti-lengths').innerText(), /0:29/);
	await sheet.getByRole('switch', { name: /Pauses in the middle/ }).click();
	await sheet.getByRole('button', { name: 'Tighten', exact: true }).click();
	await info.getByText('Tightened', { exact: true }).waitFor();
	await info.getByText('0:05 of quiet cut out', { exact: true }).waitFor();
	let c = await theClip(page);
	near(c.startMs, 850); near(c.endMs, 30150);
	assert.equal(c.skips.length, 2);
	near(c.skips[0][0], 7200); near(c.skips[0][1], 8800); near(c.skips[1][0], 22200); near(c.skips[1][1], 23800);
	/* a copy starts without what was there before */
	assert.equal(await page.evaluate(() => 'beforeTighten' in copyOfClip(recordings[0], recordings[0].clips[0], 1000, 9000, [])), false);
	await info.getByRole('button', { name: 'Undo Tighten' }).click();
	await info.getByText('Cut out the quiet parts').waitFor();
	c = await theClip(page);
	assert.deepEqual([c.startMs, c.endMs, 'skips' in c, 'beforeTighten' in c], [0, 31000, false, false]);
	/* cut again since by hand: Tighten is offered again */
	await tighten(page, info);
	await page.evaluate(() => { const r = recordings[0], c = r.clips[0]; saveCut(r, c, c.startMs + 1000, c.endMs, c.skips); });
	await info.getByRole('button', { name: 'Tighten', exact: true }).waitFor();
});

check('Tighten says when there is nothing to cut, and isn’t offered without the sound', { recordings: talk(), pc: offline }, async (page) => {
	let info = await talkPage(page, { sound: false });
	await info.locator('.ci-title').waitFor();
	assert.equal(await info.locator('.ci-tighten').count(), 0);
	await keepSound(page, 'session-a', { seconds: 31, rate: 8000 });
	await page.reload();
	info = await talkPage(page, { sound: false });
	await info.getByRole('button', { name: 'Tighten', exact: true }).click();
	await sheetOf(page).getByText('No quiet parts to cut').waitFor();
});

/** A PC whose videos say what cut they were made of, and whose booth list takes the clip. */
const cutter = (pc) => {
	let n = 0;
	pc.on['list.suggest'] = ({ file, clip }) => ({ file, clips: [Object.assign({ n: 1, state: 'official' }, clip)] });
	pc.on['video.request'] = ({ file, clipId }) => { const job = { id: 'job' + ++n, file, clipId, n: 1, title: 'Welcome', sig: 'old', state: 'waiting', progress: 0, created: Date.now() }; pc.jobs = [job]; return { state: 'queued', job }; };
};
const jobSig = (page) => page.evaluate(() => Queue.signature(Queue.cut(ClipLists.of('one.mkv')[0]), 'Welcome'));

check('a video asked for is asked again by itself when the clip is tightened before it came: once, and the old one never fetched', { recordings: talk(), pc: cutter }, async (page, pc) => {
	await connected(page);
	const info = await talkPage(page);
	const before = await jobSig(page);
	await info.getByRole('button', { name: /Extract video/ }).click();
	await until(() => pc.commands('video.request').length, (k) => k === 1, 'asked');
	await page.evaluate(() => fetchWhenReady('one.mkv', 'c1', 'full', 'Welcome', 31000));
	await tighten(page, info);
	await until(() => pc.commands('video.request').length, (k) => k === 2, 'asked again');
	const done = (id, sig) => pc.event('video.jobs', { jobs: [{ id, file: 'one.mkv', clipId: 'c1', n: 1, title: 'Welcome', sig, state: 'done', created: Date.now() }] });
	done('was', before);
	await page.clock.runFor(1500);
	assert.equal(pc.commands('video.fetch').length, 0, 'the old one stays on the PC');
	assert.equal(pc.commands('video.request').length, 2, 'and no endless asking');
	pc.on['video.fetch'] = () => ({ token: 't', name: 'Welcome.mp4' });
	done('now', await jobSig(page));
	await until(() => pc.commands('video.fetch').map((m) => m.args.job), (j) => j.join() === 'now', 'one download');
});

check('a video that was never asked for isn’t asked by tightening', { recordings: talk(), pc: cutter }, async (page, pc) => {
	await connected(page);
	const info = await talkPage(page);
	await tighten(page, info);
	await page.clock.runFor(1500);
	assert.equal(pc.commands('video.request').length, 0);
});

/** A browser that shares files (and [text], or not): what it is asked to share, and what is copied, are kept. */
const sharing = (page, text = true) => page.evaluate((takesText) => {
	window.sent = []; window.copied = [];
	navigator.canShare = (d) => takesText || !d.text;
	navigator.share = async (d) => { window.sent.push({ name: d.files[0].name, text: d.text }); };
	Object.defineProperty(navigator, 'clipboard', { configurable: true, get: () => ({ writeText: async (t) => { window.copied.push(t); } }) });
}, text);

check('Share sends the note with the sound, as changed for this share, and remembers the switch', { recordings: talk(), pc: offline }, async (page) => {
	const info = await talkPage(page);
	await sharing(page);
	const open = async () => { await info.locator('.cp-bar').getByRole('button', { name: 'Share' }).click(); return page.getByRole('dialog', { name: 'Share or save Clip 1' }); };
	let box = await open();
	const sw = box.getByRole('switch', { name: 'Send the note with it' }), field = box.getByRole('textbox', { name: 'Note to send' });
	assert.equal(await sw.getAttribute('aria-checked'), 'true');
	assert.equal(await field.inputValue(), 'Welcome');
	await field.fill('Come on Sunday');
	await box.getByRole('button', { name: /^Audio only The sound/ }).click();
	await until(() => page.evaluate(() => window.sent), (s) => s.length === 1 && s[0].text === 'Come on Sunday', 'shared with the words');
	assert.deepEqual(await page.evaluate(() => window.copied), ['Come on Sunday']);
	await page.locator('#toast').getByText('Note copied too. Paste it if the app leaves it out.').waitFor();
	assert.equal((await theClip(page)).note, 'Welcome');
	box = await open();
	await box.getByRole('switch').click();
	await box.getByRole('button', { name: /^Audio only The sound/ }).click();
	await until(() => page.evaluate(() => window.sent), (s) => s.length === 2 && s[1].text === undefined, 'without');
	assert.equal(await page.evaluate(() => window.copied.length), 1);
	box = await open();
	assert.equal(await box.getByRole('switch').getAttribute('aria-checked'), 'false', 'remembered');
});

check('where the share sheet takes no words the file goes alone, and the note is still copied', { recordings: talk(), pc: offline }, async (page) => {
	const info = await talkPage(page);
	await sharing(page, false);
	await info.locator('.cp-bar').getByRole('button', { name: 'Share' }).click();
	await page.getByRole('dialog', { name: 'Share or save Clip 1' }).getByRole('button', { name: /^Audio only The sound/ }).click();
	await until(() => page.evaluate(() => window.sent), (s) => s.length === 1 && s[0].text === undefined, 'shared');
	assert.deepEqual(await page.evaluate(() => window.copied), ['Welcome']);
});

/** The next [cmd] the page sends is never answered: the connection goes instead. */
const loseNext = (pc, cmd) => {
	const take = pc.take.bind(pc);
	pc.take = (ws, m) => { if (m.type === 'cmd' && m.cmd === cmd) { pc.got.push(m); pc.take = take; pc.drop(); } else take(ws, m); };
};
/** What the page says from here on. */
const listen = (page) => page.evaluate(() => { window.said = []; const say = toast; toast = (words, action) => { window.said.push(words); say(words, action); }; });
const requestsMade = (pc) => pc.commands('video.request').length;
const hellos = (pc) => pc.got.filter((m) => m.type === 'hello').length;
/** A video asked for with Download when ready, on a PC that has answered. */
async function askedAndWanted(page, pc) {
	await connected(page);
	const info = await talkPage(page);
	await info.getByRole('button', { name: /Extract video/ }).click();
	await until(() => requestsMade(pc), (k) => k === 1, 'asked');
	await page.evaluate(() => fetchWhenReady('one.mkv', 'c1', 'full', 'Welcome', 31000));
	await listen(page);
	return info;
}

for (const [cmd, sent] of [['video.request', 3], ['video.list', 2]]) {
	check('the app’s own asking, cut off at ' + cmd + ', stays due and goes once on the next connection, without a word', { recordings: talk(), pc: cutter }, async (page, pc) => {
		const info = await askedAndWanted(page, pc);
		loseNext(pc, cmd);
		await tighten(page, info);
		await until(() => hellos(pc), (k) => k === 2, 'connected again');
		await until(() => requestsMade(pc), (k) => k === sent, 'asked on the new connection');
		pc.event('video.jobs', { jobs: pc.jobs });
		await page.clock.runFor(3000);
		assert.equal(requestsMade(pc), sent, 'once');
		assert.deepEqual((await page.evaluate(() => window.said)).filter((w) => !/^Tightened: /.test(w)), []);
	});
}

check('the app’s own asking, refused by the PC, isn’t tried again, and says nothing', { recordings: talk(), pc: cutter }, async (page, pc) => {
	const info = await askedAndWanted(page, pc);
	pc.on['video.request'] = () => ({ refused: 'bad_times' });
	await tighten(page, info);
	await until(() => requestsMade(pc), (k) => k === 2, 'asked again');
	await pc.drop();
	await until(() => hellos(pc), (k) => k === 2, 'connected again');
	await page.clock.runFor(1000);
	pc.event('video.jobs', { jobs: pc.jobs });
	await page.clock.runFor(3000);
	assert.equal(requestsMade(pc), 2);
	assert.deepEqual((await page.evaluate(() => window.said)).filter((w) => !/^Tightened: /.test(w)), []);
});

check('Tighten and the clip’s page use the phone’s words', { recordings: talk(), pc: offline }, async (page) => {
	const info = await talkPage(page);
	await info.getByRole('button', { name: 'More for this clip' }).waitFor();
	const files = info.getByRole('button', { name: /^Files/ });
	assert.equal(await files.getAttribute('title'), 'Show the files');
	await files.click();
	assert.equal(await files.getAttribute('title'), 'Hide the files');
	await info.getByRole('button', { name: 'Tighten', exact: true }).click();
	const sheet = sheetOf(page);
	for (const name of [/Start and end/, /Pauses in the middle/]) {
		const sw = sheet.getByRole('switch', { name });
		await sw.click();
		assert.match(await sw.innerText(), /Left as they are/);
		await sw.click();
		assert.doesNotMatch(await sw.innerText(), /Left as they are/);
	}
	await sheet.getByRole('button', { name: 'Tighten', exact: true }).click();
	await page.locator('#toast').getByText('Tightened: 0:05 of quiet cut out').waitFor();
	await page.locator('#toast').getByRole('button', { name: 'Undo' }).click();
	await info.getByText('Cut out the quiet parts').waitFor();
	assert.equal((await theClip(page)).endMs, 31000);
});

check('the Tighten sheet stops watching its picture when it closes', { recordings: talk(), pc: offline }, async (page) => {
	const info = await talkPage(page);
	await page.evaluate(() => {
		const Real = window.ResizeObserver;
		window.watching = new Set();
		window.ResizeObserver = class extends Real {
			observe(el) { if (el.closest('.ti-wave')) window.watching.add(this); super.observe(el); }
			disconnect() { window.watching.delete(this); super.disconnect(); }
		};
	});
	const watching = () => page.evaluate(() => window.watching.size);
	for (const shut of [() => sheetOf(page).getByRole('button', { name: 'Close' }).click(), () => sheetOf(page).getByRole('button', { name: 'Tighten', exact: true }).click()]) {
		await info.getByRole('button', { name: 'Tighten', exact: true }).click();
		await sheetOf(page).locator('.ti-wave').waitFor();
		await page.evaluate(() => render());
		await sheetOf(page).locator('.ti-wave').waitFor();
		assert.equal(await watching(), 1, 'one, however often it is rebuilt');
		await shut();
		await sheetOf(page).waitFor({ state: 'detached' });
		assert.equal(await watching(), 0);
	}
});

check('sharing the video copies the note and says to paste it', { recordings: talk() }, async (page, pc) => {
	pc.jobs = [{ id: 'j', file: 'one.mkv', clipId: 'c1', n: 1, title: 'Welcome', state: 'done', created: 1, video: { w: 1920, h: 1080, bytes: 398458880 } }];
	await connected(page);
	const info = await talkPage(page);
	await sharing(page);
	await info.locator('.cp-bar').getByRole('button', { name: 'Share' }).click();
	await page.getByRole('dialog', { name: 'Share or save Clip 1' }).getByRole('button', { name: /^Video The extracted/ }).click();
	await page.locator('#toast').getByText('Note copied. Paste it when you share the video.').waitFor();
	assert.deepEqual(await page.evaluate(() => window.copied), ['Welcome']);
});

check('Clip Studio’s export is shared with the note, from the same sheet', { recordings: talk(), pc: offline }, async (page) => {
	await keepTalk(page);
	await page.reload();
	await openNew(page);
	await addWords(page, 'First');
	await studio(page).getByRole('button', { name: 'Export', exact: true }).click();
	await studio(page).getByRole('button', { name: 'Export video' }).click();
	const key = studio(page).locator('[data-key=made-share]');
	await key.waitFor({ timeout: 60000 });
	await sharing(page);
	await key.click();
	const box = page.getByRole('dialog', { name: 'Share or save Clip 1' });
	assert.equal(await box.getByRole('textbox', { name: 'Note to send' }).inputValue(), 'Welcome');
	await box.getByRole('button', { name: 'Video The video as you made it' }).click();
	await until(() => page.evaluate(() => window.sent), (s) => s.length === 1 && s[0].text === 'Welcome', 'shared with the note');
	await box.waitFor({ state: 'detached' });
	assert.equal(await studio(page).count(), 1, 'still in Clip Studio');
});

/* ---------------- Clip Studio is leaving the browser version ---------------- */

const LEAVING = 'Clip Studio is leaving the browser version';
const leavingRow = (page) => page.locator('#view .pj-line');
const projectsSheet = (page) => page.getByRole('dialog', { name: 'Clip Studio projects' });
const playerTools = (page) => page.locator('dialog.pl-page .pl-tool-label').allTextContents();
const clipKeysSaid = (page) => page.locator('dialog.ci-page .cp-label').allTextContents();
/** Clips with videos the browser can play. */
const made3Served = (pc) => { made3(pc); pc.on['video.fetch'] = () => ({ state: 'ready', token: 't' }); };
/** Every record of the studio store, its pictures as their sizes. */
const records = (page) => page.evaluate(async () => JSON.stringify(await Projects.records(), (k, v) => (v instanceof Blob ? 'blob ' + v.size : v)));

check('Clip Studio leaving: a clip without projects has no way in anywhere', { recordings: videoPair(), pc: made3Served }, async (page) => {
	await serveVideo(page, 'walk.webm');
	await connected(page);
	await keepSound(page, 'session-a', { seconds: 60, at: 5 * MIN });
	await tab(page, 'Recordings');
	const none = async (what) => assert.equal(await page.getByRole('button', { name: /Clip Studio/ }).count() + await page.getByRole('menuitem', { name: /Clip Studio/ }).count(), 0, what);
	await none('Recordings');
	assert.equal(await leavingRow(page).count(), 0);
	await page.getByRole('button', { name: /^Videos, 3/ }).click();
	await page.locator('.vd-row').first().waitFor();
	await none('Videos');
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).waitFor();
	await page.getByRole('button', { name: 'More for Clip 1' }).click();
	await page.getByRole('dialog').getByText('Edit audio').waitFor();
	await none('the row’s menu');
	await page.keyboard.press('Escape');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	await page.locator('dialog.ci-page').waitFor();
	assert.deepEqual(await clipKeysSaid(page), ['Edit note', 'Edit audio', 'Share']);
	const wide = await page.locator('dialog.ci-page .cp-key').evaluateAll((all) => all.map((k) => Math.round(k.getBoundingClientRect().width)));
	assert.ok(Math.max(...wide) - Math.min(...wide) <= 1, 'even keys: ' + wide);
	await page.keyboard.press('Escape');
	await page.locator('dialog.ci-page').waitFor({ state: 'detached' });
	await playWelcome(page);
	assert.deepEqual(await playerTools(page), ['Edit note', 'Edit audio', 'Share']);
	await page.evaluate(() => { const r = recordings.find((x) => x.file === 'session-a'), c = r.clips[0]; watchVideo(r, c, latestVideos('one.mkv')[c.id], 'one.mkv'); });
	await page.locator('dialog.pl-page .pl-pic.video').waitFor();
	assert.deepEqual(await playerTools(page), ['Edit note', 'Edit audio', 'Share']);
});

check('Clip Studio leaving: a clip with a project has its ways in, once the projects are read', { recordings: videoPair(), pc: made3Served }, async (page) => {
	await serveVideo(page, 'walk.webm');
	await connected(page);
	await keepSound(page, 'session-a', { seconds: 60, at: 5 * MIN });
	await keepRecords(page, [['one.mkv|c1', releasedVideo({ words: [mine], dirty: true })]]);
	/* read late: the page is drawn again when they are in */
	await page.addInitScript(() => { const all = IDBObjectStore.prototype.getAll; IDBObjectStore.prototype.getAll = function (...a) { const q = all.apply(this, a); if (this.name !== 'studio') return q; const held = {}; q.onsuccess = () => setTimeout(() => { held.result = q.result; held.onsuccess && held.onsuccess(); }, 1500); return held; }; });
	await page.reload();
	await connected(page);
	await tab(page, 'Recordings');
	await page.clock.runFor(2000);
	await leavingRow(page).waitFor();
	await page.getByRole('button', { name: /^Videos, 3/ }).click();
	await page.locator('.vd-row').last().getByRole('button', { name: /^Clip Studio/ }).waitFor();
	assert.equal(await page.getByRole('button', { name: /^Clip Studio/ }).count(), 1, 'only the clip with a project');
	await tab(page, 'Recordings');
	await page.getByRole('button', { name: 'More for Clip 1' }).click();
	await page.getByRole('dialog').getByRole('button', { name: 'Clip Studio' }).waitFor();
	await page.keyboard.press('Escape');
	await page.getByRole('button', { name: /^Clip info: Welcome/ }).click();
	await page.locator('dialog.ci-page').waitFor();
	assert.deepEqual((await clipKeysSaid(page)), ['Edit note', 'Edit audio', 'Clip Studio', 'Share']);
	await page.keyboard.press('Escape');
	await page.locator('dialog.ci-page').waitFor({ state: 'detached' });
	await playWelcome(page);
	assert.deepEqual(await playerTools(page), ['Edit note', 'Edit audio', 'Clip Studio', 'Share']);
	await page.evaluate(() => { const r = recordings.find((x) => x.file === 'session-a'), c = r.clips[0]; watchVideo(r, c, latestVideos('one.mkv')[c.id], 'one.mkv'); });
	await page.locator('dialog.pl-page .pl-pic.video').waitFor();
	assert.deepEqual(await playerTools(page), ['Edit note', 'Edit audio', 'Clip Studio', 'Share']);
});

csCheck('no New project, a notice, and no way to a clip without projects', sound, async (page) => {
	await keepRecords(page, worked());
	await openList(page);
	const text = await list(page).innerText();
	assert.match(text, /Clip Studio is leaving the browser version\s+Finish and export the projects you want to keep\. New ones are made in the Android app\./);
	assert.equal(await list(page).getByRole('button', { name: /New project/ }).count(), 0);
	assert.equal(await list(page).locator('.pj-leaving svg').count(), 1);
	/* the other clip has none: not offered in the editor */
	await openRow(page, 'Project 1');
	await studio(page).getByRole('button', { name: 'More' }).click();
	await studio(page).getByRole('menuitem', { name: 'Rename project' }).waitFor();
	assert.equal(await studio(page).getByRole('menuitem', { name: 'Choose another clip' }).count(), 0);
});

const threeProjects = () => [...worked(), ['session-a|c1|abc', released({ name: 'Another', words: [mine], dirty: true })], ['session-a|c2|x', released({ name: 'Talk', words: [mine], dirty: true })], ['session-a|gone', released({ dirty: true })]];

csCheck('Recordings has one row for the projects; its sheet lists the clips and opens them', sound, async (page) => {
	await tab(page, 'Recordings');
	assert.equal(await leavingRow(page).count(), 0);
	await keepRecords(page, threeProjects());
	await leavingRow(page).waitFor();
	/* the one of a clip that isn't here can't be opened, and isn't counted */
	assert.equal(await leavingRow(page).innerText(), LEAVING + '\n3 projects to finish');
	await until(() => leavingRow(page).boundingBox(), (b) => b && b.height >= 44, 'a row at least 44 tall');
	await page.setViewportSize({ width: 390, height: 844 });
	assert.equal(await leavingRow(page).locator('b').evaluate((b) => Math.round(b.getBoundingClientRect().height / parseFloat(getComputedStyle(b).lineHeight))), 1, 'the title on one line');
	await leavingRow(page).click();
	const rows = projectsSheet(page).locator('.ci-row');
	await rows.first().waitFor();
	assert.deepEqual(await rows.evaluateAll((all) => all.map((b) => [b.querySelector('b').textContent, b.querySelector('small').textContent])),
		[['Clip 1 – Welcome', 'Saturday 26 Dec · 2 projects'], ['Clip 2 – Sermon', 'Saturday 26 Dec · 1 project']]);
	await rows.nth(1).click();
	await list(page).locator('.pj-row').waitFor();
	assert.deepEqual((await rowNames(page)).map((n) => n.split(', ')[0]), ['Talk']);
	/* the editor's other clip is the one with projects */
	await openRow(page, 'Talk');
	await studio(page).getByRole('button', { name: 'More' }).click();
	await studio(page).getByRole('menuitem', { name: 'Choose another clip' }).waitFor();
	await page.keyboard.press('Escape');
	await backToList(page);
	/* the last of that clip: the page closes onto the sheet it came from */
	await list(page).getByRole('button', { name: 'More about Talk' }).click();
	await page.getByRole('menuitem', { name: 'Delete project' }).click();
	await list(page).getByRole('button', { name: 'Undo' }).waitFor();
	await page.clock.runFor(7000);
	await list(page).waitFor({ state: 'detached' });
	await until(() => rows.count(), (n) => n === 1, 'one clip left');
	assert.equal(await leavingRow(page).innerText(), LEAVING + '\n2 projects to finish');
});

csCheck('deleting the last project closes the page and takes the row away', sound, async (page) => {
	await keepRecords(page, worked());
	await tab(page, 'Recordings');
	assert.equal(await leavingRow(page).innerText(), LEAVING + '\n1 project to finish');
	await leavingRow(page).click();
	await projectsSheet(page).locator('.ci-row').click();
	await list(page).getByRole('button', { name: 'More about Project 1' }).click();
	await page.getByRole('menuitem', { name: 'Delete project' }).click();
	await page.clock.runFor(7000);
	await list(page).waitFor({ state: 'detached' });
	await projectsSheet(page).waitFor({ state: 'detached' });
	assert.equal(await leavingRow(page).count(), 0);
});

csCheck('loading this version over an older one’s projects loses nothing', sound, async (page) => {
	await keepRecords(page, threeProjects().slice(0, 3));
	await keepOld(page);
	await page.evaluate(() => VS.keep('old', { words: [{ id: 'w', kind: 'text', text: 'Older still', from: 0, to: 4000 }], photos: [] }));
	const before = await records(page);
	await page.reload();
	await connected(page);
	await tab(page, 'Recordings');
	await leavingRow(page).waitFor();
	assert.equal(await records(page), before);
});

describe('the browser version', { concurrency: 3 }, () => {
	for (const [name, run] of checks) test(name, { timeout: 90000 }, run);
});
