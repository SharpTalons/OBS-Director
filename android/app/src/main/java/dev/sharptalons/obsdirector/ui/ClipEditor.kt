package dev.sharptalons.obsdirector.ui

import kotlin.math.roundToInt
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.material3.SnackbarHostState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.KeyboardTab
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.Trim
import dev.sharptalons.obsdirector.audio.Waveform
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipCopy
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RepairManager
import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.StudioExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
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
    private var moment: Long? = null
    /**
     * Opens [c]. The playhead starts at [at] (the entry's own time), else where this clip's sound is if it is loaded in the
     * player, else at the clip's start ([PlayerTimes.editMoment]).
     */
    fun open(r: Recording, c: Clip, back: Boolean = false, at: Long? = null) {
        moment = at ?: PlayerTimes.editMoment(c, clipKey(r, c), ClipPlayer.playback.value)
        returnTo = if (back) "${r.file}|${c.id}" else null; state.value = "${r.file}|${c.id}"
    }
    /** The moment [open] kept, once. */
    fun takeMoment(): Long? = moment.also { moment = null }
    fun close() { moment = null; state.value = null; returnTo?.let { backTo.value = it }; returnTo = null }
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
 * The clip editor ("Edit audio"), a page of its own. From the top: the bar (Close, Save); the kept length with Reset, Undo and
 * Redo; the sound; the whole recording in a thin strip with zoom keys; and one panel whose height never changes.
 *
 * - **The view stays still and the playhead moves over it.** It opens on the whole clip, both ends showing. "Whole clip" and
 *   "Whole recording" go there; pinch, the strip and the zoom keys choose anything between; "Center playhead" puts the
 *   playhead in the middle. Whatever starts the sound brings the playhead into view, and it stays in sight while it plays:
 *   the view turns its page when the playhead nears the right side, and comes back to it once a finger lets go. While nothing
 *   plays, the view stays where it is put.
 * - **Times:** only on the sound, over the two ends and under the playhead, counted from the start of the OBS recording that
 *   holds the clip (or from the session's start where OBS wasn't recording), as Clip Cutter and the PC's files count.
 * - **Ends:** a thin line on each, with a small grip. A finger or pen holds it until it is picked up (a short buzz), then drags
 *   it; a mouse drags at once. At a side of the screen the view scrolls on. It settles in the nearest pause ([Trim.snap]), buzzes
 *   and plays 3 s there, and the view glides close to it to fine-tune: nudges, "Hear the start" or "Hear the end", Done. A tap
 *   on a grip does the same without moving it. Or, without touching the handles, "Start here" and "End here" move an end to the
 *   playhead.
 * - **Cut out:** "Cut out" takes a part out at the playhead at once, a red block with two handles of its own; tap one later to
 *   move its sides, hear the join or put it back. Cut-outs that meet become one.
 * - **Waveform:** read from the audio files themselves ([Waveform]), so its peaks and pauses are the ones you hear.
 *
 * - **Save as copy:** under the three keys. Saves what is on screen as a new clip ([ClipCopy]), leaves this one as it was
 *   and goes back to it, so one long clip gives several short ones.
 *
 * Nothing changes until Save. Close or Back with changes asks first; Back first leaves fine-tuning. Undo and Redo step through
 * every change, one step per finished gesture or key.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClipEditor(r: Recording, c: Clip, onClose: () -> Unit) {
    // OBS's sound isn't switched into the session under the editor's feet
    DisposableEffect(r.file) { dev.sharptalons.obsdirector.core.SessionSwap.hold(r.file); onDispose { dev.sharptalons.obsdirector.core.SessionSwap.release(r.file) } }
    var start by remember { mutableLongStateOf(c.startMs) }
    var end by remember { mutableLongStateOf(c.endMs) }
    var head by remember { mutableLongStateOf(ClipEditing.takeMoment()?.coerceIn(c.startMs, c.endMs) ?: c.startMs) }
    var askDiscard by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) } // Save acts once, however often it is tapped on the way out
    val copying = remember { CopyTaps() }
    var naming by remember { mutableStateOf<Edit?>(null) } // Save as copy has asked for the name: the part it was tapped on
    // the parts cut out of the middle
    var skips by remember { mutableStateOf(c.cleanSkips()) }
    var chosen by remember { mutableStateOf<Mode>(Mode.Clip) }
    var announced by remember { mutableStateOf("") } // said to a screen reader only: the screen already shows it
    var told by remember { mutableStateOf(false) } // "Hold the bar, then drag it." is said once
    // every change to the ends and cut-outs, to step back and forward through (Reset is one too)
    val past = remember { mutableStateListOf<Edit>() }
    val future = remember { mutableStateListOf<Edit>() }
    // the session still being recorded grows: its loudness and length are looked at again each second, not on every frame
    var liveTick by remember { mutableIntStateOf(0) }
    val live = Director.liveLengthMs(r.file) != null
    LaunchedEffect(r.file, live) { while (live) { delay(1000); liveTick++ } }
    // read off the main thread: a live session's loudness is copied, a repaired clip's read from its file, and all of it sorted
    // with no loudness kept, the outline shows the clip at once, before its sound is read
    val outlined = remember { if (r.envelope.isEmpty()) outlineEnvelope(r, c) else null }
    val opened = remember { outlined?.let { Loudness(it.first, it.second) } ?: Loudness(r.envelope, Waveform.scale(r.envelope)) }
    val loudness by produceState(opened, r.envelope, c.audioSource, c.repairedFile, c.repairedFromMs, liveTick) {
        value = withContext(Dispatchers.Default) {
            val e = RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope)
            if (e.isEmpty() && outlined != null) opened else Loudness(e, Waveform.scale(e))
        }
    }
    val envelope = loudness.envelope
    val duration = remember(r.durationMs, envelope.size, liveTick) { Director.liveLengthMs(r.file) ?: r.durationMs.coerceAtLeast(envelope.size * Trim.ENVELOPE_MS) }
    val durationNow by rememberUpdatedState(duration)
    // every time counts from the start of the OBS recording that holds the clip
    val off = remember(r.obs, c.startMs) { obsOffset(r, c.startMs) }
    fun lab(ms: Long) = hms(ms + off)

    // ---- the view: still, unless asked to move; [aim] is where it is going
    var view by remember { mutableStateOf(EditView.fit(c.startMs, c.endMs)) }
    var aim by remember { mutableStateOf(view) }
    var back by remember { mutableStateOf<LongRange?>(null) } // the view to return to when fine-tuning or a cut-out is done
    val scope = rememberCoroutineScope()
    var gliding by remember { mutableStateOf<Job?>(null) }
    val still = reduceMotion()
    /** Puts the view there at once. */
    fun jump(to: LongRange) { gliding?.cancel(); aim = to; view = to }
    /** Moves the view there in a quarter of a second (at once where the phone's animations are off). */
    fun glide(to: LongRange) {
        if (to == aim) return
        if (still) return jump(to)
        gliding?.cancel()
        aim = to
        val from = view
        gliding = scope.launch {
            animate(0f, 1f, animationSpec = tween(GLIDE_MS)) { p, _ ->
                view = (from.first + ((to.first - from.first) * p.toDouble()).toLong())..(from.last + ((to.last - from.last) * p.toDouble()).toLong())
            }
        }
    }

    // what the player is doing, read where it is needed: the editor changes when it starts, pauses or stops, not on every tick
    val playback = ClipPlayer.playback.collectAsState()
    val trimPlaying by remember { derivedStateOf { playback.value.let { it.playing && it.key == "trim" } } }
    val sounding by remember { derivedStateOf { trimPlaying && !playback.value.paused } }
    var hearing by remember { mutableStateOf<String?>(null) } // what "Hear …" is playing: "start", "end" or "join"

    var held by remember { mutableStateOf<Grab?>(null) } // what a finger is moving on the sound
    var before by remember { mutableStateOf(Edit(c.startMs, c.endMs, emptyList())) } // the clip when it was grabbed, for Undo
    var headBefore by remember { mutableLongStateOf(c.startMs) }
    var chosenBefore by remember { mutableStateOf<Mode>(Mode.Clip) }
    var touched by remember { mutableIntStateOf(0) } // how many of the sound and the strip have a finger on them

    /** the clip as it stands in the editor: what Play plays, cut-outs skipped */
    fun now() = c.copy(startMs = start, endMs = end, skips = skips).let { it.copy(skips = it.cleanSkips()) }
    val clipNow = now()
    // what is cut out of what the clip keeps now: a cut-out the ends have left behind is neither shown nor saved
    // (the editor keeps it, so moving the end back out brings it back with it)
    val cuts = clipNow.skips
    fun shownAs(part: Skip, among: List<Skip> = cuts) = among.firstOrNull { it.fromMs < part.toMs && it.toMs > part.fromMs }
    val pick = (chosen as? Mode.Cut)?.let { shownAs(it.part) }
    // a chosen cut-out that is gone (undone, or left behind by an end) leaves the clip as a whole
    val mode: Mode = if (chosen is Mode.Cut && pick == null) Mode.Clip else chosen
    val changed = start != c.startMs || end != c.endMs || cuts != c.cleanSkips()
    val keptNow = clipNow.keptMs

    // the sound's peaks read from the audio, 10 s at a time, for what's on screen (the clip first)
    val chunks = remember { mutableStateMapOf<Long, FloatArray>() }
    // when each chunk that gave nothing was last tried: its sound may not be saved yet, so it is tried again, now and then
    val tried = remember { HashMap<Long, Long>() }
    val loudest = loudness.loudest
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
                val got = dev.sharptalons.obsdirector.audio.Reader.waves.read("chunk:${r.file}|${c.id}|${c.repairedFile}|$a") { go ->
                    Waveform.chunk(Director.savedClipAudio(r, c, a, a + Waveform.CHUNK_MS), a, go)
                }
                tried[k] = System.currentTimeMillis()
                if (got != null) chunks[k] = got else missing = true
            }
            if (!missing) break
            delay(CHUNK_RETRY_MS)
        }
    }

    /** A finger landed on the sound or the strip ([down]), or the last one left it: a glide under way stops where it is. */
    fun touch(down: Boolean) {
        if (down) { gliding?.cancel(); aim = view }
        touched += if (down) 1 else -1
    }

    // the playhead follows the sound while it plays, and the view keeps it in sight (never under a finger)
    LaunchedEffect(Unit) {
        ClipPlayer.playback.collect { pb ->
            // while the next sound loads, the one still playing no longer says where the playhead is
            if (pb.playing && pb.key == "trim" && held != Grab.Head && ClipPlayer.loading.value != "trim") {
                head = pb.posMs
                EditView.follow(aim, head, durationNow, sounding = !pb.paused, held = touched > 0)?.let { glide(it) }
            }
        }
    }
    var letting by remember { mutableStateOf(false) } // a finger has just left the sound and what it did is being taken in
    /** Sound is asked for at [ms]: that is brought into view at once, before it has loaded. */
    fun reveal(ms: Long) { if (touched == 0 || letting) glide(EditView.reveal(aim, ms, durationNow)) }

    fun close() { if (trimPlaying) ClipPlayer.stop(); onClose() }
    fun leave() { if (changed) askDiscard = true else close() }
    fun edit() = Edit(start, end, skips)
    /** The clip was [was] until a moment ago: remember that for Undo (nothing if it didn't change). */
    fun noteChange(was: Edit) {
        noteStep(past, future, was, edit())
    }
    /** Puts the ends and cut-outs back to [to] and says what changed. */
    fun restoreEnds(to: Edit, word: String) {
        if (trimPlaying) ClipPlayer.stop() // what plays is the clip as it was
        announced = ""
        start = to.start; end = to.end; skips = to.skips
        Feedback.detent()
        Director.toast("$word · ${hms(now().keptMs)}, ${lab(start)} → ${lab(end)}")
    }
    fun undo() { val to = past.removeLastOrNull() ?: return; future += edit(); restoreEnds(to, "Undone") }
    fun redo() { val to = future.removeLastOrNull() ?: return; past += edit(); restoreEnds(to, "Redone") }

    /** Fine-tuning or a cut-out is over: the view goes back to what it was. */
    fun done() {
        if (chosen == Mode.Clip) return
        chosen = Mode.Clip
        hearing = null
        back?.let { glide(it) }
        back = null
    }
    /** Opens [to] on the panel, the view gliding to [look]. */
    fun open(to: Mode, look: LongRange) {
        if (mode == Mode.Clip) back = aim
        chosen = to
        hearing = null
        glide(look)
    }
    fun fineTune(which: String) = open(Mode.End(which), EditView.fine(if (which == "start") start else end, duration))
    fun openCut(k: Skip, fromSide: Boolean = true) { Feedback.detent(); open(Mode.Cut(k, fromSide), EditView.cut(k, duration)) }

    fun reset() {
        if (trimPlaying) ClipPlayer.stop()
        val b = edit(); start = c.startMs; end = c.endMs; skips = c.cleanSkips(); noteChange(b)
        Feedback.detent()
    }
    /** the moment [ms] before the end of what the clip keeps, cut-outs left out */
    fun beforeEnd(ms: Long) = now().let { StudioExport.keptToTime(it, it.keptMs - ms) }
    /** how far into what the clip keeps [ms] is: 0 before its start, all of it after its end */
    fun keptTo(ms: Long) = if (ms <= start) 0L else c.copy(startMs = start, endMs = minOf(end, ms), skips = skips).keptMs
    /** the first or the last 3 s of what the clip keeps, as it will sound (cut-outs left out) */
    fun hear(edge: String) {
        val n = now()
        hearing = edge
        val from = if (edge == "start") start else beforeEnd(Trim.EDGE_MS)
        head = from
        reveal(from)
        if (edge == "start") playClip(r, n, "trim", from, minOf(end, StudioExport.keptToTime(n, Trim.EDGE_MS) + 1).coerceAtLeast(start + 100))
        else playClip(r, n, "trim", from, end)
    }
    /** 3 s either side of the cut-out [k], heard as the clip will sound: across the join */
    fun hearJoin(k: Skip) {
        val from = maxOf(start, k.fromMs - Trim.EDGE_MS)
        head = from
        reveal(from)
        hearing = "join"
        playClip(r, now(), "trim", from, minOf(end, k.toMs + Trim.EDGE_MS), from)
    }
    /**
     * Plays from the playhead and on past the clip's end, to the end of the saved sound: before, inside and after the clip,
     * with its cut-outs still skipped. Where the session's sound is gone, as far as what the clip has and the screen shows.
     * From the very end of it, Play starts the clip again.
     */
    fun playFromHead() {
        val length = durationNow // the length now: this also runs from effects that began earlier
        val pad = Trim.window(start, end, length)
        val whole = length > 0 && !c.fromOwn && r.audioSegments().isNotEmpty()
        val far = if (whole) (Director.savedUntilMs(r.file) ?: length) else maxOf(pad.last, EditView.reveal(aim, head, length).last)
            .let { if (length > 0) it.coerceAtMost(length) else it }
        val at = if (head >= far - 50) start else head
        head = at
        reveal(at)
        hearing = null
        playClip(r, now(), "trim", minOf(at, pad.first).coerceAtLeast(0), maxOf(far, end), at)
    }
    /** "Play clip only": from its start to its end, and stops. */
    fun playClipOnly() {
        head = start
        reveal(start)
        hearing = null
        playClip(r, now(), "trim", start, end, start)
    }
    /** Play and pause: a paused sound plays on, anything else starts from the playhead. */
    fun playPause() {
        when {
            sounding -> ClipPlayer.pause()
            trimPlaying && hearing == null -> { reveal(head); ClipPlayer.resume() }
            else -> playFromHead()
        }
    }
    /** Puts the playhead at [ms] and brings it into view. If it's playing, it plays on from there; if paused, Play starts there. */
    fun place(ms: Long) {
        head = ms.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
        if (!sounding) glide(EditView.show(aim, head, duration)) // playing, [playFromHead] brings it in
        if (sounding) playFromHead() else if (trimPlaying) ClipPlayer.stop()
    }

    /** Save as copy: what is on screen becomes a new clip, and this one is shown as it was, ready for the next part. */
    fun saveCopy() {
        val n = now()
        val same = n.startMs == c.startMs && n.endMs == c.endMs && n.skips == c.cleanSkips()
        when (copying.tap(!same, android.os.SystemClock.elapsedRealtime())) {
            CopyTap.IGNORE -> return
            CopyTap.WHY -> return Director.toast(COPY_FIRST)
            CopyTap.SAVE -> {}
        }
        if (trimPlaying) ClipPlayer.stop()
        naming = edit()
    }

    /** The name was given (or, null, given up on): the copy is made of what was on screen. */
    fun named(title: String?) {
        val asked = naming ?: return
        naming = null
        if (title == null) return copying.cancel()
        val n = now()
        scope.launch {
            // once tapped it is saved, also if the editor is closed meanwhile
            withContext(NonCancellable) {
                val made = runCatching { ClipCopy.save(r, c, n.startMs, n.endMs, n.skips, title) }.getOrNull()
                copying.done(android.os.SystemClock.elapsedRealtime())
                if (made == null) return@withContext Director.toast("Couldn't save the copy.")
                // moved again while it was saved: that stays as it is
                if (edit() == asked) {
                    val saved = savedEdit(c); start = saved.start; end = saved.end; skips = saved.skips; noteChange(asked)
                    chosen = Mode.Clip; back = null; hearing = null
                    glide(EditView.fit(c.startMs, c.endMs))
                }
                Feedback.detent()
                Director.toast("Saved as ${made.shortName()} · ${hms(made.keptMs)}")
            }
        }
    }

    /** Whether the ends and cut-outs [s], [e], [k] leave a clip long enough to keep. */
    fun enough(s: Long, e: Long, k: List<Skip> = skips) = c.copy(startMs = s, endMs = e, skips = k).keptMs >= Trim.MIN_MS
    /** Moves one end to [to]; false (and nothing moved) when it can't be there. */
    fun moveEnd(which: String, to: Long): Boolean {
        val s = if (which == "start") Trim.moveStart(start, end, to) else start
        val e = if (which == "end") Trim.moveEnd(start, end, to, durationNow) else end
        if (!enough(s, e)) return false
        start = s; end = e
        return true
    }
    /** "Start here" and "End here": that end goes to the playhead. */
    fun endHere(which: String) {
        val problem = when {
            which == "start" && head > end - Trim.MIN_MS -> "The playhead is after the end. Move it before the end first."
            which == "end" && head < start + Trim.MIN_MS -> "The playhead is before the start. Move it after the start first."
            !enough(if (which == "start") head else start, if (which == "end") head else end) -> NOTHING_LEFT
            else -> null
        }
        if (problem != null) return Director.toast(problem)
        val b = edit()
        moveEnd(which, head)
        noteChange(b)
        Feedback.detent()
    }
    /** Takes a part out of the clip at the playhead. */
    fun cutOut() {
        val part = EditView.newCut(head, aim.last - aim.first, start, end)
            ?: return Director.toast("The playhead is outside the clip. Move it into the clip first.")
        if (!enough(start, end, skips + part)) return Director.toast(NOTHING_LEFT)
        val b = edit()
        skips = skips + part
        noteChange(b)
        // the panel and the length say it on screen; a message still up is out of date
        Director.clearToast()
        announced = "Cut out ${secs(part.toMs - part.fromMs)} · the clip is now ${hms(now().keptMs)}"
        shownAs(part, now().skips)?.let { openCut(it) }
    }
    /** Moves one side of the chosen cut-out to [to], from the cut-outs [from]; false when that would leave too little. */
    fun moveCut(from: List<Skip>, part: Skip, fromSide: Boolean, to: Long): Boolean {
        val (next, shown) = EditView.moveCut(from, part, fromSide, to, start, end)
        if (!enough(start, end, next)) return false
        skips = next
        chosen = Mode.Cut(shown, fromSide)
        return true
    }
    /** Put back: every part the editor holds that overlaps the cut-out [k] as shown goes (two merged ones, or one an end has clipped). */
    fun putBack(k: Skip) {
        val b = edit()
        skips = skips.filter { it.toMs <= k.fromMs || it.fromMs >= k.toMs }
        noteChange(b)
        Feedback.detent(); Director.toast("Put back · the clip is now ${hms(now().keptMs)}")
        done()
    }

    // ---- a finger on the sound
    var partBefore by remember { mutableStateOf(Skip(0, 0)) }
    fun grab(g: Grab) {
        held = g
        before = edit(); headBefore = head; chosenBefore = chosen
        partBefore = pick ?: Skip(0, 0)
    }
    /** An end or a cut-out's edge is picked up, tapped or taken by the mouse: what plays stops. */
    fun lift() { if (sounding) ClipPlayer.stop() }
    fun dragged(g: Grab, ms: Long) {
        when (g) {
            Grab.Start -> moveEnd("start", ms)
            Grab.End -> moveEnd("end", ms)
            Grab.CutFrom -> moveCut(before.skips, partBefore, true, ms)
            Grab.CutTo -> moveCut(before.skips, partBefore, false, ms)
            Grab.Head -> head = ms.coerceIn(0, if (durationNow > 0) durationNow else Long.MAX_VALUE)
        }
    }
    fun released(g: Grab, moved: Boolean, ms: Long) {
        held = null
        if (g != Grab.Head) lift()
        when (g) {
            Grab.Start, Grab.End -> {
                val which = if (g == Grab.Start) "start" else "end"
                if (moved) {
                    moveEnd(which, Trim.snap(if (g == Grab.Start) start else end, envelope))
                    Feedback.detent()
                    noteChange(before)
                }
                // already on this end: stay where the drag left the view
                if (mode != Mode.End(which)) fineTune(which)
                if (moved) hear(which)
            }
            Grab.CutFrom, Grab.CutTo -> {
                val fromSide = g == Grab.CutFrom
                val part = (chosen as? Mode.Cut)?.part ?: return
                if (!moved) { chosen = Mode.Cut(part, fromSide); return }
                val edge = if (fromSide) part.fromMs else part.toMs
                if (edge != if (fromSide) partBefore.fromMs else partBefore.toMs) moveCut(skips, part, fromSide, Trim.snap(edge, envelope))
                Feedback.detent()
                noteChange(before)
                // two that met are one now, and it stays chosen
                (chosen as? Mode.Cut)?.let { m -> shownAs(m.part, now().skips)?.let { chosen = Mode.Cut(it, fromSide); hearJoin(it) } }
            }
            Grab.Head -> {
                val cut = if (!moved) cuts.firstOrNull { ms >= it.fromMs && ms < it.toMs } else null
                if (cut != null) return openCut(cut)
                head = ms.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
                // a tap or a drag of the playhead ends fine-tuning
                done()
                if (sounding) playFromHead() else if (trimPlaying) ClipPlayer.stop()
            }
        }
    }
    /** A second finger landed: what the first one moved goes back. */
    fun letGo() {
        if (held != null) { start = before.start; end = before.end; skips = before.skips; head = headBefore; chosen = chosenBefore }
        held = null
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
        // played to its end: it stays at the start, and doesn't play
        if (mine) PlayerTimes.editMoment(c, p.key, p)?.let {
            head = it
            if (!p.paused) playFromHead()
        }
    }

    // ---- what the screen shows
    // [short]: there is no room to spare, so the line is the length alone with its keys (the words are still read out)
    val length: @Composable (short: Boolean) -> Unit = { short ->
        BoxWithConstraints(Modifier.fillMaxWidth()) {
        // on a narrow screen or with large text, "was 37:40" goes under the length rather than breaking beside it
        val under = maxWidth < 360.dp || bigText()
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).semantics(mergeDescendants = true) {
                contentDescription = "Clip length ${hms(keptNow)}" + (if (cuts.isNotEmpty()) ", with parts cut out" else "") + if (changed) ", was ${hms(c.keptMs)}" else ""
            }) {
                val number: @Composable () -> Unit = {
                    Text(hms(keptNow), style = Type.mono.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false)
                }
                val words: @Composable () -> Unit = {
                    if (!short) Text(if (changed) "was ${hms(c.keptMs)}" else "length of the clip", style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"),
                        maxLines = if (changed) 1 else 2, softWrap = !changed, overflow = TextOverflow.Ellipsis)
                }
                if (under) Column { number(); words() }
                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { number(); words() }
            }
            if (changed) TextButton({ reset() }, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Reset: put the clip back as it was" }) {
                Text("Reset", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.primary))
            }
            RoundKey(Icons.AutoMirrored.Outlined.Undo, "Undo", enabled = past.isNotEmpty()) { undo() }
            RoundKey(Icons.AutoMirrored.Outlined.Redo, "Redo", enabled = future.isNotEmpty()) { redo() }
        }
        }
    }
    val said = remember { SnackbarHostState() } // the messages shown over the sound
    val wholeClip = EditView.fit(start, end)
    val widest = EditView.whole(duration)
    var keysHeight by remember { mutableIntStateOf(0) } // of the keys over the sound: two rows where they don't fit one
    val sound: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            // two small keys, one under the other where they don't fit side by side (large text, a narrow screen)
            FlowRow(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 8.dp).onSizeChanged { keysHeight = it.height },
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.Center) {
                // a message lies over this row: the keys are away meanwhile, their place kept
                val away = said.currentSnackbarData != null
                Chip("Play clip only", away) { playClipOnly() }
                Chip("Center playhead", away) { glide(EditView.centre(aim, head)) }
                // to the other of the two views worth a jump; none when the clip is the whole recording
                if (duration > 0 && widest.last - widest.first > wholeClip.last - wholeClip.first) {
                    val atClip = abs(aim.first - wholeClip.first) < 100 && abs(aim.last - wholeClip.last) < 100
                    Chip(if (atClip) "Whole recording" else "Whole clip", away) {
                        chosen = Mode.Clip; back = null; hearing = null
                        glide(if (atClip) widest else wholeClip)
                    }
                }
            }
            SoundView(
                envelope, chunks, loudest, maxOf(duration, envelope.size * Trim.ENVELOPE_MS), view, start, end, head, cuts, pick,
                (mode as? Mode.End)?.which, off, keptNow, ::keptTo,
                onTouch = { touch(it) },
                modifier = Modifier.fillMaxWidth().weight(1f),
                onGrab = { grab(it) },
                onLift = { lift() },
                onNotHeld = { if (!told) { told = true; Director.toast("Hold the bar, then drag it.") } },
                onDrag = { g, ms -> dragged(g, ms) },
                onRelease = { g, moved, ms -> letting = true; released(g, moved, ms); letting = false },
                onLetGo = { letGo() },
                onView = { jump(EditView.clamp(it.first, it.last - it.first, durationNow, view)) },
                onScroll = { by -> jump(EditView.clamp(view.first + by, view.last - view.first, durationNow, view)) },
                onEnd = { which -> fineTune(which) },
                onNudgeEnd = { which, by -> val b = edit(); if (moveEnd(which, (if (which == "start") start else end) + by)) noteChange(b) },
                onCut = { openCut(it) },
            )
        }
    }
    /** Zoom keys keep the playhead in view, or the end being fine-tuned. */
    fun zoom(factor: Double) {
        val anchor = when (val m = mode) { is Mode.End -> if (m.which == "start") start else end; is Mode.Cut -> pick?.fromMs ?: head; Mode.Clip -> head }
        glide(EditView.zoom(aim, factor, anchor, duration))
    }
    val strip: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundKey(Icons.Outlined.ZoomOut, "Zoom out", enabled = duration <= 0 || aim.last - aim.first < widest.last - widest.first) { zoom(2.0) }
            Overview(envelope, loudest, duration, view, start, end, head, cuts, Modifier.weight(1f).height(36.dp), onTouch = { touch(it) }, obs = swappedStretches(r)) { v ->
                jump(EditView.clamp(v.first, v.last - v.first, durationNow, view))
            }
            RoundKey(Icons.Outlined.ZoomIn, "Zoom in", enabled = aim.last - aim.first > EditView.MIN_SPAN) { zoom(0.5) }
        }
    }

    Dialog(
        onDismissRequest = { leave() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        BackHandler(enabled = mode != Mode.Clip) { done() }
        // this window lies over the app's: its messages are said here, over the sound
        SayMessages(said, window = remember { Any() })
        LaunchedEffect(announced) { if (announced.isNotEmpty()) { delay(4000); announced = "" } } // not left to be read again
        BoxWithConstraints(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
            val wide = maxWidth > maxHeight && maxHeight < 500.dp
            val compact = maxHeight < 720.dp
            val short = bigText() && maxHeight < 780.dp // large text on a small screen: everything that can give room does
            val side = minOf(360.dp, maxWidth * 0.46f) // the keys' column when wide
            val panel: @Composable (Modifier) -> Unit = { m ->
                BoxWithConstraints(m.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = if (wide) 28.dp else 0.dp, bottomEnd = if (wide) 28.dp else 0.dp))
                    .background(T.surface)) {
                    val room = constraints.maxHeight
                    Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    SameHeight(3, room, when (mode) { Mode.Clip -> 0; is Mode.End -> 1; is Mode.Cut -> 2 }, Modifier.widthIn(max = 520.dp).fillMaxWidth()) { kind ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (short) 4.dp else if (compact) 8.dp else 16.dp),
                            verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                            when (kind) {
                                0 -> ClipKeys(compact, short, sounding,
                                    canStart = head <= end - Trim.MIN_MS, canCut = head >= start && head < end, canEnd = head >= start + Trim.MIN_MS,
                                    onBack = { place(maxOf(0, head - 5000)) },
                                    onPlay = { playPause() },
                                    onOn = { place(if (duration > 0) minOf(duration, head + 5000) else head + 5000) },
                                    onStart = { endHere("start") }, onCut = { cutOut() }, onEnd = { endHere("end") },
                                    canCopy = changed, onCopy = { saveCopy() })
                                1 -> {
                                    val which = (mode as? Mode.End)?.which ?: "start"
                                    val at = if (which == "start") start else end
                                    PanelHead(T.primary, (if (which == "start") "Start " else "End ") + hmsTenth(at + off)) { done() }
                                    Nudges(which, compact) { by ->
                                        val b = edit()
                                        if (moveEnd(which, (if (which == "start") start else end) + by)) noteChange(b) else Director.toast(NOTHING_LEFT)
                                        glide(EditView.show(aim, if (which == "start") start else end, duration))
                                        hear(which)
                                    }
                                    val playingIt = sounding && hearing == which
                                    WideKey(if (playingIt) "Stop" else "Hear the $which", if (playingIt) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                        T.primaryContainer, T.onPrimaryContainer, Modifier.fillMaxWidth()) { if (playingIt) ClipPlayer.stop() else hear(which) }
                                }
                                else -> {
                                    val m = mode as? Mode.Cut
                                    val part = pick ?: Skip(0, 0)
                                    val fromSide = m?.fromSide ?: true
                                    PanelHead(Tints.rec.ink, "Cut out ${secs(part.toMs - part.fromMs)}") { done() }
                                    Sides(fromSide, compact) { side -> pick?.let { chosen = Mode.Cut(it, side) } }
                                    Nudges(if (fromSide) "start of the cut-out" else "end of the cut-out", compact) { by ->
                                        val k = pick ?: return@Nudges
                                        val b = edit()
                                        if (moveCut(skips, k, fromSide, (if (fromSide) k.fromMs else k.toMs) + by)) noteChange(b) else return@Nudges Director.toast(NOTHING_LEFT)
                                        (chosen as? Mode.Cut)?.let { n -> shownAs(n.part, now().skips)?.let { chosen = Mode.Cut(it, fromSide); glide(EditView.show(aim, if (fromSide) it.fromMs else it.toMs, duration)); hearJoin(it) } }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        val playingIt = sounding && hearing == "join"
                                        WideKey(if (playingIt) "Stop" else "Hear the join", if (playingIt) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                                            Tints.rec.bg, Tints.rec.ink, Modifier.weight(1f)) { if (playingIt) ClipPlayer.stop() else pick?.let { hearJoin(it) } }
                                        WideKey("Put back", Icons.AutoMirrored.Outlined.Undo, T.raised, T.text, Modifier.weight(1f)) { pick?.let { putBack(it) } }
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
            // what is said lies on the row over the sound, where only "Center playhead" and "Whole clip" are: the sound, the strip and every other key stay free
            val spoken: @Composable () -> Unit = {
                Box {
                    sound()
                    // outside the clip it says so, over the sound: nothing moves
                    val outside = if (!sounding) null else if (head < start) "Playing before the clip" else if (head >= end) "Playing after the clip" else null
                    if (outside != null) Text(outside, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = Tints.amber.ink),
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = with(LocalDensity.current) { keysHeight.toDp() } + soundRow())
                            .clip(RoundedCornerShape(16.dp)).background(Tints.amber.bg).padding(horizontal = 14.dp, vertical = 6.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite })
                    // over the sound, so it takes no room from it
                    if (announced.isNotEmpty()) Box(Modifier.size(1.dp).semantics { liveRegion = LiveRegionMode.Polite; contentDescription = announced })
                    MessageHost(said, Modifier.align(Alignment.TopCenter))
                }
            }
            val top: @Composable () -> Unit = {
                EditorTop("Edit audio", clipTitle(r, c), onClose = { leave() }, action = "Save", actionEnabled = changed, onAction = {
                    if (saved) return@EditorTop
                    saved = true
                    ClipPlayer.stop()
                    ClipStore.updateClip(r.file, now())
                    Director.toast("Clip saved · ${hms(keptNow)}")
                    onClose()
                })
            }
            if (wide) Column(Modifier.fillMaxSize()) {
                // wide and low: the sound on the left, the keys beside it
                top()
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        Box(Modifier.fillMaxWidth().weight(1f)) { spoken() }
                        strip()
                    }
                    Column(Modifier.width(side).fillMaxHeight().padding(end = 8.dp, bottom = 8.dp)) {
                        length(short)
                        panel(Modifier.fillMaxWidth())
                    }
                }
            } else SoundGivesWay(
                above = { Column { top(); length(short) } }, sound = spoken, below = strip,
                panel = { panel(Modifier.fillMaxWidth()) }, least = with(LocalDensity.current) { maxOf(48.dp, keysHeight.toDp()) } + soundRow() * 2 + SOUND_MIN, // the keys over the sound, its two rows, the sound
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (askDiscard) AlertDialog(
            onDismissRequest = { askDiscard = false },
            containerColor = T.surface,
            title = { Text("Discard your changes?", style = Type.cardTitle.copy(fontSize = 18.sp)) },
            text = { Text("The clip stays as it was: ${hms(c.keptMs)}, from ${lab(c.startMs)}.", style = Type.bodyLarge.copy(color = T.text2)) },
            confirmButton = { TextButton({ askDiscard = false; close() }) { Text("Discard", color = Tints.rec.ink) } },
            dismissButton = { TextButton({ askDiscard = false }) { Text("Keep editing", color = T.accent) } },
        )
        if (naming != null) NameCopySheet(remember { ClipCopy.suggestName(ClipStore.recordings.value, c) }, { named(it) }, { named(null) })
    }
}

/** The row the ends' labels take over the sound, and the playhead's time under it: 36 dp, more with large text. */
@Composable
private fun soundRow(): Dp {
    val measurer = rememberTextMeasurer()
    val body = Type.body
    val text = remember(measurer, body) { measurer.measure("0", body).size.height }
    return with(LocalDensity.current) { maxOf(36.dp, text.toDp() + 16.dp) }
}

/** how long the view takes to glide */
private const val GLIDE_MS = 250
/** the least height the sound itself is given, and what the key, the labels and the playhead's time take beside it */
private val SOUND_MIN = 120.dp

/**
 * Top to bottom: [above], the [sound] with whatever height is left, [below], the [panel]. The sound gives way first, down to
 * [least]; then the panel gets less than it asks for (and scrolls).
 */
@Composable
private fun SoundGivesWay(above: @Composable () -> Unit, sound: @Composable () -> Unit, below: @Composable () -> Unit, panel: @Composable () -> Unit,
                          least: Dp, modifier: Modifier) {
    Layout(listOf(above, sound, below, panel), modifier) { (aboves, sounds, belows, panels), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val a = aboves.first().measure(loose); val b = belows.first().measure(loose)
        val left = (constraints.maxHeight - a.height - b.height).coerceAtLeast(0)
        val p = panels.first().measure(loose.copy(maxHeight = (left - least.roundToPx()).coerceAtLeast(left / 3)))
        val s = sounds.first().measure(Constraints.fixed(constraints.maxWidth, (left - p.height).coerceAtLeast(0)))
        layout(constraints.maxWidth, constraints.maxHeight) {
            a.place(0, 0); s.place(0, a.height); b.place(0, a.height + s.height); p.place(0, a.height + s.height + b.height)
        }
    }
}

/**
 * Shows [content] number [shown] of [count], always as tall as the tallest of them, so nothing around it moves; but no taller than
 * the [room] there is (in px), so a shorter one isn't stretched past the fold.
 */
@Composable
private fun SameHeight(count: Int, room: Int, shown: Int, modifier: Modifier, content: @Composable (Int) -> Unit) {
    SubcomposeLayout(modifier) { constraints ->
        val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        // the ones measured for their height are never placed: nothing of them is seen, touched or read out
        val height = minOf(room, (0 until count).maxOf { i -> subcompose("size$i") { Box(Modifier.clearAndSetSemantics { }) { content(i) } }.sumOf { it.measure(loose).height } })
        val on = subcompose("on$shown") { content(shown) }.map { it.measure(loose.copy(minHeight = height)) }
        layout(constraints.maxWidth, height) { on.forEach { it.place(0, 0) } }
    }
}

/** A 48 dp round icon key named [name]. */
@Composable
private fun RoundKey(icon: ImageVector, name: String, enabled: Boolean = true, size: Dp = 48.dp, glyph: Dp = 24.dp, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = name },
        contentAlignment = Alignment.Center) { Icon(icon, null, tint = if (enabled) T.text else T.muted.copy(alpha = 0.45f), modifier = Modifier.size(glyph)) }
}

