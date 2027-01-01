package dev.sharptalons.obsdirector.ui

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
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PcApp
import dev.sharptalons.obsdirector.core.VideoJob

/*
 * The PC's video queue as the app shows it: a clip's pill, and the line over Recordings that sums up all the work and opens
 * the Queue page ([QueuePage]). A clip's pill claims no state while the phone isn't connected: it goes with the booth.
 */

/** [job]'s place in the queue, while it waits, kept up to date. */
@Composable
internal fun rememberQueuePlace(job: VideoJob?): QueuePlace? {
    val jobs by Booth.jobs.collectAsState()
    val app by Booth.app.collectAsState()
    return queuePlace(job, jobs, app)
}

/** What is wrong with the PC app, in plain words; null while it works through its list. */
internal fun pcAppWords(app: PcApp?): String? = when {
    app?.running == false -> "The PC app isn't running."
    app?.waitsForStream == true -> STREAM_FULL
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

/** Set where the queue is asked for from a page that has none: Recordings opens it. */
internal val queueAsked = androidx.compose.runtime.mutableStateOf(false)

/** The line at the top of Recordings while anything runs, waits or needs the person: a tap opens the queue. */
@Composable
internal fun QueueLine(summary: String, problem: String?, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(20.dp)).background(T.primaryContainer)
        .clickable(role = Role.Button, onClickLabel = "Open the queue", onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(Icons.Outlined.Schedule, null, tint = T.onPrimaryContainer)
        Column(Modifier.weight(1f)) {
            Text("Queue", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium, color = T.onPrimaryContainer))
            Text(listOfNotNull(summary, problem).joinToString(" · "), style = Type.body.copy(color = T.onPrimaryContainer), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.onPrimaryContainer)
    }
}

/** Try again for a video there was no room for: looked at now, and said if there still isn't. */
internal fun tryRoom(context: android.content.Context, bytes: Long) {
    val space = dev.sharptalons.obsdirector.core.PhoneStorage.read(context)
    if (!enoughRoom(bytes, space.freeBytes, space.totalBytes)) Director.toast("Still not enough room on this phone.") else PhoneVideos.retry()
}
