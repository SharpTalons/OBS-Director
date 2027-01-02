@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.outlined.VideoLibrary
import dev.sharptalons.obsdirector.core.Layers
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.transformer.Transformer
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Cuts
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.AppLog
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SavedFiles
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.movedFollows
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.SubjectFinder
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import dev.sharptalons.obsdirector.core.isOfClip
import dev.sharptalons.obsdirector.core.repointed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * Clip Studio on a clip's extracted video: the same studio as for a clip's sound, on the video's parts. Export either makes a new
 * video and puts it in place of the one on the phone (the plain video stays hidden, so it can be edited again or started again), or
 * makes a separate file in OBS Director › Clip Studio and leaves the phone's video alone. When the clip's sound changed since the
 * video, an amber note under the top says how, and offers to take the parts out, or fill in the missing seconds from the PC.
 */

/** What replaces the video on the phone: [proj] on the parts [fixed], in full size (the small size is for a separate file). */
internal fun replacementOf(proj: StudioProject, fixed: List<VideoPart>): StudioProject =
    // the clip's own video never gets captions: they are for a separate file
    proj.copy(parts = fixed, small = false, captions = proj.captions.copy(on = false), second = proj.second.mapValues { it.value.copy(on = false) })

/** Everything of [p] that goes into the picture and sound of a video, as one mark: kept with the phone's video that was made. */
internal fun madeOf(p: StudioProject): String = MessageDigest.getInstance("SHA-1")
    // (tracking is added only when on, so marks kept before it was there still match)
    .digest((listOf(p.parts, p.words, p.photos, p.music, p.soundVolume, p.shape, p.fill, p.cover) + (if (p.track) listOf("track", p.follows) else emptyList()) +
        (if (p.tracks.isNotEmpty() || p.hidden.isNotEmpty() || p.freed.isNotEmpty()) listOf("layers", p.tracks, p.hidden, p.freed) else emptyList()))
        .toString().toByteArray())
    .joinToString("") { "%02x".format(it) }

/**
 * Whether the video on the phone [v] already is project [p], so that replacing it would change nothing. [plain] is its parts as
 * it stands. A video replaced before the mark was kept can't be told: it may be made again.
 */
internal fun alreadyOnPhone(v: PhoneVideo, plain: List<VideoPart>, p: StudioProject): Boolean =
    if (v.madeOf.isNotEmpty()) madeOf(p) == v.madeOf
    else v.original.isEmpty() && madeOf(p) == madeOf(StudioProject(parts = plain, words = v.words, photos = v.photos))

/** What the phone and the project know of a video, worked out off the main thread. */
private class VideoState(val plain: List<VideoPart>, val project: StudioProject, val sources: Map<String, StudioSource>, val aspect: Float,
                         val full: Pair<Int, Int>, val small: Pair<Int, Int>)

/**
 * The video project [saved] as it was left, on video [v]; a new one (no parts yet) starts on the plain video. One made on a
 * file that has since come anew, or gone, moves onto the one that is here.
 */
internal fun loadVideo(v: PhoneVideo, inFile: Clip, saved: StudioProject): StudioProject {
    val plain = VideoEdit.partsOf(v.copy(parts = emptyList()))
    if (saved.parts.isEmpty()) return saved.copy(kind = StudioProject.VIDEO, parts = plain, clipStart = inFile.startMs, clipEnd = inFile.endMs,
        clipSkips = inFile.cleanSkips(), layers = defaultLayers(),
        captions = if (saved.updatedAt == 0L) newCaptionStyle(v.clipId) else saved.captions)
    // the phone's video was replaced from a project: the others stay on the plain one, without its words burned in
    val kept = if (v.original.isNotEmpty()) repointed(saved, v.path, v.original) else saved
    if (kept.parts.any { it.src.isEmpty() && replacedFile(it.path, v) } || kept.freed.any { it.src.isEmpty() && replacedFile(it.path, v) })
        return movedOnto(kept, v, plain, inFile)
    return kept.copy(layers = kept.layers.ifEmpty { defaultLayers() }, playheadMs = kept.playheadMs.coerceIn(0, Cuts.total(kept.parts)))
}

/** Before the phone's video (at [from]) is replaced, every other project of the clip that uses it is put on the plain one, [to]. */
internal fun keepOthersPlain(but: String, recording: String, clipId: String, from: String, to: String) {
    // also projects of other clips that added this video
    StudioProjects.all().filter { p -> p.key != but && p.kind == StudioProject.VIDEO && (isOfClip(p.key, recording, clipId) || p.added.any { it.path == from }) }
        .forEach { p -> StudioProjects.change(p.key) { repointed(this, from, to) } }
}

/**
 * The work of [saved] on the video as it is now ([plain] its parts): the clip's own parts, unlinked sounds and held captions
 * keep their moments ([Layers.onto]); added videos, the music and everything else are as they were.
 */
private fun movedOnto(saved: StudioProject, v: PhoneVideo, plain: List<VideoPart>, inFile: Clip): StudioProject {
    val on = Layers.onto(saved, "", plain) { replacedFile(it, v) }
    val moved = on.copy(clipStart = inFile.startMs, clipEnd = inFile.endMs, clipSkips = inFile.cleanSkips(), layers = saved.layers.ifEmpty { defaultLayers() })
    return moved.copy(dirty = madeOf(moved) != madeOf(StudioProject(parts = plain, words = v.words, photos = v.photos)))
}

/** Whether [path] isn't video [v]'s any more: gone, or the plain copy kept of the video before this one. */
private fun replacedFile(path: String, v: PhoneVideo): Boolean = path.isNotEmpty() &&
    (!File(path).exists() || (File(path).name == "original-" + File(v.path).name && path != v.original))

/**
 * The added videos of [p] that are clips' and came anew since they were added: a newer one from the PC under another name, or
 * one Clip Studio saved over (its plain copy is used). Their parts move onto the video that is there, by their moments; one
 * whose clip has no video on the phone stays as it is. Reads files: not on the main thread.
 */
