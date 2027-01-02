package dev.sharptalons.obsdirector.ui

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.MutableState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Forward5
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Replay5
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.PeaksCache
import dev.sharptalons.obsdirector.audio.Trim
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.PhoneVideos
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.RepairManager
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.playingAt
import dev.sharptalons.obsdirector.core.ClipLists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "4:05", or "1:02:09" past an hour. */
internal fun playTime(ms: Long): String {
    val t = ms.coerceAtLeast(0) / 1000
    return if (t >= 3600) "%d:%02d:%02d".format(t / 3600, t / 60 % 60, t % 60) else "%d:%02d".format(t / 60, t % 60)
}

/** What is playing: a clip (with its recording) or an AAC file, by the player's key. */
internal data class Playing(val title: String, val sub: String, val r: Recording?, val c: Clip?, val aac: String?)

internal fun playingOf(all: List<Recording>, key: String): Playing {
    if (key.startsWith("aac:")) {
        val file = key.removePrefix("aac:")
        // the PC's copy, or else what the phone heard itself
        return if (runCatching { Director.aacFile(file).exists() }.getOrDefault(true)) Playing(file.substringBeforeLast('.') + ".m4a", "OBS recording, saved on this phone", null, null, file)
            else Playing(file.substringBeforeLast('.'), "OBS recording, heard on this phone", null, null, file)
    }
    // a session's whole sound
    if (key.startsWith("session:")) all.firstOrNull { it.file == key.removePrefix("session:") }?.let {
        return Playing(sessionDateWords(it.startedAt + it.shownFromMs), "Session, saved on this phone", it, null, null)
    }
    val r = all.firstOrNull { key.startsWith(it.file + ":") }
    val c = r?.clips?.firstOrNull { clipKey(r, it) == key }
    return if (r != null && c != null) Playing(clipTitle(r, c), "${clipClock(r, c)} · ${recordingDay(c.createdAt)}", r, c, null)
    else Playing("Playing", "", null, null, null)
}

/**
 * The players' times, worked out without Android. A clip's sound is counted along what it keeps ("kept" times: its cut-outs left
 * out, as the seek bar shows it); a clip's video is in its own times, made of [VideoPart]s each standing for a stretch of the OBS
 * recording (or for none: extra time at the ends, still pictures). Switching between them goes through the OBS recording's time,
 * so the moment is the same even when parts were cut out of the sound or out of the video.
 */
internal object PlayerTimes {
    /** How far into [fromMs]..[toMs] moment [ms] is, cut-outs not counted. */
    fun kept(ms: Long, fromMs: Long, toMs: Long, skips: List<Pair<Long, Long>>): Long {
        var kept = 0L; var t = fromMs
        val at = ms.coerceIn(fromMs, toMs)
        for ((a, b) in skips.sortedBy { it.first }) {
            if (at < a) break
            kept += (a - t).coerceAtLeast(0); t = maxOf(t, b)
            if (at < b) return kept
        }
        return kept + (at - t).coerceAtLeast(0)
    }

    /** The moment [keptMs] into [fromMs]..[toMs] (cut-outs not counted): the opposite of [kept]. */
    fun moment(keptMs: Long, fromMs: Long, toMs: Long, skips: List<Pair<Long, Long>>): Long {
        var t = fromMs; var left = keptMs.coerceAtLeast(0)
        for ((a, b) in skips.sortedBy { it.first }) {
            if (b <= t) continue
            if (t + left < a) return t + left
            left -= (a - t).coerceAtLeast(0); t = maxOf(t, b)
        }
        return (t + left).coerceIn(fromMs, toMs)
    }

    /** How long [fromMs]..[toMs] is without its cut-outs. */
    fun length(fromMs: Long, toMs: Long, skips: List<Pair<Long, Long>>): Long = kept(toMs, fromMs, toMs, skips)

    private fun same(a: String, b: String) = a.substringBeforeLast('.') == b.substringBeforeLast('.')

    /**
     * Where moment [ms] of clip [c] (the entry's own time) is in its video: through the OBS recording's time and the video's [parts].
     * A moment the video hasn't got (cut out of it in Clip Studio) gives the next moment it has; with no way to map it, the moment
     * counted along what the clip keeps (the video holds the kept parts only).
     */
    fun videoAt(ms: Long, r: Recording?, c: Clip, obsFile: String, parts: List<VideoPart>?, lengthMs: Long): Long {
        val fallback = kept(ms, c.startMs, c.endMs, c.cleanSkips().map { it.fromMs to it.toMs }).coerceIn(0, lengthMs.coerceAtLeast(0))
        val ps = parts?.takeIf { p -> p.any { it.fileMs >= 0 } } ?: return fallback
        val f = r?.toObsFile(ms)?.takeIf { same(it.first, obsFile) }?.second ?: return fallback
        var at = 0L
        for (p in ps) {
            if (p.fileMs >= 0 && f >= p.fileMs && f < p.fileMs + p.lengthMs) return at + (f - p.fileMs)
            at += p.lengthMs
        }
        // not in the video: the next moment it has, else the end of the last moment it has
        at = 0L
        for (p in ps) { if (p.fileMs > f) return at; at += p.lengthMs }
        at = 0L; var end = 0L
        for (p in ps) { at += p.lengthMs; if (p.fileMs >= 0) end = at }
        return (end - 1).coerceAtLeast(0)
    }

    /**
     * The moment of clip [c] (the entry's own time) at time [videoMs] of its video: the opposite of [videoAt]. Extra time at the
     * ends and still pictures give the nearest moment the video stands for; it is kept inside the clip and off its cut-outs.
     */
    fun soundAt(videoMs: Long, r: Recording?, c: Clip, obsFile: String, parts: List<VideoPart>?): Long {
        val skips = c.cleanSkips().map { it.fromMs to it.toMs }
        fun inClip(ms: Long) = dev.sharptalons.obsdirector.audio.ClipPlaylist.pastSkips(ms.coerceIn(c.startMs, (c.endMs - 100).coerceAtLeast(c.startMs)), skips)
            .coerceAtMost((c.endMs - 100).coerceAtLeast(c.startMs))
        val ps = parts?.takeIf { p -> p.any { it.fileMs >= 0 } }
        if (ps == null || r == null) return inClip(moment(videoMs, c.startMs, c.endMs, skips))
        val f = fileAt(ps, videoMs) ?: return inClip(moment(videoMs, c.startMs, c.endMs, skips))
        val s = r.fromObsFile(obsFile, f) ?: r.obsSpans().firstOrNull { same(it.file, obsFile) }?.let { sp -> sp.fromMs + f - sp.obsStartMs }
        return inClip(s ?: moment(videoMs, c.startMs, c.endMs, skips))
    }

    /**
     * Where Edit audio's playhead starts for clip [c] ([key] is its sound's): the moment of its sound that is playing or paused,
     * inside the clip and past a cut-out, as Play would go on. Null (the clip's start) with nothing of it loaded, or played to its end.
     */
    fun editMoment(c: Clip, key: String, sound: ClipPlayer.State): Long? {
        if (!sound.playing || sound.key != key || sound.ended || sound.posMs >= sound.toMs) return null
        val skips = c.cleanSkips().map { it.fromMs to it.toMs }
        return dev.sharptalons.obsdirector.audio.ClipPlaylist.pastSkips(sound.posMs.coerceIn(c.startMs, c.endMs), skips)
    }

    /** The same from the clip's video, at [videoMs] of it ([soundAt]); null once it has [ended]. */
    fun editMomentInVideo(videoMs: Long, ended: Boolean, r: Recording?, c: Clip, obsFile: String, parts: List<VideoPart>?): Long? =
        if (ended) null else soundAt(videoMs, r, c, obsFile, parts)

    /** The OBS recording's time at [t] of a video made of [parts]; a part standing for no moment gives the nearest one. */
    private fun fileAt(parts: List<VideoPart>, t: Long): Long? {
        var at = 0L
        var before: Long? = null
        for ((i, p) in parts.withIndex()) {
            val last = i == parts.lastIndex
            if (t < at + p.lengthMs || last) {
                if (p.fileMs >= 0) return p.fileMs + (t - at).coerceIn(0, p.lengthMs - 1)
                // extra time or a still: the moment just after it, else the one just before
                var a2 = at + p.lengthMs
                for (q in parts.drop(i + 1)) { if (q.fileMs >= 0) return q.fileMs; a2 += q.lengthMs }
                return before
            }
            if (p.fileMs >= 0) before = p.fileMs + p.lengthMs - 1
            at += p.lengthMs
        }
        return before
    }

