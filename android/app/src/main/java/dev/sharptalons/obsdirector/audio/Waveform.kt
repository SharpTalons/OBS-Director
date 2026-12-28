package dev.sharptalons.obsdirector.audio

import java.io.File
import kotlin.math.abs

/**
 * The editor's waveform, read from the audio files themselves, so its peaks and pauses are the ones
 * you hear. The sound is read 10 s at a time ([chunk]), as the loudest sample in every 10 ms ([BIN_MS]).
 */
object Waveform {
    const val BIN_MS = 10L
    const val CHUNK_MS = 10_000L
    const val BINS = (CHUNK_MS / BIN_MS).toInt()

    /** The loudest sample (0..1, either channel) in every [BIN_MS] of interleaved stereo [pcm] at [rate]. */
    fun peaks(pcm: ShortArray, rate: Int = PcmCodec.RATE): FloatArray {
        val step = (rate * BIN_MS / 1000).toInt().coerceAtLeast(1)
        val frames = pcm.size / 2
        val out = FloatArray((frames + step - 1) / step)
        for (b in out.indices) {
            var p = 0
            for (f in b * step until minOf(frames, (b + 1) * step)) p = maxOf(p, abs(pcm[f * 2].toInt()), abs(pcm[f * 2 + 1].toInt()))
            out[b] = p / 32768f
        }
        return out
    }

    /**
     * The peaks of [fromMs]..[fromMs] + [CHUNK_MS] from [pieces] (each file with the time it starts at,
     * in order; each runs until the next starts). Null if none of it could be read.
     */
    fun chunk(pieces: List<Pair<File, Long>>, fromMs: Long, go: () -> Boolean = { true }): FloatArray? {
        val out = FloatArray(BINS)
        var any = false
        for ((k, piece) in pieces.withIndex()) {
            val (file, s) = piece
            val e = pieces.getOrNull(k + 1)?.second ?: Long.MAX_VALUE
            val a = maxOf(fromMs, s); val b = minOf(fromMs + CHUNK_MS, e)
            if (b <= a) continue
            val pcm = PcmCodec.decode(file, (a - s).toDouble(), (b - s).toDouble(), go) ?: continue
            val p = peaks(pcm)
            val off = ((a - fromMs) / BIN_MS).toInt()
            for (i in p.indices) if (off + i < BINS) out[off + i] = p[i]
            any = true
        }
        return if (any) out else null
    }

    /**
     * The peaks of [fromMs]..[toMs] from [pieces] (as in [chunk]), each piece read in one pass with one decoder. Null when a
     * piece in the stretch can't be read that way, or there is none: then they are read in chunks.
     */
    fun whole(pieces: List<Pair<File, Long>>, fromMs: Long, toMs: Long, go: () -> Boolean = { true }): FloatArray? {
        val out = FloatArray(((toMs - fromMs) / BIN_MS).toInt())
        var any = false
        for ((k, piece) in pieces.withIndex()) {
            val (file, s) = piece
            val a = maxOf(fromMs, s); val b = minOf(toMs, pieces.getOrNull(k + 1)?.second ?: Long.MAX_VALUE)
            if (b <= a) continue
            val p = PcmCodec.peaks(file, (a - s).toDouble(), (b - s).toDouble(), go) ?: return null
            val off = ((a - fromMs) / BIN_MS).toInt()
            for (i in p.indices) if (off + i < out.size) out[off + i] = p[i]
            any = true
        }
        return out.takeIf { any }
    }

    /**
     * How loud [t0]..[t1] is (0..1, linear), for one bar: mostly its average, with some of its loudest
     * moment, so a bar covering several words still dips where they pause, and a short bang still shows.
     * From the chunks read from the audio where there are some, otherwise from the stored loudness
     * [envelope] (one value per 100 ms, the square root of the peak). A bin with nothing in its chunk
     * (not saved yet) also falls back to the envelope.
     */
    fun peak(t0: Long, t1: Long, chunks: Map<Long, FloatArray>, envelope: List<Float>): Float {
        var top = 0f; var sum = 0f; var n = 0
        var t = t0.coerceAtLeast(0)
        while (t < t1) {
            val chunk = chunks[t / CHUNK_MS]
            val v = chunk?.get(((t % CHUNK_MS) / BIN_MS).toInt())?.takeIf { it > 0f }
                ?: (envelope.getOrNull((t / Trim.ENVELOPE_MS).toInt()) ?: 0f).let { it * it }
            if (v > top) top = v
            sum += v; n++
            t += if (chunk != null) BIN_MS else Trim.ENVELOPE_MS
        }
        return if (n == 0) 0f else 0.35f * top + 0.65f * (sum / n)
    }

    /** What the loudest bars are scaled to: nearly the loudest of [envelope], so one bang doesn't flatten the rest. */
    fun scale(envelope: List<Float>): Float {
        if (envelope.isEmpty()) return 1f
        val sorted = envelope.map { it * it }.sorted()
        return sorted[((sorted.size - 1) * 0.995).toInt()].coerceAtLeast(0.02f)
    }
}
