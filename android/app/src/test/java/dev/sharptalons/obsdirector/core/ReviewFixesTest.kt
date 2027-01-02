package dev.sharptalons.obsdirector.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewFixesTest {
    private val probe = StudioExport.probe
    @After fun back() { StudioExport.probe = probe }

    @Test fun puttingTheExportTogetherOpensNoFile() {
        val opened = ArrayList<String>()
        StudioExport.probe = { opened += it; false }
        StudioExport.hasSound("/nowhere/never-looked-at.mp4")
        assertEquals("asked while the export is put together, on the main thread", emptyList<String>(), opened)
    }

    private fun line(from: Long, vararg words: String) =
        CaptionLine("a", from, from + words.size * 500L, words.mapIndexed { i, w -> CaptionWord(w, from + i * 500L, from + i * 500L + 500) })

    private fun moved(by: Long): List<CaptionLine> {
        var p = StudioProject("k", StudioProject.VIDEO, parts = listOf(VideoPart("v", 0, 10_000)), captions = CaptionStyle(on = true))
        p = Layers.moveCaptions(Layers.unlinkCaptions(p, ""), "", by)
        val lines = listOf(line(4_000, "one", "two", "three", "four"))
        return Layers.captionsOf(p) { Layers.CaptionSource(lines) { it.fromMs } }.map { it.line }
    }

    @Test fun wordsOfALineMovedOverAnEndStayInsideIt() {
        for (by in listOf(-5_200L, 4_800L)) {
            val line = moved(by).single()
            assertEquals("no word is lost", listOf("one", "two", "three", "four"), line.words.map { it.text })
            for (w in line.words) assertTrue("$by: ${w.text} ${w.fromMs}..${w.toMs} in ${line.fromMs}..${line.toMs}",
                w.fromMs >= line.fromMs && w.toMs <= line.toMs && w.toMs >= w.fromMs)
        }
    }

    @Test fun eachFileIsLookedIntoOnceAndAwayFromTheCaller() = kotlinx.coroutines.runBlocking {
        val opened = java.util.Collections.synchronizedList(ArrayList<String>())
        val caller = Thread.currentThread()
        StudioExport.probe = { opened += it; assertTrue(Thread.currentThread() !== caller); false }
        StudioExport.learnSounds(listOf("/nowhere/once.mp4", "/nowhere/once.mp4", ""))
        StudioExport.learnSounds(listOf("/nowhere/once.mp4"))
        assertEquals(listOf("/nowhere/once.mp4"), opened.toList())
        assertEquals(false, StudioExport.hasSound("/nowhere/once.mp4"))
    }

    @Test fun thePreviewIsSilentBeforeAFileBeginsAndAfterItEnds() {
        val f = java.io.File("sound.m4a")
        fun said(from: Long, to: Long, length: Long) = dev.sharptalons.obsdirector.audio.StudioPlayer.Piece.within(f, from, to, length)
            .map { Triple(it.file != null, it.fromMs, it.toMs) }
        // begins 2 s early: 2 s of silence, then the file from its start; as long as asked
        assertEquals(listOf(Triple(false, 0L, 2_000L), Triple(true, 0L, 3_000L)), said(-2_000, 3_000, 60_000))
        assertEquals(listOf(Triple(false, 0L, 1_000L)), said(-2_000, -1_000, 60_000))
        assertEquals(listOf(Triple(true, 500L, 900L)), said(500, 900, 60_000))
        assertEquals(listOf(Triple(true, 4_000L, 5_000L), Triple(false, 0L, 2_000L)), said(4_000, 7_000, 5_000))
        // its length not known: left as it is
        assertEquals(listOf(Triple(true, 4_000L, 7_000L)), said(4_000, 7_000, 0))
    }

    @Test fun anUnlinkedSoundOfAClipWhoseSoundBeginsLateStillSaysWhereItBegins() {
        // parts are the recording's times; the sound file's first moment is 12 s, the video's 10 s
        var p = StudioProject("k", StudioProject.VIDEO, soundBased = true,
            parts = listOf(VideoPart("", 10_000, 11_000, 10_000), VideoPart("", 11_000, 15_000, 11_000)))
        p = Layers.unlink(p, "") { "s" }
        assertEquals("this is the piece that begins before its file", listOf(10_000L to 15_000L), Layers.audioPlan(p).map { it.fromMs to it.toMs })
    }
}

