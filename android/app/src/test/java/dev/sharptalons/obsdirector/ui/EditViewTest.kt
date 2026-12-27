package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Skip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The arithmetic behind Edit audio: what is shown, where it glides to, a new cut-out, where the labels sit. */
class EditViewTest {
    private val dur = 6_130_000L
    private fun span(v: LongRange) = v.last - v.first

    @Test fun theClipWithASmallMarginBothSides() {
        val v = EditView.fit(1_950_000, 4_210_000)
        assertEquals(0.09, (1_950_000 - v.first).toDouble() / span(v), 0.002)
        assertEquals(0.09, (v.last - 4_210_000).toDouble() / span(v), 0.002)
        // a tiny clip is still shown at least 4 s wide, in the middle
        val t = EditView.fit(1000, 2000)
        assertEquals(4000, span(t)); assertEquals(1500, (t.first + t.last) / 2)
    }

    @Test fun momentsAsAClockSaysThem() {
        assertEquals("0:42", hms(42_900)); assertEquals("12:05", hms(725_000)); assertEquals("1:04:32", hms(3_872_000)); assertEquals("0:00", hms(-5))
    }

    @Test fun aViewStaysByTheRecording() {
        val s = EditView.clamp(-500_000, 100_000, dur)
        assertEquals("a small margin before the start", -9_000, s.first); assertEquals(100_000, span(s))
        assertEquals(dur + 9_000, EditView.clamp(dur, 100_000, dur).last)
        assertEquals("never wider than the whole recording with its margins", span(EditView.whole(dur)), span(EditView.clamp(0, dur * 9, dur)))
        assertEquals("never narrower than 4 s", 4000, span(EditView.clamp(1000, 10, dur)))
    }

    @Test fun zoomKeepsTheMomentWhereItIs() {
        val v = 100_000L..300_000L
        val z = EditView.zoom(v, 0.5, 150_000, dur)
        assertEquals(100_000, span(z)); assertEquals("a quarter in, as before", 125_000, z.first)
        // a moment out of sight is brought to the middle
        val far = EditView.zoom(v, 0.5, 900_000, dur)
        assertEquals(900_000, (far.first + far.last) / 2)
    }

    @Test fun whereTheViewGlides() {
        val f = EditView.fine(1_950_000, dur)
        assertEquals(20_000, span(f)); assertEquals(1_950_000, (f.first + f.last) / 2)
        val c = EditView.cut(Skip(2_000_000, 2_020_000), dur)
        assertEquals("the cut-out takes half", 40_000, span(c)); assertEquals(2_010_000, (c.first + c.last) / 2)
        assertEquals(4000, span(EditView.cut(Skip(2_000_000, 2_000_300), dur)))
    }

    private fun follow(v: LongRange, head: Long, sounding: Boolean = true, held: Boolean = false) = EditView.follow(v, head, dur, sounding, held)

    @Test fun playingTurnsThePageOnlyNearTheRightSide() {
        val v = 0L..100_000L
        assertNull(follow(v, 41_000))
        assertNull(follow(v, 85_000))
        val n = follow(v, 86_000)
        assertNotNull(n); assertEquals(86_000 - 15_000, n!!.first); assertEquals(100_000, span(n))
    }

    @Test fun scrolledAwayWhilePlayingItComesBackOnceLetGo() {
        val away = 500_000L..600_000L
        assertNull("not under a finger", follow(away, 87_000, held = true))
        assertEquals(72_000L..172_000L, follow(away, 87_000))
        assertEquals("away to the right of it too", 885_000L..985_000L, follow(away, 900_000))
    }

    @Test fun scrolledAwayWhilePausedItStaysAway() {
        assertNull(follow(500_000L..600_000L, 87_000, sounding = false))
        assertNull(follow(500_000L..600_000L, 900_000, sounding = false))
        assertNull(follow(0L..100_000L, 99_000, sounding = false))
    }

