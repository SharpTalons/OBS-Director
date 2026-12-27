package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.sharptalons.obsdirector.core.Prefs
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** The stretch the big waveform shows to begin with, and the closest it goes. */
internal const val WAVE_SPAN_MS = 30_000L
private const val WAVE_CLOSEST_MS = 5_000L

/** The stretch shown after two fingers spread by [zoom]: between 5 seconds and the whole clip ([lenMs]). */
internal fun waveSpan(spanMs: Long, zoom: Float, lenMs: Long): Long =
    (spanMs.coerceAtMost(lenMs) / zoom.coerceAtLeast(0.0001f)).roundToLong().coerceIn(minOf(WAVE_CLOSEST_MS, lenMs), lenMs)

/** The play place after the sound is dragged [dx] px of [width] px showing [spanMs]: it follows the finger. */
internal fun waveDrag(atMs: Long, dx: Float, width: Float, spanMs: Long, lenMs: Long): Long =
    (atMs - (dx / width.coerceAtLeast(1f) * spanMs).roundToLong()).coerceIn(0, lenMs)

/** Where the gliding goes on from when the player reports [report] while [shown] is on screen. */
internal fun waveAnchor(shown: Long, report: Long): Long = if (shown > report && shown - report < 300) shown else report

/** Which picture the sound shows: a two-part switch, the lit one showing; remembered. */
@Composable
internal fun PictureSwitch(wave: Boolean, modifier: Modifier = Modifier, ground: Color = T.overPicture) {
    val shape = RoundedCornerShape(26.dp)
    Row(modifier.clip(shape).background(ground).border(1.dp, SpectrumColours.edge, shape).selectableGroup()) {
        listOf(false to "RTA", true to "Waveform").forEach { (isWave, label) ->
            val on = wave == isWave
            Box(Modifier.heightIn(min = 48.dp).widthIn(min = 52.dp).clip(shape).background(if (on) T.primary else Color.Transparent)
                .clickable(role = Role.Tab) { Prefs.update { it.copy(playerWave = isWave) } }.semantics { selected = on }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = Type.body.copy(fontWeight = FontWeight.SemiBold, color = if (on) T.onPrimary else Color.White), maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * The clip's waveform, big: [WAVE_SPAN_MS] of it to begin with, gliding under a playhead that stays in the middle, on the seek
 * bar's own time (cut-outs left out, as there). A drag sideways moves the play place as the seek bar does (one seek, on
 * release); two fingers zoom. It glides in the draw phase only, and only while playing and on screen. The bars stand between
 * [top] and [foot] pixels of the box.
 */
@Composable
internal fun PlayerWave(m: PageModel, scrubbed: Long?, memory: GraphMemory, modifier: Modifier, onScrub: (Long?) -> Unit, onSeek: (Long) -> Unit,
                        top: () -> Float = { 0f }, foot: () -> Float = { 0f }) {
    val len = m.lenMs.coerceAtLeast(1)
    val report = scrubbed ?: m.posMs.coerceIn(0, len)
    var shown by remember(m.key) { mutableLongStateOf(report) }
    val newest by rememberUpdatedState(report)
    val length by rememberUpdatedState(len)
    val loud by rememberUpdatedState(m.loudness)
    val scrubber by rememberUpdatedState(onScrub)
    val seeker by rememberUpdatedState(onSeek)
    val glides = m.playing && scrubbed == null
    if (!glides) shown = report
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(glides, m.key, lifecycle) {
        if (!glides) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var seen = -1L; var from = 0L; var since = 0L
            while (true) withFrameMillis { now ->
                if (newest != seen) { from = if (seen < 0) newest else waveAnchor(shown, newest); seen = newest; since = now }
                // never far ahead of the last report: a stalled player stops it
                shown = (from + minOf(now - since, 500L)).coerceAtMost(length)
            }
        }
    }
    fun span() = waveSpan(memory.spanMs, 1f, length)
    fun zoom(by: Float) { memory.spanMs = waveSpan(memory.spanMs, by, length) }
    Canvas(modifier.testTag("wave").clipToBounds()
        .semantics {
            contentDescription = "Waveform of ${m.title}"
            stateDescription = "${playTime(report)} of ${playTime(len)}"
            progressBarRangeInfo = ProgressBarRangeInfo(report.toFloat(), 0f..len.toFloat())
            setProgress { v -> seeker(v.toLong().coerceIn(0, length)); true }
            customActions = listOf(CustomAccessibilityAction("Zoom in") { zoom(2f); true }, CustomAccessibilityAction("Zoom out") { zoom(0.5f); true })
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var dragged: Long? = null
                var pinched = false
                var dx = 0f; var dy = 0f
                var at = shown
                while (true) {
                    val ev = awaitPointerEvent()
                    val fingers = ev.changes.count { it.pressed }
                    if (fingers == 0) break
                    if (fingers > 1) {
                        if (dragged != null) { dragged = null; scrubber(null) }
                        pinched = true
                        zoom(ev.calculateZoom())
                        ev.changes.forEach { it.consume() }
                        continue
                    }
                    if (pinched) continue
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    // someone else's gesture (the swipe down to the mini player)
                    if (c.isConsumed) break
                    val step = c.positionChange().x
                    if (dragged == null) {
                        dx += step; dy += c.positionChange().y
                        if (abs(dx) <= viewConfiguration.touchSlop || abs(dx) <= abs(dy)) continue
                        at = shown
                        dragged = waveDrag(at, dx, size.width.toFloat(), span(), length)
                    } else dragged = waveDrag(dragged, step, size.width.toFloat(), span(), length)
                    scrubber(dragged)
                    c.consume()
                }
                dragged?.let { seeker(it) }
            }
        }) {
        val measure = barMeasure(density)
        val high = (size.height - top() - foot()).coerceAtLeast(1f)
        val mid = top() + high / 2
        val half = size.width / 2
        val span = span()
        val f = loud
        if (f == null) drawRect(T.waveform, Offset(0f, mid - 1.dp.toPx()), Size(size.width, 2.dp.toPx()))
        else {
            val msPerPx = span / size.width.toDouble()
            val barMs = measure.pitch * msPerPx
            // the bars stand at fixed moments of the sound, so they scroll without flickering
            val begin = shown - half * msPerPx
            var k = maxOf(0.0, floor(begin / barMs)).toLong()
            while (true) {
                val from = k * barMs
                val x = ((from - begin) / msPerPx).toFloat()
                if (x > size.width || from >= length) break
                var p = 0f
                for (i in 0 until 4) p = maxOf(p, f((from + barMs * i / 4).toLong()))
                soundBar(x, mid, p.coerceIn(0.03f, 1f) * high * 0.9f, measure.width, if (x + measure.width / 2 <= half) T.primary else T.waveform)
                k++
            }
        }
        val line = 3.dp.toPx()
        drawRect(Color.White, Offset(half - line / 2, top() + 6.dp.toPx()), Size(line, high - 12.dp.toPx()))
        drawCircle(Color.White, 7.dp.toPx(), Offset(half, top() + 8.dp.toPx()))
    }
}
