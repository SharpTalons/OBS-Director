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
import dev.sharptalons.obsdirector.MainActivity
import dev.sharptalons.obsdirector.MainIntents
import dev.sharptalons.obsdirector.R
import dev.sharptalons.obsdirector.core.AppLog
import dev.sharptalons.obsdirector.core.CaptionMaker

/** The clip whose captions are being generated, as the notification says it; [percent] null: getting ready. */
data class CaptionNotice(val clipId: String, val file: String, val name: String, val percent: Int?)

/** What keeps the app going: a clip that was asked for, or the download. */
internal data class CaptionKept(val download: Int?, val clip: CaptionNotice?)

/** Keeps the captions download, and the generating of a clip asked for, going when the app is left or the screen is off. */
class CaptionService : Service() {

    companion object {
        private const val ID = 7302
        private const val CANCEL = "dev.sharptalons.obsdirector.captions.CANCEL"
        private const val CLIP = "clip"
        @Volatile private var up = false
        private var lock: PowerManager.WakeLock? = null
        private var keeper: KeepInFront<CaptionKept>? = null
        private var download: Int? = null
        private var clip: CaptionNotice? = null
        @Volatile private var kept: CaptionKept? = null

        private fun keeper(app: Context) = keeper ?: KeepInFront<CaptionKept>(
            start = {
                runCatching { ContextCompat.startForegroundService(app, Intent(app, CaptionService::class.java)) }
                    .onFailure { AppLog.w("captions", "Couldn't keep the app in the foreground: ${it.message}") }.isSuccess
            },
            update = { Notifier.post(app, ID, notice(app, it)) },
            // not up yet: it stops itself as soon as it is
            stop = { if (up) runCatching { app.stopService(Intent(app, CaptionService::class.java)) } },
        ).also { keeper = it }

        /** The download is at [percent], or over (null). */
        @Synchronized
        fun working(context: Context, percent: Int?) { download = percent; tell(context) }

        /** A clip asked for is being generated, or none is (null). */
        @Synchronized
        fun generating(context: Context, notice: CaptionNotice?) { clip = notice; tell(context) }

        private fun tell(context: Context) {
            val app = context.applicationContext
            val now = if (download == null && clip == null) null else CaptionKept(download, clip)
            kept = now
            if (now == null) lock?.takeIf { it.isHeld }?.release()
            else {
                // the lock is held even where Android won't let a service start from the background
                val wake = lock ?: app.getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "obs-director:captions").apply { setReferenceCounted(false) }.also { lock = it }
                wake.acquire(10 * 60_000L)
            }
            keeper(app).working(now)
        }

        /** The app is in front again: what Android wouldn't start in the background is started. */
        @Synchronized
        fun front() { keeper?.front() }

        @Synchronized
        private fun refused() { keeper?.refused() }

        private fun notice(context: Context, what: CaptionKept?): android.app.Notification {
            val clip = what?.clip
            val percent = if (clip != null) clip.percent else what?.download
            val b = NotificationCompat.Builder(context, Notifier.CH_MONITOR)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(if (clip != null) "Generating captions · ${clip.name}" else "Downloading for automatic captions")
                .setProgress(100, percent ?: 0, percent == null)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
            if (clip == null) return b.setContentIntent(Notifier.openApp(context)).build()
            val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .setAction(MainIntents.ACTION_RECORDINGS)
                .putExtra(MainIntents.EXTRA_OPEN, "${clip.file}|${clip.clipId}|info")
                .putExtra(MainIntents.EXTRA_AT, System.currentTimeMillis())
            val cancel = Intent(context, CaptionService::class.java).setAction(CANCEL).putExtra(CLIP, clip.clipId)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            return b.setContentText(percent?.let { "$it%" } ?: "Getting ready")
                .setContentIntent(PendingIntent.getActivity(context, ID, open, flags))
                .addAction(0, "Cancel", PendingIntent.getService(context, ID, cancel, flags))
                .build()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CANCEL) {
            intent.getStringExtra(CLIP)?.let(CaptionMaker::cancel)
            if (kept == null) stopSelf()
            return START_NOT_STICKY
        }
        runCatching {
            ServiceCompat.startForeground(this, ID, notice(this, kept),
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

    /** Android's limit for one day: started again when the app is next in front */
    override fun onTimeout(startId: Int, fgsType: Int) { refused(); stopSelf() }
}

/**
 * Whether the notification that keeps the work going is up. Android refuses to start it from the background: then the
 * download goes on without, and it is tried again when the app is next in front.
 */
internal class KeepInFront<T : Any>(private val start: (T) -> Boolean, private val update: (T) -> Unit, private val stop: () -> Unit) {
    private var percent: T? = null
    private var started = false
    private var refused = false
    val wanted: Boolean get() = percent != null

    fun working(now: T?) {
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
