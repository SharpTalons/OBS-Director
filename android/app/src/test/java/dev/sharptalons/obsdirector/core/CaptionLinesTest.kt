package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CaptionLinesTest {
    private fun t(text: String, from: Long, to: Long, sure: Float = 0.9f) = HeardToken(from, to, sure, -0.1f, text.toByteArray())
    private fun w(text: String, from: Long, to: Long) = CaptionWord(text, from, to)
    private var n = 0
    private fun id() = "l${n++}"

    /** words one after another, 300 ms each */
    private fun said(text: String, from: Long = 0) = text.split(' ').mapIndexed { i, s -> w(s, from + i * 300L, from + i * 300L + 280) }
    private fun text(lines: List<List<CaptionWord>>) = lines.map { l -> l.joinToString(" ") { it.text } }

    @Test fun tokensMakeWordsAndPunctuationJoinsWithoutStretching() {
        val words = CaptionLines.words(listOf(t(" Ameri", 0, 300, 0.8f), t("cans", 300, 700, 0.4f), t(",", 700, 1900), t(" ask", 2000, 2300),
            t(" .", 2300, 2900)), "en")
        assertEquals(listOf("Americans,", "ask."), words.map { it.text })
        assertEquals(0L to 700L, words[0].fromMs to words[0].toMs)
        assertEquals(2300L, words[1].toMs)
        assertEquals(0.4f, words[0].sure)
    }

    @Test fun aLetterSplitOverTwoTokensIsPutTogether() {
        val bytes = "é".toByteArray()
        val words = CaptionLines.words(listOf(HeardToken(0, 100, 1f, 0f, byteArrayOf(32, 'S'.code.toByte(), bytes[0])),
            HeardToken(100, 200, 1f, 0f, byteArrayOf(bytes[1]))), "fr")
        assertEquals(listOf("Sé"), words.map { it.text })
    }

    @Test fun aLanguageWithoutSpacesIsSplitAtItsCommas() {
        val words = CaptionLines.words(listOf(t("你好", 0, 300), t("，", 300, 400), t("大家", 400, 800)), "zh")
        assertEquals(listOf("你好，", "大家"), words.map { it.text })
    }

    @Test fun writtenNoisesAreNotWords() {
        val words = CaptionLines.words(listOf(t(" [", 0, 10), t("MUSIC", 10, 500), t("]", 500, 500), t(" Hello", 600, 900),
            t(" (applause)", 900, 1500), t(" ♪", 1500, 1600)), "en")
        assertEquals(listOf("Hello"), words.map { it.text })
    }

    @Test fun aNewLineAtASentenceEndAndAtALongPause() {
        assertEquals(listOf("Good morning.", "Please stand"), text(CaptionLines.split(said("Good morning. Please stand"))))
        val paused = said("we begin") + said("with song", 1_300)
        assertEquals(listOf("we begin", "with song"), text(CaptionLines.split(paused)))
        assertEquals(1, CaptionLines.split(said("we begin") + said("with song", 1_100)).size)
        assertEquals(1, CaptionLines.split(said("Mr. Green reads")).size)
    }

    @Test fun aLongSentenceSplitsAtACommaElseBeforeAJoiningWord() {
        val comma = text(CaptionLines.split(said("we are glad to see you all, please take a seat near the front")))
        assertEquals("we are glad to see you all,", comma[0])
        val joining = text(CaptionLines.split(said("we are very glad to see everyone here because this morning matters")))
        assertTrue(joining.toString(), joining[1].startsWith("because"))
        (comma + joining).forEach { assertTrue(it, it.length <= 42) }
    }

    @Test fun noLineIsTooLongOrLeftWithOneWord() {
        val words = said("one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen")
        val lines = CaptionLines.split(words)
        lines.forEach { l ->
            assertTrue(text(listOf(l))[0].length <= 42)
            assertTrue(l.last().toMs - l.first().fromMs <= 6_000)
            assertTrue(text(lines).toString(), l.size > 1)
        }
        assertEquals(words, lines.flatten())
    }

    /** 0.02 noise, 0.5 where someone speaks */
    private fun sound(ms: Int, vararg speech: IntRange) =
        FloatArray(ms / 10) { i -> if (speech.any { i * 10 in it }) 0.5f else 0.002f }

    @Test fun linesStartAndStopWithTheSoundWithALittleAir() {
        val peaks = sound(5_000, 1_000 until 2_000, 3_000 until 4_000)
        val lines = CaptionLines.lines(listOf(listOf(w("a", 1_150, 1_850)), listOf(w("b", 2_900, 4_200))), peaks, 0, ::id)
        assertEquals(920L to 2_200L, lines[0].fromMs to lines[0].toMs)
        assertEquals(2_920L to 4_200L, lines[1].fromMs to lines[1].toMs)
        assertEquals(1_000L, lines[0].words[0].fromMs)
        // times are moved with the peaks' own start
        val later = CaptionLines.lines(listOf(listOf(w("a", 61_150, 61_850))), peaks, 60_000, ::id)
        assertEquals(60_920L, later[0].fromMs)
    }

    @Test fun aClearPauseTakesTheEdgesHoweverFarOutTheTimesAre() {
        // the listener started the second line 400 ms early, and ended the first 450 ms early
        val peaks = sound(6_000, 500 until 2_000, 3_000 until 4_500)
        val lines = CaptionLines.lines(listOf(listOf(w("a", 500, 900), w("b", 900, 1_550)), listOf(w("c", 2_600, 3_300), w("d", 3_400, 4_500))),
            peaks, 0, ::id)
        assertEquals(2_000L, lines[0].words.last().toMs)
        assertEquals(3_000L, lines[1].words.first().fromMs)
    }

    @Test fun noWordEndsBeforeItStartsWhenAnEdgeMoves() {
        // the first word was timed wholly inside the pause
        val peaks = sound(6_000, 500 until 2_000, 3_000 until 4_500)
        val lines = CaptionLines.lines(listOf(listOf(w("a", 500, 1_900)), listOf(w("We", 2_800, 2_950), w("go", 2_950, 4_500))), peaks, 0, ::id)
        lines.flatMap { it.words }.zipWithNext().forEach { (a, b) -> assertTrue(a.fromMs <= b.fromMs) }
        lines.flatMap { it.words }.forEach { assertTrue("${it.text} ${it.fromMs}..${it.toMs}", it.toMs >= it.fromMs) }
    }

    @Test fun withoutAClearPauseTheListenersTimesStay() {
        // 140 ms of quiet is not a clear pause
        val peaks = sound(5_000, 500 until 2_000, 2_140 until 4_000)
        val lines = CaptionLines.lines(listOf(listOf(w("a", 500, 1_900)), listOf(w("b", 2_240, 4_000))), peaks, 0, ::id)
        assertEquals(1_900L, lines[0].words.last().toMs)
        assertEquals(2_240L, lines[1].words.first().fromMs)
    }

    @Test fun linesNeverOverlapAndFarSoundIsLeftAlone() {
        val peaks = sound(5_000, 1_000 until 2_000, 2_100 until 3_000)
        val lines = CaptionLines.lines(listOf(listOf(w("a", 1_000, 2_000)), listOf(w("b", 2_100, 3_000))), peaks, 0, ::id)
        assertTrue(lines[0].toMs <= lines[1].fromMs)
        // no start of sound within 300 ms: the word's own time stays
        val far = CaptionLines.lines(listOf(listOf(w("c", 4_000, 4_500))), peaks, 0, ::id)
        assertEquals(3_920L to 4_700L, far[0].fromMs to far[0].toMs)
    }

    @Test fun piecesAreCutAtPausesAndALongOneAtItsQuietestPlace() {
        val peaks = FloatArray(6_000) { 0.5f }.also { it[2_500] = 0.001f }
        // with room at each end, never into the next
        assertEquals(listOf(0L to 9_300L, 11_750L to 14_300L),
            CaptionLines.pieces(listOf(0L to 4_000L, 5_000L to 9_000L, 12_000L to 14_000L), peaks))
        assertEquals(listOf(0L to 25_000L, 25_000L to 40_300L), CaptionLines.pieces(listOf(0L to 40_000L), peaks))
        CaptionLines.pieces((0L until 60).map { it * 1_000 to it * 1_000 + 900 }, peaks).forEach { assertTrue(it.second - it.first <= 28_550) }
    }

    @Test fun theListenerGoingRoundInCirclesIsDroppedButNotHolyHolyHoly() {
        assertFalse(CaptionLines.looping(said("Holy, holy, holy")))
        assertTrue(CaptionLines.looping(said(List(6) { "thank you" }.joinToString(" "))))
        assertTrue(CaptionLines.looping(said("so so so so so so").map { it.copy(sure = 0.3f) }))
        assertFalse(CaptionLines.looping(said("thank you thank you thank you for all that you have given us today and every day")))
    }

    @Test fun noSpeechIsWhispersOwnRule() {
        fun heard(noSpeech: Float, log: Float) = Heard(noSpeech, "en", listOf(HeardToken(0, 10, 0.1f, log, " x".toByteArray())))
        assertTrue(CaptionLines.nothingSaid(heard(0.8f, -1.5f)))
        assertFalse(CaptionLines.nothingSaid(heard(0.8f, -0.2f)))
        assertFalse(CaptionLines.nothingSaid(heard(0.2f, -1.5f)))
    }

    @Test fun theEnginesBytesAreReadBackFromThePieceStart() {
        val b = ByteBuffer.allocate(100).order(ByteOrder.nativeOrder())
        b.putFloat(0.25f).putInt(2).put("en".toByteArray()).putInt(1)
        b.putLong(10).putLong(20).putLong(-1).putFloat(0.5f).putFloat(-0.5f).putInt(3).put(" hi".toByteArray())
        val heard = Heard.read(b.array().copyOf(b.position()), 1_000)
        assertEquals("en", heard.language)
        assertEquals(1_010L to 1_020L, heard.tokens[0].fromMs to heard.tokens[0].toMs)
        assertEquals(" hi", String(heard.tokens[0].text))
    }

    @Test fun theFasterBuildOnlyWhereEveryCoreCanRunIt() {
        val able = "processor : 0\nFeatures\t: fp asimd asimdhp asimddp\nprocessor : 1\nFeatures\t: fp asimd asimdhp asimddp\n"
        assertEquals("captions_dot", CaptionNative.libraryFor(able))
        assertEquals("captions_v8", CaptionNative.libraryFor(able + "Features\t: fp asimd\n"))
        assertEquals("captions_v8", CaptionNative.libraryFor(""))
    }
}
