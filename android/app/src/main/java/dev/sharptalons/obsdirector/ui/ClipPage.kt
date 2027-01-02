package dev.sharptalons.obsdirector.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.isOfClip
import dev.sharptalons.obsdirector.core.SyncManager
import dev.sharptalons.obsdirector.core.VideoEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The clip info page, dark like the players: the clip's picture fills the top, with Back, the session, the star, ⋮ and one
 * big Play on it; its name, number and tags; the sound's own small player (with a video); Tighten and Captions, a row each;
 * the video card, the only place that speaks of its video; its files, folded; then plain rows: whose sound it is and the
 * booth list. Rename, Edit audio, Clip Studio and Share float in a bar along the foot. Rename
 * opens over it and comes back here; Edit audio and Clip Studio open over it, so closing them comes back here too
 * ([editBack]: Edit audio's Save or Cancel asks Recordings to bring this page back, for a page that was closed meanwhile).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClipPage(r: Recording, c: Clip, playing: Boolean, onPlay: () -> Unit, onDelete: () -> Unit,
                      onPlayVideo: (PhoneVideo) -> Unit, onBack: () -> Unit, onQueue: () -> Unit, editBack: Boolean = true) {
    val all by ClipStore.recordings.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    val busy by Busy.now.collectAsState()
    val context = LocalContext.current
    val key = clipKey(r, c)
    val sharing = "share:$key" in busy
    val big = bigText()
    BackHandler { onBack() }
    // Rename: the one page for name and tags, over this one; closing it comes back here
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
    var menu by remember { mutableStateOf(false) }
    var tightening by remember(r.file, c.id) { mutableStateOf(false) }
    var deletingVideo by remember { mutableStateOf<String?>(null) }
    val asks by Booth.requests.collectAsState()
    val boothLists by Booth.lists.collectAsState()
    val room by PhoneVideos.noRoom.collectAsState()
    val link by Director.link.collectAsState()

    // the clip's sound changed since its video was made
    // the clip as the recording its video was cut from has it
    val inFile = onPhone?.let { r.partIn(it.obsFile, c) } ?: pv?.fileClip ?: r.homeFile(c)?.let { r.partIn(it, c) }
    val change by produceState<VideoEdit.Change?>(null, onPhone, inFile) {
        value = if (onPhone == null || inFile == null) null
        else withContext(Dispatchers.IO) { runCatching { VideoEdit.change(onPhone, inFile, r, c) }.getOrNull() }
    }
    val soundChanged = change?.takeIf { !it.none && onPhone != null && inFile != null && onPhone.keptAs != VideoEdit.sigOf(inFile) }
    // (an update's wish is found by the video it replaces too: with the PC away nothing says which recording it was asked of)
    val wish = pv?.let { wanted["${it.file}|${c.id}"] } ?: onPhone?.let { v -> wanted.values.firstOrNull { it.replaces == v.key } }
    val card = videoCard(videoFacts(pv != null, pv?.controller ?: canSend, onPhone, arriving, soundChanged, job, pv?.changed == true,
        wish, rememberQueuePlace(job), pv?.fileClip?.startMs ?: inFile?.startMs ?: c.startMs,
        (wish?.obsFile ?: pv?.file)?.let { PhoneVideos.mineCut(it, c.id) } ?: pv?.let { dev.sharptalons.obsdirector.core.VideoQueue.cut(it.fileClip) },
        // the controller's own clip is cut as it is here, the list brought up to it first
        sameFailureAgain(job, pv?.let { boothLists[it.file]?.firstOrNull { b -> b.id == c.id }?.takeIf { _ -> !it.controller }?.asClip() ?: it.fileClip }),
        pv != null && !pv.controller && asks.any { it.file == pv.file && it.clip.id == c.id }, pv?.let { room["${it.file}|${c.id}"] } ?: 0, notRecorded = notRecordedNow(r, c),
        unrecorded = (onPhone?.obsFile ?: pv?.file)?.let { unrecordedNow(it, c.id, job, onPhone) } ?: 0,
        listener = link == LinkState.CONNECTED && !(pv?.controller ?: canSend), away = link != LinkState.CONNECTED)
        .copy(elsewhere = (onPhone?.obsFile ?: pv?.file)?.let { elsewhere(r, c, it) } == true))
    // the OBS file this clip is in: a clip still named after it doesn't say its name again
    val session = r.homeFile(c)?.substringBeforeLast('.')
    val playback by ClipPlayer.playback.collectAsState()
    // paused (by the person, or by another app): the key says Play, and carries on from there
    val paused = playback.playing && playback.key == key && playback.paused
    val audioLabel = if (loading == key) "Loading…" else if (playing && !paused) "Playing…" else "Play audio"
    // no sound at all here (the app's data was cleared): it is got from the PC, not played
    val syncs by SyncManager.syncs.collectAsState()
    val silent by produceState(false, r, c, syncs) { value = withContext(Dispatchers.IO) { noSound(r, c) } }
    val playAudio = { if (paused) { PlayerUi.page.value = true; ClipPlayer.resume() } else onPlay() }
    // no video here and none to be had: said, with its key greyed
    val none = when {
        onPhone != null -> null
        card == null -> if (r.homeFile(c) == null && (r.session || r.obs.isNotEmpty())) NO_RECORDING else if (link == LinkState.CONNECTED) PC_CANT else NOT_CONNECTED
        card.step == VideoStep.FAILED && card.act == null -> card
        else -> null
    }

    Column(Modifier.fillMaxSize().background(T.ground)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // the picture fills the top, with the page's keys on it and one big Play over its lower edge
            ClipTop(r, c, onPhone, silent && onPhone == null, audioLabel, loading == key, onBack, { menu = true }) {
                if (onPhone != null) onPlayVideo(onPhone) else playAudio()
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (silent) SoundFromPc(r, c)
                // its name, then its number with its tags at the right (on the next line when they don't fit); a tag or + Tag opens Rename
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(c.label.ifBlank { c.shortName() }, style = Type.display.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold), maxLines = if (big) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                        Text(listOfNotNull(if (c.number > 0) "Clip ${c.number}" else "Clip", if (c.skips.isNotEmpty()) "${c.cleanSkips().size} cut out" else null,
                            if (c.recovered) "saved after the app closed" else null).joinToString(" · "), style = Type.body.copy(fontSize = 15.sp, color = T.text2, fontFeatureSettings = "tnum"),
                            modifier = Modifier.padding(end = 12.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            c.tags.forEach { t -> TagChip(tagLabel(t), on = true) { note() } }
                            if (c.tags.size < 3) TagChip("+ Tag", on = false) { note() }
                        }
                    }
                    if (c.name.isNotBlank() && c.name != session) Text(c.name, style = Type.meta.copy(color = T.text2))
                }
                // under the video's picture, the sound has a small player of its own
                if (onPhone != null && !silent) SoundPill(r, c, playing && !paused, loading == key) { if (playing && !paused) ClipPlayer.pause() else playAudio() }
                // Tighten and Captions, one full row under the other
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface)) {
                    // (no sound on this phone: nothing to listen to, so no Tighten)
                    if (!silent) TightenCard(r, c) { tightening = true }
                    CaptionsCard(r, c, divider = !silent)
                }
                // the video card: one next step at a time
                if (none is String) {
                    VideoCardView(VideoCard(VideoStep.NONE, VideoTone.PLAIN, if (none == NO_RECORDING) "This clip has no video" else "No video yet", none, short = ""),
                        onButton = {}, onAgain = {}, off = "Extract video")
                } else card?.let { k ->
                    VideoCardView(k, onButton = {
                        when (k.act) {
                            VideoAct.DOWNLOAD, VideoAct.WHEN_READY -> downloading = true
                            VideoAct.UPDATE -> VideoUpdate.tap(r, c)
                            VideoAct.TRY_ROOM -> tryRoom(context, pv?.let { room["${it.file}|${c.id}"] } ?: 0)
                            VideoAct.QUEUE -> onQueue()
                            VideoAct.EXTRACT, VideoAct.ASK, VideoAct.EXTRACT_AGAIN -> pv?.request()
                            null -> {}
                        }
                    }, onAgain = { pv?.request() }, onSecond = { if (k.secondAct == VideoAct.DOWNLOAD) downloading = true else onQueue() },
                        off = if (none != null) "Extract video" else null)
                }
                if (none != null && !silent) Text("You can still play, share and caption its sound.", style = Type.body.copy(color = T.text2), modifier = Modifier.padding(horizontal = 12.dp))
                ClipFiles(r, c, onPhone, job)
                Column {
                    if (!silent) rememberSwapLine(r, c)?.let { line -> SwapRow(onClipPage(line), ::clipPageKey) { swapDo(r, it, c) } }
                    ClipBoothRow(r, c)
                }
            }
        }
        // pinned along the foot: it never scrolls away, and the last row scrolls clear of it
        // a project with changes not yet saved or exported carries on where it was left
        val unsaved by StudioProjects.dirtyKeys.collectAsState()
        ClipToolBar(sharing, onNote = { note() }, onAudio = { ClipEditing.open(r, c, back = editBack) }, onStudio = { ClipStudioing.open(r, c) },
            onShare = { ShareAsk.open(r, c, video = onPhone?.path) }, modifier = Modifier.testTag("clipToolBar"),
            unfinished = unsaved.any { isOfClip(it, r.file, c.id) })
    }

    if (downloading && pv != null && job != null)
        DownloadSheet(pv.file, c.id, job, c.shortName(), clipTitle(r, c), pv.fileClip.keptMs) { downloading = false }
    if (tightening) TightenSheet(r, c) { tightening = false }
    if (menu) ClipMenu(ClipMenuAsk(r, c, onPhone, card,
        playSound = playAudio.takeIf { !silent }, playVideo = onPhone?.let { v -> { onPlayVideo(v) } },
        act = { a ->
            when (a) {
                VideoAct.DOWNLOAD, VideoAct.WHEN_READY -> downloading = true
                VideoAct.UPDATE -> VideoUpdate.tap(r, c)
                VideoAct.TRY_ROOM -> tryRoom(context, pv?.let { room["${it.file}|${c.id}"] } ?: 0)
                VideoAct.QUEUE -> onQueue()
                VideoAct.EXTRACT, VideoAct.ASK, VideoAct.EXTRACT_AGAIN -> pv?.request()
            }
        },
        again = pv?.let { v -> { v.request() } }, anyTime = pv?.controller == true,
        share = { ShareAsk.open(r, c, video = onPhone?.path) }, info = null,
        deleteVideo = onPhone?.let { v -> { deletingVideo = v.key } }, delete = onDelete,
        editBack = editBack)) { menu = false }
    deletingVideo?.let { k -> DeleteVideoAsk(k) { deletingVideo = null } }
}

