package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Shot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The plain sums behind the studio's timeline, its photo row and Edit audio's sound. */
class StudioLogicTest {
    @Test fun theFilmstripStartsAtTheFirstTileInViewAndKeepsItsPlace() {
        // a block starting far off to the left: no walking from its start, the tile reaching into view comes first
        assertEquals(-20f, firstInView(-100_020f, 0f, 100f), 0.01f)
        // scrolled by 30 px: the same tiles, 30 px further on
        assertEquals(-50f, firstInView(-100_050f, 0f, 100f), 0.01f)
        assertEquals(-90f, firstInView(-100_090f, 0f, 100f), 0.01f)
        // a block already in view starts at its own start
        assertEquals(40f, firstInView(40f, 0f, 100f), 0.01f)
        // a tile exactly at the edge is the first
        assertEquals(0f, firstInView(-300f, 0f, 100f), 0.01f)
        // no width: its start
        assertEquals(-5f, firstInView(-5f, 0f, 0f), 0.01f)
    }

    @Test fun theNearestFrameIsFoundByHalving() {
        val frames = listOf(500L to "a", 2500L to "b", 4500L to "c", 6500L to "d")
        assertNull(nearestFrame(emptyList<Pair<Long, String>>(), 10))
        assertEquals("a", nearestFrame(frames, 0))
        assertEquals("a", nearestFrame(frames, 1499))
        assertEquals("b", nearestFrame(frames, 1501))
        assertEquals("b", nearestFrame(frames, 2500))
        assertEquals("c", nearestFrame(frames, 4000))
        assertEquals("d", nearestFrame(frames, 99_999))
        // the same as looking at every one
        val many = (0 until 40).map { it * 2000L + 500 to it }
        for (at in 0L..80_000L step 137) assertEquals(many.minByOrNull { kotlin.math.abs(it.first - at) }!!.second, nearestFrame(many, at))
    }

    @Test fun photosNeverPassTwenty() {
        assertEquals(20, photoRoom(0))
        assertEquals(0, photoRoom(20))
        assertEquals(0, photoRoom(23))   // never below 0, so take(room) can't fail
        val eighteen = List(18) { Shot("p$it") }
        // two quick picks of 5: the first fills the room, the second adds nothing
        val once = withPhotos(eighteen, List(5) { "a$it" })
        assertEquals(20, once.size)
        assertEquals(listOf("a0", "a1"), once.drop(18).map { it.path })
        assertEquals(20, withPhotos(once, List(5) { "b$it" }).size)
    }

    @Test fun aChunkThatGaveNothingIsTriedAgainLaterNotEveryFrame() {
        assertTrue(chunkDue(null, 1000))
        assertFalse(chunkDue(1000, 1016))
        assertFalse(chunkDue(1000, 1000 + CHUNK_RETRY_MS - 1))
        assertTrue(chunkDue(1000, 1000 + CHUNK_RETRY_MS))
    }
}
