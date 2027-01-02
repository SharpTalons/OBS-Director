package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.ui.StaleLine
import dev.sharptalons.obsdirector.ui.keepMine
import dev.sharptalons.obsdirector.ui.translateAgain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** What the review of the second captions found. */
class SecondReviewTest {
    @get:Rule val tmp = TemporaryFolder()
    private val net = object : CaptionModel.Net {
        var asked = 0
        override fun online() = false
        override fun unmetered() = true
        override fun connect(url: URL): HttpURLConnection { asked++; throw java.io.IOException("no network") }
    }

    private fun line(id: String, from: Long, text: String) = CaptionLine(id, from, from + 2000, listOf(CaptionWord(text, from, from + 500)))

    /** two sentences, both in French; the first was corrected and its English changed since */
    private val stored = Captions("c1", "en", 0, 60_000, listOf(line("a", 0, "Amen."), line("b", 10_000, "Welcome.")), tracks = listOf(CaptionTrack("fr", listOf(
        TrackLine("fa", listOf("a"), "Amen !", "So be it.", TrackState.CORRECTED), TrackLine("fb", listOf("b"), "Bienvenue.", "Welcome.")))))

    @Before fun fresh() {
        CaptionStore.forget()
        CaptionStore.load(tmp.newFolder("captions"))
        Languages.forTests = mapOf("en-fr" to listOf(Languages.File("en-fr", "model", 1, "0".repeat(64), 1, "0".repeat(64), "https://example.org/model.gz")))
        LanguageStore.forTests(tmp.newFolder("models"), null, net)
        Translator.forget()
        CaptionStore.save(stored)
    }

    @After fun leave() {
        Translator.forget()
        LanguageStore.cancel(listOf("en-fr"))
        LanguageStore.settle()
        SafeWrite.flush()
        CaptionStore.forget()
        Languages.forTests = null
    }

    private fun french() = CaptionStore.of("c1")!!.tracks.single().lines.associate { it.of.single() to it.text }
    private fun change(change: (Captions) -> Captions) { CaptionStore.save(change(CaptionStore.of("c1")!!)) }
    private val stale = StaleLine("c1", "fr", "fa", "English changed")

    @Test fun undoingTranslateAgainPutsBackItsLineAndNothingElse() {
        val undo = translateAgain(stale)!!
        assertEquals(mapOf("b" to "Bienvenue."), french())
        // meanwhile the other line is corrected and a caption's words change
        change { CaptionTracks.edit(it, "fr", "fb", "Soyez les bienvenus.") }
        change { it.copy(lines = listOf(it.lines[0], line("b", 10_000, "Welcome all."))) }
        undo()
        assertEquals(mapOf("a" to "Amen !", "b" to "Soyez les bienvenus."), french())
        assertEquals("Welcome all.", CaptionStore.of("c1")!!.lines[1].text)
    }

    @Test fun undoLeavesATranslationThePersonHasWrittenSince() {
        val undo = translateAgain(stale)!!
        change { it.copy(tracks = listOf(CaptionTrack("fr", it.tracks[0].lines + TrackLine("new", listOf("a"), "Ainsi soit-il.", "Amen.", TrackState.CORRECTED)))) }
        undo()
        assertEquals("Ainsi soit-il.", french()["a"])
    }

    /** What [act] does while another thread is saving [words]: nothing of what was saved may be lost. */
    private fun whileSaving(act: () -> Unit) {
        // a clip being generated again over captions it has: what Cancel takes back
        change { CaptionEdits.release(it.copy(byHand = true)) }
        assertTrue(CaptionEdits.writingAgain(CaptionStore.of("c1")!!))
        val other = Thread { act() }
        synchronized(CaptionStore) {
            other.start()
            Thread.sleep(300)
            change { it.copy(lines = it.lines + line("c", 20_000, "Saved meanwhile.")) }
        }
        other.join(5_000)
        assertEquals(listOf("a", "b", "c"), CaptionStore.of("c1")!!.lines.map { it.id })
    }

    @Test fun cancellingCaptionsDoesNotWipeWordsSavedMeanwhile() = whileSaving { CaptionMaker.cancel("c1") }

    @Test fun tryAgainFromTheQueueDoesNotWipeWordsSavedMeanwhile() =
        whileSaving { Work.again(Task("cap:c1", WorkKind.CAPTIONS, "Welcome", state = WorkState.NEEDS_YOU, clipId = "c1")) }

    @Test fun keepMineKeepsWhatWasSavedMeanwhile() {
        val other = Thread { keepMine(stale) }
        synchronized(CaptionStore) {
            other.start(); Thread.sleep(300)
            change { CaptionTracks.edit(it, "fr", "fb", "Soyez les bienvenus.") }
        }
        other.join(5_000)
        assertEquals("Soyez les bienvenus.", french()["b"])
    }

