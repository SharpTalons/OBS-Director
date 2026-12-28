package dev.sharptalons.obsdirector.audio

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import dev.sharptalons.obsdirector.core.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Plays a stretch of saved session audio: a clip, a stretch of the trimmer, or an AAC file. The
 * session audio is in pieces (saved a minute at a time); they play as one ExoPlayer playlist of
 * clipped items with the cut-outs left out, so a 37 minute sermon is one player, made once, and a
 * seek only moves it. It can be paused and moved to any point of the stretch ([seek]).
 * ExoPlayer sees to who may sound: another app, a call or headphones pulled out pause it, and [State.paused] follows.
 * Main thread only, as ExoPlayer is.
 */
object ClipPlayer {
    /** [playing] stays true while [paused]: something is loaded and the mix stays lowered only while it sounds. */
    data class State(
        val key: String = "",
        val fromMs: Long = 0,
        val toMs: Long = 0,
        val posMs: Long = 0,
        val playing: Boolean = false,
        val paused: Boolean = false,
        /** parts cut out of the clip ([from, to) in the same times): playback jumps over them */
        val skips: List<Pair<Long, Long>> = emptyList(),
        /** it played to [toMs] and waits there (only while [holdAtEnd] is its key); Play starts it again */
        val ended: Boolean = false,
    ) {
        /** Sound is coming out now. */
        val sounding: Boolean get() = playing && !paused
    }

    private val handler = Handler(Looper.getMainLooper())
    /** makes the one ExoPlayer, once [init] has been called (holds the app's context, not an activity's) */
    private var make: (() -> ExoPlayer)? = null
    private var exo: ExoPlayer? = null
    /** the sound on its way to the speaker and which moment of it is heard, for the full player's spectrum */
    internal val heard = SoundTap()
    private var items: List<ClipPlaylist.Item> = emptyList()
    private val state = MutableStateFlow(State())
    val playback: StateFlow<State> get() = state

    /**
     * The key whose sound stays at its end instead of stopping (the full player is showing it): it
     * pauses there (the live mix comes back) and [State.ended] is set. Anything else stops at its end.
     */
    @Volatile var holdAtEnd: String? = null

    // Only one thing plays at a time. Every start, stop and seek happens on the main thread, and
    // each start or stop takes the next ticket: a start whose sound finished loading after a newer
    // start (or a stop) was asked for is dropped, so two sounds can never play over each other.
    private var latest = 0L
    private val asked = JustAsked()
    private val loadingState = MutableStateFlow<String?>(null)

    /** The key of a start whose sound is still loading, for a "Loading…" on its button. */
    val loading: StateFlow<String?> get() = loadingState

    /** where the time of a slow play went, for the log */
    internal val timing = PlayTiming()
    internal fun now() = android.os.SystemClock.elapsedRealtime()

    fun init(context: Context) {
        Reader.waves.sounding = { state.value.sounding }
        val app = context.applicationContext
        make = { build(app) }
        // the player is made ahead of the first Play, when the app has nothing to do: a moment after it opened, not while it does
        handler.postDelayed({ Looper.myQueue().addIdleHandler { player(); false } }, 1500)
    }

    /** A start is on its way for [key]: anything asked before it is dropped. Call on the main thread. */
    fun reserve(key: String): Long {
        latest++; loadingState.value = key
        // waveform reads wait until the sound is coming out
        timing.tap(now()); Reader.waves.hold()
        return latest
    }

    /** The start holding [ticket] is still the latest one asked for. */
    fun isCurrent(ticket: Long) = ticket == latest

