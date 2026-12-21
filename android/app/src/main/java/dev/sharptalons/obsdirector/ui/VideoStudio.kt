package dev.sharptalons.obsdirector.ui

import androidx.core.content.edit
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Movie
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
        context.getSharedPreferences("studio", 0).edit { putString("lowerNames", list.joinToString("\n")) }
    }
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
@Composable
internal fun VideoStudio(r: Recording, c: Clip, v: PhoneVideo, fixNow: Boolean = false, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val inFile = remember(r, c, v.obsFile) { r.forObsFile(v.obsFile).clips.firstOrNull { it.id == c.id } ?: c }
    // the parts as they are now, worked out from the file once (off the main thread)
    val loaded by produceState<List<VideoPart>?>(null, v) { value = withContext(Dispatchers.IO) { VideoEdit.partsOf(v) } }
    val original = loaded ?: return Loading(onClose)
    var parts by remember(original) { mutableStateOf(original) }
    // the real sound of the parts, every 10 ms, along the whole timeline: worked out once per file and kept
    var peaks by remember { mutableStateOf(FloatArray(0)) }
    LaunchedEffect(parts) {
        peaks = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val out = ArrayList<Float>()
            parts.forEach { p ->
                val bins = (p.lengthMs / 10).toInt()
                val file = java.io.File(p.path)
                val src = if (p.still || !file.exists()) FloatArray(0) else dev.sharptalons.obsdirector.audio.PeaksCache.peaks(context, file, parts.filter { it.path == p.path && !it.still }.maxOf { it.toMs })
                for (i in 0 until bins) out += src.getOrElse((p.fromMs / 10).toInt() + i) { 0f }
            }
            out.toFloatArray()
        }
    }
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
    // opened from the clip's amber line: go straight to updating the video
    var fixAsked by remember { mutableStateOf(false) }
    LaunchedEffect(change, showChange) {
        val ch = change ?: return@LaunchedEffect
        if (!fixNow || fixAsked || !showChange) return@LaunchedEffect
        fixAsked = true
        if (ch.shrank > 0) askRemove = true else if (ch.grew > 0) askGrow = true
    }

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
                // the top (mock-ups P1, C1): Close, "Clip Studio · Clip 6" over the clip's name, ⋮ What's in this video, Save
                Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StudioIcon(Icons.Outlined.Close, "Close Clip Studio") { if (changed) askDiscard = true else close() }
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                        Text("Clip Studio · " + (if (c.number > 0) "Clip ${c.number}" else "the video"), style = Type.small.copy(color = T.text2), maxLines = 1)
                        Text(c.note.ifBlank { clipTitle(r, c) }, style = Type.body.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    StudioIcon(Icons.Outlined.MoreVert, "What's in this video") { whatsIn = true }
                    Box(Modifier.height(44.dp).clip(RoundedCornerShape(20.dp)).background(T.primary)
                        .clickable(role = Role.Button, enabled = progress == null) {
                            if (changed) save(done = "Video saved. It replaced the one on the phone.") else Director.toast("Nothing has changed yet.")
                        }.padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                        Text("Save", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimary))
                    }
                }
                // what changed in the sound (D2, D4, P6)
                if (showChange && progress == null) change?.let { ch -> ChangeNote(ch, VideoEdit.photosIn(photos, ch.removed).size) }
                progress?.let { p ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text("Saving the video · $p%", style = Type.body.copy(fontWeight = FontWeight.Medium))
                        LinearProgressIndicator(progress = { p / 100f }, Modifier.fillMaxWidth().padding(top = 6.dp), color = T.primary, trackColor = T.raised)
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    // the picture, with the photos and words showing now drawn over it
                    val sel = photos.firstOrNull { it.id == picked }
                    val placing = sel?.takeIf { it.look == "corner" && t >= it.fromMs && t < it.toMs }
                    Box(Modifier.fillMaxWidth().background(Color(0xFF0B0B0D)).padding(vertical = 10.dp)) {
                        BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black)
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
                            if (placing != null) Corners(placing)
                            if (!playing) Box(Modifier.align(Alignment.Center).size(56.dp).clip(CircleShape).background(Color(0xCC14161A)),
                                contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(32.dp)) }
                        }
                    }
                    // the time, the ruler and the tracks; a tap moves the line
                    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(shortTime(t), style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
                            Text("/ " + shortTime(total) + if (showChange && removedNow.isNotEmpty()) " → " + shortTime(total - removedNow.sumOf { it.second - it.first }) else "",
                                style = Type.bodyLarge.copy(color = T.muted, fontFeatureSettings = "tnum"))
                        }
                        Tracks(parts, words, photos, picked, total, t, if (showChange) removedNow else emptyList(), r.envelope, inFile.startMs, peaks,
                            onSeek = { playing = false; picked = null; seek(it) },
                            onWord = { editing = it }, onMove = { b -> words = words.map { if (it.id == b.id) b else it } },
                            onPhoto = { p -> if (picked == p.id) photoSheet = p else { picked = p.id; group = "Picture"; if (t < p.fromMs || t >= p.toMs) seek(p.fromMs) } },
                            onMovePhoto = { b -> photos = photos.map { if (it.id == b.id) b else it } })
                    }
                    // a corner photo picked (P5): where it is, and its size
                    if (sel != null && sel.look == "corner") {
                        Text("Corner · " + mapOf("s" to "Small", "m" to "Medium", "l" to "Large")[sel.size] + " · " +
                            mapOf("tl" to "top left", "tr" to "top right", "bl" to "bottom left", "br" to "bottom right")[sel.corner],
                            style = Type.small, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("s" to "Small", "m" to "Medium", "l" to "Large").forEach { (id, label) ->
                                val on = sel.size == id
                                Box(Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(if (on) T.primary else T.raised)
                                    .clickable(role = Role.RadioButton) { photos = photos.map { if (it.id == sel.id) it.copy(size = id) else it } }
                                    .semantics { selected = on }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                    Text(label, style = Type.meta.copy(fontWeight = FontWeight.SemiBold, color = if (on) T.onPrimary else T.text))
                                }
                            }
                        }
                    }
                }
                if (showChange && progress == null && change?.shrank?.let { it > 0 } == true) {
                    // parts left the sound (D4): one button, instead of the tools
                    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        BigButton("Save with these parts removed", Icons.Outlined.ContentCut) { askRemove = true }
                        Text("Play first to hear and see it without them", style = Type.small.copy(color = T.text2))
                    }
                } else if (showChange && progress == null && change?.grew?.let { it > 0 } == true) {
                    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
                        BigButton("Fill in or leave it…", Icons.Outlined.Laptop) { askGrow = true }
                    }
                } else {
                    // the bar of tools for the group (or for the photo picked), then the three groups
                    val sel = photos.firstOrNull { it.id == picked }
                    Row(Modifier.fillMaxWidth().background(T.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (sel != null && group == "Picture") {
                            Tool("Look", Icons.Outlined.PictureInPicture, on = sel.look == "corner" && t >= sel.fromMs && t < sel.toMs) { photoSheet = sel }
                            Tool("Change", Icons.Outlined.SwapHoriz) { swapping = sel.id; pickOne.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            Tool(null, Icons.Outlined.ContentCopy, label = "Copy") {
                                val d = sel.toMs - sel.fromMs
                                val at = minOf(sel.toMs, (total - d).coerceAtLeast(0))
                                val copy = sel.copy(id = ClipStore.newId(), fromMs = at, toMs = minOf(total, at + d))
                                photos = photos + copy; picked = copy.id
                            }
                            Tool(null, Icons.Outlined.Delete, label = "Delete", ink = T.negative) {
                                val before = photos; photos = photos.filterNot { it.id == sel.id }; picked = null; undo = "Photo deleted" to { photos = before }
                            }
                        } else when (group) {
                            "Words" -> {
                                val at = t.coerceAtMost(total - 1000).coerceAtLeast(0)
                                Tool("Title", Icons.Outlined.TextFields) { editing = WordBlock(ClipStore.newId(), "title", "", fromMs = 0, toMs = minOf(total, 5000)) }
                                Tool("Lower third", Icons.AutoMirrored.Outlined.List, on = true, tone = Level.words) { editing = WordBlock(ClipStore.newId(), "lower", "", fromMs = at, toMs = minOf(total, at + 8000)) }
                                Tool("Text", Icons.Outlined.Edit) { editing = WordBlock(ClipStore.newId(), "text", "", look = "plain", fromMs = at, toMs = minOf(total, at + 5000)) }
                            }
                            "Sound" -> Tool("Edit audio", Icons.Outlined.GraphicEq, on = true, tone = Level.clip) { close(); ClipEditing.open(r, c) }
                            else -> {
                                Tool("Photo", Icons.Outlined.Image, on = true, tone = Level.video) { adding = "phone" }
                                Tool("From the recording", Icons.Outlined.PhotoCamera) { adding = "recording" }
                                Tool("Start again", Icons.Outlined.RestartAlt) { whatsIn = true }
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(T.border))
                    Row(Modifier.fillMaxWidth().background(T.surface).padding(start = 8.dp, end = 8.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(Triple("Picture", Icons.Outlined.Movie, "Picture"), Triple("Sound", Icons.Outlined.MusicNote, "Sound"), Triple("Words", Icons.Outlined.TextFields, "Words"))
                            .forEach { (g, icon, label) ->
                                val on = g == group
                                val lv = when (g) { "Picture" -> Level.video; "Sound" -> Level.clip; else -> Level.words }
                                Column(Modifier.weight(1f).clickable(role = Role.Tab) { group = g; if (g != "Picture") picked = null }.semantics { selected = on }
                                    .padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.size(56.dp, 32.dp).clip(RoundedCornerShape(16.dp)).background(if (on) lv.bg else Color.Transparent),
                                        contentAlignment = Alignment.Center) { Icon(icon, null, tint = if (on) lv.ink else T.text2, modifier = Modifier.size(24.dp)) }
                                    Text(label, style = Type.label.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) T.text else T.text2))
                                }
                            }
                    }
                }
            }
            undo?.let { (text, action) ->
                Row(Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(T.inverseSurface)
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
        PhotoSheet(p, "Photo ${photos.sortedBy { it.fromMs }.indexOfFirst { it.id == p.id } + 1}", total,
            onDone = { np -> photos = photos.map { if (it.id == np.id) np else it }; photoSheet = null },
            onDismiss = { photoSheet = null })
    }
    if (whatsIn) WhatsInSheet(words, photos, parts, original, total, onEdit = { whatsIn = false; editing = it },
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
        val lost = VideoEdit.photosIn(photos, ch.removed)
        var keep by remember(lost) { mutableStateOf(lost.map { it.id }.toSet()) }
        RemoveSheet(ch, total, words, photos, lost, keep, onKeep = { id, k -> keep = if (k) keep + id else keep - id }, onGo = {
            askRemove = false
            val np = VideoEdit.without(parts, ch.removed)
            val nw = VideoEdit.moveWords(words, parts, np)
            val keptPhotos = VideoEdit.movePhotos(photos, parts, np, keep)
            save(np, nw, newBase = base, keptAs = "", done = "Shorter video saved: ${secsText(ch.shrank)} removed.", newPhotos = keptPhotos)
        }, onDismiss = { askRemove = false })
    }
    if (askGrow) change?.let { ch ->
        GrowSheet(ch, total, onFill = { still ->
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

/** A tool in the bar above the groups (mock-ups P1, P4, C1): an icon and a word, or an icon alone; [on] for the one most used. */
@Composable
private fun Tool(text: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String = text ?: "", on: Boolean = false, ink: Color = T.text, tone: Tint? = null, onClick: () -> Unit) {
    Row(Modifier.height(40.dp).clip(RoundedCornerShape(12.dp)).background(if (on) (tone?.bg ?: T.primaryContainer) else T.surfaceHigh).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }.padding(horizontal = if (text == null) 11.dp else 14.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val c = if (on) (tone?.ink ?: T.onPrimaryContainer) else ink
        Icon(icon, null, tint = c, modifier = Modifier.size(18.dp))
        if (text != null) Text(text, style = Type.body.copy(fontWeight = FontWeight.Medium, color = c), maxLines = 1)
    }
}

/** The big blue button at the foot of a screen (D4, D8). */
@Composable
private fun BigButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(20.dp)).background(T.primary).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Icon(icon, null, tint = T.onPrimary, modifier = Modifier.size(24.dp))
        Text(text, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary))
    }
}

/** While a corner photo is placed (P5): the corners it can go to, dashed, and a frame round it. */
@Composable
private fun Corners(p: PhotoBlock) {
    val blue = T.primary
    Canvas(Modifier.fillMaxSize()) {
        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        val bw = 26.dp.toPx(); val bh = 20.dp.toPx()
        listOf("tl", "tr", "bl", "br").filter { it != p.corner }.forEach { k ->
            val x = if (k[1] == 'l') size.width * 0.05f else size.width * 0.95f - bw
            val y = if (k[0] == 't') size.height * 0.07f else size.height * 0.70f - bh
            drawRoundRect(blue.copy(alpha = 0.7f), Offset(x, y), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), pathEffect = dash))
        }
        val bmp = VideoEdit.photoBitmap(p.path)
        val r = VideoEdit.cornerRect(p, size.width.toInt(), size.height.toInt(), bmp?.width ?: 4, bmp?.height ?: 3, false)
        val o = 4.dp.toPx()
        drawRect(blue, Offset(r.left - o, r.top - o), androidx.compose.ui.geometry.Size(r.width() + 2 * o, r.height() + 2 * o),
            style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), pathEffect = dash))
        listOf(Offset(r.left - o, r.bottom + o), Offset(r.right + o, r.bottom + o)).forEach { c ->
            drawCircle(Color(0xFF0B0B0D), 9.dp.toPx(), c); drawCircle(blue, 7.dp.toPx(), c)
        }
    }
}

