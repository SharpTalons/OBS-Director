package dev.sharptalons.obsdirector.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin

/*
 * The full player's live spectrum, without Android: the last few seconds of the sound being played ([SampleRing]), which moment of
 * them is being heard ([SoundTap]), its spectrum ([Spectrum]) and how the drawn columns fall back ([SpectrumAnalyser]).
 */

/**
 * How fast the spectrum falls back (it always rises at once), in dB a second. These five figures are our own choice: there is
 * no published standard for them.
 */
enum class SpectrumSpeed(val label: String, val dbPerSecond: Float) {
    VERY_SLOW("Very slow", 8f), SLOW("Slow", 16f), MEDIUM("Medium", 30f), FAST("Fast", 60f), VERY_FAST("Very fast", 120f);

    companion object {
        /** The speed saved as [index]; anything else is [MEDIUM]. */
        fun of(index: Int) = entries.getOrElse(index) { MEDIUM }
    }
}

/**
 * How wide a band each point of the spectrum covers, as a part of an octave, in the order of the slider: the widest gives the
 * smoothest line, [OFF] the most detail. A clear tone reads its own level at every step ([Spectrum]).
 */
enum class SpectrumAverage(val label: String, val octaves: Double) {
    THIRD("1/3 octave", 1.0 / 3), SIXTH("1/6 octave", 1.0 / 6), TWELFTH("1/12 octave", 1.0 / 12),
    TWENTY_FOURTH("1/24 octave", 1.0 / 24), FORTY_EIGHTH("1/48 octave", 1.0 / 48), OFF("Off", 0.0);

    companion object {
        /** The averaging saved as [index]; anything else is [TWELFTH]. */
        fun of(index: Int) = entries.getOrElse(index) { TWELFTH }
    }
}

/**
 * The last [SECONDS] of PCM sound, left and right, with the time of every frame: one run of sound whose times follow on from
 * each other, as the audio sink counts them (the first buffer's time, then by the frames). A time that jumps starts it over.
 * Written by the player's thread and read by the analysis; nothing is allocated per buffer.
 */
class SampleRing {
    private var left = FloatArray(0)
    private var right = FloatArray(0)
    var rate = 0
        private set
    private var channels = 0
    private var float = false
    /** frames written since the run started */
    private var written = 0L
    private var anchorFrame = 0L
    private var anchorUs = 0L

    /** The sound written from now on: 16-bit or float PCM. A new rate starts it over. No rate or channels: nothing is kept. */
    @Synchronized
    fun format(sampleRate: Int, channelCount: Int, isFloat: Boolean) {
        channels = channelCount.coerceAtLeast(0)
        float = isFloat
        val r = if (channels > 0) sampleRate.coerceIn(0, MAX_RATE) else 0
        if (r == rate) return
        rate = r
        if (left.size < r * SECONDS) { left = FloatArray(r * SECONDS); right = FloatArray(r * SECONDS) }
        written = 0
    }

    @Synchronized
    fun clear() { written = 0 }

    /**
     * Keeps the sound of [buffer] from its position to its limit, the first frame at [timeUs]. The buffer is only read, by
     * absolute index: its position never moves. PCM is little-endian whatever the buffer's order says.
     * [resync]: the sink takes its time from this buffer anew.
     */
    @Synchronized
    fun write(buffer: ByteBuffer, timeUs: Long, resync: Boolean = false) {
        if (rate <= 0) return
        val bytes = if (float) 4 else 2
        val frame = bytes * channels
        val from = buffer.position()
        val frames = (buffer.limit() - from) / frame
        if (written > 0) {
            val off = timeUs - timeOf(written)
            if (off > JUMP_US || off < -JUMP_US) written = 0
        }
        if (written == 0L || resync) { anchorFrame = written; anchorUs = timeUs }
        val size = rate * SECONDS
        val swap = buffer.order() == ByteOrder.BIG_ENDIAN
        val second = if (channels > 1) bytes else 0
        var at = from
        var i = (written % size).toInt()
        for (n in 0 until frames) {
            left[i] = sample(buffer, at, swap)
            right[i] = sample(buffer, at + second, swap)
            at += frame
            if (++i == size) i = 0
        }
        written += frames
    }

