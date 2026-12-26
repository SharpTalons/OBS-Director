/*
 * OBS Director: checks of the browser version (src/web) in a real browser, against a stand-in PC (pc.js). Run by CI
 * (.github/workflows/plugin-tests.yaml) on every pull request and before every release:
 *
 *   cd tests/web && npm ci && npx playwright install chromium && npm test
 *
 * Each check has a browser of its own, with nothing kept from another. Any error on the page fails it.
 */
'use strict';
const { test, before, after } = require('node:test');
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
function check(name, { recordings = [], first = false, pc: setup = () => {} }, body) {
	test(name, { timeout: 60000 }, async () => {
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
	});
}

const tab = (page, name) => page.getByRole('navigation', { name: 'Main' }).getByRole('button', { name: new RegExp('^' + name) }).click();
const connected = (page) => page.getByText('Connected to BOOTH-PC', { exact: true }).waitFor();
/** The date boxes on Recordings, newest first: "26 Dec, 2 recordings · 1 clip". */
const boxes = (page) => page.locator('section.day-box').evaluateAll((all) => all.map((b) => b.getAttribute('aria-label').replace(/^.*?(\d+ Dec)/, '$1')));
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
	await showsBoxes(page, ['27 Dec, 1 recording · 1 clip', '26 Dec, 1 recording · 1 clip']);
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
