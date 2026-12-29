package dev.sharptalons.obsdirector.ui

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SavedFiles
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.VideoJob
import dev.sharptalons.obsdirector.core.VideoSizes
import dev.sharptalons.obsdirector.core.ownNumber
import dev.sharptalons.obsdirector.core.sizeWords
import dev.sharptalons.obsdirector.core.videoName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** One video on this phone: the list's ([v]) with its clip when it is found, or a file the list doesn't know. */
private data class VideoHeld(val id: String, val savedAt: Long, val bytes: Long, val v: PhoneVideo?, val address: String, val name: String,
                         val r: Recording? = null, val c: Clip? = null)

/** How many videos the Videos key says: all those on this phone. */
@Composable
internal fun videoCount(): Int {
    val videos by PhoneVideos.videos.collectAsState()
    val unlisted by PhoneVideos.unlisted.collectAsState()
    return videos.size + unlisted.size
}

/** A file: address or path as a path; a content: address stays itself. */
private fun pathOrAddress(address: String): String = if (address.startsWith("file:")) Uri.parse(address).path.orEmpty() else address

private data class Looks(val picture: ImageBitmap?, val lengthMs: Long)

/** A frame and the length of the video at [from] (a path or a content: address), read off the main thread. */
@Composable
private fun rememberLooks(from: String, stamp: Long): Looks {
    val context = LocalContext.current
    return produceState(Looks(null, 0), from, stamp) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val m = MediaMetadataRetriever()
                try {
                    if (from.startsWith("content:")) m.setDataSource(context, Uri.parse(from)) else m.setDataSource(from)
                    Looks(m.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.asImageBitmap(),
                        m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0)
                } finally { m.release() }
            }.getOrDefault(Looks(null, 0))
        }
    }.value
}

/**
 * Videos: every video on this phone, whether its clip is found or not, newest saved first under "Today", "Yesterday" and full
 * dates, then the PC's finished ones that aren't here. [onShow] opens Recordings at "recording|clip".
 */
