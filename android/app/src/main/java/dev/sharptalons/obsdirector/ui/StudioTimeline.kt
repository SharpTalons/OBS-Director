package dev.sharptalons.obsdirector.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.outlined.Subtitles
import dev.sharptalons.obsdirector.core.CaptionLine
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LocalMovies
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.sharptalons.obsdirector.core.Cuts
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.StudioLayerKind
import dev.sharptalons.obsdirector.core.StudioProject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The timeline's measures: the ruler row, the gutter of layer icons, each lane's height. */
internal object TimelineMetrics {
    /** the ruler row; its zoom keys are 44 dp */
    val RULER = 44.dp
    val GUTTER = 44.dp
    val GAP = 6.dp
    /** a chosen block's handles: drawn 14 dp, touched 44 dp */
    val HANDLE = 14.dp
    val HANDLE_TOUCH = 44.dp
    /** ends snap to the playhead, other ends, the start and the end within this */
    val SNAP = 8.dp
    /** an empty lane's Add tile: what is drawn, and what a finger can hit */
    val ADD_SHOWN = 36.dp
    val ADD_TOUCH = 48.dp
    /** the zoom a timeline opens at, and its limits */
    val PER_SECOND = 12.dp
    val MOST_PER_SECOND = 300.dp

    fun laneHeight(kind: StudioLayerKind): Dp = when (kind) {
        StudioLayerKind.WORDS -> 30.dp
        StudioLayerKind.PHOTOS -> 52.dp
        StudioLayerKind.VIDEO -> 52.dp
        StudioLayerKind.VIDEO_SOUND -> 44.dp
        StudioLayerKind.MUSIC -> 36.dp
        StudioLayerKind.CAPTIONS -> 30.dp
    }
}

/** One block on a lane: what choosing it chooses, and its time. */
private data class TBlock(val pick: Pick, val from: Long, val to: Long)

/** What a finger came down on. */
private sealed interface THit {
    data class Handle(val pick: Pick, val start: Boolean) : THit
    data class Body(val pick: Pick) : THit
    data class Add(val kind: StudioLayerKind) : THit
    data object Empty : THit
}

/** The timeline as it is drawn now, to find what a finger is on: times to x, the lanes' places, the blocks. */
private class TModel(
    val p: StudioProject, val widthPx: Float, val t: Long, val px: Float, val rulerPx: Float, val gutterPx: Float, val scroll: Float,
    val lanes: List<Triple<StudioLayerKind, Float, Float>>, val chosen: Pick?, val dp: Float, val captions: List<CaptionLine> = emptyList(),
) {
    val video = p.kind == StudioProject.VIDEO
    val total = Cuts.total(p.parts)
    val shotLengths: List<Long> = StudioExport.durations(total, p.shots.map { it.weight })
    fun x(ms: Long) = widthPx / 2 + (ms - t) * px

    fun blocks(kind: StudioLayerKind): List<TBlock> = when (kind) {
        StudioLayerKind.WORDS -> p.words.map { TBlock(Pick.Words(it.id), it.fromMs, it.toMs) }
        StudioLayerKind.PHOTOS -> if (video) p.photos.map { TBlock(Pick.Photo(it.id), it.fromMs, it.toMs) }
            else { var at = 0L; shotLengths.mapIndexed { i, d -> TBlock(Pick.Shot(i), at, at + d).also { at += d } } }
        StudioLayerKind.VIDEO -> if (video) partBlocks() else emptyList()
        StudioLayerKind.VIDEO_SOUND -> partBlocks()
        StudioLayerKind.MUSIC -> p.music?.let { listOf(TBlock(Pick.Music, 0, minOf(total, (it.lengthMs - it.startMs).coerceAtLeast(0)))) }.orEmpty()
        // read only here: the lines are changed on their own page
        StudioLayerKind.CAPTIONS -> captions.map { TBlock(Pick.Captions, it.fromMs, it.toMs) }
    }

    private fun partBlocks(): List<TBlock> { var at = 0L; return p.parts.mapIndexed { i, q -> TBlock(Pick.Part(i), at, at + q.lengthMs).also { at += q.lengthMs } } }

    /** the lane at [y] (the timeline's own y) */
    fun laneAt(y: Float): StudioLayerKind? {
        val cy = y - rulerPx + scroll
        return lanes.firstOrNull { (_, top, h) -> cy >= top - 3 * dp && cy < top + h + 3 * dp }?.first
    }

    /** where an empty lane's "Add" tile is, in x */
    fun addTile(): Pair<Float, Float> { val a = maxOf(gutterPx + 6 * dp, x(0)); return a to a + 150 * dp }

    fun canHandle(b: TBlock, start: Boolean): Boolean = when (val k = b.pick) {
        is Pick.Shot -> if (start) k.index > 0 else k.index < p.shots.lastIndex
        Pick.Music, Pick.Captions -> false
        else -> true
    }

    fun hit(pos: Offset): THit {
        if (pos.x < gutterPx || pos.y < rulerPx) return THit.Empty
        val kind = laneAt(pos.y) ?: return THit.Empty
        val list = blocks(kind)
        if (list.isEmpty()) {
            val (a, b) = addTile()
            val addable = kind == StudioLayerKind.WORDS || kind == StudioLayerKind.PHOTOS || kind == StudioLayerKind.MUSIC
            return if (addable && pos.x in a..b) THit.Add(kind) else THit.Empty
        }
        // the chosen block's handles first, the nearer end when both are in reach
        val mine = list.firstOrNull { it.pick == chosen }
        if (mine != null) {
            val reach = TimelineMetrics.HANDLE_TOUCH.value * dp / 2
            val ds = abs(pos.x - x(mine.from)); val de = abs(pos.x - x(mine.to))
            val s = canHandle(mine, true) && ds <= reach; val e = canHandle(mine, false) && de <= reach
            if (s && (!e || ds < de)) return THit.Handle(mine.pick, true)
            if (e) return THit.Handle(mine.pick, false)
        }
        val on = list.lastOrNull { pos.x >= x(it.from) - 2 * dp && pos.x <= maxOf(x(it.to), x(it.from) + 8 * dp) + 2 * dp }
        return if (on != null) THit.Body(on.pick) else THit.Empty
    }

    /** every end something can snap to, but those of [except] */
    fun snaps(except: Pick?): List<Long> {
        val out = arrayListOf(t, 0L, total)
        for ((k, _, _) in lanes) for (b in blocks(k)) if (b.pick != except) { out += b.from; out += b.to }
        return out
    }
}

