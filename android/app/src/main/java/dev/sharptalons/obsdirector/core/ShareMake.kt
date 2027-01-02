@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package dev.sharptalons.obsdirector.core

import android.app.PendingIntent
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import dev.sharptalons.obsdirector.service.Notifier
import dev.sharptalons.obsdirector.service.ShareService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Makes the file a clip's video is shared or saved as: a smaller size, the words written on the picture, or cut as the clip
 * is cut now. One at a time; the rest wait. It goes on when the app is left ([ShareService]); when it is ready the phone's
 * share screen opens, or a notification says so while the app is away.
 */
object ShareMake {
    /** One video to make. [pieces] of [source] (null: all of it), in its own times; [lines] in the made video's times. */
    class Spec(
        val clipKey: String, val clipId: String, val file: String, val title: String, val name: String, val source: String, val thumb: String,
        val pieces: List<Pair<Long, Long>>?, val w: Int, val h: Int, val size: String, val audio: Boolean, val lines: List<CaptionLine>,
        val lengthMs: Long, val bytes: Long, val note: String? = null,
        /** Save to phone storage rather than Share */
        val save: Boolean = false,
    )

    data class Job(val id: String, val spec: Spec, val working: Boolean = false, val percent: Int = 0, val startedAt: Long = 0) {
        fun left(now: Long = System.currentTimeMillis()) = if (working) SharePlan.leftSeconds(percent, now - startedAt) else null
    }

    private val state = MutableStateFlow<List<Job>>(emptyList())
    val jobs: StateFlow<List<Job>> get() = state

    /** the job whose progress page is in front; null: none */
    val watching = MutableStateFlow<String?>(null)

    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var app: Context? = null
    private var count = 0

    /** Call on the main thread. */
    fun start(context: Context, spec: Spec, watch: Boolean = true): String {
        app = context.applicationContext
        val id = "s${++count}-${System.currentTimeMillis()}"
        state.update { it + Job(id, spec) }
        if (watch) watching.value = id
        next()
        return id
    }

    fun cancel(id: String) {
        val job = state.value.firstOrNull { it.id == id } ?: return
        if (watching.value == id) watching.value = null
        state.update { l -> l.filterNot { it.id == id } }
        if (job.working) {
            transformer?.let { runCatching { it.cancel() } }; transformer = null
            app?.let { out(it, job.spec).delete() }
        }
        next()
    }

    private fun out(context: Context, s: Spec) = File(context.filesDir, "exports/${s.size}").apply { mkdirs() }.let { File(it, "${s.name}.mp4") }

    private fun next() {
        val context = app ?: return
        val job = state.value.firstOrNull()
        if (job == null) { ShareService.working(context, null); return }
        if (job.working) { tell(context); return }
        state.update { l -> l.map { if (it.id == job.id) it.copy(working = true, startedAt = System.currentTimeMillis()) else it } }
        tell(context)
        runCatching { make(context, job.id, job.spec) }.onFailure { failed(job.id, it.message ?: "couldn't start") }
    }

    private fun tell(context: Context) = ShareService.working(context, state.value.firstOrNull())

    private fun make(context: Context, id: String, s: Spec) {
        val out = out(context, s)
        out.delete()
        var at = 0L
        val items = (s.pieces ?: listOf(0L to Long.MIN_VALUE)).map { (from, to) ->
            val offset = at
            val item = MediaItem.Builder().setUri(StudioExport.uriOf(s.source))
            if (to != Long.MIN_VALUE) {
                item.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(to).build())
                at += to - from
            }
            val effects = arrayListOf<androidx.media3.common.Effect>(Presentation.createForWidthAndHeight(s.w, s.h, Presentation.LAYOUT_SCALE_TO_FIT))
            if (s.lines.isNotEmpty()) effects += OverlayEffect(listOf(CaptionVideo.Overlay(s.lines, CaptionStyle(on = true), s.w, s.h, offset)))
            EditedMediaItem.Builder(item.build()).setRemoveAudio(!s.audio).setEffects(Effects(emptyList(), effects)).build()
        }
        val bitrate = (s.bytes * 8_000 / s.lengthMs.coerceAtLeast(1)).toInt().coerceIn(500_000, 20_000_000)
        val t = Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build()).setEnableFallback(true).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) = done(id, out)
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) =
                    failed(id, "${exportException.errorCodeName} ${exportException.message}")
            }).build()
        transformer = t
        t.start(Composition.Builder(EditedMediaItemSequence.Builder(items).build()).build(), out.absolutePath)
        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                if (transformer !== t) return
                if (t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(id, holder.progress)
                handler.postDelayed(this, 500)
            }
        })
    }

    internal fun progress(id: String, percent: Int) {
        val job = state.value.firstOrNull { it.id == id } ?: return
        if (job.percent == percent) return
        state.update { l -> l.map { if (it.id == id) it.copy(percent = percent) else it } }
        app?.let(::tell)
    }

    private fun failed(id: String, why: String) {
        val job = state.value.firstOrNull { it.id == id } ?: return
        AppLog.w("share", "Couldn't make ${job.spec.name}: $why")
        Director.toast("Couldn't make the video.")
        transformer = null
        if (watching.value == id) watching.value = null
        state.update { l -> l.filterNot { it.id == id } }
        app?.let { out(it, job.spec).delete() }
        next()
    }

    private fun done(id: String, out: File) {
        val job = state.value.firstOrNull { it.id == id } ?: return
        val context = app ?: return
        transformer = null
        if (watching.value == id) watching.value = null
        state.update { l -> l.filterNot { it.id == id } }
        next()
        deliver(context, job.spec, out)
    }

    /** The file is ready: saved, or the share screen; a notification that opens it while the app is away. */
    fun deliver(context: Context, s: Spec, file: File) {
        if (s.save) {
            scope.launch {
                val saved = withContext(Dispatchers.IO) {
                    synchronized(SavedFiles.lock) { SavedFiles.save(context, file, SavedFiles.VIDEOS, file.name, "video/mp4") }
                        ?.let { SavedFiles.wordsFor(context, it.toString(), SavedFiles.VIDEOS) }
                }
                Director.toast(if (saved != null) "Saved to $saved." else "Couldn't save the video to the phone.")
                if (saved != null && !dev.sharptalons.obsdirector.MainIntents.inFront) Notifier.video(context, "Saved", "${s.name} is in $saved.")
            }
            return
        }
        if (dev.sharptalons.obsdirector.MainIntents.inFront) {
            ShareOut.open(context, file, "video/mp4", s.title, subject = s.title, note = s.note)
            return
        }
        val chooser = ShareOut.chooser(context, file, "video/mp4", s.title, subject = s.title, note = s.note) ?: return
        val open = PendingIntent.getActivity(context, s.name.hashCode(), chooser, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ShareService.ready(context, s.name, open)
    }
}
