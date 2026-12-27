package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import dev.sharptalons.obsdirector.ui.madeOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Track subject over a project: what is kept, what is looked through, the path through parts, and what is shown. */
class SubjectPlanTest {
    private val tall = 9.0 / 16
    private fun person(cx: Double, h: Double = 0.6) = Box(cx - h * 0.1, 0.3, h * 0.2, h, 0.9)
    private fun known(ms: Long, covered: List<LongRange> = listOf(0L..ms), who: (Long) -> List<Box>) =
        SubjectPlan.Known(1920, 1080, (0L..ms step 200).filter { t -> covered.any { t in it } }.map { Look(it, who(it)) }, covered)
    private fun part(from: Long, to: Long, path: String = "/a.mp4") = VideoPart(path, from, to, from)

    /** a person who walks from the left edge to the right one */
    private fun walking(t: Long) = 0.06 + 0.88 * ((t - 1000).toDouble() / 8000).coerceIn(0.0, 1.0)

    @Test fun trackingIsKeptWithTheProjectAndIsOneUndoStep() {
        val old = StudioProjects.json.decodeFromString<StudioProject>("""{"key":"k","kind":"video"}""")
        assertFalse("older projects: off", old.track); assertTrue(old.follows.isEmpty())
        val p = StudioProject("k", StudioProject.VIDEO, track = true, follows = listOf(FollowTap("/a.mp4", 0, 400, 0.2, 0.5)))
        assertEquals(p, StudioProjects.json.decodeFromString<StudioProject>(StudioProjects.json.encodeToString(StudioProject.serializer(), p)))
        val ed = StudioEditor(StudioProject("k", StudioProject.VIDEO))
        ed.edit { copy(track = true) }
        assertTrue(ed.canUndo); ed.undo(); assertFalse(ed.project.track); ed.redo(); assertTrue(ed.project.track)
        ed.trackOff()
        assertFalse(ed.project.track)
        ed.undo()
        assertFalse("going off by itself was no step", ed.project.track); assertFalse(ed.canUndo)
        // the phone's video is another with tracking; without, the mark is as it always was
        assertNotEquals(madeOf(p.copy(track = false)), madeOf(p))
        assertEquals(madeOf(p.copy(track = false, follows = emptyList())), madeOf(p.copy(track = false)))
        // a video's plain copy takes the chosen people with it
        val moved = repointed(p.copy(parts = listOf(part(0, 1000))), "/a.mp4", "/o.mp4")
        assertEquals("/o.mp4", moved.follows.single().path)
    }

    @Test fun thereIsSomethingToFollowOnlyWhereThePictureIsCut() {
        val p = StudioProject("k", StudioProject.VIDEO, shape = StudioExport.Shape.TALL)
        assertEquals(tall, SubjectPlan.canvas(p)!!, 1e-6)
        assertNull("as filmed", SubjectPlan.canvas(p.copy(shape = null)))
        assertNull("Fit", SubjectPlan.canvas(p.copy(fill = false)))
        assertNull("a sound project", SubjectPlan.canvas(p.copy(kind = StudioProject.SOUND)))
        assertTrue(SubjectPlan.cuts(1920, 1080, tall))
        assertFalse("as wide as the video", SubjectPlan.cuts(1920, 1080, 16.0 / 9))
        assertTrue("wider than the video: up and down", SubjectPlan.cuts(1440, 1080, 16.0 / 9))
    }

    @Test fun onlyWhatThePartsUseIsLookedThrough() {
        val parts = listOf(part(10_000, 14_000), part(14_000, 20_000), part(60_000, 62_000), part(0, 3_000, "/b.mp4"), VideoPart("", 0, 5_000))
        assertEquals(mapOf("/a.mp4" to listOf(9_500L..20_500L, 59_500L..62_500L), "/b.mp4" to listOf(0L..3_500L)), SubjectPlan.needs(parts))
        val some = mapOf("/a.mp4" to known(70_000, listOf(9_000L..30_000L, 59_000L..63_000L)) { emptyList() })
        assertFalse(SubjectPlan.ready(parts, some))
        assertTrue(SubjectPlan.ready(parts.take(3), some))
        assertFalse(SubjectPlan.anyone(parts.take(3), some))
    }

    /** As the export cuts each frame: the figure is inside at every one of them; cut from the middle it goes out. */
    @Test fun aFigureWalkingFromEdgeToEdgeStaysInEveryFrame() {
        val k = known(10_000) { listOf(person(walking(it))) }
        val track = SubjectPlan.track(k, tall, emptyList())
        var outWithout = 0
        for (f in 0..300) {
            val t = f * 1000L / 30
            val cx = walking(t)
            // the frame transform's own numbers: where the picture's points land, -1..1
            val (dx, _, sx, _) = SubjectTrack.frameTransform(track.path.cropW, track.path.cropH, track.path.x(t), track.path.y(t)).toList()
            fun across(x: Double) = (x * 2 - 1 + dx) * sx
            assertTrue("in at $t", across(cx - 0.05) >= -1.0 && across(cx + 0.05) <= 1.0)
            if (abs(cx - 0.5) + 0.05 > track.path.cropW / 2) outWithout++
        }
        assertTrue("cut from the middle they are out for much of it: $outWithout", outWithout > 150)
    }

