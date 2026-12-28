package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a clip's live copy lost. (Which sound comes from where is [SwapPlanTest]'s now.) */
class ClipRepairTest {
    private val rec = Recording("s", 0, session = true, sessionGaps = listOf(Gap(30_000, 200), Gap(95_000, 50)))

    private fun clip(a: Long, b: Long) = Clip("x", a, b)

    @Test fun holesInOrNearAClipMakeItChoppy() {
        assertTrue(ClipRepair.choppy(clip(25_000, 35_000), rec)) // gap inside
        assertTrue(ClipRepair.choppy(clip(30_300, 40_000), rec)) // gap within 0.5 s before
        assertFalse(ClipRepair.choppy(clip(40_000, 50_000), rec)) // clean
        assertTrue(ClipRepair.choppy(clip(90_000, 96_000), rec))
    }

    @Test fun dropoutsAreMeasuredInsideTheClip() {
        assertEquals(200L, ClipRepair.dropoutMs(clip(25_000, 35_000), rec))
        assertEquals(100L, ClipRepair.dropoutMs(clip(30_100, 35_000), rec))
    }
}
