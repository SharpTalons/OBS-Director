package dev.sharptalons.obsdirector.ui

import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.FileDownload
import dev.sharptalons.obsdirector.core.PhoneVideos
import androidx.compose.material.icons.outlined.Sync

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import dev.sharptalons.obsdirector.audio.Trim
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.AlignHorizontalLeft
import androidx.compose.material.icons.outlined.AlignHorizontalRight
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.automirrored.outlined.List
import dev.sharptalons.obsdirector.core.RepairManager
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.filled.Movie
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import dev.sharptalons.obsdirector.core.Feedback
import androidx.compose.ui.semantics.customActions
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Busy
import dev.sharptalons.obsdirector.core.Exporter
import dev.sharptalons.obsdirector.core.Exports
import dev.sharptalons.obsdirector.core.Tag
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.ObsRecording
import androidx.compose.ui.semantics.selected
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

internal fun recordingDay(at: Long): String = dayText(at) ?: SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(java.util.Date(at))

private fun clipsText(n: Int) = when (n) { 0 -> "No clips"; 1 -> "1 clip"; else -> "$n clips" }

/** A tag as shown: the built-in ones by their label, anything typed as typed. */
internal fun tagLabel(t: String) = Tag.of(t)?.label ?: t.replaceFirstChar { it.uppercaseChar() }  // sentence case, whatever it was typed as

/** Tags as one list whatever their capitals: "Sermon" and "sermon" are one tag, shown in the spelling met first. */
internal fun distinctTags(tags: List<String>): List<String> = tags.distinctBy { tagLabel(it).lowercase() }

/** Whether [tags] holds [t], whatever its capitals. */
internal fun hasTag(tags: List<String>, t: String) = tags.any { tagLabel(it).equals(tagLabel(t), ignoreCase = true) }

/** Whether [c] matches what was typed in the search box: its note, name or tags. */
private fun clipMatches(r: Recording, c: Clip, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    // what people say out loud counts too: "clip 4", or the time it was cut ("10:32")
    return listOf(c.note, c.name, c.fullName() ?: "", c.tags.joinToString(" ") { tagLabel(it) }, clipTitle(r, c),
        if (c.number > 0) "clip ${c.number}" else "", clockAt(r, c.startMs)).any { it.lowercase().contains(q) }
}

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

private fun clipMeta(r: Recording, c: Clip) = "${clipLength(c.keptMs)} · ${clockAt(r, c.startMs)}" +
    (if (c.skips.isNotEmpty()) " · ${c.cleanSkips().size} cut out" else "") + if (c.recovered) " · saved after the app closed" else ""

private fun mb(bytes: Long) = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / 1073741824.0)
    bytes >= 10 shl 20 -> "${bytes shr 20} MB"
    else -> "%.1f MB".format(bytes / 1048576.0)
}

/**
 * Recordings, in one list, laid out as chosen in the ⋮ menu at the end of the search bar:
 *
 * - **By recording** (the default): each OBS recording made while the phone was connected, with
 *   the clips marked in it underneath, then any clips no OBS recording holds.
 * - **All clips**: every clip made on this phone, newest first, by day.
 *
 * Search and the filter chips work in both; tags show on every clip unless turned off in the menu.
 */
