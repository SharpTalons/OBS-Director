package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** The five text sizes over the phone's own. */
class TextSizeTest {
    @Test fun eachStepScalesThePhonesOwnSize() {
        assertEquals(listOf(0.8f, 0.9f, 1f, 1.15f, 1.3f), (0..4).map { TextSize.total(1f, it) })
        assertEquals(1.5f * 1.3f, TextSize.total(1.5f, 4), 0.001f)
        assertEquals("no more than twice", 2f, TextSize.total(1.8f, 4), 0.001f)
        assertEquals("unless the phone's own is larger", 2.3f, TextSize.total(2.3f, 4), 0.001f)
        assertEquals(2.3f * 0.8f, TextSize.total(2.3f, 0), 0.001f)
        assertEquals("a step out of range is the nearest", 1.3f, TextSize.total(1f, 9), 0.001f)
    }

    @Test fun smallWordsNeverDrawUnderTenSp() {
        TextSize.over(1f, 0)
        assertEquals(12.5f, TextSize.atLeast(11f), 0.001f); assertEquals(14f, TextSize.atLeast(14f), 0.001f)
        TextSize.over(1f, 2)
        assertEquals(11f, TextSize.atLeast(11f), 0.001f)
    }
}
