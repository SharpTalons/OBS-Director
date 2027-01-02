package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Share offers of a video, and when it has to be made. */
class SharePlanTest {
    private fun want(size: Int? = null, audio: Boolean = true, captions: Boolean = false, recut: Boolean = false) = SharePlan.Want(size, audio, captions, recut)

    @Test fun `never more than the video has`() {
        assertEquals(listOf(null, 720, 480), SharePlan.sizes(1080))
        assertEquals(listOf(null, 480), SharePlan.sizes(720))
        assertEquals(listOf<Int?>(null), SharePlan.sizes(480))
    }

    @Test fun `the original and a size already there go as they are`() {
        assertTrue(SharePlan.asItIs(want(), 1080))
        assertTrue(SharePlan.asItIs(want(720), 720))
        for (w in listOf(want(720), want(audio = false), want(captions = true), want(recut = true))) assertFalse(w.toString(), SharePlan.asItIs(w, 1080))
    }

    @Test fun `frames are even and never larger`() {
        assertEquals(1280 to 720, SharePlan.frame(1920, 1080, 720))
        assertEquals(480 to 854, SharePlan.frame(1080, 1920, 480))
        assertEquals(854 to 480, SharePlan.frame(854, 480, 720))
    }

    @Test fun `sizes follow the length kept, and a copy is never bigger than the original`() {
        assertEquals(23_000_000, SharePlan.bytes(46_000_000, 84_000, 42_000, 1080, null))
        assertTrue(SharePlan.bytes(46_000_000, 84_000, 84_000, 1080, 720) < 46_000_000)
        assertEquals(1_000_000, SharePlan.bytes(1_000_000, 84_000, 84_000, 1080, 720))
    }

    @Test fun `time left only once it says something`() {
        assertNull(SharePlan.leftSeconds(2, 10_000))
        assertEquals("About 25 s left", SharePlan.leftWords(62, 41_000))
        assertEquals("About 3 min left", SharePlan.leftWords(10, 20_000))
        assertEquals("", SharePlan.leftWords(100, 20_000))
    }

    @Test fun `a video being made has a row in the queue, which Cancel stops`() {
        val spec = ShareMake.Spec("k", "c", "f", "Sermon opening", "n", "p", "p", null, 1280, 720, "720p", true, emptyList(), 60_000, 1)
        val rows = WorkQueue.tasks(WorkInput(shares = listOf(ShareMake.Job("s1", spec, working = true, percent = 45), ShareMake.Job("s2", spec))))
        assertEquals(listOf(WorkState.WORKING, WorkState.WAITING), rows.map { it.state })
        assertEquals("Sermon opening, to share", rows[0].name)
        assertEquals(45, rows[0].percent)
        assertTrue(rows.all { it.cancel && it.kind == WorkKind.SHARE })
    }
}
