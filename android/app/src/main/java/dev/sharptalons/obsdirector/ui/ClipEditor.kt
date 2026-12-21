package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.drawscope.clipRect
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.StudioExport
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
    private val backTo = MutableStateFlow<String?>(null)
    /** the clip whose page to show again once the editor closes (opened from that page) */
    val back: StateFlow<String?> get() = backTo
    private var returnTo: String? = null
    fun open(r: Recording, c: Clip, back: Boolean = false) { returnTo = if (back) "${r.file}|${c.id}" else null; state.value = "${r.file}|${c.id}" }
    fun close() { state.value = null; returnTo?.let { backTo.value = it }; returnTo = null }
    fun backDone() { backTo.value = null }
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
 * kept part lit, a plain handle at each end, and the playhead as a fixed line in the middle.
 *
 * - **Times:** every time counts from the start of the OBS recording that holds the clip (or from the
 *   session's start where OBS wasn't recording), as Clip Cutter and the PC's files count.
 * - **Ends:** only the two handles move them. Drag one; it settles in the nearest pause ([Trim.snap]),
 *   buzzes once and plays a moment there, so you hear the cut. Or choose Start or End in the pill
 *   below and nudge it (each nudge plays 3 s at that end, cut-outs left out), or set it to the playhead.
 * - **Playhead:** the line in the middle; the sound scrolls under it as it plays. Drag the sound to
 *   move through it, or tap a moment to bring it to the line. Played from inside the clip, it stops
 *   at the clip's end. The counter under the sound says how far into what the clip keeps it is.
 * - **Waveform:** read from the audio files themselves ([Waveform]), so its peaks and pauses are the
 *   ones you hear.
 * - **Whole recording:** the strip at the top, with its length marked; drag the window's handles to
 *   choose what's shown, or its middle to move along.
 * - **Zoom:** pinch the sound with two fingers, or use − and +; both keep the playhead in the middle.
 *
 * Nothing changes until Save. Close or Back with changes asks first.
 */
