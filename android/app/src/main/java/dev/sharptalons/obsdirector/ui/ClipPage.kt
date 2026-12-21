package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Busy
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.ClipRepair
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RepairManager
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.Sync
import dev.sharptalons.obsdirector.core.SyncManager
import dev.sharptalons.obsdirector.core.VideoEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Clips that asked "Sync its audio to repair": once their OBS recording's sound is on the phone,
 * the repair follows by itself, so one press takes it all the way to Repaired.
 */
object RepairWish {
    private val state = MutableStateFlow<Set<String>>(emptySet())
    val wished: StateFlow<Set<String>> get() = state
    fun add(key: String) { state.value = state.value + key }
    fun done(key: String) { state.value = state.value - key }
}

/**
 * The clip info page (0.29): the clip and its picture (its video's, when it has one), then one
 * full-width row per action, each with its whole name, in a fixed order:
 * Play video (with a video) · Play audio · Sync its audio to repair (when it needs it) · Edit note ·
 * Edit audio · Clip to Clip Studio · Extract video using clip (or "again", when the sound changed or
 * it failed) · Download extracted video to this phone · Share; Delete clip last, in red.
 */
@Composable
internal fun ClipSheetBody(r: Recording, c: Clip, playing: Boolean, onPlay: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit,
                           onPlayVideo: (PhoneVideo) -> Unit = {}) {
    var mode by rememberSaveable(c.id) { mutableStateOf("clip") } // clip, note
    val all by ClipStore.recordings.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    val busy by Busy.now.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = clipKey(r, c)
    val sharing = "share:$key" in busy
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (mode == "note") {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Note and tags", style = Type.cardTitle.copy(fontSize = 22.sp), modifier = Modifier.semantics { heading() })
                Text(c.shortName() + " · " + clipMeta(r, c), style = Type.support, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            NoteEditor(c.note, c.tags, distinctTags(all.flatMap { rec -> rec.clips.flatMap { it.tags } }), onSave = { t, tags ->
                ClipStore.updateClip(r.file, c.copy(note = t.trim(), tags = tags))
                Director.toast("Saved")
                mode = "clip"
            }, onCancel = { mode = "clip" })
            return@Column
        }

        val pv = rememberClipVideo(r, c)
        val phone by PhoneVideos.videos.collectAsState()
        val coming by PhoneVideos.coming.collectAsState()
        val wanted by PhoneVideos.wanted.collectAsState()
        val status by Director.status.collectAsState()
        // the video on this phone: from the booth's record of it, or any the phone has for this clip
        val onPhone = pv?.let { phone["${it.file}|${c.id}"] } ?: r.obsFiles().firstNotNullOfOrNull { f -> phone["$f|${c.id}"] }
        val arriving = pv?.let { coming["${it.file}|${c.id}"] }
        val job = pv?.job
        var extracting by remember { mutableStateOf(false) }
        var downloading by remember { mutableStateOf(false) }
        var shareAsk by remember { mutableStateOf(false) }

        // the clip's sound changed since its video was made: said under the video, in amber
        val inFile = pv?.fileClip ?: r.obsFiles().firstNotNullOfOrNull { f -> r.forObsFile(f).clips.firstOrNull { it.id == c.id } }
        val change by produceState<VideoEdit.Change?>(null, onPhone, inFile) {
            value = if (onPhone == null || inFile == null) null
            else withContext(Dispatchers.IO) { runCatching { VideoEdit.change(onPhone, inFile, r, c) }.getOrNull() }
        }
        val soundChanged = change?.takeIf { !it.none && onPhone != null && inFile != null && onPhone.keptAs != VideoEdit.sigOf(inFile) }

        ClipHead(r, c, onPhone, onPlayVideo)
        if (c.tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            c.tags.forEach { SmallLabel(tagLabel(it), Tint(T.tertiaryContainer, T.onTertiaryContainer)) }
        }

        // the video, when there is one: where it stands, and the amber line that brings it in line with the sound
        if (onPhone != null) VideoStateCard(onPhone, soundChanged, onOpen = { onPlayVideo(onPhone) }, onFix = { ClipStudioing.fix(r, c) })

        // the two players: the video first and big when there is one, the sound smaller
        if (onPhone != null) SheetMainButton("Play video", Icons.Outlined.PlayArrow) { onPlayVideo(onPhone) }
        ActionRow(when { loading == key -> "Loading…"; playing -> "Playing audio…"; else -> "Play audio" }, Icons.Outlined.Headphones,
            tone = if (onPhone == null) Tint(T.primaryContainer, T.onPrimaryContainer) else null, compact = true, working = loading == key, onClick = onPlay)

        SyncRepairRow(r, c)

        ActionRow(if (c.note.isBlank()) "Add a note" else "Edit note", Icons.Outlined.Edit) { mode = "note" }
        // the editor is a page of its own over this sheet; Save or Cancel there comes back here
        ActionRow("Edit audio", Icons.Outlined.ContentCut) { ClipEditing.open(r, c, back = true) }
        // the video and its sound when it has a video, else the sound
        ActionRow("Clip to Clip Studio", Icons.Outlined.Movie,
            sub = if (onPhone != null) "The video and its sound" else "The sound, to add pictures, words and music") { ClipStudioing.open(r, c) }

        // Extract video using clip: its state on the PC. Once a video exists it comes back only as "again",
        // when the sound changed or the video failed.
        val failed = job?.state == "failed" || job?.state == "missing"
        val hasVideo = onPhone != null || job?.done == true
        val again = soundChanged != null || pv?.changed == true
        if (pv != null) when {
            failed -> ActionRow("Extract video again", Icons.Outlined.ErrorOutline, tone = Tints.rec,
                sub = if (job?.state == "missing") "The PC can't find this recording. Check it's in OBS's recordings folder."
                else job?.error?.ifBlank { null } ?: "The video didn't work on the PC") { extracting = true }
            job != null && (job.state == "cutting" || job.state == "checking") ->
                ActionRow("Extracting the video · ${(job.progress * 100).toInt()}%", Icons.Outlined.Laptop, tone = Tints.blue, progress = job.progress.toFloat())
            job != null && !job.done && job.state != "cancelled" -> ActionRow(
                if (job.whenToMake == "after") "Extracts after the service" else "Waiting on the PC", if (job.whenToMake == "after") Icons.Outlined.Schedule else Icons.Outlined.HourglassTop,
                tone = Tints.amber, sub = "Extract video using clip") { extracting = true }
            hasVideo && again -> ActionRow("Extract video again", Icons.Outlined.Laptop, tone = Tints.amber, sub = "The sound changed since the video was made") { extracting = true }
            hasVideo -> {}
            else -> ActionRow(if (pv.controller) "Extract video using clip" else "Ask the booth for the video", Icons.Outlined.Laptop,
                sub = "The PC cuts it from the OBS recording") { extracting = true }
        }

        // Download extracted video to this phone: once the PC has it, until the phone has it
        when {
            arriving != null -> ActionRow("Downloading to this phone", Icons.Outlined.FileDownload, tone = Tints.blue, sub = arriving.words, progress = arriving.fraction ?: 0f)
            onPhone == null && job?.done == true && pv.controller -> ActionRow("Download extracted video to this phone", Icons.Outlined.FileDownload,
                tone = Tints.ok, sub = "Ready on the PC") { downloading = true }
            onPhone == null && pv != null && job != null && !job.done && wanted.containsKey("${pv.file}|${c.id}") ->
                ActionRow("Comes to this phone when it's ready", Icons.Outlined.Smartphone, sub = "You don't need to do anything")
        }

        ActionRow(if (sharing) "Preparing…" else "Share", Icons.Outlined.Share, working = sharing,
            sub = "Or save it to this phone's storage") { if (onPhone != null) shareAsk = true else onShare() }

        // the booth list: on it, suggested, or not yet
        ClipBoothRow(r, c)
        DangerLink("Delete clip", onDelete)

        if (extracting && pv != null) ExtractSheet(pv.file, pv.n, c, pv.fileClip.keptMs, status.recActive && status.file == pv.file, pv.controller,
            onGo = { now, send -> pv.request(now); if (send != null) PhoneVideos.fetchWhenReady(pv.file, c.id, send, clipTitle(r, c), pv.fileClip.keptMs) },
            onDismiss = { extracting = false })
        if (downloading && pv != null && job?.done == true)
            DownloadSheet(pv.file, c.id, job, c.shortName(), clipTitle(r, c), pv.fileClip.keptMs) { downloading = false }
        if (shareAsk && onPhone != null) ShareWhat(c.shortName(), onVideo = {
            shareAsk = false
            ShareOut.open(context, File(onPhone.path), "video/mp4", clipTitle(r, c))
        }, onAudio = {
            shareAsk = false
            Busy.launch(scope, "share:$key") { shareClipAudio(context, r, c) }
        }, onDismiss = { shareAsk = false })
    }
}

