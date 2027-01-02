package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.Align
import dev.sharptalons.obsdirector.audio.AudioEngine
import dev.sharptalons.obsdirector.audio.SoundCodec
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The sound of [SessionSwap]: reading the phone's pieces and the OBS copies, measuring how they line up, writing the new
 * sound in one pass and checking the finished file against what it was made from. Blocks; never on the main thread.
 *
 * [segments]: the phone's own pieces of the session, in its old time, as files. [copies]: each recording's copy.
 */
class SwapSound(private val codec: SoundCodec, private val segments: List<Pair<File, AudioSeg>>, private val copies: Map<String, File>) {

    companion object {
        private const val RATE = AudioEngine.RATE
        private const val PER_MS = RATE / 1000
        const val BIT_RATE = 192_000
        private const val CHUNK_MS = 10_000L
        /** the blend at each join */
        private const val BLEND_MS = 5L

        private val delays = java.util.concurrent.ConcurrentHashMap<SoundCodec, Int>()

        /**
         * How many frames of silence [codec]'s encoder puts in front of what it writes, measured once with a short
         * made-up sound in [dir].
         */
        fun startDelay(codec: SoundCodec, dir: File): Int = delays[codec] ?: run {
            val noise = java.util.Random(7)
            // bursts of noise, unlike one another, so there is one place where they fit
            val pcm = ShortArray(RATE * 2)
            var level = 0
            for (f in 0 until RATE) {
                if (f % 2400 == 0) level = 1000 + noise.nextInt(9000)
                val v = (noise.nextGaussian() * level / 2).toInt().coerceIn(-30000, 30000).toShort()
                pcm[f * 2] = v; pcm[f * 2 + 1] = v
            }
            val file = File(dir, "delay-probe.m4a")
            val enc = codec.encoder(file, BIT_RATE) ?: return 0
            val got = if (enc.write(pcm, pcm.size) && enc.finish()) codec.decode(file, 0.0, 1200.0) else null
            file.delete()
            val frames = got?.let { Align.startDelay(mono(pcm), mono(it), RATE / 5) } ?: return 0
            frames.also { delays[codec] = it }
        }

        private fun mono(pcm: ShortArray) = FloatArray(pcm.size / 2) { (pcm[it * 2] + pcm[it * 2 + 1]) / 65536f }

        private fun rms(x: FloatArray): Double = if (x.isEmpty()) 0.0 else sqrt(x.sumOf { (it * it).toDouble() } / x.size)
    }

    // ------------------------------------------------------------- reading

    /** The phone's own sound of old session time [fromMs]..[toMs]; null when a piece that is there couldn't be read. */
    fun phone(fromMs: Long, toMs: Long): ShortArray? {
        val out = ShortArray(((toMs - fromMs) * PER_MS).toInt() * 2)
        for ((file, sg) in segments) {
            val a = max(fromMs, sg.startMs); val b = min(toMs, sg.endMs)
            if (b <= a) continue
            val pcm = codec.decode(file, (a - sg.startMs).toDouble(), (b - sg.startMs).toDouble()) ?: return null
            val at = ((a - fromMs) * PER_MS).toInt() * 2
            pcm.copyInto(out, at, 0, min(pcm.size, out.size - at))
        }
        return out
    }

    /** Whether the phone's pieces hold at least nine tenths of [fromMs]..[toMs]. */
    fun has(fromMs: Long, toMs: Long): Boolean =
        segments.sumOf { (_, s) -> (min(toMs, s.endMs) - max(fromMs, s.startMs)).coerceAtLeast(0) } * 10 >= (toMs - fromMs) * 9

    private fun copy(file: String, fromMs: Long, toMs: Long): ShortArray? =
        copies[file]?.let { codec.decode(it, fromMs.toDouble(), toMs.toDouble()) }

    fun copyLength(file: String): Long? = copies[file]?.let(codec::lengthMs)

    // ------------------------------------------------------------- lining up

