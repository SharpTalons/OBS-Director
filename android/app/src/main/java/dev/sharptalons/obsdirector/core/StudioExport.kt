package dev.sharptalons.obsdirector.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings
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
 * shown for its own length, with an optional slow zoom, dissolves or fades between them and the
 * title on the first photo, as an H.264/AAC MP4 in the size and bit rate of the chosen preset.
 * Made on the phone with Media3 Transformer, then saved in Movies › OBS Director. The real video
 * from the OBS recording is made on the PC instead.
 */
@OptIn(UnstableApi::class)
object StudioExport {
    /** where the video is going: its size, and its bit rate when that matters (0: the phone's choice) */
    enum class Preset(val label: String, val hint: String, val w: Int, val h: Int, val bitrate: Int) {
        REEL("Reel", "Upright 1080 × 1920, for Reels, Stories and Shorts.", 1080, 1920, 0),
        SQUARE("Square", "1080 × 1080, for feeds.", 1080, 1080, 0),
        YOUTUBE("YouTube", "Wide 1920 × 1080, for YouTube and screens.", 1920, 1080, 0),
        WHATSAPP("WhatsApp", "Upright 720 × 1280 at a low bit rate: a small file that sends quickly.", 720, 1280, 1_500_000),
        ARCHIVE("4K archive", "Wide 3840 × 2160 at a high bit rate, to keep. Phones that can't make 4K make the largest they can.", 3840, 2160, 40_000_000);
        val wide: Boolean get() = w > h
    }

    /** what happens between one photo and the next */
    enum class Between(val label: String) { DISSOLVE("Dissolve"), FADE("Fade"), CUT("Cut") }

    data class Options(
        val photos: List<Uri>,
        /** how long each photo shows; they add up to the sound's length */
        val durationsMs: List<Long>,
        val preset: Preset = Preset.REEL,
        /** fill the frame (cropping the photo) or show all of it (bars) */
        val fill: Boolean = true,
        val zoom: Boolean = true,
        val between: Between = Between.DISSOLVE,
        val title: String = "",
    )

    /** the shortest a photo may show */
    const val MIN_PHOTO_MS = 500L

    /** each photo's length for [soundMs] of sound, shared by [weights]; they add up to [soundMs] exactly */
    fun durations(soundMs: Long, weights: List<Float>): List<Long> {
        if (weights.isEmpty()) return emptyList()
        val total = weights.sum().takeIf { it > 0f } ?: weights.size.toFloat()
        val each = weights.map { maxOf(MIN_PHOTO_MS, (soundMs * (it / total)).toLong()) }.toMutableList()
        each[each.lastIndex] = maxOf(MIN_PHOTO_MS, soundMs - each.dropLast(1).sum())
        return each
    }