internal fun mendAdded(p: StudioProject, videos: Collection<PhoneVideo>, recordings: List<Recording>): StudioProject {
    var out = p
    for (a in p.added.filter { it.clip.isNotEmpty() }) {
        val clipId = a.clip.substringAfter('|')
        val v = videos.firstOrNull { it.clipId == clipId && it.obsFile == a.obsFile } ?: videos.firstOrNull { it.clipId == clipId } ?: continue
        // saved over by Clip Studio: the file at its path is the finished video now, not the plain one
        fun stale(path: String) = replacedFile(path, v) || v.original.isNotEmpty() && path == v.path
        val had = (out.parts.filter { it.src == a.id }.map { it.path } + out.freed.filter { it.src == a.id }.map { it.path }).filter { it.isNotEmpty() }
        if (had.none(::stale)) continue
        val plain = VideoEdit.partsOf(v.copy(parts = emptyList()))
        if (plain.isEmpty() || VideoEdit.missing(plain).isNotEmpty()) continue
        // another OBS recording file's video counts its moments from its own start
        if (v.obsFile != a.obsFile) {
            val r = recordings.firstOrNull { it.file == a.clip.substringBefore('|') } ?: continue
            fun moved(fileMs: Long) = if (fileMs < 0) fileMs else r.fromObsFile(a.obsFile, fileMs)?.let { r.toObsFile(it) }?.takeIf { it.first == v.obsFile }?.second ?: -1
            out = out.copy(parts = out.parts.map { if (it.src == a.id) it.copy(fileMs = moved(it.fileMs)) else it },
                freed = out.freed.map { if (it.src == a.id) it.copy(fileMs = moved(it.fileMs)) else it })
        }
        out = Layers.onto(out, a.id, plain, ::stale)
        out = out.copy(added = out.added.map { if (it.id == a.id) it.copy(path = plain.first { q -> !q.still }.path, obsFile = v.obsFile) else it })
    }
    return out
}

/** The files a project's parts use, with their lengths; one that isn't on the phone is left out. */
internal fun sourcesOf(paths: Collection<String>): Map<String, StudioSource> =
    paths.filter { it.isNotEmpty() }.distinct().mapNotNull { path -> File(path).takeIf { it.exists() }?.let { f -> path to StudioSource(f, 0, VideoEdit.lengthOf(path)) } }.toMap()

@Composable
internal fun VideoStudio(r: Recording, c: Clip, v: PhoneVideo, project: StudioProject, onClose: () -> Unit) {
    val inFile = remember(r, c, v.obsFile) { r.partIn(v.obsFile, c) ?: c }
    val loaded by produceState<VideoState?>(null, v.key) {
        value = withContext(Dispatchers.IO) {
            val plain = VideoEdit.partsOf(v.copy(parts = emptyList()))
            val p = loadVideo(v, inFile, StudioProjects.load(project.key) ?: project)
            val first = (Layers.own(p.parts) + plain).firstOrNull { !it.still }?.path ?: v.path
            val full = VideoEdit.sizeOf(first, false); val small = VideoEdit.sizeOf(first, true)
            VideoState(plain, p, sourcesOf((p.parts + plain).filter { !it.still || it.path.isNotEmpty() }.map { it.path } + p.freed.map { it.path }), full.first.toFloat() / full.second.coerceAtLeast(1), full, small)
        }
    }
    val st = loaded ?: return Loading(onClose)
    VideoStudioBody(r, c, v, inFile, st, onClose)
}

