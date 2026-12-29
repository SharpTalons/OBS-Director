package dev.sharptalons.obsdirector.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One folder the restore files are kept in. Reads and writes the phone: never on the main thread. */
interface Shelf {
    /** which folder this is, to remember what was read from it */
    val id: String
    fun names(): List<String>
    /** size and date of [name], which change when it does; null when it isn't there or can't be told */
    fun stamp(name: String): String?
    fun read(name: String): ByteArray?
    /** Puts [bytes] under [name]: written whole beside it first, so there is always a whole file. */
    fun write(name: String, bytes: ByteArray): Boolean
    fun delete(name: String)
}

internal class FileShelf(private val dir: File) : Shelf {
    override val id: String = dir.path
    override fun names(): List<String> = dir.list()?.toList().orEmpty()
    override fun stamp(name: String): String? = File(dir, name).takeIf { it.isFile }?.let { "${it.length()}:${it.lastModified()}" }
    override fun read(name: String): ByteArray? = runCatching { File(dir, name).takeIf { it.isFile && it.length() <= RestoreFile.MOST_BYTES }?.readBytes() }.getOrNull()
    override fun write(name: String, bytes: ByteArray) = SafeWrite.write(File(dir, name)) { it.write(bytes) }
    override fun delete(name: String) { File(dir, name).delete() }
}

/** [max] bytes at most: a part larger than that isn't one of this app's. */
internal fun InputStream.readAtMost(max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val some = ByteArray(1 shl 16)
    while (true) {
        val n = read(some)
        if (n < 0) return out.toByteArray()
        require(out.size() + n <= max) { "a part of the file is too large" }
        out.write(some, 0, n)
    }
}

/**
 * The restore file: every recording and clip with its times, notes, tags, stars and cuts, the OBS stretches, what was
 * deleted and the Clip Studio projects, without any sound, kept by itself in OBS Director › Backup so it outlives the
 * app's data. It is a backup zip ([Backup]) with a few more parts.
 *
 * A file holding clips the app lacks (and the person didn't delete) is never written over: the list as it is then goes to
 * a second file of its own, until those clips are back. Nothing is touched while the list isn't trusted
 * ([ClipStore.loadedOk]). Beside each: the version before, and one a day for [DAYS] days.
 */
object RestoreFile {
    private const val NAME = "OBS Director restore file"
    const val MAIN = "$NAME.zip"
    const val PREVIOUS = "$NAME (previous).zip"
    const val UNREADABLE = "$NAME (unreadable).zip"
    private const val DAYS = 7
    private val DATED = Regex("$NAME \\d{4}-\\d{2}-\\d{2}\\.zip")
    /** a second file: what there is while the main one is left as it is */
    private val SECOND = Regex("$NAME \\(new list( \\d+)?\\)\\.zip")
    private val ASIDE = Regex("$NAME \\(new list( \\d+)?(, previous)?\\)\\.zip")
    /** what a write that died, or a move onto a file already there, leaves of this app's own names */
    private val LEFTOVER = Regex("$NAME( \\(previous\\)| \\d{4}-\\d{2}-\\d{2}| \\(new list( \\d+)?(, previous)?\\))?( \\((writing|[1-9])\\)\\.zip|\\.zip\\.tmp)")

    private fun second(n: Int) = if (n == 1) "$NAME (new list).zip" else "$NAME (new list $n).zip"
    private fun before(target: String) = if (target == MAIN) PREVIOUS else target.removeSuffix(").zip") + ", previous).zip"

    private const val EVERY_MS = 2 * 60_000L
    /** while a session is being recorded */
    private const val LIVE_MS = 10 * 60_000L
    private const val PHOTOS_BYTES = 15_000_000L
    private const val PHOTO_BYTES = 300_000
    private const val PHOTO_SIDE = 1600

    private const val META = "meta.json"
    private const val LIST = "backup.json"
    private const val DELETED = "deleted.json"
    private const val STUDIO = "studio.json"
    private const val MEDIA = "studiomedia/"
    /** the clips' captions; only there when there are some, and older versions pass over it */
    private const val CAPTIONS = "captions.json"
    /** the most read of each part, and of a whole file */
    private const val MOST_META = 64 * 1024
    internal const val MOST_PART = 32 * 1024 * 1024
    private const val MOST_PHOTO = 2 * 1024 * 1024
    internal const val MOST_BYTES = 64L * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    @Serializable
    data class Meta(val savedAt: Long = 0, val recordings: Int = 0, val clips: Int = 0)

