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
import java.util.concurrent.ConcurrentHashMap

/** One photo of a sound project: its file (the app's own copy), its share of the video's time, and where its crop sits when it fills the frame (-1..1). */
@Serializable
data class Shot(val path: String, val weight: Float = 1f, val fx: Float = 0f, val fy: Float = 0f)

/** The kinds of layer on Clip Studio's timeline. */
enum class StudioLayerKind { WORDS, PHOTOS, VIDEO, VIDEO_SOUND, MUSIC }

/** One layer of the timeline: [id] is its own, [kind] what it holds (saved by name). */
@Serializable
data class LayerOf(val id: Long = 0, val kind: StudioLayerKind = StudioLayerKind.WORDS)

/**
 * Everything Clip Studio keeps for one clip, so leaving never loses work: saved on the device by [StudioProjects]
 * and carried on from where it was left. [key] is "recording file|clip id". [kind] is "sound" (photos and words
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
    /** there are changes not yet exported or saved */
    val dirty: Boolean = false,
    val updatedAt: Long = 0,
) {
    /** how long the video is */
    val lengthMs: Long get() = Cuts.total(parts)

    companion object {
        const val SOUND = "sound"
        const val VIDEO = "video"
    }
}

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
        latest.clear(); touched.clear(); dirtyState.value = emptySet()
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

    private fun readAll(): List<StudioProject> =
        dir?.listFiles { f -> f.name.endsWith(".json") }?.mapNotNull { f -> runCatching { json.decodeFromString<StudioProject>(f.readText()) }.getOrNull() }.orEmpty()

    /** The project of [key]; null when there is none (or it can't be read). Reads a small file: call off the main thread where you can. */
    fun load(key: String): StudioProject? {
        latest[key]?.let { return it }
        val folder = dir ?: return null
        return runCatching { json.decodeFromString<StudioProject>(fileOf(folder, key).readText()) }.getOrNull()
    }

    /** Keeps [project]: it is written on another thread, so this returns at once; the newest of several quick calls is the one that stays. */
    fun save(project: StudioProject) {
        if (dir == null) return
        touched += project.key
        latest[project.key] = project
        dirtyState.update { if (project.dirty) it + project.key else it - project.key }
        scope.launch { write(project.key) }
    }

    private fun write(key: String) {
        val folder = dir ?: return
        val p = latest[key] ?: return
        val target = fileOf(folder, key)
        val tmp = File(folder, target.name + ".tmp")
        runCatching {
            tmp.writeText(json.encodeToString(p))
            if (!tmp.renameTo(target)) { target.delete(); check(tmp.renameTo(target)) { "rename" } }
        }.onFailure { tmp.delete(); AppLog.w("studio", "A Clip Studio project couldn't be saved: ${it.message}") }
        // no longer waiting once written, unless a newer one came in meanwhile
        latest.remove(key, p)
    }

    /** Waits until everything given to [save] so far is on disk (before the app lets go of it). */
    suspend fun flush() { withContext(io) { } }

    /** Deletes the project of [key]. Its photos and songs go with the next [prune], so an undo can still use them. */
    fun delete(key: String) {
        val folder = dir ?: return
        touched += key
        latest.remove(key)
        dirtyState.update { it - key }
        scope.launch { fileOf(folder, key).delete() }
    }

    /**
     * Deletes the projects of clips that no longer exist: every project whose key is not in [existingKeys] and that [keep]
     * doesn't ask to keep; then the photos and songs no project uses, if they are older than [olderThanMs]. Never call it
     * with keys from recordings that failed to load or are still loading.
     */
    fun prune(existingKeys: Set<String>, keep: (String) -> Boolean = { false }, olderThanMs: Long = 10 * 60_000L) {
        val folder = dir ?: return
        scope.launch {
            val left = ArrayList<StudioProject>()
            folder.listFiles { f -> f.name.endsWith(".json") }?.forEach { f ->
                val p = runCatching { json.decodeFromString<StudioProject>(f.readText()) }.getOrNull() ?: return@forEach
                if (p.key in existingKeys || keep(p.key) || latest.containsKey(p.key)) left += p
                else { f.delete(); dirtyState.update { it - p.key } }
            }
            val used = HashSet<String>()
            for (p in left + latest.values) {
                p.shots.forEach { used += it.path }
                p.photos.forEach { used += it.path }
                p.music?.let { used += it.uri.removePrefix("file://") }
                used += p.cover.removePrefix("file://")
            }
            val old = System.currentTimeMillis() - olderThanMs
            mediaDir(folder).listFiles()?.forEach { f -> if (f.path !in used && f.lastModified() < old) f.delete() }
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
        project = start.copy(playheadMs = project.playheadMs, fileName = project.fileName)
        sync()
    }

    fun undo() {
        commit()
        val back = undone.removeLastOrNull() ?: return
        push(redone, project)
        project = stamped(back.copy(playheadMs = project.playheadMs, fileName = project.fileName))
        sync()
    }

    fun redo() {
        commit()
        val forward = redone.removeLastOrNull() ?: return
        push(undone, project)
        project = stamped(forward.copy(playheadMs = project.playheadMs, fileName = project.fileName))
        sync()
    }

    /** Where the playhead is: kept in the project, but not a step. */
    fun setPlayhead(ms: Long) { if (ms != project.playheadMs) project = project.copy(playheadMs = ms) }

    /** The export's file name: kept in the project, but not a step. */
    fun setFileName(name: String) { if (name != project.fileName) project = project.copy(fileName = name) }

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
        a.copy(playheadMs = 0, fileName = "", dirty = false, updatedAt = 0) == b.copy(playheadMs = 0, fileName = "", dirty = false, updatedAt = 0)

    companion object {
        const val MAX_STEPS = 100
    }
}