    /** The clips before and after [id] in [clips] (a session's, in list order: by when they start); null at the ends. */
    fun neighbours(clips: List<Clip>, id: String): Pair<Clip?, Clip?> {
        val list = clips.sortedBy { it.startMs }
        val i = list.indexOfFirst { it.id == id }
        if (i < 0) return null to null
        return list.getOrNull(i - 1) to list.getOrNull(i + 1)
    }

    /** Previous clip: more than 3 s in, it goes back to the start of this one first. */
    fun previousRestarts(keptPosMs: Long): Boolean = keptPosMs > RESTART_MS

    const val RESTART_MS = 3000L
}

/** The full player page is up (else only the mini player shows), and who asked for it to open. */
object PlayerUi {
    internal val wanted = MutableStateFlow<String?>(null)
    /** the page is showing (true) or only the mini player (false); for the sound and the video alike */
    internal val page = MutableStateFlow(false)
    internal val fullScreen = MutableStateFlow(false)
    /** the sound's spectrum over the whole screen ([FullScreenSpectrum]) */
    internal val fullGraph = MutableStateFlow(false)
    /** Asks for the page to open as soon as the sound for [key] starts (Play clip on a clip's sheet). */
    fun openWhenPlaying(key: String) { wanted.value = key }
}

/**
 * What the player's keys and gestures do. The page only ever calls these, so the screenshots and checks can count and stand in
 * for them; the app never changes them.
 */
internal object PlayerDo {
    var seekSound: (Long) -> Unit = { ClipPlayer.seek(it) }
    var seekVideo: (Int) -> Unit = { VideoNow.seek(it) }
    /** plays clip [c] of [r] from moment [atMs] (waiting there when paused) */
    var startSound: (Recording, Clip, Long, Boolean) -> Unit = { r, c, at, paused -> startClipSound(r, c, at, paused) }
    var openVideo: (VideoNow.Item, Int, Boolean) -> Unit = { i, at, paused -> VideoNow.open(i, at, paused) }
    /** the parts of a video, worked out off the main thread (it may read the file's length) */
    var partsOf: suspend (PhoneVideo) -> List<VideoPart>? = { v -> withContext(Dispatchers.IO) { runCatching { VideoEdit.partsOf(v) }.getOrNull() } }
}

private val playerScope = MainScope()

/** Loads clip [c]'s sound and plays it from [at] (or waits there, [paused]); as [Director.playClip], with the same ticket rules. */
private fun startClipSound(r: Recording, c: Clip, at: Long, paused: Boolean) {
    val key = clipKey(r, c)
    val ticket = ClipPlayer.reserve(key)
    playerScope.launch {
        val pieces = withContext(dev.sharptalons.obsdirector.audio.PlayPath.dispatcher) { Director.clipAudio(r, c, c.startMs, c.endMs) }
        if (!ClipPlayer.isCurrent(ticket)) return@launch
        when {
            pieces.isEmpty() -> { ClipPlayer.cancel(ticket); Director.toast("No audio saved for this part.") }
            !ClipPlayer.play(key, pieces, c.startMs, c.endMs, at, ticket, c.cleanSkips().map { it.fromMs to it.toMs }, paused) -> {
                ClipPlayer.cancel(ticket); Director.toast("Couldn't play this audio.")
            }
        }
    }
}

/** The app's video item for clip [c]: Clip Studio, Edit audio and Share as everywhere else. */
internal fun videoItem(context: android.content.Context, r: Recording, c: Clip, v: PhoneVideo) = VideoNow.Item(v, sessionDateWords(sessionStart(r, c)), clipTitle(r, c), r, c,
    { VideoNow.close(); ClipStudioing.open(r, c) }, {
        val at = videoMoment(r, c, v)
        VideoNow.close(); ClipEditing.open(r, c, at = at)
    },
    { ShareAsk.open(r, c, video = v.path) })

/** Where the video on screen is in clip [c]'s sound, for Edit audio's playhead; asked before the video is closed. */
private fun videoMoment(r: Recording, c: Clip, v: PhoneVideo): Long? =
    PlayerTimes.editMomentInVideo(VideoNow.pos.value.toLong(), VideoNow.ended.value, r, c, v.obsFile, VideoNow.parts.value)

/**
 * Coming back: Edit audio or Clip Studio opened from the player brings the page back once it closes, at the same moment,
 * paused, with the clip's sound as it is now (saved or not). It watches the editors from outside: their open state going to
 * something and back to nothing. Opening them anywhere else is unchanged.
 */
internal object PlayerReturn {
    private var job: Job? = null

    /** [atMs]: the moment (the entry's own time) for the sound; [video], [videoMs]: the video and where it was, when it was the video. */
    fun arm(context: android.content.Context, r: Recording, c: Clip, studio: Boolean, atMs: Long, video: PhoneVideo?, videoMs: Int,
            open: StateFlow<String?> = if (studio) ClipStudioing.open else ClipEditing.open) {
        job?.cancel()
        val app = context.applicationContext
        job = playerScope.launch {
            open.first { it != null }
            open.first { it == null }
            val rr = ClipStore.recordings.value.firstOrNull { it.file == r.file } ?: return@launch
            val cc = rr.clips.firstOrNull { it.id == c.id } ?: return@launch
            val v = video?.let { PhoneVideos.videos.value.values.firstOrNull { x -> x.clipId == cc.id } }
            PlayerUi.page.value = true
            if (v != null && video != null) {
                // Clip Studio may have saved a new video: the same moment of the recording in it
                val same = v.path == video.path && v.savedAt == video.savedAt && v.parts == video.parts
                val at = if (same) videoMs.toLong() else {
                    val moment = PlayerTimes.soundAt(videoMs.toLong(), r, c, video.obsFile, PlayerDo.partsOf(video))
                    PlayerTimes.videoAt(moment, rr, cc, v.obsFile, PlayerDo.partsOf(v), v.lengthMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
                }
                PlayerDo.openVideo(videoItem(app, rr, cc, v), at.toInt(), true)
            }
            else {
                // the sound, or the video's moment in it when the video is gone
                val moment = if (video != null) PlayerTimes.soundAt(videoMs.toLong(), r, c, video.obsFile, PlayerDo.partsOf(video)) else atMs
                val skips = cc.cleanSkips().map { it.fromMs to it.toMs }
                PlayerDo.startSound(rr, cc, dev.sharptalons.obsdirector.audio.ClipPlaylist.pastSkips(moment.coerceIn(cc.startMs, (cc.endMs - 100).coerceAtLeast(cc.startMs)), skips), true)
            }
        }
    }
}

/**
 * The mini player above the tabs while a clip or an AAC file plays, and the full player page. The pill rises in from the tabs when
 * a clip starts and sinks away when the sound ends; a tap opens the page, which slides up over everything. It belongs to the app's
 * frame, so it stays on every tab until the sound ends.
 */
@Composable
fun MiniPlayer() {
    val p by ClipPlayer.playback.collectAsState()
    val page by PlayerUi.page.collectAsState()
    val on = p.playing && p.key.contains(':')
    // Play clip on a clip's sheet: the page opens once its sound starts
    val wanted by PlayerUi.wanted.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    LaunchedEffect(wanted, loading, on, p.key) {
        val w = wanted ?: return@LaunchedEffect
        if (on && p.key == w) { PlayerUi.page.value = true; PlayerUi.wanted.value = null } else if (loading != w) PlayerUi.wanted.value = null
    }
    // the last thing that played, so the pill can sink away showing it
    var shown by remember { mutableStateOf(p) }
    if (on) shown = p
    val all by ClipStore.recordings.collectAsState()
    val video by VideoNow.item.collectAsState()
    AnimatedVisibility(on && !page && video == null, enter = slideInVertically(spring(dampingRatio = 0.78f, stiffness = 380f)) { it } + fadeIn() + scaleIn(initialScale = 0.92f),
        exit = slideOutVertically { it } + fadeOut()) {
        val q = shown
        val what = playingOf(all, q.key)
        val span = PlayerTimes.length(q.fromMs, q.toMs, q.skips).coerceAtLeast(1)
        val done = PlayerTimes.kept(q.posMs, q.fromMs, q.toMs, q.skips).coerceIn(0, span)
        MiniBar(what.c?.shortName() ?: what.title, "${playTime(done)} / ${playTime(span)} · Sound", !q.paused, done / span.toFloat(),
            onOpen = { PlayerUi.page.value = true }, onToggle = { ClipPlayer.toggle() }, onStop = { ClipPlayer.stop() }) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Level.session.bg), contentAlignment = Alignment.Center) {
                Box(Modifier.size(44.dp).clip(CookieShape(9, 0.06f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
                    CookieWave(null, q.fromMs, q.toMs, q.posMs, Modifier.size(width = 26.dp, height = 18.dp), bars = 7, r = what.r, c = what.c, aac = what.aac)
                }
            }
        }
    }
    PlayerPageHost()
}

