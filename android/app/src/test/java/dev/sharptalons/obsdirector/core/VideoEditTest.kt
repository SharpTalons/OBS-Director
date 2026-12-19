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
}