    private fun sample(b: ByteBuffer, at: Int, swap: Boolean): Float {
        if (!float) {
            val s = b.getShort(at)
            return (if (swap) java.lang.Short.reverseBytes(s) else s) / 32768f
        }
        val v = b.getInt(at)
        val f = java.lang.Float.intBitsToFloat(if (swap) Integer.reverseBytes(v) else v)
        return if (f.isFinite()) f else 0f
    }

    private fun timeOf(frame: Long) = anchorUs + (frame - anchorFrame) * 1_000_000 / rate

    /** The time just after the last frame kept; [Long.MIN_VALUE] when empty. */
    @Synchronized
    fun endUs(): Long = if (written == 0L || rate <= 0) Long.MIN_VALUE else timeOf(written)

    /**
     * Fills [l] and [r] with the frames that end at [endUs] (the last one is the last before that time). What isn't kept (before
     * the sound started, or after what has been written) is silence. Returns the sample rate, or 0 when there is nothing.
     */
    @Synchronized
    fun read(endUs: Long, l: FloatArray, r: FloatArray): Int {
        if (written == 0L || rate <= 0) return 0
        val end = anchorFrame + Math.floorDiv((endUs - anchorUs) * rate + 500_000, 1_000_000L)
        val size = rate * SECONDS
        val oldest = maxOf(0L, written - size)
        val n = l.size
        var any = false
        for (k in 0 until n) {
            val f = end - n + k
            if (f < oldest || f >= written) { l[k] = 0f; r[k] = 0f } else {
                val i = (f % size).toInt()
                l[k] = left[i]; r[k] = right[i]; any = true
            }
        }
        return if (any) rate else 0
    }

    companion object {
        const val SECONDS = 4
        private const val MAX_RATE = 192_000
        /** the sink takes its time anew when a buffer is this far from where the frames put it */
        private const val JUMP_US = 200_000L
    }
}

/**
 * What the audio sink is given and where it says it is, so the analysis reads the sound that is being heard. Each buffer is kept
 * once, however often the sink has to be handed it again.
 */
class SoundTap(private val clock: () -> Long = System::nanoTime) {
    val ring = SampleRing()
    private var pending: ByteBuffer? = null
    private var pendingUs = 0L
    private var resync = false
    private var positionUs = Long.MIN_VALUE
    private var readAt = 0L
    private var running = false

    fun format(sampleRate: Int, channelCount: Int, isFloat: Boolean) = ring.format(sampleRate, channelCount, isFloat)

    /** Before the sink takes [buffer]: kept now, unless it is the one it didn't take all of. */
    fun offer(buffer: ByteBuffer, timeUs: Long) {
        synchronized(this) {
            if (buffer === pending && timeUs == pendingUs) return
            pending = buffer; pendingUs = timeUs
        }
        ring.write(buffer, timeUs, resync)
        resync = false
    }

    /** The sink's answer for the last buffer offered: taken whole, or to be handed to it again. */
    @Synchronized
    fun taken(whole: Boolean) { if (whole) pending = null }

    /** The sink was emptied (a seek, a stop): nothing kept is going to be heard. */
    fun flush() {
        synchronized(this) { pending = null; resync = false; positionUs = Long.MIN_VALUE }
        ring.clear()
    }

    /** The sink will take its time from the next buffer; a jump in time starts the ring over ([SampleRing.write]). */
    fun discontinuity() { resync = true }

    /** The sink's current position: the moment being heard, as far as it knows. */
    @Synchronized
    fun position(us: Long) { positionUs = us; readAt = clock() }

    @Synchronized
    fun playing(on: Boolean) {
        // carried up to now before the clock stops
        if (!on && running && positionUs != Long.MIN_VALUE) positionUs = carried()
        running = on; readAt = clock()
    }

    private fun carried(): Long = positionUs + ((clock() - readAt) / 1000).coerceIn(0, MAX_CARRY_US)

    /** The moment being heard now: the last position read, carried on by the clock while playing; [Long.MIN_VALUE] when unknown. */
    @Synchronized
    fun heardUs(): Long = when {
        positionUs == Long.MIN_VALUE -> Long.MIN_VALUE
        running -> carried()
        else -> positionUs
    }

    private companion object {
        /** positions are read every few milliseconds; after this long without one, the clock alone isn't trusted */
        const val MAX_CARRY_US = 200_000L
    }
}