    @Test fun aLanguageDownloadIsGatheredAndItsKeysWork() {
        assertTrue(Work.languageDownloads().isEmpty())
        val row = { Task("dl:lang-en-fr", WorkKind.DOWNLOAD, "French", state = WorkState.NEEDS_YOU) }
        Work.again(row())
        LanguageStore.settle()
        val failed = Work.languageDownloads().single()
        assertEquals(listOf("lang-en-fr", "French", true, "No internet"), listOf(failed.key, failed.name, failed.language, failed.state.why))
        val before = net.asked
        Work.again(row())
        LanguageStore.settle()
        Work.cancel(row())
        LanguageStore.settle()
        assertTrue("Cancel takes it off the list", Work.languageDownloads().isEmpty())
        assertTrue(net.asked >= before)
    }

    @Test fun aCancelledTranslationStaysListedWhileItsCaptionsStillWait() {
        val clips = mapOf("1" to ClipFact("Welcome", "Sunday", 0, "a.mkv", 60.0))
        for (captions in listOf(CaptionState.Waiting("Waiting until you stop monitoring", true), CaptionState.Making(20))) {
            val rows = WorkQueue.tasks(WorkInput(clips = clips, captions = mapOf("1" to captions),
                translations = listOf(Translation("1", "fr", "French", pending = false, stopped = true))))
            val french = rows.single { it.kind == WorkKind.TRANSLATE }
            assertEquals(listOf(WorkState.STOPPED, "Translation cancelled", WorkKey.DO_IT), listOf(french.state, french.why, french.action))
        }
    }

    @Test fun aTranslatorThatStoppedIsTriedOnceMoreByItself() {
        val clips = mapOf("1" to ClipFact("Welcome", "Sunday", 0, "a.mkv", 60.0))
        val brain = WorkBrain(object : WorkBrain.Store {
            override fun read(): String? = null
            override fun write(text: String) {}
            override fun speeds(kind: String) = ""
            override fun keepSpeeds(kind: String, text: String) {}
        })
        fun look(why: String) = brain.look(WorkInput(clips = clips, translations = listOf(Translation("1", "fr", "French", true, failed = why))), true, true)
        val first = look(Translator.STOPPED_WORKING)
        assertEquals(listOf("tr:1|fr"), first.again.map { it.id })
        val second = look(Translator.STOPPED_WORKING)
        assertTrue("once only", second.again.isEmpty())
        assertEquals("$TRIED · ${Translator.STOPPED_WORKING}", second.tasks.single().why)
        assertTrue("a file that was deleted is not fetched by itself", look(Translator.deleted("French")).again.isEmpty())
    }

    @Test fun aFileThatIsGoneOrCannotBeReadIsSaidByName() {
        val p = StudioProject("k", StudioProject.VIDEO, parts = listOf(VideoPart("/v/clip.mp4", 0, 10_000), VideoPart("/v/choir.mp4", 0, 5_000, src = "B")),
            photos = listOf(PhotoBlock("ph", "/p/one.png", fromMs = 0, toMs = 2_000)), music = StudioExport.Music("/s/song.mp3", "Morning song", 60_000))
        fun said(bad: String, fault: ExportFiles.Fault, project: StudioProject = p) =
            ExportFiles.unusable(project, { if (it.src == "B") "Choir" else "Clip 5" }, null) { path, _ -> fault.takeIf { path == bad } }
        assertEquals("The song 'Morning song' isn't on this phone any more. Take it out or add it again.", said("/s/song.mp3", ExportFiles.Fault.GONE))
        assertEquals("The video 'Choir' can't be read. Take it out or add it again.", said("/v/choir.mp4", ExportFiles.Fault.UNREADABLE))
        assertEquals("The photo 'Photo 1' isn't on this phone any more. Take it out or add it again.", said("/p/one.png", ExportFiles.Fault.GONE))
        assertNull(said("/nothing", ExportFiles.Fault.GONE))
        // muted and hidden: not in the video, so not asked for
        assertNull(said("/s/song.mp3", ExportFiles.Fault.GONE, Layers.withTrack(p, Layers.MUSIC, Track(mute = true))))
        val sound = p.copy(parts = listOf(VideoPart("", 0, 10_000)), photos = emptyList(), music = null)
        assertEquals("The clip's sound isn't on this phone any more. Take it out or add it again.",
            ExportFiles.unusable(sound, { "" }, "/c/sound.m4a" to "the clip's sound") { _, _ -> ExportFiles.Fault.GONE })
    }
}
