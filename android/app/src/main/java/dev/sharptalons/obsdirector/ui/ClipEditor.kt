package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FirstPage
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.audio.Ruler
import dev.sharptalons.obsdirector.audio.Waveform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.Trim
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Busy
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.RepairManager
import dev.sharptalons.obsdirector.core.Recording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Which clip the full-screen editor has open, if any, as "recording file|clip id". The clip's sheet
 * and the player both open it from here, and [ClipEditorHost] in the app's frame shows it.
 */
object ClipEditing {
    private val state = MutableStateFlow<String?>(null)
    val open: StateFlow<String?> get() = state
    fun open(r: Recording, c: Clip) { state.value = "${r.file}|${c.id}" }
    fun close() { state.value = null }
}

/** Shows the clip editor over everything while a clip is open in it. */
@Composable
fun ClipEditorHost() {
    val id by ClipEditing.open.collectAsState()
    val key = id ?: return
    val all by ClipStore.recordings.collectAsState()
    val r = all.firstOrNull { it.file == key.substringBefore('|') }
    val c = r?.clips?.firstOrNull { it.id == key.substringAfter('|') }
    if (r == null || c == null) {
        LaunchedEffect(key) { ClipEditing.close() }
        return
    }
    // keyed by the clip, so a saved edit (a new copy of the clip) doesn't reset what's on screen
    androidx.compose.runtime.key(key) { ClipEditor(r, c, onClose = { ClipEditing.close() }) }
}

/**
 * The clip editor, a page of its own so the sound gets the room. The clip with 15 s either side, the
 * kept part lit, a handle at each end and a white playhead.
 *
 * - **Ends:** only the two handles move them. Drag one; it settles in the nearest pause ([Trim.snap]),
 *   buzzes once and plays a moment there, so you hear the cut. Or pick Start or End below and nudge it,
 *   or set it to the playhead.
 * - **Playhead:** tap or drag anywhere else on the sound or the ruler under it; while playing, the
 *   sound follows it, and the view pages along to keep it in sight. Played from inside the clip, it
 *   stops at the clip's end.
 * - **Waveform:** read from the audio files themselves ([Waveform]), so its peaks and pauses are the
 *   ones you hear.
 * - **Whole recording:** the strip at the top, with its length marked; drag the window's handles to
 *   choose what's shown, or its middle to move along.
 * - **Zoom:** pinch the sound with two fingers, or use − and +; both keep the clip in the middle.
 *
 * Nothing changes until Save. Close or Back with changes asks first.
 */
