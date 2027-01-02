package dev.sharptalons.obsdirector.ui

import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.PlayFocus
import dev.sharptalons.obsdirector.core.AppLog
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.PhoneVideo
import dev.sharptalons.obsdirector.core.Recording
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The one video that plays in the app, wherever it shows: the full player, the mini video player
 * above the tabs (the same height as the sound's, on every tab), or Android's small window when you
 * leave the app while it plays. The picture moves between them; the sound carries on.
 */
object VideoNow {
    class Item(val v: PhoneVideo, val top: String, val title: String, val r: Recording?, val c: Clip?,
               val onEditVideo: () -> Unit, val onEditAudio: () -> Unit, val onShare: () -> Unit)

    private val itemState = MutableStateFlow<Item?>(null)
    val item: StateFlow<Item?> get() = itemState
    /** true: the player page; false: the mini player above the tabs (the same flag as the sound's page) */
    val full: MutableStateFlow<Boolean> get() = PlayerUi.page
    /** Android's small window (picture in picture) is showing it */
    val pip = MutableStateFlow(false)
    /** Where the picture is on the screen, so Android's small window grows out of it */
    val rect = MutableStateFlow<android.graphics.Rect?>(null)
    val ready = MutableStateFlow(false)
    val playing = MutableStateFlow(false)
    /** it played to its end and waits there; Play starts it again */
    val ended = MutableStateFlow(false)
    val pos = MutableStateFlow(0)
    val dur = MutableStateFlow(1)
    /** the picture's width and height, to show it whole */
    val size = MutableStateFlow(16 to 9)
    /** how the video is put together ([VideoEdit.partsOf]), to find the same moment in the clip's sound; null until known */
    val parts = MutableStateFlow<List<dev.sharptalons.obsdirector.core.VideoPart>?>(null)

    private var mp: MediaPlayer? = null
    private var focus: PlayFocus? = null
    private fun focus() = focus ?: PlayFocus(playing = { playing.value }, pause = { mp?.pause(); playing.value = false },
        play = { mp?.start(); playing.value = true }).also { focus = it }
    private var ticker: Job? = null
    private val scope = MainScope()

    /** [startMs]: start part way in (switched to from the sound at that moment); [paused]: wait there. */
    fun open(i: Item, startMs: Int = 0, paused: Boolean = false) {
        close()
        if (ClipPlayer.playback.value.playing) ClipPlayer.stop()
        itemState.value = i; PlayerUi.page.value = true
        ready.value = false; playing.value = false; ended.value = false; pos.value = startMs.coerceAtLeast(0); dur.value = maxOf(1, i.v.lengthMs.toInt())
        scope.launch { val ps = PlayerDo.partsOf(i.v); if (itemState.value === i) parts.value = ps }
        load(i, paused)
    }

    /** A MediaPlayer on [i] from [pos]; its callbacks do nothing once another has taken its place. */
    private fun load(i: Item, paused: Boolean) {
        val m = MediaPlayer(); mp = m
        dev.sharptalons.obsdirector.audio.Reader.waves.hold()
        runCatching {
            holder?.takeIf { it.surface?.isValid == true }?.let { m.setDisplay(it) }
            m.setDataSource(i.v.path)
            m.setOnVideoSizeChangedListener { _, w, h -> if (mp === m && w > 0 && h > 0) size.value = w to h }
            m.setOnPreparedListener {
                if (mp !== m) return@setOnPreparedListener
                dur.value = maxOf(1, it.duration); ready.value = true
                // a seek asked for while it was loading (or where it was switched to) is kept
                val t = pos.value.coerceIn(0, it.duration)
                if (t > 0) runCatching { it.seekTo(t) }
                pos.value = t
                if (!paused && focus().ask()) { it.start(); playing.value = true }
                dev.sharptalons.obsdirector.audio.Reader.waves.release()
                tick()
            }
            // handled here, so MediaPlayer doesn't go on to call it finished
            m.setOnErrorListener { _, what, extra -> failed(m, "error $what/$extra"); true }
            m.setOnCompletionListener { if (mp === m) { playing.value = false; pos.value = dur.value; ended.value = true; focus?.release() } }
            m.prepareAsync()
        }.onFailure { failed(m, it.message ?: "can't open") }
    }

    /**
     * [m] couldn't play (a damaged or missing file): it says so and lets go of the player, but the video stays open where it was,
     * so Play tries again and Sound carries on from the same moment.
     */
    private fun failed(m: MediaPlayer, why: String) {
        if (mp !== m) return
        dev.sharptalons.obsdirector.audio.Reader.waves.release()
        AppLog.w("video", "Couldn't play ${itemState.value?.v?.path}: $why")
        Director.toast("Couldn't play the video.")
        ticker?.cancel(); ticker = null
        runCatching { m.release() }; mp = null
        ready.value = false; playing.value = false; ended.value = false
        focus?.release()
    }

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch { while (true) { if (playing.value) mp?.let { m -> runCatching { pos.value = m.currentPosition } }; delay(200) } }
    }

    fun toggle() {
        val m = mp ?: run {
            // it failed before: try again from where it was
            val i = itemState.value ?: return
            if (ClipPlayer.playback.value.playing) ClipPlayer.stop()
            if (pos.value >= dur.value - 50) pos.value = 0
            load(i, paused = false)
            return
        }
        if (!ready.value) return
        if (playing.value) { focus?.paused(); m.pause(); playing.value = false }
        else {
            if (ClipPlayer.playback.value.playing) ClipPlayer.stop()
            if (!focus().ask()) return
            if (ended.value || pos.value >= dur.value - 50) seek(0)
            m.start(); playing.value = true; ended.value = false
        }
    }

    /** Moves to [to]; before it has loaded, it starts there once it has. */
    fun seek(to: Int) {
        if (itemState.value == null) return
        val t = to.coerceIn(0, dur.value)
        val m = mp
        if (m != null && ready.value) runCatching { m.seekTo(t) }
        pos.value = t
        if (t < dur.value) ended.value = false
    }

    fun close() {
        dev.sharptalons.obsdirector.audio.Reader.waves.release()
        ticker?.cancel(); ticker = null
        mp?.let { runCatching { it.release() } }; mp = null
        focus?.release(); focus = null
        itemState.value = null; ready.value = false; playing.value = false; ended.value = false; pip.value = false; parts.value = null
    }

    /** Pauses, for when something else starts to play. */
    fun pause() { focus?.paused(); if (playing.value) toggle() }

    /**
     * Audio only: the picture stops and the clip's sound carries on from the same moment (cut-out parts of the sound and parts taken
     * out of the video included) in the app's own sound player, on the same page.
     */
    fun audioOnly() {
        val i = item.value ?: return
        val r = i.r; val c = i.c
        if (r == null || c == null) { close(); return }
        val at = PlayerTimes.soundAt(pos.value.toLong(), r, c, i.v.obsFile, parts.value)
        val paused = !playing.value
        close()
        PlayerDo.startSound(r, c, at, paused)
    }

    /** the picture's surface now: a player made later (trying again) draws there too */
    private var holder: SurfaceHolder? = null
    internal fun attach(h: SurfaceHolder?) { holder = h; runCatching { mp?.setDisplay(h) } }
    /** [h] is going: let go of it unless a newer one already took its place */
    internal fun detach(h: SurfaceHolder) { if (holder === h) { holder = null; runCatching { mp?.setDisplay(null) } } }
}

