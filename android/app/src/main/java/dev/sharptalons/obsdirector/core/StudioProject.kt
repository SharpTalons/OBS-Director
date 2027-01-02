package dev.sharptalons.obsdirector.core

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/** One photo of a sound project: its file (the app's own copy), its share of the video's time, and where its crop sits when it fills the frame (-1..1). */
@Serializable
data class Shot(val path: String, val weight: Float = 1f, val fx: Float = 0f, val fy: Float = 0f)

/** A video added to a project: [path] the app's own copy, or the plain file of a clip's video; [clip] "recording file|clip id", "" from the gallery. */
@Serializable
data class AddedVideo(val id: String = "", val path: String = "", val name: String = "", val clip: String = "", val lengthMs: Long = 0,
    /** the OBS recording a clip's video is of, for its captions; "" from the gallery */
    val obsFile: String = "")

/** How one audio lane sounds. */
@Serializable
data class Track(val volume: Float = 1f, val mute: Boolean = false, val only: Boolean = false, val fadeInMs: Long = 0, val fadeOutMs: Long = 0)

/** A sound unlinked from its picture: [fromMs]..[toMs] of [path] (source [src]), heard from [atMs] of the project. [fileMs] as in [VideoPart]. */
@Serializable
data class SoundPart(val id: String = "", val src: String = "", val path: String = "", val fromMs: Long = 0, val toMs: Long = 0, val atMs: Long = 0, val fileMs: Long = -1,
    /** the moments of the file it was taken from: the picture is silent over these, however the freed sound is trimmed (-1: [fromMs]..[toMs]) */
    val ofFrom: Long = -1, val ofTo: Long = -1) {
    val lengthMs: Long get() = toMs - fromMs
    val silences: Pair<Long, Long> get() = if (ofFrom >= 0) ofFrom to ofTo else fromMs to toMs
}

/**
 * The captions of source [src] when they are unlinked ([free]) from its sound: they lie where the sound lay then ([held]),
 * moved by [moves] (a line's id, or "" for all of them, to ms of the project).
 */
@Serializable
data class CaptionLink(val src: String = "", val free: Boolean = false, val held: List<SoundPart> = emptyList(), val moves: Map<String, Long> = emptyMap(),
    /** "" the captions themselves, else a second language; [base]: how the first captions had been moved when it was unlinked */
    val lang: String = "", val base: Map<String, Long> = emptyMap())

/** The kinds of layer on Clip Studio's timeline. */
enum class StudioLayerKind { WORDS, PHOTOS, VIDEO, VIDEO_SOUND, MUSIC, CAPTIONS }

/** One layer of the timeline: [id] is its own, [kind] what it holds (saved by name). */
@Serializable
data class LayerOf(val id: Long = 0, val kind: StudioLayerKind = StudioLayerKind.WORDS)

/**
 * Everything Clip Studio keeps for one clip, so leaving never loses work: saved on the device by [StudioProjects]
 * and carried on from where it was left. A clip can have any number of them. [key] is "recording file|clip id|id"
 * ("OBS file|clip id|id" for a video); those from before the list of projects have no id. [kind] is "sound" (photos and words
 * over the clip's sound) or "video" (the clip's real video). [parts] is the video or sound as a row of parts
 * ([Cuts]); a sound project uses the path "" for the clip's own sound. [clipStart], [clipEnd] and [clipSkips] are the
 * clip as the project last knew it, to see when its sound changes ([Cuts.rebase]). [shape] null is the video's own
 * shape (a sound project then makes a tall 9:16 video). Every field has a default and unknown fields are ignored,
 * so an older or newer file still loads.
 */
