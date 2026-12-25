package dev.sharptalons.obsdirector

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.LinkState
import dev.sharptalons.obsdirector.core.Prefs
import dev.sharptalons.obsdirector.ui.AppShell
import dev.sharptalons.obsdirector.ui.DirectorTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** What a launcher shortcut asked for, read once by the app's screens. */
object MainIntents {
    const val ACTION_CLIP = "dev.sharptalons.obsdirector.shortcut.CLIP"
    const val ACTION_STAGE = "dev.sharptalons.obsdirector.shortcut.STAGE"
    const val ACTION_EXIT = "dev.sharptalons.obsdirector.shortcut.EXIT"
    const val ACTION_DESK = "dev.sharptalons.obsdirector.open.DESK"
    /** Opens Recordings with a session open at the top: [EXTRA_OPEN] is "obs file" or "obs file|clip id" (the clip is lit), then
     *  "|info" for its Clip info or "|download" for that with the size question. */
    const val ACTION_RECORDINGS = "dev.sharptalons.obsdirector.open.RECORDINGS"
    const val EXTRA_OPEN = "open"
    /** when a notification was made, so two for the same clip are two */
    const val EXTRA_AT = "at"
    /** What tells one intent from another: what it asks and, for a notification, when it was made. */
    fun key(intent: android.content.Intent?): String = "${intent?.action}|${intent?.getStringExtra(EXTRA_OPEN)}|${intent?.getLongExtra(EXTRA_AT, 0)}"
    var startScreen by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** the session (and clip) Recordings opens with, from a notification */
    var startOpen: String? = null
    /** Set just before the app opens another one on purpose (share, settings, the installer), so going there doesn't close it. */
    @Volatile var leavingOnPurpose = false
    fun openElsewhere(context: android.content.Context, intent: android.content.Intent) {
        leavingOnPurpose = true
        context.startActivity(intent)
    }
}

class MainActivity : ComponentActivity() {
    private companion object { const val HANDLED = "handled" }

    private var closing = false

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private var videoWasOn = false
    /** the text size step this window was made with */
    private var textSize = 0

    /** The app's text size lies over the phone's for this window and every sheet and dialog opened from it. */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(newBase)
        textSize = Prefs.settings.value.textSize
        dev.sharptalons.obsdirector.core.TextSize.over(newBase.resources.configuration.fontScale, textSize)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        // a shortcut or a notification acts once: not again when the window is made anew with the same one (a new text size,
        // a phone setting). A window Android closed and a tap opens again has another one, and that one is acted on
        handled = savedInstanceState?.getString(HANDLED)
        val now = MainIntents.key(intent)
        if (now != handled) { handled = now; if (handle(intent)) return }
        setContent { DirectorTheme {
            // in Android's small window (left the app while a video played) only the picture shows
            val pip by dev.sharptalons.obsdirector.ui.VideoNow.pip.collectAsState()
            androidx.compose.foundation.layout.Box {
                AppShell()
                if (pip) dev.sharptalons.obsdirector.ui.PipVideo()
            }
        } }