@Composable
private fun ClipEditor(r: Recording, c: Clip, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var start by remember { mutableLongStateOf(c.startMs) }
    var end by remember { mutableLongStateOf(c.endMs) }
    var active by remember { mutableStateOf("start") } // the end touched last, drawn white
    var head by remember { mutableLongStateOf(c.startMs) }
    var askDiscard by remember { mutableStateOf(false) }
    // every change to the ends, to step back and forward through (Reset is one too)
    val past = remember { mutableStateListOf<Pair<Long, Long>>() }
    val future = remember { mutableStateListOf<Pair<Long, Long>>() }
    val playback by ClipPlayer.playback.collectAsState()
    val envelope = RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope)
    val duration = Director.liveLengthMs(r.file) ?: r.durationMs.coerceAtLeast(envelope.size * Trim.ENVELOPE_MS)
    // the view: the clip with 15 s either side, widened when an end is dragged to its side, or zoomed
    var view by remember { mutableStateOf(Trim.centred(c.startMs, c.endMs)) }
    val trimPlaying = playback.playing && playback.key == "trim"
    val sounding = trimPlaying && !playback.paused
    var scrubbing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<String?>(null) } // an end or the playhead, while a finger moves it
    var dragFrom by remember { mutableStateOf(0L to 0L) } // the ends when a handle was grabbed, for Undo
    val changed = start != c.startMs || end != c.endMs
    val durationNow by rememberUpdatedState(duration)
    val busy by Busy.now.collectAsState()
    val sharing = "share:" + clipKey(r, c) in busy
    // the sound's peaks read from the audio, 10 s at a time, for what's on screen (the clip first)
    val chunks = remember { mutableStateMapOf<Long, FloatArray>() }
    val tried = remember { HashSet<Long>() }
    val loudest = remember(envelope.size / 600) { Waveform.scale(envelope) }
    LaunchedEffect(view.first / Waveform.CHUNK_MS, view.last / Waveform.CHUNK_MS) {
        if (view.last - view.first > 10 * 60_000L) return@LaunchedEffect // zoomed far out: the stored loudness is plenty
        val savedUntil = Director.savedUntilMs(r.file)
        val first = view.first.coerceAtLeast(0) / Waveform.CHUNK_MS
        val last = (if (duration > 0) minOf(view.last, duration) else view.last).coerceAtLeast(0) / Waveform.CHUNK_MS
        val mid = (start + end) / 2
        for (k in (first..last).sortedBy { abs(it * Waveform.CHUNK_MS + Waveform.CHUNK_MS / 2 - mid) }) {
            val a = k * Waveform.CHUNK_MS
            if (k in tried || (savedUntil != null && a + Waveform.CHUNK_MS > savedUntil)) continue
            val got = withContext(Dispatchers.IO) { Waveform.chunk(Director.savedClipAudio(r, c, a, a + Waveform.CHUNK_MS), a) }
            tried += k
            if (got != null) chunks[k] = got
        }
    }

    // the playhead follows the sound while it plays, and the view pages along to keep it in sight
    LaunchedEffect(playback.posMs, trimPlaying) {
        if (!trimPlaying || scrubbing) return@LaunchedEffect
        head = playback.posMs
        val span = view.last - view.first
        if (head > view.last || head < view.first) {
            var a = head - span / 10
            if (duration > 0) a = a.coerceAtMost(duration - span)
            a = a.coerceAtLeast(0)
            view = a..(a + span)
        }
    }

    fun close() { if (trimPlaying) ClipPlayer.stop(); onClose() }
    /** The ends were [before] until a moment ago: remember that for Undo (nothing if they didn't change). */
    fun noteChange(before: Pair<Long, Long>) {
        if (before == start to end) return
        past += before
        if (past.size > 100) past.removeAt(0)
        future.clear()
    }
    /** Puts the ends back to [to], keeping them in view, and says what changed. */
    fun restoreEnds(to: Pair<Long, Long>, word: String) {
        start = to.first; end = to.second
        if (start < view.first || end > view.last) view = Trim.centred(start, end)
        Feedback.detent()
        Director.toast("$word · ${clipLength(end - start)}, ${clockAt(r, start)} → ${clockAt(r, end)}")
    }
    fun undo() { val to = past.removeLastOrNull() ?: return; future += start to end; restoreEnds(to, "Undone") }
    fun redo() { val to = future.removeLastOrNull() ?: return; past += start to end; restoreEnds(to, "Redone") }
    fun hear(edge: String) {
        if (edge == "start") playClip(r, c, "trim", start, minOf(start + 2000, end))
        else if (edge == "end") playClip(r, c, "trim", maxOf(start, end - 2000), end)
    }
    fun settle(edge: String) {
        if (edge == "start") start = Trim.moveStart(start, end, Trim.snap(start, envelope))
        if (edge == "end") end = Trim.moveEnd(start, end, Trim.snap(end, envelope), duration)
        Feedback.detent()
        // an end pushed to the side of the view: show more
        if (start - view.first < 1500 || view.last - end < 1500) view = Trim.centred(start, end)
    }
    /**
     * Plays from the playhead. From inside the clip it stops at the clip's end, with the playhead there;
     * from there, Play starts the clip again. From outside the clip it plays on across the clip's
     * margins and whatever is on screen.
     */
    fun playFromHead() {
        val pad = Trim.window(start, end, duration)
        val from = minOf(pad.first, view.first).coerceAtLeast(0)
        val far = maxOf(pad.last, view.last).let { if (duration > 0) it.coerceAtMost(duration) else it }
        val at = when {
            head >= end - 50 && head <= end + 50 -> start // stopped at the end: hear the clip again
            head in from..far -> head
            else -> start
        }
        head = at
        playClip(r, c, "trim", from, if (at in start until end) end else far, at)
    }
    /** Puts the playhead at [ms]. If it's playing, it plays on from there; if paused, Play starts there. */
    fun place(ms: Long) {
        head = ms.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
        if (sounding) playFromHead() else if (trimPlaying) ClipPlayer.stop()
    }
    /**
     * Shows [span] ms with the kept part in the middle. Zooming in and out always keeps it there, even
     * near the start or end of the recording: the view then runs past the recording, which shows no sound.
     */
    fun zoomTo(span: Long) {
        val s = span.coerceIn(4000, maxOf(4000, if (duration > 0) duration else 600_000))
        val mid = (start + end) / 2
        view = (mid - s / 2)..(mid - s / 2 + s)
    }
    fun zoom(factor: Double) = zoomTo(((view.last - view.first) * factor).toLong())

    // Only one thing plays at a time. Opening the editor takes over this clip if it was playing, from
    // the same moment (the playhead goes there, and it plays on if it was playing); anything else
    // that was playing stops. The live mix goes off until it's switched on again on Monitor. The
    // clip that's recording and the saved sound carry on underneath.
    LaunchedEffect(Unit) {
        val p = ClipPlayer.playback.value
        val mine = p.playing && p.key == clipKey(r, c)
        if (p.playing && p.key != "trim") ClipPlayer.stop()
        if (Director.listening.value) Director.setListening(false)
        if (mine) {
            head = p.posMs.coerceIn(c.startMs, c.endMs)
            if (!p.paused) playFromHead()
        }
    }

    Dialog(
        onDismissRequest = { if (changed) askDiscard = true else close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.fillMaxSize().widthIn(max = 720.dp)) {
                // the top bar: Close, the clip's whole name, Save; nothing else, so the name has the room
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorIcon(Icons.Outlined.Close, "Close the editor") { if (changed) askDiscard = true else close() }
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                        Text("Edit clip", style = Type.small.copy(fontSize = 13.sp, color = T.text2), maxLines = 1)
                        Text(clipTitle(r, c), style = Type.cardTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium, lineHeight = 22.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    PrimaryButton("Save", modifier = Modifier.widthIn(min = 88.dp), enabled = changed, height = 48.dp) {
                        ClipPlayer.stop()
                        ClipStore.updateClip(r.file, c.copy(startMs = start, endMs = end))
                        Director.toast("Clip trimmed to ${clipLength(end - start)}")
                        onClose()
                    }
                }

                // the tools, under the name: Undo and Redo together, Reset beside them, Share on its own at the right
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconPill {
                        EditorIcon(Icons.AutoMirrored.Outlined.Undo, "Undo", glyph = 22.dp, enabled = past.isNotEmpty()) { undo() }
                        EditorIcon(Icons.AutoMirrored.Outlined.Redo, "Redo", glyph = 22.dp, enabled = future.isNotEmpty()) { redo() }
                    }
                    // put both ends back where they were
                    ToolPill(Icons.Outlined.Restore, "Reset", "Put both ends back", enabled = changed) {
                        val b = start to end; start = c.startMs; end = c.endMs; noteChange(b); view = Trim.centred(c.startMs, c.endMs)
                    }
                    Spacer(Modifier.weight(1f))
                    // Share saves the edit first, so what's shared (or saved to the phone) is the clip as saved
                    ToolPill(Icons.Outlined.Share, if (sharing) "Preparing…" else "Share", if (changed) "Save, then share or save to phone" else "Share or save to phone",
                        enabled = !sharing, busy = sharing) {
                        ClipPlayer.stop()
                        val now = c.copy(startMs = start, endMs = end)
                        if (changed) { ClipStore.updateClip(r.file, now); Director.toast("Saved · clip is ${clipLength(end - start)}") }
                        Busy.launch(scope, "share:" + clipKey(r, c)) { shareClipAudio(context, r, now) }
                    }
                }

                Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // how long the clip is now, and from when to when, in the same clock times as everywhere below
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(clipLength(end - start), style = Type.timecode.copy(fontSize = 40.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp))
                                Text(if (changed) "was ${clipLength(c.endMs - c.startMs)}" else "long", style = Type.small.copy(fontSize = 14.sp, color = T.text2), maxLines = 1, softWrap = false,
                                    modifier = Modifier.padding(start = 10.dp, bottom = 8.dp))
                            }
                            Text("${clockAt(r, start)}  →  ${clockAt(r, end)}", style = Type.mono.copy(fontSize = 14.sp, color = T.text2))
                        }
                        IconPill {
                            EditorIcon(Icons.Outlined.ZoomOut, "Zoom out. Showing ${clipLength(view.last - view.first)}", glyph = 22.dp) { zoom(2.0) }
                            EditorIcon(Icons.Outlined.ZoomIn, "Zoom in", glyph = 22.dp, enabled = view.last - view.first > 4000) { zoom(0.5) }
                        }
                    }

                    // the whole recording, its length marked: the clip, the playhead, and the part shown below,
                    // with a handle at each side to choose how much, and its middle to drag along
                    Overview(r, envelope, duration, view, start, end, head, Modifier.fillMaxWidth().height(64.dp)) { view = it }

                    // the sound: drag an end, tap or drag the time strip to place the playhead, pinch to zoom
                    SoundView(
                        r, envelope, chunks, loudest, view, start, end, head, active, dragging,
                        modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp, max = 210.dp),
                        onGesture = { target, phase, ms, delta ->
                            when (phase) {
                                GesturePhase.Down -> {
                                    if (target == "start" || target == "end") { active = target; dragging = target; dragFrom = start to end; if (sounding) ClipPlayer.stop() }
                                    if (target == "head") { scrubbing = true; dragging = "head"; head = ms.coerceIn(0, maxOf(0, durationNow)) }
                                }
                                GesturePhase.Move -> when (target) {
                                    "start" -> start = Trim.moveStart(start, end, ms)
                                    "end" -> end = Trim.moveEnd(start, end, ms, durationNow)
                                    "head" -> head = ms.coerceIn(0, maxOf(0, durationNow))
                                }
                                GesturePhase.Up -> {
                                    dragging = null
                                    when (target) {
                                        "start", "end" -> { settle(target); noteChange(dragFrom); hear(target) }
                                        "head" -> { scrubbing = false; place(ms) }
                                    }
                                }
                                GesturePhase.Cancel -> { scrubbing = false; dragging = null }
                            }
                        },
                        onZoom = { span -> zoomTo(span) },
                        viewNow = { view },
                        startNow = { start },
                        endNow = { end },
                        restore = { s, e -> start = s; end = e; dragging = null },
                    )

                    // one end at a time: pick Start or End (the playhead goes there), then nudge it or set it to the playhead
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(T.surface).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth().clip(CircleShape).background(T.sunken).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for ((which, label, at) in listOf(Triple("start", "Start", start), Triple("end", "End", end))) {
                                val on = active == which
                                Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(if (on) T.primaryContainer else Color.Transparent)
                                    .clickable(role = Role.Tab) {
                                        active = which
                                        place(if (which == "start") start else maxOf(start, end - 3000))
                                        if (head !in view) view = Trim.centred(start, end)
                                    }
                                    .semantics { selected = on; contentDescription = "$label, ${clockAt(r, at)}" }
                                    .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(label, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) T.onPrimaryContainer else T.text2),
                                        modifier = Modifier.weight(1f))
                                    Text(clockAt(r, at), style = Type.mono.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (on) T.onPrimaryContainer else T.text))
                                }
                            }
                        }
                        val which = active
                        fun nudge(ms: Long) {
                            val b = start to end
                            if (which == "start") start = Trim.moveStart(start, end, start + ms) else end = Trim.moveEnd(start, end, end + ms, duration)
                            noteChange(b)
                            hear(which)
                        }
                        val hereOk = if (which == "start") head < end - Trim.MIN_MS + 1 else head > start + Trim.MIN_MS - 1
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            NudgePill("−1 s", "Move the $which 1 second earlier", Modifier.weight(1f), shape = RoundedCornerShape(24.dp, 6.dp, 6.dp, 24.dp)) { nudge(-1000) }
                            NudgePill("−0.1", "Move the $which a tenth of a second earlier", Modifier.weight(1f), shape = RoundedCornerShape(6.dp)) { nudge(-100) }
                            NudgePill("Set here", "Move the $which to the playhead", Modifier.weight(1.6f), enabled = hereOk, main = true, shape = RoundedCornerShape(6.dp)) {
                                val b = start to end
                                if (which == "start") start = Trim.moveStart(start, end, head) else end = Trim.moveEnd(start, end, head, duration)
                                noteChange(b)
                                Feedback.detent()
                            }
                            NudgePill("+0.1", "Move the $which a tenth of a second later", Modifier.weight(1f), shape = RoundedCornerShape(6.dp)) { nudge(100) }
                            NudgePill("+1 s", "Move the $which 1 second later", Modifier.weight(1f), shape = RoundedCornerShape(6.dp, 24.dp, 24.dp, 6.dp)) { nudge(1000) }
                        }
                        // hear just the edge being worked on: the first 3 s from the start, or the last 3 s up to the end
                        val edgeFrom = if (which == "start") start else maxOf(start, end - Trim.EDGE_MS)
                        val edgeTo = if (which == "start") minOf(end, start + Trim.EDGE_MS) else end
                        val hearing = sounding && playback.fromMs == edgeFrom && playback.toMs == edgeTo
                        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(CircleShape).background(T.secondaryContainer)
                            .clickable(role = Role.Button) { if (hearing) ClipPlayer.stop() else { head = edgeFrom; playClip(r, c, "trim", edgeFrom, edgeTo) } }
                            .semantics { contentDescription = if (hearing) "Stop" else if (which == "start") "Hear the first 3 seconds" else "Hear the last 3 seconds" },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Icon(if (hearing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.onSecondaryContainer, modifier = Modifier.size(20.dp))
                            Text(if (hearing) "  Stop" else if (which == "start") "  Hear the start" else "  Hear the end",
                                style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer))
                        }
                    }
                }

                // play controls, at the bottom where the thumb is: to the start, back 5 s, Play, forward 5 s, to the end
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    TransportIcon(Icons.Outlined.FirstPage, "Playhead to the start") { place(start); if (view.first > start) view = Trim.centred(start, end) }
                    TransportIcon(Icons.Outlined.Replay5, "Back 5 seconds") { place(maxOf(0, head - 5000)) }
                    Box(Modifier.size(width = 96.dp, height = 64.dp).clip(RoundedCornerShape(24.dp)).background(T.primary)
                        .clickable(role = Role.Button) { when { sounding -> ClipPlayer.pause(); trimPlaying -> ClipPlayer.resume(); else -> playFromHead() } }
                        .semantics { contentDescription = if (sounding) "Pause" else "Play from the playhead" }, contentAlignment = Alignment.Center) {
                        Icon(if (sounding) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(32.dp))
                    }
                    TransportIcon(Icons.Outlined.Forward5, "Forward 5 seconds") { place(if (duration > 0) minOf(duration, head + 5000) else head + 5000) }
                    TransportIcon(Icons.Outlined.LastPage, "Playhead to 3 seconds before the end") {
                        place(maxOf(start, end - 3000)); if (view.last < end) view = Trim.centred(start, end)
                    }
                }
            }
        }

        if (askDiscard) AlertDialog(
            onDismissRequest = { askDiscard = false },
            containerColor = T.surface,
            title = { Text("Discard your changes?", style = Type.cardTitle.copy(fontSize = 18.sp)) },
            text = { Text("The clip stays as it was: ${clipLength(c.endMs - c.startMs)}, from ${clockAt(r, c.startMs)}.", style = Type.body.copy(fontSize = 16.sp, color = T.text2)) },
            confirmButton = { TextButton({ askDiscard = false; close() }) { Text("Discard", color = Tints.rec.ink) } },
            dismissButton = { TextButton({ askDiscard = false }) { Text("Keep editing", color = T.accent) } },
        )
    }
}