/**
 * The timeline: the ruler with zoom keys, then the lanes (words, photos, video, the clip's sound, music) sliding under a fixed
 * playhead in the middle, with a gutter of layer icons on the left. Drag anywhere to move through it (it flings), pinch anywhere
 * to zoom; tap a block to choose it, tap it again or empty space to let go. A chosen block's handles change its ends, chosen words
 * and photos over the video move by dragging them, a photo of a sound project is moved by holding it. Every gesture is one undo
 * step. One gesture handler for the whole area, keyed once, reading the current state: a drag never restarts on the way.
 */
@Composable
internal fun StudioTimeline(ed: StudioEditor, ui: StudioUi, side: StudioSide, peaks: FloatArray, musicPeaks: FloatArray, bitmaps: Map<String, ImageBitmap>,
                            frames: Map<String, List<Pair<Long, ImageBitmap>>>, modifier: Modifier,
                            onAddWords: () -> Unit, onAddPhotos: () -> Unit, onAddMusic: () -> Unit, lost: List<LongRange> = emptyList(),
                            captions: List<CaptionLine> = emptyList()) {
    val density = LocalDensity.current
    val dp = density.density
    val p = ed.project
    val video = p.kind == StudioProject.VIDEO
    val total = Cuts.total(p.parts).coerceAtLeast(1)
    val scope = rememberCoroutineScope()
    var scroll by remember { mutableFloatStateOf(0f) }
    var lift by remember { mutableStateOf<Pair<Int, Float>?>(null) }
    var fling by remember { mutableStateOf<Job?>(null) }
    BoxWithConstraints(modifier.background(T.ground).clipToBounds()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val rulerPx = TimelineMetrics.RULER.value * dp
        val gutterPx = TimelineMetrics.GUTTER.value * dp
        val minPx = (widthPx / 2f) / total
        val maxPx = TimelineMetrics.MOST_PER_SECOND.value * dp / 1000f
        if (ui.pxPerMs <= 0f) ui.pxPerMs = (TimelineMetrics.PER_SECOND.value * dp / 1000f).coerceIn(minOf(minPx, maxPx), maxPx)
        val px = ui.pxPerMs.coerceIn(minOf(minPx, maxPx), maxPx)
        // each lane's top and height, in the scrolled content
        val placed = studioLanes(p, captions.isNotEmpty())
        val lanes = placed.map { Triple(it.kind, it.top.value * dp, it.height.value * dp) }
        val contentH = lanesEnd(placed).value * dp
        val maxScroll = (contentH - (heightPx - rulerPx)).coerceAtLeast(0f)
        if (scroll > maxScroll) scroll = maxScroll
        val model = TModel(p, widthPx, ui.t, px, rulerPx, gutterPx, scroll, lanes, ui.chosen, dp, captions)
        val now by rememberUpdatedState(model)
        val sideNow by rememberUpdatedState(side)
        val adds by rememberUpdatedState(Triple(onAddWords, onAddPhotos, onAddMusic))
        val maxScrollNow by rememberUpdatedState(maxScroll)
        val zoomRange by rememberUpdatedState(minOf(minPx, maxPx)..maxPx)

        Box(Modifier.fillMaxSize()
            .semantics {
                contentDescription = "Timeline"
                stateDescription = "${shortTime(ui.t)} of ${shortTime(total)}"
                customActions = listOf(
                    CustomAccessibilityAction("Back one second") { ui.seek((ui.t - 1000).coerceAtLeast(0)); true },
                    CustomAccessibilityAction("On one second") { ui.seek((ui.t + 1000).coerceAtMost(Cuts.total(ed.project.parts))); true },
                )
            }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    fling?.cancel()
                    val m = now
                    val hit = m.hit(down.position)
                    val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                    // 0: not yet known, 1: moving through, 2: changing a block, 3: zooming, 4: moving a photo of a sound project
                    var mode = 0
                    var vertical = false
                    val t0 = ui.t
                    val scroll0 = scroll
                    var base: StudioProject? = null
                    var snapped: Long? = null
                    var spread = 0f
                    val holdShot = (hit as? THit.Body)?.pick as? Pick.Shot
                    val holdUntil = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                    while (true) {
                        val event = if (mode == 0 && holdShot != null) {
                            val left = holdUntil - (currentEvent.changes.firstOrNull()?.uptimeMillis ?: down.uptimeMillis)
                            withTimeoutOrNull(left.coerceAtLeast(1)) { awaitPointerEvent() }
                        } else awaitPointerEvent()
                        if (event == null) {
                            // held still on a photo: it lifts, to be moved
                            mode = 4; lift = holdShot!!.index to 0f; ui.choose(holdShot); Feedback.detent(); continue
                        }
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            // the lift counts too: a finger that stopped before lifting doesn't fling
                            event.changes.firstOrNull { it.id == down.id }?.let { tracker.addPosition(it.uptimeMillis, it.position) }
                            break
                        }
                        if (pressed.size >= 2 && mode != 2 && mode != 4) {
                            val d = hypot(pressed[0].position.x - pressed[1].position.x, pressed[0].position.y - pressed[1].position.y)
                            if (mode != 3) { mode = 3; spread = d }
                            else if (spread > 0f && d > 0f) { ui.pxPerMs = (ui.pxPerMs * d / spread).coerceIn(zoomRange); spread = d }
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        if (mode == 3) { event.changes.forEach { it.consume() }; continue }
                        val c = event.changes.firstOrNull { it.id == down.id } ?: pressed.first()
                        tracker.addPosition(c.uptimeMillis, c.position)
                        val moved = c.position - down.position
                        if (mode == 0 && moved.getDistance() > slop) {
                            val q = now
                            val movable = hit is THit.Handle || (hit is THit.Body && hit.pick == q.chosen && (hit.pick is Pick.Words || hit.pick is Pick.Photo))
                            if (movable) { mode = 2; ui.pause(); ed.begin(); base = ed.project }
                            else { mode = 1; vertical = abs(moved.y) > abs(moved.x) * 1.2f && maxScrollNow > 0f; ui.pause() }
                        }
                        when (mode) {
                            1 -> if (vertical) scroll = (scroll0 - moved.y).coerceIn(0f, maxScrollNow)
                                 else ui.seek((t0 - moved.x / now.px).toLong().coerceIn(0, now.total))
                            2 -> {
                                val b = base!!
                                val q = now
                                val target = hit
                                val res = dragBlock(ed, ui, sideNow, b, q, target, moved.x / q.px, t0)
                                if (res != snapped) { if (res != null) Feedback.mark(); snapped = res }
                            }
                            4 -> lift = holdShot!!.index to moved.x
                        }
                        if (mode != 0) c.consume()
                    }
                    when (mode) {
                        0 -> if (hit is THit.Body && hit.pick == Pick.Captions) {
                            // a tap on a line: the Captions tab, with the playhead at that line
                            val q = now
                            val at = ui.t + ((down.position.x - q.widthPx / 2) / q.px).toLong()
                            ui.tab = StudioCat.CAPTIONS; ui.choose(null)
                            q.captions.lastOrNull { at >= it.fromMs - (4 * dp / q.px).toLong() }?.let { ui.seek(it.fromMs) }
                        } else when (hit) {
                            is THit.Body -> {
                                val again = now.chosen == hit.pick
                                ui.choose(if (again) null else hit.pick)
                                // the playhead goes into what was chosen, so the picture shows it and Split works there
                                if (!again && hit.pick != Pick.Music) chosenSpanOf(now, hit.pick)?.let { (a, z) -> if (ui.t < a || ui.t >= z) ui.seek(a) }
                            }
                            is THit.Add -> when (hit.kind) { StudioLayerKind.WORDS -> adds.first(); StudioLayerKind.PHOTOS -> adds.second(); else -> adds.third() }
                            is THit.Handle -> {}
                            THit.Empty -> { ui.choose(null) }
                        }
                        1 -> if (!vertical) {
                            val v = tracker.calculateVelocity().x
                            if (abs(v) > 400f) {
                                val start = ui.t; val k = now.px
                                fling = scope.launch {
                                    AnimationState(0f, -v / k).animateDecay(exponentialDecay()) { ui.seek((start + value).toLong().coerceIn(0, now.total)) }
                                }
                            }
                        }
                        2 -> ed.commit()
                        4 -> {
                            val (i, dx) = lift ?: (0 to 0f)
                            lift = null
                            val q = now
                            val centre = q.blocks(StudioLayerKind.PHOTOS).getOrNull(i)?.let { (it.from + it.to) / 2 + (dx / q.px).toLong() } ?: 0L
                            val to = q.blocks(StudioLayerKind.PHOTOS).count { b -> b.pick != Pick.Shot(i) && (b.from + b.to) / 2 < centre }
                            if (to != i) { moveShot(ed, i, to); ui.choose(Pick.Shot(to)) }
                        }
                    }
                }
            }) {
            // the lanes, scrolled up and down under the ruler
            Box(Modifier.fillMaxSize().padding(top = TimelineMetrics.RULER).clipToBounds()) {
                Box(Modifier.fillMaxWidth().height(with(density) { contentH.toDp() }).offset { IntOffset(0, -scroll.roundToInt()) }) {
                    for ((kind, top, h) in lanes) {
                        val topDp = with(density) { top.toDp() }; val hDp = with(density) { h.toDp() }
                        Box(Modifier.fillMaxWidth().offset(y = topDp).height(hDp)) {
                            Lane(kind, model, side, peaks, musicPeaks, bitmaps, frames, lift, ui)
                            // Track subject: where nobody is found, a thin amber line along the top of the video
                            if (kind == StudioLayerKind.VIDEO && lost.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
                                for (l in lost) {
                                    val a = model.x(l.first); val z = model.x(l.last)
                                    if (z > 0 && a < size.width) drawRect(T.warning, Offset(a, 0f), Size(z - a, 3.dp.toPx()))
                                }
                            }
                        }
                    }
                    // a chosen part: one outline over the video and its sound, which are cut together
                    (ui.chosen as? Pick.Part)?.let { pick ->
                        val b = model.blocks(StudioLayerKind.VIDEO_SOUND).firstOrNull { it.pick == pick } ?: return@let
                        val rows = lanes.filter { it.first == StudioLayerKind.VIDEO_SOUND || (video && it.first == StudioLayerKind.VIDEO) }
                        if (rows.isEmpty()) return@let
                        val a = rows.minOf { it.second }; val z = rows.maxOf { it.second + it.third }
                        Chosen(model.x(b.from), model.x(b.to), a, z - a, start = true, end = true)
                    }
                    // cutting out: the stretch between the mark and the line, hatched red, with its length
                    ui.cutMark?.let { mark ->
                        val rows = lanes.filter { it.first == StudioLayerKind.VIDEO_SOUND || (video && it.first == StudioLayerKind.VIDEO) }
                        if (rows.isEmpty()) return@let
                        val a = rows.minOf { it.second }; val z = rows.maxOf { it.second + it.third }
                        val x0 = model.x(minOf(mark, ui.t)); val x1 = model.x(maxOf(mark, ui.t))
                        Hatched(x0, x1, a, z - a, tenths(abs(ui.t - mark)))
                    }
                }
            }
            Ruler(model, total, onZoom = { f -> ui.pxPerMs = (ui.pxPerMs * f).coerceIn(zoomRange) })
            // the gutter: one icon per layer, solid, over the lanes sliding under it
            Box(Modifier.width(TimelineMetrics.GUTTER).fillMaxHeight().background(T.ground).zIndex(2f)) {
                Box(Modifier.fillMaxSize().padding(top = TimelineMetrics.RULER).clipToBounds()) {
                    Box(Modifier.offset { IntOffset(0, -scroll.roundToInt()) }) {
                        for ((kind, top, h) in lanes) {
                            Box(Modifier.offset(y = with(density) { top.toDp() }).size(TimelineMetrics.GUTTER, with(density) { maxOf(h, 44f * dp).toDp() }).padding(vertical = 0.dp),
                                contentAlignment = Alignment.Center) {
                                LayerIcon(kind, ui, ed)
                            }
                        }
                    }
                }
                Box(Modifier.align(Alignment.TopEnd).width(1.dp).fillMaxHeight().background(T.border))
            }
            // the playhead: fixed in the middle of the whole width
            val mid = with(density) { (widthPx / 2).toDp() }
            Box(Modifier.offset(x = mid - 1.dp, y = TimelineMetrics.RULER - 6.dp).width(2.dp).fillMaxHeight().background(Color.White).zIndex(3f))
            Box(Modifier.offset(x = mid - 6.dp, y = TimelineMetrics.RULER - 12.dp).size(12.dp).clip(CircleShape).background(Color.White).zIndex(3f))
            // the chosen block's length, in a bubble at its end
            chosenSpan(model)?.let { (a, b) ->
                // clear of the zoom keys at the ruler's right end
                val xb = model.x(b).coerceIn(gutterPx + 40 * dp, widthPx - 130 * dp)
                Text(tenths(b - a), style = Type.body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = T.inverseOnSurface), maxLines = 1,
                    modifier = Modifier.offset { IntOffset((xb - 34 * dp).roundToInt(), (4 * dp).roundToInt()) }.zIndex(4f)
                        .clip(RoundedCornerShape(12.dp)).background(T.inverseSurface).padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
    }
}

