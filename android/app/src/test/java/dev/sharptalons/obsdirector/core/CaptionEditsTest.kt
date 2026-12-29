package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The captions page's changes: in the clip's playing time, kept in session time. */
class CaptionEditsTest {
    private val clip = Clip("c", 10_000, 30_000, createdAt = 0)
    private fun word(text: String, from: Long, to: Long, sure: Float = 1f) = CaptionWord(text, from, to, sure)
    private val first = CaptionLine("a", 11_000, 14_000, listOf(word("If", 11_000, 11_500), word("fast", 11_500, 12_500, 0.2f), word("here", 12_500, 14_000)))
    private val second = CaptionLine("b", 15_000, 17_000, listOf(word("please", 15_000, 16_000), word("stay", 16_000, 17_000)))
    private val third = CaptionLine("d", 18_000, 19_000, listOf(word("Amen", 18_000, 19_000)))
    private val captions = Captions("c", "en", 10_000, 30_000, listOf(first, second, third))
    private fun Captions.line(id: String) = lines.first { it.id == id }

    @Test fun aChangedWordSharesTheTimeAndTheOthersKeepTheirs() {
        val l = CaptionEdits.retext(captions, clip, "a", "If first here").line("a")
        assertEquals("If first here", l.text)
        assertEquals(first.words[0], l.words[0])
        assertEquals(first.words[2], l.words[2])
        assertEquals(11_500L to 12_500L, l.words[1].fromMs to l.words[1].toMs)
        assertEquals("typed, so it is sure", 1f, l.words[1].sure)
        assertTrue(l.edited)
    }

    @Test fun addedWordsShareByLength() {
        val l = CaptionEdits.retext(captions, clip, "b", "please do stay").line("b")
        assertEquals(listOf("please", "do", "stay"), l.words.map { it.text })
        // every word has some time, in order, inside the line
        l.words.forEach { assertTrue(it.toText(), it.toMs > it.fromMs && it.fromMs >= 15_000 && it.toMs <= 17_000) }
        l.words.zipWithNext().forEach { (a, b) -> assertTrue(a.toMs <= b.fromMs) }
    }

    private fun CaptionWord.toText() = "$text $fromMs-$toMs"

    @Test fun theSameWordsChangeNothing() {
        assertSame(captions, CaptionEdits.retext(captions, clip, "a", "  If   fast here "))
    }

    @Test fun doneMarksTheWordsAsChecked() {
        val c = CaptionEdits.checked(captions, "a")
        assertEquals(0, c.toCheck)
        assertTrue(c.line("a").edited)
        assertSame(captions, CaptionEdits.checked(captions, "b"))
    }

    @Test fun anEndNeverGoesOverANeighbourAndALineKeepsItsLeastLength() {
        // playing time: the clip starts at 10 s
        assertEquals(15_000L, CaptionEdits.setEnd(captions, clip, "a", 9_000).line("a").toMs)
        assertEquals(11_300L, CaptionEdits.setEnd(captions, clip, "a", 0).line("a").toMs)
        assertEquals(14_000L, CaptionEdits.setStart(captions, clip, "b", 0).line("b").fromMs)
        assertEquals(16_700L, CaptionEdits.setStart(captions, clip, "b", 9_000).line("b").fromMs)
    }

    @Test fun theLinesAfterMoveTooWhenAskedAndOnlyThose() {
        val c = CaptionEdits.setStart(captions, clip, "b", 5_500, after = true)
        assertEquals(first, c.line("a"))
        assertEquals(15_500L to 17_500L, c.line("b").fromMs to c.line("b").toMs)
        assertEquals(15_500L, c.line("b").words[0].fromMs)
        assertEquals(18_500L to 19_500L, c.line("d").fromMs to c.line("d").toMs)
        val e = CaptionEdits.setEnd(captions, clip, "b", 7_500, after = true)
        assertEquals(15_000L, e.line("b").fromMs)
        assertEquals(17_500L, e.line("b").toMs)
        assertEquals(18_500L, e.line("d").fromMs)
    }

    @Test fun aCutOutIsLeftAsItIs() {
        val cut = clip.copy(skips = listOf(Skip(14_500, 17_500)))
        // b is inside the cut: not shown, and nothing moves it
        val c = CaptionEdits.setStart(captions, cut, "d", 4_600)
        assertEquals(second, c.line("b"))
        assertEquals("4.6 s of playing is past the 3 s cut", 17_600L, c.line("d").fromMs)
        assertEquals(listOf("a", "d"), c.playing(cut).map { it.id })
    }

    @Test fun splitAndJoinAndDelete() {
        val s = CaptionEdits.split(captions, clip, "a", 2, "n")
        assertEquals(listOf("If fast", "here"), s.lines.take(2).map { it.text })
        assertEquals("n", s.lines[1].id)
        assertEquals(12_500L, s.lines[0].toMs)
        assertEquals(12_500L, s.lines[1].fromMs)
        assertSame("nothing before the first word", captions, CaptionEdits.split(captions, clip, "a", 0, "n"))
        val j = CaptionEdits.join(s, clip, "a")
        assertEquals("If fast here", j.line("a").text)
        assertEquals(11_000L to 14_000L, j.line("a").fromMs to j.line("a").toMs)
        assertEquals(listOf("a", "d"), CaptionEdits.delete(captions, "b").lines.map { it.id })
    }

