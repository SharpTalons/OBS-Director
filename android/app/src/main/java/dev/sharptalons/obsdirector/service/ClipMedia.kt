package dev.sharptalons.obsdirector.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.compose.ui.graphics.toArgb
import dev.sharptalons.obsdirector.R
import dev.sharptalons.obsdirector.audio.ClipPlayer
import dev.sharptalons.obsdirector.audio.Trim
import dev.sharptalons.obsdirector.core.ClipStore
import dev.sharptalons.obsdirector.core.Director
import dev.sharptalons.obsdirector.core.RepairManager
import dev.sharptalons.obsdirector.ui.T
import dev.sharptalons.obsdirector.ui.playingOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * While a clip or an AAC file plays, its name and controls are on the lock screen and in the
 * notification shade: a media session and a media notification with Back 5 s, Play/Pause and
 * Stop, the clip's sound drawn as its artwork. Both go as soon as the sound ends.
 */
object ClipMedia {
    private const val ID = 3
    private const val ACTION_TOGGLE = "dev.sharptalons.obsdirector.CLIP_TOGGLE"
    private const val ACTION_BACK = "dev.sharptalons.obsdirector.CLIP_BACK"
    private const val ACTION_STOP = "dev.sharptalons.obsdirector.CLIP_STOP"

    private lateinit var app: Context
    private var session: MediaSession? = null
    private var shownKey = ""
    private var shownPaused = false
    private var stampPos = 0L
    private var stampAt = 0L

    fun init(context: Context) {
        app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            combine(ClipPlayer.playback, ClipStore.recordings) { p, all -> p to all }.collect { (p, all) ->
                runCatching { update(p, all) }.onFailure { dev.sharptalons.obsdirector.core.AppLog.e("media", "Couldn't show the clip on the lock screen", it) }
            }
        }
    }

    private fun update(p: ClipPlayer.State, all: List<dev.sharptalons.obsdirector.core.Recording>) {
        if (!p.playing || !p.key.contains(':')) { end(); return }
        val s = session ?: MediaSession(app, "obs-director-clip").also {
            it.setCallback(object : MediaSession.Callback() {
                override fun onPlay() = ClipPlayer.resume()
                override fun onPause() = ClipPlayer.pause()
                override fun onStop() = ClipPlayer.stop()
                override fun onRewind() = back()
                override fun onSeekTo(pos: Long) { val q = ClipPlayer.playback.value; ClipPlayer.seek(q.fromMs + pos) }
            })
            it.setSessionActivity(Notifier.openApp(app))
            it.isActive = true
            session = it
        }
        val span = (p.toMs - p.fromMs).coerceAtLeast(1)
        val pos = (p.posMs - p.fromMs).coerceIn(0, span)
        // the system moves the position on by itself; tell it again only on a change or a jump
        val expected = if (shownPaused) stampPos else stampPos + (SystemClock.elapsedRealtime() - stampAt)
        val changed = p.key != shownKey || p.paused != shownPaused
        if (!changed && kotlin.math.abs(expected - pos) < 1500) return
        val what = playingOf(all, p.key)
        if (p.key != shownKey) {
            val env = what.r?.let { r -> what.c?.let { c -> RepairManager.envelopeFor(c, Director.liveEnvelope(r.file) ?: r.envelope) } }
            s.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, what.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, what.sub.ifBlank { "OBS Director" })
                .putLong(MediaMetadata.METADATA_KEY_DURATION, span)
                .putBitmap(MediaMetadata.METADATA_KEY_ART, artwork(env, p.fromMs, p.toMs))
                .build())
        }
        s.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_STOP or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_SEEK_TO)
            .setState(if (p.paused) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING, pos, if (p.paused) 0f else 1f)
            .build())
        shownKey = p.key; shownPaused = p.paused; stampPos = pos; stampAt = SystemClock.elapsedRealtime()
        Notifier.post(app, ID, notification(s, what.title, what.sub, p.paused))
    }

    private fun back() {
        val q = ClipPlayer.playback.value
        ClipPlayer.seek(maxOf(q.fromMs, q.posMs - 5000))
    }

    private fun end() {
        if (session == null) return
        session?.run { isActive = false; release() }
        session = null
        shownKey = ""
        app.getSystemService(NotificationManager::class.java).cancel(ID)
    }

    private fun intent(action: String, req: Int): PendingIntent = PendingIntent.getBroadcast(
        app, req, Intent(app, Actions::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notification(s: MediaSession, title: String, sub: String, paused: Boolean): Notification {
        fun act(icon: Int, label: String, action: String, req: Int) =
            Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(app, icon), label, intent(action, req)).build()
        return Notification.Builder(app, Notifier.CH_PLAYER)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(sub.ifBlank { "Playing on this phone" })
            .setContentIntent(Notifier.openApp(app))
            .setDeleteIntent(intent(ACTION_STOP, 13))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setOngoing(!paused)
            .addAction(act(android.R.drawable.ic_media_rew, "Back 5 seconds", ACTION_BACK, 11))
            .addAction(if (paused) act(android.R.drawable.ic_media_play, "Play", ACTION_TOGGLE, 10) else act(android.R.drawable.ic_media_pause, "Pause", ACTION_TOGGLE, 10))
            .addAction(act(android.R.drawable.ic_menu_close_clear_cancel, "Stop", ACTION_STOP, 12))
            .setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    /** The lock screen's picture of the clip: its sound as bars, on the player's cookie colour. */
    private fun artwork(envelope: List<Float>?, fromMs: Long, toMs: Long): Bitmap {
        val n = 384f
        val bmp = Bitmap.createBitmap(n.toInt(), n.toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = T.primaryContainer.toArgb()
        c.drawRect(0f, 0f, n, n, paint)
        paint.color = T.onPrimaryContainer.toArgb()
        val bars = 18; val left = n * 0.18f; val w = n * 0.64f; val bw = w / bars
        val span = (toMs - fromMs).coerceAtLeast(1)
        for (k in 0 until bars) {
            val t = fromMs + span * k / bars
            val a = (envelope?.getOrNull((t / Trim.ENVELOPE_MS).toInt()) ?: (0.35f + 0.4f * kotlin.math.abs(kotlin.math.sin(k * 0.9f)))).coerceIn(0.1f, 1f)
            val h = a * n * 0.42f
            val x = left + k * bw + bw * 0.2f
            c.drawRoundRect(RectF(x, (n - h) / 2, x + bw * 0.6f, (n + h) / 2), bw * 0.3f, bw * 0.3f, paint)
        }
        return bmp
    }

    /** The notification's buttons. */
    class Actions : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_TOGGLE -> ClipPlayer.toggle()
                ACTION_BACK -> back()
                ACTION_STOP -> ClipPlayer.stop()
            }
        }
    }
}
