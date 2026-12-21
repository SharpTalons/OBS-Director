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

/** One clip on the page: its session entry, the clip as the phone keeps it, and its part in the OBS recording (file times). */
private data class PageClip(val r: Recording, val c: Clip, val inFile: Clip, val n: Int, val by: String, val sig: String?)

/** A session with OBS behind it: [o], its clips from every entry on this phone. */
@Composable
internal fun SessionPage(o: ObsRecording, all: List<Recording>, hasSound: Boolean, onDetails: () -> Unit, onClose: () -> Unit, inline: Boolean = false) {
    val context = LocalContext.current
    LaunchedEffect(o.file) { Booth.load(o.file) }
    val lists by Booth.lists.collectAsState()
    val jobs by Booth.jobs.collectAsState()
    val phone by PhoneVideos.videos.collectAsState()
    val coming by PhoneVideos.coming.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val status by Director.status.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val playback by ClipPlayer.playback.collectAsState()
    val playingKey = if (playback.playing) playback.key else null

    val booth = lists[o.file].orEmpty()
    val clips = remember(all, booth) {
        all.flatMap { r -> r.forObsFile(o.file).clips.mapNotNull { fc -> r.clips.firstOrNull { it.id == fc.id }?.let { r to it to fc } } }
            .sortedBy { it.second.startMs }
            .mapIndexed { i, (rc, fc) ->
                val on = booth.firstOrNull { it.id == fc.id }
                PageClip(rc.first, rc.second, fc, on?.n ?: (i + 1), on?.by?.ifBlank { null } ?: settings.deviceName.ifBlank { "This phone" }, on?.sig)
            }
    }
    val videos = remember(jobs, o.file) { Booth.latestVideos(o.file, jobs) }
    val extracted = clips.count { videos[it.c.id]?.done == true }

    var extractFor by remember { mutableStateOf<PageClip?>(null) }
    var phoneFor by remember { mutableStateOf<PageClip?>(null) }
    var videoFor by remember { mutableStateOf<String?>(null) } // a phone video's key: its pop-up
    var watch by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // key, audio only
    var deleteVideo by remember { mutableStateOf<String?>(null) }

    // inline: drawn in place (screenshots); else a full-screen page of its own
    val frame: @Composable (@Composable () -> Unit) -> Unit = { content ->
        if (inline) content() else Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { content() }
    }
    frame {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize()) {
                // a listener's page is their own clips (U1): "My clips", under the date and the session's name
                PageTop(day = recordingDay(o.startedAt) + " · " + o.file.substringAfterLast('/').substringAfterLast('\\'),
                    title = o.baseName,
                    onBack = onClose,
                    play = if (hasSound) ({ if (playingKey == "aac:${o.file}") ClipPlayer.stop() else playAac(o.file) }) else null,
                    playing = playingKey == "aac:${o.file}", onMore = onDetails)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item("session") {
                        SectionLabel("Session", Level.session.ink)
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).border(1.dp, Color(0xFF3A3D44), RoundedCornerShape(24.dp))
                            .background(T.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Stat(BoothClock.hms(o.durationMs), if (o.live) "So far" else "Length", Modifier.weight(1f))
                                Stat("${clips.size}", if (controller) (if (clips.size == 1) "Clip" else "Clips") else "My clips", Modifier.weight(1f))
                                if (controller) Stat("$extracted", "Extracted", Modifier.weight(1f)) else ListenerStat(Modifier.weight(1f))
                            }
                            if (clips.isNotEmpty()) ClipStrip(maxOf(o.durationMs, clips.maxOf { it.inFile.endMs }), clips.map { it.inFile.startMs to it.inFile.endMs })
                            SendList(o.file, clips.map { it.c.id })
                        }
                    }
                    item("clips-label") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionLabel("Clips", Level.clipSoft.ink)
                            Text("${clips.size}", style = Type.label.copy(fontWeight = FontWeight.Bold, color = T.text2),
                                modifier = Modifier.padding(bottom = 2.dp).clip(RoundedCornerShape(10.dp)).background(T.raised).padding(horizontal = 8.dp))
                        }
                    }
                    if (clips.isEmpty()) item("none") {
                        Text("No clips in this recording yet. Tap Start clip on Monitor while it records, or make one in the editor.", style = Type.support)
                    }
                    clips.forEach { p ->
                        item("clip-${p.c.id}") {
                            val key = "${o.file}|${p.c.id}"
                            val job = videos[p.c.id]
                            ClipCard(p, job, phone[key], coming[key], controller, playing = playingKey == clipKey(p.r, p.c),
                                onPlay = { val k = clipKey(p.r, p.c); if (playingKey == k) ClipPlayer.stop() else playClip(p.r, p.c, k) },
                                onExtract = { extractFor = p },
                                onPhone = { if (phone[key] != null) videoFor = key else phoneFor = p },
                                onVideo = { videoFor = key })
                        }
                    }
                    if (!controller && clips.isNotEmpty()) item("only-controller") {
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                            Icon(Icons.Outlined.Lock, null, tint = T.text2, modifier = Modifier.size(16.dp))
                            Text("Only the controller can get video from the PC", style = Type.body.copy(fontSize = 14.sp, color = T.text2))
                        }
                    }
                }
            }
        }
    }

    extractFor?.let { p ->
        ExtractSheet(o.file, p.n, p.c, p.inFile.keptMs, status.recActive && status.file == o.file, controller = true,
            onGo = { now, send ->
                val official = booth.firstOrNull { it.id == p.c.id }?.state == "official"
                Booth.requestVideo(o.file, p.c.id, now, personal = if (official) null else p.inFile)
                if (send != null) PhoneVideos.fetchWhenReady(o.file, p.c.id, send, clipTitle(p.r, p.c), p.inFile.keptMs)
            }, onDismiss = { extractFor = null })
    }
    phoneFor?.let { p ->
        val job = videos[p.c.id]
        if (job == null || !job.done) LaunchedEffect(p) { phoneFor = null }
        else DownloadSheet(o.file, p.c.id, job, "Clip ${p.n} · " + p.c.note.ifBlank { clipTitle(p.r, p.c) }, clipTitle(p.r, p.c), p.inFile.keptMs) { phoneFor = null }
    }
    videoFor?.let { key ->
        val v = phone[key]
        val p = clips.firstOrNull { it.c.id == key.substringAfter('|') }
        if (v == null || p == null) LaunchedEffect(key) { videoFor = null }
        else VideoChoices(v, clipTitle(p.r, p.c),
            onWatch = { watch = key to false }, onAudio = { watch = key to true },
            onStudio = { ClipStudioing.open(p.r, p.c) },
            onShare = { ShareOut.open(context, File(v.path), "video/mp4", clipTitle(p.r, p.c)) },
            onDelete = { deleteVideo = key }, onDismiss = { videoFor = null })
    }
    watch?.let { (key, audio) ->
        val v = phone[key]
        val p = clips.firstOrNull { it.c.id == key.substringAfter('|') }
        if (v == null || p == null) LaunchedEffect(key) { watch = null }
        else VideoPlayer(v, top = "Clip ${p.n} · ${o.baseName}", title = clipTitle(p.r, p.c), audioFirst = audio, r = p.r, c = p.c,
            onEditVideo = { watch = null; ClipStudioing.open(p.r, p.c) },
            onEditAudio = { watch = null; ClipEditing.open(p.r, p.c) },
            onShare = { ShareOut.open(context, File(v.path), "video/mp4", clipTitle(p.r, p.c)) },
            onClose = { watch = null })
    }
    deleteVideo?.let { key ->
        ConfirmDelete(title = "Delete this video?",
            body = "It goes from this phone and from OBS Director › Videos. The clip stays, and the PC still has the video it extracted.",
            confirmLabel = "Delete video", onConfirm = { PhoneVideos.delete(key) }, onDone = { deleteVideo = null })
    }
}

