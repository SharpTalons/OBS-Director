package dev.sharptalons.obsdirector.ui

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
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Stop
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

private fun dayLabel(at: Long): String = dayText(at) ?: SimpleDateFormat("EEEE d MMM", Locale.getDefault()).format(java.util.Date(at))

private fun clipsText(n: Int) = when (n) { 0 -> "No clips"; 1 -> "1 clip"; else -> "$n clips" }

/** A tag as shown: the built-in ones by their label, anything typed as typed. */
private fun tagLabel(t: String) = Tag.of(t)?.label ?: t

/** Whether [c] matches what was typed in the search box: its note, name or tags. */
private fun clipMatches(c: Clip, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    return listOf(c.note, c.name, c.fullName() ?: "", c.tags.joinToString(" ") { tagLabel(it) }).any { it.lowercase().contains(q) }
}

private fun clipKey(r: Recording, c: Clip) = "${r.file}:${c.id}"

/**
 * When [ms] of an entry's own time happened: the time of day for a session ("19:14:05"), the
 * recording's time for an entry from before 0.9.0 ("00:12:00").
 */
fun clockAt(r: Recording, ms: Long): String =
    if (r.session) SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(r.startedAt + ms)) else Director.tc(ms)

/** A clip's name: "2026-11-28 19-02-11 clip 2 – Choir intro"; older clips go by their note or time. */
fun clipTitle(r: Recording, c: Clip): String = c.fullName() ?: c.note.ifBlank { "Clip at ${clockAt(r, c.startMs)}" }

private fun clipMeta(r: Recording, c: Clip) = "${clipLength(c.lengthMs)} · ${clockAt(r, c.startMs)}" + if (c.recovered) " · saved after the app closed" else ""

private fun mb(bytes: Long) = if (bytes >= 10 shl 20) "${bytes shr 20} MB" else "%.1f MB".format(bytes / 1048576.0)

