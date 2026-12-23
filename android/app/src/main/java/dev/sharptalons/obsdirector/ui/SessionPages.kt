package dev.sharptalons.obsdirector.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.PeaksCache
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Busy
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.VideoEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * A session's own page (0.30, picture 8), opened by tapping a session row on Recordings: the session's real sound on a deep
 * blue card with every clip lit and numbered, the clip list's one card, then the clips as numbered rows, each with one status
 * line, at most one button, and ⋮ for everything else. A tap on a row opens its Clip info in place; Back comes back to the
 * same place in the list.
 */

/** One clip on the page: its session entry, the clip as the phone keeps it, and its part in the OBS recording (file times). */
private data class PageClip(val r: Recording, val c: Clip, val inFile: Clip, val n: Int, val by: String, val sig: String?)

/**
 * Where the session's sound is when it isn't on this phone (worked out on Recordings, as its row says it): [line], and the
 * button that saves it ([button], or none while it saves, with [progress]). [here]: the sound is on this phone and plays.
 */
internal data class SessionSound(val here: Boolean, val line: String = "", val button: String? = null, val enabled: Boolean = true,
                                 val progress: Float? = null, val onButton: () -> Unit = {})

/** "Sunday 20 December · 10:00". */
private fun sessionDate(at: Long): String = SimpleDateFormat("EEEE d MMMM · HH:mm", Locale.getDefault()).format(Date(at))

/** Plays OBS recording [file]'s sound on this phone from [atMs] (the live mix is lowered while it plays), or moves to [atMs] if it is playing. */
internal fun playAacAt(file: String, atMs: Long) {
    val s = ClipPlayer.playback.value
    if (s.playing && s.key == "aac:$file") { ClipPlayer.seek(atMs); if (s.paused) ClipPlayer.resume(); return }
    val f = Director.aacFile(file)
    if (!f.exists()) { Director.toast("The AAC file isn't on this phone."); return }
    val ms = runCatching {
        android.media.MediaMetadataRetriever().run { try { setDataSource(f.path); extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() } finally { release() } }
    }.getOrNull() ?: Long.MAX_VALUE / 4
    if (!ClipPlayer.play("aac:$file", listOf(f to 0L), 0, ms, atMs.coerceIn(0, ms))) Director.toast("Couldn't play the AAC file.")
}

/** Plays a session's own saved sound (a session with no OBS recording) from [atMs], or moves to [atMs] if it is playing. */
private fun playSessionAt(r: Recording, lengthMs: Long, atMs: Long) {
    val key = "session:${r.file}"
    val s = ClipPlayer.playback.value
    if (s.playing && s.key == key) { ClipPlayer.seek(atMs); if (s.paused) ClipPlayer.resume(); return }
    playClip(r, Clip("session", 0, lengthMs), key, 0, lengthMs, atMs.coerceIn(0, lengthMs))
}

/** The session's sound across OBS recording [o]: the loudness the phone kept, else the peaks of its sound on this phone; null when neither. */
@Composable
private fun rememberSessionPeaks(o: ObsRecording, all: List<Recording>, here: Boolean): FloatArray? {
    val context = LocalContext.current
    val tick = if (o.live) rememberTicker(5000) / 5000 else 0L
    return produceState<FloatArray?>(null, o.file, o.durationMs, all, here, tick) {
        value = withContext(Dispatchers.Default) {
            val sessions = all.mapNotNull { rec ->
                val spans = rec.obsSpans().filter { it.file == o.file }.map { Triple(it.fromMs, it.toMs, it.fileStartMs) }
                if (spans.isEmpty()) null else (Director.liveEnvelope(rec.file) ?: rec.envelope) to spans
            }
            fileEnvelope(o.durationMs, sessions)
                ?: if (here) runCatching { PeaksCache.peaks(context, Director.aacFile(o.file), o.durationMs) }.getOrNull()?.takeIf { p -> p.any { it > 0f } } else null
        }
    }.value
}

