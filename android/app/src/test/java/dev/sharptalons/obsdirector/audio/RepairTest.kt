package dev.sharptalons.obsdirector.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepairTest {
    private val n = AudioEngine.FRAMES_PER_PACKET * AudioEngine.CHANNELS
    private fun pcm(v: Int) = ShortArray(n) { v.toShort() }

    private class Out(val first: Short, val gap: Boolean)

    private fun repair(now: () -> Long, asks: MutableList<Pair<Long, Int>> = mutableListOf()): Pair<PacketRepair, MutableList<Out>> {
        val out = mutableListOf<Out>()
        val r = PacketRepair({ p, _, _, gap -> out.add(Out(p[0], gap)) }, { from, count -> asks.add(from to count) }, now)
        return r to out
    }

    @Test fun inOrderPassesStraightThrough() {
        val (r, out) = repair({ 0L })
        for (s in 0L until 5) assertEquals(0, r.received(s, pcm(s.toInt()), 0, false))
        assertEquals(listOf<Short>(0, 1, 2, 3, 4), out.map { it.first })
        assertFalse(out.any { it.gap })
        assertEquals(0L, r.heldMs())
    }

    @Test fun lostPacketsAreAskedForAndPutBackInPlace() {
        val asks = mutableListOf<Pair<Long, Int>>()
        val (r, out) = repair({ 0L }, asks)
        r.received(10, pcm(10), 0, false)
        assertEquals(2, r.received(13, pcm(13), 0, false)) // 11 and 12 lost
        assertEquals(listOf(11L to 2), asks)
        r.received(14, pcm(14), 0, false)
        // held back until the gap is filled: nothing after 10 has gone yet
        assertEquals(listOf<Short>(10), out.map { it.first })
        assertEquals(20L, r.heldMs()) // 11 and 12 (missing), 13 and 14: four 5 ms packets
        r.resent(12, pcm(12), 0, false)
        assertEquals(1, out.size)
        r.resent(11, pcm(11), 0, false)
        assertEquals(listOf<Short>(10, 11, 12, 13, 14), out.map { it.first })
        assertFalse(out.any { it.gap })
        assertEquals(2L, r.repaired)
    }

    @Test fun aLatePacketFillsItsOwnGap() {
        val (r, out) = repair({ 0L })
        r.received(0, pcm(0), 0, false)
        r.received(2, pcm(2), 0, false)
        assertEquals(-1, r.received(1, pcm(1), 0, false))
        assertEquals(listOf<Short>(0, 1, 2), out.map { it.first })
    }

    @Test fun aGapNeverFilledIsSavedAsSilenceAfterTheWait() {
        var now = 0L
        val (r, out) = repair({ now })
        r.received(0, pcm(5), 0, false)
        r.received(2, pcm(5), 0, false)
        now = PacketRepair.HOLD_MS - 1
        r.tick()
        assertEquals(1, out.size)
        now = PacketRepair.HOLD_MS
        r.tick()
        assertEquals(3, out.size)
        assertTrue(out[1].gap)
        assertEquals(0.toShort(), out[1].first)
        assertEquals(1L, r.unrepaired)
    }

    @Test fun aHugeJumpIsANewStreamNotALoss() {
        val asks = mutableListOf<Pair<Long, Int>>()
        val (r, out) = repair({ 0L }, asks)
        r.received(100, pcm(1), 0, false)
        r.received(100 + PacketRepair.MAX_GAP + 5, pcm(2), 0, false)
        assertTrue(asks.isEmpty())
        assertEquals(2, out.size)
    }

    @Test fun longLossesAreAskedForInPieces() {
        val asks = mutableListOf<Pair<Long, Int>>()
        val (r, _) = repair({ 0L }, asks)
        r.received(0, pcm(0), 0, false)
        r.received(1001, pcm(0), 0, false)
        assertEquals(listOf(1L to 400, 401L to 400, 801L to 200), asks)
    }
}
