package dev.sharptalons.obsdirector.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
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
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.SyncManager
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
    return dayText(at)?.let { "$it, $time" } ?: (SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(c.time) + ", $time")
}

/** "Today", "Yesterday", or null for an older day. */
private fun dayText(at: Long): String? {
    val c = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance()
    if (c.get(Calendar.YEAR) == today.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) return "Today"
    today.add(Calendar.DAY_OF_YEAR, -1)
    if (c.get(Calendar.YEAR) == today.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) return "Yesterday"
    return null
}

/** "Today", "Yesterday", "Sunday 20 Dec", and with the year when it isn't this year's: "Sunday 21 Dec 2025". */
internal fun recordingDay(at: Long): String = dayText(at) ?: run {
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
 * When [ms] of an entry's own time happened: the time of day for a session ("19:14:05"), the
 * recording's time for an entry from before 0.9.0 ("00:12:00").
 */
fun clockAt(r: Recording, ms: Long): String =
    if (r.session) SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(r.startedAt + ms)) else Director.tc(ms)

/** A clip's name: "2026-11-28 19-02-11 clip 2 – Choir intro"; older clips go by their note or time. */
/** A clip as the screen names it: "Clip 7 – Drum fill". The OBS file's stamped name is only for exported files. */
fun clipTitle(r: Recording, c: Clip): String = if (c.number > 0) c.shortName() else c.note.ifBlank { "Clip at ${clockAt(r, c.startMs)}" }

internal fun clipMeta(r: Recording, c: Clip) = "${clipLength(c.keptMs)} · ${clockAt(r, c.startMs)}" +
    (if (c.skips.isNotEmpty()) " · ${c.cleanSkips().size} cut out" else "") + if (c.recovered) " · saved after the app closed" else ""

private fun mb(bytes: Long) = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / 1073741824.0)
    bytes >= 10 shl 20 -> "${bytes shr 20} MB"
    else -> "%.1f MB".format(bytes / 1048576.0)
}

/** What stays while the app runs: the sessions folded away on Recordings (every session starts open, as before). */
internal object RecordingsMemory {
    val folded = mutableStateOf(setOf<String>())
}

/** What another page asks Recordings to show when it opens (Files › Videos: only clips with a video on this phone). */
object RecordingsAsk { @Volatile var hasVideo = false }

