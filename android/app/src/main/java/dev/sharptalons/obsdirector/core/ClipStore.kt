package dev.sharptalons.obsdirector.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Recordings and their clips, kept as one JSON file on this device. */
object ClipStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private lateinit var file: File
    lateinit var sessionsDir: File
        private set
    /** each entry's loudness, beside the list */
    private lateinit var loudness: LoudnessFiles
    private val state = MutableStateFlow<List<Recording>>(emptyList())
    val recordings: StateFlow<List<Recording>> get() = state

    fun init(context: Context) {
        file = File(context.filesDir, "recordings.json")
        sessionsDir = File(context.filesDir, "sessions").apply { mkdirs() }
        loudness = LoudnessFiles(File(context.filesDir, "loudness"))
        loadedOk = true
        val read = if (!file.exists()) emptyList() else runCatching { json.decodeFromString<List<Recording>>(file.readText()) }.getOrElse {
            // the list couldn't be read: keep the unreadable file aside rather than let the next save replace it
            loadedOk = false
            AppLog.e("store", "The saved clips list couldn't be read, so it was set aside as recordings.broken.json.", it)
            runCatching { file.copyTo(File(context.filesDir, "recordings.broken.json"), overwrite = true) }
            emptyList()
        }
        // values still in the list: written before 0.38, taken over into their own files now
        val inList = read.any { it.envelope.isNotEmpty() }
        val loaded = loudness.read(read).map { mended(it) }
        // a session still marked live: the app was closed or killed while it ran
        interrupted = loaded.firstOrNull { it.live && it.session }?.file
        state.value = loaded.map { if (it.live && it.session) recoverAudio(it) else it.copy(live = false) }
        if (interrupted != null || inList || loaded.indices.any { loaded[it].obs != read[it].obs }) save(state.value)
        else if (loadedOk) loudness.sweep(state.value)
    }

    private fun mended(r: Recording) = if (r.session) mendSpans(r.obs).let { if (it === r.obs) r else r.copy(obs = it) } else r

    /**
     * The saved list was read (or there was none yet): [recordings] says what clips there are. False when it couldn't be read, or
     * before [init]: then an empty list means nothing, and nothing may be deleted for want of a clip in it.
     */
    var loadedOk = false
        private set

    /** The session that was running when the app last stopped without ending it, if any. */
    var interrupted: String? = null
        private set

    /**
     * Takes in the audio of a session the app didn't get to finish: the pieces on disk that the
     * store doesn't list yet (the one being written, and any being finished), each cut back to its
     * last whole frame. Pieces follow one another without gaps, so each starts where the last ended.
     */
    private fun recoverAudio(r: Recording): Recording {
        val known = r.segments.map { it.name }.toSet()
        var at = r.segments.maxOfOrNull { it.endMs } ?: 0L
        val found = ArrayList<AudioSeg>()
        sessionsDir.listFiles { f -> f.name.startsWith(r.file + "-") && f.name.endsWith(".aac") && f.name !in known }
            ?.sortedBy { it.name }
            ?.forEach { f ->
                val frames = runCatching { dev.sharptalons.obsdirector.audio.Adts.repair(f) }.getOrDefault(0L)
                if (frames <= 0) { f.delete(); return@forEach }
                val ms = dev.sharptalons.obsdirector.audio.Adts.durationMs(frames, dev.sharptalons.obsdirector.audio.AudioEngine.RATE)
                found += AudioSeg(f.name, at, at + ms)
                at += ms
            }
        return r.copy(live = false, segments = r.segments + found, durationMs = maxOf(r.durationMs, at))
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    @Synchronized
    private fun save(list: List<Recording>) {
        state.value = list
        // the loudness first: the JSON leaves it out only once its file has it
        val kept = loudness.write(list)
        runCatching {
            val tmp = File(file.parentFile, "recordings.json.tmp")
            // straight to the file, not through one big string first: the list carries every
            // session's waveform, and building it whole each save made a sudden peak in memory
            tmp.outputStream().buffered().use { json.encodeToStream(kept, it) }
            // gone entries' files only once the list without them is in place
            if (tmp.renameTo(file) && loadedOk) loudness.sweep(list)
        }
    }

    fun newId(): String = UUID.randomUUID().toString().take(8)

    /** A new session, which becomes the live one. */
    @Synchronized
    fun startSession(id: String): Recording {
        val rec = Recording(file = id, startedAt = System.currentTimeMillis(), live = true, session = true)
        save(listOf(rec) + state.value.map { it.copy(live = false) })
        return rec
    }

    /** The recording for [fileName], created if this is the first we hear of it. */
    @Synchronized
    fun ensure(fileName: String, live: Boolean): Recording {
        val list = state.value
        val found = list.firstOrNull { it.file == fileName }
        if (found != null) {
            if (found.live != live) save(list.map { if (it.file == fileName) it.copy(live = live) else it })
            return state.value.first { it.file == fileName }
        }
        val rec = Recording(file = fileName, startedAt = System.currentTimeMillis(), live = live)
        save(listOf(rec) + list.map { if (live) it.copy(live = false) else it })
        return rec
    }

    /**
     * Takes in clips from a backup: recordings this phone doesn't have are added, and for those it
     * has, only the clips it doesn't have yet. Returns how many clips came in.
     */
    @Synchronized
    fun importClips(incoming: List<Recording>): Int {
        var list = state.value
        var added = 0
        for (inc in incoming) {
            val have = list.firstOrNull { it.file == inc.file }
            if (have == null) {
                list = list + mended(inc.copy(live = false))
                added += inc.clips.size
            } else {
                val ids = have.clips.map { it.id }.toSet()
                val fresh = inc.clips.filter { it.id !in ids }
                if (fresh.isNotEmpty()) {
                    added += fresh.size
                    list = list.map { if (it.file == inc.file) it.copy(clips = (it.clips + fresh).sortedBy { c -> c.startMs }) else it }
                }
            }
        }
        if (added > 0) save(list.map { mended(it) }.sortedByDescending { it.startedAt })
        return added
    }

    @Synchronized
    fun update(fileName: String, change: (Recording) -> Recording) {
        save(state.value.map { if (it.file == fileName) change(it) else it })
    }

    /** Adds [clip]; false when that recording isn't here any more. */
    fun addClip(fileName: String, clip: Clip): Boolean {
        var added = false
        update(fileName) { r -> added = true; r.copy(clips = (r.clips + clip).sortedBy { it.startMs }) }
        if (added) ClipKeeper.schedule(fileName, clip.id)
        return added
    }

    fun updateClip(fileName: String, clip: Clip) {
        update(fileName) { r -> r.copy(clips = r.clips.map { if (it.id == clip.id) clip else it }.sortedBy { it.startMs }) }
        ClipKeeper.schedule(fileName, clip.id)
    }

    fun removeClip(fileName: String, clipId: String) {
        update(fileName) { r -> r.copy(clips = r.clips.filterNot { it.id == clipId }) }
        ClipKeeper.sweep()
    }

    /** Deletes one recording from this phone: its clips, notes and saved audio. The file on the PC stays. */
    @Synchronized
    fun removeRecording(fileName: String) {
        val list = state.value
        list.firstOrNull { it.file == fileName }?.let { deleteAudio(it) }
        save(list.filterNot { it.file == fileName })
        ClipKeeper.sweep()
    }

    /**
     * Deletes every recording kept on this phone. The one OBS is recording now stays (its audio is
     * still being saved) but loses its clips. Returns how many recordings were deleted.
     */
    @Synchronized
    fun clearAll(): Int {
        val list = state.value
        val (live, done) = list.partition { it.live }
        done.forEach { deleteAudio(it) }
        save(live.map { it.copy(clips = emptyList()) })
        ClipKeeper.sweep()
        return done.size
    }

    private fun deleteAudio(r: Recording) = r.audioSegments().forEach { File(sessionsDir, it.name).delete() }

    /** The saved audio of [rec] that overlaps [fromMs]..[toMs], as files and where each starts. */
    fun audioFor(rec: Recording, fromMs: Long, toMs: Long, segments: List<AudioSeg> = rec.audioSegments()): List<Pair<File, Long>> =
        segments.filter { it.endMs > fromMs && it.startMs < toMs }.sortedBy { it.startMs }
            .map { File(sessionsDir, it.name) to it.startMs }.filter { it.first.exists() }

    /**
     * On the auto-delete day, a session with no clips (and no OBS recording) goes whole, its sound
     * with it. A session with clips is kept, with its full session sound, until it's deleted by hand.
     */
    fun pruneOldAudio(days: Int) {
        if (days <= 0) return
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        val list = state.value
        // a session with no clips and no OBS recording is only its sound: on the auto-delete day it goes whole
        val quiet = list.filter { !it.live && it.session && it.clips.isEmpty() && it.obs.isEmpty() && it.startedAt < cutoff }
        if (quiet.isEmpty()) return
        quiet.forEach { AppLog.i("store", "Deleting ${it.file}: no clips, no OBS recording, older than $days days."); deleteAudio(it) }
        save(list.filterNot { q -> quiet.any { it.file == q.file } })
    }
}
