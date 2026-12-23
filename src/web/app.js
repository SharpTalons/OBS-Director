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
 * loudness each: 1% is -40 dB, 25% -20 dB, 50% the mix as OBS sends it, 75% +12 dB, 100% +24 dB.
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

const settings = Object.assign({
	deviceName: defaultName(),
	autoListen: true,
	/** the volume slider, 1-100% on the loudness scale; 50 = as OBS sends it */
	volumePct: null,
	saveAudio: true,
	keepDays: 30,
	chapters: true,
	pcClipLists: true,
	/* clips go to the booth list without a tap on Suggest to the booth (not the controller's: its own go straight on) */
	suggestAuto: false,
	exportFormat: 'Resolve EDL',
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
	/** "Clip that": how far back the one-tap clip reaches, in seconds */
	clipLastSec: 30,
	/** a running clip asks "Still clipping?" after this many minutes, and again each time after (0 = never) */
	remindMin: 10,
	/** the three-step walkthrough (Connect, Listen, Clip) has been shown */
	walkthroughSeen: false,
	/** how the page looks: 'auto' (Liquid Glass on an iPhone, iPad or Mac, Material You elsewhere), 'material' or 'glass' */
	look: 'auto',
	/** Recordings: clips under their OBS recording ('rec') or one list by day ('all'), from its ⋮ menu */
	recView: 'rec',
	/** clips show their tags on Recordings */
	showTags: true,
	/** the name in OBS was chosen (or the default kept) before the first connection; a browser used before keeps its name */
	nameChosen: store.get('settings', null) != null,
}, store.get('settings', {}));
/* three steps, as Settings offers them: 80%, 90% or silent */
settings.duckPct = [80, 90, 100].reduce((best, v) => (Math.abs(v - (Number(settings.duckPct) || 80)) < Math.abs(best - (Number(settings.duckPct) || 80)) ? v : best), 80);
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

/**
 * The look. Material You everywhere, as in the app, except on Apple's own devices, which get Liquid
 * Glass: translucent, blurred panels over soft colour, Apple's type and controls. An iPad says it is a
 * Mac, so both are caught by the same test. Settings, This device, Look can pick either by hand.
 */
const appleDevice = () => /iPhone|iPad|iPod|Macintosh|Mac OS X/.test(navigator.userAgent) || /^(macOS|iOS)$/.test((navigator.userAgentData && navigator.userAgentData.platform) || '');
function applyLook() {
	const glass = settings.look === 'glass' || (settings.look !== 'material' && appleDevice());
	document.documentElement.classList.toggle('glass', glass);
	const theme = document.querySelector('meta[name="theme-color"]');
	if (theme) theme.setAttribute('content', glass ? '#0a0e1c' : '#111318');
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
 * fileStartMs}), for chapters and the editor's clip lists. Entries from before 0.9.0 (no
 * session flag) are one OBS recording each, in that file's times.
 */
let recordings = store.get('recordings', []);
/* a session left open by a closed page has ended */
for (const r of recordings) r.live = false;
function saveRecordings() {
	store.set('recordings', recordings);
	scheduleClipLists();
	render();
}
/** The OBS recordings an entry covers, in its own timeline. */
const obsSpans = (r) => (r.session ? r.obs || [] : [{ file: r.file, fromMs: 0, toMs: Infinity, fileStartMs: 0 }]);
const obsFiles = (r) => [...new Set(obsSpans(r).map((x) => x.file))];
/** An entry's clips as one OBS recording sees them: each clip's part inside it, in that file's times. */
function forObsFile(r, file) {
	const spans = obsSpans(r).filter((x) => x.file === file);
	const clips = [];
	for (const c of r.clips) {
		const parts = [];
		for (const x of spans) {
			const a = Math.max(c.startMs, x.fromMs), b = Math.min(c.endMs, x.toMs);
			if (b > a) parts.push([x.fileStartMs + a - x.fromMs, x.fileStartMs + b - x.fromMs]);
		}
		if (!parts.length) continue;
		/* the cut-outs, in the file's times too */
		const skips = cleanSkips(c).flatMap(([kf, kt]) => spans.map((x) => {
			const a = Math.max(kf, x.fromMs), b = Math.min(kt, x.toMs);
			return b > a ? [x.fileStartMs + a - x.fromMs, x.fileStartMs + b - x.fromMs] : null;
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
/** A time in an entry: the clock time for a session, the file time for an old recording. */
function clockAt(r, ms) {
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
}
function endSession() {
	const r = sessionEntry();
	if (session && session.open && r) r.obs.push(session.open);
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
	if (Date.now() - (trackObs.kept || 0) > 5000) { trackObs.kept = Date.now(); store.set('recordings', recordings); }
	const t = heardMs();
	const heardFile = state.stream && audio.ctx ? audio.fileMsNow() : null;
	const fileMs = heardFile === null ? nowFileTimeMs() : heardFile;
	const o = session.open;
	if (s.recActive && !s.recPaused && s.file) {
		const expected = o ? o.fileStartMs + (t - o.fromMs) : fileMs;
		if (!o || o.file !== s.file || Math.abs(fileMs - expected) > 1000) {
			if (o) r.obs.push(o);
			session.open = { file: s.file, fromMs: Math.round(t), toMs: Math.round(t), fileStartMs: Math.round(fileMs) };
		} else o.toMs = Math.round(t);
	} else if (o) {
		r.obs.push(o);
		session.open = null;
		saveRecordings();
	}
}
/* the open stretch is kept with the entry every few seconds, so a closed page loses at most that */
setInterval(() => {
	const r = sessionEntry();
	if (!r) return;
	const saved = r.obs;
	r.obs = withOpen(r).obs;
	store.set('recordings', recordings);
	r.obs = saved;
}, 5000);
function recordingTitle(r) {
	const d = new Date(r.startedAt);
	const today = new Date();
	const time = pad2(d.getHours()) + ':' + pad2(d.getMinutes());
	const dayMs = 86400000;
	const days = Math.round((new Date(today.toDateString()) - new Date(d.toDateString())) / dayMs);
	if (days === 0) return 'Today, ' + time;
	if (days === 1) return 'Yesterday, ' + time;
	return d.toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'short' }) + ', ' + time;
}
const clipsText = (n) => (n === 0 ? 'No clips' : n === 1 ? '1 clip' : n + ' clips');

/* ---------- export: the same formats as the phone (core/Exporter.kt) ---------- */
const Exporter = {
	FPS: 30,
	formats: [
		{ id: 'Resolve EDL', badge: 'EDL', label: 'DaVinci Resolve', hint: 'Markers spanning each clip', ext: 'edl' },
		{ id: 'CSV', badge: 'CSV', label: 'Spreadsheet', hint: 'Start, end, length and note', ext: 'csv' },
		{ id: 'Text', badge: 'TXT', label: 'Plain list', hint: 'To paste into a message', ext: 'txt' },
	],
	tcf(ms) {
		const s = Math.floor(ms / 1000);
		const f = Math.floor(((ms % 1000) * this.FPS) / 1000);
		return pad2(Math.floor(s / 3600)) + ':' + pad2(Math.floor(s / 60) % 60) + ':' + pad2(s % 60) + ':' + pad2(f);
	},
	edl(r) {
		let out = 'TITLE: ' + r.file.replace(/\.[^.]*$/, '') + '\nFCM: NON-DROP FRAME\n';
		r.clips.forEach((c, i) => {
			const durFrames = Math.max(1, Math.floor(((c.endMs - c.startMs) * this.FPS + 500) / 1000));
			const a = this.tcf(c.startMs);
			const b = this.tcf(c.startMs + Math.floor((durFrames * 1000) / this.FPS));
			const cuts = cleanSkips(c).length;
			const name = (((c.note || '').trim() ? c.note : 'Clip ' + (i + 1)) + (cuts ? ' (' + cuts + (cuts === 1 ? ' part' : ' parts') + ' cut out)' : '')).replace(/\|/g, '/');
			out += '\n' + String(i + 1).padStart(3, '0') + '  001      V     C        ' + a + ' ' + b + ' ' + a + ' ' + b + '  \n';
			out += ' |C:ResolveColorGreen |M:' + name + ' |D:' + durFrames + '\n';
		});
		return out;
	},
	csv(r) {
		let out = 'number,start,end,duration_s,tags,note,cut_out\n';
		r.clips.forEach((c, i) => {
			/* the length kept, and the parts cut out of the middle, which the video leaves out */
			const cuts = cleanSkips(c).map(([a, b]) => this.tcf(a) + '-' + this.tcf(b)).join('; ');
			out += (i + 1) + ',' + this.tcf(c.startMs) + ',' + this.tcf(c.endMs) + ',' + (keptMs(c) / 1000).toFixed(1) + ',"' + (c.tags || []).join(' ').replace(/"/g, '""') + '","' + (c.note || '').replace(/"/g, '""') + '","' + cuts + '"\n';
		});
		return out;
	},
	text(r) {
		return r.clips.map((c) => tc(c.startMs) + ' - ' + tc(c.endMs) + '  (' + len(keptMs(c)) + ')  ' + ((c.note || '').trim() || 'Clip')).join('\n');
	},
	export(r, id) { return id === 'Resolve EDL' ? this.edl(r) : id === 'CSV' ? this.csv(r) : this.text(r); },
	ext(id) { return (this.formats.find((f) => f.id === id) || this.formats[2]).ext; },
};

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
};

let ws = null;
let nextCmd = 1;
const waiting = new Map();
let retry = 0;
let pingTimer = 0;
/** the booth's PIN, typed when the PC asked for it; sent with the next hello (0.28) */
let pendingPin = '';

function connect() {
	state.link = state.link === 'connected' ? 'lost' : state.link === 'lost' ? 'lost' : 'connecting';
	try {
		ws = new WebSocket((location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws');
	} catch (e) {
		return scheduleReconnect();
	}
	ws.binaryType = 'arraybuffer';
	ws.onopen = () => {
		retry = 0;
		send(Object.assign({ type: 'hello', deviceId, device: settings.deviceName.slice(0, 40), proto: 2, client: 'web', page: VERSION }, pendingPin ? { pin: pendingPin } : {}));
	};
	ws.onmessage = (e) => {
		if (typeof e.data === 'string') {
			let msg;
			try { msg = JSON.parse(e.data); } catch { return; }
			onMessage(msg);
		} else {
			onBinary(new Uint8Array(e.data));
		}
	};
	ws.onclose = () => {
		for (const w of waiting.values()) w({ ok: false, error: 'not_connected' });
		waiting.clear();
		clearInterval(pingTimer);
		booth.available = false;
		if (state.link === 'connected') {
			state.link = 'lost';
			state.lostAt = Date.now();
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

function scheduleReconnect() {
	retry++;
	setTimeout(connect, Math.min(10000, 500 * 2 ** Math.min(retry, 5)));
}

function send(obj) {
	if (ws && ws.readyState === WebSocket.OPEN) ws.send(JSON.stringify(obj));
}

/** A command; resolves with the plugin's result. */
function command(cmd, args = {}) {
	return new Promise((resolve) => {
		if (!ws || ws.readyState !== WebSocket.OPEN || state.link !== 'connected') return resolve({ ok: false, error: 'not_connected' });
		const id = nextCmd++;
		waiting.set(id, resolve);
		send({ type: 'cmd', id, cmd, args });
		setTimeout(() => {
			if (waiting.delete(id)) resolve({ ok: false, error: 'timeout' });
		}, 5000);
	});
}
async function act(cmd, args) {
	const r = await command(cmd, args);
	if (!r.ok) { applog.add('W', 'Command ' + cmd + ' failed: ' + r.error); toast(errorWords(r.error)); }
	return r;
}

/** What went wrong, in words, with what to do about it. */
function errorWords(code) {
	switch (code) {
	case 'not_connected': return 'Not connected to ' + (state.pc || 'the OBS PC') + '. Wait for it to reconnect, then try again.';
	case 'timeout': return (state.pc || 'The OBS PC') + " didn't answer in time. Try again in a moment.";
	case 'chapters_unsupported': return 'This OBS recording can\u2019t take chapter markers (they need OBS 30.2 or later and Hybrid MP4).';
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

/** A phone or tablet: talk about taps, not clicks and keys. */
const touchScreen = () => window.matchMedia('(pointer: coarse)').matches && !window.matchMedia('(any-pointer: fine)').matches;

function onMessage(m) {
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
		render();
		/* Deny and no answer let the browser ask again after a short wait */
		if (m.code === 'denied' || m.code === 'approval_timeout' || m.code === 'locked_out' || m.code === 'busy' || m.code === 'obs_closed')
			setTimeout(() => { if (state.link === 'refused') { state.link = 'connecting'; connect(); render(); } }, m.code === 'denied' ? 61000 : 31000);
		break;
	case 'welcome': {
		const wasLost = state.link === 'lost';
		pendingPin = '';
		state.link = 'connected';
		beginSession();
		state.pc = m.pc || 'OBS PC';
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
		sentClipLists.clear();
		scheduleClipLists();
		if (view.name === 'connect') view.name = 'monitor';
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
			raise({ id: 'recstop', severe: true, title: 'Recording stopped on the OBS PC.', body: d.by ? d.by + ' stopped it.' : 'Someone stopped it in OBS.', offerStart: true });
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
	async aacGet(file) {
		const db = await this.open();
		if (!db) return null;
		return new Promise((res) => {
			const req = db.transaction('aac').objectStore('aac').get(file);
			req.onsuccess = () => res(req.result || null);
			req.onerror = () => res(null);
		});
	},
	async aacPut(rec) {
		const db = await this.open();
		if (!db) return false;
		return new Promise((res) => {
			const tx = db.transaction('aac', 'readwrite');
			tx.objectStore('aac').put(rec);
			tx.oncomplete = () => res(true);
			tx.onerror = tx.onabort = () => res(false);
		});
	},
	async aacDelete(file) {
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
			if (c.value.at < cutoff && !neededByClip(c.value)) c.delete();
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
	dropouts: [],
	peak: [-Infinity, -Infinity],
	clippedAt: -Infinity,
	recorder: null,
	segment: null,

	ensure() {
		if (this.ctx) return this.ctx;
		const C = window.AudioContext || window.webkitAudioContext;
		if (!C) return null;
		this.ctx = new C({ latencyHint: 'interactive' });
		this.gain = this.ctx.createGain();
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
	},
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
		rec.onstop = keep;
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

/** Decoded saved audio for [fromMs, toMs] of a recording: {sampleRate, pieces:[{atMs, buffer, offsetS, durS}]} */
async function savedAudio(file, fromMs, toMs) {
	const ctx = audio.ensure();
	if (!ctx) return null;
	/* the piece being written holds part of it: finish it now (the next starts with the next sound) */
	const seg = audio.segment;
	if (seg && seg.file === file && toMs > seg.startMs) {
		const stopped = new Promise((res) => seg.rec.addEventListener('stop', () => setTimeout(res, 50), { once: true }));
		audio.endSegment();
		await Promise.race([stopped, new Promise((res) => setTimeout(res, 1500))]);
	}
	const segs = (await idb.forFile(file)).filter((s) => s.startMs < toMs && s.startMs + (s.durMs || 30000) > fromMs);
	const pieces = [];
	for (const s of segs) {
		try {
			const buffer = await ctx.decodeAudioData(await s.blob.arrayBuffer());
			const a = Math.max(fromMs, s.startMs), b = Math.min(toMs, s.startMs + buffer.duration * 1000);
			if (b > a) pieces.push({ atMs: a, buffer, offsetS: (a - s.startMs) / 1000, durS: (b - a) / 1000 });
		} catch { /* a piece that can't be decoded is skipped */ }
	}
	return pieces.length ? { sampleRate: pieces[0].buffer.sampleRate, pieces } : null;
}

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
	/** [skips]: parts cut out of the middle, jumped over */
	async play(key, file, fromMs, toMs, atMs = fromMs, skips = []) {
		this.stop();
		audio.unlock();
		const got = await savedAudio(file, fromMs, toMs);
		if (!got) return toast('No audio saved in this browser for that part. Listen in this browser to keep it.');
		this.got = got;
		this.key = key;
		this.fromMs = fromMs;
		this.toMs = toMs;
		this.parts = keptParts(fromMs, toMs, skips);
		this.startAt(Math.max(fromMs, Math.min(toMs, atMs)));
		audio.duck(true);
		/* the bars and times update in place (see tick); this only notices the end */
		this.timer = setInterval(() => { if (!this.paused && (!audio.ctx || audio.ctx.currentTime >= this.endAt)) this.stop(); }, 250);
		render();
	},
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
			for (const p of this.got.pieces) {
				const x = Math.max(from, p.atMs), y = Math.min(b, p.atMs + p.durS * 1000);
				if (y <= x) continue;
				const src = ctx.createBufferSource();
				src.buffer = p.buffer;
				src.connect(audio.gain);
				src.start(when + (x - from) / 1000, p.offsetS + (x - p.atMs) / 1000, (y - x) / 1000);
				this.sources.push(src);
			}
			this.timeline.push([when, from, b]);
			when += (b - from) / 1000;
		}
		this.startedAt = t0;
		this.base = ms;
		this.endAt = when;
	},
	stopSources() {
		for (const s of this.sources) { try { s.stop(); } catch { /* done */ } }
		this.sources = [];
	},
	/** An OBS recording's AAC file saved in this browser. Too long to decode at once, so it streams from an <audio>. */
	async playAac(file) {
		this.stop();
		audio.unlock();
		const rec = await idb.aacGet(file);
		if (!rec) return toast('That AAC file isn’t saved in this browser.');
		const url = URL.createObjectURL(rec.blob);
		const el = new Audio(url);
		this.el = el; this.url = url;
		this.key = 'aac:' + file;
		this.fromMs = 0; this.toMs = 1;
		el.addEventListener('loadedmetadata', () => { this.toMs = el.duration * 1000 || 1; render(); });
		el.addEventListener('ended', () => this.stop());
		try { await el.play(); } catch { this.stop(); return toast('This browser couldn’t play the AAC file.'); }
		audio.duck(true);
		render();
	},
	posMs() {
		if (!this.key) return 0;
		if (this.paused) return this.pausedAt;
		if (this.el) return this.el.currentTime * 1000;
		if (!audio.ctx) return 0;
		/* where the sound is now, the cut-outs jumped */
		const now = audio.ctx.currentTime;
		for (const [at, from, to] of this.timeline || []) if (now < at + (to - from) / 1000) return Math.max(from, from + (now - at) * 1000);
		return this.timeline && this.timeline.length ? this.toMs : Math.min(this.toMs, this.base + Math.max(0, now - this.startedAt) * 1000);
	},
	/** Moves to [ms] of what is playing, playing on (or staying paused) from there. */
	seek(ms) {
		if (!this.key) return;
		ms = Math.max(this.fromMs, Math.min(this.toMs, ms));
		if (this.paused) this.pausedAt = ms;
		else if (this.el) this.el.currentTime = ms / 1000;
		else if (this.got) this.startAt(ms);
		render();
	},
	pause() {
		if (!this.key || this.paused) return;
		this.pausedAt = this.posMs();
		this.paused = true;
		if (this.el) this.el.pause(); else this.stopSources();
		audio.duck(false);
		render();
	},
	resume() {
		if (!this.key || !this.paused) return;
		this.paused = false;
		if (this.el) { this.el.currentTime = this.pausedAt / 1000; this.el.play().catch(() => {}); } else this.startAt(this.pausedAt);
		audio.duck(true);
		render();
	},
	toggle() { if (this.paused) this.resume(); else this.pause(); },
	stop() {
		if (this.el) { try { this.el.pause(); } catch { /* fine */ } URL.revokeObjectURL(this.url); this.el = null; this.url = null; }
		this.stopSources();
		this.got = null;
		this.parts = null;
		this.timeline = null;
		clearInterval(this.timer);
		const was = this.key, paused = this.paused;
		this.paused = false;
		if (was) { this.key = null; if (!paused) audio.duck(false); render(); }
	},
};

/** The clip's sound, as it is now, as a .wav. null (with a word) when it isn't saved in this browser. */
async function clipWav(r, c) {
	const got = await clipSound(r, c);
	if (!got) { toast('No audio saved in this browser for this clip.'); return null; }
	const { rate, L, R } = got, n = L.length;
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
	const num = r.clips.findIndex((x) => x.id === c.id) + 1;
	return { name: entryName(r) + ' clip ' + num + '.wav', blob: new Blob([data], { type: 'audio/wav' }) };
}

/**
 * Share: the share sheet where the browser has one for files (a secure address, https or localhost,
 * on most phones), otherwise the file is downloaded and can be shared from there. Uses the clip as
 * it is now, edits included.
 */
async function shareClipAudio(r, c) {
	const w = await clipWav(r, c);
	if (!w) return;
	const file = new File([w.blob], w.name, { type: 'audio/wav' });
	if (navigator.canShare && navigator.canShare({ files: [file] })) {
		try { await navigator.share({ files: [file], title: clipName(c, r) }); return; } catch (e) {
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
		return 'Peak ' + Math.round(Math.max(this.db[0], this.db[1])) + ' dB';
	},
};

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

function startClip() {
	const s = state.status;
	if (!canClip() || state.clipStart !== null) return;
	if (state.noteFor) skipNote(); /* the clip before still waiting for its note: its end marker goes in now */
	state.clipStart = Math.max(0, heardMs());
	state.clipName = nextClip();
	/* noted, so the clip is saved even if the page is closed or the browser stops before it ends */
	store.set('runningClip', { file: session.id, startMs: Math.round(state.clipStart), name: state.clipName.name, number: state.clipName.number });
	state.lastSaved = '';
	/* a chapter only goes in while OBS records */
	if (settings.chapters && s && s.recActive) command('chapter.add', { name: 'Clip ' + state.clipName.number });
	render();
}
function runningClipMs() { return state.clipStart === null ? 0 : heardMs() - state.clipStart; }
let endMarker = null, endMarkerTimer = 0; // a clip's end marker waits for its note (a minute at most)
function endClip(why = '', auto = false) {
	const start = state.clipStart;
	const r = sessionEntry();
	if (start === null || !r) return;
	const end = Math.max(start + 1000, heardMs());
	const n = state.clipName || nextClip();
	state.clipStart = null;
	state.clipName = null;
	store.set('runningClip', null);
	const s = state.status || {};
	const c = { id: newId(), startMs: Math.round(start), endMs: Math.round(end), note: '', createdAt: Date.now(), name: n.name, number: n.number, pc: state.pc || '' };
	r.clips.push(c);
	r.clips.sort((a, b) => a.startMs - b.startMs);
	state.lastSaved = shortName(c) + ' saved, ' + clipLength(c.endMs - c.startMs) + why;
	endMarker = settings.chapters && s.recActive ? n.number : null;
	clearTimeout(endMarkerTimer);
	if (!auto) {
		state.noteFor = { file: r.file, id: c.id, at: Date.now() };
		/* the note field goes after a minute; the line then says where the note can still be added */
		endMarkerTimer = setTimeout(() => { if (state.noteFor && state.noteFor.id === c.id) { skipNote(); state.lastSaved = shortName(c) + ' saved · add a note later in Recordings'; render(); } }, 60000);
	} else writeEndMarker('');
	saveRecordings();
}
/** The clip's end marker in the OBS recording ("Clip 2 – Choir intro"), if OBS is still recording. */
function writeEndMarker(note) {
	const n = endMarker;
	endMarker = null;
	clearTimeout(endMarkerTimer);
	if (n === null || !(state.status && state.status.recActive)) return;
	command('chapter.add', { name: (note ? 'Clip ' + n + ' – ' + note : 'Clip ' + n + ' end').slice(0, 120) });
}
function saveNote(c, text) {
	c.note = text.trim();
	state.noteFor = null;
	writeEndMarker(c.note);
	state.lastSaved = shortName(c) + ' saved';
	saveRecordings();
}
function skipNote() { state.noteFor = null; writeEndMarker(''); }
function endClipIfRunning(why) { if (state.clipStart !== null) endClip(why, true); }
function toggleClip() { if (state.clipStart === null) startClip(); else endClip(); }
/** "Clip that": the last half minute (or as set) saved at once as a finished clip, for a moment already gone by. */
function clipLast() {
	if (!canClip() || state.clipStart !== null) return;
	const now = heardMs();
	if (now < 2000) return;
	if (state.noteFor) skipNote();
	state.clipStart = Math.max(0, now - settings.clipLastSec * 1000);
	state.clipName = nextClip();
	endClip(' · the last ' + clipLength(now - state.clipStart));
	render();
}
const canClipLast = () => canClip() && state.clipStart === null && heardMs() >= 2000;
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
	/* the cancel is news for a moment, not a standing line */
	setTimeout(() => { if (state.lastSaved === 'Clip cancelled. Nothing saved.') { state.lastSaved = ''; render(); } }, 10000);
	offerUndo('Clip cancelled', () => {
		if (state.clipStart !== null) return;
		store.set('runningClip', kept.running); state.clipStart = kept.start; state.clipName = kept.name; state.lastSaved = null;
	});
	render();
}

/* =============================================================== OBS recordings, and their sound as AAC */

/** The OBS recordings this browser was connected for, newest first: [{file, startedAt, durationMs, live}] */
function obsRecordings() {
	const found = new Map();
	const add = (o) => {
		const had = found.get(o.file);
		found.set(o.file, had ? Object.assign(had, { startedAt: Math.min(had.startedAt, o.startedAt), durationMs: Math.max(had.durationMs, o.durationMs) }) : o);
	};
	for (const r of recordings.map(withOpen)) {
		if (!r.session) { add({ file: r.file, startedAt: r.startedAt, durationMs: r.durationMs || 0 }); continue; }
		for (const x of r.obs) add({ file: x.file, startedAt: r.startedAt + x.fromMs - x.fileStartMs, durationMs: x.fileStartMs + x.toMs - x.fromMs });
	}
	const s = state.status || {};
	const connected = state.link === 'connected';
	if (connected && s.recActive && s.file) add({ file: s.file, startedAt: Date.now() - s.fileTimeMs, durationMs: s.fileTimeMs });
	const hidden = new Set(settings.hiddenObs || []);
	return [...found.values()].map((o) => Object.assign(o, { live: connected && !!s.recActive && o.file === s.file }))
		.filter((o) => o.live || !hidden.has(o.file)).sort((a, b) => b.startedAt - a.startedAt);
}
/**
 * The whole OBS recording as a strip, each clip marked where it falls, so what's covered (and
 * what isn't) shows at a glance; a tap on a mark opens that clip. Times along the bottom.
 */
function obsTimeline(o, clips) {
	const total = Math.max(1, o.durationMs, ...clips.map((c) => c.endMs));
	const pct = (ms) => Math.max(0, Math.min(100, (ms / total) * 100));
	const ownerOf = (c) => recordings.find((r) => r.clips.some((x) => x.id === c.id));
	const marks = clips.map((c) => {
		const r = ownerOf(c);
		const name = r ? clipName(r.clips.find((x) => x.id === c.id), r) : 'Clip';
		return h('button.tl-mark', {
			type: 'button', style: { left: pct(c.startMs) + '%', width: 'max(6px, ' + (pct(c.endMs) - pct(c.startMs)) + '%)' },
			'aria-label': name + ', at ' + clipLength(c.startMs) + ' into the recording, ' + clipLength(c.endMs - c.startMs) + ' long',
			title: name + ' · ' + clipLength(c.startMs),
			onclick: () => { if (!r) return; view.sheet = { clip: clipKey(r, c) }; view.sheetMode = 'clip'; render(); },
		});
	});
	const covered = clips.reduce((sum, c) => sum + (c.endMs - c.startMs), 0);
	return h('div.obs-timeline',
		h('div.row', h('h3.grow.tl-title', 'Clips in this recording'), h('span.small', clipsText(clips.length) + ' · ' + clipLength(covered) + ' clipped')),
		h('div.tl-strip', { role: 'group', 'aria-label': 'Where the clips fall in the recording' }, marks),
		h('div.tl-scale', { 'aria-hidden': 'true' }, h('span', '0:00'), h('span', clipLength(total / 2)), h('span', clipLength(total))));
}

/** The clips (or their parts) inside one OBS recording, from every session that overlaps it, in its times. */
function obsClips(file) {
	return { file, clips: recordings.map(withOpen).flatMap((r) => forObsFile(r, file).clips).sort((a, b) => a.startMs - b.startMs) };
}

let aacSizes = {};
idb.aacSizes().then((x) => { aacSizes = x; render(); });
const aacCopies = {};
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
async function autoSaveAac(file) {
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
	if (on) { syncFailed.delete(file); if (!live && aacSizes[file] === undefined) saveAac(file); }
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
		if (!(await idb.aacPut({ file, blob, at: Date.now() }))) throw new Error('storage');
		aacSizes[file] = blob.size;
		delete state.aacJobs[file];
		if (settings.syncWant && file in settings.syncWant) { delete settings.syncWant[file]; saveSettings(); } // done: the mark isn't needed
		toast(fileBase(file) + '.m4a saved in this browser');
	} catch (e) {
		const cancelled = !state.aacJobs[file];
		delete state.aacJobs[file];
		if (!cancelled) syncFailed.add(file);
		if (!cancelled) toast(String(e && e.message) === 'storage' ? 'This browser has no room for the AAC file.' : 'Copying the AAC file from the PC stopped. Try again.');
	}
	delete aacCopies[file];
	render();
}

/* the clip lists, saved next to the recording on the PC as .edl and .csv */
const sentClipLists = new Map();
let clipListTimer = 0;
function scheduleClipLists() {
	clearTimeout(clipListTimer);
	clipListTimer = setTimeout(writeClipLists, 1500);
}
const NOT_CONTROLLER_CLIP_LIST = 'Only the device that controls OBS can send the clip list.';
/** Each OBS recording with the clips of every entry that overlaps it, in its own times. */
function clipListsByFile() {
	const all = recordings.map(withOpen);
	const files = [...new Set(all.filter((r) => r.clips.length).flatMap(obsFiles))];
	const out = [];
	for (const file of files) {
		const parts = all.map((r) => [r, forObsFile(r, file)]).filter(([, m]) => m.clips.length);
		if (!parts.length) continue;
		const merged = { file, clips: parts.flatMap(([, m]) => m.clips).sort((a, b) => a.startMs - b.startMs) };
		out.push({ file, parts, merged, sig: JSON.stringify(merged.clips.map((c) => [c.startMs, c.endMs, c.note, c.tags || [], cleanSkips(c)])) });
	}
	return out;
}
async function writeClipList(one) {
	/* with a booth list on the PC: this browser's clips go onto it, and the lists saved beside the
	 * recording are the official list, with the clips accepted from other devices */
	let v = one.merged;
	const official = await boothSync(one.file, one.merged.clips);
	if (official) { v = officialView(one.file, official); booth.written.set(one.file, JSON.stringify(v.clips)); }
	const res = await command('clips.write', { file: one.file, edl: Exporter.edl(v), csv: Exporter.csv(v) });
	if (!res.ok) booth.written.delete(one.file);
	if (res.ok) {
		let changed = false;
		for (const [e] of one.parts) { const r = recordings.find((x) => x.file === e.file); if (r && r.savedOnPc !== state.pc) { r.savedOnPc = state.pc; changed = true; } }
		if (changed) { store.set('recordings', recordings); render(); }
	}
	return res;
}
/* only the PC's chosen controller sends, and only when Settings say Automatically, so
 * browsers and phones don't overwrite each other's lists */
async function writeClipLists() {
	suggestChanged();
	if (!settings.pcClipLists || !state.canSendClipList || state.link !== 'connected') return;
	for (const one of clipListsByFile()) {
		if (sentClipLists.get(one.file) === one.sig) continue;
		sentClipLists.set(one.file, one.sig);
		const res = await writeClipList(one);
		if (res.ok) markSent(one.file, one.merged.clips.map((c) => c.id));
		if (!res.ok && (res.error === 'not_connected' || res.error === 'timeout')) sentClipLists.delete(one.file);
	}
}
/** Send to PC on the OBS recording sheet: saves this recording's clip list beside it now. */
async function sendClipListNow(file) {
	if (state.link !== 'connected') return toast('Connect to the PC first.');
	if (!state.canSendClipList) return toast(NOT_CONTROLLER_CLIP_LIST);
	const one = clipListsByFile().find((x) => x.file === file);
	if (!one) return toast('This recording has no clips to send.');
	const res = await writeClipList(one);
	if (res.ok) { sentClipLists.set(file, one.sig); markSent(file, one.merged.clips.map((c) => c.id)); toast('Clip list saved beside the recording on ' + state.pc + '.'); }
	else if (res.error === 'not_controller' || res.error === 'no_controller') toast(NOT_CONTROLLER_CLIP_LIST);
	else if (res.error === 'unknown_recording') toast("The PC doesn't know this recording, so it can't save the clip list beside it.");
	else toast("Couldn't send the clip list. Try again.");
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
};
function boothWelcome(m) {
	booth.available = m.cutter === true;
	booth.approval = m.videoApproval !== false;
	booth.sent.clear(); booth.written.clear(); booth.asked.clear();
	if (!booth.available) return;
	command('video.list', {}).then((res) => {
		if (!res.ok || !res.data) return;
		if (Array.isArray(res.data.jobs)) booth.jobs = res.data.jobs;
		if (Array.isArray(res.data.requests)) booth.requests = res.data.requests;
		if (typeof res.data.approval === 'boolean') booth.approval = res.data.approval;
		render();
	});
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
		autoDownloadReady();
	} else if (name === 'video.settings') {
		if (typeof d.approval === 'boolean') booth.approval = d.approval;
	} else if (name === 'video.ready') {
		booth.jobs = booth.jobs.filter((j) => j.id !== d.id).concat([d]);
		autoDownloadReady();
		/* the one who asked hears of it, and the controller who looks after the videos */
		if (d.by === settings.deviceName || state.canSendClipList) {
			const what = 'Video ready: ' + (d.title || 'Clip ' + d.n);
			toast(what + ' · on ' + (state.pc || 'the PC'));
			notify(what, 'Saved on ' + (state.pc || 'the PC') + ' in Videos › OBS Director.');
		}
	} else return false;
	render();
	return true;
}
function putBoothList(d) {
	if (!d || !d.file || !Array.isArray(d.clips)) return;
	booth.lists[d.file] = d.clips.filter((c) => c && c.id).map((c) => Object.assign({ state: 'official', skips: [], tags: [] }, c)).sort((a, b) => a.from - b.from);
}
/** A recording's booth list from the PC, once per connection (the OBS recording and clip sheets ask). */
function boothLoad(file) {
	if (!booth.available || !file || booth.asked.has(file)) return;
	booth.asked.add(file);
	command('list.get', { file }).then((res) => { if (res.ok && res.data) { putBoothList(res.data); render(); } });
}
const boothName = (b) => (b ? 'Clip ' + b.n + ((b.title || '').trim() ? ' – ' + b.title.trim() : '') : 'a clip');
const boothKept = (b) => b.to - b.from - (b.skips || []).reduce((s, k) => s + k[1] - k[0], 0);
/** a clip (in file times) as the PC takes it */
const boothClipJson = (c) => ({ id: c.id, from: Math.round(c.startMs), to: Math.round(c.endMs), skips: cleanSkips(c).map(([a, b]) => [Math.round(a), Math.round(b)]), title: (c.note || '').trim(), tags: c.tags || [] });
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
	case 'timeout': case 'not_connected': return 'No answer from the PC. Try again.';
	default: return 'Something went wrong. Try again.';
	}
}
/** Runs a list or video command; [then] gets its answer. A word on failure. */
async function boothCall(cmd, args, done, then) {
	const res = await command(cmd, args);
	if (!res.ok) { toast(boothWords(res.error)); return null; }
	if (then) then(res.data || {});
	if (done) toast(done);
	render();
	return res.data || {};
}

/**
 * The controller's own clips of [file] go onto its booth list, all of them (the PC takes off the
 * ones it no longer has). Answers the official list, or null when the PC can't keep one.
 */
async function boothSync(file, clips) {
	if (!booth.available) return null;
	const res = await command('list.sync', { file, clips: clips.map(boothClipJson) });
	if (!res.ok || !res.data) return null;
	putBoothList(res.data);
	return booth.lists[file] || null;
}
/** The official list as the editor's .edl and .csv take it. */
const officialView = (file, list) => ({ file, clips: list.filter((b) => b.state === 'official').map((b) => ({ id: b.id, startMs: b.from, endMs: b.to, note: b.title || '', tags: b.tags || [], skips: b.skips || [] })) });
/**
 * The controller saves the official list beside the recording again whenever it changes, also when
 * it accepts or joins others' clips (without syncing, which would change it once more).
 */
async function writeOfficial(file) {
	if (!booth.available || !state.canSendClipList || !settings.pcClipLists || state.link !== 'connected') return;
	const list = booth.lists[file];
	if (!list) return;
	const v = officialView(file, list);
	const sig = JSON.stringify(v.clips);
	if (!v.clips.length || booth.written.get(file) === sig) return;
	booth.written.set(file, sig);
	const res = await command('clips.write', { file, edl: Exporter.edl(v), csv: Exporter.csv(v) });
	if (!res.ok) booth.written.delete(file);
}
/** Offers this browser's clip to the booth (Suggest to the booth). From the controller it goes straight on. */
async function boothSuggest(file, c, fileClip) {
	if (!booth.available) return toast('Connect to a PC with OBS Director 0.18 or later to suggest clips.');
	if (await sendSuggest(file, fileClip)) {
		c.suggested = true;
		saveRecordings();
		toast(state.canSendClipList ? 'On the booth list.' : 'Suggested to the booth. The controller decides.');
	}
}
async function sendSuggest(file, fileClip) {
	const res = await command('list.suggest', { file, clip: boothClipJson(fileClip) });
	if (!res.ok) { toast(res.error === 'not_connected' || res.error === 'timeout' ? 'Connect to the PC to suggest it.' : boothWords(res.error)); return false; }
	putBoothList(res.data);
	booth.sent.set(file + ':' + fileClip.id, boothSig(fileClip));
	return true;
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
			if (res.error === 'not_connected' || res.error === 'timeout') return;
			booth.sent.set(key, sig); // refused (too short, say): not again until it changes
			if (res.ok) {
				putBoothList(res.data);
				if (!own.suggested) { const real = recordings.find((x) => x.file === r.file); const rc = real && real.clips.find((x) => x.id === own.id); if (rc) { rc.suggested = true; store.set('recordings', recordings); } }
				render();
			}
		}
	}
}
/** controller: official (accept), dismissed (no), hidden (put aside) */
const boothSet = (file, id, st, done) => boothCall('list.set', { file, id, state: st }, done, putBoothList);
/** controller: one clip from the first's start to the last's end */
const boothJoin = (file, ids) => boothCall('list.join', { file, ids }, 'Joined into one clip.', putBoothList);
/**
 * Asks the PC to extract the video of a clip on the booth list ([clipId]), or of this browser's own
 * clip ([personal], in file times) that isn't on it: now, or after the service.
 */
function requestVideo(file, clipId, now, personal) {
	const args = { file, clipId, when: now ? 'now' : 'after' };
	if (personal) args.clip = boothClipJson(personal);
	boothCall('video.request', args, null, (d) => toast(d.state === 'waiting_approval' ? 'Asked. The video is made once the controller says yes.'
		: now ? 'The PC is extracting the video.' : 'The PC makes the video after the service.'));
}
/** Now or after the service: the question before a video. */
/** The quality toggle, the same in Extract and Download: 720p, 1080p or the original as extracted. */
function qualityToggle(lenMs, shownWhen) {
	return { id: 'quality', label: 'Quality', options: [['720', '720p'], ['1080', '1080p'], ['full', 'Original']], initial: '720', shownWhen,
		hint: (q) => 'About ' + mb(lenMs / 1000 * (q === '720' ? 190000 : q === '1080' ? 500000 : 1000000)) + '. '
			+ (q === '720' ? 'Good for WhatsApp, Status and Reels.' : q === '1080' ? 'Sharp, for YouTube and Facebook.' : 'As the PC extracted it, full camera quality. For editing.') };
}
/**
 * Extract video using clip, in one sheet of toggles: when (now or after the service), then, for
 * the controller, whether it downloads here by itself once it's ready, and at what quality.
 * [later] = { file, clipId, name, lenMs }.
 */
function askWhen(title, go, later) {
	const controller = state.canSendClipList, lenMs = (later && later.lenMs) || 0;
	const busy = state.status && state.status.recActive;
	const toggles = [{ id: 'when', label: 'When', options: [['now', 'Now'], ['after', 'After the service']], initial: busy ? 'after' : 'now',
		hint: (w) => (w === 'now' ? (lenMs ? 'Ready in about ' + Math.max(1, Math.round(lenMs / 60000)) + ' min. ' : '') + 'The PC works harder' + (busy ? ' while OBS records.' : '.') : 'Starts when OBS stops recording and streaming.') }];
	if (controller && later) toggles.push({ id: 'send', label: 'Send to this device', options: [['later', 'Later'], ['ready', 'When it’s ready']], initial: 'later',
		hint: (w) => (w === 'later' ? 'It stays on the PC. A Download button shows on the clip once it’s ready.' : 'It downloads here by itself. Keep this page open.') },
	qualityToggle(lenMs, (p) => p.send === 'ready'));
	view.ask = { title, plain: true, toggles, icon: 'pc', label: controller ? 'Extract video using clip' : 'Ask for it',
		body: (controller ? '' : 'The controller approves it. ') + 'Cut from the OBS recording on the PC, full camera quality' + (lenMs ? ', ' + clipLength(lenMs) : '') + '.',
		run: (p) => {
			go(p.when === 'now');
			if (p.send === 'ready' && later) { autoDownloads.push({ ...later, quality: p.quality, since: Date.now() }); toast('It downloads here as soon as the PC has it.'); }
		} };
	render();
}
const autoDownloads = [];
/** a video asked for "when it's ready" is done: download it once */
function autoDownloadReady() {
	for (let i = autoDownloads.length - 1; i >= 0; i--) {
		const a = autoDownloads[i];
		const j = booth.jobs.find((x) => x.file === a.file && x.clipId === a.clipId && x.state === 'done' && (x.created || 0) >= a.since - 60000);
		if (!j) continue;
		autoDownloads.splice(i, 1);
		downloadVideo(j, a.quality || '720', a.name);
	}
}
/** the height of a video the PC made, as people say it: 1080p, 720p… */
const qualityName = (job, q) => (q === '720' || q === true ? '720p' : q === '1080' ? '1080p' : (job && job.height ? job.height + 'p' : 'original'));
const decideVideo = (rid, yes) => boothCall('video.decide', { rid, approve: yes }, yes ? 'Approved. The PC makes the video.' : 'Declined.');
const setVideoApproval = (on) => boothCall('video.settings', { approval: on }, on ? 'Videos others ask for wait for you.' : 'Anyone connected can ask for videos now.',
	(d) => { if (typeof d.approval === 'boolean') booth.approval = d.approval; });
/**
 * Where the original video stands, in words: ready on the PC (with Download, for the controller),
 * extracting, waiting, or why it didn't work. Nothing before it is asked for, so Download never
 * shows before there is a video.
 */
function videoReadyLine(j, controller, name, lenMs) {
	if (!j || j.state === 'cancelled') return null;
	const line = (kind, ic, title, sub, action) => h('div.ready-line.' + kind, { role: 'status' }, icon(ic, 20),
		h('span.grow', h('b', title), h('small', sub)), action || null);
	if (j.state === 'done') return line('good', 'check', 'Video ready on the PC', controller ? 'Download it to this device when you want it' : 'The controller can download it',
		controller ? h('button.btn.primary.small-btn', { type: 'button', onclick: () => askDownload(j, name, lenMs) }, icon('down', 16), 'Download') : null);
	if (j.state === 'failed' || j.state === 'missing') return line('bad', 'alert', 'The video didn’t work',
		j.state === 'missing' ? 'The PC can’t find this recording. Check it’s in OBS’s recordings folder, then try again.' : j.error || 'Something went wrong on the PC. Try again.');
	if (j.state === 'cutting' || j.state === 'checking') return line('busy', 'pc', 'Extracting ' + Math.floor((j.progress || 0) * 100) + '%', 'On the PC. You can close this; it carries on.');
	if (j.state === 'waiting_approval') return line('wait', 'clock', 'Waiting for the controller', 'The video is extracted once they say yes.');
	return line('wait', 'clock', j.when === 'after' ? 'Extracted after the service' : 'Waiting on the PC', j.when === 'after' ? 'Once OBS stops recording and streaming.' : 'Next in the PC’s list.');
}
/** Download: 720p, 1080p or the original, with the same quality toggle as Extract */
function askDownload(j, name, lenMs) {
	view.ask = { title: 'Download ' + name, plain: true, toggles: [qualityToggle(lenMs)], icon: 'down', label: 'Download',
		body: 'A 720p or 1080p copy is made by the PC first, then comes over the Wi-Fi. Original is the video as the PC extracted it.',
		run: (p) => downloadVideo(j, p.quality, name) };
	render();
}
/** the newest video of each clip of [file] */
function latestVideos(file) {
	const out = {};
	for (const j of booth.jobs) if (j.file === file && j.state !== 'cancelled' && (!out[j.clipId] || j.created > out[j.clipId].created)) out[j.clipId] = j;
	return out;
}
/** Overlaps among the clips still on the list; a duplicate shares 80% or more of the shorter one. */
function boothOverlaps(clips) {
	const live = clips.filter((c) => c.state === 'official' || c.state === 'suggested');
	const out = {};
	for (let i = 0; i < live.length; i++) for (let j = i + 1; j < live.length; j++) {
		const a = live[i], b = live[j], ms = Math.min(a.to, b.to) - Math.max(a.from, b.from);
		if (ms <= 0) continue;
		const duplicate = ms >= 0.8 * Math.min(a.to - a.from, b.to - b.from);
		(out[a.id] = out[a.id] || []).push({ other: b, ms, duplicate });
		(out[b.id] = out[b.id] || []).push({ other: a, ms, duplicate });
	}
	return out;
}
/** A video's state in a few words, and its colour. */
function videoWords(j, clipSig) {
	if (!j) return null;
	if (j.state === 'done' && clipSig && j.sig && j.sig !== clipSig) return ['Changed since the video', 'warn'];
	if (j.state === 'done') return ['Video ready', 'good'];
	if (j.state === 'cutting') return ['Cutting ' + Math.floor((j.progress || 0) * 100) + '%', 'note'];
	if (j.state === 'checking') return ['Checking the video', 'note'];
	if (j.state === 'failed') return ["Video didn't work", 'warn'];
	if (j.state === 'missing') return ['Recording not found on the PC', 'warn'];
	if (j.state === 'paused') return ['Video paused', ''];
	return [j.when === 'after' ? 'Video after the service' : 'Video waiting', ''];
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
			h('div.small', spanText(q.clip.from, q.clip.to) + ' · ' + hms(boothKept(q.clip)) + ' · ' + (q.when === 'after' ? 'after the service' : 'now') + ' · ' + fileBase(q.file)),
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
		if (c.state === 'official' && videoAskable(v)) {
			const again = v && v.state === 'done' && v.sig !== c.sig;
			const label = !controller ? 'Ask for the video' : again || (v && v.state === 'done') ? 'Extract again' : 'Extract video';
			actions.push(h('button.btn.small-btn' + (controller && (!v || again) ? '.primary' : '.tonal'), { type: 'button',
				onclick: () => askWhen((controller ? 'Extract video using clip · ' : 'Ask for the video · ') + boothName(c), (now) => requestVideo(file, c.id, now), { file, clipId: c.id, name: boothName(c), lenMs: boothKept(c) }) }, icon('cut', 16), label));
		}
		if (controller && c.state === 'official' && !mine) actions.push(h('button.btn.text.small-btn', { type: 'button', onclick: () => boothSet(file, c.id, 'hidden', boothName(c) + ' put aside.') }, 'Put aside'));
		return h('div.booth-clip',
			h('div', h('strong', 'Clip ' + c.n), (c.title || '').trim() ? ' – ' + c.title.trim() : ''),
			h('div.small', (mine ? 'You' : c.by || 'Someone') + ' · ' + spanText(c.from, c.to) + ' · ' + hms(boothKept(c)) + ((c.skips || []).length ? ' · ' + c.skips.length + ' cut out' : '')),
			badges.length ? h('div.booth-badges', { 'aria-live': 'polite' }, badges.map(badge)) : null,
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
 * On Clip info: where this clip stands with the booth (Put on the list or Suggest to the booth,
 * accepted as Clip 4…). Only for clips inside an OBS recording, on a PC with 0.18 on.
 */
function clipBoothRow(r, c) {
	if (!booth.available) return null;
	const full = withOpen(r);
	const file = obsFiles(full).find((f) => forObsFile(full, f).clips.some((x) => x.id === c.id));
	if (!file) return null;
	boothLoad(file);
	const fileClip = forObsFile(full, file).clips.find((x) => x.id === c.id);
	const controller = state.canSendClipList;
	const onList = (booth.lists[file] || []).find((b) => b.id === c.id);
	const v = latestVideos(file)[c.id];
	const canAsk = !onList && !(c.suggested && !controller);
	const status = !onList ? (controller ? 'Not on the booth list yet' : c.suggested ? 'Suggested. Waiting for the PC to hear of it.' : 'Only in this browser')
		: onList.state === 'official' ? 'On the booth list as Clip ' + onList.n
			: onList.state === 'suggested' ? 'Suggested to the booth as Clip ' + onList.n
				: onList.state === 'dismissed' ? 'The controller didn’t take it for the booth'
					: onList.joinedInto ? 'Joined into another clip on the booth list' : 'Put aside on the booth list';
	/* the video was made from the clip's own times: the list is only the booth's record for the editors */
	const made = v && v.state === 'done';
	const sub = canAsk && made ? (controller ? 'Not needed for the video. Adds it to the list the editors get.' : 'Not needed for the video. Asks the controller to add it.')
		: canAsk ? status : onList && onList.state === 'official' && onList.edited ? 'You changed it after the controller accepted it: the booth has your new times.'
		: onList && onList.state === 'suggested' ? 'The controller decides' : null;
	/* one plain row on Clip info, as the phone's: where it stands, and the step to take as a real button */
	const official = onList && onList.state === 'official';
	return h('div.ci-row' + (official ? '.ok' : ''), h('span.ci-row-ic', { 'aria-hidden': 'true' }, icon('list', 22)),
		h('span.grow', h('b', status), sub && sub !== status ? h('small', sub) : null),
		canAsk ? h('button.cp-btn.tonal', { type: 'button', 'aria-label': controller ? 'Put on the booth list' : 'Suggest to the booth', onclick: () => boothSuggest(file, c, fileClip) }, controller ? 'Put on the list' : 'Suggest')
			: official ? h('span.ci-ok', { role: 'img', 'aria-label': 'On the list' }, icon('check', 22)) : null);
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
	chatNote({ kind: 'alert', from: a.title, text: a.body, severe: !!a.severe, deskText: a.desk || null, offerStart: !!a.offerStart });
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
			raise({ id: 'drops', title: 'Stream dropping frames.', body: dropped + " dropped in the last minute. Usually the venue's upload, not OBS.", desk: 'Stream is dropping frames' });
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
	/** The editor's playhead was dragged past a labelled mark of the ruler: the shortest tick there is. */
	mark() { if (settings.haptics > 0 && navigator.vibrate) navigator.vibrate(6); },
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
function toast(text) {
	const el = $('#toast');
	if (!el) return;
	el.textContent = text;
	el.hidden = false;
	toast.at = Date.now();
	clearTimeout(toastTimer);
	toastTimer = setTimeout(() => { el.hidden = true; }, 3500);
}

/* =============================================================== views */

const view = { name: 'monitor', recording: null, open: null, mode: 'actions', streamTab: 'Stream', exporting: false, deskOpen: false };
let live = []; // [element, () => text] updated in place, so typing is never interrupted
let meterCanvases = [];
let signature = '';

const bind = (el, fn) => { live.push([el, fn]); el.textContent = fn(); return el; };
const tint = (name) => ({ bg: `var(--${name}-tint)`, ink: `var(--${name}-ink)` });

function structureKey() {
	const s = state.status || {};
	return [state.link, state.obsClosed, view.name, view.recording, view.open, view.mode, view.streamTab, view.exporting, !!view.help, view.walk, !!view.tagSheet, !!view.bulkTag, view.ask ? view.ask.title : '', JSON.stringify(view.sheet), view.sheetMode, !!view.sharing, view.edit ? view.edit.key + view.edit.ask + !!view.edit.sharing : '', !!view.fullPlayer, !!undoing, s.recActive, s.recPaused, s.streamActive,
		state.clipStart !== null, reminder.showing, state.listening, state.video, state.desk.length, state.desk.map((m) => m.state).join(''), state.deskUnread, state.deskAlert, state.alerts.map((a) => a.id).join(), !!state.lastSaved, state.canControl, state.canSendClipList,
		player.key, player.paused, recordings.length, !!state.status, !!stopping.at, state.lastStop ? state.lastStop.lengthMs : 0, touchScreen()].join('|');
}

/** Rebuild the screen. Whatever is being typed (text, cursor, focus) carries over. */
function render() {
	if (view.resumeListen && !view.edit && view.name === 'monitor' && state.link === 'connected') {
		view.resumeListen = false;
		audio.start();
		toast('Listening back on');
	}
	/* lets the stylesheet hide the header on a phone off Monitor while all is well */
	document.body.dataset.view = view.name;
	document.body.dataset.link = state.link;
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
	root.replaceChildren();
	document.body.classList.toggle('staged', view.name === 'stage' && state.link === 'connected');
	if (state.link !== 'connected' && state.link !== 'lost') root.append(connectView());
	else if (view.name === 'stage') root.append(stageView());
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
	startFrames();
	tick();
}
/** Open a dialog built by render(). The control that had focus before the rebuild gets it back, so
 * pressing a key in the editor twice in a row works and a screen reader isn't read the dialog again. */
function openModal(dlg) {
	if (!dlg || !dlg.isConnected || dlg.open) return;
	dlg.showModal();
	let el = null;
	if (render.focusKey) el = Array.from(dlg.querySelectorAll('button, input, select, textarea, [tabindex]')).find((x) => controlKey(x) === render.focusKey);
	else if (render.keepLabel) el = Array.from(dlg.querySelectorAll('input, textarea')).find((x) => x.getAttribute('aria-label') === render.keepLabel);
	for (const [cls, top] of render.dialogScroll || []) { const x = dlg.querySelector('.' + cls.trim().split(/\s+/).join('.')); if (x) x.scrollTop = top; }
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
	const colour = { connected: 'var(--ok)', pending: 'var(--amber-ink)', lost: 'var(--amber-ink)', connecting: 'var(--muted)', refused: 'var(--rec)' }[state.link];
	dot.style.background = colour;
	line.textContent = {
		connected: 'Connected to ' + state.pc,
		pending: (state.pc || location.hostname) + ' · waiting for Allow',
		lost: (state.pc || 'OBS PC') + ' · reconnecting',
		connecting: 'Connecting to ' + location.hostname + '…',
		refused: 'Not connected',
	}[state.link];
	$('#browser-name').textContent = 'This browser: ' + settings.deviceName;
	/* the mark's dot is red only while OBS is recording and we can see it; grey otherwise, never a false REC */
	document.body.dataset.rec = state.link === 'connected' && state.status && state.status.recActive && !state.status.recPaused ? 'on' : 'off';
	const stageBtn = $('#stage-open');
	stageBtn.hidden = state.link !== 'connected' || view.name === 'stage';
	stageBtn.onclick = () => { view.name = 'stage'; render(); };
	/* Help on every page, in the same place, not only on Monitor */
	const helpBtn = $('#help-open');
	helpBtn.hidden = state.link === 'refused' || view.name === 'stage';
	helpBtn.onclick = () => { view.help = true; render(); };
}

/**
 * The banners above every screen. They sit in a polite live region, so a banner that's already
 * showing is kept as it is: only a new one is announced, once.
 */
const bannerNodes = new Map();
/* Alerts don't sit on top of the screens: they notify, and show up in the Desk chat. */
function renderBanners() {
	$('#banners').replaceChildren();
}

/* ---------- waiting for Allow ---------- */
function connectView() {
	const host = location.host;
	const step = (n, colour, ...text) => h('li', h('span.step-n', { style: { background: colour.bg, color: colour.ink } }, n), h('span', ...text));
	let headline, sub, steps;
	if (state.link === 'pending') {
		headline = 'Waiting for Allow in OBS';
		sub = state.pendingMessage || 'OBS is asking whether this browser may connect.';
		steps = [
			step(icon('check', 16), tint('ok'), 'You opened ', h('b', 'http://' + host), ', the address in OBS under ', h('b', 'Tools, OBS Director'), '.'),
			step('2', tint('amber'), 'At the PC, press ', h('b', 'Allow'), ' on ', h('i', 'Allow "' + settings.deviceName + '" to connect?'), " Check the taskbar if you don't see it."),
			step('3', { bg: 'var(--control)', ink: 'var(--muted)' }, 'This page opens Monitor by itself. Next time this browser connects straight away.'),
		];
	} else if (state.link === 'naming') {
		headline = 'Connecting to OBS';
		sub = 'OBS Director at ' + host;
		steps = [];
	} else if (state.link === 'refused') {
		headline = 'Not connected';
		sub = state.error || 'OBS refused the connection.';
		if (state.errorCode === 'pin_needed' || state.errorCode === 'pin_wrong') {
			/* the booth's PIN, the first time; then someone at OBS still presses Allow */
			headline = 'Booth PIN';
			const field = h('input.pin-field', { type: 'password', inputmode: 'numeric', autocomplete: 'off', maxlength: 4, pattern: '[0-9]{4}', 'aria-label': 'Booth PIN, 4 digits', placeholder: '····' });
			const go = h('button.btn.primary', { type: 'submit', disabled: true }, 'Connect');
			field.addEventListener('input', () => { field.value = field.value.replace(/[^0-9]/g, '').slice(0, 4); go.disabled = field.value.length !== 4; });
			const form = h('form.pin-form', { onsubmit: (e) => { e.preventDefault(); if (field.value.length !== 4) return; pendingPin = field.value; state.link = 'connecting'; state.error = ''; connect(); render(); } }, field, go);
			setTimeout(() => field.focus(), 0);
			steps = [h('li.pin-step', form), step(icon('info', 16), tint('blue'), 'Ask the person at the PC for the PIN. Once this browser is allowed, it isn\u2019t asked again.')];
		} else steps = [step(icon('alert', 16), tint('rec'), state.errorCode === 'denied' ? 'This page asks again in a minute, or reload it after someone at the PC is ready to press Allow.' : 'This page tries again by itself in a moment.')];
	} else {
		headline = 'Connecting to OBS';
		sub = 'Looking for the OBS Director plugin at ' + host + '.';
		steps = [step(icon('info', 16), tint('blue'), 'OBS needs to be open on that PC with the OBS Director plugin. If this takes long, check the address under Tools, OBS Director in OBS.')];
	}
	if (state.link === 'naming') return h('main.center', h('section.connect', { 'aria-labelledby': 'connect-title' },
		h('div.connect-head', h('span.tint-tile.connect-icon', icon('pc', 30)), h('h1.title#connect-title', headline), h('div.sub', sub))), nameSheet());
	return h('main.center', h('section.connect', { 'aria-labelledby': 'connect-title' },
		/* the PC above the words, as the app draws it, so a long title wraps without the icon floating */
		h('div.connect-head', h('span.tint-tile.connect-icon', icon('pc', 30)),
			h('h1.title#connect-title', headline), h('div.sub', sub)),
		h('ol.steps', steps),
		h('div.foot-note', 'Works in Chrome, Edge and Firefox on any computer on the same network, including the OBS PC itself. Nothing to install. Everything the phone app does works here too.'),
		h('label.row', { style: { gap: '10px' } }, h('span.small', 'Name in OBS'),
			h('input', { type: 'text', value: settings.deviceName, maxlength: 40, 'aria-label': 'Name in OBS', style: { maxWidth: '280px' },
				onchange: (e) => { settings.deviceName = e.target.value.trim() || defaultName(); saveSettings(); } }))));
}

/**
 * Asked once, before the first connection: what OBS and everyone at the desk call this browser.
 * The box starts with the default; type a name, tap a suggestion, or keep the default.
 */
function nameSheet() {
	const dlg = h('dialog.sheet.name-sheet', { 'aria-labelledby': 'name-title' });
	const def = defaultName();
	const field = h('input', { type: 'text', value: view.nameDraft != null ? view.nameDraft : settings.deviceName, maxlength: 40, 'aria-label': 'Name in OBS', autocomplete: 'off' });
	const go = (name) => {
		const n = String(name || '').trim().slice(0, 40);
		if (!n) { field.focus(); return; }
		settings.deviceName = n;
		settings.nameChosen = true;
		saveSettings();
		view.nameDraft = null;
		dlg.close();
		state.link = 'connecting';
		connect();
		render();
	};
	const btn = h('button.btn.primary.wide', { type: 'button', onclick: () => go(field.value) });
	const label = () => { const n = field.value.trim(); btn.textContent = n ? 'Connect as \u201c' + n.slice(0, 40) + '\u201d' : 'Type a name'; btn.disabled = !n; };
	field.addEventListener('input', () => { view.nameDraft = field.value; label(); });
	field.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); go(field.value); } });
	label();
	dlg.append(h('div.sheet-body',
		h('span.tint-tile.name-icon', icon('browser', 28)),
		h('h2.card-title#name-title', 'Name this browser'),
		h('div.small', 'This is how OBS and everyone at the desk will see this browser: on the Allow question at the PC, in the Desk chat and next to the clips it marks.'),
		h('label.name-field', h('span.name-label', 'Name in OBS'), field),
		h('div.pill-row', ['Camera 1', 'Camera 2', 'Sound desk', 'Livestream'].map((t) =>
			h('button.pill-filter', { type: 'button', onclick: () => { field.value = t; view.nameDraft = t; label(); field.focus(); } }, t))),
		btn,
		h('button.btn.text.wide', { type: 'button', onclick: () => go(def) }, 'Keep the default name'),
		h('div.small.muted', 'You can change it any time in Settings, Connection.')));
	/* it has to be answered: Escape and a click outside don't close it */
	dlg.addEventListener('cancel', (e) => e.preventDefault());
	setTimeout(() => { if (!dlg.open) openModal(dlg); field.focus(); field.select(); }, 0);
	return dlg;
}

/* ---------- the app: navigation and pages ---------- */
function appView() {
	/* the navigation is chrome: plain grey icons, the current page in the text colour; colour stays for status */
	/* four places, as in the app; Stream and PC opens from the strip of figures on Monitor */
	const nav = [['monitor', 'Monitor', 'head'], ['recordings', 'Recordings', 'library'], ['desk', 'Desk', 'chat'], ['settings', 'Settings', 'tune']];
	const current = view.name === 'recording' ? 'recordings' : view.name === 'stream' ? 'monitor' : view.name;
	const page = { monitor: monitorPage, stream: streamPage, recordings: recordingsPage, recording: recordingsPage, settings: settingsPage }[view.name] || monitorPage;
	if (view.name === 'desk') { state.deskUnread = 0; state.deskAlert = 0; setTimeout(reportSeen, 0); }
	return h('div.app',
		h('nav.nav', { 'aria-label': 'Main' },
			nav.map(([id, label, sw]) => h('button', { type: 'button', 'aria-label': label, 'aria-current': current === id ? 'page' : 'false', onclick: () => { view.name = id; view.open = null; render(); } },
				h('span.nav-icon', icon(sw, 22)), h('span.nav-label', label),
				id === 'desk' && state.deskUnread ? h('span.count' + (state.deskAlert === 2 ? '.severe' : state.deskAlert === 1 ? '.alert' : ''),
					{ 'aria-label': state.deskUnread + ' unread' + (state.deskAlert === 2 ? ', including a severe alert' : state.deskAlert === 1 ? ', including an alert' : '') },
					state.deskUnread > 99 ? '99+' : state.deskUnread) : null)),
			h('div.nav-foot', 'Plugin ' + (state.plugin || '–') + ' · page ' + VERSION)),
		bottomDock(),
		view.name === 'desk' ? h('main.main.chat-main#main-start', { tabindex: '-1' }, deskWithPlayer()) : h('main.main#main-start', { tabindex: '-1' }, h('div.page' + (view.name === 'monitor' ? '.monitor-page' : ''), page())),
		overlays());
}

/** What is playing now (a clip or an AAC file), if anything: the player shows on every page while it does. */
const nowPlaying = () => (player.key && player.key.includes(':') ? player.key : null);

/** Undo (on Recordings) and the player, floating at the bottom of every page but Desk. */
function bottomDock() {
	const onRecordings = view.name === 'recordings' || view.name === 'recording';
	const key = view.name === 'desk' ? null : nowPlaying();
	const undo = (onRecordings || view.name === 'settings' || view.name === 'monitor') && undoing ? h('div.undo-snack', { role: 'status' }, h('span.grow', undoing.text),
		h('button', { type: 'button', onclick: () => { const u = undoing; clearTimeout(undoTimer); undoing = null; u.undo(); render(); } }, 'Undo')) : null;
	if (!onRecordings) view.selected = null;
	const n = view.selected ? view.selected.size : 0;
	const select = view.selected && !undo ? h('div.select-bar', { role: 'toolbar', 'aria-label': 'Selected clips' },
		/* the count can't be squeezed into "1 select…": the number always shows, the word only where it fits */
		h('span.grow.sel-count', n ? [h('b', String(n)), h('span.sel-word', ' selected')] : 'Choose clips'),
		/* every clip the search and filter show, in one press */
		(view.shownClips || []).some((k) => !view.selected.has(k))
			? h('button', { type: 'button', onclick: () => { for (const k of view.shownClips) view.selected.add(k); render(); } }, 'All')
			: null,
		h('button', { type: 'button', disabled: !n, onclick: starSelected }, icon('star', 18), 'Star'),
		h('button', { type: 'button', disabled: !n, onclick: () => { view.bulkTag = true; render(); } }, icon('tag', 18), 'Tag'),
		/* Done is the title's Select toggle, once */
		h('button.danger-text', { type: 'button', disabled: !n, onclick: deleteSelected }, icon('trash', 18), 'Delete')) : null;
	document.body.classList.toggle('docked', !!(undo || key || select));
	return undo || key || select ? h('div.rec-dock', undo, select, key && !select ? miniPlayer(key) : null) : null;
}

/** On Desk the player sits above the message box, so it never covers what you type. */
function deskWithPlayer() {
	const parts = deskPage();
	const key = nowPlaying();
	if (key) parts.splice(parts.length - 1, 0, h('div.desk-player', miniPlayer(key)));
	return parts;
}

/**
 * The OBS recording, small: its state, time and name (or the name OBS will give the next one),
 * and a big Stop button that acts only when held, so a stray click can't touch the take. No Pause:
 * if OBS was paused at the PC, Resume shows.
 */
function obsRow() {
	const known = !!state.status;
	const s = state.status || {};
	const off = state.link !== 'connected';
	const isStopping = !!stopping.at && s.recActive && !off;
	const secs = (ms) => (ms < 60000 ? Math.round(ms / 1000) + ' s' : Math.round(ms / 60000) + ' min');
	/* Without a live link the row can't know what OBS is doing, so it says what it last saw and when,
	 * instead of a REC that looks live. Before the first status it promises nothing. */
	let pill, line;
	if (state.obsClosed && !off) {
		pill = h('span.pill.off', 'OBS closed');
		line = h('div.small.obs-file', 'Nothing is recorded until OBS opens');
	} else if (!known) {
		pill = h('span.pill.off', 'Waiting');
		line = h('div.small.obs-file', 'Waiting for OBS to say whether it is recording');
	} else if (off) {
		pill = h('span.pill.paused', h('span.dot'), 'Offline');
		line = [bind(h('div.small.obs-file.stale'), () => (s.recActive ? 'Last seen recording' : 'Last seen stopped') + ' · no connection to ' + (state.pc || 'the PC') + ' for ' + secs(Date.now() - (state.lostAt || Date.now()))),
			h('button.line-action.help-link', { type: 'button', onclick: () => { view.help = 'offline'; render(); } }, 'What to do')];
	} else if (isStopping) {
		pill = h('span.pill.paused', h('span.dot'), 'Stopping…');
		line = h('div.small.obs-file', 'Asking OBS to stop and save ' + (s.file ? fileBase(s.file) : 'the recording') + '…');
	} else if (s.recActive) {
		pill = s.recPaused ? h('span.pill.paused', h('span.dot'), 'PAUSED') : h('span.pill.rec', h('span.dot'), 'REC');
		/* the file's short name; and the clock time it began, the same clock the clips are named by */
		line = [h('div.small.obs-file', { title: s.file || '' }, 'Started ' + clockText(Date.now() - nowFileTimeMs()) + (s.file ? ' · ' + fileBase(s.file) : '')),
			h('div.small.obs-hint', state.canControl ? 'Hold Stop for ' + holdWords() + ' to end it' : 'Another device controls the recording')];
	} else {
		pill = h('span.pill.off', 'STOPPED');
		const last = state.lastStop;
		line = last && last.lengthMs
			? h('div.small.obs-file.receipt', 'Stopped at ' + tc(last.lengthMs) + (last.file ? ' · saved as ' + fileBase(last.file) : ' · saved on the PC'))
			: h('div.small.obs-file', 'OBS recording · next: ' + (s.nextName || '–'));
	}
	const recordingNow = known && !off && !isStopping && s.recActive && !s.recPaused;
	/* recording is the normal state: a calm card with a red edge and the red REC pill; the full red fill is kept for Stopping */
	return h('section.section.obs-row' + (off && known ? '.stale' : '') + (recordingNow ? '.recording' : '') + (isStopping ? '.alarm' : ''), { 'aria-label': 'OBS recording' },
		h('div.grow',
			h('div.obs-top', pill, known ? bind(h('span.obs-time' + (s.recActive && !off ? '' : '.idle')), () => tc(nowFileTimeMs())) : h('span.obs-time.idle', '–:–:–')),
			line),
		!state.canControl ? h('span.obs-lock', { role: 'img', 'aria-label': 'Another device controls the recording' }, icon('lock', 22))
		: s.recActive
			? [/* no Pause; paused at the PC, Resume is the only way on from here */
				s.recPaused
					? h('button.round.obs-btn', { type: 'button', 'aria-label': 'Resume recording', disabled: off, onclick: () => act('record.resume') }, icon('play', 20))
					: null,
				holdIconButton('stop', 'Hold to stop recording', settings.holdMs, stopRecording, 'var(--rec)', off || isStopping, true)]
			: h('button.round.obs-btn.start', { type: 'button', 'aria-label': 'Start recording', disabled: off || !known, onclick: () => act('record.start') }, icon('rec', 20)));
}

/** "1 second", "1.5 seconds": how long the hold buttons want. */
function holdWords() {
	const t = settings.holdMs / 1000;
	return (Number.isInteger(t) ? t : t.toFixed(1)) + (t === 1 ? ' second' : ' seconds');
}

/** A round button that acts only when held for [ms]: it fills with [fill] as you hold. */
function holdIconButton(ic, label, ms, done, fill, disabled, big) {
	const btn = h('button.round.obs-btn.hold' + (big ? '.big' : ''), { type: 'button', 'aria-label': label, disabled: !!disabled }, icon(ic, big ? 30 : 20));
	let timer = 0, started = 0, raf = 0;
	const reset = () => { clearTimeout(timer); cancelAnimationFrame(raf); btn.style.background = ''; };
	/* let go early: say why nothing happened, instead of looking broken */
	const early = () => {
		if (started && performance.now() - started < ms - 30) toast(label.replace(/^Hold to /, 'Hold for ' + holdWords() + ' to ').replace(/ recording$/, ' the recording') + '.');
		started = 0;
	};
	btn.addEventListener('pointerup', early);
	btn.addEventListener('keyup', early);
	const go = (e) => {
		if (e.type === 'keydown' && e.key !== 'Enter' && e.key !== ' ') return;
		if (e.repeat || btn.disabled) return;
		e.preventDefault();
		if (e.pointerId !== undefined) { try { btn.setPointerCapture(e.pointerId); } catch { /* fine */ } }
		started = performance.now();
		const step = () => { const p = Math.min(1, (performance.now() - started) / ms); btn.style.background = `conic-gradient(${fill} ${p * 360}deg, var(--surface-2) 0)`; raf = requestAnimationFrame(step); };
		step();
		timer = setTimeout(() => { reset(); started = 0; feedback.tap(); done(); }, ms);
	};
	btn.addEventListener('pointerdown', go);
	btn.addEventListener('keydown', go);
	for (const ev of ['pointerup', 'pointercancel', 'lostpointercapture', 'keyup', 'blur']) btn.addEventListener(ev, reset);
	btn.addEventListener('contextmenu', (e) => e.preventDefault());
	btn.setAttribute('aria-description', 'Press and hold for ' + (ms / 1000) + ' seconds');
	return btn;
}

/** Clips: the Clip button, one line under it, and the latest clips with Play. */
function clippingBlock() {
	const running = state.clipStart !== null;
	const r = sessionEntry();
	const clipBtn = running
		? h('button.clip.running', { type: 'button', 'data-key': 'clip', onclick: toggleClip },
			h('span.clip-left', h('span.big.with-icon', icon('cut', 20), 'End clip'), h('span.hint', 'clip length')),
			bind(h('span.len'), () => clipLength(runningClipMs())))
		: h('button.clip', { type: 'button', 'data-key': 'clip', onclick: toggleClip, disabled: !canClip(), 'aria-label': canClip() ? 'Start clip, ' + nextClipName() : 'Start clip, ' + clipBlockedWhy().toLowerCase() },
			h('span.big', 'Start clip'),
			h('span.hint', canClip() ? nextClipName() + (settings.spaceForClip && !touchScreen() ? ' · or press Space' : '') : clipBlockedWhy()));
	if (running) live.push([clipBtn, null, () => clipBtn.setAttribute('aria-label', 'End clip, ' + clipLength(runningClipMs()) + ' long')]);
	const all = recordings.flatMap((x) => x.clips.map((c) => [x, c])).sort((a, b) => (b[1].createdAt || b[0].startedAt) - (a[1].createdAt || a[0].startedAt)).slice(0, 2);
	const playingKey = player.key;
	/* for a moment already gone by: the last half minute, saved at once */
	const back = running ? null : h('button.btn.tonal.clip-last', { type: 'button', 'data-key': 'clip-last', onclick: clipLast, disabled: !canClipLast(),
		'aria-label': 'Clip that: save the last ' + settings.clipLastSec + ' seconds now' }, icon('replay', 18), 'Clip that · last ' + clipLength(settings.clipLastSec * 1000));
	return [clipBtn, back, statusLine(r, running),
		all.length ? h('div.latest',
			h('div.row', h('h2.grow.latest-title', 'Latest clips'), h('button.line-action', { type: 'button', onclick: () => { view.name = 'recordings'; render(); } }, 'See all')),
			all.map(([x, c]) => {
				const key = clipKey(x, c), playing = playingKey === key;
				return h('div.latest-row' + (playing ? '.playing' : ''),
					h('button.clip-play', { type: 'button', 'aria-label': (playing ? 'Stop ' : 'Play ') + clipName(c, x), onclick: () => (playing ? player.stop() : player.play(key, x.file, c.startMs, c.endMs, c.startMs, c.skips)) }, icon(playing ? 'stop' : 'play', 20)),
					h('div.grow', h('div.latest-name', clipName(c, x)),
						h('div.small', playing && settings.duckPct ? 'Playing · the live mix is lowered ' + settings.duckPct + '%' : clipLength(keptMs(c)) + ' · ' + clockAt(x, c.startMs))));
			})) : null];
}

/**
 * One line under the Clip button/**
 * One line under the Clip button, always the same height: what just happened and the one thing
 * to do about it (cancel, add a note). Nothing appears or disappears around it, so the
 * buttons below never move.
 */
function statusLine(r, running) {
	const link = (label, onclick) => h('button.line-action', { type: 'button', onclick }, label);
	if (running && reminder.showing)
		/* a clip left running: says so plainly, and lets it carry on; End clip is the button just above */
		return h('div.status-line.remind', { role: 'alert' }, h('span.grow', bind(h('span'), () => 'Still clipping? ' + clipLength(runningClipMs()) + ' so far')), link('Keep going', keepClipping));
	if (running)
		/* Cancel on the left, away from End clip's thumb side; Undo follows it */
		return h('div.status-line', link('Cancel', cancelClip), h('span.grow', bind(h('span'), () => nextClipName() + ' started at ' + clockAt(r, state.clipStart))));
	if (state.noteFor) {
		const { file, id } = state.noteFor;
		const rec = recordings.find((x) => x.file === file), c = rec && rec.clips.find((x) => x.id === id);
		if (c) {
			const input = h('input', { type: 'text', maxlength: 140, placeholder: 'Note for this clip (optional, for a minute)', 'aria-label': 'Note for this clip, optional. The field closes after a minute' });
			const save = () => { saveNote(c, input.value); render(); };
			input.addEventListener('keydown', (e) => { if (e.key === 'Enter') save(); if (e.key === 'Escape') { skipNote(); render(); } });
			/* a thin line under it runs down to when the field goes, so it never vanishes unannounced */
			const line = h('div.status-line.note-timing', h('div.grow', input), h('button.btn.tonal.note-btn', { type: 'button', onclick: save }, 'Save'), link('Skip', () => { skipNote(); render(); }));
			line.style.setProperty('--note-left', Math.max(0, 60000 - (Date.now() - (state.noteFor.at || Date.now()))) + 'ms');
			return line;
		}
		state.noteFor = null;
	}
	const text = freshSaved() || (state.obsClosed ? 'OBS is closed. Clipping comes back when OBS opens.' : 'Starts at your click. Trim it later to take in more.');
	/* "See all" lives once, on the Latest clips heading just below */
	return h('div.status-line', h('span.grow', { role: 'status' }, text));
}

/** A button that only acts when held, so a stray click can't end the take. */
function holdButton(text, ms, done, kind = 'danger') {
	const fill = h('span.fill');
	const btn = h('button.btn.hold.' + kind, { type: 'button' }, fill, h('span', text));
	let timer = 0, started = 0, raf = 0;
	const reset = () => { clearTimeout(timer); cancelAnimationFrame(raf); fill.style.transform = 'scaleX(0)'; };
	const go = (e) => {
		if (e.type === 'keydown' && e.key !== 'Enter' && e.key !== ' ') return;
		if (e.repeat) return;
		e.preventDefault();
		if (e.pointerId !== undefined) { try { btn.setPointerCapture(e.pointerId); } catch { /* fine */ } }
		started = performance.now();
		const step = () => { fill.style.transform = 'scaleX(' + Math.min(1, (performance.now() - started) / ms) + ')'; raf = requestAnimationFrame(step); };
		step();
		timer = setTimeout(() => { reset(); done(); }, ms);
	};
	btn.addEventListener('pointerdown', go);
	btn.addEventListener('keydown', go);
	for (const ev of ['pointerup', 'pointercancel', 'lostpointercapture', 'keyup', 'blur']) btn.addEventListener(ev, reset);
	btn.addEventListener('contextmenu', (e) => e.preventDefault()); /* a long press is the point, not a menu */
	btn.setAttribute('aria-description', 'Press and hold for ' + (ms / 1000) + ' seconds');
	return btn;
}

function meterBlock(dim) {
	const canvas = h('canvas', { role: 'img', 'aria-label': 'Mix level' });
	meterCanvases.push([canvas, dim]);
	live.push([canvas, null, () => canvas.setAttribute('aria-label', 'Mix level, ' + meters.label())]);
	/* a tick every 5 dB and a number every 10 dB, like the scale beside OBS's own meter */
	return h('div.meter', canvas, !dim && h('div.scale', { 'aria-hidden': 'true' }, ['−60', '−50', '−40', '−30', '−20', '−10', '0'].map((t) => h('span', t))));
}

/** Listen, under the recording card: the switch and the level, in sight while you clip. */
function listenRow() {
	const sw = h('button.switch', { type: 'button', role: 'switch', 'aria-checked': String(state.listening), 'aria-label': 'Listen in this browser', disabled: state.obsClosed && state.link === 'connected',
		onclick: () => (state.listening ? audio.stop() : audio.start()) });
	return h('section.section.listen-row', { 'aria-label': 'Listening' },
		h('div.row', h('span.tint-tile', icon('head', 18)),
			h('div.grow', h('h2.card-title', 'Listen in this browser'),
				bind(h('div.small'), () => (state.link !== 'connected' ? 'Paused until the connection is back'
					: state.obsClosed ? 'Comes back when OBS opens'
					: state.listening ? meters.label() : 'Off · switch on to hear the mix and see its level'))),
			sw),
		state.listening ? meterBlock(false) : null,
		state.listening ? volumeControls() : null,
		/* no sound while listening: the answer is one tap away */
		state.listening && state.link === 'connected' ? (() => { const b = h('button.line-action.help-link', { type: 'button', hidden: true, onclick: () => { view.help = 'sound'; render(); } }, 'Why is there no sound?');
			live.push([b, null, () => { b.hidden = audio.receiving(); }]); return b; })() : null);
}

/** Volume and the link to the PC, inside the Listen row while it's on: it only matters while you hear the mix. */
function volumeControls() {
	const pct = settings.volumePct;
	const vol = h('input', { type: 'range', min: 1, max: 100, step: 1, value: pct, 'aria-label': 'Volume', 'aria-valuetext': Loudness.describe(pct) });
	if (pct > Loudness.AS_SENT) vol.classList.add('boost');
	const volLabel = h('span.small.vol-value' + (pct > Loudness.AS_SENT ? '.boost' : ''), Loudness.label(pct));
	/* always there, so dragging changes the words, not the layout */
	const hint = h('div.small.vol-hint' + (pct > Loudness.AS_SENT ? '.boost' : ''), Loudness.describe(pct));
	let lastVol = pct;
	vol.addEventListener('input', () => {
		let p = Number(vol.value);
		if (Math.abs(p - Loudness.AS_SENT) <= 1) { p = Loudness.AS_SENT; vol.value = p; }
		if (p !== lastVol && (p === Loudness.AS_SENT || (lastVol - Loudness.AS_SENT) * (p - Loudness.AS_SENT) < 0)) feedback.detent();
		lastVol = p;
		audio.setVolume(p);
		volLabel.textContent = Loudness.label(p);
		vol.setAttribute('aria-valuetext', Loudness.describe(p));
		vol.classList.toggle('boost', p > Loudness.AS_SENT);
		hint.classList.toggle('boost', p > Loudness.AS_SENT);
		volLabel.classList.toggle('boost', p > Loudness.AS_SENT);
		hint.textContent = Loudness.describe(p);
	});
	vol.addEventListener('change', saveSettings);
	/* a double click puts it back to the mix as OBS sends it */
	vol.addEventListener('dblclick', () => { audio.setVolume(Loudness.AS_SENT); saveSettings(); feedback.tap(); render(); });
	vol.setAttribute('aria-description', touchScreen() ? 'Use As set in OBS to go back to the mix as OBS sends it' : 'Double-click for as set in OBS');
	/* the reset, on screen: a double click is invisible, and a phone can't do one on a slider */
	const resetVol = h('button.line-action.vol-reset', { type: 'button', disabled: pct === Loudness.AS_SENT,
		onclick: () => { audio.setVolume(Loudness.AS_SENT); saveSettings(); feedback.detent(); render(); } }, 'As set in OBS');
	/* at the mix as sent, the scale already says so: the reset and the words keep their room but aren't drawn */
	const atSent = (p) => { resetVol.disabled = p === Loudness.AS_SENT; resetVol.classList.toggle('quiet', p === Loudness.AS_SENT); hint.classList.toggle('quiet', p === Loudness.AS_SENT); };
	atSent(pct);
	vol.addEventListener('input', () => atSent(Number(vol.value)));
	const scale = h('div.vol-scale', { 'aria-hidden': 'true' }, Loudness.marks.map((m, k) => h('span' + (k === 2 ? '.mid' : ''), m)));
	return h('div.vol-block', { role: 'group', 'aria-label': 'Volume here' },
		h('div.vol-head', icon('volume', 18), h('span.grow.small', 'Volume here'), resetVol, volLabel),
		vol, scale,
		hint,
		bind(h('div.small'), () => networkLine() + ' · about ' + (audio.delayMs() + state.latencyMs || 120) + ' ms behind'));
}

function networkLine() {
	const drops = audio.dropoutsLastMinute();
	const lat = state.latencyMs;
	if (state.link !== 'connected') return 'No connection to ' + (state.pc || 'the PC') + ' · reconnecting';
	if (!state.listening) return 'Network ' + (lat < 150 ? 'good' : 'slow') + ' · ' + lat + ' ms to the PC';
	if (drops === 0 && lat < 150) return 'Network good · no dropouts';
	if (drops <= 3) return 'Network weak · ' + drops + ' dropout' + (drops === 1 ? '' : 's') + ' in the last minute';
	return 'Network poor · ' + drops + ' dropouts in the last minute. Move closer to the router, or use a cable.';
}

/** The phone layout (one column, tabs at the bottom), as the stylesheet draws it. */
const narrow = () => window.matchMedia('(max-width: 760px)').matches;
function chipsRow() {
	const S = () => state.status || {};
	/* without a connection the figures are old: shown, but quiet, so nothing looks live */
	const offline = state.link !== 'connected';
	const openStream = () => { view.name = 'stream'; render(); };
	/* one strip, as the app shows it: a figure that is fine stays plain; only one that needs a look takes colour */
	const cell = (label, fn, judge, onclick, onAir) => {
		const value = bind(h('div.value'), fn);
		const dot = onAir ? h('span.live-dot', { 'aria-hidden': 'true' }) : null;
		const el = h(onclick ? 'button.stat' : 'div.stat', onclick ? { type: 'button', onclick, 'aria-label': label + ', open Stream and PC' } : {},
			h('div.label', dot, label, onclick ? h('span.stat-chev', { 'aria-hidden': 'true' }, ' ›') : null), value);
		const paint = () => {
			const t = offline ? null : judge(); value.style.color = offline ? 'var(--muted)' : t ? `var(--${t}-ink)` : '';
			if (dot) dot.hidden = !onAir();
		};
		paint();
		live.push([el, null, paint]);
		return el;
	};
	return h('div.stat-grid.stat-strip',
		/* the stream's time stays plain: red belongs to the recording above it, so the two timers can't be mixed up */
		cell('Stream', () => (S().streamActive ? tc(S().streamDurationMs) : 'Off air'), () => null, openStream, () => S().streamActive && !offline),
		cell('Dropped', () => (S().dropped ? String(S().dropped) : '–'), () => (dropsHot() ? 'amber' : null), openStream),
		cell('Disk left', () => { const hh = diskHoursLeft(S()); return hh === null ? '–' : (hh >= 10 ? Math.round(hh) : hh.toFixed(1)) + ' h'; },
			() => { const hh = diskHoursLeft(S()); return hh !== null && hh < settings.diskHours ? 'amber' : null; }));
}

function pictureSection() {
	const sw = h('button.switch', { type: 'button', role: 'switch', 'aria-checked': String(state.video), 'aria-label': 'Show the live picture',
		onclick: () => (state.video ? video.stop() : video.start()) });
	let box;
	if (state.video) {
		const el = h('video', { muted: true, playsinline: true, autoplay: true, 'aria-label': 'Live output from OBS' });
		el.muted = true;
		video.attach(el);
		box = h('div.video', el);
	} else {
		video.attach(null);
		box = null;
	}
	const sub = state.video ? '640×360, to check framing. It never delays the audio.' : video.supported ? 'Off · about 540 MB an hour while on' : "This browser can't show the live picture";
	return h('section.section', { 'aria-label': 'Live picture' },
		h('div.row', h('div.grow', h('h2.card-title', 'Live picture'), h('div.small', sub)), video.supported || state.video ? sw : null),
		box);
}

/* ---------- the desk chat, laid out like a messaging app ---------- */
const nameInks = ['blue', 'amber', 'ok', 'rec', 'purple', 'teal', 'orange'];
function nameInk(name) {
	let x = 0;
	for (const ch of name) x = (x * 31 + ch.charCodeAt(0)) >>> 0;
	return `var(--${nameInks[x % nameInks.length]}-ink)`;
}
function chatDay(at) {
	const d = new Date(at), t = new Date();
	const days = Math.round((new Date(t.toDateString()) - new Date(d.toDateString())) / 86400000);
	return days === 0 ? 'Today' : days === 1 ? 'Yesterday' : d.toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' });
}

function deskPage() {
	const connected = state.link === 'connected';
	const list = h('div.chat-list#chat-list', { role: 'log', 'aria-label': 'Desk chat' });
	let lastDay = '', lastFrom = null;
	if (!state.desk.length) list.append(h('div.chat-empty', 'No messages yet. Write to the volunteers at the OBS desk.'));
	for (const m of state.desk) {
		const day = chatDay(m.at);
		if (day !== lastDay) { list.append(h('div.chat-day', h('span', day))); lastDay = day; lastFrom = null; }
		const hhmm = pad2(new Date(m.at).getHours()) + ':' + pad2(new Date(m.at).getMinutes());
		if (m.kind === 'note') { list.append(h('div.chat-day.chat-note', h('span', hhmm + '  ' + m.text))); lastFrom = null; continue; }
		if (m.kind === 'alert') {
			list.append(h('div.chat-alert' + (m.severe ? '.severe' : ''), { role: 'note' },
				h('div.row', icon('alert', 18), h('b.grow', m.from), h('span.small', hhmm)),
				h('div', m.text),
				(m.offerStart || m.deskText) && h('div.row',
					m.offerStart && state.canControl && h('button.btn.primary.small-btn', { type: 'button', onclick: () => act('record.start') }, icon('rec', 16), 'Start recording'),
					m.deskText && h('button.btn.outline.small-btn', { type: 'button', onclick: () => sendDesk(m.deskText) }, icon('send', 16), 'Tell the desk'))));
			lastFrom = null;
			continue;
		}
		const showName = !m.mine && lastFrom !== (m.desk ? '\u0000desk' : m.from);
		lastFrom = m.mine ? null : (m.desk ? '\u0000desk' : m.from);
		const time = pad2(new Date(m.at).getHours()) + ':' + pad2(new Date(m.at).getMinutes());
		const press = touchScreen() ? 'tap' : 'click';
		/* like a messaging app: one grey tick on its way, two grey at the desk, two blue once someone has looked */
		const tick = m.mine ? ({ sending: ['check', 'Sent, not at the desk yet'], failed: ['alert', 'Not sent, ' + press + ' to try again'], seen: ['ticks', 'Seen'] }[m.state] || ['ticks', 'Delivered to the desk']) : null;
		const info = m.mine && m.state !== 'failed';
		const bubble = h('div.bubble' + (m.mine ? '.out' : '.in') + (m.state === 'failed' ? '.failed' : '') + (info ? '.has-info' : ''),
			{ onclick: m.state === 'failed' ? () => postDesk(m) : info ? () => { view.deskInfo = m.id; render(); } : null,
				title: m.state === 'failed' ? 'Not sent: ' + press + ' to try again' : info ? press[0].toUpperCase() + press.slice(1) + ' for who has seen it' : null,
				role: info || m.state === 'failed' ? 'button' : null, tabindex: info || m.state === 'failed' ? '0' : null,
				onkeydown: info || m.state === 'failed' ? (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); e.currentTarget.click(); } } : null },
			showName && h('div.who', { style: { color: m.desk ? 'var(--ok-ink)' : nameInk(m.from) } }, m.from || 'Someone'),
			h('div.text', m.text),
			h('div.meta', m.state === 'failed' && h('span.fail', 'Not sent · ' + press + ' to try again'),
				/* a message that takes a moment says what it is waiting for, instead of a silent clock */
				m.state === 'sending' && bind(h('span.waiting'), () => (m.state === 'sending' && Date.now() - m.at > 1500 ? 'Waiting for ' + (state.pc || 'the PC') + '…' : '')),
				h('span', time),
				tick && h('span.tick' + (m.state === 'seen' ? '.seen' : ''), { 'aria-label': tick[1], title: tick[1] }, icon(tick[0], 15))));
		list.append(h('div.chat-row' + (m.mine ? '.mine' : '') + (showName ? '.first' : ''), bubble));
	}
	const box = h('textarea', { rows: 1, maxlength: 1000, placeholder: connected ? (touchScreen() ? 'Message' : 'Message  (Enter to send, Shift+Enter for a new line)') : 'Not connected', 'aria-label': 'Message', disabled: !connected });
	const sendBtn = h('button.send', { type: 'button', 'aria-label': 'Send', disabled: true }, icon('send', 20));
	const grow = () => { box.style.height = 'auto'; box.style.height = Math.min(box.scrollHeight, 140) + 'px'; sendBtn.disabled = !connected || !box.value.trim(); };
	const go = () => { const t = box.value; if (!t.trim() || !connected) return; box.value = ''; grow(); sendDesk(t); };
	box.addEventListener('input', grow);
	/* with a keyboard, Enter sends and Shift+Enter is a new line, as in every chat; on a touch screen
	 * the keyboard's Return is a new line and the Send button sends. Ctrl/Cmd+Enter always sends. */
	box.addEventListener('keydown', (e) => {
		if (e.key !== 'Enter' || e.isComposing) return;
		if (e.ctrlKey || e.metaKey || (!e.shiftKey && !touchScreen())) { e.preventDefault(); go(); }
	});
	sendBtn.addEventListener('click', go);
	setTimeout(grow, 0);
	/* no big title: the bottom bar names the page; a screen reader still hears it as the page's heading */
	const infoMsg = view.deskInfo && state.desk.find((m) => m.id === view.deskInfo);
	return [h('h1.sr', 'Desk'), list, h('div.composer', box, sendBtn), infoMsg ? messageInfoSheet(infoMsg) : null];
}

/** Message info: who has seen one of your messages and when, and when it reached the desk. */
function messageInfoSheet(m) {
	const dlg = h('dialog.sheet', { 'aria-labelledby': 'msg-info-title' });
	const close = () => { view.deskInfo = null; dlg.close(); render(); };
	const hhmm = (t) => pad2(new Date(t).getHours()) + ':' + pad2(new Date(t).getMinutes());
	const line = (name, at) => h('div.info-line', h('span.grow', name), at ? h('span.small', hhmm(at)) : null);
	const seen = m.seenBy || [];
	dlg.append(h('div.sheet-body',
		h('div.row', h('h2.card-title.grow#msg-info-title', 'Message info'), h('button.round.sheet-close', { type: 'button', 'aria-label': 'Close', onclick: close }, icon('close', 22))),
		h('div.chat-row.mine', h('div.bubble.out', h('div.text', m.text),
			h('div.meta', h('span', hhmm(m.at)), h('span.tick' + (m.state === 'seen' ? '.seen' : ''), { 'aria-hidden': 'true' }, icon(m.state === 'sending' ? 'check' : 'ticks', 15))))),
		h('div.info-head.seen', { role: 'heading', 'aria-level': '3' }, icon('ticks', 16), 'Seen by'),
		seen.length ? seen.map((x) => line(x.desk ? 'OBS desk' : x.name, x.at)) : h('div.small.info-none', m.state === 'seen' ? 'The OBS desk' : 'Nobody yet'),
		h('div.info-head', { role: 'heading', 'aria-level': '3' }, icon(m.state === 'sending' ? 'check' : 'ticks', 16),
			m.state === 'sending' ? 'Sent, not at the desk yet' : 'Delivered to the desk'),
		m.state === 'sending' ? null : line(state.pc || 'OBS PC', m.at)));
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); close(); });
	dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
	setTimeout(() => { openModal(dlg); }, 0);
	return dlg;
}

/** OBS is closed and the PC app answers: say what still works, as the phone does. */
function obsClosedNote() {
	if (!state.obsClosed || state.link !== 'connected') return null;
	return h('section.ready-line.busy.obs-closed-note', { role: 'status', 'aria-live': 'polite' },
		h('div', h('b', 'OBS is closed on ' + (state.pc || 'the PC')),
			h('small', 'The OBS Director app there is answering: you can send the clip list, ask for videos and download them. Listening and recording come back when OBS opens.')));
}

function monitorPage() {
	const col = { style: { display: 'flex', flexDirection: 'column', gap: '16px' } };
	return [h('h1.sr', 'Monitor'),
		installCard(),
		obsClosedNote(),
		/* Clipping is the job during a service: right under the recording, so turning Listen on
		 * (meter, volume, network) can never push it off a phone screen. On a wide screen the two
		 * sit side by side under the recording, which runs the full width: Clip on the left; what you hear,
		 * the numbers and saving on the right, so the two columns end near the same line. */
		obsRow(),
		h('div.mon-grid',
			h('div.mon-col', h('section.section.clip-section', { 'aria-label': 'Clipping' }, clippingBlock())),
			h('div.mon-col', listenRow(), h('div.chips-top', chipsRow()),
				h('div.cols', h('div', col, h('div.chips-side', chipsRow())), h('div', col, pictureSection())), syncRow()))];
}

/* ---------- this device: keeping awake, what's saved here, installing, backing up ---------- */

/** Keeps the screen awake while connected, where the browser allows it (a secure address, https or localhost). */
const wake = {
	lock: null,
	async hold() {
		if (!settings.keepScreenOn || !navigator.wakeLock || document.visibilityState !== 'visible' || this.lock) return;
		try {
			this.lock = await navigator.wakeLock.request('screen');
			this.lock.addEventListener('release', () => { this.lock = null; });
		} catch { /* not allowed just now */ }
	},
	drop() { if (this.lock) { try { this.lock.release(); } catch { /* fine */ } this.lock = null; } },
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
		try { this.used = await idb.audioBytes(); } catch { /* fine */ }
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

/** How to keep the page on the Home Screen, where saved sound is safe, until it's done or put away. */
function installCard() {
	if (standaloneApp() || settings.installHintSeen) return null;
	if (!isIOS() && !installEvent) return null;
	const done = () => { settings.installHintSeen = true; saveSettings(); render(); };
	return h('section.section.install-card', h('div.row',
		h('span.tint-tile', icon('install', 20)),
		h('div.grow', h('div.card-title', 'Keep it on your Home Screen'),
			h('div.small', isIOS() ? 'Tap the Share button in Safari, then Add to Home Screen. Opened from there, the saved sound of your clips stays safe.'
				: 'Install it as an app: it opens on its own, and the saved sound of your clips stays safe.'))),
		h('div.row', installEvent ? h('button.btn.primary.grow', { type: 'button', onclick: async () => { try { await installEvent.prompt(); } catch { /* fine */ } installEvent = null; done(); } }, 'Install') : null,
			h('button.btn.outline.grow', { type: 'button', onclick: done }, 'Not now')));
}

/** The log, for sending for diagnosis: the share sheet where there is one, otherwise a download. */
/** the log as a file in Downloads, to keep or send later */
function saveLog() {
	applog.flush();
	const name = 'OBS Director log ' + new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-') + '.txt';
	download(name, new Blob([applog.text()], { type: 'text/plain' }));
	toast('Saved to Downloads as ' + name + '.');
}
async function shareLog() {
	applog.flush();
	const name = 'OBS Director log ' + new Date().toISOString().slice(0, 16).replace(/[:T]/g, '-') + '.txt';
	const blob = new Blob([applog.text()], { type: 'text/plain' });
	const file = new File([blob], name, { type: 'text/plain' });
	if (navigator.canShare && navigator.canShare({ files: [file] })) {
		try { await navigator.share({ files: [file], title: 'OBS Director log' }); return; } catch (e) { if (e && e.name === 'AbortError') return; }
	}
	download(name, blob);
	toast('The log was downloaded. Send that file.');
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
	const n = recs.reduce((a, r) => a + r.clips.length, 0);
	if (!n) return toast('There are no clips to back up yet.');
	const body = JSON.stringify({ app: 'obs-director-backup', version: 1, at: Date.now(), recordings: recs, audio: audioOut });
	download('OBS Director clips ' + new Date().toISOString().slice(0, 10) + '.json', new Blob([body], { type: 'application/json' }));
	toast('Backed up ' + n + (n === 1 ? ' clip' : ' clips'));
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

/* ---------- stream and PC ---------- */
function streamPage() {
	const tabs = ['Stream', 'Computer', 'Network'];
	/* One neutral strip of figures. [judge] gives a tint name only when a value needs a look
	   (amber) or action (rec), and only that value takes the colour; a fine value stays plain. */
	const stat = (label, fn, judge) => {
		const value = bind(h('div.value'), fn);
		const el = h('div.stat', h('div.label', label), value);
		if (judge) {
			const paint = () => { const t = judge(); value.style.color = t ? `var(--${t}-ink)` : ''; };
			paint();
			live.push([el, null, paint]);
		}
		return el;
	};
	const strip = (...items) => h('div.stat-grid', { style: '--n:' + items.length }, ...items);
	const S = () => state.status || {};
	let body;
	if (view.streamTab === 'Stream') {
		const chart = h('canvas.chart', { role: 'img', 'aria-label': 'Dropped frames per minute' });
		requestAnimationFrame(() => drawHealth(chart));
		body = [strip(
			stat('Live for', () => (S().streamActive ? tc(S().streamDurationMs) : 'Off air')),
			stat('Bitrate', () => (S().streamActive ? Math.round(S().streamKbps).toLocaleString() + ' kb/s' : '–')),
			stat('Dropped frames', () => S().dropped + ' · ' + (S().totalFrames ? ((S().dropped * 100) / S().totalFrames).toFixed(1) : '0.0') + '%', () => (dropsHot() ? 'amber' : null)),
			stat('Congestion', () => (S().congestion < 0.1 ? 'Low' : S().congestion < 0.5 ? 'Some' : 'High'), () => (S().congestion < 0.1 ? null : S().congestion < 0.5 ? 'amber' : 'rec'))),
		/* ending the stream is rare and can't be undone: a quiet outlined key up here, away from the thumb, never red */
		state.canControl && S().streamActive ? h('div.row.end-stream', holdButton('Hold to end the stream', 2000, () => act('stream.stop'), 'outline'))
			: h('div.small', state.canControl ? '' : 'Another device controls the recording and the stream.'),
		h('section.section', h('h2.card-title', 'Dropped frames, last 30 minutes'),
			h('div.small', state.health.length ? 'One bar a minute. Amber means it crossed your alert level (' + settings.dropsPerMinute + ' a minute).'
				: 'The first bar comes after a full minute of streaming. Amber means it crossed your alert level (' + settings.dropsPerMinute + ' a minute).'), chart)];
	} else if (view.streamTab === 'Computer') {
		body = [strip(
			stat('Processor', () => Math.round(S().cpu) + '%', () => (S().cpu >= 90 ? 'rec' : S().cpu >= 75 ? 'amber' : null)),
			stat('Frame rate', () => (S().fps || 0).toFixed(2)),
			stat('Render lag', () => S().renderLag + ' frames', () => (S().renderLag ? 'amber' : null)),
			stat('Encoder lag', () => S().encodeLag + ' frames', () => (S().encodeLag ? 'amber' : null)),
			stat('Disk left for recording', () => { const hh = diskHoursLeft(S()); return hh === null ? '–' : hh.toFixed(1) + ' h'; }, () => { const hh = diskHoursLeft(S()); return hh !== null && hh < settings.diskHours ? 'amber' : null; }),
			stat('Scene', () => S().scene || '–')),
		h('div.small', "Render and encoder lag count frames OBS couldn't keep up with. Anything above 0 that keeps rising means the PC is struggling.")];
	} else {
		const match = state.plugin && state.plugin === VERSION;
		body = [strip(
			stat('This browser', () => networkLine().split(' · ')[0].replace('Network ', '').replace(/^./, (c) => c.toUpperCase()), () => (audio.dropoutsLastMinute() > 3 ? 'rec' : audio.dropoutsLastMinute() > 0 || state.latencyMs >= 150 ? 'amber' : null)),
			stat('Delay to the PC', () => state.latencyMs + ' ms', () => (state.latencyMs >= 150 ? 'amber' : null)),
			stat('Audio dropouts', () => audio.dropoutsLastMinute() + ' a minute', () => (audio.dropoutsLastMinute() ? 'amber' : null)),
			stat('PC address', () => location.hostname),
			stat('Plugin and page', () => (state.plugin || '–') + (match ? ' · match' : state.plugin ? ' · page ' + VERSION : ''), () => (match ? null : 'amber'))),
		h('div.small', "This is the link between this computer and the OBS PC, not the stream's internet connection.")];
	}
	return [h('div.page-head', h('button.back-label', { type: 'button', 'aria-label': 'Back to Monitor', onclick: () => { view.name = 'monitor'; render(); } }, icon('back', 22), h('span', { 'aria-hidden': 'true' }, 'Monitor'))),
		h('h1.title', 'Stream and PC'),
		h('div.tabs', { role: 'tablist', 'aria-label': 'Show' }, tabs.map((t, i) => h('button', { type: 'button', role: 'tab', id: 'stream-tab-' + i, 'aria-controls': 'stream-panel', 'aria-selected': String(view.streamTab === t), onclick: () => { view.streamTab = t; render(); } }, t))),
		h('div.tab-panel#stream-panel', { role: 'tabpanel', 'aria-labelledby': 'stream-tab-' + Math.max(0, tabs.indexOf(view.streamTab)) }, body)];
}

function drawHealth(canvas) {
	const dpr = window.devicePixelRatio || 1, w = canvas.clientWidth, hgt = canvas.clientHeight;
	if (!w) return;
	canvas.width = w * dpr; canvas.height = hgt * dpr;
	const g = canvas.getContext('2d');
	g.scale(dpr, dpr);
	const bars = state.health.slice(-30), n = 30, gap = 3, bw = (w - gap * (n - 1)) / n;
	const top = Math.max(1, settings.dropsPerMinute, ...bars);
	/* an empty chart is still a chart: its zero line, so it doesn't read as broken */
	g.fillStyle = tokenColour('--chart-empty');
	g.fillRect(0, hgt - 1, w, 1);
	bars.forEach((d, i) => {
		const x = (n - bars.length + i) * (bw + gap), bh = Math.max(4, (hgt * d) / top);
		g.fillStyle = tokenColour(d >= settings.dropsPerMinute ? '--amber-ink' : d > 0 ? '--ok-ink' : '--chart-empty');
		g.fillRect(x, hgt - bh, bw, bh);
	});
	canvas.setAttribute('aria-label', bars.length ? 'Dropped frames per minute, most recent ' + bars[bars.length - 1] + ', highest ' + Math.max(...bars) : 'No stream data yet');
}

/* ---------- recordings ----------
 * Clips first, on one page. Each recording is a card with its clips inside; click a heading to
 * open or fold it. Every clip has its own Play button, and a small player shows at the bottom while
 * one plays. Clicking a clip opens one sheet with Play, Trim, Note, Download and Delete; a
 * recording's ⋯ opens Export and Delete. Recordings without clips stay folded at the end. */
const clipKey = (r, c) => r.file + ':' + c.id;
/** A clip as the screen names it: "Clip 7 – Drum fill" (the stamped file name is only for files). */
const clipName = (c, r) => (c.number ? shortName(c) : c.note || 'Clip at ' + clockAt(r, c.startMs));
function recMeta(r) {
	if (!r.session) return (r.live ? 'Recording now' : durationText(r.durationMs)) + ' · ' + clipsText(r.clips.length);
	const n = obsFiles(withOpen(r)).length;
	return (r.live ? 'Now' : durationText(r.durationMs)) + ' · ' + clipsText(r.clips.length) + ' · ' + (n === 0 ? 'Not recorded in OBS' : n === 1 ? 'In an OBS recording' : 'In ' + n + ' OBS recordings');
}

/* Undo after a delete: one at a time. A deleted recording's saved audio goes only once Undo has gone. */
let undoing = null;
let undoTimer = 0;
function offerUndo(text, undo, commit) {
	if (undoing && undoing.commit) undoing.commit();
	clearTimeout(undoTimer);
	undoing = { text, undo, commit };
	undoTimer = setTimeout(() => { if (undoing && undoing.commit) undoing.commit(); undoing = null; render(); }, 6000);
}

/** Every clip in this browser, after asking in Settings › Storage; Undo for 6 s, and the saved sound goes only after. */
function deleteAllClips() {
	player.stop();
	const kept = recordings.filter((r) => r.live), gone = recordings.filter((r) => !r.live);
	const was = kept.map((r) => [r, r.clips]);
	const n = clipCount();
	for (const r of kept) r.clips = [];
	recordings = kept;
	saveRecordings();
	offerUndo(clipsText(n) + ' deleted', () => {
		for (const [r, clips] of was) r.clips = clips.concat(r.clips).sort((a, b) => a.startMs - b.startMs);
		recordings = recordings.concat(gone);
		saveRecordings();
	}, () => { for (const r of gone) idb.remove(r.file); });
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
function deleteSelected() {
	const list = selectedClips();
	if (!list.length) return;
	if (player.key && list.some(([r, c]) => player.key === clipKey(r, c))) player.stop();
	const ids = new Set(list.map(([, c]) => c.id)), removed = [];
	for (const r of recordings) {
		const gone = r.clips.filter((c) => ids.has(c.id));
		if (gone.length) { removed.push([r, gone]); r.clips = r.clips.filter((c) => !ids.has(c.id)); }
	}
	view.selected = null;
	saveRecordings();
	offerUndo(clipsText(list.length) + ' deleted', () => {
		for (const [r, gone] of removed) r.clips = r.clips.concat(gone).sort((a, b) => a.startMs - b.startMs);
		saveRecordings();
	});
	render();
}

function deleteRecording(r) {
	if (player.key && player.key.startsWith(r.file + ':')) player.stop();
	const at = recordings.indexOf(r);
	recordings = recordings.filter((x) => x !== r);
	saveRecordings();
	offerUndo(r.session ? 'Session deleted' : 'Recording deleted', () => { recordings.splice(Math.min(at, recordings.length), 0, r); saveRecordings(); }, () => idb.remove(r.file));
}

function dayLabel(at) {
	const d = new Date(at), t = new Date();
	const days = Math.round((new Date(t.toDateString()) - new Date(d.toDateString())) / 86400000);
	return days === 0 ? 'Today' : days === 1 ? 'Yesterday' : d.toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'short' });
}
/** A size as people say it: 0.4 MB, 38 MB, 1.2 GB, 10 GB. */
const mb = (n) => (n >= 10 * 1073741824 ? Math.round(n / 1073741824) + ' GB' : n >= 1073741824 ? (n / 1073741824).toFixed(1) + ' GB' : n >= 10 * 1048576 ? Math.round(n / 1048576) + ' MB' : (n / 1048576).toFixed(1) + ' MB');

/** "Clip 2 – Choir intro", or the note alone for a clip from before numbers. */
const shortName = (c) => (c.number ? 'Clip ' + c.number + (c.note ? ' – ' + c.note : '') : c.note || 'Clip');

/**
 * One clip, as in the app: the PC and the recording small, the clip and its length in bold, then
 * its time and state in words. Under an OBS recording (inside): just the clip, length and time.
 * The round button plays; the rest of the row opens the clip.
 */
function clipRow(r, c, file, playingKey, inside, st) {
	/* a paused clip reads as paused, as the player bar says: Play carries on from where it stopped */
	const key = clipKey(r, c), loaded = playingKey === key, playing = loaded && !player.paused;
	const selecting = !!view.selected;
	const picked = selecting && view.selected.has(key);
	const pick = () => { if (picked) view.selected.delete(key); else view.selected.add(key); render(); };
	const open = selecting ? pick : () => { view.sheet = { clip: key }; view.sheetMode = 'clip'; render(); };
	const len = clipLength(keptMs(c));
	const extra = c.recovered ? ' · saved after the page closed' : '';
	const title = c.number ? 'Clip ' + c.number : shortName(c);
	const note = c.number ? c.note : '';
	/* the tags, then the one exception worth a colour: red while OBS still records it, amber when no OBS recording has it */
	const tagChips = settings.showTags !== false ? (c.tags || []).map((t) => h('span.row-tag', tagLabel(t))) : [];
	const chips = [...tagChips,
		st && st[1] !== 'var(--muted)' ? h('span.row-tag', { style: { background: st[1] === 'var(--rec-ink)' ? 'var(--rec-tint)' : 'var(--amber-tint)', color: st[1] } }, st[0]) : null].filter(Boolean);
	const lines = inside
		? [h('span.line-main', shortName(c)), h('span.line-small', len + ' · ' + clockAt(r, c.startMs) + extra), tagChips.length ? h('span.row-tags', tagChips) : null]
		: [h('span.clip-title', h('b', title), h('span.clip-at', clockAt(r, c.startMs)), h('span.clip-len', len)),
			note ? h('span.clip-note-line', note) : null,
			extra ? h('span.line-small', extra.replace(/^ · /, '')) : null,
			chips.length ? h('span.row-tags', chips) : null];
	if (selecting)
		return h('div.clip-row.selecting' + (picked ? '.picked' : ''),
			h('button.clip-open', { type: 'button', role: 'checkbox', 'aria-checked': String(picked), onclick: pick, 'aria-label': clipName(c, r) + (c.fav ? ', starred' : '') },
				h('span.row-check', { 'aria-hidden': 'true' }, picked ? icon('check', 18) : null), h('span.row-lines', lines)),
			c.fav ? h('span.row-star', { role: 'img', 'aria-label': 'Starred' }, icon('starOn', 18)) : null);
	return h('div.clip-row' + (playing ? '.playing' : '') + (inside ? '.inside' : ''),
		h('button.clip-play' + (loaded ? '.on' : ''), { type: 'button', 'aria-label': (playing ? 'Stop ' : loaded ? 'Carry on playing ' : 'Play ') + clipName(c, r), onclick: () => (playing ? player.stop() : loaded ? player.toggle() : player.play(key, r.file, c.startMs, c.endMs, c.startMs, c.skips)) }, icon(playing ? 'stop' : 'play', 22)),
		h('button.clip-open', { type: 'button', onclick: open, 'aria-label': 'Open ' + clipName(c, r) + (c.fav ? ', starred' : '') }, lines),
		c.fav ? h('span.row-star', { role: 'img', 'aria-label': 'Starred' }, icon('starOn', 18)) : null,
		h('span.row-chev', { 'aria-hidden': 'true' }, icon('chev', 20)));
}

/**
 * Where an OBS recording's sound is, in words, and what its one button does, as in the app: play
 * it (saved in this browser), save it here, stop a save, or try again.
 */
function obsState(o) {
	const j = state.aacJobs[o.file], connected = state.link === 'connected';
	if (o.live) return { action: 'none', line: syncWanted(o.file) ? 'Recording now · saves here when it stops' : 'Recording now', ink: 'rec', pct: 0 };
	if (j) {
		const pct = j.stage === 'converting' ? j.percent * 0.2 : 20 + j.percent * 0.8; // getting it ready on the PC, then copying it over
		return { action: 'stop', line: 'Saving ' + Math.floor(pct) + '%', ink: 'blue', pct };
	}
	if (aacSizes[o.file] !== undefined) return { action: 'play', line: 'In this browser · ' + mb(aacSizes[o.file]), ink: 'ok', pct: 0 };
	if (syncFailed.has(o.file)) return { action: 'retry', line: 'Didn’t save · try again', ink: 'amber', pct: 0, enabled: connected };
	if (!connected && (settings.syncWant || {})[o.file]) return { action: 'save', line: 'Saves when the PC is back', ink: 'blue', pct: 0, enabled: false };
	return { action: 'save', line: connected ? 'On the PC' : 'On the PC · connect to save', ink: 'neutral', pct: 0, enabled: connected };
}
/** An OBS recording's one round button, from its state. */
function obsButton(o, v) {
	const name = fileBase(o.file);
	if (v.action === 'none') return h('span.live-dot', { role: 'img', 'aria-label': 'Recording now' }, h('i'));
	if (v.action === 'play') {
		const playing = player.key === 'aac:' + o.file;
		return h('button.clip-play', { type: 'button', 'aria-label': (playing ? 'Stop ' : 'Play ') + name, onclick: () => (playing ? player.stop() : player.playAac(o.file)) }, icon(playing ? 'stop' : 'play', 22));
	}
	if (v.action === 'stop') return h('button.clip-play.ring', { type: 'button', 'aria-label': 'Stop saving ' + name + ', ' + Math.floor(v.pct) + '%', style: { '--pct': v.pct + '%' }, onclick: () => cancelAac(o.file) }, icon('close', 20));
	/* still on the PC: the slot shows where it is, never an unlabelled action; "Save sound" is a labelled chip in the row */
	return h('span.clip-play.on-pc', { role: 'img', 'aria-label': 'On the PC' }, icon('pc', 20));
}

/** Save sound (or Try again) as a labelled chip beside the clips chip, so the leading slot is only ever status. */
function obsSaveChip(o, v) {
	if (v.action !== 'save' && v.action !== 'retry') return null;
	const retry = v.action === 'retry';
	return h('button.clips-chip.save-chip', { type: 'button', disabled: !v.enabled, 'aria-label': (retry ? 'Try saving ' : 'Save the sound of ') + fileBase(o.file) + ' in this browser',
		onclick: () => saveAac(o.file) }, h('span', icon(retry ? 'sync' : 'down', 16), retry ? 'Try again' : 'Save sound'));
}

/**
 * One OBS recording, laid out like a clip: the PC, its name, then its time and length. A tap on the
 * row opens it; the clips button shows its clips underneath.
 */
function obsRow_(o, clipCount, showing) {
	const v = obsState(o);
	const pc = state.pc || 'OBS PC';
	const d = new Date(o.startedAt), time = pad2(d.getHours()) + ':' + pad2(d.getMinutes()); // 24-hour, as in the app
	/* a tap opens the session's own page; the clips chip still folds them here */
	const open = () => { view.session = o.file; render(); };
	return h('div.clip-row' + (player.key === 'aac:' + o.file ? '.playing' : ''),
		obsButton(o, v),
		h('div.obs-text',
			h('button.clip-open', { type: 'button', onclick: open, 'aria-label': 'Open ' + fileBase(o.file) },
				/* named the way people remember a service: when it began and how long; the file name stays, small */
				h('span.line-main', 'Started ' + time + ' · ' + durationText(o.durationMs) + (o.live ? ' so far' : '')),
				h('span.line-small', { style: { color: `var(--${v.ink}-ink)` } }, v.line),
				h('span.line-small', pc + ' · ' + fileBase(o.file))),
			h('div.obs-chips',
				clipCount ? h('button.clips-chip', { type: 'button', 'aria-expanded': String(showing), onclick: () => { if (showing) view.closedClips.add(o.file); else view.closedClips.delete(o.file); render(); } },
					h('span', clipsText(clipCount) + (showing ? ' ▴' : ' ▾'))) : null,
				obsSaveChip(o, v))),
		h('span.row-chev', { 'aria-hidden': 'true' }, icon('chev', 20)));
}

/** Takes an OBS recording off this browser's list (Undo puts it back); its sound saved here goes too, so it asks first. */
function removeObs(file) {
	const saved = aacSizes[file] !== undefined;
	if (saved && !removeObs.sure) {
		view.ask = { title: 'Remove ' + fileBase(file) + ' from the list?', label: 'Remove',
			body: 'Its sound saved in this browser (' + mb(aacSizes[file]) + ') goes too. The recording stays on the PC, and you can undo for a few seconds.',
			run: () => { removeObs.sure = true; try { removeObs(file); } finally { removeObs.sure = false; } view.sheet = null; } };
		render();
		return false;
	}
	if (player.key === 'aac:' + file) player.stop();
	if (state.aacJobs[file]) cancelAac(file);
	settings.hiddenObs = [...new Set([...(settings.hiddenObs || []), file])];
	if (settings.syncWant) delete settings.syncWant[file];
	saveSettings();
	offerUndo('Removed from the list', () => { settings.hiddenObs = settings.hiddenObs.filter((f) => f !== file); saveSettings(); },
		saved ? () => { idb.aacDelete(file); delete aacSizes[file]; } : undefined);
	return true;
}

/** "42 min" or "1 h 38 min": how long a session ran, to the minute. As in the app. */
function sessionLength(ms) {
	const min = Math.max(1, Math.round(ms / 60000));
	return min < 60 ? min + ' min' : Math.floor(min / 60) + ' h' + (min % 60 ? ' ' + (min % 60) + ' min' : '');
}
/**
 * A day's heading over its clips, as in the app: the day (with a red dot and "Live session" while
 * OBS still records it), then the PC, how long the session ran, and where its OBS copy is, in words.
 */
function dayHeading(day, list) {
	const s = state.status || {};
	const recs = [...new Set(list.map((x) => x[0]))];
	const clips = list.map((x) => x[1]);
	/* offline, OBS was last seen recording: still the live session, said in amber as Monitor says it */
	const liveFile = s.recActive ? s.file : null;
	const live = !!liveFile && list.some((x) => x[2] === liveFile);
	const stale = live && state.link !== 'connected';
	const inObs = list.filter((x) => x[2]).length;
	const pc = clips.map((c) => c.pc).find(Boolean) || recs.map((r) => r.savedOnPc).find(Boolean) || state.pc || 'OBS PC';
	const length = recs.reduce((n, r) => n + (r.live ? Date.now() - r.startedAt : r.durationMs || 0), 0);
	const obsLine = stale ? 'Last seen recording' : live ? (syncWanted(liveFile) ? 'OBS copy syncs when it stops' : 'OBS recording now')
		: inObs === clips.length ? (clips.length && list.every((x) => aacSizes[x[2]] !== undefined) ? 'OBS sound in this browser' : 'In the OBS recording')
			: inObs === 0 ? 'Not in an OBS recording' : (clips.length - inObs) + ' not in an OBS recording';
	return h('div.day-head', { role: 'heading', 'aria-level': '2' },
		h('div.day-name', live ? h('span.day-live' + (stale ? '.stale' : ''), { 'aria-hidden': 'true' }) : null, day + (live ? ' · Live session' : '')),
		h('div.day-sub', [pc, length > 0 ? sessionLength(length) : null, obsLine].filter(Boolean).join(' · ')));
}

/** The switch at the top of the OBS tab: each recording's sound comes to this browser when OBS stops. */
function autoSaveRow() {
	const on = !!settings.autoSaveAac;
	const flip = () => {
		settings.autoSaveAac = !on;
		/* a recording going now follows the new choice, unless it was chosen for that one on Monitor */
		saveSettings();
		render();
	};
	return h('button.auto-save', { type: 'button', role: 'switch', 'aria-checked': String(on), onclick: flip },
		h('span.grow', h('span.auto-title', 'Save sound to this browser'), h('span.auto-sub', 'Every recording, as soon as OBS stops it')),
		h('span.switch', { 'aria-checked': String(on), 'aria-hidden': 'true' }));
}

/** On Monitor while OBS records: "Sync when it stops" for this recording, as in the app. */
function syncRow() {
	const s = state.status || {};
	if (state.link !== 'connected' || !s.recActive || !s.file) return null;
	return syncRowFor(s.file);
}
function syncRowFor(file) {
	const on = syncWanted(file);
	return h('button.section.sync-row' + (on ? '.on' : ''), { type: 'button', role: 'switch', 'aria-checked': String(on), onclick: () => wantSync(file, !on) },
		h('span.sync-icon', { 'aria-hidden': 'true' }, icon('sync', 20)),
		h('span.grow', h('span.auto-title', 'Save sound to this browser'), h('span.auto-sub', on ? 'This recording, as soon as OBS stops it' : 'Off for this recording · the sound stays on the PC')),
		h('span.switch', { 'aria-checked': String(on), 'aria-hidden': 'true' }));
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
const tagPill = (t, on, onclick, extra = {}) => h('button.pill-filter' + (on ? '.on' : ''), Object.assign({ type: 'button', 'aria-pressed': String(on), onclick }, extra),
	on ? icon('check', 16) : null, extra.text || tagLabel(t));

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

/** Select › Tag: one tag on every chosen clip at once, or off them all if they all have it. */
function bulkTagSheet() {
	const dlg = h('dialog.sheet', { 'aria-labelledby': 'bulk-tag-title' });
	const close = () => { view.bulkTag = false; dlg.close(); render(); };
	const list = selectedClips();
	const has = (c, t) => (c.tags || []).some((x) => x.toLowerCase() === t.toLowerCase());
	const apply = (t) => {
		const off = list.every(([, c]) => has(c, t));
		for (const [, c] of list) c.tags = off ? (c.tags || []).filter((x) => x.toLowerCase() !== t.toLowerCase()) : has(c, t) ? c.tags : [...(c.tags || []), t];
		saveRecordings();
		toast(off ? tagLabel(t) + ' taken off ' + clipsText(list.length) : tagLabel(t) + ' added to ' + clipsText(list.length));
		view.bulkTag = false; view.selected = null; dlg.close(); render();
	};
	dlg.append(h('div.sheet-body',
		h('div.sheet-head', h('div.grow', h('h2.card-title#bulk-tag-title', 'Tag ' + clipsText(list.length)), h('div.small', 'Choose a tag to add to them all')),
			h('button.round.sheet-close', { type: 'button', 'aria-label': 'Close', onclick: close }, icon('close', 22))),
		h('div.pill-row', tagChoices().map((t) => {
			const all = !!list.length && list.every(([, c]) => has(c, t));
			return tagPill(t, all, () => apply(t), all ? { text: tagLabel(t) + ' · on all', 'aria-label': 'Take ' + tagLabel(t) + ' off all ' + clipsText(list.length) } : {});
		})),
		/* a tag of its own, put on them all at once */
		(() => {
			const fresh = h('input', { type: 'text', maxlength: 24, 'aria-label': 'New tag', placeholder: 'New tag, such as Baptism' });
			const go = () => { const t = fresh.value.trim().slice(0, 24); if (t) apply(tagChoices([t]).find((x) => x.toLowerCase() === t.toLowerCase()) || t); };
			fresh.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); go(); } });
			return h('div.new-tag-row', fresh, h('button.btn.tonal', { type: 'button', onclick: go }, 'Add to all'));
		})()));
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); close(); });
	dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
	setTimeout(() => { openModal(dlg); }, 0);
	return dlg;
}

/** Every tag in use, with how many clips have it; choosing one filters the list. */
function tagSheet(tags, uses) {
	const dlg = h('dialog.sheet', { 'aria-labelledby': 'tags-title' });
	const close = () => { view.tagSheet = false; dlg.close(); render(); };
	dlg.append(h('div.sheet-body',
		h('div.row', h('h2.card-title.grow#tags-title', 'Tags'), h('button.round.sheet-close', { type: 'button', 'aria-label': 'Close', onclick: close }, icon('close', 22))),
		h('div.pill-row', tags.map((t) => tagPill(t, view.tag === t, () => { view.tag = view.tag === t ? null : t; view.tagSheet = false; dlg.close(); render(); },
			{ text: tagLabel(t) + ' · ' + uses.get(t) })))));
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); close(); });
	dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
	setTimeout(() => { openModal(dlg); }, 0);
	return dlg;
}


/**
 * One session in the list, as the mock-up (R1) draws it: a 48 px square (red for today's or a live
 * one), its name, then its length and clips. Recording now, saving or a failed save get a second
 * line. A tap opens its page; the chevron folds its clips away.
 */
function mkSessionRow(o, clipCount, showing, today) {
	const v = obsState(o), red = o.live; // red only while OBS records (today alone isn't a state)
	const open = () => { view.session = o.file; render(); };
	const exception = o.live || v.action === 'stop' || v.action === 'retry';
	const facts = [hms(o.durationMs || 0) + (o.live ? ' so far' : ''), clipsText(clipCount)].join(' · ');
	return h('div.mk-rec' + (player.key === 'aac:' + o.file ? '.playing' : ''),
		h('button.mk-rec-open', { type: 'button', onclick: open, 'aria-label': 'Open ' + fileBase(o.file) + ', ' + facts },
			h('span.mk-sq' + (red ? '.red' : ''), { 'aria-hidden': 'true' }, icon('movie', 24)),
			h('span.mk-rec-text',
				h('span.mk-name', fileBase(o.file)),
				h('span.mk-sub' + (o.live ? '.red' : ''), facts),
				exception ? h('span.mk-sub', { 'aria-live': 'polite', style: { color: o.live ? 'var(--rec-ink)' : `var(--${v.ink}-ink)` } }, v.line) : null)),
		clipCount ? h('button.mk-fold', { type: 'button', 'aria-expanded': String(showing), 'aria-label': (showing ? 'Hide' : 'Show') + ' its clips',
			onclick: () => { if (showing) view.closedClips.add(o.file); else view.closedClips.delete(o.file); render(); } }, icon(showing ? 'chevDown' : 'chev', 24))
			: h('span.mk-fold', { 'aria-hidden': 'true' }, icon('chev', 24)));
}

/** A clip's thumbnail, 64 by 44: a picture of its sound with its length in the corner. A tap plays it. */
function mkThumb(r, c, key, playing, loaded) {
	const bars = [6, 14, 9, 18, 11, 16, 7, 12, 5].map((x) => h('i', { style: { height: x + 'px' } }));
	return h('button.mk-thumb', { type: 'button', 'aria-label': (playing ? 'Stop ' : loaded ? 'Carry on playing ' : 'Play ') + clipName(c, r),
		onclick: () => (playing ? player.stop() : loaded ? player.toggle() : player.play(key, r.file, c.startMs, c.endMs, c.startMs, c.skips)) },
		playing ? icon('stop', 22) : h('span.mk-bars', { 'aria-hidden': 'true' }, bars),
		h('small', { 'aria-hidden': 'true' }, clipLength(keptMs(c))));
}

/** One clip under its session (R1): the thumbnail, "Clip N" with its time in the recording, its note, and a star. */
function mkClipRow(r, c, file, playingKey) {
	const key = clipKey(r, c), loaded = playingKey === key, playing = loaded && !player.paused;
	/* its time in the OBS file, as the session page and the app show it (00:05:12) */
	const span = file && obsSpans(r).find((x) => x.file === file && c.startMs < x.toMs && c.endMs > x.fromMs);
	const at = span ? hms(span.fileStartMs + Math.max(c.startMs, span.fromMs) - span.fromMs) : clockAt(r, c.startMs);
	const open = () => { view.sheet = { clip: key }; view.sheetMode = 'clip'; render(); };
	const tagChips = settings.showTags !== false ? (c.tags || []).map((t) => h('span.row-tag', tagLabel(t))) : [];
	return h('div.mk-clip' + (playing ? '.playing' : ''),
		mkThumb(r, c, key, playing, loaded),
		h('button.mk-clip-open', { type: 'button', onclick: open, 'aria-label': 'Open ' + clipName(c, r) + (c.fav ? ', starred' : '') },
			h('span.mk-clip-top', h('b', c.number ? 'Clip ' + c.number : shortName(c)), h('span', at), c.fav ? h('span.mk-star', icon('starOn', 16)) : null),
			c.number && c.note ? h('span.mk-note', c.note) : null,
			tagChips.length ? h('span.row-tags', tagChips) : null));
}
/** While Select is on, a clip keeps its tick-box row; otherwise the mock-up's row. */
const selectingOr = (r, c, file, playingKey) => (view.selected ? clipRow(r, c, file, playingKey, true, null) : mkClipRow(r, c, file, playingKey));

function recordingsPage() {
	if (view.name === 'recording') view.name = 'recordings';
	const playingKey = player.key && player.key.includes(':') ? player.key : null;
	const s = state.status || {};
	const allClips = recordings.flatMap((r) => {
		const full = withOpen(r);
		const inObs = new Map();
		for (const f of obsFiles(full)) for (const c of forObsFile(full, f).clips) inObs.set(c.id, f);
		return r.clips.map((c) => [r, c, inObs.get(c.id)]);
	}).sort((a, b) => (b[1].createdAt || b[0].startedAt) - (a[1].createdAt || a[0].startedAt));
	/* finding clips again once there are weeks of them: words from the note, one tag, or only the starred */
	const q = (view.q || '').trim().toLowerCase();
	const tagsInUse = [...new Set(allClips.flatMap(([, c]) => c.tags || []))].sort((a, b) => a.localeCompare(b));
	const clips = allClips.filter(([r, c]) => (!view.favOnly || c.fav) && (!view.tag || (c.tags || []).includes(view.tag))
		/* what people say out loud counts too: "clip 4", or the time it was cut ("10:32") */
		&& (!q || [c.note || '', c.name || '', (c.tags || []).join(' '), clipName(c, r), c.number ? 'clip ' + c.number : '', clockAt(r, c.startMs)]
			.some((x) => String(x).toLowerCase().includes(q))));
	const filtering = !!(q || view.tag || view.favOnly);
	view.shownClips = clips.map(([r, c]) => clipKey(r, c));
	const obs = obsRecordings();

	const byRec = settings.recView !== 'all';
	const out = [h('h1.sr', 'Recordings'), videoRequestsCard()];
	const byDay = (list, at) => { const days = new Map(); for (const x of list) { const d = dayLabel(at(x)); if (!days.has(d)) days.set(d, []); days.get(d).push(x); } return days; };
	{
		const box = h('input.search', { type: 'search', value: view.q || '', placeholder: 'Search clips, notes, tags', 'aria-label': 'Search clips, notes, tags and times', maxlength: 60 });
		box.addEventListener('input', () => { if (box.value === (view.q || '')) return; view.q = box.value; view.focusSearch = true; render(); });
		if (view.focusSearch) { view.focusSearch = false; setTimeout(() => { box.focus(); try { box.setSelectionRange(box.value.length, box.value.length); } catch { /* fine */ } }, 0); }
		const pill = (label, on, onclick, ic) => h('button.pill-filter' + (on ? '.on' : ''), { type: 'button', 'aria-pressed': String(on), onclick }, ic ? icon(ic, 16) : null, label);
		/* the three tags used most, and the one chosen; the rest behind More tags, so the row never becomes a wall */
		const uses = new Map(tagsInUse.map((t) => [t, allClips.filter(([, c]) => (c.tags || []).includes(t)).length]));
		const top = [...tagsInUse].sort((a, b) => uses.get(b) - uses.get(a) || a.localeCompare(b)).slice(0, 3);
		if (view.tag && !top.includes(view.tag)) top.push(view.tag);
		const more = tagsInUse.length > top.length;
		/* Select is a mode: while it's on, Done sits by the search to end it */
		out.push(h('div.filters', h('div.search-row',
			h('div.search-wrap', icon('search', 18), box,
				view.q ? h('button.search-clear', { type: 'button', 'aria-label': 'Clear the search', onclick: () => { view.q = ''; view.focusSearch = true; render(); } }, icon('close', 18)) : null,
				recordingsMenu(allClips.length)),
			view.selected ? h('button.line-action.select-toggle', { type: 'button', 'data-key': 'select', 'aria-pressed': 'true', onclick: () => { view.selected = null; render(); } }, 'Done') : null),
			allClips.length ? h('div.pill-row',
				allClips.some(([, c]) => c.fav) ? pill('Starred', !!view.favOnly, () => { view.favOnly = !view.favOnly; render(); }, 'star') : null,
				settings.showTags !== false ? top.map((t) => pill(tagLabel(t), view.tag === t, () => { view.tag = view.tag === t ? null : t; render(); })) : null,
				more && settings.showTags !== false ? pill('More tags', false, () => { view.tagSheet = true; render(); }) : null) : null));
		if (allClips.length && !clips.length) out.push(h('section.section', h('div.card-title', 'No clips match'), h('div.small', 'Nothing fits what you typed or chose.'),
			h('div.row', h('button.btn.tonal', { type: 'button', onclick: () => { view.q = ''; view.tag = null; view.favOnly = false; render(); } }, 'Clear search and filters'))));
		if (view.tagSheet) out.push(tagSheet(tagsInUse, uses));
		if (view.bulkTag && view.selected && view.selected.size) out.push(bulkTagSheet());
	}
	if (!byRec) {
		if (!allClips.length) out.push(h('section.section', h('div.card-title', 'No clips yet'), h('div.small', 'Press Start clip on Monitor. It records the mix in this browser, whether or not OBS is recording.')));
		for (const [day, list] of byDay(clips, (x) => x[1].createdAt || x[0].startedAt)) {
			out.push(dayHeading(day, list));
			out.push(h('section.rec-card', list.map(([r, c, file]) => {
				// colour only for the exceptions: the day heading already says a session is live, so only a clip no OBS recording has takes a colour
				const st = file ? ['In the OBS recording', 'var(--muted)'] : ['Not in an OBS recording', 'var(--amber-ink)'];
				return clipRow(r, c, file, playingKey, false, st);
			})));
		}
	} else {
		if (!obs.length && !allClips.length) out.push(h('section.section', h('div.card-title', 'No recordings yet'), h('div.small', 'Recordings OBS makes while this browser is connected show up here, with the clips marked in them. They stay on the PC. Press Start clip on Monitor to mark one.')));
		/* each recording's clips show under it unless folded away; while searching, only recordings with a match */
		view.closedClips = view.closedClips || new Set();
		const shownObs = filtering ? obs.filter((o) => clips.some((x) => x[2] === o.file)) : obs;
		const todayLabel = dayLabel(Date.now());
		/* one list in date order, newest at the top: each OBS recording with its clips, and the clips
		 * no OBS recording holds (made while OBS wasn't recording) in their own place by time, not
		 * dropped into a group at the end */
		const loose = clips.filter((x) => !x[2]);
		const entries = shownObs.map((o) => ({ at: o.startedAt, o }))
			.concat(loose.map((x) => ({ at: x[1].createdAt || x[0].startedAt, x })))
			.sort((a, b) => b.at - a.at);
		for (const [day, list] of byDay(entries, (e) => e.at)) {
			/* R1: the day in blue, then each session as its own rounded group with its clips under it */
			out.push(h('div.mk-day', { role: 'heading', 'aria-level': '2' }, day));
			let run = [];
			const flush = () => { if (run.length) out.push(h('section.mk-group.mk-loose', run)); run = []; };
			for (const e of list) {
				if (e.x) {
					const [r, c] = e.x;
					if (!run.length) run.push(h('div.mk-loose-head', icon('clock', 16), 'Not in an OBS recording'));
					run.push(selectingOr(r, c, null, playingKey));
					continue;
				}
				flush();
				const o = e.o;
				const its = clips.filter((x) => x[2] === o.file).sort((a, b) => (a[1].createdAt || 0) - (b[1].createdAt || 0));
				const showing = !view.closedClips.has(o.file);
				const rows = [mkSessionRow(o, its.length, showing, day === todayLabel)];
				if (showing) for (const [r, c] of its) rows.push(selectingOr(r, c, o.file, playingKey));
				out.push(h('section.mk-group', rows));
			}
			flush();
		}
	}

	/* Undo floats at the bottom with the player (see appView), so nothing in the list moves */
	if (view.sheet && !view.edit) out.push(recordingSheet());
	return out;
}

/** Recordings' ⋮ menu, at the end of the search bar: the layout, tags, saving sound, and Select. */
function recordingsMenu(clipCount) {
	const open = !!view.recMenu;
	const close = () => { view.recMenu = false; render(); };
	const set = (k, v) => { settings[k] = v; saveSettings(); render(); };
	const radio = (id, label, sub) => h('button.menu-item', { type: 'button', role: 'menuitemradio', 'aria-checked': String(settings.recView === id || (id === 'rec' && settings.recView !== 'all')),
		onclick: () => { view.recMenu = false; set('recView', id); } },
		h('span.menu-check', (settings.recView === id || (id === 'rec' && settings.recView !== 'all')) ? icon('check', 18) : null),
		h('span.grow', h('span.menu-label', label), h('span.menu-sub', sub)));
	const toggle = (key, label, sub, ic, on) => h('button.menu-item', { type: 'button', role: 'menuitemcheckbox', 'aria-checked': String(on), onclick: () => set(key, !on) },
		h('span.menu-check', icon(ic, 18)), h('span.grow', h('span.menu-label', label), sub ? h('span.menu-sub', sub) : null),
		h('span.switch', { 'aria-checked': String(on), 'aria-hidden': 'true' }));
	const btn = h('button.search-more' + (open ? '.on' : ''), { type: 'button', 'aria-label': 'View options', 'aria-haspopup': 'menu', 'aria-expanded': String(open),
		onclick: () => { view.recMenu = !open; render(); } }, icon('moreV', 22));
	if (!open) return btn;
	const menu = h('div.menu-pop', { role: 'menu', 'aria-label': 'View options' },
		h('div.menu-head', 'View'),
		radio('rec', 'By recording', 'Clips under their OBS recording'),
		radio('all', 'All clips', 'One list, newest first, by day'),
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

const cssId = (s) => s.replace(/[^\w-]/g, '_');

const playTime = (ms) => { const t = Math.floor(ms / 1000); return t >= 3600 ? Math.floor(t / 3600) + ':' + pad2(Math.floor(t / 60) % 60) + ':' + pad2(t % 60) : Math.floor(t / 60) + ':' + pad2(t % 60); };

/** What is playing, by the player's key: a clip with its recording, or an AAC file. */
function playingNow(key) {
	if (key.startsWith('aac:')) return { title: fileBase(key.slice(4)) + '.m4a', sub: 'OBS recording, saved in this browser', r: null, c: null, aac: key.slice(4) };
	const r = recordings.find((x) => key.startsWith(x.file + ':'));
	const c = r && r.clips.find((x) => clipKey(r, x) === key);
	return r && c ? { title: clipName(c, r), sub: clockAt(r, c.startMs) + ' · ' + dayLabel(r.startedAt), r, c, aac: null } : { title: 'Playing', sub: '', r: null, c: null, aac: null };
}

/** Runs [step] every frame while [el] is on the page; the screen's rebuilds end it. */
function whileShown(el, step) {
	const loop = () => { if (!el.isConnected) return; step(); requestAnimationFrame(loop); };
	requestAnimationFrame(loop);
}

/**
 * The bar above the tabs while a clip or an AAC file plays: a thin progress line along its top,
 * what's playing, "Live mix lowered 80% · 0:12 / 0:45", Play/Pause and ×. Clicking the bar opens
 * the full player. The same as the app's.
 */
function miniPlayer(key) {
	const what = playingNow(key);
	const span = () => Math.max(1, player.toMs - player.fromMs);
	const done = () => Math.min(span(), Math.max(0, player.posMs() - player.fromMs));
	const fill = h('div.mini-fill');
	const line = h('div.mini-sub');
	const paint = () => {
		fill.style.transform = 'scaleX(' + done() / span() + ')';
		const t = (player.paused ? 'Paused' : 'Live mix lowered ' + settings.duckPct + '%') + ' · ' + playTime(done()) + ' / ' + playTime(span());
		if (line.textContent !== t) line.textContent = t;
	};
	paint();
	const bar = h('div.mini-player',
		h('div.mini-progress', { 'aria-hidden': 'true' }, fill),
		h('div.mini-row',
			h('button.mini-open', { type: 'button', 'aria-label': 'Open the player: ' + what.title, onclick: () => { view.fullPlayer = true; render(); } },
				h('span.mini-title', what.title), line),
			h('button.mini-play', { type: 'button', 'data-key': 'mini-play', 'aria-label': player.paused ? 'Play' : 'Pause', onclick: () => player.toggle() }, icon(player.paused ? 'play' : 'pause', 20)),
			h('button.mini-stop', { type: 'button', 'aria-label': 'Stop playing', onclick: () => player.stop() }, icon('close', 20))));
	whileShown(bar, paint);
	return bar;
}

/* ---------- the sound's picture ----------
 * Loudness per 100 ms of the saved audio between two times, for the player's and the editor's
 * pictures and the editor's pauses. Decoded once per stretch and kept for a few. */
const waves = { cache: new Map(), loading: new Set() };
function waveFor(file, from, to) {
	const key = file + ':' + from + ':' + to;
	if (waves.cache.has(key)) return waves.cache.get(key);
	if (!waves.loading.has(key)) {
		waves.loading.add(key);
		savedAudio(file, from, to).then((got) => {
			const n = Math.max(1, Math.ceil((to - from) / Trim.STEP)), env = new Float32Array(n);
			if (got) for (const p of got.pieces) {
				const ch = p.buffer.getChannelData(0), rate = p.buffer.sampleRate;
				const first = Math.floor(p.offsetS * rate), count = Math.floor(p.durS * rate), per = rate * Trim.STEP / 1000;
				for (let k = 0; k < count; k++) {
					const bin = Math.floor((p.atMs - from) / Trim.STEP + k / per);
					const v = Math.abs(ch[first + k] || 0);
					if (bin >= 0 && bin < n && v > env[bin]) env[bin] = v;
				}
			}
			waves.loading.delete(key);
			if (waves.cache.size > 6) waves.cache.delete(waves.cache.keys().next().value);
			waves.cache.set(key, got ? { env, from } : { env: null, from });
			if (view.edit || view.fullPlayer || view.sheet) render();
		});
	}
	return null;
}
/** How loud [ms] is in [w] (0..1), or null where nothing is known. */
const loudAt = (w, ms) => (w && w.env ? w.env[Math.floor((ms - w.from) / Trim.STEP)] : null);

/* The editor's waveform, read from the saved audio 10 s at a time, as the loudest sample (either
 * channel) in every 10 ms, so its peaks and pauses are the ones you hear. Kept per recording. */
const Wave = {
	BIN: 10, CHUNK: 10000,
	chunks: new Map(), tried: new Set(), scales: new Map(), running: new Set(), read: new Set(),
	/**
	 * Reads the whole of [file]'s saved sound quietly in the background, so the strip of the whole
	 * recording and every zoom show real sound, not only where you've been. Each saved piece is
	 * decoded once, the one nearest [near]() (the middle of what's on screen) first; it stops when
	 * [near] gives null (the editor closed) and picks up where it left off next time. The piece
	 * still being written is left until it's saved. [done] repaints, at most four times a second.
	 */
	async loadAll(file, near, done) {
		if (this.running.has(file)) return;
		const ctx = audio.ensure();
		if (!ctx) return;
		this.running.add(file);
		try {
			const todo = (await idb.forFile(file)).filter((sg) => !this.read.has(file + ':' + sg.startMs));
			let shown = performance.now();
			while (todo.length) {
				const mid = near();
				if (mid == null) break;
				const live = audio.segment && audio.segment.file === file ? audio.segment.startMs : Infinity;
				let at = 0;
				for (let i = 1; i < todo.length; i++) if (Math.abs(todo[i].startMs + 15000 - mid) < Math.abs(todo[at].startMs + 15000 - mid)) at = i;
				const sg = todo.splice(at, 1)[0];
				if (sg.startMs >= live) continue;
				try { this.fill(file, sg.startMs, await ctx.decodeAudioData(await sg.blob.arrayBuffer())); } catch { /* a piece that can't be decoded is skipped */ }
				this.read.add(file + ':' + sg.startMs);
				if (performance.now() - shown > 250) { shown = performance.now(); done(); }
				await new Promise((res) => setTimeout(res, 0)); // let the page breathe between pieces
			}
		} finally { this.running.delete(file); }
		done();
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
	},
	/** One bar's height for [t0]..[t1] of [file] (0..1, linear): mostly its average, with some of its loudest moment. Null if not read. */
	bar(file, t0, t1) {
		let top = 0, sum = 0, n = 0;
		for (let t = Math.max(0, Math.floor(t0)); t < t1; t += this.BIN) {
			const c = this.chunks.get(file + ':' + Math.floor(t / this.CHUNK));
			if (!c) continue;
			const v = c[Math.floor((t % this.CHUNK) / this.BIN)];
			if (v > top) top = v;
			sum += v; n++;
		}
		return n ? 0.35 * top + 0.65 * sum / n : null;
	},
	/** What the loudest bars are scaled to: nearly the loudest read, so one bang doesn't flatten the rest. */
	scale(file) {
		if (this.scales.has(file)) return this.scales.get(file);
		const all = [];
		for (const [k, c] of this.chunks) if (k.startsWith(file + ':')) for (let i = 0; i < c.length; i += 5) all.push(c[i]);
		all.sort((a, b) => a - b);
		const v = all.length ? Math.max(0.02, all[Math.floor((all.length - 1) * 0.995)]) : 1;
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

/**
 * The marks of a time ruler for [span] ms across [width] px: a label every `major` ms, at least
 * [labelPx] and [spreadPx] apart, and small marks every `minor` ms, at least [tickPx] apart.
 * kind(t): 2 for a labelled mark, 1 halfway, 0 a small one. The same as the app's Ruler.
 */
function ruler(span, width, labelPx, spreadPx, tickPx) {
	const steps = [[1000, [10, 5, 2]], [2000, [20, 10, 4, 2]], [5000, [10, 5]], [10000, [10, 5, 2]], [15000, [15, 3]], [30000, [30, 6, 3]],
		[60000, [12, 6, 4, 2]], [120000, [8, 4, 2]], [300000, [10, 5]], [600000, [10, 5, 2]], [900000, [15, 3]], [1800000, [6, 3]],
		[3600000, [12, 6, 4, 2]], [7200000, [8, 4, 2]]];
	const px = (ms) => width * ms / Math.max(1, span);
	const [major, splits] = steps.find((x) => px(x[0]) >= Math.max(labelPx, spreadPx)) || steps[steps.length - 1];
	const parts = splits.find((n) => px(major / n) >= tickPx) || 1, minor = major / parts;
	const mod = (a, b) => ((a % b) + b) % b;
	return { major, minor, kind: (t) => (mod(t, major) === 0 ? 2 : parts % 2 === 0 && mod(t, major / 2) === 0 ? 1 : 0) };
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
	g.font = '500 12px ' + getComputedStyle(document.body).fontFamily;
	const tw = g.measureText(text).width, bw = tw + 14, bh = 20, bx = Math.max(0, Math.min(w - bw, x - bw / 2));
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

/**
 * The top of both players: Mini player on the left (the sheet goes and it plays on small, as a
 * swipe down does), what's playing in the middle, Stop playing on the right.
 */
function playerTop(what, onMini, onStop) {
	return h('div.player-top',
		h('button.player-top-btn', { type: 'button', 'data-key': 'player-mini', 'aria-label': 'Mini player', title: 'Mini player', onclick: onMini }, icon('chevDown', 24)),
		h('span.player-top-what', what),
		h('button.player-top-btn', { type: 'button', 'aria-label': 'Stop playing', title: 'Stop playing', onclick: onStop }, icon('close', 22)));
}
/** What you can do with what's playing, the same in both players: tiles, each an icon over its name. */
function playerTiles(tiles) {
	return tiles.length ? h('div.player-tiles', tiles.map(([label, ic, onclick, busy]) =>
		h('button.player-tile', { type: 'button', onclick, disabled: !!busy }, h('span.player-tile-ic', icon(ic, 22)), h('span', busy ? 'Preparing…' : label)))) : null;
}
/** A sheet dragged down by its top (or the picture) goes small: [onDown] then, else it springs back. */
function dragDown(dlg, onDown) {
	let y0 = null, dy = 0, id = null;
	dlg.addEventListener('pointerdown', (e) => {
		if (e.button !== 0 || !e.target.closest('.player-top, .watch-frame, .player-art, .player-heading')) return;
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
 * The full player, built round the sound, the same as the app's. What's playing; the sound, tall
 * enough to grab anywhere (click or drag to move, with the time over the playhead while you drag;
 * arrow keys move 5 s); where you are in large figures with the time left; back and forward 5 s
 * round a large Play/Pause; how the live mix is set; then Edit and Share (Share for an AAC file)
 * and Stop.
 */
function playerSheet(key) {
	const what = playingNow(key);
	const dlg = h('dialog.sheet.player-sheet', { 'aria-labelledby': 'player-title' });
	const close = () => { view.fullPlayer = false; dlg.close(); render(); };
	const span = () => Math.max(1, player.toMs - player.fromMs);
	let scrub = null;
	const at = () => (scrub !== null ? scrub : Math.max(player.fromMs, Math.min(player.toMs, player.posMs())));
	const w = what.r ? waveFor(what.r.file, player.fromMs, player.toMs) : null;

	const canvas = h('canvas.seek-canvas', { 'aria-hidden': 'true' });
	const seek = h('div.seek-wave', { role: 'slider', tabindex: '0', 'aria-label': 'Position in ' + what.title, 'aria-valuemin': '0' }, canvas);
	const big = h('span.player-time'), left = h('span.player-left');
	const draw = () => {
		const p = canvasPen(canvas);
		const now = at(), sp = span();
		big.textContent = playTime(now - player.fromMs); big.classList.toggle('scrubbing', scrub !== null);
		left.textContent = playTime(player.toMs - now) + ' left';
		seek.setAttribute('aria-valuemax', String(Math.round(sp / 1000)));
		seek.setAttribute('aria-valuenow', String(Math.round((now - player.fromMs) / 1000)));
		seek.setAttribute('aria-valuetext', playTime(now - player.fromMs) + ' of ' + playTime(sp));
		if (!p) return;
		const { g, w: W, h: H } = p, pad = 12, inner = W - pad * 2;
		const px = pad + (now - player.fromMs) / sp * inner, top = 22, foot = H - 10, mid = (top + foot) / 2;
		if (!w || !w.env) {
			const bh = 8, y = mid - bh / 2;
			g.fillStyle = tokenColour('--control'); roundRect(g, pad, y, inner, bh, bh / 2);
			g.fillStyle = tokenColour('--blue-ink'); roundRect(g, pad, y, Math.max(bh, px - pad), bh, bh / 2);
		} else {
			const bars = Math.max(20, Math.floor(inner / 5)), bw = inner / bars, room = foot - top - 6;
			for (let k = 0; k < bars; k++) {
				const t = player.fromMs + sp * k / bars;
				const a = Math.max(0.06, Math.min(1, (loudAt(w, t) || 0.05) * 1.6));
				const x = pad + k * bw, bh = a * room;
				g.fillStyle = tokenColour(x + bw / 2 <= px ? '--blue-ink' : '--line-strong');
				roundRect(g, x + bw * 0.2, mid - bh / 2, bw * 0.6, bh, bw * 0.3);
			}
		}
		/* the playhead: one line through the sound, a grip on it only while it's being dragged */
		g.fillStyle = tokenColour('--text');
		/* through the waveform's height, or just across the bar when there's no waveform */
		if (w && w.env) g.fillRect(px - 1, top, 2, foot - top - 4); else g.fillRect(px - 1, mid - 12, 2, 24);
		if (scrub !== null) { g.beginPath(); g.arc(px, mid, 7, 0, Math.PI * 2); g.fill(); }
		if (scrub !== null) timeBubble(g, W, px, 1, playTime(now - player.fromMs));
	};
	seek.addEventListener('pointerdown', (e) => {
		if (e.button !== 0) return;
		const rect = seek.getBoundingClientRect(), pad = 12;
		const msAt = (x) => Math.round(player.fromMs + Math.max(0, Math.min(1, (x - rect.left - pad) / (rect.width - pad * 2))) * span());
		scrub = msAt(e.clientX);
		seek.setPointerCapture(e.pointerId);
		const move = (ev) => { scrub = msAt(ev.clientX); draw(); };
		const up = () => {
			seek.removeEventListener('pointermove', move); seek.removeEventListener('pointerup', up); seek.removeEventListener('pointercancel', up);
			const to = scrub; scrub = null; player.seek(to);
		};
		seek.addEventListener('pointermove', move); seek.addEventListener('pointerup', up); seek.addEventListener('pointercancel', up);
		draw(); e.preventDefault();
	});
	seek.addEventListener('keydown', (e) => {
		const d = { ArrowLeft: -5000, ArrowDown: -5000, ArrowRight: 5000, ArrowUp: 5000, PageDown: -30000, PageUp: 30000 }[e.key];
		if (e.key === 'Home') player.seek(player.fromMs); else if (e.key === 'End') player.seek(player.toMs - 1000); else if (d) player.seek(player.posMs() + d); else return;
		e.preventDefault();
	});
	whileShown(dlg, draw);

	const round = (ic, label, onclick) => h('button.player-round', { type: 'button', 'aria-label': label, onclick }, icon(ic, 28));
	const pill = (ic, label, kind, onclick) => h('button.player-pill' + (kind ? '.' + kind : ''), { type: 'button', onclick }, ic ? icon(ic, 20) : null, label);
	let main = null;
	const tiles = [];
	if (what.r && what.c) {
		const { r, c } = what;
		/* the clip has a video on the PC: carry on watching it from this moment */
		const x = state.canSendClipList ? clipVideoInfo(r, c) : null;
		const video = x && x.v && x.v.state === 'done' ? x : null;
		if (video) main = pill('video', 'Switch to video', 'primary', () => {
			const kept = timeToKept(c, player.posMs()); close(); watchVideo(r, c, video.v, video.file, kept);
		});
		/* the same four as the video player's: Edit audio, Clip to Clip Studio, Edit note, Share */
		tiles.push(['Edit audio', 'cut', () => { view.fullPlayer = false; openEditor(r, c); }]);
		tiles.push(['Clip to Clip Studio', 'film', () => { player.stop(); close(); if (video) openVideoStudio(r, c, video.v, video.file); else openStudio(r, c); }]);
		tiles.push(['Edit note', 'edit', () => { close(); view.sheet = { clip: clipKey(r, c) }; view.sheetMode = 'note'; render(); }]);
		tiles.push(['Share', 'share', async () => { view.sharing = true; render(); try { await shareClipAudio(r, c); } finally { view.sharing = false; render(); } }, view.sharing]);
	} else if (what.aac) tiles.push(['Share', 'share', () => shareAacFile(what.aac)]);
	dragDown(dlg, close);

	dlg.append(h('div.sheet-body',
		/* Mini player (×'s old job: it plays on in the bar below) and Stop playing */
		playerTop("Playing the clip's sound", close, () => { player.stop(); close(); }),
		h('div.player-heading', h('h2.card-title#player-title', { tabindex: '-1', autofocus: true }, what.title), what.sub ? h('div.small', what.sub) : null),
		h('div.player-sound', seek, h('div.player-times', big, left)),
		h('div.player-transport',
			round('back5', 'Back 5 seconds', () => player.seek(Math.max(player.fromMs, player.posMs() - 5000))),
			h('button.player-play', { type: 'button', 'data-key': 'player-play', 'aria-label': player.paused ? 'Play' : 'Pause', onclick: () => player.toggle() }, icon(player.paused ? 'play' : 'pause', 34)),
			round('fwd5', 'Forward 5 seconds', () => player.seek(Math.min(player.toMs, player.posMs() + 5000)))),
		h('div.mix-line', { role: 'status' }, icon(player.paused ? 'volUp' : 'volDown', 20),
			h('span', player.paused ? 'Paused' : 'The live mix is lowered ' + settings.duckPct + '% while this plays')),
		main ? h('div.player-pills', main) : null,
		playerTiles(tiles)));
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); close(); });
	dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
	setTimeout(() => { openModal(dlg); }, 0);
	return dlg;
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

/** Opens a clip in the full-screen editor. Whatever was playing stops, and so does listening. */
/** Save or Cancel in Edit audio: back to the clip's page it was opened from. */
function backToClip() {
	if (view.editBack) { view.sheet = { clip: view.editBack }; view.sheetMode = 'clip'; view.editBack = null; }
}
function openEditor(r, c) {
	if (player.key && player.key !== 'trim') player.stop();
	/* the editor plays the clip, so listening stops; back on Monitor it comes on again */
	if (state.listening) { audio.stop(); view.resumeListen = true; }
	const dur = r.live ? (r.session ? heardMs() : nowFileTimeMs()) : r.durationMs || 0;
	const [a, b] = Trim.centred(c.startMs, c.endMs), from = Math.round(c.startMs - (b - a) / 2);
	view.edit = { key: clipKey(r, c), start: c.startMs, end: c.endMs, skips: cleanSkips(c), cutFrom: null, active: 'start', from, to: from + b - a, head: c.startMs, ask: false };
	render();
}

/**
 * The clip editor, a page of its own so the sound gets the room, laid out as the app's:
 *
 * - The top bar: Close, the clip, Share (saves a change first, so what's shared is the clip as
 *   saved) and Save.
 * - The length, from when to when, Reset once something changed, and zoom out and in.
 * - The whole recording across the page, its length marked under it, the part shown below as a window
 *   with a handle each side: drag a handle to show more or less, the middle to move along.
 * - The sound, read from the saved audio itself: thick rounded bars, grey outside the clip and blue
 *   inside, a lighter panel behind the kept part, a plain pill on each end, and a ruler under it. The
 *   playhead is a fixed line in the middle and the sound scrolls under it as it plays; drag the sound
 *   to move through it, or tap a moment to bring it to the line. Only the pills move the ends (each
 *   settles in the nearest pause, buzzes and plays a moment there). Played from inside the clip, it
 *   stops at the clip's end. Zooming, by the buttons, two fingers or a trackpad pinch (Ctrl and the
 *   wheel), keeps the playhead in the middle.
 * - Every time counts from the start of the OBS recording that holds the clip (or from the start of
 *   the session where OBS wasn't recording), as Clip Cutter and the PC's files count.
 * - One pill, Start | End, chooses the end that −1 s, −0.1, Set here (to the playhead), +0.1 and
 *   +1 s move. Each nudge plays 3 s at that end, cut-outs left out.
 * - Cut out (the scissors): a part of the middle to leave out, from the playhead to where it's moved
 *   next (To here). Cut-outs show hatched grey, are skipped when it plays, and each has Bring back.
 *   Its row is always there, so nothing jumps when cutting starts.
 * - The play controls:
 *   Start, Back 5 s, Play, On 5 s and 3 s before the end. Keys: arrows 1 s (Shift 5 s), Space plays,
 *   Home to the start, End to 3 s before the end.
 *
 * Nothing changes until Save or Share. Close or Escape with changes asks first.
 */
/** A length or a time, only as long as it needs to be: "0:42", "12:09", "1:04:32". */
function hms(ms) {
	const x = Math.max(0, Math.floor(ms / 1000)), hh = Math.floor(x / 3600), m = Math.floor(x / 60) % 60, s = x % 60;
	const two = (n) => String(n).padStart(2, '0');
	return hh > 0 ? hh + ':' + two(m) + ':' + two(s) : m + ':' + two(s);
}
/**
 * A ruler's label at [t] ms, as short as its step [major] allows: seconds on a ruler of seconds
 * ("15s", with the clock on whole minutes), minutes on one of minutes ("20m", "1h05"), hours on one of hours.
 */
function rulerLabel(t, major) {
	const x = Math.max(0, Math.floor(t / 1000)), hh = Math.floor(x / 3600), m = Math.floor(x / 60) % 60, s = x % 60;
	if (major < 60000) return s === 0 ? hms(t) : s + 's';
	if (major < 3600000) return x === 0 ? '0:00' : m === 0 ? hh + 'h' : hh > 0 ? hh + 'h' + String(m).padStart(2, '0') : m + 'm';
	return x === 0 ? '0:00' : hh + 'h';
}

function editorPage() {
	const t = view.edit;
	const r = recordings.find((x) => t.key.startsWith(x.file + ':'));
	const c = r && r.clips.find((x) => clipKey(r, x) === t.key);
	if (!c) { view.edit = null; return null; }
	const dur = r.live ? (r.session ? heardMs() : nowFileTimeMs()) : r.durationMs || 0;
	const trimPlaying = player.key === 'trim', sounding = trimPlaying && !player.paused;
	t.skips = t.skips || [];
	const ownSkips = () => cleanSkips({ startMs: t.start, endMs: t.end }, t.skips);
	const changed = () => t.start !== c.startMs || t.end !== c.endMs || JSON.stringify(ownSkips()) !== JSON.stringify(cleanSkips(c));
	const keptNow = () => keptMs({ startMs: t.start, endMs: t.end }, t.skips);
	const copySkips = () => t.skips.map((k) => k.slice());
	/* every time in the editor counts from the start of the OBS recording that holds the clip */
	const off = obsOffset(r, c.startMs), lab = (ms) => hms(ms + off);
	/** how far into what the clip keeps [ms] is: 0 before its start, all of it after its end */
	const keptTo = (ms) => (ms <= t.start ? 0 : keptMs({ startMs: t.start, endMs: Math.min(t.end, ms) }, t.skips));
	/** the moment [ms] before the end of what the clip keeps, cut-outs left out */
	const beforeEnd = (ms) => keptToTime({ startMs: t.start, endMs: t.end, skips: t.skips }, Math.max(0, keptNow() - ms));
	/** the middle of a view [sp] wide round the playhead, kept inside the recording (the whole of it once it fits) */
	const midFor = (sp) => (dur <= 0 ? t.head : sp >= dur ? dur / 2 : Math.max(sp / 2, Math.min(dur - sp / 2, t.head)));
	/** the view follows the playhead: the line in the middle, except near the recording's ends, where the line moves instead */
	const follow = () => { const sp = t.to - t.from; t.from = Math.round(midFor(sp) - sp / 2); t.to = t.from + sp; };
	const TIMES = 40, GRAB = 22, PILL_W = 12, PILL_H = 60; // only the pill (and a finger's edge round it) grabs an end
	let dragging = null; // 'start', 'end' or 'head' while a pointer moves it
	const marks = { major: 10000, shift: 0 }; // the ruler's labelled step, as last drawn
	/* every change to the ends, to step back and forward through (Reset is one too); kept on the edit, so a redraw keeps it */
	t.past = t.past || []; t.future = t.future || [];
	/** the ends (and cut-outs) were [before] until a moment ago: remember that for Undo (nothing if they didn't change) */
	const noteChange = (before) => {
		const k = before[2] || copySkips();
		if (before[0] === t.start && before[1] === t.end && JSON.stringify(k) === JSON.stringify(t.skips)) return;
		t.past.push([before[0], before[1], k]); if (t.past.length > 100) t.past.shift();
		t.future = [];
	};
	const restoreEnds = (to, word) => {
		[t.start, t.end] = to;
		if (to[2]) t.skips = to[2].map((k) => k.slice());
		t.cutFrom = null;
		feedback.detent();
		toast(word + ' · ' + hms(keptNow()) + ', ' + lab(t.start) + ' → ' + lab(t.end));
		render();
	};
	const undo = () => { if (!t.past.length) return; t.future.push([t.start, t.end, copySkips()]); restoreEnds(t.past.pop(), 'Undone'); };
	const redo = () => { if (!t.future.length) return; t.past.push([t.start, t.end, copySkips()]); restoreEnds(t.future.pop(), 'Redone'); };
	/**
	 * Cut out: the first tap marks where the part to leave out begins (the playhead), the second
	 * (To here) where it ends, whichever way the playhead moved. The clip keeps at least a second.
	 */
	const cutHere = () => {
		if (t.cutFrom == null) {
			if (t.head <= t.start || t.head >= t.end) return;
			t.cutFrom = Math.round(t.head);
			feedback.detent();
			return render();
		}
		const a = Math.max(t.start, Math.min(t.cutFrom, t.head)), b = Math.min(t.end, Math.max(t.cutFrom, t.head));
		if (b - a < Trim.CUT_MIN) return toast('Move the playhead to where the part to leave out ends, then tap To here.');
		const before = [t.start, t.end, copySkips()];
		const next = cleanSkips({ startMs: t.start, endMs: t.end }, t.skips.concat([[a, b]]));
		if (keptMs({ startMs: t.start, endMs: t.end }, next) < Trim.MIN) return toast('That would leave almost nothing of the clip.');
		t.skips = next; t.cutFrom = null;
		noteChange(before);
		feedback.detent();
		toast('Cut out ' + hms(b - a) + ' · the clip is now ' + hms(keptNow()));
		render();
	};
	const bringBack = (k) => {
		const before = [t.start, t.end, copySkips()];
		t.skips = t.skips.filter((x) => x[0] !== k[0] || x[1] !== k[1]);
		noteChange(before);
		toast('Brought back · the clip is now ' + hms(keptNow()));
		render();
	};
	/* the sound of what's on screen, read from the saved audio (the clip first); drawn as it arrives */
	/* the whole recording's sound, read in the background, what's on screen first */
	Wave.loadAll(r.file, () => (view.edit === t ? (t.from + t.to) / 2 : null), () => { if (view.edit === t && Wave.repaint) Wave.repaint(); });

	const dlg = h('dialog.editor', { 'aria-labelledby': 'editor-title' });
	const leave = () => { if (player.key === 'trim') player.stop(); view.edit = null; backToClip(); dlg.close(); render(); };
	const askOrLeave = () => { if (changed()) { t.ask = true; render(); } else leave(); };
	/** the first or the last 3 s of what the clip keeps, as it will sound (cut-outs left out) */
	const hear = (edge) => {
		const k = ownSkips(), a = edge === 'start' ? t.start : beforeEnd(Trim.EDGE);
		const b = edge === 'start' ? keptToTime({ startMs: t.start, endMs: t.end, skips: k }, Trim.EDGE) + 1 : t.end;
		t.stopAt = null;
		player.play('trim', r.file, a, Math.min(t.end, Math.max(a + 100, b)), a, k);
	};
	const settle = (edge) => {
		const near = (ms) => { const from = Math.max(0, ms - 1000); return [Wave.env(r.file, from, ms + 1000), from]; };
		if (edge === 'start') t.start = Trim.moveStart(t.start, t.end, Trim.snap(t.start, ...near(t.start)));
		if (edge === 'end') t.end = Trim.moveEnd(t.start, t.end, Trim.snap(t.end, ...near(t.end)), dur);
		feedback.detent();
	};
	/**
	 * Plays from the playhead. From inside the clip it stops at the clip's end, with the playhead there;
	 * from there, Play starts the clip again. From outside the clip it plays on across the clip's margins
	 * and whatever is on screen; never past the recording.
	 */
	const playFromHead = () => {
		const [pf, pt] = Trim.window(t.start, t.end, dur);
		const from = Math.max(0, Math.min(pf, t.from)), far = dur > 0 ? Math.min(dur, Math.max(pt, t.to)) : Math.max(pt, t.to);
		if (Math.abs(t.head - t.end) <= 50) t.head = t.start; // stopped at the end: hear the clip again
		else if (t.head < from || t.head > far) t.head = t.start;
		const inside = t.head >= t.start && t.head < t.end;
		t.stopAt = null;
		player.play('trim', r.file, from, inside ? t.end : far, t.head, ownSkips()).then(() => { if (player.key === 'trim' && inside) t.stopAt = t.end; });
	};
	/** the playhead to [ms]: if it's playing, it plays on from there; if paused, Play starts there */
	const placeHead = (ms) => {
		t.head = Math.max(0, dur > 0 ? Math.min(dur, ms) : ms);
		if (sounding) playFromHead(); else if (trimPlaying) { t.stopAt = null; player.stop(); }
		paint();
	};
	/** shows [span] ms with the playhead in the middle */
	const zoomTo = (span) => {
		const sp = Math.round(Math.max(4000, Math.min(Math.max(4000, dur > 0 ? dur : 600000), span)));
		t.from = Math.round(midFor(sp) - sp / 2); t.to = t.from + sp;
	};
	const zoom = (factor) => { zoomTo((t.to - t.from) * factor); render(); };

	/* the top bar: Close, what's being edited, and Save (faint until something changed, then the one blue button) */
	const doSave = () => {
		const k = ownSkips();
		c.startMs = t.start; c.endMs = t.end;
		if (k.length) c.skips = k; else delete c.skips;
		r.clips.sort((a, b) => a.startMs - b.startMs); saveRecordings();
	};
	const save = h('button.btn.primary.editor-save', { type: 'button', onclick: () => {
		player.stop(); doSave(); view.edit = null; backToClip(); toast('Clip saved · ' + hms(keptNow())); render();
	} }, 'Save');
	const top = h('div.editor-top',
		h('button.editor-icon', { type: 'button', 'aria-label': 'Close the editor', onclick: askOrLeave }, icon('close', 24)),
		h('div.grow', h('div.small.editor-kind', 'Edit audio'), h('h2.card-title.editor-name#editor-title', { tabindex: '-1', autofocus: true }, clipName(c, r))),
		save);
	/* the tools, floating under the whole recording: Undo, Redo, Reset, then the zoom */
	const reset = h('button.editor-icon', { type: 'button', 'aria-label': 'Reset: put both ends and any cut-outs back', title: 'Reset', onclick: () => { const b = [t.start, t.end, copySkips()]; t.start = c.startMs; t.end = c.endMs; t.skips = cleanSkips(c); t.cutFrom = null; noteChange(b); render(); } }, icon('restore', 22));
	const cutting = t.cutFrom != null;
	const cutBtn = h('button.cut-pill' + (cutting ? '.on' : ''), { type: 'button', 'data-key': 'cut', 'aria-pressed': String(cutting), disabled: !cutting && (t.head <= t.start || t.head >= t.end),
		'aria-label': cutting ? 'To here: end the part to leave out at the playhead' : 'Cut out: leave out a part of the middle, starting at the playhead',
		onclick: cutHere }, icon(cutting ? 'check' : 'cut', 20), h('span', cutting ? 'To here' : 'Cut out'));
	const zoomIn = h('button.editor-icon', { type: 'button', 'aria-label': 'Zoom in', title: 'Zoom in', disabled: t.to - t.from <= 4000, onclick: () => zoom(0.5) }, icon('zoomIn', 22));
	/* one bar across the page: Undo, Redo, Reset on the left, Cut out in the middle, the zoom on the right */
	const tools = h('div.editor-tools', h('div.tool-bar',
		h('div.tool-group',
			h('button.editor-icon', { type: 'button', 'aria-label': 'Undo', title: 'Undo (Ctrl+Z)', disabled: !t.past.length, onclick: undo }, icon('undo', 22)),
			h('button.editor-icon', { type: 'button', 'aria-label': 'Redo', title: 'Redo (Ctrl+Shift+Z)', disabled: !t.future.length, onclick: redo }, icon('redo', 22)),
			reset),
		cutBtn,
		h('div.tool-group',
			h('button.editor-icon', { type: 'button', 'data-key': 'zoom-out', 'aria-label': 'Zoom out. Showing ' + hms(t.to - t.from), title: 'Zoom out', disabled: dur > 0 && t.to - t.from >= dur, onclick: () => zoom(2) }, icon('zoomOut', 22)),
			zoomIn)));

	/* while cutting: where it began, with To here and Cancel; otherwise each cut-out, with Bring back,
	 * or a word on the scissors. The row is always there, so the sound doesn't jump when cutting starts. */
	const cutHint = h('span.small.cut-hint');
	const cutRow = cutting
		? h('div.cut-row', { role: 'status' },
			h('div.cut-bar', { 'aria-label': 'Cutting a part out' }, h('span.grow', 'From ' + lab(t.cutFrom)),
				h('button.btn.tonal.small-btn', { type: 'button', onclick: cutHere }, icon('check', 16), 'To here'),
				h('button.btn.text.small-btn', { type: 'button', onclick: () => { t.cutFrom = null; render(); } }, 'Cancel')))
		: ownSkips().length
			? h('div.cut-row', { role: 'group', 'aria-label': 'Parts cut out' }, ownSkips().map((k) =>
				h('button.cut-chip', { type: 'button', 'aria-label': 'Bring back the ' + hms(k[1] - k[0]) + ' cut out at ' + lab(k[0]), onclick: () => bringBack(k) },
					h('span', lab(k[0]) + ' · ' + hms(k[1] - k[0]) + ' cut'), h('span.cut-back', 'Bring back'))))
			: h('div.cut-row', cutHint);
	/* where the playhead is, always, even outside the clip: its time in the recording and where that
	 * is from the clip; beside it, how long the clip is now and what it was (or where it runs) */
	const headT = h('b.ed-head'), whereT = h('span.ed-where'), lenT = h('b.ed-len'), lenLabel = h('span.ed-was');
	const lenLine = h('div.ed-header',
		h('div.ed-hcol', h('small', 'Playhead'), headT, whereT),
		h('div.ed-hcol.end', h('small', 'Clip'), lenT, lenLabel));

	/* the whole recording across the page, its length marked under it: the clip, the playhead, and the
	 * part shown below as a window with a handle each side (drag one to show more or less, the middle
	 * to move along, or tap elsewhere to move the window there) */
	const total = () => Math.max(dur, t.end, 1);
	const STRIP = 36, BR = 22, HANDLE_ZONE = 18, MIN_W = 40; // BR: room above the strip for the bracket over the clip
	const over = h('canvas.editor-canvas', { 'aria-hidden': 'true' });
	const overview = h('div.editor-overview', { role: 'group', tabindex: '0' }, over);
	/** where the window is drawn: at least MIN_W wide, so its handles can be held */
	const shown = (W) => {
		const T = total();
		let a = Math.max(0, t.from) / T * W, b = Math.min(T, t.to) / T * W;
		if (b - a < MIN_W) { const c = (a + b) / 2; a = Math.max(0, Math.min(W - MIN_W, c - MIN_W / 2)); b = a + MIN_W; }
		return [a, b];
	};
	const drawOver = () => {
		const p = canvasPen(over);
		if (!p) return;
		const { g, w: W, h: H } = p, T = total(), x = (ms) => ms / T * W;
		const font = getComputedStyle(document.body).fontFamily;
		const [vx, vx2] = shown(W);
		/* the strip, and the part shown below as a faint panel with a short grip each side */
		g.fillStyle = tokenColour('--surface'); roundRect(g, 0, BR, W, STRIP, 12);
		g.fillStyle = 'rgba(255,255,255,.07)'; roundRect(g, vx, BR, vx2 - vx, STRIP, 10);
		/* the sound where it's been read, otherwise a line: the clip lit, the part shown grey, the rest fainter */
		const bars = Math.max(20, Math.floor(W / 4)), bw = W / bars, sc = Wave.scale(r.file);
		for (let k = 0; k < bars; k++) {
			const t0 = T * k / bars, t1 = T * (k + 1) / bars, v = Wave.bar(r.file, t0, t1), m = (t0 + t1) / 2;
			const hh = v == null ? 2 : Math.max(2, Math.min(1, v / sc) * STRIP * 0.72);
			const lit = m >= t.start && m <= t.end && !t.skips.some(([a, b]) => m >= a && m <= b);
			g.fillStyle = tokenColour(lit ? '--blue' : '--waveform');
			g.globalAlpha = lit || (m >= t.from && m <= t.to) ? 1 : 0.55;
			roundRect(g, k * bw + bw * 0.25, BR + (STRIP - hh) / 2, bw * 0.5, hh, bw * 0.25);
		}
		g.globalAlpha = 0.7; g.fillStyle = tokenColour('--text-2');
		for (const hx of [vx + 4, vx2 - 4]) roundRect(g, hx - 1.5, BR + (STRIP - 14) / 2, 3, 14, 1.5);
		g.globalAlpha = 1;
		/* a bracket over the clip, with a dot on the end the keys move */
		const bx0 = x(t.start), bx1 = Math.max(x(t.end), bx0 + 4), by = BR - 6, bt = by - 8;
		g.strokeStyle = tokenColour('--blue'); g.lineWidth = 2; g.lineJoin = 'round'; g.lineCap = 'round';
		g.beginPath(); g.moveTo(bx0, by); g.lineTo(bx0, bt); g.lineTo(bx1, bt); g.lineTo(bx1, by); g.stroke();
		const dot = t.active === 'end' ? bx1 : bx0;
		g.fillStyle = tokenColour('--blue'); g.globalAlpha = 0.25; g.beginPath(); g.arc(dot, bt, 10, 0, 2 * Math.PI); g.fill();
		g.globalAlpha = 1; g.beginPath(); g.arc(dot, bt, 6, 0, 2 * Math.PI); g.fill();
		g.fillStyle = tokenColour('--tertiary'); g.fillRect(x(t.head) - 1, BR, 2, STRIP);
		/* the ruler: the session's length from 00:00:00, the end marked with its whole length (the
		 * sound's ruler below counts from the OBS recording instead) */
		g.font = '11px ' + font; g.textBaseline = 'top';
		const endLabel = hms(T), endW = g.measureText(endLabel).width;
		const rl = ruler(T, W, g.measureText('1:04:00').width + 18, W / 5, 5), y0 = BR + STRIP + 4;
		const ink = tokenColour('--text-2');
		for (let at = 0; at <= T; at += rl.minor) {
			const kind = rl.kind(at), len = kind === 2 ? 7 : kind === 1 ? 5 : 3, mx = Math.min(W - 1, x(at));
			g.globalAlpha = kind === 2 ? 1 : 0.5; g.fillStyle = ink; g.fillRect(mx, y0, 1, len); g.globalAlpha = 1;
			if (kind === 2) {
				const label = rulerLabel(at, rl.major), lw = g.measureText(label).width, lx = Math.max(0, mx - lw / 2);
				if (lx + lw < W - endW - 8) g.fillText(label, lx, y0 + 9);
			}
		}
		g.fillStyle = ink; g.fillRect(W - 1, y0, 1, 7); g.fillText(endLabel, W - endW, y0 + 9);
	};
	let overGrab = null;
	overview.addEventListener('pointerdown', (e) => {
		if (e.pointerType === 'mouse' && e.button !== 0) return;
		overview.setPointerCapture(e.pointerId);
		const rect = overview.getBoundingClientRect(), W = rect.width, T = total(), x0 = e.clientX - rect.left;
		const at = (cx) => Math.round(Math.max(0, Math.min(1, (cx - rect.left) / W)) * T);
		const [a, b] = shown(W), span = t.to - t.from;
		const panTo = (first) => { const f = span >= T ? -Math.round((span - T) / 2) : Math.max(0, Math.min(T - span, first)); t.from = f; t.to = f + span; };
		let mode = Math.abs(x0 - a) <= HANDLE_ZONE && (x0 < (a + b) / 2 || Math.abs(x0 - a) < Math.abs(x0 - b)) ? 'left'
			: Math.abs(x0 - b) <= HANDLE_ZONE ? 'right' : x0 > a && x0 < b ? 'pan' : 'jump';
		if (mode === 'jump') { panTo(at(e.clientX) - span / 2); mode = 'pan'; }
		overGrab = { mode, at, panTo, grabbed: at(e.clientX) - t.from, T };
		paint(); e.preventDefault();
	});
	overview.addEventListener('pointermove', (e) => {
		if (!overGrab || !overview.hasPointerCapture(e.pointerId)) return;
		const ms = overGrab.at(e.clientX);
		if (overGrab.mode === 'left') t.from = Math.max(0, Math.min(t.to - 4000, ms));
		else if (overGrab.mode === 'right') t.to = Math.max(t.from + 4000, Math.min(Math.max(overGrab.T, t.from + 4000), ms));
		else overGrab.panTo(ms - overGrab.grabbed);
		/* the playhead is the middle of what's shown */
		t.head = Math.max(0, Math.round((t.from + t.to) / 2));
		paint();
	});
	const overLift = () => { if (overGrab) { overGrab = null; placeHead(t.head); render(); } };
	overview.addEventListener('pointerup', overLift);
	overview.addEventListener('pointercancel', overLift);
	overview.addEventListener('keydown', (e) => {
		const d = { ArrowLeft: -1, ArrowRight: 1 }[e.key];
		if (!d) return;
		e.preventDefault();
		const sp = t.to - t.from, T = total(), f = Math.max(0, Math.min(Math.max(0, T - sp), t.from + d * sp / 4));
		t.from = Math.round(f); t.to = t.from + sp; placeHead(Math.round(f + sp / 2)); render();
	});
	const overviewRow = h('div.ed-over-card', overview);

	/* the sound: as tall as the screen allows */
	const canvas = h('canvas.editor-canvas', { 'aria-hidden': 'true' });
	const sound = h('div.editor-sound', { tabindex: '0', role: 'group' }, canvas);
	const draw = () => {
		const p = canvasPen(canvas);
		if (!p) return;
		const { g, w: W, h: H } = p, sp = Math.max(1, t.to - t.from);
		const xAt = (ms) => (ms - t.from) / sp * W;
		const sx = xAt(t.start), ex = xAt(t.end);
		/* the sound sits above the times; the playhead runs its full height, the kept part's panel a
		 * little inside that, and the bars inside the panel */
		const top = 20, bottom = H - TIMES - 4, mid = (top + bottom) / 2, inset = 10;
		g.fillStyle = tokenColour('--panel'); roundRect(g, sx, top + inset, Math.max(0, ex - sx), bottom - top - 2 * inset, 24);
		/* thick bars with round ends, mirrored about the middle: the saved audio itself, to scale, so
		 * pauses are low and words tall (a faint stub where it hasn't been read yet) */
		const pitch = 7, bw = 3.5, maxH = (bottom - top - 2 * inset) * 0.92, sc = Wave.scale(r.file);
		const bars = Math.max(12, Math.floor(W / pitch)), step = W / bars;
		g.lineCap = 'round'; g.lineWidth = bw;
		for (let k = 0; k < bars; k++) {
			const t0 = t.from + sp * k / bars, t1 = t.from + sp * (k + 1) / bars;
			if (t1 <= 0 || (dur > 0 && t0 >= dur)) continue; // past the ends of the recording: no sound
			const v = Wave.bar(r.file, t0, t1), a = v == null ? 0.08 : Math.min(1, v / sc);
			const bh = Math.max(bw, a * maxH), cx = k * step + step / 2;
			const m = (t0 + t1) / 2, kept = m >= t.start && m <= t.end && !t.skips.some(([a, b]) => m >= a && m <= b);
			g.strokeStyle = tokenColour(kept ? '--blue' : '--waveform');
			g.beginPath(); g.moveTo(cx, mid - bh / 2 + bw / 2); g.lineTo(cx, mid + bh / 2 - bw / 2); g.stroke();
		}
		/* the cut-outs, hatched grey over the sound; the one being marked, red from where it began to the playhead */
		const region = (a, b, colour, hatch) => {
			const x0 = Math.max(0, xAt(a)), x1 = Math.min(W, xAt(b));
			if (x1 <= x0) return;
			g.save();
			g.beginPath(); g.rect(x0, top + inset, x1 - x0, bottom - top - 2 * inset); g.clip();
			g.fillStyle = colour; g.globalAlpha = 0.22; g.fillRect(x0, top + inset, x1 - x0, bottom - top - 2 * inset);
			if (hatch) {
				g.globalAlpha = 0.5; g.strokeStyle = colour; g.lineWidth = 1.5;
				for (let hx = x0 - (bottom - top); hx < x1; hx += 10) { g.beginPath(); g.moveTo(hx, bottom - inset); g.lineTo(hx + (bottom - top), top + inset); g.stroke(); }
			}
			g.restore();
		};
		for (const [a, b] of ownSkips()) region(a, b, tokenColour('--text-2'), true);
		if (t.cutFrom != null) region(Math.min(t.cutFrom, t.head), Math.max(t.cutFrom, t.head), tokenColour('--rec'), false);
		/* the ruler: a mark at every small step, a longer one halfway, and the longest with its clock time
		 * (on round times of day); a time that wouldn't fit whole at an edge is left out */
		g.font = '12px ' + getComputedStyle(document.body).fontFamily; g.textBaseline = 'top';
		/* labels as close as they fit, each only as long as the step needs ("15s", "20m", "1h"): zoom in and the times get finer */
		const fullW = g.measureText('1:04:30').width;
		const rl = ruler(sp, W, fullW + 20, 0, 6);
		const mod = (a, b) => ((a % b) + b) % b;
		marks.major = rl.major; marks.shift = mod(off, rl.major);
		const shift = mod(off, rl.minor), clockShift = mod(off, rl.major);
		const y0 = H - TIMES + 2, ink = tokenColour('--text-2');
		g.fillStyle = ink;
		for (let at = Math.floor((t.from + shift) / rl.minor) * rl.minor - shift; at <= t.to; at += rl.minor) {
			if (at < t.from || at < 0 || at + off < 0 || (dur > 0 && at > dur)) continue;
			const kind = rl.kind(at + clockShift), mx = xAt(at);
			g.globalAlpha = kind === 2 ? 1 : 0.55;
			g.fillRect(mx - (kind === 2 ? 0.75 : 0.5), y0, kind === 2 ? 1.5 : 1, kind === 2 ? 10 : kind === 1 ? 7 : 4);
			g.globalAlpha = 1;
			if (kind !== 2) continue;
			/* a label with the clock in it (a whole minute or hour) stands out; the rest are quieter */
			const label = rulerLabel(at + off, rl.major), strong = label.includes(':') || label.endsWith('h');
			const lw = g.measureText(label).width, lx = mx - lw / 2;
			g.fillStyle = strong ? tokenColour('--text') : ink;
			if (lx >= 6 && lx + lw <= W - 6) g.fillText(label, lx, y0 + 12);
			g.fillStyle = ink;
		}
		/* the playhead: a thin line with round ends, the full height of the sound */
		if (t.head >= t.from && t.head <= t.to) {
			const px = xAt(t.head);
			g.strokeStyle = tokenColour('--tertiary'); g.lineWidth = 3;
			g.beginPath(); g.moveTo(px, top + 1.5); g.lineTo(px, bottom - 1.5); g.stroke();
		}
		/* the two ends, over the playhead so it never hides one: a plain pill on each edge of the kept
		 * part with a small grip; the one the buttons below move is ringed, the other fainter */
		for (const [x, which] of [[sx, 'start'], [ex, 'end']]) {
			if (x < -PILL_W || x > W + PILL_W) continue;
			const on = t.active === which || dragging === which;
			g.globalAlpha = on ? 1 : 0.5;
			g.fillStyle = tokenColour('--blue'); roundRect(g, x - PILL_W / 2, mid - PILL_H / 2, PILL_W, PILL_H, PILL_W / 2);
			g.fillStyle = tokenColour('--on-blue');
			for (const gx of [-1.75, 1.75]) roundRect(g, x + gx - 0.75, mid - 8, 1.5, 16, 0.75);
			g.globalAlpha = 1;
			if (on) {
				g.strokeStyle = tokenColour('--blue'); g.lineWidth = 1.5; g.globalAlpha = 0.6;
				g.beginPath(); if (g.roundRect) g.roundRect(x - PILL_W / 2 - 3.5, mid - PILL_H / 2 - 3.5, PILL_W + 7, PILL_H + 7, PILL_W / 2 + 3.5); g.stroke();
				g.globalAlpha = 1;
			}
		}
		/* while dragging, the time in a white pill over the times */
		const by = H - TIMES + 10;
		if (dragging === 'start') timeBubble(g, W, sx, by, 'Start ' + lab(t.start));
		else if (dragging === 'end') timeBubble(g, W, ex, by, 'End ' + lab(t.end));
		else if (dragging === 'head') timeBubble(g, W, xAt(t.head), by, lab(t.head));
	};

	/* Start | End: one pill to choose the end the row under it moves (it doesn't move the playhead) */
	const which = t.active;
	const endSeg = (w, label) => {
		const time = h('b');
		const el = h('button.end-seg' + (which === w ? '.on' : ''), { type: 'button', 'data-key': 'end-' + w, 'aria-pressed': String(which === w),
			onclick: () => { if (t.active !== w) { t.active = w; feedback.detent(); render(); } } }, h('small', label), time);
		return { el, time };
	};
	const segS = endSeg('start', 'Start'), segE = endSeg('end', 'End');
	const endSwitch = h('div.end-switch', { role: 'group', 'aria-label': 'The end the buttons move' }, segS.el, segE.el);
	const nudge = (d) => { const b = [t.start, t.end]; if (which === 'start') t.start = Trim.moveStart(t.start, t.end, t.start + d); else t.end = Trim.moveEnd(t.start, t.end, t.end + d, dur); noteChange(b); hear(which); render(); };
	const pill = (text, label, d, cls = '') => h('button.nudge' + cls, { type: 'button', 'aria-label': label, onclick: () => nudge(d) }, text);
	const here = h('button.nudge.main', { type: 'button', 'data-key': 'set-here', 'aria-label': 'Move the ' + which + ' to the playhead', onclick: () => {
		const b = [t.start, t.end];
		if (which === 'start') t.start = Trim.moveStart(t.start, t.end, t.head); else t.end = Trim.moveEnd(t.start, t.end, t.head, dur);
		noteChange(b); render();
		feedback.detent(); paint();
	} }, 'Set here');
	const endRow = h('div.end-pills#end-panel', { role: 'group', 'aria-label': 'Move the ' + which },
		pill('−1 s', 'Move the ' + which + ' 1 second earlier', -1000, '.first'),
		pill('−0.1', 'Move the ' + which + ' a tenth of a second earlier', -100),
		here,
		pill('+0.1', 'Move the ' + which + ' a tenth of a second later', 100),
		pill('+1 s', 'Move the ' + which + ' 1 second later', 1000, '.last'));
	const endCard = h('div.end-card', endSwitch, endRow);


	const paint = () => {
		follow();
		const ch = changed(), kept = keptNow();
		lenT.textContent = hms(kept);
		lenLabel.textContent = ch ? 'was ' + hms(keptMs(c)) : lab(t.start) + ' – ' + lab(t.end);
		save.disabled = !ch; reset.disabled = !ch;
		segS.time.textContent = lab(t.start); segE.time.textContent = lab(t.end);
		here.disabled = which === 'start' ? t.head > t.end - Trim.MIN : t.head < t.start + Trim.MIN;
		const inClip = t.head > t.start && t.head < t.end;
		if (!cutting) cutBtn.disabled = !inClip;
		cutHint.textContent = inClip ? 'Tap the scissors to cut a part out of the middle.' : 'Move the playhead into the clip to cut a part out.';
		if (cutting) cutRow.querySelector('.grow').textContent = 'From ' + lab(t.cutFrom) + ' · ' + hms(Math.abs(t.head - t.cutFrom));
		const at = keptTo(t.head);
		const outside = t.head < t.start || t.head > t.end;
		headT.textContent = lab(t.head); headT.classList.toggle('out', outside);
		whereT.textContent = t.head < t.start ? hms(t.start - t.head) + ' before the clip' : t.head > t.end ? hms(t.head - t.end) + ' after the clip'
			: hms(Math.min(at, kept)) + ' of ' + hms(kept) + ' into the clip';
		sound.setAttribute('aria-label', 'Clip editor. Keeps ' + lab(t.start) + ' to ' + lab(t.end) + ', ' + hms(kept) +
			'. Playhead at ' + lab(t.head) + ', ' + hms(at) + ' into the clip. Arrow keys move the playhead; use the buttons below to move the ends.');
		overview.setAttribute('aria-label', 'Whole recording, ' + hms(total()) + '. Showing ' + hms(Math.max(0, t.from)) + ' to ' + hms(Math.min(total(), t.to)) +
			'. Drag the window’s handles to show more or less, or its middle to move along; arrow keys move it.');
		draw(); drawOver();
	};
	Wave.repaint = paint; // sound read later is drawn by the editor on screen now

	/* one pointer: a pill moves its end; anywhere else (the sound or the ruler) drags the sound under
	 * the playhead's line, and a tap brings that moment to the line. Two pointers: pinch to zoom, keeping the kept part in the middle; what the first had moved goes back. */
	const pointers = new Map();
	let gesture = null;
	sound.addEventListener('pointerdown', (e) => {
		if (e.pointerType === 'mouse' && e.button !== 0) return;
		sound.setPointerCapture(e.pointerId);
		pointers.set(e.pointerId, e.clientX);
		const rect = sound.getBoundingClientRect();
		if (pointers.size === 2) {
			/* a second finger: this is a zoom */
			if (gesture && gesture.moved && gesture.target !== 'head') { t.start = gesture.s0; t.end = gesture.e0; }
			const [a, b] = [...pointers.values()];
			dragging = null;
			gesture = { target: 'zoom', gap: Math.max(1, Math.abs(a - b)), span: t.to - t.from };
			paint(); e.preventDefault(); return;
		}
		if (pointers.size > 2) return;
		const sp = t.to - t.from, x0 = e.clientX - rect.left;
		const sx = (t.start - t.from) / sp * rect.width, ex = (t.end - t.from) / sp * rect.width;
		let target;
		const soundMid = (20 + rect.height - TIMES - 4) / 2, y = e.clientY - rect.top;
		/* only a pill moves its end; the line of the kept part above and below it moves the playhead */
		if (Math.abs(y - soundMid) > PILL_H / 2 + 8) target = 'head';
		else if (Math.abs(x0 - sx) <= GRAB && Math.abs(x0 - sx) <= Math.abs(x0 - ex)) target = 'start';
		else if (Math.abs(x0 - ex) <= GRAB) target = 'end';
		else target = 'head';
		gesture = { target, x0, s0: t.start, e0: t.end, moved: false, rect, sp, from: t.from };
		/* near an end of the recording the view can't move: there the line follows the finger instead */
		gesture.atEdge = Math.abs((t.from + t.to) / 2 - t.head) > sp / 50;
		if (target === 'start' || target === 'end') { t.active = target; dragging = target; if (sounding) player.stop(); }
		if (target === 'head') { gesture.h0 = t.head; dragging = 'head'; }
		paint(); e.preventDefault();
	});
	sound.addEventListener('pointermove', (e) => {
		if (!gesture || !pointers.has(e.pointerId)) return;
		pointers.set(e.pointerId, e.clientX);
		if (gesture.target === 'zoom') {
			if (pointers.size < 2) return;
			const [a, b] = [...pointers.values()];
			zoomTo(gesture.span * gesture.gap / Math.max(1, Math.abs(a - b)));
			draw(); drawOver(); return;
		}
		const x = e.clientX - gesture.rect.left;
		if (Math.abs(x - gesture.x0) > 4) gesture.moved = true;
		if (!gesture.moved && gesture.target !== 'head') return;
		const msAt = (px) => Math.round(gesture.from + Math.max(0, Math.min(1, px / gesture.rect.width)) * gesture.sp);
		if (gesture.target === 'start') t.start = Trim.moveStart(t.start, t.end, msAt(x));
		else if (gesture.target === 'end') t.end = Trim.moveEnd(t.start, t.end, msAt(x), dur);
		else if (gesture.target === 'head') {
			/* the sound follows the finger: drag it left to go on, right to go back */
			const to = gesture.atEdge ? msAt(x) : Math.round(gesture.h0 - (x - gesture.x0) / gesture.rect.width * gesture.sp);
			t.head = Math.max(0, dur > 0 ? Math.min(dur, to) : to);
			/* past a labelled mark of the ruler: a light tick */
			const m = Math.floor((t.head + marks.shift) / marks.major);
			if (gesture.mark != null && m !== gesture.mark) feedback.mark();
			gesture.mark = m;
		}
		paint();
	});
	const lift = (e) => {
		if (!pointers.has(e.pointerId)) return;
		pointers.delete(e.pointerId);
		if (!gesture) return;
		if (gesture.target === 'zoom') { if (pointers.size === 0) { gesture = null; render(); } return; }
		const g0 = gesture; gesture = null; dragging = null;
		if (e.type === 'pointercancel') { paint(); return; }
		if ((g0.target === 'start' || g0.target === 'end') && g0.moved) { settle(g0.target); noteChange([g0.s0, g0.e0]); hear(g0.target); render(); return; }
		if (g0.target === 'head') {
			/* a tap: that moment comes to the line */
			if (!g0.moved) t.head = Math.max(0, Math.round(g0.from + Math.max(0, Math.min(1, g0.x0 / g0.rect.width)) * g0.sp));
			placeHead(dur > 0 ? Math.min(dur, t.head) : t.head);
		}
		paint();
	};
	sound.addEventListener('pointerup', lift);
	sound.addEventListener('pointercancel', lift);
	/* a trackpad pinch arrives as the wheel with Ctrl held */
	sound.addEventListener('wheel', (e) => {
		if (!e.ctrlKey) return;
		e.preventDefault();
		zoomTo((t.to - t.from) * Math.exp(e.deltaY * 0.01));
		draw(); drawOver();
		clearTimeout(sound.wheelEnd); sound.wheelEnd = setTimeout(render, 250);
	}, { passive: false });
	dlg.addEventListener('keydown', (e) => {
		if (!(e.ctrlKey || e.metaKey) || e.key.toLowerCase() !== 'z' && e.key.toLowerCase() !== 'y') return;
		e.preventDefault();
		if (e.key.toLowerCase() === 'y' || e.shiftKey) redo(); else undo();
	});
	sound.addEventListener('keydown', (e) => {
		const d = { ArrowLeft: -1000, ArrowRight: 1000 }[e.key];
		if (d) { e.preventDefault(); placeHead(t.head + d * (e.shiftKey ? 5 : 1)); }
		else if (e.key === 'Home') { e.preventDefault(); placeHead(t.start); }
		else if (e.key === 'End') { e.preventDefault(); placeHead(beforeEnd(3000)); }
		else if (e.key === ' ') { e.preventDefault(); if (sounding) player.pause(); else if (trimPlaying) player.resume(); else playFromHead(); }
	});

	/* the playhead follows the sound while it plays, and the view pages along to keep it in sight */
	whileShown(dlg, () => {
		/* played from inside the clip, it stopped at the clip's end: the playhead stays exactly there */
		if (player.key !== 'trim' && t.stopAt != null) { t.head = t.stopAt; t.stopAt = null; render(); return; }
		if (player.key !== 'trim' || player.paused || gesture) return;
		t.head = player.posMs(); // the sound scrolls under the line
		paint();
	});

	/* play controls, at the bottom where the thumb is, each with its name under it */
	const round = (ic, label, name, onclick) => h('button.ed-tb', { type: 'button', 'aria-label': label, onclick }, h('span.transport-icon', icon(ic, 24)), h('small', name));
	const transport = h('div.editor-transport',
		round('first', 'Playhead to the start of the clip', 'Start', () => placeHead(t.start)),
		round('back5', 'Back 5 seconds', 'Back 5 s', () => placeHead(Math.max(0, t.head - 5000))),
		h('button.ed-tb.play', { type: 'button', 'data-key': 'editor-play', 'aria-label': sounding ? 'Pause' : 'Play from the playhead',
			onclick: () => (sounding ? player.pause() : trimPlaying ? player.resume() : playFromHead()) }, h('span.editor-play', icon(sounding ? 'pause' : 'play', 30)), h('small', sounding ? 'Pause' : 'Play')),
		round('fwd5', 'On 5 seconds', 'On 5 s', () => placeHead(dur > 0 ? Math.min(dur, t.head + 5000) : t.head + 5000)),
		/* a few seconds before the end, to hear how it ends */
		round('last', 'Playhead to 3 seconds before the end', '3 s before the end', () => placeHead(beforeEnd(3000))));
	const keys = h('div.ed-keys', { 'aria-hidden': 'true' }, h('kbd', 'Space'), ' play · ', h('kbd', '←'), ' ', h('kbd', '→'), ' 1 s · ', h('kbd', 'Shift'), ' 5 s', h('br'),
		h('kbd', 'Home'), ' start · ', h('kbd', 'End'), ' 3 s before the end');

	dlg.append(h('div.editor-col', top,
		h('div.editor-body', lenLine, overviewRow, tools, cutRow, sound, endCard),
		h('div.ed-bottom', transport, keys)));

	let ask = null;
	if (t.ask) {
		ask = h('dialog.confirm', { 'aria-labelledby': 'discard-title' },
			h('h2.card-title#discard-title', 'Discard your changes?'),
			h('p', 'The clip stays as it was: ' + hms(keptMs(c)) + ', from ' + lab(c.startMs) + '.'),
			h('div.row.end',
				h('button.btn.text', { type: 'button', onclick: () => { t.ask = false; render(); } }, 'Keep editing'),
				h('button.btn.text.danger-text', { type: 'button', onclick: () => { t.ask = false; leave(); } }, 'Discard')));
		ask.addEventListener('cancel', (e) => { e.preventDefault(); t.ask = false; render(); });
		dlg.append(ask);
	}
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); if (!t.ask) askOrLeave(); });
	setTimeout(() => {
		openModal(dlg);
		/* the question goes over the editor, so it opens after it */
		openModal(ask);
		paint();
	}, 0);
	return dlg;
}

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
		tall: { label: '9:16', hint: 'Status, Stories, Reels and Shorts', full: [1080, 1920, 8e6], small: [720, 1280, 1.5e6] },
		square: { label: '1:1', hint: 'A post in a feed or a group chat', full: [1080, 1080, 6e6], small: [720, 720, 1.1e6] },
		wide: { label: '16:9', hint: 'YouTube, a TV or a computer screen', full: [1920, 1080, 8e6], small: [1280, 720, 1.5e6] },
		classic: { label: '4:3', hint: 'An older TV or a projector screen', full: [1440, 1080, 7e6], small: [960, 720, 1.3e6] },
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
	cats: [['canvas', 'Canvas', 'aspect'], ['trim', 'Trim', 'cut'], ['picture', 'Picture and video', 'photo'], ['sound', 'Sound', 'music'], ['words', 'Words', 'text'], ['thumbnail', 'Thumbnail', 'cover'], ['export', 'Export', 'export']],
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
 * What to add to a moment of an entry to count it from the start of the OBS recording that holds
 * it, as the editor does; 0 where OBS wasn't recording (it then counts from the session's start).
 */
function obsOffset(r, ms) {
	for (const x of obsSpans(withOpen(r))) if (ms >= x.fromMs && ms < x.toMs) return x.fileStartMs - x.fromMs;
	return 0;
}
/** A moment of an entry in the OBS recording that holds it: [file, time in the file], or null. */
function toObsFile(r, ms) {
	for (const x of obsSpans(withOpen(r))) if (ms >= x.fromMs && ms < x.toMs) return [x.file, x.fileStartMs + ms - x.fromMs];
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

/** Opens Clip Studio for a clip saved in this browser. */
async function openStudio(r, c, cat) {
	if (document.querySelector('dialog.studio')) return;
	const sound = await clipSound(r, c);
	if (!sound) return toast('No audio saved in this browser for this clip. Listen in this browser while it is recorded to keep it.');
	if (sound.ms < 1000) return toast('This clip is too short to make a video.');
	player.stop();
	studioDialog(r, c, sound, cat).showModal();
}

function studioDialog(r, c, sound, cat) {
	const ac = new (window.AudioContext || window.webkitAudioContext)();
	/* the clip's sound as the video uses it: the parts cut out here left out ([cur]); the clip itself stays as it is */
	let cur = sound, soundBuf = null, allPeaks = null;
	const d = new Date(r.startedAt || Date.now());
	const note = (c.note || '').trim();
	const S = {
		photos: [], sel: -1, shape: 'tall', wa: false, fill: true, zoom: true, between: 'dissolve',
		music: null, from: 0, to: sound.ms, t: 0, playing: false, pps: 0,
		name: Studio.fileName((note || clipName(c, r)) + ' ' + d.getDate() + ' ' + d.toLocaleString('en-GB', { month: 'short' })),
		sheet: null, exporting: null, made: null, fetching: false,
		/* five layers to start with, top to bottom; the note as words for the first 4 seconds */
		layers: ['words', 'photos', 'video', 'vsound', 'music'].map((kind, i) => ({ id: i + 1, kind })), nextId: 100,
		words: note ? [{ id: 50, text: note, from: 0, to: Math.min(4000, sound.ms), layer: 1 }] : [],
		selW: null, selL: null, cat: cat || 'picture', thumb: null, cuts: [], layerAbove: true,
	};
	/* [cur], [soundBuf] and [allPeaks] from the clip's sound with S.cuts (moments of the whole clip's sound) left out */
	function rebuildSound() {
		const cuts = S.cuts.slice().sort((a, b) => a[0] - b[0]);
		if (!cuts.length) cur = sound;
		else {
			const keep = [];
			let at = 0;
			for (const [a, b] of cuts) { if (a > at) keep.push([at, a]); at = Math.max(at, b); }
			if (at < sound.ms) keep.push([at, sound.ms]);
			const idx = (ms) => Math.round((ms / 1000) * sound.rate);
			const n = keep.reduce((t, [a, b]) => t + idx(b) - idx(a), 0);
			const L = new Float32Array(Math.max(1, n)), R = new Float32Array(Math.max(1, n));
			let o = 0;
			for (const [a, b] of keep) { L.set(sound.L.subarray(idx(a), idx(b)), o); R.set(sound.R.subarray(idx(a), idx(b)), o); o += idx(b) - idx(a); }
			cur = { rate: sound.rate, L, R, ms: keep.reduce((t, [a, b]) => t + b - a, 0) };
		}
		soundBuf = ac.createBuffer(2, cur.L.length || 1, cur.rate);
		soundBuf.copyToChannel(cur.L, 0); soundBuf.copyToChannel(cur.R, 1);
		allPeaks = peaksOf(cur.L, cur.R, cur.rate);
	}
	/* a moment of the sound as it is now, on the whole clip's sound */
	const toWhole = (ms) => { for (const [a, b] of S.cuts.slice().sort((x, y) => x[0] - y[0])) if (ms >= a) ms += b - a; return ms; };
	rebuildSound();
	const layerOf = (kind) => S.layers.find((l) => l.kind === kind);
	/* a layer of [kind], where it goes when there's none: photos under the words, music at the bottom */
	function ensureLayer(kind) {
		if (layerOf(kind)) return;
		const l = { id: S.nextId++, kind };
		if (kind === 'music') S.layers.push(l);
		else { const at = S.layers.findIndex((x) => x.kind !== 'words'); S.layers.splice(at < 0 ? S.layers.length : at, 0, l); }
	}
	const len = () => S.to - S.from;
	const durs = () => Studio.durations(len(), S.photos.map((p) => p.weight));
	const peaks = () => allPeaks.subarray(Math.floor(S.from / 10), Math.ceil(S.to / 10));
	let duck = Studio.duckCurve(peaks());
	const reDuck = () => { duck = Studio.duckCurve(peaks()); };

	const dlg = h('dialog.studio', { 'aria-label': 'Clip Studio' });
	/* photos taken out stay openable until Clip Studio closes, so undo can bring them back */
	const owned = new Set();
	const close = () => { stopPlay(); clearTimeout(recordTimer); ac.close().catch(() => {}); for (const u of owned) URL.revokeObjectURL(u); if (S.made) URL.revokeObjectURL(S.made.url); dlg.close(); dlg.remove(); };
	/* Esc; a file picker closed without a choice sends 'cancel' too, from its own input: that one isn't for here */
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); if (S.exporting) return; if (S.sheet) { S.sheet = null; paint(); } else close(); });

	/* ---------- undo and redo: everything done here, kept a moment after each change */
	const snapOf = () => ({
		photos: S.photos.map((p) => Object.assign({}, p)), words: S.words.map((w) => Object.assign({}, w)), layers: S.layers.map((l) => Object.assign({}, l)),
		shape: S.shape, wa: S.wa, fill: S.fill, zoom: S.zoom, between: S.between, music: S.music ? Object.assign({}, S.music) : null,
		from: S.from, to: S.to, cuts: S.cuts.map((x) => x.slice()), thumb: S.thumb,
	});
	const keyOf = (x) => JSON.stringify(Object.assign({}, x, { photos: x.photos.map((p) => [p.url, p.weight, p.fx, p.fy]), music: x.music ? [x.music.name, x.music.only, x.music.volume, x.music.duck, x.music.fade, x.music.startMs] : null }));
	let history = [snapOf()], at = 0, recordTimer = 0;
	function record() {
		clearTimeout(recordTimer);
		recordTimer = setTimeout(() => {
			if (!dlg.isConnected || S.exporting) return;
			const now = snapOf();
			if (keyOf(now) === keyOf(history[at])) return;
			history = history.slice(Math.max(0, at - 99), at + 1).concat([now]); at = history.length - 1;
			paintHead();
		}, 350);
	}
	function restore(x) {
		stopPlay(); clearTimeout(recordTimer);
		const cutsChanged = JSON.stringify(x.cuts) !== JSON.stringify(S.cuts);
		Object.assign(S, { photos: x.photos.map((p) => Object.assign({}, p)), words: x.words.map((w) => Object.assign({}, w)), layers: x.layers.map((l) => Object.assign({}, l)),
			shape: x.shape, wa: x.wa, fill: x.fill, zoom: x.zoom, between: x.between, music: x.music ? Object.assign({}, x.music) : null,
			from: x.from, to: x.to, cuts: x.cuts.map((y) => y.slice()), thumb: x.thumb, sel: -1, selW: null, selL: null });
		if (cutsChanged) { rebuildSound(); reDuck(); }
		S.t = Math.min(S.t, len());
		paint();
	}
	const undo = () => { if (at > 0) { at--; restore(history[at]); } };
	const redo = () => { if (at < history.length - 1) { at++; restore(history[at]); } };

	/* ---------- photos */
	const picker = h('input', { type: 'file', accept: 'image/*', multiple: true, hidden: true });
	let swapAt = -1;
	picker.addEventListener('change', () => { const files = Array.from(picker.files || []); picker.value = ''; if (swapAt >= 0) swap(swapAt, files[0]); else addFiles(files); swapAt = -1; });
	const loadImage = (url) => new Promise((res) => { const img = new Image(); img.onload = () => res(img); img.onerror = () => res(null); img.src = url; });
	async function addFiles(files, at = S.photos.length) {
		const room = 20 - S.photos.length;
		if (room <= 0) return toast('That’s 20 photos already.');
		const imgs = files.filter((f) => f && /^image\//.test(f.type)).slice(0, room);
		if (!imgs.length) return;
		const each = S.photos.length ? S.photos.reduce((a, p) => a + p.weight, 0) / S.photos.length : 1;
		const got = [];
		for (const f of imgs) {
			const url = URL.createObjectURL(f), img = await loadImage(url);
			if (img) { owned.add(url); got.push({ url, img, own: true, weight: each, name: f.name, fx: 0, fy: 0 }); } else URL.revokeObjectURL(url);
		}
		if (got.length < imgs.length) toast('Some of those couldn’t be opened as pictures.');
		if (got.length) ensureLayer('photos');
		S.photos.splice(at, 0, ...got);
		if (S.sel < 0 && got.length) S.sel = at;
		paint();
	}
	async function swap(i, f) {
		if (!f || !S.photos[i]) return;
		const url = URL.createObjectURL(f), img = await loadImage(url);
		if (!img) { URL.revokeObjectURL(url); return toast('That couldn’t be opened as a picture.'); }
		owned.add(url);
		S.photos[i] = Object.assign({}, S.photos[i], { url, img, own: true, name: f.name, fx: 0, fy: 0 });
		paint();
	}
	function removePhoto(i) {
		const p = S.photos.splice(i, 1)[0];
		if (p && S.thumb === p.url) S.thumb = null;
		S.sel = -1;
		paint();
	}
	/** [i] gets [dMs] more, [i]+1 as much less; each keeps half a second at least */
	function resize(i, dMs, base) {
		if (i < 0 || i + 1 >= base.length) return;
		const a = base[i] + dMs, b = base[i + 1] - dMs;
		if (a < Studio.MIN_PHOTO_MS || b < Studio.MIN_PHOTO_MS) return;
		const next = base.slice(); next[i] = a; next[i + 1] = b;
		S.photos = S.photos.map((p, k) => Object.assign({}, p, { weight: next[k] }));
		paintLane();
	}
	function move(from, to) {
		if (from === to || to < 0 || to >= S.photos.length) return;
		const [p] = S.photos.splice(from, 1);
		S.photos.splice(to, 0, p);
		S.sel = to;
		paint();
	}
	async function fromRecording() {
		if (state.link !== 'connected') return toast('Connect to the PC to take pictures from the recording.');
		const room = 20 - S.photos.length;
		if (room <= 0) return toast('That’s 20 photos already.');
		const n = Math.min(8, room), wanted = [];
		for (let k = 0; k < n; k++) { const at = toObsFile(r, keptToTime(c, S.from + ((S.to - S.from) * (k + 0.5)) / n)); if (at) wanted.push(at); }
		if (!wanted.length) return toast('This clip isn’t in an OBS recording.');
		S.fetching = true; paintTools();
		const byFile = new Map();
		for (const [f, ms] of wanted) { if (!byFile.has(f)) byFile.set(f, []); byFile.get(f).push(Math.round(ms)); }
		let error = null;
		const got = [];
		for (const [file, times] of byFile) {
			const res = await command('recording.frames', { file, times, width: 1920 });
			if (!res.ok) { error = res.error; continue; }
			for (const f of (res.data && res.data.frames) || []) {
				const img = await loadImage('/frame/' + encodeURIComponent(f.token));
				if (img) got.push({ url: img.src, img, own: false, weight: 1, name: 'From the recording', fx: 0, fy: 0 });
			}
		}
		S.fetching = false;
		if (got.length) {
			const each = S.photos.length ? S.photos.reduce((a, p) => a + p.weight, 0) / S.photos.length : 1;
			for (const p of got) p.weight = each;
			ensureLayer('photos');
			S.photos.push(...got);
			if (S.sel < 0) S.sel = 0;
		} else if (!error) error = 'no_frames';
		paint();
		if (error) toast(error === 'unknown_recording' ? 'The PC can’t find this recording. It may have been moved.' : error === 'unknown_command' ? 'Update OBS Director on the PC to take pictures from the recording.' : error === 'not_connected' ? 'Connect to the PC to take pictures from the recording.' : 'The PC couldn’t take pictures from the recording.');
	}

	/* ---------- music */
	const songPicker = h('input', { type: 'file', accept: 'audio/*', hidden: true });
	songPicker.addEventListener('change', async () => {
		const f = songPicker.files && songPicker.files[0];
		songPicker.value = '';
		if (!f) return;
		S.loadingMusic = true; paint();
		try {
			const buffer = await ac.decodeAudioData(await f.arrayBuffer());
			const ch0 = buffer.getChannelData(0), ch1 = buffer.numberOfChannels > 1 ? buffer.getChannelData(1) : ch0;
			S.music = Object.assign({ only: false, volume: 0.3, duck: true, fade: true, startMs: 0 }, S.music || {}, { name: f.name, buffer, lengthMs: buffer.duration * 1000, peaks: peaksOf(ch0, ch1, buffer.sampleRate), startMs: 0 });
			ensureLayer('music');
		} catch { toast('This browser couldn’t open that song. Try an MP3 or M4A file.'); }
		S.loadingMusic = false;
		paint();
	});

	/* ---------- the picture */
	/* [cover]: the thumbnail chosen, as the video's first moment (what players show before it plays) */
	function drawFrame(g, W, H, t, cover) {
		g.fillStyle = '#000'; g.fillRect(0, 0, W, H);
		const thumb = cover && S.thumb ? S.photos.find((p) => p.url === S.thumb) : null;
		if (thumb) drawPhoto(g, W, H, thumb, 1, 1);
		else drawPhotos(g, W, H, t);
		drawWords(g, W, H, t);
	}
	/* one photo, filling or fitting the picture, at the crop chosen by dragging it in the frame */
	function drawPhoto(g, W, H, p, scale, alpha) {
		const img = p && p.img;
		if (!img) return;
		const iw = img.naturalWidth || img.width, ih = img.naturalHeight || img.height;
		const k = (S.fill ? Math.max(W / iw, H / ih) : Math.min(W / iw, H / ih)) * scale;
		g.globalAlpha = alpha;
		g.drawImage(img, ((W - iw * k) * (1 + (p.fx || 0))) / 2, ((H - ih * k) * (1 + (p.fy || 0))) / 2, iw * k, ih * k);
		g.globalAlpha = 1;
	}
	function drawPhotos(g, W, H, t) {
		if (!S.photos.length) return;
		const ds = durs(), last = S.photos.length - 1;
		let acc = 0, i = last;
		for (let k = 0; k < ds.length; k++) { if (t < acc + ds[k]) { i = k; break; } if (k < last) acc += ds[k]; }
		const dur = Math.max(1, ds[i]), local = Math.max(0, Math.min(dur, t - acc));
		const put = (img, scale, alpha, p) => drawPhoto(g, W, H, p, scale, alpha);
		put(S.photos[i].img, S.zoom ? 1 + (0.08 * local) / dur : 1, 1, S.photos[i]);
		if (S.between === 'dissolve' && i < last) {
			const cross = Math.max(1, Math.min(700, dur / 3, ds[i + 1] / 3));
			const a = Math.max(0, Math.min(1, (local - (dur - cross)) / cross));
			if (a > 0) put(S.photos[i + 1].img, 1, a, S.photos[i + 1]);
		}
		const edge = Math.max(1, Math.min(400, dur / 4));
		let k = 1;
		if (S.between === 'fade' || i === 0) k = Math.min(k, local / edge);
		if (S.between === 'fade' || i === last) k = Math.min(k, (dur - local) / edge);
		k = Math.max(0, Math.min(1, k));
		if (k < 1) { g.fillStyle = 'rgba(0,0,0,' + (1 - k) + ')'; g.fillRect(0, 0, W, H); }
	}
	/* the words showing at [t]: the last one added wins where two meet */
	function drawWords(g, W, H, t) {
		const w = S.words.slice().reverse().find((x) => t >= x.from && t < x.to && x.text.trim());
		if (w) {
			const px = ((S.shape === 'wide' || S.shape === 'classic' ? 56 : 64) / 1080) * Math.min(W, H);
			g.font = '700 ' + px + 'px "Roboto Flex", system-ui, sans-serif';
			g.textAlign = 'center'; g.textBaseline = 'middle';
			const words = w.text.trim().split(/\s+/), lines = [];
			let line = '';
			for (const w of words) { const tryL = line ? line + ' ' + w : w; if (g.measureText(tryL).width > W - px * 1.5 && line) { lines.push(line); line = w; } else line = tryL; }
			lines.push(line);
			const shown = lines.slice(0, 2), lh = px * 1.25, y0 = H * 0.86 - (shown.length - 1) * lh;
			shown.forEach((l, n) => {
				const tw = g.measureText(l).width + px * 0.6;
				g.fillStyle = 'rgba(0,0,0,.59)'; g.fillRect(W / 2 - tw / 2, y0 + n * lh - lh / 2, tw, lh);
				g.fillStyle = '#fff'; g.fillText(l, W / 2, y0 + n * lh + px * 0.04);
			});
		}
	}

	/* ---------- sound: the clip from the trim's start, and the song with its gain written out */
	let sources = [], clock = null;
	function startSound(dest, fromT) {
		const t0 = ac.currentTime + 0.08, rest = (len() - fromT) / 1000;
		if (!(S.music && S.music.only)) {
			const s = ac.createBufferSource(); s.buffer = soundBuf; s.connect(dest);
			s.start(t0, (S.from + fromT) / 1000, rest); sources.push(s);
		}
		if (S.music) {
			const m = S.music, s = ac.createBufferSource(), gain = ac.createGain();
			s.buffer = m.buffer; s.connect(gain); gain.connect(dest);
			const n = Math.max(2, Math.ceil(rest * 50)), curve = new Float32Array(n);
			for (let i = 0; i < n; i++) curve[i] = Studio.musicGain(m, duck, fromT + (i / (n - 1)) * rest * 1000, len());
			gain.gain.setValueAtTime(curve[0], t0);
			try { gain.gain.setValueCurveAtTime(curve, t0, Math.max(0.05, rest)); } catch { gain.gain.value = curve[0]; }
			const off = (m.startMs + fromT) / 1000;
			if (off < m.buffer.duration) { s.start(t0, off, Math.min(rest, m.buffer.duration - off)); sources.push(s); }
		}
		clock = { at: t0, base: fromT };
	}
	const nowT = () => (clock ? Math.max(clock.base, clock.base + (ac.currentTime - clock.at) * 1000) : S.t);
	function stopSound() { for (const s of sources) { try { s.stop(); } catch { /* done */ } } sources = []; clock = null; }
	function play() {
		if (S.playing) return;
		if (S.t >= len() - 50) S.t = 0;
		ac.resume();
		startSound(ac.destination, S.t);
		S.playing = true;
		paintPlay();
		const loop = () => {
			if (!S.playing || !dlg.isConnected) return;
			S.t = Math.min(len(), nowT());
			if (S.t >= len()) { stopPlay(); S.t = len(); }
			frame();
			if (S.playing) requestAnimationFrame(loop);
		};
		requestAnimationFrame(loop);
	}
	function stopPlay() { if (!S.playing) return; S.t = nowT(); stopSound(); S.playing = false; paintPlay(); frame(); }
	const toggle = () => (S.playing ? stopPlay() : play());
	function seek(t) { const was = S.playing; if (was) stopPlay(); S.t = Math.max(0, Math.min(len(), t)); if (was) play(); else frame(); }

	/* ---------- the layout */
	const prev = h('canvas.st-canvas', { 'aria-label': 'Preview of the video' });
	const prevBox = h('div.st-frame', prev);
	const playBtn = h('button.st-play', { type: 'button', onclick: toggle });
	const timeLine = h('span.st-time');
	const zoomBy = (k) => { S.autoFit = false; S.pps = Math.max(2, Math.min(400, (S.pps || 20) * k)); paintLane(); frame(); };
	const stage = h('div.st-stage', prevBox, h('div.st-transport', playBtn, timeLine,
		h('button.st-icon', { type: 'button', 'aria-label': 'Zoom the timeline out', onclick: () => zoomBy(1 / 1.6) }, icon('zoomOut', 22)),
		h('button.st-icon', { type: 'button', 'aria-label': 'Zoom the timeline in', onclick: () => zoomBy(1.6) }, icon('zoomIn', 22))));
	const header = h('div.st-head');
	const side = h('div.st-side');
	const tools = h('div.st-tools');
	const sheetHost = h('div.st-sheet-host');

	/* the timeline: a ruler (pinch it, or the lanes, to zoom), then the layers top to bottom; all slide under the line in the middle */
	const ruler = h('canvas.st-ruler', { 'aria-hidden': 'true' });
	const lane = h('div.st-lane');
	const photoRow = h('div.st-photos', lane);
	const waves = h('canvas.st-waves', { 'aria-hidden': 'true' });
	const labels = h('div.st-labels');
	const addMusicTile = h('button.st-add-music', { type: 'button', onclick: () => { ensureLayer('music'); songPicker.click(); } }, icon('music', 16), 'Add music');
	const tl = h('div.st-timeline', { tabindex: '0', role: 'slider', 'aria-label': 'Where the preview is in the video', 'aria-valuemin': '0' },
		ruler, photoRow, waves, addMusicTile, labels, h('div.st-playhead', { 'aria-hidden': 'true' }));
	const RULER = 28, GAP = 6;
	/* each layer's top on the timeline, and the timeline's height */
	function laneTops() {
		const tops = {};
		let y = RULER;
		for (const l of S.layers) { tops[l.id] = y; y += Studio.layers[l.kind].h + GAP; }
		return { tops, height: y + 2 };
	}
	const tlButtons = h('div.st-tl-buttons');
	const bottom = h('div.st-bottom', tl, tlButtons, tools);
	const viewer = h('div.st-viewer');
	const body = h('div.st-body', header, stage, side, bottom);
	dlg.append(body, viewer, sheetHost, picker, songPicker);

	const center = () => tl.clientWidth / 2;
	/* the whole video in most of the width, until the timeline is zoomed by hand */
	const fitPps = () => { if ((!S.pps || S.autoFit) && tl.clientWidth) { S.pps = Math.max(2, Math.min(200, (tl.clientWidth * 0.45) / Math.max(1, len() / 1000))); S.autoFit = true; } };

	function paintRuler() {
		const dpr = devicePixelRatio || 1, W = tl.clientWidth, H = 24;
		if (!W) return;
		ruler.width = W * dpr; ruler.height = H * dpr;
		const g = ruler.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, W, H);
		const ppsNow = S.pps, steps = [0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300];
		const major = steps.find((s) => s * ppsNow >= 70) || 600, minor = major / 5;
		const t0 = S.t / 1000 - center() / ppsNow, t1 = S.t / 1000 + center() / ppsNow;
		g.font = '11px "Roboto Flex", system-ui, sans-serif'; g.textBaseline = 'top'; g.textAlign = 'left';
		for (let s = Math.max(0, Math.floor(t0 / minor) * minor); s <= Math.min(len() / 1000, t1); s += minor) {
			const x = center() + (s - S.t / 1000) * ppsNow, isMajor = Math.abs(s / major - Math.round(s / major)) < 1e-6;
			g.fillStyle = isMajor ? tokenColour('--text-2') : tokenColour('--line-strong');
			g.fillRect(Math.round(x), isMajor ? 14 : 18, 1, isMajor ? 10 : 6);
			if (isMajor) { g.fillStyle = tokenColour('--muted'); g.fillText(clipLength(s * 1000) + (major < 1 ? '.' + Math.round((s % 1) * 10) : ''), Math.round(x) + 3, 1); }
		}
	}
	function paintWaves() {
		const dpr = devicePixelRatio || 1, W = tl.clientWidth, { tops, height: H } = laneTops();
		if (!W) return;
		waves.width = W * dpr; waves.height = H * dpr;
		const g = waves.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, W, H);
		const p = peaks(), only = S.music && S.music.only;
		const row = (y, hgt, bg, fg, value) => {
			const x0 = Math.max(0, center() - (S.t / 1000) * S.pps), x1 = Math.min(W, center() + ((len() - S.t) / 1000) * S.pps);
			if (x1 <= x0) return;
			g.fillStyle = bg; g.beginPath(); g.roundRect ? g.roundRect(x0, y, x1 - x0, hgt, 8) : g.rect(x0, y, x1 - x0, hgt); g.fill();
			g.fillStyle = fg;
			for (let x = x0 + 2; x < x1 - 2; x += 3) {
				const v = value(S.t + ((x - center()) / S.pps) * 1000, (3 / S.pps) * 1000);
				const bh = Math.max(1.5, Math.min(1, v) * (hgt - 8));
				g.fillRect(x, y + (hgt - bh) / 2, 2, bh);
			}
		};
		const peakAt = (arr, t, span) => { let m = 0; const a = Math.max(0, Math.floor(t / 10)), b = Math.min(arr.length, Math.max(a + 1, Math.ceil((t + span) / 10))); for (let i = a; i < b; i++) if (arr[i] > m) m = arr[i]; return Math.sqrt(m); };
		const vs = layerOf('vsound'), ml = layerOf('music');
		if (vs) row(tops[vs.id], 44, only ? 'rgba(68,71,78,.35)' : 'rgba(0,71,135,.35)', only ? tokenColour('--waveform') : tokenColour('--blue'), (t, span) => peakAt(p, t, span));
		if (S.music && ml) {
			const m = S.music;
			row(tops[ml.id], 44, 'rgba(87,62,95,.45)', tokenColour('--tertiary'), (t, span) => peakAt(m.peaks, m.startMs + t, span) * Math.min(1, Studio.musicGain(m, duck, t, len()) / Math.max(0.05, m.volume)));
		}
	}
	/* the photos are elements: they can be chosen, have edges to drag and be moved */
	function paintLane() {
		fitPps();
		const ds = durs(), { tops, height } = laneTops(), pl = layerOf('photos');
		tl.style.height = height + 'px'; waves.style.height = height + 'px';
		lane.replaceChildren();
		photoRow.hidden = !pl;
		if (pl) photoRow.style.top = tops[pl.id] + 'px';
		/* the lane labels: tap one to choose its layer */
		labels.replaceChildren(...S.layers.map((l) => h('button.st-label' + (S.selL === l.id ? '.on' : ''), { type: 'button', style: { top: tops[l.id] + 4 + 'px' }, 'aria-pressed': String(S.selL === l.id),
			onclick: () => { stopPlay(); Object.assign(S, { selL: S.selL === l.id ? null : l.id, sel: -1, selW: null }); paint(); } }, Studio.layers[l.kind].label)));
		/* the words, each a box from when it shows to when it goes, with ends to drag when chosen */
		const words = h('div.st-wlane');
		for (const l of S.layers) {
			if (l.kind === 'words') for (const w of S.words.filter((x) => x.layer === l.id)) {
				const on = w.id === S.selW, x0 = (w.from / 1000) * S.pps, wd = Math.max(8, ((w.to - w.from) / 1000) * S.pps);
				const el = h('div.st-word' + (on ? '.on' : ''), { style: { left: x0 + 'px', width: wd + 'px', top: tops[l.id] - RULER + 'px' }, role: 'button', tabindex: '0', 'data-w': w.id,
					'aria-label': 'Words: ' + (w.text.trim() || 'empty') + ', ' + shortTime(w.from) + ' to ' + shortTime(w.to) + (on ? ', chosen' : '') }, h('span', w.text.trim() || 'Words'));
				if (on) el.append(h('span.st-grip.l', { 'data-wgrip': 'from', 'aria-hidden': 'true' }), h('span.st-grip.r', { 'data-wgrip': 'to', 'aria-hidden': 'true' }));
				words.append(el);
			}
			if (l.kind === 'video') words.append(h('div.st-novideo', { style: { top: tops[l.id] - RULER + 'px', width: (len() / 1000) * S.pps + 'px' } }, 'No video in this clip'));
		}
		words.style.top = RULER + 'px';
		const oldWords = tl.querySelector('.st-wlane');
		if (oldWords) oldWords.replaceWith(words); else tl.insertBefore(words, waves);
		if (!pl) { slide(); return; }
		let x = 0;
		ds.forEach((ms, i) => {
			const w = (ms / 1000) * S.pps, p = S.photos[i], on = i === S.sel;
			const el = h('div.st-photo' + (on ? '.on' : ''), { style: { left: x + 'px', width: Math.max(4, w - 3) + 'px', backgroundImage: 'url("' + p.url + '")' }, role: 'button', tabindex: '0',
				'aria-label': 'Photo ' + (i + 1) + ' of ' + ds.length + ', shows for ' + (ms / 1000).toFixed(1) + ' seconds' + (on ? ', chosen' : ''), 'data-i': i });
			if (on) {
				if (i > 0) el.append(h('span.st-grip.l', { 'data-grip': i - 1, 'aria-hidden': 'true' }));
				if (i < ds.length - 1) el.append(h('span.st-grip.r', { 'data-grip': i, 'aria-hidden': 'true' }));
			}
			if (i < ds.length - 1 && S.between !== 'cut') lane.append(h('span.st-diamond', { style: { left: x + w - 6 + 'px' }, 'aria-hidden': 'true' }));
			lane.append(el);
			x += w;
		});
		lane.append(h('button.st-add', { type: 'button', style: { left: (S.photos.length ? x + 4 : 0) + 'px' }, 'aria-label': 'Add photos', onclick: () => { swapAt = -1; picker.click(); } }, icon('plus', 20), S.photos.length ? null : h('span', 'Add photos')));
		slide();
	}
	function slide() {
		const tx = 'translateX(' + (center() - (S.t / 1000) * S.pps) + 'px)';
		lane.style.transform = tx;
		const wl = tl.querySelector('.st-wlane'); if (wl) wl.style.transform = tx;
		const ml = layerOf('music');
		addMusicTile.hidden = !!S.music || !ml;
		if (ml) addMusicTile.style.top = laneTops().tops[ml.id] + 'px';
		addMusicTile.style.left = Math.max(8, center() - (S.t / 1000) * S.pps) + 'px';
		tl.setAttribute('aria-valuemax', String(Math.round(len() / 1000)));
		tl.setAttribute('aria-valuenow', String(Math.round(S.t / 1000)));
		tl.setAttribute('aria-valuetext', shortTime(S.t) + ' of ' + shortTime(len()));
	}
	function frame() {
		const cs = getComputedStyle(prevBox), dpr = devicePixelRatio || 1;
		const bw = prevBox.clientWidth - parseFloat(cs.paddingLeft) - parseFloat(cs.paddingRight), bh = prevBox.clientHeight - parseFloat(cs.paddingTop) - parseFloat(cs.paddingBottom);
		const sz = Studio.size(S.shape, false), k = Math.min(bw / sz.w, bh / sz.h) || 0.2;
		const W = Math.max(1, Math.round(sz.w * k)), H = Math.max(1, Math.round(sz.h * k));
		if (prev.width !== W * dpr || prev.height !== H * dpr) { prev.width = W * dpr; prev.height = H * dpr; prev.style.width = W + 'px'; prev.style.height = H + 'px'; }
		const g = prev.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0);
		drawFrame(g, W, H, S.t);
		if (!S.photos.length && !S.words.length) {
			g.fillStyle = tokenColour('--muted'); g.font = '14px "Roboto Flex", system-ui, sans-serif'; g.textAlign = 'center'; g.textBaseline = 'middle';
			g.fillText('Play the sound now, or add photos and words', W / 2, H / 2);
		}
		timeLine.replaceChildren(h('b', shortTime(S.t)), ' / ' + shortTime(len()));
		slide(); paintRuler(); paintWaves();
		record();
	}
	function paintPlay() {
		playBtn.replaceChildren(icon(S.playing ? 'pause' : 'play', 22));
		playBtn.setAttribute('aria-label', S.playing ? 'Pause' : 'Play');
	}

	/* ---------- pieces used both in the side panel and in the sheets */
	const seg = (label, options, value, set) => h('div.st-seg', { role: 'radiogroup', 'aria-label': label },
		options.map(([v, text]) => h('button' + (v === value ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(v === value), onclick: () => set(v) }, text)));
	const switchRow = (label, sub, on, set) => h('label.st-switch-row', h('span.grow', h('span', label), sub ? h('small', sub) : null),
		h('input', { type: 'checkbox', role: 'switch', checked: on, onchange: (e) => set(e.target.checked) }));
	const section = (title, ...kids) => h('section.st-section', h('h4', title), ...kids);

	function photoSection() {
		const i = S.sel, ds = durs();
		if (i < 0 || !S.photos[i]) return section('Photos', h('p.small', 'Add photos from this computer, or take pictures from the recording. Each one shows for part of the clip.'));
		const from = ds.slice(0, i).reduce((a, b) => a + b, 0);
		return section('Photo ' + (i + 1) + ' of ' + ds.length,
			h('div.st-card.st-photo-card', h('span.st-thumb', { style: { backgroundImage: 'url("' + S.photos[i].url + '")' } }),
				h('span.grow', h('b', 'Shows for ' + (ds[i] / 1000).toFixed(1) + ' s'), h('small', shortTime(from) + ' – ' + shortTime(from + ds[i])))),
			h('div.row', h('button.btn.tonal.small-btn', { type: 'button', onclick: () => { swapAt = i; picker.multiple = false; picker.click(); picker.multiple = true; } }, 'Swap photo'),
				h('button.btn.text.small-btn', { type: 'button', onclick: () => removePhoto(i) }, 'Remove')),
			h('p.small', 'Drag its blue edges on the timeline to change how long it shows. Drag the photo to move it.'));
	}
	const betweenSection = () => section('Between photos', seg('Between photos', [['dissolve', 'Dissolve'], ['fade', 'Fade'], ['cut', 'Cut']], S.between, (v) => { S.between = v; paint(); }));
	const lookSection = () => section('Fill the picture', seg('How photos fill the picture', [[true, 'Fill'], [false, 'Fit']], S.fill, (v) => { S.fill = v; paint(); }),
		switchRow('Slow zoom', null, S.zoom, (v) => { S.zoom = v; frame(); }));
	/* the words chosen on the timeline: what they say and when they show */
	function wordsSection() {
		const w = S.words.find((x) => x.id === S.selW);
		if (!w) return section('Words', h('p.small', S.words.length ? S.words.length + ' on the video. Tap one on the timeline to change it.' : 'Words show over the video. Add them at the playhead.'),
			h('div.row', h('button.btn.tonal.small-btn', { type: 'button', onclick: addWords }, icon('plus', 16), 'Add words')));
		const input = h('textarea.st-input.st-words-in', { rows: 2, maxlength: 120, placeholder: 'What the words say', 'aria-label': 'What the words say' }, w.text);
		input.addEventListener('input', () => { w.text = input.value; S.words = S.words.slice(); paintLane(); frame(); });
		return section('Words · ' + shortTime(w.from) + '–' + shortTime(w.to), input,
			h('p.small', 'Drag its ends on the timeline to change when it shows.'),
			h('div.row', h('button.btn.text.small-btn.danger-text', { type: 'button', onclick: () => deleteWords(w.id) }, icon('trash', 16), 'Delete')));
	}
	/* new words at the playhead, 4 seconds long, on the chosen words layer (or the first one) */
	function addWords() {
		stopPlay();
		let l = S.layers.find((x) => x.id === S.selL && x.kind === 'words') || layerOf('words');
		if (!l) { l = { id: S.nextId++, kind: 'words' }; S.layers.unshift(l); }
		const from = Math.max(0, Math.min(S.t, len() - 500));
		const w = { id: S.nextId++, text: '', from, to: Math.min(len(), from + 4000), layer: l.id };
		S.words = S.words.concat([w]);
		Object.assign(S, { selW: w.id, sel: -1, selL: null, cat: 'words' });
		openSheet('words');
	}
	function deleteWords(id) { S.words = S.words.filter((x) => x.id !== id); S.selW = null; S.sheet = null; paint(); }
	const canvasSection = () => section('Canvas', seg('Shape', Object.entries(Studio.shapes).map(([k, v]) => [k, v.label]), S.shape, (v) => { S.shape = v; paint(); }),
		h('small.st-hint-line', Studio.shapes[S.shape].hint));
	function thumbSection() {
		const pick = (url) => { S.thumb = url; paint(); };
		return section('Thumbnail', h('p.small', 'The picture players and chats show before the video plays.'),
			h('div.st-thumbs', { role: 'radiogroup', 'aria-label': 'Thumbnail' },
				h('button.st-thumb-pick.first' + (S.thumb ? '' : '.on'), { type: 'button', role: 'radio', 'aria-checked': String(!S.thumb), onclick: () => pick(null) }, 'First picture'),
				S.photos.map((p, i) => h('button.st-thumb-pick' + (S.thumb === p.url ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(S.thumb === p.url), 'aria-label': 'Photo ' + (i + 1) + ' as the thumbnail', style: { backgroundImage: 'url("' + p.url + '")' }, onclick: () => pick(p.url) }))),
			S.photos.length ? null : h('p.small', 'Add photos to choose one as the thumbnail.'));
	}
	/* a layer above or below the one chosen: words, or the photos or music when there are none */
	function layerSheet() {
		const close = () => { S.sheet = null; paint(); };
		const add = (kind) => {
			const i = S.layers.findIndex((l) => l.id === S.selL), l = { id: S.nextId++, kind };
			S.layers.splice(i < 0 ? (S.layerAbove ? 0 : S.layers.length) : S.layerAbove ? i : i + 1, 0, l);
			S.selL = l.id; close();
		};
		const opt = (kind, ic, sub, ok) => h('button.st-card.st-layer-opt', { type: 'button', disabled: !ok, onclick: () => add(kind) }, h('span.st-art', icon(ic, 20)), h('span.grow', h('b', Studio.layers[kind].label), h('small', ok ? sub : 'Already there')));
		return sheet('Add layer', S.selL ? 'Above or below the chosen layer.' : 'At the top or the bottom.', [
			seg('Where', [[true, 'Above'], [false, 'Below']], S.layerAbove, (v) => { S.layerAbove = v; paintSheet(); }),
			opt('words', 'text', 'More words, over or under the others', true),
			opt('photos', 'photo', 'Photos, back again', !layerOf('photos')),
			opt('music', 'music', 'A song, back again', !layerOf('music')),
		], close);
	}
	function deleteLayer(id) {
		const l = S.layers.find((x) => x.id === id);
		if (!l || !['words', 'photos', 'music'].includes(l.kind)) return;
		stopPlay();
		if (l.kind === 'words') S.words = S.words.filter((w) => w.layer !== id);
		if (l.kind === 'photos') { S.photos = []; S.sel = -1; S.thumb = null; }
		if (l.kind === 'music') S.music = null;
		S.layers = S.layers.filter((x) => x.id !== id); S.selL = null;
		paint();
	}
	function musicSection() {
		const m = S.music;
		if (!m) return section('Music', h('button.st-card.st-song-add', { type: 'button', disabled: !!S.loadingMusic, onclick: () => songPicker.click() },
			h('span.st-art', icon('music', 20)), h('span.grow', h('b', S.loadingMusic ? 'Opening the song…' : 'Add music'), h('small', 'A song from this computer, under the clip or instead of it'))));
		const max = Math.max(0, m.lengthMs - Math.min(len(), m.lengthMs));
		const vol = h('input', { type: 'range', min: 0, max: 100, value: Math.round(m.volume * 100), 'aria-label': 'Music volume' });
		vol.addEventListener('input', () => { m.volume = vol.value / 100; volText.textContent = vol.value + '%'; frame(); });
		vol.addEventListener('change', () => { if (S.playing) { stopPlay(); play(); } });
		const volText = h('span.st-num', Math.round(m.volume * 100) + '%');
		const start = h('input', { type: 'range', min: 0, max: Math.round(max / 1000), value: Math.round(m.startMs / 1000), disabled: max < 1000, 'aria-label': 'Where the song starts' });
		const startText = h('span.st-num', shortTime(m.startMs));
		start.addEventListener('input', () => { m.startMs = start.value * 1000; startText.textContent = shortTime(m.startMs); frame(); });
		start.addEventListener('change', () => { if (S.playing) { stopPlay(); play(); } });
		return section('Music',
			h('div.st-card.st-song', h('span.st-art', icon('music', 20)), h('span.grow', h('b', m.name), h('small', (m.only ? 'Instead of the clip' : 'Under the clip') + ' · ' + clipLength(m.lengthMs)))),
			seg('Music with the clip', [[false, 'Under the clip'], [true, 'Music only']], m.only, (v) => { m.only = v; paint(); }),
			h('div.st-slider-row', h('span', 'Volume'), vol, volText),
			h('div.st-slider-row', h('span', 'Starts at'), start, startText),
			m.only ? null : switchRow('Lower the music while someone speaks', null, m.duck, (v) => { m.duck = v; frame(); }),
			switchRow('Fade in and out', null, m.fade, (v) => { m.fade = v; frame(); }),
			h('div.row', h('button.btn.tonal.small-btn', { type: 'button', onclick: () => { S.t = 0; play(); } }, icon('play', 16), 'Listen'),
				h('button.btn.text.small-btn', { type: 'button', onclick: () => songPicker.click() }, 'Change song'),
				h('button.btn.text.small-btn.danger-text', { type: 'button', onclick: () => { stopPlay(); S.music = null; paint(); } }, 'Remove')));
	}
	const frameSection = () => section('Time frame', h('div.st-card.st-frame-card', h('span.grow', h('b', hms(S.from) + ' – ' + hms(S.to)), h('small', (S.from > 0 || S.to < cur.ms ? 'Part of the clip · ' : 'The whole clip · ') + hms(len()))),
		h('button.btn.text.small-btn', { type: 'button', onclick: () => openSheet('trim') }, 'Change')));

	/* ---------- the time frame (which part of the clip the video is made of), and a part cut out of the middle */
	function trimSheet(cutting) {
		const was = [S.from, S.to];
		/* the part to cut out: 5 seconds from the playhead, to start with */
		const r0 = cutting ? (() => { const a0 = Math.min(cur.ms - 600, S.from + S.t); return [Math.max(0, a0), Math.min(cur.ms, a0 + 5000)]; })() : null;
		const R = cutting ? { a: r0[0], b: r0[1] } : null;
		const getA = () => (cutting ? R.a : S.from), getB = () => (cutting ? R.b : S.to), least = cutting ? 500 : 1000;
		const setA = (v) => { if (cutting) R.a = v; else S.from = v; }, setB = (v) => { if (cutting) R.b = v; else S.to = v; };
		const bar = h('div.st-trim-bar');
		const sel = h('div.st-trim-sel' + (cutting ? '.cut' : ''), h('span.st-trim-end.l', { role: 'slider', tabindex: '0', 'aria-label': 'Start' }), h('span.st-trim-end.r', { role: 'slider', tabindex: '0', 'aria-label': 'End' }));
		const cv = h('canvas.st-trim-wave', { 'aria-hidden': 'true' });
		bar.append(cv, sel);
		const cards = h('div.st-trim-cards');
		const nudge = (which, d) => { if (which === 'from') setA(Math.max(0, Math.min(getB() - least, getA() + d))); else setB(Math.min(cur.ms, Math.max(getA() + least, getB() + d))); upd(); };
		const card = (label, value, which) => h('div.st-trim-card', h('small', label), h('b', hms(value)),
			which ? h('div.st-nudge', h('button', { type: 'button', 'aria-label': label + ' 1 second earlier', onclick: () => nudge(which, -1000) }, '−1 s'), h('button', { type: 'button', 'aria-label': label + ' 1 second later', onclick: () => nudge(which, 1000) }, '+1 s')) : null);
		const upd = () => {
			if (!cutting) S.t = Math.min(S.t, len());
			const W = bar.clientWidth || 300;
			sel.style.left = (getA() / cur.ms) * 100 + '%'; sel.style.width = ((getB() - getA()) / cur.ms) * 100 + '%';
			cards.replaceChildren(card('Start', getA(), 'from'), card(cutting ? 'Cut out' : 'Length', getB() - getA(), null), card('End', getB(), 'to'));
			const dpr = devicePixelRatio || 1; cv.width = W * dpr; cv.height = 56 * dpr;
			const g = cv.getContext('2d'); g.setTransform(dpr, 0, 0, dpr, 0, 0); g.fillStyle = tokenColour('--waveform');
			for (let x = 0; x < W; x += 3) { let m = 0; const a = Math.floor((x / W) * allPeaks.length), b = Math.floor(((x + 3) / W) * allPeaks.length); for (let i = a; i < b; i++) if (allPeaks[i] > m) m = allPeaks[i]; const bh = Math.max(1.5, Math.sqrt(m) * 48); g.fillRect(x, 28 - bh / 2, 2, bh); }
		};
		const drag = (which) => (e) => {
			e.preventDefault(); e.stopPropagation(); e.target.setPointerCapture(e.pointerId);
			const box = bar.getBoundingClientRect();
			const mv = (ev) => { const ms = Math.round(Math.max(0, Math.min(1, (ev.clientX - box.left) / box.width)) * cur.ms / 100) * 100; if (which === 'from') setA(Math.max(0, Math.min(getB() - least, ms))); else setB(Math.min(cur.ms, Math.max(getA() + least, ms))); upd(); };
			e.target.addEventListener('pointermove', mv);
			e.target.addEventListener('pointerup', () => e.target.removeEventListener('pointermove', mv), { once: true });
		};
		sel.querySelector('.l').addEventListener('pointerdown', drag('from'));
		sel.querySelector('.r').addEventListener('pointerdown', drag('to'));
		for (const [cls, which] of [['.l', 'from'], ['.r', 'to']]) sel.querySelector(cls).addEventListener('keydown', (e) => { if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') { e.preventDefault(); e.stopPropagation(); nudge(which, (e.key === 'ArrowLeft' ? -1 : 1) * (e.shiftKey ? 5000 : 1000)); } });
		setTimeout(upd, 0);
		const done = () => { S.sheet = null; if (was[0] !== S.from || was[1] !== S.to) { S.t = Math.min(S.t, len()); reDuck(); S.pps = 0; } paint(); };
		if (cutting) {
			const cutOut = () => {
				const gone = R.b - R.a;
				S.cuts = S.cuts.concat([[toWhole(R.a), toWhole(R.a) + gone]]);
				/* the time frame keeps its place in what is left */
				const shift = (v) => (v >= R.b ? v - gone : v > R.a ? R.a : v);
				S.from = shift(S.from); S.to = Math.max(S.from + 1000, shift(S.to));
				rebuildSound(); S.to = Math.min(S.to, cur.ms); S.from = Math.min(S.from, Math.max(0, S.to - 1000));
				S.t = Math.min(S.t, len()); reDuck(); S.pps = 0; S.sheet = null; paint();
				toast('Cut out ' + hms(gone) + '. Undo brings it back.');
			};
			return sheet('Cut out a middle part', 'Drag the ends round the part to leave out of the video. The clip itself stays as it is.', [
				bar, cards,
				h('div.row', h('span.grow'), h('button.btn.text', { type: 'button', onclick: () => { S.sheet = null; paint(); } }, 'Cancel'), h('button.btn.primary', { type: 'button', onclick: cutOut }, icon('cut', 18), 'Cut this part out')),
			], () => { S.sheet = null; paint(); });
		}
		return sheet('Trim the ends', 'The part of the clip the video is made of. The clip itself stays as it is.', [
			bar, cards,
			h('div.row', h('button.btn.text', { type: 'button', onclick: () => { S.from = 0; S.to = cur.ms; upd(); } }, 'The whole clip'), h('span.grow'), h('button.btn.primary', { type: 'button', onclick: done }, 'Done')),
		], done);
	}

	/* ---------- export */
	function exportSheet() {
		const est = (wa) => Studio.sizeLabel(Studio.estimateBytes(len(), S.shape, wa));
		const nameIn = h('input.st-input', { type: 'text', value: S.name, maxlength: 100, 'aria-label': 'File name', spellcheck: 'false' });
		const clear = h('button.st-clear', { type: 'button', 'aria-label': 'Clear the name', onclick: () => { nameIn.value = ''; S.name = ''; nameIn.focus(); clear.hidden = true; } }, icon('close', 16));
		clear.hidden = !S.name;
		nameIn.addEventListener('input', () => { S.name = nameIn.value; clear.hidden = !nameIn.value; });
		const ex = S.exporting;
		const kids = [
			h('div.st-card.st-frame-card', h('span.grow', h('small', 'Time frame'), h('b', hms(S.from) + ' – ' + hms(S.to) + ' · ' + hms(len()))), h('button.btn.text.small-btn', { type: 'button', disabled: !!ex, onclick: () => openSheet('trim') }, 'Change')),
			h('div.st-field', h('small', 'File name'), h('div.st-name', nameIn, clear, h('span.st-ext', '.' + recorderType().ext))),
			h('div.st-field', h('small', 'Resolution'), seg('Resolution', [[false, 'Full size · ' + Math.min(Studio.size(S.shape, false).w, Studio.size(S.shape, false).h) + 'p'], [true, 'WhatsApp · ' + Math.min(Studio.size(S.shape, true).w, Studio.size(S.shape, true).h) + 'p']], S.wa, (v) => { if (!ex) { S.wa = v; paint(); } }),
				h('small.st-hint-line', Studio.shapes[S.shape].label + ' · about ' + est(S.wa) + (S.wa ? ', a small file for chats' : ''))),
		];
		if (ex) kids.push(h('div.st-progress', h('div.grow', h('div', 'Making the video… ' + ex.pct + '%'), h('div.bar', h('i', { style: { width: ex.pct + '%' } })), h('small', 'It plays through once while it is made. Keep this tab open.')),
			h('button.btn.outline', { type: 'button', onclick: () => ex.stop() }, 'Stop')));
		else kids.push(h('button.btn.primary.big.st-go', { type: 'button', onclick: makeVideo }, icon('export', 18), 'Export video'));
		return sheet('Export', null, kids, () => { if (!S.exporting) { S.sheet = null; paint(); } });
	}
	function recorderType() {
		const kinds = [['video/mp4;codecs="avc1.42E01E,mp4a.40.2"', 'mp4'], ['video/mp4;codecs=avc1,mp4a', 'mp4'], ['video/mp4', 'mp4'], ['video/webm;codecs=vp9,opus', 'webm'], ['video/webm;codecs=vp8,opus', 'webm'], ['video/webm', 'webm']];
		const ok = window.MediaRecorder ? kinds.find(([t]) => MediaRecorder.isTypeSupported(t)) : null;
		return ok ? { mime: ok[0], ext: ok[1] } : { mime: '', ext: 'mp4' };
	}
	function makeVideo() {
		if (!window.MediaRecorder || !HTMLCanvasElement.prototype.captureStream) return toast('This browser can’t make videos. Try Chrome, Edge or Safari 14.1 or later.');
		stopPlay();
		ac.resume();
		const sz = Studio.size(S.shape, S.wa), kind = recorderType();
		const cv = h('canvas', { width: sz.w, height: sz.h }), g = cv.getContext('2d');
		drawFrame(g, sz.w, sz.h, 0, true);
		const dest = ac.createMediaStreamDestination();
		const stream = new MediaStream([...cv.captureStream(30).getVideoTracks(), ...dest.stream.getAudioTracks()]);
		let rec;
		try { rec = new MediaRecorder(stream, Object.assign(kind.mime ? { mimeType: kind.mime } : {}, { videoBitsPerSecond: sz.bitrate, audioBitsPerSecond: 128000 })); } catch { return toast('This browser couldn’t start making the video.'); }
		const chunks = [];
		let stopped = false, timer = 0;
		rec.ondataavailable = (e) => { if (e.data && e.data.size) chunks.push(e.data); };
		const finish = () => { clearInterval(timer); stopSound(); S.exporting = null; };
		rec.onstop = () => {
			finish();
			if (stopped) { paint(); return toast('Stopped. Nothing was saved.'); }
			const type = (rec.mimeType || kind.mime || 'video/mp4').split(';')[0], blob = new Blob(chunks, { type });
			const name = Studio.fileName(S.name) + '.' + (/webm/.test(type) ? 'webm' : 'mp4');
			download(name, blob);
			if (S.made) URL.revokeObjectURL(S.made.url);
			S.made = { url: URL.createObjectURL(blob), blob, name, about: Studio.shapes[S.shape].label + (S.wa ? ' · WhatsApp' : '') + ' · ' + Studio.sizeLabel(blob.size) };
			S.sheet = null;
			paint();
		};
		S.exporting = { pct: 0, stop: () => { stopped = true; try { rec.stop(); } catch { finish(); paint(); } } };
		rec.start(1000);
		startSound(dest, 0);
		/* a timer, not frames: it keeps drawing while the window is behind another */
		timer = setInterval(() => {
			const t = Math.min(len(), nowT());
			drawFrame(g, sz.w, sz.h, t, t < 100);
			const pct = Math.floor((t / len()) * 100);
			if (S.exporting && pct !== S.exporting.pct) { S.exporting.pct = pct; paintSheet(); }
			if (t >= len() && rec.state === 'recording') { clearInterval(timer); setTimeout(() => { try { rec.stop(); } catch { /* stopped */ } }, 150); }
		}, 1000 / 30);
		paintSheet();
	}
	function viewerPage() {
		const m = S.made;
		const v = h('video.st-video', { src: m.url, controls: true, playsinline: true, preload: 'metadata' });
		const share = async () => {
			const file = new File([m.blob], m.name, { type: m.blob.type });
			if (navigator.canShare && navigator.canShare({ files: [file] })) {
				try { await navigator.share({ files: [file], title: m.name }); return; } catch (e) { if (e && e.name === 'AbortError') return; }
			}
			download(m.name, m.blob);
			toast('Sharing isn’t available here, so the video was downloaded again.');
		};
		return [h('div.st-head', h('button.st-icon', { type: 'button', 'aria-label': 'Keep editing', onclick: () => { v.pause(); S.made = null; paint(); } }, icon('back', 22)),
			h('div.st-title', h('small', 'Clip Studio'), h('b', 'Your video'))),
		h('div.st-viewer-stage', v),
		h('div.st-saved', icon('check', 18), 'Downloaded as ' + m.name + ' · ' + m.about),
		h('div.row.st-viewer-actions', h('button.btn.primary.big.grow', { type: 'button', onclick: share }, icon('share', 18), 'Share'),
			/* as the phone's mini player: keep watching in a small window over other tabs and apps */
			document.pictureInPictureEnabled ? h('button.btn.tonal.big', { type: 'button', 'aria-label': 'Play in a small window',
				onclick: async () => { try { if (document.pictureInPictureElement) await document.exitPictureInPicture(); else { await v.play(); await v.requestPictureInPicture(); } } catch { toast('This browser can’t play it in a small window.'); } } },
				icon('video', 18), 'Mini player') : null,
			h('button.btn.tonal.big.grow', { type: 'button', onclick: () => { v.pause(); S.made = null; paint(); } }, icon('edit', 18), 'Keep editing'))];
	}

	/* ---------- sheets: the side panel's parts on a narrow screen, and Export and Time frame everywhere */
	function sheet(title, sub, kids, onClose) {
		const panel = h('div.st-sheet', { role: 'dialog', 'aria-label': title },
			h('div.st-sheet-head', h('h3', title), h('button.st-icon', { type: 'button', 'aria-label': 'Close', onclick: onClose }, icon('close', 20))),
			sub ? h('p.small', sub) : null, ...kids);
		return h('div.st-scrim', { onclick: (e) => { if (e.target === e.currentTarget) onClose(); } }, panel);
	}
	function openSheet(name) { stopPlay(); S.sheet = name; paint(); }
	function paintSheet() {
		const close = () => { S.sheet = null; paint(); };
		const tool = { photo: () => sheet('Photo', null, [photoSection()], close), between: () => sheet('Between photos', null, [betweenSection(), lookSection()], close),
			words: () => sheet('Words', null, [wordsSection()], close), music: () => sheet('Music', null, [musicSection()], close),
			trim: () => trimSheet(false), cut: () => trimSheet(true), layer: layerSheet, export: exportSheet }[S.sheet];
		sheetHost.replaceChildren(tool ? tool() : '');
	}

	/* the categories along the bottom, and above the timeline what is chosen or the category's own tools */
	function paintTools() {
		tools.replaceChildren(...Studio.cats.map(([k, label, ic]) => h('button.st-tool' + (S.cat === k ? '.on' : ''), { type: 'button', 'aria-pressed': String(S.cat === k),
			onclick: () => { Object.assign(S, { cat: k, sel: -1, selW: null, selL: null }); paint(); } }, h('span.st-tool-ic', icon(ic, 20)), h('span', label))));
		const chip = (label, ic, onclick, o = {}) => h('button.st-chip' + (o.main ? '.main' : '') + (o.on ? '.on' : ''), { type: 'button', disabled: !!o.off, 'aria-pressed': o.on == null ? null : String(!!o.on), onclick },
			o.busy ? h('span.spinner', { 'aria-hidden': 'true' }) : ic ? icon(ic, 16) : null, label);
		const what = (t) => h('b.st-what', t), tip = (t) => h('span.st-tip', t);
		const i = S.sel, w = S.words.find((x) => x.id === S.selW), l = S.layers.find((x) => x.id === S.selL);
		let kids;
		if (i >= 0 && S.photos[i]) kids = [what('Photo ' + (i + 1) + ' · ' + (durs()[i] / 1000).toFixed(1) + ' s'),
			chip('Earlier', 'back', () => move(i, i - 1), { off: i === 0 }), chip('Later', 'chev', () => move(i, i + 1), { off: i === S.photos.length - 1 }),
			chip('Swap', 'photo', () => { swapAt = i; picker.multiple = false; picker.click(); picker.multiple = true; }), chip('Delete', 'trash', () => removePhoto(i)),
			S.fill ? tip('Drag it in the frame to choose the crop') : null];
		else if (w) kids = [what('Words · ' + shortTime(w.from) + '–' + shortTime(w.to)), chip('Edit', 'edit', () => openSheet('words')), chip('Delete', 'trash', () => deleteWords(w.id)), tip('Drag its ends to change when it shows')];
		else if (l) {
			const canGo = ['words', 'photos', 'music'].includes(l.kind);
			kids = [what(Studio.layers[l.kind].label + ' layer'), chip('Add layer', 'plus', () => openSheet('layer')), chip('Delete layer', 'trash', () => deleteLayer(l.id), { off: !canGo }), canGo ? null : tip('This layer is the clip itself')];
		} else kids = {
			canvas: () => [...Object.entries(Studio.shapes).map(([k, v]) => chip(v.label, null, () => { S.shape = k; paint(); }, { on: S.shape === k })), chip(S.fill ? 'Fill' : 'Fit', 'aspect', () => openSheet('between'))],
			trim: () => [chip('Trim the ends', 'cut', () => openSheet('trim'), { main: true }), chip('Cut out a middle part', 'cut', () => openSheet('cut')),
				S.cuts.length ? chip('Bring back ' + S.cuts.length + ' cut', 'restore', () => { stopPlay(); const back = S.cuts.reduce((t, [a, b]) => t + b - a, 0); S.cuts = []; rebuildSound(); S.to = Math.min(cur.ms, S.to + back); reDuck(); S.pps = 0; paint(); }) : null],
			picture: () => [chip('Add photos', 'plus', () => { swapAt = -1; picker.click(); }, { main: true }), chip(S.fetching ? 'Taking pictures…' : 'From the recording', 'film', fromRecording, { off: S.fetching, busy: S.fetching })],
			sound: () => [chip(S.music ? 'Music: ' + S.music.name : 'Add music', S.music ? 'music' : 'plus', () => { if (S.music) openSheet('music'); else { ensureLayer('music'); songPicker.click(); } }, { main: !S.music, busy: S.loadingMusic })],
			words: () => [chip('Add words', 'plus', addWords, { main: true }), tip(S.words.length ? S.words.length + ' on the video · tap one to change it' : 'Words show over the video at the playhead')],
			thumbnail: () => [chip('First picture', null, () => { S.thumb = null; paint(); }, { on: !S.thumb }),
				...S.photos.map((p, k) => h('button.st-thumb-pick' + (S.thumb === p.url ? '.on' : ''), { type: 'button', 'aria-pressed': String(S.thumb === p.url), 'aria-label': 'Photo ' + (k + 1) + ' as the thumbnail', style: { backgroundImage: 'url("' + p.url + '")' }, onclick: () => { S.thumb = p.url; paint(); } })),
				S.photos.length ? null : tip('Add photos to choose one as the thumbnail')],
			export: () => [chip('Export', 'export', () => openSheet('export'), { main: true }), tip('File name, resolution, WhatsApp or full size')],
		}[S.cat]();
		tlButtons.replaceChildren(...kids.filter(Boolean));
	}
	function paintHead() {
		const ic = (label, name, ok, fn) => h('button.st-icon', { type: 'button', 'aria-label': label, disabled: !ok, onclick: fn }, icon(name, 22));
		header.replaceChildren(
			h('button.st-icon', { type: 'button', 'aria-label': 'Close Clip Studio', onclick: () => dlg.dispatchEvent(new Event('cancel')) }, icon('close', 22)),
			h('div.st-title', h('small', 'Clip Studio'), h('b', clipName(c, r))),
			ic('Undo', 'undo', at > 0, undo), ic('Redo', 'redo', at < history.length - 1, redo),
			h('button.btn.primary.st-export', { type: 'button', onclick: () => { Object.assign(S, { cat: 'export' }); openSheet('export'); } }, icon('export', 18), 'Export'));
	}
	/* the side panel (a wide screen): the chosen thing's or the category's settings */
	function sideSections() {
		const w = S.words.find((x) => x.id === S.selW);
		if (S.sel >= 0 && S.photos[S.sel]) return [photoSection(), lookSection()];
		if (w) return [wordsSection()];
		return {
			canvas: () => [canvasSection(), lookSection(), betweenSection()], trim: () => [frameSection()], picture: () => [photoSection(), lookSection(), betweenSection()],
			sound: () => [musicSection()], words: () => [wordsSection()], thumbnail: () => [thumbSection()],
			export: () => [section('Export', h('p.small', 'Choose the file name and the resolution: full size, or WhatsApp for a small file.'), h('button.btn.primary', { type: 'button', onclick: () => openSheet('export') }, icon('export', 18), 'Export'))],
		}[S.cat]();
	}
	function paint() {
		if (S.made) { body.hidden = true; viewer.hidden = false; viewer.replaceChildren(...viewerPage()); sheetHost.replaceChildren(); return; }
		body.hidden = false; viewer.hidden = true;
		paintHead();
		side.replaceChildren(...sideSections());
		paintTools(); paintPlay(); paintLane(); paintSheet();
		requestAnimationFrame(frame);
	}

	/* ---------- the timeline's gestures: drag to move through, choose, resize and move photos */
	tl.addEventListener('pointerdown', (e) => {
		if (e.button !== 0 || e.target.closest('button')) return;
		const wgrip = e.target.closest('[data-wgrip]'), wbox = e.target.closest('.st-word');
		const grip = wgrip ? null : e.target.closest('.st-grip'), ph = e.target.closest('.st-photo');
		const x0 = e.clientX, t0 = S.t;
		/* the words: drag an end of the chosen one to change when it shows; tap one to choose it */
		if (wgrip || wbox) {
			const w = S.words.find((x) => x.id === Number(wbox.dataset.w)), base = w ? [w.from, w.to] : null;
			let moved = false;
			tl.setPointerCapture(e.pointerId);
			const mv2 = (ev) => {
				const dx = ev.clientX - x0;
				if (!moved && Math.abs(dx) > 6) { moved = true; stopPlay(); }
				if (!moved || !w) return;
				const d = Math.round(((dx / S.pps) * 1000) / 100) * 100;
				if (wgrip && wgrip.dataset.wgrip === 'from') w.from = Math.max(0, Math.min(base[1] - 300, base[0] + d));
				else if (wgrip) w.to = Math.min(len(), Math.max(base[0] + 300, base[1] + d));
				else seek(t0 - (dx / S.pps) * 1000);
				if (wgrip) { paintLane(); frame(); }
			};
			const up2 = () => {
				tl.removeEventListener('pointermove', mv2); tl.removeEventListener('pointerup', up2); tl.removeEventListener('pointercancel', up2);
				if (!moved && w) { Object.assign(S, { selW: S.selW === w.id ? null : w.id, sel: -1, selL: null, cat: 'words' }); }
				if (wgrip || !moved) { S.words = S.words.slice(); paint(); }
			};
			tl.addEventListener('pointermove', mv2); tl.addEventListener('pointerup', up2); tl.addEventListener('pointercancel', up2);
			return;
		}
		let mode = grip ? 'grip' : 'wait', timer = 0;
		const base = durs(), i = ph ? Number(ph.dataset.i) : -1;
		tl.setPointerCapture(e.pointerId);
		if (!grip && ph) timer = setTimeout(() => { if (mode === 'wait') { mode = 'move'; ph.classList.add('lifted'); if (navigator.vibrate) navigator.vibrate(10); } }, e.pointerType === 'mouse' ? 250 : 400);
		const mv = (ev) => {
			const dx = ev.clientX - x0;
			if (mode === 'wait' && Math.abs(dx) > 6) { if (ph && e.pointerType === 'mouse') { mode = 'move'; ph.classList.add('lifted'); } else { mode = 'scrub'; clearTimeout(timer); stopPlay(); } }
			if (mode === 'scrub') seek(t0 - (dx / S.pps) * 1000);
			else if (mode === 'grip') resize(Number(grip.dataset.grip), Math.round(((dx / S.pps) * 1000) / 100) * 100, base);
			else if (mode === 'move') { const el = lane.querySelector('.st-photo[data-i="' + i + '"]'); if (el) el.style.transform = 'translate(' + dx + 'px,-6px)'; }
		};
		const up = (ev) => {
			clearTimeout(timer);
			tl.removeEventListener('pointermove', mv); tl.removeEventListener('pointerup', up); tl.removeEventListener('pointercancel', up);
			if (mode === 'wait' && ph) { Object.assign(S, { sel: S.sel === i ? -1 : i, selW: null, selL: null, cat: 'picture' }); paint(); } else if (mode === 'move') {
				const x = (ev.clientX - tl.getBoundingClientRect().left - center()) / S.pps * 1000 + S.t;
				let acc = 0, to = base.length - 1;
				for (let k = 0; k < base.length; k++) { if (x < acc + base[k]) { to = k; break; } acc += base[k]; }
				if (to === i) paintLane(); else move(i, to);
			} else if (mode === 'grip') paint();
		};
		tl.addEventListener('pointermove', mv); tl.addEventListener('pointerup', up); tl.addEventListener('pointercancel', up);
	});
	tl.addEventListener('wheel', (e) => {
		e.preventDefault();
		if (e.ctrlKey || e.metaKey) { S.autoFit = false; S.pps = Math.max(2, Math.min(400, S.pps * Math.exp(-e.deltaY / 300))); paintLane(); frame(); } else { stopPlay(); seek(S.t + ((e.deltaX || e.deltaY) / S.pps) * 1000); }
	}, { passive: false });
	/* two fingers spread or pinch to zoom the timeline */
	const touches = new Map();
	let pinch = null;
	tl.addEventListener('touchstart', (e) => { if (e.touches.length === 2) pinch = { d: Math.abs(e.touches[0].clientX - e.touches[1].clientX), pps: S.pps }; }, { passive: true });
	tl.addEventListener('touchmove', (e) => { if (pinch && e.touches.length === 2) { const dd = Math.abs(e.touches[0].clientX - e.touches[1].clientX); S.autoFit = false; S.pps = Math.max(2, Math.min(400, (pinch.pps * dd) / Math.max(10, pinch.d))); paintLane(); frame(); } }, { passive: true });
	tl.addEventListener('touchend', () => { pinch = null; touches.clear(); });
	tl.addEventListener('keydown', (e) => {
		if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') { e.preventDefault(); stopPlay(); seek(S.t + (e.key === 'ArrowLeft' ? -1 : 1) * (e.shiftKey ? 5000 : 1000)); }
		else if (e.key === 'Home') { e.preventDefault(); seek(0); } else if (e.key === 'End') { e.preventDefault(); seek(len()); }
	});
	tl.addEventListener('dblclick', (e) => { if (!e.target.closest('.st-photo')) { S.pps = 0; S.autoFit = true; paintLane(); frame(); } });

	/* Space plays; keys don't reach the page underneath (its Space makes a clip) */
	dlg.addEventListener('keydown', (e) => {
		const tg = e.target;
		const typing = tg && (/^(INPUT|TEXTAREA|SELECT)$/.test(tg.tagName) && tg.type !== 'range' && tg.type !== 'checkbox');
		if (e.key === ' ' && !typing && !S.made && !S.exporting && (!tg || tg.tagName !== 'BUTTON')) { e.preventDefault(); toggle(); }
		if ((e.ctrlKey || e.metaKey) && (e.key === 'z' || e.key === 'Z' || e.key === 'y') && !typing && !S.made && !S.exporting) { e.preventDefault(); if (e.key === 'y' || e.shiftKey) redo(); else undo(); }
		if (e.key !== 'Escape') e.stopPropagation();
	});
	/* photos dragged in from the computer */
	dlg.addEventListener('dragover', (e) => { if (e.dataTransfer && Array.from(e.dataTransfer.types || []).includes('Files')) { e.preventDefault(); dlg.classList.add('dropping'); } });
	dlg.addEventListener('dragleave', (e) => { if (e.target === dlg || !dlg.contains(e.relatedTarget)) dlg.classList.remove('dropping'); });
	dlg.addEventListener('drop', (e) => {
		e.preventDefault(); dlg.classList.remove('dropping');
		const files = Array.from((e.dataTransfer && e.dataTransfer.files) || []);
		/* dropped on the timeline: in at that moment */
		let at = S.photos.length;
		if (tl.contains(e.target) && S.photos.length) {
			const x = ((e.clientX - tl.getBoundingClientRect().left - center()) / S.pps) * 1000 + S.t, ds = durs();
			let acc = 0; at = 0;
			for (const ms of ds) { if (x < acc + ms / 2) break; acc += ms; at++; }
		}
		addFiles(files, at);
	});
	/* the chosen photo, filling the picture: drag it in the frame to choose which part shows */
	prev.addEventListener('pointerdown', (e) => {
		const i = S.sel;
		if (e.button !== 0 || i < 0 || !S.photos[i] || !S.fill || S.playing) return;
		e.preventDefault(); prev.setPointerCapture(e.pointerId);
		let lx = e.clientX, ly = e.clientY;
		const mv = (ev) => {
			const p = S.photos[i];
			S.photos[i] = Object.assign({}, p, { fx: Math.max(-1, Math.min(1, (p.fx || 0) - ((ev.clientX - lx) / prev.clientWidth) * 2)), fy: Math.max(-1, Math.min(1, (p.fy || 0) - ((ev.clientY - ly) / prev.clientHeight) * 2)) });
			lx = ev.clientX; ly = ev.clientY; frame();
		};
		const up = () => { prev.removeEventListener('pointermove', mv); prev.removeEventListener('pointerup', up); prev.removeEventListener('pointercancel', up); };
		prev.addEventListener('pointermove', mv); prev.addEventListener('pointerup', up); prev.addEventListener('pointercancel', up);
	});
	const ro = new ResizeObserver(() => { if (dlg.isConnected) { paintLane(); frame(); } });
	ro.observe(tl); ro.observe(prevBox);
	dlg.addEventListener('close', () => ro.disconnect());

	document.body.append(dlg);
	paint();
	return dlg;
}

/* =============================================================== a session's own page */

/*
 * A session's own page, as in the app (mock-ups A2–A6, U1–U3): opened by tapping a session row.
 * The Session card (length, clips, how many are extracted, where the clips fall, and the clip
 * list button), then the numbered clips, each with Edit audio, Clip to Clip Studio, Extract video and Download.
 * Only the controller asks the PC for video; listeners send their clip list to the booth.
 */
const sentList = (file) => (settings.sentLists || {})[file] || null;
function markSent(file, ids) {
	settings.sentLists = { ...(settings.sentLists || {}), [file]: { at: Date.now(), clips: ids.length, ids } };
	saveSettings();
}
/** A listener's own clip list for [file], to the booth: it shows on the PC under this browser's name. */
async function submitList(file) {
	if (state.link !== 'connected') return toast('Connect to the PC first.');
	const one = clipListsByFile().find((x) => x.file === file);
	if (!one) return toast('This recording has no clips to send.');
	const res = await command('list.submit', { file, clips: one.merged.clips.map(boothClipJson) });
	if (res.ok) { markSent(file, one.merged.clips.map((c) => c.id)); toast('On the booth, under your name.'); render(); }
	else if (res.error === 'not_allowed') toast("The booth hasn't let this browser send clip lists.");
	else if (res.error === 'no_controller') toast('Nobody can send clip lists until the booth chooses a controller.');
	else if (res.error === 'use_sync') sendClipListNow(file);
	else toast("Couldn't send the clip list. Try again.");
}
/** Brings a clip's finished video from the PC as a download: 720p (made on the PC first) or full size. */
async function downloadVideo(job, quality, name) {
	const small = quality === '720' || quality === '1080';
	toast(small ? 'Asking the PC for the ' + quality + 'p copy…' : 'Asking the PC for the video…');
	for (let tries = 0; tries < 2400; tries++) {
		const res = await command('video.fetch', { job: job.id, quality: small ? quality : 'full' });
		if (!res.ok) {
			return toast(res.error === 'not_controller' || res.error === 'no_controller' ? 'Only the controller can get video from the PC.'
				: res.error === 'unknown_job' ? "The PC doesn't have this video any more. Extract it again." : "Couldn't get the video. Try again.");
		}
		const d = res.data || {};
		if (d.state === 'making') { await new Promise((ok) => setTimeout(ok, 1500)); continue; }
		const called = ((name || (d.name || 'Clip').replace(/\.mp4$/i, '')) + ' · ' + qualityName(job, quality) + '.mp4').replace(/[\\/:*?"<>|]/g, '_');
		const a = h('a', { href: '/video/' + encodeURIComponent(d.token), download: called });
		document.body.append(a); a.click(); a.remove();
		return toast('Downloading ' + called + '.');
	}
	toast('The phone copy is taking too long. Try again later.');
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
				if (p.look === 'corner') { g.fillStyle = '#fff'; VS.roundRect(g, b.x - 5 * u, b.y - 5 * u, b.w + 10 * u, b.h + 10 * u, r + 4 * u); g.fill(); }
			}
			VS.roundRect(g, b.x, b.y, b.w, b.h, r); g.clip();
			if (p.look === 'full') { g.fillStyle = '#000'; g.fillRect(0, 0, w, h); }
			const s = Math.max(b.w / p.img.naturalWidth, b.h / p.img.naturalHeight) * grow;
			const dw = p.img.naturalWidth * s, dh = p.img.naturalHeight * s;
			g.drawImage(p.img, b.x + b.w / 2 - dw / 2, b.y + b.h / 2 - dh / 2, dw, dh);
			g.restore();
		}
	},
	band(g, text, x, y, pad, bg, ink, u) {
		const tw = g.measureText(text).width, asc = parseFloat(g.font) * 0.8, desc = parseFloat(g.font) * 0.25;
		g.save();
		if (bg) { g.fillStyle = bg; VS.roundRect(g, x - pad, y - asc - pad * 0.6, tw + pad * 2, asc + desc + pad * 1.2, 8 * u); g.fill(); }
		else { g.shadowColor = 'rgba(0,0,0,.8)'; g.shadowBlur = 6 * u; g.shadowOffsetY = 2 * u; }
		g.fillStyle = ink; g.fillText(text, x, y);
		g.restore();
	},
	/** The words showing at t: titles near the top, lower thirds at the lower left, texts in the middle. */
	drawWords(g, w, h, words) {
		const u = Math.min(w, h) / 1080, blue = 'rgb(0,71,135)', font = (px, bold) => (bold ? '700 ' : '400 ') + Math.round(px) + 'px "Roboto Flex", system-ui, sans-serif';
		g.textBaseline = 'alphabetic';
		for (const b of words) {
			const bg = b.look === 'white' ? '#fff' : b.look === 'plain' ? null : blue, ink = b.look === 'white' ? 'rgb(20,20,24)' : '#fff';
			if (b.kind === 'lower') {
				g.font = font(46 * u, true);
				const x = 64 * u, y2 = h - 90 * u, y1 = b.line2 ? y2 - 70 * u : y2;
				VS.band(g, b.text, x, y1, 18 * u, bg, ink, u);
				if (b.line2) { g.font = font(34 * u, false); VS.band(g, b.line2, x, y2 + 8 * u, 14 * u, b.look === 'plain' ? null : 'rgba(240,240,240,.92)', b.look === 'plain' ? '#fff' : 'rgb(20,20,24)', u); }
			} else if (b.kind === 'title') {
				g.font = font(64 * u, true);
				VS.band(g, b.text, (w - g.measureText(b.text).width) / 2, 150 * u, 22 * u, bg, ink, u);
			} else {
				g.font = font(52 * u, true);
				VS.band(g, b.text, (w - g.measureText(b.text).width) / 2, h / 2 + 20 * u, 20 * u, bg, ink, u);
			}
		}
	},
	/** One frame: the video (moved left while a photo is beside the speaker), the photos, the words. */
	drawFrame(g, w, h, video, P, t) {
		g.fillStyle = '#000'; g.fillRect(0, 0, w, h);
		const shift = 0.25 * w * VS.beside(P.photos, t);
		if (video && video.readyState >= 2) g.drawImage(video, -shift, 0, w, h);
		const words = P.words.filter((b) => t >= b.from && t < b.to);
		VS.drawPhotos(g, w, h, P.photos.filter((p) => t >= p.from && t < p.to), t, words.some((b) => b.kind === 'lower'));
		VS.drawWords(g, w, h, words);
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

/** Opens Clip Studio on clip c's extracted video (job j on the PC). */
async function openVideoStudio(r, c, j, file) {
	if (document.querySelector('dialog.studio')) return;
	toast('Opening the video from the PC…');
	const res = await command('video.fetch', { job: j.id, quality: 'full' });
	if (!res.ok || !res.data || res.data.state !== 'ready') {
		return toast(res.error === 'not_controller' || res.error === 'no_controller' ? 'Only the controller can get video from the PC.'
			: res.error === 'unknown_job' ? "The PC doesn't have this video any more. Extract it again." : "Couldn't open the video. Try again.");
	}
	player.stop();
	const saved = await VS.load(j.id);
	videoStudioDialog(r, c, j, file, '/video/' + encodeURIComponent(res.data.token), saved).showModal();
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

/**
 * Play video: the clip's extracted video from the PC, in the sound player's own sheet, so switching
 * between them is one player changing its picture. The same head (the clip's name, ×), the video
 * where the sound has its picture, the same seek strip (the clip's sound, played part blue), the
 * time in large figures with the time left, back 5 s / Play / forward 5 s, the status line, and
 * Switch to audio (where the sound has Switch to video) and the same tiles: Edit audio, Clip to
 * Clip Studio, Edit note, Share. Mini player (or a swipe down, or Escape) keeps it playing in a bar
 * above the tabs; Stop playing ends it.
 * [atKeptMs] starts it part way in (when it was switched to from the sound player).
 */
/** The video playing now, full or small: { leave } ends it. */
let watching = null;
async function watchVideo(r, c, j, file, atKeptMs) {
	if (document.querySelector('dialog.watch[open]')) return;
	if (watching) watching.leave();
	const res = await command('video.fetch', { job: j.id, quality: 'full' });
	if (!res.ok || !res.data || res.data.state !== 'ready') {
		return toast(res.error === 'not_controller' || res.error === 'no_controller' ? 'Only the controller can get video from the PC.'
			: res.error === 'unknown_job' ? "The PC doesn't have this video any more. Extract it again." : "Couldn't open the video. Try again.");
	}
	player.stop();
	const key = clipKey(r, c), name = shortName(c), lenMs = keptMs(c);
	const v = h('video.watch-video', { src: '/video/' + encodeURIComponent(res.data.token), playsinline: true, autoplay: true, preload: 'auto' });
	if (atKeptMs) v.addEventListener('loadedmetadata', () => { v.currentTime = Math.min(v.duration || 0, atKeptMs / 1000); }, { once: true });
	const dlg = h('dialog.sheet.player-sheet.watch', { 'aria-labelledby': 'watch-title' });
	let mini = null;
	const leave = () => {
		v.pause(); v.removeAttribute('src'); v.load();
		if (mini) { mini.remove(); mini = null; }
		dlg.close(); dlg.remove(); if (watching && watching.dlg === dlg) watching = null; render();
	};
	/* Mini player: the picture moves to a bar above the tabs and plays on; a tap on it brings the player back */
	const minimize = () => {
		if (mini) return;
		const fill = h('div.mini-fill'), line = h('div.mini-sub');
		const playIc = h('button.mini-play', { type: 'button', onclick: (e) => { e.stopPropagation(); toggle(); } });
		const shot = h('div.vmini-pic');
		mini = h('div.mini-player.vmini', { role: 'region', 'aria-label': 'Mini video player' },
			h('div.mini-progress', { 'aria-hidden': 'true' }, fill),
			h('div.mini-row', shot,
				h('button.mini-open', { type: 'button', 'aria-label': 'Open the video player: ' + name, onclick: restore }, h('span.mini-title', name), line),
				playIc,
				h('button.mini-stop', { type: 'button', 'aria-label': 'Stop playing', onclick: leave }, icon('close', 20))));
		shot.append(v);
		dlg.close();
		document.body.append(mini);
		let was = null;
		const tick = () => {
			if (!mini || !mini.isConnected) return;
			/* a clip's sound started somewhere else: the video gives way */
			if (player.key && !player.paused) return leave();
			const sp = total(), now = Math.min(sp, v.currentTime * 1000);
			fill.style.transform = 'scaleX(' + now / sp + ')';
			const t = (v.paused ? 'Paused' : 'Video') + ' · ' + playTime(now) + ' / ' + playTime(sp);
			if (line.textContent !== t) line.textContent = t;
			if (was !== v.paused) { was = v.paused; playIc.replaceChildren(icon(v.paused ? 'play' : 'pause', 20)); playIc.setAttribute('aria-label', v.paused ? 'Play' : 'Pause'); }
			requestAnimationFrame(tick);
		};
		tick();
	};
	const restore = () => {
		if (!mini) return;
		frame.prepend(v); mini.remove(); mini = null;
		dlg.showModal();
	};
	watching = { leave, dlg };
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); minimize(); });
	dlg.addEventListener('click', (e) => { if (e.target === dlg) minimize(); });
	dragDown(dlg, minimize);
	const toAudio = () => {
		const at = keptToTime(c, Math.round(v.currentTime * 1000));
		leave();
		player.play(key, r.file, c.startMs, c.endMs, at, c.skips);
		view.fullPlayer = true; render();
	};
	const total = () => (v.duration && isFinite(v.duration) ? v.duration * 1000 : lenMs) || 1;
	const seekTo = (ms) => { v.currentTime = Math.max(0, Math.min(total(), ms)) / 1000; };
	const toggle = () => { if (v.paused) { if (v.currentTime * 1000 >= total() - 50) v.currentTime = 0; v.play().catch(() => {}); } else v.pause(); };

	/* the seek strip, drawn as the sound player's: the clip's sound, the part played blue */
	let scrub = null;
	const canvas = h('canvas.seek-canvas', { 'aria-hidden': 'true' });
	const seek = h('div.seek-wave', { role: 'slider', tabindex: '0', 'aria-label': 'Position in ' + name, 'aria-valuemin': '0' }, canvas);
	const big = h('span.player-time'), left = h('span.player-left');
	const playBtn = h('button.player-play', { type: 'button', 'aria-label': 'Pause', onclick: toggle }, icon('pause', 34));
	const status = h('span', '');
	const statusIcon = h('span.mix-icon');
	const frame = h('button.watch-frame', { type: 'button', 'aria-label': 'Play or pause the video', onclick: toggle }, v,
		h('span.hero-play.watch-paused', { 'aria-hidden': 'true' }, icon('play', 30)));
	let wasPaused = null;
	const draw = () => {
		const sp = total(), now = scrub !== null ? scrub : Math.min(sp, v.currentTime * 1000);
		big.textContent = playTime(now); big.classList.toggle('scrubbing', scrub !== null);
		left.textContent = playTime(sp - now) + ' left';
		seek.setAttribute('aria-valuemax', String(Math.round(sp / 1000)));
		seek.setAttribute('aria-valuenow', String(Math.round(now / 1000)));
		seek.setAttribute('aria-valuetext', playTime(now) + ' of ' + playTime(sp));
		if (wasPaused !== v.paused) {
			wasPaused = v.paused;
			playBtn.replaceChildren(icon(v.paused ? 'play' : 'pause', 34)); playBtn.setAttribute('aria-label', v.paused ? 'Play' : 'Pause');
			frame.classList.toggle('paused', v.paused);
			statusIcon.replaceChildren(icon(v.paused ? 'pause' : 'video', 20));
			status.textContent = v.paused ? 'Paused' : 'Playing the video from the PC';
		}
		const p = canvasPen(canvas);
		if (!p) return;
		const w = waveFor(r.file, c.startMs, c.endMs);
		const { g, w: W, h: H } = p, pad = 12, inner = W - pad * 2;
		const px = pad + now / sp * inner, top = 22, foot = H - 10, mid = (top + foot) / 2;
		if (!w || !w.env) {
			const bh = 8, y = mid - bh / 2;
			g.fillStyle = tokenColour('--control'); roundRect(g, pad, y, inner, bh, bh / 2);
			g.fillStyle = tokenColour('--blue-ink'); roundRect(g, pad, y, Math.max(bh, px - pad), bh, bh / 2);
		} else {
			const bars = Math.max(20, Math.floor(inner / 5)), bw = inner / bars, room = foot - top - 6;
			for (let k = 0; k < bars; k++) {
				const a = Math.max(0.06, Math.min(1, (loudAt(w, keptToTime(c, sp * k / bars)) || 0.05) * 1.6));
				const x = pad + k * bw, bh = a * room;
				g.fillStyle = tokenColour(x + bw / 2 <= px ? '--blue-ink' : '--line-strong');
				roundRect(g, x + bw * 0.2, mid - bh / 2, bw * 0.6, bh, bw * 0.3);
			}
		}
		g.fillStyle = tokenColour('--text');
		if (w && w.env) g.fillRect(px - 1, top, 2, foot - top - 4); else g.fillRect(px - 1, mid - 12, 2, 24);
		if (scrub !== null) { g.beginPath(); g.arc(px, mid, 7, 0, Math.PI * 2); g.fill(); timeBubble(g, W, px, 1, playTime(now)); }
	};
	seek.addEventListener('pointerdown', (e) => {
		if (e.button !== 0) return;
		const rect = seek.getBoundingClientRect(), pad = 12;
		const msAt = (x) => Math.round(Math.max(0, Math.min(1, (x - rect.left - pad) / (rect.width - pad * 2))) * total());
		scrub = msAt(e.clientX);
		seek.setPointerCapture(e.pointerId);
		const move = (ev) => { scrub = msAt(ev.clientX); };
		const up = () => {
			seek.removeEventListener('pointermove', move); seek.removeEventListener('pointerup', up); seek.removeEventListener('pointercancel', up);
			const to = scrub; scrub = null; seekTo(to);
		};
		seek.addEventListener('pointermove', move); seek.addEventListener('pointerup', up); seek.addEventListener('pointercancel', up);
		e.preventDefault();
	});
	seek.addEventListener('keydown', (e) => {
		const d = { ArrowLeft: -5000, ArrowDown: -5000, ArrowRight: 5000, ArrowUp: 5000, PageDown: -30000, PageUp: 30000 }[e.key];
		if (e.key === 'Home') seekTo(0); else if (e.key === 'End') seekTo(total() - 1000); else if (d) seekTo(v.currentTime * 1000 + d); else return;
		e.preventDefault();
	});

	const round = (ic, label, onclick) => h('button.player-round', { type: 'button', 'aria-label': label, onclick }, icon(ic, 28));
	const pill = (ic, label, kind, onclick) => h('button.player-pill' + (kind ? '.' + kind : ''), { type: 'button', onclick }, ic ? icon(ic, 20) : null, label);
	dlg.append(h('div.sheet-body',
		playerTop("Playing the clip's video", minimize, leave),
		frame,
		h('div.player-heading', h('h2.card-title#watch-title', { tabindex: '-1', autofocus: true }, clipName(c, r)),
			h('div.small', ['Video', j.height ? j.height + 'p' : null, clockAt(r, c.startMs), dayLabel(r.startedAt)].filter(Boolean).join(' · '))),
		h('div.player-sound', seek, h('div.player-times', big, left)),
		h('div.player-transport',
			round('back5', 'Back 5 seconds', () => seekTo(v.currentTime * 1000 - 5000)),
			playBtn,
			round('fwd5', 'Forward 5 seconds', () => seekTo(v.currentTime * 1000 + 5000))),
		h('div.mix-line', { role: 'status' }, statusIcon, status),
		h('div.player-pills', pill('music', 'Switch to audio', 'primary', toAudio)),
		/* the same four as the sound player's: Edit audio, Clip to Clip Studio (the video), Edit note, Share (the video) */
		playerTiles([
			['Edit audio', 'cut', () => { leave(); openEditor(r, c); }],
			['Clip to Clip Studio', 'film', () => { leave(); openVideoStudio(r, c, j, file); }],
			['Edit note', 'edit', () => { leave(); view.sheet = { clip: key }; view.sheetMode = 'note'; render(); }],
			['Share', 'share', () => askDownload(j, name, lenMs)]])));
	document.body.append(dlg);
	dlg.showModal();
	whileShown(dlg, draw);
}

function videoStudioDialog(r, c, j, file, src, saved) {
	const loadImage = (url) => new Promise((ok) => { const img = new Image(); img.onload = () => ok(img); img.onerror = () => ok(null); img.src = url; });
	const P = { words: [], photos: [] };
	const S = { t: 0, total: 1, playing: false, group: 'Words', picked: null, sheet: null, exporting: null, base: '', drag: null };
	const video = h('video', { src, preload: 'auto', playsinline: true });
	video.muted = false;
	let ac = null, srcNode = null;
	const audio = () => {
		if (!ac) { ac = new (window.AudioContext || window.webkitAudioContext)(); srcNode = ac.createMediaElementSource(video); srcNode.connect(ac.destination); }
		ac.resume();
		return ac;
	};
	const dlg = h('dialog.studio.vstudio', { 'aria-label': 'Clip Studio on the video' });
	const changed = () => JSON.stringify(strip(P)) !== S.base;
	const strip = (x) => ({ words: x.words, photos: x.photos.map(({ img, url, blob, ...p }) => p) });
	const close = () => {
		if (S.exporting) return;
		video.pause(); clearInterval(tick);
		if (ac) ac.close().catch(() => {});
		for (const p of P.photos) if (p.url) URL.revokeObjectURL(p.url);
		dlg.close(); dlg.remove();
	};
	const tryClose = () => { if (changed()) { S.sheet = 'leave'; paint(); } else close(); };
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); if (S.sheet) { S.sheet = null; paint(); } else tryClose(); });

	/* the picture */
	const cv = h('canvas.st-canvas.vs-canvas', { width: 1280, height: 720, 'aria-label': 'The video, with what you added. Click to play or pause' });
	const g = cv.getContext('2d');
	const draw = () => VS.drawFrame(g, cv.width, cv.height, video, P, S.t);
	video.addEventListener('loadedmetadata', () => {
		S.total = Math.max(1, Math.round(video.duration * 1000));
		if (video.videoWidth) { const k = Math.min(1, 1280 / video.videoWidth); cv.width = Math.round(video.videoWidth * k); cv.height = Math.round(video.videoHeight * k); }
		paint();
	});
	video.addEventListener('seeked', draw);
	video.addEventListener('loadeddata', draw);
	video.addEventListener('ended', () => { S.playing = false; paint(); });
	const tick = setInterval(() => {
		if (!S.playing || S.exporting) return;
		S.t = Math.round(video.currentTime * 1000);
		draw(); paintTime();
	}, 1000 / 30);
	const seek = (t) => { S.t = Math.max(0, Math.min(S.total, Math.round(t))); video.currentTime = S.t / 1000; draw(); paintTime(); };
	const play = () => {
		if (S.playing) { video.pause(); S.playing = false; } else { audio(); if (S.t >= S.total - 50) seek(0); video.play().catch(() => {}); S.playing = true; }
		paint();
	};

	/* a corner photo picked and showing: drag it on the picture to a corner */
	cv.addEventListener('pointerdown', (e) => {
		const p = P.photos.find((x) => x.id === S.picked);
		const box = cv.getBoundingClientRect();
		if (p && p.look === 'corner' && S.t >= p.from && S.t < p.to) { S.drag = { p, x: e.clientX, y: e.clientY, box, moved: false }; cv.setPointerCapture(e.pointerId); }
		else S.drag = { click: true };
	});
	cv.addEventListener('pointermove', (e) => {
		const d = S.drag;
		if (!d || !d.p) return;
		if (Math.hypot(e.clientX - d.x, e.clientY - d.y) > 8) d.moved = true;
		if (!d.moved) return;
		const corner = (e.clientY - d.box.top < d.box.height / 2 ? 't' : 'b') + (e.clientX - d.box.left < d.box.width / 2 ? 'l' : 'r');
		if (corner !== d.p.corner) { d.p.corner = corner; draw(); }
	});
	cv.addEventListener('pointerup', () => { const d = S.drag; S.drag = null; if (d && (d.click || !d.moved)) play(); else paint(); });

	/* ---------- words and photos */
	const newWord = (kind) => {
		const at = Math.max(0, Math.min(S.t, S.total - 1000));
		return kind === 'title' ? { id: newId(), kind, text: '', line2: '', look: 'blue', from: 0, to: Math.min(S.total, 5000) }
			: kind === 'lower' ? { id: newId(), kind, text: '', line2: '', look: 'blue', from: at, to: Math.min(S.total, at + 8000) }
				: { id: newId(), kind, text: '', line2: '', look: 'plain', from: at, to: Math.min(S.total, at + 5000) };
	};
	const lowerNames = () => { try { return JSON.parse(localStorage.getItem('od.lowerNames') || '[]'); } catch { return []; } };
	const keepName = (n) => { if (n) localStorage.setItem('od.lowerNames', JSON.stringify([n, ...lowerNames().filter((x) => x.toLowerCase() !== n.toLowerCase())].slice(0, 12))); };
	async function photoFrom(blob) {
		const url = URL.createObjectURL(blob), img = await loadImage(url);
		if (!img) { URL.revokeObjectURL(url); return null; }
		return { url, img, blob };
	}
	function addPhotos(list, each) {
		let at = Math.max(0, Math.min(S.t, S.total - 1000));
		let added = 0;
		for (const x of list) {
			if (at >= S.total - 300) { URL.revokeObjectURL(x.url); continue; }
			P.photos.push({ id: newId(), look: 'corner', corner: 'tr', size: 'm', from: at, to: Math.min(S.total, at + each), zoom: true, fade: true, ...x });
			at += each; added++;
		}
		if (added < list.length) toast((list.length - added) + " didn't fit before the end of the video.");
		const first = P.photos[P.photos.length - added];
		if (first) { S.picked = first.id; S.group = 'Picture'; seek(first.from); }
		S.sheet = null; paint();
	}
	const picker = h('input', { type: 'file', accept: 'image/*', multiple: true, hidden: true });
	let pickFor = null;
	picker.addEventListener('change', async () => {
		const files = Array.from(picker.files || []).filter((f) => /^image\//.test(f.type)); picker.value = '';
		const got = [];
		for (const f of files) { const x = await photoFrom(f); if (x) got.push(x); }
		if (got.length < files.length) toast('Some of those couldn’t be opened as pictures.');
		pickFor && pickFor(got); pickFor = null;
	});
	const choose = (multiple, then) => { picker.multiple = multiple; pickFor = then; picker.click(); };
	/** pictures of the service: about a dozen over the whole recording, from the PC */
	async function stills() {
		if (state.link !== 'connected') { toast('Connect to the PC to take pictures from the recording.'); return []; }
		const o = obsRecordings().find((x) => x.file === file);
		const total = (o && o.durationMs) || 0;
		if (!total) return [];
		const res = await command('recording.frames', { file, times: Array.from({ length: 12 }, (_, i) => Math.round(total * (i + 1) / 13)), width: 1920 });
		if (!res.ok) { toast('The PC couldn’t take pictures from the recording.'); return []; }
		const got = [];
		for (const f of (res.data && res.data.frames) || []) {
			try { const resp = await fetch('/frame/' + encodeURIComponent(f.token)); if (resp.ok) { const x = await photoFrom(await resp.blob()); if (x) got.push(x); } } catch { /* skip it */ }
		}
		return got;
	}

	/* ---------- the parts of the page */
	const seg = (label, options, value, set) => h('div.st-seg', { role: 'radiogroup', 'aria-label': label },
		options.map(([v, text]) => h('button' + (v === value ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(v === value), onclick: () => set(v) }, text)));
	const switchRow = (label, sub, on, set) => h('label.st-switch-row', h('span.grow', h('span', label), sub ? h('small', sub) : null),
		h('input', { type: 'checkbox', role: 'switch', checked: on, onchange: (e) => set(e.target.checked) }));
	const sheet = (title, kids, onClose = () => { S.sheet = null; paint(); }) => h('div.st-scrim', { onclick: (e) => { if (e.target === e.currentTarget) onClose(); } },
		h('div.st-sheet.mk-sheet', { role: 'dialog', 'aria-label': title }, h('button.mk-grab', { type: 'button', 'aria-label': 'Close', onclick: onClose }), h('div.st-sheet-head', h('h3', title)), ...kids));
	const tool = (label, ic, onclick, on) => h('button.vs-tool' + (on ? '.on' : ''), { type: 'button', onclick }, icon(ic, 20), h('span', label));

	const timeEl = h('div.st-time');
	const headEl = h('div.vs-headwrap'), stageEl = h('div.vs-stage'), tracksEl = h('div.vs-tracks'), toolsEl = h('div.vs-tools-wrap'), sheetEl = h('div.st-sheet-host');
	dlg.append(picker, h('div.vs-body', headEl, h('div.vs-main', stageEl, tracksEl), toolsEl), sheetEl);

	function paintTime() {
		const tenths = (ms) => { const x = Math.max(0, Math.round(ms / 100)); return Math.floor(x / 600) + ':' + pad2(Math.floor(x / 10) % 60) + '.' + (x % 10); };
		timeEl.replaceChildren(h('b', tenths(S.t)), h('span', ' / ' + tenths(S.total)));
		const ph = tracksEl.querySelector('.vs-playhead');
		if (ph) ph.style.left = 'calc(78px + (100% - 78px) * ' + (S.t / S.total).toFixed(5) + ')';
	}
	function paintHead() {
		headEl.replaceChildren(h('div.st-head',
			h('button.st-icon', { type: 'button', 'aria-label': 'Close Clip Studio', onclick: tryClose }, icon('close', 22)),
			h('div.st-title', h('small', 'Clip Studio · ' + (c.number ? 'Clip ' + c.number : 'the video')), h('b', c.note || shortName(c))),
			h('button.st-icon', { type: 'button', 'aria-label': 'What’s in this video', onclick: () => { S.sheet = 'whatsin'; paint(); } }, icon('moreV', 22)),
			h('button.vs-save', { type: 'button', disabled: !!S.exporting, onclick: () => { S.sheet = 'save'; paint(); } }, 'Save')));
	}
	function paintStage() {
		stageEl.replaceChildren(h('div.st-frame.vs-frame', cv,
			S.playing ? null : h('button.vs-bigplay', { type: 'button', 'aria-label': 'Play', onclick: play }, icon('play', 30))));
		paintTime();
		draw();
	}
	/** a block on a track: drag the middle to move it, its ends (when picked) to change when it shows */
	function block(item, cls, label, picked, onPick, thumb) {
		const el = h('div.vs-block.' + cls + (picked ? '.on' : ''), { tabindex: 0, role: 'button', 'aria-label': label + ', ' + clipLength(item.from) + ' to ' + clipLength(item.to),
			style: { left: (item.from / S.total * 100) + '%', width: Math.max(1.5, (item.to - item.from) / S.total * 100) + '%' } },
		thumb ? h('img', { src: thumb, alt: '' }) : h('span', label));
		el.addEventListener('keydown', (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onPick(); } });
		const grab = (mode) => (e) => {
			e.stopPropagation();
			const lane = el.parentElement.getBoundingClientRect(), x0 = e.clientX, f0 = item.from, t0 = item.to;
			let moved = false;
			const mv = (ev) => {
				const d = Math.round((ev.clientX - x0) / lane.width * S.total);
				if (Math.abs(ev.clientX - x0) > 4) moved = true;
				if (!moved) return;
				if (mode === 'from') item.from = Math.max(0, Math.min(t0 - 500, f0 + d));
				else if (mode === 'to') item.to = Math.min(S.total, Math.max(f0 + 500, t0 + d));
				else { const L = t0 - f0; item.from = Math.max(0, Math.min(S.total - L, f0 + d)); item.to = item.from + L; }
				el.style.left = (item.from / S.total * 100) + '%'; el.style.width = Math.max(1.5, (item.to - item.from) / S.total * 100) + '%';
				draw();
			};
			const up = () => { window.removeEventListener('pointermove', mv); window.removeEventListener('pointerup', up); if (!moved && mode === 'move') onPick(); else paint(); };
			window.addEventListener('pointermove', mv); window.addEventListener('pointerup', up);
		};
		el.addEventListener('pointerdown', grab('move'));
		if (picked || cls === 'word') el.append(h('i.vs-grip.l', { onpointerdown: grab('from') }), h('i.vs-grip.r', { onpointerdown: grab('to') }));
		return el;
	}
	function paintTracks() {
		const lane = (name, kids, empty) => [h('span.vs-lname', name), h('div.vs-lane', kids.length ? kids : h('span.vs-empty', empty))];
		const pickWord = (b) => { S.sheet = { word: b }; paint(); };
		const pickPhoto = (p) => { if (S.picked === p.id) S.sheet = { photo: p }; else { S.picked = p.id; S.group = 'Picture'; if (S.t < p.from || S.t >= p.to) seek(p.from); } paint(); };
		const step = S.total > 240000 ? 60000 : S.total > 120000 ? 30000 : 10000;
		const marks = []; for (let t = 0; t < S.total; t += step) marks.push(h('span', { style: { left: (t / S.total * 100) + '%' } }, clipLength(t)));
		const body = h('div.vs-grid',
			h('span.vs-lname'), h('div.vs-ruler', { 'aria-hidden': 'true' }, marks),
			lane('Video', [h('div.vs-bar.vs-vid', h('span', 'Extracted · ' + clipLength(S.total)))], ''),
			lane('Photos', P.photos.map((p) => block(p, 'photo', 'Photo, ' + VS.lookName(p.look), p.id === S.picked, () => pickPhoto(p), p.url)), 'Photos go here, over the video'),
			lane('Words', P.words.map((b) => block(b, 'word', b.text || VS.wordLabel(b.kind), false, () => pickWord(b))), 'Words you add show here'),
			lane('Sound', [h('div.vs-bar.sound')], ''),
			h('i.vs-playhead'));
		body.addEventListener('pointerdown', (e) => {
			if (e.target.closest('.vs-block')) return;
			const r0 = body.querySelector('.vs-lane').getBoundingClientRect();
			seek((e.clientX - r0.left) / r0.width * S.total);
		});
		tracksEl.replaceChildren(timeEl, body);
		paintTime();
	}
	function paintTools() {
		const p = P.photos.find((x) => x.id === S.picked);
		let row;
		if (p && S.group === 'Picture') {
			row = [h('div.vs-selhead', h('span.grow', 'Photo · ' + VS.lookName(p.look)), h('button.btn.text', { type: 'button', onclick: () => { S.picked = null; paint(); } }, 'Done')),
				h('div.vs-toolrow',
					tool('Look', 'photo', () => { S.sheet = { photo: p }; paint(); }),
					tool('Change', 'upload', () => choose(false, async (got) => { if (got[0]) { if (p.url) URL.revokeObjectURL(p.url); Object.assign(p, got[0]); paint(); } })),
					tool('Copy', 'plus', () => { const L = p.to - p.from, at = Math.min(p.to, Math.max(0, S.total - L)); const cp = { ...p, id: newId(), from: at, to: Math.min(S.total, at + L), url: URL.createObjectURL(p.blob) }; cp.img = p.img; P.photos.push(cp); S.picked = cp.id; paint(); }),
					tool('Delete', 'trash', () => { P.photos = P.photos.filter((x) => x !== p); if (p.url) URL.revokeObjectURL(p.url); S.picked = null; toast('Photo deleted'); paint(); })),
				p.look === 'corner' ? seg('Size', [['s', 'Small'], ['m', 'Medium'], ['l', 'Large']], p.size, (v) => { p.size = v; paint(); }) : null,
				p.look === 'corner' ? h('small.vs-hint', 'Drag the photo on the picture to move it to another corner.') : null];
		} else {
			row = [h('div.vs-toolrow', S.group === 'Words' ? [
				tool('Title', 'text', () => { S.sheet = { word: newWord('title'), isNew: true }; paint(); }, S.sheet && S.sheet.word && S.sheet.word.kind === 'title'),
				tool('Lower third', 'list', () => { S.sheet = { word: newWord('lower'), isNew: true }; paint(); }, S.sheet && S.sheet.word && S.sheet.word.kind === 'lower'),
				tool('Text', 'edit', () => { S.sheet = { word: newWord('text'), isNew: true }; paint(); }, S.sheet && S.sheet.word && S.sheet.word.kind === 'text')]
				: S.group === 'Sound' ? [tool('Edit audio', 'cut', () => { if (!changed() || confirm('Leave Clip Studio? What you added since the last save goes.')) { close(); openEditor(r, c); } })]
					: [tool('Photo', 'photo', () => { S.sheet = { add: 'computer' }; paint(); }),
						tool('From the recording', 'film', () => { S.sheet = { add: 'recording' }; paint(); }),
						tool('Start again', 'restore', () => { S.sheet = 'whatsin'; paint(); })])];
		}
		const tab = (v, ic) => h('button.vs-tab.lv-' + ({ Picture: 'video', Sound: 'clip', Words: 'words' })[v] + (S.group === v ? '.on' : ''), { type: 'button', role: 'tab', 'aria-selected': String(S.group === v), onclick: () => { S.group = v; paint(); } },
			h('i', icon(ic, 24)), h('span', v));
		toolsEl.replaceChildren(h('div.vs-tools.lv-' + ({ Picture: 'video', Sound: 'clip', Words: 'words' })[S.group], ...row), h('div.vs-tabs', { role: 'tablist', 'aria-label': 'Tools' }, tab('Picture', 'movie'), tab('Sound', 'music'), tab('Words', 'text')));
	}

	/* ---------- the sheets */
	function wordSheet(o) {
		const b = { ...o.word };
		const text = h('input.st-input', { type: 'text', maxlength: 80, value: b.text, 'aria-label': b.kind === 'lower' ? 'Name' : 'Words', placeholder: b.kind === 'lower' ? 'Name' : 'Words' });
		const line2 = h('input.st-input', { type: 'text', maxlength: 80, value: b.line2 || '', 'aria-label': 'Second line', placeholder: 'Second line (optional)' });
		const first = Math.min(S.total, b.kind === 'title' ? 5000 : 8000);
		let shows = b.from === 0 && b.to >= S.total ? 'whole' : b.from === 0 && b.to === first ? 'first' : 'choose';
		const host = h('div.st-field');
		const paintShows = () => {
			const from = h('input', { type: 'range', min: 0, max: S.total, step: 100, value: b.from, 'aria-label': 'Shows from' });
			const to = h('input', { type: 'range', min: 0, max: S.total, step: 100, value: b.to, 'aria-label': 'Shows until' });
			const lab = h('small', clipLength(b.from) + ' to ' + clipLength(b.to));
			from.oninput = () => { b.from = Math.min(+from.value, b.to - 500); lab.textContent = clipLength(b.from) + ' to ' + clipLength(b.to); };
			to.oninput = () => { b.to = Math.max(+to.value, b.from + 500); lab.textContent = clipLength(b.from) + ' to ' + clipLength(b.to); };
			host.replaceChildren(h('small', 'Shows'), seg('Shows for', [['first', 'First ' + first / 1000 + ' s'], ['whole', 'Whole clip'], ['choose', 'Choose']], shows, (v) => {
				shows = v; if (v === 'whole') { b.from = 0; b.to = S.total; } else if (v === 'first') { b.from = 0; b.to = first; } paintShows();
			}), ...(shows === 'choose' ? [h('div.vs-range', from, to, lab)] : []));
		};
		paintShows();
		const lookHost = h('div.st-field');
		const paintLook = () => lookHost.replaceChildren(h('small', 'Look'), seg('Look', [['blue', 'Church blue'], ['white', 'White'], ['plain', 'Plain text']], b.look, (v) => { b.look = v; paintLook(); }));
		paintLook();
		const names = b.kind === 'lower' ? lowerNames() : [];
		const done = () => {
			b.text = text.value.trim(); b.line2 = b.kind === 'lower' ? line2.value.trim() : '';
			if (!b.text) return toast('Type the words first.');
			if (b.kind === 'lower') keepName(b.text);
			const i = P.words.findIndex((x) => x.id === b.id);
			if (i >= 0) P.words[i] = b; else P.words.push(b);
			S.sheet = null; paint();
		};
		setTimeout(() => text.focus(), 0);
		return sheet(VS.wordLabel(b.kind), [
			h('div.st-field', h('small', b.kind === 'lower' ? 'Name' : 'Words'), text),
			names.length ? h('div.vs-names', names.map((n) => h('button.btn.outline', { type: 'button', onclick: () => { text.value = n; } }, n))) : null,
			b.kind === 'lower' ? h('div.st-field', h('small', 'Second line'), line2) : null,
			lookHost, host,
			h('button.mk-main', { type: 'button', onclick: done }, icon('check', 22), o.isNew ? 'Add' : 'Done'),
			o.isNew ? null : h('button.btn.text.danger-text', { type: 'button', onclick: () => { P.words = P.words.filter((x) => x.id !== b.id); S.sheet = null; toast(VS.wordLabel(b.kind) + ' deleted'); paint(); } }, icon('trash', 18), 'Delete ' + VS.wordLabel(b.kind).toLowerCase())]);
	}
	function photoSheet(o) {
		const p = o.photo, b = { look: p.look, from: p.from, to: p.to, zoom: p.zoom, fade: p.fade };
		const host = h('div.vs-sheet-body');
		const paintIt = () => {
			const look = (id, label) => h('button.vs-look' + (b.look === id ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(b.look === id), onclick: () => { b.look = id; paintIt(); } },
				h('span.vs-mini.' + id, h('i.who'), h('img', { src: p.url, alt: '' })), label);
			const from = h('input', { type: 'range', min: 0, max: S.total, step: 100, value: b.from, 'aria-label': 'Shows from' });
			const to = h('input', { type: 'range', min: 0, max: S.total, step: 100, value: b.to, 'aria-label': 'Shows until' });
			const lab = h('small', clipLength(b.from) + ' to ' + clipLength(b.to) + ' · ' + Math.round((b.to - b.from) / 1000) + ' s');
			from.oninput = () => { b.from = Math.min(+from.value, b.to - 500); lab.textContent = clipLength(b.from) + ' to ' + clipLength(b.to) + ' · ' + Math.round((b.to - b.from) / 1000) + ' s'; };
			to.oninput = () => { b.to = Math.max(+to.value, b.from + 500); lab.textContent = clipLength(b.from) + ' to ' + clipLength(b.to) + ' · ' + Math.round((b.to - b.from) / 1000) + ' s'; };
			const span = Math.round((b.to - b.from) / 1000) + ' s from ' + clipLength(b.from);
			host.replaceChildren(
				h('div.vs-looks', { role: 'radiogroup', 'aria-label': 'How it shows' }, look('full', 'Whole screen'), look('corner', 'In a corner'), look('beside', 'Beside the speaker')),
				h('div.st-field', h('small', 'Shows'), seg('Shows', [['as', span], ['choose', 'Choose']], b.choosing ? 'choose' : 'as', (v) => { b.choosing = v === 'choose'; paintIt(); }),
					...(b.choosing ? [h('div.vs-range', from, to, lab)] : [])),
				switchRow('Slow zoom', 'The photo drifts in a little while it shows', b.zoom, (v) => { b.zoom = v; }),
				switchRow('Fade in and out', 'Half a second each way', b.fade, (v) => { b.fade = v; }),
				h('button.mk-main', { type: 'button', onclick: () => { delete b.choosing; Object.assign(p, b); S.sheet = null; paint(); } }, icon('check', 22), 'Done'));
		};
		paintIt();
		return sheet('Photo ' + (P.photos.slice().sort((x, y) => x.from - y.from).indexOf(p) + 1), [host]);
	}
	function addSheet(o) {
		const st = o.state || (o.state = { tab: o.add, mine: [], stills: null, chosen: [], each: 5000, loading: false });
		const all = st.tab === 'computer' ? st.mine : st.stills || [];
		if (st.tab === 'recording' && !st.stills && !st.loading) {
			st.loading = true;
			stills().then((got) => { st.stills = got; st.loading = false; if (S.sheet === o) paintSheet(); });
		}
		const leave = () => { for (const x of [...st.mine, ...(st.stills || [])]) URL.revokeObjectURL(x.url); S.sheet = null; paint(); };
		const grid = h('div.vs-grid3', all.map((x) => {
			const n = st.chosen.indexOf(x);
			return h('button.vs-pick' + (n >= 0 ? '.on' : ''), { type: 'button', 'aria-pressed': String(n >= 0), 'aria-label': n >= 0 ? 'Photo, number ' + (n + 1) : 'Photo',
				onclick: () => { if (n >= 0) st.chosen.splice(n, 1); else st.chosen.push(x); paintSheet(); } }, h('img', { src: x.url, alt: '' }), h('b', n >= 0 ? String(n + 1) : ''));
		}));
		const go = () => {
			for (const x of [...st.mine, ...(st.stills || [])]) if (!st.chosen.includes(x)) URL.revokeObjectURL(x.url);
			addPhotos(st.chosen, st.each);
		};
		const at = Math.max(0, Math.min(S.t, S.total - 1000));
		return sheet('Add photos', [
			seg('Where from', [['computer', 'This computer'], ['recording', 'From the recording']], st.tab, (v) => { st.tab = v; paintSheet(); }),
			st.tab === 'computer' ? h('button.btn.outline', { type: 'button', onclick: () => choose(true, (got) => { st.mine.push(...got); st.chosen.push(...got); paintSheet(); }) }, icon('upload', 18), 'Choose photos') : null,
			st.loading ? h('div.small', h('span.spinner', { 'aria-hidden': 'true' }), ' Taking pictures from the recording…') : null,
			st.tab === 'recording' && !st.loading && st.stills && !st.stills.length ? h('div.small', 'No pictures came. Connect to the PC to take them from the recording.') : null,
			grid,
			h('div.st-field', h('small', 'Each one shows for'), seg('Each one shows for', [[3000, '3 s'], [5000, '5 s'], [8000, '8 s'], [10000, '10 s']], st.each, (v) => { st.each = v; paintSheet(); })),
			h('button.mk-main', { type: 'button', disabled: !st.chosen.length, onclick: go }, icon('plus', 18),
				!st.chosen.length ? 'Choose a photo' : 'Add ' + st.chosen.length + (st.chosen.length === 1 ? ' photo' : ' photos') + ' at ' + clipLength(at))], leave);
	}
	function whatsInSheet() {
		let sure = false;
		const host = h('div.vs-sheet-body');
		const row = (thumb, title, sub, onEdit, onDel) => h('div.st-card.mk-layer', thumb, h('span.grow', h('b', title), h('small', sub)),
			h('button.st-icon', { type: 'button', 'aria-label': 'Edit ' + title, onclick: onEdit }, icon('edit', 20)),
			onDel ? h('button.st-icon.mk-x', { type: 'button', 'aria-label': 'Delete ' + title, onclick: onDel }, icon('close', 20)) : null);
		const paintIt = () => {
			const words = [...P.words].sort((a, b) => a.from - b.from), photos = [...P.photos].sort((a, b) => a.from - b.from);
			host.replaceChildren(
				h('div.st-card.mk-layer', h('span.vs-thumb.vs-vid'), h('span.grow', h('b', 'Extracted video'), h('small', 'From the PC · ' + clipLength(S.total) + ' · the base')), h('small', 'Always kept')),
				...words.map((b) => row(h('span.vs-thumb.word', icon(b.kind === 'lower' ? 'list' : 'text', 18)), VS.wordLabel(b.kind) + ' · ' + b.text, clipLength(b.from) + ' – ' + clipLength(b.to),
					() => { S.sheet = { word: b }; paint(); }, null)),
				...photos.map((p, i) => row(h('img.vs-thumb', { src: p.url, alt: '' }), 'Photo ' + (i + 1) + ' · ' + VS.lookName(p.look),
					clipLength(p.from) + ' – ' + clipLength(p.to) + [p.zoom ? 'slow zoom' : '', p.fade ? 'fade' : ''].filter(Boolean).map((x, k) => (k ? ', ' : ' · ') + x).join(''),
					() => { S.picked = p.id; S.group = 'Picture'; S.sheet = { photo: p }; paint(); }, () => { P.photos = P.photos.filter((x) => x !== p); S.picked = null; paintIt(); paint(); })),
				...(!words.length && !photos.length ? [h('p.small', 'Nothing added yet: it’s the video as the PC extracted it.')] : []),
				sure ? h('div.vs-sheet-body', h('p.small', 'Everything above goes at once. The video goes back to how the PC extracted it.'),
					h('button.mk-main', { type: 'button', onclick: () => { for (const p of P.photos) if (p.url) URL.revokeObjectURL(p.url); P.words = []; P.photos = []; S.picked = null; S.sheet = null; toast('Back to the extracted video.'); paint(); } }, 'Start again'))
					: h('button.mk-danger', { type: 'button', onclick: () => { sure = true; paintIt(); } }, 'Start again from the extracted video'));
		};
		paintIt();
		return sheet('What’s in this video', [host]);
	}
	function leaveSheet() {
		return sheet('Leave without saving?', [h('p.small', 'What you added since the last save goes. The video on the PC stays as it was.'),
			h('div.row', h('button.btn.outline.grow', { type: 'button', onclick: () => { S.sheet = null; paint(); } }, 'Keep editing'), h('button.btn.primary.grow', { type: 'button', onclick: close }, 'Leave'))]);
	}
	/* Save: the video plays through once while it is recorded with everything on it, then downloads */
	const kinds = [['video/mp4;codecs="avc1.42E01E,mp4a.40.2"', 'mp4'], ['video/mp4;codecs=avc1,mp4a', 'mp4'], ['video/mp4', 'mp4'], ['video/webm;codecs=vp9,opus', 'webm'], ['video/webm;codecs=vp8,opus', 'webm'], ['video/webm', 'webm']];
	const kind = () => { const ok = window.MediaRecorder ? kinds.find(([t]) => MediaRecorder.isTypeSupported(t)) : null; return ok ? { mime: ok[0], ext: ok[1] } : { mime: '', ext: 'mp4' }; };
	const S2 = { small: true, name: shortName(c).replace(/[\\/:*?"<>|]+/g, ' ').trim() || 'Clip video' };
	function saveSheet() {
		const ex = S.exporting;
		const name = h('input.st-input', { type: 'text', value: S2.name, maxlength: 80, 'aria-label': 'File name', oninput: (e) => { S2.name = e.target.value; } });
		const natural = video.videoHeight || 1080;
		return sheet('Save the video', [
			h('div.st-field', h('small', 'File name'), h('div.st-name', name, h('span.st-ext', '.' + kind().ext))),
			h('div.st-field', h('small', 'Size'), seg('Size', [[true, '720p · smaller'], [false, 'Full · ' + natural + 'p']], S2.small, (v) => { S2.small = v; paintSheet(); })),
			ex ? h('div.st-progress', h('div.grow', h('div', 'Making the video… ' + ex.pct + '%'), h('div.bar', h('i', { style: { width: ex.pct + '%' } })), h('small', 'It plays through once while it is made. Keep this tab open.')),
				h('button.btn.outline', { type: 'button', onclick: () => ex.stop() }, 'Stop'))
				: h('button.mk-main', { type: 'button', onclick: makeVideo }, icon('down', 18), 'Save and download')], () => { if (!S.exporting) { S.sheet = null; paint(); } });
	}
	function makeVideo() {
		if (!window.MediaRecorder || !HTMLCanvasElement.prototype.captureStream) return toast('This browser can’t make videos. Try Chrome, Edge or Safari 14.1 or later.');
		const k = kind(), a = audio();
		const vh = video.videoHeight || 1080, vw = video.videoWidth || 1920;
		const outH = S2.small ? Math.min(720, vh) : vh, outW = Math.round(vw * outH / vh / 2) * 2;
		const out = h('canvas', { width: outW, height: outH }), og = out.getContext('2d');
		const dest = a.createMediaStreamDestination();
		srcNode.disconnect(); srcNode.connect(dest);
		const stream = new MediaStream([...out.captureStream(30).getVideoTracks(), ...dest.stream.getAudioTracks()]);
		let rec;
		try { rec = new MediaRecorder(stream, Object.assign(k.mime ? { mimeType: k.mime } : {}, { videoBitsPerSecond: S2.small ? 3000000 : 8000000, audioBitsPerSecond: 160000 })); } catch { return toast('This browser couldn’t start making the video.'); }
		const chunks = [];
		let stopped = false, timer = 0;
		rec.ondataavailable = (e) => { if (e.data && e.data.size) chunks.push(e.data); };
		const finish = () => { clearInterval(timer); video.pause(); srcNode.disconnect(); srcNode.connect(a.destination); S.exporting = null; S.playing = false; };
		rec.onstop = () => {
			finish();
			if (stopped) { paint(); return toast('Stopped. Nothing was saved.'); }
			const type = (rec.mimeType || k.mime || 'video/mp4').split(';')[0], blob = new Blob(chunks, { type });
			download((S2.name.trim() || 'Clip video') + '.' + (/webm/.test(type) ? 'webm' : 'mp4'), blob);
			VS.keep(j.id, P);
			S.base = JSON.stringify(strip(P));
			S.sheet = null; paint();
			toast('Saved and downloaded. It opens with what you added next time too.');
		};
		S.exporting = { pct: 0, stop: () => { stopped = true; try { rec.stop(); } catch { finish(); paint(); } } };
		video.pause(); video.currentTime = 0;
		video.addEventListener('seeked', () => {
			rec.start(1000);
			video.play().catch(() => { stopped = true; rec.stop(); });
			timer = setInterval(() => {
				const t = Math.round(video.currentTime * 1000);
				VS.drawFrame(og, outW, outH, video, P, t);
				S.t = t;
				const pct = Math.floor(t / S.total * 100);
				if (S.exporting && pct !== S.exporting.pct) { S.exporting.pct = pct; paintSheet(); }
				if ((video.ended || t >= S.total - 30) && rec.state === 'recording') { clearInterval(timer); setTimeout(() => { try { rec.stop(); } catch { /* stopped */ } }, 200); }
			}, 1000 / 30);
		}, { once: true });
		paintSheet();
	}
	function paintSheet() {
		const o = S.sheet;
		sheetEl.replaceChildren(!o ? '' : o === 'whatsin' ? whatsInSheet() : o === 'leave' ? leaveSheet() : o === 'save' ? saveSheet()
			: o.word ? wordSheet(o) : o.photo ? photoSheet(o) : o.add ? addSheet(o) : '');
	}
	function paint() { paintHead(); paintStage(); paintTracks(); paintTools(); paintSheet(); }

	/* what was added last time, back as it was */
	(async () => {
		if (saved) {
			P.words = saved.words || [];
			for (const p of saved.photos || []) { if (!p.blob) continue; const x = await photoFrom(p.blob); if (x) P.photos.push({ ...p, ...x }); }
		}
		S.base = JSON.stringify(strip(P));
		paint();
	})();
	paint();
	document.body.append(dlg);
	return dlg;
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
	if (top) { top.addEventListener('close', () => setTimeout(() => showOver(dlg, places, refocus), 0), { once: true }); return; }
	if (!dlg.isConnected) return;
	openModal(dlg);
	for (const [el, id] of places) if (pageScroll.has(id)) el.scrollTop = pageScroll.get(id);
	/* back from a sheet opened here: to the control that opened it */
	const back = refocus && view.pgFocus && Array.from(dlg.querySelectorAll('[data-key]')).find((x) => x.dataset.key === view.pgFocus);
	if (back) { view.pgFocus = null; back.focus({ preventScroll: true }); }
}
/** A sound as bars: at(k) gives bar k's loudness (0..1), or null where nothing is known, drawn as a quiet flat line, never made up. */
function soundBars(n, at, cls) {
	const bars = [];
	let any = false;
	for (let k = 0; k < n; k++) {
		const v = at(k);
		if (v != null) any = true;
		bars.push(h('i', { style: { height: (v == null ? 4 : Math.max(6, Math.round(Math.min(1, v) * 100))) + '%' } }));
	}
	return h('div.' + (cls || 'sound-bars') + (any ? '' : '.flat'), { 'aria-hidden': 'true' }, bars);
}
/** A clip's sound from the editor's waveform, read from what this browser saved; null bars till it's read. */
const clipLoud = (r, c, n) => (k) => { const span = c.endMs - c.startMs, v = Wave.bar(r.file, c.startMs + span * k / n, c.startMs + span * (k + 1) / n); return v == null ? null : v / Wave.scale(r.file); };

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

/**
 * Where a clip's video stands, for the video card, the session's rows and their ⋮: the first state that
 * fits (the sound changed, it failed, extracting, waiting, ready on the PC, none), in words, with its bar
 * (0–1, null for none), at most one button, a text button, and every video action that applies now.
 * The browser can't know a download finished, so there is no "on this device" state.
 */
function videoStand(r, c, x) {
	if (!x) return null;
	const v = x.v, controller = x.controller, name = shortName(c), lenMs = keptMs(x.fileClip);
	const extract = () => askWhen((controller ? 'Extract video using clip · ' : 'Ask for the video · ') + name,
		(now) => requestVideo(x.file, c.id, now, x.onList && x.onList.state === 'official' ? null : x.fileClip), { file: x.file, clipId: c.id, name, lenMs });
	const download = () => askDownload(v, name, lenMs);
	/* label on the card, its full name for a screen reader and the ⋮ sheet */
	const key = (label, ic, fn, full, kind) => ({ label, ic, fn, full, aria: full.startsWith(label) ? full : label + ': ' + full, kind: kind || 'main' });
	const extractName = controller ? 'Extract video using clip' : 'Ask for the video';
	const pct = v ? Math.floor((v.progress || 0) * 100) : 0;
	const coming = autoDownloads.some((a) => a.file === x.file && a.clipId === c.id) ? ' · comes to this device when it’s ready' : '';
	let s;
	if (v && v.state === 'done' && x.changed) s = { tone: 'warn', ic: 'alert', title: 'Doesn’t match the sound', line: 'The sound was edited after the video was made' + (controller ? '' : ' · the controller can update it'), bar: 1, part: 'Extracted', row: 'Sound changed',
		act: controller ? key('Update', 'sync', extract, 'Extract video again using clip', 'warn') : null,
		text: controller ? key('Download the old video', 'down', download, 'Download extracted video to this device') : null };
	else if (v && (v.state === 'failed' || v.state === 'missing')) s = { tone: 'bad', ic: 'alert', title: 'The video didn’t work', line: v.state === 'missing' ? 'The PC can’t find this recording' : v.error || 'The last try didn’t work', bar: 1, part: 'Extracting', row: 'Video didn’t work',
		act: key(controller ? 'Extract again' : 'Ask again', 'replay', extract, controller ? 'Extract video again using clip' : 'Ask for the video again', 'bad'), rowLabel: 'Try again' };
	else if (v && (v.state === 'cutting' || v.state === 'checking')) s = { tone: 'busy', ic: 'pc', title: v.state === 'checking' ? 'Checking the video' : 'Extracting the video', line: 'The PC is cutting it from the recording' + coming,
		pct: pct + '%', bar: v.progress || 0, part: 'Extracting', row: (v.state === 'checking' ? 'Checking ' : 'Extracting ') + pct + '%' };
	else if (v && v.state === 'waiting_approval') s = { tone: 'wait', ic: 'clock', title: 'Waiting for the controller', line: 'The video is extracted once they say yes', bar: 0, part: 'Extracting', row: 'Waiting for the controller' };
	else if (v && v.state !== 'done') s = { tone: 'wait', ic: 'clock', title: v.when === 'after' ? 'Extracts after the service' : 'Waiting on the PC', line: (v.when === 'after' ? 'Once OBS stops recording and streaming' : 'Next in the PC’s list') + coming,
		bar: 0, part: 'Extracting', row: v.when === 'after' ? 'Extracts after the service' : 'Waiting on the PC',
		/* asked for after the service: asking again can make it now */
		text: controller && v.when === 'after' ? key('Change when', 'clock', extract, extractName) : null };
	else if (v) s = { tone: 'ok', ic: 'check', title: 'Ready on the PC' + (v.height ? ' · ' + v.height + 'p' : ''), line: controller ? 'Download extracted video to this device' : 'Only the controller can get video from the PC', bar: 1, part: 'Extracted', row: 'Ready on the PC',
		act: controller ? key('Download', 'down', download, 'Download extracted video to this device') : null,
		more: controller ? [key('Extract again', 'pc', extract, 'Extract video again using clip')] : [] };
	else s = { tone: 'none', ic: 'pc', title: 'No video yet', line: controller ? 'The PC cuts it from the OBS recording' : 'Only the booth can extract it. Ask, and the controller decides', bar: null, row: 'No video yet',
		act: controller ? key('Extract video', 'pc', extract, extractName) : key('Ask the booth', 'pc', extract, 'Ask the booth for the video', 'tonal') };
	s.acts = [s.act, s.text, ...(s.more || [])].filter(Boolean);
	/* a session's row carries one button at most, and only these three */
	s.rowAct = s.act && (s.tone === 'warn' || s.tone === 'bad' || s.tone === 'ok') ? s.act : null;
	return s;
}

/** The video card on Clip info: the only place that speaks of the video. */
function videoCard(s) {
	if (!s) return null;
	return h('section.ci-video.tone-' + s.tone, { 'aria-label': 'Video' },
		h('div.ci-video-top', h('div.grow', h('b', s.title), h('small', s.line)),
			s.pct ? h('span.ci-pct', s.pct) : null,
			s.act ? h('button.cp-btn.' + s.act.kind, { type: 'button', 'aria-label': s.act.aria, onclick: s.act.fn }, s.act.label) : null),
		s.bar != null ? h('div.ci-bar', { role: 'progressbar', 'aria-label': s.part, 'aria-valuemin': '0', 'aria-valuemax': '100', 'aria-valuenow': String(Math.round(s.bar * 100)) }, h('i', { style: { width: Math.round(s.bar * 100) + '%' } })) : null,
		s.bar != null ? h('div.ci-part', { 'aria-hidden': 'true' }, s.part) : null,
		s.text ? h('button.btn.text.ci-textbtn', { type: 'button', 'aria-label': s.text.aria, onclick: s.text.fn }, icon(s.text.ic, 18), s.text.label) : null);
}

/**
 * A session's own page, as the phone's: its real sound across the page with each clip lit and
 * numbered (tap or drag to play from a moment, a number shows its clip), the clip list's one card,
 * then the clips as numbered rows: a tap plays the picture, the rest opens Clip info, ⋮ has the rest.
 */
function sessionPage() {
	const file = view.session;
	const o = obsRecordings().find((x) => x.file === file);
	if (!o) { view.session = null; view.spMenu = null; return null; }
	boothLoad(file);
	const controller = state.canSendClipList;
	const all = recordings.map(withOpen);
	const boothList = booth.lists[file] || [];
	const items = all.flatMap((r) => forObsFile(r, file).clips.map((fc) => [r, r.clips.find((x) => x.id === fc.id), fc])).filter((x) => x[1])
		.sort((a, b) => a[2].startMs - b[2].startMs)
		.map(([r, c, fc], i) => { const on = boothList.find((b) => b.id === fc.id); return { r, c, fc, n: on ? on.n : c.number || i + 1, by: (on && on.by) || settings.deviceName || 'This browser', on }; });
	const videos = latestVideos(file);
	const extracted = items.filter((x) => videos[x.c.id] && videos[x.c.id].state === 'done').length;
	const dlg = h('dialog.sp-page', { 'aria-labelledby': 'session-title' });
	const leave = () => { view.session = null; view.spMenu = null; pageScroll.delete('sp:' + file); dlg.close(); render(); };
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); leave(); });
	const total = Math.max(1, o.durationMs || 0, ...items.map((x) => x.fc.endMs));
	const d0 = new Date(o.startedAt);
	const when = d0.toLocaleDateString(undefined, { weekday: 'long', day: 'numeric', month: 'long' }) + ' · ' + pad2(d0.getHours()) + ':' + pad2(d0.getMinutes());

	/* its sound: this browser's own copy of the mix, where it has one, in the OBS file's times */
	const spans = all.flatMap((r) => obsSpans(r).filter((x) => x.file === file).map((x) => ({ rf: r.file, a: x.fileStartMs, b: x.fileStartMs + x.toMs - x.fromMs, from: x.fromMs })));
	const loud = (t0, t1) => {
		let best = null;
		for (const s of spans) {
			const a = Math.max(t0, s.a), b = Math.min(t1, s.b);
			if (b <= a) continue;
			const v = Wave.bar(s.rf, s.from + a - s.a, s.from + b - s.a);
			if (v != null) best = Math.max(best || 0, v / Wave.scale(s.rf));
		}
		return best;
	};
	const N = 84;
	const repaint = () => {
		const page = document.querySelector('dialog.sp-page');
		if (!page || view.session !== file) return;
		const bars = page.querySelector('.sp-bars');
		if (bars) bars.replaceWith(soundBars(N, (k) => loud(total * k / N, total * (k + 1) / N), 'sp-bars'));
		for (const x of items) { const t = page.querySelector('.sp-thumb[data-key="thumb:' + cssId(x.c.id) + '"] .sp-tbars'); if (t) t.replaceWith(soundBars(22, clipLoud(x.r, x.c, 22), 'sp-tbars')); }
	};
	for (const rf of new Set(spans.map((s) => s.rf))) Wave.loadAll(rf, () => (view.session === file ? 0 : null), repaint);

	const st = obsState(o), canPlay = st.action === 'play', sk = 'aac:' + file;
	const noSound = st.action === 'none' ? 'OBS is still recording. Its sound can come to this browser once it stops.'
		: st.action === 'stop' ? 'The sound is still coming to this browser, ' + Math.floor(st.pct) + '%.' : 'The session’s sound isn’t in this browser yet. Save it here first.';
	const loaded = player.key === sk, sounding = loaded && !player.paused;
	/* Play's place: Play/Pause once the sound is here, else where its saving stands, as today */
	const playBtn = canPlay ? h('button.sp-play', { type: 'button', 'data-key': 'sp-play', 'aria-label': (sounding ? 'Pause' : 'Play') + ' the session',
		onclick: () => (sounding ? player.pause() : loaded ? player.resume() : player.playAac(file)) }, icon(sounding ? 'pause' : 'play', 26))
		: st.action === 'stop' ? h('button.sp-play.ring', { type: 'button', 'data-key': 'sp-play', 'aria-label': 'Stop saving the sound, ' + Math.floor(st.pct) + '%', style: { background: 'conic-gradient(var(--blue) 0 ' + st.pct + '%, var(--control) ' + st.pct + '% 100%)' }, onclick: () => cancelAac(file) }, h('span', icon('close', 22)))
			: st.action === 'save' || st.action === 'retry' ? h('button.sp-play.save', { type: 'button', 'data-key': 'sp-play', disabled: !st.enabled, 'aria-label': (st.action === 'retry' ? 'Try saving' : 'Save') + ' the session’s sound in this browser', onclick: () => saveAac(file) }, icon(st.action === 'retry' ? 'sync' : 'down', 24))
				: h('span.sp-play.live', { role: 'img', 'aria-label': 'Recording now' }, h('i'));

	/* the sound itself: a slider, tap or drag (one seek, on release), arrows from the keyboard */
	const wave = h('div.sp-wave', { role: 'slider', tabindex: '0', 'data-key': 'sp-wave', 'aria-label': 'The session’s sound. Tap or drag to play from that moment',
		'aria-valuemin': '0', 'aria-valuemax': String(Math.round(total / 1000)) },
		items.map((x) => h('span.sp-lit', { style: { left: (x.fc.startMs / total * 100) + '%', width: Math.max(0.6, (x.fc.endMs - x.fc.startMs) / total * 100) + '%' } })),
		soundBars(N, (k) => loud(total * k / N, total * (k + 1) / N), 'sp-bars'),
		h('i.sp-line'), h('span.sp-bubble'));
	const place = () => {
		const dragging = spDrag && spDrag.file === file, ms = dragging ? spDrag.ms : player.key === sk ? player.posMs() : null;
		const line = wave.querySelector('.sp-line'), bub = wave.querySelector('.sp-bubble');
		line.hidden = ms == null;
		if (ms != null) line.style.left = Math.min(100, ms / total * 100) + '%';
		bub.hidden = !dragging;
		if (dragging) { bub.textContent = hms(ms); bub.style.left = Math.max(8, Math.min(92, ms / total * 100)) + '%'; }
		wave.setAttribute('aria-valuenow', String(Math.round((ms || 0) / 1000)));
		wave.setAttribute('aria-valuetext', ms == null ? 'Not playing · ' + hms(total) + ' long' : hms(ms) + ' of ' + hms(total));
	};
	wave._place = place;
	place();
	const timer = setInterval(() => { if (!wave.isConnected) clearInterval(timer); else place(); }, 250);
	const current = () => document.querySelector('dialog.sp-page .sp-wave');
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
			if (ev.type === 'pointerup') playSessionAt(file, ms);
			const w = current(); if (w) w._place();
		};
		window.addEventListener('pointermove', move); window.addEventListener('pointerup', up); window.addEventListener('pointercancel', up);
	});
	wave.addEventListener('keydown', (e) => {
		const step = e.shiftKey ? 60000 : 10000, now = player.key === sk ? player.posMs() : 0;
		const to = e.key === 'ArrowLeft' || e.key === 'ArrowDown' ? now - step : e.key === 'ArrowRight' || e.key === 'ArrowUp' ? now + step : e.key === 'Home' ? 0 : e.key === 'End' ? total - 5000 : null;
		if (to === null && e.key !== 'Enter' && e.key !== ' ') return;
		e.preventDefault();
		if (!canPlay) return toast(noSound);
		if (to === null) return sounding ? player.pause() : loaded ? player.resume() : player.playAac(file);
		playSessionAt(file, Math.max(0, Math.min(total, to)));
	});

	/* a number over each clip (closer than 22 px, they share one pill, "3–4"); a tap shows that clip in the list */
	const showClip = (id) => {
		spFlash = { id, until: Date.now() + 1600 };
		const row = document.querySelector('dialog.sp-page .sp-row[data-clip="' + cssId(id) + '"]');
		if (!row) return;
		row.classList.remove('flash'); void row.offsetWidth; row.classList.add('flash');
		row.scrollIntoView({ block: 'center', behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' });
		const open = row.querySelector('.sp-open');
		if (open) open.focus({ preventScroll: true });
	};
	const nums = h('div.sp-nums');
	const paintNums = (w) => {
		const groups = [];
		for (const x of items) {
			const px = (x.fc.startMs + x.fc.endMs) / 2 / total * w, g = groups[groups.length - 1];
			if (g && px - g.last < 22) { g.list.push(x); g.last = px; } else groups.push({ list: [x], first: px, last: px });
		}
		nums.replaceChildren(...groups.map((g) => {
			const a = g.list[0], b = g.list[g.list.length - 1], many = g.list.length > 1;
			return h('button.sp-num' + (many ? '.many' : ''), { type: 'button', 'data-key': 'num:' + cssId(a.c.id), style: { left: Math.max(12, Math.min(w - 12, (g.first + g.last) / 2)) + 'px' },
				'aria-label': (many ? 'Clips ' + a.n + ' to ' + b.n : 'Clip ' + a.n) + ', show in the list', onclick: () => showClip(a.c.id) }, many ? a.n + '–' + b.n : String(a.n));
		}));
	};
	paintNums(spNumsW || Math.max(200, Math.min(innerWidth, 900) - 64));
	if (window.ResizeObserver) new ResizeObserver(() => { const w = nums.clientWidth; if (w && Math.abs(w - spNumsW) > 1) { spNumsW = w; const f = document.activeElement, k = f && nums.contains(f) ? f.dataset.key : null; paintNums(w); if (k) { const b = nums.querySelector('[data-key="' + k + '"]'); if (b) b.focus({ preventScroll: true }); } } }).observe(nums);

	const card = h('section.sp-card', { 'aria-label': 'The session’s sound' },
		items.length ? nums : null, wave,
		h('div.sp-card-foot', playBtn,
			h('div.grow', h('b.sp-len', hms(o.durationMs) + (o.live ? ' so far' : '')),
				h('small', [clipsText(items.length), extracted ? (extracted === 1 ? '1 video' : extracted + ' videos') + ' on the PC' : null, canPlay ? null : st.line].filter(Boolean).join(' · ')))));

	/* the clip list: one card, every state it had (send, new clips since, sent with Send again, locked with its reason) */
	const sent = sentList(file), ids = items.map((x) => x.c.id);
	const fresh = ids.filter((id) => !sent || !sent.ids.includes(id)).length;
	const at = sent ? new Date(sent.at) : null, atText = at ? pad2(at.getHours()) + ':' + pad2(at.getMinutes()) : '';
	const send = () => (controller ? sendClipListNow(file).then(render) : submitList(file));
	const reason = state.link !== 'connected' ? 'Connect to the PC to send the clip list.' : controller ? null
		: !state.hasController ? 'Nobody can send clip lists until the booth chooses a controller.'
			: !state.canSendLists ? "The booth hasn't let this browser send clip lists. You still hear the service and keep your own clips." : null;
	const fullSend = controller ? 'Send clip list to the PC' : 'Send my clip list to the booth';
	const listCard = !items.length ? null
		: reason ? h('section.sp-list.off', h('span.sp-list-ic', icon('lock', 20)), h('div.grow', h('b', fullSend), h('small', reason)))
			: sent && !fresh ? h('section.sp-list.done', { role: 'status' }, h('span.sp-list-ic', icon('check', 20)),
				h('div.grow', h('b', controller ? 'Clip list is on the PC' : 'On the booth, under your name'), h('small', 'Sent at ' + atText + ' with ' + (sent.clips === 1 ? 'its 1 clip' : controller ? 'all ' + sent.clips + ' clips' : sent.clips + ' clips'))),
				h('button.cp-btn.tonal', { type: 'button', onclick: send }, 'Send again'))
				: h('section.sp-list', h('div.grow', h('b', 'Clip list'),
					h('small', sent ? (fresh === 1 ? '1 new clip since it was sent at ' : fresh + ' new clips since it was sent at ') + atText
						: controller ? 'Not on the PC yet' : 'The booth sees it under your name' + (settings.deviceName ? ', ' + settings.deviceName : ''))),
				h('button.cp-btn.main', { type: 'button', 'aria-label': fullSend, onclick: send }, controller ? 'Send to the PC' : 'Send to the booth'));

	/* the clips: numbered rows, one status line and at most one button each */
	const rowOf = (x) => {
		const key = clipKey(x.r, x.c), vi = clipVideoInfo(x.r, x.c), s = videoStand(x.r, x.c, vi);
		const hasVideo = !!(vi && vi.v && vi.v.state === 'done');
		const still = hasVideo ? heroStill(file, x.fc.startMs + Math.min(3000, keptMs(x.fc) / 3)) : null;
		const on = player.key === key, playing = on && !player.paused;
		const thumb = h('button.sp-thumb' + (hasVideo ? '.video' : ''), { type: 'button', 'data-key': 'thumb:' + cssId(x.c.id), 'aria-label': (playing ? 'Stop ' : on ? 'Carry on playing ' : 'Play ') + shortName(x.c),
			style: still ? { backgroundImage: 'url("' + still + '")' } : undefined,
			onclick: () => (playing ? player.stop() : on ? player.toggle() : player.play(key, x.r.file, x.c.startMs, x.c.endMs, x.c.startMs, x.c.skips)) },
			hasVideo ? null : soundBars(22, clipLoud(x.r, x.c, 22), 'sp-tbars'),
			h('span.sp-tnum', { 'aria-hidden': 'true' }, String(x.n)), h('span.sp-tlen', { 'aria-hidden': 'true' }, clipLength(keptMs(x.c))),
			on ? h('span.sp-ton', { 'aria-hidden': 'true' }, icon(playing ? 'stop' : 'play', 22)) : null);
		const btn = s && s.rowAct ? (s.rowAct.ic === 'down'
			? h('button.sp-rbtn.round-dl', { type: 'button', 'aria-label': s.rowAct.full, title: s.rowAct.full, onclick: s.rowAct.fn }, icon('down', 22))
			: h('button.sp-rbtn.' + s.rowAct.kind, { type: 'button', 'aria-label': (s.rowLabel || s.rowAct.label) + ': ' + s.rowAct.full, onclick: s.rowAct.fn }, s.rowLabel || s.rowAct.label)) : null;
		const flash = spFlash && spFlash.id === x.c.id && Date.now() < spFlash.until;
		return h('div.sp-row' + (flash ? '.flash' : '') + (on ? '.playing' : ''), { 'data-clip': cssId(x.c.id) },
			thumb,
			h('button.sp-open', { type: 'button', 'data-key': 'open:' + cssId(x.c.id), 'aria-label': 'Clip info: ' + clipName(x.c, x.r) + (x.c.fav ? ', starred' : '') + (s ? '. ' + s.row : ''),
				onclick: () => { view.pgFocus = 'open:' + cssId(x.c.id); view.sheet = { clip: key }; view.sheetMode = 'clip'; render(); } },
				h('b', x.c.note || shortName(x.c)),
				h('small', tc(x.fc.startMs) + ' · ' + x.by),
				s ? h('span.sp-state.tone-' + s.tone, icon(s.ic, 16), s.row) : null),
			btn,
			h('button.round.sp-more', { type: 'button', 'data-key': 'more:' + cssId(x.c.id), 'aria-label': 'More for ' + shortName(x.c), 'aria-haspopup': 'dialog',
				onclick: () => { view.pgFocus = 'more:' + cssId(x.c.id); view.spMenu = x.c.id; render(); } }, icon('moreV', 22)));
	};

	const body = keepPlace(h('div.sp-body',
		h('div.sp-cols',
			h('div.sp-side', card, listCard),
			h('div.sp-clips',
				h('h3.sp-label', 'Clips', h('span', String(items.length))),
				items.length ? h('div.sp-rows', items.map(rowOf))
					: h('div.sp-empty', h('span.sp-empty-ic', { 'aria-hidden': 'true' }, icon('cut', 34)), h('b', 'No clips yet'),
						h('p', o.live ? 'Press Start clip on Monitor at the moment you want, and the clip shows here.' : 'No clips in this recording. Clips are made on Monitor while it records.')),
				!controller && items.length ? h('div.small.sp-lock', icon('lock', 16), 'Only the controller can get video from the PC') : null))), 'sp:' + file);
	dlg.append(
		h('header.sp-top', h('button.round', { type: 'button', 'aria-label': 'Back', 'data-key': 'sp-back', onclick: leave }, icon('back', 22)),
			h('div.grow', h('h2#session-title', fileBase(file)), h('small', when)),
			h('button.round', { type: 'button', 'data-key': 'sp-more', 'aria-label': 'More about this recording', 'aria-haspopup': 'dialog',
				onclick: () => { view.pgFocus = 'sp-more'; view.sheet = { obs: file }; view.sheetMode = 'clip'; render(); } }, icon('moreV', 22))),
		body);
	const alone = !view.spMenu && !view.sheet;
	setTimeout(() => showOver(dlg, [[body, 'sp:' + file]], alone), 0);

	/* a row's ⋮: everything its old four buttons did, and more, in one sheet over the page */
	const menuItem = items.find((x) => x.c.id === view.spMenu);
	if (view.spMenu && !menuItem) view.spMenu = null;
	return [dlg, menuItem ? clipMenu(menuItem, file) : null, view.sheet && !view.edit ? recordingSheet(true) : null];
}

/** A session row's ⋮ sheet: Play audio, Play video, Edit audio, Clip to Clip Studio, the video's actions now, Share, Clip info. */
function clipMenu(x, file) {
	const { r, c } = x, key = clipKey(r, c), vi = clipVideoInfo(r, c), s = videoStand(r, c, vi);
	const v = vi && vi.v, video = !!(v && v.state === 'done' && vi.controller);
	const md = h('dialog.sheet.sp-menu', { 'aria-labelledby': 'sp-menu-title' });
	const shut = () => { view.spMenu = null; md.close(); render(); };
	const go = (fn) => () => { view.spMenu = null; md.close(); fn(); render(); };
	const item = (label, ic, fn) => h('button.sp-menu-item', { type: 'button', onclick: go(fn) }, icon(ic, 22), h('span', label));
	const share = async () => { view.sharing = true; render(); try { await shareClipAudio(r, c); } finally { view.sharing = false; render(); } };
	md.addEventListener('cancel', (e) => { if (e.target !== md) return; e.preventDefault(); shut(); });
	md.addEventListener('click', (e) => { if (e.target === md) shut(); });
	md.append(h('div.sheet-body',
		h('div.sp-menu-head', h('div.grow', h('h2.card-title#sp-menu-title', shortName(c)), h('div.small', clipLength(keptMs(c)) + ' · ' + tc(x.fc.startMs))),
			h('button.round', { type: 'button', 'aria-label': 'Close', onclick: shut }, icon('close', 22))),
		h('div.sp-menu-list',
			item('Play audio', 'play', () => player.play(key, r.file, c.startMs, c.endMs, c.startMs, c.skips)),
			video ? item('Play video', 'video', () => watchVideo(r, c, v, file)) : null,
			item('Edit audio', 'cut', () => openEditor(r, c)),
			item('Clip to Clip Studio', 'film', () => (video ? openVideoStudio(r, c, v, file) : openStudio(r, c))),
			(s ? s.acts : []).map((k) => item(k.full, k.ic, k.fn)),
			item(view.sharing ? 'Preparing…' : 'Share', 'share', () => { if (view.sharing) return; if (video) { view.pgFocus = 'more:' + cssId(c.id); view.sheet = { clip: key }; view.sheetMode = 'share'; } else share(); }),
			item('Clip info', 'info', () => { view.pgFocus = 'open:' + cssId(c.id); view.sheet = { clip: key }; view.sheetMode = 'clip'; }))));
	setTimeout(() => showOver(md, [], false), 0);
	return md;
}

/** The player and the clip editor, over every page while they're open. */
function overlays() {
	const key = nowPlaying();
	if (!key) view.fullPlayer = false;
	return [view.session && !view.edit ? sessionPage() : null, view.edit ? editorPage() : null, view.fullPlayer && key && !view.edit ? playerSheet(key) : null, view.help ? helpDialog() : null, view.ask ? askDialog() : null, walkthroughDialog()];
}

/** The clip's video on the PC, if it has one: its OBS file, its newest job, its place on the booth list. */
function clipVideoInfo(r, c) {
	if (!booth.available) return null;
	const full = withOpen(r);
	const file = obsFiles(full).find((f) => forObsFile(full, f).clips.some((x) => x.id === c.id));
	if (!file) return null;
	boothLoad(file);
	const fileClip = forObsFile(full, file).clips.find((x) => x.id === c.id);
	const onList = (booth.lists[file] || []).find((b) => b.id === c.id);
	const v = latestVideos(file)[c.id];
	/* the sound was changed after the video was made: the booth list holds the clip's new times */
	const changed = !!(v && v.state === 'done' && onList && v.sig && onList.sig && v.sig !== onList.sig);
	return { file, fileClip, onList, v, changed, controller: state.canSendClipList };
}

/** A picture from the recording for the clip's card, asked of the PC once; null till it's here. */
const heroStills = new Map();
function heroStill(file, ms) {
	const key = file + '@' + Math.round(ms);
	if (heroStills.has(key)) return heroStills.get(key);
	heroStills.set(key, null);
	command('recording.frames', { file, times: [Math.round(ms)], width: 960 }).then((res) => {
		const f = res.ok && res.data && res.data.frames && res.data.frames[0];
		if (f) { heroStills.set(key, '/frame/' + encodeURIComponent(f.token)); if (view.sheet || view.session) render(); }
	});
	return null;
}

/** The clip's sound as bars, for its picture: the real loudness once it's read, a quiet flat line till then. */
function heroWave(r, c) {
	const w = waveFor(r.file, c.startMs, c.endMs), n = 56, span = Math.max(1, c.endMs - c.startMs);
	return soundBars(n, (k) => { const v = w && w.env ? loudAt(w, c.startMs + span * (k + 0.5) / n) : null; return v == null ? null : Math.max(0.08, v * 1.6); }, 'ci-wave');
}

/**
 * Clip info, as the phone's: the picture (the video's frame, or the clip's real sound), Play video and
 * Play audio, the name and its tags, the video card (the only place that speaks of the video), then
 * the booth list and Delete clip as plain rows. Its top and the bottom keys (Edit note, Edit audio,
 * Clip to Clip Studio, Share) are recordingSheet's, around this.
 */
function clipPageRows(r, c, key, close) {
	const x = clipVideoInfo(r, c);
	const v = x && x.v, controller = x && x.controller;
	const hasVideo = !!(v && v.state === 'done');
	const name = shortName(c);
	const lenMs = x ? keptMs(x.fileClip) : keptMs(c);
	const playVideo = () => watchVideo(r, c, v, x.file);
	if (view.sheetMode === 'share') {
		const choice = (label, ic, sub, onclick) => h('button.ci-choice', { type: 'button', onclick }, h('span.ci-choice-ic', { 'aria-hidden': 'true' }, icon(ic, 22)), h('span.grow', h('b', label), h('small', sub)));
		return [h('p.small', 'Share or save ' + name + '. Then pick an app, or save it to this device.'),
			h('div.ci-choices', choice('Video', 'video', 'The extracted video as it is', () => { view.sheetMode = 'clip'; askDownload(v, name, lenMs); }),
				choice('Audio only', 'music', 'The sound with your latest edits', () => { view.sheetMode = 'clip'; shareClip(r, c); })),
			h('div.row.end', h('button.btn.text', { type: 'button', onclick: () => { view.sheetMode = 'clip'; render(); } }, 'Cancel'))];
	}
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
	const pic = h('button.ci-pic' + (hasVideo ? '.video' : '.sound'), { type: 'button', 'data-key': 'ci-pic', 'aria-label': canVideo ? 'The video. Play it.' : 'The sound. Play it.',
		onclick: canVideo ? playVideo : playAudio, style: still ? { backgroundImage: 'url("' + still + '")' } : undefined },
		hasVideo ? null : heroWave(r, c),
		h('span.ci-pic-play', { 'aria-hidden': 'true' }, icon('play', 30)),
		h('span.ci-len', clipLength(lenMs)));
	const pill = (label, ic, main, onclick, k) => h('button.ci-pill' + (main ? '.main' : ''), { type: 'button', 'data-key': k, onclick }, icon(ic, 22), label);
	const on = player.key === key;
	const audioLabel = ciLoading === key ? 'Loading…' : on ? (canVideo ? 'Playing…' : 'Playing audio…') : 'Play audio';
	const edit = () => { view.sheetMode = 'note'; render(); };
	const tags = c.tags || [];
	const cuts = cleanSkips(c).length;
	const meta = [clipLength(keptMs(c)) + ' · starts ' + (r.session ? clockAt(r, c.startMs).slice(0, 5) : clockAt(r, c.startMs)),
		cuts ? cuts + ' cut out' : null, c.recovered ? 'saved after the page closed' : null].filter(Boolean).join(' · ');
	return [
		pic,
		h('div.ci-pills', canVideo ? [pill('Play video', 'play', true, playVideo, 'ci-video'), pill(audioLabel, 'head', false, playAudio, 'ci-audio')] : pill(audioLabel, 'play', true, playAudio, 'ci-audio')),
		h('div.ci-text',
			h('h2.ci-title#sheet-title', name),
			h('div.ci-meta', meta),
			c.name && c.name !== name ? h('div.ci-meta', 'Recorded as ' + c.name) : null),
		/* the tags, then + Tag while there are few: both open Edit note */
		h('div.ci-tags', tags.map((t) => h('button.ci-tag', { type: 'button', 'aria-label': tagLabel(t) + '. Edit the note and tags', onclick: edit }, tagLabel(t))),
			tags.length < 3 ? h('button.ci-tag.add', { type: 'button', 'aria-label': 'Add a tag', onclick: edit }, '+ Tag') : null),
		videoCard(videoStand(r, c, x)),
		h('div.ci-rows',
			clipBoothRow(r, c),
			/* Delete is there, on its own at the foot, still asking first */
			h('button.ci-row.danger', { type: 'button', 'data-key': 'ci-delete', onclick: () => { view.sheetMode = 'delete'; render(); } }, h('span.ci-row-ic', { 'aria-hidden': 'true' }, icon('trash', 22)), h('span.grow', h('b', 'Delete clip'))))];
}
/** Share: the sound as it is now; it says it's busy while the file is made. */
async function shareClip(r, c) { view.sharing = true; render(); try { await shareClipAudio(r, c); } finally { view.sharing = false; render(); } }
/** Clip info's top: Back (Close as a sheet on a wide screen), where it's from, the star. */
function clipTop(r, c, close) {
	const full = withOpen(r), file = obsFiles(full).find((f) => forObsFile(full, f).clips.some((x) => x.id === c.id));
	return h('div.ci-top',
		h('button.round.ci-back', { type: 'button', 'aria-label': 'Back', onclick: () => close() }, icon('back', 22)),
		h('button.round.ci-close', { type: 'button', 'aria-label': 'Close', onclick: () => close() }, icon('close', 22)),
		h('span.ci-where', (file ? fileBase(file) : entryName(r)) + ' · ' + dayLabel(r.startedAt)),
		/* the star: one tap, so the best clips are easy to find again */
		h('button.round.ci-star' + (c.fav ? '.on' : ''), { type: 'button', 'aria-pressed': String(!!c.fav), 'aria-label': 'Star', onclick: () => { c.fav = !c.fav; saveRecordings(); } }, icon(c.fav ? 'starOn' : 'star', 24)));
}
/** Clip info's bottom keys, pinned: Edit note, Edit audio, Clip to Clip Studio, Share (with a video, it asks which). */
function clipKeys(r, c, key, close) {
	const x = clipVideoInfo(r, c), v = x && x.v, video = !!(v && v.state === 'done' && x.controller);
	const k = (label, ic, onclick, busy) => h('button.cp-key', { type: 'button', 'data-key': 'cp-' + ic, disabled: !onclick, 'aria-busy': busy ? 'true' : undefined, onclick: onclick || undefined },
		h('span.cp-ic', { 'aria-hidden': 'true' }, busy ? h('span.spinner') : icon(ic, 22)), h('span.cp-label', label));
	return h('div.cp-bar', { role: 'group', 'aria-label': 'Clip actions' },
		k('Edit note', 'edit', () => { view.sheetMode = 'note'; render(); }),
		/* the editor comes back here when it closes */
		k('Edit audio', 'cut', () => { view.editBack = key; close(true); openEditor(r, c); }),
		/* Clip Studio opens over this page, which waits under it */
		k('Clip to Clip Studio', 'film', () => (video ? openVideoStudio(r, c, v, x.file) : openStudio(r, c))),
		k(view.sharing ? 'Preparing…' : 'Share', 'share', view.sharing ? null : video ? () => { view.sheetMode = 'share'; render(); } : () => shareClip(r, c), !!view.sharing));
}

/** One sheet for a clip (Play, Trim, Note, Download, Delete) or a recording (Export, Delete). */
function recordingSheet(over) {
	/* over a session's page, that page shows it, on top of itself */
	if (view.session && !over && obsRecordings().some((o) => o.file === view.session)) return null;
	const dlg = h('dialog.sheet', { 'aria-labelledby': 'sheet-title' });
	/* [keep]: leaving for the editor, which comes back to the same place */
	const close = (keep) => { if (view.sheet.clip && keep !== true) pageScroll.delete('ci:' + view.sheet.clip); view.sheet = null; view.sheetMode = 'clip'; dlg.close(); render(); };
	let title = '', sub = '', body = [];
	if (view.sheet.clip) {
		const key = view.sheet.clip;
		const r = recordings.find((x) => key.startsWith(x.file + ':'));
		const c = r && r.clips.find((x) => clipKey(r, x) === key);
		if (!c) { view.sheet = null; return null; }
		const mode = view.sheetMode || 'clip';
		title = mode === 'note' ? 'Note and tags' : mode === 'share' ? 'Share or save' : mode === 'delete' ? 'Delete ' + shortName(c) + '?' : clipName(c, r);
		/* one time of day (when it began), then the day: never two clock times side by side */
		sub = clipLength(keptMs(c)) + (cleanSkips(c).length ? ' · ' + cleanSkips(c).length + ' cut out' : '') + ' · ' + clockAt(r, c.startMs) + ' · ' + dayLabel(r.startedAt) + (c.recovered ? ' · saved after the page closed' : '');
		/* the secondary actions are one neutral set; Play above is the one coloured action */
		const tile = (label, ic, t, onclick) => h('button.sheet-tile', { type: 'button', onclick }, icon(ic, 22), label);
		if (mode === 'note') {
			const input = h('input', { type: 'text', value: c.note || '', maxlength: 140, 'aria-label': 'Note for this clip', placeholder: 'What happens in this clip?' });
			/* tags are chosen here and kept when it's saved; the built-in few, any used before, and new ones typed */
			const choices = tagChoices(c.tags || []);
			const picked = new Set((c.tags || []).map((t) => choices.find((x) => x.toLowerCase() === t.toLowerCase()) || t));
			/* the chosen tags move up into a row of their own, started by +; the rest wait below.
			 * The text box for a new tag shows only once + is pressed. */
			const chosenRow = h('div.pill-row.tag-chosen'), restRow = h('div.pill-row'), restHead = h('div.small.tag-head', 'More tags');
			const fresh = h('input', { type: 'text', maxlength: 24, 'aria-label': 'New tag', placeholder: 'New tag, such as Baptism' });
			const freshRow = h('div.row.tag-fresh', { hidden: true }, fresh, h('button.btn.tonal', { type: 'button', onclick: () => addFresh() }, 'Add'));
			const plus = h('button.tag-plus', { type: 'button', 'aria-label': 'New tag', 'aria-expanded': 'false', onclick: () => {
				freshRow.hidden = !freshRow.hidden; plus.setAttribute('aria-expanded', String(!freshRow.hidden)); plus.classList.toggle('on', !freshRow.hidden);
				if (!freshRow.hidden) fresh.focus();
			} }, icon('plus', 20));
			const toggle = (t) => { if (picked.has(t)) picked.delete(t); else picked.add(t); paint(); };
			const paint = () => {
				chosenRow.replaceChildren(plus, ...[...picked].map((t) => tagPill(t, true, () => toggle(t))),
					...(picked.size || !freshRow.hidden ? [] : [h('span.small', 'Tap a tag below, or + for a new one')]));
				const rest = choices.filter((t) => !picked.has(t));
				restRow.replaceChildren(...rest.map((t) => tagPill(t, false, () => toggle(t))));
				restHead.hidden = restRow.hidden = !rest.length;
			};
			paint();
			const addFresh = () => {
				const t = fresh.value.trim().slice(0, 24);
				if (t && ![...picked].some((x) => x.toLowerCase() === t.toLowerCase())) { if (!choices.includes(t)) choices.push(t); picked.add(t); }
				fresh.value = ''; freshRow.hidden = true; plus.classList.remove('on'); plus.setAttribute('aria-expanded', 'false'); paint();
			};
			fresh.addEventListener('keydown', (e) => { if (e.key === 'Enter') { e.preventDefault(); addFresh(); } });
			const save = () => { addFresh(); const v = input.value.trim(); c.note = v; c.tags = [...picked]; view.sheetMode = 'clip'; saveRecordings(); toast('Saved'); render(); };
			input.addEventListener('keydown', (e) => { if (e.key === 'Enter') save(); });
			setTimeout(() => input.focus(), 0);
			body = [input, h('div.small.tag-head', 'Chosen'), chosenRow, freshRow, restHead, restRow,
				h('div.row', h('button.btn.outline.grow', { type: 'button', onclick: () => { view.sheetMode = 'clip'; render(); } }, 'Cancel'), h('button.btn.primary.grow', { type: 'button', onclick: save }, 'Save'))];
		} else {
			body = clipPageRows(r, c, key, close);
			/* deleting asks first, then Undo still follows */
			if (mode === 'delete') body = [h('p.small', 'The clip, its note and its tags go from this browser. The OBS recording on the PC isn’t touched.'),
				h('div.row.end',
					h('button.btn.text', { type: 'button', onclick: () => { view.sheetMode = 'clip'; render(); } }, 'Cancel'),
					h('button.btn.text.danger-text', { type: 'button', onclick: () => {
						if (player.key === key) player.stop();
						r.clips = r.clips.filter((x) => x.id !== c.id);
						saveRecordings();
						offerUndo('Clip deleted', () => { r.clips.push(c); r.clips.sort((a, b) => a.startMs - b.startMs); saveRecordings(); });
						close();
					} }, 'Delete'))];
		}
	} else {
		const o = obsRecordings().find((x) => x.file === view.sheet.obs);
		if (!o) { view.sheet = null; return null; }
		const v = obsClips(o.file);
		title = recordingTitle(o) + ' · ' + durationText(o.durationMs);
		sub = clipsText(v.clips.length) + ' · ' + fileBase(o.file);
		const exportRow = (f) => h('div.export-row',
			h('button.export-main', { type: 'button', 'aria-label': 'Download the ' + f.label + ' list', onclick: () => {
				settings.exportFormat = f.id; saveSettings();
				download(fileBase(o.file) + '.' + Exporter.ext(f.id), new Blob([Exporter.export(v, f.id)], { type: 'text/plain' }));
				close();
			} },
				h('span.format-badge', f.badge),
				h('span.grow', h('div', f.label), h('div.small', f.hint)),
				h('span.export-down', { 'aria-hidden': 'true' }, icon('down', 18), h('span', 'Download'))),
			h('button.copy', { type: 'button', 'aria-label': 'Copy the ' + f.label + ' list', onclick: async () => {
				try { await navigator.clipboard.writeText(Exporter.export(v, f.id)); toast('Copied'); } catch { toast("This browser didn't allow copying."); }
			} }, 'Copy'));
		const st = obsState(o);
		sub += ' · ' + st.line;
		/* its sound, as in the app: Play once it's here (with Share), Save while it's on the PC, the
		 * progress while it comes over, and, while OBS still records it, Sync when it stops */
		const playing = player.key === 'aac:' + o.file;
		const sound = st.action === 'play'
			? h('div.row', h('button.btn.primary.big.grow', { type: 'button', onclick: () => { if (playing) player.stop(); else player.playAac(o.file); close(); } }, icon(playing ? 'stop' : 'play', 18), playing ? 'Stop playing' : 'Play'),
				h('button.btn.outline.big', { type: 'button', onclick: () => shareAacFile(o.file) }, icon('share', 18), 'Share sound'))
			: st.action === 'stop'
				? h('div.save-progress', h('div.grow', h('div', st.line), h('div.bar', h('i', { style: { width: st.pct + '%' } }))),
					h('button.btn.outline', { type: 'button', onclick: () => cancelAac(o.file) }, 'Stop'))
				: st.action === 'none'
					? syncRowFor(o.file)
					: h('button.btn.primary.big', { type: 'button', disabled: !st.enabled, onclick: () => saveAac(o.file) }, icon(st.action === 'retry' ? 'sync' : 'down', 18),
						st.action === 'retry' ? 'Try saving again' : st.enabled ? 'Save sound to this browser' : 'Connect to save its sound');
		/* one export: the format chosen in Settings, with the others a step away */
		const main = Exporter.formats.find((f) => f.id === settings.exportFormat) || Exporter.formats[0];
		const others = Exporter.formats.filter((f) => f !== main);
		body = [
			v.clips.length ? obsTimeline(o, v.clips) : null,
			boothSection(o.file),
			sound,
			v.clips.length ? h('div.small', 'Export its clip list, in the recording’s own times.') : h('div.small', 'No clips in this recording.'),
			v.clips.length ? h('div.export-list', exportRow(main)) : null,
			v.clips.length ? h('details.other-formats', h('summary', 'Other formats'), h('div.export-list', others.map(exportRow))) : null,
			/* the controller saves this recording's clip list beside it on the PC, now */
			v.clips.length && state.canSendClipList && state.link === 'connected'
				? h('div.row', h('button.btn.outline', { type: 'button', onclick: () => sendClipListNow(o.file) }, icon('upload', 18), 'Send clip list to the PC'))
				: v.clips.length && !state.canSendClipList ? h('div.small', NOT_CONTROLLER_CLIP_LIST) : null,
			o.live ? null : h('div.row.end', h('button.btn.text.danger-text', { type: 'button', onclick: () => { if (removeObs(o.file)) close(); } }, icon('trash', 18), 'Remove from list')),
			h('div.small', { style: { textAlign: 'center' } }, 'The recording itself stays on the PC.')];
	}
	const bare = view.sheet.clip && (view.sheetMode || 'clip') === 'clip';
	const places = [];
	if (bare) {
		/* Clip info: a page of its own on a phone (a centred sheet from 720 px), the keys pinned under what scrolls */
		const r = recordings.find((x) => view.sheet.clip.startsWith(x.file + ':')), c = r.clips.find((x) => clipKey(r, x) === view.sheet.clip);
		const scroller = keepPlace(h('div.sheet-body.clip-page', body), 'ci:' + view.sheet.clip);
		places.push([scroller, 'ci:' + view.sheet.clip]);
		dlg.classList.add('ci-page');
		dlg.append(h('div.ci-col', clipTop(r, c, close), scroller, clipKeys(r, c, view.sheet.clip, close)));
	} else dlg.append(h('div.sheet-body',
		h('div.sheet-head', h('div.grow', h('h2.card-title#sheet-title', title), h('div.small', sub)),
			h('button.round.sheet-close', { type: 'button', 'aria-label': 'Close', onclick: () => close() }, icon('close', 22))),
		body));
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); close(); });
	dlg.addEventListener('click', (e) => { if (e.target === dlg) close(); });
	setTimeout(() => showOver(dlg, places, false), 0);
	return dlg;
}

/* ---------- settings ---------- */
function settingsPage() {
	/* in the order you meet them: connect, listen, clip and play back, keep, run the show, be told, the device itself */
	const groups = [
		['Connection', 'ok', [
			['info', 'pc', 'OBS PC', () => state.pc + ' · ' + location.host],
			['text', 'name', 'This browser in OBS', 'deviceName'],
		]],
		['Listening', 'teal', [
			['switch', 'head', 'Start listening when connected', 'autoListen'],
			['choice', 'mute', 'When you play a clip, lower the mix', 'duckPct', [[80, 'By 80%'], [90, 'By 90%'], [100, 'All the way']]],
		]],
		['Clips', 'rec', [
			['choice', 'replay', ['Clip that saves the last', 'One tap, for a moment already gone by'], 'clipLastSec', [[15, '15 s'], [30, '30 s'], [60, '1 min']]],
			['choice', 'timer', 'Ask "Still clipping?" after', 'remindMin', [[0, 'Never'], [5, '5 min'], [10, '10 min'], [20, '20 min']]],
			['switch', 'keyboard', 'Space starts and ends a clip', 'spaceForClip'],
			['switch', 'bookmark', ['Mark clips in the OBS recording', 'Adds a chapter at each clip, which editors and players show'], 'chapters'],
			['choice', 'export', 'Export as', 'exportFormat', Exporter.formats.map((f) => [f.id, f.label])],
		]],
		['Booth and PC', 'ok', [
			/* the .edl and .csv beside the recording on the PC: only the controller's list is saved there */
			...(state.canSendClipList ? [['choice', 'upload', ['Clip list on the PC', 'Saved beside the recording for the editor'], 'pcClipLists', [[true, 'Automatically'], [false, 'Only when I send it']]]]
				: [['info', 'upload', 'Clip list on the PC', () => 'Controller only'], ['note', 'device', NOT_CONTROLLER_CLIP_LIST]]),
			/* the booth list on the PC: the controller's clips go straight on; the others suggest */
			...(booth.available ? (state.canSendClipList
				? [['info', 'device', ['Booth list', 'Your clips go straight on it'], () => 'Controller'],
					['choice', 'cut', ['Videos others ask for', 'The OBS Director app on the PC extracts them'], 'videoApproval', [[true, 'Wait for my approval'], [false, 'Extracted straight away']]]]
				: [['choice', 'device', ['Booth list', 'When your clips are offered to the controller'], 'suggestAuto', [[false, 'Only when I tap'], [true, 'Automatically']]],
					['info', 'cut', 'Videos you ask for', () => (booth.approval ? 'The controller approves them' : 'Extracted straight away')]]) : []),
		]],
		['Files and storage', 'purple', [
			['choice', 'calendar', ['Keep sessions without clips for', 'Sessions with clips stay, with their sound, until you delete them'], 'keepDays', [[7, '7 days'], [30, '30 days'], [0, 'Forever']]],
			['info', 'disk', 'Sound saved here', () => deviceSpace.line()],
			...(deviceSpace.note() ? [['note', 'device', deviceSpace.note()]] : []),
			['action', 'install', 'Back up clips and notes', 'Save a file', () => backupAll()],
			['action', 'upload', 'Restore from a backup', 'Choose a file', () => restoreBackup()],
			...(clipCount() ? [['danger', 'trash', 'Delete all clips', 'Delete', askDeleteAll]] : []),
			['danger', 'trash', ['Forget this browser', 'Removes clips, sound and settings here; OBS asks to allow it again'], 'Remove', askForget],
		]],
		['Recording and stream', 'orange', [
			/* stopping the service recording can't be undone: never shorter than a second */
			['choice', 'timer', 'Hold to stop recording', 'holdMs', [[1000, '1 s'], [2000, '2 s']]],
			['choice', 'mute', 'Warn if the mix is silent for', 'silenceSeconds', [[0, 'Off'], [10, '10 s'], [20, '20 s'], [30, '30 s']]],
			['switch', 'peak', 'Warn if the mix is too loud (peaks at 0 dB)', 'alertClipping'],
			['switch', 'stop', 'Warn if someone else stops the recording', 'alertRecStop'],
			['choice', 'disk', 'Warn if disk space drops below', 'diskHours', [[1, '1 h'], [2, '2 h'], [4, '4 h']]],
			['choice', 'chart', 'Warn if dropped frames pass', 'dropsPerMinute', [[50, '50 a minute'], [100, '100 a minute'], [500, '500 a minute']]],
		]],
		['This device', 'blue', [
			['choice', 'tune', 'Look', 'look', [['auto', 'Automatic'], ['material', 'Material You'], ['glass', 'Liquid Glass']]],
			['choice', 'tap', 'Touch sound', 'touchSound', [[0, 'Off'], [25, '25%'], [50, '50%'], [75, '75%'], [100, '100%']]],
			/* iPhones don't let a page vibrate, so the choice isn't offered there */
			...(navigator.vibrate ? [['choice', 'vibrate', 'Vibration (phones only)', 'haptics', [[0, 'Off'], [1, 'Light'], [2, 'Medium'], [3, 'Strong']]]] : []),
			...(navigator.wakeLock ? [['switch', 'device', 'Keep the screen on while connected', 'keepScreenOn']] : []),
		]],
		['Help and troubleshooting', 'orange', [
			['info', 'log', 'Page log', () => applog.items.length + (applog.items.length === 1 ? ' line · ' : ' lines · ') + applog.kb() + ' KB'],
			['action', 'install', ['Save the log', 'To this device’s Downloads'], 'Save', () => saveLog()],
			['action', 'share', 'Share the log', 'Send it', () => shareLog()],
			['action', 'trash', 'Clear the log', 'Clear', () => { applog.clear(); toast('Log cleared'); render(); }],
		]],
	];
	const item = ([kind, ic, labelText, key, options], t, first) => {
		const tile = h('span.tint-tile', icon(ic, 18));
		/* a technical row says in one line what it does */
		const [label, sub] = Array.isArray(labelText) ? labelText : [labelText, null];
		const named = () => (sub ? h('span.grow.setting-text', h('span', label), h('span.setting-sub', sub)) : h('span.grow', label));
		const base = { style: first ? { borderTop: 0 } : null };
		if (kind === 'switch') {
			const on = !!settings[key];
			return h('button.setting', Object.assign({ type: 'button', role: 'switch', 'aria-checked': String(on), onclick: () => { settings[key] = !on; saveSettings(); if (key === 'keepScreenOn') { if (settings.keepScreenOn) wake.hold(); else wake.drop(); } render(); } }, base),
				tile, named(), h('span.switch', { 'aria-checked': String(on), 'aria-hidden': 'true' }));
		}
		if (kind === 'choice' && key === 'videoApproval') {
			/* kept on the PC, not in this browser */
			const sel = h('select.choice', { 'aria-label': label, onchange: (e) => setVideoApproval(options[e.target.selectedIndex][0]) },
				options.map(([v, l]) => h('option', { selected: booth.approval === v }, l)));
			return h('label.setting', base, tile, named(), sel);
		}
		if (kind === 'choice') {
			const sel = h('select.choice', { 'aria-label': label, onchange: (e) => { const o = options[e.target.selectedIndex]; settings[key] = o[0]; if (key === 'suggestAuto') scheduleClipLists(); saveSettings(); if (key === 'touchSound' || key === 'haptics') feedback.tap(); if (key === 'haptics') feedback.buzz([60, 90, 60]); if (key === 'look') { applyLook(); tokenCache.clear(); } if (key === 'pcClipLists') scheduleClipLists(); render(); } },
				options.map(([v, l]) => h('option', { selected: settings[key] === v }, l)));
			return h('label.setting', base, tile, named(), sel);
		}
		if (kind === 'note') return h('div.setting.setting-note', base, tile, h('span.grow.small', label));
		if (kind === 'danger') {
			return h('button.setting.danger-row', Object.assign({ type: 'button', onclick: options }, base), tile, named(), h('span.value', key));
		}
		if (kind === 'action') {
			return h('button.setting', Object.assign({ type: 'button', onclick: options }, base), tile, h('span.grow', label), h('span.value', key));
		}
		if (kind === 'range') {
			const val = h('span.value.info', settings[key] + '%');
			const r = h('input', { type: 'range', min: 80, max: 100, step: 5, value: settings[key], 'aria-label': label, 'aria-valuetext': settings[key] + ' percent' });
			r.addEventListener('input', () => { settings[key] = Number(r.value); val.textContent = settings[key] + '%'; r.setAttribute('aria-valuetext', settings[key] + ' percent'); });
			r.addEventListener('change', saveSettings);
			return h('div.setting.with-range', base, h('div.row', tile, h('span.grow', label), val), r, h('div.small', options));
		}
		if (kind === 'text') {
			const input = h('input', { type: 'text', value: settings[key], maxlength: 40, 'aria-label': label,
				onchange: (e) => { settings[key] = e.target.value.trim() || defaultName(); saveSettings(); toast('OBS shows the new name from the next connection.'); render(); } });
			return h('label.setting.with-field', base, tile, h('span.grow', label), input);
		}
		/* the whole value on hover, when it's cut short */
		const v = bind(h('span.value.info'), key);
		live.push([v, null, () => { if (v.title !== v.textContent) v.title = v.textContent; }]);
		return h('div.setting', base, tile, named(), v);
	};
	return [h('h1.sr', 'Settings'),
		groups.map(([title, t, rows]) => [h('div.group-label', title), h('div.list', rows.map((r, i) => item(r, t, i === 0)))]),
		h('div.group-label', 'About'),
		h('section.section', h('div', { style: { fontWeight: 500 } }, 'OBS Director page ' + VERSION + (state.plugin ? ' · plugin ' + state.plugin : '')),
			h('div.small', 'This page comes from the plugin, so it updates when you update the plugin on the PC. Settings, clips and saved audio stay in this browser; it talks only to the OBS PC.'),
			h('div.row', h('button.btn.outline', { type: 'button', onclick: () => location.reload() }, 'Reload the page'),
				h('button.btn.outline', { type: 'button', onclick: () => { view.help = true; render(); } }, 'How OBS Director works'))),
	];
}

/** The page's own question before anything that can't be put back: a title with the counts, a line on
 * what goes and what stays, Cancel (where focus starts) and the action in red. One look for every such
 * question, in both looks, instead of the browser's own box. view.ask = { title, body, label, run }. */
function askDialog() {
	const a = view.ask;
	const dlg = h('dialog.ask', { 'aria-labelledby': 'ask-title', 'aria-describedby': 'ask-body' });
	const close = () => { view.ask = null; dlg.close(); render(); };
	/* a question with choices: toggle rows (When, Send, Quality), then one button that takes them all */
	const picked = {};
	for (const t of a.toggles || []) picked[t.id] = t.initial;
	const rows = h('div.toggle-rows');
	const paint = () => rows.replaceChildren(...(a.toggles || []).filter((t) => !t.shownWhen || t.shownWhen(picked)).map((t) => {
		const hint = t.hint ? t.hint(picked[t.id]) : null;
		return h('div.toggle-row', h('div.toggle-label', t.label),
			h('div.toggle-track', { role: 'radiogroup', 'aria-label': t.label },
				t.options.map(([id, label]) => h('button.toggle-opt' + (picked[t.id] === id ? '.on' : ''), { type: 'button', role: 'radio', 'aria-checked': String(picked[t.id] === id),
					onclick: () => { picked[t.id] = id; paint(); } }, label))),
			hint ? h('div.small', hint) : null);
	}));
	paint();
	dlg.append(h('div', { style: { display: 'flex', flexDirection: 'column', gap: '14px' } },
		h('h2.card-title#ask-title', a.title),
		h('p.small#ask-body', a.body),
		a.toggles ? rows : null,
		a.toggles ? h('button.btn.primary.big.toggle-go', { type: 'button', onclick: () => { view.ask = null; dlg.close(); a.run(picked); render(); } }, a.icon ? icon(a.icon, 20) : null, a.label) : null,
		a.toggles ? h('button.btn.text.toggle-cancel', { type: 'button', onclick: close }, 'Cancel') : null,
		a.toggles ? null : h('div.row.end', h('button.btn.text', { type: 'button', autofocus: true, onclick: close }, 'Cancel'),
			/* a question with two answers (now, or after the service) isn't a warning: no red */
			a.alt ? h('button.btn.tonal', { type: 'button', onclick: () => { view.ask = null; dlg.close(); a.alt.run(); render(); } }, a.alt.label) : null,
			h(a.plain ? 'button.btn.primary' : 'button.btn.danger-fill', { type: 'button', onclick: () => { view.ask = null; dlg.close(); a.run(); render(); } }, a.label))));
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); close(); });
	setTimeout(() => { openModal(dlg); }, 0);
	return dlg;
}
function askDeleteAll() {
	const n = clipCount();
	view.ask = { title: 'Delete ' + clipsText(n) + '?', label: 'Delete ' + clipsText(n), run: deleteAllClips,
		body: 'Their notes, tags and saved mix audio go from this browser. The OBS recordings on the PC aren’t touched, and clipping carries on. You can undo for a few seconds.' };
	render();
}
function askForget() {
	const n = clipCount();
	view.ask = { title: 'Remove everything from this browser?', label: 'Remove everything',
		body: (n ? clipsText(n) + ' and ' : '') + mb(deviceSpace.used) + ' of saved sound go, with your settings. This can’t be undone. OBS will ask someone at the PC to allow this browser again. The OBS recordings on the PC aren’t touched.',
		run: () => {
			try { Object.keys(localStorage).filter((k) => k.startsWith('obsdirector.')).forEach((k) => localStorage.removeItem(k)); } catch { /* fine */ }
			try { indexedDB.deleteDatabase('obsdirector'); } catch { /* fine */ }
			location.reload();
		} };
	render();
}

/** A short guide to the whole page, from the ? on Monitor and from Settings, About. */
/*
 * The first time this browser is connected: three short steps, Connect, Listen and Clip, one at a
 * time, then never again (Help can show them once more). Skip closes it at any step.
 */
const WALK = [
	['pc', 'You’re connected', () => 'This page comes from OBS Director on ' + (state.pc || 'the PC') + '. If it ever says Offline, check this device’s Wi-Fi and that OBS is open there.'],
	['head', 'Listen to the mix', () => 'Switch on Listen to hear what OBS records, through this device, and see its level. The live mix is lowered while you play a clip.'],
	['cut', 'Clip the moments', () => 'Press Start clip when something worth keeping begins and End clip when it’s over. Missed the start? Clip that saves the last ' + clipLength(settings.clipLastSec * 1000) + '. Trim any clip later.'],
];
function walkthroughDialog() {
	if (view.walk === undefined && !settings.walkthroughSeen && state.link === 'connected' && view.name === 'monitor' && !view.help && !view.sheet && !view.edit && !document.querySelector('dialog.studio')) view.walk = 0;
	if (view.walk === undefined || view.walk === null) return null;
	const i = view.walk;
	const [ic, title, text] = WALK[i];
	const dlg = h('dialog.sheet.walk', { 'aria-labelledby': 'walk-title' });
	const done = () => { settings.walkthroughSeen = true; saveSettings(); view.walk = null; dlg.close(); render(); };
	const go = (n) => { view.walk = n; render(); };
	dlg.append(h('div.sheet-body.walk-body',
		h('div.walk-dots', { 'aria-hidden': 'true' }, WALK.map((_, n) => h('span' + (n === i ? '.on' : '')))),
		h('span.tint-tile.walk-icon', icon(ic, 30)),
		h('h2.card-title#walk-title', title),
		h('p.walk-text', text()),
		h('div.sr', { role: 'status' }, 'Step ' + (i + 1) + ' of ' + WALK.length),
		h('div.row.walk-actions',
			i < WALK.length - 1 ? h('button.btn.text', { type: 'button', onclick: done }, 'Skip') : null,
			h('span.grow'),
			i > 0 ? h('button.btn.outline', { type: 'button', onclick: () => go(i - 1) }, 'Back') : null,
			h('button.btn.primary', { type: 'button', 'data-key': 'walk-next', onclick: () => (i < WALK.length - 1 ? go(i + 1) : done()) }, i < WALK.length - 1 ? 'Next' : 'Start'))));
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); done(); });
	setTimeout(() => { if (!dlg.open) openModal(dlg); }, 0);
	return dlg;
}

function helpDialog() {
	const dlg = h('dialog.help', { 'aria-labelledby': 'help-title' });
	const close = () => { view.help = false; dlg.close(); render(); };
	/* answers to what comes up during a service; a problem on screen opens its own answer */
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
			['clip', 'Make a clip', 'Press Start clip when something good happens and End clip when it\u2019s over' + (touch ? '' : ' (Space does both)') + '. Cancel throws it away, with Undo for a few seconds. Add a note after, or later in Recordings.'],
			['stop', 'Stop the recording', 'Hold the red Stop on Monitor for ' + hold + '. Only the device allowed to control the recording can stop it; the others show a lock.'],
			['stage', 'Use Stage mode', 'Stage, at the top right' + (touch ? '' : ' (or press S)') + ', shows a big dim timer, the level and Clip, for use beside a stage. ' + (touch ? 'Exit stage mode' : 'Esc or Exit stage mode') + ' leaves it.'],
			['first', 'Connect the first time', 'This page comes from the OBS Director plugin on the PC. The first time, someone at the PC clicks Allow in OBS.'],
			touch ? null : ['keys', 'Use the keyboard', 'Space starts and ends a clip, L listens, S opens Stage mode, Esc leaves it. Enter sends on Desk.'],
		].filter(Boolean)],
	];
	const want = typeof view.help === 'string' ? view.help : null;
	dlg.append(h('div', { style: { display: 'flex', flexDirection: 'column', gap: '10px' } },
		h('div.sheet-head', h('h2.card-title.grow.help-title#help-title', 'Help'),
			h('button.round.sheet-close', { type: 'button', 'aria-label': 'Close help', onclick: close }, icon('close', 22))),
		groups.map(([label, items]) => [h('h3.help-group', label),
			items.map(([id, q, a]) => h('details.help-answer', { open: id === want, id: 'help-' + id }, h('summary', q), h('p.small', a)))]),
		h('button.btn.outline', { type: 'button', onclick: () => { view.help = false; dlg.close(); view.walk = 0; render(); } }, 'Show the three steps again')));
	dlg.addEventListener('cancel', (e) => { if (e.target !== dlg) return; e.preventDefault(); close(); });
	setTimeout(() => { openModal(dlg); }, 0);
	return dlg;
}

/* ---------- stage mode ---------- */
function stageView() {
	const s = state.status || {};
	const running = state.clipStart !== null;
	const r = sessionEntry();
	const btn = h('button.big-clip' + (running ? '.running' : ''), { type: 'button', 'data-key': 'clip', onclick: toggleClip, disabled: !canClip() && !running },
		running ? bind(h('span.b'), () => clipLength(runningClipMs())) : h('span.b', icon('cut', 34), 'Start clip'),
		h('span.s', running ? 'End clip' : canClip() ? nextClipName() : clipBlockedWhy()));
	if (running) live.push([btn, null, () => btn.setAttribute('aria-label', 'End clip, ' + clipLength(runningClipMs()) + ' long')]);
	return h('main.stage', h('h1.sr', 'Stage mode'),
		state.link !== 'connected'
			? h('div.top.stale', h('span.dot', { style: { background: 'var(--amber-ink)' } }), bind(h('span'), () => 'No connection to ' + (state.pc || 'the PC') + ' · last seen ' + (s.recActive ? 'recording' : 'stopped')))
			: h('div.top', h('span.dot', { style: { background: s.recActive ? 'var(--stage-rec)' : 'var(--stage-muted)' } }), (s.recActive ? (s.recPaused ? 'PAUSED' : 'REC') : 'NOT RECORDING') + ' · ' + state.pc),
		bind(h('div.time' + (state.link !== 'connected' ? '.stale' : '')), () => tc(nowFileTimeMs())),
		/* the level only while listening: an empty meter would look like a silent mix */
		state.listening ? meterBlock(true) : h('div.stage-meter-off', 'Level shows while you listen' + (touchScreen() ? '' : ' · press L')),
		/* what just happened, big enough to read from beside the stage; a note waits for Recordings */
		h('div.stage-status' + (running && reminder.showing ? '.remind' : ''), { role: 'status' }, running && reminder.showing ? 'Still clipping? ' + clipLength(runningClipMs()) + ' so far' : state.noteFor && freshSaved() ? freshSaved() + ' · note it later in Recordings'
			: freshSaved() || (r ? clipsText(r.clips.length) : 'No clips') + ' so far'),
		btn,
		/* a clip started by mistake can be thrown away here too, with the same Undo as on Monitor */
		running ? h('button.stage-cancel', { type: 'button', 'data-key': 'stage-cancel', onclick: cancelClip }, 'Cancel clip')
			: h('button.stage-cancel', { type: 'button', 'data-key': 'stage-last', onclick: clipLast, disabled: !canClipLast() }, 'Clip that · last ' + clipLength(settings.clipLastSec * 1000)),
		touchScreen() ? null : h('div.hint', 'Space starts and ends a clip. Esc leaves stage mode.'),
		h('button.exit', { type: 'button', onclick: () => { view.name = 'monitor'; render(); } }, 'Exit stage mode'));
}

/* =============================================================== running */

function tick() {
	if (structureKey() !== signature) return render();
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
	if (e.key === ' ' && settings.spaceForClip && state.link === 'connected' && !e.repeat && (!t || t.tagName !== 'BUTTON' || view.name === 'stage')) {
		e.preventDefault();
		toggleClip();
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
	store.set('recordings', recordings);
}
window.addEventListener('pagehide', onLeave);
window.addEventListener('beforeunload', onLeave);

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
/* the first time, ask what to call this browser before connecting: OBS shows it on its Allow question */
if (!settings.nameChosen) state.link = 'naming';
render();
if (settings.nameChosen) connect();
