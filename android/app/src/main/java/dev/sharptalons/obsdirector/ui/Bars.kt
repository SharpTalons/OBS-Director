package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.roundToInt

/**
 * The one measure of the sound's bars, everywhere sound is drawn: [width] wide, one every [pitch], round ends, in whole pixels
 * so their edges stay crisp. 1.5 dp every 2.5 dp; the thin strips (a whole recording at a glance, Clip Studio's timeline)
 * 1 dp every 2 dp.
 */
internal data class BarMeasure(val width: Float, val pitch: Float) {
    /** how many bars fit [across] px, at least one */
    fun count(across: Float): Int = (across / pitch).toInt().coerceAtLeast(1)

    /** where the first bar starts so that [count] of them sit in the middle of [across] px */
    fun left(across: Float, count: Int): Float = ((across - (count - 1) * pitch - width) / 2).coerceAtLeast(0f).toInt().toFloat()
}

/** [BarMeasure] for a screen of [density] pixels per dp; [thin] for the overview strips and the timeline. */
internal fun barMeasure(density: Float, thin: Boolean = false): BarMeasure {
    val width = ((if (thin) 1f else 1.5f) * density).roundToInt().coerceAtLeast(1)
    val pitch = ((if (thin) 2f else 2.5f) * density).roundToInt().coerceAtLeast(width + 1)
    return BarMeasure(width.toFloat(), pitch.toFloat())
}

/** One bar of sound from [x], [high] px tall about [mid] and no shorter than it is wide. */
internal fun DrawScope.soundBar(x: Float, mid: Float, high: Float, width: Float, color: Color) {
    val tall = maxOf(width, high.roundToInt().toFloat())
    drawRoundRect(color, Offset(x, (mid - tall / 2).roundToInt().toFloat()), Size(width, tall), CornerRadius(width / 2))
}
