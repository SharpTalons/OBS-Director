package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.Ruler
import dev.sharptalons.obsdirector.audio.Trim
import dev.sharptalons.obsdirector.audio.Waveform
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RepairManager
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.StudioExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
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
 * The clip editor ("Edit audio"), a page of its own so the sound gets the room, in the grammar of Clip Studio: the top bar
 * (Close, Save), the clip's length and ends with Reset, the whole recording in a strip, the sound, the transport, the tools of
 * the open tab, and the tabs Start, End, Cut out and View.
 *
 * - **Times:** every time counts from the start of the OBS recording that holds the clip (or from the
 *   session's start where OBS wasn't recording), as Clip Cutter and the PC's files count.
 * - **Ends:** drag a pill on the sound; it settles in the nearest pause ([Trim.snap]), buzzes once and
 *   plays a moment there, so you hear the cut. Or open Start or End and nudge it (each nudge plays 3 s
 *   at that end, cut-outs left out), or set it to the playhead. Touching a pill opens its tab.
 * - **Playhead:** the line in the middle with its time on top; the sound scrolls under it as it plays.
 *   Drag the sound to move through it, or tap a moment to bring it to the line. Played from inside the
 *   clip, it stops at the clip's end. Under its time: how far into what the clip keeps it is.
 * - **Cut out:** "Cut from here" marks the playhead, "Cut to here" takes out what lies between. Each
 *   cut-out is a hatched red block (tap it, or its key, to choose it: Listen across it, Bring back).
 * - **Waveform:** read from the audio files themselves ([Waveform]), so its peaks and pauses are the
 *   ones you hear.
 * - **Whole recording:** the strip at the top; drag the window's sides to choose what's shown, or its
 *   middle to move along.
 * - **Zoom:** pinch the sound with two fingers, or View's keys; both keep the playhead in the middle.
 *
 * Nothing changes until Save. Close or Back with changes asks first. Undo and Redo step through every
 * change, one step per finished gesture.
 */
