package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Shot
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.WordBlock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Leaving Clip Studio with something still going on: nothing of the person's is lost. */
class StudioLeavingTest {
    private val dir: File = Files.createTempDirectory("leaving").toFile()
    private val studio = File(dir, "studio")
    private val clip = Clip("c", 100_000, 130_000, createdAt = 0)
    private val rec = Recording("session-1", 0, session = true, clips = listOf(clip))

    @Before fun start() {
        StudioProjects.initIn(studio)
        StudioImports.scope = CoroutineScope(Dispatchers.Unconfined)
    }
    @After fun end() { StudioImports.scope = MainScope() }

    private fun file(name: String, age: Long = 0) = File(dir, name).apply { writeBytes(ByteArray(8)); if (age > 0) setLastModified(System.currentTimeMillis() - age) }
    private fun fresh() = StudioEditor(loadSound(newProject(rec, clip, null), clip)).also { StudioImports.opened(it) }
    private fun ui() = StudioUi(StudioCat.WORDS)
    /** the studio is left, as the screen does it */
    private fun leave(ed: StudioEditor) { leaveStudio(ed, ui()); StudioImports.closed(ed) }
    private fun kept(key: String) = runBlocking { StudioProjects.flush(); StudioProjects.initIn(studio); StudioProjects.load(key) }
    private val word = WordBlock("w", "title", "Grace that h", fromMs = 0, toMs = 5_000)

    @Test fun wordsStillBeingTypedAreKeptAndAreNoStep() {
        val ed = fresh()
        ed.setDraft(wordDraft(ed.project, word))
        assertFalse(ed.canUndo); assertFalse(ed.project.dirty)
        keepStudio(ed.project)
        val back = kept(ed.project.key)!!
        assertEquals(word, back.draft)
        assertTrue("it is in the list", back.holdsWork)
        assertEquals("opened again, the parts and the box's words are as they were", word, loadSound(back, clip).draft)
    }

    @Test fun cancelThrowsTypedWordsAwayAndANewProjectWithThem() {
        val ed = fresh()
        ed.setDraft(word); keepStudio(ed.project)
        ed.setDraft(null); keepStudio(ed.project)
        assertNull(kept(ed.project.key))
    }

    @Test fun aDraftIsOnlyWhatWouldBeLost() {
        val p = StudioProject("k|c", words = listOf(word))
        assertNull("opened and not changed", wordDraft(p, word))
        assertEquals("a change of a block", word.copy(text = "Grace"), wordDraft(p, word.copy(text = "Grace")))
        assertNull("a new one with nothing typed", wordDraft(p, word.copy(id = "n", text = "")))
    }

    @Test fun whatIsStillBeingCopiedLandsAfterLeaving() {
        val ed = fresh()
        val copy = CompletableDeferred<List<String>?>()
        StudioImports.bring(ed, { copy.await() }, { got -> copy(shots = withPhotos(shots, got)) })
        leave(ed)
        assertNull("nothing done in it yet", StudioProjects.load(ed.project.key))
        copy.complete(listOf("/p/a.jpg"))
        val back = kept(ed.project.key)!!
        assertEquals(listOf("/p/a.jpg"), back.shots.map { it.path })
        assertTrue(back.dirty)
    }

    @Test fun itLandsInTheProjectOpenedAgainMeanwhileAndOnce() {
        val first = fresh()
        first.edit { copy(words = words + word) }
        val copy = CompletableDeferred<List<String>?>()
        StudioImports.bring(first, { copy.await() }, { got -> copy(shots = withPhotos(shots, got)) })
        leave(first)
        val again = StudioEditor(StudioProjects.load(first.project.key)!!).also { StudioImports.opened(it) }
        copy.complete(listOf("/p/a.jpg"))
        assertEquals(listOf("/p/a.jpg"), again.project.shots.map { it.path })
        leave(again)
        assertEquals(listOf("/p/a.jpg"), kept(again.project.key)!!.shots.map { it.path })
    }