    /** The start holding [ticket] came to nothing (no sound): it stops showing as loading. */
    fun cancel(ticket: Long) { if (ticket == latest) { loadingState.value = null; Reader.waves.release() } }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) return
            Reader.waves.release()
            timing.sound(now())?.let { AppLog.i("play", it) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && state.value.playing) reachedEnd()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS && !playWhenReady && state.value.playing) asked.refused()
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) follow()
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) = follow()

        override fun onPlayerError(error: PlaybackException) {
            AppLog.w("play", "Couldn't play ${state.value.key}: ${error.errorCodeName}")
            dev.sharptalons.obsdirector.core.Director.toast("Couldn't play this audio.")
            stop()
        }
    }

    private fun player(): ExoPlayer? = exo ?: make?.invoke()?.also { it.addListener(listener); exo = it }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun build(c: Context): ExoPlayer {
        // the session audio is ADTS (no index of its frames): seek it by its steady bit rate, or a clip can't start part way into a piece
        val extractors = androidx.media3.extractor.DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true).setConstantBitrateSeekingAlwaysEnabled(true)
        // the usual sink, with its sound and position copied out on the way ([TappedSink]); the sound itself isn't touched
        val renderers = object : DefaultRenderersFactory(c) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
                super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)?.let { TappedSink(it, heard) }
        }
        return ExoPlayer.Builder(c, renderers)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(c, extractors))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true)
            // the files are on the phone: sound can start as soon as a little of it is read
            .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(
                androidx.media3.exoplayer.DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, androidx.media3.exoplayer.DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
                150, 500).build())
            .build()
    }

    /**
     * Plays [fromMs]..[toMs] (in the entry's own time) from [pieces]: each file with the time it
     * starts at, in order. Starts at [atMs] if given ([paused]: waits there). Returns false if nothing could be played.
     */
    fun play(key: String, pieces: List<Pair<File, Long>>, fromMs: Long, toMs: Long, atMs: Long = fromMs, ticket: Long = reserve(key),
             skips: List<Pair<Long, Long>> = emptyList(), paused: Boolean = false): Boolean {
        if (ticket != latest) return false
        return playItems(key, ClipPlaylist.playlist(pieces, fromMs, toMs, skips), fromMs, toMs, atMs, ticket, skips, paused)
    }

    /** As [play], from a ready list of items in the stretch's times; a time no item holds goes to the next one. */
    internal fun playItems(key: String, list: List<ClipPlaylist.Item>, fromMs: Long, toMs: Long, atMs: Long = fromMs, ticket: Long = reserve(key),
                           skips: List<Pair<Long, Long>> = emptyList(), paused: Boolean = false): Boolean {
        if (ticket != latest) return false
        loadingState.value = null
        release()
        val p = player()
        if (list.isEmpty() || p == null || list.any { !it.file.exists() }) { state.value = State(); return false }
        items = list
        val at = ClipPlaylist.pastSkips(atMs.coerceAtMost(toMs).coerceAtLeast(fromMs), skips)
        val (i, off) = ClipPlaylist.place(list, at)
        // (it asks for the sound when it is to play, not while it only loads)
        p.playWhenReady = false
        p.setMediaItems(list.map { x ->
            MediaItem.Builder().setUri(Uri.fromFile(x.file)).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(x.fileFromMs).setEndPositionMs(x.fileToMs).build()).build()
        }, i, off)
        p.prepare()
        state.value = State(key, fromMs, toMs, list[i].atMs + off, true, true, skips)
        if (!paused) resume() else { timing.tap(0); Reader.waves.release() }
        return true
    }

    /** The length of what plays under [key] was read and differs from what it was taken to be. */
    fun lengthen(key: String, toMs: Long) {
        val s = state.value
        if (s.playing && s.key == key) state.value = s.copy(toMs = toMs, posMs = minOf(s.posMs, toMs))
    }

    /** Moves to [ms] of what is playing, playing on (or staying paused) from there. Never rebuilds the playlist. */
    fun seek(ms: Long) {
        val s = state.value
        if (!s.playing) return
        // held within the stretch, even one turned round (it then stays at its start)
        val to = ClipPlaylist.pastSkips(ms.coerceAtMost(s.toMs).coerceAtLeast(s.fromMs), s.skips)
        if (to >= s.toMs && s.toMs > s.fromMs) { state.value = s.copy(posMs = s.toMs); reachedEnd(); return }
        var at = to
        val p = exo
        if (p != null && items.isNotEmpty()) { val (i, off) = ClipPlaylist.place(items, to); p.seekTo(i, off); at = maxOf(to, items[i].atMs + off) }
        state.value = s.copy(posMs = minOf(at, s.toMs), ended = false)
    }

    fun pause() {
        val s = state.value
        // also while something else holds the sound for a moment: it then doesn't carry on by itself
        if (!s.playing || s.paused && exo?.playWhenReady != true) return
        exo?.pause()
        if (!s.paused) stopped(s)
    }

    private fun stopped(s: State) {
        handler.removeCallbacksAndMessages(null)
        state.value = s.copy(paused = true, posMs = position() ?: s.posMs)
    }

    /** Takes over what ExoPlayer did by itself about who may sound. */
    private fun follow() {
        val s = state.value
        val p = exo ?: return
        if (!s.playing) return
        val paused = !p.playWhenReady || p.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE
        if (paused == s.paused) return
        if (paused) stopped(s) else { state.value = s.copy(paused = false); tick() }
    }

    /** Plays on; from the start again when it [State.ended]. */
    fun resume() {
        val s = state.value
        if (!s.playing || !s.paused) return
        if (s.ended) { state.value = s.copy(ended = false); seek(s.fromMs) }
        exo?.let { p ->
            if (p.playWhenReady) p.pause() // cut short by something else: ask for the sound again
            asked.now()
            p.play()
        }
        state.value = state.value.copy(paused = false)
        tick()
    }

    fun toggle() { if (state.value.paused) resume() else pause() }

    /** The end of the stretch: it waits there while its full player shows ([holdAtEnd]), else it stops. The mix comes back either way. */
    internal fun reachedEnd() {
        val s = state.value
        if (!s.playing) return
        if (holdAtEnd == s.key) {
            handler.removeCallbacksAndMessages(null)
            exo?.pause()
            state.value = s.copy(posMs = s.toMs, paused = true, ended = true)
        } else stop()
    }

    /** Where it is, in the stretch's times; null when nothing is loaded. */
    private fun position(): Long? {
        val p = exo ?: return null
        val it = items.getOrNull(p.currentMediaItemIndex) ?: return null
        return it.atMs + p.currentPosition.coerceAtLeast(0)
    }

    private fun tick() {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(object : Runnable {
            override fun run() {
                val s = state.value
                if (!s.sounding) return
                val pos = position() ?: return
                // it stops at the end of the stretch, and the playhead stays exactly there
                state.value = s.copy(posMs = minOf(pos, s.toMs))
                if (pos >= s.toMs) reachedEnd() else handler.postDelayed(this, 80)
            }
        }, 80)
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        exo?.let { runCatching { it.stop(); it.clearMediaItems() } }
        items = emptyList()
    }

    fun stop() {
        Reader.waves.release()
        latest++
        loadingState.value = null
        release()
        if (state.value.playing) state.value = state.value.copy(playing = false, paused = false, ended = false)
    }

}

