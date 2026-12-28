@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.ui

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.audio.ClipAudio
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.BoothClip
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Cuts
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Shot
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.SyncManager
import dev.sharptalons.obsdirector.core.WordBlock
import dev.sharptalons.obsdirector.core.madeOfClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Which clip Clip Studio has open, as "recording file|clip id" (like [ClipEditing]), and which of its projects. */
object ClipStudioing {
    private val state = MutableStateFlow<String?>(null)
    val open: StateFlow<String?> get() = state
    private val editing = MutableStateFlow<StudioProject?>(null)
    /** the project in the editor, as it was opened; null: the clip's list of projects */
    val project: StateFlow<StudioProject?> get() = editing
    /** the key of the project opened last, whose row the list goes back to */
    var last: String? = null
        private set
    /** asked once: straight into the video, to bring it in line with the clip's changed sound */
    internal var fixing = false
    /** the category a project opens on (any of them); its own when not said */
    var startAt: StudioCat? = null
    /** draw it in place rather than in a window of its own (for previews) */
    internal var inPlace = false
    /** photos to start with, taken once when a new sound project opens */
    internal var startPhotos: List<Uri> = emptyList()
    fun open(r: Recording, c: Clip, start: StudioCat? = null) { startAt = start; last = null; fixing = false; editing.value = null; state.value = "${r.file}|${c.id}" }
    /** the tab asked for by whoever opened it, once: after that the project's own */
    fun takeStartAt(): StudioCat? = startAt.also { startAt = null }
    /** the video, straight to bringing it in line with the clip's changed sound */
    fun fix(r: Recording, c: Clip) { open(r, c); fixing = true }
    /** into the editor on [p] */
    fun edit(p: StudioProject) { last = p.key; editing.value = p }
    /** from the editor back to the list */
    fun back() { editing.value = null }
    fun close() { state.value = null; editing.value = null; fixing = false }
}

/** Clip Studio's categories, along the bottom; each shows its own tools and add key. */
enum class StudioCat(val label: String) { PICTURE("Picture and video"), WORDS("Words"), SOUND("Sound"), TRIM("Trim"), CANVAS("Canvas") }

@Composable
fun ClipStudioHost() {
    val id by ClipStudioing.open.collectAsState()
    val key = id ?: return
    // Edit audio, opened from the studio, is on top meanwhile; Save or Close there comes back here with the project as it was
    val editing by ClipEditing.open.collectAsState()
    if (editing != null) return
    val all by ClipStore.recordings.collectAsState()
    val bits = key.split('|')
    val r = all.firstOrNull { it.file == bits[0] }
    val c = r?.clips?.firstOrNull { it.id == bits.getOrNull(1) }
    if (r == null || c == null) { LaunchedEffect(key) { ClipStudioing.close() }; return }
    val videos by PhoneVideos.videos.collectAsState()
    val page by ClipStudioing.project.collectAsState()
    val p = page
    if (p == null) {
        val video = clipVideo(r, c, videos)
        // updating the video after its sound changed goes past the list, into the video project worked on last
        if (ClipStudioing.fixing && video != null) LaunchedEffect(key) {
            val last = withContext(Dispatchers.IO) { listedProjects(r, c, videos.values) }.firstOrNull { it.kind == StudioProject.VIDEO && videoOf(r, c, it.key, videos) != null }
            ClipStudioing.edit(last ?: newProject(r, c, video))
        } else {
            ClipStudioing.fixing = false
            androidx.compose.runtime.key(key) { StudioProjectsPage(r, c) { ClipStudioing.close() } }
        }
    } else if (p.kind == StudioProject.VIDEO) {
        val v = videoOf(r, c, p.key, videos)
        if (v == null) LaunchedEffect(p.key) { ClipStudioing.back() }
        else androidx.compose.runtime.key(p.key, v.savedAt) {
            VideoStudio(r, c, v, p, fixNow = remember { ClipStudioing.fixing.also { ClipStudioing.fixing = false } }, onClose = { ClipStudioing.back() })
        }
    } else androidx.compose.runtime.key(p.key, p.source) { ClipStudio(r, c, p) { ClipStudioing.back() } }
}

