package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clip Studio's sums: each photo's length, and session time to OBS file time and back. */
class StudioTest {
    @Test
    fun lengthsAddUpToTheSound() {
        val even = StudioExport.durations(10_000, listOf(1f, 1f, 1f))
        assertEquals(10_000L, even.sum())
        assertEquals(listOf(3333L, 3333L, 3334L), even)

        // one photo given twice the time of the others
        val weighted = StudioExport.durations(12_000, listOf(2f, 1f, 1f))
        assertEquals(listOf(6000L, 3000L, 3000L), weighted)

        // weights as the strip stores them (milliseconds), for a different sound length: shared out the same way
        assertEquals(listOf(5000L, 15_000L), StudioExport.durations(20_000, listOf(1000f, 3000f)))

        // nobody shows for less than half a second
        val tiny = StudioExport.durations(3000, listOf(100f, 1f, 1f))
        assertTrue(tiny.all { it >= StudioExport.MIN_PHOTO_MS })
        assertEquals(emptyList<Long>(), StudioExport.durations(5000, emptyList()))
    }

    @Test
    fun sessionAndFileTimes() {
        // OBS recorded a.mkv from session 10 s to 70 s, paused, then again 80-100 s (file 60 s on)
        val rec = Recording("s", 0, session = true, obs = listOf(
            ObsSpan("a.mkv", 10_000, 70_000, 0),
            ObsSpan("a.mkv", 80_000, 100_000, 60_000),
        ))
        assertEquals("a.mkv" to 5_000L, rec.toObsFile(15_000))
        assertEquals("a.mkv" to 65_000L, rec.toObsFile(85_000))
        assertNull(rec.toObsFile(75_000)) // paused: not in the file
        assertEquals(15_000L, rec.fromObsFile("a.mkv", 5_000))
        assertEquals(85_000L, rec.fromObsFile("a.mkv", 65_000))
        assertNull(rec.fromObsFile("b.mkv", 5_000))
    }
}
