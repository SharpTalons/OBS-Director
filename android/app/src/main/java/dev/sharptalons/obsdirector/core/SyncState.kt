package dev.sharptalons.obsdirector.core

import kotlinx.serialization.Serializable

/**
 * Where one OBS recording's AAC copy is on its way to this phone. Kept on disk (sync.json), so
 * a sync carries on after the app closes, the Wi-Fi drops, OBS closes or the phone turns off.
 *
 * [state]: none, wanted (marked, PC hasn't got a copy yet), waiting_pc (PC is making it),
 * fetching, verifying, synced, failed, gone_on_pc (the PC deleted its copy before it got here).
 */
@Serializable
data class ObsRecordingSync(
    val file: String,
    val state: String = Sync.NONE,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
    val sha256: String = "",
    val token: String = "",
    val port: Int = 4470,
    val track: Int = 0,
    val trackMatchesLive: Boolean = false,
    val localPath: String = "",
    val error: String = "",
    val updatedAt: Long = 0,
    /** an old plugin (before 0.10.0): no catalog, no SHA-256; fetched as Save as AAC did */
    val legacy: Boolean = false,
    /** its sound is in the sessions it belongs to ([SessionSwap]), so the copy itself was let go of: still synced, never fetched again by itself */
    val takenIn: Boolean = false,
)

object Sync {
    const val NONE = "none"
    const val WANTED = "wanted"
    const val WAITING_PC = "waiting_pc"
    const val FETCHING = "fetching"
    const val VERIFYING = "verifying"
    const val SYNCED = "synced"
    const val FAILED = "failed"
    const val GONE = "gone_on_pc"

    /** What happened, for [reduce]. */
    sealed class Event {
        object Mark : Event()
        object Unmark : Event()
        /** What the PC's catalog says about it: its copy's state, and its details when ready. */
        data class Catalog(val aacState: String, val wantedHere: Boolean, val syncedHere: Boolean,
                           val bytes: Long, val sha256: String, val token: String, val port: Int,
                           val track: Int, val trackMatchesLive: Boolean) : Event()
        data class Fetching(val done: Long, val total: Long) : Event()
        object Fetched : Event()
        data class Verified(val ok: Boolean, val localPath: String) : Event()
        data class Failed(val error: String) : Event()
        /** The app started again: a fetch that was under way carries on from its .part file. */
        object Restart : Event()
    }

    /** The next state of [s] after [e]. Pure, so every path can be tested. */
    fun reduce(s: ObsRecordingSync, e: Event, now: Long = System.currentTimeMillis()): ObsRecordingSync {
        val n = when (e) {
            Event.Mark -> when {
                // asked for again after its sound went into the sessions: fetched afresh
                s.takenIn -> ObsRecordingSync(s.file, WANTED)
                s.state == SYNCED -> s
                else -> s.copy(state = WANTED, error = "")
            }
            Event.Unmark -> if (s.state == SYNCED) s else s.copy(state = NONE, error = "")
            is Event.Catalog -> when {
                s.state == SYNCED -> s
                // the PC no longer has it (or never will): say so, unless a copy is already here
                e.aacState == "deleted" -> if (s.state == NONE) s else s.copy(state = GONE)
                s.state == NONE && !e.wantedHere -> s
                e.aacState == "ready" -> {
                    // a different copy from the one half fetched (made again): start over
                    val changed = s.sha256.isNotEmpty() && s.sha256 != e.sha256
                    s.copy(state = if (s.state == FETCHING && !changed) FETCHING else WANTED,
                        bytesDone = if (changed) 0 else s.bytesDone, bytesTotal = e.bytes, sha256 = e.sha256, token = e.token,
                        port = e.port, track = e.track, trackMatchesLive = e.trackMatchesLive, error = "")
                }
                e.aacState == "failed" -> s.copy(state = FAILED, error = "pc_failed")
                else -> s.copy(state = WAITING_PC)
            }
            is Event.Fetching -> s.copy(state = FETCHING, bytesDone = e.done, bytesTotal = if (e.total > 0) e.total else s.bytesTotal)
            Event.Fetched -> s.copy(state = VERIFYING)
            is Event.Verified -> if (e.ok) s.copy(state = SYNCED, localPath = e.localPath, bytesDone = s.bytesTotal, error = "")
                else s.copy(state = WANTED, bytesDone = 0, error = "verify_failed")
            is Event.Failed -> s.copy(state = FAILED, error = e.error)
            Event.Restart -> if (s.state == VERIFYING) s.copy(state = FETCHING) else s
        }
        return if (n == s) s else n.copy(updatedAt = now)
    }

    /** Whether there is a copy on the PC to fetch now. */
    fun fetchable(s: ObsRecordingSync) = (s.state == WANTED || s.state == FETCHING) && s.token.isNotEmpty()
}

/** The small parts of HTTP the sync needs, kept apart so they can be tested. */
object Http {
    /** "bytes 100-199/500" → (100, 199, 500); "bytes (star)/500" → (-1, -1, 500); null if not one. */
    fun parseContentRange(v: String?): Triple<Long, Long, Long>? {
        val m = Regex("""^\s*bytes\s+(\*|(\d+)-(\d+))/(\d+|\*)\s*$""").find(v ?: return null) ?: return null
        val total = m.groupValues[4].toLongOrNull() ?: -1
        return if (m.groupValues[1] == "*") Triple(-1L, -1L, total)
        else Triple(m.groupValues[2].toLong(), m.groupValues[3].toLong(), total)
    }

    /**
     * What to do with the reply to a request for [asked] onwards: keep writing at the returned
     * offset (0 = start the file over), or null to give up on this reply.
     *  - 206 from where we asked: carry on. 206 from anywhere else: not trusted.
     *  - 200: the whole file (a new copy, or no Range support): start over.
     *  - 416: nothing from there; start over (the .part was too long or for another copy).
     */
    fun resumeAt(status: Int, contentRange: String?, asked: Long): Long? = when (status) {
        206 -> parseContentRange(contentRange)?.takeIf { it.first == asked }?.first
        200 -> 0L
        else -> null
    }
}