private const val NO_RECORDING = "OBS wasn't recording during this clip."
private const val PC_CANT = "The PC you're connected to can't extract it."
private const val NOT_CONNECTED = "Connect to the PC that recorded it to extract the video."

/**
 * The top of the page: the clip's picture (its video's frame, or its real sound on deep blue), Back, the session, the star
 * and ⋮ on it, its length and when along the foot, and the big Play over its lower edge. A tap on the picture plays it too.
 * With large text the words and Play go under the picture.
 */
@Composable
private fun ClipTop(r: Recording, c: Clip, video: PhoneVideo?, silent: Boolean, audioLabel: String, loading: Boolean, onBack: () -> Unit,
                    onMenu: () -> Unit, onPlay: () -> Unit) {
    val big = bigText()
    val length = clipLength(if (video != null && video.lengthMs > 0) video.lengthMs else c.keptMs)
    val at = (if (r.homeFile(c) != null || !r.session) "at " else "made at ") + clipClock(r, c)
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().aspectRatio(390f / 216f).background(if (video != null) Color.Black else SoundGround)
            // with no sound here there is nothing to play
            .then(if (silent) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = if (video != null) "Play video" else "Play audio", onClick = onPlay))
            .semantics { contentDescription = if (video != null) "The video. Play it." else if (silent) "No sound on this phone" else "The clip's sound. Play it." },
            contentAlignment = Alignment.Center) {
            if (video != null) rememberFrame(video.path, video.savedAt)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            else SoundBars(rememberClipPeaks(r, c), Modifier.fillMaxWidth().fillMaxHeight(0.4f).padding(horizontal = 24.dp))
            // dark at the top for the keys, and fading into the page at the foot
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to T.ground.copy(alpha = 0.75f), 0.35f to Color.Transparent,
                0.6f to Color.Transparent, 1f to T.ground)))
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TopKey(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
                // the session named by its day and time; the OBS file's name stays where a file is meant
                Text(sessionDateWords(sessionStart(r, c)), style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Color.White),
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
                Box(Modifier.clip(CircleShape).background(T.overPicture)) { StarToggle(c.favourite) { on -> ClipStore.updateClip(r.file, c.copy(favourite = on)) } }
                TopKey(Icons.Outlined.MoreVert, "More for this clip", onMenu)
            }
        }
        val words: @Composable () -> Unit = {
            Text("$length · $at", style = Type.body.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
        }
        val play: @Composable (Modifier) -> Unit = { m ->
            if (!silent) PlayPill(if (video != null) "Play video" else audioLabel, Icons.Outlined.PlayArrow, m, working = video == null && loading, onClick = onPlay)
        }
        if (big) Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { words(); play(Modifier.fillMaxWidth()) }
        else Row(Modifier.fillMaxWidth().overlapUp(32.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f)) { words() }
            play(Modifier.widthIn(min = 148.dp))
        }
    }
}

