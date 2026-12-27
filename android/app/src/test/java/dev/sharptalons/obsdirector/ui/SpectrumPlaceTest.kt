package dev.sharptalons.obsdirector.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumPlaceTest {
    private val hz = intArrayOf(20, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000, 20_000)

    /** A 16:9 box [wide] dp wide at 2 pixels a dp, with text [times] the usual size. */
    private fun place(wide: Float, times: Float = 1f) = SpectrumPlace(wide * 2, wide * 2 * 9 / 16, 2f, 26f * times, 36f * times)
    private fun widths(times: Float) = IntArray(hz.size) { ((if (hz[it] < 100) 26 else 36) * times).toInt() }

    @Test fun theGraphEndsBeforeTheNumbers() {
        for (wide in listOf(185f, 288f, 380f, 700f)) for (times in listOf(1f, 1.3f, 2f)) {
            val p = place(wide, times)
            assertTrue("the numbers' strip", p.right < p.numbersEnd - 36f * times)
            assertEquals(wide * 2 - 20, p.numbersEnd, 0.01f)
            assertEquals(0f, p.x(10.0), 0.01f)
            assertEquals(p.right, p.x(30_000.0), 0.01f)
        }
    }

    @Test fun allTheLevelsAreNumberedWhereTheyFitElseEveryOther() {
        // the phone's width: all of 0 to -90
        assertEquals(1, place(380f).dbStep)
        // a lower box: 0, -20, …
        assertEquals(2, place(288f, 1.3f).dbStep)
        for (wide in listOf(185f, 288f, 380f)) for (times in listOf(1f, 2f)) {
            val p = place(wide, times)
            if (p.dbStep < LEVEL_STEPS) assertTrue(p.y(-10f * p.dbStep) - p.y(0f) >= p.textH - 0.01f)
        }
    }

    @Test fun theNumbersStayInsideTheBox() {
        val p = place(380f)
        assertTrue(p.y(0f) - p.textH / 2 >= 16f)
        assertTrue(p.y(-90f) + p.textH / 2 <= 380f * 2 * 9 / 16)
    }

    @Test fun twentyKiloHertzKeepsClearOfTheCornerAndNoTwoLabelsTouch() {
        for (wide in listOf(185f, 288f, 380f, 700f)) for (times in listOf(1f, 2f)) {
            val p = place(wide, times)
            val w = widths(times)
            val step = p.footStep(hz, w)
            val at = (hz.indices step step).map { p.footCentre(hz[it], w[it]) - w[it] / 2f to p.footCentre(hz[it], w[it]) + w[it] / 2f }
            assertTrue("first", at.first().first >= 20f - 0.01f)
            assertTrue("last", at.last().second <= p.right + 0.01f)
            // the corner is 28 dp round: a label's foot, 5 dp up, needs 24 dp less than the corner's full radius
            assertTrue(wide * 2 - at.last().second >= 24f)
            for (i in 1 until at.size) assertTrue("$wide x$times", at[i].first - at[i - 1].second >= 8f - 0.01f)
        }
        assertEquals(1, place(380f).footStep(hz, widths(1f)))
    }
}
