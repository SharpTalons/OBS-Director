package dev.sharptalons.obsdirector.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sound's bars: one measure, in whole pixels, at every density. */
class BarsTest {
    @Test fun barsAreWholePixelsWithAGapAtEveryDensity() {
        for (density in listOf(2f, 2.625f, 3f, 3.5f, 4f)) for (thin in listOf(false, true)) {
            val m = barMeasure(density, thin)
            assertEquals(m.width, m.width.toInt().toFloat()); assertEquals(m.pitch, m.pitch.toInt().toFloat())
            assertTrue("a gap at $density", m.pitch - m.width >= 1f)
            val count = m.count(390 * density); val left = m.left(390 * density, count)
            assertEquals(left, left.toInt().toFloat()); assertTrue(left + (count - 1) * m.pitch + m.width <= 390 * density)
        }
        assertEquals(BarMeasure(5f, 8f), barMeasure(3f)); assertEquals(BarMeasure(3f, 6f), barMeasure(3f, thin = true))
        assertEquals("never nothing", 1, barMeasure(3f).count(2f))
    }
}
