package dev.sharptalons.obsdirector.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ten looks, their colours, and writing captions again over corrections. */
class CaptionLooksTest {
    private object Letters : WordsLayout.Metrics {
        override fun width(text: String, size: Float, bold: Boolean) = text.length * size / 2
        override fun ascent(size: Float, bold: Boolean) = -size * 0.8f
        override fun descent(size: Float, bold: Boolean) = size * 0.2f
    }
    private val words = "If this is your first time here please stay behind after we close".split(' ')
    private val frames = listOf(1920 to 1080, 1080 to 1920, 1080 to 1080, 1080 to 1350, 1080 to 1440)
    private fun lay(look: String, w: Int, h: Int, lit: Int = 4, style: CaptionStyle = CaptionStyle(on = true, look = look)) =
        CaptionVideo.layout(words, w, h, style, Letters, lit)!!

    @Test fun tenLooksByNameAndAnUnknownOneIsClassic() {
        assertEquals(listOf("Classic", "Outline", "Big bold", "Highlight", "Yellow", "One word", "Build up", "Light band", "Side line", "Elegant"),
            CaptionLook.entries.map { it.label })
        assertEquals(10, CaptionLook.entries.map { it.id }.toSet().size)
        assertEquals(CaptionLook.CLASSIC, CaptionStyle().preset)
        assertEquals(CaptionLook.CLASSIC, CaptionStyle(look = "sparkles").preset)
    }

    @Test fun everyLookStaysInsideEveryShapeInTwoRows() {
        for (look in CaptionLook.entries) for ((w, h) in frames) for (lit in listOf(0, 4, words.lastIndex)) {
            val laid = lay(look.id, w, h, lit)
            val where = "${look.id} $w×$h $lit"
            assertTrue(where, laid.rows <= 2)
            assertTrue(where, laid.box.left >= -0.5f && laid.box.top >= -0.5f && laid.box.right <= w + 0.5f && laid.box.bottom <= h + 0.5f)
            laid.words.forEach { assertTrue("$where ${it.text}", it.x >= -0.5f && it.x + it.width <= w + 0.5f) }
        }
    }

    @Test fun bigBoldShowsAFewWordsInCapitalsWithTheOneBeingSaid() {
        for ((w, h) in frames) for (lit in words.indices) {
            val laid = lay("bigbold", w, h, lit)
            assertTrue(laid.words.any { it.index == lit })
            assertTrue("a few at a time", laid.words.size < words.size)
            assertTrue(laid.words.all { it.text == words[it.index].uppercase() })
        }
    }

    @Test fun oneWordShowsOnlyThatWordAndHoldsThroughAShortGap() {
        assertEquals(listOf("first"), lay("oneword", 1920, 1080).words.map { it.text })
        val lines = listOf(CaptionLine("a", 0, 1000, listOf(CaptionWord("one", 0, 900))), CaptionLine("b", 1400, 2000, listOf(CaptionWord("two", 1400, 2000))))
        val one = CaptionStyle(look = "oneword")
        assertEquals(0, CaptionVideo.shownAt(lines, 1200, one))
        assertEquals(-1, CaptionVideo.shownAt(lines, 1200, CaptionStyle()))
        assertEquals("a long gap is a gap", -1, CaptionVideo.shownAt(lines, 2700, one))
    }

    @Test fun buildUpNeverMovesAndSideLineStandsAtTheLeft() {
        assertEquals(lay("buildup", 1920, 1080, 0).words, lay("buildup", 1920, 1080, words.lastIndex).words)
        val side = lay("sideline", 1920, 1080)
        assertEquals(1920 * 0.05f, side.box.left, 1f)
        assertEquals("rows start at the same place", 1, side.words.groupBy { it.baseline }.values.map { it.first().x }.distinct().size)
    }

    @Test fun changingTheLookKeepsPlaceSizeAndOnlyTheColoursThePersonChanged() {
        val mine = CaptionStyle(on = true, x = 0.3f, y = 0.2f, scale = 1.3f, textColour = CaptionColours.YELLOW)
        val other = mine.copy(look = "lightband")
        assertEquals(Triple(0.3f, 0.2f, 1.3f), Triple(other.x, other.y, other.scale))
        assertEquals(CaptionColours.YELLOW, other.text)
        assertEquals("the band is the new look's", CaptionColours.NEAR_WHITE, other.back)
        assertEquals(CaptionColours.INK, other.ownColours().text)
        assertEquals(1.3f, other.ownColours().scale)
    }

    @Test fun aBackgroundCanBeAddedOrTakenAway() {
        assertEquals("Classic's own strength", 30, CaptionStyle().clear)
        assertNull(CaptionStyle(look = "outline").back)
        assertEquals(CaptionColours.BLUE, CaptionStyle(look = "outline", backColour = CaptionColours.BLUE).back)
        assertNull(CaptionStyle(noBack = true, backColour = CaptionColours.BLUE).back)
        assertNull("no edge where the look has none", CaptionStyle(edgeColour = CaptionColours.BLUE).edge)
    }

