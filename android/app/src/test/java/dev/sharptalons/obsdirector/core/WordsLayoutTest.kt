package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where words go and how they wrap, with letters 0.5 em wide (the real measuring is the phone's own). */
class WordsLayoutTest {
    private val m = object : WordsLayout.Metrics {
        override fun width(text: String, size: Float, bold: Boolean) = text.length * size * 0.5f
        override fun ascent(size: Float, bold: Boolean) = -0.9f * size
        override fun descent(size: Float, bold: Boolean) = 0.25f * size
    }
    private fun word(kind: String, text: String, line2: String = "", x: Float = -1f, y: Float = -1f, scale: Float = 1f) =
        WordBlock("w", kind, text, line2, fromMs = 0, toMs = 1000, x = x, y = y, scale = scale)
    private val frames = listOf(1080 to 1920, 1920 to 1080, 1080 to 1080, 1440 to 1080, 360 to 640)

    @Test fun aLineThatFitsIsWhereItAlwaysWas() {
        // a title: centred, its baseline 150 px down (at 1080)
        val t = WordsLayout.layout(word("title", "Welcome"), 1080, 1920, m)!!
        val line = t.bands.single().lines.single()
        assertEquals(150f, line.baseline, 0.01f)
        assertEquals(64f, line.size, 0f)
        assertEquals(540f, (t.box.left + t.box.right) / 2, 0.01f)
        assertEquals(150f - 0.9f * 64 - 0.6f * 22, t.box.top, 0.01f)
        assertEquals(7 * 64 * 0.5f + 44, t.box.width, 0.01f)
        // a text: its baseline 20 px under the middle
        val x = WordsLayout.layout(word("text", "Hello"), 1920, 1080, m)!!
        assertEquals(540f + 20f, x.bands.single().lines.single().baseline, 0.01f)
        assertEquals(52f, x.bands.single().lines.single().size, 0f)
        // a lower third: the name's baseline 160 px, its second line's 82 px, from the bottom; both from 64 px in
        val l = WordsLayout.layout(word("lower", "Pastor Sam", "Welcome"), 1080, 1920, m)!!
        assertEquals(2, l.bands.size)
        assertEquals(1920f - 160f, l.bands[0].lines[0].baseline, 0.01f)
        assertEquals(1920f - 82f, l.bands[1].lines[0].baseline, 0.01f)
        assertEquals(64f, l.bands[0].lines[0].x, 0.01f)
        assertEquals(46f, l.bands[0].lines[0].size, 0f)
        assertEquals(34f, l.bands[1].lines[0].size, 0f)
        // without a second line the name sits on the lower baseline
        assertEquals(1920f - 90f, WordsLayout.layout(word("lower", "Pastor Sam"), 1080, 1920, m)!!.bands.single().lines.single().baseline, 0.01f)
        // the sizes follow the frame
        assertEquals(32f, WordsLayout.layout(word("title", "Hi"), 540, 960, m)!!.bands.single().lines.single().size, 0.01f)
    }

    @Test fun placeAndSizeAreWhatTheBlockSays() {
        val w = word("text", "Hello", x = 0.25f, y = 0.4f, scale = 2f)
        val b = WordsLayout.layout(w, 1080, 1920, m)!!
        assertEquals(0.25f * 1080, (b.box.left + b.box.right) / 2, 0.01f)
        assertEquals(0.4f * 1920, (b.box.top + b.box.bottom) / 2, 0.01f)
        assertEquals(104f, b.bands.single().lines.single().size, 0.01f)
        // only one of the two given: the other is the kind's own
        val only = WordsLayout.layout(word("title", "Hi", x = 0.3f), 1080, 1920, m)!!
        assertEquals(150f, only.bands.single().lines.single().baseline, 0.01f)
        assertEquals(0.3f * 1080, (only.box.left + only.box.right) / 2, 0.01f)
        // a size outside 0.5..2 is held to it
        assertEquals(26f, WordsLayout.layout(word("text", "Hi", scale = 0.1f), 1080, 1920, m)!!.bands.single().lines.single().size, 0.01f)
    }

    @Test fun longWordsWrapToThreeLinesWithinEightyEightPercent() {
        val text = "Welcome to our church on this lovely Sunday morning, we are glad you came and we hope you stay"
        for ((w, h) in frames) {
            val b = WordsLayout.layout(word("title", text), w, h, m)!!
            val lines = b.bands.single().lines
            assertTrue("$w x $h: ${lines.size} lines", lines.size in 2..3)
            assertTrue(b.bands.single().box.width <= w * 0.88f + 0.01f)
            // what was said is all there
            assertEquals(text.split(" "), lines.flatMap { it.text.split(" ") })
        }
    }

    @Test fun veryLongWordsShrinkInsteadOfGoingPastThreeLines() {
        val text = "word ".repeat(120).trim()
        for ((w, h) in frames) for (kind in listOf("title", "text", "lower")) {
            val b = WordsLayout.layout(word(kind, text, if (kind == "lower") text else ""), w, h, m)!!
            for (band in b.bands) {
                assertTrue("$kind $w x $h: ${band.lines.size} lines", band.lines.size <= 3)
                assertTrue(band.box.width <= w * 0.88f + 0.01f)
            }
            assertTrue(b.box.height <= h * 0.9f + 0.01f)
        }
    }

    @Test fun aWordLongerThanALineIsBroken() {
        val b = WordsLayout.layout(word("text", "x".repeat(60)), 1080, 1920, m)!!
        assertTrue(b.bands.single().lines.size >= 2)
        assertTrue(b.bands.single().box.width <= 1080 * 0.88f + 0.01f)
    }

    @Test fun nothingIsEverOutsideTheFrame() {
        val texts = listOf("Hi", "Welcome to our church on this lovely Sunday morning", "word ".repeat(200))
        val spots = listOf(-1f, 0f, 0.5f, 1f)
        for ((w, h) in frames) for (kind in listOf("title", "lower", "text")) for (t in texts) for (s in listOf(0.5f, 1f, 2f))
            for (x in spots) for (y in spots) {
                val b = WordsLayout.layout(word(kind, t, if (kind == "lower") "Second line of it" else "", x, y, s), w, h, m)!!
                val eps = 0.01f
                assertTrue("$kind '${t.take(8)}' $s ($x,$y) in $w x $h: ${b.box}", b.box.left >= -eps && b.box.top >= -eps && b.box.right <= w + eps && b.box.bottom <= h + eps)
                for (band in b.bands) for (line in band.lines) {
                    val lw = m.width(line.text, line.size, line.bold)
                    assertTrue(line.x >= band.box.left - eps && line.x + lw <= band.box.right + eps)
                    assertTrue(band.box.left >= -eps && band.box.right <= w + eps)
                }
            }
    }

    @Test fun nothingToShowIsNull() {
        assertNull(WordsLayout.layout(word("title", "  "), 1080, 1920, m))
        assertNull(WordsLayout.layout(word("lower", "", ""), 1080, 1920, m))
        // a lower third with only a second line still shows it
        assertEquals(1, WordsLayout.layout(word("lower", "", "Second"), 1080, 1920, m)!!.bands.size)
    }

    @Test fun lookGivesTheBand() {
        assertEquals(0, WordsLayout.layout(word("text", "Hi").copy(look = "plain"), 1080, 1920, m)!!.bands.single().bg)
        assertTrue(WordsLayout.layout(word("text", "Hi").copy(look = "white"), 1080, 1920, m)!!.bands.single().bg != 0)
    }
}