/** The clip's name, note, times and star, beside its picture: the video's frame when it has one, else its sound. */
@Composable
private fun ClipHead(r: Recording, c: Clip, video: PhoneVideo?, onPlayVideo: (PhoneVideo) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (video != null) {
            val frame = rememberFrame(video.path, video.savedAt)
            Box(Modifier.width(128.dp).height(72.dp).clip(RoundedCornerShape(14.dp)).background(T.raised)
                .clickable(role = Role.Button) { onPlayVideo(video) }.semantics { contentDescription = "Play the video" }, contentAlignment = Alignment.Center) {
                if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xB30A0C10)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                if (video.lengthMs > 0) Text(clipLength(video.lengthMs), style = Type.tiny.copy(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xA6000000)).padding(horizontal = 4.dp))
            }
        } else Box(Modifier.size(88.dp).clip(CookieShape(10, 0.05f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
            CookieWave(Director.liveEnvelope(r.file)?.let { RepairManager.envelopeFor(c, it) } ?: RepairManager.envelopeFor(c, r.envelope),
                c.startMs, c.endMs, c.endMs, Modifier.size(width = 56.dp, height = 36.dp), r = r, c = c)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(c.shortName(), style = Type.display.copy(fontSize = 24.sp, lineHeight = 30.sp), maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() })
            if (c.name.isNotBlank()) Text(c.name, style = Type.meta.copy(color = T.text2), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(clipMeta(r, c) + " · " + recordingDay(c.createdAt) + if (video != null) " · has a video" else "", style = Type.meta)
        }
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (c.favourite) Tints.amber.bg else T.raised)
            .toggleable(value = c.favourite, role = Role.Checkbox) { on -> ClipStore.updateClip(r.file, c.copy(favourite = on)) }
            .semantics { contentDescription = "Star" }, contentAlignment = Alignment.Center) {
            Icon(if (c.favourite) Icons.Outlined.Star else Icons.Outlined.StarBorder, null, tint = if (c.favourite) Tints.amber.ink else T.text2, modifier = Modifier.size(24.dp))
        }
    }
}