    @Test fun coloursTooAlikeAreSaidAndNeverBlocked() {
        assertTrue(CaptionStyle(textColour = CaptionColours.BLACK).hardToRead)
        assertTrue(!CaptionStyle().hardToRead)
        assertTrue("see-through: the picture shows, not the band", !CaptionStyle(textColour = CaptionColours.BLACK, seeThrough = 90).hardToRead)
        assertTrue(!CaptionStyle(look = "outline", textColour = CaptionColours.BLACK).hardToRead)
        assertEquals(21.0, CaptionColours.contrast(CaptionColours.BLACK, CaptionColours.WHITE), 0.01)
        assertEquals(CaptionColours.BLACK, CaptionColours.on(CaptionColours.YELLOW))
        assertEquals(CaptionColours.WHITE, CaptionColours.on(CaptionColours.CHURCH_BLUE))
    }

    @Test fun ownColoursByHueLightnessAndNumber() {
        assertEquals(0xFFFF0000.toInt(), CaptionColours.of(0f, 0.5f))
        assertEquals(CaptionColours.WHITE, CaptionColours.of(200f, 1f))
        assertEquals(0xFF1A2B3C.toInt(), CaptionColours.fromHex("#1a2B3c"))
        assertNull(CaptionColours.fromHex("12"))
        assertNull(CaptionColours.fromHex("zzzzzz"))
        val (h, l) = CaptionColours.hueAndLight(0xFF00FF00.toInt())
        assertEquals(120f to 0.5f, h to l)
    }

    @Test fun oldProjectsLoad() {
        val old = Json { ignoreUnknownKeys = true }.decodeFromString<CaptionStyle>("""{"on":true,"look":"band","colour":-10389}""")
        assertEquals(CaptionLook.CLASSIC, old.preset)
        assertTrue(old.on && old.ownColoursOnly)
    }

    private val clip = Clip("c", 0, 20_000, createdAt = 0)
    private fun line(id: String, from: Long, text: String, edited: Boolean = false) = CaptionLine(id, from, from + 1000, listOf(CaptionWord(text, from, from + 1000)), edited)

    @Test fun writingAgainReplacesCorrectionsAndBringsDeletedLinesBack() {
        val written = Captions("c", "en", 0, 20_000, listOf(line("a", 0, "one"), line("b", 2000, "two"), line("d", 4000, "three")), madeAt = 1)
        val ed = CaptionEditor(written)
        ed.edit { CaptionEdits.retext(it, clip, "a", "won") }
        ed.edit { CaptionEdits.delete(it, "b") }
        assertTrue(CaptionEdits.changedByHand(ed.captions))
        // what the engine does with a request to write again
        fun again(had: Captions): Captions {
            val heard = written.lines.map { it.copy(id = "new-" + it.id) }
            val wanted = CaptionListen.wanted(had, CaptionNeed.AGAIN)
            val work = CaptionWork("AGAIN", "en", listOf(0L to 20_000L), 0, lines = heard.filter { l -> l.words.all(wanted) })
            return CaptionListen.finished("c", had, work, CaptionNeed.AGAIN, 2)
        }
        assertEquals("kept, if nothing is let go", "won", again(ed.captions).lines.first().text)
        val now = again(CaptionEdits.release(ed.captions))
        assertEquals(listOf("one", "two", "three"), now.lines.map { it.text })
        assertTrue(!CaptionEdits.changedByHand(now))
        // and Undo brings the corrections back
        ed.written(ed.captions, now)
        ed.undo()
        assertEquals(listOf("won", "three"), ed.captions.lines.map { it.text })
    }

    @Test fun removingEveryLineIsRememberedAsThePersonsDoing() {
        val ed = CaptionEditor(Captions("c", "en", 0, 20_000, listOf(line("a", 0, "one"))))
        assertTrue(!ed.captions.byHand)
        ed.edit { CaptionEdits.delete(it, "a") }
        assertTrue(ed.captions.byHand && ed.captions.lines.isEmpty())
        ed.undo()
        assertNotEquals(true, ed.captions.byHand)
    }

    @Test fun whereAProjectsMomentIsInTheClip() {
        val cut = clip.copy(skips = listOf(Skip(5_000, 10_000)))
        val parts = listOf(VideoPart("", 12_000, 20_000, 12_000), VideoPart("", 0, 5_000, 0))
        assertEquals(7_000L + 1_000, CaptionVideo.clipMoment(cut, parts, { it.fromMs }, 1_000))
        assertEquals(2_000L, CaptionVideo.clipMoment(cut, parts, { it.fromMs }, 10_000))
        assertNull(CaptionVideo.clipMoment(cut, parts, { null }, 1_000))
    }
}
