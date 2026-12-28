package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.ui.listSessions
import dev.sharptalons.obsdirector.ui.videoDays
import dev.sharptalons.obsdirector.ui.videosOnPc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Locale

/** Videos on the phone that no screen showed: every one is tied back to its clip, or listed on its own. */
class MissingVideosTest {
    private fun at(s: String) = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).parse(s)!!.time
    private val obsFile = "2026-12-27 10-00-00.mkv"
    private val start = at("2026-12-27 10-00-00")

    /** a session begun 2 minutes before OBS started recording */
    private fun session(vararg clips: Clip, obs: Boolean = true) = Recording("session-20261227-095800", start - 120_000, durationMs = 3_600_000, session = true,
        clips = clips.toList(), obs = if (obs) listOf(ObsSpan(obsFile, 120_000, 3_600_000, 0)) else emptyList())

    private fun video(clipId: String, fromMs: Long = 600_000, toMs: Long = 630_000, name: String = "Clip 3 – Welcome · 720p.mp4") =
        PhoneVideo(obsFile, clipId, "j", quality = "720", path = "/x/$clipId.mp4", name = name, lengthMs = toMs - fromMs, fromMs = fromMs, toMs = toMs)

    private fun clip(id: String, startMs: Long = 720_000, lengthMs: Long = 30_000, number: Int = 3, note: String = "Welcome", was: String = "") =
        Clip(id, startMs, startMs + lengthMs, number = number, note = note, was = was)

    private fun tie(vs: List<PhoneVideo>, recs: List<Recording>, gone: Set<String> = emptySet(), starts: Map<String, Long> = emptyMap()) =
        VideoTies.find(vs, recs, starts, gone)

    @Test fun aRenamedClipIsFoundByWas() =
        assertEquals(mapOf("$obsFile|old" to "new"), tie(listOf(video("old")), listOf(session(clip("new", was = "old")))))

    @Test fun aClipWithItsOwnIdNeedsNoTie() = assertEquals(emptyMap<String, String>(), tie(listOf(video("a")), listOf(session(clip("a")))))

    @Test fun aRebuiltClipIsFoundByItsTimes() =
        assertEquals(mapOf("$obsFile|old" to "new"), tie(listOf(video("old", name = "x.mp4")), listOf(session(clip("new", startMs = 728_000, note = "")))))

    @Test fun byTimesInASessionWithNoObsStretch() =
        assertEquals(mapOf("$obsFile|old" to "new"), tie(listOf(video("old", name = "x.mp4")), listOf(session(clip("new"), obs = false))))

    @Test fun noGuessBetweenTwo() =
        assertEquals(emptyMap<String, String>(), tie(listOf(video("old", name = "x.mp4")), listOf(session(clip("a", 718_000), clip("b", 724_000)))))

    @Test fun anotherLengthIsNotTheClip() =
        assertEquals(emptyMap<String, String>(), tie(listOf(video("old", name = "x.mp4")), listOf(session(clip("a", lengthMs = 50_000)))))

    @Test fun byNumberAndNoteWhenTheTimesSayNothing() {
        // a rebuilt session whose place in time was only estimated
        val recs = listOf(session(clip("new", startMs = 2_000_000), clip("other", startMs = 2_500_000, number = 4), obs = false))
        assertEquals(mapOf("$obsFile|old" to "new"), tie(listOf(video("old")), recs))
    }

    @Test fun aDeletedClipsVideoIsNotGivenToAnother() =
        assertEquals(emptyMap<String, String>(), tie(listOf(video("old")), listOf(session(clip("new"))), gone = setOf("old")))

    @Test fun aClipThatHasItsOwnVideoTakesNoOther() =
        assertEquals(emptyMap<String, String>(), tie(listOf(video("new"), video("old")), listOf(session(clip("new")))))

    @Test fun aSessionWithoutTheStretchStillShowsItsClipsVideo() {
        val r = session(clip("a"), obs = false)
        val (_, loose) = listSessions(listOf(r), emptyList(), emptyMap(), "Me", videos = setOf("$obsFile|a"))
        val kept = listSessions(listOf(r.copy(segments = listOf(AudioSeg("s.aac", 0, 3_600_000)))), emptyList(), emptyMap(), "Me", videos = setOf("$obsFile|a")).first
        assertEquals("$obsFile|a", (loose + kept.flatMap { it.clips }).first().videoKey)
        assertEquals("$obsFile|a", kept.single().clips.single().videoKey)
    }

    @Test fun anEntryWhoseWorkingFileIsGoneIsKeptAndBroughtBack() {
        val dir = Files.createTempDirectory("videos").toFile()
        val here = video("a").copy(path = File(dir, "a.mp4").apply { writeBytes(ByteArray(4)) }.path)
        val gone = video("b").copy(path = File(dir, "b.mp4").path, savedUri = "content://x/1", bytes = 6)
        val (kept, lost) = splitVideos(listOf(here, gone))
        assertEquals(listOf("a"), kept.map { it.clipId })
        assertEquals(listOf("b"), lost.map { it.clipId })
        assertTrue(copyBack(gone) { ByteArrayInputStream(byteArrayOf(1, 2, 3, 4, 5, 6)) })
        assertEquals(6, File(gone.path).length())
    }

    @Test fun aSavedCopyThatCannotBeReadLeavesNothingBehind() {
        val dir = Files.createTempDirectory("videos").toFile()
        val gone = video("b").copy(path = File(dir, "b.mp4").path, savedUri = "content://x/1")
        assertEquals(false, copyBack(gone) { null })
        assertEquals(false, copyBack(gone) { ByteArrayInputStream(ByteArray(0)) })
        assertEquals(0, dir.list()!!.size)
    }

    @Test fun listedByTheDayItWasSaved() {
        val now = at("2026-12-27 18-00-00")
        val days = videoDays(listOf(at("2026-12-25 09-00-00"), at("2026-12-27 09-00-00"), at("2026-12-26 09-00-00"), at("2026-12-27 12-00-00")), { it }, now, Locale.UK)
        assertEquals(listOf("Today", "Yesterday", "Friday 25 December 2026"), days.map { it.first.replace(",", "") })
        assertEquals(listOf(at("2026-12-27 12-00-00"), at("2026-12-27 09-00-00")), days[0].second)
    }

    @Test fun onThePcAreTheFinishedOnesNotHereNewestDoneFirst() {
        fun job(id: String, clip: String, state: String = "done", created: Long, done: Long = 0, kind: String = "") =
            VideoJob(id, obsFile, clip, 1, "", "", "", state, 1.0, "", "", created, kind, doneAt = done)
        val jobs = listOf(job("1", "a", created = 5), job("2", "b", created = 1, done = 9), job("3", "c", created = 2, done = 3), job("4", "d", "cutting", created = 8),
            job("5", "e", created = 8, kind = "phone"), job("6", "c", created = 1, done = 1))
        assertEquals(listOf("2", "3"), videosOnPc(jobs, setOf("$obsFile|a")).map { it.id })
    }
}
