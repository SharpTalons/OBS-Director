package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.SizeChoice
import dev.sharptalons.obsdirector.core.VideoSizes
import androidx.compose.runtime.collectAsState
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

/**
 * The one place that asks the size (box 15): the video's own, then smaller ones ([VideoSizes]), each with about how big it
 * is and one of them suggested; a size that doesn't fit on the phone says so and can't be chosen. For a video the PC has
 * made it downloads it now; while it is still on the queue the same question is "Download when ready".
 */
@Composable
internal fun DownloadSheet(obsFile: String, clipId: String, job: VideoJob, heading: String, title: String, lengthMs: Long, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val space = remember { PhoneStorage.read(context) }
    val wishes by PhoneVideos.wanted.collectAsState()
    val wish = wishes["$obsFile|$clipId"]
    val ahead = !job.done
    val choices = VideoSizes.choices(job.video, lengthMs)
    fun fits(c: SizeChoice) = enoughRoom(c.bytes, space.freeBytes, space.totalBytes)
    // what the person tapped; until then what they chose before, else the suggested one, which follows what the PC finds out
    var tapped by rememberSaveable(obsFile, clipId) { mutableStateOf<String?>(null) }
    val picked = (tapped ?: wish?.asked)?.let { VideoSizes.keep(it, choices) } ?: VideoSizes.first(choices, ::fits)
    val choice = choices.first { it.quality == picked }
    fun size(c: SizeChoice) = (if (c.exact) "" else "about ") + mbText(c.bytes)
    val words = if (ahead) "Download when ready" else "Download to phone"
    BoxSheet(words, if (ahead) "It comes to this phone by itself once the PC has extracted it." else null, onClose = onDismiss, closeName = "Close $words",
        main = BoxKey(if (fits(choice)) (if (ahead) "Download when ready" else "Download") + " · " + size(choice) else "Not enough room",
            Icons.Outlined.FileDownload, enabled = fits(choice), name = "$words, ${VideoSizes.label(picked)}, ${size(choice)}") {
            if (ahead) PhoneVideos.fetchWhenReady(obsFile, clipId, picked, title, lengthMs) else {
                PhoneVideos.dontFetch(obsFile, clipId)
                PhoneVideos.get(obsFile, clipId, job, picked, title, lengthMs)
            }
            onDismiss()
        },
        second = if (ahead && wish != null) BoxKey("Don't download") { PhoneVideos.dontFetch(obsFile, clipId); onDismiss() } else null) {
        ClipCard(heading, clipLength(lengthMs))
        Column {
            choices.forEachIndexed { i, c ->
                val room = fits(c)
                RadioRow(c.title, c.line, size(c), on = picked == c.quality, enabled = room, why = if (room) null else "Not enough room on this phone",
                    mark = if (c.suggested) "Suggested" else null) { tapped = c.quality }
                if (i < choices.lastIndex) HorizontalDivider(color = T.rule)
            }
        }
        Text((if (space.totalBytes > 0) "${bytesText(space.freeBytes)} free here. " else "") + "It goes to " +
            dev.sharptalons.obsdirector.core.SavedFiles.where(androidx.compose.ui.platform.LocalContext.current, dev.sharptalons.obsdirector.core.SavedFiles.VIDEOS) + " on this phone, and stays on the PC too.",
            style = Type.body.copy(color = T.text2))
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
