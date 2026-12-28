package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Sound and video on the same word: times in a recording count the lining up, and a move of some ms isn't a change. */
class MovedTest {
    @Before fun clear() = Moved.clear()

    private val r = Recording("s", 0, session = true, obs = listOf(ObsSpan("a.mkv", 10_000, 70_000, 0, alignMs = 42.4)))
    private val old = r.copy(obs = r.obs.map { it.copy(alignMs = null) })
    private val clip = Clip("x", 20_000, 30_000, note = "n", skips = listOf(Skip(22_000, 23_000)))

    @Test fun timesInTheRecordingUseTheLiningUp() {
        assertEquals("a.mkv" to 10_042L, r.toObsFile(20_000))
        assertEquals(20_000L, r.fromObsFile("a.mkv", 10_042))
        assertNull(r.fromObsFile("a.mkv", 30))
        val part = r.partIn("a.mkv", clip)!!
        assertEquals(10_042L to 20_042L, part.startMs to part.endMs)
        assertEquals(listOf(Skip(12_042, 13_042)), part.skips)
        assertEquals(10_042L, r.copy(clips = listOf(clip)).forObsFile("a.mkv").clips.single().startMs)
        assertEquals(10_042L, ClipLists.of(listOf(r.copy(clips = listOf(clip))), "a.mkv").single().startMs)
        // and before it is known, as OBS said
        assertEquals("a.mkv" to 10_000L, old.toObsFile(20_000))
        // never before the recording's start
        val early = r.copy(obs = listOf(ObsSpan("a.mkv", 0, 9_000, 0, alignMs = -30.0)))
        assertEquals("a.mkv" to 0L, early.toObsFile(0))
    }

    private fun move() {
        Moved.record("a.mkv", "x", VideoQueue.cut(old.partIn("a.mkv", clip)!!), VideoQueue.cut(r.partIn("a.mkv", clip)!!))
    }
    private fun job(c: Clip) = VideoJob("j", "a.mkv", "x", 1, "n", "me", VideoQueue.signature(c), "done", 1.0, "", "", 0)

    @Test fun aVideoMadeBeforeIsNotOutOfDateNorCutAgain() {
        val was = old.partIn("a.mkv", clip)!!
        val now = r.partIn("a.mkv", clip)!!
        assertFalse(VideoQueue.sameCut(job(was), VideoQueue.cut(now)))
        move()
        assertTrue(VideoQueue.sameCut(job(was), VideoQueue.cut(now)))
        assertFalse(VideoQueue.changed(job(was), VideoQueue.signature(now)))
        // a real change still is one
        val trimmed = now.copy(endMs = now.endMs - 200)
        assertFalse(VideoQueue.sameCut(job(was), VideoQueue.cut(trimmed)))
        assertTrue(VideoQueue.changed(job(was), VideoQueue.signature(trimmed)))
        assertTrue(Moved.same("x", VideoQueue.cut(was), VideoQueue.cut(now)))
    }

    @Test fun aPhoneVideoMadeBeforeLooksUnchanged() {
        val was = old.partIn("a.mkv", clip)!!
        val v = PhoneVideo("a.mkv", "x", "j", "sig", "1080p", "/v.mp4", "", "v.mp4", 1, 1, 9_000, fromMs = was.startMs, toMs = was.endMs, skips = was.skips)
        val now = r.partIn("a.mkv", clip)!!
        assertFalse(VideoEdit.change(v, now, r, clip).none)
        move()
        assertTrue(VideoEdit.change(v, now, r, clip).none)
    }

    @Test fun aBigMoveIsAChange() {
        Moved.record("a.mkv", "x", "0,1000,", "0,2000,")
        assertFalse(Moved.same("x", "0,1000,", "0,2000,"))
        assertTrue(ClipLists.nearly("0,1000,|1|n|", "40,1040,|1|n|"))
        assertFalse(ClipLists.nearly("0,1000,|1|n|", "40,1040,|1|other|"))
        assertFalse(ClipLists.nearly("0,1000,|1|n|", "600,1600,|1|n|"))
    }

    @Test fun aCopyLetGoOfComesAgainOnlyWhenAsked() {
        val held = ObsRecordingSync("a.mkv", Sync.SYNCED, sha256 = "s", takenIn = true)
        assertEquals(held, Sync.reduce(held, Sync.Event.Catalog("ready", true, true, 10, "s", "t", 1, 1, true)))
        val asked = Sync.reduce(held, Sync.Event.Mark)
        assertEquals(Sync.WANTED to false, asked.state to asked.takenIn)
    }

    @Test fun aSessionsNewSoundIsNotAPieceOfIt() {
        assertEquals("session-20260101-100000" to 0, Rescue.piece("session-20260101-100000-1767261600000.m4a"))
        assertEquals("session-20260101-100000" to 3, Rescue.piece("session-20260101-100000-003.aac"))
    }
}