/**
 * A session the phone kept with no OBS recording and no clips (A8, A9): only its sound. Make a
 * clip from it, or delete it now; left alone, it goes on the auto-delete day.
 */
@Composable
internal fun QuietSessionPage(r: Recording, onClose: () -> Unit) {
    val settings by Prefs.settings.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    val length = r.durationMs.takeIf { it > 0 } ?: (r.segments.maxOfOrNull { it.endMs } ?: 0L)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize()) {
                val playKey = "aac:${r.file}"
                val playback by ClipPlayer.playback.collectAsState()
                PageTop(day = recordingDay(r.startedAt) + " · on this phone", title = recordingTitle(r),
                    onBack = onClose, play = { if (playback.playing && playback.key == playKey) ClipPlayer.stop() else playAac(r.file) },
                    playing = playback.playing && playback.key == playKey, onMore = { confirm = true })
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column {
                        SectionLabel("Session", Level.session.ink)
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).border(1.dp, Color(0xFF3A3D44), RoundedCornerShape(24.dp))
                            .background(T.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Stat(BoothClock.hms(length), "Length", Modifier.weight(1f))
                                Stat("0", "Clips", Modifier.weight(1f))
                                Stat("—", "No OBS video", Modifier.weight(1f))
                            }
                            // the strip with no clips on it yet
                            Box(Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(8.dp)).background(T.surface2))
                            if (r.segments.isEmpty()) Text("No sound was saved for this session.", textAlign = TextAlign.Center,
                                style = Type.body.copy(fontSize = 15.sp, color = T.text2), modifier = Modifier.fillMaxWidth())
                            else Row(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(20.dp)).background(T.primary).clickable(role = Role.Button) {
                                val from = r.segments.minOfOrNull { it.startMs } ?: 0L
                                val c = Clip(id = ClipStore.newId(), startMs = from, endMs = minOf(from + 60_000, maxOf(from + 1000, length)),
                                    name = recordingTitle(r), number = 1)
                                ClipStore.addClip(r.file, c)
                                ClipEditing.open(r.copy(clips = r.clips + c), c)
                                onClose()
                            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                                Icon(Icons.Outlined.ContentCut, null, tint = T.onPrimary, modifier = Modifier.size(22.dp))
                                Text("Make a clip from the sound", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary))
                            }
                            Text(if (settings.keepDays > 0) "Kept until ${keptUntil(r.startedAt, settings.keepDays, short = false)}, then deleted" else "Kept until you delete it",
                                style = Type.body.copy(fontSize = 14.sp, color = Color(0xFFF2C46B)), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionLabel("Clips", Level.clipSoft.ink)
                            Text("0", style = Type.label.copy(fontWeight = FontWeight.Bold, color = T.text2),
                                modifier = Modifier.padding(bottom = 2.dp).clip(RoundedCornerShape(10.dp)).background(T.raised).padding(horizontal = 8.dp))
                        }
                        Text("No clips yet. Play the sound and tap Clip that, or use the button above.", textAlign = TextAlign.Center,
                            style = Type.body.copy(fontSize = 15.sp, color = T.text2),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.dp, Color(0xFF3A3D44), RoundedCornerShape(20.dp))
                                .background(T.surface).padding(horizontal = 20.dp, vertical = 22.dp))
                    }
                }
                // Delete this session, at the foot of the page
                Row(Modifier.padding(16.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, Tints.rec.ink.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button) { confirm = true }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    Icon(Icons.Outlined.Delete, null, tint = Tints.rec.ink, modifier = Modifier.size(20.dp))
                    Text("Delete this session", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Tints.rec.ink))
                }
            }
        }
    }
    if (confirm) ConfirmDelete(title = "Delete ${recordingTitle(r)} now?",
        body = if (r.segments.isEmpty()) "It has no clips and no sound, so nothing else is lost." else "Its ${maxOf(1, (length + 30_000) / 60_000)} minutes of sound are deleted from this phone. OBS wasn't recording, so there is no other copy.",
        confirmLabel = "Delete", onConfirm = { ClipStore.removeRecording(r.file); onClose() }, onDone = { confirm = false })
}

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

