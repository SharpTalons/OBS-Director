@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Theaters
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.media3.transformer.Transformer
import dev.sharptalons.obsdirector.audio.ClipAudio
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.PcmCodec
import dev.sharptalons.obsdirector.audio.Waveform
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.BoothClip
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.StudioExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Which clip Clip Studio has open, as "recording file|clip id" (like [ClipEditing]). */
object ClipStudioing {
    private val state = MutableStateFlow<String?>(null)
    val open: StateFlow<String?> get() = state
    fun open(r: Recording, c: Clip) { state.value = "${r.file}|${c.id}" }
    /** the photo video, even when the clip has a video on the phone */
    fun openPhotos(r: Recording, c: Clip) { state.value = "${r.file}|${c.id}|photos" }
    fun close() { state.value = null }
}

@Composable
fun ClipStudioHost() {
    val id by ClipStudioing.open.collectAsState()
    val key = id ?: return
    val all by ClipStore.recordings.collectAsState()
    val bits = key.split('|')
    val r = all.firstOrNull { it.file == bits[0] }
    val c = r?.clips?.firstOrNull { it.id == bits.getOrNull(1) }
    if (r == null || c == null) { LaunchedEffect(key) { ClipStudioing.close() }; return }
    // a clip with its video on the phone opens on the video (the top track), unless the photo video was asked for
    val videos by dev.sharptalons.obsdirector.core.PhoneVideos.videos.collectAsState()
    val v = if (bits.getOrNull(2) == "photos") null else r.obsFiles().firstNotNullOfOrNull { f -> videos["$f|${c.id}"] }
    if (v != null) androidx.compose.runtime.key(key, v.savedAt) {
        VideoStudio(r, c, v, onPhotos = { ClipStudioing.openPhotos(r, c) }, onClose = { ClipStudioing.close() })
    } else androidx.compose.runtime.key(key) { ClipStudio(r, c) { ClipStudioing.close() } }
}

/** One photo in Clip Studio and its share of the video's time (dragging its edges changes it). */
private data class StudioPhoto(val uri: Uri, val weight: Float = 1f)

/** The sheets of Clip Studio's tools, one open at a time. */
private enum class Tool { CLIP, MUSIC, BETWEEN, TITLE, TRIM, EXPORT }

/** A video just made: where it is, and what it is. */
private data class Made(val file: File, val uri: Uri?, val name: String, val about: String)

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

/** "0:14.2" */
private fun shortTime(ms: Long): String {
    val t = ms.coerceAtLeast(0)
    return "%d:%02d.%d".format(t / 60_000, t / 1000 % 60, t / 100 % 10)
}

/** The loudest sample in every 10 ms of [file]'s first [lengthMs], read 10 s at a time. */
private fun readPeaks(file: File, lengthMs: Long): FloatArray {
    val out = ArrayList<Float>()
    var a = 0L
    while (a < lengthMs) {
        val b = minOf(lengthMs, a + Waveform.CHUNK_MS)
        val pcm = PcmCodec.decode(file, a.toDouble(), b.toDouble()) ?: break
        Waveform.peaks(pcm).forEach { out += it }
        a = b
    }
    return out.toFloatArray()
}

/** What the loudest bars are scaled to: nearly the loudest of [peaks], so one bang doesn't flatten the rest. */
private fun barScale(peaks: FloatArray): Float {
    if (peaks.isEmpty()) return 1f
    val sorted = peaks.sorted()
    return sorted[((sorted.size - 1) * 0.98).toInt()].coerceAtLeast(0.02f)
}

/** A photo read no bigger than [longest] px, for the preview and the timeline. */
private fun decodeSmall(context: android.content.Context, uri: Uri, longest: Float = 720f): Bitmap? = runCatching {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        val s = longest / maxOf(info.size.width, info.size.height)
        if (s < 1f) d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
    }
}.getOrNull()

/** The preview's sound: the clip's and the song's, each from its own spot. */
private class PreviewSound {
    private var sound: MediaPlayer? = null
    private var music: MediaPlayer? = null

    fun play(soundFile: File?, soundAtMs: Long, soundVolume: Float, musicFile: File?, musicAtMs: Long, musicVolume: Float) {
        stop()
        sound = soundFile?.let { open(it, soundAtMs, soundVolume) }
        music = musicFile?.let { open(it, musicAtMs, musicVolume) }
    }

    private fun open(f: File, at: Long, volume: Float): MediaPlayer? = runCatching {
        MediaPlayer().apply {
            setDataSource(f.absolutePath)
            prepare()
            if (at < duration) {
                seekTo(at, MediaPlayer.SEEK_CLOSEST)
                setVolume(volume, volume)
                start()
            }
        }
    }.getOrNull()

    fun musicVolume(v: Float) { runCatching { music?.setVolume(v, v) } }

    fun stop() {
        listOf(sound, music).forEach { p -> runCatching { p?.stop() }; runCatching { p?.release() } }
        sound = null; music = null
    }
}

/** One row of choices, like a segmented button. */
@Composable
private fun Segments(options: List<String>, current: String, said: String, modifier: Modifier = Modifier.fillMaxWidth(), height: Int = 48, onPick: (String) -> Unit) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { i, o ->
            val on = o == current
            val first = i == 0; val last = i == options.lastIndex
            val r = (height / 2).dp
            val shape = RoundedCornerShape(if (first) r else 6.dp, if (last) r else 6.dp, if (last) r else 6.dp, if (first) r else 6.dp)
            Box(Modifier.weight(1f).heightIn(min = height.dp).clip(shape).background(if (on) T.secondaryContainer else T.surfaceHigh)
                .clickable(role = Role.RadioButton) { onPick(o) }.semantics { selected = on; contentDescription = "$said: $o" }
                .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                Text(o, style = Type.body.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (on) T.onSecondaryContainer else T.text2), maxLines = 1, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A row with a switch at the end, the whole row toggling it. */
@Composable
private fun SwitchRow(label: String, checked: Boolean, sub: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, enabled = enabled, role = Role.Switch) { onChange(it) },
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = Type.bodyLarge.copy(color = if (enabled) T.text else T.muted))
            if (sub != null) Text(sub, style = Type.meta)
        }
        Switch(checked, null, enabled = enabled, colors = switchColors())
    }
}

/** A sheet over the bottom of Clip Studio, with a scrim above it; tapping the scrim closes it. */
@Composable
private fun StudioSheet(title: String, sub: String? = null, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .semantics { contentDescription = "Close $title" })
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().widthIn(max = 720.dp)
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(T.surface)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(32.dp, 4.dp).clip(CircleShape).background(T.outlineVariant))
            Spacer(Modifier.height(14.dp))
            Text(title, style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
            if (sub != null) Text(sub, style = Type.meta, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

/** A small label over the timeline's tracks: "Photos", "Clip sound", "Music". */
@Composable
private fun TrackLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = Type.tiny.copy(color = T.text2), maxLines = 1,
        modifier = modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(T.ground.copy(alpha = 0.85f)).padding(horizontal = 6.dp, vertical = 2.dp))
}

/**
 * The picture at [t] ms: the photo showing then, zooming slowly, the next one dissolving in over
 * its last moments, fades to and from black and the title, as the export makes it.
 */
