package dev.sharptalons.obsdirector.ui

import androidx.compose.animation.core.AnimationState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Arrangement
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.Languages
import dev.sharptalons.obsdirector.core.Layers
import androidx.compose.ui.semantics.role
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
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

/** The timeline's measures: the ruler row and each lane's least height. */
internal object TimelineMetrics {
    /** the ruler row; its zoom keys are 44 dp */
    val RULER = 44.dp
    /** a chosen block's handles: drawn 14 dp, touched 44 dp */
    val HANDLE = 14.dp
    val HANDLE_TOUCH = 44.dp
    /** ends snap to the playhead, other ends, the start and the end within this */
    val SNAP = 8.dp
    /** an empty lane's Add tile: what is drawn, and what a finger can hit */
    val ADD_SHOWN = 36.dp
    val ADD_TOUCH = 40.dp
    /** the zoom a timeline opens at, and its limits */
    val PER_SECOND = 12.dp
    val MOST_PER_SECOND = 300.dp

    fun laneHeight(kind: StudioLayerKind): Dp = when (kind) {
        StudioLayerKind.VIDEO -> 48.dp
        else -> 40.dp
    }
}

/** One block on a lane: what choosing it chooses, and its time. */
private data class TBlock(val pick: Pick, val from: Long, val to: Long, val path: String = "", val fileMs: Long = 0)

/** A row as it is drawn now, in px. */
private class TRow(val row: StudioLane, val top: Float, val h: Float)

/** What a finger came down on. */
private sealed interface THit {
    data class Handle(val pick: Pick, val start: Boolean) : THit
    data class Body(val pick: Pick, val on: StudioLayerKind) : THit
    data class Add(val kind: StudioLayerKind) : THit
    data object Empty : THit
    /** the ruler or the heads: their own keys see to a tap there */
    data object Outside : THit
}