@Composable
fun RecordingsScreen(modifier: Modifier, top: (@Composable () -> Unit)?, @Suppress("UNUSED_PARAMETER") focus: String? = null) {
    val all by ClipStore.recordings.collectAsState()
    val status by Director.status.collectAsState()
    val link by Director.link.collectAsState()
    val jobs by Director.aacJobs.collectAsState()
    val syncs by dev.sharptalons.obsdirector.core.SyncManager.syncs.collectAsState()
    val syncPaused by dev.sharptalons.obsdirector.core.SyncManager.paused.collectAsState()
    val playback by ClipPlayer.playback.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // the "so far" lengths count only while something is live; otherwise nothing here changes by the second
    val clipRunning = Director.clipStart.collectAsState().value != null
    if (status.recActive || clipRunning) rememberTicker(1000)

    var undo by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    LaunchedEffect(undo) { if (undo != null) { delay(6000); undo = null } }

    var sheetClip by rememberSaveable { mutableStateOf<String?>(null) } // "entry|clip id"
    var sheetObs by rememberSaveable { mutableStateOf<String?>(null) }
    // a session's own page (tap its row), and the page of a session with only its sound
    var openSession by rememberSaveable { mutableStateOf<String?>(null) }
    var openQuiet by rememberSaveable { mutableStateOf<String?>(null) }
    // a clip's video on this phone, playing in the small player: "obs file|clip id"
    var watchVideo by remember { mutableStateOf<String?>(null) }
    val phoneVideos by dev.sharptalons.obsdirector.core.PhoneVideos.videos.collectAsState()
    // finding clips again once there are weeks of them: words from the note, one tag, or only the starred
    var query by rememberSaveable { mutableStateOf("") }
    var tagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var favOnly by rememberSaveable { mutableStateOf(false) }
    var noteOnly by rememberSaveable { mutableStateOf(false) }
    var searchSays by remember { mutableStateOf("") }
    var confirmRemove by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmClip by rememberSaveable { mutableStateOf<String?>(null) } // "entry|clip id", asked before it's deleted
    // OBS recordings whose clips are folded away (they show under it unless folded)
    var closedClips by rememberSaveable { mutableStateOf(listOf<String>()) }
    val playingKey = if (playback.playing) playback.key else null
    val settings by Prefs.settings.collectAsState()

    // every clip, newest first, with the OBS recording it's in (if any)
    // worked out once per change to the list, not on every frame the screen redraws
    val clips = remember(all) {
        all.flatMap { r ->
            val inObs = r.obsFiles().flatMap { f -> r.forObsFile(f).clips.map { it.id to f } }.toMap()
            r.clips.map { c -> Triple(r, c, inObs[c.id]) }
        }.sortedByDescending { it.second.createdAt }
    }
    // where each clip starts in its OBS recording, "00:05:12" as the session page counts it
    val inObsAt = remember(all) {
        all.flatMap { r -> r.obsFiles().flatMap { f -> r.forObsFile(f).clips.map { "$f|${it.id}" to it.startMs } } }.toMap()
    }
    val tagsInUse = remember(clips) { distinctTags(clips.flatMap { it.second.tags }).sortedBy { tagLabel(it).lowercase() } }
    val filtering = query.isNotBlank() || tagFilter != null || favOnly || noteOnly
    val shown = remember(clips, query, tagFilter, favOnly, noteOnly) {
        clips.filter { (r, c, _) -> (!favOnly || c.favourite) && (!noteOnly || c.note.isNotBlank()) && (tagFilter == null || hasTag(c.tags, tagFilter!!)) && clipMatches(r, c, query) }
    }
    val obs = Director.obsRecordings(all, status)
    // which recordings' sound is on this phone: looked up on disk off the main thread, when the list or a job changes,
    // never while drawing a row
    val savedHere by androidx.compose.runtime.produceState(emptySet<String>(), obs.map { it.file }, jobs, syncs) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { obs.filter { Director.aacFile(it.file).exists() }.map { it.file }.toSet() }
    }
    val connected = link == dev.sharptalons.obsdirector.core.LinkState.CONNECTED

    /** Off the list: at once with Undo; asks first if its sound is on the phone, as that goes too. */
    fun remove(file: String) {
        if (Director.aacFile(file).exists()) { confirmRemove = file; return }
        Director.removeObs(file)
        undo = "Removed from the list" to { Director.restoreObs(file) }
    }

    Box(modifier) {
        val videoRequests by dev.sharptalons.obsdirector.core.Booth.requests.collectAsState()
        val isController by Director.canSendClipList.collectAsState()
        LazyColumn(Modifier.fillMaxSize(),
            // each item brings its own gap (10 dp, or 2 dp between rows of one group), so every row can be its own item
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = if (undo != null) 80.dp else 24.dp)) {
            top?.let { t -> gapItem(null) { t() } }
            // the controller's yes or no on others' requests for videos
            if (videoRequests.isNotEmpty() && isController) gapItem("video-requests") { VideoRequestsCard() }
            // one view: search with the ⋮ menu at its end, the filter chips, then the clips by recording or as one list
            gapItem("filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Material You's search bar; hold its mic to say what to look for
                    SearchPill(query, { query = it.take(60) }, "Search clips, notes, tags", onStatus = { searchSays = it },
                        trailing = { RecordingsMenu(settings) })
                    if (searchSays.isNotEmpty()) Text(searchSays, style = Type.small, modifier = Modifier.padding(start = 16.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite })
                    // filter chips: All clears them; Starred, each tag in use, and clips that have a note
                    if (clips.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChipM("All", tagFilter == null && !favOnly && !noteOnly) { tagFilter = null; favOnly = false; noteOnly = false }
                        if (clips.any { it.second.favourite }) FilterChipM("Starred", favOnly, Icons.Outlined.Star) { favOnly = !favOnly }
                        if (settings.showTags) tagsInUse.forEach { t -> FilterChipM(tagLabel(t), tagFilter == t) { tagFilter = if (tagFilter == t) null else t } }
                        FilterChipM("Has a note", noteOnly) { noteOnly = !noteOnly }
                    }
                }
            }
            if (clips.isNotEmpty() && shown.isEmpty()) gapItem("clips-none") {
                EmptyNote("No clips match", "Nothing fits what you typed or chose. Clear the search or the filter to see every clip.")
            }
            if (settings.recordingsView == "videos") {
                // only videos, each under the clip it came from, grouped by session, newest first; a tap on a clip name opens its session
                val bySession = phoneVideos.values.groupBy { it.obsFile }.toList()
                    .sortedByDescending { (f, _) -> obs.firstOrNull { it.file == f }?.startedAt ?: 0L }
                if (bySession.isEmpty()) gapItem("videos-empty") {
                    EmptyNote("No videos on this phone", "Open a session, extract a clip's video on the PC, then tap To phone.")
                }
                bySession.forEach { (f, vids) ->
                    val o = obs.firstOrNull { it.file == f }
                    gapItem("v-day-$f") { GroupLabel((o?.let { recordingDay(it.startedAt) + " · " } ?: "") + f.substringBeforeLast('.'), Modifier.padding(top = 0.dp)) }
                    vids.sortedByDescending { it.savedAt }.forEach { v ->
                        val r = all.firstOrNull { rec -> rec.clips.any { it.id == v.clipId } }
                        val c = r?.clips?.firstOrNull { it.id == v.clipId }
                        gapItem("v-${v.key}", gap = 6.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(if (r != null && c != null) clipTitle(r, c) else v.name, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary),
                                    modifier = Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = o != null, role = Role.Button) { openSession = f }
                                        .padding(horizontal = 6.dp, vertical = 10.dp))
                                VideoBox(v, onOpen = { watchVideo = v.key })
                            }
                        }
                    }
                }
            } else if (settings.recordingsView == "all") {
                if (clips.isEmpty()) gapItem("clips-empty") {
                    EmptyNote("No clips yet", "Tap Start clip on Monitor. It records the mix on this phone, whether or not OBS is recording.")
                }
                shown.groupBy { recordingDay(it.second.createdAt) }.forEach { (day, list) ->
                    gapItem("day-$day") {
                        DayHeading(day, list.map { it.first }.distinctBy { it.file }, list.map { it.second },
                            live = list.any { (_, _, f) -> f != null && status.recActive && f == status.file },
                            inObs = list.count { it.third != null }, pcName = settings.lastPcName)
                    }
                    // Material You's list: items in one rounded group, split by a 2 dp gap rather than a line; one list item each
                    list.forEachIndexed { i, (r, c, file) ->
                                val key = clipKey(r, c)
                                gapItem("row-$key", gap = if (i == 0) 0.dp else 2.dp, shape = groupShape(i, list.size)) {
                                    val live = file != null && status.recActive && file == status.file
                                    // swipe right to star it, left to delete it (with Undo)
                                    SwipeClip(key, c.favourite,
                                        onStar = { ClipStore.updateClip(r.file, c.copy(favourite = !c.favourite)) },
                                        onDelete = { confirmClip = "${r.file}|${c.id}" }) {
                                        ClipRow(r, c, playing = playingKey == key, tags = settings.showTags,
                                            // colour only for the exceptions: red while OBS still records it, amber when no OBS recording has it
                                            where = when { live -> "OBS recording now" to Tints.rec.ink; file != null -> "In the OBS recording" to T.muted; else -> "Not in an OBS recording" to Tints.amber.ink },
                                            obsFile = file,
                                            video = file?.let { phoneVideos["$it|${c.id}"] }, onVideo = { watchVideo = "$file|${c.id}" },
                                            onPlay = { if (playingKey == key) ClipPlayer.stop() else playClip(r, c, key) },
                                            onOpen = { sheetClip = "${r.file}|${c.id}" })
                                    }
                                }
                    }
                }
            } else {
                if (obs.isEmpty() && clips.isEmpty()) gapItem("obs-empty") {
                    EmptyNote("No recordings yet", "Recordings OBS makes while this phone is connected show up here, with the clips marked in them. Tap Start clip on Monitor to mark one.")
                }
                // while searching or filtering, only the recordings with a clip that matches
                val shownObs = if (filtering) obs.filter { o -> shown.any { it.third == o.file } } else obs
                // sessions the phone kept with no OBS recording and no clips: only their sound, until the auto-delete day
                val quiet = if (filtering) emptyList() else all.filter { isQuietSession(it) }
                val rows: List<Pair<Long, Any>> = (shownObs.map { it.startedAt to it } + quiet.map { it.startedAt to it }).sortedByDescending { it.first }
                rows.groupBy { recordingDay(it.first) }.forEach { (day, entries) ->
                    gapItem("obs-day-$day") { DayLabel(day) }
                    entries.filter { it.second is Recording }.forEach { (_, q) ->
                        q as Recording
                        gapItem("quiet-${q.file}", gap = 0.dp) { QuietSessionRow(q, settings.keepDays) { openQuiet = q.file } }
                    }
                    val list = entries.mapNotNull { it.second as? ObsRecording }
                    // each session its own rounded group: the session, then its clips 2 dp apart
                    list.forEachIndexed { i, o ->
                                gapItem("obs-${o.file}", gap = if (i == 0) 0.dp else 10.dp, shape = RoundedCornerShape(24.dp)) { Column {
                                    val its = shown.filter { it.third == o.file }.sortedBy { it.second.createdAt }
                                    val v = obsView(o, jobs[o.file], syncs[o.file], syncPaused, connected, o.file in savedHere, 0)
                                    val showing = o.file !in closedClips
                                    val videoCount = its.count { (_, c, _) -> phoneVideos["${o.file}|${c.id}"] != null }
                                    SessionRow(o, v, today = recordingDay(o.startedAt) == recordingDay(System.currentTimeMillis()),
                                        clipCount = its.size, videoCount = videoCount, clipsOpen = showing,
                                        // a tap opens the session's own page; the chevron folds its clips away
                                        onTap = { openSession = o.file },
                                        onClips = { closedClips = if (showing) closedClips + o.file else closedClips - o.file })
                                    // its clips, to play or work on right here, each its own row 2 dp under the last
                                    if (showing) its.forEach { (r, c, _) ->
                                        val key = clipKey(r, c)
                                        Spacer(Modifier.height(2.dp))
                                        ClipRow(r, c, playing = playingKey == key, where = null, obsFile = o.file, inRecording = true, tags = settings.showTags,
                                            video = phoneVideos["${o.file}|${c.id}"], onVideo = { watchVideo = "${o.file}|${c.id}" },
                                            at = inObsAt["${o.file}|${c.id}"]?.let { BoothClock.hms(it) },
                                            onPlay = { if (playingKey == key) ClipPlayer.stop() else playClip(r, c, key) },
                                            onOpen = { sheetClip = "${r.file}|${c.id}" })
                                    }
                                } }
                    }
                }
                // clips that no OBS recording holds: made while OBS wasn't recording, or not connected
                val loose = shown.filter { it.third == null }
                if (loose.isNotEmpty()) {
                    gapItem("loose-label") { GroupLabel("Not in an OBS recording", Modifier.padding(top = 0.dp)) }
                    loose.forEachIndexed { i, (r, c, _) ->
                        val key = clipKey(r, c)
                        gapItem("loose-$key", gap = if (i == 0) 0.dp else 2.dp, shape = groupShape(i, loose.size)) {
                            SwipeClip(key, c.favourite,
                                onStar = { ClipStore.updateClip(r.file, c.copy(favourite = !c.favourite)) },
                                onDelete = { confirmClip = "${r.file}|${c.id}" }) {
                                ClipRow(r, c, playing = playingKey == key, tags = settings.showTags, where = null, obsFile = null,
                                    onPlay = { if (playingKey == key) ClipPlayer.stop() else playClip(r, c, key) },
                                    onOpen = { sheetClip = "${r.file}|${c.id}" })
                            }
                        }
                    }
                }
            }
        }

        // Undo, floating above the list so nothing in it moves (the player sits in the app's
        // frame, under every screen, so it stays while you switch tabs)
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            undo?.let { (text, action) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(T.inverseSurface)
                    .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(text, style = Type.body.copy(color = T.inverseOnSurface, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                    Text("Undo", style = Type.body.copy(color = T.inversePrimary, fontWeight = FontWeight.Bold),
                        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { action(); undo = null }
                            .padding(horizontal = 14.dp).wrapContentHeight())
                }
            }
        }
    }

    // one sheet for everything about a clip
    sheetClip?.let { id ->
        val r = all.firstOrNull { it.file == id.substringBefore('|') }
        val c = r?.clips?.firstOrNull { it.id == id.substringAfter('|') }
        if (r == null || c == null) {
            LaunchedEffect(id) { sheetClip = null }
        } else ClipSheet(r, c, playing = playingKey == clipKey(r, c),
            // the sheet stays up, saying "Loading…", until the sound starts; then the full player opens
            onPlay = { val key = clipKey(r, c); PlayerUi.openWhenPlaying(key); playClip(r, c, key) },
            onPlayed = { sheetClip = null },
            onShare = { Busy.launch(scope, "share:" + clipKey(r, c)) { shareClipAudio(context, r, c) } },
            onDelete = { confirmClip = "${r.file}|${c.id}" },
            onDismiss = { sheetClip = null })
    }
    // a session's own page, over the list; its ⋮ opens the recording's sheet
    openSession?.let { file ->
        val o = obs.firstOrNull { it.file == file }
        if (o == null) LaunchedEffect(file) { openSession = null }
        else SessionPage(o, all, hasSound = o.file in savedHere, onDetails = { sheetObs = o.file }, onClose = { openSession = null })
    }
    watchVideo?.let { key ->
        val v = phoneVideos[key]
        val r = all.firstOrNull { rec -> rec.clips.any { it.id == key.substringAfter('|') } }
        val c = r?.clips?.firstOrNull { it.id == key.substringAfter('|') }
        if (v == null || r == null || c == null) LaunchedEffect(key) { watchVideo = null }
        else VideoPlayer(v, top = key.substringBefore('|').substringBeforeLast('.'), title = clipTitle(r, c), audioFirst = false, r = r, c = c,
            onEditVideo = { watchVideo = null; ClipStudioing.open(r, c) }, onEditAudio = { watchVideo = null; ClipEditing.open(r, c) },
            onShare = { dev.sharptalons.obsdirector.core.ShareOut.open(context, java.io.File(v.path), "video/mp4", clipTitle(r, c)) },
            onClose = { watchVideo = null })
    }
    openQuiet?.let { file ->
        val r = all.firstOrNull { it.file == file }
        if (r == null || !isQuietSession(r)) LaunchedEffect(file) { openQuiet = null }
        else QuietSessionPage(r, onClose = { openQuiet = null })
    }
    // and one for an OBS recording: play or save it, its clip lists, share, and take it off the list
    sheetObs?.let { file ->
        val o = obs.firstOrNull { it.file == file }
        if (o == null) LaunchedEffect(file) { sheetObs = null }
        else {
            val v = obsView(o, jobs[o.file], syncs[o.file], syncPaused, connected, o.file in savedHere, clips.count { it.third == o.file })
            ObsSheet(o, v, all, here = o.file in savedHere, playing = playingKey == "aac:${o.file}",
                onPlay = { playAac(o.file); sheetObs = null },
                onSave = { dev.sharptalons.obsdirector.core.SyncManager.want(o.file, true); sheetObs = null },
                onRemove = { sheetObs = null; remove(o.file) },
                onOpenClip = { entry, id -> sheetObs = null; sheetClip = "$entry|$id" },
                onDismiss = { sheetObs = null })
        }
    }
    // deleting a clip always asks first (from a swipe or from its sheet); Undo still follows
    confirmClip?.let { id ->
        val r = all.firstOrNull { it.file == id.substringBefore('|') }
        val c = r?.clips?.firstOrNull { it.id == id.substringAfter('|') }
        if (r == null || c == null) LaunchedEffect(id) { confirmClip = null }
        else ConfirmDelete(
            title = "Delete ${c.shortName()}?",
            body = "Its note, tags and sound go from this phone. The OBS recording on the PC isn't touched. You can undo it for a few seconds.",
            confirmLabel = "Delete clip",
            onConfirm = {
                if (playingKey == clipKey(r, c)) ClipPlayer.stop()
                if (sheetClip == id) sheetClip = null
                ClipStore.removeClip(r.file, c.id)
                undo = "Clip deleted" to { ClipStore.addClip(r.file, c) }
            },
            onDone = { confirmClip = null },
        )
    }
    confirmRemove?.let { file ->
        ConfirmDelete(
            title = "Remove from the list?",
            body = "Its saved sound is deleted from this phone too. The recording stays on the PC, and the clips made during it stay here.",
            confirmLabel = "Remove",
            onConfirm = {
                if (playingKey == "aac:$file") ClipPlayer.stop()
                Director.removeObs(file)
                undo = "Removed from the list" to { Director.restoreObs(file) }
            },
            onDone = { confirmRemove = null },
        )
    }
}

