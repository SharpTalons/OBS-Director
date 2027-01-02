@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.ui

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import dev.sharptalons.obsdirector.core.CaptionModel
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.PeaksCache
import dev.sharptalons.obsdirector.audio.StudioPlayer
import dev.sharptalons.obsdirector.core.CaptionEdits
import dev.sharptalons.obsdirector.core.CaptionEditor
import dev.sharptalons.obsdirector.core.CaptionLayer
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionMaker
import dev.sharptalons.obsdirector.core.CaptionSettings
import dev.sharptalons.obsdirector.core.CaptionState
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.CaptionSync
import dev.sharptalons.obsdirector.core.CaptionStyle
import dev.sharptalons.obsdirector.core.CaptionTracks
import dev.sharptalons.obsdirector.core.Translator
import dev.sharptalons.obsdirector.core.LanguageStore
import dev.sharptalons.obsdirector.core.Languages
import dev.sharptalons.obsdirector.core.TrackRow
import dev.sharptalons.obsdirector.core.TrackState
import dev.sharptalons.obsdirector.core.CaptionVideo
import dev.sharptalons.obsdirector.core.Captions
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.Feedback
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.playing
import dev.sharptalons.obsdirector.core.playingAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Which clip the captions page is open on, as "recording file|clip id" (like [ClipEditing]). */
object CaptionsEditing {
    private val state = MutableStateFlow<String?>(null)
    val open: StateFlow<String?> get() = state
    /** how the captions look on the video: Classic, or as the project that opened it has them */
    var style = CaptionStyle(on = true)
        private set
    /** each second language's look in the project that opened it; another language has the one used last */
    var secondStyles: Map<String, CaptionStyle> = emptyMap()
        private set
    /** the second language to open on (null: the captions themselves) */
    var lang: String? = null
        private set
    /** the moment to open at (the clip's playing time), and the line to open */
    var at: Long? = null
        private set
    var line: String? = null
        private set

    /** what the open page is doing, kept here so that a page built again (the screen recreated) carries on */
    internal var session: CaptionsSession? = null

    fun open(r: Recording, c: Clip, style: CaptionStyle = CaptionStyle(on = true), at: Long? = null, line: String? = null, lang: String? = null,
             secondStyles: Map<String, CaptionStyle> = emptyMap()) {
        session = null
        this.style = style; this.at = at; this.line = line; this.lang = lang; this.secondStyles = secondStyles
        state.value = "${r.file}|${c.id}"
    }
    fun close() { state.value = null; session = null }
}

/** The open page's edits and their Undo, the moment, the open line. */
internal class CaptionsSession(val ed: CaptionEditor, moment: Long) {
    /** what the store last had from the page */
    val kept = arrayOf(CaptionStore.of(ed.captions.clip))
    val t = mutableLongStateOf(moment)
    val openId = mutableStateOf<String?>(null)
    /** the second language on show (null: the captions themselves), and its open line */
    val lang = mutableStateOf<String?>(null)
    var openTrackAt by mutableStateOf<String?>(null)
    val trackId = mutableStateOf<String?>(null)
    val moveAfter = mutableStateOf(false)
    val px = mutableFloatStateOf(0f)
    val listPx = mutableFloatStateOf(0f)
    /** the line it was opened at has been opened */
    var lineTaken = false
}

/** Shows the captions page over everything while a clip is open in it. */
@Composable
fun CaptionsHost() {
    // (here, with the app on screen, whether the page is open or not)
    val states by CaptionMaker.states.collectAsState()
    val written by CaptionStore.all.collectAsState()
    val recordings by ClipStore.recordings.collectAsState()
    LaunchedEffect(states, written, recordings) {
        for (r in recordings) for (c in r.clips) if (written[c.id]?.letGo != null) CaptionRewrite.settle(c.id, CaptionMaker.state(r, c))
    }
    val id by CaptionsEditing.open.collectAsState()
    val key = id ?: return
    val all by ClipStore.recordings.collectAsState()
    val r = all.firstOrNull { it.file == key.substringBefore('|') }
    val c = r?.clips?.firstOrNull { it.id == key.substringAfter('|') }
    if (r == null || c == null) { LaunchedEffect(key) { CaptionsEditing.close() }; return }
    androidx.compose.runtime.key(key) { CaptionsPage(r, c) { CaptionsEditing.close() } }
}

/** The clip's own video for the captions page: where its pieces are in it, or that it is of an older cut. */
internal data class CaptionPicture(val pieces: List<StudioPlayer.Piece>?, val aspect: Float, val stale: Boolean, val times: CaptionVideo.PieceTimes? = null)

/** The video of [c] on this phone, when there is one: read off the main thread. */
@Composable
private fun rememberCaptionPicture(r: Recording, c: Clip): CaptionPicture? {
    val phone by PhoneVideos.videos.collectAsState()
    val video = videoFile(r, c, phone.keys)?.let { phone["$it|${c.id}"] }
    val picture by produceState<CaptionPicture?>(null, video, c) {
        value = if (video == null) null else withContext(Dispatchers.IO) {
            runCatching {
                if (!File(video.path).exists()) return@runCatching null
                val inFile = r.partIn(video.obsFile, c) ?: return@runCatching null
                val wanted = inFile.keptParts()
                val changed = !VideoEdit.change(video, inFile, r, c).none && video.keptAs != VideoEdit.sigOf(inFile)
                val found = if (changed) null else CaptionVideo.inVideo(VideoEdit.partsOf(video), video.path, wanted)
                val (w, h) = VideoEdit.sizeOf(video.path, false)
                CaptionPicture(found?.map { StudioPlayer.Piece(File(video.path), it.fromMs, it.toMs) }, w.toFloat() / h.coerceAtLeast(1), found == null,
                    found?.let { CaptionVideo.PieceTimes(it, wanted) })
            }.getOrNull()
        }
    }
    return picture
}

