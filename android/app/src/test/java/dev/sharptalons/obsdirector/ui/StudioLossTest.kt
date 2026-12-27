package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.FollowTap
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.Shot
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Ways work could still be lost: saving a video while editing on, saving an old copy over a newer one, and a failing write. */
class StudioLossTest {
    private val studio = File(Files.createTempDirectory("loss").toFile(), "studio")
    private val key = "a.mkv|c|p"
    private fun word(id: String) = WordBlock(id, "title", id, fromMs = 0, toMs = 1_000)
    private val from = "/v/video.mp4"
    private val to = "/v/original-video.mp4"
    private val asked = StudioProject(key, StudioProject.VIDEO, parts = listOf(VideoPart(from, 0, 10_000, 0)), words = listOf(word("one")), updatedAt = 5, dirty = true)
    private val made = asked.copy(parts = listOf(VideoPart(to, 0, 10_000, 0)))

    @Before fun start() = StudioProjects.initIn(studio)
    private fun disk() = runBlocking { StudioProjects.flush(); StudioProjects.initIn(studio); StudioProjects.load(key)!! }

    @Test fun whatWasDoneWhileTheVideoWasSavedStays() {
        val ed = StudioEditor(asked).also { StudioImports.opened(it) }
        // meanwhile: more words, a photo, a cut
        ed.edit { copy(words = words + word("two"), photos = listOf(PhotoBlock("p", "/p.jpg", fromMs = 0, toMs = 1_000)), parts = listOf(VideoPart(from, 2_000, 10_000, 2_000))) }
        assertFalse("the studio stays", StudioImports.replaced(asked, made, from, to))
        assertEquals(listOf("one", "two"), ed.project.words.map { it.id })
        assertEquals(1, ed.project.photos.size)
        assertEquals("only the paths moved", listOf(VideoPart(to, 2_000, 10_000, 2_000)), ed.project.parts)
        assertTrue("not exported yet", ed.project.dirty)
        StudioImports.closed(ed)
        assertEquals(2, disk().words.size)
    }

    @Test fun theSameWhenItWasLeftMeanwhile() {
        StudioProjects.save(asked.copy(words = asked.words + word("two")))
        assertFalse(StudioImports.replaced(asked, made, from, to))
        val back = disk()
        assertEquals(2, back.words.size)
        assertEquals(listOf(to), back.parts.map { it.path })
        assertTrue(back.dirty)
    }

    @Test fun withNothingChangedItIsAsBefore() {
        val ed = StudioEditor(asked).also { StudioImports.opened(it) }
        // parts to be made may differ from the project's: "save with parts removed"
        val shorter = made.copy(parts = listOf(VideoPart(to, 0, 6_000, 0)))
        ed.setPlayhead(3_000)
        assertTrue(StudioImports.replaced(asked, shorter, from, to))
        assertEquals(shorter.parts, ed.project.parts)
        assertFalse(ed.project.dirty)
        StudioImports.closed(ed)
    }

    @Test fun renamingKeepsWhatLandedSinceTheBoxWasOpened() {
        StudioProjects.save(asked.copy(name = "Project 1"))
        val opened = StudioProjects.load(key)!!
        StudioImports.land(key) { copy(shots = listOf(Shot("/p/late.jpg"))) }
        renameProject(opened, "Easter promo")
        val back = disk()
        assertEquals("Easter promo", back.name)
        assertEquals(1, back.shots.size)
    }

    @Test fun givingANameKeepsWhatLandedSinceTheListWasRead() {
        StudioProjects.save(asked)
        val found = listOf(StudioProjects.load(key)!!)
        StudioImports.land(key) { copy(shots = listOf(Shot("/p/late.jpg"))) }
        keepNames(found, listOf(found[0].copy(name = "Project 1")))
        val back = disk()
        assertEquals("Project 1", back.name)
        assertEquals(1, back.shots.size)
    }

