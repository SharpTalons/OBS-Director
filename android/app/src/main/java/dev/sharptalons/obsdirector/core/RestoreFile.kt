package dev.sharptalons.obsdirector.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One folder the restore files are kept in. Reads and writes the phone: never on the main thread. */
interface Shelf {
    fun names(): List<String>
    fun read(name: String): ByteArray?
    /** Puts [bytes] under [name]: written whole beside it first, so there is always a whole file. */
    fun write(name: String, bytes: ByteArray): Boolean
    fun delete(name: String)
}

internal class FileShelf(private val dir: File) : Shelf {
    override fun names(): List<String> = dir.list()?.toList().orEmpty()
    override fun read(name: String): ByteArray? = runCatching { File(dir, name).takeIf { it.isFile }?.readBytes() }.getOrNull()
    override fun write(name: String, bytes: ByteArray) = SafeWrite.write(File(dir, name)) { it.write(bytes) }
    override fun delete(name: String) { File(dir, name).delete() }
}

/**
 * The restore file: every recording and clip with its times, notes, tags, stars and cuts, the OBS stretches, what was
 * deleted and the Clip Studio projects, without any sound, kept by itself in OBS Director › Backup so it outlives the
 * app's data. It is a backup zip ([Backup]) with a few more parts.
 *
 * It is never replaced by a list that lacks far more clips than the person deleted, and not touched while the list
 * isn't trusted ([ClipStore.loadedOk]). Beside it: the version before, and one a day for [DAYS] days.
 */
object RestoreFile {
    private const val NAME = "OBS Director restore file"
    const val MAIN = "$NAME.zip"
    const val PREVIOUS = "$NAME (previous).zip"
    private const val DAYS = 7
    private val DATED = Regex("$NAME \\d{4}-\\d{2}-\\d{2}\\.zip")
    private const val EVERY_MS = 2 * 60_000L
    private const val PHOTO_BYTES = 200_000L
    private const val PHOTOS_BYTES = 2_000_000L

    private const val META = "meta.json"
    private const val LIST = "backup.json"
    private const val DELETED = "deleted.json"
    private const val STUDIO = "studio.json"
    private const val MEDIA = "studiomedia/"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    @Serializable
    data class Meta(val savedAt: Long = 0, val recordings: Int = 0, val clips: Int = 0)

    /** What one holds. */
    class Contents(val recordings: List<Recording>, val deleted: Deleted = Deleted(), val projects: List<StudioProject> = emptyList(),
                   val media: Map<String, ByteArray> = emptyMap(), val meta: Meta = Meta())

    data class Restored(val recordings: Int, val clips: Int)

    /** A file that was found. */
    class Found(val name: String, val contents: Contents)

    /** The file worth offering: what it holds, and when it was written. */
    class Offer(val found: Found, val recordings: Int, val clips: Int)

    sealed interface Outcome {
        data class Saved(val at: Long) : Outcome
        /** as it is already */
        data class Same(val at: Long) : Outcome
        /** left alone: it holds [clips] clips that have gone from the app without being deleted */
        data class Blocked(val clips: Int, val at: Long) : Outcome
        data object Failed : Outcome
        /** nothing to keep and no file */
        data object Nothing : Outcome
    }

    // ------------------------------------------------------------- the zip

    /** A recording without what only fills room; null for one with nothing in it at all. */
    private fun slim(r: Recording): Recording? =
        if (r.clips.isEmpty() && r.obs.isEmpty() && r.audioSegments().isEmpty()) null else r.copy(live = false, envelope = emptyList())