/** The chosen block's time, for its bubble. */
private fun chosenSpan(m: TModel): Pair<Long, Long>? {
    val c = m.chosen ?: return null
    if (c == Pick.Music || c == Pick.Captions) return null
    return chosenSpanOf(m, c)
}

/** The time of the block [c] stands for. */
private fun chosenSpanOf(m: TModel, c: Pick): Pair<Long, Long>? {
    for ((k, _, _) in m.lanes) m.blocks(k).firstOrNull { it.pick == c }?.let { return it.from to it.to }
    return null
}

/**
 * One frame of a drag on a chosen block, worked out afresh from the project as it was when the finger came down ([base]), moved
 * [dms] ms: an end of words or a photo (held 0.3 s long at least), the whole of them, the edge between two photos of a sound
 * project, or a part's start or end (trimmed in its file, back out too, as far as the file or the next part allows; trimming a
 * start keeps what follows still under the finger). Returns the time it snapped to, if any.
 */
private fun dragBlock(ed: StudioEditor, ui: StudioUi, side: StudioSide, base: StudioProject, m: TModel, hit: THit, dms: Float, t0: Long): Long? {
    val total = Cuts.total(base.parts)
    val reach = (TimelineMetrics.SNAP.value * m.dp / m.px).toLong()
    val pick = when (hit) { is THit.Handle -> hit.pick; is THit.Body -> hit.pick; else -> return null }
    val snaps = m.snaps(pick)
    fun snap(v: Long): Pair<Long, Long?> {
        val s = snaps.minByOrNull { abs(it - v) } ?: return v to null
        return if (abs(s - v) <= reach) s to s else v to null
    }
    val d = dms.toLong()
    val startEnd = (hit as? THit.Handle)?.start
    when (pick) {
        is Pick.Words, is Pick.Photo -> {
            val id = if (pick is Pick.Words) pick.id else (pick as Pick.Photo).id
            val (from0, to0) = if (pick is Pick.Words) base.words.first { it.id == id }.let { it.fromMs to it.toMs } else base.photos.first { it.id == id }.let { it.fromMs to it.toMs }
            var from = from0; var to = to0; var at: Long? = null
            when (startEnd) {
                true -> { val (v, s) = snap((from0 + d).coerceIn(0, to0 - Cuts.MIN_BLOCK)); from = v.coerceIn(0, to0 - Cuts.MIN_BLOCK); at = s }
                false -> { val (v, s) = snap((to0 + d).coerceIn(from0 + Cuts.MIN_BLOCK, total)); to = v.coerceIn(from0 + Cuts.MIN_BLOCK, total); at = s }
                null -> {
                    val len = to0 - from0
                    val f = (from0 + d).coerceIn(0, (total - len).coerceAtLeast(0))
                    val (a, sa) = snap(f); val (b, sb) = snap(f + len)
                    from = when { sa != null && (sb == null || abs(a - f) <= abs(b - f - len)) -> a; sb != null -> b - len; else -> f }.coerceIn(0, (total - len).coerceAtLeast(0))
                    to = from + len; at = sa ?: sb
                }
            }
            if (pick is Pick.Words) ed.drag { copy(words = words.map { if (it.id == id) it.copy(fromMs = from, toMs = to) else it }) }
            else ed.drag { copy(photos = photos.map { if (it.id == id) it.copy(fromMs = from, toMs = to) else it }) }
            return at
        }
        is Pick.Shot -> {
            val j = if (startEnd == true) pick.index - 1 else pick.index
            val lengths = StudioExport.durations(total, base.shots.map { it.weight })
            if (j < 0 || j + 1 > lengths.lastIndex) return null
            val edge0 = lengths.take(j + 1).sum()
            val lo = edge0 - lengths[j] + StudioExport.MIN_PHOTO_MS; val hi = edge0 + lengths[j + 1] - StudioExport.MIN_PHOTO_MS
            if (hi < lo) return null
            val (v, s) = snap((edge0 + d).coerceIn(lo, hi))
            val edge = v.coerceIn(lo, hi)
            val now = lengths.toMutableList(); now[j] = lengths[j] + (edge - edge0); now[j + 1] = lengths[j + 1] - (edge - edge0)
            ed.drag { copy(shots = base.shots.mapIndexed { k, sh -> sh.copy(weight = now[k].toFloat()) }) }
            return s
        }
        is Pick.Part -> {
            val i = pick.index
            val part = base.parts.getOrNull(i) ?: return null
            val src = side.sources[part.path]
            val fileStart = src?.fromMs ?: 0L
            val fileLen = src?.let { it.fromMs + it.lengthMs } ?: 0L
            if (startEnd == true) {
                val now = Cuts.trimStart(base.parts, i, part.fromMs + d, fileLen, fileStart)
                ed.drag { base.withParts(now) }
                // what follows stays under the finger: the view moves by as much as the part's start did
                val moved = (now.getOrNull(i)?.fromMs ?: part.fromMs) - part.fromMs
                ui.seek((t0 - moved).coerceIn(0, Cuts.total(now)))
                return null
            }
            if (startEnd == false) {
                val start = Cuts.startOf(base.parts, i)
                val (v, s) = snap(start + part.lengthMs + d)
                val now = Cuts.trimEnd(base.parts, i, part.fromMs + (v - start), fileLen)
                ed.drag { base.withParts(now) }
                return s
            }
            return null
        }
        Pick.Music, Pick.Captions -> return null
    }
}