/** The small outlined key over the sound. */
@Composable
private fun Chip(label: String, away: Boolean, onClick: () -> Unit) {
    // [away]: not seen, not touched and not read out, but still taking its room
    val there = if (away) Modifier.alpha(0f).clearAndSetSemantics { } else Modifier.clickable(role = Role.Button, onClick = onClick)
    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).then(there), contentAlignment = Alignment.Center) {
        Text(label, style = Type.body.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.padding(vertical = 4.dp).border(1.dp, T.outline, CircleShape).padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

/** The panel while nothing is chosen: back 5 s, Play, on 5 s, then the three keys in the order of the sound. */
@Composable
private fun ClipKeys(compact: Boolean, short: Boolean, playing: Boolean, canStart: Boolean, canCut: Boolean, canEnd: Boolean,
                     onBack: () -> Unit, onPlay: () -> Unit, onOn: () -> Unit, onStart: () -> Unit, onCut: () -> Unit, onEnd: () -> Unit,
                     canCopy: Boolean, onCopy: () -> Unit) {
    val step = if (short) 48.dp else 56.dp
    Row(Modifier.padding(top = if (compact) 0.dp else 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        RoundKey(Icons.Outlined.Replay5, "Back 5 seconds", size = step, glyph = 34.dp) { onBack() }
        Box(Modifier.size(if (short) 48.dp else if (compact) 64.dp else 76.dp).clip(CircleShape).background(T.primary).clickable(role = Role.Button, onClick = onPlay)
            .semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
            Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(36.dp))
        }
        RoundKey(Icons.Outlined.Forward5, "On 5 seconds", size = step, glyph = 34.dp) { onOn() }
    }
    val tall = if (short) 56.dp else if (compact) 72.dp else 96.dp
    Row(Modifier.fillMaxWidth().padding(top = if (short) 4.dp else 10.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigKey("Start here", Icons.Outlined.KeyboardTab, true, T.primaryContainer, T.onPrimaryContainer, canStart, tall, onStart)
        BigKey("Cut out", Icons.Outlined.ContentCut, false, Tints.rec.bg, Tints.rec.ink, canCut, tall, onCut)
        BigKey("End here", Icons.Outlined.KeyboardTab, false, T.primaryContainer, T.onPrimaryContainer, canEnd, tall, onEnd)
    }
    // tonal: Save stays the page's bright key. Off like the others until something is changed, and a tap says why
    WideKey("Save as copy", Icons.Outlined.ContentCopy, T.secondaryContainer, T.onSecondaryContainer,
        Modifier.fillMaxWidth().padding(top = if (short) 4.dp else 10.dp).alpha(if (canCopy) 1f else 0.45f)
            .semantics { if (!canCopy) stateDescription = "Not possible here" }, least = 48.dp, onClick = onCopy)
}

/**
 * One of the three big keys. It looks off when it can't be done, and still takes the tap to say why. [mirrored]: the icon turned
 * round (the bar with an arrow into it, from the other side).
 */
@Composable
private fun RowScope.BigKey(label: String, icon: ImageVector, mirrored: Boolean, ground: Color, ink: Color, can: Boolean, tall: Dp, onClick: () -> Unit) {
    Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = tall).alpha(if (can) 1f else 0.45f).clip(RoundedCornerShape(22.dp)).background(ground)
        .clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { if (!can) stateDescription = "Not possible here" }.padding(horizontal = 4.dp, vertical = if (tall < 72.dp) 4.dp else 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = ink, modifier = Modifier.size(26.dp).scale(if (mirrored) -1f else 1f, 1f))
        Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = ink), textAlign = TextAlign.Center)
    }
}