/**
 * Recordings, in two tabs, kept apart because they are:
 *
 * - **Clips**: recordings of the mix made on this phone, whatever OBS was doing, newest first,
 *   by day. Each has its own Play button; tapping one opens Play, Trim, Note, Share and Delete.
 * - **OBS recordings**: the recordings OBS made on the PC while the phone was connected. They stay
 *   on the PC; Save as AAC has the PC take one's sound out and copies it here to play.
 *
 * A small player shows above the tabs while a clip or an AAC file plays (the live mix is lowered).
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
    @Suppress("UNUSED_VARIABLE") val tick = rememberTicker(1000)

    var undo by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    LaunchedEffect(undo) { if (undo != null) { delay(6000); undo = null } }

    var tab by rememberSaveable { mutableStateOf("clips") }
    var sheetClip by rememberSaveable { mutableStateOf<String?>(null) } // "entry|clip id"
    var sheetObs by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmAll by rememberSaveable { mutableStateOf(false) }
    // finding clips again once there are weeks of them: words from the note, one tag, or only the starred
    var query by rememberSaveable { mutableStateOf("") }
    var tagFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var favOnly by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf<String?>(null) }
    // OBS recordings whose clips are shown under them
    var openClips by rememberSaveable { mutableStateOf(listOf<String>()) }
    val playingKey = if (playback.playing) playback.key else null
    val settings by Prefs.settings.collectAsState()

    // every clip, newest first, with the OBS recording it's in (if any)
    val clips = all.flatMap { r ->
        val inObs = r.obsFiles().flatMap { f -> r.forObsFile(f).clips.map { it.id to f } }.toMap()
        r.clips.map { c -> Triple(r, c, inObs[c.id]) }
    }.sortedByDescending { it.second.createdAt }
    val tagsInUse = clips.flatMap { it.second.tags }.distinct().sortedBy { tagLabel(it).lowercase() }
    val filtering = query.isNotBlank() || tagFilter != null || favOnly
    val shown = clips.filter { (_, c, _) -> (!favOnly || c.favourite) && (tagFilter == null || tagFilter in c.tags) && clipMatches(c, query) }
    val obs = Director.obsRecordings(all, status)
    val connected = link == dev.sharptalons.obsdirector.core.LinkState.CONNECTED

    /** Off the list: at once with Undo; asks first if its sound is on the phone, as that goes too. */
    fun remove(file: String) {
        if (Director.aacFile(file).exists()) { confirmRemove = file; return }
        Director.removeObs(file)
        undo = "Removed from the list" to { Director.restoreObs(file) }
    }

    Box(modifier) {
        LazyColumn(Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (undo != null) 80.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            top?.let { t -> item { t() } }
            item(key = "title") { ScreenTitle("Recordings") }
            item(key = "tabs") {
                Row(Modifier.fillMaxWidth().clip(CircleShape).background(T.surface).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(Triple("clips", "Clips", clips.size), Triple("obs", "OBS", obs.size)).forEach { (id, label, n) ->
                        val on = tab == id
                        Row(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(if (on) T.blue else Color.Transparent)
                            .clickable(role = Role.Tab) { tab = id }.semantics { selected = on; contentDescription = "$label, $n" },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Text(label, style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (on) Color.White else T.text2))
                            Spacer(Modifier.width(8.dp))
                            Text("$n", style = Type.label.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = if (on) Color.White else T.text2),
                                modifier = Modifier.clip(CircleShape).background(if (on) Color.White.copy(alpha = 0.18f) else T.raised).padding(horizontal = 8.dp, vertical = 1.dp))
                        }
                    }
                }
            }
            if (tab == "clips") {
                if (clips.isEmpty()) item(key = "clips-empty") {
                    EmptyNote("No clips yet", "Tap Start clip on Monitor. It records the mix on this phone, whether or not OBS is recording.")
                }
                if (clips.isNotEmpty()) item(key = "filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(query, { query = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, colors = fieldColors(), textStyle = Type.body,
                            label = { Text("Search notes and tags") }, leadingIcon = { Icon(Icons.Outlined.Search, null, tint = T.muted) },
                            trailingIcon = if (query.isNotEmpty()) {
                                {
                                    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { query = "" }.semantics { contentDescription = "Clear the search" }, contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.Close, null, tint = T.text2)
                                    }
                                }
                            } else null)
                        if (clips.any { it.second.favourite } || tagsInUse.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TagPill("Starred", favOnly, Icons.Outlined.Star) { favOnly = !favOnly }
                            tagsInUse.forEach { t -> TagPill(tagLabel(t), tagFilter == t) { tagFilter = if (tagFilter == t) null else t } }
                        }
                    }
                }
                if (clips.isNotEmpty() && shown.isEmpty()) item(key = "clips-none") {
                    EmptyNote("No clips match", "Nothing fits what you typed or chose. Clear the search or the filter to see every clip.")
                }
                shown.groupBy { dayLabel(it.second.createdAt) }.forEach { (day, list) ->
                    item(key = "day-$day") {
                        Column {
                            GroupLabel(day.uppercase(), T.muted, Modifier.padding(top = 0.dp))
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(T.surface)) {
                                list.forEachIndexed { i, (r, c, file) ->
                                    if (i > 0) HorizontalDivider(color = T.rule, modifier = Modifier.padding(start = 72.dp))
                                    val key = clipKey(r, c)
                                    val live = file != null && status.recActive && file == status.file
                                    ClipRow(r, c, playing = playingKey == key,
                                        // colour only for the exceptions: red while OBS still records it, amber when no OBS recording has it
                                        where = when { live -> "OBS recording now" to Tints.rec.ink; file != null -> "In the OBS recording" to T.muted; else -> "Not in an OBS recording" to Tints.amber.ink },
                                        obsFile = file,
                                        onPlay = { if (playingKey == key) ClipPlayer.stop() else playClip(r, c, key) },
                                        onOpen = { sheetClip = "${r.file}|${c.id}" })
                                }
                            }
                        }
                    }
                }
                if (clips.isNotEmpty() && !filtering) item(key = "delete-all") { DangerLink("Delete all clips") { confirmAll = true } }
            } else {
                item(key = "obs-auto") {
                    // the sound of each recording, on this phone moments after it stops, without tapping Save
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(T.surface)
                        .toggleable(settings.syncDefault, role = Role.Switch) { on -> Prefs.update { it.copy(syncDefault = on) } }
                        .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Auto-save to this phone", style = Type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium))
                            Text("Each recording's sound comes here when OBS stops", style = Type.small.copy(fontSize = 12.sp))
                        }
                        Spacer(Modifier.width(10.dp))
                        DSwitch(settings.syncDefault, { on -> Prefs.update { it.copy(syncDefault = on) } })
                    }
                }
                if (obs.isEmpty()) item(key = "obs-empty") {
                    EmptyNote("No OBS recordings", "Recordings OBS makes while this phone is connected show up here. They stay on the PC; tap ⬇ to save one's sound here.")
                }
                obs.groupBy { dayLabel(it.startedAt) }.forEach { (day, list) ->
                    item(key = "obs-day-$day") {
                        Column {
                            GroupLabel(day.uppercase(), T.muted, Modifier.padding(top = 0.dp))
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(T.surface)) {
                                list.forEachIndexed { i, o ->
                                    if (i > 0) HorizontalDivider(color = T.rule, modifier = Modifier.padding(start = 72.dp))
                                    val its = clips.filter { it.third == o.file }.sortedBy { it.second.createdAt }
                                    val v = obsView(o, jobs[o.file], syncs[o.file], syncPaused, connected, Director.aacFile(o.file).exists(), 0)
                                    val action = {
                                        when (v.action) {
                                            ObsAction.PLAY -> if (playingKey == "aac:${o.file}") ClipPlayer.stop() else playAac(o.file)
                                            ObsAction.SAVE, ObsAction.RETRY -> dev.sharptalons.obsdirector.core.SyncManager.want(o.file, true)
                                            ObsAction.STOP -> if (jobs[o.file] != null) Director.cancelAac(o.file) else dev.sharptalons.obsdirector.core.SyncManager.want(o.file, false)
                                            ObsAction.NONE -> {}
                                        }
                                    }
                                    val showing = o.file in openClips
                                    // the PC it was made on: from its clips, else the last PC this phone used
                                    val pc = its.firstNotNullOfOrNull { (r, c, _) -> c.pc.ifBlank { r.savedOnPc } }
                                        ?: settings.lastPcName.ifBlank { "OBS PC" }
                                    ObsRow(o, v, pc, playing = playingKey == "aac:${o.file}", clipCount = its.size, clipsOpen = showing,
                                        onAction = action,
                                        // a tap opens it, as on Clips; only the round button plays
                                        onTap = { sheetObs = o.file },
                                        onClips = { openClips = if (showing) openClips - o.file else openClips + o.file })
                                    // its clips, to play or work on right here
                                    if (showing) Column(Modifier.fillMaxWidth().background(T.sunken)) {
                                        its.forEachIndexed { k, (r, c, _) ->
                                            if (k > 0) HorizontalDivider(color = T.rule, modifier = Modifier.padding(start = 88.dp))
                                            val key = clipKey(r, c)
                                            Box(Modifier.padding(start = 16.dp)) {
                                                ClipRow(r, c, playing = playingKey == key, where = null, obsFile = o.file, inRecording = true,
                                                    onPlay = { if (playingKey == key) ClipPlayer.stop() else playClip(r, c, key) },
                                                    onOpen = { sheetClip = "${r.file}|${c.id}" })
                                            }
                                        }
                                    }
                                }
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
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(T.text)
                    .semantics { liveRegion = LiveRegionMode.Polite }.padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(text, style = Type.body.copy(color = Color.Black, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                    Text("Undo", style = Type.body.copy(color = T.blue, fontWeight = FontWeight.Bold),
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
            onPlay = { playClip(r, c, clipKey(r, c)); sheetClip = null },
            onShare = { scope.launch { shareClipAudio(context, r, c) }; sheetClip = null },
            onExport = { scope.launch { exportClip(context, r, c) }; sheetClip = null },
            onDelete = {
                if (playingKey == clipKey(r, c)) ClipPlayer.stop()
                ClipStore.removeClip(r.file, c.id)
                undo = "Clip deleted" to { ClipStore.addClip(r.file, c) }
                sheetClip = null
            },
            onDismiss = { sheetClip = null })
    }
    // and one for an OBS recording: play or save it, its clip lists, share, and take it off the list
    sheetObs?.let { file ->
        val o = obs.firstOrNull { it.file == file }
        if (o == null) LaunchedEffect(file) { sheetObs = null }
        else {
            val v = obsView(o, jobs[o.file], syncs[o.file], syncPaused, connected, Director.aacFile(o.file).exists(), clips.count { it.third == o.file })
            ObsSheet(o, v, all, playing = playingKey == "aac:${o.file}",
                onPlay = { playAac(o.file); sheetObs = null },
                onSave = { dev.sharptalons.obsdirector.core.SyncManager.want(o.file, true); sheetObs = null },
                onRemove = { sheetObs = null; remove(o.file) },
                onDismiss = { sheetObs = null })
        }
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
    if (confirmAll) ConfirmDelete(
        title = "Delete all clips?",
        body = "Removes every clip, note and saved mix audio from this phone. The OBS recordings on the PC, and AAC files saved here, aren't touched. " +
            "Clipping carries on.",
        onConfirm = { ClipPlayer.stop(); ClipStore.clearAll(); Director.toast("All clips deleted") },
        onDone = { confirmAll = false },
    )
}

/** A quiet card for an empty list: what goes here, and how it gets there. */
@Composable
private fun EmptyNote(title: String, body: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(T.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = Type.body.copy(fontWeight = FontWeight.Medium))
        Text(body, style = Type.small.copy(fontSize = 13.sp))
    }
}

/** The round button at the start of a row. */
@Composable
private fun RowButton(icon: ImageVector, description: String, on: Boolean = false, enabled: Boolean = true, progress: Float? = null, onClick: () -> Unit) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        if (progress != null) androidx.compose.material3.CircularProgressIndicator(
            progress = { progress.coerceIn(0.02f, 1f) }, modifier = Modifier.size(48.dp), color = T.accent, trackColor = T.raised, strokeWidth = 3.dp)
        Box(Modifier.size(if (progress != null) 38.dp else 48.dp).clip(CircleShape).background(if (on) T.accent else T.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = when { on -> T.ground; enabled -> T.text; else -> T.muted }, modifier = Modifier.size(if (progress != null) 20.dp else 24.dp))
        }
    }
}

/**
 * One clip, in three short lines: the PC it was made with, the OBS recording it belongs to, and
 * the clip itself with its length and time. A dot before the PC says if it's in an OBS recording
 * (green), in one that's still running (red), or has the clean sound from OBS. Tap the row for
 * everything else.
 */
@Composable
private fun ClipRow(r: Recording, c: Clip, playing: Boolean, where: Pair<String, Color>?, obsFile: String?, inRecording: Boolean = false,
                    onPlay: () -> Unit, onOpen: () -> Unit) {
    val pc = c.pc.ifBlank { r.savedOnPc ?: Prefs.settings.value.lastPcName }.ifBlank { "OBS PC" }
    val recording = c.name.ifBlank { obsFile?.substringBeforeLast('.') ?: "" }.ifBlank { "Not in an OBS recording" }
    val third = c.shortName() + " · " + clipLength(c.lengthMs) + " · " + clockAt(r, c.startMs) + if (c.recovered) " · saved after the app closed" else ""
    val clean = c.audioSource == "obs" && c.repairedFile.isNotEmpty()
    val tagLine = c.tags.joinToString("  ") { "#" + tagLabel(it) }
    val status = if (clean) "Clean sound from OBS" to Tints.ok.ink else where
    Row(Modifier.fillMaxWidth().background(if (playing) Tints.blue.bg else if (inRecording) T.sunken else T.surface)
        .clickable(role = Role.Button, onClickLabel = "Open") { onOpen() }
        .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(if (inRecording) null else pc, if (inRecording) null else recording, third, status?.first).joinToString(", ") }
        .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        RowButton(if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, (if (playing) "Stop " else "Play ") + clipTitle(r, c), on = playing, onClick = onPlay)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (inRecording) {
                // under its recording: just the clip, its length and time
                Text(c.shortName(), style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clipLength(c.lengthMs) + " · " + clockAt(r, c.startMs) + (if (status != null) " · " + status.first else "") +
                    (if (c.recovered) " · saved after the app closed" else ""),
                    style = Type.small.copy(fontSize = 12.sp, color = if (status != null) status.second else T.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                // PC and recording small, the clip in bold, then its time and state in words
                Text("$pc · $recording", style = Type.small.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(c.shortName() + " · " + clipLength(c.lengthMs), style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clockAt(r, c.startMs) + (if (status != null) " · " + status.first else "") + (if (c.recovered) " · saved after the app closed" else ""),
                    style = Type.small.copy(fontSize = 12.sp, color = status?.second ?: T.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (tagLine.isNotEmpty()) Text(tagLine, style = Type.small.copy(fontSize = 12.sp, color = Tints.blue.ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (c.favourite) Icon(Icons.Outlined.Star, "Starred", tint = Tints.amber.ink, modifier = Modifier.size(20.dp))
        Icon(Icons.Outlined.ChevronRight, null, tint = T.muted, modifier = Modifier.size(20.dp))
    }
}

/** A small pill that filters or marks: on when chosen. */
@Composable
private fun TagPill(label: String, on: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(Modifier.heightIn(min = 40.dp).clip(CircleShape).background(if (on) T.blue else T.raised)
        .toggleable(value = on, role = Role.Checkbox, onValueChange = { onClick() }).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, null, tint = if (on) Color.White else T.text2, modifier = Modifier.size(16.dp))
        Text(label, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (on) Color.White else T.text2), maxLines = 1)
    }
}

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
 * One OBS recording: the PC it was made on, its name, then its time, length and where its sound
 * is, in words. Its round button plays, saves, stops a save or tries again; a tap on the row opens
 * it, as a clip row does. A recording with clips has a clips button that shows them underneath.
 */
@Composable
private fun ObsRow(o: ObsRecording, v: ObsView, pc: String, playing: Boolean, clipCount: Int, clipsOpen: Boolean,
                   onAction: () -> Unit, onTap: () -> Unit, onClips: () -> Unit) {
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(o.startedAt))
    // the state first, so a narrow phone cuts the time, not where the sound is
    val third = v.line + " · " + time + " · " + Director.len(o.durationMs) + (if (o.live) " so far" else "")
    Row(Modifier.fillMaxWidth().background(if (playing) Tints.blue.bg else T.surface)
        .clickable(role = Role.Button, onClickLabel = "Open") { onTap() }
        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (o.live) Box(Modifier.size(48.dp).clip(CircleShape).background(Tints.rec.bg).semantics { contentDescription = "Recording now" }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(T.negative))
        } else when (v.action) {
            ObsAction.PLAY -> RowButton(if (playing) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, (if (playing) "Stop " else "Play ") + o.baseName, on = playing, onClick = onAction)
            ObsAction.STOP -> RowButton(Icons.Outlined.Close, "Stop saving ${o.baseName}", progress = v.progress ?: 0f, onClick = onAction)
            ObsAction.RETRY -> RowButton(Icons.Outlined.Sync, "Try saving ${o.baseName} again", enabled = v.enabled, onClick = onAction)
            else -> RowButton(Icons.Outlined.FileDownload, "Save ${o.baseName} to this phone", enabled = v.enabled, onClick = onAction)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(pc, style = Type.small.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(o.baseName, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            // where its sound is, in words; the colour only backs it up
            Text(third, style = Type.small.copy(fontSize = 12.sp, color = if (o.live) Tints.rec.ink else v.lineColor), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            // its clips: a 48 dp tap area around a smaller pill
            if (clipCount > 0) Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClickLabel = if (clipsOpen) "Hide clips" else "Show clips") { onClips() }
                .semantics { stateDescription = if (clipsOpen) "Shown" else "Hidden" }, contentAlignment = Alignment.CenterStart) {
                // grey: red stays for recording now, Stop and Delete
                Row(Modifier.height(32.dp).clip(CircleShape).background(T.raised).padding(start = 12.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(clipsText(clipCount), style = Type.label.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = T.text2))
                    Icon(if (clipsOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = T.text2, modifier = Modifier.size(18.dp))
                }
            }
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.ChevronRight, null, tint = T.muted) }
    }
}

/** "4:05", or "1:02:09" past an hour. */
private fun playTime(ms: Long): String {
    val t = ms / 1000
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}

/**
 * The player above the tabs while a clip or an AAC file plays: which, pause, stop, and a bar to
 * move through it. It belongs to the app's frame, so it stays on every tab until the sound ends.
 */
@Composable
fun MiniPlayer() {
    val p by ClipPlayer.playback.collectAsState()
    if (!p.playing || !p.key.contains(':')) return
    val all by ClipStore.recordings.collectAsState()
    Box(Modifier.padding(bottom = 6.dp)) { MiniPlayerBar(all, p) }
}

@Composable
private fun MiniPlayerBar(all: List<Recording>, p: ClipPlayer.State) {
    val title = if (p.key.startsWith("aac:")) p.key.removePrefix("aac:").substringBeforeLast('.') + ".m4a" else {
        val r = all.firstOrNull { p.key.startsWith(it.file + ":") }
        val c = r?.clips?.firstOrNull { clipKey(r, it) == p.key }
        if (r != null && c != null) clipTitle(r, c) else "Playing"
    }
    val span = (p.toMs - p.fromMs).coerceAtLeast(1)
    // while the bar is dragged it shows where it will go; the sound moves there on release
    var scrub by remember(p.key) { mutableStateOf<Float?>(null) }
    val done = scrub?.toLong() ?: (p.posMs - p.fromMs).coerceIn(0, span)
    val duck = Prefs.settings.collectAsState().value.duckPct
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.raised)) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (p.paused) "Paused · live mix at full level" else "Live mix lowered $duck%", style = Type.small.copy(fontSize = 12.sp, color = T.text2))
            }
            Box(Modifier.size(48.dp).clip(CircleShape).background(T.accent).clickable(role = Role.Button) { ClipPlayer.toggle() }
                .semantics { contentDescription = if (p.paused) "Play" else "Pause" }, contentAlignment = Alignment.Center) {
                Icon(if (p.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, null, tint = T.ground)
            }
            Box(Modifier.size(48.dp).clip(CircleShape).background(T.control).clickable(role = Role.Button) { ClipPlayer.stop() }
                .semantics { contentDescription = "Stop" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Stop, null, tint = T.text)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(playTime(done), style = Type.mono.copy(fontSize = 12.sp, color = T.text2))
            Slider(done.toFloat(), { scrub = it }, Modifier.weight(1f).semantics { contentDescription = "Position in $title" },
                valueRange = 0f..span.toFloat(),
                onValueChangeFinished = { scrub?.let { ClipPlayer.seek(p.fromMs + it.toLong()) }; scrub = null },
                colors = SliderDefaults.colors(thumbColor = T.text, activeTrackColor = T.accent, inactiveTrackColor = T.control))
            Text(playTime(span), style = Type.mono.copy(fontSize = 12.sp, color = T.text2))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipSheet(r: Recording, c: Clip, playing: Boolean, onPlay: () -> Unit, onShare: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var mode by rememberSaveable(c.id) { mutableStateOf("clip") } // clip, trim, note
    val all by ClipStore.recordings.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(when (mode) { "trim" -> "Edit clip"; "note" -> "Note and tags"; else -> clipTitle(r, c) },
                        style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                    Text((if (mode == "clip") "" else clipTitle(r, c) + " · ") + clipMeta(r, c) + " · " + dayLabel(c.createdAt), style = Type.small.copy(fontSize = 13.sp))
                }
                // the star: one tap, so the best clips are easy to find again
                if (mode == "clip") Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Checkbox) {
                    ClipStore.updateClip(r.file, c.copy(favourite = !c.favourite))
                }.semantics { contentDescription = if (c.favourite) "Starred. Tap to remove the star" else "Star this clip" }, contentAlignment = Alignment.Center) {
                    Icon(if (c.favourite) Icons.Outlined.Star else Icons.Outlined.StarBorder, null, tint = if (c.favourite) Tints.amber.ink else T.text2, modifier = Modifier.size(26.dp))
                }
            }
            when (mode) {
                "trim" -> TrimPanel(r, c, onDone = { mode = "clip" })
                "note" -> NoteEditor(c.note, c.tags, all.flatMap { rec -> rec.clips.flatMap { it.tags } }.distinct(), onSave = { t, tags ->
                    ClipStore.updateClip(r.file, c.copy(note = t.trim(), tags = tags))
                    Director.toast("Saved")
                    mode = "clip"
                }, onCancel = { mode = "clip" })
                else -> {
                    PrimaryButton(if (playing) "Playing…" else "Play clip", Icons.Outlined.PlayArrow, Modifier.fillMaxWidth(), height = 52.dp, onClick = onPlay)
                    if (c.note.isNotBlank() || c.tags.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (c.note.isNotBlank()) Text(c.note.trim(), style = Type.body.copy(fontSize = 15.sp))
                        if (c.tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            c.tags.forEach { Text("#" + tagLabel(it), style = Type.small.copy(fontSize = 13.sp, color = Tints.blue.ink)) }
                        }
                    }
                    SoundSource(r, c)
                    // change it, then send it away: Share and Export both use the clip as it is now
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetTile("Edit", Icons.Outlined.ContentCut, Tints.teal, Modifier.weight(1f)) { mode = "trim" }
                        SheetTile("Note and tags", Icons.Outlined.Edit, Tints.amber, Modifier.weight(1f)) { mode = "note" }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SheetTile("Share", Icons.Outlined.Share, Tints.purple, Modifier.weight(1f), onShare)
                        SheetTile("Export file", Icons.Outlined.FileDownload, Tints.blue, Modifier.weight(1f), onExport)
                    }
                    Text("Export saves the clip as a file in Music › OBS Director. Nothing is saved there by itself.", style = Type.small.copy(fontSize = 12.sp))
                    DangerLink("Delete clip", onDelete)
                }
            }
        }
    }
}