/** The sums of [ClipPlayer]'s playlist, without Android. */
internal object ClipPlaylist {
    /** One item of the playlist: [fileFromMs]..[fileToMs] of [file] ([C.TIME_END_OF_SOURCE]: to its end), heard at [atMs] of the stretch. */
    data class Item(val file: File, val fileFromMs: Long, val fileToMs: Long, val atMs: Long)

    /** [ms], or the end of the cut-out it falls in. */
    internal fun pastSkips(ms: Long, skips: List<Pair<Long, Long>>): Long {
        var at = ms
        for ((a, b) in skips.sortedBy { it.first }) if (at >= a && at < b) at = b
        return at
    }

    /**
     * The playlist for [fromMs]..[toMs] of [pieces] (each file and the time it starts at, in order) with [skips] left out: one item per
     * piece and kept stretch. The last piece runs to its file's end when the stretch does (an AAC file of unknown length).
     */
    internal fun playlist(pieces: List<Pair<File, Long>>, fromMs: Long, toMs: Long, skips: List<Pair<Long, Long>>): List<Item> {
        val kept = ArrayList<Pair<Long, Long>>()
        var at = fromMs
        for ((a, b) in skips.sortedBy { it.first }) { if (a > at) kept += at to minOf(a, toMs); at = maxOf(at, b) }
        if (at < toMs) kept += at to toMs
        val out = ArrayList<Item>()
        for ((a, b) in kept.filter { it.second > it.first }) for ((k, piece) in pieces.withIndex()) {
            val (file, start) = piece
            val end = pieces.getOrNull(k + 1)?.second ?: Long.MAX_VALUE
            val x = maxOf(a, start); val y = minOf(b, end)
            if (y <= x) continue
            val open = k == pieces.lastIndex && b >= Long.MAX_VALUE / 8
            out += Item(file, x - start, if (open) C.TIME_END_OF_SOURCE else y - start, x)
        }
        return out
    }

    /** The item holding stretch time [ms] and the time into it; in a hole between two, the start of the next. */
    internal fun place(list: List<Item>, ms: Long): Pair<Int, Long> {
        val i = list.indexOfLast { it.atMs <= ms }.coerceAtLeast(0)
        val x = list[i]
        val len = if (x.fileToMs == C.TIME_END_OF_SOURCE) Long.MAX_VALUE else x.fileToMs - x.fileFromMs
        if (ms - x.atMs >= len && i < list.lastIndex) return i + 1 to 0L
        return i to (ms - x.atMs).coerceIn(0, len)
    }
}
