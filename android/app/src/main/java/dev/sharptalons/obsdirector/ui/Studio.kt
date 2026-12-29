@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.ui

import android.graphics.Bitmap
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignCenter
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material.icons.outlined.Subtitles
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Captions
import dev.sharptalons.obsdirector.core.CaptionVideo
import dev.sharptalons.obsdirector.core.CaptionStyle
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.CaptionLine
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LocalMovies
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.TextDecrease
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.TextIncrease
import androidx.compose.material.icons.outlined.Title
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.transformer.Transformer
import dev.sharptalons.obsdirector.audio.PeaksCache
import dev.sharptalons.obsdirector.audio.PlayFocus
import dev.sharptalons.obsdirector.audio.StudioPlayer
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Cuts
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LayerOf
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.ShareOut
import dev.sharptalons.obsdirector.core.StudioEditor
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.StudioLayerKind
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.SubjectPlan
import dev.sharptalons.obsdirector.core.SubjectTrack
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/*
 * Clip Studio, one editor for both kinds of clip: the sound of a clip with photos, words and music over it, and a clip's real
 * video. Top to bottom (the plan's one grammar): the top bar, the picture, the transport, the timeline, the tool row and the tabs.
 * The project is a [StudioProject] in a [StudioEditor] (undo and redo) and saves itself within half a second of every change, so
 * leaving never loses work. What only one kind does (its sound, Save or Export, its menu) comes in a [StudioSide].
 */

/** What is chosen on the timeline or in the picture: its tools fill the tool row. */
internal sealed interface Pick {
    data class Words(val id: String) : Pick
    /** a photo over the video */
    data class Photo(val id: String) : Pick
    /** a photo of a sound project, by its place in the row */
    data class Shot(val index: Int) : Pick
    /** a part of the clip's sound (and its video) */
    data class Part(val index: Int) : Pick
    data object Music : Pick
    /** the captions on the picture: their place and size */
    data object Captions : Pick
}

/** What a part's path stands for: [file], whose first moment is [fromMs] in the part's times, and is [lengthMs] long. */
internal data class StudioSource(val file: File, val fromMs: Long, val lengthMs: Long)

/** The sliders that can take the tool row's place. */
internal enum class StudioSlider { SOUND_VOLUME, MUSIC_VOLUME, MUSIC_START }

/**
 * The studio's own state, outside the project: the tab, what is chosen, the playhead, the zoom, cutting out, the open sliders and
 * sheets. Made by the kind's screen so it can choose and seek too.
 */
@Stable
internal class StudioUi(startTab: StudioCat) {
    var tab by mutableStateOf(startTab)
    var chosen by mutableStateOf<Pick?>(null)
    /** the playhead, in the project's time */
    var t by mutableLongStateOf(0L)
    /** the timeline's zoom, px per ms; 0 until the timeline knows its size */
    var pxPerMs by mutableFloatStateOf(0f)
    /** Cut out was started here, waiting for "Cut to here" */
    var cutMark by mutableStateOf<Long?>(null)
    var slider by mutableStateOf<StudioSlider?>(null)
    var fullScreen by mutableStateOf(false)
    var askStartAgain by mutableStateOf(false)
    /** the words in the word sheet, and whether they are new */
    var editing by mutableStateOf<WordBlock?>(null)
    var exportOpen by mutableStateOf(false)
    /** Look or Colours, open where the timeline was */
    var panel by mutableStateOf<CaptionPanel?>(null)
    /** the Export sheet's "Where it goes": in place of the video on the phone, or a separate file */
    var replace by mutableStateOf(true)
    internal var player: StudioPlayer? by mutableStateOf(null)
    /** Track subject's looking and paths, while the studio is open (video projects) */
    var tracking: StudioTracking? = null
    /** the music's lowering for speech as the preview has it, for a save that makes the video */
    var duck: FloatArray = FloatArray(0)
    val playing: Boolean get() = player?.playing == true

    fun seek(ms: Long) { t = ms.coerceAtLeast(0); player?.seek(t) }

    /** Whether the crop follows a person now: Track subject is on and the canvas cuts the picture. */
    fun canvasTracked(p: StudioProject): Double? = if (p.track) SubjectPlan.canvas(p) else null

    /** The paths the video of [p] is made with, by file. */
    fun crops(p: StudioProject): Map<String, SubjectTrack.Path> {
        val canvas = canvasTracked(p) ?: return emptyMap()
        val tracking = tracking ?: return emptyMap()
        return p.parts.map { it.path }.distinct().mapNotNull { path -> tracking.track(path, canvas, p.follows)?.let { path to it.path } }.toMap()
    }
    fun pause() { player?.pause() }
    fun choose(p: Pick?) { chosen = p; slider = null }
}

/** Where a studio's captions come from: its clip, and the session time of a part's first moment (null: it has none). */
internal class StudioCaptions(val r: Recording, val clip: Clip, val sessionAt: (VideoPart) -> Long?)

/** The clip's captions as project [p] shows them, in its time: none when it has them off. */
internal fun projectCaptions(from: StudioCaptions?, p: StudioProject): List<CaptionLine> =
    if (from == null || !p.captions.on) emptyList() else captionsOn(from, p.parts, CaptionStore.of(from.clip.id))

private fun captionsOn(from: StudioCaptions, parts: List<VideoPart>, c: Captions?): List<CaptionLine> =
    if (c == null) emptyList() else CaptionVideo.onParts(c.lines, parts, from.sessionAt)

/**
 * From a studio to the captions page at the moment being looked at, [line] open when its words were tapped; closing it
 * comes back to the same moment. The page shows them as this project does.
 */
internal fun openCaptionLines(side: StudioSide, p: StudioProject, ui: StudioUi, line: String? = null) {
    val from = side.captions ?: return
    ui.pause()
    ClipStudioing.startAt = StudioCat.CAPTIONS
    ClipStudioing.backAt = ui.t
    CaptionsEditing.open(from.r, from.clip, p.captions.copy(on = true), CaptionVideo.clipMoment(from.clip, p.parts, from.sessionAt, ui.t), line?.substringBefore('#'))
}

/** A new project shows captions when its clip has them. */
internal fun newCaptionStyle(clipId: String): CaptionStyle = CaptionStyle(on = CaptionStore.of(clipId)?.lines?.isNotEmpty() == true)

/**
 * What one kind of studio adds to the shared screen. [sources]: every path its parts use ("" is the clip's own sound); a path
 * missing from it can't be heard and the preview plays silently, saying [missingNote]. [plainParts] is the clip as it came,
 * for "Bring back cuts". [fresh] is an untouched project, for Start again.
 */
internal class StudioSide(
    val title: String,
    /** whether Export can be pressed */
    val actionEnabled: Boolean = true,
    /** for a video: puts what was made here in place of the one on the phone; false when nothing has changed */
    val replace: (() -> Boolean)? = null,
    val menu: @Composable () -> Unit,
    val banner: @Composable () -> Unit = {},
    val sources: Map<String, StudioSource>,
    val loading: Boolean = false,
    val missingNote: String? = null,
    val plainParts: List<VideoPart>,
    val videoAspect: Float? = null,
    val onAddPhotos: () -> Unit,
    val onFromRecording: () -> Unit,
    val fetching: Boolean = false,
    val onSwap: (Pick) -> Unit = {},
    val onPhotoLook: (PhotoBlock) -> Unit = {},
    val onEditAudio: () -> Unit,
    /** starts making the video of the project into the file; null when it can't (said why) */
    val startExport: (StudioProject, FloatArray, File, (Int) -> Unit, (String?) -> Unit) -> Transformer?,
    /** the finished video's size in pixels, full or WhatsApp size */
    val sizeOf: (StudioProject, Boolean) -> Pair<Int, Int>,
    val suggestedName: (StudioProject) -> String,
    val fresh: () -> StudioProject,
    val captions: StudioCaptions? = null,
)

/** The layers a new project has, top to bottom. */
internal fun defaultLayers(): List<LayerOf> =
    listOf(StudioLayerKind.WORDS, StudioLayerKind.PHOTOS, StudioLayerKind.VIDEO, StudioLayerKind.VIDEO_SOUND, StudioLayerKind.MUSIC)
        .mapIndexed { i, k -> LayerOf(i + 1L, k) }

/** The names typed in lower thirds, newest first, so next Sunday's is one tap. */
internal object LowerNames {
    fun all(context: android.content.Context): List<String> =
        context.getSharedPreferences("studio", 0).getString("lowerNames", "")!!.split('\n').filter { it.isNotBlank() }
    fun keep(context: android.content.Context, name: String) {
        if (name.isBlank()) return
        val list = (listOf(name.trim()) + all(context).filterNot { it.equals(name.trim(), true) }).take(12)
        context.getSharedPreferences("studio", 0).edit { putString("lowerNames", list.joinToString("\n")) }
    }
}