/**
 * The one mini player, for the sound and the video alike (72 dp, 24 dp corners): the artwork or the moving picture, the name on
 * one line, "0:41 / 1:40 · Sound", Play/Pause, Stop playing, and a thin progress line along its foot. A tap opens the page.
 */
@Composable
internal fun MiniBar(title: String, time: String, playing: Boolean, fraction: Float, onOpen: () -> Unit, onToggle: () -> Unit, onStop: () -> Unit,
                     art: @Composable () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.padding(bottom = 8.dp).fillMaxWidth().heightIn(min = 72.dp).shadow(10.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
        .clip(shape).background(T.surfaceHigh)
        .clickable(role = Role.Button, onClickLabel = "Open the player", onClick = onOpen)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            art()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = Type.row.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(time, style = Type.mono.copy(fontSize = atLeast(12f), color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onToggle)
                .semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Filled.PlayArrow, null, tint = T.text, modifier = Modifier.size(30.dp))
            }
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onStop)
                .semantics { contentDescription = "Stop playing" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, null, tint = T.text2)
            }
        }
        // where it is: decoration only, the page has the seek bar
        Canvas(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).clearAndSetSemantics { }) {
            drawRect(T.primary, size = Size(size.width * fraction.coerceIn(0f, 1f), size.height))
        }
    }
}

/** Everything the page shows, for the sound and the video alike. Times are what the seek bar shows (see [PlayerTimes]). */
internal class PageModel(
    val key: String, val video: Boolean, val r: Recording?, val c: Clip?, val aac: String?, val v: PhoneVideo?, val item: VideoNow.Item?,
    /** the clip has its video on this phone: the Sound | Video switch shows */
    val hasVideo: Boolean,
    val title: String, val line: String, val tag: String?,
    val posMs: Long, val lenMs: Long, val playing: Boolean, val ended: Boolean, val loading: Boolean,
    val prev: Clip?, val next: Clip?, val status: String,
    /** loudness 0..1 at a time of the seek bar; null: not known */
    val loudness: ((Long) -> Float)?,
    /** the moment (entry time) for a time of the seek bar, for the sound's player */
    val momentOf: (Long) -> Long,
    /** of a session's sound: the stretches of the seek bar that are OBS's */
    val obsParts: List<Pair<Long, Long>> = emptyList(),
)

/** The page, over everything: shown while it's wanted and something plays (or is loading), never in Android's small window. */
@Composable
private fun PlayerPageHost() {
    val context = LocalContext.current
    val p by ClipPlayer.playback.collectAsState()
    val item by VideoNow.item.collectAsState()
    val page by PlayerUi.page.collectAsState()
    val pip by VideoNow.pip.collectAsState()
    val loading by ClipPlayer.loading.collectAsState()
    val soundOn = p.playing && p.key.contains(':')
    // nothing plays or is on its way: the page is done
    LaunchedEffect(soundOn, item, loading) { if (!soundOn && item == null && loading == null) { PlayerUi.page.value = false; PlayerUi.fullScreen.value = false; PlayerUi.fullGraph.value = false } }
    // the video has its own full screen: switching to it, or the page going, leaves the sound's
    val graph = remember { GraphMemory() }
    LaunchedEffect(item != null, page) { if (item != null || !page) PlayerUi.fullGraph.value = false }
    val show = page && !pip && (soundOn || item != null || loading != null)
    // the sound stays at its end while the page shows it; in the mini player it ends as before
    val holdKey = if (show && item == null && soundOn) p.key else null
    DisposableEffect(holdKey) {
        ClipPlayer.holdAtEnd = holdKey
        onDispose { if (ClipPlayer.holdAtEnd == holdKey) ClipPlayer.holdAtEnd = null }
    }
    val model = pageModel(p, item, soundOn, loading)
    // (kept as it slides away; not a state: writing one here composed the page again every frame, for as long as it showed)
    val last = remember { arrayOfNulls<PageModel>(1) }
    if (show && model != null) last[0] = model
    if (!show) graph.levels = null
    val vis = remember { MutableTransitionState(false) }
    vis.targetState = show && last[0] != null
    val m = last[0] ?: return
    if (!vis.currentState && !vis.targetState) return
    // (Escape comes here too: from the full spectrum it goes back to the page)
    Dialog(onDismissRequest = { if (PlayerUi.fullGraph.value) PlayerUi.fullGraph.value = false else toMini() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> LaunchedEffect(w) { w.setDimAmount(0f) } }
        AnimatedVisibility(vis, enter = slideInVertically(tween(320)) { it }, exit = slideOutVertically(tween(240)) { it }) {
            val full by PlayerUi.fullScreen.collectAsState()
            val spectrum by PlayerUi.fullGraph.collectAsState()
            when {
                full && m.video && m.item != null -> FullScreenVideo(m)
                spectrum && !m.video -> FullScreenSpectrum(m, context, graph)
                else -> PlayerPage(m, context, graph)
            }
        }
    }
}

/** The page goes small; a sound that already finished goes with it, as it would have in the mini player. */
private fun toMini() {
    PlayerUi.fullScreen.value = false
    PlayerUi.fullGraph.value = false
    PlayerUi.page.value = false
    val p = ClipPlayer.playback.value
    if (p.playing && p.ended && VideoNow.item.value == null) ClipPlayer.stop()
}

