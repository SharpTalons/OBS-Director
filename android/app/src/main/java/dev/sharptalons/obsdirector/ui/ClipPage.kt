package dev.sharptalons.obsdirector.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Restore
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.Busy
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipRepair
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.isOfClip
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
 * The clip info page (0.30, picture 7), dark like the players: Back with the session and day, and the star; the clip's
 * picture (its video's frame, or its real sound on deep blue) that plays it when tapped; Play video and Play audio; its name,
 * times and tags; the video card, the only place that speaks of its video; then plain rows: the sound's repair, the booth
 * list, Delete clip. Edit note, Edit audio, Send to Clip Studio and Share sit in the bar pinned along the foot. Edit note
 * opens the one note sheet over it and comes back here; Edit audio and Clip Studio open over it, so closing them comes back here too
 * ([editBack]: Edit audio's Save or Cancel asks Recordings to bring this page back, for a page that was closed meanwhile).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClipPage(r: Recording, c: Clip, playing: Boolean, onPlay: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit,
                      onPlayVideo: (PhoneVideo) -> Unit, onBack: () -> Unit, onQueue: () -> Unit, editBack: Boolean = true) {
    val all by ClipStore.recordings.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    val busy by Busy.now.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = clipKey(r, c)
    val sharing = "share:$key" in busy
    val big = bigText()
    BackHandler { onBack() }
    // Edit note: the one note sheet, over this page; closing it comes back here
    val note = { NoteAsk.open(r.file, c.id) }

    val pv = rememberClipVideo(r, c)
    val phone by PhoneVideos.videos.collectAsState()
    val coming by PhoneVideos.coming.collectAsState()
    val wanted by PhoneVideos.wanted.collectAsState()
    val status by Director.status.collectAsState()
    val canSend by Director.canSendClipList.collectAsState()
    // the video on this phone: from the booth's record of it, or any the phone has for this clip
    val onPhone = pv?.let { phone["${it.file}|${c.id}"] } ?: videoFile(r, c, phone.keys)?.let { f -> phone["$f|${c.id}"] }
    val arriving = pv?.let { coming["${it.file}|${c.id}"] }
    val job = pv?.job
    var downloading by remember { mutableStateOf(false) }
    var shareAsk by remember { mutableStateOf(false) }
    val asks by Booth.requests.collectAsState()
    val boothLists by Booth.lists.collectAsState()
    val room by PhoneVideos.noRoom.collectAsState()

    // the clip's sound changed since its video was made
    // the clip as the recording its video was cut from has it
    val inFile = onPhone?.let { r.partIn(it.obsFile, c) } ?: pv?.fileClip ?: r.homeFile(c)?.let { r.partIn(it, c) }
    val change by produceState<VideoEdit.Change?>(null, onPhone, inFile) {
        value = if (onPhone == null || inFile == null) null
        else withContext(Dispatchers.IO) { runCatching { VideoEdit.change(onPhone, inFile, r, c) }.getOrNull() }
    }
    val soundChanged = change?.takeIf { !it.none && onPhone != null && inFile != null && onPhone.keptAs != VideoEdit.sigOf(inFile) }
    val card = videoCard(videoFacts(pv != null, pv?.controller ?: canSend, onPhone, arriving, soundChanged, job, pv?.changed == true,
        pv?.let { wanted["${it.file}|${c.id}"] }, rememberQueuePlace(job), pv?.fileClip?.startMs ?: inFile?.startMs ?: c.startMs,
        pv?.let { dev.sharptalons.obsdirector.core.VideoQueue.cut(it.fileClip) },
        sameFailureAgain(job, pv?.let { boothLists[it.file]?.firstOrNull { b -> b.id == c.id }?.asClip() ?: it.fileClip }),
        pv != null && !pv.controller && asks.any { it.file == pv.file && it.clip.id == c.id }, pv?.let { room["${it.file}|${c.id}"] } ?: 0, notRecorded = notRecordedNow(r, c),
        unrecorded = (onPhone?.obsFile ?: pv?.file)?.let { unrecordedNow(it, c.id, job, onPhone) } ?: 0)
        .copy(elsewhere = (onPhone?.obsFile ?: pv?.file)?.let { elsewhere(r, c, it) } == true))
    // the OBS file this clip is in: a clip still named after it doesn't say its name again
    val session = r.homeFile(c)?.substringBeforeLast('.')

    Column(Modifier.fillMaxSize().background(T.ground)) {
        // the session named by its day and time; the OBS file's name stays where a file is meant (the ⋮ sheet, the PC)
        PageHead(sessionDateWords(sessionStart(r, c)), null, onBack) {
            StarToggle(c.favourite) { on -> ClipStore.updateClip(r.file, c.copy(favourite = on)) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // paused (by the person, or by another app): the key says Play, and carries on from there
            val playback by ClipPlayer.playback.collectAsState()
            val paused = playback.playing && playback.key == key && playback.paused
            val audioLabel = if (loading == key) "Loading…" else if (playing && !paused) "Playing…" else "Play audio"
            // no sound at all here (the app's data was cleared): it is got from the PC, not played
            val syncs by SyncManager.syncs.collectAsState()
            val silent by produceState(false, r, c, syncs) { value = withContext(Dispatchers.IO) { noSound(r, c) } }
            val playAudio = { if (paused) { PlayerUi.page.value = true; ClipPlayer.resume() } else onPlay() }
            // the picture: tapping it plays the video when there is one, else the sound
            ClipPicture(r, c, onPhone, silent && onPhone == null) { if (onPhone != null) onPlayVideo(onPhone) else playAudio() }
            // the players: Play video bright and Play audio tonal, or Play audio alone and bright
            val players: @Composable (Modifier) -> Unit = { m ->
                if (onPhone != null) {
                    PlayPill("Play video", Icons.Outlined.PlayArrow, main = true, modifier = m) { onPlayVideo(onPhone) }
                    if (!silent) PlayPill(audioLabel, Icons.Outlined.Headphones, working = loading == key, modifier = m, onClick = playAudio)
                } else if (!silent) PlayPill(audioLabel, Icons.Outlined.PlayArrow, main = true, working = loading == key, modifier = m, onClick = playAudio)
            }
            if (silent) SoundFromPc(r, c)
            if (silent && onPhone == null) Unit
            else if (big) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { players(Modifier.fillMaxWidth()) }
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { players(Modifier.weight(1f)) }
            // its name, times and tags; a tag or + Tag opens Edit note
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(c.shortName(), style = Type.display.copy(fontSize = 26.sp, lineHeight = 32.sp), maxLines = if (big) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Text(listOfNotNull(clipLength(c.keptMs), if (r.homeFile(c) != null || !r.session) "at " + clipClock(r, c) else "made at " + clipClock(r, c), if (c.skips.isNotEmpty()) "${c.cleanSkips().size} cut out" else null,
                    if (c.recovered) "saved after the app closed" else null).joinToString(" · "), style = Type.body.copy(fontSize = 15.sp, color = T.text2, fontFeatureSettings = "tnum"))
                if (c.name.isNotBlank() && c.name != session) Text(c.name, style = Type.meta.copy(color = T.text2))
                FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    c.tags.forEach { t -> TagChip(tagLabel(t), on = true) { note() } }
                    if (c.tags.size < 3) TagChip("+ Tag", on = false) { note() }
                }
                ClipFileLines(r, c, onPhone, job)
            }
            // the video card: one next step at a time
            card?.let { k ->
                VideoCardView(k, onButton = {
                    when (k.act) {
                        VideoAct.DOWNLOAD, VideoAct.WHEN_READY -> downloading = true
                        VideoAct.UPDATE -> ClipStudioing.fix(r, c)
                        VideoAct.TRY_ROOM -> tryRoom(context, pv?.let { room["${it.file}|${c.id}"] } ?: 0)
                        VideoAct.QUEUE -> onQueue()
                        VideoAct.EXTRACT, VideoAct.ASK, VideoAct.EXTRACT_AGAIN -> pv?.request()
                        null -> {}
                    }
                }, onAgain = { pv?.request() }, onSecond = { if (k.secondAct == VideoAct.DOWNLOAD) downloading = true else onQueue() })
            }
            // plain rows: the sound's repair, the booth list, Delete clip
            Column {
                if (!silent) SyncRepairRow(r, c)
                ClipBoothRow(r, c)
                ActionRow("Delete clip", Icons.Outlined.DeleteOutline, danger = true, chevron = false, line = false, onClick = onDelete)
            }
        }
        // pinned along the foot: it never scrolls away, and the last row scrolls clear of it
        // a project with changes not yet saved or exported carries on where it was left
        val unsaved by StudioProjects.dirtyKeys.collectAsState()
        ClipToolBar(sharing, onNote = { note() }, onAudio = { ClipEditing.open(r, c, back = editBack) }, onStudio = { ClipStudioing.open(r, c) },
            onShare = { if (onPhone != null) shareAsk = true else onShare() }, modifier = Modifier.testTag("clipToolBar"),
            unfinished = unsaved.any { isOfClip(it, r.file, c.id) })
    }

    if (downloading && pv != null && job != null)
        DownloadSheet(pv.file, c.id, job, c.shortName(), clipTitle(r, c), pv.fileClip.keptMs) { downloading = false }
    if (shareAsk && onPhone != null) ShareWhat(c.shortName(), onVideo = {
        shareAsk = false
        ShareOut.open(context, File(onPhone.path), "video/mp4", clipTitle(r, c))
    }, onAudio = {
        shareAsk = false
        Busy.launch(scope, "share:$key") { shareClipAudio(context, r, c) }
    }, onDismiss = { shareAsk = false })
}

/** The clip's picture, 16:9 with 24 dp corners: its video's frame, or its real sound on deep blue; a play button and its length. */
@Composable
private fun ClipPicture(r: Recording, c: Clip, video: PhoneVideo?, silent: Boolean, onTap: () -> Unit) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(24.dp)).background(if (video != null) Color.Black else SoundGround)
        // with no sound here there is nothing to play: no Play on it
        .then(if (silent) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = if (video != null) "Play video" else "Play audio", onClick = onTap))
        .semantics { contentDescription = if (video != null) "The video. Play it." else if (silent) "No sound on this phone" else "The clip's sound. Play it." }, contentAlignment = Alignment.Center) {
        if (video != null) {
            val frame = rememberFrame(video.path, video.savedAt)
            if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else SoundBars(rememberClipPeaks(r, c), Modifier.fillMaxWidth().fillMaxHeight(0.5f).padding(horizontal = 28.dp))
        if (!silent) Box(Modifier.size(64.dp).clip(CircleShape).background(T.playOverPicture), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(36.dp))
        }
        Text(clipLength(if (video != null && video.lengthMs > 0) video.lengthMs else c.keptMs),
            style = Type.body.copy(color = Color.White, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp).clip(RoundedCornerShape(10.dp)).background(T.lengthOverPicture).padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

/** A tag under the clip's name, or "+ Tag" (outlined); both open Edit note. */
@Composable
private fun TagChip(label: String, on: Boolean, onClick: () -> Unit) {
    // 44 dp to touch; the chip drawn in it with its words in the middle
    Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Edit note", onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(12.dp))
            .then(if (on) Modifier.background(T.tertiaryContainer) else Modifier.border(1.dp, T.outline, RoundedCornerShape(12.dp)))
            .padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(label, style = Type.body.copy(fontWeight = FontWeight.Medium, color = if (on) T.onTertiaryContainer else T.text))
        }
    }
}

