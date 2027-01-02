package dev.sharptalons.obsdirector.ui

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.sharptalons.obsdirector.core.CaptionLayer
import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionVideo
import dev.sharptalons.obsdirector.core.Cuts
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.WordBlock
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.SubjectPlan
import dev.sharptalons.obsdirector.core.VideoPart
import kotlin.math.abs
import kotlin.math.hypot

/** The frame's width over height: the shape chosen, else the video's own (a sound project is tall). */
internal fun frameRatio(p: StudioProject, videoAspect: Float?): Float =
    p.shape?.ratio ?: if (p.kind == StudioProject.VIDEO) (videoAspect ?: (16f / 9f)) else StudioExport.Shape.TALL.ratio

/**
 * The picture at the playhead, as the finished video will be: the photos of a sound project (slow zoom, dissolves, the crop) or
 * the video (photos over it), then the words, drawn by the same function as the export. Tap words or a photo over the video to
 * choose it, anywhere else to play or pause. Chosen words: drag to place (they snap to the middle lines, a thin guide shows), pinch
 * to size. A chosen corner photo: drag it to a corner, pinch for small, medium or large. A chosen photo of a sound project that
 * fills the frame: drag to choose its crop. Every gesture is one undo step; the gesture handler is keyed once and reads what is
 * chosen now, so the photo chosen last is the one that moves.
 */