@Composable
private fun ClipEditor(r: Recording, c: Clip, onClose: () -> Unit) {
    var start by remember { mutableLongStateOf(c.startMs) }
    var end by remember { mutableLongStateOf(c.endMs) }
    var active by remember { mutableStateOf("start") } // the end lit on the sound: the one last chosen
    var tab by remember { mutableStateOf("start") }
    var head by remember { mutableLongStateOf(c.startMs) }
    var askDiscard by remember { mutableStateOf(false) }
    // the parts cut out of the middle, and where a cut-out being made starts (Cut from here, then Cut to here)
    var skips by remember { mutableStateOf(c.cleanSkips()) }
    var cutFrom by remember { mutableStateOf<Long?>(null) }
    var chosen by remember { mutableStateOf<Skip?>(null) } // the cut-out chosen on the sound or by its key
    // every change to the ends and cut-outs, to step back and forward through (Reset is one too)
    val past = remember { mutableStateListOf<Edit>() }
    val future = remember { mutableStateListOf<Edit>() }
    // the session still being recorded grows: its loudness and length are looked at again each second, not on every frame
    var liveTick by remember { mutableIntStateOf(0) }
    val live = Director.liveLengthMs(r.file) != null
    LaunchedEffect(r.file, live) { while (live) { delay(1000); liveTick++ } }
    val envelope = remember(r.envelope, c.audioSource, c.repairedFile, c.repairedFromMs, liveTick) {
        RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope)
    }
    val duration = remember(r.durationMs, envelope.size, liveTick) { Director.liveLengthMs(r.file) ?: r.durationMs.coerceAtLeast(envelope.size * Trim.ENVELOPE_MS) }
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
    // what the player is doing, read where it is needed: the editor changes when it starts, pauses or stops, not on every tick
    val playback = ClipPlayer.playback.collectAsState()
    val trimPlaying by remember { derivedStateOf { playback.value.let { it.playing && it.key == "trim" } } }
    val sounding by remember { derivedStateOf { trimPlaying && !playback.value.paused } }
    var scrubbing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<String?>(null) } // an end or the playhead, while a finger moves it
    var dragFrom by remember { mutableStateOf(Edit(c.startMs, c.endMs, emptyList())) } // the clip when a handle was grabbed, for Undo
    var headFrom by remember { mutableLongStateOf(c.startMs) } // the playhead when a drag of the sound began, put back if it turns into a pinch
    /** the clip as it stands in the editor: what Play plays, cut-outs skipped */
    fun now() = c.copy(startMs = start, endMs = end, skips = skips).let { it.copy(skips = it.cleanSkips()) }
    val clipNow = now()
    // what is cut out of what the clip keeps now: a cut-out the ends have left behind is neither shown nor saved
    // (the editor keeps it, so moving the end back out brings it back with it)
    val cuts = clipNow.skips
    val pick = chosen?.let { k -> cuts.firstOrNull { it.fromMs < k.toMs && it.toMs > k.fromMs } }
    val changed = start != c.startMs || end != c.endMs || cuts != c.cleanSkips()
    val keptNow = clipNow.keptMs
    val durationNow by rememberUpdatedState(duration)
    // the sound's peaks read from the audio, 10 s at a time, for what's on screen (the clip first)
    val chunks = remember { mutableStateMapOf<Long, FloatArray>() }
    // when each chunk that gave nothing was last tried: its sound may not be saved yet, so it is tried again, now and then
    val tried = remember { HashMap<Long, Long>() }
    val loudest = remember(envelope.size / 600) { Waveform.scale(envelope) }
    LaunchedEffect(view.first / Waveform.CHUNK_MS, view.last / Waveform.CHUNK_MS) {
        if (view.last - view.first > 10 * 60_000L) return@LaunchedEffect // zoomed far out: the stored loudness is plenty
        while (true) {
            val savedUntil = Director.savedUntilMs(r.file)
            val first = view.first.coerceAtLeast(0) / Waveform.CHUNK_MS
            val last = (if (duration > 0) minOf(view.last, duration) else view.last).coerceAtLeast(0) / Waveform.CHUNK_MS
            val mid = (start + end) / 2
            var missing = false
            for (k in (first..last).sortedBy { abs(it * Waveform.CHUNK_MS + Waveform.CHUNK_MS / 2 - mid) }) {
                if (k in chunks) continue
                val a = k * Waveform.CHUNK_MS
                if (savedUntil != null && a + Waveform.CHUNK_MS > savedUntil) { missing = true; continue }
                if (!chunkDue(tried[k], System.currentTimeMillis())) { missing = true; continue }
                val got = withContext(Dispatchers.IO) { Waveform.chunk(Director.savedClipAudio(r, c, a, a + Waveform.CHUNK_MS), a) }
                tried[k] = System.currentTimeMillis()
                if (got != null) chunks[k] = got else missing = true
            }
            if (!missing) break
            delay(CHUNK_RETRY_MS)
        }
    }

    // the playhead follows the sound while it plays; the sound scrolls under it
    LaunchedEffect(Unit) {
        ClipPlayer.playback.collect { pb -> if (pb.playing && pb.key == "trim" && !scrubbing) head = pb.posMs }
    }

    fun close() { if (trimPlaying) ClipPlayer.stop(); onClose() }
    fun leave() { if (changed) askDiscard = true else close() }
    fun edit() = Edit(start, end, skips)
    /** The clip was [before] until a moment ago: remember that for Undo (nothing if it didn't change). */
    fun noteChange(before: Edit) {
        if (before == edit()) return
        past += before
        if (past.size > 100) past.removeAt(0)
        future.clear()
    }
    /** Puts the ends and cut-outs back to [to] and says what changed. */
    fun restoreEnds(to: Edit, word: String) {
        start = to.start; end = to.end; skips = to.skips; cutFrom = null
        Feedback.detent()
        Director.toast("$word · ${hms(now().keptMs)}, ${lab(start)} → ${lab(end)}")
    }
    fun undo() { val to = past.removeLastOrNull() ?: return; future += edit(); restoreEnds(to, "Undone") }
    fun redo() { val to = future.removeLastOrNull() ?: return; past += edit(); restoreEnds(to, "Redone") }
    fun reset() {
        val b = edit(); start = c.startMs; end = c.endMs; skips = c.cleanSkips(); cutFrom = null; noteChange(b)
        Feedback.detent()
    }
    /** Cut from here, then Cut to here: the part between the two playhead places goes; playback and videos skip it. */
    fun cutHere() {
        val from = cutFrom
        if (from == null) {
            if (head <= start || head >= end) return
            cutFrom = head
            chosen = null
            Feedback.detent()
            return
        }
        val a = minOf(from, head).coerceIn(start, end); val b = maxOf(from, head).coerceIn(start, end)
        if (b - a < Trim.CUT_MIN_MS) { Director.toast("Move the playhead to where the part to leave out ends, then tap Cut to here."); return }
        val next = c.copy(startMs = start, endMs = end, skips = skips + Skip(a, b)).cleanSkips()
        if (clipNow.copy(skips = next).keptMs < Trim.MIN_MS) { Director.toast("That would leave almost nothing of the clip."); return }
        val before = edit()
        cutFrom = null
        skips = next
        noteChange(before)
        chosen = next.firstOrNull { it.fromMs <= a && it.toMs >= b }
        Feedback.detent()
        Director.toast("Cut out ${hms(b - a)} · the clip is now ${hms(now().keptMs)}")
    }
    /** Bring back: every part the editor holds that overlaps the cut-out [k] as shown goes (two merged ones, or one an end has clipped). */
    fun bringBack(k: Skip) {
        val b = edit()
        skips = skips.filter { it.toMs <= k.fromMs || it.fromMs >= k.toMs }
        noteChange(b); chosen = null
        Feedback.detent(); Director.toast("Brought back · the clip is now ${hms(now().keptMs)}")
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
    /** 3 s either side of the cut-out [k], heard as the clip will sound: across the join */
    fun listen(k: Skip) {
        val from = maxOf(start, k.fromMs - Trim.EDGE_MS)
        head = from
        playClip(r, now(), "trim", from, minOf(end, k.toMs + Trim.EDGE_MS), from)
    }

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
        onDismissRequest = { leave() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        Box(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.fillMaxSize()) {
                EditorTop("Edit audio", clipTitle(r, c), onClose = { leave() }, action = "Save", actionEnabled = changed, onAction = {
                    ClipPlayer.stop()
                    ClipStore.updateClip(r.file, now())
                    Director.toast("Clip saved · ${hms(keptNow)}")
                    onClose()
                })

                // how long the clip is now, and from where to where; Reset once something changed
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.weight(1f).semantics(mergeDescendants = true) {
                        contentDescription = "Clip length ${hms(keptNow)}, ${lab(start)} to ${lab(end)}" +
                            (if (cuts.isNotEmpty()) ", with parts cut out" else "") + if (changed) ", was ${hms(c.keptMs)}" else ""
                    }, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(hms(keptNow), style = Type.mono.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                        Text("${lab(start)} – ${lab(end)}", style = Type.body.copy(color = T.text2, fontSize = 15.sp, fontFeatureSettings = "tnum"),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    if (changed) TextButton({ reset() }, modifier = Modifier.heightIn(min = 44.dp).semantics { contentDescription = "Reset: put the clip back as it was" }) {
                        Text("Reset", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary))
                    }
                }

                // the whole recording: drag the window's sides to show more or less, its middle to move along
                Overview(envelope, duration, view, start, end, head, cuts, Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(58.dp)) { v ->
                    span = (v.last - v.first).coerceAtLeast(4000)
                    head = ((v.first + v.last) / 2).coerceAtLeast(0)
                    if (trimPlaying) ClipPlayer.stop()
                }

                // the sound under a fixed line: drag an end's pill, drag the sound to move through it, tap a moment to bring it
                // to the line, tap a cut-out to choose it, pinch to zoom; ruler and sound take the room there is up to 320 dp, and
                // the playhead runs on through what is left under them (a place to drag too)
                Box(Modifier.fillMaxWidth().weight(1f).padding(top = 4.dp)) {
                    SoundView(
                        envelope, chunks, loudest, maxOf(r.durationMs, envelope.size * Trim.ENVELOPE_MS), view, start, end, head, active, dragging, cuts, pick, cutFrom, off, keptNow,
                        modifier = Modifier.fillMaxSize(),
                        onGesture = { target, phase, ms ->
                            when (phase) {
                                GesturePhase.Down -> {
                                    if (target == "start" || target == "end") {
                                        active = target; tab = target; dragging = target; dragFrom = edit(); if (sounding) ClipPlayer.stop()
                                    }
                                    if (target == "head") { scrubbing = true; dragging = "head"; headFrom = head }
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
                                        // a tap on a cut-out chooses it (again: lets go), and shows its tools
                                        "cut" -> {
                                            scrubbing = false
                                            val k = cuts.firstOrNull { ms >= it.fromMs && ms < it.toMs }
                                            chosen = if (k == null || k == pick) null else k
                                            if (k != null) { tab = "cut"; Feedback.detent() }
                                        }
                                    }
                                }
                                GesturePhase.Cancel -> {
                                    when (target) {
                                        "start", "end" -> { start = dragFrom.start; end = dragFrom.end }
                                        "head" -> head = headFrom
                                    }
                                    scrubbing = false; dragging = null
                                }
                            }
                        },
                        onZoom = { s -> zoomTo(s) },
                    )
                }

                // the transport: where the playhead is (also outside the clip), Back 5 s · Play · On 5 s, Undo and Redo
                val inside = head in start..end
                val where = when {
                    head < start -> "${hms(start - head)} before the clip"
                    head > end -> "${hms(head - end)} after the clip"
                    else -> "${hms(keptTo(head).coerceAtMost(keptNow))} into the clip"
                }
                Box(Modifier.fillMaxWidth().background(T.surface).padding(vertical = 6.dp)) {
                    EditorTransport(
                        left = {
                            Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "Playhead at ${lab(head)}, $where" }) {
                                Text(lab(head), style = Type.mono.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (inside) T.text else T.tertiary),
                                    maxLines = 1, softWrap = false)
                                Text(where, style = Type.small.copy(color = T.text2, fontFeatureSettings = "tnum"), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        playing = sounding, enabled = true,
                        onPlay = { when { sounding -> ClipPlayer.pause(); trimPlaying -> ClipPlayer.resume(); else -> playFromHead() } },
                        right = {
                            EditorIconButton(Icons.AutoMirrored.Outlined.Undo, "Undo", enabled = past.isNotEmpty()) { undo() }
                            EditorIconButton(Icons.AutoMirrored.Outlined.Redo, "Redo", enabled = future.isNotEmpty()) { redo() }
                        },
                        near = Pair(
                            { EditorIconButton(Icons.Outlined.Replay5, "Back 5 seconds") { place(maxOf(0, head - 5000)) } },
                            { EditorIconButton(Icons.Outlined.Forward5, "On 5 seconds") { place(if (duration > 0) minOf(duration, head + 5000) else head + 5000) } },
                        ),
                    )
                }

                // the tools of the open tab
                Box(Modifier.fillMaxWidth().background(T.surfaceHigh)) {
                    when (tab) {
                        "start", "end" -> {
                            val which = tab
                            val word = if (which == "start") "start" else "end"
                            fun nudge(ms: Long) {
                                val b = edit()
                                if (which == "start") start = Trim.moveStart(start, end, start + ms) else end = Trim.moveEnd(start, end, end + ms, duration)
                                noteChange(b)
                                hear(which)
                            }
                            val hereOk = if (which == "start") head < end - Trim.MIN_MS + 1 else head > start + Trim.MIN_MS - 1
                            ToolRow(fit = true) {
                                if (which == "start") ToolKey("To start", Icons.Outlined.SkipPrevious) { place(start) }
                                else ToolKey("Last 3 s", Icons.Outlined.SkipNext) { place(beforeEnd(3000)) } // the playhead 3 s before the end
                                ToolKey("second", "−1", "Move the $word 1 second earlier") { nudge(-1000) }
                                ToolKey("tenth", "−0.1", "Move the $word a tenth of a second earlier") { nudge(-100) }
                                ToolKey("Set here", lab(head), "Move the $word to the playhead, ${lab(head)}", main = true, enabled = hereOk) {
                                    val b = edit()
                                    if (which == "start") start = Trim.moveStart(start, end, head) else end = Trim.moveEnd(start, end, head, duration)
                                    noteChange(b)
                                    Feedback.detent()
                                }
                                ToolKey("tenth", "+0.1", "Move the $word a tenth of a second later") { nudge(100) }
                                ToolKey("second", "+1", "Move the $word 1 second later") { nudge(1000) }
                            }
                        }
                        "cut" -> {
                            val from = cutFrom
                            val keys = if (from != null) 2 else 1 + cuts.size + (if (pick != null) 2 else 0)
                            ToolRow(fit = keys <= 4) {
                                if (from != null) {
                                    ToolKey("Cut to here", Icons.Outlined.ContentCut, main = true) { cutHere() }
                                    ToolKey("Cancel", Icons.Outlined.Close) { cutFrom = null }
                                } else {
                                    ToolKey("Cut from here", Icons.Outlined.ContentCut, main = true, enabled = head > start && head < end) { cutHere() }
                                    for (k in cuts) {
                                        val on = k == pick
                                        ToolKey("${secs(k.toMs - k.fromMs)} at ${lab(k.fromMs)}", Icons.Outlined.GraphicEq, on = on) {
                                            chosen = if (on) null else k
                                            if (!on) place(k.fromMs)
                                        }
                                    }
                                    if (pick != null) {
                                        ToolKey("Listen", Icons.Outlined.PlayArrow) { listen(pick) }
                                        ToolKey("Bring back", Icons.AutoMirrored.Outlined.Undo) { bringBack(pick) }
                                    }
                                }
                            }
                        }
                        else -> ToolRow(fit = true) {
                            ToolKey("Zoom out", Icons.Outlined.ZoomOut, enabled = duration <= 0 || span < duration) { zoom(2.0) }
                            ToolKey("Zoom in", Icons.Outlined.ZoomIn, enabled = span > 4000) { zoom(0.5) }
                            ToolKey("The clip", Icons.Outlined.CropFree) {
                                zoomTo(Trim.centred(start, end).let { it.last - it.first }); place((start + end) / 2)
                            }
                            ToolKey("Whole recording", Icons.Outlined.ZoomOutMap, enabled = duration > 0) { zoomTo(duration) }
                        }
                    }
                }

                EditorTabs(listOf(
                    EditorTab("start", "Start", Icons.Outlined.SkipPrevious, lab(start)),
                    EditorTab("end", "End", Icons.Outlined.SkipNext, lab(end)),
                    EditorTab("cut", "Cut out", Icons.Outlined.ContentCut, when (cuts.size) { 0 -> ""; 1 -> "1 part"; else -> "${cuts.size} parts" }),
                    EditorTab("view", "View", Icons.Outlined.Search),
                ), on = tab) { t ->
                    tab = t
                    if (t == "start" || t == "end") active = t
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

/** How long a chunk of the sound that gave nothing (not saved yet, or unreadable) waits before it is read again. */
internal const val CHUNK_RETRY_MS = 15_000L

/** A chunk last tried at [lastTry] (null: never) may be read again at [now]. */
internal fun chunkDue(lastTry: Long?, now: Long): Boolean = lastTry == null || now - lastTry >= CHUNK_RETRY_MS

/** The clip at one moment of editing, for Undo and Redo. */
internal data class Edit(val start: Long, val end: Long, val skips: List<Skip>)

/** A short length as people say it: "0.4 s", "12 s", then "1:05". */
internal fun secs(ms: Long): String = when {
    ms < 9_950 -> "%.1f s".format(ms / 1000.0)
    ms < 59_500 -> "${(ms + 500) / 1000} s"
    else -> hms(ms + 500)
}

/** "32:30.4": a moment to the tenth, as the playhead's bubble shows it. */
internal fun hmsTenth(ms: Long): String = hms(ms) + "." + (ms.coerceAtLeast(0) / 100 % 10)

/**
 * The sound with its ends, the playhead as a fixed white line in the middle with its time on top, and a
 * ruler along the top. One finger: grab a pill to move that end; tap a cut-out to choose it; anywhere
 * else drags the sound under the line, and a tap brings that moment to the line. Two fingers: pinch to
 * zoom, which keeps the playhead in the middle; whatever the first finger had moved goes back.
 *
 * [onGesture] gets the target ("start", "end", "head" or "cut"), the phase and the time: under the
 * finger for an end or a cut-out, where the playhead goes for the sound.
 */
@Composable
private fun SoundView(
    envelope: List<Float>, chunks: Map<Long, FloatArray>, loudest: Float, total: Long,
    view: LongRange, start: Long, end: Long, head: Long, active: String, dragging: String?,
    cuts: List<Skip>, chosen: Skip?, cutFrom: Long?, off: Long, keptMs: Long,
    modifier: Modifier,
    onGesture: (target: String, phase: GesturePhase, ms: Long) -> Unit,
    onZoom: (span: Long) -> Unit,
) {
    fun lab(ms: Long) = hms(ms + off)
    val density = LocalDensity.current
    // the ruler on top, then the playhead's bubble, then the sound; under it a band where the line runs on (drag there too)
    val rulerH = with(density) { 26.dp.toPx() }; val bubbleH = with(density) { 30.dp.toPx() }; val tailH = with(density) { 20.dp.toPx() }
    val soundMax = with(density) { 264.dp.toPx() } // with the ruler and the bubble, 320 dp
    /** the bottom of the sound in a view [height] px tall */
    fun bottomOf(height: Float) = minOf(height - tailH, rulerH + bubbleH + soundMax)
    val pillW = with(density) { 22.dp.toPx() }
    // how far beside a pill a touch still grabs it; above or below the sound it is the playhead
    val grabX = with(density) { 24.dp.toPx() }; val grabY = with(density) { 8.dp.toPx() }
    val measurer = rememberTextMeasurer()
    val labelStyle = Type.small.copy(fontFeatureSettings = "tnum", color = T.text2)
    val bubbleStyle = Type.mono.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = T.ground)
    val cutStyle = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Color.White)
    // the gesture below lives as long as the view (so a pinch that zooms doesn't cut itself off): it reads everything it
    // needs through these, which always hold what was last drawn
    val gesture by rememberUpdatedState(onGesture)
    val zoomer by rememberUpdatedState(onZoom)
    val viewNow by rememberUpdatedState(view)
    val headNow by rememberUpdatedState(head)
    val startNow by rememberUpdatedState(start)
    val endNow by rememberUpdatedState(end)
    val cutsNow by rememberUpdatedState(cuts)
    // the ruler's labelled step and where it sits, as last drawn: dragging the playhead past one gives a light tick
    val marks = remember { LongArray(2) { 1L } }

    Canvas(
        modifier
            .semantics {
                contentDescription = "Clip editor. Keeps ${hmsTenth(start + off)} to ${hmsTenth(end + off)}, ${hms(keptMs)}" +
                    (if (cuts.isNotEmpty()) ", ${cuts.size} cut out" else "") + ". Playhead at ${hmsTenth(head + off)}. Showing ${hms(view.last - view.first)}. " +
                    "Use the tools below to move the ends and the playhead."
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat()
                    val v0 = viewNow
                    val span0 = (v0.last - v0.first).coerceAtLeast(1)
                    fun msAt(x: Float, v: LongRange = viewNow) =
                        v.first + (x.coerceIn(0f, w) / w * (v.last - v.first).coerceAtLeast(1)).toLong()
                    val sx = (startNow - v0.first) / span0.toFloat() * w
                    val ex = (endNow - v0.first) / span0.toFloat() * w
                    val x0 = down.position.x; val y0 = down.position.y
                    val top = rulerH + bubbleH; val bottom = bottomOf(size.height.toFloat())
                    val inSound = y0 >= top - grabY && y0 <= bottom + grabY
                    // only a pill moves its end; a cut-out is chosen by a tap; anything else, the band above and below included, is the playhead
                    var target = when {
                        !inSound -> "head"
                        abs(x0 - sx) <= grabX && abs(x0 - sx) <= abs(x0 - ex) -> "start"
                        abs(x0 - ex) <= grabX -> "end"
                        else -> "head"
                    }
                    val h0 = headNow
                    val onCut = target == "head" && inSound && msAt(x0, v0).let { t -> cutsNow.any { t >= it.fromMs && t < it.toMs } }
                    // near an end of the recording the view stops there and the line leaves the middle: then the
                    // line follows the finger instead of the sound
                    val atEdge = abs((v0.first + v0.last) / 2 - h0) > span0 / 50
                    /** where the playhead goes when the sound is dragged from x0 to [x]: drag left to go on, right to go back */
                    fun scrubTo(x: Float) = if (atEdge) msAt(x, v0) else h0 - ((x - x0) / w * span0).toLong()
                    gesture(target, GesturePhase.Down, if (target == "head") h0 else msAt(x0, v0))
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
                                // a second finger: this is a zoom, so whatever the first one did goes back
                                if (target != "zoom") gesture(target, GesturePhase.Cancel, 0)
                                target = "zoom"
                                pinch = gap to viewNow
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
                            if (moved) gesture(target, GesturePhase.Move, if (target == "head") scrubTo(x) else msAt(x, v0))
                            if (target == "head" && moved) {
                                val m = markOf(scrubTo(x))
                                if (m != lastMark) { lastMark = m; Feedback.mark() }
                            }
                        }
                        ch.consume()
                    }
                    when (target) {
                        "start", "end" -> if (moved) gesture(target, GesturePhase.Up, 0) else gesture(target, GesturePhase.Cancel, 0)
                        // a tap brings that moment to the line (or chooses the cut-out it is on); a drag leaves the playhead where the sound was dragged to
                        "head" -> when {
                            moved -> gesture("head", GesturePhase.Up, scrubTo(lastX))
                            onCut -> gesture("cut", GesturePhase.Up, msAt(x0, v0))
                            else -> gesture("head", GesturePhase.Up, msAt(x0, v0))
                        }
                    }
                }
            },
    ) {
        val span = (view.last - view.first).coerceAtLeast(1)
        fun xAt(ms: Long) = (ms - view.first) / span.toFloat() * size.width
        val sx = xAt(start); val ex = xAt(end)
        val top = rulerH + bubbleH; val bottom = bottomOf(size.height)
        val mid = (top + bottom) / 2
        val h = bottom - top
        // the kept part: a dark blue band the height of the sound
        drawRect(T.primaryContainer.copy(alpha = 0.5f), Offset(sx, top), Size((ex - sx).coerceAtLeast(0f), h))
        // hatched red: a cut-out (with its length if it fits), or the part being cut; the lengths are written over the bars, after them
        val labels = ArrayList<Pair<Float, Float>>(); val texts = ArrayList<String>()
        fun hatch(a: Float, b: Float, ring: Color, ringW: Float, text: String) {
            if (b <= a) return
            val rr = CornerRadius(10.dp.toPx())
            drawRoundRect(Tints.rec.bg.copy(alpha = 0.92f), Offset(a, top), Size(b - a, h), rr)
            clipRect(a, top, b, bottom) {
                var hx = a - h
                while (hx < b) { drawLine(Tints.rec.ink.copy(alpha = 0.28f), Offset(hx, bottom), Offset(hx + h, top), 5.dp.toPx()); hx += 16.dp.toPx() }
            }
            drawRoundRect(ring, Offset(a + ringW / 2, top + ringW / 2), Size(b - a - ringW, h - ringW), rr, style = androidx.compose.ui.graphics.drawscope.Stroke(ringW))
            labels += a to b; texts += text
        }
        for (k in cuts) {
            val on = k == chosen
            hatch(xAt(k.fromMs), xAt(k.toMs), if (on) Color.White else Tints.rec.ink, (if (on) 3 else 2).dp.toPx(), "${secs(k.toMs - k.fromMs)} cut out")
        }
        if (cutFrom != null) {
            val a = xAt(minOf(cutFrom, head)); val b = xAt(maxOf(cutFrom, head))
            hatch(a, maxOf(b, a + 2.dp.toPx()), Tints.rec.ink, 2.dp.toPx(), "${secs(abs(head - cutFrom))} to cut")
            drawLine(Tints.rec.ink, Offset(xAt(cutFrom), top - 6.dp.toPx()), Offset(xAt(cutFrom), bottom + 6.dp.toPx()), 2.dp.toPx())
        }
        // thick bars with round ends, mirrored about the middle: grey outside the clip, lit inside, faint red where cut. Each
        // bar is the loudest moment of its slice of the audio itself, to scale: pauses are low, words tall.
        val pitch = 7.dp.toPx(); val bw = 3.5.dp.toPx()
        val maxH = h * 0.92f
        val bars = (size.width / pitch).toInt().coerceAtLeast(12)
        val step0 = size.width / bars
        for (k in 0 until bars) {
            val t0 = view.first + span * k / bars
            val t1 = view.first + span * (k + 1) / bars
            if (t1 <= 0 || t0 >= total) continue // past the ends of the recording: no sound
            val a = (Waveform.peak(t0, t1, chunks, envelope) / loudest).coerceIn(0f, 1f)
            val bh = maxOf(a * maxH, bw)
            val cx = k * step0 + step0 / 2
            val midT = (t0 + t1) / 2
            val inClip = midT in start..end
            val cut = inClip && (cuts.any { midT in it.fromMs until it.toMs } || (cutFrom != null && midT in minOf(cutFrom, head) until maxOf(cutFrom, head)))
            val ink = when { cut -> Tints.rec.ink.copy(alpha = 0.45f); inClip -> T.primary; else -> T.waveform }
            drawLine(ink, Offset(cx, mid - bh / 2 + bw / 2), Offset(cx, mid + bh / 2 - bw / 2), bw, StrokeCap.Round)
        }
        for ((i, ab) in labels.withIndex()) {
            val (a, b) = ab
            val m = measurer.measure(texts[i], cutStyle)
            val pw = m.size.width + 16.dp.toPx(); val ph = m.size.height + 6.dp.toPx()
            if (pw + 8.dp.toPx() > b - a) continue
            drawRoundRect(Tints.rec.bg, Offset((a + b - pw) / 2, mid - ph / 2), Size(pw, ph), CornerRadius(ph / 2))
            drawText(m, topLeft = Offset((a + b - m.size.width) / 2, mid - m.size.height / 2))
        }
        // the ruler along the top: a mark at every small step, a longer one halfway, and the longest with its clock time,
        // labels as close as they fit, each with only what changes at that scale ("15s", "4:00", "35m", "1h")
        val sample = measurer.measure("1:04:30", labelStyle).size.width
        val ruler = Ruler.pick(span, size.width, sample + 24.dp.toPx(), 0f, 6.dp.toPx())
        val shift = Math.floorMod(off, ruler.minor) // a round time of the OBS recording
        marks[0] = ruler.major; marks[1] = Math.floorMod(off, ruler.major)
        val tickY = rulerH - 2.dp.toPx()
        val rulerInk = T.text2.copy(alpha = 0.45f)
        var t = ((view.first + shift) / ruler.minor) * ruler.minor - shift
        while (t <= view.last) {
            if (t >= view.first && t >= 0 && t + off >= 0 && (total <= 0 || t <= total)) {
                val x = xAt(t)
                val kind = ruler.kind(t + Math.floorMod(off, ruler.major))
                val len = when (kind) { 2 -> 5.dp.toPx(); 1 -> 4.dp.toPx(); else -> 2.dp.toPx() }
                drawLine(if (kind == 2) T.text2 else rulerInk, Offset(x, tickY - len), Offset(x, tickY), 1.dp.toPx())
                if (kind == 2) {
                    val label = Ruler.label(t + off, ruler.major)
                    val m = measurer.measure(label, labelStyle)
                    val lx = x - m.size.width / 2
                    if (lx >= 4.dp.toPx() && lx + m.size.width <= size.width - 4.dp.toPx()) drawText(m, topLeft = Offset(lx, 0f))
                }
            }
            t += ruler.minor
        }
        // the two ends: a chunky pill the height of the sound on each edge of the kept part, with a grip; the one last
        // chosen lit, the other fainter
        for ((x, which) in listOf(sx to "start", ex to "end")) {
            if (x < -pillW || x > size.width + pillW) continue
            val a = if (active == which || dragging == which) 1f else 0.55f
            drawRoundRect(T.primary.copy(alpha = a), Offset(x - pillW / 2, top), Size(pillW, h), CornerRadius(pillW / 2))
            for (gx in listOf(-2.5f, 2.5f)) drawLine(T.onPrimary.copy(alpha = 0.7f * a), Offset(x + gx.dp.toPx(), mid - 10.dp.toPx()), Offset(x + gx.dp.toPx(), mid + 10.dp.toPx()),
                1.5.dp.toPx(), StrokeCap.Round)
        }
        // the playhead: a thin white line from its bubble to the bottom, over everything
        val px = xAt(head)
        if (head in view) drawLine(Color.White, Offset(px, rulerH + bubbleH / 2), Offset(px, size.height), 2.dp.toPx())
        // its time in a white bubble on top; while an end is dragged, that end's time over it instead
        fun bubble(x: Float, text: String) {
            val m = measurer.measure(text, bubbleStyle)
            val bw2 = m.size.width + 20.dp.toPx(); val bh = m.size.height + 8.dp.toPx()
            val bx = (x - bw2 / 2).coerceIn(4.dp.toPx(), size.width - bw2 - 4.dp.toPx())
            val by = rulerH + (bubbleH - bh) / 2
            drawRoundRect(Color.White, Offset(bx, by), Size(bw2, bh), CornerRadius(bh / 2))
            drawText(m, topLeft = Offset(bx + 10.dp.toPx(), by + 4.dp.toPx()))
        }
        when (dragging) {
            "start" -> bubble(sx, "Start " + hmsTenth(start + off))
            "end" -> bubble(ex, "End " + hmsTenth(end + off))
            else -> if (head in view) bubble(px, hmsTenth(head + off))
        }
    }
}

