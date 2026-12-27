package dev.sharptalons.obsdirector.core

import android.content.Context
import dev.sharptalons.obsdirector.audio.PcmCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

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
    internal fun local(dir: File, envelopeOf: (File) -> FloatArray?, busy: String? = null): Boolean {
        val before = ClipStore.recordings.value
        val values = LoudnessFiles(File(dir, "loudness"))
        val found = Rescue.run(dir, before, ClipStore.deleted, envelopeOf)
            .filter { it.file != busy }
            .map { r -> if (r.envelope.isNotEmpty()) r else r.copy(envelope = values.readOne(r.file)?.asList().orEmpty()) }
        if (!ClipStore.rescued(found)) return false
        val now = ClipStore.recordings.value
        AppLog.i("rescue", "Rescue done: ${now.size} recordings and ${now.sumOf { it.clips.size }} clips (${before.size} and ${before.sumOf { it.clips.size }} before).")
        return true
    }

    /** With the PC's [lists] (by recording file); [device] is this phone's name there. */
    internal fun withPc(dir: File, lists: Map<String, List<BoothClip>>, device: String): Boolean {
        val found = Rescue.apply(dir, ClipStore.recordings.value, Rescue.pcHints(lists, device), ClipStore.deleted)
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

    /** A sound file's loudness, one value per 100 ms as the session's is kept; decoded half a minute at a time. */
    private fun loudness(file: File): FloatArray? = runCatching {
        run {
            val length = Rescue.lengthOf(file) ?: return@run null
            val step = PcmCodec.RATE / 10 * 2
            val out = ArrayList<Float>()
            var at = 0L
            while (at < length) {
                val pcm = PcmCodec.decode(file, at.toDouble(), minOf(length, at + 30_000).toDouble()) ?: return@run null
                for (w in 0 until pcm.size / step) {
                    var peak = 0
                    for (i in w * step until (w + 1) * step) peak = maxOf(peak, abs(pcm[i].toInt()))
                    out += sqrt(peak / 32768f)
                }
                at += 30_000
            }
            out.toFloatArray()
        }
    }.getOrNull()
}