@Composable
internal fun StudioPicture(ed: StudioEditor, ui: StudioUi, side: StudioSide, bitmaps: Map<String, ImageBitmap>, modifier: Modifier, full: Boolean = false,
                           captions: List<CaptionLine> = emptyList()) {
    val p = ed.project
    val video = p.kind == StudioProject.VIDEO
    val t = ui.t
    // as it will be exported: hidden lanes left out
    val seen = Layers.visible(p)
    val blank = Layers.VIDEO_LANE in p.hidden
    val total = Cuts.total(p.parts)
    val ratio = frameRatio(p, ui.videoAspect(p, side))
    var guides by remember { mutableStateOf(false to false) }
    // the photos over the video now and in the next seconds, read ahead off the main thread; drawn once they are in
    var photosIn by remember { mutableIntStateOf(0) }
    if (video) {
        val near = p.photos.filter { it.toMs > t - 1000 && it.fromMs < t + 8000 }.sortedBy { abs(it.fromMs - t) }.map { it.path }.distinct()
        LaunchedEffect(near) { if (VideoEdit.loadPhotos(near) > 0) photosIn++ }
    }
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val fw = minOf(maxWidth, maxHeight * ratio)
        val fh = fw / ratio
        val showing = seen.words.filter { t >= it.fromMs && t < it.toMs && it.text.isNotBlank() }
        val pNow by rememberUpdatedState(seen)
        val showingNow by rememberUpdatedState(showing)
        val chosenNow by rememberUpdatedState(ui.chosen)
        val tNow by rememberUpdatedState(t)
        // every layer of captions: the captions themselves, then each second language
        val layers = remember(captions, seen.captions, seen.second, ui.languages) {
            (listOf("") + ui.languages).map { lang -> CaptionLayer(captions.filter { Layers.langOf(it.id) == lang }, Layers.styleOf(seen, lang), lang) }
        }
        val layersNow by rememberUpdatedState(layers)
        // what a screen reader can open: the first layer with a line up now
        val caption = layers.firstNotNullOfOrNull { l -> if (l.style.on) l.lines.getOrNull(CaptionVideo.shownAt(l.lines, t, l.style)) else null }
        Box(Modifier.size(fw, fh).clipToBounds().background(Color.Black)
            .semantics {
                contentDescription = "The picture at ${shortTime(t)}"
                if (caption != null) customActions = listOf(CustomAccessibilityAction("Change this caption line") { openCaptionLines(side, ed.project, ui, caption.id); true })
            }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width; val h = size.height
                    val q = pNow
                    val chosen = chosenNow
                    val hitWord = VideoEdit.wordRects(w, h, showingNow).lastOrNull { (_, r) ->
                        val pad = 8.dp.toPx(); down.position.x in r.left - pad..r.right + pad && down.position.y in r.top - pad..r.bottom + pad
                    }?.first
                    val photo = if (q.kind == StudioProject.VIDEO) photoAt(q.photos, tNow, w, h, showingNow, down.position) else null
                    val shot = (chosen as? Pick.Shot)?.index?.takeIf { q.fill && it in q.shots.indices && shotAt(q, tNow) == it }
                    // the same for one of the row, once the project is a video
                    val rowShot = (chosen as? Pick.Photo)?.id?.takeIf { id -> q.fill && q.photos.any { it.id == id && it.shot && tNow >= it.fromMs && tNow < it.toMs } }
                    // the caption under the finger, whichever layer it is on
                    val drawn = if (hitWord != null) null else CaptionVideo.stack(w, h, layersNow, tNow)
                        .lastOrNull { touches(it.rect, down.position.x, down.position.y, 48.dp.toPx()) }
                    val captionLine = drawn?.line
                    val captionLang = drawn?.layer?.lang.orEmpty()
                    val captionBox = drawn?.rect
                    // 1: words, 2: a corner photo, 3: a photo's crop, 4: the captions, 0: a tap
                    val what = when {
                        hitWord != null -> 1
                        captionBox != null -> 4
                        photo != null && chosen == Pick.Photo(photo.id) && photo.look == "corner" -> 2
                        photo != null -> 0
                        shot != null || rowShot != null -> 3
                        else -> 0
                    }
                    var moving = false
                    var spread = 0f; var scale0 = 1f; var pinch = 1f
                    var lastGuides = false to false
                    // where the words were when the finger came down, as a share of the frame
                    val rect0 = hitWord?.let { wb -> VideoEdit.wordRects(w, h, listOf(wb)).firstOrNull()?.second }
                    var consumedByChild = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) { consumedByChild = event.changes.any { it.isConsumed } && !moving; break }
                        val c = event.changes.firstOrNull { it.id == down.id } ?: pressed.first()
                        val moved = c.position - down.position
                        if (!moving && (moved.getDistance() > slop || pressed.size > 1) && what != 0) {
                            moving = true; ui.pause(); ed.begin()
                            if (hitWord != null) { ui.choose(Pick.Words(hitWord.id)); scale0 = hitWord.scale }
                            if (what == 4) { ui.tab = StudioCat.CAPTIONS; ui.captionLang = captionLang; ui.choose(Pick.Captions); scale0 = Layers.styleOf(ed.project, captionLang).scale }
                        }
                        if (!moving) continue
                        // a finger lifted: the next pinch of this gesture measures from its own spread
                        if (pressed.size < 2) spread = 0f
                        when (what) {
                            1 -> {
                                val wb = hitWord!!; val r = rect0 ?: break
                                var scale = scale0
                                if (pressed.size >= 2) {
                                    val d = hypot(pressed[0].position.x - pressed[1].position.x, pressed[0].position.y - pressed[1].position.y)
                                    if (spread <= 0f) { spread = d; scale0 = ed.project.words.firstOrNull { it.id == wb.id }?.scale ?: wb.scale }
                                    else scale = (scale0 * d / spread).coerceIn(0.5f, 2f)
                                }
                                var cx = r.centerX() + moved.x; var cy = r.centerY() + moved.y
                                // the middle lines pull it in, with a guide
                                val near = 8.dp.toPx()
                                val gx = abs(cx - w / 2f) <= near; val gy = abs(cy - h / 2f) <= near
                                if (gx) cx = w / 2f
                                if (gy) cy = h / 2f
                                if ((gx || gy) && (gx to gy) != lastGuides) Feedback.mark()
                                lastGuides = gx to gy; guides = lastGuides
                                val x = (cx / w).coerceIn(0f, 1f); val y = (cy / h).coerceIn(0f, 1f)
                                ed.drag { copy(words = words.map { if (it.id == wb.id) it.copy(x = x, y = y, scale = if (pressed.size >= 2) scale else it.scale) else it }) }
                            }
                            2 -> {
                                val ph = photo!!
                                val now = ed.project.photos.firstOrNull { it.id == ph.id } ?: break
                                val sizes = listOf("s", "m", "l")
                                var i = sizes.indexOf(now.size).coerceAtLeast(0)
                                if (pressed.size >= 2) {
                                    val d = hypot(pressed[0].position.x - pressed[1].position.x, pressed[0].position.y - pressed[1].position.y)
                                    if (spread <= 0f) spread = d else { pinch = d / spread; if (pinch > 1.25f && i < 2) { i++; spread = d } else if (pinch < 0.8f && i > 0) { i--; spread = d } }
                                }
                                val at = if (pressed.size >= 2) Offset((pressed[0].position.x + pressed[1].position.x) / 2, (pressed[0].position.y + pressed[1].position.y) / 2) else c.position
                                val corner = (if (at.y < h / 2f) "t" else "b") + (if (at.x < w / 2f) "l" else "r")
                                if (corner != now.corner || sizes[i] != now.size) ed.drag { copy(photos = photos.map { if (it.id == ph.id) it.copy(corner = corner, size = sizes[i]) else it }) }
                            }
                            4 -> {
                                val r = captionBox!!
                                var scale = Layers.styleOf(ed.project, captionLang).scale
                                if (pressed.size >= 2) {
                                    val d = hypot(pressed[0].position.x - pressed[1].position.x, pressed[0].position.y - pressed[1].position.y)
                                    if (spread <= 0f) { spread = d; scale0 = scale } else scale = (scale0 * d / spread).coerceIn(0.6f, 1.6f)
                                }
                                var cx = r.centerX() + moved.x; var cy = r.centerY() + moved.y
                                val near = 8.dp.toPx()
                                val gx = abs(cx - w / 2f) <= near; val gy = abs(cy - h / 2f) <= near
                                if (gx) cx = w / 2f
                                if (gy) cy = h / 2f
                                if ((gx || gy) && (gx to gy) != lastGuides) Feedback.mark()
                                lastGuides = gx to gy; guides = lastGuides
                                val x = (cx / w).coerceIn(0f, 1f); val y = (cy / h).coerceIn(0f, 1f)
                                ed.dragStyle(captionLang) { copy(x = x, y = y, scale = scale) }
                            }
                            3 -> {
                                val dx = c.position.x - c.previousPosition.x; val dy = c.position.y - c.previousPosition.y
                                if (rowShot != null) ed.drag { copy(photos = photos.map { if (it.id == rowShot) it.copy(fx = (it.fx - dx / w * 2f).coerceIn(-1f, 1f), fy = (it.fy - dy / h * 2f).coerceIn(-1f, 1f)) else it }) }
                                else shot?.let { i ->
                                ed.drag { copy(shots = shots.mapIndexed { k, s -> if (k == i) s.copy(fx = (s.fx - dx / w * 2f).coerceIn(-1f, 1f), fy = (s.fy - dy / h * 2f).coerceIn(-1f, 1f)) else s }) }
                                }
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }
                    guides = false to false
                    if (moving) ed.commit()
                    else if (!consumedByChild) when {
                        hitWord != null -> ui.choose(Pick.Words(hitWord.id))
                        // a tap on the words on the picture: to that line, to change them
                        captionBox != null -> openCaptionLines(side, ed.project, ui, captionLine!!.id)
                        photo != null -> ui.choose(Pick.Photo(photo.id))
                        // Track subject: a tap on another person follows them from the start of that part on
                        else -> if (!followTap(ed, ui, tNow, down.position.x / w.toDouble(), down.position.y / h.toDouble())) {
                            if (ui.playing) ui.pause() else ui.player?.play()
                        }
                    }
                }
            }) {
            if (video) VideoLayer(ui, side, seen, t, fw.value, fh.value, full, bitmaps)
            else Shots(seen, t, total, bitmaps)
            // the video lane hidden: black under the photos and words
            if (blank) Box(Modifier.fillMaxSize().background(Color.Black))
            // the words, as the finished video draws them
            Canvas(Modifier.fillMaxSize()) {
                drawIntoCanvas { cv ->
                    if (video && photosIn >= 0) VideoEdit.drawPhotos(cv.nativeCanvas, size.width.toInt(), size.height.toInt(), Layers.shownPhotos(seen).filter { VideoEdit.onAt(it, t) }, t,
                        lowerShowing = showing.any { it.kind == "lower" }, fill = p.fill, photo = VideoEdit::photoIfLoaded)
                    VideoEdit.drawWords(cv.nativeCanvas, size.width.toInt(), size.height.toInt(), showing)
                    CaptionVideo.draw(cv.nativeCanvas, size.width.toInt(), size.height.toInt(), layers, t)
                }
            }
            if (!full) Marks(seen, ui.chosen, showing, guides, layers, ui.captionLang, t)
            TrackingMarks(p, ui, t, full)
            // over the words and captions, never behind them
            if (video && partAt(p, t).first?.path in ui.missing) Box(Modifier.fillMaxWidth().height(fh / 3), contentAlignment = Alignment.BottomCenter) {
                Text("Not on this phone", style = Type.body.copy(color = T.warning, fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.8f)).padding(horizontal = 12.dp, vertical = 4.dp))
            }
            if (!video && p.shots.isEmpty() && p.words.isEmpty() && !full) Column(Modifier.align(Alignment.Center).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.AddPhotoAlternate, null, tint = T.muted)
                Text("Play the sound now, or add photos and words", style = Type.meta, textAlign = TextAlign.Center)
                PrimaryButton("Add photos", Icons.Outlined.Add) { side.onAddPhotos() }
            }
        }
    }
}

