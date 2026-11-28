package dev.sharptalons.obsdirector.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class AlignTest {
    private val rate = 8000 // small, so the tests are quick; the method doesn't depend on it
    private val maxLag = 500

    /** Speech-like: noise and a tone under a slowly changing loudness. */
    private fun programme(seconds: Int, seed: Int): FloatArray {
        val r = Random(seed)
        val n = seconds * rate
        val out = FloatArray(n)
        var level = 0.3f
        for (i in 0 until n) {
            if (i % (rate / 10) == 0) level = 0.05f + r.nextFloat() * 0.6f
            out[i] = level * ((r.nextFloat() * 2 - 1) * 0.6f + sin(2 * PI * 220 * i / rate).toFloat() * 0.4f)
        }
        return out
    }

    /** The live stretch and the OBS copy around it, the copy [offsetMs] later in its own time. */
    private fun pair(offsetMs: Int, noise: Float = 0f, gap: IntRange? = null): Pair<FloatArray, FloatArray> {
        val src = programme(14, 7)
        val liveStart = 2 * rate
        val live = src.copyOfRange(liveStart, liveStart + 10 * rate)
        gap?.let { for (i in it) live[i] = 0f }
        // synced[k] is the sound at live time (k / rate − maxLag − offset)
        val r = Random(3)
        val synced = FloatArray(live.size + 2 * maxLag * rate / 1000) { k ->
            val t = liveStart + k - (maxLag + offsetMs) * rate / 1000
            (if (t in src.indices) src[t] else 0f) + (r.nextFloat() * 2 - 1) * noise
        }
        return live to synced
    }

    @Test fun findsKnownOffsets() {
        for (off in listOf(0, 37, 150, 400, -250)) {
            val (live, synced) = pair(off)
            val res = assertNotNull_(Align.find(live, synced, rate, maxLag), "offset $off")
            assertEquals("offset $off", off.toDouble(), res.alignMs, 0.5)
        }
    }

    @Test fun findsItThroughNoise() {
        val (live, synced) = pair(120, noise = 0.05f)
        val res = assertNotNull_(Align.find(live, synced, rate, maxLag), "noisy")
        assertEquals(120.0, res.alignMs, 1.0)
    }

    @Test fun aGapInTheLiveCopyDoesNotThrowItOff() {
        val (live, synced) = pair(60, gap = 3 * rate until 3 * rate + rate / 2)
        val res = assertNotNull_(Align.find(live, synced, rate, maxLag), "gap")
        assertEquals(60.0, res.alignMs, 1.0)
    }

    @Test fun silenceIsRejected() {
        assertNull(Align.find(FloatArray(10 * rate), FloatArray(11 * rate), rate, maxLag))
    }

    @Test fun unrelatedSoundIsRejected() {
        val live = programme(10, 1)
        val other = programme(11, 99)
        assertNull(Align.find(live, other, rate, maxLag))
    }

    @Test fun measuresAnEncodersStartDelay() {
        val ref = programme(2, 5)
        val delayed = FloatArray(ref.size + 400) { if (it < 170) 0f else ref.getOrElse(it - 170) { 0f } }
        assertEquals(170, Align.startDelay(ref, delayed, 300))
        assertEquals(0, Align.startDelay(ref, ref.copyOf(ref.size + 300), 300))
        assertNull(Align.startDelay(FloatArray(rate), FloatArray(rate + 300), 300)) // silence: can't tell
    }

    private fun <T> assertNotNull_(v: T?, what: String): T { assertNotNull(what, v); return v!! }
}
