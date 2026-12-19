package dev.sharptalons.obsdirector.ui

import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.LinkState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.transformer.Transformer
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SavedFiles
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/*
 * Clip Studio on a clip's extracted video (mock-ups C1–C6, D1–D11): the video is the top track;
 * Words puts a Title, a Lower third or a Text on it, each a block on the Words track. Save makes
 * a new video and puts it in place of the one on the phone; the plain video stays hidden so it
 * can start again. When the clip's sound changed since the video, a note at the top says how,
 * and offers to take the parts out, or fill in the missing seconds from the PC.
 */

/** The names typed in lower thirds, newest first, so next Sunday's is one tap. */
private object LowerNames {
    fun all(context: android.content.Context): List<String> =
        context.getSharedPreferences("studio", 0).getString("lowerNames", "")!!.split('\n').filter { it.isNotBlank() }
    fun keep(context: android.content.Context, name: String) {
        if (name.isBlank()) return
        val list = (listOf(name.trim()) + all(context).filterNot { it.equals(name.trim(), true) }).take(12)
        context.getSharedPreferences("studio", 0).edit().putString("lowerNames", list.joinToString("\n")).apply()
    }
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
@Composable
internal fun VideoStudio(r: Recording, c: Clip, v: PhoneVideo, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val inFile = remember(r, c, v.obsFile) { r.forObsFile(v.obsFile).clips.firstOrNull { it.id == c.id } ?: c }
    // the parts as they are now, worked out from the file once (off the main thread)
    val loaded by produceState<List<VideoPart>?>(null, v) { value = withContext(Dispatchers.IO) { VideoEdit.partsOf(v) } }
    val original = loaded ?: return Loading(onClose)
    var parts by remember(original) { mutableStateOf(original) }
    var base by remember(v) { mutableStateOf(v.base.ifEmpty { v.original.ifEmpty { v.path } }) }
    var words by remember(v) { mutableStateOf(v.words) }
    var photos by remember(v) { mutableStateOf(v.photos) }
    // the photo picked on the Photos track, its sheet, and the Add photos sheet (with the tab it opens on)
    var picked by remember { mutableStateOf<String?>(null) }
    var photoSheet by remember { mutableStateOf<PhotoBlock?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }
    var swapping by remember { mutableStateOf<String?>(null) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = swapping; swapping = null
        if (uri == null || id == null) return@rememberLauncherForActivityResult
        scope.launch { keepPhoto(context, uri)?.let { path -> photos = photos.map { if (it.id == id) it.copy(path = path) else it } } }
    }
    val change by produceState<VideoEdit.Change?>(null, parts, inFile) {
        value = withContext(Dispatchers.IO) { VideoEdit.change(v.copy(parts = parts), inFile, r, c) }
    }
    val sig = VideoEdit.sigOf(inFile)
    val total = parts.sumOf { it.lengthMs }.coerceAtLeast(1)
    var t by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var group by remember { mutableStateOf("Words") }
    var editing by remember { mutableStateOf<WordBlock?>(null) }
    var whatsIn by remember { mutableStateOf(false) }
    var askRemove by remember { mutableStateOf(false) }
    var askGrow by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var running by remember { mutableStateOf<Transformer?>(null) }
    var undo by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    LaunchedEffect(undo) { if (undo != null) { delay(6000); undo = null } }
    val changed = words != v.words || photos != v.photos || parts != original
    val removedNow = change?.removed.orEmpty()
    val showChange = change?.let { !it.none && v.keptAs != sig } == true

    // the preview: the video without words, words drawn over it at the playhead
    val mp = remember(base) { MediaPlayer() }
    var ready by remember(base) { mutableStateOf(false) }
    DisposableEffect(base) {
        if (ClipPlayer.playback.value.playing) ClipPlayer.stop()
        runCatching { mp.setDataSource(base); mp.setOnPreparedListener { ready = true; it.seekTo(t.toInt()) }; mp.setOnCompletionListener { playing = false }; mp.prepareAsync() }
        onDispose { runCatching { mp.release() } }
    }
    LaunchedEffect(playing, ready) {
        if (!ready) return@LaunchedEffect
        if (playing) { mp.start(); while (playing) { t = runCatching { mp.currentPosition.toLong() }.getOrDefault(t); delay(40) } } else runCatching { mp.pause() }
    }
    fun seek(to: Long) { t = to.coerceIn(0, total); if (ready) runCatching { mp.seekTo(t.toInt()) } }

    fun close() { running?.cancel(); onClose() }

    /** Makes the video and puts it in place of the one on the phone. */
    fun save(newParts: List<VideoPart> = parts, newWords: List<WordBlock> = words, newBase: String = base, keptAs: String = v.keptAs, done: String,
             newPhotos: List<PhotoBlock> = photos) {
        playing = false
        progress = 0
        scope.launch {
            // the plain video, kept out of sight the first time it changes
            val orig = v.original.ifEmpty {
                val f = PhoneVideos.workFile("original-" + File(v.path).name)
                withContext(Dispatchers.IO) { File(v.path).copyTo(f, overwrite = true) }
                f.path
            }
            val fixed = newParts.map { if (it.path == v.path) it.copy(path = orig) else it }
            val out = PhoneVideos.workFile("saving-" + File(v.path).name).apply { delete() }
            running = VideoEdit.render(context, fixed, newWords, v.quality == "720", out, progress = { progress = it }, photos = newPhotos, done = { err ->
                running = null
                if (err != null) { progress = null; Director.toast("Couldn't save the video ($err)."); return@render }
                scope.launch {
                    val len = VideoEdit.lengthOf(out.path)
                    withContext(Dispatchers.IO) { out.copyTo(File(v.path), overwrite = true); out.delete() }
                    SavedFiles.delete(context, v.savedUri)
                    val uri = SavedFiles.save(context, File(v.path), SavedFiles.VIDEOS, v.name.ifBlank { File(v.path).name }, "video/mp4")
                    val origParts = VideoEdit.partsOf(v.copy(parts = emptyList(), original = orig))
                    val isPlain = fixed == origParts
                    PhoneVideos.put(v.copy(original = orig, parts = if (isPlain) emptyList() else fixed, words = newWords, photos = newPhotos,
                        base = if (newBase == v.path) orig else newBase, keptAs = keptAs,
                        fromMs = inFile.startMs.takeIf { !isPlain || keptAs == sig } ?: v.fromMs, toMs = inFile.endMs.takeIf { !isPlain || keptAs == sig } ?: v.toMs,
                        skips = if (!isPlain || keptAs == sig) inFile.cleanSkips() else v.skips,
                        additions = VideoEdit.additions(newWords, fixed, origParts, newPhotos), bytes = File(v.path).length(), savedAt = System.currentTimeMillis(),
                        lengthMs = len, savedUri = uri?.toString() ?: ""))
                    progress = null
                    Director.toast(done)
                    onClose()
                }
            })
        }
    }

    /** Builds the video without words from [p], for the preview, then [then]. */
    fun rebase(p: List<VideoPart>, then: (String) -> Unit) {
        progress = 0
        val out = PhoneVideos.workFile("base-" + File(v.path).name).apply { delete() }
        running = VideoEdit.render(context, p, emptyList(), v.quality == "720", out, progress = { progress = it }) { err ->
            running = null; progress = null
            if (err != null) Director.toast("Couldn't put the video together ($err).") else then(out.path)
        }
    }

    Dialog(onDismissRequest = { if (changed) askDiscard = true else close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize()) {
                // the top: Close, the clip, ⋮ What's in this video, Save
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    StudioIcon(Icons.Outlined.Close, "Close Clip Studio") { if (changed) askDiscard = true else close() }
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                        Text("Clip Studio · the video", style = Type.meta.copy(color = T.text2), maxLines = 1)
                        Text(clipTitle(r, c), style = Type.cardTitle.copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    StudioIcon(Icons.Outlined.MoreVert, "What's in this video") { whatsIn = true }
                    PrimaryButton("Save", enabled = changed && progress == null) { save(done = "Video saved. It replaced the one on the phone.") }
                }
                // what changed in the sound, and what can be done
                if (showChange && progress == null) change?.let { ch -> ChangeNote(ch, VideoEdit.photosIn(photos, ch.removed).size, onRemove = { askRemove = true }, onGrow = { askGrow = true }) }
                progress?.let { p ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text("Saving the video · $p%", style = Type.body.copy(fontWeight = FontWeight.Medium))
                        LinearProgressIndicator(progress = { p / 100f }, Modifier.fillMaxWidth().padding(top = 6.dp), color = T.primary, trackColor = T.raised)
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // the picture, with the words showing now drawn over it
                    val sel = photos.firstOrNull { it.id == picked }
                    val placing = sel?.takeIf { it.look == "corner" && t >= it.fromMs && t < it.toMs }
                    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(Color.Black)
                        .clickable(role = Role.Button, onClickLabel = if (playing) "Pause" else "Play") { playing = !playing }
                        .pointerInput(placing?.id) {
                            // a corner photo picked and showing: drag it to a corner, pinch to change its size
                            val p0 = placing ?: return@pointerInput
                            var cur = p0; var pinch = 1f
                            detectTransformGestures { centroid, _, zoom, _ ->
                                pinch *= zoom
                                val sizes = listOf("s", "m", "l")
                                var i = sizes.indexOf(cur.size)
                                if (pinch > 1.25f && i < 2) { i++; pinch = 1f } else if (pinch < 0.8f && i > 0) { i--; pinch = 1f }
                                val corner = (if (centroid.y < size.height / 2) "t" else "b") + (if (centroid.x < size.width / 2) "l" else "r")
                                val next = cur.copy(corner = corner, size = sizes[i])
                                if (next != cur) { cur = next; photos = photos.map { if (it.id == next.id) next else it } }
                            }
                        }) {
                        val shift = maxWidth * (0.25f * VideoEdit.besideAmount(photos, t))
                        AndroidView(factory = { ctx ->
                            SurfaceView(ctx).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(h: SurfaceHolder) { runCatching { mp.setDisplay(h) } }
                                    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                                    override fun surfaceDestroyed(h: SurfaceHolder) { runCatching { mp.setDisplay(null) } }
                                })
                            }
                        }, update = { runCatching { mp.setDisplay(it.holder) } }, modifier = Modifier.fillMaxSize().offset(x = -shift))
                        val now = words.filter { t >= it.fromMs && t < it.toMs }
                        val nowPhotos = photos.filter { t >= it.fromMs && t < it.toMs }
                        Canvas(Modifier.fillMaxSize()) {
                            drawIntoCanvas { cv ->
                                VideoEdit.drawPhotos(cv.nativeCanvas, size.width.toInt(), size.height.toInt(), nowPhotos, t, lowerShowing = now.any { it.kind == "lower" })
                                VideoEdit.drawWords(cv.nativeCanvas, size.width.toInt(), size.height.toInt(), now)
                            }
                        }
                        if (!playing) Box(Modifier.align(Alignment.Center).size(56.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(32.dp)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StudioIcon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play") { playing = !playing }
                        Text(clipLength(t) + " / " + clipLength(total), style = Type.mono, modifier = Modifier.padding(start = 4.dp))
                    }
                    // the tracks: video, sound, words; a tap moves the playhead
                    Tracks(parts, words, photos, picked, total, t, if (showChange) removedNow else emptyList(), onSeek = { playing = false; seek(it) },
                        onWord = { editing = it }, onMove = { b -> words = words.map { if (it.id == b.id) b else it } },
                        onPhoto = { p -> if (picked == p.id) photoSheet = p else { picked = p.id; group = "Picture"; if (t < p.fromMs || t >= p.toMs) seek(p.fromMs) } },
                        onMovePhoto = { b -> photos = photos.map { if (it.id == b.id) b else it } })
                    if (placing != null) Text("Drag the photo to a corner, or pinch to change its size.", style = Type.small)
                }
                // the tool groups
                Column(Modifier.fillMaxWidth().background(T.surface).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.sunken).padding(4.dp)) {
                        listOf("Picture", "Sound", "Words").forEach { g ->
                            val on = g == group
                            Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(20.dp)).background(if (on) T.secondaryContainer else Color.Transparent)
                                .clickable(role = Role.Tab) { group = g }.semantics { selected = on }, contentAlignment = Alignment.Center) {
                                Text(g, style = Type.body.copy(fontWeight = FontWeight.Medium, color = if (on) T.onSecondaryContainer else T.text2), maxLines = 1)
                            }
                        }
                    }
                    val sel = photos.firstOrNull { it.id == picked }
                    if (sel != null && group == "Picture") PhotoBar(sel, onLook = { photoSheet = sel }, onChange = { swapping = sel.id; pickOne.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        onCopy = {
                            val d = sel.toMs - sel.fromMs
                            val at = minOf(sel.toMs, (total - d).coerceAtLeast(0))
                            val copy = sel.copy(id = ClipStore.newId(), fromMs = at, toMs = minOf(total, at + d))
                            photos = photos + copy; picked = copy.id
                        },
                        onDelete = { val before = photos; photos = photos.filterNot { it.id == sel.id }; picked = null; undo = "Photo deleted" to { photos = before } },
                        onSize = { sz -> photos = photos.map { if (it.id == sel.id) it.copy(size = sz) else it } },
                        onDone = { picked = null })
                    else Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (group) {
                            "Words" -> {
                                val at = t.coerceAtMost(total - 1000).coerceAtLeast(0)
                                ToolChip("Title", Icons.Outlined.Title) { editing = WordBlock(ClipStore.newId(), "title", "", fromMs = 0, toMs = minOf(total, 5000)) }
                                ToolChip("Lower third", Icons.Outlined.Subtitles) { editing = WordBlock(ClipStore.newId(), "lower", "", fromMs = at, toMs = minOf(total, at + 8000)) }
                                ToolChip("Text", Icons.Outlined.TextFields) { editing = WordBlock(ClipStore.newId(), "text", "", look = "plain", fromMs = at, toMs = minOf(total, at + 5000)) }
                            }
                            "Sound" -> {
                                ToolChip("Edit audio", Icons.Outlined.GraphicEq) { close(); ClipEditing.open(r, c) }
                            }
                            else -> {
                                ToolChip("Photo", Icons.Outlined.Image) { adding = "phone" }
                                ToolChip("From the recording", Icons.Outlined.PhotoCamera, wide = true) { adding = "recording" }
                                ToolChip("Start again", Icons.AutoMirrored.Outlined.Undo) { whatsIn = true }
                            }
                        }
                    }
                }
            }
            undo?.let { (text, action) ->
                Row(Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(T.inverseSurface)
                    .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text, style = Type.body.copy(color = T.inverseOnSurface), modifier = Modifier.weight(1f))
                    Text("Undo", style = Type.body.copy(color = T.inversePrimary, fontWeight = FontWeight.Bold),
                        modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { action(); undo = null }.padding(horizontal = 14.dp, vertical = 14.dp))
                }
            }
        }
    }
    BackHandler(enabled = progress != null) { running?.cancel(); progress = null }

    editing?.let { b ->
        WordSheet(b, total, isNew = words.none { it.id == b.id }, onDone = { nb ->
            if (nb.kind == "lower") LowerNames.keep(context, nb.text)
            words = if (words.any { it.id == nb.id }) words.map { if (it.id == nb.id) nb else it } else words + nb
            editing = null
        }, onDelete = {
            val before = words
            words = words.filterNot { it.id == b.id }
            undo = "${b.label} deleted" to { words = before }
            editing = null
        }, onDismiss = { editing = null })
    }
    adding?.let { tab ->
        AddPhotosSheet(r, v, tab, at = t.coerceIn(0, (total - 1000).coerceAtLeast(0)), onAdd = { paths, eachMs ->
            adding = null
            var at = t.coerceIn(0, (total - 1000).coerceAtLeast(0))
            val added = paths.mapNotNull { path ->
                if (at >= total - 300) return@mapNotNull null
                PhotoBlock(ClipStore.newId(), path, fromMs = at, toMs = minOf(total, at + eachMs)).also { at += eachMs }
            }
            if (added.size < paths.size) Director.toast("${paths.size - added.size} didn't fit before the end of the video.")
            photos = photos + added
            added.firstOrNull()?.let { picked = it.id; seek(it.fromMs) }
        }, onDismiss = { adding = null })
    }
    photoSheet?.let { p ->
        PhotoSheet(p, total, onDone = { np -> photos = photos.map { if (it.id == np.id) np else it }; photoSheet = null },
            onDelete = { val before = photos; photos = photos.filterNot { it.id == p.id }; picked = null; photoSheet = null; undo = "Photo deleted" to { photos = before } },
            onDismiss = { photoSheet = null })
    }
    if (whatsIn) WhatsInSheet(words, photos, parts, original, onEdit = { whatsIn = false; editing = it },
        onDelete = { b -> val before = words; words = words.filterNot { it.id == b.id }; undo = "${b.label} deleted" to { words = before } },
        onEditPhoto = { whatsIn = false; picked = it.id; group = "Picture"; photoSheet = it },
        onDeletePhoto = { b -> val before = photos; photos = photos.filterNot { it.id == b.id }; undo = "Photo deleted" to { photos = before } },
        onStartAgain = {
            whatsIn = false
            val plain = VideoEdit.partsOf(v.copy(parts = emptyList()))
            parts = plain; words = emptyList(); photos = emptyList(); picked = null; base = v.original.ifEmpty { v.path }
            Director.toast("Back to the extracted video. Save to keep it.")
        }, onDismiss = { whatsIn = false })
    if (askRemove) change?.let { ch ->
        val moved = words.filter { w -> ch.removed.any { (a, b) -> w.fromMs < b && w.toMs > a } }
        val lost = VideoEdit.photosIn(photos, ch.removed)
        var keep by remember(lost) { mutableStateOf(lost.map { it.id }.toSet()) }
        ConfirmSheet("Save with these parts removed?",
            "${secsText(ch.shrank)} leaves the video, in ${ch.removed.size} " + (if (ch.removed.size == 1) "part" else "parts") + ". " +
                (if (moved.isEmpty()) "Nothing you added sits in them." else moved.joinToString { it.label.lowercase() + " “" + it.text + "”" } + " will be moved or shortened to fit.") +
                " Everything after moves up to close the gap.",
            "Remove and save", onGo = {
                askRemove = false
                val np = VideoEdit.without(parts, ch.removed)
                val nw = VideoEdit.moveWords(words, parts, np)
                val keptPhotos = VideoEdit.movePhotos(photos, parts, np, keep)
                save(np, nw, newBase = base, keptAs = "", done = "Shorter video saved: ${secsText(ch.shrank)} removed.", newPhotos = keptPhotos)
            }, onDismiss = { askRemove = false }) {
            // a photo whose whole moment was cut out: move it to where the cut is, or leave it out
            lost.forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PhotoThumb(p.path, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
                    Column(Modifier.weight(1f)) {
                        Text("Photo · ${p.lookName}", style = Type.body.copy(fontWeight = FontWeight.Medium))
                        Text("Its part was cut out (${clipLength(p.fromMs)} – ${clipLength(p.toMs)})", style = Type.small)
                    }
                }
                Choices(listOf("move" to "Move it to the cut", "out" to "Leave it out"), if (p.id in keep) "move" else "out") {
                    keep = if (it == "move") keep + p.id else keep - p.id
                }
            }
        }
    }
    if (askGrow) change?.let { ch ->
        GrowSheet(ch, onFill = { still ->
            askGrow = false
            // only sound with no picture, and it's to be left out: nothing to fetch
            if (!still && ch.missing.isEmpty()) { PhoneVideos.put(v.copy(keptAs = sig)); Director.toast("The video stays as it is."); return@GrowSheet }
            progress = 0
            scope.launch {
                val np = VideoEdit.fillIn(context, v.copy(parts = parts), ch, r, c, still)
                PhoneVideos.quiet(v.key)
                if (np == null) { progress = null; return@launch }
                val nw = VideoEdit.moveWords(words, parts, np)
                val nph = VideoEdit.movePhotos(photos, parts, np, photos.map { it.id }.toSet())
                rebase(np) { b -> parts = np; base = b; save(np, nw, newBase = b, keptAs = if (still) "" else sig, done = "Missing parts filled in. The video was replaced.", newPhotos = nph) }
            }
        }, onLeave = {
            askGrow = false
            PhoneVideos.put(v.copy(keptAs = sig))
            Director.toast("The video stays as it is.")
        }, onDismiss = { askGrow = false })
    }
    if (askDiscard) ConfirmDelete("Leave without saving?", "What you added since the last save goes. The video on the phone stays as it was.",
        "Leave", onConfirm = { close() }, onDone = { askDiscard = false })
}

