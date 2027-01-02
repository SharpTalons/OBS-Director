package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SessionSwap
import dev.sharptalons.obsdirector.core.Sync
import dev.sharptalons.obsdirector.core.SyncManager

/** The line about session [r], or about clip [c]'s part of it, as things are now; null when OBS recorded none of it. */
@Composable
internal fun rememberSwapLine(r: Recording, c: Clip? = null): SwapLine? {
    val syncs by SyncManager.syncs.collectAsState()
    val paused by SyncManager.paused.collectAsState()
    val swaps by SessionSwap.states.collectAsState()
    val link by Director.link.collectAsState()
    val status by Director.status.collectAsState()
    val connected = link == LinkState.CONNECTED
    val recording = status.file.takeIf { status.recActive }
    return if (c != null) clipSoundLine(r, c, syncs, swaps[r.file], connected, paused, recording)
    else swapLine(r, r.durationMs.takeIf { it > 0 } ?: (r.segments.maxOfOrNull { it.endMs } ?: 0L), syncs, swaps[r.file], connected, paused, recording)
}

/** What the line's button does, for every recording among [spans'] files that still hasn't gone in. */
internal fun swapDo(r: Recording, act: SwapAct, c: Clip? = null) {
    val files = r.obs.filter { !it.swapped && (c == null || it.fromMs < c.endMs && it.toMs > c.startMs) }.map { it.file }.distinct()
    if (act == SwapAct.RETRY) SessionSwap.retry(r.file)
    for (f in files) {
        val s = SyncManager.syncs.value[f]
        val coming = s != null && (s.state == Sync.WANTED || s.state == Sync.WAITING_PC || s.state == Sync.FETCHING || s.state == Sync.VERIFYING)
        when {
            act == SwapAct.CANCEL -> if (coming) SyncManager.want(f, false)
            s?.state == Sync.FAILED || s?.state == Sync.GONE -> SyncManager.retry(f)
            !coming && s?.takenIn != true && s?.state != Sync.SYNCED -> SyncManager.want(f, true)
        }
    }
}

/** One quiet line about OBS's sound: its words, and its button when there is something to do. */
@Composable
internal fun SwapRow(line: SwapLine, key: (SwapAct) -> String = { it.label }, onAct: (SwapAct) -> Unit) {
    val big = bigText()
    val ink = if (line.wrong) T.warning else T.text2
    val words: @Composable (Modifier) -> Unit = { m ->
        Row(m.heightIn(min = 48.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(when { line.wrong -> Icons.Outlined.WarningAmber; line.words.startsWith("OBS's sound is in") || line.words == "OBS's sound" || line.words == "Using OBS's sound" -> Icons.Outlined.CheckCircle
                line.progress != null -> Icons.Outlined.Sync; else -> Icons.Outlined.GraphicEq }, null, tint = ink, modifier = Modifier.size(22.dp))
            Text(line.words, style = Type.body.copy(color = ink, fontFeatureSettings = "tnum"), modifier = Modifier.padding(vertical = 4.dp))
        }
    }
    val button: @Composable () -> Unit = {
        line.act?.let { act ->
            Text(key(act), style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary), maxLines = 1,
                modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onAct(act) }
                    .padding(horizontal = 12.dp, vertical = 13.dp))
        }
    }
    Column(Modifier.fillMaxWidth().testTag("swapLine").padding(vertical = 2.dp)) {
        if (big && line.act != null) { words(Modifier.fillMaxWidth()); Box(Modifier.align(Alignment.End)) { button() } }
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { words(Modifier.weight(1f)); button() }
        line.progress?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(3.dp).clearAndSetSemantics { },
            color = T.primary, trackColor = T.raised) }
    }
}

/** A thin line under the bars where the sound is OBS's: [parts] in shares of the width. */
internal fun Modifier.obsMarks(parts: List<ClosedFloatingPointRange<Float>>): Modifier = if (parts.isEmpty()) this else drawWithContent {
    drawContent()
    val h = 2.5.dp.toPx()
    val y = size.height - h
    parts.forEach {
        val a = it.start.coerceIn(0f, 1f) * size.width
        val b = maxOf(a + h, it.endInclusive.coerceIn(0f, 1f) * size.width)
        drawLine(T.secondary, Offset(a + h / 2, y), Offset(b - h / 2, y), strokeWidth = h, cap = StrokeCap.Round)
    }
}

