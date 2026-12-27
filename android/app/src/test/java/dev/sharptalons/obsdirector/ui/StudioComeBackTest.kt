package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import dev.sharptalons.obsdirector.core.nextProjectName
import dev.sharptalons.obsdirector.core.studioKeeps
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Clip Studio's projects: everything made is in the clip's list, with all its work, also what the released version wrote. */
class StudioComeBackTest {
    private val words = listOf(WordBlock("w", "title", "Welcome", fromMs = 2_000, toMs = 7_000))
    private val dir: File = Files.createTempDirectory("comeback").toFile()
    private val studio = File(dir, "studio")
    private val clip = Clip("b2", 1_900_000, 3_400_000, createdAt = 0)
    private val obs = "2026-12-20 10-00-00.mkv"
    private val rec = Recording("session-before", 0, session = true, obs = listOf(ObsSpan(obs, 0, 4_000_000, 0)), clips = listOf(clip))
    private val inFile = Clip("c", 100_000, 130_000, createdAt = 0)

    private fun file(name: String) = File(dir, name).apply { writeBytes(ByteArray(16)) }
    private fun video(path: String, savedAt: Long = 0, clipId: String = "c") = PhoneVideo("a.mkv", clipId, "j", quality = "full", path = path,
        savedAt = savedAt, lengthMs = 30_000, fromMs = 100_000, toMs = 130_000)

    /** words and a cut (10..15 s gone), made on the video at [path] */
    private fun worked(path: String, dirty: Boolean) = StudioProject("a.mkv|c", StudioProject.VIDEO, 100_000, 130_000,
        parts = listOf(VideoPart(path, 0, 10_000, 100_000), VideoPart(path, 15_000, 30_000, 115_000)), words = words, dirty = dirty, updatedAt = 200)

    /** [text] as the released version left it in its folder */
    private fun released(name: String, text: String) { studio.mkdirs(); File(studio, name).writeText(text) }
    private fun releasedFiles() {
        released("session-before_b2-b9a49b36.json", SOUND)
        released("2026-12-20_10-00-00.mkv_b2-7d6e67c2.json", VIDEO)
        StudioProjects.initIn(studio)
    }
    private fun list() = runBlocking { listedProjects(rec, clip, emptyList()).also { StudioProjects.flush() } }
    private fun texts(p: StudioProject) = p.words.map { it.text }

    /** The user's case: words added, left without exporting, opened again. */
    @Test fun wordsAddedAndLeftAreInTheListWithTheirWords() = runBlocking {
        StudioProjects.initIn(studio)
        val new = newProject(rec, clip, null)
        val ed = StudioEditor(loadSound(new, clip))
        ed.edit { copy(words = this.words + this@StudioComeBackTest.words) }
        keepStudio(ed.project); StudioProjects.flush()
        StudioProjects.initIn(studio) // the app started again
        val back = list().single()
        assertEquals("Project 1", back.name)
        assertTrue(back.dirty)
        assertTrue("Welcome" in texts(loadSound(back, clip)))
    }

    /** What the released version wrote: the sound's project, hidden there once the clip's video came, and the video's. */
    @Test fun theReleasedVersionsProjectsAreAllThereWithTheirWork() {
        releasedFiles()
        val found = list()
        assertEquals(2, found.size)
        val sound = found.single { it.kind == StudioProject.SOUND }
        val onVideo = found.single { it.kind == StudioProject.VIDEO }
        assertTrue("Grace that holds" in texts(loadSound(sound, clip)))
        val v = PhoneVideo(obs, "b2", "j", quality = "full", path = file("sermon.mp4").path, lengthMs = 1_500_000, fromMs = 1_900_000, toMs = 3_400_000)
        val here = onVideo.copy(parts = onVideo.parts.map { it.copy(path = v.path) })
        assertEquals(listOf("On the video"), texts(loadVideo(v, clip, here)))
        // and with the file it names gone, on the video that is here
        assertEquals(listOf("On the video"), texts(loadVideo(v, clip, onVideo)))
        assertEquals("named by age", listOf("Project 2", "Project 1"), found.map { it.name })
        assertEquals("the name is kept", found.map { it.name }, list().map { it.name })
    }

