package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.ui.knownPeaks
import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/** Tighten: the PC editor's rules (clip-cutter/clip-model.cpp) with figures worked out by hand, and what the clip remembers. */
class TightenTest {
    /** 10 ms peaks of [length] ms from [at]: a hum of 0.001, sound of 0.5 in [loud] (ms from the start, end not included) */
    private fun sound(length: Long, vararg loud: LongRange, at: Long = 0) =
        Tighten.Sound(at, FloatArray((length / 10).toInt()) { i -> if (loud.any { i * 10L >= it.first && i * 10L < it.last }) 0.5f else 0.001f })

    private val talk = sound(10_000, 1_000L..3_000L, 5_000L..9_000L)

    @Test fun quietIsALittleAboveTheRoomsFifteenthLoudestPercent() {
        // ten values: the one at 1 (15% of 10, rounded down) is 0.02: 0.02 * 2 + 0.01
        assertEquals(0.05f, Tighten.quietLevel(floatArrayOf(0.001f, 0.02f, 0.3f, 0.3f, 0.3f, 0.3f, 0.3f, 0.3f, 0.3f, 0.3f)), 1e-6f)
        assertEquals("never under 0.015", 0.015f, Tighten.quietLevel(FloatArray(100)), 0f)
        assertEquals("never over 0.12", 0.12f, Tighten.quietLevel(FloatArray(100) { 0.5f }), 0f)
        assertEquals(0.02f, Tighten.quietLevel(FloatArray(0)), 0f)
    }

    @Test fun theEndsAreTrimmedToALittleBeforeTheFirstSoundAndAfterTheLast() {
        // first sound at 1000: 850. Looking back from 10000, the last 10 ms with sound starts at 8990: 9140
        assertEquals(850L to 9_140L, Tighten.ends(talk, 0, 10_000))
        // only 4 s in from each end
        assertEquals(0L to 10_000L, Tighten.ends(sound(14_000, 5_000L..9_000L), 0, 10_000).let { (a, _) -> a to 10_000L })
        // under a second would be left: as it was
        assertEquals(0L to 4_000L, Tighten.ends(sound(4_000, 2_000L..2_100L), 0, 4_000))
    }

    @Test fun pausesOfAtLeastAsLongAsAskedKeep200msEachSide() {
        val s = sound(9_000, 0L..2_000L, 4_000L..6_000L, 7_400L..9_000L)
        assertEquals(listOf(Skip(2_200, 3_800)), Tighten.silences(s, 0, 9_000, emptyList()))
        assertEquals("the 1.4 s one too", listOf(Skip(2_200, 3_800), Skip(6_200, 7_200)), Tighten.silences(s, 0, 9_000, emptyList(), 1_400))
        assertEquals("cut out already", emptyList<Skip>(), Tighten.silences(s, 0, 9_000, listOf(Skip(2_000, 4_000))))
        assertEquals("not at the very edges", emptyList<Skip>(), Tighten.silences(sound(6_000, 2_000L..4_000L), 0, 6_000, emptyList()))
    }

    @Test fun thePlanSaysWhatGoesAndKeepsTheCutOutsThereWere() {
        val c = Clip("c", 100_000, 110_000, skips = listOf(Skip(106_000, 107_000)))
        val s = sound(10_000, 1_000L..3_000L, 5_000L..9_000L, at = 100_000)
        val p = Tighten.plan(c, s)
        assertEquals(100_850L, p.made.startMs)
        assertEquals(109_140L, p.made.endMs)
        assertEquals(listOf(Skip(103_200, 104_800), Skip(106_000, 107_000)), p.made.skips)
        assertEquals("850 at the start, 860 at the end", 1_710L, p.endsMs)
        assertEquals(1, p.pauses)
        assertEquals(1_600L, p.pausesMs)
        assertEquals(listOf(Skip(100_000, 100_850), Skip(103_200, 104_800), Skip(109_140, 110_000)), p.gone)
        // each switch on its own
        assertEquals(listOf(Skip(103_200, 104_800), Skip(106_000, 107_000)), Tighten.plan(c, s, atEnds = false).made.skips)
        assertEquals(100_000L, Tighten.plan(c, s, atEnds = false).made.startMs)
        assertEquals(listOf(Skip(106_000, 107_000)), Tighten.plan(c, s, inMiddle = false).made.skips)
        assertTrue(Tighten.plan(c, s, atEnds = false, inMiddle = false).nothing)
        assertTrue("sound all through", Tighten.plan(c, sound(10_000, 0L..10_000L, at = 100_000)).nothing)
        assertTrue("no sound at all: nothing to go by", Tighten.plan(c, sound(10_000, at = 100_000)).nothing)
    }