/** Saves the clip, as it is now, into Music › OBS Director and says so. */
private suspend fun exportClip(context: Context, r: Recording, c: Clip) {
    val uri = Exports.saveToMusic(context, r, c)
    Director.toast(if (uri == null) "This clip's sound couldn't be exported." else "Exported to Music › OBS Director")
}

@Composable
private fun SheetTile(label: String, icon: ImageVector, tint: Tint, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(76.dp).clip(RoundedCornerShape(14.dp)).background(tint.bg).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint.ink, modifier = Modifier.size(22.dp))
        Text(label, style = Type.body.copy(fontSize = 14.sp, color = tint.ink, fontWeight = FontWeight.Medium), modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * The clip editor. The sound of the clip with 15 s either side, the kept part lit, a handle at
 * each end and a white playhead.
 *
 * - **Ends:** drag a handle; it settles in the nearest pause ([Trim.snap]) and plays a moment there,
 *   so you hear the cut. Or place the playhead and use Start here / End here. ‹ › nudge the chosen end.
 * - **Playhead:** tap anywhere, or drag along the time strip under the sound, to put it there; while
 *   playing, the sound moves with it. The transport plays from it and skips 5 s.
 * - **Whole clip:** drag the lit part to move it, keeping its length.
 * - **Zoom:** in and out around the playhead, to place an end exactly.
 * Nothing changes until Save.
 */
@Composable
private fun TrimPanel(r: Recording, c: Clip, onDone: () -> Unit) {
    // opening the editor stops whatever was playing (a clip, a recording), so only the editor sounds,
    // and turns the live mix off: it stays off until it's switched on again on Monitor. The clip
    // that's recording and the saved sound carry on underneath.
    LaunchedEffect(c.id) {
        if (ClipPlayer.playback.value.playing && ClipPlayer.playback.value.key != "trim") ClipPlayer.stop()
        if (Director.listening.value) Director.setListening(false)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var start by remember(c.id) { mutableLongStateOf(c.startMs) }
    var end by remember(c.id) { mutableLongStateOf(c.endMs) }
    var active by remember(c.id) { mutableStateOf("start") } // the end ‹ › moves
    var head by remember(c.id) { mutableLongStateOf(c.startMs) }
    val playback by ClipPlayer.playback.collectAsState()
    val envelope = dev.sharptalons.obsdirector.core.RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope)
    val duration = Director.liveLengthMs(r.file) ?: r.durationMs.coerceAtLeast(envelope.size * Trim.ENVELOPE_MS)
    // the view: the clip with 15 s either side, widened when an end is dragged to its side, or zoomed
    var view by remember(c.id) { mutableStateOf(Trim.window(c.startMs, c.endMs, duration)) }
    val trimPlaying = playback.playing && playback.key == "trim"
    val sounding = trimPlaying && !playback.paused
    var scrubbing by remember { mutableStateOf(false) }
    // the playhead follows the sound while it plays
    LaunchedEffect(playback.posMs, trimPlaying) { if (trimPlaying && !scrubbing) head = playback.posMs }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val grab = with(density) { 28.dp.toPx() }
    val rulerH = with(density) { 22.dp.toPx() }
    val measurer = rememberTextMeasurer()
    val rulerStyle = Type.mono.copy(fontSize = 11.sp, color = T.muted)

    fun hear(edge: String) {
        if (edge == "start") playClip(r, c, "trim", start, minOf(start + 2000, end))
        else if (edge == "end") playClip(r, c, "trim", maxOf(start, end - 2000), end)
    }
    fun settle(edge: String) {
        if (edge == "start") start = Trim.moveStart(start, end, Trim.snap(start, envelope))
        if (edge == "end") end = Trim.moveEnd(start, end, Trim.snap(end, envelope), duration)
        // an end pushed to the side of the view: show more
        if (start - view.first < 1500 || view.last - end < 1500) view = Trim.window(start, end, duration)
    }
    /** Puts the playhead at [ms]; the sound follows if it's playing. */
    fun place(ms: Long) {
        head = ms.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
        if (trimPlaying) ClipPlayer.seek(head)
    }
    fun playFromHead() {
        val from = if (head in view) head else start
        head = from
        playClip(r, c, "trim", view.first, view.last, from)
    }
    fun zoom(factor: Double) {
        val span = ((view.last - view.first) * factor).toLong().coerceIn(4000, maxOf(4000, if (duration > 0) duration else 600_000))
        var a = head - span / 2
        if (duration > 0) a = a.coerceAtMost(duration - span)
        a = a.coerceAtLeast(0)
        view = a..(a + span)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Showing ${clipLength(view.last - view.first)}", style = Type.small.copy(fontSize = 12.sp), modifier = Modifier.weight(1f))
            TrimIcon(Icons.Outlined.ZoomOut, "Zoom out", size = 40.dp) { zoom(2.0) }
            TrimIcon(Icons.Outlined.ZoomIn, "Zoom in", size = 40.dp, enabled = view.last - view.first > 4000) { zoom(0.5) }
        }
        Canvas(
            Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(12.dp)).background(T.sunken)
                .semantics {
                    contentDescription = "Clip editor. Keeps ${clockAt(r, start)} to ${clockAt(r, end)}, ${clipLength(end - start)}. " +
                        "Playhead at ${clockAt(r, head)}. Use the buttons below to move the ends and the playhead."
                }
                .pointerInput(c.id, view, duration) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val w = size.width.toFloat()
                        val span = (view.last - view.first).coerceAtLeast(1)
                        fun msAt(x: Float) = view.first + (x.coerceIn(0f, w) / w * span).toLong()
                        val sx = (start - view.first) / span.toFloat() * w
                        val ex = (end - view.first) / span.toFloat() * w
                        val x0 = down.position.x
                        val inRuler = down.position.y > size.height - rulerH
                        // what was grabbed: an end, the time strip (playhead), the kept part (move it), or elsewhere
                        var target = when {
                            inRuler -> "head"
                            kotlin.math.abs(x0 - sx) <= grab && kotlin.math.abs(x0 - sx) <= kotlin.math.abs(x0 - ex) -> "start"
                            kotlin.math.abs(x0 - ex) <= grab -> "end"
                            x0 > sx && x0 < ex -> "both"
                            else -> "head"
                        }
                        if (target == "start" || target == "end") { active = target; if (sounding) ClipPlayer.stop() }
                        if (target == "head") { scrubbing = true; head = msAt(x0) }
                        val startAt = start
                        var moved = false
                        down.consume()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val x = ch.position.x.coerceIn(0f, w)
                            if (kotlin.math.abs(x - x0) > viewConfiguration.touchSlop) moved = true
                            if (moved) when (target) {
                                "start" -> start = Trim.moveStart(start, end, msAt(x))
                                "end" -> end = Trim.moveEnd(start, end, msAt(x), duration)
                                "head" -> head = msAt(x)
                                "both" -> {
                                    if (sounding) ClipPlayer.stop()
                                    val len = end - start
                                    start = Trim.moveBoth(startAt, startAt + len, ((x - x0) / w * span).toLong(), duration)
                                    end = start + len
                                }
                            }
                            ch.consume()
                        }
                        // a tap that didn't drag anything puts the playhead there
                        if (!moved && target == "both") target = "head"
                        when (target) {
                            "start", "end" -> if (moved) { settle(target); hear(target) }
                            "head" -> { scrubbing = false; place(if (moved) head else msAt(x0)) }
                        }
                    }
                },
        ) {
            val span = (view.last - view.first).coerceAtLeast(1)
            val waveH = size.height - rulerH
            fun xAt(ms: Long) = (ms - view.first) / span.toFloat() * size.width
            val sx = xAt(start); val ex = xAt(end)
            // outside the clip is dimmed, the kept part lit
            drawRect(Tints.teal.bg, Offset(sx, 0f), Size(ex - sx, waveH))
            val bars = (size.width / 5f).toInt().coerceAtLeast(20)
            val bw = size.width / bars
            for (k in 0 until bars) {
                val t = view.first + span * k / bars
                val a = (envelope.getOrNull((t / Trim.ENVELOPE_MS).toInt()) ?: 0.08f).coerceIn(0.06f, 1f)
                val h = a * waveH * 0.78f
                drawRect(if (t in start..end) Tints.teal.ink else T.waveform, Offset(k * bw + bw * 0.2f, (waveH - h) / 2), Size(bw * 0.6f, h))
            }
            // the time strip: a tick every step, a time under every other one
            drawRect(T.raised, Offset(0f, waveH), Size(size.width, rulerH))
            val step = listOf(1000L, 2000L, 5000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L)
                .firstOrNull { size.width * it / span >= 28.dp.toPx() } ?: 600_000L
            var t = (view.first / step + 1) * step
            var n = (view.first / step + 1)
            while (t < view.last) {
                val x = xAt(t)
                val major = n % 2 == 0L
                drawRect(T.muted, Offset(x - 0.5f, waveH), Size(1f, if (major) 6.dp.toPx() else 3.dp.toPx()))
                if (major) {
                    val label = clockAt(r, t).let { if (it.length >= 8) it.substring(3) else it }
                    val m = measurer.measure(label, rulerStyle)
                    val lx = (x - m.size.width / 2).coerceIn(0f, size.width - m.size.width)
                    drawText(m, topLeft = Offset(lx, waveH + 7.dp.toPx()))
                }
                t += step; n++
            }
            // the two handles: a line with a grip, brighter for the end ‹ › moves
            for ((x, which) in listOf(sx to "start", ex to "end")) {
                val col = if (active == which) T.text else Tints.teal.ink
                val line = 2.dp.toPx(); val gw = 12.dp.toPx(); val gh = 34.dp.toPx()
                drawRect(col, Offset(x - line / 2, 0f), Size(line, waveH))
                drawRoundRect(col, Offset(x - gw / 2, waveH / 2 - gh / 2), Size(gw, gh), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                for (k in listOf(-2.5f, 2.5f)) drawRect(T.sunken, Offset(x + k.dp.toPx() - 0.5.dp.toPx(), waveH / 2 - 8.dp.toPx()), Size(1.dp.toPx(), 16.dp.toPx()))
            }
            // the playhead: a line through the sound with a knob on the time strip
            if (head in view) {
                val px = xAt(head)
                drawRect(Color.White, Offset(px - 1f, 0f), Size(2f, size.height))
                drawCircle(Color.White, 6.dp.toPx(), Offset(px, waveH + rulerH / 2))
                val tri = androidx.compose.ui.graphics.Path().apply {
                    moveTo(px - 6.dp.toPx(), 0f); lineTo(px + 6.dp.toPx(), 0f); lineTo(px, 7.dp.toPx()); close()
                }
                drawPath(tri, Color.White)
            }
        }
        // the two ends, and the playhead between them
        Row(verticalAlignment = Alignment.CenterVertically) {
            EdgeTime("Start", clockAt(r, start), active == "start", Modifier.weight(1f)) { active = "start" }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(clockAt(r, head), style = Type.mono.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = T.text))
                Text("Length ${clipLength(end - start)}", style = Type.small.copy(fontSize = 12.sp))
            }
            EdgeTime("End", clockAt(r, end), active == "end", Modifier.weight(1f), alignEnd = true) { active = "end" }
        }
        // play from the playhead, skip, go to the ends
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            TrimIcon(Icons.Outlined.FirstPage, "Go to the start") { place(start); if (view.first > start) view = Trim.window(start, end, duration) }
            TrimIcon(Icons.Outlined.Replay5, "Back 5 seconds") { place(maxOf(view.first, head - 5000)) }
            Box(Modifier.size(60.dp).clip(CircleShape).background(T.accent)
                .clickable(role = Role.Button) { when { sounding -> ClipPlayer.pause(); trimPlaying -> ClipPlayer.resume(); else -> playFromHead() } }
                .semantics { contentDescription = if (sounding) "Pause" else "Play from the playhead" }, contentAlignment = Alignment.Center) {
                Icon(if (sounding) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.ground, modifier = Modifier.size(30.dp))
            }
            TrimIcon(Icons.Outlined.Forward5, "Forward 5 seconds") { place(minOf(view.last, head + 5000)) }
            // a few seconds before the end, to hear how it ends
            TrimIcon(Icons.Outlined.LastPage, "Go to the end") { place(maxOf(start, end - 3000)) }
        }
        // set the ends from the playhead, or nudge the chosen end
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val which = if (active == "start") "start" else "end"
            EditTool(Icons.Outlined.AlignHorizontalLeft, "Start here", Modifier.weight(1f), enabled = head < end - Trim.MIN_MS + 1) {
                start = Trim.moveStart(start, end, head); active = "start"
            }
            EditTool(Icons.Outlined.ChevronLeft, (if (which == "start") "Start" else "End") + " −0.5 s", Modifier.weight(1f), description = "Move the $which half a second earlier") {
                if (active == "start") start = Trim.moveStart(start, end, start - 500) else end = Trim.moveEnd(start, end, end - 500, duration)
                hear(active)
            }
            EditTool(Icons.Outlined.ChevronRight, (if (which == "start") "Start" else "End") + " +0.5 s", Modifier.weight(1f), description = "Move the $which half a second later") {
                if (active == "start") start = Trim.moveStart(start, end, start + 500) else end = Trim.moveEnd(start, end, end + 500, duration)
                hear(active)
            }
            EditTool(Icons.Outlined.AlignHorizontalRight, "End here", Modifier.weight(1f), enabled = head > start + Trim.MIN_MS - 1) {
                end = Trim.moveEnd(start, end, head, duration); active = "end"
            }
        }
        Text(if (envelope.isEmpty()) "Tap to place the playhead. Drag the ends, or the lit part to move the whole clip. ‹ › move the ${if (active == "start") "start" else "end"}."
            else "Tap to place the playhead. Drag the ends (they settle in the nearest pause), or the lit part to move the whole clip. ‹ › move the ${if (active == "start") "start" else "end"}.",
            style = Type.small.copy(fontSize = 12.sp))
    }
    // send the edit away before saving it, or after: both use the ends as they are on screen now
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlineButton("Share this edit", Icons.Outlined.Share, Modifier.weight(1f)) {
            ClipPlayer.stop()
            scope.launch { shareClipAudio(context, r, c.copy(startMs = start, endMs = end)) }
        }
        OutlineButton("Export this edit", Icons.Outlined.FileDownload, Modifier.weight(1f)) {
            ClipPlayer.stop()
            scope.launch { exportClip(context, r, c.copy(startMs = start, endMs = end)) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlineButton("Reset", Icons.Outlined.Restore, modifier = Modifier.weight(1f), enabled = start != c.startMs || end != c.endMs) {
            start = c.startMs; end = c.endMs; view = Trim.window(c.startMs, c.endMs, duration)
        }
        OutlineButton("Cancel", modifier = Modifier.weight(1f)) { if (trimPlaying) ClipPlayer.stop(); onDone() }
        PrimaryButton("Save", modifier = Modifier.weight(1f)) {
            ClipPlayer.stop()
            ClipStore.updateClip(r.file, c.copy(startMs = start, endMs = end))
            Director.toast("Clip trimmed to ${clipLength(end - start)}")
            onDone()
        }
    }
}

