@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.audio

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dev.sharptalons.obsdirector.core.AppLog
import java.io.File
import kotlin.math.abs

/**
 * Clip Studio's preview: the project's parts played one after another without a gap (one ExoPlayer over clipped items, so a
 * cut is heard the moment it is made, with no file made first) and a song from a second player kept within 80 ms of it.
 * Times are the project's: 0 is the start of the first part.
 *
 * Main thread only (as ExoPlayer is). [release] may be called any number of times. A part whose file is missing, or a player
 * error, does not crash: [ready] is false, and play then keeps the time by the clock ([silent]) so the pictures, the words and
 * the song still play. The song's loudness and the clip's are [gains], read about 20 times
 * a second while it plays; a volume above 1 (the export allows 150%) plays at 1 in the preview.
 *
 * It gives way to other apps as a player does: the parts' player sees to it, and by the clock (when that holds nothing) [PlayFocus].
 */
class StudioPlayer(context: Context) {
    /** [fromMs]..[toMs] of [file] ([file] null: that long of silence, no picture); only pieces with [toMs] after [fromMs] are played. */
    data class Piece(val file: File?, val fromMs: Long, val toMs: Long) {
        val lengthMs: Long get() = toMs - fromMs

        companion object {
            /**
             * [fromMs]..[toMs] of a sound [file] [fileMs] long (0: not known): silence for what is before it begins or after it
             * ends, so that together they are always as long as was asked.
             */
            fun within(file: File, fromMs: Long, toMs: Long, fileMs: Long): List<Piece> {
                val a = maxOf(0, fromMs)
                val z = if (fileMs > 0) minOf(toMs, fileMs) else toMs
                if (z <= a) return listOf(Piece(null, 0, toMs - fromMs))
                return listOf(Piece(null, 0, a - fromMs), Piece(file, a, z), Piece(null, 0, toMs - z)).filter { it.lengthMs > 0 }
            }
        }
    }

    /** The parts can play: there is at least one, and every file is there and was read without error. */
    var ready: Boolean by mutableStateOf(false)
        private set
    /** Sound is meant to be coming out (play was asked and it hasn't ended or been paused). */
    var playing: Boolean by mutableStateOf(false)
        private set
    /** It played to the end of the last part; [play] then starts again from 0. */
    var ended: Boolean by mutableStateOf(false)
        private set
    /** Playing without the parts' sound (a file is missing or can't be read): the time comes from the clock. */
    var silent: Boolean by mutableStateOf(false)
        private set
    /** The length of the parts together. */
    var lengthMs: Long by mutableLongStateOf(0L)
        private set

    /** The loudness, from 0, of the clip's sound and of the song at a moment of the project. Read about 20 times a second while playing. */
    var gains: (Long) -> Pair<Float, Float> = { 1f to 1f }

    /** The loudness of track [setTracks]' row at a moment of the project. */
    var trackGains: (Int, Long) -> Float = { _, _ -> 1f }
    /** The level of the layer each of them plays at that moment ([gains] is how loud it is): over 1 the sound is boosted. */
    var levels: (Long) -> Pair<Float, Float> = { 1f to 1f }
    var trackLevels: (Int, Long) -> Float = { _, _ -> 1f }
    private val mainBoost = Boost()
    private val songBoost = Boost()

    private val handler = Handler(Looper.getMainLooper())
    /** the unlinked sounds: a player for each row, kept in step like the song */
    private var tracks: List<Track> = emptyList()

    private class Track(val player: ExoPlayer, val pieces: List<Piece>, val boost: Boost) {
        val starts = LongArray(pieces.size).also { var s = 0L; pieces.forEachIndexed { i, x -> it[i] = s; s += x.lengthMs } }
        val length = pieces.sumOf { it.lengthMs }
        var seekedAt = 0L
        fun position() = starts.getOrElse(player.currentMediaItemIndex) { 0 } + player.currentPosition.coerceAtLeast(0)
        fun seek(t: Long) {
            val i = starts.indexOfLast { it <= t }.coerceAtLeast(0)
            player.seekTo(i, (t - starts[i]).coerceIn(0, pieces[i].lengthMs))
            seekedAt = System.currentTimeMillis()
        }
    }

