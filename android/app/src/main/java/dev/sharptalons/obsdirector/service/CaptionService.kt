package dev.sharptalons.obsdirector.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.sharptalons.obsdirector.R
import dev.sharptalons.obsdirector.core.AppLog

/** Keeps the captions download going when the app is left, as [SwapService] does for its work. */
class CaptionService : Service() {

    companion object {
        private const val ID = 7302
        private const val PERCENT = "percent"
        @Volatile private var up = false
        private var lock: PowerManager.WakeLock? = null
        private var keeper: KeepInFront? = null

        private fun keeper(app: Context) = keeper ?: KeepInFront(
            start = { percent ->
                runCatching { ContextCompat.startForegroundService(app, Intent(app, CaptionService::class.java).putExtra(PERCENT, percent)) }
                    .onFailure { AppLog.w("captions", "Couldn't keep the app in the foreground: ${it.message}") }.isSuccess
            },
            update = { Notifier.post(app, ID, notice(app, it)) },
            // not up yet: it stops itself as soon as it is
            stop = { if (up) runCatching { app.stopService(Intent(app, CaptionService::class.java)) } },
        ).also { keeper = it }

        /** The download is at [percent], or over (null). */
        @Synchronized
        fun working(context: Context, percent: Int?) {
            val app = context.applicationContext
            if (percent == null) lock?.takeIf { it.isHeld }?.release()
            else {
                // the lock is held even where Android won't let a service start from the background
                val wake = lock ?: app.getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "obs-director:captions").apply { setReferenceCounted(false) }.also { lock = it }
                wake.acquire(10 * 60_000L)
            }
            keeper(app).working(percent)
        }

        /** The app is in front again: what Android wouldn't start in the background is started. */
        @Synchronized
        fun front() { keeper?.front() }

        @Synchronized
        private fun refused() { keeper?.refused() }

        private fun notice(context: Context, percent: Int) = NotificationCompat.Builder(context, Notifier.CH_MONITOR)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Downloading for automatic captions")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifier.openApp(context))
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        runCatching {
            ServiceCompat.startForeground(this, ID, notice(this, intent?.getIntExtra(PERCENT, 0) ?: 0),
                if (android.os.Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }.onFailure { AppLog.w("captions", "Couldn't keep the app in the foreground: ${it.message}"); refused() }
        up = true
        if (keeper?.wanted != true) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        up = false
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()
}

/**
 * Whether the notification that keeps a download going is up. Android refuses to start it from the background: then the
 * download goes on without, and it is tried again when the app is next in front.
 */
internal class KeepInFront(private val start: (Int) -> Boolean, private val update: (Int) -> Unit, private val stop: () -> Unit) {
    private var percent: Int? = null
    private var started = false
    private var refused = false
    val wanted: Boolean get() = percent != null

    fun working(now: Int?) {
        if (now == null) {
            if (percent == null) return
            percent = null
            refused = false
            if (started) stop()
            started = false
            return
        }
        percent = now
        if (started) update(now) else if (!refused) attempt()
    }

    fun front() { if (percent != null && !started) attempt() }

    fun refused() { started = false; refused = true }

    private fun attempt() {
        started = start(percent ?: return)
        refused = !started
    }
}
