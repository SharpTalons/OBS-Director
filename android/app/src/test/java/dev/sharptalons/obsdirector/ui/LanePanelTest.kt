package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Layers
import org.junit.Assert.assertEquals
import org.junit.Test

/** The live meter: the level of what a lane plays at a moment. */
class LanePanelTest {
    private val peaks = FloatArray(300) { if (it in 100..199) 0.5f else 0.1f }
    private val sound = Layers.Sound("B", "b", 1_000, 3_000, 10_000, 0.8f, fadeInMs = 1_000, runFrom = 10_000, runTo = 12_000)
    private fun level(t: Long, key: String = "B") = levelAt(listOf(sound), key, t, { peaks }, { 0L }, FloatArray(0))

    @Test fun `it is the file's own level there, times the lane's level and fade`() {
        // 10 s of the project is 1 s of the file, where it is loud; half way through the fade
        assertEquals(0.5f * 0.8f * 0.5f, level(10_500), 0.001f)
        assertEquals(0.1f * 0.8f, level(11_500), 0.001f)
        assertEquals(0f, level(9_000), 0f)
        assertEquals(0f, level(10_500, "other"), 0f)
    }
}