    @Test fun anUntouchedOldProjectIsNotListedAndNotDeleted() {
        released("session-before_b2-b9a49b36.json", PLAIN_SOUND)
        released("2026-12-20_10-00-00.mkv_b2-7d6e67c2.json", PLAIN_VIDEO)
        StudioProjects.initIn(studio)
        assertTrue(list().isEmpty())
        runBlocking { StudioProjects.prune(emptySet(), keep = studioKeeps(listOf(rec))); StudioProjects.flush() }
        assertEquals(2, studio.listFiles { f -> f.name.endsWith(".json") }!!.size)
    }

    @Test fun aNewProjectWithNothingDoneIsNotKept() = runBlocking {
        StudioProjects.initIn(studio)
        val ed = StudioEditor(loadSound(newProject(rec, clip, null), clip))
        ed.setPlayhead(4_000); ed.setView("WORDS", 0.05f)
        keepStudio(ed.project); StudioProjects.flush()
        assertTrue(list().isEmpty())
    }

    @Test fun namesCountOnFromTheHighest() {
        assertEquals("Project 1", nextProjectName(emptyList()))
        assertEquals("Project 4", nextProjectName(listOf("Project 3", "Easter promo", "Project 1", "Project x")))
    }

    @Test fun severalProjectsOfAClipAreListedNewestFirstAndKept() = runBlocking {
        StudioProjects.initIn(studio)
        val a = StudioProject("session-before|b2|one", words = words, updatedAt = 5, name = "Project 1")
        val b = StudioProject("$obs|b2|two", StudioProject.VIDEO, words = words, updatedAt = 9, name = "Project 2")
        val other = StudioProject("session-before|zz|three", words = words, updatedAt = 7)
        listOf(a, b, other).forEach(StudioProjects::save)
        assertEquals(listOf(b.key, a.key), list().map { it.key })
        StudioProjects.prune(emptySet(), keep = studioKeeps(listOf(rec))); StudioProjects.flush()
        assertEquals(setOf(a.key, b.key), StudioProjects.all().map { it.key }.toSet())
    }

    @Test fun replacingTheVideoFromOneProjectLeavesTheOthersOnThePlainOne() = runBlocking {
        StudioProjects.initIn(studio)
        val from = "/v/video.mp4"; val to = "/v/original-video.mp4"
        fun on(id: String) = StudioProject("$obs|b2|$id", StudioProject.VIDEO, parts = listOf(VideoPart(from, 0, 5_000, 1_900_000)), words = words, updatedAt = 1)
        val sound = StudioProject("session-before|b2|s", parts = listOf(VideoPart("", 0, 5_000)), words = words, updatedAt = 1)
        listOf(on("mine"), on("other"), sound).forEach(StudioProjects::save)
        keepOthersPlain(on("mine").key, rec.file, "b2", from, to); StudioProjects.flush()
        assertEquals(listOf(to), StudioProjects.load(on("other").key)!!.parts.map { it.path })
        assertEquals("the one that replaces is its own business", listOf(from), StudioProjects.load(on("mine").key)!!.parts.map { it.path })
        assertEquals(sound, StudioProjects.load(sound.key))
        // one saved before this, on a video replaced since, is put on the plain one as it opens
        val v = video(file("video.mp4").path).copy(original = file("original-video.mp4").path)
        val old = worked(v.path, dirty = false)
        assertTrue(loadVideo(v, inFile, old).parts.all { it.path == v.original })
    }

    @Test fun workFromBeforeThereWereProjectsIsOneAndStaysDeleted() = runBlocking {
        StudioProjects.initIn(studio)
        val v = PhoneVideo(obs, "b2", "j", quality = "full", path = file("v.mp4").path, lengthMs = 30_000, savedAt = 50, words = words)
        val found = listedProjects(rec, clip, listOf(v))
        assertEquals(words, found.single().words)
        dropProject(found.single(), "b2", mapOf(v.key to v))
        assertTrue(listedProjects(rec, clip, listOf(v)).isEmpty())
    }