/** A video just made: where it is, and what it is. */
internal data class Made(val file: File, val uri: Uri?, val name: String, val about: String)

/** "0:14.2" */
internal fun shortTime(ms: Long): String = editorClock(ms)

/** "12.7 s", a length for the time bubble and the cut-out mark. */
internal fun tenths(ms: Long): String = "%.1f s".format(ms.coerceAtLeast(0) / 1000.0)

/** A photo file read small, for the picture and the timeline. */
internal fun decodePath(path: String, longest: Int = 720): Bitmap? = runCatching {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, o)
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= longest) sample *= 2
    android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()

/** The words, photos over the video and music of [p] after its parts became [now]: each stays with the moments it was on. */
internal fun StudioProject.withParts(now: List<VideoPart>): StudioProject =
    if (now === parts) this else copy(parts = now, words = Cuts.carryWords(words, parts, now), photos = Cuts.carryPhotos(photos, parts, now))

/** The shapes and the cuts as little drawings, for the keys. */
internal object StudioIcons {
    private fun line(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round, pathBuilder = block).build()

    /** a frame of width over height [ratio], as big as fits in 18×18 */
    fun shape(ratio: Float): ImageVector {
        val w = if (ratio >= 1f) 18f else 18f * ratio
        val h = if (ratio >= 1f) 18f / ratio else 18f
        val x = (24f - w) / 2; val y = (24f - h) / 2
        return line("shape$ratio") { moveTo(x + 2f, y); lineTo(x + w - 2f, y); quadTo(x + w, y, x + w, y + 2f); lineTo(x + w, y + h - 2f)
            quadTo(x + w, y + h, x + w - 2f, y + h); lineTo(x + 2f, y + h); quadTo(x, y + h, x, y + h - 2f); lineTo(x, y + 2f); quadTo(x, y, x + 2f, y); close() }
    }
    /** a person in frame corners */
    val track = line("track") {
        moveTo(3f, 7f); lineTo(3f, 3f); lineTo(7f, 3f); moveTo(17f, 3f); lineTo(21f, 3f); lineTo(21f, 7f)
        moveTo(21f, 17f); lineTo(21f, 21f); lineTo(17f, 21f); moveTo(7f, 21f); lineTo(3f, 21f); lineTo(3f, 17f)
        moveTo(12f, 6.5f); curveTo(15.3f, 6.5f, 15.3f, 11.5f, 12f, 11.5f); curveTo(8.7f, 11.5f, 8.7f, 6.5f, 12f, 6.5f)
        moveTo(7.5f, 18f); curveTo(8f, 13f, 16f, 13f, 16.5f, 18f)
    }
    /** ]|[ : the line splits the part */
    val split = line("split") { moveTo(12f, 3f); lineTo(12f, 21f); moveTo(8f, 6f); lineTo(5f, 6f); lineTo(5f, 18f); lineTo(8f, 18f); moveTo(16f, 6f); lineTo(19f, 6f); lineTo(19f, 18f); lineTo(16f, 18f) }
    /** ×|: what is before the line goes */
    val cutBefore = line("cutBefore") { moveTo(14f, 3f); lineTo(14f, 21f); moveTo(4f, 9f); lineTo(10f, 15f); moveTo(10f, 9f); lineTo(4f, 15f); moveTo(18f, 8f); lineTo(20f, 8f); moveTo(18f, 16f); lineTo(20f, 16f) }
    /** :|× what is after the line goes */
    val cutAfter = line("cutAfter") { moveTo(10f, 3f); lineTo(10f, 21f); moveTo(14f, 9f); lineTo(20f, 15f); moveTo(20f, 9f); lineTo(14f, 15f); moveTo(4f, 8f); lineTo(6f, 8f); moveTo(4f, 16f); lineTo(6f, 16f) }
}

/** Keeps [p], unless it is a new one with nothing done in it. */
internal fun keepStudio(p: StudioProject) {
    when {
        // a new one whose only words were thrown away again
        !p.holdsWork && p.createdAt > 0 && p.updatedAt == 0L -> if (StudioProjects.exists(p.key)) StudioProjects.delete(p.key)
        p.holdsWork || StudioProjects.exists(p.key) -> StudioProjects.save(p)
    }
}

/**
 * The studio. [ed] holds the project; [ui] what is chosen and where the playhead is; [side] what the kind adds. Leaving never
 * asks: the project is saved, and carries on next time.
 */