/** The head of a chosen thing's panel: its dot, what it is, Done. */
@Composable
private fun PanelHead(dot: Color, words: String, onDone: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
        Text(words, style = Type.title.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp).semantics { liveRegion = LiveRegionMode.Polite })
        // tonal: Save and Play are the page's bright keys
        Box(Modifier.heightIn(min = 48.dp).clip(CircleShape).background(T.secondaryContainer).clickable(role = Role.Button, onClick = onDone).padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center) { Text("Done", style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = T.onSecondaryContainer)) }
    }
}

/** −1, −0.1, +0.1 and +1 second for [what] ("start", "end of the cut-out"). */
@Composable
private fun Nudges(what: String, compact: Boolean, onNudge: (Long) -> Unit) {
    val keys = listOf(Nudge(-1000, "−1", "second", "1 second earlier"), Nudge(-100, "−0.1", "tenth", "a tenth of a second earlier"),
        Nudge(100, "+0.1", "tenth", "a tenth of a second later"), Nudge(1000, "+1", "second", "1 second later"))
    Column(Modifier.fillMaxWidth().padding(vertical = if (compact) 4.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // with large text two by two, so no word runs into the next key's
        for (row in keys.chunked(if (bigText()) 2 else 4)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((by, figure, unit, name) in row) Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp).clip(RoundedCornerShape(18.dp)).background(T.raised)
                .clickable(role = Role.Button) { onNudge(by) }.semantics(mergeDescendants = true) { contentDescription = "Move the $what $name" }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(figure, style = Type.bodyLarge.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"), maxLines = 1,
                    softWrap = false, modifier = Modifier.clearAndSetSemantics { })
                Text(unit, style = Type.small.copy(color = T.text2), maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
            }
        }
    }
}

