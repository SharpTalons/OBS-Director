package dev.sharptalons.obsdirector.audio

import android.media.AudioManager
import dev.sharptalons.obsdirector.core.Director
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who may sound, for the players that aren't ExoPlayer: a fake Android grants, refuses and takes it away. */
class PlayFocusTest {
    private class Android : FocusSource {
        var grant = true
        var held = false
        lateinit var change: (Int) -> Unit
        lateinit var noisy: () -> Unit
        override fun request(change: (Int) -> Unit, noisy: () -> Unit): Boolean {
            this.change = change; this.noisy = noisy
            if (grant) held = true
            return grant
        }
        override fun abandon() { held = false }
    }

    private val android = Android()
    private var playing = false
    private val focus = PlayFocus({ playing }, { playing = false }, { playing = true }, android)
    private fun press() { if (focus.ask()) playing = true }

    @Test fun `refused, it doesn't start and says so`() {
        android.grant = false
        press()
        assertFalse(playing)
        assertEquals("Another app is using the sound. Press Play when it's done.", Director.toast.value)
        Director.clearToast()
    }

    @Test fun `another app starts, it pauses and stays paused`() {
        press()
        android.change(AudioManager.AUDIOFOCUS_LOSS)
        assertFalse(playing); assertFalse(android.held)
        android.change(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(playing)
    }

    @Test fun `after a passing interruption it carries on, unless the person paused it meanwhile`() {
        press()
        android.change(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertFalse(playing); assertTrue(android.held)
        android.change(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(playing)
        android.change(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        focus.paused()
        android.change(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(playing)
    }

    @Test fun `what was paused already is not started when the interruption ends`() {
        android.grant = true
        press(); playing = false; focus.paused()
        android.change(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT); android.change(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(playing)
    }

    @Test fun `quieter for a moment is Android's to do`() {
        press()
        android.change(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue(playing)
    }

    @Test fun `headphones pulled out pause it, also in an interruption`() {
        press()
        android.noisy()
        assertFalse(playing)
        press()
        android.change(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT); android.noisy(); android.change(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(playing)
    }

    @Test fun `paused keeps the sound, stopped gives it back`() {
        press(); playing = false; focus.paused()
        assertTrue(android.held)
        focus.release()
        assertFalse(android.held)
    }
}