@Composable
private fun pageModel(p: ClipPlayer.State, item: VideoNow.Item?, soundOn: Boolean, loading: String?): PageModel? {
    val all by ClipStore.recordings.collectAsState()
    val videos by PhoneVideos.videos.collectAsState()
    val duck = Prefs.settings.collectAsState().value.duckPct
    val vPos by VideoNow.pos.collectAsState()
    val vDur by VideoNow.dur.collectAsState()
    val vPlaying by VideoNow.playing.collectAsState()
    val vEnded by VideoNow.ended.collectAsState()
    val vParts by VideoNow.parts.collectAsState()
    if (item != null) {
        val r = item.r?.let { rec -> all.firstOrNull { it.file == rec.file } } ?: item.r
        val c = r?.clips?.firstOrNull { it.id == item.c?.id } ?: item.c
        val (prev, next) = if (r != null && c != null) PlayerTimes.neighbours(r.clips, c.id) else null to null
        val loud = soundOf(r, c, null, c?.startMs ?: 0, c?.endMs ?: 0)
        val parts = vParts
        return PageModel(clipKey0(r, c, item.v.path), true, r, c, null, item.v, item, r != null && c != null,
            c?.let { it.label.ifBlank { it.shortName() } } ?: item.title,
            listOfNotNull(c?.let(::clipNumber), listOf("Video", item.v.said).filter { it.isNotBlank() }.joinToString(", "), item.top.takeIf { c == null }).joinToString(" · "),
            c?.tags?.firstOrNull()?.let { tagLabel(it) },
            vPos.toLong(), vDur.toLong().coerceAtLeast(1), vPlaying, vEnded, false, prev, next,
            when { vEnded -> "Finished · the end of the video"; vPlaying -> "Playing the video on this phone"; else -> "Paused" },
            loud?.let { f -> { t: Long -> if (r != null && c != null) f(PlayerTimes.soundAt(t, r, c, item.v.obsFile, parts)) else 0f } },
            { t -> if (r != null && c != null) PlayerTimes.soundAt(t, r, c, item.v.obsFile, parts) else t })
    }
    val key = if (soundOn) p.key else loading ?: return null
    val what = playingOf(all, key)
    val r = what.r; val c = what.c
    val isLoading = !soundOn
    val from = if (soundOn) p.fromMs else c?.startMs ?: 0
    val to = if (soundOn) p.toMs else c?.endMs ?: 0
    val skips = if (soundOn) p.skips else c?.cleanSkips()?.map { it.fromMs to it.toMs } ?: emptyList()
    val (prev, next) = if (r != null && c != null) PlayerTimes.neighbours(r.clips, c.id) else null to null
    val loud = soundOf(r, c, what.aac, from, to)
    return PageModel(key, false, r, c, what.aac, null, null, c != null && videos.values.any { it.clipId == c.id },
        c?.let { it.label.ifBlank { it.shortName() } } ?: what.aac?.substringBeforeLast('.') ?: what.title,
        listOfNotNull(c?.let(::clipNumber), when {
            c != null -> soundLabel(r, c)
            r != null -> soundLabel(r, Clip("session", 0, to))
            what.aac == null || Director.aacFile(what.aac).exists() -> "AAC file"
            else -> "Live sound"
        },
            "on this phone".takeIf { c == null }).joinToString(" · "),
        c?.tags?.firstOrNull()?.let { tagLabel(it) },
        PlayerTimes.kept(if (p.key == key) p.posMs else from, from, to, skips), PlayerTimes.length(from, to, skips).coerceAtLeast(1), soundOn && !p.paused, soundOn && p.ended, isLoading,
        prev, next,
        when { isLoading -> "Loading…"; p.ended -> "Finished · the live mix is back at full level"; p.paused -> "Paused · the live mix is back at full level"
            else -> "Live mix lowered $duck% while this plays" },
        loud?.let { f -> { t: Long -> f(PlayerTimes.moment(t, from, to, skips)) } },
        { t -> PlayerTimes.moment(t, from, to, skips) },
        if (r != null && c == null) swappedStretches(r) else emptyList())
}

private fun clipNumber(c: Clip) = if (c.number > 0) "Clip ${c.number}" else null

private fun clipKey0(r: Recording?, c: Clip?, path: String) = if (r != null && c != null) clipKey(r, c) else "video:$path"

/**
 * The sound of clip [c] of [r], or of OBS recording [aac], between [fromMs] and [toMs]: at once from the loudness the phone
 * kept while it recorded, then a clip's peaks every 10 ms, worked out once and kept ([PeaksCache]). A whole recording is
 * only read from its file when there is no loudness for it at all. Null when nothing is known.
 */
@Composable
private fun rememberLoud(r: Recording?, c: Clip?, aac: String?, fromMs: Long, toMs: Long): Loud? {
    val context = LocalContext.current
    val all by ClipStore.recordings.collectAsState()
    // (a length not known yet is taken from the recording)
    val end = if (aac != null && toMs > 86_400_000L) ClipLists.length(all, aac) else toMs
    // the kept outline draws the first frame; what is read later is measured the same way, so nothing jumps
    val kept = rememberOutline(if (r != null && c != null) dev.sharptalons.obsdirector.core.Outlines.clipKey(c.id) else aac?.let(dev.sharptalons.obsdirector.core.Outlines::obsKey))
    fun outline() = kept?.let { soundView(it.peaks, it.fromMs, it.toMs) }
    val rough = remember(r?.file, c?.id, aac, fromMs, end, if (aac != null) all else System.identityHashCode(r?.envelope), kept) {
        when {
            r != null && c == null && aac == null -> roughPeaks(Director.liveEnvelope(r.file) ?: r.envelope, fromMs, end)?.let { Loud(it, fromMs.coerceAtLeast(0) / 100 * 100, 100) }
            r != null && c != null -> PeaksCache.inMemory(r, c, fromMs, end)?.let { soundView(it, fromMs, end) }
                ?: outline()
                ?: clipRough(r, fromMs, end)?.let { Loud(it, fromMs.coerceAtLeast(0) / 100 * 100, 100) }
            aac != null -> fileRough(all, aac, end)?.let { Loud(it, 0, 100) } ?: outline()
            else -> null
        }
    }
    val real by androidx.compose.runtime.produceState<Loud?>(null, r?.file, c?.id, c?.repairedFile, aac, fromMs, end) {
        value = null
        value = try {
                when {
                    // an outline already made from this very sound needs no reading again
                    r != null && c != null && kept?.sound == true && kept.fromMs == fromMs && kept.toMs == end -> null
                    r != null && c != null -> soundView(PeaksCache.readClip(context, r, c, fromMs, end), fromMs, end)
                        ?: roughPeaks(RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope), fromMs, end)
                            ?.let { Loud(it, fromMs.coerceAtLeast(0) / 100 * 100, 100) }
                    aac != null && rough == null -> soundView(PeaksCache.read(context, Director.aacFile(aac), end), 0, end)
                    else -> null
                }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
    }
    return real ?: rough
}

/** The phone's loudness across OBS recording [file] as peaks are (squared); null when none of it is known. */
private fun fileRough(all: List<Recording>, file: String, lengthMs: Long): FloatArray? {
    val sessions = all.mapNotNull { r ->
        val spans = r.obsSpans().filter { it.file == file }.map { Triple(it.fromMs, it.toMs, it.obsStartMs) }
        if (spans.isEmpty()) null else (Director.liveEnvelope(r.file) ?: r.envelope) to spans
    }
    val env = fileEnvelope(lengthMs, sessions) ?: return null
    for (i in env.indices) env[i] = env[i] * env[i]
    return env
}

/** The clip's sound as loudness 0..1 at a moment (the entry's own time), see [rememberLoud]; null when nothing is known. */
@Composable
private fun soundOf(r: Recording?, c: Clip?, aac: String?, fromMs: Long, toMs: Long): ((Long) -> Float)? {
    val loud = rememberLoud(r, c, aac, fromMs, toMs)
    return remember(loud) {
        loud?.let { l -> val scale = PeaksCache.scale(l.values); { ms: Long -> (l.values.getOrElse(((ms - l.fromMs) / l.stepMs).toInt()) { 0f } / scale).coerceIn(0f, 1f) } }
    }
}

/**
 * The player page. Sound and video share it; only the picture changes. From the top: Mini player, the Sound | Video switch and
 * Stop playing; the picture (the sound's live spectrum, or the video), which gives up height first; the name with
 * one line and the first tag; the clip's real sound as the seek bar; previous clip, back 5 s, Play/Pause, forward 5 s, next clip;
 * one status line; then the editors' tool row: Edit note, Edit audio, Clip Studio, Share. Wide: the picture left.
 */
@Composable
internal fun PlayerPage(m: PageModel, context: android.content.Context, graph: GraphMemory = remember { GraphMemory() }) {
    val density = LocalDensity.current
    var drag by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { d -> drag = (drag + d).coerceAtLeast(0f) }
    // swipe down on the picture or the top: the page goes small
    val swipe = Modifier.draggable(dragState, Orientation.Vertical, onDragStopped = { v ->
        if (drag > with(density) { 120.dp.toPx() } || v > 1800f) toMini()
        drag = 0f
    })
    BoxWithConstraints(Modifier.fillMaxSize().testTag("player-page").graphicsLayer { translationY = drag }.background(T.ground)) {
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight
        val compact = maxHeight < 700.dp
        // where a finger holds the play place, on the seek bar or the big waveform
        val scrub = remember(m.key, m.video) { mutableStateOf<Long?>(null) }
        val words = rememberPageWords(m, context, scrub)
        val top = @Composable { PageTop(m, context, swipe) }
        val picture = @Composable { Picture(m, context, swipe, graph, words) }
        val rest = @Composable { PageControls(m, context, compact, scrub, words) }
        if (wide) Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(Modifier.weight(1f).fillMaxHeight()) { picture() }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) { top(); rest() }
        } else FitColumn(maxHeight, Modifier.windowInsetsPadding(WindowInsets.systemBars), top, picture, rest)
    }
}