private data class Nudge(val by: Long, val figure: String, val unit: String, val name: String)

/** "Move its start | Move its end": which side of the cut-out the nudges move. */
@Composable
private fun Sides(fromSide: Boolean, compact: Boolean, onSide: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = if (compact) 4.dp else 8.dp).height(IntrinsicSize.Min).clip(RoundedCornerShape(24.dp)).border(1.dp, T.outline, RoundedCornerShape(24.dp)).selectableGroup()) {
        for ((side, label) in listOf(true to "Move its start", false to "Move its end")) {
            val on = side == fromSide
            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).background(if (on) Tints.rec.bg else Color.Transparent)
                .selectable(selected = on, role = Role.RadioButton) { onSide(side) }.padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (on) Tints.rec.ink else T.text), textAlign = TextAlign.Center)
            }
        }
    }
}

/** A wide key with an icon before its words. */
@Composable
private fun WideKey(label: String, icon: ImageVector, ground: Color, ink: Color, modifier: Modifier, least: Dp = 56.dp, onClick: () -> Unit) {
    Row(modifier.heightIn(min = least).clip(RoundedCornerShape(28.dp)).background(ground).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        Icon(icon, null, tint = ink)
        Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = ink), textAlign = TextAlign.Center)
    }
}

/** The clip's kept outline as loudness every 100 ms of the entry, silent outside the clip, and what counts as loud in it. */
private fun outlineEnvelope(r: Recording, c: Clip): Pair<List<Float>, Float>? {
    val kept = dev.sharptalons.obsdirector.core.Outlines[dev.sharptalons.obsdirector.core.Outlines.clipKey(c.id)] ?: return null
    val peaks = kept.peaks
    if (peaks.none { it > 0f } || kept.toMs <= kept.fromMs) return null
    val values = object : AbstractList<Float>() {
        override val size = (maxOf(r.durationMs, kept.toMs) / Trim.ENVELOPE_MS).toInt()
        override fun get(index: Int): Float {
            val t = index * Trim.ENVELOPE_MS
            return if (t < kept.fromMs || t >= kept.toMs) 0f
                else kotlin.math.sqrt(maxOf(0f, peaks[((t - kept.fromMs) * peaks.size / (kept.toMs - kept.fromMs)).toInt()]))
        }
    }
    return values to Waveform.scale(peaks.map { kotlin.math.sqrt(it) })
}

