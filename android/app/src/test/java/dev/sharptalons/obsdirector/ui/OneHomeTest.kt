package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipLists
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Recording
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A clip belongs to one OBS recording: the one holding the most of it. */
class OneHomeTest {
    private fun ids(r: Recording, file: String) = r.forObsFile(file).clips.map { it.id }

    private fun entry(vararg clips: Clip, spans: List<ObsSpan>) =
        Recording("session-1", 0, session = true, obs = spans, clips = clips.toList())

    private val two = listOf(ObsSpan("a.mkv", 0, 100_000, 0), ObsSpan("b.mkv", 110_000, 300_000, 0))

    @Test fun aClipAcrossTwoRecordingsIsInTheOneWithMostOfIt() {
        val r = entry(Clip("early", 40_000, 130_000), Clip("late", 90_000, 180_000), spans = two)
        assertEquals(listOf("early"), ids(r, "a.mkv"))
        assertEquals(listOf("late"), ids(r, "b.mkv"))
    }

    @Test fun aTieGoesToTheRecordingItStartsIn() {
        val r = entry(Clip("tie", 80_000, 130_000), spans = two)
        assertEquals(listOf("tie"), ids(r, "a.mkv"))
        assertEquals(emptyList<String>(), ids(r, "b.mkv"))
    }

    @Test fun aPausedRecordingCountsBothItsStretches() {
        // 15 s of a.mkv before the pause and 15 s after, 20 s of b.mkv: a.mkv holds the most
        val spans = listOf(ObsSpan("a.mkv", 0, 30_000, 0), ObsSpan("a.mkv", 40_000, 55_000, 30_000), ObsSpan("b.mkv", 60_000, 200_000, 0))
        val r = entry(Clip("c", 15_000, 80_000), spans = spans)
        assertEquals(listOf("c"), ids(r, "a.mkv"))
        assertEquals(emptyList<String>(), ids(r, "b.mkv"))
    }

    @Test fun threeRecordings() {
        val spans = listOf(ObsSpan("a.mkv", 0, 20_000, 0), ObsSpan("b.mkv", 25_000, 85_000, 0), ObsSpan("c.mkv", 90_000, 200_000, 0))
        val r = entry(Clip("c", 10_000, 120_000), spans = spans)
        assertEquals(listOf(emptyList(), listOf("c"), emptyList()), listOf("a.mkv", "b.mkv", "c.mkv").map { ids(r, it) })
    }

    @Test fun theRealCase() {
        val night = 19_158_000L; val morningAt = night + 6_000
        val thirteen = (1..13).map { Clip("n$it", it * 600_000L, it * 600_000L + 60_000, number = it) }
        val over = Clip("n14", night - 4_000, night - 4_000 + 115_000, number = 14)
        // the first moments of Morning were saved under Night's name, at its file time 0
        val r = entry(*(thirteen + over).toTypedArray(), spans = listOf(ObsSpan("Night.mkv", 0, night, 0),
            ObsSpan("Night.mkv", morningAt, morningAt + 400, 0), ObsSpan("Morning.mkv", morningAt + 400, morningAt + 200_000, 400)))
        val obs = listOf(ObsRecording("Night.mkv", 0, night, false), ObsRecording("Morning.mkv", morningAt, 200_000, false))
        val (sessions, loose) = listSessions(listOf(r), obs, emptyMap(), "Me")
        assertEquals((1..13).map { "n$it" }, sessions.first { it.id == "Night.mkv" }.clips.map { it.c.id })
        assertEquals(listOf("n14"), sessions.first { it.id == "Morning.mkv" }.clips.map { it.c.id })
        assertEquals(emptyList<ListClip>(), loose)
        assertEquals(13, ClipLists.of(listOf(r), "Night.mkv").size)
        assertEquals(listOf("n14"), ClipLists.of(listOf(r), "Morning.mkv").map { it.id })
    }

    @Test fun homeFileSaysTheSame() {
        val r = entry(spans = two)
        assertEquals("a.mkv", r.homeFile(Clip("tie", 80_000, 130_000)))
        assertEquals("b.mkv", r.homeFile(Clip("late", 90_000, 180_000)))
        assertNull(r.homeFile(Clip("hole", 101_000, 109_000)))
        // its part in the other one is still to be had, for a video made of it before
        assertEquals(90_000L to 100_000L, r.partIn("a.mkv", Clip("late", 90_000, 180_000))!!.let { it.startMs to it.endMs })
    }

    @Test fun aClipBegunInTheRecordingBeforeShowsItsOwnRecordingsTime() {
        val c = Clip("late", 90_000, 180_000)
        assertEquals("00:00:00", clipClock(entry(c, spans = two), c))
    }

    @Test fun aVideoUnderTheOtherRecordingIsStillFound() {
        val c = Clip("late", 90_000, 180_000)
        val r = entry(c, spans = two)
        assertEquals("b.mkv", videoFile(r, c, emptySet()))
        assertEquals("a.mkv", videoFile(r, c, setOf("a.mkv|late")))
        assertEquals("b.mkv", videoFile(r, c, setOf("a.mkv|late", "b.mkv|late")))
        val obs = listOf(ObsRecording("a.mkv", 0, 100_000, false), ObsRecording("b.mkv", 110_000, 190_000, false))
        val row = listSessions(listOf(r), obs, emptyMap(), "Me", videos = setOf("a.mkv|late")).first.first { it.id == "b.mkv" }.clips.single()
        assertEquals("b.mkv" to "a.mkv|late", row.file to row.videoKey)
    }
}
