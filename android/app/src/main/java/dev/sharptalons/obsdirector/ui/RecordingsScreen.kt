package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.IndeterminateCheckBox
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.Work
import dev.sharptalons.obsdirector.core.WorkKind
import dev.sharptalons.obsdirector.core.WorkQueue
import dev.sharptalons.obsdirector.core.WorkState
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.animation.animateColorAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Busy
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipKeeper
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Exporter
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RescueRun
import dev.sharptalons.obsdirector.core.RescueState
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.SyncManager
import dev.sharptalons.obsdirector.core.ownSound
import dev.sharptalons.obsdirector.core.coversHalf
import dev.sharptalons.obsdirector.core.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** "Today, 20:35", "Yesterday, 10:02" or "Sunday 15 Nov, 10:02". */
fun recordingTitle(r: Recording): String = whenText(r.startedAt)

fun whenText(at: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = at }
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(c.time)
    return nearDay(at)?.let { "$it, $time" } ?: (SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(c.time) + ", $time")
}

/** [cardStart] of clip [c] among what the app knows now. */
internal fun sessionStart(r: Recording, c: Clip): Long = cardStart(r, c, Director.obsRecordings(ClipStore.recordings.value, Director.status.value))

/** "Today", "Yesterday", "Sunday 20 Dec", and with the year when it isn't this year's: "Sunday 21 Dec 2025". */
internal fun recordingDay(at: Long): String = nearDay(at) ?: run {
    val thisYear = Calendar.getInstance().get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)
    SimpleDateFormat(if (thisYear) "EEEE d MMM" else "EEEE d MMM yyyy", Locale.getDefault()).format(java.util.Date(at))
}

private fun clipsText(n: Int) = when (n) { 0 -> "No clips"; 1 -> "1 clip"; else -> "$n clips" }

/** A tag as shown: the built-in ones by their label, anything typed as typed. */
internal fun tagLabel(t: String) = Tag.of(t)?.label ?: t.replaceFirstChar { it.uppercaseChar() }  // sentence case, whatever it was typed as

/** Tags as one list whatever their capitals: "Sermon" and "sermon" are one tag, shown in the spelling met first. */
internal fun distinctTags(tags: List<String>): List<String> = tags.distinctBy { tagLabel(it).lowercase() }

/** Whether [tags] holds [t], whatever its capitals. */
internal fun hasTag(tags: List<String>, t: String) = tags.any { tagLabel(it).equals(tagLabel(t), ignoreCase = true) }

internal fun clipKey(r: Recording, c: Clip) = "${r.file}:${c.id}"

/**
 * Where [ms] of an entry's own time is: its place in the OBS recording that holds it ("01:11:40"), as the list says it; for a
 * moment in no recording, the time of day of a session ("19:14:05"), else the entry's own time.
 */
fun clockAt(r: Recording, ms: Long): String =
    r.toObsFile(ms)?.let { BoothClock.hms(it.second) } ?: if (r.session) timeOfDay(r.startedAt + ms) else Director.tc(ms)

/** The time of day at [at], to the second. */
internal fun timeOfDay(at: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(at))

/** Where clip [c] begins, as the list says it: in the recording it belongs to, so one begun in the recording before shows no time of that one. */
fun clipClock(r: Recording, c: Clip): String = r.homeFile(c)?.let { f -> r.partIn(f, c)?.let { BoothClock.hms(it.startMs) } } ?: clockAt(r, c.startMs)

/** A clip's name: "2026-11-28 19-02-11 clip 2 – Choir intro"; older clips go by their note or time. */
/** A clip as the screen names it: "Clip 7 – Drum fill". The OBS file's stamped name is only for exported files. */
fun clipTitle(r: Recording, c: Clip): String = if (c.number > 0 || c.title.isNotBlank()) c.shortName() else c.note.ifBlank { "Clip at ${clipClock(r, c)}" }

internal fun clipMeta(r: Recording, c: Clip) = "${clipLength(c.keptMs)} · ${clipClock(r, c)}" +
    (if (c.skips.isNotEmpty()) " · ${c.cleanSkips().size} cut out" else "") + if (c.recovered) " · saved after the app closed" else ""

private fun mb(bytes: Long) = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / 1073741824.0)
    bytes >= 10 shl 20 -> "${bytes shr 20} MB"
    else -> "%.1f MB".format(bytes / 1048576.0)
}

/** What stays while the app runs: the sessions folded away on Recordings (every session starts open, as before). */
internal object RecordingsMemory {
    val folded = mutableStateOf(setOf<String>())
    /** which recordings' sound was on this phone when last looked: the PC's copy, and enough of the phone's own */
    var saved = emptySet<String>()
    var own: Set<String>? = null
    /** the link whose size question has been asked for */
    var asked: String? = null
}

