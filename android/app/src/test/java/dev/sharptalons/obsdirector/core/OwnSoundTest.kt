package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.ClipPlaylist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OwnSoundTest {
    private val dir = File("/s")
    private fun items(vararg recs: Recording, missing: Set<String> = emptySet()) =
        ownSound(recs.toList(), "a.mkv", dir) { it.name !in missing }.map { listOf(it.file.name, it.fileFromMs, it.fileToMs, it.atMs) }
    private fun entry(spans: List<ObsSpan>, vararg segs: AudioSeg, id: String = "s") = Recording(id, 0, session = true, obs = spans, segments = segs.toList())

    @Test fun aPieceThatBeganBeforeTheRecording() {
        val r = entry(listOf(ObsSpan("a.mkv", 40_000, 100_000, 0)), AudioSeg("1", 0, 60_000), AudioSeg("2", 60_000, 120_000))
        assertEquals(listOf(listOf("1", 40_000L, 60_000L, 0L), listOf("2", 0L, 40_000L, 20_000L)), items(r))
    }

    @Test fun aPauseMakesOnePieceServeTwice() {
        val r = entry(listOf(ObsSpan("a.mkv", 0, 20_000, 0), ObsSpan("a.mkv", 30_000, 50_000, 20_000)), AudioSeg("1", 0, 60_000))
        assertEquals(listOf(listOf("1", 0L, 20_000L, 0L), listOf("1", 30_000L, 50_000L, 20_000L)), items(r))
    }

    @Test fun timeNotConnectedIsAHoleAndMissingFilesAreLeftOut() {
        val r = entry(listOf(ObsSpan("a.mkv", 0, 30_000, 0), ObsSpan("a.mkv", 30_000, 60_000, 100_000), ObsSpan("b.mkv", 60_000, 90_000, 0)),
            AudioSeg("1", 0, 30_000), AudioSeg("2", 30_000, 60_000), AudioSeg("3", 60_000, 90_000))
        assertEquals(listOf(listOf("1", 0L, 30_000L, 0L), listOf("2", 0L, 30_000L, 100_000L)), items(r))
        assertEquals(listOf(listOf("2", 0L, 30_000L, 100_000L)), items(r, missing = setOf("1")))
        val list = ownSound(listOf(r), "a.mkv", dir) { true }
        assertEquals("a time in the hole goes to the next piece", 1 to 0L, ClipPlaylist.place(list, 50_000))
        assertEquals(1 to 5_000L, ClipPlaylist.place(list, 105_000))
        assertEquals(1 to 30_000L, ClipPlaylist.place(list, 500_000))
        assertTrue(coversHalf(list, 120_000)); assertFalse(coversHalf(list, 120_001)); assertFalse(coversHalf(list, 0))
    }

    @Test fun twoSessionsOfOneRecordingFollowOneAnotherWithoutOverlap() {
        val first = entry(listOf(ObsSpan("a.mkv", 0, 30_000, 0)), AudioSeg("1", 0, 30_000))
        val second = entry(listOf(ObsSpan("a.mkv", 0, 30_000, 25_000)), AudioSeg("2", 0, 30_000), id = "t")
        assertEquals(listOf(listOf("1", 0L, 30_000L, 0L), listOf("2", 5_000L, 30_000L, 30_000L)), items(second, first))
    }

    @Test fun lengthAsMeasuredElseAsReadElseAsSeen() {
        assertEquals(5L to false, pickLength(5, 6, 7))
        assertEquals(6L to false, pickLength(0, 6, 7))
        assertEquals(7L to true, pickLength(0, null, 7))
        assertEquals(0L to true, pickLength(0, null, 0))
    }
}