@Composable
private fun StudioPreview(photos: List<StudioPhoto>, durations: List<Long>, t: Long, shape: StudioExport.Shape, fill: Boolean, zoom: Boolean,
                          between: StudioExport.Between, title: String, bitmaps: Map<Uri, Bitmap>, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val ratio = shape.ratio
        val boxW = minOf(maxWidth, maxHeight * ratio)
        val boxH = boxW / ratio
        Box(Modifier.size(boxW, boxH).clip(RoundedCornerShape(6.dp)).background(Color.Black)) {
            if (photos.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Outlined.AddPhotoAlternate, null, tint = T.muted)
                    Text("Add photos to see the video here", style = Type.meta, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                }
                return@Box
            }
            var acc = 0L; var i = photos.lastIndex
            for (k in photos.indices) { val d = durations.getOrElse(k) { 0L }; if (t < acc + d) { i = k; break }; if (k < photos.lastIndex) acc += d }
            val len = durations.getOrElse(i) { 1L }.coerceAtLeast(1)
            val local = (t - acc).coerceIn(0, len)
            val last = photos.lastIndex
            val scale = if (zoom) 1f + 0.08f * local / len else 1f
            val scaleType = if (fill) ContentScale.Crop else ContentScale.Fit
            bitmaps[photos[i].uri]?.let {
                Image(it.asImageBitmap(), null, contentScale = scaleType, modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale })
            }
            if (between == StudioExport.Between.DISSOLVE && i < last) {
                val next = durations.getOrElse(i + 1) { len }
                val cross = minOf(700L, len / 3, next / 3).coerceAtLeast(1)
                val a = ((local - (len - cross)).toFloat() / cross).coerceIn(0f, 1f)
                if (a > 0f) bitmaps[photos[i + 1].uri]?.let {
                    Image(it.asImageBitmap(), null, contentScale = scaleType, alpha = a, modifier = Modifier.fillMaxSize())
                }
            }
            val edge = minOf(400L, len / 4).coerceAtLeast(1)
            var k = 1f
            if (between == StudioExport.Between.FADE || i == 0) k = minOf(k, local.toFloat() / edge)
            if (between == StudioExport.Between.FADE || i == last) k = minOf(k, (len - local).toFloat() / edge)
            k = k.coerceIn(0f, 1f)
            if (k < 1f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - k)))
            if (i == 0 && title.isNotBlank()) {
                val px = (if (shape.wide) 56f else 64f) / 1080f * minOf(boxW.value, boxH.value)
                Text(" ${title.trim()} ", maxLines = 2, textAlign = TextAlign.Center,
                    style = TextStyle(fontFamily = Sans, fontWeight = FontWeight.Bold, fontSize = with(LocalDensity.current) { px.dp.toSp() }, color = Color.White,
                        background = Color.Black.copy(alpha = 0.59f)),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = boxH * 0.14f - (px * 0.6f).dp, start = 8.dp, end = 8.dp))
            }
        }
    }
}

/**
 * The timeline: a ruler, the photos (each as wide as it shows), the clip's sound and the song,
 * all sliding under a fixed line in the middle, the moment the preview shows. Drag it sideways to
 * move through the video. Tap a photo to select it and drag its blue edges to change its length;
 * hold a photo and drag it to move it.
 */