/** Where the video stands: on this phone, edited or not; and the amber line when the sound changed since. */
@Composable
private fun VideoStateCard(v: PhoneVideo, ch: VideoEdit.Change?, onOpen: () -> Unit, onFix: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.surfaceHigh), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Smartphone, null, tint = Tints.ok.ink, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text("Extracted video on this phone", style = Type.row)
                Text(listOfNotNull(if (v.quality == "720") "720p" else if (v.quality == "1080") "1080p" else "Original",
                    if (v.additions.isNotEmpty()) "edited in Clip Studio" else null, mbText(v.bytes)).joinToString(" · "),
                    style = Type.meta.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (ch != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)).background(Tints.amber.bg)
            .clickable(role = Role.Button, onClickLabel = "Update the video", onClick = onFix).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.WarningAmber, null, tint = Tints.amber.ink, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text("The video no longer matches the sound", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Tints.amber.ink))
                Text(listOfNotNull(if (ch.shrank > 0) clipLength(ch.shrank) + " was cut from the sound" else null,
                    if (ch.grew > 0) clipLength(ch.grew) + " was added to the sound" else null).joinToString(" · ") + ". Tap to update the video.",
                    style = Type.meta.copy(color = Tints.amber.ink))
            }
            Text("Update ›", style = Type.meta.copy(fontWeight = FontWeight.Bold, color = Color(0xFFFFD98F)))
        }
    }
}