    @Test fun aRowIsSaidAtOnce() {
        val uk = java.util.Locale.UK
        fun at(d: Int, h: Int, m: Int) = java.util.Calendar.getInstance().apply { clear(); set(2026, 11, d, h, m) }.timeInMillis
        val p = StudioProject("k|c", StudioProject.VIDEO, parts = listOf(VideoPart("", 0, 42_000)), name = "Project 1", dirty = true, updatedAt = at(27, 14, 5))
        assertEquals("Project 1, video, 42 seconds, changed today at 14:05, not exported yet", projectSays(p, now = at(27, 20, 0), locale = uk))
        assertEquals("Yesterday, 14:05", changedWords(at(26, 14, 5), at(27, 9, 0), uk))
        assertEquals("21 December 2026", changedWords(at(21, 14, 5), at(27, 9, 0), uk))
        assertEquals("1 minute 5 seconds", lengthSays(65_000))
        assertEquals("1 hour 2 minutes", lengthSays(3_720_000))
    }

    @Test fun exportedWorkSurvivesTheVideoComingAnew() {
        val back = loadVideo(video(file("new-720.mp4").path, savedAt = 900), inFile, worked(file("old-1080.mp4").path.also { File(it).delete() }, dirty = false))
        assertEquals(words, back.words)
        assertEquals("the cut is still out", 25_000L, back.lengthMs)
    }

    @Test fun workOnAVideoThatIsGoneMovesToTheNewOne() {
        val new = file("new-720.mp4").path
        val back = loadVideo(video(new, savedAt = 900), inFile, worked(File(dir, "old-1080.mp4").path, dirty = true))
        assertTrue("parts on the file that is here: ${back.parts}", back.parts.all { it.path == new })
        assertEquals(words, back.words)
        assertEquals(25_000L, back.lengthMs)
    }

    @Test fun aWriteThatFailedIsNotForgotten() = runBlocking {
        val studio = File(dir, "studio")
        StudioProjects.initIn(studio)
        StudioProjects.save(StudioProject("k|c", words = words, updatedAt = 1)); StudioProjects.flush()
        // the file can't be replaced: something that can't be removed stands in its place
        val target = studio.listFiles { f -> f.name.endsWith(".json") }!!.single()
        target.delete(); File(target, "in-the-way").mkdirs()
        val newer = StudioProject("k|c", words = words + words[0].copy(id = "w2"), updatedAt = 2)
        var said = 0
        val usual = StudioProjects.onSaveFailed
        StudioProjects.onSaveFailed = { said++ }
        try {
            StudioProjects.save(newer); StudioProjects.flush()
            assertEquals("still what was last done", newer, StudioProjects.load("k|c"))
            StudioProjects.save(newer); StudioProjects.flush()
            assertEquals("said once, not at every try", 1, said)
            // room again: the next save writes it
            File(target, "in-the-way").delete(); target.delete()
            StudioProjects.save(newer); StudioProjects.flush()
            StudioProjects.initIn(studio)
            assertEquals(newer, StudioProjects.load("k|c"))
        } finally { StudioProjects.onSaveFailed = usual }
    }

    @Test fun theTabAndZoomAreKeptAndAreNotSteps() {
        val ed = StudioEditor(StudioProject("k|c"))
        ed.setView("WORDS", 0.05f)
        assertFalse(ed.canUndo); assertFalse(ed.project.dirty); assertEquals(0L, ed.project.updatedAt)
        ed.setView("WORDS", 0f)
        assertEquals("a zoom not known yet keeps the one there was", 0.05f, ed.project.timelineZoom, 0f)
        // an older project still loads, with the defaults
        val old = StudioProjects.json.decodeFromString<StudioProject>("""{"key":"k"}""")
        assertEquals("", old.tab); assertEquals(0f, old.timelineZoom, 0f)
    }
}