@Composable
internal fun StudioScreen(ed: StudioEditor, ui: StudioUi, side: StudioSide, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = ed.project
    val video = p.kind == StudioProject.VIDEO
    val total = Cuts.total(p.parts).coerceAtLeast(1)

    // saved by itself: half a second after a change, when it pauses, and on the way out
    LaunchedEffect(ed) {
        snapshotFlow { Triple(ed.project, ui.tab, ui.pxPerMs) }.collectLatest { (now, tab, zoom) ->
            delay(400)
            keepStudio(now.copy(playheadMs = ui.t, tab = tab.name, timelineZoom = if (zoom > 0f) zoom else now.timelineZoom))
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(ed, lifecycle) {
        StudioImports.opened(ed)
        // words that were being typed when it was left are in the box again
        ed.project.draft?.let { if (ui.editing == null) ui.editing = it }
        fun keep() { ed.setPlayhead(ui.t); ed.setView(ui.tab.name, ui.pxPerMs); keepStudio(ed.project) }
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) { ui.pause(); keep() } }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch); leaveStudio(ed, ui); StudioImports.closed(ed) }
    }

    // Track subject: what the parts use is looked through, once, while editing goes on
    val tracking = remember { StudioTracking(context.applicationContext, scope) }.also { ui.tracking = it }
    val tracked = ui.canvasTracked(p)
    fun trackingOff(why: String) { ed.trackOff(); Director.toast(why) }
    LaunchedEffect(tracked != null, p.parts, p.follows) { if (tracked != null) tracking.find(p.parts, p.follows, ::trackingOff) else tracking.stop() }
    val lost = if (tracked == null) emptyList() else SubjectPlan.lostSpans(p.parts) { tracking.track(it, tracked, p.follows) }

    // the preview: the parts played gaplessly, the song with them
    val player = remember { runCatching { StudioPlayer(context) }.onFailure { dev.sharptalons.obsdirector.core.AppLog.w("studio", "No preview player: ${it.message}") }.getOrNull() }
    DisposableEffect(player) { ui.player = player; onDispose { ui.player = null; player?.release() } }
    // the parts the player has now: while a finger trims (or a slider moves) they stay, and the picture shows the moment by a
    // seek; the new parts are built once, when the gesture ends
    val loaded = remember { arrayOfNulls<List<VideoPart>>(1) }
    val dragging = ed.dragging
    LaunchedEffect(p.parts, side.sources, dragging) {
        val pl = player ?: return@LaunchedEffect
        val had = loaded[0]
        if (dragging && had != null) {
            if (had != p.parts && !pl.playing) Cuts.carry(ui.t, p.parts, had)?.let { pl.seek(it) }
            return@LaunchedEffect
        }
        // playing on: from the moment it was at, found in the new parts
        val at = if (pl.playing && had != null && had != p.parts) Cuts.carry(pl.position(), had, p.parts) ?: ui.t else ui.t
        val built = pl.setParts(p.parts.map { part ->
            val s = side.sources[part.path]
            // a part nobody can hear: a file that isn't there, so the preview keeps time silently
            if (s == null) StudioPlayer.Piece(File("/nonexistent/${part.path.hashCode()}"), part.fromMs, part.toMs)
            else StudioPlayer.Piece(s.file, part.fromMs - s.fromMs, part.toMs - s.fromMs)
        })
        loaded[0] = p.parts
        // nothing new and playing on: left alone (a seek would be heard)
        if (!built && pl.playing) return@LaunchedEffect
        ui.t = at.coerceIn(0, Cuts.total(p.parts))
        pl.seek(ui.t)
    }
    val music = p.music
    LaunchedEffect(music?.uri, music?.startMs) { player?.setSong(music?.let { File(StudioExport.uriOf(it.uri).path ?: "") }, music?.startMs ?: 0) }
    // the loudness of the clip's sound, every 10 ms of the project, for the timeline and lowering the music for speech
    val peaksBy = remember { mutableStateMapOf<String, FloatArray>() }
    LaunchedEffect(side.sources) {
        for ((path, s) in side.sources) if (path !in peaksBy) {
            peaksBy[path] = try { PeaksCache.read(context, s.file, s.lengthMs) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { FloatArray(0) }
        }
    }
    val projectPeaks = remember(p.parts, peaksBy.toMap(), side.sources) {
        val out = FloatArray((Cuts.total(p.parts) / 10).toInt().coerceAtLeast(0))
        var at = 0
        for (part in p.parts) {
            val src = peaksBy[part.path]; val off = side.sources[part.path]?.fromMs ?: 0L
            val n = (part.lengthMs / 10).toInt()
            if (src != null) for (k in 0 until n) { val j = ((part.fromMs - off) / 10).toInt() + k; if (at + k in out.indices) out[at + k] = src.getOrElse(j) { 0f } }
            at += n
        }
        out
    }
    val duck = remember(projectPeaks) { StudioExport.duckCurve(projectPeaks) }
    ui.duck = duck
    var musicPeaks by remember { mutableStateOf(FloatArray(0)) }
    LaunchedEffect(music?.uri) {
        val m = music ?: run { musicPeaks = FloatArray(0); return@LaunchedEffect }
        val f = File(StudioExport.uriOf(m.uri).path ?: "")
        musicPeaks = try { PeaksCache.read(context, f, minOf(m.lengthMs, 15 * 60_000L)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { FloatArray(0) }
    }
    val pNow by rememberUpdatedState(p)
    val duckNow by rememberUpdatedState(duck)
    LaunchedEffect(player) {
        player?.gains = { at ->
            val q = pNow
            val m = q.music
            (if (m?.only == true) 0f else q.soundVolume) to (m?.let { StudioExport.musicGain(it, duckNow, at, Cuts.total(q.parts)) } ?: 0f)
        }
    }
    // the playhead follows the sound while it plays
    val playing = player?.playing == true
    LaunchedEffect(playing) {
        if (!playing) { ed.setPlayhead(ui.t); return@LaunchedEffect }
        while (true) {
            withFrameMillis { }
            // the player's time is of the parts it has; while a gesture changes them, the same moment in the project's
            player?.let { pl -> val at = pl.position(); val had = loaded[0]; val q = pNow.parts; ui.t = if (had == null || had == q) at else Cuts.carry(at, had, q) ?: at }
        }
    }

    // the pictures, small: the photos (and the video's along its lane)
    val bitmaps = remember { mutableStateMapOf<String, ImageBitmap>() }
    val paths = (p.shots.map { it.path } + p.photos.map { it.path } + listOf(p.cover)).filter { it.isNotBlank() }.toSet()
    LaunchedEffect(paths) {
        for (path in paths) if (path !in bitmaps) withContext(Dispatchers.IO) { decodePath(path)?.asImageBitmap() }?.let { bitmaps[path] = it }
    }
    val frames = remember { mutableStateMapOf<String, List<Pair<Long, ImageBitmap>>>() }
    if (video) LaunchedEffect(side.sources) {
        for ((path, s) in side.sources) if (path.isNotEmpty() && path !in frames) frames[path] = withContext(Dispatchers.IO) { filmstrip(s) }
    }

    // a song from the phone, copied into the app
    var loadingMusic by remember { mutableStateOf(false) }
    val pickSong = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        loadingMusic = true
        // goes on if the studio is left meanwhile, and lands in this project
        StudioImports.bring(ed, {
            val f = StudioProjects.keepFile(context, uri, "song")
            val got = f?.let { file ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { q ->
                            if (q.moveToFirst()) q.getString(0) else null } ?: "Song"
                        val ms = MediaMetadataRetriever().run { try { setDataSource(file.absolutePath); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { release() } }
                        if (ms <= 0) null else name.substringBeforeLast('.') to ms
                    }.getOrNull()
                }
            }
            loadingMusic = false
            if (f == null || got == null) { f?.delete(); Director.toast("That song can't be played here. Try an MP3 or M4A file."); null } else f to got
        }, { (f, got) ->
            val old = music
            copy(music = StudioExport.Music(f.path, got.first, got.second, only = old?.only ?: false, volume = old?.volume ?: 0.3f,
                duck = old?.duck ?: true, fade = old?.fade ?: true))
        }) { ui.choose(Pick.Music); ui.tab = StudioCat.SOUND }
    }

    // the clip's captions as they are now, on the project's parts
    val written by CaptionStore.all.collectAsState()
    val captionLines = remember(written, p.parts, side.captions) { side.captions?.let { captionsOn(it, p.parts, written[it.clip.id]) }.orEmpty() }
    var renaming by remember { mutableStateOf(false) }
    // the export
    var progress by remember { mutableStateOf<Int?>(null) }
    var running by remember { mutableStateOf<Transformer?>(null) }
    var made by remember { mutableStateOf<Made?>(null) }
    var waiting by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(Unit) { onDispose { StudioExport.stop(running) } }
    fun export() {
        ui.pause()
        val dir = File(context.cacheDir, "studio").apply { mkdirs() }
        val out = File(dir, "video.mp4").apply { delete() }
        val proj = ed.project
        val wanted = proj.fileName.ifBlank { side.suggestedName(proj) }
        val (w, h) = side.sizeOf(proj, proj.small)
        val about = listOfNotNull(proj.shape?.label ?: if (video) "As filmed" else StudioExport.Shape.TALL.label, "$w × $h", if (proj.small) "WhatsApp size" else null)
        progress = 0
        fun make() {
        running = side.startExport(proj, duck, out, { progress = it }) { err ->
            running = null
            if (err != null) { progress = null; Director.toast("Couldn't make the video ($err)."); return@startExport }
            // the video is made: it is saved and noted, also if the studio is left now
            scope.launch {
                withContext(NonCancellable) {
                val (name, uri) = withContext(Dispatchers.IO) { val n = StudioExport.freeName(context, wanted); n to StudioExport.saveToMovies(context, out, n) }
                val mb = "%.1f MB".format(out.length() / 1_000_000.0)
                progress = null; ui.exportOpen = false
                StudioImports.exported(proj)
                made = Made(out, uri, name, (listOf(if (uri != null) "Saved in " + dev.sharptalons.obsdirector.core.SavedFiles.wordsFor(context, uri.toString(), dev.sharptalons.obsdirector.core.SavedFiles.STUDIO) else "Made. Share it to keep it.") + about + mb).joinToString(" · "))
                }
            }
        }
        if (running == null) progress = null
        }
        // with Track subject, the looking finishes first: never a video with the person cut off for want of it
        if (ui.canvasTracked(proj) == null) make()
        else waiting = scope.launch {
            val ready = tracking.ready(proj.parts, proj.follows, ::trackingOff)
            if (progress == null) return@launch // the export's own Stop: nothing to say
            if (ready) make() else { progress = null; tracking.stoppedWhy(ed.project.track)?.let(Director::toast) }
        }
    }

    // over everything, in a window of its own (in place for previews and tests)
    val frame: @Composable (@Composable () -> Unit) -> Unit = if (ClipStudioing.inPlace) { body -> body() } else { body ->
        Dialog(onDismissRequest = { if (progress == null) onClose() },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) { body() }
    }
    frame {
        BackHandler(enabled = ui.fullScreen) { ui.fullScreen = false }
        BackHandler(enabled = !ui.fullScreen && made == null && progress == null && (ui.chosen != null || ui.slider != null || ui.cutMark != null)) {
            ui.cutMark = null; ui.choose(null)
        }
        BackHandler(enabled = made != null) { made = null }
        BackHandler(enabled = ui.panel != null && !ui.fullScreen) { ui.panel = null }
        // the frame as it is at the playhead, for the small pictures of the looks
        val (still, fileMs) = Cuts.at(p.parts, ui.t)
        val stillNow = if (video) p.parts.getOrNull(still)?.let { part -> frames[part.path]?.minByOrNull { kotlin.math.abs(it.first - fileMs) }?.second }
            else (p.shots.firstOrNull()?.path?.let { bitmaps[it] })
        Box(Modifier.fillMaxSize().background(T.ground)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                EditorTop(small = side.title, title = ed.project.name,
                    onClose = { StudioExport.stop(running); ui.pause(); onClose() }, action = "Export", actionEnabled = side.actionEnabled && progress == null,
                    onAction = {
                        ui.pause(); if (ed.project.fileName.isBlank()) ed.setFileName(side.suggestedName(ed.project))
                        // captions are never put in the clip's own video: a separate file is offered first
                        ui.replace = !(ed.project.captions.on && captionLines.isNotEmpty()); ui.exportOpen = true
                    }, menu = { EditorMenuItem("Rename project", Icons.Outlined.Edit) { renaming = true }; side.menu() })
                side.banner()
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    // the picture keeps at least 45% of the room; the timeline scrolls when its lanes don't fit
                    var transportH by remember { mutableStateOf(52.dp) }
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val timelineH = minOf(studioTimelineHeight(p, captionLines.isNotEmpty()), (maxHeight * 0.55f - transportH).coerceAtLeast(96.dp))
                    Column(Modifier.fillMaxSize()) {
                        StudioPicture(ed, ui, side, bitmaps, Modifier.weight(1f).fillMaxWidth(), captions = captionLines)
                        Box(Modifier.onSizeChanged { transportH = with(density) { it.height.toDp() } }) {
                        EditorTransport(left = { EditorTime(ui.t, total) }, playing = playing, enabled = player != null && !side.loading,
                            onPlay = { if (playing) ui.pause() else player?.play() },
                            right = {
                                EditorIconButton(Icons.AutoMirrored.Outlined.Undo, "Undo", ed.canUndo) { ed.undo(); ui.choose(null); ui.seek(ui.t.coerceAtMost(Cuts.total(ed.project.parts))) }
                                EditorIconButton(Icons.AutoMirrored.Outlined.Redo, "Redo", ed.canRedo) { ed.redo(); ui.choose(null); ui.seek(ui.t.coerceAtMost(Cuts.total(ed.project.parts))) }
                                EditorIconButton(Icons.Outlined.Fullscreen, "Full screen") { ui.fullScreen = true }
                            })
                        }
                        tracking.progress?.let { done ->
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Finding the person · $done%", style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f))
                                    Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button) { ed.edit { copy(track = false) }; tracking.stop() }
                                        .padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text("Stop", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium)) }
                                }
                                LinearProgressIndicator({ done / 100f }, Modifier.fillMaxWidth().height(2.dp), color = T.primary, trackColor = T.raised)
                            }
                        }
                        val panel = ui.panel
                        if (panel != null) CaptionPanelView(panel, ed, stillNow, frameRatio(p, side.videoAspect), { ui.panel = null },
                            Modifier.heightIn(max = this@BoxWithConstraints.maxHeight * 0.58f))
                        else StudioTimeline(ed, ui, side, projectPeaks, musicPeaks, bitmaps, frames, Modifier.fillMaxWidth().height(timelineH), lost = lost, captions = captionLines,
                            onAddWords = { ui.tab = StudioCat.WORDS; addWords(ed, ui, "title") },
                            onAddPhotos = { ui.tab = StudioCat.PICTURE; side.onAddPhotos() },
                            onAddMusic = { ui.tab = StudioCat.SOUND; pickSong.launch("audio/*") })
                    }
                }
                // the tools and the tabs on one band, as in the design
                Column(Modifier.fillMaxWidth().background(T.surface)) {
                    val slider = ui.slider
                    if (ui.panel != null) Unit
                    else if (slider != null) StudioSliderRow(ed, ui, slider, total)
                    else if (ui.tab == StudioCat.CAPTIONS && ui.chosen == null && ui.cutMark == null) CaptionTools(ed, ui, side, captionLines.isNotEmpty())
                    else StudioTools(ed, ui, side, loadingMusic, onSong = { pickSong.launch("audio/*") })
                    Box(Modifier.fillMaxWidth().height(1.dp).background(T.border))
                    EditorTabs(StudioCat.entries.map { EditorTab(it.name, it.short, it.icon) }, ui.tab.name) { id ->
                        ui.tab = StudioCat.valueOf(id); ui.choose(null); ui.cutMark = null; ui.panel = null
                    }
                }
            }
            if (ui.fullScreen) StudioFullScreen(ed, ui, side, bitmaps, total, captionLines)
            made?.let { m -> Viewer(m, ed.project.shape?.ratio ?: side.videoAspect ?: (9f / 16f), onShare = {
                // a clip's video goes with its note
                val id = ed.project.key.substringAfterLast('|')
                val of = ClipStore.recordings.value.firstNotNullOfOrNull { r -> r.clips.firstOrNull { it.id == id }?.let { r to it } }
                if (of != null) ShareAsk.open(of.first, of.second, video = m.file.path, audio = false, made = true)
                else ShareOut.open(context, m.file, "video/mp4", "Share this video")
            }, onEdit = { made = null }) }
            // this window lies over the app's: its messages are said here
            Messages(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 56.dp)) // below the top bar: its keys stay free
        }
    }

    if (renaming) RenameProject(ed.project.name, onSave = { ed.rename(it); keepStudio(ed.project); renaming = false }, onDismiss = { renaming = false })
    ui.editing?.let { b ->
        WordSheet(b, total, isNew = ed.project.words.none { it.id == b.id }, onTyped = { ed.setDraft(wordDraft(ed.project, it)) }, onDone = { nb ->
            ed.setDraft(null)
            if (nb.kind == "lower") LowerNames.keep(context, nb.text)
            ed.edit { copy(words = if (words.any { it.id == nb.id }) words.map { if (it.id == nb.id) nb else it } else words + nb) }
            ui.editing = null; ui.tab = StudioCat.WORDS; ui.choose(Pick.Words(nb.id))
            if (ui.t < nb.fromMs || ui.t >= nb.toMs) ui.seek(nb.fromMs)
        }, onDelete = {
            ed.setDraft(null); ed.edit { copy(words = words.filterNot { it.id == b.id }) }; ui.editing = null; ui.choose(null)
        }, onDismiss = { ed.setDraft(null); keepStudio(ed.project); ui.editing = null })
    }
    if (ui.exportOpen) ExportSheet(ed, ui, side, bitmaps, total, progress, onExport = { export() }, onStop = { progress = null; waiting?.cancel(); tracking.stop(); StudioExport.stop(running); running = null },
        onDismiss = { if (progress == null) ui.exportOpen = false })
    if (ui.askStartAgain) ConfirmDelete("Start again?", "Everything you did here goes, back to the clip as it came. You can still undo it.", "Start again",
        onConfirm = { ui.choose(null); ui.cutMark = null; ed.edit { side.fresh().copy(key = key, playheadMs = playheadMs, fileName = fileName, name = name, createdAt = createdAt, clip = clip, source = source, sourceName = sourceName) }; ui.seek(0) },
        onDone = { ui.askStartAgain = false })
}