/** For the screenshot tests only: a made-up waveform and a still picture where the video would be. */
internal object CaptionsForShots {
    @androidx.annotation.VisibleForTesting var peaks: FloatArray? = null
    @androidx.annotation.VisibleForTesting var frame: androidx.compose.ui.graphics.ImageBitmap? = null
}

/**
 * How the room under the top bar is shared ([room] tall, [across] wide, dp). The video, when there is one, always shows:
 * with a line open and little room (the keyboard is up, very large words) it gets smaller and the waveform, then the Play
 * row, make way, so the words stay right under it.
 */
internal data class CaptionRoom(val video: Float, val strip: Boolean, val transport: Boolean)

internal fun captionRoom(room: Float, across: Float, aspect: Float?, open: Boolean, big: Boolean): CaptionRoom {
    val strip = !open || room >= if (aspect != null) 600f else 440f
    val transport = !open || room >= if (big) 460f else 320f
    if (aspect == null) return CaptionRoom(0f, strip, transport)
    val full = across / aspect
    val share = if (!open) (if (big) 0.26f else 0.36f) else if (strip) 0.24f else 0.34f
    var video = minOf(full, maxOf(room * share, 96f))
    // at least this much stays for the words
    if (open && !strip) video = minOf(video, maxOf(72f, room - (if (transport) 56f else 0f) - if (big) 170f else 130f))
    return CaptionRoom(video, strip, transport)
}

private const val HINT = "Amber words are ones it wasn't sure of. Tap a line to change it."
private const val STALE = "The video is an older cut. Update it on the clip's page."

/**
 * The clip's captions: the video (when the phone has it as the clip is now cut) with the words on it, the sound with each
 * line under it, and the lines to read down. Tap a line to change its words and times. Every time is the clip's playing
 * time. Saved by itself, as Clip Studio is; Undo and Redo step through it.
 */
