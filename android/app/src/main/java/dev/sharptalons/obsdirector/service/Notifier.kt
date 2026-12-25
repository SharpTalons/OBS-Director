package dev.sharptalons.obsdirector.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.sharptalons.obsdirector.MainActivity
import dev.sharptalons.obsdirector.MainIntents
import dev.sharptalons.obsdirector.R
import dev.sharptalons.obsdirector.core.Alert

object Notifier {
    const val CH_MONITOR = "monitor"
    const val CH_ALERTS = "alerts"
    const val CH_DESK = "desk"
    const val CH_UPDATES = "updates"
    const val CH_PLAYER = "player"
    const val CH_VIDEOS = "videos"
    const val ID_MONITOR = 1

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_MONITOR, "Monitoring", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shown while the mix is playing, with clip controls"
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Silence, clipping, recording stopped, disk space, dropped frames, connection lost"
            enableVibration(true)
        })
        nm.createNotificationChannel(NotificationChannel(CH_DESK, "Desk messages", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Replies from the volunteers' dock in OBS"
        })
        nm.createNotificationChannel(NotificationChannel(CH_PLAYER, "Clip player", NotificationManager.IMPORTANCE_LOW).apply {
            description = "The clip playing on this phone, with Play/Pause and Stop, also on the lock screen"
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_VIDEOS, "Videos", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A clip's video is ready on the PC or didn't work, or someone asks for one"
        })
        nm.createNotificationChannel(NotificationChannel(CH_UPDATES, "Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A new version of OBS Director is ready"
        })
    }

    fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /**
     * Notifications may be shown. The permission only exists from Android 13: asked on Android
     * 10-12 it always says "denied", which hid every alert there before 0.11.1.
     */
    fun allowed(context: Context) = android.os.Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Shows [n]; the person can take the permission back at any moment, so a refusal is expected, not an error. */
    fun post(context: Context, id: Int, n: android.app.Notification) {
        if (!allowed(context)) return
        try {
            NotificationManagerCompat.from(context).notify(id, n)
        } catch (_: SecurityException) {
            // notifications were switched off between the check and now
        }
    }

    fun alert(context: Context, a: Alert) {
        if (!allowed(context)) return
        val n = NotificationCompat.Builder(context, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(a.title)
            .setContentText(a.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            // alerts live in the Desk chat: tapping opens it
            .setContentIntent(PendingIntent.getActivity(context, 8,
                Intent(context, MainActivity::class.java).setAction(MainIntents.ACTION_DESK).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
            .build()
        post(context, a.id.hashCode(), n)
    }

    fun cancelAlert(context: Context, id: String) {
        NotificationManagerCompat.from(context).cancel(id.hashCode())
    }

    fun desk(context: Context, text: String) {
        if (!allowed(context)) return
        val n = NotificationCompat.Builder(context, CH_DESK)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Desk")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            // tapping it opens the chat
            .setContentIntent(PendingIntent.getActivity(context, 7,
                Intent(context, MainActivity::class.java).setAction(MainIntents.ACTION_DESK).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .setAutoCancel(true)
            .build()
        post(context, 2, n)
    }

    /** A video notification's id: from its title and the clip it opens. */
    internal fun videoId(title: String, open: String?) = 3000 + ((title + "|" + open.orEmpty()).hashCode() and 0xfff)

    /** A clip's video is ready on the PC, or someone asks the controller for one; a tap opens its session on Recordings ([open]: "obs file|clip id"). */
    /** each link its own request code, so an older notification opens its own clip */
    private fun openRecordings(context: Context, open: String): PendingIntent = PendingIntent.getActivity(context, 9000 + (open.hashCode() and 0xfffff),
        Intent(context, MainActivity::class.java).setAction(MainIntents.ACTION_RECORDINGS).putExtra(MainIntents.EXTRA_OPEN, open)
            .putExtra(MainIntents.EXTRA_AT, System.currentTimeMillis()).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private const val ID_VIDEO_FAILED = 6

    /** A video didn't work. No key: the page's Extract again asks when to start, which a key here couldn't. [tag] takes it away. */
    fun videoFailed(context: Context, tag: String, title: String, text: String, open: String) {
        if (!allowed(context)) return
        val n = NotificationCompat.Builder(context, CH_VIDEOS)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openRecordings(context, open))
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(tag, ID_VIDEO_FAILED, n)
        } catch (_: SecurityException) {
            // notifications were switched off between the check and now
        }
    }

    fun cancelVideoFailed(context: Context, tag: String) {
        NotificationManagerCompat.from(context).cancel(tag, ID_VIDEO_FAILED)
    }

    /** [open]: where a tap goes (a Recordings link); [download]: where its Download key goes, when it has one. */
    fun video(context: Context, title: String, text: String, open: String? = null, download: String? = null) {
        if (!allowed(context)) return
        val n = NotificationCompat.Builder(context, CH_VIDEOS)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(if (open == null) openApp(context) else openRecordings(context, open))
            .apply { if (download != null) addAction(0, "Download", openRecordings(context, download)) }
            .setAutoCancel(true)
            .build()
        // its own id too: two clips with the same title don't replace each other
        post(context, videoId(title, open), n)
    }
}
