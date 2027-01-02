package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionWork
import dev.sharptalons.obsdirector.core.CaptionNeed
import dev.sharptalons.obsdirector.core.CaptionListen
import dev.sharptalons.obsdirector.core.CaptionState
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.CaptionStyle
import dev.sharptalons.obsdirector.core.CaptionWord
import dev.sharptalons.obsdirector.core.Captions
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.StudioLayerKind
import dev.sharptalons.obsdirector.core.StudioProject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The captions card's words, and how captions go into Clip Studio's projects. */
class CaptionStudioTest {
    private val clip = Clip("cap-clip", 10_000, 30_000, createdAt = 0)
    private val rec = Recording("session-1", 0, session = true, clips = listOf(clip))
    private val lines = listOf(
        CaptionLine("a", 11_000, 12_000, listOf(CaptionWord("fast", 11_000, 12_000, 0.2f))),
        CaptionLine("b", 15_000, 17_000, listOf(CaptionWord("stay", 15_000, 17_000))),
    )
    private val captions = Captions(clip.id, "en", 10_000, 30_000, lines)
    private val from = StudioCaptions(rec, clip) { it.fromMs }

    @Before fun start() = CaptionStore.save(captions)
    @After fun end() = CaptionStore.remove(clip.id)

    @Test fun theCardSaysWhereTheCaptionsAre() {
        fun card(s: CaptionState, able: Boolean = true) = captionCard(s, clip, able)
        card(CaptionState.Ready(captions))!!.let { assertEquals(listOf("Captions ready", "2 lines · 1 word to check", "Check"), listOf(it.title, it.line, it.key)) }
        card(CaptionState.Ready(captions.copy(lines = lines.drop(1))))!!.let { assertEquals("1 line" to "Edit", it.line to it.key) }
        assertEquals("only what the clip still has", "1 line", captionCard(CaptionState.Ready(captions), clip.copy(skips = listOf(Skip(10_500, 13_000))), true)!!.line)
        card(CaptionState.Waiting("Waiting for the export to finish"))!!.let { assertEquals("Waiting for the export to finish" to null, it.line to it.key) }
        card(CaptionState.Waiting("Waiting until you stop monitoring", canForce = true, asked = true))!!.let { assertEquals("Generate now" to CaptionAct.NOW, it.key to it.act) }
        assertEquals("Cancel", card(CaptionState.Waiting("Next, after Clip 4", asked = true))!!.key)
        card(CaptionState.Making(null, asked = true))!!.let { assertEquals(listOf("Generating captions", "Getting ready", "Cancel"), listOf(it.title, it.line, it.key)) }
        assertEquals("45%", card(CaptionState.Making(45))!!.line)
        assertEquals("Downloading 45%" to "Open", card(CaptionState.NoModel(45))!!.let { it.line to it.key })
        assertEquals("Set up", card(CaptionState.NoModel())!!.key)
        assertEquals("One download, 490 MB, then it works offline", card(CaptionState.NoModel())!!.line)
        assertEquals("No speech found" to "Try again", card(CaptionState.NoSpeech)!!.let { it.line to it.key })
        assertEquals("No room" to "Try again", card(CaptionState.Failed("No room"))!!.let { it.line to it.key })
        card(CaptionState.Off)!!.let { assertEquals(listOf("Captions", "Turn what is said into captions", "Generate"), listOf(it.title, it.line, it.key)) }
        assertNull(card(CaptionState.Off, able = false))
    }

    @Test fun aNewProjectShowsThemAndAnOldOneDoesNot() {
        val new = loadSound(StudioProject("k|${clip.id}|p"), clip)
        assertTrue(new.captions.on)
        assertFalse("kept before there were captions", loadSound(new.copy(captions = CaptionStyle(), updatedAt = 5), clip).captions.on)
        CaptionStore.remove(clip.id)
        assertFalse(loadSound(StudioProject("k|${clip.id}|p"), clip).captions.on)
    }

    @Test fun aProjectTakesTheClipsLinesThroughItsPartsOnlyWhileOn() {
        val p = loadSound(StudioProject("k|${clip.id}|p"), clip)
        assertEquals(listOf(1_000L, 5_000L), projectCaptions(from, p).map { it.fromMs })
        assertTrue(projectCaptions(from, p.copy(captions = p.captions.copy(on = false))).isEmpty())
    }