@Serializable
data class StudioProject(
    val key: String = "",
    val kind: String = SOUND,
    val clipStart: Long = 0,
    val clipEnd: Long = 0,
    val clipSkips: List<Skip> = emptyList(),
    val parts: List<VideoPart> = emptyList(),
    val words: List<WordBlock> = emptyList(),
    /** the photos of a sound project, in order */
    val shots: List<Shot> = emptyList(),
    /** the photos over a video, in its time */
    val photos: List<PhotoBlock> = emptyList(),
    val music: StudioExport.Music? = null,
    val shape: StudioExport.Shape? = null,
    /** fill the frame (cropping) or show all of the picture */
    val fill: Boolean = true,
    /** the slow push in on each photo (sound projects) */
    val zoom: Boolean = true,
    val between: StudioExport.Between = StudioExport.Between.DISSOLVE,
    /** how loud the clip's own sound is, 0..1.5 */
    val soundVolume: Float = 1f,
    /** the thumbnail: the app's copy of a picture (a path); empty: the first picture */
    val cover: String = "",
    val layers: List<LayerOf> = emptyList(),
    /** the name the export will get; empty: it is suggested */
    val fileName: String = "",
    /** the small (WhatsApp) size */
    val small: Boolean = false,
    val playheadMs: Long = 0,
    /** the tab it was left on (by name; "" the first) and the timeline's zoom, px per ms (0: the usual one) */
    val tab: String = "",
    val timelineZoom: Float = 0f,
    /** there are changes not yet exported or saved */
    val dirty: Boolean = false,
    val updatedAt: Long = 0,
    /** its name in the list; "" one from before names, given one when first listed */
    val name: String = "",
    val createdAt: Long = 0,
    /** the clip it was opened from, "recording file|clip id" */
    val clip: String = "",
    /** the booth-list clip it is made of, and that clip's name; "" the clip itself */
    val source: String = "",
    val sourceName: String = "",
    /** words in the word box, not confirmed yet: it opens with them again */
    val draft: WordBlock? = null,
    /** Track subject: where the canvas cuts the picture, the crop follows a person */
    val track: Boolean = false,
    /** how the clip's captions show in it: only how, the words stay the clip's */
    val captions: CaptionStyle = CaptionStyle(),
    /** the people chosen by a tap instead of the one picked */
    val follows: List<FollowTap> = emptyList(),
    /** the session's new sound its times have been moved onto ([SessionSwap]), so they aren't moved twice */
    val movedTo: String = "",
    /** the videos added beside the project's own clip; a part's [VideoPart.src] is one's id */
    val added: List<AddedVideo> = emptyList(),
    /** the audio lanes' settings, by source ("" the project's own clip) or "music"; read and written through [Layers.trackOf] */
    val tracks: Map<String, Track> = emptyMap(),
    /** the lanes left out of the picture: layers' ids, "captions", "video" */
    val hidden: Set<String> = emptySet(),
    val freed: List<SoundPart> = emptyList(),
    val links: List<CaptionLink> = emptyList(),
    /** a video project that began as a clip's sound ([Layers.asVideo]): its own parts (path "") are that sound, shown black */
    val soundBased: Boolean = false,
    /** each second language's own look, by its code ([Layers.secondStyle] while it has none) */
    val second: Map<String, CaptionStyle> = emptyMap(),
) {
    /** there is something of the person's in it: it belongs in the list. One never changed isn't listed (nor deleted). */
    val holdsWork: Boolean get() = dirty || updatedAt > 0 || shots.isNotEmpty() || photos.isNotEmpty() || music != null ||
        (kind == VIDEO && words.isNotEmpty()) ||
        draft != null

    /** how long the video is */
    val lengthMs: Long get() = Cuts.total(parts)

    companion object {
        const val SOUND = "sound"
        const val VIDEO = "video"
    }
}

/** The booth-list clip a key names, when it is an old sound project of one ("file|booth-id"); else null. */
private fun boothOf(key: String): String? = key.split('|').getOrNull(1)?.takeIf { it.startsWith("booth-") }

/** The clip the project is made of when it isn't the clip itself: a booth-list clip's id; else "". */
internal val StudioProject.madeOfClip: String get() = source.ifBlank { boothOf(key).orEmpty() }

/**
 * Whether [key] is of a project of clip [clipId] in recording [recording]: the key names the clip, or (a project of a booth
 * clip saved before projects said which clip they were opened from) the recording.
 */
internal fun isOfClip(key: String, recording: String, clipId: String): Boolean {
    val bits = key.split('|')
    return bits.getOrNull(1) == clipId || (boothOf(key) != null && bits[0] == recording)
}