/** The sound's loudness every 100 ms, and what counts as loud in it. */
private class Loudness(val envelope: List<Float>, val loudest: Float)

/** How long a chunk of the sound that gave nothing (not saved yet, or unreadable) waits before it is read again. */
internal const val CHUNK_RETRY_MS = 15_000L

/** A chunk last tried at [lastTry] (null: never) may be read again at [now]. */
internal fun chunkDue(lastTry: Long?, now: Long): Boolean = lastTry == null || now - lastTry >= CHUNK_RETRY_MS

private const val COPY_FIRST = "Move the start or the end first, then save that part as a copy."

internal enum class CopyTap { SAVE, WHY, IGNORE }

/** What a tap on "Save as copy" does: the second of two quick taps makes no second copy and leaves the message up. */
internal class CopyTaps {
    private var busy = false
    private var doneAt: Long? = null
    fun tap(changed: Boolean, now: Long): CopyTap = when {
        busy || doneAt?.let { now - it < QUICK_MS } == true -> CopyTap.IGNORE
        !changed -> CopyTap.WHY
        else -> { busy = true; CopyTap.SAVE }
    }
    /** No name was given: nothing is being saved. */
    fun cancel() { busy = false }
    fun done(now: Long) { busy = false; doneAt = now }
    private companion object { const val QUICK_MS = 700L }
}

