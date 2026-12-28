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
import kotlin.math.sin
import kotlin.math.sqrt

class SpectrumTest {
    private val n = Spectrum.SIZE
    private val columns = 500

    private fun tone(hz: Double, rate: Int, amp: Double = 1.0, frames: Int = n) = FloatArray(frames) { (amp * sin(2 * PI * hz * it / rate + 0.3)).toFloat() }
    private fun columnOf(hz: Double) = (columns * ln(hz / Spectrum.LOW_HZ) / ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ)).toInt()
    private fun columnHz(j: Double) = Spectrum.LOW_HZ * (Spectrum.HIGH_HZ / Spectrum.LOW_HZ).pow(j / columns)

    private fun spectrum(l: FloatArray, r: FloatArray, rate: Int, tilt: Double = 0.0): FloatArray {
        val s = Spectrum(tilt)
        s.analyse(l, r, rate)
        return FloatArray(columns).also { s.columns(it) }
    }

    private fun top(c: FloatArray) = c.indices.filter { !c[it].isNaN() }.maxBy { c[it] }

    @Test fun fftMatchesThePlainTransform() {
        val size = 256
        val random = java.util.Random(1)
        val re = DoubleArray(size) { random.nextDouble() - 0.5 }
        val im = DoubleArray(size) { random.nextDouble() - 0.5 }
        val a = re.copyOf(); val b = im.copyOf()
        Fft(size).run(a, b)
        for (k in 0 until size) {
            var x = 0.0; var y = 0.0
            for (i in 0 until size) {
                val w = -2 * PI * ((k.toLong() * i) % size) / size
                x += re[i] * cos(w) - im[i] * sin(w)
                y += re[i] * sin(w) + im[i] * cos(w)
            }
            assertEquals(x, a[k], 1e-9)
            assertEquals(y, b[k], 1e-9)
        }
    }

    @Test fun aFullScaleSineReadsZeroAtItsFrequencyOnAndBetweenBins() {
        var worst = 0.0
        for (rate in listOf(44_100, 48_000, 96_000)) {
            val binHz = rate.toDouble() / n
            val at = listOf(20.0, 37.0, 50.0, 100.0, 315.0, 1000.0, 3150.0, 5000.0, 10_000.0, 15_000.0, 20_000.0) +
                listOf(0.0, 0.25, 0.5, 0.75).map { (170 + it) * binHz }
            for (hz in at) {
                val t = tone(hz, rate)
                val c = spectrum(t, t, rate)
                val peak = top(c)
                worst = maxOf(worst, abs(c[peak].toDouble()))
                assertEquals("level of $hz at $rate", 0f, c[peak], 0.1f)
                // at its frequency: within a column, or within half a bin where a bin is wider than the columns
                val off = abs(columnHz(peak + 0.5) - hz)
                assertTrue("$hz at $rate read at ${columnHz(peak + 0.5)}", off <= maxOf(binHz * 0.5, hz * 0.012))
            }
        }
        println("SPECTRUM worst sine level error ${"%.3f".format(worst)} dB")
    }

    @Test fun halfAmplitudeIsSixDbDown() {
        val t = tone(1000.0, 48_000, 0.5)
        assertEquals(-6.02f, spectrum(t, t, 48_000).filter { !it.isNaN() }.max(), 0.1f)
    }

    @Test fun twoTonesKeepTheirOwnLevels() {
        val a = tone(200.0, 48_000, 0.5); val b = tone(6000.0, 48_000, 0.1)
        val both = FloatArray(n) { a[it] + b[it] }
        val c = spectrum(both, both, 48_000)
        fun near(hz: Double) = (columnOf(hz) - 4..columnOf(hz) + 4).maxOf { c[it] }
        assertEquals(-6.02f, near(200.0), 0.15f)
        assertEquals(-20f, near(6000.0), 0.15f)
        assertTrue("between them it is far down", c[columnOf(1100.0)] < -60f)
    }

    @Test fun tiltIsFourAndAHalfDbAnOctaveAroundOneKilohertz() {
        for (rate in listOf(44_100, 48_000)) for ((hz, octaves) in listOf(62.5 to -4, 250.0 to -2, 1000.0 to 0, 4000.0 to 2, 16_000.0 to 4)) {
            val t = tone(hz, rate, 0.01)
            assertEquals("$hz", -40f + 4.5f * octaves, spectrum(t, t, rate, Spectrum.TILT).filter { !it.isNaN() }.max(), 0.15f)
        }
    }

    /** Pink noise falls 3.01 dB an octave a bin; tilted by 4.5 the bins rise 1.49 dB an octave. */
    @Test fun pinkNoiseIsASteadyLine() {
        val rate = 48_000
        val random = java.util.Random(7)
        val s = Spectrum()
        val bins = DoubleArray(n / 2 + 1)
        val cols = DoubleArray(columns)
        val frames = 200
        val l = FloatArray(n)
        // (Paul Kellet's pink filter over white noise)
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        fun pink(): Float {
            val w = random.nextGaussian() * 0.03
            b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759; b2 = 0.96900 * b2 + w * 0.1538520
            b3 = 0.86650 * b3 + w * 0.3104856; b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980
            val out = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
            b6 = w * 0.115926
            return (out * 0.11).toFloat()
        }
        val out = FloatArray(columns)
        repeat(frames) {
            for (i in 0 until n) l[i] = pink()
            s.analyse(l, l, rate)
            s.columns(out)
            for (k in bins.indices) bins[k] += 10.0.pow(s.binDb(k) / 10)
            for (j in out.indices) if (!out[j].isNaN()) cols[j] += 10.0.pow(out[j] / 10.0)
        }
        /** least squares slope, dB an octave, and how far the points are from that line */
        fun fit(points: List<Pair<Double, Double>>): Pair<Double, Double> {
            val mx = points.sumOf { it.first } / points.size; val my = points.sumOf { it.second } / points.size
            val slope = points.sumOf { (it.first - mx) * (it.second - my) } / points.sumOf { (it.first - mx).pow(2) }
            return slope to sqrt(points.sumOf { (it.second - my - slope * (it.first - mx)).pow(2) } / points.size)
        }
        // by third octaves, 50 Hz to 16 kHz
        val thirds = generateSequence(50.0) { it * 2.0.pow(1.0 / 3) }.takeWhile { it < 16_000 }.toList()
        val byBins = fit(thirds.dropLast(1).map { f ->
            val a = (f * n / rate).toInt(); val b = (f * 2.0.pow(1.0 / 3) * n / rate).toInt()
            ln(f * 2.0.pow(1.0 / 6)) / ln(2.0) to 10 * log10((a until maxOf(b, a + 1)).sumOf { bins[it] / frames } / maxOf(b - a, 1))
        })
        val byColumns = fit((columnOf(50.0) until columnOf(16_000.0)).map { ln(columnHz(it + 0.5)) / ln(2.0) to 10 * log10(cols[it] / frames) })
        println("SPECTRUM pink: bins %.2f dB/oct (off line %.2f), drawn columns %.2f dB/oct (off line %.2f)".format(byBins.first, byBins.second, byColumns.first, byColumns.second))
        assertEquals(1.49, byBins.first, 0.25)
        assertTrue(byBins.second < 0.8)
        // the drawn line takes the largest bin of each column, so it rises a little more where a column holds many
        assertTrue(byColumns.first in 1.3..2.6)
        assertTrue(byColumns.second < 1.5)
    }

    @Test fun nothingIsDrawnAboveHalfTheSampleRate() {
        val t = tone(1000.0, 16_000)
        val c = spectrum(t, t, 16_000)
        for (j in c.indices) assertEquals("${columnHz(j.toDouble())}", columnHz(j.toDouble()) >= 8000 - 1e-6, c[j].isNaN())
    }

    @Test fun silenceIsAnEmptyGraph() {
        val c = spectrum(FloatArray(n), FloatArray(n), 48_000, Spectrum.TILT)
        assertTrue(c.all { it.isNaN() || it < -200f })
        val a = SpectrumAnalyser(columns)
        assertTrue(!a.fall(c, 0, SpectrumSpeed.MEDIUM))
        assertTrue(a.levels.all { it.isNaN() || it == Spectrum.FLOOR_DB })
    }

    @Test fun theLeftAndRightPowerIsAveraged() {
        val t = tone(1000.0, 48_000)
        val none = FloatArray(n)
        for ((l, r) in listOf(t to none, none to t)) assertEquals(-3.01f, spectrum(l, r, 48_000).filter { !it.isNaN() }.max(), 0.1f)
        // out of phase loses nothing, as a sum of the channels would
        assertEquals(0f, spectrum(t, FloatArray(n) { -t[it] }, 48_000).filter { !it.isNaN() }.max(), 0.1f)
    }

    // ------------------------------------------------------------------------------------ falling back

    @Test fun theFallIsTheSameAtSixtyAndAHundredAndTwentyFrames() {
        for (speed in SpectrumSpeed.entries) {
            val after = listOf(60, 120).map { hz ->
                val a = SpectrumAnalyser(1)
                a.fall(floatArrayOf(0f), 5_000_000_000, speed)
                for (i in 1..hz / 2) a.fall(floatArrayOf(-300f), 5_000_000_000 + i * 1_000_000_000L / hz, speed)
                a.levels[0]
            }
            assertEquals(speed.label, -speed.dbPerSecond / 2, after[0], 0.01f)
            assertEquals(speed.label, after[0], after[1], 0.01f)
        }
        assertEquals(listOf(8f, 16f, 30f, 60f, 120f), SpectrumSpeed.entries.map { it.dbPerSecond })
        assertEquals(SpectrumSpeed.MEDIUM, SpectrumSpeed.of(2))
        assertEquals(SpectrumSpeed.MEDIUM, SpectrumSpeed.of(99))
    }

    @Test fun itRisesAtOnceAndEndsOnTheFloor() {
        val a = SpectrumAnalyser(1)
        assertTrue(a.fall(floatArrayOf(-60f), 0, SpectrumSpeed.VERY_SLOW))
        assertTrue(a.fall(floatArrayOf(-6f), 1_000_000, SpectrumSpeed.VERY_SLOW))
        assertEquals(-6f, a.levels[0], 0f)
        assertTrue(!a.fall(null, 20_000_000_000, SpectrumSpeed.VERY_SLOW))
        assertEquals(Spectrum.FLOOR_DB, a.levels[0], 0f)
    }

    // ------------------------------------------------------------------------------------ the sound heard

    /** 16-bit frames whose value is the frame's number (from [from]), left, and its negative, right. */
    private fun pcm(from: Int, frames: Int, channels: Int = 2, order: ByteOrder = ByteOrder.LITTLE_ENDIAN): ByteBuffer {
        val b = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in from until from + frames) { b.putShort(i.toShort()); if (channels == 2) b.putShort((-i).toShort()) }
        b.flip()
        return b.order(order)
    }

    private fun last(ring: SampleRing, endUs: Long, frames: Int = 4): Pair<List<Int>, List<Int>> {
        val l = FloatArray(frames); val r = FloatArray(frames)
        ring.read(endUs, l, r)
        return l.map { Math.round(it * 32768) } to r.map { Math.round(it * 32768) }
    }

    @Test fun theWindowEndsAtTheMomentAskedFor() {
        val ring = SampleRing()
        ring.format(1000, 2, false)
        // a frame a millisecond; the first at 5 s
        ring.write(pcm(0, 100), 5_000_000)
        ring.write(pcm(100, 100), 5_100_000)
        assertEquals(listOf(146, 147, 148, 149), last(ring, 5_150_000).first)
        assertEquals(listOf(-146, -147, -148, -149), last(ring, 5_150_000).second)
        assertEquals(5_200_000, ring.endUs())
        // before the first frame, and past the last one: silence
        assertEquals(listOf(0, 0, 0, 1), last(ring, 5_002_000).first)
        assertEquals(listOf(198, 199, 0, 0), last(ring, 5_202_000).first)
        assertEquals(0, ring.read(3_000_000, FloatArray(4), FloatArray(4)))
    }

    @Test fun itKeepsAFewSecondsAndATimeThatJumpsStartsItOver() {
        val ring = SampleRing()
        ring.format(1000, 2, false)
        for (i in 0 until 100) ring.write(pcm(i * 100, 100), i * 100_000L)
        assertEquals(listOf(9996, 9997, 9998, 9999), last(ring, 10_000_000).first)
        assertEquals(0, ring.read(10_000_000 - SampleRing.SECONDS * 1_000_000L, FloatArray(4), FloatArray(4)))
        // a little off (under 200 ms) follows on, by the frames, as the sink counts it
        ring.write(pcm(10_000, 100), 10_050_000)
        assertEquals(10_100_000, ring.endUs())
        ring.write(pcm(0, 100), 60_000_000)
        assertEquals(60_100_000, ring.endUs())
        assertEquals(0, ring.read(10_000_000, FloatArray(4), FloatArray(4)))
        ring.clear()
        assertEquals(Long.MIN_VALUE, ring.endUs())
    }

    @Test fun monoStereoFloatAndByteOrderAreRead() {
        val ring = SampleRing()
        ring.format(1000, 1, false)
        ring.write(pcm(0, 10, channels = 1, order = ByteOrder.BIG_ENDIAN), 0) // the data is little-endian whatever the buffer says
        assertEquals(listOf(6, 7, 8, 9), last(ring, 10_000).first)
        assertEquals(listOf(6, 7, 8, 9), last(ring, 10_000).second)

        ring.format(2000, 2, true)
        val f = ByteBuffer.allocate(8 * 8).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 8) { f.putFloat(i / 10f); f.putFloat(-i / 10f) }
        f.flip()
        f.position(8) // only what is left of the buffer
        ring.write(f, 1_000_000)
        val l = FloatArray(3); val r = FloatArray(3)
        assertEquals(2000, ring.read(1_003_500, l, r))
        assertEquals(0.7f, l[2], 1e-6f); assertEquals(-0.7f, r[2], 1e-6f); assertEquals(0.5f, l[0], 1e-6f)
        assertEquals(8, f.position())
        // not PCM: nothing is kept
        ring.format(48_000, 0, false)
        ring.write(pcm(0, 10), 0)
        assertEquals(0, ring.read(100, l, r))
    }

    @Test fun aBufferHandedAgainIsKeptOnceAndItsPositionNeverMoves() {
        var now = 0L
        val tap = SoundTap { now }
        tap.format(1000, 2, false)
        val b = pcm(0, 50)
        tap.offer(b, 0); tap.taken(false)
        assertEquals(0, b.position())
        b.position(80) // the sink took a part
        tap.offer(b, 0); tap.taken(false)
        tap.offer(b, 0); tap.taken(true)
        assertEquals(80, b.position())
        assertEquals(50_000, tap.ring.endUs())
        // the same buffer again, with new sound, is new
        b.position(0)
        tap.offer(b, 50_000); tap.taken(true)
        assertEquals(100_000, tap.ring.endUs())
        tap.position(70_000)
        tap.flush()
        assertEquals(Long.MIN_VALUE, tap.ring.endUs())
        assertEquals(Long.MIN_VALUE, tap.heardUs())
        // after the flush the same buffer and time are kept again
        tap.offer(b, 50_000)
        assertEquals(100_000, tap.ring.endUs())
    }

    @Test fun theMomentHeardIsCarriedOnByTheClockWhilePlaying() {
        var now = 0L
        val tap = SoundTap { now }
        assertEquals(Long.MIN_VALUE, tap.heardUs())
        tap.position(1_000_000)
        now += 30_000_000
        assertEquals(1_000_000, tap.heardUs()) // not playing: it stands
        tap.playing(true)
        now += 30_000_000
        assertEquals(1_030_000, tap.heardUs())
        now += 5_000_000_000 // no position for long: the clock isn't trusted further
        assertEquals(1_200_000, tap.heardUs())
        tap.position(2_000_000)
        now += 10_000_000
        tap.playing(false)
        now += 40_000_000
        assertEquals(2_010_000, tap.heardUs())
    }

    @Test fun theAnalyserShowsWhatIsHeardAndNothingWhenTheSoundHasRunOut() {
        var now = 0L
        val tap = SoundTap { now }
        tap.format(48_000, 1, false)
        val b = ByteBuffer.allocate(48_000 * 2).order(ByteOrder.LITTLE_ENDIAN)
        // the first half second at 250 Hz, the next at 4 kHz
        for (i in 0 until 48_000) b.putShort((16_000 * sin(2 * PI * (if (i < 24_000) 250 else 4000) * i / 48_000)).toInt().toShort())
        b.flip()
        tap.offer(b, 0)
        val a = SpectrumAnalyser(columns)
        tap.position(400_000)
        assertTrue(a.step(tap, 0, true, SpectrumSpeed.MEDIUM))
        assertEquals(columnOf(250.0).toFloat(), top(a.levels).toFloat(), 4f)
        tap.position(900_000)
        a.step(tap, 2_000_000_000, true, SpectrumSpeed.MEDIUM)
        a.step(tap, 4_000_000_000, true, SpectrumSpeed.MEDIUM)
        assertEquals(columnOf(4000.0).toFloat(), top(a.levels).toFloat(), 2f)
        assertTrue(a.levels[columnOf(250.0)] < -60f)
        // paused: it only falls
        assertTrue(!a.step(tap, 20_000_000_000, false, SpectrumSpeed.MEDIUM))
        // long past what was written
        tap.position(3_000_000)
        assertTrue(!a.step(tap, 21_000_000_000, true, SpectrumSpeed.MEDIUM))
    }

    // ---- averaging over a fraction of an octave

    private fun pinkFrames(tilt: Double, average: SpectrumAverage, frames: Int = 120): DoubleArray {
        val random = java.util.Random(11)
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        val l = FloatArray(n)
        val s = Spectrum(tilt)
        val out = FloatArray(columns)
        val sum = DoubleArray(columns)
        repeat(frames) {
            for (i in 0 until n) {
                val w = random.nextGaussian() * 0.03
                b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759; b2 = 0.96900 * b2 + w * 0.1538520
                b3 = 0.86650 * b3 + w * 0.3104856; b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980
                l[i] = ((b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362) * 0.11).toFloat()
                b6 = w * 0.115926
            }
            s.analyse(l, l, 48_000)
            s.columns(out, average = average)
            for (j in out.indices) sum[j] += 10.0.pow(out[j] / 10.0)
        }
        return DoubleArray(columns) { sum[it] / frames }
    }

    @Test fun averagedPinkNoiseIsFlatAtThreeDbAnOctaveAndKeepsItsLevel() {
        for (average in listOf(SpectrumAverage.THIRD, SpectrumAverage.TWELFTH)) {
            val c = pinkFrames(3.0, average)
            val db = (columnOf(200.0) until columnOf(10_000.0)).map { 10 * log10(c[it]) }
            val mean = db.average()
            assertTrue("$average is flat", db.all { abs(it - mean) < 1.2 })
            val octave = db.size / 6
            assertEquals("$average has no slope", db.take(octave).average(), db.takeLast(octave).average(), 0.5)
        }
    }

    @Test fun averagingKeepsTheTotalWithinHalfADb() {
        val random = java.util.Random(3)
        val l = FloatArray(n) { (random.nextGaussian() * 0.1).toFloat() }
        val s = Spectrum(0.0)
        s.analyse(l, l, 48_000)
        val from = 200.0; val to = 10_000.0
        val binHz = 48_000.0 / n
        val bins = (from / binHz).toInt()..(to / binHz).toInt()
        val want = bins.sumOf { 10.0.pow(s.binDb(it) / 10) } / bins.count()
        val out = FloatArray(4000)
        for (average in SpectrumAverage.entries.filter { it != SpectrumAverage.OFF }) {
            s.columns(out, from, to, average)
            // columns are spaced by ratio, bins by hertz: weigh each column by its frequency
            val f = DoubleArray(out.size) { from * (to / from).pow((it + 0.5) / out.size) }
            val got = out.indices.sumOf { 10.0.pow(out[it] / 10.0) * f[it] } / f.sum()
            assertEquals("$average", 10 * log10(want), 10 * log10(got), 0.5)
        }
    }

    @Test fun moreAveragingIsSmoother() {
        val random = java.util.Random(5)
        val l = FloatArray(n) { (random.nextGaussian() * 0.1).toFloat() }
        val s = Spectrum(0.0)
        s.analyse(l, l, 48_000)
        val out = FloatArray(columns)
        val rough = SpectrumAverage.entries.map { a ->
            s.columns(out, average = a)
            (columnOf(1000.0) until columnOf(15_000.0)).sumOf { abs(out[it + 1] - out[it]).toDouble() }
        }
        // in the order of the slider: smoother on the left, more detail on the right
        assertEquals(rough.sorted(), rough)
        assertEquals(listOf("1/3 octave", "1/6 octave", "1/12 octave", "1/24 octave", "1/48 octave", "Off"), SpectrumAverage.entries.map { it.label })
        assertEquals(SpectrumAverage.TWELFTH, SpectrumAverage.of(99))
    }

    @Test fun thereAreNoStepsBetweenColumns() {
        val random = java.util.Random(9)
        val t = tone(1000.0, 48_000, 0.3)
        val l = FloatArray(n) { t[it] + (random.nextGaussian() * 0.01).toFloat() }
        val s = Spectrum(0.0)
        s.analyse(l, l, 48_000)
        // a step (an edge that takes a whole bin or none of it) stays as high however fine the columns; a slope halves
        fun worst(average: SpectrumAverage, count: Int): Double {
            val out = FloatArray(count)
            s.columns(out, 1000.0 * 0.8, 1000.0 * 1.25, average)
            return (1 until count).maxOf { abs(10.0.pow(out[it] / 10.0) - 10.0.pow(out[it - 1] / 10.0)) }
        }
        for (average in SpectrumAverage.entries.filter { it != SpectrumAverage.OFF }) {
            val coarse = worst(average, 4_000); val fine = worst(average, 16_000)
            assertTrue("$average: $coarse, then $fine", fine < coarse * 0.35)
        }
    }

    @Test fun whereTheSpanIsNarrowerThanABinTheLineStaysAsItWas() {
        val random = java.util.Random(13)
        val l = FloatArray(n) { (random.nextGaussian() * 0.1).toFloat() }
        val s = Spectrum()
        s.analyse(l, l, 48_000)
        val off = FloatArray(columns).also { s.columns(it) }
        val fine = FloatArray(columns).also { s.columns(it, average = SpectrumAverage.FORTY_EIGHTH) }
        for (j in 0 until columnOf(300.0)) assertEquals(off[j], fine[j], 0f)
        val low = FloatArray(columns).also { s.columns(it, average = SpectrumAverage.THIRD) }
        for (j in 0 until columnOf(20.0)) assertEquals(off[j], low[j], 0f)
        // and above half the sample rate there is still nothing
        s.analyse(l, l, 44_100)
        s.columns(fine, average = SpectrumAverage.THIRD)
        assertTrue(fine[columnOf(25_000.0)].isNaN())
    }
}