    @Test fun nothingLandsInADeletedProjectAndAFailedCopyChangesNothing() {
        val ed = fresh()
        ed.edit { copy(words = words + word) }
        val copy = CompletableDeferred<List<String>?>()
        StudioImports.bring(ed, { copy.await() }, { got -> copy(shots = withPhotos(shots, got)) })
        leave(ed)
        dropProject(ed.project, "c", emptyMap())
        copy.complete(listOf("/p/a.jpg"))
        assertNull(kept(ed.project.key))
        val other = fresh()
        StudioImports.bring(other, { null as List<String>? }, { got -> copy(shots = withPhotos(shots, got)) })
        assertTrue(other.project.shots.isEmpty())
    }

    @Test fun leavingInTheMiddleOfADragKeepsWhereItGot() {
        val ed = fresh()
        ed.edit { copy(words = listOf(word)) }
        ed.begin()
        ed.drag { copy(words = listOf(word.copy(fromMs = 2_000, toMs = 7_000))) }
        leave(ed)
        assertFalse(ed.dragging)
        assertEquals(2_000L, kept(ed.project.key)!!.words.single().fromMs)
    }

    @Test fun editAudioAndBackComesToTheSameProject() {
        val ed = fresh()
        ed.edit { copy(words = listOf(word)) }
        ClipStudioing.open(rec, clip)
        ClipStudioing.edit(ed.project)
        leave(ed) // Edit audio comes over it
        val shorter = clip.copy(endMs = 120_000)
        assertEquals("still this project", ed.project.key, ClipStudioing.project.value?.key)
        val back = loadSound(kept(ed.project.key)!!, shorter)
        assertEquals(listOf(word), back.words)
        assertEquals(20_000L, back.lengthMs)
        ClipStudioing.close()
    }

    @Test fun leavingDuringAnExportKeepsTheProjectAndOneFinishedAfterwardsIsNoted() {
        val ed = fresh()
        ed.edit { copy(words = listOf(word)) }
        val made = ed.project
        leave(ed) // the export is stopped with the screen
        assertTrue(kept(made.key)!!.dirty)
        // one that was already made is saved and noted though the studio is gone
        StudioImports.exported(made)
        assertFalse(kept(made.key)!!.dirty)
        // changed since: it still has something unexported
        val again = StudioEditor(kept(made.key)!!).also { StudioImports.opened(it) }
        again.edit { copy(shots = listOf(Shot("/p/b.jpg"))) }
        StudioImports.exported(made)
        assertTrue(again.project.dirty)
        leave(again)
    }

    @Test fun aPhotoAProjectUsesStaysWhenItsVideoGoes() {
        val used = file("photo-used.jpg"); val loose = file("photo-loose.jpg")
        val movie = file("video-720.mp4"); val plain = file("original-video-720.mp4")
        StudioProjects.save(StudioProject("a.mkv|c", StudioProject.VIDEO, photos = listOf(PhotoBlock("1", used.path, fromMs = 0, toMs = 1_000)), updatedAt = 1))
        val v = PhoneVideo("a.mkv", "c", "j", quality = "720", path = movie.path, original = plain.path,
            photos = listOf(PhotoBlock("1", used.path, fromMs = 0, toMs = 1_000), PhotoBlock("2", loose.path, fromMs = 0, toMs = 1_000)))
        // deleting the video, and fetching another size in its place, both come through here
        PhoneVideos.deleteFiles(v) { StudioProjects.usedFiles() }
        assertTrue(used.exists())
        assertFalse(loose.exists()); assertFalse(movie.exists()); assertFalse(plain.exists())
    }

    @Test fun theClearingAtStartTakesOnlyPhotosNothingUses() = runBlocking {
        val hour = 3_600_000L
        val used = file("photo-project.jpg", hour); val ofVideo = file("photo-video.jpg", hour)
        val loose = file("photo-loose.jpg", hour); val justNow = file("photo-new.jpg")
        StudioProjects.save(StudioProject("session-1|c|x", shots = listOf(Shot(used.path)), updatedAt = 1))
        val all = listOf(used, ofVideo, loose, justNow)
        StudioProjects.prune(emptySet(), keep = { true }, loose = all, alsoUsed = setOf(ofVideo.path)); StudioProjects.flush()
        assertEquals(listOf(true, true, false, true), all.map { it.exists() })
        // a project that can't be read may use anything: then nothing goes
        File(studio, "broken.json").writeText("{")
        val later = file("photo-later.jpg", hour)
        StudioProjects.prune(emptySet(), keep = { true }, loose = listOf(later)); StudioProjects.flush()
        assertTrue(later.exists())
    }
}
