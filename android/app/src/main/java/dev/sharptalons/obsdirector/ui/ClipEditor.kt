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
    // opening the editor stops whatever was playing (a clip, a recording), so only the editor sounds,
    // and turns the live mix off: it stays off until it's switched on again on Monitor. The clip
    // that's recording and the saved sound carry on underneath.
    LaunchedEffect(Unit) {
        if (ClipPlayer.playback.value.playing && ClipPlayer.playback.value.key != "trim") ClipPlayer.stop()
        if (Director.listening.value) Director.setListening(false)
    }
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

    Dialog(
        onDismissRequest = { if (changed) askDiscard = true else close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.fillMaxSize().widthIn(max = 720.dp)) {
                // the top bar: Close, what's being edited, Save
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    EditorIcon(Icons.Outlined.Close, "Close the editor") { if (changed) askDiscard = true else close() }
                    Column(Modifier.weight(1f).padding(start = 4.dp)) {
                        Text("Edit clip", style = Type.cardTitle.copy(fontSize = 18.sp, fontWeight = FontWeight.Medium), modifier = Modifier.semantics { heading() })
                        Text(clipTitle(r, c), style = Type.small.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    PrimaryButton("Save", modifier = Modifier.widthIn(min = 96.dp), enabled = changed, height = 44.dp) {
                        ClipPlayer.stop()
                        ClipStore.updateClip(r.file, c.copy(startMs = start, endMs = end))
                        Director.toast("Clip trimmed to ${clipLength(end - start)}")
                        onClose()
                    }
                }

                Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // how long the clip is now, large, with what it was beside it
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.Bottom) {
                        Text(clipLength(end - start), style = Type.timecode.copy(fontSize = 48.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp))
                        Text(if (changed) "Length · was ${clipLength(c.endMs - c.startMs)}" else "Length", style = Type.small.copy(fontSize = 14.sp, color = T.text2),
                            modifier = Modifier.weight(1f).padding(start = 10.dp, bottom = 10.dp))
                        // put both ends back where they were
                        if (changed) Row(Modifier.padding(bottom = 4.dp).height(40.dp).clip(CircleShape).background(T.secondaryContainer)
                            .clickable(role = Role.Button) { start = c.startMs; end = c.endMs; view = Trim.window(c.startMs, c.endMs, duration) }
                            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Restore, null, tint = T.onSecondaryContainer, modifier = Modifier.size(18.dp))
                            Text("Reset", style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer))
                        }
                    }

                    // the sound: a short window, so the ends' controls sit right under it
                    SoundView(
                        r, envelope, view, start, end, head, active, dragging,
                        hint = if (changed) null else if (envelope.isEmpty()) "Drag an end · pinch to zoom" else "Drag an end · it settles in a pause",
                        modifier = Modifier.fillMaxWidth().height(196.dp),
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

                    // the playhead's time, between going to the start and a few seconds before the end
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        EditorIcon(Icons.Outlined.FirstPage, "Go to the start", size = 44.dp) { place(start); if (view.first > start) view = Trim.window(start, end, duration) }
                        Text("Playhead  " + clockAt(r, head), style = Type.mono.copy(fontSize = 14.sp, color = T.text2), textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f))
                        EditorIcon(Icons.Outlined.LastPage, "Go to the end", size = 44.dp) {
                            place(maxOf(start, end - 3000)); if (view.last < end) view = Trim.window(start, end, duration)
                        }
                    }

                    // each end with its own controls: half a second earlier, to the playhead, half a second later
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EndCard("Start", clockAt(r, start), active == "start", Modifier.weight(1f),
                            hereEnabled = head < end - Trim.MIN_MS + 1,
                            onEarlier = { active = "start"; start = Trim.moveStart(start, end, start - 500); hear("start") },
                            onHere = { active = "start"; start = Trim.moveStart(start, end, head); Feedback.detent() },
                            onLater = { active = "start"; start = Trim.moveStart(start, end, start + 500); hear("start") })
                        EndCard("End", clockAt(r, end), active == "end", Modifier.weight(1f),
                            hereEnabled = head > start + Trim.MIN_MS - 1,
                            onEarlier = { active = "end"; end = Trim.moveEnd(start, end, end - 500, duration); hear("end") },
                            onHere = { active = "end"; end = Trim.moveEnd(start, end, head, duration); Feedback.detent() },
                            onLater = { active = "end"; end = Trim.moveEnd(start, end, end + 500, duration); hear("end") })
                    }
                }

                // the floating toolbar (Material You): play and skip, zoom, then send the edit away
                Row(Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp, bottom = 16.dp).height(64.dp).clip(CircleShape).background(T.primaryContainer)
                    .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ToolbarIcon(Icons.Outlined.Replay5, "Back 5 seconds") { place(maxOf(0, head - 5000)) }
                    // Material You's play button: a squircle in the primary colour
                    Box(Modifier.padding(horizontal = 2.dp).size(width = 64.dp, height = 48.dp).clip(RoundedCornerShape(16.dp)).background(T.primary)
                        .clickable(role = Role.Button) { when { sounding -> ClipPlayer.pause(); trimPlaying -> ClipPlayer.resume(); else -> playFromHead() } }
                        .semantics { contentDescription = if (sounding) "Pause" else "Play from the playhead" }, contentAlignment = Alignment.Center) {
                        Icon(if (sounding) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(28.dp))
                    }
                    ToolbarIcon(Icons.Outlined.Forward5, "Forward 5 seconds") { place(if (duration > 0) minOf(duration, head + 5000) else head + 5000) }
                    Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 28.dp).background(T.onPrimaryContainer.copy(alpha = 0.3f)))
                    ToolbarIcon(Icons.Outlined.ZoomOut, "Zoom out. Showing ${clipLength(view.last - view.first)}") { zoom(2.0) }
                    ToolbarIcon(Icons.Outlined.ZoomIn, "Zoom in", enabled = view.last - view.first > 4000) { zoom(0.5) }
                    Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 28.dp).background(T.onPrimaryContainer.copy(alpha = 0.3f)))
                    // Share and Export, both with the ends as they are on screen
                    Box {
                        var sending by remember { mutableStateOf(false) }
                        ToolbarIcon(Icons.Outlined.Share, "Share or export this edit") { sending = true }
                        DropdownMenu(sending, { sending = false }, containerColor = T.surfaceHigh, shape = RoundedCornerShape(16.dp)) {
                            DropdownMenuItem(text = { Text("Share", style = Type.body.copy(fontSize = 16.sp)) },
                                leadingIcon = { Icon(Icons.Outlined.Share, null, tint = T.text2) }, onClick = {
                                    sending = false; ClipPlayer.stop()
                                    scope.launch { shareClipAudio(context, r, c.copy(startMs = start, endMs = end)) }
                                })
                            DropdownMenuItem(text = { Text("Export to Music", style = Type.body.copy(fontSize = 16.sp)) },
                                leadingIcon = { Icon(Icons.Outlined.FileDownload, null, tint = T.text2) }, onClick = {
                                    sending = false; ClipPlayer.stop()
                                    scope.launch { exportClip(context, r, c.copy(startMs = start, endMs = end)) }
                                })
                        }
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
    hint: String?, modifier: Modifier,
    onGesture: (target: String, phase: GesturePhase, ms: Long, delta: Long) -> Unit,
    onZoom: (span: Long, anchorMs: Long, frac: Float) -> Unit,
    viewNow: () -> LongRange, startNow: () -> Long, endNow: () -> Long, restore: (Long, Long) -> Unit,
) {
    val density = LocalDensity.current
    val grab = with(density) { 28.dp.toPx() }
    val rulerH = with(density) { 24.dp.toPx() }
    val measurer = rememberTextMeasurer()
    val rulerStyle = Type.mono.copy(fontSize = 11.sp, color = T.muted)
    val bubbleStyle = Type.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = T.ground)
    val hintStyle = Type.small.copy(fontSize = 12.sp, color = T.muted)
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
                drawText(m, topLeft = Offset(lx, waveH + 8.dp.toPx()))
            }
            t += step; n++
        }
        // the two handles: a line with a rounded grip, white for the end touched last
        for ((x, which) in listOf(sx to "start", ex to "end")) {
            val col = if (active == which || dragging == which) T.text else T.primary
            val line = 2.dp.toPx(); val gw = 16.dp.toPx(); val gh = 44.dp.toPx()
            drawRect(col, Offset(x - line / 2, 0f), Size(line, waveH))
            drawRoundRect(col, Offset(x - gw / 2, waveH / 2 - gh / 2), Size(gw, gh), CornerRadius(gw / 2))
            for (k in listOf(-2.5f, 2.5f)) drawRect(T.sunken, Offset(x + k.dp.toPx() - 0.5.dp.toPx(), waveH / 2 - 9.dp.toPx()), Size(1.dp.toPx(), 18.dp.toPx()))
        }
        // a time in a white bubble at the top of the sound, kept inside it
        fun bubble(x: Float, text: String) {
            val m = measurer.measure(text, bubbleStyle)
            val bw = m.size.width + 12.dp.toPx(); val bh = m.size.height + 4.dp.toPx()
            val bx = (x - bw / 2).coerceIn(0f, size.width - bw)
            drawRoundRect(Color.White, Offset(bx, 6.dp.toPx()), Size(bw, bh), CornerRadius(bh / 2))
            drawText(m, topLeft = Offset(bx + 6.dp.toPx(), 8.dp.toPx()))
        }
        when (dragging) {
            "start" -> bubble(sx, clockAt(r, start))
            "end" -> bubble(ex, clockAt(r, end))
            "both" -> bubble((sx + ex) / 2, clipLength(end - start) + " from " + clockAt(r, start))
            else -> if (hint != null) {
                // a word on how it works, until the first change
                val m = measurer.measure(hint, hintStyle)
                drawText(m, topLeft = Offset((size.width - m.size.width) / 2, 8.dp.toPx()))
            }
        }
        // the playhead: a line through the sound with a knob on the time strip
        if (head in view) {
            val px = xAt(head)
            drawRect(Color.White, Offset(px - 1f, 0f), Size(2f, size.height))
            drawCircle(Color.White, 6.dp.toPx(), Offset(px, waveH + rulerH / 2))
            val tri = Path().apply { moveTo(px - 6.dp.toPx(), 0f); lineTo(px + 6.dp.toPx(), 0f); lineTo(px, 7.dp.toPx()); close() }
            drawPath(tri, Color.White)
        }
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