/** Up to 40 small pictures along a video file, for its lane: (time in the file, picture). */
private fun filmstrip(s: StudioSource): List<Pair<Long, ImageBitmap>> = runCatching {
    val m = MediaMetadataRetriever()
    try {
        m.setDataSource(s.file.path)
        val n = (s.lengthMs / 2000).toInt().coerceIn(1, 40)
        (0 until n).mapNotNull { i ->
            val at = s.lengthMs * i / n + 500
            m.getScaledFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 90)?.let { (s.fromMs + at) to it.asImageBitmap() }
        }
    } finally { m.release() }
}.getOrDefault(emptyList())

/** New words of [kind] at the playhead (a title at the start), in the word sheet. */
internal fun addWords(ed: StudioEditor, ui: StudioUi, kind: String) {
    val total = Cuts.total(ed.project.parts)
    val at = ui.t.coerceAtMost(total - 1000).coerceAtLeast(0)
    ui.editing = when (kind) {
        "title" -> WordBlock(ClipStore.newId(), "title", "", fromMs = 0, toMs = minOf(total, 5000))
        "lower" -> WordBlock(ClipStore.newId(), "lower", "", fromMs = at, toMs = minOf(total, at + 8000))
        else -> WordBlock(ClipStore.newId(), "text", "", look = "plain", fromMs = at, toMs = minOf(total, at + 5000))
    }
}

/** A tab's short label and icon. */
internal val StudioCat.short: String get() = if (this == StudioCat.PICTURE) "Picture" else label
internal val StudioCat.icon: ImageVector get() = when (this) {
    StudioCat.CANVAS -> Icons.Outlined.AspectRatio; StudioCat.TRIM -> Icons.Outlined.ContentCut; StudioCat.PICTURE -> Icons.Outlined.Image
    StudioCat.SOUND -> Icons.Outlined.MusicNote; StudioCat.WORDS -> Icons.Outlined.Title; StudioCat.CAPTIONS -> Icons.Outlined.Subtitles
}

/** The shapes of the Canvas row, from the most upright to the widest. */
internal val CANVAS_SHAPES = listOf(StudioExport.Shape.TALL, StudioExport.Shape.PORTRAIT, StudioExport.Shape.SQUARE, StudioExport.Shape.CLASSIC, StudioExport.Shape.WIDE)

/** The thin upright line between the keys that aren't a shape and the shapes: only to be seen, not read out. */
@Composable
private fun RowScope.ToolLine() {
    Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(32.dp).background(T.outlineVariant).align(Alignment.CenterVertically))
}