/** The amber note under the top when the clip's sound changed (D2, D4, D7, D11, P6). */
@Composable
private fun ChangeNote(ch: VideoEdit.Change, photosCut: Int) {
    Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tints.amber.bg)
        .padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (ch.shrank > 0) Icons.Outlined.ContentCut else Icons.Outlined.WarningAmber, null, tint = Tints.amber.ink, modifier = Modifier.size(20.dp))
        Column {
            val parts = ch.removed.size
            Text(if (ch.shrank > 0) (if (parts == 1) "A part left the sound" else "$parts parts left the sound") else "The clip's sound changed",
                style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Color(0xFFFFD98F)))
            val bits = buildList {
                if (ch.shrank > 0) add("They'll leave the video too: " + ch.removed.joinToString(", ") { (a, b) -> clipLength(a) + "–" + clipLength(b) })
                if (ch.missing.isNotEmpty()) add("It now has ${secsText(ch.missing.sumOf { it.second - it.first })} more that the PC has. Save to put the new sound in the video")
                if (ch.noPictureStart + ch.noPictureEnd > 0) add("${secsText(ch.noPictureStart + ch.noPictureEnd)} is from when OBS wasn't recording")
                if (photosCut > 0) add(if (photosCut == 1) "A photo was in a part that was cut out" else "$photosCut photos were in parts that were cut out")
            }
            Text(bits.joinToString(". ") + ".", style = Type.meta.copy(color = Tints.amber.ink))
        }
    }
}

