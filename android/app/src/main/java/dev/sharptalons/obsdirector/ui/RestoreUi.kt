package dev.sharptalons.obsdirector.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.sharptalons.obsdirector.core.Clip
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import dev.sharptalons.obsdirector.core.RescueRun
import dev.sharptalons.obsdirector.core.Deleted
import dev.sharptalons.obsdirector.core.ClipKeeper
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RestoreFile
import dev.sharptalons.obsdirector.core.SavedFiles
import dev.sharptalons.obsdirector.core.Sync
import dev.sharptalons.obsdirector.core.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A restore goes on when the screen it was asked on is left. */
private val restoring: CoroutineScope by lazy { MainScope() }

private fun counts(recordings: Int, clips: Int) =
    "$recordings " + (if (recordings == 1) "recording" else "recordings") + ", $clips " + (if (clips == 1) "clip" else "clips")

private fun day(at: Long) = SimpleDateFormat("d MMMM", Locale.getDefault()).format(Date(at))
private fun clock(at: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(at))

/** Whether there is no sound at all on this phone for clip [c]: not in its session, not its own copy. Looks at the phone. */
internal fun noSound(r: Recording, c: Clip): Boolean =
    !r.live && ClipKeeper.fileOf(c) == null && Director.savedClipAudio(r, c, c.startMs, c.endMs).isEmpty()

/**
 * Restore my clips: the restore files found on the phone (date and counts), a tap and a yes brings one back; last, a
 * backup of the person's own choosing.
 */
@Composable
internal fun RestoreSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { looks++; onPauseOrDispose { } }
    val found by produceState<List<RestoreFile.Found>?>(null, looks) { value = RestoreFile.look(context) }
    var chosen by remember { mutableStateOf<RestoreFile.Contents?>(null) }
    val scope = rememberCoroutineScope()
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val own = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openInputStream(uri)?.use(RestoreFile::unpack) }.getOrNull() }
            // a restore file chosen by hand: asked about like the found ones
            if (own != null) {
                val gone = RestoreFile.gone(found.orEmpty())
                chosen = RestoreFile.Contents(own.recordings, Deleted(own.deleted.clips + gone.clips, own.deleted.entries + gone.entries), own.projects, own.media, own.meta)
            } else {
                restoring.launch {
                    val n = dev.sharptalons.obsdirector.core.Backup.restore(context, uri)
                    if (n >= 0) withContext(Dispatchers.IO) { RescueRun.putRight(context.filesDir) }
                    Director.toast(when { n < 0 -> "That file couldn't be restored."; n == 0 -> "Nothing new: this phone has those clips already."; n == 1 -> "Restored 1 clip."; else -> "Restored $n clips." })
                }
                onDismiss()
            }
        }
    }
    MockSheet(onDismiss) {
        SheetTitle("Restore my clips", "Holds your clips, notes and times, not the sound.")
        Column {
            val list = found
            if (list == null) Text("Looking…", style = Type.body.copy(color = T.text2), modifier = Modifier.padding(vertical = 8.dp))
            else if (list.isEmpty()) Text("No restore file found. " + (if (SavedFiles.hasAccess(context)) "" else "After reinstalling, allow access to the phone's storage in Settings, Phone and permissions. ") +
                "You can also choose a file.", style = Type.body.copy(color = T.text2), modifier = Modifier.padding(vertical = 8.dp))
            list?.take(10)?.forEach { f ->
                val m = f.meta
                ActionRow(day(m.savedAt) + ", " + clock(m.savedAt), Icons.Outlined.Restore,
                    sub = counts(m.recordings, m.clips), chevron = false) {
                    scope.launch {
                        val from = withContext(Dispatchers.IO) { f.contents() }
                        if (from == null) Director.toast("That file couldn't be read.")
                        // what was deleted since: as this phone knows it, and as the current files do
                        else chosen = RestoreFile.Contents(from.recordings, RestoreFile.gone(list), from.projects, from.media, m)
                    }
                }
            }
            ActionRow("Restore from a backup", Icons.Outlined.FolderOpen, sub = "Choose a file", line = false) {
                choose.launch(arrayOf("application/zip", "application/octet-stream"))
            }
        }
    }
    chosen?.let { from ->
        var back by remember(from) { mutableStateOf(false) }
        val deleted = remember(from) { RestoreFile.deletedIn(from, ClipStore.recordings.value, ClipStore.deleted) }
        AlertDialog(
            onDismissRequest = { chosen = null },
            containerColor = T.surface,
            title = { Text("Restore from ${day(from.meta.savedAt)}?", style = Type.cardTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Adds the recordings and clips this phone doesn't have. Nothing here is replaced.", style = Type.body.copy(color = T.text2))
                    if (deleted > 0) ToggleRow("Also bring back what you deleted", if (deleted == 1) "1 clip" else "$deleted clips", back) { back = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val bring = back
                    restoring.launch { Director.toast(RestoreFile.restore(context, from, bring)) }
                    chosen = null
                    onDismiss()
                }) { Text("Restore", color = T.primary) }
            },
            dismissButton = { TextButton(onClick = { chosen = null }) { Text("Cancel", color = T.text) } },
        )
    }
}

