package dev.sharptalons.obsdirector.core

import android.content.Context
import dev.sharptalons.obsdirector.audio.PcmCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Runs [Rescue] off the main thread: once at start when [ClipStore] says one is needed, and again with the PC's lists
 * when it connects.
 */
object RescueRun {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var folder: File? = null
    private val runningState = MutableStateFlow(false)
    val running: StateFlow<Boolean> get() = runningState

    fun start(context: Context) {
        folder = context.filesDir
        if (ClipStore.rescue.value.needed) run()
        // at every start: a list rebuilt before is put right as far as what is known now allows
        else scope.launch { lock.withLock { runCatching { healOnce(context.filesDir) }.onFailure { AppLog.e("rescue", "Putting the dates right failed.", it) } } }
        // and again whenever the PC says when its recordings began
        scope.launch {
            SyncManager.times.drop(1).collect {
                if (ClipStore.rescue.value.needed || !ClipStore.loadedOk) return@collect
                lock.withLock { runCatching { heal(context.filesDir) }.onFailure { e -> AppLog.e("rescue", "Putting the dates right failed.", e) } }
            }
        }
    }

    /** the version of what [Rescue.heal] puts right */
    private const val HEAL = 1

    private fun starts() = SyncManager.times.value.associate { it.file to it.startedAt }

    /** Once, for what an earlier version's rescue wrote. */
    internal fun healOnce(dir: File) {
        if (heal(dir)) ClipStore.healed(HEAL)
    }

    /** Worked out without holding the list up; again if it changed meanwhile. False when it kept changing. */
    private fun heal(dir: File, pc: List<Rescue.Hint> = emptyList()): Boolean {
        repeat(5) {
            val was = ClipStore.recordings.value
            if (was.none { r -> r.rebuilt || r.clips.any { it.rebuilt || it.unplaced } }) return true
            val lengths = SyncManager.times.value.associate { it.file to it.lengthMs }
            if (ClipStore.swap(was, Rescue.heal(dir, was, ClipStore.deleted, starts(), lengths, pc, Prefs.settings.value.hiddenObs,
                    SyncManager.syncs.value.keys))) return true
        }
        return false
    }

    /** After a restore: what it brought is put right like what a rescue wrote. */
    internal fun putRight(dir: File) {
        runCatching { heal(dir) }.onFailure { AppLog.e("rescue", "Putting the dates right failed.", it) }
    }

    /** Try again on Recordings. */
    fun retry() {
        ClipStore.rescueAgain()
        run()
    }

    private fun run() {
        val dir = folder ?: return
        runningState.value = true
        scope.launch {
            lock.withLock {
                runningState.value = true
                runCatching {
                    // the session being captured right now is still writing its pieces: left to it
                    if (!local(dir, ::loudness, Director.sessionId)) AppLog.w("rescue", "The list couldn't be written, so nothing is cleared away yet.")
                    else AppLog.holdOldLogs = false
                }.onFailure { AppLog.e("rescue", "Getting the recordings back failed.", it) }
                runningState.value = false
            }
            Director.recoverClip()
            ClipKeeper.catchUp()
            if (Director.link.value == LinkState.CONNECTED) onConnected()
        }
    }

    /** From what is on the phone. Worked out whole, then written once: killed part-way, it is simply done again. */
    internal fun local(dir: File, envelopeOf: (File) -> FloatArray?, busy: String? = null,
                       saved: List<RestoreFile.Contents> = RestoreFile.newest()): Boolean {
        // the restore files are the best source there is: taken first, so what follows only fills what they lack
        saved.forEach { ClipStore.restore(it.recordings, it.deleted, bringBack = false); RestoreFile.restoreStudio(it, bringBack = false) }
        // then what was there already is put right: adding never changes it
        val healed = heal(dir)
        val before = ClipStore.recordings.value
        val values = LoudnessFiles(File(dir, "loudness"))
        val found = Rescue.run(dir, before, ClipStore.deleted, envelopeOf, starts = starts())
            .filter { it.file != busy }
            .map { r -> if (r.envelope.isNotEmpty()) r else r.copy(envelope = values.readOne(r.file)?.asList().orEmpty()) }
        if (!ClipStore.rescued(found)) return false
        if (healed) ClipStore.healed(HEAL)
        val now = ClipStore.recordings.value
        AppLog.i("rescue", "Rescue done: ${now.size} recordings and ${now.sumOf { it.clips.size }} clips (${before.size} and ${before.sumOf { it.clips.size }} before).")
        return true
    }

    /** With the PC's [lists] (by recording file); [device] is this phone's name there. */
    internal fun withPc(dir: File, lists: Map<String, List<BoothClip>>, device: String): Boolean {
        val hints = Rescue.pcHints(lists, device)
        heal(dir, hints)
        val found = Rescue.apply(dir, ClipStore.recordings.value, hints, ClipStore.deleted, starts())
        if (!ClipStore.rescued(found, done = false)) return false
        AppLog.i("rescue", "Looked through the PC's lists of ${lists.size} recordings.")
        ClipStore.askedPc()
        SafeWrite.flush()
        return true
    }

    /** Connected to the PC: its lists give notes, numbers, names, tags and exact times. */
    fun onConnected() {
        val dir = folder ?: return
        if (!ClipStore.rescue.value.askPc || ClipStore.rescue.value.needed) return
        scope.launch {
            lock.withLock {
                if (!ClipStore.rescue.value.askPc) return@withLock
                runCatching { askPc(dir) }.onFailure { AppLog.e("rescue", "Couldn't look through the PC's lists.", it) }
            }
        }
    }

    private suspend fun askPc(dir: File) {
        if (!Booth.available.value) { if (Booth.welcomed) ClipStore.askedPc(); return }
        SyncManager.reconcile()
        fun names(file: String, key: String? = null): List<String> = runCatching {
            val e = kotlinx.serialization.json.Json.parseToJsonElement(File(dir, file).readText())
            if (e is kotlinx.serialization.json.JsonObject) e.keys.toList()
            else e.jsonArray.mapNotNull { v -> if (key == null) v.jsonPrimitive.content else v.jsonObject[key]?.jsonPrimitive?.content }
        }.getOrDefault(emptyList())
        val files = (names("sent-lists.json") + names("videos.json", "obsFile") + names("videos-wanted.json", "obsFile") +
            names("written-lists.json") + names("pictures.json") + ClipStore.recordings.value.flatMap { it.obsFiles() } +
            SyncManager.times.value.sortedByDescending { it.startedAt }.map { it.file })
            .filter { it.isNotBlank() && !it.startsWith("session-") }.distinct().take(MOST_FILES)
        for (some in files.chunked(8)) if (!Booth.refreshAll(some)) return // not answered: looked at again next time
        withPc(dir, Booth.lists.value.filterKeys { it in files.toSet() }, Prefs.settings.value.deviceName)
    }

    private const val MOST_FILES = 300

    /** A sound file's loudness, one value per 100 ms as the session's is kept. */
    private fun loudness(file: File): FloatArray? = Rescue.lengthOf(file)?.let { ms ->
        kotlinx.coroutines.runBlocking {
            dev.sharptalons.obsdirector.audio.Reader.waves.read("loud:${file.path}|${file.length()}", screen = false) { go -> PcmCodec.loudness(file, ms, go) }
        }
    }
}