    fun pack(c: Contents, now: Long): ByteArray {
        val recs = c.recordings.mapNotNull(::slim)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
            fun put(name: String, text: String) = put(name, text.toByteArray(Charsets.UTF_8))
            put(META, json.encodeToString(Meta(now, recs.size, recs.sumOf { it.clips.size })))
            put(LIST, json.encodeToString(recs))
            put(DELETED, json.encodeToString(c.deleted))
            put(STUDIO, json.encodeToString(c.projects))
            c.media.forEach { (name, bytes) -> put(MEDIA + name, bytes) }
        }
        return out.toByteArray()
    }

    /** What the restore file in [input] holds; null when it isn't one, or isn't whole. */
    fun unpack(input: InputStream): Contents? = runCatching {
        var meta: Meta? = null
        var recs: List<Recording>? = null
        var deleted = Deleted()
        var projects = emptyList<StudioProject>()
        val media = LinkedHashMap<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                fun text() = String(zip.readBytes(), Charsets.UTF_8)
                when {
                    e.name == META -> meta = json.decodeFromString<Meta>(text())
                    e.name == LIST -> recs = json.decodeFromString<List<Recording>>(text())
                    e.name == DELETED -> deleted = json.decodeFromString<Deleted>(text())
                    e.name == STUDIO -> projects = json.decodeFromString<List<StudioProject>>(text())
                    e.name.startsWith(MEDIA) -> media[File(e.name).name] = zip.readBytes()
                }
                e = zip.nextEntry
            }
        }
        Contents(recs ?: return null, deleted, projects, media, meta ?: return null)
    }.getOrNull()

    // ------------------------------------------------------------- what is missing

    private class Lost(val clips: Int, val entries: Int, val aliveClips: Int, val aliveEntries: Int)

    /** What of [old] isn't in [now] and wasn't deleted. */
    private fun lost(old: List<Recording>, now: List<Recording>, gone: Deleted): Lost {
        fun names(c: Clip) = listOfNotNull(c.id, c.was.ifEmpty { null })
        val ids = now.flatMapTo(HashSet()) { r -> r.clips.flatMap(::names) }
        val entries = now.mapTo(HashSet()) { it.file }
        val alive = old.filter { it.file !in gone.entries }
        val clips = alive.flatMap { it.clips }.filter { c -> names(c).none { it in gone.clips } }
        return Lost(clips.count { c -> names(c).none { it in ids } }, alive.count { it.file !in entries }, clips.size, alive.size)
    }

    /** Far fewer: everything that was left, or more than a few of it. */
    private fun farFewer(lost: Int, of: Int) = lost > 0 && (lost == of || lost > maxOf(2, of / 10))

    /** How many clips [from] holds that the person has deleted and this phone doesn't have. */
    fun deletedIn(from: Contents, phone: List<Recording>, gone: Deleted): Int {
        val here = phone.flatMapTo(HashSet()) { r -> r.clips.map { it.id } }
        val clips = gone.clips + from.deleted.clips
        val entries = gone.entries + from.deleted.entries
        return from.recordings.sumOf { r -> r.clips.count { it.id !in here && (r.file in entries || it.id in clips || it.was in clips) } }
    }

    // ------------------------------------------------------------- keeping it

    private fun ours(name: String) = name.startsWith(NAME) && name.endsWith(".zip")

    /** Every restore file on [shelves] that reads whole, the newest first; the same one kept twice is listed once. */
    fun found(shelves: List<Shelf>): List<Found> = shelves.flatMap { shelf ->
        runCatching { shelf.names().filter(::ours).mapNotNull { n -> shelf.read(n)?.let { unpack(it.inputStream()) }?.let { Found(n, it) } } }
            .getOrDefault(emptyList())
    }.sortedByDescending { it.contents.meta.savedAt }.distinctBy { it.contents.meta }

    /** The one of [found] with the most that this phone lacks and the person didn't delete; null when none has anything. */
    fun offer(found: List<Found>, phone: List<Recording>, gone: Deleted): Offer? {
        val newest = found.firstOrNull() ?: return null
        val deleted = Deleted(gone.clips + newest.contents.deleted.clips, gone.entries + newest.contents.deleted.entries)
        var best: Offer? = null
        var most = 0L
        for (f in found) {
            val l = lost(f.contents.recordings, phone, deleted)
            val much = l.clips * 100_000L + l.entries
            if (much > most) { most = much; best = Offer(f, f.contents.meta.recordings, f.contents.meta.clips) }
        }
        return best
    }

    /** Writes [c] to the first of [shelves] that takes it, unless the file there is better left as it is. */
    fun keep(shelves: List<Shelf>, c: Contents, now: Long = System.currentTimeMillis()): Outcome {
        val newest = found(shelves).firstOrNull()?.contents
        val recs = c.recordings.mapNotNull(::slim)
        if (newest == null && recs.isEmpty() && c.projects.isEmpty()) return Outcome.Nothing
        if (newest != null) {
            val l = lost(newest.recordings, recs, c.deleted)
            val blocked = if (l.aliveClips > 0) farFewer(l.clips, l.aliveClips) else farFewer(l.entries, l.aliveEntries)
            if (blocked) return Outcome.Blocked(l.clips, newest.meta.savedAt)
        }
        for (shelf in shelves) {
            val done = runCatching { keepOn(shelf, c, recs, now) }.onFailure { AppLog.w("restorefile", "Couldn't write it: ${it.message}") }.getOrNull()
            if (done != null) return done
        }
        return Outcome.Failed
    }

    private fun keepOn(shelf: Shelf, c: Contents, recs: List<Recording>, now: Long): Outcome? {
        val old = shelf.read(MAIN)
        val was = old?.let { unpack(it.inputStream()) }
        if (was != null && was.recordings == recs && was.deleted == c.deleted && was.projects == c.projects && was.media.keys == c.media.keys)
            return Outcome.Same(was.meta.savedAt)
        val next = pack(c, now)
        if (was != null && !shelf.write(PREVIOUS, old)) return null
        if (!shelf.write(MAIN, next)) return null
        // the day's copy holds the fullest the day had
        val today = "$NAME ${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))}.zip"
        val day = shelf.read(today)?.let { unpack(it.inputStream()) }
        if (day == null || recs.sumOf { it.clips.size } >= day.meta.clips) shelf.write(today, next)
        // only copies under the names this app gives them
        shelf.names().filter(DATED::matches).sorted().dropLast(DAYS).forEach(shelf::delete)
        return Outcome.Saved(now)
    }

    // ------------------------------------------------------------- getting it back

    /** "Restored 128 clips. 128 have no sound on this phone." */
    fun restoredWords(r: Restored, noSound: Int): String {
        fun some(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"
        val what = when {
            r.clips > 0 -> "Restored ${some(r.clips, "clip")}."
            r.recordings > 0 -> "Restored ${some(r.recordings, "recording")}."
            else -> return "Nothing new: this phone has it all already."
        }
        return what + when {
            noSound <= 0 -> ""
            r.clips == 1 -> " It has no sound on this phone."
            noSound == 1 -> " 1 has no sound on this phone."
            else -> " $noSound have no sound on this phone."
        }
    }

    /** The part of an OBS recording's sound that holds a clip: [path], the session time its start stands for, and how much. */
    data class ObsSound(val path: String, val startsAt: Long, val fromMs: Long, val toMs: Long)

    /** Where clip [c] of [r] can be cut from a copy of the OBS sound on this phone ([path] by recording file). */
    fun obsSound(r: Recording, c: Clip, path: (String) -> String?): ObsSound? {
        fun inside(s: ObsSpan) = minOf(c.endMs, s.toMs) - maxOf(c.startMs, s.fromMs)
        for (s in r.obsSpans().filter { inside(it) > 0 }.sortedByDescending(::inside)) {
            val at = path(s.file) ?: continue
            return ObsSound(at, s.fromMs - s.fileStartMs - Math.round(s.alignMs ?: 0.0),
                maxOf(c.startMs - dev.sharptalons.obsdirector.audio.ClipAudio.SPARE_MS, s.fromMs),
                minOf(c.endMs + dev.sharptalons.obsdirector.audio.ClipAudio.SPARE_MS, s.toMs))
        }
        return null
    }

    // ------------------------------------------------------------- in the app

    /** For Settings: when it was last written (0: not yet), and why it isn't, if it isn't. */
    data class Status(val savedAt: Long = 0, val problem: String? = null)

    private val statusState = MutableStateFlow(Status())
    val status: StateFlow<Status> get() = statusState

    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private var app: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private val urgent = Channel<Unit>(Channel.CONFLATED)
    private var writtenAt = 0L

    private fun shelves(context: Context) = SavedFiles.shelves(context, SavedFiles.BACKUP)

    /** At start, after the stores: from now on it is written after changes. */
    fun init(context: Context) {
        val c = context.applicationContext
        app = c
        scope.launch {
            runCatching { found(shelves(c)).firstOrNull() }.getOrNull()?.let { statusState.value = Status(it.contents.meta.savedAt) }
            combine(ClipStore.recordings, ClipStore.rescue, StudioProjects.changes) { _, _, _ -> }.collect { changed.trySend(Unit) }
        }
        scope.launch {
            for (x in changed) {
                // a moment for changes that come together; then no oftener than every two minutes, unless the app is left
                urgent.tryReceive()
                val wait = (writtenAt + EVERY_MS - System.currentTimeMillis()).coerceIn(3_000, EVERY_MS)
                withTimeoutOrNull(wait) { urgent.receive() }
                runCatching { write(c) }.onFailure { AppLog.w("restorefile", "Couldn't write it: ${it.message}") }
            }
        }
    }

    /** The app is going to the background: what waits is written now. */
    fun now() { urgent.trySend(Unit) }

    private fun write(c: Context) {
        if (!ClipStore.loadedOk) return
        val projects = StudioProjects.all().sortedBy { it.key }
        val media = LinkedHashMap<String, ByteArray>()
        var room = PHOTOS_BYTES
        projects.flatMap { p -> p.shots.map { it.path } + p.photos.map { it.path } }.distinct().map(::File)
            .filter { it.isFile && it.length() <= PHOTO_BYTES }.forEach { if (it.length() <= room) { media[it.name] = it.readBytes(); room -= it.length() } }
        val got = keep(shelves(c), Contents(ClipStore.recordings.value, ClipStore.deleted, projects, media))
        writtenAt = System.currentTimeMillis()
        statusState.value = when (got) {
            is Outcome.Saved -> Status(got.at)
            is Outcome.Same -> Status(got.at)
            is Outcome.Blocked -> Status(got.at, "Not updated: it holds ${if (got.clips == 1) "1 clip that isn't" else "${got.clips} clips that aren't"} " +
                "in the app. Restore my clips brings ${if (got.clips == 1) "it" else "them"} back.")
            Outcome.Failed -> Status(statusState.value.savedAt, "Couldn't save it to ${SavedFiles.where(c, SavedFiles.BACKUP)}.")
            Outcome.Nothing -> Status()
        }
    }

    /** The restore files there are, the newest first. */
    suspend fun look(context: Context): List<Found> = withContext(Dispatchers.IO) { runCatching { found(shelves(context)) }.getOrDefault(emptyList()) }

    /** For a rescue: what the newest one holds. Reads the phone: not on the main thread. */
    fun newest(): Contents? = app?.let { c -> runCatching { found(shelves(c)).firstOrNull()?.contents }.getOrNull() }

    /** Adds what [from] has that this phone lacks, and says what came. What was deleted comes only with [bringBack]. */
    suspend fun restore(context: Context, from: Contents, bringBack: Boolean): String = withContext(Dispatchers.IO) {
        runCatching {
            val before = ClipStore.recordings.value.flatMapTo(HashSet()) { r -> r.clips.map { it.id } }
            val got = ClipStore.restore(from.recordings, from.deleted, bringBack)
            restoreStudio(from, bringBack)
            ClipKeeper.catchUp()
            RepairManager.kick()
            val silent = ClipStore.recordings.value.sumOf { r ->
                r.clips.count { it.id !in before && Director.savedClipAudio(r, it, it.startMs, it.endMs).isEmpty() }
            }
            urgent.trySend(Unit)
            changed.trySend(Unit)
            restoredWords(got, silent)
        }.getOrElse { AppLog.e("restorefile", "Couldn't restore.", it); "That file couldn't be restored." }
    }

    /** The Clip Studio projects and photos that aren't here, never over one that is. */
    fun restoreStudio(from: Contents, bringBack: Boolean) {
        val folder = StudioProjects.mediaFolder() ?: return
        from.media.forEach { (name, bytes) -> File(folder, name).let { if (!it.exists()) SafeWrite.write(it) { out -> out.write(bytes) } } }
        from.projects.filter { !StudioProjects.exists(it.key) && (bringBack || it.key.split('|').getOrNull(1) !in ClipStore.deleted.clips) }
            .forEach(StudioProjects::save)
    }

    /** "19:24", or with its day when that isn't today. */
    fun timeWords(at: Long, now: Long = System.currentTimeMillis()): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US)
        return SimpleDateFormat(if (day.format(Date(at)) == day.format(Date(now))) "HH:mm" else "d MMM HH:mm", Locale.getDefault()).format(Date(at))
    }
}
