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

/** The graph's dB numbers are true: each point is the power in the third octave round it, a full-scale sine being 0 dB. */
class SpectrumLevelTest {
    private val n = Spectrum.SIZE
    private val columns = 500
    private val rates = listOf(44_100, 48_000)
    private fun columnHz(j: Double, count: Int = columns) = Spectrum.LOW_HZ * (Spectrum.HIGH_HZ / Spectrum.LOW_HZ).pow(j / count)
    private fun columnOf(hz: Double) = (columns * ln(hz / Spectrum.LOW_HZ) / ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ)).toInt()
    private fun tone(hz: Double, rate: Int, amp: Double = 1.0, phase: Double = 0.3) = FloatArray(n) { (amp * sin(2 * PI * hz * it / rate + phase)).toFloat() }
    private fun drawn(s: Spectrum, average: SpectrumAverage, count: Int = columns) = FloatArray(count).also { s.columns(it, average = average) }
    private fun db(p: Double) = 10 * log10(p)

    @Test fun aSineReadsItsTrueLevelAtEveryAveragingStepAndNeverAboveIt() {
        var low = 0.0; var high = 0.0
        val bad = ArrayList<String>()
        for (rate in rates) {
            val binHz = rate.toDouble() / n
            val s = Spectrum()
            for (nominal in listOf(31.0, 50.0, 63.0, 100.0, 440.0, 1_000.0, 5_000.0, 10_000.0, 16_000.0)) {
                val k = (nominal / binHz).roundToInt()
                for (hz in listOf(nominal, k * binHz, (k + 0.25) * binHz, (k + 0.5) * binHz)) for (amp in listOf(1.0, 0.1)) {
                    val t = tone(hz, rate, amp)
                    s.analyse(t, t, rate)
                    for (average in SpectrumAverage.entries) {
                        val off = drawn(s, average).filter { !it.isNaN() }.max() - db(amp * amp)
                        low = minOf(low, off); high = maxOf(high, off)
                        if (abs(off) > 0.5) bad += "%.1f at %d, %s: %.2f".format(hz, rate, average.label, off)
                    }
                }
            }
        }
        println("SPECTRUM sine error %.2f to %+.2f dB".format(low, high))
        assertTrue("${bad.size}: ${bad.take(12)}", bad.isEmpty())
    }

    @Test fun twoTonesAnOctaveApartBothReadTrue() {
        for (rate in rates) for (f in listOf(31.0, 50.0, 63.0, 440.0, 5_000.0)) for (average in SpectrumAverage.entries) {
            val a = tone(f, rate, 0.4); val b = tone(f * 2, rate, 0.4, 1.1)
            val both = FloatArray(n) { a[it] + b[it] }
            val s = Spectrum()
            s.analyse(both, both, rate)
            val c = drawn(s, average)
            // where the two plateaus of a third octave meet nothing is added: each still reads its own level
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

    /** The long power mean of the drawn columns over pieces of [sound]. */
    private fun mean(sound: FloatArray, rate: Int, average: SpectrumAverage, frames: Int = 500): DoubleArray {
        val s = Spectrum()
        val l = FloatArray(n)
        val out = FloatArray(columns)
        val sum = DoubleArray(columns)
        repeat(frames) { f ->
            val from = (f * 7919L * 13 % (sound.size - n)).toInt()
            sound.copyInto(l, 0, from, from + n)
            s.analyse(l, l, rate)
            s.columns(out, average = average)
            for (j in out.indices) sum[j] += 10.0.pow(out[j] / 10.0)
        }
        return DoubleArray(columns) { db(sum[it] / frames) }
    }

    @Test fun pinkNoiseReadsItsThirdOctaveLevelAtEveryAveragingStep() {
        val rms = 10.0.pow(-14.0 / 20)
        for (rate in rates) {
            val sound = pink(rate, rms)
            // the level against a full-scale sine, whose mean square is a half
            val want = db(2 * rms * rms * ln(2.0.pow(1.0 / 3)) / ln(HIGH / LOW))
            val range = columnOf(50.0)..columnOf(16_000.0)
            val third = mean(sound, rate, SpectrumAverage.THIRD)
            for (average in SpectrumAverage.entries) {
                val c = mean(sound, rate, average)
                val levels = range.map { c[it] }
                val middle = levels.average()
                val off = range.maxOf { abs(c[it] - third[it]) }
                println("SPECTRUM pink %d %-11s want %.1f, reads %.1f to %.1f (mean %.1f), most from 1/3: %.1f".format(rate, average.label, want, levels.min(), levels.max(), middle, off))
                if (average != SpectrumAverage.OFF) {
                    assertTrue("$average at $rate is flat", levels.max() - levels.min() <= 3.0 && levels.all { abs(it - middle) <= 1.5 })
                    assertTrue("$average at $rate against 1/3", off <= 1.5)
                } else {
                    assertTrue("Off at $rate is flat", levels.all { abs(it - middle) <= 2.0 })
                    assertEquals("Off at $rate on average", want, middle, 2.5)
                }
                if (average == SpectrumAverage.THIRD) assertTrue("$average at $rate: ${levels.min()}..${levels.max()} for $want", levels.all { abs(it - want) <= 1.0 })
            }
        }
    }

    @Test fun theTenOctavesAddUpToTheWholeSound() {
        val random = java.util.Random(31)
        val white = FloatArray(n) { (random.nextGaussian() * 0.2).toFloat() }
        val music = FloatArray(n).also { ExampleSound().read(1_200_000_000, it, FloatArray(n)) }
        for (sound in listOf(white to 48_000, music to 44_100)) {
            val (l, rate) = sound
            val s = Spectrum()
            s.analyse(l, l, rate)
            var all = 0.0
            for (i in 0 until 10) {
                val centre = 31.25 * 2.0.pow(i)
                all += 10.0.pow(s.bandDb(centre / sqrt(2.0), centre * sqrt(2.0)) / 10)
            }
            // of the very frames analysed, weighted by the window as the transform sees them
            var square = 0.0; var weight = 0.0
            for (i in 0 until n) { val w = (0.5 - 0.5 * cos(2 * PI * i / n)).pow(2); square += w * l[i] * l[i]; weight += w }
            println("SPECTRUM octaves %.2f dB, RMS %.2f".format(db(all), db(2 * square / weight)))
            assertEquals(db(2 * square / weight), db(all), 1.0)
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
