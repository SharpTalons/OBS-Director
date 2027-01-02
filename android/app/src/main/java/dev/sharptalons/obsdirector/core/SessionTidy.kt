package dev.sharptalons.obsdirector.core

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What [SessionTidy] needs of the phone, so that it can be run, and stopped anywhere, in a test. */
internal interface TidyHost {
    /** the app's files */
    val dir: File
    fun now(): Long = System.currentTimeMillis()
    /** whether a screen, the player or an export is in the middle of session [file] */
    fun busy(file: String): Boolean = false
    /** whether [piece]'s own sound, read again, is silence; false when it can't be read */
    fun silentFile(piece: File): Boolean = true
    /** clip [clip] of session [from] is in [into] now, [by] later */
    fun moved(from: String, into: String, clip: Clip, by: Long) {}
    /** waits until what [moved] changed is on storage */
    fun settle() {}
    fun removedEmpty() {}
    /** a place where the app may be killed (tests) */
    fun step(name: String) {}
}

/**
 * Looks after sessions that have ended, one at a time: joins those an older version split, lets go of the silent pieces at
 * their start and end, and removes those with nothing in them. The list is always on storage before any file goes.
 */
internal class SessionTidy(private val host: TidyHost) {

    /** The note of a join under way: what follows the list is finished on a later pass or start. */
    @Serializable
    private data class Note(val into: String, val from: String, val by: Long, val clips: List<String>)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val note get() = File(host.dir, "join-note.json")
    /** pieces read again and found not to be silent (or not readable): not read every time */
    private val notSilent = HashSet<String>()

    /**
     * Before sound goes it is read once more: a loudness drawn again holds nothing for a piece that couldn't be read,
     * and that is not silence.
     */
    private fun silent(name: String): Boolean {
        val file = File(ClipStore.sessionsDir, name)
        if (!file.exists()) return true
        if (name in notSilent) return false
        return host.silentFile(file).also { if (!it) notSilent += name }
    }

    private fun recording(file: String) = ClipStore.recordings.value.firstOrNull { it.file == file }
    private fun free(r: Recording) = !r.live && !host.busy(r.file) && !File(host.dir, "swap-note-${r.file}.json").isFile

    fun pass() {
        if (!ClipStore.loadedOk) return
        finishJoin()
        join()
        for (r in ClipStore.recordings.value) {
            if (!r.session || r.live) continue
            val now = recording(r.file) ?: continue
            clearFiles(now)
            if (!free(now)) continue
            val over = host.now() - Sessions.lastAt(now) > Sessions.BREAK_MS
            if (over && Quiet.empty(now) && now.segments.all { silent(it.name) }) {
                if (ClipStore.removeEmpty(now)) host.removedEmpty()
            } else trim(now, over)
        }
    }

    private fun trim(r: Recording, over: Boolean) {
        if (r.rebuilt) return
        val cut = Quiet.cuttable(r.envelope, r.segments, Quiet.held(r), over, r.durationMs).filter { silent(it.name) }
        if (cut.isEmpty()) return
        val after = Quiet.without(r, cut, cut.sumOf { File(ClipStore.sessionsDir, it.name).length() })
        if (after === r || !ClipStore.swap(listOf(r), listOf(after))) return
        host.step("noted")
        clearFiles(after)
    }

    /** The files of pieces let go, once the list that says so is on storage (again after a stop). */
    private fun clearFiles(r: Recording) {
        val left = r.silence?.files.orEmpty().map { File(ClipStore.sessionsDir, it) }.filter { it.exists() }
        if (left.isNotEmpty() && ClipStore.stored()) left.forEach { it.delete() }
    }

    private fun join() {
        while (true) {
            val sessions = ClipStore.recordings.value.filter { it.session }.sortedBy { it.startedAt }
            val pair = sessions.zipWithNext().firstNotNullOfOrNull { (a, b) ->
                Sessions.joinAt(a, b)?.takeIf { free(a) && free(b) }?.let { Triple(a, b, it) }
            } ?: return
            val (a, b, by) = pair
            val kept = Note(a.file, b.file, by, b.clips.map { it.id })
            if (!SafeWrite.text(note, json.encodeToString(kept))) return
            host.step("join noted")
            if (!ClipStore.joinSessions(a, b, Sessions.joined(a, b, by))) { note.delete(); return }
            host.step("joined")
            if (!finishJoin()) return
        }
    }

    /** What follows a join that is in the list: safe to do again. False: the list couldn't be written yet. */
    private fun finishJoin(): Boolean {
        if (!note.isFile) return true
        val n = runCatching { json.decodeFromString<Note>(note.readText()) }.getOrNull()
        val into = n?.let { recording(it.into) }
        if (n != null && into != null && recording(n.from) == null) {
            if (!ClipStore.stored()) return false
            for (c in into.clips) if (c.id in n.clips) host.moved(n.from, n.into, c, n.by)
            host.settle()
        }
        note.delete()
        return true
    }
}
