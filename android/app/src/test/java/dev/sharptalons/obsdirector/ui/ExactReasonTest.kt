package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.VideoQueue
import dev.sharptalons.obsdirector.core.Skip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExactReasonTest {
    private val warning = "The last 0:45 of this clip isn't in the video: the recording stopped at 01:20:15."

    @Test fun `the PC's sentences go through as they are`() {
        for ((code, said) in listOf(
            "nothing_captured" to "There is nothing to extract: the recording stopped at 01:20:15, before this clip began at 01:21:00.",
            "piece_damaged" to "The recording is damaged between 01:20:15 and 01:20:45.",
            "disk_full" to "There are 200 MB free on drive E: and this video needs about 1.4 GB.",
            "recording_missing" to "The PC can't find 2026-12-24 19-00-00.mkv. It was in drive E: when OBS recorded it.",
            "recording_unreadable" to "The recording 2026-12-24 19-00-00.webm is damaged between 01:20:15 and 01:20:45.",
        )) assertEquals(said, failure(said, code, false, 0).line)
    }

    @Test fun `a recording's name never hides the PC's sentence`() {
        for (name in listOf("Service [HD].webm", "codec test.mkv", "Christmas! .webm", "Webm and ffmpeg tips.mp4", "codec notes for the service…")) {
            for (said in listOf("The recording $name was moved, renamed or deleted.", "The recording file $name is empty: nothing was written into it.",
                "The PC can't read the recording $name. Try playing it on the PC to see if it's damaged."))
                assertEquals(said, failure(said, "recording_unreadable", false, 0).line)
        }
        // a path or a tool's words after "recording" are still held back
        for (said in listOf("The recording C:\\Videos\\x.mkv was moved.", "Lost the recording: moov atom not found in x.mp4", "The recording had invalid data."))
            assertEquals("The PC couldn't read part of the recording. Check it plays at 00:00:00 on the PC.", failure(said, "piece_damaged", false, 0).line)
    }

    @Test fun `technical words still don't`() {
        for (said in listOf("ffmpeg: moov atom not found", "Can't open E:\\Recordings\\2026-12-24 19-00-00.mkv", "error reading /home/a/x.mkv"))
            assertEquals("The PC couldn't read part of the recording. Check it plays at 00:00:00 on the PC.", failure(said, "piece_damaged", false, 0).line)
    }

    @Test fun `no folder path reaches the screen, file names do`() {
        for (path in listOf("D:/Videos/x.mkv", "/x.mkv", "Videos/x.mkv", "E:\\Recordings\\x.mkv", "\\Recordings\\x.mkv", "/home/a", "D:/x.mkv")) {
            val why = failure("Can't open $path now.", "piece_damaged", false, 0)
            assertEquals(path, "The PC couldn't read part of the recording. Check it plays at 00:00:00 on the PC.", why.line)
        }
        for (said in listOf("Can't open x.mkv now.", "Stop and/or restart it.", "There is no room on drive E: now."))
            assertEquals(said, failure(said, "disk_full", false, 0).line)
        assertEquals("Can't open x.mkv: Invalid data", noFolders("Can't open D:/My Videos/x.mkv: Invalid data"))
        assertEquals("x.mkv: moov atom not found", noFolders("C:\\Users\\Jo Smith\\Videos\\x.mkv: moov atom not found"))
        assertEquals("error reading x.mkv", noFolders("error reading /home/a/x.mkv"))
        assertEquals("frames 3/4 and/or more", noFolders("frames 3/4 and/or more"))
    }

    @Test fun `0 45 missing`() {
        assertEquals("0:45 missing", missingWords(warning, listOf(Skip(0, 30_000), Skip(50_000, 65_200))))
        assertEquals("0:01 missing", missingWords(warning, listOf(Skip(0, 300))))
        assertNull(missingWords("", listOf(Skip(0, 30_000))))
        assertNull(missingWords(warning, emptyList()))
    }

    private fun facts(job: String?, warning: String = "", gap: String? = null) =
        VideoFacts(canExtract = true, controller = true, job = job, warning = warning, missing = if (warning.isEmpty()) null else "0:45 missing", notRecorded = gap)

    @Test fun `a finished video with a warning is ready, not failed, and Download works`() {
        val card = videoCard(facts("done", warning, gap = "gap"))!!
        assertEquals(VideoStep.READY, card.step)
        assertEquals(VideoAct.DOWNLOAD, card.act)
        assertEquals(warning, card.warn)
        assertEquals("0:45 missing", card.missing)
    }

    @Test fun `before there is a video the card says what wasn't recorded`() {
        for (job in listOf(null, "waiting", "cutting", "failed")) assertEquals("gap", videoCard(facts(job, gap = "gap"))!!.warn)
        assertNull(videoCard(facts("done", gap = "gap"))!!.warn)
        assertNull(videoCard(facts(null))!!.warn)
    }

    // the same cases as the browser's notRecordedMs (web/app.js)
    private fun span(from: Long, to: Long, file: String = "a.mkv") = ObsSpan(file, from, to, 0)
    private fun gap(spans: List<ObsSpan>, from: Long = 10_000, to: Long = 70_000, vararg cuts: Skip) =
        notRecordedMs(Clip("c", from, to, skips = cuts.toList()), spans)

    @Test fun `what of a clip wasn't recorded`() {
        assertEquals(0, gap(listOf(span(0, 100_000))))
        // the recording stopped early
        assertEquals(40_000, gap(listOf(span(0, 30_000))))
        // a pause, and a late start
        assertEquals(20_000, gap(listOf(span(0, 30_000), span(50_000, 100_000))))
        assertEquals(15_000, gap(listOf(span(25_000, 100_000))))
        // cut-outs aren't missing
        assertEquals(10_000, gap(listOf(span(0, 30_000), span(50_000, 100_000)), cuts = arrayOf(Skip(30_000, 40_000))))
        // split across two files
        assertEquals(0, gap(listOf(span(0, 40_000), span(40_400, 100_000, "b.mkv"))))
        assertEquals(0, gap(listOf(span(40_000, 100_000, "b.mkv"), span(0, 40_000))))
        // under a second
        assertEquals(0, gap(listOf(span(0, 69_001))))
        assertEquals(1_000, gap(listOf(span(0, 69_000))))
        // not recorded at all
        assertEquals(60_000, gap(emptyList()))
    }

    @Test fun `its words`() {
        assertEquals("0:40 of this clip wasn't recorded, so it won't be in the video.", notRecordedWords(40_200))
        assertNull(notRecordedWords(0))
    }

    private val said = "0:40 of this clip isn't in the video: it wasn't recorded."

    @Test fun `a finished video of the recorded part only says what isn't in it`() {
        val ready = videoCard(facts("done").copy(unrecorded = 40_200))!!
        assertEquals(said, ready.warn); assertEquals("0:40 missing", ready.missing)
        // downloaded, also with the job gone from the PC's list
        for (job in listOf(null, "done")) {
            val here = videoCard(facts(job).copy(onPhone = true, canExtract = job != null, unrecorded = 40_000))!!
            assertEquals(said, here.warn); assertEquals("0:40 missing", here.missing)
        }
        // the PC's own warning wins: never both
        val pc = videoCard(facts("done", warning).copy(unrecorded = 40_000))!!
        assertEquals(warning, pc.warn); assertEquals("0:45 missing", pc.missing)
        // while another is being made, the line about what will be
        assertEquals("gap", videoCard(facts("cutting", gap = "gap").copy(onPhone = true, unrecorded = 40_000))!!.warn)
        assertNull(videoCard(facts("done"))!!.warn)
    }

    @Test fun `what of the clip a video lacks, only when it was made of the recorded part`() {
        val clip = Clip("c", 30_000, 90_000)
        val recs = listOf(Recording("s", 0, session = true, obs = listOf(ObsSpan("a.mkv", 0, 50_000, 0)), clips = listOf(clip)))
        fun lacks(made: Clip, id: String = "c") = unrecordedInVideo(recs, "a.mkv", id, { it.obsSpans() }) { it == VideoQueue.cut(made) }
        assertEquals(40_000, lacks(Clip("c", 30_000, 50_000)))
        // an older cut of the clip, or one that was never trimmed: nothing is said of it
        assertEquals(0, lacks(Clip("c", 30_000, 45_000)))
        assertEquals(0, lacks(clip))
        assertEquals(0, lacks(Clip("c", 30_000, 50_000), "someone else's"))
    }
}