@Composable
private fun VideoStudioBody(r: Recording, c: Clip, v: PhoneVideo, inFile: Clip, st: VideoState, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ed = remember { StudioEditor(st.project) }
    val ui = remember { studioUi(st.project) }
    val p = ed.project
    val total = Cuts.total(p.parts).coerceAtLeast(1)
    // the files the parts use: those filled in from the PC come in later
    var sources by remember { mutableStateOf(st.sources) }
    val used = (p.parts.map { it.path } + p.freed.map { it.path }).toSet()
    LaunchedEffect(used) {
        val want = used.filter { it !in sources }
        if (want.isNotEmpty()) sources = sources + withContext(Dispatchers.IO) { sourcesOf(want) }
    }
    // how the clip's sound now differs from the video; what the person cut out here is theirs, not a change of the sound
    // (only of the clip's own parts: an added video is no change of this clip's sound)
    val change by produceState<VideoEdit.Change?>(null, p.parts, inFile) {
        val parts = Layers.own(p.parts)
        value = withContext(Dispatchers.IO) {
            runCatching { VideoEdit.change(v.copy(parts = parts, cutOut = Cuts.dropped(st.plain, parts).map { Skip(it.first, it.second) }), inFile, r, c) }.getOrNull()
        }
    }
    val sig = VideoEdit.sigOf(inFile)
    val showChange = change?.let { !it.none && v.keptAs != sig } == true
    val onlyOwn = Layers.onlyOwn(p)
    var whatsIn by remember { mutableStateOf(false) }
    var askRemove by remember { mutableStateOf(false) }
    var askGrow by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<String?>(null) }
    var photoSheet by remember { mutableStateOf<PhotoBlock?>(null) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var running by remember { mutableStateOf<Transformer?>(null) }
    val here = remember { booleanArrayOf(true) }
    DisposableEffect(Unit) { onDispose { here[0] = false; StudioExport.stop(running) } }
    var swapping by remember { mutableStateOf<String?>(null) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = swapping; swapping = null
        if (uri == null || id == null) return@rememberLauncherForActivityResult
        StudioImports.bring(ed, { keepPhoto(context, uri) }, { path -> copy(photos = photos.map { if (it.id == id) it.copy(path = path) else it }) })
    }

    /**
     * Makes the video of [proj] and puts it in place of the one on the phone; the project carries on from what was saved. A failure
     * on the way says so and leaves the phone's video, its Gallery copy and the project (with its changes, not saved) as they were.
     */
    fun save(proj: StudioProject, keptAs: String = v.keptAs, done: String) {
        ui.pause()
        progress = 0
        // what the project is at this moment: what is done while the video is made must not be lost
        val pressed = ed.project
        fun fail(why: String?) { progress = null; running = null; Director.toast("Couldn't save the video" + (why?.let { " ($it)" } ?: "") + ". Your changes are kept.") }
        scope.launch {
            // the plain video, kept out of sight the first time it changes
            val orig = try {
                v.original.ifEmpty {
                    val f = PhoneVideos.workFile("original-" + File(v.path).name)
                    withContext(Dispatchers.IO) { copyWhole(File(v.path), f) }
                    SubjectFinder.copyKept(context, v.path, f.path)
                    f.path
                }
            } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; AppLog.w("studio", "Couldn't keep the plain video: ${e.message}"); fail(null); return@launch }
            // Stop pressed meanwhile (keeping what was looked through waits for a looking under way)
            if (progress == null) return@launch
            val plainly = repointed(proj, v.path, orig)
            val fixed = plainly.parts
            // with Track subject, the looking finishes first
            val tracking = ui.tracking
            if (ui.canvasTracked(proj) != null && tracking != null && !tracking.ready(proj.parts, proj.follows) { ed.trackOff(); Director.toast(it) }) {
                // (nothing to say when Stop was pressed)
                if (progress != null) { progress = null; tracking.stoppedWhy(ed.project.track)?.let(Director::toast) }
                return@launch
            }
            // a file that is gone or can't be read is said by name, and nothing is started
            unusableFiles(context, plainly, null)?.let { progress = null; Director.toast(it); return@launch }
            // which files have sound, looked into off the main thread
            StudioExport.learnSounds((plainly.parts.map { it.path } + plainly.freed.map { it.path }))
            if (progress == null) return@launch
            val crops = ui.crops(proj).let { c -> c[v.path]?.let { c + (orig to it) } ?: c }
            val out = PhoneVideos.workFile("saving-" + File(v.path).name).apply { delete() }
            running = runCatching { VideoEdit.renderProject(context, replacementOf(plainly, fixed), ui.duck, out, progress = { progress = it }, crops = crops, mix = ui.mix, done = { err ->
                running = null
                if (err != null) { fail(err); return@renderProject }
                // from here the video is put in place and noted as one piece, also if the studio is left
                scope.launch {
                    withContext(NonCancellable) {
                    val len = withContext(Dispatchers.IO) { VideoEdit.lengthOf(out.path) }
                    withContext(Dispatchers.IO) { keepOthersPlain(proj.key, r.file, c.id, v.path, orig) }
                    val placed = putInPlace(v, out) { old, src -> SavedFiles.replace(context, old, src, SavedFiles.VIDEOS, v.name.ifBlank { File(v.path).name }, "video/mp4") }
                    withContext(Dispatchers.IO) { out.delete() }
                    val uri = placed.getOrElse { AppLog.w("studio", "Couldn't put the saved video in place: ${it.message}"); fail(null); return@withContext }
                    val origParts = withContext(Dispatchers.IO) { VideoEdit.partsOf(v.copy(parts = emptyList(), original = orig)) }
                    val bytes = withContext(Dispatchers.IO) { File(v.path).length() }
                    // the project first, so the studio opening on the saved video finds it as it is now (on the kept plain video, nothing unsaved)
                    ed.setPlayhead(ui.t)
                    val unchanged = StudioImports.replaced(pressed, proj.copy(parts = fixed), v.path, orig)
                    PhoneVideos.put(savedVideo(v, inFile, orig, fixed, origParts, proj, keptAs, len, bytes, uri.toString(), System.currentTimeMillis()))
                    progress = null
                    Director.toast(done)
                    // with work done meanwhile it stays open, on it
                    if (unchanged && here[0]) onClose()
                    }
                }
            }) }.getOrElse { AppLog.w("studio", "Couldn't start saving the video: ${it.message}"); fail(null); null }
        }
    }

    val captions = remember(r, c, v.obsFile) { StudioCaptions(r, c) { part -> if (part.fileMs >= 0) r.fromObsFile(v.obsFile, part.fileMs) else null } }
    val side = StudioSide(
        title = c.label.ifBlank { clipTitle(r, c) }, actionEnabled = progress == null,
        // a video made of more than the clip's own parts is a new video, never the clip's
        replace = if (!onlyOwn) null else ({
            val changed = !alreadyOnPhone(v, VideoEdit.partsOf(v), ed.project)
            if (changed) save(ed.project, done = "Video saved. It replaced the one on the phone.")
            changed
        }),
        menu = {
            EditorMenuItem("What's in this video", Icons.AutoMirrored.Outlined.ViewList) { whatsIn = true }
            EditorMenuItem("Start again", Icons.Outlined.RestartAlt) { ui.askStartAgain = true }
        },
        banner = {
            progress?.let { pr ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ui.tracking?.progress?.let { "Finding the person · $it%" } ?: "Saving the video · $pr%", style = Type.body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                        Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button) { progress = null; ui.tracking?.stop(); StudioExport.stop(running); running = null }
                            .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text("Stop", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium)) }
                    }
                    LinearProgressIndicator(progress = { pr / 100f }, Modifier.fillMaxWidth().padding(top = 6.dp), color = T.primary, trackColor = T.raised)
                }
            }
            if (showChange && progress == null) change?.let { ch ->
                ChangeNote(ch, VideoEdit.photosIn(p.photos, Layers.ownToProject(p.parts, ch.removed)).size,
                    action = when { ch.shrank > 0 -> if (onlyOwn) "Save with these parts removed" else "Remove these parts"; ch.grew > 0 -> "Fill in or leave it…"; else -> null },
                    onAction = { if (ch.shrank > 0) askRemove = true else askGrow = true })
            }
        },
        sources = sources,
        plainParts = st.plain,
        videoAspect = st.aspect,
        onAddPhotos = { adding = "phone" }, onFromRecording = { adding = "recording" },
        onSwap = { pk -> (pk as? Pick.Photo)?.let { swapping = it.id; pickOne.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } },
        onPhotoLook = { photoSheet = it },
        onEditAudio = { ClipEditing.open(r, c) },
        startExport = { proj, duck, out, prog, done ->
            VideoEdit.renderProject(context, proj, duck, out, prog, done, ui.crops(proj), projectCaptions(captions, proj),
                more = secondLayers(captions, proj), mix = ui.mix)
        },
        captions = captions,
        sizeOf = { proj, small -> proj.shape?.size(small)?.let { it.w to it.h } ?: VideoEdit.firstVideo(proj.parts)?.let { ui.sizes[it.path] } ?: if (small) st.small else st.full },
        suggestedName = { proj ->
            val day = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(r.startedAt))
            dev.sharptalons.obsdirector.core.StudioExport.fileName("${proj.words.firstOrNull { it.text.isNotBlank() }?.text ?: c.label.ifBlank { clipTitle(r, c) }} $day")
        },
        fresh = { StudioProject(v.key, StudioProject.VIDEO, inFile.startMs, inFile.endMs, inFile.cleanSkips(), st.plain, layers = defaultLayers(), captions = newCaptionStyle(c.id)) },
    )
    StudioScreen(ed, ui, side, onClose = { StudioExport.stop(running); onClose() })
    BackHandler(enabled = progress != null) { StudioExport.stop(running); running = null; progress = null }

    adding?.let { tab ->
        val at0 = ui.t.coerceIn(0, (total - 1000).coerceAtLeast(0))
        AddPhotosSheet(r, v, tab, at = at0, ed = ed, ending = { paths, eachMs -> adding = null; addCards(ed, ui, paths, eachMs) },
            black = { eachMs -> adding = null; addCards(ed, ui, listOf(""), eachMs) }, onAdd = { paths, eachMs ->
            adding = null
            val added = photosAt(paths, at0, eachMs, total)
            if (added.size < paths.size) Director.toast("${paths.size - added.size} didn't fit before the end of the video.")
            if (added.isNotEmpty()) { ed.edit { copy(photos = photos + added) }; ui.tab = StudioCat.PICTURE; ui.choose(Pick.Photo(added.first().id)); ui.seek(added.first().fromMs) }
        }, onDismiss = { adding = null })
    }
    photoSheet?.let { ph ->
        PhotoSheet(ph, "Photo ${p.photos.sortedBy { it.fromMs }.indexOfFirst { it.id == ph.id } + 1}", total,
            onDone = { np -> ed.edit { copy(photos = photos.map { if (it.id == np.id) np else it }) }; photoSheet = null },
            onDismiss = { photoSheet = null })
    }
    if (whatsIn) WhatsInSheet(p.words, p.photos, Layers.own(p.parts), st.plain, total, videos = p.parts.filter { !it.card }.map { it.src }.distinct()
        .mapNotNull { src -> p.added.firstOrNull { it.id == src }?.name }, onEdit = { whatsIn = false; ui.editing = it },
        onDelete = { b -> ed.edit { copy(words = words.filterNot { it.id == b.id }) } },
        onEditPhoto = { whatsIn = false; ui.tab = StudioCat.PICTURE; ui.choose(Pick.Photo(it.id)); photoSheet = it },
        onDeletePhoto = { b -> ed.edit { copy(photos = photos.filterNot { it.id == b.id }) } },
        onStartAgain = {
            whatsIn = false; ui.choose(null)
            ed.edit { copy(parts = st.plain, words = emptyList(), photos = emptyList(), added = emptyList(), freed = emptyList(), links = emptyList()) }
            Director.toast("Back to the extracted video. Export to keep it.")
        }, onDismiss = { whatsIn = false })
    if (askRemove) change?.let { own ->
        // where those stretches are among the added videos
        val ch = VideoEdit.Change(Layers.ownToProject(p.parts, own.removed), own.missing, own.noPictureStart, own.noPictureEnd)
        val lost = VideoEdit.photosIn(p.photos, ch.removed)
        var keep by remember(lost) { mutableStateOf(lost.map { it.id }.toSet()) }
        RemoveSheet(ch, total, p.words, p.photos, lost, keep, onKeep = { id, k -> keep = if (k) keep + id else keep - id }, onGo = {
            askRemove = false
            val np = VideoEdit.without(p.parts, ch.removed)
            val nw = VideoEdit.moveWords(p.words, p.parts, np)
            val nph = VideoEdit.movePhotos(p.photos, p.parts, np, keep)
            ed.edit { copy(parts = np, words = nw, photos = nph) }
            if (Layers.onlyOwn(ed.project)) save(ed.project, keptAs = "", done = "Shorter video saved: ${secsText(ch.shrank)} removed.")
            else Director.toast("${secsText(ch.shrank)} removed from this project.")
        }, onDismiss = { askRemove = false }, saves = onlyOwn)
    }
    if (askGrow) change?.let { ch ->
        GrowSheet(ch, total, onFill = { still ->
            askGrow = false
            // only sound with no picture, and it's to be left out: nothing to fetch
            if (!still && ch.missing.isEmpty()) { PhoneVideos.put(v.copy(keptAs = sig)); Director.toast("The video stays as it is."); return@GrowSheet }
            progress = 0
            scope.launch {
                val before = ed.project
                val np = VideoEdit.fillIn(context, v.copy(parts = Layers.own(before.parts)), ch, r, c, still)?.let { Layers.reseat(before.parts, it) }
                PhoneVideos.quiet(v.key)
                if (np == null) { progress = null; return@launch }
                val nw = VideoEdit.moveWords(before.words, before.parts, np)
                val nph = VideoEdit.movePhotos(before.photos, before.parts, np, before.photos.map { it.id }.toSet())
                ed.edit { copy(parts = np, words = nw, photos = nph) }
                if (Layers.onlyOwn(ed.project)) save(ed.project, keptAs = if (still) "" else sig, done = "Missing parts filled in. The video was replaced.")
                else { progress = null; Director.toast("Missing parts filled in.") }
            }
        }, onLeave = {
            askGrow = false
            PhoneVideos.put(v.copy(keptAs = sig))
            Director.toast("The video stays as it is.")
        }, onDismiss = { askGrow = false })
    }
}

