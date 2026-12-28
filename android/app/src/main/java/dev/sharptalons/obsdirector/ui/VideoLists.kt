package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.VideoJob
import java.util.Calendar
import java.util.Locale

/** [items] newest first by [at], under "Today", "Yesterday" and then full dates. */
internal fun <T> videoDays(items: List<T>, at: (T) -> Long, now: Long, locale: Locale = Locale.getDefault()): List<Pair<String, List<T>>> =
    items.sortedByDescending(at).groupBy { dateKey(at(it)) }.values.map { day -> (nearDay(at(day.first()), now) ?: fullDate(at(day.first()), locale)) to day }

/** The PC's finished videos of clips that aren't on this phone ([onPhone]: "OBS file|clip id"), one a clip, newest done first. */
internal fun videosOnPc(jobs: List<VideoJob>, onPhone: Set<String>): List<VideoJob> =
    jobs.filter { it.done && it.kind.isEmpty() && "${it.file}|${it.clipId}" !in onPhone }
        .sortedByDescending { if (it.doneAt > 0) it.doneAt else it.created }.distinctBy { "${it.file}|${it.clipId}" }

/**
 * Sound from [fromMs] to [toMs] as loudness to draw, at most 1000 stretches, each its loudest: the kept outline and the finer
 * peaks that replace it are measured alike, so the drawing doesn't jump. Null when there is nothing but silence.
 */
internal fun soundView(peaks: FloatArray, fromMs: Long, toMs: Long): Loud? {
    val span = toMs - fromMs
    if (span <= 0 || peaks.none { it > 0f }) return null
    val step = maxOf(10L, (span + 999) / 1000)
    return Loud(FloatArray(((span + step - 1) / step).toInt()) { i ->
        val a = (i * step * peaks.size / span).toInt().coerceAtMost(peaks.size - 1)
        val b = ((minOf(span, (i + 1) * step) * peaks.size + span - 1) / span).toInt().coerceAtMost(peaks.size)
        var p = 0f
        for (k in a until maxOf(a + 1, b)) p = maxOf(p, peaks[k])
        p
    }, fromMs, step)
}