@Composable
private fun Timeline(
    photos: SnapshotStateList<StudioPhoto>, durations: List<Long>, len: Long, t: Long, pxPerMs: Float,
    bitmaps: Map<Uri, Bitmap>, selected: Int?, between: StudioExport.Between,
    soundPeaks: FloatArray, soundFrom: Long, soundOn: Boolean,
    music: StudioExport.Music?, musicPeaks: FloatArray, duck: FloatArray,
    onSeek: (Long) -> Unit, onScrub: () -> Unit, onSelect: (Int?) -> Unit, onResize: (Int, Long) -> Unit, onMove: (Int, Int) -> Unit,
    onAddPhotos: () -> Unit, onMusic: () -> Unit,
) {
    val density = LocalDensity.current
    val tNow by rememberUpdatedState(t)
    val lenNow by rememberUpdatedState(len)
    val scale by rememberUpdatedState(pxPerMs)
    val starts = remember(durations) { durations.runningFold(0L) { a, d -> a + d }.dropLast(1) }
    val startsNow by rememberUpdatedState(starts)
    val durNow by rememberUpdatedState(durations)
    val selectedNow by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val resize by rememberUpdatedState(onResize)
    val move by rememberUpdatedState(onMove)
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    var lift by remember { mutableStateOf<Int?>(null) }
    var liftDx by remember { mutableFloatStateOf(0f) }
    val measurer = rememberTextMeasurer()
    val soundScale = remember(soundPeaks) { barScale(soundPeaks) }
    val musicScale = remember(musicPeaks) { barScale(musicPeaks) }

    /** where photo [from] would land if let go [dx] px from where it started */
    fun target(from: Int, dx: Float): Int {
        val centre = startsNow[from] + durNow[from] / 2 + dx / scale
        var idx = 0
        for (j in photos.indices) if (j != from && startsNow.getOrElse(j) { 0 } + durNow.getOrElse(j) { 0 } / 2 < centre) idx++
        return idx
    }

    BoxWithConstraints(Modifier.fillMaxWidth().height(206.dp)
        .pointerInput(Unit) {
            detectTapGestures { select(null) }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragStart = { scrub() }) { change, dx ->
                change.consume()
                seek((tNow - dx / scale).toLong().coerceIn(0, lenNow))
            }
        }
        .semantics {
            contentDescription = "Timeline"
            stateDescription = "${shortTime(t)} of ${shortTime(len)}"
            customActions = listOf(
                CustomAccessibilityAction("Back one second") { seek((tNow - 1000).coerceAtLeast(0)); true },
                CustomAccessibilityAction("On one second") { seek((tNow + 1000).coerceAtMost(lenNow)); true },
            )
        }) {
        val widthPx = constraints.maxWidth.toFloat()
        val centre = widthPx / 2
        fun x(ms: Long): Float = centre + (ms - t) * pxPerMs
        val rulerH = with(density) { 22.dp.toPx() }
        val photoTop = with(density) { 26.dp.toPx() }
        val photoH = with(density) { 58.dp.toPx() }
        val soundTop = with(density) { 92.dp.toPx() }
        val trackH = with(density) { 46.dp.toPx() }
        val musicTop = with(density) { 146.dp.toPx() }
        val radius = with(density) { 8.dp.toPx() }
        val labelStyle = Type.tiny.copy(color = T.muted, fontFeatureSettings = "tnum")

        // ruler and the sound tracks, drawn
        Canvas(Modifier.fillMaxSize()) {
            // a label every so many seconds, at least 60 dp apart
            val minGap = 60.dp.toPx() / pxPerMs
            val step = listOf(1000L, 2000L, 5000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L).firstOrNull { it >= minGap } ?: 300_000L
            val firstMs = ((t - centre / pxPerMs) / step).toLong().coerceAtLeast(0) * step
            var m = firstMs
            while (m <= len && x(m) < size.width + 40) {
                val px = x(m)
                drawLine(T.outlineVariant, Offset(px, rulerH - 6.dp.toPx()), Offset(px, rulerH), 1.dp.toPx())
                val half = m + step / 2
                if (half <= len) drawLine(T.outlineVariant, Offset(x(half), rulerH - 3.dp.toPx()), Offset(x(half), rulerH), 1.dp.toPx())
                val label = "%d:%02d".format(m / 60_000, m / 1000 % 60)
                val res = measurer.measure(label, labelStyle)
                drawText(res, topLeft = Offset(px - res.size.width / 2, 0f))
                m += step
            }
            val bar = 3.dp.toPx(); val gap = 1.5.dp.toPx()
            val a = x(0).coerceAtLeast(0f); val b = x(len).coerceAtMost(size.width)
            // the clip's sound
            if (b > a) {
                drawRoundRect(T.primaryContainer.copy(alpha = if (soundOn) 0.35f else 0.15f), Offset(x(0), soundTop), Size(len * pxPerMs, trackH), CornerRadius(radius))
                var px = a + bar
                while (px < b - bar) {
                    val t0 = (t + (px - centre) / pxPerMs).toLong()
                    val t1 = t0 + ((bar + gap) / pxPerMs).toLong().coerceAtLeast(10)
                    var p = 0f
                    var k = ((soundFrom + t0) / 10).toInt()
                    while (k <= ((soundFrom + t1) / 10).toInt()) { p = maxOf(p, soundPeaks.getOrElse(k) { 0f }); k++ }
                    val h = (p / soundScale).coerceIn(0.06f, 1f) * (trackH - 10.dp.toPx())
                    drawRoundRect(if (soundOn) T.primary else T.primary.copy(alpha = 0.35f), Offset(px, soundTop + (trackH - h) / 2), Size(bar * 0.7f, h), CornerRadius(1.dp.toPx()))
                    px += bar + gap
                }
            }
            // the song
            if (music != null && b > a) {
                val songEnd = (music.lengthMs - music.startMs).coerceAtMost(len)
                val e = x(songEnd).coerceAtMost(size.width)
                drawRoundRect(T.tertiaryContainer.copy(alpha = 0.5f), Offset(x(0), musicTop), Size(songEnd * pxPerMs, trackH), CornerRadius(radius))
                var px = a + bar
                while (px < e - bar) {
                    val t0 = (t + (px - centre) / pxPerMs).toLong()
                    val t1 = t0 + ((bar + gap) / pxPerMs).toLong().coerceAtLeast(10)
                    var p = 0f
                    var k = ((music.startMs + t0) / 10).toInt()
                    while (k <= ((music.startMs + t1) / 10).toInt()) { p = maxOf(p, musicPeaks.getOrElse(k) { 0f }); k++ }
                    // lower where the song is lowered for speech
                    val d = if (music.duck && !music.only && duck.isNotEmpty()) duck[(t0 / 10).toInt().coerceIn(0, duck.lastIndex)] else 1f
                    val h = ((p / musicScale) * d).coerceIn(0.06f, 1f) * (trackH - 10.dp.toPx())
                    drawRoundRect(T.tertiary, Offset(px, musicTop + (trackH - h) / 2), Size(bar * 0.7f, h), CornerRadius(1.dp.toPx()))
                    px += bar + gap
                }
            } else if (music == null) {
                val left = x(0).coerceAtLeast(8.dp.toPx()); val right = (size.width - 12.dp.toPx()).coerceAtMost(x(len).coerceAtLeast(left + 160.dp.toPx()))
                drawRoundRect(T.outlineVariant, Offset(left, musicTop), Size(right - left, trackH), CornerRadius(radius),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
            }
        }

        // the song's row: open the music sheet
        val musicLeft = with(density) { x(0).coerceAtLeast(8.dp.toPx()).toDp() }
        Row(Modifier.offset(x = if (music == null) musicLeft else 0.dp, y = 146.dp).height(46.dp)
            .then(if (music == null) Modifier.width(maxWidth - musicLeft - 12.dp) else Modifier.fillMaxWidth())
            .clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onMusic)
            .semantics { contentDescription = if (music == null) "Add music" else "Music: ${music.name}. Change the music." }
            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (music == null) {
                Icon(Icons.Outlined.MusicNote, null, tint = T.primary, modifier = Modifier.size(18.dp))
                Text("Add music", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 8.dp))
            }
        }

        // the photos
        photos.forEachIndexed { i, p ->
            val start = starts.getOrElse(i) { 0L }; val d = durations.getOrElse(i) { 0L }
            val lifted = lift == i
            val left = x(start) + if (lifted) liftDx else 0f
            val w = d * pxPerMs - with(density) { 3.dp.toPx() }
            if (!lifted && (left > widthPx || left + w < 0)) return@forEachIndexed
            val on = selected == i
            Box(Modifier.offset { IntOffset(left.roundToInt(), (photoTop - if (lifted) 8.dp.toPx() else 0f).roundToInt()) }
                .size(with(density) { w.coerceAtLeast(1f).toDp() }, 58.dp)
                .zIndex(if (lifted) 3f else if (on) 2f else 1f)
                .graphicsLayer { if (lifted) { scaleX = 1.06f; scaleY = 1.06f } }
                .then(if (lifted) Modifier.shadow(12.dp, RoundedCornerShape(8.dp)) else Modifier)
                .clip(RoundedCornerShape(8.dp)).background(T.raised)
                .then(if (on || lifted) Modifier.border(2.5.dp, T.primary, RoundedCornerShape(8.dp)) else Modifier)
                .pointerInput(p.uri) { detectTapGestures { val j = photos.indexOfFirst { it.uri == p.uri }; select(if (selectedNow == j) null else j) } }
                .pointerInput(p.uri) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { lift = photos.indexOfFirst { it.uri == p.uri }.takeIf { it >= 0 }; liftDx = 0f },
                        onDragEnd = {
                            val from = lift
                            if (from != null) { val to = target(from, liftDx); if (to != from) move(from, to) }
                            lift = null; liftDx = 0f
                        },
                        onDragCancel = { lift = null; liftDx = 0f },
                    ) { change, drag -> change.consume(); liftDx += drag.x }
                }
                .semantics {
                    contentDescription = "Photo ${i + 1} of ${photos.size}, ${"%.1f".format(d / 1000.0)} seconds"
                    this.selected = on
                    customActions = buildList {
                        if (i > 0) add(CustomAccessibilityAction("Move earlier") { onMove(i, i - 1); true })
                        if (i < photos.lastIndex) add(CustomAccessibilityAction("Move later") { onMove(i, i + 1); true })
                        if (i < photos.lastIndex) add(CustomAccessibilityAction("Half a second longer") { onResize(i, 500); true })
                        if (i < photos.lastIndex) add(CustomAccessibilityAction("Half a second shorter") { onResize(i, -500); true })
                    }
                }) {
                bitmaps[p.uri]?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                Text("%.1f s".format(d / 1000.0), style = Type.tiny.copy(color = T.text, fontWeight = FontWeight.SemiBold), maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(5.dp))
                        .background(T.ground.copy(alpha = 0.75f)).padding(horizontal = 5.dp, vertical = 1.dp))
            }
        }
        // the gap a moving photo would drop into
        lift?.let { from ->
            val to = target(from, liftDx)
            val others = photos.indices.filter { it != from }
            val at = if (to == 0) 0L else others.getOrNull(to - 1)?.let { starts[it] + durations[it] } ?: len
            val gx = x(at)
            Box(Modifier.offset { IntOffset((gx - 1.5.dp.toPx()).roundToInt(), (photoTop + 4.dp.toPx()).roundToInt()) }.size(3.dp, 50.dp)
                .zIndex(4f).clip(RoundedCornerShape(2.dp)).background(T.primary))
        }
        // between photos: the dissolve or fade, as a small diamond on the join
        if (between != StudioExport.Between.CUT && lift == null) for (i in 0 until photos.size - 1) {
            val jx = x(starts.getOrElse(i) { 0 } + durations.getOrElse(i) { 0 }) - with(density) { 1.5.dp.toPx() }
            if (jx < -20 || jx > widthPx + 20) continue
            Box(Modifier.offset { IntOffset((jx - 9.dp.toPx()).roundToInt(), (photoTop + 29.dp.toPx() - 9.dp.toPx()).roundToInt()) }
                .zIndex(2.5f).size(18.dp).rotate(45f).clip(RoundedCornerShape(4.dp)).background(T.ground).border(1.5.dp, T.outlineVariant, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(6.dp).clip(RoundedCornerShape(2.dp)).background(T.tertiary))
            }
        }
        // the selected photo's edges: drag them to change how long it shows
        selected?.takeIf { it in photos.indices && lift == null }?.let { i ->
            val s = starts.getOrElse(i) { 0L }; val e = s + durations.getOrElse(i) { 0L }
            listOf(i - 1 to s, i to e).forEach { (boundary, at) ->
                if (boundary < 0 || boundary >= photos.lastIndex) return@forEach
                val ex = x(at) - (if (at == e) with(density) { 3.dp.toPx() } else 0f)
                Box(Modifier.offset { IntOffset((ex - 20.dp.toPx()).roundToInt(), photoTop.roundToInt()) }.size(40.dp, 58.dp).zIndex(5f)
                    .pointerInput(boundary) {
                        var carry = 0f
                        detectHorizontalDragGestures(onDragStart = { carry = 0f }) { change, dx ->
                            change.consume()
                            carry += dx / scale
                            val step = carry.toLong()
                            if (step != 0L) { resize(boundary, step); carry -= step }
                        }
                    }
                    .semantics { contentDescription = if (at == e) "End of photo ${i + 1}. Drag to change its length." else "Start of photo ${i + 1}. Drag to change its length." },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(12.dp, 58.dp).clip(RoundedCornerShape(4.dp)).background(T.primary), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(2.dp, 18.dp).clip(CircleShape).background(T.onPrimary))
                    }
                }
            }
        }
        // add photos at the end
        val endX = x(len) + with(density) { 4.dp.toPx() }
        if (endX < widthPx) Box(Modifier.offset { IntOffset(endX.roundToInt(), photoTop.roundToInt()) }.size(46.dp, 58.dp)
            .clip(RoundedCornerShape(8.dp)).background(T.surfaceHigh).clickable(role = Role.Button, onClick = onAddPhotos)
            .semantics { contentDescription = "Add photos" }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.AddPhotoAlternate, null, tint = T.primary, modifier = Modifier.size(22.dp))
        }
        // the track names
        TrackLabel("Photos", Modifier.offset(y = 47.dp).zIndex(6f))
        TrackLabel(if (soundOn) "Clip sound" else "Clip sound · off", Modifier.offset(y = 106.dp).zIndex(6f))
        if (music != null) TrackLabel("Music", Modifier.offset(y = 160.dp).zIndex(6f))
        // the line: the moment the preview shows
        Canvas(Modifier.fillMaxSize().zIndex(7f)) {
            drawLine(Color.White, Offset(centre, 0f), Offset(centre, size.height), 2.dp.toPx())
            val tri = Path().apply { moveTo(centre - 7.dp.toPx(), 0f); lineTo(centre + 7.dp.toPx(), 0f); lineTo(centre, 9.dp.toPx()); close() }
            drawPath(tri, Color.White)
        }
    }
}