/** The captions of what plays: [lines] (none: no CC key), whether they show, the moment in them and what a tap on them does. */
private class PageWords(val lines: List<dev.sharptalons.obsdirector.core.CaptionLine>, val on: Boolean, val atMs: Long,
                        val open: (dev.sharptalons.obsdirector.core.CaptionLine) -> Unit) {
    val shown get() = on && lines.isNotEmpty()
}

@Composable
private fun rememberPageWords(m: PageModel, context: android.content.Context, scrub: MutableState<Long?>): PageWords {
    val on = Prefs.settings.collectAsState().value.ccOn
    val c = m.c
    val r = m.r
    val lines = rememberLines(c)
    val at = if (c == null) 0L else c.playingAt(m.momentOf(scrub.value ?: m.posMs))
    return PageWords(lines, on, at) { line -> if (r != null && c != null) openCaptions(m, r, c, line, context) }
}

/**
 * Top, picture and the rest, one under the other in [height]: the picture takes what the others leave, but never less than 176 dp (the switch and a graph under it);
 * when even that doesn't fit (very large text) the whole column scrolls, so every control can still be reached.
 */
@Composable
private fun FitColumn(height: Dp, modifier: Modifier, top: @Composable () -> Unit, picture: @Composable () -> Unit, rest: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val h = constraints.maxHeight.takeIf { it != Constraints.Infinity } ?: with(LocalDensity.current) { height.roundToPx() }
        Layout(contents = listOf(top, picture, rest), modifier = Modifier.fillMaxWidth().verticalScroll(scroll)) { (t, p, r), c ->
            val w = c.maxWidth
            val loose = Constraints(maxWidth = w)
            val tp = t.map { it.measure(loose) }
            val rp = r.map { it.measure(loose) }
            val th = tp.sumOf { it.height }; val rh = rp.sumOf { it.height }
            val ph = maxOf(176.dp.roundToPx(), h - th - rh)
            val pp = p.map { it.measure(Constraints.fixed(w, ph)) }
            layout(w, th + ph + rh) {
                var y = 0
                tp.forEach { it.place(0, y); y += it.height }
                pp.forEach { it.place(0, y) }; y += ph
                rp.forEach { it.place(0, y); y += it.height }
            }
        }
    }
}

/** ⌄ Mini player, the Sound | Video switch (or what plays, when there's nothing to switch to), ✕ Stop playing. 60 dp. */
@Composable
private fun PageTop(m: PageModel, context: android.content.Context, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).then(modifier).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TopKey(Icons.Outlined.KeyboardArrowDown, "Mini player") { toMini() }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            when {
                m.hasVideo -> SoundVideoSwitch(m.video) { video -> scope.launch { switchTo(m, video, context) } }
                m.aac != null -> Text(playingOf(emptyList(), m.key).title, style = Type.body.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                else -> Text("Sound", style = Type.bodyLarge.copy(fontWeight = FontWeight.Medium, color = T.text2), maxLines = 1)
            }
        }
        TopKey(Icons.Outlined.Close, "Stop playing") { if (m.video) VideoNow.close() else ClipPlayer.stop(); PlayerUi.page.value = false }
    }
}

@Composable
private fun TopKey(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).background(T.surface).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = T.text, modifier = Modifier.size(28.dp))
    }
}