    @Test fun whatThePhoneHasNoSoundForIsNeverCut() {
        val read = FloatArray(300)
        val known = knownPeaks(read, 1_000, 4_000, has = listOf(1_000L..3_000L), holes = listOf(1_500L..1_600L))
        assertEquals(400, known.size)
        assertEquals(0f, known[0], 0f)
        assertEquals("a hole", 1f, known[55], 0f)
        assertEquals("past what is saved", 1f, known[250], 0f)
        assertEquals("past what was read", 1f, known[350], 0f)
    }

    private val whole = Clip("c", 100_000, 110_000, note = "Choir", skips = listOf(Skip(106_000, 107_000)))
    private fun tightened() = Tighten.apply(whole, Tighten.plan(whole, sound(10_000, 1_000L..3_000L, 5_000L..9_000L, at = 100_000)))

    @Test fun undoPutsBackExactlyWhatWas() {
        val t = tightened()
        assertEquals(whole, Tighten.undo(t))
        // 9 s kept before, 5.69 s after: by the whole seconds shown, 4 s
        assertEquals(4_000L, Tighten.cutOutMs(t))
        // lining up moved the whole clip: the memory moves with it
        val moved = t.copy(startMs = t.startMs + 40, endMs = t.endMs + 40, skips = t.skips.map { Skip(it.fromMs + 40, it.toMs + 40) })
        assertEquals(100_040L, Tighten.undo(moved)!!.startMs)
        // cut anew: nothing to undo
        assertNull(Tighten.of(t.copy(endMs = t.endMs - 1_000)))
    }

    @Test fun undoGivesBackHowSureItsPlaceWas() {
        ClipStore.init(Files.createTempDirectory("marks").toFile())
        val f = ClipStore.javaClass.getDeclaredField("state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val state = f.get(ClipStore) as kotlinx.coroutines.flow.MutableStateFlow<List<Recording>>
        fun now() = state.value.first().clips.first()
        fun set(c: Clip) { state.value = listOf(Recording("s", 0, durationMs = 600_000, session = true, clips = listOf(c))) }
        fun tighten() = ClipStore.updateClip("s", Tighten.apply(now(), Tighten.plan(now(), sound(10_000, 1_000L..3_000L, 5_000L..9_000L, at = 100_000))))
        fun undo() = ClipStore.updateClip("s", Tighten.undo(now())!!)
        // a place that is only an estimate, a sound a rescue put there, and one known from a video
        for (was in listOf(whole.copy(unplaced = true, ownFile = "own.m4a", guessed = listOf("times", "sound", "note")),
            whole.copy(timed = true, guessed = listOf("times")), whole.copy(ownOnly = true))) {
            set(was)
            tighten()
            assertFalse(now().unplaced || now().timed || "times" in now().guessed)
            undo()
            assertEquals(was, now())
        }
        // something else said since how its place is known: that stands
        set(whole.copy(unplaced = true, ownFile = "own.m4a"))
        tighten()
        set(now().copy(timed = true, ownOnly = false))
        undo()
        assertTrue(now().unplaced && now().timed)
        assertFalse(now().ownOnly)
        state.value = emptyList()
        SafeWrite.flush()
    }

    @Test fun theMemoryIsSavedButNeverSentAndACopyStartsWithoutIt() {
        val t = tightened()
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        assertEquals(t, json.decodeFromString(Clip.serializer(), json.encodeToString(Clip.serializer(), t)))
        // a clip saved before there was such a thing
        assertNull(json.decodeFromString(Clip.serializer(), """{"id":"a","startMs":0,"endMs":1}""").tight)
        assertEquals(setOf("id", "from", "to", "skips", "title", "tags"), Booth.clipJson(t).keys)
        val r = Recording("s", 0, clips = listOf(t))
        assertNull(ClipCopy.of(listOf(r), r, t, t.startMs, t.endMs, t.skips, "n", 1, "PC").tight)
    }

    @Test fun editingTheSoundDropsTheMemory() {
        val dir = Files.createTempDirectory("tight").toFile()
        ClipStore.init(dir)
        val made = Recording("s", 0, durationMs = 600_000, session = true, clips = listOf(whole))
        val f = ClipStore.javaClass.getDeclaredField("state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") val state = f.get(ClipStore) as kotlinx.coroutines.flow.MutableStateFlow<List<Recording>>
        state.value = listOf(made)
        fun now() = state.value.first().clips.first()
        ClipStore.updateClip("s", tightened())
        assertNotNull(now().tight)
        // a star or a note keeps it
        ClipStore.updateClip("s", now().copy(favourite = true))
        assertNotNull(now().tight)
        // Edit audio's Save
        ClipStore.updateClip("s", now().copy(endMs = now().endMs - 500))
        assertNull(now().tight)
        state.value = emptyList()
        SafeWrite.flush()
    }
}