/** The projects of a clip that the list shows, the one worked on last first. */
internal fun projectsOf(all: Collection<StudioProject>, recording: String, clipId: String): List<StudioProject> =
    all.filter { it.holdsWork && isOfClip(it.key, recording, clipId) }.sortedWith(compareByDescending<StudioProject> { maxOf(it.updatedAt, it.createdAt) }.thenBy { it.key })

private val NUMBERED = Regex("Project (\\d{1,6})")

/** "Project N": one more than the highest number among [names]. */
internal fun nextProjectName(names: Collection<String>): String =
    "Project ${(names.mapNotNull { NUMBERED.matchEntire(it)?.groupValues?.get(1)?.toInt() }.maxOrNull() ?: 0) + 1}"

/** [projects] with a name for each that has none, the oldest first; the rest as they are, in the same order. */
internal fun named(projects: List<StudioProject>): List<StudioProject> {
    val names = projects.map { it.name }.toMutableList()
    val given = HashMap<String, String>()
    projects.filter { it.name.isBlank() }.sortedWith(compareBy<StudioProject> { maxOf(it.updatedAt, it.createdAt) }.thenBy { it.key })
        .forEach { p -> nextProjectName(names).let { names += it; given[p.key] = it } }
    return projects.map { p -> given[p.key]?.let { p.copy(name = it) } ?: p }
}

/** The video project [p] with the parts that use the file [from] using [to] instead; [p] itself when none does. */
internal fun repointed(p: StudioProject, from: String, to: String): StudioProject =
    if (p.parts.none { it.path == from } && p.freed.none { it.path == from } && p.added.none { it.path == from }) p else p.copy(parts = p.parts.map { if (it.path == from) it.copy(path = to) else it },
        added = p.added.map { if (it.path == from) it.copy(path = to) else it },
        freed = p.freed.map { if (it.path == from) it.copy(path = to) else it },
        links = p.links.map { l -> l.copy(held = l.held.map { if (it.path == from) it.copy(path = to) else it }) },
        follows = movedFollows(p.follows, from, to))

/** [follows] with the people chosen in the file [from] belonging to its copy [to]. */
internal fun movedFollows(follows: List<FollowTap>, from: String, to: String): List<FollowTap> = follows.map { if (it.path == from) it.copy(path = to) else it }

/**
 * Which projects stay at the app's start: every one of a clip that still exists, whatever recording or OBS file its key
 * names (they can change), and a shared booth clip's while its recording does.
 */
internal fun studioKeeps(recordings: List<Recording>): (String) -> Boolean {
    val clips = recordings.flatMap { r -> r.clips.map { it.id } }.toSet()
    val files = recordings.map { it.file }.toSet()
    return { key ->
        val bits = key.split('|')
        val id = bits.getOrElse(1) { "" }
        id in clips || (id.startsWith("booth-") && bits[0] in files)
    }
}

/** What is said, once, when a project can't be written. */
internal const val STUDIO_SAVE_FAILED = "Your work couldn't be saved. Free up some space, then change something to try again."

/**
 * Clip Studio's projects, one JSON file each in filesDir/studio, and the photos and songs they use (copied into
 * filesDir/studio/media: the person's own files may go). [save] is quick to call (the writing is done on another
 * thread, newest first, atomically: a file is never half written). A project that can't be read is left alone.
 */