/** The third fact on a listener's page: a person, "Listener". */
@Composable
private fun ListenerStat(modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(T.surfaceHigh).padding(horizontal = 10.dp, vertical = 8.dp).semantics(mergeDescendants = true) {}) {
        Icon(Icons.Outlined.Person, null, tint = T.text, modifier = Modifier.size(24.dp))
        Text("Listener", style = Type.small.copy(color = T.text2), maxLines = 1)
    }
}

@Composable
internal fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(T.surfaceHigh).padding(horizontal = 10.dp, vertical = 8.dp)
        .semantics(mergeDescendants = true) {}) {
        Text(value, style = Type.body.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = Type.small.copy(color = T.text2), maxLines = 1)
    }
}

/** Where the clips fall in the recording: one mark each. */
@Composable
private fun ClipStrip(total: Long, spans: List<Pair<Long, Long>>) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(8.dp)).background(T.surfaceHigh)
        .semantics { contentDescription = "Where the ${spans.size} clips fall in the recording" }) {
        val w = maxWidth
        spans.forEach { (a, b) ->
            val x = w * (a.toFloat() / maxOf(1L, total))
            val width = maxOf(6.dp, w * ((b - a).toFloat() / maxOf(1L, total)))
            Box(Modifier.offset(x = x.coerceAtMost(w - width)).width(width).padding(vertical = 4.dp).fillMaxHeight()
                .clip(RoundedCornerShape(3.dp)).background(T.primary.copy(alpha = 0.85f)))
        }
    }
}