/** The timeline as it is drawn now, to find what a finger is on: times to x, the lanes' places, the blocks. */
private class TModel(
    val p: StudioProject, val widthPx: Float, val t: Long, val px: Float, val rulerPx: Float, val gutterPx: Float, val scroll: Float,
    val lanes: List<TRow>, val chosen: Pick?, val dp: Float, val captions: List<CaptionLine> = emptyList(),
) {
    val video = p.kind == StudioProject.VIDEO
    val total = Cuts.total(p.parts)
    val shotLengths: List<Long> = StudioExport.durations(total, p.shots.map { it.weight })
    /** where the playhead is: the middle of what the heads leave */
    val mid = (widthPx + gutterPx) / 2
    fun x(ms: Long) = mid + (ms - t) * px

    /** The source each caption line is of, and whether the line [b] stands for moves with its sound: neither is unlinked. */
    fun travels(ui: StudioUi, b: TBlock): Boolean {
        val id = (b.pick as? Pick.Line)?.id ?: return false
        val src = ui.captionSources[id] ?: return false
        return follows(src, Layers.langOf(id)) && !Layers.unlinked(p, src)
    }

    /** A second language follows the first captions, so it stays when either was unlinked. */
    private fun follows(src: String, lang: String) = !Layers.captionsUnlinked(p, src, lang) && !Layers.captionsUnlinked(p, src)

    /**
     * The blocks to outline: what travels with a video being moved, or the partners of what was chosen (a video's sound and
     * captions, a sound's captions, a line's sound and video).
     */
    fun together(ui: StudioUi): List<Pair<TRow, TBlock>> {
        val out = ArrayList<Pair<TRow, TBlock>>()
        fun take(want: (TRow, TBlock) -> Boolean) { for (l in lanes) for (b in blocks(l)) if (want(l, b)) out += l to b }
        fun within(b: TBlock, a: Long, z: Long) = (b.from + b.to) / 2 in a until z
        val moving = ui.moving?.takeIf { it.last < p.parts.size }
        if (moving != null) {
            val a = Cuts.startOf(p.parts, moving.first); val z = a + moving.sumOf { p.parts[it].lengthMs }
            take { l, b ->
                when (l.row.kind) {
                    StudioLayerKind.VIDEO, StudioLayerKind.VIDEO_SOUND -> (b.pick as? Pick.Part)?.index in moving
                    StudioLayerKind.CAPTIONS -> within(b, a, z) && travels(ui, b)
                    StudioLayerKind.WORDS -> within(b, a, z)
                    StudioLayerKind.PHOTOS -> video && within(b, a, z)
                    else -> false
                }
            }
            return out
        }
        when (val c = chosen) {
            is Pick.Part -> {
                val src = p.parts.getOrNull(c.index)?.src ?: return out
                val a = Cuts.startOf(p.parts, c.index); val z = a + p.parts[c.index].lengthMs
                take { l, b -> l.row.kind == StudioLayerKind.CAPTIONS && within(b, a, z) && ui.captionSources[(b.pick as Pick.Line).id] == src && travels(ui, b) }
            }
            is Pick.Sound -> {
                val s = p.freed.firstOrNull { it.id == c.id } ?: return out
                take { l, b -> l.row.kind == StudioLayerKind.CAPTIONS && within(b, s.atMs, s.atMs + s.lengthMs) && ui.captionSources[(b.pick as Pick.Line).id] == s.src && follows(s.src, Layers.laneLang(l.row.key)) }
            }
            is Pick.Line -> {
                val src = ui.captionSources[c.id] ?: return out
                if (!follows(src, Layers.langOf(c.id))) return out
                val line = captions.firstOrNull { it.id == c.id } ?: return out
                val middle = (line.fromMs + line.toMs) / 2
                // the sound saying it, and the video over that sound when they are linked
                val sound = lanes.filter { it.row.kind == StudioLayerKind.VIDEO_SOUND && it.row.key == src }
                    .flatMap { l -> blocks(l).map { l to it } }.firstOrNull { middle in it.second.from until it.second.to } ?: return out
                out += sound
                (sound.second.pick as? Pick.Part)?.let { part -> take { l, b -> l.row.kind == StudioLayerKind.VIDEO && b.pick == part } }
            }
            else -> {}
        }
        return out
    }

    fun blocks(lane: TRow): List<TBlock> = blocks(lane.row.kind, lane.row.key)

    fun blocks(kind: StudioLayerKind, key: String = ""): List<TBlock> = when (kind) {
        StudioLayerKind.WORDS -> p.words.map { TBlock(Pick.Words(it.id), it.fromMs, it.toMs) }
        StudioLayerKind.PHOTOS -> if (video) p.photos.map { TBlock(Pick.Photo(it.id), it.fromMs, it.toMs) }
            else { var at = 0L; shotLengths.mapIndexed { i, d -> TBlock(Pick.Shot(i), at, at + d).also { at += d } } }
        StudioLayerKind.VIDEO -> if (video) partBlocks() else emptyList()
        // where the source's sound lies: under its picture (chosen with it), or where it was put
        StudioLayerKind.VIDEO_SOUND -> Layers.soundPlaces(p, key).map {
            TBlock(if (it.id.isEmpty()) Pick.Part(Cuts.at(p.parts, it.atMs).first) else Pick.Sound(it.id), it.atMs, it.atMs + it.lengthMs, it.path, it.fromMs)
        }
        StudioLayerKind.MUSIC -> p.music?.let { listOf(TBlock(Pick.Music, 0, minOf(total, (it.lengthMs - it.startMs).coerceAtLeast(0)))) }.orEmpty()
        // the lines' words are changed on their own page; unlinked ones are moved here
        StudioLayerKind.CAPTIONS -> captions.filter { Layers.langOf(it.id) == Layers.laneLang(key) }.map { TBlock(Pick.Line(it.id), it.fromMs, it.toMs) }
    }

    private fun partBlocks(): List<TBlock> { var at = 0L; return p.parts.mapIndexed { i, q -> TBlock(Pick.Part(i), at, at + q.lengthMs).also { at += q.lengthMs } } }

    /** the lane at [y] (the timeline's own y) */
    fun laneAt(y: Float): TRow? {
        val cy = y - rulerPx + scroll
        return lanes.firstOrNull { cy >= it.top - 2 * dp && cy < it.top + it.h + 2 * dp }
            // a thin hint row is touched further, over the gap round it
            ?: lanes.firstOrNull { it.row.hint && cy >= it.top - 8 * dp && cy < it.top + it.h + 8 * dp }
    }

    /** where an empty lane's "Add" tile is, in x */
    fun addTile(): Pair<Float, Float> { val a = maxOf(gutterPx + 6 * dp, x(0)); return a to a + 150 * dp }

    fun canHandle(b: TBlock, start: Boolean): Boolean = when (val k = b.pick) {
        is Pick.Shot -> if (start) k.index > 0 else k.index < p.shots.lastIndex
        Pick.Music, Pick.Captions, is Pick.Line -> false
        else -> true
    }

    fun hit(pos: Offset): THit {
        if (pos.x < gutterPx || pos.y < rulerPx) return THit.Outside
        val lane = laneAt(pos.y) ?: return THit.Empty
        val kind = lane.row.kind
        val list = blocks(lane)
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
        return if (on != null) THit.Body(on.pick, kind) else THit.Empty
    }

    /** every end something can snap to, but those of [except] */
    fun snaps(except: Pick?): List<Long> {
        val out = arrayListOf(t, 0L, total)
        for (l in lanes) for (b in blocks(l)) if (b.pick != except) { out += b.from; out += b.to }
        return out
    }
}

/**
 * The timeline: the ruler with zoom keys, then the lanes (words, photos, video, the clip's sound, music) sliding under a fixed
 * playhead in the middle, with the lanes' heads on the left. Drag anywhere to move through it (it flings), pinch anywhere
 * to zoom; tap a block to choose it, tap it again or empty space to let go. A chosen block's handles change its ends, chosen words
 * and photos over the video move by dragging them, a photo of a sound project is moved by holding it. Every gesture is one undo
 * step. One gesture handler for the whole area, keyed once, reading the current state: a drag never restarts on the way.
 */