/**
 * The tracks under the picture (P1, C1, D4): a ruler, then Words, Photos, Video and Sound, top to bottom, each
 * with its name on the left. The video's parts (as extracted; filled in from the PC in green;
 * still pictures in grey); photos and words as blocks whose ends can be dragged; parts that left
 * the sound hatched red across every track; and the white line where the picture is.
 */
@Composable
internal fun Tracks(parts: List<VideoPart>, words: List<WordBlock>, photos: List<PhotoBlock>, picked: String?, total: Long, t: Long, removed: List<Pair<Long, Long>>,
                   envelope: List<Float>, clipStartMs: Long, peaks: FloatArray,
                   onSeek: (Long) -> Unit, onWord: (WordBlock) -> Unit, onMove: (WordBlock) -> Unit, onPhoto: (PhotoBlock) -> Unit, onMovePhoto: (PhotoBlock) -> Unit) {
    val density = LocalDensity.current
    val labelW = 56.dp; val gap = 8.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth - labelW - gap
        fun x(ms: Long) = w * (ms.toFloat() / total)
        val msPerPx = total / with(density) { w.toPx() }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // the ruler: every 10 s (or more for a long clip)
            val step = listOf(5_000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L).first { total / it <= 6 }
            Box(Modifier.padding(start = labelW + gap).fillMaxWidth().height(14.dp)) {
                var at = 0L
                while (at < total - step / 2) {
                    Text(clipLength(at), style = Type.tiny.copy(color = T.muted), modifier = Modifier.offset(x = x(at)))
                    at += step
                }
            }
            Lane("Words", 30.dp, onSeek, w, total) {
                words.forEach { b ->
                    val tint = Level.words
                    Box(Modifier.offset(x = x(b.fromMs)).width(maxOf(24.dp, x(b.toMs - b.fromMs))).fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp)).background(tint.bg).clickable(role = Role.Button, onClickLabel = "Edit") { onWord(b) }
                        .semantics { contentDescription = "${b.label}: ${b.text}, ${clipLength(b.fromMs)} to ${clipLength(b.toMs)}" }) {
                        Text(b.label, style = Type.tiny.copy(color = tint.ink, fontWeight = FontWeight.SemiBold), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 6.dp))
                        // its two ends: drag to choose when it shows
                        Box(Modifier.align(Alignment.CenterStart).width(12.dp).fillMaxHeight()
                            .pointerInput(b) { var cur = b; detectHorizontalDragGestures { _, d -> cur = cur.copy(fromMs = (cur.fromMs + (d * msPerPx).toLong()).coerceIn(0, cur.toMs - 500)); onMove(cur) } })
                        Box(Modifier.align(Alignment.CenterEnd).width(12.dp).fillMaxHeight()
                            .pointerInput(b) { var cur = b; detectHorizontalDragGestures { _, d -> cur = cur.copy(toMs = (cur.toMs + (d * msPerPx).toLong()).coerceIn(cur.fromMs + 500, total)); onMove(cur) } })
                    }
                }
                removed.forEach { (a, b) -> Hatch(Modifier.offset(x = x(a)).width(maxOf(2.dp, x(b - a))).fillMaxHeight()) }
            }
            Lane("Photos", 36.dp, onSeek, w, total) {
                if (photos.isEmpty()) DashedBox(Modifier.fillMaxSize()) { Text("Photos go here, over the video", style = Type.tiny.copy(color = T.muted)) }
                photos.sortedBy { it.fromMs }.forEachIndexed { n, b ->
                    val on = b.id == picked
                    Box(Modifier.offset(x = x(b.fromMs)).width(maxOf(28.dp, x(b.toMs - b.fromMs))).fillMaxHeight()
                        .then(if (on) Modifier.border(2.dp, Level.videoLine, RoundedCornerShape(9.dp)).padding(2.dp) else Modifier)
                        .clip(RoundedCornerShape(8.dp))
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
                        .semantics { contentDescription = "Photo ${n + 1}, ${b.lookName}, ${clipLength(b.fromMs)} to ${clipLength(b.toMs)}"; selected = on }) {
                        PhotoThumb(b.path, Modifier.fillMaxSize())
                        Text("${n + 1}", style = Type.tiny.copy(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold),
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = 4.dp, bottom = 3.dp).clip(RoundedCornerShape(4.dp))
                                .background(Color(0x99000000)).padding(horizontal = 4.dp))
                        if (on) {
                            // its two ends: drag to choose how long it shows
                            Box(Modifier.align(Alignment.CenterStart).width(16.dp).fillMaxHeight()
                                .pointerInput(b) { var cur = b; detectHorizontalDragGestures { _, d -> cur = cur.copy(fromMs = (cur.fromMs + (d * msPerPx).toLong()).coerceIn(0, cur.toMs - 500)); onMovePhoto(cur) } }) {
                                Box(Modifier.align(Alignment.CenterStart).padding(vertical = 4.dp).width(6.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Color.White))
                            }
                            Box(Modifier.align(Alignment.CenterEnd).width(16.dp).fillMaxHeight()
                                .pointerInput(b) { var cur = b; detectHorizontalDragGestures { _, d -> cur = cur.copy(toMs = (cur.toMs + (d * msPerPx).toLong()).coerceIn(cur.fromMs + 500, total)); onMovePhoto(cur) } }) {
                                Box(Modifier.align(Alignment.CenterEnd).padding(vertical = 4.dp).width(6.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Color.White))
                            }
                        }
                    }
                }
                removed.forEach { (a, b) -> Hatch(Modifier.offset(x = x(a)).width(maxOf(2.dp, x(b - a))).fillMaxHeight()) }
            }
            Lane("Video", 40.dp, onSeek, w, total) {
                var at = 0L
                parts.forEachIndexed { i, p ->
                    val filled = i > 0 && p.fileMs >= 0 && parts.first().path != p.path
                    val bg = when { p.still -> Brush.linearGradient(listOf(T.raised, T.raised)); filled -> Brush.linearGradient(listOf(Color(0xFF2F6B4D), Color(0xFF173628)))
                        else -> Brush.linearGradient(listOf(Color(0xFF1F5A54), Color(0xFF0C1F1D))) }
                    Box(Modifier.offset(x = x(at)).width(x(p.lengthMs)).fillMaxHeight().padding(horizontal = 1.dp).clip(RoundedCornerShape(8.dp)).background(bg)) {
                        val chip = when { p.still -> "Still"; filled -> "From the PC"; i == 0 -> "Extracted · " + clipLength(parts.filter { it.path == p.path && !it.still }.sumOf { it.lengthMs }); else -> null }
                        if (chip != null && x(p.lengthMs) > 60.dp) Text(chip, style = Type.tiny.copy(color = Color.White, fontWeight = FontWeight.SemiBold), maxLines = 1,
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = 5.dp, bottom = 4.dp).clip(RoundedCornerShape(5.dp))
                                .background(Color(0x8C000000)).padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                    at += p.lengthMs
                }
                removed.forEach { (a, b) -> Hatch(Modifier.offset(x = x(a)).width(maxOf(2.dp, x(b - a))).fillMaxHeight()) }
            }
            Lane("Sound", 40.dp, onSeek, w, total) {
                val bar = Level.clipSoft.ink
                val scale = remember(peaks) { dev.sharptalons.obsdirector.audio.PeaksCache.scale(peaks) }
                Canvas(Modifier.fillMaxSize()) {
                    val pitch = 3.dp.toPx(); val bw = 2.dp.toPx()
                    val n = (size.width / pitch).toInt()
                    for (i in 0 until n) {
                        val hgt = if (peaks.isNotEmpty()) {
                            // the loudest moment under this bar, from the file's own sound
                            val a = (i.toLong() * total / maxOf(1, n) / 10).toInt(); val b = ((i + 1).toLong() * total / maxOf(1, n) / 10).toInt()
                            var p = 0f; for (k in a..maxOf(a, b - 1)) p = maxOf(p, peaks.getOrElse(k) { 0f })
                            size.height * (0.06f + 0.94f * (p / scale).coerceIn(0f, 1f))
                        } else {
                            // still working it out: the session's rough loudness
                            val ms = clipStartMs + (i.toLong() * total / maxOf(1, n))
                            val e = envelope.getOrNull((ms / 100).toInt())
                            size.height * 0.7f * (if (e == null) 1f else (0.35f + 0.65f * e.coerceIn(0f, 1f)))
                        }
                        drawRect(bar.copy(alpha = if (peaks.isNotEmpty()) 0.9f else 0.35f), Offset(i * pitch, (size.height - hgt) / 2), androidx.compose.ui.geometry.Size(bw, hgt))
                    }
                }
                removed.forEach { (a, b) -> Hatch(Modifier.offset(x = x(a)).width(maxOf(2.dp, x(b - a))).fillMaxHeight()) }
            }
        }
        // the line where the picture is
        Box(Modifier.padding(top = 20.dp).offset(x = labelW + gap + x(t) - 1.dp).width(2.dp).height(6.dp * 4 + 40.dp + 36.dp + 30.dp + 40.dp + 4.dp).background(Color.White))
    }
}