/** A quiet card for an empty list: what goes here, and how it gets there. */
@Composable
private fun EmptyNote(title: String, body: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(T.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = Type.body.copy(fontWeight = FontWeight.Medium))
        Text(body, style = Type.support)
    }
}

/** The round button at the start of a row. */
/**
 * One clip, in three short lines: the PC it was made with, the OBS recording it belongs to, and
 * the clip itself with its length and time. A dot before the PC says if it's in an OBS recording
 * (green), in one that's still running (red), or has the clean sound from OBS. Tap the row for
 * everything else.
 */
@Composable
private fun ClipRow(r: Recording, c: Clip, playing: Boolean, where: Pair<String, Color>?, obsFile: String?, inRecording: Boolean = false, tags: Boolean = true,
                    video: dev.sharptalons.obsdirector.core.PhoneVideo? = null, onVideo: () -> Unit = {}, at: String? = null,
                    onPlay: () -> Unit, onOpen: () -> Unit) {
    val settings by Prefs.settings.collectAsState()
    val pc = c.pc.ifBlank { r.savedOnPc ?: settings.lastPcName }.ifBlank { "OBS PC" }
    val recording = c.name.ifBlank { obsFile?.substringBeforeLast('.') ?: "" }.ifBlank { "Not in an OBS recording" }
    val time = at ?: clockAt(r, c.startMs)
    val third = c.shortName() + " · " + clipLength(c.lengthMs) + " · " + time + if (c.recovered) " · saved after the app closed" else ""
    val clean = c.audioSource == "obs" && c.repairedFile.isNotEmpty()
    // Choppy: the live copy broke up near it and it has no clean OBS sound yet; OBS sound: it has
    val choppy = !clean && dev.sharptalons.obsdirector.core.ClipRepair.choppy(c, r)
    val status = if (clean) "Clean sound from OBS" to Tints.ok.ink else where
    val loading by ClipPlayer.loading.collectAsState()
    // the mock-up's clip row: thumbnail, "Clip 1  00:05:12", then the note; nested ones step in under their session
    Row(Modifier.fillMaxWidth().background(if (playing) Tints.blue.bg else T.surface)
        .clickable(role = Role.Button, onClickLabel = "Open") { onOpen() }
        .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(if (inRecording) null else pc, if (inRecording) null else recording, third, status?.first).joinToString(", ") }
        .padding(start = if (inRecording) 26.dp else 12.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ClipThumb(clipTitle(r, c), c.lengthMs, video, playing, loading == clipKey(r, c), onPlay, onVideo)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (c.number > 0) "Clip ${c.number}" else "Clip", style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                Text(time, style = Type.body.copy(fontSize = 13.sp, color = T.text2, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(bottom = 1.dp).weight(1f))
                if (c.favourite) Icon(Icons.Outlined.Star, "Starred", tint = Color(0xFFF5C26B), modifier = Modifier.size(18.dp))
            }
            if (c.note.isNotBlank()) Text(c.note.trim(), style = Type.body.copy(fontSize = 14.sp, color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // its state only when it's an exception: in no OBS recording at all (the day's heading says when OBS still records)
            val exception = where?.takeIf { !clean && it.second == Tints.amber.ink }
            val showTags = tags && c.tags.isNotEmpty()
            if (showTags || clean || choppy || exception != null || c.recovered) Row(Modifier.padding(top = 3.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (showTags) c.tags.take(3).forEach { SmallLabel(tagLabel(it)) }
                if (choppy) SmallLabel("Choppy", Tint(T.tertiaryContainer, T.onTertiaryContainer))
                if (clean) SmallLabel("OBS sound", Tint(T.secondaryContainer, T.onSecondaryContainer))
                if (exception != null) SmallLabel("Not in OBS", Tints.amber)
                if (c.recovered) SmallLabel("Saved after a close")
            }
        }
    }
}

/**
 * Recordings' ⋮ menu, at the end of the search bar: how the list is laid out, whether tags show,
 * and whether each OBS recording's sound comes to this phone by itself.
 */
@Composable
private fun RecordingsMenu(settings: dev.sharptalons.obsdirector.core.Settings) {
    var open by remember { mutableStateOf(false) }
    Box {
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (open) T.surfaceHigh else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = "Open") { open = true }
            .semantics { contentDescription = "View options" }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.MoreVert, null, tint = T.text2)
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = T.surfaceHigh, shape = RoundedCornerShape(16.dp)) {
            Text("View", style = Type.label.copy(color = T.muted, fontWeight = FontWeight.SemiBold),
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp).semantics { heading() })
            listOf(Triple("rec", "By recording", "Clips under their OBS recording"), Triple("all", "All clips", "One list, newest first, by day"),
                Triple("videos", "Videos", "Only the videos on this phone, by session")).forEach { (id, label, sub) ->
                val on = settings.recordingsView == id
                androidx.compose.material3.DropdownMenuItem(
                    text = { Column { Text(label, style = Type.body); Text(sub, style = Type.small) } },
                    leadingIcon = { Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { if (on) Icon(Icons.Outlined.Check, null, tint = T.primary) } },
                    onClick = { Prefs.update { it.copy(recordingsView = id) }; open = false },
                    modifier = Modifier.background(if (on) T.primary.copy(alpha = 0.08f) else Color.Transparent).semantics { selected = on })
            }
            HorizontalDivider(color = T.outlineVariant, modifier = Modifier.padding(vertical = 6.dp))
            androidx.compose.material3.DropdownMenuItem(
                text = { Text("Show tags", style = Type.body) },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Label, null, tint = T.text2) },
                trailingIcon = { DSwitch(settings.showTags, { v -> Prefs.update { it.copy(showTags = v) } }) },
                onClick = { Prefs.update { it.copy(showTags = !it.showTags) } },
                modifier = Modifier.toggleable(settings.showTags, role = Role.Switch) { v -> Prefs.update { it.copy(showTags = v) } })
            androidx.compose.material3.DropdownMenuItem(
                text = { Column { Text("Save sound to this phone", style = Type.body); Text("Every recording, as soon as OBS stops it", style = Type.small) } },
                leadingIcon = { Icon(Icons.Outlined.Sync, null, tint = T.text2) },
                trailingIcon = { DSwitch(settings.syncDefault, { v -> Prefs.update { it.copy(syncDefault = v) } }) },
                onClick = { Prefs.update { it.copy(syncDefault = !it.syncDefault) } },
                modifier = Modifier.toggleable(settings.syncDefault, role = Role.Switch) { v -> Prefs.update { it.copy(syncDefault = v) } })
        }
    }
}

