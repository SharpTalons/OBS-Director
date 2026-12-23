package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoEditTest {
    @Test fun keptLeavesOutCutOuts() {
        assertEquals(listOf(0L to 10_000L, 15_000L to 30_000L), VideoEdit.kept(0, 30_000, listOf(Skip(10_000, 15_000))))
    }

    @Test fun minusFindsWhatLeft() {
        val had = listOf(0L to 30_000L)
        val now = VideoEdit.kept(0, 26_000, listOf(Skip(10_000, 12_000)))
        assertEquals(listOf(10_000L to 12_000L, 26_000L to 30_000L), VideoEdit.minus(had, now))
    }

    @Test fun withoutClosesTheGaps() {
        val parts = listOf(VideoPart("a", 0, 2_000), VideoPart("a", 2_000, 32_000, fileMs = 100_000))
        val out = VideoEdit.without(parts, listOf(12_000L to 14_000L))
        assertEquals(30_000L, out.sumOf { it.lengthMs })
        assertEquals(110_000L, out[1].fileMs + out[1].lengthMs)
        assertEquals(112_000L, out[2].fileMs)
    }

    @Test fun wordsMoveWithTheirPicture() {
        val old = listOf(VideoPart("a", 0, 30_000, fileMs = 0))
        val now = listOf(VideoPart("a", 0, 10_000, fileMs = 0), VideoPart("p", 0, 6_000, fileMs = 10_000), VideoPart("a", 10_000, 30_000, fileMs = 16_000))
        val w = WordBlock("1", "lower", "Pastor", fromMs = 20_000, toMs = 25_000)
        val moved = VideoEdit.moveWords(listOf(w), old, now).single()
        assertEquals(26_000L, moved.fromMs)
        assertEquals(31_000L, moved.toMs)
    }

    @Test fun aPhotoInACutPartMovesOrGoes() {
        val old = listOf(VideoPart("a", 0, 30_000, fileMs = 0))
        val removed = listOf(10_000L to 16_000L)
        val now = VideoEdit.without(old, removed)
        val inCut = PhotoBlock("2", "p2", fromMs = 11_000, toMs = 15_000)
        val after = PhotoBlock("3", "p3", fromMs = 20_000, toMs = 25_000)
        assertEquals(listOf(inCut), VideoEdit.photosIn(listOf(inCut, after), removed))
        // left out: only the later one stays, moved up with its picture
        val gone = VideoEdit.movePhotos(listOf(inCut, after), old, now)
        assertEquals(listOf("3"), gone.map { it.id })
        assertEquals(14_000L, gone.single().fromMs)
        // kept: it shows for as long as before, from where the cut was
        val kept = VideoEdit.movePhotos(listOf(inCut), old, now, setOf("2")).single()
        assertEquals(10_000L, kept.fromMs)
        assertEquals(14_000L, kept.toMs)
    }

    @Test fun aPhotoFadesInAndOut() {
        val p = PhotoBlock("1", "p", fromMs = 1_000, toMs = 6_000)
        assertEquals(0f, VideoEdit.showing(p, 500), 0.001f)
        assertEquals(0.5f, VideoEdit.showing(p, 1_250), 0.001f)
        assertEquals(1f, VideoEdit.showing(p, 3_000), 0.001f)
        assertEquals(1f, VideoEdit.showing(p.copy(fade = false), 1_000), 0.001f)
        assertEquals(0f, VideoEdit.besideAmount(listOf(p), 3_000), 0.001f)
        assertEquals(1f, VideoEdit.besideAmount(listOf(p.copy(look = "beside")), 3_000), 0.001f)
    }

    // an extracted video: 2 s of extra time, then the clip (the recording's 100-110 s), then 2 s of extra time
    private val extracted = listOf(VideoPart("/v.mp4", 0, 2_000), VideoPart("/v.mp4", 2_000, 12_000, fileMs = 100_000), VideoPart("/v.mp4", 12_000, 14_000))
    private val rec = Recording("a.mkv", 0)
    private fun video(parts: List<VideoPart>, cutOut: List<Skip> = emptyList()) =
        PhoneVideo("a.mkv", "c", "job", quality = "720", path = "/v.mp4", fromMs = 100_000, toMs = 110_000, parts = parts, cutOut = cutOut)
    private fun change(v: PhoneVideo, clip: Clip = Clip("c", 100_000, 110_000)) = VideoEdit.change(v, clip, rec, clip)

    @Test fun anUntouchedVideoHasNoChange() {
        assertEquals(true, change(video(extracted)).none)
    }

    @Test fun whatThePersonTrimmedOrDeletedIsNotTheSoundChanging() {
        // 3 s cut off the start of the clip's part, then the whole part deleted: without a note of it the sound looks longer than the video
        val trimmed = Cuts.trimStart(extracted, 1, 5_000, 0)
        assertEquals(103_000L, trimmed[1].fileMs)
        assertEquals(3_000L, change(video(trimmed)).grew)
        val cut = Cuts.dropped(extracted, trimmed)
        assertEquals(true, change(video(trimmed, cut.map { Skip(it.first, it.second) })).none)
        val deleted = Cuts.delete(extracted, 1)
        val gone = Cuts.dropped(extracted, deleted).map { Skip(it.first, it.second) }
        assertEquals(true, change(video(deleted, gone)).none)
        // a cut from the middle, and a trim from the end
        val middle = Cuts.cutRange(extracted, 5_000, 8_000)
        assertEquals(true, change(video(middle, Cuts.dropped(extracted, middle).map { Skip(it.first, it.second) })).none)
        val shorter = Cuts.trimEnd(extracted, 1, 9_000, 0)
        assertEquals(true, change(video(shorter, Cuts.dropped(extracted, shorter).map { Skip(it.first, it.second) })).none)
    }

    @Test fun aRealChangeOfTheSoundIsStillReportedAfterCuts() {
        val trimmed = Cuts.trimStart(extracted, 1, 5_000, 0)
        val v = video(trimmed, Cuts.dropped(extracted, trimmed).map { Skip(it.first, it.second) })
        // 2 s more at the end of the clip: only those seconds are missing, not the 3 s the person cut
        val grown = change(v, Clip("c", 100_000, 112_000))
        assertEquals(listOf(110_000L to 112_000L), grown.missing)
        assertEquals(2_000L, grown.grew)
        // 2 s less: that is a part that left the sound (and the extra time after it goes with it, as it always did)
        val shrunk = change(v, Clip("c", 100_000, 108_000))
        assertEquals(4_000L, shrunk.shrank)
        assertEquals(4_000L, change(video(extracted), Clip("c", 100_000, 108_000)).shrank)
    }

    @Test fun trimmedPartsKeepTheirMomentsInTheRecording() {
        // cut in two, the second half trimmed: every part still says which moment of the recording it starts at
        val two = Cuts.split(extracted, 7_000)
        assertEquals(listOf(-1L, 100_000L, 105_000L, -1L), two.map { it.fileMs })
        val t = Cuts.trimStart(two, 2, 8_000, 0)
        assertEquals(106_000L, t[2].fileMs)
        assertEquals(VideoPart("/v.mp4", 8_000, 12_000, fileMs = 106_000), t[2])
    }
}
