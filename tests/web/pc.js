/*
 * A stand-in for the OBS PC, for the browser checks: it serves src/web as the plugin and the PC app do (the same
 * Content-Security-Policy, the version written into app.js) and answers the page's WebSocket as docs/PROTOCOL.md says.
 * Nothing leaves the browser: Playwright answers every request to http://director.test itself.
 */
'use strict';
const fs = require('fs');
const path = require('path');

const WEB = process.env.WEB_DIR || path.join(__dirname, '..', '..', 'src', 'web');
const HOST = 'director.test';
const TYPES = { html: 'text/html; charset=utf-8', js: 'text/javascript; charset=utf-8', css: 'text/css; charset=utf-8', svg: 'image/svg+xml', png: 'image/png', wav: 'audio/wav', woff2: 'font/woff2', wasm: 'application/wasm', tflite: 'application/octet-stream' };
const CSP = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data: blob:; font-src 'self'; media-src 'self' blob:; "
	+ `connect-src 'self' ws://${HOST}; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`;

class Pc {
	constructor() {
		/** what the PC says of itself, on top of the usual */
		this.welcome = {};
		/** 'welcome', 'pending' (waits for Allow) or an error's code */
		this.answer = 'welcome';
		this.rec = { active: false, paused: false, fileTimeMs: 0, file: '', nextName: '2026-12-26 10-00-00' };
		this.recordings = [];
		/** every message the page sent */
		this.got = [];
		/** the booth list of each recording, and the videos */
		this.lists = {};
		this.jobs = [];
		/** answers to commands by name: (args) => data */
		this.on = { 'recordings.list': () => ({ recordings: this.recordings, port: 4470 }), 'video.list': () => ({ jobs: this.jobs, requests: [], approval: false }),
			'list.get': ({ file }) => ({ file, clips: this.lists[file] || [] }),
			'list.sync': ({ file, clips }) => ({ file, clips: this.lists[file] = clips.map((c, i) => Object.assign({ n: i + 1, state: 'official', sig: 's' + c.id }, c)) }),
			'video.request': ({ file, clipId }) => {
				const job = { id: 'job-' + clipId, file, clipId, n: 1, title: '', state: 'waiting', progress: 0, when: 'now', created: Date.now() };
				this.jobs = [job];
				return { state: 'queued', already: false, job };
			} };
		this.sock = null;
		this.timer = null;
	}
	async attach(context) {
		await context.route(`http://${HOST}/**`, (route) => {
			const name = new URL(route.request().url()).pathname.slice(1) || 'index.html';
			const file = path.join(WEB, name);
			if (!file.startsWith(WEB) || !fs.existsSync(file)) return route.fulfill({ status: 404, body: 'Not found' });
			let body = fs.readFileSync(file);
			if (name === 'app.js') body = body.toString().replaceAll('@PLUGIN_VERSION@', '0.0.0');
			return route.fulfill({ status: 200, body, headers: { 'Content-Type': TYPES[name.split('.').pop()] || 'application/octet-stream', 'Content-Security-Policy': name === 'track.js' ? CSP.replace("script-src 'self'", "script-src 'self' 'wasm-unsafe-eval'") : CSP } });
		});
		await context.routeWebSocket(`ws://${HOST}/ws`, (ws) => {
			this.sock = ws;
			ws.onMessage((text) => this.take(ws, JSON.parse(text)));
			ws.onClose(() => { if (this.sock === ws) this.stop(); });
		});
	}
	send(m) { if (this.sock) this.sock.send(JSON.stringify(m)); }
	event(name, data = {}) { this.send({ type: 'event', event: name, data }); }
	take(ws, m) {
		this.got.push(m);
		if (m.type === 'hello') {
			if (this.answer === 'pending') return this.send({ type: 'pending', message: 'Waiting for someone to press Allow in OBS on BOOTH-PC.' });
			if (this.answer !== 'welcome') return this.send({ type: 'error', code: this.answer, message: 'Not allowed in OBS.' });
			return this.allow();
		}
		if (m.type === 'ping') return this.send({ type: 'pong', t: m.t });
		if (m.type !== 'cmd') return;
		const how = this.on[m.cmd];
		const data = how ? how(m.args) : {};
		/* {refused: code}: the PC says no */
		ws.send(JSON.stringify(data && data.refused ? { type: 'result', id: m.id, ok: false, error: data.refused } : { type: 'result', id: m.id, ok: true, data }));
	}
	allow() {
		this.send(Object.assign({ type: 'welcome', pc: 'BOOTH-PC', plugin: '0.0.0', obs: '33.0.0', canControl: true, canSendClipList: true, hasController: true, cutter: true, videoApproval: false }, this.welcome));
		this.status();
		clearInterval(this.timer);
		this.timer = setInterval(() => { if (this.rec.active && !this.rec.paused) this.rec.fileTimeMs += 250; this.status(); }, 250);
	}
	status() { this.send({ type: 'status', rec: this.rec, stream: { active: false }, pc: { cpu: 5, fps: 30 }, scene: 'Wide' }); }
	stop() { clearInterval(this.timer); this.timer = null; this.sock = null; }
	/** The connection goes, as when the network drops. */
	async drop() { const s = this.sock; this.stop(); if (s) await s.close(); }
	commands(name) { return this.got.filter((m) => m.type === 'cmd' && m.cmd === name); }
}

module.exports = { Pc, HOST };