@Composable
private fun ClipEditor(r: Recording, c: Clip, onClose: () -> Unit) {
    var start by remember { mutableLongStateOf(c.startMs) }
    var end by remember { mutableLongStateOf(c.endMs) }
    var active by remember { mutableStateOf("start") } // the end the buttons move, ringed on the sound
    var head by remember { mutableLongStateOf(c.startMs) }
    var askDiscard by remember { mutableStateOf(false) }
    // the parts cut out of the middle, and where a cut-out being made starts (Cut out, then To here)
    var skips by remember { mutableStateOf(c.cleanSkips()) }
    var cutFrom by remember { mutableStateOf<Long?>(null) }
    // every change to the ends and cut-outs, to step back and forward through (Reset is one too)
    val past = remember { mutableStateListOf<Edit>() }
    val future = remember { mutableStateListOf<Edit>() }
    val playback by ClipPlayer.playback.collectAsState()
    val envelope = RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope)
    val duration = Director.liveLengthMs(r.file) ?: r.durationMs.coerceAtLeast(envelope.size * Trim.ENVELOPE_MS)
    // the view: as wide as the clip with 15 s either side (or zoomed), always with the playhead in the middle
    var span by remember { mutableLongStateOf(Trim.centred(c.startMs, c.endMs).let { it.last - it.first }) }
    // kept inside the recording, so zooming out always grows to cover it; near its ends the playhead
    // then leaves the middle
    val view = run {
        val mid = when {
            duration <= 0 -> head
            span >= duration -> duration / 2
            else -> head.coerceIn(span / 2, duration - span / 2)
        }
        (mid - span / 2)..(mid - span / 2 + span)
    }
    // every time counts from the start of the OBS recording that holds the clip
    val off = remember(r.obs, c.startMs) { obsOffset(r, c.startMs) }
    fun lab(ms: Long) = hms(ms + off)
    val trimPlaying = playback.playing && playback.key == "trim"
    val sounding = trimPlaying && !playback.paused
    var scrubbing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<String?>(null) } // an end or the playhead, while a finger moves it
    var dragFrom by remember { mutableStateOf(Edit(c.startMs, c.endMs, emptyList())) } // the clip when a handle was grabbed, for Undo
    val changed = start != c.startMs || end != c.endMs || skips != c.cleanSkips()
    /** the clip as it stands in the editor: what Play plays, cut-outs skipped */
    fun now() = c.copy(startMs = start, endMs = end, skips = skips).let { it.copy(skips = it.cleanSkips()) }
    val keptNow = now().keptMs
    val durationNow by rememberUpdatedState(duration)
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

    // the playhead follows the sound while it plays; the sound scrolls under it
    LaunchedEffect(playback.posMs, trimPlaying) {
        if (!trimPlaying || scrubbing) return@LaunchedEffect
        head = playback.posMs
    }

    fun close() { if (trimPlaying) ClipPlayer.stop(); onClose() }
    fun edit() = Edit(start, end, skips)
    /** The clip was [before] until a moment ago: remember that for Undo (nothing if it didn't change). */
    fun noteChange(before: Edit) {
        if (before == edit()) return
        past += before
        if (past.size > 100) past.removeAt(0)
        future.clear()
    }
    /** Puts the ends and cut-outs back to [to], keeping them in view, and says what changed. */
    fun restoreEnds(to: Edit, word: String) {
        start = to.start; end = to.end; skips = to.skips; cutFrom = null
        Feedback.detent()
        Director.toast("$word · ${hms(now().keptMs)}, ${lab(start)} → ${lab(end)}")
    }
    fun undo() { val to = past.removeLastOrNull() ?: return; future += edit(); restoreEnds(to, "Undone") }
    fun redo() { val to = future.removeLastOrNull() ?: return; past += edit(); restoreEnds(to, "Redone") }
    /** Cut out, then To here: the part between the two playhead places goes; playback and videos skip it. */
    fun cutHere() {
        val from = cutFrom
        if (from == null) {
            if (head <= start || head >= end) return
            cutFrom = head
            Feedback.detent()
            return
        }
        val a = minOf(from, head).coerceIn(start, end); val b = maxOf(from, head).coerceIn(start, end)
        cutFrom = null
        if (b - a < Trim.CUT_MIN_MS) { cutFrom = from; Director.toast("Move the playhead to where the part to leave out ends, then tap To here."); return }
        val before = edit()
        val next = c.copy(startMs = start, endMs = end, skips = skips + Skip(a, b)).cleanSkips()
        if (now().copy(skips = next).keptMs < Trim.MIN_MS) { Director.toast("That would leave almost nothing of the clip."); return }
        skips = next
        noteChange(before)
        Feedback.detent()
        Director.toast("Cut out ${hms(b - a)} · the clip is now ${hms(now().keptMs)}")
    }
    /** the moment [ms] before the end of what the clip keeps, cut-outs left out */
    fun beforeEnd(ms: Long) = now().let { StudioExport.keptToTime(it, it.keptMs - ms) }
    /** how far into what the clip keeps [ms] is: 0 before its start, all of it after its end */
    fun keptTo(ms: Long) = if (ms <= start) 0L else c.copy(startMs = start, endMs = minOf(end, ms), skips = skips).keptMs
    /** the first or the last 3 s of what the clip keeps, as it will sound (cut-outs left out) */
    fun hear(edge: String) {
        val n = now()
        if (edge == "start") playClip(r, n, "trim", start, minOf(end, StudioExport.keptToTime(n, Trim.EDGE_MS) + 1).coerceAtLeast(start + 100))
        else if (edge == "end") playClip(r, n, "trim", beforeEnd(Trim.EDGE_MS), end)
    }
    fun settle(edge: String) {
        if (edge == "start") start = Trim.moveStart(start, end, Trim.snap(start, envelope))
        if (edge == "end") end = Trim.moveEnd(start, end, Trim.snap(end, envelope), duration)
        Feedback.detent()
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
        playClip(r, now(), "trim", from, if (at in start until end) end else far, at)
    }
    /** Puts the playhead at [ms]. If it's playing, it plays on from there; if paused, Play starts there. */
    fun place(ms: Long) {
        head = ms.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
        if (sounding) playFromHead() else if (trimPlaying) ClipPlayer.stop()
    }
    /** Shows [to] ms with the playhead in the middle; near the ends of the recording the view stops at them. */
    fun zoomTo(to: Long) {
        span = to.coerceIn(4000, maxOf(4000, if (duration > 0) duration else 600_000))
    }
    fun zoom(factor: Double) = zoomTo(((view.last - view.first) * factor).toLong())

    // Only one thing plays at a time. Opening the editor takes over this clip if it was playing, from
    // the same moment (the playhead goes there, and it plays on if it was playing); anything else
    // that was playing stops. The live mix goes off while the editor is open and comes back on by
    // itself when Monitor shows again. The clip that's recording and the saved sound carry on underneath.
    LaunchedEffect(Unit) {
        val p = ClipPlayer.playback.value
        val mine = p.playing && p.key == clipKey(r, c)
        if (p.playing && p.key != "trim") ClipPlayer.stop()
        if (Director.listening.value) { Director.setListening(false); Director.resumeListening = true }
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
            Column(Modifier.fillMaxSize()) {
                // the top bar: Close, the clip's whole name, Save (faint until something changed, then the one blue button)
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorIcon(Icons.Outlined.Close, "Close the editor") { if (changed) askDiscard = true else close() }
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                        Text("Edit audio", style = Type.meta.copy(color = T.text2), maxLines = 1)
                        Text(clipTitle(r, c), style = Type.cardTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium, lineHeight = 22.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (changed) PrimaryButton("Save", modifier = Modifier.widthIn(min = 88.dp), height = 48.dp) {
                        ClipPlayer.stop()
                        ClipStore.updateClip(r.file, now())
                        Director.toast("Clip saved · ${hms(keptNow)}")
                        onClose()
                    } else Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp).semantics { contentDescription = "Save, nothing changed yet" },
                        contentAlignment = Alignment.Center) {
                        Text("Save", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary.copy(alpha = 0.38f)))
                    }
                }

                Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // where the playhead is, always, even outside the clip: its time in the recording and
                    // where that is from the clip; beside it, how long the clip is now
                    val inside = head in start..end
                    val where = when {
                        head < start -> "${hms(start - head)} before the clip"
                        head > end -> "${hms(head - end)} after the clip"
                        else -> "${hms(keptTo(head).coerceAtMost(keptNow))} of ${hms(keptNow)} into the clip"
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 2.dp), verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Playhead at ${lab(head)}, $where" }) {
                            Text("Playhead", style = Type.tiny.copy(color = T.text2))
                            Text(lab(head), style = Type.mono.copy(fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = if (inside) T.text else T.tertiary), maxLines = 1)
                            Text(where, style = Type.meta.copy(color = T.text2, fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(Modifier.semantics(mergeDescendants = true) {
                            contentDescription = "Clip length ${hms(keptNow)}" + (if (skips.isNotEmpty()) ", with parts cut out" else "") + if (changed) ", was ${hms(c.keptMs)}" else ""
                        }, horizontalAlignment = Alignment.End) {
                            Text("Clip", style = Type.tiny.copy(color = T.text2))
                            Text(hms(keptNow), style = Type.mono.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = T.primary), maxLines = 1)
                            Text(if (changed) "was ${hms(c.keptMs)}" else "${lab(start)} – ${lab(end)}", style = Type.meta.copy(color = T.text2, fontFeatureSettings = "tnum"), maxLines = 1)
                        }
                    }

                    // the whole recording, its length marked: a bracket over the clip with a dot on the end being moved,
                    // the playhead, and the part shown below (drag its sides to show more or less, its middle to move along)
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface).padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 4.dp)) {
                        Overview(r, envelope, duration, view, start, end, head, active, skips, Modifier.fillMaxWidth().height(84.dp)) { v ->
                            span = (v.last - v.first).coerceAtLeast(4000)
                            head = ((v.first + v.last) / 2).coerceAtLeast(0)
                            if (trimPlaying) ClipPlayer.stop()
                        }
                    }

                    // the tools in one bar: Undo, Redo and Reset; Cut out in the middle; the zoom
                    val inClip = head > start && head < end
                    Row(Modifier.fillMaxWidth().clip(CircleShape).background(T.surface).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        EditorIcon(Icons.AutoMirrored.Outlined.Undo, "Undo", glyph = 24.dp, enabled = past.isNotEmpty()) { undo() }
                        EditorIcon(Icons.AutoMirrored.Outlined.Redo, "Redo", glyph = 24.dp, enabled = future.isNotEmpty()) { redo() }
                        // put both ends back where they were
                        EditorIcon(Icons.Outlined.Restore, "Reset: put the clip back as it was", glyph = 24.dp, enabled = changed) {
                            val b = edit(); start = c.startMs; end = c.endMs; skips = c.cleanSkips(); cutFrom = null; noteChange(b)
                        }
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            // cut a part out of the middle: Cut out at the playhead, then To here where it ends
                            val on = cutFrom != null; val ok = on || inClip
                            Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(if (on) Tints.rec.bg else T.secondaryContainer.copy(alpha = if (ok) 1f else 0.4f))
                                .clickable(enabled = ok, role = Role.Button) { cutHere() }
                                .semantics(mergeDescendants = true) { contentDescription = if (on) "Cut out to here" else "Cut out a part, starting at the playhead" }
                                .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val ink = if (on) Tints.rec.ink else if (ok) T.onSecondaryContainer else T.muted
                                Icon(if (on) Icons.Outlined.Check else Icons.Outlined.ContentCut, null, tint = ink, modifier = Modifier.size(20.dp))
                                Text(if (on) "To here" else "Cut out", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = ink), maxLines = 1)
                            }
                        }
                        EditorIcon(Icons.Outlined.ZoomOut, "Zoom out. Showing ${hms(span)}", glyph = 24.dp, enabled = duration <= 0 || span < duration) { zoom(2.0) }
                        EditorIcon(Icons.Outlined.ZoomIn, "Zoom in", glyph = 24.dp, enabled = span > 4000) { zoom(0.5) }
                    }

                    // a row that is always there, so the sound never jumps: a cut-out being made, the parts cut
                    // out (each with Bring back), or a word on the scissors
                    Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.CenterStart) {
                        val from = cutFrom
                        if (from != null) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(CircleShape).background(Tints.rec.bg)
                            .padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("From ${lab(from)} · ${hms(abs(head - from))}", style = Type.meta.copy(color = Tints.rec.ink, fontFeatureSettings = "tnum"),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            NudgePill("To here", "Cut out from ${lab(from)} to the playhead", Modifier.widthIn(min = 88.dp).height(36.dp), main = true,
                                shape = RoundedCornerShape(18.dp)) { cutHere() }
                            TextButton({ cutFrom = null }) { Text("Cancel", color = Tints.rec.ink) }
                        } else if (skips.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            skips.forEach { k ->
                                NudgePill("  ${lab(k.fromMs)} · ${hms(k.toMs - k.fromMs)} cut · Bring back  ", "Bring back the part cut out at ${lab(k.fromMs)}, ${hms(k.toMs - k.fromMs)}",
                                    Modifier.widthIn(min = 48.dp), shape = RoundedCornerShape(24.dp)) {
                                    val b = edit(); skips = skips - k; noteChange(b); Feedback.detent(); Director.toast("Brought back · the clip is now ${hms(now().keptMs)}")
                                }
                            }
                        } else Text(if (inClip) "Tap the scissors to cut a part out of the middle." else "Move the playhead into the clip to cut a part out.",
                            style = Type.support.copy(color = T.text2), modifier = Modifier.padding(horizontal = 4.dp))
                    }

                    // the sound under a fixed line: drag an end, drag the sound to move through it, tap a moment to bring it to the line, pinch to zoom
                    SoundView(
                        r, envelope, chunks, loudest, view, start, end, head, active, dragging, skips, cutFrom, off, keptNow,
                        modifier = Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp, max = 260.dp),
                        onGesture = { target, phase, ms, _ ->
                            when (phase) {
                                GesturePhase.Down -> {
                                    if (target == "start" || target == "end") { active = target; dragging = target; dragFrom = edit(); if (sounding) ClipPlayer.stop() }
                                    if (target == "head") { scrubbing = true; dragging = "head" }
                                }
                                GesturePhase.Move -> when (target) {
                                    "start" -> start = Trim.moveStart(start, end, ms)
                                    "end" -> end = Trim.moveEnd(start, end, ms, durationNow)
                                    "head" -> head = ms.coerceIn(0, if (durationNow > 0) durationNow else Long.MAX_VALUE)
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
                        onZoom = { s -> zoomTo(s) },
                        viewNow = { view },
                        headNow = { head },
                        startNow = { start },
                        endNow = { end },
                        restore = { s, e -> start = s; end = e; dragging = null },
                    )

                    // Start | End: one pill to choose the end the row under it moves (it doesn't move the playhead)
                    val which = active
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(T.surface).padding(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(CircleShape).background(T.ground).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for ((w, label, at) in listOf(Triple("start", "Start", start), Triple("end", "End", end))) {
                            val on = which == w
                            Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).background(if (on) T.primary else Color.Transparent)
                                .clickable(role = Role.Tab) { if (active != w) { active = w; Feedback.detent() } }
                                .semantics(mergeDescendants = true) { selected = on; contentDescription = "$label, ${lab(at)}" },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text(label, style = Type.tiny.copy(color = if (on) T.onPrimary else T.text2))
                                Text(lab(at), style = Type.mono.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (on) T.onPrimary else T.text), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    fun nudge(ms: Long) {
                        val b = edit()
                        if (which == "start") start = Trim.moveStart(start, end, start + ms) else end = Trim.moveEnd(start, end, end + ms, duration)
                        noteChange(b)
                        hear(which)
                    }
                    val hereOk = if (which == "start") head < end - Trim.MIN_MS + 1 else head > start + Trim.MIN_MS - 1
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        NudgePill("−1 s", "Move the $which 1 second earlier", Modifier.weight(1f), shape = RoundedCornerShape(24.dp, 6.dp, 6.dp, 24.dp)) { nudge(-1000) }
                        NudgePill("−0.1", "Move the $which a tenth of a second earlier", Modifier.weight(1f), shape = RoundedCornerShape(6.dp)) { nudge(-100) }
                        NudgePill("Set here", "Move the $which to the playhead", Modifier.weight(1.7f), enabled = hereOk, main = true, shape = RoundedCornerShape(6.dp)) {
                            val b = edit()
                            if (which == "start") start = Trim.moveStart(start, end, head) else end = Trim.moveEnd(start, end, head, duration)
                            noteChange(b)
                            Feedback.detent()
                        }
                        NudgePill("+0.1", "Move the $which a tenth of a second later", Modifier.weight(1f), shape = RoundedCornerShape(6.dp)) { nudge(100) }
                        NudgePill("+1 s", "Move the $which 1 second later", Modifier.weight(1f), shape = RoundedCornerShape(6.dp, 24.dp, 24.dp, 6.dp)) { nudge(1000) }
                    }
                    }
                }

                // play controls, at the bottom where the thumb is, each with its name under it
                Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    TransportIcon(Icons.Outlined.FirstPage, "Start", "Playhead to the start of the clip") { place(start) }
                    TransportIcon(Icons.Outlined.Replay5, "Back 5 s", "Back 5 seconds") { place(maxOf(0, head - 5000)) }
                    Column(Modifier.width(96.dp).clickable(role = Role.Button) { when { sounding -> ClipPlayer.pause(); trimPlaying -> ClipPlayer.resume(); else -> playFromHead() } }
                        .semantics(mergeDescendants = true) { contentDescription = if (sounding) "Pause" else "Play from the playhead" },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(Modifier.size(width = 88.dp, height = 60.dp).clip(RoundedCornerShape(22.dp)).background(T.primary), contentAlignment = Alignment.Center) {
                            Icon(if (sounding) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(32.dp))
                        }
                        Text(if (sounding) "Pause" else "Play", style = Type.tiny.copy(color = T.text2))
                    }
                    TransportIcon(Icons.Outlined.Forward5, "On 5 s", "On 5 seconds") { place(if (duration > 0) minOf(duration, head + 5000) else head + 5000) }
                    TransportIcon(Icons.Outlined.LastPage, "3 s before\nthe end", "Playhead to 3 seconds before the end") { place(beforeEnd(3000)) }
                }
            }
        }

        if (askDiscard) AlertDialog(
            onDismissRequest = { askDiscard = false },
            containerColor = T.surface,
            title = { Text("Discard your changes?", style = Type.cardTitle.copy(fontSize = 18.sp)) },
            text = { Text("The clip stays as it was: ${hms(c.keptMs)}, from ${lab(c.startMs)}.", style = Type.bodyLarge.copy(color = T.text2)) },
            confirmButton = { TextButton({ askDiscard = false; close() }) { Text("Discard", color = Tints.rec.ink) } },
            dismissButton = { TextButton({ askDiscard = false }) { Text("Keep editing", color = T.accent) } },
        )
    }
}

