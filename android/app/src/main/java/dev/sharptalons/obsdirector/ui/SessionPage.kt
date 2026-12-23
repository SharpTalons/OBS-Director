package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * A session's own page (mock-ups A2–A9, B1–B4, U1–U3): opened by tapping a session row on
 * Recordings. Three levels, each with its own border: the Session card (length, clips, how many
 * are extracted, where the clips fall, and the clip list button), the numbered clips, and inside
 * a clip anything it has made: its video on this phone.
 */

/** The dashed row on Recordings for a session with no clips and no OBS recording (A7). */
@Composable
internal fun QuietSessionRow(r: Recording, keepDays: Int, onOpen: () -> Unit) {
    val dash = T.outline
    val length = r.durationMs.takeIf { it > 0 } ?: (r.segments.maxOfOrNull { it.endMs } ?: 0L)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .drawBehind {
            drawRoundRect(dash, cornerRadius = CornerRadius(24.dp.toPx()),
                style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
        }
        .clickable(role = Role.Button, onClickLabel = "Open") { onOpen() }.padding(start = 12.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Level.session.bg), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Mic, null, tint = Level.session.ink, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(recordingTitle(r), style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (r.segments.isEmpty()) "No sound · no clips yet" else BoothClock.hms(length) + " · On this phone · no clips yet", style = Type.body.copy(fontSize = 13.sp, color = T.text2, fontFeatureSettings = "tnum"),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (keepDays > 0) "Kept until " + keptUntil(r.startedAt, keepDays, short = false) else "Kept until you delete it",
                style = Type.body.copy(fontSize = 13.sp, color = Color(0xFFF2C46B)))
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = T.text2, modifier = Modifier.size(24.dp))
    }
}

internal fun isQuietSession(r: Recording) = r.session && !r.live && r.clips.isEmpty() && r.obs.isEmpty()

private fun keptUntil(startedAt: Long, days: Int, short: Boolean): String {
    if (days <= 0) return "Forever"
    return SimpleDateFormat(if (short) "d MMM" else "d MMMM", Locale.getDefault()).format(Date(startedAt + days * 86_400_000L))
}

internal fun mbText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
    else -> "${maxOf(1, bytes / 1000)} kB"
}

// ------------------------------------------------------------------ pieces

@Composable
internal fun PageTop(day: String, title: String, onBack: () -> Unit, play: (() -> Unit)?, playing: Boolean, onMore: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RoundIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            Text(day, style = Type.small.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, style = Type.body.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (play != null) RoundIcon(if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, if (playing) "Stop" else "Play the whole recording", play)
        if (onMore != null) RoundIcon(Icons.Outlined.MoreVert, "More about this recording", onMore)
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) { Icon(icon, null, tint = T.text) }
}

@Composable
internal fun SectionLabel(text: String, color: Color = T.muted) {
    Text(text.uppercase(), style = Type.label.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.96.sp, color = color),
        modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 8.dp).semantics { heading() })
}

/** Download to phone: the extracted video from the PC, at 720p, 1080p or as extracted. */
@Composable
internal fun DownloadSheet(obsFile: String, clipId: String, job: VideoJob, heading: String, title: String, lengthMs: Long, onDismiss: () -> Unit) {
    ToggleSheet("Download to phone", heading + " · " + clipLength(lengthMs),
        listOf(qualityToggle(lengthMs)),
        button = "Download to phone", icon = Icons.Outlined.FileDownload,
        note = "It goes to " + dev.sharptalons.obsdirector.core.SavedFiles.where(dev.sharptalons.obsdirector.core.SavedFiles.VIDEOS) + " on this phone, and stays on the PC too.",
        onGo = { picked -> PhoneVideos.get(obsFile, clipId, job, picked.getValue("quality"), title, lengthMs) }, onDismiss = onDismiss)
}

/** The quality toggle, the same in Extract and Download: 720p, 1080p or the original as extracted. */
internal fun qualityToggle(lengthMs: Long, shownWhen: (Map<String, String>) -> Boolean = { true }) =
    Toggle("quality", "Quality", listOf("720" to "720p", "1080" to "1080p", "full" to "Original"), "720",
        hint = { q -> "About ${mbText(PhoneVideos.estimate(lengthMs, q))}. " + when (q) {
            "720" -> "Good for WhatsApp, Status and Reels."
            "1080" -> "Sharp, for YouTube and Facebook."
            else -> "As the PC extracted it, full camera quality. For editing."
        } }, shownWhen = shownWhen)

