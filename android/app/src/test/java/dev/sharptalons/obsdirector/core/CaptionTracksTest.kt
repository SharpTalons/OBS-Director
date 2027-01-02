package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionTracksTest {
    private fun line(id: String, from: Long, text: String) = CaptionLine(id, from, from + 1900,
        text.split(' ').mapIndexed { i, w -> CaptionWord(w, from + i * 100, from + i * 100 + 90) })

    private val clip = Clip("c1", 0, 60_000, createdAt = 1)
    private fun captions(vararg lines: CaptionLine, language: String = "en") = Captions("c1", language, 0, 60_000, lines.toList())

    /** French made of the English in capitals, the way the translator puts it in */
    private fun translated(c: Captions): Captions {
        var out = CaptionTracks.add(c, "fr")
        var n = 0
        for (run in CaptionTracks.pending(out, "fr")) {
            val made = CaptionShare.lines(run, "en", "fr", Translated(CaptionTracks.words(run, "en").uppercase(), emptyList())) { "t${n++}${run[0].id}" }
            out = CaptionTracks.apply(out, "fr", run, made)
        }
        return out
    }
    private fun texts(c: Captions) = CaptionTracks.track(c, "fr")!!.lines.map { it.of to it.text }

    @Test fun aSentenceRunsOverItsLinesToTheFullStop() {
        val s = CaptionTracks.sentences(listOf(line("a", 0, "If this is your"), line("b", 2000, "first time here,"), line("c", 4000, "welcome."),
            line("d", 6000, "Stay"), line("e", 12_000, "a while.")))
        assertEquals(listOf(listOf("a", "b", "c"), listOf("d"), listOf("e")), s.map { l -> l.map { it.id } })
        // and never much over thirty words
        val long = (0 until 10).map { line("l$it", it * 2000L, "one two three four five six seven") }
        assertTrue(CaptionTracks.sentences(long).all { run -> run.sumOf { it.words.size } <= 30 })
    }

    @Test fun cutsAreAtSpacesAndAfterPunctuationAndNoLineIsEmpty() {
        val got = CaptionShare.share("Si c'est votre première visite, restez avec nous après la fin.", listOf(31, 33), false)
        assertEquals(listOf("Si c'est votre première visite,", "restez avec nous après la fin."), got.map { it.text })
        assertEquals(listOf(0..0, 1..1), got.map { it.lines })
        // too short a translation: the lines' times are joined
        val short = CaptionShare.share("Amen, amen.", listOf(10, 10, 10, 10), false)
        assertEquals(2, short.size)
        assertEquals(listOf(0, 1, 2, 3), short.flatMap { it.lines.toList() })
        assertTrue(short.all { it.text.isNotEmpty() })
        assertEquals("Amen.", CaptionShare.share("Amen.", listOf(5, 5, 5), false).single().text)
        assertEquals(0..2, CaptionShare.share("Amen.", listOf(5, 5, 5), false).single().lines)
    }

    @Test fun aLineStaysWithinTwoRowsWhereItCan() {
        val words = (1..40).joinToString(" ") { "mot$it" }
        val got = CaptionShare.share(words, listOf(10, 60, 60, 60), false)
        assertTrue(got.map { it.text.length }.toString(), got.all { it.text.length <= CaptionShare.MOST })
        assertEquals(words, got.joinToString(" ") { it.text })
    }

    @Test fun theTranslatorsWordMatchingIsFollowedOverTheLengths() {
        // by length alone the cut would be in the middle; the matching says the first four words are the first line's
        val text = "un deux trois quatre cinq six"
        val align = listOf(0 to 0, 3 to 0, 8 to 0, 14 to 0, 21 to 1, 26 to 1)
        assertEquals(listOf("un deux trois quatre", "cinq six"), CaptionShare.share(text, listOf(20, 20), false, align).map { it.text })
        assertEquals("un deux trois", CaptionShare.share(text, listOf(20, 20), false).first().text)
        // the matching comes in bytes, and accents take two
        val run = listOf(line("a", 0, "Good morning"), line("b", 2000, "church."))
        val made = CaptionShare.lines(run, "en", "fr", Translated("Très bonne église.", listOf(0 to 0, 6 to 5, 12 to 13))) { "x" }
        assertEquals(listOf("Très bonne", "église."), made.map { it.text })
    }

    @Test fun languagesWithoutSpacesAreCutByLettersAndKeepPunctuation() {
        val got = CaptionShare.share("早上好，教会的各位。欢迎你们来到这里。", listOf(20, 20), true)
        assertEquals(listOf("早上好，教会的各位。", "欢迎你们来到这里。"), got.map { it.text })
        // a Thai vowel written first isn't left at a line's end
        CaptionShare.share("ยินดีต้อนรับสู่โบสถ์ของเราเช้านี้", listOf(5, 5, 5), true).forEach { assertTrue(it.text, it.text.last() !in "เแโใไ") }
    }

    @Test fun timesAreAlwaysTheFirstLanguages() {
        var c = translated(captions(line("a", 1000, "Good morning church."), line("b", 4000, "Please sit.")))
        fun times(of: Captions) = CaptionTracks.lines(of, "fr", of.playing(clip)).map { it.fromMs to it.toMs }
        assertEquals(c.playing(clip).map { it.fromMs to it.toMs }, times(c))
        c = CaptionEdits.setStart(c, clip, "b", 5000)
        assertEquals(5000L, times(c)[1].first)
    }

    @Test fun aSplitLineKeepsItsTranslationAndJoinedLinesKeepBoth() {
        val start = translated(captions(line("a", 0, "Good morning church."), line("b", 4000, "Please sit.")))
        val split = CaptionTracks.follow(CaptionEdits.split(start, clip, "a", 2, "n"))
        assertEquals(listOf("a", "n", "b"), split.lines.map { it.id })
        assertEquals(listOf("a", "n") to "GOOD MORNING CHURCH.", texts(split)[0])
        assertTrue(CaptionTracks.pending(split, "fr").isEmpty())
        val joined = CaptionTracks.follow(CaptionEdits.join(start, clip, "a"))
        assertEquals(listOf(listOf("a") to "GOOD MORNING CHURCH. PLEASE SIT."), texts(joined))
        assertTrue(CaptionTracks.pending(joined, "fr").isEmpty())
        // a line deleted takes its translation with it
        assertEquals(listOf(listOf("b") to "PLEASE SIT."), texts(CaptionTracks.follow(CaptionEdits.delete(start, "a"))))
    }

    @Test fun writtenAgainWithNewIdsTheSameWordsKeepTheirTranslation() {
        val start = translated(captions(line("a", 0, "Good morning church.")))
        val mine = CaptionTracks.edit(start, "fr", CaptionTracks.track(start, "fr")!!.lines[0].id, "Bonjour.")
        val again = CaptionTracks.follow(mine.copy(lines = listOf(line("z", 0, "Good morning church."))))
        assertEquals(listOf(listOf("z") to "Bonjour."), texts(again))
    }

    @Test fun changedWordsAreTranslatedAgainUnlessThePersonCorrected() {
        val start = translated(captions(line("a", 0, "Good morning church."), line("b", 4000, "Please sit.")))
        val changed = CaptionEdits.retext(start, clip, "a", "Good evening church.")
        val editor = CaptionEditor(start).apply { edit { changed } }
        assertEquals(listOf(listOf("a")), CaptionTracks.pending(editor.captions, "fr").map { r -> r.map { it.id } })
        assertNull(CaptionTracks.rows(editor.captions, "fr", editor.captions.playing(clip))[0].state)

        val id = CaptionTracks.track(start, "fr")!!.lines[0].id
        val mine = CaptionTracks.edit(start, "fr", id, "Bonjour à tous.")
        assertEquals(TrackState.CORRECTED, CaptionTracks.rows(mine, "fr", mine.playing(clip))[0].state)
        val behind = CaptionEdits.retext(mine, clip, "a", "Good evening church.")
        assertEquals(TrackState.STALE, CaptionTracks.rows(behind, "fr", behind.playing(clip))[0].state)
        // never replaced quietly
        assertTrue(CaptionTracks.pending(behind, "fr").isEmpty())
        val kept = CaptionTracks.keepMine(behind, "fr", id)
        assertEquals(TrackState.CORRECTED, CaptionTracks.rows(kept, "fr", kept.playing(clip))[0].state)
        assertEquals("Bonjour à tous.", texts(kept)[0].second)
        val again = CaptionTracks.again(behind, "fr", id)
        assertEquals(listOf(listOf("a")), CaptionTracks.pending(again, "fr").map { r -> r.map { it.id } })
    }

    @Test fun aLateAnswerForOldWordsOrOverACorrectionIsDropped() {
        val c = CaptionTracks.add(captions(line("a", 0, "Good morning church.")), "fr")
        val run = CaptionTracks.pending(c, "fr").single()
        val made = listOf(TrackLine("t", listOf("a"), "Bonjour.", "Good morning church."))
        val changed = CaptionEdits.retext(c, clip, "a", "Good evening church.")
        assertEquals(changed, CaptionTracks.apply(changed, "fr", run, made))
    }

    @Test fun clearLeavesEmptyLinesForThePersonAndRemoveTakesTheLanguage() {
        val c = translated(captions(line("a", 0, "Good morning church."), line("b", 4000, "Please sit.")))
        val cleared = CaptionTracks.clear(c, "fr")
        assertEquals(listOf("", ""), texts(cleared).map { it.second })
        assertTrue(CaptionTracks.pending(cleared, "fr").isEmpty())
        assertTrue(CaptionTracks.remove(c, "fr").tracks.isEmpty())
    }

    @Test fun addingALanguageCanBeUndoneAndTheTranslatorsWorkKeepsTheStepsBack() {
        val ed = CaptionEditor(captions(line("a", 0, "Good morning church.")))
        ed.edit { CaptionTracks.add(it, "fr") }
        assertEquals(false, ed.captions.byHand)
        ed.translated(translated(ed.captions))
        assertTrue(ed.canUndo)
        ed.undo()
        assertTrue(ed.captions.tracks.isEmpty())
    }
}