        // Android 12 on: a playing video goes into the small window by itself when you leave the app
        if (Build.VERSION.SDK_INT >= 31) lifecycleScope.launch {
            val v = dev.sharptalons.obsdirector.ui.VideoNow
            combine(v.item, v.playing, v.rect) { item, playing, rect -> (item != null && playing) to rect }.collect { (on, rect) ->
                runCatching { setPictureInPictureParams(android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(16, 9)).setAutoEnterEnabled(on).apply { if (rect != null) setSourceRectHint(rect) }.build()) }
            }
        }

        // a new text size: the window is made again with it, on the same page
        lifecycleScope.launch { Prefs.settings.collect { if (it.textSize != textSize) recreate() } }

        // keep the screen on while connected, if the setting says so
        lifecycleScope.launch {
            combine(Director.link, Prefs.settings) { link, s -> link != LinkState.DISCONNECTED && s.keepScreenOn }
                .collect { on ->
                    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        // kept, so a window made anew knows which it last acted on
        setIntent(intent)
        handled = MainIntents.key(intent)
        handle(intent)
    }

    /** the last intent acted on ([MainIntents.key]) */
    private var handled: String? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(HANDLED, handled)
    }

    /** Shuts the app down: from Exit on the app icon, or Back pressed twice on Monitor with nothing going on. */
    fun exitApp() {
        dev.sharptalons.obsdirector.core.AppLog.i("lifecycle", "Exit chosen by the person (Exit on the app icon, or Back).")
        closing = true
        // a clip still running is saved, as when the app closes any other way
        Director.onAppClosing()
        Director.disconnect()
        dev.sharptalons.obsdirector.service.BubbleService.hide(this)
        dev.sharptalons.obsdirector.service.MonitorService.stop(this)
        finishAndRemoveTask()
    }

    /** Long-press shortcuts on the app icon. Returns true when the app is closing. */
    private fun handle(intent: android.content.Intent?): Boolean {
        when (intent?.action) {
            MainIntents.ACTION_EXIT -> { exitApp(); return true }
            MainIntents.ACTION_STAGE -> MainIntents.startScreen = "stage"
            MainIntents.ACTION_DESK -> MainIntents.startScreen = "desk"
            MainIntents.ACTION_RECORDINGS -> { MainIntents.startOpen = intent.getStringExtra(MainIntents.EXTRA_OPEN).orEmpty(); MainIntents.startScreen = "recording" }
            MainIntents.ACTION_CLIP -> {
                MainIntents.startScreen = "monitor"
                if (Director.clipStart.value == null) {
                    if (Director.link.value == LinkState.CONNECTED && Director.sessionId != null) Director.startClip()
                    else Director.toast("Clips start once this phone is connected to OBS")
                }
            }
        }
        return false
    }

    /**
     * Leaving the app while a clip's video plays: it carries on in Android's small window (picture
     * in picture) instead of the floating bubble. A tap on that window brings the app back.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val v = dev.sharptalons.obsdirector.ui.VideoNow
        if (Build.VERSION.SDK_INT < 31 && v.item.value != null && v.playing.value && !MainIntents.leavingOnPurpose) {
            runCatching {
                enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build())
            }.onFailure { dev.sharptalons.obsdirector.core.AppLog.w("video", "Couldn't open the small video window: ${it.message}") }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        dev.sharptalons.obsdirector.ui.VideoNow.pip.value = isInPictureInPictureMode
    }

    /** Screen off or another app in front: the mix carries on in the service, video always stops. */
    override fun onStop() {
        // the small video window was closed (or the screen went off): the video stops with it
        dev.sharptalons.obsdirector.ui.VideoNow.close()
        videoWasOn = Director.video.value
        if (videoWasOn) Director.setVideo(false)
        if (!closing && !isChangingConfigurations && !isFinishing) {
            val screenOn = getSystemService(android.os.PowerManager::class.java)?.isInteractive ?: true
            when {
                // listening, clipping, playing or saving: it carries on, with the bubble to come back
                Director.busy() -> dev.sharptalons.obsdirector.service.BubbleService.showIfWanted(this)
                // the screen went off, or the app opened another one itself: it waits as it is
                !screenOn || MainIntents.leavingOnPurpose -> {}
                // nothing going on and you switched away: the app closes, rather than leave a bubble
                else -> {
                    dev.sharptalons.obsdirector.core.AppLog.w("lifecycle", "Closing the app: you switched away while nothing was going on (listening off, no clip running, nothing playing). Connected: ${Director.link.value}.")
                    closing = true
                    Director.onAppClosing()
                    Director.disconnect()
                    dev.sharptalons.obsdirector.service.MonitorService.stop(this)
                    finishAndRemoveTask()
                }
            }
        }
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        MainIntents.leavingOnPurpose = false
        dev.sharptalons.obsdirector.service.BubbleService.hide(this)
        dev.sharptalons.obsdirector.core.PhoneVideos.retry()
        if (videoWasOn) {
            videoWasOn = false
            Director.toast("Video stopped with the screen. Turn it on again if you need it.")
        }
    }
}
