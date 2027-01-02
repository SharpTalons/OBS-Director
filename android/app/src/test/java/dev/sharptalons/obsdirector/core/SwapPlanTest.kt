package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SwapPlan.Part
import dev.sharptalons.obsdirector.core.SwapPlan.Stretch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwapPlanTest {
    private val hour = 3_600_000L
    private fun session(vararg spans: ObsSpan, length: Long = 600_000, gaps: List<Gap> = emptyList()) =
        Recording("s", 0, durationMs = length, session = true, obs = spans.toList(), segments = listOf(AudioSeg("s-000.aac", 0, length)), sessionGaps = gaps)

    /** every span lined up [align] ms late */
    private fun plan(r: Recording, align: Double = 40.0, lengths: Map<String, Long> = r.obs.associate { it.file to hour }) =
        SwapPlan.plan(r, r.obs.indices.associateWith { listOf(Stretch(r.obs[it].fromMs, r.obs[it].toMs, align)) }, lengths)

    @Test fun aLongTimeAwayIsFilledInWhole() {
        // 40 minutes away inside one recording, counted by the session's clock
        val r = session(ObsSpan("a.mkv", 0, 200_000, 0), ObsSpan("a.mkv", 2_600_000, 2_700_000, 2_600_000), length = 2_700_000)
            .copy(away = listOf(Gap(200_000, 2_400_000)))
        val p = plan(r)
        assertEquals(listOf(Part(0, 2_700_000, "a.mkv", 40)), p.parts)
        assertEquals(2_700_000L, p.durationMs)
        // and an older session's, whose clock stood still
        val old = session(ObsSpan("a.mkv", 0, 200_000, 0), ObsSpan("a.mkv", 200_000, 300_000, 2_600_000), length = 300_000)
        assertEquals(2_700_000L, plan(old).durationMs)
    }

    @Test fun obsStartingLaterAndStoppingEarlierLeavesThePhonesSoundAroundIt() {
        val r = session(ObsSpan("a.mkv", 100_000, 400_000, 0), gaps = listOf(Gap(50_000, 100), Gap(150_000, 200)))
        val p = plan(r)
        assertEquals(listOf(Part(0, 100_000, "", 0), Part(100_000, 400_000, "a.mkv", 40), Part(400_000, 600_000, "", 400_000)), p.parts)
        assertEquals(600_000L, p.durationMs)
        assertEquals(listOf(Gap(50_000, 100)), p.gaps)
        val s = p.obs.single()
        assertTrue(s.swapped)
        // the same moment of the recording, to the millisecond
        assertEquals(40L, s.obsStartMs)
    }

    @Test fun whatObsRecordedBeforeAndAfterTheSessionIsLeftOut() {
        val r = session(ObsSpan("a.mkv", 0, 600_000, 200_000))
        val p = plan(r, lengths = mapOf("a.mkv" to 2 * hour))
        assertEquals(listOf(Part(0, 600_000, "a.mkv", 200_040)), p.parts)
        assertEquals(600_000L, p.durationMs)
    }

    @Test fun twoRecordingsAndAPauseAllGoIn() {
        val r = session(ObsSpan("a.mkv", 10_000, 100_000, 0), ObsSpan("a.mkv", 130_000, 200_000, 90_000), ObsSpan("b.mkv", 300_000, 400_000, 0))
        val p = plan(r)
        assertEquals(listOf("", "a.mkv", "", "a.mkv", "", "b.mkv", ""), p.parts.map { it.file })
        // a pause isn't lost time
        assertTrue(p.fills.isEmpty())
        assertEquals(3, p.obs.size)
    }

    @Test fun minutesLostInADropAreFilledInAndEverythingAfterMovesAlong() {
        // the session stood still for 2 minutes while the recording went on
        val r = session(ObsSpan("a.mkv", 0, 200_000, 0), ObsSpan("a.mkv", 200_000, 500_000, 320_000), length = 500_000, gaps = listOf(Gap(300_000, 50)))
        val p = plan(r)
        assertEquals(listOf(Gap(200_000, 120_000)), p.filled())
        assertEquals(620_000L, p.durationMs)
        assertEquals(listOf(Part(0, 620_000, "a.mkv", 40)), p.parts)
        val s = p.obs.single()
        assertEquals(0L to 620_000L, s.fromMs to s.toMs)
        assertEquals(100_000L, p.start(100_000))
        assertEquals(320_000L, p.start(200_000)) // starts after the lost minutes
        assertEquals(200_000L, p.end(200_000)) // ended before them
        assertEquals(420_000L, p.start(300_000))
        val over = SwapPlan.clip(Clip("x", 190_000, 210_000), p)
        assertEquals(190_000L to 330_000L, over.startMs to over.endMs)
    }

    @Test fun aDropWhileObsWasntRecordingStaysAsItWas() {
        // paused through the drop: the file's time didn't run ahead
        val paused = plan(session(ObsSpan("a.mkv", 0, 200_000, 0), ObsSpan("a.mkv", 200_000, 500_000, 200_100), length = 500_000))
        assertTrue(paused.fills.isEmpty())
        // another file after it
        val other = plan(session(ObsSpan("a.mkv", 0, 200_000, 0), ObsSpan("b.mkv", 200_000, 500_000, 120_000), length = 500_000))
        assertTrue(other.fills.isEmpty())
        // the copy ends before the far side of it
        val short = plan(session(ObsSpan("a.mkv", 0, 200_000, 0), ObsSpan("a.mkv", 200_000, 500_000, 320_000), length = 500_000), lengths = mapOf("a.mkv" to 250_000L))
        assertTrue(short.fills.isEmpty())
    }

    @Test fun oneRecordingOverTwoSessionsGivesEachItsOwnPart() {
        val first = plan(session(ObsSpan("a.mkv", 300_000, 600_000, 0)), lengths = mapOf("a.mkv" to 900_000L))
        val second = plan(session(ObsSpan("a.mkv", 0, 400_000, 500_000)), lengths = mapOf("a.mkv" to 900_000L))
        assertEquals(40L, first.parts.last().sourceMs)
        assertEquals(500_040L, second.parts.first().sourceMs)
    }

    @Test fun whereTheCopyEndsEarlyThePhonesSoundStays() {
        val p = plan(session(ObsSpan("a.mkv", 0, 600_000, 0)), lengths = mapOf("a.mkv" to 500_040L))
        assertEquals(listOf(Part(0, 500_000, "a.mkv", 40), Part(500_000, 600_000, "", 500_000)), p.parts)
        assertEquals(listOf(true, false), p.obs.map { it.swapped })
    }

    @Test fun anOffsetThatChangesGivesEachStretchItsOwn() {
        val r = session(ObsSpan("a.mkv", 0, 600_000, 0))
        val p = SwapPlan.plan(r, mapOf(0 to listOf(Stretch(0, 300_000, 40.0), Stretch(300_000, 600_000, 100.0))), mapOf("a.mkv" to hour))
        assertEquals(listOf(Part(0, 300_000, "a.mkv", 40), Part(300_000, 600_000, "a.mkv", 300_100)), p.parts)
        assertEquals(listOf(40L, 100L), p.obs.map { it.obsStartMs - it.fileStartMs + (it.fileStartMs - it.fromMs) })
    }

    @Test fun aStretchThatCouldntBeLinedUpOnlyMoves() {
        val r = session(ObsSpan("a.mkv", 0, 200_000, 0), ObsSpan("a.mkv", 200_000, 300_000, 320_000), ObsSpan("b.mkv", 350_000, 400_000, 0), length = 500_000)
        val p = SwapPlan.plan(r, mapOf(0 to listOf(Stretch(0, 200_000, 40.0)), 1 to listOf(Stretch(200_000, 300_000, 40.0))), mapOf("a.mkv" to hour))
        val b = p.obs.last()
        assertEquals(470_000L to 520_000L, b.fromMs to b.toMs)
        assertFalse(b.swapped)
    }

    @Test fun clipsKeepRepairedSoundUnlessMinutesGoIntoIt() {
        val r = session(ObsSpan("a.mkv", 0, 200_000, 0), ObsSpan("a.mkv", 200_000, 500_000, 320_000), length = 500_000)
        val p = plan(r)
        fun clip(a: Long, b: Long) = Clip("x", a, b, audioSource = "obs", repairedFile = "x.m4a", repairedFromMs = a - 10_000, repairedToMs = b + 10_000,
            ownFile = "o.m4a", ownFromMs = a - 10_000, ownToMs = b + 10_000)
        val after = SwapPlan.clip(clip(300_000, 310_000), p)
        assertEquals("x.m4a", after.repairedFile)
        assertEquals(410_000L, after.repairedFromMs)
        // its own copy is the phone's old sound: cut again
        assertEquals(after.ownFromMs, after.ownToMs)
        val across = SwapPlan.clip(clip(195_000, 205_000), p)
        assertEquals("", across.repairedFile)
        assertEquals("live", across.audioSource)
        // one a rescue put back keeps its copy, which is all there is of it
        val rescued = SwapPlan.clip(clip(300_000, 310_000).copy(rebuilt = true), p)
        assertEquals(30_000L, rescued.ownToMs - rescued.ownFromMs)
    }

    @Test fun aClipFromAnOlderListIsMovedPastTheFilledMinutes() {
        val fills = listOf(Gap(200_000, 120_000))
        assertEquals(Clip("x", 100_000, 110_000, createdAt = 1), SwapPlan.later(Clip("x", 100_000, 110_000, createdAt = 1), fills))
        val c = SwapPlan.later(Clip("x", 250_000, 260_000, ownFile = "o", ownFromMs = 240_000, ownToMs = 270_000), fills)
        assertEquals(370_000L to 380_000L, c.startMs to c.endMs)
        assertEquals(360_000L, c.ownFromMs)
    }
}