@Composable
private fun Loading(onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(T.ground), contentAlignment = Alignment.Center) { Text("Opening the video…", style = Type.body) }
    }
}

private fun secsText(ms: Long) = if (ms < 60_000) "${(ms + 500) / 1000} s" else "${ms / 60_000} min ${(ms / 1000) % 60} s"

@Composable
private fun StudioIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) { Icon(icon, null, tint = T.text) }
}

@Composable
private fun ToolChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, wide: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.width(if (wide) 148.dp else 96.dp).heightIn(min = 72.dp).clip(RoundedCornerShape(16.dp)).background(T.surfaceHigh).clickable(role = Role.Button, onClick = onClick)
        .padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = T.text, modifier = Modifier.size(22.dp))
        Text(label, style = Type.body.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
    }
}

/** The amber note at the top when the clip's sound changed (D2, D4, D7, D11). */
@Composable
private fun ChangeNote(ch: VideoEdit.Change, photosCut: Int, onRemove: () -> Unit, onGrow: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Tints.amber.bg).padding(14.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.WarningAmber, null, tint = Tints.amber.ink, modifier = Modifier.size(20.dp))
            Text("The sound changed since this video", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Tints.amber.ink))
        }
        val bits = buildList {
            if (ch.shrank > 0) add("${secsText(ch.shrank)} left the clip (hatched red below)")
            if (ch.missing.isNotEmpty()) add("${secsText(ch.missing.sumOf { it.second - it.first })} more that the PC has")
            if (ch.noPictureStart + ch.noPictureEnd > 0) add("${secsText(ch.noPictureStart + ch.noPictureEnd)} from when OBS wasn't recording")
            if (photosCut > 0) add(if (photosCut == 1) "a photo was in a part that was cut out" else "$photosCut photos were in parts that were cut out")
        }
        Text(bits.joinToString("; ") + ".", style = Type.meta.copy(color = Tints.amber.ink))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ch.shrank > 0) PrimaryButton("Save with these parts removed", onClick = onRemove)
            if (ch.grew > 0) PrimaryButton("Fill in or leave it…", onClick = onGrow)
        }
    }
}