@Composable
internal fun StudioTimeline(ed: StudioEditor, ui: StudioUi, side: StudioSide, peaks: Map<String, FloatArray>, musicPeaks: FloatArray, bitmaps: Map<String, ImageBitmap>,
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
    var lift by remember { mutableStateOf<Pair<Pick, Float>?>(null) }
    /** the video held and being moved: where it is drawn under the finger, x and width */
    var ghost by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var fling by remember { mutableStateOf<Job?>(null) }
    BoxWithConstraints(modifier.background(T.ground).clipToBounds()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val rulerPx = TimelineMetrics.RULER.value * dp
        val fontScale = density.fontScale
        val gutter = HEAD_WIDTH
        val gutterPx = gutter.value * dp
        val minPx = ((widthPx - gutterPx) / 2f) / total
        val maxPx = TimelineMetrics.MOST_PER_SECOND.value * dp / 1000f
        if (ui.pxPerMs <= 0f) ui.pxPerMs = (TimelineMetrics.PER_SECOND.value * dp / 1000f).coerceIn(minOf(minPx, maxPx), maxPx)
        val px = ui.pxPerMs.coerceIn(minOf(minPx, maxPx), maxPx)
        // each row's top and height, in the scrolled content
        val rows = studioRows(p, captions.any { Layers.langOf(it.id).isEmpty() }, fontScale, ui.languages)
        val placed = rows.map { TRow(it, it.top.value * dp, it.height.value * dp) }
        val lanes = placed
        // the lanes that are hidden or not heard: dim
        val heard = Layers.audioPlan(p).map { it.key }.toSet()
        fun off(row: StudioLane) = if (row.group == LaneGroup.AUDIO) !row.hint && row.key !in heard else row.key in p.hidden
        val contentH = lanesEnd(rows).value * dp
        val maxScroll = (contentH - (heightPx - rulerPx)).coerceAtLeast(0f)
        if (scroll > maxScroll) scroll = maxScroll
        val model = TModel(p, widthPx, ui.t, px, rulerPx, gutterPx, scroll, lanes, ui.chosen, dp, captions)
        // what was just chosen (or whose head was tapped) is brought into view
        LaunchedEffect(ui.chosen, ui.lane, rows, heightPx) {
            val mine = lanes.firstOrNull { l -> l.row.key == ui.lane || ui.chosen != null && model.blocks(l).any { it.pick == ui.chosen } } ?: return@LaunchedEffect
            val room = heightPx - rulerPx
            // a part chosen on either of its two lanes stays where it is when one of them is in view
            if (ui.lane == null && lanes.any { l -> l.top >= scroll && l.top + l.h <= scroll + room && model.blocks(l).any { it.pick == ui.chosen } }) return@LaunchedEffect
            scroll = scroll.coerceIn((mine.top + mine.h - room).coerceAtLeast(0f), maxOf(mine.top, (mine.top + mine.h - room).coerceAtLeast(0f))).coerceIn(0f, maxScroll)
        }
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
                    // 0: not yet known, 1: moving through, 2: changing a block, 3: zooming, 4: moving a photo of a row, 5: moving a video
                    var mode = 0
                    var vertical = false
                    val t0 = ui.t
                    val scroll0 = scroll
                    var base: StudioProject? = null
                    var snapped: Long? = null
                    var spread = 0f
                    val body = hit as? THit.Body
                    // held still: a photo of a sound project's row lifts, or a video is picked up to be moved
                    val holdShot = body?.pick?.takeIf { it is Pick.Shot || it is Pick.Photo && m.p.photos.any { ph -> ph.id == it.id && ph.shot } }
                    val holdPart = (body?.pick as? Pick.Part)?.takeIf { body.on == StudioLayerKind.VIDEO && Layers.places(m.p.parts, held(m, it, ui)).size > 1 }
                    var range = IntRange.EMPTY
                    var finger = down.position.x
                    var place = 0
                    val holdUntil = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                    while (true) {
                        val event = if (mode == 0 && (holdShot != null || holdPart != null)) {
                            val left = holdUntil - (currentEvent.changes.firstOrNull()?.uptimeMillis ?: down.uptimeMillis)
                            withTimeoutOrNull(left.coerceAtLeast(1)) { awaitPointerEvent() }
                        } // near an edge the lanes go on sliding under a video held still there
                        else if (mode == 5) withTimeoutOrNull(16) { awaitPointerEvent() } else awaitPointerEvent()
                        if (event == null && mode == 0) {
                            if (holdShot != null) { mode = 4; lift = holdShot to 0f; ui.choose(holdShot) }
                            else {
                                mode = 5
                                range = held(now, holdPart!!, ui)
                                place = range.first
                                ui.pause(); ui.choose(null); ui.cutMark = null; ui.moving = range
                                ed.begin(); base = ed.project
                            }
                            Feedback.detent(); continue
                        }
                        if (mode == 5) {
                            if (event != null) {
                                val c = event.changes.firstOrNull { it.id == down.id }
                                if (c == null || !c.pressed) { event.changes.forEach { it.consume() }; break }
                                finger = c.position.x
                                event.changes.forEach { it.consume() }
                            }
                            val q = now
                            val near = 40 * q.dp
                            if (finger > q.widthPx - near) ui.seek((ui.t + (8 * q.dp / q.px).toLong()).coerceAtMost(q.total))
                            else if (finger < q.gutterPx + near) ui.seek((ui.t - (8 * q.dp / q.px).toLong()).coerceAtLeast(0))
                            val b = base!!
                            val from = Cuts.startOf(b.parts, range.first)
                            val length = range.sumOf { b.parts[it].lengthMs }
                            // as far as the finger went, and the lanes slid
                            val by = ((finger - down.position.x) / q.px).toLong() + (ui.t - t0)
                            ghost = (finger + (from - t0 - ((down.position.x - q.mid) / q.px).toLong()) * q.px) to length * q.px
                            val to = Layers.placeAt(b.parts, range, from + length / 2 + by)
                            if (to != place) {
                                place = to
                                val moved = Layers.move(b, range, to)
                                ed.drag { copy(parts = moved.parts, words = moved.words, photos = moved.photos) }
                                ui.moving = to until to + (range.last - range.first + 1)
                                Feedback.detent()
                            }
                            continue
                        }
                        if (event == null) continue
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
                            val movable = hit is THit.Handle || (hit is THit.Body && hit.pick == q.chosen && (hit.pick is Pick.Words || hit.pick is Pick.Photo || hit.pick is Pick.Sound ||
                                hit.pick is Pick.Line && ui.captionSources[hit.pick.id]?.let { Layers.captionsUnlinked(q.p, it) } == true))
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
                            4 -> lift = holdShot!! to moved.x
                        }
                        if (mode != 0) c.consume()
                    }
                    when (mode) {
                        0 -> if (hit is THit.Body && hit.pick is Pick.Line) {
                            // a tap on a line: the Captions tab, the line chosen and the playhead at it
                            val again = now.chosen == hit.pick
                            ui.tab = StudioCat.CAPTIONS; ui.choose(if (again) null else hit.pick)
                            now.captions.firstOrNull { it.id == hit.pick.id }?.let { if (!again) ui.seek(it.fromMs) }
                        } else when (hit) {
                            is THit.Body -> {
                                val again = now.chosen == hit.pick
                                ui.choose(if (again) null else hit.pick)
                                // the playhead goes into what was chosen, so the picture shows it and Split works there
                                if (!again && hit.pick != Pick.Music) chosenSpanOf(now, hit.pick)?.let { (a, z) -> if (ui.t < a || ui.t >= z) ui.seek(a) }
                            }
                            is THit.Add -> when (hit.kind) { StudioLayerKind.WORDS -> adds.first(); StudioLayerKind.PHOTOS -> adds.second(); else -> adds.third() }
                            is THit.Handle, THit.Outside -> {}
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
                            val (pick, dx) = lift ?: return@awaitEachGesture
                            lift = null
                            val q = now
                            val all = q.blocks(StudioLayerKind.PHOTOS)
                            // the row: a sound project's shots, or what of them a video project still has
                            val row = if (pick is Pick.Shot) all else Layers.shots(q.p).map { ph -> all.first { it.pick == Pick.Photo(ph.id) } }
                            val i = row.indexOfFirst { it.pick == pick }
                            val centre = row.getOrNull(i)?.let { (it.from + it.to) / 2 + (dx / q.px).toLong() } ?: return@awaitEachGesture
                            val to = row.count { b -> b.pick != pick && (b.from + b.to) / 2 < centre }
                            if (to != i) {
                                if (pick is Pick.Shot) { moveShot(ed, i, to); ui.choose(Pick.Shot(to)) }
                                else ed.edit { Layers.moveShot(this, (pick as Pick.Photo).id, to) }
                            }
                        }
                        5 -> { ghost = null; ed.commit(); ui.seek(ui.t.coerceAtMost(Cuts.total(ed.project.parts))) }
                    }
                }
            }) {
            // the lanes, scrolled up and down under the ruler
            Box(Modifier.fillMaxSize().padding(top = TimelineMetrics.RULER).clipToBounds()) {
                Box(Modifier.fillMaxWidth().height(with(density) { contentH.toDp() }).offset { IntOffset(0, -scroll.roundToInt()) }) {
                    for (l in lanes) {
                        val topDp = with(density) { l.top.toDp() }; val hDp = with(density) { l.h.toDp() }
                        Box(Modifier.fillMaxWidth().offset(y = topDp).height(hDp).alpha(if (off(l.row)) 0.4f else 1f)) {
                            Lane(l, model, side, peaks, musicPeaks, bitmaps, frames, lift, ui, ed)
                            // Track subject: where nobody is found, a thin amber line along the top of the video
                            if (l.row.kind == StudioLayerKind.VIDEO && lost.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
                                for (gap in lost) {
                                    val a = model.x(gap.first); val z = model.x(gap.last)
                                    if (z > 0 && a < size.width) drawRect(T.warning, Offset(a, 0f), Size(z - a, 3.dp.toPx()))
                                }
                            }
                        }
                    }
                    // a chosen part: an outline over its picture and one over its sound, which are cut together
                    (ui.chosen as? Pick.Part)?.let { pick ->
                        for (l in lanes) {
                            if (l.row.kind != StudioLayerKind.VIDEO_SOUND && l.row.kind != StudioLayerKind.VIDEO) continue
                            val b = model.blocks(l).firstOrNull { it.pick == pick } ?: continue
                            Chosen(model.x(b.from), model.x(b.to), l.top, l.h, start = true, end = true)
                        }
                    }
                    GroupLines(rows)
                    // a chosen unlinked sound: its own handles
                    (ui.chosen as? Pick.Sound)?.let { pick ->
                        for (l in lanes) model.blocks(l).firstOrNull { it.pick == pick }?.let { b -> Chosen(model.x(b.from), model.x(b.to), l.top, l.h, start = true, end = true) }
                    }
                    // what goes with what was chosen (its link partners), or with the video being moved
                    for ((l, b) in model.together(ui)) {
                        val a = model.x(b.from); val z = model.x(b.to)
                        if (z > 0 && a < widthPx) Box(Modifier.offset { IntOffset(a.roundToInt(), l.top.roundToInt()) }
                            .size(with(density) { maxOf(z - a, 4f).toDp() }, with(density) { l.h.toDp() }).zIndex(2f).border(2.dp, T.primary, RoundedCornerShape(8.dp)))
                    }
                    ghost?.let { (x, w) ->
                        lanes.firstOrNull { it.row.kind == StudioLayerKind.VIDEO }?.let { l ->
                            Box(Modifier.offset { IntOffset(x.roundToInt(), (l.top - 6 * dp).roundToInt()) }.size(with(density) { w.toDp() }, with(density) { l.h.toDp() }).zIndex(3f)
                                .clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.22f)).border(2.dp, Color.White, RoundedCornerShape(8.dp)))
                        }
                    }
                    // cutting out: the stretch between the mark and the line, hatched red, with its length
                    ui.cutMark?.let { mark ->
                        val cut = lanes.filter { it.row.kind == StudioLayerKind.VIDEO_SOUND || (video && it.row.kind == StudioLayerKind.VIDEO) }
                        if (cut.isEmpty()) return@let
                        val a = cut.minOf { it.top }; val z = cut.maxOf { it.top + it.h }
                        val x0 = model.x(minOf(mark, ui.t)); val x1 = model.x(maxOf(mark, ui.t))
                        Hatched(x0, x1, a, z - a, tenths(abs(ui.t - mark)))
                    }
                }
            }
            Ruler(model, total, onZoom = { f -> ui.pxPerMs = (ui.pxPerMs * f).coerceIn(zoomRange) })
            // the heads: each lane's icon and number, solid, over the lanes sliding under it
            Box(Modifier.width(gutter).fillMaxHeight().background(T.ground).zIndex(2f)) {
                Box(Modifier.fillMaxSize().padding(top = TimelineMetrics.RULER).clipToBounds()) {
                    Box(Modifier.fillMaxWidth().height(with(density) { contentH.toDp() }).offset { IntOffset(0, -scroll.roundToInt()) }) {
                        GroupLines(rows)
                        // a lane's head is touched over the gap under it
                        for (l in placed) if (!l.row.hint) Box(Modifier.offset(y = l.row.top).fillMaxWidth().height(l.row.height + LANE_GAP)) {
                            LaneHead(l.row, laneName(p, side, l.row), off(l.row), ui, ed)
                        }
                    }
                }
                Box(Modifier.align(Alignment.TopEnd).width(1.dp).fillMaxHeight().background(T.border))
            }
            // the playhead: fixed in the middle of the lanes, over all of them
            val mid = with(density) { model.mid.toDp() }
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
    if (c == Pick.Music || c == Pick.Captions || c is Pick.Line) return null
    return chosenSpanOf(m, c)
}

