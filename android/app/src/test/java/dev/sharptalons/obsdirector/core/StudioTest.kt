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

    @Test
    fun songLowersWhileSomeoneSpeaks() {
        // 2 s of quiet, 2 s of speech, 3 s of quiet (one peak per 10 ms)
        val peaks = FloatArray(700) { if (it in 200 until 400) 0.6f else 0.005f }
        val d = StudioExport.duckCurve(peaks)
        assertEquals(1f, d[50], 0.001f)                       // quiet: the song at its own volume
        assertEquals(StudioExport.DUCKED, d[300], 0.001f)     // speech: lowered
        assertTrue(d[180] < 1f)                               // it starts going down just before the words
        assertEquals(1f, d[690], 0.001f)                      // and is back up a while after them
        // all quiet: never lowered
        assertTrue(StudioExport.duckCurve(FloatArray(300) { 0.001f }).all { it == 1f })
    }

    @Test
    fun songFadesInAndOut() {
        val m = StudioExport.Music("file:///song.mp3", "song", lengthMs = 120_000, volume = 0.5f, duck = false)
        assertEquals(0f, StudioExport.musicGain(m, FloatArray(0), 0, 60_000), 0.001f)
        assertEquals(0.5f, StudioExport.musicGain(m, FloatArray(0), 30_000, 60_000), 0.001f)
        assertEquals(0f, StudioExport.musicGain(m, FloatArray(0), 60_000, 60_000), 0.001f)
        // a song shorter than the video fades out where it ends
        val short = m.copy(lengthMs = 20_000)
        assertEquals(0f, StudioExport.musicGain(short, FloatArray(0), 20_000, 60_000), 0.001f)
        // no fades: the same all through
        assertEquals(0.5f, StudioExport.musicGain(m.copy(fade = false), FloatArray(0), 0, 60_000), 0.001f)
    }

    @Test
    fun fileNames() {
        assertEquals("Opening of the sermon 19 Dec", StudioExport.fileName("  Opening of the sermon 19 Dec "))
        assertEquals("a b c", StudioExport.fileName("a/b:c"))
        assertEquals("Clip Studio video", StudioExport.fileName(" ?* "))
        assertEquals("Song", StudioExport.untaken("Song", setOf("other.mp4")))
        assertEquals("Song (2)", StudioExport.untaken("Song", setOf("song.mp4")))
        assertEquals("Song (3)", StudioExport.untaken("Song", setOf("song.mp4", "song (2).mp4")))
    }

    @Test
    fun timeFrameInsideAClipWithACutOut() {
        // 0-30 s, with 10-20 s cut out: 20 s kept
        val c = Clip("x", 0, 30_000, skips = listOf(Skip(10_000, 20_000)))
        assertEquals(5_000L, StudioExport.keptToTime(c, 5_000))
        assertEquals(25_000L, StudioExport.keptToTime(c, 15_000))
        assertEquals(29_999L, StudioExport.keptToTime(c, 50_000))
        assertEquals(listOf(2_500L, 7_500L, 22_500L, 27_500L), StudioExport.moments(c, 0, 20_000, 4))
    }

    @Test
    fun whatsAppSizeIsSmaller() {
        for (s in StudioExport.Shape.entries) {
            assertTrue(StudioExport.estimateBytes(60_000, s, true) < StudioExport.estimateBytes(60_000, s, false) / 3)
            assertTrue(s.size(true).w <= 1280 && s.size(true).h <= 1280)
        }
        assertEquals(9f / 16f, StudioExport.Shape.TALL.ratio, 0.001f)
    }
}