/** One track: its name, then its lane; a tap on the lane moves the line there. */
@Composable
private fun Lane(name: String, height: androidx.compose.ui.unit.Dp, onSeek: (Long) -> Unit, w: androidx.compose.ui.unit.Dp, total: Long, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(name, style = Type.label.copy(color = T.text2), modifier = Modifier.width(56.dp))
        Box(Modifier.width(w).height(height).pointerInput(total) { detectTapGestures { o -> onSeek((o.x / size.width * total).toLong()) } }, content = content)
    }
}

/** A dashed box, for a track with nothing on it yet. */
@Composable
private fun DashedBox(modifier: Modifier, content: @Composable () -> Unit) {
    val line = T.outlineVariant
    Box(modifier.drawBehind {
        drawRoundRect(line, cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
    }, contentAlignment = Alignment.Center) { content() }
}

/** Red stripes over a part that left the sound (D4). */
@Composable
private fun Hatch(modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(3.dp)).background(Color(0x8C3C1414))) {
        val step = 9.dp.toPx()
        var x = -size.height
        while (x < size.width) {
            drawLine(Color(0x8CFFB4AB), Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 4.dp.toPx())
            x += step
        }
        drawLine(Color(0xFFFFB4AB), Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), strokeWidth = 2.dp.toPx())
        drawLine(Color(0xFFFFB4AB), Offset(size.width - 1.dp.toPx(), 0f), Offset(size.width - 1.dp.toPx(), size.height), strokeWidth = 2.dp.toPx())
    }
}

