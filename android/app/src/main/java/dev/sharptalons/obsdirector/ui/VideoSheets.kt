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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.selected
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
                // each choice 48 dp high to touch, inside the 56 dp track
                Row(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(28.dp)).background(T.surfaceHigh).padding(4.dp)
                    .semantics { contentDescription = t.label },
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    t.options.forEach { (id, label) ->
                        val on = now == id
                        Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(if (on) T.primary else Color.Transparent)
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