/** Sound | Video: which picture the page shows. Switching carries on from the same moment. */
@Composable
private fun SoundVideoSwitch(video: Boolean, onPick: (Boolean) -> Unit) {
    // very large text: the words alone, so both still fit
    val icons = LocalDensity.current.fontScale < 1.5f
    Row(Modifier.clip(RoundedCornerShape(26.dp)).background(T.surfaceHigh).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf(false to "Sound", true to "Video").forEach { (isVideo, label) ->
            val on = video == isVideo
            Row(Modifier.weight(1f, fill = false).heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(if (on) T.secondaryContainer else Color.Transparent)
                .clickable(role = Role.Tab) { if (!on) onPick(isVideo) }.semantics { selected = on }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (icons) Icon(if (isVideo) Icons.Outlined.Videocam else Icons.Outlined.Headphones, null, tint = if (on) T.onSecondaryContainer else T.text2, modifier = Modifier.size(20.dp))
                Text(label, style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = if (on) T.onSecondaryContainer else T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Sound to video or back, from the same moment: through the OBS recording's time, so cut-out parts of the sound and parts taken out
 * of the video don't move it. The new one starts playing if the old one was, else waits paused.
 */
internal suspend fun switchTo(m: PageModel, video: Boolean, context: android.content.Context) {
    val r = m.r ?: return
    val c = m.c ?: return
    if (video == m.video) return
    if (video) {
        val v = PhoneVideos.videos.value.values.firstOrNull { it.clipId == c.id } ?: return
        val parts = PlayerDo.partsOf(v)
        val p = ClipPlayer.playback.value
        val moment = if (p.playing && p.key == clipKey(r, c)) p.posMs else m.momentOf(m.posMs)
        val at = PlayerTimes.videoAt(moment, r, c, v.obsFile, parts, v.lengthMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        val paused = !m.playing
        ClipPlayer.stop()
        PlayerDo.openVideo(videoItem(context, r, c, v), at.toInt(), paused)
    } else {
        val v = m.v ?: return
        val parts = VideoNow.parts.value ?: PlayerDo.partsOf(v)
        val at = PlayerTimes.soundAt(m.posMs, r, c, v.obsFile, parts)
        val paused = !m.playing
        VideoNow.close()
        PlayerDo.startSound(r, c, at, paused)
    }
}

/**
 * The picture's place, the same size for sound and video, so nothing under it moves. The sound's picture is its live spectrum
 * ([SpectrumGraph]) in a 16:9 box on black with a hairline edge, the largest that fits, with the words under it when CC is on;
 * the video has the whole width, whole (a tap plays or pauses), with the words on it. At the end, a card over the picture's
 * foot offers the next clip of the session.
 */
@Composable
private fun Picture(m: PageModel, context: android.content.Context, modifier: Modifier, graph: GraphMemory, words: PageWords) {
    val shape = RoundedCornerShape(16.dp)
    val next = m.next
    val r = m.r
    val offered = m.ended && next != null && r != null
    if (m.video && m.item != null) Box(Modifier.fillMaxSize().padding(vertical = 8.dp).then(modifier)) {
        val ready by VideoNow.ready.collectAsState()
        val size by VideoNow.size.collectAsState()
        Box(Modifier.fillMaxSize().clickable(role = Role.Button, onClickLabel = if (m.playing) "Pause" else "Play") { VideoNow.toggle() }, contentAlignment = Alignment.Center) {
            Box(Modifier.aspectRatio(size.first.toFloat() / size.second.coerceAtLeast(1), matchHeightConstraintsFirst = size.second * 1.2f > size.first).background(Color.Black)) {
                VideoSurface(Modifier.fillMaxSize())
                if (!ready) rememberFrame(m.item.v.path, m.item.v.savedAt)?.let {
                    androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                }
                if (words.shown && !offered) WordsOnPicture(words.lines, words.atMs, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp), words.open)
            }
        }
        if (offered) NextCard(next!!, r!!, Modifier.align(Alignment.BottomCenter).padding(12.dp)) { playOther(m, next, context) }
    }
    // the swipe down works over the whole place, not only the box
    else BoxWithConstraints(Modifier.fillMaxSize().then(modifier).padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        // the words' room under the graph
        val under = if (words.shown) with(LocalDensity.current) { (if (bigText()) 56.sp else 72.sp).toDp() } else 0.dp
        val box = minOf((maxHeight - under).coerceAtLeast(96.dp), maxWidth * 9f / 16f)
        // the card's two lines at this text size
        val card = maxOf(56.dp, with(LocalDensity.current) { 37.sp.toDp() } + 8.dp)
        // a box too low for the card's two lines (or for its words inside the graph)
        val low = box < 140.dp || box < card + 64.dp
        // 16:9, only never too narrow for the next card's words
        val shaped = Modifier.size(maxOf(box * 16f / 9f, minOf(maxWidth, 240.dp)), box).clip(shape).background(SpectrumColours.ground)
        val edge = Modifier.border(1.dp, SpectrumColours.edge, shape)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box {
                SpectrumGraph(shaped.then(edge), graph) { foot, strip, height ->
                    // on the graph, above the frequencies, short of the numbers
                    if (offered && !low) NextCard(next!!, r!!, Modifier.align(Alignment.BottomStart)
                        .padding(start = 8.dp, end = maxOf(strip, 8.dp), bottom = minOf(foot, height - 60.dp - card).coerceAtLeast(4.dp)), slim = true) { playOther(m, next, context) }
                }
                // else one line across, at its foot
                if (offered && low) NextCard(next!!, r!!, Modifier.align(Alignment.BottomCenter).offset(y = 8.dp), slim = true, art = false, oneLine = true) { playOther(m, next, context) }
            }
            if (words.shown) Box(Modifier.height(under), contentAlignment = Alignment.Center) { WordsUnder(words.lines, words.atMs, onLine = words.open) }
        }
    }
}

/** "Next in this session – <name>": a tap plays it. The player never starts it by itself (it would lower the live mix unasked). */
@Composable
internal fun NextCard(next: Clip, r: Recording, modifier: Modifier, slim: Boolean = false, art: Boolean = true, oneLine: Boolean = false, onPlay: () -> Unit) {
    Row(modifier.widthIn(max = 520.dp).fillMaxWidth().heightIn(min = if (slim) 56.dp else 64.dp).clip(RoundedCornerShape(22.dp)).background(T.raised)
        .clickable(role = Role.Button, onClickLabel = "Play it", onClick = onPlay).padding(start = 12.dp, end = 8.dp, top = if (slim) 4.dp else 8.dp, bottom = if (slim) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (art) Box(Modifier.size(44.dp).clip(CookieShape(9, 0.06f)).background(T.primaryContainer), contentAlignment = Alignment.Center) {
            CookieWave(null, next.startMs, next.endMs, next.endMs, Modifier.size(width = 24.dp, height = 14.dp), bars = 6, r = r, c = next, color = Color.White)
        }
        Column(Modifier.weight(1f)) {
            if (!oneLine) Text("Next in this session", style = Type.meta.copy(color = T.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(clipTitle(r, next), style = Type.bodyLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = if (oneLine) Modifier.semantics { contentDescription = "Next in this session, " + clipTitle(r, next) } else Modifier)
        }
        Icon(Icons.Filled.PlayArrow, null, tint = T.text, modifier = Modifier.size(32.dp))
    }
}

/** Plays another clip of the session, staying in sound or video (a clip without video on this phone plays its sound). */
internal fun playOther(m: PageModel, other: Clip, context: android.content.Context) {
    val r = m.r ?: return
    val rr = ClipStore.recordings.value.firstOrNull { it.file == r.file } ?: r
    val v = if (m.video) PhoneVideos.videos.value.values.firstOrNull { it.clipId == other.id } else null
    if (v != null) { ClipPlayer.stop(); PlayerDo.openVideo(videoItem(context, rr, other, v), 0, false) }
    else { VideoNow.close(); PlayerDo.startSound(rr, other, other.startMs, false) }
}

/** Everything under the picture: name, seek bar and times, keys, status line, tool row. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PageControls(m: PageModel, context: android.content.Context, compact: Boolean, scrubbed: MutableState<Long?>, words: PageWords) {
    var scrub by scrubbed
    val at = scrub ?: m.posMs.coerceIn(0, m.lenMs)
    Column(Modifier.fillMaxWidth()) {
        // the name, one line and the first tag under it; CC and Full screen at the right
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(m.title, style = Type.display.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold), maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                // (the tag goes under the line where both don't fit)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    Text(m.line, style = Type.row.copy(color = T.text2), maxLines = if (bigText()) 2 else 1, overflow = TextOverflow.Ellipsis)
                    m.tag?.let { SmallLabel(it, Tint(T.tertiaryContainer, T.onTertiaryContainer)) }
                }
            }
            if (words.lines.isNotEmpty()) CcKey(words.on) { v -> Prefs.update { it.copy(ccOn = v) } }
            Box(Modifier.size(48.dp).clip(CircleShape).background(T.raised)
                .clickable(role = Role.Button) { if (m.video) PlayerUi.fullScreen.value = true else PlayerUi.fullGraph.value = true }
                .semantics { contentDescription = "Full screen" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Fullscreen, null, tint = T.text, modifier = Modifier.size(28.dp))
            }
        }
        // the clip's real sound is the seek bar
        SoundSeekBar(m.lenMs, at, m.loudness, if (compact) 56.dp else 72.dp, m.title,
            onScrub = { scrub = it }, onSeek = { scrub = null; seekTo(m, it) },
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), obs = m.obsParts)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(playTime(at), style = Type.monoSmall.copy(fontWeight = FontWeight.Bold, color = if (scrub != null) T.accent else T.text), modifier = Modifier.weight(1f))
            Text(playTime(m.lenMs), style = Type.monoSmall.copy(color = T.text2))
        }
        Keys(m, context, Modifier.padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 10.dp), big = true)
        // one status line (the same room for sound and video)
        val status = if (m.video && words.shown && !m.ended) "Tap the words on the picture to correct them" else m.status
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (compact) 4.dp else 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            if (status == m.status) Icon(if (m.playing && !m.video) Icons.AutoMirrored.Outlined.VolumeDown else Icons.AutoMirrored.Outlined.VolumeUp, null, tint = T.text2, modifier = Modifier.size(20.dp))
            Text(status, style = Type.body.copy(color = T.text2), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(if (compact) 4.dp else 8.dp))
        PageTools(m, context)
    }
}

/** Moves to time [t] of the seek bar: one seek, when the finger lifts. */
internal fun seekTo(m: PageModel, t: Long) {
    if (m.video) PlayerDo.seekVideo(t.toInt()) else PlayerDo.seekSound(m.momentOf(t))
}

/** Previous clip, back 5 s, Play/Pause (exactly centred), forward 5 s, next clip. Previous/next are dimmed at the ends. */
@Composable
internal fun Keys(m: PageModel, context: android.content.Context, modifier: Modifier, big: Boolean, onDark: Boolean = false, tight: Boolean = false,
                  edged: Boolean = false,
                  /** the low panel over the full-screen spectrum: everything two thirds as tall, each key still 48 to touch */
                  low: Boolean = false) {
    val ink = if (onDark) Color.White else T.text
    val round = if (tight || low) 48.dp else 56.dp
    val icon = if (low) 20.dp else 30.dp
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RoundKey(Icons.Outlined.SkipPrevious, "Previous clip", size = round, icon = icon, edged = edged, enabled = m.prev != null, fill = null, ink = ink) {
                val prev = m.prev
                if (prev == null) return@RoundKey
                if (PlayerTimes.previousRestarts(m.posMs)) seekTo(m, 0) else playOther(m, prev, context)
            }
            RoundKey(Icons.Outlined.Replay5, "Back 5 seconds", size = round, icon = icon, edged = edged, fill = if (onDark) null else T.raised, ink = ink) { seekTo(m, (m.posMs - 5000).coerceAtLeast(0)) }
        }
        val playLabel = when { m.ended -> "Play again"; m.playing -> "Pause"; else -> "Play" }
        val wide = if (low) (if (tight) 56.dp else 64.dp) else if (big) 104.dp else if (tight) 72.dp else 96.dp
        val high = if (low) 48.dp else if (big) 76.dp else if (tight) 60.dp else 68.dp
        Box(Modifier.padding(horizontal = if (low) 4.dp else 6.dp).size(width = wide, height = high).clip(RoundedCornerShape(30.dp))
            .clickable(enabled = !m.loading, role = Role.Button) { if (m.video) VideoNow.toggle() else ClipPlayer.toggle() }
            .semantics { contentDescription = playLabel }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = wide, height = if (low) 45.dp else high).clip(RoundedCornerShape(30.dp)).background(T.primary), contentAlignment = Alignment.Center) {
                Icon(when { m.ended -> Icons.Outlined.Replay; m.playing -> Icons.Outlined.Pause; else -> Icons.Filled.PlayArrow }, null, tint = T.onPrimary, modifier = Modifier.size(if (low) 26.dp else 38.dp))
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            RoundKey(Icons.Outlined.Forward5, "Forward 5 seconds", size = round, icon = icon, edged = edged, fill = if (onDark) null else T.raised, ink = ink) { seekTo(m, (m.posMs + 5000).coerceAtMost(m.lenMs)) }
            RoundKey(Icons.Outlined.SkipNext, "Next clip", size = round, icon = icon, edged = edged, enabled = m.next != null, fill = null, ink = ink) { m.next?.let { playOther(m, it, context) } }
        }
    }
}

@Composable
private fun RoundKey(glyph: ImageVector, label: String, enabled: Boolean = true, fill: Color?, ink: Color, size: Dp = 56.dp, edged: Boolean = false, icon: Dp = 30.dp, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).then(if (fill != null) Modifier.background(fill) else Modifier)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label; if (!enabled) disabled() },
        contentAlignment = Alignment.Center) {
        val tint = if (enabled) ink else ink.copy(alpha = 0.3f)
        if (edged) EdgedIcon(glyph, tint, Modifier.size(icon)) else Icon(glyph, null, tint = tint, modifier = Modifier.size(icon))
    }
}

/**
 * The clip's real sound as the seek bar: bars of its loudness, the part played in the primary colour, a white line with a round top
 * where it is. Tap or drag anywhere to move: the time shows over the line while the finger is down, and it seeks once, on release.
 * No sound known yet: a plain bar of the same height. Its gesture is keyed on nothing and reads the newest values, so a recomposition
 * in the middle of a drag never restarts it.
 */
@Composable
internal fun SoundSeekBar(lenMs: Long, atMs: Long, loudness: ((Long) -> Float)?, height: Dp, title: String, onScrub: (Long?) -> Unit, onSeek: (Long) -> Unit,
                          modifier: Modifier = Modifier, light: Boolean = false, unplayed: Color? = null, edged: Boolean = false,
                          obs: List<Pair<Long, Long>> = emptyList(),
                          /** how much of [height] the bars are drawn in, in its middle; the rest is only touched */
                          drawn: Dp = height) {
    val len by rememberUpdatedState(lenMs.coerceAtLeast(1))
    val scrubber by rememberUpdatedState(onScrub)
    val seeker by rememberUpdatedState(onSeek)
    var dragging by remember { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        val measure = barMeasure(LocalDensity.current.density)
        val n = measure.count(with(LocalDensity.current) { maxWidth.toPx() }).coerceAtLeast(8)
        val bars = remember(loudness, n, lenMs) { loudness?.let { f -> FloatArray(n) { k -> barLoudness(f, lenMs * k / n, lenMs * (k + 1) / n) } } }
        val played = T.primary
        val rest = unplayed ?: if (light) Color.White.copy(alpha = 0.4f) else T.waveform
        Canvas(Modifier.fillMaxSize().obsMarks(shares(obs, lenMs))
            .semantics {
                contentDescription = "Position in $title" + (swappedWords(obs)?.let { ". $it" } ?: "")
                stateDescription = "${playTime(atMs)} of ${playTime(lenMs)}"
                progressBarRangeInfo = ProgressBarRangeInfo(atMs.toFloat(), 0f..lenMs.coerceAtLeast(1).toFloat())
                setProgress { v -> seeker(v.toLong().coerceIn(0, len)); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun msAt(x: Float) = (x.coerceIn(0f, size.width.toFloat()) / size.width * len).toLong()
                    var last = msAt(down.position.x)
                    dragging = true; scrubber(last); down.consume()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        last = msAt(ch.position.x); scrubber(last); ch.consume()
                    }
                    dragging = false
                    seeker(last)
                }
            }) {
            val px = (atMs / len.toFloat() * size.width).coerceIn(0f, size.width)
            val shrink = drawn / height
            inset(0f, (size.height - drawn.toPx()).coerceAtLeast(0f) / 2) {
            val mid = size.height / 2
            val b = bars
            if (b == null) {
                val h = 10.dp.toPx()
                drawRoundRect(rest, Offset(0f, mid - h / 2), Size(size.width, h), CornerRadius(h / 2))
                drawRoundRect(played, Offset(0f, mid - h / 2), Size(px, h), CornerRadius(h / 2))
            } else {
                val left = measure.left(size.width, b.size)
                val top = 10.dp.toPx() * shrink
                for (k in b.indices) {
                    val x = left + k * measure.pitch
                    val high = b[k].coerceIn(0.06f, 1f) * (size.height - top)
                    // over the see-through panel: a thin dark edge round each bar, so it reads with the curve behind it
                    if (edged) soundBar(x - 1f, mid + top / 2, high + 2f, measure.width + 2f, Color.Black.copy(alpha = FullPanel.BAR_EDGE))
                    soundBar(x, mid + top / 2, high, measure.width, if (x + measure.width / 2 <= px) played else rest)
                }
            }
            val lw = 3.dp.toPx()
            if (edged) {
                val dark = Color.Black.copy(alpha = FullPanel.BAR_EDGE)
                drawRect(dark, Offset(px - lw / 2 - 1.dp.toPx(), 6.dp.toPx() * shrink), Size(lw + 2.dp.toPx(), size.height - 6.dp.toPx() * shrink))
                drawCircle(dark, 8.dp.toPx() * shrink, Offset(px, 7.dp.toPx() * shrink))
            }
            drawRect(Color.White, Offset(px - lw / 2, 6.dp.toPx() * shrink), Size(lw, size.height - 6.dp.toPx() * shrink))
            drawCircle(Color.White, 7.dp.toPx() * shrink, Offset(px, 7.dp.toPx() * shrink))
            }
        }
        // the time over the line while the finger is down
        if (dragging) {
            val frac = atMs / len.toFloat()
            Text(playTime(atMs), style = Type.monoSmall.copy(fontWeight = FontWeight.Bold, color = T.onPrimary),
                modifier = Modifier.align(Alignment.TopStart)
                    .offset { IntOffset(((maxWidth.toPx() * frac) - 28.dp.toPx()).toInt().coerceIn(0, (maxWidth.toPx() - 56.dp.toPx()).toInt().coerceAtLeast(0)), -30.dp.roundToPx()) }
                    .width(56.dp).clip(RoundedCornerShape(10.dp)).background(T.primary).padding(vertical = 3.dp), textAlign = TextAlign.Center)
        }
    }
}

