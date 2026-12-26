package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.LayerOf
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clip Studio's "Replace video", and which of its windows speaks. */
class ReplaceTest {
    private val plain = listOf(VideoPart("v.mp4", 0, 50_000))
    private val pc = PhoneVideo("a.mkv", "c", "j", quality = "1080", path = "v.mp4", savedAt = 100)
    private val project = StudioProject("a.mkv|c", StudioProject.VIDEO, parts = plain)
    private val word = WordBlock("w", "title", "Hi", fromMs = 0, toMs = 1000)
    private val photo = PhotoBlock("p", "p.jpg", fromMs = 0, toMs = 1000)
    private val song = StudioExport.Music("song.m4a", "Song", 60_000)

    /** the phone's video after [p] replaced it */
    private fun replacedBy(p: StudioProject) = pc.copy(original = "v.mp4", words = p.words, photos = p.photos, madeOf = madeOf(p), savedAt = 200)

    @Test fun `replacing makes the full size`() {
        val made = replacementOf(project.copy(small = true), plain)
        assertFalse(made.small)
        // and the size chosen for a separate file is no change to the phone's video
        assertTrue(alreadyOnPhone(pc, plain, project.copy(small = true, dirty = true)))
    }

    @Test fun `any change to what is made replaces, also after a separate export`() {
        // a separate export leaves the project not dirty
        for (changed in listOf(project.copy(music = song), project.copy(soundVolume = 0.5f), project.copy(shape = StudioExport.Shape.SQUARE),
            project.copy(fill = false), project.copy(cover = "cover.jpg"), project.copy(words = listOf(word)), project.copy(photos = listOf(photo)),
            project.copy(parts = listOf(VideoPart("v.mp4", 0, 20_000))))) {
            assertFalse(changed.toString(), alreadyOnPhone(pc, plain, changed))
        }
    }

    @Test fun `nothing has changed only when the phone's video is this project`() {
        assertTrue(alreadyOnPhone(pc, plain, project))
        val withSong = project.copy(music = song)
        val v = replacedBy(withSong)
        assertTrue(alreadyOnPhone(v, plain, withSong.copy(fileName = "x", playheadMs = 5, updatedAt = 9, layers = listOf(LayerOf(1)))))
        // taking the music away again is a change to that video
        assertFalse(alreadyOnPhone(v, plain, project))
        // replaced before this was kept: what it has on it can't be told, so it may be made again
        assertFalse(alreadyOnPhone(pc.copy(original = "kept.mp4"), plain, project))
    }

    @Test fun `what was changed and only exported is still there on coming back`() {
        val exported = project.copy(words = listOf(word), dirty = false, updatedAt = 150)
        assertTrue(carriesOn(exported, pc, plain))
        // the PC's video came anew since: the studio opens on that
        assertFalse(carriesOn(exported, pc.copy(savedAt = 300), plain))
        assertTrue(carriesOn(exported.copy(dirty = true), pc.copy(savedAt = 300), plain))
    }

    @Test fun `the window in front speaks, the app when no other is open`() {
        val studio = Any(); val sheet = Any()
        assertTrue(MessageWindows.inFront(null))
        MessageWindows.opened(studio)
        assertFalse(MessageWindows.inFront(null)); assertTrue(MessageWindows.inFront(studio))
        MessageWindows.opened(sheet)
        assertFalse(MessageWindows.inFront(studio)); assertTrue(MessageWindows.inFront(sheet))
        MessageWindows.closed(sheet)
        assertTrue(MessageWindows.inFront(studio))
        MessageWindows.closed(studio)
        assertTrue(MessageWindows.inFront(null))
    }
}