/**
 * The clip list button (A3, A4, U1–U3): the controller saves it beside the recording on the PC;
 * a listener, if allowed, sends theirs to the booth under their name. Once sent it turns green
 * and says when; new clips since bring the bright button back with the reason.
 */
@Composable
private fun SendList(file: String, ids: List<String>) {
    val controller by Director.canSendClipList.collectAsState()
    val canSend by Director.canSendLists.collectAsState()
    val hasController by Director.hasController.collectAsState()
    val link by Director.link.collectAsState()
    val sentAll by Director.sentLists.collectAsState()
    val sent = sentAll[file]
    val myName = Prefs.settings.collectAsState().value.deviceName
    val connected = link == LinkState.CONNECTED
    val fresh = ids.count { sent == null || it !in sent.ids }
    val at = sent?.let { clockText(it.at) }
    if (ids.isEmpty()) return
    val reason = when {
        !connected -> "Connect to the PC to send the clip list."
        controller -> null
        !hasController -> "Nobody can send clip lists until the booth chooses a controller."
        !canSend -> "The booth hasn't let this phone send clip lists. You still hear the service and keep your own clips."
        else -> null
    }
    val send = { if (controller) Director.sendClipListNow(file) else Director.submitList(file) }
    if (reason != null) {
        // U3: the button greyed out with a lock, and why under it
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(20.dp)).background(T.surface2),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                Icon(Icons.Outlined.Lock, null, tint = T.muted, modifier = Modifier.size(22.dp))
                Text(if (controller) "Send clip list to the PC" else "Send my clip list to the booth", style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = T.muted))
            }
            Text(reason, style = Type.body.copy(fontSize = 14.sp, color = T.text2))
        }
        return
    }
    if (sent != null && fresh == 0) {
        Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).border(1.dp, Color(0xFF2F6B4D), RoundedCornerShape(26.dp)).background(Color(0xFF14261D)),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                Icon(Icons.Outlined.Check, null, tint = Tints.ok.ink, modifier = Modifier.size(20.dp))
                Text(if (controller) "Clip list is on the PC" else "On the booth, under your name", style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Tints.ok.ink))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sent at $at with " + (if (sent.clips == 1) "its 1 clip" else if (controller) "all ${sent.clips} clips" else "${sent.clips} clips") + " · ",
                    style = Type.meta.copy(color = T.text2))
                Text("Send again", style = Type.meta.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
                    modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { send() }.padding(top = 15.dp))
            }
        }
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(20.dp)).background(T.primary).clickable(role = Role.Button) { send() }
            .padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(Icons.AutoMirrored.Outlined.List, null, tint = T.onPrimary, modifier = Modifier.size(22.dp))
            Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (controller) "Send clip list to the PC" else "Send my clip list to the booth",
                    style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary))
            }
        }
        if (!controller && sent == null) Text("The booth sees it under your name" + (myName.ifBlank { null }?.let { ", $it" } ?: ""),
            style = Type.body.copy(fontSize = 14.sp, color = T.text2), textAlign = TextAlign.Center)
        if (sent != null) Text(if (fresh == 1) "1 new clip since it was sent at $at" else "$fresh new clips since it was sent at $at",
            style = Type.meta.copy(color = T.text2), textAlign = TextAlign.Center)
    }
}