    @Test fun aLineIsAddedOnlyWhereThereIsRoomAndGoesAgainIfLeftEmpty() {
        assertNull("inside a line", CaptionEdits.room(captions, clip, 2_000))
        assertEquals(9_200L to 11_200L, CaptionEdits.room(captions, clip, 9_200))
        assertEquals("only up to the next one", 4_200L to 5_000L, CaptionEdits.room(captions, clip, 4_200))
        val c = CaptionEdits.add(captions, clip, 9_200, "n")
        assertEquals(listOf("a", "b", "d", "n"), c.lines.map { it.id })
        assertEquals(listOf("a", "b", "d"), CaptionEdits.tidy(c).lines.map { it.id })
        val typed = CaptionEdits.retext(c, clip, "n", "Thank you")
        assertEquals(19_200L to 21_200L, typed.line("n").let { it.words.first().fromMs to it.words.last().toMs })
    }

    @Test fun theCursorSaysWhereToSplit() {
        assertEquals(2, CaptionEdits.wordsBefore("If fast here", 7))
        assertEquals("the nearer side of a word", 1, CaptionEdits.wordsBefore("If fast here", 4))
        assertEquals(1, CaptionEdits.wordsBefore(first, 11_900))
    }

    @Test fun oneGuideWhereTwoMeetAndNoneCrowded() {
        val lines = listOf(CaptionLine("a", 0, 1000, emptyList()), CaptionLine("b", 1000, 2000, emptyList()), CaptionLine("d", 2050, 3000, emptyList()))
        assertEquals(listOf(0L, 1000L, 2000L, 3000L), CaptionEdits.guides(lines, null, 0.1f, 6f).map { it.ms })
        val chosen = CaptionEdits.guides(lines, "d", 0.1f, 6f)
        assertEquals(setOf(2050L, 3000L), chosen.filter { it.chosen }.map { it.ms }.toSet())
        assertEquals("2000 is 5 px from the chosen one", listOf(0L, 1000L), chosen.filter { !it.chosen }.map { it.ms })
    }

    @Test fun aDraggedEndSettlesWhereSoundStartsAndStops() {
        val peaks = FloatArray(300) { if (it in 50 until 150 || it in 200 until 250) 0.8f else 0f }
        val edges = CaptionEdits.soundEdges(peaks)
        assertEquals(listOf(500L, 1500L, 2000L, 2500L), edges.toList())
        assertEquals(1500L, CaptionEdits.nearEdge(edges, 1550, 100))
        assertNull(CaptionEdits.nearEdge(edges, 1750, 100))
    }

    @Test fun theLineBeingSaid() {
        val shown = captions.playing(clip)
        assertEquals(0, CaptionEdits.lineAt(shown, 1_000))
        assertEquals(-1, CaptionEdits.lineAt(shown, 4_500))
        assertEquals(2, CaptionEdits.lineAt(shown, 8_500))
    }

    @Test fun typingIsOneStepAndUndoBringsItBack() {
        val ed = CaptionEditor(captions)
        for (text in listOf("If fas here", "If fa here", "If far here")) ed.edit("text:a") { CaptionEdits.retext(it, clip, "a", text) }
        ed.seal()
        ed.edit { CaptionEdits.delete(it, "b") }
        ed.undo()
        assertEquals("If far here", ed.captions.line("a").text)
        ed.undo()
        assertEquals(captions, ed.captions)
        assertTrue(!ed.canUndo && ed.canRedo)
        ed.redo(); ed.redo()
        assertEquals(listOf("a", "d"), ed.captions.lines.map { it.id })
    }

    private fun apart(c: Captions) = c.lines.zipWithNext().all { (a, b) -> a.toMs <= b.fromMs && a.fromMs <= a.toMs }

    @Test fun linesStoredOverEachOtherNeverThrowAndAreNotKeptSo() {
        // the one before ends after this one does
        val over = captions.copy(lines = listOf(first.copy(toMs = 18_500), second, third))
        for (ms in listOf(-5_000L, 0L, 5_000L, 6_500L, 60_000L)) for (after in listOf(false, true)) {
            for (id in listOf("a", "b", "d")) {
                val ed = CaptionEditor(over)
                ed.edit { CaptionEdits.setStart(it, clip, id, ms, after) }
                ed.edit { CaptionEdits.setEnd(it, clip, id, ms, after) }
                if (ed.captions !== over) assertTrue("$id $ms $after ${ed.captions.lines.map { it.fromMs to it.toMs }}", apart(ed.captions))
            }
        }
    }

    @Test fun whatTheMakerStoresHasNoLineOverAnother() {
        val heard = listOf(CaptionLine("x", 11_000, 13_000, listOf(word("a", 11_000, 13_000))), CaptionLine("y", 12_800, 15_000, listOf(word("b", 12_800, 15_000))))
        val work = CaptionWork("NEW", "en", listOf(10_000L to 30_000L), 0, lines = heard)
        assertTrue(apart(CaptionListen.finished("c", null, work, CaptionNeed.NEW, 1)))
        val had = captions.copy(lines = listOf(first.copy(edited = true)))
        val now = CaptionListen.finished("c", had, work.copy(lines = heard.drop(1)), CaptionNeed.AGAIN, 2)
        assertTrue(apart(now))
        assertEquals("the person's line holds", had.lines.single(), now.lines.first())
    }

    @Test fun aLineIsNeverDraggedOrJoinedOverOneHiddenInACut() {
        val cut = clip.copy(skips = listOf(Skip(14_500, 17_500)))
        // b lies in the cut: d's start stops at it
        val ed = CaptionEditor(captions)
        ed.edit { CaptionEdits.setStart(it, cut, "d", 0) }
        assertTrue(apart(ed.captions))
        assertEquals("d's word stays where it is heard", listOf("a", "d"), ed.captions.playing(cut).map { it.id })
        ed.edit { CaptionEdits.join(it, cut, "a") }
        assertTrue(apart(ed.captions))
        assertEquals("If fast here Amen", ed.captions.playing(cut).single().text)
    }
}