/** The picture of [VideoNow], drawn wherever this is placed; the last one placed gets it. */
@Composable
internal fun VideoSurface(modifier: Modifier) {
    val playing by VideoNow.playing.collectAsState()
    AndroidView(factory = { ctx ->
        SurfaceView(ctx).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) { VideoNow.attach(h) }
                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                override fun surfaceDestroyed(h: SurfaceHolder) { VideoNow.detach(h) }
            })
        }
    // the screen stays on while it plays, not while it waits paused
    }, update = { it.keepScreenOn = playing }, modifier = modifier.onGloballyPositioned { lc ->
        val b = lc.boundsInWindow()
        VideoNow.rect.value = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
    })
}

/**
 * The app's video, as the full player or the mini video player; placed in the app's frame next to
 * the sound's mini player, so it stays on every tab. Anything else starting to play pauses it.
 */
@Composable
fun VideoHost() {
    val i by VideoNow.item.collectAsState()
    val full by VideoNow.full.collectAsState()
    val pip by VideoNow.pip.collectAsState()
    val sound by ClipPlayer.playback.collectAsState()
    LaunchedEffect(sound.playing) { if (sound.playing) VideoNow.pause() }
    // the page itself is the sound's and the video's alike: MiniPlayer draws it
    MiniVideo(i.takeIf { it != null && !full && !pip })
}

/** Android's small window while you're in another app: only the picture. */
@Composable
fun PipVideo() {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { VideoSurface(Modifier.fillMaxSize()) }
}

/** The mini player for the video: the same pill as the sound's, with the moving picture where the sound has its artwork. */
@Composable
private fun MiniVideo(item: VideoNow.Item?) {
    var last by remember { androidx.compose.runtime.mutableStateOf(item) }
    if (item != null) last = item
    val playing by VideoNow.playing.collectAsState()
    val pos by VideoNow.pos.collectAsState()
    val dur by VideoNow.dur.collectAsState()
    AnimatedVisibility(item != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val i = last ?: return@AnimatedVisibility
        val all by dev.sharptalons.obsdirector.core.ClipStore.recordings.collectAsState()
        val c = i.r?.let { r -> all.firstOrNull { it.file == r.file }?.clips?.firstOrNull { it.id == i.c?.id } } ?: i.c
        MiniBar(c?.shortName() ?: i.title, "${playTime(pos.toLong())} / ${playTime(dur.toLong())} · Video", playing, pos / dur.coerceAtLeast(1).toFloat(),
            onOpen = { VideoNow.full.value = true }, onToggle = { VideoNow.toggle() }, onStop = { VideoNow.close() }) {
            Box(Modifier.width(92.dp).height(52.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black)) {
                if (item != null) VideoSurface(Modifier.fillMaxSize())
                if (!VideoNow.ready.collectAsState().value) rememberFrame(i.v.path, i.v.savedAt)?.let {
                    androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                }
            }
        }
    }
}
