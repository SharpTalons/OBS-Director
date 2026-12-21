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
    /** true: the full player; false: the mini video player above the tabs */
    val full = MutableStateFlow(true)
    /** Android's small window (picture in picture) is showing it */
    val pip = MutableStateFlow(false)
    /** Where the picture is on the screen, so Android's small window grows out of it */
    val rect = MutableStateFlow<android.graphics.Rect?>(null)
    val ready = MutableStateFlow(false)
    val playing = MutableStateFlow(false)
    val pos = MutableStateFlow(0)
    val dur = MutableStateFlow(1)

    private var mp: MediaPlayer? = null
    private var ticker: Job? = null
    private val scope = MainScope()

    /** [startMs]: start part way in, when it's switched to from the sound player at that moment. */
    fun open(i: Item, startMs: Int = 0) {
        close()
        if (ClipPlayer.playback.value.playing) ClipPlayer.stop()
        itemState.value = i; full.value = true
        ready.value = false; playing.value = false; pos.value = 0; dur.value = maxOf(1, i.v.lengthMs.toInt())
        val m = MediaPlayer(); mp = m
        runCatching {
            m.setDataSource(i.v.path)
            m.setOnPreparedListener {
                dur.value = maxOf(1, it.duration); ready.value = true
                if (startMs > 0) { val t = startMs.coerceIn(0, it.duration); runCatching { it.seekTo(t) }; pos.value = t }
                it.start(); playing.value = true; tick()
            }
            m.setOnCompletionListener { playing.value = false; pos.value = dur.value }
            m.prepareAsync()
        }.onFailure { AppLog.w("video", "Couldn't play ${i.v.path}: ${it.message}"); Director.toast("Couldn't play the video."); close() }
    }

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch { while (true) { if (playing.value) mp?.let { m -> runCatching { pos.value = m.currentPosition } }; delay(200) } }
    }

    fun toggle() {
        val m = mp ?: return
        if (!ready.value) return
        if (playing.value) { m.pause(); playing.value = false }
        else { if (pos.value >= dur.value - 50) seek(0); if (ClipPlayer.playback.value.playing) ClipPlayer.stop(); m.start(); playing.value = true }
    }

    fun seek(to: Int) { val m = mp ?: return; if (!ready.value) return; val t = to.coerceIn(0, dur.value); runCatching { m.seekTo(t) }; pos.value = t }

    fun close() {
        ticker?.cancel(); ticker = null
        mp?.let { runCatching { it.release() } }; mp = null
        itemState.value = null; ready.value = false; playing.value = false; pip.value = false
    }

    /** Pauses, for when something else starts to play. */
    fun pause() { if (playing.value) toggle() }

    /**
     * Audio only: the picture stops and the clip's sound carries on from the same moment in the
     * app's own sound player (which can go small above the tabs like any clip).
     */
    fun audioOnly() {
        val i = item.value ?: return
        val r = i.r; val c = i.c
        val at = pos.value.toLong()
        close()
        if (r == null || c == null) return
        val key = clipKey(r, c)
        PlayerUi.openWhenPlaying(key)
        playClip(r, c, key, at = (c.startMs + at).coerceIn(c.startMs, c.endMs - 100))
    }

    internal fun attach(h: SurfaceHolder?) { runCatching { mp?.setDisplay(h) } }
}

/** The picture of [VideoNow], drawn wherever this is placed; the last one placed gets it. */
@Composable
internal fun VideoSurface(modifier: Modifier) {
    AndroidView(factory = { ctx ->
        SurfaceView(ctx).apply {
            keepScreenOn = true
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) { VideoNow.attach(h) }
                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                override fun surfaceDestroyed(h: SurfaceHolder) {}
            })
        }
    }, modifier = modifier.onGloballyPositioned { lc ->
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
    val it = i
    if (it != null && full && !pip) FullVideo(it)
    MiniVideo(if (it != null && !full && !pip) it else null)
}

/** Android's small window while you're in another app: only the picture. */
@Composable
fun PipVideo() {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { VideoSurface(Modifier.fillMaxSize()) }
}

/**
 * The mini video player (D): the same 72 dp pill as the sound's, with the moving picture where the
 * sound has its artwork, the title and the time, Play/Pause and Close. A tap opens the full player.
 */
@Composable
private fun MiniVideo(item: VideoNow.Item?) {
    var last by remember { androidx.compose.runtime.mutableStateOf(item) }
    if (item != null) last = item
    val playing by VideoNow.playing.collectAsState()
    val pos by VideoNow.pos.collectAsState()
    val dur by VideoNow.dur.collectAsState()
    AnimatedVisibility(item != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val i = last ?: return@AnimatedVisibility
        val pill = RoundedCornerShape(36.dp)
        Row(Modifier.padding(bottom = 8.dp).fillMaxWidth().heightIn(min = 72.dp).shadow(10.dp, pill, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(pill).background(T.surfaceHigh)
            .clickable(role = Role.Button, onClickLabel = "Open the video player") { VideoNow.full.value = true }
            .padding(start = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.width(92.dp).height(52.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black)) {
                if (item != null) VideoSurface(Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(i.title, style = Type.row.copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (playing) "${playTime(pos.toLong())} / ${playTime(dur.toLong())}" else "Paused · " + playTime(pos.toLong()),
                    style = Type.mono.copy(fontSize = 12.sp, color = T.text2), maxLines = 1)
            }
            Box(Modifier.size(52.dp).clip(CookieShape(8, 0.06f)).background(T.primary).clickable(role = Role.Button) { VideoNow.toggle() }
                .semantics { contentDescription = if (playing) "Pause" else "Play" }, contentAlignment = Alignment.Center) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, tint = T.onPrimary, modifier = Modifier.size(26.dp))
            }
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { VideoNow.close() }
                .semantics { contentDescription = "Close the video" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Close, null, tint = T.text2)
            }
        }
    }
}

/** For screenshots: the mini video pill as it shows above the tabs. */
@Composable
internal fun MiniVideoPreview(item: VideoNow.Item) = MiniVideo(item)