/** A round icon button in the editor's transport. */
@Composable
private fun TrimIcon(icon: ImageVector, label: String, size: Dp = 48.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (enabled) T.text else T.muted, modifier = Modifier.size(if (size < 48.dp) 22.dp else 26.dp))
    }
}

/** An editing button: an icon over a short word. */
@Composable
private fun EditTool(icon: ImageVector, label: String, modifier: Modifier, enabled: Boolean = true, description: String = label, onClick: () -> Unit) {
    Column(
        modifier.height(60.dp).clip(RoundedCornerShape(12.dp)).background(T.raised).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = if (enabled) Tints.teal.ink else T.muted, modifier = Modifier.size(22.dp))
        Text(label, style = Type.small.copy(fontSize = 12.sp, color = if (enabled) T.text else T.muted), modifier = Modifier.padding(top = 2.dp))
    }
}

/** One end's time under the trimmer; the one ±1 s moves is underlined in blue. */
@Composable
private fun EdgeTime(label: String, time: String, active: Boolean, modifier: Modifier, alignEnd: Boolean = false, onPick: () -> Unit) {
    Column(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Fine-tune the ${label.lowercase()}", onClick = onPick)
            .semantics { stateDescription = if (active) "Selected" else "" }.padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.Center,
    ) {
        Text(label, style = Type.small.copy(fontSize = 12.sp, color = if (active) T.accent else T.muted))
        Text(time, style = Type.body.copy(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (active) T.text else T.text2))
        Box(Modifier.width(24.dp).height(2.dp).background(if (active) T.accent else Color.Transparent))
    }
}

