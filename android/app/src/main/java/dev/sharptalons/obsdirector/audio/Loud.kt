package dev.sharptalons.obsdirector.audio

import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.tanh

/**
 * Sound made louder than it was recorded (a level over 100%) without crackling: up to [KNEE] of full scale it is only
 * multiplied; above, the peaks are bent over so they come close to full scale and never pass it. One rule for the preview,
 * the meter and the exported video.
 */
object Loud {
    const val KNEE = 0.7f

    /** [x] (1 is full scale) with what is over the knee softened */
    fun soften(x: Float): Float {
        val a = abs(x)
        return if (a <= KNEE) x else sign(x) * (KNEE + (1 - KNEE) * tanh((a - KNEE) / (1 - KNEE)))
    }

    /**
     * A sample [x] heard [gain] times as loud, on a layer whose own level is [level]. Over 100% the softening is the
     * level's, and a fade or a lowering for speech only turns the softened sound down, so a fade never changes its colour.
     */
    fun apply(x: Float, level: Float, gain: Float): Float = if (level <= 1f) x * gain else soften(x * level) * (gain / level)
}