/** Title, Lower third or Text (C2): the words, a look, and when it shows. */
@Composable
internal fun WordSheet(b: WordBlock, total: Long, isNew: Boolean, onDone: (WordBlock) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(b.text) }
    var line2 by remember { mutableStateOf(b.line2) }
    var look by remember { mutableStateOf(b.look) }
    var from by remember { mutableLongStateOf(b.fromMs) }
    var to by remember { mutableLongStateOf(b.toMs) }
    val first = minOf(total, if (b.kind == "title") 5000L else 8000L)
    var shows by remember { mutableStateOf(when { from == 0L && to >= total -> "Whole clip"; from == 0L && to == first -> "First ${first / 1000} s"; else -> "Choose" }) }
    val names = remember { LowerNames.all(context) }
    MockSheet(onDismiss) {
        SheetTitle(b.label)
        Lab(if (b.kind == "lower") "Name" else "Words")
        SheetField(text, { text = it.take(80) })
        if (b.kind == "lower") {
            if (names.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEach { n -> FilterChipM(n, n == text) { text = n } }
            }
            Lab("Second line")
            SheetField(line2, { line2 = it.take(80) }, placeholder = "Optional")
        }
        Lab("Look")
        Seg(listOf("blue" to "Church blue", "white" to "White", "plain" to "Plain text"), look) { look = it }
        Lab("Shows")
        Seg(listOf("First ${first / 1000} s" to "First ${first / 1000} s", "Whole clip" to "Whole clip", "Choose" to "Choose"), shows) {
            shows = it
            when (it) { "Whole clip" -> { from = 0; to = total }; "Choose" -> {}; else -> { from = 0; to = first } }
        }
        if (shows == "Choose") {
            RangeSlider(value = from.toFloat()..to.toFloat(), onValueChange = { r -> from = r.start.toLong(); to = maxOf(r.start.toLong() + 500, r.endInclusive.toLong()) },
                valueRange = 0f..total.toFloat(), colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised))
            Text(clipLength(from) + " to " + clipLength(to), style = Type.meta)
        }
        MainButton(if (isNew) "Add" else "Done", if (isNew) Icons.Outlined.Add else Icons.Outlined.Check, height = 52.dp, enabled = text.isNotBlank()) {
            onDone(b.copy(text = text.trim(), line2 = line2.trim(), look = look, fromMs = from, toMs = to.coerceAtMost(total)))
        }
        if (!isNew) DangerLink("Delete ${b.label.lowercase()}", onDelete)
    }
}