/** The time of the block [c] stands for. */
private fun chosenSpanOf(m: TModel, c: Pick): Pair<Long, Long>? {
    for (l in m.lanes) m.blocks(l).firstOrNull { it.pick == c }?.let { return it.from to it.to }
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
            // an end of one of a row's photos: the edge it shares with its neighbour goes, as in a sound project
            val start = (hit as? THit.Handle)?.start
            if (pick is Pick.Photo && start != null) base.photos.firstOrNull { it.id == pick.id && it.shot }?.let { ph ->
                val (v, z) = snap((if (start) ph.fromMs else ph.toMs) + d)
                val now = Layers.shotEdge(base, ph.id, start, v)
                ed.drag { copy(photos = now.photos) }
                return z
            }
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
            // a closing card can be made longer: it has no file that ends
            val fileLen = if (part.card) Layers.CARD_MOST_MS else src?.let { it.fromMs + it.lengthMs } ?: 0L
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
        is Pick.Sound -> {
            val s = base.freed.firstOrNull { it.id == pick.id } ?: return null
            val file = side.sources[s.path]
            val from = file?.fromMs ?: 0L
            val to = file?.let { it.fromMs + it.lengthMs } ?: s.toMs
            var at: Long? = null
            when (startEnd) {
                true -> { val (v, z) = snap(s.atMs + d); at = z; val now = Layers.trimSound(base, pick.id, true, s.fromMs + (v - s.atMs), from, to); ed.drag { copy(freed = now.freed) } }
                false -> { val (v, z) = snap(s.atMs + s.lengthMs + d); at = z; val now = Layers.trimSound(base, pick.id, false, s.fromMs + (v - s.atMs), from, to); ed.drag { copy(freed = now.freed) } }
                null -> {
                    val (a, za) = snap(s.atMs + d); val (b, zb) = snap(s.atMs + s.lengthMs + d)
                    at = za ?: zb
                    val now = Layers.moveSound(base, pick.id, if (za == null && zb != null) b - s.lengthMs else a)
                    ed.drag { copy(freed = now.freed) }
                }
            }
            return at
        }
        is Pick.Line -> {
            val src = ui.captionSources[pick.id] ?: return null
            val lang = Layers.langOf(pick.id)
            val key = if (ui.allLines) "" else Layers.trackLineId(pick.id)
            // where the line was when the finger came down: it is never dragged off either end
            fun moved(p: StudioProject) = p.links.firstOrNull { it.src == src && it.lang == lang }?.moves?.get(key) ?: 0L
            val was = (m.captions.firstOrNull { it.id == pick.id } ?: return null).fromMs - (moved(ed.project) - moved(base))
            val now = Layers.moveCaptions(base, src, d.coerceIn(minOf(0L, -was), maxOf(0L, total - was - Cuts.MIN_BLOCK)), key, lang)
            ed.drag { copy(links = now.links) }
            return null
        }
        Pick.Music, Pick.Captions -> return null
    }
}