/**
 * The spectrum of the moment heard, from three Hann-windowed transforms that all end there: a long one for the low notes, a
 * middle one, and a short one for the top, where detail in time matters more. Stereo is the average of the two sides' power and
 * nothing is tilted.
 *
 * The level at a frequency is the power round it, weighted by a bell as wide as [SpectrumAverage] says (never under
 * [LEAST_BINS] bins, about what the window can tell apart). It is scaled by what a single tone gives, so a full-scale sine is
 * 0 dB at every width and noise reads the power in the band. Where two transforms meet, their powers are mixed by their shares.
 * Which bins count, and how much, is worked out once for a rate, a width and a column count, and kept.
 */
class Spectrum {
    /** one transform size: its window, its tables and the power of each bin */
    private class Transform(val size: Int) {
        private val window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / size) }
        private val re = DoubleArray(size)
        private val im = DoubleArray(size)
        private val fft = Fft(size)
        val power = DoubleArray(size / 2 + 1)

        /** The last [size] frames of [left] and [right]; what they don't reach back to is silence. */
        fun run(left: FloatArray, right: FloatArray) {
            val from = left.size - size
            // left as the real part and right as the imaginary one: one transform gives both channels' power
            for (i in 0 until size) {
                val j = from + i
                re[i] = if (j < 0) 0.0 else left[j] * window[i]
                im[i] = if (j < 0) 0.0 else right[j] * window[i]
            }
            fft.run(re, im)
            // the window's sum is size/2, and a sine's peak holds half its amplitude times that
            val scale = 4.0 / (size.toDouble() * size)
            for (k in power.indices) {
                val m = (size - k) % size
                power[k] = (re[k] * re[k] + im[k] * im[k] + re[m] * re[m] + im[m] * im[m]) * scale
            }
        }
    }

    /**
     * The bins behind every column of one graph. A column is the highest of a few points inside it (from [first] of it to [first]
     * of the next; none above half the rate). For each transform, point p reads `weight[at[p] until at[p + 1]]` times the power of
     * the bins from `start[p]` on; a transform with no share in a point has no weights there.
     */
    private class Weights(val rate: Int, val average: SpectrumAverage, val count: Int, val fromHz: Double, val toHz: Double) {
        class Bins(val start: IntArray, val at: IntArray, val weight: FloatArray)

        val first = IntArray(count + 1)
        val bins: Array<Bins>

        init {
            val longest = sizeFor(rate)
            val octaves = log2(toHz / fromHz) / count
            val nyquist = rate / 2.0
            val points = ArrayList<Double>()
            for (j in 0 until count) {
                first[j] = points.size
                if (fromHz * 2.0.pow(j * octaves) >= nyquist) continue
                val centre = fromHz * 2.0.pow((j + 0.5) * octaves)
                var finest = 0
                while (share(centre, finest) <= 0) finest++
                // the narrowest bell read here: points an eighth of it apart can't miss a narrow peak between them
                val width = maxOf(average.octaves, log2(1 + LEAST_BINS * rate / (longest shr finest) / centre))
                val n = maxOf(1, ceil(octaves / (width / 8)).toInt())
                for (q in 0 until n) points.add(minOf(fromHz * 2.0.pow((j + (q + 0.5) / n) * octaves), nyquist))
            }
            first[count] = points.size
            val half = 2.0.pow(average.octaves / 2)
            val spread = half - 1 / half
            bins = Array(TRANSFORMS) { i ->
                val size = longest shr i
                val start = IntArray(points.size)
                val at = IntArray(points.size + 1)
                val middle = DoubleArray(points.size)
                val width = DoubleArray(points.size)
                for (p in points.indices) {
                    var length = 0
                    if (share(points[p], i) > 0) {
                        val b = points[p] * size / rate
                        val w = maxOf(b * spread, LEAST_BINS)
                        middle[p] = b; width[p] = w
                        start[p] = maxOf(0, ceil(b - 2 * w).toInt())
                        length = maxOf(0, minOf(size / 2, floor(b + 2 * w).toInt()) - start[p] + 1)
                    }
                    at[p + 1] = at[p] + length
                }
                val weight = FloatArray(at[points.size])
                for (p in points.indices) {
                    if (at[p + 1] == at[p]) continue
                    val scale = share(points[p], i) / sineGain(width[p])
                    for (k in 0 until at[p + 1] - at[p]) weight[at[p] + k] = (scale * bell((start[p] + k - middle[p]) / width[p])).toFloat()
                }
                Bins(start, at, weight)
            }
        }
    }

    /** by the size's power of two */
    private val transforms = arrayOfNulls<Transform>(32)
    /** the transforms of the last analysis, the longest first */
    private val now = arrayOfNulls<Transform>(TRANSFORMS)
    private val kept = ArrayList<Weights>()
    private var rate = 0

    /** Takes in the sound ending at the last frame of [left] and [right], which should be [sizeFor] its rate long. */
    fun analyse(left: FloatArray, right: FloatArray, sampleRate: Int) {
        rate = sampleRate
        if (rate <= 0) return
        for (i in 0 until TRANSFORMS) {
            val size = sizeFor(rate) shr i
            val bit = Integer.numberOfTrailingZeros(size)
            val t = transforms[bit] ?: Transform(size).also { transforms[bit] = it }
            t.run(left, right)
            now[i] = t
        }
    }

    /**
     * One value per column, the columns spaced evenly on a logarithmic scale from [fromHz] to [toHz]; columns above half the sample
     * rate are NaN: there is nothing there.
     */
    fun columns(out: FloatArray, fromHz: Double = LOW_HZ, toHz: Double = HIGH_HZ, average: SpectrumAverage = SpectrumAverage.OFF) {
        if (rate <= 0) { out.fill(Float.NaN); return }
        val w = weights(average, out.size, fromHz, toHz)
        for (j in out.indices) {
            var best = 0.0
            for (p in w.first[j] until w.first[j + 1]) {
                var level = 0.0
                for (i in 0 until TRANSFORMS) {
                    val bins = w.bins[i]
                    val power = now[i]!!.power
                    var k = bins.start[p]
                    for (n in bins.at[p] until bins.at[p + 1]) level += power[k++] * bins.weight[n]
                }
                if (level > best) best = level
            }
            out[j] = if (w.first[j] == w.first[j + 1]) Float.NaN else db(best).toFloat()
        }
    }

    private fun weights(average: SpectrumAverage, count: Int, fromHz: Double, toHz: Double): Weights {
        for (i in kept.indices) {
            val w = kept[i]
            if (w.rate == rate && w.average == average && w.count == count && w.fromHz == fromHz && w.toHz == toHz) return w
        }
        // (every step of the slider fits)
        if (kept.size >= KEPT) kept.removeAt(0)
        return Weights(rate, average, count, fromHz, toHz).also { kept.add(it) }
    }

    private fun db(p: Double) = if (p > 1e-30) 10 * log10(p) else -300.0

    companion object {
        /** the longest transform at 44.1 and 48 kHz */
        const val SIZE = 16384
        /** the graph's frequencies */
        const val LOW_HZ = 10.0
        const val HIGH_HZ = 30_000.0
        /** the graph's range: 0 dB at the top, this at the foot */
        const val FLOOR_DB = -90f
        /** each half as long as the one before */
        private const val TRANSFORMS = 3
        /** no bell is narrower than this many bins */
        private const val LEAST_BINS = 2.5
        private const val KEPT = 8

        /** The frames an analysis at [rate] looks back over: longer or shorter with the rate, so the time stays alike. */
        fun sizeFor(rate: Int): Int = when {
            rate > 128_000 -> SIZE * 4
            rate > 64_000 -> SIZE * 2
            rate in 1..24_000 -> SIZE / 2
            else -> SIZE
        }

        /** Transform [i]'s part in the level at [hz]: the long one below 250 Hz, the short one above 4 kHz, mixed over an octave. */
        private fun share(hz: Double, i: Int): Double {
            val a = log2(hz / 250).coerceIn(0.0, 1.0)
            val d = log2(hz / 2000).coerceIn(0.0, 1.0)
            return when (i) { 0 -> 1 - a; 1 -> a * (1 - d); else -> d }
        }

        /** The weight of a bin [u] bell widths from the middle. */
        private fun bell(u: Double) = exp(-PI * u * u)

        /** What a full-scale sine gives under a bell [width] bins wide, averaged over where it may lie between two bins. */
        private fun sineGain(width: Double): Double {
            var sum = 0.0
            for (step in 0..2) for (k in -6..6) {
                val x = k - step * 0.25
                // the Hann window's own shape, in bins from the sine
                val h = when {
                    abs(x) < 1e-9 -> 1.0
                    abs(abs(x) - 1) < 1e-9 -> 0.5
                    else -> sin(PI * x) / (PI * x) / (1 - x * x)
                }
                sum += h * h * bell(x / width)
            }
            return sum / 3
        }
    }
}

