package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.graphics.Color
import dev.sharptalons.obsdirector.audio.Spectrum
import kotlin.math.log10

/** How many 10 dB steps the graph has, 0 at the top to -90. */
internal const val LEVEL_STEPS = 9

/** The edges, in pixels, that the numbers keep clear of on the full screen (cut-outs, system bars); the graph runs under them. */
internal data class GraphInsets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f)

/** The spectrum's colours, on the app's own page black, in the player's box and over the whole screen. */
internal object SpectrumColours {
    val ground = T.ground
    /** the hairline round the box and the see-through grounds, the app's usual line colour */
    val edge = T.rule
    /** the see-through grounds over the graph: the app's raised surface, [FullPanel.GROUND] solid */
    val panel = T.raised
    /** the grid in neutral greys; 100, 1k and 10k a little stronger */
    val grid = Color.White.copy(alpha = 0.08f)
    val gridStrong = Color.White.copy(alpha = 0.18f)
    val numbers = T.muted
    val curve = T.primary
    /** under the curve, fading towards the foot */
    val fillTop = curve.copy(alpha = 0.30f)
    val fillFoot = curve.copy(alpha = 0.03f)
}

/** The choices of the full screen's controls, in dp, without Android. */
internal object FullPanel {
    /** from this wide the controls stand in one row */
    const val ONE_ROW_FROM = 700f
    /** the player's five keys side by side, the small ones of the panel */
    const val KEYS = 300f
    /** the panel's height in one row: two thirds of what it was, and still more than a finger's 48 */
    const val HEIGHT = 53f
    /** the space under the panel */
    const val FOOT = 8f
    /** the waveform is never narrower than this in one row */
    const val WAVE_MIN = 120f
    /** how solid the see-through grounds are: the graph is plainly seen through them */
    const val GROUND = 0.40f
    /** the white of the waveform's part not yet played: clearly fainter than the played blue */
    const val UNPLAYED = 0.50f
    /** what makes the words, icons and bars read without a darker ground: a dark edge of this strength round each */
    const val EDGE = 0.65f
    /** the same, a pixel round each bar of the waveform and under its playhead: over the black it doesn't show, over the curve it does */
    const val BAR_EDGE = 0.55f

    /**
     * One row: [screen] is wide enough, and inside the panel ([inner]) the keys, the two times ([time] each), the toggle and the
     * gaps leave the waveform [WAVE_MIN]. Else two rows.
     */
    fun oneRow(screen: Float, inner: Float, time: Float): Boolean = screen >= ONE_ROW_FROM && inner - KEYS - 48f - 2 * time - 4 * 10f >= WAVE_MIN

    /** A window so narrow that the keys beside the toggle have to be the smaller ones. */
    fun tight(inner: Float): Boolean = inner < KEYS + 58f
}

/**
 * Where things go in the spectrum's box, [w] by [h] pixels, without Android. The graph, its fill and its lines end at [right];
 * past it the levels' numbers have a strip of their own, so nothing is ever drawn over one. Under [bottom] (-90 dB) run the
 * frequencies. The browser's player uses the same figures. [textH] and [numberW]: a level number's height and the widest one.
 */
internal class SpectrumPlace(w: Float, private val h: Float, private val dp: Float, val textH: Float, numberW: Float,
                             private val insets: GraphInsets = GraphInsets()) {
    /** 0 dB, with room for its number clear of the round corner (or a cut-out) */
    val top = insets.top + 8 * dp + textH / 2
    val bottom = maxOf(top + 1f, h - insets.bottom - textH - 9 * dp)
    /** where the numbers end, inside the box's right edge */
    val numbersEnd = w - insets.right - 10 * dp
    val right = maxOf(1f, numbersEnd - numberW - 5 * dp)
    /** every level's number, or every second one where they would touch (every third on a box lower still) */
    val dbStep: Int = intArrayOf(1, 2, 3).firstOrNull { (bottom - top) / LEVEL_STEPS * it >= textH } ?: LEVEL_STEPS

    /** Where [hz] stands across the graph: logarithmic, from [Spectrum.LOW_HZ] to [Spectrum.HIGH_HZ] at [right]. */
    fun x(hz: Double): Float = (right * log10(hz / Spectrum.LOW_HZ) / log10(Spectrum.HIGH_HZ / Spectrum.LOW_HZ)).toFloat()

    fun y(db: Float): Float = top + (bottom - top) * (db / Spectrum.FLOOR_DB)

    /** The middle of a frequency's label [width] wide: at its frequency, clear of the round corner and short of the numbers. */
    fun footCentre(hz: Int, width: Int): Float = maxOf(insets.left + width / 2f + 10 * dp, minOf(right - width / 2f, x(hz.toDouble())))

    /** The top of the frequencies' labels: along the foot, or just above what covers the lowest [foot] pixels. */
    fun footTop(foot: Float): Float = h - maxOf(foot + if (foot > 0f) 0f else insets.bottom, 0f) - textH - 5 * dp

    /**
     * Whether level number [i] is drawn: every [dbStep]th, but none that would lie under the panel along the foot (the lowest
     * [panel] pixels) or under a key between [keyTop] and [keyBottom] (from the top; none when they are equal).
     */
    fun levelShown(i: Int, panel: Float, keyTop: Float = 0f, keyBottom: Float = 0f): Boolean {
        if (i % dbStep != 0) return false
        val at = y(-10f * i)
        if (panel > 0f && at + textH / 2 > h - panel) return false
        return !(keyBottom > keyTop && at + textH / 2 > keyTop && at - textH / 2 < keyBottom)
    }

    /** Every label, or every second (or fourth, eighth) one where two would touch. */
    fun footStep(hz: IntArray, widths: IntArray): Int {
        var step = 1
        while (step < hz.size && (step until hz.size step step).any { i ->
                footCentre(hz[i], widths[i]) - widths[i] / 2f - (footCentre(hz[i - step], widths[i - step]) + widths[i - step] / 2f) < 4 * dp
            }) step *= 2
        return step
    }
}