/**
 * Recordings (0.30, picture 17): ONE list. A search pill (with its mic and ⋮) and a row of chips above, then by day, newest
 * first, each session: its header (which sticks under the search while its rows scroll), its real sound, and when open its Play,
 * its clip list line and its clips as numbered rows. Clips no OBS recording holds and kept sessions keep their place by date.
 * A search or any chip but All gives a flat list of matching rows. Tapping a row opens Clip info over the list; Back comes back to
 * the same place. Holding a row starts choosing clips: Star, Tag, Share, Delete. [focus] ("obs file" or "file|clip id") opens that
 * session at the top of the list and flashes the clip; [onMonitor] goes to Monitor from the empty list.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecordingsScreen(modifier: Modifier, top: (@Composable () -> Unit)?, focus: String? = null, onMonitor: () -> Unit = {}) {
    val all by ClipStore.recordings.collectAsState()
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
    var keptMenu by rememberSaveable { mutableStateOf<String?>(null) }
    var menuFor by rememberSaveable { mutableStateOf<String?>(null) }
    var shareFor by rememberSaveable { mutableStateOf<String?>(null) }
    var extractFor by rememberSaveable { mutableStateOf<String?>(null) }
    var phoneFor by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteVideo by rememberSaveable { mutableStateOf<String?>(null) }
    var watch by remember { mutableStateOf<String?>(null) } // a video's key: it opens in the app's player
    var confirmClip by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmMany by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmKept by rememberSaveable { mutableStateOf<String?>(null) }
    var requestsOpen by rememberSaveable { mutableStateOf(false) }
    // finding clips again once there are weeks of them: words, Starred, Has a video, Has a note, one tag
    var query by rememberSaveable { mutableStateOf("") }
    var starred by rememberSaveable { mutableStateOf(false) }
    var hasVideo by rememberSaveable { mutableStateOf(false) }
    // Files › Videos asks for the "Has a video" chip on the way in
    if (RecordingsAsk.hasVideo) { RecordingsAsk.hasVideo = false; hasVideo = true }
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
    var headPx by remember { mutableIntStateOf(0) }

    val filter = ListFilter(query, starred, hasVideo, hasNote, tag)
    val obs = remember(all, status, link, settings.hiddenObs) { Director.obsRecordings(all, status) }
    val booth = remember(boothLists) { boothLists.mapValues { (_, l) -> l.associate { it.id to OnList(it.n, it.by) } } }
    val me = settings.deviceName.ifBlank { "This phone" }
    val (sessions, loose) = remember(all, obs, booth, me) { listSessions(all, obs, booth, me) }
    val lines = remember(sessions, loose, folded, filter, phoneVideos, controller) {
        listLines(sessions, loose, { it !in folded }, filter, { x -> x.videoKey?.let { it in phoneVideos } == true }, controller, ::recordingDay)
    }
    // what can be chosen is what the list shows: a row that leaves it (a chip, a search, a fold, deleted) leaves the selection
    val shownIds = remember(lines) { lines.filterIsInstance<Line.Row>().map { it.x.id }.toSet() }
    LaunchedEffect(shownIds) { if (selected.any { it !in shownIds }) selected = selected.filter { it in shownIds } }
    val chosenIds = selected.filter { it in shownIds }
    val clipsAll = remember(sessions, loose) { sessions.flatMap { it.clips } + loose }
    val tagsInUse = remember(clipsAll) { distinctTags(clipsAll.flatMap { it.c.tags }).sortedBy { tagLabel(it).lowercase() } }
    // which recordings' sound is on this phone: looked up on disk off the main thread, when the list or a job changes, never while drawing a row
    val savedHere by produceState(emptySet<String>(), obs.map { it.file }, jobs, syncs) {
        value = withContext(Dispatchers.IO) { obs.filter { Director.aacFile(it.file).exists() }.map { it.file }.toSet() }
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
    fun playSound(x: ListClip) { val k = clipKey(x.r, x.c); if (playingKey == k) ClipPlayer.stop() else playClip(x.r, x.c, k) }
    fun share(x: ListClip) {
        if (x.videoKey?.let { phoneVideos[it] } != null) shareFor = x.id
        else Busy.launch(scope, "share:" + clipKey(x.r, x.c)) { shareClipAudio(context, x.r, x.c) }
    }
    // what a video button does, the same from the row, its ⋮ and Clip info's card
    fun act(x: ListClip, a: VideoAct?) = when (a) {
        VideoAct.DOWNLOAD -> phoneFor = x.id
        VideoAct.UPDATE -> ClipStudioing.fix(x.r, x.c)
        null -> {}
        else -> extractFor = x.id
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
        val f = focus?.substringBefore('#')?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val file = f.substringBefore('|'); val clip = f.substringAfter('|', "").ifBlank { null }
        val s = sessions.firstOrNull { it.id == file } ?: sessions.firstOrNull { s -> s.clips.any { it.r.file == file && (clip == null || it.c.id == clip) } }
            ?: all.firstOrNull { it.file == file }?.obsFiles()?.firstNotNullOfOrNull { o -> sessions.firstOrNull { it.id == o } }
        if (s == null) return@LaunchedEffect
        clearFilter(); info = null; selecting = false
        setOpen(s.id, true)
        goTo = s.id to clip?.let { c -> s.clips.firstOrNull { it.c.id == c }?.id }
    }
    // a new search or chip shows its results from the top
    var shownFor by remember { mutableStateOf(filter) }
    LaunchedEffect(filter) { if (filter != shownFor) { shownFor = filter; listState.scrollToItem(0) } }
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
        if (open != null) {
            val k = clipKey(open.r, open.c)
            ClipPage(open.r, open.c, playing = playingKey == k,
                onPlay = { PlayerUi.openWhenPlaying(k); playClip(open.r, open.c, k) },
                onShare = { Busy.launch(scope, "share:$k") { shareClipAudio(context, open.r, open.c) } },
                onDelete = { confirmClip = open.id }, onPlayVideo = { v -> watch = v.key }, onBack = { info = null })
        } else Column(Modifier.fillMaxSize()) {
            // the search, or while choosing clips how many are chosen
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 4.dp)) {
                if (selecting) SelectTop(chosenIds.size, onClose = { selecting = false; selected = emptyList() },
                    onAll = { selected = lines.filterIsInstance<Line.Row>().map { it.x.id }.distinct() })
                // with large text or on a narrow phone the hint is one word, so it isn't cut
                else SearchPill(query, { query = it.take(60) }, if (bigText() || with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } < 390.dp) "Search" else "Search clips, notes, tags", onStatus = { searchSays = it },
                    trailing = { RecordingsMenu(settings, canSelect = clipsAll.isNotEmpty()) { selecting = true } })
            }
            // the chips, under the search: All clears them; Starred, Has a video, Has a note, then the tags in use
            if (clipsAll.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChipM("All", !starred && !hasVideo && !hasNote && tag == null) { starred = false; hasVideo = false; hasNote = false; tag = null }
                FilterChipM("Starred", starred) { starred = !starred }
                FilterChipM("Has a video", hasVideo) { hasVideo = !hasVideo }
                FilterChipM("Has a note", hasNote) { hasNote = !hasNote }
                if (settings.showTags) tagsInUse.forEach { t -> FilterChipM(tagLabel(t), tag == t) { tag = if (tag == t) null else t } }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("recordingsList"), state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (undoNow != null || selecting) 88.dp else 24.dp)) {
                item("filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        top?.invoke()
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
                    }
                }
                if (sessions.isEmpty() && loose.isEmpty()) item("empty") {
                    EmptyNote("No recordings yet", "Recordings OBS makes while this phone is connected show up here, with the clips marked in them. " +
                        "Tap Start clip on Monitor to mark one.", "Go to Monitor", onMonitor)
                }
                lines.forEach { line ->
                    when (line) {
                        is Line.Day -> item(line.key) { DayLabel(line.day) }
                        is Line.Group -> item(line.key) {
                            val s = line.s
                            Text(line.label, style = Type.body.copy(fontWeight = FontWeight.Medium, color = if (s != null) T.text else T.text2),
                                maxLines = if (bigText()) 3 else 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                    .then(if (s != null) Modifier.clickable(role = Role.Button, onClickLabel = "Open the session") {
                                        clearFilter(); setOpen(s.id, true); goTo = s.id to null
                                    } else Modifier).padding(horizontal = 4.dp, vertical = 10.dp).semantics { heading() })
                        }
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
                            val exception = when {
                                s.obs != null -> obsView(s.obs, jobs[s.obs.file], syncs[s.obs.file], syncPaused, connected, s.obs.file in savedHere, 0)
                                    .takeIf { s.obs.live || it.action == ObsAction.STOP || it.action == ObsAction.RETRY }?.let { it.line to if (s.obs.live) T.negative else it.lineColor }
                                // a kept session with clips stays until it is deleted: its line says where its sound is
                                s.clips.isNotEmpty() -> "Sound on this phone" to T.text2
                                else -> keptUntilWords(s.at, settings.keepDays) to T.warning
                            }
                            Box(Modifier.testTag("head-${s.id}").onSizeChanged { headPx = maxOf(headPx, it.height) }) {
                                SessionHead(s.title, sessionFacts(s.lengthMs, s.live, s.clips.size, videos), exception, line.open,
                                    onToggle = { toggleSession(s, line.open) },
                                    onMore = { if (s.obs != null) sheetObs = s.obs.file else keptMenu = s.id })
                            }
                        }
                        is Line.Strip -> item(line.key) {
                            val s = line.s
                            val len = s.lengthMs.coerceAtLeast(1)
                            FoldedStrip(rememberSessionPeaks(s, all, s.obs?.file in savedHere),
                                s.clips.mapNotNull { it.inFile }.map { (it.startMs.toFloat() / len)..(it.endMs.toFloat() / len) }, s.title) { setOpen(s.id, true) }
                        }
                        is Line.Sound -> item(line.key) {
                            val s = line.s
                            s.obs?.let { o -> LaunchedEffect(o.file) { Booth.load(o.file) } }
                            val key = soundKey(s)
                            val playing = playingKey == key
                            val sound = if (s.obs != null) sessionSound(s.obs, obsView(s.obs, jobs[s.obs.file], syncs[s.obs.file], syncPaused, connected, s.obs.file in savedHere, 0))
                                else SessionSound(here = s.kept?.segments?.isNotEmpty() == true, line = "No sound was saved for this session")
                            val clips = s.clips.filter { it.inFile != null }
                            OpenSound(rememberSessionPeaks(s, all, s.obs?.file in savedHere), s.lengthMs, clips.map { it.inFile!!.startMs to it.inFile.endMs }, clips.map { it.n },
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
                                })
                        }
                        is Line.SendLine -> item(line.key) { SendLine(line.s.id, line.s.clips.map { it.c.id }) }
                        is Line.NoClips -> item(line.key) {
                            val s = line.s
                            val k = s.kept
                            NoClips(kept = k != null, hasSound = k?.segments?.isNotEmpty() == true, keptLine = null) {
                                if (k != null) makeClipFromSound(k, s.lengthMs, keptAt[s.id] ?: if (playingKey == soundKey(s)) playbackNow.value.posMs else null)
                            }
                        }
                        is Line.OnlyController -> item(line.key) {
                            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                                Icon(Icons.Outlined.Lock, null, tint = T.text2, modifier = Modifier.size(16.dp))
                                Text("Only the controller can get video from the PC", style = Type.body.copy(fontSize = 14.sp, color = T.text2))
                            }
                        }
                        // an open session ends here: its header stops sticking and slides away
                        is Line.End -> stickyHeader(line.key) { Spacer(Modifier.fillMaxWidth().height(0.dp)) }
                        is Line.Row -> item(line.key) {
                            val x = line.x
                            val k = clipKey(x.r, x.c)
                            val (card, video) = rememberRowCard(x)
                            val row: @Composable () -> Unit = {
                                ClipLine(x, card, video, playing = playingKey == k, loading = loading == k, flashing = flash == x.id, query = query,
                                    tags = settings.showTags, selecting = selecting, selected = x.id in selected,
                                    onThumb = { if (video != null) watch = video.key else playSound(x) },
                                    onOpen = { info = x.id }, onSelect = { toggleSelect(x) }, onButton = { act(x, card?.act) }, onMore = { menuFor = x.id })
                            }
                            // swipe right to star it, left to delete it (with Undo); not while choosing
                            if (selecting) row() else SwipeClip(k, x.c.favourite, onStar = { ClipStore.updateClip(x.r.file, x.c.copy(favourite = !x.c.favourite)) },
                                onDelete = { confirmClip = x.id }) { row() }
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
                            Busy.launch(scope, "share:many") { shareClipsAudio(context, chosen.map { it.r to it.c }) }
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
        MenuSheet(clipTitle(x.r, x.c), clipLength(x.c.keptMs) + " · " + (x.inFile?.let { BoothClock.hms(it.startMs) } ?: clockAt(x.r, x.c.startMs)),
            onDismiss = { menuFor = null }) { done ->
            MenuRow(if (video != null) Icons.Outlined.Headphones else Icons.Outlined.PlayArrow, "Play audio") { done(); playSound(x) }
            if (video != null) MenuRow(Icons.Outlined.PlayArrow, "Play video") { done(); watch = video.key }
            MenuRow(Icons.Outlined.ContentCut, "Edit audio") { done(); ClipEditing.open(x.r, x.c) }
            MenuRow(Icons.Outlined.Movie, "Clip to Clip Studio") { done(); ClipStudioing.open(x.r, x.c) }
            if (card?.act != null) MenuRow(when (card.act) { VideoAct.DOWNLOAD -> Icons.Outlined.FileDownload; VideoAct.UPDATE -> Icons.Outlined.WarningAmber; else -> Icons.Outlined.Laptop },
                card.buttonName ?: card.button.orEmpty()) { done(); act(x, card.act) }
            if (card?.again == true) MenuRow(Icons.Outlined.Laptop, "Extract video again") { done(); extractFor = x.id }
            MenuRow(Icons.Outlined.Share, "Share") { done(); share(x) }
            MenuRow(Icons.Outlined.Info, "Clip info") { done(); info = x.id }
            if (video != null) MenuRow(Icons.Outlined.Delete, "Delete video", danger = true) { done(); deleteVideo = video.key }
            MenuRow(Icons.Outlined.Delete, "Delete clip", danger = true) { done(); confirmClip = x.id }
        }
    } ?: menuFor?.let { LaunchedEffect(it) { menuFor = null } }
    find(shareFor)?.let { x ->
        val v = x.videoKey?.let { phoneVideos[it] }
        if (v == null) LaunchedEffect(x.id) { shareFor = null }
        else ShareWhat(x.c.shortName(), onVideo = { shareFor = null; ShareOut.open(context, File(v.path), "video/mp4", clipTitle(x.r, x.c)) },
            onAudio = { shareFor = null; Busy.launch(scope, "share:" + clipKey(x.r, x.c)) { shareClipAudio(context, x.r, x.c) } }, onDismiss = { shareFor = null })
    }
    find(extractFor)?.let { x ->
        val file = x.file; val inFile = x.inFile
        if (file == null || inFile == null) LaunchedEffect(x.id) { extractFor = null }
        else ExtractSheet(file, x.n, x.c, inFile.keptMs, status.recActive && status.file == file, controller = controller,
            onGo = { now, send ->
                val official = boothLists[file]?.firstOrNull { it.id == x.c.id }?.state == "official"
                Booth.requestVideo(file, x.c.id, now, personal = if (official) null else inFile)
                if (send != null) PhoneVideos.fetchWhenReady(file, x.c.id, send, clipTitle(x.r, x.c), inFile.keptMs)
            }, onDismiss = { extractFor = null })
    }
    find(phoneFor)?.let { x ->
        val file = x.file
        val job = file?.let { f -> Booth.latestVideos(f, Booth.jobs.collectAsState().value)[x.c.id] }
        if (file == null || job == null || !job.done) LaunchedEffect(x.id) { phoneFor = null }
        else DownloadSheet(file, x.c.id, job, "Clip ${x.n} · " + x.c.note.ifBlank { clipTitle(x.r, x.c) }, clipTitle(x.r, x.c), x.inFile?.keptMs ?: x.c.keptMs) { phoneFor = null }
    }
    watch?.let { key ->
        val v = phoneVideos[key]
        val x = clipsAll.firstOrNull { it.videoKey == key }
        if (v == null || x == null) LaunchedEffect(key) { watch = null }
        else VideoPlayer(v, top = (if (x.n > 0) "Clip ${x.n} · " else "") + key.substringBefore('|').substringBeforeLast('.'), title = clipTitle(x.r, x.c),
            audioFirst = false, r = x.r, c = x.c,
            onEditVideo = { ClipStudioing.open(x.r, x.c) }, onEditAudio = { ClipEditing.open(x.r, x.c) },
            onShare = { ShareOut.open(context, File(v.path), "video/mp4", clipTitle(x.r, x.c)) },
            onClose = { watch = null })
    }
    deleteVideo?.let { key ->
        ConfirmDelete(title = "Delete this video?",
            body = "It goes from this phone and from OBS Director › Videos. The clip stays, and the PC still has the video it extracted.",
            confirmLabel = "Delete video", onConfirm = { PhoneVideos.delete(key) }, onDone = { deleteVideo = null })
    }
    if (requestsOpen) MenuSheet("Videos asked for", "Say yes or no to each", onDismiss = { requestsOpen = false }) { VideoRequestsCard() }
    if (tagging) TagChosen(chosenIds.mapNotNull { find(it) }, distinctTags(Tag.entries.map { it.id } + clipsAll.flatMap { it.c.tags })) { tagging = false }
    // and the session's own ⋮: play or save its sound, share it, its clip lists, and take it off the list
    sheetObs?.let { file ->
        val o = obs.firstOrNull { it.file == file }
        if (o == null) LaunchedEffect(file) { sheetObs = null }
        else {
            val v = obsView(o, jobs[o.file], syncs[o.file], syncPaused, connected, o.file in savedHere, sessions.firstOrNull { it.id == file }?.clips?.size ?: 0)
            ObsSheet(o, v, all, here = o.file in savedHere, playing = playingKey == "aac:${o.file}",
                onPlay = { playAac(o.file); sheetObs = null },
                onSave = { SyncManager.want(o.file, true); sheetObs = null },
                onRemove = { sheetObs = null; remove(o.file) },
                onOpenClip = { entry, id -> sheetObs = null; info = "$entry|$id" },
                onDismiss = { sheetObs = null })
        }
    }
    keptMenu?.let { id ->
        val s = sessions.firstOrNull { it.id == id }
        val k = s?.kept
        if (s == null || k == null) LaunchedEffect(id) { keptMenu = null }
        else KeptMenu(k, sessionFacts(s.lengthMs, false, s.clips.size, 0) + " · " + (if (s.clips.isEmpty()) keptUntilWords(s.at, settings.keepDays) else "Sound on this phone"),
            hasSound = k.segments.isNotEmpty(),
            onMake = { makeClipFromSound(k, s.lengthMs, keptAt[s.id] ?: if (playingKey == soundKey(s)) playbackNow.value.posMs else null) },
            onDelete = { confirmKept = id }, onDismiss = { keptMenu = null })
    }
    confirmKept?.let { id ->
        val r = all.firstOrNull { it.file == id }
        if (r == null) LaunchedEffect(id) { confirmKept = null }
        else {
            val length = r.durationMs.takeIf { it > 0 } ?: (r.segments.maxOfOrNull { it.endMs } ?: 0L)
            ConfirmDelete(title = "Delete ${recordingTitle(r)} now?",
                body = when {
                    r.segments.isEmpty() -> "It has no clips and no sound, so nothing else is lost."
                    r.clips.isEmpty() -> "Its ${maxOf(1, (length + 30_000) / 60_000)} minutes of sound are deleted from this phone. OBS wasn't recording, so there is no other copy."
                    else -> "Its ${maxOf(1, (length + 30_000) / 60_000)} minutes of sound and its ${if (r.clips.size == 1) "1 clip are" else "${r.clips.size} clips are"} deleted from this phone. OBS wasn't recording, so there is no other copy."
                },
                confirmLabel = "Delete", onConfirm = { if (playingKey == "session:$id") ClipPlayer.stop(); ClipStore.removeRecording(r.file) }, onDone = { confirmKept = null })
        }
    }
    // deleting a clip always asks first (from a swipe, its ⋮ or Clip info); Undo still follows
    find(confirmClip)?.let { x ->
        ConfirmDelete(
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
        if (chosen.isEmpty()) LaunchedEffect(Unit) { confirmMany = false } else ConfirmDelete(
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
@Composable
private fun TagChosen(chosen: List<ListClip>, tags: List<String>, onDone: () -> Unit) {
    var fresh by remember { mutableStateOf("") }
    MenuSheet(if (chosen.size == 1) "Tag 1 clip" else "Tag ${chosen.size} clips", "A tap puts it on all of them, or takes it off all", onDismiss = onDone) { done ->
        val recs by ClipStore.recordings.collectAsState()
        val now = chosen.map { x -> recs.firstOrNull { it.file == x.r.file }?.clips?.firstOrNull { it.id == x.c.id } ?: x.c }
        fun set(t: String, on: Boolean) = chosen.zip(now).forEach { (x, c) ->
            val tags2 = if (on) (if (hasTag(c.tags, t)) c.tags else c.tags + t) else c.tags.filterNot { tagLabel(it).equals(tagLabel(t), ignoreCase = true) }
            if (tags2 != c.tags) ClipStore.updateClip(x.r.file, c.copy(tags = tags2))
        }
        tags.forEach { t ->
            val on = tagOn(now, t)
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(14.dp))
                .triStateToggleable(state = when (on) { true -> ToggleableState.On; false -> ToggleableState.Off; null -> ToggleableState.Indeterminate },
                    role = Role.Checkbox) { set(t, on != true) }.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(when (on) { true -> Icons.Outlined.CheckBox; false -> Icons.Outlined.CheckBoxOutlineBlank; null -> Icons.Outlined.IndeterminateCheckBox }, null,
                    tint = if (on == false) T.text2 else T.primary)
                Text(tagLabel(t), style = Type.bodyLarge)
            }
        }
        PillField(fresh, { fresh = it.take(24) }, "New tag, such as Sermon") {
            Text("Add", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (fresh.isNotBlank()) T.onSecondaryContainer else T.muted),
                modifier = Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (fresh.isNotBlank()) T.secondaryContainer else Color.Transparent)
                    .clickable(enabled = fresh.isNotBlank(), role = Role.Button) { set(fresh.trim(), true); fresh = "" }.padding(horizontal = 18.dp).wrapContentHeight())
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) { SheetMainButton("Done", Icons.Outlined.Check, onClick = done) }
    }
}

/** A quiet card for an empty list: what goes here, how it gets there, and the button that does it. */
@Composable
private fun EmptyNote(title: String, body: String, button: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(18.dp)).background(T.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Type.body.copy(fontWeight = FontWeight.Medium))
        Text(body, style = Type.support)
        PagePill(button, bright = true, onClick = onClick)
    }
}