/** A plain radix-2 FFT of [n] (a power of two) complex values, in place. */
class Fft(private val n: Int) {
    private val cosT = DoubleArray(n / 2) { cos(-2 * PI * it / n) }
    private val sinT = DoubleArray(n / 2) { sin(-2 * PI * it / n) }
    private val rev = IntArray(n).also { r ->
        val bits = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) r[i] = Integer.reverse(i) ushr (32 - bits)
    }

    fun run(re: DoubleArray, im: DoubleArray) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var half = 1
        while (half < n) {
            val stride = n / (2 * half)
            var start = 0
            while (start < n) {
                for (k in 0 until half) {
                    val c = cosT[k * stride]; val s = sinT[k * stride]
                    val a = start + k; val b = a + half
                    val tr = re[b] * c - im[b] * s
                    val ti = re[b] * s + im[b] * c
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
                start += 2 * half
            }
            half *= 2
        }
    }
}

/**
 * The drawn graph of [columns] columns, moved on once a frame: each rises at once and falls at a steady [SpectrumSpeed], by the
 * time that really passed, so it moves the same at any frame rate.
 */
class SpectrumAnalyser(columns: Int) {
    private val spectrum = Spectrum()
    private var left = FloatArray(Spectrum.SIZE)
    private var right = FloatArray(Spectrum.SIZE)
    private val target = FloatArray(columns)
    /** what is drawn now, in dB, never under [Spectrum.FLOOR_DB]; NaN above half the sample rate */
    val levels = FloatArray(columns) { Spectrum.FLOOR_DB }
    private var last = 0L
    private var started = false