/** A lane's blocks: words, photos, the video, the clip's sound or the music, or the dashed tile that adds the first. */
@Composable
private fun Lane(kind: StudioLayerKind, m: TModel, side: StudioSide, peaks: FloatArray, musicPeaks: FloatArray, bitmaps: Map<String, ImageBitmap>,
                 frames: Map<String, List<Pair<Long, ImageBitmap>>>, lift: Pair<Int, Float>?, ui: StudioUi) {
    val density = LocalDensity.current
    val p = m.p
    val blocks = m.blocks(kind)
    fun Float.toDpX(): Dp = with(density) { this@toDpX.toDp() }
    val w = m.widthPx
    if (blocks.isEmpty()) {
        val label = when (kind) { StudioLayerKind.WORDS -> "Add words"; StudioLayerKind.PHOTOS -> "Add photos"; StudioLayerKind.MUSIC -> "Add music"; else -> null }
        if (label != null) {
            val (a, z) = m.addTile()
            Dashed(Modifier.offset(x = a.toDpX()).width((z - a).toDpX()).fillMaxHeight().semantics { contentDescription = label; onClick(label) { false } }
                .padding(vertical = (TimelineMetrics.ADD_TOUCH - TimelineMetrics.ADD_SHOWN) / 2)) {
                Row(Modifier.align(Alignment.CenterStart).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Add, null, tint = T.text2, modifier = Modifier.size(18.dp))
                    Text(label, style = Type.body.copy(color = T.text2), maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        return
    }
    when (kind) {
        StudioLayerKind.CAPTIONS -> CaptionLane(m, ui)
        StudioLayerKind.VIDEO_SOUND, StudioLayerKind.VIDEO -> {
            val strip = kind == StudioLayerKind.VIDEO
            val ink = Level.session.ink; val bg = Level.session.bg
            Canvas(Modifier.fillMaxSize()) {
                for ((n, b) in blocks.withIndex()) {
                    val a = m.x(b.from) + 1.dp.toPx(); val z = m.x(b.to) - 1.dp.toPx()
                    if (z < 0 || a > size.width) continue
                    val r = CornerRadius(8.dp.toPx())
                    if (strip) {
                        val part = p.parts[n]
                        val list = frames[part.path].orEmpty()
                        drawRoundRect(if (part.still) T.raised else Level.video.bg, Offset(a, 0f), Size(z - a, size.height), r)
                        if (list.isNotEmpty()) clipRect(maxOf(a, 0f), 0f, minOf(z, size.width), size.height) {
                            val tile = size.height * 16f / 9f
                            // from the first tile in view, laid from the block's start so they stay in place as it scrolls
                            var x = firstInView(a, 0f, tile)
                            while (x < z && x < size.width) {
                                val at = part.fromMs + ((x - a) / m.px).toLong()
                                val f = nearestFrame(list, at) ?: break
                                drawImage(f, dstOffset = IntOffset(x.roundToInt(), 0), dstSize = androidx.compose.ui.unit.IntSize(tile.roundToInt(), size.height.roundToInt()))
                                x += tile
                            }
                        }
                    } else {
                        drawRoundRect(bg, Offset(a, 0f), Size(z - a, size.height), r)
                        bars(peaks, b.from, a, z, m.px, ink, size.height)
                    }
                }
            }
            // the parts as TalkBack and tests find them
            if (!strip) blocks.forEachIndexed { i, b ->
                val a = m.x(b.from); val z = m.x(b.to)
                if (z >= 0 && a <= w) Box(Modifier.offset(x = a.toDpX()).width(maxOf(1f, z - a).toDpX()).fillMaxHeight().semantics {
                    contentDescription = "Part ${i + 1}, ${shortTime(b.from)} to ${shortTime(b.to)}"; selected = ui.chosen == b.pick
                    onClick("Choose") { ui.choose(if (ui.chosen == b.pick) null else b.pick); true }
                })
            }
        }
        StudioLayerKind.MUSIC -> {
            val b = blocks.first()
            val music = p.music!!
            val on = ui.chosen == Pick.Music
            val a = m.x(b.from); val z = m.x(b.to)
            Canvas(Modifier.fillMaxSize()) {
                if (z > 0 && a < size.width) {
                    drawRoundRect(Level.clipSoft.bg, Offset(a, 0f), Size(z - a, size.height), CornerRadius(8.dp.toPx()))
                    bars(musicPeaks, music.startMs + b.from, a, z, m.px, Level.clipSoft.ink, size.height, offsetMs = music.startMs)
                    if (on) drawRoundRect(Color.White, Offset(a, 0f), Size(z - a, size.height), CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx()))
                }
            }
            Box(Modifier.offset(x = a.toDpX()).width(maxOf(1f, z - a).toDpX()).fillMaxHeight().semantics {
                contentDescription = "Music: ${music.name}"; selected = on; onClick("Choose") { ui.choose(if (on) null else Pick.Music); true }
            })
        }
        StudioLayerKind.WORDS -> blocks.forEach { b ->
            val wb = p.words.first { (b.pick as Pick.Words).id == it.id }
            val a = m.x(b.from); val z = maxOf(m.x(b.to), a + 8 * m.dp)
            if (z < 0 || a > w) return@forEach
            val on = ui.chosen == b.pick
            Box(Modifier.offset(x = a.toDpX()).width((z - a).toDpX()).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Level.words.bg)
                .semantics { contentDescription = "${wb.label}: ${wb.text}, ${shortTime(b.from)} to ${shortTime(b.to)}"; selected = on
                    onClick("Choose") { ui.choose(if (on) null else b.pick); true } }) {
                // the words stay readable when the block starts under the gutter
                val under = ((m.gutterPx - a) / m.dp).coerceAtLeast(0f).dp
                Text(wb.text.ifBlank { wb.label }, style = Type.body.copy(fontSize = 13.sp, color = Level.words.ink, fontWeight = FontWeight.SemiBold), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.CenterStart).padding(start = under + if (on) 20.dp else 8.dp, end = if (on) 20.dp else 6.dp))
            }
            if (on) Chosen(a, z, 0f, null, true, true)
        }
        StudioLayerKind.PHOTOS -> blocks.forEachIndexed { n, b ->
            val path = when (val k = b.pick) { is Pick.Shot -> p.shots[k.index].path; is Pick.Photo -> p.photos.first { it.id == k.id }.path; else -> "" }
            val lifted = (b.pick as? Pick.Shot)?.index?.let { it == lift?.first } == true
            val dx = if (lifted) lift!!.second else 0f
            val a = m.x(b.from) + 2 * m.dp + dx; val z = maxOf(m.x(b.to) - 2 * m.dp, a + 8 * m.dp)
            if (z < 0 || a > w) return@forEachIndexed
            val on = ui.chosen == b.pick
            Box(Modifier.offset(x = a.toDpX()).width((z - a).toDpX()).fillMaxHeight().zIndex(if (lifted) 1f else 0f).clip(RoundedCornerShape(8.dp)).background(T.raised)
                .semantics { contentDescription = "Photo ${n + 1}, ${shortTime(b.from)} to ${shortTime(b.to)}"; selected = on
                    onClick("Choose") { ui.choose(if (on) null else b.pick); true } }) {
                bitmaps[path]?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                if (lifted) Box(Modifier.fillMaxSize().border(2.dp, T.primary, RoundedCornerShape(8.dp)))
            }
            if (on && !lifted) Chosen(a, z, 0f, null, m.canHandle(b, true), m.canHandle(b, false))
        }
    }
}