/** Recordings' ⋮ menu, at the end of the search bar: whether tags show, whether each OBS recording's sound comes to this phone by itself, and Select clips. */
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

/** A day over its sessions and clips: "Sunday 20 Dec", "Today". */
@Composable
private fun DayLabel(day: String) {
    Text(day, style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = T.text2),
        modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp).semantics { heading() })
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
private fun ObsTimeline(o: ObsRecording, clips: List<dev.sharptalons.obsdirector.core.Clip>, all: List<Recording>, onOpenClip: (String, String) -> Unit) {
    val total = maxOf(1L, o.durationMs, clips.maxOf { it.endMs })
    val covered = clips.sumOf { it.endMs - it.startMs }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Clips in this recording", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f).semantics { heading() })
            Text(clipsText(clips.size) + " · " + clipLength(covered) + " clipped", style = Type.meta.copy(color = T.text2))
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).background(T.surfaceHigh)
            .semantics { contentDescription = "Where the clips fall in the recording" }) {
            val w = maxWidth
            clips.forEach { c ->
                val owner = all.firstOrNull { r -> r.clips.any { it.id == c.id } }
                val full = owner?.clips?.firstOrNull { it.id == c.id } ?: c
                val x = w * (c.startMs.toFloat() / total)
                val width = maxOf(6.dp, w * ((c.endMs - c.startMs).toFloat() / total))
                // a narrow mark still gets a finger-sized target: the touch area is wider than the mark
                Box(Modifier.offset(x = (x - 10.dp).coerceAtLeast(0.dp)).width(width + 20.dp).fillMaxHeight()
                    .clickable(enabled = owner != null, role = Role.Button) { owner?.let { onOpenClip(it.file, c.id) } }
                    .semantics { contentDescription = full.shortName() + ", at " + clipLength(c.startMs) + " into the recording, " + clipLength(c.endMs - c.startMs) + " long" },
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
private fun ObsSheet(o: ObsRecording, v: ObsView, all: List<Recording>, here: Boolean, playing: Boolean, onPlay: () -> Unit, onSave: () -> Unit, onRemove: () -> Unit,
                     onOpenClip: (String, String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var saving by remember { mutableStateOf("") }
    var lists by rememberSaveable { mutableStateOf(false) }
    val canSendClipList by Director.canSendClipList.collectAsState()
    val connected = Director.link.collectAsState().value == dev.sharptalons.obsdirector.core.LinkState.CONNECTED
    // the clips (or their parts) inside this recording, from every session that overlaps it
    val view = Recording(file = o.file, startedAt = o.startedAt, clips = all.flatMap { it.forObsFile(o.file).clips }.sortedBy { it.startMs })
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = Exporter.export(view, saving)
        if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
            .onSuccess { Director.toast("Saved"); onDismiss() }.onFailure { Director.toast("Couldn't save the file") }
    }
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
            when (v.action) {
                ObsAction.PLAY -> SheetMainButton(if (playing) "Playing…" else "Play", Icons.Outlined.PlayArrow, onClick = onPlay)
                ObsAction.SAVE, ObsAction.RETRY -> SheetMainButton(if (v.action == ObsAction.RETRY) "Try again" else "Save to this phone", Icons.Outlined.FileDownload,
                    enabled = v.enabled, onClick = onSave)
                else -> {}
            }
            // the rest: a connected button group
            val keys = buildList<Triple<String, ImageVector, () -> Unit>> {
                if (here) add(Triple("Share sound", Icons.Outlined.Share) { shareAac(context, o.file); onDismiss() })
                if (view.clips.isNotEmpty()) add(Triple(if (lists) "Hide clip lists" else "Clip lists", Icons.AutoMirrored.Outlined.List) { lists = !lists })
                // the controller saves this recording's clip list beside it on the PC, now
                if (view.clips.isNotEmpty() && canSendClipList && connected) add(Triple("Send to PC", Icons.Outlined.FileUpload) { Director.sendClipListNow(o.file) })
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
            if (lists && view.clips.isNotEmpty() && !canSendClipList)
                Text(Director.NOT_CONTROLLER_CLIP_LIST + " Here you can still share or save it.", style = Type.support)
            if (lists && view.clips.isNotEmpty()) {
                Text("Its clips, in the recording's own times, for the editor. Tap a format to share it, or the arrow to save it.", style = Type.support)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    exportFormats.forEachIndexed { i, f ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).background(T.surfaceHigh), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).heightIn(min = 64.dp).clickable(role = Role.Button, onClickLabel = "Share") {
                                dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, Exporter.export(view, f.id)), "Share clips"))
                                onDismiss()
                            }.padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(width = 40.dp, height = 28.dp).clip(RoundedCornerShape(8.dp)).background(T.raised), contentAlignment = Alignment.Center) {
                                    Text(f.badge, style = Type.label.copy(fontWeight = FontWeight.Bold, color = T.text2))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(f.label, style = Type.bodyLarge)
                                    Text(f.hint, style = Type.small)
                                }
                            }
                            Box(Modifier.padding(end = 6.dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button) {
                                saving = f.id
                                save.launch("${o.baseName}.${Exporter.extension(f.id)}")
                            }.semantics { contentDescription = "Save the ${f.label} file to the phone" }, contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.FileDownload, null, tint = T.text2)
                            }
                        }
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

