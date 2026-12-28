package dev.sharptalons.obsdirector.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The graph's dB numbers are true: a tone reads its own level at its own pitch, noise the power in the band, a full-scale sine being 0 dB. */
class SpectrumLevelTest {
    private val n = Spectrum.SIZE
    private val columns = 500
    private val rates = listOf(44_100, 48_000)
    private fun columnHz(j: Double, count: Int = columns) = Spectrum.LOW_HZ * (Spectrum.HIGH_HZ / Spectrum.LOW_HZ).pow(j / count)
    private fun columnOf(hz: Double) = (columns * ln(hz / Spectrum.LOW_HZ) / ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ)).toInt()
    private fun tone(hz: Double, rate: Int, amp: Double = 1.0, phase: Double = 0.3) = FloatArray(n) { (amp * sin(2 * PI * hz * it / rate + phase)).toFloat() }
    private fun drawn(s: Spectrum, average: SpectrumAverage, count: Int = columns) = FloatArray(count).also { s.columns(it, average = average) }
    private fun db(p: Double) = 10 * log10(p)

    /** The highest column of a sine at [hz] and [amp]: how far its level (dB) and its place (semitones) are off. */
    private fun errors(s: Spectrum, average: SpectrumAverage, out: FloatArray, hz: Double, amp: Double): Pair<Double, Double> {
        s.columns(out, average = average)
        var top = 0
        for (j in out.indices) if (!out[j].isNaN() && out[j] > out[top]) top = j
        return out[top] - db(amp * amp) to 12 * ln(columnHz(top + 0.5, out.size) / hz) / ln(2.0)
    }

    private fun sines(frequencies: List<Double>, what: String) {
        val amp = 10.0.pow(-24.0 / 20)
        var level = 0.0; var place = 0.0
        val bad = ArrayList<String>()
        for (rate in rates) {
            val s = Spectrum()
            for (hz in frequencies) {
                val t = tone(hz, rate, amp, 0.7)
                s.analyse(t, t, rate)
                for (count in listOf(400, 1024)) {
                    val out = FloatArray(count)
                    // half a column, and a twentieth of a semitone
                    val near = 6 * ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ) / ln(2.0) / count + 0.05
                    for (average in SpectrumAverage.entries) {
                        val (off, semitones) = errors(s, average, out, hz, amp)
                        if (abs(off) > abs(level)) level = off
                        if (abs(semitones) > abs(place)) place = semitones
                        if (abs(off) > 0.1 || abs(semitones) > near)
                            bad += "%.1f at %d, %d columns, %s: %.2f dB, %.2f semitones".format(hz, rate, count, average.label, off, semitones)
                    }
                }
            }
        }
        println("SPECTRUM $what: worst level error %+.3f dB, worst pitch error %+.3f semitones".format(level, place))
        assertTrue("${bad.size}: ${bad.take(12)}", bad.isEmpty())
    }

    @Test fun aSineReadsItsTrueLevelAtItsTruePitchAtEveryStep() =
        sines(listOf(31.5, 41.2, 55.0, 82.4, 110.0, 220.0, 331.0, 440.0, 650.0, 1_000.0, 1_777.0, 2_637.0, 5_000.0, 9_999.0, 15_000.0), "sines")

    @Test fun aSineNeitherDipsNorBumpsWhereTwoWindowsMeet() {
        fun sweep(from: Double) = (0..48).map { from * 2.0.pow(it / 48.0) }
        sines(sweep(250.0) + sweep(2_000.0), "cross-overs")
    }

    @Test fun twoTonesAnOctaveApartBothReadTrue() {
        for (rate in rates) for (f in listOf(31.0, 50.0, 63.0, 440.0, 5_000.0)) for (average in SpectrumAverage.entries) {
            val a = tone(f, rate, 0.4); val b = tone(f * 2, rate, 0.4, 1.1)
            val both = FloatArray(n) { a[it] + b[it] }
            val s = Spectrum()
            s.analyse(both, both, rate)
            val c = drawn(s, average)
            // neither adds to the other: each still reads its own level
            for (hz in listOf(f, f * 2)) assertEquals("$hz at $rate, ${average.label}", db(0.16), (columnOf(hz / 1.06)..columnOf(hz * 1.06)).maxOf { c[it] }.toDouble(), 0.6)
        }
    }

    /** Pink noise of exactly equal power in every octave from 10 Hz to 22 kHz, [rms] loud: made in the frequencies. */
    private fun pink(rate: Int, rms: Double): FloatArray {
        val size = 1 shl 21
        val re = DoubleArray(size); val im = DoubleArray(size)
        val random = java.util.Random(21)
        for (k in 1 until size / 2) {
            val hz = k.toDouble() * rate / size
            if (hz < LOW || hz > HIGH) continue
            val a = 1 / sqrt(hz); val p = random.nextDouble() * 2 * PI
            re[k] = a * cos(p); im[k] = a * sin(p); re[size - k] = re[k]; im[size - k] = -im[k]
        }
        Fft(size).run(re, im)
        val got = sqrt(re.sumOf { it * it } / size)
        return FloatArray(size) { (re[it] * rms / got).toFloat() }
    }

    /** The drawn columns' mean power over [frames] pieces of [sound], less the level the band should hold, at each of [at]. */
    private fun noiseErrors(sound: FloatArray, rate: Int, average: SpectrumAverage, count: Int, want: (Double) -> Double, at: List<Double>, frames: Int = 200): List<Double> {
        val s = Spectrum()
        val l = FloatArray(n)
        val out = FloatArray(count)
        val sum = DoubleArray(count)
        repeat(frames) { f ->
            val from = (f * 7919L * 13 % (sound.size - n)).toInt()
            sound.copyInto(l, 0, from, from + n)
            s.analyse(l, l, rate)
            s.columns(out, average = average)
            for (j in out.indices) sum[j] += 10.0.pow(out[j] / 10.0)
        }
        return at.map { hz ->
            val j = (count * ln(hz / Spectrum.LOW_HZ) / ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ)).toInt()
            db(sum[j] / frames) - want(columnHz(j + 0.5, count))
        }
    }

    @Test fun pinkAndWhiteNoiseReadThePowerInTheBand() {
        val rms = 10.0.pow(-14.0 / 20)
        val at = listOf(200.0, 500.0, 1_000.0, 3_000.0, 8_000.0)
        var worst = 0.0
        for (rate in rates) {
            val pink = pink(rate, rms)
            val random = java.util.Random(31)
            val white = FloatArray(1 shl 21) { (random.nextGaussian() * rms).toFloat() }
            for (average in listOf(SpectrumAverage.THIRD, SpectrumAverage.SIXTH, SpectrumAverage.TWELFTH)) {
                val k = 2.0.pow(average.octaves / 2) - 2.0.pow(-average.octaves / 2)
                // against a full-scale sine, whose mean square is a half. Pink: the same in every octave; white: in every hertz
                val wants = listOf<Pair<String, Pair<FloatArray, (Double) -> Double>>>(
                    "pink" to (pink to { _ -> db(2 * rms * rms * k / ln(HIGH / LOW)) }),
                    "white" to (white to { hz -> db(2 * rms * rms * hz * k / (rate / 2.0)) }),
                )
                for ((name, pair) in wants) for (count in listOf(400, 1024)) {
                    val off = noiseErrors(pair.first, rate, average, count, pair.second, at)
                    worst = maxOf(worst, off.maxOf { abs(it) })
                    assertTrue("$name $rate ${average.label} $count columns: $off", off.all { abs(it) <= 1.0 })
                }
            }
        }
        println("SPECTRUM noise: worst %.2f dB from the band's true power".format(worst))
    }

    @Test fun oneAnalysisTakesLittleTime() {
        val random = java.util.Random(2)
        val l = FloatArray(n) { (random.nextGaussian() * 0.1).toFloat() }
        val out = FloatArray(1024)
        for (average in listOf(SpectrumAverage.THIRD, SpectrumAverage.TWELFTH, SpectrumAverage.OFF)) {
            val s = Spectrum()
            val built = System.nanoTime()
            s.analyse(l, l, 48_000)
            s.columns(out, average = average)
            val first = System.nanoTime() - built
            repeat(100) { s.analyse(l, l, 48_000); s.columns(out, average = average) }
            val from = System.nanoTime()
            repeat(200) { s.analyse(l, l, 48_000); s.columns(out, average = average) }
            println("SPECTRUM %-11s 1024 columns: %.2f ms an analysis (the first, with its weights, %.0f ms)".format(average.label, (System.nanoTime() - from) / 200e6, first / 1e6))
        }
    }

    @Test fun thereAreNoStepsBetweenColumnsAtTheNewLevels() {
        val random = java.util.Random(9)
        val t = tone(62.0, 48_000, 0.3); val u = tone(1_000.0, 48_000, 0.3)
        val l = FloatArray(n) { t[it] + u[it] + (random.nextGaussian() * 0.01).toFloat() }
        val s = Spectrum()
        s.analyse(l, l, 48_000)
        for (average in SpectrumAverage.entries.filter { it != SpectrumAverage.OFF }) for ((from, to) in listOf(30.0 to 130.0, 800.0 to 1_250.0)) {
            fun worst(count: Int): Double {
                val out = FloatArray(count)
                s.columns(out, from, to, average)
                return (1 until count).maxOf { abs(10.0.pow(out[it] / 10.0) - 10.0.pow(out[it - 1] / 10.0)) }
            }
            val coarse = worst(4_000); val fine = worst(16_000)
            assertTrue("$average from $from: $coarse, then $fine", fine < coarse * 0.35)
        }
    }

    @Test fun theTapReadsTheSoundAtItsFullLevelInSixteenBitsAndFloatMonoAndStereo() {
        for (float in listOf(false, true)) for (channels in listOf(1, 2)) {
            val tap = SoundTap { 0L }
            tap.format(48_000, channels, float)
            val b = ByteBuffer.allocate(n * channels * if (float) 4 else 2).order(ByteOrder.LITTLE_ENDIAN)
            val t = tone(1_000.0, 48_000)
            for (i in 0 until n) repeat(channels) { if (float) b.putFloat(t[i]) else b.putShort((t[i] * 32767).roundToInt().toShort()) }
            b.flip()
            tap.offer(b, 0)
            tap.position(n * 1_000_000L / 48_000)
            val a = SpectrumAnalyser(columns)
            a.step(tap, 0, true, SpectrumSpeed.MEDIUM, SpectrumAverage.TWELFTH)
            assertEquals("float $float, $channels channels", 0f, a.levels.filter { !it.isNaN() }.max(), 0.1f)
        }
    }

    private companion object { const val LOW = 10.0; const val HIGH = 22_000.0 }
}