/** Everything about an OBS recording: play or save it, share it, its clip lists for the editor, and Remove from list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ObsSheet(o: ObsRecording, v: ObsView, all: List<Recording>, playing: Boolean, onPlay: () -> Unit, onSave: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var saving by remember { mutableStateOf("") }
    var lists by rememberSaveable { mutableStateOf(false) }
    // the clips (or their parts) inside this recording, from every session that overlaps it
    val view = Recording(file = o.file, startedAt = o.startedAt, clips = all.flatMap { it.forObsFile(o.file).clips }.sortedBy { it.startMs })
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val text = Exporter.export(view, saving)
        if (uri != null) runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
            .onSuccess { Director.toast("Saved"); onDismiss() }.onFailure { Director.toast("Couldn't save the file") }
    }
    val aac = Director.aacFile(o.file)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = T.surface) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(o.file, style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                Text(whenText(o.startedAt) + " · " + Director.len(o.durationMs) + " · " + clipsText(view.clips.size), style = Type.small.copy(fontSize = 13.sp))
                Text(v.line + if (aac.exists()) " · " + mb(aac.length()) else "", style = Type.small.copy(fontSize = 13.sp, color = v.lineColor))
            }
            when (v.action) {
                ObsAction.PLAY -> PrimaryButton(if (playing) "Playing…" else "Play", Icons.Outlined.PlayArrow, Modifier.fillMaxWidth(), height = 52.dp, onClick = onPlay)
                ObsAction.SAVE, ObsAction.RETRY -> PrimaryButton(if (v.action == ObsAction.RETRY) "Try again" else "Save to this phone", Icons.Outlined.FileDownload,
                    Modifier.fillMaxWidth(), height = 52.dp, enabled = v.enabled, onClick = onSave)
                else -> {}
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (aac.exists()) SheetTile("Share sound", Icons.Outlined.Share, Tints.purple, Modifier.weight(1f)) { shareAac(context, o.file); onDismiss() }
                if (view.clips.isNotEmpty()) SheetTile("Clip lists", Icons.Outlined.FileDownload, Tints.blue, Modifier.weight(1f)) { lists = !lists }
            }
            if (lists && view.clips.isNotEmpty()) {
                Text("Its clips, in the recording's own times, for the editor. Tap a format to share it, or the arrow to save it.", style = Type.small.copy(fontSize = 13.sp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.sunken)) {
                    exportFormats.forEachIndexed { i, f ->
                        if (i > 0) HorizontalDivider(color = T.rule)
                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f).heightIn(min = 60.dp).clickable(role = Role.Button, onClickLabel = "Share") {
                                dev.sharptalons.obsdirector.MainIntents.openElsewhere(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, Exporter.export(view, f.id)), "Share clips"))
                                onDismiss()
                            }.padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(f.tint.bg), contentAlignment = Alignment.Center) {
                                    Text(f.badge, style = Type.label.copy(fontWeight = FontWeight.Bold, color = f.tint.ink))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(f.label, style = Type.body.copy(fontSize = 15.sp))
                                    Text(f.hint, style = Type.small.copy(fontSize = 12.sp))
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
            Text(if (aac.exists()) "Removing deletes its sound from this phone. The recording itself stays on the PC."
                else "The recording itself stays on the PC.", style = Type.small.copy(fontSize = 12.sp), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** A quiet, full-width red text button, for deleting. */
