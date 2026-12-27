package dev.sharptalons.obsdirector.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finds the people in a video, on the phone: MediaPipe's object detector with the EfficientDet-Lite0
 * model that comes in the app. Nothing is sent anywhere (the manifest takes away the way the library
 * would report its own use). About five looks a second, kept on disk so a file is done once.
 */
object SubjectFinder {
    private const val MODEL = "efficientdet_lite0_int8.tflite"
    const val EVERY_MS = 200L
    const val LONG_SIDE = 640
    private const val MIN_SCORE = 0.35f
    private const val MAX_FOUND = 8

    /** False where the detector's native code can't be loaded; the rest of the app is unaffected. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("mediapipe_tasks_jni") }.isSuccess }

    private val one = Mutex()

    /**
     * Everyone seen in [source] (a file path or content address). Picks up where an earlier run stopped;
     * cancel the caller to stop. [progress] gets 0..1. Throws if the video or the detector can't be opened.
     */
    suspend fun find(context: Context, source: String, progress: (Float) -> Unit = {}): List<Look> = one.withLock {
        withContext(Dispatchers.Default) {
            val uri = if (source.startsWith("/")) Uri.fromFile(File(source)) else Uri.parse(source)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                val track = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
                } ?: error("No picture in this video")
                extractor.selectTrack(track)
                val format = extractor.getTrackFormat(track)
                val lengthMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
                val bytes = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
                val kept = Kept(File(context.filesDir, "subjects/${key(source, bytes, lengthMs)}.looks"))
                val looks = kept.read()
                if (!kept.done) {
                    check(available) { "Subject tracking can't run on this phone" }
                    detector(context).use { d ->
                        decode(extractor, format, looks.lastOrNull()?.t) { t, picture ->
                            coroutineContext.ensureActive()
                            val look = Look(t, people(d, picture))
                            kept.add(look)
                            looks += look
                            if (lengthMs > 0) progress((t.toFloat() / lengthMs).coerceIn(0f, 1f))
                        }
                    }
                    kept.finish()
                }
                progress(1f)
                looks
            } finally {
                extractor.release()
            }
        }
    }

    internal fun key(source: String, bytes: Long, lengthMs: Long): String =
        MessageDigest.getInstance("SHA-1").digest("v1|$source|$bytes|$lengthMs".toByteArray())
            .joinToString("") { "%02x".format(it) }

    /** A file's looks on disk, a line each, added to as they are made. */
    internal class Kept(private val file: File) {
        var done = false
            private set

        fun read(): MutableList<Look> {
            val out = ArrayList<Look>()
            if (!file.exists()) return out
            val text = file.readText()
            // a line cut short by the app closing is dropped
            val whole = text.substring(0, text.lastIndexOf('\n') + 1)
            var good = 0
            for (line in whole.split('\n').dropLast(1)) {
                if (line == "done") { done = true; break }
                val look = parse(line) ?: break
                out += look
                good += line.length + 1
            }
            if (!done && good != text.length) file.writeText(text.substring(0, good))
            return out
        }

        private fun parse(line: String): Look? = runCatching {
            val parts = line.split(';')
            Look(parts[0].toLong(), parts.drop(1).map { p ->
                val n = p.split(',').map { it.toDouble() }
                Box(n[0], n[1], n[2], n[3], n[4])
            })
        }.getOrNull()

        fun add(l: Look) {
            file.parentFile?.mkdirs()
            file.appendText(l.t.toString() + l.boxes.joinToString("") { ";${it.x},${it.y},${it.w},${it.h},${it.score}" } + "\n")
        }

        fun finish() {
            file.parentFile?.mkdirs()
            file.appendText("done\n")
            done = true
        }
    }

    // --- the detector ---

    private fun detector(context: Context): ObjectDetector = ObjectDetector.createFromOptions(
        context,
        ObjectDetector.ObjectDetectorOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
            .setRunningMode(RunningMode.IMAGE)
            .setCategoryAllowlist(listOf("person"))
            .setScoreThreshold(MIN_SCORE)
            .setMaxResults(MAX_FOUND)
            .build(),
    )

    /** The people in one part of [picture], in pixels of the whole. */
    private fun look(d: ObjectDetector, picture: Bitmap, left: Int, top: Int, w: Int, h: Int): List<Box> {
        val part = if (w == picture.width && h == picture.height) picture else Bitmap.createBitmap(picture, left, top, w, h)
        val image = BitmapImageBuilder(part).build()
        return try {
            d.detect(image).detections().map {
                val b = it.boundingBox()
                Box(left + b.left.toDouble(), top + b.top.toDouble(), b.width().toDouble(), b.height().toDouble(),
                    it.categories().first().score().toDouble())
            }
        } finally {
            image.close()
        }
    }

    private fun people(d: ObjectDetector, picture: Bitmap): List<Box> {
        val w = picture.width
        val h = picture.height
        val found = ArrayList(look(d, picture, 0, 0, w, h))
        // someone filling much of the frame needs no closer look; a small figure far off does
        if (found.none { it.h >= 0.5 * h && it.score >= 0.5 }) {
            for (t in tiles(w, h)) found += look(d, picture, t[0], t[1], t[2], t[3]).filter { !cutByTile(it, t, w, h) }
        }
        return merge(found).map { b ->
            val x = (b.x / w).coerceIn(0.0, 1.0)
            val y = (b.y / h).coerceIn(0.0, 1.0)
            Box(x, y, (b.w / w).coerceIn(0.0, 1.0 - x), (b.h / h).coerceIn(0.0, 1.0 - y), b.score)
        }
    }

    /** Two squares (left, top, width, height) at the ends of a long picture: a small person is twice as big in them. */
    internal fun tiles(w: Int, h: Int): List<IntArray> {
        val side = min(w, h)
        if (max(w, h) < side * 1.3) return emptyList()
        return if (w > h) listOf(intArrayOf(0, 0, side, side), intArrayOf(w - side, 0, side, side))
        else listOf(intArrayOf(0, 0, side, side), intArrayOf(0, h - side, side, side))
    }

    /** A box ending at a tile's inner edge is part of someone; the other looks have them whole. */
    internal fun cutByTile(b: Box, tile: IntArray, w: Int, h: Int): Boolean {
        val (left, top, tw, th) = tile
        return (left > 0 && b.x <= left + 2) || (left + tw < w && b.x + b.w >= left + tw - 2) ||
            (top > 0 && b.y <= top + 2) || (top + th < h && b.y + b.h >= top + th - 2)
    }

    /** One box a person, the surest first. */
    internal fun merge(found: List<Box>): List<Box> {
        val out = ArrayList<Box>()
        for (b in found.sortedByDescending { it.score }) {
            val same = out.any { a ->
                val iw = min(a.x + a.w, b.x + b.w) - max(a.x, b.x)
                val ih = min(a.y + a.h, b.y + b.h) - max(a.y, b.y)
                if (iw <= 0 || ih <= 0) false else {
                    val both = iw * ih
                    both / (a.w * a.h + b.w * b.h - both) > 0.5 ||
                        (both / min(a.w * a.h, b.w * b.h) > 0.8 && max(a.h, b.h) < 1.3 * min(a.h, b.h))
                }
            }
            if (!same) out += b
        }
        return out
    }

    // --- the frames ---

    /**
     * Plays the video through the phone's decoder as fast as it goes and hands over a small picture
     * every [EVERY_MS], from just after [after]. Much quicker than asking for single frames, each of
     * which decodes again from the last key frame.
     */
    private inline fun decode(extractor: MediaExtractor, format: MediaFormat, after: Long?, give: (Long, Bitmap) -> Unit) {
        var due = if (after == null) 0L else (after / EVERY_MS + 1) * EVERY_MS
        if (after != null) extractor.seekTo(due * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val turn = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        var picture: Bitmap? = null
        var pixels = IntArray(0)
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var fed = false
            var quiet = 0
            while (true) {
                if (!fed) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o < 0) {
                    // a decoder that never says it has finished mustn't hold the app for ever
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER) check(++quiet < 1000) { "The video stopped decoding" }
                    continue
                }
                quiet = 0
                val t = info.presentationTimeUs / 1000
                var got: Bitmap? = null
                if (info.size > 0 && t >= due) {
                    codec.getOutputImage(o)?.use { image ->
                        val crop = image.cropRect
                        val scale = min(1.0, LONG_SIDE.toDouble() / max(crop.width(), crop.height()))
                        val sw = max(1, (crop.width() * scale).roundToInt())
                        val sh = max(1, (crop.height() * scale).roundToInt())
                        val side = turn % 180 != 0
                        val w = if (side) sh else sw
                        val h = if (side) sw else sh
                        val bmp = picture?.takeIf { it.width == w && it.height == h }
                            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { picture = it }
                        if (pixels.size != w * h) pixels = IntArray(w * h)
                        toRgb(image, sw, sh, turn, pixels)
                        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
                        got = bmp
                    }
                }
                val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                codec.releaseOutputBuffer(o, false)
                got?.let {
                    give(t, it)
                    due = (t / EVERY_MS + 1) * EVERY_MS
                }
                if (end) break
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            picture?.recycle()
        }
    }

    /** The decoder's YUV picture, shrunk to [sw]x[sh] and turned upright, as ARGB. */
    private fun toRgb(image: Image, sw: Int, sh: Int, turn: Int, out: IntArray) {
        val crop = image.cropRect
        val (yp, up, vp) = image.planes
        val y = yp.buffer
        val u = up.buffer
        val v = vp.buffer
        // ten-bit pictures keep the useful eight bits in each value's second byte
        val high = if (image.format == ImageFormat.YCBCR_P010) 1 else 0
        for (row in 0 until sh) {
            val iy = crop.top + ((row + 0.5) * crop.height() / sh).toInt()
            for (col in 0 until sw) {
                val ix = crop.left + ((col + 0.5) * crop.width() / sw).toInt()
                val luma = (y.get(iy * yp.rowStride + ix * yp.pixelStride + high).toInt() and 255) - 16
                val cu = (u.get((iy / 2) * up.rowStride + (ix / 2) * up.pixelStride + high).toInt() and 255) - 128
                val cv = (v.get((iy / 2) * vp.rowStride + (ix / 2) * vp.pixelStride + high).toInt() and 255) - 128
                val c = 298 * luma + 128
                val r = ((c + 409 * cv) shr 8).coerceIn(0, 255)
                val g = ((c - 100 * cu - 208 * cv) shr 8).coerceIn(0, 255)
                val b = ((c + 516 * cu) shr 8).coerceIn(0, 255)
                val at = when (turn) {
                    90 -> col * sh + (sh - 1 - row)
                    180 -> (sh - 1 - row) * sw + (sw - 1 - col)
                    270 -> (sw - 1 - col) * sh + row
                    else -> row * sw + col
                }
                out[at] = (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }
}

/**
 * Cuts each frame to the canvas shape where the subject is: put it before the Presentation that sizes
 * the frame. [sourceMs] turns a frame's time (µs) into the time in the video [path] was made from.
 */
@UnstableApi
class SubjectCrop(private val path: SubjectTrack.Path, private val sourceMs: (Long) -> Long) : MatrixTransformation {
    override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(
        max(2, (inputWidth * path.cropW / 2).roundToInt() * 2),
        max(2, (inputHeight * path.cropH / 2).roundToInt() * 2),
    )

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val t = sourceMs(presentationTimeUs)
        val (dx, dy, sx, sy) = SubjectTrack.frameTransform(path.cropW, path.cropH, path.x(t), path.y(t))
        return Matrix().apply {
            setTranslate(dx.toFloat(), dy.toFloat())
            postScale(sx.toFloat(), sy.toFloat())
        }
    }
}

private operator fun DoubleArray.component4() = this[3]
private operator fun IntArray.component4() = this[3]