    @Test fun aPressThatPlaysBringsThePlayheadIn() {
        val v = 500_000L..600_000L
        assertSame("in view: nothing moves", v, EditView.reveal(v, 550_000, dur))
        assertSame("near the right side too", v, EditView.reveal(v, 599_000, dur))
        assertEquals("off to the left: 15% from the left, same zoom", 285_000L..385_000L, EditView.reveal(v, 300_000, dur))
        assertEquals("off to the right", 885_000L..985_000L, EditView.reveal(v, 900_000, dur))
        // near the ends the recording's limits hold, and the playhead is in view
        assertEquals(-9_000L..91_000L, EditView.reveal(v, 2_000, dur))
        assertEquals(dur + 9_000, EditView.reveal(v, dur - 1_000, dur).last)
        assertTrue(dur - 1_000 in EditView.reveal(v, dur - 1_000, dur))
        val all = EditView.whole(dur)
        for (ms in listOf(0L, dur / 2, dur)) assertSame("the whole recording shows it already", all, EditView.reveal(all, ms, dur))
    }

    @Test fun centredAtBothEndsThenScrolledAndZoomed() {
        val v = 500_000L..600_000L
        assertEquals(250_000L..350_000L, EditView.centre(v, 300_000))
        val first = EditView.centre(v, 0); val last = EditView.centre(v, dur)
        assertEquals(-50_000L..50_000L, first); assertEquals(dur - 50_000..dur + 50_000, last)
        for (c in listOf(first, last)) {
            assertEquals("a touch that moves nothing leaves it", c, EditView.clamp(c.first, span(c), dur, c))
            val head = (c.first + c.last) / 2
            val inn = EditView.zoom(c, 0.5, head, dur)
            assertEquals("zoomed in: still in the middle", head, (inn.first + inn.last) / 2)
            val out = EditView.zoom(c, 2.0, head, dur)
            assertEquals(head, (out.first + out.last) / 2)
        }
        // scrolling back towards the sound gives the empty ground up, and it is not given back
        val back = EditView.clamp(first.first + 20_000, span(first), dur, first)
        assertEquals(-30_000, back.first)
        assertEquals(-30_000, EditView.clamp(-90_000, span(back), dur, back).first)
        assertEquals("further out is not allowed either", -50_000, EditView.clamp(-90_000, 100_000, dur, first).first)
        val end = EditView.clamp(last.first - 20_000, span(last), dur, last)
        assertEquals(dur + 30_000, end.last)
        assertEquals(dur + 30_000, EditView.clamp(dur, span(end), dur, end).last)
        assertEquals("once past the margin, as before", -9_000, EditView.clamp(-90_000, 100_000, dur, 100_000L..200_000L).first)
    }

    @Test fun centredWithTheWholeRecordingShown() {
        val all = EditView.whole(dur)
        for (head in listOf(0L, dur)) {
            val c = EditView.centre(all, head)
            assertEquals(head, (c.first + c.last) / 2); assertEquals(span(all), span(c))
            assertEquals(c, EditView.clamp(c.first, span(c), dur, c))
            assertEquals("zooming out stops where it did", span(all), span(EditView.zoom(c, 4.0, head, dur)))
        }
        // a recording shorter than the narrowest view
        val c = EditView.centre(EditView.whole(2_000), 0)
        assertEquals(-2_000L..2_000L, c); assertEquals(c, EditView.clamp(c.first, span(c), 2_000, c))
    }

    @Test fun playingOnFromCentredNeverStepsBack() {
        val c = EditView.centre(500_000L..600_000L, dur - 10_000)
        assertNull(follow(c, dur - 5_000)); assertNull(follow(c, dur))
        val start = EditView.centre(500_000L..600_000L, 0)
        assertNull(follow(start, 30_000))
        assertEquals(36_000 - 15_000L, follow(start, 36_000)!!.first)
    }

    @Test fun aFingerAtASideScrollsFasterTheFurtherItGoes() {
        assertEquals(0, EditView.edgeShift(500f, 1000f, 100f, 60_000, 16))
        val a = EditView.edgeShift(950f, 1000f, 100f, 60_000, 100); val b = EditView.edgeShift(1000f, 1000f, 100f, 60_000, 100)
        assertTrue("$a $b", a in 1 until b)
        assertEquals("at the very side: the view's width in a second and a half", 4_000, b)
        assertEquals(-b, EditView.edgeShift(0f, 1000f, 100f, 60_000, 100))
    }

