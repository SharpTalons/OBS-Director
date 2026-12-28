package dev.sharptalons.obsdirector.core

import android.content.Context
import dev.sharptalons.obsdirector.audio.ClipAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Gives every clip its own copy of its sound (10 s either side), cut from the session audio as soon
 * as the clip exists and again whenever its times change. The session audio is what a clip is
 * trimmed against, but it is cleared after "Keep it for" days (or lost if the app was killed
 * before a piece was finished); the clip's own copy means a clip always plays.
 *
 * Playback uses the session audio when it has the part asked for, and the clip's own copy when it
 * doesn't ([Director.clipAudio]).
 */
object ClipKeeper {
    internal lateinit var dir: File
        private set
    private lateinit var prefs: android.content.SharedPreferences
    private const val TOLD = "noSessionAudioTold"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    fun init(context: Context) {
        dir = File(context.filesDir, "clipaudio").apply { mkdirs() }
        prefs = context.getSharedPreferences("clipkeeper", Context.MODE_PRIVATE)
    }

    fun fileOf(c: Clip): File? = if (c.ownFile.isEmpty() || !::dir.isInitialized) null else File(dir, c.ownFile).takeIf { it.exists() }

    /** Takes in a clip's own copy from a backup, unless this phone has it already. */
    fun importFile(name: String, from: java.io.InputStream) {
        if (!::dir.isInitialized) return
        val f = File(dir, name)
        if (f.exists()) return
        val part = File(dir, "$name.part")
        java.io.FileOutputStream(part).use { from.copyTo(it); it.fd.sync() }
        part.renameTo(f)
    }

    /** Cuts (or recuts) the clip's own copy when it is missing or no longer matches the clip's times. */
    fun schedule(recording: String, clipId: String) {
        if (!::dir.isInitialized) return
        scope.launch { lock.withLock { runCatching { keep(recording, clipId) }.onFailure { AppLog.e("clipaudio", "Couldn't keep a clip's own audio", it) } } }
    }

    private suspend fun keep(recording: String, clipId: String) {
        val r = ClipStore.recordings.value.firstOrNull { it.file == recording } ?: return
        val c = r.clips.firstOrNull { it.id == clipId } ?: return
        val from = (c.startMs - ClipAudio.SPARE_MS).coerceAtLeast(0)
        val to = c.endMs + ClipAudio.SPARE_MS
        // a rebuilt clip's own copy is what there is of it: kept while it holds the clip, never cut again from the session
        if (fileOf(c) != null && (c.fromOwn || c.rebuilt && c.startMs >= c.ownFromMs && c.endMs <= c.ownToMs)) return
        // already holds this clip's stretch
        if (fileOf(c) != null && c.ownFromMs <= from && c.ownToMs >= to) return
        val pieces = Director.sessionAudio(r, from, to)
        if (pieces.isEmpty() && fileOf(c) == null) keepFromObs(r, c)?.let { return }
        if (pieces.isEmpty()) {
            // nothing to cut from: keep what is there, the clip plays from its own copy. Said once
            // per clip: the session audio won't come back, and this is tried again at every start
            val key = "$recording/${c.id}"
            val told = prefs.getStringSet(TOLD, emptySet()).orEmpty()
            if (key !in told) {
                AppLog.w("clipaudio", "No session audio to keep for clip ${c.id} of $recording (${from / 1000}-${to / 1000} s). (Said once.)")
                prefs.edit().putStringSet(TOLD, told + key).apply()
            }
            return
        }
        val name = "$recording-${c.id}-${System.currentTimeMillis()}.m4a"
        val out = File(dir, name)
        val ok = withContext(Dispatchers.IO) { ClipAudio.cut(pieces, c.startMs, c.endMs, out) }
        if (ok) SafeWrite.sync(out)
        if (!ok) { out.delete(); AppLog.w("clipaudio", "Couldn't cut clip ${c.id} of $recording."); return }
        val old = c.ownFile
        ClipStore.update(recording) { rec ->
            rec.copy(clips = rec.clips.map {
                if (it.id == c.id && it.startMs == c.startMs && it.endMs == c.endMs) it.copy(ownFile = name, ownFromMs = from, ownToMs = to) else it
            })
        }
        val stillThere = ClipStore.recordings.value.firstOrNull { it.file == recording }?.clips?.firstOrNull { it.id == c.id }?.ownFile == name
        if (!stillThere) out.delete() // the clip changed while this was cut; the next schedule does it again
        else if (old.isNotEmpty() && old != name && !c.rebuilt && ClipStore.loadedOk) {
            // the list naming the new one is on storage before the old one goes
            val list = ClipStore.ticket
            SafeWrite.flush()
            if (ClipStore.isWritten(list)) File(dir, old).delete()
        }
    }

