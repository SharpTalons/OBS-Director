package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

/**
 * Tighten on made sound: voices whose words begin and end softly, with room noise or music under them. A voice counts as
 * heard from 34 dB under its own loudest; no cut may touch that.
 */
class TightenScenesTest {
    private val rate = 16_000
    private val per = rate / 100

    private class Scene(val gains: List<Float>, val pause: Double, val noise: Float, val music: Float)
    private class Made(val peaks: FloatArray, val voice: BooleanArray)

    /** Ten sentences of four words: each word rises in 60 ms, holds, and dies away over 600 ms. */
    private fun make(s: Scene): Made {
        val random = java.util.Random(4)
        val voice = ArrayList<Float>()
        val loud = ArrayList<Float>()
        fun rest(seconds: Double) = repeat((seconds * rate).toInt()) { voice += 0f; loud += 0f }
        rest(2.2)
        for (gain in s.gains) {
            repeat(4) { word ->
                val rise = (0.06 * rate).toInt(); val hold = (0.3 * rate).toInt(); val die = (0.6 * rate).toInt()
                for (i in 0 until rise + hold + die) {
                    val e = when {
                        i < rise -> 0.02f.pow(1 - i.toFloat() / rise)
                        i < rise + hold -> 1f
                        else -> 0.01f.pow((i - rise - hold).toFloat() / die)
                    }
                    voice += (gain * e * sin(2 * PI * (180 + word * 40) * i / rate)).toFloat()
                    loud += gain
                }
                rest(0.15)
            }
            rest(s.pause)
        }
        val n = voice.size / per * per
        val all = FloatArray(n) { i ->
            val t = i.toDouble() / rate
            val m = s.music * (sin(2 * PI * 220 * t) + 0.7 * sin(2 * PI * 277 * t) + 0.5 * sin(2 * PI * 330 * t)) * (0.75 + 0.25 * sin(2 * PI * 0.3 * t))
            voice[i] + (random.nextGaussian() * s.noise).toFloat() + m.toFloat()
        }
        val peaks = FloatArray(n / per) { k -> (0 until per).maxOf { abs(all[k * per + it]) } }
        val heard = BooleanArray(n / per) { k -> (0 until per).any { abs(voice[k * per + it]) > loud[k * per + it] * 10f.pow(-34f / 20) && loud[k * per + it] > 0 } }
        return Made(peaks, heard)
    }

    /** What Tighten cuts of [scene]; no cut may hold any of a voice. */
    private fun cuts(scene: Scene): List<Skip> {
        val m = make(scene)
        val length = m.peaks.size * 10L
        val p = Tighten.plan(Clip("c", 0, length), Tighten.Sound(0, m.peaks))
        for (k in p.gone) {
            val lost = (k.fromMs / 10 until k.toMs / 10).count { m.voice[it.toInt()] }
            assertEquals("ms of voice cut by $k", 0, lost * 10)
        }
        return p.gone
    }

    private val same = List(10) { 0.5f }

    @Test fun evenVoicesInAQuietRoom() = assertTrue(cuts(Scene(same, 2.5, 0.0006f, 0f)).size >= 10)
    @Test fun softAndLoudVoices() = assertTrue(cuts(Scene(listOf(0.6f, 0.5f, 0.06f, 0.5f, 0.05f, 0.6f, 0.08f, 0.5f, 0.04f, 0.6f), 2.5, 0.0008f, 0f)).size >= 8)
    @Test fun fewPauses() { cuts(Scene(List(10) { 0.6f }, 1.7, 0.002f, 0f)) }
    @Test fun softVoicesInANoisyRoom() { cuts(Scene(listOf(0.5f, 0.1f, 0.5f, 0.08f, 0.5f, 0.1f, 0.6f, 0.07f, 0.5f, 0.1f), 2.5, 0.006f, 0f)) }
    @Test fun softMusicUnderTheVoices() { cuts(Scene(listOf(0.5f, 0.15f, 0.5f, 0.1f, 0.5f, 0.2f, 0.6f, 0.15f, 0.5f, 0.1f), 2.5, 0.001f, 0.01f)) }

    @Test fun loudMusicUnderTheVoicesCutsNothing() {
        val m = make(Scene(same, 2.5, 0.001f, 0.06f))
        val p = Tighten.plan(Clip("c", 0, m.peaks.size * 10L), Tighten.Sound(0, m.peaks))
        assertTrue(p.nothing && p.unclear)
    }
}