/**
 * A day's heading over its clips: the day (with a red dot and "Live session" while OBS still
 * records), then the PC, how long the recording ran, and where its OBS copy is, in words.
 */
@Composable
private fun DayHeading(day: String, recs: List<Recording>, clips: List<Clip>, live: Boolean, inObs: Int, pcName: String) {
    val pc = clips.firstNotNullOfOrNull { it.pc.ifBlank { null } } ?: recs.firstNotNullOfOrNull { it.savedOnPc } ?: pcName.ifBlank { "OBS PC" }
    val length = recs.sumOf { it.durationMs }
    val clean = clips.count { it.audioSource == "obs" && it.repairedFile.isNotEmpty() }
    val obsLine = when {
        live -> "OBS copy syncs when it stops"
        clean == clips.size -> "OBS sound on every clip"
        inObs == clips.size -> "In the OBS recording"
        inObs == 0 -> "Not in an OBS recording"
        else -> "${clips.size - inObs} not in an OBS recording"
    }
    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp).semantics(mergeDescendants = true) { heading() },
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (live) Box(Modifier.size(10.dp).clip(CircleShape).background(T.negative))
            Text(day + if (live) " · Live session" else "", style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = T.primary))
        }
        Text(listOfNotNull(pc, if (length > 0) sessionLength(length) else null, obsLine).joinToString(" · "),
            style = Type.meta.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "42 min" or "1 h 38 min": how long a session ran, to the minute. */
private fun sessionLength(ms: Long): String {
    val min = ((ms + 30_000) / 60_000).coerceAtLeast(1)
    return if (min < 60) "$min min" else "${min / 60} h" + if (min % 60 > 0) " ${min % 60} min" else ""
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

/**
 * One session, as the mock-up draws it: a 48 dp square (red for today's), its name, then its
 * length, clips and videos. Saving, recording now and a failed save show on a second line. A tap
 * opens its page; the chevron folds its clips away.
 */
@Composable
private fun SessionRow(o: ObsRecording, v: ObsView, today: Boolean, clipCount: Int, videoCount: Int, clipsOpen: Boolean,
                       onTap: () -> Unit, onClips: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(T.surface2)
        .clickable(role = Role.Button, onClickLabel = "Open") { onTap() }
        .padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        val red = o.live
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (red) Color(0xFF4A1A1C) else Level.session.bg),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Movie, null, tint = if (red) Tints.rec.ink else Level.session.ink, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(o.baseName, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(BoothClock.hms(o.durationMs) + if (o.live) " so far" else "", clipsText(clipCount),
                if (videoCount > 0) "$videoCount with video" else null).joinToString(" · ")
            Text(facts, style = Type.body.copy(fontSize = 13.sp, color = if (o.live) Tints.rec.ink else T.text2, fontFeatureSettings = "tnum"),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            // only the exceptions get a line: recording now, saving, or a save that failed
            val exception = o.live || v.action == ObsAction.STOP || v.action == ObsAction.RETRY
            if (exception) Text(v.line, style = Type.body.copy(fontSize = 13.sp, color = if (o.live) Tints.rec.ink else v.lineColor),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (clipCount > 0) Box(Modifier.size(48.dp).clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = if (clipsOpen) "Hide clips" else "Show clips") { onClips() }
            .semantics { stateDescription = if (clipsOpen) "Shown" else "Hidden" }, contentAlignment = Alignment.Center) {
            Icon(if (clipsOpen) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight, null, tint = T.text2, modifier = Modifier.size(24.dp))
        } else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.ChevronRight, null, tint = T.text2, modifier = Modifier.size(24.dp))
        }
    }
}