/** A session with OBS behind it: [o], its clips from every entry on this phone. */
@Composable
internal fun SessionPage(o: ObsRecording, all: List<Recording>, sound: SessionSound, onDetails: () -> Unit, onClose: () -> Unit,
                         onDeleteClip: (Recording, Clip) -> Unit = { _, _ -> }, inline: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(o.file) { Booth.load(o.file) }
    val lists by Booth.lists.collectAsState()
    val jobs by Booth.jobs.collectAsState()
    val phone by PhoneVideos.videos.collectAsState()
    val coming by PhoneVideos.coming.collectAsState()
    val wanted by PhoneVideos.wanted.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val status by Director.status.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val playback by ClipPlayer.playback.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    val playingKey = if (playback.playing) playback.key else null

    val booth = lists[o.file].orEmpty()
    val clips = remember(all, booth, settings.deviceName) {
        all.flatMap { r -> r.forObsFile(o.file).clips.mapNotNull { fc -> r.clips.firstOrNull { it.id == fc.id }?.let { r to it to fc } } }
            .sortedBy { it.second.startMs }
            .mapIndexed { i, (rc, fc) ->
                val on = booth.firstOrNull { it.id == fc.id }
                PageClip(rc.first, rc.second, fc, on?.n ?: (i + 1), on?.by?.ifBlank { null } ?: settings.deviceName.ifBlank { "This phone" }, on?.sig)
            }
    }
    val videos = remember(jobs, o.file) { Booth.latestVideos(o.file, jobs) }
    val aacKey = "aac:${o.file}"

    val listState = rememberLazyListState()
    var info by rememberSaveable { mutableStateOf<String?>(null) } // the clip whose Clip info is open
    var flash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(flash) { if (flash != null) { delay(1600); flash = null } }
    var said by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var shareFor by remember { mutableStateOf<String?>(null) }
    var extractFor by remember { mutableStateOf<PageClip?>(null) }
    var phoneFor by remember { mutableStateOf<PageClip?>(null) }
    var watch by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // key, audio only
    var deleteVideo by remember { mutableStateOf<String?>(null) }

    fun videoKey(p: PageClip) = "${o.file}|${p.c.id}"
    fun playSound(p: PageClip) { val k = clipKey(p.r, p.c); if (playingKey == k) ClipPlayer.stop() else playClip(p.r, p.c, k) }
    fun share(p: PageClip) {
        if (phone[videoKey(p)] != null) shareFor = p.c.id
        else Busy.launch(scope, "share:" + clipKey(p.r, p.c)) { shareClipAudio(context, p.r, p.c) }
    }
    // what a video button does, the same from the row, the ⋮ sheet and Clip info's card
    fun act(p: PageClip, a: VideoAct?) = when (a) {
        VideoAct.DOWNLOAD -> phoneFor = p
        VideoAct.UPDATE -> ClipStudioing.fix(p.r, p.c)
        null -> {}
        else -> extractFor = p
    }

    val frame: @Composable (@Composable () -> Unit) -> Unit = { content ->
        if (inline) content() else Dialog(onDismissRequest = { if (info != null) info = null else onClose() },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { content() }
    }
    frame {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
            val open = info?.let { id -> clips.firstOrNull { it.c.id == id } }
            if (info != null && open == null) LaunchedEffect(info) { info = null }
            if (open != null) {
                ClipPage(open.r, open.c, playing = playingKey == clipKey(open.r, open.c), onPlay = { playSound(open) },
                    onShare = { Busy.launch(scope, "share:" + clipKey(open.r, open.c)) { shareClipAudio(context, open.r, open.c) } },
                    onDelete = { onDeleteClip(open.r, open.c) }, onPlayVideo = { watch = videoKey(open) to false }, onBack = { info = null }, editBack = false)
            } else Column(Modifier.fillMaxSize()) {
                PageHead(o.baseName, sessionDate(o.startedAt), onClose) {
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDetails).semantics { contentDescription = "More about this recording" },
                        contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MoreVert, null, tint = T.text) }
                }
                val onPhone = clips.count { phone[videoKey(it)] != null }
                LazyColumn(Modifier.fillMaxSize().testTag("sessionList"), state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp)) {
                    item("session") {
                        SessionCard(lengthMs = o.durationMs, live = o.live, peaks = rememberSessionPeaks(o, all, sound.here),
                            spans = clips.map { it.inFile.startMs to it.inFile.endMs }, numbers = clips.map { it.n },
                            headMs = playback.posMs.takeIf { playback.playing && playback.key == aacKey }, playing = playingKey == aacKey, sound = sound,
                            facts = listOfNotNull(clipsWords(clips.size), if (onPhone > 0) (if (onPhone == 1) "1 video on this phone" else "$onPhone videos on this phone") else null)
                                .joinToString(" · "), said = said,
                            onSeek = { ms -> if (sound.here) { said = null; playAacAt(o.file, ms) } else said = noSoundWords(sound) },
                            onNumber = { i -> scope.launch { listState.animateScrollToItem(CLIPS_FIRST + i) }; flash = clips.getOrNull(i)?.c?.id },
                            onPlay = { if (playingKey == aacKey) ClipPlayer.stop() else playAacAt(o.file, 0) })
                    }
                    item("list") { ClipListCard(o.file, clips.map { it.c.id }) }
                    item("clips-label") {
                        Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 4.dp, top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Clips", style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f).semantics { heading() })
                            Text("${clips.size}", style = Type.body.copy(fontSize = 16.sp, color = T.text2, fontFeatureSettings = "tnum"))
                        }
                    }
                    if (clips.isEmpty()) item("none") {
                        Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("No clips yet", style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium))
                            Text("Tap Start clip on Monitor while it records, or make one in the editor.", style = Type.body.copy(fontSize = 15.sp, color = T.text2),
                                textAlign = TextAlign.Center)
                        }
                    }
                    clips.forEachIndexed { i, p ->
                        item("clip-${p.c.id}") {
                            val key = videoKey(p)
                            val video = phone[key]
                            val job = videos[p.c.id]
                            val change by produceState<VideoEdit.Change?>(null, video, p.inFile) {
                                value = if (video == null) null else withContext(Dispatchers.IO) { runCatching { VideoEdit.change(video, p.inFile, p.r, p.c) }.getOrNull() }
                            }
                            val ch = change?.takeIf { !it.none && video != null && video.keptAs != VideoEdit.sigOf(p.inFile) }
                            val outdated = job?.done == true && p.sig != null && job.sig.isNotEmpty() && job.sig != p.sig
                            val card = videoCard(videoFacts(true, controller, video, coming[key], ch, job, outdated, wanted.containsKey(key)))
                            val k = clipKey(p.r, p.c)
                            ClipLine(p, card, video, playing = playingKey == k, loading = loading == k, flashing = flash == p.c.id, last = i == clips.lastIndex,
                                onThumb = { if (video != null) watch = key to false else playSound(p) },
                                onOpen = { info = p.c.id }, onButton = { act(p, card?.act) }, onMore = { menuFor = p.c.id })
                        }
                    }
                    if (!controller && clips.isNotEmpty()) item("only-controller") {
                        Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                            Icon(Icons.Outlined.Lock, null, tint = T.text2, modifier = Modifier.size(16.dp))
                            Text("Only the controller can get video from the PC", style = Type.body.copy(fontSize = 14.sp, color = T.text2))
                        }
                    }
                }
            }
            // a clip's ⋮: everything the four buttons each clip had before could do, and more
            menuFor?.let { id ->
                val p = clips.firstOrNull { it.c.id == id }
                if (p == null) LaunchedEffect(id) { menuFor = null }
                else {
                    val key = videoKey(p)
                    val video = phone[key]
                    val job = videos[p.c.id]
                    val outdated = job?.done == true && p.sig != null && job.sig.isNotEmpty() && job.sig != p.sig
                    val change by produceState<VideoEdit.Change?>(null, video, p.inFile) {
                        value = if (video == null) null else withContext(Dispatchers.IO) { runCatching { VideoEdit.change(video, p.inFile, p.r, p.c) }.getOrNull() }
                    }
                    val ch = change?.takeIf { !it.none && video != null && video.keptAs != VideoEdit.sigOf(p.inFile) }
                    val card = videoCard(videoFacts(true, controller, video, coming[key], ch, job, outdated, wanted.containsKey(key)))
                    ClipMenu(clipTitle(p.r, p.c), clipLength(p.c.keptMs) + " · " + BoothClock.hms(p.inFile.startMs), onDismiss = { menuFor = null }) { done ->
                        MenuRow(if (video != null) Icons.Outlined.Headphones else Icons.Outlined.PlayArrow, "Play audio") { done(); playSound(p) }
                        if (video != null) MenuRow(Icons.Outlined.PlayArrow, "Play video") { done(); watch = key to false }
                        MenuRow(Icons.Outlined.ContentCut, "Edit audio") { done(); ClipEditing.open(p.r, p.c) }
                        MenuRow(Icons.Outlined.Movie, "Clip to Clip Studio") { done(); ClipStudioing.open(p.r, p.c) }
                        if (card?.act != null) MenuRow(if (card.act == VideoAct.DOWNLOAD) Icons.Outlined.FileDownload else if (card.act == VideoAct.UPDATE) Icons.Outlined.WarningAmber
                            else Icons.Outlined.Laptop, card.buttonName ?: card.button.orEmpty()) { done(); act(p, card.act) }
                        if (card?.again == true) MenuRow(Icons.Outlined.Laptop, "Extract video again") { done(); extractFor = p }
                        MenuRow(Icons.Outlined.Share, "Share") { done(); share(p) }
                        MenuRow(Icons.Outlined.Info, "Clip info") { done(); info = p.c.id }
                        if (video != null) MenuRow(Icons.Outlined.Delete, "Delete video", danger = true) { done(); deleteVideo = key }
                    }
                }
            }
        }
    }

    shareFor?.let { id ->
        val p = clips.firstOrNull { it.c.id == id }
        val v = p?.let { phone[videoKey(it)] }
        if (p == null || v == null) LaunchedEffect(id) { shareFor = null }
        else ShareWhat(p.c.shortName(), onVideo = { shareFor = null; ShareOut.open(context, File(v.path), "video/mp4", clipTitle(p.r, p.c)) },
            onAudio = { shareFor = null; Busy.launch(scope, "share:" + clipKey(p.r, p.c)) { shareClipAudio(context, p.r, p.c) } }, onDismiss = { shareFor = null })
    }
    extractFor?.let { p ->
        ExtractSheet(o.file, p.n, p.c, p.inFile.keptMs, status.recActive && status.file == o.file, controller = controller,
            onGo = { now, send ->
                val official = booth.firstOrNull { it.id == p.c.id }?.state == "official"
                Booth.requestVideo(o.file, p.c.id, now, personal = if (official) null else p.inFile)
                if (send != null) PhoneVideos.fetchWhenReady(o.file, p.c.id, send, clipTitle(p.r, p.c), p.inFile.keptMs)
            }, onDismiss = { extractFor = null })
    }
    phoneFor?.let { p ->
        val job = videos[p.c.id]
        if (job == null || !job.done) LaunchedEffect(p) { phoneFor = null }
        else DownloadSheet(o.file, p.c.id, job, "Clip ${p.n} · " + p.c.note.ifBlank { clipTitle(p.r, p.c) }, clipTitle(p.r, p.c), p.inFile.keptMs) { phoneFor = null }
    }
    watch?.let { (key, audio) ->
        val v = phone[key]
        val p = clips.firstOrNull { it.c.id == key.substringAfter('|') }
        if (v == null || p == null) LaunchedEffect(key) { watch = null }
        else VideoPlayer(v, top = "Clip ${p.n} · ${o.baseName}", title = clipTitle(p.r, p.c), audioFirst = audio, r = p.r, c = p.c,
            onEditVideo = { watch = null; ClipStudioing.open(p.r, p.c) },
            onEditAudio = { watch = null; ClipEditing.open(p.r, p.c) },
            onShare = { ShareOut.open(context, File(v.path), "video/mp4", clipTitle(p.r, p.c)) },
            onClose = { watch = null })
    }
    deleteVideo?.let { key ->
        ConfirmDelete(title = "Delete this video?",
            body = "It goes from this phone and from OBS Director › Videos. The clip stays, and the PC still has the video it extracted.",
            confirmLabel = "Delete video", onConfirm = { PhoneVideos.delete(key) }, onDone = { deleteVideo = null })
    }
}