/**
 * The whole recording in a slim strip: its sound, the clip on a dark blue ground and lit, the cut-outs dim, the playhead,
 * and the part shown in the editor as a white window; under it 0:00 and the recording's length. Drag the window's sides to
 * show more or less, its middle to move along, or tap elsewhere to move the window there.
 */
@Composable
private fun Overview(envelope: List<Float>, duration: Long, view: LongRange, start: Long, end: Long, head: Long,
                     cuts: List<Skip>, modifier: Modifier, onChange: (LongRange) -> Unit) {
    val total = maxOf(duration, end, 1L)
    val changer by rememberUpdatedState(onChange)
    val viewNow by rememberUpdatedState(view)
    // read at each touch: while a session records, the recording grows, and a gesture keyed by its length would stop mid-drag
    val totalNow by rememberUpdatedState(total)
    val measurer = rememberTextMeasurer()
    val labelStyle = Type.tiny.copy(fontFeatureSettings = "tnum", color = T.text2)
    val loudest = remember(envelope.size / 600) { Waveform.scale(envelope) }
    val density = LocalDensity.current
    val stripH = with(density) { 40.dp.toPx() }
    val minW = with(density) { 40.dp.toPx() }
    /** Where the window is drawn: at least [minW] wide, so its sides can be held. */
    fun shown(w: Float, v: LongRange, all: Long): Pair<Float, Float> {
        var a = v.first.coerceAtLeast(0) / all.toFloat() * w
        var b = v.last.coerceAtMost(all) / all.toFloat() * w
        if (b - a < minW) { val c = (a + b) / 2; a = (c - minW / 2).coerceIn(0f, w - minW); b = a + minW }
        return a to b
    }
    Canvas(modifier
        .semantics { contentDescription = "Whole recording, ${hms(total)}. Showing ${hms(view.first.coerceAtLeast(0))} to ${hms(view.last.coerceAtMost(total))}. Drag the window's sides to show more or less, or its middle to move along." }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val all = totalNow
                val w = size.width.toFloat()
                fun at(x: Float) = (x.coerceIn(0f, w) / w * all).toLong()
                var v = viewNow
                val (a, b) = shown(w, v, all)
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
                    val f = if (span >= all) -(span - all) / 2 else first.coerceIn(0, all - span)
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
                        "right" -> changer(v.first..t.coerceIn(v.first + 4000, maxOf(all, v.first + 4000)))
                        else -> changer(panTo(t - grabbed))
                    }
                    ch.consume()
                }
            }
        }) {
        val w = size.width
        fun xAt(ms: Long) = ms / total.toFloat() * w
        val (vx, vx2) = shown(w, view, total)
        val rr = CornerRadius(12.dp.toPx())
        drawRoundRect(T.surfaceHigh, Offset.Zero, Size(w, stripH), rr)
        // the clip on its dark blue ground
        val cx0 = xAt(start).coerceIn(0f, w); val cx1 = xAt(end).coerceIn(cx0, w)
        drawRect(T.primaryContainer.copy(alpha = 0.55f), Offset(cx0, 0f), Size(cx1 - cx0, stripH))
        // the sound of the whole recording: the clip lit, what it cuts out and the rest grey
        val bars = (w / 4.dp.toPx()).toInt().coerceAtLeast(20)
        val bw = w / bars
        for (k in 0 until bars) {
            val t0 = total * k / bars; val t1 = total * (k + 1) / bars
            var p = 0f
            var i = (t0 / Trim.ENVELOPE_MS).toInt()
            while (i <= (t1 / Trim.ENVELOPE_MS).toInt()) { val e = envelope.getOrNull(i) ?: 0f; if (e * e > p) p = e * e; i++ }
            val bh = maxOf((p / loudest).coerceIn(0f, 1f) * stripH * 0.72f, 2.dp.toPx())
            val mid = (t0 + t1) / 2
            val ink = if (mid in start..end && cuts.none { mid in it.fromMs until it.toMs }) T.primary else T.waveform
            drawRoundRect(ink, Offset(k * bw + bw * 0.25f, (stripH - bh) / 2), Size(bw * 0.5f, bh), CornerRadius(bw * 0.25f))
        }
        // the playhead
        drawLine(Color.White.copy(alpha = 0.8f), Offset(xAt(head), 0f), Offset(xAt(head), stripH), 1.5.dp.toPx())
        // the part shown in the editor: a white window
        val sw = 2.5.dp.toPx()
        drawRoundRect(Color.White, Offset(vx + sw / 2, sw / 2), Size(vx2 - vx - sw, stripH - sw), CornerRadius(10.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
        // 0:00 and the recording's length (the sound's ruler below counts from the OBS recording instead)
        val y0 = stripH + 3.dp.toPx()
        drawText(measurer.measure("0:00", labelStyle), topLeft = Offset(2.dp.toPx(), y0))
        val endLabel = measurer.measure(hms(total), labelStyle)
        drawText(endLabel, topLeft = Offset(w - endLabel.size.width - 2.dp.toPx(), y0))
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