    /**
     * [nowNanos] is this frame's time. [sounding]: the player is putting out sound; else the graph only falls. Returns false once
     * every column is on the floor.
     */
    fun step(tap: SoundTap, nowNanos: Long, sounding: Boolean, speed: SpectrumSpeed, average: SpectrumAverage = SpectrumAverage.OFF): Boolean {
        val heard = if (sounding) tap.heardUs() else Long.MIN_VALUE
        val size = Spectrum.sizeFor(tap.ring.rate)
        if (left.size != size) { left = FloatArray(size); right = FloatArray(size) }
        val rate = if (heard == Long.MIN_VALUE || heard - tap.ring.endUs() > STARVED_US) 0 else tap.ring.read(heard, left, right)
        if (rate > 0) { spectrum.analyse(left, right, rate); spectrum.columns(target, average = average) }
        return fall(if (rate > 0) target else null, nowNanos, speed)
    }

    /** As [step], for a sound [fill] writes into the left and right windows itself and gives the rate of. */
    fun made(fill: (FloatArray, FloatArray) -> Int, nowNanos: Long, speed: SpectrumSpeed, average: SpectrumAverage): Boolean {
        spectrum.analyse(left, right, fill(left, right))
        spectrum.columns(target, average = average)
        return fall(target, nowNanos, speed)
    }

    /** The ballistics alone: [to] is the sound's spectrum now (null: silence). */
    fun fall(to: FloatArray?, nowNanos: Long, speed: SpectrumSpeed): Boolean {
        val drop = if (started) ((nowNanos - last) / 1e9f).coerceAtLeast(0f) * speed.dbPerSecond else 0f
        last = nowNanos
        started = true
        var above = false
        for (i in levels.indices) {
            val t = to?.get(i)
            if (t != null && t.isNaN()) { levels[i] = Float.NaN; continue }
            val was = levels[i]
            // silence keeps the columns that have nothing there as they are
            if (was.isNaN() && t == null) continue
            val fallen = if (was.isNaN()) Spectrum.FLOOR_DB else was - drop
            val v = maxOf(fallen, t ?: Spectrum.FLOOR_DB, Spectrum.FLOOR_DB)
            levels[i] = v
            if (v > Spectrum.FLOOR_DB) above = true
        }
        return above
    }

    /** After a rest: the next frame counts from itself, not from the last one before it. */
    fun rested() { started = false }

    private companion object {
        /** the sound being heard is this far past the last buffer: there is nothing to show */
        const val STARVED_US = 100_000L
    }
}