/** A lane's blocks: words, photos, the video, a source's sound or the music, or the dashed tile that adds the first. */
@Composable
private fun Lane(lane: TRow, m: TModel, side: StudioSide, peaks: Map<String, FloatArray>, musicPeaks: FloatArray, bitmaps: Map<String, ImageBitmap>,
                 frames: Map<String, List<Pair<Long, ImageBitmap>>>, lift: Pair<Pick, Float>?, ui: StudioUi, ed: StudioEditor) {
    val density = LocalDensity.current
    val p = m.p
    val kind = lane.row.kind
    val blocks = m.blocks(lane)
    fun Float.toDpX(): Dp = with(density) { this@toDpX.toDp() }
    val w = m.widthPx
    if (blocks.isEmpty()) {
        val label = when (kind) { StudioLayerKind.WORDS -> "Add text"; StudioLayerKind.MUSIC -> "Add audio"; else -> null }
        if (label != null) {
            val (a, z) = m.addTile()
            Dashed(Modifier.offset(x = a.toDpX()).width((z - a).toDpX()).fillMaxHeight().semantics { contentDescription = label; onClick(label) { false } }) {
                Row(Modifier.align(Alignment.CenterStart).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Add, null, tint = T.text2, modifier = Modifier.size(18.dp))
                    Text(label, style = Type.body.copy(color = T.text2), maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        return
    }
    when (kind) {
        StudioLayerKind.CAPTIONS -> CaptionLane(m, ui, ed, Layers.laneLang(lane.row.key))
        StudioLayerKind.VIDEO -> {
            val several = Layers.stretches(p.parts).size > 1
            val sound = p.soundBased
            Canvas(Modifier.fillMaxSize()) {
                for ((n, b) in blocks.withIndex()) {
                    val a = m.x(b.from) + 1.dp.toPx(); val z = m.x(b.to) - 1.dp.toPx()
                    if (z < 0 || a > size.width) continue
                    val r = CornerRadius(8.dp.toPx())
                    val part = p.parts[n]
                    val list = if (part.card) bitmaps[part.path]?.let { listOf(0L to it) }.orEmpty() else frames[part.path].orEmpty()
                    drawRoundRect(if (part.path.isEmpty()) Color.Black else if (part.still) T.raised else Level.video.bg, Offset(a, 0f), Size(z - a, size.height), r)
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
                }
            }
            // the parts as TalkBack and tests find them; with more than one video, each says which it is
            val starts = Layers.stretches(p.parts).map { it.first }.toSet()
            blocks.forEachIndexed { i, b ->
                val a = m.x(b.from); val z = m.x(b.to)
                if (z < 0 || a > w) return@forEachIndexed
                val part = p.parts[i]
                val name = videoName(p, side, part)
                // what is linked to it: its sound, unless unlinked
                val linked = !part.card && !Layers.unlinked(p, part.src)
                val there = Layers.places(p.parts, i..i)
                fun nudge(dir: Int): Boolean {
                    val range = i..i
                    val to = Layers.step(p.parts, range, dir) ?: return false
                    ui.choose(null); ui.moving = range; moveVideo(ed, ui, to); ui.moving = null
                    return true
                }
                Box(Modifier.offset(x = a.toDpX()).width(maxOf(1f, z - a).toDpX()).fillMaxHeight().clipToBounds().semantics {
                    contentDescription = "Part ${i + 1}, $name, ${shortTime(b.from)} to ${shortTime(b.to)}" + if (p.parts[i].path in ui.missing) ", not on this phone" else ""
                    selected = ui.chosen == b.pick
                    stateDescription = if (part.card) "" else if (linked) "Linked with its sound" else "Sound unlinked"
                    onClick("Choose") { ui.choose(if (ui.chosen == b.pick) null else b.pick); true }
                    customActions = listOfNotNull(CustomAccessibilityAction("Earlier") { nudge(-1) }.takeIf { there.size > 1 && i > 0 },
                        CustomAccessibilityAction("Later") { nudge(1) }.takeIf { there.size > 1 && i < p.parts.lastIndex })
                }) {
                    if (linked && z - a > 56 * m.dp) LinkMark(Modifier.align(Alignment.TopEnd))
                    // the name stays in view when the block starts under the heads
                    val under = ((m.gutterPx - a) / m.dp).coerceAtLeast(0f).dp
                    if (p.parts[i].path in ui.missing) Text("Not on this phone", style = Type.small.copy(color = T.warning, fontWeight = FontWeight.SemiBold), maxLines = 2,
                        modifier = Modifier.align(Alignment.TopStart).padding(start = under + 4.dp, end = 4.dp, top = 2.dp).clearAndSetSemantics { })
                    if (several && i in starts) Text(name, style = Type.small.copy(color = Color.White, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = under + if (ui.chosen == b.pick) 18.dp else 4.dp, end = 4.dp, bottom = 3.dp)
                            .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 4.dp).clearAndSetSemantics { })
                }
            }
        }
        StudioLayerKind.VIDEO_SOUND -> {
            val tint = if (lane.row.key.isEmpty()) Level.session else Level.video
            val name = laneName(p, side, lane.row)
            Canvas(Modifier.fillMaxSize()) {
                for (b in blocks) {
                    val a = m.x(b.from) + 1.dp.toPx(); val z = m.x(b.to) - 1.dp.toPx()
                    if (z < 0 || a > size.width) continue
                    drawRoundRect(tint.bg, Offset(a, 0f), Size(z - a, size.height), CornerRadius(8.dp.toPx()))
                    // the file's own loudness, from where the block starts in it
                    bars(peaks[b.path] ?: FloatArray(0), b.fileMs, a, z, m.px, tint.ink, size.height, offsetMs = side.sources[b.path]?.fromMs ?: 0L)
                }
            }
            blocks.forEachIndexed { i, b ->
                val a = m.x(b.from); val z = m.x(b.to)
                // a sound project's parts are chosen here; a video's by their picture too
                val say = if (p.kind == StudioProject.VIDEO) "Sound of $name" else "Part ${i + 1}, $name"
                val free = b.pick as? Pick.Sound
                fun nudge(by: Long): Boolean { ed.edit { Layers.moveSound(this, free!!.id, b.from + by) }; return true }
                if (z >= 0 && a <= w) Box(Modifier.offset(x = a.toDpX()).width(maxOf(1f, z - a).toDpX()).fillMaxHeight().semantics {
                    contentDescription = "$say, ${shortTime(b.from)} to ${shortTime(b.to)}"; selected = ui.chosen == b.pick
                    stateDescription = if (free != null) "Unlinked from its video" else "Linked with its video"
                    onClick("Choose") { ui.choose(if (ui.chosen == b.pick) null else b.pick); true }
                    if (free != null) customActions = listOf(CustomAccessibilityAction("Earlier") { nudge(-500) }, CustomAccessibilityAction("Later") { nudge(500) })
                }) {
                    if (free == null && p.kind == StudioProject.VIDEO && z - a > 40 * m.dp) LinkMark(Modifier.align(Alignment.TopEnd))
                    if (z - a >= 72 * m.dp) BlockName(name, ((m.gutterPx - a) / m.dp).coerceAtLeast(0f).dp + if (ui.chosen == b.pick) 18.dp else 4.dp)
                }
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
            val label = studioRows(p, m.captions.isNotEmpty()).firstOrNull { it.key == Layers.MUSIC }?.label ?: "Audio"
            Box(Modifier.offset(x = a.toDpX()).width(maxOf(1f, z - a).toDpX()).fillMaxHeight().clipToBounds().semantics {
                contentDescription = "$label, ${music.name}"; selected = on; onClick("Choose") { ui.choose(if (on) null else Pick.Music); true }
            }) { if (z - a >= 72 * m.dp) BlockName(music.name, ((m.gutterPx - a) / m.dp).coerceAtLeast(0f).dp + 4.dp) }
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
            val lifted = lift?.first == b.pick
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
private fun CaptionLane(m: TModel, ui: StudioUi, ed: StudioEditor, lang: String) {
    val density = LocalDensity.current
    val on = Layers.styleOf(m.p, lang).on
    val measurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 32)
    val words = Type.body.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    val lines = m.captions.filter { Layers.langOf(it.id) == lang }
    // a language just added: its lane is there before its words are
    if (lines.isEmpty() && lang.isNotEmpty()) {
        val a = m.x(0).coerceAtLeast(m.gutterPx); val z = m.x(m.total).coerceAtMost(m.widthPx)
        if (z > a) Box(Modifier.offset { IntOffset(a.roundToInt(), 0) }.width(with(density) { (z - a).toDp() }).fillMaxHeight()
            .clip(RoundedCornerShape(8.dp)).background(T.raised).padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
            Text("Not translated yet", style = words.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    for (line in lines) {
        val a = m.x(line.fromMs); val z = m.x(line.toMs)
        if (z < 0 || a > m.widthPx) continue
        val said = m.t >= line.fromMs && m.t < line.toMs
        val src = ui.captionSources[line.id].orEmpty()
        val free = Layers.captionsUnlinked(m.p, src, lang)
        val stale = ui.stale[line.id]
        val chosen = ui.chosen == Pick.Line(line.id)
        fun nudge(by: Long): Boolean {
            val to = by.coerceIn(minOf(0L, -line.fromMs), maxOf(0L, Cuts.total(m.p.parts) - line.fromMs - Cuts.MIN_BLOCK))
            ed.edit { Layers.moveCaptions(this, src, to, if (ui.allLines) "" else Layers.trackLineId(line.id), lang) }
            return true
        }
        Box(Modifier.offset { IntOffset(a.roundToInt(), 0) }.width(with(density) { (z - a - 2 * m.dp).coerceAtLeast(1f).toDp() }).fillMaxHeight()
            .alpha(if (on) 1f else 0.45f).clip(RoundedCornerShape(8.dp)).background(if (stale != null) Tints.amber.bg else if (said) CaptionColors.mint else CaptionColors.block)
            .then(if (chosen) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier)
            .semantics {
                contentDescription = "Caption at ${shortTime(line.fromMs)}: ${line.text}"; selected = chosen
                stateDescription = listOfNotNull(stale?.says, if (free) "Unlinked" else if (lang.isEmpty()) "Linked with its sound" else "Linked with the first captions").joinToString(", ")
                onClick("Choose") { ui.tab = StudioCat.CAPTIONS; ui.choose(Pick.Line(line.id)); ui.seek(line.fromMs); true }
                if (free) customActions = listOf(CustomAccessibilityAction("Earlier") { nudge(-500) }, CustomAccessibilityAction("Later") { nudge(500) })
            }
            .padding(horizontal = 6.dp), contentAlignment = Alignment.CenterStart) {
            // whole words only: too narrow for one, the block stands alone
            val room = (z - a - 14 * m.dp).toInt()
            // a translation the first words have left behind says so in place of its words
            val text = stale?.says ?: line.text
            val shown = if (room <= 0) null else remember(text, room, words, density.fontScale) {
                fitWords(text, room) { measurer.measure(it, words, maxLines = 1, softWrap = false).size.width }
            }
            if (shown != null) Text(shown, style = words.copy(color = if (stale != null) Tints.amber.ink else if (said) CaptionColors.onMint else CaptionColors.onBlock),
                maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
            if (stale != null && shown == null) Text("!", style = words.copy(color = Tints.amber.ink), modifier = Modifier.clearAndSetSemantics { })
            if (!free && z - a > 56 * m.dp) LinkMark(Modifier.align(Alignment.TopEnd))
        }
    }
}

/** The small mark of a block that is linked to another. */
@Composable
private fun LinkMark(modifier: Modifier) {
    Icon(Icons.Outlined.Link, null, tint = Color.White, modifier = modifier.padding(2.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.55f)).size(12.dp))
}

/** What holding the video [hit] picks up: that part when it was chosen, else its whole stretch. */
private fun held(m: TModel, hit: Pick.Part, ui: StudioUi): IntRange = if (ui.chosen == hit) hit.index..hit.index else Layers.stretch(m.p.parts, hit.index)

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

/** What a video part is called: its video's name, or what a closing card shows. */
internal fun videoName(p: StudioProject, side: StudioSide, part: VideoPart): String = when {
    part.card -> if (part.path.isEmpty()) "Black" else "Photo"
    part.src.isEmpty() -> side.title
    else -> p.added.firstOrNull { it.id == part.src }?.name ?: "Video"
}

/** A name written small on a block, clear of the heads and of a chosen block's handle. */
@Composable
private fun BoxScope.BlockName(name: String, start: Dp) {
    Text(name, style = Type.small.copy(color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.BottomStart).padding(start = start, end = 4.dp, bottom = 2.dp).clip(RoundedCornerShape(5.dp))
            .background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 4.dp).clearAndSetSemantics { })
}

/** The hair lines between the three groups. */
@Composable
private fun GroupLines(rows: List<StudioLane>) {
    for ((above, below) in rows.zipWithNext()) if (above.group != below.group)
        Box(Modifier.offset(y = below.top - GROUP_GAP / 2).fillMaxWidth().height(1.dp).background(T.border))
}

/** A lane's name: the video's or song's own for a sound, "" for the others (their number says which). */
internal fun laneName(p: StudioProject, side: StudioSide, l: StudioLane): String = when {
    l.kind == StudioLayerKind.MUSIC -> p.music?.name.orEmpty()
    l.kind == StudioLayerKind.CAPTIONS -> Layers.laneLang(l.key).let { if (it.isEmpty()) "" else Languages.name(it) }
    l.kind != StudioLayerKind.VIDEO_SOUND -> ""
    l.key.isNotEmpty() -> p.added.firstOrNull { it.id == l.key }?.name.orEmpty()
    else -> side.title
}

/** What TalkBack says for a lane's head: "Audio 2, Choir, 70 per cent, sounding", "Video 1, main video", "Text 1". */
internal fun laneSays(p: StudioProject, l: StudioLane, name: String): String {
    if (l.group != LaneGroup.AUDIO) return l.label + (if (name.isNotEmpty()) ", $name" else "") + (if (l.kind == StudioLayerKind.VIDEO) ", main video" else "") + if (l.key in p.hidden) ", hidden" else ""
    val t = Layers.trackOf(p, l.key)
    val heard = Layers.audioPlan(p).any { it.key == l.key }
    return listOf(l.label, name, "${(t.volume * 100).roundToInt()} per cent", if (t.mute) "muted" else if (heard) "sounding" else "silent")
        .filter { it.isNotEmpty() }.joinToString(", ")
}

/** A lane's head: its type's icon (struck through while hidden or muted) and its number. Tapping it chooses the lane and opens its tools. */
@Composable
private fun LaneHead(l: StudioLane, name: String, off: Boolean, ui: StudioUi, ed: StudioEditor) {
    val p = ed.project
    val audio = l.group == LaneGroup.AUDIO
    val struck = if (audio) Layers.trackOf(p, l.key).mute else l.key in p.hidden
    val tab = when (l.kind) {
        StudioLayerKind.WORDS -> StudioCat.WORDS; StudioLayerKind.PHOTOS -> StudioCat.PICTURE; StudioLayerKind.VIDEO -> StudioCat.TRIM
        StudioLayerKind.VIDEO_SOUND, StudioLayerKind.MUSIC -> StudioCat.SOUND; StudioLayerKind.CAPTIONS -> StudioCat.CAPTIONS
    }
    fun open() { ui.tab = tab; ui.cutMark = null; ui.choose(null); ui.fading = false; ui.lane = l.key }
    val on = ui.lane == l.key || l.key == Layers.MUSIC && ui.chosen == Pick.Music
    val icon = when (l.group) { LaneGroup.TEXT -> Icons.Outlined.TextFields; LaneGroup.PICTURE -> Icons.Outlined.Videocam; LaneGroup.AUDIO -> Icons.AutoMirrored.Outlined.VolumeUp }
    val say = laneSays(p, l, name)
    val ink = if (on) T.onSecondaryContainer else T.text
    Box(Modifier.fillMaxSize().clickable(role = Role.Button) { open() }
        .clearAndSetSemantics { contentDescription = say; selected = on; role = Role.Button; onClick("Open its tools") { open(); true } }
        .padding(end = 3.dp, bottom = LANE_GAP).clip(RoundedCornerShape(8.dp)).background(if (on) T.secondaryContainer else T.surface), contentAlignment = Alignment.Center) {
        Row(Modifier.alpha(if (off) 0.5f else 1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(20.dp).drawWithContent {
                drawContent()
                if (struck) drawLine(ink, Offset(size.width * 0.08f, size.height * 0.08f), Offset(size.width * 0.92f, size.height * 0.92f), 2.dp.toPx())
            })
            Text("${l.number}", style = Type.body.copy(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, color = ink, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
        }
    }
}