/** The mock-up's day heading over a list group: 14 sp, the primary colour, tucked close above it. */
@Composable
private fun DayLabel(day: String) {
    Text(day, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.text),
        modifier = Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() })
}

/**
 * A clip's thumbnail in the list, 64 by 44: the video's picture with a play button once it has a
 * video, otherwise a picture of its sound. Its length sits in the corner. A tap plays it.
 */
@Composable
private fun ClipThumb(label: String, lengthMs: Long, video: dev.sharptalons.obsdirector.core.PhoneVideo?, playing: Boolean, working: Boolean,
                      onPlay: () -> Unit, onVideo: () -> Unit) {
    Box(Modifier.size(64.dp, 44.dp).clip(RoundedCornerShape(10.dp))
        .background(if (video != null) Brush.linearGradient(listOf(Color(0xFF1F5A54), Color(0xFF0C1F1D))) else Brush.linearGradient(listOf(Level.clipSoft.bg, Level.clipSoft.bg)))
        .then(if (video != null) Modifier.border(2.dp, Level.videoLine, RoundedCornerShape(10.dp)) else Modifier)
        .clickable(role = Role.Button, onClick = if (video != null) onVideo else onPlay)
        .semantics { contentDescription = (if (playing) "Stop " else if (video != null) "Play the video of " else "Play ") + label },
        contentAlignment = Alignment.Center) {
        if (video != null) {
            val frame = rememberFrame(video.path, video.savedAt)
            if (frame != null) Image(frame, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.size(22.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        } else if (working) CircularProgressIndicator(Modifier.size(20.dp), color = T.primary, strokeWidth = 2.dp)
        else if (playing) Icon(Icons.Outlined.Stop, null, tint = T.primary, modifier = Modifier.size(22.dp))
        else Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(6, 14, 9, 18, 11, 16, 7, 12, 5).forEach { h ->
                Box(Modifier.size(3.dp, h.dp).clip(RoundedCornerShape(2.dp)).background(Level.clipSoft.ink))
            }
        }
        Text(clipLength(lengthMs), style = Type.label.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium, color = Color.White,
            shadow = androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 3f)),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 1.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipSheet(r: Recording, c: Clip, playing: Boolean, onPlay: () -> Unit, onPlayed: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    // once the sound asked for has started (or come to nothing), the sheet makes way for the player
    val loading by ClipPlayer.loading.collectAsState()
    var asked by remember { mutableStateOf(false) }
    val key = clipKey(r, c)
    LaunchedEffect(loading, asked) { if (asked && loading != key) { asked = false; onPlayed() } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        ClipSheetBody(r, c, playing, onPlay = { asked = true; onPlay() }, onShare, onDelete)
    }
}

/** What the clip sheet holds, apart from the sheet itself. */
@Composable
internal fun ClipSheetBody(r: Recording, c: Clip, playing: Boolean, onPlay: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    var mode by rememberSaveable(c.id) { mutableStateOf("clip") } // clip, note
    val all by ClipStore.recordings.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    val busy by Busy.now.collectAsState()
    val sharing = "share:" + clipKey(r, c) in busy
    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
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

        // the clip: a small cookie with its sound, its name (with its note), the recording it's from, and when
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(88.dp).clip(CookieShape(10, 0.05f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
                CookieWave(Director.liveEnvelope(r.file)?.let { RepairManager.envelopeFor(c, it) } ?: RepairManager.envelopeFor(c, r.envelope),
                    c.startMs, c.endMs, c.endMs, Modifier.size(width = 56.dp, height = 36.dp), r = r, c = c)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(c.shortName(), style = Type.display.copy(fontSize = 24.sp, lineHeight = 30.sp), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() })
                if (c.name.isNotBlank()) Text(c.name, style = Type.meta.copy(color = T.text2), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(clipMeta(r, c) + " · " + recordingDay(c.createdAt), style = Type.meta)
            }
            // the star: one tap, so the best clips are easy to find again
            // a toggle with its state, so TalkBack says whether it is on
            Box(Modifier.size(48.dp).clip(CircleShape).background(if (c.favourite) Tints.amber.bg else T.raised)
                .toggleable(value = c.favourite, role = Role.Checkbox) { on -> ClipStore.updateClip(r.file, c.copy(favourite = on)) }
                .semantics { contentDescription = "Star" }, contentAlignment = Alignment.Center) {
                Icon(if (c.favourite) Icons.Outlined.Star else Icons.Outlined.StarBorder, null, tint = if (c.favourite) Tints.amber.ink else T.text2, modifier = Modifier.size(24.dp))
            }
        }
        if (c.tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            c.tags.forEach { SmallLabel(tagLabel(it), Tint(T.tertiaryContainer, T.onTertiaryContainer)) }
        }

        // the one main action
        SheetMainButton(when { loading == clipKey(r, c) -> "Loading…"; playing -> "Playing…"; else -> "Play clip" }, Icons.Outlined.PlayArrow,
            working = loading == clipKey(r, c), onClick = onPlay)

        SoundSource(r, c)

        // the booth list and the real video, made on the PC
        ClipBoothRow(r, c)

        // the clip's six actions, in this order: Note, Edit audio, Audio to video,
        // Extract original video, Save to phone, Share; two rows of three
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val saving = "save:" + clipKey(r, c) in busy
        val pv = rememberClipVideo(r, c)
        val phone by PhoneVideos.videos.collectAsState()
        val coming by PhoneVideos.coming.collectAsState()
        val status by Director.status.collectAsState()
        val onPhone = pv?.let { phone["${it.file}|${c.id}"] }
        val arriving = pv?.let { coming["${it.file}|${c.id}"] }
        var extracting by remember { mutableStateOf(false) }
        var sending by remember { mutableStateOf(false) }
        var downloading by remember { mutableStateOf(false) }
        val job = pv?.job
        val extract: SheetKey = when {
            pv == null -> SheetKey("Extract original video", Icons.Outlined.Laptop, enabled = false)
            job?.state == "failed" || job?.state == "missing" -> SheetKey("Try again", Icons.Outlined.ErrorOutline, Tints.rec) { extracting = true }
            job == null || job.state == "cancelled" -> SheetKey(if (pv.controller) "Extract original video" else "Ask for original video", Icons.Outlined.Laptop) { extracting = true }
            pv.changed -> SheetKey("Extract again", Icons.Outlined.Laptop, Tints.amber) { extracting = true }
            job.done -> SheetKey("Extracted", Icons.Outlined.Check, Tints.ok) { extracting = true }
            job.state == "cutting" || job.state == "checking" -> SheetKey("Extracting ${(job.progress * 100).toInt()}%", Icons.Outlined.Laptop, Tints.blue, progress = job.progress.toFloat())
            job.whenToMake == "after" -> SheetKey("After the service", Icons.Outlined.Schedule, Tints.amber) { extracting = true }
            else -> SheetKey("Waiting on the PC", Icons.Outlined.HourglassTop)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            KeyRow(listOf(
                SheetKey(if (c.note.isBlank()) "Note" else "Edit note", Icons.Outlined.Edit) { mode = "note" },
                // the editor is a page of its own over this sheet; closing it comes back here
                SheetKey("Edit audio", Icons.Outlined.ContentCut) { ClipEditing.open(r, c) },
                // Clip Studio: photos and the clip's sound, as a video to share
                SheetKey("Audio to video", Icons.Outlined.Movie) { ClipStudioing.open(r, c) },
            ), top = true)
            KeyRow(listOf(
                extract,
                SheetKey(if (saving) "Saving…" else "Save to phone", Icons.Outlined.FileDownload, working = saving) {
                    Busy.launch(scope, "save:" + clipKey(r, c)) { saveClipAudio(context, r, c) }
                },
                SheetKey(if (sharing) "Preparing…" else "Share", Icons.Outlined.Share, working = sharing, onClick = onShare),
            ), top = false)
        }
        // the original video, once there's one: ready on the PC (with Download to phone), on its way, or on this phone
        if (pv != null) when {
            onPhone != null -> StateLine(Icons.Outlined.Smartphone, Tints.ok, "Original video on this phone", onPhone.name.ifBlank { "In OBS Director › Videos" })
            arriving != null -> StateLine(Icons.Outlined.FileDownload, Tints.blue, "Downloading to this phone", arriving.words, arriving.fraction)
            job?.done == true -> StateLine(Icons.Outlined.CheckCircle, Tints.ok, "Video ready on the PC", "Download it to this phone when you want it",
                action = if (pv.controller) "Download to phone" else null) { downloading = true }
            job?.state == "failed" || job?.state == "missing" -> StateLine(Icons.Outlined.ErrorOutline, Tints.rec, "The video didn't work",
                if (job.state == "missing") "The PC can't find this recording. Check it's in OBS's recordings folder, then Try again."
                else job.error.ifBlank { "Something went wrong on the PC. Try again." })
            job != null && !job.done -> PhoneVideos.wanted.collectAsState().value["${pv.file}|${c.id}"]?.let {
                StateLine(Icons.Outlined.HourglassTop, Tint(T.surfaceHigh, T.text), "Comes to this phone when it's ready", "You don't need to do anything")
            }
        }
        DangerLink("Delete clip", onDelete)
        if (extracting && pv != null) ExtractSheet(pv.file, pv.n, c, pv.fileClip.keptMs, status.recActive && status.file == pv.file, pv.controller,
        onGo = { now -> pv.request(now); if (pv.controller) sending = true }, onDismiss = { extracting = false })
    if (sending && pv != null) SendWhenReadySheet(pv.file, c.id, clipTitle(r, c), pv.fileClip.keptMs) { sending = false }
    if (downloading && pv != null && job?.done == true)
        DownloadSheet(pv.file, c.id, job, c.shortName(), clipTitle(r, c), pv.fileClip.keptMs) { downloading = false }
    }
}

/** One of the clip sheet's six buttons. */
private class SheetKey(val label: String, val icon: ImageVector, val tone: Tint? = null, val enabled: Boolean = true, val working: Boolean = false,
                       val progress: Float? = null, val onClick: (() -> Unit)? = null)

/** Three of the clip sheet's buttons as one connected row: the outer corners round, the rest nearly square. */
@Composable
private fun KeyRow(keys: List<SheetKey>, top: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        keys.forEachIndexed { i, k ->
            val big = 24.dp; val small = 8.dp
            val shape = RoundedCornerShape(
                topStart = if (top && i == 0) big else small, topEnd = if (top && i == keys.lastIndex) big else small,
                bottomEnd = if (!top && i == keys.lastIndex) big else small, bottomStart = if (!top && i == 0) big else small)
            val bg = k.tone?.bg ?: T.secondaryContainer
            val ink = if (!k.enabled) T.muted else k.tone?.ink ?: T.onSecondaryContainer
            Box(Modifier.weight(1f).height(84.dp).clip(shape).background(if (k.enabled) bg else T.surfaceHigh)
                .clickable(enabled = k.enabled && !k.working && k.onClick != null, role = Role.Button) { k.onClick?.invoke() }) {
                Column(Modifier.fillMaxSize().padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (k.working) CircularProgressIndicator(Modifier.size(22.dp), color = ink, strokeWidth = 2.5.dp)
                    else Icon(k.icon, null, tint = ink, modifier = Modifier.size(22.dp))
                    Text(k.label, style = Type.body.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = ink),
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp), maxLines = 2)
                }
                if (k.progress != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(k.progress.coerceIn(0f, 1f)).height(3.dp).background(T.primary))
            }
        }
    }
}

