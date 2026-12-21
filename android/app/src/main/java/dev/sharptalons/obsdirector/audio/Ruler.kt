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

    /**
     * Whether the halfway marks get a short label of their own (":25" between 23:45:20 and
     * 23:45:30), so a zoomed-in ruler has a time wherever one fits: only when there is a halfway
     * mark, the step is at least 2 s, and the halfway gap of [halfPx] leaves room for half a full
     * label of [fullPx], half a short one of [shortPx] and [gapPx] between them.
     */
    fun labelsHalves(halfPx: Float, fullPx: Float, shortPx: Float, gapPx: Float): Boolean =
        major >= 2000 && (major / minor) % 2 == 0L && halfPx >= fullPx / 2 + shortPx / 2 + gapPx


    companion object {
        /** A moment as a clock shows only what it needs: "0:42", "12:05", "1:04:32". */
        fun clock(ms: Long): String {
            val x = (ms / 1000).coerceAtLeast(0); val h = x / 3600; val m = x / 60 % 60; val s = x % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }

        /**
         * A ruler label for the moment [t] when labels fall every [major] ms, with only the part that
         * changes at that scale: seconds ("15s") between whole minutes, which get the clock ("4:00",
         * "1:04:00"); minutes ("35m", "1h05") between whole hours, which get "1h"; hours ("2h").
         */
        fun label(t: Long, major: Long): String {
            val x = (t / 1000).coerceAtLeast(0); val h = x / 3600; val m = x / 60 % 60; val s = x % 60
            return when {
                major < 60_000L -> if (s == 0L) clock(t) else "${s}s"
                major < 3_600_000L -> when { x == 0L -> "0:00"; m == 0L -> "${h}h"; h > 0 -> "${h}h%02d".format(m); else -> "${m}m" }
                else -> if (x == 0L) "0:00" else "${h}h"
            }
        }

        /** A halfway label, short: ":25" for a time between whole minutes, "23:46" on one. [clock] is "HH:MM:SS". */
        fun short(clock: String): String = if (clock.endsWith(":00") && clock.count { it == ':' } == 2) clock else ":" + clock.takeLast(2)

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
