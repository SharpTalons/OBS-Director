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
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
 * Clip Studio's export: the clip's own sound (cut-outs left out), a song under it or instead of it,
 * or both, over the chosen photos, each shown for its own length, with an optional slow zoom,
 * dissolves or fades between them and the title on the first photo, as an H.264/AAC MP4 in the
 * chosen shape, full quality or small enough for WhatsApp.
 * Made on the phone with Media3 Transformer, then saved in OBS Director › Clip Studio. The real video
 * from the OBS recording is made on the PC instead.
 */
@OptIn(UnstableApi::class)
object StudioExport {
    /** the video's shape */
    enum class Shape(val label: String, val hint: String, private val full: Size, private val small: Size) {
        TALL("9:16", "Upright, for Status, Reels, Stories and Shorts.", Size(1080, 1920, 8_000_000), Size(720, 1280, 1_500_000)),
        SQUARE("1:1", "Square, for feeds.", Size(1080, 1080, 6_000_000), Size(720, 720, 1_100_000)),
        WIDE("16:9", "Wide, for YouTube and screens.", Size(1920, 1080, 8_000_000), Size(1280, 720, 1_500_000)),
        CLASSIC("4:3", "Classic, for slides and older screens.", Size(1440, 1080, 7_000_000), Size(960, 720, 1_300_000));
        /** the size and bit rate: full quality, or small enough to send on WhatsApp */
        fun size(whatsApp: Boolean): Size = if (whatsApp) small else full
        val wide: Boolean get() = this == WIDE || this == CLASSIC
        /** width over height */
        val ratio: Float get() = full.w.toFloat() / full.h
    }

    data class Size(val w: Int, val h: Int, val bitrate: Int)

    /** what happens between one photo and the next */
    enum class Between(val label: String) { DISSOLVE("Dissolve"), FADE("Fade"), CUT("Cut") }

    /** a song from the phone, under the clip's sound or instead of it */
    data class Music(
        /** the song's file, as a uri */
        val uri: String,
        val name: String,
        /** how long the song is */
        val lengthMs: Long,
        /** where in the song the video starts */
        val startMs: Long = 0,
        /** true: the song only, without the clip's sound */
        val only: Boolean = false,
        /** 0..1 */
        val volume: Float = 0.3f,
        /** lower the song while someone speaks */
        val duck: Boolean = true,
        val fade: Boolean = true,
    )

    /** words on the video from [fromMs] to [toMs] (ms into the video) */
    data class Words(val text: String, val fromMs: Long, val toMs: Long)

    data class Options(
        val photos: List<Uri>,
        /** how long each photo shows; they add up to the sound's length */
        val durationsMs: List<Long>,
        val shape: Shape = Shape.TALL,
        val whatsApp: Boolean = false,
        /** fill the frame (cropping the photo) or show all of it (bars) */
        val fill: Boolean = true,
        val zoom: Boolean = true,
        val between: Between = Between.DISSOLVE,
        val title: String = "",
        val music: Music? = null,
        /** how much louder or quieter the song is in every 10 ms of the video, for [Music.duck]; empty: no change */
        val duck: FloatArray = FloatArray(0),
        /** words over the video, each for its own time */
        val words: List<Words> = emptyList(),
        /** the thumbnail: shown for the first moment, so players and chats show it as the cover */
        val cover: Uri? = null,
    )

    /** about how big the video will be, in bytes */
    fun estimateBytes(lengthMs: Long, shape: Shape, whatsApp: Boolean): Long =
        (shape.size(whatsApp).bitrate + 128_000L) * lengthMs / 8000

    /** "12 MB" */
    fun sizeLabel(bytes: Long): String = if (bytes < 1_000_000) "under 1 MB" else "${(bytes + 500_000) / 1_000_000} MB"

    /** [name] as a file name: no characters a phone or PC won't take, not too long, never empty */
    fun fileName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trimEnd('.').take(100).trim()
            .ifEmpty { "Clip Studio video" }