/** The shot of a sound project showing at [t]. */
private fun shotAt(p: StudioProject, t: Long): Int {
    val lengths = StudioExport.durations(Cuts.total(p.parts), p.shots.map { it.weight })
    var at = 0L
    for ((k, d) in lengths.withIndex()) { if (t < at + d) return k; at += d }
    return p.shots.lastIndex
}

/** The photo over the video under [pos] at [t]: a corner or beside one, as drawn. */
private fun photoAt(photos: List<PhotoBlock>, t: Long, w: Int, h: Int, words: List<WordBlock>, pos: Offset): PhotoBlock? =
    photos.filter { t >= it.fromMs && t < it.toMs && it.look != "full" }.lastOrNull { ph ->
        val r = if (ph.look == "beside") android.graphics.RectF(w * 0.52f, h * 0.08f, w * 0.96f, h * 0.92f)
        else { val b = VideoEdit.photoIfLoaded(ph.path); VideoEdit.cornerRect(ph, w, h, b?.width ?: 4, b?.height ?: 3, words.any { it.kind == "lower" }) }
        r.contains(pos.x, pos.y)
    }

/** The photos of a sound project at [t]: zooming slowly, the next dissolving in, fades at the ends, cropped where it was dragged. */
@Composable
private fun Shots(p: StudioProject, t: Long, total: Long, bitmaps: Map<String, ImageBitmap>) {
    if (p.shots.isEmpty()) return
    val lengths = StudioExport.durations(total, p.shots.map { it.weight })
    val i = shotAt(p, t)
    val acc = lengths.take(i).sum()
    val len = lengths.getOrElse(i) { 1L }.coerceAtLeast(1)
    val local = (t - acc).coerceIn(0, len)
    val last = p.shots.lastIndex
    val scale = if (p.zoom) 1f + 0.08f * local / len else 1f
    val fit = if (p.fill) ContentScale.Crop else ContentScale.Fit
    val s = p.shots[i]
    bitmaps[s.path]?.let {
        Image(it, null, contentScale = fit, alignment = BiasAlignment(s.fx, s.fy),
            modifier = Modifier.fillMaxSize().then(if (scale != 1f) Modifier.graphicsLayer { scaleX = scale; scaleY = scale } else Modifier))
    }
    if (p.between == StudioExport.Between.DISSOLVE && i < last) {
        val next = lengths.getOrElse(i + 1) { len }
        val cross = minOf(700L, len / 3, next / 3).coerceAtLeast(1)
        val a = ((local - (len - cross)).toFloat() / cross).coerceIn(0f, 1f)
        val n = p.shots[i + 1]
        // on black of its own, as the export lays it: fitted, its bars dissolve in too
        if (a > 0f) bitmaps[n.path]?.let {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = a }.background(Color.Black)) {
                Image(it, null, contentScale = fit, alignment = BiasAlignment(n.fx, n.fy), modifier = Modifier.fillMaxSize())
            }
        }
    }
    val edge = minOf(400L, len / 4).coerceAtLeast(1)
    var k = 1f
    if (p.between == StudioExport.Between.FADE || i == 0) k = minOf(k, local.toFloat() / edge)
    if (p.between == StudioExport.Between.FADE || i == last) k = minOf(k, (len - local).toFloat() / edge)
    k = k.coerceIn(0f, 1f)
    if (k < 1f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - k)))
}

