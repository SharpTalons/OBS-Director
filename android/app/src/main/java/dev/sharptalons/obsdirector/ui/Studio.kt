@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.ui

import android.graphics.Bitmap
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.PhoneVideos
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LastPage
import androidx.compose.material.icons.outlined.FirstPage
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.AddedVideo
import androidx.compose.material.icons.outlined.VideoCall
import androidx.compose.material.icons.outlined.AddPhotoAlternate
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
import dev.sharptalons.obsdirector.core.Languages
import dev.sharptalons.obsdirector.core.CaptionStyle
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.CaptionTracks
import dev.sharptalons.obsdirector.core.ExportFiles
import dev.sharptalons.obsdirector.core.TrackLine
import dev.sharptalons.obsdirector.core.TrackState
import dev.sharptalons.obsdirector.core.Translator
import dev.sharptalons.obsdirector.core.CaptionLayer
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
import dev.sharptalons.obsdirector.audio.Loud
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
import kotlinx.coroutines.flow.first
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
    /** a sound that was unlinked from its picture ([SoundPart.id]) */
    data class Sound(val id: String) : Pick
    /** a caption line on its lane */
    data class Line(val id: String) : Pick
    /** the captions on the picture: their place and size */
    data object Captions : Pick
}

/** What a part's path stands for: [file], whose first moment is [fromMs] in the part's times, and is [lengthMs] long. */
internal data class StudioSource(val file: File, val fromMs: Long, val lengthMs: Long)

/** The sliders that can take the tool row's place. */
internal enum class StudioSlider { MUSIC_START }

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
    /** the lane whose head was tapped last */
    var lane by mutableStateOf<String?>(null)
    /** the Add video sheet is open */
    var addingVideo by mutableStateOf(false)
    /** an audio lane's tools show its fades instead of its level */
    var fading by mutableStateOf(false)
    /** each video file's width over height and frame size, as they are read; and the files that aren't on the phone */
    val sizes = mutableStateMapOf<String, Pair<Int, Int>>()
    var missing by mutableStateOf(emptySet<String>())
    /** the source each caption line shown is of */
    var captionSources: Map<String, String> = emptyMap()
    /** the second languages the project has, and their lines that are behind the first captions' words */
    var languages by mutableStateOf(emptyList<String>())
    var stale by mutableStateOf(emptyMap<String, StaleLine>())
    /** the captions being styled: "" the captions themselves, else a second language */
    var captionLang by mutableStateOf("")

    /** The shape of [p]'s own frame: its first video's, else what the studio [side] says. */
    fun videoAspect(p: StudioProject, side: StudioSide): Float? =
        VideoEdit.firstVideo(p.parts)?.let { sizes[it.path] }?.let { (w, h) -> w.toFloat() / h.coerceAtLeast(1) } ?: side.videoAspect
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
    /** what everything is turned down by where the sounds together would clip, as the preview has it */
    var mix: FloatArray = FloatArray(0)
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
    /** the Move tool: the places of the parts being moved; null: not moving */
    var moving by mutableStateOf<IntRange?>(null)
    /** unlinked captions are dragged all together, not one line at a time */
    var allLines by mutableStateOf(false)
    fun choose(p: Pick?) { chosen = p; slider = null; lane = null; moving = null }
}

/** Where a studio's captions come from: its clip, and the session time of a part's first moment (null: it has none). */
internal class StudioCaptions(val r: Recording, val clip: Clip, val sessionAt: (VideoPart) -> Long?)

/** The captions' clip of an added video, and its parts' session times; null from the gallery, or once its clip is gone. */
internal fun addedCaptions(a: AddedVideo, recordings: List<Recording>): StudioCaptions? {
    val r = recordings.firstOrNull { it.file == a.clip.substringBefore('|') } ?: return null
    val c = r.clips.firstOrNull { it.id == a.clip.substringAfter('|') } ?: return null
    return StudioCaptions(r, c) { part -> if (part.fileMs >= 0) r.fromObsFile(a.obsFile, part.fileMs) else null }
}

/** Where the captions of source [src] of [p] come from: [own] for the clip's own, else the added video's clip. */
private fun captionsFrom(own: StudioCaptions?, p: StudioProject, src: String, recordings: List<Recording>): StudioCaptions? =
    if (src.isEmpty()) own else p.added.firstOrNull { it.id == src }?.let { addedCaptions(it, recordings) }

/** Every video's captions as project [p] shows them, in its time: none when it has them off. */
internal fun heardCaptions(own: StudioCaptions?, p: StudioProject, recordings: List<Recording> = ClipStore.recordings.value,
                           of: (String) -> Captions? = CaptionStore::of): List<Layers.Heard> = Layers.captionsOf(p) { src ->
    captionsFrom(own, p, src, recordings)?.let { from -> of(from.clip.id)?.let { Layers.CaptionSource(it.lines, sessionAt = from.sessionAt) } }
}

internal fun projectCaptions(from: StudioCaptions?, p: StudioProject): List<CaptionLine> = heardCaptions(from, p).map { it.line }

private fun captionSource(own: StudioCaptions?, p: StudioProject, recordings: List<Recording>, of: (String) -> Captions?): (String) -> Layers.CaptionSource? = { src ->
    captionsFrom(own, p, src, recordings)?.let { from -> of(from.clip.id)?.let { Layers.CaptionSource(it.lines, it, from.sessionAt) } }
}

/** A translation behind its words: which, and what is said ("English changed"). */
internal data class StaleLine(val clip: String, val lang: String, val line: String, val says: String)

/** The second languages of [p] and their lines, in its time. */
internal class SecondLines(val languages: List<String>, val heard: List<Layers.Heard>, val stale: Map<String, StaleLine>)

internal fun secondLines(own: StudioCaptions?, p: StudioProject, recordings: List<Recording> = ClipStore.recordings.value,
                         of: (String) -> Captions? = CaptionStore::of): SecondLines {
    val source = captionSource(own, p, recordings, of)
    val languages = Layers.languagesOf(p, source)
    val heard = languages.flatMap { Layers.secondOf(p, it, source) }
    val behind = HashMap<String, Set<String>>()
    val stale = heard.mapNotNull { h ->
        val from = captionsFrom(own, p, h.src, recordings) ?: return@mapNotNull null
        val c = of(from.clip.id) ?: return@mapNotNull null
        val ids = behind.getOrPut("${h.src}|${h.lang}") {
            val track = CaptionTracks.track(c, h.lang) ?: return@getOrPut emptySet()
            track.lines.filter { CaptionTracks.state(c, track, it) == TrackState.STALE }.mapTo(HashSet()) { it.id }
        }
        val line = Layers.trackLineId(h.line.id)
        if (line !in ids) null else h.line.id to StaleLine(from.clip.id, h.lang, line, "${Languages.name(c.language)} changed")
    }.toMap()
    return SecondLines(languages, heard, stale)
}