/** A line on the clip sheet saying where something stands: done, on its way, waiting or wrong, with its one action if any. */
@Composable
private fun StateLine(icon: ImageVector, tone: Tint, title: String, sub: String, fraction: Float? = null, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(tone.bg).padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, tint = tone.ink, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.row.copy(color = tone.ink))
                Text(sub, style = Type.meta.copy(color = tone.ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (fraction != null) androidx.compose.material3.LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = tone.ink, trackColor = T.surface)
        if (action != null) Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(T.primary)
            .clickable(role = Role.Button, onClick = onAction), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            Icon(Icons.Outlined.FileDownload, null, tint = T.onPrimary, modifier = Modifier.size(22.dp))
            Text(action, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimary))
        }
    }
}

/** A sheet's one main action: a 64 dp primary button with 20 dp corners. */
@Composable
private fun SheetMainButton(label: String, icon: ImageVector, enabled: Boolean = true, working: Boolean = false, onClick: () -> Unit) {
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
    var voice by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf(initialTags) }
    var fresh by remember { mutableStateOf("") }
    // the built-in tags, then any typed before, then this clip's own
    val choices = distinctTags(Tag.entries.map { it.id } + tags + initialTags + usedTags)
    fun addFresh() {
        val t = fresh.trim().take(24)
        if (t.isNotEmpty() && !hasTag(tags, t)) tags = tags + (choices.firstOrNull { tagLabel(it).equals(t, ignoreCase = true) } ?: t)  // the spelling already in use
        fresh = ""
    }
    // the note: a pill field with the mic inside it
    PillField(text, { text = it.take(140) }, "Note for this clip") {
        VoiceButton(onText = { text = if (text.isBlank()) it else "$text $it" }, onStatus = { voice = it }, outlined = false)
    }
    if (voice.isNotEmpty()) Text(voice, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 8.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite })
    Text("Tags", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary), modifier = Modifier.padding(start = 4.dp, top = 4.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { t -> val on = hasTag(tags, t); TagPill(tagLabel(t), on) { tags = if (on) tags.filterNot { tagLabel(it).equals(tagLabel(t), ignoreCase = true) } else tags + t } }
    }
    // a tag of its own, added with the tonal Add inside the pill (or the keyboard's Done)
    PillField(fresh, { fresh = it.take(24) }, "New tag, such as Sermon",
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { addFresh() })) {
        Text("Add", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (fresh.isNotBlank()) T.onSecondaryContainer else T.muted),
            modifier = Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (fresh.isNotBlank()) T.secondaryContainer else Color.Transparent)
                .clickable(enabled = fresh.isNotBlank(), role = Role.Button) { addFresh() }.padding(horizontal = 18.dp).wrapContentHeight())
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

