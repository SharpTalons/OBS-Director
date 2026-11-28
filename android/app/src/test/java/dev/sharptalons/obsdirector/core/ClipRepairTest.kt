package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipRepairTest {
    private val synced = mapOf(
        "a.mkv" to ObsRecordingSync("a.mkv", state = Sync.SYNCED, trackMatchesLive = true, localPath = "/aac/a.m4a"),
        "b.mkv" to ObsRecordingSync("b.mkv", state = Sync.SYNCED, trackMatchesLive = false, localPath = "/aac/b.m4a"),
    )
    // OBS recorded a.mkv from session 10 s to 70 s, paused 70-80 s, then again 80-100 s (file 60 s on)
    private val rec = Recording("s", 0, session = true, obs = listOf(
        ObsSpan("a.mkv", 10_000, 70_000, 0, alignMs = 42.0),
        ObsSpan("a.mkv", 80_000, 100_000, 60_000, alignMs = 42.0),
        ObsSpan("b.mkv", 200_000, 260_000, 0, alignMs = 10.0),
        ObsSpan("c.mkv", 300_000, 360_000, 0, alignMs = 0.0),
    ), sessionGaps = listOf(Gap(30_000, 200), Gap(95_000, 50)))
    private val sources = ClipRepair.sources(rec, synced)

    private fun clip(a: Long, b: Long) = Clip("x", a, b)

    @Test fun onlyLinedUpTrack1CopiesCount() {
        assertEquals(2, sources.size) // b is another track, c isn't synced
        assertTrue(sources.all { it.span.file == "a.mkv" })
        val failed = rec.copy(obs = rec.obs.map { it.copy(alignFailed = true) })
        assertTrue(ClipRepair.sources(failed, synced).isEmpty())
        val unaligned = rec.copy(obs = rec.obs.map { it.copy(alignMs = null) })
        assertTrue(ClipRepair.sources(unaligned, synced).isEmpty())
    }

    @Test fun choppyClipsQualify() {
        assertTrue(ClipRepair.qualifies(clip(25_000, 35_000), rec, sources, everyClip = false)) // gap inside
        assertTrue(ClipRepair.qualifies(clip(30_300, 40_000), rec, sources, everyClip = false)) // gap within 0.5 s before
        assertFalse(ClipRepair.qualifies(clip(40_000, 50_000), rec, sources, everyClip = false)) // clean
        assertTrue(ClipRepair.qualifies(clip(40_000, 50_000), rec, sources, everyClip = true)) // every clip
        assertFalse(ClipRepair.qualifies(clip(110_000, 120_000), rec, sources, everyClip = true)) // outside the recording
        assertTrue(ClipRepair.qualifies(clip(90_000, 96_000), rec, sources, everyClip = false)) // after the pause
    }

    @Test fun dropoutsAreMeasuredInsideTheClip() {
        assertEquals(200L, ClipRepair.dropoutMs(clip(25_000, 35_000), rec))
        assertEquals(100L, ClipRepair.dropoutMs(clip(30_100, 35_000), rec))
    }

    @Test fun aClipStartingBeforeOBSIsLiveThenOBS() {
        val parts = ClipRepair.plan(5_000, 20_000, sources)
        assertEquals(2, parts.size)
        assertEquals(ClipRepair.Part(5_000, 10_000), parts[0])
        assertTrue(parts[1].obs)
        assertEquals(10_000L, parts[1].fromMs); assertEquals(20_000L, parts[1].toMs)
        assertEquals(42.0, parts[1].fileMs, 0.001) // file time 0 + alignment
    }

    @Test fun acrossAPauseItIsObsLiveObs() {
        val parts = ClipRepair.plan(65_000, 85_000, sources)
        assertEquals(listOf(true, false, true), parts.map { it.obs })
        assertEquals(listOf(65_000L, 70_000L, 80_000L), parts.map { it.fromMs })
        assertEquals(listOf(70_000L, 80_000L, 85_000L), parts.map { it.toMs })
        assertEquals(55_042.0, parts[0].fileMs, 0.001)
        assertEquals(60_042.0, parts[2].fileMs, 0.001) // the second span starts 60 s into the file
    }

    @Test fun outsideAnyRecordingItIsAllLive() {
        assertEquals(listOf(ClipRepair.Part(105_000, 110_000)), ClipRepair.plan(105_000, 110_000, sources))
    }
}
