package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.ui.soundView
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.sqrt

/** Waveforms made before they are asked for, and kept as files. */
class OutlinesTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir by lazy { temp.newFolder("waveforms") }
    private var decodes = 0

    private fun loud(seconds: Int) = List(seconds * 10) { sqrt(((it % 37) + 1) / 40f) }
    private fun clip(id: String, from: Long = 10_000, to: Long = 40_000) = Clip(id, from, to)
    private fun session(vararg clips: Clip, envelope: List<Float> = loud(600), file: String = "session-1") =
        Recording(file, 0, durationMs = 600_000, session = true, clips = clips.toList(), envelope = envelope,
            obs = listOf(ObsSpan("$file.mkv", 0, 600_000, 0)))
    private val obs = listOf(ObsRecording("session-1.mkv", 0, 600_000, false))

    private fun pass(store: OutlineStore, recs: List<Recording>, sound: FloatArray? = FloatArray(3000) { 0.5f }, may: Boolean = true, obs: List<ObsRecording> = this.obs) =
        Outlines.make(store, Outlines.wants(recs, obs, envelope = { it.envelope }, mended = { _, e -> e },
            clipSound = { _, _ -> decodes++; sound }, clipSig = { _, _ -> "s" },
            pieces = { o, _ -> listOf(Outlines.Piece(0, o.durationMs, 0) { decodes++; sound?.let { FloatArray((o.durationMs / 10).toInt()) { 0.5f } } }) }, sig = { _, _ -> "s" }), { may })

    private fun opened() = OutlineStore(dir).apply { load() }

    @Test fun madeFromLoudnessWithoutOpeningAnythingAndKeptOverARestart() {
        pass(OutlineStore(dir), listOf(session(clip("a"))), may = false)
        val again = opened()
        val o = again[Outlines.clipKey("a")]!!
        assertTrue(o.peaks.any { it > 0f })
        assertTrue(o.peaks.size <= Outlines.MOST)
        assertNotNull(again[Outlines.obsKey("session-1.mkv")])
        pass(again, listOf(session(clip("a"))))
        assertEquals("nothing is decoded", 0, decodes)
    }

    @Test fun aFiveHourRecordingIsAThousandValuesAndKeepsItsLoudest() {
        val env = MutableList(180_000) { 0.3f }.also { it[90_000] = 0.9f }
        val store = OutlineStore(dir)
        pass(store, listOf(Recording("session-1", 0, durationMs = 18_000_000, session = true, envelope = env)).map { it.copy(obs = listOf(ObsSpan("session-1.mkv", 0, 18_000_000, 0))) },
            obs = listOf(ObsRecording("session-1.mkv", 0, 18_000_000, false)))
        val o = store[Outlines.obsKey("session-1.mkv")]
        assertEquals(1000, o!!.peaks.size)
        assertEquals(0.81f, o.peaks.max(), 0.01f)
    }

    @Test fun aChangedClipIsRemadeAndTheOldOneStandsUntilThen() {
        val store = OutlineStore(dir)
        pass(store, listOf(session(clip("a"))))
        val first = store[Outlines.clipKey("a")]!!
        assertEquals(first.stamp, store[Outlines.clipKey("a")]!!.stamp)
        pass(store, listOf(session(clip("a", 20_000, 80_000))))
        val next = store[Outlines.clipKey("a")]!!
        assertEquals(20_000, next.fromMs)
        assertEquals(80_000, next.toMs)
        // mended sound is another sound
        pass(store, listOf(session(clip("a", 20_000, 80_000).copy(audioSource = "obs", repairedFile = "m.m4a"))))
        assertTrue(store[Outlines.clipKey("a")]!!.stamp != next.stamp)
    }

    @Test fun aDamagedStoreIsMadeAgain() {
        pass(OutlineStore(dir), listOf(session(clip("a"))))
        dir.listFiles()!!.forEachIndexed { i, f -> f.writeBytes(if (i % 2 == 0) ByteArray(9) else f.readBytes().also { it[it.size - 6] = (it[it.size - 6] + 1).toByte() }) }
        val store = opened()
        assertNull(store[Outlines.clipKey("a")])
        pass(store, listOf(session(clip("a"))))
        assertNotNull(opened()[Outlines.clipKey("a")])
    }

    @Test fun withNoLoudnessTheSoundIsReadOnceAndNotWhileItMayNot() {
        val recs = listOf(session(clip("a"), envelope = emptyList()))
        val store = OutlineStore(dir)
        pass(store, recs, may = false)
        assertEquals(0, decodes)
        assertNull(store[Outlines.clipKey("a")])
        pass(store, recs)
        val read = decodes
        assertTrue(read > 0)
        pass(opened(), recs)
        assertEquals(read, decodes)
    }

    @Test fun aClipWithoutSoundIsFlatAndNotReadAgain() {
        val recs = listOf(session(clip("a"), envelope = emptyList()))
        val store = OutlineStore(dir)
        pass(store, recs, sound = null)
        assertEquals(0, store[Outlines.clipKey("a")]!!.peaks.size)
        val read = decodes
        pass(store, recs, sound = null)
        assertEquals(read, decodes)
    }

    @Test fun theFinerPeaksAreDrawnOnTheSameMeasure() {
        val fine = FloatArray(30_000) { if (it == 12_345) 0.9f else 0.2f }
        val kept = Outlines.pool(fine)
        val a = soundView(fine, 0, 300_000)!!
        val b = soundView(kept, 0, 300_000)!!
        assertEquals(a.stepMs, b.stepMs)
        assertArrayEquals(a.values, b.values, 0.001f)
    }

    @Test fun makes130ClipsFromLoudnessAtOnce() {
        val clips = (0 until 130).map { clip("c$it", it * 60_000L, it * 60_000L + 45_000) }
        val recs = listOf(Recording("session-1", 0, durationMs = 7_800_000, session = true, clips = clips, envelope = loud(7_800)))
        val store = OutlineStore(dir)
        val at = System.nanoTime()
        pass(store, recs, may = false)
        println("OUTLINES made 130 clips from loudness in ${(System.nanoTime() - at) / 1_000_000} ms")
        assertEquals(130, (0 until 130).count { store[Outlines.clipKey("c$it")] != null })
        assertEquals(0, decodes)
    }

    /** 50 recordings of 5 hours, 200 clips: everything is in memory in one quick read. */
    @Test fun loadsQuickly() {
        val store = OutlineStore(dir)
        repeat(250) { store.put("clip:$it", Outlines.outline(FloatArray(1000) { i -> (i % 100) / 100f }, "s", false, 0, 1000)) }
        val again = OutlineStore(dir)
        val at = System.nanoTime()
        again.load()
        val ms = (System.nanoTime() - at) / 1_000_000
        println("OUTLINES loaded 250 in $ms ms, ${dir.listFiles()!!.sumOf { it.length() } / 1024} KB")
        assertEquals(250, again.size)
        assertTrue("took $ms ms", ms < 150)
    }

    // ---- every session's own waveform (the card of every kept session draws it)

    private fun kept(envelope: List<Float> = emptyList(), piece: String = "a.aac") =
        session(envelope = envelope).copy(segments = listOf(AudioSeg(piece, 0, 600_000)))

    @Test fun aSessionObsRecordedGetsItsOwnWaveformToo() {
        val store = OutlineStore(dir)
        pass(store, listOf(kept()))
        val o = store[Outlines.keptKey("session-1")]
        assertNotNull("the session's card draws this", o)
        assertTrue(o!!.peaks.any { it > 0f })
    }

    @Test fun afterASwapTheSessionsWaveformIsMadeFromItsNewFile() {
        val store = OutlineStore(dir)
        pass(store, listOf(kept()))
        val before = store[Outlines.keptKey("session-1")]?.stamp
        pass(store, listOf(kept(piece = "swapped.m4a")))
        assertTrue(before != null && before != store[Outlines.keptKey("session-1")]!!.stamp)
    }
}
