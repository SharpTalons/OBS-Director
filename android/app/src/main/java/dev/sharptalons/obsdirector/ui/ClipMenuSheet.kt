package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SavedFiles

/** What a clip's ⋮ can do, from Recordings and from the clip's own page. A null one isn't offered there. */
internal class ClipMenuAsk(
    val r: Recording, val c: Clip, val video: PhoneVideo?,
    /** what the clip's video card says now: its one next step is offered here too */
    val card: VideoCard?,
    val playSound: (() -> Unit)?, val playVideo: (() -> Unit)?, val act: (VideoAct) -> Unit,
    /** cut the video again from the recording; null where it can't be asked for */
    val again: (() -> Unit)?,
    /** it may be asked for also when nothing is wrong with the one there is (the controller) */
    val anyTime: Boolean,
    val share: () -> Unit, val info: (() -> Unit)?, val deleteVideo: (() -> Unit)?, val delete: () -> Unit,
    val editBack: Boolean = false,
)

private class Entry(val icon: ImageVector, val label: String, val end: String = "", val danger: Boolean = false, val enabled: Boolean = true, val go: () -> Unit)

/**
 * A clip's ⋮: its picture, name and star; four large keys (Play video, Play audio, Rename, Share; without a video Play audio,
 * Extract video, Rename, Share); then small groups, Delete clip last.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClipMenu(a: ClipMenuAsk, onDismiss: () -> Unit) {
    val r = a.r; val c = a.c
    val words = rememberCaptionCard(r, c)
    // the captions' one download is asked for after the menu has gone
    var setup by remember { mutableStateOf(false) }
    if (setup) return CaptionSetupSheet { setup = false; onDismiss() }
    fun done(go: () -> Unit) { onDismiss(); go() }
    val card = a.card
    val queued = card?.step == VideoStep.WAITING || card?.step == VideoStep.EXTRACTING
    val getIt = card?.act?.takeIf { a.video == null && !queued && (it == VideoAct.EXTRACT || it == VideoAct.EXTRACT_AGAIN || it == VideoAct.ASK) }

    val keys = ArrayList<Entry>()
    if (a.video != null) {
        a.playVideo?.let { keys += Entry(Icons.Outlined.PlayArrow, "Play video") { done(it) } }
        a.playSound?.let { keys += Entry(Icons.Outlined.Headphones, "Play audio") { done(it) } }
    } else {
        a.playSound?.let { keys += Entry(Icons.Outlined.Headphones, "Play audio") { done(it) } }
        keys += Entry(Icons.Outlined.Movie, when (getIt) { VideoAct.ASK -> "Ask the booth"; VideoAct.EXTRACT_AGAIN -> "Extract again"; else -> "Extract video" },
            enabled = getIt != null) { done { a.act(getIt!!) } }
    }
    keys += Entry(Icons.Outlined.Edit, "Rename") { done { NoteAsk.open(r.file, c.id) } }
    keys += Entry(Icons.Outlined.Share, "Share") { done(a.share) }

    val edit = ArrayList<Entry>()
    edit += Entry(Icons.Outlined.ContentCut, "Edit audio") { done { ClipEditing.open(r, c, back = a.editBack) } }
    edit += Entry(Icons.Outlined.Movie, "Clip Studio") { done { ClipStudioing.open(r, c) } }
    if (words != null) edit += Entry(Icons.Outlined.Subtitles, "Captions", if (words.ready) "Ready" else words.key.orEmpty()) {
        val act = words.act
        if (act == null) done { dev.sharptalons.obsdirector.core.Director.toast(words.line) }
        else {
            var ask = false
            captionDo(act, r, c) { ask = true }
            if (ask) setup = true else onDismiss()
        }
    }

    val videos = ArrayList<Entry>()
    // already asked for: the menu opens the queue instead of offering it again
    if (queued) {
        videos += Entry(Icons.Outlined.Schedule, "In the queue") { done { a.act(VideoAct.QUEUE) } }
        // and, for the controller, the download asked for ahead of time
        if (card?.act == VideoAct.WHEN_READY) videos += Entry(Icons.Outlined.FileDownload, card.buttonName.orEmpty()) { done { a.act(VideoAct.WHEN_READY) } }
    } else if (card?.act != null && card.act != getIt) {
        val act = card.act
        videos += Entry(when (act) { VideoAct.DOWNLOAD -> Icons.Outlined.FileDownload; VideoAct.UPDATE -> Icons.Outlined.WarningAmber; VideoAct.QUEUE -> Icons.Outlined.Schedule; else -> Icons.Outlined.Laptop },
            card.buttonName ?: card.button.orEmpty()) { done { a.act(act) } }
    }
    val again = a.again
    if (again != null && (card?.again == true || a.anyTime && a.video != null && card?.step == VideoStep.ON_PHONE))
        videos += Entry(Icons.Outlined.Laptop, "Extract video again", a.video?.let { v -> listOfNotNull(v.said.ifBlank { null }, if (v.bytes > 0) mbText(v.bytes) else null).joinToString(", ") }.orEmpty()) { done(again) }
    a.info?.let { videos += Entry(Icons.Outlined.Info, "Clip info") { done(it) } }

    val gone = ArrayList<Entry>()
    a.deleteVideo?.let { gone += Entry(Icons.Outlined.Delete, "Delete video", "Sound stays", danger = true) { done(it) } }
    gone += Entry(Icons.Outlined.Delete, "Delete clip", danger = true) { done(a.delete) }

    val body: @Composable () -> Unit = {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MenuHead(r, c, a.video)
            // two by two with large text, so every name stays whole
            val rows = if (bigText()) keys.chunked(2) else listOf(keys)
            rows.forEachIndexed { n, row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { i, k -> BigTile(k, main = n == 0 && i == 0, modifier = Modifier.weight(1f).fillMaxHeight()) }
                }
            }
            listOf(edit, videos, gone).forEach { if (it.isNotEmpty()) Group(it) }
        }
    }
    if (PickSheetInline.on) Box(Modifier.fillMaxSize().background(T.scrim).clickable(onClick = onDismiss).testTag("menuSheet"), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(T.surface).clickable(enabled = false) {}
            .verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp).size(32.dp, 4.dp).clip(CircleShape).background(T.outline))
            body()
        }
    } else ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) { Column(Modifier.verticalScroll(rememberScrollState())) { body() } }
}

@Composable
private fun MenuHead(r: Recording, c: Clip, video: PhoneVideo?) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(width = 104.dp, height = 62.dp).clip(RoundedCornerShape(14.dp)).background(if (video != null) T.video else SoundGround), contentAlignment = Alignment.Center) {
            if (video != null) rememberFrame(video.path, video.savedAt)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            else SoundBars(rememberClipPeaks(r, c), Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp))
        }
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
            Text(c.label.ifBlank { clipTitle(r, c) }, style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(if (c.number > 0) "Clip ${c.number}" else null, clipLength(c.keptMs), clipClock(r, c)).joinToString(" · "),
                style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
        }
        StarToggle(c.favourite) { on -> ClipStore.updateClip(r.file, c.copy(favourite = on)) }
    }
}

@Composable
private fun BigTile(k: Entry, main: Boolean, modifier: Modifier) {
    val bg = if (main) T.primary else T.surfaceHigh
    val ink = if (!k.enabled) T.muted else if (main) T.onPrimary else T.text
    Column(modifier.heightIn(min = 78.dp).clip(RoundedCornerShape(22.dp)).background(bg).clickable(enabled = k.enabled, role = Role.Button, onClick = k.go)
        .semantics(mergeDescendants = true) { if (!k.enabled) disabled() }.padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
        Icon(k.icon, null, tint = ink, modifier = Modifier.size(24.dp))
        Text(k.label, style = Type.label.copy(color = ink, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center, maxLines = 3)
    }
}

@Composable
private fun Group(entries: List<Entry>) {
    val big = bigText()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surfaceHigh)) {
        entries.forEachIndexed { i, e ->
            if (i > 0) HorizontalDivider(Modifier.padding(start = 54.dp), color = T.border)
            val ink = if (e.danger) T.negative else T.text
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.Button, onClick = e.go).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(e.icon, null, tint = if (e.danger) T.negative else T.primary, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.label, style = Type.bodyLarge.copy(color = ink))
                    if (big && e.end.isNotEmpty()) Text(e.end, style = Type.meta.copy(color = T.text2))
                }
                if (!big && e.end.isNotEmpty()) Text(e.end, style = Type.meta.copy(color = T.text2, fontFeatureSettings = "tnum"))
            }
        }
    }
}

/** Delete this video? The clip stays. */
@Composable
internal fun DeleteVideoAsk(key: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val videos by PhoneVideos.videos.collectAsState()
    ConfirmDelete(title = "Delete this video?",
        body = "It goes from this phone" + videos[key]?.savedUri.orEmpty().let { saved ->
            if (saved.isEmpty()) "" else " and from " + SavedFiles.wordsFor(context, saved, SavedFiles.VIDEOS)
        } + ". The clip stays, and the PC still has the video it extracted.",
        confirmLabel = "Delete video", onConfirm = { PhoneVideos.delete(key) }, onDone = onDone)
}
