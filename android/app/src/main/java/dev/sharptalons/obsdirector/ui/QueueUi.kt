package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.CircleShape
import dev.sharptalons.obsdirector.core.VideoSizes
import dev.sharptalons.obsdirector.core.PhoneVideos
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PcApp
import dev.sharptalons.obsdirector.core.VideoJob
import dev.sharptalons.obsdirector.core.VideoQueue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * The PC's video queue as the app shows it: a clip's pill, the line over Recordings and the sheet listing what is to come.
 * Nothing here claims a state while the phone isn't connected: the line and pills go with the booth.
 */

/** [job]'s place in the queue, while it waits, kept up to date. */
@Composable
internal fun rememberQueuePlace(job: VideoJob?): QueuePlace? {
    val jobs by Booth.jobs.collectAsState()
    val app by Booth.app.collectAsState()
    val status by Director.status.collectAsState()
    return queuePlace(job, jobs, status.recActive || status.streamActive, app)
}

/** What is wrong with the PC app, in plain words; null while it works through its list. */
internal fun pcAppWords(app: PcApp?): String? = when {
    app?.running == false -> "The PC app isn't running."
    app?.paused == true -> "The PC app is paused."
    else -> null
}

/** A clip's place in the queue ("In the queue · next"), or with [progress] how far it is being made, with a thin bar under it. */
@Composable
internal fun QueuePill(words: String, progress: Float?, modifier: Modifier = Modifier, later: String? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(Modifier.clip(RoundedCornerShape(10.dp)).background(if (progress != null) T.primaryContainer else T.raised).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val ink = if (progress != null) T.onPrimaryContainer else T.text
            Icon(if (progress != null) Icons.Outlined.Sync else Icons.Outlined.Schedule, null, tint = ink, modifier = Modifier.size(16.dp))
            Text(words, style = Type.body.copy(fontWeight = FontWeight.Medium, color = ink), modifier = Modifier.weight(1f, fill = false))
            // it will come to this phone by itself: a small mark, and TalkBack hears the words
            if (later != null) Icon(Icons.Outlined.FileDownload, later, tint = ink, modifier = Modifier.size(16.dp))
        }
        if (progress != null) Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(T.raised)) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(T.primary))
        }
    }
}

/** The line at the top of Recordings while anything waits or is being made: a tap opens the queue. */
@Composable
internal fun QueueLine(summary: String, problem: String?, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(20.dp)).background(T.primaryContainer)
        .clickable(role = Role.Button, onClickLabel = "Open the queue", onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(Icons.Outlined.VideoLibrary, null, tint = T.onPrimaryContainer)
        Column(Modifier.weight(1f)) {
            Text("Video queue", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium, color = T.onPrimaryContainer))
            Text(listOfNotNull(summary, problem).joinToString(" · "), style = Type.body.copy(color = T.onPrimaryContainer), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.onPrimaryContainer)
    }
}

/** A queue row's clip as this phone knows it: its name, its length (0: not known) and, when it is on this phone, how to open it. */
internal class QueueClip(val name: String, val lengthMs: Long, val open: (() -> Unit)?)

/**
 * The sheet "Video queue": what the PC has yet to make, by session in the day's colours, each with its state. A tap on a clip
 * this phone has opens its Clip info. For the controller each clip's video has a key to ask for its download ahead of time
 * ([onWhenReady]). [clipOf] finds what this phone knows of a job's clip.
 */
@Composable
internal fun QueueSheet(clipOf: (VideoJob) -> QueueClip, atOf: (String) -> Long?, onWhenReady: ((VideoJob) -> Unit)?, onDismiss: () -> Unit) {
    val jobs by Booth.jobs.collectAsState()
    val app by Booth.app.collectAsState()
    val status by Director.status.collectAsState()
    val wanted by PhoneVideos.wanted.collectAsState()
    val live = status.recActive || status.streamActive
    val room by PhoneVideos.noRoom.collectAsState()
    // and, after those, the videos that are ready but have no room on this phone
    val short = room.keys.mapNotNull { key -> jobs.filter { it.done && it.kind.isEmpty() && "${it.file}|${it.clipId}" == key }.maxByOrNull { it.created } }
    val coming = VideoQueue.inOrder(jobs).filter { it.kind.isEmpty() || it.kind == "phone" } + short
    BoxSheet("Video queue", pcAppWords(app) ?: if (coming.isEmpty()) "Nothing is waiting." else "The PC extracts these one after another.",
        onClose = onDismiss, closeName = "Close the video queue") {
        for ((file, its) in coming.groupBy { it.file }) {
            val at = atOf(file)
            val tone = DayTones.of(dayHue(at ?: its.first().created))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tone.box).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(at?.let { SimpleDateFormat("EEEE d MMMM · HH:mm", Locale.getDefault()).format(Date(it)) } ?: file.substringBeforeLast('.'),
                    style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = tone.bright), modifier = Modifier.padding(horizontal = 6.dp).semantics { heading() })
                for (j in its) {
                    val clip = clipOf(j)
                    val copy = j.kind == "phone"
                    val wish = if (copy) null else wanted["$file|${j.clipId}"]
                    val later = wish?.let { "Downloads when ready · " + VideoSizes.label(VideoSizes.effective(it.asked, j.video)) }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.surface), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)
                            .then(if (clip.open != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open Clip info") { onDismiss(); clip.open.invoke() } else Modifier)
                            .semantics(mergeDescendants = true) { }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(clip.name, style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (copy) Text("Copy for a phone" + (if (j.height > 0) ", ${j.height}p" else ""), style = Type.body.copy(color = T.text2))
                            if (VideoQueue.running(j)) QueuePill((if (copy) "Making " else "Extracting ") + "${(j.progress.coerceIn(0.0, 1.0) * 100).toInt()}%", j.progress.toFloat())
                            else if (!j.done) QueuePill(VideoQueue.words(j, jobs, live, app?.paused == true), null)
                            val needs = if (j.done) room["$file|${j.clipId}"] else null
                            if (j.done) missingWords(j.warning, j.missing)?.let { Text(it, style = Type.body.copy(fontWeight = FontWeight.Medium, color = T.warning)) }
                            if (needs != null) {
                                Text("Not enough room on this phone · needs " + mbText(needs), style = Type.body.copy(color = T.warning))
                                val context = LocalContext.current
                                Text("Try again", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
                                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { tryRoom(context, needs) }
                                        .padding(vertical = 14.dp))
                            } else if (later != null) Text(later, style = Type.body.copy(color = T.primary))
                        }
                        if (!copy && onWhenReady != null && clip.lengthMs > 0) {
                            val name = if (wish != null) "Change the size it downloads in when ready" else "Download when ready"
                            Box(Modifier.padding(end = 6.dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onDismiss(); onWhenReady(j) }
                                .semantics { contentDescription = "$name, ${clip.name}" }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.FileDownload, null, tint = T.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Try again for a video there was no room for: looked at now, and said if there still isn't. */
internal fun tryRoom(context: android.content.Context, bytes: Long) {
    val space = dev.sharptalons.obsdirector.core.PhoneStorage.read(context)
    if (!enoughRoom(bytes, space.freeBytes, space.totalBytes)) Director.toast("Still not enough room on this phone.") else PhoneVideos.retry()
}
