package dev.sharptalons.obsdirector.core

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import dev.sharptalons.obsdirector.audio.ClipAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File

/**
 * A copy of every clip and every saved OBS recording's sound in the phone's shared storage, in
 * Music › OBS Director › Clips and Music › OBS Director › OBS recordings, as .m4a files any app can
 * open, offline. The app's own store stays the source: a clip that is trimmed or given a note is
 * written again under its new name, and one that is deleted goes from the folder too.
 *
 * A clip is copied once its sound is all saved (straight away for a finished one; for one ended
 * moments ago, once the sound up to its end is on disk). Clips saved after a crash are copied the
 * next time the app opens, without a connection.
 */
@android.annotation.SuppressLint("StaticFieldLeak") // holds only the application context
object Library {
    const val FOLDER = "Music/OBS Director"
    private const val CLIPS = "$FOLDER/Clips/"
    private const val RECORDINGS = "$FOLDER/OBS recordings/"

    /** What has been copied: the file in shared storage, and what it was made from. */
    @Serializable
    private data class Entry(val uri: String, val made: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private lateinit var app: Context
    private val json = Json { ignoreUnknownKeys = true }
    private val index = HashMap<String, Entry>()
    private val indexFile get() = File(app.filesDir, "library.json")

    fun init(context: Context) {
        app = context.applicationContext
        runCatching {
            val m: Map<String, Entry> = json.decodeFromString(indexFile.readText())
            index.putAll(m)
        }
        scope.launch {
            // again whenever the clips change or the setting is switched, and every few seconds,
            // for clips whose sound was still arriving and AAC files that have just been saved
            combine(ClipStore.recordings, Prefs.settings) { recs, s -> recs to s.libraryCopy }.collect { (recs, on) ->
                if (on) sync(recs)
            }
        }
        scope.launch { while (true) { delay(5000); if (Prefs.settings.value.libraryCopy) sync(ClipStore.recordings.value) } }
    }

    private val lock = Any()
    private val running = Mutex()
    /** Files checked to still be in shared storage since the app started (checked once each). */
    private val verified = HashSet<String>()

    private fun stillThere(e: Entry): Boolean {
        if (e.uri in verified) return true
        return exists(e.uri).also { if (it) verified += e.uri }
    }

    private suspend fun sync(recordings: List<Recording>) = running.withLock {
        val wanted = HashSet<String>()
        for (r in recordings) for (c in r.clips) {
            val key = "clip:" + c.id
            wanted += key
            val name = fileName(c.fullName() ?: "${r.file.substringBeforeLast('.')} clip ${Director.tc(c.startMs).replace(':', '-')}")
            // a clip whose sound is put together again from the OBS copy is copied again too
            val made = "$name|${c.startMs}|${c.endMs}|${c.audioSource}|${c.repairedFile}"
            val had = synchronized(lock) { index[key] }
            if (had != null && had.made == made && stillThere(had)) continue
            // the live session: wait until its sound up to the clip's end is on disk
            val live = Director.liveLengthMs(r.file)
            if (live != null && live < c.endMs) continue
            copyClip(key, r, c, name, made)
        }
        val aacDir = File(app.filesDir, "aac")
        aacDir.listFiles { f -> f.name.endsWith(".m4a") }?.forEach { f ->
            val key = "aac:" + f.name
            wanted += key
            val made = "${f.name}|${f.length()}|${f.lastModified()}"
            val had = synchronized(lock) { index[key] }
            if (had != null && had.made == made && stillThere(had)) return@forEach
            put(key, RECORDINGS, f.name, made) { out -> f.inputStream().use { it.copyTo(out) }; true }
        }
        // gone from the app: gone from the folder too
        val stale = synchronized(lock) { index.keys.filter { it !in wanted } }
        for (key in stale) {
            val e = synchronized(lock) { index.remove(key) } ?: continue
            runCatching { app.contentResolver.delete(Uri.parse(e.uri), null, null) }
        }
        if (stale.isNotEmpty()) saveIndex()
    }

    private suspend fun copyClip(key: String, r: Recording, c: Clip, name: String, made: String) {
        val pieces = Director.clipAudio(r, c, (c.startMs - ClipAudio.SPARE_MS).coerceAtLeast(0), c.endMs + ClipAudio.SPARE_MS)
        if (pieces.isEmpty()) return
        val tmp = File(app.cacheDir, "library-${c.id}.m4a")
        try {
            if (!ClipAudio.cut(pieces, c.startMs, c.endMs, tmp)) return
            put(key, CLIPS, "$name.m4a", made) { out -> tmp.inputStream().use { it.copyTo(out) }; true }
        } finally {
            tmp.delete()
        }
    }

    /** Writes one file into shared storage, replacing what [key] had before. */
    private fun put(key: String, folder: String, display: String, made: String, write: (java.io.OutputStream) -> Boolean) {
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, display)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return
        val ok = runCatching { resolver.openOutputStream(uri)?.use(write) ?: false }.getOrDefault(false)
        if (!ok) { runCatching { resolver.delete(uri, null, null) }; return }
        runCatching { resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
        val old = synchronized(lock) { index.put(key, Entry(uri.toString(), made)) }
        if (old != null && old.uri != uri.toString()) runCatching { resolver.delete(Uri.parse(old.uri), null, null) }
        saveIndex()
    }

    /** Still there: someone may have deleted or moved it in a file manager. */
    private fun exists(uri: String): Boolean = runCatching {
        app.contentResolver.query(Uri.parse(uri), arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: false
    }.getOrDefault(false)

    private fun fileName(name: String) = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(120)

    private fun saveIndex() {
        val copy = synchronized(lock) { HashMap(index) }
        runCatching {
            val tmp = File(indexFile.path + ".tmp")
            tmp.writeText(json.encodeToString<Map<String, Entry>>(copy))
            tmp.renameTo(indexFile)
        }
    }
}
