package dev.sharptalons.obsdirector.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.MainIntents
import dev.sharptalons.obsdirector.core.Booth
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipListData
import dev.sharptalons.obsdirector.core.ClipLists
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Exporter
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.SyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Where OBS recording [file]'s clip list stands: the same words for the sheet, the open session's line and the folded card's mark. */
@Composable
internal fun rememberListState(file: String): ListState {
    val recs by ClipStore.recordings.collectAsState()
    val link by Director.link.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val canSend by Director.canSendLists.collectAsState()
    val hasController by Director.hasController.collectAsState()
    val sent by Director.sentLists.collectAsState()
    val sending by Director.sendingLists.collectAsState()
    val failed by Director.failedLists.collectAsState()
    val now = remember(recs, file) { ClipLists.signatures(ClipLists.of(recs, file)) }
    val had = sent[file]
    return clipListState(now, link == LinkState.CONNECTED, controller, hasController, canSend, had?.let { clockText(it.at) }, had?.sigs.orEmpty(),
        had?.ids.orEmpty(), file in sending, failed[file]?.takeIf { it.sigs == now }?.words)
}

private fun ListState.icon() = when (kind) {
    ListKind.LOCKED -> Icons.Outlined.Lock
    ListKind.LATEST -> Icons.Outlined.CheckCircle
    ListKind.SENDING -> Icons.Outlined.Sync
    ListKind.CHANGED, ListKind.FAILED -> Icons.Outlined.WarningAmber
    ListKind.NEW -> Icons.AutoMirrored.Outlined.List
}

private fun ListState.tint() = when (kind) {
    ListKind.LATEST -> T.positive
    ListKind.CHANGED, ListKind.FAILED -> T.warning
    ListKind.LOCKED -> T.muted
    else -> T.text2
}

/** The state's words with their sign. */
@Composable
private fun ListWords(st: ListState, modifier: Modifier) {
    val big = bigText()
    Row(modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(st.icon(), null, tint = st.tint(), modifier = Modifier.size(22.dp))
        Text(st.words, style = Type.body.copy(color = if (st.kind == ListKind.CHANGED || st.kind == ListKind.FAILED) T.warning else T.text2),
            maxLines = if (big) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The open session's one line about its clip lists ([files]: the recordings that have one): how it stands, and the key for
 * what's to do (Send, Update the PC, Try again); with nothing to do, "Clip list". A tap on the words opens the clip list,
 * or with several recordings the list of them.
 */
@Composable
internal fun SendLine(files: List<String>, onOpen: () -> Unit) {
    val states = files.map { rememberListState(it) }
    val several = files.size > 1
    val controller by Director.canSendClipList.collectAsState()
    val sent by Director.sentLists.collectAsState()
    val st = if (several) sumListStates(states, controller, files.mapNotNull { sent[it]?.at }.maxOrNull()?.let { clockText(it) }) else states.single()
    val open = if (several) "Open the clip lists" else "Open the clip list"
    val big = bigText()
    val hairline = T.border
    val act = st.needsSending
    val words: @Composable (Modifier) -> Unit = { m ->
        ListWords(st, m.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = open, onClick = onOpen))
    }
    val key: @Composable () -> Unit = {
        if (st.kind != ListKind.SENDING) Text(if (act) st.key else "Clip list",
            style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (st.kind == ListKind.CHANGED) T.warning else T.primary), maxLines = 1,
            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) {
                    if (!act) onOpen()
                    else if (several) Director.sendClipLists(files.filterIndexed { i, _ -> states[i].needsSending })
                    else Director.sendClipList(files.single())
                }
                .semantics { contentDescription = if (act) st.keyName else open }.padding(horizontal = 8.dp, vertical = 13.dp))
    }
    Column(Modifier.fillMaxWidth().testTag("sendLine").drawBehind { drawLine(hairline, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), strokeWidth = 1.dp.toPx()) }
        .padding(top = 6.dp, bottom = 6.dp)) {
        if (big) { words(Modifier.fillMaxWidth()); Box(Modifier.align(Alignment.End)) { key() } }
        else Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { words(Modifier.weight(1f)); key() }
    }
}

/** A session with several recordings: one row for each one's clip list, which opens that list's own box. */
@Composable
internal fun ClipListsSheet(files: List<String>, about: String, onOpen: (String) -> Unit, onDismiss: () -> Unit) {
    val recs by ClipStore.recordings.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val sent by Director.sentLists.collectAsState()
    BoxSheet("Clip lists", about, onClose = onDismiss, closeName = "Close the clip lists") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            files.forEach { file ->
                val st = rememberListState(file)
                BigRow(file.substringBeforeLast('.'), listRowWords(st, ClipLists.of(recs, file).size, sent[file]?.let { clockText(it.at) }, controller),
                    Icons.AutoMirrored.Outlined.List, onClick = { onOpen(file) },
                    end = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = T.text2) })
            }
        }
    }
}

/** A file an editor or a spreadsheet takes: what it is called, how to add it, and how it is made. */
private class ListFile(val label: String, val how: String, val extension: String, val mime: String, val text: (ClipListData) -> String)

private val editorFiles = listOf(
    ListFile("DaVinci Resolve", "Put the video on a timeline, then Timeline › Import › Timeline Markers from EDL", "edl", "application/octet-stream") { Exporter.edl(it) },
    ListFile("Premiere Pro", "File › Import. It opens as a timeline with the video marked", "xml", "application/xml") { Exporter.xml(it) },
    ListFile("Final Cut Pro", "File › Import › XML", "fcpxml", "application/xml") { Exporter.fcpxml(it) },
    ListFile("Plain text", "Names, times and lengths, to paste in a message", "txt", "text/plain") { Exporter.text(it) },
)
private val spreadsheet = ListFile("Spreadsheet (CSV)", "One row for each clip", "csv", "text/csv") { Exporter.csv(it) }