/**
 * The time frame: which part of the clip the video is. The whole clip's sound as a strip, with
 * yellow ends to drag; the start, length and end in hours, minutes and seconds, and buttons to
 * move the chosen end by a tenth of a second or a second.
 */
@Composable
private fun TrimTool(keptMs: Long, peaks: FloatArray, from: Long, to: Long, onChange: (Long, Long) -> Unit, onReset: () -> Unit, onDone: () -> Unit) {
    val scale = remember(peaks) { barScale(peaks) }
    var end by remember { mutableIntStateOf(0) } // 0: start, 1: end
    val fromNow by rememberUpdatedState(from)
    val toNow by rememberUpdatedState(to)
    val minLen = 1000L
    fun set(a: Long, b: Long) = onChange(a.coerceIn(0, b - minLen), b.coerceIn(a + minLen, keptMs))
    Text("Drag the yellow ends to choose where the video starts and stops. The clip in the list stays as it is.", style = Type.meta)
    Spacer(Modifier.height(12.dp))
    BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp)) {
        val w = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val wNow by rememberUpdatedState(w)
        Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) {
            drawRect(T.primaryContainer.copy(alpha = 0.35f))
            val bar = 3.dp.toPx(); val gap = 1.5.dp.toPx()
            var px = bar
            while (px < size.width - bar) {
                val t0 = (px / size.width * keptMs).toLong(); val t1 = ((px + bar + gap) / size.width * keptMs).toLong()
                var p = 0f
                for (k in (t0 / 10).toInt()..(t1 / 10).toInt()) p = maxOf(p, peaks.getOrElse(k) { 0f })
                val h = (p / scale).coerceIn(0.06f, 1f) * (size.height - 12.dp.toPx())
                drawRoundRect(T.primary, Offset(px, (size.height - h) / 2), Size(bar * 0.7f, h), CornerRadius(1.dp.toPx()))
                px += bar + gap
            }
            val a = from.toFloat() / keptMs * size.width; val b = to.toFloat() / keptMs * size.width
            drawRect(Color.Black.copy(alpha = 0.6f), Offset.Zero, Size(a, size.height))
            drawRect(Color.Black.copy(alpha = 0.6f), Offset(b, 0f), Size(size.width - b, size.height))
            drawRect(T.warning, Offset(a, 0f), Size(b - a, size.height), style = Stroke(2.dp.toPx()))
        }
        listOf(0 to from, 1 to to).forEach { (which, at) ->
            val px = at.toFloat() / keptMs * w
            Box(Modifier.offset { IntOffset((px - 22.dp.toPx()).roundToInt(), 0) }.size(44.dp, 64.dp)
                .pointerInput(which) {
                    var carry = 0f
                    detectHorizontalDragGestures(onDragStart = { end = which; carry = 0f }) { change, dx ->
                        change.consume()
                        carry += dx / wNow * keptMs
                        val step = carry.toLong()
                        if (step != 0L) {
                            if (which == 0) set(fromNow + step, toNow) else set(fromNow, toNow + step)
                            carry -= step
                        }
                    }
                }
                .semantics { contentDescription = if (which == 0) "Start of the video, ${hms(from)}" else "End of the video, ${hms(to)}" },
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(12.dp, 64.dp).clip(RoundedCornerShape(4.dp)).background(T.warning))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("00:00:00", style = Type.tiny); Text("The whole clip · ${hms(keptMs)}", style = Type.tiny); Text(hms(keptMs), style = Type.tiny)
    }
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple("Start", hms(from), 0), Triple("Length", hms(to - from), -1), Triple("End", hms(to), 1)).forEach { (label, value, which) ->
            val on = which == end
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) T.secondaryContainer else T.sunken)
                .then(if (which >= 0) Modifier.selectable(on, role = Role.RadioButton) { end = which } else Modifier)
                .padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(label, style = Type.tiny.copy(color = if (on) T.onSecondaryContainer else T.muted))
                Text(value, style = Type.monoSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (on) T.onSecondaryContainer else T.text))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("−1 s" to -1000L, "−0.1 s" to -100L, "+0.1 s" to 100L, "+1 s" to 1000L).forEach { (label, d) ->
            Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(T.surfaceHigh)
                .clickable(role = Role.Button) { if (end == 0) set(from + d, to) else set(from, to + d) }
                .semantics { contentDescription = "Move the ${if (end == 0) "start" else "end"} ${label.replace("−", "back ").replace("+", "on ")}" },
                contentAlignment = Alignment.Center) {
                Text(label, style = Type.body.copy(color = T.text2))
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onReset).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center) { Text("The whole clip", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium)) }
        Spacer(Modifier.weight(1f))
        PrimaryButton("Done", Icons.Outlined.TaskAlt, onClick = onDone)
    }
}

/**
 * The video just made, playing here: Share it, or go back to the timeline as it was.
 */