    @Test fun theClipsOwnVideoNeverGetsThem() {
        val p = StudioProject("k", captions = CaptionStyle(on = true))
        assertFalse(replacementOf(p, p.parts).captions.on)
    }

    @Test fun theirLaneIsInTheWordsGroupUnderTheWords() {
        val p = loadSound(StudioProject("k|${clip.id}|p"), clip)
        val kinds = studioRows(p, captions = true).map { it.kind }
        assertEquals(kinds.indexOf(StudioLayerKind.WORDS) + 1, kinds.indexOf(StudioLayerKind.CAPTIONS))
        assertFalse(StudioLayerKind.CAPTIONS in studioRows(p).map { it.kind })
    }

    @Test fun aFailedWriteAgainLeavesCorrectionsAsSafeAsBefore() {
        val mine = captions.copy(lines = listOf(lines[0].copy(edited = true), lines[1]), byHand = true, madeAt = 1)
        CaptionStore.save(mine)
        CaptionRewrite.ask(clip.id)
        assertFalse(CaptionStore.of(clip.id)!!.lines.any { it.edited })
        // still waiting: nothing is put back
        CaptionRewrite.settle(clip.id, CaptionState.Waiting(""))
        assertFalse(CaptionStore.of(clip.id)!!.lines.any { it.edited })
        // asked twice before it ran: still remembered
        CaptionRewrite.ask(clip.id)
        CaptionRewrite.settle(clip.id, CaptionState.Failed("No room"))
        val now = CaptionStore.of(clip.id)!!
        assertEquals(mine.lines, now.lines)
        assertTrue(now.byHand)
        // so a later writing keeps them
        val wanted = CaptionListen.wanted(now, CaptionNeed.AGAIN)
        assertFalse(wanted(lines[0].words[0]))
        val later = CaptionListen.finished(clip.id, now, CaptionWork("AGAIN", "en", listOf(10_000L to 30_000L), 0), CaptionNeed.AGAIN, 9)
        assertEquals(listOf("a"), later.lines.map { it.id })
    }

    @Test fun oneThatFindsNoWordsLeavesThemToo() {
        CaptionStore.save(captions.copy(byHand = true, madeAt = 1))
        CaptionRewrite.ask(clip.id)
        CaptionStore.save(CaptionStore.of(clip.id)!!.copy(lines = emptyList(), madeAt = 5))
        CaptionRewrite.settle(clip.id, CaptionState.NoSpeech)
        assertEquals(lines, CaptionStore.of(clip.id)!!.lines)
        assertTrue(CaptionStore.of(clip.id)!!.byHand)
    }

    @Test fun removingEveryCaptionIsNotNoSpeech() {
        val gone = captions.copy(lines = emptyList(), byHand = true)
        assertTrue(removedAll(gone))
        assertFalse("nobody speaks", removedAll(gone.copy(byHand = false)))
        val card = captionCard(CaptionState.NoSpeech, clip, true, removed = true)!!
        assertEquals("You removed all the captions" to "Generate again", card.line to card.key)
    }

    @Test fun theVideoStaysWhileALineIsOpenAndTheKeyboardIsUp() {
        val aspect = 16f / 9f
        for (room in listOf(720f, 520f, 400f, 300f, 240f)) for (big in listOf(false, true)) {
            val got = captionRoom(room, 390f, aspect, open = true, big = big)
            assertTrue("$room $big ${got.video}", got.video >= 72f && got.video <= 390f / aspect)
            // the words keep room under it
            assertTrue("$room $big", room - got.video - (if (got.transport) 56f else 0f) - (if (got.strip) 190f else 0f) >= 90f)
        }
        assertTrue(captionRoom(400f, 390f, aspect, true, false).video < captionRoom(720f, 390f, aspect, true, false).video)
        assertFalse(captionRoom(400f, 390f, aspect, true, false).strip)
        assertTrue(captionRoom(400f, 390f, aspect, false, false).strip)
        assertEquals(0f, captionRoom(400f, 390f, null, true, false).video)
    }

    @Test fun aBlockShowsWholeWordsOrNothing() {
        val letters = { s: String -> s.length * 10 }
        assertEquals("If this is", fitWords("If this is", 100, letters))
        assertEquals("If this…", fitWords("If this is your first", 90, letters))
        assertNull(fitWords("Welcome everyone", 50, letters))
    }
}
