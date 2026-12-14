package dev.sharptalons.obsdirector

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
    var startScreen by androidx.compose.runtime.mutableStateOf<String?>(null)
    /** Set just before the app opens another one on purpose (share, settings, the installer), so going there doesn't close it. */
    @Volatile var leavingOnPurpose = false
    fun openElsewhere(context: android.content.Context, intent: android.content.Intent) {
        leavingOnPurpose = true
        context.startActivity(intent)
    }
}

class MainActivity : ComponentActivity() {
    private var closing = false

    /* notifications (Android 13 and later) and the local network (Android 17 and later), asked together */
    private val askFirst = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        dev.sharptalons.obsdirector.net.LocalNetwork.refresh(this)
    }
    private var videoWasOn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        dev.sharptalons.obsdirector.net.LocalNetwork.refresh(this)
        val ask = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (!dev.sharptalons.obsdirector.net.LocalNetwork.allowed.value) add(dev.sharptalons.obsdirector.net.LocalNetwork.PERMISSION)
        }
        if (ask.isNotEmpty()) askFirst.launch(ask.toTypedArray())
        if (handle(intent)) return
        setContent { DirectorTheme { AppShell() } }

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
        handle(intent)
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

    /** Screen off or another app in front: the mix carries on in the service, video always stops. */
    override fun onStop() {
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
        // allowed in Android's settings while the app was away: picked up here
        dev.sharptalons.obsdirector.net.LocalNetwork.refresh(this)
        dev.sharptalons.obsdirector.service.BubbleService.hide(this)
        if (videoWasOn) {
            videoWasOn = false
            Director.toast("Video stopped with the screen. Turn it on again if you need it.")
        }
    }
}