@Composable
private fun Viewer(made: Made, ratio: Float, onShare: () -> Unit, onEdit: () -> Unit) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    LaunchedEffect(playing) {
        while (playing) { view?.let { pos = it.currentPosition.toLong() }; delay(100) }
    }
    DisposableEffect(Unit) { onDispose { runCatching { view?.stopPlayback() } } }
    Column(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onEdit)
                .semantics { contentDescription = "Back to the timeline" }, contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, tint = T.text)
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                Text("Your video", style = Type.meta.copy(color = T.text2))
                Text(made.name, style = Type.cardTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoURI(made.uri ?: Uri.fromFile(made.file))
                    setOnPreparedListener { mp -> duration = mp.duration.toLong(); seekTo(1) }
                    setOnCompletionListener { playing = false; pos = duration }
                    view = this
                }
            }, modifier = Modifier.wrapContentSize().aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1f))
            if (!playing) Box(Modifier.size(64.dp).clip(CircleShape).background(T.ground.copy(alpha = 0.72f))
                .clickable(role = Role.Button) { view?.let { if (pos >= duration - 100) it.seekTo(0); it.start(); playing = true } }
                .semantics { contentDescription = "Play" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(32.dp))
            } else Box(Modifier.fillMaxSize().clickable(onClickLabel = "Pause", role = Role.Button) { view?.pause(); playing = false })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(shortTime(pos).substringBefore('.'), style = Type.monoSmall.copy(color = T.muted))
            Slider(pos.toFloat(), { v -> pos = v.toLong(); view?.seekTo(v.toInt()) }, valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = "Where in the video" },
                colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised))
            Text(shortTime(duration).substringBefore('.'), style = Type.monoSmall.copy(color = T.muted))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.TaskAlt, null, tint = Tints.ok.ink, modifier = Modifier.size(18.dp))
            Text(made.about, style = Type.body.copy(color = Tints.ok.ink), modifier = Modifier.padding(start = 8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton("Share", Icons.Outlined.Share, Modifier.weight(1f), height = 56.dp, onClick = onShare)
            OutlineButton("Keep editing", Icons.Outlined.Edit, Modifier.weight(1f), height = 56.dp, onClick = onEdit)
        }
    }
}

/** A tool on the bar along the bottom. */
@Composable
private fun ToolButton(label: String, icon: ImageVector, on: Boolean, busy: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp, 32.dp).clip(CircleShape).background(if (on) T.secondaryContainer else Color.Transparent), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = T.primary, strokeWidth = 2.dp)
            else Icon(icon, null, tint = if (on) T.onSecondaryContainer else T.text2, modifier = Modifier.size(20.dp))
        }
        Text(label, style = Type.tiny.copy(color = if (on) T.text else T.text2, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
            maxLines = 1, modifier = Modifier.padding(top = 3.dp))
    }
}

/**
 * Clip Studio: a short video of a clip made on this phone, for sharing straight away. A timeline
 * like a video editor's: the photos, each as wide as it shows, the clip's sound and a song, under
 * a fixed line in the middle; the preview above shows that moment and plays it all before export.
 * The photos come from the gallery or from the OBS recording itself (the PC takes them); they can
 * be moved, lengthened and shortened on the timeline. Then a shape (9:16, 1:1, 16:9), WhatsApp
 * size for a small file, a file name, and the video is made here and shown here. The real video
 * from the OBS recording is the PC's job: Get the real video on the clip sheet.
 */
