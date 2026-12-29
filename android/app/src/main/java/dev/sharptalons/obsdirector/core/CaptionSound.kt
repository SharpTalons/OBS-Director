package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.PcmCodec
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A clip's sound as the listener takes it: 16 kHz mono, a stretch at a time. */
internal object CaptionSound {
    const val RATE = 16_000
    private const val TAPS = 24
    /** a low-pass at 7.5 kHz of 48 kHz sound, so that nothing folds back when two samples in three go */
    private val filter: FloatArray = FloatArray(TAPS * 2 + 1) { i ->
        val k = (i - TAPS).toDouble()
        val x = 2 * PI * 7_500 / 48_000
        val sinc = if (k == 0.0) x / PI else sin(x * k) / (PI * k)
        (sinc * (0.54 + 0.46 * cos(PI * k / TAPS))).toFloat()
    }

    /** Interleaved stereo at 48 kHz to mono at 16 kHz, into [out] from [at]. */
    fun down(stereo: ShortArray, out: FloatArray, at: Int) {
        val frames = stereo.size / 2
        for (i in 0 until minOf(frames / 3, out.size - at)) {
            val mid = i * 3
            var sum = 0f
            for (k in filter.indices) {
                val f = (mid + k - TAPS).coerceIn(0, frames - 1)
                sum += filter[k] * (stereo[f * 2] + stereo[f * 2 + 1])
            }
            out[at + i] = (sum / 65536f).coerceIn(-1f, 1f)
        }
    }

    /**
     * [fromMs]..[toMs] of session time from [pieces] (each file with the time it starts at); what there is no sound for is
     * silence. Null when stopped by [go], or when the sound that is there couldn't be read.
     */
    fun read(pieces: List<Pair<File, Long>>, fromMs: Long, toMs: Long, go: () -> Boolean,
             decode: (File, Double, Double, () -> Boolean) -> ShortArray? = { f, a, b, g -> PcmCodec.decode(f, a, b, g) }): FloatArray? {
        val out = FloatArray(((toMs - fromMs) * RATE / 1000).toInt().coerceAtLeast(0))
        var tried = false
        var any = false
        val sorted = pieces.sortedBy { it.second }
        for ((i, piece) in sorted.withIndex()) {
            val (file, starts) = piece
            val a = maxOf(fromMs, starts)
            val b = minOf(toMs, sorted.getOrNull(i + 1)?.second ?: Long.MAX_VALUE)
            if (b <= a) continue
            // ten seconds at a time: never much of it held twice
            var t = a
            while (t < b) {
                if (!go()) return null
                val end = minOf(b, t + 10_000)
                tried = true
                val pcm = decode(file, (t - starts).toDouble(), (end - starts).toDouble(), go)
                if (pcm != null) { down(pcm, out, ((t - fromMs) * RATE / 1000).toInt()); any = true }
                t = end
            }
        }
        return out.takeIf { (any || !tried) && go() }
    }
}
