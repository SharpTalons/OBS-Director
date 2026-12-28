package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.DockAction
import dev.sharptalons.obsdirector.core.DockIn
import dev.sharptalons.obsdirector.core.DockLine
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.dockSays

/** How long Start clip is held for Clip that. */
internal const val CLIP_HOLD_MS = 1000L

/** What a press of the clip button comes to. */
internal enum class ClipPress { START, END, CLIP_THAT, SAY_WHY, NOTHING }

/** The finger lifted before a second was up. [wasRunning]: a clip ran when it went down. */
internal fun onLetGo(wasRunning: Boolean, running: Boolean, enabled: Boolean): ClipPress = when {
    wasRunning && running -> ClipPress.END
    !wasRunning && !running && enabled -> ClipPress.START
    else -> ClipPress.NOTHING
}

/** The finger has stayed a second. Null while a clip runs: holding is then nothing special, and letting go ends it. */
internal fun onHeld(running: Boolean, enabled: Boolean, canClip: Boolean): ClipPress? = when {
    running -> null
    enabled && canClip -> ClipPress.CLIP_THAT
    else -> ClipPress.SAY_WHY
}

/** The small words under Start clip. */
internal fun holdHint(sec: Int): String = "Hold: last " + lastWords(sec)

/** How far back Clip that reaches, as it is named: "30 s", "1 min", "90 s", "2 min". */
internal fun lastWords(sec: Int): String = if (sec > 0 && sec % 60 == 0) "${sec / 60} min" else "$sec s"

/** The long press, as a screen reader names it. */
internal fun clipThatName(sec: Int): String = "Clip that, save the last " + if (sec < 60) "$sec seconds" else "${sec / 60} minute"

/**
 * The gestures of the clip button, on Monitor and in Stage mode: a tap starts a clip (from the moment the finger went down) or
 * ends the running one; a second's hold is Clip that, with an outline filling round the edge ([corner], [ink]) while it lasts.
 * A finger sliding off, or [scrolled] changing, cancels both. A screen reader has the tap and the long press by name, a
 * keyboard Enter for the tap and Shift+Enter for Clip that. [why]: what is said when there is nothing to save.
 */