@Composable
private fun CaptionsPage(r: Recording, c: Clip, onClose: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(r.file) { dev.sharptalons.obsdirector.core.SessionSwap.hold(r.file); onDispose { dev.sharptalons.obsdirector.core.SessionSwap.release(r.file) } }
    val store by CaptionStore.all.collectAsState()
    val total = c.keptMs.coerceAtLeast(1)
    val session = remember {
        CaptionsEditing.session ?: run {
            val now = CaptionStore.of(c.id) ?: Captions(c.id, CaptionSettings.language.value, c.startMs, c.endMs, emptyList())
            val was = CaptionRewrite.before[c.id]
            // written again while the page was closed: what there was is still one Undo away
            val ed = CaptionEditor(now).also { if (was != null && now.madeAt > was.madeAt) { it.written(was, now); CaptionRewrite.before.remove(c.id) } }
            CaptionsSession(ed, CaptionsEditing.at?.coerceIn(0, total) ?: 0L).also { it.lang.value = CaptionsEditing.lang; CaptionsEditing.session = it }
        }
    }
    val ed = session.ed
    val style = remember { CaptionsEditing.style }
    // what the store last had from here: anything else in it was written somewhere else, and is taken
    val kept = session.kept
    fun save() {
        val mine = CaptionEdits.tidy(ed.captions)
        if (mine == kept[0]) return
        // onto what the store has now; what only it had comes back to the page below
        CaptionSync.save(kept[0], mine)
        kept[0] = mine
    }
    val stored = store[c.id]
    // (read as it is now: what was collected may be a save or two behind)
    LaunchedEffect(stored) {
        val now = CaptionStore.of(c.id)
        if (now == null || now == kept[0]) return@LaunchedEffect
        val step = CaptionSync.step(kept[0], ed.captions, now)
        kept[0] = now
        val was = CaptionRewrite.before[c.id]
        if (was != null && now.madeAt > was.madeAt && now.lines.isNotEmpty()) {
            CaptionRewrite.before.remove(c.id)
            // corrections made while it was writing are what Undo brings back
            ed.written(if (ed.captions.byHand) ed.captions else was, step.captions)
            Director.toast("Captions generated again", action = "Undo" to { ed.undo() })
        } else if (step.adopt) ed.adopt(step.captions)
        else ed.translated(step.captions)
    }
    // at once (the writing itself is done behind): nothing typed is waiting when they are written anew meanwhile
    LaunchedEffect(ed.captions) { save() }
    val lines = remember(ed.captions, c) { ed.captions.playing(c) }

    // the sound, and the video when it is the clip as it is now
    val sound by produceState<StudioSource?>(null, c) { value = clipSound(context, r, c) }
    val picture = rememberCaptionPicture(r, c)
    val video = picture?.takeIf { it.pieces != null }
    val player = remember { runCatching { StudioPlayer(context) }.getOrNull() }
    DisposableEffect(player) { onDispose { player?.release() } }
    var t by session.t
    var stopAt by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(sound, video) {
        val s = sound
        val pieces = video?.pieces ?: c.keptParts().map { (a, b) ->
            if (s == null) StudioPlayer.Piece(File("/nonexistent/captions"), a, b) else StudioPlayer.Piece(s.file, a - s.fromMs, b - s.fromMs)
        }
        player?.setParts(pieces)
        player?.seek(video?.times?.positionAt(t) ?: t)
    }
    // the loudness every 10 ms of the playing time
    val peaks by produceState(CaptionsForShots.peaks ?: FloatArray(0), sound) {
        val s = sound ?: return@produceState
        val all = try { PeaksCache.read(context, s.file, s.lengthMs) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { FloatArray(0) }
        value = withContext(Dispatchers.Default) {
            val out = ArrayList<Float>()
            for ((a, b) in c.keptParts()) for (k in (a - s.fromMs) / 10 until (b - s.fromMs) / 10) out += all.getOrElse(k.toInt()) { 0f }
            out.toFloatArray()
        }
    }
    val playing = player?.playing == true
    var following by remember { mutableStateOf(true) }
    fun pause() { player?.pause(); stopAt = null }
    val times by rememberUpdatedState(video?.times)
    fun seek(ms: Long) { t = ms.coerceIn(0, total); stopAt = null; player?.seek(times?.positionAt(t) ?: t) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        while (true) {
            withFrameMillis { }
            val p = player ?: break
            t = times?.clipAt(p.position()) ?: p.position()
            val end = stopAt
            if (end != null && t >= end) { pause(); t = end }
        }
    }
    // nothing else sounds while this is open, as in Edit audio
    LaunchedEffect(Unit) {
        ClipPlayer.stop()
        if (Director.listening.value) { Director.setListening(false); Director.resumeListening = true }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) { player?.pause(); save() } }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch); save() }
    }

    // ---- the line that is open
    var openId by session.openId
    var moveAfter by session.moveAfter
    val open = lines.firstOrNull { it.id == openId }
    // undone or deleted from under it
    LaunchedEffect(open == null) { if (open == null) openId = null }
    var px by session.px // the zoom, px per ms; 0 until the screen is known
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    if (px == 0f) px = 50 * density / 1000f
    var listPx by session.listPx // the zoom to go back to
    var cursor by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var lang by session.lang
    var trackId by session.trackId
    // (undone, or removed: back to the captions themselves)
    val second = lang?.takeIf { l -> ed.captions.tracks.any { it.lang == l } }
    val rows = remember(ed.captions, lines, second) { second?.let { CaptionTracks.rows(ed.captions, it, lines) }.orEmpty() }
    val openRow = rows.firstOrNull { it.line != null && it.line.id == trackId }
    LaunchedEffect(openRow == null) { if (openRow == null) trackId = null }
    fun leaveLine() {
        ed.seal()
        ed.edit { CaptionEdits.tidy(it) }
        ed.seal()
        openId = null
        if (listPx > 0f) px = listPx
        listPx = 0f
    }
    /** Done on the open line: its words are checked. */
    fun doneLine() {
        val id = openId ?: return
        ed.seal(); ed.edit { CaptionEdits.checked(it, id) }
        leaveLine()
    }
    var width by remember { mutableFloatStateOf(0f) }
    fun openLine(id: String) {
        if (id == openId) return
        if (openId != null) doneLine()
        val l = ed.captions.playing(c).firstOrNull { it.id == id } ?: return
        pause()
        openId = id
        cursor = null
        // close enough to see its two ends, with its neighbours beside them
        listPx = px
        if (width > 0f) px = (width * 0.45f / (l.toMs - l.fromMs).coerceAtLeast(1)).coerceIn(20 * density / 1000f, 120 * density / 1000f)
        // where it is being watched stays, if that is in the line
        seek(if (t >= l.fromMs && t < l.toMs) t else (l.fromMs + l.toMs) / 2)
    }
    /** An end of the open line moved: the video shows that moment. */
    fun showEdge(start: Boolean) {
        val l = ed.captions.playing(c).firstOrNull { it.id == openId } ?: return
        seek(if (start) l.fromMs else maxOf(l.fromMs, l.toMs - 40))
    }
    // where the sound stays put while a handle is dragged, so the handle stays under the finger
    var held by remember { mutableStateOf<Long?>(null) }
    // opened at a line (the caption was tapped on a video elsewhere)
    LaunchedEffect(width > 0f) {
        if (width > 0f && !session.lineTaken) { session.lineTaken = true; CaptionsEditing.line?.let { if (CaptionsEditing.lang == null) openLine(it) else session.openTrackAt = it } }
    }
    fun playLine(l: CaptionLine) { following = true; seek(l.fromMs); stopAt = l.toMs; player?.play() }
    fun playRow(row: TrackRow) { following = true; seek(row.fromMs); stopAt = row.toMs; player?.play() }
    fun playKey() {
        if (playing) pause()
        else {
            following = true
            val l = open
            val row = openRow
            if (l != null) playLine(l) else if (row != null) playRow(row) else { if (t >= total - 50) seek(0); player?.play() }
        }
    }
    fun leaveRow() { ed.seal(); trackId = null }
    fun openTrack(id: String) {
        val row = rows.firstOrNull { it.line?.id == id } ?: return
        ed.seal(); pause()
        trackId = id
        seek(if (t >= row.fromMs && t < row.toMs) t else (row.fromMs + row.toMs) / 2)
    }
    // opened at a translation (its block was the one chosen)
    LaunchedEffect(rows, session.openTrackAt) { session.openTrackAt?.let { id -> if (rows.any { it.line?.id == id }) { openTrack(id); session.openTrackAt = null } } }
    fun choose(to: String?) {
        if (openId != null) doneLine()
        leaveRow()
        lang = to
    }
    var adding by remember { mutableStateOf(false) }
    fun trackChange(change: (Captions) -> Captions) { pause(); ed.seal(); ed.edit(change = change); ed.seal(); save(); CaptionMaker.look() }
    /** "Translate again", asked by the person: it starts at once. */
    fun translateAgain(lang: String, change: (Captions) -> Captions) { trackChange(change); Translator.ask(c.id, lang) }
    val anySecond = secondSupported() && (lines.isNotEmpty() || ed.captions.tracks.isNotEmpty())
    var full by remember { mutableStateOf(false) }
    var askAgain by remember { mutableStateOf(false) }
    var languages by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(false) }
    val states by CaptionMaker.states.collectAsState()
    val state = remember(states, store, c) { CaptionMaker.state(r, c) }
    val current by remember(lines) { derivedStateOf { CaptionEdits.lineAt(lines, t) } }
    val big = bigText()

    val history: @Composable () -> Unit = {
        EditorIconButton(Icons.AutoMirrored.Outlined.Undo, "Undo", ed.canUndo) { pause(); ed.undo() }
        EditorIconButton(Icons.AutoMirrored.Outlined.Redo, "Redo", ed.canRedo) { pause(); ed.redo() }
    }
    fun close() { pause(); ed.edit { CaptionEdits.tidy(it) }; save(); onClose() }

    Dialog(onDismissRequest = { close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        BackHandler(enabled = openId != null && !full) { leaveLine() }
        BackHandler(enabled = trackId != null && !full) { leaveRow() }
        BackHandler(enabled = full) { full = false }
        Box(Modifier.fillMaxSize().background(T.ground)) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                EditorTop(small = clipTitle(r, c), title = "Captions", onClose = { close() }, action = "Done", actionEnabled = true,
                    onAction = { close() },
                    menu = {
                        if (second != null) {
                            val name = Languages.name(second)
                            EditorMenuItem("Translate all again", Icons.Outlined.Refresh) { leaveRow(); translateAgain(second) { CaptionTracks.againAll(it, second) } }
                            EditorMenuItem("Clear the words", Icons.AutoMirrored.Outlined.Backspace) {
                                leaveRow(); trackChange { CaptionTracks.clear(it, second) }
                                Director.toast("$name words cleared", action = "Undo" to { ed.undo() })
                            }
                            EditorMenuItem("Remove $name", Icons.Outlined.Delete) {
                                leaveRow(); lang = null; trackChange { CaptionTracks.remove(it, second) }
                                Director.toast("$name removed", action = "Undo" to { ed.undo() })
                            }
                            EditorMenuItem("Copy all the words", Icons.Outlined.ContentCopy) {
                                context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                                    android.content.ClipData.newPlainText("Captions", CaptionEdits.allWords(CaptionTracks.lines(ed.captions, second, lines))))
                                Director.toast("Copied")
                            }
                        } else {
                        EditorMenuItem("Generate again", Icons.Outlined.Refresh) { askAgain = true }
                        // only British English until the other languages are downloaded (Settings)
                        if (CaptionSettings.languages.size > 1) EditorMenuItem("Language", Icons.Outlined.Language) { languages = true }
                        EditorMenuItem("Copy all the words", Icons.Outlined.ContentCopy) {
                            context.getSystemService(android.content.ClipboardManager::class.java)
                                ?.setPrimaryClip(android.content.ClipData.newPlainText("Captions", CaptionEdits.allWords(lines)))
                            Director.toast("Copied")
                        }
                        }
                    },
                    extra = { if (!big) history() })
                // with large text the name needs the bar's room: Undo and Redo get a row under it
                if (big) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) { history() }
                if (anySecond) LanguageChips(ed.captions, second, { choose(it) }) { pause(); adding = true }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val screenW = constraints.maxWidth.toFloat()
                    LaunchedEffect(screenW) { width = screenW }
                    val share = captionRoom(maxHeight.value, maxWidth.value, video?.aspect, open != null || openRow != null, big)
                    val shownSecond = remember(ed.captions, lines, second) { second?.let { it to CaptionTracks.lines(ed.captions, it, lines) } }
                    Column(Modifier.fillMaxSize()) {
                        if (video != null) Box(Modifier.fillMaxWidth().height(share.video.dp).testTag("captionVideo").background(Color.Black), contentAlignment = Alignment.Center) {
                            if (!full) CaptionScreen(player, video.aspect, lines, open?.takeIf { !playing }, style, { t }, shownSecond, openRow?.line?.id?.takeIf { !playing }) { pause(); openLine(it) }
                        }
                        if (share.strip) CaptionStrip({ held ?: t }, total, peaks, lines, openId ?: openRow?.of?.first()?.id ?: lines.getOrNull(current)?.id, open != null,
                            px, onZoom = { f -> px = (px * f).coerceIn(2 * density / 1000f, 300 * density / 1000f) },
                            onSeek = { pause(); seek(it) },
                            onLine = { id -> if (second == null) openLine(id) else rows.firstOrNull { r -> r.of.any { it.id == id } }?.line?.let { openTrack(it.id) } },
                            onEdge = { start, ms, drag ->
                                val id = openId
                                if (id != null) {
                                    if (held == null) { pause(); held = t }
                                    ed.edit("drag:$drag") {
                                        if (start) CaptionEdits.setStart(it, c, id, ms, moveAfter) else CaptionEdits.setEnd(it, c, id, ms, moveAfter)
                                    }
                                    showEdge(start)
                                }
                            }, onEdgeEnd = { held = null })
                        if (share.transport) EditorTransport(left = { EditorTime(t, total) }, playing = playing, enabled = player != null && total > 1, onPlay = { playKey() },
                            right = {
                                when {
                                    open != null || openRow != null -> Text("Plays this line", style = Type.body.copy(color = T.text2), modifier = Modifier.padding(end = 12.dp))
                                    video != null -> EditorIconButton(Icons.Outlined.Fullscreen, "Full screen") { full = true }
                                    else -> FollowKey(following) { following = it }
                                }
                            })
                        val line = open
                        if (second != null) {
                            val row = openRow
                            val now = rows.indexOfFirst { t >= it.fromMs && t < it.toMs }
                            if (row == null) TrackList(ed.captions, second, rows, now, following, playing, onScrolled = { following = false },
                                onOpen = { openTrack(it) }, onPlay = { playRow(it) }, onAgain = { id -> translateAgain(second) { CaptionTracks.again(it, second, id) } },
                                onKeep = { id -> trackChange { CaptionTracks.keepMine(it, second, id) } }, modifier = Modifier.weight(1f))
                            else TrackEditor(ed.captions, second, row, ed, onAgain = { leaveRow(); translateAgain(second) { CaptionTracks.again(it, second, row.line!!.id) } },
                                onKeep = { trackChange { CaptionTracks.keepMine(it, second, row.line!!.id) } }, modifier = Modifier.weight(1f))
                        } else if (line == null) CaptionList(lines, current, following, playing,
                            notes = listOfNotNull(
                                (state as? CaptionState.Making)?.let { "Generating captions · ${it.percent?.let { p -> "$p%" } ?: "Getting ready"}" to T.text2 },
                                (state as? CaptionState.Waiting)?.let { it.why to T.text2 },
                                (state as? CaptionState.Failed)?.let { it.why to Tints.amber.ink },
                                if (picture?.stale == true) STALE to Tints.amber.ink else null,
                                if (lines.any { l -> l.words.any { it.unsure } }) HINT to T.warning else null),
                            none = if (removedAll(ed.captions)) "You removed all the captions" else "No captions yet.",
                            key = when {
                                (state as? CaptionState.Waiting)?.canForce == true -> "Generate now" to { CaptionMaker.force(c.id) }
                                (state as? CaptionState.Making)?.asked == true || (state as? CaptionState.Waiting)?.asked == true ->
                                    "Cancel" to { CaptionRewrite.before.remove(c.id); CaptionMaker.cancel(c.id) }
                                else -> null
                            },
                            onScrolled = { following = false }, onOpen = { openLine(it) }, onPlay = { playLine(it) }, modifier = Modifier.weight(1f))
                        else LineEditor(line, ed, c, moveAfter, { moveAfter = it }, onCursor = { cursor = line.id to it },
                            onMoved = { pause(); showEdge(it) }, modifier = Modifier.weight(1f))
                    }
                }
                Box(Modifier.fillMaxWidth().background(T.surface)) {
                    val line = open
                    if (second != null) {
                        val row = openRow
                        if (row != null) ToolRow(fit = true) {
                            ToolKey("Done", Icons.Outlined.Check, main = true) { pause(); leaveRow() }
                            ToolKey("Translate again", Icons.Outlined.Refresh) { leaveRow(); translateAgain(second) { CaptionTracks.again(it, second, row.line!!.id) } }
                        }
                    } else if (line == null) ToolRow(fit = true) {
                        val free by remember(lines) { derivedStateOf { CaptionEdits.room(lines, total, t) != null } }
                        ToolKey("Add a line", Icons.Outlined.Add, enabled = free) {
                            pause()
                            val id = ClipStore.newId()
                            ed.edit { CaptionEdits.add(it, c, t, id) }
                            openLine(id)
                        }
                    } else ToolRow(fit = true) {
                        val i = lines.indexOfFirst { it.id == line.id }
                        ToolKey("Done", Icons.Outlined.Check, main = true) { pause(); doneLine() }
                        ToolKey("Split here", StudioIcons.split, enabled = line.words.size > 1) {
                            pause()
                            // at the cursor when it stands between two words, else at the playhead
                            val at = cursor?.takeIf { it.first == line.id }?.second?.takeIf { it in 1 until line.words.size }
                                ?: CaptionEdits.wordsBefore(line, t)
                            val next = CaptionEdits.split(ed.captions, c, line.id, at, ClipStore.newId())
                            if (next === ed.captions) Director.toast("Put the cursor between two words, then tap Split here.")
                            else { ed.seal(); ed.edit { next }; ed.seal(); cursor = null }
                        }
                        ToolKey("Join to next", JoinIcon, enabled = i >= 0 && i < lines.lastIndex) {
                            pause(); ed.seal(); ed.edit { CaptionEdits.join(it, c, line.id) }; ed.seal()
                        }
                        ToolKey("Delete line", Icons.Outlined.Delete, negative = true) {
                            pause(); ed.seal(); ed.edit { CaptionEdits.delete(it, line.id) }; ed.seal(); leaveLine()
                        }
                    }
                }
            }
            if (full && video != null) Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CaptionScreen(player, video.aspect, lines, null, style, { t }, second?.let { it to CaptionTracks.lines(ed.captions, it, lines) }) { full = false; pause(); openLine(it) }
                    Box(Modifier.align(Alignment.TopStart).padding(4.dp)) { EditorIconButton(Icons.Outlined.Close, "Leave full screen") { full = false } }
                }
                EditorTransport(left = { EditorTime(t, total) }, playing = playing, enabled = player != null, onPlay = { playKey() }, right = {})
            }
            Messages(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 56.dp))
        }
    }

    if (askAgain) androidx.compose.material3.AlertDialog(
        onDismissRequest = { askAgain = false }, containerColor = T.surface,
        title = { Text("Generate again?", style = Type.cardTitle) },
        text = { Text(rewriteWords(ed.captions),
            style = Type.body.copy(color = T.text2)) },
        confirmButton = { androidx.compose.material3.TextButton({
            askAgain = false; leaveLine(); save()
            CaptionRewrite.ask(c.id)
            if (!CaptionModel.stateFor(CaptionSettings.language.value).ready) setup = true
        }) { Text("Generate", color = T.accent) } },
        dismissButton = { androidx.compose.material3.TextButton({ askAgain = false }) { Text("Cancel", color = T.text2) } },
    )
    if (languages) LanguageSheet { languages = false }
    if (adding) AddLanguageSheet(ed.captions, { adding = false }) { choice ->
        adding = false
        if (openId != null) doneLine()
        leaveRow()
        trackChange { CaptionTracks.add(it, choice.code) }
        LanguageStore.download(choice.directions)
        Translator.ask(c.id, choice.code)
        lang = choice.code
    }
    if (setup) CaptionSetupSheet { setup = false }
}