/**
 * Extract video using clip, in one sheet of toggles: when (now or after the service), then, for
 * the controller, whether it comes to this phone by itself once it's ready, and at what quality.
 * [onGo] gets now or not, and the quality to send it at ("720", "1080", "full"), or null for later.
 */
@Composable
internal fun ExtractSheet(obsFile: String, n: Int?, clip: Clip, lengthMs: Long, recording: Boolean, controller: Boolean,
                          onGo: (now: Boolean, send: String?) -> Unit, onDismiss: () -> Unit, sendFirst: String = "later") {
    val toggles = buildList {
        add(Toggle("when", "When", listOf("now" to "Now", "after" to "After the service"), if (recording) "after" else "now",
            hint = { w -> if (w == "now") "Ready in about ${maxOf(1, lengthMs / 60_000)} min. The PC works harder" + (if (recording) " while OBS records." else ".")
                else "Starts when OBS stops recording and streaming." }))
        if (controller) {
            add(Toggle("send", "Send to this phone", listOf("later" to "Later", "ready" to "When it's ready"), sendFirst,
                hint = { w -> if (w == "later") "It stays on the PC. Tap Download on the clip when you want it." else "It comes by itself. You don't need to do anything." }))
            add(qualityToggle(lengthMs) { it["send"] == "ready" })
        }
    }
    ToggleSheet(if (controller) "Extract video using clip" + (n?.let { " · Clip $it" } ?: "") else "Ask for the video",
        (if (controller) "" else "The controller approves it. ") + "Cut from the OBS recording on the PC, full camera quality, " + clipLength(lengthMs),
        toggles, button = if (controller) "Extract video using clip" else "Ask for it", icon = Icons.Outlined.Laptop,
        onGo = { picked -> onGo(picked["when"] == "now", if (picked["send"] == "ready") picked["quality"] else null) }, onDismiss = onDismiss)
}

/** One row of a [ToggleSheet]: a label, two or three choices side by side, and a line about the one picked. */
internal class Toggle(val id: String, val label: String, val options: List<Pair<String, String>>, val initial: String,
                      val hint: (String) -> String? = { null }, val shownWhen: (Map<String, String>) -> Boolean = { true })

/** A sheet of toggle rows and one big button, as a bottom sheet (or in place, for screenshots). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToggleSheet(title: String, body: String, toggles: List<Toggle>, button: String, icon: ImageVector,
                         onGo: (Map<String, String>) -> Unit, onDismiss: () -> Unit, note: String? = null) {
    if (PickSheetInline.on) { ToggleBody(title, body, toggles, button, icon, note, onGo, onDismiss); return }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        ToggleBody(title, body, toggles, button, icon, note, onGo, onDismiss)
    }
}

@Composable
private fun ToggleBody(title: String, body: String, toggles: List<Toggle>, button: String, icon: ImageVector, note: String?,
                       onGo: (Map<String, String>) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(toggles.associate { it.id to it.initial }) }
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
            Text(title, style = Type.body.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium))
            Text(body, style = Type.body.copy(color = T.text2))
        }
        toggles.filter { it.shownWhen(picked) }.forEach { t ->
            val now = picked[t.id] ?: t.initial
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t.label, style = Type.meta.copy(color = T.text2, fontWeight = FontWeight.SemiBold))
                // the choices side by side in one rounded track; the picked one filled
                Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(T.surfaceHigh).padding(4.dp)
                    .semantics { contentDescription = t.label },
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    t.options.forEach { (id, label) ->
                        val on = now == id
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(20.dp)).background(if (on) T.primary else Color.Transparent)
                            .clickable(role = Role.RadioButton) { picked = picked + (t.id to id) }.semantics { selected = on },
                            contentAlignment = Alignment.Center) {
                            Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (on) T.onPrimary else T.text), maxLines = 1)
                        }
                    }
                }
                t.hint(now)?.let { Text(it, style = Type.meta.copy(color = T.text2)) }
            }
        }
        if (note != null) Text(note, style = Type.meta.copy(color = T.text2))
        Row(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(20.dp)).background(T.primary)
            .clickable(role = Role.Button) { onGo(picked); onDismiss() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            Icon(icon, null, tint = T.onPrimary, modifier = Modifier.size(24.dp))
            Text(button, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary))
        }
    }
}

/** A frame from the video, read once off the main thread. */
@Composable
internal fun rememberFrame(path: String, stamp: Long): ImageBitmap? = produceState<ImageBitmap?>(null, path, stamp) {
    value = withContext(Dispatchers.IO) {
        runCatching {
            val m = MediaMetadataRetriever()
            try {
                m.setDataSource(path)
                m.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.asImageBitmap()
            } finally { m.release() }
        }.getOrNull()
    }
}.value