/** The studio's own state for [p] as it was left: its tab (one asked for wins), playhead and zoom. */
internal fun studioUi(p: StudioProject): StudioUi =
    StudioUi(ClipStudioing.takeStartAt() ?: StudioCat.entries.firstOrNull { it.name == p.tab } ?: StudioCat.PICTURE).also { it.t = p.playheadMs; it.pxPerMs = p.timelineZoom }

/** A clip of the booth list as a clip of recording [r] (its times in [r]'s own timeline), for its sound; null when [r] doesn't hold it. */
private fun sharedClip(r: Recording, file: String, b: BoothClip): Clip? {
    val a = r.fromObsFile(file, b.fromMs) ?: return null
    val z = (r.fromObsFile(file, b.toMs - 1) ?: return null) + 1
    val skips = b.skips.mapNotNull { k ->
        val x = r.fromObsFile(file, k.fromMs); val y = r.fromObsFile(file, k.toMs - 1)
        if (x != null && y != null) Skip(x, y + 1) else null
    }
    return Clip(id = "booth-${b.id}", startMs = a, endMs = z, note = b.title, skips = skips)
}

/** A new sound project of [clip]: its kept sound as parts, its note as words low down for its first 4 s, and the photos it was opened with. */
private fun freshSound(key: String, clip: Clip, shots: List<Shot> = emptyList()): StudioProject {
    val parts = Cuts.ofClip(clip)
    val note = clip.note.trim()
    val words = if (note.isBlank()) emptyList() else listOf(WordBlock(ClipStore.newId(), "text", note, look = "plain", fromMs = 0, toMs = minOf(4000L, Cuts.total(parts)), y = 0.86f))
    return StudioProject(key, StudioProject.SOUND, clip.startMs, clip.endMs, clip.cleanSkips(), parts, words, shots = shots, layers = defaultLayers())
}

/**
 * The sound project [p] as it was left, carried on: if the clip's sound changed since (Edit audio), its parts keep what the
 * clip still has of the moments they stand for, by their time in the recording, and the words stay with their moments. A new
 * one (nothing in it yet) starts as a new project has it.
 */
internal fun loadSound(p: StudioProject, clip: Clip): StudioProject {
    if (p.parts.isEmpty() && p.updatedAt == 0L) {
        val new = freshSound(p.key, clip)
        return p.copy(kind = StudioProject.SOUND, clipStart = new.clipStart, clipEnd = new.clipEnd, clipSkips = new.clipSkips, parts = new.parts,
            words = new.words, layers = new.layers)
    }
    val old = Clip(id = clip.id, startMs = p.clipStart, endMs = p.clipEnd, skips = p.clipSkips)
    val parts = if (p.parts.isEmpty()) Cuts.ofClip(clip) else Cuts.rebase(p.parts, old, clip)
    val words = if (parts === p.parts) p.words else Cuts.carryWords(p.words, p.parts, parts)
    return p.copy(clipStart = clip.startMs, clipEnd = clip.endMs, clipSkips = clip.cleanSkips(), parts = parts, words = words,
        layers = p.layers.ifEmpty { defaultLayers() }, playheadMs = p.playheadMs.coerceIn(0, Cuts.total(parts)))
}

/**
 * Clip Studio on a clip's sound: photos (from the phone or the OBS recording), words and music over it, cut on the timeline, made
 * into a video here and saved in OBS Director › Clip Studio. The clip can be swapped for one on the booth's shared list.
 */