internal enum class GesturePhase { Down, Move, Up, Cancel }

/**
 * The sound with its ends, playhead and a ruler along the bottom. One finger: grab a handle to move
 * that end; anywhere else (the sound or the ruler) places the playhead and drags it. Two fingers:
 * pinch to zoom, which keeps the kept part in the middle; anything the first finger had moved goes back.
 *
 * [onGesture] gets the target ("start", "end" or "head"), the phase and the time under the finger.
 */
@Composable
private fun SoundView(
    r: Recording, envelope: List<Float>, chunks: Map<Long, FloatArray>, loudest: Float,
    view: LongRange, start: Long, end: Long, head: Long, active: String, dragging: String?,
    modifier: Modifier,
    onGesture: (target: String, phase: GesturePhase, ms: Long, delta: Long) -> Unit,
    onZoom: (span: Long) -> Unit,
    viewNow: () -> LongRange, startNow: () -> Long, endNow: () -> Long, restore: (Long, Long) -> Unit,
) {
    val density = LocalDensity.current
    // the ends' pills, and how far around one a touch still grabs it: a little to either side, and only
    // as high as the pill itself (plus a finger's edge), so the line of the kept part above and below
    // it moves the playhead, not the end
    val pillW = with(density) { 10.dp.toPx() }; val pillH = with(density) { 56.dp.toPx() }
    val grabX = with(density) { 22.dp.toPx() }; val grabY = pillH / 2 + with(density) { 8.dp.toPx() }
    val labelH = with(density) { 40.dp.toPx() }
    val measurer = rememberTextMeasurer()
    val labelStyle = Type.small.copy(fontSize = 12.sp, fontFeatureSettings = "tnum", color = T.text2)
    val halfStyle = Type.small.copy(fontSize = 11.sp, fontFeatureSettings = "tnum", color = T.text2.copy(alpha = 0.7f))
    val bubbleStyle = Type.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = T.ground)
    val gesture by rememberUpdatedState(onGesture)
    val zoomer by rememberUpdatedState(onZoom)
    // the ruler's labelled step and where it sits, as last drawn: dragging the playhead past one gives a light tick
    val marks = remember { LongArray(2) { 1L } }

    Canvas(
        modifier.clip(RoundedCornerShape(28.dp)).background(T.surface)
            .semantics {
                contentDescription = "Clip editor. Keeps ${clockAt(r, start)} to ${clockAt(r, end)}, ${clipLength(end - start)}. " +
                    "Playhead at ${clockAt(r, head)}. Use the buttons below to move the ends and the playhead."
            }
            // keyed by nothing that changes while editing, so a pinch that zooms the view doesn't cut itself off
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat()
                    val v0 = viewNow()
                    val span0 = (v0.last - v0.first).coerceAtLeast(1)
                    fun msAt(x: Float, v: LongRange = viewNow()) =
                        v.first + (x.coerceIn(0f, w) / w * (v.last - v.first).coerceAtLeast(1)).toLong()
                    val s0 = startNow(); val e0 = endNow()
                    val sx = (s0 - v0.first) / span0.toFloat() * w
                    val ex = (e0 - v0.first) / span0.toFloat() * w
                    val x0 = down.position.x
                    val soundMid = (with(density) { 20.dp.toPx() } + size.height - labelH - with(density) { 4.dp.toPx() }) / 2
                    val onPill = abs(down.position.y - soundMid) <= grabY
                    // only a pill moves its end; anything else, the line above or below it included, is the playhead
                    var target = when {
                        !onPill -> "head"
                        abs(x0 - sx) <= grabX && abs(x0 - sx) <= abs(x0 - ex) -> "start"
                        abs(x0 - ex) <= grabX -> "end"
                        else -> "head"
                    }
                    gesture(target, GesturePhase.Down, msAt(x0), 0)
                    fun markOf(ms: Long) = Math.floorDiv(ms + marks[1], marks[0].coerceAtLeast(1))
                    var lastMark = markOf(msAt(x0))
                    var moved = false
                    var pinch: Pair<Float, LongRange>? = null // finger gap and view when the pinch began
                    var lastX = x0
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            val a = pressed[0].position; val b = pressed[1].position
                            val gap = hypot(a.x - b.x, a.y - b.y).coerceAtLeast(1f)
                            if (pinch == null) {
                                // a second finger: this is a zoom, so whatever the first one did is undone
                                if (target == "start" || target == "end") restore(s0, e0)
                                if (target == "head") gesture("head", GesturePhase.Cancel, 0, 0)
                                target = "zoom"
                                pinch = gap to viewNow()
                            } else {
                                val (g0, pv) = pinch
                                zoomer(((pv.last - pv.first).coerceAtLeast(1) * g0 / gap).toLong())
                            }
                            ev.changes.forEach { it.consume() }
                            continue
                        }
                        val ch = pressed.firstOrNull { it.id == down.id } ?: pressed[0]
                        val x = ch.position.x.coerceIn(0f, w)
                        lastX = x
                        if (target != "zoom") {
                            if (abs(x - x0) > viewConfiguration.touchSlop) moved = true
                            if (moved || target == "head") gesture(target, GesturePhase.Move, msAt(x), 0)
                            if (target == "head") {
                                val m = markOf(msAt(x))
                                if (m != lastMark) { lastMark = m; Feedback.mark() }
                            }
                        }
                        ch.consume()
                    }
                    when (target) {
                        "start", "end" -> if (moved) gesture(target, GesturePhase.Up, 0, 0) else gesture(target, GesturePhase.Cancel, 0, 0)
                        "head" -> gesture("head", GesturePhase.Up, msAt(lastX), 0)
                    }
                }
            },
    ) {
        val span = (view.last - view.first).coerceAtLeast(1)
        fun xAt(ms: Long) = (ms - view.first) / span.toFloat() * size.width
        val sx = xAt(start); val ex = xAt(end)
        // the sound sits above the ruler; the playhead runs its full height, the kept part's
        // highlight a little inside that, and the bars inside the highlight
        val top = 20.dp.toPx(); val bottom = size.height - labelH - 4.dp.toPx()
        val mid = (top + bottom) / 2
        val inset = 10.dp.toPx()
        // the kept part: a lighter rounded panel behind its bars
        drawRoundRect(T.secondaryContainer.copy(alpha = 0.55f), Offset(sx, top + inset), Size((ex - sx).coerceAtLeast(0f), bottom - top - 2 * inset), CornerRadius(24.dp.toPx()))
        // thick bars with round ends, mirrored about the middle: grey outside the clip, lit inside. Each
        // bar is the loudest moment of its slice of the audio itself, to scale: pauses are low, words tall.
        val total = maxOf(r.durationMs, envelope.size * Trim.ENVELOPE_MS)
        val pitch = 7.dp.toPx(); val bw = 3.5.dp.toPx()
        val maxH = (bottom - top - 2 * inset) * 0.92f
        val bars = (size.width / pitch).toInt().coerceAtLeast(12)
        val step0 = size.width / bars
        for (k in 0 until bars) {
            val t0 = view.first + span * k / bars
            val t1 = view.first + span * (k + 1) / bars
            if (t1 <= 0 || t0 >= total) continue // past the ends of the recording: no sound
            val a = (Waveform.peak(t0, t1, chunks, envelope) / loudest).coerceIn(0f, 1f)
            val h = maxOf(a * maxH, bw)
            val cx = k * step0 + step0 / 2
            val lit = (t0 + t1) / 2 in start..end
            drawLine(if (lit) T.primary else T.waveform, Offset(cx, mid - h / 2 + bw / 2), Offset(cx, mid + h / 2 - bw / 2), bw, StrokeCap.Round)
        }
        // the ruler: a mark at every small step, a longer one halfway, and the longest with its clock time
        val sample = measurer.measure("22:35:30", labelStyle).size.width
        // labels as close as they fit, and a short one halfway when there's room: zoom in and the times get finer
        val ruler = Ruler.pick(span, size.width, sample + 16.dp.toPx(), 0f, 6.dp.toPx())
        val shortW = measurer.measure(":25", halfStyle).size.width
        val halves = ruler.labelsHalves(size.width * (ruler.major / 2) / span, sample.toFloat(), shortW.toFloat(), 10.dp.toPx())
        val shift = if (r.session) Math.floorMod(r.startedAt, ruler.minor) else 0L // file time of a round clock time
        marks[0] = ruler.major; marks[1] = if (r.session) Math.floorMod(r.startedAt, ruler.major) else 0L
        val y0 = size.height - labelH + 2.dp.toPx()
        val rulerInk = T.text2.copy(alpha = 0.55f)
        var t = ((view.first + shift) / ruler.minor) * ruler.minor - shift
        while (t <= view.last) {
            if (t >= view.first && t >= 0 && (total <= 0 || t <= total)) {
                val x = xAt(t)
                val clock = if (r.session) t + Math.floorMod(r.startedAt, ruler.major) else t
                val kind = ruler.kind(clock)
                val len = when (kind) { 2 -> 10.dp.toPx(); 1 -> 7.dp.toPx(); else -> 4.dp.toPx() }
                drawLine(if (kind == 2) T.text2 else rulerInk, Offset(x, y0), Offset(x, y0 + len), if (kind == 2) 1.5.dp.toPx() else 1.dp.toPx())
                if (kind == 1 && halves) {
                    val m = measurer.measure(Ruler.short(clockAt(r, t)), halfStyle)
                    val lx = x - m.size.width / 2
                    if (lx >= 6.dp.toPx() && lx + m.size.width <= size.width - 6.dp.toPx()) drawText(m, topLeft = Offset(lx, y0 + 12.dp.toPx()))
                }
                if (kind == 2) {
                    var label = clockAt(r, t)
                    if (ruler.major >= 60_000 && label.endsWith(":00") && label.count { it == ':' } == 2) label = label.dropLast(3)
                    val m = measurer.measure(label, labelStyle)
                    val lx = x - m.size.width / 2
                    if (lx >= 6.dp.toPx() && lx + m.size.width <= size.width - 6.dp.toPx()) drawText(m, topLeft = Offset(lx, y0 + 12.dp.toPx()))
                }
            }
            t += ruler.minor
        }
        // the playhead: a thin line with round ends, the full height of the sound
        if (head in view) {
            val px = xAt(head)
            val w = 3.dp.toPx()
            drawLine(T.tertiary, Offset(px, top + w / 2), Offset(px, bottom - w / 2), w, StrokeCap.Round)
        }
        // the two ends: a big pill on each edge of the kept part, white while it's the one being moved
        for ((x, which) in listOf(sx to "start", ex to "end")) {
            val lit = active == which || dragging == which
            val gw = pillW; val gh = pillH
            drawRoundRect(if (lit) T.text else T.primary, Offset(x - gw / 2, mid - gh / 2), Size(gw, gh), CornerRadius(gw / 2))
        }
        // while dragging, the time in a white pill over the ruler, kept inside the card
        fun bubble(x: Float, text: String) {
            val m = measurer.measure(text, bubbleStyle)
            val bw2 = m.size.width + 16.dp.toPx(); val bh = m.size.height + 8.dp.toPx()
            val bx = (x - bw2 / 2).coerceIn(12.dp.toPx(), size.width - bw2 - 12.dp.toPx())
            val by = size.height - labelH + 10.dp.toPx()
            drawRoundRect(Color.White, Offset(bx, by), Size(bw2, bh), CornerRadius(bh / 2))
            drawText(m, topLeft = Offset(bx + 8.dp.toPx(), by + 4.dp.toPx()))
        }
        if (head in view && dragging == "head") bubble(xAt(head), clockAt(r, head))
        if (dragging == "start" || dragging == "end") bubble(if (dragging == "start") sx else ex, "${if (dragging == "start") "Start" else "End"} " + clockAt(r, if (dragging == "start") start else end))
    }
}