/** The video itself, played by the studio's player onto a surface; fitted or cropped to the frame, moved aside for a photo beside the speaker. */
@Composable
private fun VideoLayer(ui: StudioUi, side: StudioSide, p: StudioProject, t: Long, fw: Float, fh: Float, full: Boolean, bitmaps: Map<String, ImageBitmap>) {
    // the full screen has its own surface; the one under it lets go meanwhile
    if (ui.fullScreen && !full) return
    val (part, fileMs) = partAt(p, t)
    // this video's own shape: an added one may differ from the frame's
    val va = part?.let { ui.sizes[it.path] }?.let { (w, h) -> w.toFloat() / h.coerceAtLeast(1) } ?: ui.videoAspect(p, side) ?: (16f / 9f)
    // Track subject: the picture is moved so that the frame is where the export will cut it
    val canvas = ui.canvasTracked(p)
    val follow = if (canvas != null && part != null) ui.tracking?.track(part.path, canvas, p.follows) else null
    val (vw, vh) = when {
        follow != null -> (fw / follow.path.cropW.toFloat()) to (fh / follow.path.cropH.toFloat())
        p.fill -> maxOf(fw, fh * va).let { it to it / va }
        else -> minOf(fw, fh * va).let { it to it / va }
    }
    val shift = fw * 0.25f * VideoEdit.besideAmount(p.photos, t)
    // while the looking still goes on, what it finds can change the path under the playhead: the picture goes there smoothly
    val finding = ui.tracking?.progress != null
    val ease: AnimationSpec<Float> = if (finding) tween(500) else snap()
    val acrossBy by animateFloatAsState(if (follow == null) 0f else (0.5f - follow.path.x(fileMs).toFloat()) * vw, ease, label = "across")
    val downBy by animateFloatAsState(if (follow == null) 0f else (0.5f - follow.path.y(fileMs).toFloat()) * vh, ease, label = "down")
    // this view's own surface while it exists; it goes to whichever player is there now, whichever of the two comes first
    var surface by remember { mutableStateOf<Surface?>(null) }
    val player = ui.player
    DisposableEffect(player, surface) {
        val s = surface
        if (player != null && s != null) player.setSurface(s)
        // only its own: a surface going away never takes the full screen's (or a newer one) with it
        onDispose { if (player != null && s != null) player.clearSurface(s) }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        KeepScreenOn(player?.playing == true)
        AndroidView(factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    // the player read now, not when the view was made (it may come later, or be replaced)
                    override fun surfaceCreated(h: SurfaceHolder) { surface = h.surface; ui.player?.setSurface(h.surface) }
                    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                    // let go before this returns: the surface is gone after it
                    override fun surfaceDestroyed(h: SurfaceHolder) { ui.player?.clearSurface(h.surface); surface = null }
                })
            }
        }, modifier = Modifier.requiredSize(vw.dp, vh.dp).offset(x = (-shift + acrossBy).dp, y = downBy.dp))
        // moved aside for a photo beside the speaker: black where the picture left, as in the export (also for a wider video)
        if (shift > 0f) Box(Modifier.align(Alignment.CenterEnd).width(shift.dp).fillMaxHeight().background(Color.Black))
        // no video at this moment: a closing photo, black, or one that is gone covers what the player last showed
        if (part != null && (VideoEdit.isPicture(part) || part.path in ui.missing)) Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            if (part.path !in ui.missing) bitmaps[part.path]?.let { Image(it, null, contentScale = if (p.fill) ContentScale.Crop else ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
        }
    }
}

