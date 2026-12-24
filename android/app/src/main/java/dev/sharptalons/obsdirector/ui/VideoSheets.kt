package dev.sharptalons.obsdirector.ui

import androidx.compose.runtime.setValue
import androidx.compose.material.icons.filled.PlayArrow
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.HorizontalDivider
import dev.sharptalons.obsdirector.core.PhoneStorage
import dev.sharptalons.obsdirector.core.bytesText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.VideoJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The sheets and pieces a clip's video goes through, shared by Recordings, Clip info and the players: Extract video using
 * clip, Download to phone, a video's first frame, and opening it in the app's one video player. (The session's own page
 * that held them went into the Recordings list in 0.30.)
 */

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

/** The three sizes a video comes to the phone in, with the line each says. */
private val qualities = listOf(
    Triple("720", "720p", "Good for WhatsApp, Status and Reels"),
    Triple("1080", "1080p", "Sharp, for YouTube and Facebook"),
    Triple("full", "Original", "As the PC extracted it, full camera quality. For editing"),
)

/** The sizes as radio rows with about how big each is; one that doesn't fit on the phone says so and can't be chosen. */
@Composable
private fun QualityRows(lengthMs: Long, picked: String, space: PhoneStorage.Space, onPick: (String) -> Unit) {
    Column {
        qualities.forEachIndexed { i, (id, label, line) ->
            val bytes = PhoneVideos.estimate(lengthMs, id)
            val fits = enoughRoom(bytes, space.freeBytes, space.totalBytes)
            RadioRow(label, line, "about " + mbText(bytes), on = picked == id, enabled = fits, why = if (fits) null else "Not enough room on this phone") { onPick(id) }
            if (i < qualities.lastIndex) HorizontalDivider(color = T.rule)
        }
    }
}

/** The first size that fits on the phone, 720p first; 720p when none does (its row says why). */
private fun firstThatFits(lengthMs: Long, space: PhoneStorage.Space): String =
    qualities.firstOrNull { enoughRoom(PhoneVideos.estimate(lengthMs, it.first), space.freeBytes, space.totalBytes) }?.first ?: "720"

/**
 * Download to phone (box 15): the extracted video from the PC, in one of three sizes with about how big it is. The main
 * key says what it will take ("Download 429 MB"); a size that doesn't fit on the phone says so and can't be chosen.
 */
@Composable
internal fun DownloadSheet(obsFile: String, clipId: String, job: VideoJob, heading: String, title: String, lengthMs: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val space = remember { PhoneStorage.read(context) }
    var picked by rememberSaveable { mutableStateOf(firstThatFits(lengthMs, space)) }
    val bytes = PhoneVideos.estimate(lengthMs, picked)
    val fits = enoughRoom(bytes, space.freeBytes, space.totalBytes)
    BoxSheet("Download to phone", null, onClose = onDismiss, closeName = "Close Download to phone",
        main = BoxKey(if (fits) "Download · about ${mbText(bytes)}" else "Not enough room", Icons.Outlined.FileDownload, enabled = fits,
            name = "Download to phone, ${PhoneVideos.qualityLabel(picked)}, about ${mbText(bytes)}") {
            PhoneVideos.get(obsFile, clipId, job, picked, title, lengthMs); onDismiss()
        }) {
        ClipCard(heading, clipLength(lengthMs))
        QualityRows(lengthMs, picked, space) { picked = it }
        Text((if (space.totalBytes > 0) "${bytesText(space.freeBytes)} free here. " else "") + "It goes to " +
            dev.sharptalons.obsdirector.core.SavedFiles.where(dev.sharptalons.obsdirector.core.SavedFiles.VIDEOS) + " on this phone, and stays on the PC too.",
            style = Type.body.copy(color = T.text2))
    }
}

/**
 * Extract video using clip (box 14): the clip's card, when (now or after the service), and for the controller whether it
 * comes to this phone by itself once it's ready, and in which size. A listener asks the controller for it instead.
 * [onGo] gets now or not, and the size to send it in ("720", "1080", "full"), or null for later.
 */
@Composable
internal fun ExtractSheet(obsFile: String, n: Int?, clip: Clip, lengthMs: Long, recording: Boolean, controller: Boolean,
                          onGo: (now: Boolean, send: String?) -> Unit, onDismiss: () -> Unit, sendFirst: String = "later") {
    val context = LocalContext.current
    val space = remember { PhoneStorage.read(context) }
    var whenTo by rememberSaveable(obsFile, clip.id) { mutableStateOf(if (recording) "after" else "now") }
    var send by rememberSaveable(obsFile, clip.id) { mutableStateOf(sendFirst) }
    var quality by rememberSaveable(obsFile, clip.id) { mutableStateOf(firstThatFits(lengthMs, space)) }
    val sendFits = enoughRoom(PhoneVideos.estimate(lengthMs, quality), space.freeBytes, space.totalBytes)
    // the booth list's number, else the clip's own
    val num = n ?: clip.number.takeIf { it > 0 }
    val name = clip.note.trim().ifEmpty { num?.let { "Clip $it" } ?: "This clip" }
    BoxSheet(if (controller) "Extract video using clip" else "Ask for the video",
        (if (controller) "" else "The controller approves it. ") + "Cut from the OBS recording on the PC, full camera quality.", onClose = onDismiss,
        closeName = if (controller) "Close Extract video" else "Close Ask for the video",
        main = BoxKey(if (controller) "Extract video using clip" else "Ask for it", Icons.Outlined.Laptop, enabled = !controller || send == "later" || sendFits) {
            onGo(whenTo == "now", if (controller && send == "ready") quality else null); onDismiss()
        }) {
        // the name, and under it the number (when the name isn't already it) and the length
        ClipCard(name, listOfNotNull(num?.let { "Clip $it" }?.takeIf { it != name }, clipLength(lengthMs)).joinToString(" · "))
        ChoiceCards("When", listOf(
            Triple("now", "Now", "Ready in about ${maxOf(1, lengthMs / 60_000)} min. The PC works harder" + (if (recording) " while OBS records." else ".")),
            Triple("after", "After the service", "Starts when OBS stops recording and streaming.")), whenTo) { whenTo = it }
        if (controller) {
            ChoiceCards("Send to this phone", listOf(
                Triple("later", "Later", "Stays on the PC until you tap Download."),
                Triple("ready", "When it's ready", "${PhoneVideos.qualityLabel(quality)}, about ${mbText(PhoneVideos.estimate(lengthMs, quality))}. It comes by itself.")), send) { send = it }
            if (send == "ready") {
                BoxLabel("Size")
                QualityRows(lengthMs, quality, space) { quality = it }
            }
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

/** For screenshots: menu sheets drawn in place instead of over the screen. */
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
