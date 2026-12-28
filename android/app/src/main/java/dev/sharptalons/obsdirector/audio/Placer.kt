package dev.sharptalons.obsdirector.audio

/**
 * Where decoded sound goes. A decoder gives stereo frames at [inRate] one buffer after another; [feed] gives them on at
 * [outRate], each with its place counted from output frame [base]. Every output sample stands for a moment of the file,
 * not of the read, so two pieces read one after the other join with nothing missing and nothing twice.
 */
class Placer(private val inRate: Int, private val outRate: Int, private val base: Long) {
    /** the file's input frame the next buffer begins with */
    var at = 0L
        private set
    /** the next output frame of the file to be given */
    private var next = 0L
    private var lastL: Short = 0
    private var lastR: Short = 0
    private var out = ShortArray(0)

    /** how far the sound given reaches, counted from [base] */
    val end: Long get() = next - base

    /** The next buffer begins with the file's input frame [input]. */
    fun start(input: Long) {
        at = input
        next = (input * outRate + inRate - 1) / inRate
        lastL = 0; lastR = 0
    }

    fun feed(pcm: ShortArray, n: Int, sink: (first: Int, pcm: ShortArray, n: Int) -> Unit) {
        if (n <= 0) return
        val last = at + n - 1
        if (inRate == outRate) {
            sink((at - base).toInt(), pcm, n)
            next = last + 1
        } else {
            val room = (n.toLong() * outRate / inRate).toInt() + 2
            if (out.size < room * 2) out = ShortArray(room * 2)
            val first = next
            var k = 0
            // between input frames i and i + 1, straight from one to the other
            while (next * inRate <= last * outRate) {
                val i = next * inRate / outRate
                val part = (next * inRate - i * outRate).toFloat() / outRate
                val j = (i - at).toInt()
                for (ch in 0..1) {
                    val a = if (j < 0) (if (ch == 0) lastL else lastR) else pcm[j * 2 + ch]
                    val b = if (j + 1 < n) pcm[(j + 1) * 2 + ch] else a
                    out[k * 2 + ch] = Math.round(a + (b - a) * part).toShort()
                }
                k++
                next++
            }
            if (k > 0) sink((first - base).toInt(), out, k)
        }
        lastL = pcm[(n - 1) * 2]; lastR = pcm[(n - 1) * 2 + 1]
        at = last + 1
    }

    companion object {
        /** The frame a time in microseconds stands for: the nearest, as the time itself was cut to whole microseconds. */
        fun sample(us: Long, rate: Int): Long = Math.round(us * rate / 1_000_000.0)
    }
}