@Composable
internal fun VideosPage(modifier: Modifier, onBack: () -> Unit, onShow: (String) -> Unit, clock: () -> Long = System::currentTimeMillis) {
    val context = LocalContext.current
    val videos by PhoneVideos.videos.collectAsState()
    val unlisted by PhoneVideos.unlisted.collectAsState()
    val coming by PhoneVideos.coming.collectAsState()
    val all by ClipStore.recordings.collectAsState()
    val jobs by Booth.jobs.collectAsState()
    val link by Director.link.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val today by produceState(clock(), clock) { while (true) { delay(60_000); val t = clock(); if (dateKey(t) != dateKey(value)) value = t } }
    LaunchedEffect(Unit) { PhoneVideos.look() }
    var menuFor by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteFor by rememberSaveable { mutableStateOf<String?>(null) }
    var watch by remember { mutableStateOf<String?>(null) }
    var download by rememberSaveable { mutableStateOf<String?>(null) }

    val shown = remember(videos, unlisted, all) {
        val clips = all.flatMap { r -> r.clips.map { it.id to (r to it) } }.toMap()
        videos.values.map { v ->
            val found = clips[v.clipId]
            VideoHeld(v.key, v.savedAt, v.bytes, v, v.savedUri, found?.second?.shortName() ?: v.name.substringBefore(" · ").removeSuffix(".mp4").ifBlank { "Video" },
                found?.first, found?.second)
        } + unlisted.map { VideoHeld(it.address, it.savedAt, it.bytes, null, it.address, it.name.removeSuffix(".mp4")) }
    }
    val days = videoDays(shown, { it.savedAt }, today)
    val onPc = if (link == LinkState.CONNECTED) videosOnPc(jobs, videos.keys) else emptyList()

    /** The name under a video's: its recording's, else its day. */
    fun where(s: VideoHeld): String = when {
        s.v == null -> "In OBS Director › Videos"
        s.v.obsFile.isNotBlank() -> s.v.obsFile.substringBeforeLast('.')
        else -> s.r?.let { fullDate(it.startedAt) }.orEmpty()
    }
    fun share(s: VideoHeld) {
        val r = s.r; val c = s.c
        // a clip's video goes with its note; a file nothing is known of goes as it is
        if (r != null && c != null) return ShareAsk.open(r, c, video = s.v?.path ?: pathOrAddress(s.address), audio = false)
        val path = s.v?.path ?: pathOrAddress(s.address)
        if (path.startsWith("content:")) ShareOut.openSaved(context, Uri.parse(path), s.name) else ShareOut.open(context, File(path), "video/mp4", s.name)
    }

    Column(modifier.semantics { paneTitle = "Videos" }) {
        Box(Modifier.padding(horizontal = 8.dp)) { PageHead("Videos", onBack) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            if (shown.isEmpty()) item("none") {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(18.dp)).background(T.surface).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("No videos on this phone yet", style = Type.body.copy(fontWeight = FontWeight.Medium))
                    Text("Extract a clip's video, then Download it. It shows here.", style = Type.support)
                }
            }
            days.forEach { (day, its) ->
                item("day-$day") { Heading(day) }
                items(its, key = { it.id }) { s ->
                    VideoRow(s.name, where(s), pathOrAddress(s.v?.path ?: s.address), s.savedAt, s.v?.lengthMs ?: 0, s.bytes,
                        note = coming[s.id]?.words, onClick = { watch = s.id }) {
                        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { menuFor = s.id }
                            .semantics { contentDescription = "More for ${s.name}" }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.MoreVert, null, tint = T.text2)
                        }
                    }
                }
            }
            if (onPc.isNotEmpty()) {
                item("pc") { Heading("On the PC") }
                items(onPc, key = { "pc-${it.id}" }) { j -> PcRow(j, all, coming["${j.file}|${j.clipId}"]?.words, controller) { download = j.id } }
            }
        }
    }

    shown.firstOrNull { it.id == menuFor }?.let { s ->
        MenuSheet(s.name, where(s), onDismiss = { menuFor = null }) { done ->
            MenuRow(Icons.Outlined.Share, "Share") { done(); share(s) }
            val r = s.r; val c = s.c
            if (r != null && c != null) {
                MenuRow(Icons.AutoMirrored.Outlined.List, "Show in Recordings") { done(); onShow("${r.file}|${c.id}") }
                MenuRow(Icons.Outlined.Movie, "Clip Studio") { done(); ClipStudioing.open(r, c) }
            }
            MenuRow(Icons.Outlined.Delete, "Delete video", danger = true) { done(); deleteFor = s.id }
        }
    }
    shown.firstOrNull { it.id == deleteFor }?.let { s ->
        val saved = s.address
        ConfirmDelete(title = "Delete this video?",
            body = "It goes from this phone" + (if (s.v == null || saved.isEmpty()) "" else " and from " + SavedFiles.wordsFor(context, saved, SavedFiles.VIDEOS)) +
                "." + (if (s.c != null) " The clip stays." else "") + if (s.v != null) " The PC still has the video it extracted." else "",
            confirmLabel = "Delete video", onConfirm = { if (s.v != null) PhoneVideos.delete(s.id) else PhoneVideos.deleteUnlisted(s.address) },
            onDone = { deleteFor = null })
    }
    shown.firstOrNull { it.id == watch }?.let { s ->
        val r = s.r; val c = s.c
        if (s.v != null && r != null && c != null) VideoPlayer(s.v, top = sessionDateWords(sessionStart(r, c)), title = clipTitle(r, c), audioFirst = false, r = r, c = c,
            onEditVideo = { ClipStudioing.open(r, c) }, onEditAudio = { ClipEditing.open(r, c) }, onShare = { share(s) }, onClose = { watch = null })
        else PlainVideo(s.name, pathOrAddress(s.v?.path ?: s.address), onShare = { share(s) }) { watch = null }
    }
    jobs.firstOrNull { it.id == download }?.let { j ->
        val x = all.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == j.clipId }?.let { r to it } }
        val listed = Booth.lists.collectAsState().value[j.file]?.firstOrNull { it.id == j.clipId }
        val title = x?.let { clipTitle(it.first, it.second) } ?: listed?.name ?: videoName(j, ownNumber(all, j.clipId))
        DownloadSheet(j.file, j.clipId, j, title, title, x?.second?.keptMs ?: listed?.keptMs ?: 0L) { download = null }
    }
}