    /** The synced copy of OBS recording [file] on this phone, if it is there. */
    fun obsCopy(file: String): String? = SyncManager.of(file).takeIf { it.state == Sync.SYNCED }?.localPath?.takeIf { it.isNotEmpty() && File(it).isFile }

    /** Whether all that can come of clip [c]'s sound has come from the PC. */
    private fun obsReady(r: Recording, c: Clip) =
        RestoreFile.sound(RestoreFile.obsFiles(r, c), SyncManager::stateFor, { obsCopy(it) != null }, cutFailed = false) == RestoreFile.Sound.ADD

    /**
     * A clip whose sound is gone takes its own copy from the OBS recordings' sound: from all that hold it, or from the one
     * holding most where they can't be joined. Its name; null when it couldn't.
     */
    private suspend fun keepFromObs(r: Recording, c: Clip): String? {
        if (!obsReady(r, c)) return null
        val parts = RestoreFile.obsSound(r, c, ::obsCopy)
        if (parts.isEmpty()) return null
        val name = "${r.file}-${c.id}-${System.currentTimeMillis()}.m4a"
        val out = File(dir, name)
        suspend fun cut(of: List<RestoreFile.ObsPart>) = withContext(Dispatchers.IO) {
            ClipAudio.cut(of.map { File(it.path) to it.startsAt }, of.first().fromMs, of.last().toMs, out, spareMs = 0, limits = of.map { it.fromMs..it.toMs })
        }
        var used = parts
        var ok = cut(used)
        if (!ok && parts.size > 1) {
            used = listOf(parts.maxBy { minOf(c.endMs, it.toMs) - maxOf(c.startMs, it.fromMs) })
            ok = cut(used)
        }
        if (!ok) { out.delete(); AppLog.w("clipaudio", "Couldn't cut clip ${c.id} of ${r.file} from the OBS copy."); return null }
        SafeWrite.sync(out)
        ClipStore.update(r.file) { rec ->
            rec.copy(clips = rec.clips.map { if (it.id == c.id) it.copy(ownFile = name, ownFromMs = used.first().fromMs, ownToMs = used.last().toMs) else it })
        }
        return name
    }

    /** Takes clip [clipId]'s sound from the PC's copies now; false when that didn't work. */
    suspend fun addFromObs(recording: String, clipId: String): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching {
                val r = ClipStore.recordings.value.firstOrNull { it.file == recording }
                val c = r?.clips?.firstOrNull { it.id == clipId }
                r != null && c != null && (fileOf(c) != null || keepFromObs(r, c) != null)
            }.onFailure { AppLog.e("clipaudio", "Couldn't take a clip's sound from the OBS copy", it) }.getOrDefault(false)
        }
    }

    /** Sound has come from the PC: the clips that had none and are in it take theirs. */
    fun fromObsCopies() {
        if (!::dir.isInitialized) return
        for (r in ClipStore.recordings.value) for (c in r.clips) if (fileOf(c) == null && obsReady(r, c)) schedule(r.file, c.id)
    }

    /** Deletes own copies that no clip uses any more (a clip or recording deleted, or recut). */
    /** Own copies of clips just deleted, kept while their deletion can still be undone (only in memory: the sweep at start cleans up). */
    private val held = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Keeps [names] from the sweep while a deletion can be undone. */
    fun hold(names: Collection<String>) { held += names.filter { it.isNotEmpty() } }

    /** Lets [names] go once Undo is no longer possible; the sweep deletes them if no clip uses them again. */
    fun release(names: Collection<String>) { held -= names.toSet(); sweep() }

    fun sweep() {
        if (!::dir.isInitialized) return
        scope.launch {
            lock.withLock {
                if (!ClipStore.loadedOk) return@withLock
                Sweeps.clipAudio(dir, ClipStore.recordings.value, ClipStore.deleted, ClipStore.keep, held)
            }
        }
    }

    /** Every clip of every recording that has no copy of its own yet: done once after the update, and after a crash. */
    fun catchUp() {
        for (r in ClipStore.recordings.value) for (c in r.clips) if (c.ownFile.isEmpty() || c.ownToMs <= c.ownFromMs || fileOf(c) == null) schedule(r.file, c.id)
    }
}
