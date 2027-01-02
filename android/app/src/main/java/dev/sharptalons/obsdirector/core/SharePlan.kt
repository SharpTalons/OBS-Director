package dev.sharptalons.obsdirector.core

/** What Share makes of a clip's video, worked out without Android: the sizes on offer, what each is, and whether it is made at all. */
object SharePlan {
    /** the smaller sizes offered, on the picture's shorter side */
    private val SMALLER = listOf(720, 480)

    /** The sizes for a picture [short] high: the original (null) first, then the ones below it. Never more than it has. */
    fun sizes(short: Int): List<Int?> = listOf<Int?>(null) + SMALLER.filter { it < short }

    /** What is wanted of the video. [size] null: the original; [recut]: the clip was changed since the video was made. */
    data class Want(val size: Int?, val audio: Boolean, val captions: Boolean, val recut: Boolean)

    /** The video that is there can be sent as it is: its own size, its sound, nothing written on it and nothing to cut. */
    fun asItIs(w: Want, short: Int): Boolean = (w.size == null || w.size >= short) && w.audio && !w.captions && !w.recut

    /** The frame for [size] of a [w]×[h] picture, in even numbers; never larger than it is. */
    fun frame(w: Int, h: Int, size: Int?): Pair<Int, Int> {
        val short = minOf(w, h).coerceAtLeast(1)
        val k = if (size == null || size >= short) 1.0 else size.toDouble() / short
        fun even(n: Int) = (Math.round(n * k / 2) * 2).toInt().coerceAtLeast(2)
        return even(w) to even(h)
    }

    /**
     * About how big [size] of [lengthMs] comes out, from the video that is there ([bytes] for [hasMs], [short] high): the
     * original at the same rate, a smaller copy as copies usually are and never more than the original.
     */
    fun bytes(bytes: Long, hasMs: Long, lengthMs: Long, short: Int, size: Int?): Long {
        val original = if (hasMs > 0) bytes * lengthMs / hasMs else bytes
        if (size == null || size >= short) return original
        return minOf(VideoSizes.bytes(VideoInfo(size * 16 / 9, size), lengthMs, size.toString()), original)
    }

    /** about how big the clip's sound comes out (128 kbit a second, as the phone records it) */
    fun audioBytes(lengthMs: Long): Long = lengthMs * 16

    /** "About 25 s left", "About 3 min left", once [percent] says enough after [sinceMs]; empty before. */
    fun leftWords(percent: Int, sinceMs: Long): String {
        val s = leftSeconds(percent, sinceMs) ?: return ""
        return if (s < 60) "About $s s left" else "About ${(s + 59) / 60} min left"
    }

    fun leftSeconds(percent: Int, sinceMs: Long): Long? =
        if (percent < 5 || percent >= 100 || sinceMs < 1500) null else (sinceMs * (100 - percent) / percent / 1000).coerceAtLeast(1)
}
