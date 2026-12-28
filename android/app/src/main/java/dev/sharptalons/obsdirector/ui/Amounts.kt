package dev.sharptalons.obsdirector.ui

import kotlin.math.abs

/** The steps of each setting that is an amount on a scale, as its slider has them, left to right. */
internal object Amounts {
    /** how far the live mix is turned down, percent; 100 is silent */
    val DUCK = listOf(80, 85, 90, 95, 100)
    /** seconds */
    val CLIP_LAST = listOf(10, 15, 20, 30, 45, 60, 90, 120)
    /** minutes; 0 never */
    val REMIND = listOf(0, 5, 10, 15, 20, 30, 45, 60)
    /** ms; stopping a recording can't be undone, so never under a second */
    val HOLD = listOf(1000, 1500, 2000, 2500, 3000)
    /** seconds; 0 off */
    val SILENCE = listOf(0, 5, 10, 15, 20, 30, 45, 60)
    /** hours */
    val DISK = listOf(1, 2, 3, 4, 6, 8, 12)
    /** frames a minute */
    val DROPS = listOf(25, 50, 100, 200, 300, 500)
    /** percent; 0 off */
    val BATTERY = listOf(0, 5, 10, 15, 20, 25, 30, 40, 50)
    /** percent; 0 off */
    val TOUCH = (0..100 step 10).toList()
}

/** The step a stored [value] shows at: the nearest, the lower of two as near. The value itself is left as it is. */
internal fun nearestStep(steps: List<Int>, value: Int): Int = steps.indices.minBy { abs(steps[it] - value) }

/** An amount as a screen reader says it: "30 s" is "30 seconds". */
internal fun spoken(words: String): String {
    val unit = mapOf(" s" to "second", " min" to "minute", " h" to "hour")
    for ((short, long) in unit) if (words.endsWith(short)) {
        val n = words.removeSuffix(short)
        return "$n $long" + if (n == "1") "" else "s"
    }
    return if (words.endsWith("%")) words.removeSuffix("%") + " percent" else words
}