/** The tool row: the chosen thing's tools after Done, or the open tab's with its main add key first. */
@Composable
private fun StudioTools(ed: StudioEditor, ui: StudioUi, side: StudioSide, loadingMusic: Boolean, onSong: () -> Unit) {
    val p = ed.project
    val video = p.kind == StudioProject.VIDEO
    val total = Cuts.total(p.parts)
    val chosen = ui.chosen
    // a cut out waiting for its end: one line saying so, Cancel and Cut to here
    val mark = ui.cutMark
    if (mark != null) {
        // (no taller than what it holds: the keys fill the row's height)
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp, vertical = 4.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Max),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Move the line to where the cut ends", style = Type.body.copy(color = T.text2), maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 8.dp, end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
            Row { ToolKey("Cancel", Icons.Outlined.Close) { ui.cutMark = null } }
            Row(Modifier.padding(start = 4.dp).widthIn(min = 120.dp)) {
                ToolKey("Cut to here", Icons.Outlined.ContentCut, main = true, enabled = kotlin.math.abs(ui.t - mark) >= Cuts.MIN_PART) {
                    val a = minOf(mark, ui.t); val b = maxOf(mark, ui.t)
                    val now = Cuts.cutRange(p.parts, a, b)
                    if (now === p.parts) Director.toast("That would leave less than a second.")
                    else { ed.edit { withParts(now) }; ui.seek(a) }
                    ui.cutMark = null
                }
            }
        }
        return
    }
    // Canvas has eight keys and a line for a video: they share the width only where each has room for its name. Elsewhere the row
    // scrolls, opened at its start, where the two keys that aren't a shape and the line are
    val roomForAll = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= 600.dp && !bigText()
    ToolRow(fit = chosen == null && video && ui.tab == StudioCat.CANVAS && roomForAll || chosen == Pick.Captions && !bigText()) {
        when (chosen) {
            is Pick.Words -> {
                val w = p.words.firstOrNull { it.id == chosen.id }
                if (w == null) { ToolDone { ui.choose(null) }; return@ToolRow }
                ToolDone { ui.choose(null) }
                ToolKey("Edit", Icons.Outlined.Edit) { ui.editing = w }
                ToolKey("Look", Icons.Outlined.Contrast) { ui.editing = w }
                ToolKey("Bigger", Icons.Outlined.TextIncrease, enabled = w.scale < 2f) { ed.edit { copy(words = words.map { if (it.id == w.id) it.copy(scale = (it.scale * 1.15f).coerceAtMost(2f)) else it }) } }
                ToolKey("Smaller", Icons.Outlined.TextDecrease, enabled = w.scale > 0.5f) { ed.edit { copy(words = words.map { if (it.id == w.id) it.copy(scale = (it.scale / 1.15f).coerceAtLeast(0.5f)) else it }) } }
                ToolKey("Copy", Icons.Outlined.ContentCopy) {
                    val d = w.toMs - w.fromMs
                    val at = minOf(w.toMs, (total - d).coerceAtLeast(0))
                    val copy = w.copy(id = ClipStore.newId(), fromMs = at, toMs = minOf(total, at + d))
                    ed.edit { copy(words = words + copy) }; ui.choose(Pick.Words(copy.id)); ui.seek(copy.fromMs)
                }
                ToolKey("Delete", Icons.Outlined.Delete, negative = true) { ed.edit { copy(words = words.filterNot { it.id == w.id }) }; ui.choose(null) }
            }
            is Pick.Photo -> {
                val ph = p.photos.firstOrNull { it.id == chosen.id }
                ToolDone { ui.choose(null) }
                if (ph != null) {
                    ToolKey("Look", Icons.Outlined.PictureInPicture) { side.onPhotoLook(ph) }
                    ToolKey("Change", Icons.Outlined.SwapHoriz) { side.onSwap(chosen) }
                    ToolKey("Copy", Icons.Outlined.ContentCopy) {
                        val d = ph.toMs - ph.fromMs
                        val at = minOf(ph.toMs, (total - d).coerceAtLeast(0))
                        val copy = ph.copy(id = ClipStore.newId(), fromMs = at, toMs = minOf(total, at + d))
                        ed.edit { copy(photos = photos + copy) }; ui.choose(Pick.Photo(copy.id)); ui.seek(copy.fromMs)
                    }
                    ToolKey("Delete", Icons.Outlined.Delete, negative = true) { ed.edit { copy(photos = photos.filterNot { it.id == ph.id }) }; ui.choose(null) }
                }
            }
            is Pick.Shot -> {
                val i = chosen.index
                ToolDone { ui.choose(null) }
                if (i in p.shots.indices) {
                    ToolKey("Earlier", Icons.Outlined.ChevronLeft, enabled = i > 0) { moveShot(ed, i, i - 1); ui.choose(Pick.Shot(i - 1)) }
                    ToolKey("Later", Icons.Outlined.ChevronRight, enabled = i < p.shots.lastIndex) { moveShot(ed, i, i + 1); ui.choose(Pick.Shot(i + 1)) }
                    ToolKey("Fill", Icons.Outlined.Crop, on = p.fill) { ed.edit { copy(fill = !fill) } }
                    ToolKey("Change", Icons.Outlined.SwapHoriz) { side.onSwap(chosen) }
                    ToolKey("Delete", Icons.Outlined.Delete, negative = true) { ed.edit { copy(shots = shots.filterIndexed { k, _ -> k != i }) }; ui.choose(null) }
                }
            }
            is Pick.Part -> {
                val i = chosen.index
                ToolDone { ui.choose(null) }
                if (i in p.parts.indices) {
                    val start = Cuts.startOf(p.parts, i); val end = start + p.parts[i].lengthMs
                    val inside = ui.t > start && ui.t < end
                    ToolKey("Split", StudioIcons.split, enabled = inside) { split(ed, ui) }
                    ToolKey("Volume", Icons.AutoMirrored.Outlined.VolumeUp) { ui.slider = StudioSlider.SOUND_VOLUME }
                    ToolKey("Cut before", StudioIcons.cutBefore, enabled = ui.t > 0) { cutBefore(ed, ui) }
                    ToolKey("Cut after", StudioIcons.cutAfter, enabled = ui.t < total) { cutAfter(ed, ui) }
                    ToolKey("Delete", Icons.Outlined.Delete, negative = true, enabled = Cuts.delete(p.parts, i) !== p.parts) {
                        ed.edit { withParts(Cuts.delete(parts, i)) }; ui.choose(null); ui.seek(start.coerceAtMost(Cuts.total(ed.project.parts)))
                    }
                }
            }
            Pick.Captions -> {
                val style = p.captions
                fun place(y: Float) { ed.edit { copy(captions = captions.copy(x = -1f, y = y)) } }
                ToolDone { ui.choose(null) }
                ToolKey("Top", Icons.Outlined.VerticalAlignTop, on = style.y == 0.14f) { place(0.14f) }
                ToolKey("Middle", Icons.Outlined.VerticalAlignCenter, on = style.y == 0.5f) { place(0.5f) }
                ToolKey("Bottom", Icons.Outlined.VerticalAlignBottom, on = style.y < 0 && style.x < 0) { place(-1f) }
                ToolKey("Bigger", Icons.Outlined.TextIncrease, enabled = style.scale < 1.6f) { ed.edit { copy(captions = captions.copy(scale = (captions.scale * 1.15f).coerceAtMost(1.6f))) } }
                ToolKey("Smaller", Icons.Outlined.TextDecrease, enabled = style.scale > 0.6f) { ed.edit { copy(captions = captions.copy(scale = (captions.scale / 1.15f).coerceAtLeast(0.6f))) } }
            }
            Pick.Music -> {
                val m = p.music
                ToolDone { ui.choose(null) }
                if (m != null) {
                    ToolKey("Change", Icons.Outlined.SwapHoriz, enabled = !loadingMusic) { onSong() }
                    ToolKey("Volume", Icons.AutoMirrored.Outlined.VolumeUp) { ui.slider = StudioSlider.MUSIC_VOLUME }
                    ToolKey("Starts at", Icons.Outlined.Schedule, enabled = m.lengthMs - total > 1000) { ui.slider = StudioSlider.MUSIC_START }
                    ToolKey(if (m.only) "Music only" else "Keep the clip's sound", if (m.only) Icons.Outlined.MusicNote else Icons.Outlined.GraphicEq, on = m.only) {
                        ed.edit { copy(music = m.copy(only = !m.only, volume = if (!m.only && m.volume < 0.6f) 1f else if (m.only) 0.3f else m.volume)) }
                    }
                    ToolKey("Lower for speech", Icons.Outlined.GraphicEq, on = m.duck && !m.only, enabled = !m.only) { ed.edit { copy(music = m.copy(duck = !m.duck)) } }
                    ToolKey("Fade", Icons.Outlined.Contrast, on = m.fade) { ed.edit { copy(music = m.copy(fade = !m.fade)) } }
                    ToolKey("Delete", Icons.Outlined.Delete, negative = true) { ed.edit { copy(music = null) }; ui.choose(null) }
                }
            }
            null -> when (ui.tab) {
                StudioCat.CANVAS -> {
                    ToolKey(if (p.fill) "Fill" else "Fit", if (p.fill) Icons.Outlined.Crop else Icons.Outlined.FitScreen, on = p.fill) { ed.edit { copy(fill = !fill) } }
                    if (video) ToolKey("Track subject", StudioIcons.track, on = p.track, state = if (p.track) "On" else "Off") {
                        val canvas = SubjectPlan.canvas(p)
                        val aspect = side.videoAspect ?: (16f / 9f)
                        when {
                            p.track -> { ed.edit { copy(track = false) }; ui.tracking?.stop() }
                            canvas == null || !SubjectPlan.cuts((aspect * 1080).toInt(), 1080, canvas) -> Director.toast(NOTHING_TO_FOLLOW)
                            ui.tracking?.finder?.available == false -> Director.toast(CANT_TRACK)
                            else -> ed.edit { copy(track = true) }
                        }
                    }
                    ToolLine()
                    if (video) ToolKey("As filmed", StudioIcons.shape(side.videoAspect ?: (16f / 9f)), on = p.shape == null) { ed.edit { copy(shape = null) } }
                    CANVAS_SHAPES.forEach { sh -> ToolKey(sh.label, StudioIcons.shape(sh.ratio), on = p.shape == sh || (!video && p.shape == null && sh == StudioExport.Shape.TALL)) { ed.edit { copy(shape = sh) } } }
                }
                StudioCat.TRIM -> {
                    val inside = p.parts.indices.any { i -> val s = Cuts.startOf(p.parts, i); ui.t > s && ui.t < s + p.parts[i].lengthMs }
                    ToolKey("Split", StudioIcons.split, enabled = inside) { split(ed, ui) }
                    ToolKey("Cut before", StudioIcons.cutBefore, enabled = ui.t > 0) { cutBefore(ed, ui) }
                    ToolKey("Cut after", StudioIcons.cutAfter, enabled = ui.t < total) { cutAfter(ed, ui) }
                    ToolKey("Cut out", Icons.Outlined.ContentCut) { ui.pause(); ui.cutMark = ui.t }
                    if (p.parts != side.plainParts && side.plainParts.isNotEmpty()) ToolKey("Bring back cuts", Icons.Outlined.Restore) {
                        ed.edit { withParts(side.plainParts) }; ui.seek(ui.t.coerceAtMost(Cuts.total(side.plainParts)))
                    }
                }
                StudioCat.PICTURE -> {
                    ToolKey("Add photos", Icons.Outlined.Add, main = true) { side.onAddPhotos() }
                    ToolKey("From recording", Icons.Outlined.LocalMovies, enabled = !side.fetching) { side.onFromRecording() }
                    if (!video) {
                        ToolKey(p.between.label, Icons.Outlined.Contrast, on = p.between != StudioExport.Between.CUT) {
                            ed.edit { copy(between = StudioExport.Between.entries[(between.ordinal + 1) % StudioExport.Between.entries.size]) }
                        }
                        ToolKey("Slow zoom", Icons.Outlined.ZoomIn, on = p.zoom) { ed.edit { copy(zoom = !zoom) } }
                    }
                }
                StudioCat.SOUND -> {
                    if (p.music == null) ToolKey("Add music", Icons.Outlined.Add, main = true, enabled = !loadingMusic) { onSong() }
                    else ToolKey("Music", Icons.Outlined.MusicNote, main = true) { ui.choose(Pick.Music) }
                    ToolKey("Clip volume", Icons.AutoMirrored.Outlined.VolumeUp) { ui.slider = StudioSlider.SOUND_VOLUME }
                    ToolKey("Edit audio", Icons.Outlined.GraphicEq) { ui.pause(); side.onEditAudio() }
                }
                StudioCat.CAPTIONS -> {} // [CaptionTools]
                StudioCat.WORDS -> {
                    ToolKey("Title", Icons.Outlined.TextFields, main = true) { addWords(ed, ui, "title") }
                    ToolKey("Lower third", Icons.AutoMirrored.Outlined.List) { addWords(ed, ui, "lower") }
                    ToolKey("Text", Icons.Outlined.Edit) { addWords(ed, ui, "text") }
                }
            }
        }
    }
}