    /** the gain of the song for speech in [peaks] (one per 10 ms, 0..1): [DUCKED] where someone speaks, 1 where not, eased between */
    fun duckCurve(peaks: FloatArray): FloatArray {
        if (peaks.isEmpty()) return peaks
        val sorted = peaks.sorted()
        val loud = sorted[((sorted.size - 1) * 0.95).toInt()]
        val threshold = maxOf(0.03f, loud * 0.2f)
        // speaking: anything over the threshold within 0.3 s either side, so the song stays down between words
        val hold = 30
        val speaking = BooleanArray(peaks.size)
        var last = -1_000_000
        for (i in peaks.indices) { if (peaks[i] >= threshold) last = i; if (i - last <= hold) speaking[i] = true }
        last = 1_000_000
        for (i in peaks.indices.reversed()) { if (peaks[i] >= threshold) last = i; if (last - i <= hold) speaking[i] = true }
        // down over 0.15 s, back up over 0.6 s
        val down = (1f - DUCKED) / 15f; val up = (1f - DUCKED) / 60f
        val out = FloatArray(peaks.size)
        var g = if (speaking[0]) DUCKED else 1f
        for (i in peaks.indices) {
            g = if (speaking[i]) maxOf(DUCKED, g - down) else minOf(1f, g + up)
            out[i] = g
        }
        return out
    }

    /** how loud the song is while someone speaks, against the rest */
    const val DUCKED = 0.3f

    /** the song's gain at [tMs] of a video [lengthMs] long: its volume, faded in and out, lowered for speech */
    fun musicGain(m: Music, duck: FloatArray, tMs: Long, lengthMs: Long): Float {
        var g = m.volume
        if (m.fade) {
            val end = minOf(lengthMs, m.lengthMs - m.startMs)
            val edge = minOf(1500L, end / 4).coerceAtLeast(1)
            g *= minOf(1f, tMs.toFloat() / edge, (end - tMs).toFloat() / edge).coerceIn(0f, 1f)
        }
        if (m.duck && !m.only && duck.isNotEmpty()) g *= duck[(tMs / 10).toInt().coerceIn(0, duck.lastIndex)]
        return g
    }

    /** the moment of [c] (its own time) that is [keptMs] into what it keeps, its cut-outs left out */
    fun keptToTime(c: Clip, keptMs: Long): Long {
        var t = c.startMs; var left = keptMs.coerceAtLeast(0)
        for (k in c.cleanSkips()) {
            if (t + left < k.fromMs) return t + left
            left -= (k.fromMs - t).coerceAtLeast(0); t = maxOf(t, k.toMs)
        }
        return minOf(c.endMs - 1, t + left).coerceAtLeast(c.startMs)
    }