/** The ends and cut-outs [c] is saved with. */
internal fun savedEdit(c: Clip) = Edit(c.startMs, c.endMs, c.cleanSkips())

/** The clip was [was] until a moment ago and is [now]: one step for Undo (none if nothing changed). */
internal fun noteStep(past: MutableList<Edit>, future: MutableList<Edit>, was: Edit, now: Edit) {
    if (was == now) return
    past += was
    if (past.size > 100) past.removeAt(0)
    future.clear()
}

/** The clip at one moment of editing, for Undo and Redo. */
internal data class Edit(val start: Long, val end: Long, val skips: List<Skip>)

/** A short length as people say it: "0.4 s", "12 s", then "1:05". */
internal fun secs(ms: Long): String = when {
    ms < 9_950 -> "%.1f s".format(ms / 1000.0)
    ms < 59_500 -> "${(ms + 500) / 1000} s"
    else -> hms(ms + 500)
}

/** "32:30.4": a moment to the tenth, as a chosen end shows it. */
internal fun hmsTenth(ms: Long): String = hms(ms) + "." + (ms.coerceAtLeast(0) / 100 % 10)

/** What the panel and the sound are about: the clip as a whole, one of its ends being fine-tuned, or one cut-out. */
private sealed interface Mode {
    data object Clip : Mode
    data class End(val which: String) : Mode
    /** [part]: the cut-out as it showed when chosen or last moved; [fromSide]: which of its sides the nudges move */
    data class Cut(val part: Skip, val fromSide: Boolean) : Mode
}

private const val NOTHING_LEFT = "That would leave almost nothing of the clip."

/**
 * The sound with the clip's two ends as thin lines with a grip on each, their times over them, and the playhead as a white line
 * with its time under the sound. One finger: hold a grip or its time until it is picked up, then drag it (at a side of the screen
 * the view scrolls on), or tap it; tap a cut-out to choose it, its edges held the same way; anywhere else a tap puts the playhead
 * there and a drag takes it along, as does a finger that moves before an end is picked up. A mouse drags an end at once. Two
 * fingers zoom around the fingers and move the view; whatever the first one had moved goes back.
 *
 * [fine] is the end being fine-tuned (lit), [pick] the chosen cut-out. Screen readers get the handles and cut-outs as things of
 * their own: an end can be stepped a second at a time or opened.
 */