/** [stretches] of a sound [lengthMs] long, as shares of its width. */
internal fun shares(stretches: List<Pair<Long, Long>>, lengthMs: Long): List<ClosedFloatingPointRange<Float>> =
    stretches.map { (a, b) -> (a.toFloat() / lengthMs.coerceAtLeast(1))..(b.toFloat() / lengthMs.coerceAtLeast(1)) }

/** The small legend under a session's sound: the line, and what it says. */
@Composable
internal fun ObsLegend(modifier: Modifier = Modifier) {
    Row(modifier.semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.width(20.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(T.secondary))
        Text("OBS sound", style = Type.small.copy(color = T.text2))
    }
}

/**
 * Everything a session with OBS recordings offers, from its ⋮: its clips on its own time, the sound (play, sync, save, share),
 * the clip lists, each recording's booth list, and Delete this session. What is done for each recording is named for it.
 */
@Composable
internal fun SessionSheet(s: ListSession, r: Recording, all: List<Recording>, playing: Boolean, saved: Set<String>, sent: Set<String>,
                          onPlay: () -> Unit, onShare: () -> Unit, onOpenClip: (String, String) -> Unit, onClipList: (List<String>) -> Unit, onMake: () -> Unit,
                          onDelete: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val line = rememberSwapLine(r)
    val several = s.files.size > 1
    fun named(what: String, file: String) = if (several) "$what · ${file.substringBeforeLast('.')}" else what
    MenuSheet(sessionDateWords(s.at), sessionFacts(s.lengthMs, s.live, s.clips.size, 0), onDismiss) { done ->
        Column(if (PickSheetInline.on) Modifier else Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (r.clips.isNotEmpty()) ObsTimeline(dev.sharptalons.obsdirector.core.ObsRecording(r.file, r.startedAt, s.lengthMs, s.live), r.clips.sortedBy { it.startMs }.map { it.copy(startMs = it.startMs - s.fromMs, endMs = it.endMs - s.fromMs) }, all, onOpenClip, "session")
            if (r.segments.isNotEmpty()) SheetMainButton(if (playing) "Playing…" else "Play", Icons.Outlined.PlayArrow) { done(); onPlay() }
            line?.let { SwapRow(it) { act -> swapDo(r, act) } }
            Column {
                val bare = r.clips.sortedBy { it.startMs }.filter { it.note.isBlank() }
                if (bare.isNotEmpty()) MenuRow(Icons.Outlined.Edit, if (bare.size == 1) "Add a note to the clip without one" else "Add notes to the ${bare.size} clips without one") {
                    done(); NoteAsk.open(r.file, bare.first().id)
                }
                if (r.segments.isNotEmpty()) {
                    MenuRow(Icons.Outlined.ContentCut, "Make a clip from the sound") { done(); onMake() }
                    MenuRow(Icons.Outlined.Share, "Share sound") { done(); onShare() }
                }
                s.files.filter { it.file in saved }.forEach { f ->
                    MenuRow(Icons.Outlined.PlayArrow, named("Play OBS's sound", f.file)) { done(); playAac(f.file) }
                    MenuRow(Icons.Outlined.Share, named("Share OBS's sound", f.file)) { shareAac(context, f.file); done() }
                }
                listFiles(s, sent).takeIf { it.isNotEmpty() }?.let { files ->
                    MenuRow(Icons.AutoMirrored.Outlined.List, "Clip list") { done(); onClipList(files) }
                }
            }
            s.files.forEach { f ->
                if (several) Text(f.baseName, style = Type.meta.copy(color = T.text2))
                BoothSection(f.file)
            }
            if (!s.live) {
                DangerLink("Delete this session") { done(); onDelete() }
                Text(if (several) "The recordings stay on the PC." else "The recording stays on the PC.", style = Type.small,
                    modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}