/**
 * The card on Recordings: a restore file holds clips the app doesn't have. Looked for while the page is empty, the list
 * couldn't be read, or the restore file can't be written over for what it holds.
 */
@Composable
internal fun rememberRestoreOffer(all: List<Recording>, listTrouble: Boolean): RestoreFile.Offer? {
    val context = LocalContext.current.applicationContext
    val status by RestoreFile.status.collectAsState()
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { looks++; onPauseOrDispose { } }
    var offer by remember { mutableStateOf<RestoreFile.Offer?>(null) }
    LaunchedEffect(all.size, listTrouble, status.held, status.problem, looks) {
        offer = if (all.isEmpty() || listTrouble || status.held || status.problem != null)
            RestoreFile.look(context).let { found -> withContext(Dispatchers.Default) { RestoreFile.offer(found, ClipStore.recordings.value, ClipStore.deleted) } }
        else null
    }
    return offer
}

@Composable
internal fun FoundClipsCard(offer: RestoreFile.Offer, onLater: (() -> Unit)?) {
    val context = LocalContext.current.applicationContext
    var busy by remember(offer) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(18.dp)).background(T.surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Found your clips from ${day(offer.found.meta.savedAt)}: ${counts(offer.recordings, offer.clips)}", style = Type.body.copy(fontWeight = FontWeight.Medium))
        Text("Holds your clips, notes and times, not the sound.", style = Type.support)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PagePill(if (busy) "Restoring…" else "Restore", bright = true, enabled = !busy) {
                busy = true
                restoring.launch {
                    val from = withContext(Dispatchers.IO) { offer.found.contents() }
                    Director.toast(if (from == null) "That file couldn't be read."
                        else RestoreFile.restore(context, RestoreFile.Contents(from.recordings, offer.gone, from.projects, from.media, from.meta), bringBack = false))
                    busy = false
                }
            }
            if (onLater != null) TextButton(onClick = onLater, modifier = Modifier.heightIn(min = 48.dp)) { Text("Not now", color = T.primary) }
        }
    }
}

/**
 * In Play's place for a clip with no sound on this phone: the sound of the OBS recordings that hold it is fetched from the
 * PC, as it is to repair a clip, and the clip takes its own copy from them. Whatever fails ends in a line and Try again.
 */