/** An icon in the editor's floating toolbar, on the primary container. */
@Composable
private fun ToolbarIcon(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (enabled) T.onPrimaryContainer else T.onPrimaryContainer.copy(alpha = 0.38f), modifier = Modifier.size(24.dp))
    }
}

/**
 * One end of the clip with its own controls, so each button says what it moves: its time, then
 * half a second earlier, to the playhead ("Here"), and half a second later. The end touched last
 * sits on the raised fill, matching its white handle in the sound.
 */
@Composable
private fun EndCard(label: String, time: String, active: Boolean, modifier: Modifier, hereEnabled: Boolean,
                    onEarlier: () -> Unit, onHere: () -> Unit, onLater: () -> Unit) {
    val which = label.lowercase()
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(if (active) T.primaryContainer else T.surface).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) { stateDescription = if (active) "Last moved" else "" },
            verticalAlignment = Alignment.Bottom) {
            val ink = if (active) T.onPrimaryContainer else T.text
            Text(label, style = Type.small.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = ink), modifier = Modifier.weight(1f))
            Text(time, style = Type.mono.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ink))
        }
        // Material You's connected button group: round outer ends, square-ish inner joins, Here filled
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            NudgePill("−0.5", "Move the $which half a second earlier", Modifier.weight(1f), shape = RoundedCornerShape(24.dp, 6.dp, 6.dp, 24.dp), onClick = onEarlier)
            NudgePill("Here", "Move the $which to the playhead", Modifier.weight(1.2f), enabled = hereEnabled, main = true, shape = RoundedCornerShape(6.dp), onClick = onHere)
            NudgePill("+0.5", "Move the $which half a second later", Modifier.weight(1f), shape = RoundedCornerShape(6.dp, 24.dp, 24.dp, 6.dp), onClick = onLater)
        }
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
