package dev.sharptalons.obsdirector.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * A made-up sound a little like music, for the Spectrum page's preview: a drum on the beat, a bass line, chords and a high
 * tick over a little noise. [SECONDS] long, and it goes round.
 */
class ExampleSound {
    private val sound = FloatArray(RATE * SECONDS)

    init {
        val random = java.util.Random(4)
        val bass = doubleArrayOf(55.0, 55.0, 73.4, 82.4)
        val chords = arrayOf(doubleArrayOf(220.0, 277.2, 329.6), doubleArrayOf(220.0, 261.6, 329.6), doubleArrayOf(293.7, 370.0, 440.0), doubleArrayOf(329.6, 415.3, 493.9))
        var low = 0.0
        for (i in sound.indices) {
            val t = i.toDouble() / RATE
            val bar = t.toInt() % bass.size
            val beat = t % 0.5
            val tick = t % 0.25
            fun wave(hz: Double) = sin(2 * PI * hz * t)
            val drum = sin(2 * PI * (50 * beat - 20 * exp(-beat * 30) / 30)) * exp(-beat * 9)
            var v = 0.45 * drum + 0.2 * wave(bass[bar]) + 0.08 * wave(bass[bar] * 2)
            // each note with a few of its overtones, fainter as they go up
            for (note in chords[bar]) for (n in 1..8) v += 0.05 / n.toDouble().pow(1.3) * wave(note * n * (1 + 0.003 * sin(2 * PI * 5 * t)))
            val noise = random.nextDouble() - 0.5
            low += (noise - low) * 0.12
            v += 0.05 * low + 0.10 * (noise - low) * exp(-tick * 40) + 0.004 * noise
            sound[i] = v.toFloat()
        }
    }

    /** Fills [left] and [right] with the sound that ends at [atNanos]; returns its rate. */
    fun read(atNanos: Long, left: FloatArray, right: FloatArray): Int {
        val end = (atNanos / 1000 % (SECONDS * 1_000_000L)) * RATE / 1_000_000
        for (k in left.indices) {
            val v = sound[Math.floorMod(end - left.size + k, sound.size.toLong()).toInt()]
            left[k] = v; right[k] = v
        }
        return RATE
    }

    companion object {
        const val RATE = 44_100
        const val SECONDS = 4
    }
}