/** A numbered clip in its own outlined card, with its four buttons and, inside, its video on this phone. */
@Composable
private fun ClipCard(p: PageClip, job: VideoJob?, video: PhoneVideo?, coming: PhoneVideos.Coming?, controller: Boolean, playing: Boolean,
                     onPlay: () -> Unit, onExtract: () -> Unit, onPhone: () -> Unit, onVideo: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.dp, Color(0xFF3A3D44), RoundedCornerShape(20.dp))
        .background(T.surface).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // its number (a tap plays its sound), name, file times, who made it, and length
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(if (playing) T.primary else Level.clip.bg)
                .clickable(role = Role.Button, onClickLabel = if (playing) "Stop" else "Play its sound") { onPlay() }
                .semantics { contentDescription = "Clip ${p.n}" }, contentAlignment = Alignment.Center) {
                if (playing) Icon(Icons.Outlined.Stop, null, tint = T.onPrimary, modifier = Modifier.size(20.dp))
                else Text("${p.n}", style = Type.body.copy(fontWeight = FontWeight.Bold, color = Level.clip.ink))
            }
            Column(Modifier.weight(1f)) {
                Text(p.c.note.ifBlank { clipTitle(p.r, p.c) }, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(BoothClock.span(p.inFile.startMs, p.inFile.endMs) + " · " + p.by, style = Type.small.copy(color = T.text2, fontFeatureSettings = "tnum"),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(clipLength(p.c.keptMs), style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
        }
        // the video is made and waiting on the PC: say so plainly, beside the button that brings it
        val ready = job?.done == true && video == null && coming == null
        val wanted by PhoneVideos.wanted.collectAsState()
        val comesByItself = video == null && wanted.keys.any { it.endsWith("|" + p.c.id) }
        if (ready && controller) ReadyLine("Video ready on the PC", "Tap Download to get it on this phone")
        else if (comesByItself && job?.done != true) ReadyLine("Comes to this phone when it's ready", "You don't need to do anything", waiting = true)
        // the download button only once there is something to download
        val showDownload = video != null || coming != null || job?.done == true
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Tile("Edit audio", Icons.Outlined.ContentCut, Tint(T.surfaceHigh, T.text), Modifier.weight(1f), place = 0) { ClipEditing.open(p.r, p.c) }
            Tile("Clip to Clip Studio", Icons.Outlined.Image, Tint(T.surfaceHigh, T.text), Modifier.weight(1f)) { ClipStudioing.open(p.r, p.c) }
            // Extract video: its state on the PC (waiting, working, done, failed), or locked for listeners
            val changed = job?.done == true && p.sig != null && job.sig.isNotEmpty() && job.sig != p.sig
            val last = if (showDownload) 1 else 3
            when {
                !controller -> Tile("Extract video", Icons.Outlined.Lock, Tint(T.surfaceHigh, Color(0xFF6C6F77)), Modifier.weight(1f), enabled = false, place = last) {}
                job?.state == "failed" || job?.state == "missing" ->
                    Tile("Try again", Icons.Outlined.ErrorOutline, Tints.rec, Modifier.weight(1f), onClick = onExtract, place = last)
                job == null || job.state == "cancelled" ->
                    Tile("Extract video", Icons.Outlined.Laptop, Tint(T.surfaceHigh, T.text), Modifier.weight(1f), onClick = onExtract, place = last)
                changed -> Tile("Extract again", Icons.Outlined.Laptop, Tints.amber, Modifier.weight(1f), onClick = onExtract, place = last)
                job.done -> Tile("Extracted", Icons.Outlined.Check, Tints.ok, Modifier.weight(1f), onClick = onExtract, place = last)
                job.state == "cutting" || job.state == "checking" ->
                    Tile("Extracting ${(job.progress * 100).toInt()}%", Icons.Outlined.Laptop, Tints.blue, Modifier.weight(1f), progress = job.progress.toFloat(), place = last) {}
                job.whenToMake == "after" -> Tile("After service", Icons.Outlined.Schedule, Tints.amber, Modifier.weight(1f), onClick = onExtract, place = last)
                else -> Tile("Waiting", Icons.Outlined.HourglassTop, Tint(T.surfaceHigh, T.text2), Modifier.weight(1f), place = last) {}
            }
            // Download: only once extracted; how far it has come; then On phone
            if (showDownload) when {
                video != null -> Tile("On phone", Icons.Outlined.Smartphone, Tints.ok, Modifier.weight(1f), onClick = onVideo, place = 3)
                coming != null -> Tile(coming.fraction?.let { "${(it * 100).toInt()}%" } ?: "Coming", Icons.Outlined.FileDownload, Tints.blue,
                    Modifier.weight(1f), progress = coming.fraction ?: 0f, place = 3) {}
                !controller -> Tile("Download", Icons.Outlined.Lock, Tint(T.surfaceHigh, Color(0xFF6C6F77)), Modifier.weight(1f), enabled = false, place = 3) {}
                else -> Tile("Download", Icons.Outlined.FileDownload, Tint(T.primary, T.onPrimary), Modifier.weight(1f), onClick = onPhone, place = 3)
            }
        }
        if (coming != null) Text(coming.words, style = Type.small.copy(color = T.text2), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        // what went wrong, in words, under the button that tries again
        if (controller && (job?.state == "failed" || job?.state == "missing")) Text(
            if (job.state == "missing") "The PC can't find this recording. Check it's still in OBS's recordings folder, then Try again."
            else "The PC couldn't extract this video" + (job.error.ifBlank { null }?.let { ": $it." } ?: ".") + " Tap Try again.",
            style = Type.small.copy(color = Tints.rec.ink))
        if (video != null) {
            // the clip's sound changed since its video (D1, D3, D7): one amber line that opens Clip Studio
            val change by produceState<VideoEdit.Change?>(null, video, p.inFile) {
                value = withContext(Dispatchers.IO) { runCatching { VideoEdit.change(video, p.inFile, p.r, p.c) }.getOrNull() }
            }
            val ch = change?.takeIf { !it.none && video.keptAs != VideoEdit.sigOf(p.inFile) }
            VideoBox(video, onVideo, warn = ch?.let { c ->
                "The sound changed · " + listOfNotNull(if (c.shrank > 0) clipLength(c.shrank) + " shorter" else null,
                    if (c.grew > 0) clipLength(c.grew) + " longer" else null).joinToString(", ")
            }, onFix = { ClipStudioing.open(p.r, p.c) })
        }
    }
}

/** One of a clip's four buttons: an icon over a word, toned by its state; a bar along the bottom while something runs. */
@Composable
private fun Tile(label: String, icon: ImageVector, tone: Tint, modifier: Modifier, enabled: Boolean = true, progress: Float? = null, place: Int = 1, onClick: () -> Unit) {
    // the four sit as one bar: the outer corners round, the inner ones nearly square
    val shape = when (place) { 0 -> RoundedCornerShape(16.dp, 6.dp, 6.dp, 16.dp); 3 -> RoundedCornerShape(6.dp, 16.dp, 16.dp, 6.dp); else -> RoundedCornerShape(6.dp) }
    Box(modifier.height(58.dp).clip(shape).background(tone.bg)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { if (progress != null) stateDescription = "${(progress * 100).toInt()}%" }) {
        Column(Modifier.fillMaxSize().padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
            Icon(icon, null, tint = tone.ink, modifier = Modifier.size(20.dp))
            Text(label, style = Type.label.copy(fontWeight = FontWeight.SemiBold, color = tone.ink, lineHeight = 14.sp), textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(T.primary))
    }
}

/** A clear line inside a clip card: a video ready on the PC (green), or one that will come by itself (waiting). */
@Composable
private fun ReadyLine(title: String, sub: String, waiting: Boolean = false) {
    val tone = if (waiting) Tint(T.surfaceHigh, T.text) else Tints.ok
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tone.bg).padding(horizontal = 12.dp, vertical = 10.dp)
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(if (waiting) Icons.Outlined.HourglassTop else Icons.Outlined.CheckCircle, null, tint = tone.ink, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = tone.ink))
            Text(sub, style = Type.small.copy(color = tone.ink))
        }
    }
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

