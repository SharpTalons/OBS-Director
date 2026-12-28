package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Skip
import org.junit.Assert.assertEquals
import org.junit.Test

class SaveAsCopyTest {
    @Test fun twoQuickTapsMakeOneCopyAndTheMessageStays() {
        val taps = CopyTaps()
        assertEquals(CopyTap.SAVE, taps.tap(true, 1_000))
        assertEquals("still being saved", CopyTap.IGNORE, taps.tap(true, 1_050))
        taps.done(1_100)
        assertEquals("back at the original: the second tap says nothing", CopyTap.IGNORE, taps.tap(false, 1_200))
        assertEquals(CopyTap.WHY, taps.tap(false, 3_000))
        assertEquals(CopyTap.SAVE, taps.tap(true, 4_000))
    }

    @Test fun givingUpOnTheNameLeavesTheKeyReady() {
        val taps = CopyTaps()
        assertEquals(CopyTap.SAVE, taps.tap(true, 1_000))
        taps.cancel()
        assertEquals(CopyTap.SAVE, taps.tap(true, 1_100))
    }

    @Test fun goingBackToTheOriginalIsOneUndoStep() {
        val c = Clip("c", 1_000, 60_000, skips = listOf(Skip(5_000, 6_000)))
        val part = Edit(10_000, 20_000, emptyList())
        val past = mutableListOf(savedEdit(c)); val future = mutableListOf(part)
        noteStep(past, future, part, savedEdit(c))
        assertEquals("Undo brings the part back", part, past.last())
        assertEquals(2, past.size)
        assertEquals(0, future.size)
        noteStep(past, future, part, part)
        assertEquals(2, past.size)
    }
}
