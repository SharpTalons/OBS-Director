package dev.sharptalons.obsdirector.audio

/**
 * The marks of a time ruler: a labelled mark every [major] ms, small marks every [minor] ms between,
 * and a longer one halfway when the step splits evenly. Kept apart from the screen so it can be tested.
 */
data class Ruler(val major: Long, val minor: Long) {
    /** 2 for a labelled mark at [t], 1 for a halfway mark, 0 for a small one. */
    fun kind(t: Long): Int = when {
        Math.floorMod(t, major) == 0L -> 2
        (major / minor) % 2 == 0L && Math.floorMod(t, major / 2) == 0L -> 1
        else -> 0
    }

    companion object {
        /** The steps a label may fall on, and how each may be split into small marks, finest first. */
        private val steps: List<Pair<Long, List<Int>>> = listOf(
            1000L to listOf(10, 5, 2), 2000L to listOf(20, 10, 4, 2), 5000L to listOf(10, 5),
            10_000L to listOf(10, 5, 2), 15_000L to listOf(15, 3), 30_000L to listOf(30, 6, 3),
            60_000L to listOf(12, 6, 4, 2), 120_000L to listOf(8, 4, 2), 300_000L to listOf(10, 5),
            600_000L to listOf(10, 5, 2), 900_000L to listOf(15, 3), 1_800_000L to listOf(6, 3),
            3_600_000L to listOf(12, 6, 4, 2), 7_200_000L to listOf(8, 4, 2),
        )

        /**
         * The ruler for [spanMs] across [widthPx]: labels at the first step at least [labelPx] and
         * [spreadPx] apart, and small marks at the finest split of it at least [tickPx] apart.
         */
        fun pick(spanMs: Long, widthPx: Float, labelPx: Float, spreadPx: Float, tickPx: Float): Ruler {
            val span = spanMs.coerceAtLeast(1)
            val px = { ms: Long -> widthPx * ms / span }
            val (major, splits) = steps.firstOrNull { px(it.first) >= maxOf(labelPx, spreadPx) } ?: steps.last()
            val parts = splits.firstOrNull { px(major / it) >= tickPx } ?: 1
            return Ruler(major, major / parts)
        }
    }
}
