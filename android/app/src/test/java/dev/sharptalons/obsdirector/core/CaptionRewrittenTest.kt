package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Captions written again with other words: what the person corrected in another language stays. */
class CaptionRewrittenTest {
    private fun line(id: String, from: Long, text: String) = CaptionLine(id, from, from + 1900,
        text.split(' ').mapIndexed { i, w -> CaptionWord(w, from + i * 100, from + i * 100 + 90) })

    private fun old(vararg tracks: TrackLine) = Captions("c1", "en", 0, 60_000,
        listOf(line("a", 0, "Good morning church."), line("b", 4000, "Please sit.")), tracks = listOf(CaptionTrack("fr", tracks.toList())))

    private val mine = TrackLine("t1", listOf("a"), "Bonjour à tous.", "Good morning church.", TrackState.CORRECTED)
    private val too = TrackLine("t2", listOf("b"), "Asseyez-vous.", "Please sit.", TrackState.CORRECTED)

    /** written again, through the writer's own last step */
    private fun again(c: Captions, vararg lines: CaptionLine) = CaptionListen.finished("c1", c,
        CaptionWork(CaptionNeed.AGAIN.name, "en", listOf(0L to 60_000L), 60_000, lines = lines.toList()), CaptionNeed.AGAIN, 5)

    private fun french(c: Captions) = CaptionTracks.track(c, "fr")!!.lines
    private fun state(c: Captions, l: TrackLine) = CaptionTracks.state(c, CaptionTracks.track(c, "fr")!!, l)

    @Test fun aCorrectedTranslationMovesToTheNewLinesAndShowsAsBehind() {
        val got = again(old(mine), line("x", 100, "Good evening church."), line("y", 4000, "Please sit."))
        val l = french(got).single()
        assertEquals(listOf("x"), l.of)
        assertEquals("Bonjour à tous.", l.text)
        assertEquals("Good morning church.", l.was)
        assertEquals(TrackState.STALE, state(got, l))
        // and it isn't replaced quietly
        assertTrue(CaptionTracks.pending(got, "fr").none { run -> run.any { it.id == "x" } })
    }

    @Test fun overTheLinesThatTakeMostOfItsTime() {
        fun short(id: String, from: Long, word: String) = CaptionLine(id, from, from + 900, listOf(CaptionWord(word, from, from + 800)))
        val got = again(old(mine), short("x", 0, "Evening"), short("z", 950, "church."), line("y", 4000, "Please sit."))
        assertEquals(listOf("x", "z"), french(got).single().of)
    }

    @Test fun twoCorrectedOnTheSameNewLineAreBothKeptInOrder() {
        val one = CaptionLine("x", 0, 5900, listOf(CaptionWord("Evening,", 0, 900), CaptionWord("sit", 4000, 4500)))
        val got = again(old(mine, too), one)
        val l = french(got).single()
        assertEquals(listOf("x"), l.of)
        assertEquals("Bonjour à tous. Asseyez-vous.", l.text)
        assertEquals("Good morning church. Please sit.", l.was)
        assertEquals(TrackState.STALE, state(got, l))
    }

    @Test fun oneBehindAlreadyMovesToo() {
        val behind = mine.copy(was = "Good day church.", state = TrackState.CORRECTED)
        val got = again(old(behind), line("x", 0, "Good evening church."))
        assertEquals("Good day church.", french(got).single().was)
    }

    @Test fun withNoNewLineOverItsTimeItGoesAndTheComputersOwnGoAsBefore() {
        assertTrue(french(again(old(mine), line("x", 30_000, "Amen."))).isEmpty())
        assertTrue(french(again(old(mine.copy(state = TrackState.MADE)), line("x", 0, "Good evening church."))).isEmpty())
    }
}
