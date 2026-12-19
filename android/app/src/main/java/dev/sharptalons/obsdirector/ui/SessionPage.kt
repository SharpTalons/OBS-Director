package dev.sharptalons.obsdirector.ui

import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
internal fun SessionPage(o: ObsRecording, all: List<Recording>, hasSound: Boolean, onDetails: () -> Unit, onClose: () -> Unit) {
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

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize()) {
                PageTop(day = recordingDay(o.startedAt) + " · " + o.file.substringAfterLast('/').substringAfterLast('\\'), title = o.baseName,
                    onBack = onClose,
                    play = if (hasSound) ({ if (playingKey == "aac:${o.file}") ClipPlayer.stop() else playAac(o.file) }) else null,
                    playing = playingKey == "aac:${o.file}", onMore = onDetails)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item("session") {
                        SectionLabel("Session")
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).border(1.dp, T.outlineVariant, RoundedCornerShape(28.dp))
                            .background(T.sunken).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Stat(Director.len(o.durationMs) + if (o.live) "" else "", if (o.live) "So far" else "Length", Modifier.weight(1f))
                                Stat("${clips.size}", if (clips.size == 1) "Clip" else "Clips", Modifier.weight(1f))
                                Stat("$extracted", "Extracted", Modifier.weight(1f))
                            }
                            if (clips.isNotEmpty()) ClipStrip(maxOf(o.durationMs, clips.maxOf { it.inFile.endMs }), clips.map { it.inFile.startMs to it.inFile.endMs })
                            SendList(o.file, clips.map { it.c.id })
                        }
                    }
                    item("clips-label") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionLabel("Clips")
                            Text("${clips.size}", style = Type.label.copy(fontWeight = FontWeight.Bold, color = T.text2),
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(T.raised).padding(horizontal = 10.dp, vertical = 2.dp))
                        }
                        if (!controller && clips.isNotEmpty()) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Lock, null, tint = T.text2, modifier = Modifier.size(16.dp))
                            Text("Only the controller can get video from the PC. Edit and Make video work on this phone's own sound.", style = Type.small)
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
                }
            }
        }
    }

    extractFor?.let { p ->
        val busy = status.recActive && status.file == o.file
        PickSheet("Extract the video of ${clipTitle(p.r, p.c)}",
            "The PC cuts this clip from the OBS recording. Making it takes the PC's power, so while OBS records it can wait.",
            listOf(Triple("now", "Make it now", "Starts as soon as the PC is free"),
                Triple("after", "After the service", if (busy) "Picked for you: OBS is still recording" else "Waits until OBS stops recording")),
            initial = if (busy) "after" else "now", button = "Extract it",
            onGo = { w ->
                val official = booth.firstOrNull { it.id == p.c.id }?.state == "official"
                Booth.requestVideo(o.file, p.c.id, w == "now", personal = if (official) null else p.inFile)
            }, onDismiss = { extractFor = null })
    }
    phoneFor?.let { p ->
        val job = videos[p.c.id]
        if (job == null || !job.done) LaunchedEffect(p) { phoneFor = null } else {
            val len = p.inFile.keptMs
            PickSheet("Bring ${clipTitle(p.r, p.c)} to this phone", "It comes from the PC over the Wi-Fi and is saved to " + dev.sharptalons.obsdirector.core.SavedFiles.where(dev.sharptalons.obsdirector.core.SavedFiles.VIDEOS) + ".",
                listOf(Triple("720", "Phone size · 720p", "About ${mbText(PhoneVideos.estimate(len, true))}. The PC makes this copy first."),
                    Triple("full", "Full size · 1080p", "About ${mbText(PhoneVideos.estimate(len, false))}. The video as the PC made it.")),
                initial = "720", button = "Save to phone",
                onGo = { q -> PhoneVideos.get(o.file, p.c.id, job, q == "720", clipTitle(p.r, p.c), len) }, onDismiss = { phoneFor = null })
        }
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
        else VideoPlayer(v, top = "Clip ${p.n} · ${o.baseName}", title = clipTitle(p.r, p.c), audioFirst = audio,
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
                PageTop(day = recordingDay(r.startedAt) + " · on this phone", title = recordingTitle(r), onBack = onClose, play = null, playing = false, onMore = null)
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionLabel("Session")
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).border(1.dp, T.outlineVariant, RoundedCornerShape(28.dp))
                        .background(T.sunken).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Stat(Director.len(length), "Length", Modifier.weight(1f))
                            Stat("0", "Clips", Modifier.weight(1f))
                            Stat(keptUntil(r.startedAt, settings.keepDays, short = true), "Sound kept", Modifier.weight(1f))
                        }
                        Text("OBS wasn't recording, so there is no video, only the sound this phone kept. Make a clip from it, then trim it in the editor.",
                            style = Type.support)
                        PrimaryButton("Make a clip from the sound", Icons.Outlined.ContentCut, Modifier.fillMaxWidth(), height = 56.dp) {
                            val from = r.segments.minOfOrNull { it.startMs } ?: 0L
                            val c = Clip(id = ClipStore.newId(), startMs = from, endMs = minOf(from + 60_000, maxOf(from + 1000, length)),
                                name = recordingTitle(r), number = 1)
                            ClipStore.addClip(r.file, c)
                            ClipEditing.open(r.copy(clips = r.clips + c), c)
                            onClose()
                        }
                    }
                    Text(if (settings.keepDays > 0) "If you leave it, it goes by itself on ${keptUntil(r.startedAt, settings.keepDays, short = false)}." else
                        "Settings keep sound forever, so it stays until you delete it.", style = Type.small)
                    Spacer(Modifier.height(8.dp))
                    DangerLink("Delete this session") { confirm = true }
                }
            }
        }
    }
    if (confirm) ConfirmDelete(title = "Delete ${recordingTitle(r)} now?",
        body = "Its sound goes from this phone. OBS wasn't recording, so this is the only copy, and it can't come back.",
        confirmLabel = "Delete session", onConfirm = { ClipStore.removeRecording(r.file); onClose() }, onDone = { confirm = false })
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
        .clickable(role = Role.Button, onClickLabel = "Open") { onOpen() }.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Tints.neutral.bg), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Mic, null, tint = Tints.neutral.ink, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(recordingTitle(r), style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(Director.len(length) + " · On this phone · no clips yet", style = Type.meta.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (keepDays > 0) "Sound kept until " + keptUntil(r.startedAt, keepDays, short = false) else "Sound kept until you delete it",
                style = Type.meta.copy(color = Tints.amber.ink))
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = T.text2, modifier = Modifier.size(20.dp))
    }
}