object StudioProjects {
    internal val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + io)
    private var dir: File? = null
    private val latest = ConcurrentHashMap<String, StudioProject>()
    /** held by every save and delete, and as a written project stops waiting, so [change] and [all] see none of them half done */
    private val lock = Any()
    /** the projects whose last write failed: tried again with the next save */
    private val stuck = ConcurrentHashMap.newKeySet<String>()
    /** the last round of writing failed: it has been said */
    @Volatile private var failing = false
    internal var onSaveFailed: () -> Unit = { Director.toast(STUDIO_SAVE_FAILED) }
    private val touched = ConcurrentHashMap.newKeySet<String>()
    private val dirtyState = MutableStateFlow<Set<String>>(emptySet())

    /** The keys of projects with changes not yet exported or saved, for the clip page's "Carry on where you left off". */
    val dirtyKeys: StateFlow<Set<String>> get() = dirtyState

    /** Call once at start, where the other stores start. Works out [dirtyKeys] in the background. */
    fun init(context: Context) = initIn(File(context.filesDir, "studio"))

    /** [init] with the folder given (for tests). */
    internal fun initIn(folder: File) {
        folder.mkdirs()
        mediaDir(folder).mkdirs()
        dir = folder
        latest.clear(); stuck.clear(); failing = false; touched.clear(); dirtyState.value = emptySet()
        scope.launch {
            val found = readAll().filter { it.dirty && it.key !in touched }.map { it.key }
            dirtyState.update { it + found }
        }
    }

    private fun fileOf(folder: File, key: String) =
        File(folder, key.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80) + "-" + key.hashCode().toUInt().toString(16) + ".json")

    private fun mediaDir(folder: File) = File(folder, "media")

    /** The folder the projects' photos and songs are kept in. */
    fun mediaFolder(): File? = dir?.let { mediaDir(it).apply { mkdirs() } }

    private fun tmpOf(target: File) = File(target.parentFile, target.name + ".tmp")

    private fun decode(f: File): StudioProject? = runCatching { json.decodeFromString<StudioProject>(f.readText()) }.getOrNull()

    /** The project kept in [target]; where only its temporary file is there, and whole, that one. */
    private fun read(target: File): StudioProject? = if (target.exists()) decode(target) else decode(tmpOf(target))

    /** The files projects are kept in, also one only its temporary file is there of. */
    private fun files(folder: File): List<File> =
        folder.listFiles().orEmpty().filter { it.name.endsWith(".json") || it.name.endsWith(".json.tmp") }
            .map { File(folder, it.name.removeSuffix(".tmp")) }.distinct()

    private fun readAll(): List<StudioProject> = dir?.let { folder -> files(folder).mapNotNull(::read) }.orEmpty()

    /** The project of [key]; null when there is none (or it can't be read). Reads a small file: call off the main thread where you can. */
    fun load(key: String): StudioProject? {
        latest[key]?.let { return it }
        val folder = dir ?: return null
        return read(fileOf(folder, key))
    }

    private val changesState = MutableStateFlow(0)
    /** goes up with every save and delete, for a list that is showing them */
    val changes: StateFlow<Int> get() = changesState

    /**
     * Every project kept, as it will be once written. (Under the lock, so none stops waiting between the reading of the files
     * and of what waits: it would be missing from both.)
     */
    fun all(): List<StudioProject> = synchronized(lock) { (readAll().associateBy { it.key } + latest).values.toList() }

    /** Whether there is a project under [key] (also one not written yet). */
    fun exists(key: String): Boolean = latest.containsKey(key) || dir?.let { read(fileOf(it, key)) != null || fileOf(it, key).exists() } == true

    /**
     * Changes one thing of the project under [key], as it is now: never an older copy saved over a newer one. What it is
     * after, or null when there is none.
     */
    fun change(key: String, change: StudioProject.() -> StudioProject): StudioProject? = synchronized(lock) {
        val now = load(key) ?: return null
        val next = now.change()
        if (next != now) save(next)
        next
    }

    /** Keeps [project]: it is written on another thread, so this returns at once; the newest of several quick calls is the one that stays. */
    fun save(project: StudioProject): Unit = synchronized(lock) {
        if (dir == null) return
        touched += project.key
        latest[project.key] = project
        dirtyState.update { if (project.dirty) it + project.key else it - project.key }
        changesState.update { it + 1 }
        scope.launch { writeWaiting(project.key) }
    }

    /** Puts the whole file [from] in place of [to] in one step: there is never a moment with neither. */
    internal var replace: (from: File, to: File) -> Unit = { from, to ->
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun write(target: File, text: String): Boolean {
        val tmp = tmpOf(target)
        return runCatching {
            target.parentFile?.mkdirs()
            // a temporary file that is the only copy takes its place before it is written over
            if (!target.exists() && decode(tmp) != null) replace(tmp, target)
            java.io.FileOutputStream(tmp).use { it.write(text.toByteArray(Charsets.UTF_8)); it.fd.sync() }
            replace(tmp, target)
            SafeWrite.sync(target)
        }.onFailure {
            // never the only good copy
            if (target.exists()) tmp.delete()
            AppLog.w("studio", "A Clip Studio project couldn't be saved: ${it.message}")
        }.isSuccess
    }

    /**
     * Writes [key]'s project, and what failed before. Only those: each save keeps its place among the deletes. What fails
     * keeps waiting, so the next save (also the one on leaving) tries it again.
     */
    private fun writeWaiting(key: String) {
        val folder = dir ?: return
        for (k in stuck.toSet() + key) {
            val p = latest[k]
            // no longer waiting once written, unless a newer one came in meanwhile
            if (p == null || write(fileOf(folder, k), json.encodeToString(p))) { if (p != null) synchronized(lock) { latest.remove(k, p) }; stuck -= k } else stuck += k
        }
        if (stuck.isNotEmpty() && !failing) onSaveFailed()
        failing = stuck.isNotEmpty()
    }

    /** Waits until everything given to [save] so far is on disk (before the app lets go of it). */
    suspend fun flush() { withContext(io) { } }

    /**
     * The clip of the video [video] ("OBS file|clip id") has another id now ([to], the same with it): its projects, and
     * those of the clip's sound under the old id [oldId] ([clip]: "recording file|clip id" now), carry on under it.
     */
    fun rekey(video: String, to: String, clip: String, oldId: String) = synchronized(lock) {
        val id = to.substringAfterLast('|')
        for (p in all()) {
            val bits = p.key.split('|')
            if (bits.getOrNull(1) != oldId) continue
            val key = (listOf(bits[0], id) + bits.drop(2)).joinToString("|")
            if (exists(key)) continue
            save(p.copy(key = key, clip = if (p.clip.substringAfterLast('|') == oldId) clip else p.clip,
                added = p.added.map { if (it.clip.substringAfterLast('|') == oldId) it.copy(clip = clip) else it }))
            delete(p.key)
        }
    }

    /**
     * The video [from] ("OBS file|clip id") is replaced by one of another OBS file, [to]: its projects go with it, their moments
     * [shiftMs] on, as that file counts them.
     */
    fun move(from: String, to: String, shiftMs: Long) = synchronized(lock) {
        for (p in all()) {
            if (p.key != from && !p.key.startsWith("$from|")) continue
            var key = to + p.key.removePrefix(from)
            // never over work that is there
            if (load(key)?.holdsWork == true) key = "$to|${ClipStore.newId()}"
            // (only the project's own video is counted anew)
            fun on(s: SoundPart) = if (s.src.isEmpty() && s.fileMs >= 0) s.copy(fileMs = s.fileMs + shiftMs) else s
            save(p.copy(key = key, parts = p.parts.map { if (it.src.isEmpty() && it.fileMs >= 0) it.copy(fileMs = it.fileMs + shiftMs) else it },
                freed = p.freed.map(::on), links = p.links.map { l -> l.copy(held = l.held.map(::on)) }))
            delete(p.key)
        }
    }

    /** Deletes the project of [key]. Its photos and songs go with the next [prune], so an undo can still use them. */
    fun delete(key: String): Unit = synchronized(lock) {
        val folder = dir ?: return
        touched += key
        latest.remove(key)
        stuck -= key
        dirtyState.update { it - key }
        changesState.update { it + 1 }
        scope.launch { fileOf(folder, key).let { tmpOf(it).delete(); it.delete() } }
    }

    /** Every photo, song and cover a project uses, by path. */
    fun usedFiles(): Set<String> = synchronized(lock) { used(readAll() + latest.values) }

    private fun used(projects: Collection<StudioProject>): Set<String> {
        val used = HashSet<String>()
        for (p in projects) {
            p.shots.forEach { used += it.path }
            p.photos.forEach { used += it.path }
            p.parts.forEach { if (it.card && it.path.isNotEmpty()) used += it.path }
            // (one no part is of any more is let go: an undo can only need it while the studio is open)
            p.added.forEach { a -> if (p.parts.any { it.src == a.id } || p.freed.any { it.src == a.id }) used += a.path }
            p.music?.let { used += it.uri.removePrefix("file://") }
            used += p.cover.removePrefix("file://")
        }
        return used
    }

    /**
     * Deletes the projects of clips that no longer exist: every project whose key is not in [existingKeys] and that [keep]
     * doesn't ask to keep; then the photos and songs no project uses, if they are older than [olderThanMs]. Never call it
     * with keys from recordings that failed to load or are still loading.
     */
    fun prune(existingKeys: Set<String>, keep: (String) -> Boolean = { false }, olderThanMs: Long = 10 * 60_000L,
              loose: List<File> = emptyList(), alsoUsed: Set<String> = emptySet(),
              gone: (String) -> Boolean = { false }, protected: Set<String> = emptySet()) {
        val folder = dir ?: return
        scope.launch {
            val left = ArrayList<StudioProject>()
            // a project that can't be read may use any of the files: then none of them goes
            var unread = false
            val all = files(folder)
            val explained = ArrayList<Pair<File, String>>()
            val unexplained = ArrayList<Pair<File, String>>()
            all.forEach { f ->
                // (a temporary file alone and not whole is only what a write that died left)
                val p = read(f) ?: run { if (f.exists()) unread = true; return@forEach }
                if (p.key in existingKeys || keep(p.key) || latest.containsKey(p.key) || "studio/${f.name}" in protected) left += p
                else (if (gone(p.key)) explained else unexplained) += f to p.key
            }
            val drop = explained + if (Sweeps.allowed("studio", all.size, unexplained.size)) unexplained else emptyList()
            if (drop.size < explained.size + unexplained.size) return@launch
            drop.forEach { (f, key) -> tmpOf(f).delete(); f.delete(); dirtyState.update { it - key } }
            if (unread) return@launch
            val used = used(left + latest.values) + alsoUsed
            val old = System.currentTimeMillis() - olderThanMs
            val media = mediaDir(folder).listFiles().orEmpty().toList() + loose
            val unused = media.filter { it.path !in used && it.lastModified() < old }
            // projects of deleted clips have just taken their photos out of use: those are the person's own deletions
            if (explained.isNotEmpty() || Sweeps.allowed("studio/media", media.size, unused.size)) unused.forEach { it.delete() }
        }
    }

    /** Copies a photo the person chose into the app's own storage, upright and no bigger than 1920 px; its path, or null (said why). */
    suspend fun keepPhoto(context: Context, uri: Uri): String? {
        val media = mediaFolder() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bmp = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    val big = maxOf(info.size.width, info.size.height)
                    if (big > 1920) d.setTargetSize(info.size.width * 1920 / big, info.size.height * 1920 / big)
                    d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                }
                val f = File(media, "photo-${ClipStore.newId()}.jpg")
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                f.path
            }.getOrNull()
        }.also { if (it == null) Director.toast("Couldn't open that photo.") }
    }

    /** Copies any file the person chose (a song) into the app's own storage as "[prefix]-…", keeping its ending; null when it can't be read. */
    suspend fun keepFile(context: Context, uri: Uri, prefix: String): File? {
        val media = mediaFolder() ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: uri.lastPathSegment.orEmpty()
                val ext = name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(5).ifEmpty { "bin" }
                val f = File(media, "${prefix.filter { it.isLetterOrDigit() }.ifEmpty { "file" }}-${ClipStore.newId()}.$ext")
                context.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
                f
            }.getOrNull()
        }
    }
}