@Composable
private fun ClipStudio(r: Recording, c: Clip, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val photos = remember { mutableStateListOf<StudioPhoto>() }
    val bitmaps = remember { mutableStateMapOf<Uri, Bitmap>() }
    var shape by remember { mutableStateOf(StudioExport.Shape.TALL) }
    var whatsApp by remember { mutableStateOf(false) }
    var fill by remember { mutableStateOf(true) }
    var zoom by remember { mutableStateOf(true) }
    var between by remember { mutableStateOf(StudioExport.Between.DISSOLVE) }
    var title by remember { mutableStateOf(c.note.trim()) }
    var source by remember { mutableStateOf(c) }
    var fetching by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf<Tool?>(null) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var t by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var pxPerSec by remember { mutableFloatStateOf(with(density) { 10.dp.toPx() }) }
    var progress by remember { mutableStateOf<Int?>(null) } // while making it
    var running by remember { mutableStateOf<Transformer?>(null) }
    var made by remember { mutableStateOf<Made?>(null) }
    var fileName by remember { mutableStateOf("") }
    var swapping by remember { mutableStateOf<Int?>(null) }

    // the clip's sound, all it keeps, and its loudness every 10 ms
    var sound by remember { mutableStateOf<File?>(null) }
    var soundPeaks by remember { mutableStateOf(FloatArray(0)) }
    var soundMissing by remember { mutableStateOf(false) }
    var trimFrom by remember { mutableLongStateOf(0L) }
    var trimTo by remember { mutableLongStateOf(c.keptMs) }
    LaunchedEffect(source) {
        sound = null; soundPeaks = FloatArray(0); soundMissing = false
        trimFrom = 0; trimTo = source.keptMs; t = 0
        val src = source
        val pieces = Director.clipAudio(r, src, src.startMs, src.endMs)
        val dir = File(context.cacheDir, "studio").apply { mkdirs() }
        val f = File(dir, "sound.m4a")
        val ok = pieces.isNotEmpty() && withContext(Dispatchers.IO) {
            ClipAudio.cut(pieces, src.startMs, src.endMs, f, src.cleanSkips().map { it.fromMs to it.toMs }, spareMs = 0)
        }
        if (!ok) { soundMissing = true; return@LaunchedEffect }
        sound = f
        soundPeaks = withContext(Dispatchers.Default) { readPeaks(f, src.keptMs) }
    }
    val len = (trimTo - trimFrom).coerceAtLeast(1)
    val durations = StudioExport.durations(len, photos.map { it.weight })
    val duck = remember(soundPeaks, trimFrom, trimTo) {
        StudioExport.duckCurve(soundPeaks.copyOfRange((trimFrom / 10).toInt().coerceIn(0, soundPeaks.size), (trimTo / 10).toInt().coerceIn(0, soundPeaks.size)))
    }

    // the song, copied here, and its loudness
    var music by remember { mutableStateOf<StudioExport.Music?>(null) }
    var musicFile by remember { mutableStateOf<File?>(null) }
    var musicPeaks by remember { mutableStateOf(FloatArray(0)) }
    var loadingMusic by remember { mutableStateOf(false) }

    // the photos, small, for the preview and the timeline
    LaunchedEffect(photos.toList()) {
        val want = photos.map { it.uri }.toSet()
        bitmaps.keys.filter { it !in want }.forEach { bitmaps.remove(it) }
        for (u in want) if (u !in bitmaps) withContext(Dispatchers.IO) { decodeSmall(context, u) }?.let { bitmaps[u] = it }
    }

    fun changed() { made = null }
    fun addPhotos(uris: List<Uri>) {
        photos.addAll(uris.filter { u -> photos.none { it.uri == u } }.take(20 - photos.size).map { StudioPhoto(it) })
        changed()
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { addPhotos(it) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val i = swapping; swapping = null
        if (uri != null && i != null && i in photos.indices) { photos[i] = photos[i].copy(uri = uri); changed() }
    }
    fun addFromGallery() {
        if (photos.size >= 20) { Director.toast("That's 20 photos already."); return }
        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val pickSong = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        loadingMusic = true
        scope.launch {
            val dir = File(context.cacheDir, "studio").apply { mkdirs() }
            val f = File(dir, "music-${System.currentTimeMillis()}")
            val got = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } ?: return@runCatching null
                    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { q ->
                        if (q.moveToFirst()) q.getString(0) else null
                    } ?: "Song"
                    val ms = MediaMetadataRetriever().run {
                        try { setDataSource(f.absolutePath); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { release() }
                    }
                    if (ms <= 0) null else name to ms
                }.getOrNull()
            }
            loadingMusic = false
            if (got == null) { f.delete(); Director.toast("That song can't be played here. Try an MP3 or M4A file."); return@launch }
            musicFile?.delete()
            musicFile = f
            val old = music
            music = StudioExport.Music(Uri.fromFile(f).toString(), got.first, got.second,
                only = old?.only ?: false, volume = old?.volume ?: 0.3f, duck = old?.duck ?: true, fade = old?.fade ?: true)
            musicPeaks = FloatArray(0)
            changed()
            musicPeaks = withContext(Dispatchers.Default) { readPeaks(f, minOf(got.second, 15 * 60_000L)) }
        }
    }
    DisposableEffect(Unit) { onDispose { running?.cancel(); musicFile?.delete() } }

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
    val clipName = if (source === c) clipTitle(r, c) else shared.firstOrNull { it.second === source }?.first?.name ?: clipTitle(r, c)

    /** about eight pictures from the OBS recording, spread over the video's part of the clip */
    fun fromRecording() {
        if (link != LinkState.CONNECTED) { Director.toast("Connect to the PC to take pictures from the recording."); return }
        val room = 20 - photos.size
        if (room <= 0) { Director.toast("That's 20 photos already."); return }
        val wanted = StudioExport.moments(source, trimFrom, trimTo, minOf(8, room)).mapNotNull { r.toObsFile(it) }
        if (wanted.isEmpty()) { Director.toast("This clip isn't in an OBS recording."); return }
        fetching = true
        scope.launch {
            val dir = File(context.cacheDir, "studio/frames")
            var error: String? = null
            for ((file, times) in wanted.groupBy({ it.first }, { it.second })) {
                val (got, err) = Director.fetchFrames(file, times, 1920, dir)
                if (err != null) error = err
                addPhotos(got.map { Uri.fromFile(it) })
            }
            fetching = false
            if (error != null) Director.toast(when (error) {
                "not_connected" -> "Connect to the PC to take pictures from the recording."
                "unknown_recording" -> "The PC can't find this recording. It may have been moved."
                "unknown_command" -> "Update OBS Director on the PC to take pictures from the recording."
                else -> "The PC couldn't take pictures from the recording."
            })
        }
    }

    /** [i] gets [d] ms more, [i]+1 as much less; each keeps half a second at least */
    fun resize(i: Int, d: Long) {
        val now = StudioExport.durations(len, photos.map { it.weight })
        if (i < 0 || i + 1 > now.lastIndex) return
        val a = now[i] + d; val b = now[i + 1] - d
        if (a < StudioExport.MIN_PHOTO_MS || b < StudioExport.MIN_PHOTO_MS) return
        now.forEachIndexed { j, v -> photos[j] = photos[j].copy(weight = when (j) { i -> a; i + 1 -> b; else -> v }.toFloat()) }
        changed()
    }
    fun move(from: Int, to: Int) {
        if (from !in photos.indices || to !in photos.indices || from == to) return
        // lengths stay with their photos
        val now = StudioExport.durations(len, photos.map { it.weight })
        val list = photos.mapIndexed { j, p -> p.copy(weight = now[j].toFloat()) }.toMutableList()
        val p = list.removeAt(from); list.add(to, p)
        photos.clear(); photos.addAll(list)
        selected = to
        changed()
    }

    // the preview's sound, in step with the line
    val preview = remember { PreviewSound() }
    DisposableEffect(Unit) { onDispose { preview.stop() } }
    LaunchedEffect(playing) {
        if (!playing) { preview.stop(); return@LaunchedEffect }
        ClipPlayer.stop()
        if (t >= len - 50) t = 0
        val t0 = t
        val m = music
        preview.play(sound, trimFrom + t0, if (m?.only == true) 0f else 1f, musicFile.takeIf { m != null }, (m?.startMs ?: 0) + t0,
            m?.let { StudioExport.musicGain(it, duck, t0, len) } ?: 0f)
        val start = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            t = (t0 + now - start).coerceAtMost(len)
            m?.let { preview.musicVolume(StudioExport.musicGain(it, duck, t, len)) }
            if (t >= len) { playing = false; break }
        }
    }
    LaunchedEffect(len) { if (t > len) t = len }

    fun suggestedName(): String {
        val day = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(r.startedAt))
        return StudioExport.fileName("${title.ifBlank { clipName }} $day")
    }

    fun export() {
        val f = sound ?: run { Director.toast("This clip's sound isn't saved on this phone."); return }
        if (photos.isEmpty()) { Director.toast("Add at least one photo first."); return }
        playing = false
        progress = 0
        val dir = File(context.cacheDir, "studio").apply { mkdirs() }
        val out = File(dir, "video.mp4").apply { delete() }
        val options = StudioExport.Options(photos.map { it.uri }, durations, shape, whatsApp, fill, zoom, between, title, music, duck)
        val wanted = fileName.ifBlank { suggestedName() }
        val about = listOfNotNull(shape.label, if (whatsApp) "WhatsApp size" else null)
        running = StudioExport.start(context, options, f, trimFrom, len, out, progress = { progress = it }) { err ->
            running = null
            if (err != null) { progress = null; Director.toast("Couldn't make the video ($err)."); return@start }
            scope.launch {
                val (name, uri) = withContext(Dispatchers.IO) {
                    val n = StudioExport.freeName(context, wanted)
                    n to StudioExport.saveToMovies(context, out, n)
                }
                val mb = "%.1f MB".format(out.length() / 1_000_000.0)
                progress = null; tool = null
                made = Made(out, uri, name, (listOf(if (uri != null) "Saved in OBS Director › Clip Studio" else "Made. Share it to keep it.") + about + mb).joinToString(" · "))
            }
        }
    }

    Dialog(onDismissRequest = { if (progress == null) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        BackHandler(enabled = tool != null && progress == null) { tool = null }
        BackHandler(enabled = made != null && tool == null) { made = null }
        Box(Modifier.fillMaxSize().background(T.ground)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                // the top bar: close, the clip (another from the booth list), Export
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { running?.cancel(); onClose() }
                        .semantics { contentDescription = "Close Clip Studio" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Close, null, tint = T.text)
                    }
                    Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                        .then(if (shared.isNotEmpty()) Modifier.clickable(role = Role.Button, onClickLabel = "Choose another clip") { tool = Tool.CLIP } else Modifier)
                        .semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f, fill = false)) {
                            Text("Clip Studio", style = Type.meta.copy(color = T.text2))
                            Text(clipName, style = Type.cardTitle.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (shared.isNotEmpty()) Icon(Icons.Outlined.ExpandMore, null, tint = T.text2, modifier = Modifier.padding(start = 2.dp).size(20.dp))
                    }
                    PrimaryButton("Export", Icons.Outlined.FileDownload, enabled = photos.isNotEmpty() && sound != null) {
                        playing = false; if (fileName.isBlank()) fileName = suggestedName(); tool = Tool.EXPORT
                    }
                }
                // the preview
                Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black)) {
                    StudioPreview(photos, durations, t, shape, fill, zoom, between, title, bitmaps, Modifier.fillMaxSize())
                    if (!playing && photos.isNotEmpty()) Box(Modifier.align(Alignment.Center).size(56.dp).clip(CircleShape).background(T.ground.copy(alpha = 0.72f))
                        .clickable(role = Role.Button) { playing = true }.semantics { contentDescription = "Play the preview" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    if (playing) Box(Modifier.fillMaxSize().clickable(onClickLabel = "Pause the preview", role = Role.Button) { playing = false })
                }
                // the shape, and WhatsApp size
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Segments(StudioExport.Shape.entries.map { it.label }, shape.label, "Shape", Modifier.width(200.dp), height = 40) { l ->
                        shape = StudioExport.Shape.entries.first { it.label == l }; changed()
                    }
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
                        .background(if (whatsApp) Tints.ok.bg else Color.Transparent)
                        .then(if (whatsApp) Modifier else Modifier.border(1.dp, T.outlineVariant, RoundedCornerShape(20.dp)))
                        .toggleable(whatsApp, role = Role.Switch) { whatsApp = it; changed() }
                        .semantics { contentDescription = "WhatsApp size: a small file that sends quickly" }
                        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null, tint = if (whatsApp) Tints.ok.ink else T.text, modifier = Modifier.size(16.dp))
                        Text("WhatsApp size", style = Type.meta.copy(color = if (whatsApp) Tints.ok.ink else T.text, fontWeight = if (whatsApp) FontWeight.SemiBold else FontWeight.Normal),
                            modifier = Modifier.padding(start = 6.dp))
                    }
                }
                // play, the time, zoom the timeline
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(T.surfaceHighest)
                        .clickable(role = Role.Button, enabled = photos.isNotEmpty()) { playing = !playing }
                        .semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
                        Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.text)
                    }
                    Text(shortTime(t), style = Type.monoSmall.copy(color = T.text, fontWeight = FontWeight.Medium), modifier = Modifier.padding(start = 12.dp))
                    Text(" / ${shortTime(len)}", style = Type.monoSmall.copy(color = T.muted))
                    if (sound == null && !soundMissing) CircularProgressIndicator(Modifier.padding(start = 10.dp).size(16.dp), color = T.primary, strokeWidth = 2.dp)
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { pxPerSec = (pxPerSec / 1.5f).coerceAtLeast(with(density) { 1.dp.toPx() }) }
                        .semantics { contentDescription = "Zoom the timeline out" }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.ZoomOut, null, tint = T.text2) }
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { pxPerSec = (pxPerSec * 1.5f).coerceAtMost(with(density) { 120.dp.toPx() }) }
                        .semantics { contentDescription = "Zoom the timeline in" }, contentAlignment = Alignment.Center) { Icon(Icons.Outlined.ZoomIn, null, tint = T.text2) }
                }
                if (soundMissing) Text("This clip's sound isn't saved on this phone, so it can't be made into a video here.",
                    style = Type.meta.copy(color = T.negative), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                Timeline(photos, durations, len, t, pxPerSec / 1000f, bitmaps, selected, between, soundPeaks, trimFrom, music?.only != true,
                    music, musicPeaks, duck,
                    onSeek = { t = it }, onScrub = { playing = false }, onSelect = { selected = it },
                    onResize = { i, d -> resize(i, d) }, onMove = { a, b -> move(a, b) },
                    onAddPhotos = { addFromGallery() }, onMusic = { tool = Tool.MUSIC })
                // what can be done with the selected photo, or a hint
                val sel = selected?.takeIf { it in photos.indices }
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (sel != null) {
                        Text("Photo ${sel + 1} · ${"%.1f".format(durations.getOrElse(sel) { 0L } / 1000.0)} s", style = Type.body.copy(fontWeight = FontWeight.Medium),
                            modifier = Modifier.padding(start = 4.dp).weight(1f), maxLines = 1)
                        listOf(Triple(Icons.Outlined.ChevronLeft, "Move photo ${sel + 1} earlier", sel > 0), Triple(Icons.Outlined.ChevronRight, "Move photo ${sel + 1} later", sel < photos.lastIndex))
                            .forEachIndexed { k, (icon, label, ok) ->
                                Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, enabled = ok) { move(sel, if (k == 0) sel - 1 else sel + 1) }
                                    .semantics { contentDescription = label }, contentAlignment = Alignment.Center) { Icon(icon, null, tint = if (ok) T.text else T.outlineVariant) }
                            }
                        Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(T.secondaryContainer)
                            .clickable(role = Role.Button) { swapping = sel; pickOne.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                            .padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                            Text("Swap", style = Type.body.copy(color = T.onSecondaryContainer, fontWeight = FontWeight.Medium))
                        }
                        Box(Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
                            .clickable(role = Role.Button) { photos.removeAt(sel); selected = null; changed() }
                            .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                            Text("Remove", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium))
                        }
                    } else Text(if (photos.isEmpty()) "Add photos from your gallery, or pictures the PC takes from the recording."
                        else "Tap a photo to change its length · hold and drag to move it", style = Type.meta, modifier = Modifier.padding(start = 4.dp))
                }
                // the tools
                Row(Modifier.fillMaxWidth().background(T.ground).padding(horizontal = 4.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceAround) {
                    ToolButton("Photos", Icons.Outlined.Image, false, modifier = Modifier.weight(1f)) { addFromGallery() }
                    ToolButton("From video", Icons.Outlined.VideoLibrary, false, busy = fetching, modifier = Modifier.weight(1f)) { if (!fetching) fromRecording() }
                    ToolButton("Music", Icons.Outlined.MusicNote, tool == Tool.MUSIC || music != null, busy = loadingMusic, modifier = Modifier.weight(1f)) { tool = Tool.MUSIC }
                    ToolButton("Between", Icons.Outlined.Theaters, tool == Tool.BETWEEN, modifier = Modifier.weight(1f)) { tool = Tool.BETWEEN }
                    ToolButton("Title", Icons.Outlined.TextFields, tool == Tool.TITLE, modifier = Modifier.weight(1f)) { tool = Tool.TITLE }
                    ToolButton("Trim", Icons.Outlined.ContentCut, tool == Tool.TRIM || trimFrom > 0 || trimTo < source.keptMs, modifier = Modifier.weight(1f)) { playing = false; tool = Tool.TRIM }
                }
            }

            when (tool) {
                Tool.CLIP -> StudioSheet("Clip", "Make the video of this clip, or of one on the booth's shared list.", { tool = null }) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.sunken)) {
                        val rows = listOf(Triple("This clip", clipTitle(r, c), c)) + shared.map { (b, clip) ->
                            Triple(b.name, "by ${b.by.ifBlank { "the booth" }} · ${clipLength(b.keptMs)}", clip)
                        }
                        rows.forEach { (name, sub, clip) ->
                            val on = source === clip
                            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .selectable(on, role = Role.RadioButton) {
                                    if (!on) { source = clip; title = clip.note.trim(); fileName = ""; changed() }
                                    tool = null
                                }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(on, null, colors = RadioButtonDefaults.colors(selectedColor = T.primary, unselectedColor = T.text2))
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text(name, style = Type.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(sub, style = Type.support, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    Text("Their sound comes from this phone's recording of the service.", style = Type.meta, modifier = Modifier.padding(top = 8.dp))
                }
                Tool.MUSIC -> StudioSheet("Music", "A song from this phone, under the clip or instead of it.", { tool = null }) {
                    val m = music
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.sunken).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(T.tertiaryContainer), contentAlignment = Alignment.Center) {
                            if (loadingMusic) CircularProgressIndicator(Modifier.size(20.dp), color = T.tertiary, strokeWidth = 2.dp)
                            else Icon(Icons.Outlined.MusicNote, null, tint = T.tertiary)
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(m?.name ?: "No song yet", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (m == null) "MP3, M4A or any song file on this phone" else "${clipLength(m.lengthMs)} · starts at ${shortTime(m.startMs).substringBefore('.')}", style = Type.meta)
                        }
                        Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button) { pickSong.launch("audio/*") }
                            .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                            Text(if (m == null) "Choose" else "Change", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium))
                        }
                    }
                    if (m != null) {
                        Text("The clip's sound", style = Type.body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                        Segments(listOf("Keep, music under it", "Music only"), if (m.only) "Music only" else "Keep, music under it", "The clip's sound") { l ->
                            val only = l == "Music only"
                            music = m.copy(only = only, volume = if (only && m.volume < 0.6f) 1f else if (!only && m.only) 0.3f else m.volume); changed()
                        }
                        Text("Music volume", style = Type.body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Quiet", style = Type.meta)
                            Slider(m.volume, { music = m.copy(volume = it); changed() }, modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                                .semantics { contentDescription = "Music volume" },
                                colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised))
                            Text("Loud", style = Type.meta)
                        }
                        val room = (m.lengthMs - len).coerceAtLeast(0)
                        if (room > 1000) {
                            Text("Start the song at ${shortTime(m.startMs).substringBefore('.')}", style = Type.body.copy(fontWeight = FontWeight.Medium))
                            Slider(m.startMs.toFloat(), { music = m.copy(startMs = (it / 1000).roundToInt() * 1000L); changed() }, valueRange = 0f..room.toFloat(),
                                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Where the song starts" },
                                colors = SliderDefaults.colors(thumbColor = T.tertiary, activeTrackColor = T.tertiary, inactiveTrackColor = T.raised))
                        }
                        SwitchRow("Lower the music while someone speaks", m.duck && !m.only, "So the words stay clear", enabled = !m.only) { music = m.copy(duck = it); changed() }
                        SwitchRow("Fade the music in and out", m.fade) { music = m.copy(fade = it); changed() }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) {
                                music = null; musicFile?.delete(); musicFile = null; musicPeaks = FloatArray(0); changed(); tool = null
                            }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                Text("Remove music", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium))
                            }
                            Spacer(Modifier.weight(1f))
                            PrimaryButton("Listen", Icons.Outlined.PlayArrow) { tool = null; playing = true }
                        }
                    }
                }
                Tool.BETWEEN -> StudioSheet("Between photos", null, { tool = null }) {
                    Segments(StudioExport.Between.entries.map { it.label }, between.label, "Between photos") { l ->
                        between = StudioExport.Between.entries.first { it.label == l }; changed()
                    }
                    Text(when (between) {
                        StudioExport.Between.DISSOLVE -> "Each photo melts into the next."
                        StudioExport.Between.FADE -> "Each photo fades to black and the next fades in."
                        StudioExport.Between.CUT -> "Straight from one photo to the next."
                    }, style = Type.meta, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
                    Text("Photos", style = Type.body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(bottom = 8.dp))
                    Segments(listOf("Fill", "Fit"), if (fill) "Fill" else "Fit", "Photos") { fill = it == "Fill"; changed() }
                    Text(if (fill) "Each photo fills the frame; its edges may be cropped." else "All of each photo shows, with black bars if it doesn't fit.",
                        style = Type.meta, modifier = Modifier.padding(top = 6.dp))
                    SwitchRow("Slow zoom", zoom, "Each photo pushes in a little as it shows") { zoom = it; changed() }
                }
                Tool.TITLE -> StudioSheet("Title", "Shown on the first photo.", { tool = null }) {
                    PillField(title, { title = it.take(80); changed() }, "Title on the first photo")
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                        if (title.isNotEmpty()) Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) { title = ""; changed() }
                            .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                            Text("No title", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium))
                        }
                        Spacer(Modifier.weight(1f))
                        PrimaryButton("Done", Icons.Outlined.TaskAlt) { tool = null }
                    }
                }
                Tool.TRIM -> StudioSheet("Time frame", null, { tool = null }) {
                    TrimTool(source.keptMs, soundPeaks, trimFrom, trimTo,
                        onChange = { a, b -> trimFrom = a; trimTo = b; changed() },
                        onReset = { trimFrom = 0; trimTo = source.keptMs; changed() },
                        onDone = { tool = null })
                }
                Tool.EXPORT -> StudioSheet("Export", listOfNotNull(clipLength(len), "${photos.size} photo${if (photos.size == 1) "" else "s"}",
                    between.label.lowercase().takeIf { photos.size > 1 }, music?.let { if (it.only) "music only" else "music under the clip" }).joinToString(" · "),
                    { if (progress == null) tool = null }) {
                    val p = progress
                    // the time frame, to change it before making the video
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.sunken).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Time frame", style = Type.tiny)
                            Text("${hms(trimFrom)} – ${hms(trimTo)} · ${clipLength(len)}", style = Type.monoSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
                        }
                        Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, enabled = p == null) { tool = Tool.TRIM }
                            .padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                            Text("Change", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium))
                        }
                    }
                    Text("File name", style = Type.body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(T.sunken)
                        .border(2.dp, T.primary, RoundedCornerShape(12.dp)).padding(start = 14.dp, end = if (fileName.isNotEmpty() && p == null) 4.dp else 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        BasicTextField(fileName, { fileName = it.take(100) }, Modifier.weight(1f).semantics { contentDescription = "File name" },
                            enabled = p == null, singleLine = true, textStyle = Type.bodyLarge.copy(color = T.text), cursorBrush = SolidColor(T.primary))
                        Text(".mp4", style = Type.body.copy(color = T.muted))
                        if (fileName.isNotEmpty() && p == null) Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { fileName = "" }
                            .semantics { contentDescription = "Clear the file name" }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Close, null, tint = T.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text("If that name is taken, it's saved with (2) after it.", style = Type.meta, modifier = Modifier.padding(top = 6.dp))
                    Text("Shape", style = Type.body.copy(fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                    Segments(StudioExport.Shape.entries.map { it.label }, shape.label, "Shape") { l -> if (p == null) { shape = StudioExport.Shape.entries.first { it.label == l }; changed() } }
                    Text(shape.hint, style = Type.meta, modifier = Modifier.padding(top = 6.dp))
                    val small = shape.size(true); val full = shape.size(false)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(if (whatsApp) Tints.ok.bg else T.sunken)
                        .toggleable(whatsApp, enabled = p == null, role = Role.Switch) { whatsApp = it; changed() }
                        .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null, tint = if (whatsApp) Tints.ok.ink else T.text2)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text("WhatsApp size", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = if (whatsApp) Tints.ok.ink else T.text))
                            Text("${small.w} × ${small.h} · about ${StudioExport.sizeLabel(StudioExport.estimateBytes(len, shape, true))} instead of ${StudioExport.sizeLabel(StudioExport.estimateBytes(len, shape, false))}",
                                style = Type.meta.copy(color = if (whatsApp) Tints.ok.ink.copy(alpha = 0.85f) else T.muted))
                        }
                        Switch(whatsApp, null, colors = switchColors())
                    }
                    if (!whatsApp) Text("Full quality: ${full.w} × ${full.h}.", style = Type.meta, modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(16.dp))
                    if (p != null) {
                        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                            liveRegion = LiveRegionMode.Polite; contentDescription = "Making the video, $p percent"
                        }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Making the video · $p%", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                                Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button) {
                                    running?.cancel(); running = null; progress = null
                                }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                    Text("Stop", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium))
                                }
                            }
                            LinearProgressIndicator({ p / 100f }, Modifier.fillMaxWidth().height(8.dp).clip(CircleShape), color = T.primary, trackColor = T.raised)
                        }
                    } else PrimaryButton("Export video", Icons.Outlined.FileDownload, Modifier.fillMaxWidth(), enabled = photos.isNotEmpty() && sound != null, height = 56.dp) { export() }
                }
                null -> {}
            }

            made?.takeIf { tool == null }?.let { m ->
                Viewer(m, shape.ratio, onShare = { ShareOut.open(context, m.file, "video/mp4", "Share this video") }, onEdit = { made = null })
            }
        }
    }
}