/** The list's first clip row: after the session card, the clip list card and the Clips heading. */
private const val CLIPS_FIRST = 3

private fun clipsWords(n: Int) = when (n) { 0 -> "No clips yet"; 1 -> "1 clip"; else -> "$n clips" }

private fun noSoundWords(s: SessionSound) = "The sound isn't on this phone" + (if (s.button != null) ". ${s.button} to play it from any moment." else ".")

/**
 * The session card, deep blue: the session's real sound across its whole length ([SessionWave]), then Play (or, while the
 * sound isn't on this phone, its save state in Play's place), the length and [facts].
 */
@Composable
private fun SessionCard(lengthMs: Long, live: Boolean, peaks: FloatArray?, spans: List<Pair<Long, Long>>, numbers: List<Int>, headMs: Long?, playing: Boolean,
                        sound: SessionSound, facts: String, said: String?, onSeek: (Long) -> Unit, onNumber: (Int) -> Unit, onPlay: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(SoundGround).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SessionWave(peaks, lengthMs, spans, numbers, headMs, onSeek, onNumber)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            when {
                sound.here -> Box(Modifier.size(56.dp).clip(CircleShape).background(T.primary).clickable(role = Role.Button, onClick = onPlay)
                    .semantics { contentDescription = if (playing) "Stop" else "Play the whole recording" }, contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(30.dp))
                }
                sound.button != null -> Box(Modifier.size(56.dp).clip(CircleShape).background(if (sound.enabled) T.secondaryContainer else T.raised)
                    .clickable(enabled = sound.enabled, role = Role.Button, onClick = sound.onButton).semantics { contentDescription = sound.button },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.FileDownload, null, tint = if (sound.enabled) T.onSecondaryContainer else T.muted, modifier = Modifier.size(26.dp))
                }
                sound.progress != null -> Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { sound.progress.coerceIn(0f, 1f) }, modifier = Modifier.size(44.dp), color = T.primary, trackColor = T.raised)
                }
            }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                Text(clipLength(lengthMs) + if (live) " so far" else "", style = Type.lead.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium,
                    color = Level.session.ink.copy(alpha = 1f).let { T.text }, fontFeatureSettings = "tnum"))
                Text(facts, style = Type.body.copy(fontSize = 15.sp, color = T.text2))
                if (!sound.here && sound.line.isNotBlank()) Text(sound.line, style = Type.body.copy(color = T.text2),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        if (said != null) Text(said, style = Type.body.copy(color = T.warning), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/**
 * The session's sound across its whole length: every clip's stretch lit, its number over it (numbers closer than 22 dp share a
 * pill, "3–4"). A tap seeks there; a drag shows where it will go and seeks once, at release. A number scrolls to its clip.
 * A quiet flat line when the sound isn't known, never made-up bars.
 */
@Composable
internal fun SessionWave(peaks: FloatArray?, lengthMs: Long, spans: List<Pair<Long, Long>>, numbers: List<Int>, headMs: Long?,
                         onSeek: (Long) -> Unit, onNumber: (Int) -> Unit) {
    val seek by rememberUpdatedState(onSeek)
    val len by rememberUpdatedState(lengthMs.coerceAtLeast(1))
    var scrub by remember { mutableStateOf<Float?>(null) } // a share of the width, while dragging
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth
        val wPx = with(density) { w.toPx() }.coerceAtLeast(1f)
        Column {
            if (numbers.isNotEmpty()) {
                val pills = mergeNumbers(numbers.indices.map { i -> numbers[i] to wPx * ((spans[i].first + spans[i].second) / 2f / len) }, with(density) { 22.dp.toPx() })
                Box(Modifier.fillMaxWidth().height(36.dp)) {
                    pills.forEach { pl ->
                        val pw: Dp = if (pl.label.length > 2) (14 + 8 * pl.label.length).dp else 28.dp
                        val x = with(density) { pl.x.toDp() } - pw / 2
                        Box(Modifier.offset(x = x.coerceIn(0.dp, (w - pw).coerceAtLeast(0.dp))).width(pw).height(36.dp)
                            .clickable(role = Role.Button, onClickLabel = "Show") { onNumber(pl.clips.first()) }
                            .semantics { contentDescription = "Clip " + pl.label },
                            contentAlignment = Alignment.Center) {
                            Text(pl.label, style = Type.small.copy(fontWeight = FontWeight.Bold, color = T.onPrimary, fontFeatureSettings = "tnum"), maxLines = 1,
                                modifier = Modifier.heightIn(min = 24.dp).widthIn(min = 24.dp).clip(RoundedCornerShape(12.dp)).background(T.primary)
                                    .padding(horizontal = 6.dp, vertical = 3.dp), textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            val lit = spans.map { (a, b) -> (a.toFloat() / len)..(b.toFloat() / len) }
            Box(Modifier.fillMaxWidth().height(76.dp)
                .semantics {
                    contentDescription = "The session's sound"
                    stateDescription = headMs?.let { clipLength(it) + " of " + clipLength(len) } ?: clipLength(len)
                    progressBarRangeInfo = ProgressBarRangeInfo((headMs ?: 0L).toFloat() / len, 0f..1f)
                    setProgress { v -> seek((v.coerceIn(0f, 1f) * len).toLong()); true }
                }
                .pointerInput(Unit) { detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f).let { (it * len).toLong() }) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { o -> scrub = (o.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { scrub?.let { seek((it * len).toLong()) }; scrub = null },
                        onDragCancel = { scrub = null },
                    ) { ch, dx -> scrub = ((scrub ?: (ch.position.x / size.width)) + dx / size.width).coerceIn(0f, 1f) }
                }) {
                val hl = T.primary.copy(alpha = 0.16f)
                Canvas(Modifier.fillMaxSize()) {
                    lit.forEach { r ->
                        val x0 = r.start * size.width; val x1 = maxOf(x0 + 6.dp.toPx(), r.endInclusive * size.width)
                        drawRoundRect(hl, Offset(x0, 0f), Size(x1 - x0, size.height), CornerRadius(8.dp.toPx()))
                    }
                }
                SoundBars(peaks, Modifier.fillMaxSize().padding(vertical = 8.dp), lit = lit)
                val line = scrub ?: headMs?.let { it.toFloat() / len }
                if (line != null) Canvas(Modifier.fillMaxSize()) {
                    val x = line.coerceIn(0f, 1f) * size.width
                    drawRoundRect(Color.White, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height), CornerRadius(1.dp.toPx()))
                }
                scrub?.let { s ->
                    Text(clipLength((s * len).toLong()), style = Type.small.copy(color = T.onPrimary, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        modifier = Modifier.offset(x = (w * s - 24.dp).coerceIn(0.dp, (w - 56.dp).coerceAtLeast(0.dp))).clip(RoundedCornerShape(8.dp))
                            .background(T.primary).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
}

/**
 * The clip list's one compact card: every state the clip list button had (send it, new clips since it was sent, sent with
 * Send again, locked with the reason, a listener's wording). The controller saves it beside the recording on the PC; a
 * listener, if allowed, sends theirs to the booth under their name.
 */
@Composable
private fun ClipListCard(file: String, ids: List<String>) {
    val controller by Director.canSendClipList.collectAsState()
    val canSend by Director.canSendLists.collectAsState()
    val hasController by Director.hasController.collectAsState()
    val link by Director.link.collectAsState()
    val sentAll by Director.sentLists.collectAsState()
    val sent = sentAll[file]
    val myName = Prefs.settings.collectAsState().value.deviceName
    val connected = link == LinkState.CONNECTED
    val fresh = ids.count { sent == null || it !in sent.ids }
    val at = sent?.let { clockText(it.at) }
    if (ids.isEmpty()) return
    val reason = when {
        !connected -> "Connect to the PC to send the clip list."
        controller -> null
        !hasController -> "Nobody can send clip lists until the booth chooses a controller."
        !canSend -> "The booth hasn't let this phone send clip lists. You still hear the service and keep your own clips."
        else -> null
    }
    val send = { if (controller) Director.sendClipListNow(file) else Director.submitList(file) }
    val full = if (controller) "Send clip list to the PC" else "Send my clip list to the booth"
    val short = if (controller) "Send to the PC" else "Send to the booth"
    val done = reason == null && sent != null && fresh == 0
    val line = when {
        reason != null -> reason
        done -> (if (controller) "On the PC" else "On the booth, under your name") + ". Sent at $at with " +
            (if (sent!!.clips == 1) "its 1 clip" else if (controller) "all ${sent.clips} clips" else "${sent.clips} clips")
        sent != null -> if (fresh == 1) "1 new clip since you sent it at $at" else "$fresh new clips since you sent it at $at"
        controller -> "Not sent yet. It goes beside the recording on the PC"
        else -> "The booth sees it under your name" + (myName.ifBlank { null }?.let { ", $it" } ?: "")
    }
    val big = bigText()
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(24.dp)).background(T.surface).padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 14.dp)
        .semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val words: @Composable (Modifier) -> Unit = { m ->
            Column(m.semantics(mergeDescendants = true) { }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (done) Icon(Icons.Outlined.Check, null, tint = T.positive, modifier = Modifier.size(20.dp))
                    else if (reason != null) Icon(Icons.Outlined.Lock, null, tint = T.muted, modifier = Modifier.size(18.dp))
                    Text("Clip list", style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
                }
                Text(line, style = Type.body.copy(color = T.text2))
            }
        }
        val button: @Composable () -> Unit = {
            when {
                reason != null -> PagePill(short, full, enabled = false, icon = Icons.Outlined.Lock) {}
                done -> PagePill("Send again", "Send the clip list again") { send() }
                else -> PagePill(short, full, bright = true, icon = if (big) Icons.AutoMirrored.Outlined.List else null) { send() }
            }
        }
        if (big) { words(Modifier.fillMaxWidth()); button() }
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { words(Modifier.weight(1f)); button() }
    }
}

/**
 * A numbered clip row: its picture (104×66, the video's frame or its real sound, with its number and length; a tap plays or
 * stops it), its name, start time and who made it, ONE status line, at most one button (Download, Update or Try again), and
 * ⋮. A tap on the rest of the row opens its Clip info.
 */
@Composable
private fun ClipLine(p: PageClip, card: VideoCard?, video: PhoneVideo?, playing: Boolean, loading: Boolean, flashing: Boolean, last: Boolean,
                     onThumb: () -> Unit, onOpen: () -> Unit, onButton: () -> Unit, onMore: () -> Unit) {
    val big = bigText()
    val bg by animateColorAsState(if (flashing) T.primary.copy(alpha = 0.22f) else Color.Transparent, label = "flash")
    val hairline = T.border
    val title = p.c.note.ifBlank { clipTitle(p.r, p.c) }
    val button = card?.takeIf { it.act == VideoAct.DOWNLOAD || it.act == VideoAct.UPDATE || it.step == VideoStep.FAILED }
    Column(Modifier.fillMaxWidth().testTag(if (flashing) "flashing" else "clip-${p.c.id}").clip(RoundedCornerShape(16.dp)).background(bg)
        .drawBehind { if (!last) drawLine(hairline, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), strokeWidth = 1.dp.toPx()) }
        .clickable(role = Role.Button, onClickLabel = "Open Clip info", onClick = onOpen).padding(top = 12.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ClipPictureSmall(p, video, playing, loading, onThumb)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = if (big) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                Text(BoothClock.hms(p.inFile.startMs) + " · " + p.by, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"),
                    maxLines = if (big) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                if (card != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    val ink = if (card.step == VideoStep.NONE || card.step == VideoStep.WAITING || card.step == VideoStep.COMING) T.text2 else toneInk(card.tone)
                    Icon(stepIcon(card.step), null, tint = ink, modifier = Modifier.size(18.dp))
                    Text(card.short, style = Type.body.copy(fontWeight = FontWeight.Medium, color = ink), maxLines = if (big) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (button != null && !big) RowAction(button, onButton)
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onMore).semantics { contentDescription = "More for ${p.c.shortName()}" },
                contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MoreVert, null, tint = T.text2) }
        }
        if (button != null && big) Box(Modifier.padding(top = 8.dp, start = 116.dp)) { RowAction(button, onButton) }
    }
}

/** The row's one button: Download (round), Update (amber) or Try again (red). */
@Composable
private fun RowAction(card: VideoCard, onClick: () -> Unit) {
    if (card.act == VideoAct.DOWNLOAD) Box(Modifier.size(56.dp).clip(CircleShape).background(T.primary).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = card.buttonName ?: "Download" }, contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.FileDownload, null, tint = T.onPrimary, modifier = Modifier.size(26.dp))
    } else if (card.step == VideoStep.FAILED) PagePill("Try again", card.buttonName ?: "Try again", VideoTone.RED, onClick = onClick)
    else PagePill(card.button ?: "Update", card.buttonName ?: "Update the video", card.tone, onClick = onClick)
}

private fun stepIcon(s: VideoStep): ImageVector = when (s) {
    VideoStep.DOWNLOADING -> Icons.Outlined.FileDownload
    VideoStep.CHANGED -> Icons.Outlined.WarningAmber
    VideoStep.FAILED -> Icons.Outlined.ErrorOutline
    VideoStep.EXTRACTING, VideoStep.READY -> Icons.Outlined.Laptop
    VideoStep.WAITING -> Icons.Outlined.HourglassTop
    VideoStep.COMING -> Icons.Outlined.Schedule
    VideoStep.ON_PHONE -> Icons.Outlined.Check
    VideoStep.NONE -> Icons.Outlined.Headphones
}

/** A clip row's picture, 104×66: the video's frame or the clip's real sound, its number top left, its length bottom right. */
@Composable
private fun ClipPictureSmall(p: PageClip, video: PhoneVideo?, playing: Boolean, loading: Boolean, onClick: () -> Unit) {
    val label = p.c.shortName()
    Box(Modifier.size(104.dp, 66.dp).clip(RoundedCornerShape(14.dp)).background(if (video != null) Color.Black else SoundGround)
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = (if (playing) "Stop " else if (video != null) "Play the video of " else "Play ") + label }, contentAlignment = Alignment.Center) {
        if (video != null) {
            val frame = rememberFrame(video.path, video.savedAt)
            if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else SoundBars(rememberClipPeaks(p.r, p.c), Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 10.dp))
        when {
            loading -> CircularProgressIndicator(Modifier.size(24.dp), color = T.primary, strokeWidth = 2.5.dp)
            playing -> Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0xB30A0C10)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Stop, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        Text("${p.n}", style = Type.tiny.copy(fontWeight = FontWeight.Bold, color = T.onPrimary, fontFeatureSettings = "tnum"), textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp).widthIn(min = 20.dp).clip(CircleShape).background(T.primary).padding(horizontal = 4.dp, vertical = 1.dp))
        Text(clipLength(if (video != null && video.lengthMs > 0) video.lengthMs else p.c.keptMs),
            style = Type.small.copy(fontWeight = FontWeight.SemiBold, color = Color.White, fontFeatureSettings = "tnum"),
            modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 5.dp))
    }
}

/** A clip's ⋮ sheet: its name and times, then one row per action ([content] gets a "close the sheet" to call before acting). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipMenu(title: String, sub: String, onDismiss: () -> Unit, content: @Composable (done: () -> Unit) -> Unit) {
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            Column(Modifier.padding(bottom = 8.dp).semantics(mergeDescendants = true) { heading() }) {
                Text(title, style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium))
                Text(sub, style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
            }
            content(onDismiss)
        }
    }
    if (PickSheetInline.on) Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(onClick = onDismiss), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(T.surface).clickable(enabled = false) {}
            .verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp).size(32.dp, 4.dp).clip(CircleShape).background(T.outline))
            body()
        }
    } else ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) { body() }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) T.negative else T.text
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(24.dp))
        Text(label, style = Type.bodyLarge.copy(fontSize = 17.sp, color = ink))
    }
}

/**
 * A session the phone kept with no OBS recording and no clips (picture 8, right): its own sound on the deep blue card (tap
 * or drag it to play from there), "No clips yet" and Make a clip from the sound, which starts at the playhead once the sound
 * was played or moved (else at the start, as before); then how long it is kept, and Delete this session.
 */
@Composable
internal fun QuietSessionPage(r: Recording, onClose: () -> Unit, inline: Boolean = false) {
    val settings by Prefs.settings.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    val length = r.durationMs.takeIf { it > 0 } ?: (r.segments.maxOfOrNull { it.endMs } ?: 0L)
    val key = "session:${r.file}"
    val playback by ClipPlayer.playback.collectAsState()
    val playing = playback.playing && playback.key == key
    var head by rememberSaveable(r.file) { mutableStateOf<Long?>(null) } // where it was moved to or played from
    val at = if (playing) playback.posMs else head
    var said by remember { mutableStateOf<String?>(null) }
    val hasSound = r.segments.isNotEmpty()
    val frame: @Composable (@Composable () -> Unit) -> Unit = { content ->
        if (inline) content() else Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { content() }
    }
    frame {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
            Column(Modifier.fillMaxSize()) {
                PageHead(recordingTitle(r), sessionDate(r.startedAt), onClose) {
                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { confirm = true }.semantics { contentDescription = "More about this session" },
                        contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MoreVert, null, tint = T.text) }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val env = remember(r.envelope) { r.envelope.toFloatArray().takeIf { e -> e.any { it > 0f } } }
                    SessionCard(lengthMs = length, live = false, peaks = env, spans = emptyList(), numbers = emptyList(), headMs = at, playing = playing,
                        sound = SessionSound(here = hasSound), facts = if (hasSound) "Sound on this phone · OBS wasn't recording" else "No sound was saved for this session",
                        said = said, onSeek = { ms -> if (hasSound) { head = ms; playSessionAt(r, length, ms) } else said = "No sound was saved for this session." },
                        onNumber = {}, onPlay = { if (playing) { head = playback.posMs; ClipPlayer.stop() } else { val from = head ?: 0L; head = from; playSessionAt(r, length, from) } })
                    Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(96.dp).clip(CookieShape(10, 0.05f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.ContentCut, null, tint = T.onPrimaryContainer, modifier = Modifier.size(40.dp))
                        }
                        Text("No clips yet", style = Type.display.copy(fontSize = 24.sp, lineHeight = 30.sp), textAlign = TextAlign.Center)
                        Text(if (hasSound) "Play the sound and stop at the moment you want, then make a clip from there." else "No sound was saved for this session.",
                            style = Type.body.copy(fontSize = 16.sp, lineHeight = 22.sp, color = T.text2), textAlign = TextAlign.Center)
                        if (hasSound) Box(Modifier.padding(top = 6.dp)) {
                            PagePill("Make a clip from the sound", bright = true) {
                                val first = r.segments.minOfOrNull { it.startMs } ?: 0L
                                val from = (at ?: first).coerceIn(0L, maxOf(0L, length - 1000))
                                val c = Clip(id = ClipStore.newId(), startMs = from, endMs = minOf(from + 60_000, maxOf(from + 1000, length)),
                                    name = recordingTitle(r), number = 1)
                                ClipStore.addClip(r.file, c)
                                ClipEditing.open(r.copy(clips = r.clips + c), c)
                                onClose()
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column {
                        ActionRow(if (settings.keepDays > 0) "Kept until ${SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(r.startedAt + settings.keepDays * 86_400_000L))}"
                            else "Kept until you delete it", Icons.Outlined.Schedule, sub = if (settings.keepDays > 0) "Then deleted. Sessions with clips are kept." else null)
                        ActionRow("Delete this session", Icons.Outlined.Delete, danger = true, chevron = false, line = false) { confirm = true }
                    }
                }
            }
        }
    }
    if (confirm) ConfirmDelete(title = "Delete ${recordingTitle(r)} now?",
        body = if (r.segments.isEmpty()) "It has no clips and no sound, so nothing else is lost." else "Its ${maxOf(1, (length + 30_000) / 60_000)} minutes of sound are deleted from this phone. OBS wasn't recording, so there is no other copy.",
        confirmLabel = "Delete", onConfirm = { ClipStore.removeRecording(r.file); onClose() }, onDone = { confirm = false })
}