/** Copies [src] to [dst] whole or not at all: written beside it, then renamed over it (no half file at [dst] if it fails). */
internal fun copyWhole(src: File, dst: File) {
    val beside = File(dst.parentFile, ".part-" + dst.name)
    try {
        src.copyTo(beside, overwrite = true)
        if (!beside.renameTo(dst)) { dst.delete(); check(beside.renameTo(dst)) { "couldn't rename into ${dst.name}" } }
    } finally { beside.delete() }
}

/**
 * Puts the video just made, [made], in place of [v]'s file on the phone and of its Gallery copy, losing nothing on the way: it is
 * written beside the phone's video, [gallery] saves it in place of the copy at the address given (the old copy goes only once the
 * new one is there: [SavedFiles.replace]), and only then is it renamed over the phone's video. The new copy's address; a failure
 * (nothing changed: the phone's video and the Gallery copy are the old ones, no half file is left) otherwise. Off the main thread.
 */
internal suspend fun putInPlace(v: PhoneVideo, made: File, gallery: (old: String, src: File) -> android.net.Uri?): Result<android.net.Uri> =
    withContext(Dispatchers.IO) {
        val target = File(v.path)
        val beside = File(target.parentFile, ".part-" + target.name)
        try {
            runCatching {
                made.copyTo(beside, overwrite = true)
                val uri = gallery(v.savedUri, beside) ?: error("the Gallery copy couldn't be saved")
                if (!beside.renameTo(target)) { target.delete(); check(beside.renameTo(target)) { "couldn't rename into ${target.name}" } }
                uri
            }
        } finally { beside.delete() }
    }

