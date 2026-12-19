@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.BoothClip
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.LinkState
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.transformer.Transformer
import dev.sharptalons.obsdirector.audio.ClipAudio
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Exports
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.StudioExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Which clip Clip Studio has open, as "recording file|clip id" (like [ClipEditing]). */
object ClipStudioing {
    private val state = MutableStateFlow<String?>(null)
    val open: StateFlow<String?> get() = state
    fun open(r: Recording, c: Clip) { state.value = "${r.file}|${c.id}" }
    fun close() { state.value = null }
}

@Composable
fun ClipStudioHost() {
    val id by ClipStudioing.open.collectAsState()
    val key = id ?: return
    val all by ClipStore.recordings.collectAsState()
    val r = all.firstOrNull { it.file == key.substringBefore('|') }
    val c = r?.clips?.firstOrNull { it.id == key.substringAfter('|') }
    if (r == null || c == null) { LaunchedEffect(key) { ClipStudioing.close() }; return }
    androidx.compose.runtime.key(key) { ClipStudio(r, c) { ClipStudioing.close() } }
}

/** One photo in Clip Studio and its share of the clip's time (the lengths strip changes it). */
private data class StudioPhoto(val uri: Uri, val weight: Float = 1f)

/** A photo read small, off the main thread. */
@Composable
private fun rememberThumb(uri: Uri, longest: Float = 240f): Bitmap? {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    val s = longest / maxOf(info.size.width, info.size.height)
                    if (s < 1f) d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
        }
    }
    return bmp
}

/** A photo's thumbnail, with its ✕. */
@Composable
private fun Thumb(uri: Uri, onRemove: () -> Unit) {
    val bmp = rememberThumb(uri)
    Box(Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)).background(T.raised)) {
        bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.align(Alignment.TopEnd).size(48.dp).clickable(role = Role.Button, onClick = onRemove)
            .semantics { contentDescription = "Take this photo out" }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(T.ground.copy(alpha = 0.75f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, null, tint = T.text, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** An add tile beside the photos: Add photos, From the recording. */
@Composable
private fun AddTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, busy: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, T.outlineVariant, RoundedCornerShape(16.dp))
        .clickable(enabled = !busy, role = Role.Button, onClick = onClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = T.primary, strokeWidth = 2.5.dp)
        else Icon(icon, null, tint = T.primary)
        Text(label, style = Type.small.copy(color = T.primary), textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    }
}

/** One row of choices, like a segmented button. */
@Composable
private fun Segments(options: List<String>, current: String, said: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { i, o ->
            val on = o == current
            val first = i == 0; val last = i == options.lastIndex
            val shape = RoundedCornerShape(if (first) 24.dp else 6.dp, if (last) 24.dp else 6.dp, if (last) 24.dp else 6.dp, if (first) 24.dp else 6.dp)
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape).background(if (on) T.secondaryContainer else T.surfaceHigh)
                .clickable(role = Role.RadioButton) { onPick(o) }.semantics { selected = on; contentDescription = "$said: $o" },
                contentAlignment = Alignment.Center) {
                Text(o, style = Type.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) T.onSecondaryContainer else T.text2))
            }
        }
    }
}

/** Choices that may not fit a row: pills that scroll sideways. */
@Composable
private fun Pills(options: List<String>, current: String, said: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = o == current
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                .background(if (on) T.secondaryContainer else T.surfaceHigh)
                .then(if (on) Modifier else Modifier.border(1.dp, T.outlineVariant, RoundedCornerShape(24.dp)))
                .clickable(role = Role.RadioButton) { onPick(o) }.semantics { selected = on; contentDescription = "$said: $o" }
                .padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                Text(o, style = Type.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) T.onSecondaryContainer else T.text))
            }
        }
    }
}

/**
 * How long each photo shows: the clip's time as a strip, one piece per photo. Drag the line
 * between two photos to give one more time and the other less; each keeps half a second at least.
 */