    /** A photo's small copy: how big it is, and its bytes when they are needed. */
    class Photo(val size: Int, val read: () -> ByteArray)

    /** What one holds. */
    class Contents(val recordings: List<Recording>, val deleted: Deleted = Deleted(), val projects: List<StudioProject> = emptyList(),
                   val media: Map<String, Photo> = emptyMap(), val meta: Meta = Meta(),
                   val captions: List<Captions> = emptyList())

    /** An entry as it is remembered: its name and, for each clip, the ids it goes by. */
    @Serializable
    data class Entry(val file: String, val clips: List<List<String>> = emptyList())

    /** What is remembered of a file, so it is read only when it has changed. */
    @Serializable
    data class Info(val meta: Meta, val entries: List<Entry>, val deleted: Deleted, val hash: String)

    data class Restored(val recordings: Int, val clips: Int)

    /** A file that was found. */
    class Found(val name: String, private val shelf: Shelf, val info: Info) {
        val meta get() = info.meta
        /** The whole of it, read now; null when it no longer reads. */
        fun contents(): Contents? = runCatching { shelf.read(name)?.let { unpack(it.inputStream()) } }.getOrNull()
    }

    /** The file worth offering: what it holds, and what was deleted as the current files know it. */
    class Offer(val found: Found, val recordings: Int, val clips: Int, val gone: Deleted)