/** What "Generate again?" says will happen. Corrected translations are never replaced: they move to the new lines. */
internal fun rewriteWords(c: Captions): String = when {
    !CaptionEdits.changedByHand(c) -> "They are generated again from the audio."
    c.tracks.any { t -> t.lines.any { it.state == TrackState.CORRECTED } } -> "Your corrections to the captions will be replaced. Corrected translations are kept."
    else -> "Your corrections will be replaced."
}

/** "Follow the sound": whether the list keeps the line being said in view. */
@Composable
private fun FollowKey(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        // its place is kept when it is off, so nothing moves
        Box(Modifier.size(18.dp)) { if (on) Icon(Icons.Outlined.Check, null, tint = T.primary, modifier = Modifier.size(18.dp)) }
        Text("Follow the sound", style = Type.body.copy(color = if (on) T.text else T.muted), modifier = Modifier.padding(start = 4.dp))
    }
}

/**
 * The video with the caption on it, as it will look; [editing] is the open line, shown whatever the moment. A tap on the
 * caption opens its line.
 */
@Composable
private fun CaptionScreen(player: StudioPlayer?, aspect: Float, lines: List<CaptionLine>, editing: CaptionLine?, style: CaptionStyle,
                          t: () -> Long, second: Pair<String, List<CaptionLine>>? = null, secondOpen: String? = null, onLine: (String) -> Unit) {
    var surface by remember { mutableStateOf<Surface?>(null) }
    DisposableEffect(player, surface) {
        val s = surface
        if (player != null && s != null) player.setSurface(s)
        onDispose { if (player != null && s != null) player.clearSurface(s) }
    }
    val still = CaptionsForShots.frame
    Box(Modifier.aspectRatio(aspect)) {
        KeepScreenOn(player?.playing == true)
        if (still != null) androidx.compose.foundation.Image(still, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else AndroidView(factory = { ctx ->
            SurfaceView(ctx).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) { surface = h.surface }
                    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                    override fun surfaceDestroyed(h: SurfaceHolder) { player?.clearSurface(h.surface); surface = null }
                })
            }
        }, modifier = Modifier.fillMaxSize())
        // read as it is drawn: playing redraws the words and nothing more
        val asked by rememberUpdatedState(editing)
        val line by remember(lines, style) { derivedStateOf { asked ?: lines.getOrNull(CaptionVideo.shownAt(lines, t(), style)) } }
        fun moment(l: CaptionLine) = t().coerceIn(l.fromMs, maxOf(l.fromMs, l.toMs - 1))
        val lineNow by rememberUpdatedState(line)
        val tap by rememberUpdatedState(onLine)
        val secondShown by rememberUpdatedState(second != null)
        val context = LocalContext.current
        val secondStyle = remember(second?.first) {
            second?.first?.let { (CaptionsEditing.secondStyles[it] ?: SecondLook.get(context) ?: Layers.SECOND_LOOK).copy(on = true) }
        }
        val shownSecond by remember(second) { derivedStateOf {
            second?.second?.let { all -> all.firstOrNull { it.id == secondOpen } ?: t().let { now -> all.firstOrNull { now >= it.fromMs && now < it.toMs } } }
        } }
        Canvas(Modifier.fillMaxSize().testTag("captionPicture")
            .then(shownSecond?.let { l -> Modifier.semantics { contentDescription = l.text } } ?: Modifier).pointerInput(style) {
            detectTapGestures { at ->
                if (secondShown) return@detectTapGestures
                val l = lineNow ?: return@detectTapGestures
                val r = CaptionVideo.rect(size.width, size.height, l, moment(l), style) ?: return@detectTapGestures
                if (touches(r, at.x, at.y, 48.dp.toPx())) tap(l.id)
            }
        }.semantics {
            contentDescription = line?.takeIf { second == null }?.let { "Caption: ${it.text}" } ?: "The video"
            line?.takeIf { second == null }?.let { l -> onClick("Change this line") { tap(l.id); true } }
        }) {
            val now = line
            if (second == null) {
                if (now != null) drawIntoCanvas { CaptionVideo.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), now, moment(now), style) }
            } else if (shownSecond != null || now != null) {
                // both, each in its own look, placed as the video has them
                val at = shownSecond?.let { t().coerceIn(it.fromMs, maxOf(it.fromMs, it.toMs - 1)) } ?: moment(now!!)
                val layers = listOfNotNull(CaptionLayer(listOfNotNull(now), style), shownSecond?.let { CaptionLayer(listOf(it), secondStyle!!, second.first) })
                drawIntoCanvas { CaptionVideo.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt(), layers, at) }
            }
        }
    }
}