/** What is chosen, marked on the picture: a white outline round chosen words, the middle lines while they snap, the corners a chosen photo can go to. */
@Composable
private fun Marks(p: StudioProject, chosen: Pick?, showing: List<WordBlock>, guides: Pair<Boolean, Boolean>, layers: List<CaptionLayer>, lang: String, t: Long) {
    val line = T.primary
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
        if (guides.first) drawLine(Color.White.copy(alpha = 0.8f), Offset(w / 2, 0f), Offset(w / 2, h), 1.dp.toPx(), pathEffect = dash)
        if (guides.second) drawLine(Color.White.copy(alpha = 0.8f), Offset(0f, h / 2), Offset(w, h / 2), 1.dp.toPx(), pathEffect = dash)
        when (chosen) {
            is Pick.Words -> {
                val wb = showing.firstOrNull { it.id == chosen.id } ?: return@Canvas
                val r = VideoEdit.wordRects(w.toInt(), h.toInt(), listOf(wb)).firstOrNull()?.second ?: return@Canvas
                val o = 5.dp.toPx()
                drawRoundRect(Color.White, Offset(r.left - o, r.top - o), Size(r.width() + 2 * o, r.height() + 2 * o), CornerRadius(10.dp.toPx()), style = Stroke(2.5.dp.toPx()))
            }
            is Pick.Photo -> {
                val ph = p.photos.firstOrNull { it.id == chosen.id && it.look == "corner" } ?: return@Canvas
                val bw = 26.dp.toPx(); val bh = 20.dp.toPx()
                listOf("tl", "tr", "bl", "br").filter { it != ph.corner }.forEach { k ->
                    val x = if (k[1] == 'l') w * 0.05f else w * 0.95f - bw
                    val y = if (k[0] == 't') h * 0.07f else h * 0.70f - bh
                    drawRoundRect(line.copy(alpha = 0.7f), Offset(x, y), Size(bw, bh), CornerRadius(5.dp.toPx()), style = Stroke(2.dp.toPx(), pathEffect = dash))
                }
                val bmp = VideoEdit.photoIfLoaded(ph.path)
                val r = VideoEdit.cornerRect(ph, w.toInt(), h.toInt(), bmp?.width ?: 4, bmp?.height ?: 3, showing.any { it.kind == "lower" })
                val o = 4.dp.toPx()
                drawRoundRect(Color.White, Offset(r.left - o, r.top - o), Size(r.width() + 2 * o, r.height() + 2 * o), CornerRadius(8.dp.toPx()), style = Stroke(2.5.dp.toPx()))
            }
            Pick.Captions -> {
                val r = CaptionVideo.stack(w.toInt(), h.toInt(), layers, t).firstOrNull { it.layer.lang == lang }?.rect ?: return@Canvas
                val o = 5.dp.toPx()
                drawRoundRect(Color.White, Offset(r.left - o, r.top - o), Size(r.width() + 2 * o, r.height() + 2 * o), CornerRadius(10.dp.toPx()), style = Stroke(2.5.dp.toPx()))
            }
            else -> {}
        }
    }
}