/**
 * The clip's sound and its repair, shown only when there is something to say: how much of the
 * phone's copy dropped out and where the sound comes from. Repair appears only when it can repair
 * (the OBS recording synced, on track 1, lined up); when the recording isn't on the phone yet the
 * one action is Sync it; otherwise the line says why it can't, with no button.
 */
@Composable
private fun SoundSource(r: Recording, c: Clip) {
    val syncs by dev.sharptalons.obsdirector.core.SyncManager.syncs.collectAsState()
    val link by Director.link.collectAsState()
    val spans = r.obs.filter { it.fromMs < c.endMs && it.toMs > c.startMs }
    val synced = spans.mapNotNull { syncs[it.file] }.firstOrNull { it.state == dev.sharptalons.obsdirector.core.Sync.SYNCED }
    val drops = dev.sharptalons.obsdirector.core.ClipRepair.dropoutMs(c, r)
    val repaired = c.audioSource == "obs" && c.repairedFile.isNotEmpty()
    val waiting = c.audioSource == "obs" && !repaired
    val obsFile = spans.firstOrNull()?.file
    val connected = link == dev.sharptalons.obsdirector.core.LinkState.CONNECTED
    // a clean clip with no OBS recording: nothing to repair or report
    if (spans.isEmpty() && drops == 0L && !repaired) return
    val dropLine = if (drops > 0) "This clip had ${secondsText(drops)} of dropouts. " else ""
    val (line, ink) = when {
        repaired -> "${dropLine}Its sound now comes from the OBS recording." to Tints.ok.ink
        waiting -> "Repairing from the OBS recording…" to Tints.blue.ink
        spans.isEmpty() -> "${dropLine}OBS wasn't recording, so it can't be repaired." to T.text2
        synced == null -> "${dropLine}Sync its OBS recording to repair it." + (if (connected) "" else " Connect to the PC first.") to Tints.amber.ink
        !synced.trackMatchesLive -> "${dropLine}The synced OBS copy is track ${synced.track}, not the mix you hear, so it can't repair this clip." to Tints.amber.ink
        spans.any { it.alignFailed } -> "${dropLine}The OBS copy couldn't be lined up with this clip, so it can't repair it." to Tints.amber.ink
        else -> "${dropLine}The OBS recording is on this phone." to T.text
    }
    // a tonal card: its colour and icon say whether the sound needs anything, the words say what
    val tone = when (ink) { Tints.ok.ink -> Tints.ok; Tints.amber.ink -> Tints.amber; Tints.blue.ink -> Tints.blue; else -> Tint(T.surfaceHigh, T.text) }
    val icon = when (ink) { Tints.ok.ink -> Icons.Outlined.Check; Tints.amber.ink -> Icons.Outlined.Sync; Tints.blue.ink -> Icons.Outlined.Restore; else -> Icons.Outlined.Info }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(tone.bg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(tone.ink.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tone.ink, modifier = Modifier.size(22.dp))
            }
            Text(line, style = Type.row.copy(color = tone.ink), modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        }
        when {
            repaired || waiting -> OutlineButton("Use the phone's sound", modifier = Modifier.fillMaxWidth()) {
                dev.sharptalons.obsdirector.core.RepairManager.choose(r.file, c.id, "live")
                Director.toast("This clip plays the phone's own sound again.")
            }
            spans.isEmpty() -> {}
            synced == null -> if (connected && obsFile != null) OutlineButton("Sync it", Icons.Outlined.Sync, Modifier.fillMaxWidth()) {
                dev.sharptalons.obsdirector.core.SyncManager.want(obsFile, true)
                Director.toast("Syncing the OBS recording. Repair appears here once it's on this phone.")
            }
            !synced.trackMatchesLive || spans.any { it.alignFailed } -> {}
            else -> OutlineButton("Repair", Icons.Outlined.Restore, Modifier.fillMaxWidth()) {
                dev.sharptalons.obsdirector.core.RepairManager.choose(r.file, c.id, "obs")
                Director.toast("Repairing this clip from the OBS recording…")
            }
        }
    }
}

private fun secondsText(ms: Long): String = if (ms < 1000) "${ms} ms" else if (ms < 10_000) "%.1f s".format(ms / 1000.0) else "${ms / 1000} s"

/** One item of the Recordings list with the gap above it: 10 dp between parts, 2 dp between rows of one group. */
private fun androidx.compose.foundation.lazy.LazyListScope.gapItem(key: Any?, gap: androidx.compose.ui.unit.Dp = 10.dp,
    shape: androidx.compose.ui.graphics.Shape? = null, content: @Composable () -> Unit) {
    item(key = key) {
        Box(Modifier.padding(top = gap).let { if (shape != null) it.clip(shape) else it }) { content() }
    }
}

/** A row's corners in its group: round at the group's top and bottom, square where it meets the next row. */
private fun groupShape(i: Int, n: Int): RoundedCornerShape = when {
    n == 1 -> RoundedCornerShape(24.dp)
    i == 0 -> RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    i == n - 1 -> RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
    else -> RoundedCornerShape(0.dp)
}