/** Whether ([x], [y]) is on [r], made at least [least] tall and wide to touch. */
internal fun touches(r: android.graphics.RectF, x: Float, y: Float, least: Float): Boolean {
    val dx = maxOf(0f, least - r.width()) / 2; val dy = maxOf(0f, least - r.height()) / 2
    return x >= r.left - dx && x <= r.right + dx && y >= r.top - dy && y <= r.bottom + dy
}

/** A line's words with the unsure ones amber and underlined. */
private fun marked(line: CaptionLine): AnnotatedString = buildAnnotatedString {
    line.words.forEachIndexed { i, w ->
        if (i > 0) append(" ")
        if (w.unsure) { pushStyle(SpanStyle(color = T.warning, textDecoration = TextDecoration.Underline)); append(w.text); pop() } else append(w.text)
    }
}

/** The line as a screen reader says it. */
internal fun spoken(line: CaptionLine): String = line.words.joinToString(" ") { if (it.unsure) "${it.text} (check this word)" else it.text }

/** The lines, one under another: the one being said lit, and kept in view while playing until the person scrolls. */
@Composable
private fun CaptionList(lines: List<CaptionLine>, current: Int, following: Boolean, playing: Boolean, notes: List<Pair<String, Color>>,
                        none: String, key: Pair<String, () -> Unit>?, onScrolled: () -> Unit, onOpen: (String) -> Unit, onPlay: (CaptionLine) -> Unit, modifier: Modifier) {
    val list = rememberLazyListState()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val scrolled by rememberUpdatedState(onScrolled)
    LaunchedEffect(dragged) { if (dragged) scrolled() }
    LaunchedEffect(current, following, playing) {
        if (!following || current < 0) return@LaunchedEffect
        val at = current + notes.size + if (key == null) 0 else 1
        val seen = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == at }
        // already whole on screen: nothing moves
        if (seen != null && seen.offset >= 0 && seen.offset + seen.size <= list.layoutInfo.viewportEndOffset) return@LaunchedEffect
        list.animateScrollToItem((at - 1).coerceAtLeast(0))
    }
    LazyColumn(modifier.fillMaxWidth(), list, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        notes.forEach { (words, ink) ->
            item(key = words) { Text(words, style = Type.body.copy(color = ink), modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)) }
        }
        if (key != null) item(key = "key") { Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = Alignment.CenterEnd) { PagePill(key.first, onClick = key.second) } }
        if (lines.isEmpty()) item(key = "none") { Text(none, style = Type.body.copy(color = T.text2), modifier = Modifier.padding(6.dp)) }
        itemsIndexed(lines, key = { _, l -> l.id }, contentType = { _, _ -> "line" }) { i, l ->
            val on = i == current
            val shape = if (i == 0) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 8.dp, bottomEnd = 8.dp) else RoundedCornerShape(8.dp)
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape).background(if (on) CaptionColors.row else T.surface)
                .then(if (on) Modifier.border(2.dp, CaptionColors.mint, shape) else Modifier), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 56.dp).clickable(role = Role.Button, onClickLabel = "Change it") { onOpen(l.id) }
                    .clearAndSetSemantics {
                        contentDescription = "${hms(l.fromMs)}, ${spoken(l)}"; role = Role.Button; selected = on
                        onClick("Change it") { onOpen(l.id); true }
                    }.padding(start = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(hms(l.fromMs), style = Type.body.copy(fontSize = 13.sp, color = T.muted, fontFeatureSettings = "tnum"), modifier = Modifier.widthIn(min = 44.dp))
                    Text(marked(l), style = Type.bodyLarge, modifier = Modifier.weight(1f).padding(start = 8.dp))
                }
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onPlay(l) }.semantics { contentDescription = "Play this line, ${hms(l.fromMs)}" },
                    contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PlayArrow, null, tint = T.text2) }
            }
        }
    }
}