/** What the video of [p] has besides the captions themselves: each second language that is on, with its own look. */
internal fun secondLayers(own: StudioCaptions?, p: StudioProject): List<CaptionLayer> {
    val second = secondLines(own, p)
    val seen = Layers.visible(p)
    return second.languages.map { lang ->
        CaptionLayer(second.heard.filter { it.lang == lang }.map { it.line }, Layers.styleOf(seen, lang), lang)
    }.filter { it.style.on && it.lines.isNotEmpty() }
}

/** The languages of the captions in the video of [p], by name: "English", "French". */
internal fun languagesIn(own: StudioCaptions?, p: StudioProject, of: (String) -> Captions? = CaptionStore::of): List<String> {
    val seen = Layers.visible(p)
    val recordings = ClipStore.recordings.value
    val first = heardCaptions(own, seen, recordings, of).mapNotNull { h -> captionsFrom(own, p, h.src, recordings)?.let { of(it.clip.id)?.language } }
    return (first + secondLayers(own, p).map { it.lang }).distinct().map(Languages::name)
}

/** The look a new second language starts with: the one the person last gave one. Kept apart from the captions' own. */
internal object SecondLook {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; coerceInputValues = true }

    fun get(context: android.content.Context): CaptionStyle? = context.getSharedPreferences("studio", 0).getString("secondLook", null)
        ?.let { runCatching { json.decodeFromString(CaptionStyle.serializer(), it) }.getOrNull() }

    fun keep(context: android.content.Context, style: CaptionStyle) {
        // (whether it shows is each project's own)
        context.getSharedPreferences("studio", 0).edit { putString("secondLook", json.encodeToString(CaptionStyle.serializer(), style.copy(on = true))) }
    }
}

/** A change of the look of the captions in [lang] ("" the captions themselves). */
internal fun StudioEditor.style(lang: String, change: CaptionStyle.() -> CaptionStyle) =
    edit { Layers.withStyle(this, lang, Layers.styleOf(this, lang).change()) }

internal fun StudioEditor.dragStyle(lang: String, change: CaptionStyle.() -> CaptionStyle) =
    drag { copy(captions = Layers.withStyle(this, lang, Layers.styleOf(this, lang).change()).captions,
        second = Layers.withStyle(this, lang, Layers.styleOf(this, lang).change()).second) }

/**
 * From a studio to the captions page at the moment being looked at, [line] open when its words were tapped; closing it
 * comes back to the same moment. The page shows them as this project does.
 */