/**
 * The tracks under the picture: the video (its parts: as extracted, filled in from the PC in
 * green, still pictures in grey; parts that left the sound hatched red), the sound, and the
 * words as blocks whose ends can be dragged.
 */
@Composable
private fun Tracks(parts: List<VideoPart>, words: List<WordBlock>, photos: List<PhotoBlock>, picked: String?, total: Long, t: Long, removed: List<Pair<Long, Long>>,
                   onSeek: (Long) -> Unit, onWord: (WordBlock) -> Unit, onMove: (WordBlock) -> Unit, onPhoto: (PhotoBlock) -> Unit, onMovePhoto: (PhotoBlock) -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().pointerInput(total) {
        detectTapGestures { o -> onSeek((o.x / size.width * total).toLong()) }
    }) {
        val w = maxWidth
        fun x(ms: Long) = w * (ms.toFloat() / total)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            TrackName("Video")
            Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(T.sunken)) {
                var at = 0L
                parts.forEach { p ->
                    val tone = when { p.still -> T.raised; parts.indexOf(p) > 0 && p.fileMs >= 0 && parts.first().path != p.path -> Tints.ok.bg; else -> Tints.blue.bg }
                    Box(Modifier.offset(x = x(at)).width(x(p.lengthMs)).fillMaxHeight().padding(horizontal = 1.dp).clip(RoundedCornerShape(6.dp)).background(tone))
                    at += p.lengthMs
                }
                removed.forEach { (a, b) -> Hatch(Modifier.offset(x = x(a)).width(maxOf(2.dp, x(b - a))).fillMaxHeight()) }
            }
            TrackName("Photos")
            Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(T.sunken)) {
                val msPerPx = total / with(density) { w.toPx() }
                photos.forEach { b ->
                    val on = b.id == picked
                    Box(Modifier.offset(x = x(b.fromMs)).width(maxOf(28.dp, x(b.toMs - b.fromMs))).fillMaxHeight().padding(vertical = 3.dp, horizontal = 1.dp)
                        .clip(RoundedCornerShape(6.dp)).then(if (on) Modifier.border(2.dp, T.primary, RoundedCornerShape(6.dp)) else Modifier)
                        .clickable(role = Role.Button, onClickLabel = if (on) "Change how it shows" else "Pick") { onPhoto(b) }
                        // drag the middle to move it
                        .pointerInput(b) {
                            var cur = b
                            detectHorizontalDragGestures { _, d ->
                                val len = cur.toMs - cur.fromMs
                                val from = (cur.fromMs + (d * msPerPx).toLong()).coerceIn(0, (total - len).coerceAtLeast(0))
                                cur = cur.copy(fromMs = from, toMs = from + len); onMovePhoto(cur)
                            }
                        }
                        .semantics { contentDescription = "Photo, ${b.lookName}, ${clipLength(b.fromMs)} to ${clipLength(b.toMs)}"; selected = on }) {
                        PhotoThumb(b.path, Modifier.fillMaxSize())
                        if (on) {
                            // its two ends: drag to choose how long it shows
                            Box(Modifier.align(Alignment.CenterStart).width(12.dp).fillMaxHeight().background(T.primary)
                                .pointerInput(b) { var cur = b; detectHorizontalDragGestures { _, d -> cur = cur.copy(fromMs = (cur.fromMs + (d * msPerPx).toLong()).coerceIn(0, cur.toMs - 500)); onMovePhoto(cur) } })
                            Box(Modifier.align(Alignment.CenterEnd).width(12.dp).fillMaxHeight().background(T.primary)
                                .pointerInput(b) { var cur = b; detectHorizontalDragGestures { _, d -> cur = cur.copy(toMs = (cur.toMs + (d * msPerPx).toLong()).coerceIn(cur.fromMs + 500, total)); onMovePhoto(cur) } })
                        }
                    }
                }
                if (photos.isEmpty()) Text("Photos go here, over the video", style = Type.small, modifier = Modifier.align(Alignment.Center))
            }
            TrackName("Sound")
            Box(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(8.dp)).background(Tints.teal.bg)) {
                removed.forEach { (a, b) -> Hatch(Modifier.offset(x = x(a)).width(maxOf(2.dp, x(b - a))).fillMaxHeight()) }
            }
            TrackName("Words")
            Box(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(8.dp)).background(T.sunken)) {
                words.forEach { b ->
                    val msPerPx = total / with(density) { w.toPx() }
                    Box(Modifier.offset(x = x(b.fromMs)).width(maxOf(24.dp, x(b.toMs - b.fromMs))).fillMaxHeight().padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Tints.purple.bg).clickable(role = Role.Button, onClickLabel = "Edit") { onWord(b) }
                        .semantics { contentDescription = "${b.label}: ${b.text}, ${clipLength(b.fromMs)} to ${clipLength(b.toMs)}" }) {
                        Text(b.text.ifBlank { b.label }, style = Type.label.copy(color = Tints.purple.ink, fontWeight = FontWeight.SemiBold), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 14.dp))
                        // its two ends: drag to choose when it shows
                        Box(Modifier.align(Alignment.CenterStart).width(12.dp).fillMaxHeight().background(Tints.purple.ink.copy(alpha = 0.5f))
                            .pointerInput(b) { var cur = b; detectHorizontalDragGestures { _, d -> cur = cur.copy(fromMs = (cur.fromMs + (d * msPerPx).toLong()).coerceIn(0, cur.toMs - 500)); onMove(cur) } })
                        Box(Modifier.align(Alignment.CenterEnd).width(12.dp).fillMaxHeight().background(Tints.purple.ink.copy(alpha = 0.5f))
                            .pointerInput(b) { var cur = b; detectHorizontalDragGestures { _, d -> cur = cur.copy(toMs = (cur.toMs + (d * msPerPx).toLong()).coerceIn(cur.fromMs + 500, total)); onMove(cur) } })
                    }
                }
                if (words.isEmpty()) Text("Words you add show here", style = Type.small, modifier = Modifier.align(Alignment.Center))
            }
        }
        // the playhead
        Box(Modifier.offset(x = x(t) - 1.dp).width(2.dp).height(266.dp).background(T.text))
    }
}