/**
 * Recordings (0.30, picture 17): ONE list. A search pill (with its mic and ⋮) and a row of chips above, then by day, newest
 * first, each session: its header (which sticks under the search while its rows scroll), its real sound, and when open its Play,
 * its clip list line and its clips as numbered rows. Clips no OBS recording holds and kept sessions keep their place by date.
 * A search or any chip but All gives a flat list of matching rows. Tapping a row opens Clip info over the list; Back comes back to
 * the same place. Holding a row starts choosing clips: Star, Tag, Share, Delete. [focus] ("obs file" or "file|clip id") opens that
 * session at the top of the list and flashes the clip; [onMonitor] goes to Monitor from the empty list.
 */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(modifier: Modifier, top: (@Composable () -> Unit)?, focus: String? = null, onMonitor: () -> Unit = {},
                     clock: () -> Long = System::currentTimeMillis, onVideos: () -> Unit = {}) {
    // what day it is, looked at again each minute: the cards' titles and tiles change together at midnight
    val today by produceState(clock(), clock) { while (true) { delay(60_000); val t = clock(); if (dateKey(t) != dateKey(value)) value = t } }
    val all by ClipStore.recordings.collectAsState()
    val rescue by ClipStore.rescue.collectAsState()
    val rescuing by RescueRun.running.collectAsState()
    val rescueWords = rescueWords(rescue, rescuing, all)
    val drawing by dev.sharptalons.obsdirector.core.Waveforms.progress.collectAsState()
    var later by rememberSaveable { mutableStateOf(false) }
    val offer = rememberRestoreOffer(all, rescue.needed || rescue.listBad).takeIf { !rescuing && !(later && all.isNotEmpty()) }
    val soundHere = remember(rescue, all) { listOf(ClipStore.sessionsDir, ClipKeeper.dir).any { !it.list().isNullOrEmpty() } }
    val status by Director.status.collectAsState()
    val link by Director.link.collectAsState()
    val jobs by Director.aacJobs.collectAsState()
    val syncs by SyncManager.syncs.collectAsState()
    val syncPaused by SyncManager.paused.collectAsState()
    // the player's place changes many times a second: only the key (what plays) is read here, the place inside the line that shows it
    val playbackNow = ClipPlayer.playback.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    val phoneVideos by PhoneVideos.videos.collectAsState()
    val boothLists by Booth.lists.collectAsState()
    val requests by Booth.requests.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val sentLists by Director.sentLists.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // the "so far" lengths count only while something is live; otherwise nothing here changes by the second
    val clipRunning = Director.clipStart.collectAsState().value != null
    if (status.recActive || clipRunning) rememberTicker(1000)
    val playingKey by remember { derivedStateOf { playbackNow.value.let { if (it.playing) it.key else null } } }
    val connected = link == LinkState.CONNECTED

    // the one Undo on offer: what it says, what it does, and the clips' own sound it holds until it can no longer be pressed
    var undoNow by remember { mutableStateOf<Undo?>(null) }
    fun endUndo() { undoNow?.let { ClipKeeper.release(it.held) }; undoNow = null }
    fun offer(text: String, held: List<String> = emptyList(), action: () -> Unit) { endUndo(); ClipKeeper.hold(held); undoNow = Undo(text, action, held) }
    LaunchedEffect(undoNow) { if (undoNow != null) { delay(6000); endUndo() } }
    DisposableEffect(Unit) { onDispose { undoNow?.let { ClipKeeper.release(it.held) } } }
    // the clip whose Clip info is open over the list ("entry|clip id"); the list keeps its place under it
    var info by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetObs by rememberSaveable { mutableStateOf<String?>(null) }
    var listFor by rememberSaveable { mutableStateOf<String?>(null) }
    // the session whose list of clip lists is open, under the one recording's box
    var listsFor by rememberSaveable { mutableStateOf<String?>(null) }
    fun openLists(session: String, files: List<String>) { if (files.size > 1) listsFor = session else listFor = files.firstOrNull() }
    var keptMenu by rememberSaveable { mutableStateOf<String?>(null) }
    var menuFor by rememberSaveable { mutableStateOf<String?>(null) }
    var phoneFor by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteVideo by rememberSaveable { mutableStateOf<String?>(null) }
    var watch by remember { mutableStateOf<String?>(null) } // a video's key: it opens in the app's player
    var confirmClip by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmMany by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmKept by rememberSaveable { mutableStateOf<String?>(null) }
    var requestsOpen by rememberSaveable { mutableStateOf(false) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(queueAsked.value) { if (queueAsked.value) { queueAsked.value = false; queueOpen = true } }
    var askLater by remember { mutableStateOf<Pair<String, String>?>(null) }
    // not kept: a question that couldn't be asked at once doesn't come up after the person has gone elsewhere
    var downloadAsk by remember { mutableStateOf<String?>(null) }
    val jobsNow by Booth.jobs.collectAsState()
    val pcApp by Booth.app.collectAsState()
    val boothOn by Booth.available.collectAsState()
    // finding clips again once there are weeks of them: words, Starred, Has a video, Has a note, one tag
    var query by rememberSaveable { mutableStateOf("") }
    var starred by rememberSaveable { mutableStateOf(false) }
    var hasVideo by rememberSaveable { mutableStateOf(false) }
    var hasNote by rememberSaveable { mutableStateOf(false) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var searchSays by remember { mutableStateOf("") }
    // choosing clips: hold one, or ⋮ › Select clips
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(listOf<String>()) }
    var tagging by rememberSaveable { mutableStateOf(false) }
    // a clip lit for a moment (a number tapped, a link followed), where a session's sound was asked to play from, and what was said about it
    var flash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(flash) { if (flash != null) { delay(1600); flash = null } }
    var said by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(said) { if (said != null) { delay(4000); said = null } }
    val keptAt = remember { mutableStateMapOf<String, Long>() }
    // where to go once the list has it: a session's header to the top, and a clip in it to light
    var goTo by remember { mutableStateOf<Pair<String, String?>?>(null) }
    val folded by RecordingsMemory.folded
    val listState = rememberLazyListState()
    // the "Playing" key: where to go once the list has it, and the row or heading it lights
    var goPlaying by remember { mutableStateOf<PlayingAt?>(null) }
    var pulse by remember { mutableStateOf<Pair<String, Int>?>(null) }
    val still = reduceMotion()
    LaunchedEffect(pulse) {
        val id = pulse?.first ?: return@LaunchedEffect
        // 1.2 s either way: two soft pulses, or with animations off one that stays still
        if (still) { flash = id; delay(1200); flash = null } else { flash = id; delay(500); flash = null; delay(200); flash = id; delay(500); flash = null }
    }
    var headPx by remember { mutableIntStateOf(0) }

    val filter = ListFilter(query, starred, hasVideo, hasNote, tag)
    val obs = remember(all, status, link, settings.hiddenObs) { Director.obsRecordings(all, status) }
    // every recording this phone and the PC know of, taken off the list or not: what the date boxes are worked out from
    val pcTimes by SyncManager.times.collectAsState()
    val recorded = remember(all, status, link, pcTimes) {
        Director.obsRecordings(all, status, removedToo = true).map { RecTimes(it.file, it.startedAt, it.durationMs, it.live, it.endedAt) } + pcTimes
    }
    val booth = remember(boothLists) { boothLists.mapValues { (_, l) -> l.associate { it.id to OnList(it.n, it.by) } } }
    val me = settings.deviceName.ifBlank { "This phone" }
    val (sessions, loose) = remember(all, obs, booth, me, today, phoneVideos.keys) { listSessions(all, obs, booth, me, today, phoneVideos.keys) }
    val lines = remember(sessions, loose, folded, filter, phoneVideos, controller, recorded) {
        listLines(sessions, loose, { it !in folded }, filter, { x -> x.videoKey?.let { it in phoneVideos } == true }, controller, sent = sentLists.keys, recorded = recorded)
    }
    // what can be chosen is what the list shows: a row that leaves it (a chip, a search, a fold, deleted) leaves the selection
    val shownIds = remember(lines) { lines.filterIsInstance<Line.Row>().map { it.x.id }.toSet() }
    LaunchedEffect(shownIds) { if (selected.any { it !in shownIds }) selected = selected.filter { it in shownIds } }
    val chosenIds = selected.filter { it in shownIds }
    val clipsAll = remember(sessions, loose) { sessions.flatMap { it.clips } + loose }
    val tagsInUse = remember(clipsAll) { distinctTags(clipsAll.flatMap { it.c.tags }).sortedBy { tagLabel(it).lowercase() } }
    // pull down to refresh: what comes from the PC is asked for again, and the phone's files looked at again
    var refreshing by remember { mutableStateOf(false) }
    var looked by remember { mutableIntStateOf(0) }
    fun refresh() {
        if (refreshing) return
        refreshing = true
        val open = sessions.filter { it.id !in folded }.flatMap { s -> s.files.map { it.file } }.distinct()
        scope.launch {
            try {
                // long enough to be seen
                val seen = launch { delay(500) }
                val words = ListDo.refresh(open)
                PhoneVideos.look()
                looked++
                seen.join()
                words?.let { Director.toast(it) }
            } finally { refreshing = false }
        }
    }
    // which recordings' sound is on this phone: looked up on disk off the main thread, when the list or a job changes, never while drawing a row
    val recordingFiles = remember(sessions, obs) { (obs.map { it.file } + sessions.flatMap { s -> s.files.map { it.file } }).distinct() }
    val savedHere by produceState(RecordingsMemory.saved, recordingFiles, jobs, syncs, looked) {
        value = withContext(Dispatchers.IO) { recordingFiles.filter { Director.aacFile(it).exists() }.toSet() }
        RecordingsMemory.saved = value
    }
    // and which of them the phone heard enough of itself to play: taken from the list at once, then checked on disk
    fun playsOwn(o: ObsRecording, exists: (File) -> Boolean) =
        !o.live && coversHalf(ownSound(all, o.file, ClipStore.sessionsDir, exists), SyncManager.trueLength(o.file).takeIf { it > 0 } ?: o.durationMs)
    val listedOwn = remember { RecordingsMemory.own ?: obs.filter { playsOwn(it) { true } }.map { it.file }.toSet() }
    val ownHere by produceState(listedOwn, obs, all, looked) {
        value = withContext(Dispatchers.IO) { obs.filter { o -> playsOwn(o) { it.exists() } }.map { it.file }.toSet() }
        RecordingsMemory.own = value
    }
    fun find(id: String?): ListClip? = id?.let { k -> clipsAll.firstOrNull { it.id == k } }
    fun clearFilter() { query = ""; starred = false; hasVideo = false; hasNote = false; tag = null }
    fun setOpen(id: String, on: Boolean) { RecordingsMemory.folded.value = if (on) folded - id else folded + id }

    /** Off the list: at once with Undo; asks first if its sound is on the phone, as that goes too. */
    fun remove(file: String) {
        if (Director.aacFile(file).exists()) { confirmRemove = file; return }
        val asked = soundAsked(syncs[file]?.state)
        Director.removeObs(file)
        offer("Removed from the list") { Director.restoreObs(file); if (asked) SyncManager.want(file, true) }
    }
    // one with no sound here opens its Clip info, where it is got from the PC
    fun playSound(x: ListClip) {
        val k = clipKey(x.r, x.c)
        if (playingKey == k) ClipPlayer.stop()
        // (looked at off this thread: it reads the phone)
        else scope.launch { if (kotlinx.coroutines.withContext(dev.sharptalons.obsdirector.audio.PlayPath.dispatcher) { noSound(x.r, x.c) }) info = x.id else playClip(x.r, x.c, k) }
    }
    fun share(x: ListClip) = ShareAsk.open(x.r, x.c, video = x.videoKey?.let { phoneVideos[it] }?.path)
    // what a video button does, the same from the row, its ⋮ and Clip info's card
    fun extract(x: ListClip) {
        val file = x.file ?: return
        val inFile = x.inFile ?: return
        Booth.requestVideo(file, x.c.id, inFile, personal = Booth.lists.value[file]?.firstOrNull { it.id == x.c.id }?.state != "official")
    }
    fun act(x: ListClip, a: VideoAct?) = when (a) {
        VideoAct.DOWNLOAD, VideoAct.WHEN_READY -> phoneFor = x.id
        VideoAct.UPDATE -> VideoUpdate.tap(x.r, x.c)
        VideoAct.TRY_ROOM -> tryRoom(context, videoFile(x.r, x.c, phoneVideos.keys, Booth.jobs.value)?.let { PhoneVideos.noRoom.value["$it|${x.c.id}"] } ?: 0)
        null -> {}
        VideoAct.QUEUE -> queueOpen = true
        VideoAct.EXTRACT, VideoAct.ASK, VideoAct.EXTRACT_AGAIN -> extract(x)
        null -> {}
    }
    fun toggleSelect(x: ListClip) {
        selecting = true
        selected = if (x.id in selected) selected - x.id else selected + x.id
    }
    fun toggleSession(s: ListSession, open: Boolean) {
        val at = lines.indexOfFirst { it.key == "head-${s.id}" } + LIST_FIRST
        // a header stuck under the search stays there: the list moves to it as its rows fold away
        val stuck = at >= 0 && (at < listState.firstVisibleItemIndex || (at == listState.firstVisibleItemIndex && listState.firstVisibleItemScrollOffset > 0))
        setOpen(s.id, !open)
        if (stuck && open) scope.launch { listState.scrollToItem(at) }
    }

    // a link (Monitor, a notification, a clip's page) opens its session at the top; a clip in it is lit
    LaunchedEffect(focus) {
        // "file|clip#mark": the mark only makes each link new
        val f = focus?.substringBefore('#')?.takeIf { it.isNotBlank() }
        // a link to Recordings itself ("3 videos didn't work"): the list, with no clip's info over it
        if (f == null) {
            if (focus?.startsWith('#') == true && RecordingsMemory.asked != focus) { RecordingsMemory.asked = focus; info = null; queueOpen = false }
            return@LaunchedEffect
        }
        val parts = f.split('|')
        val file = parts[0]; val clip = parts.getOrNull(1)?.ifBlank { null }; val ask = parts.getOrNull(2)
        fun holding(o: String) = sessions.firstOrNull { it.id == o } ?: sessions.firstOrNull { s -> s.files.any { it.file == o } }
        val s = sessions.firstOrNull { it.id == file } ?: sessions.firstOrNull { s -> s.clips.any { it.r.file == file && (clip == null || it.c.id == clip) } }
            ?: holding(file) ?: all.firstOrNull { it.file == file }?.obsFiles()?.firstNotNullOfOrNull(::holding)
        if (s == null) {
            loose.firstOrNull { it.r.file == file && it.c.id == clip }?.let { clearFilter(); selecting = false; info = it.id }
            return@LaunchedEffect
        }
        clearFilter(); info = null; selecting = false; queueOpen = false
        setOpen(s.id, true)
        val it = clip?.let { c -> s.clips.firstOrNull { x -> x.c.id == c } }
        goTo = s.id to it?.id
        // a video that's ready: its clip's info, and for Download the size question as soon as the PC's list is here
        if (ask != null && it != null) info = it.id
        // once for a link, even if this screen is made again with it
        if (ask == "download" && it != null && RecordingsMemory.asked != focus) { RecordingsMemory.asked = focus; downloadAsk = it.id }
    }
    val roomShort by PhoneVideos.noRoom.collectAsState()
    // a new search or chip shows its results from the top
    var shownFor by remember { mutableStateOf(filter) }
    LaunchedEffect(filter) { if (filter != shownFor) { shownFor = filter; listState.scrollToItem(0) } }
    // one line for all the work, while anything runs, waits or needs the person
    val queueLine by remember { Work.view.map { v ->
        v.tasks.filter { it.state == WorkState.NEEDS_YOU || it.state == WorkState.WORKING || it.state == WorkState.WAITING }
            .takeIf { it.isNotEmpty() }?.let { live -> WorkQueue.headline(live) to live.any { it.kind == WorkKind.EXTRACT } }
    }.distinctUntilChanged() }.collectAsStateWithLifecycle(null)
    val counts by Work.counts.collectAsStateWithLifecycle(0 to false)
    val videoKeyNow = VideoNow.item.collectAsState().value?.let { i -> if (i.r != null && i.c != null) clipKey(i.r, i.c) else null }
    val playingNow by remember { derivedStateOf { playbackNow.value.let { if (it.playing) it.key to it.paused else null } } }
    val videoPlaying by VideoNow.playing.collectAsState()
    val at = remember(playingNow?.first, videoKeyNow, sessions, loose) { playingAt(playingNow?.first, videoKeyNow, sessions, loose) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusHeld = LocalFocusManager.current
    fun goToPlaying(a: PlayingAt) {
        keyboard?.hide(); focusHeld.clearFocus()
        val there = lines.any { if (a.clip != null) it is Line.Row && it.x.id == a.clip else it.key == "sound-${a.session}" || it.key == "head-${a.session}" }
        // a search or chip that hides it goes (a search's list has no session's sound)
        if (filter.on && (!there || a.clip == null)) { clearFilter(); shownFor = ListFilter("", false, false, false, null) }
        a.session?.let { setOpen(it, if (a.clip != null) true else it !in folded) }
        goPlaying = a
    }
    LaunchedEffect(goPlaying, lines) {
        val a = goPlaying ?: return@LaunchedEffect
        val index = lines.indexOfFirst { if (a.clip != null) it is Line.Row && it.x.id == a.clip else it.key == "head-${a.session}" }
        // (what hid it was cleared with the tap: a row that still isn't there is forgotten, not gone to later)
        if (index < 0) { goPlaying = null; return@LaunchedEffect }
        // a clip stands in the upper third, clear of the sticky heading; a session at its heading
        val down = if (a.clip != null) maxOf(headPx, listState.layoutInfo.viewportEndOffset / 4) else 0
        listState.scrollToItem(index + LIST_FIRST, -down)
        pulse = (a.clip ?: "head-${a.session}") to (pulse?.second ?: 0) + 1
        goPlaying = null
    }
    LaunchedEffect(goTo, lines) {
        val (sid, clip) = goTo ?: return@LaunchedEffect
        val head = lines.indexOfFirst { it.key == "head-$sid" }
        if (head < 0) return@LaunchedEffect
        listState.scrollToItem(head + LIST_FIRST)
        if (clip != null) {
            val row = lines.indexOfFirst { it is Line.Row && it.x.id == clip }
            if (row >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == row + LIST_FIRST && it.offset + it.size <= listState.layoutInfo.viewportEndOffset })
                listState.scrollToItem(row + LIST_FIRST, -headPx)
            flash = clip
        }
        goTo = null
    }
    // Save or Cancel in Edit audio comes back to the Clip info it was opened from
    val back by ClipEditing.back.collectAsState()
    LaunchedEffect(back) { back?.let { info = it; ClipEditing.backDone() } }
    BackHandler(enabled = selecting && info == null) { selecting = false; selected = emptyList() }

    Box(modifier) {
        val open = find(info)
        if (info != null && open == null) LaunchedEffect(info) { info = null }
        // over the list, or over the clip it was opened from
        if (queueOpen) QueueScreen(Modifier.fillMaxSize(),
            openClip = { t -> clipsAll.firstOrNull { it.c.id == t.clipId }?.let { x -> { queueOpen = false; info = x.id } } },
            onWhenReady = if (controller) ({ file, clipId -> askLater = file to clipId }) else null,
            onVideos = onVideos, onBack = { queueOpen = false })
        else if (open != null) {
            val k = clipKey(open.r, open.c)
            ClipPage(open.r, open.c, playing = playingKey == k,
                onPlay = { PlayerUi.openWhenPlaying(k); playClip(open.r, open.c, k) },
                onDelete = { confirmClip = open.id }, onPlayVideo = { v -> watch = v.key }, onBack = { info = null }, onQueue = { queueOpen = true })
        } else Column(Modifier.fillMaxSize()) {
            // the search, or while choosing clips how many are chosen
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp)) {
                if (selecting) SelectTop(chosenIds.size, onClose = { selecting = false; selected = emptyList() },
                    onAll = { selected = lines.filterIsInstance<Line.Row>().map { it.x.id }.distinct() })
                // with large text or on a narrow phone the hint is one word, so it isn't cut
                else SearchPill(query, { query = it.take(60) }, if (bigText() || with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } < 390.dp) "Search" else "Search clips, notes, tags", onStatus = { searchSays = it },
                    trailing = { RecordingsMenu(settings, canSelect = clipsAll.isNotEmpty()) { selecting = true } })
            }
            // the chips, under the search: Playing and Queue stay put at the left; All clears the others; Starred, Has a video,
            // Has a note, then the tags in use
            val videoN = videoCount()
            val pinned: @Composable () -> Unit = {
                at?.let { a -> PlayingChip(a.name, playingNow?.second ?: !videoPlaying) { goToPlaying(a) } }
                QueueChip(counts.first, counts.second) { queueOpen = true }
            }
            val others: @Composable (Modifier) -> Unit = { m ->
                if (clipsAll.isNotEmpty() || videoN > 0) Row(m.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideosKey(videoN, onVideos)
                    if (clipsAll.isNotEmpty()) {
                    FilterChipM("All", !starred && !hasVideo && !hasNote && tag == null) { starred = false; hasVideo = false; hasNote = false; tag = null }
                    FilterChipM("Starred", starred) { starred = !starred }
                    FilterChipM("Has a video", hasVideo) { hasVideo = !hasVideo }
                    FilterChipM("Has a note", hasNote) { hasNote = !hasNote }
                    if (settings.showTags) tagsInUse.forEach { t -> FilterChipM(tagLabel(t), tag == t) { tag = if (tag == t) null else t } }
                    }
                }
            }
            // with large text the two pinned keys would leave the others no room: a line of their own
            if (bigText()) Column {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { pinned() }
                others(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp))
            } else Row(Modifier.fillMaxWidth().padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pinned()
                others(Modifier.weight(1f))
            }
            val pull = rememberPullToRefreshState()
            PullToRefreshBox(refreshing, ::refresh, Modifier.weight(1f).fillMaxWidth(), state = pull, enabled = !selecting,
                indicator = { PullToRefreshDefaults.Indicator(pull, refreshing, Modifier.align(Alignment.TopCenter), containerColor = T.surfaceHigh, color = T.primary) }) {
            LazyColumn(Modifier.fillMaxSize().testTag("recordingsList")
                .semantics { if (!selecting) customActions = listOf(CustomAccessibilityAction("Refresh") { refresh(); true }) }, state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (undoNow != null || selecting) 88.dp else 24.dp)) {
                item("filters") {
                    // never of no height: a list at its top then keeps this item first, so a line that comes later is seen,
                    // not slid in above the screen; a list scrolled further down keeps its place
                    Column(Modifier.heightIn(min = with(LocalDensity.current) { 1.toDp() }), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        top?.invoke()
                        rescueWords?.let { RescueLine(it, rescuing) }
                        drawing?.let { Text(drawingWords(it), style = Type.small.copy(color = T.text2), modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)) }
                        offer?.let { FoundClipsCard(it, if (all.isEmpty()) null else ({ later = true })) }
                        if (searchSays.isNotEmpty()) Text(searchSays, style = Type.small, modifier = Modifier.padding(start = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
                        // videos others asked for: one slim line, opening today's card
                        if (requests.isNotEmpty() && controller) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClickLabel = "Look") { requestsOpen = true }.padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Outlined.Movie, null, tint = T.warning, modifier = Modifier.size(20.dp))
                            Text((if (requests.size == 1) "1 video asked for" else "${requests.size} videos asked for"), style = Type.body.copy(color = T.text),
                                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
                            Text("Look", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary))
                        }
                        // all the work, in one line; why the PC holds its videos while it does
                        queueLine?.let { (words, videos) ->
                            QueueLine(words, if (!videos || !boothOn) null else if (pcApp?.waitsForStream == true) "OBS is streaming" else pcAppWords(pcApp)) { queueOpen = true }
                        }
                    }
                }
                if (sessions.isEmpty() && loose.isEmpty()) item("empty") {
                    // never "no recordings" for a list that couldn't be read
                    if (rescuing) Unit
                    else if (rescue.needed || rescue.listBad) EmptyNote("Your recordings list couldn't be read",
                        if (soundHere) "The sound files are still on this phone." else "No sound files were found on this phone.",
                        "Try again") { RescueRun.retry() }
                    else if (offer == null) EmptyNote("No recordings yet", "Recordings OBS makes while this phone is connected show up here, with the clips marked in them. " +
                        "Tap Start clip on Monitor to mark one.", "Go to Monitor", onMonitor)
                }
                lines.forEachIndexed { at, line ->
                    when (line) {
                        is Line.DayHead -> item(line.key) { DayHeading(fullDate(line.at), dayLine(line.at, line.sessions, line.clips, now = today), first = at == 0) }
                        is Line.RingFoot -> item(line.key) { RingFoot(line.hue) }
                        is Line.Gap -> item(line.key) { Spacer(Modifier.height(RING_GAP)) }
                        is Line.Loose -> item(line.key) { RingHead(line.hue) { CardHead(null, line.hue, "No recording", looseFacts(line.clips.size), false, null) } }
                        // a search's card: tapping a session's header clears the filter and opens it
                        is Line.Match -> item(line.key) {
                            val s = line.s
                            val facts = if (s == null) looseFacts(line.shown, line.of) else matchFacts(s.lengthMs, s.live, line.shown, line.of, line.videos)
                            RingHead(line.hue) {
                                CardHead(s?.at, line.hue, if (s == null) "No recording" else facts, facts.takeIf { s == null },
                                    s != null && dateKey(s.at) != line.boxKey,
                                    if (s != null) ({ clearFilter(); setOpen(s.id, true); goTo = s.id to null }) else null)
                            }
                        }
                        is Line.Foot -> item(line.key) {}
                        is Line.Count -> item(line.key) {
                            Column(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (line.shown == 0) Text("No clips match", style = Type.lead.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium))
                                Text("${line.shown} of ${line.total} clips", style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"),
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                Text("Clear search and filters", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
                                    modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { clearFilter() }.padding(horizontal = 12.dp, vertical = 13.dp))
                            }
                        }
                        is Line.Head -> stickyHeader(line.key) {
                            val s = line.s
                            val videos = s.clips.count { x -> x.videoKey?.let { it in phoneVideos } == true }
                            val going = s.kept?.takeIf { s.files.isNotEmpty() }?.let { rememberSwapLine(it) }?.takeIf { !line.open && (it.progress != null || it.wrong) }
                            val exception = when {
                                s.kept != null && s.live -> (if (s.files.any { it.file == status.file && status.recActive }) "Recording now" else "Live now") to T.negative
                                going != null -> going.words to if (going.wrong) T.warning else T.text2
                                s.obs != null -> obsView(s.obs, jobs[s.obs.file], syncs[s.obs.file], syncPaused, connected, s.obs.file in savedHere, 0)
                                    .takeIf { s.obs.live || it.action == ObsAction.STOP || it.action == ObsAction.RETRY }?.let { it.line to if (s.obs.live) T.negative else it.lineColor }
                                // a kept session with clips stays until it is deleted: its line says where its sound is
                                s.clips.isNotEmpty() || s.files.isNotEmpty() -> keptSoundWords(s) to T.text2
                                else -> keptUntilWords(s.at, settings.keepDays) to T.warning
                            }
                            // stuck at the top with its date's heading gone: it says the date itself
                            val stuck by remember(line.key) {
                                derivedStateOf {
                                    val seen = listState.layoutInfo.visibleItemsInfo
                                    seen.firstOrNull { it.key == line.key }?.let { it.offset <= 0 } == true && seen.none { it.key == "day-" + line.boxKey && it.offset >= 0 }
                                }
                            }
                            RingHead(line.hue, Modifier.onSizeChanged { headPx = maxOf(headPx, it.height) }) {
                                val lit by animateColorAsState(if (flash == "head-${s.id}") T.primary.copy(alpha = 0.26f) else Color.Transparent, label = "flash")
                                val ring by animateColorAsState(if (flash == "head-${s.id}") T.primary else Color.Transparent, label = "ring")
                                Box(Modifier.testTag(if (flash == "head-${s.id}") "flashing" else "head-${s.id}").background(lit).border(2.dp, ring, RoundedCornerShape(12.dp))) {
                                    // a folded card says when the PC's clip list is behind (the open one has its line)
                                    val behind = !line.open && s.files.map { f ->
                                        (s.clips.any { it.file == f.file } || f.file in sentLists) && rememberListState(f.file).kind == ListKind.CHANGED }.any { it }
                                    SessionHead(s.at, line.hue, stuck || dateKey(s.at) != line.boxKey, s.title, sessionFacts(s.lengthMs, s.live, s.clips.size, videos) + if (s.dateGuessed) " · date is a guess" else "", exception, s.files.joinToString(" · ") { it.baseName }.ifEmpty { null }, line.open,
                                        mark = if (behind) "The PC has an older list" else null,
                                        onToggle = { toggleSession(s, line.open) },
                                        onMore = { if (s.obs != null) sheetObs = s.obs.file else keptMenu = s.id })
                                }
                            }
                        }
                        is Line.Strip -> item(line.key) {
                            val s = line.s
                            val len = s.lengthMs.coerceAtLeast(1)
                            val peaks = rememberSessionPeaks(s, all, s.obs?.file in savedHere)
                            val words = sessionWaveWords(s, peaks)
                            BoxPart(line.hue) { CardPart(ends = true) { FoldedStrip(peaks,
                                shares(s.clips.mapNotNull { s.place(it) }, len), s.title, len, s.kept?.let(::swappedStretches).orEmpty(), words) { setOpen(s.id, true) } } }
                        }
                        is Line.Sound -> item(line.key) {
                            val s = line.s
                            s.files.forEach { o -> LaunchedEffect(o.file) { Booth.load(o.file) } }
                            val key = soundKey(s)
                            val playing = playingKey == key
                            val sound = if (s.obs != null && s.obs.file in ownHere) SessionSound(here = true)
                                else if (s.obs != null) sessionSound(s.obs, obsView(s.obs, jobs[s.obs.file], syncs[s.obs.file], syncPaused, connected, s.obs.file in savedHere, 0))
                                else SessionSound(here = s.kept?.segments?.isNotEmpty() == true, line = if (s.live) "" else "No sound was saved for this session")
                            val clips = s.clips.filter { s.place(it) != null }
                            val tone = DayTones.of(line.hue)
                            val peaks = rememberSessionPeaks(s, all, s.obs?.file in savedHere)
                            val words = sessionWaveWords(s, peaks)
                            BoxPart(line.hue) { CardPart { OpenSound(peaks, s.lengthMs, clips.map { s.place(it)!! }, clips.map { it.n },
                                headMs = if (playing) playbackNow.value.posMs else keptAt[s.id], playing = playing, sound = sound, said = said?.takeIf { it.first == s.id }?.second,
                                onSeek = { ms ->
                                    when {
                                        !sound.here -> said = s.id to (if (s.obs == null) "No sound was saved for this session." else noSoundWords(sound))
                                        s.obs != null -> ListDo.playObs(s.obs.file, ms)
                                        else -> { keptAt[s.id] = ms; ListDo.playKept(s.kept!!, s.lengthMs, ms) }
                                    }
                                },
                                onNumber = { i ->
                                    val x = clips.getOrNull(i) ?: return@OpenSound
                                    val row = lines.indexOfFirst { it is Line.Row && it.x.id == x.id }
                                    if (row >= 0) scope.launch { listState.animateScrollToItem(row + LIST_FIRST, -headPx) }
                                    flash = x.id
                                },
                                onPlay = {
                                    when {
                                        playing -> { if (s.obs == null) keptAt[s.id] = playbackNow.value.posMs; ListDo.stop() }
                                        s.obs != null -> ListDo.playObs(s.obs.file, 0)
                                        else -> { val from = keptAt[s.id] ?: 0L; keptAt[s.id] = from; ListDo.playKept(s.kept!!, s.lengthMs, from) }
                                    }
                                }, tone = tone, obs = s.kept?.let(::swappedStretches).orEmpty(), words = words) } }
                        }
                        is Line.SyncLine -> item(line.key) {
                            val r = line.s.kept!!
                            val words = rememberSwapLine(r)
                            BoxPart(line.hue) { CardPart { words?.let { SwapRow(it) { act -> swapDo(r, act) } } } }
                        }
                        is Line.SendLine -> item(line.key) { BoxPart(line.hue) { CardPart {
                            SendLine(line.files) { openLists(line.s.id, line.files) } } } }
                        is Line.NoClips -> item(line.key) {
                            val s = line.s
                            val k = s.kept
                            BoxPart(line.hue) { CardPart(ends = true) {
                                NoClips(kept = k != null, hasSound = k?.segments?.isNotEmpty() == true, keptLine = null) {
                                    if (k != null) makeClipFromSound(k, s.lengthMs, keptAt[s.id] ?: if (playingKey == soundKey(s)) playbackNow.value.posMs else null)
                                }
                            } }
                        }
                        is Line.OnlyController -> item(line.key) {
                            BoxPart(line.hue) { CardPart(ends = true) { Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                                Icon(Icons.Outlined.Lock, null, tint = T.text2, modifier = Modifier.size(16.dp))
                                Text("Only the controller can get video from the PC", style = Type.body.copy(fontSize = 14.sp, color = T.text2))
                            } } }
                        }
                        // an open session ends here: its header stops sticking and slides away
                        is Line.End -> stickyHeader(line.key) { Spacer(Modifier.fillMaxWidth().height(0.dp)) }
                        is Line.Row -> item(line.key) {
                            val x = line.x
                            val k = clipKey(x.r, x.c)
                            val (card, video) = rememberRowCard(x)
                            val tone = DayTones.of(line.hue)
                            val ends = lines.getOrNull(at + 1) is Line.Foot
                            val row: @Composable () -> Unit = {
                                CardPart(sides = 0.dp, ends = ends) { ClipLine(x, card, video, playing = playingKey == k, loading = loading == k, flashing = flash == x.id, query = query,
                                    tags = settings.showTags, selecting = selecting, selected = x.id in selected, tone = tone, last = line.last,
                                    onThumb = { if (video != null) watch = video.key else playSound(x) },
                                    onOpen = { info = x.id }, onSelect = { toggleSelect(x) }, onButton = { act(x, card?.act) }, onMore = { menuFor = x.id }) }
                            }
                            // swipe right to star it, left to delete it (with Undo); not while choosing. The corners cut the swipe's ground too
                            BoxPart(line.hue) {
                                Box(Modifier.cardEnd(ends)) {
                                    if (selecting) row() else SwipeClip(k, x.c.favourite, onStar = { ClipStore.updateClip(x.r.file, x.c.copy(favourite = !x.c.favourite)) },
                                        onDelete = { confirmClip = x.id }) { row() }
                                }
                            }
                        }
                    }
                }
            }
            }
        }

        // the chosen clips' keys, or Undo, along the foot so nothing in the list moves
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            undoNow?.let { (text, action) ->
                Row(Modifier.padding(horizontal = 8.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(T.inverseSurface)
                    .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(text, style = Type.body.copy(color = T.inverseOnSurface, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                    Text("Undo", style = Type.body.copy(color = T.inversePrimary, fontWeight = FontWeight.Bold),
                        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { action(); endUndo() }
                            .padding(horizontal = 14.dp).wrapContentHeight())
                }
            }
            if (selecting && info == null) {
                val chosen = chosenIds.mapNotNull { find(it) }
                Box(Modifier.fillMaxWidth().background(T.surface).testTag("selectBar")) {
                    ToolRow(fit = true) {
                        ToolKey("Star", Icons.Outlined.StarBorder, enabled = chosen.isNotEmpty()) {
                            val on = starAll(chosen.map { it.c })
                            chosen.forEach { ClipStore.updateClip(it.r.file, it.c.copy(favourite = on)) }
                            Director.toast(if (on) "Starred" else "Star taken off")
                        }
                        ToolKey("Tag", Icons.AutoMirrored.Outlined.Label, enabled = chosen.isNotEmpty()) { tagging = true }
                        ToolKey(if (Busy.now.collectAsState().value.contains("share:many")) "Preparing…" else "Share", Icons.Outlined.Share, enabled = chosen.isNotEmpty()) {
                            // one clip goes with its note, as anywhere; several go as they are
                            if (chosen.size == 1) ShareAsk.open(chosen[0].r, chosen[0].c)
                            else Busy.launch(scope, "share:many") { shareClipsAudio(context, chosen.map { it.r to it.c }) }
                        }
                        ToolKey("Delete", Icons.Outlined.Delete, negative = true, enabled = chosen.isNotEmpty()) { confirmMany = true }
                    }
                }
            }
        }
    }

    // a clip's ⋮: everything the four buttons each clip had before could do, and more
    find(menuFor)?.let { x ->
        val (card, video) = rememberRowCard(x)
        MenuSheet(clipTitle(x.r, x.c), clipLength(x.c.keptMs) + " · " + x.clock,
            onDismiss = { menuFor = null }) { done ->
            MenuRow(if (video != null) Icons.Outlined.Headphones else Icons.Outlined.PlayArrow, "Play audio") { done(); playSound(x) }
            if (video != null) MenuRow(Icons.Outlined.PlayArrow, "Play video") { done(); watch = video.key }
            MenuRow(Icons.Outlined.Edit, "Edit note") { done(); NoteAsk.open(x.r.file, x.c.id) }
            MenuRow(Icons.Outlined.ContentCut, "Edit audio") { done(); ClipEditing.open(x.r, x.c) }
            MenuRow(Icons.Outlined.Movie, "Clip Studio") { done(); ClipStudioing.open(x.r, x.c) }
            // already asked for: the menu opens the queue instead of offering it again
            if (card?.step == VideoStep.WAITING || card?.step == VideoStep.EXTRACTING) {
                MenuRow(Icons.Outlined.Schedule, "In the queue") { done(); queueOpen = true }
                // and, for the controller, the download asked for ahead of time
                val later = if (card.act == VideoAct.WHEN_READY) card.buttonName.orEmpty() else null
                if (later != null) MenuRow(Icons.Outlined.FileDownload, later) { done(); phoneFor = x.id }
            } else if (card?.act != null) MenuRow(when (card.act) { VideoAct.DOWNLOAD -> Icons.Outlined.FileDownload; VideoAct.UPDATE -> Icons.Outlined.WarningAmber; VideoAct.QUEUE -> Icons.Outlined.Schedule; else -> Icons.Outlined.Laptop },
                card.buttonName ?: card.button.orEmpty()) { done(); act(x, card.act) }
            if (card?.again == true) MenuRow(Icons.Outlined.Laptop, "Extract video again") { done(); extract(x) }
            MenuRow(Icons.Outlined.Share, "Share") { done(); share(x) }
            MenuRow(Icons.Outlined.Info, "Clip info") { done(); info = x.id }
            if (video != null) MenuRow(Icons.Outlined.Delete, "Delete video", danger = true) { done(); deleteVideo = video.key }
            MenuRow(Icons.Outlined.Delete, "Delete clip", danger = true) { done(); confirmClip = x.id }
        }
    } ?: menuFor?.let { LaunchedEffect(it) { menuFor = null } }
    find(downloadAsk)?.let { x ->
        val job = videoFile(x.r, x.c, phoneVideos.keys, jobsNow)?.let { f -> Booth.latestVideos(f, jobsNow)[x.c.id] }
        val listed by Booth.listed.collectAsState()
        LaunchedEffect(x.id, info, listed, job?.done) {
            when {
                info != x.id -> downloadAsk = null
                job?.done == true -> { phoneFor = x.id; downloadAsk = null }
                // the PC's list is here and has no finished video of it
                listed -> downloadAsk = null
                // the list is on its way: a moment, no more
                else -> { delay(15_000); downloadAsk = null }
            }
        }
    }
    fun mine(j: dev.sharptalons.obsdirector.core.VideoJob) = clipsAll.firstOrNull { it.file == j.file && it.c.id == j.clipId }
    // Download when ready, asked from the queue: also for a clip this phone only knows from the PC's list
    askLater?.let { (file, clipId) ->
        // one still to come, or one that is ready and had no room
        val job = (dev.sharptalons.obsdirector.core.VideoQueue.inOrder(jobsNow) + jobsNow.filter { it.done }.sortedByDescending { it.created })
            .firstOrNull { it.file == file && it.clipId == clipId && it.kind.isEmpty() }
        val x = clipsAll.firstOrNull { it.file == file && it.c.id == clipId }
        val listed = boothLists[file]?.firstOrNull { it.id == clipId }
        val length = x?.inFile?.keptMs ?: listed?.keptMs ?: 0L
        val title = x?.let { clipTitle(it.r, it.c) } ?: listed?.name ?: job?.title.orEmpty()
        if (job == null) LaunchedEffect(file, clipId) { askLater = null }
        else DownloadSheet(file, clipId, job, title, title, length) { askLater = null }
    }
    find(phoneFor)?.let { x ->
        val jobsHere = Booth.jobs.collectAsState().value
        val file = videoFile(x.r, x.c, phoneVideos.keys, jobsHere)
        val job = file?.let { f -> Booth.latestVideos(f, jobsHere)[x.c.id] }
        // still on the PC's queue, the same question is asked for when it is ready
        if (file == null || job == null) LaunchedEffect(x.id) { phoneFor = null }
        else DownloadSheet(file, x.c.id, job, "Clip ${x.n} · " + x.c.label.ifBlank { clipTitle(x.r, x.c) }, clipTitle(x.r, x.c), x.inFile?.keptMs ?: x.c.keptMs) { phoneFor = null }
    }
    watch?.let { key ->
        val v = phoneVideos[key]
        val x = clipsAll.firstOrNull { it.videoKey == key }
        if (v == null || x == null) LaunchedEffect(key) { watch = null }
        else VideoPlayer(v, top = (if (x.n > 0) "Clip ${x.n} · " else "") + sessionDateWords(sessionStart(x.r, x.c)), title = clipTitle(x.r, x.c),
            audioFirst = false, r = x.r, c = x.c,
            onEditVideo = { ClipStudioing.open(x.r, x.c) }, onEditAudio = { ClipEditing.open(x.r, x.c) },
            onShare = { ShareAsk.open(x.r, x.c, video = v.path, audio = false) },
            onClose = { watch = null })
    }
    deleteVideo?.let { key ->
        ConfirmDelete(title = "Delete this video?",
            body = "It goes from this phone" + phoneVideos[key]?.savedUri.orEmpty().let { saved ->
                if (saved.isEmpty()) "" else " and from " + dev.sharptalons.obsdirector.core.SavedFiles.wordsFor(context, saved, dev.sharptalons.obsdirector.core.SavedFiles.VIDEOS)
            } + ". The clip stays, and the PC still has the video it extracted.",
            confirmLabel = "Delete video", onConfirm = { PhoneVideos.delete(key) }, onDone = { deleteVideo = null })
    }
    if (requestsOpen) MenuSheet("Videos asked for", "Say yes or no to each", onDismiss = { requestsOpen = false }) { VideoRequestsCard() }
    if (tagging) TagChosenSheet(chosenIds.mapNotNull { find(it) }.map { it.r to it.c }, distinctTags(Tag.entries.map { it.id } + clipsAll.flatMap { it.c.tags })) { tagging = false }
    // and the session's own ⋮: play or save its sound, share it, its clip lists, and take it off the list
    listsFor?.let { id ->
        val s = sessions.firstOrNull { it.id == id }
        val files = s?.let { listFiles(it, sentLists.keys) }.orEmpty()
        if (s == null || files.isEmpty()) LaunchedEffect(id) { listsFor = null }
        else ClipListsSheet(files, sessionDateWords(s.at), onOpen = { listFor = it }) { listsFor = null }
    }
    listFor?.let { file -> ClipListSheet(file, sessionDateWords(sessions.firstOrNull { s -> s.id == file || s.files.any { it.file == file } }?.at ?: System.currentTimeMillis())) { listFor = null } }
    sheetObs?.let { file ->
        val o = obs.firstOrNull { it.file == file }
        if (o == null) LaunchedEffect(file) { sheetObs = null }
        else {
            val v = obsView(o, jobs[o.file], syncs[o.file], syncPaused, connected, o.file in savedHere, sessions.firstOrNull { it.id == file }?.clips?.size ?: 0)
            ObsSheet(o, v, all, listSent = o.file in sentLists, here = o.file in savedHere, own = o.file in ownHere, playing = playingKey == "aac:${o.file}",
                onPlay = { playAac(o.file); sheetObs = null },
                onSave = { SyncManager.want(o.file, true); sheetObs = null },
                onRemove = { sheetObs = null; remove(o.file) },
                onOpenClip = { entry, id -> sheetObs = null; info = "$entry|$id" },
                onClipList = { sheetObs = null; listFor = o.file },
                onDismiss = { sheetObs = null })
        }
    }
    keptMenu?.let { id ->
        val s = sessions.firstOrNull { it.id == id }
        val k = s?.kept
        if (s == null || k == null) LaunchedEffect(id) { keptMenu = null }
        else if (s.files.isNotEmpty()) SessionSheet(s, k, all, playing = playingKey == soundKey(s), saved = savedHere, sent = sentLists.keys,
            onPlay = { val from = keptAt[s.id] ?: 0L; keptAt[s.id] = from; ListDo.playKept(k, s.lengthMs, from) },
            onShare = { Busy.launch(scope, "share:session:${k.file}") { shareSessionSound(context, k, s.lengthMs) } },
            onOpenClip = { entry, clip -> keptMenu = null; info = "$entry|$clip" }, onClipList = { openLists(s.id, it) },
            onMake = { makeClipFromSound(k, s.lengthMs, keptAt[s.id] ?: if (playingKey == soundKey(s)) playbackNow.value.posMs else null) },
            onDelete = { confirmKept = id }, onDismiss = { keptMenu = null })
        else KeptMenu(k, sessionFacts(s.lengthMs, false, s.clips.size, 0) + " · " + (if (s.clips.isEmpty()) keptUntilWords(s.at, settings.keepDays) else keptSoundWords(s)),
            hasSound = k.segments.isNotEmpty(),
            onMake = { makeClipFromSound(k, s.lengthMs, keptAt[s.id] ?: if (playingKey == soundKey(s)) playbackNow.value.posMs else null) },
            onDelete = { confirmKept = id }, onDismiss = { keptMenu = null })
    }
    confirmKept?.let { id ->
        val r = all.firstOrNull { it.file == id }
        if (r == null) LaunchedEffect(id) { confirmKept = null }
        else {
            val files = r.obsFiles()
            ConfirmDeleteClips("this session", r.clips.map { r.file to it.id }, wholeRecordings = files.toSet() + r.file, title = "Delete ${recordingTitle(r)} now?", body = deleteSessionWords(r, files.size), confirmLabel = "Delete",
                onConfirm = {
                    if (playingKey == "session:$id" || files.any { playingKey == "aac:$it" }) ClipPlayer.stop()
                    ClipStore.removeRecording(r.file)
                    // the copies of its recordings' sound go too, unless another session covers the same recording
                    val left = ClipStore.recordings.value.flatMapTo(HashSet()) { it.obsFiles() }
                    files.filter { it !in left }.forEach { Director.removeObs(it) }
                }, onDone = { confirmKept = null })
        }
    }
    // deleting a clip always asks first (from a swipe, its ⋮ or Clip info); Undo still follows
    find(confirmClip)?.let { x ->
        ConfirmDeleteClips("this clip", listOf(x.r.file to x.c.id),
            title = "Delete ${x.c.shortName()}?",
            body = "Its note, tags and sound go from this phone. The OBS recording on the PC isn't touched. You can undo it for a few seconds.",
            confirmLabel = "Delete clip",
            onConfirm = {
                if (playingKey == clipKey(x.r, x.c)) ClipPlayer.stop()
                if (info == x.id) info = null
                // its own sound is held while Undo can bring the clip back
                ClipKeeper.hold(listOf(x.c.ownFile))
                ClipStore.removeClip(x.r.file, x.c.id)
                offer("Clip deleted", listOf(x.c.ownFile)) { ClipStore.addClip(x.r.file, x.c) }
            },
            onDone = { confirmClip = null },
        )
    } ?: confirmClip?.let { LaunchedEffect(it) { confirmClip = null } }
    if (confirmMany) {
        val chosen = chosenIds.mapNotNull { find(it) }
        if (chosen.isEmpty()) LaunchedEffect(Unit) { confirmMany = false } else ConfirmDeleteClips(
            if (chosen.size == 1) "this clip" else "${chosen.size} clips", chosen.map { it.r.file to it.c.id },
            title = if (chosen.size == 1) "Delete 1 clip?" else "Delete ${chosen.size} clips?",
            body = "Their notes, tags and sound go from this phone. The OBS recordings on the PC aren't touched. You can undo it for a few seconds.",
            confirmLabel = if (chosen.size == 1) "Delete clip" else "Delete ${chosen.size} clips",
            onConfirm = {
                val held = chosen.map { it.c.ownFile }
                ClipKeeper.hold(held)
                chosen.forEach { x -> if (playingKey == clipKey(x.r, x.c)) ClipPlayer.stop(); ClipStore.removeClip(x.r.file, x.c.id) }
                selecting = false; selected = emptyList()
                offer(if (chosen.size == 1) "1 clip deleted" else "${chosen.size} clips deleted", held) { chosen.forEach { x -> ClipStore.addClip(x.r.file, x.c) } }
            },
            onDone = { confirmMany = false },
        )
    }
    confirmRemove?.let { file ->
        ConfirmDelete(
            title = "Remove from the list?",
            body = "Its saved sound is deleted from this phone too. The recording stays on the PC, and the clips made during it stay here.",
            confirmLabel = "Remove",
            onConfirm = {
                if (playingKey == "aac:$file") ClipPlayer.stop()
                val asked = soundAsked(syncs[file]?.state)
                Director.removeObs(file)
                offer("Removed from the list") { Director.restoreObs(file); if (asked) SyncManager.want(file, true) }
            },
            onDone = { confirmRemove = null },
        )
    }
}