/** The video's pop-up (B2): the video at the top, then five choices, each with a line under it; Delete last and red. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoChoices(v: PhoneVideo, title: String, onWatch: () -> Unit, onAudio: () -> Unit, onStudio: () -> Unit, onShare: () -> Unit,
                         onDelete: () -> Unit, onDismiss: () -> Unit) {
    val frame = rememberFrame(v.path, v.savedAt)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(96.dp, 72.dp).clip(RoundedCornerShape(10.dp))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF55627C), Color(0xFF1C2433))))) {
                    if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (v.lengthMs > 0) Text(clipLength(v.lengthMs), style = Type.tiny.copy(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xA6000000)).padding(horizontal = 4.dp))
                }
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                    Text(v.name.removeSuffix(".mp4").ifBlank { title }, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(title.substringBefore(" – "), mbText(v.bytes), if (v.additions.isEmpty()) (if (v.quality == "720") "720p" else "full size")
                        else v.additions.joinToString(", ").replaceFirstChar { it.uppercaseChar() }).joinToString(" · "), style = Type.small.copy(color = T.text2), maxLines = 2)
                }
            }
            Column {
                ChoiceRow(Icons.Outlined.PlayArrow, "Watch video", "Plays here, full screen when you turn the phone") { onDismiss(); onWatch() }
                ChoiceRow(Icons.Outlined.Headphones, "Play audio", "Just the sound, keeps going with the screen off") { onDismiss(); onAudio() }
                ChoiceRow(Icons.Outlined.Edit, "Edit in Clip Studio", "Titles, lower thirds, photos") { onDismiss(); onStudio() }
                ChoiceRow(Icons.Outlined.Share, "Share", "WhatsApp, YouTube, Drive…") { onDismiss(); onShare() }
                ChoiceRow(Icons.Outlined.Delete, "Delete video", "The clip and its sound stay", danger = true) { onDismiss(); onDelete() }
            }
        }
    }
}

@Composable
private fun ChoiceRow(icon: ImageVector, label: String, sub: String, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) T.negative else T.text
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (danger) Color(0xFF3B1E1E) else T.surfaceHigh), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = Type.bodyLarge.copy(color = ink, fontWeight = FontWeight.SemiBold))
            Text(sub, style = Type.meta.copy(color = if (danger) Color(0xFFE9A29A) else T.text2))
        }
    }
}

/** A sheet that asks one thing (A5, A6): a line about it, the choices as cards with a ring, a note, then one big button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickSheet(title: String, body: String, options: List<Triple<String, String, String>>, initial: String, button: String,
                      onGo: (String) -> Unit, onDismiss: () -> Unit, icon: ImageVector = Icons.Outlined.Laptop, note: String? = null) {
    if (PickSheetInline.on) { PickBody(title, body, options, initial, button, onGo, onDismiss, icon, note); return }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        PickBody(title, body, options, initial, button, onGo, onDismiss, icon, note)
    }
}

/** For screenshots: sheets drawn in place instead of over the screen. */
internal object PickSheetInline { var on = false }