    @Test fun aNewCutOut() {
        assertEquals("a tenth of what is shown", Skip(100_000, 108_000), EditView.newCut(100_000, 80_000, 0, 200_000))
        assertEquals("20 s at most", Skip(100_000, 120_000), EditView.newCut(100_000, 3_000_000, 0, 900_000))
        assertEquals("1 s at least", Skip(5000, 6000), EditView.newCut(5000, 4000, 0, 90_000))
        assertEquals("kept inside the clip", Skip(92_000, 100_000), EditView.newCut(99_000, 80_000, 0, 100_000))
        assertNull(EditView.newCut(100_000, 80_000, 0, 100_000)); assertNull(EditView.newCut(10, 80_000, 500, 100_000))
    }

    @Test fun movingACutOutsSides() {
        val (list, shown) = EditView.moveCut(listOf(Skip(10_000, 20_000), Skip(50_000, 60_000)), Skip(10_000, 20_000), fromSide = false, to = 25_000, start = 0, end = 100_000)
        assertEquals(Skip(10_000, 25_000), shown); assertEquals(listOf(Skip(50_000, 60_000), Skip(10_000, 25_000)), list)
        assertEquals("never shorter than the least cut", Skip(24_700, 25_000), EditView.moveCut(list, shown, true, 30_000, 0, 100_000).second)
        // what the start was dragged past is kept for when it comes back
        val hidden = EditView.moveCut(listOf(Skip(2_000, 6_000)), Skip(4_000, 6_000), fromSide = false, to = 7_000, start = 4_000, end = 100_000)
        assertEquals(listOf(Skip(2_000, 7_000)), hidden.first); assertEquals(Skip(4_000, 7_000), hidden.second)
    }

    @Test fun aMoveThatShowsNothingChangesNothing() {
        // the start was dragged over part of it: 2..6 s shows as 4..6 s
        val skips = listOf(Skip(2_000, 6_000))
        val (same, shown) = EditView.moveCut(skips, Skip(4_000, 6_000), fromSide = true, to = 3_000, start = 4_000, end = 100_000)
        assertTrue("the very same cut-outs", same === skips); assertEquals(Skip(4_000, 6_000), shown)
        assertTrue(EditView.moveCut(skips, Skip(4_000, 6_000), fromSide = false, to = 6_000, start = 4_000, end = 100_000).first === skips)
        assertEquals("really moved: what was covered goes", listOf(Skip(5_000, 6_000)), EditView.moveCut(skips, Skip(4_000, 6_000), true, 5_000, 4_000, 100_000).first)
    }

    @Test fun aLengthSitsInTheMiddleOfWhatShows() {
        assertEquals(150f, EditView.labelMiddle(100f, 200f, 390f, 60f))
        assertEquals(50f, EditView.labelMiddle(-300f, 100f, 390f, 60f))
        assertNull("no room: left out", EditView.labelMiddle(-300f, 40f, 390f, 60f))
        assertNull(EditView.labelMiddle(500f, 600f, 390f, 60f))
    }

    @Test fun theLabelsStayOnTheScreenAndApart() {
        assertEquals(50f - 40f to 300f - 40f, EditView.labelPlaces(50f, 80f, 300f, 80f, 390f, 6f))
        val (a, b) = EditView.labelPlaces(0f, 100f, 390f, 100f, 390f, 6f)
        assertEquals(0f, a); assertEquals(290f, b)
        val close = EditView.labelPlaces(200f, 100f, 204f, 100f, 390f, 6f)
        assertTrue("$close", close.second!! - (close.first!! + 100f) >= 5.9f)
        val atEdge = EditView.labelPlaces(380f, 100f, 388f, 100f, 390f, 6f)
        assertEquals(290f, atEdge.second); assertEquals(184f, atEdge.first)
        assertNull(EditView.labelPlaces(null, 100f, 204f, 100f, 390f, 6f).first)
    }
}