/**
 * The whole recording: its sound in a strip, the clip lit, the playhead, and the part shown in the
 * editor as a window with a handle on each side; under it a ruler of the recording's length, from
 * 0:00 to its end. Drag a handle to show more or less, the window's middle to move along, or tap
 * elsewhere to move the window there.
 */
@Composable
private fun Overview(r: Recording, envelope: List<Float>, duration: Long, view: LongRange, start: Long, end: Long, head: Long,
                     modifier: Modifier, onChange: (LongRange) -> Unit) {
    val total = maxOf(duration, end, 1L)
    val changer by rememberUpdatedState(onChange)
    val viewNow by rememberUpdatedState(view)
    val measurer = rememberTextMeasurer()
    val labelStyle = Type.small.copy(fontSize = 11.sp, fontFeatureSettings = "tnum", color = T.text2)
    val loudest = remember(envelope.size / 600) { Waveform.scale(envelope) }
    val density = LocalDensity.current
    val stripH = with(density) { 36.dp.toPx() }
    val minW = with(density) { 40.dp.toPx() }
    /** Where the window is drawn: at least [minW] wide, so its handles can be held. */
    fun shown(w: Float, v: LongRange): Pair<Float, Float> {
        var a = v.first.coerceAtLeast(0) / total.toFloat() * w
        var b = v.last.coerceAtMost(total) / total.toFloat() * w
        if (b - a < minW) { val c = (a + b) / 2; a = (c - minW / 2).coerceIn(0f, w - minW); b = a + minW }
        return a to b
    }
    Canvas(modifier
        .semantics { contentDescription = "Whole recording, ${clipLength(total)}. Showing ${clockAt(r, view.first.coerceAtLeast(0))} to ${clockAt(r, view.last.coerceAtMost(total))}. Drag the window's handles to show more or less, or its middle to move along." }
        .pointerInput(total) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val w = size.width.toFloat()
                fun at(x: Float) = (x.coerceIn(0f, w) / w * total).toLong()
                var v = viewNow
                val (a, b) = shown(w, v)
                val x0 = down.position.x
                val zone = 18.dp.toPx()
                var mode = when {
                    abs(x0 - a) <= zone && (x0 < (a + b) / 2 || abs(x0 - a) < abs(x0 - b)) -> "left"
                    abs(x0 - b) <= zone -> "right"
                    x0 > a && x0 < b -> "pan"
                    else -> "jump"
                }
                val span = (v.last - v.first).coerceAtLeast(1)
                fun panTo(first: Long): LongRange {
                    val f = if (span >= total) -(span - total) / 2 else first.coerceIn(0, total - span)
                    return f..(f + span)
                }
                if (mode == "jump") { v = panTo(at(x0) - span / 2); changer(v); mode = "pan" }
                val grabbed = at(x0) - v.first
                down.consume()
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    val t = at(ch.position.x)
                    when (mode) {
                        "left" -> changer(t.coerceIn(0, maxOf(0, v.last - 4000))..v.last)
                        "right" -> changer(v.first..t.coerceIn(v.first + 4000, maxOf(total, v.first + 4000)))
                        else -> changer(panTo(t - grabbed))
                    }
                    ch.consume()
                }
            }
        }) {
        val w = size.width
        fun xAt(ms: Long) = ms / total.toFloat() * w
        drawRoundRect(T.surface, Offset.Zero, Size(w, stripH), CornerRadius(14.dp.toPx()))
        // the sound of the whole recording, the clip lit
        val bars = (w / 4.dp.toPx()).toInt().coerceAtLeast(20)
        val bw = w / bars
        for (k in 0 until bars) {
            val t0 = total * k / bars; val t1 = total * (k + 1) / bars
            var p = 0f
            var i = (t0 / Trim.ENVELOPE_MS).toInt()
            while (i <= (t1 / Trim.ENVELOPE_MS).toInt()) { val e = envelope.getOrNull(i) ?: 0f; if (e * e > p) p = e * e; i++ }
            val h = maxOf((p / loudest).coerceIn(0f, 1f) * stripH * 0.7f, 2.dp.toPx())
            drawRect(if ((t0 + t1) / 2 in start..end) T.primary else T.waveform, Offset(k * bw + bw * 0.25f, (stripH - h) / 2), Size(bw * 0.5f, h))
        }
        // the part shown below, with a handle on each side
        val (vx, vx2) = shown(w, view)
        val inset = 2.dp.toPx()
        drawRoundRect(Color.White.copy(alpha = 0.12f), Offset(vx, inset), Size(vx2 - vx, stripH - 2 * inset), CornerRadius(10.dp.toPx()))
        drawRoundRect(Color.White, Offset(vx, inset), Size(vx2 - vx, stripH - 2 * inset), CornerRadius(10.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        val hw = 6.dp.toPx(); val hh = 22.dp.toPx()
        for (x in listOf(vx, vx2)) {
            drawRoundRect(Color.White, Offset(x - hw / 2, (stripH - hh) / 2), Size(hw, hh), CornerRadius(hw / 2))
            drawLine(T.ground.copy(alpha = 0.5f), Offset(x, (stripH - hh) / 2 + 6.dp.toPx()), Offset(x, (stripH + hh) / 2 - 6.dp.toPx()), 1.dp.toPx())
        }
        // the playhead
        drawLine(T.tertiary, Offset(xAt(head), 0f), Offset(xAt(head), stripH), 2.dp.toPx())
        // the ruler: the recording's length from 0:00, the end marked with its whole length
        val endLabel = measurer.measure(clipLength(total), labelStyle)
        val ruler = Ruler.pick(total, w, measurer.measure("00:00", labelStyle).size.width + 18.dp.toPx(), w / 7f, 5.dp.toPx())
        val y0 = stripH + 3.dp.toPx()
        var t = 0L
        while (t <= total) {
            val x = xAt(t)
            val kind = ruler.kind(t)
            val len = when (kind) { 2 -> 7.dp.toPx(); 1 -> 5.dp.toPx(); else -> 3.dp.toPx() }
            drawLine(if (kind == 2) T.text2 else T.text2.copy(alpha = 0.5f), Offset(x.coerceAtMost(w - 1f), y0), Offset(x.coerceAtMost(w - 1f), y0 + len), 1.dp.toPx())
            if (kind == 2) {
                val m = measurer.measure(clipLength(t), labelStyle)
                val lx = (x - m.size.width / 2).coerceAtLeast(0f)
                if (lx + m.size.width < w - endLabel.size.width - 8.dp.toPx()) drawText(m, topLeft = Offset(lx, y0 + 9.dp.toPx()))
            }
            t += ruler.minor
        }
        drawLine(T.text2, Offset(w - 1f, y0), Offset(w - 1f, y0 + 7.dp.toPx()), 1.dp.toPx())
        drawText(endLabel, topLeft = Offset(w - endLabel.size.width, y0 + 9.dp.toPx()))
    }
}

/** A tonal pill with an icon and a word, for the editor's tools: 40 dp to see, 48 dp to touch. */
@Composable
private fun ToolPill(icon: ImageVector, text: String, description: String, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    val ink = if (enabled || busy) T.onSecondaryContainer else T.muted
    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 40.dp).clip(CircleShape).background(if (enabled || busy) T.secondaryContainer else T.surface)
            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = ink, strokeWidth = 2.dp)
            else Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
            Text(text, style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink), maxLines = 1)
        }
    }
}

