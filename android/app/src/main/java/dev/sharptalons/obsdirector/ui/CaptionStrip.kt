package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.audio.PeaksCache
import dev.sharptalons.obsdirector.core.CaptionEdits
import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.Feedback
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The captions' own colours: mint, so their blocks are told from words, photos and sound. */
internal object CaptionColors {
    val mint = Color(0xFF70D8BF)
    val onMint = Color(0xFF06302A)
    val block = Color(0xFF23514A)
    val onBlock = Color(0xFFC8F2E6)
    val row = Color(0xFF10392F)
    val wave = Color(0xFF00315F)
}

private val RULER = 44.dp
private val WAVE = 80.dp
private val GAP = 6.dp

/** As many whole words of [text] as fit in [room], with "…" when some don't; null when not even one does: no cut letters. */
internal fun fitWords(text: String, room: Int, width: (String) -> Int): String? {
    if (text.isBlank()) return null
    if (width(text) <= room) return text
    val words = text.split(' ')
    for (n in words.size - 1 downTo 1) { val some = words.take(n).joinToString(" ") + "…"; if (width(some) <= room) return some }
    return null
}

/**
 * The sound with the captions under it, sliding under a playhead fixed in the middle: a ruler with zoom keys, the waveform
 * with a thin line where each caption begins and ends, and a lane of their blocks. Drag to move through it, pinch to zoom,
 * tap a block to open its line. With [handles], the chosen block's ends can be dragged; they settle on where the sound
 * starts and stops. [t] is read as it is drawn, so playing redraws and nothing more.
 */