@Composable
private fun SoundView(
    envelope: List<Float>, chunks: Map<Long, FloatArray>, loudest: Float, total: Long,
    view: LongRange, start: Long, end: Long, head: Long, cuts: List<Skip>, pick: Skip?, fine: String?, off: Long, keptMs: Long,
    keptTo: (Long) -> Long, onTouch: (Boolean) -> Unit,
    modifier: Modifier,
    onGrab: (Grab) -> Unit,
    onLift: () -> Unit,
    onNotHeld: () -> Unit,
    onDrag: (Grab, Long) -> Unit,
    onRelease: (Grab, moved: Boolean, ms: Long) -> Unit,
    onLetGo: () -> Unit,
    onView: (LongRange) -> Unit,
    onScroll: (Long) -> Unit,
    onEnd: (String) -> Unit,
    onNudgeEnd: (String, Long) -> Unit,
    onCut: (Skip) -> Unit,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val labelStyle = Type.body.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    // the labels' row over the sound and the playhead's time under it
    val labelH = with(density) { soundRow().toPx() }; val bubbleH = labelH
    // how far beside its line a grip still counts as in sight, and as more than a cut-out beside it
    val reach = with(density) { 11.dp.toPx() }
    // how far beside a line a touch still takes it: a 48 dp target
    val grabX = with(density) { 24.dp.toPx() }; val edgeZone = with(density) { 32.dp.toPx() }
    var width by remember { mutableIntStateOf(0) }
    var height by remember { mutableIntStateOf(0) }
    val span = (view.last - view.first).coerceAtLeast(1)
    fun xAt(ms: Long) = (ms - view.first) / span.toFloat() * width
    fun inSight(ms: Long) = width > 0 && xAt(ms) >= -reach && xAt(ms) <= width + reach

    // the ends' labels, placed once for drawing and touching both
    val words = listOf("Start " to start, "End " to end).map { (word, at) ->
        val text = word + (if (fine == word.trim().lowercase()) hmsTenth(at + off) else hms(at + off))
        remember(text, labelStyle) { measurer.measure(text, labelStyle) }
    }
    val pad = with(density) { 12.dp.toPx() }
    val margin = with(density) { 8.dp.toPx() } // kept clear at the screen's sides
    val places = EditView.labelPlaces(
        if (inSight(start)) xAt(start) - margin else null, words[0].size.width + 2 * pad,
        if (inSight(end)) xAt(end) - margin else null, words[1].size.width + 2 * pad, width - 2 * margin, with(density) { 6.dp.toPx() })
        .let { (a, b) -> a?.plus(margin) to b?.plus(margin) }

    // the gesture below lives as long as the view (so a pinch that zooms doesn't cut itself off): it reads everything it
    // needs through these, which always hold what was last drawn
    val viewNow by rememberUpdatedState(view)
    val startNow by rememberUpdatedState(start)
    val endNow by rememberUpdatedState(end)
    val pickNow by rememberUpdatedState(pick)
    val cutsNow by rememberUpdatedState(cuts)
    val labelsNow by rememberUpdatedState(listOfNotNull(
        places.first?.let { Grab.Start to it..(it + words[0].size.width + 2 * pad) },
        places.second?.let { Grab.End to it..(it + words[1].size.width + 2 * pad) }))
    val grab by rememberUpdatedState(onGrab)
    val lift by rememberUpdatedState(onLift)
    val notHeld by rememberUpdatedState(onNotHeld)
    val drag by rememberUpdatedState(onDrag)
    val release by rememberUpdatedState(onRelease)
    val letGo by rememberUpdatedState(onLetGo)
    val zoomed by rememberUpdatedState(onView)
    val scroll by rememberUpdatedState(onScroll)
    val touch by rememberUpdatedState(onTouch)
    // the loudest moment in each bar's slice, worked out when the view, the size or the sound changes, not as the playhead moves
    val measure = barMeasure(density.density)
    val count = measure.count(width.toFloat()).coerceAtLeast(12)
    val peaks = remember(view, count, envelope, chunks.size, total) {
        FloatArray(count) { k ->
            val t0 = view.first + span * k / count
            val t1 = view.first + span * (k + 1) / count
            if (t1 <= 0 || t0 >= total) -1f else (Waveform.peak(t0, t1, chunks, envelope) / loudest).coerceIn(0f, 1f) // -1: past the recording
        }
    }

    // a finger near a side scrolls the view on, and what it holds goes with it
    var finger by remember { mutableStateOf<Float?>(null) } // where it is, while it drags something
    var holding by remember { mutableStateOf(Grab.Head) }
    var offset by remember { mutableLongStateOf(0) } // from the finger's moment to what it holds
    var lifted by remember { mutableStateOf<Grab?>(null) } // what a finger has held long enough to move
    var overEnd by remember { mutableStateOf(false) } // a mouse is over something it can drag
    fun momentAt(x: Float) = viewNow.first + (x.coerceIn(0f, width.toFloat()) / width.coerceAtLeast(1) * (viewNow.last - viewNow.first)).toLong()
    val atSide = finger?.let { it < edgeZone || it > width - edgeZone } == true
    LaunchedEffect(atSide) {
        if (!atSide) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            val t = withFrameMillis { it }
            val x = finger ?: break
            val by = EditView.edgeShift(x, width.toFloat(), edgeZone, viewNow.last - viewNow.first, t - last)
            last = t
            if (by != 0L) { scroll(by); drag(holding, momentAt(x) + offset) }
        }
    }

    Box(modifier.onSizeChanged { width = it.width; height = it.height }
        .semantics {
            contentDescription = "Clip editor. Keeps ${hmsTenth(start + off)} to ${hmsTenth(end + off)}, ${hms(keptMs)}" +
                (if (cuts.isNotEmpty()) ", ${cuts.size} cut out" else "") + ". Playhead at ${hmsTenth(head + off)}, " +
                (if (head < start) "before the clip" else if (head > end) "after the clip" else "${hms(keptTo(head))} into the clip") + ". " +
                "Showing ${hmsTenth(view.last - view.first)} from ${if (view.first + off < 0) "-" else ""}${hmsTenth(abs(view.first + off))}."
        }) {
        /** What is at [at]: an end or a chosen cut-out's edge (on its line, or on an end's time), else the playhead. */
        fun under(at: Offset, inset: Float): Grab {
            if (at.y < labelH) return labelsNow.firstOrNull { at.x in it.second }?.first ?: Grab.Head
            if (at.y < labelH - inset || at.y > height - bubbleH + inset) return Grab.Head
            fun x(ms: Long) = (ms - viewNow.first) / (viewNow.last - viewNow.first).coerceAtLeast(1).toFloat() * width
            return EditView.under(at.x, x(startNow), x(endNow), pickNow?.let { x(it.fromMs) to x(it.toMs) }, cutsNow.map { x(it.fromMs) to x(it.toMs) }, grabX, reach)
        }
        val arrows = PointerIcon(android.view.PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW)
        // the sizes the touches are read by are keyed, so a change of text size or screen takes hold
        Canvas(Modifier.fillMaxSize().pointerHoverIcon(if (overEnd) arrows else PointerIcon.Default).pointerInput(labelH, reach, grabX) {
            // a mouse is told it can drag an end
            awaitPointerEventScope {
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.first()
                    if (c.type == PointerType.Mouse && !c.pressed) overEnd = ev.type != PointerEventType.Exit && under(c.position, 8.dp.toPx()) != Grab.Head
                }
            }
        }.pointerInput(labelH, reach, grabX) {
            awaitEachGesture {
                val down = awaitFirstDown()
                touch(true)
                try {
                val x0 = down.position.x
                val w = size.width.toFloat()
                var target = under(down.position, 8.dp.toPx())
                val cut = pickNow
                val held = when (target) { Grab.Start -> startNow; Grab.End -> endNow; Grab.CutFrom -> cut!!.fromMs; Grab.CutTo -> cut!!.toMs; Grab.Head -> null }
                holding = target
                // a handle keeps its place under the finger, wherever on it the finger landed; the playhead goes to the finger
                offset = if (held == null) 0 else held - momentAt(x0)
                grab(target)
                var from = x0 // where a drag is measured from
                var moved = false
                var pinch: Triple<Float, Long, LongRange>? = null // finger gap, moment between them and view when the pinch began
                var zooming = false
                var lost = false // the touch was taken away, not let go
                var lastX = x0
                down.consume()
                var next: PointerEvent? = null // an event the hold has read and the drag still has to see
                if (target != Grab.Head && down.type == PointerType.Mouse) lift()
                else if (target != Grab.Head) {
                    // a finger has to hold an end still before it moves; one that moves first is dragging the playhead
                    next = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        var ev: PointerEvent
                        do {
                            ev = awaitPointerEvent()
                            val one = ev.changes.singleOrNull { it.pressed }
                            if (one != null) { lastX = one.position.x.coerceIn(0f, w); one.consume() }
                        } while (one != null && (one.position - down.position).getDistance() <= viewConfiguration.touchSlop)
                        ev
                    }
                    val first = next
                    if (first == null) {
                        // picked up: it keeps its place under the finger from where the finger is now, so nothing jumps
                        from = lastX
                        offset = held!! - momentAt(lastX)
                        lifted = target
                        Feedback.detent()
                        lift()
                    } else if (first.changes.count { it.pressed } == 1) {
                        target = Grab.Head
                        holding = target
                        offset = 0
                        moved = true
                        grab(target)
                        notHeld()
                    }
                }
                while (true) {
                    val ev = next ?: awaitPointerEvent()
                    next = null
                    val pressed = ev.changes.filter { it.pressed }
                    // a touch taken away comes as fingers lifting that are spoken for already
                    if (pressed.isEmpty()) { lost = ev.changes.any { it.isConsumed }; break }
                    if (pressed.size >= 2) {
                        val a = pressed[0].position; val b = pressed[1].position
                        val gap = hypot(a.x - b.x, a.y - b.y).coerceAtLeast(1f)
                        val middle = (a.x + b.x) / 2
                        val p = pinch
                        if (p == null) {
                            // a second finger: this is a zoom, so whatever the first one did goes back
                            if (!zooming) letGo()
                            zooming = true; finger = null; lifted = null
                            pinch = Triple(gap, momentAt(middle), viewNow)
                        } else {
                            val (g0, moment, v0) = p
                            val wide = ((v0.last - v0.first) * (g0 / gap)).toLong().coerceAtLeast(EditView.MIN_SPAN)
                            val from = moment - (middle / w * wide).toLong()
                            zoomed(from..(from + wide))
                        }
                        ev.changes.forEach { it.consume() }
                        continue
                    }
                    pinch = null
                    val ch = pressed.firstOrNull { it.id == down.id } ?: pressed[0]
                    lastX = ch.position.x.coerceIn(0f, w)
                    if (!zooming) {
                        if (abs(lastX - from) > viewConfiguration.touchSlop) moved = true
                        if (moved) { finger = lastX; drag(target, momentAt(lastX) + offset) }
                    }
                    ch.consume()
                }
                finger = null
                if (!zooming && !lost) release(target, moved, momentAt(if (moved) lastX else x0) + if (moved) offset else 0)
                // a touch that was lost (never let go) puts back what it moved
                } finally { finger = null; lifted = null; letGo(); touch(false) }
            }
        }) {
            fun x(ms: Long) = (ms - view.first) / span.toFloat() * size.width
            val sx = x(start); val ex = x(end)
            val top = labelH; val bottom = size.height - bubbleH
            val mid = (top + bottom) / 2
            val h = (bottom - top).coerceAtLeast(0f)
            // the kept part: a dark blue band the height of the sound
            drawRect(T.primaryContainer.copy(alpha = 0.5f), Offset(sx, top), Size((ex - sx).coerceAtLeast(0f), h))
            for (k in cuts) drawRect(Tints.rec.bg, Offset(x(k.fromMs), top), Size((x(k.toMs) - x(k.fromMs)).coerceAtLeast(2.dp.toPx()), h))
            // thick bars with round ends, mirrored about the middle: grey outside the clip, lit inside, faint red where cut. Each
            // bar is the loudest moment of its slice of the audio itself, to scale: pauses are low, words tall.
            val bw = measure.width
            val maxH = h * 0.92f
            val step = size.width / peaks.size
            for (k in peaks.indices) {
                if (peaks[k] < 0) continue
                val bh = maxOf(peaks[k] * maxH, bw)
                val cx = k * step + step / 2
                val midT = view.first + span * (2 * k + 1) / (2 * peaks.size)
                val inClip = midT in start..end
                val ink = when { inClip && cuts.any { midT in it.fromMs until it.toMs } -> Tints.rec.ink.copy(alpha = 0.45f); inClip -> T.primary; else -> T.waveform }
                soundBar((cx - bw / 2).roundToInt().toFloat(), mid, bh, bw, ink)
            }
            /** an end: a thin line the height of the sound, exactly on its moment, with a grip to hold; bigger while picked up */
            fun handle(at: Float, fill: Color, up: Boolean) {
                if (at < -reach || at > size.width + reach) return
                val line = (if (up) 3 else 2).dp.toPx(); val gw = (if (up) 12 else 8).dp.toPx(); val gh = (if (up) 52 else 40).dp.toPx()
                drawRect(fill, Offset(at - line / 2, top), Size(line, h))
                // a dark edge keeps the grip apart from the sound's bars
                val rim = 1.5.dp.toPx()
                drawRoundRect(T.ground, Offset(at - gw / 2 - rim, mid - gh / 2 - rim), Size(gw + 2 * rim, gh + 2 * rim), CornerRadius(gw / 2 + rim))
                drawRoundRect(fill, Offset(at - gw / 2, mid - gh / 2), Size(gw, gh), CornerRadius(gw / 2))
            }
            // a cut-out: its two edges (with grips once chosen) and how long it is, where that fits
            for (k in cuts) {
                val a = x(k.fromMs); val b = x(k.toMs)
                val chosen = k == pick
                if (chosen) { handle(a, Tints.rec.ink, lifted == Grab.CutFrom); handle(b, Tints.rec.ink, lifted == Grab.CutTo) }
                else for (at in listOf(a, b)) drawLine(Tints.rec.ink, Offset(at, top), Offset(at, bottom), 2.dp.toPx())
                val m = measurer.measure("${secs(k.toMs - k.fromMs)} out", labelStyle.copy(color = Tints.rec.ink))
                val pw = m.size.width + 16.dp.toPx(); val ph = m.size.height + 6.dp.toPx()
                EditView.labelMiddle(a, b, size.width, pw)?.let { c ->
                    drawRoundRect(Tints.rec.bg, Offset(c - pw / 2, mid - ph / 2), Size(pw, ph), CornerRadius(ph / 2))
                    drawText(m, topLeft = Offset(c - m.size.width / 2, mid - m.size.height / 2))
                }
            }
            // the two ends; the one being fine-tuned stands out, the other fades
            for ((at, which, grab) in listOf(Triple(sx, "start", Grab.Start), Triple(ex, "end", Grab.End))) {
                val lit = lifted == grab || fine == null || fine == which
                handle(at, T.primary.copy(alpha = if (lit) 1f else 0.55f), lifted == grab)
            }
            // their times over them
            listOf(places.first to "start", places.second to "end").forEachIndexed { i, (left, which) ->
                if (left == null) return@forEachIndexed
                val m = words[i]
                val bh = m.size.height + 8.dp.toPx(); val by = (labelH - bh) / 2 - 2.dp.toPx()
                val on = fine == which || lifted == (if (i == 0) Grab.Start else Grab.End)
                drawRoundRect(if (on) T.primary else T.primaryContainer, Offset(left, by), Size(m.size.width + 2 * pad, bh), CornerRadius(bh / 2))
                drawText(m, color = if (on) T.onPrimary else T.onPrimaryContainer, topLeft = Offset(left + pad, by + 4.dp.toPx()))
            }
        }
        // the playhead on its own layer, so moving it draws nothing else again
        val time = hms(head + off)
        val timed = remember(time, labelStyle) { measurer.measure(time, labelStyle.copy(color = T.ground)) }
        Canvas(Modifier.fillMaxSize()) {
            val px = xAt(head)
            if (px < 0 || px > size.width) return@Canvas
            val top = labelH; val bottom = size.height - bubbleH
            // white with a thin dark edge, so it shows on an end's line too; it passes behind a grip, which stays whole to hold
            val grips = listOf(Grab.Start to start, Grab.End to end) + (pick?.let { listOf(Grab.CutFrom to it.fromMs, Grab.CutTo to it.toMs) } ?: emptyList())
            val gap = grips.filter { (_, ms) -> abs(xAt(ms) - px) < 8.dp.toPx() }.maxOfOrNull { (which, _) -> (if (lifted == which) 27.5f else 21.5f).dp.toPx() }
            val from = top - 6.dp.toPx(); val to = bottom + 8.dp.toPx(); val mid = (top + bottom) / 2
            for ((a, b) in if (gap == null) listOf(from to to) else listOf(from to mid - gap, mid + gap to to)) {
                drawLine(T.ground.copy(alpha = 0.85f), Offset(px, a), Offset(px, b), 4.5.dp.toPx())
                drawLine(Color.White, Offset(px, a), Offset(px, b), 2.dp.toPx())
            }
            val bw2 = timed.size.width + 20.dp.toPx(); val bh = timed.size.height + 8.dp.toPx()
            val bx = (px - bw2 / 2).coerceIn(margin, maxOf(margin, size.width - bw2 - margin))
            val by = bottom + 8.dp.toPx()
            drawRoundRect(Color.White, Offset(bx, by), Size(bw2, bh), CornerRadius(bh / 2))
            drawText(timed, topLeft = Offset(bx + 10.dp.toPx(), by + 4.dp.toPx()))
        }
        // the handles and cut-outs as screen readers meet them (they take no touches: the sound handles those)
        fun spot(at: Long) = Modifier.offset { IntOffset((xAt(at).coerceIn(0f, width.toFloat()) - 24.dp.toPx()).toInt(), labelH.toInt()) }
            .size(48.dp, with(density) { (height - labelH - bubbleH).coerceAtLeast(1f).toDp() })
        for ((at, which) in listOf(start to "start", end to "end")) {
            Box(spot(at).semantics {
                contentDescription = "The $which of the clip"
                stateDescription = hmsTenth(at + off)
                val seconds = (total / 1000).toInt().coerceAtLeast(2)
                progressBarRangeInfo = ProgressBarRangeInfo(at / 1000f, 0f..seconds.toFloat(), seconds - 1)
                setProgress { to -> onNudgeEnd(which, if (to * 1000 > at) 1000L else -1000L); true }
                onClick("Fine-tune") { onEnd(which); true }
            })
        }
        for (k in cuts) Box(spot((k.fromMs + k.toMs) / 2).semantics {
            contentDescription = "Cut out ${secs(k.toMs - k.fromMs)} at ${hms(k.fromMs + off)}"
            role = Role.Button
            onClick("Change") { onCut(k); true }
        })
    }
}