/** The video box inside a clip (B1, D1): indented, a blue edge (amber when its sound changed), the picture and details; a tap opens its choices. */
@Composable
internal fun VideoBox(v: PhoneVideo, onOpen: () -> Unit, warn: String? = null, onFix: () -> Unit = {}) {
    val frame = rememberFrame(v.path, v.savedAt)
    val edited = v.additions.isNotEmpty()
    val edge = if (warn != null) Tints.amber.ink else Level.videoLine
    Column(Modifier.padding(start = 18.dp).fillMaxWidth().clip(RoundedCornerShape(4.dp, 14.dp, 14.dp, 4.dp)).background(T.surfaceHigh)
        .drawBehind { drawRect(edge, size = size.copy(width = 3.dp.toPx())) }
        .padding(start = 13.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Choose what to do with the video") { onOpen() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(128.dp, 72.dp).clip(RoundedCornerShape(10.dp))
                .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF1F5A54), Color(0xFF0C1F1D)))), contentAlignment = Alignment.Center) {
                if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0xB30A0C10)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                if (v.lengthMs > 0) Text(clipLength(v.lengthMs), style = Type.tiny.copy(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xA6000000))
                        .padding(horizontal = 4.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(v.name.removeSuffix(".mp4").ifBlank { "Video" }, style = Type.body.copy(fontWeight = FontWeight.SemiBold, lineHeight = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text((if (edited) "Edited " + whenText(v.savedAt) else "From the PC") + " · " + mbText(v.bytes) +
                    (if (v.quality == "720") " · 720p" else " · full size"), style = Type.small.copy(color = T.text2), maxLines = 2)
                Text(if (edited) v.additions.joinToString(", ").replaceFirstChar { it.uppercaseChar() } else "Nothing added yet", style = Type.small.copy(color = T.text2), maxLines = 1)
            }
        }
        if (warn != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Tints.amber.bg).clickable(role = Role.Button, onClick = onFix)
            .heightIn(min = 40.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.ContentCut, null, tint = Tints.amber.ink, modifier = Modifier.size(18.dp))
            Text(warn, style = Type.meta.copy(fontWeight = FontWeight.SemiBold, color = Tints.amber.ink), modifier = Modifier.weight(1f))
            Text("Save it again ›", style = Type.meta.copy(fontWeight = FontWeight.SemiBold, color = Color(0xFFFFD98F),
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline))
        }
    }
}

/** For screenshots: sheets drawn in place instead of over the screen. */
internal object PickSheetInline { var on = false }

/**
 * Opens a clip's video (B3, B4) in the app's one video player ([VideoNow]), or with [audioFirst]
 * goes straight to its sound in the sound player. The caller's state is cleared at once: the
 * player belongs to the app's frame, so it stays while you move about.
 */
@Composable
internal fun VideoPlayer(v: PhoneVideo, top: String, title: String, audioFirst: Boolean, r: Recording?, c: Clip?, onEditVideo: () -> Unit, onEditAudio: () -> Unit,
                        onShare: () -> Unit, onClose: () -> Unit) {
    LaunchedEffect(v.path, audioFirst) {
        if (audioFirst && r != null && c != null) {
            VideoNow.close()
            val key = clipKey(r, c)
            PlayerUi.openWhenPlaying(key)
            playClip(r, c, key)
        } else VideoNow.open(VideoNow.Item(v, top, title, r, c, { VideoNow.close(); onEditVideo() }, { VideoNow.close(); onEditAudio() }, onShare))
        onClose()
    }
}

/**
 * The full video player: the picture, a seek bar, back and forward 5 s, Mini (the small player
 * above the tabs) and one switch: Video or Audio only. Audio only stops the picture and the sound
 * carries on from the same moment in the sound player. The button under it is Edit video.
 */
@Composable
internal fun FullVideo(i: VideoNow.Item) = FullVideoSheet(i)