    /** How [span]'s stretch of the session and the copy of its recording are measured against one another. */
    fun measuring(span: ObsSpan, gaps: List<Gap>): SwapLineUp.Sound = object : SwapLineUp.Sound {
        fun fileAt(t: Long) = span.fileStartMs + (t - span.fromMs)
        override fun gapped(fromMs: Long, toMs: Long) = gaps.any { it.atMs < toMs && it.atMs + it.lengthMs > fromMs }
        override fun measure(fromMs: Long, lengthMs: Long, marginMs: Int): Double? {
            val live = phone(fromMs, fromMs + lengthMs) ?: return null
            val obs = copy(span.file, fileAt(fromMs) - marginMs, fileAt(fromMs) + lengthMs + marginMs) ?: return null
            return Align.find(mono(live), mono(obs), RATE, marginMs)?.alignMs
        }
        override fun quietest(ms: Long): Long {
            val from = max(span.fromMs, ms - 1_000)
            val pcm = phone(from, min(span.toMs, ms + 1_000)) ?: return ms
            val step = 50 * PER_MS
            var best = ms
            var least = Double.MAX_VALUE
            var f = 0
            while (f + step <= pcm.size / 2) {
                var sum = 0.0
                for (i in f * 2 until (f + step) * 2) sum += pcm[i].toDouble() * pcm[i]
                if (sum < least) { least = sum; best = from + (f + step / 2) / PER_MS }
                f += step
            }
            return best
        }
    }

    // ------------------------------------------------------------- writing

    /** The new sound's loudness (a value per 100 ms), or why there is none. */
    class Built(val envelope: List<Float>?, val why: String = "")

    private fun source(p: SwapPlan.Part, fromMs: Long, toMs: Long): ShortArray? {
        val a = p.sourceMs + (fromMs - p.fromMs); val b = a + (toMs - fromMs)
        return if (p.obs) copy(p.file, a, b) else phone(a, b)
    }

    /**
     * The new session's sound [fromMs]..[toMs]: its parts, each after the first blending in over the last [BLEND_MS] of the
     * one before.
     */
    private fun mixed(plan: SwapPlan.Plan, fromMs: Long, toMs: Long): ShortArray? {
        val out = ShortArray(((toMs - fromMs) * PER_MS).toInt() * 2)
        for ((k, p) in plan.parts.withIndex()) {
            val pre = if (k == 0) 0L else BLEND_MS
            val a = max(fromMs, p.fromMs - pre); val b = min(toMs, p.toMs)
            if (b <= a) continue
            val pcm = source(p, a, b) ?: return null
            val base = ((a - fromMs) * PER_MS).toInt()
            val fade = (pre * PER_MS).toInt()
            val into = ((a - (p.fromMs - pre)) * PER_MS).toInt()
            for (f in 0 until ((b - a) * PER_MS).toInt()) {
                val g = into + f
                for (ch in 0..1) {
                    val at = (base + f) * 2 + ch
                    out[at] = if (g < fade) {
                        val w = (g + 0.5f) / fade
                        (out[at] * (1 - w) + pcm[f * 2 + ch] * w).toInt().coerceIn(-32768, 32767).toShort()
                    } else pcm[f * 2 + ch]
                }
            }
        }
        return out
    }

    /**
     * Writes [plan]'s sound to [out], with one encoder from start to end, 10 s at a time. [delay]: the frames the encoder
     * puts in front ([startDelay]), left out of what it is given, so the file's 0 is the session's 0. [wait] is called
     * before each 10 s; [progress] with 0..100.
     */
    fun build(plan: SwapPlan.Plan, out: File, delay: Int, wait: () -> Unit = {}, progress: (Int) -> Unit = {}): Built {
        val enc = codec.encoder(out, BIT_RATE) ?: return Built(null, "This phone couldn't write the new sound.")
        val envelope = ArrayList<Float>()
        val step = RATE / 10
        var skip = delay
        var at = plan.fromMs
        repeat((plan.fromMs / 100).toInt()) { envelope += 0f }
        // the encoder is let go of whatever happens
        try { while (at < plan.toMs) {
            wait()
            val to = min(plan.toMs, at + CHUNK_MS)
            val pcm = mixed(plan, at, to) ?: run { enc.finish(); return Built(null, "Some of the sound couldn't be read.") }
            // a whole number of 100 ms in every chunk but the last, so the loudness joins up
            for (w in 0 until pcm.size / 2 / step) {
                var peak = 0
                for (i in w * step * 2 until (w + 1) * step * 2) peak = max(peak, abs(pcm[i].toInt()))
                envelope += sqrt(peak / 32768f)
            }
            val cut = min(skip, pcm.size / 2)
            skip -= cut
            val give = if (cut == 0) pcm else pcm.copyOfRange(cut * 2, pcm.size)
            if (!enc.write(give, give.size)) return Built(null, "The new sound couldn't be written.")
            at = to
            progress(((at - plan.fromMs) * 100 / (plan.toMs - plan.fromMs)).toInt())
        } } catch (e: Throwable) {
            runCatching { enc.finish() }
            throw e
        }
        if (!enc.finish()) return Built(null, "The new sound couldn't be written.")
        return Built(envelope)
    }

