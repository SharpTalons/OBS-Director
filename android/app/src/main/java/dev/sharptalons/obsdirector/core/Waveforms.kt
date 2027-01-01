package dev.sharptalons.obsdirector.core

import android.content.Context
import android.os.PowerManager
import android.os.Process
import dev.sharptalons.obsdirector.audio.ClipAudio
import dev.sharptalons.obsdirector.audio.PcmCodec
import dev.sharptalons.obsdirector.audio.Reader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Makes a session's loudness again from its saved sound, where its file is gone, so its waveform is drawn. In the
 * background at the lowest priority, a piece at a time, held back while monitoring, exporting or saving battery; what is done is
 * kept, so it carries on where it was. A session that is done has its estimated clips matched to their exact place.
 */
object Waveforms {
    /** [done] of the [total] sessions with saved sound have their waveform. */
    data class Progress(val done: Int, val total: Int)

    private val progressState = MutableStateFlow<Progress?>(null)
    /** while it runs; null when it doesn't */
    val progress: StateFlow<Progress?> get() = progressState

    private val waitingState = MutableStateFlow<String?>(null)
    /** why the sessions still to do wait; null while they are drawn, or none is left */
    val waiting: StateFlow<String?> get() = waitingState

    private fun hasSound(r: Recording) = r.session && !r.live && r.segments.isNotEmpty()

    /** The sessions still to do: those with clips first, the newest first. */
    fun wanted(list: List<Recording>, dir: File? = null): List<Recording> =
        list.filter { hasSound(it) && it.envelope.isEmpty() && (dir == null || !nothing(dir, it.file).exists()) }
        .sortedWith(compareBy<Recording> { it.clips.isEmpty() }.thenByDescending { it.startedAt })

    /** Says that session [file] was looked at and has nothing to draw, so it isn't looked at again. */
    private fun nothing(dir: File, file: String) = LoudnessFiles(File(dir, "loudness-making")).fileOf(file).let { File(it.path + ".none") }

    /**
     * Session [r]'s loudness, one value per 100 ms, [loud] reading each piece. What is done is kept after every piece.
     * Null when [go] said to stop: it carries on from there next time. A piece that can't be read stays flat.
     */
    fun make(dir: File, r: Recording, loud: (File) -> FloatArray?, go: () -> Boolean): List<Float>? {
        val kept = LoudnessFiles(File(dir, "loudness-making"))
        val values = kept.readOne(r.file)?.toMutableList() ?: mutableListOf()
        for (s in r.segments.sortedBy { it.startMs }) {
            val from = (s.startMs / 100).toInt()
            val to = (s.endMs / 100).toInt()
            if (to <= values.size) continue
            if (!go()) return null
            val file = File(File(dir, "sessions"), s.name)
            val got = if (file.isFile) loud(file) else null
            // given up part way: not counted as done
            if (got == null && !go()) return null
            while (values.size < to) values += 0f
            if (got != null) for (i in got.indices) if (from + i < to) values[from + i] = got[i]
            kept.write(listOf(Recording(r.file, 0, envelope = values.toList())))
        }
        return values
    }

    /**
     * [r] with each estimated clip whose own sound is found in [envelope] put there, moving with its sound. One whose
     * times a PC gave and that was trimmed since its copy was cut keeps those times. Nothing else of the clip changes.
     */
    fun place(dir: File, r: Recording, envelope: List<Float>, loud: (File) -> FloatArray?): Recording {
        var changed = false
        val clips = r.clips.map { c ->
            val own = File(File(dir, "clipaudio"), c.ownFile)
            if (!Rescue.movable(c) || c.ownFile.isEmpty() || !own.isFile) return@map c
            val at = loud(own)?.let { Rescue.match(envelope, it) }?.let { it * 100L } ?: return@map c
            changed = true
            // as long as when its copy was cut, the clip lies in it as it did then, however far the clocks were apart
            val untrimmed = kotlin.math.abs(c.ownToMs - c.ownFromMs - c.lengthMs - 2 * ClipAudio.SPARE_MS) <= 3_000
            if (c.timed && !untrimmed) c.copy(ownFromMs = at, ownToMs = at + c.ownToMs - c.ownFromMs, unplaced = false)
            else Rescue.shifted(c, at - c.ownFromMs).copy(unplaced = false, createdAt = r.startedAt + maxOf(0, c.startMs + at - c.ownFromMs))
        }
        return if (changed) r.copy(clips = clips.sortedBy { it.startMs }) else r
    }

