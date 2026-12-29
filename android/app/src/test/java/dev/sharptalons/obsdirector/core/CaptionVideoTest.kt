package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which captions show when in a project, and where they go on a frame. */
class CaptionVideoTest {
    private fun word(text: String, from: Long, to: Long) = CaptionWord(text, from, to)
    private val line = CaptionLine("a", 2_000, 5_000, listOf(word("one", 2_000, 3_000), word("two", 3_000, 4_000), word("three", 4_000, 5_000)))
    private val sound: (VideoPart) -> Long? = { it.fromMs }
    private fun part(from: Long, to: Long) = VideoPart("", from, to, from)

    @Test fun aSplitKeepsOneLine() {
        val out = CaptionVideo.onParts(listOf(line), listOf(part(1_000, 3_500), part(3_500, 8_000)), sound)
        assertEquals(1, out.size)
        assertEquals(1_000L to 4_000L, out[0].fromMs to out[0].toMs)
        assertEquals("one two three", out[0].text)
    }

    @Test fun aCutOutTakesItsWordsAndTheLineStaysOne() {
        val out = CaptionVideo.onParts(listOf(line), listOf(part(1_000, 3_000), part(4_000, 8_000)), sound)
        assertEquals("one three", out.single().text)
        assertEquals(1_000L to 3_000L, out[0].fromMs to out[0].toMs)
    }

    @Test fun partsInAnotherOrderTakeTheWordsWithThem() {
        val later = CaptionLine("b", 6_000, 7_000, listOf(word("four", 6_000, 7_000)))
        val out = CaptionVideo.onParts(listOf(line, later), listOf(part(5_500, 7_500), part(1_500, 5_500)), sound)
        assertEquals(listOf("four", "one two three"), out.map { it.text })
        assertEquals(500L to 1_500L, out[0].fromMs to out[0].toMs)
        assertEquals(2_500L, out[1].fromMs)
    }

    @Test fun aPartUsedTwiceIsTwoLinesAndOneWithNoMomentHasNone() {
        val still = VideoPart("still.mp4", 0, 1_000, -1, still = true)
        val out = CaptionVideo.onParts(listOf(line), listOf(part(2_000, 5_000), still, part(2_000, 5_000))) { if (it.still) null else it.fromMs }
        assertEquals(listOf("a", "a#2"), out.map { it.id })
        assertEquals(4_000L, out[1].fromMs)
    }

    @Test fun theWordBeingSaidIsTheLastBegun() {
        assertEquals(-1, CaptionVideo.litWord(line, 1_000))
        assertEquals(1, CaptionVideo.litWord(line, 3_999))
        assertEquals(2, CaptionVideo.litWord(line, 9_000))
    }

    @Test fun aVideoOfTheSameCutHasEveryStretchAndAnOlderOneHasNot() {
        // the video: half a second extra, then the recording from 10 s to 20 s
        val parts = listOf(VideoPart("v", 0, 500), VideoPart("v", 500, 10_500, 10_000))
        val got = CaptionVideo.inVideo(parts, "v", listOf(10_000L to 12_000L, 15_000L to 20_000L))!!
        assertEquals(listOf(500L to 2_500L, 5_500L to 10_500L), got.map { it.fromMs to it.toMs })
        assertNull("the clip grew", CaptionVideo.inVideo(parts, "v", listOf(10_000L to 22_000L)))
        assertNull("it starts earlier now", CaptionVideo.inVideo(parts, "v", listOf(8_000L to 12_000L)))
    }

    /** every letter half as wide as it is tall */
    private object Letters : WordsLayout.Metrics {
        override fun width(text: String, size: Float, bold: Boolean) = text.length * size / 2
        override fun ascent(size: Float, bold: Boolean) = -size * 0.8f
        override fun descent(size: Float, bold: Boolean) = size * 0.2f
    }

    private val many = "please stay behind after we close we would love to meet you all today".split(' ')

    @Test fun twoLinesAtMostAndAlwaysInTheFrame() {
        for ((w, h) in listOf(1080 to 1920, 1920 to 1080, 720 to 720)) for (x in listOf(-1f, 0f, 1f)) for (y in listOf(-1f, 0f, 1f)) {
            val laid = CaptionVideo.layout(many, w, h, CaptionStyle(on = true, x = x, y = y, scale = 1.6f), Letters)!!
            assertTrue(laid.words.map { it.baseline }.distinct().size <= 2)
            assertTrue("$w $h $x $y", laid.box.left >= -0.5f && laid.box.top >= -0.5f && laid.box.right <= w + 0.5f && laid.box.bottom <= h + 0.5f)
            assertEquals(many.size, laid.words.size)
        }
    }

    @Test fun lowInTheMiddleClearOfAnUprightFramesBottom() {
        val tall = CaptionVideo.layout(listOf("Amen"), 1080, 1920, CaptionStyle(on = true), Letters)!!
        val wide = CaptionVideo.layout(listOf("Amen"), 1920, 1080, CaptionStyle(on = true), Letters)!!
        assertEquals(540f, (tall.box.left + tall.box.right) / 2, 1f)
        assertEquals(1920 * 0.82f, tall.box.bottom, 1f)
        assertEquals(1080 * 0.93f, wide.box.bottom, 1f)
    }

    @Test fun theMillisecondsAVideoLacksAtTheJoinsDontAddUp() {
        // each stretch's piece starts 120 ms late
        val parts = listOf(VideoPart("v", 0, 2_000, 1_120), VideoPart("v", 0, 2_000, 4_120), VideoPart("v", 0, 2_000, 7_120))
        val wanted = listOf(1_000L to 3_120L, 4_000L to 6_120L, 7_000L to 9_120L)
        val got = CaptionVideo.inVideo(parts, "v", wanted)!!
        val times = CaptionVideo.PieceTimes(got, wanted)
        // the third stretch begins 4.24 s into the clip: its first frame is 4.36, however much was skipped before
        assertEquals(4_360L, times.clipAt(4_000))
        assertEquals(4_000L, times.positionAt(4_360))
        assertEquals("a moment it lacks is the next one it has", 2_000L, times.positionAt(2_150))
        for (t in listOf(120L, 1_500L, 2_240L, 4_000L, 4_360L, 6_000L)) assertEquals(t, times.clipAt(times.positionAt(t)))
    }

    @Test fun aMomentTheVideoHasTwiceIsPlayedOnce() {
        val parts = listOf(VideoPart("v", 0, 2_000, 1_000), VideoPart("v", 0, 2_000, 2_000))
        assertEquals(3_000L, CaptionVideo.inVideo(parts, "v", listOf(1_000L to 4_000L))!!.sumOf { it.lengthMs })
    }

    @Test fun aLineIsLaidOutOnceForItsLookAndSize() {
        var measured = 0
        fun lay(words: List<String>, style: CaptionStyle, lit: Int, w: Int = 1280) =
            CaptionVideo.cachedLayout(words.mapIndexed { i, t -> CaptionWord(t, i * 10L, i * 10L + 9) }, w, 720, style, lit) { measured++; Letters }
        val words = "kept for the next frame as well".split(' ')
        val first = lay(words, CaptionStyle(), 0)
        assertSame(first, lay(words, CaptionStyle(), 0))
        assertSame("Classic's words stay put as they are said", first, lay(words, CaptionStyle(), 3))
        assertSame("colour moves nothing", first, lay(words, CaptionStyle(textColour = 1), 3))
        assertEquals(1, measured)
        lay(words, CaptionStyle(scale = 1.2f), 0); lay(words, CaptionStyle(), 0, 1920)
        assertEquals(3, measured)
    }
}
