/*
 * OBS Director: OBS's sound in a session. Once a recording's sound (.m4a) is saved here, it takes the place of this
 * browser's own copy of the mix in the parts of a session OBS recorded. Nothing is encoded again: a stretch of the session
 * says which file and how far off the recording's clock it is, and the sound is put together when it is wanted.
 *
 * This file is the part that only reckons (the phone app's core/SwapPlan.kt, core/SwapLineUp.kt and audio/Align.kt):
 * a page script (window.SwapSound) and a node module for the checks. Reading, decoding and storing are app.js's.
 *
 * A stretch ("span") is {file, fromMs, toMs, fileStartMs, swapped?, alignMs?, swapFailed?}: session time t is at
 * fileStartMs + (t - fromMs) + alignMs in the copy.
 */
'use strict';
(function () {

/** a jump in the copy's time, between two stretches of one file, up to which its sound runs straight through */
const STRAIGHT_MS = 1000;
/** ends this close take one offset */
const AGREE_MS = 20;
/** the shortest stretch that is measured */
const SHORTEST_MS = 5000;
const WINDOW_MS = 20000, SEARCH_WINDOW_MS = 10000, MARGIN_MS = 500, WIDE_MARGIN_MS = 2000, MOST_CHANGES = 12, TRIES = 12;
const MIN_CONFIDENCE = 0.6;

/** A short click about sample 4815 (48 kHz; [at] is the middle of its energy), as AAC (ADTS) with its usual 1024 samples of lead. */
const CLICK = { base64: '//FMQAOf/N4CAExhdmM2MC4zMS4xMDIAAjBADv/xTEABf/wBGCAH//FMQAF//AEYIAf/8UxAAX/8ARggB//xTEABf/wBGEAH//FMQCGf/AEYmGw9v2/Q9AAH3fb7j7fcEb0Cx8BLEyX5hCzJJxKdpQcmtouAQVCzqyx4pBsCsB1uiVlEGk/B1Rd4MqF8s7T8it95J4yFGATgUMnRKJgE1g/0YOedIlixMfxiEFZNtAkwpCNArVtrQbsbY6CEBpMa8EETVDwYOzwAA5p7hAAD61RQQAAIrTnYAAAEYFmxJoAAdVfdfZfpQAAAAASmgIqh48ISYgAAAAA5yyCaZTklyQAAAAAlHaSQjB4JG5YtyjM9EAAAAAAAAjRl1tDx+exTZ1h1jIAAAAAAAA+rdf6a5XIhJ3gAAAAAAAASrQiIodSoyaGonEosAkok7kAAAAAAAAAADv/xTEABf/wBGOAH//FMQAF//AEYIAf/8UxAAX/8ARggB//xTEABf/wBGCAH//FMQAF//AEYIAc=', at: 4815 + 1024 };

/** What to add to a session time of [x] to get the time in its file's copy. */
const shiftOf = (x) => x.fileStartMs + (x.alignMs || 0) - x.fromMs;

/** The session times of swapped stretch [x] that a copy [lengthMs] long holds, or null. */
function covered(x, lengthMs) {
	const by = shiftOf(x), a = Math.max(x.fromMs, -by), b = Math.min(x.toMs, lengthMs - by);
	return b > a ? [a, b] : null;
}

/** Where the copies' sound is in a session, in order, without overlaps: [{fromMs, toMs, file, atMs (in the copy)}]. */
function copyParts(spans, lengths) {
	const out = [];
	for (const x of spans.filter((s) => s.swapped && lengths[s.file] > 0).sort((a, b) => a.fromMs - b.fromMs)) {
		const c = covered(x, lengths[x.file]);
		if (!c) continue;
		const last = out[out.length - 1], a = last ? Math.max(c[0], last.toMs) : c[0];
		if (c[1] > a) out.push({ fromMs: a, toMs: c[1], file: x.file, atMs: a + shiftOf(x) });
	}
	return out;
}

/**
 * What makes up [fromMs]..[toMs] of a session: the copies where its stretches are swapped and the copy is here
 * ([lengths]: file to length), the browser's own pieces ([segs]: {startMs, durMs}) everywhere else. In order:
 * {fromMs, toMs, file, atMs} or {fromMs, toMs, seg, atMs (into the piece)}.
 */
function plan(spans, lengths, segs, fromMs, toMs) {
	const copies = copyParts(spans, lengths), out = [];
	for (const p of copies) {
		const a = Math.max(fromMs, p.fromMs), b = Math.min(toMs, p.toMs);
		if (b > a) out.push({ fromMs: a, toMs: b, file: p.file, atMs: p.atMs + a - p.fromMs });
	}
	for (const s of segs) {
		let at = Math.max(fromMs, s.startMs);
		const end = Math.min(toMs, s.startMs + (s.durMs || 30000));
		const own = (b) => { if (b > at) out.push({ fromMs: at, toMs: b, seg: s, atMs: at - s.startMs }); };
		for (const p of copies) {
			if (p.toMs <= at || p.fromMs >= end) continue;
			own(p.fromMs);
			at = Math.max(at, p.toMs);
		}
		own(end);
	}
	return out.sort((a, b) => a.fromMs - b.fromMs);
}

/** The own pieces that lie wholly inside what the copies hold: the ones that can go. */
function removable(spans, lengths, segs) {
	const runs = [];
	for (const p of copyParts(spans, lengths)) {
		const last = runs[runs.length - 1];
		if (last && p.fromMs - last[1] <= 1) last[1] = Math.max(last[1], p.toMs); else runs.push([p.fromMs, p.toMs]);
	}
	return segs.filter((s) => s.durMs > 0 && runs.some(([a, b]) => s.startMs >= a && s.startMs + s.durMs <= b));
}

/**
 * [spans] with the lined-up ones ([lined]: place in spans to [{fromMs, toMs, alignMs}]) swapped, each with its own offset;
 * then, where one file's time runs straight through a hole (a lost connection), the hole is filled from it.
 */
function apply(spans, lined) {
	const out = [];
	spans.forEach((s, i) => {
		const parts = lined.get(i);
		if (!parts) return out.push(Object.assign({}, s));
		for (const p of parts) {
			const x = Object.assign({}, s, { fromMs: p.fromMs, toMs: p.toMs, fileStartMs: s.fileStartMs + p.fromMs - s.fromMs, swapped: true, alignMs: Math.round(p.alignMs * 100) / 100 });
			delete x.swapFailed;
			out.push(x);
		}
	});
	out.sort((a, b) => a.fromMs - b.fromMs);
	const joined = [];
	for (const x of out) {
		const a = joined[joined.length - 1];
		if (a && a.swapped && x.swapped && a.file === x.file) {
			const jump = shiftOf(x) - shiftOf(a), hole = x.fromMs - a.toMs;
			if (hole >= -2 && Math.abs(jump) <= AGREE_MS) { a.toMs = Math.max(a.toMs, x.toMs); continue; }
			if (hole > 0 && Math.abs(jump) <= STRAIGHT_MS) a.toMs = x.fromMs;
		}
		joined.push(x);
	}
	return joined;
}

/* ------------------------------------------------------------------ lining one stretch up (core/SwapLineUp.kt) */

/**
 * How much later the copy runs than the recording's clock said along [fromMs]..[toMs]: measured at both ends and, where
 * they disagree, halved until the change is found. [sound]: {gapped(from, to), measure(from, length, margin) -> offset or
 * null, quietest(ms) -> ms}, each may be async. -> {stretches} | {tooShort: true} | {failed: true}
 */
async function lineUp(fromMs, toMs, sound) {
	const length = toMs - fromMs;
	if (length < SHORTEST_MS) return { tooShort: true };
	/* shorter windows where the long ones all touch a hole in this browser's own sound */
	let got;
	for (const window of new Set([WINDOW_MS, SEARCH_WINDOW_MS, SHORTEST_MS].map((w) => Math.min(w, length)))) {
		got = await lineUpBy(window, fromMs, toMs, sound);
		if (!got.failed) return got;
	}
	return got;
}
async function lineUpBy(window, fromMs, toMs, sound) {
	const length = toMs - fromMs, last = toMs - window;
	const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
	const at = async (t, len, margin) => {
		if (await sound.gapped(t, t + len)) return null;
		const offset = await sound.measure(t, len, margin);
		return offset == null ? null : { at: t + len / 2, offset };
	};
	/* windows tried from [first] on, [step] apart */
	const near = async (first, step, margin) => {
		for (const t of new Set(Array.from({ length: TRIES }, (_, i) => clamp(first + i * step, fromMs, last)))) {
			const got = await at(t, window, margin);
			if (got) return got;
		}
		return null;
	};
	let head = await near(fromMs + Math.min(1000, length - window), 2000, MARGIN_MS);
	const tailFirst = last - Math.min(1000, length - window);
	const tail = (await near(tailFirst, -2000, MARGIN_MS)) || (await near(tailFirst, -2000, WIDE_MARGIN_MS));
	if (!head && !tail) head = await near(fromMs + (length - window) / 2, 7000, WIDE_MARGIN_MS);
	const a = head || tail;
	if (!a) return { failed: true };
	const b = tail || a;
	if (Math.abs(a.offset - b.offset) <= AGREE_MS) return { stretches: [{ fromMs, toMs, alignMs: (a.offset + b.offset) / 2 }] };
	/* the moments it changes at, each with the offset from there on */
	const changes = [];
	let tooMany = false;
	const change = async (p, q) => {
		changes.push([clamp(await sound.quietest((p.at + q.at) / 2), p.at, q.at), q.offset]);
		if (changes.length > MOST_CHANGES) tooMany = true;
	};
	const halve = async (p, q) => {
		if (tooMany || Math.abs(p.offset - q.offset) <= AGREE_MS) return;
		if (q.at - p.at <= SEARCH_WINDOW_MS) return change(p, q);
		const mid = (p.at + q.at) / 2, len = Math.min(SEARCH_WINDOW_MS, window);
		const margin = Math.max(MARGIN_MS, Math.round(Math.abs(p.offset - q.offset)) + MARGIN_MS);
		let m = null;
		for (const d of [0, -3000, 3000]) {
			const got = await at(clamp(mid + d - len / 2, fromMs, toMs - len), len, margin);
			if (got && got.at > p.at && got.at < q.at) { m = got; break; }
		}
		if (!m) return change(p, q);
		await halve(p, m);
		await halve(m, q);
	};
	await halve(a, b);
	if (tooMany) return { failed: true };
	const stretches = [];
	let start = fromMs, offset = a.offset;
	for (const [t, next] of changes.sort((x, y) => x[0] - y[0])) {
		if (t > start) stretches.push({ fromMs: start, toMs: t, alignMs: offset });
		start = Math.max(start, t);
		offset = next;
	}
	if (toMs > start) stretches.push({ fromMs: start, toMs, alignMs: offset });
	return { stretches };
}

/* ------------------------------------------------------------------ matching two sounds (audio/Align.kt) */

/** Mean absolute level per millisecond. */
function envelope(x, per) {
	const out = new Float32Array(Math.floor(x.length / per));
	for (let i = 0; i < out.length; i++) {
		let s = 0;
		for (let k = i * per, e = k + per; k < e; k++) s += Math.abs(x[k]);
		out[i] = s / per;
	}
	return out;
}
function hasSound(e) {
	let mean = 0, spread = 0;
	for (const v of e) mean += v;
	mean /= e.length || 1;
	if (mean < 1e-3) return false;
	for (const v of e) spread += (v - mean) * (v - mean);
	return spread / e.length > 1e-7;
}
/** Whether there is anything in [x] (at [rate]) to line up with. */
const audible = (x, rate) => hasSound(envelope(x, Math.round(rate / 1000)));
/** Where the loudest [len]-step window starts. */
function loudest(e, len) {
	if (len >= e.length) return 0;
	let sum = 0;
	for (let i = 0; i < len; i++) sum += e[i];
	let best = sum, at = 0;
	for (let i = len; i < e.length; i++) {
		sum += e[i] - e[i - len];
		if (sum > best) { best = sum; at = i - len + 1; }
	}
	return at;
}
/** Normalised cross-correlation of [a] with [b] from [off]; null if out of range or flat. */
function ncc(a, b, off) {
	const n = a.length;
	if (off < 0 || off + n > b.length) return null;
	let ma = 0, mb = 0;
	for (let i = 0; i < n; i++) { ma += a[i]; mb += b[off + i]; }
	ma /= n; mb /= n;
	let num = 0, da = 0, db = 0;
	for (let i = 0; i < n; i++) {
		const x = a[i] - ma, y = b[off + i] - mb;
		num += x * y; da += x * x; db += y * y;
	}
	return da <= 1e-12 || db <= 1e-12 ? null : num / Math.sqrt(da * db);
}
const breathe = () => new Promise((res) => setTimeout(res, 0));
/**
 * [live]: mono sound at [rate]; [copy]: the other, starting [marginMs] before it and ending [marginMs] after it.
 * -> {alignMs (how much later it is in [copy]), confidence} or null. The page gets a turn as it goes.
 */
async function find(live, copy, rate, marginMs = MARGIN_MS) {
	const per = Math.round(rate / 1000);
	if (live.length < per * 1000) return null;
	const le = envelope(live, per), se = envelope(copy, per);
	if (!hasSound(le)) return null;
	let best = -2, bestLag = 0, since = 0;
	for (let lag = -marginMs; lag <= marginMs; lag++) {
		const c = ncc(le, se, marginMs + lag);
		if (c != null && c > best) { best = c; bestLag = lag; }
		if ((since += le.length) > 3e6) { since = 0; await breathe(); }
	}
	if (best < MIN_CONFIDENCE) return null;
	/* refined at the full rate, 10 ms either side, on the loudest second */
	const win = Math.min(live.length, rate), start = loudest(le, Math.floor(win / per)) * per;
	const a = live.subarray(start, Math.min(live.length, start + win)), around = (marginMs + bestLag) * per + start;
	let fine = -2, fineLag = 0;
	for (let d = -10 * per; d <= 10 * per; d++) {
		const c = ncc(a, copy, around + d);
		if (c != null && c > fine) { fine = c; fineLag = d; }
		if ((since += a.length) > 3e6) { since = 0; await breathe(); }
	}
	return { alignMs: bestLag + fineLag / per, confidence: Math.min(1, Math.max(best, fine)) };
}

/** How many samples a decoder adds before the sound, from what it made of the click. */
function delayOf(samples) {
	let e = 0, m = 0;
	for (let i = 0; i < samples.length; i++) { const v = samples[i] * samples[i]; e += v; m += i * v; }
	return e > 0 ? Math.round(m / e - CLICK.at) : 0;
}

const SwapSound = { delayOf, STRAIGHT_MS, SHORTEST_MS, CLICK, shiftOf, covered, copyParts, plan, removable, apply, lineUp, envelope, audible, find };
if (typeof module === 'object' && module.exports) module.exports = SwapSound;
else window.SwapSound = SwapSound;
})();
