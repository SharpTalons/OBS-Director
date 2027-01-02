package dev.sharptalons.obsdirector.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The captions page's copy and the store's, both changed, made one. */
class CaptionSyncTest {
    @get:Rule val tmp = TemporaryFolder()
    private val clip = Clip("c1", 0, 60_000, createdAt = 1)

    @Before fun fresh() { CaptionStore.forget(); CaptionStore.load(tmp.newFolder("captions")) }
    @After fun leave() { SafeWrite.flush(); CaptionStore.forget() }

    private fun line(id: String, from: Long, text: String) = CaptionLine(id, from, from + 1900,
        text.split(' ').mapIndexed { i, w -> CaptionWord(w, from + i * 100, from + i * 100 + 90) })

    private val base = Captions("c1", "en", 0, 60_000, listOf(line("a", 0, "Good morning church."), line("b", 4000, "Please sit.")),
        tracks = listOf(CaptionTrack("fr")))
    private fun translated(c: Captions, id: String, of: String, text: String) = c.copy(tracks = listOf(CaptionTrack("fr",
        c.tracks[0].lines + TrackLine(id, listOf(of), text, c.lines.first { it.id == of }.text))))
    private fun french(c: Captions) = c.tracks.single().lines.map { it.text }

    @Test fun savingKeepsATranslationStoredAMomentBefore() {
        CaptionStore.save(translated(base, "t2", "b", "Asseyez-vous."))
        CaptionSync.save(base, CaptionEdits.retext(base, clip, "a", "Good evening church."))
        val got = CaptionStore.of("c1")!!
        assertEquals("Good evening church.", got.lines[0].text)
        assertEquals(listOf("Asseyez-vous."), french(got))
    }

    @Test fun wordsTypedAndNotYetSavedSurviveTheTranslatorsWorkWithUndo() {
        val typed = CaptionEdits.retext(base, clip, "a", "Good evening church.")
        val step = CaptionSync.step(base, typed, translated(base, "t2", "b", "Asseyez-vous."))
        assertFalse(step.adopt)
        assertEquals("Good evening church.", step.captions.lines[0].text)
        assertEquals(listOf("Asseyez-vous."), french(step.captions))
    }

    @Test fun whatThePageChangedWinsAndWhatOnlyTheStoreChangedIsTaken() {
        val had = translated(translated(base, "t1", "a", "Bonjour."), "t2", "b", "Asseyez-vous.")
        val mine = CaptionTracks.edit(had, "fr", "t1", "Salut.")
        val theirs = CaptionTracks.edit(CaptionTracks.edit(had, "fr", "t1", "Coucou."), "fr", "t2", "Restez assis.")
        assertEquals(listOf("Salut.", "Restez assis."), french(CaptionSync.merge(had, mine, theirs)))
        // removed on the page: not brought back by the translator
        assertTrue(CaptionSync.merge(had, CaptionTracks.remove(had, "fr"), theirs).tracks.isEmpty())
    }

    @Test fun newCaptionsAreAdoptedOnlyWhenThePageChangedNothing() {
        val written = base.copy(lines = listOf(line("x", 0, "Amen.")), madeAt = 9)
        assertTrue(CaptionSync.step(base, base, written).adopt)
        val typed = CaptionEdits.retext(base, clip, "a", "Good evening church.")
        val step = CaptionSync.step(base, typed, written)
        assertFalse(step.adopt)
        assertEquals(listOf("Good evening church."), step.captions.lines.map { it.text })
    }
}
