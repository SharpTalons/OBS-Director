package dev.sharptalons.obsdirector.core

import kotlin.math.abs

/** A video's picture as the PC measured it: as shown ([w] x [h]), frames a second, and a finished file's true [bytes] (0: not said). */
@kotlinx.serialization.Serializable
data class VideoInfo(val w: Int, val h: Int, val fps: Double = 0.0, val bytes: Long = 0) {
    /** what a size is counted on: the shorter side, so a portrait 1080 x 1920 is 1080p */
    val short: Int get() = minOf(w, h)
}

/**
 * One size a video can come to this phone in. [quality] is what the PC is asked for ("full", "1440" … "360"), [title] what it
 * is called, [line] one line about it, [bytes] how big it will be, [exact] when that is the true size of a finished file.
 */
data class SizeChoice(val quality: String, val title: String, val line: String, val bytes: Long, val exact: Boolean, val suggested: Boolean = false)

/** Which sizes to offer for a video, how big each is, and which to suggest. */
object VideoSizes {
    /** the copies the PC makes, on the picture's shorter side */
    val COPIES = listOf(1440, 1080, 720, 480, 360)
    private val NAMES = listOf(2160) + COPIES

    /** the standard name nearest a picture's shorter side: 1036 is "1080p" */
    fun name(short: Int): String = if (short < 300) "${short}p" else "${NAMES.minBy { abs(it - short) }}p"

    /** how [quality] is said: 720p, 1080p, Original */
    fun label(quality: String): String = quality.toIntOrNull()?.let { "${it}p" } ?: "Original"

    /** bytes a second of a copy, as the PC's encoder usually makes one */
    private fun copyRate(size: Int): Long = when {
        size >= 1440 -> 875_000; size >= 1080 -> 500_000; size >= 720 -> 190_000; size >= 480 -> 112_000; else -> 65_000
    }

    /** bytes a second of a recording of which only the picture's size is known */
    private fun recordingRate(short: Int): Long = when {
        short >= 2000 -> 3_500_000; short >= 1300 -> 2_000_000; short >= 1000 -> 1_000_000; short >= 700 -> 560_000; else -> 310_000
    }

    /** the original: its true size once the PC has finished it, else a guess from the picture's size */
    private fun originalBytes(info: VideoInfo?, lengthMs: Long): Pair<Long, Boolean> =
        if (info != null && info.bytes > 0) info.bytes to true else (lengthMs / 1000.0 * recordingRate(info?.short ?: 1080)).toLong() to false

    /** about how big [quality] of this video is; a copy is never said to be larger than the original */
    fun bytes(info: VideoInfo?, lengthMs: Long, quality: String): Long {
        val original = originalBytes(info, lengthMs).first
        val size = quality.toIntOrNull() ?: return original
        return minOf((lengthMs / 1000.0 * copyRate(size)).toLong(), original)
    }

    /** What the PC gives for [quality]: a size at or above the video's own is the original. */
    fun effective(quality: String, info: VideoInfo?): String {
        val size = quality.toIntOrNull() ?: return "full"
        return if (info != null && size >= info.short) "full" else quality
    }

    private fun frames(fps: Double): String {
        if (fps <= 0) return ""
        val whole = Math.round(fps)
        return ", " + (if (abs(fps - whole) < 0.005) "$whole" else String.format(java.util.Locale.US, "%.2f", fps)) + " frames a second"
    }

    /**
     * The sizes to offer, the video's own first and then at most three smaller ones the PC can make. Not [info] (an older PC,
     * or not readable yet): the original and 720p, with no promise of anything else.
     */
    fun choices(info: VideoInfo?, lengthMs: Long): List<SizeChoice> {
        val (originalSize, exact) = originalBytes(info, lengthMs)
        if (info == null || info.short <= 0) return listOf(
            SizeChoice("full", "Original", "The PC hasn't told its size yet", originalSize, false),
            SizeChoice("720", "720p", "Good for WhatsApp, Status and Reels", bytes(null, lengthMs, "720"), false, suggested = true))
        // a copy that would save under about 15% isn't worth making
        val below = COPIES.filter { it < info.short }.filter { bytes(info, lengthMs, "$it") <= originalSize * 0.85 }.take(3)
        val suggested = if (info.short > 720 && 720 in below) "720" else "full"
        val original = SizeChoice("full", "Original · " + name(info.short), "${info.w} × ${info.h}" + frames(info.fps), originalSize, exact, suggested == "full")
        return listOf(original) + below.map { size ->
            val q = "$size"
            SizeChoice(q, "${size}p", when {
                q == suggested -> "Good for WhatsApp, Status and Reels"
                size >= 1440 -> "Very sharp"
                size >= 1080 -> "Sharp, for YouTube and Facebook"
                else -> "Smaller and quicker to send"
            }, bytes(info, lengthMs, q), false, q == suggested)
        }
    }

    /**
     * The size chosen when the sheet opens: the suggested one, or if that doesn't fit ([fits]) the largest that does; when
     * nothing fits, the suggested one (its row says why it can't be had).
     */
    fun first(choices: List<SizeChoice>, fits: (SizeChoice) -> Boolean): String {
        val suggested = choices.firstOrNull { it.suggested } ?: choices.first()
        return (if (fits(suggested)) suggested else choices.filter(fits).maxByOrNull { it.bytes } ?: suggested).quality
    }

    /** The choice that stands for [picked] now: itself while offered, else the original it has turned out to be. */
    fun keep(picked: String, choices: List<SizeChoice>): String = if (choices.any { it.quality == picked }) picked else "full"

    /** A still picture that joins a video of [w] x [h]: the same frame (in even numbers), at a rate that suits it. */
    fun still(w: Int, h: Int): Triple<Int, Int, Int> {
        val short = minOf(w, h)
        val rate = when { short >= 1440 -> 12_000_000; short >= 1080 -> 8_000_000; short >= 720 -> 1_500_000; short >= 480 -> 1_000_000; else -> 700_000 }
        return Triple(w / 2 * 2, h / 2 * 2, rate)
    }

    /** larger is better: the original above every copy */
    fun rank(quality: String): Int = quality.toIntOrNull() ?: Int.MAX_VALUE
}
