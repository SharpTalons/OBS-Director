package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A waveform, or plain words for why there is none; and the order they are made in. */
class WaveStateTest {
    private var reads = ArrayList<String>()
    private fun want(key: String, at: Long = 0, has: Boolean = true, stamp: String = "s", whole: Boolean = true,
                     loud: FloatArray? = null, read: () -> Outlines.Read?) =
        Outlines.Want(key, stamp, 0, 60_000, loud = { loud }, sound = { reads.add(key); read() }, sig = { "" }, whole = whole, at = at, has = { has })
    private fun sound(v: Float = 0.5f) = Outlines.Read(FloatArray(600) { v }, false)

    @Test fun eachStateIsToldApart() {
        val store = OutlineStore(null)
        assertEquals(Wave.MAKING, store.state("a"))
        Outlines.make(store, listOf(
            want("a") { sound() },
            want("silent") { sound(0f) },
            want("gone", has = false, loud = FloatArray(600) { 0.5f }) { sound() },
            want("broken") { Outlines.Read(FloatArray(600) { -1f }, true) },
            want("threw") { error("no") },
            want("clip", whole = false) { Outlines.Read(null, true) },
        ), { true })
        assertEquals(Wave.SHOWN, store.state("a"))
        assertEquals("real silence is a thin line", Wave.SHOWN, store.state("silent"))
        assertEquals("loudness without a sound file is not sound on this phone", Wave.NONE, store.state("gone"))
        for (k in listOf("broken", "threw", "clip")) assertEquals(k, Wave.FAILED, store.state(k))
        assertEquals("No sound on this phone", Wave.NONE.words)
        assertEquals("Couldn't read its sound", Wave.FAILED.words)
        assertEquals("Making the waveform\u2026", Wave.MAKING.words)
    }

    @Test fun aSoundThatArrivesIsMadeThen() {
        val store = OutlineStore(null)
        Outlines.make(store, listOf(want("a", has = false) { sound() }), { true })
        assertEquals(Wave.NONE, store.state("a"))
        assertEquals("and said once", 0, Outlines.make(store, listOf(want("a", has = false) { sound() }), { true }))
        Outlines.make(store, listOf(want("a") { sound() }), { true })
        assertEquals(Wave.SHOWN, store.state("a"))
    }

    @Test fun onScreenFirstThenTheNewestAlsoWhatComesOnScreenMeanwhile() {
        val store = OutlineStore(null)
        val screen = mutableSetOf("old")
        val wants = listOf(want("old", 1) { sound() }, want("mid", 2) { screen += "older"; sound() }, want("new", 3) { sound() }, want("older", 0) { sound() })
        Outlines.make(store, wants, { true }, screen)
        assertEquals(listOf("old", "new", "mid", "older"), reads)
        reads.clear(); screen.clear()
        Outlines.make(OutlineStore(null), listOf(want("a", 1) { screen += "c"; sound() }, want("b", 3) { screen += "c"; sound() }, want("c", 2) { sound() }, want("d", 0) { sound() }), { true }, screen)
        assertEquals(listOf("b", "c", "a", "d"), reads)
    }

    @Test fun whatWasNotReachedIsMadeNextTime() {
        val store = OutlineStore(null)
        var left = 1
        val wants = listOf(want("a", 2) { sound() }, want("b", 1) { sound() })
        Outlines.make(store, wants, { left-- > 0 })
        assertTrue(store.state("a") == Wave.SHOWN && store.state("b") == Wave.MAKING)
        Outlines.make(store, wants, { true })
        assertEquals(Wave.SHOWN, store.state("b"))
        assertEquals(listOf("a", "b"), reads)
    }
}