    @Test fun thePathRunsOnThroughAdjacentPartsAndHoldsWhereNothingIsKnownYet() {
        val k = known(10_000) { listOf(person(walking(it))) }
        val t = SubjectPlan.track(k, tall, emptyList())
        // split at 5 s: the same file and time on both sides
        assertEquals(t.path.x(4_999), t.path.x(5_000), 0.002)
        val half = SubjectPlan.track(known(10_000, listOf(0L..4_000L)) { listOf(person(walking(it))) }, tall, emptyList())
        assertEquals("as far as it knows, then where they were", half.path.x(4_000), half.path.x(8_000), 0.05)
        assertEquals(SubjectPlan.Mark(false, null), SubjectPlan.mark(half, 8_000))
    }

    @Test fun whatIsShownOnThePictureAndTheTimeline() {
        val k = known(20_000) { if (it in 6_000..12_000) emptyList() else listOf(person(0.3)) }
        val t = SubjectPlan.track(k, tall, emptyList())
        val seen = SubjectPlan.mark(t, 3_000)
        assertFalse(seen.lost)
        val box = seen.box!!
        assertTrue("round the person, within the frame: $box", box.x > 0.1 && box.x + box.w < 0.9 && box.y > 0.2)
        assertEquals(SubjectPlan.Mark(true, null), SubjectPlan.mark(t, 9_000))
        assertEquals("nothing known", SubjectPlan.Mark(false, null), SubjectPlan.mark(null, 9_000))
        // on the project's time: a part from 2 s, and another of the same file after it
        val spans = SubjectPlan.lostSpans(listOf(part(2_000, 8_000), part(10_000, 14_000))) { t }
        assertEquals(2, spans.size)
        assertTrue(spans[0].first in 3_700..4_100 && spans[0].last == 6_000L)
        assertTrue(spans[1].first == 6_000L && spans[1].last in 8_000..8_300)
    }

    @Test fun aTapOnAnotherPersonFollowsThemFromThatPartOn() {
        val k = known(20_000) { listOf(person(0.25, 0.6), person(0.75, 0.4)) }
        val t = SubjectPlan.track(k, tall, emptyList())
        assertEquals("the bigger one first", 0.25, t.path.x(10_000), 0.05)
        val second = part(8_000, 20_000)
        // the one followed, and empty wall: nothing changes
        val frame = { x: Double -> (x - (t.path.x(9_000) - t.path.cropW / 2)) / t.path.cropW }
        assertNull(SubjectPlan.tapped(k, t, second, 9_000, frame(0.25), 0.5))
        assertNull(SubjectPlan.tapped(k, t, second, 9_000, 0.95, 0.05))
        // the other one isn't in the frame here: with a wider frame it is
        val wide = SubjectPlan.track(k, 1.0, emptyList())
        val at = (0.75 - (wide.path.x(9_000) - wide.path.cropW / 2)) / wide.path.cropW
        val other = SubjectPlan.tapped(k, wide, second, 9_000, at.coerceAtMost(0.999), 0.5)
        val tap = other ?: FollowTap(second.path, second.fromMs, 9_000, 0.75, 0.5)
        assertNotNull(tap)
        val then = SubjectPlan.track(k, tall, listOf(tap))
        assertEquals("before that part: as before", 0.25, then.path.x(4_000), 0.05)
        assertEquals("from it on: the other", 0.75, then.path.x(12_000), 0.05)
        // and the crop goes over, it doesn't jump
        for (ms in 6_000L..10_000L step 33) assertTrue("at $ms", abs(then.path.x(ms + 33) - then.path.x(ms)) < 0.08)
        assertEquals("a later choice takes the earlier one's place", listOf(tap.copy(fromMs = 2_000)), SubjectPlan.followed(listOf(tap), tap.copy(fromMs = 2_000)))
    }

    /** A still picture standing in where OBS wasn't recording isn't looked through, and says nothing about it. */
    @Test fun stillPicturesAreLeftOut() {
        val parts = listOf(VideoPart("/a.mp4", 0, 4_000, 0), VideoPart("/still.mp4", 0, 3_000, still = true))
        assertEquals(setOf("/a.mp4"), SubjectPlan.needs(parts).keys)
        val nobody = SubjectPlan.track(SubjectPlan.Known(1920, 1080, listOf(Look(0, emptyList())), listOf(0L..9_000L)), 0.5625, emptyList())
        assertEquals(listOf(0L..4_000L), SubjectPlan.lostSpans(parts) { nobody })
        // only stills: nothing to look for, and so nothing to report
        assertTrue(SubjectPlan.anyone(parts.drop(1), emptyMap()))
    }
}

private operator fun <T> List<T>.component4() = this[3]