/**
 * The Captions tab's tools: on or off, the look, where they are, and the page to change the lines. A clip with no captions
 * yet has its card's words and key here instead.
 */
@Composable
private fun CaptionTools(ed: StudioEditor, ui: StudioUi, side: StudioSide, shown: Boolean) {
    val from = side.captions
    val p = ed.project
    val card = from?.let { rememberCaptionCard(it.r, it.clip) }
    var setup by remember { mutableStateOf(false) }
    if (from == null || card == null || card.act != CaptionAct.EDIT) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(card?.title ?: "Captions", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                Text(card?.line ?: CAPTIONS_CANT, style = Type.body.copy(color = T.text2))
            }
            val act = card?.act
            if (from != null && act != null && card.key != null) PagePill(card.key) {
                // asked for from this project, so they show in it
                if (act != CaptionAct.CANCEL) ed.edit { copy(captions = captions.copy(on = true)) }
                captionDo(act, from.r, from.clip) { setup = true }
            }
        }
    } else ToolRow(fit = !bigText()) {
        ToolKey("Captions on", Icons.Outlined.Subtitles, on = p.captions.on, state = if (p.captions.on) "On" else "Off") { ed.edit { copy(captions = captions.copy(on = !captions.on)) } }
        ToolKey("Look", Icons.Outlined.TextFields, enabled = p.captions.on) { ui.choose(null); ui.panel = CaptionPanel.LOOK }
        ToolKey("Colours", Icons.Outlined.Palette, enabled = p.captions.on) { ui.choose(null); ui.panel = CaptionPanel.COLOURS }
        ToolKey("Place and size", Icons.Outlined.OpenWith, enabled = p.captions.on && shown) { ui.pause(); ui.choose(Pick.Captions) }
        ToolKey("Edit lines", Icons.Outlined.Edit) { openCaptionLines(side, ed.project, ui) }
    }
    if (setup) CaptionSetupSheet { setup = false }
}

