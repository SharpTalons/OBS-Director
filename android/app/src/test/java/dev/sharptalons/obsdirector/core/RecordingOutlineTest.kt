package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A recording's waveform is put together from every source that has any of it; what is unknown is not silence. */
class RecordingOutlineTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir by lazy { temp.newFolder("files") }
    private val min = 60_000L
    private val length = 60 * min
    private val obs = ObsRecording("r.mkv", 0, length, false)
    private val reads = mutableListOf<String>()
    private var broken = emptySet<String>()

    private fun put(path: String) = File(dir, path).apply { parentFile!!.mkdirs(); writeBytes(ByteArray(8)) }
    /** each file's sound, 10 ms a value: its length is told by its name */
    private fun peaks(f: File, ms: Long): FloatArray? { reads += f.name; return if (f.name in broken) null else FloatArray((ms / 10).toInt()) { 0.5f } }

    private fun session(envelope: List<Float> = emptyList(), pieces: Int = 20, own: Boolean = true): Recording {
        repeat(pieces) { put("sessions/s-%03d.aac".format(it)) }
        val clip = if (own) Clip("c", 30 * min, 32 * min, ownFile = "c.m4a", ownFromMs = 30 * min, ownToMs = 32 * min).also { put("clipaudio/c.m4a") } else null
        return Recording("session-1", 0, durationMs = length, session = true, envelope = envelope, clips = listOfNotNull(clip),
            segments = (0 until 20).map { AudioSeg("s-%03d.aac".format(it), it * min, (it + 1) * min) },
            obs = listOf(ObsSpan("r.mkv", 0, length, 0)))
    }

    private fun pass(store: OutlineStore, r: Recording, aac: File? = null) = Outlines.make(store, Outlines.wants(listOf(r), listOf(obs),
        envelope = { it.envelope }, mended = { _, e -> e }, clipSound = { _, _ -> null }, clipSig = { _, _ -> "" },
        pieces = { o, recs -> Outlines.pieces(dir, o, recs, aac, ::peaks) }, sig = { o, recs -> Outlines.signature(dir, o, recs, aac) }), { true })

    private fun OutlineStore.known(fromMin: Int, toMin: Int): Boolean {
        val p = get(Outlines.obsKey("r.mkv"))!!.peaks
        return (fromMin * p.size / 60 + 1 until toMin * p.size / 60 - 1).all { p[it] >= 0f }
    }
    private fun OutlineStore.unknown(fromMin: Int, toMin: Int): Boolean {
        val p = get(Outlines.obsKey("r.mkv"))!!.peaks
        return (fromMin * p.size / 60 + 1 until toMin * p.size / 60 - 1).all { p[it] < 0f }
    }

    @Test fun piecesAndAClipsOwnCopyAreTakenStretchByStretch() {
        val store = OutlineStore(File(dir, "waveforms"))
        pass(store, session())
        assertTrue(store.known(0, 20)); assertTrue(store.unknown(20, 30)); assertTrue(store.known(30, 32)); assertTrue(store.unknown(32, 60))
    }

    /** a clip that is drawn in the list is never missing in its recording's waveform */
    @Test fun aDrawnClipFillsItsPlaceInTheRecording() {
        val unknown = FloatArray(60) { if (it < 10) 0.2f else -1f }
        val clip = dev.sharptalons.obsdirector.ui.Loud(FloatArray(1000) { 0.5f }, 30 * min, 2 * min)
        val short = dev.sharptalons.obsdirector.ui.Loud(FloatArray(1000) { 0.6f }, 50 * min + 10_000, 20_000)
        val none = dev.sharptalons.obsdirector.ui.Loud(FloatArray(10) { -1f }, 40 * min, 2 * min)
        val p = dev.sharptalons.obsdirector.ui.withClips(unknown, length, listOf(clip, short, none))
        assertEquals(listOf(30, 31, 50), (10 until 60).filter { p[it] >= 0f })
        assertEquals(0.2f, p[0]); assertEquals(0.5f, p[30]); assertEquals(0.6f, p[50])
        assertTrue(unknown[30] < 0f)
    }

    @Test fun theLoudnessOfTheFirstPartDoesNotHideTheRestsSound() {
        val store = OutlineStore(File(dir, "waveforms"))
        pass(store, session(envelope = List(10 * 600) { 0.7f } + List(50 * 600) { 0f }), put("aac/r.m4a"))
        assertTrue(store.known(0, 60))
        // and the unknown is not drawn as silence
        assertTrue(store[Outlines.obsKey("r.mkv")]!!.peaks.all { it > 0.2f })
    }

    @Test fun aClipWithZerosWhereNothingWasMeasuredIsReadFromItsSound() {
        val r = Recording("session-1", 0, durationMs = 60_000, session = true, clips = listOf(Clip("c", 0, 40_000)),
            envelope = List(100) { 0.7f } + List(500) { 0f })
        var read = 0
        fun make(store: OutlineStore, sound: FloatArray?) = Outlines.make(store, Outlines.wants(listOf(r), emptyList(), envelope = { it.envelope },
            mended = { _, e -> e }, clipSound = { _, _ -> read++; sound }, clipSig = { _, _ -> "s" },
            pieces = { _, _ -> emptyList() }, sig = { _, _ -> "" }), { true })
        val without = OutlineStore(null)
        make(without, null)
        val o = without[Outlines.clipKey("c")]!!
        assertTrue("what is known stays drawn", o.peaks.take(o.peaks.size / 4 - 1).all { it > 0f })
        assertTrue("and the rest is unknown, not silent", o.peaks.drop(o.peaks.size / 4 + 1).all { it < 0f })
        val with = OutlineStore(null)
        make(with, FloatArray(4000) { 0.5f })
        assertTrue(with[Outlines.clipKey("c")]!!.peaks.all { it > 0f })
    }

    @Test fun aFileReadOnlyPartWayIsNotTakenAsDone() {
        val m = Outlines.merge(60_000, null, listOf(Outlines.Piece(0, 60_000, 0) { FloatArray(1000) { 0.5f } }))
        assertTrue(m.failed)
    }

    @Test fun theFullWaveformComesWhenTheSoundComesFromThePc() {
        val store = OutlineStore(File(dir, "waveforms"))
        val r = session()
        pass(store, r)
        pass(store, r, put("aac/r.m4a"))
        assertTrue(store.known(0, 60))
    }

    @Test fun aDecodeThatFailedIsTriedAgainAtTheNextStart() {
        broken = setOf("s-005.aac")
        pass(OutlineStore(File(dir, "waveforms")), session(own = false))
        broken = emptySet(); reads.clear()
        val next = OutlineStore(File(dir, "waveforms")).apply { load() }
        assertTrue(next.unknown(4, 7).not())
        pass(next, session(own = false))
        assertTrue("it is read again", "s-005.aac" in reads)
        assertTrue(next.known(0, 20))
        reads.clear()
        pass(OutlineStore(File(dir, "waveforms")).apply { load() }, session(own = false))
        assertEquals("what is complete as far as the phone has it is not read again", emptyList<String>(), reads)
    }
}
