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

/**
 * Keeps the app going with the screen off while OBS's sound is put into a session, which is often just after the phone has
 * left the PC and [MonitorService] has stopped.
 */
class SwapService : Service() {

    companion object {
        private const val ID = 7301
        private const val PERCENT = "percent"
        @Volatile private var wanted = false
        /** it is in the foreground: only then may it be stopped from outside (before, Android counts that as a fault) */
        @Volatile private var up = false
        private var lock: PowerManager.WakeLock? = null

        /** Work is at [percent], or done (null). */
        @Synchronized
        fun working(context: Context, percent: Int?) {
            val app = context.applicationContext
            if (percent == null) {
                if (!wanted) return
                wanted = false
                lock?.takeIf { it.isHeld }?.release()
                // not up yet: it stops itself as soon as it is
                if (up) runCatching { app.stopService(Intent(app, SwapService::class.java)) }
                return
            }
            // the lock is held even where Android won't let a service start from the background
            val wake = lock ?: app.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "obs-director:swap").apply { setReferenceCounted(false) }.also { lock = it }
            wake.acquire(10 * 60_000L)
            val started = wanted
            wanted = true
            if (started) Notifier.post(app, ID, notice(app, percent))
            else runCatching { ContextCompat.startForegroundService(app, Intent(app, SwapService::class.java).putExtra(PERCENT, percent)) }
                .onFailure { AppLog.w("swap", "Couldn't keep the app in the foreground: ${it.message}") }
        }

        private fun notice(context: Context, percent: Int) = NotificationCompat.Builder(context, Notifier.CH_MONITOR)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Putting OBS's sound into a session")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(Notifier.openApp(context))
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // said first even when the work is over already: Android requires it of a foreground start
        runCatching {
            ServiceCompat.startForeground(this, ID, notice(this, intent?.getIntExtra(PERCENT, 0) ?: 0),
                if (android.os.Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }.onFailure { AppLog.w("swap", "Couldn't keep the app in the foreground: ${it.message}") }
        up = true
        if (!wanted) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        up = false
        super.onDestroy()
    }

    /** Android's limit on such work: it carries on while the app is open, and at the next start. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()
}