/** An Undo on offer: its words, what it does, and the clips' own sound files held until it ends. */
private data class Undo(val text: String, val action: () -> Unit, val held: List<String>)

/** The list's first session line: the chips come before it. */
private const val LIST_FIRST = 1

/** Play's place on an open session: Play when its sound is here, else its save state (as its header says). */
private fun sessionSound(o: ObsRecording, v: ObsView) = when (v.action) {
    ObsAction.PLAY -> SessionSound(here = true)
    ObsAction.SAVE, ObsAction.RETRY -> SessionSound(here = false, line = v.line, button = if (v.action == ObsAction.RETRY) "Try again" else "Save to this phone",
        enabled = v.enabled, onButton = { SyncManager.want(o.file, true) })
    ObsAction.STOP -> SessionSound(here = false, line = v.line, progress = v.progress ?: 0f)
    // recording now: the header says so; its sound comes once OBS stops
    ObsAction.NONE -> SessionSound(here = false)
}

private fun noSoundWords(s: SessionSound) = "The sound isn't on this phone" + (if (s.button != null) ". ${s.button} to play it from any moment." else ".")

/** While choosing clips, in the search's place: ✕, "3 selected", Select all. */
@Composable
private fun SelectTop(n: Int, onClose: () -> Unit, onAll: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Stop selecting" },
            contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Close, null, tint = T.text) }
        Text("$n selected", style = Type.lead.copy(fontSize = 20.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        Text("Select all", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onAll).padding(horizontal = 10.dp, vertical = 13.dp))
    }
}