@Composable
private fun LengthStrip(photos: SnapshotStateList<StudioPhoto>, soundMs: Long, onChanged: () -> Unit) {
    val sound by rememberUpdatedState(soundMs)
    val ms = StudioExport.durations(soundMs, photos.map { it.weight })
    /** [i] gets [d] ms more, [i]+1 as much less */
    fun move(i: Int, d: Long) {
        val now = StudioExport.durations(sound, photos.map { it.weight })
        if (i + 1 > now.lastIndex) return
        val a = now[i] + d; val b = now[i + 1] - d
        if (a < StudioExport.MIN_PHOTO_MS || b < StudioExport.MIN_PHOTO_MS) return
        now.forEachIndexed { j, v -> photos[j] = photos[j].copy(weight = when (j) { i -> a; i + 1 -> b; else -> v }.toFloat()) }
        onChanged()
    }
    val handle = 36.dp
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth().height(72.dp)) {
        val widthPx = constraints.maxWidth.coerceAtLeast(1)
        val width by rememberUpdatedState(widthPx)
        Row(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            photos.forEachIndexed { i, p ->
                val bmp = rememberThumb(p.uri, 160f)
                Box(Modifier.weight(ms.getOrElse(i) { 1L }.toFloat().coerceAtLeast(1f)).fillMaxHeight().background(T.raised)) {
                    bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = 0.75f) }
                    Text("%.1f s".format(ms.getOrElse(i) { 0L } / 1000.0), style = Type.small.copy(color = T.text, fontWeight = FontWeight.SemiBold),
                        maxLines = 1, modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                            .clip(RoundedCornerShape(6.dp)).background(T.ground.copy(alpha = 0.7f)).padding(horizontal = 5.dp, vertical = 1.dp))
                }
            }
        }
        var at = 0L
        for (i in 0 until photos.size - 1) {
            at += ms.getOrElse(i) { 0L }
            val x = at.toFloat() / soundMs.coerceAtLeast(1) * widthPx
            val half = with(density) { (handle / 2).toPx() }
            Box(Modifier.offset { IntOffset((x - half).roundToInt(), 0) }.width(handle).fillMaxHeight()
                .pointerInput(i) {
                    var carry = 0f
                    detectHorizontalDragGestures(onDragStart = { carry = 0f }) { change, dx ->
                        change.consume()
                        carry += dx / width * sound
                        val step = carry.toLong()
                        if (step != 0L) { move(i, step); carry -= step }
                    }
                }
                .semantics {
                    contentDescription = "Between photo ${i + 1} and photo ${i + 2}. Drag to change how long each shows."
                    customActions = listOf(
                        CustomAccessibilityAction("Photo ${i + 1} half a second longer") { move(i, 500); true },
                        CustomAccessibilityAction("Photo ${i + 2} half a second longer") { move(i, -500); true },
                    )
                }, contentAlignment = Alignment.Center) {
                Box(Modifier.width(8.dp).height(40.dp).clip(CircleShape).background(T.primary).border(2.dp, T.ground, CircleShape))
            }
        }
    }
}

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

/** [n] moments spread evenly over the parts of [c] that are kept */
private fun keptMoments(c: Clip, n: Int): List<Long> {
    val parts = ArrayList<Pair<Long, Long>>()
    var cur = c.startMs
    for (k in c.cleanSkips()) { if (k.fromMs > cur) parts += cur to k.fromMs; cur = maxOf(cur, k.toMs) }
    if (c.endMs > cur) parts += cur to c.endMs
    val total = parts.sumOf { it.second - it.first }
    if (total <= 0) return emptyList()
    return (0 until n).map { i ->
        var off = (total * (i + 0.5) / n).toLong()
        var t = parts.last().second - 1
        for (p in parts) { val len = p.second - p.first; if (off < len) { t = p.first + off; break }; off -= len }
        t
    }
}

/**
 * Clip Studio: a short video of a clip made on this phone, for sharing straight away. The clip is
 * this one or one of the booth's shared list; the pictures are photos from the gallery and
 * pictures from the OBS recording itself (the PC takes them). Each photo shows for its own length
 * (drag the lines on the strip), with dissolves, fades or straight cuts between them, a slow zoom
 * and the title, in the size and quality of a preset. The clip's cut-outs are left out. The video
 * of the OBS recording itself is the PC's job: Get the real video on the clip sheet.
 */
