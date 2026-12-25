package dev.sharptalons.obsdirector.core

import android.content.res.Configuration

/**
 * The app's own text size, on top of the phone's: five steps. It is laid over the app window's configuration, so every page,
 * sheet and dialog follows it; notifications and widgets keep the phone's size.
 */
object TextSize {
    val NAMES = listOf("Smallest", "Smaller", "Normal", "Larger", "Largest")
    val FACTORS = listOf(0.8f, 0.9f, 1f, 1.15f, 1.3f)
    const val NORMAL = 2

    /** the phone's own text size, and the one the app's window is drawn with */
    var phone = 1f
        private set
    var shown = 1f
        private set

    /** The text size at [step] on a phone set to [phone]: no more than 2.0, unless the phone's own is already larger. */
    fun total(phone: Float, step: Int): Float = minOf(phone * FACTORS[step.coerceIn(FACTORS.indices)], maxOf(2f, phone))

    /** [sp], or more where that would draw words smaller than 10 sp at the usual size. */
    fun atLeast(sp: Float): Float = if (sp * shown < 10f) 10f / shown else sp

    /** What the window's configuration is to be overridden with, from the phone's own [phoneScale]; null when nothing changes. */
    fun over(phoneScale: Float, step: Int): Configuration? {
        phone = phoneScale
        shown = total(phoneScale, step)
        return if (shown == phoneScale) null else Configuration().apply { fontScale = shown }
    }
}