/**
 * Tags for the chosen clips: every tag once, ticked when all of them have it, with a dash when some do. A tap puts it on all of
 * them (or, when all have it, takes it off all); "+ New tag" adds one to all.
 */
internal fun drawingWords(p: dev.sharptalons.obsdirector.core.Waveforms.Progress) = "Drawing waveforms again: ${p.done} of ${p.total}"

/** A quiet card for an empty list: what goes here, how it gets there, and the button that does it. */
/** The one line about a rescue: while it runs, and after it until it is dismissed; null when there is nothing to say. */
internal fun rescueWords(rescue: RescueState, running: Boolean, all: List<Recording>): String? {
    if (running) return "Getting your recordings back…"
    if (rescue.needed || rescue.gotRecordings + rescue.gotClips == 0) return null
    fun some(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"
    val only = all.sumOf { r -> r.clips.count { "sound" in it.guessed } }
    return "Got back ${some(rescue.gotRecordings, "recording")} and ${some(rescue.gotClips, "clip")}." +
        when (only) { 0 -> ""; 1 -> " 1 clip has only its sound."; else -> " $only clips have only their sound." }
}

@Composable
private fun RescueLine(words: String, running: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(18.dp)).background(T.surface).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (running) CircularProgressIndicator(Modifier.size(18.dp), color = T.primary, strokeWidth = 2.dp)
        Text(words, style = Type.body.copy(color = T.text), modifier = Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
        if (!running) Text("OK", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { ClipStore.dismissRescue() }.padding(horizontal = 14.dp, vertical = 13.dp))
    }
}