/** A player button on the clip's page: the main one filled, the other tonal. */
@Composable
private fun PlayPill(label: String, icon: ImageVector, modifier: Modifier = Modifier, main: Boolean = false, working: Boolean = false, onClick: () -> Unit) {
    val bg = if (main) T.primary else T.secondaryContainer
    val ink = if (main) T.onPrimary else T.onSecondaryContainer
    Row(modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(bg).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (working) CircularProgressIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 2.5.dp)
        else Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp))
        Text(label, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ink), modifier = Modifier.padding(start = 8.dp))
    }
}

/**
 * Rows that belong together, as one rounded block with a thin gap between them. Draws nothing when
 * none of its rows shows.
 */
@Composable
internal fun RowGroup(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) { content() }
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
        repaired -> ActionRow("Full quality sound", Icons.Outlined.GraphicEq, tone = Tints.ok, sub = "Repaired from the OBS recording's sound",
            trailing = "Undo", buttonName = "Undo the repair") {
            RepairManager.choose(r.file, c.id, "live"); Director.toast("This clip plays the phone's own sound again.")
        }
        repairing -> ActionRow("Repairing the sound…", Icons.Outlined.Restore, tone = Tints.blue, working = true, sub = "From the OBS recording")
        sync == null || sync.state == Sync.NONE -> ActionRow("Live sound", Icons.Outlined.GraphicEq, tone = Tints.amber,
            sub = "$dropText. Sync its audio to repair any gaps" + (if (connected) "" else " once you connect"), trailing = "Sync",
            buttonName = "Sync its audio to repair") { want() }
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
            sub = if (sync.state == Sync.GONE) "The PC no longer has this recording's sound" else "Something went wrong", trailing = "Try again") {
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
 * One plain row of the clip page, over a hairline: its icon, its whole name and a line under it when it helps, and on the
 * right a real button ([trailing], doing [onClick]; [buttonName] its whole name for TalkBack), a word about its state (a
 * [trailing] without [onClick]), a spinner while it works, a bar when it knows how far, or an arrow when the row opens
 * something. With large text the button goes under the words.
 */
@Composable
internal fun ActionRow(label: String, icon: ImageVector, tone: Tint? = null, sub: String? = null, working: Boolean = false, progress: Float? = null,
                       trailing: String? = null, compact: Boolean = false, danger: Boolean = false, chevron: Boolean = true, line: Boolean = true,
                       buttonName: String? = null, onClick: (() -> Unit)? = null) {
    val ink = if (danger) T.negative else tone?.ink ?: T.text2
    val button = trailing != null && onClick != null
    val big = bigText()
    val hairline = T.border
    Column(Modifier.fillMaxWidth()
        .then(if (onClick != null && !button) Modifier.clickable(role = Role.Button) { onClick() } else Modifier)
        .semantics { if (progress != null) stateDescription = "${(progress * 100).toInt()}%" }
        .drawBehind { if (line) drawLine(hairline, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), strokeWidth = 1.dp.toPx()) }) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 56.dp else 68.dp).padding(start = 4.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (working) RowSpinner(ink) else Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                Text(label, style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = if (danger) T.negative else T.text),
                    maxLines = if (big) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                if (sub != null) Text(sub, style = Type.body.copy(color = T.text2), maxLines = if (big) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            }
            if (button && !big) PagePill(trailing!!, buttonName ?: trailing, onClick = onClick!!)
            else if (trailing != null && !button) Text(trailing, style = Type.meta.copy(fontWeight = FontWeight.Bold, color = (tone ?: Tint(T.secondaryContainer, T.onSecondaryContainer)).ink),
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background((tone ?: Tint(T.secondaryContainer, T.onSecondaryContainer)).bg).padding(horizontal = 12.dp, vertical = 6.dp))
            else if (onClick != null && chevron) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.muted, modifier = Modifier.size(22.dp))
        }
        if (button && big) Box(Modifier.align(Alignment.End).padding(bottom = 10.dp)) { PagePill(trailing!!, buttonName ?: trailing, onClick = onClick!!) }
        if (progress != null) LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(3.dp),
            color = ink, trackColor = Color.Transparent)
    }
}

/** Share or save a clip that has a video: the video as it is, or the sound only, with its latest edits. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareWhat(name: String, onVideo: () -> Unit, onAudio: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        ShareWhatBody(name, onVideo, onAudio)
    }
}

@Composable
internal fun ShareWhatBody(name: String, onVideo: () -> Unit, onAudio: () -> Unit) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Share or save $name", style = Type.cardTitle.copy(fontSize = 20.sp), modifier = Modifier.semantics { heading() })
        Text("Then pick an app, or Save to phone storage.", style = Type.meta.copy(color = T.text2))
        RowGroup {
            ActionRow("Video", Icons.Outlined.Movie, tone = Level.video, sub = "The extracted video as it is on this phone", onClick = onVideo)
            ActionRow("Audio only", Icons.Outlined.Headphones, tone = Level.clipSoft, sub = "The sound with your latest edits", onClick = onAudio)
        }
    }
}

private fun secondsText(ms: Long): String = if (ms < 1000) "$ms ms" else if (ms < 10_000) "%.1f s".format(ms / 1000.0) else "${ms / 1000} s"