/** Where the first of the tiles [tile] wide laid from [a] on that reaches past [left] starts (tiles before it are out of view). */
internal fun firstInView(a: Float, left: Float, tile: Float): Float =
    if (tile <= 0f || a >= left) a else a + kotlin.math.floor((left - a) / tile) * tile

/** The picture of [list] (in rising time) nearest [at], found by halving; null when there is none. */
internal fun <T> nearestFrame(list: List<Pair<Long, T>>, at: Long): T? {
    if (list.isEmpty()) return null
    var lo = 0; var hi = list.lastIndex
    while (lo < hi) { val mid = (lo + hi) ushr 1; if (list[mid].first < at) lo = mid + 1 else hi = mid }
    // lo is the first at or after [at]; the one before may be nearer
    return if (lo > 0 && at - list[lo - 1].first <= list[lo].first - at) list[lo - 1].second else list[lo].second
}

/** The loudness as bars, 3 dp apart, from [list] (one per 10 ms from [offsetMs]) for the time [fromMs] on, between x [a] and [z]. */
private fun DrawScope.bars(list: FloatArray, fromMs: Long, a: Float, z: Float, px: Float, ink: Color, h: Float, offsetMs: Long = 0) {
    val measure = barMeasure(density, thin = true)
    val pitch = measure.pitch
    val scale = dev.sharptalons.obsdirector.audio.PeaksCache.scale(list).coerceAtLeast(0.02f)
    // the first bar in view, on the block's own pitch, so the bars stay in place as it scrolls
    var x = firstInView(a + 3.dp.toPx(), 0f, pitch)
    val end = minOf(z - 3.dp.toPx(), size.width)
    while (x < end) {
        val t0 = fromMs - offsetMs + ((x - a) / px).toLong(); val t1 = t0 + (pitch / px).toLong()
        var v = 0f
        if (list.isNotEmpty()) for (k in (t0 / 10).toInt()..maxOf((t0 / 10).toInt(), (t1 / 10).toInt())) v = maxOf(v, list.getOrElse(k) { 0f })
        val bh = if (list.isEmpty()) h * 0.18f else (h - 10.dp.toPx()) * (0.08f + 0.92f * (v / scale).coerceIn(0f, 1f))
        soundBar(x.roundToInt().toFloat(), h / 2, bh, measure.width, ink)
        x += pitch
    }
}