/** Drawn [by] higher, over what is above, taking that much less room. */
private fun Modifier.overlapUp(by: Dp) = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val up = by.roundToPx()
    layout(p.width, (p.height - up).coerceAtLeast(0)) { p.place(0, -up) }
}

/** A round 48 key on the picture. */
@Composable
private fun TopKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(T.overPicture).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) { Icon(icon, null, tint = Color.White) }
}

/** The sound's small player: its key, its real waveform and its length. */
@Composable
private fun SoundPill(r: Recording, c: Clip, playing: Boolean, loading: Boolean, onTap: () -> Unit) {
    val label = if (loading) "Loading the sound" else if (playing) "Pause audio" else "Play audio"
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(32.dp)).background(T.surface).clickable(role = Role.Button, onClick = onTap)
        .semantics(mergeDescendants = true) { contentDescription = label }.padding(start = 10.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(T.secondaryContainer), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = T.onSecondaryContainer, strokeWidth = 2.5.dp)
            else Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.Headphones, null, tint = T.onSecondaryContainer)
        }
        SoundBars(rememberClipPeaks(r, c), Modifier.weight(1f).height(36.dp))
        Text(clipLength(c.keptMs), style = Type.body.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
    }
}

/** A tag under the clip's name, or "+ Tag" (outlined); both open Rename. */
@Composable
private fun TagChip(label: String, on: Boolean, onClick: () -> Unit) {
    // 44 dp to touch; the chip drawn in it with its words in the middle
    Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Rename", onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(12.dp))
            .then(if (on) Modifier.background(T.tertiaryContainer) else Modifier.border(1.dp, T.outline, RoundedCornerShape(12.dp)))
            .padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
            Text(label, style = Type.body.copy(fontWeight = FontWeight.Medium, color = if (on) T.onTertiaryContainer else T.text))
        }
    }
}

/** The page's one big Play. */
@Composable
private fun PlayPill(label: String, icon: ImageVector, modifier: Modifier = Modifier, working: Boolean = false, onClick: () -> Unit) {
    Row(modifier.heightIn(min = 56.dp).shadow(8.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp)).background(T.primary)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (working) CircularProgressIndicator(Modifier.size(20.dp), color = T.onPrimary, strokeWidth = 2.5.dp)
        else Icon(icon, null, tint = T.onPrimary, modifier = Modifier.size(22.dp))
        Text(label, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary), modifier = Modifier.padding(start = 8.dp))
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
