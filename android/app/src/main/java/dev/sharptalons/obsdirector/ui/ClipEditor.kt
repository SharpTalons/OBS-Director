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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
 * - **Ends:** drag a handle; it settles in the nearest pause ([Trim.snap]), buzzes once and plays a
 *   moment there, so you hear the cut. Or place the playhead and use Start here / End here. ‹ › nudge
 *   the chosen end by half a second.
 * - **Playhead:** tap anywhere, or drag along the time strip under the sound; while playing, the sound
 *   moves with it, and the view pages along to keep it in sight.
 * - **Whole clip:** drag the lit part to move it, keeping its length.
 * - **Zoom:** pinch the sound with two fingers, or use − and +, to place an end exactly.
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
    val playback by ClipPlayer.playback.collectAsState()
    val envelope = RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope)
    val duration = Director.liveLengthMs(r.file) ?: r.durationMs.coerceAtLeast(envelope.size * Trim.ENVELOPE_MS)
    // the view: the clip with 15 s either side, widened when an end is dragged to its side, or zoomed
    var view by remember { mutableStateOf(Trim.window(c.startMs, c.endMs, duration)) }
    val trimPlaying = playback.playing && playback.key == "trim"
    val sounding = trimPlaying && !playback.paused
    var scrubbing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<String?>(null) } // an end or the whole clip, while a finger moves it
    val changed = start != c.startMs || end != c.endMs
    val durationNow by rememberUpdatedState(duration)
    val busy by Busy.now.collectAsState()
    val sharing = "share:" + clipKey(r, c) in busy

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
    fun hear(edge: String) {
        if (edge == "start") playClip(r, c, "trim", start, minOf(start + 2000, end))
        else if (edge == "end") playClip(r, c, "trim", maxOf(start, end - 2000), end)
    }
    fun settle(edge: String) {
        if (edge == "start") start = Trim.moveStart(start, end, Trim.snap(start, envelope))
        if (edge == "end") end = Trim.moveEnd(start, end, Trim.snap(end, envelope), duration)
        Feedback.detent()
        // an end pushed to the side of the view: show more
        if (start - view.first < 1500 || view.last - end < 1500) view = Trim.window(start, end, duration)
    }
    /** Puts the playhead at [ms]; the sound follows if it's playing. */
    fun place(ms: Long) {
        head = ms.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
        if (trimPlaying) ClipPlayer.seek(head)
    }
    fun playFromHead() {
        // plays across the clip with its margins and whatever is on screen, so zooming in doesn't cut it short
        val pad = Trim.window(start, end, duration)
        val from = minOf(pad.first, view.first)
        val to = maxOf(pad.last, view.last)
        val at = if (head in from..to) head else start
        head = at
        playClip(r, c, "trim", from, to, at)
    }
    /** Shows [span] ms with [anchorMs] staying at [frac] across the view. */
    fun zoomTo(span: Long, anchorMs: Long, frac: Float) {
        val s = span.coerceIn(4000, maxOf(4000, if (duration > 0) duration else 600_000))
        var a = anchorMs - (s * frac).toLong()
        if (duration > 0) a = a.coerceAtMost(duration - s)
        a = a.coerceAtLeast(0)
        view = a..(a + s)
    }
    fun zoom(factor: Double) {
        val span = view.last - view.first
        val anchor = if (head in view) head else (view.first + view.last) / 2
        zoomTo((span * factor).toLong(), anchor, ((anchor - view.first) / span.coerceAtLeast(1).toFloat()))
    }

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
                // the top bar: Close, what's being edited, Share, Save
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorIcon(Icons.Outlined.Close, "Close the editor") { if (changed) askDiscard = true else close() }
                    Column(Modifier.weight(1f)) {
                        Text("Edit clip", style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                        Text(clipTitle(r, c), style = Type.small.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // Share saves the edit first, so what's shared (or saved to the phone) is the clip as saved
                    Box(Modifier.size(48.dp).clip(CircleShape).background(T.secondaryContainer)
                        .clickable(enabled = !sharing, role = Role.Button) {
                            ClipPlayer.stop()
                            val now = c.copy(startMs = start, endMs = end)
                            if (changed) { ClipStore.updateClip(r.file, now); Director.toast("Saved · clip is ${clipLength(end - start)}") }
                            Busy.launch(scope, "share:" + clipKey(r, c)) { shareClipAudio(context, r, now) }
                        }
                        .semantics { contentDescription = if (changed) "Save, then share or save to phone" else "Share or save to phone" },
                        contentAlignment = Alignment.Center) {
                        if (sharing) CircularProgressIndicator(Modifier.size(22.dp), color = T.onSecondaryContainer, strokeWidth = 2.5.dp)
                        else Icon(Icons.Outlined.Share, null, tint = T.onSecondaryContainer, modifier = Modifier.size(22.dp))
                    }
                    PrimaryButton("Save", modifier = Modifier.widthIn(min = 88.dp), enabled = changed, height = 48.dp) {
                        ClipPlayer.stop()
                        ClipStore.updateClip(r.file, c.copy(startMs = start, endMs = end))
                        Director.toast("Clip trimmed to ${clipLength(end - start)}")
                        onClose()
                    }
                }

                Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // how long the clip is now, and from when to when, in the same clock times as everywhere below
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(clipLength(end - start), style = Type.timecode.copy(fontSize = 44.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp))
                                Text(if (changed) "was ${clipLength(c.endMs - c.startMs)}" else "long", style = Type.small.copy(fontSize = 14.sp, color = T.text2),
                                    modifier = Modifier.padding(start = 10.dp, bottom = 8.dp))
                            }
                            Text("${clockAt(r, start)}  →  ${clockAt(r, end)}", style = Type.mono.copy(fontSize = 14.sp, color = T.text2))
                        }
                        // put both ends back where they were
                        if (changed) Row(Modifier.height(40.dp).clip(CircleShape).background(T.secondaryContainer)
                            .clickable(role = Role.Button) { start = c.startMs; end = c.endMs; view = Trim.window(c.startMs, c.endMs, duration) }
                            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Restore, null, tint = T.onSecondaryContainer, modifier = Modifier.size(18.dp))
                            Text("Reset", style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer))
                        }
                    }

                    // the whole recording in one line: where the clip sits, and the part shown below (drag to move it); zoom beside it
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Overview(r, envelope, duration, view, start, end, head, Modifier.weight(1f).height(40.dp)) { centre ->
                            val span = view.last - view.first
                            var a = centre - span / 2
                            if (duration > 0) a = a.coerceAtMost(duration - span)
                            a = a.coerceAtLeast(0)
                            view = a..(a + span)
                        }
                        Row(Modifier.height(40.dp).clip(CircleShape).background(T.surface), verticalAlignment = Alignment.CenterVertically) {
                            EditorIcon(Icons.Outlined.ZoomOut, "Zoom out. Showing ${clipLength(view.last - view.first)}", size = 40.dp) { zoom(2.0) }
                            EditorIcon(Icons.Outlined.ZoomIn, "Zoom in", size = 40.dp, enabled = view.last - view.first > 4000) { zoom(0.5) }
                        }
                    }

                    // the sound: drag an end, tap or drag the time strip to place the playhead, pinch to zoom
                    SoundView(
                        r, envelope, view, start, end, head, active, dragging,
                        modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 180.dp, max = 300.dp),
                        onGesture = { target, phase, ms, delta ->
                            when (phase) {
                                GesturePhase.Down -> {
                                    if (target == "start" || target == "end") { active = target; dragging = target; if (sounding) ClipPlayer.stop() }
                                    if (target == "head") { scrubbing = true; head = ms }
                                }
                                GesturePhase.Move -> when (target) {
                                    "start" -> start = Trim.moveStart(start, end, ms)
                                    "end" -> end = Trim.moveEnd(start, end, ms, durationNow)
                                    "head" -> head = ms
                                    "both" -> {
                                        if (sounding) ClipPlayer.stop()
                                        dragging = "both"
                                        val len = end - start
                                        start = Trim.moveBoth(delta, delta + len, ms - delta, durationNow)
                                        end = start + len
                                    }
                                }
                                GesturePhase.Up -> {
                                    dragging = null
                                    when (target) {
                                        "start", "end" -> { settle(target); hear(target) }
                                        "head" -> { scrubbing = false; place(ms) }
                                    }
                                }
                                GesturePhase.Cancel -> { scrubbing = false; dragging = null }
                            }
                        },
                        onZoom = { span, anchor, frac -> zoomTo(span, anchor, frac) },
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
                                Row(Modifier.weight(1f).height(48.dp).clip(CircleShape).background(if (on) T.primaryContainer else Color.Transparent)
                                    .clickable(role = Role.Tab) {
                                        active = which
                                        place(if (which == "start") start else maxOf(start, end - 3000))
                                        if (head !in view) view = Trim.window(start, end, duration)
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
                            if (which == "start") start = Trim.moveStart(start, end, start + ms) else end = Trim.moveEnd(start, end, end + ms, duration)
                            hear(which)
                        }
                        val hereOk = if (which == "start") head < end - Trim.MIN_MS + 1 else head > start + Trim.MIN_MS - 1
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            NudgePill("−1 s", "Move the $which 1 second earlier", Modifier.weight(1f), shape = RoundedCornerShape(24.dp, 6.dp, 6.dp, 24.dp)) { nudge(-1000) }
                            NudgePill("−0.1", "Move the $which a tenth of a second earlier", Modifier.weight(1f), shape = RoundedCornerShape(6.dp)) { nudge(-100) }
                            NudgePill("Set here", "Move the $which to the playhead", Modifier.weight(1.6f), enabled = hereOk, main = true, shape = RoundedCornerShape(6.dp)) {
                                if (which == "start") start = Trim.moveStart(start, end, head) else end = Trim.moveEnd(start, end, head, duration)
                                Feedback.detent()
                            }
                            NudgePill("+0.1", "Move the $which a tenth of a second later", Modifier.weight(1f), shape = RoundedCornerShape(6.dp)) { nudge(100) }
                            NudgePill("+1 s", "Move the $which 1 second later", Modifier.weight(1f), shape = RoundedCornerShape(6.dp, 24.dp, 24.dp, 6.dp)) { nudge(1000) }
                        }
                    }
                }

                // play controls, at the bottom where the thumb is: to the start, back 5 s, Play, forward 5 s, to the end
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    TransportIcon(Icons.Outlined.FirstPage, "Playhead to the start") { place(start); if (view.first > start) view = Trim.window(start, end, duration) }
                    TransportIcon(Icons.Outlined.Replay5, "Back 5 seconds") { place(maxOf(0, head - 5000)) }
                    Box(Modifier.size(width = 96.dp, height = 64.dp).clip(RoundedCornerShape(24.dp)).background(T.primary)
                        .clickable(role = Role.Button) { when { sounding -> ClipPlayer.pause(); trimPlaying -> ClipPlayer.resume(); else -> playFromHead() } }
                        .semantics { contentDescription = if (sounding) "Pause" else "Play from the playhead" }, contentAlignment = Alignment.Center) {
                        Icon(if (sounding) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(32.dp))
                    }
                    TransportIcon(Icons.Outlined.Forward5, "Forward 5 seconds") { place(if (duration > 0) minOf(duration, head + 5000) else head + 5000) }
                    TransportIcon(Icons.Outlined.LastPage, "Playhead to 3 seconds before the end") {
                        place(maxOf(start, end - 3000)); if (view.last < end) view = Trim.window(start, end, duration)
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
 * The sound with its ends, playhead and time strip. One finger: grab an end, the time strip (the
 * playhead), the lit part (the whole clip), or tap to place the playhead. Two fingers: pinch to zoom
 * around where the fingers are; anything the first finger had moved goes back.
 *
 * [onGesture] gets the target, the phase and the time under the finger; for "both" its last value
 * is the clip's start when the drag began, and the time is that start plus how far it was dragged.
 */
@Composable
private fun SoundView(
    r: Recording, envelope: List<Float>, view: LongRange, start: Long, end: Long, head: Long, active: String, dragging: String?,
    modifier: Modifier,
    onGesture: (target: String, phase: GesturePhase, ms: Long, delta: Long) -> Unit,
    onZoom: (span: Long, anchorMs: Long, frac: Float) -> Unit,
    viewNow: () -> LongRange, startNow: () -> Long, endNow: () -> Long, restore: (Long, Long) -> Unit,
) {
    val density = LocalDensity.current
    val grab = with(density) { 28.dp.toPx() }
    val rulerH = with(density) { 30.dp.toPx() }
    val measurer = rememberTextMeasurer()
    val rulerStyle = Type.mono.copy(fontSize = 11.sp, color = T.muted)
    val rulerStrong = Type.mono.copy(fontSize = 11.sp, color = T.text2)
    val bubbleStyle = Type.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = T.ground)
    val flagStyle = Type.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = T.onPrimaryContainer)
    val flagActive = Type.mono.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = T.ground)
    val gesture by rememberUpdatedState(onGesture)
    val zoomer by rememberUpdatedState(onZoom)

    Canvas(
        modifier.clip(RoundedCornerShape(28.dp)).background(T.sunken)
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
                    val inRuler = down.position.y > size.height - rulerH
                    // what was grabbed: an end, the time strip (playhead), the kept part (move it), or elsewhere
                    var target = when {
                        inRuler -> "head"
                        abs(x0 - sx) <= grab && abs(x0 - sx) <= abs(x0 - ex) -> "start"
                        abs(x0 - ex) <= grab -> "end"
                        x0 > sx && x0 < ex -> "both"
                        else -> "head"
                    }
                    if (target != "both") gesture(target, GesturePhase.Down, msAt(x0), 0)
                    var moved = false
                    var pinch: Triple<Float, LongRange, Float>? = null // finger gap, view and centre when the pinch began
                    var lastX = x0
                    down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            val a = pressed[0].position; val b = pressed[1].position
                            val gap = hypot(a.x - b.x, a.y - b.y).coerceAtLeast(1f)
                            val cx = ((a.x + b.x) / 2).coerceIn(0f, w)
                            if (pinch == null) {
                                // a second finger: this is a zoom, so whatever the first one did is undone
                                if (moved && (target == "start" || target == "end" || target == "both")) restore(s0, e0)
                                if (target == "head") gesture("head", GesturePhase.Cancel, 0, 0)
                                target = "zoom"
                                pinch = Triple(gap, viewNow(), cx)
                            } else {
                                val (g0, pv, c0) = pinch
                                val pspan = (pv.last - pv.first).coerceAtLeast(1)
                                val anchor = pv.first + (c0 / w * pspan).toLong()
                                zoomer((pspan * g0 / gap).toLong(), anchor, cx / w)
                            }
                            ev.changes.forEach { it.consume() }
                            continue
                        }
                        val ch = pressed.firstOrNull { it.id == down.id } ?: pressed[0]
                        val x = ch.position.x.coerceIn(0f, w)
                        lastX = x
                        if (target != "zoom") {
                            if (abs(x - x0) > viewConfiguration.touchSlop) moved = true
                            if (moved) when (target) {
                                "both" -> gesture("both", GesturePhase.Move, s0 + ((x - x0) / w * span0).toLong(), s0)
                                else -> gesture(target, GesturePhase.Move, msAt(x), 0)
                            }
                        }
                        ch.consume()
                    }
                    // a tap that didn't drag anything puts the playhead there
                    if (!moved && target == "both") { target = "head"; gesture("head", GesturePhase.Down, msAt(x0), 0) }
                    when (target) {
                        "start", "end" -> if (moved) gesture(target, GesturePhase.Up, 0, 0)
                        "head" -> gesture("head", GesturePhase.Up, msAt(if (moved) lastX else x0), 0)
                    }
                }
            },
    ) {
        val span = (view.last - view.first).coerceAtLeast(1)
        val waveH = size.height - rulerH
        fun xAt(ms: Long) = (ms - view.first) / span.toFloat() * size.width
        val sx = xAt(start); val ex = xAt(end)
        // outside the clip is dimmed, the kept part lit
        drawRect(T.waveSelection, Offset(sx, 0f), Size(ex - sx, waveH))
        val bars = (size.width / 5f).toInt().coerceAtLeast(20)
        val bw = size.width / bars
        for (k in 0 until bars) {
            val t = view.first + span * k / bars
            val a = (envelope.getOrNull((t / Trim.ENVELOPE_MS).toInt()) ?: 0.08f).coerceIn(0.06f, 1f)
            val h = a * waveH * 0.8f
            drawRect(if (t in start..end) T.primary else T.waveform, Offset(k * bw + bw * 0.2f, (waveH - h) / 2), Size(bw * 0.6f, h))
        }
        // the time strip, in the clock times used everywhere in the editor. The step is picked so the
        // times never crowd, and the ticks sit on round times of day (22:35:00, 22:35:30, …). A time
        // that wouldn't fit whole at an edge is left out rather than cut.
        drawRect(T.raised, Offset(0f, waveH), Size(size.width, rulerH))
        val sample = measurer.measure("22:35:30", rulerStyle).size.width
        val step = listOf(1000L, 2000L, 5000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 900_000L, 1_800_000L)
            .firstOrNull { size.width * it / span >= sample + 20.dp.toPx() } ?: 3_600_000L
        val shift = if (r.session) Math.floorMod(r.startedAt, step) else 0L // file time of a round clock time
        val minor = step / 2
        var t = ((view.first + shift) / minor + 1) * minor - shift
        while (t < view.last) {
            val x = xAt(t)
            val major = Math.floorMod(t + shift, step) == 0L
            drawRect(if (major) T.text2 else T.muted, Offset(x - 0.5f, waveH), Size(1f, if (major) 7.dp.toPx() else 4.dp.toPx()))
            if (major) {
                var label = clockAt(r, t)
                if (step >= 60_000 && label.endsWith(":00") && label.count { it == ':' } == 2) label = label.dropLast(3)
                val m = measurer.measure(label, if (t in start..end) rulerStrong else rulerStyle)
                val lx = x - m.size.width / 2
                if (lx >= 4.dp.toPx() && lx + m.size.width <= size.width - 4.dp.toPx()) drawText(m, topLeft = Offset(lx, waveH + 10.dp.toPx()))
            }
            t += minor
        }
        // the two handles: a line with a rounded grip, white for the end touched last, and a flag with its time at the foot
        val flagY = waveH - 26.dp.toPx()
        for ((x, which) in listOf(sx to "start", ex to "end")) {
            val lit = active == which || dragging == which
            val col = if (lit) T.text else T.primary
            val line = 2.dp.toPx(); val gw = 16.dp.toPx(); val gh = 44.dp.toPx()
            drawRect(col, Offset(x - line / 2, 0f), Size(line, waveH))
            drawRoundRect(col, Offset(x - gw / 2, waveH / 2 - gh / 2), Size(gw, gh), CornerRadius(gw / 2))
            for (k in listOf(-2.5f, 2.5f)) drawRect(T.sunken, Offset(x + k.dp.toPx() - 0.5.dp.toPx(), waveH / 2 - 9.dp.toPx()), Size(1.dp.toPx(), 18.dp.toPx()))
            val m = measurer.measure(clockAt(r, if (which == "start") start else end), if (lit) flagActive else flagStyle)
            val fw = m.size.width + 14.dp.toPx(); val fh = m.size.height + 6.dp.toPx()
            // the start's flag reaches into the clip from its left edge, the end's from its right
            val fx = (if (which == "start") x else x - fw).coerceIn(0f, size.width - fw)
            drawRoundRect(if (lit) T.text else T.primaryContainer, Offset(fx, flagY), Size(fw, fh), CornerRadius(fh / 2))
            drawText(m, topLeft = Offset(fx + 7.dp.toPx(), flagY + 3.dp.toPx()))
        }
        // a time in a white pill at the top of the sound, kept inside it
        fun bubble(x: Float, text: String) {
            val m = measurer.measure(text, bubbleStyle)
            val bw = m.size.width + 16.dp.toPx(); val bh = m.size.height + 8.dp.toPx()
            val bx = (x - bw / 2).coerceIn(0f, size.width - bw)
            drawRoundRect(Color.White, Offset(bx, 6.dp.toPx()), Size(bw, bh), CornerRadius(bh / 2))
            drawText(m, topLeft = Offset(bx + 8.dp.toPx(), 10.dp.toPx()))
        }
        // the playhead: a white line from the top of the sound to the time strip, with its time on top
        if (head in view) {
            val px = xAt(head)
            drawRect(Color.White, Offset(px - 1f, 0f), Size(2f, waveH + 6.dp.toPx()))
            val tri = Path().apply { moveTo(px - 5.dp.toPx(), waveH); lineTo(px + 5.dp.toPx(), waveH); lineTo(px, waveH + 6.dp.toPx()); close() }
            drawPath(tri, Color.White)
            if (dragging == null) bubble(px, clockAt(r, head))
        }
        when (dragging) {
            "both" -> bubble((sx + ex) / 2, clipLength(end - start) + " from " + clockAt(r, start))
            "start", "end" -> bubble(if (dragging == "start") sx else ex, "${if (dragging == "start") "Start" else "End"} " + clockAt(r, if (dragging == "start") start else end))
        }
    }
}