/**
 * What the phone keeps of video [v] once [proj] was made into it: [fixed] is the project's parts on the kept plain video [orig],
 * whose own parts are [origParts]. [PhoneVideo.cutOut] says what the person took out here, so the clip's page doesn't take it
 * for a change of the clip's sound; the clip's times are taken on when the video isn't plain or the change was accepted.
 */
internal fun savedVideo(v: PhoneVideo, inFile: Clip, orig: String, fixed: List<VideoPart>, origParts: List<VideoPart>, proj: StudioProject, keptAs: String,
                        len: Long, bytes: Long, uri: String, now: Long): PhoneVideo {
    val isPlain = fixed == origParts
    val sig = VideoEdit.sigOf(inFile)
    val follow = !isPlain || keptAs == sig
    // what is in the video: not what its hidden lanes hold
    val seen = Layers.visible(proj)
    return v.copy(original = orig, parts = if (isPlain) emptyList() else fixed, words = seen.words, photos = seen.photos, keptAs = keptAs,
        fromMs = if (follow) inFile.startMs else v.fromMs, toMs = if (follow) inFile.endMs else v.toMs, skips = if (follow) inFile.cleanSkips() else v.skips,
        additions = VideoEdit.additions(seen.words, fixed, origParts, seen.photos), bytes = bytes, savedAt = now, lengthMs = len, savedUri = uri,
        cutOut = Cuts.dropped(origParts, fixed).map { Skip(it.first, it.second) }, madeOf = madeOf(repointed(proj, v.path, orig).copy(parts = fixed, follows = movedFollows(proj.follows, v.path, orig))))
}

@Composable
private fun Loading(onClose: () -> Unit) {
    val body = @Composable { Box(Modifier.fillMaxSize().background(T.ground), contentAlignment = Alignment.Center) { Text("Opening the video…", style = Type.body) } }
    if (ClipStudioing.inPlace) body()
    else Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { body() }
}

private fun secsText(ms: Long) = if (ms < 60_000) "${(ms + 500) / 1000} s" else "${ms / 60_000} min ${(ms / 1000) % 60} s"

@Composable
private fun StudioIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) { Icon(icon, null, tint = T.text) }
}

/** The amber note under the top when the clip's sound changed (D2, D4, D7, D11, P6), with what to do about it. */
@Composable
private fun ChangeNote(ch: VideoEdit.Change, photosCut: Int, action: String?, onAction: () -> Unit) {
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tints.amber.bg)
        .padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (ch.shrank > 0) Icons.Outlined.ContentCut else Icons.Outlined.WarningAmber, null, tint = Tints.amber.ink, modifier = Modifier.size(20.dp))
        Column {
            val parts = ch.removed.size
            Text(if (ch.shrank > 0) (if (parts == 1) "A part left the sound" else "$parts parts left the sound") else "The clip's sound changed",
                style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.amberTitle))
            val bits = buildList {
                if (ch.shrank > 0) add("They'll leave the video too: " + ch.removed.joinToString(", ") { (a, b) -> clipLength(a) + "–" + clipLength(b) })
                if (ch.missing.isNotEmpty()) add("It now has ${secsText(ch.missing.sumOf { it.second - it.first })} more that the PC has. Replace the video to put the new sound in it")
                if (ch.noPictureStart + ch.noPictureEnd > 0) add("${secsText(ch.noPictureStart + ch.noPictureEnd)} is from when OBS wasn't recording")
                if (photosCut > 0) add(if (photosCut == 1) "A photo was in a part that was cut out" else "$photosCut photos were in parts that were cut out")
            }
            Text(bits.joinToString(". ") + ".", style = Type.meta.copy(color = Tints.amber.ink))
            // what to do about it, here rather than instead of the tools
            if (action != null) Box(Modifier.padding(top = 6.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(Tints.amber.ink)
                .clickable(role = Role.Button, onClick = onAction).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Text(action, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Tints.amber.bg))
            }
        }
    }
}

/** The icon each kind of words has, on the track and in the lists. */
private fun wordIcon(kind: String) = when (kind) { "title" -> Icons.Outlined.TextFields; "lower" -> Icons.AutoMirrored.Outlined.List; else -> Icons.Outlined.Edit }

/** What's in this video (P7): the extracted video, then every addition with Edit (and × for photos), and Start again. */
@Composable
internal fun WhatsInSheet(words: List<WordBlock>, photos: List<PhotoBlock>, parts: List<VideoPart>, original: List<VideoPart>, total: Long,
                         onEdit: (WordBlock) -> Unit, onDelete: (WordBlock) -> Unit,
                         onEditPhoto: (PhotoBlock) -> Unit, onDeletePhoto: (PhotoBlock) -> Unit, onStartAgain: () -> Unit, onDismiss: () -> Unit,
                         videos: List<String> = emptyList()) {
    var sure by remember { mutableStateOf(false) }
    MockSheet(onDismiss) {
        SheetTitle("What's in this video")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LayerRow({ Box(Modifier.size(36.dp).background(Brush.linearGradient(listOf(T.stillTop, T.stillBottom)))) },
                "Extracted video", "From the PC · ${clipLength(total)} · the base") {
                Text("Always kept", style = Type.body.copy(fontSize = atLeast(11f), color = T.muted), modifier = Modifier.padding(end = 10.dp))
            }
            words.sortedBy { it.fromMs }.forEach { b ->
                LayerRow({ LayerIcon(wordIcon(b.kind), T.primaryContainer, T.onPrimaryContainer) }, b.label + " · " + b.text,
                    clipLength(b.fromMs) + " – " + clipLength(b.toMs)) {
                    StudioIcon(Icons.Outlined.Edit, "Edit ${b.label}") { onEdit(b) }
                }
            }
            photos.sortedBy { it.fromMs }.forEachIndexed { i, b ->
                LayerRow({ PhotoThumb(b.path, Modifier.size(36.dp)) }, "Photo ${i + 1} · ${b.lookName}",
                    clipLength(b.fromMs) + " – " + clipLength(b.toMs) + listOfNotNull(if (b.zoom) "slow zoom" else null, if (b.fade) "fade" else null)
                        .joinToString(", ").let { if (it.isEmpty()) "" else " · $it" }) {
                    StudioIcon(Icons.Outlined.Edit, "Edit photo ${i + 1}") { onEditPhoto(b) }
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onDeletePhoto(b) }
                        .semantics { contentDescription = "Delete photo ${i + 1}" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, null, tint = Tints.rec.ink, modifier = Modifier.size(20.dp))
                    }
                }
            }
            videos.forEach { LayerRow({ LayerIcon(Icons.Outlined.VideoLibrary, T.secondaryContainer, T.onSecondaryContainer) }, it, "Added video") }
            VideoEdit.additions(emptyList(), parts, original).forEach {
                LayerRow({ LayerIcon(Icons.Outlined.Laptop, T.secondaryContainer, T.onSecondaryContainer) }, it.replaceFirstChar { ch -> ch.uppercaseChar() }, "")
            }
        }
        if (!sure) Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, Tints.rec.ink.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .clickable(role = Role.Button) { sure = true }, contentAlignment = Alignment.Center) {
            Text("Start again from the extracted video", style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Tints.rec.ink))
        } else {
            Text("Everything above goes at once. The video goes back to how the PC extracted it when you replace it.", style = Type.body.copy(fontSize = 14.sp, color = T.text2))
            MainButton("Start again", Icons.Outlined.RestartAlt, height = 52.dp, onClick = onStartAgain)
        }
    }
}