@Composable
fun DangerLink(text: String, onClick: () -> Unit) {
    Text(text, style = Type.body.copy(color = Tints.rec.ink, fontWeight = FontWeight.Medium), textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick).wrapContentHeight())
}

@Composable
private fun NoteEditor(initial: String, initialTags: List<String>, usedTags: List<String>, onSave: (String, List<String>) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var voice by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf(initialTags) }
    var fresh by remember { mutableStateOf("") }
    // the built-in tags, then any typed before, then this clip's own
    val choices = (Tag.entries.map { it.id } + usedTags + initialTags + tags).distinct()
    fun addFresh() {
        val t = fresh.trim().take(24)
        if (t.isNotEmpty() && tags.none { it.equals(t, ignoreCase = true) }) tags = tags + (Tag.entries.firstOrNull { it.label.equals(t, ignoreCase = true) }?.id ?: t)
        fresh = ""
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, { text = it.take(140) }, Modifier.weight(1f), label = { Text("Note for this clip") }, singleLine = true, colors = fieldColors(), textStyle = Type.body)
        Spacer(Modifier.width(8.dp))
        VoiceButton(onText = { text = if (text.isBlank()) it else "$text $it" }, onStatus = { voice = it })
    }
    if (voice.isNotEmpty()) Text(voice, style = Type.small)
    Text("Tags", style = Type.label.copy(fontSize = 12.sp, color = T.muted))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { t -> TagPill(tagLabel(t), t in tags) { tags = if (t in tags) tags - t else tags + t } }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(fresh, { fresh = it.take(24) }, Modifier.weight(1f), label = { Text("New tag, such as Sermon") }, singleLine = true, colors = fieldColors(), textStyle = Type.body,
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { addFresh() }),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done))
        OutlineButton("Add", modifier = Modifier.width(88.dp), enabled = fresh.isNotBlank()) { addFresh() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlineButton("Cancel", Icons.Outlined.Close, Modifier.weight(1f)) { onCancel() }
        PrimaryButton("Save", modifier = Modifier.weight(1f)) {
            // a tag typed but not added yet is kept too
            val t = fresh.trim().take(24)
            onSave(text, if (t.isNotEmpty() && tags.none { it.equals(t, ignoreCase = true) }) tags + t else tags)
        }
    }
}

private data class Format(val id: String, val badge: String, val label: String, val hint: String, val tint: Tint)

private val exportFormats = listOf(
    Format("Resolve EDL", "EDL", "DaVinci Resolve", "Markers spanning each clip", Tints.blue),
    Format("CSV", "CSV", "Spreadsheet", "Start, end, length and note", Tints.ok),
    Format("Text", "TXT", "Plain list", "To paste into a message", Tints.amber),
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
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.sunken).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(line, style = Type.body.copy(fontSize = 14.sp, color = ink), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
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