@Composable
private fun TrackName(text: String) = Text(text, style = Type.label.copy(color = T.text2, fontWeight = FontWeight.SemiBold))

/** Red stripes over a part that left the sound. */
@Composable
private fun Hatch(modifier: Modifier) {
    Canvas(modifier.background(Tints.rec.bg.copy(alpha = 0.7f))) {
        val step = 10.dp.toPx()
        var x = -size.height
        while (x < size.width) {
            drawLine(Tints.rec.ink, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 2.dp.toPx())
            x += step
        }
    }
}

/** Title, Lower third or Text (C2): the words, a look, and when it shows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WordSheet(b: WordBlock, total: Long, isNew: Boolean, onDone: (WordBlock) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(b.text) }
    var line2 by remember { mutableStateOf(b.line2) }
    var look by remember { mutableStateOf(b.look) }
    var from by remember { mutableLongStateOf(b.fromMs) }
    var to by remember { mutableLongStateOf(b.toMs) }
    val first = minOf(total, if (b.kind == "title") 5000L else 8000L)
    var shows by remember { mutableStateOf(when { from == 0L && to >= total -> "Whole clip"; from == 0L && to == first -> "First ${first / 1000} s"; else -> "Choose" }) }
    val names = remember { LowerNames.all(context) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(b.label, style = Type.cardTitle.copy(fontSize = 22.sp), modifier = Modifier.semantics { heading() })
            val colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.outline, focusedTextColor = T.text, unfocusedTextColor = T.text)
            OutlinedTextField(text, { text = it.take(80) }, label = { Text(if (b.kind == "lower") "Name" else "Words") }, singleLine = true, colors = colors,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth())
            if (b.kind == "lower") {
                if (names.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { n -> FilterChipM(n, n == text) { text = n } }
                }
                OutlinedTextField(line2, { line2 = it.take(80) }, label = { Text("Second line (optional)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
            }
            Text("Look", style = Type.body.copy(fontWeight = FontWeight.Medium))
            Choices(listOf("blue" to "Church blue", "white" to "White", "plain" to "Plain text"), look) { look = it }
            Text("Shows for", style = Type.body.copy(fontWeight = FontWeight.Medium))
            Choices(listOf("First ${first / 1000} s" to "First ${first / 1000} s", "Whole clip" to "Whole clip", "Choose" to "Choose"), shows) {
                shows = it
                when (it) { "Whole clip" -> { from = 0; to = total }; "Choose" -> {}; else -> { from = 0; to = first } }
            }
            if (shows == "Choose") {
                RangeSlider(value = from.toFloat()..to.toFloat(), onValueChange = { r -> from = r.start.toLong(); to = maxOf(r.start.toLong() + 500, r.endInclusive.toLong()) },
                    valueRange = 0f..total.toFloat(), colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised))
                Text(clipLength(from) + " to " + clipLength(to), style = Type.meta)
            }
            PrimaryButton(if (isNew) "Add" else "Done", modifier = Modifier.fillMaxWidth(), enabled = text.isNotBlank(), height = 56.dp) {
                onDone(b.copy(text = text.trim(), line2 = line2.trim(), look = look, fromMs = from, toMs = to.coerceAtMost(total)))
            }
            if (!isNew) DangerLink("Delete ${b.label.lowercase()}", onDelete)
        }
    }
}

@Composable
private fun Choices(options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { i, (id, label) ->
            val on = id == current
            val shape = RoundedCornerShape(if (i == 0) 20.dp else 6.dp, if (i == options.lastIndex) 20.dp else 6.dp, if (i == options.lastIndex) 20.dp else 6.dp, if (i == 0) 20.dp else 6.dp)
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).background(if (on) T.secondaryContainer else T.surfaceHigh)
                .clickable(role = Role.RadioButton) { onPick(id) }.semantics { selected = on }, contentAlignment = Alignment.Center) {
                Text(label, style = Type.body.copy(fontWeight = FontWeight.Medium, color = if (on) T.onSecondaryContainer else T.text2), maxLines = 1)
            }
        }
    }
}

/** What's in this video (C5): every addition with Edit and Delete, and Start again from the extracted video. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhatsInSheet(words: List<WordBlock>, photos: List<PhotoBlock>, parts: List<VideoPart>, original: List<VideoPart>, onEdit: (WordBlock) -> Unit, onDelete: (WordBlock) -> Unit,
                         onEditPhoto: (PhotoBlock) -> Unit, onDeletePhoto: (PhotoBlock) -> Unit, onStartAgain: () -> Unit, onDismiss: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("What's in this video", style = Type.cardTitle.copy(fontSize = 22.sp), modifier = Modifier.semantics { heading() })
            val other = VideoEdit.additions(emptyList(), parts, original)
            if (words.isEmpty() && photos.isEmpty() && other.isEmpty()) Text("Nothing added yet: it's the video as the PC extracted it.", style = Type.support)
            words.sortedBy { it.fromMs }.forEach { b ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.surfaceHigh).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b.label + " · " + b.text, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(clipLength(b.fromMs) + " – " + clipLength(b.toMs), style = Type.small)
                    }
                    StudioIcon(Icons.Outlined.Edit, "Edit ${b.label}") { onEdit(b) }
                    StudioIcon(Icons.Outlined.Delete, "Delete ${b.label}") { onDelete(b) }
                }
            }
            photos.sortedBy { it.fromMs }.forEachIndexed { i, b ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.surfaceHigh).padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PhotoThumb(b.path, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                    Column(Modifier.weight(1f)) {
                        Text("Photo ${i + 1} · ${b.lookName}", style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(clipLength(b.fromMs) + " – " + clipLength(b.toMs) + listOfNotNull(if (b.zoom) "slow zoom" else null, if (b.fade) "fade" else null)
                            .joinToString(", ").let { if (it.isEmpty()) "" else " · $it" }, style = Type.small)
                    }
                    StudioIcon(Icons.Outlined.Edit, "Edit photo ${i + 1}") { onEditPhoto(b) }
                    StudioIcon(Icons.Outlined.Delete, "Delete photo ${i + 1}") { onDeletePhoto(b) }
                }
            }
            other.forEach { Text("· " + it.replaceFirstChar { ch -> ch.uppercaseChar() }, style = Type.body) }
            Spacer(Modifier.height(6.dp))
            if (!sure) OutlineButton("Start again from the extracted video", Icons.AutoMirrored.Outlined.Undo, Modifier.fillMaxWidth()) { sure = true }
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Everything above goes at once. The video goes back to how the PC extracted it when you save.", style = Type.support)
                PrimaryButton("Start again", modifier = Modifier.fillMaxWidth(), onClick = onStartAgain)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfirmSheet(title: String, body: String, button: String, onGo: () -> Unit, onDismiss: () -> Unit, extra: @Composable () -> Unit = {}) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = Type.cardTitle.copy(fontSize = 22.sp), modifier = Modifier.semantics { heading() })
            Text(body, style = Type.support)
            extra()
            PrimaryButton(button, Icons.Outlined.ContentCut, Modifier.fillMaxWidth(), height = 56.dp, onClick = onGo)
        }
    }
}

/** The sound grew (D8, D11): fill in the missing parts from the PC, or leave it; where OBS wasn't recording, a still picture or leave that part out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GrowSheet(ch: VideoEdit.Change, onFill: (Boolean) -> Unit, onLeave: () -> Unit, onDismiss: () -> Unit) {
    var still by remember { mutableStateOf(true) }
    val noPicture = ch.noPictureStart + ch.noPictureEnd
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("The sound is ${secsText(ch.grew)} longer", style = Type.cardTitle.copy(fontSize = 22.sp), modifier = Modifier.semantics { heading() })
            if (ch.missing.isNotEmpty()) Text("Fill in the missing parts gets just those ${secsText(ch.missing.sumOf { it.second - it.first })} from the PC and stitches them in, " +
                "so what you added stays over the same picture.", style = Type.support)
            if (noPicture > 0) {
                Text("OBS wasn't recording for ${secsText(noPicture)} of it, so the PC has no picture for that part either.", style = Type.support)
                Choices(listOf("still" to "Show a still picture", "out" to "Leave that part out"), if (still) "still" else "out") { still = it == "still" }
            }
            PrimaryButton("Fill in the missing parts", modifier = Modifier.fillMaxWidth(), height = 56.dp) { onFill(still) }
            OutlineButton("Leave it as it is", modifier = Modifier.fillMaxWidth()) { onLeave() }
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

/** The bar for the photo picked on the track (P4, P5): Look, Change, Copy, Delete, and its size when it's in a corner. */
@Composable
private fun PhotoBar(p: PhotoBlock, onLook: () -> Unit, onChange: () -> Unit, onCopy: () -> Unit, onDelete: () -> Unit, onSize: (String) -> Unit, onDone: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Photo · ${p.lookName}", style = Type.body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
            Text("Done", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 12.dp, vertical = 14.dp))
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolChip("Look", Icons.Outlined.PictureInPicture) { onLook() }
            ToolChip("Change", Icons.Outlined.SwapHoriz) { onChange() }
            ToolChip("Copy", Icons.Outlined.ContentCopy) { onCopy() }
            ToolChip("Delete", Icons.Outlined.Delete) { onDelete() }
        }
        if (p.look == "corner") Choices(listOf("s" to "Small", "m" to "Medium", "l" to "Large"), p.size, onSize)
    }
}