/**
 * Sync its audio to repair: shown when the clip had dropouts, or once a sync or repair for it has
 * started. One press brings the OBS recording's sound to the phone and repairs the clip from it,
 * and the row says how far it has come: waiting, loading, checking, ready, repairing, finished, or
 * what went wrong, with Try again.
 */
@Composable
private fun SyncRepairRow(r: Recording, c: Clip) {
    val syncs by SyncManager.syncs.collectAsState()
    val link by Director.link.collectAsState()
    val wished by RepairWish.wished.collectAsState()
    val key = clipKey(r, c)
    val spans = r.obs.filter { it.fromMs < c.endMs && it.toMs > c.startMs }
    val obsFile = spans.firstOrNull()?.file
    val sync = obsFile?.let { syncs[it] }
    val drops = ClipRepair.dropoutMs(c, r)
    val repaired = c.audioSource == "obs" && c.repairedFile.isNotEmpty()
    val repairing = c.audioSource == "obs" && !repaired
    val connected = link == LinkState.CONNECTED
    val started = key in wished || (sync != null && sync.state != Sync.NONE)
    if (spans.isEmpty() || (drops == 0L && !repaired && !repairing && !started)) return
    val ready = sync?.state == Sync.SYNCED && sync.trackMatchesLive && spans.none { it.alignFailed }
    // asked for, and the sound is here: the repair follows by itself
    LaunchedEffect(ready, key in wished) {
        if (ready && key in wished && !repaired && !repairing) { RepairManager.choose(r.file, c.id, "obs"); RepairWish.done(key) }
    }
    val dropText = if (drops > 0) "${secondsText(drops)} of dropouts" else "The phone's own sound"
    fun want() { if (obsFile != null) { RepairWish.add(key); SyncManager.want(obsFile, true) } }
    when {
        repaired -> ActionRow("Repaired", Icons.Outlined.CheckCircle, tone = Tints.ok, sub = "Its sound now comes from the OBS recording",
            trailing = "Undo") {
            RepairManager.choose(r.file, c.id, "live"); Director.toast("This clip plays the phone's own sound again.")
        }
        repairing -> ActionRow("Repairing the sound…", Icons.Outlined.Restore, tone = Tints.blue, working = true, sub = "From the OBS recording")
        sync == null || sync.state == Sync.NONE -> ActionRow("Sync its audio to repair", Icons.Outlined.Sync, tone = Tints.amber,
            sub = "$dropText. Brings the OBS recording's sound to this phone and repairs the clip" + if (connected) "" else " once you connect") { want() }
        sync.state == Sync.WANTED -> ActionRow("Waiting to sync", Icons.Outlined.HourglassTop, tone = Tints.amber, working = connected,
            sub = if (connected) "Asking the PC for the recording's sound" else "Starts when this phone connects to the PC")
        sync.state == Sync.WAITING_PC -> ActionRow("Waiting for the PC", Icons.Outlined.HourglassTop, tone = Tints.amber, working = true,
            sub = "The PC is making a copy of the recording's sound")
        sync.state == Sync.FETCHING -> {
            val f = if (sync.bytesTotal > 0) sync.bytesDone.toFloat() / sync.bytesTotal else 0f
            ActionRow("Loading the sound · ${(f * 100).toInt()}%", Icons.Outlined.FileDownload, tone = Tints.blue, progress = f,
                sub = if (connected) "Coming from the PC" else "Paused until this phone connects again")
        }
        sync.state == Sync.VERIFYING -> ActionRow("Checking the sound", Icons.Outlined.HourglassTop, tone = Tints.blue, working = true, sub = "Almost there")
        sync.state == Sync.FAILED || sync.state == Sync.GONE -> ActionRow("Couldn't sync the sound", Icons.Outlined.ErrorOutline, tone = Tints.rec,
            sub = if (sync.state == Sync.GONE) "The PC no longer has this recording's sound" else "Something went wrong. Tap to try again", trailing = "Try again") {
            obsFile?.let { RepairWish.add(key); SyncManager.retry(it) }
        }
        !sync.trackMatchesLive -> ActionRow("Can't repair this clip", Icons.Outlined.ErrorOutline, tone = Tint(T.surfaceHigh, T.text2),
            sub = "The synced copy is track ${sync.track}, not the mix you hear")
        spans.any { it.alignFailed } -> ActionRow("Can't repair this clip", Icons.Outlined.ErrorOutline, tone = Tint(T.surfaceHigh, T.text2),
            sub = "The OBS copy couldn't be lined up with this clip")
        else -> ActionRow("Ready to repair", Icons.Outlined.Restore, tone = Tints.ok, sub = "$dropText. The recording's sound is on this phone", trailing = "Repair") {
            RepairManager.choose(r.file, c.id, "obs")
        }
    }
}