    /** Session [r] drawn: false when [go] said to stop. */
    internal fun draw(dir: File, r: Recording, loud: (File) -> FloatArray?, go: () -> Boolean): Boolean {
        val values = make(dir, r, loud, go) ?: return false
        if (values.isEmpty()) {
            nothing(dir, r.file).apply { parentFile?.mkdirs() }.createNewFile()
            nothingThere += r.file
        } else {
            val was = ClipStore.recordings.value.firstOrNull { it.file == r.file && it.envelope.isEmpty() } ?: return true
            // changed just now: what is made stays, and it is taken in next time
            if (!ClipStore.swap(listOf(was), listOf(was.copy(envelope = values)))) return true
        }
        // the app's own working file, no longer needed
        LoudnessFiles(File(dir, "loudness-making")).fileOf(r.file).delete()
        return true
    }

    /** [place] for entry [file], its sound read without holding the list up; false when the entry changed meanwhile. */
    internal fun placeIn(dir: File, file: String, loud: (File) -> FloatArray?): Boolean {
        val was = ClipStore.recordings.value.firstOrNull { it.file == file } ?: return true
        return ClipStore.swap(listOf(was), listOf(place(dir, was, was.envelope, loud)))
    }

    // ------------------------------------------------------------- on the phone

    /** A sound that couldn't be read once is not silence for good: the marks of "nothing to draw" go at each start. */
    internal fun forgetNothing(dir: File) {
        File(dir, "loudness-making").listFiles { f -> f.name.endsWith(".none") }.orEmpty().forEach { it.delete() }
    }

    private val thread = java.util.concurrent.Executors.newSingleThreadExecutor { run ->
        Thread { Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST); run.run() }.apply { name = "waveforms" }
    }
    private val scope = CoroutineScope(SupervisorJob() + thread.asCoroutineDispatcher())
    /** clips looked for in this run of the app, by "id|loudness length" */
    private val tried = HashSet<String>()

    fun start(context: Context) {
        val app = context.applicationContext
        val power = app.getSystemService(PowerManager::class.java)
        scope.launch {
            forgetNothing(app.filesDir)
            while (true) {
                delay(5_000)
                waitingState.value = stillWaiting(held(power), ClipStore.loadedOk, ClipStore.recordings.value, nothingThere)
                runCatching { pass(app.filesDir) { quiet(power) } }.onFailure { AppLog.e("waveforms", "Drawing a waveform again failed.", it) }
                progressState.value = null
            }
        }
    }

    /** Not monitoring live or exporting, and the phone isn't saving battery. Listening to clips and browsing don't stop it. */
    private fun quiet(power: PowerManager?): Boolean = held(power) == null

    private fun held(power: PowerManager?): String? = heldBy(Director.listening.value, PhoneVideos.coming.value.isNotEmpty(), Busy.now.value.isNotEmpty(),
        RescueRun.running.value, power?.isPowerSaveMode == true)

    /** Why drawing waits; null: it goes on. */
    internal fun heldBy(listening: Boolean, videoComing: Boolean, busy: Boolean, checking: Boolean, saving: Boolean): String? = when {
        listening -> "Waiting until you stop monitoring"
        videoComing -> "Waiting for a video to arrive"
        busy -> "Waiting for a file to be made ready"
        checking -> "Waiting for the clip list to be checked"
        saving -> "Waiting: power saving is on"
        else -> null
    }

    /** sessions found in this run to have nothing to draw */
    private val nothingThere: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** [why], while there is a session left to draw; from memory only, never the disk. */
    internal fun stillWaiting(why: String?, loaded: Boolean, list: List<Recording>, nothing: Set<String>): String? =
        why?.takeIf { loaded && wanted(list).any { it.file !in nothing } }

    private fun pass(dir: File, go: () -> Boolean) {
        if (!ClipStore.loadedOk) return
        fun loud(f: File) = Rescue.lengthOf(f)?.let { ms ->
            kotlinx.coroutines.runBlocking { Reader.waves.read("loud:${f.path}|${f.length()}", screen = false) { on -> PcmCodec.loudness(f, ms) { on() && go() } } }
        }
        for (r in wanted(ClipStore.recordings.value, dir)) {
            if (!go()) return
            val all = ClipStore.recordings.value.filter(::hasSound)
            progressState.value = Progress(all.size - wanted(all, dir).size, all.size)
            val started = android.os.SystemClock.elapsedRealtime()
            if (!draw(dir, r, ::loud, go)) return
            AppLog.i("waveforms", "Drew ${r.file} again: ${(r.segments.maxOfOrNull { it.endMs } ?: 0) / 60_000} min of sound in ${(android.os.SystemClock.elapsedRealtime() - started) / 1000} s.")
        }
        // estimated clips of every session that has its loudness
        for (r in ClipStore.recordings.value) {
            if (!hasSound(r) || r.envelope.isEmpty() || r.clips.none { Rescue.movable(it) && "${it.id}|${r.envelope.size}" !in tried }) continue
            if (!go()) return
            if (placeIn(dir, r.file, ::loud) && go()) r.clips.forEach { tried += "${it.id}|${r.envelope.size}" }
        }
    }
}
