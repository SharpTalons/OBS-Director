package dev.sharptalons.obsdirector.audio

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Lines up the OBS recording's AAC copy with the phone's live copy of the same stretch of the mix.
 * Their times are close but not exact (the encoder adds a little delay at the start, and timing
 * jitters), so this finds the offset to add: synced time = live time + [Result.alignMs].
 *
 * Both are cut to 1 kHz loudness envelopes and cross-correlated over ±[maxLagMs]; the peak is
 * then refined on the full-rate sound over ±10 ms, on the loudest two seconds. A match is
 * accepted only if the normalised correlation is at least [MIN_CONFIDENCE], and a stretch that is
 * (nearly) silent is rejected: there is nothing to line up.
 *
 * Pure, so it can be tested with synthetic sound.
 */
object Align {
    const val MIN_CONFIDENCE = 0.6

    data class Result(val alignMs: Double, val confidence: Double)

    /**
     * [live]: mono sound at [rate], the stretch to line up. [synced]: mono sound at [rate] from the
     * OBS copy, starting [maxLagMs] before the stretch and ending [maxLagMs] after it. Null if
     * they can't be lined up.
     */
    fun find(live: FloatArray, synced: FloatArray, rate: Int, maxLagMs: Int = 500): Result? {
        val per = rate / 1000
        if (per <= 0 || live.size < per * 1000) return null
        val le = envelope(live, per)
        val se = envelope(synced, per)
        if (!hasSound(le)) return null
        val maxLag = maxLagMs
        var best = -2.0
        var bestLag = 0
        for (lag in -maxLag..maxLag) {
            val c = ncc(le, se, maxLag + lag) ?: continue
            if (c > best) { best = c; bestLag = lag }
        }
        if (best < MIN_CONFIDENCE) return null
        // refine at full rate, ±10 ms around the peak, on the loudest 2 s of the stretch
        val win = minOf(live.size, rate * 2)
        val start = loudest(le, win / per) * per
        val a = live.copyOfRange(start, minOf(live.size, start + win))
        val around = maxLag * per + bestLag * per + start
        var fine = -2.0
        var fineLag = 0
        for (d in -10 * per..10 * per) {
            val c = ncc(a, synced, around + d) ?: continue
            if (c > fine) { fine = c; fineLag = d }
        }
        val alignMs = bestLag + fineLag.toDouble() / per
        return Result(alignMs, maxOf(best, fine).coerceAtMost(1.0))
    }

    /**
     * How many frames later [test] starts than [ref] (0..[maxLag]): an encoder adds a little
     * silence at the start of what it writes. Null if [ref]'s start is too quiet to tell.
     */
    fun startDelay(ref: FloatArray, test: FloatArray, maxLag: Int): Int? {
        val len = minOf(ref.size, test.size - maxLag)
        if (len <= 0) return null
        val a = ref.copyOfRange(0, len)
        var energy = 0.0
        for (v in a) energy += v * v
        if (energy / len < 1e-6) return null
        var best = -2.0
        var at = 0
        for (d in 0..maxLag) {
            val c = ncc(a, test, d) ?: continue
            if (c > best) { best = c; at = d }
        }
        return if (best >= MIN_CONFIDENCE) at else null
    }

    /** Mean absolute level per millisecond. */
    fun envelope(x: FloatArray, per: Int): FloatArray {
        val n = x.size / per
        val out = FloatArray(n)
        for (i in 0 until n) {
            var s = 0f
            for (k in i * per until (i + 1) * per) s += abs(x[k])
            out[i] = s / per
        }
        return out
    }

    private fun hasSound(e: FloatArray): Boolean {
        var mean = 0.0
        for (v in e) mean += v
        mean /= e.size
        if (mean < 1e-3) return false
        var varSum = 0.0
        for (v in e) varSum += (v - mean) * (v - mean)
        return varSum / e.size > 1e-7
    }

    /** Index (in envelope steps) where the loudest [len]-step window starts. */
    private fun loudest(e: FloatArray, len: Int): Int {
        if (len >= e.size) return 0
        var sum = 0.0
        for (i in 0 until len) sum += e[i]
        var best = sum
        var at = 0
        for (i in len until e.size) {
            sum += e[i] - e[i - len]
            if (sum > best) { best = sum; at = i - len + 1 }
        }
        return at
    }

    /** Normalised cross-correlation of [a] with [b] starting at [off]; null if out of range or flat. */
    private fun ncc(a: FloatArray, b: FloatArray, off: Int): Double? {
        if (off < 0 || off + a.size > b.size) return null
        var ma = 0.0; var mb = 0.0
        for (i in a.indices) { ma += a[i]; mb += b[off + i] }
        ma /= a.size; mb /= a.size
        var num = 0.0; var da = 0.0; var db = 0.0
        for (i in a.indices) {
            val x = a[i] - ma
            val y = b[off + i] - mb
            num += x * y; da += x * x; db += y * y
        }
        if (da <= 1e-12 || db <= 1e-12) return null
        return num / sqrt(da * db)
    }
}