    sealed interface Outcome {
        /** [held]: a file with clips the app lacks was left as it is */
        data class Saved(val at: Long, val held: Boolean = false) : Outcome
        /** as it is already */
        data class Same(val at: Long, val held: Boolean = false) : Outcome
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
            if (c.captions.isNotEmpty()) put(CAPTIONS, json.encodeToString(c.captions))
            c.media.forEach { (name, photo) -> put(MEDIA + name, photo.read()) }
        }
        return out.toByteArray()
    }

    /** What the restore file in [input] holds; null when it isn't one, or isn't whole. */
    fun unpack(input: InputStream): Contents? = runCatching {
        var meta: Meta? = null
        var recs: List<Recording>? = null
        var deleted = Deleted()
        var projects = emptyList<StudioProject>()
        val media = LinkedHashMap<String, Photo>()
        var captions = emptyList<Captions>()
        var all = 0L
        ZipInputStream(input).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                fun bytes(max: Int) = zip.readAtMost(max).also { all += it.size; require(all <= MOST_BYTES) { "too large" } }
                fun text(max: Int = MOST_PART) = String(bytes(max), Charsets.UTF_8)
                when {
                    e.name == META -> meta = json.decodeFromString<Meta>(text(MOST_META))
                    e.name == LIST -> recs = json.decodeFromString<List<Recording>>(text())
                    e.name == DELETED -> deleted = json.decodeFromString<Deleted>(text())
                    e.name == STUDIO -> projects = json.decodeFromString<List<StudioProject>>(text())
                    e.name == CAPTIONS -> captions = runCatching { json.decodeFromString<List<Captions>>(text()) }.getOrDefault(emptyList())
                    e.name.startsWith(MEDIA) -> bytes(MOST_PHOTO).let { b -> media[File(e!!.name).name] = Photo(b.size) { b } }
                }
                e = zip.nextEntry
            }
        }
        Contents(recs ?: return null, deleted, projects, media, meta ?: return null, captions)
    }.getOrNull()

    // ------------------------------------------------------------- what is remembered of the files

    @Serializable
    private data class Seen(val stamp: String, val info: Info? = null)

    private val seen = ConcurrentHashMap<String, Seen>()
    private var seenFile: File? = null
    @Volatile private var seenChanged = false

    private fun names(c: Clip) = listOfNotNull(c.id, c.was.ifEmpty { null })

    private fun hash(recs: List<Recording>, deleted: Deleted, projects: List<StudioProject>, media: Map<String, Photo>,
                     captions: List<Captions> = emptyList()): String {
        val d = MessageDigest.getInstance("SHA-1")
        for (part in listOf(json.encodeToString(recs), json.encodeToString(deleted), json.encodeToString(projects), media.map { "${it.key}:${it.value.size}" }.toString()))
            d.update(part.toByteArray(Charsets.UTF_8))
        // (only when there are some, so a file written before captions still counts as the same)
        if (captions.isNotEmpty()) d.update(json.encodeToString(captions).toByteArray(Charsets.UTF_8))
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    private fun infoOf(c: Contents) = Info(c.meta, c.recordings.map { r -> Entry(r.file, r.clips.map(::names)) }, c.deleted,
        hash(c.recordings, c.deleted, c.projects, c.media, c.captions))

    private fun infoAt(shelf: Shelf, name: String): Info? {
        val key = shelf.id + "/" + name
        val stamp = shelf.stamp(name)
        if (stamp != null) seen[key]?.let { if (it.stamp == stamp) return it.info }
        val info = runCatching { shelf.read(name)?.let { unpack(it.inputStream()) }?.let(::infoOf) }.getOrNull()
        if (stamp != null) { seen[key] = Seen(stamp, info); seenChanged = true }
        return info
    }

    /** Writes [bytes], which hold [info], under [name]; what they hold is remembered without reading them again. */
    private fun put(shelf: Shelf, name: String, bytes: ByteArray, info: Info): Boolean {
        val key = shelf.id + "/" + name
        seen.remove(key)
        if (!shelf.write(name, bytes)) return false
        shelf.stamp(name)?.let { seen[key] = Seen(it, info) }
        seenChanged = true
        return true
    }

    private fun remember() {
        val to = seenFile ?: return
        if (!seenChanged) return
        seenChanged = false
        SafeWrite.text(to, json.encodeToString(seen.toMap()))
    }

    // ------------------------------------------------------------- what is missing

    private class Lost(val clips: Int, val entries: Int, val aliveClips: Int, val aliveEntries: Int)

    /** What [info] holds that isn't in [now] and wasn't deleted. A clip is the same by either id, in whatever entry. */
    private fun lost(info: Info, now: List<Recording>, gone: Deleted): Lost {
        val ids = now.flatMapTo(HashSet()) { r -> r.clips.flatMap(::names) }
        val files = now.mapTo(HashSet()) { it.file }
        val alive = info.entries.filter { it.file !in gone.entries }
        val clips = alive.flatMap { it.clips }.filter { c -> c.none { it in gone.clips } }
        // an entry whose clips are all elsewhere now isn't missed
        val entries = alive.count { e -> e.file !in files && !(e.clips.isNotEmpty() && e.clips.all { c -> c.any { it in ids } }) }
        return Lost(clips.count { c -> c.none { it in ids } }, entries, clips.size, alive.size)
    }

    /** Whether [info] holds something that writing [now] over it would lose. */
    private fun holds(info: Info, now: List<Recording>, gone: Deleted): Boolean {
        val l = lost(info, now, gone)
        return l.clips > 0 || l.aliveClips == 0 && l.aliveEntries > 0 && l.entries == l.aliveEntries
    }

    /** How many clips [from] holds that the person has deleted and this phone doesn't have. */
    fun deletedIn(from: Contents, phone: List<Recording>, gone: Deleted): Int {
        val here = phone.flatMapTo(HashSet()) { r -> r.clips.flatMap(::names) }
        val clips = gone.clips + from.deleted.clips
        val entries = gone.entries + from.deleted.entries
        return from.recordings.sumOf { r -> r.clips.count { c -> names(c).none { it in here } && (r.file in entries || names(c).any { it in clips }) } }
    }

    // ------------------------------------------------------------- keeping it

    private fun ours(name: String) = name.startsWith(NAME) && name.endsWith(".zip")

    private fun all(shelves: List<Shelf>): List<Found> = shelves.flatMap { shelf ->
        runCatching { shelf.names().filter(::ours).mapNotNull { n -> infoAt(shelf, n)?.let { Found(n, shelf, it) } } }.getOrDefault(emptyList())
    }.sortedWith(compareByDescending<Found> { it.meta.savedAt }.thenBy { DATED.matches(it.name) })   // a day's copy has no photos: the other first

    /** Every restore file on [shelves] that reads whole, the newest first; the same one kept twice is listed once. */
    fun found(shelves: List<Shelf>): List<Found> = all(shelves).distinctBy { it.meta }.also { remember() }

    /** The files that are being written: the main one and the second ones. Else the newest there is. */
    private fun current(found: List<Found>) = found.filter { it.name == MAIN || SECOND.matches(it.name) }.ifEmpty { found.take(1) }

    /** What the current files say was deleted. */
    fun gone(found: List<Found>): Deleted = current(found).fold(Deleted()) { d, f ->
        Deleted(d.clips + f.info.deleted.clips, d.entries + f.info.deleted.entries)
    }

    /** For a rescue: what the current files hold, the newest first. */
    fun forRescue(found: List<Found>): List<Contents> = current(found).mapNotNull { it.contents() }

    /** The one of [found] with the most that this phone lacks and the person didn't delete; null when none has anything. */
    fun offer(found: List<Found>, phone: List<Recording>, gone: Deleted): Offer? {
        val theirs = gone(found)
        val deleted = Deleted(gone.clips + theirs.clips, gone.entries + theirs.entries)
        var best: Offer? = null
        var most = 0L
        for (f in found) {
            val l = lost(f.info, phone, deleted)
            val much = l.clips * 100_000L + l.entries
            if (much > most) { most = much; best = Offer(f, f.meta.recordings, f.meta.clips, theirs) }
        }
        return best
    }

    /**
     * Writes [c] to the first of [shelves] that takes it: to the main file, or to a second one while the main one holds
     * clips [c] lacks.
     */
    fun keep(shelves: List<Shelf>, c: Contents, now: Long = System.currentTimeMillis()): Outcome {
        val there = all(shelves)
        val recs = c.recordings.mapNotNull(::slim)
        fun holds(f: Found) = holds(f.info, recs, c.deleted)
        val main = there.firstOrNull { it.name == MAIN } ?: there.firstOrNull { !ASIDE.matches(it.name) }
        val held = main != null && holds(main)
        fun target(held: Boolean) = if (!held) MAIN else generateSequence(1) { it + 1 }.map(::second).first { n -> there.none { it.name == n && holds(it) } }
        if (recs.isEmpty() && c.projects.isEmpty()) {
            if (there.isEmpty()) return Outcome.Nothing
            // nothing made since: no second file for that
            if (held && there.none { it.name == target(true) }) return Outcome.Same(main!!.meta.savedAt, true)
        }
        for (shelf in shelves) {
            // another folder's main file may be an older one that holds clips too
            val held = held || infoAt(shelf, MAIN)?.let { holds(it, recs, c.deleted) } == true
            val done = runCatching { keepOn(shelf, target(held), c, recs, now, held) }.onFailure { AppLog.w("restorefile", "Couldn't write it: ${it.message}") }.getOrNull()
            if (done != null) {
                runCatching { tidy(shelf, recs, c.deleted, held) }.onFailure { AppLog.w("restorefile", "Couldn't tidy: ${it.message}") }
                remember()
                return done
            }
        }
        return Outcome.Failed
    }

    private fun keepOn(shelf: Shelf, target: String, c: Contents, recs: List<Recording>, now: Long, held: Boolean): Outcome? {
        val clips = recs.sumOf { it.clips.size }
        val info = Info(Meta(now, recs.size, clips), recs.map { r -> Entry(r.file, r.clips.map(::names)) }, c.deleted,
            hash(recs, c.deleted, c.projects, c.media, c.captions))
        val was = infoAt(shelf, target)
        if (was?.hash == info.hash) return Outcome.Same(was.meta.savedAt, held)
        val next = pack(c, now)
        if (was == null && target in shelf.names()) {
            // there, but it can't be read: put aside once, as it is, before anything is written over it
            if (UNREADABLE !in shelf.names()) shelf.read(target)?.let { if (!shelf.write(UNREADABLE, it)) return null }
        }
        if (was != null) {
            val previous = infoAt(shelf, before(target))
            // the version before stays while it holds what would be lost, and after Delete all until there are clips again
            val stays = previous != null && (holds(previous, recs, c.deleted) || was.meta.clips == 0 && previous.meta.clips > 0)
            if (!stays) shelf.read(target)?.let { if (!put(shelf, before(target), it, was)) return null }
        }
        if (!put(shelf, target, next, info)) return null
        // the day's copy holds the fullest the day had
        if (clips > 0) {
            val today = "$NAME ${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))}.zip"
            val day = infoAt(shelf, today)
            if (day == null || clips >= day.meta.clips && !holds(day, recs, c.deleted)) {
                // without the photos, so a week of them stays small
                put(shelf, today, if (c.media.isEmpty()) next else pack(Contents(recs, c.deleted, c.projects, captions = c.captions), now), info)
            }
        }
        // only copies under the names this app gives them, and never one with clips the app lacks
        shelf.names().filter(DATED::matches).filter { n -> infoAt(shelf, n)?.let { !holds(it, recs, c.deleted) } == true }
            .sorted().dropLast(DAYS).forEach(shelf::delete)
        return Outcome.Saved(now, held)
    }

    /** Leftovers go, and once the main file is current again the second ones: only what holds nothing the app lacks. */
    private fun tidy(shelf: Shelf, recs: List<Recording>, gone: Deleted, held: Boolean) {
        fun nothingLacked(i: Info) = lost(i, recs, gone).let { it.clips == 0 && it.entries == 0 }
        for (name in shelf.names()) {
            val leftover = LEFTOVER.matches(name)
            if (!leftover && !(!held && ASIDE.matches(name))) continue
            val info = infoAt(shelf, name)
            val temporary = name.endsWith(".tmp") || name.endsWith("(writing).zip")
            if (info != null && nothingLacked(info) || info == null && temporary) shelf.delete(name)
        }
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

    /** The OBS recordings that hold any of clip [c]: the one choice for what is asked of the PC and what is cut. */
    fun obsFiles(r: Recording, c: Clip): List<String> =
        r.obsSpans().filter { minOf(c.endMs, it.toMs) > maxOf(c.startMs, it.fromMs) }.sortedBy { it.fromMs }.map { it.file }.distinct()

    /** A part of an OBS recording's sound that holds some of a clip: [path], the session time its start stands for, and how much. */
    data class ObsPart(val path: String, val startsAt: Long, val fromMs: Long, val toMs: Long)

    /** Where clip [c] of [r] can be cut from copies of the OBS sound on this phone ([path] by recording file), in time order. */
    fun obsSound(r: Recording, c: Clip, path: (String) -> String?): List<ObsPart> =
        r.obsSpans().filter { minOf(c.endMs, it.toMs) > maxOf(c.startMs, it.fromMs) }.sortedBy { it.fromMs }.mapNotNull { s ->
            val at = path(s.file) ?: return@mapNotNull null
            ObsPart(at, s.fromMs - s.obsStartMs,
                maxOf(c.startMs - dev.sharptalons.obsdirector.audio.ClipAudio.SPARE_MS, s.fromMs),
                minOf(c.endMs + dev.sharptalons.obsdirector.audio.ClipAudio.SPARE_MS, s.toMs))
        }

    /** Where getting a clip's sound from the PC stands. */
    enum class Sound { NOT_RECORDED, ASK, COMING, ADD, GONE, FAILED }

    /** From the sync [state] of each of its [files]; [there]: a synced copy is on the phone; [cutFailed]: taking it didn't work. */
    fun sound(files: List<String>, state: (String) -> String, there: (String) -> Boolean, cutFailed: Boolean): Sound {
        if (files.isEmpty()) return Sound.NOT_RECORDED
        val states = files.map(state)
        return when {
            cutFailed || Sync.FAILED in states -> Sound.FAILED
            states.all { it == Sync.GONE } -> Sound.GONE
            Sync.NONE in states -> Sound.ASK
            states.any { it != Sync.SYNCED && it != Sync.GONE } -> Sound.COMING
            files.any { state(it) == Sync.SYNCED && !there(it) } -> Sound.FAILED
            else -> Sound.ADD
        }
    }

    // ------------------------------------------------------------- photos

    /** The small copies of the projects' photos that fit in [room], the newest projects' first. */
    fun smallPhotos(projects: List<StudioProject>, room: Long = PHOTOS_BYTES, small: (String) -> Photo?): Map<String, Photo> {
        var left = room
        val out = LinkedHashMap<String, Photo>()
        for (p in projects.sortedByDescending { it.updatedAt }) {
            for (path in p.shots.map { it.path } + p.photos.map { it.path } + p.cover.removePrefix("file://")) {
                val name = File(path).name
                if (name.isEmpty() || name in out) continue
                val photo = small(path) ?: continue
                if (photo.size > left) continue
                left -= photo.size
                out[name] = photo
            }
        }
        return out
    }

    /** [path]'s picture, itself when it is small enough, else a smaller copy made once and kept in [cache]. */
    private fun smallPhoto(cache: File, path: String): Photo? = runCatching {
        val f = File(path)
        if (!f.isFile || f.extension.lowercase() !in listOf("jpg", "jpeg", "png", "webp")) return null
        if (f.length() <= PHOTO_BYTES) return Photo(f.length().toInt()) { f.readBytes() }
        val kept = File(cache, "${f.name}-${f.length()}-${f.lastModified()}")
        if (!kept.isFile) {
            val bytes = shrink(f) ?: return null
            cache.mkdirs()
            SafeWrite.write(kept) { it.write(bytes) }
        }
        kept.takeIf { it.isFile }?.let { k -> Photo(k.length().toInt()) { k.readBytes() } }
    }.onFailure { AppLog.w("restorefile", "Couldn't make a small copy of a photo: ${it.message}") }.getOrNull()

    /** A JPEG of about 300 KB, its long side 1600 at most; a see-through picture stays a PNG. */
    private fun shrink(f: File): ByteArray? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, size)
        var sample = 1
        while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= PHOTO_SIDE) sample *= 2
        val full = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val row = IntArray(full.width)
        val through = full.hasAlpha() && (0 until full.height).any { y ->
            full.getPixels(row, 0, full.width, 0, y, full.width, 1)
            row.any { it ushr 24 < 255 }
        }
        var last: ByteArray? = null
        for (side in intArrayOf(PHOTO_SIDE, 1280, 1024, 800, 640, 480)) {
            val long = maxOf(full.width, full.height)
            val b = if (long <= side) full else Bitmap.createScaledBitmap(full, maxOf(1, full.width * side / long), maxOf(1, full.height * side / long), true)
            for (quality in if (through) intArrayOf(100) else intArrayOf(85, 70)) {
                val out = ByteArrayOutputStream()
                b.compress(if (through) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, quality, out)
                last = out.toByteArray()
                if (last.size <= PHOTO_BYTES) return last
            }
        }
        return last?.takeIf { it.size <= MOST_PHOTO }
    }

    // ------------------------------------------------------------- in the app

    /** For Settings: when it was last written (0: not yet), and why it can't be, if it can't. [held]: a file has clips the app lacks. */
    data class Status(val savedAt: Long = 0, val problem: String? = null, val held: Boolean = false)

    private val statusState = MutableStateFlow(Status())
    val status: StateFlow<Status> get() = statusState

    // the application context, which lives as long as the app: not a leak
    @android.annotation.SuppressLint("StaticFieldLeak")
    private var app: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val changed = Channel<Unit>(Channel.CONFLATED)
    private val urgent = Channel<Unit>(Channel.CONFLATED)
    private var writtenAt = 0L
    /** a session has ended since the last write */
    @Volatile private var ended = false

    private fun shelves(context: Context) = SavedFiles.shelves(context, SavedFiles.BACKUP)

    /** How long a change waits: a moment for those that come together, and no oftener than every 2 minutes (10 while recording). */
    fun waitMs(writtenAt: Long, live: Boolean, now: Long): Long {
        val every = if (live) LIVE_MS else EVERY_MS
        return (writtenAt + every - now).coerceIn(3_000, every)
    }

    private fun live() = ClipStore.recordings.value.any { it.live }

    /** At start, after the stores: from now on it is written after changes. */
    fun init(context: Context) {
        val c = context.applicationContext
        app = c
        seenFile = File(c.filesDir, "restore-index.json")
        scope.launch {
            runCatching { seen.putAll(json.decodeFromString<Map<String, Seen>>(seenFile!!.readText())) }
            runCatching { found(shelves(c)).firstOrNull() }.getOrNull()?.let { statusState.value = Status(it.meta.savedAt) }
            var was = false
            combine(ClipStore.recordings, ClipStore.rescue, StudioProjects.changes, CaptionStore.all) { _, _, _, _ -> }.collect {
                val now = live()
                if (was && !now) { ended = true; urgent.trySend(Unit) }
                was = now
                changed.trySend(Unit)
            }
        }
        scope.launch {
            for (x in changed) {
                urgent.tryReceive()
                while (true) {
                    val wait = if (ended) 3_000 else waitMs(writtenAt, live(), System.currentTimeMillis())
                    // the app left cuts the wait short, but not while recording
                    if (withTimeoutOrNull(wait) { urgent.receive() } == null || !live()) break
                }
                ended = false
                runCatching { write(c) }.onFailure { AppLog.w("restorefile", "Couldn't write it: ${it.message}") }
            }
        }
    }

    /** The app is going to the background: what waits is written now. */
    fun now() { urgent.trySend(Unit) }

    private fun write(c: Context) {
        if (!ClipStore.loadedOk) return
        val projects = StudioProjects.all().sortedBy { it.key }
        val photos = smallPhotos(projects) { smallPhoto(File(c.cacheDir, "restore-photos"), it) }
        val got = keep(shelves(c), Contents(ClipStore.recordings.value, ClipStore.deleted, projects, photos,
            captions = CaptionStore.forBackup(ClipStore.recordings.value)))
        writtenAt = System.currentTimeMillis()
        statusState.value = when (got) {
            is Outcome.Saved -> Status(got.at, held = got.held)
            is Outcome.Same -> Status(got.at, held = got.held)
            Outcome.Failed -> statusState.value.copy(problem = "Couldn't save it to ${SavedFiles.where(c, SavedFiles.BACKUP)}.")
            Outcome.Nothing -> Status()
        }
    }

    /** The restore files there are, the newest first. */
    suspend fun look(context: Context): List<Found> = withContext(Dispatchers.IO) { runCatching { found(shelves(context)) }.getOrDefault(emptyList()) }

    /** For a rescue: what the current files hold. Reads the phone: not on the main thread. */
    fun newest(): List<Contents> = app?.let { c -> runCatching { forRescue(found(shelves(c))) }.getOrNull() }.orEmpty()

    /** Takes in what [from] has that this phone lacks, then puts right what an earlier version wrote wrongly. */
    fun apply(dir: File, from: Contents, bringBack: Boolean): Restored {
        val got = ClipStore.restore(from.recordings, from.deleted, bringBack)
        restoreStudio(from, bringBack)
        CaptionStore.takeIn(from.captions, ClipStore.recordings.value)
        RescueRun.putRight(dir)
        return got
    }

    /** [apply], and says what came. What was deleted comes only with [bringBack]. */
    suspend fun restore(context: Context, from: Contents, bringBack: Boolean): String = withContext(Dispatchers.IO) {
        runCatching {
            fun all() = ClipStore.recordings.value.flatMap { r -> r.clips.map { r to it } }
            val before = all().flatMapTo(HashSet()) { names(it.second) }
            val got = apply(context.filesDir, from, bringBack)
            ClipKeeper.catchUp()
            RepairManager.kick()
            val silent = all().count { (r, c) -> names(c).none { it in before } && Director.savedClipAudio(r, c, c.startMs, c.endMs).isEmpty() }
            urgent.trySend(Unit)
            changed.trySend(Unit)
            restoredWords(got, silent)
        }.getOrElse { AppLog.e("restorefile", "Couldn't restore.", it); "That file couldn't be restored." }
    }

    /** The Clip Studio projects and photos that aren't here, never over one that is. */
    fun restoreStudio(from: Contents, bringBack: Boolean) {
        val folder = StudioProjects.mediaFolder() ?: return
        from.media.forEach { (name, photo) -> File(folder, name).let { if (!it.exists()) SafeWrite.write(it) { out -> out.write(photo.read()) } } }
        from.projects.filter { !StudioProjects.exists(it.key) && (bringBack || it.key.split('|').getOrNull(1) !in ClipStore.deleted.clips) }
            .forEach(StudioProjects::save)
    }

    /** "19:24", or with its day when that isn't today. */
    fun timeWords(at: Long, now: Long = System.currentTimeMillis()): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US)
        return SimpleDateFormat(if (day.format(Date(at)) == day.format(Date(now))) "HH:mm" else "d MMM HH:mm", Locale.getDefault()).format(Date(at))
    }
}