/** The icon each kind of words has, on the track and in the lists. */
private fun wordIcon(kind: String) = when (kind) { "title" -> Icons.Outlined.TextFields; "lower" -> Icons.AutoMirrored.Outlined.List; else -> Icons.Outlined.Edit }

/** What's in this video (P7): the extracted video, then every addition with Edit (and × for photos), and Start again. */
@Composable
internal fun WhatsInSheet(words: List<WordBlock>, photos: List<PhotoBlock>, parts: List<VideoPart>, original: List<VideoPart>, total: Long,
                         onEdit: (WordBlock) -> Unit, onDelete: (WordBlock) -> Unit,
                         onEditPhoto: (PhotoBlock) -> Unit, onDeletePhoto: (PhotoBlock) -> Unit, onStartAgain: () -> Unit, onDismiss: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    MockSheet(onDismiss) {
        SheetTitle("What's in this video")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LayerRow({ Box(Modifier.size(36.dp).background(Brush.linearGradient(listOf(Color(0xFF55627C), Color(0xFF1C2433))))) },
                "Extracted video", "From the PC · ${clipLength(total)} · the base") {
                Text("Always kept", style = Type.body.copy(fontSize = 11.sp, color = T.muted), modifier = Modifier.padding(end = 10.dp))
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
            VideoEdit.additions(emptyList(), parts, original).forEach {
                LayerRow({ LayerIcon(Icons.Outlined.Laptop, T.secondaryContainer, T.onSecondaryContainer) }, it.replaceFirstChar { ch -> ch.uppercaseChar() }, "")
            }
        }
        if (!sure) Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, Tints.rec.ink.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .clickable(role = Role.Button) { sure = true }, contentAlignment = Alignment.Center) {
            Text("Start again from the extracted video", style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Tints.rec.ink))
        } else {
            Text("Everything above goes at once. The video goes back to how the PC extracted it when you save.", style = Type.body.copy(fontSize = 14.sp, color = T.text2))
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
                        onKeep: (String, Boolean) -> Unit, onGo: () -> Unit, onDismiss: () -> Unit) {
    val n = ch.removed.size
    MockSheet(onDismiss) {
        SheetTitle("Remove $n " + (if (n == 1) "part" else "parts") + " and save",
            "${clipLength(total)} becomes ${clipLength(total - ch.shrank)}, the same as the sound.")
        Lab("Removed from the video")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ch.removed.forEach { (a, b) ->
                LayerRow({ LayerIcon(Icons.Outlined.ContentCut, Color(0xFF3B1E1E), Tints.rec.ink) }, cutText(a, b, total), "", titleSize = 18)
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
        MainButton("Remove and save", Icons.Outlined.Check, onClick = onGo)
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

/** Add photos (P2): from this phone, or pictures of the service from the recording; tapped in order, one after another. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddPhotosSheet(r: Recording, v: PhoneVideo, startTab: String, at: Long, onAdd: (List<String>, Long) -> Unit, onDismiss: () -> Unit,
                            initial: List<String> = emptyList()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(startTab) }
    var mine by remember { mutableStateOf(initial) }
    var stills by remember { mutableStateOf<List<String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(initial.take(2)) }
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
    MockSheet(onDismiss) {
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
        Lab("Each one shows for")
        Seg(listOf("3000" to "3 s", "5000" to "5 s", "8000" to "8 s", "10000" to "10 s"), each.toString()) { each = it.toLong() }
        MainButton(when (chosen.size) { 0 -> "Choose a photo"; 1 -> "Add 1 photo at ${clipLength(at)}"; else -> "Add ${chosen.size} photos at ${clipLength(at)}" },
            Icons.Outlined.Add, height = 52.dp, enabled = chosen.isNotEmpty()) {
            // pictures that weren't used are let go
            (mine + stills.orEmpty()).filter { it !in chosen }.forEach { File(it).delete() }
            onAdd(chosen, each)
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
                    Text(label, style = Type.body.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (on) T.text else T.text2), maxLines = 1)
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
        ToggleRow("Fade in and out", "Half a second each way", fade) { fade = it }
        MainButton("Done", Icons.Outlined.Check, height = 52.dp) {
            onDone(p.copy(look = look, fromMs = from, toMs = to.coerceAtMost(total), zoom = zoom, fade = fade))
        }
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
