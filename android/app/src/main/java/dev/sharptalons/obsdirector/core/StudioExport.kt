package dev.sharptalons.obsdirector.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File

/**
 * Clip Studio's export: the clip's own sound (cut-outs left out) over the chosen photos, each
 * shown for an equal share of it, with an optional slow zoom, fades and the title on the first
 * photo, as an H.264/AAC MP4. Made on the phone with Media3 Transformer, then saved in
 * Movies › OBS Director. The real video from the OBS recording is made on the PC instead.
 */
@OptIn(UnstableApi::class)
object StudioExport {
    enum class Shape(val label: String, val w: Int, val h: Int) {
        TALL("9:16", 1080, 1920), SQUARE("1:1", 1080, 1080), WIDE("16:9", 1920, 1080)
    }

    data class Options(
        val photos: List<Uri>,
        val shape: Shape = Shape.TALL,
        /** fill the frame (cropping the photo) or show all of it (bars) */
        val fill: Boolean = true,
        val zoom: Boolean = true,
        val fades: Boolean = true,
        val title: String = "",
    )

    /** how long each photo shows, for [soundMs] of sound and [n] photos */
    fun perPhotoMs(soundMs: Long, n: Int): Long = if (n <= 0) soundMs else maxOf(500L, soundMs / n)

    /**
     * Makes the video from [audio] ([soundMs] long) into [out]. Call on the main thread; [progress]
     * gets 0..100, [done] the result once (null when it worked, else what went wrong).
     * Returns the running Transformer, to cancel.
     */
    fun start(context: Context, o: Options, audio: File, soundMs: Long, out: File, progress: (Int) -> Unit, done: (String?) -> Unit): Transformer {
        val per = perPhotoMs(soundMs, o.photos.size)
        val perUs = per * 1000
        val items = o.photos.mapIndexed { i, uri ->
            val effects = ArrayList<Effect>()
            effects += Presentation.createForWidthAndHeight(o.shape.w, o.shape.h,
                if (o.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT)
            // a slow push in, a little over each photo
            if (o.zoom) effects += MatrixTransformation { t ->
                val f = ((t % perUs).toFloat() / perUs).coerceIn(0f, 1f)
                Matrix().apply { val s = 1f + 0.08f * f; postScale(s, s) }
            }
            // a quick fade from and to black at each photo's ends
            if (o.fades) effects += RgbMatrix { t, _ ->
                val local = t % perUs
                val edge = minOf(400_000L, perUs / 4)
                val k = minOf(1f, local.toFloat() / edge, (perUs - local).toFloat() / edge).coerceIn(0f, 1f)
                floatArrayOf(k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, 1f)
            }
            if (i == 0 && o.title.isNotBlank()) effects += OverlayEffect(listOf(titleOverlay(o.title.trim(), o.shape)))
            EditedMediaItem.Builder(MediaItem.Builder().setUri(uri).setImageDurationMs(per).build())
                .setFrameRate(30)
                .setEffects(Effects(emptyList(), effects))
                .build()
        }
        val pictures = EditedMediaItemSequence.Builder(items).build()
        val sound = EditedMediaItemSequence.Builder(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(audio))).build()).build()
        val composition = Composition.Builder(pictures, sound).build()
        var reported = false
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (!reported) { reported = true; done(null) }
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    AppLog.w("studio", "Clip Studio export failed: ${exportException.errorCodeName} ${exportException.message}")
                    if (!reported) { reported = true; done(exportException.errorCodeName) }
                }
            })
            .build()
        transformer.start(composition, out.absolutePath)
        // how far it is, every quarter second, until it's done
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val holder = ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                if (reported) return
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress)
                handler.postDelayed(this, 250)
            }
        })
        return transformer
    }

    /** the title in white on a dark band, near the bottom of the frame */
    private fun titleOverlay(title: String, shape: Shape): TextOverlay {
        val text = SpannableString(" $title ")
        val size = if (shape == Shape.WIDE) 56 else 64
        text.setSpan(AbsoluteSizeSpan(size), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(ForegroundColorSpan(Color.WHITE), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(BackgroundColorSpan(Color.argb(150, 0, 0, 0)), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return TextOverlay.createStaticTextOverlay(text, StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.72f).build())
    }

    /** Puts [file] in Movies › OBS Director; returns its uri, or null if it couldn't. */
    fun saveToMovies(context: Context, file: File, name: String): Uri? = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/OBS Director")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        resolver.openOutputStream(uri)?.use { o -> file.inputStream().use { it.copyTo(o) } } ?: return null
        values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        uri
    }.getOrNull()
}