/**
 * The project being edited, with undo and redo. [project] is Compose state: change it only through [edit] (one undoable
 * step) or [begin], [drag] and [commit] (a gesture, many changes, one step), and [setPlayhead] and [setFileName] (never
 * a step: undoing leaves them as they are). Up to [MAX_STEPS] steps are kept. Every real change marks the project
 * dirty and stamps [StudioProject.updatedAt]; a change that changes nothing is not a step.
 */
class StudioEditor(first: StudioProject, private val clock: () -> Long = System::currentTimeMillis) {
    var project: StudioProject by mutableStateOf(first)
        private set
    var canUndo: Boolean by mutableStateOf(false)
        private set
    var canRedo: Boolean by mutableStateOf(false)
        private set

    private val undone = ArrayList<StudioProject>()
    private val redone = ArrayList<StudioProject>()
    private var gesture: StudioProject? by mutableStateOf(null)

    /** A gesture is open ([begin] without [commit] or [cancel] yet). Compose state: the preview waits for its end to rebuild. */
    val dragging: Boolean get() = gesture != null

    /** One undoable step: [change] of the project. Inside a gesture it is part of the gesture instead. */
    fun edit(change: StudioProject.() -> StudioProject) {
        if (gesture != null) { drag(change); return }
        val next = project.change()
        if (same(next, project)) { project = project.copy(playheadMs = next.playheadMs, fileName = next.fileName); return }
        push(undone, project)
        redone.clear()
        project = stamped(next)
        sync()
    }