    // ------------------------------------------------------------- checking

    /** Reads [out] back and compares it with what it was made from. Null when all is well, else why not. */
    fun check(plan: SwapPlan.Plan, out: File, envelope: List<Float>, wait: () -> Unit = {}): String? {
        val length = codec.lengthMs(out) ?: return "The new sound couldn't be read back."
        val written = plan.toMs - plan.fromMs
        if (abs(length - written) > 100) return "The new sound is the wrong length."
        // not silent where the source isn't, anywhere
        val heard = codec.loudness(out, written) ?: return "The new sound couldn't be read back."
        // (a beat at the edge of a tenth of a second may land in the next: the loudest of it and its neighbours counts)
        val first = (plan.fromMs / 100).toInt()
        for (i in 0 until min(envelope.size - first, heard.size)) {
            val was = envelope[first + i]
            if (was > 0.15f && (max(0, i - 1)..min(heard.size - 1, i + 1)).maxOf { heard[it] } < was * 0.5f) return "Part of the new sound is silent."
        }
        for ((k, whole) in plan.parts.withIndex()) {
            // only what of it was written
            val a = max(whole.fromMs, plan.fromMs); val b = min(whole.toMs, plan.toMs)
            if (b <= a) continue
            val p = whole.copy(fromMs = a, toMs = b, sourceMs = whole.sourceMs + (a - whole.fromMs))
            wait()
            val window = min(500L, p.lengthMs - 2 * BLEND_MS - 2)
            if (window >= 40) {
                val places = if (p.lengthMs < 1_500) 1 else 3
                for (n in 1..places) {
                    val from = p.fromMs + BLEND_MS + 1 + (p.lengthMs - 2 * BLEND_MS - 2 - window) * n / (places + 1)
                    check(p, out, from, window, plan.fromMs)?.let { return it }
                }
            }
            if (k > 0 && a == whole.fromMs && a > plan.fromMs && !smooth(out, a - plan.fromMs, written)) return "There is a click where two parts join."
        }
        return null
    }

    private fun check(p: SwapPlan.Part, out: File, fromMs: Long, window: Long, startsAt: Long): String? {
        val margin = 10L
        val new = codec.decode(out, (fromMs - startsAt).toDouble(), (fromMs - startsAt + window).toDouble())?.let(::mono) ?: return "The new sound couldn't be read back."
        val old = source(p, fromMs - margin, fromMs + window + margin)?.let(::mono) ?: return "Some of the sound couldn't be read."
        val from = (margin * PER_MS).toInt()
        val middle = old.copyOfRange(from, from + new.size)
        if (rms(middle) < 0.003) return if (rms(new) > 0.01) "The new sound doesn't match where it should be quiet." else null
        // only as far off as it may be: a held note fits itself at many places
        val reach = 10 * PER_MS
        var best = -1.0
        var energy = 0.0
        for (v in new) energy += v * v
        for (d in -reach..reach) {
            var sum = 0.0; var own = 0.0
            var i = 0
            while (i < new.size) { val o = old[from + d + i]; sum += new[i] * o; own += o * o; i++ }
            val c = if (own <= 0) 0.0 else sum / sqrt(own * energy.coerceAtLeast(1e-12))
            if (c > best) best = c
        }
        return if (best < 0.8) "The new sound doesn't match what it was made from." else null
    }

    /** Whether there is no step at [atMs] larger than the sound around it has. */
    private fun smooth(out: File, atMs: Long, length: Long): Boolean {
        val from = max(0, atMs - 200); val to = min(length, atMs + 200)
        val x = codec.decode(out, from.toDouble(), to.toDouble())?.let(::mono) ?: return false
        val near = ((atMs - from - BLEND_MS - 1) * PER_MS).toInt()..((atMs - from + 1) * PER_MS).toInt()
        var at = 0f; var around = 0f
        for (i in 1 until x.size) {
            val step = abs(x[i] - x[i - 1])
            if (i in near) at = max(at, step) else around = max(around, step)
        }
        return at <= around * 1.5f + 0.03f
    }
}