internal fun isQuietSession(r: Recording) = r.session && !r.live && r.clips.isEmpty() && r.obs.isEmpty() && r.segments.isNotEmpty()

private fun keptUntil(startedAt: Long, days: Int, short: Boolean): String {
    if (days <= 0) return "Forever"
    return SimpleDateFormat(if (short) "d MMM" else "d MMMM", Locale.getDefault()).format(Date(startedAt + days * 86_400_000L))
}

private fun mbText(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "${bytes / 1_000_000} MB"
    else -> "${maxOf(1, bytes / 1000)} kB"
}

// ------------------------------------------------------------------ pieces

@Composable
private fun PageTop(day: String, title: String, onBack: () -> Unit, play: (() -> Unit)?, playing: Boolean, onMore: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
        Column(Modifier.weight(1f).padding(start = 4.dp).semantics(mergeDescendants = true) { heading() }) {
            Text(day, style = Type.meta.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title, style = Type.cardTitle.copy(fontSize = 22.sp, lineHeight = 28.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
private fun SectionLabel(text: String) {
    Text(text.uppercase(), style = Type.label.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, color = T.text2),
        modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 8.dp).semantics { heading() })
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(T.surfaceHigh).padding(horizontal = 12.dp, vertical = 10.dp)
        .semantics(mergeDescendants = true) {}) {
        Text(value, style = Type.mono.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, style = Type.meta.copy(color = T.text2), maxLines = 1)
    }
}

/** Where the clips fall in the recording: one mark each. */
@Composable
private fun ClipStrip(total: Long, spans: List<Pair<Long, Long>>) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp)).background(T.surfaceHigh)
        .semantics { contentDescription = "Where the ${spans.size} clips fall in the recording" }) {
        val w = maxWidth
        spans.forEach { (a, b) ->
            val x = w * (a.toFloat() / maxOf(1L, total))
            val width = maxOf(6.dp, w * ((b - a).toFloat() / maxOf(1L, total)))
            Box(Modifier.offset(x = x.coerceAtMost(w - width)).width(width).padding(vertical = 7.dp).fillMaxHeight()
                .clip(RoundedCornerShape(5.dp)).background(T.primary.copy(alpha = 0.8f)))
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
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(32.dp)).background(T.raised).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Lock, null, tint = T.muted, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(if (controller) "Send clip list to the PC" else "Send my clip list to the booth", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = T.muted))
                Text(reason, style = Type.small)
            }
        }
        return
    }
    if (sent != null && fresh == 0) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Tints.ok.bg).padding(horizontal = 18.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Check, null, tint = Tints.ok.ink, modifier = Modifier.size(22.dp))
                Text(if (controller) "Clip list is on the PC" else "On the booth, under your name", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = Tints.ok.ink))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sent at $at with " + (if (sent.clips == 1) "its 1 clip" else if (controller) "all ${sent.clips} clips" else "${sent.clips} clips"),
                    style = Type.meta.copy(color = Tints.ok.ink), modifier = Modifier.weight(1f))
                Text("Send again", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Tints.ok.ink),
                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { send() }
                        .padding(horizontal = 8.dp).padding(top = 14.dp))
            }
        }
        return
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(32.dp)).background(T.primary).clickable(role = Role.Button) { send() }
            .padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(Icons.AutoMirrored.Outlined.List, null, tint = T.onPrimary, modifier = Modifier.size(24.dp))
            Column(Modifier.padding(start = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (controller) "Send clip list to the PC" else "Send my clip list to the booth",
                    style = Type.bodyLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary))
                if (!controller) Text("The booth sees it under your name", style = Type.meta.copy(color = T.onPrimary))
            }
        }
        if (sent != null) Text(if (fresh == 1) "1 new clip since it was sent at $at" else "$fresh new clips since it was sent at $at",
            style = Type.meta.copy(color = T.text2), textAlign = TextAlign.Center)
    }
}