/** A round key of the editor's play controls, on the secondary container. */
@Composable
private fun TransportIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(52.dp).clip(CircleShape).background(T.secondaryContainer).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = T.onSecondaryContainer, modifier = Modifier.size(24.dp))
    }
}

/** A round icon button in the editor. */
@Composable
private fun EditorIcon(icon: ImageVector, label: String, size: Dp = 48.dp, glyph: Dp = if (size < 48.dp) 22.dp else 26.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (enabled) T.text else T.muted, modifier = Modifier.size(glyph))
    }
}

/** A pill of [EditorIcon]s: 40 dp tall to see, each key 48 dp to touch (the pill is drawn 4 dp inside its row). */
@Composable
private fun IconPill(content: @Composable () -> Unit) {
    Row(Modifier.height(48.dp).drawBehind {
        val inset = 4.dp.toPx()
        drawRoundRect(T.surface, Offset(0f, inset), Size(size.width, size.height - 2 * inset), CornerRadius(20.dp.toPx()))
    }, verticalAlignment = Alignment.CenterVertically) { content() }
}



@Composable
private fun NudgePill(text: String, description: String, modifier: Modifier, enabled: Boolean = true, main: Boolean = false,
                      shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp), onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).clip(shape).background(if (main && enabled) T.primary else T.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.mono.copy(fontSize = 13.sp, fontWeight = if (main) FontWeight.Bold else FontWeight.Medium,
            color = if (!enabled) T.muted else if (main) T.onPrimary else T.text), maxLines = 1)
    }
}
