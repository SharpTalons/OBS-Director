package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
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

/** The full screen: where the numbers go with the panel up or away, the panel's shape, and that everything on it reads. */
class SpectrumFullScreenTest {
    /** 915 × 412 dp at 2 pixels a dp; a level number 26 × 36. */
    private val w = 1830f
    private val h = 824f
    private fun place(insets: GraphInsets = GraphInsets()) = SpectrumPlace(w, h, 2f, 26f, 36f, insets)

    @Test fun theFrequenciesStandAtTheFootOrJustAboveThePanel() {
        val p = place()
        assertEquals(h - 26f - 10f, p.footTop(0f), 0.01f)
        // a panel 80 dp high, 12 from the foot
        assertEquals(h - 184f - 26f - 10f, p.footTop(184f), 0.01f)
        // half way down as it goes
        assertEquals(h - 92f - 36f, p.footTop(92f), 0.01f)
        // the graph itself still runs to the foot behind it
        assertEquals(h - 26f - 18f, p.bottom, 0.01f)
    }

    @Test fun levelNumbersUnderThePanelOrTheKeyAreNotDrawn() {
        val p = place()
        assertTrue((0..LEVEL_STEPS).all { p.levelShown(it, 0f) })
        val under = (0..LEVEL_STEPS).filter { !p.levelShown(it, 184f) }
        assertTrue(under.isNotEmpty())
        for (i in 0..LEVEL_STEPS) assertEquals("$i", p.y(-10f * i) + 13f <= h - 184f, p.levelShown(i, 184f))
        // the key left at the right edge, about the foot's -80 and -90
        val top = h - 152f; val bottom = h - 56f
        val hidden = (0..LEVEL_STEPS).filter { !p.levelShown(it, 0f, top, bottom) }
        assertTrue(hidden.isNotEmpty())
        for (i in 0..LEVEL_STEPS) assertEquals("$i", p.y(-10f * i) + 13f > top && p.y(-10f * i) - 13f < bottom, i in hidden)
        assertTrue(p.levelShown(0, 184f) && p.levelShown(1, 0f, top, bottom))
    }

    @Test fun theNumbersKeepClearOfCutOutsAndBars() {
        val p = place(GraphInsets(left = 80f, top = 60f, right = 90f, bottom = 48f))
        assertEquals(w - 90f - 20f, p.numbersEnd, 0.01f)
        assertTrue(p.y(0f) - 13f >= 60f)
        assertTrue(p.footTop(0f) + 26f <= h - 48f)
        assertTrue(p.footCentre(20, 26) - 13f >= 80f)
        // the graph still starts at the screen's edge
        assertEquals(0f, p.x(10.0), 0.01f)
        // the panel's own foot already counts the bar under it
        assertEquals(h - 232f - 36f, p.footTop(232f), 0.01f)
    }

    @Test fun oneRowFromSevenHundredWideWhileTheWaveformHasRoom() {
        fun inner(screen: Float) = screen - 48f
        assertTrue(FullPanel.oneRow(915f, inner(915f), 36f))
        assertTrue(FullPanel.oneRow(700f, inner(700f), 36f))
        assertTrue(!FullPanel.oneRow(699f, inner(699f), 36f))
        assertTrue(!FullPanel.oneRow(640f, inner(640f), 36f))
        // large text: the times take the waveform's room
        assertTrue(!FullPanel.oneRow(700f, inner(700f), 80f))
        for (screen in listOf(700f, 800f, 915f)) for (time in listOf(36f, 60f, 80f, 120f))
            if (FullPanel.oneRow(screen, inner(screen), time)) assertTrue(inner(screen) - FullPanel.KEYS - 48f - 2 * time - 40f >= FullPanel.WAVE_MIN)
        assertTrue(!FullPanel.tight(inner(640f)))
        assertTrue(FullPanel.tight(inner(360f)))
    }

    private fun contrast(a: Color, b: Color): Float {
        val x = a.luminance(); val y = b.luminance()
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    private fun over(top: Color, alpha: Float, under: Color) = top.copy(alpha = alpha).compositeOver(under)

    @Test fun theGraphIsOnThePagesBlackWithNumbersThatRead() {
        assertEquals(T.ground, SpectrumColours.ground)
        assertTrue(contrast(SpectrumColours.numbers, SpectrumColours.ground) >= 4.5f)
        // (the grid is white over the black: grey, the strong lines stronger)
        assertTrue(SpectrumColours.gridStrong.alpha > SpectrumColours.grid.alpha)
        assertTrue(contrast(SpectrumColours.curve, SpectrumColours.ground) >= 3f)
    }

    @Test fun thePanelIsSeeThroughAndItsDarkEdgesKeepItReadingOverTheCurve() {
        assertTrue("plainly see-through", FullPanel.GROUND in 0.40f..0.55f)
        // the worst there is: the curve's own line straight behind
        val ground = over(SpectrumColours.panel, FullPanel.GROUND, SpectrumColours.curve)
        val wordEdge = over(Color.Black, FullPanel.EDGE, ground)
        // an icon's edge is faint copies laid over each other: three of them where it meets the icon
        val iconEdge = over(Color.Black, 1f - 0.76f * 0.76f * 0.76f, ground)
        val barEdge = over(Color.Black, FullPanel.BAR_EDGE, ground)
        val words = contrast(Color.White, wordEdge)
        val icons = contrast(Color.White, iconEdge)
        val played = contrast(T.primary, barEdge)
        val rest = contrast(over(Color.White, FullPanel.UNPLAYED, barEdge), barEdge)
        println("SPECTRUM over the line: bare white %.2f; edged words %.2f, icons %.2f, played %.2f, to come %.2f".format(contrast(Color.White, ground), words, icons, played, rest))
        assertTrue(words >= 4.5f)
        assertTrue(icons >= 3f)
        assertTrue(played >= 3f)
        assertTrue(rest >= 3f)
        // the usual thing behind: the curve's fill, high up, on the black
        val panel = over(SpectrumColours.panel, FullPanel.GROUND, SpectrumColours.fillTop.compositeOver(SpectrumColours.ground))
        // (a bar is drawn on its own edge, so that is what shows through it)
        val toCome = over(Color.White, FullPanel.UNPLAYED, over(Color.Black, FullPanel.BAR_EDGE, panel))
        println("SPECTRUM over the fill: words %.2f, played %.2f, to come %.2f, played against to come %.2f".format(
            contrast(Color.White, panel), contrast(T.primary, panel), contrast(toCome, panel), contrast(T.primary, toCome)))
        assertTrue(contrast(Color.White, panel) >= 4.5f)
        assertTrue(contrast(T.primary, panel) >= 3f)
        assertTrue(contrast(toCome, panel) >= 3f)
        assertTrue("clearly fainter", contrast(T.primary, toCome) >= 1.8f)
    }
}