    /** The sounds played beside the row, each list one player's: silence ([Piece.file] null) and sounds in order from 0. */
    fun setTracks(rows: List<List<Piece>>) {
        mainThread()
        if (released) return
        val wanted = rows.map { row -> row.filter { it.toMs > it.fromMs }.map { if (it.file?.exists() == false) Piece(null, 0, it.lengthMs) else it } }
        if (wanted == tracks.map { it.pieces }) return
        tracks.forEach { it.player.release() }
        tracks = wanted.map { row ->
            val boost = Boost()
            val player = build(appContext, focus = false, boost)
            sources(player, row)
            player.prepare()
            Track(player, row, boost)
        }
        val at = position()
        tracks.forEach { it.seek(at); it.player.playWhenReady = playing }
        applyGains(at)
    }
    private var released = false
    private var main: ExoPlayer? = build(context, focus = true, mainBoost)
    private var song: ExoPlayer? = null
    private val appContext: Context = context.applicationContext
    private var pieces: List<Piece> = emptyList()
    private var starts = LongArray(0)
    private var songStartMs = 0L
    private var songLoaded = false
    private var songFile: File? = null
    private var songSeekedAt = 0L
    private val asked = JustAsked()
    /** the sound held while playing by the clock */
    private val clockFocus = PlayFocus(playing = { playing }, pause = { pause() }, play = { play() })
    /** where the playhead is while nothing is loaded */
    private var resting = 0L
    /** while [silent]: the clock's time when it started, and the playhead then */
    private var clockAt = 0L
    private var clockFrom = 0L

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) {
                ended = true; playing = false
                song?.pause(); tracks.forEach { it.player.pause() }
                handler.removeCallbacks(tick)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val taken = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS || reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
            if (!taken || silent || playWhenReady || !playing) return
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) asked.refused()
            pause()
        }

        override fun onPlayerError(error: PlaybackException) {
            AppLog.w("studio", "The Clip Studio preview can't play: ${error.errorCodeName}")
            val at = position()
            ready = false; playing = false; silent = false
            resting = at
            handler.removeCallbacks(tick)
            main?.pause(); song?.pause(); tracks.forEach { it.player.pause() }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (released) return
            val at = position()
            if (silent && at >= lengthMs) {
                // the clock reached the end: as the player's own end
                ended = true; playing = false; silent = false
                clockFocus.release()
                song?.pause(); tracks.forEach { it.player.pause() }
                return
            }
            applyGains(at)
            syncSong(at)
            syncTracks(at)
            handler.postDelayed(this, TICK_MS)
        }
    }

    init { main?.addListener(listener); newest = java.lang.ref.WeakReference(this) }

    private fun build(context: Context, focus: Boolean, boost: Boost): ExoPlayer =
        ExoPlayer.Builder(context.applicationContext, boost.renderers(context.applicationContext))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), focus)
            .setHandleAudioBecomingNoisy(focus)
            .build()

    private fun mainThread() = check(Looper.myLooper() == Looper.getMainLooper()) { "StudioPlayer is for the main thread" }

    /**
     * Plays [list] one after another from now on, keeping the playhead where it is (as a project time; seek if the
     * parts moved things). Files that are missing leave [ready] false. Keeps playing if it was playing. The same parts, ready to
     * play, are left as they are: false then (nothing was built).
     */
    fun setParts(list: List<Piece>): Boolean {
        mainThread()
        val p = main ?: return false
        val wanted = list.filter { it.toMs > it.fromMs }
        // the same parts, playable as they are (or with the same file still missing): nothing to build again
        if (wanted == pieces && (ready || pieces.any { it.file?.exists() == false })) return false
        builds++
        val keep = position()
        val wasSilent = silent
        silent = false
        pieces = wanted
        starts = LongArray(pieces.size).also { var s = 0L; pieces.forEachIndexed { i, x -> it[i] = s; s += x.lengthMs } }
        lengthMs = pieces.sumOf { it.lengthMs }
        resting = keep.coerceIn(0, lengthMs)
        ended = false
        if (pieces.isEmpty() || pieces.any { it.file?.exists() == false }) {
            p.stop(); p.clearMediaItems()
            val again = playing && wasSilent
            ready = false; playing = false
            handler.removeCallbacks(tick)
            if (again) play()
            return true
        }
        val wasPlaying = playing
        sources(p, pieces)
        p.prepare()
        ready = true
        seek(resting)
        if (wasPlaying) play()
        return true
    }

    /** [list] as [p]'s playlist, silences included. */
    private fun sources(p: ExoPlayer, list: List<Piece>) {
        fun item(x: Piece, file: File) = MediaItem.Builder().setUri(Uri.fromFile(file)).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(x.fromMs.coerceAtLeast(0)).setEndPositionMs(x.toMs).build()).build()
        if (list.all { it.file != null }) p.setMediaItems(list.map { item(it, it.file!!) }, false)
        else {
            val files = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(appContext)
            p.setMediaSources(list.map { x -> x.file?.let { files.createMediaSource(item(x, it)) }
                ?: androidx.media3.exoplayer.source.SilenceMediaSource(x.lengthMs * 1000) }, false)
        }
    }

    /** The song: [file] (null: none) from its [startMs] at the project's time 0. Missing file: no song. */
    fun setSong(file: File?, startMs: Long) {
        mainThread()
        if (released) return
        songStartMs = startMs.coerceAtLeast(0)
        if (file == null || !file.exists()) {
            song?.release(); song = null; songLoaded = false; songFile = null
            return
        }
        val s = song ?: build(appContext, focus = false, songBoost).also { song = it }
        if (!songLoaded || file != songFile) {
            // a new song: loaded; the same one starting elsewhere (the Starts at slider) only moves
            songBuilds++
            s.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            s.prepare()
            songFile = file
        }
        songLoaded = true
        songSeekedAt = 0
        val at = position()
        s.seekTo(songStartMs + at)
        s.playWhenReady = playing
        applyGains(at)
    }

    /** Starts (from 0 again if it had ended); stops anything else the app is playing. */
    fun play() {
        // waveform reads step aside for the moment it takes the sound to start
        dev.sharptalons.obsdirector.audio.Reader.waves.hold(700)
        mainThread()
        val p = main ?: return
        if (!ready && lengthMs <= 0) return
        if (ended) seek(0)
        if (ClipPlayer.playback.value.playing) ClipPlayer.stop()
        applyGains(position())
        if (ready) {
            clockFocus.release()
            asked.now()
            p.play()
        } else {
            if (!clockFocus.ask()) return
            silent = true; clockFrom = resting; clockAt = android.os.SystemClock.elapsedRealtime()
        }
        song?.playWhenReady = true
        tracks.forEach { it.seek(position()); it.player.playWhenReady = true }
        playing = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    fun pause() {
        mainThread()
        if (released) return
        clockFocus.paused()
        if (silent) resting = position()
        silent = false
        main?.pause(); song?.pause(); tracks.forEach { it.player.pause() }
        playing = false
        handler.removeCallbacks(tick)
    }

    /** Moves the playhead to project time [ms] (held within the parts); the song follows. */
    fun seek(ms: Long) {
        mainThread()
        val p = main ?: return
        val to = ms.coerceIn(0, lengthMs)
        resting = to
        ended = false
        if (silent) { clockFrom = to; clockAt = android.os.SystemClock.elapsedRealtime() }
        if (ready && pieces.isNotEmpty()) {
            val i = (starts.indexOfLast { it <= to }).coerceAtLeast(0).coerceAtMost(pieces.lastIndex)
            p.seekTo(i, (to - starts[i]).coerceAtMost(pieces[i].lengthMs))
        }
        song?.let { if (songLoaded) { it.seekTo(songStartMs + to); songSeekedAt = System.currentTimeMillis() } }
        tracks.forEach { it.seek(to) }
        applyGains(to)
    }

    /** The playhead, as a project time. */
    fun position(): Long {
        val p = main
        if (silent) return (clockFrom + android.os.SystemClock.elapsedRealtime() - clockAt).coerceIn(0, lengthMs)
        if (released || p == null || !ready || pieces.isEmpty()) return resting
        if (ended) return lengthMs
        val i = p.currentMediaItemIndex.coerceIn(0, pieces.lastIndex)
        return (starts[i] + p.currentPosition.coerceAtLeast(0)).coerceAtMost(lengthMs).also { resting = it }
    }

    /** Where the picture goes (null: nowhere), for a video's parts. */
    fun setSurface(surface: Surface?) {
        mainThread()
        if (released) return
        main?.setVideoSurface(surface)
        surfaceNow = surface
    }

    /** The surface the picture goes to now (null: none). */
    var surfaceNow: Surface? = null
        private set

    /** Lets go of [surface] if it is the one the picture goes to (a surface going away mustn't take a newer one with it). */
    fun clearSurface(surface: Surface) {
        mainThread()
        main?.clearVideoSurface(surface)
        if (surfaceNow === surface) surfaceNow = null
    }

    /** Lets go of both players. Safe to call again. */
    fun release() {
        if (released) return
        released = true
        playing = false; ready = false
        handler.removeCallbacksAndMessages(null)
        clockFocus.release()
        main?.release(); song?.release(); tracks.forEach { it.player.release() }
        main = null; song = null; tracks = emptyList()
    }

    private fun applyGains(at: Long) {
        val (clip, music) = runCatching { gains(at) }.getOrDefault(1f to 1f)
        val (clipLevel, musicLevel) = runCatching { levels(at) }.getOrDefault(1f to 1f)
        // over 100% the samples are boosted and the player's volume says the rest (a fade, the lowering for speech)
        fun set(p: ExoPlayer?, boost: Boost, level: Float, gain: Float) {
            boost.level = level
            p?.volume = gain.takeIf { !it.isNaN() }?.let { it / maxOf(1f, level) }?.coerceIn(0f, 1f) ?: 1f
        }
        set(main, mainBoost, clipLevel, clip)
        set(song, songBoost, musicLevel, music)
        tracks.forEachIndexed { i, t -> set(t.player, t.boost, runCatching { trackLevels(i, at) }.getOrDefault(1f), runCatching { trackGains(i, at) }.getOrDefault(1f)) }
    }

    /** Keeps each unlinked sound with the row, as the song is kept. */
    private fun syncTracks(at: Long) {
        val going = main?.isPlaying == true || silent
        for (t in tracks) {
            val on = going && at < t.length
            if (t.player.playWhenReady != on) t.player.playWhenReady = on
            if (on && abs(t.position() - at) > MAX_DRIFT_MS && System.currentTimeMillis() - t.seekedAt > 300) t.seek(at)
        }
    }

    /** Keeps the song with the clip: playing while it plays, and within 80 ms of where it should be. */
    private fun syncSong(at: Long) {
        val s = song ?: return
        if (!songLoaded) return
        val want = songStartMs + at
        val duration = s.duration
        if (duration != C.TIME_UNSET && want >= duration) { s.pause(); return }
        val going = main?.isPlaying == true || silent
        if (s.playWhenReady != going) s.playWhenReady = going
        // not again straight after a seek that is still on its way
        if (going && abs(s.currentPosition - want) > MAX_DRIFT_MS && System.currentTimeMillis() - songSeekedAt > 300) {
            s.seekTo(want); songSeekedAt = System.currentTimeMillis()
        }
    }

    companion object {
        /** how many times any preview built its parts' playlist, and loaded a song (for tests: a drag builds once, at its end) */
        internal var builds = 0
        internal var songBuilds = 0
        /** the preview made last (for tests) */
        internal var newest: java.lang.ref.WeakReference<StudioPlayer>? = null
        /** how far the song may be from the clip's sound */
        const val MAX_DRIFT_MS = 80L
        private const val TICK_MS = 50L
    }
}