@Composable
private fun EmptyNote(title: String, body: String, button: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(18.dp)).background(T.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Type.body.copy(fontWeight = FontWeight.Medium))
        Text(body, style = Type.support)
        PagePill(button, bright = true, onClick = onClick)
    }
}

/** Recordings' ⋮ menu, at the end of the search bar: whether tags show, whether each OBS recording's sound comes to this phone by itself, and Select clips. */
/** The way to Videos, first beside the filters, with how many this phone holds. */
@Composable
private fun VideosKey(n: Int, onClick: () -> Unit) {
    Row(Modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.heightIn(min = 32.dp).clip(RoundedCornerShape(8.dp)).background(T.primary).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Outlined.Movie, null, tint = T.onPrimary, modifier = Modifier.size(18.dp))
            Text("Videos $n", style = Type.label.copy(color = T.onPrimary, fontWeight = FontWeight.Bold))
        }
    }
}

@Composable
private fun RecordingsMenu(settings: dev.sharptalons.obsdirector.core.Settings, canSelect: Boolean, onSelect: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (open) T.surfaceHigh else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = "Open") { open = true }
            .semantics { contentDescription = "View options" }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.MoreVert, null, tint = T.text2)
        }
        DropdownMenu(open, { open = false }, containerColor = T.surfaceHigh, shape = RoundedCornerShape(16.dp)) {
            DropdownMenuItem(
                text = { Text("Show tags", style = Type.body) },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Label, null, tint = T.text2) },
                trailingIcon = { DSwitch(settings.showTags, { v -> Prefs.update { it.copy(showTags = v) } }) },
                onClick = { Prefs.update { it.copy(showTags = !it.showTags) } },
                modifier = Modifier.toggleable(settings.showTags, role = Role.Switch) { v -> Prefs.update { it.copy(showTags = v) } })
            DropdownMenuItem(
                text = { Column { Text("Save sound to this phone", style = Type.body); Text("Every recording, as soon as OBS stops it", style = Type.small) } },
                leadingIcon = { Icon(Icons.Outlined.Sync, null, tint = T.text2) },
                trailingIcon = { DSwitch(settings.syncDefault, { v -> Prefs.update { it.copy(syncDefault = v) } }) },
                onClick = { Prefs.update { it.copy(syncDefault = !it.syncDefault) } },
                modifier = Modifier.toggleable(settings.syncDefault, role = Role.Switch) { v -> Prefs.update { it.copy(syncDefault = v) } })
            if (canSelect) DropdownMenuItem(
                text = { Text("Select clips", style = Type.body) },
                leadingIcon = { Icon(Icons.Outlined.CheckCircle, null, tint = T.text2) },
                onClick = { open = false; onSelect() })
        }
    }
}