    /** Starts a gesture (a finger down on a block, a slider): everything up to [commit] is one step. */
    fun begin() { if (gesture == null) gesture = project }

    /** Changes the project during a gesture (it starts one if none is open), with no step of its own. */
    fun drag(change: StudioProject.() -> StudioProject) {
        begin()
        val next = project.change()
        if (!same(next, project)) project = stamped(next) else project = next
    }

    /** Ends the gesture: one step, or none if nothing changed. */
    fun commit() {
        val start = gesture ?: return
        gesture = null
        if (!same(start, project)) { push(undone, start); redone.clear() }
        sync()
    }

    /** Ends the gesture and puts everything back as it was when it began. */
    fun cancel() {
        val start = gesture ?: return
        gesture = null
        project = start.copy(playheadMs = project.playheadMs, fileName = project.fileName, name = project.name, draft = project.draft)
        sync()
    }

    fun undo() {
        commit()
        val back = undone.removeLastOrNull() ?: return
        push(redone, project)
        project = stamped(back.copy(playheadMs = project.playheadMs, fileName = project.fileName, name = project.name, draft = project.draft))
        sync()
    }

    fun redo() {
        commit()
        val forward = redone.removeLastOrNull() ?: return
        push(undone, project)
        project = stamped(forward.copy(playheadMs = project.playheadMs, fileName = project.fileName, name = project.name, draft = project.draft))
        sync()
    }