@Composable
private fun BigRow(title: String, line: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: (() -> Unit)?, end: @Composable () -> Unit = {},
                   below: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.surface2)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, null, tint = T.text)
            Column(Modifier.weight(1f)) {
                Text(title, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
                Text(line, style = Type.body.copy(color = T.text2))
            }
            end()
        }
        below()
    }
}

/**
 * The one "Clip list" of an OBS recording: which recording it is and its clips, then send it to the PC, or share it as a file
 * that marks the video in an editor. [about] is "Sunday 20 December, 10:00".
 */
@Composable
internal fun ClipListSheet(file: String, about: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val recs by ClipStore.recordings.collectAsState()
    val pictures by Booth.pictures.collectAsState()
    val controller by Director.canSendClipList.collectAsState()
    val myName = Prefs.settings.collectAsState().value.deviceName
    val clips: List<Clip> = remember(recs, file) { ClipLists.of(recs, file) }
    // no clips left of a list that was sent: the sheet still says so and can send that
    val sentBefore = file in Director.sentLists.collectAsState().value
    if (clips.isEmpty() && !sentBefore) { LaunchedEffect(file) { onDismiss() }; return }
    LaunchedEffect(file) { Booth.load(file) }
    val data = ClipListData(file, clips, ClipLists.length(recs, file), pictures[file], SyncManager.trueLength(file))
    val st = rememberListState(file)
    var share by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val all = editorFiles + spreadsheet
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val f = all.firstOrNull { it.extension == saving }
        if (uri != null && f != null) scope.launch {
            withContext(Dispatchers.IO) { runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(f.text(data).toByteArray()) } } }
                .onSuccess { Director.toast("Saved") }.onFailure { Director.toast("Couldn't save the file") }
        }
    }
    fun send(f: ListFile) {
        if (f.extension == "txt") MainIntents.openElsewhere(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, f.text(data)), "Share clip list"))
        else {
            // a real file, named after the recording: an editor opens no pasted text
            val out = File(File(context.filesDir, "exports").apply { mkdirs() }, data.base + "." + f.extension)
            scope.launch {
                withContext(Dispatchers.IO) { runCatching { out.writeText(f.text(data)) } }
                    .onSuccess { ShareOut.open(context, out, f.mime, "Share clip list") }.onFailure { Director.toast("Couldn't make the file.") }
            }
        }
    }
    BoxSheet("Clip list", about + " · " + when (clips.size) { 0 -> "no clips"; 1 -> "1 clip"; else -> "${clips.size} clips" }, onClose = onDismiss, closeName = "Close the clip list") {
        Column {
            Text(file, style = Type.small.copy(color = T.muted))
            Spacer(Modifier.height(8.dp))
            // its clips; a long list scrolls in its own place
            Column(Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()).testTag("listClips")) {
                clips.forEachIndexed { i, c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${c.number.takeIf { it > 0 } ?: (i + 1)}", style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"), modifier = Modifier.widthIn(min = 20.dp))
                        Text(c.label.ifBlank { "Clip ${c.number.takeIf { it > 0 } ?: (i + 1)}" }, style = Type.body, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(clipLength(c.keptMs), style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"))
                    }
                }
            }
        }
        // send it
        BigRow(if (controller) "Send clip list to PC" else "Send my clip list to the booth",
            if (controller) "The PC app gets the clips, and files for the editor are saved beside the recording."
            else "The booth sees it under your name" + (myName.ifBlank { null }?.let { ", $it" } ?: "") + ".",
            Icons.AutoMirrored.Outlined.List, onClick = null) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                ListWords(st, Modifier.fillMaxWidth())
                if (st.key.isNotEmpty()) Text(st.key, style = Type.body.copy(fontWeight = FontWeight.SemiBold,
                    color = if (st.kind == ListKind.CHANGED) T.warning else T.primary),
                    modifier = Modifier.align(Alignment.End).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { Director.sendClipList(file) }.semantics { contentDescription = st.keyName }.padding(horizontal = 12.dp, vertical = 13.dp))
            }
        }
        // or share it
        if (clips.isNotEmpty()) BigRow("Share clip list", "A file that marks the video in an editor, or plain text", Icons.Outlined.Share, onClick = { share = !share },
            end = { Icon(if (share) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = T.text2) }) {
            if (share) Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                @Composable
                fun row(f: ListFile) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).heightIn(min = 56.dp).clickable(role = Role.Button, onClickLabel = "Share") { send(f) }
                            .semantics(mergeDescendants = true) { }.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
                            Text(f.label, style = Type.bodyLarge)
                            Text(f.how, style = Type.meta.copy(color = T.text2))
                        }
                        Box(Modifier.padding(end = 6.dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button) {
                            saving = f.extension
                            save.launch(data.base + "." + f.extension)
                        }.semantics { contentDescription = "Save the ${f.label} file to the phone" }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.FileDownload, null, tint = T.text2)
                        }
                    }
                }
                editorFiles.forEach { row(it) }
                if (more) row(spreadsheet) else Text("More: Spreadsheet (CSV)", style = Type.body.copy(color = T.primary),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { more = true }.padding(horizontal = 16.dp, vertical = 13.dp))
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (pictures[file] == null) Text("The PC hasn't told the recording's frame rate, so the files use 30 frames a second.", style = Type.small.copy(color = T.warning))
                    if (file.endsWith(".mkv", true)) Text("Premiere and Final Cut can't open .mkv video. In OBS, File › Remux Recordings makes an .mp4.", style = Type.small)
                    Text("TikTok and CapCut can't read marker files. Use Plain text, or the extracted videos.", style = Type.small)
                }
            }
        }
    }
}