    /** [n] moments spread evenly over [fromKept]..[toKept] of what [c] keeps */
    fun moments(c: Clip, fromKept: Long, toKept: Long, n: Int): List<Long> =
        if (n <= 0 || toKept <= fromKept) emptyList() else (0 until n).map { keptToTime(c, fromKept + ((toKept - fromKept) * (it + 0.5) / n).toLong()) }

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
     * Makes the video from [soundMs] of [audio], from [soundFromMs] on, into [out]. Call on the main thread; [progress]
     * gets 0..100, [done] the result once (null when it worked, else what went wrong).
     * Returns the running Transformer, to cancel.
     */
    fun start(context: Context, o: Options, audio: File, soundFromMs: Long, soundMs: Long, out: File, progress: (Int) -> Unit, done: (String?) -> Unit): Transformer {
        val last = o.photos.lastIndex
        val size = o.shape.size(o.whatsApp)
        val items = o.photos.mapIndexed { i, uri ->
            val ms = o.durationsMs.getOrElse(i) { soundMs / o.photos.size.coerceAtLeast(1) }
            val lenUs = ms * 1000
            // each photo's own clock: its first frame is 0 (Media3 may count from the start of the video)
            val clock = LocalClock()
            val effects = ArrayList<Effect>()
            effects += Presentation.createForWidthAndHeight(size.w, size.h,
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
                overlays += NextPhoto(context, o.photos[i + 1], size.w, size.h, o.fill, clock, lenUs, crossUs)
            }
            if (i == 0 && o.title.isNotBlank()) overlays += titleOverlay(o.title.trim(), o.shape, size)
            // the words whose time falls in this photo's, each showing only for its own time
            val startMs = o.durationsMs.take(i).sum()
            for (wd in o.words) if (wd.text.isNotBlank() && wd.toMs > startMs && wd.fromMs < startMs + ms)
                overlays += TimedWords(wordsText(wd.text.trim(), o.shape, size), clock, (wd.fromMs - startMs) * 1000, (wd.toMs - startMs) * 1000)
            // the thumbnail, for the first tenth of a second of the video
            if (i == 0 && o.cover != null) overlays += Still(context, o.cover, size.w, size.h, o.fill, clock, 100_000L)
            if (overlays.isNotEmpty()) effects += OverlayEffect(overlays)
            EditedMediaItem.Builder(MediaItem.Builder().setUri(uri).setImageDurationMs(ms).build())
                .setFrameRate(30)
                .setEffects(Effects(emptyList(), effects))
                .build()
        }
        val sequences = ArrayList<EditedMediaItemSequence>()
        sequences += EditedMediaItemSequence.Builder(items).build()
        val m = o.music
        if (m == null || !m.only) {
            val clip = MediaItem.Builder().setUri(Uri.fromFile(audio)).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(soundFromMs).setEndPositionMs(soundFromMs + soundMs).build()).build()
            sequences += EditedMediaItemSequence.Builder(EditedMediaItem.Builder(clip).build()).build()
        }
        if (m != null) {
            // the stretch of the song under the video, its loudness changing as it goes
            val end = minOf(m.lengthMs, m.startMs + soundMs)
            if (end > m.startMs) {
                val song = MediaItem.Builder().setUri(Uri.parse(m.uri)).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(m.startMs).setEndPositionMs(end).build()).build()
                val duck = o.duck
                sequences += EditedMediaItemSequence.Builder(EditedMediaItem.Builder(song)
                    .setRemoveVideo(true)
                    .setEffects(Effects(listOf(Gain { t -> musicGain(m, duck, t, soundMs) }), emptyList()))
                    .build()).build()
            }
        }
        val composition = Composition.Builder(sequences).build()
        var reported = false
        val builder = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
        builder.setEncoderFactory(DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(size.bitrate).build())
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

    /**
     * The song's loudness as it plays: [gainAt] for each moment (ms from the start of the stretch
     * used), worked out every 10 ms. 16-bit or float sound, any number of channels.
     */
    private class Gain(private val gainAt: (Long) -> Float) : BaseAudioProcessor() {
        private var frames = 0L

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
                throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
            return inputAudioFormat
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val f = inputAudioFormat
            val float = f.encoding == C.ENCODING_PCM_FLOAT
            val frameBytes = (if (float) 4 else 2) * f.channelCount
            val n = inputBuffer.remaining() / frameBytes
            if (n == 0) return
            val input = inputBuffer.order(ByteOrder.nativeOrder())
            val out = replaceOutputBuffer(n * frameBytes)
            val block = (f.sampleRate / 100).coerceAtLeast(1)
            var g = 1f
            for (k in 0 until n) {
                if (k == 0 || frames % block == 0L) g = gainAt(frames * 1000 / f.sampleRate)
                for (ch in 0 until f.channelCount) {
                    if (float) out.putFloat(input.float * g)
                    else out.putShort((input.short * g).toInt().coerceIn(-32768, 32767).toShort())
                }
                frames++
            }
            out.flip()
        }

        override fun onFlush() { frames = 0 }
        override fun onReset() { frames = 0 }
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
            val out = androidx.core.graphics.createBitmap(w, h)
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

    /** words that show between [fromUs] and [toUs] of this photo's own time */
    private class TimedWords(private val text: SpannableString, private val clock: LocalClock, private val fromUs: Long, private val toUs: Long) : TextOverlay() {
        private val on = StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.72f).build()
        private val off = StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.72f).setAlphaScale(0f).build()
        override fun getText(presentationTimeUs: Long): SpannableString = text
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            val local = clock.at(presentationTimeUs)
            return if (local in fromUs until toUs) on else off
        }
    }

    /** a picture laid over the first [forUs] of a photo: the thumbnail */
    private class Still(private val context: Context, private val uri: Uri, private val w: Int, private val h: Int,
                        private val fill: Boolean, private val clock: LocalClock, private val forUs: Long) : BitmapOverlay() {
        private var bitmap: Bitmap? = null
        override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap ?: frameOf(context, uri, w, h, fill).also { bitmap = it }
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
            StaticOverlaySettings.Builder().setAlphaScale(if (clock.at(presentationTimeUs) < forUs) 1f else 0f).build()
        override fun release() { super.release(); bitmap = null }
    }

    /** [uri] drawn the size of the video, filled or fitted, on black */
    private fun frameOf(context: Context, uri: Uri, w: Int, h: Int, fill: Boolean): Bitmap {
        val out = androidx.core.graphics.createBitmap(w, h)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val photo = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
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

    /** words in white on a dark band, as the title */
    private fun wordsText(words: String, shape: Shape, size: Size): SpannableString {
        val text = SpannableString(" $words ")
        val px = ((if (shape.wide) 56 else 64) * minOf(size.w, size.h) / 1080f).toInt()
        text.setSpan(AbsoluteSizeSpan(px), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(ForegroundColorSpan(Color.WHITE), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(BackgroundColorSpan(Color.argb(150, 0, 0, 0)), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }

    /** the title in white on a dark band, near the bottom of the frame */
    private fun titleOverlay(title: String, shape: Shape, size: Size): TextOverlay {
        val text = SpannableString(" $title ")
        // the same share of the frame whatever its size
        val px = ((if (shape.wide) 56 else 64) * minOf(size.w, size.h) / 1080f).toInt()
        text.setSpan(AbsoluteSizeSpan(px), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(ForegroundColorSpan(Color.WHITE), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(BackgroundColorSpan(Color.argb(150, 0, 0, 0)), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(StyleSpan(android.graphics.Typeface.BOLD), 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return TextOverlay.createStaticTextOverlay(text, StaticOverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.72f).build())
    }

    /** the name [name] (".mp4" added) would get in Movies › OBS Director: itself, or with (2), (3)… if that is taken */
    fun freeName(context: Context, name: String): String {
        val base = fileName(name)
        val taken = HashSet<String>()
        runCatching {
            context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Video.Media.DISPLAY_NAME),
                "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?", arrayOf("Movies/OBS Director%"), null)?.use { c ->
                while (c.moveToNext()) c.getString(0)?.let { taken += it.lowercase() }
            }
        }
        return untaken(base, taken)
    }

    /** [base], or [base] (2), (3)… whichever isn't in [taken] (lower case, with ".mp4") */
    fun untaken(base: String, taken: Set<String>): String {
        if ("$base.mp4".lowercase() !in taken) return base
        var n = 2
        while ("$base ($n).mp4".lowercase() in taken) n++
        return "$base ($n)"
    }

    /** Puts [file] in OBS Director › Clip Studio as [name].mp4; returns its uri, or null if it couldn't. */
    fun saveToMovies(context: Context, file: File, name: String): Uri? =
        SavedFiles.save(context, file, SavedFiles.STUDIO, "$name.mp4", "video/mp4")
}
