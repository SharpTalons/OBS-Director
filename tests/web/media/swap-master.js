/*
 * The made-up mix the checks of swap.test.js hear: 60 s at 48 kHz, mono. Noise whose loudness changes every 50 ms, with a
 * sharp clap every 2.5 s. Both the checks and the page make the same samples from this; swap-master.m4a is it as AAC:
 *   node swap-master.js out.wav && ffmpeg -i out.wav -c:a aac -b:a 56k swap-master.m4a
 */
'use strict';
function swapMaster(seed = 1) {
	const rate = 48000, out = new Float32Array(rate * 60);
	let n = seed * 2654435761 >>> 0, level = 0, low = 0;
	const next = () => { n = (Math.imul(n, 1664525) + 1013904223) >>> 0; return n / 4294967296; };
	for (let i = 0; i < out.length; i++) {
		if (i % 2400 === 0) level = 0.03 + 0.3 * next() * next();
		low = 0.75 * low + 0.25 * (next() * 2 - 1);
		out[i] = low * level * 2;
		const clap = i % 120000 - 60000;
		if (clap >= 0 && clap < 240) out[i] += (next() * 2 - 1) * 0.6 * (1 - clap / 240);
		out[i] = Math.max(-1, Math.min(1, out[i]));
	}
	return out;
}
if (typeof module === 'object' && module.exports) {
	module.exports = swapMaster;
	if (require.main === module) {
		const x = swapMaster(), v = Buffer.alloc(44 + x.length * 2);
		v.write('RIFF', 0); v.writeUInt32LE(36 + x.length * 2, 4); v.write('WAVEfmt ', 8); v.writeUInt32LE(16, 16); v.writeUInt16LE(1, 20); v.writeUInt16LE(1, 22);
		v.writeUInt32LE(48000, 24); v.writeUInt32LE(96000, 28); v.writeUInt16LE(2, 32); v.writeUInt16LE(16, 34); v.write('data', 36); v.writeUInt32LE(x.length * 2, 40);
		for (let i = 0; i < x.length; i++) v.writeInt16LE(Math.round(x[i] * 32767), 44 + i * 2);
		require('fs').writeFileSync(process.argv[2], v);
	}
}