// as the released version (origin/main) wrote them
private const val SOUND = """{"key":"session-before|b2","kind":"sound","clipStart":1900000,"clipEnd":3400000,"clipSkips":[],"parts":[{"path":"","fromMs":1900000,"toMs":3400000,"fileMs":1900000,"still":false}],"words":[{"id":"991b6030","kind":"text","text":"Sermon","line2":"","look":"plain","fromMs":0,"toMs":4000,"x":-1.0,"y":0.86,"scale":1.0},{"id":"1db2915d","kind":"title","text":"Grace that holds","line2":"","look":"blue","fromMs":0,"toMs":5000,"x":-1.0,"y":-1.0,"scale":1.0}],"shots":[],"photos":[],"music":null,"shape":null,"fill":true,"zoom":true,"between":"DISSOLVE","soundVolume":1.0,"cover":"","layers":[{"id":1,"kind":"WORDS"},{"id":2,"kind":"PHOTOS"},{"id":3,"kind":"VIDEO"},{"id":4,"kind":"VIDEO_SOUND"},{"id":5,"kind":"MUSIC"}],"fileName":"","small":false,"playheadMs":0,"dirty":true,"updatedAt":1798376812928}"""
private const val VIDEO = """{"key":"2026-12-20 10-00-00.mkv|b2","kind":"video","clipStart":1900000,"clipEnd":3400000,"clipSkips":[],"parts":[{"path":"/data/files/videos/sermon.mp4","fromMs":0,"toMs":1500000,"fileMs":1900000,"still":false}],"words":[{"id":"f2e67aa2","kind":"title","text":"On the video","line2":"","look":"blue","fromMs":0,"toMs":5000,"x":-1.0,"y":-1.0,"scale":1.0}],"shots":[],"photos":[],"music":null,"shape":null,"fill":true,"zoom":true,"between":"DISSOLVE","soundVolume":1.0,"cover":"","layers":[{"id":1,"kind":"WORDS"},{"id":2,"kind":"PHOTOS"},{"id":3,"kind":"VIDEO"},{"id":4,"kind":"VIDEO_SOUND"},{"id":5,"kind":"MUSIC"}],"fileName":"","small":false,"playheadMs":0,"dirty":true,"updatedAt":1798376817588}"""
private const val PLAIN_SOUND = """{"key":"session-before|b2","kind":"sound","clipStart":1900000,"clipEnd":3400000,"clipSkips":[],"parts":[{"path":"","fromMs":1900000,"toMs":3400000,"fileMs":1900000,"still":false}],"words":[{"id":"cb52ac5f","kind":"text","text":"Sermon","line2":"","look":"plain","fromMs":0,"toMs":4000,"x":-1.0,"y":0.86,"scale":1.0}],"shots":[],"photos":[],"music":null,"shape":null,"fill":true,"zoom":true,"between":"DISSOLVE","soundVolume":1.0,"cover":"","layers":[{"id":1,"kind":"WORDS"},{"id":2,"kind":"PHOTOS"},{"id":3,"kind":"VIDEO"},{"id":4,"kind":"VIDEO_SOUND"},{"id":5,"kind":"MUSIC"}],"fileName":"","small":false,"playheadMs":0,"dirty":false,"updatedAt":0}"""
private const val PLAIN_VIDEO = """{"key":"2026-12-20 10-00-00.mkv|b2","kind":"video","clipStart":1900000,"clipEnd":3400000,"clipSkips":[],"parts":[{"path":"/data/files/videos/sermon.mp4","fromMs":0,"toMs":1500000,"fileMs":1900000,"still":false}],"words":[],"shots":[],"photos":[],"music":null,"shape":null,"fill":true,"zoom":true,"between":"DISSOLVE","soundVolume":1.0,"cover":"","layers":[{"id":1,"kind":"WORDS"},{"id":2,"kind":"PHOTOS"},{"id":3,"kind":"VIDEO"},{"id":4,"kind":"VIDEO_SOUND"},{"id":5,"kind":"MUSIC"}],"fileName":"","small":false,"playheadMs":0,"dirty":false,"updatedAt":0}"""