/** The part showing at [t] of the project, and the time in its file. */
private fun partAt(p: StudioProject, t: Long): Pair<VideoPart?, Long> {
    val (i, at) = Cuts.at(p.parts, t)
    return p.parts.getOrNull(i) to at
}

/** A tap at ([fx], [fy]) of the frame: when another person is under it, they are followed from that part's start. */
private fun followTap(ed: StudioEditor, ui: StudioUi, t: Long, fx: Double, fy: Double): Boolean {
    val p = ed.project
    val canvas = ui.canvasTracked(p) ?: return false
    val (part, fileMs) = partAt(p, t)
    val tracking = ui.tracking ?: return false
    if (part == null) return false
    val known = tracking.known[part.path] ?: return false
    val follow = tracking.track(part.path, canvas, p.follows) ?: return false
    val tap = SubjectPlan.tapped(known, follow, part, fileMs, fx, fy) ?: return false
    ed.edit { copy(follows = SubjectPlan.followed(follows, tap)) }
    Director.toast("Following this person")
    return true
}

/**
 * What shows that Track subject is on, in the preview and its full screen only: a small label at the top left ("Tracking",
 * amber "Not found here"), and four corner marks round the person followed.
 */
@Composable
private fun BoxScope.TrackingMarks(p: StudioProject, ui: StudioUi, t: Long, full: Boolean) {
    val canvas = ui.canvasTracked(p) ?: return
    val (part, fileMs) = partAt(p, t)
    val mark = SubjectPlan.mark(part?.let { ui.tracking?.track(it.path, canvas, p.follows) }, fileMs)
    mark.box?.let { b ->
        Canvas(Modifier.fillMaxSize()) {
            val pad = 4.dp.toPx()
            val l = (b.x * size.width).toFloat() - pad; val r = ((b.x + b.w) * size.width).toFloat() + pad
            val top = (b.y * size.height).toFloat() - pad; val bottom = ((b.y + b.h) * size.height).toFloat() + pad
            val x0 = l.coerceIn(1f, size.width - 1f); val x1 = r.coerceIn(1f, size.width - 1f)
            val y0 = top.coerceIn(1f, size.height - 1f); val y1 = bottom.coerceIn(1f, size.height - 1f)
            val arm = minOf(14.dp.toPx(), (x1 - x0) / 3, (y1 - y0) / 3)
            val ink = Color.White.copy(alpha = 0.85f); val thin = 2.dp.toPx()
            for ((x, dx) in listOf(x0 to arm, x1 to -arm)) for ((y, dy) in listOf(y0 to arm, y1 to -arm)) {
                drawLine(ink, Offset(x, y), Offset(x + dx, y), thin)
                drawLine(ink, Offset(x, y), Offset(x, y + dy), thin)
            }
        }
    }
    val ink = if (mark.lost) T.warning else Color.White
    // said once when it changes, not all the time
    Row(Modifier.align(Alignment.TopStart).padding(start = if (full) 60.dp else 8.dp, top = if (full) 16.dp else 8.dp).clip(RoundedCornerShape(12.dp))
        .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 3.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Icon(StudioIcons.track, null, tint = ink, modifier = Modifier.size(14.dp))
        Text(if (mark.lost) "Not found here" else "Tracking", style = Type.small.copy(color = ink, fontWeight = FontWeight.SemiBold))
    }
}