/** The loudest of a few moments across [from]..[to] of the seek bar. */
private fun barLoudness(f: (Long) -> Float, from: Long, to: Long): Float {
    var p = 0f
    val steps = 8
    for (i in 0 until steps) p = maxOf(p, runCatching { f(from + (to - from) * i / steps) }.getOrDefault(0f))
    return p
}

/** The foot menu: the clip page's own ([ClipToolBar]); a sound or video with no clip has only what it can do. */
@Composable
private fun PageTools(m: PageModel, context: android.content.Context) {
    val busy by dev.sharptalons.obsdirector.core.Busy.now.collectAsState()
    val r = m.r; val c = m.c
    // the phone's own sound of a recording is no file to share: then there is no key, and no bar
    if (r == null && m.item == null && m.aac != null && !Director.aacFile(m.aac).exists()) { Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars)); return }
    if (r != null && c != null) {
        val unsaved by dev.sharptalons.obsdirector.core.StudioProjects.dirtyKeys.collectAsState()
        Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)) {
            ClipToolBar("share:" + clipKey(r, c) in busy, onNote = { NoteAsk.open(r.file, c.id) }, onAudio = { openEditor(m, r, c, studio = false, context) },
                onStudio = { openEditor(m, r, c, studio = true, context) }, onShare = { ShareAsk.open(r, c, video = m.v?.path) }, modifier = Modifier.testTag("clipToolBar"),
                unfinished = unsaved.any { dev.sharptalons.obsdirector.core.isOfClip(it, r.file, c.id) })
        }
        return
    }
    Box(Modifier.fillMaxWidth().background(T.surface).windowInsetsPadding(WindowInsets.navigationBars).padding(vertical = 4.dp)) {
        ToolRow(fit = true) {
            if (m.item != null) ToolKey("Clip Studio", Icons.Outlined.Movie) { PlayerUi.page.value = false; m.item.onEditVideo() }
            if (m.aac != null && Director.aacFile(m.aac).exists()) ToolKey("Share", Icons.Outlined.Share) { shareAac(context, m.aac) }
            else if (m.item != null) ToolKey("Share", Icons.Outlined.Share) { m.item.onShare() }
        }
    }
}