@Composable
internal fun NoteEditor(initial: String, initialTags: List<String>, usedTags: List<String>, onSave: (String, List<String>) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var tags by remember { mutableStateOf(initialTags) }
    var fresh by remember { mutableStateOf("") }
    // the text box for a new tag opens only once + is pressed
    var adding by remember { mutableStateOf(false) }
    // the built-in tags, then any typed before, then this clip's own
    val choices = distinctTags(Tag.entries.map { it.id } + tags + initialTags + usedTags)
    fun addFresh() {
        val t = fresh.trim().take(24)
        if (t.isNotEmpty() && !hasTag(tags, t)) tags = tags + (choices.firstOrNull { tagLabel(it).equals(t, ignoreCase = true) } ?: t)  // the spelling already in use
        fresh = ""
    }
    // the note: a plain pill field, typed (the phone's keyboard has its own mic)
    PillField(text, { text = it.take(140) }, "Note for this clip")
    fun toggle(t: String) { tags = if (hasTag(tags, t)) tags.filterNot { tagLabel(it).equals(tagLabel(t), ignoreCase = true) } else tags + t }
    // the chosen tags move up into a row of their own, started by +; the rest wait below
    Text("Chosen", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary), modifier = Modifier.padding(start = 4.dp, top = 4.dp))
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (adding) T.primary else T.secondaryContainer)
            .clickable(role = Role.Button, onClickLabel = "Add a new tag") { adding = !adding }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Add, contentDescription = "New tag", tint = if (adding) T.onPrimary else T.onSecondaryContainer)
        }
        tags.forEach { t -> TagPill(tagLabel(t), true) { toggle(t) } }
        if (tags.isEmpty() && !adding) Text("Tap a tag below, or + for a new one", style = Type.small, modifier = Modifier.align(Alignment.CenterVertically))
    }
    // a tag of its own: the box shows only after +, added with Add (or the keyboard's Done)
    if (adding) PillField(fresh, { fresh = it.take(24) }, "New tag, such as Sermon",
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { addFresh(); adding = false })) {
        Text("Add", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (fresh.isNotBlank()) T.onSecondaryContainer else T.muted),
            modifier = Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (fresh.isNotBlank()) T.secondaryContainer else Color.Transparent)
                .clickable(enabled = fresh.isNotBlank(), role = Role.Button) { addFresh(); adding = false }.padding(horizontal = 18.dp).wrapContentHeight())
    }
    val rest = choices.filterNot { hasTag(tags, it) }
    if (rest.isNotEmpty()) {
        Text("More tags", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.text2), modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rest.forEach { t -> TagPill(tagLabel(t), false) { toggle(t) } }
        }
    }
    // Cancel and Save, a joined pair: Save is the one main action
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Cancel", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer), textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp, 8.dp, 8.dp, 28.dp)).background(T.secondaryContainer)
                .clickable(role = Role.Button) { onCancel() }.wrapContentHeight())
        Text("Save", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = T.onPrimary), textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(8.dp, 28.dp, 28.dp, 8.dp)).background(T.primary)
                .clickable(role = Role.Button) {
                    // a tag typed but not added yet is kept too
                    val t = fresh.trim().take(24)
                    onSave(text, if (t.isNotEmpty() && !hasTag(tags, t)) tags + t else tags)
                }.wrapContentHeight())
    }
}

private data class Format(val id: String, val badge: String, val label: String, val hint: String)

private val exportFormats = listOf(
    Format("Resolve EDL", "EDL", "DaVinci Resolve", "Markers spanning each clip"),
    Format("CSV", "CSV", "Spreadsheet", "Start, end, length and note"),
    Format("Text", "TXT", "Plain list", "To paste into a message"),
)