/** A numbered clip in its own outlined card, with its four buttons and, inside, its video on this phone. */
@Composable
private fun ClipCard(p: PageClip, job: VideoJob?, video: PhoneVideo?, coming: PhoneVideos.Coming?, controller: Boolean, playing: Boolean,
                     onPlay: () -> Unit, onExtract: () -> Unit, onPhone: () -> Unit, onVideo: () -> Unit) {
    val lit = video != null || coming != null || (job != null && !job.done && job.state != "failed" && job.state != "missing")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .border(if (lit) 2.dp else 1.dp, if (lit) T.primary else T.outlineVariant, RoundedCornerShape(24.dp))
        .background(T.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // its number (a tap plays its sound), name, file times, who made it, and length
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (playing) T.primary else T.raised)
                .clickable(role = Role.Button, onClickLabel = if (playing) "Stop" else "Play its sound") { onPlay() }
                .semantics { contentDescription = "Clip ${p.n}" }, contentAlignment = Alignment.Center) {
                if (playing) Icon(Icons.Outlined.Stop, null, tint = T.onPrimary, modifier = Modifier.size(22.dp))
                else Text("${p.n}", style = Type.bodyLarge.copy(fontWeight = FontWeight.Bold))
            }
            Column(Modifier.weight(1f)) {
                Text(clipTitle(p.r, p.c), style = Type.bodyLarge.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(BoothClock.span(p.inFile.startMs, p.inFile.endMs) + " · " + p.by, style = Type.meta.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(clipLength(p.c.keptMs), style = Type.mono.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.padding(bottom = 18.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Tile("Edit", Icons.Outlined.ContentCut, Tint(T.surfaceHigh, T.text), Modifier.weight(1f)) { ClipEditing.open(p.r, p.c) }
            Tile("Make video", Icons.Outlined.Image, Tint(T.surfaceHigh, T.text), Modifier.weight(1f)) { ClipStudioing.open(p.r, p.c) }
            // Extract video: its state on the PC, or locked for listeners
            val changed = job?.done == true && p.sig != null && job.sig.isNotEmpty() && job.sig != p.sig
            when {
                !controller -> Tile("Extract video", Icons.Outlined.Lock, Tint(T.sunken, T.muted), Modifier.weight(1f), enabled = false) {}
                job == null || job.state == "failed" || job.state == "missing" || job.state == "cancelled" ->
                    Tile(if (job?.state == "failed") "Try again" else "Extract video", Icons.Outlined.Laptop, Tint(T.surfaceHigh, T.text), Modifier.weight(1f), onClick = onExtract)
                changed -> Tile("Extract again", Icons.Outlined.Laptop, Tints.amber, Modifier.weight(1f), onClick = onExtract)
                job.done -> Tile("Extracted", Icons.Outlined.Check, Tints.ok, Modifier.weight(1f), onClick = onExtract)
                job.state == "cutting" || job.state == "checking" ->
                    Tile("${(job.progress * 100).toInt()}% done", Icons.Outlined.Laptop, Tint(T.surfaceHigh, T.text), Modifier.weight(1f), progress = job.progress.toFloat()) {}
                job.whenToMake == "after" -> Tile("After service", Icons.Outlined.Schedule, Tints.amber, Modifier.weight(1f), onClick = onExtract)
                else -> Tile("Waiting", Icons.Outlined.Schedule, Tint(T.surfaceHigh, T.text2), Modifier.weight(1f)) {}
            }
            // To phone: grey until extracted; how far it has come; then On phone
            when {
                !controller && video == null -> Tile("To phone", Icons.Outlined.Lock, Tint(T.sunken, T.muted), Modifier.weight(1f), enabled = false) {}
                video != null -> Tile("On phone", Icons.Outlined.Smartphone, Tints.ok, Modifier.weight(1f), onClick = onVideo)
                coming != null -> Tile(coming.fraction?.let { "${(it * 100).toInt()}%" } ?: coming.words, Icons.Outlined.FileDownload, Tint(T.surfaceHigh, T.text),
                    Modifier.weight(1f), progress = coming.fraction ?: 0f) {}
                job?.done == true -> Tile("To phone", Icons.Outlined.FileDownload, Tint(Tints.blue.bg, Tints.blue.ink), Modifier.weight(1f), onClick = onPhone)
                else -> Tile("To phone", Icons.Outlined.FileDownload, Tint(T.sunken, T.muted), Modifier.weight(1f), enabled = false) {}
            }
        }
        if (coming != null && coming.fraction == null) Text(coming.words, style = Type.small, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (video != null) {
            // the clip's sound changed since its video (D1, D3, D7): one amber line that opens Clip Studio
            val change by produceState<VideoEdit.Change?>(null, video, p.inFile) {
                value = withContext(Dispatchers.IO) { runCatching { VideoEdit.change(video, p.inFile, p.r, p.c) }.getOrNull() }
            }
            val ch = change?.takeIf { !it.none && video.keptAs != VideoEdit.sigOf(p.inFile) }
            VideoBox(video, onVideo, warn = ch != null)
            if (ch != null) Row(Modifier.padding(start = 8.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(Tints.amber.bg)
                .clickable(role = Role.Button) { ClipStudioing.open(p.r, p.c) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("The sound changed · Save it again", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Tints.amber.ink))
                    Text(listOfNotNull(
                        if (ch.shrank > 0) clipLength(ch.shrank) + " shorter" else null,
                        if (ch.grew > 0) clipLength(ch.grew) + " longer" else null).joinToString(", ") + " · the old video still plays and shares",
                        style = Type.meta.copy(color = Tints.amber.ink))
                }
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = Tints.amber.ink, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** One of a clip's four buttons: an icon over a word, toned by its state; a bar along the bottom while something runs. */
@Composable
private fun Tile(label: String, icon: ImageVector, tone: Tint, modifier: Modifier, enabled: Boolean = true, progress: Float? = null, onClick: () -> Unit) {
    Box(modifier.heightIn(min = 76.dp).clip(RoundedCornerShape(16.dp)).background(tone.bg)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { if (progress != null) stateDescription = "${(progress * 100).toInt()}%" }) {
        Column(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, tint = tone.ink, modifier = Modifier.size(22.dp))
            Text(label, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = tone.ink), textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        }
        if (progress != null) LinearProgressIndicator(progress = { progress }, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).height(3.dp),
            color = T.primary, trackColor = Color.Transparent, drawStopIndicator = {})
    }
}

/** A frame from the video, read once off the main thread. */
@Composable
private fun rememberFrame(path: String, stamp: Long): ImageBitmap? = produceState<ImageBitmap?>(null, path, stamp) {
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

/** The video box inside a clip (B1): indented, a blue edge, the picture and details; a tap opens its choices. */
@Composable
internal fun VideoBox(v: PhoneVideo, onOpen: () -> Unit, warn: Boolean = false) {
    val frame = rememberFrame(v.path, v.savedAt)
    val edited = v.additions.isNotEmpty()
    Row(Modifier.padding(start = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.surfaceHigh)
        .clickable(role = Role.Button, onClickLabel = "Choose what to do with the video") { onOpen() }
        .drawBehind { drawRect((if (warn) Tints.amber.ink else Tints.blue.ink).copy(alpha = 0.8f), size = size.copy(width = 4.dp.toPx())) }
        .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.width(128.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(T.raised), contentAlignment = Alignment.Center) {
            if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Outlined.Videocam, null, tint = T.text2)
            Box(Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            if (v.lengthMs > 0) Text(clipLength(v.lengthMs), style = Type.label.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 4.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(v.name.removeSuffix(".mp4").ifBlank { "Video" }, style = Type.body.copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text((if (edited) "Edited " + whenText(v.savedAt) else "From the PC") + " · " + mbText(v.bytes) +
                (if (v.quality == "720") " · 720p" else " · full size"), style = Type.meta.copy(color = T.text2), maxLines = 2)
            Text(if (edited) v.additions.joinToString(", ").replaceFirstChar { it.uppercaseChar() } else "Nothing added yet", style = Type.meta.copy(color = T.text2), maxLines = 1)
        }
    }
}

/** The video's pop-up (B2): five choices, Delete last and red. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VideoChoices(v: PhoneVideo, title: String, onWatch: () -> Unit, onAudio: () -> Unit, onStudio: () -> Unit, onShare: () -> Unit,
                         onDelete: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
            Text(title, style = Type.cardTitle.copy(fontSize = 20.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).semantics { heading() })
            Text(mbText(v.bytes) + " · " + (if (v.quality == "720") "720p" else "full size") + " · " + clipLength(v.lengthMs), style = Type.meta.copy(color = T.text2),
                modifier = Modifier.padding(start = 12.dp, bottom = 12.dp))
            ChoiceRow(Icons.Outlined.PlayArrow, "Watch video") { onDismiss(); onWatch() }
            ChoiceRow(Icons.Outlined.Headphones, "Play audio") { onDismiss(); onAudio() }
            ChoiceRow(Icons.Outlined.Movie, "Edit in Clip Studio") { onDismiss(); onStudio() }
            ChoiceRow(Icons.Outlined.Share, "Share") { onDismiss(); onShare() }
            ChoiceRow(Icons.Outlined.Delete, "Delete video", danger = true) { onDismiss(); onDelete() }
        }
    }
}

@Composable
private fun ChoiceRow(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) T.negative else T.text
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp))
        Text(label, style = Type.bodyLarge.copy(color = ink, fontWeight = FontWeight.Medium))
    }
}

/** A sheet that asks one thing (A5, A6): the choices as radio rows, then one button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickSheet(title: String, body: String, options: List<Triple<String, String, String>>, initial: String, button: String,
                      onGo: (String) -> Unit, onDismiss: () -> Unit) {
    var pick by rememberSaveable { mutableStateOf(initial) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = Type.cardTitle.copy(fontSize = 22.sp, lineHeight = 28.sp), modifier = Modifier.semantics { heading() })
            Text(body, style = Type.support)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                options.forEach { (id, label, sub) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).background(if (pick == id) T.secondaryContainer else T.surfaceHigh)
                        .clickable(role = Role.RadioButton) { pick = id }.semantics { selected = pick == id }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(pick == id, null, colors = RadioButtonDefaults.colors(selectedColor = T.primary, unselectedColor = T.text2))
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                            Text(sub, style = Type.small)
                        }
                    }
                }
            }
            PrimaryButton(button, modifier = Modifier.fillMaxWidth(), height = 56.dp) { onGo(pick); onDismiss() }
        }
    }
}

/**
 * The video player (B3, B4): the picture, a seek bar, back and forward 5 s, and one switch:
 * Video or Audio only. Audio only drops the picture and the sound carries on from the same
 * moment. The button under it is Edit video (Clip Studio) or Edit audio (the clip's sound editor).
 */
@Composable
internal fun VideoPlayer(v: PhoneVideo, top: String, title: String, audioFirst: Boolean, onEditVideo: () -> Unit, onEditAudio: () -> Unit,
                        onShare: () -> Unit, onClose: () -> Unit) {
    var audioOnly by remember { mutableStateOf(audioFirst) }
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableIntStateOf(0) }
    var dur by remember { mutableIntStateOf(maxOf(1, v.lengthMs.toInt())) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    val mp = remember(v.path) { MediaPlayer() }
    DisposableEffect(v.path) {
        // the app's own player steps aside, so only this one sounds
        if (ClipPlayer.playback.value.playing) ClipPlayer.stop()
        runCatching {
            mp.setDataSource(v.path)
            mp.setOnPreparedListener { dur = maxOf(1, it.duration); ready = true; it.start(); playing = true }
            mp.setOnCompletionListener { playing = false }
            mp.prepareAsync()
        }.onFailure { Director.toast("Couldn't play the video.") }
        onDispose { runCatching { mp.release() } }
    }
    LaunchedEffect(playing, ready) { while (playing && ready) { if (dragging == null) pos = runCatching { mp.currentPosition }.getOrDefault(pos); delay(200) } }
    fun seek(to: Int) { if (ready) { val t = to.coerceIn(0, dur); runCatching { mp.seekTo(t) }; pos = t } }
    fun toggle() { if (!ready) return; if (playing) { mp.pause(); playing = false } else { if (pos >= dur - 50) seek(0); mp.start(); playing = true } }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(Icons.Outlined.Close, "Close the player", onClose)
                Column(Modifier.weight(1f).padding(start = 4.dp).semantics(mergeDescendants = true) { heading() }) {
                    Text(top, style = Type.meta.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(title, style = Type.cardTitle.copy(fontSize = 20.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                RoundIcon(Icons.Outlined.Share, "Share the video", onShare)
            }
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFF0B0C0F)).clickable(role = Role.Button, onClickLabel = if (playing) "Pause" else "Play") { toggle() },
                contentAlignment = Alignment.Center) {
                if (!audioOnly) AndroidView(factory = { ctx ->
                    SurfaceView(ctx).apply {
                        keepScreenOn = true
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(h: SurfaceHolder) { runCatching { mp.setDisplay(h) } }
                            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                            override fun surfaceDestroyed(h: SurfaceHolder) { runCatching { mp.setDisplay(null) } }
                        })
                    }
                }, modifier = Modifier.fillMaxSize())
                else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Headphones, null, tint = T.text2, modifier = Modifier.size(48.dp))
                    Text("Audio only · the screen can turn off", style = Type.meta.copy(color = T.text2))
                }
            }
            Column(Modifier.padding(horizontal = 20.dp)) {
                Slider(value = dragging ?: (pos.toFloat() / dur), onValueChange = { dragging = it }, onValueChangeFinished = { dragging?.let { seek((it * dur).toInt()) }; dragging = null },
                    colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised),
                    modifier = Modifier.semantics { contentDescription = "Where in the video" })
                Row {
                    Text(clipLength(((dragging?.times(dur))?.toLong() ?: pos.toLong())), style = Type.meta.copy(color = T.text2, fontFeatureSettings = "tnum"))
                    Spacer(Modifier.weight(1f))
                    Text(clipLength(dur.toLong()), style = Type.meta.copy(color = T.text2, fontFeatureSettings = "tnum"))
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                Skip(Icons.AutoMirrored.Outlined.ArrowBack, "Back 5 seconds") { seek(pos - 5000) }
                Box(Modifier.size(88.dp).clip(CircleShape).background(T.primary).clickable(role = Role.Button) { toggle() }
                    .semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(40.dp))
                }
                Skip(Icons.AutoMirrored.Outlined.ArrowForward, "Forward 5 seconds") { seek(pos + 5000) }
            }
            // Video | Audio only
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(T.sunken)
                .border(BorderStroke(1.dp, T.outlineVariant), RoundedCornerShape(32.dp)).padding(6.dp)) {
                listOf(false to "Video", true to "Audio only").forEach { (audio, label) ->
                    val on = audioOnly == audio
                    Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(if (on) T.secondaryContainer else Color.Transparent)
                        .clickable(role = Role.RadioButton) { audioOnly = audio }.semantics { selected = on },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Icon(if (audio) Icons.Outlined.Headphones else Icons.Outlined.Movie, null, tint = if (on) T.onSecondaryContainer else T.text2, modifier = Modifier.size(20.dp))
                        Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium, color = if (on) T.onSecondaryContainer else T.text2),
                            modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(if (audioOnly) "Edit audio" else "Edit video", Icons.Outlined.Edit, Modifier.padding(horizontal = 20.dp).fillMaxWidth(), height = 64.dp) {
                if (audioOnly) onEditAudio() else onEditVideo()
            }
        }
    }
}

@Composable
private fun Skip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.size(64.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = T.text)
        Text("5 s", style = Type.meta.copy(fontWeight = FontWeight.SemiBold))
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
