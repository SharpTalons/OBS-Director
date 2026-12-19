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
}
