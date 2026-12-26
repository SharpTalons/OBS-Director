package dev.sharptalons.obsdirector.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** What a touch on Edit audio's sound takes: an end, a cut-out's edge, or the playhead. */
class EditGrabTest {
    private fun at(x: Float, start: Float = 100f, end: Float = 900f, pick: Pair<Float, Float>? = null, blocks: List<Pair<Float, Float>> = emptyList()) =
        EditView.under(x, start, end, pick, blocks, grab = 24f, reach = 11f)

    @Test fun anEndIsTakenFromItsLineAndNoFurther() {
        assertEquals(Grab.Start, at(100f)); assertEquals(Grab.Start, at(76f)); assertEquals(Grab.Start, at(124f))
        assertEquals(Grab.Head, at(125f)); assertEquals(Grab.End, at(924f)); assertEquals(Grab.Head, at(500f))
    }

    @Test fun ofTwoEndsCloseTogetherTheNearerIsTaken() {
        assertEquals(Grab.Start, at(499f, 500f, 504f)); assertEquals(Grab.End, at(505f, 500f, 504f))
        assertEquals(Grab.Start, at(501f, 500f, 504f)); assertEquals(Grab.End, at(503f, 500f, 504f))
    }

    @Test fun theChosenCutOutsEdgesComeFirst() {
        assertEquals(Grab.CutFrom, at(110f, pick = 112f to 300f, blocks = listOf(112f to 300f)))
        assertEquals(Grab.CutTo, at(290f, pick = 112f to 300f, blocks = listOf(112f to 300f)))
    }

    @Test fun onACutOutOnlyTheGripTakesAnEnd() {
        val cut = listOf(105f to 300f)
        assertEquals(Grab.Start, at(110f, blocks = cut))
        assertEquals(Grab.Head, at(115f, blocks = cut))
        assertEquals(Grab.Start, at(85f, blocks = cut))
    }
}