@Composable
private fun ClipStudio(r: Recording, c: Clip, project: StudioProject, onClose: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(r.file) { dev.sharptalons.obsdirector.core.SessionSwap.hold(r.file); onDispose { dev.sharptalons.obsdirector.core.SessionSwap.release(r.file) } }
    // the booth's shared clips of this recording, to make the video of one of them instead
    val link by Director.link.collectAsState()
    val boothOn by Booth.available.collectAsState()
    val lists by Booth.lists.collectAsState()
    val files = remember(r) { r.obsFiles() }
    LaunchedEffect(boothOn, files) { if (boothOn) files.forEach { Booth.load(it) } }
    val shared = remember(lists, files, r) {
        files.flatMap { f -> (lists[f] ?: emptyList()).filter { it.state == "official" && it.id != c.id }.mapNotNull { b -> sharedClip(r, f, b)?.let { b to it } } }
            .sortedBy { it.second.startMs }
    }
    val kept = remember { StudioProjects.load(project.key) ?: project }
    val sourceId = project.madeOfClip.ifBlank { c.id }
    // a booth clip that isn't on the list here (offline, or gone) is as its project last knew it
    val asKept = remember {
        if (sourceId == c.id || kept.clipEnd <= kept.clipStart) null
        else Clip(id = sourceId, startMs = kept.clipStart, endMs = kept.clipEnd, note = kept.sourceName, skips = kept.clipSkips)
    }
    val src = if (sourceId == c.id) c else shared.firstOrNull { it.second.id == sourceId }?.second ?: asKept ?: c
    val clipName = if (src.id == c.id) c.label.ifBlank { clipTitle(r, c) } else shared.firstOrNull { it.second.id == src.id }?.first?.name ?: src.label.ifBlank { clipTitle(r, c) }
    val key = project.key
    val ed = remember { StudioEditor(loadSound(kept, src)) }
    val ui = remember { studioUi(ed.project) }
    // photos it was opened with, once, into the project
    LaunchedEffect(key) {
        val start = ClipStudioing.startPhotos; ClipStudioing.startPhotos = emptyList()
        if (start.isNotEmpty()) { val got = start.take(photoRoom(ed.project.shots.size)).mapNotNull { StudioProjects.keepPhoto(context, it) }; if (got.isNotEmpty()) ed.edit { copy(shots = withPhotos(shots, got)) } }
    }

    // the clip's sound, cut once from the recording with 10 s either side, so parts can be trimmed back out
    var sound by remember(key) { mutableStateOf<StudioSource?>(null) }
    var loading by remember(key) { mutableStateOf(true) }
    LaunchedEffect(key, src.startMs, src.endMs, src.repairedFile, src.ownFile) {
        loading = true
        val pieces = Director.clipAudio(r, src, src.startMs, src.endMs)
        val dir = File(context.cacheDir, "studio").apply { mkdirs() }
        val f = File(dir, "sound-" + "${r.file}|${src.id}|${src.startMs}|${src.endMs}|${pieces.joinToString { "${it.first.path}@${it.second}" }}".hashCode().toUInt().toString(16) + ".m4a")
        val ok = pieces.isNotEmpty() && ((f.exists() && f.length() > 0) || withContext(Dispatchers.IO) { ClipAudio.cut(pieces, src.startMs, src.endMs, f) })
        sound = if (!ok) null else {
            val from = maxOf((src.startMs - ClipAudio.SPARE_MS).coerceAtLeast(0), pieces.first().second)
            val len = withContext(Dispatchers.IO) { runCatching { MediaMetadataRetriever().run { try { setDataSource(f.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { release() } } }.getOrDefault(0L) }
            StudioSource(f, from, len.takeIf { it > 0 } ?: (src.endMs + ClipAudio.SPARE_MS - from))
        }
        loading = false
    }

    // photos from the phone, copied into the app; one to swap the chosen one
    var fetching by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val room = photoRoom(ed.project.shots.size)
        if (room == 0) { Director.toast("That's $MAX_PHOTOS photos already."); return@rememberLauncherForActivityResult }
        // goes on if the studio is left meanwhile, and lands in this project
        var over = 0
        StudioImports.bring(ed, { uris.take(room).mapNotNull { StudioProjects.keepPhoto(context, it) }.ifEmpty { null } }, { got ->
            // counted again as they go in: photos added meanwhile (a second pick) take their room first
            over = got.size - photoRoom(shots.size)
            copy(shots = withPhotos(shots, got))
        }) {
            ui.tab = StudioCat.PICTURE
            if (over > 0) Director.toast("$over didn't fit: $MAX_PHOTOS photos at most.")
        }
    }
    var swapping by remember { mutableStateOf<Int?>(null) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val i = swapping; swapping = null
        if (uri == null || i == null) return@rememberLauncherForActivityResult
        StudioImports.bring(ed, { StudioProjects.keepPhoto(context, uri) }, { path -> copy(shots = shots.mapIndexed { k, s -> if (k == i) s.copy(path = path, fx = 0f, fy = 0f) else s }) })
    }
    fun addPhotos() {
        if (photoRoom(ed.project.shots.size) == 0) { Director.toast("That's $MAX_PHOTOS photos already."); return }
        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    /** about eight pictures from the OBS recording, spread over the video */
    fun fromRecording() {
        if (link != LinkState.CONNECTED) { Director.toast("Connect to the PC to take pictures from the recording."); return }
        if (fetching) return
        val room = photoRoom(ed.project.shots.size)
        if (room <= 0) { Director.toast("That's $MAX_PHOTOS photos already."); return }
        val parts = ed.project.parts
        val total = Cuts.total(parts)
        val n = minOf(8, room)
        val wanted = (0 until n).mapNotNull { k -> val (i, at) = Cuts.at(parts, (total * (k + 0.5) / n).toLong()); if (parts.getOrNull(i)?.path == "") r.toObsFile(at) else null }
        if (wanted.isEmpty()) { Director.toast("This clip isn't in an OBS recording."); return }
        fetching = true
        // goes on if the studio is left meanwhile, and lands in this project
        StudioImports.bring(ed, {
            val pictures = ArrayList<String>()
            // fetching ends however this ends: done or failed
            try {
                val dir = File(context.cacheDir, "studio/frames")
                var error: String? = null
                for ((file, times) in wanted.groupBy({ it.first }, { it.second })) {
                    val (got, err) = Director.fetchFrames(file, times, 1920, dir)
                    if (err != null) error = err
                    pictures += withContext(Dispatchers.IO) {
                        val media = StudioProjects.mediaFolder()
                        got.mapNotNull { f -> media?.let { m -> runCatching { File(m, "frame-${ClipStore.newId()}.jpg").also { f.copyTo(it, overwrite = true); f.delete() }.path }.getOrNull() } }
                    }
                }
                if (error != null) Director.toast(when (error) {
                    "not_connected" -> "Connect to the PC to take pictures from the recording."
                    "unknown_recording" -> "The PC can't find this recording. It may have been moved."
                    "unknown_command" -> "Update OBS Director on the PC to take pictures from the recording."
                    else -> "The PC couldn't take pictures from the recording."
                })
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Director.toast("The PC couldn't take pictures from the recording.")
            } finally { fetching = false }
            pictures.ifEmpty { null }
        }, { got -> copy(shots = withPhotos(shots, got)) })
    }

    var choosing by remember { mutableStateOf(false) }
    val obsFile = r.homeFile(src)?.takeIf { r.session }
    val side = StudioSide(
        title = clipName, actionEnabled = !loading,
        menu = {
            EditorMenuItem("Choose another clip", Icons.Outlined.SwapHoriz) { choosing = true }
            EditorMenuItem("Start again", Icons.Outlined.RestartAlt) { ui.askStartAgain = true }
        },
        banner = {
            if (loading) StudioBusy("Getting the clip's sound…")
            else if (sound == null) StudioNote("This clip's sound isn't on this phone. Photos, words and music still play, and the video is made without it.",
                action = if (obsFile != null && link == LinkState.CONNECTED && src.id == c.id) "Get it from the PC" else null) {
                SyncManager.want(obsFile!!, true)
                Director.toast("Asking the PC for the recording's sound. The clip's page shows how it goes.")
            }
        },
        sources = sound?.let { mapOf("" to it) } ?: emptyMap(),
        loading = loading,
        missingNote = if (!loading && sound == null) "no sound" else null,
        plainParts = Cuts.ofClip(src),
        onAddPhotos = { addPhotos() }, onFromRecording = { fromRecording() }, fetching = fetching,
        onSwap = { pk -> (pk as? Pick.Shot)?.let { swapping = it.index; pickOne.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
        onEditAudio = {
            if (src.id != c.id) Director.toast("A clip from the booth's list is edited on the PC.") else ClipEditing.open(r, c)
        },
        startExport = { p, duck, out, progress, done ->
            val s = sound
            StudioExport.startProject(context, p, s?.file, s?.fromMs ?: 0L, duck, out, progress, done)
        },
        sizeOf = { p, small -> (p.shape ?: StudioExport.Shape.TALL).size(small).let { it.w to it.h } },
        suggestedName = { p -> suggestedName(r, p, clipName) },
        fresh = { freshSound(key, src) },
    )
    StudioScreen(ed, ui, side, onClose)

    if (choosing) MockSheet({ choosing = false }) {
        SheetTitle("Clip", "Turn this clip into a video, or one on the booth's shared list.")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.sunken)) {
            val rows = listOf(Triple("This clip", clipTitle(r, c), c)) + shared.map { (b, clip) -> Triple(b.name, "by ${b.by.ifBlank { "the booth" }} · ${clipLength(b.keptMs)}", clip) }
            rows.forEach { (name, sub, clip) ->
                val on = src.id == clip.id
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(on, role = Role.RadioButton) {
                    if (!on) {
                        ui.pause()
                        val source = if (clip.id == c.id) "" else clip.id
                        val sourceName = if (clip.id == c.id) "" else name
                        val now = ed.project
                        // a project with nothing done in it takes the other clip; one with work stays, and a new one starts
                        keepStudio(now)
                        ClipStudioing.edit(if (!now.holdsWork && !StudioProjects.exists(now.key))
                            StudioProject(now.key, name = now.name, createdAt = now.createdAt, clip = now.clip, source = source, sourceName = sourceName)
                        else newProject(r, c, null, source, sourceName))
                    }
                    choosing = false
                }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(on, null, colors = RadioButtonDefaults.colors(selectedColor = T.primary, unselectedColor = T.text2))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(name, style = Type.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sub, style = Type.support, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Text(if (shared.isEmpty()) "No other clips on the booth's shared list yet." else "Their sound comes from this phone's recording of the service. Each has projects of its own.",
            style = Type.meta)
    }
}

/** The most photos a sound project has. */
internal const val MAX_PHOTOS = 20

/** How many more photos fit with [have] already: never below 0. */
internal fun photoRoom(have: Int): Int = (MAX_PHOTOS - have).coerceAtLeast(0)

/** [shots] with [more] after them, as many as fit (counted when they go in, so two quick picks never pass [MAX_PHOTOS]). */
internal fun withPhotos(shots: List<Shot>, more: List<String>): List<Shot> = shots + more.take(photoRoom(shots.size)).map { Shot(it) }

/** "Choir, second verse 21 Dec": the first words, or the clip's name, and the day. */
private fun suggestedName(r: Recording, p: StudioProject, clipName: String): String {
    val day = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(r.startedAt))
    return StudioExport.fileName("${p.words.firstOrNull { it.text.isNotBlank() }?.text ?: clipName} $day")
}