/**
 * A clip row that can be swiped: right to star it (or take the star off), and it springs back;
 * left to delete it, with Undo. Screen readers get both as actions on the row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeClip(key: String, starred: Boolean, onStar: () -> Unit, onDelete: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = androidx.compose.material3.rememberSwipeToDismissBoxState()
    val star by rememberUpdatedState(onStar)
    val delete by rememberUpdatedState(onDelete)
    androidx.compose.material3.SwipeToDismissBox(
        state,
        backgroundContent = {
            val dir = state.dismissDirection
            val starSide = dir == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
            val deleteSide = dir == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart
            Row(Modifier.fillMaxSize().background(when { starSide -> Tints.amber.bg; deleteSide -> T.errorContainer; else -> T.surface }).padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (deleteSide) Arrangement.End else Arrangement.Start) {
                if (starSide) {
                    Icon(if (starred) Icons.Outlined.StarBorder else Icons.Outlined.Star, null, tint = Tints.amber.ink)
                    Text(if (starred) "  Take the star off" else "  Star", style = Type.row.copy(fontWeight = FontWeight.SemiBold, color = Tints.amber.ink))
                }
                if (deleteSide) {
                    Text("Delete  ", style = Type.row.copy(fontWeight = FontWeight.SemiBold, color = T.onErrorContainer))
                    Icon(Icons.Outlined.Delete, null, tint = T.onErrorContainer)
                }
            }
        },
        modifier = Modifier.semantics {
            customActions = listOf(
                androidx.compose.ui.semantics.CustomAccessibilityAction(if (starred) "Take the star off" else "Star") { star(); true },
                androidx.compose.ui.semantics.CustomAccessibilityAction("Delete") { delete(); true },
            )
        },
        onDismiss = { value ->
            when (value) {
                androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd -> { Feedback.detent(); star(); scope.launch { state.reset() } }
                androidx.compose.material3.SwipeToDismissBoxValue.EndToStart -> { delete(); scope.launch { state.reset() } }
                else -> {}
            }
        },
    ) { content() }
}

/** A small pill that filters or marks: Material You's filter chip, on when chosen. */
@Composable
private fun TagPill(label: String, on: Boolean, icon: ImageVector? = null, onClick: () -> Unit) = FilterChipM(label, on, icon, onClick)

