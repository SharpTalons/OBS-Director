package dev.sharptalons.obsdirector.audio

import android.os.SystemClock

/**
 * Keeps the saved copy of the mix whole when the Wi-Fi drops packets.
 *
 * What you hear can't wait: a lost packet plays as a short gap. The copy that clips are cut from
 * can. Packets pass straight through in order; when some go missing, the ones after them wait
 * here, the missing ones are asked for again (the plugin keeps the last 30 s), and everything is
 * passed on in order as soon as the gap is filled. A gap still empty after [holdMs] is passed on
 * as silence, so the timeline stays true and nothing waits for ever.
 *
 * With no losses nothing is held, so the saved copy is as up to date as before.
 */
class PacketRepair(
    private val deliver: (pcm: ShortArray, fileTimeUs: Long, recording: Boolean, gap: Boolean) -> Unit,
    /** Ask the PC again for packets [from] .. [from] + [count] − 1 (at most [MAX_ASK] at a time). */
    private val ask: (from: Long, count: Int) -> Unit,
    /** Milliseconds, for how long a gap has waited; replaced in tests. */
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {
    companion object {
        /** How long a missing packet is waited for before it is saved as silence. */
        const val HOLD_MS = 10_000L
        /** The most packets held at once (20 s of sound), whatever the clock says. */
        const val MAX_HELD = 4000
        /** A jump bigger than this (50 s) isn't a loss: the PC started a new stream. */
        const val MAX_GAP = 10_000L
        /** Packets asked for in one request. */
        const val MAX_ASK = 400
        private const val PACKET_US = AudioEngine.FRAMES_PER_PACKET * 1_000_000L / AudioEngine.RATE
    }

    private class Slot(val seq: Long, var pcm: ShortArray?, var fileTimeUs: Long, var recording: Boolean, val missingSince: Long)

    private val lock = Any()
    private val held = ArrayDeque<Slot>()
    private var nextSeq = -1L
    private val silence = ShortArray(AudioEngine.FRAMES_PER_PACKET * AudioEngine.CHANNELS)

    /** Packets lost on the way and filled in later, and those that never came, since the start. */
    @Volatile var repaired = 0L; private set
    @Volatile var unrepaired = 0L; private set

    /** How much sound is waiting here, in ms: it belongs on the session's clock already. */
    fun heldMs(): Long = synchronized(lock) { held.size * PACKET_US / 1000 }

    /** A packet as it arrived from the network. Returns how many before it went missing (0 if none), or −1 if it came late. */
    fun received(seq: Long, pcm: ShortArray, fileTimeUs: Long, recording: Boolean): Int = synchronized(lock) {
        var lost = 0
        when {
            nextSeq < 0 || seq - nextSeq > MAX_GAP || nextSeq - seq > MAX_GAP -> {
                // the first packet, or a new stream from the PC: nothing to repair across it
                flushAll()
                nextSeq = seq
            }
            seq < nextSeq -> { fill(seq, pcm, fileTimeUs, recording); drain(); return -1 } // late: fills its gap
            seq > nextSeq -> {
                lost = (seq - nextSeq).toInt()
                val now = clock()
                for (i in 0 until lost) {
                    val s = nextSeq + i
                    val t = if (fileTimeUs > 0) fileTimeUs - (seq - s) * PACKET_US else 0
                    held.addLast(Slot(s, null, t, recording, now))
                }
                var from = nextSeq
                while (from < seq) {
                    val n = minOf(MAX_ASK.toLong(), seq - from).toInt()
                    ask(from, n)
                    from += n
                }
            }
        }
        held.addLast(Slot(seq, pcm, fileTimeUs, recording, 0))
        nextSeq = seq + 1
        drain()
        lost
    }

    /** A packet sent again by the PC (or arriving late). */
    fun resent(seq: Long, pcm: ShortArray, fileTimeUs: Long, recording: Boolean) = synchronized(lock) {
        fill(seq, pcm, fileTimeUs, recording)
        drain()
    }

    /** Called now and then, so a gap that is never filled is still saved (as silence) in time. */
    fun tick() = synchronized(lock) { drain() }

    /** Which packets are still missing, oldest first, for asking again. */
    fun missing(): List<Long> = synchronized(lock) { held.filter { it.pcm == null }.map { it.seq } }

    /** Passes on everything held, gaps as silence: listening stopped, or a new session. */
    fun flush() = synchronized(lock) { flushAll() }

    private fun fill(seq: Long, pcm: ShortArray, fileTimeUs: Long, recording: Boolean) {
        val first = held.firstOrNull() ?: return
        val i = seq - first.seq
        if (i < 0 || i >= held.size) return
        val slot = held[i.toInt()]
        if (slot.pcm != null) return
        slot.pcm = pcm
        slot.fileTimeUs = fileTimeUs
        slot.recording = recording
        repaired++
    }

    private fun drain() {
        val now = clock()
        while (true) {
            val head = held.firstOrNull() ?: return
            val pcm = head.pcm
            if (pcm == null && now - head.missingSince < HOLD_MS && held.size <= MAX_HELD) return
            held.removeFirst()
            if (pcm != null) deliver(pcm, head.fileTimeUs, head.recording, false)
            else { unrepaired++; deliver(silence, head.fileTimeUs, head.recording, true) }
        }
    }

    private fun flushAll() {
        while (true) {
            val head = held.removeFirstOrNull() ?: return
            val pcm = head.pcm
            if (pcm != null) deliver(pcm, head.fileTimeUs, head.recording, false)
            else { unrepaired++; deliver(silence, head.fileTimeUs, head.recording, true) }
        }
    }
}