    @Test fun aWriteWhoseRenameFailsNeverTakesTheGoodFile() = runBlocking {
        StudioProjects.save(asked); StudioProjects.flush()
        val usual = StudioProjects.replace; val said = StudioProjects.onSaveFailed
        StudioProjects.replace = { _, _ -> throw java.io.IOException("no room") }; StudioProjects.onSaveFailed = {}
        try {
            StudioProjects.save(asked.copy(name = "newer")); StudioProjects.flush()
            StudioProjects.initIn(studio)
            assertEquals("the good copy is still there", asked, StudioProjects.load(key))
        } finally { StudioProjects.replace = usual; StudioProjects.onSaveFailed = said }
    }

    @Test fun aWholeTemporaryFileAloneIsRead() = runBlocking {
        StudioProjects.save(asked); StudioProjects.flush()
        val file = studio.listFiles { f -> f.name.endsWith(".json") }!!.single()
        assertTrue(file.renameTo(File(studio, file.name + ".tmp")))
        StudioProjects.initIn(studio)
        assertEquals(asked, StudioProjects.load(key))
        assertEquals(listOf(asked), StudioProjects.all())
        assertTrue(StudioProjects.exists(key))
        // the next save puts it in place, and a delete takes both
        StudioProjects.save(asked.copy(name = "newer")); StudioProjects.flush()
        assertEquals(listOf(file.name), studio.listFiles { f -> f.isFile }!!.map { it.name })
        StudioProjects.delete(key); StudioProjects.flush()
        assertTrue(studio.listFiles { f -> f.isFile }!!.isEmpty())
    }

    /** What is being written just then is neither missing from the list nor listed as it was before, and its photos count as used. */
    @Test fun aProjectBeingWrittenIsNeverMissing() = runBlocking {
        repeat(1_500) { i ->
            val p = asked.copy(key = "a.mkv|c|n${i % 40}", name = "v$i", photos = listOf(PhotoBlock("p", "/p$i.jpg", fromMs = 0, toMs = 1_000)))
            StudioProjects.save(p)
            if (i % 2 == 0) assertEquals("round $i", p.name, StudioProjects.all().find { it.key == p.key }?.name)
            else assertTrue("round $i", "/p$i.jpg" in StudioProjects.usedFiles())
        }
        StudioProjects.flush()
    }

    private val tap = FollowTap(from, 0, 1_000, 0.2, 0.5)

    @Test fun aTappedPersonGoesAlongToThePlainCopy() {
        val pressed = asked.copy(track = true, follows = listOf(tap))
        val ed = StudioEditor(pressed).also { StudioImports.opened(it) }
        assertTrue(StudioImports.replaced(pressed, pressed.copy(parts = made.parts), from, to))
        assertEquals(listOf(tap.copy(path = to)), ed.project.follows)
        StudioImports.closed(ed)
        assertEquals(listOf(tap.copy(path = to)), disk().follows)
    }

    @Test fun andWhenTheStudioWasLeft() {
        val pressed = asked.copy(track = true, follows = listOf(tap))
        StudioProjects.save(pressed)
        assertTrue(StudioImports.replaced(pressed, pressed.copy(parts = made.parts), from, to))
        assertEquals(listOf(tap.copy(path = to)), disk().follows)
    }

    /** The mark kept with the video is of the project as it then is, or the next look would take it for changed. */
    @Test fun theMarkKeptWithTheVideoHasTheTapOnThePlainCopy() {
        val pressed = asked.copy(track = true, follows = listOf(tap))
        val v = PhoneVideo("a.mkv", "c", "j", quality = "full", path = from)
        val saved = savedVideo(v, Clip("c", 0, 10_000), to, made.parts, made.parts, pressed, "", 10_000, 1, "", 1)
        StudioProjects.save(pressed)
        StudioImports.replaced(pressed, pressed.copy(parts = made.parts), from, to)
        assertEquals(saved.madeOf, madeOf(disk().copy(small = false)))
    }
}