/**
 * One action on the clip page: a full-width row with its icon, its whole name, a line under it when
 * it helps, and its state: a spinner while it works, a bar when it knows how far, a word on the right.
 */
@Composable
internal fun ActionRow(label: String, icon: ImageVector, tone: Tint? = null, sub: String? = null, working: Boolean = false, progress: Float? = null,
                       trailing: String? = null, compact: Boolean = false, onClick: (() -> Unit)? = null) {
    val bg = tone?.bg ?: T.secondaryContainer
    val ink = tone?.ink ?: T.onSecondaryContainer
    Column(Modifier.fillMaxWidth().heightIn(min = if (compact) 52.dp else 60.dp).clip(RoundedCornerShape(18.dp)).background(bg)
        .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }
        .semantics { if (progress != null) stateDescription = "${(progress * 100).toInt()}%" }) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 52.dp else 60.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (working) CircularProgressIndicator(Modifier.size(22.dp), color = ink, strokeWidth = 2.5.dp)
            else Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (sub != null) Text(sub, style = Type.meta.copy(color = ink.copy(alpha = 0.8f)), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (trailing != null) Text(trailing, style = Type.meta.copy(fontWeight = FontWeight.Bold, color = ink),
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 6.dp))
        }
        if (progress != null) LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(3.dp),
            color = ink, trackColor = Color.Transparent)
    }
}

/** Share or save a clip that has a video: the video as it is, or the sound only, with its latest edits. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareWhat(name: String, onVideo: () -> Unit, onAudio: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        ShareWhatBody(name, onVideo, onAudio)
    }
}

@Composable
internal fun ShareWhatBody(name: String, onVideo: () -> Unit, onAudio: () -> Unit) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Share or save $name", style = Type.cardTitle.copy(fontSize = 20.sp), modifier = Modifier.semantics { heading() })
        Text("Then pick an app, or Save to phone storage.", style = Type.meta.copy(color = T.text2))
        ActionRow("Video", Icons.Outlined.Movie, sub = "The extracted video as it is on this phone", onClick = onVideo)
        ActionRow("Audio only", Icons.Outlined.Headphones, sub = "The sound with your latest edits", onClick = onAudio)
    }
}

private fun secondsText(ms: Long): String = if (ms < 1000) "$ms ms" else if (ms < 10_000) "%.1f s".format(ms / 1000.0) else "${ms / 1000} s"