/** The open line: its words, when it starts and ends, and whether the lines after it move with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineEditor(line: CaptionLine, ed: CaptionEditor, c: Clip, moveAfter: Boolean, onMoveAfter: (Boolean) -> Unit, onCursor: (Int) -> Unit,
                       onMoved: (start: Boolean) -> Unit, modifier: Modifier) {
    var field by remember(line.id) { mutableStateOf(TextFieldValue(line.text, TextRange(line.text.length))) }
    // changed from outside the box (undo, split, join)
    if (CaptionEdits.tokens(field.text) != CaptionEdits.tokens(line.text)) field = TextFieldValue(line.text, TextRange(line.text.length))
    // words are worked out from the line as it was before the typing began, so typing letter by letter shifts nothing
    val base = remember(line.id, line.fromMs, line.toMs, ed.turns) { ed.captions.lines.firstOrNull { it.id == line.id } }
    val unsure = remember(line) { line.words.filter { it.unsure }.map { it.text }.toSet() }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Lab("Words")
        OutlinedTextField(field, { now ->
            field = now
            onCursor(CaptionEdits.wordsBefore(now.text, now.selection.start))
            ed.edit("text:${line.id}") { cur ->
                val from = base ?: return@edit cur
                CaptionEdits.retext(cur.copy(lines = cur.lines.map { if (it.id == line.id) from else it }), c, line.id, now.text)
            }
        }, Modifier.fillMaxWidth().semantics { contentDescription = if (unsure.isEmpty()) "Words" else "Words. Check: ${unsure.joinToString()}" },
            minLines = 2, shape = RoundedCornerShape(16.dp), textStyle = Type.body.copy(fontSize = 19.sp, lineHeight = 26.sp),
            visualTransformation = marks(unsure),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = T.primary, unfocusedBorderColor = T.control, focusedTextColor = T.text, unfocusedTextColor = T.text, cursorColor = T.primary))
        val times: @Composable (Modifier) -> Unit = { m ->
            for (start in listOf(true, false)) Column(m, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val word = if (start) "Starts" else "Ends"
                Lab(word)
                val at = if (start) line.fromMs else line.toMs
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface2), verticalAlignment = Alignment.CenterVertically) {
                    fun step(by: Long, hold: Int) {
                        ed.edit("hold:$hold") { now ->
                            val l = now.playing(c).firstOrNull { it.id == line.id } ?: return@edit now
                            if (start) CaptionEdits.setStart(now, c, line.id, l.fromMs + by, moveAfter) else CaptionEdits.setEnd(now, c, line.id, l.toMs + by, moveAfter)
                        }
                        onMoved(start)
                    }
                    HoldKey("−", "$word earlier") { step(-100, it) }
                    Text(editorClock(at), style = Type.body.copy(fontSize = 18.sp, fontFeatureSettings = "tnum"), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f).semantics { contentDescription = "$word at ${editorClock(at)}"; liveRegion = LiveRegionMode.Polite })
                    HoldKey("+", "$word later") { step(100, it) }
                }
            }
        }
        if (bigText()) times(Modifier.fillMaxWidth()) else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { times(Modifier.weight(1f)) }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(T.surface2)
            .toggleable(moveAfter, role = Role.Switch, onValueChange = onMoveAfter).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Move the lines after it too", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium))
                Text("If they are all early or late", style = Type.meta.copy(color = T.text2))
            }
            androidx.compose.material3.Switch(moveAfter, null, colors = switchColors())
        }
    }
}

/** The unsure words underlined in amber in the box, wherever they stand. */
private fun marks(unsure: Set<String>) = VisualTransformation { text ->
    TransformedText(buildAnnotatedString {
        append(text.text)
        if (unsure.isNotEmpty()) for (m in Regex("\\S+").findAll(text.text)) if (m.value in unsure)
            addStyle(SpanStyle(color = T.warning, textDecoration = TextDecoration.Underline), m.range.first, m.range.last + 1)
    }, OffsetMapping.Identity)
}