/** "0:18 – 0:24 · 6 s", or "· the first 4 s" and "· the last 4 s" at the ends, as the mock-up says them. */
private fun cutText(a: Long, b: Long, total: Long): String {
    val len = secsText(b - a)
    return clipLength(a) + " – " + clipLength(b) + " · " + when { a <= 200 -> "the first $len"; b >= total - 200 -> "the last $len"; else -> len }
}

/** Parts left the sound (D5): what is removed from the video, what happens to what you added, then Remove and save. */
@Composable
internal fun RemoveSheet(ch: VideoEdit.Change, total: Long, words: List<WordBlock>, photos: List<PhotoBlock>, lost: List<PhotoBlock>, keep: Set<String>,
                        onKeep: (String, Boolean) -> Unit, onGo: () -> Unit, onDismiss: () -> Unit, saves: Boolean = true) {
    val n = ch.removed.size
    MockSheet(onDismiss) {
        SheetTitle("Remove $n " + (if (n == 1) "part" else "parts") + if (saves) " and save" else "",
            "${clipLength(total)} becomes ${clipLength(total - ch.shrank)}, the same as the sound.")
        Lab("Removed from the video")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ch.removed.forEach { (a, b) ->
                LayerRow({ LayerIcon(Icons.Outlined.ContentCut, T.cutIcon, Tints.rec.ink) }, cutText(a, b, total), "", titleSize = 18)
            }
        }
        val firstCut = ch.removed.minOfOrNull { it.first } ?: 0L
        fun fate(from: Long, to: Long) = when {
            ch.removed.any { (a, b) -> from < b && to > a } -> "Moved or shortened to fit"
            to <= firstCut -> "Not touched: before the first cut"
            else -> "Moves up with the video"
        }
        if (words.isNotEmpty() || photos.isNotEmpty()) {
            Lab("What you added")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                words.sortedBy { it.fromMs }.forEach { w ->
                    LayerRow({ LayerIcon(wordIcon(w.kind), T.tertiaryContainer, T.onTertiaryContainer) }, w.label + " · " + w.text, fate(w.fromMs, w.toMs), titleSize = 16)
                }
                photos.sortedBy { it.fromMs }.forEachIndexed { i, p ->
                    val gone = lost.any { it.id == p.id }
                    LayerRow({ PhotoThumb(p.path, Modifier.size(36.dp)) }, "Photo ${i + 1}",
                        if (gone) "Its whole moment is cut out (${clipLength(p.fromMs)} – ${clipLength(p.toMs)})" else fate(p.fromMs, p.toMs), titleSize = 16)
                    if (gone) Seg(listOf("move" to "Move it to the cut", "out" to "Leave it out"), if (p.id in keep) "move" else "out") { onKeep(p.id, it == "move") }
                }
            }
        }
        MainButton(if (saves) "Remove and save" else "Remove", Icons.Outlined.Check, onClick = onGo)
    }
}

/** The sound grew (D8, D11): fill in the missing parts from the PC, or leave it; where OBS wasn't recording, a still picture or leave that part out. */
@Composable
internal fun GrowSheet(ch: VideoEdit.Change, total: Long, onFill: (Boolean) -> Unit, onLeave: () -> Unit, onDismiss: () -> Unit) {
    var still by remember { mutableStateOf(true) }
    var fill by remember { mutableStateOf(true) }
    val noPicture = ch.noPictureStart + ch.noPictureEnd
    val missing = ch.missing.sumOf { it.second - it.first }
    MockSheet(onDismiss) {
        SheetTitle("The sound is ${secsText(ch.grew)} longer than the video",
            if (missing > 0) "The video has no picture for ${secsText(missing)} of it." else "OBS wasn't recording for ${secsText(noPicture)} of it.")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OptCard("Fill in the missing parts",
                if (missing > 0) "Gets ${secsText(missing)} from the PC and stitches them in." else "Puts a still picture where OBS wasn't recording.", fill) { fill = true }
            OptCard("Leave it as it is", "The video stays ${clipLength(total)}; the sound's extra ${secsText(ch.grew)} are left out.", !fill) { fill = false }
        }
        if (fill && noPicture > 0 && missing > 0) {
            Lab("Where OBS wasn't recording (${secsText(noPicture)})")
            Seg(listOf("still" to "Show a still picture", "out" to "Leave that part out"), if (still) "still" else "out") { still = it == "still" }
        }
        MainButton(if (fill) "Fill in and save" else "Leave it as it is", if (fill) Icons.Outlined.Laptop else Icons.Outlined.Check) {
            if (fill) onFill(still) else onLeave()
        }
    }
}

/** Copies a photo the person chose into the app's own storage, upright and no bigger than 1920 px; its path, or null (said why). */
private suspend fun keepPhoto(context: android.content.Context, uri: android.net.Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        val bmp = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            val big = maxOf(info.size.width, info.size.height)
            if (big > 1920) d.setTargetSize(info.size.width * 1920 / big, info.size.height * 1920 / big)
            d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val f = PhoneVideos.workFile("photo-${ClipStore.newId()}.jpg")
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        f.path
    }.getOrNull()
}.also { if (it == null) Director.toast("Couldn't open that photo.") }