private enum class ObsAction { PLAY, SAVE, STOP, RETRY, NONE }

/** What an OBS recording's row shows: its one button, a line saying where its sound is, and how far a save has got. */
private data class ObsView(val action: ObsAction, val line: String, val lineColor: Color, val progress: Float? = null, val enabled: Boolean = true)

private fun obsView(o: ObsRecording, job: Director.AacJob?, sync: dev.sharptalons.obsdirector.core.ObsRecordingSync?, paused: String?,
                    connected: Boolean, hasAac: Boolean, clips: Int): ObsView {
    val st = sync?.state ?: "none"
    val tail = if (clips > 0) " · " + clipsText(clips) else ""
    return when {
        o.live -> ObsView(ObsAction.NONE, (if (st != "none") "Recording now · saves here when it stops" else "Recording now") + tail, Tints.rec.ink, enabled = false)
        job != null -> {
            val total = if (job.stage == "converting") job.percent * 0.2f else 20f + job.percent * 0.8f
            ObsView(ObsAction.STOP, "Saving ${total.toInt()}%", Tints.blue.ink, progress = total / 100f)
        }
        st == "fetching" || st == "verifying" || st == "wanted" || st == "waiting_pc" -> {
            val pct = if ((sync?.bytesTotal ?: 0) > 0) sync!!.bytesDone.toFloat() / sync.bytesTotal else 0f
            val line = when {
                st == "verifying" -> "Checking the copy…"
                st == "waiting_pc" || sync?.token.isNullOrEmpty() -> "Waiting for the PC"
                !connected -> "Saves when the PC is back"
                paused == "listening" -> "Paused while you listen"
                paused == "dropout" -> "Paused for the live sound"
                else -> "Saving ${(pct * 100).toInt()}%"
            }
            ObsView(ObsAction.STOP, line, Tints.blue.ink, progress = pct)
        }
        hasAac -> ObsView(ObsAction.PLAY, "On this phone" + tail, Tints.ok.ink)
        st == "failed" || st == "gone_on_pc" -> ObsView(ObsAction.RETRY,
            (if (st == "gone_on_pc") "The PC no longer has its sound" else "Didn't save · tap to try again") + tail, Tints.amber.ink, enabled = connected)
        else -> ObsView(ObsAction.SAVE, (if (connected) "On the PC" else "On the PC · connect to save") + tail, T.text2, enabled = connected)
    }
}