@Composable
internal fun CaptionStrip(t: () -> Long, kept: Long, peaks: FloatArray, lines: List<CaptionLine>, chosen: String?, handles: Boolean,
                          pxPerMs: Float, onZoom: (Float) -> Unit, onSeek: (Long) -> Unit, onLine: (String) -> Unit,
                          onEdge: (start: Boolean, ms: Long, drag: Int) -> Unit, modifier: Modifier = Modifier, onEdgeEnd: () -> Unit = {}) {
    val density = LocalDensity.current
    val dp = density.density
    val measurer = rememberTextMeasurer(cacheSize = 48)
    val style = Type.body.copy(fontWeight = FontWeight.SemiBold)
    val ruler = Type.small.copy(color = T.text2, fontFeatureSettings = "tnum")
    val laneH = maxOf(44.dp, with(density) { measurer.measure("A", style).size.height.toDp() } + 16.dp)
    val height = RULER + WAVE + GAP + laneH + GAP
    val edges = remember(peaks) { CaptionEdits.soundEdges(peaks) }
    val scale = remember(peaks) { PeaksCache.scale(peaks).coerceAtLeast(0.02f) }
    val tNow by rememberUpdatedState(t)
    val linesNow by rememberUpdatedState(lines)
    val chosenNow by rememberUpdatedState(chosen)
    val handlesNow by rememberUpdatedState(handles)
    val pxNow by rememberUpdatedState(pxPerMs)
    val keptNow by rememberUpdatedState(kept)
    val zoom by rememberUpdatedState(onZoom)
    val seek by rememberUpdatedState(onSeek)
    val line by rememberUpdatedState(onLine)
    val edge by rememberUpdatedState(onEdge)
    val edgeEnd by rememberUpdatedState(onEdgeEnd)
    // what each block can show, worked out once for its words and width
    val fitted = remember(style) { HashMap<Pair<String, Int>, String>() }
    val edgesNow by rememberUpdatedState(edges)
    val drags = remember { intArrayOf(0) }
    Box(modifier.fillMaxWidth().height(height).background(T.ground).clipToBounds()) {
        Canvas(Modifier.fillMaxSize().semantics {
            contentDescription = "Captions on the sound"
            customActions = listOf(
                CustomAccessibilityAction("Back one second") { seek((tNow() - 1000).coerceAtLeast(0)); true },
                CustomAccessibilityAction("On one second") { seek((tNow() + 1000).coerceAtMost(keptNow)); true },
            )
        }.pointerInput(Unit) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown()
                val t0 = tNow()
                val mid = size.width / 2f
                fun x(ms: Long) = mid + (ms - tNow()) * pxNow
                val laneTop = (RULER + WAVE + GAP).toPx()
                val mine = if (handlesNow) linesNow.firstOrNull { it.id == chosenNow } else null
                // a handle: 48 dp to touch, the nearer of the two
                var start: Boolean? = null
                if (mine != null && down.position.y > laneTop - 8.dp.toPx()) {
                    val a = abs(down.position.x - x(mine.fromMs)); val b = abs(down.position.x - x(mine.toMs))
                    if (minOf(a, b) <= 24.dp.toPx()) start = a < b
                }
                val from = if (start == true) mine!!.fromMs else mine?.toMs ?: 0L
                val drag = ++drags[0]
                var moved = false; var zoomed = false; var spread = 0f
                var settled: Long? = null
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2) {
                        val d = hypot(pressed[0].position.x - pressed[1].position.x, pressed[0].position.y - pressed[1].position.y)
                        if (spread > 0f && d > 0f) zoom(d / spread)
                        spread = d; zoomed = true
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    if (zoomed) { event.changes.forEach { it.consume() }; continue }
                    val c = event.changes.firstOrNull { it.id == down.id } ?: pressed.first()
                    val dx = c.position.x - down.position.x
                    if (!moved && abs(dx) > slop) moved = true
                    if (!moved) continue
                    if (start != null) {
                        val want = from + (dx / pxNow).toLong()
                        val near = CaptionEdits.nearEdge(edgesNow, want, (8.dp.toPx() / pxNow).toLong())
                        if (near != null && near != settled) Feedback.mark()
                        settled = near
                        edge(start, near ?: want, drag)
                    } else seek((t0 - (dx / pxNow).toLong()).coerceIn(0, keptNow))
                    c.consume()
                }
                if (start != null) edgeEnd()
                if (moved || zoomed || start != null) return@awaitEachGesture
                val at = tNow() + ((down.position.x - mid) / pxNow).toLong()
                val tapped = if (down.position.y >= laneTop) linesNow.firstOrNull { at >= it.fromMs && at < it.toMs } else null
                if (tapped != null) line(tapped.id) else if (down.position.y >= RULER.toPx()) seek(at.coerceIn(0, keptNow))
            }
        }) {
            val now = t()
            val mid = size.width / 2
            val px = pxPerMs
            fun x(ms: Long) = mid + (ms - now) * px
            val waveTop = RULER.toPx(); val waveH = WAVE.toPx()
            val laneTop = waveTop + waveH + GAP.toPx(); val lane = laneH.toPx()
            // the ruler: a time every so often, far enough apart to read
            val step = listOf(1_000L, 2_000L, 5_000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L).firstOrNull { it * px >= 56 * dp } ?: 600_000L
            var at = ((now - (mid / px).toLong()) / step).coerceAtLeast(0) * step
            while (at <= kept && x(at) < size.width - 96 * dp) {
                if (at > 0) {
                    val m = measurer.measure(if (at < 60_000) "${at / 1000}s" else editorLength(at), ruler)
                    drawText(m, topLeft = Offset(x(at) - m.size.width / 2, (waveTop - m.size.height) / 2))
                }
                at += step
            }
            // the sound, where the clip is
            val a = maxOf(0f, x(0)); val z = minOf(size.width, x(kept))
            if (z > a) drawRect(CaptionColors.wave, Offset(a, waveTop), Size(z - a, waveH))
            val mine = lines.firstOrNull { it.id == chosen }
            if (mine != null) drawRect(CaptionColors.mint.copy(alpha = 0.14f), Offset(x(mine.fromMs), waveTop), Size((mine.toMs - mine.fromMs) * px, waveH))
            val measure = barMeasure(dp)
            // bars on their own grid of time, so they stay as they are while it slides
            val each = (measure.pitch / px).toDouble().coerceAtLeast(1.0)
            var k = kotlin.math.floor((now - mid / px) / each).toLong().coerceAtLeast(0)
            while (true) {
                val t0 = (k * each).toLong(); val bx = x(t0)
                if (bx > size.width || t0 >= kept) break
                var v = 0f
                for (i in (t0 / 10).toInt()..maxOf((t0 / 10).toInt(), (((k + 1) * each).toLong() / 10).toInt() - 1)) v = maxOf(v, peaks.getOrElse(i) { 0f })
                soundBar(bx.roundToInt().toFloat(), waveTop + waveH / 2, (waveH - 16 * dp) * (0.05f + 0.95f * (v / scale).coerceIn(0f, 1f)), measure.width, T.primary)
                k++
            }
            // where each caption begins and ends, down to its block
            val dash = PathEffect.dashPathEffect(floatArrayOf(4 * dp, 4 * dp))
            val view = lines.filter { x(it.toMs) > -8 * dp && x(it.fromMs) < size.width + 8 * dp }
            val all = CaptionEdits.guides(view, chosen, px, 6 * dp)
            for (g in all) {
                val gx = x(g.ms)
                if (g.chosen) drawLine(CaptionColors.mint, Offset(gx, waveTop), Offset(gx, laneTop), 1.5f * dp)
                else drawLine(Color.White.copy(alpha = 0.35f), Offset(gx, waveTop), Offset(gx, laneTop), 1 * dp, pathEffect = dash)
            }
            for (l in view) {
                val on = l.id == chosen
                val la = x(l.fromMs) + 1 * dp; val lz = x(l.toMs) - 1 * dp
                val w = (lz - la).coerceAtLeast(2 * dp)
                drawRoundRect(if (on) CaptionColors.mint else CaptionColors.block, Offset(la, laneTop), Size(w, lane), CornerRadius(8 * dp))
                val room = (w - 16 * dp).toInt()
                val words = if (room <= 0) "" else fitted.getOrPut(l.text to room) { fitWords(l.text, room) { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width }.orEmpty() }
                if (words.isNotEmpty()) {
                    val m = measurer.measure(words, style.copy(color = if (on) CaptionColors.onMint else CaptionColors.onBlock), maxLines = 1, softWrap = false)
                    drawText(m, topLeft = Offset(la + 8 * dp, laneTop + (lane - m.size.height) / 2))
                }
            }
            if (handles && mine != null) for (hx in listOf(x(mine.fromMs), x(mine.toMs))) {
                drawRoundRect(T.primary, Offset(hx - 9 * dp, laneTop - 4 * dp), Size(18 * dp, lane + 8 * dp), CornerRadius(9 * dp))
                drawRoundRect(Color.White, Offset(hx - 7 * dp, laneTop - 2 * dp), Size(14 * dp, lane + 4 * dp), CornerRadius(7 * dp))
            }
            // the playhead: fixed in the middle
            drawLine(Color.White, Offset(mid, waveTop - 6 * dp), Offset(mid, size.height), 2 * dp)
            drawCircle(Color.White, 6 * dp, Offset(mid, waveTop - 6 * dp))
        }
        Row(Modifier.align(Alignment.TopEnd).background(T.ground)) {
            EditorIconButton(Icons.Outlined.ZoomOut, "Zoom out") { onZoom(1 / 1.5f) }
            EditorIconButton(Icons.Outlined.ZoomIn, "Zoom in") { onZoom(1.5f) }
        }
    }
}
