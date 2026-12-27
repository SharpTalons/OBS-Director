package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.audio.Spectrum
import kotlin.math.log10

/** How many 10 dB steps the graph has, 0 at the top to -90. */
internal const val LEVEL_STEPS = 9

/**
 * Where things go in the spectrum's box, [w] by [h] pixels, without Android. The graph, its fill and its lines end at [right];
 * past it the levels' numbers have a strip of their own, so nothing is ever drawn over one. Under [bottom] (-90 dB) run the
 * frequencies. The browser's player uses the same figures. [textH] and [numberW]: a level number's height and the widest one.
 */
internal class SpectrumPlace(w: Float, h: Float, private val dp: Float, val textH: Float, numberW: Float) {
    /** 0 dB, with room for its number clear of the round corner */
    val top = 8 * dp + textH / 2
    val bottom = maxOf(top + 1f, h - textH - 9 * dp)
    /** where the numbers end, inside the box's right edge */
    val numbersEnd = w - 10 * dp
    val right = maxOf(1f, numbersEnd - numberW - 5 * dp)
    /** every level's number, or every second one where they would touch (every third on a box lower still) */
    val dbStep: Int = intArrayOf(1, 2, 3).firstOrNull { (bottom - top) / LEVEL_STEPS * it >= textH } ?: LEVEL_STEPS

    /** Where [hz] stands across the graph: logarithmic, from [Spectrum.LOW_HZ] to [Spectrum.HIGH_HZ] at [right]. */
    fun x(hz: Double): Float = (right * log10(hz / Spectrum.LOW_HZ) / log10(Spectrum.HIGH_HZ / Spectrum.LOW_HZ)).toFloat()

    fun y(db: Float): Float = top + (bottom - top) * (db / Spectrum.FLOOR_DB)

    /** The middle of a frequency's label [width] wide: at its frequency, clear of the round corner and short of the numbers. */
    fun footCentre(hz: Int, width: Int): Float = maxOf(width / 2f + 10 * dp, minOf(right - width / 2f, x(hz.toDouble())))

    /** Every label, or every second (or fourth, eighth) one where two would touch. */
    fun footStep(hz: IntArray, widths: IntArray): Int {
        var step = 1
        while (step < hz.size && (step until hz.size step step).any { i ->
                footCentre(hz[i], widths[i]) - widths[i] / 2f - (footCentre(hz[i - step], widths[i - step]) + widths[i - step] / 2f) < 4 * dp
            }) step *= 2
        return step
    }
}