/** Closing pictures ([paths]; "" black) as parts of their own at the end, [eachMs] each, as one step. */
internal fun addCards(ed: StudioEditor, ui: StudioUi, paths: List<String>, eachMs: Long) {
    val cards = paths.map { Layers.card(it).copy(toMs = eachMs) }
    val at = Cuts.total(ed.project.parts)
    ed.edit { Layers.append(this, cards) }
    ui.tab = StudioCat.PICTURE; ui.choose(Pick.Part(ed.project.parts.size - cards.size)); ui.seek(at)
}

/** A small picture of a photo, cropped to fill. */
@Composable
private fun PhotoThumb(path: String, modifier: Modifier) {
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(path, o)
                var sample = 1
                while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 256) sample *= 2
                android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(modifier.background(T.raised)) {
        bmp?.let { androidx.compose.foundation.Image(it, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

/** [paths] as photos one after another from [from], [eachMs] each, as many as start before the video of [total] ends. */
internal fun photosAt(paths: List<String>, from: Long, eachMs: Long, total: Long): List<PhotoBlock> {
    var at = from
    return paths.mapNotNull { path ->
        if (at >= total - 300) return@mapNotNull null
        PhotoBlock(ClipStore.newId(), path, fromMs = at, toMs = minOf(total, at + eachMs)).also { at += eachMs }
    }
}

/** Add photos (P2): from this phone, or pictures of the service from the recording; tapped in order, one after another. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddPhotosSheet(r: Recording, v: PhoneVideo?, startTab: String, at: Long, onAdd: (List<String>, Long) -> Unit, onDismiss: () -> Unit,
                            initial: List<String> = emptyList(), ed: StudioEditor? = null, ending: ((List<String>, Long) -> Unit)? = null, black: ((Long) -> Unit)? = null,
                            obsFile: String? = v?.obsFile, late: (List<String>, Long, Long) -> List<PhotoBlock> = { paths, from, ms -> photosAt(paths, from, ms, Long.MAX_VALUE) }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(startTab) }
    var mine by remember { mutableStateOf(initial) }
    var stills by remember { mutableStateOf<List<String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(initial.take(2)) }
    var each by remember { mutableLongStateOf(5000L) }
    var atEnd by remember { mutableStateOf(false) }
    val up = remember { booleanArrayOf(true) }
    val thrownAway = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) { onDispose { up[0] = false } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        loading = true
        if (ed == null) scope.launch {
            val got = uris.mapNotNull { keepPhoto(context, it) }
            mine = mine + got; chosen = chosen + got; loading = false
        } else StudioImports.bring(ed, { uris.mapNotNull { keepPhoto(context, it) }.also { if (it.isEmpty()) loading = false }.ifEmpty { null } }, { got ->
            when {
                // still choosing: they are the sheet's, to be added from it
                up[0] -> { mine = mine + got; chosen = chosen + got; loading = false; this }
                // the sheet was closed by the person: not wanted any more
                thrownAway[0] -> { got.forEach { File(it).delete() }; this }
                // the studio was left while they came: they go on the video where they were to go
                else -> copy(photos = photos + late(got, at, each).filter { it.fromMs < Cuts.total(parts) - 300 })
            }
        })
    }
    LaunchedEffect(tab) {
        if (tab != "recording" || stills != null) return@LaunchedEffect
        loading = true
        stills = recordingStills(context, r, obsFile, v?.let { it.original.ifEmpty { it.path } })
        loading = false
    }
    MockSheet({ thrownAway[0] = true; onDismiss() }) {
        SheetTitle("Add photos")
        Seg(listOf("phone" to "This phone", "recording" to "From the recording"), tab) { tab = it }
        val list = if (tab == "phone") mine else stills.orEmpty()
        if (loading) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = T.primary, strokeWidth = 2.dp)
            Text(if (tab == "phone") "Getting your photos…" else "Taking pictures from the recording…", style = Type.body.copy(fontSize = 14.sp, color = T.text2))
        }
        if (tab == "recording" && !loading && list.isEmpty()) Text("No pictures came. Connect to the PC to take them from the recording.", style = Type.body.copy(fontSize = 14.sp, color = T.text2))
        // .grid3: three across, 4 dp apart; on this phone the first square opens the phone's photos
        val cells: List<String?> = (if (tab == "phone") listOf<String?>(null) else emptyList()) + list
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            cells.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { path ->
                        if (path == null) Column(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(T.surface2)
                            .clickable(role = Role.Button) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                            Icon(Icons.Outlined.Add, null, tint = T.primary, modifier = Modifier.size(28.dp))
                            Text("Choose", style = Type.body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = T.text2))
                        } else {
                            val n = chosen.indexOf(path)
                            Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Checkbox) { chosen = if (n >= 0) chosen - path else chosen + path }
                                .semantics { selected = n >= 0; contentDescription = if (n >= 0) "Photo, number ${n + 1}" else "Photo" }) {
                                PhotoThumb(path, Modifier.fillMaxSize())
                                if (n >= 0) Box(Modifier.fillMaxSize().border(3.dp, T.primary, RoundedCornerShape(8.dp)))
                                Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(if (n >= 0) 24.dp else 22.dp).clip(CircleShape)
                                    .then(if (n >= 0) Modifier.background(T.primary) else Modifier.border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)),
                                    contentAlignment = Alignment.Center) {
                                    if (n >= 0) Text("${n + 1}", style = Type.body.copy(fontSize = 13.sp, color = T.onPrimary, fontWeight = FontWeight.Bold))
                                }
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (ending != null) {
            Lab("Show them")
            Seg(listOf("over" to "On the video", "end" to "At the end"), if (atEnd) "end" else "over") { atEnd = it == "end" }
            if (atEnd) Text("Each is a picture of its own after the video, without sound.", style = Type.meta)
        }
        Lab("Each one shows for")
        Seg(listOf("3000" to "3 s", "5000" to "5 s", "8000" to "8 s", "10000" to "10 s"), each.toString()) { each = it.toLong() }
        val where = if (atEnd) "at the end" else "at ${clipLength(at)}"
        MainButton(when (chosen.size) { 0 -> "Choose a photo"; 1 -> "Add 1 photo $where"; else -> "Add ${chosen.size} photos $where" },
            Icons.Outlined.Add, height = 52.dp, enabled = chosen.isNotEmpty()) {
            // pictures that weren't used are let go
            (mine + stills.orEmpty()).filter { it !in chosen }.forEach { File(it).delete() }
            if (atEnd && ending != null) ending(chosen, each) else onAdd(chosen, each)
        }
        if (atEnd && black != null) Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) {
            (mine + stills.orEmpty()).forEach { File(it).delete() }
            black(each)
        }, contentAlignment = Alignment.Center) { Text("Add black at the end", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.SemiBold)) }
    }
}

/**
 * Pictures of the service for the video: about a dozen spread over the whole OBS recording,
 * taken by the PC; without the PC, eight from the video on the phone.
 */
private suspend fun recordingStills(context: android.content.Context, r: Recording, obsFile: String?, video: String?): List<String> {
    val span = r.obsSpans().firstOrNull { it.file == obsFile }
    if (span != null && Director.link.value == LinkState.CONNECTED) {
        val len = span.toMs - span.fromMs
        val times = (1..12).map { len * it / 13 }
        val dir = File(context.cacheDir, "studio/frames")
        val (got, _) = Director.fetchFrames(span.file, times, 1920, dir)
        if (got.isNotEmpty()) return got.mapNotNull { f ->
            val out = PhoneVideos.workFile("photo-${ClipStore.newId()}.jpg")
            runCatching { withContext(Dispatchers.IO) { f.copyTo(out, overwrite = true); f.delete() }; out.path }.getOrNull()
        }
    }
    if (video == null) return emptyList()
    return withContext(Dispatchers.IO) {
        runCatching {
            val m = android.media.MediaMetadataRetriever()
            try {
                m.setDataSource(video)
                val len = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L
                (1..8).mapNotNull { i ->
                    val bmp = m.getFrameAtTime(len * i / 9 * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@mapNotNull null
                    val out = PhoneVideos.workFile("photo-${ClipStore.newId()}.jpg")
                    out.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                    out.path
                }
            } finally { m.release() }
        }.getOrDefault(emptyList())
    }
}

/**
 * [p] as the Photo sheet leaves it. One of a sound project's row keeps its way while it covers the picture (how photos follow
 * one another is set for all of them, on the Picture tab); in a corner or beside it is a photo like any other.
 */
internal fun changedPhoto(p: PhotoBlock, look: String, from: Long, to: Long, zoom: Boolean, fade: Boolean): PhotoBlock {
    val now = p.copy(look = look, fromMs = from, toMs = to, zoom = zoom)
    return when {
        !p.shot -> now.copy(fade = fade)
        look != "full" -> now.copy(fade = fade, shot = false, leadMs = 0, inMs = 0, outMs = 0, fx = 0f, fy = 0f)
        else -> now
    }
}

/** How a photo shows (P3): the look, when, a slow zoom and a fade. */
@Composable
internal fun PhotoSheet(p: PhotoBlock, title: String, total: Long, onDone: (PhotoBlock) -> Unit, onDismiss: () -> Unit) {
    var look by remember { mutableStateOf(p.look) }
    var from by remember { mutableLongStateOf(p.fromMs) }
    var to by remember { mutableLongStateOf(p.toMs) }
    var choose by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(p.zoom) }
    var fade by remember { mutableStateOf(p.fade) }
    MockSheet(onDismiss) {
        SheetTitle(title)
        // .looks: three little pictures; the chosen one has a blue edge and white words
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("full" to "Whole screen", "corner" to "In a corner", "beside" to "Beside the speaker").forEach { (id, label) ->
                val on = look == id
                Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(role = Role.RadioButton) { look = id }.semantics { selected = on },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LookPicture(id, p.path, Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(8.dp))
                        .border(2.dp, if (on) T.primary else Color.Transparent, RoundedCornerShape(8.dp)))
                    Text(label, style = Type.body.copy(fontSize = atLeast(12f), fontWeight = FontWeight.SemiBold, color = if (on) T.text else T.text2), maxLines = 1)
                }
            }
        }
        Lab("Shows")
        Seg(listOf("as" to "${(to - from + 500) / 1000} s from ${clipLength(from)}", "choose" to "Choose"), if (choose) "choose" else "as") { choose = it == "choose" }
        if (choose) {
            RangeSlider(value = from.toFloat()..to.toFloat(), onValueChange = { rg -> from = rg.start.toLong(); to = maxOf(rg.start.toLong() + 500, rg.endInclusive.toLong()) },
                valueRange = 0f..total.toFloat(), colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised))
            Text(clipLength(from) + " to " + clipLength(to), style = Type.meta)
        }
        ToggleRow("Slow zoom", "The photo drifts in a little while it shows", zoom) { zoom = it }
        if (p.shot && look == "full") Text("How one photo changes into the next is set for all of them, on the Picture tab.", style = Type.meta)
        else ToggleRow("Fade in and out", "Half a second each way", fade) { fade = it }
        MainButton("Done", Icons.Outlined.Check, height = 52.dp) {
            onDone(changedPhoto(p, look, from, to.coerceAtMost(total), zoom, fade))
        }
    }
}

/** A little picture of how a look places the photo. */
@Composable
private fun LookPicture(look: String, path: String, modifier: Modifier) {
    BoxWithConstraints(modifier.background(Brush.linearGradient(listOf(T.stillTop, T.stillBottom)))) {
        val w = maxWidth; val h = maxHeight
        if (look != "full") Box(Modifier.offset(x = if (look == "beside") w * 0.12f else w * 0.40f, y = h * 0.42f).size(w * 0.2f, h * 0.58f)
            .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)).background(T.stillSpeaker))
        when (look) {
            "full" -> PhotoThumb(path, Modifier.fillMaxSize())
            "beside" -> PhotoThumb(path, Modifier.offset(x = w * 0.52f, y = h * 0.1f).size(w * 0.42f, h * 0.8f).clip(RoundedCornerShape(4.dp)))
            else -> PhotoThumb(path, Modifier.offset(x = w * 0.6f, y = h * 0.08f).size(w * 0.34f, h * 0.4f).border(1.dp, Color.White, RoundedCornerShape(3.dp)).clip(RoundedCornerShape(3.dp)))
        }
    }
}