/** A key with a picture instead of an icon (the photos to choose a thumbnail from). */
@Composable
private fun RowScope.PictureKey(label: String, bmp: ImageBitmap?, on: Boolean, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 64.dp, max = 96.dp).heightIn(min = 56.dp).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(if (on) T.secondaryContainer else Color.Transparent)
        .clickable(role = Role.RadioButton, onClick = onClick).semantics(mergeDescendants = true) { selected = on; contentDescription = "$label as the thumbnail" }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(40.dp, 28.dp).clip(RoundedCornerShape(6.dp)).background(T.raised).then(if (on) Modifier.border(2.dp, T.primary, RoundedCornerShape(6.dp)) else Modifier)) {
            bmp?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Text(label, style = Type.tiny.copy(color = if (on) T.onSecondaryContainer else T.text, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "Use this moment": the video's frame at the playhead as the thumbnail. */
@Composable
private fun RowScope.UseThisMoment(ed: StudioEditor, ui: StudioUi, side: StudioSide) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    ToolKey("Use this moment", Icons.Outlined.PhotoCamera, enabled = !busy) {
        val (i, fileMs) = Cuts.at(ed.project.parts, ui.t)
        val part = ed.project.parts.getOrNull(i) ?: return@ToolKey
        val src = side.sources[part.path] ?: run { Director.toast("This part of the video isn't on the phone."); return@ToolKey }
        busy = true
        scope.launch {
            val path = withContext(Dispatchers.IO) {
                runCatching {
                    val m = MediaMetadataRetriever()
                    val bmp = try { m.setDataSource(src.file.path); m.getFrameAtTime((fileMs - src.fromMs) * 1000, MediaMetadataRetriever.OPTION_CLOSEST) } finally { m.release() }
                    val dir = StudioProjects.mediaFolder() ?: return@runCatching null
                    val f = File(dir, "cover-${ClipStore.newId()}.jpg")
                    f.outputStream().use { bmp!!.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    f.path
                }.getOrNull()
            }
            busy = false
            if (path == null) Director.toast("Couldn't take that moment from the video.") else ed.edit { copy(cover = path) }
        }
    }
}

/** Moves shot [from] to [to]; the lengths stay with their photos. */
internal fun moveShot(ed: StudioEditor, from: Int, to: Int) {
    val p = ed.project
    if (from !in p.shots.indices || to !in p.shots.indices || from == to) return
    val now = StudioExport.durations(Cuts.total(p.parts), p.shots.map { it.weight })
    val list = p.shots.mapIndexed { j, s -> s.copy(weight = now[j].toFloat()) }.toMutableList()
    list.add(to, list.removeAt(from))
    ed.edit { copy(shots = list) }
}

private fun split(ed: StudioEditor, ui: StudioUi) {
    val now = Cuts.split(ed.project.parts, ui.t)
    if (now === ed.project.parts) { Director.toast("Too close to the end of a part to split it."); return }
    ed.edit { withParts(now) }
    ui.choose(Pick.Part(Cuts.at(now, ui.t).first))
}

private fun cutBefore(ed: StudioEditor, ui: StudioUi) {
    val now = Cuts.cutRange(ed.project.parts, 0, ui.t)
    if (now === ed.project.parts) { Director.toast("That would leave less than a second."); return }
    ed.edit { withParts(now) }; ui.choose(null); ui.seek(0)
}

private fun cutAfter(ed: StudioEditor, ui: StudioUi) {
    val total = Cuts.total(ed.project.parts)
    val now = Cuts.cutRange(ed.project.parts, ui.t, total)
    if (now === ed.project.parts) { Director.toast("That would leave less than a second."); return }
    ed.edit { withParts(now) }; ui.choose(null); ui.seek(ui.t.coerceAtMost(Cuts.total(now)))
}

/** A slider in the tool row's place: the sound changes while it is dragged, and the whole drag is one step. */
@Composable
private fun StudioSliderRow(ed: StudioEditor, ui: StudioUi, which: StudioSlider, total: Long) {
    val p = ed.project
    val m = p.music
    val done = { ed.commit(); ui.slider = null }
    when (which) {
        StudioSlider.SOUND_VOLUME -> ToolSlider("Clip sound volume", p.soundVolume, 0f..1.5f, "${(p.soundVolume * 100).roundToInt()}%",
            onChange = { v -> ed.drag { copy(soundVolume = (v * 20).roundToInt() / 20f) } }, onDone = done, onChangeFinished = { ed.commit() })
        StudioSlider.MUSIC_VOLUME -> if (m != null) ToolSlider("Music volume", m.volume, 0f..1f, "${(m.volume * 100).roundToInt()}%",
            onChange = { v -> ed.drag { copy(music = music?.copy(volume = v)) } }, onDone = done, onChangeFinished = { ed.commit() }) else LaunchedEffect(Unit) { ui.slider = null }
        StudioSlider.MUSIC_START -> if (m != null) {
            val room = (m.lengthMs - total).coerceAtLeast(1)
            ToolSlider("The song starts at", m.startMs.toFloat(), 0f..room.toFloat(), editorLength(m.startMs),
                onChange = { v -> ed.drag { copy(music = music?.copy(startMs = (v / 1000).roundToInt() * 1000L)) } }, onDone = done, onChangeFinished = { ed.commit() })
        } else LaunchedEffect(Unit) { ui.slider = null }
    }
}

/**
 * The Export sheet. For a video, where it goes: in place of the one on the phone, or a separate file. Then the thumbnail, and for a
 * new file its name and size. The bright key stays in sight under what scrolls; a separate file shows its progress there.
 */
@Composable
private fun ExportSheet(ed: StudioEditor, ui: StudioUi, side: StudioSide, bitmaps: Map<String, ImageBitmap>, total: Long, progress: Int?,
                        onExport: () -> Unit, onStop: () -> Unit, onDismiss: () -> Unit) {
    val p = ed.project
    val video = p.kind == StudioProject.VIDEO
    val replace = side.replace != null && ui.replace
    val busy = progress != null
    // replacing was asked for with nothing to replace it with
    var unchanged by remember(p, replace) { mutableStateOf(false) }
    MockSheet(onDismiss, scroll = false) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val bits = listOfNotNull(clipLength(total),
                if (video) "the video" else "${p.shots.size} photo" + (if (p.shots.size == 1) "" else "s"),
                "${p.photos.size} photo".takeIf { p.photos.isNotEmpty() }?.let { it + if (p.photos.size == 1) "" else "s" },
                dev.sharptalons.obsdirector.core.VideoEdit.additions(p.words, emptyList(), emptyList()).joinToString(", ").takeIf { it.isNotEmpty() },
                p.music?.let { if (it.only) "music only" else "music under the clip" })
            SheetTitle("Export", bits.joinToString(" · "))
            if (side.replace != null) {
                Lab("Where it goes")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptCard("Replace the video on this phone", if (projectCaptions(side.captions, p).isEmpty()) "The one the PC made is kept, so Start again still works"
                        else "Without the captions", ui.replace) { if (!busy) ui.replace = true }
                    OptCard("A separate file", "A new file in ${dev.sharptalons.obsdirector.core.SavedFiles.where(androidx.compose.ui.platform.LocalContext.current, dev.sharptalons.obsdirector.core.SavedFiles.STUDIO)}. The video on this phone stays as it is.", !ui.replace) { if (!busy) ui.replace = false }
                }
            }
            // the thumbnail, where there is one to choose: a video's moment, or a photo
            val pics = (p.shots.map { it.path } + p.photos.sortedBy { it.fromMs }.map { it.path }).distinct()
            if (video || pics.isNotEmpty() || p.cover.isNotBlank()) {
                Lab("Thumbnail")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ToolKey("First picture", Icons.Outlined.Image, on = p.cover.isBlank()) { ed.edit { copy(cover = "") } }
                    pics.forEachIndexed { i, path -> PictureKey("Photo ${i + 1}", bitmaps[path], on = p.cover == path) { ed.edit { copy(cover = path) } } }
                    if (video) UseThisMoment(ed, ui, side)
                }
            }
            if (!replace) NewFile(ed, side, total, busy)
        }
        ui.tracking?.progress?.takeIf { progress != null }?.let { Text("Finding the person · $it%", style = Type.body.copy(color = T.text2, fontFeatureSettings = "tnum")) }
        if (progress != null && !replace) {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite; contentDescription = "Making the video, $progress percent" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Making the video · $progress%", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f))
                    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = onStop).padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center) { Text("Stop", style = Type.body.copy(color = T.primary, fontWeight = FontWeight.Medium)) }
                }
                LinearProgressIndicator({ progress / 100f }, Modifier.fillMaxWidth().height(8.dp).clip(CircleShape), color = T.primary, trackColor = T.raised)
            }
        } else {
            if (unchanged) Text("Nothing has changed yet.", style = Type.body.copy(color = Tints.amber.ink),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            MainButton(if (replace) "Replace video" else "Export", if (replace) Icons.Outlined.Check else Icons.Outlined.FileDownload, height = 56.dp,
                enabled = !side.loading && !busy) {
                if (!replace) onExport() else if (side.replace()) ui.exportOpen = false else unchanged = true
            }
        }
    }
}

/** A new file's name and size, and where it goes. */
@Composable
private fun NewFile(ed: StudioEditor, side: StudioSide, total: Long, busy: Boolean) {
    val p = ed.project
    Lab("File name")
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(T.sunken).border(2.dp, T.primary, RoundedCornerShape(12.dp))
        .padding(start = 14.dp, end = if (p.fileName.isNotEmpty() && !busy) 4.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(p.fileName, { ed.setFileName(it.take(100)) }, Modifier.weight(1f).semantics { contentDescription = "File name" },
            enabled = !busy, singleLine = true, textStyle = Type.bodyLarge.copy(color = T.text), cursorBrush = SolidColor(T.primary))
        Text(".mp4", style = Type.body.copy(color = T.muted))
        if (p.fileName.isNotEmpty() && !busy) Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { ed.setFileName("") }
            .semantics { contentDescription = "Clear the file name" }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Close, null, tint = T.muted, modifier = Modifier.size(18.dp))
        }
    }
    Lab("Size")
    val (fw, fh) = side.sizeOf(p, false); val (sw, sh) = side.sizeOf(p, true)
    fun bytes(small: Boolean) = p.shape?.let { StudioExport.estimateBytes(total, it, small) } ?: ((if (small) 1_500_000L else 8_000_000L) + 128_000L) * total / 8000
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OptCard("Full size", "$fw × $fh · about ${StudioExport.sizeLabel(bytes(false))}", !p.small) { if (!busy) ed.edit { copy(small = false) } }
        OptCard("WhatsApp size", "$sw × $sh · about ${StudioExport.sizeLabel(bytes(true))}", p.small) { if (!busy) ed.edit { copy(small = true) } }
    }
    Text("Saved in ${dev.sharptalons.obsdirector.core.SavedFiles.where(androidx.compose.ui.platform.LocalContext.current, dev.sharptalons.obsdirector.core.SavedFiles.STUDIO)}. If that name is taken, it gets (2) after it.", style = Type.meta)
}