@Composable
private fun Heading(words: String) = Text(words, style = Type.title.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp).semantics { heading() })

@Composable
private fun VideoRow(name: String, sub: String, from: String, stamp: Long, lengthMs: Long, bytes: Long, note: String?, onClick: () -> Unit, end: @Composable () -> Unit) {
    val looks = rememberLooks(from, stamp)
    val length = lengthMs.takeIf { it > 0 } ?: looks.lengthMs
    val picture: @Composable () -> Unit = {
        Box(Modifier.width(96.dp).height(56.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            looks.picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
    val words: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = Type.row.copy(fontWeight = FontWeight.SemiBold), maxLines = if (bigText()) 4 else 2, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(sub, style = Type.small.copy(color = T.text2), maxLines = if (bigText()) 3 else 1, overflow = TextOverflow.Ellipsis)
            Text(note ?: listOfNotNull(if (length > 0) clipLength(length) else null, sizeWords(bytes)).joinToString(" · "),
                style = Type.small.copy(color = T.text2, fontFeatureSettings = "tnum"))
        }
    }
    val open = Modifier.clickable(role = Role.Button, onClickLabel = "Play", onClick = onClick).semantics(mergeDescendants = true) { }
    Box(Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(18.dp)).background(T.surface)) {
        // with large text the words take the whole width, under the picture
        if (bigText()) {
            Column(Modifier.fillMaxWidth().then(open).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { picture(); words() }
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { end() }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).heightIn(min = 72.dp).then(open).padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) { picture(); words() }
            end()
        }
    }
}

/** A finished video on the PC that isn't on this phone. */
@Composable
private fun PcRow(j: VideoJob, all: List<Recording>, coming: String?, controller: Boolean, onDownload: () -> Unit) {
    val x = all.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == j.clipId }?.let { r to it } }
    val name = x?.second?.shortName() ?: videoName(j, ownNumber(all, j.clipId))
    val bytes = j.video?.let { VideoSizes.bytes(it, x?.second?.keptMs ?: 0, "full") } ?: 0L
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(18.dp)).background(T.surface).heightIn(min = 64.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = Type.row.copy(fontWeight = FontWeight.SemiBold), maxLines = if (bigText()) 4 else 2, overflow = TextOverflow.Ellipsis)
            Text(j.file.substringBeforeLast('.'), style = Type.small.copy(color = T.text2))
            val facts = coming ?: listOfNotNull(x?.let { clipLength(it.second.keptMs) }, bytes.takeIf { it > 0 }?.let(::sizeWords)).joinToString(" · ")
            if (facts.isNotEmpty()) Text(facts, style = Type.small.copy(color = T.text2, fontFeatureSettings = "tnum"))
        }
        if (controller && coming == null) Box(Modifier.size(48.dp).clip(CircleShape).background(T.secondaryContainer).clickable(role = Role.Button, onClick = onDownload)
            .semantics { contentDescription = "Download $name" }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.FileDownload, null, tint = T.onSecondaryContainer)
        }
    }
}

/** The plain player, for a video with no clip: the picture with Android's own keys, Share and Close. */
@Composable
private fun PlainVideo(name: String, from: String, onShare: () -> Unit, onClose: () -> Unit) {
    LaunchedEffect(from) { ClipPlayer.stop(); VideoNow.close() }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(factory = { ctx ->
                VideoView(ctx).apply {
                    val keys = MediaController(ctx)
                    keys.setAnchorView(this)
                    setMediaController(keys)
                    if (from.startsWith("content:")) setVideoURI(Uri.parse(from)) else setVideoPath(from)
                    setOnPreparedListener { start() }
                    setOnErrorListener { _, _, _ -> Director.toast("Couldn't play the video."); true }
                }
            }, modifier = Modifier.fillMaxWidth().align(Alignment.Center), onRelease = { it.stopPlayback() })
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Close" },
                    contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, null, tint = Color.White) }
                Text(name, style = Type.lead.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onShare).semantics { contentDescription = "Share" },
                    contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Share, null, tint = Color.White) }
            }
        }
    }
}
