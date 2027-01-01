package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Recording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where the "Playing" key goes. */
class PlayingAtTest {
    private val entry = Recording("session-1", 0, session = true, obs = listOf(ObsSpan("a.mkv", 0, 300_000, 0)),
        clips = listOf(Clip("c", 10_000, 40_000, number = 5)))
    private val own = Recording("session-2", 400_000_000, session = true, segments = listOf(dev.sharptalons.obsdirector.core.AudioSeg("s.m4a", 0, 100_000)), clips = listOf(Clip("d", 0, 30_000, number = 6)))
    private val lists = listSessions(listOf(entry, own), listOf(ObsRecording("a.mkv", 0, 300_000, false)), emptyMap(), "Me")
    private fun at(key: String?, video: String? = null) = playingAt(key, video, lists.first, lists.second)

    @Test fun `a clip, by its sound or its video`() {
        assertEquals(PlayingAt("a.mkv", "session-1|c", "Clip 5"), at("session-1:c"))
        assertEquals(at("session-1:c"), at(null, "session-1:c"))
        // sound goes before an open video
        assertEquals("Clip 6", at("session-2:d", "session-1:c")!!.name)
    }

    @Test fun `a whole session's sound goes to its heading`() {
        assertEquals("a.mkv" to null, at("aac:a.mkv")!!.let { it.session to it.clip })
        assertEquals("session-2" to null, at("session:session-2")!!.let { it.session to it.clip })
    }

    @Test fun `what is gone, or nothing playing, has no key`() {
        assertNull(at("session-1:gone"))
        assertNull(at("tighten"))
        assertNull(at(null))
    }
}
