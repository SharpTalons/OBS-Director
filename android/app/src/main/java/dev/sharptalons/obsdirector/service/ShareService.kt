package dev.sharptalons.obsdirector.service

import android.app.PendingIntent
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
import dev.sharptalons.obsdirector.core.ShareMake

/** Keeps the app going while a video is made to share, with its progress in a notification. */
class ShareService : Service() {

    companion object {
        private const val ID = 7303
        private const val ID_READY = 7304
        private const val CANCEL = "dev.sharptalons.obsdirector.share.CANCEL"
        private const val JOB = "job"
        @Volatile private var wanted: ShareMake.Job? = null
        @Volatile private var up = false
        private var lock: PowerManager.WakeLock? = null

        /** [job] is being made, or nothing is (null). */
        @Synchronized
        fun working(context: Context, job: ShareMake.Job?) {
            val app = context.applicationContext
            val was = wanted
            wanted = job
            if (job == null) {
                lock?.takeIf { it.isHeld }?.release()
                if (up && was != null) runCatching { app.stopService(Intent(app, ShareService::class.java)) }
                return
            }
            val wake = lock ?: app.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "obs-director:share").apply { setReferenceCounted(false) }.also { lock = it }
            wake.acquire(10 * 60_000L)
            if (was != null) Notifier.post(app, ID, notice(app, job))
            else runCatching { ContextCompat.startForegroundService(app, Intent(app, ShareService::class.java)) }
                .onFailure { AppLog.w("share", "Couldn't keep the app in the foreground: ${it.message}") }
        }

        /** The app was away when it finished: a tap opens the share screen. */
        fun ready(context: Context, name: String, open: PendingIntent) = Notifier.post(context, ID_READY,
            NotificationCompat.Builder(context, Notifier.CH_VIDEOS).setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Ready to share").setContentText(name).setContentIntent(open).setAutoCancel(true).build())

        private fun notice(context: Context, job: ShareMake.Job?): android.app.Notification {
            val b = NotificationCompat.Builder(context, Notifier.CH_MONITOR)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Getting it ready to share" + if (job != null && job.percent > 0) " · ${job.percent}%" else "")
                .setProgress(100, job?.percent ?: 0, job == null || job.percent == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(Notifier.openApp(context))
            if (job != null) b.setContentText(job.spec.name).addAction(0, "Open", Notifier.openApp(context))
                .addAction(0, "Cancel", PendingIntent.getService(context, ID, Intent(context, ShareService::class.java).setAction(CANCEL).putExtra(JOB, job.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return b.build()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) {
            intent.getStringExtra(JOB)?.let(ShareMake::cancel)
            if (wanted == null) stopSelf()
            return START_NOT_STICKY
        }
        runCatching {
            ServiceCompat.startForeground(this, ID, notice(this, wanted),
                if (android.os.Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }.onFailure { AppLog.w("share", "Couldn't keep the app in the foreground: ${it.message}") }
        up = true
        if (wanted == null) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        up = false
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()
}