    /**
     * Makes the video from [audio] ([soundMs] long) into [out]. Call on the main thread; [progress]
     * gets 0..100, [done] the result once (null when it worked, else what went wrong).
     * Returns the running Transformer, to cancel.
     */
    fun start(context: Context, o: Options, audio: File, soundMs: Long, out: File, progress: (Int) -> Unit, done: (String?) -> Unit): Transformer {
        val last = o.photos.lastIndex
        val items = o.photos.mapIndexed { i, uri ->
            val ms = o.durationsMs.getOrElse(i) { soundMs / o.photos.size.coerceAtLeast(1) }
            val lenUs = ms * 1000
            // each photo's own clock: its first frame is 0 (Media3 may count from the start of the video)
            val clock = LocalClock()
            val effects = ArrayList<Effect>()
            effects += Presentation.createForWidthAndHeight(o.preset.w, o.preset.h,
                if (o.fill) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT)
            // a slow push in, a little over each photo
            if (o.zoom) effects += MatrixTransformation { t ->
                val f = (clock.at(t).toFloat() / lenUs).coerceIn(0f, 1f)
                Matrix().apply { val s = 1f + 0.08f * f; postScale(s, s) }
            }
            // from and to black: at every photo for Fade, at the very start and end otherwise
            val edgeUs = minOf(400_000L, lenUs / 4)
            val fadeIn = o.between == Between.FADE || i == 0
            val fadeOut = o.between == Between.FADE || i == last
            if (o.between != Between.CUT || i == 0 || i == last) effects += RgbMatrix { t, _ ->
                val local = clock.at(t)
                var k = 1f
                if (fadeIn) k = minOf(k, local.toFloat() / edgeUs)
                if (fadeOut) k = minOf(k, (lenUs - local).toFloat() / edgeUs)
                k = k.coerceIn(0f, 1f)
                floatArrayOf(k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, k, 0f, 0f, 0f, 0f, 1f)
            }
            // a dissolve: the next photo shows through, more and more, over this one's last moments
            val overlays = ArrayList<TextureOverlay>()
            if (o.between == Between.DISSOLVE && i < last) {
                val nextMs = o.durationsMs.getOrElse(i + 1) { ms }
                val crossUs = minOf(700_000L, lenUs / 3, nextMs * 1000 / 3)
                overlays += NextPhoto(context, o.photos[i + 1], o.preset.w, o.preset.h, o.fill, clock, lenUs, crossUs)
            }
            if (i == 0 && o.title.isNotBlank()) overlays += titleOverlay(o.title.trim(), o.preset)
            if (overlays.isNotEmpty()) effects += OverlayEffect(overlays)
            EditedMediaItem.Builder(MediaItem.Builder().setUri(uri).setImageDurationMs(ms).build())
                .setFrameRate(30)
                .setEffects(Effects(emptyList(), effects))
                .build()
        }
        val pictures = EditedMediaItemSequence.Builder(items).build()
        val sound = EditedMediaItemSequence.Builder(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(audio))).build()).build()
        val composition = Composition.Builder(pictures, sound).build()
        var reported = false
        val builder = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
        if (o.preset.bitrate > 0) builder.setEncoderFactory(DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(o.preset.bitrate).build())
            .setEnableFallback(true)
            .build())
        val transformer = builder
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

    /** a photo's own time: the first frame it sees is its 0 */
    private class LocalClock {
        @Volatile private var first = Long.MAX_VALUE
        fun at(t: Long): Long { if (t < first) first = t; return t - first }
    }

    /**
     * The next photo, laid over this one with its opacity rising from 0 to 1 over the last
     * [crossUs]: the cross-dissolve. It is drawn the size of the video, filled or fitted like
     * the photos themselves, so the next photo starts exactly as it ended.
     */
    private class NextPhoto(
        private val context: Context, private val uri: Uri, private val w: Int, private val h: Int,
        private val fill: Boolean, private val clock: LocalClock, private val lenUs: Long, private val crossUs: Long,
    ) : BitmapOverlay() {
        private var bitmap: Bitmap? = null

        override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap ?: frame().also { bitmap = it }

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            val local = clock.at(presentationTimeUs)
            val a = ((local - (lenUs - crossUs)).toFloat() / crossUs).coerceIn(0f, 1f)
            return StaticOverlaySettings.Builder().setAlphaScale(a).build()
        }

        private fun frame(): Bitmap {
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.BLACK)
            val photo = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    // no bigger than needed for the frame
                    val s = maxOf(w.toFloat() / info.size.width, h.toFloat() / info.size.height)
                    if (s < 1f) d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull() ?: return out
            val s = if (fill) maxOf(w.toFloat() / photo.width, h.toFloat() / photo.height) else minOf(w.toFloat() / photo.width, h.toFloat() / photo.height)
            val dw = photo.width * s; val dh = photo.height * s
            canvas.drawBitmap(photo, null, RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            photo.recycle()
            return out
        }

        override fun release() {
            super.release()
            bitmap = null
        }
    }

    /** the title in white on a dark band, near the bottom of the frame */
    private fun titleOverlay(title: String, preset: Preset): TextOverlay {
        val text = SpannableString(" $title ")
        // the same share of the frame whatever its size
        val size = ((if (preset.wide) 56 else 64) * minOf(preset.w, preset.h) / 1080f).toInt()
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