/** A sheet's one main action: a 64 dp primary button with 20 dp corners. */
@Composable
internal fun SheetMainButton(label: String, icon: ImageVector, enabled: Boolean = true, working: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(20.dp)).background(if (enabled) T.primary else T.raised)
        .clickable(enabled = enabled && !working, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (working) CircularProgressIndicator(Modifier.size(24.dp), color = T.onPrimary, strokeWidth = 2.5.dp)
        else Icon(icon, null, tint = if (enabled) T.onPrimary else T.muted, modifier = Modifier.size(26.dp))
        Text(label, style = Type.body.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) T.onPrimary else T.muted),
            modifier = Modifier.padding(start = 8.dp))
    }
}

/** Everything about an OBS recording: play or save it, share it, its clip lists for the editor, and Remove from list. */
/**
 * The whole OBS recording as a strip, each clip marked where it falls (in the recording's own
 * times), with the length along the bottom. A tap on a mark opens that clip's sheet.
 */
@Composable
internal fun ObsTimeline(o: ObsRecording, clips: List<dev.sharptalons.obsdirector.core.Clip>, all: List<Recording>, onOpenClip: (String, String) -> Unit, what: String = "recording") {
    val total = maxOf(1L, o.durationMs, clips.maxOf { it.endMs })
    val covered = clips.sumOf { it.endMs - it.startMs }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val title: @Composable (Modifier) -> Unit = { m -> Text("Clips in this $what", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = m.semantics { heading() }) }
        val sum: @Composable () -> Unit = { Text(clipsText(clips.size) + " · " + clipLength(covered) + " clipped", style = Type.meta.copy(color = T.text2)) }
        // with large text the two go one under the other, so neither is squeezed
        if (bigText()) Column { title(Modifier); sum() } else Row(verticalAlignment = Alignment.CenterVertically) { title(Modifier.weight(1f)); sum() }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(T.surfaceHigh)
            .semantics { contentDescription = "Where the clips fall in the $what" }) {
            val w = maxWidth
            clips.forEach { c ->
                val owner = all.firstOrNull { r -> r.clips.any { it.id == c.id } }
                val full = owner?.clips?.firstOrNull { it.id == c.id } ?: c
                val x = w * (c.startMs.toFloat() / total)
                val width = maxOf(6.dp, w * ((c.endMs - c.startMs).toFloat() / total))
                // a narrow mark still gets a finger-sized target: the touch area is wider than the mark
                Box(Modifier.offset(x = (x - 10.dp).coerceAtLeast(0.dp)).width(width + 20.dp).fillMaxHeight()
                    .clickable(enabled = owner != null, role = Role.Button) { owner?.let { onOpenClip(it.file, c.id) } }
                    .semantics { contentDescription = full.shortName() + ", at " + clipLength(c.startMs) + " into the $what, " + clipLength(c.endMs - c.startMs) + " long" },
                    contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.padding(start = if (x < 10.dp) x else 10.dp).width(width).padding(vertical = 8.dp).fillMaxHeight()
                        .clip(RoundedCornerShape(6.dp)).background(T.primary))
                }
            }
        }
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            Text("0:00", style = Type.meta.copy(color = T.muted, fontFeatureSettings = "tnum"))
            Spacer(Modifier.weight(1f))
            Text(clipLength(total / 2), style = Type.meta.copy(color = T.muted, fontFeatureSettings = "tnum"))
            Spacer(Modifier.weight(1f))
            Text(clipLength(total), style = Type.meta.copy(color = T.muted, fontFeatureSettings = "tnum"))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ObsSheet(o: ObsRecording, v: ObsView, all: List<Recording>, listSent: Boolean, here: Boolean, own: Boolean, playing: Boolean, onPlay: () -> Unit, onSave: () -> Unit, onRemove: () -> Unit,
                     onOpenClip: (String, String) -> Unit, onClipList: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    // the clips (or their parts) inside this recording, from every session that overlaps it
    val view = Recording(file = o.file, startedAt = o.startedAt, clips = all.flatMap { it.forObsFile(o.file).clips }.sortedBy { it.startMs })
    // whether its sound is on this phone comes from the list's one look at the disk; the size is read once, off the main thread
    val size by androidx.compose.runtime.produceState(0L, o.file, here) {
        value = if (!here) 0L else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Director.aacFile(o.file).length() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // the recording: a cookie toned by where its sound is, its name, when, how long and its clips
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                val tone = when { o.live -> Tint(T.errorContainer, T.onErrorContainer); here -> Tint(T.primaryContainer, T.onPrimaryContainer)
                    else -> Tint(T.secondaryContainer, T.onSecondaryContainer) }
                Box(Modifier.size(72.dp).clip(CookieShape(10, 0.05f)).background(tone.bg), contentAlignment = Alignment.Center) {
                    Icon(if (o.live) Icons.Outlined.FiberManualRecord else Icons.Outlined.GraphicEq, null, tint = tone.ink, modifier = Modifier.size(32.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(o.baseName, style = Type.display.copy(fontSize = 22.sp, lineHeight = 28.sp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() })
                    Text(whenText(o.startedAt) + " · " + Director.len(o.durationMs) + " · " + clipsText(view.clips.size), style = Type.meta.copy(color = T.text2))
                }
            }
            // its clips on the whole recording, so what's covered shows at a glance; a tap opens one
            if (view.clips.isNotEmpty()) ObsTimeline(o, view.clips, all, onOpenClip)
            // name the clips in one go: the note sheet opens on the first without a note, and its foot moves through the rest
            val bare = view.clips.filter { it.note.isBlank() }
            if (bare.isNotEmpty()) MenuRow(Icons.Outlined.Edit, if (bare.size == 1) "Add a note to the clip without one" else "Add notes to the ${bare.size} clips without one") {
                all.firstOrNull { r -> r.clips.any { it.id == bare.first().id } }?.let { r -> onDismiss(); NoteAsk.open(r.file, bare.first().id) }
            }
            // the booth list on the PC: everyone's clips of this recording, and their videos
            BoothSection(o.file)
            // where its sound is, in a tinted card
            val tone = when (v.lineColor) { Tints.ok.ink -> Tints.ok; Tints.amber.ink -> Tints.amber; Tints.blue.ink -> Tints.blue; Tints.rec.ink -> Tints.rec
                else -> Tint(T.surfaceHigh, T.text) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tone.bg).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(when { o.live -> Icons.Outlined.FiberManualRecord; here -> Icons.Outlined.Check; v.action == ObsAction.STOP -> Icons.Outlined.FileDownload
                    v.action == ObsAction.RETRY -> Icons.Outlined.Sync; else -> Icons.Outlined.Info }, null, tint = tone.ink, modifier = Modifier.size(20.dp))
                Text(v.line + if (here && size > 0) " · " + mb(size) else "", style = Type.row.copy(color = tone.ink),
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            }
            // the one main action
            // the phone's own sound plays at once; the PC's copy can still be saved, under it
            if (own && v.action != ObsAction.PLAY) {
                SheetMainButton(if (playing) "Playing…" else "Play", Icons.Outlined.PlayArrow, onClick = onPlay)
                if ((v.action == ObsAction.SAVE || v.action == ObsAction.RETRY) && v.enabled)
                    MenuRow(Icons.Outlined.FileDownload, if (v.action == ObsAction.RETRY) "Try again" else "Save to this phone", onClick = onSave)
            } else when (v.action) {
                ObsAction.PLAY -> SheetMainButton(if (playing) "Playing…" else "Play", Icons.Outlined.PlayArrow, onClick = onPlay)
                ObsAction.SAVE, ObsAction.RETRY -> SheetMainButton(if (v.action == ObsAction.RETRY) "Try again" else "Save to this phone", Icons.Outlined.FileDownload,
                    enabled = v.enabled, onClick = onSave)
                else -> {}
            }
            // the rest: a connected button group
            val keys = buildList<Triple<String, ImageVector, () -> Unit>> {
                if (here) add(Triple("Share sound", Icons.Outlined.Share) { shareAac(context, o.file); onDismiss() })
                if (view.clips.isNotEmpty() || listSent) add(Triple("Clip list", Icons.AutoMirrored.Outlined.List, onClipList))
            }
            if (keys.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                keys.forEachIndexed { i, (label, icon, act) ->
                    val first = i == 0; val last = i == keys.lastIndex
                    val shape = RoundedCornerShape(if (first) 24.dp else 8.dp, if (last) 24.dp else 8.dp, if (last) 24.dp else 8.dp, if (first) 24.dp else 8.dp)
                    Row(Modifier.weight(1f).heightIn(min = 56.dp).clip(shape).background(T.secondaryContainer).clickable(role = Role.Button, onClick = act),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        Icon(icon, null, tint = T.onSecondaryContainer, modifier = Modifier.size(20.dp))
                        Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer),
                            modifier = Modifier.padding(start = 8.dp), maxLines = 1)
                    }
                }
            }
            if (!o.live) DangerLink("Remove from list", onRemove)
            Text(if (here) "Removing deletes its sound from this phone. The recording itself stays on the PC."
                else "The recording itself stays on the PC.", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** A quiet, full-width red text button, for deleting. */
@Composable
fun DangerLink(text: String, onClick: () -> Unit) {
    Text(text, style = Type.body.copy(color = Tints.rec.ink, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick).wrapContentHeight())
}