/** Add photos (P2): from this phone, or pictures of the service from the recording; tapped in order, one after another. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddPhotosSheet(r: Recording, v: PhoneVideo, startTab: String, at: Long, onAdd: (List<String>, Long) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(startTab) }
    var mine by remember { mutableStateOf<List<String>>(emptyList()) }
    var stills by remember { mutableStateOf<List<String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<List<String>>(emptyList()) }
    var each by remember { mutableLongStateOf(5000L) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        loading = true
        scope.launch {
            val got = uris.mapNotNull { keepPhoto(context, it) }
            mine = mine + got; chosen = chosen + got; loading = false
        }
    }
    LaunchedEffect(tab) {
        if (tab != "recording" || stills != null) return@LaunchedEffect
        loading = true
        stills = recordingStills(context, r, v)
        loading = false
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Add photos", style = Type.cardTitle.copy(fontSize = 22.sp), modifier = Modifier.semantics { heading() })
            Choices(listOf("phone" to "This phone", "recording" to "From the recording"), tab) { tab = it }
            val list = if (tab == "phone") mine else stills.orEmpty()
            if (tab == "phone") OutlineButton("Choose from this phone", Icons.Outlined.Image, Modifier.fillMaxWidth()) {
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            if (loading) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = T.primary, strokeWidth = 2.dp)
                Text(if (tab == "phone") "Getting your photos…" else "Taking pictures from the recording…", style = Type.support)
            }
            if (tab == "recording" && !loading && list.isEmpty()) Text("No pictures came. Connect to the PC to take them from the recording.", style = Type.support)
            list.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { path ->
                        val n = chosen.indexOf(path)
                        Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                            .then(if (n >= 0) Modifier.border(3.dp, T.primary, RoundedCornerShape(10.dp)) else Modifier)
                            .clickable(role = Role.Checkbox) { chosen = if (n >= 0) chosen - path else chosen + path }
                            .semantics { selected = n >= 0; contentDescription = if (n >= 0) "Photo, number ${n + 1}" else "Photo" }) {
                            PhotoThumb(path, Modifier.fillMaxSize())
                            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).clip(CircleShape)
                                .background(if (n >= 0) T.primary else Color.Black.copy(alpha = 0.35f)).border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                                contentAlignment = Alignment.Center) {
                                if (n >= 0) Text("${n + 1}", style = Type.label.copy(color = T.onPrimary, fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Text("Each one shows for", style = Type.body.copy(fontWeight = FontWeight.Medium))
            Choices(listOf("3000" to "3 s", "5000" to "5 s", "8000" to "8 s", "10000" to "10 s"), each.toString()) { each = it.toLong() }
            PrimaryButton(when (chosen.size) { 0 -> "Choose a photo"; 1 -> "Add 1 photo at ${clipLength(at)}"; else -> "Add ${chosen.size} photos at ${clipLength(at)}" },
                Icons.Outlined.Add, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty(), height = 56.dp) {
                // pictures that weren't used are let go
                (mine + stills.orEmpty()).filter { it !in chosen }.forEach { File(it).delete() }
                onAdd(chosen, each)
            }
        }
    }
}

/**
 * Pictures of the service for the video: about a dozen spread over the whole OBS recording,
 * taken by the PC; without the PC, eight from the video on the phone.
 */
