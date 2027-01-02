/*
 * OBS Director in a browser. Served by the OBS plugin on TCP 4470; talks to it over a
 * WebSocket on /ws with the same messages the phone app uses (docs/PROTOCOL.md).
 * Everything this page keeps (settings, clips, the session audio for playing clips back)
 * stays in this browser.
 */
'use strict';

/* the plugin writes its own version here as it serves this file */
const VERSION = '@PLUGIN_VERSION@';

/* =============================================================== helpers */

const $ = (sel, root = document) => root.querySelector(sel);

/** h('div.class#id', {attrs}, ...children): a small element builder. */
function h(spec, attrs, ...kids) {
	const m = /^([a-z0-9]+)?((?:[.#][\w-]+)*)$/i.exec(spec) || [];
	const el = document.createElement(m[1] || 'div');
	for (const part of (m[2] || '').match(/[.#][\w-]+/g) || []) {
		if (part[0] === '.') el.classList.add(part.slice(1));
		else el.id = part.slice(1);
	}
	if (attrs && (typeof attrs !== 'object' || attrs instanceof Node || Array.isArray(attrs))) {
		kids.unshift(attrs);
		attrs = null;
	}
	for (const [k, v] of Object.entries(attrs || {})) {
		if (v === undefined || v === null || v === false) continue;
		if (k.startsWith('on')) el.addEventListener(k.slice(2).toLowerCase(), v);
		else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
		else if (k === 'text') el.textContent = v;
		else if (k === 'html') el.innerHTML = v; /* only ever our own icon markup */
		else el.setAttribute(k, v === true ? '' : v);
	}
	for (const kid of kids.flat(Infinity)) {
		if (kid === null || kid === undefined || kid === false) continue;
		el.append(kid instanceof Node ? kid : document.createTextNode(String(kid)));
	}
	return el;
}

const pad2 = (n) => String(n).padStart(2, '0');
/** 01:02:03 */
function tc(ms) {
	const s = Math.max(0, Math.floor(ms / 1000));
	return pad2(Math.floor(s / 3600)) + ':' + pad2(Math.floor(s / 60) % 60) + ':' + pad2(s % 60);
}
/** "45 s", "2 m 05 s" */
function len(ms) {
	const s = Math.round(ms / 1000);
	return s < 60 ? s + ' s' : Math.floor(s / 60) + ' m ' + pad2(s % 60) + ' s';
}
/** the clip button's length: 1:06, 12:30, 1:02:03 */
function clipLength(ms) {
	const s = Math.max(0, Math.floor(ms / 1000));
	const hh = Math.floor(s / 3600), mm = Math.floor(s / 60) % 60, ss = s % 60;
	return hh > 0 ? hh + ':' + pad2(mm) + ':' + pad2(ss) : mm + ':' + pad2(ss);
}
function durationText(ms) {
	const m = Math.round(ms / 60000);
	return m < 60 ? m + ' min' : Math.floor(m / 60) + ' h ' + pad2(m % 60) + ' min';
}
const newId = () => {
	const b = new Uint8Array(16);
	crypto.getRandomValues(b);
	return Array.from(b, (x) => x.toString(16).padStart(2, '0')).join('').replace(/^(.{8})(.{4})(.{4})(.{4})/, '$1-$2-$3-$4-');
};

function icon(name, size = 20) {
	const paths = {
		tighten: '<path d="M4 5v14M20 5v14M7 12h3.5M17 12h-3.5M8.5 10l2 2-2 2M15.5 10l-2 2 2 2"/>',
		startHere: '<path d="M4 6v12M20 12H8M13 7l-5 5 5 5"/>',
		endHere: '<path d="M20 6v12M4 12h12M11 7l5 5-5 5"/>',
		moon: '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>',
		play: '<path d="M7 4l13 8-13 8z"/>',
		replay: '<path d="M4 4v5h5"/><path d="M4.6 14a8 8 0 1 0 1.9-8.3L4 9"/>',
		stop: '<rect x="6" y="6" width="12" height="12" rx="2"/>',
		pause: '<path d="M8 5v14M16 5v14"/>',
		rec: '<circle cx="12" cy="12" r="6"/>',
		plus: '<path d="M12 5v14M5 12h14"/>',
		chev: '<path d="M9 6l6 6-6 6"/>',
		back: '<path d="M15 6l-6 6 6 6"/>',
		tune: '<path d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="17" r="2"/>',
		edit: '<path d="M4 20h4L19 9l-4-4L4 16z"/>',
		down: '<path d="M12 4v11M7 10l5 5 5-5M5 20h14"/>',
		trash: '<path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13"/>',
		send: '<path d="M4 12l16-8-6 16-3-6z"/>',
		volume: '<path d="M4 9v6h4l5 4V5L8 9H4z"/><path d="M16 8.5a5 5 0 0 1 0 7M18.5 6a8.5 8.5 0 0 1 0 12"/>',
		head: '<path d="M4 15v-3a8 8 0 0 1 16 0v3"/><rect x="3" y="14" width="5" height="7" rx="2"/><rect x="16" y="14" width="5" height="7" rx="2"/>',
		pc: '<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M8 20h8M12 16v4"/>',
		browser: '<rect x="3" y="4" width="18" height="16" rx="3"/><path d="M3 9h18"/>',
		power: '<path d="M12 3v9M6.3 7.3a8 8 0 1 0 11.4 0"/>',
		export: '<path d="M12 15V3M7 8l5-5 5 5M5 14v6h14v-6"/>',
		check: '<path d="M5 12l5 5 9-10"/>',
		undo: '<path d="M9 14L4 9l5-5"/><path d="M4 9h10a6 6 0 0 1 0 12h-3"/>',
		redo: '<path d="M15 14l5-5-5-5"/><path d="M20 9H10a6 6 0 0 0 0 12h3"/>',
		close: '<path d="M6 6l12 12M18 6L6 18"/>',
		sync: '<path d="M20 11a8 8 0 0 0-14.3-4.9L4 8"/><path d="M4 4v4h4"/><path d="M4 13a8 8 0 0 0 14.3 4.9L20 16"/><path d="M20 20v-4h-4"/>',
		clock: '<circle cx="12" cy="12" r="8"/><path d="M12 8v4l3 2"/>',
		ticks: '<path d="M2 13l4 4 9-10M10 16l1 1 11-11"/>',
		stage: '<path d="M3 4h9v5a4.5 4.5 0 0 1-9 0z"/><path d="M5.5 7h.01M9.5 7h.01M6 10.3c1 .8 2 .8 3 0"/><path d="M12 10h9v5a4.5 4.5 0 0 1-9 0z"/><path d="M14.5 13h.01M18.5 13h.01M15 17.2c1-.8 2-.8 3 0"/>',
		alert: '<path d="M12 8v5M12 17h.01"/><circle cx="12" cy="12" r="9"/>',
		info: '<path d="M12 11v6M12 7h.01"/><circle cx="12" cy="12" r="9"/>',
		name: '<rect x="3" y="6" width="18" height="12" rx="2"/><path d="M7 10h6M7 14h10"/>',
		rewind: '<path d="M11 19l-8-7 8-7zM21 19l-8-7 8-7z"/>',
		forward: '<path d="M13 19l8-7-8-7zM3 19l8-7-8-7z"/>',
		bookmark: '<path d="M6 3h12v18l-6-4-6 4z"/>',
		tag: '<path d="M3 12V4h8l10 10-8 8z"/><circle cx="7.5" cy="8.5" r="1.5"/>',
		file: '<path d="M6 3h8l4 4v14H6z"/><path d="M9 14l2 2 4-4"/>',
		keyboard: '<rect x="2" y="6" width="20" height="12" rx="2"/><path d="M6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10"/>',
		mute: '<path d="M4 9h4l5-4v14l-5-4H4zM17 9l4 6M21 9l-4 6"/>',
		/* Clip Studio's own: full screen, split at the line, what goes before or after it */
		full: '<path d="M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5"/>',
		split: '<path d="M12 3v18M8 6H5v12h3M16 6h3v12h-3"/>',
		cutBefore: '<path d="M14 3v18M4 9l6 6M10 9l-6 6M18 8h2M18 16h2"/>',
		cutAfter: '<path d="M10 3v18M14 9l6 6M20 9l-6 6M4 8h2M4 16h2"/>',
		bigger: '<path d="M3 19l5-14 5 14M5 14h6M17 6v8M13 10h8"/>',
		smaller: '<path d="M3 19l5-14 5 14M5 14h6M14 10h7"/>',
		copy: '<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3"/>',
		contrast: '<circle cx="12" cy="12" r="8"/><path d="M12 4v16a8 8 0 0 0 0-16z" fill="currentColor"/>',
		palette: '<path d="M12 3a9 9 0 0 0 0 18c1.2 0 1.8-.8 1.8-1.6 0-1.3-1-1.5-1-2.6 0-.8.7-1.4 1.6-1.4H17a4 4 0 0 0 4-4c0-4.6-4-8.4-9-8.4z"/><path d="M7.5 11h.01M10 7.5h.01M14.5 7.5h.01"/>',
		peak: '<path d="M3 17l5-6 4 4 5-8 4 5"/>',
		disk: '<ellipse cx="12" cy="6" rx="8" ry="3"/><path d="M4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6"/>',
		chart: '<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>',
		library: '<rect x="3" y="6" width="14" height="14" rx="2"/><path d="M7 2h12a2 2 0 0 1 2 2v12"/><path d="M9 10l4 3-4 3z"/>',
		chat: '<path d="M4 5h16v11H9l-5 4z"/>',
		mic: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>',
		calendar: '<rect x="3" y="5" width="18" height="16" rx="2"/><path d="M3 10h18M8 3v4M16 3v4"/>',
		timer: '<circle cx="12" cy="13" r="8"/><path d="M12 9v4l2 2M9 2h6"/>',
		tap: '<path d="M9 11V5a2 2 0 0 1 4 0v6M13 10a2 2 0 0 1 4 0v4a6 6 0 0 1-6 6h-1a6 6 0 0 1-5-3l-1.5-3a1.6 1.6 0 0 1 2.8-1.6L9 15"/>',
		vibrate: '<rect x="8" y="4" width="8" height="16" rx="2"/><path d="M4 8v8M20 8v8"/>',
		more: '<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>',
		moreV: '<circle cx="12" cy="5" r="1.2"/><circle cx="12" cy="12" r="1.2"/><circle cx="12" cy="19" r="1.2"/>',
		aspect: '<rect x="3" y="6" width="18" height="12" rx="2"/><path d="M7 12V9h3M17 12v3h-3"/>',
	/* a person in frame corners */
	track: '<path d="M3 7V3h4M17 3h4v4M21 17v4h-4M7 21H3v-4"/><circle cx="12" cy="9" r="2.5"/><path d="M7.5 18c.5-5 8.5-5 9 0"/>',
		cover: '<rect x="4" y="4" width="16" height="16" rx="2"/><path d="M4 15l4-4 4 4 2-2 6 6"/><circle cx="15" cy="9" r="1.5"/>',
		zoomIn: '<circle cx="11" cy="11" r="7"/><path d="M21 21l-5-5M8 11h6M11 8v6"/>',
		zoomOut: '<circle cx="11" cy="11" r="7"/><path d="M21 21l-5-5M8 11h6"/>',
		first: '<path d="M6 5v14M18 6l-7 6 7 6"/>',
		last: '<path d="M18 5v14M6 6l7 6-7 6"/>',
		back5: '<path d="M4 12a8 8 0 1 0 2.4-5.7L4 8.5"/><path d="M4 4v4.5h4.5"/><path d="M13.5 9h-3l-.5 3c.5-.4 1.2-.5 1.8-.5a1.8 1.8 0 0 1 0 3.6c-.8 0-1.5-.4-1.8-1"/>',
		fwd5: '<path d="M20 12a8 8 0 1 1-2.4-5.7L20 8.5"/><path d="M20 4v4.5h-4.5"/><path d="M13.5 9h-3l-.5 3c.5-.4 1.2-.5 1.8-.5a1.8 1.8 0 0 1 0 3.6c-.8 0-1.5-.4-1.8-1"/>',
		setStart: '<path d="M4 4v16M8 7h12M8 12h8M8 17h12"/>',
		setEnd: '<path d="M20 4v16M4 7h12M8 12h8M4 17h12"/>',
		restore: '<path d="M4 12a8 8 0 1 0 2.4-5.7L4 8.5"/><path d="M4 4v4.5h4.5M12 8v4l3 2"/>',
		star: '<path d="M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.9L12 16.9l-5.2 2.8 1-5.9-4.3-4.1 5.9-.8z"/>',
		movie: '<path fill="currentColor" stroke="none" d="M18 4l2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7L5 4H4a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V4z"/>',
		list: '<path d="M9 6h11M9 12h11M9 18h11"/><circle cx="4.5" cy="6" r="1" fill="currentColor"/><circle cx="4.5" cy="12" r="1" fill="currentColor"/><circle cx="4.5" cy="18" r="1" fill="currentColor"/>',
		chevDown: '<path d="M6 9l6 6 6-6"/>',
		starOn: '<path fill="currentColor" d="M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.9L12 16.9l-5.2 2.8 1-5.9-4.3-4.1 5.9-.8z"/>',
		search: '<circle cx="11" cy="11" r="7"/><path d="M21 21l-5-5"/>',
		cut: '<circle cx="6" cy="6" r="3"/><circle cx="6" cy="18" r="3"/><path d="M8.1 8.1L20 20M8.1 15.9L20 4"/>',
		volUp: '<path d="M4 9h4l5-4v14l-5-4H4zM16.5 8.5a5 5 0 0 1 0 7M19 6a8.5 8.5 0 0 1 0 12"/>',
		volDown: '<path d="M4 9h4l5-4v14l-5-4H4zM16.5 8.5a5 5 0 0 1 0 7"/>',
		share: '<path d="M12 15V4M8 8l4-4 4 4M5 13v6h14v-6"/>',
		lock: '<rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/>',
		device: '<rect x="7" y="2.5" width="10" height="19" rx="2.5"/><path d="M11 18.5h2"/>',
		upload: '<path d="M12 15V4M8 8l4-4 4 4M5 19h14"/>',
		log: '<path d="M6 3h9l4 4v14H6z"/><path d="M9 12h7M9 16h7M9 8h3"/>',
		install: '<path d="M12 4v10M8 10l4 4 4-4"/><rect x="4" y="16" width="16" height="4" rx="1.5"/>',
		music: '<path d="M9 18V5l11-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="17" cy="16" r="3"/>',
		photo: '<rect x="3" y="5" width="18" height="14" rx="2"/><circle cx="9" cy="10" r="2"/><path d="M21 16l-5-5-9 8"/>',
		film: '<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4"/>',
		between: '<rect x="2" y="6" width="9" height="12" rx="1.5"/><rect x="13" y="6" width="9" height="12" rx="1.5"/><path d="M11 12h2"/>',
		text: '<path d="M5 6V4h14v2M12 4v16M9 20h6"/>',
		video: '<rect x="3" y="6" width="13" height="12" rx="2"/><path d="M16 10l5-3v10l-5-3z"/>',
	};
	return h('span', { 'aria-hidden': 'true', style: { display: 'inline-flex' }, html: `<svg width="${size}" height="${size}" viewBox="0 0 24 24">${paths[name] || ''}</svg>` });
}

/** localStorage, quietly: a private window or blocked storage just means nothing is kept. */
/** How many times the recordings have been kept anew: what is worked out from them is good until the next. */
let recordingChanges = 0;
const store = {
	get(key, fallback) {
		try {
			const v = localStorage.getItem('obsdirector.' + key);
			return v === null ? fallback : JSON.parse(v);
		} catch {
			return fallback;
		}
	},
	set(key, value) {
		if (key === 'recordings') recordingChanges++;
		try {
			localStorage.setItem('obsdirector.' + key, JSON.stringify(value));
		} catch { /* full or blocked */ }
	},
};

/* =============================================================== log */

/**
 * What went wrong, and when the page was hidden, closed or came back, kept in this browser so it can
 * be sent for diagnosis (Settings, Troubleshooting). Nothing leaves the browser until it is shared.
 */
const applog = {
	items: store.get('log', []),
	add(level, text) {
		this.items.push([Date.now(), level, String(text).slice(0, 300)]);
		if (this.items.length > 400) this.items.splice(0, this.items.length - 400);
		clearTimeout(this.timer);
		this.timer = setTimeout(() => this.flush(), 500);
	},
	flush() { clearTimeout(this.timer); store.set('log', this.items); },
	clear() { this.items = []; store.set('log', []); },
	kb() { return Math.max(1, Math.round(this.text().length / 1024)); },
	text() {
		const head = ['OBS Director page log', 'Page ' + (typeof VERSION === 'string' ? VERSION : '?'), 'Browser ' + navigator.userAgent,
			'Installed as an app: ' + (window.matchMedia('(display-mode: standalone)').matches || navigator.standalone === true),
			'Secure context: ' + window.isSecureContext, 'Written ' + new Date().toISOString(), ''];
		return head.concat(this.items.map(([t, l, m]) => new Date(t).toISOString() + ' ' + l + ' ' + m)).join('\n');
	},
};
window.addEventListener('error', (e) => applog.add('E', (e.message || 'error') + ' at ' + String(e.filename || '').split('/').pop() + ':' + e.lineno));
window.addEventListener('unhandledrejection', (e) => applog.add('E', 'Unhandled promise error: ' + ((e.reason && (e.reason.stack || e.reason.message)) || e.reason)));
/* the last visit ended without the page closing properly: the browser or the phone stopped it */
if (store.get('running', false)) applog.add('W', 'The last visit ended without the page closing. The browser or the phone may have stopped it.');
store.set('running', true);
document.addEventListener('visibilitychange', () => applog.add('I', 'Page ' + document.visibilityState));
window.addEventListener('pagehide', () => { applog.add('I', 'Page closed or put away'); applog.flush(); store.set('running', false); });

/* =============================================================== settings */

function defaultName() {
	const ua = navigator.userAgent;
	const browser = /Edg\//.test(ua) ? 'Edge' : /Firefox\//.test(ua) ? 'Firefox' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'Browser';
	const os = /iPhone/.test(ua) ? 'iPhone' : /iPad/.test(ua) ? 'iPad' : /Windows/.test(ua) ? 'Windows' : /Mac OS/.test(ua) ? 'Mac' : /Android/.test(ua) ? 'Android' : /Linux/.test(ua) ? 'Linux' : 'this computer';
	return browser + ' on ' + os;
}

/**
 * The volume slider's scale, the same as the app's (audio/Loudness.kt). 1-100%, an even step in
 * loudness each: 1% is −40 dB, 25% −20 dB, 50% the mix as OBS sends it, 75% +12 dB, 100% +24 dB.
 */
const Loudness = {
	AS_SENT: 50, MIN_DB: -40, MAX_DB: 24,
	marks: ['−40 dB', '−20', 'As sent', '+12', '+24 dB'],
	db(p) { p = Math.max(1, Math.min(100, p)); return p <= 50 ? this.MIN_DB - this.MIN_DB * (p - 1) / 49 : this.MAX_DB * (p - 50) / 50; },
	gain(p) { return Math.pow(10, this.db(p) / 20); },
	/** for volumes saved before this scale (a gain of 0-3) */
	fromGain(g) {
		if (!(g > 0)) return 1;
		const d = 20 * Math.log10(g);
		return Math.max(1, Math.min(100, Math.round(d <= 0 ? 1 + (d - this.MIN_DB) / -this.MIN_DB * 49 : 50 + d / this.MAX_DB * 50)));
	},
	/** the value in the scale's own terms: "As sent", or how many dB above or below it */
	label(p) { const d = Math.round(this.db(p)); return d === 0 ? 'As sent' : (d > 0 ? '+' : '−') + Math.abs(d) + ' dB'; },
	describe(p) {
		const d = Math.round(this.db(p)), t = Math.pow(2, d / 10);
		if (d === 0) return 'As OBS sends it';
		const words = t >= 1.8 ? 'About ' + (t < 2.5 ? 'twice' : t < 3.5 ? '3 times' : t < 4.5 ? '4 times' : '5 times') + ' as loud' : t > 1.05 ? 'A little louder'
			: t <= 0.12 ? 'Very quiet' : t <= 0.3 ? 'About a quarter as loud' : t <= 0.6 ? 'About half as loud' : 'A little quieter';
		return words + ' (' + (d > 0 ? '+' : '−') + Math.abs(d) + ' dB)' + (d > 0 ? '. A limiter keeps loud parts clean.' : '');
	},
};

/* Text size, the same five steps as the app's core/TextSize.kt, on top of the browser's own. */
const TextSize = { NAMES: ['Smallest', 'Smaller', 'Normal', 'Larger', 'Largest'], FACTORS: [0.8, 0.9, 1, 1.15, 1.3], NORMAL: 2 };
/** How large text is drawn, times the usual 16 px: what canvas lettering is multiplied by. */
let textFactor = 1;
const textScale = () => textFactor;
/** Every size in the stylesheet is in rem, so this one root size carries all the text: no more than twice the usual, unless the browser's own already is. */
function applyTextSize() {
	const root = document.documentElement;
	root.style.fontSize = '';
	const own = parseFloat(getComputedStyle(root).fontSize) / 16 || 1;
	textFactor = Math.min(own * (TextSize.FACTORS[settings.textSize] || 1), Math.max(2, own));
	if (textFactor !== own) root.style.fontSize = (textFactor / own) * 100 + '%';
	root.classList.toggle('bigtext', textFactor >= 1.15);
	/* the stylesheet keeps the page unseen until its text has its size */
	root.classList.add('sized');
}
const settings = Object.assign({
	/** Settings, This browser, Text size: 0 Smallest … 4 Largest */
	textSize: TextSize.NORMAL,
	deviceName: defaultName(),
	autoListen: true,
	/** the volume slider, 1-100% on the loudness scale; 50 = as OBS sends it */
	volumePct: null,
	saveAudio: true,
	keepDays: 30,
	pcClipLists: true,
	/* clips go to the booth list without sending the list (not the controller's: its own go straight on) */
	suggestAuto: false,
	silenceSeconds: 10,
	alertClipping: true,
	alertRecStop: true,
	autoSaveAac: false, // save each OBS recording's sound to this browser as soon as it stops
	syncWant: {}, // {file: true/false}: "Sync when it stops" chosen for one recording, over autoSaveAac
	hiddenObs: [], // OBS recordings taken off the list in this browser (they stay on the PC)
	diskHours: 2,
	dropsPerMinute: 100,
	holdMs: 1000,
	touchSound: 50,
	haptics: 2,
	allowStreamStop: false,
	spaceForClip: true,
	/** how much the live mix is lowered while a saved clip plays, 80-100% */
	duckPct: 80,
	keepScreenOn: true,
	installHintSeen: false,
	/** how fast the spectrum in the player falls, in dB a second (Spectrum.FALLS) */
	spectrumFall: 30,
	/** how wide a band each point of the spectrum covers: a place in Spectrum.AVERAGES (1/12) */
	spectrumAverage: 2,
	/** the spectrum's full screen: its controls are slid away to the side */
	spectrumPanelHidden: false,
	/** "Clip that": how far back the one-tap clip reaches, in seconds */
	clipLastSec: 30,
	/** a running clip asks "Still clipping?" after this many minutes, and again each time after (0 = never) */
	remindMin: 10,
	/** the three-step walkthrough (Connect, Listen, Clip) has been shown */
	walkthroughSeen: false,
	/** how the page looks: 'auto' (Liquid Glass on an iPhone, iPad or Mac, Material You elsewhere), 'material' or 'glass' */
	look: 'auto',
	/** Recordings: clips under their OBS recording ('rec') or one list by day ('all'), from its ⋮ menu */
	/** clips show their tags on Recordings */
	showTags: true,
	/** the name in OBS was chosen (or the default kept) before the first connection; a browser used before keeps its name */
	nameChosen: store.get('settings', null) != null,
}, store.get('settings', {}));
/* kept as stored: a slider shows the nearest step and changes it only when it is slid */
settings.duckPct = Math.min(100, Math.max(80, Number(settings.duckPct) || 80));
if (!(settings.spectrumFall > 0 && settings.spectrumFall < 1000)) settings.spectrumFall = 30;
if (![0, 1, 2, 3, 4, 5].includes(settings.spectrumAverage)) settings.spectrumAverage = 2;
/* always on, as in the app: the session audio is saved, and the controlling device can end the stream */
settings.saveAudio = true;
settings.allowStreamStop = true;
if (!settings.syncWant || typeof settings.syncWant !== 'object') settings.syncWant = {};
/* before 0.8.1 the volume was a gain of 0-3; carry it over onto the loudness scale */
if (settings.volumePct == null) settings.volumePct = 'volume' in settings ? Loudness.fromGain(settings.volume) : 50;
/* a hold shorter than a second is no longer offered for stopping the recording */
if (settings.holdMs < 1000) settings.holdMs = 1000;
delete settings.volume;
function saveSettings() { store.set('settings', settings); }
applyTextSize();

/**
 * The look. Material You everywhere, as in the app, except on Apple's own devices, which get Liquid
 * Glass: translucent, blurred panels over soft colour, Apple's type and controls. An iPad says it is a
 * Mac, so both are caught by the same test. Settings, Look and feel, Look can pick either by hand.
 */
const appleDevice = () => /iPhone|iPad|iPod|Macintosh|Mac OS X/.test(navigator.userAgent) || /^(macOS|iOS)$/.test((navigator.userAgentData && navigator.userAgentData.platform) || '');
function applyLook() {
	const glass = settings.look === 'glass' || (settings.look !== 'material' && appleDevice());
	document.documentElement.classList.toggle('glass', glass);
	const theme = document.querySelector('meta[name="theme-color"]');
	/* the browser's own bar takes the page's ground */
	if (theme) theme.setAttribute('content', getComputedStyle(document.documentElement).getPropertyValue('--ground').trim());
}
applyLook();

let deviceId = store.get('deviceId', '');
if (!/^[A-Za-z0-9-]{16,64}$/.test(deviceId)) {
	deviceId = newId();
	store.set('deviceId', deviceId);
}

/* =============================================================== recordings and clips */

/**
 * One session as this browser knows it: the time it was connected, with its own copy of the mix,
 * and the clips marked in it: {file: the session's id, session: true, startedAt, durationMs, live,
 * clips[], obs[], savedOnPc}. Clip times are ms from the start of the session, so clips don't
 * depend on OBS recording; obs[] says which stretches OBS was recording ({file, fromMs, toMs,
 * fileStartMs}), for the editor's clip lists. Entries from before 0.9.0 (no
 * session flag) are one OBS recording each, in that file's times.
 */
let recordings = store.get('recordings', []);
/* a session left open by a closed page has ended */
for (const r of recordings) r.live = false;
/*
 * Older versions could note the first moments after a change of recording with one file's name and the other's file
 * time. Such a short stretch is put right and joined to its neighbour; clips are in the session's times and stay as they are.
 */
function mendSpans(spans) {
	const short = (x) => x.toMs - x.fromMs <= 5000;
	/* [b] follows [a] at once, in another file, and its file time runs on from a's */
	const runsOn = (a, b) => a.file !== b.file && Math.abs(b.fromMs - a.toMs) <= 100 && Math.abs(b.fileStartMs - (a.fileStartMs + b.fromMs - a.fromMs)) <= 300;
	const out = [];
	for (const x of spans) {
		const a = out[out.length - 1];
		if (a && (a.swapped || x.swapped)) out.push(x);
		else if (a && short(a) && a.fileStartMs < 5000 && runsOn(a, x)) {
			/* the old name with the new file's time */
			out[out.length - 1] = Object.assign({}, x, { fromMs: a.fromMs, fileStartMs: Math.max(0, x.fileStartMs - (x.fromMs - a.fromMs)) });
		} else if (a && short(x) && runsOn(a, x)) {
			/* the new name with the old file's time */
			out[out.length - 1] = Object.assign({}, a, { toMs: x.toMs });
		} else out.push(x);
	}
	return out;
}
{
	let mended = false;
	for (const r of recordings) {
		if (!r.session || !r.obs) continue;
		const spans = mendSpans(r.obs);
		if (spans.length !== r.obs.length) { r.obs = spans; mended = true; }
	}
	if (mended) store.set('recordings', recordings);
}
/** The recordings as kept: with the stretch OBS is recording now, so no save drops it and its sound is never listed apart. */
function keepRecordings() {
	const r = sessionEntry();
	if (!r) return store.set('recordings', recordings);
	const saved = r.obs;
	r.obs = withOpen(r).obs;
	store.set('recordings', recordings);
	r.obs = saved;
}
function saveRecordings() {
	keepRecordings();
	checkWishes();
	setTimeout(reaskVideos, 0);
	scheduleClipLists();
	render();
}
/** Where a stretch begins in its file: what OBS's clock said, plus how far off the copy of its sound runs (swap.js). */
const fileStart = (x) => x.fileStartMs + Math.round(x.alignMs || 0);
/** The OBS recordings an entry covers, in its own timeline. */
const obsSpans = (r) => (r.session ? r.obs || [] : [{ file: r.file, fromMs: 0, toMs: Infinity, fileStartMs: 0 }]);
const obsFiles = (r) => [...new Set(obsSpans(r).map((x) => x.file))];
/**
 * The one OBS recording clip [c] belongs to: the file holding the most of it (a tie: the one it starts in), or null when
 * none holds any. A clip running on into the next recording is listed once, not in both.
 */
function homeFile(r, c) {
	const held = new Map();
	let first = null;
	for (const x of obsSpans(r)) {
		const ms = Math.min(c.endMs, x.toMs) - Math.max(c.startMs, x.fromMs);
		if (ms <= 0) continue;
		held.set(x.file, (held.get(x.file) || 0) + ms);
		if (c.startMs >= x.fromMs && c.startMs < x.toMs) first = x.file;
	}
	const most = Math.max(...held.values());
	const tied = [...held.keys()].filter((f) => held.get(f) === most);
	return tied.includes(first) ? first : tied[0] || null;
}
/** Where clip [c]'s part in OBS recording [file] begins, in the file's time. */
const startInFile = (r, c, file) => Math.min(...obsSpans(r).filter((x) => x.file === file && Math.min(c.endMs, x.toMs) > Math.max(c.startMs, x.fromMs))
	.map((x) => fileStart(x) + Math.max(c.startMs, x.fromMs) - x.fromMs));
/** When clip [c] begins, as it is shown: in the OBS recording it belongs to (from where that takes it up); in none, as clockAt. */
function clipClock(r, c) {
	const full = withOpen(r), home = homeFile(full, c);
	return home ? tc(startInFile(full, c, home)) : clockAt(r, c.startMs);
}
/** An entry's clips as one OBS recording sees them: the clips that belong to it, each one's part inside it, in that file's times. */
function forObsFile(r, file) {
	const spans = obsSpans(r).filter((x) => x.file === file);
	const clips = [];
	for (const c of r.clips) {
		if (homeFile(r, c) !== file) continue;
		const parts = [];
		for (const x of spans) {
			const a = Math.max(c.startMs, x.fromMs), b = Math.min(c.endMs, x.toMs);
			if (b > a) parts.push([fileStart(x) + a - x.fromMs, fileStart(x) + b - x.fromMs]);
		}
		if (!parts.length) continue;
		/* the cut-outs, in the file's times too */
		const skips = cleanSkips(c).flatMap(([kf, kt]) => spans.map((x) => {
			const a = Math.max(kf, x.fromMs), b = Math.min(kt, x.toMs);
			return b > a ? [fileStart(x) + a - x.fromMs, fileStart(x) + b - x.fromMs] : null;
		}).filter(Boolean));
		clips.push(Object.assign({}, c, { startMs: Math.min(...parts.map((p) => p[0])), endMs: Math.max(...parts.map((p) => p[1])), skips }));
	}
	return { file, startedAt: r.startedAt, durationMs: r.durationMs, clips };
}
/**
 * The parts cut out of a clip's middle (Cut out in the editor), as [from, to] in the clip's own
 * times: inside the clip, at least 0.1 s, sorted, overlapping ones merged. Playback, the shared
 * sound, the lists and the PC's videos all leave them out.
 */
function cleanSkips(c, skips = c.skips) {
	const out = [];
	const inside = (skips || []).map(([a, b]) => [Math.max(c.startMs, a), Math.min(c.endMs, b)]).filter(([a, b]) => b - a >= 100).sort((x, y) => x[0] - y[0]);
	for (const k of inside) {
		const last = out[out.length - 1];
		if (last && k[0] <= last[1]) last[1] = Math.max(last[1], k[1]); else out.push([k[0], k[1]]);
	}
	return out;
}
/** What's left of a clip once its cut-outs are taken away. */
const keptMs = (c, skips) => c.endMs - c.startMs - cleanSkips(c, skips).reduce((sum, [a, b]) => sum + b - a, 0);
/** The parts of [from, to] that play, the cut-outs left out. */
function keptParts(from, to, skips) {
	const out = [];
	let at = from;
	for (const [a, b] of cleanSkips({ startMs: from, endMs: to }, skips)) { if (a > at) out.push([at, a]); at = Math.max(at, b); }
	if (to > at) out.push([at, to]);
	return out;
}
/** An entry with the OBS stretch still being recorded, for the session now. */
const withOpen = (r) => (session && session.open && r.file === session.id ? Object.assign({}, r, { obs: r.obs.concat([session.open]) }) : r);
/** Where a moment of an entry is: its place in the OBS recording that holds it; in none, the time of day of a session, else the entry's own time. */
function clockAt(r, ms) {
	const at = r && toObsFile(r, ms);
	if (at) return tc(at[1]);
	if (!r || !r.session) return tc(ms);
	const d = new Date(r.startedAt + ms);
	return pad2(d.getHours()) + ':' + pad2(d.getMinutes()) + ':' + pad2(d.getSeconds());
}
/** The time of day of a moment: 08:58:19. */
function clockText(at) { const d = new Date(at); return pad2(d.getHours()) + ':' + pad2(d.getMinutes()) + ':' + pad2(d.getSeconds()); }
const fileBase = (f) => f.split(/[\\/]/).pop().replace(/\.[^.]*$/, '');
function entryName(r) {
	if (!r.session) return fileBase(r.file);
	const d = new Date(r.startedAt);
	return 'Session ' + d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate()) + ' ' + pad2(d.getHours()) + '.' + pad2(d.getMinutes());
}

/* ---------- the session: this browser's own clock and copy of the mix, whether or not OBS records ---------- */
const SESSION_BREAK_MS = 10 * 60000;
let session = null; // {id, t0, lastSeen, open}
function sessionEntry() { return session ? recordings.find((x) => x.file === session.id) || null : null; }
/** On connecting: carries on the session after a short break, or starts a new one. */
function beginSession() {
	if (session && Date.now() - session.lastSeen < SESSION_BREAK_MS && sessionEntry()) { session.lastSeen = Date.now(); return; }
	if (session) endSession();
	const d = new Date();
	const id = 'session-' + d.getFullYear() + pad2(d.getMonth() + 1) + pad2(d.getDate()) + '-' + pad2(d.getHours()) + pad2(d.getMinutes()) + pad2(d.getSeconds());
	session = { id, t0: performance.now(), lastSeen: Date.now(), open: null };
	for (const r of recordings) r.live = false;
	recordings.unshift({ file: id, session: true, startedAt: Date.now(), durationMs: 0, live: true, clips: [], obs: [], savedOnPc: null });
	saveRecordings();
	sayLive();
}
function endSession() {
	const r = sessionEntry();
	const last = session && (session.open || (session.held && session.held.stretch));
	if (last && r) r.obs.push(last);
	if (r) { r.live = false; r.durationMs = Math.round(sessionNowMs()); }
	audio.endSegment();
	session = null;
	saveRecordings();
}
function sessionNowMs() { return session ? performance.now() - session.t0 : 0; }
/** Session time of what's being heard now: behind the clock by the listening buffer. */
function heardMs() {
	const t = state.stream && audio.ctx ? audio.sessionMsNow() : null;
	return t === null ? sessionNowMs() : t;
}
/** Notes which stretches OBS is recording, from each status. */
function trackObs(s) {
	const r = sessionEntry();
	if (!r) return;
	session.lastSeen = Date.now();
	r.durationMs = Math.round(sessionNowMs());
	/* the session's length, kept every few seconds, so a clip running when the page closes knows where it ended */
	if (Date.now() - (trackObs.kept || 0) > 5000) { trackObs.kept = Date.now(); keepRecordings(); }
	const t = heardMs();
	const heardFile = state.stream && audio.ctx ? audio.fileMsNow() : null;
	const fileMs = heardFile === null ? nowFileTimeMs() : heardFile;
	const o = session.open;
	if (s.recActive && !s.recPaused && s.file) {
		let held = session.held;
		if (!held) {
			if (o && o.file === s.file && Math.abs(fileMs - (o.fileStartMs + (t - o.fromMs))) <= 1000) { o.toMs = Math.round(t); return; }
			const last = o || r.obs[r.obs.length - 1];
			if (o) r.obs.push(o);
			session.open = null;
			/* another file, or its time went back: the name is the PC's now, the time is of the sound heard, which is behind */
			if (last && (last.file !== s.file || fileMs < last.fileStartMs + last.toMs - last.fromMs - 1000)) held = session.held = { from: t, at: Date.now() };
		}
		let from = t;
		if (held) {
			const due = s.fileTimeMs - (heardFile === null ? 0 : audio.delayMs());
			if (Math.abs(fileMs - due) > 2000 && Date.now() - held.at < 5000) {
				/* kept as the status has it, in case the recording stops before they agree */
				held.stretch = { file: s.file, fromMs: Math.round(held.from), toMs: Math.round(t), fileStartMs: Math.max(0, Math.round(due - (t - held.from))) };
				return;
			}
			from = held.from;
			session.held = null;
		}
		/* from its first moment; a file that began later than that starts where it began */
		const start = fileMs - (t - from);
		session.open = { file: s.file, fromMs: Math.round(from - Math.min(0, start)), toMs: Math.round(t), fileStartMs: Math.round(Math.max(0, start)) };
	} else if (o || session.held) {
		r.obs.push(o || session.held.stretch);
		session.open = null;
		session.held = null;
		saveRecordings();
	}
}
/* the open stretch is kept with the entry every few seconds, so a closed page loses at most that */
setInterval(() => { if (sessionEntry()) keepRecordings(); }, 5000);
const clipsText = (n) => (n === 0 ? 'No clips' : n === 1 ? '1 clip' : n + ' clips');

/* ---------- the clip list of one OBS recording and its files, byte for byte as the phone's (core/Exporter.kt, core/ClipLists.kt) ---------- */
/** The tags the files name and colour; anything else is named as typed. */
const FILE_TAGS = { key: ['Key point', 'Yellow'], funny: ['Funny', 'Pink'], story: ['Story', 'Sky'], qa: ['Q&A', 'Cyan'] };
/* what the phone's trim takes off (Kotlin's idea of white space) */
const KT_SPACE = '[\\t-\\r\\x1c-\\x20\\xa0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000]';
const ktTrim = (t) => String(t || '').replace(new RegExp('^' + KT_SPACE + '+|' + KT_SPACE + '+$', 'g'), '');
/** The frame rates editors use: [num]/[den] frames a second, the timecode counting [nominal] a second. */
const FRAME_RATES = [[24000, 1001, 24], [24, 1, 24], [25, 1, 25], [30000, 1001, 30], [30, 1, 30], [50, 1, 50], [60000, 1001, 60], [60, 1, 60]].map(([num, den, nominal]) => ({ num, den, nominal }));
/** The rate nearest [fps]; 30 when the PC hasn't told it. */
function frameRate(fps) {
	if (!(fps > 0)) return FRAME_RATES[4];
	return FRAME_RATES.reduce((a, b) => (Math.abs(b.num / b.den - fps) < Math.abs(a.num / a.den - fps) ? b : a));
}
/** The frame at [ms] of real time, so nothing drifts over a long recording. */
const frameAt = (r, ms) => Math.floor((Math.max(0, Math.round(ms)) * r.num + r.den * 500) / (r.den * 1000));
function timecode(r, frame) {
	const t = Math.floor(frame / r.nominal);
	return pad2(Math.floor(t / 3600)) + ':' + pad2(Math.floor(t / 60) % 60) + ':' + pad2(t % 60) + ':' + pad2(frame % r.nominal);
}
/** The clip list of ONE recording: its [clips] in the file's times, [lengthMs] how long it is, [video] its picture (null: not known). */
function clipListData(recording, clips, lengthMs, video, trueLengthMs = 0) {
	const t = trueLengthMs;
	const list = t <= 0 ? clips : clips.filter((c) => c.startMs < t).map((c) => (c.endMs <= t ? c
		: Object.assign({}, c, { endMs: t, skips: (c.skips || []).filter((k) => k[0] < t).map((k) => [k[0], Math.min(k[1], t)]) })));
	const dot = recording.lastIndexOf('.');
	return { recording, clips: list, video: video || null, rate: frameRate(video && video.fps), lengthMs: t > 0 ? t : Math.max(lengthMs, ...list.map((c) => c.endMs), 0), base: dot < 0 ? recording : recording.slice(0, dot) };
}
/** Without halves of a character, which no file can hold. */
const whole = (t) => String(t).replace(/[\ud800-\udbff](?![\udc00-\udfff])|(^|[^\ud800-\udbff])[\udc00-\udfff]/g, (m, before) => before || '');
const Exporter = {
	URL_TOKEN: '{{RECORDING_URL}}',
	tagNames: (c) => (c.tags || []).map((t) => whole(FILE_TAGS[t] ? FILE_TAGS[t][0] : t)),
	nameOf: (c, i) => { const n = ktTrim(whole(clipLabel(c))).replace(/[ \t\n\x0b\f\r]+/g, ' '); return ktTrim(n) ? n : 'Clip ' + (c.number > 0 ? c.number : i + 1); },
	markers(d) {
		return d.clips.flatMap((c, i) => {
			const mark = (from, to, name, tags, colour, cut) => { const a = frameAt(d.rate, from); return { from: a, frames: Math.max(1, frameAt(d.rate, to) - a), name, tags, colour, cut }; };
			const name = this.nameOf(c, i), first = (c.tags || [])[0];
			return [mark(c.startMs, c.endMs, name, this.tagNames(c).join(', '), (FILE_TAGS[first] || [])[1] || 'Green', false),
				...cleanSkips(c).map(([a, b]) => mark(a, b, 'Leave out', 'Cut out of ' + name, 'Red', true))];
		}).sort((a, b) => a.from - b.from || (a.cut ? 1 : 0) - (b.cut ? 1 : 0));
	},
	edl(d) {
		let out = 'TITLE: ' + d.base + '\nFCM: NON-DROP FRAME\n';
		this.markers(d).forEach((m, i) => {
			const a = timecode(d.rate, m.from), b = timecode(d.rate, m.from + m.frames);
			const name = (m.cut || !m.tags ? m.name : m.name + ' (' + m.tags + ')').replace(/\|/g, '/');
			out += '\n' + String(i + 1).padStart(3, '0') + '  001      V     C        ' + a + ' ' + b + ' ' + a + ' ' + b + '  \n';
			out += ' |C:ResolveColor' + m.colour + ' |M:' + name + ' |D:' + m.frames + '\n';
		});
		return out;
	},
	/** XML text and attribute values: the five escaped, and no control characters XML can't hold. */
	x: (t) => String(t).replace(/[\x00-\x08\x0b-\x1f\ufffe\uffff]/g, '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&apos;' })[c]),
	/** A file name as a relative URL (Java's URLEncoder, spaces as %20). */
	fileUrl: (name) => encodeURIComponent(whole(name)).replace(/[!'()~]/g, (c) => '%' + c.charCodeAt(0).toString(16).toUpperCase()),
	xml(d, url = this.fileUrl(d.recording)) {
		const x = this.x, r = d.rate;
		const rate = '<rate><timebase>' + r.nominal + '</timebase><ntsc>' + (r.den !== 1 ? 'TRUE' : 'FALSE') + '</ntsc></rate>';
		const length = Math.max(1, frameAt(r, d.lengthMs));
		const w = d.video ? d.video.w : 1920, hgt = d.video ? d.video.h : 1080;
		const picture = '<samplecharacteristics>' + rate + '<width>' + w + '</width><height>' + hgt + '</height><pixelaspectratio>square</pixelaspectratio></samplecharacteristics>';
		const name = x(d.recording);
		const file = '<file id="file-1"><name>' + name + '</name><pathurl>' + x(url) + '</pathurl>' + rate + '<duration>' + length + '</duration>' +
			'<media><video>' + picture + '</video><audio><channelcount>2</channelcount></audio></media></file>';
		const links = '<link><linkclipref>clipitem-1</linkclipref><mediatype>video</mediatype><trackindex>1</trackindex><clipindex>1</clipindex></link>' +
			'<link><linkclipref>clipitem-2</linkclipref><mediatype>audio</mediatype><trackindex>1</trackindex><clipindex>1</clipindex></link>';
		const item = (id, inner) => '<clipitem id="clipitem-' + id + '"><name>' + name + '</name><duration>' + length + '</duration>' + rate +
			'<start>0</start><end>' + length + '</end><in>0</in><out>' + length + '</out>' + inner + links + '</clipitem>';
		let out = '<?xml version="1.0" encoding="UTF-8"?>\n<!DOCTYPE xmeml>\n<xmeml version="4">\n<sequence id="sequence-1">\n';
		out += '<name>' + x(d.base + ' – marked') + '</name>\n<duration>' + length + '</duration>\n' + rate + '\n';
		out += '<timecode>' + rate + '<string>00:00:00:00</string><frame>0</frame><displayformat>NDF</displayformat></timecode>\n';
		out += '<media>\n<video><format>' + picture + '</format><track>' + item(1, file) + '</track></video>\n';
		out += '<audio><track>' + item(2, '<file id="file-1"/><sourcetrack><mediatype>audio</mediatype><trackindex>1</trackindex></sourcetrack>') + '</track></audio>\n</media>\n';
		for (const m of this.markers(d)) out += '<marker><name>' + x(m.name) + '</name><comment>' + x(m.tags) + '</comment><in>' + m.from + '</in><out>' + (m.from + m.frames) + '</out></marker>\n';
		return out + '</sequence>\n</xmeml>\n';
	},
	fcpxml(d, url = this.fileUrl(d.recording)) {
		const x = this.x, r = d.rate;
		const time = (frames) => (frames === 0 ? '0s' : frames * r.den + '/' + r.num + 's');
		const length = Math.max(1, frameAt(r, d.lengthMs));
		const w = d.video ? d.video.w : 1920, hgt = d.video ? d.video.h : 1080;
		const name = x(d.base);
		let out = '<?xml version="1.0" encoding="UTF-8"?>\n<!DOCTYPE fcpxml>\n<fcpxml version="1.9">\n<resources>\n';
		out += '<format id="r1" frameDuration="' + r.den + '/' + r.num + 's" width="' + w + '" height="' + hgt + '"/>\n';
		out += '<asset id="r2" name="' + name + '" start="0s" duration="' + time(length) + '" hasVideo="1" format="r1" hasAudio="1" audioSources="1" audioChannels="2">';
		out += '<media-rep kind="original-media" src="' + x(url) + '"/></asset>\n</resources>\n';
		out += '<library><event name="OBS Director"><project name="' + x(d.base + ' – marked') + '">\n';
		out += '<sequence format="r1" duration="' + time(length) + '" tcStart="0s" tcFormat="NDF"><spine>\n';
		out += '<asset-clip ref="r2" offset="0s" name="' + name + '" start="0s" duration="' + time(length) + '" format="r1" tcFormat="NDF">\n';
		for (const m of this.markers(d)) out += '<marker start="' + time(m.from) + '" duration="' + time(m.frames) + '" value="' + x(m.name) + '"' + (m.tags ? ' note="' + x(m.tags) + '"' : '') + '/>\n';
		return out + '</asset-clip>\n</spine></sequence>\n</project></event></library>\n</fcpxml>\n';
	},
	csv(d) {
		const at = (ms) => timecode(d.rate, frameAt(d.rate, ms));
		const q = (t) => '"' + t.replace(/"/g, '""') + '"';
		let out = 'number,start,end,duration_s,tags,note,cut_out\n';
		d.clips.forEach((c, i) => {
			const tenths = Math.floor((keptMs(c) + 50) / 100);
			out += (c.number > 0 ? c.number : i + 1) + ',' + at(c.startMs) + ',' + at(c.endMs) + ',' + Math.floor(tenths / 10) + '.' + (tenths % 10) + ',' +
				q(this.tagNames(c).join('; ')) + ',' + q(whole(c.note || '')) + ',"' + cleanSkips(c).map(([a, b]) => at(a) + '-' + at(b)).join('; ') + '"\n';
		});
		return out;
	},
	text(d) {
		return d.base + '\n' + d.clips.map((c, i) => {
			const tags = this.tagNames(c);
			return tc(c.startMs) + ' - ' + tc(c.endMs) + '  (' + len(c.endMs - c.startMs) + ')  ' + this.nameOf(c, i) + (tags.length ? ' [' + tags.join(', ') + ']' : '');
		}).join('\n');
	},
};
/** [c], in [file]'s times, with what the entry doesn't hold of the file inside it cut out: not one unbroken range. */
function withGaps(r, file, c) {
	const own = r.clips.find((x) => x.id === c.id);
	if (!own) return c;
	const parts = obsSpans(r).filter((s) => s.file === file).map((s) => {
		const a = Math.max(own.startMs, s.fromMs), b = Math.min(own.endMs, s.toMs);
		return b > a ? [fileStart(s) + a - s.fromMs, fileStart(s) + b - s.fromMs] : null;
	}).filter(Boolean).sort((a, b) => a[0] - b[0]);
	if (!parts.length) return c;
	let end = parts[0][1];
	const gaps = [];
	for (const [a, b] of parts.slice(1)) { if (a > end) gaps.push([end, a]); end = Math.max(end, b); }
	return gaps.length ? Object.assign({}, c, { skips: (c.skips || []).concat(gaps) }) : c;
}
const ClipLists = {
	/** OBS recording [file]'s clips in its own times, from every entry that overlaps it, in time order. */
	of: (file, recs = recordings.map(withOpen)) => recs.flatMap((r) => (obsFiles(r).includes(file) ? forObsFile(r, file).clips.map((c) => withGaps(r, file, c)) : [])).sort((a, b) => a.startMs - b.startMs),
	/** How long the recording is, as far as this browser saw it. */
	length: (file, recs = recordings.map(withOpen)) => Math.max(0, ...recs.flatMap((r) => obsSpans(r).filter((s) => s.file === file)
		.map((s) => fileStart(s) + (Math.min(s.toMs, Math.max(r.durationMs || 0, s.fromMs)) - s.fromMs)))),
	/** Everything about a clip that is in the list: its times, title, tags and cut-outs. */
	signature: (c) => Math.round(c.startMs) + ',' + Math.round(c.endMs) + ',' + cleanSkips(c).map(([a, b]) => Math.round(a) + '-' + Math.round(b) + ',').join('') +
		'|' + (c.number || 0) + '|' + ktTrim(clipLabel(c)) + '|' + (c.tags || []).join(','),
	signatures(clips) { return Object.fromEntries(clips.map((c) => [c.id, this.signature(c)])); },
	/** How many clips differ between the list now and the one sent: added, deleted or changed. An older note only says which were there. */
	changes(now, sigs, ids) {
		const kept = Object.keys(sigs || {});
		const had = new Set(kept.length ? kept : ids || []);
		const here = Object.keys(now);
		const changed = kept.length ? here.filter((id) => had.has(id) && sigs[id] !== now[id]).length : 0;
		return here.filter((id) => !had.has(id)).length + [...had].filter((id) => !(id in now)).length + changed;
	},
	why(error, controller) {
		switch (error) {
		case 'too_large': return 'The clip list is too large to send.';
		case 'not_controller': return NOT_CONTROLLER_CLIP_LIST;
		case 'no_controller': return 'Nobody can send clip lists until the booth chooses a controller.';
		case 'not_allowed': return "The booth hasn't let this browser send clip lists.";
		case 'unknown_recording': return controller ? "The PC doesn't know this recording, so it can't save the clip list beside it." : "The PC doesn't know this recording.";
		case 'timeout': case 'disconnected': case 'not_connected': return "The PC didn't answer.";
		default: return "Couldn't send the clip list.";
		}
	},
};
/** Where a list stands with the PC (for a listener, the booth): the one state, the same wherever it is spoken of. */
function clipListState(o) {
	const who = o.controller ? 'PC' : 'booth';
	const full = o.controller ? 'Send clip list to the PC' : 'Send my clip list to the booth';
	const reason = !o.connected ? 'Connect to the PC to send the clip list.' : o.controller ? null
		: !o.hasController ? 'Nobody can send clip lists until the booth chooses a controller.'
			: !o.canSend ? "The booth hasn't let this browser send clip lists. You still hear the service and keep your own clips." : null;
	const st = (kind, words, key, keyName) => ({ kind, words, key, keyName });
	if (reason) return st('locked', reason, '', full);
	if (o.sending) return st('sending', 'Updating…', '', full);
	if (o.failed) return st('failed', o.failed, 'Try again', 'Try sending the clip list again');
	if (o.sentAt == null) return st('new', o.controller ? 'Not on the PC yet' : "The booth doesn't have it yet", 'Send', full);
	const changes = ClipLists.changes(o.now, o.sigs, o.ids);
	if (changes > 0) return st('changed', 'The ' + who + ' has an older list · ' + (changes === 1 ? '1 change' : changes + ' changes'), 'Update the ' + who, 'Update the ' + who + '’s clip list');
	/* noted by an older version, which didn't keep what each clip was */
	if (!Object.keys(o.sigs || {}).length && Object.keys(o.now).length) return st('changed', 'Sent before this update', 'Update the ' + who, 'Update the ' + who + '’s clip list');
	return st('latest', 'The ' + who + ' has your latest clip list · ' + (Object.keys(o.now).length ? o.sentAt : 'no clips'), 'Send again', 'Send the clip list again');
}

/** The states of a session's lists ([st], and [at]: when it was last sent, in ms) as one, for its one line: the first that fits. */
function clipListsState(lists, controller) {
	const who = controller ? 'PC' : 'booth';
	const of = (kind) => lists.filter((x) => x.st.kind === kind);
	const st = (kind, words, key, keyName) => ({ kind, words, key, keyName });
	const n = (count) => (count === 1 ? '1 clip list' : count + ' clip lists');
	const send = (count) => 'Send ' + n(count) + ' to the ' + who;
	if (of('locked').length) return st('locked', of('locked')[0].st.words, '');
	if (of('sending').length) return st('sending', 'Updating…', '');
	const failed = of('failed'), fresh = of('new'), changed = of('changed');
	const due = failed.length + fresh.length + changed.length;
	if (failed.length) return st('failed', failed.length === 1 ? failed[0].st.words : n(failed.length) + ' couldn\'t be sent', 'Try again', 'Try sending ' + n(due) + ' to the ' + who + ' again');
	if (fresh.length && changed.length) return st('changed', n(due) + ' to send', 'Send', send(due));
	if (fresh.length) {
		const words = due === lists.length ? (controller ? 'Not on the PC yet' : "The booth doesn't have it yet")
			: n(due) + (due === 1 ? ' isn\'t' : ' aren\'t') + ' on the ' + who + ' yet';
		return st('new', words, 'Send', send(due));
	}
	if (changed.length) return st('changed', 'The ' + who + ' has ' + due + ' older clip ' + (due === 1 ? 'list' : 'lists'), 'Update the ' + who, 'Update ' + n(due) + ' on the ' + who);
	const newest = new Date(Math.max(...lists.map((x) => x.at)));
	return st('latest', 'The ' + who + ' has your latest clip lists · ' + pad2(newest.getHours()) + ':' + pad2(newest.getMinutes()), '');
}

function download(name, blob) {
	const url = URL.createObjectURL(blob);
	const a = h('a', { href: url, download: String(name).replace(/[\u2013\u2014]/g, '-') });
	/* inside an open dialog: the rest of the page is inert while one is open */
	(document.querySelector('dialog[open]:last-of-type') || document.body).append(a);
	a.click();
	a.remove();
	setTimeout(() => URL.revokeObjectURL(url), 10000);
}

/* =============================================================== connection */

const state = {
	/* this browser may start and stop the recording: the PC allows one device at a time */
	canControl: true,
	/** this browser is the PC's chosen controller, so its clip list is the one saved beside the recording */
	canSendClipList: false,
	/* the mix is coming from the PC, heard or not: what clips and the saved sound are made from */
	stream: false,
	link: 'connecting', // connecting, pending, connected, lost, refused
	pendingMessage: '',
	error: '',
	pc: '',
	plugin: '',
	obs: '',
	latencyMs: 0,
	status: null,
	statusAt: 0,
	clipStart: null,
	clipName: null, // {name, number} of the running clip
	cancelledName: null, // and of one just cancelled, while Undo can bring it back
	aacJobs: {}, // OBS recordings being saved as AAC: {file: {stage, percent}}
	lastSaved: '',
	alerts: [],
	desk: [], // the desk chat, from OBS: {id, from, text, at, desk, mine, state}
	deskUnread: 0,
	/** the most urgent unread line: 0 messages only, 1 an alert, 2 a severe alert */
	deskAlert: 0,
	health: [], // dropped frames per minute, last 30
	listening: false,
	video: false,
	lostAt: 0,
	/** OBS is closed and the PC app answers (0.28): clip lists and videos only */
	obsClosed: false,
	/** the PIN box's own line when the PC didn't answer a PIN */
	pinSaid: '',
	/** a status from OBS has come on this connection */
	heard: false,
	/** the marker files this PC takes beside a recording */
	clipFiles: ['edl', 'csv'],
};

let ws = null;
let nextCmd = 1;
const waiting = new Map();
let retry = 0;
let pingTimer = 0;
/** the booth's PIN, typed when the PC asked for it; sent with the next hello (0.28) */
let pendingPin = '';

/** The PC didn't answer a PIN that was sent (it closed, or said nothing for 8 s): the PIN box asks again, with the reason. */
function pinNoAnswer() {
	clearTimeout(pinTimer);
	pendingPin = '';
	if (ws) { const old = ws; ws = null; try { old.close(); } catch { /* gone */ } }
	state.link = 'refused'; state.errorCode = 'pin_needed'; state.error = '';
	state.pinSaid = (state.pc || settings.lastPc || 'The PC') + ' didn\u2019t answer. Check that OBS is open there, then type the PIN again.';
	render();
}
let pinTimer = 0;
function connect() {
	state.link = state.link === 'connected' ? 'lost' : state.link === 'lost' ? 'lost' : 'connecting';
	/* one socket at a time: an older one still open (the one that asked for the PIN) is let go, and anything it says later is ignored */
	if (ws) { const old = ws; ws = null; try { old.close(); } catch { /* gone */ } for (const w of waiting.values()) w({ ok: false, error: 'disconnected' }); waiting.clear(); }
	let sock;
	try {
		sock = ws = new WebSocket((location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws');
	} catch (e) {
		if (pendingPin) return pinNoAnswer();
		return scheduleReconnect();
	}
	const mine = () => sock === ws;
	askAgainOff(); clearTimeout(reconnectTimer);
	sock.binaryType = 'arraybuffer';
	sock.onopen = () => {
		if (!mine()) return;
		retry = 0;
		send(Object.assign({ type: 'hello', deviceId, device: settings.deviceName.slice(0, 40), proto: 2, client: 'web', page: VERSION }, pendingPin ? { pin: pendingPin } : {}));
		clearTimeout(pinTimer);
		if (pendingPin) pinTimer = setTimeout(() => { if (mine() && pendingPin && state.link === 'connecting') pinNoAnswer(); }, 8000);
	};
	sock.onmessage = (e) => {
		if (!mine()) return;
		if (typeof e.data === 'string') {
			let msg;
			try { msg = JSON.parse(e.data); } catch { return; }
			onMessage(msg);
		} else {
			onBinary(new Uint8Array(e.data));
		}
	};
	sock.onclose = () => {
		if (!mine()) return;
		/* the PIN was sent and the PC went without a word: say so in the PIN box instead of trying again and again */
		if (pendingPin && state.link === 'connecting') return pinNoAnswer();
		/* sent, and the connection went before the answer: they may have reached the PC ('not_connected' is only for what never left) */
		for (const w of waiting.values()) w({ ok: false, error: 'disconnected' });
		waiting.clear();
		clearInterval(pingTimer);
		booth.available = false;
		if (state.link === 'connected') {
			state.link = 'lost';
			state.lostAt = Date.now();
			audio.measured = false;
			applog.add('W', 'Connection to ' + (state.pc || 'the PC') + ' lost');
			chatNote({ kind: 'alert', severe: true, count: false, from: 'Connection to ' + (state.pc || 'the PC') + ' lost.', text: 'Listening paused. The recording carries on at the PC. Reconnecting…' });
			feedback.buzz([300, 120, 300]);
			endClipIfRunning(', ended when the connection dropped');
			audio.pause();
			video.reset();
		}
		if (state.link !== 'refused') scheduleReconnect();
		render();
	};
}

let reconnectTimer = 0;
function scheduleReconnect() {
	retry++;
	clearTimeout(reconnectTimer);
	reconnectTimer = setTimeout(() => { if (state.link !== 'refused') connect(); }, Math.min(10000, 500 * 2 ** Math.min(retry, 5)));
}
/* After Deny, no answer, busy or OBS closed the page asks again by itself once, a little later: one timer, which connecting,
 * Cancel and a welcome end; Not connected says so only while it runs. */
let askAgainTimer = 0;
function askAgainOff() { clearTimeout(askAgainTimer); askAgainTimer = 0; state.askAgain = false; }

function send(obj) {
	if (ws && ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify(obj));
}

/** A command; resolves with the plugin's result, or with 'timeout' after [wait] ms. */
function command(cmd, args = {}, wait = 5000) {
	return new Promise((resolve) => {
		if (!ws || ws.readyState !== WebSocket.OPEN || state.link !== 'connected') return resolve({ ok: false, error: 'not_connected' });
		const id = nextCmd++;
		waiting.set(id, resolve);
		send({ type: 'cmd', id, cmd, args });
		setTimeout(() => {
			if (waiting.delete(id)) resolve({ ok: false, error: 'timeout' });
		}, wait);
	});
}
async function act(cmd, args) {
	const r = await command(cmd, args);
	if (!r.ok) { applog.add('W', 'Command ' + cmd + ' failed: ' + r.error); if (!leftOnPurpose(r)) toast(errorWords(r.error)); }
	return r;
}
/** A command cut off by the person's own Disconnect or Cancel: nothing to say about it. */
const leftOnPurpose = (r) => r.error === 'disconnected' && state.errorCode === 'cancelled';

/** What went wrong, in words, with what to do about it. */
function errorWords(code) {
	switch (code) {
	case 'not_connected': case 'disconnected': return 'Not connected to ' + (state.pc || 'the OBS PC') + '. Wait for it to reconnect, then try again.';
	case 'timeout': return (state.pc || 'The OBS PC') + " didn't answer in time. Try again in a moment.";
	case 'unknown_recording': return "The PC can't find that recording. It may have been moved or renamed.";
	case 'recording_missing': return 'That recording is no longer on the PC.';
	case 'still_recording': return 'That recording is still running. Stop it first.';
	case 'busy': return 'OBS is busy with another one. Try again when it has finished.';
	case 'aac_unavailable': return "Save as AAC can't run with this version of OBS.";
	case 'obs_closed': return 'OBS is closed on ' + (state.pc || 'the PC') + '. That works again once OBS is open.';
	case 'not_controller': return 'Another device controls the recording. At the desk, choose this browser under Tools, OBS Director to use it here.';
	default: return "OBS couldn't do that just now. Try again in a moment.";
	}
}

/** A real keyboard: a fine pointer that hovers, or a key was pressed here. Keyboard hints show only then. */
let keysSeen = false;
document.addEventListener('keydown', () => { keysSeen = true; }, true);
const hasKeyboard = () => keysSeen || matchMedia('(pointer: fine) and (hover: hover)').matches;
/** "click" only with a mouse (a fine pointer that hovers); "tap" everywhere else. */
const pressWord = () => (matchMedia('(pointer: fine) and (hover: hover)').matches && !touchScreen() ? 'click' : 'tap');
/** A phone or tablet: talk about taps, not clicks and keys. */
const touchScreen = () => window.matchMedia('(pointer: coarse)').matches && !window.matchMedia('(any-pointer: fine)').matches;

function onMessage(m) {
	if (m.type === 'pending' || m.type === 'error' || m.type === 'welcome') { clearTimeout(pinTimer); state.pinSaid = ''; }
	switch (m.type) {
	case 'pending':
		state.link = 'pending';
		state.pendingMessage = m.message || '';
		render();
		break;
	case 'error':
		state.link = 'refused';
		applog.add('E', 'The PC refused the connection: ' + (m.code || '') + ' ' + (m.message || ''));
		state.error = m.message || m.code;
		state.errorCode = m.code;
		if (m.code === 'pin_wrong') state.pinWrongAt = Date.now();
		render();
		/* Deny and no answer let the browser ask again after a short wait */
		askAgainOff();
		if (m.code === 'denied' || m.code === 'approval_timeout' || m.code === 'locked_out' || m.code === 'busy' || m.code === 'obs_closed') {
			state.askAgain = true;
			askAgainTimer = setTimeout(() => { askAgainTimer = 0; state.askAgain = false; if (state.link === 'refused') { state.link = 'connecting'; connect(); render(); } }, m.code === 'denied' ? 61000 : 31000);
		}
		break;
	case 'welcome': {
		const wasLost = state.link === 'lost';
		askAgainOff();
		/* after waiting for Allow, the box says it's connected for a moment */
		if (state.link === 'pending') view.joined = Date.now() + 900;
		view.waitHidden = false;
		pendingPin = '';
		state.link = 'connected';
		state.heard = false;
		beginSession();
		state.pc = m.pc || 'OBS PC';
		audio.measured = false;
		/* for Monitor while not connected: the last PC this browser used */
		if (settings.lastPc !== state.pc) { settings.lastPc = state.pc; saveSettings(); }
		state.plugin = m.plugin || '';
		state.obs = m.obs || '';
		/* plugins before the controller was added don't say, and let every device control */
		state.canControl = m.canControl !== false;
		/* plugins before 0.17 don't say, and take the clip list from any device that may control */
		state.canSendClipList = m.canSendClipList === undefined ? state.canControl : m.canSendClipList === true;
		/* 0.23: listeners may send their clip list to the booth only if allowed, and once there is a controller */
		state.canSendLists = m.canSendLists === true;
		state.hasController = m.hasController !== false;
		/* 0.28: OBS is closed and the PC app answers: clip lists and videos, no sound, picture or desk */
		state.obsClosed = m.obsClosed === true;
		applog.add('I', 'Connected to ' + state.pc + (state.obsClosed ? ' (OBS is closed; the PC app is answering)' : state.canControl ? '' : ' (another device controls the recording)'));
		boothWelcome(m);
		wake.hold();
		if (!state.obsClosed) setTimeout(syncPending, 4000); // recordings marked to sync that stopped while this browser was away
		state.error = '';
		clearInterval(pingTimer);
		pingTimer = setInterval(() => send({ type: 'ping', t: performance.now() }), 2000);
		if (state.obsClosed) {
			if (wasLost) chatNote({ kind: 'note', text: 'Reconnected after ' + len(Date.now() - state.lostAt) + '. OBS is closed on ' + state.pc + ': the OBS Director app there is answering. Listening comes back when OBS opens.' });
			audio.pause();
			video.reset();
		} else {
			if (wasLost) chatNote({ kind: 'note', text: 'Reconnected after ' + len(Date.now() - state.lostAt) + '. Listening again.' });
			if (state.stream) audio.begin();
			else if (settings.autoListen && audio.unlocked) audio.start();
			if (state.video) video.start();
			loadDesk();
		}
		sentClipLists.clear(); tooLargeLists.clear(); failedLists.clear();
		scheduleClipLists();
		render();
		break;
	}
	case 'pong':
		if (typeof m.t === 'number') state.latencyMs = Math.round((performance.now() - m.t) / 2);
		break;
	case 'status':
		onStatus(m);
		break;
	case 'result': {
		const w = waiting.get(m.id);
		if (w) { waiting.delete(m.id); w(m); }
		break;
	}
	case 'event':
		onEvent(m.event, m.data || {});
		break;
	}
}

function onStatus(m) {
	const prev = state.status;
	const rec = m.rec || {}, stream = m.stream || {}, pc = m.pc || {};
	state.heard = true;
	state.status = {
		recActive: !!rec.active, recPaused: !!rec.paused, fileTimeMs: rec.fileTimeMs || 0, file: rec.file || '', nextName: rec.nextName || '',
		container: rec.container || '', recBytes: rec.bytes || 0, diskFreeMb: rec.diskFreeMB ?? -1,
		streamActive: !!stream.active, streamDurationMs: stream.durationMs || 0, streamKbps: stream.kbps || 0,
		dropped: stream.dropped || 0, totalFrames: stream.total || 0, congestion: stream.congestion || 0,
		cpu: pc.cpu || 0, fps: pc.fps || 0, renderLag: pc.renderLag || 0, encodeLag: pc.encodeLag || 0,
		scene: m.scene || '',
	};
	state.statusAt = performance.now();
	const s = state.status;
	if (!session) beginSession();
	trackObs(s);
	if (prev && prev.recActive !== s.recActive) { scheduleClipLists(); idleName = null; }
	dropHistory.push([Date.now(), s.dropped]);
	while (dropHistory.length && dropHistory[0][0] < Date.now() - 70000) dropHistory.shift();
}

/** Where the recording is now, between status messages. */
function nowFileTimeMs() {
	const s = state.status;
	if (!s || !s.recActive || state.link !== 'connected') return s ? s.fileTimeMs : 0;
	return s.fileTimeMs + (s.recPaused ? 0 : performance.now() - state.statusAt);
}

function onEvent(name, d) {
	if (boothEvent(name, d)) return;
	if (name === 'record.stopped') {
		if (settings.alertRecStop && d.by !== settings.deviceName && !stopRequestedHere)
			raise({ id: 'recstop', severe: true, title: 'Recording stopped on the OBS PC.', body: d.by ? d.by + ' stopped it, not this device.' : 'It wasn\u2019t from this device.', desk: 'Recording stopped, please check', offerStart: true });
		/* a receipt for the most important tap of the evening: how long, and where it went */
		const s = state.status || {};
		const file = d.file || stopping.file || s.file || '';
		state.lastStop = { file, lengthMs: (stopRequestedHere && stopping.lengthMs) || s.fileTimeMs || 0, here: stopRequestedHere };
		stopping.file = ''; stopping.lengthMs = 0;
		if (stopRequestedHere) {
			toast('Recording stopped · ' + tc(state.lastStop.lengthMs) + ' · saved on ' + (state.pc || 'the PC'));
			chatNote({ kind: 'note', text: 'You stopped the recording at ' + tc(state.lastStop.lengthMs) + '. ' + (file ? 'Saved on ' + (state.pc || 'the PC') + ' as ' + file + '.' : 'It is saved on ' + (state.pc || 'the PC') + '.') });
		}
		stopping.at = 0;
		stopRequestedHere = false;
		/* Sync when it stops: its sound comes to this browser once OBS has finished the file */
		if (file && syncWanted(file)) { settings.syncWant = Object.assign({}, settings.syncWant, { [file]: true }); saveSettings(); autoSaveAac(file); }
		render();
		if (booth.available) setTimeout(loadLengths, 3000);
	} else if (name === 'record.started') {
		clearAlert('recstop');
		state.lastStop = null;
	} else if (name === 'control') {
		/* the desk chose which device controls the recording */
		state.canControl = d.canControl !== false;
		const list = d.canSendClipList === undefined ? state.canControl : d.canSendClipList === true;
		/* the new controller sends its whole list again; one that lost control stops sending */
		if (list && !state.canSendClipList) { sentClipLists.clear(); booth.written.clear(); scheduleClipLists(); }
		state.canSendClipList = list;
		if (list) setTimeout(followWishes, 0);
		if ('canSendLists' in d) state.canSendLists = d.canSendLists === true;
		if ('hasController' in d) state.hasController = d.hasController !== false;
		applog.add('I', state.canControl ? 'This browser may start and stop the recording.' : 'Another device now controls the recording.');
		toast(list ? 'This browser now controls OBS and sends the clip list.'
			: state.canControl ? 'Every device can start and stop the recording. No clip list is sent until the PC chooses a controller.'
				: 'Another device now controls the recording.');
		render();
	} else if (name === 'aac.progress') {
		const j = state.aacJobs[d.file];
		if (j && j.stage === 'converting') { j.percent = d.percent || 0; render(); }
	} else if (name === 'aac.ready') {
		const j = state.aacJobs[d.file];
		if (j && j.stage === 'converting') downloadAac(d.file, d);
	} else if (name === 'aac.failed') {
		const j = state.aacJobs[d.file];
		if (j && j.stage === 'converting') failAac(d.file, d.error || '');
	} else if (name === 'desk.message') {
		const m = chatMessage(d);
		const known = state.desk.find((x) => x.id === m.id);
		if (known) { known.at = m.at; if (known.state !== 'seen') known.state = m.state; if (m.seenBy.length > (known.seenBy || []).length) known.seenBy = m.seenBy; }
		else {
			state.desk.push(m);
			if (state.desk.length > 500) state.desk.splice(0, state.desk.length - 500);
			if (!m.mine && view.name !== 'desk') { state.deskUnread++; toast(m.from + ': ' + m.text.slice(0, 80)); }
			if (!m.mine) setTimeout(reportSeen, 0);
		}
		render();
	} else if (name === 'desk.seen') {
		const ids = new Set(d.ids || []);
		/* from an older plugin there's no name: the desk saw it */
		const by = { name: d.by || 'OBS desk', desk: d.desk !== false, at: Number(d.at) || Date.now() };
		for (const m of state.desk) if (m.mine && ids.has(m.id)) {
			m.state = 'seen';
			m.seenBy = m.seenBy || [];
			if (!m.seenBy.some((x) => x.name === by.name && x.desk === by.desk)) m.seenBy.push(by);
		}
		render();
	}
}
let stopRequestedHere = false;
/** Between holding Stop and OBS saying it has stopped: when, and the take as it stood. */
const stopping = { at: 0, file: '', lengthMs: 0 };
function stopRecording() {
	const s = state.status || {};
	stopRequestedHere = true;
	Object.assign(stopping, { at: Date.now(), file: s.file || '', lengthMs: nowFileTimeMs() });
	render();
	act('record.stop').then((r) => { if (!r.ok) { stopping.at = 0; stopRequestedHere = false; render(); } });
	/* OBS normally stops within a second; if it hasn't after 10, say so rather than spin */
	setTimeout(() => {
		if (stopping.at && Date.now() - stopping.at >= 10000 && state.status && state.status.recActive) {
			stopping.at = 0; render();
			toast("OBS hasn't stopped the recording yet. Check OBS on " + (state.pc || 'the PC') + '.');
		}
	}, 10000);
}

/* =============================================================== saved session audio (IndexedDB) */

const idb = {
	db: null,
	open() {
		if (this.db || !window.indexedDB) return Promise.resolve(this.db);
		return new Promise((resolve) => {
			let req;
			try { req = indexedDB.open('obsdirector', 3); } catch { return resolve(null); }
			req.onupgradeneeded = () => {
				const db = req.result;
				if (!db.objectStoreNames.contains('audio')) db.createObjectStore('audio', { keyPath: 'id' }).createIndex('file', 'file');
				/* an OBS recording's sound, saved as AAC: {file, blob, at} */
				if (!db.objectStoreNames.contains('aac')) db.createObjectStore('aac', { keyPath: 'file' });
				/* Clip Studio on a video: what was added, per job on the PC: {job, words, photos (with their blobs)} */
				if (!db.objectStoreNames.contains('studio')) db.createObjectStore('studio', { keyPath: 'job' });
			};
			req.onsuccess = () => { this.db = req.result; resolve(this.db); };
			req.onerror = () => resolve(null);
		});
	},
	async put(seg) {
		Wave.whole.delete(seg.file);
		(soundKept[seg.file] || (soundKept[seg.file] = {}))[seg.id] = [seg.startMs, seg.durMs];
		const db = await this.open();
		if (!db) return;
		await new Promise((res) => {
			const tx = db.transaction('audio', 'readwrite');
			tx.objectStore('audio').put(seg);
			tx.oncomplete = tx.onerror = tx.onabort = () => res();
		});
	},
	async forFile(file) {
		const db = await this.open();
		if (!db) return [];
		return new Promise((res) => {
			const req = db.transaction('audio').objectStore('audio').index('file').getAll(file);
			req.onsuccess = () => res(req.result.sort((a, b) => a.startMs - b.startMs));
			req.onerror = () => res([]);
		});
	},
	/** Deletes the saved audio of one recording, or of all of them. */
	async remove(file) {
		Wave.forget(file);
		if (file === undefined) soundKept = {}; else delete soundKept[file];
		const db = await this.open();
		if (!db) return;
		const tx = db.transaction('audio', 'readwrite');
		tx.objectStore('audio').openCursor().onsuccess = (e) => {
			const c = e.target.result;
			if (!c) return;
			if (file === undefined || c.value.file === file) c.delete();
			c.continue();
		};
	},
	/** The saved copy of [file]; null when there is none, undefined when that couldn't be read just now. */
	async aacGet(file) {
		const db = await this.open();
		if (!db) return undefined;
		return new Promise((res) => {
			const req = db.transaction('aac').objectStore('aac').get(file);
			req.onsuccess = () => res(req.result || null);
			req.onerror = () => res(undefined);
		});
	},
	async aacPut(rec) {
		forgetCopy(rec.file);
		const db = await this.open();
		if (!db) return false;
		return new Promise((res) => {
			const tx = db.transaction('aac', 'readwrite');
			tx.objectStore('aac').put(rec);
			tx.oncomplete = () => res(true);
			tx.onerror = tx.onabort = () => res(false);
		});
	},
	/** Never while a session's sound is this copy. */
	async aacDelete(file) {
		if (copyUsed(file)) return;
		forgetCopy(file);
		const db = await this.open();
		if (!db) return;
		db.transaction('aac', 'readwrite').objectStore('aac').delete(file);
	},
	/** {file: bytes} of every AAC file kept here */
	async aacSizes() {
		const db = await this.open();
		if (!db) return {};
		return new Promise((res) => {
			const out = {};
			const req = db.transaction('aac').objectStore('aac').openCursor();
			req.onsuccess = (e) => { const c = e.target.result; if (!c) return res(out); out[c.value.file] = c.value.blob.size; c.continue(); };
			req.onerror = () => res(out);
		});
	},
	/** {file: {piece's id: [startMs, durMs]}} of the sound kept here, without reading the pieces' sound twice. */
	async soundSpans() {
		const db = await this.open();
		if (!db) return {};
		return new Promise((res) => {
			const out = {};
			const req = db.transaction('audio').objectStore('audio').openCursor();
			req.onsuccess = (e) => { const c = e.target.result; if (!c) return res(out); const x = c.value; (out[x.file] || (out[x.file] = {}))[x.id] = [x.startMs, x.durMs || 30000]; c.continue(); };
			req.onerror = () => res(out);
		});
	},
	/** Takes pieces away, by id. */
	async removePieces(ids) {
		const db = await this.open();
		if (!db || !ids.length) return;
		for (const kept of Object.values(soundKept)) for (const id of ids) delete kept[id];
		await new Promise((res) => {
			const tx = db.transaction('audio', 'readwrite');
			for (const id of ids) tx.objectStore('audio').delete(id);
			tx.oncomplete = tx.onerror = tx.onabort = () => res();
		});
	},
	async audioBytes() {
		const db = await this.open();
		if (!db) return 0;
		return new Promise((res) => {
			let total = 0;
			const req = db.transaction('audio').objectStore('audio').openCursor();
			req.onsuccess = (e) => { const c = e.target.result; if (!c) return res(total); total += c.value.blob ? c.value.blob.size : 0; c.continue(); };
			req.onerror = () => res(total);
		});
	},
	async prune(days) {
		const db = await this.open();
		if (!db || !days) return;
		const cutoff = Date.now() - days * 86400000;
		const tx = db.transaction('audio', 'readwrite');
		tx.objectStore('audio').openCursor().onsuccess = (e) => {
			const c = e.target.result;
			if (!c) return;
			/* older sound goes only from sessions with no clips: a session with clips keeps its whole
			 * sound until it's deleted by hand */
			if (c.value.at < cutoff && !neededByClip(c.value)) { c.delete(); Wave.forget(c.value.file); if (soundKept[c.value.file]) delete soundKept[c.value.file][c.value.id]; }
			c.continue();
		};
	},
};

/** Whether a piece of saved sound belongs to a session with clips: those keep all their sound. */
function neededByClip(seg) {
	const r = recordings.find((x) => x.file === seg.file);
	return !!r && r.clips.length > 0;
}

/* =============================================================== listening */

const audio = {
	ctx: null,
	gain: null,
	shaper: null,
	recDest: null,
	unlocked: false,
	nextTime: 0,
	batchL: [],
	batchR: [],
	batchFrames: 0,
	batchFileUs: 0,
	timeline: [], // [ctxTime, fileTimeUs] of scheduled buffers, to time the saved audio
	lastSeq: -1,
	lastPacketAt: 0,
	/** sound has come on this connection, so the network can be judged */
	measured: false,
	batchPeak: 0,
	dropouts: [],
	peak: [-Infinity, -Infinity],
	clippedAt: -Infinity,
	recorder: null,
	segment: null,
	/** {file, ms}: the newest moment of the session whose sound was saved */
	kept: null,

	ensure() {
		if (this.ctx) return this.ctx;
		const C = window.AudioContext || window.webkitAudioContext;
		if (!C) return null;
		this.ctx = new C({ latencyHint: 'interactive' });
		this.gain = this.ctx.createGain();
		/* taken from outside (a call): a clip that is playing is shown paused at its place */
		this.ctx.onstatechange = () => { if (this.ctx.state !== 'running' && !player.el) player.taken(); };
		/* the live mix goes through its own gain, lowered while a saved clip plays */
		this.liveGain = this.ctx.createGain();
		this.liveGain.connect(this.gain);
		/* hearing the mix is separate from receiving it: muted, it still comes and is still saved */
		this.hearGain = this.ctx.createGain();
		this.hearGain.gain.value = state.listening ? 1 : 0;
		this.hearGain.connect(this.liveGain);
		/* a limiter after the gain, as in the app: boosted peaks are held just under full scale */
		this.limiter = this.ctx.createDynamicsCompressor();
		this.limiter.threshold.value = -0.5;
		this.limiter.knee.value = 0;
		this.limiter.ratio.value = 20;
		this.limiter.attack.value = 0.001;
		this.limiter.release.value = 0.1;
		this.gain.connect(this.limiter);
		this.limiter.connect(this.ctx.destination);
		try { this.recDest = this.ctx.createMediaStreamDestination(); } catch { this.recDest = null; }
		this.setVolume(settings.volumePct);
		return this.ctx;
	},
	/** Called from a click: browsers only let a page make sound after one. */
	unlock() {
		if (!this.ensure()) return;
		this.ctx.resume();
		this.unlocked = true;
	},
	/** 1-100% on the loudness scale (see Loudness). */
	setVolume(percent) {
		settings.volumePct = Math.max(1, Math.min(100, Math.round(percent)));
		if (this.gain) this.gain.gain.value = Loudness.gain(settings.volumePct);
	},
	/** Listen: hear the mix. The first time, this also has the mix start coming from the PC. */
	async start() {
		this.unlock();
		if (!this.ctx) return toast("This browser can't play audio.");
		state.listening = true;
		this.hear(true);
		if (state.stream) return render();
		await this.begin();
	},
	/** The mix coming from the PC, heard or not. */
	async begin() {
		this.unlock();
		if (!this.ctx) return;
		state.stream = true;
		render();
		const r = await command('audio.start', { ws: true });
		if (!r.ok && state.link === 'connected') {
			state.listening = false;
			state.stream = false;
			applog.add('W', 'The PC could not start the mix: ' + (r.error || 'error'));
			toast("The PC couldn't start the mix (" + (r.error || 'error') + ').');
		}
		this.nextTime = 0;
		this.lastSeq = -1;
		render();
	},
	/** Stop hearing it. The mix keeps coming, so a running clip and the saved sound carry on underneath. */
	stop() {
		state.listening = false;
		this.hear(false);
		render();
	},
	hear(on) { if (this.hearGain) this.hearGain.gain.setTargetAtTime(on ? 1 : 0, this.ctx.currentTime, 0.03); },
	/** The connection dropped: listening resumes on reconnect. */
	pause() {
		this.endSegment();
		this.nextTime = 0;
	},
	/** Lowers the live mix while a clip plays (Settings, Lower the mix while a clip plays). */
	duck(on) {
		if (!this.liveGain) return;
		const g = this.liveGain.gain, now = this.ctx.currentTime;
		g.cancelScheduledValues(now);
		g.setValueAtTime(g.value, now);
		g.setTargetAtTime(on ? 1 - settings.duckPct / 100 : 1, now, 0.06);
	},
	receiving() { return performance.now() - this.lastPacketAt < 1000; },
	delayMs() { return this.ctx && this.nextTime ? Math.max(0, Math.round((this.nextTime - this.ctx.currentTime) * 1000)) : 0; },
	dropoutsLastMinute() {
		const cutoff = performance.now() - 60000;
		while (this.dropouts.length && this.dropouts[0] < cutoff) this.dropouts.shift();
		return this.dropouts.length;
	},

	onPacket(u8) {
		if (!state.stream || !this.ctx || u8.length < 24) return;
		const dv = new DataView(u8.buffer, u8.byteOffset, u8.byteLength);
		const seq = dv.getUint32(4, true);
		const fileUs = dv.getUint32(8, true) + dv.getUint32(12, true) * 4294967296;
		const frames = dv.getUint16(20, true);
		const ch = u8[22];
		if (ch !== 2 || u8.length < 24 + frames * 4) return;
		if (this.lastSeq >= 0 && seq !== (this.lastSeq + 1) >>> 0) this.dropouts.push(performance.now());
		this.lastSeq = seq;
		this.lastPacketAt = performance.now();
		this.measured = true;
		if (!this.batchFrames) { this.batchFileUs = fileUs; this.batchSessMs = sessionNowMs(); }
		let pl = 0, pr = 0;
		for (let i = 0; i < frames; i++) {
			const l = dv.getInt16(24 + i * 4, true) / 32768, r = dv.getInt16(26 + i * 4, true) / 32768;
			this.batchL.push(l);
			this.batchR.push(r);
			const al = Math.abs(l), ar = Math.abs(r);
			if (al > pl) pl = al;
			if (ar > pr) pr = ar;
		}
		this.batchFrames += frames;
		meters.push(pl, pr);
		this.batchPeak = Math.max(this.batchPeak, pl, pr);
		if (pl >= 0.999 || pr >= 0.999) this.clippedAt = performance.now();
		if (this.batchFrames >= 960) this.flush();
	},
	flush() {
		const ctx = this.ctx, n = this.batchFrames;
		const buf = ctx.createBuffer(2, n, 48000);
		buf.copyToChannel(Float32Array.from(this.batchL), 0);
		buf.copyToChannel(Float32Array.from(this.batchR), 1);
		const fileUs = this.batchFileUs, sessMs = this.batchSessMs;
		this.batchL = []; this.batchR = []; this.batchFrames = 0;
		if (session) liveEnv.note(session.id, sessMs, this.batchPeak);
		this.batchPeak = 0;
		const now = ctx.currentTime;
		/* about 120 ms of buffer: enough for Wi-Fi to stutter without clicks */
		if (this.nextTime < now + 0.02) this.nextTime = now + 0.12;
		if (this.nextTime > now + 0.5) return; /* too far behind: skip ahead rather than drift */
		const src = ctx.createBufferSource();
		src.buffer = buf;
		src.connect(this.hearGain);
		if (this.recDest) src.connect(this.recDest);
		src.start(this.nextTime);
		this.timeline.push([this.nextTime, fileUs, sessMs]);
		if (this.timeline.length > 200) this.timeline.splice(0, 100);
		this.nextTime += n / 48000;
		this.maybeSegment();
		if (this.segment) { this.kept = { file: this.segment.file, ms: sessMs }; Wave.live(this.segment.file, sessMs, buf); this.segment.heard = true; }
	},
	/** Whether the sound is being saved now: it arrives, the browser plays it through, and a piece is open. */
	keeping() { return !!(this.segment && this.ctx.state === 'running' && performance.now() - this.lastPacketAt < 3000); },
	/** The recording's file time of what's coming out of the speakers now. */
	fileMsNow() {
		const now = this.ctx.currentTime;
		let best = null;
		for (const e of this.timeline) if (e[0] <= now) best = e;
		return best ? best[1] / 1000 + (now - best[0]) * 1000 : null;
	},

	/** The session time of what's coming out of the speakers now. */
	sessionMsNow() {
		const now = this.ctx.currentTime;
		let best = null;
		for (const e of this.timeline) if (e[0] <= now) best = e;
		return best ? best[2] + (now - best[0]) * 1000 : null;
	},

	/* ----- saving the session audio in 30 s pieces, so clips can be played back, whether or not OBS records ----- */
	maybeSegment() {
		const want = settings.saveAudio && state.stream && session && this.recDest && window.MediaRecorder;
		if (!want || (this.segment && this.segment.file !== session.id)) this.endSegment();
		if (!want) return;
		if (this.segment && performance.now() - this.segment.started > 30000) this.endSegment();
		if (this.segment) return;
		const sessMs = this.sessionMsNow();
		if (sessMs === null) return;
		const mime = ['audio/webm;codecs=opus', 'audio/ogg;codecs=opus', 'audio/mp4'].find((t) => MediaRecorder.isTypeSupported(t)) || '';
		let rec;
		try { rec = new MediaRecorder(this.recDest.stream, mime ? { mimeType: mime, audioBitsPerSecond: 96000 } : undefined); } catch { return; }
		const seg = { id: newId(), file: session.id, startMs: Math.round(sessMs), ctxStart: this.ctx.currentTime, started: performance.now(), mime: rec.mimeType, chunks: [] };
		/* Saved every second as it is recorded, not only when the piece ends, so a page that is closed,
		 * crashes or loses power keeps all but the last moments. Each save replaces the last. */
		const keep = () => {
			const blob = new Blob(seg.chunks, { type: seg.mime || 'audio/webm' });
			const durMs = seg.durMs != null ? seg.durMs : Math.round((this.ctx.currentTime - seg.ctxStart) * 1000);
			if (blob.size) idb.put({ id: seg.id, file: seg.file, startMs: seg.startMs, durMs, mime: blob.type, blob, at: Date.now() });
		};
		rec.ondataavailable = (e) => { if (e.data && e.data.size) { seg.chunks.push(e.data); if (rec.state === 'recording') keep(); } };
		/* read as it came in: no need to decode it again */
		rec.onstop = () => { keep(); if (seg.heard && seg.durMs != null) Wave.done(seg.file, seg.startMs, seg.durMs); };
		rec.start(1000);
		seg.rec = rec;
		this.segment = seg;
	},
	endSegment() {
		const seg = this.segment;
		if (!seg) return;
		this.segment = null;
		seg.durMs = Math.round((this.ctx.currentTime - seg.ctxStart) * 1000);
		try { seg.rec.stop(); } catch { /* already stopped */ }
	},
};

/**
 * Pieces being decoded now, so none is decoded twice over: the reading behind ([behind]) takes whatever is going, and a
 * play takes what that reading has begun. Two plays' own never share (each is asked for when it is wanted).
 */
const decoding = new Map();
function decodePiece(ctx, seg, behind) {
	/* (decoded sound is at its context's rate) */
	const key = seg.id + ':' + seg.blob.size + ':' + ctx.sampleRate, had = decoding.get(key);
	if (had && (behind || had.behind)) return had.going;
	const one = { behind, going: seg.blob.arrayBuffer().then((bytes) => ctx.decodeAudioData(bytes)) };
	decoding.set(key, one);
	const gone = () => { if (decoding.get(key) === one) decoding.delete(key); };
	one.going.then(gone, gone);
	return one.going;
}
/** The tables of the copy of [file], read once: {blob, frames: [[at, size]], rate, type, index, channels, primeMs, lengthMs}. */
const aacKept = new Map();
async function aacTables(file) {
	const rec = await idb.aacGet(file);
	if (!rec) return null;
	const key = rec.at + ':' + rec.blob.size, had = aacKept.get(file);
	if (had && had.key === key) return had.tables;
	const tables = await readAac(rec.blob);
	aacKept.set(file, { key, tables });
	if (tables) copyMs[file] = tables.lengthMs;
	return tables;
}
async function readAac(blob) {
	const view = async (from, to) => new DataView(await blob.slice(from, to).arrayBuffer());
	const tag = (d, at) => String.fromCharCode(d.getUint8(at), d.getUint8(at + 1), d.getUint8(at + 2), d.getUint8(at + 3));
	let moov = null;
	for (let at = 0; at + 8 <= blob.size && !moov;) {
		const d = await view(at, at + 16);
		const size = d.getUint32(0) === 1 ? Number(d.getBigUint64(8)) : d.getUint32(0) || blob.size - at;
		if (tag(d, 4) === 'moov') moov = await view(at, at + size);
		if (size < 8) break;
		at += size;
	}
	if (!moov) return null;
	/* the sound track's tables */
	const found = {};
	const walk = (from, to) => {
		for (let at = from; at + 8 <= to;) {
			const size = moov.getUint32(at), name = tag(moov, at + 4);
			if (size < 8) return;
			if (name === 'trak') { const one = Object.assign({}, found); walk(at + 8, at + size); if (!found.esds) Object.assign(found, one); } else if (name === 'mdia' || name === 'minf' || name === 'stbl' || name === 'edts') walk(at + 8, at + size);
			/* the edit list says how much of the start is the encoder's lead, not sound */
			else if (name === 'elst') found.elst = at + 8;
			else if (name === 'stsz' || name === 'stsc' || name === 'stco' || name === 'co64') { if (!found.esds || !found[name]) found[name] = at + 8; } else if (name === 'stsd') {
				for (let i = at + 16; i + 4 < at + size; i++) if (tag(moov, i) === 'esds') {
					/* the decoder's own settings: descriptor 5, its length in bytes that say "more" */
					for (let j = i + 8; j < at + size - 2; j++) if (moov.getUint8(j) === 5) {
						let k = j + 1;
						while (moov.getUint8(k) & 0x80) k++;
						if (moov.getUint8(k) >= 2) { found.esds = moov.getUint16(k + 1); return walk(at + size, to); }
					}
				}
			}
			at += size;
		}
	};
	walk(8, moov.byteLength);
	const chunks = found.co64 || found.stco;
	if (!found.esds || !found.stsz || !found.stsc || !chunks) return null;
	const type = found.esds >> 11, index = (found.esds >> 7) & 15, channels = (found.esds >> 3) & 15;
	const rate = [96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350][index];
	if (!rate) return null;
	let prime = 0;
	if (found.elst && moov.getUint32(found.elst + 4) > 0) {
		const big = moov.getUint8(found.elst) === 1, t = big ? Number(moov.getBigInt64(found.elst + 16)) : moov.getInt32(found.elst + 12);
		if (t > 0) prime = t;
	}
	const one = moov.getUint32(found.stsz + 4), count = moov.getUint32(found.stsz + 8), frames = [];
	for (let c = 0, run = 0, n = moov.getUint32(chunks + 4); c < n && frames.length < count; c++) {
		while (run + 1 < moov.getUint32(found.stsc + 4) && moov.getUint32(found.stsc + 8 + 12 * (run + 1)) <= c + 1) run++;
		let at = found.co64 ? Number(moov.getBigUint64(chunks + 8 + 8 * c)) : moov.getUint32(chunks + 8 + 4 * c);
		for (let i = 0; i < moov.getUint32(found.stsc + 12 + 12 * run) && frames.length < count; i++) {
			const size = one || moov.getUint32(found.stsz + 12 + 4 * frames.length);
			frames.push([at, size]);
			at += size;
		}
	}
	return { blob, frames, rate, type, index, channels, primeMs: prime * 1000 / rate, lengthMs: (frames.length * 1024 - prime) * 1000 / rate };
}
/** Frames [first]..[end] of a copy, each with its ADTS header. */
function adts({ blob, frames, type, index, channels }, first, end) {
	const some = frames.slice(first, end), size = some.reduce((sum, f) => sum + f[1] + 7, 0);
	return { size, async arrayBuffer() {
		if (!some.length) return new ArrayBuffer(0);
		const from = some[0][0], last = some[some.length - 1], data = new Uint8Array(await blob.slice(from, last[0] + last[1]).arrayBuffer()), all = new Uint8Array(size);
		let at = 0;
		for (const [start, len] of some) {
			const n = len + 7;
			all.set([0xff, 0xf1, ((type - 1) << 6) | (index << 2) | (channels >> 2), ((channels & 3) << 6) | (n >> 11), (n >> 3) & 255, ((n & 7) << 5) | 31, 0xfc], at);
			all.set(data.subarray(start - from, start - from + len), at + 7);
			at += n;
		}
		return all.buffer;
	} };
}
/**
 * The sound of an .m4a (AAC, as the PC makes it) in pieces of about 30 s that decode by themselves (ADTS), so hours of it
 * are never decoded at once: [{id, startMs, durMs, blob: {size, arrayBuffer}}]. Empty where the file isn't one of these.
 */
async function aacPieces(file) {
	const t = await aacTables(file);
	if (!t) return [];
	const per = Math.round(30 * t.rate / 1024), ms = 1024000 / t.rate, out = [];
	for (let i = 0; i < t.frames.length; i += per) out.push({ id: 'aac:' + file + ':' + i, startMs: Math.round(i * ms), durMs: Math.round(Math.min(per, t.frames.length - i) * ms), blob: adts(t, i, i + per) });
	return out;
}
/** The piece being written holds part of what is wanted up to [toMs]: finishes it now (the next starts with the next sound). */
async function finishPiece(file, toMs) {
	const seg = audio.segment;
	if (seg && seg.file === file && toMs > seg.startMs) {
		const stopped = new Promise((res) => seg.rec.addEventListener('stop', () => setTimeout(res, 50), { once: true }));
		audio.endSegment();
		await Promise.race([stopped, new Promise((res) => setTimeout(res, 1500))]);
	}
}
/** Decoded saved audio for [fromMs, toMs] of a recording: {sampleRate, pieces:[{atMs, buffer, offsetS, durS}]} */
async function savedAudio(file, fromMs, toMs) {
	const ctx = audio.ensure();
	if (!ctx) return null;
	await finishPiece(file, toMs);
	if (swappedSpans(file).length) return composedSound(ctx, file, fromMs, toMs);
	const segs = (await idb.forFile(file)).filter((s) => s.startMs < toMs && s.startMs + (s.durMs || 30000) > fromMs);
	const pieces = [];
	/* a few at once: one after another kept Play waiting */
	for (let i = 0; i < segs.length; i += 4) {
		const some = segs.slice(i, i + 4);
		const sound = await Promise.all(some.map(async (s) => { try { return await decodePiece(ctx, s); } catch { return null; /* a piece that can't be decoded is skipped */ } }));
		some.forEach((s, k) => {
			const buffer = sound[k];
			if (!buffer) return;
			Wave.take(file, s, buffer);
			const a = Math.max(fromMs, s.startMs), b = Math.min(toMs, s.startMs + buffer.duration * 1000);
			if (b > a) pieces.push({ atMs: a, buffer, offsetS: (a - s.startMs) / 1000, durS: (b - a) / 1000 });
		});
	}
	return pieces.length ? { sampleRate: pieces[0].buffer.sampleRate, pieces } : null;
}

/* ---------- a session's sound with OBS's in it, put together from the copies and this browser's own pieces (swap.js) ---------- */
/** The stretches of session [file] whose sound is OBS's copy. */
function swappedSpans(file) {
	const r = recordings.find((x) => x.file === file);
	return r && r.session ? (r.obs || []).filter((x) => x.swapped) : [];
}
/** Whether a session's sound is, in part, the copy of [file]: then the copy stays. */
const copyUsed = (file, recs = recordings) => recs.some((r) => r.session && (r.obs || []).some((x) => x.swapped && x.file === file));
/** A copy came or went: what was read from it is read again. */
function forgetCopy(file) {
	aacKept.delete(file);
	Wave.forget('aac:' + file);
	for (const r of recordings) if (copyUsed(file, [r])) Wave.forget(r.file);
}
/** {file: length in ms} of the copies of [spans] that are here. */
async function copyLengths(spans) {
	const out = {};
	for (const f of new Set(spans.map((x) => x.file))) { const t = await aacTables(f); if (t) out[f] = t.lengthMs; }
	return out;
}
/** Where there is sound to hear of session [file]: [{startMs, durMs}]. */
async function soundSpans(file) {
	const segs = await idb.forFile(file), spans = swappedSpans(file);
	if (!spans.length) return segs.map((s) => ({ startMs: s.startMs, durMs: s.durMs || 30000 }));
	return SwapSound.plan(spans, await copyLengths(spans), segs, 0, Infinity).map((p) => ({ startMs: p.fromMs, durMs: p.toMs - p.fromMs }));
}
/** What this browser's decoder adds before the sound of a copy, in ms: found once, with a short known sound. */
let decoderLead = null;
function decoderLeadMs() {
	return decoderLead || (decoderLead = (async () => {
		try {
			const bytes = Uint8Array.from(atob(SwapSound.CLICK.base64), (c) => c.charCodeAt(0));
			const got = await new OfflineAudioContext(1, 1, 48000).decodeAudioData(bytes.buffer);
			return SwapSound.delayOf(got.getChannelData(0)) / 48;
		} catch { return 0; }
	})());
}
/**
 * The copy of [file] from [fromMs] to [toMs] of its time, decoded: {buffer, startMs (the copy's time of its first sample)}.
 * Two frames of lead-in and two after, which a piece decoded by itself needs, and which are never heard.
 */
async function copyRange(ctx, file, fromMs, toMs) {
	const t = await aacTables(file);
	if (!t) return null;
	const frame = 1024000 / t.rate;
	const first = Math.max(0, Math.floor((fromMs + t.primeMs) / frame) - 2), end = Math.min(t.frames.length, Math.ceil((toMs + t.primeMs) / frame) + 2);
	if (end <= first) return null;
	const lead = await decoderLeadMs();
	const buffer = await decodePiece(ctx, { id: 'copy:' + file + ':' + first + ':' + end + ':' + ctx.sampleRate, blob: adts(t, first, end) });
	return { buffer, startMs: first * frame - t.primeMs - lead };
}
/** Half the length of the blend where the sound changes from one source to another. */
const BLEND_MS = 5;
/** [savedAudio]'s answer for a session with OBS's sound in it. */
async function composedSound(ctx, file, fromMs, toMs) {
	const spans = swappedSpans(file);
	const parts = SwapSound.plan(spans, await copyLengths(spans), await idb.forFile(file), fromMs, toMs);
	/* each: [fromMs, toMs] of the session, heard from buffer, whose first sample is at zeroMs */
	const got = [];
	for (const p of parts) {
		if (p.seg) {
			try {
				const buffer = await decodePiece(ctx, p.seg);
				got.push({ fromMs: p.fromMs, toMs: Math.min(p.toMs, p.seg.startMs + buffer.duration * 1000), zeroMs: p.seg.startMs, buffer, from: 'own' });
			} catch { /* a piece that can't be decoded is skipped */ }
			continue;
		}
		const shift = p.atMs - p.fromMs;
		for (let a = p.fromMs; a < p.toMs; a += 30000) {
			const b = Math.min(p.toMs, a + 30000);
			const c = await copyRange(ctx, p.file, a + shift - BLEND_MS, b + shift + BLEND_MS).catch(() => null);
			if (c) got.push({ fromMs: a, toMs: b, zeroMs: c.startMs - shift, buffer: c.buffer, from: p.file + ':' + Math.round(shift) });
		}
	}
	const joins = [];
	for (let i = 1; i < got.length; i++) {
		const a = got[i - 1], b = got[i], at = b.fromMs;
		if (a.from === b.from || Math.abs(at - a.toMs) > 50) continue;
		const lo = Math.max(fromMs, at - BLEND_MS), hi = Math.min(toMs, at + BLEND_MS), rate = ctx.sampleRate, n = Math.round((hi - lo) * rate / 1000);
		if (n < 2) continue;
		const buffer = ctx.createBuffer(2, n, rate);
		for (let ch = 0; ch < 2; ch++) {
			const out = buffer.getChannelData(ch), of = (x) => x.buffer.getChannelData(Math.min(ch, x.buffer.numberOfChannels - 1));
			const da = of(a), db = of(b), ia = Math.round((lo - a.zeroMs) * rate / 1000), ib = Math.round((lo - b.zeroMs) * rate / 1000);
			for (let k = 0; k < n; k++) { const w = k / (n - 1); out[k] = (da[ia + k] || 0) * (1 - w) + (db[ib + k] || 0) * w; }
		}
		a.toMs = lo;
		b.fromMs = hi;
		joins.push({ fromMs: lo, toMs: hi, zeroMs: lo, buffer });
	}
	const pieces = got.concat(joins).filter((x) => x.toMs - x.fromMs > 0.01).sort((a, b) => a.fromMs - b.fromMs)
		.map((x) => ({ atMs: x.fromMs, buffer: x.buffer, offsetS: (x.fromMs - x.zeroMs) / 1000, durS: (x.toMs - x.fromMs) / 1000 }));
	return pieces.length ? { sampleRate: pieces[0].buffer.sampleRate, pieces } : null;
}
/** What Wave reads of session or copy [file]: the saved pieces; with OBS's sound in the session, 30 s of the whole at a time. */
async function wavePieces(file) {
	if (file.startsWith('aac:')) return aacPieces(file.slice(4));
	if (!swappedSpans(file).length) return idb.forFile(file);
	const spans = await soundSpans(file), end = Math.max(0, ...spans.map((s) => s.startMs + s.durMs)), out = [];
	for (let a = 0; a < end; a += 30000) {
		const b = Math.min(end, a + 30000);
		if (spans.some((s) => s.startMs < b && s.startMs + s.durMs > a)) out.push({ id: 'whole:' + file + ':' + a, startMs: a, durMs: b - a, composed: file });
	}
	return out;
}
/** 30 s of a session's sound as one buffer, for its picture. */
async function wholePiece(ctx, sg) {
	const rate = ctx.sampleRate, out = ctx.createBuffer(1, Math.max(1, Math.round(sg.durMs * rate / 1000)), rate), to = out.getChannelData(0);
	const got = await composedSound(ctx, sg.composed, sg.startMs, sg.startMs + sg.durMs);
	if (!got) throw new Error('unreadable');
	for (const p of got.pieces) {
		const at = Math.round((p.atMs - sg.startMs) * rate / 1000), off = Math.round(p.offsetS * rate), n = Math.round(p.durS * rate);
		for (let ch = 0; ch < p.buffer.numberOfChannels; ch++) {
			const d = p.buffer.getChannelData(ch);
			for (let i = 0; i < n && at + i < to.length; i++) { const v = d[off + i] || 0; if (Math.abs(v) > Math.abs(to[at + i])) to[at + i] = v; }
		}
	}
	return out;
}

/**
 * A play longer than this is decoded a stretch at a time, a minute or so ahead, so hours of sound are never held at once
 * (decoded, they are about 1.4 GB an hour).
 */
const LONG_PLAY_MS = 15 * 60000, STRETCH_MS = 30000;
/**
 * Plays saved audio: a clip, a stretch of the trimmer, or an AAC file. It can pause and move to any
 * point ([seek]); the live mix is lowered only while it sounds.
 */
const player = {
	key: null,
	sources: [],
	startedAt: 0,
	base: 0,
	fromMs: 0,
	toMs: 0,
	paused: false,
	pausedAt: 0,
	got: null,
	turn: 0,
	/** how much is decoded ahead of a long play, ms */
	AHEAD: 60000,
	/** goes up each time what is scheduled is thrown away; the session time scheduled up to */
	round: 0,
	feeding: -1,
	upTo: 0,
	/** a long play whose first stretch is still being decoded: its clock hasn't started */
	starting: false,
	/** paused by something outside the page, which may let it go on again */
	outside: false,
	/** the silent element that plays beside the decoded sound, see [keeper] */
	holder: { paused: () => { if (!player.el) player.taken(); }, resumed: () => heard(audio.ctx, () => { if (player.outside && !player.el) player.resume(); }) },
	taken() {
		if (!this.key || this.paused) return;
		this.pause();
		this.outside = true;
	},
	/** [skips]: parts cut out of the middle, jumped over; [startPaused]: ready at [atMs], not yet playing */
	/** Plays, before anything else: the reading of waveforms waits until the sound is out. */
	async play(...args) {
		const release = Wave.hold();
		try { await this.load(...args); } finally { setTimeout(release, 250); }
	},
	async load(key, file, fromMs, toMs, atMs = fromMs, skips = [], startPaused = false) {
		this.stop();
		audio.unlock();
		/* within the tap, before anything is waited for */
		if (!startPaused) keeper.play(this.holder);
		/* only the newest play goes on after the wait for its sound; a Stop meanwhile ends it too */
		const turn = this.turn;
		let got;
		if (toMs - fromMs - (skips || []).reduce((sum, [a, b]) => sum + Math.max(0, b - a), 0) > LONG_PLAY_MS) {
			await finishPiece(file, toMs);
			got = audio.ensure() && (await soundSpans(file)).some((x) => x.startMs < toMs && x.startMs + x.durMs > fromMs) ? { long: true, pieces: [] } : null;
		} else got = await savedAudio(file, fromMs, toMs);
		const onPc = got ? false : await soundOnPc(file, fromMs, toMs);
		if (turn !== this.turn) return;
		if (!got) { keeper.pause(); return toast(onPc ? ON_PC : 'No audio saved in this browser for that part. Listen in this browser to keep it.'); }
		this.file = file;
		/* one thing plays at a time: a video gives way */
		if (watching) watching.leave(true);
		this.got = got;
		this.key = key;
		this.fromMs = fromMs;
		this.toMs = toMs;
		this.parts = keptParts(fromMs, toMs, skips);
		if (startPaused) { this.paused = true; this.pausedAt = Math.max(fromMs, Math.min(toMs, atMs)); } else {
			this.startAt(Math.max(fromMs, Math.min(toMs, atMs)));
			audio.duck(true);
		}
		/* the bars and times update in place (see tick); this only notices the end */
		this.timer = setInterval(() => { if (this.paused) return; if (!audio.ctx || (!this.starting && audio.ctx.currentTime >= this.endAt)) this.finish(); else this.feed(); }, 250);
		render();
	},
	/** The clip's own way to the speakers: the saved sound joins the output here, and the spectrum listens here. */
	bus: null,
	wire() {
		if (this.bus) return this.bus;
		this.bus = audio.ctx.createGain();
		this.bus.connect(audio.gain);
		const tap = Spectrum.tap(audio.ctx);
		if (tap) this.bus.connect(tap);
		return this.bus;
	},
	/** An <audio>'s sound is heard by the spectrum only through a copy of it (captureStream), which leaves the element playing
	 * as it did. Safari has no such copy, and taking the element into Web Audio could silence it: there is no spectrum then.
	 * (Firefox's older copy mutes the element, so it isn't used.) */
	listenTo(el) {
		this.copy = null;
		/* the page says there is none only once that is known: [heardEl] false */
		const none = (why) => { if (why) applog.add('W', 'No spectrum for this file: ' + why); this.heardEl = false; render(); };
		const tap = Spectrum.tap(audio.ctx);
		if (!tap || !el.captureStream) return none();
		try {
			const stream = el.captureStream();
			/* the copy's sound may come only later, and a file played again from its end comes as a new track */
			const join = () => {
				if (this.el !== el || !stream.getAudioTracks().some((t) => t.readyState === 'live')) return;
				try {
					if (this.copy) this.copy.disconnect();
					this.copy = audio.ctx.createMediaStreamSource(stream);
					this.copy.connect(tap);
				} catch (e) { return none(e && e.message); }
				if (this.heardEl !== true) { this.heardEl = true; render(); }
			};
			join();
			stream.addEventListener('addtrack', join);
		} catch (e) { none(e && e.message); }
	},
	/** Whether the spectrum hears the <audio> playing: null while that isn't known. */
	heardEl: null,
	/** Schedules the decoded pieces from [ms] on, each kept part straight after the one before. */
	startAt(ms) {
		this.stopSources();
		const ctx = audio.ctx, t0 = ctx.currentTime + 0.05;
		/* in a cut-out: carry on where it ends */
		for (const [a, b] of this.parts || []) if (ms < a) { ms = a; break; } else if (ms < b) break;
		let when = t0;
		this.timeline = [];
		for (const [a, b] of this.parts || [[this.fromMs, this.toMs]]) {
			if (b <= ms) continue;
			const from = Math.max(a, ms);
			this.timeline.push([when, from, b]);
			when += (b - from) / 1000;
		}
		this.startedAt = t0;
		this.base = ms;
		this.endAt = when;
		this.upTo = ms;
		this.starting = !!this.got.long;
		if (this.got.long) this.feed(); else this.schedule(this.got.pieces, ms, this.toMs);
	},
	/** Each of [pieces] between [lo] and [hi] of the session, at its place on [timeline]. */
	schedule(pieces, lo, hi) {
		const ctx = audio.ctx;
		for (const [when, from, to] of this.timeline) {
			for (const p of pieces) {
				const x = Math.max(from, lo, p.atMs), y = Math.min(to, hi, p.atMs + p.durS * 1000);
				if (y <= x) continue;
				let at = when + (x - from) / 1000, offset = p.offsetS + (x - p.atMs) / 1000, dur = (y - x) / 1000;
				/* decoded too late for its start: what is past is left out, so the rest stays in its place */
				const late = this.got.long ? ctx.currentTime - at : 0;
				if (late > 0) { at += late; offset += late; dur -= late; }
				if (dur <= 0) continue;
				const src = ctx.createBufferSource();
				src.buffer = p.buffer;
				src.connect(this.wire());
				src.start(at, offset, dur);
				/* what has played is let go of, and more is decoded (a page in the background may run its timers late) */
				src.onended = () => { const i = this.sources.indexOf(src); if (i >= 0) this.sources.splice(i, 1); this.feed(); };
				this.sources.push(src);
			}
		}
	},
	/** How much of what is still to play lies before session time [ms]. */
	aheadTo(ms) {
		const pos = this.posMs();
		return (this.timeline || []).reduce((sum, [, from, to]) => sum + Math.max(0, Math.min(to, ms) - Math.max(from, pos)), 0);
	},
	/** A long play: decodes and schedules stretches until enough lies ahead. */
	async feed() {
		const round = this.round;
		if (!this.got || !this.got.long || this.paused || this.feeding === round) return;
		this.feeding = round;
		try {
			while (round === this.round && !this.paused && this.upTo < this.toMs && this.aheadTo(this.upTo) < this.AHEAD) {
				const a = this.upTo, b = Math.min(this.toMs, a + STRETCH_MS);
				/* with OBS's sound in the session, a little either side, so a change of source at the border is blended */
				const margin = swappedSpans(this.file).length ? 2 * BLEND_MS : 0;
				const got = await savedAudio(this.file, a - margin, b + margin).catch((e) => { applog.add('W', 'A stretch of the sound couldn’t be read: ' + (e && e.message)); return null; });
				if (round !== this.round) return;
				/* the first is here: the clock starts now, so none of it is missed */
				if (this.starting) {
					const wait = audio.ctx.currentTime + 0.05 - this.startedAt;
					for (const x of this.timeline) x[0] += wait;
					this.startedAt += wait;
					this.endAt += wait;
					this.starting = false;
				}
				if (got) this.schedule(got.pieces, a, b);
				this.upTo = b;
			}
		} finally { if (this.feeding === round) this.feeding = -1; }
	},
	stopSources() {
		this.round++;
		for (const s of this.sources) { s.onended = null; try { s.stop(); } catch { /* done */ } }
		this.sources = [];
	},
	/** An OBS recording's AAC file saved in this browser. Too long to decode at once, so it streams from an <audio>. */
	async playAac(file) {
		const release = Wave.hold();
		try { await this.loadAac(file); } finally { setTimeout(release, 250); }
	},
	async loadAac(file) {
		this.stop();
		audio.unlock();
		const turn = this.turn;
		const rec = await idb.aacGet(file);
		if (turn !== this.turn) return;
		if (!rec) return toast('That AAC file isn’t saved in this browser.');
		if (watching) watching.leave(true);
		const url = URL.createObjectURL(rec.blob);
		const el = new Audio(url);
		this.el = el; this.url = url;
		this.key = 'aac:' + file;
		this.fromMs = 0; this.toMs = 1;
		el.addEventListener('loadedmetadata', () => { this.toMs = el.duration * 1000 || 1; render(); });
		el.addEventListener('ended', () => this.finish());
		el.addEventListener('pause', () => { if (this.el === el && el.paused && !el.ended) this.taken(); });
		el.addEventListener('play', () => {
			if (this.el !== el || !this.outside || el.paused) return;
			this.outside = false; this.paused = false; audio.duck(true); render();
		});
		try { await el.play(); } catch { this.stop(); return toast('This browser couldn’t play the AAC file.'); }
		if (this.el === el) this.listenTo(el);
		audio.duck(true);
		render();
	},
	posMs() {
		if (!this.key) return 0;
		if (this.paused) return this.pausedAt;
		if (this.el) return this.el.currentTime * 1000;
		if (!audio.ctx) return 0;
		if (this.starting) return this.base;
		/* where the sound is now, the cut-outs jumped */
		const now = audio.ctx.currentTime;
		for (const [at, from, to] of this.timeline || []) if (now < at + (to - from) / 1000) return Math.max(from, from + (now - at) * 1000);
		return this.timeline && this.timeline.length ? this.toMs : Math.min(this.toMs, this.base + Math.max(0, now - this.startedAt) * 1000);
	},
	/** Moves to [ms] of what is playing, playing on (or staying paused) from there. */
	seek(ms) {
		if (!this.key) return;
		ms = Math.max(this.fromMs, Math.min(this.toMs, ms));
		if (ms < this.toMs) this.ended = false;
		if (this.paused) this.pausedAt = ms;
		else if (this.el) this.el.currentTime = ms / 1000;
		else if (this.got) this.startAt(ms);
		render();
	},
	pause() {
		if (!this.key || this.paused) return;
		this.pausedAt = this.posMs();
		this.paused = true;
		this.outside = false;
		if (this.el) this.el.pause(); else { this.stopSources(); keeper.pause(); }
		audio.duck(false);
		render();
	},
	resume() {
		if (!this.key || !this.paused) return;
		/* Play again, from the start */
		if (this.ended) { this.ended = false; this.pausedAt = this.fromMs; }
		this.paused = false;
		this.outside = false;
		if (this.el) { this.el.currentTime = this.pausedAt / 1000; this.el.play().catch(() => {}); } else { audio.unlock(); keeper.play(this.holder); this.startAt(this.pausedAt); }
		audio.duck(true);
		render();
	},
	toggle() { if (this.paused) this.resume(); else this.pause(); },
	/**
	 * The end. With the player's page open it stays there, paused (Play again, the next clip offered,
	 * never started by itself); the mini player alone goes, as before. The mix is back at full level either way.
	 */
	finish() {
		if (!view.fullPlayer) return this.stop();
		this.ended = true;
		this.pause();
		this.pausedAt = this.toMs;
		render();
	},
	stop() {
		this.turn++;
		this.ended = false;
		this.outside = false;
		keeper.pause();
		if (this.copy) { this.copy.disconnect(); this.copy = null; }
		this.heardEl = null;
		if (this.el) { try { this.el.pause(); } catch { /* fine */ } URL.revokeObjectURL(this.url); this.el = null; this.url = null; }
		this.stopSources();
		this.got = null;
		this.file = null;
		this.parts = null;
		this.timeline = null;
		clearInterval(this.timer);
		const was = this.key, paused = this.paused;
		this.paused = false;
		if (was) { this.key = null; if (!paused) audio.duck(false); render(); }
	},
};

/** [go] once the sound really runs again: a browser that won't let it leaves the clip paused, not playing silently. */
const heard = (ctx, go) => { if (ctx) ctx.resume().then(go, () => {}); };

/** A few seconds of silence, as a WAV. */
function silence(seconds) {
	const rate = 8000, n = rate * seconds, v = new DataView(new ArrayBuffer(44 + n));
	const put = (at, text) => { for (let i = 0; i < text.length; i++) v.setUint8(at + i, text.charCodeAt(i)); };
	put(0, 'RIFF'); v.setUint32(4, 36 + n, true); put(8, 'WAVEfmt '); v.setUint32(16, 16, true); v.setUint16(20, 1, true); v.setUint16(22, 1, true);
	v.setUint32(24, rate, true); v.setUint32(28, rate, true); v.setUint16(32, 1, true); v.setUint16(34, 8, true); put(36, 'data'); v.setUint32(40, n, true);
	for (let i = 0; i < n; i++) v.setUint8(44 + i, 128);
	return new Blob([v.buffer], { type: 'audio/wav' });
}
/**
 * Web Audio takes no hold of the device's sound and plays on over other apps. So while a clip plays through it, a silent <audio>
 * plays beside it, as a player: when the browser pauses that for another app, the clip pauses with it. (Over 5 s long, or Chrome
 * doesn't count it as one.) [owner]: {paused, resumed}. Where play() is refused, the clip plays all the same.
 */
const keeper = {
	el: null,
	owner: null,
	play(owner) {
		this.owner = owner;
		if (!this.el) {
			const el = this.el = new Audio(URL.createObjectURL(silence(7)));
			el.loop = true;
			el.addEventListener('pause', () => { if (el.paused) this.owner.paused(); });
			el.addEventListener('play', () => { if (!el.paused) this.owner.resumed(); });
		}
		this.el.play().catch(() => {});
	},
	pause() { if (this.el && !this.el.paused) this.el.pause(); },
};

/** The clip's sound, as it is now, as a .wav. null (with a word) when it isn't saved in this browser. */
async function clipWav(r, c) {
	const got = await clipSound(r, c);
	if (!got) { toast(await soundOnPc(r.file, c.startMs, c.endMs) ? ON_PC : 'No audio saved in this browser for this clip.'); return null; }
	const num = r.clips.findIndex((x) => x.id === c.id) + 1;
	/* its own name, where it has one (as the app's Clip.fullName) */
	return { name: (ownName(c) ? Studio.fileName(ownName(c)) : entryName(r) + ' clip ' + num) + '.wav', blob: wavBlob(got.rate, got.L, got.R) };
}
/** Two channels as a 16-bit .wav. */
function wavBlob(rate, L, R) {
	const n = L.length;
	const data = new DataView(new ArrayBuffer(44 + n * 4));
	const str = (o, t) => { for (let i = 0; i < t.length; i++) data.setUint8(o + i, t.charCodeAt(i)); };
	str(0, 'RIFF'); data.setUint32(4, 36 + n * 4, true); str(8, 'WAVE'); str(12, 'fmt ');
	data.setUint32(16, 16, true); data.setUint16(20, 1, true); data.setUint16(22, 2, true);
	data.setUint32(24, rate, true); data.setUint32(28, rate * 4, true); data.setUint16(32, 4, true); data.setUint16(34, 16, true);
	str(36, 'data'); data.setUint32(40, n * 4, true);
	for (let i = 0; i < n; i++) {
		data.setInt16(44 + i * 4, Math.max(-1, Math.min(1, L[i])) * 32767, true);
		data.setInt16(46 + i * 4, Math.max(-1, Math.min(1, R[i])) * 32767, true);
	}
	return new Blob([data], { type: 'audio/wav' });
}

/**
 * Share: the share sheet where the browser has one for files (a secure address, https or localhost,
 * on most phones), otherwise the file is downloaded and can be shared from there. Uses the clip as
 * it is now, edits included.
 */
async function shareClipAudio(r, c) {
	const w = await clipWav(r, c);
	if (w) await shareWav(r, c, w);
}
/** [w] ([clipWav]) to the share sheet, with [text] where it takes words too; otherwise downloaded. Called straight from a tap
 * when [w] is ready, so share() still has it. */
async function shareWav(r, c, w, text = '') {
	const file = new File([w.blob], w.name, { type: 'audio/wav' });
	if (navigator.canShare && navigator.canShare({ files: [file] })) {
		const data = { files: [file], title: clipName(c, r) };
		if (text && navigator.canShare(Object.assign({ text }, data))) data.text = text;
		try { await navigator.share(data); return; } catch (e) {
			if (e && e.name === 'AbortError') return;
			applog.add('W', 'Sharing the clip failed: ' + (e && e.name));
		}
	}
	download(w.name, w.blob);
	toast(touchScreen() ? 'This browser can\u2019t open the share sheet here, so the clip was downloaded. Find it in Files or Downloads and share it from there.' : 'Sharing isn\u2019t available here, so the clip was downloaded.');
}

/** A colour token's value, read once: the tokens don't change while the page runs. */
const tokenCache = new Map();
function tokenColour(name) {
	if (!tokenCache.has(name)) tokenCache.set(name, getComputedStyle(document.documentElement).getPropertyValue(name).trim());
	return tokenCache.get(name);
}

/* ---------- meters, drawn the way OBS draws them ---------- */
const meters = {
	db: [-60, -60],
	hold: [-60, -60],
	holdAt: [0, 0],
	pending: [0, 0],
	last: performance.now(),
	push(l, r) {
		this.pending[0] = Math.max(this.pending[0], l);
		this.pending[1] = Math.max(this.pending[1], r);
	},
	/** called each frame: OBS falls at 23.53 dB a second and holds the peak for 20 s */
	step() {
		const now = performance.now(), dt = (now - this.last) / 1000;
		this.last = now;
		const live = state.stream && audio.receiving();
		for (let i = 0; i < 2; i++) {
			const p = this.pending[i];
			const pdb = live && p > 0 ? Math.max(-60, 20 * Math.log10(p)) : -60;
			this.pending[i] = 0;
			this.db[i] = Math.max(pdb, this.db[i] - 23.53 * dt);
			if (this.db[i] >= this.hold[i] || now - this.holdAt[i] > 20000) { this.hold[i] = this.db[i]; this.holdAt[i] = now; }
		}
	},
	draw(canvas, dim) {
		const dpr = window.devicePixelRatio || 1, w = canvas.clientWidth, hgt = canvas.clientHeight;
		if (!w) return;
		/* nothing moved since this canvas was last drawn: leave it (an idle meter costs nothing) */
		const sig = this.db.map((d) => d.toFixed(1)).join() + '|' + this.hold.map((d) => d.toFixed(1)).join() + '|' + w + 'x' + hgt;
		if (canvas.drawn === sig) return;
		canvas.drawn = sig;
		if (canvas.width !== Math.round(w * dpr)) { canvas.width = Math.round(w * dpr); canvas.height = Math.round(hgt * dpr); }
		const g = canvas.getContext('2d');
		g.setTransform(dpr, 0, 0, dpr, 0, 0);
		g.clearRect(0, 0, w, hgt);
		const bar = (hgt - 4) / 2, x = (db) => ((db + 60) / 60) * w;
		const col = (n) => tokenColour(n);
		const zones = [[-60, -20, '--meter-green'], [-20, -9, '--meter-yellow'], [-9, 0, '--meter-red']];
		for (let i = 0; i < 2; i++) {
			const y = i * (bar + 4);
			for (const [a, b, c] of zones) {
				g.globalAlpha = dim ? 0.5 : 1;
				g.fillStyle = col(c + '-off');
				g.fillRect(x(a), y, x(b) - x(a), bar);
				const lit = Math.min(b, this.db[i]);
				if (lit > a) { g.fillStyle = col(c); g.fillRect(x(a), y, x(lit) - x(a), bar); }
			}
			if (this.hold[i] > -59) {
				const hx = x(this.hold[i]);
				g.fillStyle = col(this.hold[i] > -9 ? '--meter-red' : this.hold[i] > -20 ? '--meter-yellow' : '--meter-green');
				g.fillRect(Math.min(w - 2, hx), y, 2, bar);
			}
		}
		g.globalAlpha = 1;
	},
	label() {
		if (!state.listening) return 'Not listening';
		if (!audio.receiving()) return 'No sound arriving';
		return 'Peak ' + dbText(Math.max(this.db[0], this.db[1]));
	},
};

/** A level in words: a real minus sign, and "silent" at the meter's floor. */
const dbText = (d) => { const n = Math.round(d); return n <= -60 ? 'silent' : (n < 0 ? '\u2212' : '') + Math.abs(n) + ' dB'; };

/* =============================================================== live picture */

/*
 * The plugin sends H.264 (Annex B) frames. Browsers play H.264 through Media Source Extensions
 * in fragmented MP4, which also works on a plain http:// page, so each frame is repackaged here:
 * one init segment from the SPS and PPS, then one small fragment per frame.
 */
const mp4 = {
	box(type, ...parts) {
		const size = 8 + parts.reduce((n, p) => n + p.length, 0);
		const out = new Uint8Array(size);
		const dv = new DataView(out.buffer);
		dv.setUint32(0, size);
		for (let i = 0; i < 4; i++) out[4 + i] = type.charCodeAt(i);
		let o = 8;
		for (const p of parts) { out.set(p, o); o += p.length; }
		return out;
	},
	full(type, version, flags, ...parts) {
		return this.box(type, new Uint8Array([version, (flags >> 16) & 255, (flags >> 8) & 255, flags & 255]), ...parts);
	},
	u32(...v) { const b = new Uint8Array(v.length * 4), d = new DataView(b.buffer); v.forEach((x, i) => d.setUint32(i * 4, x)); return b; },
	u16(...v) { const b = new Uint8Array(v.length * 2), d = new DataView(b.buffer); v.forEach((x, i) => d.setUint16(i * 2, x)); return b; },
	u8(...v) { return new Uint8Array(v); },
	matrix() { return this.u32(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000); },
	init(sps, pps, w, hgt) {
		const avcC = this.box('avcC', this.u8(1, sps[1], sps[2], sps[3], 0xff, 0xe1), this.u16(sps.length), sps, this.u8(1), this.u16(pps.length), pps);
		const avc1 = this.box('avc1', new Uint8Array(6), this.u16(1), new Uint8Array(16), this.u16(w, hgt), this.u32(0x480000, 0x480000, 0), this.u16(1),
			new Uint8Array(32), this.u16(0x18, 0xffff), avcC);
		const stbl = this.box('stbl', this.full('stsd', 0, 0, this.u32(1), avc1), this.full('stts', 0, 0, this.u32(0)), this.full('stsc', 0, 0, this.u32(0)),
			this.full('stsz', 0, 0, this.u32(0, 0)), this.full('stco', 0, 0, this.u32(0)));
		const minf = this.box('minf', this.full('vmhd', 0, 1, new Uint8Array(8)), this.box('dinf', this.full('dref', 0, 0, this.u32(1), this.full('url ', 0, 1))), stbl);
		const mdia = this.box('mdia', this.full('mdhd', 0, 0, this.u32(0, 0, 90000, 0), this.u16(0x55c4, 0)),
			this.full('hdlr', 0, 0, this.u32(0), new Uint8Array([118, 105, 100, 101]), new Uint8Array(12), new Uint8Array([86, 105, 100, 101, 111, 0])), minf);
		const trak = this.box('trak', this.full('tkhd', 0, 3, this.u32(0, 0, 1, 0, 0, 0, 0), this.u16(0, 0, 0, 0), this.matrix(), this.u32(w << 16, hgt << 16)), mdia);
		const mvex = this.box('mvex', this.full('trex', 0, 0, this.u32(1, 1, 0, 0, 0)));
		const moov = this.box('moov', this.full('mvhd', 0, 0, this.u32(0, 0, 1000, 0, 0x10000), this.u16(0x100, 0), new Uint8Array(8), this.matrix(), new Uint8Array(24), this.u32(2)), trak, mvex);
		const ftyp = this.box('ftyp', new Uint8Array([105, 115, 111, 109]), this.u32(0x200), new Uint8Array([105, 115, 111, 109, 105, 115, 111, 50, 97, 118, 99, 49, 109, 112, 52, 49]));
		const out = new Uint8Array(ftyp.length + moov.length);
		out.set(ftyp); out.set(moov, ftyp.length);
		return out;
	},
	fragment(seq, decodeTime, duration, key, sample) {
		const flags = key ? 0x02000000 : 0x01010000;
		const trunLen = 12 + 4 + 4 + 12; /* header, count, offset, one sample */
		const moofLen = 8 + 16 + 8 + 16 + 20 + trunLen;
		const traf = this.box('traf', this.full('tfhd', 0, 0x020000, this.u32(1)),
			this.full('tfdt', 1, 0, this.u32(Math.floor(decodeTime / 4294967296), decodeTime >>> 0)),
			this.full('trun', 0, 0x701, this.u32(1, moofLen + 8, duration, sample.length, flags)));
		const moof = this.box('moof', this.full('mfhd', 0, 0, this.u32(seq)), traf);
		const mdat = this.box('mdat', sample);
		const out = new Uint8Array(moof.length + mdat.length);
		out.set(moof); out.set(mdat, moof.length);
		return out;
	},
};

/** Split Annex B into NAL units. */
function nals(buf) {
	const out = [];
	let i = 0, start = -1;
	while (i + 3 <= buf.length) {
		const sc3 = buf[i] === 0 && buf[i + 1] === 0 && buf[i + 2] === 1;
		const sc4 = i + 4 <= buf.length && buf[i] === 0 && buf[i + 1] === 0 && buf[i + 2] === 0 && buf[i + 3] === 1;
		if (sc3 || sc4) {
			if (start >= 0) out.push(buf.subarray(start, i));
			i += sc4 ? 4 : 3;
			start = i;
		} else i++;
	}
	if (start >= 0 && start < buf.length) out.push(buf.subarray(start));
	return out;
}

const video = {
	el: null,
	ms: null,
	sb: null,
	queue: [],
	sps: null,
	pps: null,
	inited: false,
	seq: 1,
	firstPts: null,
	lastPts: 0,
	supported: !!(window.MediaSource || window.ManagedMediaSource),
	async start() {
		if (!this.supported) return toast("This browser can't show the live picture.");
		state.video = true;
		render();
		const r = await command('video.start', { ws: true });
		if (!r.ok && state.link === 'connected') { state.video = false; toast("The PC couldn't start the live picture."); render(); }
	},
	async stop() {
		state.video = false;
		this.reset();
		render();
		await command('video.stop');
	},
	reset() {
		this.inited = false;
		this.queue = [];
		this.firstPts = null;
		this.sb = null;
		if (this.ms && this.el) { try { URL.revokeObjectURL(this.el.src); } catch { /* fine */ } }
		this.ms = null;
	},
	attach(el) {
		if (this.el === el) return;
		this.el = el;
		this.reset();
	},
	setup(sps, pps) {
		const MS = window.MediaSource || window.ManagedMediaSource;
		const codec = 'avc1.' + [sps[1], sps[2], sps[3]].map((x) => x.toString(16).padStart(2, '0')).join('');
		const mime = 'video/mp4; codecs="' + codec + '"';
		if (!MS.isTypeSupported(mime) || !this.el) return false;
		this.ms = new MS();
		this.el.disableRemotePlayback = true;
		this.el.src = URL.createObjectURL(this.ms);
		this.ms.addEventListener('sourceopen', () => {
			try {
				this.sb = this.ms.addSourceBuffer(mime);
				this.sb.mode = 'segments';
				this.sb.addEventListener('updateend', () => this.pump());
				this.queue.unshift(mp4.init(sps, pps, 640, 360));
				this.pump();
			} catch { this.reset(); }
		}, { once: true });
		return true;
	},
	pump() {
		const sb = this.sb;
		if (!sb || sb.updating || !this.queue.length) return;
		try {
			/* keep it live: trim what's long past, and jump to the newest frame if behind */
			const b = sb.buffered;
			if (b.length && this.el) {
				const end = b.end(b.length - 1);
				if (end - this.el.currentTime > 0.6) this.el.currentTime = end - 0.1;
				if (this.el.currentTime - b.start(0) > 20) { sb.remove(b.start(0), this.el.currentTime - 5); return; }
			}
			sb.appendBuffer(this.queue.shift());
			if (this.el && this.el.paused) this.el.play().catch(() => {});
		} catch { this.reset(); }
	},
	onFrame(u8) {
		if (!state.video || u8.length < 17) return;
		const dv = new DataView(u8.buffer, u8.byteOffset, u8.byteLength);
		const size = dv.getUint32(4, true);
		const flags = u8[8];
		const pts = dv.getUint32(9, true) + dv.getInt32(13, true) * 4294967296;
		const data = u8.subarray(17, 17 + size);
		const units = nals(data);
		if (flags & 1) {
			for (const n of units) {
				if ((n[0] & 31) === 7) this.sps = n.slice();
				if ((n[0] & 31) === 8) this.pps = n.slice();
			}
			return;
		}
		if (!this.inited) {
			if (!(flags & 2) || !this.sps || !this.pps || !this.el) return;
			if (!this.setup(this.sps, this.pps)) return;
			this.inited = true;
		}
		const keep = units.filter((n) => { const t = n[0] & 31; return t !== 7 && t !== 8 && t !== 9; });
		const total = keep.reduce((s, n) => s + 4 + n.length, 0);
		const sample = new Uint8Array(total);
		let o = 0;
		for (const n of keep) { new DataView(sample.buffer).setUint32(o, n.length); sample.set(n, o + 4); o += 4 + n.length; }
		if (this.firstPts === null) this.firstPts = pts;
		const t = Math.round(((pts - this.firstPts) * 90000) / 1e6);
		const dur = Math.max(1, Math.round(((pts - this.lastPts) * 90000) / 1e6)) || 3750;
		this.lastPts = pts;
		this.queue.push(mp4.fragment(this.seq++, Math.max(0, t), dur > 90000 ? 3750 : dur, !!(flags & 2), sample));
		if (this.queue.length > 60) this.queue.splice(1, this.queue.length - 30);
		this.pump();
	},
};

function onBinary(u8) {
	if (u8.length < 4) return;
	const magic = String.fromCharCode(u8[0], u8[1], u8[2], u8[3]);
	if (magic === 'ODA1') audio.onPacket(u8);
	else if (magic === 'ODV1') video.onFrame(u8);
}

/* =============================================================== clips */

/* A clip is a recording of the mix in this browser, timed on the session: it starts at your click
 * and ends at your next one, whether or not OBS records, and starting or stopping the recording
 * never ends it. Trim it afterwards to take in more: the sound around it is kept. Each clip is
 * named after the OBS recording ("2026-11-28 19-02-11 clip 2"), or the name OBS would give one. */
const canClip = () => state.link === 'connected' && !!session && !state.obsClosed;
/** The last clip line, only while the link is up: after a drop it would read as news about the drop. */
const freshSaved = () => (state.link === 'connected' ? state.lastSaved : '');
/** Why Start clip is grey, in the words of the thing to fix: the link to the PC, or OBS not answering yet. */
const clipBlockedWhy = () => (state.link !== 'connected' ? 'No connection to ' + (state.pc || 'the PC') : state.obsClosed ? 'OBS is closed' : 'Waiting for OBS');
/* What a clip started now would hold: the sound saved here, OBS's video, or nothing. Nothing of this is said before OBS's first status. */
const obsRolling = () => !!(state.status && state.status.recActive && !state.status.recPaused);
/** Connected, and OBS isn't recording (or is paused): a clip has no video. */
const noVideo = () => state.heard && state.link === 'connected' && !state.obsClosed && !obsRolling();
const obsPaused = () => !!(state.status && state.status.recActive && state.status.recPaused);
const clipEmpty = () => canClip() && noVideo() && !audio.keeping();
const canStartClip = () => canClip() && !clipEmpty();
/** Whether turning Listen on would get the sound saved here (it is off, or the browser holds it back until a click). */
const listenHelps = () => !!window.MediaRecorder && (!state.stream || !audio.ctx || audio.ctx.state !== 'running');
const emptyWords = () => "OBS isn't recording and " + (!listenHelps() ? "this browser isn't saving sound" : state.listening ? 'this browser has paused the sound' : 'Listen is off') + ', so a clip would be empty.';
const soundOnlyWords = () => (obsPaused() ? 'The recording is paused. A clip now is sound only until it goes on.' : "OBS isn't recording. A clip now is sound only, with no video.");
const runningSoundOnly = () => nextClipName() + ' · sound only, ' + (obsPaused() ? 'the recording is paused' : "OBS isn't recording");
/** Whether anything of the session from [from] on is kept: sound here, or OBS's video. */
function keptSince(from) {
	if (obsRolling() || audio.keeping()) return true;
	const r = sessionEntry();
	return !!r && ((!!audio.kept && audio.kept.file === r.file && audio.kept.ms > from + 500) || withOpen(r).obs.some((x) => x.toMs > from + 500));
}
let idleName = null; // {name, session}: the name OBS would have given, kept for this session's clips while OBS isn't recording
function localName() {
	const d = new Date();
	return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate()) + ' ' + pad2(d.getHours()) + '-' + pad2(d.getMinutes()) + '-' + pad2(d.getSeconds());
}
function nextClip() {
	const s = state.status || {};
	let name;
	if (s.recActive && s.file) name = s.file.replace(/\.[^.]*$/, '');
	else {
		if (!idleName || idleName.session !== (session && session.id)) idleName = { name: s.nextName || localName(), session: session && session.id };
		name = idleName.name;
	}
	let max = 0;
	for (const r of recordings) for (const c of r.clips) if (c.name === name) max = Math.max(max, c.number || 0);
	return { name, number: max + 1 };
}
/** The next clip as the screen names it: "Clip 7". The OBS file's name stays for exported files. */
const nextClipName = () => 'Clip ' + (state.clipName || nextClip()).number;

/** [at]: the session time it begins at, where that was settled before now (the finger going down). */
function startClip(at = heardMs()) {
	if (!canStartClip() || state.clipStart !== null) return;
	if (state.noteFor) skipNote(); /* the clip before, still waiting for its note, is let go */
	state.clipStart = Math.max(0, at);
	state.clipName = nextClip();
	/* noted, so the clip is saved even if the page is closed or the browser stops before it ends */
	store.set('runningClip', { file: session.id, startMs: Math.round(state.clipStart), name: state.clipName.name, number: state.clipName.number });
	state.lastSaved = '';
	render();
}
function runningClipMs() { return state.clipStart === null ? 0 : heardMs() - state.clipStart; }
let noteTimer = 0; // the note field after a clip stays a minute
function endClip(why = '', auto = false, now = heardMs()) {
	const start = state.clipStart;
	const r = sessionEntry();
	if (start === null || !r) return;
	const end = Math.max(start + 1000, now);
	const n = state.clipName || nextClip();
	state.clipStart = null;
	state.clipName = null;
	store.set('runningClip', null);
	const c = { id: newId(), startMs: Math.round(start), endMs: Math.round(end), note: '', createdAt: Date.now(), name: n.name, number: n.number, pc: state.pc || '' };
	r.clips.push(c);
	r.clips.sort((a, b) => a.startMs - b.startMs);
	state.lastSaved = shortName(c) + ' saved, ' + clipLength(c.endMs - c.startMs) + why;
	clearTimeout(noteTimer);
	if (!auto) {
		state.noteFor = { file: r.file, id: c.id, at: Date.now() };
		/* the note field goes after a minute; the line then says where the note can still be added */
		noteTimer = setTimeout(() => noteTimeUp(c.id), 60000);
	}
	saveRecordings();
}
/** A minute after the clip: the note field goes, unless the note sheet is open for it (then it waits for that). */
function noteTimeUp(id) {
	if (!state.noteFor || state.noteFor.id !== id) return;
	if (view.note && view.note.key === state.noteFor.file + ':' + id) { noteTimer = setTimeout(() => noteTimeUp(id), 10000); return; }
	const r = recordings.find((x) => x.file === state.noteFor.file), c = r && r.clips.find((x) => x.id === id);
	skipNote();
	if (c) state.lastSaved = shortName(c) + ' saved · add a note later in Recordings';
	render();
}
function skipNote() { state.noteFor = null; clearTimeout(noteTimer); }
function endClipIfRunning(why) { if (state.clipStart !== null) endClip(why, true); }
/** "Clip that": the last half minute (or as set) saved at once as a finished clip, for a moment already gone by. */
function clipLast() {
	if (!canClipLast()) return;
	/* a double tap would save the same moment twice */
	if (performance.now() - (clipLast.at || -1e9) < 1000) return;
	clipLast.at = performance.now();
	const now = heardMs();
	if (state.noteFor) skipNote();
	state.clipStart = Math.max(0, now - settings.clipLastSec * 1000);
	state.clipName = nextClip();
	endClip(' · the last ' + clipLength(now - state.clipStart), false, now);
	render();
}
const canClipLast = () => canClip() && state.clipStart === null && heardMs() >= 2000 && (!state.heard || keptSince(Math.max(0, heardMs() - settings.clipLastSec * 1000)));
/** Clip that's name: with the reason when it is off because there would be nothing to save. */
const clipLastName = () => 'Clip that, last ' + lastSecWords() + (!canClipLast() && clipEmpty() ? '. ' + emptyWords() : ': save the last ' + settings.clipLastSec + ' seconds now');
/* A clip left running by mistake: after the set minutes it buzzes and asks, and again each time after. */
const reminder = { next: 0, showing: 0 };
setInterval(() => {
	if (state.clipStart === null || !settings.remindMin) { reminder.next = 0; if (reminder.showing) { reminder.showing = 0; render(); } return; }
	if (!reminder.next) reminder.next = settings.remindMin;
	const mins = Math.floor(runningClipMs() / 60000);
	if (mins >= reminder.next) {
		reminder.showing = reminder.next;
		reminder.next += settings.remindMin;
		feedback.buzz([300, 120, 300]);
		applog.add('info', 'Reminder: a clip has run ' + mins + ' min');
		render();
	}
}, 1000);
function keepClipping() { reminder.showing = 0; render(); }
/** Cancel throws the running clip away, but Undo brings it back, still running from where it began. */
function cancelClip() {
	const kept = { running: store.get('runningClip'), start: state.clipStart, name: state.clipName };
	store.set('runningClip', null); state.clipStart = null; state.clipName = null; state.lastSaved = 'Clip cancelled. Nothing saved.';
	/* its number is kept for it while Undo can still bring it back */
	state.cancelledName = kept.name;
	setTimeout(() => { if (state.cancelledName === kept.name) state.cancelledName = null; }, 6000);
	/* the cancel is news for a moment, not a standing line */
	setTimeout(() => { if (state.lastSaved === 'Clip cancelled. Nothing saved.') { state.lastSaved = ''; render(); } }, 10000);
	offerUndo('Clip cancelled', () => {
		if (state.clipStart !== null) return;
		store.set('runningClip', kept.running); state.clipStart = kept.start; state.clipName = kept.name; state.lastSaved = null;
	}, null, 'cancel');
	render();
}

/* =============================================================== OBS recordings, and their sound as AAC */

/** The OBS recordings this browser was connected for, newest first: [{file, startedAt, durationMs, live,
 * endedAt: the last moment this browser saw it, after a pause later than its start and length say}] */
function obsRecordings(removedToo = false) {
	const found = new Map();
	const add = (o) => {
		const had = found.get(o.file);
		found.set(o.file, had ? Object.assign(had, { startedAt: Math.min(had.startedAt, o.startedAt), durationMs: Math.max(had.durationMs, o.durationMs), endedAt: Math.max(had.endedAt || 0, o.endedAt || 0) }) : o);
	};
	for (const r of recordings.map(withOpen)) {
		if (!r.session) { add({ file: r.file, startedAt: r.startedAt, durationMs: r.durationMs || 0 }); continue; }
		for (const x of r.obs) add({ file: x.file, startedAt: r.startedAt + x.fromMs - x.fileStartMs, durationMs: x.fileStartMs + x.toMs - x.fromMs, endedAt: r.startedAt + x.toMs });
	}
	const s = state.status || {};
	const connected = state.link === 'connected';
	if (connected && s.recActive && s.file) add({ file: s.file, startedAt: Date.now() - s.fileTimeMs, durationMs: s.fileTimeMs });
	const hidden = new Set(settings.hiddenObs || []);
	return [...found.values()].map((o) => Object.assign(o, { live: connected && !!s.recActive && o.file === s.file }))
		.filter((o) => removedToo || o.live || !hidden.has(o.file)).sort((a, b) => b.startedAt - a.startedAt);
}
/**
 * The whole OBS recording as a strip, each clip marked where it falls, so what's covered (and
 * what isn't) shows at a glance; a tap on a mark opens that clip. Times along the bottom.
 */
function obsTimeline(o, clips, what = 'recording') {
	const total = Math.max(1, o.durationMs, ...clips.map((c) => c.endMs));
	const pct = (ms) => Math.max(0, Math.min(100, (ms / total) * 100));
	const ownerOf = (c) => recordings.find((r) => r.clips.some((x) => x.id === c.id));
	const marks = clips.map((c) => {
		const r = ownerOf(c);
		const name = r ? clipName(r.clips.find((x) => x.id === c.id), r) : 'Clip';
		return h('button.tl-mark', {
			type: 'button', style: { left: pct(c.startMs) + '%', width: 'max(6px, ' + (pct(c.endMs) - pct(c.startMs)) + '%)' },
			'aria-label': name + ', at ' + clipLength(c.startMs) + ' into the ' + what + ', ' + clipLength(c.endMs - c.startMs) + ' long',
			title: name + ' · ' + clipLength(c.startMs),
			onclick: () => { if (!r) return; view.sheet = { clip: clipKey(r, c) }; view.sheetMode = 'clip'; render(); },
		});
	});
	const covered = clips.reduce((sum, c) => sum + (c.endMs - c.startMs), 0);
	return h('div.obs-timeline',
		h('div.row', h('h3.grow.tl-title', 'Clips in this ' + what), h('span.small', clipsText(clips.length) + ' · ' + clipLength(covered) + ' clipped')),
		h('div.tl-strip', { role: 'group', 'aria-label': 'Where the clips fall in the recording' }, marks),
		h('div.tl-scale', { 'aria-hidden': 'true' }, h('span', '0:00'), h('span', clipLength(total / 2)), h('span', clipLength(total))));
}

/** The clips (or their parts) inside one OBS recording, from every session that overlaps it, in its times. */
function obsClips(file) {
	return { file, clips: recordings.map(withOpen).flatMap((r) => forObsFile(r, file).clips).sort((a, b) => a.startMs - b.startMs) };
}

let aacSizes = {};
/** Whether [aacSizes] has been read: till then a copy isn't said to be missing. */
let aacLoaded = false;
idb.aacSizes().then((x) => {
	aacSizes = x;
	aacLoaded = true;
	render();
	/* how long the copies in the sessions are */
	copyLengths(recordings.flatMap((r) => swappedSpans(r.file))).then(() => { render(); pruneCopies(settings.keepDays); }).catch(() => {});
});
/** The sound this browser kept for each session: {file: {piece's id: [startMs, durMs]}}. */
let soundKept = {};
idb.soundSpans().then((x) => {
	for (const f of Object.keys(soundKept)) x[f] = Object.assign(x[f] || {}, soundKept[f]);
	soundKept = x;
	soundLoaded = true;
	render();
});
/** Whether [soundKept] has been read. */
let soundLoaded = false;
/** How long each copy read so far is, by file, in ms. */
const copyMs = {};
/**
 * Where session [file] has sound in this browser, in order, without reading anything: its own pieces, and OBS's copy
 * where that is the sound and still here (swap.js's plan, as playing uses it): [{startMs, durMs}].
 */
function soundRuns(file) {
	const segs = Object.values(soundKept[file] || {}).map(([startMs, durMs]) => ({ startMs, durMs }));
	const spans = swappedSpans(file).filter(swappedHere);
	if (!spans.length) return segs.sort((a, b) => a.startMs - b.startMs);
	/* a copy not read yet is taken to reach as far as its stretches */
	const lengths = {};
	for (const x of spans) lengths[x.file] = copyMs[x.file] || Number.MAX_SAFE_INTEGER;
	return SwapSound.plan(spans, lengths, segs, 0, Infinity).map((p) => ({ startMs: p.fromMs, durMs: p.toMs - p.fromMs }));
}
const soundMs = (file) => soundRuns(file).reduce((sum, x) => sum + x.durMs, 0);
const soundEnd = (file) => Math.max(0, ...soundRuns(file).map((x) => x.startMs + x.durMs));
/** Whether session [file] has sound of its own to speak of: here, or OBS's copy in it, which Sync brings back. */
const soundHeld = (file) => soundMs(file) > 0 || swappedSpans(file).length > 0;
const aacCopies = {};
/*
 * OBS's sound in the session itself: once a recording's sound is here, it takes the place of this browser's own in the parts
 * of a session OBS recorded. The copy is that part of the session from then on, so it is kept once and never re-encoded:
 * an entry of a session's obs[] then has swapped: true and alignMs (how much later the copy runs than its times say), or
 * swapFailed: true. What is under way, by session: {kind: 'after' | 'working' | 'room' | 'failed', pct, needMb}.
 */
const swapStates = {};
/** Tries again to put OBS's sound into session [file], after 'room' or 'failed'. */
function retrySwap(file) {
	delete swapStates[file];
	const r = recordings.find((x) => x.file === file);
	if (r) for (const x of r.obs || []) delete x.swapFailed;
	saveRecordings();
	render();
	setTimeout(swapPass, 0);
}
/*
 * Lining the copy up moves a clip's times in the recording by some milliseconds (core/Moved.kt). That is no change to the
 * clip: a sent list, a booth entry or a video made before doesn't look out of date for it. {clip id: [[cut was, cut is]]}
 */
const Moved = {
	MOST_MS: 500,
	cuts: store.get('movedCuts', {}),
	record(id, was, now) {
		const a = was.split(/[,-]/), b = now.split(/[,-]/);
		if (was === now || a.length !== b.length || !a.every((v, i) => Math.abs(v - b[i]) <= this.MOST_MS)) return;
		const had = (this.cuts[id] || []).map(([w, n]) => [w, n === was ? now : n]);
		this.cuts[id] = had.concat([[was, now]]).slice(-6);
		store.set('movedCuts', this.cuts);
	},
	/** Whether signatures [a] and [b] of clip [id] (with one of [titles]) stand for different cuts, beyond such a move. */
	differs(id, a, b, titles) {
		if (a === b) return false;
		return !(this.cuts[id] || []).some(([w, n]) => titles.some((t) => {
			const x = Queue.signature(w, t || ''), y = Queue.signature(n, t || '');
			return (x === a && y === b) || (x === b && y === a);
		}));
	},
};
/** [session] has new stretches: what was sent or asked for with the old times still counts. [change] makes the switch. */
function keepingSent(session, change) {
	const files = obsFiles(session);
	const look = () => files.map((f) => ({ f, clips: ClipLists.of(f), own: recordings.map(withOpen).flatMap((r) => forObsFile(r, f).clips) }));
	const was = look();
	if (!change()) return;
	let settingsChanged = false;
	look().forEach((now, i) => {
		const before = was[i], sent = sentList(now.f);
		for (const [list, old] of [[now.clips, before.clips], [now.own, before.own]]) for (const c of list) {
			const w = old.find((x) => x.id === c.id);
			if (!w) continue;
			Moved.record(c.id, Queue.cut(w), Queue.cut(c));
			if (Math.abs(w.startMs - c.startMs) > Moved.MOST_MS || Math.abs(w.endMs - c.endMs) > Moved.MOST_MS) continue;
			if (sent && sent.sigs && sent.sigs[c.id] === ClipLists.signature(w)) { sent.sigs[c.id] = ClipLists.signature(c); settingsChanged = true; }
			if (booth.sent.get(now.f + ':' + c.id) === boothSig(w)) booth.sent.set(now.f + ':' + c.id, boothSig(c));
		}
		if (sentClipLists.get(now.f) === JSON.stringify(ClipLists.signatures(before.clips))) sentClipLists.set(now.f, JSON.stringify(ClipLists.signatures(now.clips)));
	});
	if (settingsChanged) saveSettings();
}

/* ---------- the worker that puts OBS's sound into a session, once it has ended and the copy is here ---------- */
/** Said where a session's sound is only the copy, and the browser has thrown that away. */
const ON_PC = 'This sound is on the PC. Sync the recording to hear it here again.';
/** Whether [fromMs]..[toMs] of session [file] is the sound of a copy that isn't here any more. */
async function soundOnPc(file, fromMs, toMs) {
	for (const x of swappedSpans(file)) if (x.fromMs < toMs && x.toMs > fromMs && !(await aacTables(x.file))) return true;
	return false;
}
const TAB = newId();
/** What other tabs are doing, by key, as {tab, at}: a note older than 30 s is of a tab that has gone. */
const othersHave = (key) => { const n = store.get(key, null); return !!n && n.tab !== TAB && Date.now() - n.at < 30000; };
/** The tab holding a live session says so, so no other tab takes it for ended. */
const sayLive = () => { if (session) store.set('live.' + session.id, { tab: TAB, at: Date.now() }); };
let swapping = false, swapAgain = false;
/** One at a time, here and across tabs. */
async function swapPass() {
	if (swapping) { swapAgain = true; return; }
	swapping = true;
	try {
		if (navigator.locks) await navigator.locks.request('obsdirector-swap', { ifAvailable: true }, (lock) => (lock ? swapAll() : null));
		else if (!othersHave('swapping')) await swapAll();
	} catch (e) {
		applog.add('W', 'Putting OBS’s sound into a session failed: ' + (e && e.message));
	} finally {
		swapping = false;
		if (swapAgain) { swapAgain = false; setTimeout(swapPass, 0); }
	}
}
/** Whether someone listens to a recording as it runs. */
function listeningLive() { return state.listening && state.link === 'connected' && !!(state.status && state.status.recActive); }
/** Whether working now would disturb: someone listens to a live recording, or has a session's sound in hand. */
const swapWaits = (file) => listeningLive()
	|| !!view.edit || !!document.querySelector('dialog.studio') || (!!player.key && player.file === file);
function saySwap(file, s) {
	const had = swapStates[file];
	if (JSON.stringify(had) === JSON.stringify(s)) return;
	if (s) swapStates[file] = s; else delete swapStates[file];
	render();
}
async function swapAll() {
	const copies = await idb.aacSizes();
	for (const file of recordings.filter((r) => r.session && (r.obs || []).length).map((r) => r.file)) {
		const r = recordings.find((x) => x.file === file);
		if (!r || (swapStates[file] && swapStates[file].kind === 'room')) continue;
		if (!r.obs.some((x) => copies[x.file] !== undefined)) { saySwap(file, null); continue; }
		await dropCovered(r);
		const segs = await idb.forFile(file), here = {};
		for (const f of new Set(r.obs.map((x) => x.file))) here[f] = await idb.aacGet(f);
		/* what has a copy here and this browser's own sound to be lined up with */
		const todo = r.obs.filter((x) => !x.swapped && here[x.file] && segs.some((s) => s.startMs < x.toMs && s.startMs + (s.durMs || 30000) > x.fromMs));
		const fresh = todo.filter((x) => !x.swapFailed);
		if (!fresh.length) { saySwap(file, todo.length ? { kind: 'failed' } : null); continue; }
		if (r.live || (session && session.id === file) || othersHave('live.' + file)) { saySwap(file, { kind: 'after' }); continue; }
		/* one go for the whole session: a recording of it on its way is waited for */
		if (r.obs.some((x) => state.aacJobs[x.file]) || swapWaits(file)) continue;
		try { await swapOne(r, fresh, segs, here); } catch (e) {
			applog.add('W', 'Putting OBS’s sound into ' + entryName(r) + ' failed: ' + (e && e.message));
			swapFailedOn(file, fresh);
		}
	}
}
/** The session stays as it was; the stretches say they failed, and are tried again only when asked. */
function swapFailedOn(file, spans) {
	const r = recordings.find((x) => x.file === file), at = new Set(spans.map((x) => x.file + '|' + x.fromMs));
	if (!r) return saySwap(file, null);
	for (const x of r.obs) if (!x.swapped && at.has(x.file + '|' + x.fromMs)) x.swapFailed = true;
	saveRecordings();
	saySwap(file, { kind: 'failed' });
}
/** sessions looked at with nothing left to take away */
const dropped = new Set();
/** Takes away this browser's own pieces that lie wholly where a copy (still here) is the sound. */
async function dropCovered(r) {
	const spans = r.obs.filter((x) => x.swapped), key = r.file + JSON.stringify(spans);
	if (!spans.length || dropped.has(key)) return;
	const lengths = await copyLengths(spans), gone = SwapSound.removable(spans, lengths, await idb.forFile(r.file));
	const all = spans.every((x) => lengths[x.file]);
	if (!gone.length) { if (all) dropped.add(key); return; }
	/* only once the list naming the copy is on storage */
	const stored = store.get('recordings', []).find((x) => x.file === r.file);
	if (!stored || !spans.every((x) => (stored.obs || []).some((y) => y.swapped && y.file === x.file && y.fromMs === x.fromMs))) return;
	await idb.removePieces(gone.map((s) => s.id));
	await Wave.forget(r.file);
	soundSizes.clear();
}
const LINE_RATE = 48000;
/** This browser's own sound and a copy's, mono at 48 kHz, for matching one with the other. */
function listening(segs) {
	const ctx = new OfflineAudioContext(1, 1, LINE_RATE), kept = new Map();
	const piece = async (s) => {
		if (!kept.has(s.id)) {
			if (kept.size >= 4) kept.delete(kept.keys().next().value);
			kept.set(s.id, decodePiece(ctx, s).catch(() => null));
		}
		return kept.get(s.id);
	};
	const put = (out, buffer, at) => {
		for (let ch = 0; ch < buffer.numberOfChannels; ch++) {
			const d = buffer.getChannelData(ch), n = buffer.numberOfChannels;
			for (let i = Math.max(0, -at), end = Math.min(d.length, out.length - at); i < end; i++) out[at + i] = ch ? out[at + i] + d[i] / n : d[i] / n;
		}
	};
	return {
		/* a hole of more than a quarter second in this browser's own */
		gapped(a, b) {
			let at = a;
			for (const s of segs) if (s.startMs <= at + 250) at = Math.max(at, s.startMs + (s.durMs || 0));
			return at < b - 250;
		},
		async own(from, length) {
			const out = new Float32Array(Math.round(length * LINE_RATE / 1000));
			for (const s of segs) {
				if (s.startMs >= from + length || s.startMs + (s.durMs || 30000) <= from) continue;
				const buffer = await piece(s);
				if (buffer) put(out, buffer, Math.round((s.startMs - from) * LINE_RATE / 1000));
			}
			return out;
		},
		async copy(file, from, length) {
			const out = new Float32Array(Math.round(length * LINE_RATE / 1000));
			const c = await copyRange(ctx, file, from, from + length);
			if (c) put(out, c.buffer, Math.round((c.startMs - from) * LINE_RATE / 1000));
			return out;
		},
	};
}
/** Lines up [fresh] stretches of [r], checks the result, and only then switches to it. */
async function swapOne(r, fresh, segs, copies) {
	const file = r.file, before = JSON.stringify(r.obs), spans = JSON.parse(before), sound = listening(segs), lengths = await copyLengths(spans);
	const progress = (pct) => { store.set('swapping', { tab: TAB, at: Date.now() }); saySwap(file, { kind: 'working', pct: Math.round(pct) }); };
	const wanted = spans.map((x, i) => i).filter((i) => fresh.some((x) => x.file === spans[i].file && x.fromMs === spans[i].fromMs));
	if (wanted.some((i) => copies[spans[i].file].matchesLive === false)) return swapFailedOn(file, wanted.map((i) => spans[i]).filter((x) => copies[x.file].matchesLive === false));
	progress(0);
	const lined = new Map(), short = [], failed = [];
	for (const [n, i] of wanted.entries()) {
		const x = spans[i], shift = x.fileStartMs - x.fromMs;
		if (!lengths[x.file]) { failed.push(x); continue; }
		const a = Math.max(x.fromMs, -shift), b = Math.min(x.toMs, lengths[x.file] - shift);
		if (b <= a) continue;
		const got = await SwapSound.lineUp(a, b, {
			gapped: sound.gapped,
			measure: async (from, length, margin) => {
				const found = await SwapSound.find(await sound.own(from, length), await sound.copy(x.file, from + shift - margin, length + 2 * margin), LINE_RATE, margin);
				progress(Math.min(89, 90 * (n + (from - a) / (b - a)) / wanted.length));
				return found && found.alignMs;
			},
			quietest: async (ms) => {
				const e = SwapSound.envelope(await sound.own(ms - 1000, 2000), LINE_RATE / 1000);
				return ms - 1000 + e.indexOf(Math.min(...e));
			},
		});
		if (got.stretches) {
			/* what the copy doesn't reach stays the stretch's own */
			got.stretches[0].fromMs = x.fromMs;
			got.stretches[got.stretches.length - 1].toMs = x.toMs;
			lined.set(i, got.stretches);
		} else if (got.tooShort) short.push(i); else failed.push(x);
	}
	if (failed.length) return swapFailedOn(file, failed);
	/* a few seconds can't be measured: they take the offset of the same file next to them */
	for (const i of short) {
		const x = spans[i];
		const near = spans.map((y, j) => j).filter((j) => spans[j].file === x.file && (lined.has(j) || spans[j].swapped)).sort((a, b) => Math.abs(a - i) - Math.abs(b - i))[0];
		if (near === undefined) continue;
		const offset = lined.has(near) ? lined.get(near)[near < i ? lined.get(near).length - 1 : 0].alignMs : spans[near].alignMs || 0;
		lined.set(i, [{ fromMs: x.fromMs, toMs: x.toMs, alignMs: offset }]);
	}
	if (!lined.size) return saySwap(file, null);
	const next = SwapSound.apply(spans, lined);
	/* at three places of each new stretch, what will be heard is what this browser heard */
	for (const [i, parts] of lined) {
		for (const p of parts) {
			const x = Object.assign({}, spans[i], { fromMs: p.fromMs, toMs: p.toMs, fileStartMs: spans[i].fileStartMs + p.fromMs - spans[i].fromMs, alignMs: p.alignMs });
			const held = SwapSound.covered(x, lengths[x.file]);
			if (!held) continue;
			const length = Math.min(4000, held[1] - held[0]);
			for (const at of [held[0], (held[0] + held[1] - length) / 2, held[1] - length]) {
				if (length < 1000 || sound.gapped(at, at + length)) continue;
				const own = await sound.own(at, length);
				if (!SwapSound.audible(own, LINE_RATE)) continue;
				const copy = await sound.copy(x.file, at + SwapSound.shiftOf(x) - 100, length + 200);
				const found = SwapSound.audible(copy, LINE_RATE) && await SwapSound.find(own, copy, LINE_RATE, 100);
				if (!found || Math.abs(found.alignMs) > 10) return swapFailedOn(file, [spans[i]]);
				progress(95);
			}
		}
	}
	/* not under the feet of someone working in it: the next look does it */
	if (swapWaits(file)) return saySwap(file, null);
	const now = recordings.find((x) => x.file === file);
	if (!now || now.live || JSON.stringify(now.obs) !== before) return saySwap(file, null);
	let stored = false;
	keepingSent(now, () => {
		now.obs = next;
		saveRecordings();
		const kept = store.get('recordings', []).find((x) => x.file === file);
		stored = !!kept && JSON.stringify(kept.obs) === JSON.stringify(next);
		/* no room to write it down: the session stays as it was */
		if (!stored) now.obs = spans;
		return stored;
	});
	if (!stored) return saySwap(file, { kind: 'room', needMb: 1 });
	recordingChanges++;
	await Wave.forget(file);
	soundSizes.clear();
	await dropCovered(now);
	saySwap(file, null);
}
setInterval(() => { sayLive(); swapPass(); }, 3000);
/** Asks the PC to take a finished recording's sound out as AAC (.m4a), then copies it into this browser. */
async function saveAac(file) {
	if (state.aacJobs[file]) return;
	syncFailed.delete(file);
	state.aacJobs[file] = { stage: 'converting', percent: 0 };
	render();
	const res = await command('recording.aac', { file });
	if (!res.ok) return failAac(file, res.error || 'error');
	if (res.data && res.data.state === 'ready') downloadAac(file, res.data);
}
/** Saves a just-stopped recording's sound without being asked: OBS takes a moment to finish the
 * file, so it waits a little, and tries again while the PC says it is still recording. */
const autoSaving = new Set();
async function autoSaveAac(file) {
	/* two triggers at once (OBS stopping, connecting again, an Undo) ask the PC once */
	if (autoSaving.has(file)) return;
	autoSaving.add(file);
	try { await autoSaveOnce(file); } finally { autoSaving.delete(file); }
}
async function autoSaveOnce(file) {
	await new Promise((r) => setTimeout(r, 2000));
	for (let attempt = 0; attempt < 5; attempt++) {
		if (state.aacJobs[file] || aacSizes[file] !== undefined || state.link !== 'connected') return;
		const res = await command('recording.aac', { file });
		if (res.ok) {
			state.aacJobs[file] = { stage: 'converting', percent: 0 };
			render();
			if (res.data && res.data.state === 'ready') downloadAac(file, res.data);
			return;
		}
		if (res.error !== 'still_recording' && res.error !== 'busy') { state.aacJobs[file] = { stage: 'converting', percent: 0 }; return failAac(file, res.error || 'error'); }
		await new Promise((r) => setTimeout(r, 3000 * (attempt + 1)));
	}
}
/*
 * "Sync when it stops", as in the app: a recording marked here has its sound copied into this
 * browser as soon as OBS stops it. With Auto-save on, every recording is marked unless you turn
 * it off for that one. A mark stays until the sound is here, so a recording that stopped while
 * this browser was away is saved when it connects again.
 */
const syncFailed = new Set();
/** Of those, the ones whose recording the PC no longer has. */
const syncGone = new Set();
function syncWanted(file) {
	const w = settings.syncWant || {};
	return Object.prototype.hasOwnProperty.call(w, file) ? !!w[file] : !!settings.autoSaveAac;
}
function wantSync(file, on) {
	settings.syncWant = Object.assign({}, settings.syncWant, { [file]: !!on });
	saveSettings();
	const s = state.status || {};
	const live = state.link === 'connected' && s.recActive && s.file === file;
	if (!on && state.aacJobs[file]) cancelAac(file);
	if (on) { syncFailed.delete(file); syncGone.delete(file); if (!live && aacSizes[file] === undefined) saveAac(file); }
	render();
}
/** Saves the marked recordings that aren't here yet: after OBS stops, and after connecting again. */
function syncPending() {
	if (state.link !== 'connected') return;
	const s = state.status || {};
	for (const [file, on] of Object.entries(settings.syncWant || {})) {
		if (!on || (s.recActive && s.file === file) || aacSizes[file] !== undefined || state.aacJobs[file] || syncFailed.has(file)) continue;
		autoSaveAac(file);
	}
}
function cancelAac(file) {
	const j = state.aacJobs[file];
	if (!j) return;
	if (aacCopies[file]) aacCopies[file].abort();
	if (j.stage === 'converting') command('recording.aac.cancel', { file });
	delete state.aacJobs[file];
	render();
}
function failAac(file, error) {
	delete state.aacJobs[file];
	if (error !== 'cancelled') syncFailed.add(file);
	if (error === 'unknown_recording' || error === 'recording_missing') syncGone.add(file);
	render();
	if (error === 'cancelled') return;
	toast({
		still_recording: 'OBS is still making that recording. Save it once it stops.',
		aac_unavailable: 'The PC can’t make AAC files: OBS’s FFmpeg isn’t the version the plugin expects. Update OBS and the plugin.',
		unknown_recording: 'The PC can\u2019t find that recording. It may have been moved or renamed, or the OBS Director plugin on the PC needs updating.',
		recording_missing: 'That recording isn’t on the PC any more.',
		no_audio: 'That recording has no sound to save.',
		busy: 'The PC is making another AAC file. Try again once it’s done.',
		unknown_command: 'Update the OBS Director plugin on the PC to save AAC files.',
		not_connected: 'Not connected to the PC.',
		timeout: 'Not connected to the PC.',
	}[error] || 'The PC couldn’t make the AAC file (' + error + ').');
}
async function downloadAac(file, d) {
	state.aacJobs[file] = { stage: 'copying', percent: 0 };
	render();
	const ctl = new AbortController();
	aacCopies[file] = ctl;
	try {
		const r = await fetch('/aac/' + encodeURIComponent(d.token), { signal: ctl.signal, cache: 'no-store' });
		if (!r.ok || !r.body) throw new Error('status ' + r.status);
		const total = Number(r.headers.get('content-length')) || d.bytes || 0;
		const reader = r.body.getReader();
		const parts = [];
		let got = 0, shown = -1;
		for (;;) {
			const { done, value } = await reader.read();
			if (done) break;
			parts.push(value);
			got += value.length;
			const pct = total ? Math.floor(got * 100 / total) : 0;
			if (pct !== shown) { shown = pct; if (state.aacJobs[file]) state.aacJobs[file].percent = pct; render(); }
		}
		if (total && got !== total) throw new Error('incomplete');
		const blob = new Blob(parts, { type: 'audio/mp4' });
		if (!(await idb.aacPut({ file, blob, at: Date.now(), matchesLive: d.trackMatchesLive }))) throw new Error('storage');
		aacSizes[file] = blob.size;
		delete state.aacJobs[file];
		if (settings.syncWant && file in settings.syncWant) { delete settings.syncWant[file]; saveSettings(); } // done: the mark isn't needed
		toast(fileBase(file) + '.m4a saved in this browser');
		syncPending(); // another of the session's recordings may be waiting its turn
		setTimeout(swapPass, 0);
	} catch (e) {
		const cancelled = !state.aacJobs[file];
		delete state.aacJobs[file];
		if (!cancelled) syncFailed.add(file);
		if (!cancelled) toast(String(e && e.message) === 'storage' ? 'This browser has no room for the AAC file.' : 'Copying the AAC file from the PC stopped. Try again.');
	}
	delete aacCopies[file];
	render();
}

/* the clip lists, saved next to the recording on the PC: .edl, .csv and, for a PC from 0.34, .xml and .fcpxml */
const sentClipLists = new Map();
const tooLargeLists = new Map();
const sendingLists = new Set();
/** recording -> {sigs, words}: why the list as it is now didn't go */
const failedLists = new Map();
let clipListTimer = 0;
function scheduleClipLists() {
	clearTimeout(clipListTimer);
	clipListTimer = setTimeout(writeClipLists, 1500);
}
const NOT_CONTROLLER_CLIP_LIST = 'Only the device that controls OBS can send the clip list.';
const listPicture = (file) => booth.pictures[file] || null;
const listData = (file, clips) => clipListData(file, clips, ClipLists.length(file), listPicture(file), booth.trueLength.get(file) || 0);
/* the browser's channel to the PC takes one message of 64 KB at most */
const WS_MOST = 64000;
const cmdBytes = (args) => new TextEncoder().encode(JSON.stringify({ type: 'cmd', id: 999999999, cmd: 'clips.write', args })).length;
/** The files beside the recording from [view], in one message, or one each when together they are too big for one. */
async function writeFiles(file, view) {
	const data = listData(file, view);
	const files = { edl: Exporter.edl(data), csv: Exporter.csv(data) };
	if (state.clipFiles.includes('xml')) files.xml = Exporter.xml(data, Exporter.URL_TOKEN);
	if (state.clipFiles.includes('fcpxml')) files.fcpxml = Exporter.fcpxml(data, Exporter.URL_TOKEN);
	const together = { file, ...files };
	const messages = cmdBytes(together) <= WS_MOST ? [together] : Object.entries(files).map(([k, text]) => ({ file, [k]: text }));
	if (messages.some((m) => cmdBytes(m) > WS_MOST)) return { ok: false, error: 'too_large' };
	let res = { ok: true };
	for (const m of messages) { res = await command('clips.write', m); if (!res.ok) break; }
	if (res.ok) store.set('listsWritten', { ...store.get('listsWritten', {}), [file]: view.length > 0 });
	return res;
}
/* a recording's files have one writer at a time, so the newest content is written last */
const fileTurns = new Map();
function inTurn(file, fn) {
	const p = (fileTurns.get(file) || Promise.resolve()).then(fn);
	fileTurns.set(file, p.catch(() => {}));
	return p;
}
/** Whether a list with clips in it was last written beside [file] (by this browser): only then is an empty one needed. */
const hadList = (file) => { const w = store.get('listsWritten', {}); return file in w ? w[file] : (sentList(file) || {}).clips > 0; };
async function writeClipList(file, clips) {
	/* the recording's frame rate, if it isn't known yet: the files count their times in it */
	if (booth.available && !listPicture(file)) { const got = await command('list.get', { file }); if (got.ok && got.data) putBoothList(got.data); }
	/* with a booth list on the PC: this browser's clips go onto it, and the files beside the recording are the official list */
	const sync = await boothSync(file, clips);
	/* this PC keeps a booth list and it can't be got: this browser's clips alone would take others' out of the files */
	if (sync && sync.error) return { ok: false, error: sync.error, unsent: true };
	const official = sync && sync.list;
	const view = official ? officialView(official) : clips;
	if (official) booth.written.set(file, officialSig(file, view));
	const res = await writeFiles(file, view);
	if (!res.ok) booth.written.delete(file);
	if (res.ok) {
		let changed = false;
		for (const r of recordings) if (obsFiles(withOpen(r)).includes(file) && r.savedOnPc !== state.pc) { r.savedOnPc = state.pc; changed = true; }
		if (changed) keepRecordings();
	}
	return res;
}
/** One recording's list to the PC. It counts as sent only once the PC has answered that it has it. */
async function sendList(file, byHand) {
	/* nothing to say about a recording that never had a list */
	if (!ClipLists.of(file).length && !sentList(file) && !hadList(file)) return;
	/* a tap is never silent */
	if (sendingLists.has(file)) { if (byHand) toast('The clip list is on its way.'); return; }
	sendingLists.add(file);
	render();
	let sig = null;
	try { await inTurn(file, async () => {
		const clips = ClipLists.of(file);
		sig = JSON.stringify(ClipLists.signatures(clips));
		sentClipLists.set(file, sig);
		const submit = () => command('list.submit', { file, clips: clips.map(boothClipJson) });
		let res = state.canSendClipList ? await writeClipList(file, clips) : await submit();
		/* the PC takes this browser for its controller after all */
		if (!res.ok && res.error === 'use_sync') res = await writeClipList(file, clips);
		const error = res.ok ? null : res.error || 'failed';
		/* lost on the way: tried again on the next change or reconnect */
		if (res.unsent || error === 'not_connected' || error === 'timeout' || error === 'disconnected') sentClipLists.delete(file);
		if (error === 'too_large') tooLargeLists.set(file, sig);
		if (!error) {
			tooLargeLists.delete(file);
			failedLists.delete(file);
			markSent(file, clips);
			if (byHand) toast(state.canSendClipList ? 'Clip list saved beside the recording on ' + (state.pc || 'the PC') + '.' : 'On the booth, under your name.');
		} else {
			const words = ClipLists.why(error, state.canSendClipList);
			failedLists.set(file, { sig, words });
			if (byHand) toast(words);
		}
	}); } finally {
		sendingLists.delete(file);
		/* changed while it was going: the automatic way sends it again */
		if (sig !== null && sig !== JSON.stringify(ClipLists.signatures(ClipLists.of(file)))) scheduleClipLists();
		render();
	}
}
/* only the PC's chosen controller sends, and only when Settings say Automatically, so
 * browsers and phones don't overwrite each other's lists */
async function writeClipLists() {
	suggestChanged();
	if (!settings.pcClipLists || !state.canSendClipList || state.link !== 'connected') return;
	const all = recordings.map(withOpen);
	for (const file of new Set(all.flatMap(obsFiles))) {
		const clips = ClipLists.of(file, all);
		/* a sent recording whose clips are all gone: the PC's old list is replaced by an empty one */
		if (!clips.length && !hadList(file)) continue;
		const sig = JSON.stringify(ClipLists.signatures(clips));
		if (sentClipLists.get(file) === sig || tooLargeLists.get(file) === sig) continue;
		await sendList(file, false);
	}
}
/** Send or Update on a clip list: the controller saves it beside the recording; a listener sends theirs to the booth. */
function sendClipList(file) {
	if (state.link !== 'connected') return toast('Connect to the PC first.');
	return sendList(file, true);
}
/** Send on a session's one line: every list that needs it, one after another, then one word about them all. */
async function sendClipLists(files) {
	if (state.link !== 'connected') return toast('Connect to the PC first.');
	const due = files.filter((f) => ['new', 'changed', 'failed'].includes(listStateFor(f).kind));
	for (const file of due) await sendList(file, false);
	/* one the automatic way had already taken up is waited for too */
	await Promise.all(due.map((f) => fileTurns.get(f)));
	const failed = due.map((f) => failedLists.get(f)).find(Boolean);
	toast(failed ? failed.words : state.canSendClipList ? 'Clip lists saved beside the recordings on ' + (state.pc || 'the PC') + '.' : 'On the booth, under your name.');
}
const sentList = (file) => (settings.sentLists || {})[file] || null;
function markSent(file, clips) {
	settings.sentLists = { ...(settings.sentLists || {}), [file]: { at: Date.now(), clips: clips.length, ids: clips.map((c) => c.id), sigs: ClipLists.signatures(clips) } };
	saveSettings();
}
/** Each recording's list as it is, worked out once per change (for showing; a send works from the clips themselves). */
const shownLists = { key: '', files: new Map() };
function listShown(file) {
	const o = session && session.open, key = recordingChanges + (o ? '|' + o.file + '|' + o.fromMs + '|' + o.toMs : '');
	if (key !== shownLists.key) { shownLists.key = key; shownLists.files.clear(); }
	if (!shownLists.files.has(file)) shownLists.files.set(file, ClipLists.signatures(ClipLists.of(file)));
	return shownLists.files.get(file);
}
/** Where [file]'s list stands now. */
function listStateFor(file) {
	const now = listShown(file), sent = sentList(file), failed = failedLists.get(file);
	const at = sent ? new Date(sent.at) : null;
	return clipListState({ now, connected: state.link === 'connected', controller: state.canSendClipList, hasController: state.hasController, canSend: state.canSendLists,
		sentAt: at ? pad2(at.getHours()) + ':' + pad2(at.getMinutes()) : null, sigs: sent ? sent.sigs : {}, ids: sent ? sent.ids : [],
		sending: sendingLists.has(file), failed: failed && failed.sig === JSON.stringify(now) ? failed.words : null });
}

/* =============================================================== the booth list and videos */

/*
 * The booth's side of clipping with several devices, as in the app (core/Booth.kt): each OBS
 * recording's official clip list, kept on the PC; suggestions to it; and the real videos Clip
 * Cutter makes on the PC. Only the controller adds to the list directly or accepts others' clips;
 * the others suggest. Plugins before 0.18 know none of this, and the page works as before.
 */
const booth = {
	/** the PC's plugin has the booth list and Clip Cutter */
	available: false,
	/** recording file -> its booth list, as far as this browser has seen it */
	lists: {},
	jobs: [],
	/** requests waiting for the controller's yes or no */
	requests: [],
	/** others' requests for a video wait for the controller (on by default) */
	approval: true,
	/** what was last offered of each clip, so only changes go again */
	sent: new Map(),
	/** the official list last saved beside each recording, so a change to it is saved again */
	written: new Map(),
	asked: new Set(),
	/** the PC app: {running, paused, waitsFor}, or null when it hasn't said */
	app: null,
	/** this PC never makes the same video twice, and can change when one starts (0.34) */
	once: false,
	/** the PC's list of videos has come on this connection */
	listed: false,
	/** recording -> its picture {w, h, fps}, kept */
	pictures: store.get('pictures', {}),
	/** recording -> how long it really is, as the PC measured it */
	trueLength: new Map(),
	/** every recording the PC knows of ({file, startedAt, durationMs, endedAt}), kept so the date boxes don't move while it is away */
	times: store.get('recordingTimes', []),
	/** 'file|clip' -> this browser's mark for a video asked for and not answered yet */
	pending: new Map(),
};
function boothWelcome(m) {
	reaskTried.clear();
	booth.app = null; booth.listed = false; booth.pending.clear();
	booth.once = m.videoOnce === true;
	state.clipFiles = Array.isArray(m.clipFiles) ? m.clipFiles : ['edl', 'csv'];
	loadLengths();
	booth.available = m.cutter === true;
	booth.approval = m.videoApproval !== false;
	booth.sent.clear(); booth.written.clear(); booth.asked.clear();
	if (booth.available) loadVideos();
}
/** The PC's list of videos, and the requests waiting. */
async function loadVideos(wait) {
	const res = await command('video.list', {}, wait);
	if (!res.ok || !res.data) return res;
	if (Array.isArray(res.data.jobs)) booth.jobs = res.data.jobs;
	if (Array.isArray(res.data.requests)) booth.requests = res.data.requests;
	if (typeof res.data.approval === 'boolean') booth.approval = res.data.approval;
	booth.app = res.data.app || booth.app;
	booth.listed = true;
	followWishes();
	learnFailures();
	render();
	return res;
}
async function loadLengths(wait) {
	const res = await command('recordings.list', {}, wait);
	if (!res.ok || !res.data || !Array.isArray(res.data.recordings)) return res;
	for (const x of res.data.recordings) if (x.durationMs > 0) booth.trueLength.set(x.file, x.durationMs);
	const times = res.data.recordings.filter((x) => x.startedAt > 0).map((x) => ({ file: x.file, startedAt: x.startedAt, durationMs: x.durationMs || 0, endedAt: x.endedAt || 0 }));
	if (JSON.stringify(times) !== JSON.stringify(booth.times)) {
		booth.times = times;
		store.set('recordingTimes', times);
		render();
	}
	return res;
}
/** list.changed, video.requests, video.jobs, video.ready, video.settings */
function boothEvent(name, d) {
	if (name === 'list.changed') {
		putBoothList(d);
		writeOfficial(d.file);
	} else if (name === 'video.requests') {
		const before = new Set(booth.requests.map((q) => q.rid));
		booth.requests = Array.isArray(d.requests) ? d.requests : [];
		/* the controller hears of each new one */
		if (state.canSendClipList) for (const q of booth.requests.filter((x) => !before.has(x.rid))) {
			const what = (q.by || 'Someone') + ' asks for a video';
			toast(what + ': ' + boothName(q.clip) + '. Approve it in Recordings.');
			notify(what, boothName(q.clip) + '. Approve it in Recordings.');
		}
	} else if (name === 'video.jobs') {
		booth.jobs = Array.isArray(d.jobs) ? d.jobs : booth.jobs;
		booth.app = d.app || booth.app;
		followWishes();
		learnFailures();
	} else if (name === 'video.settings') {
		if (typeof d.approval === 'boolean') booth.approval = d.approval;
	} else if (name === 'video.ready') {
		booth.jobs = booth.jobs.filter((j) => j.id !== d.id).concat([d]);
		followWishes();
		if (!d.kind) forgetFailure(d.id);
		/* the one who asked hears of it, and the controller who looks after the videos */
		if (d.by === settings.deviceName || state.canSendClipList) {
			const what = 'Video ready: ' + jobName(d), lacks = d.kind ? null : lackSentence(d), more = lacks ? ' ' + lacks : '';
			toast(what + ' · on ' + (state.pc || 'the PC') + (more ? '.' + more : ''));
			notify(what, 'Saved on ' + (state.pc || 'the PC') + ' in Videos › OBS Director.' + more);
		}
	} else return false;
	render();
	return true;
}
/* ---------- "Video didn't work": said once, to the one who asked and the controller, as "Video ready" is ---------- */
const videoFailed = (j) => !j.kind && (j.state === 'failed' || j.state === 'missing');
/** News: not a made video that was deleted or moved since (reason "video"), which the clip itself says. */
const failNews = (j) => videoFailed(j) && !(j.state === 'missing' && j.reason === 'video');
/** job id -> what the message now showing says of it: {job, name, line} */
const failNotes = new Map();
let failNotice = null;
/** A job seen in another state: it is forgotten, so failing again is news, and its old message goes. */
function forgetFailure(id) {
	const told = store.get('failedTold', null);
	if (told && told.includes(id)) store.set('failedTold', told.filter((x) => x !== id));
	if (failNotes.delete(id)) showFailures(false);
}
/** A video's clip in a message. The PC numbers only the clips on the booth list: else this browser's own number, never "Clip 0". */
function jobName(j) {
	const n = j.n || (recordings.flatMap((r) => r.clips).find((c) => c.id === j.clipId) || {}).number;
	return j.title || (n ? 'Clip ' + n : 'A clip');
}
/** After each full list of jobs (on connecting and on every change), so what failed while away is told on reconnecting. */
async function learnFailures() {
	const jobs = booth.jobs, before = store.get('failedTold', null);
	const told = new Set(before || []);
	for (const j of jobs) if (!failNews(j)) told.delete(j.id);
	/* a message goes when its job is no longer failed, has left the list, or the clip has been asked for again */
	let gone = false;
	for (const id of [...failNotes.keys()]) {
		const j = jobs.find((x) => x.id === id);
		if (!j || !failNews(j) || jobs.some((x) => !x.kind && x.file === j.file && x.clipId === j.clipId && x.created > j.created)) { failNotes.delete(id); gone = true; }
	}
	const fresh = jobs.filter((j) => failNews(j) && !told.has(j.id));
	for (const j of fresh) told.add(j.id);
	store.set('failedTold', [...told].slice(-500));
	if (gone) showFailures(false);
	/* the very first time, what is in the list already is old news */
	const mine = before === null ? [] : fresh.filter((j) => j.by === settings.deviceName || state.canSendClipList);
	if (!mine.length) return;
	const notes = await Promise.all(mine.map(async (j) => ({ job: j, name: jobName(j), line: failure(j.error || '', j.errorCode || '', j.state === 'missing', await clipStartIn(j)).line })));
	/* it may have moved on while its start was asked for */
	for (const n of notes) if (booth.jobs.some((x) => x.id === n.job.id && failNews(x))) failNotes.set(n.job.id, n);
	showFailures(true);
}
/** Where a job's clip begins in the recording, for the advice to look there. */
async function clipStartIn(j) {
	const mine = ClipLists.of(j.file).find((c) => c.id === j.clipId);
	if (mine) return mine.startMs;
	if (!(booth.lists[j.file] || []).some((b) => b.id === j.clipId)) { const res = await command('list.get', { file: j.file }); if (res.ok) putBoothList(res.data); }
	const on = (booth.lists[j.file] || []).find((b) => b.id === j.clipId);
	return on ? on.from : 0;
}
function failMessage() {
	const notes = [...failNotes.values()];
	if (!notes.length) return null;
	return notes.length === 1 ? { title: (notes[0].job.errorCode === 'nothing_captured' ? 'This clip has no video: ' : "Video didn't work: ") + notes[0].name, text: notes[0].line }
		: { title: notes.length + " videos didn't work", text: notes.map((n) => n.name).join(', ') };
}
/** The message on the page, and with [alert] a notification where the browser allows one. */
function showFailures(alert) {
	const m = failMessage();
	if (failNotice) { failNotice.close(); failNotice = null; }
	if (m && alert) {
		try {
			if ('Notification' in window && window.isSecureContext) {
				if (Notification.permission === 'granted') {
					failNotice = new Notification(m.title, { body: m.text, icon: 'icon.svg', tag: 'video-failed' });
					failNotice.onclick = () => { window.focus(); openFailures(); };
				} else if (Notification.permission === 'default') Notification.requestPermission();
			}
		} catch { /* the message on the page says it */ }
	}
	render();
}
/** Opens the clip where the reason and Extract again stand; several: Recordings. */
function openFailures() {
	const notes = [...failNotes.values()];
	if (!notes.length) return;
	failNotes.clear();
	view.queueOpen = false; view.listFor = null; view.lists = null; view.vbox = null; view.spMenu = null; view.sheet = null; view.details = null;
	view.name = 'recordings';
	if (notes.length === 1) {
		const { job } = notes[0], mine = clipIn(job.file, job.clipId);
		if (mine) { view.sheet = { clip: clipKey(mine[0], mine[1]) }; view.sheetMode = 'clip'; } else view.failBox = job.id;
	}
	showFailures(false);
}
/** A clip this browser doesn't hold (another device's): the reason and Extract again, in a box. */
function failBox() {
	const j = booth.jobs.find((x) => x.id === view.failBox), close = () => { view.failBox = null; render(); };
	if (!j || !videoFailed(j)) { view.failBox = null; return null; }
	const on = (booth.lists[j.file] || []).find((b) => b.id === j.clipId), controller = state.canSendClipList;
	const why = failure(j.error || '', j.errorCode || '', j.state === 'missing', on ? on.from : 0);
	const details = j.detail || why.details;
	return openBox(box({ id: 'fail-title', title: failTitle(j), sub: jobName(j), closeName: 'Close', onClose: close,
		body: [h('p.box-line', why.line), details ? h('button.cp-btn.text', { type: 'button', 'aria-label': 'Details of what went wrong', onclick: () => { view.failBox = null; view.details = details; render(); } }, 'Details') : null],
		main: on && !noRetry(j) ? { label: controller ? 'Extract again' : 'Ask again', icon: 'pc', key: 'fail-again', tonal: true, run: () => {
			view.failBox = null;
			requestVideo({ file: j.file, clipId: j.clipId, fileClip: { id: on.id, startMs: on.from, endMs: on.to, skips: on.skips, note: on.title || '', tags: on.tags, number: on.n } });
		} } : null }));
}
/**
 * How much of its clip the finished video [j] lacks because it was never recorded: this browser asked only for the recorded
 * part, so the PC has nothing to warn about. 0 when the video was made of anything but that part as it is now (an older cut
 * of the clip): better nothing than something wrong.
 */
function unrecordedMs(j) {
	const r = recordings.map(withOpen).find((x) => x.clips.some((c) => c.id === j.clipId));
	const ms = r ? notRecordedMs(r.clips.find((c) => c.id === j.clipId), spansOf(r, j.file)) : 0;
	if (!ms) return 0;
	/* what is asked for: the clip's part in the file, or as it stands on the booth list, with the holes cut out */
	const asked = [forObsFile(r, j.file).clips, ClipLists.of(j.file, recordings.map(withOpen))].map((l) => l.find((c) => c.id === j.clipId));
	return asked.some((c) => c && Queue.sameCut(j, Queue.cut(c))) ? ms : 0;
}
/** The same in a sentence; other words when another recording holds some of it. */
function unrecordedWords(j) {
	const ms = unrecordedMs(j);
	if (!ms) return null;
	const r = recordings.map(withOpen).find((x) => x.clips.some((c) => c.id === j.clipId)), c = r.clips.find((x) => x.id === j.clipId);
	return clipLength(Math.round(ms / 1000) * 1000) + " of this clip isn't in the video: it " + (ms !== notRecordedMs(c, obsSpans(r)) ? "isn't in this recording." : "wasn't recorded.");
}
/** What a finished video lacks, in a sentence: the PC's warning, else what was never recorded. Never both. */
function lackSentence(j) {
	return j && j.state === 'done' ? j.warning || unrecordedWords(j) : null;
}
/** "0:45 missing": the short words for a finished video that lacks part of its clip; null when nothing is. */
function missingWords(j) {
	if (!j || j.state !== 'done') return null;
	const ms = j.warning ? (j.missing || []).reduce((sum, m) => sum + Math.max(0, m.to - m.from), 0) : unrecordedMs(j);
	return ms > 0 ? clipLength(Math.max(1000, Math.round(ms / 1000) * 1000)) + ' missing' : null;
}
/**
 * How much of a clip (its cut-outs aside) OBS wasn't recording: the time no stretch in [spans] covers. [spans] are the
 * entry's {fromMs, toMs} in one recording, the one a video is made from. Under a second is only the seams between status messages.
 */
function notRecordedMs(c, spans) {
	let missing = 0;
	for (const [from, to] of keptParts(c.startMs, c.endMs, c.skips)) {
		let at = from;
		for (const x of spans.slice().sort((a, b) => a.fromMs - b.fromMs)) {
			if (x.toMs <= at || x.fromMs >= to) continue;
			missing += Math.max(0, x.fromMs - at);
			at = Math.max(at, x.toMs);
		}
		missing += Math.max(0, to - at);
	}
	return missing < 1000 ? 0 : missing;
}
const spansOf = (r, file) => obsSpans(r).filter((x) => x.file === file);
/** What a video of clip [c] made from [file] will lack, before it is asked for; other words when another recording of entry [r] holds some of it. */
function notRecordedWords(r, c, file) {
	const ms = notRecordedMs(c, spansOf(r, file));
	return ms ? clipLength(Math.round(ms / 1000) * 1000) + ' of this clip ' + (ms !== notRecordedMs(c, obsSpans(r)) ? "isn't in this recording" : "wasn't recorded") + ", so it won't be in the video." : null;
}
function putBoothList(d) {
	if (!d || !d.file) return;
	const v = d.video;
	if (v && v.w > 0 && v.h > 0 && JSON.stringify(booth.pictures[d.file]) !== JSON.stringify(v)) {
		delete booth.pictures[d.file];
		booth.pictures = Object.fromEntries(Object.entries(booth.pictures).concat([[d.file, v]]).slice(-200));
		store.set('pictures', booth.pictures);
	}
	if (!Array.isArray(d.clips)) return;
	booth.lists[d.file] = d.clips.filter((c) => c && c.id).map((c) => Object.assign({ state: 'official', skips: [], tags: [] }, c)).sort((a, b) => a.from - b.from);
}
/** A recording's booth list from the PC, once per connection (the OBS recording and clip sheets ask). */
function boothLoad(file) {
	if (!booth.available || !file || booth.asked.has(file)) return;
	booth.asked.add(file);
	/* many recordings ask at once (the Recordings list): their answers make one rebuild, not one each */
	command('list.get', { file }).then((res) => { if (res.ok && res.data) { putBoothList(res.data); if (!boothLoad.later) boothLoad.later = setTimeout(() => { boothLoad.later = 0; render(); }, 60); } });
}
const boothName = (b) => (b ? 'Clip ' + b.n + ((b.title || '').trim() ? ' – ' + b.title.trim() : '') : 'a clip');
const boothKept = (b) => b.to - b.from - (b.skips || []).reduce((s, k) => s + k[1] - k[0], 0);
/** a clip (in file times) as the PC takes it */
const boothClipJson = (c) => ({ id: c.id, from: Math.round(c.startMs), to: Math.round(c.endMs), skips: cleanSkips(c).map(([a, b]) => [Math.round(a), Math.round(b)]), title: clipLabel(c).trim(), tags: c.tags || [] });
const boothSig = (c) => JSON.stringify(boothClipJson(c));
/** The PC's word on a list or video command, in plain words. */
function boothWords(code) {
	switch (code) {
	case 'not_controller': return 'Only the device that controls OBS can do that.';
	case 'no_controller': return 'Choose a controller in OBS first (Tools › OBS Director › Devices).';
	case 'unknown_recording': return "The PC doesn't know this recording.";
	case 'unknown_clip': return "That clip isn't on the booth list any more.";
	case 'not_yours': return 'Only the one who made this clip can change it.';
	case 'bad_times': return 'The clip is too short or too long for a video.';
	case 'bad_clip': return "The PC couldn't read this clip.";
	case 'too_many': return 'Too many clips for one recording.';
	case 'unknown_request': return 'That request was already answered.';
	case 'bad_state': return "The PC didn't take that change.";
	case 'write_failed': return "The PC couldn't save the booth list. Check its disk.";
	case 'unknown_command': return "The PC's OBS Director is too old for this. Update it to 0.18 or later.";
	case 'timeout': case 'not_connected': case 'disconnected': return 'No answer from the PC. Try again.';
	default: return 'Something went wrong. Try again.';
	}
}
/** Runs a list or video command; [then] gets its answer. A word on failure. */
async function boothCall(cmd, args, done, then) {
	const res = await command(cmd, args);
	if (!res.ok) { if (!leftOnPurpose(res)) toast(boothWords(res.error)); return null; }
	if (then) then(res.data || {});
	if (done) toast(done);
	render();
	return res.data || {};
}

/**
 * The controller's own clips of [file] go onto its booth list, all of them (the PC takes off the
 * ones it no longer has). Answers {list} with the list as it now stands, {error} when it couldn't
 * be got, or null when the PC has no booth list at all (older).
 */
async function boothSync(file, clips) {
	/* the connection went meanwhile: that is no older PC */
	if (!booth.available) return state.link === 'connected' ? null : { error: 'disconnected' };
	const res = await command('list.sync', { file, clips: clips.map(boothClipJson) });
	if (!res.ok || !res.data || !Array.isArray(res.data.clips)) return { error: res.error || 'failed' };
	putBoothList(res.data);
	return { list: booth.lists[file] };
}
/** The official list as the editor's .edl and .csv take it. */
const officialView = (list) => list.filter((b) => b.state === 'official').map((b) => ({ id: b.id, startMs: b.from, endMs: b.to, note: b.title || '', tags: b.tags || [], skips: b.skips || [], number: b.n }));
const officialSig = (file, view) => JSON.stringify([view, listPicture(file)]);
/**
 * The controller saves the official list beside the recording again whenever it changes, also when
 * it accepts or joins others' clips (without syncing, which would change it once more).
 */
function writeOfficial(file) {
	return inTurn(file, async () => {
		if (!booth.available || !state.canSendClipList || !settings.pcClipLists || state.link !== 'connected') return;
		const list = booth.lists[file];
		if (!list) return;
		const v = officialView(list);
		const sig = officialSig(file, v);
		/* nothing left on it: the old files are replaced by empty ones, if a list with clips was written */
		if ((!v.length && !hadList(file)) || booth.written.get(file) === sig) return;
		booth.written.set(file, sig);
		const res = await writeFiles(file, v);
		if (!res.ok) booth.written.delete(file);
	});
}
/**
 * Clips offered before (or every clip, when Settings say Automatically) go again when they change,
 * and on connecting again: so the booth has the latest times, also after it accepted them. The
 * controller's own clips go by the sync instead. Runs with the clip lists, after each change.
 */
async function suggestChanged() {
	if (!booth.available || state.canSendClipList || state.link !== 'connected') return;
	for (const r of recordings.map(withOpen)) for (const f of obsFiles(r)) {
		for (const fc of forObsFile(r, f).clips) {
			const own = r.clips.find((x) => x.id === fc.id);
			if (!own || (!own.suggested && !settings.suggestAuto)) continue;
			const key = f + ':' + fc.id, sig = boothSig(fc);
			if (booth.sent.get(key) === sig) continue;
			const res = await command('list.suggest', { file: f, clip: boothClipJson(fc) });
			if (res.error === 'not_connected' || res.error === 'disconnected' || res.error === 'timeout') return;
			booth.sent.set(key, sig); // refused (too short, say): not again until it changes
			if (res.ok) {
				putBoothList(res.data);
				if (!own.suggested) { const real = recordings.find((x) => x.file === r.file); const rc = real && real.clips.find((x) => x.id === own.id); if (rc) { rc.suggested = true; keepRecordings(); } }
				render();
			}
		}
	}
}
/** controller: official (accept), dismissed (no), hidden (put aside) */
const boothSet = (file, id, st, done) => boothCall('list.set', { file, id, state: st }, done, putBoothList);
/** controller: one clip from the first's start to the last's end */
const boothJoin = (file, ids) => boothCall('list.join', { file, ids }, 'Joined into one clip.', putBoothList);
/* ---------- the PC's video queue (core/VideoQueue.kt) ---------- */
/** SHA-1 as hex: a page on the booth's network has no crypto.subtle. */
function sha1(text) {
	const b = Array.from(new TextEncoder().encode(text)), bits = b.length * 8;
	b.push(0x80);
	while (b.length % 64 !== 56) b.push(0);
	for (let i = 7; i >= 0; i--) b.push(Math.floor(bits / 2 ** (i * 8)) & 255);
	const hh = [0x67452301, 0xefcdab89, 0x98badcfe, 0x10325476, 0xc3d2e1f0], w = new Array(80);
	const rol = (x, n) => (x << n) | (x >>> (32 - n));
	for (let at = 0; at < b.length; at += 64) {
		for (let i = 0; i < 16; i++) w[i] = (b[at + i * 4] << 24) | (b[at + i * 4 + 1] << 16) | (b[at + i * 4 + 2] << 8) | b[at + i * 4 + 3];
		for (let i = 16; i < 80; i++) w[i] = rol(w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16], 1);
		let [a, c, d, e, f] = [hh[0], hh[1], hh[2], hh[3], hh[4]];
		for (let i = 0; i < 80; i++) {
			const [x, k] = i < 20 ? [(c & d) | (~c & e), 0x5a827999] : i < 40 ? [c ^ d ^ e, 0x6ed9eba1] : i < 60 ? [(c & d) | (c & e) | (d & e), 0x8f1bbcdc] : [c ^ d ^ e, 0xca62c1d6];
			const t = (rol(a, 5) + x + f + k + w[i]) | 0;
			f = e; e = d; d = rol(c, 30); c = a; a = t;
		}
		[a, c, d, e, f].forEach((v, i) => { hh[i] = (hh[i] + v) | 0; });
	}
	return hh.map((v) => (v >>> 0).toString(16).padStart(8, '0')).join('');
}
const Queue = {
	running: (j) => j.state === 'cutting' || j.state === 'checking',
	active: (j) => j.state === 'cutting' || j.state === 'checking' || j.state === 'waiting' || j.state === 'paused',
	/** what of a clip a video is cut by, as the plugin writes it into a job's signature */
	cut: (c) => Math.round(c.startMs) + ',' + Math.round(c.endMs) + ',' + cleanSkips(c).map(([a, b]) => Math.round(a) + '-' + Math.round(b) + ',').join(''),
	signature: (cut, title) => sha1(cut + ktTrim(title).slice(0, 200)).slice(0, 12),
	sameCut(j, cut) { return !j.sig || !Moved.differs(j.clipId, j.sig, this.signature(cut, j.title || ''), [j.title]); },
	/** the job that stands for the clip cut as it is now: waiting, paused or being made */
	standing(jobs, file, clipId, cut) {
		return jobs.filter((j) => j.file === file && j.clipId === clipId && !j.kind && this.active(j) && this.sameCut(j, cut)).sort((a, b) => b.created - a.created)[0] || null;
	},
	inOrder(jobs) {
		const n = (v) => (typeof v === 'number' ? v : 2147483647);
		return jobs.filter((j) => this.active(j)).sort((a, b) => !this.running(a) - !this.running(b) || n(a.order) - n(b.order) || a.created - b.created);
	},
	ahead(job, jobs) {
		const list = this.inOrder(jobs), at = list.findIndex((j) => j.id === job.id);
		return list.slice(0, at < 0 ? list.length : at).filter((j) => this.running(j) || j.state === 'waiting').length;
	},
	place(ahead) {
		if (ahead <= 1) return 'next';
		const n = ahead + 1;
		return n + (n % 100 >= 11 && n % 100 <= 13 ? 'th' : n % 10 === 1 ? 'st' : n % 10 === 2 ? 'nd' : n % 10 === 3 ? 'rd' : 'th');
	},
	noSpace: (j) => j.state === 'waiting' && j.errorCode === 'disk_full',
	saving: (j) => j.state === 'waiting' && j.errorCode === 'still_recording',
	/** a waiting video's state in short; one paused by hand stays paused whatever else holds the queue */
	words(job, jobs, held) {
		if (job.state !== 'paused' && streamHolds()) return STREAM_SHORT;
		return 'In the queue · ' + (job.state === 'paused' || held ? 'paused' : this.noSpace(job) ? 'waiting for space' : this.saving(job) ? 'waiting for OBS to save this moment' : this.place(this.ahead(job, jobs)));
	},
	summary(jobs) {
		const list = jobs.filter((j) => !j.kind && this.active(j));
		const making = list.filter((j) => this.running(j)), waiting = list.length - making.length;
		return [making.length ? making.length + ' extracting ' + Math.floor(Math.min(1, Math.max(0, making[0].progress || 0)) * 100) + '%' : null,
			waiting ? waiting + ' waiting' : null].filter(Boolean).join(' · ') || null;
	},
};
/** The PC's jobs, and this browser's marks for what it has asked and not heard of yet. */
const allJobs = () => (booth.pending.size ? booth.jobs.concat([...booth.pending.values()]) : booth.jobs);
/* only streaming holds the queue (a PC that doesn't say what it waits for is only "paused") */
const streamHolds = () => !!(booth.app && booth.app.running !== false && booth.app.waitsFor === 'stream');
const STREAM_SHORT = 'Waiting · OBS is streaming';
const STREAM_FULL = 'OBS is streaming, so the PC waits. It carries on by itself when the stream ends.';
const pcAppWords = () => (booth.app && booth.app.running === false ? "The PC app isn't running." : streamHolds() ? STREAM_FULL : booth.app && booth.app.paused ? 'The PC app is paused.' : null);
/** a waiting job's place, or null for a job that doesn't wait */
function queuePlace(j) {
	if (!j || (j.state !== 'waiting' && j.state !== 'paused')) return null;
	const jobs = allJobs(), held = !!(booth.app && booth.app.paused);
	return { words: Queue.words(j, jobs, held), ahead: Queue.ahead(j, jobs), stream: j.state !== 'paused' && streamHolds(), paused: j.state === 'paused' || held, off: !!(booth.app && booth.app.running === false), space: Queue.noSpace(j) };
}
/** What is said of a video just asked for: [already] when it was on the queue before. */
const askedWords = (already) => (streamHolds() ? 'OBS is streaming. The PC extracts this video when the stream ends.' : already || pcAppWords() ? "It's in the queue." : 'The PC is extracting the video.');
/**
 * The PC cuts a clip on the booth list by the list's times. So the controller's clip [c], changed here and not sent yet, goes
 * onto the list before its video is asked for. Answers the command that failed, or {ok: true}.
 */
async function listOwnCut(file, c) {
	if (!booth.lists[file]) {
		const got = await command('list.get', { file });
		if (!got.ok) return got;
		putBoothList(got.data);
	}
	const on = (booth.lists[file] || []).find((b) => b.id === c.id);
	if (!on || Queue.sameCut({ clipId: c.id, sig: Queue.signature(Queue.cut({ startMs: on.from, endMs: on.to, skips: on.skips }), '') }, Queue.cut(c))) return { ok: true };
	const res = await command('list.suggest', { file, clip: boothClipJson(c) });
	if (!res.ok) return res;
	if (!res.data || !Array.isArray(res.data.clips)) return { ok: false, error: 'failed' };
	putBoothList(res.data);
	return res;
}
/**
 * Extract video using clip (or, for a listener, Ask for the video), at once: the video of a clip on the booth list ([clipId]), or
 * of this browser's own clip that isn't on it ([personal]); [fileClip] is the clip in file times either way. One video is one
 * job: a second tap sends nothing.
 */
async function requestVideo({ file, clipId, fileClip, personal, quiet }) {
	if (!quiet) view.queueOpen = false;
	/* [quiet]: the app asks by itself, so nothing is said */
	const say = (words) => { if (words && !quiet) toast(words); };
	if (state.link !== 'connected') return say('Connect to the PC first.');
	const key = file + '|' + clipId;
	/* this browser's own clip is taken as it is here; the controller's is cut that way too, whatever the list still says */
	const own = ClipLists.of(file).find((c) => c.id === clipId);
	if (own) fileClip = own;
	const mine = !!own && state.canSendClipList;
	const onList = (booth.lists[file] || []).find((b) => b.id === clipId);
	const byList = !personal && !mine && onList;
	const cut = byList ? Queue.cut({ startMs: onList.from, endMs: onList.to, skips: onList.skips }) : Queue.cut(fileClip);
	const title = byList ? onList.title || '' : ktTrim(clipLabel(fileClip));
	/* a listener's request waits for the controller: one is enough */
	if (booth.requests.some((q) => q.file === file && q.clip.id === clipId)) return say('Asked already. Waiting for the controller.');
	if (booth.sending && booth.sending.has(key)) return;
	/* the PC has this cut, or has said no to the app's own asking for it: not asked again */
	const remember = () => { if (own && state.canSendClipList) { reaskTried.delete(key + '|' + Queue.cut(own)); askedVideos[key] = { file, clipId, cut: Queue.cut(own) }; saveAsked(); } };
	if (Queue.standing(allJobs(), file, clipId, cut)) { remember(); return say(streamHolds() ? askedWords(true) : 'Already in the queue.'); }
	booth.sending = booth.sending || new Set();
	booth.sending.add(key);
	booth.pending.set(key, { id: 'asked:' + key, file, clipId, n: fileClip.number || 0, title, by: settings.deviceName, sig: Queue.signature(cut, title), state: 'waiting', progress: 0, created: Date.now() });
	render();
	const done = (words) => { booth.sending.delete(key); booth.pending.delete(key); say(words); render(); };
	/* nothing was asked: one the PC never answered stays due */
	const failed = (error, words) => { if (quiet && !unanswered(error)) remember(); done(words); };
	/* a PC app that doesn't see to it itself: its own list is read first, for a job already asked for */
	if (!booth.once) {
		const res = await command('video.list', {});
		const jobs = res.ok && res.data && Array.isArray(res.data.jobs) ? res.data.jobs : null;
		if (jobs) booth.jobs = jobs;
		if (!jobs) return failed(res.error, res.error === 'not_connected' || res.error === 'disconnected' ? 'Connect to the PC first.' : "Couldn't see the PC's queue. Try again.");
		if (Queue.standing(jobs, file, clipId, cut)) { remember(); return done('Already in the queue.'); }
	}
	if (mine && booth.available) {
		const res = await listOwnCut(file, own);
		/* never cut by the old times without a word */
		if (!res.ok) return failed(res.error, leftOnPurpose(res) ? null : boothWords(res.error));
	}
	wishAskedAgain(file, clipId, cut);
	/* "now" for a PC from before 0.37, which would else wait for the service to end */
	const args = { file, clipId, when: 'now' };
	if (personal) args.clip = boothClipJson(fileClip);
	const res = await command('video.request', args);
	const d = res.ok ? res.data || {} : null;
	if (d && d.job) booth.jobs = booth.jobs.filter((j) => j.id !== d.job.id).concat([d.job]);
	if (d && d.request) booth.requests = booth.requests.filter((q) => q.rid !== d.request.rid).concat([d.request]);
	/* the card says it too, but asking from a row, a menu or the booth list shows no card */
	const whole = recordings.map(withOpen).find((r) => r.clips.some((c) => c.id === clipId));
	const gap = whole && notRecordedWords(whole, whole.clips.find((c) => c.id === clipId), file);
	if (!d) return failed(res.error, leftOnPurpose(res) ? null : boothWords(res.error));
	remember();
	done(d.state === 'waiting_approval' ? 'Asked. The video is made once the controller says yes.' : askedWords(d.already) + (gap ? ' ' + gap : ''));
	/* cut again while this was on its way */
	setTimeout(reaskVideos, 0);
}

/* ---------- the sizes a video can come in (core/VideoSizes.kt) ---------- */
/** A size of a video, in true millions of bytes. */
const mbText = (n) => (n >= 1e9 ? (n / 1e9).toFixed(1) + ' GB' : n >= 1e6 ? Math.floor(n / 1e6) + ' MB' : Math.max(1, Math.floor(n / 1000)) + ' kB');
const Sizes = {
	COPIES: [1440, 1080, 720, 480, 360],
	short: (info) => Math.min(info.w, info.h),
	name(short) { return short < 300 ? short + 'p' : [2160, ...this.COPIES].reduce((a, b) => (Math.abs(b - short) < Math.abs(a - short) ? b : a)) + 'p'; },
	label: (q) => (/^\d+$/.test(q) ? q + 'p' : 'Original'),
	copyRate: (s) => (s >= 1440 ? 875000 : s >= 1080 ? 500000 : s >= 720 ? 190000 : s >= 480 ? 112000 : 65000),
	recordingRate: (s) => (s >= 2000 ? 3500000 : s >= 1300 ? 2000000 : s >= 1000 ? 1000000 : s >= 700 ? 560000 : 310000),
	original(info, lenMs) {
		return info && info.bytes > 0 ? [info.bytes, true] : [Math.floor(lenMs / 1000 * this.recordingRate(info ? this.short(info) : 1080)), false];
	},
	bytes(info, lenMs, q) {
		const all = this.original(info, lenMs)[0];
		return /^\d+$/.test(q) ? Math.min(Math.floor(lenMs / 1000 * this.copyRate(Number(q))), all) : all;
	},
	/** what the PC gives for [q]: a size at or above the video's own is the original */
	effective(q, info) { return !/^\d+$/.test(q) || (info && Number(q) >= this.short(info)) ? 'full' : q; },
	choices(info, lenMs) {
		const [size, exact] = this.original(info, lenMs);
		if (!info || !(this.short(info) > 0)) return [{ q: 'full', title: 'Original', line: "The PC hasn't told its size yet", bytes: size, exact: false, suggested: false },
			{ q: '720', title: '720p', line: 'Good for WhatsApp, Status and Reels', bytes: this.bytes(null, lenMs, '720'), exact: false, suggested: true }];
		const short = this.short(info);
		const below = this.COPIES.filter((c) => c < short).filter((c) => this.bytes(info, lenMs, String(c)) <= size * 0.85).slice(0, 3);
		const suggested = short > 720 && below.includes(720) ? '720' : 'full';
		const fps = info.fps > 0 ? ', ' + (Math.abs(info.fps - Math.round(info.fps)) < 0.005 ? Math.round(info.fps) : info.fps.toFixed(2)) + ' frames a second' : '';
		return [{ q: 'full', title: 'Original · ' + this.name(short), line: info.w + ' × ' + info.h + fps, bytes: size, exact, suggested: suggested === 'full' },
			...below.map((c) => {
				const q = String(c);
				return { q, title: c + 'p', line: q === suggested ? 'Good for WhatsApp, Status and Reels' : c >= 1440 ? 'Very sharp' : c >= 1080 ? 'Sharp, for YouTube and Facebook' : 'Smaller and quicker to send',
					bytes: this.bytes(info, lenMs, q), exact: false, suggested: q === suggested };
			})];
	},
	first: (choices) => (choices.find((c) => c.suggested) || choices[0]).q,
	keep: (picked, choices) => (choices.some((c) => c.q === picked) ? picked : 'full'),
};

/* ---------- Download when ready (core/Wishes.kt): kept in this browser, so a reload doesn't lose it ---------- */
const ANY_CUT = '*';
let wishes = store.get('wanted', {});
const saveWishes = () => store.set('wanted', wishes);
const wishFor = (file, clipId) => wishes[file + '|' + clipId] || null;
const ownCut = (file, clipId) => { const c = ClipLists.of(file).find((x) => x.id === clipId); return c ? Queue.cut(c) : null; };
function forgetWish(key) { delete wishes[key]; saveWishes(); }
function fetchWhenReady(file, clipId, quality, name, lenMs) {
	const mine = ownCut(file, clipId);
	const listed = (booth.lists[file] || []).find((b) => b.id === clipId);
	const theirs = listed ? Queue.cut({ startMs: listed.from, endMs: listed.to, skips: listed.skips }) : null;
	const job = allJobs().filter((j) => j.file === file && j.clipId === clipId && !j.kind).sort((a, b) => b.created - a.created)[0];
	/* the cut of the job that is there, else the one the PC would make */
	const cut = [theirs, mine].filter(Boolean).find((x) => job && Queue.sameCut(job, x)) || (listed && listed.state === 'official' ? theirs : null) || mine || theirs || ANY_CUT;
	wishes[file + '|' + clipId] = { file, clipId, quality, name, lenMs, cut, mine: mine || '' };
	saveWishes();
	followWishes();
}
/** The clip was asked of the PC again, cut as [cut]: a wish for it goes on, with its size, for this one. */
function wishAskedAgain(file, clipId, cut) {
	const w = wishFor(file, clipId);
	if (w) { Object.assign(w, { cut, mine: ownCut(file, clipId) || '' }); saveWishes(); }
}
/* What this browser (the controller) asked the PC to make and hasn't downloaded: {file|clip: {file, clipId, cut}}. */
let askedVideos = store.get('askedVideos', {});
const saveAsked = () => store.set('askedVideos', askedVideos);
function forgetAsked(key) { if (askedVideos[key]) { delete askedVideos[key]; saveAsked(); } }
/* 'file|clip|cut' asked by itself on this connection and not answered yet: it waits for the next */
const reaskTried = new Set();
/** The PC never answered, rather than said no. */
const unanswered = (error) => error === 'not_connected' || error === 'disconnected' || error === 'timeout';
/** A clip cut anew after its video was asked for, and before it came here: asked again, once for each new cut. */
function reaskVideos() {
	if (state.link !== 'connected' || !booth.available || !booth.listed || !state.canSendClipList) return;
	for (const key of new Set([...Object.keys(askedVideos), ...Object.keys(wishes)])) {
		const w = wishes[key], a = askedVideos[key], { file, clipId } = a || w;
		const own = ClipLists.of(file).find((x) => x.id === clipId), was = a ? a.cut : w.mine;
		if (!own) { forgetAsked(key); continue; }
		const now = Queue.cut(own);
		if (!was || Queue.sameCut({ clipId, sig: Queue.signature(was, '') }, now)) continue;
		if ((booth.sending && booth.sending.has(key)) || fetching.has(key)) continue;
		const jobs = allJobs().filter((j) => j.file === file && j.clipId === clipId && !j.kind).sort((x, y) => y.created - x.created);
		/* one stopped by hand stays stopped */
		if (jobs[0] && jobs[0].state === 'cancelled') { forgetAsked(key); continue; }
		if (jobs.some((j) => Queue.sameCut(j, now) && !['cancelled', 'failed', 'missing'].includes(j.state))) { askedVideos[key] = { file, clipId, cut: now }; saveAsked(); wishAskedAgain(file, clipId, now); continue; }
		if (reaskTried.has(key + '|' + now)) continue;
		/* the old cut stays noted until the PC answers, so a lost connection leaves it due */
		if (!a) { askedVideos[key] = { file, clipId, cut: was }; saveAsked(); }
		reaskTried.add(key + '|' + now);
		const onList = (booth.lists[file] || []).find((b) => b.id === clipId);
		requestVideo({ file, clipId, fileClip: own, personal: !(onList && onList.state === 'official'), quiet: true });
	}
}
/** A clip deleted (in any way) takes its wish with it. */
function checkWishes() {
	for (const [key, w] of Object.entries(wishes)) if (w.mine && ownCut(w.file, w.clipId) === null) forgetWish(key);
}
/** What a wish does now: [next, job]. Only a job of the cut asked for counts. */
function wishNext(w, mineNow, jobs) {
	if (w.mine && mineNow !== null && mineNow !== w.mine) return ['changed', null];
	const job = jobs.filter((j) => j.file === w.file && j.clipId === w.clipId && !j.kind && (w.cut === ANY_CUT || Queue.sameCut(j, w.cut))).sort((a, b) => b.created - a.created)[0];
	if (!job) return ['wait', null];
	return [job.state === 'cancelled' ? 'drop' : job.state === 'failed' || job.state === 'missing' ? 'failed' : job.state === 'done' ? 'fetch' : 'wait', job];
}
/** A wanted video sets off once its job is done, this browser is connected and the controller, and the PC's list has come. */
function followWishes() {
	if (state.link !== 'connected' || !booth.available || !booth.listed || !state.canSendClipList) return;
	reaskVideos();
	for (const [key, w] of Object.entries(wishes)) {
		const [next, job] = wishNext(w, ownCut(w.file, w.clipId), booth.jobs);
		if (next === 'drop') forgetWish(key);
		else if (next === 'fetch' && !fetching.has(key)) downloadVideo(job, Sizes.effective(w.quality, job.video), w.name, key);
	}
}
const decideVideo = (rid, yes) => boothCall('video.decide', { rid, approve: yes }, yes ? 'Approved. The PC makes the video.' : 'Declined.');
const setVideoApproval = (on) => boothCall('video.settings', { approval: on }, on ? 'Videos others ask for wait for you.' : 'Anyone connected can ask for videos now.',
	(d) => { if (typeof d.approval === 'boolean') booth.approval = d.approval; });
/** Download, or while the video is still on the queue "Download when ready": the box that asks the size. */
/** [job]: that video, where a clip has more than one. */
function askDownload(file, clipId, name, number, lenMs, job) {
	view.queueOpen = false;
	view.vbox = { file, clipId, name, number: number || '', lenMs: lenMs || 0, picked: null, job };
	render();
}
/** the newest video of each clip of [file] */
function latestVideos(file) {
	const out = {};
	for (const j of allJobs()) if (j.file === file && !j.kind && j.state !== 'cancelled' && (!out[j.clipId] || j.created > out[j.clipId].created)) out[j.clipId] = j;
	return out;
}
/**
 * The newest video of clip [c]: the one of [home], the recording it belongs to, else one the PC keeps under another
 * recording the entry covers (made when the clip was listed there too).
 */
function clipVideo(r, c, home, videosOf = latestVideos) {
	let v = videosOf(home)[c.id] || null;
	if (!v) for (const f of obsFiles(withOpen(r))) { const j = videosOf(f)[c.id]; if (j && (!v || j.created > v.created)) v = j; }
	return v;
}
/** Overlaps among the clips still on the list; a duplicate shares 80% or more of the shorter one. */
function boothOverlaps(clips) {
	const live = clips.filter((c) => c.state === 'official' || c.state === 'suggested');
	const out = {};
	for (let i = 0; i < live.length; i++) for (let j = i + 1; j < live.length; j++) {
		const a = live[i], b = live[j], ms = Math.min(a.to, b.to) - Math.max(a.from, b.from);
		if (ms <= 0) continue;
		/* the same clip twice: most of the shorter one, and not just a small part of a long one */
		const duplicate = ms >= 0.8 * Math.min(a.to - a.from, b.to - b.from) && ms >= 0.5 * Math.max(a.to - a.from, b.to - b.from);
		(out[a.id] = out[a.id] || []).push({ other: b, ms, duplicate });
		(out[b.id] = out[b.id] || []).push({ other: a, ms, duplicate });
	}
	return out;
}
/** A video's state in a few words, and its colour. */
function videoWords(j, clipSig) {
	if (!j) return null;
	if (j.state === 'done' && clipSig && j.sig && Moved.differs(j.clipId, j.sig, clipSig, [j.title])) return ['Changed since the video', 'warn'];
	if (j.state === 'done') return ['Video ready', 'good'];
	if (j.state === 'cutting') return ['Cutting ' + Math.floor((j.progress || 0) * 100) + '%', 'note'];
	if (j.state === 'checking') return ['Checking the video', 'note'];
	if (j.state === 'failed') return [j.errorCode === 'nothing_captured' ? 'This clip has no video' : "Video didn't work", 'warn'];
	if (j.state === 'missing') return ['Recording not found on the PC', 'warn'];
	if (j.state === 'paused') return ['In the queue · paused', ''];
	return [streamHolds() ? STREAM_SHORT : Queue.saving(j) ? 'In the queue · waiting for OBS to save this moment' : 'In the queue', ''];
}
const badge = ([text, kind]) => h('span.booth-badge' + (kind ? '.' + kind : ''), text);
const videoAskable = (v) => !v || v.state === 'done' || v.state === 'failed' || v.state === 'missing';
const spanText = (a, b) => hms(a) + ' → ' + hms(b);

/** Requests for videos, for the controller to approve or decline. */
function videoRequestsCard() {
	if (!booth.available || !state.canSendClipList || !booth.requests.length) return null;
	return h('section.requests-card', { 'aria-label': 'Videos asked for' },
		h('div.card-title', booth.requests.length === 1 ? 'A video is asked for' : booth.requests.length + ' videos are asked for'),
		booth.requests.map((q) => h('div.booth-row',
			h('div', (q.by || 'Someone') + ' asks for the video of ' + boothName(q.clip)),
			h('div.small', spanText(q.clip.from, q.clip.to) + ' · ' + hms(boothKept(q.clip)) + ' · ' + sessionName(q.file)),
			h('div.booth-actions',
				h('button.btn.primary.small-btn', { type: 'button', onclick: () => decideVideo(q.rid, true) }, icon('check', 16), 'Approve'),
				h('button.btn.tonal.small-btn', { type: 'button', onclick: () => decideVideo(q.rid, false) }, 'Decline')))));
}

/**
 * The booth list of one OBS recording, on its sheet: each clip with who made it, its badges
 * (Suggested, Changed by…, Same as or Overlaps Clip N, its video) and what can be done with it.
 * The controller accepts, dismisses, joins, puts aside and makes videos; the others ask for them.
 */
function boothSection(file) {
	if (!booth.available) return null;
	boothLoad(file);
	const list = booth.lists[file];
	if (!list) return null;
	const controller = state.canSendClipList;
	const live = list.filter((c) => c.state === 'official' || c.state === 'suggested');
	const aside = list.filter((c) => !(c.state === 'official' || c.state === 'suggested'));
	const overlaps = boothOverlaps(list), videos = latestVideos(file);
	const card = (c) => {
		const mine = c.byId === deviceId, ov = overlaps[c.id] || [], v = videos[c.id];
		const badges = [];
		if (c.state === 'suggested') badges.push(['Suggested', 'warn']);
		if (c.edited) badges.push(['Changed by ' + (mine ? 'you' : c.by || 'its maker'), 'warn']);
		for (const o of ov) badges.push([o.duplicate ? 'Same as Clip ' + o.other.n : 'Overlaps Clip ' + o.other.n + ' by ' + hms(o.ms), o.duplicate ? 'warn' : '']);
		const vw = videoWords(v, c.sig);
		if (vw) badges.push(vw);
		const lacks = missingWords(v);
		if (lacks) badges.push([lacks, 'amber']);
		const actions = [];
		if (controller && c.state === 'suggested') {
			actions.push(h('button.btn.primary.small-btn', { type: 'button', onclick: () => boothSet(file, c.id, 'official', 'Accepted as Clip ' + c.n + '.') }, icon('check', 16), 'Accept'));
			actions.push(h('button.btn.tonal.small-btn', { type: 'button', onclick: () => boothSet(file, c.id, 'dismissed', 'Not taken. It stays on ' + (c.by || 'their') + ' device.') }, 'Dismiss'));
		}
		if (controller && ov.length) {
			const o = ov[0];
			actions.push(h('button.btn.tonal.small-btn', { type: 'button', onclick: () => boothJoin(file, [c.id, o.other.id]) }, 'Join with Clip ' + o.other.n));
			actions.push(h('button.btn.tonal.small-btn', { type: 'button', onclick: () => boothSet(file, o.other.id, 'hidden', 'Clip ' + o.other.n + ' put aside. Clip ' + c.n + ' stays.') }, 'Keep only this'));
		}
		if (c.state === 'official' && videoAskable(v) && !noRetry(v)) {
			const again = v && v.state === 'done' && Moved.differs(c.id, v.sig, c.sig, [v.title, c.title]);
			const label = !controller ? 'Ask for the video' : again || (v && v.state === 'done') ? 'Extract again' : 'Extract video';
			actions.push(h('button.btn.small-btn' + (controller && (!v || again) ? '.primary' : '.tonal'), { type: 'button',
				onclick: () => requestVideo({ file, clipId: c.id, fileClip: { id: c.id, startMs: c.from, endMs: c.to, skips: c.skips, note: c.title || '', tags: c.tags, number: c.n } }) }, icon('cut', 16), label));
		}
		if (controller && c.state === 'official' && !mine) actions.push(h('button.btn.text.small-btn', { type: 'button', onclick: () => boothSet(file, c.id, 'hidden', boothName(c) + ' put aside.') }, 'Put aside'));
		return h('div.booth-clip',
			h('div', h('strong', 'Clip ' + c.n), (c.title || '').trim() ? ' – ' + c.title.trim() : ''),
			h('div.small', (mine ? 'You' : c.by || 'Someone') + ' · ' + spanText(c.from, c.to) + ' · ' + hms(boothKept(c)) + ((c.skips || []).length ? ' · ' + c.skips.length + ' cut out' : '')),
			badges.length ? h('div.booth-badges', { 'aria-live': 'polite' }, badges.map(badge)) : null,
			v && videoFailed(v) ? h('div.small', failure(v.error || '', v.errorCode || '', v.state === 'missing', c.from).line) : null,
			lackSentence(v) ? h('div.small.ci-warn', lackSentence(v)) : null,
			actions.length ? h('div.booth-actions', actions) : null);
	};
	return h('div.booth',
		h('div.row', h('h3.grow.tl-title', 'Booth list'), h('span.small', clipsText(live.length))),
		h('div.small', controller ? 'The clips the booth will use, from every device. Others’ clips wait here as suggestions until you accept them.'
			: 'The clips the booth will use, kept on the PC. The controller decides on suggestions.'),
		live.length ? live.map(card) : h('div.small', 'Nothing on it yet.'),
		aside.length ? h('details.other-formats', h('summary', 'Show ' + aside.length + ' put aside'),
			aside.map((c) => h('div.booth-clip.aside',
				h('div', boothName(c)),
				h('div.small', (c.state === 'dismissed' ? 'Not taken' : c.joinedInto ? 'Joined into another clip' : 'Put aside') + ' · ' + spanText(c.from, c.to)),
				controller ? h('div.booth-actions', h('button.btn.tonal.small-btn', { type: 'button', onclick: () => boothSet(file, c.id, 'official', 'Back on the list.') }, 'Bring back')) : null))) : null);
}

/**
 * On Clip info: a quiet line saying where this clip stands on the booth list, when it is on one. Nothing to press: a clip list
 * goes for a whole recording, never for one clip.
 */
function clipBoothRow(r, c) {
	if (!booth.available) return null;
	const full = withOpen(r);
	const file = homeFile(full, c);
	if (!file) return null;
	boothLoad(file);
	const mine = forObsFile(full, file).clips.find((x) => x.id === c.id);
	const onList = (booth.lists[file] || []).find((b) => b.id === c.id);
	if (!onList) return null;
	const official = onList.state === 'official';
	const status = official && !onList.edited && (onList.from !== mine.startMs || onList.to !== mine.endMs) ? 'The booth changed it'
		: official ? (state.canSendClipList ? "On the PC's list as Clip " : 'On the booth list as Clip ') + onList.n
			: onList.state === 'suggested' ? 'Suggested to the booth as Clip ' + onList.n + '. The controller decides.'
				: onList.state === 'dismissed' ? "The controller didn't take it for the booth. It stays here."
					: onList.joinedInto ? 'Joined into another clip on the booth list' : 'Put aside on the booth list';
	return h('div.ci-row' + (official ? '.ok' : ''), h('span.ci-row-ic', { 'aria-hidden': 'true' }, icon('list', 22)),
		h('span.grow', h('b', status), official && onList.edited ? h('small', 'You changed it after the controller accepted it: the booth has your new times.') : null),
		official ? h('span.ci-ok', { role: 'img', 'aria-label': 'On the list' }, icon('check', 22)) : null);
}

/* =============================================================== alerts */

const dropHistory = [];
/** Frames dropped in the last minute, from the history kept for the alert; null before there's enough. */
function dropsLastMinute() {
	const s = state.status || {};
	if (!s.streamActive || dropHistory.length < 2) return null;
	const now = Date.now();
	const ago = dropHistory.find((e) => e[0] >= now - 60000) || dropHistory[0];
	return Math.max(0, s.dropped - ago[1]);
}
/** Dropped frames only take colour once they cross the alert level the person chose. */
const dropsHot = () => { const d = dropsLastMinute(); return d !== null && d > settings.dropsPerMinute; };
let silentSince = 0, lastClipAlertAt = 0, minuteTicks = 0, minuteStartDropped = -1;

/** An alert: a notification where the browser allows one, a buzz, and a card in the Desk chat. */
function raise(a) {
	const had = state.alerts.find((x) => x.id === a.id);
	state.alerts = state.alerts.filter((x) => x.id !== a.id).concat([a]);
	if (had) return;
	chatNote({ kind: 'alert', alert: a.id, from: a.title, text: a.body, severe: !!a.severe, deskText: a.desk || null, offerStart: !!a.offerStart });
	feedback.buzz(a.severe ? [400, 150, 400, 150, 400] : [300, 120, 300]);
	notify(a.title, a.body);
	render();
}

/** A line in this browser's chat that isn't a message: an alert card or a connection note. */
function chatNote(n) {
	state.desk.push(Object.assign({ id: 'local-' + newId(), at: Date.now(), mine: false, desk: false, state: 'sent' }, n));
	/* a connection note (the drop included: Monitor already shows it) is in the chat but isn't counted; an alert colours the count */
	if (view.name !== 'desk' && n.kind !== 'note' && n.count !== false) {
		state.deskUnread++;
		if (n.kind === 'alert') state.deskAlert = Math.max(state.deskAlert, n.severe ? 2 : 1);
	}
}

/** A system notification, when the browser allows it (it does on the OBS PC itself, at localhost). */
function notify(title, body) {
	try {
		if (!('Notification' in window) || !window.isSecureContext) return toast(title + ' ' + body);
		if (Notification.permission === 'granted') new Notification(title, { body, icon: 'icon.svg', tag: title });
		else { toast(title + ' ' + body); if (Notification.permission === 'default') Notification.requestPermission(); }
	} catch { toast(title + ' ' + body); }
}
function clearAlert(id) {
	if (!state.alerts.some((x) => x.id === id)) return;
	state.alerts = state.alerts.filter((x) => x.id !== id);
	render();
}
function diskHoursLeft(s) {
	const bps = s.fileTimeMs > 10000 ? (s.recBytes * 1000) / s.fileTimeMs : 0;
	if (bps <= 0 || s.diskFreeMb < 0) return null;
	return (s.diskFreeMb * 1048576) / bps / 3600;
}
setInterval(() => {
	const s = state.status;
	if (state.link !== 'connected' || !s) return;
	if (s.streamActive) {
		if (minuteStartDropped < 0) minuteStartDropped = s.dropped;
		if (++minuteTicks >= 60) {
			state.health = state.health.concat([Math.max(0, s.dropped - minuteStartDropped)]).slice(-30);
			minuteTicks = 0;
			minuteStartDropped = s.dropped;
		}
	}
	const now = Date.now();
	const silent = audio.receiving() && meters.db[0] < -55 && meters.db[1] < -55;
	if (settings.silenceSeconds > 0 && s.recActive && silent) {
		if (!silentSince) silentSince = now;
		if (now - silentSince >= settings.silenceSeconds * 1000)
			raise({ id: 'silence', title: 'Mix silent for ' + settings.silenceSeconds + ' s.', body: 'A mic may be muted, or the mix fader down.', desk: 'Mic is muted' });
	} else {
		if (silentSince && state.alerts.some((x) => x.id === 'silence')) { clearAlert('silence'); toast('Sound is back in the mix'); }
		silentSince = 0;
	}
	if (settings.alertClipping && performance.now() - audio.clippedAt < 1500 && now - lastClipAlertAt > 60000) {
		lastClipAlertAt = now;
		raise({ id: 'clip', title: 'Mix clipping.', body: 'Peaks are hitting 0 dB, so the recording will distort.', desk: "Check mic levels, it's clipping" });
	}
	const hours = s.recActive ? diskHoursLeft(s) : null;
	if (hours !== null && hours < settings.diskHours)
		raise({ id: 'disk', severe: true, title: 'Disk nearly full.', body: 'About ' + hours.toFixed(1) + ' h left on the OBS PC.', desk: 'Disk is nearly full' });
	if (s.streamActive && dropHistory.length > 2) {
		const ago = dropHistory.find((e) => e[0] >= now - 60000) || dropHistory[0];
		const dropped = s.dropped - ago[1];
		if (dropped > settings.dropsPerMinute)
			raise({ id: 'drops', title: 'The stream is dropping frames', body: dropped + " in the last minute. Usually the venue's upload, not OBS.", desk: 'Stream is dropping frames' });
		else if (dropped === 0) clearAlert('drops');
	}
}, 1000);

/* =============================================================== touch feedback */

/*
 * The same tap as the phone app (tap.wav: one tap cut from the supplied recording, 60 ms),
 * at the Touch sound volume, and a short vibration on phones whose browser can vibrate.
 */
const feedback = {
	buffer: null,
	loading: false,
	async load() {
		if (this.buffer || this.loading || !audio.ensure()) return;
		this.loading = true;
		try { this.buffer = await audio.ctx.decodeAudioData(await (await fetch('tap.wav')).arrayBuffer()); } catch { /* no tap sound */ }
		this.loading = false;
	},
	tap() {
		const vol = settings.touchSound || 0;
		if (vol > 0) {
			this.load();
			if (this.buffer && audio.ctx) {
				const src = audio.ctx.createBufferSource(), g = audio.ctx.createGain();
				/* the same loudness scale as the app: 25, 50, 75 and 100% play at −12, −6, −3 and 0 dB */
				g.gain.value = Math.pow(10, [-12, -6, -3, 0][Math.max(0, Math.min(3, Math.round(vol / 25) - 1))] / 20);
				src.buffer = this.buffer; src.connect(g); g.connect(audio.ctx.destination); src.start();
			}
		}
		if (settings.haptics > 0) this.buzz([[18, 28, 40][settings.haptics - 1]], true);
	},
	/** A slider reached a set point (the volume at "as set in OBS"): a vibration only, no sound. */
	detent() { if (settings.haptics > 0) this.buzz([[18, 28, 40][settings.haptics - 1]], true); },
	/* Browsers can't set vibration strength, only length, so stronger settings buzz longer. A tap
	 * is already sized for its level; patterns are scaled. */
	buzz(pattern, sized) {
		if (!settings.haptics || !navigator.vibrate) return;
		const scale = sized ? 1 : [0.8, 1.2, 1.6][settings.haptics - 1];
		try { navigator.vibrate(pattern.map((v, i) => (i % 2 === 0 ? Math.max(5, Math.round(v * scale)) : v))); } catch { /* not allowed */ }
	},
};
document.addEventListener('click', (e) => {
	if (e.target.closest && e.target.closest('button, [role=switch], [role=tab], a, select')) feedback.tap();
}, { capture: true });

/* =============================================================== desk */

function chatMessage(d) {
	const seenBy = Array.isArray(d.seenBy) ? d.seenBy.filter((x) => x && x.name).map((x) => ({ name: String(x.name), desk: !!x.desk, at: Number(x.at) || 0 })) : [];
	return { id: String(d.id), from: d.from || '', text: String(d.text || ''), at: Number(d.at) || Date.now(), desk: !!d.desk, mine: !!d.mine, state: d.seen ? 'seen' : 'sent', seenBy };
}

/** After connecting: the chat so far, from OBS, plus anything of ours that hadn't gone. */
async function loadDesk() {
	const r = await command('desk.history');
	if (!r.ok || !r.data) return;
	const msgs = (r.data.messages || []).map(chatMessage);
	const ids = new Set(msgs.map((m) => m.id));
	const pending = state.desk.filter((m) => m.mine && (m.state === 'sending' || m.state === 'failed') && !ids.has(m.id));
	/* this browser's own alert cards and notes stay, in time order */
	const local = state.desk.filter((m) => m.kind === 'alert' || m.kind === 'note');
	state.desk = msgs.concat(pending, local).sort((a, b) => a.at - b.at);
	pending.forEach(postDesk);
	/* a new connection may be to a PC that restarted: say again what's on screen */
	reportedSeen.clear();
	setTimeout(reportSeen, 0);
	render();
}

/** Others' messages this browser has told OBS it has seen, so each goes once. */
const reportedSeen = new Set();
/** With Desk on screen, tell OBS which of the others' messages are showing: their senders' ticks turn blue. */
function reportSeen() {
	if (view.name !== 'desk' || document.visibilityState !== 'visible' || state.link !== 'connected') return;
	const ids = state.desk.filter((m) => !m.mine && !m.kind && !String(m.id).startsWith('local-') && !reportedSeen.has(m.id)).map((m) => m.id);
	if (!ids.length) return;
	ids.forEach((id) => reportedSeen.add(id));
	command('desk.seen', { ids }).then((r) => { if (!r.ok) ids.forEach((id) => reportedSeen.delete(id)); });
}
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') reportSeen(); });

function sendDesk(text) {
	const t = text.trim().slice(0, 1000);
	if (!t) return;
	const m = { id: newId(), from: settings.deviceName, text: t, at: Date.now(), desk: false, mine: true, state: 'sending' };
	state.desk.push(m);
	postDesk(m);
	render();
}

async function postDesk(m) {
	m.state = 'sending';
	const r = await command('desk.send', { id: m.id, text: m.text });
	if (r.ok) { if (m.state !== 'seen') m.state = 'sent'; if (r.data && r.data.at) m.at = r.data.at; }
	else m.state = 'failed';
	render();
}

let toastTimer = 0;
const toastEl = $('#toast');
/** The message lives in the dialog on top, else in the page: an open dialog covers the rest and hides it from a screen reader. */
function placeToast() {
	const home = Array.from(document.querySelectorAll('dialog[open]')).pop() || $('#app');
	if (toastEl && home && toastEl.parentNode !== home) home.append(toastEl);
}
/** The editor's message, gone at once. */
function clearMessage() { if (view.edit) view.edit.msg = ''; const el = $('#toast'); if (el) el.hidden = true; }
function toast(text, action) {
	/* Edit audio lies over the page: what is said is shown (and read out) there */
	if (view.edit) { view.edit.msg = text; view.edit.msgUntil = Date.now() + 4000; if (view.edit.paint) view.edit.paint(); return; }
	const el = toastEl;
	if (!el) return;
	placeToast();
	el.textContent = text;
	if (action) el.append(h('button.toast-action', { type: 'button', onclick: () => { el.hidden = true; action.run(); } }, action.label));
	el.hidden = false;
	toast.at = Date.now();
	clearTimeout(toastTimer);
	toastTimer = setTimeout(() => { el.hidden = true; }, Math.max(action ? 10000 : 3500, String(text).length * 60));
}

/* =============================================================== views */

const view = { name: 'monitor', recording: null, open: null, mode: 'actions', exporting: false, deskOpen: false, setPage: null, setQuery: '' };
let live = []; // [element, () => text] updated in place, so typing is never interrupted
let meterCanvases = [];
let signature = '';

const bind = (el, fn) => { live.push([el, fn]); el.textContent = fn(); return el; };

function structureKey() {
	const s = state.status || {};
	return [state.link, state.obsClosed, view.name, view.recording, view.open, view.mode, view.setPage, !!(view.setQuery || '').trim(), view.stepsOpen, narrow(), matchMedia('(min-width: 900px)').matches, notConnectedNow(), cancelUndoable(), !!session, state.lastStop ? state.lastStop.file : '', state.canSendClipList && booth.available ? (booth.requests || []).length : 0, view.exporting, !!view.help, view.walk, !!view.tagSheet, !!view.note, view.note && view.note.key, view.reqOpen, view.videoOnly, view.noteOnly, view.ask ? view.ask.title : '', !!view.vbox, !!view.queueOpen, view.tighten ? view.tighten.key + !!view.tighten.sound : '', view.share ? view.share.key : '', view.listFor, view.lists && view.lists.card, !!view.details, view.failBox, !!view.logText, !!view.renaming, !!view.waitHidden, !!view.joined, state.errorCode, state.pinSaid, JSON.stringify(view.sheet), view.sheetMode, !!view.sharing, view.edit ? view.edit.key + view.edit.ask + (view.edit.naming != null) + !!view.edit.sharing : '', !!view.fullPlayer, !!undoing, s.recActive, s.recPaused, s.streamActive,
		state.clipStart !== null, reminder.showing, state.heard, clipEmpty(), clipEmpty() && listenHelps(), state.listening, state.video, state.desk.length, state.desk.map((m) => m.state).join(''), state.deskUnread, state.deskAlert, state.alerts.map((a) => a.id).join(), !!state.lastSaved, state.canControl, state.canSendClipList,
		state.health.length > 0, hasKeyboard(), player.key, player.paused, recordings.length, !!state.status, !!stopping.at, state.lastStop ? state.lastStop.lengthMs : 0, touchScreen()].join('|');
}

/** Rebuild the screen. Whatever is being typed (text, cursor, focus) carries over. */
/* A press on a key: the page is rebuilt only after its tap, because a key replaced under the finger gets no click. A press
 * held for half a second or moved away is no tap. Start clip keeps its own press through a rebuild. */
let tapDown = null, tapLate = false, tapTimer = 0;
function tapOver() { clearTimeout(tapTimer); tapDown = null; if (tapLate) render(); }
addEventListener('pointerdown', (e) => {
	const key = e.button === 0 && e.isPrimary !== false && e.target.closest && e.target.closest('button, a, summary, label, [role=button]');
	if (!key || key.closest('[data-hold]')) return;
	clearTimeout(tapTimer);
	tapDown = { id: e.pointerId, x: e.clientX, y: e.clientY };
	tapTimer = setTimeout(tapOver, 500);
}, true);
addEventListener('pointermove', (e) => { if (tapDown && e.pointerId === tapDown.id && Math.abs(e.clientX - tapDown.x) + Math.abs(e.clientY - tapDown.y) > 12) tapOver(); }, true);
addEventListener('pointercancel', () => { if (tapDown) tapOver(); }, true);
/* the click comes right after; this is for a press let go beside its key */
addEventListener('pointerup', () => { if (tapDown) { clearTimeout(tapTimer); tapTimer = setTimeout(tapOver, 100); } }, true);
/* what the tap does may rebuild the page at once; if it didn't, the rebuild that waited comes after it */
addEventListener('click', () => { tapDown = null; }, true);
addEventListener('click', () => { if (tapLate) tapOver(); });
function render() {
	/* not before the kept waveforms are in (see the start, at the end) */
	if (!render.ready) return;
	/* nor under a finger on a slider: once it lets go */
	if (amountDrag) { if (amountDrag.isConnected) { amountDrag.late = true; return; } amountDrag = null; }
	/* nor between a finger's down and up on a key, which would lose the tap */
	if (tapDown) { tapLate = true; return; }
	tapLate = false;
	if (view.resumeListen && !view.edit && view.name === 'monitor' && state.link === 'connected') {
		view.resumeListen = false;
		audio.start();
		toast('Listening back on');
	}
	/* lets the stylesheet hide the header on a phone off Monitor while all is well */
	document.body.dataset.view = view.name;
	document.body.dataset.link = state.link;
	document.body.classList.toggle('typing', typingNow());
	/* a refresh still under way goes on without its spinner over another page */
	if (pullEl && view.name !== 'recordings') pullShow(0, 'back');
	const a = document.activeElement;
	const keep = a && /^(INPUT|TEXTAREA)$/.test(a.tagName) && a.type !== 'range' && $('#view').contains(a) && a.getAttribute('aria-label')
		? { label: a.getAttribute('aria-label'), value: a.value, start: a.selectionStart, end: a.selectionEnd } : null;
	/* any other control with focus (a tab, a switch, a button) gets it back after the rebuild, so a
	 * keyboard user isn't sent back to the top each time OBS's state changes */
	const focusKey = !keep && a && a !== document.body && $('#view').contains(a) ? controlKey(a) : null;
	/* keep where each scrolling area was (the chat stays at the newest message if it was there) */
	const mainEl = $('.main'), chatEl = $('#chat-list');
	const mainTop = mainEl ? mainEl.scrollTop : 0;
	const chatAtEnd = !chatEl || chatEl.scrollHeight - chatEl.scrollTop - chatEl.clientHeight < 60;
	const chatTop = chatEl ? chatEl.scrollTop : 0;
	const sameView = render.lastView === view.name + ':' + view.recording;
	/* a dialog that scrolls (the editor's body, a sheet) keeps its place through the rebuild too */
	render.dialogScroll = Array.from(document.querySelectorAll('dialog[open] .editor-body, dialog[open] .sheet-body')).map((x) => [x.className, x.scrollTop]);
	/* a message about the page you left goes with it */
	if (render.lastView && view.name !== render.lastView.split(':')[0] && Date.now() - (toast.at || 0) > 400) { const t = $('#toast'); if (t) t.hidden = true; }
	render.lastView = view.name + ':' + view.recording;
	signature = structureKey();
	live = [];
	meterCanvases = [];
	renderHead();
	renderBanners();
	const root = $('#view');
	/* the message may be in a dialog that is about to be rebuilt */
	if (toastEl) $('#app').append(toastEl);
	root.replaceChildren();
	const offline = notConnectedNow();
	if (view.name === 'stage' && offline) view.name = 'monitor';
	document.body.classList.toggle('staged', view.name === 'stage');
	/* Stage mode let go: the screen sleeps again unless Keep the screen on says otherwise */
	if (view.name !== 'stage' && wake.forced) { wake.forced = false; if (!settings.keepScreenOn) wake.drop(); }
	navRemember();
	if (view.name === 'stage') root.append(stageView());
	else root.append(appView());
	if (keep) {
		const el = Array.from(root.querySelectorAll('input, textarea')).find((x) => x.getAttribute('aria-label') === keep.label);
		if (el) {
			el.value = keep.value;
			el.focus();
			try { el.setSelectionRange(keep.start, keep.end); } catch { /* not a text field */ }
			el.dispatchEvent(new Event('input'));
		}
	}
	if (focusKey) {
		const el = Array.from(root.querySelectorAll('button, input, select, textarea, [tabindex]')).find((x) => controlKey(x) === focusKey);
		if (el && !el.disabled) el.focus({ preventScroll: true });
	}
	/* a dialog opens a moment later, and its own autofocus would win; openModal() puts this back */
	render.focusKey = focusKey;
	render.keepLabel = keep ? keep.label : null;
	const newMain = $('.main'), newChat = $('#chat-list');
	if (newMain && sameView) newMain.scrollTop = mainTop;
	if (newChat) newChat.scrollTop = chatAtEnd || !sameView ? newChat.scrollHeight : chatTop;
	for (const el of root.querySelectorAll('input[type=range]')) fillRange(el);
	rovingTabs(root);
	boxGone(root);
	letGoBars();
	mediaSync();
	/* back over the player's page, which stays open; a rebuilt dialog takes it as it opens */
	placeToast();
	startFrames();
	tick();
}
/* The browser's back button: each place (a page, a settings page, Stream and PC, Stage mode) is a step in its history. */
const navKey = () => view.name + '|' + (view.name === 'settings' ? view.setPage || '' : '');
function navRemember() {
	const k = navKey(), st = history.state;
	if (st && st.obsd && st.k === k) return;
	const here = { obsd: true, k, name: view.name, setPage: view.setPage || null, streamFrom: view.streamFrom || null };
	try { if (!st || !st.obsd) history.replaceState(Object.assign(here, { d: 0 }), ''); else history.pushState(Object.assign(here, { d: (st.d || 0) + 1 }), ''); } catch { /* fine */ }
}
addEventListener('popstate', (e) => {
	const st = e.state;
	if (boxPops > 0) { boxPops--; return; }
	if (pl.rta) { rtaOff(true); return; }
	if (!st || !st.obsd) return;
	/* Back with a box open took the box's own step: the box closes (as ✕ does) and the page stays; one that has to be answered keeps its step */
	const top = Array.from(document.querySelectorAll('#view dialog.box[open], #view dialog.ci-page[open]')).pop();
	if (top) {
		const id = top.getAttribute('aria-labelledby');
		top.dispatchEvent(new Event('cancel', { cancelable: true }));
		setTimeout(() => { if (document.getElementById(id) && boxSteps.has(id)) try { history.pushState(Object.assign({}, st, { box: id, d: (st.d || 0) + 1 }), ''); } catch { /* fine */ } else boxSteps.delete(id); }, 0);
		return;
	}
	if (st.k === navKey()) return;
	view.name = st.name; view.setPage = st.setPage; view.streamFrom = st.streamFrom;
	render();
});
/** Back on a page: the browser's own step back when there is one of ours, else straight to [fallback]. */
function goBack(fallback) {
	const st = history.state;
	if (st && st.obsd && st.d > 0) history.back();
	else { fallback(); render(); }
}

/** Open a dialog built by render(). The control that had focus before the rebuild gets it back, so
 * pressing a key in the editor twice in a row works and a screen reader isn't read the dialog again. */
function openModal(dlg) {
	if (!dlg || !dlg.isConnected || dlg.open) return;
	dlg.showModal();
	placeToast();
	let el = null;
	if (render.focusKey) el = Array.from(dlg.querySelectorAll('button, input, select, textarea, [tabindex]')).find((x) => controlKey(x) === render.focusKey);
	else if (render.keepLabel) el = Array.from(dlg.querySelectorAll('input, textarea')).find((x) => x.getAttribute('aria-label') === render.keepLabel);
	for (const [cls, top] of render.dialogScroll || []) { const x = dlg.querySelector('.' + cls.trim().split(/\s+/).join('.')); if (x) x.scrollTop = top; }
	/* in a box, a key that went in the rebuild (Back on the guide's first step) hands its focus to the main key */
	if (!el && render.focusKey && dlg.classList.contains('box') && dlg.contains(document.activeElement)) el = dlg.querySelector('.box-main:not(:disabled)');
	if (el && !el.disabled) { el.focus({ preventScroll: true }); el.scrollIntoView({ block: 'nearest' }); }
}
/** Tabs as the ARIA pattern has them: Tab reaches the chosen one only, the arrow keys move between them. */
function rovingTabs(root) {
	for (const list of root.querySelectorAll('[role=tablist]')) {
		const tabs = Array.from(list.querySelectorAll('[role=tab]'));
		const on = tabs.find((x) => x.getAttribute('aria-selected') === 'true') || tabs[0];
		for (const x of tabs) x.tabIndex = x === on ? 0 : -1;
	}
}
/* The keyboard is open (a text field has focus on a touch screen): the clip dock goes with the tabs */
const typingNow = () => { const a = document.activeElement; return touchScreen() && !!a && (a.tagName === 'TEXTAREA' || (a.tagName === 'INPUT' && !/^(range|checkbox|radio|button|file)$/.test(a.type))); };
for (const ev of ['focusin', 'focusout']) document.addEventListener(ev, () => setTimeout(() => document.body.classList.toggle('typing', typingNow()), 0));
/* How the last thing was done: a sheet opened by a tap gets its focus quietly, one opened from the keyboard shows it */
if (matchMedia('(pointer: coarse)').matches) document.documentElement.dataset.input = 'pointer';
document.addEventListener('pointerdown', () => { document.documentElement.dataset.input = 'pointer'; }, true);
document.addEventListener('keydown', (e) => { if (!e.metaKey && !e.ctrlKey) document.documentElement.dataset.input = 'key'; }, true);
document.addEventListener('keydown', (e) => {
	const tab = e.target && e.target.closest && e.target.closest('[role=tab]');
	if (!tab || !/^(ArrowLeft|ArrowRight|Home|End)$/.test(e.key)) return;
	const list = tab.closest('[role=tablist]');
	const tabs = Array.from(list.querySelectorAll('[role=tab]'));
	const i = tabs.indexOf(tab), n = tabs.length;
	const to = e.key === 'Home' ? 0 : e.key === 'End' ? n - 1 : (i + (e.key === 'ArrowRight' ? 1 : -1) + n) % n;
	e.preventDefault();
	const id = tabs[to].id;
	tabs[to].click();
	/* the click may rebuild the screen: find the tab again by its id */
	const next = (id && document.getElementById(id)) || tabs[to];
	next.focus();
	/* a dialog rebuilt by the click opens a moment later: it gives focus to this tab, not the last one */
	if ($('#view').contains(next)) { render.focusKey = controlKey(next); render.keepLabel = null; }
});
/** A slider's track is filled up to its handle, as Material 3 draws it. */
function fillRange(el) {
	const lo = Number(el.min) || 0, hi = Number(el.max) || 100;
	el.style.setProperty('--pct', ((Number(el.value) - lo) / (hi - lo || 1)) * 100 + '%');
}
document.addEventListener('input', (e) => { if (e.target instanceof HTMLInputElement && e.target.type === 'range') fillRange(e.target); });

/** What a control is, from its kind and its name: the same control after a rebuild has the same key. */
function controlKey(el) {
	/* a control whose words change with its state (Play/Pause, "Zoom out. Showing 1:18") names itself with data-key */
	const nameOf = (x) => (x.dataset && x.dataset.key) || x.getAttribute('aria-label') || x.getAttribute('role') + ':' + (x.textContent || '').trim().slice(0, 40);
	const name = nameOf(el);
	const same = Array.from($('#view').querySelectorAll(el.tagName)).filter((x) => nameOf(x) === name);
	return el.tagName + '|' + name + '|' + same.indexOf(el);
}

function renderHead() {
	const dot = $('#link-dot'), line = $('#link-line');
	const colour = { connected: 'var(--ok)', pending: 'var(--amber-ink)', lost: 'var(--amber-ink)', connecting: 'var(--muted)', refused: 'var(--rec)', naming: 'var(--muted)' }[state.link];
	dot.style.background = colour;
	const words = {
		pending: (state.pc || location.hostname) + ' · waiting for Allow',
		lost: (state.pc || 'OBS PC') + ' · reconnecting',
		connecting: 'Connecting to ' + location.hostname + '…',
		refused: 'Not connected',
		naming: 'Not connected',
	}[state.link];
	const full = state.link === 'connected' ? 'Connected to ' + state.pc : words;
	/* rewritten only when it changes, so a reader isn't told it again */
	if (line.textContent !== full) line.replaceChildren(...(state.link === 'connected' ? [h('span.link-words', 'Connected to '), state.pc] : [full]));
	fitLink();
	if (!renderHead.watched && window.ResizeObserver) { renderHead.watched = true; new ResizeObserver(fitLink).observe(line.closest('.head-text')); }
	$('#browser-name').textContent = 'This browser: ' + settings.deviceName;
	/* the mark's dot is red only while OBS is recording and we can see it; grey otherwise, never a false REC */
	document.body.dataset.rec = state.link === 'connected' && !state.obsClosed && state.status && state.status.recActive && !state.status.recPaused ? 'on' : 'off';
	const stageBtn = $('#stage-open');
	stageBtn.hidden = state.link !== 'connected' || view.name === 'stage';
	stageBtn.onclick = () => { view.name = 'stage'; render(); };
	/* Help on every page, in the same place, not only on Monitor */
	const helpBtn = $('#help-open');
	helpBtn.hidden = state.link === 'refused' || view.name === 'stage';
	helpBtn.onclick = () => { view.help = true; render(); };
}

/** Where "Connected to BOOTH-PC" doesn't fit on its line, the name stands alone beside the green dot; the words are still read out. */
function fitLink() {
	const line = $('#link-line'), words = line.querySelector('.link-words');
	if (!words) return;
	words.classList.remove('sr');
	line.style.whiteSpace = 'nowrap';
	const long = line.scrollWidth > line.clientWidth;
	line.style.whiteSpace = '';
	words.classList.toggle('sr', long);
}

/* Alerts don't sit on top of the screens: they notify, and show up in the Desk chat. */
/** "Video didn't work", until it is opened, closed or no longer true. Rebuilt only when its words change, so it is read out once. */
function renderBanners() {
	const host = $('#banners'), m = failMessage(), sig = m ? m.title + '|' + m.text : '';
	if (host.dataset.sig === sig) return;
	host.dataset.sig = sig;
	host.replaceChildren(...(m ? [h('div.fail-msg',
		h('button.fail-open', { type: 'button', 'aria-label': m.title + '. ' + m.text + (failNotes.size === 1 ? ' Open the clip' : ' Open Recordings'), onclick: openFailures },
			icon('alert', 22), h('span.grow', h('b', m.title), ' ', h('small', m.text))),
		h('button.round.fail-x', { type: 'button', 'aria-label': 'Dismiss', onclick: () => { failNotes.clear(); showFailures(false); } }, icon('close', 20)))] : []));
}

/* ---------- every small box (0.30, S): one sheet ---------- */
/**
 * Every small box is this one sheet: on a phone it rises from the bottom, from 700 px wide it is a centred box. A head (title,
 * one line under it, ✕), what the box holds (scrolling inside it when the keyboard or large text leaves too little room), then
 * one bright main key across the width and a second one as a text key. Escape and a tap outside do what ✕ does; Tab stays
 * inside it. o: { cls, id, title, sub, body, main, second, foot, head, onClose, closeName, stay }; a key: { label, icon, run,
 * off, name, danger, key }. [stay]: it has to be answered (no ✕; Escape and a tap outside do nothing).
 */
function box(o) {
	const id = o.id || 'box-title';
	const dlg = h('dialog.box' + (o.cls || ''), { 'aria-labelledby': id });
	const shut = () => { if (!o.stay && o.onClose) o.onClose(); };
	const k = (x, cls) => x && h('button' + cls, { type: 'button', 'aria-label': x.name, 'data-key': x.key, disabled: !!x.off, onclick: x.run }, x.icon ? icon(x.icon, 22) : null, x.label);
	const keys = o.main || o.second || o.foot ? h('div.box-keys', k(o.main, o.main && o.main.danger ? '.btn.danger-fill.box-main' : o.main && o.main.tonal ? '.btn.tonal.box-main' : '.btn.primary.box-main'), k(o.second, '.btn.text.box-second'), o.foot) : null;
	dlg.append(h('div.box-head', h('div.box-titles', h('h2.box-title#' + id, o.title), o.sub ? h('div.box-sub', o.sub) : null), o.head,
		o.stay || !o.onClose ? null : h('button.box-x', { type: 'button', 'aria-label': o.closeName || 'Close', 'data-key': 'box-x', onclick: shut }, icon('close', 22))),
	h('div.box-body' + (keys ? '' : '.box-last'), o.body), keys || '');
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); shut(); });
	dlg.addEventListener('click', (e) => { if (e.target === dlg) shut(); });
	/* Tab and Shift+Tab go round inside the box */
	dlg.addEventListener('keydown', (e) => {
		if (e.key !== 'Tab') return;
		const all = Array.from(dlg.querySelectorAll('button, input, textarea, select, summary, [tabindex="0"], a[href]')).filter((x) => !x.disabled && x.getClientRects().length);
		if (!all.length) return;
		const first = all[0], last = all[all.length - 1];
		if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); } else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
	});
	return dlg;
}
/** Opens a box built by render() a moment later, once the page under it is in place. The control it was opened from is kept, by
 * its key (the page is rebuilt) or itself (the head), to have the focus back once the box has gone. */
const boxReturn = {};
/** A box (or a sheet opened over a page: Clip info, Edit note) takes its own step in the history as it opens, once. */
function boxStep(dlg) {
	const id = dlg.getAttribute('aria-labelledby'), st = history.state;
	if (!id || boxSteps.has(id) || !st || !st.obsd) return;
	boxSteps.add(id);
	try { history.pushState(Object.assign({}, st, { box: id, d: (st.d || 0) + 1 }), ''); } catch { /* fine */ }
}
/* each open box has a step in the browser's history, so Back closes it rather than leaving the page */
const boxSteps = new Set();
let boxPops = 0; // steps taken back by the page itself, not by Back
/* a box rises once: rebuilt while open, it stands still */
const boxShown = new Set();
const openBox = (dlg) => {
	setTimeout(() => {
		if (dlg.open || !dlg.isConnected) return;
		const id = dlg.getAttribute('aria-labelledby'), a = document.activeElement;
		if (boxShown.has(id)) dlg.classList.add('again'); else boxShown.add(id);
		/* opened from another box or menu that has gone: back to the page's control that one came from */
		if (!(id in boxReturn)) boxReturn[id] = a && a !== document.body && !a.closest('dialog') ? ($('#view').contains(a) ? controlKey(a) : a) : view.pgFocus ? { key: view.pgFocus } : null;
		boxStep(dlg);
		openModal(dlg);
		/* not ✕ first: the main key, or the box itself when it has none */
		if (document.activeElement && document.activeElement.classList.contains('box-x')) {
			const m = dlg.querySelector('.box-main:not(:disabled)');
			if (m) m.focus(); else { dlg.tabIndex = -1; dlg.focus(); }
		}
	}, 0);
	return dlg;
};
/** After a rebuild: a box that has gone gives the focus back to where it was opened from. */
function boxGone(root) {
	for (const id of [...boxShown]) if (!document.getElementById(id)) boxShown.delete(id);
	for (const id of [...boxSteps]) {
		if (document.getElementById(id)) continue;
		boxSteps.delete(id);
		/* closed by ✕, Escape or its keys: its step in the history goes too, or passes to a box opening in its place */
		const st = history.state;
		if (!st || !st.obsd || st.box !== id) continue;
		const next = Array.from(root.querySelectorAll('dialog.box')).map((d) => d.getAttribute('aria-labelledby')).find((x) => x && !boxSteps.has(x));
		if (next) { boxSteps.add(next); try { history.replaceState(Object.assign({}, st, { box: next }), ''); } catch { /* fine */ } } else { boxPops++; history.back(); }
	}
	for (const [id, back] of Object.entries(boxReturn)) {
		if (document.getElementById(id)) continue;
		delete boxReturn[id];
		const el = !back ? null : typeof back === 'string' ? Array.from(root.querySelectorAll('button, input, select, textarea, [tabindex]')).find((x) => controlKey(x) === back)
			: back.key ? Array.from(root.querySelectorAll('[data-key]')).find((x) => x.dataset.key === back.key) : back;
		if (back && back.key && view.pgFocus === back.key) view.pgFocus = null;
		if (el && el.isConnected && !el.disabled) el.focus({ preventScroll: true });
	}
}
/** The clip a box is about: a plain sound tile (the browser holds no picture of it), its name and "Clip 2 · 37:28". */
const clipCard = (title, line) => h('div.box-clip', h('span.box-cliptile', { 'aria-hidden': 'true' }, icon('volume', 28)), h('span.grow', h('b', title), h('small', line)));
/**
 * The one place that asks the size (box 15): the video's own, then smaller ones, each with about how big it is and one of
 * them suggested. For a video the PC has made it downloads it now; while it is on the queue it is "Download when ready".
 */
function downloadBox(b) {
	const close = () => { view.vbox = null; render(); };
	const job = b.job ? allJobs().find((j) => j.id === b.job) : latestVideos(b.file)[b.clipId];
	if (!job) { view.vbox = null; return null; }
	const ahead = job.state !== 'done', wish = wishFor(b.file, b.clipId);
	const choices = Sizes.choices(job.video, b.lenMs);
	const want = b.picked || (wish && wish.quality);
	const picked = want ? Sizes.keep(want, choices) : Sizes.first(choices);
	const choice = choices.find((c) => c.q === picked);
	const size = (c) => (c.exact ? '' : 'about ') + mbText(c.bytes);
	const words = ahead ? 'Download when ready' : 'Download to this device';
	const rows = h('div.box-radios', { role: 'radiogroup', 'aria-label': 'Size' }, choices.map((c) =>
		h('button.box-radio' + (picked === c.q ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(picked === c.q), 'data-key': 'q-' + c.q, onclick: () => { b.picked = c.q; render(); } },
			h('span.box-ring', { 'aria-hidden': 'true' }), h('span.grow', h('b', c.title, c.suggested ? h('span.box-mark', 'Suggested') : null), h('small', c.line)), h('span.box-size', size(c)))));
	return openBox(box({ cls: '.vbox', id: 'vbox-title', title: words, sub: ahead ? 'It downloads here by itself once the PC has extracted it. Keep this page open.' : null,
		closeName: 'Close ' + words, onClose: close,
		body: [clipCard(b.name, [b.number && b.name.indexOf(b.number) !== 0 ? b.number : null, b.lenMs ? clipLength(b.lenMs) : null].filter(Boolean).join(' · ')), rows,
			h('p.box-line', 'Your browser saves it with its other downloads; it stays on the PC too.')],
		main: { label: (ahead ? 'Download when ready' : 'Download') + ' · ' + size(choice), icon: 'down', key: 'vbox-go', name: words + ', ' + Sizes.label(picked) + ', ' + size(choice),
			run: () => {
				view.vbox = null;
				if (ahead) fetchWhenReady(b.file, b.clipId, picked, b.name, b.lenMs);
				else { forgetWish(b.file + '|' + b.clipId); downloadVideo(job, Sizes.effective(picked, job.video), b.name); }
				render();
			} },
		second: ahead && wish ? { label: "Don't download", key: 'vbox-dont', run: () => { view.vbox = null; forgetWish(b.file + '|' + b.clipId); render(); } } : null }));
}

/* ---------- connecting: Name this browser, Waiting for Allow, Booth PIN, Connected; the page under them is Monitor's Not connected ---------- */
/** The box that goes with how the connection stands now, if any. */
function connectBox() {
	if (state.link === 'naming') return nameBox(true);
	if (view.renaming) return nameBox(false);
	if (state.link === 'pending' && !view.waitHidden) return waitBox();
	/* the PIN box stays while the PIN is checked, so it can say so and be cancelled */
	if ((state.link === 'refused' && /^pin_/.test(state.errorCode || '')) || (state.link === 'connecting' && pendingPin)) return pinBox();
	if (state.link === 'connected' && view.joined) return joinedBox();
	return null;
}
/** Waiting for Allow and the moment after: the browser … the PC, with three dots that move gently while waiting (still where less motion is asked for). */
const browserToPc = (done) => h('div.box-link' + (done ? '.done' : ''), { 'aria-hidden': 'true' }, h('span.box-cookie', icon('browser', 32)),
	done ? h('span.box-linkok', icon('check', 28)) : h('span.box-dots', h('i'), h('i'), h('i')), h('span.box-cookie', icon('pc', 32)));
const pcHere = () => state.pc || settings.lastPc || location.hostname;
/** "Booth · 192.168.1.20:4470", or the address alone while the PC's name isn't known */
const pcWhere = () => (pcHere() === location.hostname ? location.host : pcHere() + ' · ' + location.host);
/** Stops asking the PC: the socket goes, and the page offers Connect again (no retry by itself). */
function cancelConnecting() {
	pendingPin = ''; clearTimeout(pinTimer); clearTimeout(reconnectTimer); askAgainOff();
	if (ws) { const old = ws; ws = null; try { old.close(); } catch { /* gone */ } }
	/* the socket's own close is ignored now: what waited on it is answered here (it may have reached the PC) */
	for (const w of waiting.values()) w({ ok: false, error: 'disconnected' });
	waiting.clear();
	state.link = 'refused'; state.errorCode = 'cancelled'; state.error = ''; view.waitHidden = false;
	render();
}
/** Connects now: from Not connected (Connect again, the slim line, the Settings card), or while lost without waiting for the next try. */
function connectNow() {
	clearTimeout(reconnectTimer); askAgainOff();
	if (state.link !== 'lost') { state.link = 'connecting'; state.error = ''; state.errorCode = ''; }
	retry = 0; connect(); render();
}
/** Leaves the PC on purpose: a running clip ends and is saved, listening and the picture stop, and the page stays away until Connect. */
function disconnect() {
	endClipIfRunning(', ended when you disconnected');
	audio.pause(); video.reset(); booth.available = false; clearInterval(pingTimer);
	if (!settings.keepScreenOn) wake.drop();
	applog.add('I', 'Disconnected from ' + pcHere() + ' here');
	cancelConnecting();
}
/** What leaving the PC would end, line by line, or null when nothing would (then no question is asked). */
function leaveWarning() {
	const lines = [state.clipStart !== null ? nextClipName() + ', running now, ends and is saved.' : null,
		state.status && state.status.recActive ? 'This browser stops keeping the session\u2019s sound and clips from OBS\u2019s recording.' : null].filter(Boolean);
	return lines.length ? lines : null;
}
/**
 * The Settings card's box about this connection: connected, the PC with its address, plugin and delay, the name OBS shows (Change
 * name) and Disconnect, which asks first when it would end something; lost, Reconnecting with Try now. (No other PCs here: the page
 * belongs to the PC that serves it.)
 */
function pcBox() {
	const close = () => { view.pcBox = null; render(); };
	const lost = state.link === 'lost';
	if (!lost && state.link !== 'connected') { view.pcBox = null; return null; }
	const ends = view.pcBox === 'leave' ? leaveWarning() : null;
	if (ends) return openBox(box({ id: 'pc-title', title: 'Leave ' + pcHere() + '?', sub: state.status && state.status.recActive ? 'OBS on ' + pcHere() + ' is recording.' : 'A clip is running on ' + pcHere() + '.', onClose: close,
		body: ends.map((l) => h('p.box-line', l)),
		main: { label: 'Disconnect', danger: true, key: 'pc-leave-go', run: () => { view.pcBox = null; disconnect(); } },
		second: { label: 'Stay', key: 'pc-stay', run: () => { view.pcBox = true; render(); } } }));
	/* Disconnect, asking first when it would end something; while lost it is what stops the retries */
	const leave = { label: 'Disconnect', key: 'pc-leave', run: () => { if (leaveWarning()) { view.pcBox = 'leave'; render(); } else { view.pcBox = null; disconnect(); } } };
	if (lost) return openBox(box({ id: 'pc-title', title: 'Reconnecting to ' + pcHere(), sub: location.host, onClose: close,
		body: h('p.box-line', 'The page tries again by itself. Listening comes back once it is connected; OBS records on regardless.'),
		main: { label: 'Try now', key: 'pc-try', run: () => { view.pcBox = null; connectNow(); } }, second: leave }));
	return openBox(box({ id: 'pc-title', title: 'Connected to ' + pcHere(), onClose: close,
		sub: [location.host, state.plugin ? 'plugin ' + state.plugin : null, state.latencyMs ? state.latencyMs + ' ms' : null].filter(Boolean).join(' · '),
		body: h('div.pc-name', h('span.grow', 'Shows in OBS as ', h('b', settings.deviceName)),
			h('button.btn.text', { type: 'button', 'data-key': 'pc-rename', onclick: () => { view.pcBox = null; view.renaming = true; render(); } }, 'Change name')),
		second: leave }));
}
/** The Settings card: about this connection while there is one (or it is being got back), else it connects. */
function pcCardPress() {
	if (state.link === 'connected' || state.link === 'lost') { view.pcBox = true; render(); return; }
	if (state.link === 'pending') { view.waitHidden = false; render(); return; }
	if (state.link === 'refused') connectNow();
}
/** Off Monitor, while not connected: one slim line saying so; the whole line connects (Settings has its card, Monitor its own page). */
function ncLine() {
	if (state.link === 'connected' || !/^(recordings|desk|stream)$/.test(view.name)) return null;
	const [words, busy] = state.link === 'lost' ? ['Reconnecting to ' + pcHere() + '…', true] : state.link === 'connecting' ? ['Connecting to ' + pcHere() + '…', true]
		: state.link === 'pending' ? ['Waiting for Allow in OBS', true] : ['Not connected to OBS', false];
	const inside = [busy ? h('span.spinner', { 'aria-hidden': 'true' }) : h('span.dot', { 'aria-hidden': 'true' }), h('span.grow', words), busy ? null : h('b', 'Connect')];
	/* connecting: nothing to press. While the name is being asked, Connect is off, as on Monitor */
	if (state.link === 'connecting') return h('div.nc-line', { role: 'status' }, inside);
	return h('button.nc-line', { type: 'button', 'data-key': 'nc-line', 'aria-busy': busy ? 'true' : null, disabled: state.link === 'naming', onclick: () => (state.link === 'pending' ? pcCardPress() : connectNow()) }, inside);
}
function waitBox() {
	return openBox(box({ id: 'wait-title', title: 'Waiting for Allow', sub: pcWhere(), closeName: 'Close',
		onClose: () => { view.waitHidden = true; render(); },
		body: [browserToPc(false), h('p.box-say', { role: 'status' }, 'OBS on ' + pcHere() + ' is asking about ', h('b', settings.deviceName), '. Someone at the PC presses Allow. Once only.')],
		second: { label: 'Cancel', name: 'Cancel connecting', key: 'wait-cancel', run: cancelConnecting } }));
}
/** Connected after waiting for Allow: said for a moment, then it closes by itself. */
function joinedBox() {
	if (Date.now() > view.joined) { view.joined = 0; return null; }
	setTimeout(() => { if (view.joined) { view.joined = 0; render(); } }, Math.max(0, view.joined - Date.now()) + 20);
	return openBox(box({ id: 'joined-title', title: 'Connected', sub: pcWhere(), onClose: () => { view.joined = 0; render(); },
		body: [browserToPc(true), h('p.box-say', { role: 'status' }, 'Connected to ' + pcHere() + '.')] }));
}
/**
 * Booth PIN (box 11): four boxes over one number field; it connects by itself after the fourth. A wrong PIN shakes once (not where
 * less motion is asked for), clears and says so; a PC that doesn't answer says that. ✕ stops connecting.
 */
function pinBox() {
	const wrong = state.errorCode === 'pin_wrong';
	const checking = state.link === 'connecting' && !!pendingPin;
	/* a password field: the numbers never stand readable on a screen in the booth, and the browser doesn't offer to keep them */
	const field = h('input.box-pinfield', { type: 'password', inputmode: 'numeric', autocomplete: 'one-time-code', maxlength: 4, 'aria-label': 'Booth PIN, 4 numbers', disabled: checking });
	/* a wrong PIN shakes once: a rebuild meanwhile carries the shake on from where it was */
	const since = Date.now() - (state.pinWrongAt || 0);
	const cells = h('div.box-pin' + (wrong && since < 300 ? '.shake' : ''), { 'aria-hidden': 'true', style: wrong && since < 300 ? { animationDelay: -since + 'ms' } : null }, [0, 1, 2, 3].map(() => h('span')));
	const paint = () => { const n = checking ? 4 : field.value.length; Array.from(cells.children).forEach((c, i) => { c.textContent = i < n ? '\u2022' : ''; c.classList.toggle('here', i === n && document.activeElement === field); }); };
	field.addEventListener('input', () => {
		field.value = field.value.replace(/[^0-9]/g, '').slice(0, 4); paint();
		if (field.value.length === 4) { pendingPin = field.value; state.link = 'connecting'; state.error = ''; state.pinSaid = ''; connect(); render(); }
	});
	for (const ev of ['focus', 'blur']) field.addEventListener(ev, paint);
	const said = checking ? '' : state.pinSaid || (wrong ? 'That PIN isn\u2019t right. Ask the person at the PC and try again.' : '');
	const dlg = box({ cls: '.pin-box', id: 'pin-title', title: 'Booth PIN', sub: 'To connect to ' + pcHere() + '. Ask the person at the PC.', closeName: 'Close Booth PIN',
		onClose: cancelConnecting,
		body: [h('label.box-pinwrap', field, cells), said ? h('p.box-error', { role: 'alert' }, said) : null,
			h('p.box-say.small', { role: 'status' }, checking ? 'Checking with ' + pcHere() + '…' : 'Connects by itself after the fourth number. Once this browser is allowed, it isn\u2019t asked again.')] });
	paint();
	setTimeout(() => { if (dlg.open && !checking) { field.focus(); paint(); } }, 30);
	return openBox(dlg);
}
/**
 * Name this browser (box 10): asked once before the first connection ([first]: Connect as … or Keep the default name; it has to be
 * answered), and from Not connected's Change name later (a new name shows from the next connection).
 */
function nameBox(first) {
	const def = defaultName();
	const field = h('input.box-field', { type: 'text', value: view.nameDraft != null ? view.nameDraft : settings.deviceName, maxlength: 40, 'aria-label': 'Name in OBS', autocomplete: 'off' });
	const go = (name) => {
		const n = String(name || '').trim().slice(0, 40);
		if (!n) { field.focus(); return; }
		settings.deviceName = n; settings.nameChosen = true; saveSettings();
		view.nameDraft = null; view.renaming = false;
		if (first) { state.link = 'connecting'; connect(); } else toast('Saved. The new name shows from the next connection.');
		render();
	};
	const main = { label: '', icon: first ? 'power' : null, key: 'name-go', run: () => go(field.value) };
	const dlg = box({ id: 'name-title', title: 'Name this browser', sub: 'OBS, the desk and your clips show this name.', stay: first, onClose: first ? null : () => { view.renaming = false; view.nameDraft = null; render(); },
		body: [field, h('div.box-chips', ['Camera 1', 'Camera 2', 'Sound desk', 'Livestream'].map((t) =>
			h('button.box-chip', { type: 'button', onclick: () => { field.value = t; view.nameDraft = t; label(); field.focus(); } }, t))),
		h('p.box-line', first ? 'It shows on the Allow question at the PC, in the Desk chat and next to the clips it marks. Change it any time in Settings.' : 'A new name shows from the next connection.')],
		main, second: first ? { label: 'Keep the default name', key: 'name-default', run: () => go(def) } : null });
	const btn = dlg.querySelector('.box-main');
	const label = () => { const n = field.value.trim(); btn.replaceChildren(...(first ? [icon('power', 22)] : []), !n ? 'Type a name' : first ? 'Connect as \u201c' + n.slice(0, 40) + '\u201d' : 'Save the name'); btn.disabled = !n; };
	field.addEventListener('input', () => { view.nameDraft = field.value; label(); });
	field.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); go(field.value); } });
	label();
	setTimeout(() => { if (dlg.open && document.activeElement !== field) { field.focus(); field.select(); } }, 30);
	return openBox(dlg);
}

/* ---------- the app: navigation and pages ---------- */
/** The tab the page shown belongs to. */
const currentTab = () => (view.name === 'recording' || view.name === 'videos' ? 'recordings' : view.name === 'stream' ? (view.streamFrom === 'settings' ? 'settings' : 'monitor') : view.name);
/** The navigation is chrome: plain grey icons, the current page in the text colour; colour stays for status. Four places, as
 * in the app; Stream and PC opens from the strip of figures on Monitor. */
function mainNav(cls, go) {
	const nav = [['monitor', 'Monitor', 'head'], ['recordings', 'Recordings', 'library'], ['desk', 'Desk', 'chat'], ['settings', 'Settings', 'tune']];
	const current = currentTab();
	return h('nav.nav' + cls, { 'aria-label': 'Main' },
		nav.map(([id, label, sw]) => h('button', { type: 'button', 'aria-label': label, 'aria-current': current === id ? 'page' : 'false', onclick: () => go(id) },
			h('span.nav-icon', icon(sw, 24)), h('span.nav-label', label),
			id === 'desk' && state.deskUnread ? h('span.count' + (state.deskAlert === 2 ? '.severe' : state.deskAlert === 1 ? '.alert' : ''),
				{ 'aria-label': state.deskUnread + ' unread' + (state.deskAlert === 2 ? ', including a severe alert' : state.deskAlert === 1 ? ', including an alert' : '') },
				state.deskUnread > 99 ? '99+' : state.deskUnread) : null)),
		h('div.nav-foot', 'Plugin ' + (state.plugin || '–') + ' · page ' + VERSION));
}
function appView() {
	const page = { monitor: monitorPage, stream: streamPage, recordings: recordingsPage, recording: recordingsPage, videos: videosPage, settings: settingsPage }[view.name] || monitorPage;
	/* the unread count as Desk opens, for its unread line; then it's read */
	if (view.name === 'desk') { if (!desk.open) { desk.open = true; desk.unreadAt = state.deskUnread; desk.follow = true; } state.deskUnread = 0; state.deskAlert = 0; setTimeout(reportSeen, 0); } else desk.open = false;
	return h('div.app',
		mainNav('', (id) => { if (id === 'settings' && view.name === 'settings') view.setPage = null; view.name = id; view.open = null; render(); }),
		bottomDock(),
		/* the slim not-connected line stands above the page and never scrolls away */
		h('div.main-col', ncLine(),
			view.name === 'desk' ? h('main.main.chat-main#main-start', { tabindex: '-1' }, deskWithPlayer()) : h('main.main#main-start', { tabindex: '-1' }, h('div.page' + (view.name === 'monitor' ? '.monitor-page' : view.name === 'recordings' ? '.rl-page' : ''), page())),
			view.name === 'monitor' && !notConnectedNow() ? clipFloat() : null),
		overlays());
}

/** What is playing now (a clip or an AAC file), if anything: the player shows on every page while it does. */
const nowPlaying = () => (watching ? watching.key : player.key && player.key.includes(':') ? player.key : null);

/** Undo (on Recordings) and the player, floating at the bottom of every page but Desk. */
function bottomDock() {
	const onRecordings = view.name === 'recordings' || view.name === 'recording';
	const key = view.name === 'desk' ? null : nowPlaying();
	const undo = (onRecordings || view.name === 'settings' || view.name === 'monitor') && undoing && undoing.kind !== 'cancel' ? h('div.undo-snack', { role: 'status' }, h('span.grow', undoing.text),
		h('button', { type: 'button', onclick: runUndo }, 'Undo')) : null;
	if (!onRecordings) view.selected = null;
	const n = view.selected ? view.selected.size : 0;
	/* Select's keys: the count and Select all are at the top of the list */
	const sk = (label, ic, onclick, cls = '') => h('button.sel-key' + cls, { type: 'button', 'data-key': 'sel-' + label.toLowerCase(), disabled: !n || (label === 'Share' && !!view.sharing), onclick }, icon(ic, 22), h('span', label === 'Share' && view.sharing ? 'Preparing…' : label));
	const select = view.selected && !undo ? h('div.select-bar', { role: 'toolbar', 'aria-label': 'Selected clips' },
		...(rl.selKeys = [sk('Star', 'star', starSelected), sk('Tag', 'tag', openBulkTag), sk('Share', 'share', shareSelected), sk('Delete', 'trash', askDeleteSelected, '.danger-text')])) : null;
	if (!select) rl.selKeys = [];
	document.body.classList.toggle('selecting', !!select);
	/* the room kept under the list is only for the list as it was */
	if (!onRecordings) rl.pad = 0;
	document.body.classList.toggle('docked', !!(undo || key || select));
	return undo || key || select ? h('div.rec-dock', undo, select, key && !select ? miniPlayer(key) : null) : null;
}

/** On Desk the player sits above the message box, so it never covers what you type. */
function deskWithPlayer() {
	const parts = deskPage();
	const key = nowPlaying();
	if (key) parts.splice(3, 0, h('div.desk-player', miniPlayer(key)));
	return parts;
}

function meterBlock(dim) {
	const canvas = h('canvas', { role: 'img', 'aria-label': 'Mix level' });
	meterCanvases.push([canvas, dim]);
	live.push([canvas, null, () => canvas.setAttribute('aria-label', 'Mix level, ' + meters.label())]);
	/* a tick every 5 dB and a number every 10 dB, like the scale beside OBS's own meter */
	return h('div.meter', canvas, !dim && h('div.scale', { 'aria-hidden': 'true' }, ['−60', '−50', '−40', '−30', '−20', '−10', '0'].map((t) => h('span', t))));
}
/** The phone layout (one column, tabs at the bottom), as the stylesheet draws it. */
const narrow = () => window.matchMedia('(max-width: 760px)').matches;

/* ---------- holding a key: Stop, End the stream ---------- */
/* every hold in progress, so a blurred window or a hidden tab cuts them all short */
const holds = new Set();
addEventListener('blur', () => { for (const f of [...holds]) f(); });
document.addEventListener('visibilitychange', () => { if (document.hidden) for (const f of [...holds]) f(); });
/** "1 second", "2 seconds": how long a hold of [ms] wants. */
function holdWords(ms = settings.holdMs) {
	const t = ms / 1000;
	return (Number.isInteger(t) ? t : t.toFixed(1)) + (t === 1 ? ' second' : ' seconds');
}
/**
 * Makes [btn] act only when held for [ms]: [paint](0..1) shows how far. A hold cut short in any way (let go early,
 * the finger off the key, the key disabled or rebuilt, the pointer cancelled, the window blurred, the tab hidden)
 * never acts afterwards. Let go early, it says why nothing happened.
 */
function holdKey(btn, ms, label, done, paint) {
	let timer = 0, started = 0, raf = 0;
	const cut = () => { clearTimeout(timer); cancelAnimationFrame(raf); timer = 0; started = 0; holds.delete(cut); paint(0); };
	const alive = () => started && btn.isConnected && !btn.disabled && !document.hidden;
	const early = () => {
		if (started && performance.now() - started < ms - 30) toast(label.replace(/^Hold to /, 'Hold for ' + holdWords(ms) + ' to ').replace(/ recording$/, ' the recording') + '.');
		cut();
	};
	const go = (e) => {
		if (e.type === 'keydown' && e.key !== 'Enter' && e.key !== ' ') return;
		if (e.repeat || btn.disabled || started || (e.pointerType === 'mouse' && e.button !== 0)) return;
		e.preventDefault();
		if (e.pointerId !== undefined) { try { btn.setPointerCapture(e.pointerId); } catch { /* fine */ } }
		started = performance.now();
		holds.add(cut);
		const step = () => { if (!alive()) return cut(); paint(Math.min(1, (performance.now() - started) / ms)); raf = requestAnimationFrame(step); };
		step();
		timer = setTimeout(() => { if (!alive()) return cut(); cut(); feedback.tap(); done(); }, ms);
	};
	btn.addEventListener('pointerdown', go);
	btn.addEventListener('keydown', go);
	btn.addEventListener('pointerup', early);
	btn.addEventListener('keyup', early);
	/* the finger slid off the key: the hold is over */
	btn.addEventListener('pointermove', (e) => {
		if (!started) return;
		const r = btn.getBoundingClientRect();
		if (e.clientX < r.left - 8 || e.clientX > r.right + 8 || e.clientY < r.top - 8 || e.clientY > r.bottom + 8) cut();
	});
	for (const ev of ['pointercancel', 'lostpointercapture', 'blur']) btn.addEventListener(ev, cut);
	btn.addEventListener('contextmenu', (e) => e.preventDefault()); /* a long press is the point, not a menu */
	btn.setAttribute('aria-description', 'Press and hold for ' + holdWords(ms));
	return btn;
}

/* ---------- Monitor ---------- */
const hoursText = (hh) => (hh > 100 ? '100+ h' : hh >= 10 ? Math.round(hh) + ' h' : hh.toFixed(1) + ' h');
const lastWords = (sec) => (sec > 0 && sec % 60 === 0 ? sec / 60 + ' min' : sec + ' s');
const lastSecWords = () => lastWords(settings.clipLastSec);
const clickWord = () => (touchScreen() ? 'tap' : 'click');

/** Stream and PC, scrolled to [focus] ("stream", "pc", "browser"); its Back returns where it was opened from. */
function openStream(focus) {
	if (view.name !== 'stream') view.streamFrom = view.name;
	view.streamFocus = focus || null;
	view.name = 'stream';
	render();
}

/** The back tip's kin: one slim line each, with its one action and a ✕ where it can be put away. */
function slimLine(text, action, onAction, close, kind = '') {
	return h('div.mo-slim' + kind, { role: 'status' }, h('span.grow', text),
		action ? h('button.mo-textkey', { type: 'button', onclick: onAction }, action) : null,
		close ? h('button.round.mo-slim-x', { type: 'button', 'aria-label': close[0], onclick: close[1] }, icon('close', 18)) : null);
}
function topLines() {
	const out = [];
	if (!standaloneApp() && !settings.installHintSeen && (isIOS() || installEvent)) {
		const done = () => { settings.installHintSeen = true; saveSettings(); render(); };
		out.push(slimLine(isIOS() ? 'Keep it on your Home Screen: Share, then Add to Home Screen. The saved sound of your clips stays safe there.'
			: 'Install it as an app: it opens on its own, and the saved sound of your clips stays safe.',
		installEvent ? 'Install' : null, async () => { try { await installEvent.prompt(); } catch { /* fine */ } installEvent = null; done(); }, ['Not now', done]));
	}
	if (state.obsClosed && state.link === 'connected')
		out.push(slimLine('OBS is closed on ' + (state.pc || 'the PC') + '. Lists and videos still work; listening and recording come back when OBS opens.'));
	const asks = state.canSendClipList && booth.available ? (booth.requests || []).length : 0;
	if (asks) out.push(slimLine(asks === 1 ? '1 video asked for' : asks + ' videos asked for', 'Look', () => { view.name = 'recordings'; render(); }, null, '.amber'));
	return out;
}

/** The OBS recording, no card: its state as a pill, the time big, one line, and a round Stop that acts only when held (or Start). */
function recBlock() {
	const known = !!state.status, s = state.status || {};
	const lost = state.link !== 'connected', closed = state.obsClosed && !lost;
	const isStopping = !!stopping.at && s.recActive && !lost;
	const secs = (ms) => (ms < 60000 ? Math.round(ms / 1000) + '\u00a0s' : Math.round(ms / 60000) + '\u00a0min');
	const [label, kind] = closed ? ['OBS CLOSED', 'off'] : !known ? ['Waiting', 'off'] : lost ? ['Offline', 'amber'] : isStopping ? ['Stopping…', 'amber']
		: !s.recActive ? ['STOPPED', 'off'] : s.recPaused ? ['PAUSED', 'amber'] : ['REC', 'rec'];
	const dot = known && !closed && (s.recActive || lost) ? h('span.dot') : null;
	const textKey = (t, onclick) => h('button.mo-textkey', { type: 'button', onclick }, t);
	let line;
	if (closed) line = h('div.mo-recline', 'Nothing is recorded until OBS opens on ' + (state.pc || 'the PC'));
	else if (!known) line = h('div.mo-recline', 'Waiting for OBS to say whether it is recording');
	else if (lost) line = h('div.mo-recline.amber', bind(h('span'), () => (s.recActive ? 'Last seen recording' : 'Last seen stopped') + ' · no connection for ' + secs(Date.now() - (state.lostAt || Date.now()))),
		textKey('What to do', () => { view.help = 'offline'; render(); }));
	else if (isStopping) line = h('div.mo-recline', 'Asking OBS to stop and save ' + (s.file ? fileBase(s.file) : 'the recording') + '…');
	else if (s.recActive) line = h('div.mo-recline', { title: s.file || '' }, 'Started ' + clockText(Date.now() - nowFileTimeMs()) + ' · ' + (state.canControl ? 'hold Stop to end it' : 'another device controls it'));
	else if (state.lastStop && state.lastStop.lengthMs) {
		const last = state.lastStop;
		line = h('div.mo-recline.ok', h('span', 'Stopped at ' + tc(last.lengthMs) + (last.file ? ' · saved as ' + fileBase(last.file) : ' · saved on the PC')),
			last.file && obsRecordings().some((o) => o.file === last.file) ? textKey('Open session', () => openSession(last.file)) : null);
	} else line = h('div.mo-recline', 'OBS recording · next: ' + (s.nextName || '–'));
	const running = known && s.recActive && !lost && !closed;
	let key;
	/* with OBS closed the PC app says nobody controls; that isn't known, so the switched-off Start key shows instead */
	if (!state.canControl && !closed) key = h('span.mo-lock', { role: 'img', 'aria-label': 'Another device controls the recording' }, icon('lock', 26));
	else if (s.recActive && !closed) {
		const ring = h('span.mo-ring', { 'aria-hidden': 'true' });
		const stop = h('button.mo-stop', { type: 'button', 'aria-label': 'Hold to stop recording', disabled: lost || isStopping }, ring, icon('stop', 30));
		holdKey(stop, settings.holdMs, 'Hold to stop recording', stopRecording, (p) => ring.style.setProperty('--p', p * 360 + 'deg'));
		key = [s.recPaused ? h('button.round.mo-resume', { type: 'button', 'aria-label': 'Resume recording', disabled: lost, onclick: () => act('record.resume') }, icon('play', 22)) : null, stop];
	} else key = h('button.mo-start', { type: 'button', 'aria-label': 'Start recording', disabled: lost || !known || closed, onclick: () => act('record.start') }, icon('rec', 30));
	return h('section.mo-rec', { 'aria-label': 'OBS recording' },
		h('div.grow',
			h('span.mo-pill.' + kind, dot, label),
			/* OBS closed: the last figure it sent isn't a time of anything now */
			closed ? h('div.mo-time.muted', { 'aria-label': 'No recording time while OBS is closed' }, '–') : known ? bind(h('div.mo-time' + (running ? '' : '.muted')), () => tc(nowFileTimeMs())) : h('div.mo-time.muted', '–:–:–'),
			line),
		h('div.mo-reckeys', key));
}

/* The session's sound as it arrives, one peak a second of session time, for the strip: the newest ten minutes are
 * drawn from it; what came before this page opened is read from the saved sound (Wave). */
const liveEnv = {
	file: '', bins: new Map(),
	note(file, sessMs, peak) {
		if (!file) return;
		if (file !== this.file) { this.file = file; this.bins.clear(); }
		const k = Math.floor(sessMs / 1000);
		if (!(this.bins.get(k) >= peak)) this.bins.set(k, peak);
		if (this.bins.size > 1200) for (const b of [...this.bins.keys()].slice(0, 200)) this.bins.delete(b);
	},
	peak(file, t0, t1) {
		if (file !== this.file) return null;
		let best = null;
		for (let k = Math.floor(t0 / 1000); k * 1000 < t1; k++) { const v = this.bins.get(k); if (v != null && (best === null || v > best)) best = v; }
		return best;
	},
};
const STRIP_MS = 10 * 60000;
/** Finished clips in the strip's ten minutes and the running one growing to now, as shares of its width. */
function stripMarks(r, now) {
	const start = now - STRIP_MS, f = (t) => Math.max(0, Math.min(1, (t - start) / STRIP_MS));
	const out = (r ? r.clips : []).filter((c) => c.endMs > start && c.startMs < now).map((c) => ({ id: c.id, n: c.number || 0, from: f(c.startMs), to: f(c.endMs), running: false, c }));
	if (state.clipStart !== null && r) out.push({ id: 'running', n: (state.clipName || nextClip()).number, from: f(state.clipStart), to: 1, running: true });
	return out;
}
let stripReadAt = 0;
/** The last ten minutes of this session's sound in this browser, its newest edge at the right; clips lit with their number. Tap one to play it. */
function soundStrip() {
	const r = sessionEntry();
	const canvas = h('canvas.mo-wave', { role: 'img', 'aria-label': 'Sound of the last 10 minutes' });
	const nums = h('div.mo-nums');
	const left = h('span'), right = h('span');
	const foot = h('div.mo-stripfoot', left, right);
	/* the saved sound from before this page opened, read quietly once in a while */
	/* only once there is an audio context (a click made it): reading must not make one at page load */
	if (r && audio.ctx && Date.now() - stripReadAt > 30000 && !view.edit) { stripReadAt = Date.now(); try { Promise.resolve(Wave.loadAll(r.file, () => (view.name === 'monitor' ? heardMs() : null), () => {})).catch(() => {}); } catch { /* no audio here */ } }
	const play = (m) => {
		const x = sessionEntry(), c = x && x.clips.find((q) => q.id === m.id);
		if (!c) return;
		const key = clipKey(x, c);
		if (player.key === key && !player.paused) player.stop(); else player.play(key, x.file, c.startMs, c.endMs, c.startMs, c.skips);
	};
	let marks = [], sig = '', drawnAt = 0;
	const draw = () => {
		const x = sessionEntry(), now = session ? heardMs() : 0;
		marks = stripMarks(x, now);
		const pen = canvasPen(canvas);
		if (!pen) return;
		const { g, w, h: hh } = pen, mid = hh / 2, bar = barMeasure(), step = bar.pitch, n = bar.count(w), start = now - STRIP_MS;
		const vals = new Array(n).fill(null);
		let liveTop = 0;
		if (x && now > 0) for (let k = 0; k < n; k++) {
			const t0 = start + (STRIP_MS * k) / n, t1 = start + (STRIP_MS * (k + 1)) / n;
			if (t1 <= 0) continue;
			const lv = liveEnv.peak(x.file, Math.max(0, t0), t1);
			if (lv != null) { vals[k] = { live: lv }; liveTop = Math.max(liveTop, lv); continue; }
			const wv = Wave.bar(x.file, Math.max(0, t0), t1);
			if (wv != null) vals[k] = { v: Math.min(1, wv / Wave.scale(x.file)) };
		}
		const has = vals.some((v) => v);
		const ink = (name) => tokenColour(name);
		for (const m of marks) { g.globalAlpha = m.running ? 0.32 : 0.18; g.fillStyle = ink('--blue'); roundRect(g, m.from * w, 0, Math.max(4, (m.to - m.from) * w), hh, 8); }
		g.globalAlpha = 1;
		if (!has) { g.fillStyle = ink('--waveform'); g.fillRect(0, mid - 1, w, 2); }
		else for (let k = 0; k < n; k++) {
			const v = vals[k];
			if (!v) continue;
			const a = v.live != null ? v.live / Math.max(0.1, liveTop) : v.v;
			const fx = (k * step) / w, m = marks.find((q) => fx >= q.from && fx <= q.to);
			g.fillStyle = ink(!m ? '--waveform' : m.running ? '--text' : '--blue');
			soundBar(g, k * step, mid, Math.max(0.04, Math.min(1, a)) * hh, bar);
		}
		left.textContent = has ? '10 min ago' : 'No sound yet';
		right.textContent = has ? 'now' : '';
		canvas.setAttribute('aria-label', !has ? 'Sound of the last 10 minutes: no sound yet' : 'Sound of the last 10 minutes' + (marks.length ? ', clips ' + marks.map((m) => m.n + (m.running ? ' running' : '')).join(', ') : ', no clips in it'));
		/* the numbers over their clips: buttons, so a keyboard can play them too */
		const s2 = marks.map((m) => m.id + ':' + m.n + ':' + Math.round(((m.from + m.to) / 2) * w)).join();
		if (s2 !== sig) {
			sig = s2;
			nums.replaceChildren(...marks.map((m) => {
				const at = Math.max(0, Math.min(w - 24, ((m.from + m.to) / 2) * w - 12));
				return m.running ? h('span.mo-num.running', { style: { left: at + 'px' }, 'aria-hidden': 'true' }, String(m.n))
					: h('button.mo-num', { type: 'button', style: { left: at + 'px' }, 'aria-label': 'Play clip ' + m.n, 'data-key': 'strip-' + m.id, onclick: () => play(m) }, String(m.n));
			}));
		}
	};
	canvas.addEventListener('click', (e) => {
		const b = canvas.getBoundingClientRect(), fx = (e.clientX - b.left) / b.width, slop = 16 / b.width;
		const done = marks.filter((m) => !m.running);
		const hit = done.find((m) => fx >= m.from && fx <= m.to) || done.map((m) => [m, Math.min(Math.abs(fx - m.from), Math.abs(fx - m.to))]).filter((q) => q[1] <= slop).sort((a, b2) => a[1] - b2[1]).map((q) => q[0])[0];
		if (hit) play(hit);
	});
	requestAnimationFrame(() => { draw(); drawnAt = Date.now(); });
	live.push([canvas, null, () => { if (Date.now() - drawnAt >= 1000 && canvas.isConnected) { drawnAt = Date.now(); draw(); } }]);
	return h('section.mo-strip', { 'aria-label': 'Sound of the last 10 minutes' }, nums, canvas, foot);
}

/** Four equal quiet cells, each opening Stream and PC at its group: colour only past today's limits, quiet while the connection is lost. */
function factsRow() {
	const S = () => state.status || {};
	const lost = () => state.link !== 'connected';
	const free = () => (deviceSpace.quota ? deviceSpace.quota - deviceSpace.used : null);
	const cells = [
		['Stream', 'stream', () => (!state.status ? '–' : S().streamActive ? playTime(S().streamDurationMs) : 'Off air'), () => null, () => null, true],
		['Dropped', 'stream', () => (S().streamActive ? String(S().dropped) : '–'), () => (dropsHot() ? 'amber' : null), () => (dropsHot() ? dropsLastMinute() + ' last minute' : null), true],
		['PC disk', 'pc', () => { const hh = diskHoursLeft(S()); return hh === null ? '–' : hoursText(hh); },
			() => { const hh = diskHoursLeft(S()); return hh !== null && hh < settings.diskHours ? 'amber' : null; }, () => { const hh = diskHoursLeft(S()); return hh !== null && hh < settings.diskHours ? 'Nearly full' : null; }, true],
		/* read in this browser, so it stays live without a connection */
		['Saved here', 'browser', () => mb(deviceSpace.used), () => { const f = free(); return f === null ? null : f < 300 * 1048576 ? 'rec' : f < 1073741824 ? 'amber' : null; },
			() => { const f = free(); return f === null ? null : f < 300 * 1048576 ? 'Almost full' : f < 1073741824 ? 'Running low' : null; }, false],
	];
	return h('div.mo-facts', { role: 'group', 'aria-label': 'Stream and PC' }, cells.map(([label, group, value, look, words, pc]) => {
		const v = h('span.mo-fact-v'), wd = h('span.mo-fact-w');
		const el = h('button.mo-fact', { type: 'button', 'data-key': 'fact-' + label, onclick: () => openStream(group) }, h('span.mo-fact-l', label), ' ', v, ' ', wd);
		const paint = () => {
			/* OBS closed: what only OBS knows isn't known */
			const shut = pc && state.obsClosed && !lost(), q = pc && lost(), t = q || shut ? null : look(), w = q || shut ? null : words();
			v.textContent = shut ? '–' : value();
			el.className = 'mo-fact' + (q ? ' quiet' : t ? ' ' + t : '');
			wd.textContent = w || '';
			wd.hidden = !w;
			el.setAttribute('aria-label', label + ' ' + v.textContent + (w ? ', ' + w : '') + '. Open Stream and PC');
		};
		paint();
		live.push([el, null, paint]);
		return el;
	}));
}

/** The newest clips as tiles: the picture plays or stops; the words open Clip info, or offer Add note when there is none. */
function latestClips() {
	const all = recordings.flatMap((x) => x.clips.map((c) => [x, c])).sort((a, b) => (b[1].createdAt || b[0].startedAt) - (a[1].createdAt || a[0].startedAt)).slice(0, 8);
	const playingAny = all.some(([x, c]) => player.key === clipKey(x, c) && !player.paused);
	const tile = ([x, c]) => {
		const key = clipKey(x, c), playing = player.key === key && !player.paused;
		const pic = h('canvas.mo-tilewave', { 'aria-hidden': 'true' });
		requestAnimationFrame(() => {
			const pen = canvasPen(pic);
			if (!pen) return;
			const { g, w, h: hh } = pen, bar = barMeasure(), n = bar.count(w), left = bar.left(w, n), span = Math.max(1, c.endMs - c.startMs);
			g.fillStyle = tokenColour(playing ? '--on-blue' : '--on-blue-tint');
			let any = false;
			for (let k = 0; k < n; k++) {
				const v = Wave.bar(x.file, c.startMs + (span * k) / n, c.startMs + (span * (k + 1)) / n);
				if (v == null) continue;
				any = true;
				soundBar(g, left + k * bar.pitch, hh / 2, Math.max(0.1, Math.min(1, v / Wave.scale(x.file))) * hh, bar);
			}
			/* no sound known: a quiet line, never made-up bars */
			if (!any) { g.globalAlpha = 0.5; g.fillRect(0, hh / 2 - 1, w, 2); }
		});
		const tag = (c.tags || [])[0];
		const name = shortName(c) + ' · ' + clipClock(x, c);
		const info = () => { view.sheet = { clip: key }; view.sheetMode = 'clip'; render(); };
		return h('div.mo-tile' + (playing ? '.playing' : ''),
			h('button.mo-tilepic', { type: 'button', 'data-key': 'tile-play:' + cssId(c.id), 'aria-label': (playing ? 'Stop ' : 'Play ') + clipName(c, x) + '. ' + (c.number ? c.number + ', ' : '') + clipLength(keptMs(c)),
				onclick: () => (playing ? player.stop() : player.play(key, x.file, c.startMs, c.endMs, c.startMs, c.skips)) },
			pic, c.number ? h('span.mo-tilenum', String(c.number)) : null, ' ', playing ? h('span.mo-tilestop', icon('stop', 26)) : null, h('span.mo-tilelen', clipLength(keptMs(c)))),
			c.note ? h('button.mo-tiletext', { type: 'button', 'aria-label': 'Clip info, ' + clipName(c, x), onclick: info }, h('span.mo-tilenote', c.note))
				: h('button.mo-tiletext.add', { type: 'button', 'data-key': 'add-note:' + cssId(c.id), 'aria-label': 'Add note to ' + shortName(c), onclick: () => openNote(key, 'monitor', 'add-note:' + cssId(c.id)) }, h('span.mo-tilenote', 'Add note')),
			h('button.mo-tilemeta', { type: 'button', 'aria-label': 'Clip info, ' + (tag ? tagLabel(tag) + ', ' + clipName(c, x) : name), onclick: info }, tag && !ownName(c) ? tagLabel(tag) : name));
	};
	return h('section.mo-latest', { 'aria-labelledby': 'mo-latest-t' },
		h('div.mo-head', h('h2#mo-latest-t', 'Latest clips'), h('button.mo-textkey', { type: 'button', onclick: () => { view.name = 'recordings'; render(); } }, 'See all')),
		all.length ? h('div.mo-tiles', all.map(tile)) : h('p.mo-empty', 'Clips you make show here. ' + (touchScreen() ? 'Tap' : 'Click') + ' Start clip at a good moment, or hold it for 1 second to save the last ' + lastSecWords() + '.'),
		playingAny && settings.duckPct ? h('div.mo-duck', { role: 'status' }, 'Live mix lowered ' + settings.duckPct + '%') : null);
}

/** Whether the sound has come on this connection, so the network can be judged; until then, and while lost, no figure. */
const netKnown = () => state.link === 'connected' && audio.measured;
function networkLine() {
	const drops = audio.dropoutsLastMinute(), lat = state.latencyMs;
	if (!netKnown()) return ['Network –', ''];
	if (drops === 0 && lat < 150) return ['Network good · about ' + (audio.delayMs() + lat) + ' ms behind', 'ok'];
	if (drops <= 3) return ['Network weak · ' + drops + ' dropout' + (drops === 1 ? '' : 's') + ' in the last minute', 'amber'];
	return ['Network poor · audio keeps breaking up. Move closer to the router, or use a cable.', 'rec'];
}

/** Volume, inside Listen while it's on: 50% snaps to the mix as sent, a double click resets it, above it shows as a boost. */
function volumeControls() {
	const pct = settings.volumePct;
	const vol = h('input', { type: 'range', min: 1, max: 100, step: 1, value: pct, 'aria-label': 'Volume here', 'aria-valuetext': Loudness.describe(pct) });
	const volLabel = h('span.vol-value');
	const hint = h('div.small.vol-hint');
	const resetVol = h('button.mo-textkey.vol-reset', { type: 'button', onclick: () => { audio.setVolume(Loudness.AS_SENT); saveSettings(); feedback.detent(); render(); } }, 'As set in OBS');
	const show = (p) => {
		const boost = p > Loudness.AS_SENT;
		for (const x of [vol, volLabel, hint]) x.classList.toggle('boost', boost);
		volLabel.textContent = Loudness.label(p);
		vol.setAttribute('aria-valuetext', Loudness.describe(p));
		hint.textContent = Loudness.describe(p);
		/* at the mix as sent the scale says so: the reset keeps its room but isn't drawn, the words take none */
		resetVol.disabled = p === Loudness.AS_SENT;
		resetVol.classList.toggle('quiet', p === Loudness.AS_SENT);
		hint.hidden = p === Loudness.AS_SENT;
	};
	show(pct);
	let lastVol = pct;
	vol.addEventListener('input', () => {
		let p = Number(vol.value);
		if (Math.abs(p - Loudness.AS_SENT) <= 1) { p = Loudness.AS_SENT; vol.value = p; }
		if (p !== lastVol && (p === Loudness.AS_SENT || (lastVol - Loudness.AS_SENT) * (p - Loudness.AS_SENT) < 0)) feedback.detent();
		lastVol = p;
		audio.setVolume(p);
		show(p);
	});
	vol.addEventListener('change', saveSettings);
	vol.addEventListener('dblclick', () => { audio.setVolume(Loudness.AS_SENT); saveSettings(); feedback.tap(); render(); });
	vol.setAttribute('aria-description', touchScreen() ? 'Use As set in OBS to go back to the mix as OBS sends it' : 'Double-click for as set in OBS');
	const net = h('div.mo-net');
	const paintNet = () => { const [t, k] = networkLine(); if (net.textContent !== t) net.textContent = t; net.className = 'mo-net' + (k ? ' ' + k : ''); };
	paintNet();
	live.push([net, null, paintNet]);
	return h('div.vol-block', { role: 'group', 'aria-label': 'Volume here' },
		h('div.vol-head', icon('volume', 18), h('span.grow.small', 'Volume here'), resetVol, volLabel),
		vol, h('div.vol-scale', { 'aria-hidden': 'true' }, Loudness.marks.map((m, k) => h('span' + (k === 2 ? '.mid' : ''), m))), hint, net);
}

/** One row of the switches card: icon, name with a line under it, the switch; the whole row flips it. */
function switchLine(ic, label, on, flip, sub, o = {}) {
	return h('button.mo-switch', { type: 'button', role: 'switch', 'aria-checked': String(on), 'aria-label': label, disabled: !!o.off, 'data-key': 'sw-' + label, onclick: flip },
		h('span.mo-swicon', icon(ic, 22)), h('span.grow.mo-swtext', h('span.mo-swname', label), sub), h('span.switch', { 'aria-checked': String(on), 'aria-hidden': 'true' }));
}
/** One card of switches with hairlines: Listen (the level, volume and network inside it while on), Live picture, Save sound to this browser. */
function switchesCard() {
	const lost = state.link !== 'connected', closed = state.obsClosed && !lost;
	const sub = bind(h('span.mo-swsub'), () => (lost && state.listening ? 'Paused until the connection is back' : closed ? 'Comes back when OBS opens'
		: state.listening ? (audio.receiving() ? 'This browser · peak ' + dbText(Math.max(meters.db[0], meters.db[1])) : 'No sound arriving') : 'Off'));
	const on = state.listening && !lost && !closed;
	const parts = [switchLine('head', 'Listen', state.listening, () => (state.listening ? audio.stop() : audio.start()), sub, { off: closed })];
	if (on) {
		const why = h('button.mo-textkey.help-link', { type: 'button', hidden: true, onclick: () => { view.help = 'sound'; render(); } }, 'Why is there no sound?');
		live.push([why, null, () => { why.hidden = audio.receiving(); }]);
		parts.push(h('div.mo-inside', meterBlock(false), volumeControls(), why));
	}
	parts.push(h('hr.mo-rule'));
	const vsub = h('span.mo-swsub', state.video && lost ? 'Paused until the connection is back' : state.video ? 'On · 640×360, to check framing. It never delays the audio.'
		: video.supported ? 'Off · about 540 MB an hour while on' : 'This browser can’t show the live picture');
	parts.push(switchLine('video', 'Live picture', state.video, () => (state.video ? video.stop() : video.start()), vsub, { off: lost || (!video.supported && !state.video) }));
	if (state.video && !lost) {
		const el = h('video', { muted: true, playsinline: true, autoplay: true, 'aria-label': 'Live output from OBS' });
		el.muted = true;
		video.attach(el);
		parts.push(h('div.mo-picture', el));
	} else video.attach(null);
	const s = state.status || {};
	if (!lost && s.recActive && s.file) {
		const want = syncWanted(s.file);
		parts.push(h('hr.mo-rule'), switchLine('sync', 'Save sound to this browser', want, () => wantSync(s.file, !want),
			h('span.mo-swsub', want ? 'This recording, as soon as OBS stops it' : 'Off for this recording · the sound stays on the PC')));
	}
	return h('section.mo-switches', { 'aria-label': 'Listen and picture' }, parts);
}

/* ---------- the clip dock ---------- */
/* Start and End share one place: an End from the same key within 700 ms of its Start is a shaky double click, not an End */
const END_GUARD_MS = 700;
const startTap = { at: 0, src: '' };
/* and the other way round: a Start from the place that just ended a clip, within 700 ms, is the same shaky double click */
const endTap = { at: 0, src: '' };
/** Start clip or End, from [src] (the button on Monitor, Stage mode, Space). */
function clipKeyPress(src, at) {
	if (state.clipStart === null) {
		if (!canStartClip() || (endTap.src === src && performance.now() - endTap.at < END_GUARD_MS)) return;
		startClip(at);
		startTap.at = performance.now(); startTap.src = src;
		if (src === 'stage') feedback.buzz([30]);
		return;
	}
	if (startTap.src === src && performance.now() - startTap.at < END_GUARD_MS) return;
	startTap.at = 0; startTap.src = '';
	endTap.at = performance.now(); endTap.src = src;
	endClip();
	if (src === 'stage') feedback.buzz([30, 60, 30]);
	render();
}
const cancelUndoable = () => !!(undoing && undoing.kind === 'cancel');
function runUndo() { const u = undoing; if (!u) return; clearTimeout(undoTimer); undoing = null; u.undo(); render(); }
/** The one line beside Start clip and its one action, the first that fits, or null when there is nothing to say. */
function dockLine() {
	const r = sessionEntry(), running = state.clipStart !== null;
	const lost = state.link === 'lost', connected = state.link === 'connected';
	if (running && reminder.showing) return { text: () => 'Still clipping? ' + Math.floor(runningClipMs() / 60000) + ' min so far', act: ['Keep going', keepClipping], amber: true, role: 'alert' };
	if (running) return noVideo() ? { text: runningSoundOnly, act: ['Cancel', cancelClip], amber: true }
		: { text: () => nextClipName() + ' started at ' + clockAt(r, state.clipStart), act: ['Cancel', cancelClip] };
	if (cancelUndoable()) return { text: () => 'Clip cancelled', act: ['Undo', runUndo] };
	if (state.noteFor) {
		const rec = recordings.find((x) => x.file === state.noteFor.file), c = rec && rec.clips.find((x) => x.id === state.noteFor.id);
		if (c) return { text: () => shortName(c) + ' saved · ' + clipLength(keptMs(c)), act: ['Add note', () => openNote(clipKey(rec, c), 'monitor', 'add-note')], note: true };
		state.noteFor = null;
	}
	/* why the keys are off stands before the line about the last clip */
	if (clipEmpty()) return { text: emptyWords, act: listenHelps() ? ['Listen', () => audio.start()] : null, amber: true };
	if (freshSaved()) return { text: () => freshSaved() };
	if (lost) return { text: () => 'No connection to ' + (state.pc || 'the PC') + '. Your clips are safe here.', amber: true };
	if (!connected) return { text: () => 'Not connected. Clips start once this browser is connected.' };
	if (state.obsClosed) return { text: () => 'OBS is closed. Clipping comes back when OBS opens.' };
	if (!session) return { text: () => 'Waiting for OBS' };
	if (noVideo()) return { text: soundOnlyWords, amber: true };
	return null;
}
/* ---------- the Start clip button: a tap starts a clip, held for a second it is Clip that ---------- */
const CLIP_HOLD_MS = 1000;
/** The press under way, kept outside the page so a rebuild in the middle of it changes nothing: {src, at, ...}. */
let clipPress = null;
let clipPressEnded = -1e9;
function clipPressStart(src, e) {
	if (clipPress || state.clipStart !== null || !(canStartClip() || canClipLast())) return;
	const main = $('.main');
	clipPress = { src, at: Math.max(0, heardMs()), since: performance.now(), ring: canClipLast(), id: e.pointerId, key: e.key, x: e.clientX, y: e.clientY, scroll: main ? main.scrollTop : 0, done: false };
	clipPress.cut = () => clipPressEnd(false);
	holds.add(clipPress.cut);
	clipPress.timer = setTimeout(() => {
		const p = clipPress;
		if (!p || view.name !== (p.src === 'stage' ? 'stage' : 'monitor') || !canClipLast()) return;
		p.done = true;
		feedback.buzz([30]);
		clipPressPaint();
		clipLast();
	}, CLIP_HOLD_MS);
	clipPressPaint();
}
/** The press is over; [tap]: let go on the button, so it starts a clip unless the hold has done its work. */
function clipPressEnd(tap) {
	const p = clipPress;
	if (!p) return;
	clipPress = null;
	clipPressEnded = performance.now();
	clearTimeout(p.timer);
	holds.delete(p.cut);
	clipPressPaint();
	if (tap && !p.done) clipKeyPress(p.src, p.at);
}
/** The outline that fills round the button while it is held, also on a button built in the middle of the hold. */
function clipPressPaint(el = document.querySelector('[data-hold]')) {
	if (!el) return;
	const p = clipPress, on = !!(p && p.ring && !p.done);
	el.classList.toggle('holding', on);
	el.style.setProperty('--held', on ? -(performance.now() - p.since) + 'ms' : '0ms');
}
/** What makes [el] the Start clip or End button of [src]: the press, the keys, and a plain activation (a screen reader's). */
function clipHold(el, src) {
	const ring = h('span.hold-ring', { 'aria-hidden': 'true' });
	ring.innerHTML = '<svg><rect width="100%" height="100%" pathLength="100"/></svg>';
	el.append(ring);
	el.dataset.hold = src;
	el.addEventListener('pointerdown', (e) => { if (e.button === 0) clipPressStart(src, e); });
	el.addEventListener('keydown', (e) => {
		if (e.key !== 'Enter' && e.key !== ' ') return;
		if (state.clipStart !== null) { if (e.repeat) e.preventDefault(); return; } /* End is a plain key, once */
		e.preventDefault();
		if (!e.repeat) clipPressStart(src, e);
	});
	/* the click a finger or key ends in has been dealt with */
	el.addEventListener('click', () => { if (!clipPress && performance.now() - clipPressEnded > 500) clipKeyPress(src); });
	el.addEventListener('contextmenu', (e) => e.preventDefault()); /* a long press is the point, not a menu */
	clipPressPaint(el);
	return el;
}
const onClipButton = (e) => {
	const el = document.querySelector('[data-hold]');
	if (!el) return false;
	const r = el.getBoundingClientRect();
	return e.clientX >= r.left - 8 && e.clientX <= r.right + 8 && e.clientY >= r.top - 8 && e.clientY <= r.bottom + 8;
};
addEventListener('pointermove', (e) => { if (clipPress && e.pointerId === clipPress.id && !onClipButton(e)) clipPressEnd(false); });
addEventListener('pointerup', (e) => { if (clipPress && e.pointerId === clipPress.id) clipPressEnd(onClipButton(e)); });
addEventListener('pointercancel', (e) => { if (clipPress && e.pointerId === clipPress.id) clipPressEnd(false); });
addEventListener('keyup', (e) => { if (clipPress && e.key === clipPress.key) { e.preventDefault(); clipPressEnd(true); } });
addEventListener('wheel', () => clipPressEnd(false), { passive: true });
document.addEventListener('scroll', (e) => { if (clipPress && e.target.classList && e.target.classList.contains('main') && Math.abs(e.target.scrollTop - clipPress.scroll) > 2) clipPressEnd(false); }, true);
const holdSub = () => 'Hold: last ' + lastSecWords();
/**
 * The floating Start clip button, bottom right of the page, with a small line beside it when there is something to say.
 * Screen readers get Clip that as a key of its own.
 */
function clipFloat() {
	const d = dockLine(), running = state.clipStart !== null;
	let pill = null;
	if (d) {
		pill = h('div.status-line.mo-dockline' + (d.amber ? '.amber' : '') + (d.note ? '.note-timing' : ''),
			bind(h('span.grow', { role: d.role || 'status' }), d.text),
			d.act ? h('button.mo-textkey', { type: 'button', 'data-key': d.note ? 'add-note' : 'dock-' + d.act[0].toLowerCase().replace(/ /g, '-'), onclick: d.act[1] }, d.act[0]) : null);
		if (d.note) pill.style.setProperty('--note-left', Math.max(0, 60000 - (Date.now() - (state.noteFor.at || Date.now()))) + 'ms');
	}
	let key, last = null;
	if (running) {
		key = h('button.mo-fab.running', { type: 'button', 'data-key': 'clip' }, icon('stop', 24), bind(h('span'), () => 'End ' + playTime(runningClipMs())));
		const endName = () => key.setAttribute('aria-label', 'End ' + playTime(runningClipMs()) + ', end the clip');
		live.push([key, null, endName]);
		endName();
		clipHold(key, 'dock');
	} else {
		const name = () => (canStartClip() ? 'Start clip' : clipEmpty() ? 'Start clip, ' + emptyWords() : 'Start clip, ' + clipBlockedWhy().replace(/^No/, 'no').replace(/^OBS is/, 'OBS is').replace(/^Waiting/, 'waiting'));
		key = h('button.mo-fab', { type: 'button', 'data-key': 'clip' }, icon('cut', 24), h('span.mo-ct', h('b', 'Start clip'), ' ', h('small', holdSub())));
		clipHold(key, 'dock');
		last = h('button.mo-clipthat', { type: 'button', 'data-key': 'clip-last', onclick: clipLast }, 'Clip that, last ' + lastSecWords());
		/* the session needs two seconds of sound first: it looks again each tick until it can act. Off only when neither can */
		const look = () => {
			const c = canClipLast(), s = canStartClip();
			last.disabled = !c;
			key.disabled = !s && !c;
			key.setAttribute('aria-disabled', String(!s));
			for (const [el, words] of [[key, name()], [last, clipLastName()]]) if (el.getAttribute('aria-label') !== words) el.setAttribute('aria-label', words);
		};
		look();
		live.push([key, null, look]);
	}
	return h('div.mo-float-at', h('section.mo-float', { 'aria-label': 'Clips' }, pill, last, key));
}

/* ---------- Monitor while not connected: the last PC, Connect again, the four steps folded once a PC was used ---------- */
/** Not connected now, and not lost either: Monitor is the connect page, with its boxes (Name, Waiting for Allow, Booth PIN) over it. */
const notConnectedNow = () => /^(connecting|naming|pending|refused)$/.test(state.link);
function notConnected() {
	const busy = state.link === 'connecting', waiting = state.link === 'pending', naming = state.link === 'naming';
	/* the four steps are open until a PC has been used */
	const open = view.stepsOpen === undefined ? !settings.lastPc : view.stepsOpen === true;
	/* the PIN's own words stand in its box, not twice */
	const why = state.errorCode === 'cancelled' ? 'You stopped connecting. Connect again when someone at the PC is ready to press Allow.' : /^pin_/.test(state.errorCode || '') ? '' : state.error;
	const after = !state.askAgain ? '' : state.errorCode === 'denied' ? 'This page asks again in a minute.' : 'This page tries again by itself in a moment.';
	const step = (n, title, text) => h('li', h('span.mo-stepn', n), h('span', h('b', title), h('span.small', text)));
	return [h('h1.sr', 'Monitor, not connected'),
		h('section.mo-off', { 'aria-label': 'Not connected' },
			h('span.mo-offpic', { 'aria-hidden': 'true' }, icon('pc', 64)),
			h('h2.mo-offname', pcHere()),
			h('div.mo-offsub', busy ? 'Connecting…' : waiting ? 'Waiting for Allow in OBS' : settings.lastPc ? 'The last PC this browser used' : 'The PC this page comes from'),
			waiting ? h('button.btn.primary.mo-offgo', { type: 'button', onclick: () => { view.waitHidden = false; render(); } }, icon('power', 22), 'Waiting for Allow…')
				: h('button.btn.primary.mo-offgo', { type: 'button', disabled: busy || naming, onclick: connectNow }, icon('power', 22), busy ? 'Connecting…' : settings.lastPc ? 'Connect again' : 'Connect'),
			busy ? h('button.mo-textkey', { type: 'button', 'data-key': 'connect-cancel', onclick: cancelConnecting }, 'Cancel') : null,
			!busy && !waiting && why ? h('div.mo-offerr', { role: 'alert' }, why, after ? h('small', after) : null) : null,
			h('div.mo-fold',
				h('button.mo-foldhead', { type: 'button', 'aria-expanded': String(open), onclick: () => { view.stepsOpen = !open; render(); } },
					icon('info', 22), h('span.grow', h('b', 'First time here?'), h('span.small', 'Four steps to get connected')), icon('chevDown', 22)),
				open ? h('ol.mo-steps',
					step('1', 'Open OBS on the PC', 'The OBS Director plugin has to be installed there.'),
					step('2', 'Use the same network', 'This device and the PC need to be on the same network.'),
					step('3', 'Allow this browser', 'The first time, OBS asks whether to let this browser in. Click Allow on the PC.'),
					step('4', 'Listen and mark clips', 'Turn on Listen to hear the mix. ' + (touchScreen() ? 'Tap' : 'Click') + ' Start clip at a good moment, and End when it’s over.')) : null),
			h('div.mo-offname-row', h('span.grow', 'Shows in OBS as ', h('b', settings.deviceName)), h('button.mo-textkey', { type: 'button', 'data-key': 'change-name', onclick: () => { view.renaming = true; render(); } }, 'Change name')),
			h('p.mo-offstill', 'Your recordings and clips are still here.'),
			h('button.mo-textkey', { type: 'button', onclick: () => { view.name = 'recordings'; render(); } }, 'Open Recordings'))];
}

function monitorPage() {
	if (notConnectedNow()) return notConnected();
	const sheet = view.sheet && !view.edit ? recordingSheet() : null;
	/* from 900 px: the recording across the top with the strip; left the latest clips, right the facts and switches */
	if (window.matchMedia('(min-width: 900px)').matches)
		return [h('h1.sr', 'Monitor'), topLines(), h('div.mo-top', recBlock(), soundStrip()),
			h('div.mo-grid', h('div.mo-col', latestClips()), h('div.mo-col', factsRow(), switchesCard())), sheet];
	/* a phone: the facts right under the strip, so the stream's health and Listen both show without scrolling */
	return [h('h1.sr', 'Monitor'), topLines(), recBlock(), soundStrip(), factsRow(), latestClips(), switchesCard(), sheet];
}

/* ---------- the desk chat, laid out like a messaging app ---------- */
const nameInks = ['blue', 'amber', 'ok', 'rec', 'purple', 'teal', 'orange'];
/** A name's colour index: one colour per name everywhere, whatever its capitals or spaces. */
function nameIndex(name) {
	let x = 0;
	for (const ch of String(name || '').trim().toLowerCase()) x = (x * 31 + ch.charCodeAt(0)) >>> 0;
	return x % nameInks.length;
}
const nameInk = (name) => `var(--${nameInks[nameIndex(name)]}-ink)`;
const initialOf = (name) => { const m = /[\p{L}\p{N}]/u.exec(String(name || '')); return m ? m[0].toUpperCase() : '?'; };
const chatDay = (at) => nearDay(at) || new Date(at).toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' });
/** The chat's own state between rebuilds: whether it keeps to the newest, how many of the others' lines were seen there, the unread
 * count as Desk opened (for the unread line), and the runs of marked clips opened with Show. */
const desk = { follow: true, seen: 0, open: false, unreadAt: 0, runs: new Set() };
/* the keyboard opening (the page gets shorter): the newest line stays in sight */
addEventListener('resize', () => { const l = $('#chat-list'); if (l && desk.follow) l.scrollTop = l.scrollHeight; });

/**
 * The desk chat (0.30, Q): a group chat with the OBS desk and everyone connected. A head with the initials of who has written here;
 * others on the left with their coloured name (not repeated within 5 minutes), this browser's on the right with ticks; a message
 * that didn't go has a red line under it to try again; events as quiet centred lines; alerts as amber cards with their real
 * actions; this browser's clips where they were made, runs of them folded into "4 clips marked · Show". Scrolled up while new
 * lines come, a key counts them. Enter sends with a keyboard (Shift+Enter a new line); on a touch screen Send sends.
 */
function deskPage() {
	const connected = state.link === 'connected';
	const press = pressWord();
	const hhmm = (t) => pad2(new Date(t).getHours()) + ':' + pad2(new Date(t).getMinutes());
	const others = (m) => !m.mine && m.kind !== 'note';
	/* this browser's clips go in where they were made: only clips since the chat's first line, so an empty chat doesn't fill with old clips */
	const from = state.desk.length ? Math.min(...state.desk.map((m) => m.at)) : Infinity;
	const rows = state.desk.map((m) => ({ m, at: m.at, id: m.id }));
	for (const r of recordings) for (const c of r.clips) if ((c.createdAt || 0) >= from) rows.push({ r, c, at: c.createdAt, id: 'clip:' + r.file + ':' + c.id });
	rows.sort((a, b) => a.at - b.at);
	const othersCount = state.desk.filter(others).length;
	const firstUnread = desk.unreadAt > 0 ? (rows.filter((x) => x.m && others(x.m)).slice(-desk.unreadAt)[0] || {}).id : null;
	const list = h('div.chat-list#chat-list', { role: 'log', 'aria-label': 'Desk chat' });
	if (!state.desk.length) list.append(h('div.chat-empty', 'No messages yet. Write to the volunteers at the OBS desk; everyone connected sees it.'));
	const clipLine = (r, c) => {
		const key = clipKey(r, c), playing = player.key === key && !player.paused;
		return h('div.chat-clip', h('button.chat-clipbtn', { type: 'button', 'data-key': 'dclip-' + cssId(c.id), 'aria-label': (playing ? 'Stop ' : 'Play ') + shortName(c) + ', ' + clipLength(keptMs(c)),
			onclick: () => { if (playing) player.stop(); else player.play(key, r.file, c.startMs, c.endMs, c.startMs, c.skips); render(); } },
		h('span.chat-clipplay', { 'aria-hidden': 'true' }, icon(playing ? 'stop' : 'play', 18)),
		h('span.grow', h('b', shortName(c)), h('small', [hhmm(c.createdAt), clipLength(keptMs(c)), c.pc].filter(Boolean).join(' · ')))));
	};
	let lastDay = '', prev = null;
	for (let i = 0; i < rows.length; i++) {
		const x = rows[i];
		const day = chatDay(x.at);
		if (day !== lastDay) { list.append(h('div.chat-day', h('span', day))); lastDay = day; prev = null; }
		if (x.c) {
			let j = i;
			while (j < rows.length && rows[j].c && chatDay(rows[j].at) === day) j++;
			const run = rows.slice(i, j);
			if (run.length >= 2 && !desk.runs.has(x.id)) {
				list.append(h('div.chat-run', h('button', { type: 'button', 'data-key': 'run-' + cssId(x.id), 'aria-label': 'Show the ' + run.length + ' clips', onclick: () => { desk.runs.add(x.id); render(); } },
					run.length + ' clips marked · ', h('b', 'Show'))));
				list.append(clipLine(run[run.length - 1].r, run[run.length - 1].c));
			} else run.forEach((y) => list.append(clipLine(y.r, y.c)));
			i = j - 1;
			prev = null;
			continue;
		}
		const m = x.m;
		if (x.id === firstUnread) list.append(h('div.chat-unread', h('span', desk.unreadAt === 1 ? '1 unread' : desk.unreadAt + ' unread')));
		if (m.kind === 'note') { list.append(h('div.chat-day.chat-note', h('span', hhmm(m.at) + '  ' + m.text))); prev = null; continue; }
		if (m.kind === 'alert') {
			const group = m.alert === 'drops' ? 'stream' : m.alert === 'disk' ? 'pc' : null;
			const start = m.offerStart && state.canControl;
			const key = (label, bright, run) => h('button.chat-akey' + (bright ? '.bright' : ''), { type: 'button', onclick: run }, label);
			list.append(h('div.chat-alert' + (m.severe ? '.severe' : ''), { role: 'note' },
				h('div.chat-ahead', icon('alert', 20), h('span.grow', h('b', m.from), h('span', m.text)), h('span.small', hhmm(m.at))),
				m.deskText || group || start ? h('div.chat-akeys',
					m.deskText ? key('Tell the desk', true, () => sendDesk(m.deskText)) : null,
					group ? key('Stream and PC', !m.deskText, () => openStream(group)) : null,
					start ? key('Start recording', !m.deskText && !group, () => act('record.start')) : null) : null));
			prev = null;
			continue;
		}
		const sender = m.desk ? '\u0000desk' : m.from;
		const p = prev && prev.m;
		const showName = !m.mine && !(p && !p.mine && !p.kind && (p.desk ? '\u0000desk' : p.from) === sender && m.at - p.at <= 300000);
		prev = x;
		const failed = m.state === 'failed';
		/* like a messaging app: one grey tick on its way, two grey at the desk, two blue once someone has looked */
		const tick = m.mine ? ({ sending: ['check', 'Sent, not at the desk yet'], failed: ['alert', 'Not sent'], seen: ['ticks', 'Seen'] }[m.state] || ['ticks', 'Delivered to the desk']) : null;
		const info = m.mine && !failed;
		const bubble = h('div.bubble' + (m.mine ? '.out' : '.in') + (failed ? '.failed' : '') + (info ? '.has-info' : ''),
			{ onclick: failed ? () => postDesk(m) : info ? () => { view.deskInfo = m.id; render(); } : null,
				title: failed ? 'Not sent: ' + press + ' to try again' : info ? press[0].toUpperCase() + press.slice(1) + ' for who has seen it' : null,
				role: info || failed ? 'button' : null, tabindex: info || failed ? '0' : null, 'data-key': info || failed ? 'msg-' + m.id : null,
				onkeydown: info || failed ? (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); e.currentTarget.click(); } } : null },
			showName && h('div.who', { style: { color: m.desk ? 'var(--ok-ink)' : nameInk(m.from) } }, m.from || 'Someone'),
			h('div.text', m.text),
			h('div.meta',
				/* a message that takes a moment says what it is waiting for, instead of a silent clock */
				m.state === 'sending' && bind(h('span.waiting'), () => (m.state === 'sending' && Date.now() - m.at > 1500 ? 'Waiting for ' + (state.pc || 'the PC') + '…' : '')),
				h('span', hhmm(m.at)),
				tick && h('span.tick' + (m.state === 'seen' ? '.seen' : failed ? '.fail' : ''), { 'aria-label': tick[1], title: tick[1] }, icon(tick[0], 15))));
		list.append(h('div.chat-row' + (m.mine ? '.mine' : '') + (showName ? '.first' : ''), bubble,
			failed ? h('button.chat-fail', { type: 'button', onclick: () => postDesk(m) }, 'Not sent · ' + press + ' to try again') : null));
	}
	/* following the newest: what is there now counts as seen; scrolled up, a key counts what came since */
	if (desk.follow) desk.seen = othersCount;
	const fresh = desk.follow ? 0 : Math.max(0, othersCount - desk.seen);
	list.addEventListener('scroll', () => {
		const end = list.scrollHeight - list.scrollTop - list.clientHeight < 60;
		if (end === desk.follow) return;
		desk.follow = end;
		if (end) { desk.seen = state.desk.filter(others).length; const k = $('.chat-new'); if (k) k.remove(); }
	}, { passive: true });
	const newKey = fresh ? h('button.chat-new', { type: 'button', onclick: () => { desk.follow = true; desk.seen = othersCount; list.scrollTop = list.scrollHeight; render(); } },
		icon('chevDown', 20), fresh + ' new') : null;
	/* the head: the initials of who has written here (the page isn't told who is connected now) */
	const people = [...new Set(state.desk.filter((m) => !m.mine && !m.kind).map((m) => (m.desk ? 'OBS desk' : m.from || 'Someone')))].slice(-4);
	const head = h('div.chat-head', { role: 'heading', 'aria-level': '1' },
		people.length ? h('span.chat-faces', { 'aria-hidden': 'true' }, people.map((n) => h('span', { style: { background: `var(--${nameInks[nameIndex(n)]}-tint)`, color: `var(--${nameInks[nameIndex(n)]}-ink)` } }, initialOf(n)))) : null,
		h('span.grow', h('b', 'The desk'), h('small', connected ? 'Everyone connected to ' + (state.pc || 'the PC') + ' sees it' : 'Not connected · messages send once connected')));
	const box = h('textarea', { rows: 1, maxlength: 1000, placeholder: connected ? (hasKeyboard() && !touchScreen() ? 'Message the desk · Enter sends' : 'Message the desk') : 'Not connected', 'aria-label': 'Message', disabled: !connected });
	const sendBtn = h('button.send', { type: 'button', 'aria-label': 'Send', disabled: true }, icon('send', 20));
	const grow = () => { box.style.height = 'auto'; box.style.height = Math.min(box.scrollHeight, 140) + 'px'; sendBtn.disabled = !connected || !box.value.trim(); };
	const go = () => { const t = box.value; if (!t.trim() || !connected) return; box.value = ''; grow(); desk.follow = true; sendDesk(t); };
	box.addEventListener('input', grow);
	/* with a keyboard, Enter sends and Shift+Enter is a new line, as in every chat; on a touch screen
	 * the keyboard's Return is a new line and the Send button sends. Ctrl/Cmd+Enter always sends. */
	box.addEventListener('keydown', (e) => {
		if (e.key !== 'Enter' || e.isComposing) return;
		if (e.ctrlKey || e.metaKey || (!e.shiftKey && !touchScreen())) { e.preventDefault(); go(); }
	});
	box.addEventListener('focus', () => setTimeout(() => { if (desk.follow) list.scrollTop = list.scrollHeight; }, 300));
	sendBtn.addEventListener('click', go);
	setTimeout(grow, 0);
	const infoMsg = view.deskInfo && state.desk.find((m) => m.id === view.deskInfo);
	return [h('h1.sr', 'Desk'), head, h('div.chat-wrap', list, newKey), h('div.composer', box, sendBtn), infoMsg ? messageInfoSheet(infoMsg) : null];
}

/** Message info: who has seen one of your messages and when, and when it reached the desk. */
function messageInfoSheet(m) {
	const close = () => { view.deskInfo = null; render(); };
	const hhmm = (t) => pad2(new Date(t).getHours()) + ':' + pad2(new Date(t).getMinutes());
	const line = (name, at) => h('div.info-line', h('span.grow', name), at ? h('span.small', hhmm(at)) : null);
	const seen = m.seenBy || [];
	return openBox(box({ id: 'msg-info-title', title: 'Message info', sub: hhmm(m.at), closeName: 'Close Message info', onClose: close, body: [
		h('div.chat-row.mine', h('div.bubble.out', h('div.text', m.text),
			h('div.meta', h('span', hhmm(m.at)), h('span.tick' + (m.state === 'seen' ? '.seen' : ''), { 'aria-hidden': 'true' }, icon(m.state === 'sending' ? 'check' : 'ticks', 15))))),
		h('div.info-head.seen', { role: 'heading', 'aria-level': '3' }, icon('ticks', 16), 'Seen by'),
		seen.length ? seen.map((x) => line(x.desk ? 'OBS desk' : x.name, x.at)) : h('div.small.info-none', m.state === 'seen' ? 'The OBS desk' : 'Nobody yet'),
		h('div.info-head', { role: 'heading', 'aria-level': '3' }, icon(m.state === 'sending' ? 'check' : 'ticks', 16),
			m.state === 'sending' ? 'Sent, not at the desk yet' : m.state === 'failed' ? 'Not sent' : 'Delivered to the desk'),
		m.state === 'sending' || m.state === 'failed' ? null : line(state.pc || 'OBS PC', m.at)] }));
}

/** OBS is closed and the PC app answers: say what still works, as the phone does. */
/* ---------- this device: keeping awake/* ---------- this device: keeping awake, what's saved here, installing, backing up ---------- */

/** Keeps the screen awake while connected, where the browser allows it (a secure address, https or localhost). */
const wake = {
	lock: null,
	/** [force]: Stage mode keeps the screen awake whatever Keep the screen on says */
	forced: false,
	asking: false,
	want: false,
	/* one request at a time; a drop while it is open lets the late lock go as soon as it comes */
	async hold(force) {
		if (force) this.forced = true;
		if ((!settings.keepScreenOn && !force) || !navigator.wakeLock || document.visibilityState !== 'visible') return;
		this.want = true;
		if (this.lock || this.asking) return;
		this.asking = true;
		try {
			const l = await navigator.wakeLock.request('screen');
			if (!this.want) { try { l.release(); } catch { /* fine */ } return; }
			this.lock = l;
			l.addEventListener('release', () => { if (this.lock === l) this.lock = null; });
		} catch { /* not allowed just now */ } finally { this.asking = false; }
	},
	drop() { this.want = false; if (this.lock) { try { this.lock.release(); } catch { /* fine */ } this.lock = null; } },
};
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible' && state.link === 'connected') wake.hold(); });

/**
 * What this browser has saved, apart from the PC's disk shown elsewhere. Browsers only say how much
 * room is left on a secure address (https or localhost); on the plain address the plugin serves,
 * it shows what is saved here and says the room can't be read.
 */
const deviceSpace = {
	used: 0, quota: 0, persisted: null,
	async refresh() {
		try { this.used = await idb.audioBytes() + Object.values(await idb.aacSizes()).reduce((a, b) => a + b, 0); } catch { /* fine */ }
		try {
			if (navigator.storage && navigator.storage.estimate) { const e = await navigator.storage.estimate(); this.quota = e.quota || 0; if (!this.used) this.used = e.usage || 0; }
			if (navigator.storage && navigator.storage.persisted) this.persisted = await navigator.storage.persisted();
		} catch { /* fine */ }
	},
	line() {
		const left = this.quota ? ' · room for about ' + mb(Math.max(0, this.quota - this.used)) + ' more' : '';
		return mb(this.used) + ' saved here' + left;
	},
	note() {
		if (standaloneApp()) return this.quota ? '' : 'The browser doesn’t say how much room is left on this address.';
		return 'Safari and some browsers clear what a website saves after a while. Add this page to your Home Screen to keep your clips’ sound safe.';
	},
};
deviceSpace.refresh();
setInterval(() => deviceSpace.refresh(), 30000);
if (navigator.storage && navigator.storage.persist) navigator.storage.persist().then((ok) => { deviceSpace.persisted = ok; }).catch(() => {});

const standaloneApp = () => window.matchMedia('(display-mode: standalone)').matches || navigator.standalone === true;
const isIOS = () => /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);

/** A box of its own on Monitor for what's saved on this device, so it can't be taken for the PC's disk. */
let installEvent = null;
window.addEventListener('beforeinstallprompt', (e) => { e.preventDefault(); installEvent = e; if (view.name === 'monitor') render(); });

/* an installed page on an iPhone or iPad can't save a download: the file is handed over through the share sheet there */
const noDownloads = () => isIOS() && standaloneApp();
/** The log, for diagnosis: a file in Downloads, to keep or send later; the message can send it. */
async function saveLog() {
	applog.flush();
	const name = 'OBS Director log ' + new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-') + '.txt';
	const text = applog.text();
	const blob = new Blob([text], { type: 'text/plain' });
	const file = new File([blob], name, { type: 'text/plain' });
	const canSend = !!(navigator.canShare && navigator.canShare({ files: [file] }));
	const share = () => navigator.share({ files: [file], title: 'OBS Director log' });
	if (noDownloads()) {
		/* never a download here: the share sheet, or the text to copy where that can't be had */
		const show = () => { view.logText = text; render(); };
		if (!canSend) return show();
		try { await share(); } catch (e) { if (!e || e.name !== 'AbortError') show(); }
		return;
	}
	const send = async () => {
		try { await share(); } catch (e) { if (!e || e.name !== 'AbortError') toast('Couldn’t send the log.'); }
	};
	download(name, blob);
	toast('Saved to Downloads as ' + name + '.', canSend ? { label: 'Send', run: send } : null);
}

/** The log as text to copy, where it can be neither saved nor shared. */
function logBox() {
	const text = view.logText;
	const close = () => { view.logText = null; render(); };
	return openBox(box({ cls: '.logbox', id: 'log-title', title: 'The log', sub: 'Copy it and paste it into a message.', closeName: 'Close', onClose: close,
		body: [h('textarea.log-text', { readOnly: true, rows: 12, 'aria-label': 'The log’s text', 'data-key': 'log-text', text })],
		main: { label: 'Copy', key: 'log-copy', run: async () => { try { await navigator.clipboard.writeText(text); toast('Copied.'); close(); } catch { toast('This browser didn’t allow copying. Select the text and copy it.'); } } } }));
}

const toBase64 = (blob) => new Promise((res) => { const f = new FileReader(); f.onload = () => res(String(f.result).split(',')[1] || ''); f.onerror = () => res(''); f.readAsDataURL(blob); });
const fromBase64 = (b64, type) => { const bin = atob(b64), u8 = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) u8[i] = bin.charCodeAt(i); return new Blob([u8], { type }); };

/**
 * Every clip with its note, tags and star, and the saved sound each clip is made of (10 s either side),
 * in one .json to keep somewhere safe or move to another browser. Restoring adds what isn't here yet.
 */
async function backupAll() {
	toast('Preparing the backup…');
	const recs = recordings.filter((r) => r.clips.length).map((r) => Object.assign({}, r, { live: false }));
	const audioOut = [];
	for (const r of recs) {
		for (const seg of await idb.forFile(r.file)) {
			if (!neededByClip(seg)) continue;
			audioOut.push({ id: seg.id, file: seg.file, startMs: seg.startMs, durMs: seg.durMs, mime: seg.mime, data: await toBase64(seg.blob) });
		}
	}
	for (const r of recs) if (swappedSpans(r.file).length) audioOut.push(...await clipPieces(r));
	const n = recs.reduce((a, r) => a + r.clips.length, 0);
	if (!n) return toast('There are no clips to back up yet.');
	const body = JSON.stringify({ app: 'obs-director-backup', version: 1, at: Date.now(), recordings: recs, audio: audioOut });
	download('OBS Director clips ' + new Date().toISOString().slice(0, 10) + '.json', new Blob([body], { type: 'application/json' }));
	toast('Backed up ' + n + (n === 1 ? ' clip' : ' clips'));
}

/** Where OBS's copy is a session's sound, the pieces around its clips aren't saved by themselves: made for the backup, as WAV. */
async function clipPieces(r) {
	const ctx = audio.ensure(), spans = swappedSpans(r.file), out = [];
	const held = SwapSound.copyParts(spans, await copyLengths(spans));
	const around = [];
	for (const c of r.clips.slice().sort((x, y) => x.startMs - y.startMs)) {
		const last = around[around.length - 1], a = c.startMs - 10000, b = c.endMs + 10000;
		if (last && a <= last[1]) last[1] = Math.max(last[1], b); else around.push([a, b]);
	}
	for (const [from, to] of ctx ? around : []) for (const p of held) {
		const a = Math.round(Math.max(p.fromMs, from)), b = Math.round(Math.min(p.toMs, to));
		if (b <= a) continue;
		const got = await composedSound(ctx, r.file, a, b);
		if (!got) continue;
		const rate = got.sampleRate, n = Math.round((b - a) * rate / 1000), L = new Float32Array(n), R = new Float32Array(n);
		for (const q of got.pieces) {
			const at = Math.round((q.atMs - a) * rate / 1000), off = Math.round(q.offsetS * rate), len = Math.round(q.durS * rate);
			const l = q.buffer.getChannelData(0), rr = q.buffer.numberOfChannels > 1 ? q.buffer.getChannelData(1) : l;
			for (let i = 0; i < len && at + i < n; i++) { L[at + i] = l[off + i] || 0; R[at + i] = rr[off + i] || 0; }
		}
		out.push({ id: 'backup:' + r.file + ':' + a + ':' + b, file: r.file, startMs: a, durMs: b - a, mime: 'audio/wav', data: await toBase64(wavBlob(rate, L, R)) });
	}
	return out;
}

/** Restores a backup from backupAll: adds the recordings and clips that aren't here, and their sound. */
function restoreBackup() {
	const pick = h('input', { type: 'file', accept: 'application/json,.json' });
	pick.addEventListener('change', async () => {
		const f = pick.files && pick.files[0];
		if (!f) return;
		try {
			const data = JSON.parse(await f.text());
			if (data.app !== 'obs-director-backup' || !Array.isArray(data.recordings)) throw new Error('not a backup');
			let added = 0;
			for (const inc of data.recordings) {
				const have = recordings.find((r) => r.file === inc.file);
				if (!have) { recordings.push(Object.assign({}, inc, { live: false })); added += (inc.clips || []).length; continue; }
				const ids = new Set(have.clips.map((c) => c.id));
				const fresh = (inc.clips || []).filter((c) => !ids.has(c.id));
				if (fresh.length) { have.clips.push(...fresh); have.clips.sort((a, b) => a.startMs - b.startMs); added += fresh.length; }
			}
			const have = new Set();
			for (const r of recordings) for (const seg of await idb.forFile(r.file)) have.add(seg.id);
			for (const a of data.audio || []) if (!have.has(a.id)) await idb.put({ id: a.id, file: a.file, startMs: a.startMs, durMs: a.durMs, mime: a.mime, blob: fromBase64(a.data, a.mime || 'audio/webm'), at: Date.now() });
			recordings.sort((a, b) => b.startedAt - a.startedAt);
			saveRecordings();
			deviceSpace.refresh();
			toast(added ? 'Restored ' + added + (added === 1 ? ' clip' : ' clips') : 'Nothing new: this browser has those clips already.');
		} catch (e) {
			applog.add('E', 'Restoring a backup failed: ' + (e && e.message));
			toast('That file couldn’t be restored.');
		}
	});
	pick.click();
}

/* ---------- stream and PC: one page, a verdict first, then the stream, the OBS PC and this browser in one scroll ---------- */
const congestionWord = (c) => (c < 0.1 ? 'Low' : c < 0.5 ? 'Some' : 'High');
/** The verdict: the worst thing first, from today's limits only; fine, off air, or quiet without a connection. */
function streamVerdict() {
	const S = state.status || {};
	if (state.link === 'lost') return { title: 'No connection to the PC', line: 'These are the last figures seen. They update when the connection is back.', look: 'quiet', problems: [] };
	if (state.link !== 'connected') return { title: 'Not connected', line: 'Connect to the OBS PC to see the stream and the PC.', look: 'quiet', problems: [] };
	if (state.obsClosed) return { title: 'OBS is closed', line: 'The stream and the PC’s figures come back when OBS opens on ' + (state.pc || 'the PC') + '.', look: 'quiet', problems: [] };
	if (!state.status) return { title: 'Waiting for OBS…', line: 'The figures come with OBS’s first word.', look: 'quiet', problems: [] };
	const p = [];
	const add = (look, title, todo, group, row, alert) => p.push({ look, title, todo, group, row, alert });
	if (S.streamActive) {
		const d = dropsLastMinute();
		if (d !== null && d > settings.dropsPerMinute) add('amber', 'The stream is dropping frames', d + ' in the last minute. Lower the bitrate, or check the PC’s internet.', 'stream', 'dropped', 'drops');
		if (S.congestion >= 0.5) add('rec', 'The stream’s connection is congested', 'Lower the bitrate in OBS, or free up the venue’s internet.', 'stream', 'congestion');
		else if (S.congestion >= 0.1) add('amber', 'Some congestion on the stream', 'Keep an eye on it; lower the bitrate if it grows.', 'stream', 'congestion');
	}
	if (S.cpu >= 70) add('amber', 'The PC’s processor is busy', Math.round(S.cpu) + '% in use. Close other programs on the PC.', 'pc', 'cpu');
	if (S.renderLag > 0) add('amber', 'OBS is missing frames while drawing', S.renderLag + ' frames. Fewer sources or a lower canvas size help.', 'pc', 'render');
	if (S.encodeLag > 0) add('amber', 'The encoder can’t keep up', S.encodeLag + ' frames. Lower the output size or use the hardware encoder.', 'pc', 'encoder');
	const hh = diskHoursLeft(S);
	if (hh !== null && hh < settings.diskHours) add('amber', 'The PC’s disk is nearly full', 'About ' + hoursText(hh) + ' of recording left. Free some space on the PC.', 'pc', 'disk', 'disk');
	const drops = audio.dropoutsLastMinute();
	if (netKnown() || drops > 0) {
		if (drops > 3) add('rec', 'This browser’s network is poor', 'The sound keeps breaking up. Move closer to the router, or use a cable.', 'browser', 'net');
		else if (drops > 0 || state.latencyMs >= 150) add('amber', 'This browser’s network is weak', 'Move closer to the router, or use a cable.', 'browser', 'net');
	}
	if (state.plugin && state.plugin !== VERSION) add('amber', 'The plugin and this page differ', 'The plugin is ' + state.plugin + ', this page ' + VERSION + '. Reload the page after updating the plugin.', 'browser', 'versions');
	const free = deviceSpace.quota ? deviceSpace.quota - deviceSpace.used : null;
	if (free !== null && free < 1073741824) add(free < 300 * 1048576 ? 'rec' : 'amber', 'This browser is running out of room', mb(free) + ' left. Delete old sessions in Recordings.', 'browser', 'space');
	p.sort((a, b) => (a.look === 'rec' ? 0 : 1) - (b.look === 'rec' ? 0 : 1));
	if (p.length) return { title: p[0].title, line: p[0].todo, look: p[0].look, problems: p };
	/* only what was measured: this browser's network is judged once sound has come on this connection */
	const net = netKnown();
	if (!S.streamActive) return { title: 'Off air', line: 'OBS isn’t streaming. ' + (net ? 'The PC and this browser look fine.' : 'The PC looks fine.'), look: 'quiet', problems: [] };
	const pct = S.totalFrames ? ((S.dropped * 100) / S.totalFrames).toFixed(1) : '0.0', last = dropsLastMinute();
	const lost = !S.dropped ? 'nothing dropped' : last === 0 ? S.dropped + ' dropped in all (' + pct + '%), nothing dropped in the last minute' : S.dropped + ' dropped (' + pct + '%)';
	return { title: net ? 'Everything looks fine' : 'The stream and the PC look fine', line: 'Live for ' + tc(S.streamDurationMs) + ', ' + lost, look: 'ok', problems: [] };
}
function streamPage() {
	const S = () => state.status || {};
	const quiet = () => state.link !== 'connected';
	let v = streamVerdict();
	const back = () => goBack(() => { view.name = view.streamFrom && view.streamFrom !== 'stream' ? view.streamFrom : 'monitor'; view.streamFocus = null; });
	/* the verdict card, painted in place each second; it rebuilds only when its look or its Tell the desk changes */
	const card = h('section.hl-verdict', { role: 'status' });
	const paintCard = () => {
		v = streamVerdict();
		const alert = v.problems[0] && v.problems[0].alert && state.alerts.find((a) => a.id === v.problems[0].alert && a.desk);
		const sig = v.look + '|' + v.title + '|' + v.line + '|' + v.problems.length + '|' + !!alert;
		if (card.dataset.sig === sig) return;
		card.dataset.sig = sig;
		card.className = 'hl-verdict ' + v.look;
		card.replaceChildren(icon(v.problems.length ? 'alert' : v.look === 'ok' ? 'check' : 'info', 24),
			h('div.grow', h('b', v.title), h('span', v.line), v.problems.length > 1 ? h('small', 'And ' + (v.problems.length - 1) + ' more below') : null,
				alert && state.link === 'connected' ? h('button.mo-textkey', { type: 'button', onclick: () => { sendDesk(alert.desk); toast('Sent to the desk'); } }, 'Tell the desk') : null));
	};
	paintCard();
	live.push([card, null, paintCard]);
	/* a value takes the colour of the problem it caused; old figures stay quiet */
	const row = (label, fn, id, obsOnly = true) => {
		const val = h('span.hl-v');
		const el = h('div.hl-row', h('span.grow', label), val);
		/* OBS closed: what only OBS knows isn't known */
		const paint = () => { val.textContent = obsOnly && state.obsClosed && state.link === 'connected' ? '–' : fn(); const pr = v.problems.find((q) => q.row === id); val.className = 'hl-v' + (quiet() ? ' quiet' : pr ? ' ' + pr.look : ''); };
		paint();
		live.push([el, null, paint]);
		return el;
	};
	const group = (id, title, rows, ...after) => h('section.hl-group', { id: 'hl-' + id, 'aria-labelledby': 'hl-' + id + '-t' }, h('h2.hl-head#hl-' + id + '-t', title), h('div.hl-rows', rows), ...after);
	const on = () => S().streamActive;
	let chart = null;
	if (state.health.length) {
		const c = h('canvas.chart', { role: 'img', 'aria-label': 'Dropped frames per minute' });
		requestAnimationFrame(() => drawHealth(c));
		let drawn = state.health.join() + '|' + settings.dropsPerMinute;
		live.push([c, null, () => { const sig = state.health.join() + '|' + settings.dropsPerMinute; if (sig !== drawn && c.isConnected) { drawn = sig; drawHealth(c); } }]);
		chart = h('div.hl-chart', h('div.small', 'Dropped each minute'), c, h('div.mo-stripfoot', h('span', '30 min ago'), h('span', 'now')));
	}
	const endKey = () => {
		const fill = h('span.fill');
		const b = h('button.btn.hold.hl-end', { type: 'button' }, fill, icon('power', 20), h('span', 'Hold to end the stream'));
		return holdKey(b, 2000, 'Hold to end the stream', () => act('stream.stop'), (p) => { fill.style.transform = 'scaleX(' + p + ')'; });
	};
	const match = state.plugin && state.plugin === VERSION;
	const page = [h('div.page-head', h('button.back-label', { type: 'button', 'aria-label': 'Back', onclick: back }, icon('back', 22), h('span', { 'aria-hidden': 'true' }, view.streamFrom === 'settings' ? 'Settings' : 'Monitor'))),
		h('h1.title', 'Stream and PC'),
		card,
		group('stream', 'Stream', [
			row('Live for', () => (on() ? tc(S().streamDurationMs) : 'Off air'), ''),
			row('Bitrate', () => (on() ? Math.round(S().streamKbps).toLocaleString('en') + ' kb/s' : '–'), ''),
			row('Dropped frames', () => (on() ? S().dropped + ' · ' + (S().totalFrames ? ((S().dropped * 100) / S().totalFrames).toFixed(1) : '0.0') + '%' : '–'), 'dropped'),
			row('Congestion', () => (on() ? congestionWord(S().congestion) : '–'), 'congestion')],
		chart,
		/* ending the stream is rare and serious: a hold, never a tap */
		state.canControl && S().streamActive && !quiet() && !state.obsClosed ? endKey() : !state.canControl && !state.obsClosed ? h('p.hl-explain', 'Another device controls the recording and the stream.') : null,
		chart ? h('p.hl-explain', 'One bar a minute. Amber means it went above your alert level (' + settings.dropsPerMinute + ' a minute, set in Settings › Warnings).') : null),
		group('pc', 'OBS PC', [
			row('Processor', () => (state.status ? Math.round(S().cpu) + '%' : '–'), 'cpu'),
			row('Frame rate', () => (state.status ? (S().fps || 0).toFixed(2) : '–'), ''),
			row('Render lag', () => (state.status ? S().renderLag + ' frames' : '–'), 'render'),
			row('Encoder lag', () => (state.status ? S().encodeLag + ' frames' : '–'), 'encoder'),
			row('Disk left for recording', () => { const hh = diskHoursLeft(S()); return hh === null ? '–' : hoursText(hh); }, 'disk'),
			row('Scene', () => S().scene || '–', '')],
		h('p.hl-explain', 'Render and encoder lag count frames OBS couldn’t keep up with. Anything above 0 that keeps rising means the PC is struggling.')),
		group('browser', 'This browser', [
			row('Network', () => { if (!netKnown()) return '–'; const d = audio.dropoutsLastMinute(); return d > 3 ? 'Poor' : d > 0 || state.latencyMs >= 150 ? 'Weak' : 'Good'; }, 'net', false),
			row('Delay to the PC', () => (netKnown() ? state.latencyMs + ' ms' : '–'), 'net', false),
			row('Audio dropouts, last minute', () => (state.link === 'lost' ? '–' : String(audio.dropoutsLastMinute())), 'net', false),
			row('Saved here', () => deviceSpace.line(), 'space', false),
			row('PC address', () => location.hostname, '', false),
			row('Plugin and page', () => (state.plugin || '–') + (match ? ' · match' : state.plugin ? ' · page ' + VERSION : ''), 'versions', false)],
		h('p.hl-explain', 'This is the link between this browser and the OBS PC, not the stream’s internet connection.'))];
	/* arrived from a fact: its group in view */
	if (view.streamFocus) { const f = view.streamFocus; view.streamFocus = null; setTimeout(() => { const el = document.getElementById('hl-' + f); if (el) el.scrollIntoView({ block: 'start', behavior: 'auto' }); }, 0); }
	return page;
}

function drawHealth(canvas) {
	const pen = canvasPen(canvas);
	if (!pen) return;
	const { g, w, h: hgt } = pen;
	const bars = state.health.slice(-30), n = 30, gap = 3, bw = (w - gap * (n - 1)) / n;
	const top = Math.max(1, settings.dropsPerMinute, ...bars);
	g.fillStyle = tokenColour('--chart-empty');
	g.fillRect(0, hgt - 1, w, 1);
	bars.forEach((d, i) => {
		const x = (n - bars.length + i) * (bw + gap), bh = Math.max(4, (hgt * d) / top);
		/* amber only ABOVE the alert level, as the alert itself counts */
		g.fillStyle = tokenColour(d > settings.dropsPerMinute ? '--amber-ink' : d > 0 ? '--blue' : '--chart-empty');
		g.fillRect(x, hgt - bh, bw, bh);
	});
	canvas.setAttribute('aria-label', 'Dropped frames per minute, last 30 minutes: most recent ' + bars[bars.length - 1] + ', highest ' + Math.max(...bars));
}

/* ---------- recordings ----------/* ---------- recordings ----------
 * Clips first, on one page. Each recording is a card with its clips inside; click a heading to
 * open or fold it. Every clip has its own Play button, and a small player shows at the bottom while
 * one plays. Clicking a clip opens one sheet with Play, Trim, Note, Download and Delete; a
 * recording's ⋯ opens Export and Delete. Recordings without clips stay folded at the end. */
const clipKey = (r, c) => r.file + ':' + c.id;
/** A clip as the screen names it: "Clip 7 – Drum fill" (the stamped file name is only for files). */
const clipName = (c, r) => (c.number || ownName(c) ? shortName(c) : c.note || 'Clip at ' + clipClock(r, c));

/* Undo after a delete: one at a time. A deleted recording's saved audio goes only once Undo has gone. */
let undoing = null;
let undoTimer = 0;
function offerUndo(text, undo, commit, kind = '') {
	if (undoing && undoing.commit) undoing.commit();
	clearTimeout(undoTimer);
	undoing = { text, undo, commit, kind };
	undoTimer = setTimeout(() => { if (undoing && undoing.commit) undoing.commit(); undoing = null; render(); }, 6000);
}

/** Every recording and clip in this browser, after asking in Settings › Storage and backup; Undo for 6 s, and the saved sound goes only after. */
function deleteAllClips() {
	player.stop();
	const kept = recordings.filter((r) => r.live), gone = recordings.filter((r) => !r.live);
	const was = kept.map((r) => [r, r.clips]);
	const n = clipCount();
	for (const r of kept) r.clips = [];
	recordings = kept;
	saveRecordings();
	offerUndo((n ? clipsText(n) : 'Everything') + ' deleted', () => {
		for (const [r, clips] of was) r.clips = clips.concat(r.clips).sort((a, b) => a.startMs - b.startMs);
		recordings = recordings.concat(gone);
		saveRecordings();
	}, () => { for (const r of gone) idb.remove(r.file); releaseCopies(gone); });
}
/** Sessions [gone] were deleted: a copy that was part of their sound goes with the last of them. */
function releaseCopies(gone) {
	for (const file of new Set(gone.flatMap((r) => (r.obs || []).filter((x) => x.swapped).map((x) => x.file)))) dropCopy(file);
}
/** Deletes the saved copy of [file], unless a session's sound is that copy. */
function dropCopy(file) {
	if (copyUsed(file)) return;
	idb.aacDelete(file);
	delete aacSizes[file];
}
/**
 * Keeping sound for [days] days: a session with no clips whose sound is OBS's copy lets it go, as its own pieces go (see
 * idb.prune), once both it and the copy are older than that. The copy stays while another session uses it.
 */
async function pruneCopies(days) {
	if (!days) return;
	const cutoff = Date.now() - days * 86400000, gone = [];
	for (const r of recordings) {
		if (!r.session || r.live || r.clips.length || (r.startedAt || Infinity) + (r.durationMs || 0) >= cutoff) continue;
		const files = [...new Set(swappedSpans(r.file).map((x) => x.file))];
		if (!files.length) continue;
		/* a copy synced lately stays its days, and one that couldn't be read just now is not one that is gone */
		const recs = await Promise.all(files.map((f) => idb.aacGet(f)));
		if (recs.every((x) => x === null || (x && x.at < cutoff))) gone.push(r);
	}
	if (!gone.length) return;
	const were = gone.map((r) => Object.assign({}, r, { obs: r.obs.map((x) => Object.assign({}, x)) }));
	for (const r of gone) for (const x of r.obs) { delete x.swapped; delete x.alignMs; }
	saveRecordings();
	releaseCopies(were);
}
const clipCount = () => recordings.reduce((n, r) => n + r.clips.length, 0);
/** The clips chosen in Select: starred together, or deleted together with Undo. */
function selectedClips() {
	const out = [];
	for (const r of recordings) for (const c of r.clips) if (view.selected && view.selected.has(clipKey(r, c))) out.push([r, c]);
	return out;
}
function starSelected() {
	const list = selectedClips();
	const on = !list.every(([, c]) => c.fav);
	for (const [, c] of list) c.fav = on;
	view.selected = null;
	saveRecordings();
	toast(on ? clipsText(list.length) + ' starred' : 'Stars taken off');
	render();
}
/** "A, B, C and 2 more". */
function namesSaid(names) {
	const n = names.length;
	if (n > 3) return names.slice(0, 3).join(', ') + ' and ' + (n - 3) + ' more';
	return n === 1 ? names[0] : names.slice(0, -1).join(', ') + ' and ' + names[n - 1];
}
/** What to ask when deleting [what] ("this clip", "3 clips") takes the projects [names] with it; null when it takes none.
 * The app's words. */
function projectsQuestion(what, many, names) {
	const n = names.length;
	if (!n) return null;
	return { title: 'Delete ' + what + ' and ' + (many ? 'their' : 'its') + ' ' + n + ' Clip Studio ' + (n === 1 ? 'project' : 'projects') + '?',
		body: namesSaid(names) + '. ' + (n === 1 ? 'It goes' : 'They go') + ' with the ' + what.split(' ').pop() + ' and can\u2019t be opened after. Videos already exported stay.' };
}
/** The box's question for deleting clips: as given, or naming the projects that go, with Delete and Keep. They are read
 * first, so the question never changes under the finger. */
let askTurn = 0;
async function askClips(pairs, what, ask) {
	const turn = ++askTurn, names = await Projects.going(pairs).catch(() => []);
	if (turn !== askTurn) return;
	const q = projectsQuestion(what, pairs.length !== 1, names);
	view.ask = q ? Object.assign(ask, { title: q.title, body: q.body + ' ' + ask.body, label: 'Delete', cancel: 'Keep' }) : ask;
	render();
}
/** Select › Delete asks once, with the number; Undo still follows. */
function askDeleteSelected() {
	const list = selectedClips(), n = list.length;
	if (!n) return;
	askClips(list, n === 1 ? 'this clip' : clipsText(n), { title: 'Delete ' + clipsText(n) + '?', label: 'Delete', run: deleteSelected,
		body: 'Their notes and tags go from this browser. The OBS recordings on the PC aren’t touched. You can undo for a few seconds.' });
}
/** Select › Share: the chosen clips' sound together where the browser can share files, else each one downloaded. */
async function shareSelected() {
	const list = selectedClips();
	if (!list.length || view.sharing) return;
	view.sharing = true; render();
	try {
		const files = [];
		for (const [r, c] of list) { const w = await clipWav(r, c); if (w) files.push(new File([w.blob], w.name, { type: 'audio/wav' })); }
		if (!files.length) return toast('None of these clips has sound in this browser');
		const missing = list.length - files.length;
		const left = missing ? files.length + ' of ' + list.length + ' clips shared. ' + missing + (missing === 1 ? ' has' : ' have') + ' no sound in this browser' : '';
		if (navigator.canShare && navigator.canShare({ files })) {
			try { await navigator.share({ files, title: clipsText(files.length) }); if (left) toast(left); return; } catch (e) {
				if (e && e.name === 'AbortError') return;
				applog.add('W', 'Sharing the clips failed: ' + (e && e.name));
			}
		}
		for (const f of files) download(f.name, f);
		toast(left || (files.length === 1 ? 'Sharing isn’t available here, so the clip was downloaded.' : 'Sharing isn’t available here, so the ' + files.length + ' clips were downloaded.'));
	} finally { view.sharing = false; render(); }
}
function deleteSelected() {
	const list = selectedClips();
	if (!list.length) return;
	if (player.key && list.some(([r, c]) => player.key === clipKey(r, c))) player.stop();
	/* by the clip's key (its recording and its id): ids alone can repeat across recordings */
	const keys = new Set(list.map(([r, c]) => clipKey(r, c))), removed = [];
	for (const r of recordings) {
		const gone = r.clips.filter((c) => keys.has(clipKey(r, c)));
		if (gone.length) { removed.push([r, gone]); r.clips = r.clips.filter((c) => !keys.has(clipKey(r, c))); }
	}
	view.selected = null;
	saveRecordings();
	offerUndo(clipsText(list.length) + ' deleted', () => {
		for (const [r, gone] of removed) r.clips = r.clips.concat(gone).sort((a, b) => a.startMs - b.startMs);
		saveRecordings();
	});
	render();
}

/* A session as people say it, from when it began ([now] only for checks). */
/** "Today", "Yesterday", or null for any other day: the one place that decides it. */
function nearDay(at, now = Date.now()) {
	const d = new Date(at).toDateString(), n = new Date(now);
	if (d === n.toDateString()) return 'Today';
	n.setDate(n.getDate() - 1);
	return d === n.toDateString() ? 'Yesterday' : null;
}
const otherYear = (at, now) => new Date(at).getFullYear() !== new Date(now).getFullYear();
/** A date's own heading on Recordings, in full, in the device's language and order: "Sunday, 27 December 2026". */
const fullDate = (at) => dateSaid(at, { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' });
/** A session named with its date, where no heading stands above it: "Sunday 13 Dec, 10:00" (and the year when it isn't this one). */
const sessionDate = (at, now = Date.now()) => dayDate(at, now) + ', ' + pad2(new Date(at).getHours()) + ':' + pad2(new Date(at).getMinutes());
/** "Sunday 13 Dec", and the year when it isn't this one. */
function dayDate(at, now = Date.now()) {
	const d = new Date(at);
	return dateSaid(d, { weekday: 'long' }) + ' ' + d.getDate() + ' ' + dateSaid(d, { month: 'short' }) + (otherYear(at, now) ? ' ' + d.getFullYear() : '');
}
/** A moment's day: "Today", "Yesterday", "Sunday 13 Dec". */
const dayLabel = (at) => nearDay(at) || dayDate(at);
const dateFormats = new Map();
/** A date said as [options] ask, by one formatter kept for each way of asking. */
function dateSaid(at, options) {
	const key = JSON.stringify(options);
	let f = dateFormats.get(key);
	if (!f) dateFormats.set(key, f = new Intl.DateTimeFormat(undefined, options));
	return f.format(at);
}
/** A recording that starts this soon after the one before it ends (or before that) is the same session, past midnight too. */
const SESSION_JOIN_MS = 10 * 60000;
/**
 * For each OBS recording ({ file, startedAt, durationMs (0: not known), live, endedAt: when OBS stopped it, if known }), by file: a
 * moment of its date box's day, the start of the recording its session began with. Worked out over all of them, before a search narrows anything.
 */
function sessionDays(all) {
	const byFile = new Map();
	for (const o of all) {
		const had = byFile.get(o.file);
		byFile.set(o.file, had ? { file: o.file, startedAt: Math.min(had.startedAt, o.startedAt), durationMs: Math.max(had.durationMs, o.durationMs), live: had.live || o.live, endedAt: Math.max(had.endedAt || 0, o.endedAt || 0) } : o);
	}
	const days = new Map();
	let end = null, began = 0;
	for (const o of [...byFile.values()].sort((a, b) => a.startedAt - b.startedAt || a.file.localeCompare(b.file))) {
		if (end === null || o.startedAt - end > SESSION_JOIN_MS) began = o.startedAt;
		days.set(o.file, began);
		end = o.live || o.durationMs > 0 || o.endedAt > 0 ? Math.max(o.startedAt + (o.durationMs || 0), o.endedAt || 0) : null;
	}
	return days;
}
/** [sessionDays] of all this browser and the PC know: a recording taken off the list still joins its neighbours. */
const boxDays = () => sessionDays(obsRecordings(true).concat(booth.times));
/** The day's own colour: Sunday blue, Saturday teal, Monday to Friday violet; rose is only a neighbour's way out (boxHues). */
const dayHue = (at) => ['sun', 'week', 'week', 'week', 'week', 'week', 'sat'][new Date(at).getDay()];
/**
 * The order of the list: the date boxes, the one with the newest thing first. In a box, newest first: each session ({ at, o, day }) as its card, and clips no OBS recording holds ({ at, x }) next to each other
 * on the same day sharing one card ({ at, loose: [...] }). [day], a moment of the box's day: [sessionDays], else [at]'s own.
 */
function listPlan(entries) {
	const boxes = new Map();
	let loose = null;
	for (const e of entries) {
		const day = e.day || e.at, key = new Date(day).toDateString();
		if (!boxes.has(key)) boxes.set(key, { day, items: [] });
		const items = boxes.get(key).items;
		if (e.o || e.loose) { items.push(e); loose = null; continue; }
		if (!loose || new Date(e.at).toDateString() !== new Date(loose.at).toDateString()) { loose = { at: e.at, loose: [] }; items.push(loose); }
		loose.loose.push(e);
	}
	const out = [];
	for (const { day, items } of boxes.values()) {
		for (const p of items) out.push(Object.assign({}, p, { day }));
	}
	return out;
}
/** A size as people say it: 0.4 MB, 38 MB, 1.2 GB, 10 GB. */
const mb = (n) => (n >= 10 * 1073741824 ? Math.round(n / 1073741824) + ' GB' : n >= 1073741824 ? (n / 1073741824).toFixed(1) + ' GB' : n >= 10 * 1048576 ? Math.round(n / 1048576) + ' MB' : (n / 1048576).toFixed(1) + ' MB');

/** "Clip 2 – Choir intro", or the note alone for a clip from before numbers. */
const shortName = (c) => ownName(c) || (c.number ? 'Clip ' + c.number + (c.note ? ' – ' + c.note : '') : c.note || 'Clip');
/** The name the person gave it (Save as copy asks for one), "" when it goes by its number and note; and what it is
 * called in words: that, else its note. */
const ownName = (c) => String(c.title || '').trim();
const clipLabel = (c) => ownName(c) || c.note || '';

/**
 * Where an OBS recording's sound is, in words, and what its one button does, as in the app: play
 * it (saved in this browser), save it here, stop a save, or try again.
 */
function obsState(o) {
	const j = state.aacJobs[o.file], connected = state.link === 'connected';
	if (o.live) return { action: 'none', line: syncWanted(o.file) ? 'Recording now · syncs when it stops' : 'Recording now', ink: 'rec', pct: 0 };
	if (j) {
		const pct = j.stage === 'converting' ? j.percent * 0.2 : 20 + j.percent * 0.8; // getting it ready on the PC, then copying it over
		return { action: 'stop', line: 'Getting OBS’s sound… ' + Math.floor(pct) + '%', ink: 'blue', pct };
	}
	if (aacSizes[o.file] !== undefined) return { action: 'play', line: 'In this browser · ' + mb(aacSizes[o.file]), ink: 'ok', pct: 0 };
	if (syncFailed.has(o.file)) return { action: 'retry', line: 'Couldn’t get OBS’s sound', ink: 'amber', pct: 0, enabled: connected };
	if (!connected && (settings.syncWant || {})[o.file]) return { action: 'save', line: 'Gets OBS’s sound when the PC is back', ink: 'blue', pct: 0, enabled: false };
	return { action: 'save', line: connected ? 'On the PC' : 'On the PC · connect to sync', ink: 'neutral', pct: 0, enabled: connected };
}
/** Takes an OBS recording off this browser's list (Undo puts it back); its sound saved here goes too, so it asks first. */
function removeObs(file) {
	/* a copy that is a session's sound stays, so there is nothing to ask about */
	const saved = aacSizes[file] !== undefined && !copyUsed(file);
	if (saved && !removeObs.sure) {
		view.ask = { title: 'Remove ' + sessionName(file) + ' from the list?', label: 'Remove',
			body: 'Its sound saved in this browser (' + mb(aacSizes[file]) + ') goes too. The recording stays on the PC, and you can undo for a few seconds.',
			run: () => { removeObs.sure = true; try { removeObs(file); } finally { removeObs.sure = false; } view.sheet = null; } };
		render();
		return false;
	}
	if (player.key === 'aac:' + file) player.stop();
	if (state.aacJobs[file]) cancelAac(file);
	settings.hiddenObs = [...new Set([...(settings.hiddenObs || []), file])];
	const want = settings.syncWant && settings.syncWant[file];
	if (settings.syncWant) delete settings.syncWant[file];
	saveSettings();
	offerUndo('Removed from the list', () => {
		settings.hiddenObs = settings.hiddenObs.filter((f) => f !== file);
		if (want) settings.syncWant = Object.assign({}, settings.syncWant, { [file]: want });
		saveSettings();
		/* its save was wanted (and may have been stopped or skipped meanwhile): it carries on */
		if (want) syncPending();
	},
		saved ? () => dropCopy(file) : undefined);
	return true;
}

function syncRowFor(file) {
	const on = syncWanted(file);
	return h('button.section.sync-row' + (on ? '.on' : ''), { type: 'button', role: 'switch', 'aria-checked': String(on), onclick: () => wantSync(file, !on) },
		h('span.sync-icon', { 'aria-hidden': 'true' }, icon('sync', 20)),
		h('span.grow', h('span.auto-title', 'Sync'), h('span.auto-sub', on ? 'This recording, as soon as OBS stops it' : 'Off for this recording · the sound stays on the PC')),
		h('span.switch', { 'aria-checked': String(on), 'aria-hidden': 'true' }));
}

/* ---------- OBS's sound in a session: the one quiet line, a clip's line and the stretches that are OBS's (ui/SwapWords.kt) ---------- */
const IN_WHEN_ENDED = 'OBS’s sound goes in when this session ends';
const NO_LINE_UP = 'Couldn’t line up OBS’s sound, so it keeps the browser’s';
/** A stretch whose OBS copy is in the session and still in this browser. */
const swappedHere = (x) => !!x.swapped && (!aacLoaded || aacSizes[x.file] !== undefined);
function sessionLength(r) {
	const own = session && r.file === session.id ? Math.round(sessionNowMs()) : 0;
	return r.live ? Math.max(own, r.durationMs || 0) : r.durationMs || Math.max(soundEnd(r.file), 0, ...r.clips.map((c) => c.endMs), ...(r.obs || []).map((x) => x.toMs));
}
function inWords(spans, lengthMs) {
	const inMs = spans.filter(swappedHere).reduce((sum, x) => sum + Math.max(0, Math.min(x.toMs, lengthMs) - x.fromMs), 0);
	return lengthMs - inMs < 60000 ? 'OBS’s sound is in' : 'OBS’s sound is in for ' + Math.max(1, Math.floor((inMs + 30000) / 60000)) + ' of ' + Math.floor((lengthMs + 30000) / 60000) + ' min';
}
/** The recording OBS is making now, while connected. */
const recordingNow = () => (state.link === 'connected' && state.status && state.status.recActive ? state.status.file : null);
/** Whether OBS's sound of [file] is on its way here: copying, or asked for. */
const soundComing = (file) => aacSizes[file] === undefined && !syncFailed.has(file)
	&& !!(state.aacJobs[file] || (settings.syncWant || {})[file] || (file === recordingNow() && syncWanted(file)));
/** Session [r]'s line: {words, act: 'Sync' | 'Cancel' | 'Try again', progress: 0..1, wrong}, or null when OBS recorded none of [spans]. */
function swapLine(r, lengthMs = sessionLength(r), spans = r.obs || []) {
	if (!r.session || !spans.length) return null;
	const connected = state.link === 'connected';
	const waiting = [...new Set(spans.filter((x) => !swappedHere(x)).map((x) => x.file))];
	const coming = waiting.filter(soundComing);
	if (coming.length) {
		if (coming.every((f) => f === recordingNow())) return { words: IN_WHEN_ENDED, act: 'Cancel' };
		const jobs = coming.map((f) => state.aacJobs[f]).filter(Boolean);
		const pct = Math.floor(coming.reduce((sum, f) => sum + (state.aacJobs[f] ? obsState({ file: f }).pct : 0), 0) / coming.length);
		const words = !connected ? 'Gets OBS’s sound when the PC is back'
			: jobs.every((j) => j.stage === 'converting' && !j.percent) ? 'Waiting for the PC' : 'Getting OBS’s sound… ' + pct + '%';
		return { words, act: 'Cancel', progress: pct / 100 };
	}
	const lost = waiting.find((f) => aacSizes[f] === undefined && syncFailed.has(f));
	if (lost) return { words: syncGone.has(lost) ? 'The PC no longer has OBS’s sound' : 'Couldn’t get OBS’s sound', act: 'Try again', wrong: true };
	const swap = waiting.length ? swapStates[r.file] : null;
	if (swap) {
		if (swap.kind === 'working') return { words: 'Putting in OBS’s sound… ' + swap.pct + '%', progress: swap.pct / 100 };
		if (swap.kind === 'room') return { words: 'Not enough room: free ' + swap.needMb + ' MB', act: 'Try again', wrong: true };
		if (swap.kind === 'failed') return { words: NO_LINE_UP, act: 'Try again', wrong: true };
		if (swap.kind === 'after') return { words: IN_WHEN_ENDED };
	}
	if (!waiting.length) return { words: inWords(spans, lengthMs) };
	const here = waiting.filter((f) => aacSizes[f] !== undefined);
	if (spans.some((x) => !swappedHere(x) && x.swapFailed && here.includes(x.file))) return { words: NO_LINE_UP, act: 'Try again', wrong: true };
	if (here.length === waiting.length) return { words: r.live ? IN_WHEN_ENDED : 'OBS’s sound is on this browser' };
	if (spans.some(swappedHere)) return { words: inWords(spans, lengthMs), act: 'Sync' };
	return { words: 'OBS’s sound is on the PC', act: 'Sync' };
}
/** What the line's button does, for every recording of session [r] (or of clip [c]'s part of it) that hasn't gone in. */
function swapDo(r, act, c) {
	const spans = (r.obs || []).filter((x) => !swappedHere(x) && (!c || (x.fromMs < c.endMs && x.toMs > c.startMs)));
	if (act === 'Try again') retrySwap(r.file);
	const files = [...new Set(spans.map((x) => x.file))];
	if (act === 'Cancel') { for (const file of files.filter(soundComing)) wantSync(file, false); return; }
	/* the PC makes one at a time: the first is asked for now, the rest are marked and follow it */
	const todo = files.filter((f) => syncFailed.has(f) || (!state.aacJobs[f] && aacSizes[f] === undefined));
	for (const f of todo) { syncFailed.delete(f); syncGone.delete(f); settings.syncWant = Object.assign({}, settings.syncWant, { [f]: true }); }
	saveSettings();
	if (todo.length && state.link === 'connected' && !files.some((f) => state.aacJobs[f])) wantSync(todo[0], true); else render();
}
/** Whose sound clip [c] of session [r] has: 'obs', 'both' or 'browser'. */
function clipWhose(r, c) {
	let inMs = 0;
	for (const [from, to] of keptParts(c.startMs, c.endMs, c.skips)) for (const x of (r.obs || []).filter(swappedHere)) inMs += Math.max(0, Math.min(to, x.toMs) - Math.max(from, x.fromMs));
	/* under a second is only the seams between two stretches */
	return inMs <= 0 ? 'browser' : keptMs(c) - inMs < 1000 ? 'obs' : 'both';
}
/** The line about clip [c]'s own part of session [r]; null when OBS recorded none of it. */
function clipSoundLine(r, c) {
	if (!r.session) return null;
	const who = clipWhose(r, c);
	if (who === 'obs') return { words: 'OBS’s sound' };
	const spans = (r.obs || []).filter((x) => x.fromMs < c.endMs && x.toMs > c.startMs);
	const line = swapLine(r, sessionLength(r), spans);
	if (!line) return null;
	const now = who === 'both' ? 'OBS and browser sound' : 'Browser’s sound';
	/* without the session's own sound there is nothing for OBS's to go into */
	const act = soundHeld(r.file) ? line.act : undefined;
	if (line.act === 'Sync') return { words: now, act };
	if (line.words === 'OBS’s sound is on this browser' || spans.every(swappedHere)) return { words: now };
	return Object.assign({}, line, { act });
}
/** The clip page's clearer words for [line] and its key; the session's page keeps its own. */
const onClipPage = (line) => Object.assign({}, line, { words: { 'Browser’s sound': 'Using the browser’s sound', 'OBS’s sound': 'Using OBS’s sound',
	'OBS and browser sound': 'Using OBS’s and the browser’s sound' }[line.words] || line.words }, line.act === 'Sync' ? { label: 'Get OBS’s sound' } : null);
/** The player's word for clip [c]'s sound. */
const soundLabel = (r, c) => ({ obs: 'OBS sound', both: 'OBS and browser sound', browser: 'Live sound' })[r.session ? clipWhose(r, c) : 'browser'];
/** The stretches of session [r] (its own time) that are OBS's sound, ones that meet joined. */
function swappedStretches(r) {
	const out = [];
	for (const x of ((r.session && r.obs) || []).filter(swappedHere).sort((a, b) => a.fromMs - b.fromMs)) {
		const last = out[out.length - 1];
		if (last && x.fromMs - last[1] < 1000) last[1] = Math.max(last[1], x.toMs); else out.push([x.fromMs, x.toMs]);
	}
	return out;
}
const stretchTime = (ms) => Math.floor(ms / 3600000) + ':' + pad2(Math.floor(ms / 60000) % 60) + ':' + pad2(Math.floor(ms / 1000) % 60);
/** "OBS sound from 0:12:00 to 1:40:10", for a screen reader; '' when none of it is. */
const swappedWords = (stretches) => (stretches.length ? 'OBS sound ' + stretches.map(([a, b]) => 'from ' + stretchTime(a) + ' to ' + stretchTime(b)).join(' and ') : '');
/** A thin line under the bars where the sound is OBS's: [stretches] of [lengthMs]. */
const obsMarks = (stretches, lengthMs) => stretches.map(([a, b]) => h('span.obs-mark', { 'aria-hidden': 'true',
	style: { left: Math.max(0, Math.min(100, a / lengthMs * 100)) + '%', width: Math.max(0, Math.min(100, b / lengthMs * 100) - Math.max(0, a / lengthMs * 100)) + '%' } }));
/** Of clip [c], along what it keeps. */
const clipStretches = (r, c) => swappedStretches(withOpen(r)).map(([a, b]) => [Math.max(a, c.startMs), Math.min(b, c.endMs)]).filter(([a, b]) => b > a)
	.map(([a, b]) => [timeToKept(c, a), timeToKept(c, b)]).filter(([a, b]) => b > a);
const obsLegend = () => h('div.obs-legend', h('i', { 'aria-hidden': 'true' }), 'OBS sound');
/** One quiet line about OBS's sound: its words, and its button when there is something to do. */
function swapRow(line, key, onAct) {
	const ic = line.wrong ? 'alert' : /^(Using )?OBS’s sound( is in|$)/.test(line.words) ? 'check' : line.progress != null ? 'sync' : 'head';
	return h('div.swap-line' + (line.wrong ? '.wrong' : ''),
		h('div.swap-words', { role: 'status' }, icon(ic, 20), h('span', line.words)),
		line.act ? h('button.swap-act', { type: 'button', 'data-key': 'swap:' + key, onclick: () => onAct(line.act) }, line.label || line.act) : null,
		line.progress != null ? h('div.swap-bar', { 'aria-hidden': 'true' }, h('i', { style: { width: Math.round(line.progress * 100) + '%' } })) : null);
}

/* ---------- the list's cards (ui/PageLogic.kt listSessions) ---------- */
/** A session with a card of its own: it has clips, or sound of its own that is a minute long or has a recording with it. */
const keptSession = (r) => !!r.session && (r.clips.length > 0 || soundMs(r.file) >= 60000 || (soundHeld(r.file) && obsFiles(withOpen(r)).length > 0));
/**
 * The cards: one for each kept session, with the clips marked in it, and one for each OBS recording no session card holds (or
 * that older entries have clips in). {id, r: the session's entry or null, full: with the stretch OBS records now, startedAt,
 * durationMs, live, recording: OBS records it now, files: its OBS recordings, items: its clips as rows, in order}.
 */
function listCards() {
	const all = recordings.map(withOpen), listed = obsRecordings(), known = new Map(obsRecordings(true).map((o) => [o.file, o]));
	const kept = all.filter(keptSession), others = all.filter((r) => !keptSession(r)), held = new Set();
	const sessions = kept.map((full) => {
		const files = obsFiles(full).map((f) => known.get(f)).filter(Boolean);
		for (const o of files) held.add(o.file);
		return { id: full.file, r: recordings.find((q) => q.file === full.file), full, startedAt: full.startedAt, durationMs: sessionLength(full), live: full.live,
			recording: files.some((o) => o.live), files, items: sessionClips(full, files) };
	});
	const loose = listed.map((o) => {
		const items = sessionItems(o.file, others);
		if (held.has(o.file) && !items.length) return null;
		return { id: o.file, r: null, full: null, startedAt: o.startedAt, durationMs: o.durationMs || 0, live: o.live, recording: o.live, files: [o], items };
	}).filter(Boolean);
	return sessions.concat(loose);
}
/** The card holding clip [clipId], else the card with this id (a session's, or an OBS file's), else the one covering that recording. */
function cardFor(id, clipId, cards = listCards()) {
	const its = (k) => k.id === id || k.files.some((o) => o.file === id), has = (k) => !!clipId && k.items.some((x) => x.c.id === clipId);
	/* ids alone can repeat across recordings, so a card that is both wins */
	return cards.find((k) => its(k) && has(k)) || cards.find(has) || cards.find((k) => k.id === id) || cards.find(its);
}
/** A card's length: its longest reach, so no clip falls off its picture. */
const cardLength = (card) => Math.max(1, card.durationMs || 0, ...card.items.map((x) => x.e));
/** A session's clips in its own order; with exactly one recording, numbered as the booth list numbers them. */
function sessionClips(r, files) {
	const one = files.length === 1 ? booth.lists[files[0].file] || [] : [];
	const own = r.clips.slice().sort((a, b) => a.startMs - b.startMs), entry = recordings.find((q) => q.file === r.file) || r;
	const taken = new Set(own.map((c) => (one.find((b) => b.id === c.id) || {}).n).filter(Boolean));
	return own.map((c, i) => {
		const file = homeFile(r, c), fc = file ? forObsFile(r, file).clips.find((x) => x.id === c.id) || null : null;
		const on = file ? (booth.lists[file] || []).find((b) => b.id === c.id) : undefined;
		let n = files.length > 1 ? i + 1 : files.length ? (one.find((b) => b.id === c.id) || {}).n : c.number || i + 1;
		if (!n) { n = i + 1; while (taken.has(n)) n++; taken.add(n); }
		return { r: entry, c, fc, n, by: (on && on.by) || settings.deviceName || 'This browser', on, file, s: c.startMs, e: c.endMs };
	});
}
/** How a card's sound plays, in the card's own time: the session's own, else OBS's copy of a recording of it; null when neither is here. */
function cardSound(card) {
	if (card.r && soundMs(card.id) > 0) {
		const key = 'session:' + card.id, total = cardLength(card);
		const seek = (ms) => { if (player.key !== key) return player.play(key, card.id, 0, total, ms); player.seek(ms); if (player.paused) player.resume(); };
		return { key, total, own: true, play: () => player.play(key, card.id, 0, total, 0), seek, at: () => player.posMs() };
	}
	const o = card.files.find((x) => aacSizes[x.file] !== undefined);
	if (!o) return null;
	const spans = card.r ? obsSpans(card.full).filter((x) => x.file === o.file) : [];
	const toFile = (ms) => { if (!spans.length) return ms; const x = spans.find((y) => ms < y.toMs) || spans[spans.length - 1]; return x.fileStartMs + Math.max(0, ms - x.fromMs); };
	const toCard = (ms) => { if (!spans.length) return ms; const x = spans.find((y) => ms < y.fileStartMs + y.toMs - y.fromMs) || spans[spans.length - 1]; return x.fromMs + Math.max(0, ms - x.fileStartMs); };
	return { key: 'aac:' + o.file, total: cardLength(card), own: false, play: () => player.playAac(o.file), seek: (ms) => playSessionAt(o.file, toFile(ms)), at: () => toCard(player.posMs()) };
}
/** How loud a card is from t0 to t1 of its own time: the session's own sound, else OBS's copy where it recorded. */
function cardLoud(card, all) {
	if (!card.r) return sessionLoud(card.id, all);
	const spans = obsSpans(card.full).filter((x) => aacSizes[x.file] !== undefined);
	const loud = (t0, t1) => {
		const own = Wave.bar(card.id, t0, t1);
		if (own != null) return own / Wave.scale(card.id);
		let best = null;
		for (const x of spans) {
			const a = Math.max(t0, x.fromMs), b = Math.min(t1, x.toMs), rf = 'aac:' + x.file;
			if (b <= a) continue;
			const v = Wave.bar(rf, x.fileStartMs + a - x.fromMs, x.fileStartMs + b - x.fromMs);
			if (v != null) best = Math.max(best || 0, v / Wave.scale(rf));
		}
		return best;
	};
	/* a copy that is in the session is pictured with the session */
	return { loud, files: (soundMs(card.id) ? [card.id] : []).concat([...new Set(spans.filter((x) => !swappedHere(x)).map((x) => 'aac:' + x.file))]) };
}
/** What deleting session [card] takes, and what stays. */
function deleteSessionWords(card) {
	const r = card.full, recordingsCount = card.files.length, minutes = Math.max(1, Math.floor((card.durationMs + 30000) / 60000)), sound = soundMs(card.id) > 0, n = r.clips.length;
	const stays = !recordingsCount ? 'OBS wasn’t recording, so there is no other copy.' : recordingsCount === 1 ? 'The recording stays on the PC.' : 'The ' + recordingsCount + ' recordings stay on the PC.';
	if (!sound && !n) return 'It has no clips and no sound, so nothing else is lost.' + (recordingsCount ? ' ' + stays : '');
	const goes = !sound ? 'Its ' + (n === 1 ? '1 clip is' : n + ' clips are') + ' deleted from this browser.'
		: !n ? 'Its ' + (minutes === 1 ? '1 minute of sound is' : minutes + ' minutes of sound are') + ' deleted from this browser.'
			: 'Its ' + minutes + (minutes === 1 ? ' minute' : ' minutes') + ' of sound and its ' + (n === 1 ? '1 clip' : n + ' clips') + ' are deleted from this browser.';
	return goes + ' ' + stays;
}
/** Asks, then takes a session off with its sound and clips, with Undo; its recordings don't come up as cards by themselves. */
function deleteSession(card) {
	view.ask = { title: 'Delete ' + sessionDate(card.startedAt) + ' now?', label: 'Delete', body: deleteSessionWords(card), run: () => {
		const r = card.r;
		if (player.key === 'session:' + r.file || card.files.some((o) => player.key === 'aac:' + o.file) || r.clips.some((c) => player.key === clipKey(r, c))) player.stop();
		const at = recordings.indexOf(r);
		recordings = recordings.filter((x) => x !== r);
		const left = new Set(recordings.map(withOpen).flatMap(obsFiles));
		const gone = card.files.map((o) => o.file).filter((f) => !left.has(f));
		for (const f of gone) if (state.aacJobs[f]) cancelAac(f);
		const hidden = settings.hiddenObs || [], added = gone.filter((f) => !hidden.includes(f)), want = Object.assign({}, settings.syncWant);
		settings.hiddenObs = hidden.concat(added);
		for (const f of gone) delete settings.syncWant[f];
		saveSettings();
		view.sheet = null;
		saveRecordings();
		offerUndo('Session deleted', () => {
			recordings.splice(Math.min(at, recordings.length), 0, r);
			settings.hiddenObs = settings.hiddenObs.filter((f) => !added.includes(f));
			for (const f of gone) if (f in want) settings.syncWant[f] = want[f];
			saveSettings();
			saveRecordings();
			syncPending();
		}, () => { idb.remove(r.file); releaseCopies([r]); for (const f of gone) dropCopy(f); });
	} };
	render();
}

/**
 * Recordings, in two tabs:
 * - Clips: recordings of the mix made in this browser, whatever OBS was doing, newest first, by day.
 * - OBS recordings: what OBS recorded on the PC while this browser was connected. They stay on the
 *   PC; open one to export its clip list.
 */
/** The tags to offer: the built-in few, then any used before, each once whatever its capitals,
 * in the spelling already in use (so "sermon", once used, isn't offered again as "Sermon"). */
/** A tag as shown: sentence case, whatever capitals it was typed with ("sermon" shows as "Sermon"). */
const tagLabel = (t) => (t ? t.charAt(0).toUpperCase() + t.slice(1) : t);

/** A tag to choose: a check mark when it's on, so "on" doesn't rest on a shade of grey alone. */
const tagPill = (t, on, onclick, { text, ...extra } = {}) => h('button.pill-filter' + (on ? '.on' : ''), Object.assign({ type: 'button', 'aria-pressed': String(on), onclick }, extra),
	on ? icon('check', 16) : null, text || tagLabel(t));

function tagChoices(extra = []) {
	const used = recordings.flatMap((x) => x.clips.flatMap((k) => k.tags || []));
	const spelled = new Map();
	for (const t of [...used, ...extra]) if (!spelled.has(t.toLowerCase())) spelled.set(t.toLowerCase(), t);
	const out = new Map();
	for (const t of ['Sermon', 'Worship', 'Prayer', 'Announcement', 'Testimony', ...used, ...extra]) {
		const k = t.toLowerCase();
		if (!out.has(k)) out.set(k, spelled.get(k) || t);
	}
	return [...out.values()];
}

/** Every tag in use, with how many clips have it; choosing one filters the list. */
function tagSheet(tags, uses) {
	return openBox(box({ id: 'tags-title', title: 'Tags', sub: 'Choose one to show only its clips', onClose: () => { view.tagSheet = false; render(); },
		body: h('div.pill-row', tags.map((t) => tagPill(t, view.tag === t, () => { view.tag = view.tag === t ? null : t; view.tagSheet = false; render(); },
			{ text: tagLabel(t) + ' · ' + uses.get(t) }))) }));
}


/* =============================================================== Recordings: one list
 * By day, newest first: each OBS recording (a session) opens and folds in place, its header staying
 * where it was. Open, it has the session's real sound with each clip numbered (tap or drag plays from
 * there, a number shows its clip), the clip list's one line, and its clips as numbered rows. Searching
 * or any chip but All gives a flat list of the matching clips under "day · session". */
const rl = { seen: new Set(), anim: null, io: null, shown: [], loading: new Set(), pad: 0, ros: [], vids: new Map() };
const reducedMotion = () => matchMedia('(prefers-reduced-motion: reduce)').matches;
/** The room kept under the list after a fold near its foot (so the header could stay put); scrolling up gives it back. */
function rlPad() {
	const m = $('.main'), sp = m && m.querySelector('.rl-pad');
	if (!sp) return;
	sp.style.height = rl.pad + 'px';
	if (m.rlPadWatch) return;
	m.rlPadWatch = true;
	let last = m.scrollTop;
	m.addEventListener('scroll', () => {
		const pad = m.querySelector('.rl-pad');
		if (rl.pad && m.scrollTop < last && pad) { rl.pad = Math.max(0, rl.pad - (last - m.scrollTop)); pad.style.height = rl.pad + 'px'; }
		last = m.scrollTop;
	}, { passive: true });
}
/** A recording's newest videos, once per rebuild of the list. */
const rlVideos = (file) => { if (!rl.vids.has(file)) rl.vids.set(file, latestVideos(file)); return rl.vids.get(file); };
/** clipVideoInfo for a row, from what sessionItems already worked out (its part in the file, its place on the booth list). */
function rlVideoInfo(x) {
	if (!booth.available) return null;
	boothLoad(x.file);
	const v = clipVideo(x.r, x.c, x.file, rlVideos), onList = x.on, vfile = v ? v.file : x.file;
	return { file: x.file, vfile, fileClip: x.fc, onList, v, changed: !!(v && vfile === x.file && v.state === 'done' && onList && v.sig && onList.sig && Moved.differs(v.clipId, v.sig, onList.sig, [v.title, onList.title])), controller: state.canSendClipList };
}
/** A session's clips in its OBS file's order, numbered as the booth list numbers them. */
function sessionItems(file, all) {
	const boothList = booth.lists[file] || [];
	return all.flatMap((r) => forObsFile(r, file).clips.map((fc) => [r, r.clips.find((x) => x.id === fc.id), fc])).filter((x) => x[1])
		.sort((a, b) => a[2].startMs - b[2].startMs)
		.map(([r, c, fc], i) => { const on = boothList.find((b) => b.id === fc.id); return { r: recordings.find((q) => q.file === r.file) || r, c, fc, n: on ? on.n : c.number || i + 1, by: (on && on.by) || settings.deviceName || 'This browser', on, file, s: fc.startMs, e: fc.endMs }; });
}
/** How loud a session (in its OBS file's times) is from t0 to t1, from this browser's own copy of the mix; null where it has none. */
function sessionLoud(file, all) {
	const spans = all.flatMap((r) => obsSpans(r).filter((x) => x.file === file).map((x) => ({ rf: r.file, a: fileStart(x), b: fileStart(x) + x.toMs - x.fromMs, from: x.fromMs })));
	const aac = aacSizes[file] !== undefined ? 'aac:' + file : null;
	const loud = (t0, t1) => {
		let best = null;
		const own = aac ? Wave.bar(aac, t0, t1) : null;
		if (own != null) best = own / Wave.scale(aac);
		for (const s of spans) {
			const a = Math.max(t0, s.a), b = Math.min(t1, s.b);
			if (b <= a) continue;
			const v = Wave.bar(s.rf, s.from + a - s.a, s.from + b - s.a);
			if (v != null) best = Math.max(best || 0, v / Wave.scale(s.rf));
		}
		return best;
	};
	return { loud, files: [...new Set(spans.map((s) => s.rf))].concat(aac ? [aac] : []) };
}
/** Reads a recording's sound for the list's pictures (once a picture of it is seen), and repaints the pictures as it comes. */
function rlLoad(rf) {
	const may = () => view.name === 'recordings' && !listeningLive() && !view.edit && !view.fullPlayer && !document.querySelector('dialog.studio');
	/* asked for again while it is being read, the list takes the reading back */
	if (rl.repainting || !may()) return;
	rl.loading.add(rf);
	/* only that recording's pictures; repainting must not start the reading again (that would loop) */
	const repaint = () => {
		rl.repainting = true;
		try { for (const el of document.querySelectorAll('#view [data-lazy]')) if (rl.seen.has(el.dataset.lazy) && el._fill && (el.dataset.rf || '').split('\n').includes(rf)) el._fill(); } finally { rl.repainting = false; }
	};
	/* it gives way to the editors and the player, which read the same sound in their own order; the next rebuild carries on.
	 * However it ends (done, no audio context, a read that fails), the recording may be asked for again */
	let out;
	try { out = Wave.loadAll(rf, () => (may() ? 0 : null), repaint); } catch { out = null; }
	Promise.resolve(out).catch(() => {}).finally(() => rl.loading.delete(rf));
}
/** A picture filled in only once it's seen (its sound, its frame): [fill] runs then, and again as the sound comes. */
function lazy(el, id, fill, files) {
	el.dataset.lazy = id;
	el.dataset.rf = (files || []).join('\n');
	el._fill = () => fill(el);
	if (rl.seen.has(id)) fill(el);
	return el;
}
/** After a rebuild: watch the pictures not seen yet. */
function rlWatch() {
	if (rl.io) rl.io.disconnect();
	const main = $('.main');
	if (!main || !window.IntersectionObserver) { for (const el of document.querySelectorAll('#view [data-lazy]')) { rl.seen.add(el.dataset.lazy); el._fill(); } return; }
	rl.io = new IntersectionObserver((list) => {
		for (const e of list) if (e.isIntersecting) { const el = e.target; rl.io.unobserve(el); if (!rl.seen.has(el.dataset.lazy)) { rl.seen.add(el.dataset.lazy); el._fill(); } }
	}, { root: main, rootMargin: '300px 0px' });
	/* what is on screen now is filled at once: rebuilds can come faster than the observer answers */
	const m = main.getBoundingClientRect(), top = m.top - 300, bottom = m.bottom + 300;
	for (const el of document.querySelectorAll('#view [data-lazy]')) {
		if (rl.seen.has(el.dataset.lazy)) continue;
		const r = el.getBoundingClientRect();
		if (r.bottom >= top && r.top <= bottom && r.height) { rl.seen.add(el.dataset.lazy); el._fill(); } else rl.io.observe(el);
	}
}
/** Words found lit: [text] with each place [q] is in it marked. */
function lit(text, q) {
	if (!q) return text;
	/* compared place by place in the words as they are, so letters whose small form is longer (İ) can't shift the marks */
	const out = [];
	let at = 0;
	for (let i = 0; i < text.length;) {
		let n = 0;
		for (let k = 1; k <= text.length - i && k <= q.length * 2; k++) { const low = text.slice(i, i + k).toLowerCase(); if (low === q) { n = k; break; } if (!q.startsWith(low)) break; }
		if (n) { out.push(text.slice(at, i), h('mark.rl-lit', text.slice(i, i + n))); i += n; at = i; } else i++;
	}
	out.push(text.slice(at));
	return out.filter((x) => x !== '');
}
/** Starts Select with this clip: a long press (or the mouse's right button) on a row. */
function holdToSelect(el, key) {
	let timer = 0, fired = false;
	const start = (finger) => { rl.heldAt = Date.now(); rl.swallow = finger; view.selected = new Set([key]); feedback.tap(); render(); };
	el.addEventListener('pointerdown', (e) => {
		if (e.button !== 0 || view.selected || e.pointerType === 'mouse') return;
		fired = false;
		timer = setTimeout(() => { fired = true; start(true); }, 550);
	});
	for (const ev of ['pointerup', 'pointerleave', 'pointercancel', 'pointermove']) el.addEventListener(ev, (e) => { if (ev !== 'pointermove' || Math.abs(e.movementY) + Math.abs(e.movementX) > 6) clearTimeout(timer); });
	el.addEventListener('click', (e) => { if (fired) { fired = false; e.stopImmediatePropagation(); e.preventDefault(); } }, true);
	el.addEventListener('contextmenu', (e) => { e.preventDefault(); clearTimeout(timer); if (!view.selected && !fired) start(false); });
}

/**
 * One clip as a numbered row: its picture (the video's frame or its real sound, a tap plays it), the
 * name, its time and who made it, ONE status line, at most one button (Download, Update, Try again),
 * and ⋮ with everything else. The rest of the row opens Clip info. While selecting, a tap picks it.
 */
function clipItemRow(x, q) {
	const { r, c } = x, key = clipKey(r, c), file = x.file;
	const vi = file ? rlVideoInfo(x) : null, s = vi ? videoStand(r, c, vi) : null;
	const selecting = !!view.selected, picked = selecting && view.selected.has(key);
	rl.shown.push(key);
	/* the click that comes when the finger lifts after a long press must not undo it */
	const pick = () => { if (rl.swallow && Date.now() - (rl.heldAt || 0) < 900) { rl.swallow = false; return; } if (picked) view.selected.delete(key); else view.selected.add(key); render(); };
	const hasVideo = !!(vi && vi.v && vi.v.state === 'done');
	const on = nowPlaying() === key, playing = on && !player.paused;
	const tid = (hasVideo ? 'still:' : 'snd:') + key;
	const thumb = lazy(h('button.sp-thumb' + (hasVideo ? '.video' : ''), { type: 'button', 'data-key': 'thumb:' + cssId(c.id), tabindex: selecting ? '-1' : undefined,
		'aria-label': (playing ? 'Stop ' : on ? 'Carry on playing ' : 'Play ') + shortName(c) + '. ' + (x.n || '') + ', ' + clipLength(keptMs(c)) + (hasVideo ? '' : waveSaid(waveState(r.file, c.startMs, c.endMs))),
		onclick: selecting ? pick : () => (playing ? player.stop() : on ? player.toggle() : player.play(key, r.file, c.startMs, c.endMs, c.startMs, c.skips)) },
	hasVideo ? null : h('div.sp-tbars.flat', { 'aria-hidden': 'true' }),
	h('span.sp-tnum', { 'aria-hidden': 'true' }, String(x.n || '·')), ' ', h('span.sp-tlen', { 'aria-hidden': 'true' }, clipLength(keptMs(c))),
	on ? h('span.sp-ton', { 'aria-hidden': 'true' }, icon(playing ? 'stop' : 'play', 22)) : null), tid, (el) => {
		if (hasVideo) { const u = heroStill(file, x.fc.startMs + Math.min(3000, keptMs(x.fc) / 3)); el.dataset.still = file + '@' + Math.round(x.fc.startMs + Math.min(3000, keptMs(x.fc) / 3)); if (u) el.style.backgroundImage = 'url("' + u + '")'; return; }
		const old = el.querySelector('.sp-tbars');
		if (old) soundBars(22, clipLoud(r, c, 22), 'sp-tbars', old, waveState(r.file, c.startMs, c.endMs)); // drawn into its own place, again as the sound comes
		rlLoad(r.file);
	}, [r.file]);
	/* at most one button: Download, Update, or Try again */
	const rbtn = (cls, label, ...body) => h('button.sp-rbtn' + cls, { type: 'button', 'data-key': 'row-act:' + cssId(c.id), 'aria-label': label, title: label, onclick: s.fn }, body);
	const btn = selecting || !s ? null : s.act === 'download' ? rbtn('.round-dl', s.full, icon('down', 22))
		: s.act === 'update' ? rbtn('.warn', s.full, 'Update')
			: s.step === 'failed' && s.act === 'again' ? rbtn('.tonal', 'Try again: ' + s.full, 'Try again') : null;
	const flash = spFlash && spFlash.id === c.id && Date.now() < spFlash.until;
	const later = s && s.hasWish && (s.step === 'waiting' || s.step === 'extracting') ? s.note : null;
	const state = !s ? null : s.step === 'extracting' ? queuePill(s.short, s.extracted, later) : s.step === 'waiting' ? queuePill(s.short, null, later)
		: h('span.sp-state.tone-' + s.tone, icon(s.ic, 16), s.short, ' ', s.short2 ? h('span.sp-missing', s.short2) : null);
	const tags = settings.showTags !== false && (c.tags || []).length ? h('span.row-tags', c.tags.map((t) => [h('span.row-tag', lit(tagLabel(t), q)), ' '])) : null;
	const name = clipLabel(c) || shortName(c);
	const when = (x.fc ? tc(x.fc.startMs) : clockAt(r, c.startMs)) + ' · ' + x.by;
	const open = h('button.sp-open', { type: 'button', 'data-key': 'open:' + cssId(c.id),
		role: selecting ? 'checkbox' : undefined, 'aria-checked': selecting ? String(picked) : undefined,
		/* the words as they stand on the row, then what they don't say */
		'aria-label': (selecting ? '' : 'Clip info: ') + name + ', ' + when + (s ? '. ' + s.short + (s.short2 ? ', ' + s.short2 : '') + (later ? '. ' + later : '') : '')
			+ (tags ? '. ' + c.tags.map(tagLabel).join(' ') : '') + (name === clipName(c, r) ? '' : '. ' + clipName(c, r)) + (c.fav ? ', starred' : ''),
		onclick: selecting ? pick : () => { view.pgFocus = 'open:' + cssId(c.id); view.sheet = { clip: key }; view.sheetMode = 'clip'; render(); } },
	h('b', c.fav ? h('span.rl-star', { 'aria-hidden': 'true' }, icon('starOn', 14)) : null, lit(name, q)), ' ',
	h('small', when), ' ',
	state, ' ', tags);
	if (!selecting) holdToSelect(open, key);
	return h('div.sp-row' + (flash ? '.flash' : '') + (on ? '.playing' : '') + (selecting ? '.selecting' : '') + (picked ? '.picked' : ''), { 'data-clip': cssId(c.id) },
		selecting ? h('span.rl-check', { 'aria-hidden': 'true', onclick: pick }, picked ? icon('check', 18) : null) : null,
		thumb, open, btn,
		selecting ? null : h('button.round.sp-more', { type: 'button', 'data-key': 'more:' + cssId(c.id), 'aria-label': 'More for ' + shortName(c), 'aria-haspopup': 'dialog',
			onclick: () => { view.pgFocus = 'more:' + cssId(c.id); view.spMenu = key; render(); } }, icon('moreV', 22)));
}

/** A card's sound, open: Play (or where its sync stands) and the sound with its clips numbered, as a slider. */
function sessionSound(card, loud) {
	const file = card.id, sid = cssId(file), items = card.items;
	const total = cardLength(card);
	const snd = cardSound(card), canPlay = !!snd, sk = snd && snd.key;
	/* what there is to say of a recording whose sound isn't here */
	const o = card.files.find((x) => x.live) || card.files.find((x) => aacSizes[x.file] === undefined);
	const st = o ? obsState(o) : { action: card.recording ? 'none' : 'gone', pct: 0 };
	const noSound = st.action === 'none' ? 'OBS is still recording. Its sound can come to this browser once it stops.'
		: st.action === 'stop' ? 'The sound is still coming to this browser, ' + Math.floor(st.pct) + '%.'
			: o ? 'The session’s sound isn’t in this browser yet. Sync it first.' : 'This browser kept no sound of this session.';
	const loaded = !!snd && player.key === sk, sounding = loaded && !player.paused;
	/* Play's place: Play/Pause once the sound is here, else where its sync stands */
	const playBtn = canPlay ? h('button.sp-play', { type: 'button', 'data-key': 'sp-play:' + sid, 'aria-label': (sounding ? 'Pause' : 'Play') + ' the session',
		onclick: () => (sounding ? player.pause() : loaded ? player.resume() : snd.play()) }, icon(sounding ? 'pause' : 'play', 26))
		: st.action === 'stop' ? h('button.sp-play.ring', { type: 'button', 'data-key': 'sp-play:' + sid, 'aria-label': 'Cancel the sync, ' + Math.floor(st.pct) + '%', style: { background: 'conic-gradient(var(--blue) 0 ' + st.pct + '%, var(--control) ' + st.pct + '% 100%)' }, onclick: () => wantSync(o.file, false) }, h('span', icon('close', 22)))
			: st.action === 'save' || st.action === 'retry' ? h('button.sp-play.save', { type: 'button', 'data-key': 'sp-play:' + sid, disabled: !st.enabled, 'aria-label': (st.action === 'retry' ? 'Try again: sync' : 'Sync') + ' the session’s sound', onclick: () => (card.r ? swapDo(card.full, st.action === 'retry' ? 'Try again' : 'Sync') : saveAac(o.file)) }, icon(st.action === 'retry' ? 'sync' : 'down', 24))
				: st.action === 'none' ? h('span.sp-play.live', { role: 'img', 'aria-label': 'Recording now' }, h('i'))
					: h('button.sp-play', { type: 'button', 'data-key': 'sp-play:' + sid, disabled: true, 'aria-label': 'Play the session: no sound in this browser' }, icon('play', 26));
	const N = 84;
	const marks = card.r ? swappedStretches(card.full) : [];
	const wave = h('div.sp-wave', { role: 'slider', tabindex: '0', 'data-key': 'sp-wave:' + sid, 'aria-label': 'The session’s sound. Tap or drag to play from that moment' + waveSaid(waveStates(loud.files)) + (marks.length ? '. ' + swappedWords(marks) : ''),
		'aria-valuemin': '0', 'aria-valuemax': String(Math.round(total / 1000)) },
	items.map((x) => h('span.sp-lit', { style: { left: (x.s / total * 100) + '%', width: Math.max(0.6, (x.e - x.s) / total * 100) + '%' } })),
	lazy(h('div.sp-bars.flat', { 'aria-hidden': 'true' }), 'wave:' + file, (el) => {
		soundBars(N, (k, n) => loud.loud(total * k / n, total * (k + 1) / n), 'sp-bars', el, waveStates(loud.files));
		for (const rf of loud.files) rlLoad(rf);
	}, loud.files),
	obsMarks(marks, total), h('i.sp-line'), h('span.sp-bubble'));
	const time = h('span.rl-time', { 'aria-hidden': 'true' });
	let was = '';
	const place = () => {
		const dragging = spDrag && spDrag.file === file, ms = dragging ? spDrag.ms : snd && player.key === sk ? snd.at() : null;
		/* only what changed is written: the timer runs for every open session */
		const now = dragging + ':' + (ms == null ? '' : Math.round(ms / 250));
		if (now === was) return;
		was = now;
		const line = wave.querySelector('.sp-line'), bub = wave.querySelector('.sp-bubble');
		line.hidden = ms == null;
		if (ms != null) line.style.left = Math.min(100, ms / total * 100) + '%';
		bub.hidden = !dragging;
		if (dragging) { bub.textContent = hms(ms); bub.style.left = Math.max(8, Math.min(92, ms / total * 100)) + '%'; }
		/* the time shows while it plays */
		time.textContent = !dragging && ms != null ? hms(ms) + ' / ' + hms(total) : '';
		wave.setAttribute('aria-valuenow', String(Math.round((ms || 0) / 1000)));
		wave.setAttribute('aria-valuetext', ms == null ? 'Not playing · ' + hms(total) + ' long' : hms(ms) + ' of ' + hms(total));
	};
	wave._place = place;
	place();
	const timer = setInterval(() => { if (!wave.isConnected) clearInterval(timer); else place(); }, 250);
	const current = () => document.querySelector('.rl-sess[data-sess="' + sid + '"] .sp-wave');
	wave.addEventListener('pointerdown', (e) => {
		if (e.button !== 0) return;
		if (!canPlay) { toast(noSound); return; }
		const at = (x) => { const b = (current() || wave).getBoundingClientRect(); return Math.max(0, Math.min(total, (x - b.left) / Math.max(1, b.width) * total)); };
		spDrag = { file, ms: at(e.clientX), id: e.pointerId };
		place();
		const move = (ev) => { if (!spDrag || ev.pointerId !== spDrag.id) return; spDrag.ms = at(ev.clientX); const w = current(); if (w) w._place(); };
		const up = (ev) => {
			if (!spDrag || ev.pointerId !== spDrag.id) return;
			window.removeEventListener('pointermove', move); window.removeEventListener('pointerup', up); window.removeEventListener('pointercancel', up);
			const ms = spDrag.ms;
			spDrag = null;
			if (ev.type === 'pointerup') snd.seek(ms);
			const w = current(); if (w) w._place();
		};
		window.addEventListener('pointermove', move); window.addEventListener('pointerup', up); window.addEventListener('pointercancel', up);
	});
	wave.addEventListener('keydown', (e) => {
		const step = e.shiftKey ? 60000 : 10000, now = snd && player.key === sk ? snd.at() : 0;
		const to = e.key === 'ArrowLeft' || e.key === 'ArrowDown' ? now - step : e.key === 'ArrowRight' || e.key === 'ArrowUp' ? now + step : e.key === 'Home' ? 0 : e.key === 'End' ? total - 5000 : null;
		if (to === null && e.key !== 'Enter' && e.key !== ' ') return;
		e.preventDefault();
		if (!canPlay) return toast(noSound);
		if (to === null) return sounding ? player.pause() : loaded ? player.resume() : snd.play();
		snd.seek(Math.max(0, Math.min(total, to)));
	});
	/* a number over each clip (closer than 22 px, they share one pill, "3–4"); a tap shows that clip in the list */
	const nums = h('div.sp-nums');
	const paintNums = (w) => {
		const groups = [];
		for (const x of items) {
			const px = (x.s + x.e) / 2 / total * w, g = groups[groups.length - 1];
			if (g && px - g.last < 22) { g.list.push(x); g.last = px; } else groups.push({ list: [x], first: px, last: px });
		}
		nums.replaceChildren(...groups.map((g) => {
			const a = g.list[0], b = g.list[g.list.length - 1], many = g.list.length > 1;
			return h('button.sp-num' + (many ? '.many' : ''), { type: 'button', 'data-key': 'num:' + cssId(a.c.id), style: { left: Math.max(12, Math.min(w - 12, (g.first + g.last) / 2)) + 'px' },
				'aria-label': (many ? 'Clips ' + a.n + ' to ' + b.n : 'Clip ' + a.n) + ', show in the list', onclick: () => showClip(a.c.id) }, many ? a.n + '–' + b.n : String(a.n));
		}));
	};
	paintNums(spNumsW || Math.max(200, Math.min(innerWidth, 420) - 110));
	if (window.ResizeObserver) rl.ros.push(new ResizeObserver(() => { const w = nums.clientWidth; if (w && Math.abs(w - spNumsW) > 1) { spNumsW = w; } if (w) { const f = document.activeElement, k = f && nums.contains(f) ? f.dataset.key : null; paintNums(w); if (k) { const b = nums.querySelector('[data-key="' + k + '"]'); if (b) b.focus({ preventScroll: true }); } } }));
	if (rl.ros.length) rl.ros[rl.ros.length - 1].observe(nums);
	return h('div.rl-sound', { 'aria-label': 'The session’s sound', role: 'group' }, playBtn, h('div.rl-wavecol', items.length ? nums : h('div.sp-nums'), wave, marks.length ? obsLegend() : null, time));
}
/** A tap on a number: its clip scrolled into view and flashed. */
function showClip(id) {
	spFlash = { id, until: Date.now() + 1600 };
	const row = document.querySelector('#view .sp-row[data-clip="' + cssId(id) + '"]');
	if (!row) return;
	row.classList.remove('flash'); void row.offsetWidth; row.classList.add('flash');
	row.scrollIntoView({ block: 'center', behavior: reducedMotion() ? 'auto' : 'smooth' });
	const open = row.querySelector('.sp-open');
	if (open) open.focus({ preventScroll: true });
}
/** Opens or folds a session in place: its header stays where it was on the screen. */
function foldSession(file) {
	const sid = cssId(file), main = $('.main');
	const headOf = () => document.querySelector('#view .rl-sess[data-sess="' + sid + '"] .rl-shead');
	const h0 = headOf(), before = h0 ? h0.getBoundingClientRect().top : null;
	const opening = view.closedClips.has(file);
	const go = () => {
		if (opening) view.closedClips.delete(file); else view.closedClips.add(file);
		rl.anim = opening ? file : null;
		render();
		const h1 = headOf(), m = $('.main');
		if (before != null && h1 && m) {
			/* near the foot the list may now be too short to keep it there: room is made below, and given back as it scrolls up */
			const want = m.scrollTop + h1.getBoundingClientRect().top - before, max = m.scrollHeight - m.clientHeight;
			if (want > max) { rl.pad += want - max; rlPad(); }
			m.scrollTop = want;
		}
		const k = document.querySelector('#view .rl-sess[data-sess="' + sid + '"] .rl-name');
		if (k && main && document.activeElement === document.body) k.focus({ preventScroll: true });
	};
	const body = !opening && h0 && !reducedMotion() ? h0.parentNode.querySelector('.rl-open') : null;
	if (body && body.animate) {
		body.style.overflow = 'hidden';
		body.animate([{ height: body.offsetHeight + 'px', opacity: 1 }, { height: '0px', opacity: 0 }], { duration: 180, easing: 'cubic-bezier(.2,0,0,1)' }).onfinish = go;
		return;
	}
	go();
}
/**
 * Goes to a session in Recordings, open and at the top, from anywhere (Monitor, a link, coming back
 * from an editor). With [clipId] that clip is shown and flashed too.
 */
function openSession(id, clipId) {
	const card = cardFor(id, clipId), file = card ? card.id : id;
	view.name = 'recordings'; view.q = ''; view.tag = null; view.favOnly = false; view.videoOnly = false; view.noteOnly = false;
	view.selected = null; view.spMenu = null; view.recMenu = false;
	view.closedClips = view.closedClips || new Set();
	view.closedClips.delete(file);
	render();
	const sec = document.querySelector('#view .rl-sess[data-sess="' + cssId(file) + '"]'), m = $('.main'), head = $('#view .rl-head');
	if (sec && m) m.scrollTop += sec.getBoundingClientRect().top - m.getBoundingClientRect().top - (head ? head.offsetHeight : 0);
	if (clipId) setTimeout(() => showClip(clipId), 60);
}

/** A session's time in a pill of its date's colour; the date shows under it once the date's heading has scrolled away. */
const clockMinutes = (at) => pad2(new Date(at).getHours()) + ':' + pad2(new Date(at).getMinutes());
/* (the date is the stylesheet's to show, so the header's name is the same stuck or not; a recording in the box of the day before
   always shows it) */
const timePill = (at, day = at) => h('span.rl-pill' + (new Date(at).toDateString() !== new Date(day).toDateString() ? '.dated' : ''), { 'aria-hidden': 'true' }, h('b', clockMinutes(at)), h('small', { 'data-date': new Date(at).getDate() + ' ' + dateSaid(at, { month: 'short' }) }));
/**
 * One session in its date's box, as one card: its header (time, length and clips, an exception line, open: the OBS
 * files' names; ⋮, the chevron), then folded its sound as a strip, or open everything in it. [found]: the clips a search or chip
 * matched; the header then opens the session.
 */
function sessionSection(card, all, found = null, day = card.startedAt) {
	const file = card.id, sid = cssId(file), open = !found && !view.closedClips.has(file), items = found || card.items;
	const names = card.files.map((o) => fileBase(o.file)).join(' · ');
	const videos = booth.available ? items.filter((x) => { const v = x.file && clipVideo(x.r, x.c, x.file, rlVideos); return v && v.state === 'done'; }).length : 0;
	const facts = [hms(card.durationMs || 0) + (card.live ? ' so far' : ''), found ? items.length + ' of ' + clipsText(card.items.length) : items.length ? clipsText(items.length) : 'no clips', videos ? (videos === 1 ? '1 video' : videos + ' videos') : null].filter(Boolean).join(' · ');
	/* a second line only for an exception: recording now, OBS's sound on its way, a sync that didn't work */
	const line = card.r && card.files.length ? swapLine(card.full, card.durationMs) : null;
	let exc = null;
	if (card.recording) exc = ['Recording now', 'rec'];
	else if (line) { if (!open && (line.wrong || line.progress != null)) exc = [line.words, line.wrong ? 'amber' : 'blue']; } else {
		const st = card.files.map(obsState).find((x) => x.action === 'stop' || x.action === 'retry');
		if (st) exc = [st.line, st.action === 'stop' ? 'blue' : 'amber'];
	}
	/* a folded card says when the PC's list is behind (the open one has its line) */
	const behind = !open && !found && card.files.some((o) => (items.some((x) => x.file === o.file) || sentList(o.file)) && listStateFor(o.file).kind === 'changed');
	const toggle = found ? () => openSession(file) : () => foldSession(file);
	/* spoken: its date and time, so two sessions of a day don't sound alike */
	const spoken = sessionDate(card.startedAt);
	const olderList = state.canSendClipList ? 'The PC has an older list' : 'The booth has an older list';
	const head = h('div.rl-shead',
		h('button.rl-name', { type: 'button', 'data-key': 'sess:' + sid, 'aria-expanded': found ? null : String(open), onclick: toggle, 'aria-label': (found ? 'Open the session ' : '') + clockMinutes(card.startedAt) + ', ' + facts + (exc ? ', ' + exc[0] : '') + (behind ? ', ' + olderList : '') + (open && names ? ', ' + names : '') + '. ' + sessionDate(card.startedAt) },
			timePill(card.startedAt, day), ' ',
			h('span.rl-words', h('b.rl-title', facts), ' ', exc ? h('small.rl-exc.' + exc[1], { 'aria-live': 'polite' }, exc[0]) : null, ' ',
				behind ? h('small.rl-exc.amber', olderList) : null, ' ',
				/* open: the OBS files' own names, to match them with the files on the PC */
				open && names ? h('small.rl-file', names) : null)),
		h('button.round.rl-more', { type: 'button', 'data-key': 'sess-more:' + sid, 'aria-label': 'More about ' + spoken, 'aria-haspopup': 'dialog',
			onclick: () => { view.pgFocus = 'sess-more:' + sid; view.sheet = { card: file }; view.sheetMode = 'clip'; render(); } }, icon('moreV', 22)),
		found ? null : h('button.round.rl-chev' + (open ? '.up' : ''), { type: 'button', 'aria-expanded': String(open), 'aria-label': (open ? 'Fold ' : 'Open ') + spoken, onclick: toggle }, icon('chevDown', 24)));
	const box = 'section.rl-card.rl-sess';
	if (found) return h(box + '.found', { 'data-sess': sid }, head, h('div.sp-rows', items.map((x) => clipItemRow(x, (view.q || '').trim().toLowerCase()))));
	const loud = cardLoud(card, all);
	if (!open) {
		const total = cardLength(card), N = 72, marks = card.r ? swappedStretches(card.full) : [];
		const bars = lazy(h('div.sp-bars.flat', { 'aria-hidden': 'true' }), 'strip:' + file, (el) => {
			soundBars(N, (k, n) => loud.loud(total * k / n, total * (k + 1) / n), 'sp-bars', el, waveStates(loud.files));
			for (const rf of loud.files) rlLoad(rf);
		}, loud.files);
		return h(box, { 'data-sess': sid }, head,
			h('div.rl-strip', { 'aria-hidden': 'true', onclick: toggle },
				items.map((x) => h('span.sp-lit', { style: { left: (x.s / total * 100) + '%', width: Math.max(0.6, (x.e - x.s) / total * 100) + '%' } })), bars, obsMarks(marks, total)),
			marks.length ? h('span.sr', swappedWords(marks)) : null,
			waveStates(loud.files) === 'wave' ? null : h('span.sr', WAVE_WORDS[waveStates(loud.files)]));
	}
	const controller = state.canSendClipList;
	const rows = items.length ? h('div.sp-rows', items.map((x) => clipItemRow(x, '')))
		: h('div.sp-empty', h('span.sp-empty-ic', { 'aria-hidden': 'true' }, icon('cut', 34)), h('b', 'No clips yet'),
			h('p', card.recording ? 'Press Start clip on Monitor at the moment you want, or hold it for 1 second to save the last ' + lastSecWords() + '. The clip shows here.'
				: card.r ? 'No clips in this session. Clips are made on Monitor.' : 'No clips in this recording. Clips are made on Monitor while it records.'),
			card.recording ? h('button.btn.tonal', { type: 'button', onclick: () => { view.name = 'monitor'; render(); } }, 'Go to Monitor') : null);
	const lists = clipListLine(card);
	const body = h('div.rl-open' + (rl.anim === file ? '.rl-in' : ''),
		h('div.rl-side', sessionSound(card, loud), line ? swapRow(line, sid, (act) => swapDo(card.full, act)) : null, lists),
		h('div.rl-rows', rows, !controller && items.some((x) => x.file) ? h('div.small.sp-lock', icon('lock', 16), 'Only the controller can get video from the PC') : null));
	return h(box + '.open', { 'data-sess': sid }, head, body);
}
/** "1 clip · not in an OBS recording": a card of clips no OBS recording holds, of one day. */
function looseCard(rows, of = rows.length) {
	const facts = (of === rows.length ? clipsText(of) : rows.length + ' of ' + clipsText(of)) + ' · not in an OBS recording';
	return h('section.rl-card.loose', h('div.rl-shead', h('div.rl-name', h('span.rl-words', h('h4.rl-title', 'No recording'), h('small.rl-facts', facts)))), h('div.sp-rows', rows));
}
/** Colours a glance could take for one another: the same, blue by violet, violet by rose. */
const alikeHues = (a, b) => a === b || [a, b].sort().join() === 'sun,week' || [a, b].sort().join() === 'other,week';
/**
 * A colour for each date box, [days] newest first: the day's own, unless that would sit by a box of the same or a look-alike
 * colour. Chosen from the oldest up, so a new day on top never recolours the ones under it.
 */
function boxHues(days) {
	const out = new Array(days.length);
	let below = null;
	for (let i = days.length - 1; i >= 0; i--) {
		out[i] = [dayHue(days[i]), 'sun', 'sat', 'week', 'other'].find((x) => below === null || !alikeHues(x, below));
		below = out[i];
	}
	return out;
}
/** Each date's colour over the whole list, by its day: the OBS recordings' and the loose clips' days. */
function dayHues(obs, looseAts = []) {
	const days = new Map();
	for (const at of obs.map((o) => o.startedAt).concat(looseAts).sort((a, b) => b - a)) { const d = new Date(at).toDateString(); if (!days.has(d)) days.set(d, at); }
	const hues = boxHues([...days.values()]);
	return new Map([...days.keys()].map((d, i) => [d, hues[i]]));
}
/** A date's heading scrolls with its box; a session header stuck with that heading scrolled away shows the date too. */
function rlStuck() {
	const main = $('.main');
	if (!main) return;
	const look = () => {
		const top = main.getBoundingClientRect().top;
		for (const head of main.querySelectorAll('.day-box .rl-shead')) {
			const day = head.closest('.day-box').querySelector('.day-head'), r = head.getBoundingClientRect();
			head.classList.toggle('stuck', day.getBoundingClientRect().bottom <= r.top + 1 && r.top > top && day.getBoundingClientRect().bottom < top + ($('#view .rl-head') ? $('#view .rl-head').offsetHeight : 0));
		}
	};
	if (!main.rlStuckWatch) { main.rlStuckWatch = true; main.addEventListener('scroll', () => main.rlStuck(), { passive: true }); }
	main.rlStuck = look;
	look();
}

/* ---------- Videos: every finished video on the PC, under the day it was made ---------- */
const finishedVideos = () => booth.jobs.filter((j) => j.state === 'done' && !j.kind)
	.map((j) => ({ j, at: j.finished || j.updated || j.created || 0 })).sort((a, b) => b.at - a.at);
function videosKey() {
	const n = finishedVideos().length;
	return h('button.q-line.vd-key', { type: 'button', 'data-key': 'videos', 'aria-label': 'Videos, ' + n, onclick: () => { view.name = 'videos'; render(); } },
		icon('film', 24), h('span.grow', h('b', 'Videos')), h('span.vd-count', String(n)), h('span.vd-go', { 'aria-hidden': 'true' }, icon('chev', 22)));
}
/** While this browser holds any project: one row on Recordings, and the sheet of the clips that have them. */
function studioRow(clips) {
	const n = clips.reduce((sum, x) => sum + x[2], 0);
	return h('button.q-line.pj-line', { type: 'button', 'data-key': 'studio-leaving', 'aria-haspopup': 'dialog', onclick: () => { view.studioSheet = true; render(); } },
		icon('film', 24), h('span.grow', h('b', 'Clip Studio is leaving the browser version'), h('small', n === 1 ? '1 project to finish' : n + ' projects to finish')), h('span.vd-go', { 'aria-hidden': 'true' }, icon('chev', 22)));
}
function studioSheet(clips) {
	const close = () => { view.studioSheet = false; view.pgFocus = 'studio-leaving'; render(); };
	const row = ([r, c, n]) => {
		const key = 'pj-of:' + cssId(c.id);
		return h('button.ci-row', { type: 'button', 'data-key': key, onclick: () => { view.pgFocus = key; openProjects(r, c); } },
			h('span.grow', h('b', clipName(c, r)), h('small', dayLabel(cardStart(r, c)) + ' · ' + (n === 1 ? '1 project' : n + ' projects'))), h('span.vd-go', { 'aria-hidden': 'true' }, icon('chev', 22)));
	};
	const dlg = box({ cls: '.pj-sheet', id: 'pj-sheet-title', title: 'Clip Studio projects', onClose: close,
		body: h('div', clips.slice().sort((a, b) => cardStart(b[0], b[1]) - cardStart(a[0], a[1]) || a[1].startMs - b[1].startMs).map(row)) });
	/* the projects page opens over it: rebuilt meanwhile, it waits underneath */
	setTimeout(() => {
		if (boxShown.has('pj-sheet-title')) dlg.classList.add('again');
		showOver(dlg, [], true);
		if (dlg.open) boxShown.add('pj-sheet-title');
	}, 0);
	return dlg;
}
/** One finished video: its picture, the clip's name, the recording, how long and how big, and what may be done with it here. */
function videoRow({ j }) {
	const mine = clipIn(j.file, j.clipId), controller = state.canSendClipList;
	const [r, c] = mine || [];
	const inFile = r && forObsFile(withOpen(r), j.file).clips.find((x) => x.id === j.clipId);
	const from = j.from != null ? j.from : inFile ? inFile.startMs : 0;
	const lenMs = j.length > 0 ? j.length * 1000 : j.to > j.from ? j.to - j.from : c ? keptMs(c) : 0;
	const name = j.n ? boothName(j) : jobName(j);
	const at = (obsRecordings(true).find((o) => o.file === j.file) || booth.times.find((o) => o.file === j.file) || {}).startedAt;
	const moment = from + Math.min(3000, lenMs / 3), still = heroStill(j.file, moment);
	const key = (label, ic, onclick) => h('button.vd-act', { type: 'button', 'data-key': 'vd-' + label.split(' ')[0] + ':' + cssId(j.id), 'aria-label': label + ', ' + name, onclick }, icon(ic, 20), h('span', label === 'Play video' ? 'Play' : label));
	/* a video whose clip isn't in this browser plays all the same */
	const play = () => {
		if (c) return watchVideo(r, c, j, j.file);
		const clip = { id: j.clipId, startMs: from, endMs: from + lenMs, number: j.n || 0, note: j.title || '', tags: [], createdAt: at || j.created };
		return watchVideo({ file: j.file, startedAt: at || j.created, durationMs: from + lenMs, clips: [clip] }, clip, j, j.file, 0, false, true);
	};
	return h('li.vd-row',
		h('span.vd-pic', { 'aria-hidden': 'true', 'data-still': j.file + '@' + Math.round(moment), style: still ? { backgroundImage: 'url("' + still + '")' } : undefined }, still ? null : icon('film', 24)),
		h('span.vd-words', h('b', name), h('small', at ? sessionDate(at) : fileBase(j.file)),
			h('small', [lenMs ? clipLength(lenMs) : null, j.video && j.video.bytes > 0 ? mb(j.video.bytes) : null].filter(Boolean).join(' · '))),
		h('span.vd-acts',
			controller ? key('Play video', 'play', play) : null,
			controller ? key('Download', 'down', () => askDownload(j.file, j.clipId, name, '', lenMs, j.id)) : null,
			c ? key('Show in Recordings', 'library', () => openSession(homeFile(withOpen(r), c) || j.file, c.id)) : null,
			c && hasProjects(c) ? key('Clip Studio', 'film', () => openProjects(r, c)) : null));
}
function videosPage() {
	const all = finishedVideos(), days = [];
	for (const v of all) {
		const day = new Date(v.at).toDateString();
		if (!days.length || days[days.length - 1].day !== day) days.push({ day, at: v.at, list: [] });
		days[days.length - 1].list.push(v);
	}
	return [h('div.page-head', h('button.back-label', { type: 'button', 'data-key': 'vd-back', 'aria-label': 'Back to Recordings', onclick: () => goBack(() => { view.name = 'recordings'; }) }, icon('back', 22), h('span', { 'aria-hidden': 'true' }, 'Recordings'))),
		h('h1.title', 'Videos'),
		all.length ? days.map((d) => h('section.vd-day', h('h2', nearDay(d.at) || fullDate(d.at)), h('ul.vd-list', d.list.map(videoRow))))
			: h('section.sp-empty.rl-none', h('span.sp-empty-ic', { 'aria-hidden': 'true' }, icon('film', 34)), h('b', 'No videos yet'),
				h('p', state.link === 'connected' ? 'Videos the PC extracts from your clips show here.' : 'Connect to the PC to see its videos.'))];
}

function recordingsPage() {
	if (view.name === 'recording') view.name = 'recordings';
	view.closedClips = view.closedClips || new Set();
	rl.shown = [];
	/* the last rebuild's observers go with its elements; each recording's videos are worked out once per rebuild */
	for (const o of rl.ros) o.disconnect();
	rl.ros = [];
	rl.vids = new Map();
	const all = recordings.map(withOpen);
	const listed = listCards(), cardOf = new Map();
	for (const k of listed) for (const x of k.items) cardOf.set(clipKey(x.r, x.c), k);
	/* every clip once, with the card that holds it (null: none does) */
	const allClips = [];
	for (const r of recordings) for (const c of r.clips) allClips.push([r, c, cardOf.get(clipKey(r, c)) || null]);
	const q = (view.q || '').trim().toLowerCase();
	const tagsInUse = [...new Set(allClips.flatMap(([, c]) => c.tags || []))].sort((a, b) => a.localeCompare(b));
	const hasVideo = (r, c) => { const x = clipVideoInfo(r, c); return !!(x && x.v && x.v.state === 'done'); };
	/* what people say out loud counts too: "clip 4", or the time it was cut ("10:32") */
	const words = (r, c) => [c.note || '', ownName(c), c.name || '', (c.tags || []).join(' '), clipName(c, r), c.number ? 'clip ' + c.number : '', clipClock(r, c)];
	const chipOn = !!(view.tag || view.favOnly || view.videoOnly || view.noteOnly);
	const filtering = !!q || chipOn;
	const clips = !filtering ? allClips : allClips.filter(([r, c]) => (!view.favOnly || c.fav) && (!view.tag || (c.tags || []).includes(view.tag))
		&& (!view.noteOnly || !!(c.note || '').trim()) && (!q || words(r, c).some((x) => String(x).toLowerCase().includes(q))) && (!view.videoOnly || hasVideo(r, c)));
	const out = [h('h1.sr', 'Recordings')];

	/* the head, kept at the top: the search and the chips, or while selecting, the count and Select all */
	const box = h('input.search', { type: 'search', value: view.q || '', placeholder: 'Search clips, notes, tags', 'aria-label': 'Search clips, notes, tags and times', maxlength: 60 });
	/* the list is rebuilt once typing pauses, so every key lands at once even with hundreds of clips */
	box.addEventListener('input', () => { if (box.value === (view.q || '')) return; view.q = box.value; clearTimeout(rl.typing); rl.typing = setTimeout(() => { view.focusSearch = true; render(); }, 120); });
	if (view.focusSearch) { view.focusSearch = false; setTimeout(() => { box.focus(); try { box.setSelectionRange(box.value.length, box.value.length); } catch { /* fine */ } }, 0); }
	const uses = new Map(tagsInUse.map((t) => [t, allClips.filter(([, c]) => (c.tags || []).includes(t)).length]));
	/* the three tags used most, and the one chosen; the rest behind More tags */
	const top = [...tagsInUse].sort((a, b) => uses.get(b) - uses.get(a) || a.localeCompare(b)).slice(0, 3);
	if (view.tag && !top.includes(view.tag)) top.push(view.tag);
	const showTags = settings.showTags !== false;
	const flip = (k) => () => { view[k] = !view[k]; render(); };
	const chip = (label, on, onclick) => h('button.pill-filter' + (on ? '.on' : ''), { type: 'button', 'aria-pressed': String(on), onclick }, on ? icon('check', 16) : null, label);
	const n = view.selected ? view.selected.size : 0;
	out.push(h('div.rl-head' + (view.recMenu ? '.menu-on' : ''), view.selected
		? h('div.rl-selhead', h('button.round', { type: 'button', 'data-key': 'select', 'aria-label': 'Stop selecting', onclick: () => { view.selected = null; render(); } }, icon('close', 22)),
			rl.selCount = h('b.grow.sel-count', { role: 'status' }, n ? n + ' selected' : 'Choose clips'),
			rl.selectAll = h('button.line-action', { type: 'button', 'data-key': 'select-all' }, 'Select all'))
		: [h('div.search-row', h('div.search-wrap', icon('search', 18), box,
			view.q ? h('button.search-clear', { type: 'button', 'aria-label': 'Clear the search', onclick: () => { view.q = ''; view.focusSearch = true; render(); } }, icon('close', 18)) : null,
			recordingsMenu(allClips.length))),
		allClips.length ? h('div.rl-chips', { role: 'group', 'aria-label': 'Show' },
			chip('All', !chipOn, () => { view.tag = null; view.favOnly = false; view.videoOnly = false; view.noteOnly = false; render(); }),
			chip('Starred', !!view.favOnly, flip('favOnly')),
			chip('Has a video', !!view.videoOnly, flip('videoOnly')),
			chip('Has a note', !!view.noteOnly, flip('noteOnly')),
			(showTags ? top : view.tag ? [view.tag] : []).map((t) => chip(tagLabel(t), view.tag === t, () => { view.tag = view.tag === t ? null : t; render(); })),
			showTags && tagsInUse.length > top.length ? chip('More tags', false, () => { view.tagSheet = true; render(); }) : null) : null]));

	const toFinish = Projects.clips();
	if (!toFinish.length) view.studioSheet = false;
	else if (!view.selected) out.push(studioRow(toFinish));
	if (view.studioSheet) out.push(studioSheet(toFinish));
	if (!view.selected) out.push(videosKey());

	/* the PC's video queue, while anything is on it */
	const queued = queueTop();
	if (queued) out.push(queued);
	/* videos others asked for: one slim line, opening today's card */
	const asks = videoRequestsCard();
	if (asks) out.push(view.reqOpen ? asks : h('button.rl-asks', { type: 'button', onclick: () => { view.reqOpen = true; render(); } }, icon('pc', 18),
		h('span.grow', booth.requests.length === 1 ? '1 video asked for' : booth.requests.length + ' videos asked for'), h('b', 'Look')));
	if (view.tagSheet) out.push(tagSheet(tagsInUse, uses));

	const atOf = (r, c) => c.createdAt || r.startedAt;
	const looseRow = ([r, c]) => clipItemRow({ r, c, fc: null, n: c.number, by: settings.deviceName || 'This browser', file: null }, q);
	const days = boxDays();
	/* a card's date box: its recordings' (the earliest), unless the session itself began on an earlier day */
	const dayOf = (k) => (k.files.length ? Math.min(k.startedAt, ...k.files.map((o) => days.get(o.file) || o.startedAt)) : k.startedAt);
	const hues = dayHues(listed.map((k) => ({ startedAt: dayOf(k) })), allClips.filter((x) => !x[2]).map(([r, c]) => atOf(r, c)));
	/* the cards in the list's order: each date's full date as its heading, its cards under it, each in a ring of that date's colour */
	const cards = (entries) => {
		const out = [];
		let box = null;
		for (const p of listPlan(entries.sort((a, b) => b.at - a.at).map((e) => (e.o ? Object.assign({}, e, { day: dayOf(e.o) }) : e)))) {
			const day = new Date(p.day).toDateString();
			if (!box || box.day !== day) { box = { day, at: p.day, sessions: 0, clips: 0, cards: [] }; out.push(box); }
			const items = p.loose ? p.loose : p.items || p.o.items;
			if (p.o) box.sessions++;
			box.clips += items.length;
			box.cards.push(p.loose ? looseCard(p.loose.map((e) => looseRow(e.x)), p.of) : sessionSection(p.o, all, p.items, p.day));
		}
		return out.map((b) => dayBox(b, hues.get(b.day)));
	};
	const dayBox = (b, hue) => {
		const near = nearDay(b.at);
		const facts = [near, b.sessions ? (b.sessions === 1 ? '1 recording' : b.sessions + ' recordings') : null, b.clips === 0 ? 'no clips' : clipsText(b.clips)].filter(Boolean).join(' · ');
		/* the date stands on the page, once, above the rings; each recording and its clips has its own */
		return h('section.day-box.day-' + hue, { 'aria-label': fullDate(b.at) + ', ' + facts },
			h('div.day-head', h('h2', fullDate(b.at)), h('p', facts)),
			h('div.day-cards', b.cards));
	};
	if (!listed.length && !allClips.length) {
		out.push(h('section.sp-empty.rl-none', h('span.sp-empty-ic', { 'aria-hidden': 'true' }, icon('cut', 34)), h('b', 'No recordings yet'),
			h('p', 'Recordings OBS makes while this browser is connected show up here, with the clips marked in them. They stay on the PC. Press Start clip on Monitor to mark one, or hold it for 1 second to save the last ' + lastSecWords() + '.'),
			h('button.btn.primary', { type: 'button', onclick: () => { view.name = 'monitor'; render(); } }, 'Go to Monitor')));
	} else if (filtering) {
		/* the same cards, holding only the clips that match, the words lit */
		const bySession = new Map();
		for (const [r, c, k] of clips) if (k) { if (!bySession.has(k)) bySession.set(k, new Set()); bySession.get(k).add(clipKey(r, c)); }
		const found = [...bySession].map(([k, keys]) => ({ at: k.startedAt, o: k, items: k.items.filter((x) => keys.has(clipKey(x.r, x.c))) }));
		/* the matching loose clips of one day share one card, saying how many of that day's it holds */
		const days = new Map();
		for (const x of clips.filter((x) => !x[2]).sort((a, b) => atOf(b[0], b[1]) - atOf(a[0], a[1]))) {
			const day = new Date(atOf(x[0], x[1])).toDateString();
			if (!days.has(day)) days.set(day, { at: atOf(x[0], x[1]), loose: [], of: allClips.filter(([r, c, f]) => !f && new Date(atOf(r, c)).toDateString() === day).length });
			days.get(day).loose.push({ x });
		}
		out.push(...cards(found.concat([...days.values()])));
		out.push(h('div.rl-count', { role: 'status' }, clips.length ? clips.length + ' of ' + clipsText(allClips.length) : 'No clips match'),
			h('div.rl-clear', h('button.btn.text', { type: 'button', onclick: () => { view.q = ''; view.tag = null; view.favOnly = false; view.videoOnly = false; view.noteOnly = false; render(); } }, 'Clear search and filters')));
	} else {
		/* newest first: each session or recording with its clips, and the clips no card holds in their own place by time */
		out.push(...cards(listed.map((k) => ({ at: k.startedAt, o: k })).concat(clips.filter((x) => !x[2]).map((x) => ({ at: atOf(x[0], x[1]), x })))));
	}
	view.shownClips = rl.shown.slice();
	/* Select acts only on what is shown: a clip a chip, the search or a fold hides leaves the selection */
	if (view.selected) {
		const shown = new Set(rl.shown);
		for (const k of [...view.selected]) if (!shown.has(k)) view.selected.delete(k);
		if (rl.selCount) rl.selCount.textContent = view.selected.size ? view.selected.size + ' selected' : 'Choose clips';
		for (const b of rl.selKeys || []) b.disabled = !view.selected.size || (b.dataset.key === 'sel-share' && !!view.sharing);
	}
	if (rl.selectAll) {
		const b = rl.selectAll; rl.selectAll = null;
		const every = view.shownClips.length && view.shownClips.every((k) => view.selected.has(k));
		b.hidden = !view.shownClips.length;
		b.textContent = every ? 'Select none' : 'Select all';
		b.onclick = () => { if (every) view.selected.clear(); else for (const k of view.shownClips) view.selected.add(k); render(); };
	}
	rl.anim = null;
	if (filtering) rl.pad = 0;
	out.push(h('div.rl-pad', { 'aria-hidden': 'true', style: { height: rl.pad + 'px' } }));
	setTimeout(() => { rlWatch(); rlPad(); rlStuck(); }, 0);
	/* the head's height, for the session headers that stick under it */
	setTimeout(() => { const hd = $('#view .rl-head'), pg = hd && hd.closest('.page'); if (!pg) return; pg.style.setProperty('--rl-head', hd.offsetHeight + 'px'); const sh = Math.max(0, ...[...pg.querySelectorAll('.rl-shead')].map((x) => x.offsetHeight)); if (sh) pg.style.setProperty('--rl-shead', sh + 'px'); }, 0);
	/* back from a sheet opened here: to the control that opened it */
	if (view.pgFocus && !view.sheet && !view.spMenu && !view.note && !view.vbox && !view.ask && !view.studioSheet) { const k = view.pgFocus; view.pgFocus = null; setTimeout(() => { const el = Array.from(document.querySelectorAll('#view [data-key]')).find((x) => x.dataset.key === k); if (el && !document.querySelector('#view dialog[open]')) el.focus({ preventScroll: true }); }, 40); }
	if (view.sheet && !view.edit) out.push(recordingSheet());
	const menuFor = view.spMenu && allClips.find(([r, c]) => clipKey(r, c) === view.spMenu);
	if (view.spMenu && !menuFor) view.spMenu = null;
	if (menuFor) {
		const [r, c, k] = menuFor, it = k ? k.items.find((x) => clipKey(x.r, x.c) === view.spMenu) : null;
		out.push(clipMenu(it || { r, c, fc: null }, it ? it.file : null));
	}
	return out;
}

/* ---------- Recordings: pull down to refresh (touch), or Refresh in its ⋮ menu ---------- */
/* the spinner follows the finger at [PULL_RATE] of its way, and letting go from [PULL_READY] px on refreshes */
const PULL_RATE = 0.6, PULL_READY = 72, PULL_MOST = 112, REFRESH_WAIT = 8000, REFRESH_LEAST = 500;
let refreshing = false, pullEl = null;
/** Read out by a screen reader, politely; what goes wrong is said by the toast. */
const refreshSaid = h('div.sr', { role: 'status', id: 'refresh-said' });
$('#app').append(refreshSaid);
/** The spinner [d] px down from under the search bar; [how] is 'pull', 'busy' (refreshing) or 'back' (going away). */
function pullShow(d, how) {
	if (!pullEl) {
		if (how === 'back') return;
		const main = $('.main'), head = $('#view .rl-head');
		if (!main) return;
		const m = main.getBoundingClientRect();
		pullEl = h('div.ptr-slot', { 'aria-hidden': 'true', style: { top: Math.max(m.top, head ? head.getBoundingClientRect().bottom : 0) + 'px', left: m.left + m.width / 2 + 'px' } }, h('div.ptr', h('span.spinner')));
		document.body.append(pullEl);
	}
	const el = pullEl, ball = el.firstChild;
	ball.className = 'ptr ' + how + (how === 'pull' && d >= PULL_READY ? ' ready' : '');
	ball.style.transform = 'translateY(' + (d - 44) + 'px)';
	ball.style.opacity = Math.min(1, d / 40);
	ball.firstChild.style.transform = how === 'pull' && !reducedMotion() ? 'rotate(' + d * 3 + 'deg)' : '';
	if (how === 'back') {
		pullEl = null;
		setTimeout(() => el.remove(), reducedMotion() ? 0 : 200);
	}
}
/**
 * Asks the PC again for what Recordings shows: its recordings, its videos and the booth lists of the open sessions.
 * [pulled] says how it was asked for, for the words when the PC is silent.
 */
async function refreshRecordings(pulled) {
	if (refreshing) return;
	refreshing = true;
	pullShow(PULL_READY, 'busy');
	refreshSaid.textContent = 'Refreshing recordings';
	const least = new Promise((done) => setTimeout(done, REFRESH_LEAST));
	const away = "Not connected to the PC. This is what's on this device.";
	let words = '';
	try {
		if (state.link !== 'connected') {
			words = away;
			/* lost: now, not at the next try. A connection the person ended stays ended. */
			if (state.link === 'lost') connectNow();
		} else {
			const closed = view.closedClips || new Set();
			const asks = [loadLengths(REFRESH_WAIT)];
			if (booth.available) asks.push(loadVideos(REFRESH_WAIT), ...obsRecordings().filter((o) => !closed.has((cardFor(o.file) || { id: o.file }).id)).map(async ({ file }) => {
				const res = await command('list.get', { file }, REFRESH_WAIT);
				if (res.ok && res.data) { putBoothList(res.data); booth.asked.add(file); }
				return res;
			}));
			const got = await Promise.all(asks);
			if (state.link !== 'connected') words = away;
			else if (got.some((res) => res.error === 'timeout')) words = "The PC didn't answer. " + (pulled ? 'Pull down to try again.' : 'Try again.');
		}
		await least;
	} finally {
		refreshing = false;
		pullShow(0, 'back');
	}
	render();
	refreshSaid.textContent = words ? '' : 'Recordings refreshed';
	if (words) toast(words);
}
/** Whether a finger put down on [target] may pull: at the top of Recordings, nothing open over it, not choosing clips, not on the wave. */
function mayPull(target) {
	const main = target.closest && target.closest('main.main');
	return !!main && view.name === 'recordings' && main.scrollTop <= 0 && !refreshing && !view.selected && !view.recMenu && !view.spMenu && !view.sheet
		&& !document.querySelector('dialog[open]') && !target.closest('input, textarea, [role=slider], .menu-pop');
}
/* so that the browser waits to hear whether a move here is taken */
$('#view').addEventListener('touchmove', () => {}, { passive: false });
let pullLetGo = null; // drops the pull under way
document.addEventListener('touchstart', (e) => {
	const el = e.target;
	/* a second finger ends it */
	if (e.touches.length !== 1 && pullLetGo) pullLetGo();
	if (e.touches.length !== 1 || !mayPull(el)) return;
	const x0 = e.touches[0].clientX, y0 = e.touches[0].clientY;
	let pulling = false, d = 0;
	/* on the element itself: a rebuild mid-pull takes it off the page, and its events then reach no one else */
	const end = (ev) => {
		el.removeEventListener('touchmove', move);
		el.removeEventListener('touchend', end);
		el.removeEventListener('touchcancel', end);
		pullLetGo = null;
		if (!pulling) return;
		if (ev && ev.type === 'touchend' && d >= PULL_READY) refreshRecordings(true); else pullShow(0, 'back');
	};
	const move = (ev) => {
		if (ev.touches.length !== 1) return end();
		const dx = ev.touches[0].clientX - x0, dy = ev.touches[0].clientY - y0;
		/* sideways or upwards is someone else's */
		if (!pulling) {
			const down = dy > 0 && dy > Math.abs(dx);
			if (down && ev.cancelable) ev.preventDefault();
			if (Math.abs(dx) < 8 && Math.abs(dy) < 8) return;
			if (!down) return end();
			pulling = true;
			/* a row being held for Select is let go */
			el.dispatchEvent(new PointerEvent('pointercancel', { bubbles: true }));
		}
		if (ev.cancelable) ev.preventDefault();
		d = Math.max(0, Math.min(PULL_MOST, dy * PULL_RATE));
		pullShow(d, 'pull');
	};
	el.addEventListener('touchmove', move, { passive: false });
	el.addEventListener('touchend', end);
	el.addEventListener('touchcancel', end);
	pullLetGo = end;
}, { passive: true });

/** Recordings' ⋮ menu, at the end of the search bar: Refresh, tags, saving sound, and Select. */
function recordingsMenu(clipCount) {
	const open = !!view.recMenu;
	const close = () => { view.recMenu = false; render(); };
	const set = (k, v) => { settings[k] = v; saveSettings(); render(); };
	const toggle = (key, label, sub, ic, on) => h('button.menu-item', { type: 'button', role: 'menuitemcheckbox', 'aria-checked': String(on), onclick: () => set(key, !on) },
		h('span.menu-check', icon(ic, 18)), h('span.grow', h('span.menu-label', label), sub ? h('span.menu-sub', sub) : null),
		h('span.switch', { 'aria-checked': String(on), 'aria-hidden': 'true' }));
	const btn = h('button.search-more' + (open ? '.on' : ''), { type: 'button', 'aria-label': 'View options', 'aria-haspopup': 'menu', 'aria-expanded': String(open),
		onclick: () => { view.recMenu = !open; render(); } }, icon('moreV', 22));
	if (!open) return btn;
	const menu = h('div.menu-pop', { role: 'menu', 'aria-label': 'View options' },
		h('button.menu-item', { type: 'button', role: 'menuitem', onclick: () => { close(); const more = $('#view .search-more'); if (more) more.focus(); refreshRecordings(false); } },
			h('span.menu-check', icon('sync', 18)), h('span.grow', h('span.menu-label', 'Refresh'))),
		h('div.menu-sep'),
		toggle('showTags', 'Show tags', '', 'tag', settings.showTags !== false),
		toggle('autoSaveAac', 'Save sound to this browser', 'Every recording, as soon as OBS stops it', 'sync', !!settings.autoSaveAac),
		clipCount ? h('div.menu-sep') : null,
		clipCount ? h('button.menu-item', { type: 'button', role: 'menuitem', onclick: () => { view.recMenu = false; view.selected = new Set(); render(); } },
			h('span.menu-check', icon('check', 18)), h('span.grow', h('span.menu-label', 'Select clips'))) : null);
	menu.addEventListener('keydown', (e) => { if (e.key === 'Escape') { e.preventDefault(); close(); btn.focus(); } });
	setTimeout(() => { const first = menu.querySelector('.menu-item'); if (first) first.focus(); }, 0);
	return h('span.menu-anchor', h('button.menu-scrim', { type: 'button', tabindex: '-1', 'aria-hidden': 'true', onclick: close }), btn, menu);
}

/* =============================================================== Edit note: one sheet everywhere
 * Over Monitor, a row, Clip info and the player: the clip's name and length, a play key to hear it,
 * Save; the note; its tags as one wrapped group (chosen first, sorted only when it opens) ending in
 * "+ New tag", which becomes a field in its place; and "Next clip without a note", which saves and
 * moves on, so a whole service can be named in one go. Select › Tag uses the same group, no note. */

/** The clips of the session [c] is in, in order: its OBS recording's, else its own session's. */
function clipSession(r, c) {
	const card = cardFor(r.file, c.id);
	if (card && card.items.some((x) => clipKey(x.r, x.c) === clipKey(r, c))) return { file: card.id, list: card.items.map((x) => [x.r, x.c]) };
	return { file: null, list: r.clips.slice().sort((a, b) => a.startMs - b.startMs).map((x) => [r, x]) };
}
const findClip = (key) => { const r = recordings.find((x) => key.startsWith(x.file + ':')); const c = r && r.clips.find((x) => clipKey(r, x) === key); return c ? [r, c] : null; };
/** A note being written is kept with its clip as it is typed, so a reload or a closed page doesn't lose it; Save or Discard ends it. */
const noteDrafts = {
	all: () => store.get('noteDrafts', {}) || {},
	get: (k) => noteDrafts.all()[k],
	set(k, text) { const a = noteDrafts.all(); if (text == null) delete a[k]; else a[k] = text; store.set('noteDrafts', a); },
};
/** A fresh draft for the sheet: what it holds now, the tags in the order they show (chosen first). */
function noteDraft(key, from, back) {
	const [, c] = findClip(key);
	const kept = noteDrafts.get(key);
	const choices = tagChoices(c.tags || []);
	const picked = (c.tags || []).map((t) => choices.find((x) => x.toLowerCase() === t.toLowerCase()) || t);
	return { key, from, back, note: kept != null ? kept : c.note || '', picked, order: [...picked, ...choices.filter((t) => !picked.includes(t))], adding: null, asking: false, base: { note: c.note || '', tags: picked.slice() } };
}
/** Opens Edit note for a clip; [from] is where it was opened (monitor, clip, row, session, player), [back] the control to return to. */
function openNote(key, from, back) {
	if (!findClip(key)) return;
	view.recMenu = false;
	view.note = noteDraft(key, from, back);
	if (from === 'player') plSync(); else render();
}
/** Select › Tag: the same group of tags over the chosen clips; on all ticked, on some a dash. */
function openBulkTag() {
	const list = selectedClips();
	if (!list.length) return;
	const has = (c, t) => (c.tags || []).some((x) => x.toLowerCase() === t.toLowerCase());
	const choices = tagChoices();
	const mark = new Map(choices.map((t) => { const k = list.filter(([, c]) => has(c, t)).length; return [t, k === list.length ? 'all' : k ? 'some' : 'none']; }));
	const order = [...choices.filter((t) => mark.get(t) === 'all'), ...choices.filter((t) => mark.get(t) === 'some'), ...choices.filter((t) => mark.get(t) === 'none')];
	view.note = { bulk: true, keys: list.map(([r, c]) => clipKey(r, c)), mark, base: new Map(mark), order, adding: null, asking: false, back: 'sel-tag' };
	render();
}
/* a tag typed but not added yet counts too: Save adds it */
const noteChanged = (N) => !!(N.adding && N.adding.trim()) || (N.bulk ? [...N.mark].some(([t, m]) => N.base.get(t) !== m)
	: N.note.trim() !== N.base.note.trim() || N.picked.length !== N.base.tags.length || N.picked.some((t) => !N.base.tags.includes(t)));
/** The group of tags: every gap 8 px both ways, chosen ones filled with a tick, the rest outlined, then "+ New tag". */
function tagGroup(N, repaint) {
	const on = (t) => (N.bulk ? N.mark.get(t) : N.picked.includes(t) ? 'all' : 'none');
	const flip = (t) => {
		if (N.bulk) N.mark.set(t, N.mark.get(t) === 'all' ? 'none' : 'all');
		else if (N.picked.includes(t)) N.picked = N.picked.filter((x) => x !== t); else N.picked.push(t);
		repaint('tag:' + t);
	};
	const add = (field) => {
		const t = field.value.trim().slice(0, 24);
		N.adding = null;
		if (t) {
			const same = N.order.find((x) => x.toLowerCase() === t.toLowerCase()) || t;
			if (!N.order.includes(same)) N.order.push(same);
			if (N.bulk) N.mark.set(same, 'all'); else if (!N.picked.includes(same)) N.picked.push(same);
		}
		repaint('new-tag');
	};
	const chips = N.order.map((t) => {
		const m = on(t);
		return h('button.note-tag' + (m === 'all' ? '.on' : m === 'some' ? '.some' : ''), { type: 'button', 'data-key': 'tag:' + t, 'aria-pressed': m === 'all' ? 'true' : m === 'some' ? 'mixed' : 'false',
			'aria-label': tagLabel(t) + (m === 'some' ? ', on some of them' : ''), onclick: () => flip(t) },
		m === 'all' ? icon('check', 18) : m === 'some' ? h('span.note-dash', { 'aria-hidden': 'true' }, '–') : null, tagLabel(t));
	});
	let last;
	if (N.adding != null) {
		const field = h('input.note-newtag', { type: 'text', maxlength: 24, value: N.adding, 'aria-label': 'New tag', placeholder: 'New tag' });
		field.addEventListener('input', () => { N.adding = field.value; });
		field.addEventListener('keydown', (e) => {
			if (e.key === 'Enter') { e.preventDefault(); add(field); }
			if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); N.adding = null; repaint('new-tag'); }
		});
		last = h('span.note-addwrap', field, h('button.note-add', { type: 'button', onclick: () => add(field) }, 'Add'));
		setTimeout(() => { if (field.isConnected) field.focus(); }, 0);
	} else last = h('button.note-tag.new', { type: 'button', 'data-key': 'new-tag', onclick: () => { N.adding = ''; repaint(); } }, icon('plus', 18), 'New tag');
	return h('div.note-tags', { role: 'group', 'aria-label': 'Tags' }, chips, last);
}

/**
 * The sheet itself, from view.note. [pl]: over the player page (a dialog of its own outside the
 * rebuilt page). Closing with changes asks "Keep changes?" (Save / Discard).
 */
function noteSheet(pl) {
	const N = view.note;
	const rc = N.bulk ? null : findClip(N.key);
	const list = N.bulk ? N.keys.map(findClip).filter(Boolean) : null;
	if (N.bulk ? !list.length : !rc) { if (!N.bulk) noteDrafts.set(N.key, null); view.note = null; toast(N.bulk ? 'These clips were deleted, so their tags can’t be saved' : 'This clip was deleted, so its note can’t be saved'); return null; }
	const dlg = h('dialog.box.note-sheet' + (pl ? '.pl-note' : ''), { 'aria-labelledby': 'note-title' });
	dlg.noteKey = N.key;
	const shut = () => {
		if (!N.bulk) noteDrafts.set(N.key, null);
		view.note = null;
		if (N.back) view.pgFocus = N.back;
		if (pl) { plSync(); return; }
		render();
		/* back to the control it was opened from: in the sheet under it, else on the page */
		if (N.back) setTimeout(() => { const el = Array.from(document.querySelectorAll('dialog[open] [data-key]')).find((x) => x.dataset.key === N.back) || Array.from(document.querySelectorAll('#view [data-key]')).find((x) => x.dataset.key === N.back); if (el && !el.disabled) el.focus({ preventScroll: true }); view.pgFocus = null; }, 40);
	};
	const save = (thenClose = true) => {
		if (N.adding) { const t = N.adding.trim().slice(0, 24); N.adding = null; if (t) { if (!N.order.includes(t)) N.order.push(t); if (N.bulk) N.mark.set(t, 'all'); else if (!N.picked.includes(t)) N.picked.push(t); } }
		if (N.bulk) {
			/* the clips as they are now (another tab may have replaced them meanwhile) */
			const now = N.keys.map(findClip).filter(Boolean);
			if (!now.length) { toast('These clips were deleted, so their tags can’t be saved'); shut(); return; }
			for (const [, c] of now) {
				let tags = (c.tags || []).slice();
				for (const [t, m] of N.mark) {
					if (m === N.base.get(t)) continue;
					tags = tags.filter((x) => x.toLowerCase() !== t.toLowerCase());
					if (m === 'all') tags.push(t);
				}
				c.tags = tags;
			}
			saveRecordings();
			toast('Tags saved on ' + clipsText(now.length));
			view.selected = null;
		} else {
			/* only the note and tags go onto the clip as it is now: read again, as another tab or an editor may have replaced it */
			const fresh = findClip(N.key);
			if (!fresh) { noteDrafts.set(N.key, null); toast('This clip was deleted, so its note can’t be saved'); if (thenClose) shut(); return; }
			const [, c] = fresh;
			c.note = N.note.trim(); c.tags = N.picked.slice();
			noteDrafts.set(N.key, null);
			/* straight after the clip on Monitor: its end marker in the OBS recording takes the note, as the line's own note did */
			if (state.noteFor && state.noteFor.id === c.id) { skipNote(); state.lastSaved = shortName(c) + ' saved'; }
			saveRecordings();
			if (thenClose) toast('Saved');
		}
		if (thenClose) shut();
	};
	const close = () => { if (noteChanged(N)) { N.asking = true; paint(); } else shut(); };
	let paint;
	const body = h('div.sheet-body.note-body');
	if (N.bulk) {
		paint = (focusKey) => {
			body.replaceChildren(...[
				h('div.note-head', h('button.round', { type: 'button', 'aria-label': 'Close', 'data-key': 'note-close', onclick: close }, icon('close', 22)),
					h('div.grow', h('h2#note-title', 'Tag ' + clipsText(list.length)), h('small', 'A tick puts it on them all, a dash means some have it')),
					h('button.btn.primary.note-save', { type: 'button', onclick: () => save() }, 'Save')),
				tagGroup(N, paint),
				N.asking ? askRow() : null].filter(Boolean));
			refocus(focusKey);
		};
	} else {
		const [r, c] = rc, sess = clipSession(r, c);
		const at = sess.list.findIndex(([, x]) => x.id === c.id);
		const box = h('textarea.note-box', { rows: 1, maxlength: 140, 'aria-label': 'Note for this clip', placeholder: 'What happens in this clip?' });
		box.value = N.note;
		const count = h('span.note-count', { 'aria-live': 'polite' });
		const grow = () => { box.style.height = 'auto'; box.style.height = Math.min(box.scrollHeight, 3 * 24 + 26) + 'px'; count.textContent = box.value.length >= 100 ? box.value.length + ' / 140' : ''; };
		box.addEventListener('input', () => { N.note = box.value.replace(/\n/g, ' '); if (box.value !== N.note) box.value = N.note; grow(); noteDrafts.set(N.key, N.note.trim() !== (N.base.note || '').trim() ? N.note : null); });
		/* one line of words: Enter saves */
		box.addEventListener('keydown', (e) => { if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); save(); } });
		const key = N.key, playing = () => nowPlaying() === key && !(watching ? watching.v.paused : player.paused);
		const playKey = h('button.round.note-play', { type: 'button', 'data-key': 'note-play' });
		const paintPlay = () => { const p = playing(); playKey.setAttribute('aria-label', (p ? 'Pause ' : 'Play ') + shortName(c)); playKey.replaceChildren(icon(p ? 'pause' : 'play', 22)); };
		playKey.onclick = () => {
			if (nowPlaying() === key) { const m = plMedia(); if (m) m.toggle(); else player.toggle(); }
			else player.play(key, r.file, c.startMs, c.endMs, c.startMs, c.skips);
			setTimeout(paintPlay, 150);
		};
		whileShown(playKey, () => { if (performance.now() - (playKey._t || 0) > 300) { playKey._t = performance.now(); paintPlay(); } });
		paintPlay();
		/* the next clip of this session without a note: saved first, then the sheet moves on */
		const next = () => {
			for (let k = 1; k < sess.list.length; k++) { const [nr, nc] = sess.list[(at + k) % sess.list.length]; if (nc.id !== c.id && !(nc.note || '').trim()) return [nr, nc]; }
			return null;
		};
		const goNext = () => {
			const nx = next();
			save(false);
			if (!nx) { shut(); return; }
			const nk = clipKey(nx[0], nx[1]);
			view.note = noteDraft(nk, N.from, N.from === 'clip' ? 'cp-edit' : N.back);
			if (view.sheet && view.sheet.clip) view.sheet = { clip: nk };
			if (pl) plSync(); else render();
		};
		const just = Date.now() - (c.createdAt || 0) < 120000;
		const where = N.from === 'monitor' && just ? 'just now' : sessionDate(cardStart(r, c));
		paint = (focusKey) => {
			const nx = next();
			body.replaceChildren(...[
				h('div.note-head', h('button.round', { type: 'button', 'aria-label': 'Close', 'data-key': 'note-close', onclick: close }, icon('close', 22)),
					h('div.grow', h('h2#note-title', ownName(c) || (c.number ? 'Clip ' + c.number : 'Clip')), h('small', clipLength(keptMs(c)) + ' · ' + where)),
					playKey, h('button.btn.primary.note-save', { type: 'button', onclick: () => save() }, 'Save')),
				h('div.note-boxwrap', box, count),
				tagGroup(N, paint),
				nx ? h('div.note-foot', h('span', (at + 1) + ' of ' + sess.list.length), h('button.line-action.note-next', { type: 'button', onclick: goNext }, 'Next clip without a note ›')) : null,
				N.asking ? askRow() : null].filter(Boolean));
			grow();
			refocus(focusKey);
		};
		/* the keyboard opens on the note once, when the sheet first shows; a rebuild puts focus back where it was */
		if (!N.shown) setTimeout(() => { if (!box.isConnected || !dlg.open || N.shown) return; N.shown = true; box.focus(); box.setSelectionRange(box.value.length, box.value.length); }, 30);
	}
	/* closing with changes: keep them or not */
	function askRow() {
		const row = h('div.note-ask', { role: 'alertdialog', 'aria-label': 'Keep changes?' }, h('b.grow', 'Keep changes?'),
			h('button.btn.text', { type: 'button', 'data-key': 'note-discard', onclick: () => { N.asking = false; shut(); } }, 'Discard'),
			h('button.btn.primary', { type: 'button', 'data-key': 'note-keep', onclick: () => { N.asking = false; save(); } }, 'Save'));
		setTimeout(() => { const b = row.querySelector('[data-key="note-keep"]'); if (b && b.isConnected) b.focus(); }, 0);
		return row;
	}
	function refocus(k) { if (!k) return; const el = Array.from(body.querySelectorAll('[data-key]')).find((x) => x.dataset.key === k); if (el) el.focus({ preventScroll: true }); }
	paint();
	dlg.append(body);
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); if (N.asking) { N.asking = false; paint(); return; } close(); });
	dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
	if (!pl) setTimeout(() => showOver(dlg, [], false), 0);
	return dlg;
}

const cssId = (s) => s.replace(/[^\w-]/g, '_');

const playTime = (ms) => { const t = Math.floor(ms / 1000); return t >= 3600 ? Math.floor(t / 3600) + ':' + pad2(Math.floor(t / 60) % 60) + ':' + pad2(t % 60) : Math.floor(t / 60) + ':' + pad2(t % 60); };

/** What is playing, by the player's key: a clip with its recording, or an AAC file. */
function playingNow(key) {
	if (key.startsWith('aac:')) return { title: fileBase(key.slice(4)) + '.m4a', sub: 'OBS recording, saved in this browser', r: null, c: null, aac: key.slice(4) };
	if (key.startsWith('session:')) {
		const sess = recordings.find((x) => x.file === key.slice(8));
		return { title: sess ? sessionDate(sess.startedAt) : 'Playing', sub: 'Session sound', r: null, c: null, aac: null, sess };
	}
	const r = recordings.find((x) => key.startsWith(x.file + ':'));
	const c = r && r.clips.find((x) => clipKey(r, x) === key);
	return r && c ? { title: clipName(c, r), sub: clipClock(r, c) + ' · ' + dayLabel(cardStart(r, c)), r, c, aac: null } : { title: 'Playing', sub: '', r: null, c: null, aac: null };
}

/** Runs [step] every frame while [el] is on the page; the screen's rebuilds end it. */
function whileShown(el, step) {
	const loop = () => { if (!el.isConnected) return; step(); requestAnimationFrame(loop); };
	requestAnimationFrame(loop);
}

/* ---------- the spectrum in the player ----------
 * A real-time analyser of the clip playing, and of nothing else: the live mix never goes through its tap. The phone app
 * draws the same figures, so the two look alike. Our own FFTs (the browser's smoothing is not used), Hann windows, both
 * sides as the average of their power. Three lengths of the same moment: the long one for low notes, shorter ones higher up.
 * The level at a frequency is the power in a narrow bell round it, so a note reads its true level at its true pitch, a
 * full-scale sine 0 dB: nothing is tilted, and averaging only decides how wide the bell is. 10 Hz to 30 kHz, logarithmic,
 * 90 dB from 0 down. It rises at once and falls at a steady number of dB a second.
 */
const Spectrum = {
	LO: 10, HI: 30000, FLOOR: -90,
	/** the three FFT lengths at 44.1 and 48 kHz, longest first; the longest an analyser gives; the least width of the bell, in bins */
	SIZES: [16384, 8192, 4096], MOST: 32768, LEAST: 2.5,
	/** dB a second, Very slow to Very fast. The five figures are ours. */
	FALLS: [[8, 'Very slow'], [16, 'Slow'], [30, 'Medium'], [60, 'Fast'], [120, 'Very fast']],
	/** how wide a band each point covers, smoothest first: [octaves (0: the narrowest there is), words] */
	AVERAGES: [[1 / 3, '1/3 octave'], [1 / 6, '1/6 octave'], [1 / 12, '1/12 octave'], [1 / 24, '1/24 octave'], [1 / 48, '1/48 octave'], [0, 'Off']],
	/** what the sliders stand at while they are slid, before it is saved (null: as saved) */
	sliding: { average: null, speed: null },

	/* ----- the maths, with nothing of the page in it ----- */
	/** by FFT length, made once each; the weights of the last few pictures asked for, newest first */
	tables: {}, plans: [],
	/** The three FFT lengths at [rate], so that they cover about the same time at any rate. */
	sizes(rate) {
		const times = rate > 128000 ? 4 : rate > 64000 ? 2 : rate <= 24000 ? 0.5 : 1;
		return this.SIZES.map((n) => Math.min(this.MOST, n * times));
	},
	setUp(n) {
		if (this.tables[n]) return this.tables[n];
		const hann = new Float64Array(n), cos = new Float64Array(n / 2), sin = new Float64Array(n / 2), rev = new Uint16Array(n);
		for (let i = 0; i < n; i++) hann[i] = 0.5 - 0.5 * Math.cos((2 * Math.PI * i) / n);
		for (let i = 0; i < n / 2; i++) { cos[i] = Math.cos((2 * Math.PI * i) / n); sin[i] = -Math.sin((2 * Math.PI * i) / n); }
		for (let i = 1; i < n; i++) rev[i] = (rev[i >> 1] >> 1) | (i & 1 ? n / 2 : 0);
		return (this.tables[n] = { hann, cos, sin, rev, re: new Float64Array(n), im: new Float64Array(n) });
	},
	/**
	 * The mean of both sides' power in each bin, into [out] (half the FFT's length, and one): a full-scale sine on a bin is 1.
	 * The FFT is over the last samples of [left] and [right]. One transform does both: one side as its real part, one as its
	 * imaginary part.
	 */
	power(left, right, out) {
		const n = 2 * (out.length - 1), { hann, cos, sin, rev, re, im } = this.setUp(n), from = left.length - n;
		for (let i = 0; i < n; i++) { re[rev[i]] = left[from + i] * hann[i]; im[rev[i]] = right[from + i] * hann[i]; }
		for (let len = 2; len <= n; len *= 2) {
			const half = len / 2, step = n / len;
			for (let i = 0; i < n; i += len) for (let j = 0; j < half; j++) {
				const a = i + j, b = a + half, c = cos[j * step], s = sin[j * step], x = re[b] * c - im[b] * s, y = re[b] * s + im[b] * c;
				re[b] = re[a] - x; im[b] = im[a] - y; re[a] += x; im[a] += y;
			}
		}
		const k = 4 / (n * n);
		for (let i = 0; i <= n / 2; i++) { const m = i ? n - i : 0; out[i] = (re[i] * re[i] + im[i] * im[i] + re[m] * re[m] + im[m] * im[m]) * k; }
		return out;
	},
	/** Where [f] Hz stands across the picture, 0 at 10 Hz to 1 at 30 kHz. */
	across(f) { return Math.log(f / this.LO) / Math.log(this.HI / this.LO); },
	at(x) { return this.LO * Math.pow(this.HI / this.LO, x); },
	db(p) { return p > 1e-30 ? 10 * Math.log10(p) : -300; },
	/** How much of the level at [f] Hz each FFT gives: the long one below 250 Hz, the short one above 4 kHz, blended between. */
	shares(f) {
		const a = Math.max(0, Math.min(1, Math.log2(f / 250))), d = Math.max(0, Math.min(1, Math.log2(f / 2000)));
		return [1 - a, a * (1 - d), d];
	},
	/** What a full-scale sine adds up to under a bell [w] bins wide, on average over where it lies between two bins. */
	sineGain(w) {
		let sum = 0;
		for (let d = 0; d <= 0.5; d += 0.25) for (let k = -6; k <= 6; k++) {
			const x = k - d, h = x === 0 ? 1 : Math.abs(x) === 1 ? 0.5 : Math.sin(Math.PI * x) / (Math.PI * x * (1 - x * x));
			sum += h * h * Math.exp(-Math.PI * (x / w) * (x / w));
		}
		return sum / 3;
	},
	/**
	 * Which bins each column of a picture reads, and how much of each. A column has points enough inside it that no peak
	 * falls between them: point p of a column is one frequency, and for each FFT the weights from bin[p] on are
	 * weights[end[p]] to weights[end[p + 1]]. Column j has the points first[j] to first[j + 1].
	 */
	planFor(rate, octaves, count) {
		const plans = this.plans;
		for (let i = 0; i < plans.length; i++) if (plans[i].rate === rate && plans[i].octaves === octaves && plans[i].count === count) return plans[i];
		const sizes = this.sizes(rate), across = Math.log2(this.HI / this.LO) / count, spread = 2 ** (octaves / 2) - 2 ** (-octaves / 2);
		const points = [], first = new Int32Array(count + 1);
		for (let j = 0; j < count; j++) {
			const middle = this.at((j + 0.5) / count), /* the longest FFT read here has the narrowest bell */ size = sizes[this.shares(middle).findIndex((x) => x > 0)];
			const wide = Math.max(octaves, Math.log2(1 + (this.LEAST * rate) / size / middle)), n = Math.max(1, Math.ceil(across / (wide / 8)));
			for (let q = 0; q < n; q++) { const f = this.at((j + (q + 0.5) / n) / count); if (f < rate / 2) points.push(f); }
			first[j + 1] = points.length;
		}
		const rows = sizes.map((size, i) => {
			const bin = new Int32Array(points.length), end = new Int32Array(points.length + 1), weights = [];
			points.forEach((f, p) => {
				const share = this.shares(f)[i];
				if (share > 0) {
					const b = (f * size) / rate, w = Math.max(b * spread, this.LEAST), k = share / this.sineGain(w);
					bin[p] = Math.max(0, Math.ceil(b - 2 * w));
					for (let at = bin[p]; at <= Math.min(size / 2, Math.floor(b + 2 * w)); at++) weights.push(k * Math.exp(-Math.PI * ((at - b) / w) ** 2));
				}
				end[p + 1] = weights.length;
			});
			return { bin, end, weights: Float32Array.from(weights) };
		});
		const plan = { rate, octaves, count, first, rows };
		plans.unshift(plan);
		if (plans.length > 8) plans.pop();
		return plan;
	},
	/**
	 * [power] (of the three FFTs, as [sizes] has them) as [out.length] columns in dB, spaced evenly on a logarithmic scale;
	 * the same figures as the phone app's. A column is the highest of its points. A column above half the sample rate is
	 * -Infinity: nothing is there.
	 */
	columns(power, rate, out, octaves = 0) {
		const { first, rows } = this.planFor(rate, octaves, out.length);
		for (let j = 0; j < out.length; j++) {
			let most = -1;
			for (let p = first[j]; p < first[j + 1]; p++) {
				let v = 0;
				for (let i = 0; i < rows.length; i++) {
					const { bin, end, weights } = rows[i], bins = power[i];
					for (let q = end[p], k = bin[p]; q < end[p + 1]; q++, k++) v += weights[q] * bins[k];
				}
				if (v > most) most = v;
			}
			out[j] = most < 0 ? -Infinity : this.db(most);
		}
		return out;
	},
	/** [levels] after [seconds] with [now] heard (null: nothing): up at once, down [perSecond] dB a second, never under the floor. */
	fall(levels, now, perSecond, seconds) {
		for (let i = 0; i < levels.length; i++) levels[i] = Math.max(this.FLOOR, now ? now[i] : this.FLOOR, levels[i] - perSecond * seconds);
		return levels;
	},

	/* ----- the tap and the picture ----- */
	ctx: null, input: null, sides: null, samples: null, powers: null, rate: 0, levels: null, heard: null, canvas: null, last: 0, drawn: '', area: null,
	/* the sound is analysed at most 30 times a second; [held]: the levels as at the last time, [heldAt], which they fall from */
	held: null, heldAt: 0, due: 0,
	/** The node the clip's sound is connected to, beside its way to the speakers; it leads nowhere. null: not possible here. */
	tap(ctx) {
		if (this.ctx === ctx) return this.input;
		this.ctx = ctx;
		try {
			/* one sound of two sides, so a mono clip is heard on both */
			const input = ctx.createGain();
			input.channelCount = 2; input.channelCountMode = 'explicit'; input.channelInterpretation = 'speakers';
			const split = ctx.createChannelSplitter(2);
			input.connect(split);
			this.sides = [0, 1].map((side) => {
				const a = ctx.createAnalyser();
				a.fftSize = this.sizes(ctx.sampleRate)[0]; a.smoothingTimeConstant = 0;
				if (!a.getFloatTimeDomainData) throw new Error('no samples');
				split.connect(a, side);
				return a;
			});
			this.input = input;
		} catch (e) { this.input = null; applog.add('W', 'No spectrum: ' + (e && e.message)); }
		return this.input;
	},
	element() {
		if (!this.canvas) this.canvas = h('canvas.pl-spectrum', { role: 'img', 'aria-label': 'Live spectrum of the sound' });
		this.drawn = '';
		return this.canvas;
	},
	/**
	 * Each frame the player is on screen: listens while [playing], lets the picture fall otherwise, and rests once it's down.
	 * [fit], in full screen: {safe, foot, cover}, see layout.
	 */
	frame(playing, fit) {
		const c = this.canvas;
		if (!c || !c.isConnected || !c.clientWidth || !c.clientHeight) return;
		const dpr = window.devicePixelRatio || 1, w = c.clientWidth, hgt = c.clientHeight;
		const size = [Math.round(w * dpr), Math.round(hgt * dpr), textScale(), document.documentElement.className, fit ? JSON.stringify(fit) : ''].join();
		const on = playing && this.input && this.ctx.state === 'running';
		const resting = !on && (!this.levels || this.levels.every((v) => v <= this.FLOOR));
		if (resting && size === this.drawn) { this.last = this.due = 0; return; }
		const now = performance.now(), seconds = this.last ? (now - this.last) / 1000 : 0;
		this.last = now;
		const g = c.getContext('2d'), area = (this.area = this.layout(g, w, hgt, fit));
		/* one column a device pixel, up to 2048: past that the curve is no finer to look at, only more work */
		const count = Math.max(2, Math.min(2048, Math.round(area.right * dpr)));
		if (!this.levels || this.levels.length !== count) {
			const old = this.levels;
			this.levels = new Float32Array(count).fill(this.FLOOR);
			if (old) for (let i = 0; i < count; i++) this.levels[i] = old[Math.floor((i * old.length) / count)];
			this.heard = new Float32Array(count);
			this.held = this.levels.slice();
			this.heldAt = now;
			this.due = 0;
		}
		const analyse = on && now >= this.due - 2;
		const fallBy = this.sliding.speed ?? settings.spectrumFall, octaves = this.AVERAGES[this.sliding.average ?? settings.spectrumAverage][0];
		if (analyse) {
			this.due = Math.max(this.due, now - 2) + 1000 / 30;
			const rate = this.ctx.sampleRate;
			if (!this.powers || this.rate !== rate) {
				const sizes = this.sizes((this.rate = rate));
				this.powers = sizes.map((n) => new Float64Array(n / 2 + 1));
				this.samples = [new Float32Array(sizes[0]), new Float32Array(sizes[0])];
			}
			const [left, right] = this.samples;
			this.sides[0].getFloatTimeDomainData(left);
			this.sides[1].getFloatTimeDomainData(right);
			for (let i = 0; i < this.powers.length; i++) this.power(left, right, this.powers[i]);
			this.columns(this.powers, rate, this.heard, octaves);
		}
		/* drawn every frame all the same: between two analyses the levels go on falling by the clock, down to what was last heard */
		if (analyse) {
			this.levels.set(this.fall(this.held, this.heard, fallBy, (now - this.heldAt) / 1000));
			this.heldAt = now;
		} else if (on) {
			const drop = (fallBy * (now - this.heldAt)) / 1000;
			for (let i = 0; i < count; i++) this.levels[i] = Math.max(this.FLOOR, this.heard[i], this.held[i] - drop);
		} else {
			this.fall(this.levels, null, fallBy, seconds);
			this.held.set(this.levels);
			this.heldAt = now;
			this.due = 0;
		}
		if (c.width !== Math.round(w * dpr) || c.height !== Math.round(hgt * dpr)) { c.width = Math.round(w * dpr); c.height = Math.round(hgt * dpr); }
		this.draw(g, w, hgt, dpr);
		this.drawn = size;
	},
	/**
	 * Where things go in a box [w] by [hgt]: the graph ends at [right], and past it the levels have a strip of their own, so
	 * nothing is ever drawn over a number.
	 * [fit], in full screen: the numbers keep [safe] {top, right, bottom, left} clear (cut-outs, system bars); [foot] is how
	 * much of the box's foot lies under the controls, and the pitches stand above it, while the graph runs on behind; no
	 * level's number is drawn under the controls, nor where it would meet [cover] [from, to], the key that brings them back.
	 */
	layout(g, w, hgt, fit) {
		const size = 11 * textScale(), line = size * 1.2;
		g.font = '500 ' + size + 'px ' + getComputedStyle(document.body).fontFamily;
		const safe = (fit && fit.safe) || { top: 0, right: 0, bottom: 0, left: 0 }, foot = (fit && fit.foot) || 0, cover = (fit && fit.cover) || null;
		const wide = g.measureText('-90').width, side = 10 + safe.right, top = 8 + line / 2 + safe.top, bottom = Math.max(top + 1, hgt - safe.bottom - line - 9), per = (bottom - top) / 9;
		/* every level's number, or every second one where they would touch */
		const every = per >= line ? 1 : per * 2 >= line ? 2 : 3;
		const pitch = hgt - Math.max(foot, safe.bottom) - line - 5;
		return { font: g.font, size, line, side, wide, every, top, bottom, numbers: w - side - wide, right: Math.max(1, w - side - wide - 5), safe, pitch, under: hgt - foot, cover, full: !!fit };
	},
	/** The levels' numbers that are drawn in [area], as {db, y}. */
	levelMarks(area) {
		const { line, every, top, bottom, under, cover } = area, out = [];
		for (let i = 0; i <= 9; i += every) {
			const y = top + (i / 9) * (bottom - top);
			if (area.full && (y + line / 2 > under || (cover && y + line / 2 > cover[0] && y - line / 2 < cover[1]))) continue;
			out.push({ db: -10 * i, y });
		}
		return out;
	},
	draw(g, w, hgt, dpr) {
		g.setTransform(dpr, 0, 0, dpr, 0, 0);
		g.clearRect(0, 0, w, hgt);
		const { font, size, line: lineHigh, side, top, bottom, right, safe, pitch, full } = this.area, tall = bottom - top;
		/* on the app's own ground: the curve and its fill in the app's light blue, the grid plain grey, the numbers muted */
		const bright = tokenColour('--blue-ink'), ink = tokenColour('--muted');
		const x = (f) => this.across(f) * right, y = (db) => top + (-db / -this.FLOOR) * tall, snap = (v) => (Math.floor(v * dpr) + 0.5) / dpr;
		const rule = (x0, y0, x1, y1, alpha) => { g.globalAlpha = alpha; g.beginPath(); g.moveTo(x0, y0); g.lineTo(x1, y1); g.stroke(); };
		g.strokeStyle = '#ffffff';
		g.lineWidth = 1;
		for (let decade = 10; decade < this.HI; decade *= 10) for (let k = 1; k <= 9 && k * decade <= this.HI; k++) {
			const f = k * decade, at = snap(x(f));
			rule(at, 0, at, full ? hgt : bottom, f === 100 || f === 1000 || f === 10000 ? 0.24 : 0.11);
		}
		for (let db = 0; db >= this.FLOOR; db -= 10) rule(0, snap(y(db)), right, snap(y(db)), 0.11);

		/* the sound: only what stands above the floor, so silence is an empty grid */
		const levels = this.levels, per = right / levels.length, runs = [];
		let run = null;
		for (let i = 0; i < levels.length; i++) {
			if (levels[i] <= this.FLOOR) { run = null; continue; }
			if (!run) runs.push((run = []));
			run.push([(i + 0.5) * per, y(levels[i])]);
		}
		if (runs.length) {
			g.save();
			g.beginPath(); g.rect(0, top - 1, right, (full ? hgt : bottom) - top + 1); g.clip();
			const fade = g.createLinearGradient(0, top, 0, bottom);
			fade.addColorStop(0, bright + '57'); fade.addColorStop(1, bright + '0a');
			for (const r of runs) {
				const path = () => { g.beginPath(); g.moveTo(r[0][0], r[0][1]); for (const [px, py] of r) g.lineTo(px, py); };
				const floor = full ? hgt : bottom;
				path(); g.lineTo(r[r.length - 1][0], floor); g.lineTo(r[0][0], floor); g.closePath();
				g.globalAlpha = 1; g.fillStyle = fade; g.fill();
				path(); g.strokeStyle = bright; g.lineWidth = 1.25; g.lineJoin = g.lineCap = 'round'; g.stroke();
			}
			g.restore();
		}

		g.font = font;
		g.fillStyle = ink;
		g.globalAlpha = 1;
		g.textAlign = 'right'; g.textBaseline = 'middle';
		for (const m of this.levelMarks(this.area)) g.fillText(String(m.db), w - side, m.y);
		/* the pitches along the foot, inside the box's round corners */
		g.textAlign = 'center'; g.textBaseline = 'top';
		let marks = [20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000].map((f) => { const text = f < 1000 ? String(f) : f / 1000 + 'k', half = g.measureText(text).width / 2; return { text, half, at: Math.max(half + 10 + safe.left, Math.min(right - half, x(f))) }; });
		while (marks.some((m, i) => i && m.at - m.half < marks[i - 1].at + marks[i - 1].half + 4)) marks = marks.filter((_, i) => i % 2 === 0);
		/* in full screen the curve can run through them: each stands on an edge of the ground's own colour */
		if (full) { g.strokeStyle = tokenColour('--ground'); g.lineWidth = 4; g.lineJoin = 'round'; }
		for (const m of marks) {
			if (full) g.strokeText(m.text, m.at, pitch + (lineHigh - size) / 2);
			g.fillText(m.text, m.at, pitch + (lineHigh - size) / 2);
		}
		g.globalAlpha = 1;
	},
};

/* ---------- the sound's picture ----------
 * Loudness per 100 ms of the saved audio between two times, for the player's and the editor's
 * pictures and the editor's pauses. Decoded once per stretch and kept for a few. */
const waves = { cache: new Map(), loading: new Set() };
function waveFor(file, from, to) {
	const key = file + ':' + from + ':' + to;
	const had = waves.cache.get(key);
	if (had && (had.v === undefined || had.v === Wave.version)) return had;
	/* kept figures: there at once, with nothing decoded */
	if (Wave.has(file, from, to)) {
		const got = { env: Wave.env(file, from, to), from, v: Wave.version };
		if (waves.cache.size > 6) waves.cache.delete(waves.cache.keys().next().value);
		waves.cache.set(key, got);
		return got;
	}
	if (!waves.loading.has(key)) {
		waves.loading.add(key);
		Wave.loadRange(file, from, to).catch(() => false).then((got) => {
			waves.loading.delete(key);
			if (waves.cache.size > 6) waves.cache.delete(waves.cache.keys().next().value);
			waves.cache.set(key, got ? { env: Wave.env(file, from, to), from, v: Wave.version } : { env: null, from });
			if (view.edit || view.fullPlayer || view.sheet) render();
		});
	}
	return null;
}
/** How loud [ms] is in [w] (0..1), or null where nothing is known. */
const loudAt = (w, ms) => (w && w.env ? w.env[Math.floor((ms - w.from) / Trim.STEP)] : null);

/* ---------- the loudness kept beside the sound ----------
 * Wave's figures, a byte for every 10 ms, in a database of their own: the saved sound's is never changed for them, and a tab
 * still open from before doesn't hold it up. Where nothing can be kept (private browsing, a full disk), they are read again.
 * Records: {id, file, k, bytes} a 10 s chunk; {id, file, startMs, durMs} a piece of sound already read. */
const waveStore = {
	opening: null,
	open() {
		return this.opening || (this.opening = new Promise((resolve) => {
			try {
				const req = indexedDB.open('obsdirector-waves', 1);
				req.onupgradeneeded = () => req.result.createObjectStore('wave', { keyPath: 'id' }).createIndex('file', 'file');
				req.onsuccess = () => {
					const db = req.result;
					db.onversionchange = () => { db.close(); this.opening = null; };
					resolve(db);
				};
				req.onerror = req.onblocked = () => resolve(null);
			} catch { resolve(null); }
		}));
	},
	/** Runs [work] on the store in one transaction; false when it couldn't be done. */
	async run(mode, work) {
		const db = await this.open();
		if (!db) return false;
		return new Promise((res) => {
			try {
				const tx = db.transaction('wave', mode);
				tx.oncomplete = () => res(true);
				tx.onerror = tx.onabort = () => res(false);
				work(tx.objectStore('wave'));
			} catch { res(false); }
		});
	},
	async all() {
		let out = [];
		await this.run('readonly', (st) => { const q = st.getAll(); q.onsuccess = () => { out = q.result; }; });
		return out;
	},
	/** Written over what is there with the louder of the two, so another tab's reading isn't lost. */
	put(chunks, read) {
		return this.run('readwrite', (st) => {
			for (const c of chunks) {
				const q = st.get(c.id);
				q.onsuccess = () => {
					const had = q.result && q.result.bytes;
					if (had) for (let i = 0; i < c.bytes.length; i++) if (had[i] > c.bytes[i]) c.bytes[i] = had[i];
					st.put(c);
				};
			}
			for (const r of read) st.put(r);
		});
	},
	remove(file) {
		return this.run('readwrite', (st) => {
			if (file === undefined) return st.clear();
			const q = st.index('file').getAllKeys(file);
			q.onsuccess = () => { for (const k of q.result) st.delete(k); };
		});
	},
};

/* The editor's waveform, read from the saved audio 10 s at a time, as the loudest sample (either
 * channel) in every 10 ms, so its peaks and pauses are the ones you hear. Kept per recording. */
const Wave = {
	BIN: 10, CHUNK: 10000,
	version: 0, // goes up as more sound is read
	chunks: new Map(), tried: new Set(), scales: new Map(), running: new Map(),
	/** "file:startMs" of each piece read, with how long it was then: a piece that has grown since is read again */
	read: new Map(),
	/** still to be written: chunk keys and pieces read */
	dirty: new Set(), reads: [], saveTimer: 0,
	/** files a drawing wanted and didn't find, read first when idle; files with nothing left to read */
	want: new Set(), whole: new Set(), sweeping: false,
	/** Background reading: one piece at a time, whoever asks, and none while a play is getting its sound. */
	lane: Promise.resolve(), held: 0, waiting: [],
	/** pieces a play has decoded already, their figures not yet taken: "file:startMs" to the decoded sound */
	ready: new Map(),
	/** pieces that couldn't be decoded: "file:startMs" to when they are tried again */
	failed: new Map(), sweptAt: 0,
	/** and how long each of those is; copies with nothing in them that can be read; {file: what has been looked at}, as made */
	bad: new Map(), broken: new Set(), index: null,
	/** what lacked a waveform at the first look, for the log's one line */
	lacking: null, logged: false,
	/** Whether [a]..[b] of [file] has been looked at: read, or found unreadable. */
	lookedAt(file, a, b) {
		if (!this.index) {
			this.index = new Map();
			for (const [key, ms] of [...this.read, ...this.bad]) {
				const at = key.lastIndexOf(':'), f = key.slice(0, at), start = Number(key.slice(at + 1));
				if (!this.index.has(f)) this.index.set(f, []);
				this.index.get(f).push([start, start + ms]);
			}
			for (const [f, list] of this.index) {
				const joined = [];
				for (const [x, y] of list.sort((m, n) => m[0] - n[0])) {
					const last = joined[joined.length - 1];
					if (last && x - last[1] <= 300) last[1] = Math.max(last[1], y); else joined.push([x, y]);
				}
				this.index.set(f, joined);
			}
		}
		return (this.index.get(file) || []).some(([x, y]) => a >= x - 300 && b <= y + 300);
	},
	/** Whether there is any figure of [a]..[b] of [file]. */
	any(file, a, b) {
		for (let k = Math.floor(a / this.CHUNK); k * this.CHUNK < b; k++) if (this.chunks.has(file + ':' + k)) return true;
		return false;
	},
	/** Holds the reading back until the function returned is called. */
	hold() {
		this.held++;
		let done = false;
		return () => {
			if (done) return;
			done = true;
			if (!--this.held) this.waiting.splice(0).forEach((go) => go());
		};
	},
	free() { return this.held ? new Promise((go) => this.waiting.push(go)).then(() => this.free()) : Promise.resolve(); },
	/** Runs [work] when its turn comes. */
	turn(work) {
		const run = this.lane.then(() => this.free()).then(work);
		this.lane = run.catch(() => {});
		return run;
	},
	isRead(file, sg) { const key = file + ':' + sg.startMs; return this.read.get(key) >= (sg.durMs || 0) || this.failed.get(key) > Date.now(); },
	/** One saved piece into the figures, unless that has been done. */
	readPiece(file, sg, ctx) {
		return this.turn(async () => {
			if (this.isRead(file, sg)) return false;
			const key = file + ':' + sg.startMs;
			let buf = this.ready.get(key);
			this.ready.delete(key);
			try {
				if (!buf) buf = sg.composed ? await wholePiece(ctx, sg) : await decodePiece(ctx, sg, true);
				this.fill(file, sg.startMs, buf);
				this.bad.delete(key);
				this.done(file, sg.startMs, sg.durMs || 0);
			} catch {
				this.failed.set(key, Date.now() + 60000);
				this.bad.set(key, sg.durMs || 30000);
				this.index = null;
				this.version++;
			}
			await new Promise((res) => setTimeout(res, 0)); // let the page breathe between pieces
			return true;
		});
	},
	/** A piece decoded to be played: its figures are taken from that, after the sound is out. */
	take(file, sg, buf) {
		if (this.isRead(file, sg)) return;
		this.ready.set(file + ':' + sg.startMs, buf);
		this.readPiece(file, sg, this.decoder()).catch(() => {});
	},
	/** The pieces of [file] that touch [from]..[to] are read; false when none of that sound is saved here. */
	async loadRange(file, from, to) {
		await this.free();
		const segs = (await wavePieces(file)).filter((sg) => sg.startMs < to && sg.startMs + (sg.durMs || 30000) > from);
		/* the piece still being written has its figures as it comes in */
		const live = audio.segment && audio.segment.file === file ? audio.segment.startMs : Infinity, ctx = this.decoder();
		for (const sg of segs) if (sg.startMs < live && ctx) await this.readPiece(file, sg, ctx);
		return segs.length > 0;
	},
	/**
	 * Reads the whole of [file]'s saved sound quietly in the background, so the strip of the whole
	 * recording and every zoom show real sound, not only where you've been. Each saved piece is
	 * decoded once, the one nearest [near]() (the middle of what's on screen) first; it stops when
	 * [near] gives null (the editor closed) and picks up where it left off next time. The piece
	 * still being written is left until it's saved. [done] repaints, at most four times a second.
	 * One reading of a file at a time: whoever asks while it runs takes it over, with their own [near] and [done] (a page
	 * that has gone doesn't stop it for the one now open), and nothing is decoded twice.
	 */
	loadAll(file, near, done) {
		const going = this.running.get(file);
		if (going) { going.near = near; going.done = done; return going.promise; }
		const ctx = this.decoder();
		if (!ctx) return Promise.resolve();
		const job = { near, done };
		this.running.set(file, job);
		job.promise = this.readAll(file, ctx, job);
		return job.promise;
	},
	async readAll(file, ctx, job) {
		try {
			await this.free();
			/* "aac:file": the recording's own sound, saved from the PC */
			const pieces = await wavePieces(file);
			if (!pieces.length && file.startsWith('aac:') && aacSizes[file.slice(4)] !== undefined && !this.broken.has(file)) { this.broken.add(file); this.version++; }
			const todo = pieces.filter((sg) => !this.isRead(file, sg));
			let shown = performance.now();
			while (todo.length) {
				const mid = job.near();
				if (mid == null) break;
				const live = audio.segment && audio.segment.file === file ? audio.segment.startMs : Infinity;
				let at = 0;
				for (let i = 1; i < todo.length; i++) if (Math.abs(todo[i].startMs + 15000 - mid) < Math.abs(todo[at].startMs + 15000 - mid)) at = i;
				const sg = todo.splice(at, 1)[0];
				if (sg.startMs >= live) continue;
				await this.readPiece(file, sg, ctx);
				if (performance.now() - shown > 250 && job.near() != null) { shown = performance.now(); job.done(); }
				await new Promise((res) => setTimeout(res, 0)); // let the page breathe between pieces
			}
		} finally { this.running.delete(file); }
		if (job.near() != null) job.done();
	},
	/** What the sound is decoded with: before a click, one that plays nothing and so may be made at any time. */
	decoder() {
		const C = window.OfflineAudioContext || window.webkitOfflineAudioContext;
		if (audio.ctx) return audio.ctx;
		/* at the device's own rate: a play may take what is decoded here, and Share writes at that rate */
		try { return this.offline || (this.offline = C ? new C(1, 1, soundRate()) : null); } catch { return null; }
	},
	/** A piece of [file] has its figures: kept, so it isn't read again. */
	done(file, startMs, durMs) {
		this.read.set(file + ':' + startMs, durMs);
		this.index = null;
		this.reads.push({ id: file + '@' + startMs, file, startMs, durMs });
		this.saveSoon();
	},
	saveSoon() { if (!this.saveTimer) this.saveTimer = setTimeout(() => this.save(), 1500); },
	save() {
		clearTimeout(this.saveTimer);
		this.saveTimer = 0;
		if (!this.dirty.size && !this.reads.length) return Promise.resolve();
		const chunks = [...this.dirty].filter((key) => this.chunks.has(key)).map((key) => {
			const at = key.lastIndexOf(':'), bytes = new Uint8Array(this.CHUNK / this.BIN), c = this.chunks.get(key);
			/* the root, so that quiet sound keeps its shape in a byte */
			for (let i = 0; i < bytes.length; i++) bytes[i] = Math.round(Math.sqrt(Math.min(1, c[i])) * 255);
			return { id: key, file: key.slice(0, at), k: Number(key.slice(at + 1)), bytes };
		});
		const reads = this.reads;
		this.dirty = new Set();
		this.reads = [];
		return waveStore.put(chunks, reads);
	},
	/** What was kept, before the first screen is drawn. */
	async restore() {
		for (const x of await waveStore.all()) {
			if (!x.bytes) { this.read.set(x.file + ':' + x.startMs, x.durMs); continue; }
			let c = this.chunks.get(x.id);
			if (!c) this.chunks.set(x.id, (c = new Float32Array(this.CHUNK / this.BIN)));
			for (let i = 0; i < c.length; i++) c[i] = Math.max(c[i], (x.bytes[i] / 255) ** 2);
		}
		this.scales.clear();
		this.index = null;
		this.version++;
	},
	/** The figures of one recording, or of all, go with its sound. */
	forget(file) {
		const mine = (key) => file === undefined || key.startsWith(file + ':');
		this.index = null;
		if (file === undefined) this.broken.clear(); else this.broken.delete(file);
		for (const m of [this.chunks, this.read, this.failed, this.ready, this.bad]) for (const key of [...m.keys()]) if (mine(key)) m.delete(key);
		for (const set of [this.tried, this.dirty]) for (const key of [...set]) if (mine(key)) set.delete(key);
		this.reads = this.reads.filter((x) => file !== undefined && x.file !== file);
		if (file === undefined) this.whole.clear(); else this.whole.delete(file);
		this.scales.clear();
		this.version++;
		return waveStore.remove(file);
	},
	/** Whether every chunk of [from]..[to] is here. */
	has(file, from, to) {
		for (let k = Math.floor(Math.max(0, from) / this.CHUNK); k * this.CHUNK < to; k++) if (!this.chunks.has(file + ':' + k)) return false;
		return to > from;
	},
	/** Sound being saved, as it comes in: [buf] begins at session time [ms]. */
	live(file, ms, buf) {
		/* arrival times jitter: one piece follows on from the last where it is close */
		const at = this.liveAt && this.liveAt.file === file && Math.abs(this.liveAt.ms - ms) < 100 ? this.liveAt.ms : ms;
		this.liveAt = { file, ms: at + buf.duration * 1000 };
		const rate = buf.sampleRate, l = buf.getChannelData(0), r = buf.getChannelData(1), per = rate * this.BIN / 1000;
		for (let i = 0; i < buf.length;) {
			const t = at + (i / rate) * 1000, k = Math.floor(t / this.CHUNK), key = file + ':' + k, bin = Math.floor((t % this.CHUNK) / this.BIN);
			let bins = this.chunks.get(key), v = 0;
			if (!bins) { this.chunks.set(key, (bins = new Float32Array(this.CHUNK / this.BIN))); this.version++; }
			for (const e = Math.min(buf.length, i + per); i < e; i++) v = Math.max(v, Math.abs(l[i]), Math.abs(r[i]));
			if (v > bins[bin]) bins[bin] = v;
			this.dirty.add(key);
		}
		if (performance.now() - (this.liveShown || 0) > 1000) { this.liveShown = performance.now(); this.scales.delete(file); this.version++; }
		this.saveSoon();
	},
	/** Listening is having trouble: nothing is read meanwhile. */
	strained: () => state.stream && audio.dropouts.some((t) => performance.now() - t < 10000),
	/** Reads what has no figures yet, when idle: what the screen wanted first, then every recording, the newest first. */
	async sweep() {
		if (this.sweeping || document.hidden || this.strained() || listeningLive()) return;
		this.sweeping = true;
		try {
			if (!this.lacking && soundLoaded && aacLoaded) this.lacking = new Set(recordings.filter((r) => waveState(r.file) === 'making').map((r) => r.file));
			/* what a screen asked for first, then the newest first */
			const all = recordings.slice().sort((a, b) => (b.startedAt || 0) - (a.startedAt || 0)).map((r) => r.file).concat(Object.keys(aacSizes).map((f) => 'aac:' + f)), kept = new Set(all);
			/* a look at everything again now and then: what was missed is found */
			if (Date.now() - this.sweptAt > 120000) { this.sweptAt = Date.now(); this.whole.clear(); }
			for (const file of new Set([...this.want].reverse().concat(all))) {
				/* what a screen is reading comes first */
				if (this.strained() || document.hidden || this.running.size || listeningLive()) break;
				/* one a screen is reading is left to it */
				if (!kept.has(file) || this.whole.has(file) || this.running.has(file)) continue;
				const before = this.version;
				await this.loadAll(file, () => (this.strained() || document.hidden || listeningLive() ? null : 0), () => {});
				const waits = [...this.failed.keys()].some((k) => k.startsWith(file + ':') && this.failed.get(k) > 0 && !this.read.has(k));
				if (!this.strained() && !document.hidden && !waits) { this.whole.add(file); this.want.delete(file); }
				if (this.version !== before && (view.name === 'recordings' || view.name === 'monitor') && !document.querySelector('dialog[open]')) render();
			}
			/* kept at once: a page closed soon after doesn't make them again */
			await this.save();
			this.tell();
		} catch { /* no sound to read here */ } finally { this.sweeping = false; }
	},
	/** One line in the log, once everything has its waveform or can't have one. */
	tell() {
		if (this.logged || !this.lacking) return;
		const states = recordings.filter((r) => !r.live).map((r) => [r.file, waveState(r.file)]);
		if (states.some(([, s]) => s === 'making')) return;
		this.logged = true;
		const count = (is) => states.filter(([f, s]) => s === is && (is !== 'wave' || this.lacking.has(f))).length;
		if (states.some(([f, s]) => s !== 'wave' || this.lacking.has(f))) applog.add('I', 'Waveforms: ' + count('wave') + ' made, ' + count('none') + ' with no sound, ' + count('unreadable') + ' unreadable');
	},
	/** Puts one decoded piece starting at [startMs] into [file]'s 10 ms bins (the loudest sample of each). */
	fill(file, startMs, buf) {
		const rate = buf.sampleRate, l = buf.getChannelData(0), rr = buf.numberOfChannels > 1 ? buf.getChannelData(1) : l;
		const per = rate * this.BIN / 1000, n = Math.ceil(buf.length / per);
		let key = '', bins = null;
		for (let b = 0; b < n; b++) {
			const t = startMs + b * this.BIN, k = Math.floor(t / this.CHUNK);
			if (file + ':' + k !== key) {
				key = file + ':' + k;
				bins = this.chunks.get(key);
				if (!bins) { bins = new Float32Array(this.CHUNK / this.BIN); this.chunks.set(key, bins); }
				this.tried.add(key);
			}
			this.dirty.add(key);
			let v = 0;
			for (let i = Math.floor(b * per), e = Math.min(buf.length, Math.floor((b + 1) * per)); i < e; i++) {
				const a = Math.abs(l[i]), c = Math.abs(rr[i]);
				if (a > v) v = a;
				if (c > v) v = c;
			}
			const at = Math.floor((t % this.CHUNK) / this.BIN);
			if (v > bins[at]) bins[at] = v;
		}
		this.scales.delete(file);
		this.version++;
		this.saveSoon();
	},
	/** The loudest moment and the average of [t0]..[t1], walked a 10 s chunk at a time. Null if none of it is read. */
	read10(file, t0, t1) {
		let top = 0, sum = 0, n = 0;
		for (let t = Math.max(0, Math.floor(t0)); t < t1;) {
			const k = Math.floor(t / this.CHUNK), c = this.chunks.get(file + ':' + k), stop = Math.min(t1, (k + 1) * this.CHUNK);
			if (!c) { this.want.add(file); t += Math.ceil((stop - t) / this.BIN) * this.BIN; continue; }
			for (let i = Math.floor((t % this.CHUNK) / this.BIN); t < stop; t += this.BIN, i++) {
				const v = c[Math.min(i, c.length - 1)];
				if (v > top) top = v;
				sum += v; n++;
			}
		}
		return n ? [top, sum / n] : null;
	},
	/** The loudest moment of [t0]..[t1] (0..1, linear), or null if not read. */
	peak(file, t0, t1) { const v = this.read10(file, t0, t1); return v && v[0]; },
	/** One bar's height for [t0]..[t1] of [file] (0..1, linear): mostly its average, with some of its loudest moment. Null if not read. */
	bar(file, t0, t1) { const v = this.read10(file, t0, t1); return v && 0.35 * v[0] + 0.65 * v[1]; },
	/** What the loudest bars are scaled to: nearly the loudest read, so one bang doesn't flatten the rest. */
	scale(file) {
		if (this.scales.has(file)) return this.scales.get(file);
		const all = [];
		for (const [k, c] of this.chunks) if (k.startsWith(file + ':')) for (let i = 0; i < c.length; i += 5) all.push(c[i]);
		const sorted = Float32Array.from(all).sort(); // numbers, sorted natively: hours of sound take no time to speak of
		const v = sorted.length ? Math.max(0.02, sorted[Math.floor((sorted.length - 1) * 0.995)]) : 1;
		this.scales.set(file, v);
		return v;
	},
	/** The loudness per 100 ms of [from]..[to], for settling an end in a pause. */
	env(file, from, to) {
		const n = Math.max(1, Math.ceil((to - from) / Trim.STEP)), out = new Float32Array(n);
		for (let i = 0; i < n; i++) {
			const c0 = from + i * Trim.STEP;
			for (let t = c0; t < c0 + Trim.STEP; t += this.BIN) {
				const c = this.chunks.get(file + ':' + Math.floor(t / this.CHUNK));
				const v = c ? c[Math.floor((t % this.CHUNK) / this.BIN)] : 0;
				if (v > out[i]) out[i] = v;
			}
		}
		return out;
	},
};

/* ---------- whether a waveform can be drawn (the app's words) ---------- */
const WAVE_WORDS = { making: 'Making the waveform…', none: 'No sound in this browser', unreadable: 'Couldn’t read its sound' };
/** What there is to draw of [from]..[to] of [file] (a session, or "aac:recording"): 'wave', or why not, one of [WAVE_WORDS]. */
function waveState(file, from = 0, to = Infinity) {
	if (!soundLoaded || !aacLoaded) return 'making';
	const copy = file.startsWith('aac:') ? file.slice(4) : null;
	const runs = !copy ? soundRuns(file) : aacSizes[copy] === undefined ? [] : [{ startMs: 0, durMs: copyMs[copy] || Number.MAX_SAFE_INTEGER }];
	const inside = runs.map((x) => [Math.max(from, x.startMs), Math.min(to, x.startMs + x.durMs)]).filter(([a, b]) => b > a);
	if (!inside.length) return 'none';
	if (copy && Wave.broken.has(file)) return 'unreadable';
	/* being heard now: drawn as it comes in */
	const live = (session && session.id === file) || (audio.segment && audio.segment.file === file);
	if (!live && !inside.every(([a, b]) => Wave.lookedAt(file, a, b))) return 'making';
	return inside.some(([a, b]) => Wave.any(file, a, Math.min(b, a + 24 * 3600000))) ? 'wave' : live ? 'making' : 'unreadable';
}
/** The same for a picture made of several [files]. */
function waveStates(files) {
	const all = files.map((f) => waveState(f));
	return ['making', 'wave', 'unreadable'].find((x) => all.includes(x)) || 'none';
}
/** ". No sound in this browser" for a screen reader's name; '' where there is a waveform. */
const waveSaid = (state) => (state === 'wave' ? '' : '. ' + WAVE_WORDS[state]);

/* ---------- the sound's bars ----------
 * The one measure and the one drawing of the sound's bars, everywhere sound is drawn (the app's ui/Bars.kt): 1.5 px wide,
 * one every 2.5; the thin strips (a whole recording at a glance) 1 every 2. In whole screen pixels, so edges stay crisp. */
function barMeasure(thin) {
	const d = window.devicePixelRatio || 1;
	const w = Math.max(1, Math.round((thin ? 1 : 1.5) * d)), p = Math.max(w + 1, Math.round((thin ? 2 : 2.5) * d));
	const width = w / d, pitch = p / d;
	return {
		width, pitch, dpr: d,
		/** how many bars fit [across], at least one */
		count: (across) => Math.max(1, Math.floor(across / pitch)),
		/** where the first starts so that [n] sit in the middle of [across] */
		left: (across, n) => Math.floor(Math.max(0, (across - (n - 1) * pitch - width) / 2) * d) / d,
	};
}
/** One bar of sound from [x], [high] tall about [mid] and no shorter than it is wide, in the pen's fill colour. */
function soundBar(g, x, mid, high, m) {
	const d = m.dpr, tall = Math.max(m.width, Math.round(high * d) / d);
	roundRect(g, Math.round(x * d) / d, Math.round((mid - tall / 2) * d) / d, m.width, tall, m.width / 2);
}

/** A canvas sized to its box at the screen's density, ready to draw on in CSS pixels. */
function canvasPen(canvas) {
	const w = canvas.clientWidth, hgt = canvas.clientHeight, dpr = window.devicePixelRatio || 1;
	if (!w || !hgt) return null;
	if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(hgt * dpr)) { canvas.width = Math.round(w * dpr); canvas.height = Math.round(hgt * dpr); }
	const g = canvas.getContext('2d');
	g.setTransform(dpr, 0, 0, dpr, 0, 0);
	g.clearRect(0, 0, w, hgt);
	return { g, w, h: hgt };
}
function roundRect(g, x, y, w, hgt, r) {
	g.beginPath();
	if (g.roundRect) g.roundRect(x, y, w, hgt, r); else g.rect(x, y, w, hgt);
	g.fill();
}
/** A time in a white bubble at [y], kept inside the width. */
function timeBubble(g, w, x, y, text) {
	g.font = '500 ' + 12 * textScale() + 'px ' + getComputedStyle(document.body).fontFamily;
	const tw = g.measureText(text).width, bw = tw + 14, bh = 12 * textScale() + 8, bx = Math.max(0, Math.min(w - bw, x - bw / 2));
	g.fillStyle = tokenColour('--text'); roundRect(g, bx, y, bw, bh, bh / 2);
	g.fillStyle = tokenColour('--ground'); g.textBaseline = 'middle'; g.fillText(text, bx + 7, y + bh / 2 + 0.5);
}

/** An AAC file saved in this browser, to the share sheet where there is one, otherwise downloaded. */
async function shareAacFile(file) {
	const rec = await idb.aacGet(file);
	if (!rec) return toast('That AAC file isn’t saved in this browser.');
	const name = fileBase(file) + '.m4a', f = new File([rec.blob], name, { type: 'audio/mp4' });
	if (navigator.canShare && navigator.canShare({ files: [f] })) {
		try { await navigator.share({ files: [f], title: name }); return; } catch (e) { if (e && e.name === 'AbortError') return; }
	}
	download(name, rec.blob);
	toast('Sharing isn’t available here, so the file was downloaded.');
}

/* ---------- the players ----------
 * One player, two pictures, the same as the app's: a clip's sound (through `player`) and its video
 * from the PC (one <video>, kept through every rebuild) share one page and one mini player, and
 * only the picture changes when you switch. Every time on them is counted along what the clip
 * keeps, its cut-outs left out, so the two meet at the same moment. */

/** The video playing now, full or small: {r, c, j, file, key, v, leave}. */
let watching = null;
/**
 * The page while it's open ([dlg], the [sig] it was built for, [paint] each frame), [hold] while the
 * next thing is on its way (so the page doesn't close in between), [note] the note sheet opened
 * over it, [back] the moment to come back to after Edit audio or Clip Studio.
 */
const pl = { dlg: null, sig: '', paint: null, hold: 0, note: null, back: null, backTimer: 0, park: null, fsLeftAt: 0, asked: false, rta: null, pic: null };

const PL_ICONS = {
	prev: '<path d="M6 5v14"/><path fill="currentColor" d="M19 5.5v13L9 12z"/>',
	next: '<path d="M18 5v14"/><path fill="currentColor" d="M5 5.5v13L15 12z"/>',
	full: '<path d="M4 9V4h5M15 4h5v5M20 15v5h-5M9 20H4v-5"/>',
	fullOff: '<path d="M9 4v5H4M20 9h-5V4M15 20v-5h5M4 15h5v5"/>',
};
const plIcon = (name, size = 24) => h('span', { 'aria-hidden': 'true', style: { display: 'inline-flex' }, html: `<svg width="${size}" height="${size}" viewBox="0 0 24 24">${PL_ICONS[name]}</svg>` });

/** The sound's picture: a scalloped round with bars of sound in it, on a deep blue field. Decoration only. */
const PL_COOKIE = (() => {
	let d = '';
	for (let i = 0; i <= 120; i++) { const a = i / 120 * Math.PI * 2, rr = 44 + 3 * Math.cos(a * 10); d += (i ? 'L' : 'M') + (50 + rr * Math.cos(a)).toFixed(2) + ' ' + (50 + rr * Math.sin(a)).toFixed(2); }
	return d + 'Z';
})();
function plArt(c) {
	let seed = 0; for (const ch of String(c ? c.id : 'aac')) seed = (seed * 31 + ch.charCodeAt(0)) >>> 0;
	let bars = '';
	for (let k = 0; k < 17; k++) {
		const a = 0.25 + 0.75 * Math.abs(Math.sin(k * 0.83 + (seed % 7))) * (0.55 + 0.45 * Math.abs(Math.cos(k * 0.37 + (seed % 5)))), hh = (a * 30).toFixed(1);
		bars += `<path d="M${(30 + k * 2.5).toFixed(1)} ${(50 - hh / 2).toFixed(1)}v${hh}"/>`;
	}
	return h('span.pl-art', { 'aria-hidden': 'true', html: `<svg viewBox="0 0 100 100"><path class="pl-cookie" d="${PL_COOKIE}"/><g class="pl-art-bars">${bars}</g></svg>` });
}

/* ---------- the media keys and the lock screen: they act on what is playing, and on nothing else ---------- */
/** Clip Studio's preview while it is open: {name, playing(), toggle()}. */
let studioNow = null;
function mediaNow() {
	if (studioNow) return { name: studioNow.name, playing: studioNow.playing(), toggle: studioNow.toggle };
	const m = plMedia();
	if (m) return { name: m.c ? shortName(m.c) : playingNow(m.key).title, playing: !m.paused(), toggle: m.toggle, seek: m.seek };
	if (player.key !== 'trim') return null;
	const edited = view.edit && findClip(view.edit.key);
	return { name: edited ? shortName(edited[1]) : 'Edit audio', playing: !player.paused, toggle: () => player.toggle() };
}
let mediaSaid = '', sessionBefore = null;
function mediaSync() {
	const now = mediaNow(), said = now ? [now.name, now.playing, !!now.seek].join('|') : '';
	if (said === mediaSaid) return;
	mediaSaid = said;
	/* where the browser asks what kind of sound this is (Safari): a clip is playback, and it goes back after */
	const session = navigator.audioSession;
	if (session && now && now.playing) { if (sessionBefore === null) sessionBefore = session.type; session.type = 'playback'; } else if (session && sessionBefore !== null) { session.type = sessionBefore; sessionBefore = null; }
	const keys = navigator.mediaSession;
	if (!keys) return;
	keys.metadata = now && window.MediaMetadata ? new MediaMetadata({ title: now.name }) : null;
	keys.playbackState = !now ? 'none' : now.playing ? 'playing' : 'paused';
	const on = (action, fn) => { try { keys.setActionHandler(action, fn); } catch { /* not one this browser knows */ } };
	const want = (playing) => () => { const n = mediaNow(); if (n && n.playing !== playing) n.toggle(); };
	on('play', now ? want(true) : null);
	on('pause', now ? want(false) : null);
	on('seekto', now && now.seek ? (d) => { const n = mediaNow(); if (n && n.seek) n.seek(d.seekTime * 1000); } : null);
}

/** What plays now as one shape, sound or video, or null. at/len/seek are in ms along what the clip keeps. */
function plMedia() {
	if (watching) {
		const { v, r, c } = watching;
		const len = () => (v.duration && isFinite(v.duration) ? v.duration * 1000 : keptMs(c)) || 1;
		return { kind: 'video', key: watching.key, r, c, aac: null, len,
			at: () => Math.min(len(), v.currentTime * 1000), paused: () => v.paused, ended: () => v.ended || (v.paused && v.currentTime * 1000 >= len() - 50),
			seek: (ms) => { v.currentTime = Math.max(0, Math.min(len(), ms)) / 1000; },
			toggle: () => { if (v.paused) { if (v.currentTime * 1000 >= len() - 50) v.currentTime = 0; v.play().catch(() => {}); } else v.pause(); } };
	}
	const key = nowPlaying();
	if (!key) return null;
	const what = playingNow(key), c = what.c;
	const len = () => Math.max(1, c ? keptMs(c) : player.toMs - player.fromMs);
	return { kind: 'sound', key, r: what.r, c, aac: what.aac, sess: what.sess, len,
		at: () => { const p = Math.max(player.fromMs, Math.min(player.toMs, player.posMs())); return Math.min(len(), c ? timeToKept(c, p) : p - player.fromMs); },
		paused: () => player.paused, ended: () => !!player.ended,
		seek: (ms) => { ms = Math.max(0, Math.min(len(), ms)); player.seek(c ? (ms >= len() ? c.endMs : keptToTime(c, ms)) : player.fromMs + ms); },
		toggle: () => player.toggle() };
}
/** The clips before and after [c] in its session, in the list's order (by time). */
function plNeighbours(r, c) {
	if (!r || !c) return [null, null];
	const list = r.clips.slice().sort((a, b) => a.startMs - b.startMs), i = list.findIndex((x) => x.id === c.id);
	return i < 0 ? [null, null] : [list[i - 1] || null, list[i + 1] || null];
}
/** Clip [c]'s video when this browser can play it (made, and this is the controller), else null. */
function plVideo(r, c) {
	const x = r && c && state.canSendClipList ? clipVideoInfo(r, c) : null;
	return x && x.v && x.v.state === 'done' ? { j: x.v, file: x.vfile } : null;
}
/** Plays [c] in the page from [atKept]: its video when [asVideo] and there is one here, otherwise its sound. */
function plOpen(r, c, asVideo, atKept = 0, paused = false) {
	const vid = asVideo ? plVideo(r, c) : null;
	pl.hold = Date.now(); view.fullPlayer = true;
	if (vid) return watchVideo(r, c, vid.j, vid.file, atKept, paused);
	return player.play(clipKey(r, c), r.file, c.startMs, c.endMs, keptToTime(c, atKept), c.skips, paused);
}
const plStop = () => { view.fullPlayer = false; if (watching) watching.leave(); else player.stop(); render(); };
const plSmall = () => { view.fullPlayer = false; render(); };

/**
 * The clip's sound as the seek bar, the same in the page and in full screen: the played part blue,
 * a white line with a round top; tap or drag anywhere, the time over the line while dragging, one
 * seek when it's let go. No sound known yet: a plain bar in the same room.
 */
function plSeekBar(m, label, unlit = '--waveform') {
	let scrub = null;
	const canvas = h('canvas.pl-seek-canvas', { 'aria-hidden': 'true' });
	const el = h('div.pl-seek', { role: 'slider', tabindex: '0', 'aria-label': 'Position in ' + label, 'aria-valuemin': '0' }, canvas);
	const PAD = 8, LIFT = 28; // the canvas reaches LIFT px above the bar, for the time while dragging
	const paint = () => {
		const len = m.len(), now = scrub !== null ? scrub : m.at();
		el.setAttribute('aria-valuemax', String(Math.round(len / 1000)));
		el.setAttribute('aria-valuenow', String(Math.round(now / 1000)));
		el.setAttribute('aria-valuetext', playTime(now) + ' of ' + playTime(len));
		const p = canvasPen(canvas);
		if (!p) return;
		const { g, w: W, h: H } = p, inner = W - PAD * 2, top = LIFT + 4, foot = H - 2, mid = (top + foot) / 2;
		const px = PAD + Math.min(1, now / len) * inner;
		const marks = m.c && m.r ? clipStretches(m.r, m.c) : m.sess ? swappedStretches(m.sess) : [];
		el.setAttribute('aria-label', 'Position in ' + label + (marks.length ? '. ' + swappedWords(marks) : ''));
		const w = m.r && m.c ? waveFor(m.r.file, m.c.startMs, m.c.endMs) : null;
		if (!w || !w.env) {
			const bh = 6, y = mid - bh / 2;
			g.fillStyle = tokenColour(unlit); roundRect(g, PAD, y, inner, bh, bh / 2);
			g.fillStyle = tokenColour('--blue-ink'); roundRect(g, PAD, y, Math.max(bh, px - PAD), bh, bh / 2);
		} else {
			const bar = barMeasure(), bars = bar.count(inner), left = PAD + bar.left(inner, bars), room = foot - top;
			for (let k = 0; k < bars; k++) {
				const t = len * (k + 0.5) / bars;
				const a = Math.max(0.08, Math.min(1, (loudAt(w, m.c ? keptToTime(m.c, t) : t) || 0.04) * 1.6));
				const x = left + k * bar.pitch;
				g.fillStyle = tokenColour(x + bar.width / 2 <= px ? '--blue-ink' : unlit);
				soundBar(g, x, mid, a * room, bar);
			}
		}
		g.fillStyle = tokenColour('--muted');
		for (const [a, b] of marks) roundRect(g, PAD + Math.min(1, a / len) * inner, foot - 2.5, Math.max(2.5, Math.min(1, (b - a) / len) * inner), 2.5, 1.25);
		g.fillStyle = tokenColour('--text');
		g.fillRect(px - 1.5, top - 2, 3, foot - top + 2);
		g.beginPath(); g.arc(px, top - 2, 7, 0, Math.PI * 2); g.fill();
		if (scrub !== null) timeBubble(g, W, px, 0, playTime(now));
	};
	el.addEventListener('pointerdown', (e) => {
		if (e.button !== 0) return;
		const rect = el.getBoundingClientRect();
		const msAt = (x) => Math.round(Math.max(0, Math.min(1, (x - rect.left - PAD) / (rect.width - PAD * 2))) * m.len());
		scrub = msAt(e.clientX);
		el.setPointerCapture(e.pointerId);
		const move = (ev) => { scrub = msAt(ev.clientX); paint(); };
		const up = (ev) => {
			el.removeEventListener('pointermove', move); el.removeEventListener('pointerup', up); el.removeEventListener('pointercancel', up);
			const to = scrub; scrub = null;
			if (ev.type === 'pointerup') m.seek(to);
			paint();
		};
		el.addEventListener('pointermove', move); el.addEventListener('pointerup', up); el.addEventListener('pointercancel', up);
		paint(); e.preventDefault(); e.stopPropagation();
	});
	return { el, paint, scrubbing: () => scrub !== null, now: () => (scrub !== null ? scrub : m.at()) };
}

/** Previous clip · back 5 s · Play/Pause · forward 5 s · next clip, with [paint] keeping them true. */
function plKeys(m, big) {
	const [prev, next] = plNeighbours(m.r, m.c);
	const asVideo = m.kind === 'video';
	const round = (ic, label, onclick, cls = '') => h('button.pl-key' + cls, { type: 'button', 'aria-label': label, title: label, onclick }, ic);
	/* more than 3 s in, back to the start first; dimmed only when there is nowhere to go */
	const prevBtn = round(plIcon('prev', 26), 'Previous clip', () => { if (m.at() > 3000 || !prev) m.seek(0); else plOpen(m.r, prev, asVideo); }, '.pl-skip');
	const nextBtn = round(plIcon('next', 26), 'Next clip', () => { if (next) plOpen(m.r, next, asVideo); }, '.pl-skip');
	nextBtn.disabled = !next;
	const play = h('button.pl-play', { type: 'button', 'data-key': big ? 'pl-play' : 'pl-fs-play', onclick: () => m.toggle() });
	let was = '';
	const paint = () => {
		const s = m.ended() ? 'again' : m.paused() ? 'play' : 'pause';
		if (s !== was) {
			was = s;
			play.replaceChildren(icon(s === 'again' ? 'replay' : s, big ? 34 : 30));
			play.setAttribute('aria-label', s === 'again' ? 'Play again' : s === 'play' ? 'Play' : 'Pause');
		}
		prevBtn.disabled = !prev && m.at() <= 3000;
	};
	paint();
	const row = h('div.pl-keys', prevBtn,
		round(icon('back5', 28), 'Back 5 seconds', () => m.seek(m.at() - 5000), '.pl-five'),
		play,
		round(icon('fwd5', 28), 'Forward 5 seconds', () => m.seek(m.at() + 5000), '.pl-five'),
		nextBtn);
	return { el: row, paint, next };
}

/** The editors' bottom row, in the player: icon over label, each key at least 64 wide. */
const plTool = (label, ic, onclick, busy) => h('button.pl-tool', { type: 'button', onclick, disabled: !!busy, 'aria-busy': busy ? 'true' : null },
	busy ? h('span.spinner') : icon(ic, 24), h('span.pl-tool-label', label));

/** Remembers the moment, so closing Edit audio or Clip Studio opened from here brings the page back to it. */
function plRemember(m, run) {
	clearInterval(pl.backTimer);
	const b = pl.back = { kind: m.kind, file: m.r.file, id: m.c.id, kept: m.at(), j: watching ? watching.j : null, vfile: watching ? watching.file : null, seen: false, armed: false };
	/* armed once it has opened (or failed to: then the page comes straight back) */
	Promise.resolve().then(run).finally(() => { b.armed = true; });
	pl.backTimer = setInterval(() => {
		if (pl.back !== b) return clearInterval(pl.backTimer);
		if (view.edit || document.querySelector('dialog.studio, dialog.vstudio, dialog.cs-projects')) { b.seen = true; return; }
		if (!b.armed) return;
		pl.back = null; clearInterval(pl.backTimer);
		/* something else started meanwhile: leave it be */
		if (nowPlaying()) return;
		const r = recordings.find((x) => x.file === b.file), c = r && r.clips.find((x) => x.id === b.id);
		if (!c) return;
		/* paused at the same moment, with the clip's new sound if it was saved */
		const kept = Math.max(0, Math.min(b.kept, keptMs(c) - 1));
		pl.hold = Date.now(); view.fullPlayer = true;
		if (b.kind === 'video' && b.j) watchVideo(r, c, b.j, b.vfile, kept, true);
		else player.play(clipKey(r, c), r.file, c.startMs, c.endMs, keptToTime(c, kept), c.skips, true);
	}, 250);
}

/** The page's insides for what plays now. Returns the nodes and the paint run every frame. */
function plBody(m) {
	const { r, c } = m;
	const title = c ? clipName(c, r) : playingNow(m.key).title;
	const vid = c ? (m.kind === 'video' ? { j: watching.j, file: watching.file } : plVideo(r, c)) : null;
	const v = m.kind === 'video' ? watching.v : null;

	/* the top: Mini player, Sound | Video (or what plays), Stop playing */
	const toVideo = () => { if (m.kind !== 'video' && vid) { const at = m.at(); plOpen(r, c, true, at, m.paused()); } };
	const toSound = () => { if (m.kind === 'video') plOpen(r, c, false, m.at(), m.paused()); };
	const seg = (label, ic, on, onclick) => h('button.pl-seg' + (on ? '.on' : ''), { type: 'button', 'aria-pressed': String(on), onclick }, icon(ic, 20), label);
	const middle = m.aac ? h('span.pl-top-what', title)
		: vid ? h('div.pl-switch', { role: 'group', 'aria-label': 'Sound or video' }, seg('Sound', 'head', m.kind === 'sound', toSound), seg('Video', 'video', m.kind === 'video', toVideo))
			: h('span.pl-top-what', 'Sound');
	const top = h('div.pl-top',
		h('button.pl-top-btn', { type: 'button', 'data-key': 'player-mini', 'aria-label': 'Mini player', title: 'Mini player', onclick: plSmall }, icon('chevDown', 26)),
		middle,
		h('button.pl-top-btn', { type: 'button', 'data-key': 'player-stop', 'aria-label': 'Stop playing', title: 'Stop playing', onclick: plStop }, icon('close', 24)));

	/* the picture: the same box for both */
	const keys = plKeys(m, true);
	const seek = plSeekBar(m, title);
	const nextCard = keys.next ? plNextCard(m, keys.next) : null;
	let pic, fs = null;
	if (v) {
		const paused = h('span.pl-paused', { 'aria-hidden': 'true' }, icon('play', 30));
		const fullBtn = h('button.pl-full', { type: 'button', 'aria-label': 'Full screen', title: 'Full screen', onclick: (e) => { e.stopPropagation(); plFull(pic, v); } }, plIcon('full', 24));
		fs = plFullControls(m, title, () => plFullOff());
		pic = h('div.pl-pic.video', { onclick: (e) => { if (fsOn()) fs.tap(e); else m.toggle(); } }, v, paused, fullBtn, nextCard, fs.el);
	} else {
		/* in full screen the spectrum's canvas is there, and this box keeps its place */
		const open = h('button.pl-full.pl-spec-full', { type: 'button', 'data-key': 'pl-spec-full', 'aria-label': 'Full screen', title: 'Full screen', onclick: (e) => { e.stopPropagation(); rtaOn(); } }, plIcon('full', 24));
		pic = h('div.pl-pic.sound', pl.rta ? null : Spectrum.element(), m.aac && player.heardEl === false ? h('span.pl-nospectrum', 'No spectrum for this file in this browser') : null, open, nextCard);
	}
	pl.pic = v ? null : pic;

	const tag = c && (c.tags || [])[0];
	/* there under the video too, unseen, so switching moves nothing */
	const soundLine = r && c ? clipSoundLine(withOpen(r), c) : null;
	const sub = m.aac ? 'OBS sound · saved in this browser' : m.sess ? 'Session sound' : !r ? '' : m.kind === 'video'
		? ['Video', watching.j.height ? watching.j.height + 'p' : null, dayLabel(cardStart(r, c))].filter(Boolean).join(' · ')
		/* where the line under it says whose sound it is, this doesn't say it again */
		: [soundLine && soundLine.act === 'Sync' ? null : soundLabel(withOpen(r), c), dayLabel(cardStart(r, c))].filter(Boolean).join(' · ');
	const heading = h('div.pl-heading',
		h('h2.pl-title#pl-title', { tabindex: '-1' }, title),
		h('div.pl-subrow', h('span.pl-sub', sub), tag ? h('span.row-tag.pl-tag', tagLabel(tag)) : null),
		soundLine && soundLine.act ? h('div' + (m.kind === 'video' ? '.unseen' : ''), swapRow(soundLine, 'player', (act) => swapDo(withOpen(r), act, c))) : null);
	const pos = h('b.pl-pos'), length = h('span.pl-len');
	const statusIc = h('span.pl-status-ic'), statusText = h('span');
	const status = h('div.pl-status', { role: 'status' }, statusIc, statusText);

	/* the bottom row: the four, with their names and rules as on the clip page */
	const tools = [];
	if (r && c && !(watching && watching.foreign)) {
		tools.push(plTool('Edit note', 'edit', () => openNote(m.key, 'player', 'pl-note-key')));
		tools.push(plTool('Edit audio', 'cut', () => plRemember(m, () => { view.fullPlayer = false; const seen = videoMoment(r, c); if (watching) watching.leave(true); openEditor(r, c, seen); })));
		if (hasProjects(c)) tools.push(plTool('Clip Studio', 'film', () => plRemember(m, () => {
			view.fullPlayer = false;
			if (watching) watching.leave(true); else player.stop();
			render();
			return openProjects(r, c);
		})));
		tools.push(m.kind === 'video' ? plTool('Share', 'share', () => askDownload(watching.file, c.id, shortName(c), '', keptMs(c)))
			: plTool('Share', 'share', () => shareOne(r, c), view.sharing));
	} else if (m.aac) tools.push(plTool('Share', 'share', () => shareAacFile(m.aac)));

	let st = '';
	const paint = () => {
		if (v && !fsOn() && v.parentNode !== pic) pic.prepend(v);
		seek.paint(); keys.paint(); if (fs) fs.paint();
		const now = seek.now(), ended = m.ended(), paused = m.paused();
		pos.textContent = playTime(now); pos.classList.toggle('scrubbing', seek.scrubbing());
		length.textContent = playTime(m.len());
		pic.classList.toggle('paused', paused && !ended);
		if (nextCard) nextCard.hidden = !ended;
		if (pl.rta) pl.rta.paint(m);
		/* the analyser rests while the waveform is shown */
		if (!v) Spectrum.frame(!paused && !ended, pl.rta ? pl.rta.fit() : null);
		/* where the box is low, the card starts beside the key, not under it */
		if (!v && nextCard && ended) pic.classList.toggle('low', pic.clientHeight - nextCard.offsetHeight - parseFloat(getComputedStyle(nextCard).bottom) < 60);
		const s = (ended ? 'end' : paused ? 'paused' : 'on') + m.kind;
		if (s !== st) {
			st = s;
			const words = m.kind === 'video'
				? { onvideo: ['video', 'Playing the video from the PC'], pausedvideo: ['pause', 'Paused'], endvideo: ['check', 'Finished'] }
				: { onsound: ['volDown', 'Live mix lowered ' + settings.duckPct + '% while this plays'], pausedsound: ['volUp', 'Paused · the live mix is back at full level'], endsound: ['volUp', 'Finished · the live mix is back at full level'] };
			statusIc.replaceChildren(icon(words[s][0], 20)); statusText.textContent = words[s][1];
		}
	};
	const nodes = [top,
		h('div.pl-main',
			h('div.pl-pic-wrap' + (v ? '' : '.sound'), pic),
			h('div.pl-side',
				heading,
				h('div.pl-sound', seek.el, h('div.pl-times', pos, length)),
				keys.el,
				status,
				tools.length ? h('div.pl-tools', { role: 'toolbar', 'aria-label': 'What to do with it' }, tools) : null))];
	return { nodes, paint, scrubbing: () => seek.scrubbing() };
}

const plNextCard = (m, next) => h('button.pl-next', { type: 'button', 'data-key': 'pl-next-card', hidden: true, onclick: (e) => { e.stopPropagation(); plOpen(m.r, next, m.kind === 'video'); } },
	h('span.pl-next-art', plArt(next)), h('span.pl-next-text', h('small', 'Next in this session'), h('b', clipName(next, m.r))), icon('play', 26));

/* ---------- full screen (the spectrum) ----------
 * A layer over the page that fills the window, and the whole screen where the browser can do that for a part of a page
 * (an iPhone can't: it stays filled). The layer is one element for as long as it is open, so the state's rebuilds of the
 * page under it end neither the full screen nor the slide of its panel; what it shows is built anew when the clip changes.
 */
const RTA_SLIDE = 250;
/** The easing of the page's slides, cubic-bezier(.2, 0, 0, 1), at time [t] of 0..1. */
function easeSlide(t) {
	let lo = 0, hi = 1;
	for (let i = 0; i < 20; i++) { const u = (lo + hi) / 2; if (3 * (1 - u) * (1 - u) * u * 0.2 + u * u * u < t) lo = u; else hi = u; }
	const u = (lo + hi) / 2;
	return 3 * (1 - u) * u * u + u * u * u;
}
function rtaOn() {
	const d = pl.dlg, m = plMedia();
	if (!d || !m || m.kind !== 'sound' || pl.rta) return;
	const safeBox = h('div.pl-rta-safe', { 'aria-hidden': 'true' });
	const none = h('p.pl-rta-none', 'No spectrum for this file in this browser');
	const body = h('div.pl-rta-body');
	const el = h('div.pl-rta', { role: 'group', 'aria-label': 'Spectrum, full screen', tabindex: '-1' }, Spectrum.element(), safeBox, none, body);
	const rta = pl.rta = { el, native: false, sig: '' };
	let parts = null, seen = '', safe = null, panelFoot = 0, cover = null;
	/* how much of the foot the controls take, gliding to where it is going */
	let foot = null, from = 0, to = 0, since = 0;

	const place = () => {
		if (!parts || !el.clientWidth) return;
		const { panel, show, keys, pos, seek, len, toggle, head } = parts;
		const css = getComputedStyle(safeBox), px = (v) => parseFloat(v) || 0;
		safe = { top: px(css.paddingTop), right: px(css.paddingRight), bottom: px(css.paddingBottom), left: px(css.paddingLeft) };
		/* one row from 700 wide, if the waveform still gets 120; else the waveform over the keys */
		const need = keys.children.length * 48 + 16 + pos.offsetWidth + len.offsetWidth + toggle.offsetWidth + 120 + 5 * 8 + 24;
		const two = el.clientWidth < 700 || panel.clientWidth < need;
		const order = two ? [pos, seek.el, len, keys, toggle] : [keys, pos, seek.el, len, toggle];
		if (order.some((x, i) => panel.children[i] !== x)) {
			const f = document.activeElement, had = panel.contains(f);
			panel.append(...order);
			if (had) f.focus({ preventScroll: true });
		}
		panel.classList.toggle('two', two);
		const tall = el.clientHeight;
		panelFoot = tall - panel.offsetTop;
		/* the key that brings them back stands where the toggle stood */
		const up = panelFoot - toggle.offsetTop - panel.clientTop - toggle.offsetHeight;
		show.style.bottom = up + 'px';
		cover = [tall - up - 48, tall - up];
		head.style.maxWidth = 'calc(100% - ' + Math.round(safe.left + safe.right + 72) + 'px)';
		seek.paint();
	};
	/* The card lies above the panel and the pitches; with the panel away, above the key too */
	const cardPlace = () => {
		if (!parts || !parts.card || !safe) return;
		const line = 11 * textScale() * 1.2;
		const low = settings.spectrumPanelHidden ? Math.max(safe.bottom + line + 5, el.clientHeight - cover[0]) : panelFoot + line + 5;
		parts.card.style.bottom = Math.round(low + 8) + 'px';
	};
	const showPanel = (hidden, byKey) => {
		const { panel, show, toggle } = parts;
		panel.classList.toggle('away', hidden);
		panel.inert = hidden;
		show.hidden = !hidden;
		if (byKey) (hidden ? show : toggle).focus({ preventScroll: true });
		cardPlace();
	};
	const slide = (hidden) => {
		settings.spectrumPanelHidden = hidden;
		saveSettings();
		parts.panel.classList.add('slides');
		showPanel(hidden, true);
	};
	const build = (m) => {
		const r = m.r, title = m.c ? clipName(m.c, r) : playingNow(m.key).title;
		const keys = plKeys(m, false), seek = plSeekBar(m, title, '--pl-rta-unlit');
		const pos = h('b.pl-rta-time'), len = h('span.pl-rta-time');
		const toggle = h('button.pl-rta-key.pl-rta-hide', { type: 'button', 'data-key': 'rta-hide', 'aria-label': 'Hide the controls', title: 'Hide the controls', onclick: () => slide(true) }, icon('chev', 20));
		const show = h('button.pl-rta-key.pl-rta-show', { type: 'button', 'data-key': 'rta-show', 'aria-label': 'Show the controls', title: 'Show the controls', onclick: () => slide(false) }, icon('back', 20));
		const panel = h('div.pl-rta-panel', keys.el, pos, seek.el, len, toggle);
		const exit = h('button.pl-rta-key.pl-rta-exit', { type: 'button', 'data-key': 'rta-exit', 'aria-label': 'Exit full screen', title: 'Exit full screen', onclick: () => rtaOff() }, plIcon('fullOff', 20));
		const head = h('div.pl-rta-head', exit, h('span.pl-rta-title', title));
		const card = keys.next ? plNextCard(m, keys.next) : null;
		const f = document.activeElement, had = f && body.contains(f) ? f.dataset.key || f.getAttribute('aria-label') : null;
		parts = { keys: keys.el, keysPaint: keys.paint, seek, pos, len, toggle, show, panel, head, card };
		body.replaceChildren(head, card || '', panel, show);
		keys.paint();
		pos.textContent = playTime(seek.now()); len.textContent = playTime(m.len());
		place();
		showPanel(settings.spectrumPanelHidden, false);
		if (had) {
			const back = Array.from(body.querySelectorAll('button, [tabindex]')).find((x) => (x.dataset.key || x.getAttribute('aria-label')) === had);
			(back && !back.disabled && !back.hidden && !back.closest('[inert]') ? back : el).focus({ preventScroll: true });
		}
	};

	rta.paint = (m) => {
		if (m.kind !== 'sound') return rtaOff();
		const [prev, next] = plNeighbours(m.r, m.c);
		const sig = [m.key, m.c ? clipName(m.c, m.r) + keptMs(m.c) : '', prev && prev.id, next && next.id].join('|');
		if (sig !== rta.sig && !(parts && parts.seek.scrubbing())) { rta.sig = sig; build(m); }
		if (!Spectrum.canvas || Spectrum.canvas.parentNode !== el) el.prepend(Spectrum.element());
		none.hidden = !(m.aac && player.heardEl === false);
		const size = [el.clientWidth, el.clientHeight, textScale()].join();
		if (size !== seen) { seen = size; place(); cardPlace(); }
		parts.keysPaint();
		parts.seek.paint();
		parts.pos.textContent = playTime(parts.seek.now());
		parts.len.textContent = playTime(m.len());
		if (parts.card) parts.card.hidden = !m.ended();
	};
	/** What the spectrum is told of the layer: see Spectrum.layout. */
	rta.fit = () => {
		if (!safe) return { foot: 0 };
		const want = settings.spectrumPanelHidden ? 0 : panelFoot, now = performance.now();
		if (foot === null) { foot = from = to = want; }
		if (want !== to) { from = foot; to = want; since = now; }
		const t = reducedMotion() ? 1 : Math.min(1, (now - since) / RTA_SLIDE);
		foot = t >= 1 ? to : Math.round(from + (to - from) * easeSlide(t));
		return { safe, foot, cover: settings.spectrumPanelHidden ? cover : null };
	};

	for (const x of d.children) x.inert = true;
	d.append(el);
	placeToast();
	rta.paint(m);
	const first = settings.spectrumPanelHidden ? el : el.querySelector('.pl-play');
	first.focus({ preventScroll: true });
	/* Back leaves full screen, not the page */
	const st = history.state;
	if (st && st.obsd) try { history.pushState(Object.assign({}, st, { rta: true, d: (st.d || 0) + 1 }), ''); } catch { /* fine */ }
	const ask = el.requestFullscreen || el.webkitRequestFullscreen;
	if (ask) try { const p = ask.call(el, { navigationUI: 'hide' }); if (p) p.catch(() => {}); } catch { /* the window stays filled */ }
}
/** Back to the player's page as it was. [byBack]: the browser's Back did it, and its step is already taken. */
function rtaOff(byBack) {
	const rta = pl.rta, d = pl.dlg;
	if (!rta) return;
	pl.rta = null;
	if (fsEl() === rta.el) plFullOff();
	rta.el.remove();
	if (d) for (const x of d.children) x.inert = false;
	if (pl.pic && pl.pic.isConnected) pl.pic.prepend(Spectrum.element());
	if (!byBack && history.state && history.state.rta) { boxPops++; history.back(); }
	const key = d && d.isConnected && d.querySelector('[data-key="pl-spec-full"]');
	if (key) key.focus({ preventScroll: true });
}

/* ---------- full screen (the video) ---------- */
const fsEl = () => document.fullscreenElement || document.webkitFullscreenElement || null;
const fsOn = () => !!(pl.dlg && fsEl() && pl.dlg.contains(fsEl()));
/** The picture alone on black, turned to landscape when the video is wider than tall. An iPhone can only do that with the video itself. */
async function plFull(box, v) {
	if (box.requestFullscreen) {
		try { await box.requestFullscreen({ navigationUI: 'hide' }); } catch { return; }
	} else if (box.webkitRequestFullscreen) box.webkitRequestFullscreen();
	else if (v.webkitEnterFullscreen) { try { v.webkitEnterFullscreen(); } catch { /* not ready yet */ } return; } else return;
	pl.fsShown = performance.now();
	if (v.videoWidth >= v.videoHeight && screen.orientation && screen.orientation.lock) screen.orientation.lock('landscape').catch(() => {});
}
function plFullOff() {
	if (!fsEl()) return;
	if (document.exitFullscreen) document.exitFullscreen().catch(() => {}); else if (document.webkitExitFullscreen) document.webkitExitFullscreen();
}
const plFsChange = () => {
	/* the spectrum's: once the browser has given it and taken it back (its own Escape), ours goes too */
	if (pl.rta) { if (fsEl() === pl.rta.el) pl.rta.native = true; else if (pl.rta.native) rtaOff(); }
	if (fsEl()) return;
	pl.fsLeftAt = performance.now();
	if (screen.orientation && screen.orientation.unlock) try { screen.orientation.unlock(); } catch { /* not locked */ }
};
document.addEventListener('fullscreenchange', plFsChange);
document.addEventListener('webkitfullscreenchange', plFsChange);
/** Over the picture in full screen: ⌄ and the name, the keys in the middle, the seek bar along the foot. They hide after 3 s of playing; a tap brings them back. */
function plFullControls(m, title, onOff) {
	const keys = plKeys(m, false), seek = plSeekBar(m, title);
	const pos = h('span.pl-fs-time'), length = h('span.pl-fs-time');
	const el = h('div.pl-fs',
		h('div.pl-fs-top', h('button.pl-top-btn', { type: 'button', 'aria-label': 'Leave full screen', title: 'Leave full screen', onclick: (e) => { e.stopPropagation(); onOff(); } }, icon('chevDown', 26)), h('span.pl-fs-title', title)),
		h('div.pl-fs-mid', keys.el),
		h('div.pl-fs-foot', pos, seek.el, length, h('button.pl-top-btn', { type: 'button', 'aria-label': 'Leave full screen', title: 'Leave full screen', onclick: (e) => { e.stopPropagation(); onOff(); } }, plIcon('fullOff', 24))));
	/* a press on a key counts as being looked at */
	el.addEventListener('pointerdown', () => { pl.fsShown = performance.now(); });
	el.addEventListener('click', (e) => { if (e.target.closest('button, .pl-seek')) e.stopPropagation(); });
	const paint = () => {
		if (!fsOn()) return;
		const hide = !m.paused() && performance.now() - (pl.fsShown || 0) > 3000 && !seek.scrubbing();
		el.classList.toggle('hide', hide);
		keys.paint(); seek.paint();
		pos.textContent = playTime(seek.now()); length.textContent = playTime(m.len());
	};
	/* a tap on the picture: hidden controls come back, shown ones go */
	const tap = () => { if (el.classList.contains('hide')) pl.fsShown = performance.now(); else pl.fsShown = -1e9; };
	return { el, paint, tap };
}

/** Opens, rebuilds or closes the page to match what plays: run with every render. */
function plSync() {
	/* Edit note over the page: the one note sheet, on top of it; back to Edit note when it closes */
	const wantNote = view.note && view.note.from === 'player' && pl.dlg ? view.note.key : null;
	if (pl.note && pl.note.noteKey !== wantNote) {
		const d = pl.note; pl.note = null; d.close(); d.remove();
		if (!wantNote) setTimeout(() => { const b = pl.dlg && Array.from(pl.dlg.querySelectorAll('.pl-tool')).find((x) => x.textContent === 'Edit note'); if (b) b.focus({ preventScroll: true }); }, 0);
	}
	if (wantNote && !pl.note) {
		const d = noteSheet(true);
		if (d) { pl.note = d; document.body.append(d); d.showModal(); setTimeout(() => { const i = d.querySelector('textarea'); if (i && d.open) { i.focus(); i.setSelectionRange(i.value.length, i.value.length); } }, 0); }
	}
	const m = view.fullPlayer && !view.edit ? plMedia() : null;
	if (!m) {
		/* the next clip or the other picture is on its way: the page waits for it */
		if (view.fullPlayer && !view.edit && Date.now() - pl.hold < 4000) return;
		return plClose();
	}
	pl.hold = 0;
	if (pl.rta && m.kind !== 'sound') rtaOff();
	const [prev, next] = plNeighbours(m.r, m.c);
	const sig = [m.kind, m.key, m.c ? clipName(m.c, m.r) + (m.c.tags || []).join() + keptMs(m.c) + JSON.stringify(m.r && clipSoundLine(withOpen(m.r), m.c)) : '', m.r && m.c && plVideo(m.r, m.c) ? 'v' : '', prev && prev.id, next && next.id, !!view.sharing, settings.duckPct, player.heardEl].join('|');
	if (!pl.dlg) {
		const dlg = pl.dlg = h('dialog.pl-page.pl-in', { 'aria-labelledby': 'pl-title' });
		dlg.addEventListener('animationend', () => dlg.classList.remove('pl-in'), { once: true });
		dlg.addEventListener('cancel', (e) => {
			e.preventDefault();
			if (pl.rta) return rtaOff();
			/* Escape that just left full screen stays on the page */
			if (fsOn() || performance.now() - pl.fsLeftAt < 400) return plFullOff();
			plSmall();
		});
		dlg.addEventListener('keydown', plKeydown);
		dragDown(dlg, plSmall);
		document.body.append(dlg);
		pl.sig = '';
		whileShown(dlg, () => {
			if (pl.paint) pl.paint();
			/* nothing plays any more (and nothing is coming): the page goes */
			if (!plMedia() && Date.now() - pl.hold > 4000 && !pl.asked) { pl.asked = true; setTimeout(() => { pl.asked = false; render(); }, 0); }
		});
	}
	if (sig !== pl.sig && !(pl.scrubbing && pl.scrubbing())) {
		const a = document.activeElement, focusKey = a && pl.dlg.contains(a) ? (a.dataset.key || a.getAttribute('aria-label') || a.textContent) : null;
		pl.sig = sig;
		const b = plBody(m);
		/* the spectrum's full screen is never taken out of the page: that would end it */
		if (pl.rta) {
			for (const x of Array.from(pl.dlg.children)) if (x !== pl.rta.el) x.remove();
			for (const x of b.nodes) x.inert = true;
			pl.rta.el.before(...b.nodes);
		} else pl.dlg.replaceChildren(...b.nodes);
		pl.paint = b.paint; pl.scrubbing = b.scrubbing;
		b.paint();
		if (focusKey && !pl.rta) {
			const el = Array.from(pl.dlg.querySelectorAll('button, [tabindex]')).find((x) => (x.dataset.key || x.getAttribute('aria-label') || x.textContent) === focusKey);
			if (el && !el.disabled) el.focus({ preventScroll: true });
		}
	}
	if (!pl.dlg.open) {
		pl.dlg.showModal();
		const t = pl.dlg.querySelector('#pl-title');
		if (t) t.focus({ preventScroll: true });
	}
	setTimeout(plRaise, 0);
}
/** The page goes; a video playing on moves to the mini player (which takes it from the parking place). */
function plClose() {
	const d = pl.dlg;
	if (!d) return;
	rtaOff();
	if (fsOn()) plFullOff();
	if (pl.note) { pl.note.close(); pl.note.remove(); pl.note = null; }
	if (view.note && view.note.from === 'player') view.note = null;
	if (watching && d.contains(watching.v)) {
		if (!pl.park) { pl.park = h('div', { hidden: true }); document.body.append(pl.park); }
		pl.park.append(watching.v);
	}
	pl.dlg = null; pl.paint = null; pl.scrubbing = null; pl.sig = '';
	d.close(); d.remove();
}
/**
 * The pages under the player (a session, a clip's sheet) are rebuilt and shown again with every
 * render, which puts them on top: the page goes back over them, and its note sheet over it.
 * Questions and help stay above.
 */
function plRaise() {
	const d = pl.dlg;
	if (!d || !d.open || fsOn()) return;
	if (!Array.from(document.querySelectorAll('#view dialog[open]')).some((x) => !x.matches('.ask, .help, .walk, .note-sheet'))) return;
	const f = document.activeElement;
	d.close(); d.showModal();
	if (pl.note && pl.note.open) { pl.note.close(); pl.note.showModal(); }
	if (f && f.isConnected && f !== document.body) f.focus({ preventScroll: true });
}
/** Keys on the page: ← → 5 s, Space plays and pauses, Home/End on the seek bar; Escape is the dialog's own (Mini player). */
function plKeydown(e) {
	const m = plMedia();
	if (!m || e.altKey || e.ctrlKey || e.metaKey || (e.target.closest && e.target.closest('input, textarea, select'))) return;
	const onSeek = e.target.classList && e.target.classList.contains('pl-seek');
	if (e.key === 'Escape' && pl.rta) { e.preventDefault(); rtaOff(); return; }
	if (e.key === 'Escape' && fsOn()) { e.preventDefault(); plFullOff(); return; }
	const d = { ArrowLeft: -5000, ArrowRight: 5000 }[e.key] || (onSeek ? { ArrowDown: -5000, ArrowUp: 5000, PageDown: -30000, PageUp: 30000 }[e.key] : 0);
	if (d) m.seek(m.at() + d);
	else if (onSeek && e.key === 'Home') m.seek(0);
	else if (onSeek && e.key === 'End') m.seek(m.len());
	else if (e.key === ' ' && !e.target.closest('button')) m.toggle();
	else return;
	if (fsOn()) pl.fsShown = performance.now();
	e.preventDefault();
}

/** A page dragged down by its top or its picture goes small: [onDown] then, else it springs back. */
function dragDown(dlg, onDown) {
	let y0 = null, dy = 0, id = null;
	dlg.addEventListener('pointerdown', (e) => {
		if (e.button !== 0 || fsOn() || !e.target.closest('.pl-top, .pl-pic, .pl-pic-wrap') || e.target.closest('.pl-seek')) return;
		y0 = e.clientY; dy = 0; id = e.pointerId;
	});
	dlg.addEventListener('pointermove', (e) => {
		if (y0 === null || e.pointerId !== id) return;
		dy = Math.max(0, e.clientY - y0);
		if (dy > 8) { if (!dlg.hasPointerCapture(id)) dlg.setPointerCapture(id); dlg.style.transition = 'none'; dlg.style.transform = 'translateY(' + dy + 'px)'; }
	});
	const end = (e) => {
		if (y0 === null || e.pointerId !== id) return;
		const went = dy > 110; y0 = null;
		dlg.style.transition = ''; dlg.style.transform = '';
		if (went) { e.preventDefault(); onDown(); }
		/* a drag isn't a tap: the click it ends in does nothing */
		if (dy > 8) dlg.addEventListener('click', (c) => { c.stopPropagation(); c.preventDefault(); }, { capture: true, once: true });
	};
	dlg.addEventListener('pointerup', end); dlg.addEventListener('pointercancel', end);
}

/**
 * The mini player, one for both, above the tabs: the artwork or the moving picture, the name on
 * one line, "0:41 / 1:40 · Sound", Play/Pause and Stop playing, a thin progress line along its
 * foot. A tap opens the page. The same as the app's.
 */
function miniPlayer(key) {
	const m = plMedia();
	if (!m) return null;
	const title = m.c ? clipName(m.c, m.r) : playingNow(key).title;
	const pic = h('span.pl-mini-pic' + (m.kind === 'video' ? '.video' : ''), m.kind === 'video' ? null : plArt(m.c));
	/* the page has the picture while it's open */
	if (m.kind === 'video' && !view.fullPlayer) pic.append(watching.v);
	const fill = h('div.mini-fill'), line = h('span.mini-sub');
	const play = h('button.mini-play', { type: 'button', 'data-key': 'mini-play', onclick: () => m.toggle() });
	let was = '';
	const paint = () => {
		const len = m.len(), at = m.at(), s = m.ended() ? 'again' : m.paused() ? 'play' : 'pause';
		fill.style.transform = 'scaleX(' + Math.min(1, at / len) + ')';
		const t = playTime(at) + ' / ' + playTime(len) + ' · ' + (s === 'again' ? 'Finished' : s === 'play' ? 'Paused' : m.kind === 'video' ? 'Video' : 'Sound');
		if (line.textContent !== t) line.textContent = t;
		if (s !== was) { was = s; play.replaceChildren(icon(s === 'again' ? 'replay' : s, 22)); play.setAttribute('aria-label', s === 'again' ? 'Play again' : s === 'play' ? 'Play' : 'Pause'); }
	};
	paint();
	const bar = h('div.mini-player.pl-mini', { role: 'region', 'aria-label': 'Mini player' },
		h('div.mini-row',
			h('button.mini-open', { type: 'button', 'aria-label': 'Open the player: ' + title, onclick: () => { view.fullPlayer = true; render(); } },
				pic, h('span.pl-mini-text', h('span.mini-title', title), line)),
			play,
			h('button.mini-stop', { type: 'button', 'aria-label': 'Stop playing', onclick: () => { if (watching) watching.leave(); else player.stop(); } }, icon('close', 22))),
		h('div.mini-progress', { 'aria-hidden': 'true' }, fill));
	whileShown(bar, paint);
	return bar;
}

/**
 * Play video: the clip's extracted video from the PC, in the same page as the sound (see plBody).
 * [atKeptMs] starts it part way in, [paused] leaves it paused there (switching from a paused sound,
 * or coming back from an editor). The page stays while it's fetched.
 */
/** [foreign]: a video whose clip isn't in this browser; the player offers nothing that would change a clip. */
async function watchVideo(r, c, j, file, atKeptMs, paused, foreign) {
	pl.hold = Date.now();
	const res = await command('video.fetch', { job: j.id, quality: 'full' });
	if (!res.ok || !res.data || res.data.state !== 'ready') {
		pl.hold = 0; render();
		return toast(res.error === 'not_controller' || res.error === 'no_controller' ? 'Only the controller can get video from the PC.'
			: res.error === 'unknown_job' ? "The PC doesn't have this video any more. Extract it again." : "Couldn't open the video. Try again.");
	}
	const v = h('video.pl-video', { src: '/video/' + encodeURIComponent(res.data.token), playsinline: true, preload: 'auto', autoplay: !paused });
	const w = { r, c, j, file, key: clipKey(r, c), v, foreign };
	w.leave = (quiet) => {
		v.pause(); v.removeAttribute('src'); v.load(); v.remove();
		if (watching === w) watching = null;
		if (!quiet) render();
	};
	for (const e of ['play', 'pause']) v.addEventListener(e, () => { if (watching === w) render(); });
	if (atKeptMs) v.addEventListener('loadedmetadata', () => { v.currentTime = Math.min(v.duration || 0, atKeptMs / 1000); }, { once: true });
	if (watching) watching.leave(true);
	watching = w;
	view.fullPlayer = true;
	player.stop();
	render();
}

/* ---------- trim ----------
 * The same rules as the app (audio/Trim.kt): the clip with 15 s either side, at least a second
 * long, an end let go settles in the nearest pause within half a second. */
const Trim = {
	MIN: 1000, PAD: 15000, SNAP: 500, STEP: 100, EDGE: 3000, CUT_MIN: 300,
	/** the clip with a margin either side: 15 s, or a tenth of a long clip; kept inside the recording */
	pad(s, e) { return Math.max(this.PAD, Math.round((e - s) / 10)); },
	window(s, e, dur) { const p = this.pad(s, e), from = Math.max(0, s - p); let to = e + p; if (dur > 0) to = Math.min(to, dur); return [from, Math.max(to, from + this.MIN)]; },
	/** the editor's view: the same margin, always with the clip in the middle, even past the start or end of the recording */
	centred(s, e) { const p = this.pad(s, e); return [s - p, Math.max(e + p, s - p + this.MIN)]; },
	moveStart(s, e, to) { return Math.max(0, Math.min(e - this.MIN, to)); },
	moveEnd(s, e, to, dur) { let v = Math.max(s + this.MIN, to); return dur > 0 ? Math.min(v, dur) : v; },
	moveBoth(s, e, d, dur) { const len = e - s, max = dur > 0 ? dur - len : Infinity; return Math.max(0, Math.min(max, s + d)); },
	/** env: loudness per 100 ms from envFrom; the quietest point within half a second, if clearly quieter */
	snap(ms, env, envFrom) {
		if (!env || !env.length) return ms;
		const at = Math.floor((ms - envFrom) / this.STEP);
		if (at < 0 || at >= env.length) return ms;
		const reach = this.SNAP / this.STEP;
		let best = at;
		for (let i = Math.max(0, at - reach); i <= Math.min(env.length - 1, at + reach); i++)
			if (env[i] < env[best] || (env[i] === env[best] && Math.abs(i - at) < Math.abs(best - at))) best = i;
		return best !== at && env[best] < env[at] * 0.6 ? Math.round(envFrom + best * this.STEP + this.STEP / 2) : ms;
	},
};

/* ---------- the editors' shared bars ----------
 * The one grammar of Edit audio and Clip Studio, as the app's ui/EditorChrome.kt: edTop, the picture, edTransport,
 * a row of tools (edTools of edKey), then edTabs. They only build elements (styles .ex-*); the screen keeps its state
 * and rebuilds them as it does everything else, and sets what changes while it paints on the returned elements. */

/**
 * A drag that outlives the screen's rebuilds. render() replaces every element, even mid-drag (a message from the PC, the
 * sound ending), so a gesture keeps its state on the editor's own object, not in the elements, and the moves reach the
 * page on screen now: each build calls Drag.on(name, { move, up }) again, a pointerdown calls Drag.start(name, e), and
 * the page's up calls Drag.stop() once the last finger has gone.
 */
const Drag = {
	pages: {}, name: null,
	on(name, fns) { this.pages[name] = fns; },
	start(name, e) { this.name = name; try { e.currentTarget.setPointerCapture(e.pointerId); } catch { /* the element went */ } },
	stop() { this.name = null; },
	route(kind, e) { const p = this.name && this.pages[this.name]; if (p && p[kind]) p[kind](e); },
};
window.addEventListener('pointermove', (e) => Drag.route('move', e));
window.addEventListener('pointerup', (e) => Drag.route('up', e));
window.addEventListener('pointercancel', (e) => Drag.route('up', e));
/** A light tick when a drag snaps to something (the phone's haptics; nothing where there's no vibration) */
function snapTick() { try { if (navigator.vibrate) navigator.vibrate(5); } catch { /* not allowed */ } }

/** A round 44 px icon button that has a name: edIcon('undo', 'Undo', fn, { off, key, title }) */
function edIcon(name, label, onclick, o = {}) {
	return h('button.ex-icon', { type: 'button', 'aria-label': label, title: o.title, 'data-key': o.key || label, disabled: !!o.off, onclick }, icon(name, o.size || 22));
}
/** What a ⋮ key [more] does: a little menu of [label, fn, negative] under [bar], closed again by a second tap, a tap elsewhere or Escape. */
function popMenu(more, bar, items) {
	const away = (e) => { if (pop && !pop.contains(e.target) && !more.contains(e.target)) shut(); };
	let pop = null;
	const shut = () => { if (!pop) return; pop.remove(); pop = null; more.setAttribute('aria-expanded', 'false'); document.removeEventListener('pointerdown', away, true); };
	return () => {
		if (pop) return shut();
		pop = h('div.ex-menu', { role: 'menu', 'aria-label': 'More' }, items.filter(Boolean).map(([label, fn, negative]) =>
			h('button.ex-menu-item' + (negative ? '.negative' : ''), { type: 'button', role: 'menuitem', onclick: () => { shut(); fn(); } }, label)));
		pop.addEventListener('keydown', (e) => { if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); shut(); more.focus(); } });
		bar.append(pop); more.setAttribute('aria-expanded', 'true');
		document.addEventListener('pointerdown', away, true);
		const first = pop.querySelector('button'); if (first) first.focus();
	};
}
/**
 * The top bar, 56 px: Close, [small] over [title] (one line), the ⋮ [menu] if there is one, and one filled [action] button.
 * [menu] is a list of [label, fn, negative?] (a small popup opens under the bar) or a function called with the ⋮ button.
 * Find the action button again with `.querySelector('.ex-action')` to enable or rename it as the screen paints.
 */
function edTop({ small, title, onclose, action, actionOff, onaction, menu, titleId, closeName }) {
	const more = menu ? h('button.ex-icon', { type: 'button', 'aria-label': 'More', 'aria-haspopup': 'menu', 'aria-expanded': 'false', 'data-key': 'ex-more' }, icon('moreV', 22)) : null;
	const bar = h('div.ex-top', edIcon('close', closeName || 'Close', onclose, { size: 24, key: 'ex-close' }),
		h('div.ex-head', small ? h('div.ex-small', small) : null, h('h2.ex-title', { id: titleId, tabindex: '-1', autofocus: true }, title)),
		more, action ? h('button.btn.primary.ex-action', { type: 'button', 'data-key': 'ex-action', disabled: !!actionOff, onclick: onaction }, action) : null);
	if (more) more.onclick = typeof menu === 'function' ? () => menu(more) : popMenu(more, bar, menu);
	return bar;
}
/**
 * The transport, 52 px: [left] (the time, as nodes), the round Play exactly in the middle of the width with the
 * optional [near] = [leftNode, rightNode] beside it (Back 5 s, On 5 s), and [right] (a list of nodes: Undo, Redo, …).
 * Play is `.ex-play`, named "Play" or "Pause" by [playing], or [playName]; [off] disables it.
 */
function edTransport({ left, playing, off, onplay, near, right, playName }) {
	const [nl, nr] = near || [];
	return h('div.ex-transport', h('div.ex-tl', left), h('div.ex-tm', nl, h('button.ex-play', { type: 'button', 'data-key': 'ex-play', 'aria-label': playName || (playing ? 'Pause' : 'Play'), disabled: !!off, onclick: onplay }, icon(playing ? 'pause' : 'play', 26)), nr),
		h('div.ex-tr', right));
}
/** A row of tool keys, 64 px, scrolling sideways. [list] holds edKey()s (nulls are skipped); { fit: true } makes them share the width (no scrolling), { label } names the row. */
function edTools(list, o = {}) {
	return h('div.ex-tools' + (o.fit ? '.fit' : ''), { role: 'toolbar', 'aria-label': o.label || 'Tools' }, list.filter(Boolean));
}
/**
 * One tool: an icon over a label, at least 64 × 56 (the label wraps to two lines, then ellipsizes). o = { main (tinted: the
 * tab's main add key), on (chosen; a real true/false also sets aria-pressed), negative (Delete), off, busy, name (accessible
 * name when it should say more than the label), key (data-key, for focus; default the label), hint (title), big (a short word or number in place of the icon, e.g. "−1" over the label "second") }.
 */
function edKey(label, iconName, onclick, o = {}) {
	return h('button.ex-key' + (o.main ? '.main' : '') + (o.on ? '.on' : '') + (o.negative ? '.negative' : '') + (o.busy ? '.busy' : ''),
		{ type: 'button', 'data-key': o.key || label, 'aria-label': o.name || label, title: o.hint, 'aria-pressed': typeof o.on === 'boolean' ? String(o.on) : false, 'aria-busy': o.busy ? 'true' : false, disabled: !!(o.off || o.busy), onclick },
		o.big ? h('b.ex-key-big', o.big) : icon(iconName, 22), h('span.ex-key-l', label));
}
/** A small pill in a tool row (for "0:12 at 35:10"): edChip(label, onclick, { on, name, key }) */
function edChip(label, onclick, o = {}) {
	return h('button.ex-chip' + (o.on ? '.on' : ''), { type: 'button', 'data-key': o.key || label, 'aria-label': o.name || label, 'aria-pressed': typeof o.on === 'boolean' ? String(o.on) : false, onclick }, label);
}
/**
 * The tabs, 60 px: [list] is [id, label, iconName, sub?] ([sub]: a second small line, found again with `[data-sub="id"]`),
 * [on] the chosen id, [set] called with the id tapped. The icon sits in a 56 × 28 pill when on. Each tab's id is "ex-tab-" + id.
 */
function edTabs(list, on, set) {
	return h('div.ex-tabs' + (list.length > 5 ? '.many' : ''), { role: 'tablist', 'aria-label': 'Sections' }, list.map(([id, label, ic, sub]) =>
		h('button.ex-tab' + (id === on ? '.on' : ''), { type: 'button', role: 'tab', id: 'ex-tab-' + id, 'aria-selected': String(id === on), 'data-key': 'ex-tab-' + id, onclick: () => set(id) },
			h('span.ex-pill', icon(ic, 22)), h('span.ex-tab-l', label), sub ? h('span.ex-tab-s', { 'data-sub': id }, sub) : null)));
}

/** A clip's new start, end and cut-outs, kept: Edit audio's Save, Tighten and its Undo. */
function saveCut(r, c, start, end, skips) {
	player.stop();
	c.startMs = start; c.endMs = end;
	if (skips && skips.length) c.skips = skips; else delete c.skips;
	r.clips.sort((a, b) => a.startMs - b.startMs); saveRecordings();
}
/** Save or Cancel in Edit audio: back to the clip's page it was opened from. */
function backToClip() {
	if (view.editBack) { view.sheet = { clip: view.editBack }; view.sheetMode = 'clip'; view.editBack = null; }
	/* opened from Clip Studio: back to it, the project kept (and carried over to the clip's sound as it is now) */
	const back = view.editStudio;
	view.editStudio = null;
	if (back) setTimeout(() => {
		const r = recordings.find((x) => back.key.startsWith(x.file + ':')), c = r && r.clips.find((x) => clipKey(r, x) === back.key);
		if (!c) return;
		/* the list, and over it the project that was left */
		openProjects(r, c);
		const o = { key: back.project, draft: back.draft, isNew: !!back.draft, name: back.draft && back.draft.name };
		if (back.job) openVideoStudio(r, c, back.job, back.file, o); else openStudio(r, c, null, o);
	}, 0);
}
/**
 * The moment of clip [c] that its video is showing, in the entry's own time; null when its video isn't the one open. The video
 * begins a little before its clip (the job's margin) and leaves out the cut-outs it was made with: the job's own parts, also
 * when the clip has been changed since. A job that doesn't say is taken as the clip as it stands. Played to the end: the start.
 */
function videoMoment(r, c) {
	const w = watching;
	if (!w || w.key !== clipKey(r, c)) return null;
	const v = w.v, j = w.j, ms = v.currentTime * 1000;
	if (v.ended || (v.paused && ms >= v.duration * 1000 - 50)) return c.startMs;
	if (!Number.isFinite(j.from) || !Number.isFinite(j.to)) return keptToTime(c, ms);
	/* in the recording the video was cut from, then back to the entry's time */
	const extra = (j.margin || 0) * 1000, at = keptToTime({ startMs: Math.max(0, j.from - extra), endMs: j.to + extra, skips: j.skips }, ms);
	const full = withOpen(r), span = obsSpans(full).find((x) => x.file === w.file && at >= fileStart(x) && at < fileStart(x) + x.toMs - x.fromMs);
	if (span) return span.fromMs + at - fileStart(span);
	const start = startInFile(full, c, w.file);
	return Number.isFinite(start) ? c.startMs + at - start : keptToTime(c, ms);
}
/** Opens a clip in the full-screen editor. Whatever was playing stops, and so does listening. [seen]: [videoMoment], asked
 * before the video was closed. */
function openEditor(r, c, seen = videoMoment(r, c)) {
	/* this clip playing already: the editor takes it over from the same moment; played to the end, from its start */
	const mine = player.key === clipKey(r, c), at = mine ? (player.ended ? c.startMs : player.posMs()) : seen === null ? c.startMs : seen, playing = mine && !player.paused;
	if (player.key && player.key !== 'trim') player.stop();
	/* the editor plays the clip, so listening stops; back on Monitor it comes on again */
	if (state.listening) { audio.stop(); view.resumeListen = true; }
	const fit = EditView.fit(c.startMs, c.endMs);
	view.edit = { key: clipKey(r, c), start: c.startMs, end: c.endMs, skips: cleanSkips(c), mode: { k: 'clip' }, past: [], future: [], from: fit[0], to: fit[1], aim: fit, back: null,
		head: Math.round(Math.max(c.startMs, Math.min(c.endMs, at))), playNow: playing, hearing: null, ask: false };
	render();
}

/**
 * The clip editor ("Edit audio"), a page of its own, as the app's ui/ClipEditor.kt. From the top: the bar (Close, Save);
 * the clip's length with Reset, Undo and Redo; the sound with "Whole clip" / "Whole recording" over it; the whole recording
 * in a thin strip with the zoom keys; and one panel whose height never changes.
 *
 * - The view stays still and the playhead moves over it. It opens on the whole clip, both ends showing. Pinch, the wheel
 *   (Shift and the wheel moves), the strip and the zoom keys choose what is shown.
 * - Playing keeps the playhead in sight: a press that plays brings it into view at once, the page turns as it nears the
 *   right side, and a view scrolled away comes back once it is let go. "Center playhead" puts it in the middle.
 * - Times: over the two ends and under the playhead, counted from the start of the OBS recording that holds the clip (or
 *   from the session's start where OBS wasn't recording), as Clip Cutter and the PC's files count.
 * - Ends: a thin line on each, with a small grip. A finger or pen holds it until it is picked up (a short buzz), then drags
 *   it; a mouse drags at once. At a side of the screen the view scrolls on. It settles in the nearest pause, buzzes and plays
 *   3 s there, and the view glides close to fine-tune: nudges, "Hear the start" or "Hear the end", Done. A tap on a grip does
 *   the same without moving it. "Start here" and "End here" move an end to the playhead.
 * - Cut out: "Cut out" takes a part out at the playhead at once, a red block with two such lines of its own; tap one later to
 *   move its sides, hear the join or put it back. Cut-outs that meet become one.
 * - Keys, with the sound focused: arrows 1 s (Shift 5 s), Space plays, Home to the start, End to 3 s before the end.
 *   Ctrl+Z undoes. Escape leaves fine-tuning, then closes.
 *
 * - Save as copy: under the three keys. Saves what is on screen as a new clip, leaves this one as it was and goes back to
 *   it, so one long clip gives several short ones.
 *
 * Nothing changes until Save. Close or Escape with changes asks first.
 */
/** A length or a time, only as long as it needs to be: "0:42", "12:09", "1:04:32". */
function hms(ms) {
	const x = Math.max(0, Math.floor(ms / 1000)), hh = Math.floor(x / 3600), m = Math.floor(x / 60) % 60, s = x % 60;
	const two = (n) => String(n).padStart(2, '0');
	return hh > 0 ? hh + ':' + two(m) + ':' + two(s) : m + ':' + two(s);
}
/** A short length as people say it: "0.4 s", "12 s", then "1:05". */
const secs = (ms) => (ms < 9950 ? (ms / 1000).toFixed(1) + ' s' : ms < 59500 ? Math.floor((ms + 500) / 1000) + ' s' : hms(ms + 500));
/** "32:30.4": a moment to the tenth, as a chosen end shows it. */
const hmsTenth = (ms) => hms(ms) + '.' + (Math.floor(Math.max(0, ms) / 100) % 10);

/* The editor's arithmetic, the same as the app's ui/EditView.kt. A view is [first, last]: the stretch of the recording on screen, in ms. */
const EditView = {
	MIN_SPAN: 4000, FINE_SPAN: 20000, MARGIN: 0.09,
	of: (from, span) => [from, from + span],
	/** the clip with a small margin each side: where the editor opens, and "Whole clip" */
	fit(start, end) { const s = Math.max(this.MIN_SPAN, Math.floor((end - start) / (1 - 2 * this.MARGIN))); return this.of(Math.floor((start + end) / 2) - Math.floor(s / 2), s); },
	whole(dur) { return this.fit(0, dur); },
	/** kept by the recording: no more than the margin past either end of it. A view that is further past an end already
	 * ([cur], after "Center playhead") may stay that far, up to half a view, but goes no further (zooming, the same share of it). */
	clamp(from, span, dur, cur) {
		if (dur <= 0) return this.of(Math.max(from, 0), Math.max(span, this.MIN_SPAN));
		const w = this.whole(dur), s = Math.round(Math.max(this.MIN_SPAN, Math.min(w[1] - w[0], span)));
		const margin = Math.floor(s * this.MARGIN), past = (by) => Math.max(margin, Math.min(Math.round(by * s / Math.max(1, cur[1] - cur[0])), Math.floor(s / 2)));
		const left = cur ? past(-cur[0]) : margin, last = dur + (cur ? past(cur[1] - dur) : margin) - s;
		return this.of(Math.round(last < -left ? dur / 2 - s / 2 : Math.max(-left, Math.min(last, from))), s);
	},
	around(middle, span, dur) { return this.clamp(middle - span / 2, span, dur); },
	/** [factor] times as wide with [anchor] staying where it is on screen; out of sight, it is brought to the middle */
	zoom(v, factor, anchor, dur) {
		const s = Math.floor((v[1] - v[0]) * factor);
		if (anchor < v[0] || anchor > v[1]) return this.around(anchor, s, dur);
		const at = (anchor - v[0]) / Math.max(1, v[1] - v[0]);
		const c = this.clamp(v[0], s, dur, v), wide = c[1] - c[0];
		return this.clamp(anchor - Math.floor(at * wide), wide, dur, v);
	},
	fine(edge, dur) { return this.around(edge, this.FINE_SPAN, dur); },
	cut(k, dur) { return this.around((k[0] + k[1]) / 2, 2 * (k[1] - k[0]), dur); },
	show(v, ms, dur) { return ms >= v[0] && ms <= v[1] ? v : this.around(ms, v[1] - v[0], dur); },
	/** a press that plays: null when [head] is in view, else the view with it 15% from the left */
	reveal(v, head, dur) {
		if (head >= v[0] && head <= v[1]) return null;
		const s = v[1] - v[0];
		return this.clamp(head - Math.floor(s * 15 / 100), s, dur);
	},
	/** while playing: a page on as the playhead nears the right side, or back to it when it is out of sight; null to stay */
	follow(v, head, dur) {
		const s = v[1] - v[0];
		if (head >= v[0] && head <= v[0] + s * 85 / 100) return null;
		const to = this.clamp(head - Math.floor(s * 15 / 100), s, dur);
		/* still in sight, never a page backwards (near the end, or past it after "Center playhead") */
		if (head >= v[0] && head <= v[1] && to[0] <= v[0]) return null;
		return to[0] === v[0] && to[1] === v[1] ? null : to;
	},
	/** "Center playhead": the same zoom with [head] exactly in the middle, past an end of the recording if need be */
	centre(v, head) { const s = v[1] - v[0]; return this.of(Math.round(head - s / 2), s); },
	/** how far the view scrolls in [dt] ms with a dragging finger at [x]: up to the view's width in a second and a half */
	edgeShift(x, width, zone, span, dt) {
		const deep = x < zone ? -(zone - x) / zone : x > width - zone ? (x - (width - zone)) / zone : 0;
		return Math.trunc(Math.max(-1, Math.min(1, deep)) * span * dt / 1500);
	},
	/** a new cut-out at the playhead: a tenth of what is shown but 1 to 20 s, kept inside the clip; null outside it */
	newCut(head, span, start, end) {
		if (head < start || head >= end) return null;
		const length = Math.max(1000, Math.min(20000, Math.floor(span / 10))), to = Math.min(end, head + length);
		return [Math.max(start, to - length), to];
	},
	/** [skips] with one side of the cut-out shown as [shown] moved to [to], and how it then shows */
	moveCut(skips, shown, fromSide, to, start, end) {
		const moved = fromSide ? Math.max(start, Math.min(Math.max(start, shown[1] - Trim.CUT_MIN), to)) : Math.max(Math.min(end, shown[0] + Trim.CUT_MIN), Math.min(end, to));
		if (moved === (fromSide ? shown[0] : shown[1])) return [skips, shown];
		const mine = skips.filter((k) => k[0] < shown[1] && k[1] > shown[0]), others = skips.filter((k) => !mine.includes(k));
		const from = fromSide ? moved : Math.min(shown[0], ...mine.map((k) => k[0]));
		const until = !fromSide ? moved : Math.max(shown[1], ...mine.map((k) => k[1]));
		return [others.concat([[from, until]]), [Math.max(from, start), Math.min(until, end)]];
	},
	/** the left sides of the two ends' labels over handles at [a] and [b] (null: off screen): inside the screen and [gap] apart */
	labelPlaces(a, aw, b, bw, width, gap) {
		const inside = (x, w) => Math.max(0, Math.min(Math.max(0, width - w), x));
		let left = a == null ? null : inside(a - aw / 2, aw), right = b == null ? null : inside(b - bw / 2, bw);
		if (left != null && right != null && right - (left + aw) < gap) {
			const middle = (left + aw + right) / 2;
			left = inside(middle - gap / 2 - aw, aw);
			right = inside(left + aw + gap, bw);
			left = inside(right - gap - aw, aw);
		}
		return [left, right];
	},
	/** the middle of a label on the stretch from [a] to [b]: of the part that shows, null when it doesn't fit */
	labelMiddle(a, b, width, label) { const from = Math.max(a, 0), to = Math.min(b, width); return to - from >= label ? (from + to) / 2 : null; },
};

const NOTHING_LEFT = 'That would leave almost nothing of the clip.';
const COPY_FIRST = 'Move the start or the end first, then save that part as a copy.';
/** the second of two quick taps on "Save as copy" does nothing */
const COPY_QUICK_MS = 700;
/** the longest name a clip can be given */
const NAME_MAX = 80;
/** The name offered for a copy of [c]: its own with "copy", and a number where that is taken (the app's ClipCopy). */
function copyName(c) {
	const own = (clipLabel(c).trim() || (c.number > 0 ? 'Clip ' + c.number : 'Clip')).replace(/\s+/g, ' ');
	const base = own.replace(/ copy( \d{1,6})?$/, '').slice(0, NAME_MAX - ' copy 999999'.length).trim();
	const taken = new Set(recordings.flatMap((r) => r.clips.map(ownName)));
	for (let i = 1; ; i++) { const name = base + (i === 1 ? ' copy' : ' copy ' + i); if (!taken.has(name)) return name; }
}
/** The number a copy of [c] gets: counted by name as new clips are (a clip from before names, within its own recording),
 * past the one a running clip, or one just cancelled that Undo can bring back, will take. */
function copyNumber(r, c) {
	const name = c.name || '';
	const same = (name ? recordings.flatMap((x) => x.clips) : r.clips).filter((x) => (x.name || '') === name);
	let n = Math.max(same.length, ...same.map((x) => x.number || 0)) + 1;
	const held = (state.clipStart !== null && state.clipName) || state.cancelledName;
	if (held && held.name === name) n = Math.max(n, held.number + 1);
	return n;
}
/** A new clip in [r] made from these ends and cut-outs of [c], which isn't touched. It takes c's note and tags; the rest is
 * a new clip's. Its sound is the recording's, as c's is, so nothing of it is copied. */
function copyOfClip(r, c, start, end, skips, title = '') {
	const copy = { id: newId(), startMs: start, endMs: end, note: c.note || '', createdAt: Date.now(), name: c.name || '', number: copyNumber(r, c), pc: state.pc || '' };
	if (c.tags) copy.tags = c.tags.slice();
	if (title.trim()) copy.title = title.trim().slice(0, NAME_MAX);
	if (skips.length) copy.skips = skips.map((k) => k.slice());
	return copy;
}
const GLIDE_MS = 250;

/** "Name the copy": filled in with the name offered, [t.naming]; Save and Enter take it, an empty one can't be saved. */
function nameCopyBox(t, save, cancel) {
	const field = h('input.se-field.copy-name', { type: 'text', value: t.naming, maxlength: NAME_MAX, 'aria-label': 'Name of the copy', autocomplete: 'off', autocapitalize: 'sentences' });
	const go = () => { const name = field.value.trim(); if (name) save(name); };
	const box_ = box({ cls: '.confirm.name-copy', id: 'name-copy-title', title: 'Name the copy', onClose: cancel, body: field,
		main: { label: t.naming.trim() ? 'Save' : 'Type a name', off: !t.naming.trim(), key: 'name-save', run: go },
		second: { label: 'Cancel', key: 'name-cancel', run: cancel } });
	field.addEventListener('input', () => {
		t.naming = field.value;
		const main = box_.querySelector('.box-main');
		main.disabled = !field.value.trim(); main.textContent = field.value.trim() ? 'Save' : 'Type a name';
	});
	for (const ev of ['input', 'keyup', 'pointerup', 'select']) field.addEventListener(ev, () => { t.sel = [field.selectionStart, field.selectionEnd]; });
	/* the editor's keys are not the field's */
	field.addEventListener('keydown', (e) => {
		if (e.key === 'Enter' && !e.isComposing) { e.preventDefault(); e.stopPropagation(); go(); } else if (e.key !== 'Tab' && e.key !== 'Escape') e.stopPropagation();
	});
	return box_;
}

function editorPage() {
	const t = view.edit;
	const r = recordings.find((x) => t.key.startsWith(x.file + ':'));
	const c = r && r.clips.find((x) => clipKey(r, x) === t.key);
	if (!c) { view.edit = null; return null; }
	const length = () => (r.live ? (r.session ? heardMs() : nowFileTimeMs()) : r.durationMs || 0);
	const dur = length();
	const trimPlaying = player.key === 'trim', sounding = trimPlaying && !player.paused;
	const ownSkips = () => cleanSkips({ startMs: t.start, endMs: t.end }, t.skips);
	const clipNow = () => ({ startMs: t.start, endMs: t.end, skips: ownSkips() });
	const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
	const shownAs = (part, among = ownSkips()) => among.find((k) => k[0] < part[1] && k[1] > part[0]) || null;
	const pick = () => (t.mode.k === 'cut' ? shownAs(t.mode.part) : null);
	/* a chosen cut-out that is gone (undone, or left behind by an end) leaves the clip as a whole */
	const mode = () => (t.mode.k === 'cut' && !pick() ? { k: 'clip' } : t.mode);
	const changed = () => t.start !== c.startMs || t.end !== c.endMs || !same(ownSkips(), cleanSkips(c));
	const keptNow = () => keptMs({ startMs: t.start, endMs: t.end }, t.skips);
	const off = obsOffset(r, c), lab = (ms) => hms(Math.max(0, ms + off));
	const keptTo = (ms) => (ms <= t.start ? 0 : keptMs({ startMs: t.start, endMs: Math.min(t.end, ms) }, t.skips));
	const beforeEnd = (ms) => keptToTime({ startMs: t.start, endMs: t.end, skips: t.skips }, Math.max(0, keptNow() - ms));
	const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
	const touch = () => t.pointers && Object.keys(t.pointers).length > 0;

	/* ---- the view: still, unless asked to move; t.aim is where it is going */
	const jump = (to) => { cancelAnimationFrame(t.gliding); t.aim = to; [t.from, t.to] = to; repaint(); };
	const glide = (to) => {
		if (same(to, t.aim)) return;
		if (still) return jump(to);
		cancelAnimationFrame(t.gliding);
		t.aim = to;
		const a = t.from, b = t.to, t0 = performance.now();
		const step = () => {
			const p = Math.max(0, Math.min(1, (performance.now() - t0) / GLIDE_MS)), q = p * p * (3 - 2 * p);
			t.from = Math.round(a + (to[0] - a) * q); t.to = Math.round(b + (to[1] - b) * q);
			repaint();
			if (p < 1 && view.edit === t) t.gliding = requestAnimationFrame(step);
		};
		t.gliding = requestAnimationFrame(step);
	};

	const edit = () => ({ start: t.start, end: t.end, skips: t.skips.map((k) => k.slice()) });
	const restore = (e) => { t.start = e.start; t.end = e.end; t.skips = e.skips.map((k) => k.slice()); };
	const noteChange = (was) => {
		if (same(was, edit())) return;
		t.past.push(was); if (t.past.length > 100) t.past.shift();
		t.future = [];
	};
	const stopTrim = () => { t.stopAt = null; if (player.key === 'trim') player.stop(); };
	const restoreEnds = (to, word) => {
		stopTrim(); t.announced = '';
		restore(to);
		feedback.detent();
		toast(word + ' · ' + hms(keptNow()) + ', ' + lab(t.start) + ' → ' + lab(t.end));
		render();
	};
	const undo = () => { if (!t.past.length) return; t.future.push(edit()); restoreEnds(t.past.pop(), 'Undone'); };
	const redo = () => { if (!t.future.length) return; t.past.push(edit()); restoreEnds(t.future.pop(), 'Redone'); };

	/** fine-tuning or a cut-out is over: the view goes back to what it was */
	const leaveMode = () => {
		if (t.mode.k === 'clip') return;
		t.mode = { k: 'clip' }; t.hearing = null;
		if (t.back) glide(t.back);
		t.back = null;
	};
	const done = () => { leaveMode(); render(); };
	const open = (to, look) => { if (mode().k === 'clip') t.back = t.aim; t.mode = to; t.hearing = null; glide(look); };
	const fineTune = (which) => open({ k: 'end', which }, EditView.fine(which === 'start' ? t.start : t.end, length()));
	const openCut = (k, fromSide = true) => { feedback.detent(); open({ k: 'cut', part: k.slice(), fromSide }, EditView.cut(k, length())); };

	/* a press that plays brings the playhead's place into view at once, before the sound is ready */
	const reveal = (ms) => {
		t.head = Math.round(ms);
		const to = EditView.reveal(t.aim, t.head, length());
		if (to) glide(to);
		repaint();
	};
	const resume = () => { reveal(player.ended ? player.fromMs : player.posMs()); player.resume(); };
	const play = (from, to, at) => {
		t.stopAt = null;
		reveal(at);
		return player.play('trim', r.file, from, to, at, ownSkips());
	};
	/** the first or the last 3 s of what the clip keeps, as it will sound (cut-outs left out) */
	const hear = (edge) => {
		t.hearing = edge;
		if (edge === 'start') play(t.start, Math.min(t.end, Math.max(t.start + 100, keptToTime(clipNow(), Trim.EDGE) + 1)), t.start);
		else { const a = beforeEnd(Trim.EDGE); play(a, t.end, a); }
	};
	/** 3 s either side of the cut-out, across the join */
	const hearJoin = (k) => {
		const from = Math.max(t.start, k[0] - Trim.EDGE);
		t.head = from; t.hearing = 'join';
		play(from, Math.min(t.end, k[1] + Trim.EDGE), from);
	};
	/** from inside the clip it stops at the clip's end; from there, Play starts the clip again; from outside it plays on */
	const playFromHead = () => {
		const d = length(), pad = Trim.window(t.start, t.end, d);
		const from = Math.max(0, Math.min(pad[0], t.aim[0]));
		let far = Math.max(pad[1], t.aim[1]); if (d > 0) far = Math.min(far, d);
		if (Math.abs(t.head - t.end) <= 50 || t.head < from || t.head > far) t.head = t.start;
		const inside = t.head >= t.start && t.head < t.end;
		t.hearing = null;
		play(from, inside ? t.end : far, t.head).then(() => { if (player.key === 'trim' && inside) t.stopAt = t.end; });
	};
	const playPause = () => { if (sounding) player.pause(); else if (trimPlaying && !t.hearing) resume(); else playFromHead(); };
	/** the playhead to [ms], brought into view; playing, it plays on from there */
	const place = (ms) => {
		const d = length();
		t.head = Math.round(Math.max(0, d > 0 ? Math.min(d, ms) : ms));
		glide(EditView.show(t.aim, t.head, d));
		if (sounding) playFromHead(); else if (trimPlaying) stopTrim();
		render();
	};

	const enough = (s, e, k = t.skips) => keptMs({ startMs: s, endMs: e }, k) >= Trim.MIN;
	const moveEnd = (which, to) => {
		const s = which === 'start' ? Math.round(Trim.moveStart(t.start, t.end, to)) : t.start;
		const e = which === 'end' ? Math.round(Trim.moveEnd(t.start, t.end, to, length())) : t.end;
		if (!enough(s, e)) return false;
		t.start = s; t.end = e;
		return true;
	};
	const endHere = (which) => {
		const problem = which === 'start' && t.head > t.end - Trim.MIN ? 'The playhead is after the end. Move it before the end first.'
			: which === 'end' && t.head < t.start + Trim.MIN ? 'The playhead is before the start. Move it after the start first.'
				: !enough(which === 'start' ? t.head : t.start, which === 'end' ? t.head : t.end) ? NOTHING_LEFT : null;
		if (problem) return toast(problem);
		const b = edit();
		moveEnd(which, t.head);
		noteChange(b);
		feedback.detent();
		render();
	};
	const cutOut = () => {
		const part = EditView.newCut(Math.round(t.head), t.aim[1] - t.aim[0], t.start, t.end);
		if (!part) return toast('The playhead is outside the clip. Move it into the clip first.');
		if (!enough(t.start, t.end, t.skips.concat([part]))) return toast(NOTHING_LEFT);
		const b = edit();
		t.skips.push(part);
		noteChange(b);
		/* the panel and the length say it on screen; a message still up is out of date */
		clearMessage();
		t.announced = 'Cut out ' + secs(part[1] - part[0]) + ' · the clip is now ' + hms(keptNow());
		const shown = shownAs(part);
		if (shown) openCut(shown);
		render();
	};
	const moveCut = (from, part, fromSide, to) => {
		const [next, shown] = EditView.moveCut(from, part, fromSide, Math.round(to), t.start, t.end);
		if (!enough(t.start, t.end, next)) return false;
		t.skips = next.map((k) => k.slice());
		t.mode = { k: 'cut', part: shown.slice(), fromSide };
		return true;
	};
	const putBack = (k) => {
		const b = edit();
		t.skips = t.skips.filter((x) => x[1] <= k[0] || x[0] >= k[1]);
		noteChange(b);
		feedback.detent(); toast('Put back · the clip is now ' + hms(keptNow()));
		done();
	};
	const snapped = (ms) => { const from = Math.max(0, ms - 1000); return Math.round(Trim.snap(ms, Wave.env(r.file, from, ms + 1000), from)); };

	/* ---- the page */
	const dlg = h('dialog.editor.ea', { 'aria-labelledby': 'editor-title' });
	const leave = () => { stopTrim(); view.edit = null; backToClip(); dlg.close(); render(); };
	const askOrLeave = () => { if (changed()) { t.ask = true; render(); } else leave(); };
	const doSave = () => {
		if (t.saved) return; // Save acts once, however often it is tapped on the way out
		t.saved = true;
		const k = ownSkips(), kept = keptNow();
		saveCut(r, c, t.start, t.end, k);
		view.edit = null; backToClip(); toast('Clip saved · ' + hms(kept)); render();
	};
	/* Save as copy: what is on screen becomes a new clip, and this one is shown as it was, ready for the next part */
	const saveCopy = () => {
		if (t.saved || performance.now() - (t.copiedAt || -1e9) < COPY_QUICK_MS) return;
		if (!changed()) return toast(COPY_FIRST);
		stopTrim();
		t.naming = copyName(c);
		t.named = false; t.sel = null;
		render();
	};
	const makeCopy = (title) => {
		t.copiedAt = performance.now();
		const copy = copyOfClip(r, c, t.start, t.end, ownSkips(), title);
		stopTrim();
		r.clips.push(copy); r.clips.sort((a, b) => a.startMs - b.startMs); saveRecordings();
		const b = edit();
		restore({ start: c.startMs, end: c.endMs, skips: cleanSkips(c) }); noteChange(b);
		t.mode = { k: 'clip' }; t.back = null; t.hearing = null; t.announced = '';
		glide(EditView.fit(c.startMs, c.endMs));
		feedback.detent();
		render();
		toast('Saved as ' + (copy.title || 'Clip ' + copy.number) + ' · ' + hms(keptMs(copy)));
	};
	const top = edTop({ small: 'Edit audio', title: clipName(c, r), titleId: 'editor-title', closeName: 'Close the editor', onclose: askOrLeave, action: 'Save', actionOff: !changed(), onaction: doSave });
	const save = top.querySelector('.ex-action');

	const key = (name, label, glyph, onclick, o = {}) => h('button.' + name, { type: 'button', 'data-key': o.key || label, 'aria-label': o.name || label, disabled: !!o.off, onclick }, glyph ? icon(glyph, o.size || 24) : null, o.text === false ? null : h('span', label));
	const round = (label, glyph, onclick, o = {}) => h('button.ex-icon' + (o.cls || ''), { type: 'button', 'data-key': o.key || label, 'aria-label': label, title: o.title, disabled: !!o.off, onclick }, icon(glyph, o.size || 24));

	/* the clip's length, with Reset, Undo and Redo */
	const lenNum = h('b.ea-len'), lenWords = h('span.ea-was');
	const lenBox = h('div.ea-lenbox', { role: 'group' }, lenNum, lenWords);
	const doReset = () => { stopTrim(); const b = edit(); restore({ start: c.startMs, end: c.endMs, skips: cleanSkips(c) }); noteChange(b); feedback.detent(); render(); };
	const reset = h('button.btn.text.ea-reset', { type: 'button', 'data-key': 'reset', 'aria-label': 'Reset: put the clip back as it was', hidden: !changed(), onclick: doReset }, 'Reset');
	const undoBtn = round('Undo', 'undo', undo, { key: 'undo', title: 'Undo (Ctrl+Z)', off: !t.past.length }), redoBtn = round('Redo', 'redo', redo, { key: 'redo', title: 'Redo (Ctrl+Shift+Z)', off: !t.future.length });
	const lenLine = h('div.ea-top', lenBox, reset, undoBtn, redoBtn);

	/* over the sound: one small key to the other view worth a jump; a message lies over its row */
	const chip = h('button.ea-chip', { type: 'button', 'data-key': 'ea-chip', onclick: () => {
		const fit = EditView.fit(t.start, t.end), atClip = Math.abs(t.aim[0] - fit[0]) < 100 && Math.abs(t.aim[1] - fit[1]) < 100;
		t.mode = { k: 'clip' }; t.back = null; t.hearing = null;
		glide(atClip ? EditView.whole(length()) : fit);
		render();
	} }, h('span'));
	/* beside it, always: the playhead to the middle of what is shown, same zoom. The clip and what is chosen stay. */
	const centre = h('button.ea-chip.ea-centre', { type: 'button', 'data-key': 'ea-centre', title: 'Move the view so the playhead is in the middle', onclick: () => {
		if (sounding) t.head = Math.round(player.posMs());
		glide(EditView.centre(t.aim, t.head));
		render();
	} }, h('span', 'Center playhead'));
	const msg = h('div.ea-msg', { role: 'status', hidden: true });
	const said = h('div.sr', { role: 'status' }, t.announced || '');

	/* the sound */
	const wave = h('canvas.ex-canvas', { 'aria-hidden': 'true' }), headCanvas = h('canvas.ex-canvas', { 'aria-hidden': 'true' });
	/* the ends and cut-outs as keyboards and screen readers meet them (they take no touches: the sound handles those) */
	const nudgeEnd = (which, by) => { const b = edit(); if (moveEnd(which, (which === 'start' ? t.start : t.end) + by)) noteChange(b); else toast(NOTHING_LEFT); render(); };
	const spot = (which) => h('div.ea-spot', { role: 'slider', tabindex: '0', 'data-key': 'ea-' + which, 'aria-label': 'The ' + which + ' of the clip', 'aria-valuemin': '0',
		onkeydown: (e) => {
			const d = { ArrowLeft: -1000, ArrowDown: -1000, ArrowRight: 1000, ArrowUp: 1000 }[e.key];
			if (d) { e.preventDefault(); e.stopPropagation(); nudgeEnd(which, d); } else if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); e.stopPropagation(); fineTune(which); render(); }
		}, onclick: (e) => { if (e.detail === 0) { fineTune(which); render(); } } });
	const startSpot = spot('start'), endSpot = spot('end');
	const cutSpots = ownSkips().map((k, i) => h('button.ea-spot', { type: 'button', 'data-key': 'ea-cut-' + i, 'aria-label': 'Cut out ' + secs(k[1] - k[0]) + ' at ' + lab(k[0]),
		onclick: () => { openCut(k); render(); } }));
	const sound = h('div.ex-sound.ea-sound', { tabindex: '0', role: 'group', 'data-key': 'ex-sound' }, wave, headCanvas, startSpot, endSpot, cutSpots);

	/* the whole recording in a thin strip, with the zoom keys */
	const widest = () => EditView.whole(length());
	const zoom = (factor) => {
		const m = mode(), k = pick();
		const anchor = m.k === 'end' ? (m.which === 'start' ? t.start : t.end) : m.k === 'cut' ? k[0] : t.head;
		glide(EditView.zoom(t.aim, factor, anchor, length()));
		render();
	};
	const zoomOut = round('Zoom out', 'zoomOut', () => zoom(2)), zoomIn = round('Zoom in', 'zoomIn', () => zoom(0.5));
	const overCanvas = h('canvas.ex-canvas', { 'aria-hidden': 'true' });
	const over = h('div.ex-over', { role: 'group', tabindex: '0', 'data-key': 'ex-over' }, overCanvas);
	const strip = h('div.ea-strip', zoomOut, over, zoomIn);

	/* ---- the panel: three faces, one height */
	const half = (which) => (which === 'start' ? t.start : t.end);
	const bigKey = (label, glyph, cls, can, run) => h('button.ea-big' + cls + (can ? '' : '.cant'), { type: 'button', 'data-key': label, 'aria-description': can ? null : 'Not possible here', onclick: run }, icon(glyph, 26), h('span', label));
	const can = () => ({ start: t.head <= t.end - Trim.MIN, cut: t.head >= t.start && t.head < t.end, end: t.head >= t.start + Trim.MIN });
	const clipFace = () => [
		h('div.ea-transport', round('Back 5 seconds', 'back5', () => place(t.head - 5000), { key: 'back5', size: 34 }),
			h('button.ea-play', { type: 'button', 'data-key': 'ex-play', 'aria-label': sounding ? 'Pause' : 'Play', onclick: playPause }, icon(sounding ? 'pause' : 'play', 36)),
			round('On 5 seconds', 'fwd5', () => place(t.head + 5000), { key: 'fwd5', size: 34 })),
		h('div.ea-bigs', bigKey('Start here', 'startHere', '', can().start, () => endHere('start')), bigKey('Cut out', 'cut', '.red', can().cut, cutOut), bigKey('End here', 'endHere', '', can().end, () => endHere('end'))),
		/* tonal: Save stays the page's bright key. Off like the others until something is changed, and a tap says why */
		h('div.ea-row', h('button.ea-wide.ea-copy' + (changed() ? '' : '.cant'), { type: 'button', 'data-key': 'save-copy', 'aria-description': changed() ? null : 'Not possible here', onclick: saveCopy }, icon('copy', 22), h('span', 'Save as copy')))];
	const panelHead = (cls, words) => h('div.ea-head', h('span.ea-dot' + cls), h('b', { 'aria-live': 'polite' }, words), h('button.ea-done', { type: 'button', 'data-key': 'done', onclick: done }, 'Done'));
	const nudges = (what, run) => h('div.ea-nudges', [[-1000, '−1', 'second', '1 second earlier'], [-100, '−0.1', 'tenth', 'a tenth of a second earlier'],
		[100, '+0.1', 'tenth', 'a tenth of a second later'], [1000, '+1', 'second', '1 second later']].map(([by, fig, unit, name]) =>
		h('button.ea-nudge', { type: 'button', 'data-key': 'nudge' + by, 'aria-label': 'Move the ' + what + ' ' + name, onclick: () => run(by) }, h('b', fig), h('small', unit))));
	const wide = (label, glyph, cls, run) => h('button.ea-wide' + cls, { type: 'button', 'data-key': label.startsWith('Hear') || label === 'Stop' ? 'hear' : label, onclick: run }, icon(glyph, 22), h('span', label));
	const stop = () => { stopTrim(); render(); };
	const endFace = (which) => {
		const playing = sounding && t.hearing === which;
		return [panelHead('', (which === 'start' ? 'Start ' : 'End ') + hmsTenth(half(which) + off)),
			nudges(which, (by) => {
				const b = edit();
				if (moveEnd(which, half(which) + by)) noteChange(b); else toast(NOTHING_LEFT);
				glide(EditView.show(t.aim, half(which), length()));
				hear(which); render();
			}),
			h('div.ea-row', wide(playing ? 'Stop' : 'Hear the ' + which, playing ? 'stop' : 'play', '.blue', () => (playing ? stop() : hear(which)))),
			/* the playhead to this end, without playing (also the Home and End keys) */
			h('button.ea-jump', { type: 'button', 'data-key': 'jump', onclick: () => place(which === 'start' ? t.start : beforeEnd(Trim.EDGE)) },
				which === 'start' ? 'Playhead to the start of the clip' : 'Playhead to 3 seconds before the end')];
	};
	const cutFace = (part, fromSide) => {
		const playing = sounding && t.hearing === 'join';
		return [panelHead('.red', 'Cut out ' + secs(part[1] - part[0])),
			h('div.ea-sides', { role: 'radiogroup', 'aria-label': 'Which side to move' }, [[true, 'Move its start'], [false, 'Move its end']].map(([side, label]) =>
				h('button' + (side === fromSide ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(side === fromSide), 'data-key': 'side-' + side, onclick: () => { const k = pick(); if (k) t.mode = { k: 'cut', part: k.slice(), fromSide: side }; render(); } }, label))),
			nudges(fromSide ? 'start of the cut-out' : 'end of the cut-out', (by) => {
				const k = pick(); if (!k) return;
				const b = edit();
				if (!moveCut(t.skips, k, fromSide, (fromSide ? k[0] : k[1]) + by)) return toast(NOTHING_LEFT);
				noteChange(b);
				const n = shownAs(t.mode.part);
				if (n) { t.mode = { k: 'cut', part: n.slice(), fromSide }; glide(EditView.show(t.aim, fromSide ? n[0] : n[1], length())); hearJoin(n); }
				render();
			}),
			h('div.ea-row', wide(playing ? 'Stop' : 'Hear the join', playing ? 'stop' : 'play', '.red', () => { if (playing) return stop(); const k = pick(); if (k) hearJoin(k); }),
				wide('Put back', 'undo', '', () => { const k = pick(); if (k) putBack(k); }))];
	};
	const panel = h('div.ea-panel');
	const fillPanel = () => {
		const m = mode(), k = pick();
		/* all three are laid in the same place, so the panel is always as tall as the tallest; the others are not seen, touched or read */
		const faces = [['clip', clipFace], ['end', () => endFace(m.k === 'end' ? m.which : 'start')], ['cut', () => cutFace(k || [0, 0], m.k === 'cut' ? m.fromSide : true)]];
		panel.replaceChildren(...faces.map(([id, make]) => h('div.ea-face' + (id === m.k ? '.on' : ''), { 'data-face': id, inert: id !== m.k, 'aria-hidden': id !== m.k ? 'true' : null }, make())));
	};

	/* ---- drawing */
	const labelH = () => Math.max(36, 14 * textScale() * 1.45 + 16);
	const REACH = 11; // how far beside its line a grip still counts as in sight, and as more than a cut-out beside it
	const font = (px, weight) => weight + ' ' + px * textScale() + 'px ' + getComputedStyle(document.body).fontFamily;
	const pill = (g, x, y, w, hh, fill) => { g.fillStyle = fill; roundRect(g, x, y, w, hh, hh / 2); };
	const words = (g, W) => {
		const m = mode();
		g.font = font(14, '600');
		const ws = [['Start ', t.start, 'start'], ['End ', t.end, 'end']].map(([w, at, id]) => w + (m.k === 'end' && m.which === id ? hmsTenth(at + off) : hms(at + off)));
		const sizes = ws.map((w) => g.measureText(w).width + 24), x = (ms) => (ms - t.from) / Math.max(1, t.to - t.from) * W;
		const inSight = (ms) => x(ms) >= -REACH && x(ms) <= W + REACH;
		const [a, b] = EditView.labelPlaces(inSight(t.start) ? x(t.start) - 8 : null, sizes[0], inSight(t.end) ? x(t.end) - 8 : null, sizes[1], W - 16, 6);
		return { ws, sizes, places: [a == null ? null : a + 8, b == null ? null : b + 8] };
	};
	const draw = () => {
		const p = canvasPen(wave);
		if (!p) return;
		const { g, w: W, h: H } = p, span = Math.max(1, t.to - t.from), x = (ms) => (ms - t.from) / span * W, d = length();
		const lh = labelH(), top = lh, bottom = H - lh, mid = (top + bottom) / 2, hh = Math.max(0, bottom - top);
		const m = mode(), cuts = ownSkips(), chosen = pick();
		const sx = x(t.start), ex = x(t.end);
		g.globalAlpha = 0.55; g.fillStyle = tokenColour('--blue-tint'); g.fillRect(sx, top, Math.max(0, ex - sx), hh);
		g.globalAlpha = 1; g.fillStyle = tokenColour('--rec-tint');
		for (const k of cuts) g.fillRect(x(k[0]), top, Math.max(2, x(k[1]) - x(k[0])), hh);
		/* the sound: each bar the loudest moment of its slice, mirrored about the middle: grey outside the clip, lit inside, faint red where cut */
		const bar = barMeasure(), n = Math.max(12, bar.count(W)), sc = Wave.scale(r.file);
		for (let i = 0; i < n; i++) {
			const t0 = t.from + span * i / n, t1 = t.from + span * (i + 1) / n;
			if (t1 <= 0 || (d > 0 && t0 >= d)) continue;
			const v = Wave.peak(r.file, Math.max(0, t0), t1);
			const at = t.from + span * (2 * i + 1) / (2 * n), inClip = at >= t.start && at <= t.end, out = inClip && cuts.some((k) => at >= k[0] && at < k[1]);
			g.globalAlpha = out ? 0.45 : 1;
			g.fillStyle = tokenColour(out ? '--rec-ink' : inClip ? '--blue' : '--waveform');
			soundBar(g, (i + 0.5) * W / n - bar.width / 2, mid, v == null ? 0 : Math.min(1, v / sc) * hh * 0.92, bar);
		}
		g.globalAlpha = 1;
		/* an end: a thin line the height of the sound, exactly on its moment, with a grip to hold; bigger while picked up */
		const held = t.g && t.g.lifted ? t.g.target : null;
		const handle = (at, fill, alpha, up) => {
			if (at < -REACH || at > W + REACH) return;
			const lw = up ? 3 : 2, gw = up ? 12 : 8, gh = up ? 52 : 40;
			g.globalAlpha = alpha; g.fillStyle = tokenColour(fill); g.fillRect(at - lw / 2, top, lw, hh);
			/* a dark edge keeps the grip apart from the sound's bars */
			g.fillStyle = tokenColour('--ground'); roundRect(g, at - gw / 2 - 1.5, mid - gh / 2 - 1.5, gw + 3, gh + 3, (gw + 3) / 2);
			g.fillStyle = tokenColour(fill); roundRect(g, at - gw / 2, mid - gh / 2, gw, gh, gw / 2);
			g.globalAlpha = 1;
		};
		g.textBaseline = 'middle';
		for (const k of cuts) {
			const a = x(k[0]), b = x(k[1]);
			if (chosen && same(k, chosen)) { handle(a, '--rec-ink', 1, held === 'cutFrom'); handle(b, '--rec-ink', 1, held === 'cutTo'); }
			else { g.fillStyle = tokenColour('--rec-ink'); g.fillRect(a - 1, top, 2, hh); g.fillRect(b - 1, top, 2, hh); }
			g.font = font(14, '600');
			const label = secs(k[1] - k[0]) + ' out', tw = g.measureText(label).width, pw = tw + 16, ph = 14 * textScale() * 1.45 + 6;
			const at = EditView.labelMiddle(a, b, W, pw);
			if (at != null) { pill(g, at - pw / 2, mid - ph / 2, pw, ph, tokenColour('--rec-tint')); g.fillStyle = tokenColour('--rec-ink'); g.fillText(label, at - tw / 2, mid + 0.5); }
		}
		for (const [at, which] of [[sx, 'start'], [ex, 'end']]) handle(at, '--blue', held === which || m.k !== 'end' || m.which === which ? 1 : 0.55, held === which);
		const l = words(g, W), bh = 14 * textScale() * 1.45 + 8;
		g.font = font(14, '600');
		l.places.forEach((left, i) => {
			if (left == null) return;
			const which = i ? 'end' : 'start', on = held === which || (m.k === 'end' && m.which === which), y = (lh - bh) / 2 - 2;
			pill(g, left, y, l.sizes[i], bh, tokenColour(on ? '--blue' : '--blue-tint'));
			g.fillStyle = tokenColour(on ? '--on-blue' : '--on-blue-tint');
			g.fillText(l.ws[i], left + 12, y + bh / 2 + 0.5);
		});
	};
	/* the playhead on its own layer, so moving it draws nothing else again */
	const drawHead = () => {
		const p = canvasPen(headCanvas);
		if (!p) return;
		const { g, w: W, h: H } = p, px = (t.head - t.from) / Math.max(1, t.to - t.from) * W;
		if (px < 0 || px > W) return;
		const top = labelH(), bottom = H - labelH();
		/* it passes behind a grip, which stays whole to hold */
		const cut = pick(), held = t.g && t.g.lifted ? t.g.target : null, mid = (top + bottom) / 2;
		const near = [['start', t.start], ['end', t.end], ...(cut ? [['cutFrom', cut[0]], ['cutTo', cut[1]]] : [])]
			.filter(([, ms]) => Math.abs((ms - t.from) / Math.max(1, t.to - t.from) * W - px) < 8);
		const gap = near.length ? (near.some(([which]) => which === held) ? 27.5 : 21.5) : 0;
		for (const [a, b] of gap ? [[top - 6, mid - gap], [mid + gap, bottom + 8]] : [[top - 6, bottom + 8]]) {
			g.globalAlpha = 0.85; g.fillStyle = tokenColour('--ground'); g.fillRect(px - 2.25, a, 4.5, b - a);
			g.globalAlpha = 1; g.fillStyle = tokenColour('--text'); g.fillRect(px - 1, a, 2, b - a);
		}
		g.font = font(14, '600'); g.textBaseline = 'middle';
		const time = hms(t.head + off), tw = g.measureText(time).width, bw = tw + 20, bh = 14 * textScale() * 1.45 + 8;
		const bx = Math.max(8, Math.min(Math.max(8, W - bw - 8), px - bw / 2));
		pill(g, bx, bottom + 8, bw, Math.min(bh, H - bottom - 8), tokenColour('--text'));
		g.fillStyle = tokenColour('--ground'); g.fillText(time, bx + 10, bottom + 8 + Math.min(bh, H - bottom - 8) / 2 + 0.5);
	};
	const total = () => Math.max(length(), t.end, 1);
	const shownWindow = (W) => {
		const T = total();
		let a = Math.max(0, t.from) / T * W, b = Math.min(T, t.to) / T * W;
		if (b - a < 12) { const m = (a + b) / 2; a = Math.max(0, Math.min(Math.max(0, W - 12), m - 6)); b = a + 12; }
		return [a, b];
	};
	const drawOver = () => {
		const p = canvasPen(overCanvas);
		if (!p) return;
		const { g, w: W, h: H } = p, T = total(), x = (ms) => ms / T * W;
		g.fillStyle = tokenColour('--surface-2'); roundRect(g, 0, 0, W, H, 10);
		const cx0 = Math.max(0, Math.min(W, x(t.start))), cx1 = Math.max(cx0, Math.min(W, x(t.end)));
		g.fillStyle = tokenColour('--blue-tint'); g.globalAlpha = 0.6; g.fillRect(cx0, 0, cx1 - cx0, H); g.globalAlpha = 1;
		/* the whole recording's bars, worked out once for a size and its sound: the playhead moving over them walks nothing */
		const bar = barMeasure(true), n = Math.max(20, bar.count(W)), cache = [n, Math.floor(T / 1000), Wave.version, r.file].join();
		if (t.overKey !== cache) {
			const sc = Wave.scale(r.file);
			t.overKey = cache;
			t.overBars = Array.from({ length: n }, (_, i) => { const v = Wave.peak(r.file, T * i / n, T * (i + 1) / n); return v == null ? 0 : Math.min(1, v / sc); });
		}
		const cuts = ownSkips(), left = bar.left(W, n);
		for (let i = 0; i < n; i++) {
			const at = T * (i + 0.5) / n;
			g.fillStyle = tokenColour(at >= t.start && at <= t.end && !cuts.some((k) => at >= k[0] && at < k[1]) ? '--blue' : '--waveform');
			soundBar(g, left + i * bar.pitch, H / 2, Math.max(2, t.overBars[i] * H * 0.72), bar);
		}
		g.fillStyle = tokenColour('--muted');
		for (const [a, b] of swappedStretches(withOpen(r))) roundRect(g, x(a), H - 4, Math.max(2.5, x(b) - x(a)), 2.5, 1.25);
		g.fillStyle = tokenColour('--rec-ink');
		for (const k of cuts) g.fillRect(x(k[0]), 4, Math.max(2, x(k[1]) - x(k[0])), H - 8);
		g.fillStyle = tokenColour('--text'); g.globalAlpha = 0.8; g.fillRect(x(t.head) - 0.75, 0, 1.5, H); g.globalAlpha = 1;
		const [vx, vx2] = shownWindow(W);
		g.strokeStyle = tokenColour('--text'); g.lineWidth = 2.5;
		g.beginPath(); if (g.roundRect) g.roundRect(vx + 1.25, 1.25, Math.max(0, vx2 - vx - 2.5), H - 2.5, 10); else g.rect(vx + 1.25, 1.25, Math.max(0, vx2 - vx - 2.5), H - 2.5); g.stroke();
	};
	/** words, names and the small states that follow the view and the playhead */
	const labels = () => {
		const ch = changed(), kept = keptNow(), cuts = ownSkips(), d = length();
		lenNum.textContent = hms(kept);
		lenWords.textContent = ch ? 'was ' + hms(keptMs(c)) : 'length of the clip';
		lenBox.setAttribute('aria-label', 'Clip length ' + hms(kept) + (cuts.length ? ', with parts cut out' : '') + (ch ? ', was ' + hms(keptMs(c)) : ''));
		save.disabled = !ch; reset.hidden = !ch;
		undoBtn.disabled = !t.past.length; redoBtn.disabled = !t.future.length;
		const fit = EditView.fit(t.start, t.end), whole = widest();
		chip.hidden = !(d > 0 && whole[1] - whole[0] > fit[1] - fit[0]);
		chip.firstChild.textContent = Math.abs(t.aim[0] - fit[0]) < 100 && Math.abs(t.aim[1] - fit[1]) < 100 ? 'Whole recording' : 'Whole clip';
		zoomOut.disabled = d > 0 && t.aim[1] - t.aim[0] >= whole[1] - whole[0];
		zoomIn.disabled = t.aim[1] - t.aim[0] <= EditView.MIN_SPAN;
		const head = t.head < t.start ? 'before the clip' : t.head > t.end ? 'after the clip' : hms(keptTo(t.head)) + ' into the clip';
		sound.setAttribute('aria-label', 'Clip editor. Keeps ' + hmsTenth(t.start + off) + ' to ' + hmsTenth(t.end + off) + ', ' + hms(kept) + (cuts.length ? ', ' + cuts.length + ' cut out' : '') +
			'. Playhead at ' + hmsTenth(t.head + off) + ', ' + head + '. Showing ' + hmsTenth(t.to - t.from) + ' from ' + (t.from < 0 ? '-' : '') + hmsTenth(Math.abs(t.from + off)) + '. Arrow keys move the playhead.');
		over.setAttribute('aria-label', 'Whole recording, ' + hms(total()) + '. Showing ' + hms(Math.max(0, t.from)) + ' to ' + hms(Math.min(total(), t.to)) + '. Arrow keys move it.' + (swappedStretches(withOpen(r)).length ? ' ' + swappedWords(swappedStretches(withOpen(r))) + '.' : ''));
		/* the big keys look off when they can't be done, and still take the tap to say why */
		const ok = can();
		[...panel.querySelectorAll('[data-face=clip] .ea-big')].forEach((b, i) => {
			const yes = [ok.start, ok.cut, ok.end][i];
			b.classList.toggle('cant', !yes);
			if (yes) b.removeAttribute('aria-description'); else b.setAttribute('aria-description', 'Not possible here');
		});
		for (const b of panel.querySelectorAll('.ea-copy')) {
			b.classList.toggle('cant', !ch);
			if (ch) b.removeAttribute('aria-description'); else b.setAttribute('aria-description', 'Not possible here');
		}
		for (const [el, which] of [[startSpot, 'start'], [endSpot, 'end']]) {
			el.setAttribute('aria-valuemax', String(Math.round(total() / 1000)));
			el.setAttribute('aria-valuenow', String(Math.round(half(which) / 1000)));
			el.setAttribute('aria-valuetext', hmsTenth(half(which) + off));
		}
		const W = sound.clientWidth, x = (ms) => Math.max(0, Math.min(W, (ms - t.from) / Math.max(1, t.to - t.from) * W));
		startSpot.style.left = x(t.start) - 24 + 'px'; endSpot.style.left = x(t.end) - 24 + 'px';
		cutSpots.forEach((el, i) => { if (cuts[i]) el.style.left = x((cuts[i][0] + cuts[i][1]) / 2) - 24 + 'px'; });
		const showing = !!t.msg && Date.now() < t.msgUntil;
		msg.hidden = !showing; if (showing && msg.textContent !== t.msg) msg.textContent = t.msg;
		chip.style.visibility = centre.style.visibility = showing ? 'hidden' : '';
	};
	const paint = () => { labels(); draw(); drawHead(); drawOver(); };
	const repaint = () => { if (view.edit === t && t.paint) t.paint(); };
	t.paint = paint;
	Wave.repaint = paint; // sound read later is drawn by the editor on screen now
	/* the sound of the whole recording, read in the background, what's on screen first */
	const read = () => Wave.loadAll(r.file, () => (view.edit === t ? (t.from + t.to) / 2 : null), () => { if (view.edit === t && Wave.repaint) Wave.repaint(); });
	read();

	/* ---- a finger or the mouse on the sound: hold an end and drag it (a mouse drags it at once), or tap it; tap a cut-out;
	 * anywhere else a tap puts the playhead there and a drag takes it along. A finger that moves before an end is picked up is
	 * dragging the playhead. Two fingers zoom around the fingers and move the view. The fingers and the gesture live on the
	 * edit, and the moves come through Drag, so a rebuild of the page mid-drag carries on. */
	const HOLD_MS = 400;
	const momentAt = (px, width) => t.from + Math.max(0, Math.min(1, px / Math.max(1, width))) * (t.to - t.from);
	const released = (g, ms) => {
		if (g.target !== 'head' && sounding) stopTrim(); // a tap on an end stops what plays, as picking it up does
		if (g.target === 'start' || g.target === 'end') {
			const which = g.target;
			if (g.moved) { moveEnd(which, snapped(half(which))); feedback.detent(); noteChange(g.before); }
			const m = mode();
			if (!(m.k === 'end' && m.which === which)) fineTune(which);
			if (g.moved) hear(which);
		} else if (g.target === 'cutFrom' || g.target === 'cutTo') {
			const fromSide = g.target === 'cutFrom';
			if (t.mode.k !== 'cut') return;
			const part = t.mode.part;
			if (!g.moved) { t.mode = { k: 'cut', part, fromSide }; return; }
			const edge = fromSide ? part[0] : part[1];
			if (edge !== (fromSide ? g.part[0] : g.part[1])) moveCut(t.skips, part, fromSide, snapped(edge));
			feedback.detent();
			noteChange(g.before);
			/* two that met are one now, and it stays chosen */
			const n = t.mode.k === 'cut' ? shownAs(t.mode.part) : null;
			if (n) { t.mode = { k: 'cut', part: n.slice(), fromSide }; hearJoin(n); }
		} else {
			const cut = g.moved ? null : ownSkips().find((k) => ms >= k[0] && ms < k[1]);
			if (cut) return openCut(cut);
			const d = length();
			t.head = Math.round(Math.max(0, d > 0 ? Math.min(d, ms) : ms));
			leaveMode(); // a tap or a drag of the playhead ends fine-tuning
			if (sounding) playFromHead(); else if (trimPlaying) stopTrim();
		}
	};
	const dragged = (g, ms) => {
		if (g.target === 'start' || g.target === 'end') moveEnd(g.target, ms);
		else if (g.target === 'cutFrom' || g.target === 'cutTo') moveCut(g.before.skips, g.part, g.target === 'cutFrom', ms);
		else { const d = length(); t.head = Math.round(Math.max(0, d > 0 ? Math.min(d, ms) : ms)); }
	};
	const SIDE = 32;
	const sideScroll = () => {
		if (t.scrolling) return;
		let last = performance.now();
		const loop = (now) => {
			const g = t.g;
			if (view.edit !== t || !g || g.target === 'zoom' || g.finger == null || !(g.finger < SIDE || g.finger > g.width - SIDE)) { t.scrolling = 0; return; }
			const by = EditView.edgeShift(g.finger, g.width, SIDE, t.to - t.from, now - last);
			last = now;
			if (by) { jump(EditView.clamp(t.from + by, t.to - t.from, length(), t.aim)); dragged(g, momentAt(g.finger, g.width) + g.offset); repaint(); }
			t.scrolling = requestAnimationFrame(loop);
		};
		t.scrolling = requestAnimationFrame(loop);
	};
	/* what is at [x0, y0] of the sound: an end or a chosen cut-out's edge (within 24 of its line, or on its label), else the playhead */
	const targetAt = (x0, y0, W, H) => {
		const lh = labelH(), x = (ms) => (ms - t.from) / Math.max(1, t.to - t.from) * W, near = (ms) => Math.abs(x0 - x(ms));
		const cut = pick(), cuts = ownSkips();
		if (y0 < lh) {
			const g = wave.getContext('2d'); g.save();
			const l = words(g, W); g.restore();
			const i = l.places.findIndex((left, k) => left != null && x0 >= left && x0 <= left + l.sizes[k]);
			return i < 0 ? 'head' : i ? 'end' : 'start';
		}
		if (y0 < lh - 8 || y0 > H - lh + 8) return 'head';
		if (cut && Math.min(near(cut[0]), near(cut[1])) <= 24) return near(cut[0]) < near(cut[1]) || (near(cut[0]) === near(cut[1]) && x0 < x(cut[0])) ? 'cutFrom' : 'cutTo';
		/* on a cut-out beside an end, only the grip itself takes the end */
		const onBlock = cuts.some((k) => x0 > x(k[0]) && x0 < x(k[1])) && Math.min(near(t.start), near(t.end)) > REACH;
		if (onBlock || Math.min(near(t.start), near(t.end)) > 24) return 'head';
		return near(t.start) < near(t.end) || (near(t.start) === near(t.end) && x0 < x(t.start)) ? 'start' : 'end';
	};
	const heldAt = (target) => (target === 'start' ? t.start : target === 'end' ? t.end : target === 'head' ? null : pick()[target === 'cutFrom' ? 0 : 1]);
	/* held still long enough: the end is picked up, and keeps its place under the finger from where the finger is now */
	const pickUp = (g) => {
		if (view.edit !== t || t.g !== g) return;
		g.lifted = true; g.x0 = g.x; g.offset = heldAt(g.target) - momentAt(g.x, g.width);
		feedback.detent();
		if (player.key === 'trim' && !player.paused) stopTrim();
		repaint();
	};
	sound.addEventListener('pointerdown', (e) => {
		if (e.pointerType === 'mouse' && e.button !== 0) return;
		if (t.og) return; // the strip is being dragged
		if (!t.g) t.pointers = {};
		t.pointers[e.pointerId] = [e.clientX, e.clientY];
		Drag.start('edit-sound', e);
		cancelAnimationFrame(t.gliding); t.aim = [t.from, t.to];
		const rect = sound.getBoundingClientRect(), W = rect.width;
		const ids = Object.keys(t.pointers);
		clearTimeout(t.g && t.g.hold);
		if (ids.length === 2) {
			/* a second finger: this is a zoom, so whatever the first one did goes back */
			const g = t.g;
			if (g && g.target !== 'zoom') { restore(g.before); t.head = g.head0; t.mode = g.mode0; }
			const [a, b] = ids.map((k) => t.pointers[k]);
			const middle = (a[0] + b[0]) / 2 - rect.left;
			t.g = { target: 'zoom', gap: Math.max(1, Math.hypot(a[0] - b[0], a[1] - b[1])), moment: momentAt(middle, W), span: t.to - t.from, left: rect.left, width: W };
			repaint(); e.preventDefault(); return;
		}
		if (ids.length > 2) return;
		const x0 = e.clientX - rect.left, y0 = e.clientY - rect.top;
		const target = targetAt(x0, y0, W, rect.height), cut = pick(), held = heldAt(target);
		const touched = e.pointerType !== 'mouse';
		/* a handle keeps its place under the finger; the playhead goes to the finger. A finger has to hold an end first. */
		const g = t.g = { target, x0, y0, x: x0, left: rect.left, top: rect.top, width: W, moved: false, touched, offset: held == null ? 0 : held - momentAt(x0, W), before: edit(), head0: t.head, mode0: t.mode, part: cut && cut.slice(), slop: touched ? 8 : 3, finger: null };
		if (touched && target !== 'head') g.hold = setTimeout(() => pickUp(g), HOLD_MS);
		else if (target !== 'head' && sounding) stopTrim();
		repaint(); e.preventDefault();
		sound.focus({ preventScroll: true });
	});
	Drag.on('edit-sound', {
		move: (e) => {
			const g = t.g;
			if (view.edit !== t || !g) return Drag.stop();
			if (!(e.pointerId in t.pointers)) return;
			t.pointers[e.pointerId] = [e.clientX, e.clientY];
			if (g.target === 'zoom') {
				const ids = Object.keys(t.pointers);
				if (ids.length < 2 || g.over) return;
				const [a, b] = ids.map((k) => t.pointers[k]);
				const wide = Math.max(EditView.MIN_SPAN, g.span * g.gap / Math.max(1, Math.hypot(a[0] - b[0], a[1] - b[1])));
				jump(EditView.clamp(g.moment - ((a[0] + b[0]) / 2 - g.left) / g.width * wide, wide, length(), t.aim));
				return;
			}
			const x = g.x = Math.max(0, Math.min(g.width, e.clientX - g.left));
			/* moved before the end was picked up: this is the playhead being dragged */
			if (g.hold && !g.lifted && g.target !== 'head') {
				if (Math.hypot(x - g.x0, e.clientY - g.top - g.y0) <= g.slop) return;
				clearTimeout(g.hold);
				g.target = 'head'; g.offset = 0; g.moved = true;
				if (!t.holdSaid) { t.holdSaid = true; toast('Hold the bar, then drag it.'); }
			}
			if (Math.abs(x - g.x0) > g.slop) g.moved = true;
			if (!g.moved) return;
			g.finger = x;
			dragged(g, momentAt(x, g.width) + g.offset);
			repaint();
			sideScroll();
		},
		up: (e) => {
			const g = t.g;
			if (view.edit !== t || !g) { t.pointers = null; return Drag.stop(); }
			if (!(e.pointerId in t.pointers)) return;
			delete t.pointers[e.pointerId];
			clearTimeout(g.hold);
			if (g.target === 'zoom') { g.over = true; if (!Object.keys(t.pointers).length) { t.g = null; Drag.stop(); render(); } return; }
			t.g = null; t.pointers = null; Drag.stop();
			/* a lost drag puts things back: nothing changed that Undo doesn't know of */
			if (e.type === 'pointercancel') { restore(g.before); t.head = g.head0; t.mode = g.mode0; render(); return; }
			released(g, momentAt(g.moved ? g.finger : g.x0, g.width) + (g.moved ? g.offset : 0));
			render();
		},
	});
	/* a mouse is told it can drag an end */
	sound.addEventListener('pointermove', (e) => {
		if (e.pointerType !== 'mouse' || t.g) return;
		const rect = sound.getBoundingClientRect();
		sound.style.cursor = targetAt(e.clientX - rect.left, e.clientY - rect.top, rect.width, rect.height) === 'head' ? '' : 'ew-resize';
	});
	/* a long press is ours while a finger is on the sound, not the browser's menu */
	sound.addEventListener('contextmenu', (e) => { if (t.g) e.preventDefault(); });
	/* the wheel zooms about the pointer; with Shift (or a sideways swipe) it moves. A trackpad pinch arrives as Ctrl and the wheel. */
	sound.addEventListener('wheel', (e) => {
		e.preventDefault();
		t.wheeledAt = performance.now();
		const rect = sound.getBoundingClientRect(), span = t.aim[1] - t.aim[0], unit = e.deltaMode === 1 ? 16 : e.deltaMode === 2 ? rect.width : 1;
		const dx = e.deltaX * unit, dy = e.deltaY * unit;
		if (!e.ctrlKey && (e.shiftKey || Math.abs(dx) > Math.abs(dy))) jump(EditView.clamp(t.aim[0] + (Math.abs(dx) > Math.abs(dy) ? dx : dy) / Math.max(1, rect.width) * span, span, length(), t.aim));
		else jump(EditView.zoom(t.aim, Math.exp(dy * (e.ctrlKey ? 0.01 : 0.002)), momentAt(e.clientX - rect.left, rect.width), length()));
	}, { passive: false });

	/* the strip: drag the window's sides to show more or less, its middle to move along, or tap elsewhere to move it there */
	const overAt = (cx) => Math.max(0, Math.min(1, (cx - t.og.left) / Math.max(1, t.og.width))) * t.og.total;
	const overMove = (e) => {
		const og = t.og, ms = overAt(e.clientX);
		let v;
		/* a side that is past an end of the recording is drawn at that end, and keeps its distance from it */
		if (og.mode === 'left') { const past = Math.min(0, og.v[0]), a = Math.max(past, Math.min(Math.max(0, og.v[1] - EditView.MIN_SPAN), ms + past)); v = [a, og.v[1]]; }
		else if (og.mode === 'right') { const least = og.v[0] + EditView.MIN_SPAN, past = Math.max(0, og.v[1] - og.total), b = Math.max(least, Math.min(Math.max(og.total + past, least), ms + past)); v = [og.v[0], b]; }
		else v = [ms - og.grabbed, ms - og.grabbed + og.v[1] - og.v[0]];
		jump(EditView.clamp(v[0], v[1] - v[0], length(), t.aim));
	};
	over.addEventListener('pointerdown', (e) => {
		if ((e.pointerType === 'mouse' && e.button !== 0) || t.g || t.og) return;
		const rect = over.getBoundingClientRect(), W = rect.width, x0 = e.clientX - rect.left, [a, b] = shownWindow(W), zone = 18, sides = b - a > 2 * zone;
		const m = sides && Math.abs(x0 - a) <= zone && (x0 < (a + b) / 2 || Math.abs(x0 - a) < Math.abs(x0 - b)) ? 'left'
			: sides && Math.abs(x0 - b) <= zone ? 'right' : x0 > a - zone && x0 < b + zone ? 'pan' : 'jump';
		cancelAnimationFrame(t.gliding);
		t.og = { id: e.pointerId, mode: m, left: rect.left, width: W, total: total(), v: [t.from, t.to], grabbed: 0 };
		const span = t.to - t.from;
		if (m === 'jump') { const first = overAt(e.clientX) - span / 2; t.og.v = [first, first + span]; t.og.mode = 'pan'; jump(EditView.clamp(first, span, length())); }
		t.og.grabbed = overAt(e.clientX) - (m === 'jump' ? t.from : t.og.v[0]);
		Drag.start('edit-over', e);
		e.preventDefault();
	});
	Drag.on('edit-over', {
		move: (e) => { if (view.edit !== t || !t.og) return Drag.stop(); if (e.pointerId === t.og.id) overMove(e); },
		up: (e) => { if (view.edit !== t || !t.og) return Drag.stop(); if (e.pointerId !== t.og.id) return; t.og = null; Drag.stop(); render(); },
	});
	over.addEventListener('wheel', (e) => {
		e.preventDefault();
		t.wheeledAt = performance.now();
		const span = t.aim[1] - t.aim[0], d = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY;
		if (e.shiftKey || Math.abs(e.deltaX) > Math.abs(e.deltaY)) jump(EditView.clamp(t.aim[0] + Math.sign(d) * span / 10, span, length(), t.aim));
		else jump(EditView.zoom(t.aim, Math.exp(d * 0.002), t.head, length()));
	}, { passive: false });
	over.addEventListener('keydown', (e) => {
		const d = { ArrowLeft: -1, ArrowRight: 1 }[e.key];
		if (!d) return;
		e.preventDefault();
		const span = t.aim[1] - t.aim[0];
		jump(EditView.clamp(t.aim[0] + d * span / 4, span, length(), t.aim)); render();
	});

	dlg.addEventListener('keydown', (e) => {
		if (!(e.ctrlKey || e.metaKey) || e.key.toLowerCase() !== 'z' && e.key.toLowerCase() !== 'y') return;
		e.preventDefault();
		if (e.key.toLowerCase() === 'y' || e.shiftKey) redo(); else undo();
	});
	sound.addEventListener('keydown', (e) => {
		if (e.ctrlKey || e.metaKey) return;
		const d = { ArrowLeft: -1000, ArrowRight: 1000 }[e.key];
		if (d) { e.preventDefault(); place(t.head + d * (e.shiftKey ? 5 : 1)); }
		else if (e.key === 'Home') { e.preventDefault(); place(t.start); }
		else if (e.key === 'End') { e.preventDefault(); place(beforeEnd(3000)); }
		else if (e.key === ' ') { e.preventDefault(); if (sounding) player.pause(); else if (trimPlaying) resume(); else playFromHead(); }
	});

	/* the playhead follows the sound while it plays and stays in sight (never moving under a finger, a held handle or a turning wheel) */
	const WHEEL_REST_MS = 600;
	let lastRead = Date.now(), msgShown = false;
	whileShown(dlg, () => {
		if (r.live && Date.now() - lastRead > 15000) { lastRead = Date.now(); read(); }
		/* a message going away brings the key over the sound back */
		const showing = !!t.msg && Date.now() < t.msgUntil;
		if (showing !== msgShown) { msgShown = showing; labels(); }
		/* played from inside the clip, it stopped at the clip's end: the playhead stays exactly there */
		if (player.key !== 'trim' && t.stopAt != null) { t.head = t.stopAt; t.stopAt = null; render(); return; }
		if (player.key !== 'trim' || player.paused || (t.g && t.g.target === 'head')) return;
		const was = t.head, now = Math.round(player.posMs());
		t.head = now;
		if (!touch() && !t.g && !t.og && performance.now() - (t.wheeledAt || -1e9) >= WHEEL_REST_MS) { const to = EditView.follow(t.aim, now, length()); if (to) glide(to); }
		if (now === was) return;
		labels(); drawHead(); drawOver();
	});

	fillPanel();
	const keys = h('div.ex-keys', { 'aria-hidden': 'true' }, h('kbd', 'Space'), ' play · ', h('kbd', '←'), ' ', h('kbd', '→'), ' 1 s · ', h('kbd', 'Shift'), ' 5 s · ',
		h('kbd', 'Home'), ' start · ', h('kbd', 'End'), ' 3 s before the end · ', h('kbd', 'Ctrl'), '+', h('kbd', 'Z'), ' undo · wheel zooms · ', h('kbd', 'Shift'), ' and wheel moves');
	dlg.append(h('div.ex-col', top,
		h('div.ea-body', lenLine, h('div.ea-stage', h('div.ea-chiprow', centre, chip), sound, msg), strip, panel, keys, said)));

	let ask = null;
	if (t.ask) {
		ask = box({ cls: '.confirm', id: 'discard-title', title: 'Discard your changes?', onClose: () => { t.ask = false; render(); },
			body: h('p.box-line', 'The clip stays as it was: ' + hms(keptMs(c)) + ', from ' + lab(c.startMs) + '.'),
			main: { label: 'Discard', danger: true, key: 'discard', run: () => { t.ask = false; leave(); } },
			second: { label: 'Keep editing', key: 'keep-editing', run: () => { t.ask = false; render(); } } });
		dlg.append(ask);
	}
	if (t.naming != null) { ask = nameCopyBox(t, (name) => { t.naming = null; makeCopy(name); }, () => { t.naming = null; render(); }); dlg.append(ask); }
	dlg.addEventListener('cancel', (e) => {
		if (e.target !== dlg) return;
		e.preventDefault();
		if (t.ask || t.naming != null) return;
		if (mode().k !== 'clip') done(); else askOrLeave();
	});
	setTimeout(() => {
		openModal(dlg);
		/* the question goes over the editor, so it opens after it */
		openModal(ask);
		if (ask && t.naming == null) ask.querySelector('.box-second').focus();
		/* "Name the copy" comes with all of the name chosen, so typing replaces it; a rebuild leaves what was chosen */
		else if (ask) {
			const field = ask.querySelector('input');
			field.focus();
			if (!t.named) field.select(); else if (t.sel) field.setSelectionRange(...t.sel);
			t.named = true;
		}
		paint();
		if (t.playNow) { t.playNow = false; playFromHead(); }
	}, 0);
	return dlg;
}
/* a turned phone or a resized window draws the editor again at its new size */
addEventListener('resize', () => { if (view.edit && view.edit.paint) requestAnimationFrame(() => view.edit && view.edit.paint()); });

/* =============================================================== Clip Studio */

/**
 * Clip Studio in the browser: a clip's sound made into a video with photos, as in the app. A
 * timeline with a fixed line in the middle (the moment the preview shows), the photos (each as
 * wide as it shows: tap to choose one, drag its edges to change its length, drag it to move it),
 * the clip's sound and a song under it or instead of it. The video is drawn on a canvas and
 * recorded by the browser as it plays, so nothing is sent anywhere. Opens over everything, apart
 * from the screen's rebuilds.
 */
const Studio = {
	shapes: {
		tall: { label: '9:16', hint: 'Upright, for Status, Reels, Stories and Shorts.', full: [1080, 1920, 8e6], small: [720, 1280, 1.5e6] },
		portrait: { label: '3:4', hint: 'Upright, for feed posts.', full: [1080, 1440, 7e6], small: [720, 960, 1.3e6] },
		square: { label: '1:1', hint: 'Square, for feeds.', full: [1080, 1080, 6e6], small: [720, 720, 1.1e6] },
		classic: { label: '4:3', hint: 'Classic, for slides and older screens.', full: [1440, 1080, 7e6], small: [960, 720, 1.3e6] },
		wide: { label: '16:9', hint: 'Wide, for YouTube and screens.', full: [1920, 1080, 8e6], small: [1280, 720, 1.5e6] },
	},
	/* the layers, top to bottom as a new project has them; the same for a clip's sound and for its video */
	layers: {
		words: { label: 'Words', h: 34 },
		photos: { label: 'Photos or videos', h: 60 },
		video: { label: 'Video', h: 28 },
		vsound: { label: 'Clip sound', h: 44 },
		music: { label: 'Music', h: 44 },
	},
	/* the categories along the bottom; each shows its own tools and add button */
	cats: [['picture', 'Picture', 'photo'], ['words', 'Words', 'text'], ['sound', 'Sound', 'music'], ['trim', 'Trim', 'cut'], ['canvas', 'Canvas', 'aspect']],
	MIN_PHOTO_MS: 500,
	DUCKED: 0.3,
	size(shape, wa) { const s = this.shapes[shape][wa ? 'small' : 'full']; return { w: s[0], h: s[1], bitrate: s[2] }; },
	estimateBytes(ms, shape, wa) { return ((this.size(shape, wa).bitrate + 128000) * ms) / 8000; },
	sizeLabel(bytes) { const mb = bytes / 1048576; return mb < 10 ? mb.toFixed(1) + ' MB' : Math.round(mb) + ' MB'; },
	/** each photo's length for [ms] of sound, shared by [weights]; they add up to [ms] exactly */
	durations(ms, weights) {
		if (!weights.length) return [];
		const total = weights.reduce((a, b) => a + b, 0) || weights.length;
		const each = weights.map((w) => Math.max(this.MIN_PHOTO_MS, Math.floor(ms * (w / total))));
		each[each.length - 1] = Math.max(this.MIN_PHOTO_MS, ms - each.slice(0, -1).reduce((a, b) => a + b, 0));
		return each;
	},
	/** a name the computer accepts: no \ / : * ? " < > | or control characters, at most 100 letters */
	fileName(name) {
		const s = String(name || '').replace(/[\\/:*?"<>|\u0000-\u001f]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 100).trim();
		return s || 'Clip Studio video';
	},
	/** 1 where the song plays as set, down to DUCKED while someone speaks; one value each 10 ms */
	duckCurve(peaks) {
		const n = peaks.length;
		if (!n) return new Float32Array(0);
		const sorted = Float32Array.from(peaks).sort();
		const threshold = Math.max(0.03, sorted[Math.floor((n - 1) * 0.95)] * 0.2);
		const hold = 30, speaking = new Uint8Array(n);
		let last = -1e6;
		for (let i = 0; i < n; i++) { if (peaks[i] >= threshold) last = i; if (i - last <= hold) speaking[i] = 1; }
		last = 1e6;
		for (let i = n - 1; i >= 0; i--) { if (peaks[i] >= threshold) last = i; if (last - i <= hold) speaking[i] = 1; }
		const down = (1 - this.DUCKED) / 15, up = (1 - this.DUCKED) / 60, out = new Float32Array(n);
		let g = speaking[0] ? this.DUCKED : 1;
		for (let i = 0; i < n; i++) { g = speaking[i] ? Math.max(this.DUCKED, g - down) : Math.min(1, g + up); out[i] = g; }
		return out;
	},
	/** the song's gain at [t] ms of a video [ms] long: its volume, faded in and out, lowered for speech */
	musicGain(m, duck, t, ms) {
		let g = m.volume;
		if (m.fade) {
			const end = Math.min(ms, m.lengthMs - m.startMs), edge = Math.max(1, Math.min(1500, end / 4));
			g *= Math.max(0, Math.min(1, t / edge, (end - t) / edge));
		}
		if (m.duck && !m.only && duck.length) g *= duck[Math.max(0, Math.min(duck.length - 1, Math.floor(t / 10)))];
		return g;
	},
};

/** The moment of [c] (its own time) that is [ms] into what it keeps, its cut-outs left out. */
function keptToTime(c, ms) {
	let t = c.startMs, left = Math.max(0, ms);
	for (const [a, b] of cleanSkips(c)) {
		if (t + left < a) return t + left;
		left -= Math.max(0, a - t); t = Math.max(t, b);
	}
	return Math.max(c.startMs, Math.min(c.endMs - 1, t + left));
}
/**
 * What to add to a moment of an entry to count it from the start of the OBS recording clip [c] belongs
 * to, as the editor does; 0 where OBS wasn't recording (it then counts from the session's start).
 */
function obsOffset(r, c) {
	const full = withOpen(r), file = homeFile(full, c);
	const x = file && spansOf(full, file).find((s) => Math.min(c.endMs, s.toMs) > Math.max(c.startMs, s.fromMs));
	return x ? fileStart(x) - x.fromMs : 0;
}
/** A moment of an entry in the OBS recording that holds it: [file, time in the file], or null. */
function toObsFile(r, ms) {
	for (const x of obsSpans(withOpen(r))) if (ms >= x.fromMs && ms < x.toMs) return [x.file, fileStart(x) + ms - x.fromMs];
	return null;
}

/** The clip's sound as it plays (the cut-outs left out), as two channels; null when it isn't saved here. */
async function clipSound(r, c) {
	const got = await savedAudio(r.file, c.startMs, c.endMs);
	if (!got) return null;
	const rate = got.sampleRate, n = Math.ceil((keptMs(c) / 1000) * rate);
	const L = new Float32Array(n), R = new Float32Array(n);
	let outMs = 0;
	for (const [a, b] of keptParts(c.startMs, c.endMs, c.skips)) {
		for (const p of got.pieces) {
			const x = Math.max(a, p.atMs), y = Math.min(b, p.atMs + p.durS * 1000);
			if (y <= x) continue;
			const at = Math.round(((outMs + x - a) / 1000) * rate), off = Math.round((p.offsetS + (x - p.atMs) / 1000) * rate), cnt = Math.round(((y - x) / 1000) * rate);
			const l = p.buffer.getChannelData(0), rr = p.buffer.numberOfChannels > 1 ? p.buffer.getChannelData(1) : l;
			for (let i = 0; i < cnt && at + i < n; i++) { L[at + i] = l[off + i] || 0; R[at + i] = rr[off + i] || 0; }
		}
		outMs += b - a;
	}
	return { rate, L, R, ms: keptMs(c) };
}

/** The loudest sample in each 10 ms of two channels. */
function peaksOf(L, R, rate) {
	const step = Math.max(1, Math.round(rate / 100)), n = Math.ceil(L.length / step), out = new Float32Array(n);
	for (let i = 0; i < n; i++) {
		let m = 0;
		for (let j = i * step, e = Math.min(L.length, j + step); j < e; j++) { const v = Math.max(Math.abs(L[j]), Math.abs(R[j])); if (v > m) m = v; }
		out[i] = m;
	}
	return out;
}

/** "0:14.2" */
function shortTime(ms) {
	const t = Math.max(0, Math.round(ms / 100)) / 10, m = Math.floor(t / 60), s = t - m * 60;
	return m + ':' + (s < 10 ? '0' : '') + s.toFixed(1);
}

/**
 * Clip Studio's cutting, as the app's core/Cuts.kt, over a project's parts: { path, fromMs, toMs, fileMs }. A sound project
 * has the path '' (the clip's own sound, in the recording's times); a video project 'v' (the extracted video's own times,
 * fileMs the OBS recording's time of a part's first moment). The project's time is the parts end to end. Pure; every
 * operation that changes nothing gives back the very same list.
 */
const Cuts = {
	MIN_PART: 300, MIN_TOTAL: 1000, MIN_BLOCK: 300,
	len: (p) => p.toMs - p.fromMs,
	total(parts) { return parts.reduce((a, p) => a + p.toMs - p.fromMs, 0); },
	startOf(parts, i) { return parts.slice(0, i).reduce((a, p) => a + p.toMs - p.fromMs, 0); },
	/** [part index, time in its file] at project time [t]; a boundary belongs to the part that starts there */
	at(parts, t) {
		if (!parts.length) return [0, 0];
		let s = 0;
		for (let i = 0; i < parts.length; i++) { const p = parts[i], l = p.toMs - p.fromMs; if (t < s + l) return [i, p.fromMs + Math.max(0, t - s)]; s += l; }
		return [parts.length - 1, parts[parts.length - 1].toMs];
	},
	recStart: (p) => (p.path === '' ? p.fromMs : p.fileMs),
	ranged: (p, from, to) => Object.assign({}, p, { fromMs: from, toMs: to, fileMs: p.fileMs >= 0 ? p.fileMs + (from - p.fromMs) : p.fileMs }),
	/** a sound project's first parts: what the clip keeps, its cut-outs left out */
	ofClip(c) { return keptParts(c.startMs, c.endMs, cleanSkips(c)).map(([a, b]) => ({ path: '', fromMs: a, toMs: b, fileMs: a })); },
	split(parts, t) {
		let s = 0;
		for (let i = 0; i < parts.length; i++) {
			const p = parts[i], d = t - s, l = p.toMs - p.fromMs;
			if (d >= 0 && d < l) {
				if (d < this.MIN_PART || l - d < this.MIN_PART) return parts;
				const cut = p.fromMs + d;
				return parts.slice(0, i).concat([this.ranged(p, p.fromMs, cut), this.ranged(p, cut, p.toMs)], parts.slice(i + 1));
			}
			s += l;
		}
		return parts;
	},
	delete(parts, i) {
		if (i < 0 || i >= parts.length || parts.length <= 1) return parts;
		if (this.total(parts) - this.len(parts[i]) < this.MIN_TOTAL) return parts;
		return parts.filter((_, j) => j !== i);
	},
	cutRange(parts, from, to) {
		const L = this.total(parts), a = Math.max(0, Math.min(L, from)), b = Math.max(0, Math.min(L, to));
		if (b <= a) return parts;
		const out = [];
		let s = 0;
		for (const p of parts) {
			const e = s + this.len(p);
			if (e <= a || s >= b) out.push(p);
			else {
				if (a - s >= this.MIN_PART) out.push(this.ranged(p, p.fromMs, p.fromMs + (a - s)));
				if (e - b >= this.MIN_PART) out.push(this.ranged(p, p.fromMs + (b - s), p.toMs));
			}
			s = e;
		}
		if (!out.length || this.total(out) < this.MIN_TOTAL) return parts;
		return out;
	},
	trimStart(parts, i, toFileMs, fileLen, fileStart = 0) {
		const p = parts[i];
		if (!p) return parts;
		let lo = Math.max(0, fileStart);
		parts.forEach((q, j) => { if (j !== i && q.path === p.path && q.toMs <= p.fromMs) lo = Math.max(lo, q.toMs); });
		if (p.fileMs >= 0) lo = Math.max(lo, p.fromMs - p.fileMs);
		lo = Math.min(lo, p.fromMs);
		let hi = Math.min(p.toMs - this.MIN_PART, p.fromMs + Math.max(0, this.total(parts) - this.MIN_TOTAL));
		if (fileLen > 0) hi = Math.min(hi, fileLen);
		hi = Math.max(hi, p.fromMs);
		const now = Math.round(Math.min(hi, Math.max(lo, toFileMs)));
		if (now === p.fromMs) return parts;
		return parts.map((q, j) => (j === i ? this.ranged(q, now, q.toMs) : q));
	},
	trimEnd(parts, i, toFileMs, fileLen) {
		const p = parts[i];
		if (!p) return parts;
		let hi = fileLen > 0 ? fileLen : Number.MAX_SAFE_INTEGER / 4;
		parts.forEach((q, j) => { if (j !== i && q.path === p.path && q.fromMs >= p.toMs) hi = Math.min(hi, q.fromMs); });
		hi = Math.max(hi, p.toMs);
		const lo = Math.min(Math.max(p.fromMs + this.MIN_PART, p.toMs - Math.max(0, this.total(parts) - this.MIN_TOTAL)), p.toMs);
		const now = Math.round(Math.min(hi, Math.max(lo, toFileMs)));
		if (now === p.toMs) return parts;
		return parts.map((q, j) => (j === i ? Object.assign({}, q, { toMs: now }) : q));
	},
	/** what is left in [now] of project time [from]..[to] of [old]: [first, last] moment kept, or null */
	carrySpan(from, to, old, now) {
		let lo = Infinity, hi = -Infinity, s = 0;
		for (const p of old) {
			const ps = s; s += this.len(p);
			const a = Math.max(from, ps), b = Math.min(to, s);
			if (b <= a) continue;
			const fa = p.fromMs + (a - ps), fb = fa + (b - a);
			let ns = 0;
			for (const q of now) {
				if (q.path === p.path) { const x = Math.max(fa, q.fromMs), y = Math.min(fb, q.toMs); if (y > x) { lo = Math.min(lo, ns + x - q.fromMs); hi = Math.max(hi, ns + y - q.fromMs); } }
				ns += this.len(q);
			}
		}
		return hi > lo ? [lo, hi] : null;
	},
	/** the project time in [now] of the moment at [t] in [old]; null when it went */
	carry(t, old, now) {
		let s = 0;
		for (const p of old) {
			const l = this.len(p);
			if (t >= s && t < s + l) { const ft = p.fromMs + (t - s); let ns = 0; for (const q of now) { if (q.path === p.path && ft >= q.fromMs && ft < q.toMs) return ns + ft - q.fromMs; ns += this.len(q); } return null; }
			s += l;
		}
		return old.length && t >= s ? this.total(now) : null;
	},
	/** words (or photos over a video) after the parts changed: each stays with its moments, shortened or gone with them */
	carryWords(words, old, now) {
		if (old === now) return words;
		const L = this.total(now);
		return words.flatMap((w) => {
			const sp = this.carrySpan(w.fromMs, w.toMs, old, now);
			if (!sp) return [];
			const e = Math.min(sp[1], L);
			if (e - sp[0] < Math.min(this.MIN_BLOCK, w.toMs - w.fromMs)) return [];
			return [sp[0] === w.fromMs && e === w.toMs ? w : Object.assign({}, w, { fromMs: sp[0], toMs: e })];
		});
	},
	carryPhotos(photos, old, now) { return this.carryWords(photos, old, now); },
	/** a sound project's parts for a clip whose sound changed from [o] to [n]: each keeps what the clip still has, by its time in the recording, and gains what it gained */
	rebase(parts, o, n) {
		const kn = keptParts(n.startMs, n.endMs, cleanSkips(n)), ko = keptParts(o.startMs, o.endMs, cleanSkips(o));
		if (JSON.stringify(kn) === JSON.stringify(ko)) return parts;
		const out = [];
		for (const p of parts) {
			const r = this.recStart(p);
			if (r < 0) { out.push(p); continue; }
			for (const [a, b] of kn) { const x = Math.max(a, r), y = Math.min(b, r + this.len(p)); if (y - x >= this.MIN_PART) out.push(this.ranged(p, p.fromMs + (x - r), p.fromMs + (y - r))); }
		}
		if (parts.length && parts.every((p) => p.path === '')) {
			/* what the clip gained, in its place in time */
			const minus = (xs, ys) => xs.flatMap(([a, b]) => { let cur = [[a, b]]; for (const [c, d] of ys) cur = cur.flatMap(([x, y]) => (d <= x || c >= y ? [[x, y]] : [[x, c], [d, y]].filter(([u, v]) => v > u))); return cur; });
			for (const [a, b] of minus(kn, ko)) {
				if (b - a < this.MIN_PART) continue;
				let i = out.findIndex((q) => q.fromMs >= b); if (i < 0) i = out.length;
				const before = out[i - 1], after = out[i];
				let piece = { path: '', fromMs: a, toMs: b, fileMs: a }, at = i;
				if (before && before.toMs === a) { piece = Object.assign(piece, { fromMs: before.fromMs, fileMs: before.fileMs >= 0 ? before.fileMs : before.fromMs }); out.splice(i - 1, 1); at--; }
				if (after && after.fromMs === b) { piece.toMs = after.toMs; out.splice(at, 1); }
				out.splice(at, 0, piece);
			}
			if (!out.length) return this.ofClip(n);
		}
		return out.length ? out : parts;
	},
};

/** The colours drawn into the exported picture that more than one thing uses. */
const INK = { white: '#fff', black: '#000', dark: 'rgb(20,20,24)' };

/**
 * Where Clip Studio's words go on a frame and how they wrap, as the app's core/WordsLayout.kt: the preview, the finished
 * video and the finger all use this. A title is a band near the top, a lower third a band (and a lighter one for its
 * second line) at the lower left, a text a band in the middle. Text wraps to at most 88% of the width and 3 lines, then gets
 * smaller; x, y put the block's middle (shares of the frame; -1 its kind's own place), scale sizes it; nothing goes outside.
 */
const WordsLayout = {
	MAX_SHARE: 0.88, MAX_LINES: 3, MAX_HEIGHT: 0.9, SHRINK: 0.93, SMALLEST: 0.3,
	font: (px, bold) => (bold ? '700 ' : '400 ') + Math.max(1, Math.round(px * 10) / 10) + 'px "Roboto Flex", system-ui, sans-serif',
	/** [b] laid out on a [w]×[h] frame with the 2D context [g] (for measuring): { box, bands: [{ box, lines: [{ text, x, baseline, size, bold }], bg, ink, radius }] } or null */
	layout(b, w, h, g) {
		const u = Math.min(w, h) / 1080, s = Math.max(0.5, Math.min(2, Number.isFinite(b.scale) ? b.scale : 1));
		const [bg, ink] = b.look === 'white' ? [INK.white, INK.dark] : b.look === 'plain' ? [null, INK.white] : ['rgb(0,71,135)', INK.white];
		const specs = (b.kind === 'lower' ? [
			{ text: b.text, size: 46 * u, bold: true, pad: 18 * u, bg, ink, center: false },
			{ text: b.line2 || '', size: 34 * u, bold: false, pad: 18 * u * 0.8, bg: b.look === 'plain' ? null : 'rgba(240,240,240,.92)', ink: b.look === 'plain' ? INK.white : INK.dark, center: false },
		] : b.kind === 'title' ? [{ text: b.text, size: 64 * u, bold: true, pad: 22 * u, bg, ink, center: true }]
			: [{ text: b.text, size: 52 * u, bold: true, pad: 20 * u, bg, ink, center: true }]).filter((x) => String(x.text || '').trim());
		if (!specs.length) return null;
		const m = { width: (t, size, bold) => { g.font = this.font(size, bold); return g.measureText(t).width; }, ascent: (size) => -size * 0.8, descent: (size) => size * 0.25 };
		const gap = 78 * u;
		let k = 1, stacked;
		for (;;) {
			const [bands, fits] = this.stack(specs, s * k, gap, w * this.MAX_SHARE, 8 * u, m, false);
			stacked = bands;
			if (fits && this.bounds(bands).h <= h * this.MAX_HEIGHT) break;
			if (k <= this.SMALLEST) { stacked = this.stack(specs, s * k, gap, w * this.MAX_SHARE, 8 * u, m, true)[0]; break; }
			k = Math.max(this.SMALLEST, k * this.SHRINK);
		}
		const b0 = this.bounds(stacked), lower = b.kind === 'lower', last = stacked[stacked.length - 1].lines.slice(-1)[0];
		let dx = b.x >= 0 ? b.x * w - (b0.l + b0.r) / 2 : lower ? 64 * u : w / 2;
		let dy = b.y >= 0 ? b.y * h - (b0.t + b0.b) / 2
			: lower ? h - 90 * u + (String(b.line2 || '').trim() ? 8 * u : 0) - last.baseline
				: b.kind === 'title' ? 150 * u : h / 2 + 20 * u + (m.ascent(52 * u) + m.descent(52 * u)) / 2 - (b0.t + b0.b) / 2;
		let box = { l: b0.l + dx, t: b0.t + dy, r: b0.r + dx, b: b0.b + dy };
		const bw = box.r - box.l, bh = box.b - box.t;
		dx += bw >= w ? (w - bw) / 2 - box.l : box.l < 0 ? -box.l : box.r > w ? w - box.r : 0;
		dy += bh >= h ? (h - bh) / 2 - box.t : box.t < 0 ? -box.t : box.b > h ? h - box.b : 0;
		box = { l: b0.l + dx, t: b0.t + dy, r: b0.r + dx, b: b0.b + dy };
		return { box, bands: stacked.map((x) => ({ box: { l: x.box.l + dx, t: x.box.t + dy, r: x.box.r + dx, b: x.box.b + dy }, lines: x.lines.map((ln) => Object.assign({}, ln, { x: ln.x + dx, baseline: ln.baseline + dy })), bg: x.bg, ink: x.ink, radius: x.radius })) };
	},
	bounds(bands) { return bands.reduce((a, x) => ({ l: Math.min(a.l, x.box.l), t: Math.min(a.t, x.box.t), r: Math.max(a.r, x.box.r), b: Math.max(a.b, x.box.b), get h() { return this.b - this.t; } }), { l: Infinity, t: Infinity, r: -Infinity, b: -Infinity, get h() { return this.b - this.t; } }); },
	stack(specs, factor, gap, maxBand, radius, m, cut) {
		const bands = [];
		let fits = true, y = 0;
		specs.forEach((sp, i) => {
			const size = sp.size * factor, pad = sp.pad * factor;
			let lines = this.wrap(sp.text, size, sp.bold, maxBand - 2 * pad, m);
			if (lines.length > this.MAX_LINES) {
				fits = false;
				if (cut) { lines = lines.slice(0, this.MAX_LINES); let t = lines[this.MAX_LINES - 1].trimEnd(); while (t && m.width(t + '…', size, sp.bold) > maxBand - 2 * pad) t = t.slice(0, -1); lines[this.MAX_LINES - 1] = t + '…'; }
			}
			const asc = m.ascent(size), desc = m.descent(size), lh = desc - asc;
			const widest = Math.max(...lines.map((t) => m.width(t, size, sp.bold)));
			const left = sp.center ? -widest / 2 : 0;
			const out = lines.map((t, n) => { const lw = m.width(t, size, sp.bold); return { text: t, x: sp.center ? -lw / 2 : 0, baseline: y + n * lh, size, bold: sp.bold }; });
			const lastBase = y + (lines.length - 1) * lh;
			bands.push({ box: { l: left - pad, t: y + asc - pad * 0.6, r: left + widest + pad, b: lastBase + desc + pad * 0.6 }, lines: out, bg: sp.bg, ink: sp.ink, radius });
			if (i < specs.length - 1) y = lastBase + gap * factor;
		});
		return [bands, fits];
	},
	/** [text] in lines no wider than [maxW]: at spaces, and inside a word only when it alone is too wide */
	wrap(text, size, bold, maxW, m) {
		const out = [];
		for (const para of String(text).split('\n')) {
			let cur = '';
			for (let wd of para.split(/[ \t]/).filter(Boolean)) {
				const joined = cur ? cur + ' ' + wd : wd;
				if (m.width(joined, size, bold) <= maxW) { cur = joined; continue; }
				if (cur) { out.push(cur); cur = ''; }
				while (wd.length > 1 && m.width(wd, size, bold) > maxW) { let n = wd.length - 1; while (n > 1 && m.width(wd.slice(0, n), size, bold) > maxW) n--; out.push(wd.slice(0, n)); wd = wd.slice(n); }
				cur = wd;
			}
			out.push(cur);
		}
		while (out.length > 1 && !out[out.length - 1]) out.pop();
		return out;
	},
	/** draws the words showing on a frame; the same for the preview and the finished video */
	draw(g, w, h, words) {
		g.save(); g.textBaseline = 'alphabetic'; g.textAlign = 'left';
		for (const b of words) {
			const L = this.layout(b, w, h, g);
			if (!L) continue;
			for (const band of L.bands) {
				if (band.bg) { g.fillStyle = band.bg; g.beginPath(); if (g.roundRect) g.roundRect(band.box.l, band.box.t, band.box.r - band.box.l, band.box.b - band.box.t, band.radius); else g.rect(band.box.l, band.box.t, band.box.r - band.box.l, band.box.b - band.box.t); g.fill(); }
				g.save();
				if (!band.bg) { g.shadowColor = 'rgba(0,0,0,.8)'; g.shadowBlur = 6 * Math.min(w, h) / 1080; g.shadowOffsetY = 2 * Math.min(w, h) / 1080; }
				g.fillStyle = band.ink;
				for (const ln of band.lines) { g.font = this.font(ln.size, ln.bold); g.fillText(ln.text, ln.x, ln.baseline); }
				g.restore();
			}
		}
		g.restore();
	},
};

/* A project's key: "recording file|clip id" (a video's: the OBS file's) for the one a clip had before it could have
   several, with "|id" after it for each new one. */
const keyClip = (key) => { const a = key.split('|'); return a.length > 2 ? a[a.length - 2] : a[1]; };
const oldKey = (key) => key.split('|').length === 2;
/** The file name Clip Studio first suggests for clip [c]'s export. */
function studioFileName(r, c) {
	const d0 = new Date(r.startedAt || Date.now()), note = clipLabel(c).trim();
	return Studio.fileName((note || clipName(c, r)) + ' ' + d0.getDate() + ' ' + d0.toLocaleString('en-GB', { month: 'short' }));
}
/**
 * Whether project [p] of clip [c] is one the person never changed: opened and left, nothing in it beyond what a new one has.
 * Such a one isn't listed (it isn't deleted either). Anything that can't be told counts as changed.
 */
function neverChanged(p, r, c) {
	const video = p.kind === 'video', note = (c.note || '').trim(), words = p.words || [], parts = p.parts || [];
	if (p.dirty || p.draft || (p.shots || []).length || (p.photos || []).length || p.music || p.cover || p.small) return false;
	if (p.shape !== (video ? null : 'tall') || p.fill === false || p.zoom === false || p.between !== 'dissolve' || p.soundVolume !== 1) return false;
	if (p.fileName !== studioFileName(r, c) || (p.layers || []).map((l) => l.kind).join() !== 'WORDS,PHOTOS,VIDEO,VIDEO_SOUND,MUSIC') return false;
	if (video) return !words.length && (!parts.length || (parts.length === 1 && parts[0].fromMs === 0));
	const span = (list) => JSON.stringify(list.map((x) => (Array.isArray(x) ? x : [x.fromMs, x.toMs])));
	if (span(parts) !== span(keptParts(p.clipStart, p.clipEnd, p.clipSkips || []))) return false;
	/* a sound project starts with the clip's note on the picture */
	if (!note) return !words.length;
	const w = words[0];
	return words.length === 1 && w.kind === 'text' && w.text === note && !w.line2 && w.look === 'plain' && w.fromMs === 0 && w.toMs === Math.min(4000, Cuts.total(parts)) && w.x === -1 && w.y === 0.86 && w.scale === 1;
}

/** Whether a stored project has the shape of one. */
function readable(key, p) {
	const list = (a) => Array.isArray(a) && a.every((x) => x && typeof x === 'object');
	return typeof key === 'string' && key.includes('|') && !!p && typeof p === 'object' && list(p.parts) && list(p.words) && list(p.shots) && list(p.photos);
}
const CHANGED_ELSEWHERE = 'This project was changed in another tab';
const studioNews = window.BroadcastChannel ? new BroadcastChannel('obsd-studio') : null;
if (studioNews) studioNews.onmessage = (e) => {
	const open = Studios.live.get(e.data), list = document.querySelector('dialog.cs-projects');
	if (open) open.look();
	if (list) list.refresh();
	/* one made or deleted there: its ways in come or go here */
	const keys = () => [...Projects.stored.keys()].sort().join('\n'), had = keys();
	Projects.records().then(() => { if (keys() !== had) render(); });
};
/**
 * A journal for the projects, in localStorage, which is written at once, even by a page on its way out. The database isn't:
 * a write reads the record first and puts the new one when that answers, and a page that has gone by then has stored
 * nothing. So each new version is noted here as its write starts, without its pictures and songs (they are in the stored
 * record already, by their ids), and the note goes once the database has committed it. Projects.recover reads the rest.
 * Where localStorage is full or blocked there is no note, and saving is as it would be without one.
 */
const Notes = {
	PRE: 'studioNote:',
	tab: Math.random().toString(36).slice(2),
	n: 0,
	get(key) { const x = store.get(this.PRE + key, null); return x && readable(key, x.p) && Array.isArray(x.base) ? x : null; },
	keys() {
		const pre = 'obsdirector.' + this.PRE, out = [];
		try { for (let i = 0; i < localStorage.length; i++) { const k = localStorage.key(i); if (k.startsWith(pre)) out.push(k.slice(pre.length)); } } catch { /* blocked */ }
		return out;
	},
	/** Notes [p]. [seen]: the versions it may be written over; [had]: it was stored; [name]: as the editor got it. Gives the note's stamp. */
	put(p, { seen = [], had = false, name } = {}) {
		const was = this.get(p.key), mine = was && was.tab === this.tab, stamp = this.tab + ':' + ++this.n;
		const base = [...new Set([...(mine ? [...was.base, was.p.updatedAt] : []), ...seen])].slice(-40);
		let plain;
		try { plain = JSON.parse(JSON.stringify(p, (k, v) => (v instanceof Blob ? { blob: v.size } : v))); } catch { return null; }
		store.set(this.PRE + p.key, { tab: this.tab, stamp, base, had: !!(had || (mine && was.had)), name, p: plain });
		return stamp;
	},
	/** Away with [key]'s note; with [stamp], only if it is still that one. */
	drop(key, stamp) {
		if (stamp !== undefined && (this.get(key) || {}).stamp !== stamp) return;
		try { localStorage.removeItem('obsdirector.' + this.PRE + key); } catch { /* blocked */ }
	},
	/* deleted for good, here or in another tab: no note brings these back */
	goneList: () => { const x = store.get('studioGone', []); return Array.isArray(x) ? x : []; },
	isGone(key) { return this.goneList().includes(key); },
	gone(key, yes) {
		const list = this.goneList(), now = list.filter((k) => k !== key);
		if (yes) now.push(key);
		if (yes || now.length !== list.length) store.set('studioGone', now.slice(-500));
	},
	/**
	 * [note]'s project with its pictures and songs put back from [sources] (stored projects, the newest first). A photo
	 * whose picture was never stored is left out; a song that wasn't gives way to the one stored before it.
	 */
	whole(note, sources) {
		const p = Object.assign({}, note.p), items = sources.flatMap((s) => [...(s.photos || []), ...(s.shots || [])]);
		const back = (list) => list.map((x) => {
			if (!x.blob) return x;
			const had = items.find((y) => String(y.id) === String(x.id) && y.blob instanceof Blob);
			return had ? Object.assign({}, x, { blob: had.blob }) : null;
		}).filter(Boolean);
		p.photos = back(p.photos);
		p.shots = back(p.shots);
		if (p.music && p.music.blob) {
			const songs = sources.map((s) => s.music).filter((m) => m && m.blob instanceof Blob);
			const same = songs.find((m) => m.name === p.music.name && m.blob.size === p.music.blob.blob);
			p.music = same ? Object.assign({}, p.music, { blob: same.blob }) : songs[0] || null;
		}
		if (p.cover && !String(p.cover).startsWith('at:') && ![...p.photos, ...p.shots].some((x) => x.id === p.cover)) p.cover = '';
		return p;
	},
};

/**
 * Clip Studio's projects, kept in this browser (the 'studio' store, as the app's StudioProjects): one record per project,
 * { job: key (keyClip), v: 2, p: project } with the photos and the song as blobs. A clip has any number. Records of the
 * older video studio ({ job: job id, words, photos }) are a video's project too, while it has no other. Where a sound
 * project has their key (a recording that is its own OBS file), they are a project of their own, under "file|clip id|job id".
 */
const Projects = {
	dirty: new Set(),
	/** projects whose last write didn't work, by key: still what is opened, until one does or the page closes */
	unsaved: new Map(),
	writes: new Map(),
	/** writes of this page not finished yet, by key; and the version of each the database is known to hold */
	flying: new Map(),
	sure: new Map(),
	/** what the database holds, by key, as last read or written: for the keys that ask at once (hasProjects) */
	stored: new Map(),
	async get(key) {
		const db = await idb.open();
		if (!db || !db.objectStoreNames.contains('studio')) return null;
		return new Promise((res) => { try { const q = db.transaction('studio').objectStore('studio').get(key); q.onsuccess = () => res(q.result || null); q.onerror = () => res(null); } catch { res(null); } });
	},
	/* A copy waiting to be written is looked for before the stored one is read and again after: one written in between is in
	   one of the two. It counts while it is the newer: never over something stored since. */
	async load(key) {
		if (this.noted(key)) await this.recover(key);
		const before = this.unsaved.get(key), x = await this.get(key), now = this.unsaved.get(key);
		const stored = x && x.v === 2 && x.p ? x.p : null, waiting = now || before;
		if (stored) this.sure.set(key, stored.updatedAt);
		return waiting && (!stored || waiting.updatedAt > stored.updatedAt || (now && waiting.updatedAt === stored.updatedAt)) ? waiting : stored;
	},
	/** Whether [key] has a note that no write of this page is about to take away. */
	noted(key) {
		const x = Notes.get(key);
		return !!x && !(x.tab === Notes.tab && this.flying.get(key));
	},
	/**
	 * The note of [key] is written to the database and taken away: unless the project was deleted, its clip is gone, or what
	 * is stored was written by someone who hadn't been seen (that one stays). One that can't be written waits as any
	 * write that didn't work does.
	 */
	async recover(key) {
		if (this.letGo(key)) return;
		const note = Notes.get(key);
		if (!note) return Notes.drop(key);
		if ((recordings.length && !recordings.some((r) => (r.clips || []).some((c) => c.id === keyClip(key))))) return Notes.drop(key);
		/* a video project made from the older studio's records, not stored yet: their pictures are there */
		const older = note.p.photos.some((x) => x.blob) ? (await this.records()).filter((x) => x.v !== 2 && Array.isArray(x.photos)) : [];
		let next = null, theirs = false;
		const ok = await this.write(key, (cur) => {
			/* written by someone who never saw this: that one stays, and it is said, as an open editor says it */
			theirs = !!cur && cur.updatedAt !== note.p.updatedAt && !note.base.includes(cur.updatedAt);
			if (cur ? theirs || note.p.updatedAt < cur.updatedAt : note.had) return null;
			if (!cur && Notes.isGone(key)) return null;
			next = Notes.whole(note, cur ? [cur, ...older] : older);
			/* a name given elsewhere since stays, as in save */
			if (cur && cur.name && note.name !== undefined && next.name === note.name) next.name = cur.name;
			return next;
		});
		if (next && next.dirty) this.dirty.add(key);
		if (ok && theirs) toast(CHANGED_ELSEWHERE);
		if (ok) {
			Notes.drop(key, note.stamp);
			const held = this.unsaved.get(key);
			if (next && held && held.updatedAt <= next.updatedAt) this.unsaved.delete(key);
			if (next) this.tell(key);
		} else if (next && !this.unsaved.has(key)) this.unsaved.set(key, next);
	},
	/** Whether [key] was deleted for good, here or in another tab: then what still waits to be written of it is let go. */
	letGo(key) {
		if (!this.gone.has(key) && !Notes.isGone(key)) return false;
		this.unsaved.delete(key);
		this.dirty.delete(key);
		Notes.drop(key);
		return true;
	},
	/** The versions (updatedAt) an editor opening [p] has: its own, and the stored one under a write that didn't work. */
	async versions(key, p) {
		if (!p) return [];
		const x = this.unsaved.has(key) ? await this.get(key) : null;
		return [p.updatedAt, ...(x && x.p ? [x.p.updatedAt] : [])];
	},
	/**
	 * The record of [key] read and written in one transaction: [fn] gets the project stored now (null: none that can be
	 * read) and gives what to store, or null to leave it. true when that is done; a write that fails leaves what was there.
	 */
	async write(key, fn) {
		this.flying.set(key, (this.flying.get(key) || 0) + 1);
		const done = (ok) => { this.flying.set(key, this.flying.get(key) - 1); return ok; };
		/* with the database open already, the transaction starts at once */
		const db = idb.db || (await idb.open());
		if (!db || !db.objectStoreNames.contains('studio')) return done(false);
		return new Promise((res) => {
			let put = null;
			try {
				const tx = db.transaction('studio', 'readwrite'), store = tx.objectStore('studio');
				/* the write is in, and is answered for, whatever becomes of the bookkeeping */
				tx.oncomplete = () => { try { if (put) { this.sure.set(key, put.updatedAt); this.stored.set(key, { job: key, v: 2, p: put }); Notes.gone(key, false); } } finally { res(true); } };
				tx.onerror = tx.onabort = () => res(false);
				const had = store.get(key);
				had.onsuccess = () => {
					try {
						const next = fn(had.result && had.result.v === 2 && had.result.p ? had.result.p : null);
						if (next) { store.put({ job: key, v: 2, at: Date.now(), p: next }); put = next; }
						if (tx.commit) tx.commit();
					} catch { try { tx.abort(); } catch { res(false); } }
				};
			} catch { res(false); }
		}).then(done);
	},
	/** Other tabs hear of a write. */
	tell(key) { if (studioNews) studioNews.postMessage(key); },
	/**
	 * The editor's whole project. [seen]: the versions (updatedAt) of it this editor has read or written; a stored one that
	 * is none of them was written elsewhere since, and stays: { theirs }. [had]: it was stored when last seen, so finding
	 * none means it was deleted: { deleted }. [name]: the name as this editor got it; unchanged here, a new one stored
	 * meanwhile is kept. Otherwise { ok }. Never rejects.
	 */
	async save(p, { seen, had, name } = {}) {
		if (this.gone.has(p.key)) return { ok: true, deleted: true };
		if (p.dirty) this.dirty.add(p.key); else this.dirty.delete(p.key);
		/* noted first, before anything is waited for; a version the database has (the playhead alone moved) needs none */
		const note = this.sure.get(p.key) === p.updatedAt ? null : Notes.put(p, { seen: seen ? [...seen] : [], had, name });
		const n = (this.writes.get(p.key) || 0) + 1;
		this.writes.set(p.key, n);
		let theirs = null, deleted = false, out = p;
		const ok = await this.write(p.key, (cur) => {
			/* the same version as this one isn't someone else's: its note may have been written before it */
			if (seen && cur && cur.updatedAt !== p.updatedAt && !seen.has(cur.updatedAt)) { theirs = cur; return null; }
			if (had && !cur) { deleted = true; return null; }
			out = cur && name !== undefined && p.name === name && cur.name ? Object.assign({}, p, { name: cur.name }) : p;
			if (seen) seen.add(out.updatedAt);
			return out;
		});
		if (note && (ok || theirs || deleted)) Notes.drop(p.key, note);
		if (theirs || deleted) return { ok: true, theirs, deleted };
		/* only the newest write of a project has the say */
		if (this.writes.get(p.key) === n) { if (ok) this.unsaved.delete(p.key); else this.unsaved.set(p.key, out); }
		if (ok) this.tell(p.key);
		return { ok };
	},
	/** One change made to the project as it is stored now ([fn] as write's): nothing else of it is touched. */
	async patch(key, fn) {
		if (this.letGo(key)) return true;
		if (this.noted(key)) await this.recover(key);
		let next = null, note = null;
		const ok = await this.write(key, (cur) => {
			const held = this.unsaved.get(key);
			/* deleted in another tab while the database was being asked */
			if (!cur && this.letGo(key)) return (next = null);
			next = fn(held && (!cur || held.updatedAt >= cur.updatedAt) ? held : cur);
			if (next) note = Notes.put(Object.assign({}, next, { key }), { seen: cur ? [cur.updatedAt] : [], had: !!cur });
			return next;
		});
		if (ok && note) Notes.drop(key, note);
		if (next) {
			if (ok) { this.unsaved.delete(key); this.tell(key); } else this.unsaved.set(key, next);
			if (next.dirty) this.dirty.add(key);
		}
		return ok;
	},
	/** What couldn't be written is tried again; never over a newer one. */
	retry() {
		for (const [key, p] of this.unsaved) this.patch(key, (cur) => (cur && cur.updatedAt > p.updatedAt ? null : p)).then((ok) => { if (ok) this.unsaved.delete(key); });
	},
	/** Every project's note recovered, then every record. */
	async all() {
		for (const key of Notes.keys()) if (this.noted(key) || !Notes.get(key)) await this.recover(key);
		return this.records();
	},
	async records() {
		const db = await idb.open();
		if (!db || !db.objectStoreNames.contains('studio')) return [];
		const ask = (make) => new Promise((res) => { try { const q = make(db.transaction('studio').objectStore('studio')); q.onsuccess = () => res(q.result); q.onerror = (e) => { e.preventDefault(); res(undefined); }; } catch { res(undefined); } });
		let out = await ask((store) => store.getAll());
		if (!out) {
			/* one record that can't be read fails them all together: then one at a time, leaving that one where it is */
			out = [];
			for (const key of (await ask((store) => store.getAllKeys())) || []) { const x = await ask((store) => store.get(key)); if (x) out.push(x); }
		}
		this.stored = new Map(out.map((x) => [x.job, x]));
		return out;
	},
	async delete(key) {
		Notes.gone(key, true);
		Notes.drop(key);
		this.sure.delete(key);
		this.dirty.delete(key);
		this.unsaved.delete(key);
		const db = await idb.open();
		if (!db || !db.objectStoreNames.contains('studio')) return;
		await new Promise((res) => { try { const tx = db.transaction('studio', 'readwrite'); tx.objectStore('studio').delete(key); tx.oncomplete = () => { this.stored.delete(key); res(); }; tx.onerror = tx.onabort = () => res(); } catch { res(); } });
		this.tell(key);
	},
	/** deleted, while Undo is still offered; and deleted for good, which nothing brings back */
	hidden: new Set(),
	gone: new Set(),
	/** The projects of [records] by key, with those still waiting to be written ([before]: as they waited before the read). */
	kept(records, before = []) {
		const kept = new Map();
		for (const x of records) if (x.v === 2 && readable(x.job, x.p)) kept.set(x.job, x.p);
		for (const [key, p] of before) if (!this.gone.has(key) && (!kept.has(key) || p.updatedAt > kept.get(key).updatedAt)) kept.set(key, p);
		for (const [key, p] of this.unsaved) if (!kept.has(key) || p.updatedAt >= kept.get(key).updatedAt) kept.set(key, p);
		return kept;
	},
	/** Clip [c]'s projects out of [kept] and the older video studio's among [records], by key. Nothing is written. */
	entries(r, c, kept, records) {
		const entries = new Map();
		for (const [key, p] of kept) if (keyClip(key) === c.id && !(oldKey(key) && !p.name && neverChanged(p, r, c))) entries.set(key, { key, p, older: [] });
		const old = [], count = new Map(), listed = new Set(entries.keys());
		for (const x of records) {
			if (x.v === 2 || !Array.isArray(x.words) || !Array.isArray(x.photos) || !(x.words.length || x.photos.length)) continue;
			const j = booth.jobs.find((y) => y.id === x.job && y.clipId === c.id);
			if (!j) continue;
			const base = j.file + '|' + c.id;
			old.push({ x, base });
			count.set(base, (count.get(base) || 0) + 1);
		}
		for (const { x, base } of old) {
			/* their key is their own, and stays it once saved: beside a sound project, which never hides them or takes them
			   with it, and each of several, unless a video project under the clip's old key has taken them in */
			const own = base + '|' + x.job, there = kept.get(base);
			const apart = (there && there.kind !== 'video') || (count.get(base) > 1 && !listed.has(base));
			const key = kept.has(own) || apart ? own : base;
			if (kept.has(key) && !entries.has(key)) continue;
			const e = entries.get(key) || { key, older: [], p: null };
			e.older.push(x);
			if (!kept.has(key) && (!e.p || x.at > e.p.updatedAt)) e.p = { kind: 'video', name: x.name, updatedAt: x.at || 0, parts: [], words: x.words || [], shots: [], photos: x.photos || [], cover: '' };
			entries.set(key, e);
		}
		return entries;
	},
	/** The clips of this browser with projects to open, [recording, clip, how many]: from memory, at once. */
	clips(only) {
		const records = [...this.stored.values()], kept = this.kept(records), out = [];
		for (const r of recordings) for (const c of r.clips || []) {
			if (only && c.id !== only) continue;
			const n = [...this.entries(r, c, kept, records).keys()].filter((key) => !this.hidden.has(key)).length;
			if (n) out.push([r, c, n]);
		}
		return out;
	},
	/**
	 * Clip [c]'s projects, the one worked on last first: { list: [{ key, p, older: the older video studio's records it
	 * has }] }. One kept before projects had names gets one here, the oldest first.
	 */
	async forClip(r, c) {
		/* as load does: the waiting ones before and after, or one written while the others are read is in neither */
		const before = new Map(this.unsaved), all = await this.all();
		const list = [...this.entries(r, c, this.kept(all, before), all).values()];
		let top = 0;
		for (const e of list) { const n = /^Project (\d+)$/.exec(e.p.name || ''); if (n) top = Math.max(top, +n[1]); }
		for (const e of list.filter((x) => !x.p.name).sort((a, b) => (a.p.updatedAt || 0) - (b.p.updatedAt || 0))) await this.rename(e, 'Project ' + ++top, true);
		list.sort((a, b) => (b.p.updatedAt || 0) - (a.p.updatedAt || 0));
		return { list: list.filter((e) => !this.hidden.has(e.key)) };
	},
	/** Gives [e] (of forClip) the name [name]; only the name (and when it was made, if it didn't say) is added to what is
	 * stored now. [unnamed]: only if it still has none. false when it couldn't be written. */
	async rename(e, name, unnamed = false) {
		e.p.name = name;
		/* only what the older video studio kept (no key of its own): the name goes on those records */
		if (!e.p.key) {
			const db = await idb.open();
			if (!db) return false;
			const tx = db.transaction('studio', 'readwrite'), store = tx.objectStore('studio');
			for (const old of e.older) { const q = store.get(old.job); q.onsuccess = () => { if (q.result && !(unnamed && q.result.name)) store.put(Object.assign(q.result, { name })); }; }
			return new Promise((res) => { tx.oncomplete = () => res(true); tx.onerror = tx.onabort = () => res(false); });
		}
		/* a name the person gave is noted at once, as the editor's work is */
		if (!unnamed) Notes.put(Object.assign({}, e.p, { key: e.key }), { seen: [e.p.updatedAt], had: true });
		return this.patch(e.key, (p) => {
			if (!p) return null;
			if (unnamed && p.name) { e.p.name = p.name; return null; }
			return Object.assign({}, p, { name, createdAt: p.createdAt || p.updatedAt || Date.now(), clip: p.clip || keyClip(e.key) });
		});
	},
	/**
	 * The names of the projects that would go with the clips of [pairs] ([recording, clip]), the one worked on last first:
	 * those each clip's Clip Studio lists. Nothing is written.
	 */
	async going(pairs) {
		if (!pairs.length) return [];
		const before = new Map(this.unsaved), all = await this.all(), kept = new Map(), of = new Map(pairs.map((x) => [x[1].id, x])), found = new Map();
		for (const x of all) if (x.v === 2 && readable(x.job, x.p)) kept.set(x.job, x.p);
		for (const [key, p] of [...before, ...this.unsaved]) if (!this.gone.has(key) && (!kept.has(key) || p.updatedAt >= kept.get(key).updatedAt)) kept.set(key, p);
		for (const [key, p] of kept) {
			const x = of.get(keyClip(key));
			if (x && !this.hidden.has(key) && !(oldKey(key) && !p.name && neverChanged(p, x[0], x[1]))) found.set(key, { name: p.name, at: p.updatedAt || p.createdAt || 0 });
		}
		/* the older video studio's work, where its video says whose it is */
		for (const x of all) {
			if (x.v === 2 || !Array.isArray(x.words) || !Array.isArray(x.photos) || !(x.words.length || x.photos.length)) continue;
			const j = booth.jobs.find((y) => y.id === x.job && of.has(y.clipId));
			if (j && !found.has(j.file + '|' + j.clipId) && !this.hidden.has(j.file + '|' + j.clipId)) found.set(j.file + '|' + j.clipId + '|' + x.job, { name: x.name, at: x.at || 0 });
		}
		let n = 0;
		return [...found.values()].sort((a, b) => b.at - a.at).map((p) => p.name || 'Project ' + ++n);
	},
	/** It and what it was made from go. */
	async drop(e) {
		this.gone.add(e.key);
		Notes.gone(e.key, true);
		Notes.drop(e.key);
		Drafts.clear(e.key);
		for (const x of e.older) await this.delete(x.job);
		await this.delete(e.key);
	},
	/** at start: which projects have changes not yet exported, and away with the projects of clips that no longer exist */
	async start() {
		const clips = new Set();
		for (const r of recordings) for (const c of r.clips || []) clips.add(c.id);
		for (const x of await this.all()) {
			/* one that can't be read is left alone: it isn't known what it is */
			if (x.v !== 2 || !readable(x.job, x.p)) continue;
			if (recordings.length && !clips.has(keyClip(x.job))) { await this.delete(x.job); continue; }
			if (x.p.dirty) this.dirty.add(x.job);
		}
	},
};

/** Whether clip [c] has a project here: Clip Studio is leaving the browser, and only then is there a way in. */
const hasProjects = (c) => Projects.clips(c.id).length > 0;

/** Words still being typed, by project key: written with every key, which a page on its way out can still do. */
const Drafts = {
	/** what is stored, when it has the shape of the list; anything else counts as none */
	all() { const x = store.get('studioDrafts', {}); return x && typeof x === 'object' && !Array.isArray(x) ? x : {}; },
	/** the draft; null: thrown away, whatever the project still says; undefined: nothing noted here */
	get(key) {
		const d = this.all()[key];
		return d === null || (d && d.word && typeof d.word === 'object') ? d : undefined;
	},
	set(key, draft) {
		const all = this.all();
		all[key] = draft;
		store.set('studioDrafts', all);
	},
	/** the project says it itself again */
	clear(key) {
		const all = this.all();
		if (!(key in all)) return;
		delete all[key];
		store.set('studioDrafts', all);
	},
};
/** The editor open on each project, and additions that come when a project's editor may have closed (a photo or a song
 * still being read): into the editor that is open on it now, else into what is stored. */
const Studios = {
	live: new Map(), changed: new Map(),
	/** [fn] (the project before, giving the project after) lands in [key]; [last]() is the project as its editor left it, for one not stored */
	async land(key, fn, last) {
		const open = this.live.get(key);
		if (open) return open.apply(fn);
		this.changed.set(key, (this.changed.get(key) || 0) + 1);
		/* in one transaction with the newest stored: nothing written meanwhile is lost */
		const ok = await Projects.patch(key, (stored) => {
			const p = stored || last();
			if (!p) return null;
			const next = fn(p);
			return !next || next === p ? null : Object.assign({}, next, { key, dirty: true, updatedAt: Date.now() });
		});
		if (!ok) toast(NOT_SAVED);
		const list = document.querySelector('dialog.cs-projects');
		if (list) list.refresh();
	},
	/** The stored project, read again if something landed in it while it was being read. */
	async read(key) {
		for (;;) {
			const n = this.changed.get(key) || 0, p = await Projects.load(key);
			if (n === (this.changed.get(key) || 0)) return p;
		}
	},
};
const NOT_SAVED = 'Your work couldn’t be saved. Free up some space, then change something to try again.';

/* Track subject: the finder and the maths (track.js) are fetched only when first wanted. */
let trackScript = null;
function loadTracking() {
	if (window.SubjectTrack) return Promise.resolve();
	if (!trackScript) trackScript = new Promise((ok, no) => { const el = h('script', { src: 'track.js' }); el.onload = () => ok(); el.onerror = () => { trackScript = null; el.remove(); no(new Error('track.js')); }; document.head.append(el); });
	return trackScript;
}
const NOBODY = 'No person found in this video. The middle is shown.';
const NOTHING_TO_FOLLOW = 'The whole picture shows, so there is nothing to follow. Choose another shape, or Fill.';
const CANT_TRACK = 'Subject tracking can’t run in this browser.';
const LOOK_FAILED = 'Subject tracking couldn’t look through this video. The middle is shown.';

/**
 * Clip Studio: one editor for a clip's sound (photos and words over it, music under it) and for its extracted video
 * (words and photos over it), in the grammar every editor has: edTop, the picture, edTransport, the timeline, a row of
 * tools and edTabs. [o]: { kind: 'sound', sound } (sound: the clip's saved audio, savedAudio's answer, from [o.loadA] to
 * [o.loadB] of the recording) or { kind: 'video', job, file, src } (the video from the PC). [saved]: the project kept in
 * this browser, or null. Everything is kept as it changes (Projects); leaving never asks. The dialog is its own, not
 * rebuilt by render(); its gestures keep their state on S and come through Drag, so its own repaints never drop them.
 */
function clipStudio(r, c, o, saved, cat) {
	const video = o.kind === 'video', key = o.key;
	const LAYERS = { WORDS: { label: 'Words layer', icon: 'text', h: 30 }, PHOTOS: { label: 'Photos layer', icon: 'photo', h: 52 }, VIDEO: { label: 'Video layer', icon: 'film', h: 52 }, VIDEO_SOUND: { label: 'Clip sound layer', icon: 'peak', h: 44 }, MUSIC: { label: 'Music layer', icon: 'music', h: 36 } };
	const note = (c.note || '').trim();
	const fresh = (parts) => ({
		key, kind: o.kind, clipStart: c.startMs, clipEnd: c.endMs, clipSkips: cleanSkips(c).map((k) => k.slice()), parts,
		/* a sound project starts with the clip's note low on the picture for its first 4 s */
		words: !video && note ? [{ id: newId(), kind: 'text', text: note, line2: '', look: 'plain', fromMs: 0, toMs: Math.min(4000, Cuts.total(parts)), x: -1, y: 0.86, scale: 1 }] : [],
		shots: [], photos: [], music: null, shape: video ? null : 'tall', fill: true, zoom: true, between: 'dissolve', soundVolume: 1, cover: '',
		/* Track subject: where the shape cuts the picture, the crop follows a person; [follows]: people chosen by a tap */
		track: false, follows: [],
		layers: ['WORDS', 'PHOTOS', 'VIDEO', 'VIDEO_SOUND', 'MUSIC'].map((kind, i) => ({ id: i + 1, kind })),
		fileName: studioFileName(r, c), small: false, playheadMs: 0, tab: 'picture', pps: 0, dirty: false,
		name: o.name || 'Project 1', clip: c.id, createdAt: Date.now(), updatedAt: Date.now(),
	});
	const S = { t: 0, playing: false, tab: Studio.cats.some((x) => x[0] === cat) ? cat : 'picture', pptr: {}, sel: null, pps: 0, autoFit: true, slider: null, mark: null, sheet: null, exporting: null, made: null, full: false, saving: false, g: null, pg: null, ptr: {}, guide: null, vlen: 0, frames: [], fetching: false, loadingMusic: false };

	/* ---------- the project, with undo and redo (as the app's StudioEditor): one step per change or finished gesture */
	const E = { p: null, back: [], fwd: [], start: null };
	const same = (a, b) => JSON.stringify(Object.assign({}, a, { playheadMs: 0, fileName: '', dirty: false, updatedAt: 0 }), (k, v) => (v instanceof Blob ? v.size + v.type : v)) ===
		JSON.stringify(Object.assign({}, b, { playheadMs: 0, fileName: '', dirty: false, updatedAt: 0 }), (k, v) => (v instanceof Blob ? v.size + v.type : v));
	const stamp = (p) => Object.assign({}, p, { dirty: true, updatedAt: Date.now() });
	/** what Undo, Redo and Start again never change */
	const own = () => ({ fileName: E.p.fileName, name: E.p.name, createdAt: E.p.createdAt });
	const push = (stack, p) => { stack.push(p); if (stack.length > 100) stack.shift(); };
	/** one undoable step: [fn] gets the project and gives the next; inside a gesture it is part of the gesture */
	const edit = (fn) => {
		if (E.start) return drag(fn);
		const next = fn(E.p);
		if (!next || same(next, E.p)) return;
		push(E.back, E.p); E.fwd = []; E.p = stamp(next); S.edited = true; changed();
	};
	const begin = () => { if (!E.start) E.start = E.p; };
	const drag = (fn) => { begin(); const next = fn(E.p); if (next && !same(next, E.p)) { E.p = stamp(next); S.edited = true; keep(); } };
	const commit = () => { const s0 = E.start; if (!s0) return; E.start = null; if (!same(s0, E.p)) { push(E.back, s0); E.fwd = []; } changed(); };
	const cancel = () => { const s0 = E.start; if (!s0) return; E.start = null; E.p = s0; changed(); };
	const undo = () => { commit(); const b = E.back.pop(); if (!b) return; push(E.fwd, E.p); E.p = stamp(Object.assign({}, b, own())); S.sel = null; S.mark = null; S.slider = null; changed(); toast('Undone'); };
	const redo = () => { commit(); const f = E.fwd.pop(); if (!f) return; push(E.back, E.p); E.p = stamp(Object.assign({}, f, own())); S.sel = null; S.mark = null; S.slider = null; changed(); toast('Redone'); };
	/* kept by itself: at once after a change, half a second behind a finger still moving, when the app is left and on the way
	   out. A write that fails is said once, and tried again with the next change and on leaving. */
	let keepTimer = 0;
	/* a new project is kept from its first change: opened and left, it isn't */
	const bare = (p) => JSON.stringify(Object.assign({}, p, { playheadMs: 0, tab: '', pps: 0, dirty: false, updatedAt: 0, createdAt: 0 }), (k, v) => (v instanceof Blob ? v.size + v.type : v));
	const unchanged = () => !!S.born && bare(E.p) === bare(S.born);
	const keepNow = () => {
		clearTimeout(keepTimer); keepTimer = 0;
		if (!S.written && unchanged() && !S.draft) { S.saving = false; if (dlg.isConnected) paintTop(); return Promise.resolve(); }
		S.written = true;
		const sent = E.p.name;
		return Projects.save(Object.assign({}, E.p, { playheadMs: Math.round(S.t), tab: S.tab, pps: S.autoFit ? 0 : S.pps }, S.draft ? { draft: S.draft } : {}), { seen: S.seen, had: S.had, name: S.name }).then(({ ok, theirs, deleted }) => {
			if (ok && !theirs && !deleted) { S.had = true; S.name = sent; if (!S.draft) Drafts.clear(key); }
			if (deleted) { if (!S.deleted) toast('This project was deleted in another tab'); S.deleted = true; return; }
			if (theirs) return load(theirs);
			if (!ok && !S.failed) toast(NOT_SAVED);
			S.failed = !ok;
			if (!keepTimer) S.saving = false;
			if (dlg.isConnected) paintTop();
		});
	};
	/* written by another tab since: that one stays and is shown here; what this editor had is one Undo away */
	const load = (p) => {
		S.saving = false;
		if (!S.seen.has(p.updatedAt)) {
			S.seen.add(p.updatedAt);
			if (S.g) clearTimeout(S.g.hold);
			if (S.g || S.pg) Drag.stop();
			S.g = null; S.pg = null; S.ptr = {}; S.pptr = {}; E.start = null;
			if (S.edited) { push(E.back, E.p); E.fwd = []; }
			E.p = Object.assign(fresh(p.parts), p, { key });
			delete E.p.draft;
			S.name = p.name; S.had = true; S.born = null;
			S.sel = null; S.mark = null; S.slider = null;
			S.t = Math.min(S.t, total());
			toast(CHANGED_ELSEWHERE);
			if (E.p.music && E.p.music.blob) openSong(E.p.music.blob, true).then((ok) => { S.songBad = !ok; paint(); });
			reDuck();
		}
		if (dlg.isConnected) paint();
	};
	const keep = () => { S.saving = true; clearTimeout(keepTimer); keepTimer = setTimeout(keepNow, 400); };
	const changed = () => { const L = total(); if (S.t > L) S.t = L; reDuck(); keepNow(); paint(); };
	const P = () => E.p;
	const total = () => Math.max(1, Cuts.total(E.p.parts));
	const layerOf = (kind) => E.p.layers.find((l) => l.kind === kind);

	/* ---------- the media: pictures from their blobs, kept until Clip Studio closes (undo may want them back) */
	const media = new Map();
	const imgOf = (blob) => {
		if (!blob) return null;
		let m = media.get(blob);
		if (!m) { m = { url: URL.createObjectURL(blob), img: null }; media.set(blob, m); const im = new Image(); im.onload = () => { m.img = im; if (dlg.isConnected) { frame(); paintTl(); } }; im.src = m.url; }
		return m.img;
	};
	const urlOf = (blob) => (imgOf(blob), media.get(blob).url);
	const loadImage = (url) => new Promise((ok) => { const im = new Image(); im.onload = () => ok(im); im.onerror = () => ok(null); im.src = url; });
	/** photos from this computer (or the recording) as blobs, smaller than 1920 on their long side, as the app keeps them */
	async function asBlob(fileOrUrl) {
		const url = typeof fileOrUrl === 'string' ? fileOrUrl : URL.createObjectURL(fileOrUrl), im = await loadImage(url);
		if (typeof fileOrUrl !== 'string') URL.revokeObjectURL(url);
		if (!im) return null;
		try {
			const k = Math.min(1, 1920 / Math.max(im.naturalWidth, im.naturalHeight)), cv = h('canvas', { width: Math.round(im.naturalWidth * k), height: Math.round(im.naturalHeight * k) });
			cv.getContext('2d').drawImage(im, 0, 0, cv.width, cv.height);
			return await new Promise((ok) => cv.toBlob((b) => ok(b), 'image/jpeg', 0.9));
		} catch { return null; }
	}

	/* ---------- sound */
	const ac = new (window.AudioContext || window.webkitAudioContext)();
	const soundGain = ac.createGain(); soundGain.connect(ac.destination);
	let vid = null, vidNode = null, sources = [], clock = null, duck = new Float32Array(0), musicBuf = null;
	/* the clip's loudness each 10 ms over the sound read (sound projects), for the waves and lowering the music for speech */
	const env = !video ? (() => { const a = o.loadA, n = Math.ceil((o.loadB - a) / 10), out = new Float32Array(n); for (const pc of o.sound.pieces) { const d0c = pc.buffer.getChannelData(0), rate = pc.buffer.sampleRate; for (let i = Math.max(0, Math.floor((pc.atMs - a) / 10)); i < n; i++) { const t0 = a + i * 10; if (t0 >= pc.atMs + pc.durS * 1000) break; const s0 = Math.floor((pc.offsetS + (t0 - pc.atMs) / 1000) * rate), s1 = Math.min(d0c.length, s0 + Math.ceil(rate / 100)); let m = 0; for (let j = Math.max(0, s0); j < s1; j++) { const v = Math.abs(d0c[j]); if (v > m) m = v; } out[i] = Math.max(out[i], m); } } return out; })() : null;
	const envAt = (ms) => (env ? env[Math.max(0, Math.min(env.length - 1, Math.floor((ms - o.loadA) / 10)))] || 0 : 0);
	/** the clip's loudness along the project's time, each 10 ms */
	const projPeaks = () => { if (!env) return new Float32Array(0); const L = total(), out = new Float32Array(Math.ceil(L / 10)); let s = 0; for (const p of E.p.parts) { for (let t = 0; t < p.toMs - p.fromMs; t += 10) out[Math.floor((s + t) / 10)] = envAt(p.fromMs + t); s += p.toMs - p.fromMs; } return out; };
	function reDuck() { duck = Studio.duckCurve(projPeaks()); }
	/** the clip's sound from project time [fromT] on, each part straight after the one before, into [dest] */
	function scheduleSound(dest, fromT, t0) {
		let when = t0, s = 0;
		for (const p of E.p.parts) {
			const l = p.toMs - p.fromMs, e = s + l;
			if (e > fromT) {
				const a = p.fromMs + Math.max(0, fromT - s);
				for (const pc of o.sound.pieces) {
					const x = Math.max(a, pc.atMs), y = Math.min(p.toMs, pc.atMs + pc.durS * 1000);
					if (y <= x) continue;
					const src = ac.createBufferSource(); src.buffer = pc.buffer; src.connect(dest);
					src.start(when + (x - a) / 1000, pc.offsetS + (x - pc.atMs) / 1000, (y - x) / 1000); sources.push(src);
				}
				when += (p.toMs - a) / 1000;
			}
			s = e;
		}
	}
	function scheduleMusic(dest, fromT, t0) {
		const m = E.p.music;
		if (!m || !musicBuf) return;
		const rest = (total() - fromT) / 1000, s = ac.createBufferSource(), gain = ac.createGain();
		s.buffer = musicBuf; s.connect(gain); gain.connect(dest);
		const n = Math.max(2, Math.ceil(rest * 50)), curve = new Float32Array(n);
		for (let i = 0; i < n; i++) curve[i] = Studio.musicGain(m, duck, fromT + (i / (n - 1)) * rest * 1000, total());
		gain.gain.setValueAtTime(curve[0], t0);
		try { gain.gain.setValueCurveAtTime(curve, t0, Math.max(0.05, rest)); } catch { gain.gain.value = curve[0]; }
		const off = (m.startMs + fromT) / 1000;
		if (off < musicBuf.duration) { s.start(t0, off, Math.min(rest, musicBuf.duration - off)); sources.push(s); }
	}
	const stopSources = () => { for (const s of sources) { try { s.stop(); } catch { /* done */ } } sources = []; };
	const nowT = () => (clock ? Math.max(clock.base, clock.base + (ac.currentTime - clock.at) * 1000) : S.t);
	/** the video's part [i] from its time [ft], for the playhead to follow */
	const vidAt = (t) => { const [i, ft] = Cuts.at(E.p.parts, t); S.pi = i; if (vid) vid.currentTime = ft / 1000; };
	/* paused from outside: shown paused where it was; if the browser lets it go on, it does */
	const taken = () => { if (!S.playing) return; stopPlay(); S.outside = true; };
	const holder = { paused: taken, resumed: () => heard(ac, () => { if (S.outside) play(); }) };
	ac.onstatechange = () => { if (ac.state !== 'running' && !S.exporting) taken(); };
	function play() {
		if (S.playing) return;
		if (S.t >= total() - 50) S.t = 0;
		S.outside = false;
		studioNow = { name: shortName(c), playing: () => S.playing, toggle: () => toggle() };
		if (!video) keeper.play(holder);
		ac.resume();
		soundGain.gain.value = E.p.music && E.p.music.only ? 0 : Math.min(1.5, E.p.soundVolume);
		const t0 = ac.currentTime + 0.08;
		if (video) { vidAt(S.t); if (vid) vid.play().catch(() => {}); } else scheduleSound(soundGain, S.t, t0);
		scheduleMusic(ac.destination, S.t, t0);
		clock = { at: t0, base: S.t };
		S.playing = true; paintTransport(); mediaSync();
		const loop = () => {
			if (!S.playing || !dlg.isConnected) return;
			if (video && vid) {
				const parts = E.p.parts, p = parts[S.pi] || parts[0], ft = vid.currentTime * 1000;
				if (ft >= p.toMs - 15 || vid.ended) { if (S.pi + 1 < parts.length) { S.pi++; vid.currentTime = parts[S.pi].fromMs / 1000; } else { stopPlay(); S.t = total(); frame(); return; } }
				else S.t = Math.min(total(), Cuts.startOf(parts, S.pi) + Math.max(0, ft - p.fromMs));
			} else S.t = Math.min(total(), nowT());
			if (S.t >= total()) { stopPlay(); S.t = total(); }
			frame(); paintTl();
			if (S.playing) requestAnimationFrame(loop);
		};
		requestAnimationFrame(loop);
	}
	function stopPlay() { if (!S.playing) return; if (!video) S.t = Math.min(total(), nowT()); stopSources(); if (vid) vid.pause(); keeper.pause(); clock = null; S.playing = false; S.outside = false; paintTransport(); frame(); mediaSync(); }
	const toggle = () => (S.playing ? stopPlay() : play());
	function seek(t) { const was = S.playing; if (was) stopPlay(); S.t = Math.max(0, Math.min(total(), Math.round(t))); if (video) vidAt(S.t); if (was) play(); else { frame(); paintTl(); paintTransport(); } }

	/* ---------- Track subject (video projects): what the parts use is looked through once, while editing goes on; the crop's
	   path, the marks on the picture and the timeline's lines all come from what is known so far */
	const trackRatio = () => (video && E.p.shape ? Studio.shapes[E.p.shape].full[0] / Studio.shapes[E.p.shape].full[1] : null);
	/** Whether this shape cuts the picture, so that there is something to follow. */
	const canFollow = () => {
		const shape = trackRatio(), picture = (vid && vid.videoWidth) / (vid && vid.videoHeight) || 16 / 9;
		return !!shape && E.p.fill && (shape / picture < 0.999 || picture / shape < 0.999);
	};
	const tracked = () => E.p.track && canFollow();
	let looking = null; // { want, abort, done (a promise of whether it went well) }
	function stopLooking() { if (looking) looking.abort.abort(); looking = null; S.finding = null; }
	/** Turned off by itself (nobody there, or it can't be done): no step for Undo. */
	function trackOff(why) {
		E.p = Object.assign({}, E.p, { track: false, updatedAt: Date.now() });
		toast(why);
		keepNow(); if (dlg.isConnected) paint();
	}
	/** Starts, restarts or stops the looking to match the project; gives the promise of it. */
	function trackSync() {
		if (!tracked() || !dlg.isConnected) { if (looking) stopLooking(); return Promise.resolve(false); }
		const want = JSON.stringify([E.p.parts.map((p) => [p.fromMs, p.toMs]), E.p.follows]);
		if (looking && looking.want === want) return looking.done;
		stopLooking();
		if (!E.p.parts.length || !S.vlen) return Promise.resolve(false);
		const abort = new AbortController(), mine = { want, abort };
		looking = mine;
		mine.done = (async () => {
			try {
				await loadTracking();
				if (!SubjectTrack.can().ok) { trackOff(CANT_TRACK); return false; }
				const need = SubjectTrack.needs(E.p.parts);
				let shown = 0;
				const know = (looks, covered) => { S.known = { looks: looks.slice(), covered, width: vid.videoWidth, height: vid.videoHeight }; };
				const source = { url: o.src, name: o.file + '|' + c.id + '|' + o.job.id, size: (o.job.video && o.job.video.bytes) || 0 };
				const how = {
					need, signal: abort.signal,
					onProgress: (f, looks, covered) => {
						if (looking !== mine) return;
						S.finding = Math.round(f * 100);
						/* the path is worked out again once a second, not with every look */
						if (performance.now() - shown > 1000) { shown = performance.now(); know(looks, covered); paintPicture(); }
						paintFinding();
					},
				};
				let got = await SubjectTrack.find(source, how);
				/* each person chosen by a tap is looked for again from their part on, so that they are followed closely */
				for (const tap of E.p.follows) {
					const there = need.map(([a, b]) => [Math.max(a, tap.fromMs), b]).filter(([a, b]) => a < b);
					if (looking !== mine || !got.done || !there.length) continue;
					const covered = got.covered;
					const again = await SubjectTrack.find(source, Object.assign({}, how, { need: there, tap, onProgress: (f, looks) => how.onProgress(f, looks, covered) }));
					got = Object.assign({}, again, { covered });
				}
				if (looking !== mine) return false;
				know(got.looks, got.covered);
				S.finding = null;
				if (!got.done) return false;
				if (!SubjectTrack.anyone(E.p.parts, got.looks)) trackOff(NOBODY);
				paintPicture(); paintFinding();
				return true;
			} catch (e) {
				if (looking !== mine) return false;
				applog.add('W', 'Looking for people failed: ' + (e && e.message));
				looking = null; S.finding = null;
				trackOff(LOOK_FAILED);
				return false;
			}
		})();
		return mine.done;
	}
	let planned = null; // [what it was made from, the track]
	/** The crop's path as known now, or null. */
	function follow() {
		if (!tracked() || !S.known || !window.SubjectTrack) return null;
		const shape = Studio.shapes[E.p.shape].full, from = [S.known, E.p.shape, E.p.follows];
		if (!planned || planned[0].some((x, i) => x !== from[i])) {
			const was = planned, newlyFound = !was || was[0][0] !== S.known;
			planned = [from, SubjectTrack.planTrack(S.known, shape[0], shape[1], E.p.follows)];
			/* a new finding can change the path under the playhead: the preview goes there smoothly */
			if (newlyFound && S.finding != null) easeFrom(was ? was[1].path.at(fileTime(S.t)) : { x: 0.5, y: 0.5 }, planned[1].path.at(fileTime(S.t)));
		}
		return planned[1];
	}
	/* how far the preview's picture still is from the path, going away over half a second; never in the finished video */
	let ease = null;
	function easing() {
		if (!ease) return { x: 0, y: 0 };
		const u = (performance.now() - ease.at) / 500;
		if (u >= 1) { ease = null; return { x: 0, y: 0 }; }
		const left = 1 - u * u * (3 - 2 * u);
		return { x: ease.x * left, y: ease.y * left };
	}
	function easeFrom(before, after) {
		const still = easing(), x = before.x + still.x - after.x, y = before.y + still.y - after.y;
		if (Math.abs(x) < 1e-3 && Math.abs(y) < 1e-3) return;
		const running = !!ease;
		ease = { x, y, at: performance.now() };
		const go = () => { if (!ease || !dlg.isConnected) return; frame(); if (ease) requestAnimationFrame(go); };
		if (!running) requestAnimationFrame(go);
	}
	/** the video's own time showing at project time [t] */
	const fileTime = (t) => (vid && vid.readyState >= 2 ? vid.currentTime * 1000 : Cuts.at(E.p.parts, t)[1]);
	/** where the video is drawn on a W x H frame, [k] times its size, [shift] to the side for a photo beside the speaker */
	const videoAt = (t, W, H, k, shift, onScreen) => {
		const vw = vid.videoWidth, vh = vid.videoHeight, followed = follow();
		if (!followed) return [(W - vw * k) / 2 - shift, (H - vh * k) / 2];
		const at = followed.path.at(fileTime(t)), more = onScreen ? easing() : { x: 0, y: 0 };
		at.x += more.x; at.y += more.y;
		return [W / 2 - at.x * vw * k - shift, H / 2 - at.y * vh * k];
	};
	const paintPicture = () => { if (dlg.isConnected) { frame(); paintTl(); } };
	/** The label and, round the person followed, four corner marks: on the preview only, never in the video. */
	const badge = h('div.cs-tracking', { role: 'status', hidden: true });
	let badgeSaid = '';
	function paintMarks(g, W, H, t) {
		const followed = follow(), on = tracked();
		const m = on && followed ? SubjectTrack.mark(followed, fileTime(t)) : { lost: false, box: null };
		const said = !on ? '' : m.lost ? 'Not found here' : 'Tracking';
		if (said !== badgeSaid) {
			badgeSaid = said;
			badge.replaceChildren(said ? icon('track', 14) : '', said);
			badge.classList.toggle('lost', m.lost);
		}
		badge.hidden = !said;
		if (said) { badge.style.left = prev.offsetLeft + 8 + 'px'; badge.style.top = prev.offsetTop + 8 + 'px'; }
		if (!m.box) return;
		const more = easing(), side = 0.25 * VS.beside(overPhotos(t), t) + (more.x * vid.videoWidth * Math.max(W / vid.videoWidth, H / vid.videoHeight)) / W, down = (more.y * vid.videoHeight * Math.max(W / vid.videoWidth, H / vid.videoHeight)) / H, inside = (v, size) => Math.max(1, Math.min(size - 1, v));
		const x0 = inside((m.box.x - side) * W - 4, W), x1 = inside((m.box.x - side + m.box.w) * W + 4, W), y0 = inside((m.box.y - down) * H - 4, H), y1 = inside((m.box.y - down + m.box.h) * H + 4, H);
		const arm = Math.min(14, (x1 - x0) / 3, (y1 - y0) / 3);
		g.save(); g.strokeStyle = tokenColour('--on-picture'); g.globalAlpha = 0.85; g.lineWidth = 2; g.beginPath();
		for (const [x, dx] of [[x0, arm], [x1, -arm]]) for (const [y, dy] of [[y0, arm], [y1, -arm]]) { g.moveTo(x + dx, y); g.lineTo(x, y); g.lineTo(x, y + dy); }
		g.stroke(); g.restore();
	}
	/** A tap on another person in the picture ([fx], [fy] of the frame): followed from that part's start on. */
	function followTap(fx, fy) {
		const followed = follow();
		if (!followed) return false;
		const i = Cuts.at(E.p.parts, S.t)[0], t = fileTime(S.t);
		const tap = SubjectTrack.tapped(S.known, followed, E.p.parts[i].fromMs, t, fx + 0.25 * VS.beside(overPhotos(S.t), S.t), fy);
		if (!tap) return false;
		edit((p) => Object.assign({}, p, { follows: SubjectTrack.followed(p.follows, tap) }));
		toast('Following this person');
		return true;
	}
	/* the slim line over the timeline while the looking goes on */
	const findingText = h('span.grow'), findingBar = h('i');
	const finding = h('div.cs-finding', { hidden: true }, h('div.cs-finding-row', findingText, h('button.btn.text', { type: 'button', 'data-key': 'track-stop', onclick: () => { stopLooking(); edit((p) => Object.assign({}, p, { track: false })); paint(); } }, 'Stop')), h('div.cs-finding-bar', findingBar));
	function paintFinding() {
		finding.hidden = S.finding == null;
		if (S.finding != null) { findingText.textContent = 'Finding the person · ' + S.finding + '%'; findingBar.style.width = S.finding + '%'; }
		if (S.exporting && S.exporting.finding && S.exporting.pct !== S.finding && S.finding != null) { S.exporting.pct = S.finding; paintSheet(); }
	}
	const trackKey = () => edKey('Track subject', 'track', async () => {
		if (E.p.track) { stopLooking(); edit((p) => Object.assign({}, p, { track: false })); return paint(); }
		if (!canFollow()) return toast(NOTHING_TO_FOLLOW);
		try { await loadTracking(); } catch { return toast(CANT_TRACK); }
		if (!SubjectTrack.can().ok) return toast(CANT_TRACK);
		if (!E.p.track) edit((p) => Object.assign({}, p, { track: true }));
	}, { on: E.p.track, key: 'track', name: 'Track subject: ' + (E.p.track ? 'on' : 'off') });

	/* ---------- the picture */
	const prev = h('canvas.cs-canvas', { 'aria-label': 'The picture. Tap words or a photo to choose it, elsewhere to play or pause' });
	const pictureBox = h('div.cs-picture', prev);
	/** the frame's size: the shape chosen, or the video's own */
	const frameSize = (small) => {
		if (E.p.shape) return Studio.size(E.p.shape, small);
		const vw = (vid && vid.videoWidth) || 1920, vh = (vid && vid.videoHeight) || 1080, oh = small ? Math.min(720, vh) : vh;
		return { w: Math.round(vw * oh / vh / 2) * 2, h: oh, bitrate: small ? 3000000 : 8000000 };
	};
	const wordsAt = (t) => E.p.words.filter((w) => t >= w.fromMs && t < w.toMs && String(w.text || '').trim());
	const shotIndex = (t) => { const ds = Studio.durations(total(), E.p.shots.map((s) => s.weight)), last = ds.length - 1; let acc = 0; for (let k = 0; k < ds.length; k++) { if (t < acc + ds[k] || k === last) return [k, acc, ds]; acc += ds[k]; } return [-1, 0, ds]; };
	function drawShot(g, W, H, sh, scale, alpha) {
		const img = sh && imgOf(sh.blob);
		if (!img) return;
		const iw = img.naturalWidth, ih = img.naturalHeight, k = (E.p.fill ? Math.max(W / iw, H / ih) : Math.min(W / iw, H / ih)) * scale;
		g.globalAlpha = alpha; g.drawImage(img, ((W - iw * k) * (1 + (sh.fx || 0))) / 2, ((H - ih * k) * (1 + (sh.fy || 0))) / 2, iw * k, ih * k); g.globalAlpha = 1;
	}
	function drawShots(g, W, H, t) {
		const sh = E.p.shots;
		if (!sh.length) return;
		const [i, acc, ds] = shotIndex(t), last = sh.length - 1, dur = Math.max(1, ds[i]), local = Math.max(0, Math.min(dur, t - acc));
		drawShot(g, W, H, sh[i], E.p.zoom ? 1 + (0.08 * local) / dur : 1, 1);
		if (E.p.between === 'dissolve' && i < last) { const cross = Math.max(1, Math.min(700, dur / 3, ds[i + 1] / 3)), a = Math.max(0, Math.min(1, (local - (dur - cross)) / cross)); if (a > 0) drawShot(g, W, H, sh[i + 1], 1, a); }
		const edge = Math.max(1, Math.min(400, dur / 4));
		let k = 1;
		if (E.p.between === 'fade' || i === 0) k = Math.min(k, local / edge);
		if (E.p.between === 'fade' || i === last) k = Math.min(k, (dur - local) / edge);
		k = Math.max(0, Math.min(1, k));
		if (k < 1) { g.fillStyle = 'rgba(0,0,0,' + (1 - k) + ')'; g.fillRect(0, 0, W, H); }
	}
	/** the photos over a video as VS draws them (in its times, with their pictures) */
	const overPhotos = (t) => E.p.photos.filter((p) => t >= p.fromMs && t < p.toMs).map((p) => Object.assign({}, p, { from: p.fromMs, to: p.toMs, img: imgOf(p.blob) }));
	/** one frame at project time [t]; [cover]: the thumbnail chosen instead (the finished video's first moment) */
	function drawFrame(g, W, H, t, cover, coverImg) {
		g.fillStyle = INK.black; g.fillRect(0, 0, W, H);
		if (cover && coverImg) { const iw = coverImg.width || coverImg.naturalWidth, ih = coverImg.height || coverImg.naturalHeight, k = Math.max(W / iw, H / ih); g.drawImage(coverImg, (W - iw * k) / 2, (H - ih * k) / 2, iw * k, ih * k); }
		else if (video) {
			const ph = overPhotos(t), shift = 0.25 * W * VS.beside(ph, t);
			if (vid && vid.readyState >= 2) {
				const vw = vid.videoWidth, vh = vid.videoHeight, k = E.p.shape ? (E.p.fill ? Math.max(W / vw, H / vh) : Math.min(W / vw, H / vh)) : W / vw;
				const [vx, vy] = videoAt(t, W, H, k, shift, g.canvas === prev);
				g.drawImage(vid, vx, vy, vw * k, vh * k);
			}
			VS.drawPhotos(g, W, H, ph, t, wordsAt(t).some((w) => w.kind === 'lower'));
		} else drawShots(g, W, H, t);
		WordsLayout.draw(g, W, H, wordsAt(t));
	}
	let pv = { W: 1, H: 1 }; // the preview's size in CSS px
	function frame() {
		if (!dlg.isConnected) return;
		const bw = pictureBox.clientWidth, bh = pictureBox.clientHeight, dpr = devicePixelRatio || 1, sz = frameSize(false);
		const k = Math.min(bw / sz.w, bh / sz.h) || 0.2, W = Math.max(1, Math.round(sz.w * k)), H = Math.max(1, Math.round(sz.h * k));
		if (prev.width !== W * dpr || prev.height !== H * dpr) { prev.width = W * dpr; prev.height = H * dpr; prev.style.width = W + 'px'; prev.style.height = H + 'px'; }
		pv = { W, H };
		const g = prev.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0);
		drawFrame(g, W, H, S.t);
		if (video) paintMarks(g, W, H, S.t);
		/* what is chosen, outlined; the centre line while words snap to it */
		const sel = S.sel, mark = tokenColour('--on-picture');
		if (sel && sel.type === 'words') { const w = E.p.words.find((x) => x.id === sel.id); const L = w && S.t >= w.fromMs && S.t < w.toMs ? WordsLayout.layout(w, W, H, g) : null; if (L) { g.strokeStyle = mark; g.lineWidth = 3; g.beginPath(); g.roundRect ? g.roundRect(L.box.l - 4, L.box.t - 4, L.box.r - L.box.l + 8, L.box.b - L.box.t + 8, 10) : g.rect(L.box.l - 4, L.box.t - 4, L.box.r - L.box.l + 8, L.box.b - L.box.t + 8); g.stroke(); } }
		if (sel && sel.type === 'photo') { const p = overPhotos(S.t).find((x) => x.id === sel.id); if (p && p.look === 'corner' && p.img) { const b = VS.cornerRect(p, W, H, p.img.naturalWidth, p.img.naturalHeight, false); g.strokeStyle = mark; g.lineWidth = 3; g.strokeRect(b.x - 6, b.y - 6, b.w + 12, b.h + 12); } }
		if (S.guide) { g.save(); g.strokeStyle = mark; g.globalAlpha = 0.8; g.setLineDash([4, 4]); g.lineWidth = 1; g.beginPath(); if (S.guide.x) { g.moveTo(W / 2, 0); g.lineTo(W / 2, H); } if (S.guide.y) { g.moveTo(0, H / 2); g.lineTo(W, H / 2); } g.stroke(); g.restore(); }
		const empty = !video && !E.p.shots.length && !E.p.words.length;
		emptyNote.hidden = !empty;
		paintTime();
	}
	const emptyNote = h('div.cs-empty', h('p', 'Play the sound now, or add photos and words'), h('button.btn.tonal', { type: 'button', onclick: () => addPhotosNow() }, icon('plus', 18), 'Add photos'));
	pictureBox.append(emptyNote, badge);

	/* ---------- the timeline: a gutter of layer icons, the lanes sliding under a fixed playhead in the middle */
	const RULER = 26, GUT = 44, GAP = 6, HANDLE = 14, GRAB = 22;
	const tlCanvas = h('canvas.cs-tl-canvas', { tabindex: '0', role: 'slider', 'aria-label': 'Timeline: where the playhead is', 'aria-valuemin': '0', 'data-key': 'cs-tl' });
	const gutter = h('div.cs-gutter');
	const addTiles = h('div.cs-adds');
	const tlBox = h('div.cs-tl-box', tlCanvas, addTiles, h('div.cs-playhead', { 'aria-hidden': 'true' }));
	const tl = h('div.cs-tl', gutter, tlBox);
	/* a project without a video has no video lane; a lane with nothing in it is low (its Add tile still gives a finger 44) */
	const lanes = () => E.p.layers.filter((l) => video || l.kind !== 'VIDEO');
	const empty = (kind) => (kind === 'WORDS' ? !E.p.words.length : kind === 'PHOTOS' ? !(video ? E.p.photos : E.p.shots).length : kind === 'MUSIC' && !E.p.music);
	const laneH = (kind) => (empty(kind) ? 36 : LAYERS[kind].h);
	const laneTops = () => { const tops = {}; let y = RULER; for (const l of lanes()) { tops[l.id] = y; y += laneH(l.kind) + (empty(l.kind) ? GAP + 2 : GAP); } return { tops, height: y }; };
	const tlW = () => tlBox.clientWidth;
	const fitPps = () => { if ((S.autoFit || !S.pps) && tlW()) { S.pps = Math.max(2, Math.min(200, (tlW() * 0.8) / Math.max(1, total() / 1000))); S.autoFit = true; } };
	const xOf = (t) => tlW() / 2 - GUT / 2 + ((t - S.t) / 1000) * S.pps; // in the box's own px (the box is right of the gutter)
	const tOf = (x) => S.t + ((x - (tlW() / 2 - GUT / 2)) / S.pps) * 1000;
	const zoomBy = (k) => { S.autoFit = false; S.pps = Math.max(2, Math.min(400, (S.pps || 20) * k)); paintTl(); };
	/** the blocks of each lane, in project time: { kind, id/i, from, to } */
	function blocks() {
		const L = total(), out = [];
		for (const w of E.p.words) out.push({ lane: 'WORDS', type: 'words', id: w.id, from: w.fromMs, to: w.toMs });
		if (video) for (const p of E.p.photos) out.push({ lane: 'PHOTOS', type: 'photo', id: p.id, from: p.fromMs, to: p.toMs });
		else { const ds = Studio.durations(L, E.p.shots.map((s) => s.weight)); let acc = 0; E.p.shots.forEach((s, i) => { out.push({ lane: 'PHOTOS', type: 'shot', id: s.id, i, from: acc, to: acc + ds[i] }); acc += ds[i]; }); }
		let s = 0; E.p.parts.forEach((p, i) => { const e = s + p.toMs - p.fromMs; out.push({ lane: 'VIDEO_SOUND', type: 'part', i, from: s, to: e }); if (video) out.push({ lane: 'VIDEO', type: 'part', i, from: s, to: e }); s = e; });
		if (E.p.music) out.push({ lane: 'MUSIC', type: 'music', id: 'music', from: 0, to: L });
		return out;
	}
	const isSel = (b) => S.sel && S.sel.type === b.type && (b.type === 'part' ? S.sel.i === b.i : S.sel.id === b.id);
	function paintTl() {
		if (!dlg.isConnected) return;
		fitPps();
		const { tops, height } = laneTops(), W = tlW(), dpr = devicePixelRatio || 1;
		if (!W) return;
		tlBox.style.height = height + 'px'; gutter.style.height = height + 'px';
		if (tlCanvas.width !== Math.round(W * dpr) || tlCanvas.height !== Math.round(height * dpr)) { tlCanvas.width = Math.round(W * dpr); tlCanvas.height = Math.round(height * dpr); tlCanvas.style.width = W + 'px'; tlCanvas.style.height = height + 'px'; }
		const g = tlCanvas.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, W, height);
		const L = total(), x0 = xOf(0), x1 = xOf(L), font = getComputedStyle(document.body).fontFamily;
		const rr = (x, y, w, hh, rad) => { g.beginPath(); if (g.roundRect) g.roundRect(x, y, Math.max(0, w), hh, rad); else g.rect(x, y, Math.max(0, w), hh); };
		/* the ruler: a mark each step, a time on the longer ones */
		const steps = [0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600], major = steps.find((s) => s * S.pps >= 64) || 1200, minor = major / 5;
		g.font = 12 * textScale() + 'px ' + font; g.textBaseline = 'top';
		for (let s = Math.max(0, Math.floor(tOf(0) / 1000 / minor) * minor); s * 1000 <= Math.min(L, tOf(W)); s += minor) {
			const x = xOf(s * 1000), big = Math.abs(s / major - Math.round(s / major)) < 1e-6;
			g.fillStyle = tokenColour(big ? '--text-2' : '--line-strong'); g.fillRect(Math.round(x), big ? 18 : 21, 1, big ? 7 : 4);
			if (big && s > 0) { const lab = s < 60 ? (major < 1 ? s.toFixed(1) : Math.round(s)) + 's' : clipLength(s * 1000), lw = g.measureText(lab).width; g.fillStyle = tokenColour('--text-2'); g.fillText(lab, x - lw / 2, 2); }
		}
		const peaks = projPeaks(), m = E.p.music;
		const fine = barMeasure(true);
		const wave = (y, hh, colour, value) => { g.fillStyle = colour; for (let x = Math.max(0, x0) + 2; x < Math.min(W, x1) - 2; x += fine.pitch) soundBar(g, x, y + hh / 2, Math.min(1, value(tOf(x))) * (hh - 8), fine); };
		const peakAt = (arr, t) => { const a = Math.max(0, Math.floor(t / 10)), b = Math.min(arr.length, a + Math.max(1, Math.ceil(300 / S.pps))); let mx = 0; for (let i = a; i < b; i++) if (arr[i] > mx) mx = arr[i]; return Math.sqrt(mx); };
		for (const b of blocks()) {
			const l = layerOf(b.lane); if (!l) continue;
			const y = tops[l.id], hh = laneH(b.lane), bx = xOf(b.from), bw = xOf(b.to) - bx;
			if (bx + bw < -20 || bx > W + 20) continue;
			const on = isSel(b), inset = b.type === 'part' || b.type === 'shot' ? 1.5 : 0;
			g.save(); rr(bx + inset, y, bw - 2 * inset, hh, 8); g.clip();
			if (b.type === 'words') { const w = E.p.words.find((x) => x.id === b.id); g.fillStyle = tokenColour('--lv-words'); g.fillRect(bx, y, bw, hh); g.fillStyle = tokenColour('--lv-words-ink'); g.font = '600 ' + 13 * textScale() + 'px ' + font; g.textBaseline = 'middle'; g.fillText(String(w.text || '').trim() || 'Words', Math.max(bx, 0) + 12, y + hh / 2); }
			else if (b.type === 'shot' || b.type === 'photo') {
				const it = b.type === 'shot' ? E.p.shots[b.i] : E.p.photos.find((x) => x.id === b.id), img = it && imgOf(it.blob);
				g.fillStyle = tokenColour('--surface-2'); g.fillRect(bx, y, bw, hh);
				if (img) { const tw = hh * img.naturalWidth / img.naturalHeight; for (let x = bx; x < bx + bw; x += tw) g.drawImage(img, x, y, tw, hh); }
			} else if (b.type === 'part' && b.lane === 'VIDEO') {
				g.fillStyle = tokenColour('--video-tint'); g.fillRect(bx, y, bw, hh);
				const p = E.p.parts[b.i], tw = hh * 16 / 9;
				for (let x = bx; x < bx + bw; x += tw) { const ft = p.fromMs + ((x - bx) / S.pps) * 1000, fr = S.frames.reduce((best, f) => (!best || Math.abs(f.t - ft) < Math.abs(best.t - ft) ? f : best), null); if (fr) g.drawImage(fr.img, x, y, tw, hh); }
			} else if (b.type === 'part') {
				g.fillStyle = tokenColour('--blue-tint'); g.fillRect(bx, y, bw, hh);
				if (!video) wave(y, hh, tokenColour(m && m.only ? '--waveform' : '--blue'), (t) => (t >= b.from && t < b.to ? peakAt(peaks, t) : 0));
				else { g.fillStyle = tokenColour('--blue'); g.globalAlpha = 0.5; for (let x = bx + 3; x < bx + bw - 2; x += fine.pitch) { const v = 0.35 + 0.3 * Math.abs(Math.sin(x * 0.37) * Math.cos(x * 0.11)); soundBar(g, x, y + hh / 2, v * (hh - 8), fine); } g.globalAlpha = 1; }
			} else if (b.type === 'music') {
				g.fillStyle = tokenColour('--purple-tint'); g.fillRect(bx, y, bw, hh);
				const mp = S.musicPeaks;
				if (mp) wave(y, hh, tokenColour('--purple-ink'), (t) => peakAt(mp, m.startMs + t) * Math.min(1, Studio.musicGain(m, duck, t, L) / Math.max(0.05, m.volume)));
				g.fillStyle = tokenColour('--purple-ink'); g.font = 12 * textScale() + 'px ' + font; g.textBaseline = 'top'; g.fillText(m.name + (S.songBad ? ' · can’t be played here' : ''), Math.max(bx, 0) + 8, y + 3);
			}
			/* Track subject: where nobody is found, a thin amber line along the top of the video */
			if (b.type === 'part' && b.lane === 'VIDEO' && tracked()) { g.fillStyle = tokenColour('--amber-ink'); for (const [a, z] of follow() ? window.SubjectTrack.lostSpans(E.p.parts, follow()) : []) g.fillRect(xOf(Math.max(a, b.from)), y, Math.max(0, xOf(Math.min(z, b.to)) - xOf(Math.max(a, b.from))), 3); }
			g.restore();
			if (on) {
				/* chosen: a white outline and a handle at each end */
				g.strokeStyle = tokenColour('--on-picture'); g.lineWidth = 2; rr(bx + inset + 1, y + 1, bw - 2 * inset - 2, hh - 2, 8); g.stroke();
				if (b.type !== 'music') for (const ex of [bx + inset, bx + bw - inset]) { g.fillStyle = tokenColour('--on-picture'); rr(ex - HANDLE / 2, y, HANDLE, hh, 5); g.fill(); g.fillStyle = tokenColour('--ground'); g.fillRect(ex - 1, y + hh / 2 - 6, 2, 12); }
			}
		}
		/* the stretch being cut out: hatched red from the mark to the playhead */
		if (S.mark != null) {
			const a = Math.min(S.mark, S.t), b2 = Math.max(S.mark, S.t), xa = xOf(a), xb = xOf(b2), y = RULER, hh = height - RULER;
			g.save(); g.beginPath(); g.rect(xa, y, xb - xa, hh); g.clip();
			g.fillStyle = tokenColour('--rec'); g.globalAlpha = 0.25; g.fillRect(xa, y, xb - xa, hh); g.globalAlpha = 0.6; g.strokeStyle = tokenColour('--rec'); g.lineWidth = 2;
			for (let x = xa - hh; x < xb; x += 12) { g.beginPath(); g.moveTo(x, y + hh); g.lineTo(x + hh, y); g.stroke(); }
			g.restore(); g.strokeStyle = tokenColour('--rec'); g.lineWidth = 2; g.strokeRect(xa, y, xb - xa, hh);
			const lab = (Math.round((b2 - a) / 100) / 10).toFixed(1) + ' s'; g.font = '600 ' + 13 * textScale() + 'px ' + font; const lw = g.measureText(lab).width;
			if (xb - xa > lw + 12) { g.fillStyle = tokenColour('--on-picture'); g.textBaseline = 'middle'; g.fillText(lab, (xa + xb) / 2 - lw / 2, y + hh / 2); }
		}
		/* while an edge is dragged, its time in a bubble on the ruler */
		if (S.g && S.g.bubble != null) timeBubble(g, W, xOf(S.g.bubble), 2, (Math.round(S.g.bubbleLen / 100) / 10).toFixed(1) + ' s');
		/* the gutter's icons, and a dashed tile in each empty lane */
		const rows = lanes(), gk = rows.map((l) => edIcon(LAYERS[l.kind].icon, LAYERS[l.kind].label, () => chooseLayer(l), { key: 'layer-' + l.kind, size: 20 }));
		gk.forEach((b, n) => { b.style.top = tops[rows[n].id] + (laneH(rows[n].kind) - 44) / 2 + 'px'; if (S.sel && S.sel.type === 'layer' && S.sel.id === rows[n].id) b.classList.add('on'); });
		if (gutter.childElementCount !== gk.length || gutter.dataset.sig !== JSON.stringify([tops, S.sel])) { gutter.replaceChildren(...gk); gutter.dataset.sig = JSON.stringify([tops, S.sel]); }
		const tiles = [];
		const tile = (kind, label, fn) => { const l = layerOf(kind); if (!l) return; const hh = laneH(kind), el = h('button.cs-add', { type: 'button', 'data-key': 'add-' + kind, onclick: fn, style: { top: tops[l.id] + 'px', height: hh + 'px', left: Math.max(0, x0) + 'px' } }, icon('plus', 16), label); tiles.push(el); };
		if (!E.p.words.length) tile('WORDS', 'Add words', () => { S.tab = 'words'; paint(); });
		if (!(video ? E.p.photos.length : E.p.shots.length)) tile('PHOTOS', 'Add photos', () => addPhotosNow());
		if (!E.p.music) tile('MUSIC', 'Add music', () => songPicker.click());
		const sig = JSON.stringify(tiles.map((t) => [t.dataset.key, t.style.top, t.style.left]));
		if (addTiles.dataset.sig !== sig) { addTiles.replaceChildren(...tiles); addTiles.dataset.sig = sig; }
		tlCanvas.setAttribute('aria-valuemax', String(Math.round(L / 1000))); tlCanvas.setAttribute('aria-valuenow', String(Math.round(S.t / 1000))); tlCanvas.setAttribute('aria-valuetext', shortTime(S.t) + ' of ' + shortTime(L));
	}
	const chooseLayer = (l) => { stopPlay(); S.sel = S.sel && S.sel.type === 'layer' && S.sel.id === l.id ? null : { type: 'layer', id: l.id }; S.slider = null; paint(); };

	/** what is under [x], [y] of the timeline box: { b (block), edge: 'from'|'to'|null } or null */
	function hitTl(x, y) {
		const { tops } = laneTops();
		const lane = lanes().find((l) => y >= tops[l.id] && y < tops[l.id] + laneH(l.kind) + GAP / 2);
		if (!lane) return null;
		const bs = blocks().filter((b) => b.lane === lane.kind || (lane.kind === 'VIDEO' && b.type === 'part' && video));
		/* a chosen block's handles reach a finger's width round its ends */
		for (const b of bs) if (isSel(b) && b.type !== 'music') { if (Math.abs(x - xOf(b.from)) <= GRAB) return { b, edge: 'from', lane }; if (Math.abs(x - xOf(b.to)) <= GRAB) return { b, edge: 'to', lane }; }
		const t = tOf(x), b = bs.slice().reverse().find((q) => t >= q.from && t < q.to);
		return b ? { b, edge: null, lane } : { b: null, edge: null, lane };
	}
	/** snaps project time [t] within 8 px to the playhead, block ends, 0 and the end; ticks once per new snap */
	function snap(t, skip) {
		const L = total(), near = [0, L, S.t];
		for (const b of blocks()) if (!(skip && skip(b))) near.push(b.from, b.to);
		let best = null;
		for (const n of near) if (Math.abs(n - t) <= (8 / S.pps) * 1000 && (best == null || Math.abs(n - t) < Math.abs(best - t))) best = n;
		const g1 = S.g;
		if (best != null) { if (g1 && g1.snapped !== best) snapTick(); if (g1) g1.snapped = best; return best; }
		if (g1) g1.snapped = null;
		return t;
	}
	/** words or photos (over a video) of [type] changed by [fn] */
	const mapItems = (p, type, id, fn) => (type === 'words' ? Object.assign({}, p, { words: p.words.map((w) => (w.id === id ? fn(w) : w)) }) : Object.assign({}, p, { photos: p.photos.map((x) => (x.id === id ? fn(x) : x)) }));
	/** the parts became [now] (from [old]): words and photos stay with their moments */
	const withParts = (p, old, now) => (now === old ? p : Object.assign({}, p, { parts: now, words: Cuts.carryWords(p.words, old, now), photos: Cuts.carryPhotos(p.photos, old, now) }));
	const fileLen = () => (video ? S.vlen : o.loadB), fileStart = () => (video ? 0 : o.loadA);

	tl.addEventListener('pointerdown', (e) => {
		if (e.button !== 0 && e.pointerType === 'mouse') return;
		if (e.target.closest('button')) return;
		const box = tlBox.getBoundingClientRect();
		S.ptr[e.pointerId] = e.clientX;
		Drag.start('cs-tl', e);
		const ids = Object.keys(S.ptr);
		if (ids.length === 2) {
			/* a second finger: a zoom; what the first had begun goes back */
			if (S.g && S.g.lift) S.g.lift = false;
			cancel();
			const [a, b] = ids.map((k) => S.ptr[k]);
			S.g = { type: 'pinch', gap: Math.max(10, Math.abs(a - b)), pps: S.pps };
			e.preventDefault(); return;
		}
		if (ids.length > 2) return;
		const x = e.clientX - box.left, y = e.clientY - box.top, hit = x >= 0 ? hitTl(x, y) : null; // the gutter only scrolls
		S.g = { type: 'pending', id: e.pointerId, x0: e.clientX, y0: e.clientY, left: box.left, t0: S.t, hit, moved: false, touch: e.pointerType !== 'mouse' };
		const b = hit && hit.b;
		if (b && hit.edge) { stopPlay(); begin(); S.g.type = 'edge'; S.g.base = JSON.parse(JSON.stringify({ parts: E.p.parts, words: E.p.words, photos: E.p.photos, ds: Studio.durations(total(), E.p.shots.map((s) => s.weight)) })); S.g.parts0 = E.p.parts; }
		else if (b && b.type === 'shot') S.g.hold = setTimeout(() => { const g1 = S.g; if (g1 && g1.type === 'pending' && !g1.moved) { g1.type = 'lift'; g1.dx = 0; if (navigator.vibrate) navigator.vibrate(10); paintTl(); } }, e.pointerType === 'mouse' ? 250 : 400);
		e.preventDefault();
	});
	Drag.on('cs-tl', {
		move: (e) => {
			const g1 = S.g;
			if (!dlg.isConnected || !g1) return Drag.stop();
			if (!(e.pointerId in S.ptr)) return;
			S.ptr[e.pointerId] = e.clientX;
			if (g1.type === 'pinch') { const ids = Object.keys(S.ptr); if (ids.length < 2) return; const [a, b] = ids.map((k) => S.ptr[k]); S.autoFit = false; S.pps = Math.max(2, Math.min(400, g1.pps * Math.abs(a - b) / g1.gap)); paintTl(); return; }
			if (e.pointerId !== g1.id) return;
			const dx = e.clientX - g1.x0, dMs = (dx / S.pps) * 1000;
			if (!g1.moved && Math.abs(dx) > 6) g1.moved = true;
			if (!g1.moved) return;
			const b = g1.hit && g1.hit.b;
			if (g1.type === 'pending') {
				clearTimeout(g1.hold);
				/* a chosen block of words, or a photo over a video, moves; anything else scrolls the timeline */
				if (b && isSel(b) && (b.type === 'words' || b.type === 'photo')) { stopPlay(); begin(); g1.type = 'move'; g1.from0 = b.from; g1.to0 = b.to; }
				else { g1.type = 'scrub'; stopPlay(); }
			}
			if (g1.type === 'scrub') { S.t = Math.max(0, Math.min(total(), Math.round(g1.t0 - dMs))); if (video) vidAt(S.t); frame(); paintTl(); paintTransport(); return; }
			if (g1.type === 'lift') { g1.dx = dx; paintTl(); return; }
			if (g1.type === 'move') {
				const len = g1.to0 - g1.from0, L = total();
				let f = Math.max(0, Math.min(L - len, g1.from0 + dMs));
				const sf = snap(f, (q) => q.type === b.type && q.id === b.id), st2 = snap(f + len, (q) => q.type === b.type && q.id === b.id);
				f = sf !== f ? sf : st2 !== f + len ? st2 - len : f;
				f = Math.round(Math.max(0, Math.min(L - len, f)));
				drag((p) => mapItems(p, b.type, b.id, (x) => Object.assign({}, x, { fromMs: f, toMs: f + len })));
				g1.bubble = f; g1.bubbleLen = len; frame(); paintTl(); return;
			}
			if (g1.type === 'edge') {
				const base = g1.base, L = total();
				if (b.type === 'words' || b.type === 'photo') {
					const it = (b.type === 'words' ? base.words : base.photos).find((x) => x.id === b.id);
					let v = snap((g1.hit.edge === 'from' ? it.fromMs : it.toMs) + dMs, (q) => q.type === b.type && q.id === b.id);
					v = Math.round(g1.hit.edge === 'from' ? Math.max(0, Math.min(it.toMs - Cuts.MIN_BLOCK, v)) : Math.min(L, Math.max(it.fromMs + Cuts.MIN_BLOCK, v)));
					drag((p) => mapItems(p, b.type, b.id, (x) => Object.assign({}, x, g1.hit.edge === 'from' ? { fromMs: v } : { toMs: v })));
					const now = (b.type === 'words' ? E.p.words : E.p.photos).find((x) => x.id === b.id);
					g1.bubble = v; g1.bubbleLen = now ? now.toMs - now.fromMs : 0;
				} else if (b.type === 'shot') {
					/* the edge between two photos: one gets longer, the other as much shorter, each half a second at least */
					const ds = base.ds.slice(), i = g1.hit.edge === 'from' ? b.i - 1 : b.i;
					if (i < 0 || i + 1 >= ds.length) return;
					const edgeAt = ds.slice(0, i + 1).reduce((a2, q) => a2 + q, 0), v = snap(edgeAt + dMs, (q) => q.type === 'shot');
					const d = Math.max(Studio.MIN_PHOTO_MS - ds[i], Math.min(ds[i + 1] - Studio.MIN_PHOTO_MS, v - edgeAt));
					ds[i] += d; ds[i + 1] -= d;
					drag((p) => Object.assign({}, p, { shots: p.shots.map((s, k) => Object.assign({}, s, { weight: ds[k] })) }));
					g1.bubble = edgeAt + d; g1.bubbleLen = ds[b.i];
				} else if (b.type === 'part') {
					/* a part's end: trims it, or outwards again up to what the file has or the neighbour uses */
					const p0 = g1.parts0[b.i], now = g1.hit.edge === 'from' ? Cuts.trimStart(g1.parts0, b.i, p0.fromMs + dMs, fileLen(), fileStart()) : Cuts.trimEnd(g1.parts0, b.i, p0.toMs + dMs, fileLen());
					drag((p) => withParts(Object.assign({}, p, { words: base.words, photos: base.photos }), g1.parts0, now));
					const np = E.p.parts[b.i]; g1.bubble = Cuts.startOf(E.p.parts, b.i) + (g1.hit.edge === 'to' ? np.toMs - np.fromMs : 0); g1.bubbleLen = np.toMs - np.fromMs;
				}
				frame(); paintTl();
			}
		},
		up: (e) => {
			const g1 = S.g;
			if (!(e.pointerId in S.ptr)) return;
			const last = S.ptr[e.pointerId];
			delete S.ptr[e.pointerId];
			if (!g1) return Drag.stop();
			if (g1.type === 'pinch') { if (!Object.keys(S.ptr).length) { S.g = null; Drag.stop(); paintTl(); } return; }
			if (e.pointerId !== g1.id) return;
			S.g = null; S.ptr = {}; Drag.stop(); clearTimeout(g1.hold);
			/* a drag the system takes over keeps what was dragged, as if let go there (Undo takes it back) */
			const gone = e.type === 'pointercancel';
			if (g1.type === 'edge' || g1.type === 'move') { commit(); if (gone) paint(); return; }
			if (g1.type === 'lift') {
				putDown(g1, gone ? last : e.clientX); return;
			}
			if (gone) { paint(); return; }
			if (g1.type === 'pending') {
				/* a tap: choose the block (again: let go), or let go on empty space */
				const b = g1.hit && g1.hit.b;
				S.slider = null;
				if (!b || isSel(b)) S.sel = null;
				else { S.sel = b.type === 'part' ? { type: 'part', i: b.i } : { type: b.type, id: b.id }; S.tab = { words: 'words', photo: 'picture', shot: 'picture', part: 'trim', music: 'sound' }[b.type]; }
				stopPlay(); paint();
			}
			paintTl();
		},
	});
	/** a photo held and moved: in where it was let go, at [x] on screen */
	function putDown(g1, x) {
		const b = g1.hit.b, t = tOf(x - g1.left), bs = blocks().filter((q) => q.type === 'shot');
		const to = Math.max(0, bs.findIndex((q) => t < q.to) < 0 ? bs.length - 1 : bs.findIndex((q) => t < q.to));
		if (to !== b.i) edit((p) => { const sh = p.shots.slice(); const [moved] = sh.splice(b.i, 1); sh.splice(to, 0, moved); return Object.assign({}, p, { shots: sh }); });
		S.sel = { type: 'shot', id: b.id }; paint();
	}
	tl.addEventListener('wheel', (e) => {
		/* lanes that don't all fit scroll with the wheel; Shift, or a sideways swipe, still moves along */
		if (!e.ctrlKey && !e.metaKey && !e.shiftKey && Math.abs(e.deltaY) > Math.abs(e.deltaX) && tl.scrollHeight > tl.clientHeight + 1) return;
		e.preventDefault();
		if (e.ctrlKey || e.metaKey) { S.autoFit = false; S.pps = Math.max(2, Math.min(400, S.pps * Math.exp(-e.deltaY / 300))); paintTl(); }
		else { stopPlay(); seek(S.t + ((e.deltaX || e.deltaY) / S.pps) * 1000); }
	}, { passive: false });
	tl.addEventListener('keydown', (e) => {
		if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') { e.preventDefault(); seek(S.t + (e.key === 'ArrowLeft' ? -1 : 1) * (e.shiftKey ? 5000 : 1000)); }
		else if (e.key === 'Home') { e.preventDefault(); seek(0); } else if (e.key === 'End') { e.preventDefault(); seek(total()); }
	});

	/* ---------- the picture's gestures: choose words or a photo, drag and pinch them; a tap elsewhere plays or pauses */
	const wordHit = (x, y) => { const g = prev.getContext('2d'); return wordsAt(S.t).slice().reverse().find((w) => { const L = WordsLayout.layout(w, pv.W, pv.H, g); return L && x >= L.box.l - 8 && x <= L.box.r + 8 && y >= L.box.t - 8 && y <= L.box.b + 8; }); };
	prev.addEventListener('pointerdown', (e) => {
		if (e.button !== 0 && e.pointerType === 'mouse') return;
		const box = prev.getBoundingClientRect(), x = e.clientX - box.left, y = e.clientY - box.top;
		S.pptr[e.pointerId] = [e.clientX, e.clientY];
		Drag.start('cs-pic', e);
		const ids = Object.keys(S.pptr);
		const sel = S.sel;
		if (ids.length === 2 && S.pg && S.pg.target) {
			/* two fingers on what is chosen: pinch to size it */
			const [a, b] = ids.map((k) => S.pptr[k]);
			S.pg.pinch = { gap: Math.max(10, Math.hypot(a[0] - b[0], a[1] - b[1])) };
			const it = S.pg.target.type === 'words' ? E.p.words.find((w) => w.id === S.pg.target.id) : E.p.photos.find((p) => p.id === S.pg.target.id);
			S.pg.scale0 = it ? (S.pg.target.type === 'words' ? it.scale : it.size) : 1;
			return;
		}
		if (ids.length > 1) return;
		const w = wordHit(x, y), onSel = (type, id) => sel && sel.type === type && sel.id === id;
		let target = null;
		if (w) target = { type: 'words', id: w.id };
		else if (video) { const p = overPhotos(S.t).find((q) => q.look === 'corner' && q.img && (() => { const b = VS.cornerRect(q, pv.W, pv.H, q.img.naturalWidth, q.img.naturalHeight, false); return x >= b.x && x <= b.x + b.w && y >= b.y && y <= b.y + b.h; })()); if (p) target = { type: 'photo', id: p.id }; }
		else if (sel && sel.type === 'shot' && E.p.fill) { const [i] = shotIndex(S.t); if (E.p.shots[i] && E.p.shots[i].id === sel.id) target = { type: 'shot', id: sel.id }; }
		S.pg = { id: e.pointerId, x0: e.clientX, y0: e.clientY, lx: e.clientX, ly: e.clientY, box, target, chosen: target && onSel(target.type, target.id), moved: false };
		if (S.pg.chosen) { stopPlay(); begin(); const it = target.type === 'words' ? w : null; if (it) { const L = WordsLayout.layout(it, pv.W, pv.H, prev.getContext('2d')); S.pg.c0 = [(L.box.l + L.box.r) / 2 / pv.W, (L.box.t + L.box.b) / 2 / pv.H]; } }
		e.preventDefault();
	});
	Drag.on('cs-pic', {
		move: (e) => {
			const g1 = S.pg;
			if (!dlg.isConnected || !g1) return Drag.stop();
			if (!(e.pointerId in S.pptr)) return;
			S.pptr[e.pointerId] = [e.clientX, e.clientY];
			const tg = g1.target;
			if (g1.pinch && tg) {
				const ids = Object.keys(S.pptr); if (ids.length < 2) return;
				const [a, b] = ids.map((k) => S.pptr[k]), k = Math.hypot(a[0] - b[0], a[1] - b[1]) / g1.pinch.gap;
				if (tg.type === 'words') drag((p) => mapItems(p, 'words', tg.id, (w) => Object.assign({}, w, { scale: Math.round(Math.max(0.5, Math.min(2, g1.scale0 * k)) * 100) / 100 })));
				else if (tg.type === 'photo') { const sizes = ['s', 'm', 'l'], at = Math.max(0, Math.min(2, sizes.indexOf(g1.scale0) + (k > 1.25 ? 1 : k < 0.8 ? -1 : 0))); drag((p) => mapItems(p, 'photo', tg.id, (x) => Object.assign({}, x, { size: sizes[at] }))); }
				frame(); return;
			}
			if (e.pointerId !== g1.id) return;
			if (!g1.moved && Math.hypot(e.clientX - g1.x0, e.clientY - g1.y0) > 6) g1.moved = true;
			if (!g1.moved || !g1.chosen) return;
			if (tg.type === 'words') {
				/* the middle of the words follows the finger, snapping to the centre lines */
				let nx = g1.c0[0] + (e.clientX - g1.x0) / pv.W, ny = g1.c0[1] + (e.clientY - g1.y0) / pv.H;
				const gx = Math.abs(nx - 0.5) < 0.025, gy = Math.abs(ny - 0.5) < 0.025;
				if ((gx || gy) && !(S.guide && S.guide.x === gx && S.guide.y === gy)) snapTick();
				if (gx) nx = 0.5; if (gy) ny = 0.5;
				S.guide = gx || gy ? { x: gx, y: gy } : null;
				drag((p) => mapItems(p, 'words', tg.id, (w) => Object.assign({}, w, { x: Math.round(Math.max(0, Math.min(1, nx)) * 1000) / 1000, y: Math.round(Math.max(0, Math.min(1, ny)) * 1000) / 1000 })));
			} else if (tg.type === 'photo') {
				const corner = (e.clientY - g1.box.top < g1.box.height / 2 ? 't' : 'b') + (e.clientX - g1.box.left < g1.box.width / 2 ? 'l' : 'r');
				drag((p) => mapItems(p, 'photo', tg.id, (x) => Object.assign({}, x, { corner })));
			} else if (tg.type === 'shot') {
				const dx = e.clientX - g1.lx, dy = e.clientY - g1.ly; g1.lx = e.clientX; g1.ly = e.clientY;
				drag((p) => Object.assign({}, p, { shots: p.shots.map((s) => (s.id === tg.id ? Object.assign({}, s, { fx: Math.max(-1, Math.min(1, (s.fx || 0) - (dx / pv.W) * 2)), fy: Math.max(-1, Math.min(1, (s.fy || 0) - (dy / pv.H) * 2)) }) : s)) }));
			}
			frame();
		},
		up: (e) => {
			const g1 = S.pg;
			if (!(e.pointerId in S.pptr)) return;
			delete S.pptr[e.pointerId];
			if (!g1) return Drag.stop();
			if (Object.keys(S.pptr).length) return; // a finger of a pinch is still down
			S.pg = null; S.pptr = {}; S.guide = null; Drag.stop();
			commit(); // whatever the drag or pinch changed is one step (nothing, if it changed nothing)
			/* taken over by the system: what was dragged is kept, and it was no tap */
			if (e.type === 'pointercancel') { paint(); return; }
			if (g1.chosen && (g1.moved || g1.pinch)) return;
			if (g1.pinch) { frame(); return; }
			if (g1.target && !g1.moved && !g1.chosen && g1.target.type !== 'shot') { S.sel = { type: g1.target.type, id: g1.target.id }; S.tab = g1.target.type === 'words' ? 'words' : 'picture'; S.slider = null; stopPlay(); paint(); return; }
			/* Track subject: a tap on another person follows them; anywhere else plays or pauses, as before */
			if (!g1.moved && !g1.pinch && !(tracked() && followTap((e.clientX - g1.box.left) / g1.box.width, (e.clientY - g1.box.top) / g1.box.height))) toggle();
			frame();
		},
	});

	/* ---------- adding things */
	const picker = h('input', { type: 'file', accept: 'image/*', multiple: true, hidden: true });
	let pickFor = null;
	picker.addEventListener('change', async () => { const files = Array.from(picker.files || []).filter((f) => /^image\//.test(f.type)); picker.value = ''; const fn = pickFor; pickFor = null; if (fn) fn(files); });
	const choose = (multiple, then) => { picker.multiple = multiple; pickFor = then; picker.click(); };
	async function blobsOf(files) { const out = []; for (const f of files) { const b = await asBlob(f); if (b) out.push(b); } if (out.length < files.length) toast('Some of those couldn’t be opened as pictures.'); return out; }
	/* What is read in (photos, a song) can come after Clip Studio has closed: it lands in the project all the same, once
	   (Studios.land). Clip Studio's audio stays until the reading is over. */
	const reads = new Set();
	const reading = (job) => { reads.add(job); job.finally(() => reads.delete(job)); return job; };
	const land = (fn) => Studios.land(key, fn, () => E.p);
	/** [files] read as photos, then [change](blobs) to the project */
	const addRead = (files, change) => reading(blobsOf(files).then((blobs) => (blobs.length ? land(change(blobs)) : null)));
	/** photos into a sound project, in order at the end (each as long as the others) */
	const shotsIn = (blobs) => (p) => {
		const list = blobs.slice(0, Math.max(0, 20 - p.shots.length));
		if (!list.length) { toast('That’s 20 photos already.'); return p; }
		const each = p.shots.length ? p.shots.reduce((sum, x) => sum + x.weight, 0) / p.shots.length : 1;
		return Object.assign({}, p, { shots: p.shots.concat(list.map((blob) => ({ id: newId(), blob, weight: each, fx: 0, fy: 0 }))) });
	};
	/** photos over a video from [from] on, one after another, [each] ms long; the ones made are in [made] */
	const overIn = (blobs, each, from, made = []) => (p) => {
		const end = Math.max(1, Cuts.total(p.parts));
		let at = Math.max(0, Math.min(from, end - 1000));
		made.length = 0;
		for (const blob of blobs) { if (at >= end - 300) continue; made.push({ id: newId(), blob, look: 'corner', corner: 'tr', size: 'm', fromMs: Math.round(at), toMs: Math.round(Math.min(end, at + each)), zoom: true, fade: true }); at += each; }
		if (made.length < blobs.length) toast((blobs.length - made.length) + ' didn’t fit before the end of the video.');
		return made.length ? Object.assign({}, p, { photos: p.photos.concat(made) }) : p;
	};
	/** photos over a video at the playhead */
	function addOver(blobs, each) {
		const made = [];
		edit(overIn(blobs, each, S.t, made));
		if (!made.length) return;
		S.sel = { type: 'photo', id: made[0].id }; S.tab = 'picture'; paint();
	}
	const addPhotosNow = () => { stopPlay(); if (video) { S.sheet = { add: 'computer' }; paint(); } else choose(true, (files) => { S.tab = 'picture'; addRead(files, shotsIn); }); };
	/** pictures from the recording, from the PC: through the clip (sound) or the whole recording (the add sheet) */
	async function framesFromRecording(times) {
		if (state.link !== 'connected') { toast('Connect to the PC to take pictures from the recording.'); return []; }
		const byFile = new Map();
		for (const [f, ms] of times) { if (!byFile.has(f)) byFile.set(f, []); byFile.get(f).push(Math.round(ms)); }
		const got = [];
		let error = null;
		for (const [file, ts] of byFile) {
			const res = await command('recording.frames', { file, times: ts, width: 1920 });
			if (!res.ok) { error = res.error; continue; }
			for (const f of (res.data && res.data.frames) || []) { const b = await asBlob('/frame/' + encodeURIComponent(f.token)); if (b) got.push(b); }
		}
		if (!got.length) toast(error === 'unknown_recording' ? 'The PC can’t find this recording. It may have been moved.' : error === 'unknown_command' ? 'Update OBS Director on the PC to take pictures from the recording.' : 'The PC couldn’t take pictures from the recording.');
		return got;
	}
	async function fromRecording() {
		if (video) { S.sheet = { add: 'recording' }; return paint(); }
		const room = 20 - E.p.shots.length;
		if (room <= 0) return toast('That’s 20 photos already.');
		const n = Math.min(8, room), wanted = [];
		for (let k = 0; k < n; k++) { const [i, ft] = Cuts.at(E.p.parts, (total() * (k + 0.5)) / n); const at = toObsFile(r, ft); if (at && E.p.parts[i]) wanted.push(at); }
		if (!wanted.length) return toast('This clip isn’t in an OBS recording.');
		S.fetching = true; paintTools();
		reading(framesFromRecording(wanted).then((got) => {
			S.fetching = false;
			if (!got.length) return paint();
			S.tab = 'picture';
			return land(shotsIn(got));
		}));
	}
	const songPicker = h('input', { type: 'file', accept: 'audio/*', hidden: true });
	songPicker.addEventListener('change', async () => {
		const f = songPicker.files && songPicker.files[0];
		songPicker.value = '';
		if (!f) return;
		S.loadingMusic = true; paintTools();
		reading(openSong(f).then((ok) => {
			S.loadingMusic = false;
			if (!ok) return paint();
			const lengthMs = Math.round(musicBuf.duration * 1000);
			S.sel = { type: 'music', id: 'music' }; S.tab = 'sound';
			return land((p) => Object.assign({}, p, { music: Object.assign({ only: false, volume: 0.3, duck: true, fade: true }, p.music || {}, { name: f.name, blob: f, lengthMs, startMs: 0 }) }));
		}));
	});
	async function openSong(blob, kept = false) {
		try {
			musicBuf = await ac.decodeAudioData(await blob.arrayBuffer());
			const c0 = musicBuf.getChannelData(0), c1 = musicBuf.numberOfChannels > 1 ? musicBuf.getChannelData(1) : c0;
			S.musicPeaks = peaksOf(c0, c1, musicBuf.sampleRate); S.musicBlob = blob;
			S.songBad = false;
			return true;
		} catch {
			toast(kept ? 'This browser can’t play the song in this project. It’s kept with it.' : 'This browser couldn’t open that song. Try an MP3 or M4A file.');
			return false;
		}
	}
	const newWords = (kind) => {
		stopPlay();
		const at = Math.max(0, Math.min(S.t, total() - 1000)), L = total();
		const w = kind === 'title' ? { kind, look: 'blue', fromMs: 0, toMs: Math.min(L, 5000) } : kind === 'lower' ? { kind, look: 'blue', fromMs: at, toMs: Math.min(L, at + 8000) } : { kind, look: video ? 'plain' : 'plain', fromMs: at, toMs: Math.min(L, at + 4000) };
		S.sheet = { word: Object.assign({ id: newId(), text: '', line2: '', x: -1, y: -1, scale: 1 }, w, { fromMs: Math.round(w.fromMs), toMs: Math.round(w.toMs) }), isNew: true };
		paint();
	};

	/* ---------- cutting (the Trim tab), as the app's: always on the parts, words and photos follow */
	const cutWith = (fn, word) => { stopPlay(); const old = E.p.parts, now = fn(old); if (now === old) { toast(word); return false; } edit((p) => withParts(p, old, now)); S.sel = null; return true; };
	const split = () => cutWith((ps) => Cuts.split(ps, S.t), 'Move the line into a part, at least 0.3 s from its ends, to split it.');
	const cutBefore = () => { const t = S.t; if (cutWith((ps) => Cuts.cutRange(ps, 0, t), 'There’s nothing before the line to cut, or the video would be too short.')) seek(0); };
	const cutAfter = () => cutWith((ps) => Cuts.cutRange(ps, S.t, Cuts.total(ps)), 'There’s nothing after the line to cut, or the video would be too short.');
	const cutTo = () => { const a = Math.min(S.mark, S.t), b = Math.max(S.mark, S.t); S.mark = null; if (b - a < Cuts.MIN_PART) { toast('Move the line to where the cut ends, then tap Cut to here.'); return paint(); } if (cutWith((ps) => Cuts.cutRange(ps, a, b), 'That would leave the video too short.')) { seek(a); toast('Cut out ' + (Math.round((b - a) / 100) / 10).toFixed(1) + ' s. Undo brings it back.'); } paint(); };
	const firstParts = () => (video ? [{ path: 'v', fromMs: 0, toMs: S.vlen, fileMs: S.fileMs0 }] : Cuts.ofClip(c));
	const isCut = () => JSON.stringify(E.p.parts) !== JSON.stringify(firstParts());
	const bringBack = () => { stopPlay(); const old = E.p.parts, now = firstParts(); edit((p) => Object.assign({}, p, { parts: now, words: p.words.map((w) => { const a = Cuts.carry(w.fromMs, old, now); return a == null ? w : Object.assign({}, w, { fromMs: a, toMs: a + (w.toMs - w.fromMs) }); }), photos: p.photos.map((x) => { const a = Cuts.carry(x.fromMs, old, now); return a == null ? x : Object.assign({}, x, { fromMs: a, toMs: a + (x.toMs - x.fromMs) }); }) })); toast('Everything cut is back.'); };

	/* ---------- the chrome: top bar, transport, tools, tabs */
	const dlg = h('dialog.studio.cs', { 'aria-label': 'Clip Studio', tabindex: '-1' });
	const topHost = h('div.cs-top-host'), trHost = h('div.cs-tr-host'), toolsHost = h('div.cs-tools-host'), tabsHost = h('div.cs-tabs-host'), sheetHost = h('div.st-sheet-host'), viewer = h('div.st-viewer');
	const fullBar = h('div.cs-fullbar');
	const timeEl = h('div.cs-time');
	const body = h('div.ex-col.cs-col', topHost, h('div.cs-room', pictureBox, trHost, finding, tl), toolsHost, tabsHost);
	dlg.append(body, fullBar, viewer, sheetHost, picker, songPicker);
	function paintTime() { timeEl.replaceChildren(h('b', shortTime(S.t)), h('span', ' / ' + clipLength(total()))); }
	/** the other clips there is something to go to: those with a project */
	const otherClips = () => r.clips.filter((x) => x.id !== c.id && hasProjects(x));
	const menu = () => [video ? ['What’s in this video', () => { S.sheet = 'whatsin'; paint(); }] : otherClips().length ? ['Choose another clip', () => { S.sheet = 'clips'; paint(); }] : null,
		['Rename project', () => nameProject(E.p.name, (name) => { E.p = Object.assign({}, E.p, { name, updatedAt: Date.now() }); keepNow(); paintTop(); })], ['Start again', () => { S.sheet = 'again'; paint(); }, true]].filter(Boolean);
	function paintTop() {
		/* the project's name, under the clip's and whether it is saved */
		const state = S.saving ? 'saving…' : S.failed ? 'not saved' : 'saved';
		const old = topHost.firstChild;
		const sig = JSON.stringify([state, E.p.name, !!S.exporting]);
		if (old && old.dataset.sig === sig) return; // the ⋮ menu may be open
		const small = [h('span.cs-of', clipName(c, r)), h('span', ' · ' + state)];
		const bar = edTop({ small, title: E.p.name, closeName: 'Close the project', onclose: close, action: 'Export', actionOff: !!S.exporting, onaction: () => { stopPlay(); S.sheet = { moment: Math.round(S.t) }; paint(); }, menu: menu() });
		bar.dataset.sig = sig;
		/* drawn again when "saving…" turns to "saved": its key keeps the focus */
		const held = old && old.contains(document.activeElement) && document.activeElement.dataset.key;
		topHost.replaceChildren(bar);
		if (held) bar.querySelector('[data-key="' + held + '"]')?.focus();
	}
	function paintTransport() {
		const tr = edTransport({ left: timeEl, playing: S.playing, onplay: toggle, playName: S.playing ? 'Pause' : 'Play',
			right: [edIcon('undo', 'Undo', undo, { key: 'undo', title: 'Undo (Ctrl+Z)', off: !E.back.length }), edIcon('redo', 'Redo', redo, { key: 'redo', title: 'Redo (Ctrl+Shift+Z)', off: !E.fwd.length }),
				edIcon('zoomOut', 'Zoom the timeline out', () => zoomBy(1 / 1.6), { key: 'tl-zoom-out', size: 20 }), edIcon('zoomIn', 'Zoom the timeline in', () => zoomBy(1.6), { key: 'tl-zoom-in', size: 20 }), edIcon('full', 'Full screen', () => { S.full = true; paint(); }, { key: 'full' })] });
		trHost.replaceChildren(tr);
		paintTime();
	}
	/** an inline slider in place of the tool row, with a Done key; the sound changes as it is dragged */
	function sliderRow(label, value, min, max, text, set) {
		const range = h('input.cs-range', { type: 'range', min, max, value, 'aria-label': label });
		const out = h('b.cs-range-v', text(value));
		range.addEventListener('pointerdown', () => begin());
		range.addEventListener('input', () => { out.textContent = text(+range.value); set(+range.value); if (S.playing) { stopPlay(); play(); } });
		range.addEventListener('change', () => commit());
		setTimeout(() => fillRange(range), 0);
		return h('div.ex-tools.cs-slider', { role: 'group', 'aria-label': label }, edKey('Done', 'chevDown', () => { commit(); S.slider = null; paint(); }, { key: 'slider-done', name: 'Done with ' + label.toLowerCase() }), h('span.cs-range-l', label), range, out);
	}
	const shapeIcon = (ratio) => { const w = ratio >= 1 ? 18 : 18 * ratio, hh = ratio >= 1 ? 18 / ratio : 18; const el = h('span.cs-shape', { style: { width: w + 'px', height: hh + 'px', margin: (22 - hh) / 2 + 'px 0' } }); return el; };
	const shapeKey = (id, label, ratio) => { const k = edKey(label, 'aspect', () => edit((p) => Object.assign({}, p, { shape: id })), { on: (E.p.shape || null) === id, key: 'shape-' + (id || 'film'), name: label === 'As filmed' ? 'As filmed: the video’s own shape' : 'Shape ' + label, hint: id ? Studio.shapes[id].hint : '' }); k.firstChild.replaceWith(shapeIcon(ratio)); return k; };
	const betweenKey = () => edKey({ dissolve: 'Dissolve', fade: 'Fade', cut: 'Cut' }[E.p.between], 'between', () => edit((p) => Object.assign({}, p, { between: { dissolve: 'fade', fade: 'cut', cut: 'dissolve' }[p.between] })), { on: E.p.between !== 'cut', key: 'between', name: 'Between photos: ' + E.p.between + '. Tap for the next' });
	const zoomKey = () => edKey('Slow zoom', 'search', () => edit((p) => Object.assign({}, p, { zoom: !p.zoom })), { on: E.p.zoom, key: 'slow-zoom' });
	const fillKey = () => edKey(E.p.fill ? 'Fill' : 'Fit', 'aspect', () => edit((p) => Object.assign({}, p, { fill: !p.fill })), { on: !!E.p.fill, key: 'fill', name: E.p.fill ? 'Fill the frame (tap to fit the whole picture)' : 'Fit the whole picture (tap to fill the frame)' });
	const done = () => edKey('Done', 'chevDown', () => { S.sel = null; S.slider = null; paint(); }, { key: 'done', name: 'Done: let go' });
	function paintTools() {
		const p = E.p, sel = S.sel;
		let row;
		if (S.slider) {
			const m = p.music;
			row = S.slider === 'music-vol' ? sliderRow('Music volume', Math.round(m.volume * 100), 0, 100, (v) => v + '%', (v) => drag((q) => Object.assign({}, q, { music: Object.assign({}, q.music, { volume: v / 100 }) })))
				: S.slider === 'music-start' ? sliderRow('Song starts at', Math.round(m.startMs / 1000), 0, Math.max(0, Math.round((m.lengthMs - Math.min(total(), m.lengthMs)) / 1000)), (v) => clipLength(v * 1000), (v) => drag((q) => Object.assign({}, q, { music: Object.assign({}, q.music, { startMs: v * 1000 }) })))
					: sliderRow('Clip sound volume', Math.round(p.soundVolume * 100), 0, 150, (v) => v + '%', (v) => drag((q) => Object.assign({}, q, { soundVolume: v / 100 })));
			toolsHost.replaceChildren(row); return;
		}
		if (S.mark != null) {
			toolsHost.replaceChildren(h('div.ex-tools.cs-mark', h('span.cs-mark-l', 'Move the line to where the cut ends'), edKey('Cancel', 'close', () => { S.mark = null; paint(); }, { key: 'cancel-cut', name: 'Cancel cutting' }), edKey('Cut to here', 'cut', cutTo, { main: true, key: 'cut-to' })));
			return;
		}
		const w = sel && sel.type === 'words' && p.words.find((x) => x.id === sel.id);
		const ph = sel && sel.type === 'photo' && p.photos.find((x) => x.id === sel.id);
		const shI = sel && sel.type === 'shot' ? p.shots.findIndex((x) => x.id === sel.id) : -1;
		const part = sel && sel.type === 'part' && p.parts[sel.i];
		const lay = sel && sel.type === 'layer' && p.layers.find((l) => l.id === sel.id);
		if (w) row = [done(), edKey('Edit', 'edit', () => { S.sheet = { word: Object.assign({}, w) }; paint(); }, { key: 'w-edit', on: false }), edKey('Look', 'contrast', () => { S.sheet = { word: Object.assign({}, w), look: true }; paint(); }, { key: 'w-look' }),
			edKey('Bigger', 'bigger', () => edit((q) => mapItems(q, 'words', w.id, (x) => Object.assign({}, x, { scale: Math.min(2, Math.round((x.scale || 1) * 1.15 * 100) / 100) }))), { key: 'w-bigger', off: (w.scale || 1) >= 2 }),
			edKey('Smaller', 'smaller', () => edit((q) => mapItems(q, 'words', w.id, (x) => Object.assign({}, x, { scale: Math.max(0.5, Math.round((x.scale || 1) / 1.15 * 100) / 100) }))), { key: 'w-smaller', off: (w.scale || 1) <= 0.5 }),
			edKey('Copy', 'copy', () => { const L = w.toMs - w.fromMs, at = Math.min(Math.max(0, total() - L), w.toMs), cp = Object.assign({}, w, { id: newId(), fromMs: at, toMs: Math.min(total(), at + L) }); edit((q) => Object.assign({}, q, { words: q.words.concat([cp]) })); S.sel = { type: 'words', id: cp.id }; paint(); }, { key: 'w-copy' }),
			edKey('Delete', 'trash', () => { edit((q) => Object.assign({}, q, { words: q.words.filter((x) => x.id !== w.id) })); S.sel = null; paint(); }, { negative: true, key: 'w-delete' })];
		else if (ph) row = [done(), edKey(VS.lookName(ph.look), 'photo', () => edit((q) => mapItems(q, 'photo', ph.id, (x) => Object.assign({}, x, { look: { corner: 'full', full: 'beside', beside: 'corner' }[x.look] }))), { key: 'p-look', name: 'How it shows: ' + VS.lookName(ph.look) + '. Tap for the next' }),
			ph.look === 'corner' ? edKey({ s: 'Small', m: 'Medium', l: 'Large' }[ph.size], 'aspect', () => edit((q) => mapItems(q, 'photo', ph.id, (x) => Object.assign({}, x, { size: { s: 'm', m: 'l', l: 's' }[x.size] }))), { key: 'p-size', name: 'Size: ' + ph.size + '. Tap for the next' }) : null,
			edKey('Slow zoom', 'search', () => edit((q) => mapItems(q, 'photo', ph.id, (x) => Object.assign({}, x, { zoom: !x.zoom }))), { on: ph.zoom, key: 'p-zoom' }),
			edKey('Fade', 'between', () => edit((q) => mapItems(q, 'photo', ph.id, (x) => Object.assign({}, x, { fade: !x.fade }))), { on: ph.fade, key: 'p-fade' }),
			edKey('Change', 'upload', () => choose(false, (files) => addRead(files, ([b]) => (q) => mapItems(q, 'photo', ph.id, (x) => Object.assign({}, x, { blob: b })))), { key: 'p-change' }),
			edKey('Copy', 'copy', () => { const L = ph.toMs - ph.fromMs, at = Math.min(Math.max(0, total() - L), ph.toMs), cp = Object.assign({}, ph, { id: newId(), fromMs: at, toMs: Math.min(total(), at + L) }); edit((q) => Object.assign({}, q, { photos: q.photos.concat([cp]) })); S.sel = { type: 'photo', id: cp.id }; paint(); }, { key: 'p-copy' }),
			edKey('Delete', 'trash', () => { edit((q) => Object.assign({}, q, { photos: q.photos.filter((x) => x.id !== ph.id), cover: q.cover === ph.id ? '' : q.cover })); S.sel = null; toast('Photo deleted'); paint(); }, { negative: true, key: 'p-delete' })];
		else if (shI >= 0) row = [done(), edKey('Earlier', 'back', () => edit((q) => { const sh = q.shots.slice(); [sh[shI - 1], sh[shI]] = [sh[shI], sh[shI - 1]]; return Object.assign({}, q, { shots: sh }); }), { key: 's-earlier', off: shI === 0 }),
			edKey('Later', 'chev', () => edit((q) => { const sh = q.shots.slice(); [sh[shI + 1], sh[shI]] = [sh[shI], sh[shI + 1]]; return Object.assign({}, q, { shots: sh }); }), { key: 's-later', off: shI === p.shots.length - 1 }),
			edKey('Change', 'upload', () => choose(false, (files) => { const id = p.shots[shI].id; addRead(files, ([b]) => (q) => Object.assign({}, q, { shots: q.shots.map((s) => (s.id === id ? Object.assign({}, s, { blob: b, fx: 0, fy: 0 }) : s)) })); }), { key: 's-change' }),
			fillKey(),
			edKey('Delete', 'trash', () => { const id = p.shots[shI].id; edit((q) => Object.assign({}, q, { shots: q.shots.filter((s) => s.id !== id), cover: q.cover === id ? '' : q.cover })); S.sel = null; paint(); }, { negative: true, key: 's-delete' })];
		else if (part) row = [done(), edKey('Split', 'split', split, { key: 'split', name: 'Split at the line' }), edKey('Volume', 'volume', () => { S.slider = 'sound-vol'; paint(); }, { key: 'part-volume', name: 'Clip sound volume' }),
			edKey('Cut before', 'cutBefore', cutBefore, { key: 'cut-before', name: 'Cut before the line' }), edKey('Cut after', 'cutAfter', cutAfter, { key: 'cut-after', name: 'Cut after the line' }),
			edKey('Delete', 'trash', () => cutWith((ps) => Cuts.delete(ps, sel.i), 'The last part can’t go.'), { negative: true, key: 'part-delete', off: p.parts.length <= 1 || total() - (part.toMs - part.fromMs) < Cuts.MIN_TOTAL })];
		else if (sel && sel.type === 'music' && p.music) row = [done(), edKey('Change', 'music', () => songPicker.click(), { key: 'm-change', busy: S.loadingMusic }), edKey('Volume', 'volume', () => { S.slider = 'music-vol'; paint(); }, { key: 'm-volume', name: 'Music volume' }),
			edKey('Starts at', 'clock', () => { S.slider = 'music-start'; paint(); }, { key: 'm-start', name: 'Where in the song it starts', off: p.music.lengthMs <= total() + 1000 }),
			edKey(p.music.only ? 'Music only' : 'With the clip', 'peak', () => edit((q) => Object.assign({}, q, { music: Object.assign({}, q.music, { only: !q.music.only }) })), { key: 'm-only', name: p.music.only ? 'Music only, without the clip’s sound. Tap to keep the clip’s sound' : 'The clip’s sound with the music. Tap for music only' }),
			p.music.only ? null : edKey('Lower for speech', 'volDown', () => edit((q) => Object.assign({}, q, { music: Object.assign({}, q.music, { duck: !q.music.duck }) })), { on: p.music.duck, key: 'm-duck' }),
			edKey('Fade', 'between', () => edit((q) => Object.assign({}, q, { music: Object.assign({}, q.music, { fade: !q.music.fade }) })), { on: p.music.fade, key: 'm-fade' }),
			edKey('Delete', 'trash', () => { stopPlay(); edit((q) => Object.assign({}, q, { music: null })); S.sel = null; paint(); }, { negative: true, key: 'm-delete' })];
		else if (lay) {
			const what = { WORDS: [edKey('Add words', 'plus', () => newWords('text'), { main: true, key: 'l-add' }), edKey('Delete all words', 'trash', () => { edit((q) => Object.assign({}, q, { words: [] })); S.sel = null; paint(); }, { negative: true, off: !p.words.length, key: 'l-delete' })],
				PHOTOS: [edKey('Add photos', 'plus', addPhotosNow, { main: true, key: 'l-add' }), edKey('Delete all photos', 'trash', () => { edit((q) => Object.assign({}, q, { shots: [], photos: [], cover: '' })); S.sel = null; paint(); }, { negative: true, off: !(p.shots.length || p.photos.length), key: 'l-delete' })],
				MUSIC: [edKey(p.music ? 'Change music' : 'Add music', 'music', () => songPicker.click(), { main: !p.music, key: 'l-add' }), edKey('Delete music', 'trash', () => { edit((q) => Object.assign({}, q, { music: null })); S.sel = null; paint(); }, { negative: true, off: !p.music, key: 'l-delete' })],
				VIDEO: [h('span.cs-note', 'The video itself: choose a part on it to cut')], VIDEO_SOUND: [edKey('Volume', 'volume', () => { S.slider = 'sound-vol'; paint(); }, { key: 'l-volume', name: 'Clip sound volume' }), edKey('Edit audio', 'cut', editAudio, { key: 'l-edit-audio' })] }[lay.kind];
			row = [done(), ...what];
		} else row = {
			/* what isn't a shape comes first, then a thin line, then the shapes from the most upright to the widest */
			canvas: () => [fillKey(), ...(video ? [trackKey()] : []), h('span.cs-line', { 'aria-hidden': 'true' }), ...(video ? [shapeKey(null, 'As filmed', S.vratio || 16 / 9)] : []),
				...Object.entries(Studio.shapes).map(([id, x]) => shapeKey(id, x.label, x.full[0] / x.full[1]))],
			trim: () => [edKey('Split', 'split', split, { key: 'split', name: 'Split at the line' }), edKey('Cut before', 'cutBefore', cutBefore, { key: 'cut-before', name: 'Cut before the line' }), edKey('Cut after', 'cutAfter', cutAfter, { key: 'cut-after', name: 'Cut after the line' }),
				edKey('Cut out', 'cut', () => { stopPlay(); S.mark = S.t; S.sel = null; paint(); }, { main: true, key: 'cut-out', name: 'Cut out: marks the line, then move it to where the cut ends' }),
				isCut() ? edKey('Bring back cuts', 'restore', bringBack, { key: 'bring-back' }) : null],
			picture: () => [edKey('Add photos', 'plus', addPhotosNow, { main: true, key: 'add-photos' }), edKey(S.fetching ? 'Taking pictures…' : 'From the recording', 'film', fromRecording, { busy: S.fetching, key: 'from-recording' }), ...(video ? [] : [betweenKey(), zoomKey()])],
			sound: () => [edKey(p.music ? 'Music' : 'Add music', p.music ? 'music' : 'plus', () => { if (p.music) { S.sel = { type: 'music', id: 'music' }; paint(); } else songPicker.click(); }, { main: !p.music, busy: S.loadingMusic, key: 'add-music' }),
				edKey('Clip sound', 'volume', () => { S.slider = 'sound-vol'; paint(); }, { key: 'sound-volume', name: 'Clip sound volume' }), edKey('Edit audio', 'cut', editAudio, { key: 'edit-audio', name: 'Edit audio: the clip’s own ends and cut-outs' })],
			words: () => [edKey('Title', 'text', () => newWords('title'), { main: true, key: 'add-title' }), edKey('Lower third', 'list', () => newWords('lower'), { key: 'add-lower' }), edKey('Text', 'edit', () => newWords('text'), { key: 'add-text' })],
		}[S.tab]();
		/* the Canvas tab's keys share the width only where each has room for its name (a video has eight of them). Elsewhere the
		   row scrolls, opened at its start, where the keys that aren't a shape and the line are. As the phone app */
		const shapes = S.tab === 'canvas' && Array.isArray(row) && row.some((x) => x && x.classList.contains('cs-line'));
		const bar = edTools(row, { label: 'Tools', fit: shapes && innerWidth >= 600 && parseFloat(getComputedStyle(document.documentElement).fontSize) <= 20 });
		if (shapes) bar.classList.add('cs-shapes');
		/* drawn again after a choice, the row stays where it was scrolled to */
		const at = shapes && toolsHost.querySelector('.cs-shapes') ? toolsHost.querySelector('.cs-shapes').scrollLeft : 0;
		toolsHost.replaceChildren(bar);
		if (at) bar.scrollLeft = at;
	}
	function paintTabs() { const t = edTabs(Studio.cats, S.tab, (id) => { S.tab = id; S.sel = null; S.slider = null; S.mark = null; paint(); }); t.setAttribute('aria-label', 'Categories'); tabsHost.replaceChildren(t); rovingTabs(tabsHost); }

	/* ---------- the sheets: typing words, choosing photos, export, and the ⋮ menu's questions */
	const seg = (label, options, value, set) => h('div.st-seg', { role: 'radiogroup', 'aria-label': label }, options.map(([v, text]) => h('button' + (v === value ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(v === value), 'data-key': label + '-' + v, onclick: () => set(v) }, text)));
	/** the words typed but not added go: the sheet was added from, or cancelled */
	const dropDraft = () => {
		if (!S.draft) return;
		Drafts.set(key, null);
		S.draft = null;
		keepNow();
	};
	const closeSheet = () => { if (S.sheet && S.sheet.word) dropDraft(); S.sheet = null; paint(); };
	const sheet = (title, kids, onClose = closeSheet) => h('div.st-scrim', { onclick: (e) => { if (e.target === e.currentTarget) onClose(); } },
		h('div.st-sheet', { role: 'dialog', 'aria-label': title }, h('div.st-sheet-head', h('h3', title), h('button.st-icon.ex-icon', { type: 'button', 'aria-label': 'Close', onclick: onClose }, icon('close', 20))), ...kids));
	const lowerNames = () => { try { return JSON.parse(localStorage.getItem('od.lowerNames') || '[]'); } catch { return []; } };
	const keepName = (n) => { if (n) localStorage.setItem('od.lowerNames', JSON.stringify([n, ...lowerNames().filter((x) => x.toLowerCase() !== n.toLowerCase())].slice(0, 12))); };
	function wordSheet(o2) {
		const b = o2.word, label = VS.wordLabel(b.kind);
		const text = h('textarea.st-input.cs-words-in', { rows: 2, maxlength: 120, 'aria-label': b.kind === 'lower' ? 'Name' : 'Words', placeholder: b.kind === 'lower' ? 'Name' : 'What the words say' }, b.text);
		const line2 = h('input.st-input', { type: 'text', maxlength: 80, value: b.line2 || '', 'aria-label': 'Second line', placeholder: 'Second line (optional)' });
		const lookHost = h('div.st-field');
		/* kept as typed: with every key where a page on its way out can still write, in the project half a second after the
		   last one. No step for Undo: nothing is added yet. */
		const typed = () => {
			b.text = text.value;
			if (b.kind === 'lower') b.line2 = line2.value;
			S.draft = !o2.isNew || b.text.trim() || (b.line2 || '').trim() ? { word: Object.assign({}, b), isNew: !!o2.isNew } : null;
			Drafts.set(key, S.draft);
			E.p = Object.assign({}, E.p, { updatedAt: Date.now() });
			if (S.draft && !S.written) return keepNow();
			clearTimeout(keepTimer); keepTimer = setTimeout(keepNow, 500);
		};
		const paintLook = () => lookHost.replaceChildren(h('small', 'Look'), seg('Look', [['blue', 'Church blue'], ['white', 'White'], ['plain', 'Plain text']], b.look, (v) => { b.look = v; paintLook(); typed(); }));
		paintLook();
		const names = b.kind === 'lower' ? lowerNames() : [];
		const ok = () => {
			const t = text.value.trim();
			if (!t) return toast('Type the words first.');
			const nb = Object.assign({}, b, { text: t, line2: b.kind === 'lower' ? line2.value.trim() : '' });
			if (b.kind === 'lower') keepName(t);
			/* the words and the end of the draft are written together */
			const had = S.draft, was = E.p;
			if (had) { S.draft = null; Drafts.set(key, null); }
			edit((q) => Object.assign({}, q, { words: q.words.some((x) => x.id === nb.id) ? q.words.map((x) => (x.id === nb.id ? nb : x)) : q.words.concat([nb]) }));
			if (had && E.p === was) keepNow();
			S.sel = { type: 'words', id: nb.id }; S.tab = 'words'; S.sheet = null; paint();
		};
		text.addEventListener('input', typed);
		line2.addEventListener('input', typed);
		setTimeout(() => (o2.look ? lookHost.querySelector('.on') : text).focus(), 0);
		text.addEventListener('keydown', (e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); ok(); } });
		return sheet(label, [h('div.st-field', h('small', b.kind === 'lower' ? 'Name' : 'Words'), text),
			names.length ? h('div.vs-names', names.map((n) => h('button.btn.outline', { type: 'button', onclick: () => { text.value = n; typed(); } }, n))) : null,
			b.kind === 'lower' ? h('div.st-field', h('small', 'Second line'), line2) : null, lookHost,
			h('button.btn.primary.big', { type: 'button', 'data-key': 'words-ok', onclick: ok }, icon('check', 18), o2.isNew ? 'Add' : 'Done')]);
	}
	function addSheet(o2) {
		const st = o2.state || (o2.state = { tab: o2.add, mine: [], stills: null, chosen: [], each: 5000, loading: false });
		if (st.tab === 'recording' && !st.stills && !st.loading) {
			st.loading = true;
			const ob = obsRecordings().find((x) => x.file === o.file), T = (ob && ob.durationMs) || 0;
			(T ? framesFromRecording(Array.from({ length: 12 }, (_, i) => [o.file, Math.round(T * (i + 1) / 13)])) : Promise.resolve([])).then((got) => { st.stills = got; st.loading = false; if (S.sheet === o2) paintSheet(); });
		}
		const all = st.tab === 'computer' ? st.mine : st.stills || [];
		const grid = h('div.vs-grid3', all.map((b) => { const n = st.chosen.indexOf(b); return h('button.vs-pick' + (n >= 0 ? '.on' : ''), { type: 'button', 'aria-pressed': String(n >= 0), 'aria-label': n >= 0 ? 'Photo, number ' + (n + 1) : 'Photo', onclick: () => { if (n >= 0) st.chosen.splice(n, 1); else st.chosen.push(b); paintSheet(); } }, h('img', { src: urlOf(b), alt: '' }), h('b', n >= 0 ? String(n + 1) : '')); }));
		const at = Math.max(0, Math.min(S.t, total() - 1000));
		return sheet('Add photos', [
			seg('Where from', [['computer', 'This computer'], ['recording', 'From the recording']], st.tab, (v) => { st.tab = v; paintSheet(); }),
			st.tab === 'computer' ? h('button.btn.outline', { type: 'button', 'data-key': 'choose-photos', onclick: () => choose(true, async (files) => { const got = await blobsOf(files); st.mine.push(...got); st.chosen.push(...got); paintSheet(); }) }, icon('upload', 18), 'Choose photos') : null,
			st.loading ? h('div.small', h('span.spinner', { 'aria-hidden': 'true' }), ' Taking pictures from the recording…') : null,
			grid,
			h('div.st-field', h('small', 'Each one shows for'), seg('Each one shows for', [[3000, '3 s'], [5000, '5 s'], [8000, '8 s'], [10000, '10 s']], st.each, (v) => { st.each = v; paintSheet(); })),
			h('button.btn.primary.big', { type: 'button', 'data-key': 'add-go', disabled: !st.chosen.length, onclick: () => { S.sheet = null; addOver(st.chosen, st.each); } }, icon('plus', 18), !st.chosen.length ? 'Choose a photo' : 'Add ' + st.chosen.length + (st.chosen.length === 1 ? ' photo' : ' photos') + ' at ' + clipLength(at))]);
	}
	function whatsInSheet() {
		const p = E.p, row = (thumb, title, sub, onEdit, onDel) => h('div.st-card.mk-layer', thumb, h('span.grow', h('b', title), h('small', sub)),
			onEdit ? h('button.st-icon.ex-icon', { type: 'button', 'aria-label': 'Edit ' + title, onclick: onEdit }, icon('edit', 20)) : null,
			onDel ? h('button.st-icon.ex-icon', { type: 'button', 'aria-label': 'Delete ' + title, onclick: onDel }, icon('close', 20)) : null);
		return sheet('What’s in this video', [
			row(h('span.vs-thumb.vs-vid'), 'Extracted video', 'From the PC · ' + clipLength(total()) + (p.parts.length > 1 ? ' · ' + p.parts.length + ' parts' : ''), null, null),
			...p.words.slice().sort((a, b) => a.fromMs - b.fromMs).map((b) => row(h('span.vs-thumb.word', icon(b.kind === 'lower' ? 'list' : 'text', 18)), VS.wordLabel(b.kind) + ' · ' + b.text, clipLength(b.fromMs) + ' – ' + clipLength(b.toMs), () => { S.sheet = { word: Object.assign({}, b) }; paint(); }, () => edit((q) => Object.assign({}, q, { words: q.words.filter((x) => x.id !== b.id) })))),
			...p.photos.slice().sort((a, b) => a.fromMs - b.fromMs).map((x, i) => row(h('img.vs-thumb', { src: urlOf(x.blob), alt: '' }), 'Photo ' + (i + 1) + ' · ' + VS.lookName(x.look), clipLength(x.fromMs) + ' – ' + clipLength(x.toMs), () => { S.sel = { type: 'photo', id: x.id }; S.tab = 'picture'; S.sheet = null; seek(x.fromMs); paint(); }, () => edit((q) => Object.assign({}, q, { photos: q.photos.filter((y) => y.id !== x.id) })))),
			!p.words.length && !p.photos.length ? h('p.small', 'Nothing added yet: it’s the video as the PC extracted it.') : null]);
	}
	function againSheet() {
		return sheet('Start again?', [h('p.small', video ? 'Everything you added and cut goes. The video goes back to how the PC extracted it.' : 'Everything you added and cut goes, back to the clip as it is.'),
			h('div.row', h('button.btn.outline.grow', { type: 'button', onclick: () => { S.sheet = null; paint(); } }, 'Keep editing'),
				h('button.btn.primary.grow', { type: 'button', 'data-key': 'again-go', onclick: () => { stopPlay(); edit(() => Object.assign(fresh(firstParts()), own())); S.sel = null; S.sheet = null; S.t = 0; toast('Started again. Undo brings it all back.'); paint(); } }, 'Start again'))]);
	}
	function clipsSheet() {
		return sheet('Choose another clip', [h('p.small', 'This one is kept as it is, to carry on later.'),
			...otherClips().map((x) => h('button.st-card.cs-clip', { type: 'button', onclick: async () => { await close(); closeProjects(); openProjects(r, x); } }, h('span.grow', h('b', clipName(x, r)), h('small', clipLength(keptMs(x))))))]);
	}
	/** the thumbnail's choices, one row: the first picture, each photo and, over a video, the moment the line was at */
	function coverRow(moment) {
		const p = E.p;
		const pick = (label, ic, cover, key, on, name) => {
			const k = edKey(label, ic, () => edit((q) => Object.assign({}, q, { cover })), { key, name, off: !!S.exporting });
			k.classList.toggle('on', on);
			k.setAttribute('role', 'radio'); k.setAttribute('aria-checked', String(on)); k.tabIndex = on ? 0 : -1;
			return k;
		};
		const keys = [pick('First picture', 'cover', '', 'cover-first', !p.cover),
			...(video ? p.photos : p.shots).map((x, i) => { const k = pick('Photo ' + (i + 1), 'photo', x.id, 'cover-' + x.id, p.cover === x.id, 'Photo ' + (i + 1) + ' as the thumbnail'); k.firstChild.replaceWith(h('span.cs-thumb', { style: { backgroundImage: 'url("' + urlOf(x.blob) + '")' } })); return k; }),
			video ? pick('Use this moment', 'film', 'at:' + moment, 'cover-moment', /^at:/.test(p.cover), 'Use the moment at the line as the thumbnail') : null].filter(Boolean);
		/* a cover that has gone leaves the row reachable by Tab */
		if (!keys.some((k) => k.tabIndex === 0)) keys[0].tabIndex = 0;
		const row = h('div.cs-covers', { role: 'radiogroup', 'aria-label': 'Thumbnail' }, keys);
		row.addEventListener('keydown', (e) => {
			const d = { ArrowLeft: -1, ArrowUp: -1, ArrowRight: 1, ArrowDown: 1 }[e.key];
			if (!d) return;
			e.preventDefault();
			const next = keys[(keys.indexOf(e.target.closest('button')) + d + keys.length) % keys.length];
			next.click();
			const now = sheetHost.querySelector('[data-key="' + next.dataset.key + '"]');
			if (now) now.focus();
		});
		return row;
	}
	function exportSheet(moment, failed) {
		const ex = S.exporting, p = E.p;
		const nameIn = h('input.st-input', { type: 'text', value: p.fileName, maxlength: 100, 'aria-label': 'File name', spellcheck: 'false' });
		const clear = h('button.st-clear', { type: 'button', 'aria-label': 'Clear the name', onclick: () => { nameIn.value = ''; E.p = Object.assign({}, E.p, { fileName: '', updatedAt: Date.now() }); nameIn.focus(); clear.hidden = true; keepNow(); } }, icon('close', 16));
		clear.hidden = !p.fileName;
		nameIn.addEventListener('input', () => { E.p = Object.assign({}, E.p, { fileName: nameIn.value, updatedAt: Date.now() }); clear.hidden = !nameIn.value; keepNow(); });
		const px = (small) => { const z = frameSize(small); return Math.min(z.w, z.h) + 'p'; };
		const mb = (small) => Studio.sizeLabel(((frameSize(small).bitrate + 128000) * total()) / 8000);
		const what = [clipLength(total()), p.shape ? Studio.shapes[p.shape].label : 'As filmed', video ? 'the video' : p.shots.length + (p.shots.length === 1 ? ' photo' : ' photos'), p.words.length ? p.words.length + (p.words.length === 1 ? ' word' : ' words') : null, video && p.photos.length ? p.photos.length + (p.photos.length === 1 ? ' photo' : ' photos') : null, p.music ? (S.songBad ? 'no music (the song can’t be played here)' : 'music') : null].filter(Boolean).join(' · ');
		const kids = [h('div.st-field', h('small', 'File name'), h('div.st-name', nameIn, clear, h('span.st-ext', '.' + recorderType().ext))),
			h('div.st-field', h('small', 'Size'), seg('Size', [[false, 'Full size · ' + px(false)], [true, 'WhatsApp · ' + px(true)]], p.small, (v) => { if (!ex) { E.p = Object.assign({}, E.p, { small: v, updatedAt: Date.now() }); keepNow(); paintSheet(); } }),
				h('small.st-hint-line', 'About ' + mb(p.small) + (p.small ? ', a small file for chats' : ''))),
			h('div.st-field', h('small', 'Thumbnail'), coverRow(moment)),
			h('div.st-field', h('small', 'What’s in it'), h('div.cs-what', what))];
		if (ex) kids.push(h('div.st-progress', h('div.grow', h('div', ex.finding ? 'Finding the person · ' + ex.pct + '%' : 'Making the video… ' + ex.pct + '%'), h('div.bar', h('i', { style: { width: ex.pct + '%' } })), h('small', 'It plays through once while it is made. Keep this tab open.')), h('button.btn.outline', { type: 'button', 'data-key': 'export-stop', onclick: () => ex.stop() }, 'Stop')));
		else kids.push(failed ? h('p.st-fail', { role: 'alert' }, 'The export didn’t finish, so nothing was saved. Your edits are kept: you can try again.') : null, h('button.btn.primary.big.st-go', { type: 'button', 'data-key': 'export-go', onclick: () => makeVideo() }, icon('export', 18), 'Export video'));
		return sheet('Export', kids, () => { if (!S.exporting) { S.sheet = null; paint(); } });
	}
	function paintSheet() {
		const s = S.sheet, old = sheetHost.querySelector('.st-sheet'), key = old && old.contains(document.activeElement) ? document.activeElement.dataset.key : null;
		const top = old && old.scrollTop, row = old && old.querySelector('.cs-covers'), left = row && row.scrollLeft;
		sheetHost.replaceChildren(!s ? '' : s === 'whatsin' ? whatsInSheet() : s === 'again' ? againSheet() : s === 'clips' ? clipsSheet()
			: s.word ? wordSheet(s) : s.add ? addSheet(s) : exportSheet(s.moment, s.failed));
		const now = sheetHost.querySelector('.st-sheet');
		/* closed: the focus goes back to what opened it, or else to the tools, so the keys (Ctrl+Z) still work */
		if (old && !now) (dlg.querySelector('[data-key="' + (old.getAttribute('aria-label') === 'Export' ? 'ex-action' : S.from) + '"]') || toolsHost.querySelector('button') || dlg).focus();
		/* drawn again while open (a choice, the progress): it stays where it was, with the focus */
		if (!old || !now) return;
		now.scrollTop = top;
		const covers = now.querySelector('.cs-covers');
		if (covers && left != null) covers.scrollLeft = left;
		const el = key && now.querySelector('[data-key="' + key + '"]');
		if (el) el.focus();
	}

	/* ---------- export: the video plays through once while the browser records it, then downloads */
	function recorderType() {
		const kinds = [['video/mp4;codecs="avc1.42E01E,mp4a.40.2"', 'mp4'], ['video/mp4;codecs=avc1,mp4a', 'mp4'], ['video/mp4', 'mp4'], ['video/webm;codecs=vp9,opus', 'webm'], ['video/webm;codecs=vp8,opus', 'webm'], ['video/webm', 'webm']];
		const ok = window.MediaRecorder ? kinds.find(([t]) => MediaRecorder.isTypeSupported(t)) : null;
		return ok ? { mime: ok[0], ext: ok[1] } : { mime: '', ext: 'mp4' };
	}
	/** the thumbnail as a picture: a photo, the video's frame at a moment, or nothing (the first picture) */
	async function coverPicture(W, H) {
		const cv = E.p.cover;
		if (!cv) return null;
		if (/^at:/.test(cv)) {
			if (!vid) return null;
			const ms = +cv.slice(3), [, ft] = Cuts.at(E.p.parts, ms);
			await new Promise((ok) => { vid.addEventListener('seeked', ok, { once: true }); vid.currentTime = ft / 1000; setTimeout(ok, 1500); });
			const c2 = h('canvas', { width: W, height: H }); drawFrame(c2.getContext('2d'), W, H, ms); return c2;
		}
		const it = (video ? E.p.photos : E.p.shots).find((x) => x.id === cv);
		return it ? imgOf(it.blob) : null;
	}
	async function makeVideo() {
		if (!window.MediaRecorder || !window.HTMLCanvasElement.prototype.captureStream) return toast('This browser can’t make videos. Try Chrome, Edge or Safari 14.1 or later.');
		stopPlay(); ac.resume();
		/* with Track subject, the looking finishes first: never a video with the person cut off for want of it */
		if (tracked()) {
			let stop = false;
			S.exporting = { finding: true, pct: S.finding || 0, stop: () => { stop = true; S.exporting = null; paint(); } };
			paint();
			const went = await trackSync();
			if (stop || !dlg.isConnected) return;
			S.exporting = null;
			/* nobody there: tracking is off now and the middle is shown, which is what was said; anything else: no video */
			if (!went) {
				toast(E.p.track ? 'Export stopped. The video’s parts changed.' : 'Export stopped. Track subject was turned off.');
				if (S.sheet) S.sheet.failed = true;
				return paint();
			}
		}
		const sz = frameSize(E.p.small), kind = recorderType(), cv = h('canvas', { width: sz.w, height: sz.h }), g = cv.getContext('2d');
		const cover = await coverPicture(sz.w, sz.h);
		const made = E.p;
		S.t = 0; if (video) vidAt(0);
		drawFrame(g, sz.w, sz.h, 0, true, cover);
		const dest = ac.createMediaStreamDestination(), sg = ac.createGain(); sg.gain.value = E.p.music && E.p.music.only ? 0 : E.p.soundVolume; sg.connect(dest);
		if (video) { vidNode.disconnect(); vidNode.connect(sg); }
		const stream = new window.MediaStream([...cv.captureStream(30).getVideoTracks(), ...dest.stream.getAudioTracks()]);
		let rec;
		try { rec = new MediaRecorder(stream, Object.assign(kind.mime ? { mimeType: kind.mime } : {}, { videoBitsPerSecond: sz.bitrate, audioBitsPerSecond: 128000 })); } catch { return toast('This browser couldn’t start making the video.'); }
		const chunks = [];
		let stopped = false, failed = false, timer = 0;
		rec.ondataavailable = (e) => { if (e.data && e.data.size) chunks.push(e.data); };
		const finish = () => { clearInterval(timer); stopSources(); clock = null; if (vid) { vid.pause(); vidNode.disconnect(); vidNode.connect(soundGain); } S.exporting = null; };
		rec.onstop = () => {
			finish();
			if (failed) { if (S.sheet) S.sheet.failed = true; return paint(); }
			if (stopped) { paint(); return toast('Stopped. Nothing was saved.'); }
			const type = (rec.mimeType || kind.mime || 'video/mp4').split(';')[0], blob = new Blob(chunks, { type });
			const name = Studio.fileName(E.p.fileName) + '.' + (/webm/.test(type) ? 'webm' : 'mp4');
			download(name, blob);
			/* something added or changed while it was made isn't in the video */
			E.p = Object.assign({}, E.p, { dirty: !same(made, E.p) }); keepNow();
			if (S.made) URL.revokeObjectURL(S.made.url);
			S.made = { url: URL.createObjectURL(blob), blob, name, about: (E.p.shape ? Studio.shapes[E.p.shape].label : 'As filmed') + (E.p.small ? ' · WhatsApp' : '') + ' · ' + Studio.sizeLabel(blob.size) };
			S.sheet = null; paint();
		};
		if (S.sheet) S.sheet.failed = false;
		const ex = { pct: 0, stop: () => { stopped = true; try { rec.stop(); } catch { finish(); paint(); } } };
		S.exporting = ex;
		const fail = () => { if (S.exporting !== ex || stopped) return; failed = true; ex.stop(); };
		const t0 = ac.currentTime + 0.08;
		if (video) { S.pi = 0; vid.currentTime = E.p.parts[0].fromMs / 1000; await new Promise((ok) => { vid.addEventListener('seeked', ok, { once: true }); setTimeout(ok, 1500); }); vid.play().catch(fail); } else scheduleSound(sg, 0, t0);
		scheduleMusic(dest, 0, t0);
		clock = { at: t0, base: 0 };
		rec.start(1000);
		/* a timer, not frames: it keeps drawing while the window is behind another */
		let last = -1, since = performance.now();
		timer = setInterval(() => {
			let t;
			if (video) {
				const parts = E.p.parts, p = parts[S.pi], ft = vid.currentTime * 1000;
				if (ft >= p.toMs - 15 || vid.ended) { if (S.pi + 1 < parts.length) { S.pi++; vid.currentTime = parts[S.pi].fromMs / 1000; t = Cuts.startOf(parts, S.pi); } else t = total(); }
				if (t == null) t = Math.min(total(), Cuts.startOf(parts, S.pi) + Math.max(0, ft - p.fromMs));
			} else t = Math.min(total(), nowT());
			/* 20 s on screen without moving at all: it won't finish. A slow one that moves is never cut off. */
			if (t !== last || document.hidden) { last = t; since = performance.now(); } else if (t < total() && performance.now() - since > 20000) return fail();
			drawFrame(g, sz.w, sz.h, t, t < 100, cover);
			const pct = Math.floor((t / total()) * 100);
			if (S.exporting && pct !== S.exporting.pct) { S.exporting.pct = pct; paintSheet(); }
			if (t >= total() && rec.state === 'recording') { clearInterval(timer); setTimeout(() => { try { rec.stop(); } catch { /* stopped */ } }, 150); }
		}, 1000 / 30);
		paint();
	}
	function viewerPage() {
		const m = S.made, v = h('video.st-video', { src: m.url, controls: true, playsinline: true, preload: 'metadata' });
		const again = () => { download(m.name, m.blob); toast('Sharing isn’t available here, so the video was downloaded again.'); };
		const send = async (file, text) => {
			const data = { files: [file], title: m.name };
			if (text && navigator.canShare(Object.assign({ text }, data))) data.text = text;
			try { await navigator.share(data); } catch (e) { if (!e || e.name !== 'AbortError') again(); }
		};
		/* where the video can be shared, the clip's note goes with it, as on the clip's page */
		const share = () => {
			const file = new File([m.blob], m.name, { type: m.blob.type });
			if (!(navigator.canShare && navigator.canShare({ files: [file] }))) return again();
			const now = recordings.flatMap((x) => x.clips).find((x) => x.id === c.id) || c, s = { text: now.note || '' };
			const shut = () => { sheet.close(); sheet.remove(); dlg.querySelector('[data-key=made-share]').focus(); };
			const sheet = box({ cls: '.sheet.share', id: 'made-share-title', title: shareTitle(now), sub: 'Then pick an app, or save it to this device.', onClose: shut,
				body: [noteBlock(s), h('div.ci-choices', shareChoice('Video', 'video', 'The video as you made it', () => { const text = sentWords(s); shut(); send(file, text); }, 'share-video'))] });
			dlg.append(sheet);
			sheet.showModal(); placeToast();
		};
		const back = () => { v.pause(); S.made = null; paint(); dlg.querySelector('.ex-action').focus(); };
		return [edTop({ small: 'Clip Studio', title: 'Your video', closeName: 'Keep editing', onclose: back }), h('div.st-viewer-stage', v), h('div.st-saved', icon('check', 18), 'Downloaded as ' + m.name + ' · ' + m.about),
			h('div.row.st-viewer-actions', h('button.btn.primary.big.grow', { type: 'button', 'data-key': 'made-share', onclick: share }, icon('share', 18), 'Share'), h('button.btn.tonal.big.grow', { type: 'button', 'data-key': 'made-back', onclick: back }, icon('edit', 18), 'Keep editing'))];
	}

	/* ---------- full screen: the picture alone on black, with a slim row to play and move through it */
	function paintFull() {
		const line = h('input.cs-range', { type: 'range', min: 0, max: total(), value: Math.round(S.t), 'aria-label': 'Where it is' });
		line.addEventListener('input', () => seek(+line.value));
		fullBar.replaceChildren(edIcon('back', 'Leave full screen', () => { S.full = false; paint(); }, { key: 'full-back' }), h('button.ex-play', { type: 'button', 'aria-label': S.playing ? 'Pause' : 'Play', onclick: () => { toggle(); paintFull(); } }, icon(S.playing ? 'pause' : 'play', 24)), h('span.cs-full-time', shortTime(S.t) + ' / ' + clipLength(total())), line);
		setTimeout(() => fillRange(line), 0);
	}

	function paint() {
		if (!dlg.isConnected) return;
		if (S.made) { body.hidden = true; fullBar.hidden = true; viewer.hidden = false; viewer.replaceChildren(...viewerPage()); sheetHost.replaceChildren(); return; }
		body.hidden = false; viewer.hidden = true;
		dlg.classList.toggle('full', S.full); fullBar.hidden = !S.full;
		if (S.full) paintFull();
		/* what had the focus as a sheet opens, before the keys are drawn again */
		if (S.sheet && !sheetHost.querySelector('.st-sheet')) S.from = document.activeElement && document.activeElement.dataset.key;
		const had = dlg.contains(document.activeElement);
		paintTop(); paintTransport(); paintTools(); paintTabs(); paintSheet();
		if (video) { trackSync(); paintFinding(); }
		/* a key that had the focus may be gone now: it stays in Clip Studio, or Ctrl+Z and Space would go unheard */
		if (had && !dlg.contains(document.activeElement)) dlg.focus();
		requestAnimationFrame(() => { frame(); paintTl(); });
	}

	/* ---------- between the screens */
	/** Edit audio on the clip itself; its Save or Close comes back here, with the project kept */
	async function editAudio() {
		/* one not yet kept goes along as it is, to come back to */
		const draft = !S.written && unchanged() ? Object.assign({}, E.p, { playheadMs: Math.round(S.t), tab: S.tab, pps: S.autoFit ? 0 : S.pps }) : null;
		await close();
		closeProjects();
		view.editStudio = Object.assign({ key: clipKey(r, c), project: key, draft }, video ? { job: o.job, file: o.file } : {});
		openEditor(r, c);
		view.editBack = null;
	}
	async function close() {
		if (S.exporting) return;
		stopPlay(); commit(); stopLooking();
		await keepNow();
		/* a new one with every change undone isn't kept either */
		if (S.written && unchanged() && !S.draft) await Projects.delete(key);
		clearTimeout(keepTimer); ro.disconnect(); document.removeEventListener('visibilitychange', onHide); window.removeEventListener('pagehide', leaving);
		Promise.allSettled([...reads]).then(() => ac.close()).catch(() => {});
		if (Studios.live.get(key) === editor) Studios.live.delete(key);
		for (const m of media.values()) URL.revokeObjectURL(m.url);
		if (S.made) URL.revokeObjectURL(S.made.url);
		if (vid) { vid.pause(); vid.removeAttribute('src'); vid.load(); }
		studioNow = null;
		if (dlg.open) dlg.close();
		dlg.remove();
		render();
		const list = document.querySelector('dialog.cs-projects');
		if (list) list.refresh(key);
	}
	/** Another app comes to the front, or the page goes: what is under way counts, and is written now. */
	function leaving() {
		stopPlay();
		if (S.g) { clearTimeout(S.g.hold); if (S.g.type === 'lift' && S.g.id in S.ptr) putDown(S.g, S.ptr[S.g.id]); }
		if (S.g || S.pg) Drag.stop();
		S.g = null; S.pg = null; S.ptr = {}; S.pptr = {}; S.guide = null;
		commit();
		keepNow(); paint();
	}
	const onHide = () => { if (document.hidden) leaving(); };
	document.addEventListener('visibilitychange', onHide);
	window.addEventListener('pagehide', leaving);
	dlg.addEventListener('cancel', (e) => {
		if (e.target !== dlg) return;
		e.preventDefault();
		if (S.exporting) return;
		if (S.sheet) closeSheet(); else if (S.full) { S.full = false; paint(); } else if (S.slider || S.mark != null || S.sel) { S.slider = null; S.mark = null; S.sel = null; paint(); } else close();
	});
	/* some browsers close it on a repeated Escape or Back whatever 'cancel' says: back up it comes (our own close() takes it away first) */
	let held = null;
	dlg.addEventListener('focusin', (e) => { held = e.target; });
	dlg.addEventListener('close', () => { if (!dlg.isConnected) return; const at = held; dlg.showModal(); (at && at.isConnected ? at : dlg).focus(); });
	/* Space plays; Ctrl+Z undoes; keys don't reach the page underneath (its Space makes a clip) */
	dlg.addEventListener('keydown', (e) => {
		const tg = e.target, typing = tg && /^(INPUT|TEXTAREA|SELECT)$/.test(tg.tagName) && tg.type !== 'range' && tg.type !== 'checkbox';
		if (e.key === ' ' && !typing && !S.made && !S.exporting && (!tg || tg.tagName !== 'BUTTON')) { e.preventDefault(); toggle(); }
		if ((e.ctrlKey || e.metaKey) && /^[zZy]$/.test(e.key) && !typing && !S.made && !S.exporting) { e.preventDefault(); if (e.key === 'y' || e.shiftKey) redo(); else undo(); }
		if (e.key !== 'Escape') e.stopPropagation();
	});
	/* photos dragged in from the computer */
	dlg.addEventListener('dragover', (e) => { if (e.dataTransfer && Array.from(e.dataTransfer.types || []).includes('Files')) { e.preventDefault(); dlg.classList.add('dropping'); } });
	dlg.addEventListener('dragleave', (e) => { if (e.target === dlg || !dlg.contains(e.relatedTarget)) dlg.classList.remove('dropping'); });
	dlg.addEventListener('drop', (e) => {
		e.preventDefault(); dlg.classList.remove('dropping');
		const at = S.t;
		if (!video) S.tab = 'picture';
		addRead(Array.from((e.dataTransfer && e.dataTransfer.files) || []).filter((f) => /^image\//.test(f.type)), (blobs) => (video ? overIn(blobs, 5000, at) : shotsIn(blobs)));
	});
	const ro = new ResizeObserver(() => { if (dlg.isConnected) { frame(); paintTl(); } });
	ro.observe(tlBox); ro.observe(pictureBox);

	/* ---------- the project: carried on where it was left, the clip's sound changes carried over */
	if (saved && saved.kind === o.kind) {
		E.p = Object.assign(fresh(saved.parts && saved.parts.length ? saved.parts : video ? [] : Cuts.ofClip(c)), saved, { key, createdAt: saved.createdAt || saved.updatedAt || Date.now() });
		if (!video) {
			const was = { startMs: saved.clipStart, endMs: saved.clipEnd, skips: saved.clipSkips || [] };
			const now = Cuts.rebase(E.p.parts, was, c);
			if (now !== E.p.parts) { E.p = Object.assign(withParts(E.p, E.p.parts, now), { clipStart: c.startMs, clipEnd: c.endMs, clipSkips: cleanSkips(c).map((k) => k.slice()) }); toast('The clip’s sound changed: Clip Studio kept what is still there.'); }
			/* the sound read reaches only so far: parts outside it are held to it */
			E.p.parts = E.p.parts.map((p) => Object.assign({}, p, { fromMs: Math.max(o.loadA, p.fromMs), toMs: Math.min(o.loadB, p.toMs) })).filter((p) => p.toMs - p.fromMs >= Cuts.MIN_PART);
			if (!E.p.parts.length) E.p.parts = Cuts.ofClip(c);
		}
		S.t = Math.max(0, Math.min(Cuts.total(E.p.parts), saved.playheadMs || 0));
		/* the tab left, unless one was asked for, and the timeline's zoom (the playhead is always in its middle) */
		if (!Studio.cats.some((x) => x[0] === cat) && Studio.cats.some((x) => x[0] === E.p.tab)) S.tab = E.p.tab;
		if (E.p.pps > 0) { S.pps = E.p.pps; S.autoFit = false; }
	} else E.p = fresh(video ? [] : Cuts.ofClip(c));
	if (o.isNew) S.born = E.p;
	S.seen = new Set(o.seen); S.had = o.seen.length > 0; S.name = saved ? saved.name : undefined;
	/* words that were being typed: the sheet comes back with them */
	const noted = Drafts.get(key);
	S.draft = noted !== undefined ? noted : (saved && saved.draft) || null;
	delete E.p.draft;
	if (S.born) delete S.born.draft;
	if (S.draft) { S.sheet = { word: Object.assign({}, S.draft.word), isNew: S.draft.isNew }; S.tab = 'words'; }
	if (E.p.music && E.p.music.blob) openSong(E.p.music.blob, true).then((ok) => { S.songBad = !ok; paint(); });
	reDuck();

	/* the video: played from the PC; its first parts once its length is known; small pictures along its lane */
	if (video) {
		vid = h('video', { src: o.src, preload: 'auto', playsinline: true, crossorigin: 'anonymous' });
		vidNode = ac.createMediaElementSource(vid); vidNode.connect(soundGain);
		vid.addEventListener('pause', () => { if (vid.paused && !vid.ended && !S.exporting) taken(); });
		vid.addEventListener('play', () => { if (S.outside && !vid.paused) play(); });
		vid.addEventListener('loadedmetadata', () => {
			S.vlen = Math.max(1, Math.round(vid.duration * 1000)); S.vratio = vid.videoWidth / Math.max(1, vid.videoHeight);
			/* where the video begins in the recording it was cut from */
			const at = startInFile(withOpen(r), c, o.file); S.fileMs0 = Number.isFinite(at) ? Math.round(at) : 0;
			if (!E.p.parts.length) {
				E.p = Object.assign({}, E.p, { parts: firstParts() });
				if (S.born && !S.born.parts.length) S.born = Object.assign({}, S.born, { parts: E.p.parts });
				/* what the older video studio kept for this job comes back as it was (its times are the video's) */
				if (o.legacy) E.p = Object.assign({}, E.p, { words: (o.legacy.words || []).map((w) => ({ id: String(w.id || newId()), kind: w.kind || 'text', text: w.text || '', line2: w.line2 || '', look: w.look || 'blue', fromMs: Math.round(w.from || 0), toMs: Math.round(Math.min(S.vlen, w.to || S.vlen)), x: -1, y: -1, scale: 1 })),
					photos: (o.legacy.photos || []).filter((p) => p.blob).map((p) => ({ id: String(p.id || newId()), blob: p.blob, look: p.look || 'corner', corner: p.corner || 'tr', size: p.size || 'm', fromMs: Math.round(p.from || 0), toMs: Math.round(Math.min(S.vlen, p.to || S.vlen)), zoom: p.zoom !== false, fade: p.fade !== false })) });
			}
			vidAt(S.t); paint(); grabFrames();
			if (E.p.track) loadTracking().then(() => { trackSync(); paintPicture(); }).catch(() => trackOff(CANT_TRACK));
		});
		vid.addEventListener('seeked', () => { if (!S.playing) frame(); });
		vid.addEventListener('loadeddata', () => frame());
	}
	/** about a dozen small pictures of the video, from a second copy of it, for its lane */
	function grabFrames() {
		const v2 = h('video', { src: o.src, preload: 'auto', muted: true, playsinline: true, crossorigin: 'anonymous' }), n = 12, out = [];
		let k = 0;
		const next = () => { if (k >= n || !dlg.isConnected) { v2.removeAttribute('src'); v2.load(); return; } v2.currentTime = (S.vlen * (k + 0.5) / n) / 1000; };
		v2.addEventListener('seeked', () => { const cv = h('canvas', { width: 160, height: 90 }); try { cv.getContext('2d').drawImage(v2, 0, 0, 160, 90); out.push({ t: S.vlen * (k + 0.5) / n, img: cv }); S.frames = out.slice(); paintTl(); } catch { /* not drawable */ } k++; next(); });
		v2.addEventListener('loadedmetadata', next, { once: true });
	}

	/* what is read in after this editor, or another on this project, closed (Studios.land); and writes of another tab */
	const editor = {
		async look() {
			const x = await Projects.get(key);
			if (x && x.v === 2 && readable(key, x.p) && !S.seen.has(x.p.updatedAt) && !S.exporting && dlg.isConnected) load(x.p);
		},
		apply(fn) {
			/* under a finger: to what the drag started from too, so it stays whatever becomes of the drag */
			if (E.start) { E.start = fn(E.start); E.p = stamp(fn(E.p)); keep(); } else edit(fn);
			const m = E.p.music;
			if (m && m.blob && m.blob !== S.musicBlob) openSong(m.blob, true).then((ok) => { S.songBad = !ok; paint(); });
			paint();
		},
	};
	Studios.live.set(key, editor);
	dlg.studio = { get p() { return E.p; }, S, paint, steps: () => [E.back.length, E.fwd.length] }; // what the checks read
	document.body.append(dlg);
	dlg.showModal();
	paint();
	return dlg;
}

/* =============================================================== a clip's projects
 * Every way into Clip Studio opens the clip's list of projects: each one a row, the one worked on last first. Clip Studio
 * is leaving the browser version: no new ones are started here, and with the last one deleted the page closes. The editor
 * opens over it, and closing the editor comes back to it. The rows are this browser's own; only opening a video project
 * needs the PC. */
/** A length as it is read out: "1 minute 5 seconds". */
function saidLength(ms) {
	const s = Math.round(ms / 1000), m = Math.floor(s / 60), rest = s % 60;
	return [m ? m + (m === 1 ? ' minute' : ' minutes') : null, rest || !m ? rest + (rest === 1 ? ' second' : ' seconds') : null].filter(Boolean).join(' ');
}
const closeProjects = () => { const d = document.querySelector('dialog.cs-projects'); if (d) d.shut(); };
/** The dialog that names a project: the present name selected, at most 60 characters. */
function nameProject(now, save, then = () => {}) {
	const field = h('input.box-field', { type: 'text', value: now, maxlength: 60, 'aria-label': 'Project name', autocomplete: 'off' });
	const shut = () => { dlg.close(); dlg.remove(); then(); };
	const go = () => { const name = field.value.trim().slice(0, 60); if (!name) return; dlg.close(); dlg.remove(); save(name); then(); };
	const dlg = box({ id: 'pj-name-title', title: 'Rename project', onClose: shut, body: [field], main: { label: 'Save', key: 'pj-name-save', run: go } });
	const btn = dlg.querySelector('.box-main');
	field.addEventListener('input', () => { btn.disabled = !field.value.trim(); });
	field.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); go(); } });
	dlg.addEventListener('keydown', (e) => { if (e.key !== 'Escape') e.stopPropagation(); });
	document.body.append(dlg);
	dlg.showModal();
	field.focus(); field.select();
}
/** Opens the list of clip [c]'s projects. */
function openProjects(r, c) {
	if (document.querySelector('dialog.cs-projects')) return;
	const body = h('div.pj-body'), snack = h('div.pj-snack');
	const dlg = h('dialog.cs-projects', { 'aria-label': 'Clip Studio projects' });
	const top = edTop({ small: 'Clip Studio', title: clipName(c, r), closeName: 'Close Clip Studio', onclose: () => shut() });
	dlg.append(h('div.pj-col', top, body, snack));
	let urls = [], menu = null, turn = 0, sound = null;
	const shutMenu = () => { if (!menu) return false; const m = menu; menu = null; m.pop.remove(); m.btn.setAttribute('aria-expanded', 'false'); document.removeEventListener('pointerdown', m.away, true); m.btn.focus(); return true; };
	const shut = () => {
		shutMenu(); turn++;
		for (const u of urls) URL.revokeObjectURL(u);
		if (dlg.open) dlg.close();
		dlg.remove();
		render();
	};
	/** opens [e]'s project in the editor, over this page */
	function open(e) {
		if (e.p.kind !== 'video') return openStudio(r, c, null, { key: e.key });
		const file = e.key.split('|')[0], x = clipVideoInfo(r, c);
		const job = latestVideos(file)[c.id] || (x && x.vfile === file ? x.v : null);
		/* the video isn't there: said why, and the project stays */
		if (!job) return toast(state.link !== 'connected' ? 'Couldn’t open the video. Try again.' : !state.canSendClipList ? 'Only the controller can get video from the PC.' : 'The PC doesn\'t have this video any more. Extract it again.');
		return openVideoStudio(r, c, job, file, { key: e.key, name: e.p.name, older: e.older });
	}

	/* ----- the rows ----- */
	/** the thumbnail chosen or the first photo, else the clip's video picture, else the sound's bars */
	function picture(p) {
		const el = h('span.sp-thumb.pj-thumb', { 'aria-hidden': 'true' });
		const photos = (p.kind === 'video' ? p.photos : p.shots) || [], it = photos.find((x) => x.id === p.cover) || photos[0];
		if (it && it.blob) {
			const url = URL.createObjectURL(it.blob);
			urls.push(url);
			el.classList.add('video');
			el.style.backgroundImage = 'url("' + url + '")';
			return el;
		}
		const x = clipVideoInfo(r, c);
		if (x && x.v && x.v.state === 'done' && x.fileClip) {
			const ms = x.fileClip.startMs + Math.min(3000, keptMs(x.fileClip) / 3), still = heroStill(x.file, ms);
			el.dataset.still = x.file + '@' + Math.round(ms);
			if (still) el.style.backgroundImage = 'url("' + still + '")';
		}
		const bars = h('span.sp-tbars.flat');
		el.append(bars);
		sound = sound || savedAudio(r.file, c.startMs, c.endMs).catch(() => null);
		sound.then((got) => {
			if (!got || !bars.isConnected) return;
			const span = Math.max(1, c.endMs - c.startMs);
			soundBars(22, (k, n) => {
				const a = c.startMs + span * k / n, b = c.startMs + span * (k + 1) / n;
				let top = 0;
				for (const pc of got.pieces) {
					const data = pc.buffer.getChannelData(0), rate = pc.buffer.sampleRate, x0 = Math.max(a, pc.atMs), x1 = Math.min(b, pc.atMs + pc.durS * 1000);
					for (let i = Math.floor((pc.offsetS + (x0 - pc.atMs) / 1000) * rate), end = Math.min(data.length, Math.floor((pc.offsetS + (x1 - pc.atMs) / 1000) * rate)); i < end; i += 16) top = Math.max(top, Math.abs(data[i]));
				}
				return top;
			}, 'sp-tbars', bars);
		});
		return el;
	}
	function rowOf(e) {
		const p = e.p, video = p.kind === 'video', len = (p.parts && p.parts.length ? Cuts.total(p.parts) : 0) || keptMs(c);
		const at = p.updatedAt || p.createdAt || Date.now(), near = nearDay(at), time = clockMinutes(at), day = dateSaid(at, { day: 'numeric', month: 'long', year: 'numeric' });
		const label = [p.name, video ? 'video' : 'sound', saidLength(len), 'changed ' + (near ? near.toLowerCase() + ' at ' + time : 'on ' + day), p.dirty ? 'not exported yet' : null].filter(Boolean).join(', ');
		const row = h('div.pj-row');
		const more = h('button.round.sp-more.pj-more', { type: 'button', 'data-key': 'pj-more:' + e.key, 'aria-label': 'More about ' + p.name, 'aria-haspopup': 'menu', 'aria-expanded': 'false' }, icon('moreV', 22));
		more.addEventListener('click', () => {
			if (menu && menu.btn === more) return shutMenu();
			shutMenu();
			const item = (text, fn, cls = '') => h('button.ex-menu-item' + cls, { type: 'button', role: 'menuitem', onclick: () => { shutMenu(); fn(); } }, text);
			const pop = h('div.ex-menu', { role: 'menu', 'aria-label': 'More about ' + p.name },
				item('Rename', () => nameProject(p.name, async (name) => { if (!(await Projects.rename(e, name))) toast(NOT_SAVED); refresh(e.key); }, () => refresh(e.key))),
				item('Delete project', () => drop(e), '.negative'));
			const away = (ev) => { if (!pop.contains(ev.target) && !more.contains(ev.target)) shutMenu(); };
			menu = { pop, btn: more, away };
			row.append(pop); more.setAttribute('aria-expanded', 'true');
			document.addEventListener('pointerdown', away, true);
			pop.querySelector('button').focus();
		});
		row.append(h('button.pj-open', { type: 'button', 'data-key': 'pj:' + e.key, 'aria-label': label, onclick: () => open(e) }, picture(p),
			h('span.pj-words', h('b', p.name), h('small', (video ? 'Video' : 'Sound') + ' · ' + clipLength(len)), h('small', near ? near + ', ' + time : day),
				p.dirty ? h('small.pj-amber', 'Not exported yet') : null)), more);
		return row;
	}
	/** gone from the list at once, with Undo; it really goes after that */
	function drop(e) {
		const gone = () => { Projects.hidden.delete(e.key); refresh(); };
		Projects.hidden.add(e.key);
		offerUndo('Project deleted', gone, () => { Projects.drop(e).then(gone); }, 'project');
		render();
		refresh();
	}
	/** reads the projects again; [back]: the one whose row takes the focus */
	async function refresh(back) {
		Projects.retry();
		const mine = ++turn, got = await Projects.forClip(r, c);
		if (mine !== turn) return;
		shutMenu();
		for (const u of urls) URL.revokeObjectURL(u);
		urls = [];
		/* the last one gone for good (while Undo is offered it isn't): back to where this was opened from */
		if (!got.list.length && !(undoing && undoing.kind === 'project') && !document.querySelector('dialog.studio')) return shut();
		const at = body.scrollTop;
		body.replaceChildren(h('div.st-card.pj-leaving', icon('info', 22), h('span.grow', h('b', 'Clip Studio is leaving the browser version'),
			h('small', 'Finish and export the projects you want to keep. New ones are made in the Android app.'))), h('h2.pj-h', 'Projects'), ...got.list.map(rowOf));
		body.scrollTop = at;
		dlg.dataset.read = String(mine);
		snack.replaceChildren(undoing && undoing.kind === 'project' ? h('div.undo-snack', { role: 'status' }, h('span.grow', undoing.text), h('button', { type: 'button', 'data-key': 'pj-undo', onclick: runUndo }, 'Undo')) : '');
		if (back) {
			const row = Array.from(body.querySelectorAll('.pj-open')).find((x) => x.dataset.key === 'pj:' + back) || body.querySelector('.pj-open') || top.querySelector('button');
			if (!document.querySelector('dialog.studio, dialog.box[open]')) row.focus();
		}
	}
	dlg.shut = shut;
	dlg.refresh = refresh;
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); if (!shutMenu()) shut(); });
	/* some browsers close it on a repeated Escape or Back whatever 'cancel' says: back up it comes */
	dlg.addEventListener('close', () => { if (dlg.isConnected) dlg.showModal(); });
	/* keys don't reach the page underneath (its Space makes a clip) */
	dlg.addEventListener('keydown', (e) => { if (e.key !== 'Escape') e.stopPropagation(); else if (menu) { e.preventDefault(); e.stopPropagation(); shutMenu(); } });
	document.body.append(dlg);
	dlg.showModal();
	refresh();
}

/** Opens Clip Studio for a clip saved in this browser: its sound, with photos, words and music. */
async function openStudio(r, c, cat, { key = r.file + '|' + c.id, name, isNew, draft } = {}) {
	if (document.querySelector('dialog.studio')) return;
	const pad = 30000, dur = r.durationMs || 0, loadA = Math.max(0, c.startMs - pad), loadB = dur > 0 ? Math.min(dur, c.endMs + pad) : c.endMs + pad;
	const got = await savedAudio(r.file, loadA, loadB);
	if ((!got || !got.pieces || !got.pieces.length) && await soundOnPc(r.file, c.startMs, c.endMs)) return toast(ON_PC);
	if (!got || !got.pieces || !got.pieces.length) return toast('No audio saved in this browser for this clip. Listen in this browser while it is recorded to keep it.');
	if (keptMs(c) < 1000) return toast('This clip is too short to make a video.');
	player.stop();
	const saved = draft || (await Studios.read(key)), seen = draft ? [] : await Projects.versions(key, saved);
	clipStudio(r, c, { kind: 'sound', sound: got, loadA, loadB, key, name, isNew, seen }, saved, cat);
}

/* =============================================================== a session's own page */

/*
 * A session's own page, as in the app (mock-ups A2–A6, U1–U3): opened by tapping a session row.
 * The Session card (length, clips, how many are extracted, where the clips fall, and the clip
 * list button), then the numbered clips, each with Edit audio, Clip Studio, Extract video and Download.
 * Only the controller asks the PC for video; listeners send their clip list to the booth.
 */
/** the height of a video the PC made, as people say it: 1080p, 720p… */
const qualityName = (job, q) => (/^\d+$/.test(q) ? q + 'p' : job && job.video && job.video.w ? Sizes.name(Sizes.short(job.video)) : job && job.height ? job.height + 'p' : 'original');
/** 'file|clip' -> what is being done about its download, in words */
const fetching = new Map();
/** Brings a clip's finished video from the PC as a download: 720p (made on the PC first) or full size. */
async function downloadVideo(job, quality, name, key = job.file + '|' + job.clipId) {
	if (fetching.has(key)) return;
	const small = /^\d+$/.test(quality);
	fetching.set(key, 'Coming from the PC');
	toast(small ? 'Asking the PC for the ' + quality + 'p copy…' : 'Asking the PC for the video…');
	render();
	/* the box of a wish is spent once the video is on its way; a lost connection keeps it for next time */
	const end = (words, keep) => { fetching.delete(key); if (!keep) { forgetWish(key); forgetAsked(key); } toast(words); render(); };
	for (let tries = 0; tries < 2400; tries++) {
		const res = await command('video.fetch', { job: job.id, quality: small ? quality : 'full' });
		if (!res.ok) {
			const lost = res.error === 'not_connected' || res.error === 'disconnected' || res.error === 'timeout';
			return end(res.error === 'not_controller' || res.error === 'no_controller' ? 'Only the controller can get video from the PC.'
				: res.error === 'unknown_job' ? "The PC doesn't have this video any more. Extract it again." : "Couldn't get the video. Try again.", lost);
		}
		const d = res.data || {};
		if (d.state === 'making') { if (fetching.get(key) !== 'The PC is making the ' + quality + 'p copy') { fetching.set(key, 'The PC is making the ' + quality + 'p copy'); render(); } await new Promise((ok) => setTimeout(ok, 1500)); continue; }
		const called = ((name || (d.name || 'Clip').replace(/\.mp4$/i, '')) + ' · ' + qualityName(job, quality) + '.mp4').replace(/[\\/:*?"<>|]/g, '_');
		const a = h('a', { href: '/video/' + encodeURIComponent(d.token), download: called });
		(document.querySelector('dialog[open]:last-of-type') || document.body).append(a); a.click(); a.remove();
		return end('Downloading ' + called + '.');
	}
	end('The phone copy is taking too long. Try again later.', true);
}
/* =============================================================== Clip Studio on the extracted video
 * The clip's real video from the PC, with words (Title, Lower third, Text) and photos over it
 * (whole screen, in a corner, or beside the speaker). The browser plays it from the PC, draws
 * each frame with what was added, and records that as the new video, which downloads. What was
 * added is kept in this browser for the job, so it opens again as it was. */
const VS = {
	FADE: 500,
	lookName: (l) => (l === 'full' ? 'Whole screen' : l === 'beside' ? 'Beside the speaker' : 'In a corner'),
	wordLabel: (k) => (k === 'title' ? 'Title' : k === 'lower' ? 'Lower third' : 'Text'),
	/** how far in (0..1) photo p is at t: half a second in and out */
	showing(p, t) {
		if (t < p.from || t >= p.to) return 0;
		if (!p.fade) return 1;
		const edge = Math.min(VS.FADE, (p.to - p.from) / 2);
		return Math.max(0, Math.min(1, (t - p.from) / edge, (p.to - t) / edge));
	},
	beside: (photos, t) => Math.max(0, ...photos.filter((p) => p.look === 'beside').map((p) => VS.showing(p, t))),
	cornerRect(p, w, h, pw, ph, lower) {
		const u = Math.min(w, h) / 1080;
		const bw = w * (p.size === 's' ? 0.26 : p.size === 'l' ? 0.46 : 0.36);
		let bh = bw * ph / Math.max(1, pw), fw = bw;
		if (bh > h * 0.6) { bh = h * 0.6; fw = bh * pw / Math.max(1, ph); }
		const m = 48 * u, bottom = lower && p.corner === 'bl' ? h - 260 * u : h - m;
		const left = p.corner.endsWith('l') ? m : w - m - fw, top = p.corner.startsWith('t') ? m : bottom - bh;
		return { x: left, y: top, w: fw, h: bh };
	},
	roundRect(g, x, y, w, h, r) { g.beginPath(); if (g.roundRect) g.roundRect(x, y, w, h, r); else g.rect(x, y, w, h); },
	/** The photos showing at t, as the phone draws them: under the words. */
	drawPhotos(g, w, h, photos, t, lower) {
		const u = Math.min(w, h) / 1080;
		for (const p of photos) {
			const a = VS.showing(p, t);
			if (a <= 0 || !p.img) continue;
			const grow = p.zoom ? 1 + 0.08 * Math.max(0, Math.min(1, (t - p.from) / Math.max(1, p.to - p.from))) : 1;
			const b = p.look === 'full' ? { x: 0, y: 0, w, h }
				: p.look === 'beside' ? { x: w * 0.52 + (1 - a) * w * 0.1, y: h * 0.08, w: w * 0.44, h: h * 0.84 }
					: VS.cornerRect(p, w, h, p.img.naturalWidth, p.img.naturalHeight, lower);
			const r = p.look === 'full' ? 0 : 14 * u;
			g.save();
			g.globalAlpha = a;
			if (p.look !== 'full') {
				g.fillStyle = 'rgba(0,0,0,.43)'; VS.roundRect(g, b.x, b.y + 6 * u, b.w, b.h + 4 * u, r); g.fill();
				if (p.look === 'corner') { g.fillStyle = INK.white; VS.roundRect(g, b.x - 5 * u, b.y - 5 * u, b.w + 10 * u, b.h + 10 * u, r + 4 * u); g.fill(); }
			}
			VS.roundRect(g, b.x, b.y, b.w, b.h, r); g.clip();
			if (p.look === 'full') { g.fillStyle = INK.black; g.fillRect(0, 0, w, h); }
			const s = Math.max(b.w / p.img.naturalWidth, b.h / p.img.naturalHeight) * grow;
			const dw = p.img.naturalWidth * s, dh = p.img.naturalHeight * s;
			g.drawImage(p.img, b.x + b.w / 2 - dw / 2, b.y + b.h / 2 - dh / 2, dw, dh);
			g.restore();
		}
	},
	/* what was added, kept in this browser per job: words, and photos as their own blobs */
	async load(job) {
		const db = await idb.open();
		if (!db || !db.objectStoreNames.contains('studio')) return null;
		return new Promise((res) => {
			const req = db.transaction('studio').objectStore('studio').get(job);
			req.onsuccess = () => res(req.result || null);
			req.onerror = () => res(null);
		});
	},
	async keep(job, P) {
		const db = await idb.open();
		if (!db || !db.objectStoreNames.contains('studio')) return;
		const rec = { job, at: Date.now(), words: P.words, photos: P.photos.map(({ img, url, ...p }) => p) };
		await new Promise((res) => { const tx = db.transaction('studio', 'readwrite'); tx.objectStore('studio').put(rec); tx.oncomplete = tx.onerror = tx.onabort = () => res(); });
	},
};

/** Opens Clip Studio on clip c's extracted video (job j on the PC): its project if there is one, else what the older studio kept for the job. */
async function openVideoStudio(r, c, j, file, { key = file + '|' + c.id, name, isNew, draft, older = [] } = {}) {
	if (document.querySelector('dialog.studio')) return;
	toast('Opening the video from the PC…');
	const res = await command('video.fetch', { job: j.id, quality: 'full' });
	if (!res.ok || !res.data || res.data.state !== 'ready') {
		return toast(res.error === 'not_controller' || res.error === 'no_controller' ? 'Only the controller can get video from the PC.'
			: res.error === 'unknown_job' ? "The PC doesn't have this video any more. Extract it again." : "Couldn't open the video. Try again.");
	}
	player.stop();
	const saved = draft || (await Studios.read(key)), seen = draft ? [] : await Projects.versions(key, saved), legacy = saved || isNew ? null : older.slice().sort((a, b) => b.at - a.at)[0] || (oldKey(key) ? await VS.load(j.id) : null);
	clipStudio(r, c, { kind: 'video', job: j, file, src: '/video/' + encodeURIComponent(res.data.token), legacy: legacy && !legacy.v ? legacy : null, key, name: name || (legacy && legacy.name), isNew, seen }, saved);
}

/** A moment of the recording, counted along what a clip keeps (cut-outs left out): the opposite of keptToTime. */
function timeToKept(c, ms) {
	let kept = 0, t = c.startMs;
	for (const [a, b] of cleanSkips(c)) {
		if (ms < a) break;
		kept += Math.max(0, a - t); t = Math.max(t, b);
		if (ms < b) return kept;
	}
	return Math.max(0, kept + Math.max(0, ms - t));
}

/* The session page and Clip info keep their place, an open sheet, a drag and the keyboard's focus through every rebuild */
const pageScroll = new Map();
let spDrag = null; // the session's sound being dragged: { file, ms, id }, outside the page so a rebuild mid-drag carries on
let spFlash = null; // { id, until }: the clip a number on the sound was tapped for
let spNumsW = 0; // how wide the row of numbers was last time, so they're laid out (and merged) before the page shows
let ciLoading = null; // the clip whose sound Play audio is fetching
/** A page's scrolling part remembers where it was, for the next rebuild and for coming back from a sheet or an editor. */
const keepPlace = (el, id) => { el.addEventListener('scroll', () => pageScroll.set(id, el.scrollTop), { passive: true }); return el; };
/**
 * Opens a page's dialog, then puts back its place and the control a sheet was opened from. While Clip
 * Studio or the video (dialogs of their own, outside the rebuilt page) is open over it, it waits until
 * that closes, so a state event never lifts the page over them.
 */
function showOver(dlg, places, refocus) {
	const top = document.querySelector('body > dialog[open]');
	/* the player's own Edit note belongs on top of the player */
	if (top && !dlg.classList.contains('pl-note')) { top.addEventListener('close', () => setTimeout(() => showOver(dlg, places, refocus), 0), { once: true }); return; }
	if (!dlg.isConnected) return;
	boxStep(dlg);
	openModal(dlg);
	for (const [el, id] of places) if (pageScroll.has(id)) el.scrollTop = pageScroll.get(id);
	/* back from a sheet opened here: to the control that opened it */
	const back = refocus && view.pgFocus && Array.from(dlg.querySelectorAll('[data-key]')).find((x) => x.dataset.key === view.pgFocus);
	if (back) { view.pgFocus = null; back.focus({ preventScroll: true }); }
}
/** A sound as bars: at(k) gives bar k's loudness (0..1), or null where nothing is known, drawn as a quiet flat line, never made up. */
function soundBars(n, at, cls, into, state = 'wave') {
	/* words in place of bars: a blank or flat strip could mean anything */
	if (state !== 'wave') {
		const el = into || h('div.' + (cls || 'sound-bars'), { 'aria-hidden': 'true' });
		el.classList.remove('flat');
		el.classList.add('said');
		el.replaceChildren(h('span.wave-say', WAVE_WORDS[state]));
		el._bars = () => {};
		return el;
	}
	let any = false;
	for (let k = 0; k < n && !any; k++) any = at(k, n) != null;
	const el = into || h('div.' + (cls || 'sound-bars'), { 'aria-hidden': 'true' });
	el.classList.toggle('flat', !any);
	el.classList.remove('said');
	if (!el.querySelector('canvas')) el.replaceChildren(h('canvas'));
	/* drawn once it has a size, and again whenever that changes: as many bars as fit, [at](k, of) giving each its height */
	el._bars = () => {
		const canvas = el.querySelector('canvas'), pen = canvas && canvasPen(canvas);
		if (!pen) return;
		const { g, w, h: hh } = pen, m = barMeasure(cls === 'sp-bars'), count = m.count(w), left = m.left(w, count);
		g.fillStyle = getComputedStyle(el).color;
		for (let k = 0; k < count; k++) {
			const v = at(k, count);
			/* a recording's stretch with nothing known: a thin dim line, never a bar */
			if (v == null && cls === 'sp-bars') { g.globalAlpha = 0.45; g.fillRect(left + k * m.pitch, hh / 2 - 0.5, m.pitch, 1); g.globalAlpha = 1; continue; }
			/* true silence: a thin line */
			if (v != null && v < 0.002) { g.fillRect(left + k * m.pitch, hh / 2 - 0.5, m.pitch, 1); continue; }
			soundBar(g, left + k * m.pitch, hh / 2, hh * (v == null ? 0.04 : Math.max(0.06, Math.min(1, v))), m);
		}
	};
	if (barSizes) { barSizes.observe(el); barHeld.add(el); }
	/* filled again with more sound: its size hasn't changed, so it is drawn now */
	if (el.isConnected) el._bars();
	return el;
}
const barHeld = new Set();
/** After a rebuild: the drawings that left the page are no longer watched. */
function letGoBars() { for (const el of barHeld) if (!el.isConnected) { barSizes.unobserve(el); barHeld.delete(el); } }
const barSizes = window.ResizeObserver ? new ResizeObserver((list) => { for (const e of list) if (e.target.isConnected) e.target._bars(); }) : null;
/** A clip's sound from the editor's waveform, read from what this browser saved; null bars till it's read. */
const clipLoud = (r, c, n) => (k, of = n) => { const span = c.endMs - c.startMs, v = Wave.bar(r.file, c.startMs + span * k / of, c.startMs + span * (k + 1) / of); return v == null ? null : v / Wave.scale(r.file); };

/** Plays the session's sound (its AAC file in this browser) from [ms]: one seek, then it plays on. */
async function playSessionAt(file, ms) {
	const k = 'aac:' + file;
	if (player.key !== k) {
		await player.playAac(file);
		if (player.key !== k) return;
		if (player.toMs <= 1 && player.el) await new Promise((ok) => { player.el.addEventListener('loadedmetadata', ok, { once: true }); setTimeout(ok, 3000); });
	}
	player.seek(ms);
	if (player.paused) player.resume();
}

/** Why a video didn't work: one plain sentence, and the PC's own words when they say something else (ui/PageLogic.kt). */
const TECHNICAL = /ffmpeg|ffprobe|matroska|webm|moov|codec|invalid data|duplicate element|0x[0-9a-f]{4,}|@ [0-9a-f]{6,}|\[[^\]]*@|(^|[^a-z])[a-z]:[\\/]|\\|(^|[\s"'(:=])\/[^\s/]|[\\/][^\s\\/]*\.(mkv|mp4|mov|m4v|webm|flv|ts|avi)\b/i;
const plainWords = (e, limit = 160) => !!ktTrim(e) && e.length <= limit && !e.includes('\n') && !TECHNICAL.test(e);
/** A video's file name on its own, with no folder, isn't a tool's wording: a person knows their recording by it. (No lookbehind: older Safari has none.) */
const plainNames = (e) => e
	/* the name after "recording" may have spaces and brackets, or be cut short with "…" */
	.replace(/\b(recording (?:file )?)[^\\/:\n]*?(?:\.(?:mkv|mp4|mov|m4v|webm|flv|ts|avi)\b|…)/gi, '$1the file')
	.replace(/(^|[^\\/\w()-])[\w()-]+\.(mkv|mp4|mov|m4v|webm|flv|ts|avi)\b/gi, '$1the file');
/** Each folder path cut down to its file name: folders don't belong on a screen others can see. */
const noFolders = (e) => e.replace(/(^|[^a-z\w.)])(?:[a-z]:[\\/]|\\+|\/(?=\S))(?:[^\\/:*?"'<>|\n]*[\\/]+)*/gi, '$1').replace(/(?:[^\s\\/"':]+[\\/])+(?=[^\s\\/]+\.(?:mkv|mp4|mov|m4v|webm|flv|ts|avi)\b)/gi, '');
function failure(error, code, missing, startMs) {
	const at = tc(startMs);
	const again = 'Try Extract again. If it fails again, check the recording plays at ' + at + ' on the PC.';
	const line = code && plainWords(plainNames(error), 400) ? error
		: missing || code === 'recording_missing' ? "The PC can't find this recording. Check it's in OBS's recordings folder."
			: code === 'disk_full' ? 'The PC is out of space. Free some there, then try Extract again.'
				: code === 'tools_missing' ? 'The PC app is missing a part it needs. Install OBS Director again.'
					: code === 'nothing_captured' ? 'Nothing of this clip was recorded.'
					: code === 'recording_unreadable' || code === 'piece_damaged' ? "The PC couldn't read part of the recording. Check it plays at " + at + ' on the PC.'
						: code === 'wrong_length' ? 'The video came out the wrong length. ' + again
							: code === 'no_sound' ? "The video came out with no sound. Check the recording's sound at " + at + ' on the PC.'
								: code === 'save_failed' ? "The PC couldn't save the video. Check its videos folder, then try Extract again."
									: plainWords(error) ? error : "The PC couldn't make this video. " + again;
	return { line, details: ktTrim(error) && error !== line ? noFolders(error) : null };
}
const failTitle = (j) => (j.errorCode === 'nothing_captured' ? 'This clip has no video' : 'The video didn’t work');
/**
 * Nothing of the clip was recorded: the same ask fails the same way, so no key offers it, until the start or end that would be
 * asked for now (the booth list's, else [own]) differs from what that job was asked with.
 */
function noRetry(j, own) {
	if (!j || j.errorCode !== 'nothing_captured' || !videoFailed(j)) return false;
	const on = (booth.lists[j.file] || []).find((b) => b.id === j.clipId);
	const cut = on ? { startMs: on.from, endMs: on.to, skips: on.skips } : own;
	return !cut || Queue.sameCut(j, Queue.cut(cut));
}
const queueLine = (q) => (q.off ? "The PC app isn't running. It starts it once it is." : q.stream ? STREAM_FULL : q.space ? 'Waiting for space on the PC. It starts by itself once there is room.'
	: q.paused ? 'Paused on the PC.' : q.ahead === 0 ? 'The PC starts it as soon as it can.'
		: q.ahead === 1 ? '1 video is ahead of it.' : q.ahead + ' videos are ahead of it.');
/**
 * The one state of a clip's video, the first that fits, as the phone's card: coming to this device; changed since asked; didn't
 * work; extracting; in the queue; ready on the PC (or made before the sound was edited); none yet. [title] and [line], at most one button ([button], [full] for a
 * screen reader, [fn]), a quiet second one, the size it downloads in when ready ([note]), the two-part bar and [short], the
 * row's one line. A browser can't know a download finished, so there is no "on this device" state.
 */
function videoStand(r, c, x) {
	if (!x) return null;
	const v = x.v, controller = x.controller, name = clipLabel(c) || shortName(c), lenMs = keptMs(x.fileClip), file = x.file, key = x.vfile + '|' + c.id;
	const number = c.number ? 'Clip ' + c.number : '';
	const official = x.onList && x.onList.state === 'official';
	/* what is done with the video there is goes by the recording the PC keeps it under; a new one, by the clip's own */
	const vfile = x.vfile;
	const extract = () => requestVideo({ file, clipId: c.id, fileClip: x.fileClip, personal: !official });
	const download = () => askDownload(vfile, c.id, name, number, lenMs);
	const wish = wishFor(vfile, c.id), coming = fetching.get(key);
	/* made of other times than the list holds, or than the clip has here (a change not sent yet) */
	const outdated = !!(v && vfile === file && v.state === 'done' && ((x.onList && x.onList.sig && v.sig && Moved.differs(v.clipId, v.sig, x.onList.sig, [v.title, x.onList.title]))
		|| (!Queue.sameCut(v, Queue.cut(x.fileClip)) && !Queue.sameCut(v, ownCut(file, c.id) || Queue.cut(x.fileClip)))));
	const changedSince = !!(wish && wishNext(wish, ownCut(vfile, c.id), allJobs())[0] === 'changed');
	const later = wish ? 'Downloads when ready · ' + Sizes.label(Sizes.effective(wish.quality, v && v.video)) : null;
	const whenReady = !controller ? null : later ? 'Change size' : 'Download when ready';
	const whenReadyFull = later ? 'Change the size it downloads in when ready' : 'Download when ready';
	const failed = !!(v && (v.state === 'failed' || v.state === 'missing')), running = !!(v && Queue.running(v));
	const pending = !!(v && !failed && !running && v.state !== 'done');
	const asked = !controller && booth.requests.some((q) => q.file === file && q.clip.id === c.id);
	const pct = v ? Math.floor(Math.min(1, Math.max(0, v.progress || 0)) * 100) + '%' : '';
	const gap = v && v.state === 'done' ? null : notRecordedWords(withOpen(r), c, file);
	const b = (o) => Object.assign({ warn: v && v.state === 'done' ? lackSentence(v) : gap, short2: missingWords(v), tone: 'none', ic: 'pc', extracted: 0, toDevice: 0, extractedLabel: 'Extracted', act: null, button: null, full: null, fn: null, note: null, details: null, quiet: false }, o);
	const ready = () => ({ act: 'whenReady', button: whenReady, full: whenReadyFull, fn: download });
	let s;
	if (coming) s = b({ step: 'downloading', tone: 'busy', ic: 'down', title: 'Downloading to this device', line: coming, extracted: 1, short: 'Downloading' });
	else if (asked && !running && !pending) s = b({ step: 'waiting', tone: 'wait', ic: 'clock', title: 'Asked. Waiting for the controller', line: 'The video is made once the controller says yes.', extractedLabel: 'Extracting', short: 'Asked' });
	else if (changedSince && !outdated) s = b({ step: 'changed', tone: 'warn', ic: 'alert', title: 'You changed this clip after asking', line: 'The video asked for has the old start and end, so it won’t come by itself.',
		act: controller ? 'again' : null, button: controller ? 'Extract again' : null, full: 'Extract video again', fn: extract, short: 'Changed since asked' });
	else if (failed) {
		const why = failure(v.error || '', v.errorCode || '', v.state === 'missing', x.fileClip.startMs);
		const again = !noRetry(v, x.fileClip);
		s = b({ step: 'failed', tone: 'bad', ic: 'alert', title: failTitle(v), line: why.line, details: why.details, act: controller ? 'again' : 'ask',
			button: !again ? null : controller ? 'Extract again' : 'Ask again', full: controller ? 'Extract video again' : 'Ask the booth for the video', fn: extract, short: 'Didn’t work' });
	} else if (running) s = b({ step: 'extracting', tone: 'busy', ic: 'sync', title: 'Extracting the video', line: 'The PC is cutting it from the recording', ...(whenReady ? ready() : {}), note: later, quiet: !!later,
		pct, extracted: v.progress || 0, extractedLabel: 'Extracting', short: 'Extracting ' + pct });
	else if (pending) {
		const q = queuePlace(v) || { words: 'In the queue', ahead: 0, after: false };
		s = b({ step: 'waiting', tone: 'wait', ic: 'clock', title: q.words, line: queueLine(q), ...(whenReady ? ready() : {}), quiet: !!later, note: later, extractedLabel: 'Extracting', short: q.words });
	} else if (wish && !(v && v.state === 'done')) s = b({ step: 'coming', ic: 'down', title: later, line: 'You don’t need to do anything but keep this page open.', ...(whenReady ? ready() : {}), quiet: true, short: 'Downloads when ready' });
	else if (outdated) s = b({ step: 'outdated', tone: 'warn', ic: 'alert', title: 'Doesn’t match the sound', line: controller ? 'The sound was edited after this video was made' : 'Only the controller can update it',
		act: controller ? 'update' : null, button: controller ? 'Update' : null, full: 'Update the video', fn: extract, extracted: 1, short: 'Doesn’t match the sound' });
	else if (v && v.state === 'done') s = b({ step: 'ready', tone: 'ok', ic: 'check', title: 'Ready on the PC', line: !controller ? 'Only the controller can bring it to a device' : 'Download extracted video to this device',
		act: controller ? 'download' : null, button: controller ? 'Download' : null, full: 'Download extracted video to this device', fn: download, extracted: 1, short: 'Ready on the PC' });
	else s = b({ step: 'none', title: 'No video yet', line: controller ? 'The PC cuts it from the OBS recording' : 'Only the booth can extract it', act: controller ? 'extract' : 'ask',
		button: controller ? 'Extract video' : 'Ask the booth', full: controller ? 'Extract video using clip' : 'Ask the booth for the video', fn: extract, short: 'No video yet' });
	if (!s.button) s.act = null;
	if (s.step === 'failed' && v.detail) s.details = v.detail;
	s.extract = extract;
	s.download = download;
	s.hasWish = !!wish;
	s.done = !!(v && v.state === 'done' && !coming);
	return s;
}

/** The video card on Clip info: the only place that speaks of the video. */
function videoCard(s) {
	if (!s) return null;
	const wide = s.button && !s.quiet && (s.act === 'whenReady' || s.step === 'failed' || s.step === 'outdated');
	const main = s.button && !s.quiet ? h('button.cp-btn.' + (s.tone === 'warn' ? 'warn' : s.step === 'failed' || s.act === 'ask' ? 'tonal' : 'main'), { type: 'button', 'data-key': 'ci-act', 'aria-label': s.full.startsWith(s.button) ? s.full : s.button + ': ' + s.full, onclick: s.fn }, s.button) : null;
	const key = (label, full, fn, k) => h('button.cp-btn.text', { type: 'button', 'data-key': k, 'aria-label': full, onclick: fn }, label);
	const part = (v, label) => h('div.ci-part' + (v >= 1 ? '.full' : ''), h('div.ci-bar', h('i', { style: { width: Math.round(Math.min(1, v) * 100) + '%' } })), h('span', label));
	return h('section.ci-video.tone-' + s.tone, { 'aria-label': 'Video' },
		h('div.ci-video-top', h('div.grow', { role: 'status' }, h('b', s.title), h('small', s.line)),
			wide ? null : main || (s.pct ? h('span.ci-pct', s.pct) : null)),
		s.warn ? h('p.ci-warn', s.warn) : null,
		s.note && s.step !== 'coming' ? h('div.ci-note', icon('down', 18), h('span', s.note + ' · keep this page open')) : null,
		wide ? main : null,
		s.quiet && s.button ? h('div.ci-quiet', key(s.button, s.full, s.fn, 'ci-act')) : null,
		s.step !== 'coming' && s.step !== 'failed' ? h('div.ci-parts', { role: 'img', 'aria-label': s.extractedLabel + ' ' + Math.round(s.extracted * 100) + '%, to this device ' + Math.round(s.toDevice * 100) + '%' },
			part(s.extracted, s.extractedLabel), part(s.toDevice, 'To this device')) : null,
		s.act === 'update' ? h('div.ci-quiet', key('Download as it is', 'Download as it is', s.download, 'ci-old')) : null,
		s.details ? h('div.ci-quiet', key('Details', 'Details of what went wrong', () => { view.details = s.details; render(); }, 'ci-details')) : null);
}

/** A session row's ⋮ sheet: Play audio, Play video, Edit audio, Clip Studio, the video's actions now, Share, Clip info. */
function clipMenu(x, file) {
	const { r, c } = x, key = clipKey(r, c), vi = clipVideoInfo(r, c), s = videoStand(r, c, vi);
	const v = vi && vi.v, video = !!(v && v.state === 'done' && vi.controller);
	const shut = () => { view.spMenu = null; render(); };
	const go = (fn) => () => { view.spMenu = null; fn(); render(); };
	const item = (label, ic, fn) => h('button.sp-menu-item', { type: 'button', onclick: go(fn) }, icon(ic, 22), h('span', label));
	/* already asked for: the menu opens the queue instead of offering it again */
	const queued = s && (s.step === 'waiting' || s.step === 'extracting');
	const acts = [];
	if (queued) {
		acts.push(item('In the queue', 'clock', () => { view.queueOpen = true; }));
		if (s.act === 'whenReady') acts.push(item(s.full, 'down', s.fn));
	} else if (s && s.act) acts.push(item(s.full, s.act === 'download' || s.act === 'whenReady' ? 'down' : 'pc', s.fn));
	if (s && s.act === 'update') acts.push(item('Download as it is', 'down', s.download));
	else if (s && s.done && vi.controller && !queued) acts.push(item('Extract video again', 'pc', s.extract));
	const md = box({ cls: '.sp-menu', id: 'sp-menu-title', title: shortName(c), sub: clipLength(keptMs(c)) + ' · ' + (x.fc ? tc(x.fc.startMs) : clockAt(r, c.startMs)), onClose: shut,
		body: h('div.sp-menu-list',
			item('Play audio', 'play', () => player.play(key, r.file, c.startMs, c.endMs, c.startMs, c.skips)),
			video ? item('Play video', 'video', () => watchVideo(r, c, v, vi.vfile)) : null,
			item('Edit note', 'edit', () => openNote(key, 'row', 'more:' + cssId(c.id))),
			item('Edit audio', 'cut', () => openEditor(r, c)),
			hasProjects(c) ? item('Clip Studio', 'film', () => openProjects(r, c)) : null,
			acts,
			item(view.sharing ? 'Preparing…' : 'Share', 'share', () => { if (view.sharing) return; view.pgFocus = 'more:' + cssId(c.id); shareOne(r, c); }),
			item('Clip info', 'info', () => { view.pgFocus = 'open:' + cssId(c.id); view.sheet = { clip: key }; view.sheetMode = 'clip'; })) });
	setTimeout(() => showOver(md, [], false), 0);
	return md;
}

/* ---------- the video queue: the line over Recordings, a clip's pill, and the box listing what is to come ---------- */
/** A clip's place in the queue, or with [progress] how far it is made, with a thin bar; [later]: it comes here by itself. */
function queuePill(words, progress, later) {
	return h('span.q-wrap', h('span.q-pill' + (progress != null ? '.making' : ''), icon(progress != null ? 'sync' : 'clock', 16), h('span', words),
		later ? h('span.q-later', { role: 'img', 'aria-label': later, title: later }, icon('down', 16)) : null),
	progress != null ? h('span.q-bar', { 'aria-hidden': 'true' }, h('i', { style: { width: Math.round(Math.min(1, progress) * 100) + '%' } })) : null);
}
function queueTop() {
	if (!booth.available || state.link !== 'connected') return null;
	const summary = Queue.summary(allJobs());
	if (!summary) return null;
	const line = [summary, streamHolds() ? 'OBS is streaming' : pcAppWords()].filter(Boolean).join(' · ');
	return h('button.q-line', { type: 'button', 'data-key': 'q-line', 'aria-haspopup': 'dialog', 'aria-label': 'Video queue, ' + line + '. Open the queue', onclick: () => { view.queueOpen = true; render(); } },
		icon('video', 24), h('span.grow', h('b', 'Video queue'), h('small', { 'aria-live': 'polite' }, line)), h('span.q-go', { 'aria-hidden': 'true' }, icon('chevDown', 22)));
}
/** This browser's clip [clipId] of [file], or null. */
function clipIn(file, clipId) {
	for (const r of recordings) {
		const c = r.clips.find((y) => y.id === clipId);
		if (c && obsFiles(withOpen(r)).includes(file)) return [r, c];
	}
	return null;
}
function queueBox() {
	const close = () => { view.queueOpen = false; render(); };
	const jobs = allJobs(), coming = Queue.inOrder(jobs).filter((j) => !j.kind || j.kind === 'phone');
	const obs = obsRecordings(), days = boxDays(), hues = dayHues(obs.map((o) => ({ startedAt: days.get(o.file) || o.startedAt })));
	const files = [...new Set(coming.map((j) => j.file))];
	const body = files.map((file) => {
		const o = obs.find((x) => x.file === file), its = coming.filter((j) => j.file === file);
		const at = o ? o.startedAt : its[0].created;
		const d = new Date(at);
		return h('section.q-day.day-' + ((o && hues.get(new Date(days.get(file) || at).toDateString())) || dayHue(at)),
			h('h3', o ? d.toLocaleDateString(undefined, { weekday: 'long' }) + ' ' + d.getDate() + ' ' + d.toLocaleDateString(undefined, { month: 'long' }) + ' · ' + pad2(d.getHours()) + ':' + pad2(d.getMinutes()) : fileBase(file)),
			its.map((j) => {
				const mine = clipIn(file, j.clipId), on = (booth.lists[file] || []).find((b) => b.id === j.clipId);
				/* a video can be kept under another recording than the one its clip belongs to */
				const fc = mine ? ClipLists.of(homeFile(withOpen(mine[0]), mine[1])).find((y) => y.id === j.clipId) : null;
				const name = mine ? clipLabel(mine[1]) || clipName(mine[1], mine[0]) : jobName(j);
				const lenMs = fc ? keptMs(fc) : on ? boothKept(on) : 0;
				const copy = j.kind === 'phone', wish = copy ? null : wishFor(file, j.clipId);
				const later = wish ? 'Downloads when ready · ' + Sizes.label(Sizes.effective(wish.quality, j.video)) : null;
				const words = [h('b', name), copy ? h('small', 'Copy for a phone' + (j.height > 0 ? ', ' + j.height + 'p' : '')) : null,
					Queue.running(j) ? queuePill((copy ? 'Making ' : 'Extracting ') + Math.floor(Math.min(1, j.progress || 0) * 100) + '%', j.progress || 0)
						: queuePill(Queue.words(j, jobs, !!(booth.app && booth.app.paused)), null),
					later ? h('small.q-wish', later) : null];
				const ahead = wish ? 'Change the size it downloads in when ready' : 'Download when ready';
				return h('div.q-row',
					mine ? h('button.q-clip', { type: 'button', 'data-key': 'q-open:' + cssId(j.id), onclick: () => { view.queueOpen = false; view.sheet = { clip: clipKey(mine[0], mine[1]) }; view.sheetMode = 'clip'; render(); } }, words, h('span.sr', '. Open Clip info'))
						: h('div.q-clip', words),
					!copy && state.canSendClipList && lenMs > 0 ? h('button.round.q-dl', { type: 'button', 'data-key': 'q-dl:' + cssId(j.id), 'aria-label': ahead + ', ' + name, title: ahead,
						onclick: () => askDownload(file, j.clipId, name, j.n ? 'Clip ' + j.n : '', lenMs) }, icon('down', 22)) : null);
			}));
	});
	return openBox(box({ cls: '.q-box', id: 'queue-title', title: 'Video queue', sub: pcAppWords() || (coming.length ? 'The PC extracts these one after another.' : 'Nothing is waiting.'),
		closeName: 'Close the video queue', onClose: close, body }));
}
function detailsBox() {
	const text = view.details, close = () => { view.details = null; render(); };
	return openBox(box({ id: 'details-title', title: 'Details', sub: 'What the PC wrote.', closeName: 'Close Details', onClose: close, body: h('pre.details-text', text),
		main: { label: 'Copy', key: 'details-copy', run: async () => { try { await navigator.clipboard.writeText(text); toast('Copied.'); close(); } catch { toast("This browser didn't allow copying."); } } } }));
}

/* ---------- the one Clip list of an OBS recording (ui/ClipListUi.kt) ---------- */
const LIST_ICON = { locked: 'lock', latest: 'check', sending: 'sync', changed: 'alert', failed: 'alert', new: 'list' };
const listWords = (st) => h('span.cl-words', { role: 'status' }, icon(LIST_ICON[st.kind], 22), h('span', st.words));
function openClipList(file) { view.listFor = file; view.listShare = false; view.listMore = false; if (booth.available) command('list.get', { file }).then((res) => { if (res.ok && res.data) { putBoothList(res.data); render(); } }); render(); }
const LIST_FILES = [
	['edl', 'DaVinci Resolve', 'Put the video on a timeline, then Timeline › Import › Timeline Markers from EDL', 'application/octet-stream', (d) => Exporter.edl(d)],
	['xml', 'Premiere Pro', 'File › Import. It opens as a timeline with the video marked', 'application/xml', (d) => Exporter.xml(d)],
	['fcpxml', 'Final Cut Pro', 'File › Import › XML', 'application/xml', (d) => Exporter.fcpxml(d)],
	['txt', 'Plain text', 'Names, times and lengths, to paste in a message', 'text/plain', (d) => Exporter.text(d)],
	['csv', 'Spreadsheet (CSV)', 'One row for each clip', 'text/csv', (d) => Exporter.csv(d)],
];
const saveListFile = (d, f) => download(d.base + '.' + f[0], new Blob([f[4](d)], { type: f[3] }));
/** Shares a list: the browser's share sheet where it has one; else plain text is copied and a file saved. */
async function shareListFile(d, f) {
	const text = f[4](d);
	try {
		if (f[0] === 'txt') {
			if (navigator.share) return await navigator.share({ text });
			await navigator.clipboard.writeText(text);
			return toast('Copied');
		}
		const file = new File([text], d.base + '.' + f[0], { type: f[3] });
		if (navigator.canShare && navigator.canShare({ files: [file] })) return await navigator.share({ files: [file] });
	} catch (e) { if (e && e.name === 'AbortError') return; }
	saveListFile(d, f);
}
function clipListBox() {
	const file = view.listFor, clips = ClipLists.of(file);
	/* no clips left of a list that was sent: the box still says so and can send that */
	if (!clips.length && !sentList(file)) { view.listFor = null; return null; }
	const close = () => { view.listFor = null; render(); };
	const data = listData(file, clips), st = listStateFor(file), controller = state.canSendClipList;
	const rows = clips.map((c, i) => h('li', h('span.cl-n', String(c.number > 0 ? c.number : i + 1)), h('span.grow', ktTrim(clipLabel(c)) ? clipLabel(c) : 'Clip ' + (c.number > 0 ? c.number : i + 1)), h('span.cl-len', clipLength(keptMs(c)))));
	const big = (ic, title, line) => [icon(ic, 24), h('span.grow', h('b', title), h('small', line))];
	const fileRow = (f) => h('div.cl-file',
		h('button.cl-share', { type: 'button', 'data-key': 'cl-share-' + f[0], 'aria-label': 'Share ' + f[1] + '. ' + f[2], onclick: () => shareListFile(data, f) }, h('b', f[1]), h('small', f[2])),
		h('button.round', { type: 'button', 'data-key': 'cl-save-' + f[0], 'aria-label': 'Save the ' + f[1] + ' file to this device', title: 'Save', onclick: () => saveListFile(data, f) }, icon('down', 22)));
	const body = [h('div', h('div.cl-name', file), h('ol.cl-clips', { tabindex: '0', 'aria-label': 'Its clips' }, rows)),
		h('section.cl-big', { 'aria-label': controller ? 'Send clip list to PC' : 'Send my clip list to the booth' },
			h('div.cl-head', big('list', controller ? 'Send clip list to PC' : 'Send my clip list to the booth',
				controller ? 'The PC app gets the clips, and files for the editor are saved beside the recording.' : 'The booth sees it under your name' + (settings.deviceName ? ', ' + settings.deviceName : '') + '.')),
			h('div.cl-state.' + st.kind, listWords(st), st.key ? h('button.cp-btn.text', { type: 'button', 'data-key': 'cl-send', 'aria-label': st.keyName, onclick: () => sendClipList(file) }, st.key) : null)),
		clips.length ? h('section.cl-big',
			h('button.cl-head', { type: 'button', 'data-key': 'cl-open', 'aria-expanded': String(!!view.listShare), onclick: () => { view.listShare = !view.listShare; render(); } },
				big('share', 'Share clip list', 'A file that marks the video in an editor, or plain text'), h('span.cl-chev' + (view.listShare ? '.up' : ''), { 'aria-hidden': 'true' }, icon('chevDown', 22))),
			view.listShare ? h('div.cl-files', LIST_FILES.slice(0, 4).map(fileRow),
				view.listMore ? fileRow(LIST_FILES[4]) : h('button.cp-btn.text', { type: 'button', 'data-key': 'cl-more', onclick: () => { view.listMore = true; render(); } }, 'More: Spreadsheet (CSV)'),
				listPicture(file) ? null : h('p.cl-note.warn', 'The PC hasn’t told the recording’s frame rate, so the files use 30 frames a second.'),
				/\.mkv$/i.test(file) ? h('p.cl-note', 'Premiere and Final Cut can’t open .mkv video. In OBS, File › Remux Recordings makes an .mp4.') : null,
				h('p.cl-note', 'TikTok and CapCut can’t read marker files. Use Plain text, or the extracted videos.')) : null) : null];
	const n = clips.length;
	return openBox(box({ cls: '.cl-box', id: 'cliplist-title', title: 'Clip list', sub: sessionName(file) + ' · ' + (n === 0 ? 'no clips' : n === 1 ? '1 clip' : n + ' clips'), closeName: 'Close the clip list', onClose: close, body }));
}
/** The recordings of [card] that have a clip list, in time order. */
const listFiles = (card) => card.files.slice().sort((a, b) => a.startedAt - b.startedAt).map((o) => o.file)
	.filter((file) => card.items.some((x) => x.file === file) || sentList(file));
const listsState = (files) => clipListsState(files.map((f) => ({ st: listStateFor(f), at: (sentList(f) || {}).at })), state.canSendClipList);
/** The open session's one line about its clip lists: how they stand, and the key for what's to do; else "Clip list". */
function clipListLine(card) {
	const files = listFiles(card);
	if (!files.length) return null;
	const several = files.length > 1, st = several ? listsState(files) : listStateFor(files[0]), sid = cssId(card.id);
	const act = st.kind === 'new' || st.kind === 'changed' || st.kind === 'failed';
	const open = (from) => (several ? openClipLists(card.id, from) : openClipList(files[0]));
	const named = several ? 'Open the clip lists' : 'Open the clip list';
	return h('div.cl-line.' + st.kind,
		h('button.cl-open', { type: 'button', 'data-key': 'cl-line:' + sid, 'aria-haspopup': 'dialog', 'aria-label': st.words + '. ' + named, onclick: () => open('cl-line:' + sid) }, listWords(st)),
		st.kind === 'sending' ? null : h('button.cp-btn.text', { type: 'button', 'data-key': 'cl-key:' + sid, 'aria-label': act ? st.keyName : named,
			onclick: () => (!act ? open('cl-key:' + sid) : several ? sendClipLists(files) : sendClipList(files[0])) }, act ? st.key : 'Clip list'));
}
/** "Clip lists": a session's recordings, each opening its own Clip list box. [from]: the key that gets the focus back. */
function openClipLists(card, from) { view.lists = { card, from, row: null }; render(); }
/** A recording's list in a few words. */
function listShort(file) {
	const st = listStateFor(file), who = state.canSendClipList ? 'PC' : 'booth', sent = sentList(file), at = sent ? new Date(sent.at) : null;
	switch (st.kind) {
	case 'latest': return 'on the ' + who + ', ' + pad2(at.getHours()) + ':' + pad2(at.getMinutes());
	case 'new': return 'not on the ' + who + ' yet';
	case 'changed': return 'older on the ' + who;
	case 'failed': return "couldn't be sent";
	case 'sending': return 'updating…';
	default: return "can't be sent now";
	}
}
function clipListsBox() {
	const card = cardFor(view.lists.card), files = card ? listFiles(card) : [];
	if (!files.length) { view.lists = null; return null; }
	const { from, row } = view.lists;
	const close = () => { view.lists = null; render(); };
	const rows = files.map((file) => {
		const n = ClipLists.of(file).length, words = (n === 0 ? 'no clips' : clipsText(n)) + ' · ' + listShort(file);
		return h('button.ci-row', { type: 'button', 'data-key': 'cls:' + cssId(file), 'aria-haspopup': 'dialog', onclick: () => { view.lists.row = 'cls:' + cssId(file); openClipList(file); } },
			h('span.grow', h('b', fileBase(file)), h('small', words)), h('span.ci-row-ic.cl-go', { 'aria-hidden': 'true' }, icon('chevDown', 22)));
	});
	const dlg = openBox(box({ cls: '.cl-box', id: 'cliplists-title', title: 'Clip lists', sub: sessionDate(card.startedAt), closeName: 'Close the clip lists', onClose: close, body: h('div.ci-rows', rows) }));
	/* kept while one of its boxes is open in its place */
	boxReturn['cliplists-title'] = { key: from };
	/* back from a recording's box: to the row it was opened from (queued after the box's own opening) */
	if (row) setTimeout(() => { const el = dlg.open && Array.from(dlg.querySelectorAll('[data-key]')).find((x) => x.dataset.key === row); if (el) { el.focus(); if (view.lists) view.lists.row = null; } }, 0);
	return dlg;
}

/** The player and the clip editor, over every page while they're open. */
function overlays() {
	const key = nowPlaying();
	if (!key && Date.now() - pl.hold > 4000) view.fullPlayer = false;
	return [view.note && view.note.from !== 'player' && !view.edit ? noteSheet() : null, view.edit ? editorPage() : null, (plSync(), null), view.help ? helpDialog() : null, view.ask ? askDialog() : null,
		view.queueOpen && !view.vbox ? queueBox() : null, view.failBox && !view.vbox ? failBox() : null, view.logText ? logBox() : null, view.listFor ? clipListBox() : view.lists ? clipListsBox() : null, view.details ? detailsBox() : null,
		view.vbox ? downloadBox(view.vbox) : null, view.pcBox ? pcBox() : null, view.tighten ? tightenBox(view.tighten) : null, view.share && !view.vbox ? shareBox(view.share) : null, connectBox(), walkthroughDialog()];
}

/** The clip's video on the PC, if it has one: its OBS file, its newest job, its place on the booth list. */
function clipVideoInfo(r, c) {
	if (!booth.available) return null;
	const full = withOpen(r);
	const file = homeFile(full, c);
	if (!file) return null;
	boothLoad(file);
	const fileClip = forObsFile(full, file).clips.find((x) => x.id === c.id);
	const onList = (booth.lists[file] || []).find((b) => b.id === c.id);
	const v = clipVideo(r, c, file), vfile = v ? v.file : file;
	/* the sound was changed after the video was made: the booth list holds the clip's new times */
	const changed = !!(v && vfile === file && v.state === 'done' && onList && v.sig && onList.sig && Moved.differs(v.clipId, v.sig, onList.sig, [v.title, onList.title]));
	return { file, vfile, fileClip, onList, v, changed, controller: state.canSendClipList };
}

/** A picture from the recording for the clip's card, asked of the PC once; null till it's here. */
const heroStills = new Map();
function heroStill(file, ms) {
	const key = file + '@' + Math.round(ms);
	if (heroStills.has(key)) return heroStills.get(key);
	heroStills.set(key, null);
	command('recording.frames', { file, times: [Math.round(ms)], width: 960 }).then((res) => {
		const f = res.ok && res.data && res.data.frames && res.data.frames[0];
		if (f) {
			const u = '/frame/' + encodeURIComponent(f.token);
			heroStills.set(key, u);
			/* the list's pictures take it in place; Clip info is rebuilt */
			for (const el of document.querySelectorAll('[data-still="' + CSS.escape(key) + '"]')) el.style.backgroundImage = 'url("' + u + '")';
			if (view.sheet) render();
		}
	});
	return null;
}

/** The clip's sound as bars, for its picture: the real loudness once it's read, a quiet flat line till then. */
function heroWave(r, c) {
	const w = waveFor(r.file, c.startMs, c.endMs), n = 56, span = Math.max(1, c.endMs - c.startMs);
	const state = waveState(r.file, c.startMs, c.endMs);
	return soundBars(n, (k, of) => { const v = w && w.env ? loudAt(w, c.startMs + span * (k + 0.5) / of) : null; return v == null ? null : v < 0.001 ? 0 : Math.max(0.08, v * 1.6); }, 'ci-wave', null,
		/* read, but not yet taken up for this picture */
		state === 'wave' && !(w && w.env) ? 'making' : state);
}

/** What Share and Save make of clip [c]'s sound, in bytes: [clipWav]'s 16-bit stereo .wav of what the clip keeps. */
const wavBytes = (c, rate) => 44 + Math.ceil((keptMs(c) / 1000) * rate) * 4;
/**
 * The rate saved sound is decoded at, which is what Share writes. Where the page has no audio yet, a bare one is asked and
 * closed again, so that showing a size sets up none of the live sound's parts.
 */
let deviceRate = 0;
function soundRate() {
	if (audio.ctx) return audio.ctx.sampleRate;
	if (!deviceRate) {
		const bare = new (window.AudioContext || window.webkitAudioContext)({ latencyHint: 'interactive' });
		deviceRate = bare.sampleRate;
		Promise.resolve(bare.close()).catch(() => {});
	}
	return deviceRate;
}
/** Each clip's [wavBytes] as last found, by clip and times; 0: none of its sound is in this browser. */
const soundSizes = new Map();
/** Fills [el] with the clip's sound: its size and where it is. Looked up beside the page, two lines kept for it meanwhile. */
function soundPlace(el, r, c, told = () => {}) {
	const key = r.file + ':' + c.id + ':' + c.startMs + ':' + c.endMs + ':' + JSON.stringify(c.skips || []);
	const paint = (bytes) => { told(bytes); el.replaceChildren(...(bytes ? [h('span', 'Sound · ' + mb(bytes) + ' when shared'), h('span', 'In this browser’s own storage')] : [h('span', 'Sound · not saved in this browser')])); };
	if (soundSizes.has(key)) paint(soundSizes.get(key));
	soundSpans(r.file).then((segs) => {
		const here = segs.some((x) => x.startMs < c.endMs && x.startMs + (x.durMs || 30000) > c.startMs);
		const bytes = here ? wavBytes(c, soundRate()) : 0;
		/* (a rebuild while the first look was still under way leaves a new, empty element: it is painted too) */
		if (soundSizes.get(key) === bytes && el.firstChild) return;
		soundSizes.set(key, bytes);
		paint(bytes);
	}).catch((e) => {
		applog.add('W', 'The sound’s size couldn’t be looked up: ' + (e && e.message));
		if (!el.firstChild) el.replaceChildren(h('span', 'Sound · size not known'));
	});
	return el;
}
/**
 * The clip's video on the PC: its size as the PC measured it (left out while it hasn't), its folder and file name. Only the
 * controller, who can bring the video here, is shown the folder: it isn't for every screen.
 */
function videoPlace(x) {
	const v = x && x.v;
	if (!v || v.state !== 'done') return null;
	const bytes = v.video && v.video.bytes, path = v.output || '', cut = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
	const name = path.slice(cut + 1), folder = x.controller && cut > 0 ? path.slice(0, cut) : '';
	return h('div.ci-file', h('span', bytes > 0 ? 'Video · ' + mb(bytes) : 'Video'), folder ? h('span', folder) : h('span', 'On the PC'), name ? h('span', name) : null);
}

/**
 * Clip info, as the phone's: the picture (the video's frame, or the clip's real sound), Play video and
 * Play audio, the name and its tags, the video card (the only place that speaks of the video), then
 * the booth list and Delete clip as plain rows. Its top and the bottom keys (Edit note, Edit audio,
 * Clip Studio, Share) are recordingSheet's, around this.
 */
function clipPageRows(r, c, key, close) {
	const x = clipVideoInfo(r, c);
	const v = x && x.v, controller = x && x.controller;
	const hasVideo = !!(v && v.state === 'done');
	const name = shortName(c);
	const lenMs = x ? keptMs(x.fileClip) : keptMs(c);
	const playVideo = () => watchVideo(r, c, v, x.vfile);
	/* Play audio fetches the sound (Loading…), then the player opens over this page; back from it, this is still here */
	const playAudio = () => {
		if (player.key === key) { view.fullPlayer = true; render(); return; }
		ciLoading = key; render();
		Promise.resolve(player.play(key, r.file, c.startMs, c.endMs, c.startMs, c.skips)).finally(() => {
			if (ciLoading === key) ciLoading = null;
			if (player.key === key) view.fullPlayer = true;
			render();
		});
	};
	const canVideo = hasVideo && controller;
	const still = hasVideo && x.fileClip ? heroStill(x.file, x.fileClip.startMs + Math.min(3000, lenMs / 3)) : null;
	const pic = h('button.ci-pic' + (hasVideo ? '.video' : '.sound'), { type: 'button', 'data-key': 'ci-pic', 'aria-label': (canVideo ? 'The video, ' : 'The sound, ') + clipLength(lenMs) + (hasVideo ? '' : waveSaid(waveState(r.file, c.startMs, c.endMs))) + '. Play it.',
		onclick: canVideo ? playVideo : playAudio, style: still ? { backgroundImage: 'url("' + still + '")' } : undefined },
		hasVideo ? null : heroWave(r, c),
		h('span.ci-len', clipLength(lenMs)));
	const pill = (label, ic, main, onclick, k) => h('button.ci-pill' + (main ? '.main' : ''), { type: 'button', 'data-key': k, onclick }, icon(ic, 22), label);
	const on = player.key === key;
	const ciSound = clipSoundLine(withOpen(r), c), ciMarks = clipStretches(r, c);
	if (ciMarks.length && !hasVideo) pic.append(...obsMarks(ciMarks, Math.max(1, keptMs(c))), h('span.sr', swappedWords(ciMarks)));
	const audioLabel = ciLoading === key ? 'Loading…' : on ? (canVideo ? 'Playing…' : 'Playing audio…') : 'Play audio';
	const edit = () => openNote(key, 'clip', 'cp-edit');
	const tags = c.tags || [];
	const cuts = cleanSkips(c).length;
	const meta = [clipLength(keptMs(c)) + (homeFile(withOpen(r), c) || !r.session ? ' · at ' : ' · made at ') + clipClock(r, c),
		cuts ? cuts + ' cut out' : null, c.recovered ? 'saved after the page closed' : null].filter(Boolean).join(' · ');
	return [
		pic,
		h('div.ci-pills', canVideo ? [pill('Play video', 'play', true, playVideo, 'ci-video'), pill(audioLabel, 'head', false, playAudio, 'ci-audio')] : pill(audioLabel, 'play', true, playAudio, 'ci-audio')),
		h('div.ci-text',
			h('h2.ci-title#sheet-title', name),
			c.name && c.name !== name ? h('div.ci-meta', 'Recorded as ' + c.name) : null,
			/* the length and time, then the tags and + Tag while there are few (both open Edit note) */
			h('div.ci-line', h('div.ci-meta', meta),
				h('div.ci-tags', tags.map((t) => h('button.ci-tag', { type: 'button', 'aria-label': tagLabel(t) + '. Edit the note and tags', onclick: edit }, tagLabel(t))),
					tags.length < 3 ? h('button.ci-tag.add', { type: 'button', 'aria-label': 'Add a tag', onclick: edit }, '+ Tag') : null))),
		tightenCard(r, c),
		videoCard(videoStand(r, c, x)),
		filesFold(r, c, x, key),
		/* whose sound it is, and the key that fetches OBS's */
		ciSound ? swapRow(onClipPage(ciSound), 'ci', (act) => swapDo(withOpen(r), act, c)) : null,
		h('div.ci-rows',
			/* changes in Clip Studio not made into a video yet */
			studioDirty(c) && hasProjects(c) ? h('button.ci-row', { type: 'button', 'data-key': 'ci-carry-on', onclick: () => openProjects(r, c) },
				h('span.ci-row-ic', { 'aria-hidden': 'true' }, icon('film', 22)), h('span.grow', h('b', 'Carry on in Clip Studio'), h('small', 'Where you left off'))) : null,
			clipBoothRow(r, c))];
}
/** Delete clip, from the ⋮ at the top of the clip's page: it asks first. */
async function askDeleteClip(r, c) {
	const sheet = view.sheet, going = await Projects.going([[r, c]]).catch(() => []);
	/* closed or moved on while they were read */
	if (view.sheet !== sheet) return;
	view.sheetGoing = going; view.sheetMode = 'delete'; render();
}
/** "Files · Sound 24 MB · Video 399 MB" in one line; opened, the files and where they are. */
function filesFold(r, c, x, key) {
	const open = view.filesOpen === key, bytes = x && x.v && x.v.state === 'done' && x.v.video ? x.v.video.bytes : 0;
	const sum = h('span.ci-fold-sum');
	const say = (sound) => { sum.textContent = [sound === undefined ? 'Sound' : sound ? 'Sound ' + mb(sound) : 'Sound not saved',
		x && x.v && x.v.state === 'done' ? (bytes > 0 ? 'Video ' + mb(bytes) : 'Video') : null].filter(Boolean).join(' · '); };
	say();
	const lines = h('div.ci-files#ci-files', { hidden: !open }, soundPlace(h('div.ci-file.sound'), r, c, say), videoPlace(x));
	const head = h('button.ci-fold', { type: 'button', 'data-key': 'ci-files', 'aria-expanded': String(open), 'aria-controls': 'ci-files', title: open ? 'Hide the files' : 'Show the files',
		onclick: () => {
			const now = view.filesOpen !== key;
			view.filesOpen = now ? key : null;
			lines.hidden = !now; head.setAttribute('aria-expanded', String(now));
			head.title = now ? 'Hide the files' : 'Show the files';
		} }, h('b', 'Files'), sum, h('span.ci-fold-ic', { 'aria-hidden': 'true' }, icon('chevDown', 20)));
	return h('div.ci-folder', head, lines);
}
/* ---------- Tighten: the quiet parts out, as Clip Cutter finds them (clip-cutter/clip-model.cpp Outline) ---------- */
const Tighten = {
	/* one peak every 10 ms; a peak under 0 is a stretch with no sound here, which is never taken for quiet */
	STEP: 10, LEAD: 150, LOOK: 4000, MIN_PAUSE: 1500, KEEP: 200, MIN_KEPT: 1000,
	/** below this is a pause: a little above the room's quiet (its 15th loudest percent) */
	quietLevel(peaks) {
		const sorted = peaks.filter((p) => p >= 0).sort();
		return sorted.length ? Math.max(0.015, Math.min(0.12, sorted[Math.floor(sorted.length * 0.15)] * 2 + 0.01)) : 0.02;
	},
	at(o, ms) { const i = Math.floor((ms - o.startMs) / this.STEP); const p = i >= 0 && i < o.peaks.length ? o.peaks[i] : 0; return p < 0 ? 1 : p; },
	/** [from, to] with the quiet start and end trimmed to a little before the first sound and after the last */
	ends(o, from, to, lead = this.LEAD, look = this.LOOK) {
		let a = from, b = to;
		for (let t = from; t < Math.min(to, from + look); t += this.STEP) if (this.at(o, t) >= o.quiet) { a = Math.max(from, t - lead); break; }
		for (let t = to; t > Math.max(a, to - look); t -= this.STEP) if (this.at(o, t) >= o.quiet) { b = Math.min(to, t + lead); break; }
		return b - a < this.MIN_KEPT ? [from, to] : [a, b];
	},
	/** pauses of at least [minMs] inside [from, to], each trimmed a little so the speech still breathes */
	silences(o, from, to, skips, minMs = this.MIN_PAUSE, keep = this.KEEP) {
		const found = [];
		const a = Math.max(from, o.startMs), b = Math.min(to, o.startMs + o.peaks.length * this.STEP);
		let run = -1;
		for (let t = a; ; t += this.STEP) {
			const still = t < b && this.at(o, t) < o.quiet && !skips.some(([x, y]) => t >= x && t <= y);
			if (still && run < 0) run = t;
			if (!still && run >= 0) {
				const end = Math.min(t, b);
				/* not at the clip's very edges: those are Start and end */
				if (end - run >= minMs && run > from && end < to) found.push([run + keep, end - keep]);
				run = -1;
			}
			if (t >= b) return found;
		}
	},
	/** What tightening clip [c] with these choices makes of it. */
	plan(o, c, { ends, pauses, minMs }) {
		const was = keptMs(c), [a, b] = this.ends(o, c.startMs, c.endMs);
		const endsMs = was - keptMs({ startMs: a, endMs: b, skips: c.skips });
		const from = ends ? a : c.startMs, to = ends ? b : c.endMs;
		const found = this.silences(o, from, to, cleanSkips(c), minMs);
		const cut = { startMs: from, endMs: to, skips: cleanSkips({ startMs: from, endMs: to }, cleanSkips(c).concat(pauses ? found : [])) };
		const pausesMs = keptMs({ startMs: from, endMs: to, skips: c.skips }) - keptMs({ startMs: from, endMs: to, skips: cleanSkips({ startMs: from, endMs: to }, cleanSkips(c).concat(found)) });
		if (keptMs(cut) < this.MIN_KEPT) return { startMs: c.startMs, endMs: c.endMs, skips: cleanSkips(c), endsMs, found: found.length, pausesMs, gone: 0 };
		return Object.assign(cut, { endsMs, found: found.length, pausesMs, gone: was - keptMs(cut) });
	},
};
/** The loudest sample of every 10 ms of clip [c]'s own sound (cut-outs too), read in pieces so the page stays awake.
 * null when none of it is here. */
async function quietPeaks(r, c, stop) {
	const peaks = new Float32Array(Math.ceil((c.endMs - c.startMs) / Tighten.STEP)).fill(-1);
	let any = false;
	for (let a = c.startMs; a < c.endMs; a += 30000) {
		const got = await savedAudio(r.file, a, Math.min(c.endMs, a + 30000));
		for (const p of got ? got.pieces : []) {
			const rate = p.buffer.sampleRate, L = p.buffer.getChannelData(0), R = p.buffer.numberOfChannels > 1 ? p.buffer.getChannelData(1) : L;
			const first = Math.max(0, Math.floor((p.atMs - c.startMs) / Tighten.STEP)), last = Math.min(peaks.length, Math.ceil((p.atMs + p.durS * 1000 - c.startMs) / Tighten.STEP));
			const sample = (ms) => Math.round((p.offsetS + (ms - p.atMs) / 1000) * rate), until = Math.min(L.length, sample(p.atMs + p.durS * 1000));
			for (let i = first; i < last; i++) {
				const t = c.startMs + i * Tighten.STEP;
				let m = -1;
				for (let j = Math.max(0, sample(Math.max(t, p.atMs))), e = Math.min(until, sample(t + Tighten.STEP)); j < e; j++) { const v = Math.max(Math.abs(L[j]), Math.abs(R[j])); if (v > m) m = v; }
				if (m > peaks[i]) { peaks[i] = m; any = true; }
				if (i % 1000 === 999) await new Promise((ok) => setTimeout(ok, 0));
			}
		}
		await new Promise((ok) => setTimeout(ok, 0));
		if (stop()) return null;
	}
	return any ? { startMs: c.startMs, peaks, quiet: Tighten.quietLevel(peaks) } : null;
}
/** How much shorter, between two lengths as they are shown. */
const shorter = (was, now) => (Math.floor(was / 1000) - Math.floor(now / 1000)) * 1000;
/** Whether the clip is as Tighten left it. */
const tightened = (c) => !!c.beforeTighten && c.beforeTighten.after === Queue.cut(c);
/** Puts back exactly what was there before Tighten. */
function undoTighten(r, c) {
	const was = c.beforeTighten;
	delete c.beforeTighten;
	saveCut(r, c, was.startMs, was.endMs, was.skips);
}
function tightenCard(r, c) {
	const done = tightened(c);
	/* no sound here: nothing to listen to */
	if (!done && !soundRuns(r.file).some((x) => x.startMs < c.endMs && x.startMs + x.durMs > c.startMs)) return null;
	const gone = done ? shorter(keptMs(c.beforeTighten), keptMs(c)) : 0;
	return h('section.ci-tighten', { 'aria-label': 'Tighten' },
		h('span.ci-tighten-ic', { 'aria-hidden': 'true' }, icon('tighten', 24)),
		h('div.grow', { role: 'status' }, h('b', done ? 'Tightened' : 'Tighten'), h('small', done ? hms(gone) + ' of quiet cut out' : 'Cut out the quiet parts')),
		h('button.cp-btn.tonal', { type: 'button', 'data-key': 'ci-tighten', 'aria-label': done ? 'Undo Tighten' : 'Tighten',
			onclick: () => (done ? undoTighten(r, c) : openTighten(r, c)) }, done ? 'Undo' : 'Tighten'));
}
function openTighten(r, c) {
	const t = view.tighten = { key: clipKey(r, c), ends: true, pauses: true, minMs: Tighten.MIN_PAUSE, sound: null };
	render();
	quietPeaks(r, c, () => view.tighten !== t).catch((e) => { applog.add('W', 'Listening for quiet parts failed: ' + (e && e.message)); return null; }).then((o) => {
		if (view.tighten !== t) return;
		t.sound = o || { peaks: [] };
		render();
	});
}
/** The sheet: what goes, the choices, Listen first and Tighten. It changes in place, so a slider under a finger stays. */
function tightenBox(t) {
	const r = recordings.find((x) => t.key.startsWith(x.file + ':')), c = r && r.clips.find((x) => clipKey(r, x) === t.key);
	/* each build has its own picture to watch */
	const unwatch = () => { if (t.watch) t.watch.disconnect(); t.watch = null; };
	unwatch();
	if (!c) { view.tighten = null; return null; }
	const close = () => { if (t.listening && player.key === 'trim') player.stop(); unwatch(); view.tighten = null; render(); };
	const make = (body) => openBox(box({ cls: '.sheet.tighten', id: 'tighten-title', title: 'Tighten', sub: 'Cuts out the quiet parts', onClose: close, body }));
	if (!t.sound) return make(h('p.ti-wait', { role: 'status' }, h('span.spinner'), 'Listening for quiet parts…'));
	const o = t.sound, most = o.peaks.length ? Tighten.plan(o, c, { ends: true, pauses: true, minMs: 500 }) : null;
	if (!most || !most.gone) return make(h('p.ti-wait', { role: 'status' }, 'No quiet parts to cut'));
	if (t.listening && (player.key !== 'trim' || player.paused)) t.listening = false;
	let plan;
	const from = h('span'), to = h('b'), short = h('span.ti-short'), endsSub = h('small'), pauseSub = h('small'), value = h('b.ti-value'), canvas = h('canvas', { 'aria-hidden': 'true' });
	const listen = h('button.cp-btn.tonal', { type: 'button', 'data-key': 'ti-listen' }), go = h('button.cp-btn.main', { type: 'button', 'data-key': 'ti-go' }, 'Tighten');
	const sw = (label, sub, k) => {
		const el = h('button.ti-row', { type: 'button', role: 'switch', 'aria-checked': String(t[k]), 'data-key': 'ti-' + k, onclick: () => { t[k] = !t[k]; el.setAttribute('aria-checked', String(t[k])); knob.setAttribute('aria-checked', String(t[k])); change(); } });
		const knob = h('span.switch', { 'aria-checked': String(t[k]), 'aria-hidden': 'true' });
		el.append(h('span.grow', h('b', label), sub), knob);
		return el;
	};
	const range = h('input', { type: 'range', min: 0.5, max: 5, step: 0.1, value: t.minMs / 1000, 'aria-label': 'Cut pauses longer than' });
	const listenWords = () => listen.replaceChildren(icon(t.listening ? 'stop' : 'play', 20), t.listening ? 'Stop' : 'Listen first');
	const paint = () => {
		plan = Tighten.plan(o, c, t);
		/* the lengths as the clip's page counts them: whole seconds */
		const was = keptMs(c), now = keptMs(plan);
		from.textContent = hms(was); to.textContent = hms(now); short.textContent = hms(shorter(was, now)) + ' shorter';
		endsSub.textContent = t.ends ? hms(Math.round(plan.endsMs / 1000) * 1000) + ' of quiet' : 'Left as they are';
		pauseSub.textContent = t.pauses ? plan.found + (plan.found === 1 ? ' pause' : ' pauses') + ' · ' + hms(Math.round(plan.pausesMs / 1000) * 1000) + ' in all' : 'Left as they are';
		value.textContent = t.minMs / 1000 + ' s';
		range.setAttribute('aria-valuetext', value.textContent);
		go.disabled = listen.disabled = !plan.gone;
		listenWords();
		draw();
	};
	/* the sound as it is now, with what goes marked */
	const draw = () => {
		const pen = canvasPen(canvas);
		if (!pen || !plan) return;
		const { g, w, h: hh } = pen, all = Math.max(1, keptMs(c)), m = barMeasure(false), n = m.count(w), left = m.left(w, n);
		const keeps = keptParts(plan.startMs, plan.endMs, plan.skips), goes = (ms) => !keeps.some(([a, b]) => ms >= a && ms < b);
		const x = (ms) => timeToKept(c, ms) / all * w;
		let at = c.startMs;
		for (const [a, b] of keeps.concat([[c.endMs, c.endMs]])) {
			if (x(a) - x(at) >= 1) {
				g.fillStyle = tokenColour('--quiet-shade'); roundRect(g, x(at), 0, x(a) - x(at), hh, 3);
				g.fillStyle = tokenColour('--amber-ink'); roundRect(g, x(at), 0, Math.max(3, x(a) - x(at)), 5, 2);
			}
			at = b;
		}
		for (let k = 0; k < n; k++) {
			const a = keptToTime(c, all * k / n), b = keptToTime(c, all * (k + 1) / n);
			let v = 0;
			for (let i = Math.floor((a - o.startMs) / Tighten.STEP), e = Math.max(i + 1, Math.ceil((b - o.startMs) / Tighten.STEP)); i < e && i < o.peaks.length; i++) v = Math.max(v, o.peaks[i]);
			g.fillStyle = goes((a + b) / 2) ? tokenColour('--muted') : tokenColour('--wave-kept');
			soundBar(g, left + k * m.pitch, hh / 2 + 3, goes((a + b) / 2) ? 0 : (hh - 14) * Math.min(1, v), m);
		}
	};
	const change = () => { if (t.listening) { player.stop(); t.listening = false; } paint(); };
	range.addEventListener('input', () => { t.minMs = Math.round(Number(range.value) * 1000); fillRange(range); change(); });
	range.addEventListener('pointerdown', () => { amountDrag = range; });
	const up = () => { if (amountDrag !== range) return; amountDrag = null; if (range.late) render(); };
	range.addEventListener('pointerup', up); range.addEventListener('pointercancel', up); range.addEventListener('change', up);
	listen.onclick = () => {
		if (t.listening) { player.stop(); t.listening = false; return listenWords(); }
		t.listening = true; listenWords();
		player.play('trim', r.file, plan.startMs, plan.endMs, plan.startMs, plan.skips);
	};
	go.onclick = () => {
		if (!plan.gone) return;
		c.beforeTighten = { startMs: c.startMs, endMs: c.endMs, skips: c.skips && c.skips.map((k) => k.slice()), after: Queue.cut(plan) };
		unwatch(); view.tighten = null;
		saveCut(r, c, plan.startMs, plan.endMs, plan.skips);
		toast('Tightened: ' + hms(shorter(keptMs(c.beforeTighten), keptMs(c))) + ' of quiet cut out', { label: 'Undo', run: () => {
			const now = recordings.find((x) => x.file === r.file), clip = now && now.clips.find((x) => x.id === c.id);
			if (clip && tightened(clip)) undoTighten(now, clip);
		} });
	};
	const md = make([
		h('div.ti-lengths', from, h('span.ti-arrow', { 'aria-label': 'to' }, '→'), to, short),
		h('div.ti-wave', canvas, h('span.ti-legend', h('i', { 'aria-hidden': 'true' }), 'Quiet parts that go')),
		sw('Start and end', endsSub, 'ends'), sw('Pauses in the middle', pauseSub, 'pauses'),
		h('div.ti-slide', h('div.ti-slidehead', h('span', 'Cut pauses longer than'), value), range),
		h('div.ti-keys', listen, go)]);
	paint();
	/* drawn once the box is open and has a size, and again when that changes */
	if (window.ResizeObserver) (t.watch = new ResizeObserver(draw)).observe(canvas);
	return md;
}

/* ---------- sharing one clip, with its note ---------- */
/** Whether this browser can hand a sound file to other apps. */
function canShareFiles() {
	try { return !!(navigator.canShare && navigator.canShare({ files: [new File([' '], 'a.wav', { type: 'audio/wav' })] })); } catch { return false; }
}
/** One clip's Share: a box that asks Video or Audio only, and what to send with it. Where files can't be shared and there is no
 * video, the sound is downloaded at once. */
function shareOne(r, c) {
	const x = clipVideoInfo(r, c), video = !!(x && x.v && x.v.state === 'done' && x.controller), files = canShareFiles();
	if (!files && !video) return shareClip(r, c);
	const s = view.share = { key: clipKey(r, c), files, text: c.note || '', wav: null, busy: files };
	render();
	/* made now, so that the tap that shares has it at once */
	if (files) clipWav(r, c).catch((e) => { applog.add('W', 'The clip’s sound couldn’t be made: ' + (e && e.message)); return null; }).then((w) => {
		s.wav = w; s.busy = false;
		if (view.share !== s) return;
		if (!w && !video) { view.share = null; render(); } else if (s.ready) s.ready();
	});
}
/** A key of the share sheet: Video, Audio only. */
const shareChoice = (label, ic, sub, onclick, k, off) => h('button.ci-choice', { type: 'button', 'data-key': k, disabled: off, onclick }, h('span.ci-choice-ic', { 'aria-hidden': 'true' }, icon(ic, 22)), h('span.grow', h('b', label), h('small', sub)));
/** "Send the note with it" and the words, for this share only; [s].text keeps what is typed. */
function noteBlock(s) {
	const on = () => settings.shareNote !== false;
	const field = h('textarea.share-text', { rows: 3, 'aria-label': 'Note to send', 'aria-describedby': 'share-hint', disabled: !on() });
	field.value = s.text;
	field.addEventListener('input', () => { s.text = field.value; });
	const knob = h('span.switch', { 'aria-checked': String(on()), 'aria-hidden': 'true' });
	const sw = h('button.share-switch', { type: 'button', role: 'switch', 'aria-checked': String(on()), 'data-key': 'share-note', onclick: () => {
		settings.shareNote = !on(); saveSettings();
		sw.setAttribute('aria-checked', String(on())); knob.setAttribute('aria-checked', String(on())); field.disabled = !on();
	} }, h('span.grow', 'Send the note with it'), knob);
	return h('div.share-note', sw, field, h('p#share-hint', 'Tap to change it for this share only. The clip’s own note stays as it is.'));
}
/** The words to send, also copied (with [said]), for an app that leaves them out; within the tap, and silent if it can't. */
function sentWords(s, said = 'Note copied too. Paste it if the app leaves it out.') {
	const text = settings.shareNote !== false ? s.text.trim() : '';
	if (text && navigator.clipboard) { try { navigator.clipboard.writeText(text).then(() => toast(said), () => {}); } catch { /* fine */ } }
	return text;
}
const shareTitle = (c) => 'Share or save ' + (c.number ? 'Clip ' + c.number : 'this clip');
function shareBox(s) {
	const r = recordings.find((x) => s.key.startsWith(x.file + ':')), c = r && r.clips.find((x) => clipKey(r, x) === s.key);
	if (!c) { view.share = null; return null; }
	const x = clipVideoInfo(r, c), video = !!(x && x.v && x.v.state === 'done' && x.controller), name = shortName(c);
	const close = () => { view.share = null; render(); };
	const note = s.files ? noteBlock(s) : null;
	const words = (said) => (s.files ? sentWords(s, said) : '');
	const only = shareChoice('Audio only', 'music', s.busy ? 'Preparing…' : 'The sound with your latest edits', () => {
		const w = s.wav, text = words();
		view.share = null;
		if (w) shareWav(r, c, w, text); else shareClip(r, c);
		render();
	}, 'share-audio', !!s.busy);
	/* made ready in place: a rebuild would take the words being typed from under the keyboard */
	s.ready = () => { only.disabled = false; only.querySelector('small').textContent = 'The sound with your latest edits'; };
	return openBox(box({ cls: '.sheet.share', id: 'share-title', title: shareTitle(c), sub: 'Then pick an app, or save it to this device.', onClose: close,
		body: [note, h('div.ci-choices',
			video ? shareChoice('Video', 'video', 'The extracted video as it is', () => { words('Note copied. Paste it when you share the video.'); view.share = null; askDownload(x.vfile, c.id, name, '', keptMs(x.fileClip)); }, 'share-video') : null,
			only)] }));
}

/** Share: the sound as it is now; it says it's busy while the file is made. */
async function shareClip(r, c) { view.sharing = true; render(); try { await shareClipAudio(r, c); } finally { view.sharing = false; render(); } }
/** When clip [c]'s card says its session began: the OBS recording that holds it (not the entry's own start, which may be later or on
 * the next day), else when the clip was made (a clip no OBS recording holds). */
function cardStart(r, c) {
	if (keptSession(r)) return r.startedAt;
	const full = withOpen(r), file = homeFile(full, c);
	const o = file && obsRecordings().find((x) => x.file === file);
	return o ? o.startedAt : c.createdAt || r.startedAt;
}
/** A session named by its date ("Sunday 13 Dec, 10:00"); the file's name only for a recording this browser doesn't hold. */
function sessionName(file) {
	const o = obsRecordings().find((x) => x.file === file);
	return o ? sessionDate(o.startedAt) : fileBase(file);
}
/** Clip info's top: Back (Close as a sheet on a wide screen), where it's from, the star. */
function clipTop(r, c, close) {
	const more = h('button.round.ci-more', { type: 'button', 'data-key': 'ci-more', 'aria-haspopup': 'menu', 'aria-expanded': 'false' }, icon('moreV', 22));
	more.setAttribute('aria-label', 'More for this clip');
	const bar = h('div.ci-top',
		h('button.round.ci-back', { type: 'button', 'aria-label': 'Back', onclick: () => close() }, icon('back', 22)),
		h('button.round.ci-close', { type: 'button', 'aria-label': 'Close', onclick: () => close() }, icon('close', 22)),
		h('span.ci-where', sessionDate(cardStart(r, c))),
		/* the star: one tap, so the best clips are easy to find again */
		h('button.round.ci-star' + (c.fav ? '.on' : ''), { type: 'button', 'aria-pressed': String(!!c.fav), 'aria-label': 'Star', onclick: () => { c.fav = !c.fav; saveRecordings(); } }, icon(c.fav ? 'starOn' : 'star', 24)),
		more);
	more.onclick = popMenu(more, bar, [['Delete clip', () => askDeleteClip(r, c), true]]);
	return bar;
}
/** Whether any of the clip's projects has changes not yet made into a video. */
const studioDirty = (c) => [...Projects.dirty].some((key) => keyClip(key) === c.id && !Projects.hidden.has(key));
/** The Clip Studio key with unsaved work in its project: an 8 px amber dot, said and shown as "carry on where you left off". */
function studioKey(btn, dirty) {
	if (!dirty) return btn;
	btn.querySelector('.cp-ic').append(h('span.cp-dot', { 'aria-hidden': 'true' }));
	btn.title = 'Carry on where you left off';
	btn.setAttribute('aria-label', 'Clip Studio, carry on where you left off');
	return btn;
}
/** Clip info's bottom keys, pinned: Edit note, Edit audio, Clip Studio, Share. */
function clipKeys(r, c, key, close) {
	const k = (label, ic, onclick, busy) => h('button.cp-key', { type: 'button', 'data-key': 'cp-' + ic, disabled: !onclick, 'aria-busy': busy ? 'true' : undefined, onclick: onclick || undefined },
		h('span.cp-ic', { 'aria-hidden': 'true' }, busy ? h('span.spinner') : icon(ic, 22)), h('span.cp-label', label));
	return h('div.cp-bar', { role: 'group', 'aria-label': 'Clip actions' },
		k('Edit note', 'edit', () => openNote(key, 'clip', 'cp-edit')),
		/* the editor comes back here when it closes */
		k('Edit audio', 'cut', () => { view.editBack = key; close(true); openEditor(r, c); }),
		/* Clip Studio opens over this page, which waits under it */
		hasProjects(c) ? studioKey(k('Clip Studio', 'film', () => openProjects(r, c)), studioDirty(c)) : null,
		k(view.sharing ? 'Preparing…' : 'Share', 'share', view.sharing ? null : () => shareOne(r, c), !!view.sharing));
}

/** One sheet for a clip (Play, Trim, Note, Download, Delete) or a recording (Export, Delete). */
function recordingSheet() {
	let dlg = h('dialog.sheet', { 'aria-labelledby': 'sheet-title' });
	/* [keep]: leaving for the editor, which comes back to the same place */
	const close = (keep) => { if (view.sheet && view.sheet.clip && keep !== true) pageScroll.delete('ci:' + view.sheet.clip); view.sheet = null; view.sheetMode = 'clip'; dlg.close(); render(); };
	let title = '', sub = '', body = [], keys = {};
	if (view.sheet.clip) {
		const key = view.sheet.clip;
		const r = recordings.find((x) => key.startsWith(x.file + ':'));
		const c = r && r.clips.find((x) => clipKey(r, x) === key);
		if (!c) { view.sheet = null; return null; }
		const mode = view.sheetMode || 'clip';
		const q = mode === 'delete' ? projectsQuestion('this clip', false, view.sheetGoing || []) : null;
		title = mode === 'delete' ? (q ? q.title : 'Delete ' + shortName(c) + '?') : clipName(c, r);
		/* one time of day (when it began), then the day: never two clock times side by side */
		sub = clipLength(keptMs(c)) + (cleanSkips(c).length ? ' · ' + cleanSkips(c).length + ' cut out' : '') + ' · ' + clipClock(r, c) + ' · ' + dayLabel(cardStart(r, c)) + (c.recovered ? ' · saved after the page closed' : '');
		body = clipPageRows(r, c, key, close);
		/* deleting asks first, then Undo still follows */
		if (mode === 'delete') {
			body = [q ? h('p.box-line', q.body) : null, h('p.box-line', 'The clip, its note and its tags go from this browser. The OBS recording on the PC isn’t touched.')];
			keys = { main: { label: 'Delete', danger: true, key: 'del-go', run: () => {
				if (player.key === key) player.stop();
				r.clips = r.clips.filter((x) => x.id !== c.id);
				saveRecordings();
				offerUndo('Clip deleted', () => { r.clips.push(c); r.clips.sort((a, b) => a.startMs - b.startMs); saveRecordings(); });
				close();
			} }, second: { label: q ? 'Keep' : 'Cancel', key: 'del-cancel', run: () => { view.sheetMode = 'clip'; render(); } } };
		}
	} else {
		const card = cardFor(view.sheet.card);
		if (!card) { view.sheet = null; return null; }
		const sid = cssId(card.id), several = card.files.length > 1, items = card.items;
		/* the card's clips on its own time */
		const timed = items.map((x) => Object.assign({}, x.c, { startMs: x.s, endMs: x.e }));
		title = sessionDate(card.startedAt) + ' · ' + durationText(card.durationMs);
		sub = [clipsText(items.length), card.files.map((o) => fileBase(o.file)).join(' · '), !card.r && obsState(card.files[0]).line].filter(Boolean).join(' · ');
		const snd = card.r ? cardSound(card) : null;
		const line = card.r && card.files.length ? swapLine(card.full, card.durationMs) : null;
		/* each recording's own: the booth list, its sound, its clip list */
		const each = card.files.map((o) => {
			const of = several ? ' · ' + fileBase(o.file) : '', st = obsState(o), playing = player.key === 'aac:' + o.file;
			const named = (words) => ({ type: 'button', 'aria-label': words + of });
			/* its sound, as in the app: Play once it's here (with Share), Sync while it's on the PC, the
			 * progress while it comes over, and, while OBS still records it, Sync when it stops */
			const sound = st.action === 'play'
				? h('div.row', h('button.btn.big.grow' + (card.r ? '.tonal' : '.primary'), Object.assign(named(playing ? 'Stop playing' : card.r ? 'Play OBS’s sound' : 'Play'), { onclick: () => { if (playing) player.stop(); else player.playAac(o.file); close(); } }), icon(playing ? 'stop' : 'play', 18), playing ? 'Stop playing' : card.r ? 'Play OBS’s sound' : 'Play'),
					h('button.btn.outline.big', Object.assign(named('Share sound'), { onclick: () => shareAacFile(o.file) }), icon('share', 18), 'Share sound'))
				: st.action === 'stop'
					? h('div.save-progress', h('div.grow', h('div', st.line), h('div.bar', h('i', { style: { width: st.pct + '%' } }))),
						h('button.btn.outline', Object.assign(named('Cancel'), { onclick: () => wantSync(o.file, false) }), 'Cancel'))
					: st.action === 'none'
						? syncRowFor(o.file)
						: h('button.btn.big' + (card.r ? '.tonal' : '.primary'), Object.assign(named(st.action === 'retry' ? 'Try again' : st.enabled ? 'Sync' : 'Connect to sync its sound'), { disabled: !st.enabled, onclick: () => saveAac(o.file) }), icon(st.action === 'retry' ? 'sync' : 'down', 18),
							st.action === 'retry' ? 'Try again' : st.enabled ? 'Sync' : 'Connect to sync its sound');
			return [several ? h('h3.tl-title.sheet-file', fileBase(o.file)) : null,
				boothSection(o.file),
				sound];
		});
		const listed = listFiles(card);
		/* one row for the session's clip lists */
		const listRow = listed.length ? h('button.btn.tonal.big', { type: 'button', 'data-key': 'obs-list', onclick: () => {
			view.sheet = null; view.pgFocus = 'sess-more:' + sid;
			if (listed.length > 1) openClipLists(card.id, 'sess-more:' + sid); else openClipList(listed[0]);
		} }, icon('list', 18), 'Clip list') : null;
		const first = items.find((x) => !(x.c.note || '').trim());
		const sounding = !!snd && player.key === snd.key;
		body = [
			timed.length ? obsTimeline({ durationMs: card.durationMs }, timed, card.r ? 'session' : 'recording') : null,
			snd && snd.own ? h('button.btn.primary.big', { type: 'button', 'data-key': 'sheet-play', onclick: () => { if (sounding) player.stop(); else snd.play(); close(); } }, icon(sounding ? 'stop' : 'play', 18), sounding ? 'Stop playing' : 'Play') : null,
			line ? swapRow(line, 'sheet', (act) => swapDo(card.full, act)) : null,
			each,
			listRow,
			/* naming every clip of the session in one go: the note sheet, from the first without a note */
			first ? h('div.row', h('button.btn.tonal', { type: 'button', onclick: () => { view.sheet = null; openNote(clipKey(first.r, first.c), 'session', 'sess-more:' + sid); } }, icon('edit', 18), 'Add notes to its clips')) : null,
			items.length ? null : h('div.small', card.r ? 'No clips in this session.' : 'No clips in this recording.'),
			card.live || card.recording ? null : h('div.row.end', h('button.btn.text.danger-text', { type: 'button', onclick: card.r ? () => deleteSession(card) : () => { if (removeObs(card.id)) close(); } }, icon('trash', 18), card.r ? 'Delete this session' : 'Remove from list')),
			card.files.length ? h('div.small', { style: { textAlign: 'center' } }, several ? 'The recordings stay on the PC.' : 'The recording itself stays on the PC.') : null];
	}
	const bare = view.sheet.clip && (view.sheetMode || 'clip') === 'clip';
	const places = [];
	if (bare) {
		/* Clip info: a page of its own on a phone (a centred sheet from 720 px), the keys pinned under what scrolls */
		const r = recordings.find((x) => view.sheet.clip.startsWith(x.file + ':')), c = r.clips.find((x) => clipKey(r, x) === view.sheet.clip);
		const scroller = keepPlace(h('div.sheet-body.clip-page', body), 'ci:' + view.sheet.clip);
		places.push([scroller, 'ci:' + view.sheet.clip]);
		dlg.classList.add('ci-page');
		/* a phone keeps its tabs under the keys: they close the page and go there */
		dlg.append(h('div.ci-col', clipTop(r, c, close), scroller, clipKeys(r, c, view.sheet.clip, close), mainNav('.ci-nav', (id) => { view.name = id; view.open = null; close(); })));
		dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); close(); });
		dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
	} else dlg = box(Object.assign({ cls: '.sheet', id: 'sheet-title', title, sub, body, onClose: () => close() }, keys));
	setTimeout(() => showOver(dlg, places, false), 0);
	return dlg;
}

/* ---------- settings: the PC, search, then eight rows that each open their own page ---------- */
/** Every page and its settings, from what is stored now. Item: [kind, id, label, sub, ...]; kinds: switch, group, select, text, info, note, action, danger. */
/** The steps of each setting that is an amount on a scale, as the app's Amounts.kt has them, left to right. */
const Amounts = {
	/* how far the live mix is turned down, percent; 100 is silent */
	DUCK: [80, 85, 90, 95, 100],
	/* seconds */
	CLIP_LAST: [10, 15, 20, 30, 45, 60, 90, 120],
	/* minutes; 0 never */
	REMIND: [0, 5, 10, 15, 20, 30, 45, 60],
	/* ms; stopping a recording can't be undone, so never under a second */
	HOLD: [1000, 1500, 2000, 2500, 3000],
	/* seconds; 0 off */
	SILENCE: [0, 5, 10, 15, 20, 30, 45, 60],
	/* hours */
	DISK: [1, 2, 3, 4, 6, 8, 12],
	/* frames a minute */
	DROPS: [25, 50, 100, 200, 300, 500],
	/* percent; 0 off */
	TOUCH: [0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100],
};
/** The step a stored [value] shows at: the nearest, the lower of two as near. The value itself is left as it is. */
const nearestStep = (steps, value) => steps.reduce((best, v, i) => (Math.abs(v - value) < Math.abs(steps[best] - value) ? i : best), 0);
/** An amount as a screen reader says it: "30 s" is "30 seconds". */
function spoken(words) {
	const m = /^(\S+) (s|min|h)$/.exec(words);
	if (m) return m[1] + ' ' + { s: 'second', min: 'minute', h: 'hour' }[m[2]] + (m[1] === '1' ? '' : 's');
	return words.endsWith('%') ? words.slice(0, -1) + ' percent' : words;
}
/** The slider a finger or the mouse is on: the page isn't rebuilt under it (see render). */
let amountDrag = null;
/**
 * A setting that is an amount: its name, the chosen one in words at the right, a stepped slider under them and words at its
 * two ends. A drag sideways moves it (an up-and-down one scrolls the page), the arrow keys too. [it.live] hears every step as
 * it is reached; it is saved on letting go, and only if the person moved it.
 */
function amountSlider(it, q) {
	const steps = it.steps, last = steps.length - 1, stored = it.current !== undefined ? it.current : settings[it.id];
	const first = nearestStep(steps, stored);
	const value = h('span.se-amount-v', { 'aria-hidden': 'true' });
	const range = h('input', { type: 'range', min: 0, max: last, step: 1, 'data-key': 'set-' + it.id, 'aria-label': it.label });
	range.value = first;
	const below = it.below ? h('span.se-example') : null;
	let at = first, down = false, moved = false;
	const paint = () => {
		const words = it.say(steps[at]);
		value.textContent = words;
		range.setAttribute('aria-valuetext', spoken(words));
		range.style.setProperty('--pct', (at / last) * 100 + '%');
		if (below) it.below(below, steps[at]);
	};
	const save = () => {
		if (!moved) return;
		moved = false;
		if (it.set) { it.set(steps[at]); render(); } else setSetting(it.id, steps[at]);
	};
	/* the finger or button is off it: what is let go of is saved, and a rebuild that waited is done now */
	const release = () => {
		if (!down) return;
		down = false;
		const late = range.late;
		amountDrag = null;
		range.late = false;
		if (moved) save(); else if (late) render();
	};
	range.addEventListener('pointerdown', () => { down = true; amountDrag = range; });
	range.addEventListener('input', () => { const to = +range.value; if (to === at) return; at = to; moved = true; paint(); feedback.detent(); if (it.live) it.live(steps[at]); });
	range.addEventListener('change', () => { if (!down) save(); });
	range.addEventListener('pointerup', () => setTimeout(release, 0));
	/* the page took the finger to scroll: the slider goes back to where it was */
	range.addEventListener('pointercancel', () => { at = first; range.value = first; moved = false; paint(); if (it.live) it.live(null); release(); });
	range.addEventListener('lostpointercapture', () => setTimeout(release, 0));
	paint();
	return h('div.se-row.se-col.se-amount',
		h('div.se-amount-head', h('span.se-name', lit(it.label, q)), value),
		it.sub ? h('span.se-sub', it.sub) : null,
		h('div.se-slide', h('span.se-ticks', { 'aria-hidden': 'true' }, steps.map(() => h('i'))), range),
		it.ends ? h('div.se-ends', { 'aria-hidden': 'true' }, h('span', it.ends[0]), h('span', it.ends[1])) : null,
		below);
}

/*
 * The Spectrum page's small live picture: the player's own analyser and drawing over a made-up sound, so both sliders are
 * seen working. It moves only while it can be seen, and stands still where less motion is asked for.
 */
const SpecPreview = {
	RATE: 44100, sound: null, spec: null, el: null, seen: true, running: false,
	/** Four seconds of something like music (bass, chords, ticks and a little hiss), the same every time. */
	make() {
		const out = new Float32Array(this.RATE * 4), bass = [55, 55, 73.4, 82.4];
		const chords = [[220, 277.2, 329.6], [220, 261.6, 329.6], [293.7, 370, 440], [329.6, 415.3, 493.9]];
		let seed = 4, low = 0;
		for (let i = 0; i < out.length; i++) {
			const t = i / this.RATE, bar = Math.floor(t) % 4, beat = t % 0.5, tick = t % 0.25, wave = (hz) => Math.sin(2 * Math.PI * hz * t);
			let v = 0.45 * Math.sin(2 * Math.PI * (50 * beat - (20 * Math.exp(-beat * 30)) / 30)) * Math.exp(-beat * 9) + 0.2 * wave(bass[bar]) + 0.08 * wave(bass[bar] * 2);
			for (const note of chords[bar]) { const wobble = 1 + 0.003 * Math.sin(2 * Math.PI * 5 * t); for (let n = 1; n <= 8; n++) v += (0.05 / Math.pow(n, 1.3)) * wave(note * n * wobble); }
			seed = (seed * 16807) % 2147483647;
			const noise = seed / 2147483647 - 0.5;
			low += (noise - low) * 0.12;
			out[i] = v + 0.05 * low + 0.1 * (noise - low) * Math.exp(-tick * 40) + 0.004 * noise;
		}
		return out;
	},
	element() {
		if (!this.el) {
			const canvas = h('canvas', { role: 'img', 'aria-label': 'Example of the spectrum' });
			const side = { getFloatTimeDomainData: (to) => {
				const end = Math.floor(((performance.now() % 4000) * this.RATE) / 1000), n = this.sound.length;
				for (let k = 0; k < to.length; k++) to[k] = this.sound[(end - to.length + k + n) % n];
			} };
			this.spec = Object.assign(Object.create(Spectrum), { canvas, ctx: { state: 'running', sampleRate: this.RATE }, input: {}, sides: [side, side],
				levels: null, heard: null, held: null, powers: null, samples: null, rate: 0, last: 0, due: 0, drawn: '' });
			this.el = h('div.se-preview', canvas, h('span', { 'aria-hidden': 'true' }, 'Example'));
			if (window.IntersectionObserver) new IntersectionObserver((all) => { this.seen = all[all.length - 1].isIntersecting; }).observe(this.el);
		}
		if (!this.running) { this.running = true; requestAnimationFrame(() => this.loop()); }
		return this.el;
	},
	still: () => matchMedia('(prefers-reduced-motion: reduce)').matches,
	draw() {
		if (!this.sound) this.sound = this.make();
		this.spec.frame(true, null);
	},
	loop() {
		if (!this.el.isConnected) { this.running = false; return; }
		if (this.seen && !document.hidden) {
			const s = this.spec;
			/* a still picture is drawn once, and again only when its size or a setting changes */
			if (!this.still()) this.draw();
			else {
				const now = [s.canvas.clientWidth, s.canvas.clientHeight, textScale(), document.documentElement.className, Spectrum.sliding.average ?? settings.spectrumAverage].join();
				if (now !== this.stillAt) { this.stillAt = now; s.levels = null; this.sound = this.sound || this.make(); this.draw(); }
			}
		}
		requestAnimationFrame(() => this.loop());
	},
};

function settingsPages() {
	const s = settings;
	const ctl = state.canSendClipList;
	const vib = ['Off', 'Light', 'Medium', 'Strong'];
	const differ = state.plugin && state.plugin !== VERSION;
	const average = Spectrum.AVERAGES[s.spectrumAverage][1], speed = Spectrum.FALLS[nearestStep(Spectrum.FALLS.map((f) => f[0]), s.spectrumFall)][1];
	const orOff = (unit) => (v) => (v ? v + unit : 'Off');
	return [
		{ group: 'Sound', id: 'listening', title: 'Listening', icon: 'head', summary: (s.autoListen ? 'Starts when connected' : 'Starts when you switch it on') + ' · ' + (s.duckPct === 100 ? 'mix silent' : 'mix lowered ' + s.duckPct + '%') + ' while a clip plays', items: [
			{ kind: 'switch', id: 'autoListen', label: 'Start listening when connected', words: 'sound mix' },
			{ kind: 'slider', id: 'duckPct', label: 'When you play a clip, lower the mix', steps: Amounts.DUCK, say: (v) => (v >= 100 ? 'Silent' : v + '%'), ends: ['80%', 'Silent'], words: 'sound duck volume' },
		] },
		/* both are read every frame, so they work at once on what is playing */
		{ group: 'Sound', id: 'spectrum', title: 'Spectrum', icon: 'peak', summary: 'Averaging ' + average.toLowerCase() + ' · speed ' + speed.toLowerCase(), items: [
			{ kind: 'preview', id: 'preview' },
			{ kind: 'slider', id: 'spectrumAverage', label: 'Averaging', sub: 'How wide a band each point of the line covers. A clear note shows its true level at every step. A full-level tone reads 0 dB.', steps: [0, 1, 2, 3, 4, 5], say: (v) => Spectrum.AVERAGES[v][1],
				ends: ['Smoother', 'More detail'], words: 'spectrum smoothing octave analyser analyzer graph rta', live: (v) => { Spectrum.sliding.average = v; }, set: (v) => { Spectrum.sliding.average = null; setSetting('spectrumAverage', v); } },
			{ kind: 'slider', id: 'spectrumFall', label: 'Speed', sub: 'How fast the line falls back', steps: Spectrum.FALLS.map((f) => f[0]), say: (v) => Spectrum.FALLS.find((f) => f[0] === v)[1],
				ends: ['Very slow', 'Very fast'], words: 'spectrum smoothing fall analyser analyzer graph rta', live: (v) => { Spectrum.sliding.speed = v; }, set: (v) => { Spectrum.sliding.speed = null; setSetting('spectrumFall', v); } },
		] },
		{ group: 'Clips and recording', id: 'clips', title: 'Clips', icon: 'cut', summary: 'Clip that saves ' + lastSecWords() + ' · ' + (s.remindMin ? 'asks after ' + s.remindMin + ' min' : 'never asks'), items: [
			{ kind: 'slider', id: 'clipLastSec', label: 'Clip that saves the last', sub: 'Hold Start clip for 1 second', steps: Amounts.CLIP_LAST, say: lastWords, ends: ['10 s', '2 min'], words: 'clip that last seconds' },
			{ kind: 'slider', id: 'remindMin', label: 'Ask “Still clipping?” after', steps: Amounts.REMIND, say: (v) => (v ? v + ' min' : 'Never'), ends: ['Never', '60 min'], words: 'reminder running' },
			{ kind: 'switch', id: 'spaceForClip', label: 'Space starts and ends a clip', words: 'keyboard key' },
			{ kind: 'switch', id: 'showTags', label: 'Show tags', sub: 'On each clip in Recordings', words: 'tag' },
		] },
		{ group: 'Clips and recording', id: 'rec', title: 'OBS recordings', icon: 'rec', summary: 'Hold Stop for ' + holdWords() + (s.autoSaveAac ? ' · each recording syncs by itself' : ''), items: [
			{ kind: 'switch', id: 'autoSaveAac', label: 'Sync each recording by itself', sub: 'OBS\u2019s clean sound goes into your session when OBS stops', words: 'aac sync save sound to this browser' },
			/* stopping the service recording can't be undone: never shorter than a second */
			{ kind: 'slider', id: 'holdMs', label: 'Hold to stop recording', steps: Amounts.HOLD, say: (v) => v / 1000 + ' s', ends: ['1 s', '3 s'], words: 'stop' },
		] },
		{ group: 'Clips and recording', id: 'booth', title: 'Booth', icon: 'pc', summary: ctl ? (s.pcClipLists ? 'Clip list sent automatically' : 'Clip list only when you send it') : (s.suggestAuto ? 'Clips suggested to the booth automatically' : 'Clips suggested when you send the list'), items: [
			/* the .edl and .csv beside the recording on the PC: only the controller's list is saved there */
			ctl ? { kind: 'group', id: 'pcClipLists', label: 'Clip list on the PC', sub: 'Saved beside the recording for the editor', options: [[true, 'Automatically'], [false, 'Only when I send it']], words: 'edl csv' }
				: { kind: 'info', id: 'pcClipLists', label: 'Clip list on the PC', value: 'Controller only', sub: NOT_CONTROLLER_CLIP_LIST, words: 'edl csv' },
			...(booth.available ? (ctl
				? [{ kind: 'info', id: 'boothList', label: 'Booth list', value: 'Your clips go straight on it' },
					{ kind: 'group', id: 'videoApproval', label: 'Videos others ask for', sub: 'The OBS Director app on the PC extracts them', options: [[true, 'Wait for my approval'], [false, 'Extracted straight away']], current: booth.approval, set: (v) => setVideoApproval(v), words: 'video extract' }]
				: [{ kind: 'group', id: 'suggestAuto', label: 'My clips to the booth', options: [[false, 'Only when I send the list'], [true, 'Automatically']], words: 'booth list' },
					{ kind: 'info', id: 'approval', label: 'Videos you ask for', value: booth.approval ? 'The controller approves them' : 'Extracted straight away', words: 'video extract' }]) : []),
		] },
		{ group: 'This browser', id: 'alerts', title: 'Warnings', icon: 'alert', summary: [s.silenceSeconds ? 'Silence ' + s.silenceSeconds + ' s' : 'Silence off', 'disk ' + s.diskHours + ' h', s.dropsPerMinute + ' frames a minute'].join(' · '), items: [
			{ kind: 'slider', id: 'silenceSeconds', label: 'Warn if the mix is silent for', steps: Amounts.SILENCE, say: orOff(' s'), ends: ['Off', '60 s'], words: 'alert sound quiet mic' },
			{ kind: 'switch', id: 'alertClipping', label: 'Warn if the mix is too loud', sub: 'Peaks at 0 dB', words: 'alert clipping peak sound' },
			{ kind: 'switch', id: 'alertRecStop', label: 'Warn if someone else stops the recording', words: 'alert' },
			{ kind: 'slider', id: 'diskHours', label: 'Warn if disk space drops below', steps: Amounts.DISK, say: (v) => v + ' h', ends: ['1 h', '12 h'], words: 'alert pc' },
			{ kind: 'slider', id: 'dropsPerMinute', label: 'Warn if dropped frames pass', steps: Amounts.DROPS, say: (v) => v + ' a minute', ends: ['25', '500'], words: 'alert stream' },
		] },
		{ group: 'This browser', id: 'look', title: 'Look and feel', icon: 'palette', summary: 'Text ' + (TextSize.NAMES[s.textSize] || 'Normal').toLowerCase() + (navigator.vibrate ? ' · vibration ' + (vib[s.haptics] || 'Off').toLowerCase() : ''), items: [
			{ kind: 'group', id: 'look', label: 'Look', options: [['auto', 'Automatic'], ['material', 'Material You'], ['glass', 'Liquid Glass']], words: 'theme style' },
			/* saved on letting go, so the page doesn't jump under the finger; the line below shows the size meanwhile */
			{ kind: 'slider', id: 'textSize', label: 'Text size', sub: 'On top of this browser\u2019s own text size', steps: TextSize.FACTORS.map((f, i) => i), say: (v) => TextSize.NAMES[v], ends: ['Smaller', 'Larger'], words: 'font larger smaller bigger largest smallest letters display',
				below: (el, i) => { el.textContent = '10:00 · Sunday, 3 clips'; el.style.fontSize = TextSize.FACTORS[i] / (TextSize.FACTORS[settings.textSize] || 1) + 'rem'; } },
			...(navigator.wakeLock ? [{ kind: 'switch', id: 'keepScreenOn', label: 'Keep the screen on', sub: 'While connected', words: 'display awake' }] : []),
			...(navigator.vibrate ? [{ kind: 'slider', id: 'haptics', label: 'Vibration', sub: 'Phones only', steps: [0, 1, 2, 3], say: (v) => vib[v], ends: ['Off', 'Strong'], words: 'haptic buzz' }] : []),
			/* heard on letting go */
			{ kind: 'slider', id: 'touchSound', label: 'Touch sound', steps: Amounts.TOUCH, say: orOff('%'), ends: ['Off', '100%'], words: 'tap click volume' },
		] },
		{ group: 'This browser', id: 'browser', title: 'This browser', icon: 'browser', summary: s.deviceName, items: [
			{ kind: 'text', id: 'deviceName', label: 'This browser in OBS', words: 'name device' },
			{ kind: 'danger', id: 'forget', label: 'Forget this browser', value: 'Removes clips, sound and settings here; OBS asks to allow it again', run: askForget, words: 'remove reset' },
		] },
		{ group: 'Keeping and help', id: 'files', title: 'Storage and backup', icon: 'disk', summary: deviceSpace.line(), items: [
			/* buttons, not a slider: a slip of the finger here would delete sound */
			{ kind: 'group', id: 'keepDays', label: 'Keep sessions without clips for', sub: 'Sessions with clips stay, with their sound, until you delete them', options: [[7, '7 days'], [30, '30 days'], [0, 'Forever']], words: 'delete sound' },
			{ kind: 'info', id: 'space', label: 'Sound saved here', value: deviceSpace.line(), sub: deviceSpace.note() || null, words: 'storage space' },
			{ kind: 'action', id: 'backup', label: 'Back up clips and notes', value: 'Save a file', run: () => backupAll() },
			{ kind: 'action', id: 'restore', label: 'Restore from a backup', value: 'Choose a file', run: () => restoreBackup() },
			...(clipCount() || recordings.some((r) => !r.live) ? [{ kind: 'danger', id: 'deleteAll', label: 'Delete all recordings and clips', value: recordings.length + ' stored', run: askDeleteAll }] : []),
		] },
		{ group: 'Keeping and help', id: 'help', title: 'Help and about', icon: 'info', summary: differ ? 'The plugin on the PC is ' + state.plugin + ': versions differ' : 'Page ' + VERSION, warn: differ, items: [
			{ kind: 'info', id: 'version', label: 'OBS Director page ' + VERSION, value: !state.plugin ? 'This page comes from the plugin, so it updates when you update the plugin on the PC.'
				: differ ? 'The plugin on the PC is ' + state.plugin + '. Reload the page after updating it, so they match.' : 'Same version as the plugin on the PC', warn: differ, words: 'version plugin about' },
			{ kind: 'action', id: 'reload', label: 'Reload the page', value: 'Reload', run: () => location.reload(), words: 'refresh' },
			{ kind: 'action', id: 'how', label: 'How OBS Director works', value: 'Open', run: () => { view.help = true; render(); }, words: 'help guide' },
			{ kind: 'action', id: 'walk', label: 'The three steps: connect, listen, clip', value: 'Show', run: () => { view.walk = 0; render(); }, words: 'guide help' },
			{ kind: 'info', id: 'privacy', label: 'Privacy', value: 'Settings, clips and saved audio stay in this browser. It talks only to the OBS PC.' },
			{ kind: 'head', id: 'trouble', label: 'If something goes wrong' },
			{ kind: 'info', id: 'log', label: 'Page log', value: applog.items.length + (applog.items.length === 1 ? ' line · ' : ' lines · ') + applog.kb() + ' KB', words: 'troubleshooting' },
			{ kind: 'action', id: 'logSave', label: 'Save the log', value: noDownloads() ? 'Then choose where it goes' : 'To this device’s Downloads', run: () => saveLog(), words: 'troubleshooting' },
			{ kind: 'danger', id: 'logClear', label: 'Clear the log', value: 'Clear', run: () => { applog.clear(); toast('Log cleared'); render(); }, words: 'troubleshooting' },
		] },
	];
}
/** A setting changed: stored at once under today's key, with what goes with it. */
function setSetting(key, v) {
	settings[key] = v;
	saveSettings();
	if (key === 'suggestAuto' || key === 'pcClipLists') scheduleClipLists();
	if (key === 'touchSound' || key === 'haptics') feedback.tap();
	if (key === 'haptics') feedback.buzz([60, 90, 60]);
	if (key === 'look') { applyLook(); tokenCache.clear(); }
	if (key === 'textSize') applyTextSize();
	if (key === 'keepScreenOn') { if (v) wake.hold(); else wake.drop(); }
	render();
}
/** One setting as its page and the search show it: its name, its value under it (never cut), the control. */
function settingRow(it, q) {
	const name = h('span.se-name', lit(it.label, q));
	const cur = it.current !== undefined ? it.current : settings[it.id];
	if (it.kind === 'switch') {
		const on = !!cur;
		return h('button.se-row', { type: 'button', role: 'switch', 'aria-checked': String(on), 'data-key': 'set-' + it.id, onclick: () => setSetting(it.id, !on) },
			h('span.grow.se-text', name, it.sub ? h('span.se-sub', it.sub) : null), h('span.switch', { 'aria-checked': String(on), 'aria-hidden': 'true' }));
	}
	if (it.kind === 'slider') return amountSlider(it, q);
	if (it.kind === 'preview') return SpecPreview.element();
	if (it.kind === 'head') return h('h3.se-head', it.label);
	if (it.kind === 'group') {
		const pick = (v) => (it.set ? (it.set(v), render()) : setSetting(it.id, v));
		return h('div.se-row.se-col', h('span.se-text', h('span.se-name#se-' + it.id, lit(it.label, q)), it.sub ? h('span.se-sub', it.sub) : null),
			h('div.se-group', { role: 'radiogroup', 'aria-labelledby': 'se-' + it.id },
				it.options.map(([v, l]) => h('button.se-opt' + (cur === v ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(cur === v), 'data-key': 'set-' + it.id + '-' + v, onclick: () => pick(v) }, cur === v ? icon('check', 16) : null, l))));
	}
	if (it.kind === 'select') {
		const sel = h('select.choice', { 'aria-label': it.label, onchange: (e) => setSetting(it.id, it.options[e.target.selectedIndex][0]) },
			it.options.map(([v, l]) => h('option', { selected: cur === v }, l)));
		return h('label.se-row.se-col', h('span.se-text', name, it.sub ? h('span.se-sub', it.sub) : null), sel);
	}
	if (it.kind === 'text') {
		const input = h('input.se-field', { type: 'text', value: settings[it.id], maxlength: 40, 'aria-label': it.label,
			onchange: (e) => { settings[it.id] = e.target.value.trim() || defaultName(); saveSettings(); toast('OBS shows the new name from the next connection.'); render(); } });
		return h('label.se-row.se-col', h('span.se-text', name), input);
	}
	if (it.kind === 'action' || it.kind === 'danger')
		return h('button.se-row' + (it.kind === 'danger' ? '.danger' : ''), { type: 'button', 'data-key': 'set-' + it.id, onclick: it.run }, h('span.grow.se-text', name, h('span.se-sub', it.value)), it.kind === 'action' ? icon('chev', 20) : null);
	return h('div.se-row', h('span.grow.se-text', name, it.value ? h('span.se-sub' + (it.warn ? '.amber' : ''), it.value) : null, it.sub && it.sub !== it.value ? h('span.se-sub', it.sub) : null));
}
/** Where a setting page's search finds words: its name, how it is set, its page, other words for it. */
function settingHay(it, page) {
	const opt = it.options ? (it.options.find((o) => o[0] === (it.current !== undefined ? it.current : settings[it.id])) || [])[1] || '' : '';
	const said = it.kind === 'slider' ? it.say(it.steps[nearestStep(it.steps, settings[it.id])]) : '';
	return [it.label, it.sub || '', it.value || '', opt, said, page.title, it.words || ''].join(' ').toLowerCase();
}
function settingsPage() {
	const pages = settingsPages();
	const wide = window.matchMedia('(min-width: 900px)').matches;
	const q = (view.setQuery || '').trim();
	const open = (id) => { view.setPage = id; render(); };
	const linkWords = { connected: 'Connected · plugin ' + (state.plugin || '–'), lost: 'Connection lost · trying again', connecting: 'Connecting…', pending: 'Waiting for Allow', refused: 'Not connected', naming: 'Not connected' }[state.link];
	const pcCard = h('button.se-pc' + (state.link === 'connected' ? '' : '.off'), { type: 'button', 'data-key': 'se-pc', onclick: pcCardPress, 'aria-haspopup': state.link === 'connected' || state.link === 'lost' ? 'dialog' : null },
		h('span.se-pcicon', icon('pc', 28)), h('span.grow', h('b', state.pc || settings.lastPc || location.hostname), h('span', linkWords), h('small', location.host)), icon('chev', 22));
	const search = h('label.se-search', icon('search', 20),
		h('input', { type: 'search', placeholder: 'Search settings', 'aria-label': 'Search settings', value: view.setQuery || '', oninput: (e) => { if (e.target.value === view.setQuery) return; view.setQuery = e.target.value; render(); } }),
		q ? h('button.round', { type: 'button', 'aria-label': 'Clear search', onclick: () => { view.setQuery = ''; render(); } }, icon('close', 18)) : null);
	let first;
	if (q) {
		const terms = q.toLowerCase().split(/\s+/);
		const found = pages.map((p) => [p, p.items.filter((it) => it.kind !== 'head' && it.kind !== 'preview' && terms.every((t) => settingHay(it, p).includes(t)))]).filter((x) => x[1].length);
		const n = found.reduce((a, x) => a + x[1].length, 0);
		first = [pcCard, search, found.map(([p, items]) => [h('h2.se-found', p.title), h('div.se-list', items.map((it) => settingRow(it, q)))]),
			h('p.se-count', { role: 'status' }, n ? n + (n === 1 ? ' setting found' : ' settings found') : 'No setting matches “' + q + '”')];
	} else {
		const chosen = wide ? view.setPage || 'listening' : null;
		const row = (p) => h('button.se-row.se-page', { type: 'button', 'aria-current': chosen === p.id ? 'page' : 'false', 'data-key': 'page-' + p.id, onclick: () => open(p.id) },
			h('span.se-icon', icon(p.icon, 22)), h('span.grow.se-text', h('span.se-name', p.title), h('span.se-sub' + (p.warn ? '.amber' : ''), p.summary)), icon('chev', 20));
		first = [pcCard, search, h('nav.se-pages', { 'aria-label': 'Settings pages' }, [...new Set(pages.map((p) => p.group))].map((g) => [
			h('h2.se-group-head', g), h('div.se-list', pages.filter((p) => p.group === g).map(row))]))];
	}
	const body = (id) => {
		const p = pages.find((x) => x.id === id) || pages[0];
		return [h('div.page-head', wide ? null : h('button.back-label', { type: 'button', 'aria-label': 'Back to Settings', onclick: () => goBack(() => { view.setPage = null; }) }, icon('back', 22), h('span', { 'aria-hidden': 'true' }, 'Settings'))),
			h(wide ? 'h2.title' : 'h1.title', p.title),
			h('div.se-list', p.items.map((it) => settingRow(it, '')))];
	};
	if (wide) return [h('h1.sr', 'Settings'), h('div.se-wide', h('div.se-first', first), q ? null : h('div.se-body', body(view.setPage || 'listening')))];
	if (view.setPage && !q) return [h('h1.sr', 'Settings'), body(view.setPage)];
	return [h('h1.title.se-title', 'Settings'), first];
}

/** The page's own question before anything that can't be put back, in the one box: a title with the counts, a line on what goes
 * and what stays, the action as the main key (red) and Cancel under it, where focus starts. view.ask = { title, body, label, run, plain }. */
function askDialog() {
	const a = view.ask;
	const close = () => { view.ask = null; render(); };
	const dlg = box({ cls: '.ask', id: 'ask-title', title: a.title, onClose: close, body: h('p.box-line#ask-body', a.body),
		main: { label: a.label, danger: !a.plain, key: 'ask-go', run: () => { view.ask = null; a.run(); render(); } },
		second: { label: a.cancel || 'Cancel', key: 'ask-cancel', run: close } });
	dlg.setAttribute('aria-describedby', 'ask-body');
	setTimeout(() => { if (dlg.open) dlg.querySelector('.box-second').focus(); }, 10);
	return openBox(dlg);
}
function askDeleteAll() {
	const n = clipCount();
	askClips(recordings.flatMap((r) => r.clips.map((c) => [r, c])), n === 1 ? 'this clip' : clipsText(n), { title: 'Delete all recordings and clips?', label: 'Delete all', run: deleteAllClips,
		body: 'Every recording, clip, note and saved sound goes from this browser. The OBS recordings on the PC aren’t touched, and one being made now keeps going, without its clips. You can undo for a few seconds.' });
}
async function askForget() {
	const n = clipCount();
	const names = await Projects.going(recordings.flatMap((r) => r.clips.map((c) => [r, c]))).catch(() => []);
	view.ask = { title: 'Remove everything from this browser?', label: 'Remove everything',
		body: (names.length ? 'Your ' + names.length + ' Clip Studio ' + (names.length === 1 ? 'project goes' : 'projects go') + ' too: ' + namesSaid(names) + '. ' : '') +
			(n ? clipsText(n) + ' and ' : '') + mb(deviceSpace.used) + ' of saved sound go, with your settings. This can’t be undone. OBS will ask someone at the PC to allow this browser again. The OBS recordings on the PC aren’t touched.',
		run: () => {
			try { Object.keys(localStorage).filter((k) => k.startsWith('obsdirector.')).forEach((k) => localStorage.removeItem(k)); } catch { /* fine */ }
			for (const name of ['obsdirector', 'obsdirector-waves']) try { indexedDB.deleteDatabase(name); } catch { /* fine */ }
			location.reload();
		} };
	render();
}

/*
 * The first-time guide (box 13): the first time this browser is connected, three short steps, Connect, Listen and Clip, one at a
 * time in the box, each pointing out the real thing on Monitor by its name and a small drawing of it; then never again (Help can
 * show them once more). Skip or ✕ closes it at any step.
 */
const WALK = [
	['You’re connected', () => 'This page comes from OBS Director on ' + (state.pc || 'the PC') + '. If it ever says Offline, check this device’s Wi-Fi and that OBS is open there.'],
	['Listen to the mix', () => 'Switch on Listen to hear what OBS records, through this device, and see its level. The live mix is lowered while you play a clip.'],
	['Clip the moments', () => 'Press Start clip when something worth keeping begins and End clip when it’s over. Missed the start? Hold Start clip for 1 second to save the last ' + lastSecWords() + '. Trim any clip later.'],
];
/** The real thing on Monitor, drawn small, with the name it has there. */
function walkDrawing(i) {
	if (i === 0) return h('div.walk-draw', { role: 'img', 'aria-label': 'Drawing of the top of Monitor: ' + (state.pc || 'the PC') + ', Connected' },
		h('span.walk-mark', h('i')), h('span.grow', h('b', state.pc || 'the PC'), h('small.ok', 'Connected')));
	if (i === 1) return h('div.walk-draw', { role: 'img', 'aria-label': 'Drawing of the Listen switch' },
		icon('head', 22), h('b.grow', 'Listen'), h('span.walk-switch', h('i')));
	return h('div.walk-draw', { role: 'img', 'aria-label': 'Drawing of the Start clip button' },
		h('span.walk-start', icon('cut', 24), h('span.mo-ct', h('b', 'Start clip'), h('small', holdSub()))));
}
function walkthroughDialog() {
	if (view.walk === undefined && !settings.walkthroughSeen && state.link === 'connected' && view.name === 'monitor' && !view.help && !view.sheet && !view.edit && !view.joined && !document.querySelector('dialog.studio')) view.walk = 0;
	if (view.walk === undefined || view.walk === null) return null;
	const i = view.walk, last = i === WALK.length - 1;
	const [title, text] = WALK[i];
	const done = () => { settings.walkthroughSeen = true; saveSettings(); view.walk = null; render(); };
	const go = (n) => { view.walk = n; render(); };
	return openBox(box({ cls: '.walk', id: 'walk-title', title, sub: 'Step ' + (i + 1) + ' of ' + WALK.length, closeName: 'Close the guide', onClose: done,
		body: [h('div.walk-dots', { 'aria-hidden': 'true' }, WALK.map((_, n) => h('span' + (n === i ? '.on' : '')))), walkDrawing(i), h('p.walk-text', { role: 'status' }, text())],
		main: { label: last ? 'Start' : 'Next', key: 'walk-next', run: () => (last ? done() : go(i + 1)) },
		/* Back at the start, Skip at the end, in one row (first step: only Skip; last: only Back) */
		foot: h('div.walk-row', i > 0 ? h('button.btn.text.box-second', { type: 'button', 'data-key': 'walk-back', onclick: () => go(i - 1) }, 'Back') : h('span'),
			last ? h('span') : h('button.btn.text.box-second', { type: 'button', 'aria-label': 'Skip the guide', 'data-key': 'walk-skip', onclick: done }, 'Skip')) }));
}

/** Help: answers to what comes up during a service, from the ? in the head and from Settings; a problem on screen opens its own answer. */
function helpDialog() {
	const close = () => { view.help = false; render(); };
	const hold = holdWords();
	const touch = touchScreen();
	/* two kinds of question: something is wrong right now, and how do I do something */
	const groups = [
		['Something\u2019s wrong', [
			['sound', 'I hear nothing', 'Switch on Listen on Monitor' + (touch ? '' : ' (or press L)') + ', then tap the page once: browsers only play sound after a tap. If Listen says No sound arriving, the OBS mix is silent or the connection dropped. Check this device\u2019s volume too.'],
			['grey', 'Start clip is grey', 'Clips need the link to OBS. It turns blue once the plugin on the PC answers; if Monitor says Offline, see the next answer.'],
			['offline', 'It says Offline', 'The page reconnects by itself. Until then Monitor shows what it last saw, in grey. Check this device\u2019s Wi-Fi, and that OBS is open on ' + (state.pc || 'the PC') + '. Reload the page in Settings if it stays offline.'],
		]],
		['How do I\u2026', [
			['clip', 'Make a clip', 'Press Start clip when something good happens and End clip when it\u2019s over' + (touch ? '' : ' (Space does both)') + '. Hold Start clip for 1 second to save the last ' + lastSecWords() + ' (Clip that). Cancel throws it away, with Undo for a few seconds. Add a note after, or later in Recordings.'],
			['stop', 'Stop the recording', 'Hold the red Stop on Monitor for ' + hold + '. Only the device allowed to control the recording can stop it; the others show a lock.'],
			['stage', 'Use Stage mode', 'Stage, at the top right' + (touch ? '' : ' (or press S)') + ', shows a big dim timer, the level and Clip, for use beside a stage. ' + (touch ? 'Exit stage mode' : 'Esc or Exit stage mode') + ' leaves it.'],
			['first', 'Connect the first time', 'This page comes from the OBS Director plugin on the PC. The first time, someone at the PC clicks Allow in OBS.'],
			touch ? null : ['keys', 'Use the keyboard', 'Space starts and ends a clip, L listens, S opens Stage mode, Esc leaves it. Enter sends on Desk.'],
		].filter(Boolean)],
	];
	const want = typeof view.help === 'string' ? view.help : null;
	return openBox(box({ cls: '.help', id: 'help-title', title: 'Help', sub: 'What comes up during a service', closeName: 'Close help', onClose: close,
		body: groups.map(([label, items]) => [h('h3.help-group', label),
			items.map(([id, q, a]) => h('details.help-answer', { open: id === want, id: 'help-' + id }, h('summary', q), h('p.small', a)))]),
		second: { label: 'Show the three steps again', key: 'help-walk', run: () => { view.help = false; view.walk = 0; render(); } } }));
}

/* ---------- stage mode: one thumb, in the dark, without looking twice ---------- */
function stageView() {
	const s = state.status || {};
	const running = state.clipStart !== null;
	const r = sessionEntry();
	const lost = state.link !== 'connected', known = !!state.status;
	const ok = canStartClip();
	/* the screen kept awake while Stage mode is up, whatever Keep the screen on says; Monitor gives it back */
	if (!lost) wake.hold(true);
	const top = lost ? bind(h('span.sg-status.lost'), () => 'No connection to ' + (state.pc || 'the PC') + ' · last seen ' + (s.recActive ? 'recording' : 'stopped'))
		: h('span.sg-status', !known ? 'Waiting for OBS…' : (s.recActive ? (s.recPaused ? 'PAUSED' : 'REC') : 'NOT RECORDING') + ' · ' + (state.pc || 'OBS'));
	const dotInk = lost ? 'var(--amber-ink)' : s.recActive && !s.recPaused ? 'var(--stage-rec)' : 'var(--stage-muted)';
	const clockOn = known && s.recActive && !lost && !state.obsClosed;
	const clips = r ? r.clips : [];
	const newest = clips.slice().sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0))[0];
	const noteC = state.noteFor && r && r.clips.find((c) => c.id === state.noteFor.id);
	/* a clip now would be sound only (nothing at all is said on the key) */
	const soundOnly = () => noVideo() && !clipEmpty();
	const lineText = () => (running && reminder.showing ? 'Still clipping? ' + Math.floor(runningClipMs() / 60000) + ' min so far'
		: running ? (noVideo() ? runningSoundOnly() : nextClipName() + ' started ' + clockAt(r, state.clipStart))
			: cancelUndoable() ? 'Clip cancelled'
				: noteC ? clipLength(keptMs(noteC)) + ' saved · note it later in Recordings'
					: clipEmpty() ? emptyWords()
					: freshSaved() || (soundOnly() ? soundOnlyWords() : clipsText(clips.length).replace('No clips', '0 clips') + ' so far' + (newest ? ' · last one saved ' + clipLength(keptMs(newest)) : '')));
	/* (a clip that would be empty says so on the line above the key, where there is room for the sentence) */
	const why = lost ? 'No connection to ' + (state.pc || 'the PC') : state.obsClosed ? 'OBS is closed' : clipEmpty() ? emptyWords() : 'Waiting for OBS';
	const amber = running ? reminder.showing || noVideo() : !cancelUndoable() && !noteC && (clipEmpty() || (!freshSaved() && soundOnly()));
	const key = h('button.sg-key' + (running ? '.running' : ok ? '' : '.off'), { type: 'button', 'data-key': 'clip', disabled: !ok && !running && !canClipLast(),
		'aria-label': running ? 'End clip' : ok ? 'Start clip, ' + nextClipName() : 'Start clip, ' + why },
	running ? [bind(h('span.sg-len'), () => clipLength(runningClipMs())), h('span.sg-word', icon('stop', 24), 'End clip')]
		: [icon('cut', 44), h('span.sg-word', 'Start clip'), ok ? h('span.sg-why', holdSub()) : clipEmpty() ? null : h('span.sg-why', why)]);
	clipHold(key, 'stage');
	/* under the key: Clip that while idle, Cancel clip while one runs, then Undo for as long as Monitor offers it */
	const second = running ? h('button.sg-second', { type: 'button', 'data-key': 'stage-cancel', onclick: cancelClip }, 'Cancel clip')
		: cancelUndoable() ? h('button.sg-second', { type: 'button', 'data-key': 'stage-undo', onclick: runUndo }, icon('undo', 20), 'Undo cancel')
			: h('button.sg-second', { type: 'button', 'data-key': 'stage-last', onclick: clipLast, disabled: !canClipLast(), 'aria-label': clipLastName() }, icon('replay', 20), 'Clip that · last ' + lastSecWords());
	if (!running && !cancelUndoable()) live.push([second, null, () => { const c = canClipLast(); if (second.disabled === c) { second.disabled = !c; second.setAttribute('aria-label', clipLastName()); } }]);
	return h('main.sg', h('h1.sr', 'Stage mode'),
		h('div.sg-top', h('span.sg-where', { role: 'status' }, h('span.dot', { style: { background: dotInk } }), top),
			h('button.sg-exit', { type: 'button', onclick: () => { view.name = 'monitor'; render(); } }, 'Exit stage mode')),
		h('div.sg-body',
			h('div.sg-info',
				known ? bind(h('div.sg-time' + (clockOn ? '' : '.muted')), () => tc(nowFileTimeMs())) : h('div.sg-time.muted', '–:–:–'),
				/* the level only while listening: an empty meter would look like a silent mix */
				state.listening && !lost ? meterBlock(true) : h('div.sg-hint', 'Level shows while you listen' + (hasKeyboard() ? ' · press L' : '')),
				bind(h('div.sg-line' + (amber ? '.amber' : ''), { role: 'status' }), lineText),
				hasKeyboard() ? h('div.sg-keys-hint', 'Space starts and ends a clip. Esc leaves stage mode.') : null),
			h('div.sg-act', key, second)));
}

/* =============================================================== running *//* =============================================================== running */

function tick() {
	if (structureKey() !== signature) return render();
	/* a field taken away while it had focus says nothing: the keyboard state is looked at again here */
	if (document.body.classList.contains('typing') !== typingNow()) document.body.classList.toggle('typing', typingNow());
	for (const [el, fn, side] of live) {
		if (fn) { const t = typeof fn === 'function' ? fn() : String(fn); if (el.textContent !== t) el.textContent = t; }
		if (side) side();
	}
}
setInterval(tick, 250);

/* The meters' frame loop runs only while a meter is on screen; render() restarts it. */
let framing = false;
function frame() {
	meters.step();
	for (const [c, dim] of meterCanvases) meters.draw(c, dim);
	framing = meterCanvases.length > 0;
	if (framing) requestAnimationFrame(frame);
}
function startFrames() {
	if (!framing && meterCanvases.length) { framing = true; requestAnimationFrame(frame); }
}

document.addEventListener('keydown', (e) => {
	const t = e.target;
	if (t && (/^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName) || t.isContentEditable)) return;
	/* a focused key, link or summary takes Space itself (the Start/End key too: its own click, once); only with the focus on none is Space the clip key */
	const own = t && t.closest && t.closest('button, a[href], summary, [role=button], [role=switch], [role=tab], [role=radio], [tabindex]:not(#main-start)');
	if (e.key === ' ' && settings.spaceForClip && state.link === 'connected' && !e.repeat && !document.querySelector('dialog[open]') && !own) {
		e.preventDefault();
		clipKeyPress('space');
	} else if (e.key === 'Escape' && view.name === 'stage') {
		view.name = 'monitor';
		render();
	} else if (/^[lLsS]$/.test(e.key) && !e.ctrlKey && !e.metaKey && !e.altKey && !e.repeat && state.link === 'connected' && !document.querySelector('dialog[open]')) {
		/* L listens or stops listening; S goes into Stage mode and back */
		e.preventDefault();
		if (e.key.toLowerCase() === 'l') { if (state.listening) audio.stop(); else audio.start(); toast(state.listening ? 'Listening stopped' : 'Listening in this browser'); }
		else { view.name = view.name === 'stage' ? 'monitor' : 'stage'; render(); }
	}
});
/* Browsers let a page play sound only after a click: the first one unlocks listening. It starts
 * after that click has done its own job, so redrawing the screen can't swallow the click. */
for (const ev of ['click', 'keydown']) {
	document.addEventListener(ev, () => {
		if (audio.unlocked) return;
		audio.unlock();
		setTimeout(() => { if (settings.autoListen && state.link === 'connected' && !state.stream) audio.start(); }, 0);
	}, { capture: true });
}
/* Closing the page (or the phone putting it away): a running clip ends and is saved. */
function onLeave() {
	endClipIfRunning(', ended when the page closed');
	audio.endSegment();
	keepRecordings();
}
window.addEventListener('pagehide', onLeave);
window.addEventListener('beforeunload', (e) => {
	/* Clip Studio work that couldn't be written is only in this page: the browser asks before it goes. Someone may stay,
	   so nothing is ended here; going through with it is 'pagehide'. */
	if (Projects.unsaved.size) { e.preventDefault(); e.returnValue = ''; return; }
	onLeave();
});

/**
 * A clip was running when the page last closed without ending it (a crash, a closed tab on a phone
 * that never said so, power): it is saved now, ending where the saved sound of its session ends.
 */
async function recoverClip() {
	const rc = store.get('runningClip', null);
	if (!rc) return;
	store.set('runningClip', null);
	const r = recordings.find((x) => x.file === rc.file);
	if (!r || r.clips.some((c) => c.startMs === rc.startMs)) return;
	let end = r.durationMs || 0;
	try { for (const sg of await idb.forFile(r.file)) end = Math.max(end, sg.startMs + (sg.durMs || 0)); } catch { /* no saved audio */ }
	end = Math.max(rc.startMs + 1000, end);
	const c = { id: newId(), startMs: rc.startMs, endMs: Math.round(end), note: '', createdAt: Date.now(), name: rc.name, number: rc.number, recovered: true };
	r.clips.push(c);
	r.clips.sort((a, b) => a.startMs - b.startMs);
	r.durationMs = Math.max(r.durationMs || 0, Math.round(end));
	state.lastSaved = shortName(c) + ' saved after the page closed, ' + clipLength(end - rc.startMs);
	saveRecordings();
	toast(shortName(c) + ' was running when the page closed. It’s saved in Recordings.');
}
recoverClip();

idb.prune(settings.keepDays);
/* Another tab of this page saved its recordings: take them in, so the tab that saves last doesn't throw away the other's
 * notes, tags, stars and clips. This tab's own live recording stays as it is here (it belongs to the tab with the
 * connection), and while an editor or Clip Studio is open here (they hold the clip as it was) it waits for them to close. */
function adoptOtherTab(value) {
	if (view.edit || document.querySelector('dialog.studio')) { adoptOtherTab.later = value; return; }
	adoptOtherTab.later = null;
	let theirs;
	try { theirs = JSON.parse(value); } catch { return; }
	if (!Array.isArray(theirs)) return;
	for (const r of theirs) r.live = false;
	const mine = session && recordings.find((r) => r.file === session.id);
	if (mine) { const at = theirs.findIndex((r) => r.file === mine.file); if (at >= 0) theirs[at] = mine; else theirs.unshift(mine); }
	/* another tab put OBS's sound into a session: its picture is read again */
	const swapped = (list) => new Map(list.map((r) => [r.file, JSON.stringify((r.obs || []).filter((x) => x.swapped))]));
	const had = swapped(recordings);
	for (const [file, spans] of swapped(theirs)) if (had.has(file) && had.get(file) !== spans) { Wave.forget(file); soundSizes.clear(); }
	recordings = theirs;
	recordingChanges++;
	render();
}
addEventListener('storage', (e) => { if (e.key === 'obsdirector.recordings' && e.newValue != null) adoptOtherTab(e.newValue); });
setInterval(() => { if (adoptOtherTab.later) adoptOtherTab(adoptOtherTab.later); }, 1000);
/* a page left open over midnight: titles, date tiles and "Today" change together, with nothing else happening */
let shownDay = new Date().toDateString();
setInterval(() => { const d = new Date().toDateString(); if (d !== shownDay) { shownDay = d; render(); } }, 30000);
/* Clip Studio: which projects there are and have changes not yet exported, and away with those of clips that no longer
   exist. Drawn again once they are read, for the keys that show only with a project */
Projects.start().then(() => { if (Projects.stored.size || Projects.unsaved.size) render(); });
/* the first time, ask what to call this browser before connecting: OBS shows it on its Allow question */
if (!settings.nameChosen) state.link = 'naming';
/* the kept waveforms first, so nothing is drawn flat and then filled in; never more than a moment's wait */
Promise.race([Wave.restore(), new Promise((res) => setTimeout(res, 2000))]).catch(() => {}).then(() => {
	render.ready = true;
	render();
	if (settings.nameChosen) connect();
	const idle = () => (window.requestIdleCallback || setTimeout)(() => Wave.sweep());
	idle();
	setInterval(idle, 3000);
});
addEventListener('pagehide', () => Wave.save());