/** The captions' blocks with their words, the one being said bright; faint while the project has them off. */
@Composable
private fun CaptionLane(m: TModel, ui: StudioUi) {
    val density = LocalDensity.current
    val on = m.p.captions.on
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 32)
    val words = Type.body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    for (line in m.captions) {
        val a = m.x(line.fromMs); val z = m.x(line.toMs)
        if (z < 0 || a > m.widthPx) continue
        val said = m.t >= line.fromMs && m.t < line.toMs
        Box(Modifier.offset { IntOffset(a.roundToInt(), 0) }.width(with(density) { (z - a - 2 * m.dp).coerceAtLeast(1f).toDp() }).fillMaxHeight()
            .alpha(if (on) 1f else 0.45f).clip(RoundedCornerShape(8.dp)).background(if (said) CaptionColors.mint else CaptionColors.block)
            .semantics { contentDescription = "Caption at ${shortTime(line.fromMs)}: ${line.text}"; onClick("Show") { ui.tab = StudioCat.CAPTIONS; ui.choose(null); ui.seek(line.fromMs); true } }
            .padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
            // whole words only: too narrow for one, the block stands alone
            val room = (z - a - 14 * m.dp).toInt()
            val shown = if (room <= 0) null else remember(line.text, room, words, density.fontScale) {
                fitWords(line.text, room) { measurer.measure(it, words, maxLines = 1, softWrap = false).size.width }
            }
            if (shown != null) Text(shown, style = words.copy(color = if (said) CaptionColors.onMint else CaptionColors.onBlock),
                maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

/** A chosen block's 2 dp white outline and its 14 dp handles at [start] and [end]; [height] null fills the lane. */
@Composable
private fun Chosen(a: Float, z: Float, top: Float, height: Float?, start: Boolean, end: Boolean) {
    val density = LocalDensity.current
    val wDp = with(density) { (z - a).coerceAtLeast(1f).toDp() }
    val m = Modifier.offset { IntOffset(a.roundToInt(), top.roundToInt()) }.width(wDp).let { if (height == null) it.fillMaxHeight() else it.height(with(density) { height.toDp() }) }
    Box(m.zIndex(2f).border(2.dp, Color.White, RoundedCornerShape(8.dp))) {
        if (start) Handle(Modifier.align(Alignment.CenterStart))
        if (end) Handle(Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun Handle(modifier: Modifier) {
    Box(modifier.width(TimelineMetrics.HANDLE).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(Color.White), contentAlignment = Alignment.Center) {
        Box(Modifier.size(2.dp, 14.dp).clip(RoundedCornerShape(1.dp)).background(T.ground))
    }
}

/** Red stripes over what Cut out will take, with its length. */
@Composable
private fun Hatched(x0: Float, x1: Float, top: Float, height: Float, label: String) {
    val density = LocalDensity.current
    Box(Modifier.offset { IntOffset(x0.roundToInt(), top.roundToInt()) }.size(with(density) { (x1 - x0).coerceAtLeast(2f).toDp() }, with(density) { height.toDp() }).zIndex(2f)) {
        Canvas(Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).background(Tints.rec.bg.copy(alpha = 0.55f))) {
            val step = 12.dp.toPx()
            var x = -size.height
            while (x < size.width) { drawLine(Tints.rec.ink.copy(alpha = 0.55f), Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 5.dp.toPx()); x += step }
            drawRoundRect(Tints.rec.ink, style = Stroke(2.dp.toPx()), cornerRadius = CornerRadius(6.dp.toPx()))
        }
        if (x1 - x0 > 40 * density.density) Text(label, style = Type.body.copy(fontWeight = FontWeight.Bold, color = Color.White), modifier = Modifier.align(Alignment.Center))
    }
}

/** A dashed box, for a lane with nothing on it yet. */
@Composable
private fun Dashed(modifier: Modifier, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val line = T.outlineVariant
    Box(modifier.drawBehind {
        drawRoundRect(line, cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
    }, content = content)
}

/** The ruler: a time every so often, far enough apart to read, and the zoom keys at its right end. */
@Composable
private fun Ruler(m: TModel, total: Long, onZoom: (Float) -> Unit) {
    Box(Modifier.fillMaxWidth().height(TimelineMetrics.RULER)) {
        val step = listOf(1_000L, 2_000L, 5_000L, 10_000L, 15_000L, 30_000L, 60_000L, 120_000L, 300_000L, 600_000L, 1_800_000L).firstOrNull { it * m.px >= 52 * m.dp } ?: 3_600_000L
        val first = ((m.t - (m.widthPx / 2) / m.px) / step).toLong().coerceAtLeast(0) * step
        var at = first
        while (at <= total && m.x(at) < m.widthPx) {
            val x = m.x(at)
            if (at > 0 && x > m.gutterPx + 8 * m.dp) Text(if (at < 60_000) "${at / 1000}s" else editorLength(at), style = Type.small.copy(color = T.text2, fontFeatureSettings = "tnum"), maxLines = 1,
                modifier = Modifier.offset { IntOffset((x - 14 * m.dp).roundToInt(), (12 * m.dp).roundToInt()) })
            at += step
        }
        Row(Modifier.align(Alignment.CenterEnd).background(T.ground).zIndex(3f)) {
            EditorIconButton(Icons.Outlined.ZoomOut, "Zoom out") { onZoom(1 / 1.5f) }
            EditorIconButton(Icons.Outlined.ZoomIn, "Zoom in") { onZoom(1.5f) }
        }
    }
}

/** A layer's icon in the gutter: tap it to choose that layer (its tab, or the music). */
@Composable
private fun LayerIcon(kind: StudioLayerKind, ui: StudioUi, ed: StudioEditor) {
    val (icon, name) = when (kind) {
        StudioLayerKind.WORDS -> Icons.Outlined.Title to "Words layer"
        StudioLayerKind.PHOTOS -> Icons.Outlined.Image to "Photos layer"
        StudioLayerKind.VIDEO -> Icons.Outlined.LocalMovies to "Video layer"
        StudioLayerKind.VIDEO_SOUND -> Icons.Outlined.GraphicEq to "Clip sound layer"
        StudioLayerKind.MUSIC -> Icons.Outlined.MusicNote to "Music layer"
        StudioLayerKind.CAPTIONS -> Icons.Outlined.Subtitles to "Captions layer"
    }
    val tab = when (kind) {
        StudioLayerKind.WORDS -> StudioCat.WORDS; StudioLayerKind.PHOTOS -> StudioCat.PICTURE; StudioLayerKind.VIDEO -> StudioCat.TRIM
        StudioLayerKind.VIDEO_SOUND -> StudioCat.TRIM; StudioLayerKind.MUSIC -> StudioCat.SOUND; StudioLayerKind.CAPTIONS -> StudioCat.CAPTIONS
    }
    val on = ui.tab == tab && ui.chosen == null
    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) {
        ui.tab = tab; ui.cutMark = null
        ui.choose(if (kind == StudioLayerKind.MUSIC && ed.project.music != null) Pick.Music else null)
    }.semantics { contentDescription = name; selected = on }, contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (on) T.primary else T.text2, modifier = Modifier.size(24.dp))
    }
}
