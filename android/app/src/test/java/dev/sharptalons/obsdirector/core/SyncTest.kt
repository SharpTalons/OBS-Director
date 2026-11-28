package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTest {
    private fun ready(sha: String = "aa", bytes: Long = 1000, wanted: Boolean = true) =
        Sync.Event.Catalog("ready", wanted, false, bytes, sha, "tok", 4470, 1, true)

    @Test fun contentRangeIsRead() {
        assertEquals(Triple(100L, 199L, 500L), Http.parseContentRange("bytes 100-199/500"))
        assertEquals(Triple(-1L, -1L, 500L), Http.parseContentRange("bytes */500"))
        assertNull(Http.parseContentRange("items 1-2/3"))
        assertNull(Http.parseContentRange(null))
    }

    @Test fun resumeOnlyFromWhereWeAsked() {
        assertEquals(400L, Http.resumeAt(206, "bytes 400-999/1000", 400))
        assertNull(Http.resumeAt(206, "bytes 0-999/1000", 400)) // not what we asked for
        assertEquals(0L, Http.resumeAt(200, null, 400)) // a whole new file: start over
        assertNull(Http.resumeAt(404, null, 0))
    }

    @Test fun markedThenReadyThenFetchedThenVerified() {
        var s = ObsRecordingSync("a.mkv")
        s = Sync.reduce(s, Sync.Event.Mark); assertEquals(Sync.WANTED, s.state)
        s = Sync.reduce(s, Sync.Event.Catalog("making", true, false, 0, "", "", 4470, 0, false)); assertEquals(Sync.WAITING_PC, s.state)
        assertFalse(Sync.fetchable(s))
        s = Sync.reduce(s, ready()); assertEquals(Sync.WANTED, s.state); assertTrue(Sync.fetchable(s))
        s = Sync.reduce(s, Sync.Event.Fetching(400, 1000)); assertEquals(Sync.FETCHING, s.state)
        s = Sync.reduce(s, Sync.Event.Fetched); assertEquals(Sync.VERIFYING, s.state)
        s = Sync.reduce(s, Sync.Event.Verified(true, "/x.m4a")); assertEquals(Sync.SYNCED, s.state); assertEquals(1000L, s.bytesDone)
    }

    @Test fun aRestartMidFetchCarriesOn() {
        var s = Sync.reduce(Sync.reduce(ObsRecordingSync("a"), Sync.Event.Mark), ready())
        s = Sync.reduce(s, Sync.Event.Fetching(500, 1000))
        s = Sync.reduce(s, Sync.Event.Restart)
        assertEquals(Sync.FETCHING, s.state); assertEquals(500L, s.bytesDone)
        // the catalog again after reconnecting doesn't throw the progress away
        s = Sync.reduce(s, ready())
        assertEquals(Sync.FETCHING, s.state); assertEquals(500L, s.bytesDone)
        // a restart while checking goes back to fetching (the .part is checked again)
        assertEquals(Sync.FETCHING, Sync.reduce(s.copy(state = Sync.VERIFYING), Sync.Event.Restart).state)
    }

    @Test fun aCopyMadeAgainStartsOver() {
        var s = Sync.reduce(Sync.reduce(ObsRecordingSync("a"), Sync.Event.Mark), ready("aa"))
        s = Sync.reduce(s, Sync.Event.Fetching(500, 1000))
        s = Sync.reduce(s, ready("bb", 2000))
        assertEquals(Sync.WANTED, s.state); assertEquals(0L, s.bytesDone); assertEquals("bb", s.sha256); assertEquals(2000L, s.bytesTotal)
    }

    @Test fun thePcDeletingItsCopy() {
        var s = Sync.reduce(Sync.reduce(ObsRecordingSync("a"), Sync.Event.Mark), ready())
        s = Sync.reduce(s, Sync.Event.Catalog("deleted", true, false, 0, "", "", 4470, 0, false))
        assertEquals(Sync.GONE, s.state)
        // once here, a copy stays synced whatever the PC does after
        val synced = ObsRecordingSync("a", state = Sync.SYNCED)
        assertEquals(Sync.SYNCED, Sync.reduce(synced, Sync.Event.Catalog("deleted", true, true, 0, "", "", 4470, 0, false)).state)
        // not marked here: nothing to say
        assertEquals(Sync.NONE, Sync.reduce(ObsRecordingSync("b"), Sync.Event.Catalog("deleted", false, false, 0, "", "", 4470, 0, false)).state)
    }

    @Test fun aFailedCheckTriesAgainOnce() {
        var s = Sync.reduce(Sync.reduce(ObsRecordingSync("a"), Sync.Event.Mark), ready())
        s = Sync.reduce(s, Sync.Event.Verified(false, ""))
        assertEquals(Sync.WANTED, s.state); assertEquals("verify_failed", s.error); assertEquals(0L, s.bytesDone)
    }

    @Test fun unmarkedNotFetched() {
        val s = Sync.reduce(ObsRecordingSync("a"), ready(wanted = false))
        assertEquals(Sync.NONE, s.state)
        assertFalse(Sync.fetchable(s))
    }
}