internal enum class GesturePhase { Down, Move, Up, Cancel }

/** The clip at one moment of editing, for Undo and Redo. */
internal data class Edit(val start: Long, val end: Long, val skips: List<Skip>)

/**
 * The sound with its ends, the playhead as a fixed line in the middle, and a ruler along the bottom.
 * One finger: grab a handle to move that end; anywhere else (the sound or the ruler) drags the sound
 * under the line, and a tap brings that moment to the line. Two fingers: pinch to zoom, which keeps
 * the playhead in the middle; anything the first finger had moved goes back.
 *
 * [onGesture] gets the target ("start", "end" or "head"), the phase and the time: under the finger
 * for an end, where the playhead goes for the sound.
 */
@Composable
private fun SoundView(
    r: Recording, envelope: List<Float>, chunks: Map<Long, FloatArray>, loudest: Float,
    view: LongRange, start: Long, end: Long, head: Long, active: String, dragging: String?,
    skips: List<Skip>, cutFrom: Long?, off: Long, keptMs: Long,
    modifier: Modifier,
    onGesture: (target: String, phase: GesturePhase, ms: Long, delta: Long) -> Unit,
    onZoom: (span: Long) -> Unit,
    viewNow: () -> LongRange, headNow: () -> Long, startNow: () -> Long, endNow: () -> Long, restore: (Long, Long) -> Unit,
) {
    fun lab(ms: Long) = hms(ms + off)
    val density = LocalDensity.current
    // the ends' pills, and how far around one a touch still grabs it: a little to either side, and only
    // as high as the pill itself (plus a finger's edge), so the line of the kept part above and below
    // it moves the playhead, not the end
    val pillW = with(density) { 12.dp.toPx() }; val pillH = with(density) { 60.dp.toPx() }
    val grabX = with(density) { 22.dp.toPx() }; val grabY = pillH / 2 + with(density) { 8.dp.toPx() }
    val labelH = with(density) { 40.dp.toPx() }
    val measurer = rememberTextMeasurer()
    val labelStyle = Type.small.copy(fontFeatureSettings = "tnum", color = T.text2)
    val bubbleStyle = Type.mono.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = T.ground)
    val gesture by rememberUpdatedState(onGesture)
    val zoomer by rememberUpdatedState(onZoom)
    // the ruler's labelled step and where it sits, as last drawn: dragging the playhead past one gives a light tick
    val marks = remember { LongArray(2) { 1L } }

    Canvas(
        modifier.clip(RoundedCornerShape(28.dp)).background(T.surface)
            .semantics {
                contentDescription = "Clip editor. Keeps ${lab(start)} to ${lab(end)}, ${hms(keptMs)}. " +
                    "Playhead at ${lab(head)}. Use the buttons below to move the ends and the playhead."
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
                    val h0 = headNow()
                    // near an end of the recording the view stops there and the line leaves the middle: then the
                    // line follows the finger instead of the sound
                    val atEdge = abs((v0.first + v0.last) / 2 - h0) > span0 / 50
                    /** where the playhead goes when the sound is dragged from x0 to [x]: drag left to go on, right to go back */
                    fun scrubTo(x: Float) = if (atEdge) msAt(x, v0) else h0 - ((x - x0) / w * span0).toLong()
                    gesture(target, GesturePhase.Down, if (target == "head") h0 else msAt(x0), 0)
                    fun markOf(ms: Long) = Math.floorDiv(ms + marks[1], marks[0].coerceAtLeast(1))
                    var lastMark = markOf(h0)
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
                            if (target == "head") { if (moved) gesture(target, GesturePhase.Move, scrubTo(x), 0) }
                            else if (moved) gesture(target, GesturePhase.Move, msAt(x), 0)
                            if (target == "head" && moved) {
                                val m = markOf(scrubTo(x))
                                if (m != lastMark) { lastMark = m; Feedback.mark() }
                            }
                        }
                        ch.consume()
                    }
                    when (target) {
                        "start", "end" -> if (moved) gesture(target, GesturePhase.Up, 0, 0) else gesture(target, GesturePhase.Cancel, 0, 0)
                        // a tap brings that moment to the line; a drag leaves the playhead where the sound was dragged to
                        "head" -> gesture("head", GesturePhase.Up, if (moved) scrubTo(lastX) else msAt(x0, v0), 0)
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
        // the parts cut out: the ground shows through, with a hatch of thin lines, so they read as gone
        for (k in skips) {
            val a = xAt(k.fromMs).coerceAtLeast(0f); val b = xAt(k.toMs).coerceAtMost(size.width)
            if (b <= a) continue
            drawRect(T.ground.copy(alpha = 0.85f), Offset(a, top + inset), Size(b - a, bottom - top - 2 * inset))
            val h = bottom - top - 2 * inset
            clipRect(a, top + inset, b, bottom - inset) {
                var hx = a - h
                while (hx < b) { drawLine(T.outlineVariant, Offset(hx, top + inset), Offset(hx + h, top + inset + h), 1.dp.toPx()); hx += 10.dp.toPx() }
            }
        }
        // a cut-out being made: from where Cut out was tapped to the playhead
        if (cutFrom != null) {
            val a = xAt(minOf(cutFrom, head)); val b = xAt(maxOf(cutFrom, head))
            drawRect(Tints.rec.ink.copy(alpha = 0.18f), Offset(a, top + inset), Size((b - a).coerceAtLeast(2.dp.toPx()), bottom - top - 2 * inset))
            drawLine(Tints.rec.ink, Offset(xAt(cutFrom), top), Offset(xAt(cutFrom), bottom), 2.dp.toPx())
        }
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
            val midT = (t0 + t1) / 2
            val lit = midT in start..end && skips.none { midT in it.fromMs until it.toMs }
            drawLine(if (lit) T.primary else T.waveform, Offset(cx, mid - h / 2 + bw / 2), Offset(cx, mid + h / 2 - bw / 2), bw, StrokeCap.Round)
        }
        // the ruler: a mark at every small step, a longer one halfway, and the longest with its clock time
        // labels as close as they fit, each with only what changes at that scale ("15s", "4:00",
        // "35m", "1h"): zoom in and the times get finer
        val sample = measurer.measure("1:04:30", labelStyle).size.width
        val ruler = Ruler.pick(span, size.width, sample + 20.dp.toPx(), 0f, 6.dp.toPx())
        val shift = Math.floorMod(off, ruler.minor) // a round time of the OBS recording
        marks[0] = ruler.major; marks[1] = Math.floorMod(off, ruler.major)
        val y0 = size.height - labelH + 2.dp.toPx()
        val rulerInk = T.text2.copy(alpha = 0.55f)
        var t = ((view.first + shift) / ruler.minor) * ruler.minor - shift
        while (t <= view.last) {
            if (t >= view.first && t >= 0 && t + off >= 0 && (total <= 0 || t <= total)) {
                val x = xAt(t)
                val clock = t + Math.floorMod(off, ruler.major)
                val kind = ruler.kind(clock)
                val len = when (kind) { 2 -> 10.dp.toPx(); 1 -> 7.dp.toPx(); else -> 4.dp.toPx() }
                drawLine(if (kind == 2) T.text2 else rulerInk, Offset(x, y0), Offset(x, y0 + len), if (kind == 2) 1.5.dp.toPx() else 1.dp.toPx())
                if (kind == 2) {
                    val label = Ruler.label(t + off, ruler.major)
                    val m = measurer.measure(label, if (label.contains(':') || label.endsWith("h")) labelStyle.copy(color = T.text) else labelStyle)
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
        // the two ends, over the playhead so it never hides one: a plain pill on each edge of the kept
        // part with a small grip; the one the buttons below move is ringed, the other fainter
        for ((x, which) in listOf(sx to "start", ex to "end")) {
            if (x < -pillW || x > size.width + pillW) continue
            val lit = active == which || dragging == which
            val gw = pillW; val gh = pillH
            val a = if (lit) 1f else 0.5f
            drawRoundRect(T.primary.copy(alpha = a), Offset(x - gw / 2, mid - gh / 2), Size(gw, gh), CornerRadius(gw / 2))
            for (gx in listOf(-1.75f, 1.75f)) drawLine(T.onPrimary.copy(alpha = a), Offset(x + gx.dp.toPx(), mid - 8.dp.toPx()), Offset(x + gx.dp.toPx(), mid + 8.dp.toPx()), 1.5.dp.toPx(), StrokeCap.Round)
            if (lit) {
                val o = 3.5.dp.toPx()
                drawRoundRect(T.primary.copy(alpha = 0.6f), Offset(x - gw / 2 - o, mid - gh / 2 - o), Size(gw + 2 * o, gh + 2 * o), CornerRadius(gw / 2 + o),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
            }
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
        if (dragging == "head") bubble(xAt(head), lab(head))
        if (dragging == "start" || dragging == "end") bubble(if (dragging == "start") sx else ex, "${if (dragging == "start") "Start" else "End"} " + lab(if (dragging == "start") start else end))
    }
}

/**
 * The whole recording: its sound in a strip, the clip lit, the playhead, and the part shown in the
 * editor as a window with a handle on each side; under it a ruler of the recording's length, from
 * 0:00 to its end. Drag a handle to show more or less, the window's middle to move along, or tap
 * elsewhere to move the window there.
 */
@Composable
private fun Overview(r: Recording, envelope: List<Float>, duration: Long, view: LongRange, start: Long, end: Long, head: Long, active: String,
                     skips: List<Skip>, modifier: Modifier, onChange: (LongRange) -> Unit) {
    val total = maxOf(duration, end, 1L)
    val changer by rememberUpdatedState(onChange)
    val viewNow by rememberUpdatedState(view)
    val measurer = rememberTextMeasurer()
    val labelStyle = Type.tiny.copy(fontFeatureSettings = "tnum", color = T.text2)
    val loudest = remember(envelope.size / 600) { Waveform.scale(envelope) }
    val density = LocalDensity.current
    val stripH = with(density) { 36.dp.toPx() }
    val bracketH = with(density) { 22.dp.toPx() }
    val minW = with(density) { 40.dp.toPx() }
    /** Where the window is drawn: at least [minW] wide, so its handles can be held. */
    fun shown(w: Float, v: LongRange): Pair<Float, Float> {
        var a = v.first.coerceAtLeast(0) / total.toFloat() * w
        var b = v.last.coerceAtMost(total) / total.toFloat() * w
        if (b - a < minW) { val c = (a + b) / 2; a = (c - minW / 2).coerceIn(0f, w - minW); b = a + minW }
        return a to b
    }
    Canvas(modifier
        .semantics { contentDescription = "Whole recording, ${hms(total)}. Showing ${hms(view.first.coerceAtLeast(0))} to ${hms(view.last.coerceAtMost(total))}. Drag the window's handles to show more or less, or its middle to move along." }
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
        val top = bracketH
        val (vx, vx2) = shown(w, view)
        // the part shown below: a faint panel, with a short grip on each side to hold
        drawRoundRect(T.raised, Offset(0f, top), Size(w, stripH), CornerRadius(12.dp.toPx()))
        drawRoundRect(Color.White.copy(alpha = 0.07f), Offset(vx, top), Size(vx2 - vx, stripH), CornerRadius(10.dp.toPx()))
        // the sound of the whole recording: the clip lit, the part shown grey, the rest fainter
        val bars = (w / 4.dp.toPx()).toInt().coerceAtLeast(20)
        val bw = w / bars
        for (k in 0 until bars) {
            val t0 = total * k / bars; val t1 = total * (k + 1) / bars
            var p = 0f
            var i = (t0 / Trim.ENVELOPE_MS).toInt()
            while (i <= (t1 / Trim.ENVELOPE_MS).toInt()) { val e = envelope.getOrNull(i) ?: 0f; if (e * e > p) p = e * e; i++ }
            val h = maxOf((p / loudest).coerceIn(0f, 1f) * stripH * 0.72f, 2.dp.toPx())
            val mid = (t0 + t1) / 2
            val ink = if (mid in start..end && skips.none { mid in it.fromMs until it.toMs }) T.primary else if (mid in view) T.waveform else T.waveform.copy(alpha = 0.55f)
            drawRoundRect(ink, Offset(k * bw + bw * 0.25f, top + (stripH - h) / 2), Size(bw * 0.5f, h), CornerRadius(bw * 0.25f))
        }
        val gh = 14.dp.toPx(); val gw = 3.dp.toPx()
        for (x in listOf(vx + 4.dp.toPx(), vx2 - 4.dp.toPx())) drawRoundRect(T.text2.copy(alpha = 0.7f), Offset(x - gw / 2, top + (stripH - gh) / 2), Size(gw, gh), CornerRadius(gw / 2))
        // a bracket over the clip, with a dot on the end the keys move
        val bx0 = xAt(start); val bx1 = maxOf(xAt(end), bx0 + 4.dp.toPx())
        val by = top - 6.dp.toPx(); val bt = by - 8.dp.toPx(); val sw = 2.dp.toPx()
        val path = androidx.compose.ui.graphics.Path().apply { moveTo(bx0, by); lineTo(bx0, bt); lineTo(bx1, bt); lineTo(bx1, by) }
        drawPath(path, T.primary, style = androidx.compose.ui.graphics.drawscope.Stroke(sw, join = androidx.compose.ui.graphics.StrokeJoin.Round, cap = StrokeCap.Round))
        val dot = if (active == "end") bx1 else bx0
        drawCircle(T.primary.copy(alpha = 0.25f), 10.dp.toPx(), Offset(dot, bt))
        drawCircle(T.primary, 6.dp.toPx(), Offset(dot, bt))
        // the playhead
        drawLine(T.tertiary, Offset(xAt(head), top), Offset(xAt(head), top + stripH), 2.dp.toPx())
        // the ruler: the session's length from 00:00:00, the end marked with its whole length
        // (the sound's ruler below counts from the OBS recording instead)
        val endLabel = measurer.measure(hms(total), labelStyle)
        val ruler = Ruler.pick(total, w, measurer.measure("1:04:00", labelStyle).size.width + 18.dp.toPx(), w / 5f, 5.dp.toPx())
        val y0 = top + stripH + 4.dp.toPx()
        var t = 0L
        while (t <= total) {
            val x = xAt(t)
            val kind = ruler.kind(t)
            val len = when (kind) { 2 -> 7.dp.toPx(); 1 -> 5.dp.toPx(); else -> 3.dp.toPx() }
            drawLine(if (kind == 2) T.text2 else T.text2.copy(alpha = 0.5f), Offset(x.coerceAtMost(w - 1f), y0), Offset(x.coerceAtMost(w - 1f), y0 + len), 1.dp.toPx())
            if (kind == 2) {
                val m = measurer.measure(Ruler.label(t, ruler.major), labelStyle)
                val lx = (x - m.size.width / 2).coerceAtLeast(0f)
                if (lx + m.size.width < w - endLabel.size.width - 8.dp.toPx()) drawText(m, topLeft = Offset(lx, y0 + 9.dp.toPx()))
            }
            t += ruler.minor
        }
        drawLine(T.text2, Offset(w - 1f, y0), Offset(w - 1f, y0 + 7.dp.toPx()), 1.dp.toPx())
        drawText(endLabel, topLeft = Offset(w - endLabel.size.width, y0 + 9.dp.toPx()))
    }
}


/** A round key of the editor's play controls, on the secondary container, with its name under it. */
@Composable
private fun TransportIcon(icon: ImageVector, name: String, label: String, onClick: () -> Unit) {
    Column(Modifier.width(64.dp).clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(T.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = T.onSecondaryContainer, modifier = Modifier.size(24.dp))
        }
        Text(name, style = Type.tiny.copy(color = T.text2, lineHeight = 13.sp), textAlign = TextAlign.Center)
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




@Composable
private fun NudgePill(text: String, description: String, modifier: Modifier, enabled: Boolean = true, main: Boolean = false,
                      shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp), onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).clip(shape).background(if (main && enabled) T.secondaryContainer else T.raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Type.monoSmall.copy(fontWeight = if (main) FontWeight.Bold else FontWeight.Medium,
            color = if (!enabled) T.muted else if (main) T.onSecondaryContainer else T.text), maxLines = 1)
    }
}

/** A length or a moment with only what it needs: "0:42", "12:05", "1:04:32". */
internal fun hms(ms: Long): String = dev.sharptalons.obsdirector.audio.Ruler.clock(ms)

/**
 * What to add to a moment of [r] to count it from the start of the OBS recording that holds [ms], as
 * the editor does; 0 where OBS wasn't recording (it then counts from the session's start).
 */
internal fun obsOffset(r: Recording, ms: Long): Long =
    r.obsSpans().firstOrNull { ms >= it.fromMs && ms < it.toMs }?.let { it.fileStartMs - it.fromMs } ?: 0L