@Composable
internal fun Modifier.clipPress(enabled: Boolean, running: Boolean, description: String, corner: androidx.compose.ui.unit.Dp, ink: Color,
                                why: () -> String, say: (String) -> Unit, scrolled: () -> Int = { 0 }): Modifier {
    val sec = Prefs.settings.collectAsState().value.clipLastSec
    val on by rememberUpdatedState(enabled)
    val whyNow by rememberUpdatedState(why)
    val sayIt by rememberUpdatedState(say)
    val scrollAt by rememberUpdatedState(scrolled)
    var holding by remember { mutableStateOf(false) }
    var filled by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(holding) {
        filled = 0f
        if (!holding) return@LaunchedEffect
        val from = withFrameMillis { it }
        while (filled < 1f) withFrameMillis { filled = ((it - from) / CLIP_HOLD_MS.toFloat()).coerceAtMost(1f) }
    }
    fun isRunning() = Director.clipStart.value != null
    fun act(press: ClipPress, fromMs: Long? = null, downAt: Long = android.os.SystemClock.uptimeMillis()) = when (press) {
        ClipPress.START -> StartTap.start(fromMs, downAt)
        ClipPress.END -> StartTap.end()
        ClipPress.CLIP_THAT -> StartTap.clipThat()
        ClipPress.SAY_WHY -> sayIt(whyNow())
        ClipPress.NOTHING -> {}
    }
    fun tap() = act(onLetGo(isRunning(), isRunning(), on))
    fun hold() { onHeld(isRunning(), on, Director.canClipLast())?.let { act(it) } }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    var keyDown by remember { mutableStateOf<Key?>(null) }
    return this
        .drawWithCache {
            // round the edge from the middle of the top
            val stroke = 4.dp.toPx()
            val inset = stroke / 2 + 1.dp.toPx()
            val r = (corner.toPx() - inset).coerceIn(0f, (size.minDimension - 2 * inset) / 2)
            val left = inset; val top = inset; val right = size.width - inset; val bottom = size.height - inset
            val edge = Path().apply {
                moveTo(size.width / 2, top)
                lineTo(right - r, top); arcTo(Rect(right - 2 * r, top, right, top + 2 * r), -90f, 90f, false)
                lineTo(right, bottom - r); arcTo(Rect(right - 2 * r, bottom - 2 * r, right, bottom), 0f, 90f, false)
                lineTo(left + r, bottom); arcTo(Rect(left, bottom - 2 * r, left + 2 * r, bottom), 90f, 90f, false)
                lineTo(left, top + r); arcTo(Rect(left, top, left + 2 * r, top + 2 * r), 180f, 90f, false)
                close()
            }
            val measure = PathMeasure().apply { setPath(edge, false) }
            val part = Path()
            onDrawWithContent {
                drawContent()
                if (filled > 0f) {
                    part.rewind()
                    measure.getSegment(0f, measure.length * filled, part, true)
                    drawPath(part, ink, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        }
        .then(if (focused) Modifier.border(3.dp, ink, RoundedCornerShape(corner)) else Modifier)
        .semantics(mergeDescendants = true) {
            role = Role.Button
            contentDescription = description
            if (!enabled && !running) disabled()
            onClick(if (running) "End clip" else "Start clip") { tap(); true }
            if (!running) {
                onLongClick(clipThatName(sec)) { hold(); true }
                customActions = listOf(CustomAccessibilityAction(clipThatName(sec)) { hold(); true })
            }
        }
        .onKeyEvent { e ->
            val ours = e.key == Key.Enter || e.key == Key.NumPadEnter || e.key == Key.Spacebar || e.key == Key.DirectionCenter
            when {
                !ours -> false
                e.type == KeyEventType.KeyDown -> { keyDown = e.key; true }
                // only the release of a press that began here
                e.type == KeyEventType.KeyUp && keyDown == e.key -> { keyDown = null; if (e.isShiftPressed) hold() else tap(); true }
                else -> false
            }
        }
        .focusable(interactionSource = source)
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                // what is true as the finger goes down: a clip begins here, however late it lifts
                val wasRunning = isRunning()
                val session = Director.sessionId
                val heard = Director.heardSessionMs()
                val downAt = down.uptimeMillis
                val scroll = scrollAt()
                fun from() = heard.takeIf { session == Director.sessionId }
                holding = !wasRunning && on
                try {
                    var lifted: Boolean? = null
                    val inTime = withTimeoutOrNull(CLIP_HOLD_MS) { lifted = waitForUpOrCancellation()?.also { it.consume() } != null; true }
                    if (inTime == null) {
                        holding = false
                        val press = if (scrollAt() != scroll) ClipPress.NOTHING else onHeld(wasRunning || isRunning(), on, Director.canClipLast())
                        if (press != null) act(press)
                        // done (or nothing to do): letting go adds nothing. While a clip runs, letting go still ends it.
                        val up = waitForUpOrCancellation()?.also { it.consume() }
                        if (press == null && up != null) act(onLetGo(wasRunning, isRunning(), on))
                    } else if (lifted == true && scrollAt() == scroll) {
                        val press = onLetGo(wasRunning, isRunning(), on)
                        if (press != ClipPress.NOTHING) Feedback.tap()
                        act(press, from(), downAt)
                    }
                } finally { holding = false }
            }
        }
}

/** Why the button can't act now, in the dock's words. */
internal fun nothingToSave(line: DockLine?, enabled: Boolean): String =
    if (!enabled && line != null) line.text else "Nothing to save yet. Clip that needs a couple of seconds of sound."

/**
 * Monitor's one clip button, floating at the bottom right above the tabs: Start clip (held: Clip that), and End with the clip's
 * time while one runs. What there is to say (the running clip, Cancel, Undo, Add note, Keep going, why it is off) stands in a
 * small pill at its left, or above it with large text or a narrow screen; with nothing to say there is no pill.
 */
@Composable
internal fun ClipFloat(modifier: Modifier = Modifier, scrolled: () -> Int = { 0 }) {
    val clipStart by Director.clipStart.collectAsState()
    val link by Director.link.collectAsState()
    val obsClosed by Director.obsClosed.collectAsState()
    val note by Director.noteFor.collectAsState()
    val saved by Director.savedMessage.collectAsState()
    val undoable by Director.cancelUndoable.collectAsState()
    val stillMin by Director.stillClipping.collectAsState()
    val recordings by ClipStore.recordings.collectAsState()
    val settings by Prefs.settings.collectAsState()
    val running = clipStart != null
    val sessionId = Director.sessionId
    val session = recordings.firstOrNull { it.file == sessionId }
    val noVideo by remember { Director.noVideoNow }.collectAsState(null)
    val line = dockSays(DockIn(running, stillMin, Director.nextClipName(), session?.let { clockAt(it, clipStart ?: 0) } ?: "",
        undoable, note != null, saved, link == LinkState.CONNECTED, link == LinkState.LOST, Director.pc.value?.name ?: "the PC", obsClosed, sessionId != null, noVideo))
    val enabled = link == LinkState.CONNECTED && sessionId != null && !obsClosed
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        val stacked = LocalDensity.current.fontScale > 1.3f || maxWidth < 328.dp
        val third = (maxWidth + 32.dp) / 3
        val button = @Composable {
            ClipButton(Modifier.widthIn(min = third), running, enabled, obsClosed, settings.clipLastSec, { nothingToSave(line, enabled) }, scrolled)
        }
        val pill = @Composable { modifier: Modifier -> if (line != null) ClipPill(line, note, modifier) }
        if (stacked) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) { pill(Modifier); button() }
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.Bottom) {
            pill(Modifier.weight(1f, fill = false)); button()
        }
    }
}