private suspend fun recordingStills(context: android.content.Context, r: Recording, v: PhoneVideo): List<String> {
    val span = r.obsSpans().firstOrNull { it.file == v.obsFile }
    if (span != null && Director.link.value == LinkState.CONNECTED) {
        val len = span.toMs - span.fromMs
        val times = (1..12).map { len * it / 13 }
        val dir = File(context.cacheDir, "studio/frames")
        val (got, _) = Director.fetchFrames(v.obsFile, times, 1920, dir)
        if (got.isNotEmpty()) return got.mapNotNull { f ->
            val out = PhoneVideos.workFile("photo-${ClipStore.newId()}.jpg")
            runCatching { withContext(Dispatchers.IO) { f.copyTo(out, overwrite = true); f.delete() }; out.path }.getOrNull()
        }
    }
    return withContext(Dispatchers.IO) {
        runCatching {
            val m = android.media.MediaMetadataRetriever()
            try {
                m.setDataSource(v.original.ifEmpty { v.path })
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

/** How a photo shows (P3): the look, when, a slow zoom and a fade. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoSheet(p: PhotoBlock, total: Long, onDone: (PhotoBlock) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var look by remember { mutableStateOf(p.look) }
    var from by remember { mutableLongStateOf(p.fromMs) }
    var to by remember { mutableLongStateOf(p.toMs) }
    var choose by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(p.zoom) }
    var fade by remember { mutableStateOf(p.fade) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Photo", style = Type.cardTitle.copy(fontSize = 22.sp), modifier = Modifier.semantics { heading() })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("full" to "Whole screen", "corner" to "In a corner", "beside" to "Beside the speaker").forEach { (id, label) ->
                    val on = look == id
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton) { look = id }.semantics { selected = on }.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LookPicture(id, p.path, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))
                            .border(2.dp, if (on) T.primary else Color.Transparent, RoundedCornerShape(8.dp)))
                        Text(label, style = Type.label.copy(fontWeight = FontWeight.SemiBold, color = if (on) T.text else T.text2), maxLines = 2)
                    }
                }
            }
            Text("Shows", style = Type.body.copy(fontWeight = FontWeight.Medium))
            Choices(listOf("as" to "${(to - from + 500) / 1000} s from ${clipLength(from)}", "choose" to "Choose"), if (choose) "choose" else "as") { choose = it == "choose" }
            if (choose) {
                RangeSlider(value = from.toFloat()..to.toFloat(), onValueChange = { rg -> from = rg.start.toLong(); to = maxOf(rg.start.toLong() + 500, rg.endInclusive.toLong()) },
                    valueRange = 0f..total.toFloat(), colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised))
                Text(clipLength(from) + " to " + clipLength(to), style = Type.meta)
            }
            SheetSwitch("Slow zoom", "The photo drifts in a little while it shows", zoom) { zoom = it }
            SheetSwitch("Fade in and out", "Half a second each way", fade) { fade = it }
            PrimaryButton("Done", Icons.Outlined.Check, Modifier.fillMaxWidth(), height = 56.dp) {
                onDone(p.copy(look = look, fromMs = from, toMs = to.coerceAtMost(total), zoom = zoom, fade = fade))
            }
            DangerLink("Delete photo", onDelete)
        }
    }
}

@Composable
private fun SheetSwitch(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Switch) { onChange(!on) }.semantics(mergeDescendants = true) { selected = on },
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body.copy(fontWeight = FontWeight.Medium))
            Text(sub, style = Type.small)
        }
        androidx.compose.material3.Switch(on, null, colors = switchColors(), thumbContent = { SwitchCheck(on) })
    }
}

/** A little picture of how a look places the photo. */
@Composable
private fun LookPicture(look: String, path: String, modifier: Modifier) {
    BoxWithConstraints(modifier.background(Brush.linearGradient(listOf(Color(0xFF55627C), Color(0xFF1C2433))))) {
        val w = maxWidth; val h = maxHeight
        if (look != "full") Box(Modifier.offset(x = if (look == "beside") w * 0.12f else w * 0.40f, y = h * 0.42f).size(w * 0.2f, h * 0.58f)
            .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)).background(Color(0xFF2A3242)))
        when (look) {
            "full" -> PhotoThumb(path, Modifier.fillMaxSize())
            "beside" -> PhotoThumb(path, Modifier.offset(x = w * 0.52f, y = h * 0.1f).size(w * 0.42f, h * 0.8f).clip(RoundedCornerShape(4.dp)))
            else -> PhotoThumb(path, Modifier.offset(x = w * 0.6f, y = h * 0.08f).size(w * 0.34f, h * 0.4f).border(1.dp, Color.White, RoundedCornerShape(3.dp)).clip(RoundedCornerShape(3.dp)))
        }
    }
}