/** The picture alone on black, with play, the time and a line to scrub along; it turns with the phone, and Back leaves. */
@Composable
private fun StudioFullScreen(ed: StudioEditor, ui: StudioUi, side: StudioSide, bitmaps: Map<String, ImageBitmap>, total: Long, captions: List<CaptionLine>) {
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            StudioPicture(ed, ui, side, bitmaps, Modifier.fillMaxSize(), full = true, captions = captions)
            Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { EditorIconButton(Icons.Outlined.Close, "Leave full screen") { ui.fullScreen = false } }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val playing = ui.playing
            EditorIconButton(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Play") {
                if (playing) ui.pause() else ui.player?.play()
            }
            Text(editorClock(ui.t), style = Type.mono.copy(fontSize = 13.sp), modifier = Modifier.padding(horizontal = 8.dp))
            Slider(ui.t.toFloat().coerceIn(0f, total.toFloat()), { ui.seek(it.toLong()) }, valueRange = 0f..total.toFloat().coerceAtLeast(1f),
                colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised),
                modifier = Modifier.weight(1f).semantics { contentDescription = if (ed.project.kind == StudioProject.VIDEO) "Where in the video" else "Where in the clip" })
            Text(editorLength(total), style = Type.mono.copy(fontSize = 13.sp, color = T.muted), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** The words sheet: Title, Lower third or Text, their look, and when they show. */
@Composable
internal fun WordSheet(b: WordBlock, total: Long, isNew: Boolean, onDone: (WordBlock) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit,
                       onTyped: (WordBlock) -> Unit = {}) {
    val context = LocalContext.current
    var text by remember { mutableStateOf(b.text) }
    var line2 by remember { mutableStateOf(b.line2) }
    var look by remember { mutableStateOf(b.look) }
    var from by remember { mutableLongStateOf(b.fromMs) }
    var to by remember { mutableLongStateOf(b.toMs) }
    val first = minOf(total, if (b.kind == "title") 5000L else 8000L)
    var shows by remember { mutableStateOf(when { from == 0L && to >= total -> "Whole clip"; from == 0L && to == first -> "First ${first / 1000} s"; else -> "Choose" }) }
    val names = remember { LowerNames.all(context) }
    // what is in the box, as it is typed: kept until it is confirmed or thrown away
    LaunchedEffect(text, line2, look, from, to) { onTyped(b.copy(text = text, line2 = line2, look = look, fromMs = from, toMs = to)) }
    MockSheet(onDismiss) {
        SheetTitle(b.label)
        Lab(if (b.kind == "lower") "Name" else "Words")
        SheetField(text, { text = it.take(80) })
        if (b.kind == "lower") {
            if (names.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                names.forEach { n -> FilterChipM(n, n == text) { text = n } }
            }
            Lab("Second line")
            SheetField(line2, { line2 = it.take(80) }, placeholder = "Optional")
        }
        Lab("Look")
        Seg(listOf("blue" to "Church blue", "white" to "White", "plain" to "Plain text"), look) { look = it }
        Lab("Shows")
        Seg(listOf("First ${first / 1000} s" to "First ${first / 1000} s", "Whole clip" to "Whole clip", "Choose" to "Choose"), shows) {
            shows = it
            when (it) { "Whole clip" -> { from = 0; to = total }; "Choose" -> {}; else -> { from = 0; to = first } }
        }
        if (shows == "Choose") {
            RangeSlider(value = from.toFloat()..to.toFloat(), onValueChange = { r -> from = r.start.toLong(); to = maxOf(r.start.toLong() + 500, r.endInclusive.toLong()) },
                valueRange = 0f..total.toFloat(), colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised))
            Text(clipLength(from) + " to " + clipLength(to), style = Type.meta)
        }
        MainButton(if (isNew) "Add" else "Done", if (isNew) Icons.Outlined.Add else Icons.Outlined.Check, height = 52.dp, enabled = text.isNotBlank()) {
            onDone(b.copy(text = text.trim(), line2 = line2.trim(), look = look, fromMs = from, toMs = to.coerceAtMost(total)))
        }
        if (!isNew) DangerLink("Delete ${b.label.lowercase()}", onDelete)
    }
}

/** The video just made, playing here: Share it, or go back to the studio as it was. */
@Composable
internal fun Viewer(made: Made, ratio: Float, onShare: () -> Unit, onEdit: () -> Unit) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    val focus = remember { PlayFocus(playing = { playing }, pause = { view?.pause(); playing = false }, play = { view?.start(); playing = true }) }
    LaunchedEffect(playing) { while (playing) { view?.let { pos = it.currentPosition.toLong() }; delay(100) } }
    DisposableEffect(Unit) { onDispose { focus.release(); runCatching { view?.stopPlayback() } } }
    Column(Modifier.fillMaxSize().background(T.ground).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onEdit).semantics { contentDescription = "Back to Clip Studio" },
                contentAlignment = Alignment.Center) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, tint = T.text) }
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }) {
                Text("Your video", style = Type.meta.copy(color = T.text2))
                Text(made.name, style = Type.cardTitle.copy(fontSize = 17.sp, fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(factory = { ctx ->
                VideoView(ctx).apply {
                    setAudioFocusRequest(android.media.AudioManager.AUDIOFOCUS_NONE) // [focus] sees to it
                    setVideoURI(made.uri ?: Uri.fromFile(made.file))
                    setOnPreparedListener { mp -> duration = mp.duration.toLong(); seekTo(1) }
                    setOnCompletionListener { focus.release(); playing = false; pos = duration }
                    view = this
                }
            }, modifier = Modifier.wrapContentSize().aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1f))
            if (!playing) Box(Modifier.size(64.dp).clip(CircleShape).background(T.ground.copy(alpha = 0.72f))
                .clickable(role = Role.Button) { view?.let { if (focus.ask()) { if (pos >= duration - 100) it.seekTo(0); it.start(); playing = true } } }
                .semantics { contentDescription = "Play" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.PlayArrow, null, tint = Color.White, modifier = Modifier.size(32.dp))
            } else Box(Modifier.fillMaxSize().clickable(onClickLabel = "Pause", role = Role.Button) { focus.paused(); view?.pause(); playing = false }
                .semantics { contentDescription = "Pause" })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(editorLength(pos), style = Type.monoSmall.copy(color = T.muted))
            Slider(pos.toFloat(), { v -> pos = v.toLong(); view?.seekTo(v.toInt()) }, valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = "Where in the video" },
                colors = SliderDefaults.colors(thumbColor = T.primary, activeTrackColor = T.primary, inactiveTrackColor = T.raised))
            Text(editorLength(duration), style = Type.monoSmall.copy(color = T.muted))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.TaskAlt, null, tint = Tints.ok.ink, modifier = Modifier.size(18.dp))
            Text(made.about, style = Type.body.copy(color = Tints.ok.ink), modifier = Modifier.padding(start = 8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton("Share", Icons.Outlined.Share, Modifier.weight(1f), height = 56.dp, onClick = onShare)
            OutlineButton("Keep editing", Icons.Outlined.Edit, Modifier.weight(1f), height = 56.dp, onClick = onEdit)
        }
    }
}

/** A small line under the top bar: what can't be done and why, with what can be done instead. */
@Composable
internal fun StudioNote(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Tints.amber.bg)
        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = Type.meta.copy(color = Tints.amber.ink), modifier = Modifier.weight(1f))
        if (action != null) Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center) { Text(action, style = Type.body.copy(color = Tints.amber.ink, fontWeight = FontWeight.SemiBold)) }
    }
}

/** While something loads (the clip's sound being cut): a small spinner with what is happening. */
@Composable
internal fun StudioBusy(text: String) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(16.dp), color = T.primary, strokeWidth = 2.dp)
        Text(text, style = Type.meta, modifier = Modifier.padding(start = 8.dp))
    }
}

/** A lane of the timeline: where it starts under the ruler, and how much room it takes. */
internal data class StudioLane(val kind: StudioLayerKind, val top: Dp, val height: Dp)

internal fun studioLanes(p: StudioProject, captions: Boolean = false): List<StudioLane> {
    val video = p.kind == StudioProject.VIDEO
    val out = ArrayList<StudioLane>()
    var top = 0.dp
    var emptyBefore = false
    // a sound project has no video to show a lane of
    val kept = p.layers.ifEmpty { defaultLayers() }.filter { video || it.kind != StudioLayerKind.VIDEO }.toMutableList()
    // the captions are the clip's, not a layer of the project: their lane sits above the words
    if (captions) kept.add(kept.indexOfFirst { it.kind == StudioLayerKind.WORDS }.coerceAtLeast(0), LayerOf(0, StudioLayerKind.CAPTIONS))
    for (l in kept) {
        // a lane with only its Add tile is all margin and tile: it needs no gap beside it
        val empty = when (l.kind) {
            StudioLayerKind.WORDS -> p.words.isEmpty()
            StudioLayerKind.PHOTOS -> if (video) p.photos.isEmpty() else p.shots.isEmpty()
            StudioLayerKind.MUSIC -> p.music == null
            else -> false
        }
        // a filled lane thinner than its icon at the side keeps the gap, so the icons don't crowd
        val thinBefore = !emptyBefore && out.isNotEmpty() && out.last().height < TimelineMetrics.GUTTER
        if (out.isNotEmpty() && (!empty && !emptyBefore || thinBefore)) top += TimelineMetrics.GAP
        val h = if (empty) TimelineMetrics.ADD_TOUCH else TimelineMetrics.laneHeight(l.kind)
        out += StudioLane(l.kind, top, h)
        top += h
        emptyBefore = empty
    }
    return out
}

/** How far the lanes reach: an Add tile at the end brings its own margin, a filled lane gets a gap under it. */
internal fun lanesEnd(lanes: List<StudioLane>): Dp =
    lanes.lastOrNull()?.let { it.top + it.height + if (it.height == TimelineMetrics.ADD_TOUCH) 0.dp else TimelineMetrics.GAP } ?: 0.dp

/** How tall the timeline wants to be for [p]'s lanes (it scrolls when it gets less). */
internal fun studioTimelineHeight(p: StudioProject, captions: Boolean = false) = TimelineMetrics.RULER + lanesEnd(studioLanes(p, captions))