    /** Where the playhead is: kept in the project, but not a step. */
    fun setPlayhead(ms: Long) { if (ms != project.playheadMs) project = project.copy(playheadMs = ms) }

    /** The export's file name: kept in the project, but not a step. */
    fun setFileName(name: String) { if (name != project.fileName) project = project.copy(fileName = name) }

    /** Its name: not a step, and undo keeps it. A new project the person named is theirs, so it is kept. */
    fun rename(name: String) {
        if (name == project.name) return
        project = project.copy(name = name, updatedAt = project.updatedAt.takeIf { it > 0 } ?: clock())
    }

    /** Tracking that found nothing to do goes off again: not a step of the person's. */
    fun trackOff() { if (project.track) project = project.copy(track = false) }

    /** The word box's unconfirmed words: kept with the project, but not a step and no change of it. */
    fun setDraft(draft: WordBlock?) { if (draft != project.draft) project = project.copy(draft = draft) }

    /** Put right by the app itself (a video that came anew from the PC): not a step, and nothing of the person's changed. */
    fun mend(change: StudioProject.() -> StudioProject) { if (gesture == null) project = project.change() }

    /** The tab and zoom it is left with: kept in the project, but not a step. */
    fun setView(tab: String, zoom: Float) {
        val z = zoom.takeIf { it > 0f } ?: project.timelineZoom
        if (tab != project.tab || z != project.timelineZoom) project = project.copy(tab = tab, timelineZoom = z)
    }

    /** After a save or an export: the project is no longer dirty (not a step). */
    fun markClean() { if (project.dirty) project = project.copy(dirty = false) }

    private fun stamped(p: StudioProject) = p.copy(dirty = true, updatedAt = clock())

    private fun push(stack: ArrayList<StudioProject>, p: StudioProject) {
        stack += p
        if (stack.size > MAX_STEPS) stack.removeAt(0)
    }

    private fun sync() { canUndo = undone.isNotEmpty(); canRedo = redone.isNotEmpty() }

    /** the same work: what the playhead, the file name and the stamps say is not part of it */
    private fun same(a: StudioProject, b: StudioProject) =
        a.copy(draft = null, playheadMs = 0, tab = "", timelineZoom = 0f, fileName = "", name = "", dirty = false, updatedAt = 0) ==
            b.copy(draft = null, playheadMs = 0, tab = "", timelineZoom = 0f, fileName = "", name = "", dirty = false, updatedAt = 0)

    companion object {
        const val MAX_STEPS = 100
    }
}