/** The words were tapped: the captions page at that line, and the player comes back when it closes. */
private fun openCaptions(m: PageModel, r: Recording, c: Clip, line: dev.sharptalons.obsdirector.core.CaptionLine, context: android.content.Context) {
    val moment = m.momentOf(m.posMs)
    PlayerReturn.arm(context, r, c, false, moment, if (m.video) m.v else null, if (m.video) m.posMs.toInt() else 0, CaptionsEditing.open)
    val at = c.playingAt(moment)
    PlayerUi.fullScreen.value = false
    PlayerUi.page.value = false
    if (m.video) VideoNow.close() else ClipPlayer.stop()
    CaptionsEditing.open(r, c, at = at, line = line.id)
}

/** Edit audio or Clip Studio from the player: what plays stops, and the page comes back when the editor closes. */
private fun openEditor(m: PageModel, r: Recording, c: Clip, studio: Boolean, context: android.content.Context) {
    val p = ClipPlayer.playback.value
    val moment = if (!m.video && p.playing && p.key == clipKey(r, c)) p.posMs else if (m.video) c.startMs else m.momentOf(m.posMs)
    PlayerReturn.arm(context, r, c, studio, moment, if (m.video) m.v else null, if (m.video) m.posMs.toInt() else 0)
    // the editor's playhead: read before what plays is stopped
    val at = if (m.video) m.v?.let { videoMoment(r, c, it) } else PlayerTimes.editMoment(c, clipKey(r, c), p)
    PlayerUi.fullScreen.value = false
    PlayerUi.page.value = false
    if (m.video) VideoNow.close() else ClipPlayer.stop()
    if (studio) ClipStudioing.open(r, c) else ClipEditing.open(r, c, at = at)
}

/**
 * The full screen's way of holding the phone: turned to landscape (unless [upright]) with the system bars hidden, and both put
 * back on leaving. [underCutouts]: the window reaches under a camera cut-out too.
 */
@Composable
internal fun Immersive(upright: Boolean, underCutouts: Boolean = false) {
    val activity = androidx.activity.compose.LocalActivity.current
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val view = LocalView.current
    DisposableEffect(upright) {
        val before = activity?.requestedOrientation
        if (!upright) activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val cutout = window?.attributes?.layoutInDisplayCutoutMode
        fun cutouts(mode: Int) { window?.let { w -> w.attributes = w.attributes.also { it.layoutInDisplayCutoutMode = mode } } }
        if (underCutouts) cutouts(if (android.os.Build.VERSION.SDK_INT >= 30) android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES)
        onDispose {
            if (underCutouts && cutout != null) cutouts(cutout)
            bars?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            if (before != null) activity.requestedOrientation = before
        }
    }
}

/**
 * Full screen video: the picture whole on black, turned to landscape (a video taller than wide stays upright), the system bars
 * hidden. The controls lie over it and hide after 3 s of playing; a tap brings them back. ⌄, Back and Exit full screen return to
 * the page, and the screen's turn is put back as it was.
 */
@Composable
private fun FullScreenVideo(m: PageModel) {
    val context = LocalContext.current
    val size by VideoNow.size.collectAsState()
    Immersive(upright = size.second > size.first)
    androidx.activity.compose.BackHandler { PlayerUi.fullScreen.value = false }
    var controls by remember { mutableStateOf(true) }
    var touched by remember { mutableIntStateOf(0) }
    LaunchedEffect(controls, m.playing, touched) { if (controls && m.playing) { delay(3000); controls = false } }
    val scrubbed = remember { mutableStateOf<Long?>(null) }
    var scrub by scrubbed
    val at = scrub ?: m.posMs.coerceIn(0, m.lenMs)
    val words = rememberPageWords(m, context, scrubbed)
    Box(Modifier.fillMaxSize().testTag("player-page").background(Color.Black)
        .clickable(role = Role.Button, onClickLabel = if (controls) "Hide the controls" else "Show the controls") { controls = !controls; touched++ },
        contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(size.first.toFloat() / size.second.coerceAtLeast(1), matchHeightConstraintsFirst = true)) { VideoSurface(Modifier.fillMaxSize()) }
        AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(T.videoVeil).windowInsetsPadding(WindowInsets.safeDrawing)) {
                Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(T.overPicture).clickable(role = Role.Button) { PlayerUi.fullScreen.value = false }
                        .semantics { contentDescription = "Exit full screen" }, contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.FullscreenExit, null, tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(m.title, style = Type.lead.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(m.c?.let(::clipNumber), playTime(m.lenMs)).joinToString(" · "), style = Type.meta.copy(color = Color.White), maxLines = 1)
                    }
                    if (words.lines.isNotEmpty()) CcKey(words.on, overPicture = true) { v -> touched++; Prefs.update { it.copy(ccOn = v) } }
                }
                Box(Modifier.align(Alignment.Center).widthIn(max = 520.dp).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); touched++ } }) {
                    Keys(m, context, Modifier, big = true, onDark = true)
                }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(playTime(at), style = Type.monoSmall.copy(color = Color.White, fontWeight = FontWeight.Bold))
                    SoundSeekBar(m.lenMs, at, m.loudness, 48.dp, m.title, onScrub = { scrub = it; touched++ }, onSeek = { scrub = null; seekTo(m, it) },
                        modifier = Modifier.weight(1f), light = true)
                    Text(playTime(m.lenMs), style = Type.monoSmall.copy(color = Color.White))
                }
            }
        }
        if (words.shown) WordsOnPicture(words.lines, words.atMs, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 72.dp), words.open)
    }
}

/** For old callers: the page for a video, as it shows over everything. */
@Composable
internal fun FullVideoSheet(i: VideoNow.Item) { LaunchedEffect(i) { PlayerUi.page.value = true } }

/**
 * The sound drawn inside the player's artwork: bars, the part already played solid, the rest faint.
 * With [r] and [c] (a clip) or [aac] (an OBS recording's sound), the bars are the real sound
 * ([rememberLoud]), else the loudness in [envelope]. A flat line when nothing is known.
 */
@Composable
internal fun CookieWave(envelope: List<Float>?, fromMs: Long, toMs: Long, atMs: Long, modifier: Modifier, bars: Int = 30,
                        r: Recording? = null, c: Clip? = null, aac: String? = null, color: Color = T.onPrimaryContainer) {
    val span = (toMs - fromMs).coerceAtLeast(1)
    val loud = rememberLoud(r, c, aac, fromMs, toMs) ?: remember(envelope) { envelope?.let { roughPeaks(it, 0, it.size * 100L) }?.let { Loud(it, 0, 100) } }
    val scale = remember(loud) { loud?.let { PeaksCache.scale(it.values) } ?: 1f }
    Canvas(modifier.clearAndSetSemantics { }) {
        if (loud == null) {
            drawLine(color.copy(alpha = 0.45f), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), strokeWidth = 2.dp.toPx())
            return@Canvas
        }
        val bw = size.width / bars
        for (k in 0 until bars) {
            val t = fromMs + span * k / bars
            val i0 = ((t - loud.fromMs) / loud.stepMs).toInt(); val i1 = ((fromMs + span * (k + 1) / bars - loud.fromMs) / loud.stepMs).toInt()
            var p = 0f; for (i in i0..maxOf(i0, i1 - 1)) p = maxOf(p, loud.values.getOrElse(i) { 0f })
            val h = (p / scale).coerceIn(0.08f, 1f) * size.height
            val played = t <= atMs
            drawRoundRect(if (played) color else color.copy(alpha = 0.45f), Offset(k * bw + bw * 0.2f, (size.height - h) / 2),
                Size(bw * 0.6f, h), CornerRadius(bw * 0.3f))
        }
    }
}