@Composable
private fun ClipStudio(r: Recording, c: Clip, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = remember { mutableStateListOf<StudioPhoto>() }
    var preset by remember { mutableStateOf(StudioExport.Preset.REEL) }
    var fill by remember { mutableStateOf(true) }
    var zoom by remember { mutableStateOf(true) }
    var between by remember { mutableStateOf(StudioExport.Between.DISSOLVE) }
    var title by remember { mutableStateOf(c.note.trim()) }
    var source by remember { mutableStateOf(c) }
    var fetching by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Int?>(null) } // while making it
    var made by remember { mutableStateOf<File?>(null) }
    var savedTo by remember { mutableStateOf<Uri?>(null) }
    var running by remember { mutableStateOf<Transformer?>(null) }
    fun changed() { made = null; savedTo = null }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        photos.addAll(uris.filter { u -> photos.none { it.uri == u } }.take(20 - photos.size).map { StudioPhoto(it) })
        changed()
    }
    DisposableEffect(Unit) { onDispose { running?.cancel() } }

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

    /** about eight pictures from the OBS recording, spread over the clip's kept parts */
    fun fromRecording() {
        val room = 20 - photos.size
        if (room <= 0) { Director.toast("That's 20 photos already."); return }
        val wanted = keptMoments(source, minOf(8, room)).mapNotNull { r.toObsFile(it) }
        if (wanted.isEmpty()) { Director.toast("This clip isn't in an OBS recording."); return }
        fetching = true
        scope.launch {
            val dir = File(context.cacheDir, "studio/frames")
            val width = if (preset == StudioExport.Preset.ARCHIVE) 3840 else 1920
            var error: String? = null
            for ((file, times) in wanted.groupBy({ it.first }, { it.second })) {
                val (got, err) = Director.fetchFrames(file, times, width, dir)
                if (err != null) error = err
                photos.addAll(got.map { StudioPhoto(Uri.fromFile(it)) }.filter { p -> photos.none { it.uri == p.uri } }.take(20 - photos.size))
            }
            fetching = false
            changed()
            if (error != null) Director.toast(when (error) {
                "not_connected" -> "Connect to the PC to take pictures from the recording."
                "unknown_recording" -> "The PC can't find this recording. It may have been moved."
                "unknown_command" -> "Update OBS Director on the PC to take pictures from the recording."
                else -> "The PC couldn't take pictures from the recording."
            })
        }
    }

    fun make() {
        if (photos.isEmpty()) { Director.toast("Add at least one photo first."); return }
        progress = 0; changed()
        val src = source
        scope.launch {
            // the clip's own sound, exactly its kept parts
            val pieces = Director.clipAudio(r, src, src.startMs, src.endMs)
            val dir = File(context.cacheDir, "studio").apply { mkdirs() }
            val audio = File(dir, "sound.m4a")
            val ok = pieces.isNotEmpty() && withContext(Dispatchers.IO) {
                ClipAudio.cut(pieces, src.startMs, src.endMs, audio, src.cleanSkips().map { it.fromMs to it.toMs }, spareMs = 0)
            }
            if (!ok) { progress = null; Director.toast("This clip's sound isn't saved on this phone."); return@launch }
            val out = File(dir, "video.mp4").apply { delete() }
            val options = StudioExport.Options(photos.map { it.uri }, StudioExport.durations(src.keptMs, photos.map { it.weight }),
                preset, fill, zoom, between, title)
            running = StudioExport.start(context, options, audio, src.keptMs, out, progress = { progress = it }) { err ->
                running = null
                if (err != null) { progress = null; Director.toast("Couldn't make the video ($err).") ; return@start }
                scope.launch {
                    val name = Exports.clipFileName(r, src) + if (preset == StudioExport.Preset.REEL) "" else " (${preset.label})"
                    val uri = withContext(Dispatchers.IO) { StudioExport.saveToMovies(context, out, name) }
                    progress = null; made = out; savedTo = uri
                    Director.toast(if (uri != null) "Video saved in Movies › OBS Director" else "Video made. Share it to keep it.")
                }
            }
        }
    }

    Dialog(onDismissRequest = { if (progress == null) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.fillMaxSize().widthIn(max = 720.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { running?.cancel(); onClose() }
                        .semantics { contentDescription = "Close Clip Studio" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, null, tint = T.text)
                    }
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                        Text("Clip Studio", style = Type.meta.copy(color = T.text2))
                        Text(if (source === c) clipTitle(r, c) else shared.firstOrNull { it.second === source }?.first?.name ?: clipTitle(r, c),
                            style = Type.cardTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    // which clip: this one, or one from the booth's shared list
                    if (shared.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Clip", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.surface)) {
                            val rows = listOf(Triple("This clip", clipTitle(r, c), c)) + shared.map { (b, clip) ->
                                Triple(b.name, "by ${b.by.ifBlank { "the booth" }} · ${clipLength(b.keptMs)}", clip)
                            }
                            rows.forEach { (name, sub, clip) ->
                                val on = source === clip
                                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .selectable(on, role = Role.RadioButton) {
                                        if (!on) { source = clip; title = clip.note.trim(); changed() }
                                    }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(on, null, colors = RadioButtonDefaults.colors(selectedColor = T.primary, unselectedColor = T.text2))
                                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                        Text(name, style = Type.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(sub, style = Type.support, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        Text("Clips on the booth's shared list. Their sound comes from this phone's recording of the service.", style = Type.support)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Photos", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            photos.toList().forEach { p -> Thumb(p.uri) { photos.remove(p); changed() } }
                            if (photos.size < 20) {
                                AddTile("Add photos", Icons.Outlined.AddPhotoAlternate) {
                                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                                if (link == LinkState.CONNECTED) AddTile(if (fetching) "Getting pictures…" else "From the recording", Icons.Outlined.VideoLibrary, busy = fetching) { fromRecording() }
                            }
                        }
                        if (photos.size >= 2) {
                            LengthStrip(photos, source.keptMs) { changed() }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Drag a line to give a photo more time or less · ${clipLength(source.keptMs)} in all",
                                    style = Type.support, modifier = Modifier.weight(1f))
                                if (photos.any { it.weight != photos.first().weight }) Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                                    .clickable(role = Role.Button) { photos.indices.forEach { photos[it] = photos[it].copy(weight = 1f) }; changed() }
                                    .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                    Text("Even out", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium))
                                }
                            }
                        } else Text(if (photos.isEmpty()) "Photos from your gallery, or pictures the PC takes from the OBS recording of this clip."
                            else "One photo for the whole ${clipLength(source.keptMs)}.", style = Type.support)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Made for", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                        Pills(StudioExport.Preset.entries.map { it.label }, preset.label, "Made for") { l -> preset = StudioExport.Preset.entries.first { it.label == l }; changed() }
                        Text(preset.hint, style = Type.support)
                        Segments(listOf("Fill", "Fit"), if (fill) "Fill" else "Fit", "Photos") { fill = it == "Fill"; changed() }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Between photos", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                        Segments(StudioExport.Between.entries.map { it.label }, between.label, "Between photos") { l ->
                            between = StudioExport.Between.entries.first { it.label == l }; changed()
                        }
                        Text(when (between) {
                            StudioExport.Between.DISSOLVE -> "Each photo melts into the next."
                            StudioExport.Between.FADE -> "Each photo fades to black and the next fades in."
                            StudioExport.Between.CUT -> "Straight from one photo to the next."
                        }, style = Type.support)
                    }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.surface)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(zoom, role = Role.Switch) { zoom = it; changed() }.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("Slow zoom", style = Type.bodyLarge, modifier = Modifier.weight(1f))
                            androidx.compose.material3.Switch(zoom, null, colors = switchColors())
                        }
                    }
                    PillField(title, { title = it.take(80); changed() }, "Title on the first photo")
                    Text("The sound is this phone's copy of the clip, with its cut-outs left out. For the clip from the OBS recording itself, use Get the real video on the clip: the PC makes it.",
                        style = Type.small)
                }
                // the one main action, at the bottom where the thumb is
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val p = progress
                    if (p != null) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(20.dp)).background(T.primaryContainer)
                            .clickable(role = Role.Button) { running?.cancel(); running = null; progress = null }
                            .semantics { liveRegion = LiveRegionMode.Polite; contentDescription = "Making the video, $p percent. Tap to stop." },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), color = T.onPrimaryContainer, strokeWidth = 2.5.dp)
                            Text("  Making the video · $p% · Stop", style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimaryContainer))
                        }
                    } else if (made != null) {
                        Text(if (savedTo != null) "Saved in Movies › OBS Director." else "Made. Share it to keep it.", style = Type.row.copy(color = Tints.ok.ink),
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton("Share", Icons.Outlined.Share, Modifier.weight(1f), height = 56.dp) {
                                made?.let { ShareOut.open(context, it, "video/mp4", "Share this video") }
                            }
                            OutlineButton("Make again", Icons.Outlined.Movie, Modifier.weight(1f), height = 56.dp) { make() }
                        }
                    } else PrimaryButton("Make video", Icons.Outlined.Movie, Modifier.fillMaxWidth(), enabled = photos.isNotEmpty() && !fetching, height = 64.dp) { make() }
                }
            }
        }
    }
}