@Composable
internal fun SoundFromPc(r: Recording, c: Clip) {
    val syncs by SyncManager.syncs.collectAsState()
    val link by Director.link.collectAsState()
    val connected = link == LinkState.CONNECTED
    val files = remember(r, c) { RestoreFile.obsFiles(r, c) }
    var cutFailed by remember(c.id) { mutableStateOf(false) }
    fun state(f: String) = syncs[f]?.takeIf { !it.takenIn }?.state ?: Sync.NONE
    val there by produceState(emptyMap<String, Boolean>(), files, syncs) {
        value = withContext(Dispatchers.IO) { files.associateWith { ClipKeeper.obsCopy(it) != null } }
    }
    // the copy not looked for yet isn't taken as missing
    val sound = RestoreFile.sound(files, ::state, { there[it] != false }, cutFailed)
    val coming = files.firstOrNull { state(it) != Sync.NONE && state(it) != Sync.SYNCED && state(it) != Sync.GONE }
    val waiting = coming?.let(::state)
    // the PC that says nothing, or a copy that stops coming: after a while it can be asked again
    val got = coming?.let { syncs[it]?.bytesDone } ?: 0
    var quiet by remember(waiting, connected, got) { mutableStateOf(false) }
    LaunchedEffect(waiting, connected, got) {
        if (connected && waiting != null) {
            delay(if (waiting == Sync.WANTED) 60_000 else 10 * 60_000)
            quiet = true
        }
    }
    LaunchedEffect(sound, there) {
        if (sound == RestoreFile.Sound.ADD && there.isNotEmpty() && !ClipKeeper.addFromObs(r.file, c.id)) cutFailed = true
    }
    fun again() {
        quiet = false
        cutFailed = false
        for (f in files) when {
            state(f) == Sync.SYNCED && there[f] == false -> { SyncManager.forget(f); SyncManager.want(f, true) }
            state(f) != Sync.SYNCED -> SyncManager.retry(f)
        }
    }
    val none = "No sound on this phone"
    @Composable fun failed(why: String) = ActionRow("Couldn't get the sound", Icons.Outlined.ErrorOutline, tone = Tints.rec, sub = why, trailing = "Try again", line = false) { again() }
    when (sound) {
        RestoreFile.Sound.NOT_RECORDED -> ActionRow(none, Icons.Outlined.ErrorOutline, tone = Tints.amber, sub = "OBS didn't record this part, so the PC has no copy", line = false)
        RestoreFile.Sound.ASK -> ActionRow(none, Icons.Outlined.FileDownload, tone = Tints.amber,
            sub = "Get the recording's sound from the PC" + if (connected) "" else " once you connect", trailing = "Get sound",
            buttonName = "Get this clip's sound from the PC", line = false) { files.filter { state(it) == Sync.NONE }.forEach { SyncManager.want(it, true) } }
        RestoreFile.Sound.GONE -> failed("The PC no longer has this recording's sound")
        RestoreFile.Sound.FAILED -> failed(if (cutFailed) "The PC's copy couldn't be used for this clip" else "Something went wrong")
        RestoreFile.Sound.ADD -> ActionRow("Adding the sound…", Icons.Outlined.HourglassTop, tone = Tints.blue, working = true, line = false)
        RestoreFile.Sound.COMING -> {
            val s = syncs[coming]
            if (quiet) failed("The PC hasn't answered")
            else when (waiting) {
                Sync.WANTED -> ActionRow("Waiting to sync", Icons.Outlined.HourglassTop, tone = Tints.amber, working = connected,
                    sub = if (connected) "Asking the PC for the recording's sound" else "Starts when this phone connects to the PC", line = false)
                Sync.FETCHING -> {
                    val f = if (s != null && s.bytesTotal > 0) s.bytesDone.toFloat() / s.bytesTotal else 0f
                    ActionRow("Loading the sound · ${(f * 100).toInt()}%", Icons.Outlined.FileDownload, tone = Tints.blue, progress = f,
                        sub = if (connected) "Coming from the PC" else "Paused until this phone connects again", line = false)
                }
                Sync.VERIFYING -> ActionRow("Checking the sound", Icons.Outlined.HourglassTop, tone = Tints.blue, working = true, line = false)
                else -> ActionRow("Waiting for the PC", Icons.Outlined.HourglassTop, tone = Tints.amber, working = connected,
                    sub = "It comes once the PC has made a copy of the recording's sound", line = false)
            }
        }
    }
}
