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
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class SpectrumTest {
    private val n = Spectrum.SIZE
    private val columns = 500
    /** half a column, in semitones */
    private fun halfColumn(count: Int) = 6 * ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ) / ln(2.0) / count

    private fun tone(hz: Double, rate: Int, amp: Double = 1.0, frames: Int = n) = FloatArray(frames) { (amp * sin(2 * PI * hz * it / rate + 0.3)).toFloat() }
    private fun columnOf(hz: Double) = (columns * ln(hz / Spectrum.LOW_HZ) / ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ)).toInt()
    private fun columnHz(j: Double) = Spectrum.LOW_HZ * (Spectrum.HIGH_HZ / Spectrum.LOW_HZ).pow(j / columns)

    private fun spectrum(l: FloatArray, r: FloatArray, rate: Int): FloatArray {
        val s = Spectrum()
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
        for (rate in listOf(22_050, 44_100, 48_000, 96_000, 192_000)) {
            val size = Spectrum.sizeFor(rate)
            val binHz = rate.toDouble() / size
            val at = listOf(37.0, 50.0, 100.0, 315.0, 1000.0, 3150.0, 5000.0, 10_000.0) +
                listOf(0.0, 0.25, 0.5, 0.75).map { (170 + it) * binHz }
            for (hz in at) {
                val t = tone(hz, rate, frames = size)
                val c = spectrum(t, t, rate)
                val peak = top(c)
                worst = maxOf(worst, abs(c[peak].toDouble()))
                assertEquals("level of $hz at $rate", 0f, c[peak], 0.1f)
                val off = abs(12 * ln(columnHz(peak + 0.5) / hz) / ln(2.0))
                assertTrue("$hz at $rate: $off semitones off", off <= halfColumn(columns) + 0.05)
            }
        }
        println("SPECTRUM worst full-scale sine level error ${"%.3f".format(worst)} dB")
    }

    @Test fun theLongestWindowFollowsTheSampleRate() {
        assertEquals(listOf(8192, 8192, 16384, 16384, 32768, 32768, 65536),
            listOf(22_050, 24_000, 44_100, 48_000, 88_200, 96_000, 192_000).map(Spectrum::sizeFor))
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
        assertEquals(-6.02f, near(200.0), 0.1f)
        assertEquals(-20f, near(6000.0), 0.1f)
        assertTrue("between them it is far down", c[columnOf(1100.0)] < -60f)
    }

    @Test fun nothingIsTiltedSoASineReadsItsOwnLevelAtAnyPitch() {
        for (rate in listOf(44_100, 48_000)) for (hz in listOf(62.5, 250.0, 1000.0, 4000.0, 16_000.0)) {
            val t = tone(hz, rate, 0.01)
            assertEquals("$hz", -40f, spectrum(t, t, rate).filter { !it.isNaN() }.max(), 0.1f)
        }
    }

    @Test fun nothingIsDrawnAboveHalfTheSampleRate() {
        val t = tone(1000.0, 16_000)
        val c = spectrum(t, t, 16_000)
        for (j in c.indices) assertEquals("${columnHz(j.toDouble())}", columnHz(j.toDouble()) >= 8000 - 1e-6, c[j].isNaN())
    }

    @Test fun silenceIsAnEmptyGraph() {
        val c = spectrum(FloatArray(n), FloatArray(n), 48_000)
        assertTrue(c.all { it.isNaN() || it < -200f })
        val a = SpectrumAnalyser(columns)
        assertTrue(!a.fall(c, 0, SpectrumSpeed.MEDIUM))
        assertTrue(a.levels.all { it.isNaN() || it == Spectrum.FLOOR_DB })
    }

    @Test fun theLeftAndRightPowerIsAveraged() {
        val t = tone(1000.0, 48_000)
        val none = FloatArray(n)
        val both = spectrum(t, t, 48_000)
        val peak = top(both)
        for ((l, r) in listOf(t to none, none to t)) assertEquals(both[peak] - 3.0103f, spectrum(l, r, 48_000)[peak], 0.001f)
        // out of phase loses nothing, as a sum of the channels would
        assertEquals(both[peak], spectrum(t, FloatArray(n) { -t[it] }, 48_000)[peak], 0.001f)
    }

    // ------------------------------------------------------------------------------------ the shape of a note

    @Test fun aNoteIsARoundBellWithNoFlatTop() {
        val count = 1024
        val s = Spectrum()
        val t = tone(650.0, 48_000)
        s.analyse(t, t, 48_000)
        val c = FloatArray(count).also { s.columns(it, average = SpectrumAverage.THIRD) }
        val peak = top(c)
        val high = c[peak]
        for (side in listOf(-1, 1)) {
            var j = peak
            while (c[j] > high - 20) {
                assertTrue("column ${j + side} rises again", c[j + side] <= c[j] + 1e-4f)
                j += side
            }
        }
        // a bell exp(-pi u^2), u the distance from the tone in the band's own widths, the band a third octave round the point read
        val k = 2.0.pow(1.0 / 6) - 2.0.pow(-1.0 / 6)
        val columnOctaves = ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ) / ln(2.0) / count
        /** how far apart, in Hz and in octaves, the two places [down] dB under the top are */
        fun sides(down: Double): Pair<Double, Double> {
            val u = sqrt(down * ln(10.0) / 10 / PI)
            val low = 650 / (1 + u * k); val up = 650 / (1 - u * k)
            return up - low to ln(up / low) / ln(2.0)
        }
        val atTop = c.count { it >= high - 0.02f }
        assertTrue("$atTop columns at the top", atTop <= (sides(0.02).second / columnOctaves).toInt() + 1)
        assertTrue(atTop <= 3)
        // 3 dB down, measured between the columns
        fun cross(side: Int): Double {
            var j = peak
            while (c[j + side] > high - 3.0103f) j += side
            val part = (c[j] - (high - 3.0103f)) / (c[j] - c[j + side])
            return Spectrum.LOW_HZ * (Spectrum.HIGH_HZ / Spectrum.LOW_HZ).pow((j + 0.5 + side * part) / count)
        }
        val width = cross(1) - cross(-1)
        println("SPECTRUM 650 Hz at 1/3: ${"%.1f".format(width)} Hz wide 3 dB down (bell ${"%.1f".format(sides(3.0103).first)}), $atTop columns within 0.02 dB of the top")
        assertEquals(sides(3.0103).first, width, sides(3.0103).first * 0.1)
    }

    @Test fun twoNotesATonesStepApartAreTwoPeaks() {
        val a = tone(440.0, 48_000, 0.1); val b = tone(493.9, 48_000, 0.05)
        val both = FloatArray(n) { a[it] + b[it] }
        for (count in listOf(400, 1024)) {
            val s = Spectrum()
            s.analyse(both, both, 48_000)
            val c = FloatArray(count).also { s.columns(it, average = SpectrumAverage.TWELFTH) }
            fun at(hz: Double) = (count * ln(hz / Spectrum.LOW_HZ) / ln(Spectrum.HIGH_HZ / Spectrum.LOW_HZ)).toInt()
            fun near(hz: Double) = (at(hz) - 2..at(hz) + 2).maxOf { c[it] }
            assertEquals(-20f, near(440.0), 0.3f)
            assertEquals(-26.02f, near(493.9), 0.3f)
            val dip = (at(440.0)..at(493.9)).minOf { c[it] }
            assertTrue("dip $dip", dip <= near(493.9) - 4)
        }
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

    // ---- how wide a band each point covers

    @Test fun moreAveragingIsSmoother() {
        val random = java.util.Random(5)
        val l = FloatArray(n) { (random.nextGaussian() * 0.1).toFloat() }
        val s = Spectrum()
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
        val s = Spectrum()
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

    @Test fun whereTheBandIsNarrowerThanTheWindowCanTellTheLineStaysAsItWas() {
        val random = java.util.Random(13)
        val l = FloatArray(n) { (random.nextGaussian() * 0.1).toFloat() }
        val s = Spectrum()
        s.analyse(l, l, 48_000)
        val off = FloatArray(columns).also { s.columns(it) }
        val fine = FloatArray(columns).also { s.columns(it, average = SpectrumAverage.FORTY_EIGHTH) }
        for (j in 0 until columnOf(300.0)) assertEquals(off[j], fine[j], 0f)
        // and above half the sample rate there is still nothing
        s.analyse(l, l, 44_100)
        s.columns(fine, average = SpectrumAverage.THIRD)
        assertTrue(fine[columnOf(25_000.0)].isNaN())
    }
}