@Composable
private fun PickBody(title: String, body: String, options: List<Triple<String, String, String>>, initial: String, button: String,
                     onGo: (String) -> Unit, onDismiss: () -> Unit, icon: ImageVector, note: String?) {
    var pick by rememberSaveable { mutableStateOf(initial) }
    run {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                Text(title, style = Type.body.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium))
                Text(body, style = Type.body.copy(color = T.text2))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { (id, label, sub) ->
                    val on = pick == id
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (on) Color(0x14A6C8FF) else T.surfaceHigh)
                        .then(if (on) Modifier.border(2.dp, T.primary, RoundedCornerShape(18.dp)) else Modifier)
                        .clickable(role = Role.RadioButton) { pick = id }.semantics { selected = on }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(22.dp).clip(CircleShape).border(if (on) 7.dp else 2.dp, if (on) T.primary else T.outline, CircleShape))
                        Column(Modifier.weight(1f)) {
                            Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                            Text(sub, style = Type.meta.copy(color = T.text2))
                        }
                    }
                }
            }
            if (note != null) Text(note, style = Type.meta.copy(color = T.text2))
            Row(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(20.dp)).background(T.primary).clickable(role = Role.Button) { onGo(pick); onDismiss() },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                Icon(icon, null, tint = T.onPrimary, modifier = Modifier.size(24.dp))
                Text(button, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary))
            }
        }
    }
}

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
internal fun FullVideo(i: VideoNow.Item) {
    val v = i.v; val top = i.top; val title = i.title
    val ready by VideoNow.ready.collectAsState()
    val playing by VideoNow.playing.collectAsState()
    val pos by VideoNow.pos.collectAsState()
    val dur by VideoNow.dur.collectAsState()
    var dragging by remember { mutableStateOf<Float?>(null) }
    val audioOnly = false
    fun seek(to: Int) = VideoNow.seek(to)
    fun toggle() = VideoNow.toggle()
    val onClose = { VideoNow.close() }
    val onShare = i.onShare
    val onEditVideo = i.onEditVideo
    val onEditAudio = i.onEditAudio
    val shown = dragging?.let { (it * dur).toLong() } ?: pos.toLong()
    Dialog(onDismissRequest = { VideoNow.full.value = false }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            // .pbar: close, small line + title, share
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                RoundIcon(Icons.Outlined.Close, "Close the player", onClose)
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                    Text(top, style = Type.meta.copy(fontSize = 12.sp, color = PlayerGrey), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(title, style = Type.bodyLarge.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundIcon(Icons.Outlined.PictureInPictureAlt, "Play in the mini player") { VideoNow.full.value = false }
                RoundIcon(Icons.Outlined.Share, "Share the video", onShare)
            }
            Box(Modifier.weight(1f).fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (playing) "Pause" else "Play") { toggle() },
                contentAlignment = Alignment.Center) {
                if (!audioOnly) Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFF0B0C0F))) {
                    VideoSurface(Modifier.fillMaxSize())
                }
                else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    Box(Modifier.size(200.dp).clip(CircleShape).background(T.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Headphones, null, tint = T.onPrimaryContainer, modifier = Modifier.size(72.dp))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(top.substringBefore(" · ") + " · " + title, style = Type.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = T.text),
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp))
                        Text("The clip\u2019s sound · " + clipLength(dur.toLong()), style = Type.meta.copy(fontSize = 13.sp, color = T.text2))
                    }
                }
            }
            // .seek: a 4 dp line, a 16 dp knob, times under it
            Column(Modifier.padding(horizontal = 20.dp)) {
                SeekLine(dragging ?: (pos.toFloat() / dur), onDrag = { dragging = it }, onDone = { dragging?.let { seek((it * dur).toInt()) }; dragging = null })
                Row(Modifier.padding(top = 8.dp)) {
                    Text(clipLength(shown), style = Type.meta.copy(fontSize = 12.sp, color = PlayerGrey, fontFeatureSettings = "tnum"))
                    Spacer(Modifier.weight(1f))
                    Text(clipLength(dur.toLong()), style = Type.meta.copy(fontSize = 12.sp, color = PlayerGrey, fontFeatureSettings = "tnum"))
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                Skip(Icons.AutoMirrored.Outlined.ArrowBack, "Back 5 seconds") { seek(pos - 5000) }
                Box(Modifier.size(72.dp).clip(CircleShape).background(T.primary).clickable(role = Role.Button) { toggle() }
                    .semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(34.dp))
                }
                Skip(Icons.AutoMirrored.Outlined.ArrowForward, "Forward 5 seconds") { seek(pos + 5000) }
            }
            // .modeseg: Video | Audio only
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF1B1D22)).padding(4.dp)) {
                listOf(false to "Video", true to "Audio only").forEach { (audio, label) ->
                    val on = audioOnly == audio
                    Row(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(20.dp)).background(if (on) T.secondaryContainer else Color.Transparent)
                        .clickable(role = Role.RadioButton) { if (audio) VideoNow.audioOnly() }.semantics { selected = on },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Icon(if (audio) Icons.Outlined.Headphones else Icons.Filled.Movie, null, tint = if (on) T.onSecondaryContainer else T.text2, modifier = Modifier.size(18.dp))
                        Text(label, style = Type.bodyLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) T.onSecondaryContainer else T.text2),
                            modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 22.dp)) {
                MainButton(if (audioOnly) "Edit audio" else "Edit video", if (audioOnly) Icons.Outlined.ContentCut else Icons.Filled.Edit, height = 56.dp) {
                    if (audioOnly) onEditAudio() else onEditVideo()
                }
            }
        }
    }
}