/**
 * The whole recording in one thin line: its sound, the clip lit, the part shown in the editor as
 * an outlined window, and the playhead. Tap or drag to move the window there.
 */
@Composable
private fun Overview(r: Recording, envelope: List<Float>, duration: Long, view: LongRange, start: Long, end: Long, head: Long,
                     modifier: Modifier, onMove: (centreMs: Long) -> Unit) {
    val total = maxOf(duration, view.last, end, 1L)
    val mover by rememberUpdatedState(onMove)
    Canvas(modifier.clip(RoundedCornerShape(14.dp)).background(T.surface)
        .semantics { contentDescription = "Whole recording. Showing ${clockAt(r, view.first)} to ${clockAt(r, view.last)}. Tap or drag to move." }
        .pointerInput(total) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun at(x: Float) = (x.coerceIn(0f, size.width.toFloat()) / size.width * total).toLong()
                mover(at(down.position.x)); down.consume()
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    mover(at(ch.position.x)); ch.consume()
                }
            }
        }) {
        fun xAt(ms: Long) = ms / total.toFloat() * size.width
        val bars = (size.width / 4.dp.toPx()).toInt().coerceAtLeast(20)
        val bw = size.width / bars
        for (k in 0 until bars) {
            val t = total * k / bars
            val a = (envelope.getOrNull((t / Trim.ENVELOPE_MS).toInt()) ?: 0.08f).coerceIn(0.08f, 1f)
            val h = a * size.height * 0.6f
            drawRect(if (t in start..end) T.primary else T.waveform.copy(alpha = 0.6f), Offset(k * bw + bw * 0.25f, (size.height - h) / 2), Size(bw * 0.5f, h))
        }
        val vx = xAt(view.first); val vw = (xAt(view.last) - vx).coerceAtLeast(6.dp.toPx())
        drawRoundRect(Color.White.copy(alpha = 0.10f), Offset(vx, 2.dp.toPx()), Size(vw, size.height - 4.dp.toPx()), CornerRadius(8.dp.toPx()))
        drawRoundRect(Color.White, Offset(vx, 2.dp.toPx()), Size(vw, size.height - 4.dp.toPx()), CornerRadius(8.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
        drawRect(Color.White, Offset(xAt(head) - 1f, 0f), Size(2f, size.height))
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
private fun EditorIcon(icon: ImageVector, label: String, size: Dp = 48.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (enabled) T.text else T.muted, modifier = Modifier.size(if (size < 48.dp) 22.dp else 26.dp))
    }
}



@Composable
private fun NudgePill(text: String, description: String, modifier: Modifier, enabled: Boolean = true, main: Boolean = false,
                      shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp), onClick: () -> Unit) {
    Box(
        modifier.height(48.dp).clip(shape).background(if (main && enabled) T.primary else T.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.mono.copy(fontSize = 13.sp, fontWeight = if (main) FontWeight.Bold else FontWeight.Medium,
            color = if (!enabled) T.muted else if (main) T.onPrimary else T.text), maxLines = 1)
    }
}