internal fun openCaptionLines(side: StudioSide, p: StudioProject, ui: StudioUi, line: String? = null,
                              lang: String = line?.let(Layers::langOf).orEmpty()) {
    // a language without a line of its own chosen: the clip of one of its lines
    val src = (line ?: ui.captionSources.keys.firstOrNull { lang.isNotEmpty() && Layers.langOf(it) == lang })?.let { ui.captionSources[it] }.orEmpty()
    val from = captionsFrom(side.captions, p, src, ClipStore.recordings.value) ?: return
    ui.pause()
    ClipStudioing.startAt = StudioCat.CAPTIONS
    ClipStudioing.backAt = ui.t
    CaptionsEditing.open(from.r, from.clip, p.captions.copy(on = true), CaptionVideo.clipMoment(from.clip, p.parts, { if (it.src == src) from.sessionAt(it) else null }, ui.t), line?.let(Layers::trackLineId), lang.ifEmpty { null }, p.second)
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
/**
 * What is said of a file [p]'s export needs and hasn't got or can't read (null: all are fine), looked at off the main
 * thread. [sound] is the clip's own sound file.
 */
internal suspend fun unusableFiles(context: android.content.Context, p: StudioProject, side: StudioSide?, sound: File? = side?.sources?.get("")?.file): String? =
    withContext(Dispatchers.IO) {
        ExportFiles.unusable(p, { part -> side?.let { videoName(p, it, part) } ?: p.added.firstOrNull { it.id == part.src }?.name ?: File(part.path).name },
            sound?.let { it.path to "the clip's sound" }) { path, kind -> ExportFiles.check(context, path, kind) }
    }

/** The parts of [p], its unlinked sounds as parts too: every file it needs. */
private fun filesOf(p: StudioProject): List<VideoPart> = p.parts + p.freed.map { VideoPart(it.path, it.fromMs, it.toMs, src = it.src) }

/** The lines that say what the lanes leave out of the video: "Hidden: Text 1", "Muted: Audio 2 (Choir)", "Only Audio 2 (Choir) is heard". */
internal fun leftOut(p: StudioProject, side: StudioSide, captions: Boolean, languages: List<String> = emptyList()): List<String> =
    leftOut(p, studioRows(p, captions, languages = languages).filter { !it.hint }) { laneName(p, side, it) }

internal fun leftOut(p: StudioProject, rows: List<StudioLane>, name: (StudioLane) -> String): List<String> {
    fun said(l: StudioLane) = l.label + name(l).let { if (it.isEmpty()) "" else " ($it)" }
    fun all(list: List<String>) = if (list.size < 2) list.joinToString() else list.dropLast(1).joinToString(", ") + " and " + list.last()
    val sounds = rows.filter { it.group == LaneGroup.AUDIO }
    val hidden = rows.filter { it.group != LaneGroup.AUDIO && it.key in p.hidden }
    val muted = sounds.filter { Layers.trackOf(p, it.key).mute }
    val only = sounds.filter { Layers.trackOf(p, it.key).only }
    val heard = only - muted.toSet()
    return listOfNotNull(
        hidden.takeIf { it.isNotEmpty() }?.let { "Hidden: " + it.joinToString(", ", transform = ::said) },
        muted.takeIf { it.isNotEmpty() }?.let { "Muted: " + it.joinToString(", ", transform = ::said) },
        only.takeIf { it.isNotEmpty() }?.let { if (heard.isEmpty()) "No sound: what is heard alone is muted" else "Only " + all(heard.map(::said)) + if (heard.size == 1) " is heard" else " are heard" },
    )
}

/** The first line of a lane's tools: "Audio 2 · Choir · 70%", "Text 1". */
internal fun laneTitle(p: StudioProject, side: StudioSide, l: StudioLane): String =
    if (l.group != LaneGroup.AUDIO) listOf(l.label, laneName(p, side, l), if (l.key in p.hidden) "hidden" else "").filter { it.isNotEmpty() }.joinToString(" · ")
    else listOf(l.label, laneName(p, side, l), "${(Layers.trackOf(p, l.key).volume * 100).roundToInt()}%", if (Layers.trackOf(p, l.key).mute) "muted" else "")
        .filter { it.isNotEmpty() }.joinToString(" · ")

/** What is said when videos of the project aren't on the phone: which, and what to do. */
internal fun goneWords(p: StudioProject, side: StudioSide, gone: List<VideoPart>): String {
    val names = gone.map { videoName(p, side, it) }.distinct()
    return names.joinToString(" and ") + (if (names.size == 1) " isn't" else " aren't") + " on this phone. Delete it from the video to export."
}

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

    // which of the parts' files are gone, and the videos' sizes: read off the main thread
    val paths = (p.parts.map { it.path } + p.freed.map { it.path }).filter { it.isNotEmpty() }.toSet()
    LaunchedEffect(paths) { ui.missing = withContext(Dispatchers.IO) { paths.filter { !File(it).exists() }.toSet() } }
    val videoPaths = p.parts.filter { !VideoEdit.isPicture(it) }.map { it.path }.toSet()
    LaunchedEffect(videoPaths) {
        for (path in videoPaths) if (path !in ui.sizes) withContext(Dispatchers.IO) { if (File(path).exists()) VideoEdit.sizeOf(path, false) else null }?.let { ui.sizes[path] = it }
    }

    // an added video that came anew from the PC, or was saved over, is carried on with
    val phoneVideos by PhoneVideos.videos.collectAsState()
    LaunchedEffect(phoneVideos, paths, ui.missing) {
        val had = ed.project
        if (had.added.none { it.clip.isNotEmpty() }) return@LaunchedEffect
        val now = withContext(Dispatchers.IO) { mendAdded(had, phoneVideos.values, ClipStore.recordings.value) }
        if (now != had && ed.project === had) ed.mend { now }
    }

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
    fun filmed(parts: List<VideoPart>) = parts.filter { !VideoEdit.isPicture(it) }
    LaunchedEffect(tracked != null, p.parts, p.follows) { if (tracked != null) tracking.find(filmed(p.parts), p.follows, ::trackingOff) else tracking.stop() }
    val lost = if (tracked == null) emptyList() else SubjectPlan.lostSpans(p.parts) { tracking.track(it, tracked, p.follows) }

    // the preview: the parts played gaplessly, the song with them
    val player = remember { runCatching { StudioPlayer(context) }.onFailure { dev.sharptalons.obsdirector.core.AppLog.w("studio", "No preview player: ${it.message}") }.getOrNull() }
    DisposableEffect(player) { ui.player = player; onDispose { ui.player = null; player?.release() } }
    // the parts the player has now: while a finger trims (or a slider moves) they stay, and the picture shows the moment by a
    // seek; the new parts are built once, when the gesture ends
    val loaded = remember { arrayOfNulls<List<VideoPart>>(1) }
    val dragging = ed.dragging
    val heardPlan = remember(p.parts, p.freed, p.tracks, p.soundVolume, p.music, p.added) { Layers.audioPlan(p) }
    // the unlinked sounds, each row without overlaps played by a player of its own (built when a drag ends)
    LaunchedEffect(player, heardPlan, side.sources, dragging) {
        val pl = player ?: return@LaunchedEffect
        if (dragging) return@LaunchedEffect
        pl.setTracks(Layers.rows(heardPlan.filter { it.freed }).map { row ->
            var at = 0L
            row.flatMap { s ->
                val src = side.sources[s.path]
                val gap = StudioPlayer.Piece(null, 0, s.atMs - at)
                at = s.atMs + (s.toMs - s.fromMs)
                listOf(gap) + if (src == null) listOf(StudioPlayer.Piece(null, 0, s.toMs - s.fromMs))
                    else StudioPlayer.Piece.within(src.file, s.fromMs - src.fromMs, s.toMs - src.fromMs, src.lengthMs)
            }
        })
    }
    LaunchedEffect(p.parts, side.sources, dragging, ui.missing) {
        val pl = player ?: return@LaunchedEffect
        val had = loaded[0]
        if (dragging && had != null) {
            if (had != p.parts && !pl.playing) Cuts.carry(ui.t, p.parts, had)?.let { pl.seek(it) }
            return@LaunchedEffect
        }
        // playing on: from the moment it was at, found in the new parts
        val at = if (pl.playing && had != null && had != p.parts) Cuts.carry(pl.position(), had, p.parts) ?: ui.t else ui.t
        val built = pl.setParts(p.parts.flatMap { part ->
            val s = side.sources[part.path]
            when {
                // a closing card, or an added video that is gone: silence of its length, the rest still plays
                part.card || part.src.isNotEmpty() && s == null || part.path.isEmpty() && p.kind == StudioProject.VIDEO && part.src.isNotEmpty() ->
                    listOf(StudioPlayer.Piece(null, 0, part.lengthMs))
                // the clip's own sound nobody can hear: a file that isn't there, so the preview keeps time silently
                s == null -> listOf(StudioPlayer.Piece(File("/nonexistent/${part.path.hashCode()}"), part.fromMs, part.toMs))
                // the clip's own sound, which can begin after its video: silence till then, as exported
                part.path.isEmpty() -> StudioPlayer.Piece.within(s.file, part.fromMs - s.fromMs, part.toMs - s.fromMs, s.lengthMs)
                // (a video's picture is never cut short for its sound)
                else -> listOf(StudioPlayer.Piece(s.file, part.fromMs - s.fromMs, part.toMs - s.fromMs))
            }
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
        for ((path, s) in side.sources) if (path !in peaksBy && p.parts.none { it.card && it.path == path }) {
            peaksBy[path] = try { PeaksCache.read(context, s.file, s.lengthMs) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { FloatArray(0) }
        }
    }
    // the speech that is heard, where it is heard: what the song is lowered for
    val projectPeaks = remember(heardPlan, peaksBy.toMap(), side.sources) {
        val out = FloatArray((Cuts.total(p.parts) / 10).toInt().coerceAtLeast(0))
        for (s in heardPlan) {
            if (s.key == Layers.MUSIC) continue
            val src = peaksBy[s.path] ?: continue
            val from = ((s.fromMs - (side.sources[s.path]?.fromMs ?: 0L)) / 10).toInt()
            val at = (s.atMs / 10).toInt()
            for (k in 0 until ((s.toMs - s.fromMs) / 10).toInt()) if (at + k in out.indices) out[at + k] = maxOf(out[at + k], src.getOrElse(from + k) { 0f })
        }
        out
    }
    val duck = remember(projectPeaks) { StudioExport.duckCurve(projectPeaks) }
    ui.duck = duck
    var musicPeaks by remember { mutableStateOf(FloatArray(0)) }
    var musicRead by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(music?.uri) {
        val m = music ?: run { musicPeaks = FloatArray(0); return@LaunchedEffect }
        val f = File(StudioExport.uriOf(m.uri).path ?: "")
        musicPeaks = try { PeaksCache.read(context, f, minOf(m.lengthMs, 15 * 60_000L)) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { FloatArray(0) }
        musicRead = m.uri
    }
    // several loud sounds at once are turned down together: the same curve plays and is exported
    val mix = remember(heardPlan, projectPeaks, musicPeaks, duck) {
        Layers.mixCurve(heardPlan, Cuts.total(p.parts)) { s, at ->
            val list = (if (s.key == Layers.MUSIC) musicPeaks else peaksBy[s.path]) ?: return@mixCurve 0f
            val from = if (s.key == Layers.MUSIC) 0L else side.sources[s.path]?.fromMs ?: 0L
            Loud.apply(list.getOrElse(((s.fromMs + (at - s.atMs) - from) / 10).toInt()) { 0f }, s.gain, StudioExport.songGain(s, duck, at))
        }
    }
    ui.mix = mix
    val mixNow by rememberUpdatedState(mix)
    val pNow by rememberUpdatedState(p)
    val duckNow by rememberUpdatedState(duck)
    val planNow by rememberUpdatedState(heardPlan)
    LaunchedEffect(player) {
        player?.gains = { at ->
            // the picture's own sound, where it is not unlinked or left out
            val under = planNow.firstOrNull { !it.freed && it.key != Layers.MUSIC && at >= it.atMs && at < it.atMs + it.toMs - it.fromMs }?.gainAt(at) ?: 0f
            val song = planNow.firstOrNull { it.key == Layers.MUSIC && at >= it.atMs && at < it.atMs + it.toMs - it.fromMs }?.let { StudioExport.songGain(it, duckNow, at) } ?: 0f
            val together = Layers.mixAt(mixNow, at)
            under * together to song * together
        }
        fun on(s: Layers.Sound, at: Long) = at >= s.atMs && at < s.atMs + s.toMs - s.fromMs
        player?.trackGains = { row, at -> Layers.rows(planNow.filter { it.freed }).getOrNull(row)?.firstOrNull { on(it, at) }?.gainAt(at)?.times(Layers.mixAt(mixNow, at)) ?: 0f }
        player?.levels = { at -> (planNow.firstOrNull { !it.freed && it.key != Layers.MUSIC && on(it, at) }?.gain ?: 1f) to (planNow.firstOrNull { it.key == Layers.MUSIC }?.gain ?: 1f) }
        player?.trackLevels = { row, at -> Layers.rows(planNow.filter { it.freed }).getOrNull(row)?.firstOrNull { on(it, at) }?.gain ?: 1f }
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
    val pictures = (p.shots.map { it.path } + p.photos.map { it.path } + p.parts.filter { it.card }.map { it.path } + listOf(p.cover)).filter { it.isNotBlank() }.toSet()
    LaunchedEffect(pictures) {
        for (path in pictures) if (path !in bitmaps) withContext(Dispatchers.IO) { decodePath(path)?.asImageBitmap() }?.let { bitmaps[path] = it }
    }
    val frames = remember { mutableStateMapOf<String, List<Pair<Long, ImageBitmap>>>() }
    if (video) LaunchedEffect(side.sources) {
        for ((path, s) in side.sources) if (path.isNotEmpty() && path !in frames && p.parts.none { it.card && it.path == path }) frames[path] = withContext(Dispatchers.IO) { filmstrip(s) }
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
    val recordings by ClipStore.recordings.collectAsState()
    val heard = remember(written, recordings, p.parts, p.added, p.freed, p.links, p.captions.on, side.captions) {
        heardCaptions(side.captions, p, recordings) { written[it] }
    }
    val second = remember(written, recordings, p.parts, p.added, p.freed, p.links, side.captions) {
        secondLines(side.captions, p, recordings) { written[it] }
    }
    ui.languages = second.languages
    ui.stale = second.stale
    ui.captionSources = (heard + second.heard).associate { it.line.id to it.src }
    val captionLines = heard.map { it.line }
    // every layer's lines, told apart by their ids
    val allLines = captionLines + second.heard.map { it.line }
    // each language keeps its look with the project: the one last used, and shown as the captions are
    LaunchedEffect(second.languages, p.second.keys) {
        val bare = second.languages.filter { it !in ed.project.second }
        if (bare.isNotEmpty()) ed.mend {
            val kept = SecondLook.get(context) ?: Layers.SECOND_LOOK
            copy(second = this.second + bare.associateWith { kept.copy(on = captions.on) })
        }
    }
    // a second language's look that was changed is the next one's start
    LaunchedEffect(p.second, ui.captionLang) { p.second[ui.captionLang]?.takeIf { ed.canUndo }?.let { SecondLook.keep(context, it) } }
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
        running = side.startExport(proj, ui.duck, out, { progress = it }) { err ->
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
        // the song is lowered where speech is heard: that needs every sound measured first
        // (and so does turning down sounds that play at once)
        val together = Layers.rows(Layers.audioPlan(proj)).size > 1
        val unmeasured = { (proj.music?.duck == true || together) && side.sources.keys.any { path -> path !in peaksBy && proj.parts.none { it.card && it.path == path } } ||
            together && proj.music != null && musicRead != proj.music.uri }
        // the key has answered; what needs reading is read before the video is put together
        waiting = scope.launch {
            // which files have sound, once each and off the main thread
            StudioExport.learnSounds(filesOf(proj).map { it.path })
            if (progress == null) return@launch // the export's own Stop: nothing to say
            // a file that is gone or can't be read is said by name, and nothing is started
            unusableFiles(context, proj, side)?.let { progress = null; Director.toast(it); return@launch }
            if (progress == null) return@launch
            if (unmeasured()) {
                snapshotFlow { unmeasured() }.first { !it }
                // the curve is worked out again with the next frame
                withFrameMillis { }
            }
            // with Track subject, the looking finishes first: never a video with the person cut off for want of it
            val ready = ui.canvasTracked(proj) == null || tracking.ready(filmed(proj.parts), proj.follows, ::trackingOff)
            if (progress == null) return@launch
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
        BackHandler(enabled = !ui.fullScreen && made == null && progress == null && (ui.chosen != null || ui.slider != null || ui.cutMark != null || ui.moving != null || ui.lane != null)) {
            ui.cutMark = null; ui.choose(null)
        }
        BackHandler(enabled = made != null) { made = null }
        BackHandler(enabled = ui.panel != null && !ui.fullScreen) { ui.panel = null }
        // the frame as it is at the playhead, for the small pictures of the looks
        val (still, fileMs) = Cuts.at(p.parts, ui.t)
        val stillNow = if (video) p.parts.getOrNull(still)?.let { part -> bitmaps[part.path] ?: frames[part.path]?.minByOrNull { kotlin.math.abs(it.first - fileMs) }?.second }
            else (p.shots.firstOrNull()?.path?.let { bitmaps[it] })
        Box(Modifier.fillMaxSize().background(T.ground)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                EditorTop(small = side.title, title = ed.project.name,
                    onClose = { StudioExport.stop(running); ui.pause(); onClose() }, action = "Export", actionEnabled = side.actionEnabled && progress == null,
                    onAction = {
                        ui.pause(); if (ed.project.fileName.isBlank()) ed.setFileName(side.suggestedName(ed.project))
                        // captions are never put in the clip's own video: a separate file is offered first
                        ui.replace = languagesIn(side.captions, ed.project).isEmpty(); ui.exportOpen = true
                    }, menu = { EditorMenuItem("Rename project", Icons.Outlined.Edit) { renaming = true }; side.menu() })
                side.banner()
                CopyingNote(ed.project.key)
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    var transportH by remember { mutableStateOf(52.dp) }
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    // the lanes get the room they need, down to what the picture needs: a wide one can be small, an upright one keeps 45%
                    val ratio = frameRatio(p, ui.videoAspect(p, side))
                    val picture = if (ratio >= 1f) minOf(maxWidth / ratio, maxHeight * 0.28f) else maxHeight * 0.45f
                    val timelineH = minOf(studioTimelineHeight(p, captionLines.isNotEmpty(), density.fontScale, ui.languages),
                        (maxHeight - transportH - picture).coerceAtLeast(96.dp))
                    Column(Modifier.fillMaxSize()) {
                        StudioPicture(ed, ui, side, bitmaps, Modifier.weight(1f).fillMaxWidth(), captions = allLines)
                        Box(Modifier.onSizeChanged { transportH = with(density) { it.height.toDp() } }) {
                        EditorTransport(left = { EditorTime(ui.t, total) }, playing = playing, enabled = player != null && !side.loading,
                            onPlay = { if (playing) ui.pause() else player?.play() },
                            right = {
                                EditorIconButton(Icons.AutoMirrored.Outlined.Undo, "Undo", ed.canUndo) { ed.undo(); val lane = ui.lane; ui.choose(null); ui.lane = lane; ui.seek(ui.t.coerceAtMost(Cuts.total(ed.project.parts))) }
                                EditorIconButton(Icons.AutoMirrored.Outlined.Redo, "Redo", ed.canRedo) { ed.redo(); val lane = ui.lane; ui.choose(null); ui.lane = lane; ui.seek(ui.t.coerceAtMost(Cuts.total(ed.project.parts))) }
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
                        if (panel != null) CaptionPanelView(panel, ed, stillNow, frameRatio(p, ui.videoAspect(p, side)), { ui.panel = null },
                            Modifier.heightIn(max = this@BoxWithConstraints.maxHeight * 0.58f), ui.captionLang)
                        else StudioTimeline(ed, ui, side, peaksBy, musicPeaks, bitmaps, frames, Modifier.fillMaxWidth().height(timelineH), lost = lost, captions = allLines,
                            onAddWords = { ui.tab = StudioCat.WORDS; addWords(ed, ui, "title") },
                            onAddPhotos = { ui.tab = StudioCat.PICTURE; side.onAddPhotos() },
                            onAddMusic = { ui.tab = StudioCat.SOUND; pickSong.launch("audio/*") })
                    }
                }
                // the tools and the tabs on one band, as in the design
                Column(Modifier.fillMaxWidth().background(T.surface)) {
                    val slider = ui.slider
                    // the lane whose head was tapped (or the song chosen on its block), while it is there
                    val laneKey = ui.lane?.takeIf { ui.chosen == null || ui.chosen == Pick.Music && it == Layers.MUSIC } ?: Layers.MUSIC.takeIf { ui.chosen == Pick.Music }
                    val laneOpen = laneKey?.let { key -> studioRows(p, captionLines.isNotEmpty(), languages = ui.languages).firstOrNull { it.key == key && !it.hint } }
                    if (ui.panel != null) Unit
                    else if (slider != null) StudioSliderRow(ed, ui, slider, total)
                    else if (ui.moving != null) MoveTools(ed, ui)
                    else if (slider == null && ui.cutMark == null && laneOpen != null) {
                        LaneTitle(laneTitle(p, side, laneOpen)) { ui.choose(null) }
                        when {
                            laneOpen.group == LaneGroup.AUDIO -> AudioPanel(ed, ui, side, laneOpen.key, {
                                if (!playing) 0f else levelAt(heardPlan, laneOpen.key, ui.t, { s -> if (s.key == Layers.MUSIC) musicPeaks else peaksBy[s.path] },
                                    { s -> if (s.key == Layers.MUSIC) 0L else side.sources[s.path]?.fromMs ?: 0L }, duck)
                            }, onSong = { pickSong.launch("audio/*") }, songBusy = loadingMusic)
                            // the lane's own keys, Hide or Show first
                            laneOpen.kind == StudioLayerKind.CAPTIONS -> CaptionTools(ed, ui, side, captionLines.isNotEmpty(), Layers.laneLang(laneOpen.key)) { HideKey(ed, laneOpen.key) }
                            else -> StudioTools(ed, ui, side, loadingMusic, onSong = { pickSong.launch("audio/*") }) { HideKey(ed, laneOpen.key) }
                        }
                    }
                    else if (ui.tab == StudioCat.CAPTIONS && ui.chosen == null && ui.cutMark == null) CaptionTools(ed, ui, side, captionLines.isNotEmpty())
                    else {
                        // why a translation's tools offer to make it again
                        (ui.chosen as? Pick.Line)?.let { ui.stale[it.id] }?.takeIf { ui.cutMark == null }?.let {
                            Text("${it.says}. Translate again?", style = Type.body.copy(color = Tints.amber.ink),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        StudioTools(ed, ui, side, loadingMusic, onSong = { pickSong.launch("audio/*") })
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(T.border))
                    EditorTabs(StudioCat.entries.map { EditorTab(it.name, it.short, it.icon) }, ui.tab.name) { id ->
                        ui.tab = StudioCat.valueOf(id); ui.choose(null); ui.cutMark = null; ui.panel = null
                    }
                }
            }
            if (ui.fullScreen) StudioFullScreen(ed, ui, side, bitmaps, total, allLines)
            made?.let { m -> Viewer(m, ed.project.shape?.ratio ?: ui.videoAspect(ed.project, side) ?: (9f / 16f), onShare = {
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

    if (ui.addingVideo) AddVideoSheet(ed, ui)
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
    if (ui.exportOpen) ExportSheet(ed, ui, side, bitmaps, total, captionLines.isNotEmpty(), progress, onExport = { export() }, onStop = { progress = null; waiting?.cancel(); tracking.stop(); StudioExport.stop(running); running = null },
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
private fun StudioTools(ed: StudioEditor, ui: StudioUi, side: StudioSide, loadingMusic: Boolean, onSong: () -> Unit, lead: (@Composable RowScope.() -> Unit)? = null) {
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
        lead?.invoke(this)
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
                    // one of the row a sound project had: it moves along the row and fills or fits, as it did there
                    if (ph.shot) {
                        val row = Layers.shots(p)
                        val n = row.indexOfFirst { it.id == ph.id }
                        ToolKey("Earlier", Icons.Outlined.ChevronLeft, enabled = n > 0) { ed.edit { Layers.moveShot(this, ph.id, n - 1) } }
                        ToolKey("Later", Icons.Outlined.ChevronRight, enabled = n < row.lastIndex) { ed.edit { Layers.moveShot(this, ph.id, n + 1) } }
                        ToolKey("Fill", Icons.Outlined.Crop, on = p.fill) { ed.edit { copy(fill = !fill) } }
                    }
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
                    if (video) MoveKey(ed, ui)
                    if (!p.parts[i].card && video) SoundLinkKey(ed, ui, p.parts[i].src)
                    if (!p.parts[i].card) ToolKey("Volume", Icons.AutoMirrored.Outlined.VolumeUp) { val src = p.parts[i].src; ui.choose(null); ui.lane = src }
                    ToolKey("Cut before", StudioIcons.cutBefore, enabled = ui.t > 0) { cutBefore(ed, ui) }
                    ToolKey("Cut after", StudioIcons.cutAfter, enabled = ui.t < total) { cutAfter(ed, ui) }
                    ToolKey("Delete", Icons.Outlined.Delete, negative = true, enabled = Cuts.delete(p.parts, i) !== p.parts) {
                        ed.edit { withParts(Cuts.delete(parts, i)) }; ui.choose(null); ui.seek(start.coerceAtMost(Cuts.total(ed.project.parts)))
                    }
                }
            }
            Pick.Captions -> {
                val lang = ui.captionLang
                val style = Layers.styleOf(p, lang)
                fun place(y: Float) { ed.style(lang) { copy(x = -1f, y = y) } }
                ToolDone { ui.choose(null) }
                ToolKey("Top", Icons.Outlined.VerticalAlignTop, on = style.y == 0.14f) { place(0.14f) }
                ToolKey("Middle", Icons.Outlined.VerticalAlignCenter, on = style.y == 0.5f) { place(0.5f) }
                // a second language left alone sits under the first
                ToolKey(if (lang.isEmpty()) "Bottom" else "Under the first", Icons.Outlined.VerticalAlignBottom, on = style.y < 0 && style.x < 0) { place(-1f) }
                ToolKey("Bigger", Icons.Outlined.TextIncrease, enabled = style.scale < 1.6f) { ed.style(lang) { copy(scale = (scale * 1.15f).coerceAtMost(1.6f)) } }
                ToolKey("Smaller", Icons.Outlined.TextDecrease, enabled = style.scale > 0.6f) { ed.style(lang) { copy(scale = (scale / 1.15f).coerceAtLeast(0.6f)) } }
            }
            is Pick.Sound -> {
                ToolDone { ui.choose(null) }
                val s = p.freed.firstOrNull { it.id == chosen.id }
                if (s != null) {
                    SoundLinkKey(ed, ui, s.src)
                    ToolKey("Volume", Icons.AutoMirrored.Outlined.VolumeUp) { ui.choose(null); ui.lane = s.src }
                }
            }
            is Pick.Line -> {
                ToolDone { ui.choose(null) }
                val src = ui.captionSources[chosen.id]
                if (src != null) {
                    val lang = Layers.langOf(chosen.id)
                    ui.stale[chosen.id]?.let { StaleKeys(it) }
                    ToolKey("Edit line", Icons.Outlined.Edit) { openCaptionLines(side, ed.project, ui, chosen.id) }
                    if (lang.isNotEmpty()) {
                        ToolKey("Look", Icons.Outlined.TextFields) { ui.captionLang = lang; ui.choose(null); ui.panel = CaptionPanel.LOOK }
                        ToolKey("Colours", Icons.Outlined.Palette) { ui.captionLang = lang; ui.choose(null); ui.panel = CaptionPanel.COLOURS }
                        ToolKey("Place and size", Icons.Outlined.OpenWith) { ui.pause(); ui.captionLang = lang; ui.choose(Pick.Captions) }
                    }
                    val free = Layers.captionsUnlinked(p, src, lang)
                    ToolKey(if (free) "Link again" else "Unlink captions", if (free) Icons.Outlined.Link else Icons.Outlined.LinkOff) {
                        ed.edit { if (free) Layers.relinkCaptions(this, src, lang) else Layers.unlinkCaptions(this, src, lang) }
                    }
                    if (free) ToolKey("All lines", Icons.AutoMirrored.Outlined.List, on = ui.allLines, state = if (ui.allLines) "On" else "Off") { ui.allLines = !ui.allLines }
                }
            }
            // the song's tools are its lane's
            Pick.Music -> {}
            null -> when (ui.tab) {
                StudioCat.CANVAS -> {
                    ToolKey(if (p.fill) "Fill" else "Fit", if (p.fill) Icons.Outlined.Crop else Icons.Outlined.FitScreen, on = p.fill) { ed.edit { copy(fill = !fill) } }
                    if (video) ToolKey("Track subject", StudioIcons.track, on = p.track, state = if (p.track) "On" else "Off") {
                        val canvas = SubjectPlan.canvas(p)
                        val aspect = ui.videoAspect(p, side) ?: (16f / 9f)
                        when {
                            p.track -> { ed.edit { copy(track = false) }; ui.tracking?.stop() }
                            canvas == null || !SubjectPlan.cuts((aspect * 1080).toInt(), 1080, canvas) -> Director.toast(NOTHING_TO_FOLLOW)
                            ui.tracking?.finder?.available == false -> Director.toast(CANT_TRACK)
                            else -> ed.edit { copy(track = true) }
                        }
                    }
                    ToolLine()
                    if (video && !p.soundBased) ToolKey("As filmed", StudioIcons.shape(ui.videoAspect(p, side) ?: (16f / 9f)), on = p.shape == null) { ed.edit { copy(shape = null) } }
                    CANVAS_SHAPES.forEach { sh -> ToolKey(sh.label, StudioIcons.shape(sh.ratio), on = p.shape == sh || (!video && p.shape == null && sh == StudioExport.Shape.TALL)) { ed.edit { copy(shape = sh) } } }
                }
                StudioCat.TRIM -> {
                    val inside = p.parts.indices.any { i -> val s = Cuts.startOf(p.parts, i); ui.t > s && ui.t < s + p.parts[i].lengthMs }
                    ToolKey("Split", StudioIcons.split, enabled = inside) { split(ed, ui) }
                    ToolKey("Cut before", StudioIcons.cutBefore, enabled = ui.t > 0) { cutBefore(ed, ui) }
                    ToolKey("Cut after", StudioIcons.cutAfter, enabled = ui.t < total) { cutAfter(ed, ui) }
                    ToolKey("Cut out", Icons.Outlined.ContentCut) { ui.pause(); ui.cutMark = ui.t }
                    if (Layers.own(p.parts) != side.plainParts && side.plainParts.isNotEmpty()) ToolKey("Bring back cuts", Icons.Outlined.Restore) {
                        ed.edit { withParts(Layers.reseat(parts, side.plainParts)) }; ui.seek(ui.t.coerceAtMost(Cuts.total(ed.project.parts)))
                    }
                }
                StudioCat.PICTURE -> {
                    ToolKey("Add video", Icons.Outlined.VideoCall, main = true) { ui.pause(); ui.addingVideo = true }
                    ToolKey("Add photos", Icons.Outlined.AddPhotoAlternate) { side.onAddPhotos() }
                    if (video) MoveKey(ed, ui)
                    ToolKey("From recording", Icons.Outlined.LocalMovies, enabled = !side.fetching) { side.onFromRecording() }
                    // between the photos of a sound project, also once it is a video
                    if (!video || p.photos.any { it.shot }) {
                        ToolKey(p.between.label, Icons.Outlined.Contrast, on = p.between != StudioExport.Between.CUT) {
                            ed.edit { copy(between = StudioExport.Between.entries[(between.ordinal + 1) % StudioExport.Between.entries.size]) }
                        }
                        ToolKey("Slow zoom", Icons.Outlined.ZoomIn, on = p.zoom) {
                            ed.edit { copy(zoom = !zoom, photos = photos.map { if (it.shot) it.copy(zoom = !zoom) else it }) }
                        }
                    }
                }
                StudioCat.SOUND -> {
                    val song = studioRows(p).firstOrNull { it.key == Layers.MUSIC && !it.hint }
                    if (song == null) ToolKey("Add audio", Icons.Outlined.Add, main = true, enabled = !loadingMusic) { onSong() }
                    else ToolKey(song.label, Icons.Outlined.MusicNote, main = true) { ui.choose(Pick.Music) }
                    ToolKey("Clip volume", Icons.AutoMirrored.Outlined.VolumeUp) { ui.choose(null); ui.lane = "" }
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

/** Move the chosen video, or the one at the line: the Move tool, when there is somewhere to move it. */
@Composable
private fun RowScope.MoveKey(ed: StudioEditor, ui: StudioUi) {
    val parts = ed.project.parts
    val chosen = (ui.chosen as? Pick.Part)?.index?.takeIf { it in parts.indices }
    val range = chosen?.let { it..it } ?: Layers.stretch(parts, Cuts.at(parts, ui.t).first)
    ToolKey("Move", Icons.Outlined.SwapHoriz, enabled = !range.isEmpty() && Layers.places(parts, range).size > 1) {
        ui.pause(); ui.cutMark = null; ui.choose(null); ui.moving = range
    }
}

/** Unlink the sound of source [src] from its picture, or link it again. */
@Composable
private fun RowScope.SoundLinkKey(ed: StudioEditor, ui: StudioUi, src: String) {
    val free = Layers.unlinked(ed.project, src)
    ToolKey(if (free) "Link again" else "Unlink sound", if (free) Icons.Outlined.Link else Icons.Outlined.LinkOff) {
        ed.edit { if (free) Layers.relink(this, src) else Layers.unlink(this, src) }
        // what was chosen may be gone with it
        if (free && ui.chosen is Pick.Sound) ui.choose(null)
    }
}

/** Moves the parts being moved to before place [to] of the others: one step, the line staying on them. */
internal fun moveVideo(ed: StudioEditor, ui: StudioUi, to: Int) {
    val range = ui.moving ?: return
    val before = Cuts.startOf(ed.project.parts, range.first)
    ed.edit { Layers.move(this, range, to) }
    val now = to until to + (range.last - range.first + 1)
    ui.moving = now
    ui.seek((ui.t - before + Cuts.startOf(ed.project.parts, now.first)).coerceIn(0, Cuts.total(ed.project.parts)))
    Feedback.detent()
}

/** The Move tool: Done, a place earlier or later, to the start, to the end. */
@Composable
private fun MoveTools(ed: StudioEditor, ui: StudioUi) {
    val range = ui.moving ?: return
    val parts = ed.project.parts
    if (range.last >= parts.size) { LaunchedEffect(Unit) { ui.moving = null }; return }
    val earlier = Layers.step(parts, range, -1)
    val later = Layers.step(parts, range, 1)
    ToolRow(fit = !bigText()) {
        ToolKey("Done", Icons.Outlined.Check, main = true) { ui.moving = null }
        ToolKey("Earlier", Icons.Outlined.ChevronLeft, enabled = earlier != null) { moveVideo(ed, ui, earlier!!) }
        ToolKey("Later", Icons.Outlined.ChevronRight, enabled = later != null) { moveVideo(ed, ui, later!!) }
        ToolKey("To start", Icons.Outlined.FirstPage, enabled = earlier != null) { moveVideo(ed, ui, 0) }
        ToolKey("To end", Icons.Outlined.LastPage, enabled = later != null) { moveVideo(ed, ui, Layers.places(parts, range).last()) }
    }
}

/**
 * The Captions tab's tools: on or off, the look, where they are, and the page to change the lines. A clip with no captions
 * yet has its card's words and key here instead.
 */
@Composable
private fun CaptionTools(ed: StudioEditor, ui: StudioUi, side: StudioSide, shown: Boolean, lang: String = "", lead: (@Composable RowScope.() -> Unit)? = null) {
    val from = side.captions
    val p = ed.project
    val card = from?.let { rememberCaptionCard(it.r, it.clip) }
    var setup by remember { mutableStateOf(false) }
    // lines of an added video are changed and styled here too; a lane's tools always have their Hide
    val others = ui.captionSources.values.any { it.isNotEmpty() }
    if (lead == null && !others && (from == null || card == null || card.act != CaptionAct.EDIT)) {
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
    } else ToolRow(fit = !bigText() && lead == null) {
        val style = Layers.styleOf(p, lang)
        lead?.invoke(this)
        val there = if (lang.isEmpty()) shown else ui.captionSources.keys.any { Layers.langOf(it) == lang }
        ToolKey("Captions on", Icons.Outlined.Subtitles, on = style.on, state = if (style.on) "On" else "Off") { ed.style(lang) { copy(on = !on) } }
        ToolKey("Look", Icons.Outlined.TextFields, enabled = style.on) { ui.captionLang = lang; ui.choose(null); ui.panel = CaptionPanel.LOOK }
        ToolKey("Colours", Icons.Outlined.Palette, enabled = style.on) { ui.captionLang = lang; ui.choose(null); ui.panel = CaptionPanel.COLOURS }
        ToolKey("Place and size", Icons.Outlined.OpenWith, enabled = style.on && there) { ui.pause(); ui.captionLang = lang; ui.choose(Pick.Captions) }
        val sources = ui.captionSources.filterKeys { Layers.langOf(it) == lang }.values.distinct()
        val free = sources.any { Layers.captionsUnlinked(p, it, lang) }
        if (there) ToolKey(if (free) "Link again" else "Unlink captions", if (free) Icons.Outlined.Link else Icons.Outlined.LinkOff) {
            ed.edit { sources.fold(this) { q, src -> if (free) Layers.relinkCaptions(q, src, lang) else Layers.unlinkCaptions(q, src, lang) } }
        }
        ToolKey("Edit lines", Icons.Outlined.Edit) {
            // the clip's own lines; without any, those of the video that has some
            val own = card?.act == CaptionAct.EDIT
            if (lang.isNotEmpty()) openCaptionLines(side, ed.project, ui, null, lang)
            else openCaptionLines(side, ed.project, ui, if (own) null else ui.captionSources.entries.firstOrNull { it.value.isNotEmpty() }?.key)
        }
    }
    if (setup) CaptionSetupSheet { setup = false }
}

/** The way to put a translation right that the first words have left behind. */
@Composable
private fun RowScope.StaleKeys(s: StaleLine) {
    ToolKey("Translate again", Icons.Outlined.Refresh, main = true) {
        translateAgain(s)?.let { undo -> Director.toast("Translating again", action = "Undo" to undo) }
    }
    ToolKey("Keep mine", Icons.Outlined.Check) { keepMine(s) }
}

/** "Translate again" for a translation left behind; gives back its Undo, which puts back only the lines it took. */
internal fun translateAgain(s: StaleLine): (() -> Unit)? {
    var removed = emptyList<TrackLine>()
    CaptionStore.change(s.clip) { now ->
        now?.let { c ->
            CaptionTracks.again(c, s.lang, s.line).also { next ->
                removed = CaptionTracks.track(c, s.lang)?.lines.orEmpty() - CaptionTracks.track(next, s.lang)?.lines.orEmpty().toSet()
            }
        }
    }
    if (removed.isEmpty()) return null
    Translator.ask(s.clip, s.lang)
    return { CaptionStore.change(s.clip) { now -> now?.let { CaptionTracks.putBack(it, s.lang, removed) } } }
}

internal fun keepMine(s: StaleLine) {
    CaptionStore.change(s.clip) { now -> now?.let { CaptionTracks.keepMine(it, s.lang, s.line) } }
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
private fun ExportSheet(ed: StudioEditor, ui: StudioUi, side: StudioSide, bitmaps: Map<String, ImageBitmap>, total: Long, captioned: Boolean, progress: Int?,
                        onExport: () -> Unit, onStop: () -> Unit, onDismiss: () -> Unit) {
    val p = ed.project
    // what will be in the video: hidden lanes aren't counted or offered as its thumbnail
    val seen = Layers.visible(p)
    val video = p.kind == StudioProject.VIDEO
    val replace = side.replace != null && ui.replace
    val busy = progress != null
    // replacing was asked for with nothing to replace it with
    var unchanged by remember(p, replace) { mutableStateOf(false) }
    MockSheet(onDismiss, scroll = false) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val bits = listOfNotNull(clipLength(total),
                if (video) (p.parts.filter { !VideoEdit.isPicture(it) }.map { it.src }.distinct().size.let { if (it > 1) "$it videos" else "the video" }) else "${p.shots.size} photo" + (if (p.shots.size == 1) "" else "s"),
                "${seen.photos.size} photo".takeIf { seen.photos.isNotEmpty() }?.let { it + if (seen.photos.size == 1) "" else "s" },
                dev.sharptalons.obsdirector.core.VideoEdit.additions(seen.words, emptyList(), emptyList()).joinToString(", ").takeIf { it.isNotEmpty() },
                p.music?.let { if (it.only) "the song only" else "a song under the clip" })
            SheetTitle("Export", bits.joinToString(" · "))
            // what the lanes leave out of the video
            val spoken = languagesIn(side.captions, p)
            if (spoken.isNotEmpty()) Text("Captions: " + spoken.joinToString(), style = Type.body.copy(color = T.text2))
            for (line in leftOut(p, side, captioned, ui.languages)) Text(line, style = Type.body.copy(color = Tints.amber.ink), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (side.replace != null) {
                Lab("Where it goes")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OptCard("Replace the video on this phone", if (spoken.isEmpty()) "The one the PC made is kept, so Start again still works"
                        else "Without the captions", ui.replace) { if (!busy) ui.replace = true }
                    OptCard("A separate file", "A new file in ${dev.sharptalons.obsdirector.core.SavedFiles.where(androidx.compose.ui.platform.LocalContext.current, dev.sharptalons.obsdirector.core.SavedFiles.STUDIO)}. The video on this phone stays as it is.", !ui.replace) { if (!busy) ui.replace = false }
                }
            }
            // the thumbnail, where there is one to choose: a video's moment, or a photo
            val pics = (seen.shots.map { it.path } + seen.photos.sortedBy { it.fromMs }.map { it.path }).distinct()
            if (video || pics.isNotEmpty() || p.cover.isNotBlank()) {
                Lab("Thumbnail")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ToolKey("First picture", Icons.Outlined.Image, on = p.cover.isBlank()) { ed.edit { copy(cover = "") } }
                    pics.forEachIndexed { i, path -> PictureKey("Photo ${i + 1}", bitmaps[path], on = p.cover == path) { ed.edit { copy(cover = path) } } }
                    if (video && !p.soundBased) UseThisMoment(ed, ui, side)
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
            val gone = filesOf(p).filter { it.path in ui.missing }
            if (gone.isNotEmpty()) Text(goneWords(p, side, gone), style = Type.body.copy(color = Tints.amber.ink),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (unchanged) Text("Nothing has changed yet.", style = Type.body.copy(color = Tints.amber.ink),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            MainButton(if (replace) "Replace video" else "Export", if (replace) Icons.Outlined.Check else Icons.Outlined.FileDownload, height = 56.dp,
                enabled = !side.loading && !busy && gone.isEmpty()) {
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