/**
 * The whole recording in a thin strip: its sound, the clip on a dark blue ground and lit, the cut-outs dim, the playhead, and the
 * part on screen as a white window. Drag the window's sides to show more or less, its middle to move along, or tap elsewhere to
 * move it there.
 */
@Composable
private fun Overview(envelope: List<Float>, loudest: Float, duration: Long, view: LongRange, start: Long, end: Long, head: Long,
                     cuts: List<Skip>, modifier: Modifier, onTouch: (Boolean) -> Unit, obs: List<Pair<Long, Long>> = emptyList(), onChange: (LongRange) -> Unit) {
    val total = maxOf(duration, end, 1L)
    val changer by rememberUpdatedState(onChange)
    val viewNow by rememberUpdatedState(view)
    // read at each touch: while a session records, the recording grows, and a gesture keyed by its length would stop mid-drag
    val totalNow by rememberUpdatedState(total)
    val touch by rememberUpdatedState(onTouch)
    var width by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val measure = barMeasure(density.density, thin = true)
    // the whole recording's bars, worked out once for a size and its sound: the playhead moving over them walks nothing
    val bars = remember(envelope, total, width, loudest) {
        val n = measure.count(width.toFloat()).coerceAtLeast(20)
        FloatArray(n) { k ->
            val t0 = total * k / n; val t1 = total * (k + 1) / n
            var p = 0f
            var i = (t0 / Trim.ENVELOPE_MS).toInt()
            while (i <= (t1 / Trim.ENVELOPE_MS).toInt()) { val e = envelope.getOrNull(i) ?: 0f; if (e * e > p) p = e * e; i++ }
            (p / loudest).coerceIn(0f, 1f)
        }
    }
    val minW = with(density) { 12.dp.toPx() }
    /** Where the window is drawn: at least [minW] wide, so it can be seen. */
    fun shown(w: Float, v: LongRange, all: Long): Pair<Float, Float> {
        var a = v.first.coerceAtLeast(0) / all.toFloat() * w
        var b = v.last.coerceAtMost(all) / all.toFloat() * w
        if (b - a < minW) { val c = (a + b) / 2; a = (c - minW / 2).coerceIn(0f, maxOf(0f, w - minW)); b = a + minW }
        return a to b
    }
    /** The window moved by a share of the strip. */
    fun along(by: Int) {
        val span = view.last - view.first
        val from = view.first + by * span / 2
        onChange(from..(from + span))
    }
    Canvas(modifier.onSizeChanged { width = it.width }.obsMarks(shares(obs, total))
        .semantics {
            contentDescription = "Whole recording, ${hms(total)}. Showing ${hms(view.first.coerceAtLeast(0))} to ${hms(view.last.coerceAtMost(total))}." +
                (swappedWords(obs)?.let { " $it." } ?: "")
            customActions = listOf(CustomAccessibilityAction("Show earlier") { along(-1); true }, CustomAccessibilityAction("Show later") { along(1); true })
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                touch(true)
                try {
                val all = totalNow
                val w = size.width.toFloat()
                fun at(x: Float) = (x.coerceIn(0f, w) / w * all).toLong()
                var v = viewNow
                val (a, b) = shown(w, v, all)
                val x0 = down.position.x
                val zone = 18.dp.toPx()
                // a window too narrow to have sides is only moved
                val sides = b - a > 2 * zone
                var mode = when {
                    sides && abs(x0 - a) <= zone && (x0 < (a + b) / 2 || abs(x0 - a) < abs(x0 - b)) -> "left"
                    sides && abs(x0 - b) <= zone -> "right"
                    x0 > a - zone && x0 < b + zone -> "pan"
                    else -> "jump"
                }
                val span = (v.last - v.first).coerceAtLeast(1)
                fun panTo(first: Long) = first..(first + span)
                if (mode == "jump") { v = panTo(at(x0) - span / 2); changer(v); mode = "pan" }
                val grabbed = at(x0) - v.first
                down.consume()
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    val t = at(ch.position.x)
                    when (mode) {
                        // empty ground past an end is not on the strip: it stays beside the side that is dragged, so nothing jumps
                        "left" -> changer(t.coerceIn(0, maxOf(0, v.last - EditView.MIN_SPAN)) + minOf(0, v.first)..v.last)
                        "right" -> changer(v.first..t.coerceIn(v.first + EditView.MIN_SPAN, maxOf(all, v.first + EditView.MIN_SPAN)) + maxOf(0, v.last - all))
                        else -> changer(panTo(t - grabbed))
                    }
                    ch.consume()
                }
                // the view stays the finger's until the last one is up
                while (currentEvent.changes.any { it.pressed }) awaitPointerEvent()
                } finally { touch(false) }
            }
        }) {
        val w = size.width; val h = size.height
        fun xAt(ms: Long) = ms / total.toFloat() * w
        val (vx, vx2) = shown(w, view, total)
        drawRoundRect(T.surfaceHigh, Offset.Zero, Size(w, h), CornerRadius(10.dp.toPx()))
        // the clip on its dark blue ground
        val cx0 = xAt(start).coerceIn(0f, w); val cx1 = xAt(end).coerceIn(cx0, w)
        drawRect(T.primaryContainer.copy(alpha = 0.55f), Offset(cx0, 0f), Size(cx1 - cx0, h))
        // the sound of the whole recording: the clip lit, what it cuts out and the rest grey
        val left = measure.left(w, bars.size)
        for (k in bars.indices) {
            val bh = maxOf(bars[k] * h * 0.72f, 2.dp.toPx())
            val mid = (total * k / bars.size + total * (k + 1) / bars.size) / 2
            val ink = if (mid in start..end && cuts.none { mid in it.fromMs until it.toMs }) T.primary else T.waveform
            soundBar(left + k * measure.pitch, h / 2, bh, measure.width, ink)
        }
        for (k in cuts) drawRect(Tints.rec.ink, Offset(xAt(k.fromMs), 4.dp.toPx()), Size((xAt(k.toMs) - xAt(k.fromMs)).coerceAtLeast(2.dp.toPx()), h - 8.dp.toPx()))
        drawLine(Color.White.copy(alpha = 0.8f), Offset(xAt(head), 0f), Offset(xAt(head), h), 1.5.dp.toPx())
        // the part on screen: a white window
        val sw = 2.5.dp.toPx()
        drawRoundRect(Color.White, Offset(vx + sw / 2, sw / 2), Size((vx2 - vx - sw).coerceAtLeast(0f), h - sw), CornerRadius(10.dp.toPx()),
            style = Stroke(sw))
    }
}

/** A length or a moment with only what it needs: "0:42", "12:05", "1:04:32". */
internal fun hms(ms: Long): String {
    val x = (ms / 1000).coerceAtLeast(0); val h = x / 3600; val m = x / 60 % 60; val s = x % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/**
 * What to add to a moment of [r] to count it from the start of the OBS recording that holds [ms], as
 * the editor does; 0 where OBS wasn't recording (it then counts from the session's start).
 */
internal fun obsOffset(r: Recording, ms: Long): Long =
    r.obsSpans().firstOrNull { ms >= it.fromMs && ms < it.toMs }?.let { it.obsStartMs - it.fromMs } ?: 0L
