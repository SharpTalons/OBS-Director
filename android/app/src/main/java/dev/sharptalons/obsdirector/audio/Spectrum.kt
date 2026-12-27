package dev.sharptalons.obsdirector.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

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
 * The spectrum of [SIZE] frames with a Hann window: a full-scale sine reads 0 dB at its frequency, stereo is the average of the
 * two channels' power, and it is tilted by [tilt] dB an octave around 1 kHz. A clear single tone between two bins would read up to
 * 1.4 dB low (the window's own loss): its peak is put back where the two bins beside it say it is, at its true level.
 */
class Spectrum(private val tilt: Double = TILT) {
    private val window = DoubleArray(SIZE) { 0.5 - 0.5 * cos(2 * PI * it / SIZE) }
    private val re = DoubleArray(SIZE)
    private val im = DoubleArray(SIZE)
    private val fft = Fft(SIZE)
    private val power = DoubleArray(SIZE / 2 + 1)
    /** the curve's points: where (in bins) and how high (dB, tilted) */
    private val x = DoubleArray(SIZE / 2 + 1)
    private val y = DoubleArray(SIZE / 2 + 1)
    private var rate = 0
    private val tiltAt = DoubleArray(SIZE / 2 + 1)

    fun analyse(left: FloatArray, right: FloatArray, sampleRate: Int) {
        val binHz = sampleRate.toDouble() / SIZE
        if (sampleRate != rate) {
            rate = sampleRate
            for (k in tiltAt.indices) tiltAt[k] = tiltDb(maxOf(k, 1) * binHz)
        }
        // left as the real part and right as the imaginary one: one transform gives both channels' power
        for (i in 0 until SIZE) { re[i] = left[i] * window[i]; im[i] = right[i] * window[i] }
        fft.run(re, im)
        // the window's sum is SIZE/2, and a sine's peak holds half its amplitude times that
        val scale = 16.0 / (SIZE.toDouble() * SIZE)
        for (k in power.indices) {
            val m = (SIZE - k) % SIZE
            power[k] = (re[k] * re[k] + im[k] * im[k] + re[m] * re[m] + im[m] * im[m]) * 0.25 * scale
        }
        for (k in power.indices) { x[k] = k.toDouble(); y[k] = db(power[k]) + tiltAt[k] }
        for (k in 2..power.size - 3) {
            val p = power[k]
            if (p < 1e-10 || p <= power[k - 1] || p < power[k + 1] || power[k - 2] * 16 > p || power[k + 2] * 16 > p) continue
            val up = power[k + 1] >= power[k - 1]
            val ratio = sqrt((if (up) power[k + 1] else power[k - 1]) / p)
            val d = ((2 * ratio - 1) / (ratio + 1)).coerceIn(0.0, 0.5)
            if (d < 1e-6) continue
            x[k] = if (up) k + d else k - d
            y[k] = db(p) + 20 * log10(PI * d * (1 - d * d) / sin(PI * d)) + tiltDb(x[k] * binHz)
        }
    }

    private fun db(p: Double) = if (p > 1e-30) 10 * log10(p) else -300.0

    fun tiltDb(hz: Double): Double = tilt * ln(hz / 1000.0) / ln(2.0)

    /** The level of bin [k] as the curve has it (dB, tilted). */
    fun binDb(k: Int): Double = y[k]

    /**
     * One value per column, the columns spaced evenly on a logarithmic scale from [fromHz] to [toHz]: the largest point of the
     * curve inside the column's span, and where columns are narrower than the bins, a smooth line between them that never
     * overshoots. Columns above half the sample rate are NaN: there is nothing there.
     */
    fun columns(out: FloatArray, fromHz: Double = LOW_HZ, toHz: Double = HIGH_HZ) {
        val last = SIZE / 2
        val binHz = rate.toDouble() / SIZE
        val step = (toHz / fromHz).pow(1.0 / out.size)
        var f = fromHz
        for (j in out.indices) {
            val a = f / binHz
            f *= step
            var b = f / binHz
            if (rate <= 0 || a >= last) { out[j] = Float.NaN; continue }
            if (b > last) b = last.toDouble()
            var v = maxOf(at(a), at(b))
            var k = maxOf(0, a.toInt() - 1)
            while (k <= last && x[k] <= b) { if (x[k] >= a && y[k] > v) v = y[k]; k++ }
            out[j] = v.toFloat()
        }
    }

    /** The curve at [t] bins: monotone cubic (no overshoot) through the points. */
    private fun at(t: Double): Double {
        val last = SIZE / 2
        var k = t.toInt().coerceIn(0, last - 1)
        while (k > 0 && x[k] > t) k--
        while (k < last - 1 && x[k + 1] <= t) k++
        val h = x[k + 1] - x[k]
        val s = ((t - x[k]) / h).coerceIn(0.0, 1.0)
        val s2 = s * s
        val s3 = s2 * s
        return (2 * s3 - 3 * s2 + 1) * y[k] + (s3 - 2 * s2 + s) * h * slope(k) + (-2 * s3 + 3 * s2) * y[k + 1] + (s3 - s2) * h * slope(k + 1)
    }

    private fun slope(k: Int): Double {
        if (k <= 0 || k >= SIZE / 2) return 0.0
        val a = (y[k] - y[k - 1]) / (x[k] - x[k - 1])
        val b = (y[k + 1] - y[k]) / (x[k + 1] - x[k])
        return if (a * b <= 0) 0.0 else 2 * a * b / (a + b)
    }

    companion object {
        const val SIZE = 8192
        const val TILT = 4.5
        /** the graph's frequencies */
        const val LOW_HZ = 10.0
        const val HIGH_HZ = 30_000.0
        /** the graph's range: 0 dB at the top, this at the foot */
        const val FLOOR_DB = -90f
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
    private val left = FloatArray(Spectrum.SIZE)
    private val right = FloatArray(Spectrum.SIZE)
    private val target = FloatArray(columns)
    /** what is drawn now, in dB, never under [Spectrum.FLOOR_DB]; NaN above half the sample rate */
    val levels = FloatArray(columns) { Spectrum.FLOOR_DB }
    private var last = 0L
    private var started = false

    /**
     * [nowNanos] is this frame's time. [sounding]: the player is putting out sound; else the graph only falls. Returns false once
     * every column is on the floor.
     */
    fun step(tap: SoundTap, nowNanos: Long, sounding: Boolean, speed: SpectrumSpeed): Boolean {
        val heard = if (sounding) tap.heardUs() else Long.MIN_VALUE
        val rate = if (heard == Long.MIN_VALUE || heard - tap.ring.endUs() > STARVED_US) 0 else tap.ring.read(heard, left, right)
        if (rate > 0) { spectrum.analyse(left, right, rate); spectrum.columns(target) }
        return fall(if (rate > 0) target else null, nowNanos, speed)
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