/** − or +: once on a tap, again and again while held. [onStep] is told which press it is, so a hold is one step to undo. */
@Composable
private fun HoldKey(sign: String, name: String, onStep: (Int) -> Unit) {
    val step by rememberUpdatedState(onStep)
    var held by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(held) {
        val press = held ?: return@LaunchedEffect
        delay(450)
        while (true) { step(press); delay(90) }
    }
    Box(Modifier.size(52.dp).clip(CircleShape).pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown()
            val press = presses++
            Feedback.tap()
            step(press)
            held = press
            try { waitForUpOrCancellation() } finally { held = null }
        }
    }.semantics { contentDescription = name; role = Role.Button; onClick { step(presses++); true } }, contentAlignment = Alignment.Center) {
        Text(sign, style = Type.body.copy(fontSize = 26.sp, color = T.primary, fontWeight = FontWeight.SemiBold))
    }
}

private var presses = 0

/** The language captions are written in. */
@Composable
private fun LanguageSheet(onDismiss: () -> Unit) {
    val language by CaptionSettings.language.collectAsState()
    MockSheet(onDismiss, scroll = false) {
        SheetTitle("Language", "For captions generated from now on.")
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            items(CaptionSettings.languages.size) { i ->
                val (code, name) = CaptionSettings.languages[i]
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(code == language, role = Role.RadioButton) {
                    CaptionSettings.set(language = code); onDismiss()
                }, verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.RadioButton(code == language, null)
                    Text(name, style = Type.bodyLarge, modifier = Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

/** →← : two lines made one. */
private val JoinIcon = androidx.compose.ui.graphics.vector.ImageVector.Builder("join", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = androidx.compose.ui.graphics.SolidColor(Color.Black), strokeLineWidth = 1.8f,
        strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round) {
        moveTo(3f, 12f); lineTo(10f, 12f); moveTo(7f, 9f); lineTo(10f, 12f); lineTo(7f, 15f)
        moveTo(21f, 12f); lineTo(14f, 12f); moveTo(17f, 9f); lineTo(14f, 12f); lineTo(17f, 15f)
    }
}.build()
