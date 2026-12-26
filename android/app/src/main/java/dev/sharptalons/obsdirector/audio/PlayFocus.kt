package dev.sharptalons.obsdirector.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import dev.sharptalons.obsdirector.core.Director

/** Said when the sound can't be had, as during a phone call. */
const val SOUND_BUSY = "Another app is using the sound. Press Play when it's done."

/**
 * ExoPlayer asks for the sound on its own thread and reports a refusal as the sound taken away: taken this soon after it was
 * asked to play, it was refused.
 */
internal class JustAsked {
    private var at = 0L
    private var open = false
    fun now() { at = android.os.SystemClock.elapsedRealtime(); open = true }
    /** call when the sound is taken: says so if that answers the last [now] */
    fun refused() {
        if (open && android.os.SystemClock.elapsedRealtime() - at < 1000) Director.toast(SOUND_BUSY)
        open = false
    }
}

/** Android's side of [PlayFocus], apart so it can be faked. */
internal interface FocusSource {
    /** Asks for the sound; false: refused. While held, [change] hears of losses and [noisy] of headphones going. */
    fun request(change: (Int) -> Unit, noisy: () -> Unit): Boolean
    fun abandon()
}

/**
 * Makes a player that isn't ExoPlayer behave as ExoPlayer does ([ClipPlayer]) about who may sound: it takes the sound when it
 * starts, gives way to another app and to headphones pulled out, carries on by itself after a passing interruption, and keeps
 * the sound while merely paused. A sound that only asks for quiet is Android's to see to. Main thread only.
 */
internal class PlayFocus(private val playing: () -> Boolean, private val pause: () -> Unit, private val play: () -> Unit,
                         private val source: FocusSource? = android?.invoke()) {
    /** paused by an interruption that will pass: it carries on when it has */
    private var resume = false

    /** Call before starting or carrying on; false: don't (it has been said). */
    fun ask(): Boolean {
        resume = false
        val ok = source?.request(::change, ::noisy) != false
        if (!ok) Director.toast(SOUND_BUSY)
        return ok
    }

    /** The person paused it: it stays paused. */
    fun paused() { resume = false }

    /** Stopped or closed: the sound is given back. */
    fun release() { resume = false; source?.abandon() }

    private fun change(what: Int) {
        when (what) {
            AudioManager.AUDIOFOCUS_GAIN -> if (resume) { resume = false; play() }
            AudioManager.AUDIOFOCUS_LOSS -> { release(); if (playing()) pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (playing()) { pause(); resume = true }
        }
    }

    private fun noisy() { resume = false; if (playing()) pause() }

    companion object {
        /** makes Android's side, once [init] has been called */
        private var android: (() -> FocusSource)? = null
        fun init(context: Context) { val app = context.applicationContext; android = { AndroidFocus(app) } }
    }
}

private class AndroidFocus(private val context: Context) : FocusSource {
    private val manager = context.getSystemService(AudioManager::class.java)
    private var request: AudioFocusRequest? = null
    private var receiver: BroadcastReceiver? = null

    override fun request(change: (Int) -> Unit, noisy: () -> Unit): Boolean {
        val r = request ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setOnAudioFocusChangeListener { change(it) }.build()
        if (manager.requestAudioFocus(r) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        request = r
        if (receiver == null) receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = noisy()
        }.also { context.registerReceiver(it, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)) }
        return true
    }

    override fun abandon() {
        request?.let { manager.abandonAudioFocusRequest(it) }; request = null
        receiver?.let { context.unregisterReceiver(it) }; receiver = null
    }
}