@Composable
private fun ClipButton(modifier: Modifier, running: Boolean, enabled: Boolean, obsClosed: Boolean, sec: Int, why: () -> String, scrolled: () -> Int) {
    if (running) rememberTicker()
    val length = if (running) clipLength(Director.runningClipMs()) else ""
    val shape = RoundedCornerShape(24.dp)
    val on = enabled || running
    // solid, also when off: it lies over the page
    val fill = when { running -> T.primary; enabled -> T.primaryContainer; else -> T.primaryContainer.copy(alpha = 0.35f).compositeOver(T.surface) }
    val ink = when { running -> T.onPrimary; enabled -> T.onPrimaryContainer; else -> T.muted }
    val description = when { running -> "End clip, $length long"; obsClosed -> "Start clip, OBS is closed"; else -> "Start clip" }
    Column(
        modifier.testTag("clip-button").heightIn(min = 64.dp).shadow(8.dp, shape).background(fill, shape)
            .clipPress(enabled, running, description, 24.dp, ink, why, { Director.toast(it) }, scrolled)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (running) Text("End $length", style = Type.body.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = ink, fontFeatureSettings = "tnum"), textAlign = TextAlign.Center)
        else {
            Text("Start clip", style = Type.body.copy(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink), textAlign = TextAlign.Center)
            Text(holdHint(sec), style = Type.small.copy(color = ink), textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ClipPill(line: DockLine, note: Pair<String, dev.sharptalons.obsdirector.core.Clip>?, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Surface(modifier.testTag("clip-pill").shadow(6.dp, shape).semantics { paneTitle = "Clips" }, shape = shape, color = T.raised) {
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(Modifier.heightIn(min = 48.dp).padding(start = 14.dp, end = if (line.action == null) 14.dp else 2.dp),
            horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically, verticalArrangement = Arrangement.Center) {
            Text(line.text, style = Type.body.copy(color = if (line.amber) Tints.amber.ink else T.text2, fontWeight = if (line.amber) FontWeight.Medium else FontWeight.Normal),
                modifier = Modifier.padding(top = 8.dp, bottom = 8.dp, end = if (line.action == null) 0.dp else 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
            line.action?.let { a ->
                TextKey(a.label) {
                    when (a) {
                        DockAction.KEEP_GOING -> Director.keepClipping()
                        DockAction.CANCEL -> Director.cancelClip()
                        DockAction.UNDO -> Director.undoCancelClip()
                        // the note sheet keeps its own clip: a minute passing, or the next clip starting, never closes it
                        DockAction.ADD_NOTE -> note?.let { NoteAsk.open(it.first, it.second.id, voice = true) }
                    }
                }
            }
        }
    }
}
