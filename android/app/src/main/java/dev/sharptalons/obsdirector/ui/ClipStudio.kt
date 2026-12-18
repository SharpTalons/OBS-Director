@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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

/** A photo's thumbnail, read small off the main thread. */
@Composable
private fun Thumb(uri: Uri, onRemove: () -> Unit) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    val s = 240f / maxOf(info.size.width, info.size.height)
                    if (s < 1f) d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
        }
    }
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

/**
 * Clip Studio: a short video of the clip made on this phone, for sharing straight away. Photos
 * from the gallery, one after another for an equal share of the clip's sound, in a shape for the
 * place it's going (9:16 for Stories and Shorts, 1:1, 16:9), with a slow zoom, fades and the
 * title. The clip's cut-outs are left out. The video of the OBS recording itself is the PC's job:
 * Get the real video on the clip sheet.
 */
@Composable
private fun ClipStudio(r: Recording, c: Clip, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = remember { mutableStateListOf<Uri>() }
    var shape by remember { mutableStateOf(StudioExport.Shape.TALL) }
    var fill by remember { mutableStateOf(true) }
    var zoom by remember { mutableStateOf(true) }
    var fades by remember { mutableStateOf(true) }
    var title by remember { mutableStateOf(c.note.trim()) }
    var progress by remember { mutableStateOf<Int?>(null) } // while making it
    var made by remember { mutableStateOf<File?>(null) }
    var savedTo by remember { mutableStateOf<Uri?>(null) }
    var running by remember { mutableStateOf<Transformer?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        photos.addAll(uris.filter { it !in photos }.take(20 - photos.size))
        made = null; savedTo = null
    }
    DisposableEffect(Unit) { onDispose { running?.cancel() } }
    val per = StudioExport.perPhotoMs(c.keptMs, photos.size)

    fun make() {
        if (photos.isEmpty()) { Director.toast("Add at least one photo first."); return }
        progress = 0; made = null; savedTo = null
        scope.launch {
            // the clip's own sound, exactly its kept parts
            val pieces = Director.clipAudio(r, c, c.startMs, c.endMs)
            val dir = File(context.cacheDir, "studio").apply { mkdirs() }
            val audio = File(dir, "sound.m4a")
            val ok = pieces.isNotEmpty() && withContext(Dispatchers.IO) {
                ClipAudio.cut(pieces, c.startMs, c.endMs, audio, c.cleanSkips().map { it.fromMs to it.toMs }, spareMs = 0)
            }
            if (!ok) { progress = null; Director.toast("This clip's sound isn't saved on this phone."); return@launch }
            val out = File(dir, "video.mp4").apply { delete() }
            running = StudioExport.start(context, StudioExport.Options(photos.toList(), shape, fill, zoom, fades, title), audio, c.keptMs, out,
                progress = { progress = it }) { err ->
                running = null
                if (err != null) { progress = null; Director.toast("Couldn't make the video ($err).") ; return@start }
                scope.launch {
                    val uri = withContext(Dispatchers.IO) { StudioExport.saveToMovies(context, out, Exports.clipFileName(r, c)) }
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
                        Text(clipTitle(r, c), style = Type.cardTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Photos", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            photos.toList().forEach { u -> Thumb(u) { photos.remove(u); made = null; savedTo = null } }
                            if (photos.size < 20) Column(Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, T.outlineVariant, RoundedCornerShape(16.dp))
                                .clickable(role = Role.Button) { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Icon(Icons.Outlined.AddPhotoAlternate, null, tint = T.primary)
                                Text("Add photos", style = Type.small.copy(color = T.primary), modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                        Text(if (photos.isEmpty()) "Each photo shows for an equal share of the clip's ${clipLength(c.keptMs)}."
                            else "${photos.size} photo${if (photos.size == 1) "" else "s"} · ${"%.1f".format(per / 1000.0)} s each · ${clipLength(c.keptMs)} in all",
                            style = Type.support)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Shape", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                        Segments(StudioExport.Shape.entries.map { it.label }, shape.label, "Shape") { l -> shape = StudioExport.Shape.entries.first { it.label == l } }
                        Text(when (shape) { StudioExport.Shape.TALL -> "Upright, for Stories, Reels and Shorts."
                            StudioExport.Shape.SQUARE -> "Square, for feeds."; StudioExport.Shape.WIDE -> "Wide, for YouTube and screens." }, style = Type.support)
                        Segments(listOf("Fill", "Fit"), if (fill) "Fill" else "Fit", "Photos") { fill = it == "Fill" }
                    }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.surface)) {
                        listOf(Triple("Slow zoom", zoom) { v: Boolean -> zoom = v }, Triple("Fade between photos", fades) { v: Boolean -> fades = v }).forEach { (label, on, set) ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch) { set(it) }.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(label, style = Type.bodyLarge, modifier = Modifier.weight(1f))
                                androidx.compose.material3.Switch(on, null, colors = switchColors())
                            }
                        }
                    }
                    PillField(title, { title = it.take(80) }, "Title on the first photo")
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
                    } else PrimaryButton("Make video", Icons.Outlined.Movie, Modifier.fillMaxWidth(), enabled = photos.isNotEmpty(), height = 64.dp) { make() }
                }
            }
        }
    }
}
