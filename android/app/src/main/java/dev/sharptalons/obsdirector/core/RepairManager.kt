package dev.sharptalons.obsdirector.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.io.File

/**
 * The clips that have their own repaired sound (.m4a files in filesDir/repaired), made by versions that repaired one
 * clip at a time. They keep playing, sharing and being copied from it; no new ones are made, since OBS's sound now goes
 * into the session itself ([SessionSwap]). This keeps the folder clear of what no clip uses.
 */
@android.annotation.SuppressLint("StaticFieldLeak") // holds only the application context
object RepairManager {
    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    val dir: File get() = File(app.filesDir, "repaired").apply { mkdirs() }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun init(context: Context) {
        app = context.applicationContext
        scope.launch {
            combine(ClipStore.recordings, SyncManager.syncs) { _, _ -> }.debounce(2000).collect { wake.trySend(Unit) }
        }
        scope.launch { while (true) { wake.receive(); runCatching { pass() } } }
    }

    fun kick() { wake.trySend(Unit) }

    /** Files being made for a clip not saved yet ([ClipCopy]): not to be cleared away as unused. */
    private val held = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    fun hold(name: String) { held += name }
    fun release(names: Collection<String>) { held -= names.toSet() }

    /** The person chose: "live", or "obs" for a clip that has repaired sound. */
    fun choose(file: String, clipId: String, source: String) {
        ClipStore.update(file) { r -> r.copy(clips = r.clips.map {
            if (it.id == clipId && (source != "obs" || it.repairedFile.isNotEmpty())) it.copy(sourceChosen = true, audioSource = source) else it
        }) }
        kick()
    }

    private fun pass() {
        // clips that had no sound take theirs from a copy that has come
        ClipKeeper.fromObsCopies()
        // repaired sound no clip uses any more (a clip deleted, say)
        if (ClipStore.loadedOk) Sweeps.repaired(dir, ClipStore.recordings.value, ClipStore.deleted, ClipStore.keep, held.toSet())
    }

    /**
     * The session's waveform with clip [c]'s stretch taken from its repaired sound when it has one,
     * so the trimmer shows what will be heard.
     */
    fun envelopeFor(c: Clip, session: List<Float>): List<Float> {
        if (c.audioSource != "obs" || c.repairedFile.isEmpty()) return session
        val env = runCatching { File(dir, "${c.repairedFile}.env").readText().split(',').map { it.toFloat() } }.getOrNull() ?: return session
        val out = session.toMutableList()
        val first = (c.repairedFromMs / 100).toInt()
        for ((j, v) in env.withIndex()) if (first + j in out.indices) out[first + j] = v
        return out
    }
}