private val PlayerGrey = Color(0xFFB9BCC5)

/** The mock-up's .seek line: 4 dp track (#3A3D44), blue fill, 16 dp blue knob; tap or drag to move. */
@Composable
private fun SeekLine(value: Float, onDrag: (Float) -> Unit, onDone: () -> Unit) {
    val v = value.coerceIn(0f, 1f)
    BoxWithConstraints(Modifier.fillMaxWidth().height(24.dp)
        .semantics {
            contentDescription = "Where in the video"
            progressBarRangeInfo = ProgressBarRangeInfo(v, 0f..1f)
            setProgress { onDrag(it.coerceIn(0f, 1f)); onDone(); true }
        }
        .pointerInput(Unit) {
            detectTapGestures { onDrag((it.x / size.width).coerceIn(0f, 1f)); onDone() }
        }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragEnd = onDone, onDragCancel = onDone) { ch, _ -> onDrag((ch.position.x / size.width).coerceIn(0f, 1f)) }
        }, contentAlignment = Alignment.CenterStart) {
        val w = maxWidth
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF3A3D44)))
        Box(Modifier.width(w * v).height(4.dp).clip(RoundedCornerShape(2.dp)).background(T.primary))
        Box(Modifier.offset(x = w * v - 8.dp).size(16.dp).clip(CircleShape).background(T.primary))
    }
}

@Composable
private fun Skip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.size(64.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = Color(0xFFD8DBE3), modifier = Modifier.size(26.dp))
        Text("5 s", style = Type.meta.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFD8DBE3)), modifier = Modifier.padding(top = 2.dp))
    }
}

/** A clip row's picture when the clip has a video on this phone (E1): a tap plays it in the small player. */
@Composable
internal fun VideoThumb(v: PhoneVideo, label: String, onClick: () -> Unit) {
    val frame = rememberFrame(v.path, v.savedAt)
    Box(Modifier.width(80.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(T.raised)
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "Play the video of $label" }, contentAlignment = Alignment.Center) {
        if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}
