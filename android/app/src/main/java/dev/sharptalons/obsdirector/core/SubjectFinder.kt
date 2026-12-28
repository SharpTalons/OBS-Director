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
import com.google.mediapipe.tasks.components.containers.Detection
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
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
 * model that comes in the app, and its small face detector for someone very near. Nothing is sent anywhere (the manifest
 * takes away the way the library would report its own use). About ten looks a second (five on a phone that can't keep up
 * with that), kept on disk so a stretch of a file is done once. [SubjectLooker] says what of each picture the detectors see.
 */
object SubjectFinder {
    private const val MODEL = "efficientdet_lite0_int8.tflite"
    private const val FACES = "blaze_face_short_range.tflite"
    /** how far apart looks are at most; [QUICK_MS] apart where the phone keeps up */
    const val EVERY_MS = 200L
    private const val QUICK_MS = 100L
    const val LONG_SIDE = 640
    /** finds this weak only go on with somebody already followed ([SubjectTrack.START_SCORE] starts someone) */
    internal const val MIN_SCORE = 0.12f
    internal const val MAX_FOUND = 25

    /** False where the detector's native code can't be loaded; the rest of the app is unaffected. */
    val available: Boolean by lazy { runCatching { System.loadLibrary("mediapipe_tasks_jni") }.isSuccess }

    private val one = Mutex()

    /** What is known of a file: the looks made, and the stretches (ms) they cover. */
    data class Found(val looks: List<Look>, val covered: List<LongRange>)

    /** What is kept of [source] already, without looking. Never waits for a finding under way, and never rewrites. */
    suspend fun kept(context: Context, source: String): Found = withContext(Dispatchers.IO) {
        runCatching { open(context, source, repair = false).let { (extractor, kept) -> extractor.release(); kept.found() } }
            .getOrDefault(Found(emptyList(), emptyList()))
    }

    /** What was looked through of the file at [from] counts for its copy at [to]. */
    suspend fun copyKept(context: Context, from: String, to: String) = one.withLock { withContext(Dispatchers.IO) {
        runCatching {
            val (a, old) = open(context, from); a.release()
            val (b, new) = open(context, to); b.release()
            if (new.found().looks.isEmpty()) { old.found().looks.forEach(new::add); old.covered.forEach { new.cover(it.first, it.last) } }
        }
        Unit
    } }

    private const val UNUSED_MS = 90L * 24 * 3600 * 1000
    private const val MOST_BYTES = 50L * 1024 * 1024

    /** Lets go of kept looks long unused, or beyond what may be kept; for the app's start. */
    suspend fun prune(context: Context) = one.withLock {
        withContext(Dispatchers.IO) { prune(File(context.filesDir, "subjects"), System.currentTimeMillis()) }
    }

    /** Deletes the files of [dir] not used for [unused] ms, then those least recently used until the rest are [most] bytes. */
    internal fun prune(dir: File, now: Long, unused: Long = UNUSED_MS, most: Long = MOST_BYTES) {
        var total = 0L
        for (f in dir.listFiles { f -> f.name.endsWith(".looks") }.orEmpty().sortedByDescending { it.lastModified() }) {
            if (now - f.lastModified() > unused) { f.delete(); continue }
            total += f.length()
            // (newest first: once over, everything older goes too)
            if (total > most) f.delete()
        }
    }

    private fun uriOf(source: String): Uri = if (source.startsWith("/")) Uri.fromFile(File(source)) else Uri.parse(source)

    private fun open(context: Context, source: String, repair: Boolean = true): Pair<MediaExtractor, Kept> {
        val uri = uriOf(source)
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
            kept.read(repair)
            return extractor to kept
        } catch (e: Throwable) {
            extractor.release()
            throw e
        }
    }

    /**
     * Everyone seen in the stretches [need] (ms) of [source] (a file path or content address). Only what isn't kept yet is
     * looked at; cancel the caller to stop, and the next call picks up where it stopped. [progress] gets 0..1 of what was left
     * to do, [partial] what is known every so often. Throws if the video or the detector can't be opened.
     */
    suspend fun find(context: Context, source: String, need: List<LongRange>, progress: (Float) -> Unit = {},
                     partial: (Found) -> Unit = {}): Found = look(context, source, need, null, progress, partial)

    /**
     * Looks through the stretches [need] again for the person chosen by [tap], so that they are followed closely there and
     * not only seen at the full looks. What is found is added to the looks kept; a stretch is done once for each person.
     */
    suspend fun again(context: Context, source: String, need: List<LongRange>, tap: FollowTap, progress: (Float) -> Unit = {},
                      partial: (Found) -> Unit = {}): Found = look(context, source, need, tap, progress, partial)

    private suspend fun look(context: Context, source: String, need: List<LongRange>, tap: FollowTap?, progress: (Float) -> Unit,
                             partial: (Found) -> Unit): Found = one.withLock {
        withContext(Dispatchers.Default) {
            val (extractor, kept) = open(context, source)
            try {
                // what they look like, from the look the tap was made on
                val person = tap?.let { kept.person(it) }
                val who = tap?.let { "${it.atMs},${it.x},${it.y}" }
                val todo = if (who != null && person == null) emptyList() else missing(need, if (who == null) kept.covered else kept.coveredFor(who))
                if (todo.isNotEmpty()) {
                    check(available) { "Subject tracking can't run on this phone" }
                    val all = todo.sumOf { it.last - it.first }.coerceAtLeast(1)
                    var doneMs = 0L
                    val format = extractor.getTrackFormat((0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true })
                    detector(context).use { d -> faces(context).use { f ->
                        // the time a look takes, evened out: whether the phone keeps up with the quick rate
                        var takes = 0.0
                        val apart = java.util.concurrent.atomic.AtomicLong(QUICK_MS)
                        for (stretch in todo) {
                            var bitmap: Bitmap? = null
                            var looker: SubjectLooker? = null
                            var told = stretch.first
                            var pixels = IntArray(0)
                            // the decoder works on the next pictures while the detector looks at this one
                            val pictures = Channel<Pair<Long, Bitmap>>(2, onUndeliveredElement = { it.second.recycle() })
                            val decoding = launch(Dispatchers.IO) {
                                runCatching {
                                    decode(extractor, format, stretch, apart::get) { t, small -> pictures.trySendBlocking(t to small.copy(Bitmap.Config.ARGB_8888, false)).getOrThrow() }
                                }.fold({ pictures.close() }, { pictures.close(it) })
                            }
                            try { for ((t, picture) in pictures) {
                                coroutineContext.ensureActive()
                                bitmap = picture
                                val l = looker ?: SubjectLooker(picture.width, picture.height, person, { part -> faceIn(f, bitmap!!, part) }) { part -> look(d, bitmap!!, part) }.also { looker = it }
                                try {
                                    val began = System.nanoTime()
                                    if (pixels.size != picture.width * picture.height) pixels = IntArray(picture.width * picture.height)
                                    picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
                                    val seen = l.look(t, thumb(picture), Picture(picture.width, picture.height, pixels))
                                    if (who == null) kept.add(seen) else kept.addTo(seen)
                                    takes = 0.95 * takes + 0.05 * (System.nanoTime() - began) / 1e6
                                    apart.set(if (takes > QUICK_MS) EVERY_MS else QUICK_MS)
                                } catch (e: Throwable) { picture.recycle(); throw e }
                                progress(((doneMs + t - stretch.first).toFloat() / all).coerceIn(0f, 1f))
                                if (t - told >= TELL_MS) { kept.cover(stretch.first, t, who); told = t; partial(kept.found()) }
                                picture.recycle()
                            } } finally {
                                // stopped or failed: the decoder is let go before the file is
                                pictures.cancel()
                                withContext(NonCancellable) { decoding.join() }
                            }
                            kept.cover(stretch.first, stretch.last, who)
                            doneMs += stretch.last - stretch.first
                            partial(kept.found())
                        }
                    } }
                }
                progress(1f)
                kept.found()
            } finally {
                extractor.release()
            }
        }
    }

    private const val TELL_MS = 3000L

    /** The stretches of [need] not in [covered]; slivers shorter than a look are nothing. */
    internal fun missing(need: List<LongRange>, covered: List<LongRange>): List<LongRange> {
        val out = ArrayList<LongRange>()
        for (n in joined(need)) {
            var at = n.first
            for (c in covered) {
                if (c.last <= at || c.first >= n.last) continue
                if (c.first - at >= EVERY_MS) out += at..c.first
                at = maxOf(at, c.last)
            }
            if (n.last - at >= EVERY_MS) out += at..n.last
        }
        return out
    }

    /** [ranges] in order, those that touch or nearly do made one. */
    internal fun joined(ranges: List<LongRange>): List<LongRange> {
        val out = ArrayList<LongRange>()
        for (r in ranges.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last + EVERY_MS) out[out.lastIndex] = last.first..maxOf(last.last, r.last) else out += r
        }
        return out
    }

    /** The picture as 32 x 18 grey values. */
    private fun thumb(picture: Bitmap): IntArray = IntArray(32 * 18) { i ->
        val p = picture.getPixel((i % 32 * 2 + 1) * picture.width / 64, (i / 32 * 2 + 1) * picture.height / 36)
        ((p shr 16 and 255) * 3 + (p shr 8 and 255) * 6 + (p and 255)) / 10
    }

    internal fun key(source: String, bytes: Long, lengthMs: Long): String =
        MessageDigest.getInstance("SHA-1").digest("v3|$source|$bytes|$lengthMs".toByteArray())
            .joinToString("") { "%02x".format(it) }

    /**
     * A file's looks on disk, a line each ([LookLines]), added to as they are made (a later line for a time takes the earlier
     * one's place), "c from to" for a stretch that is wholly looked at, and "p who from to" for one looked at again for a
     * chosen person.
     */
    internal class Kept(private val file: File) {
        private val looks = java.util.TreeMap<Long, Look>()
        var covered: List<LongRange> = emptyList()
            private set
        private val again = HashMap<String, List<LongRange>>()

        fun coveredFor(who: String): List<LongRange> = again[who].orEmpty()

        /** Reads the file, which counts as using it. [repair]: a line cut short is taken out of it too (only under the mutex). */
        fun read(repair: Boolean = true) {
            looks.clear(); covered = emptyList(); again.clear()
            if (!file.exists()) return
            file.setLastModified(System.currentTimeMillis())
            val text = file.readText()
            // a line cut short by the app closing is dropped
            val whole = text.substring(0, text.lastIndexOf('\n') + 1)
            val stretches = ArrayList<LongRange>()
            for (line in whole.split('\n')) {
                if (line.startsWith("c ")) line.split(' ').let { p -> runCatching { stretches += p[1].toLong()..p[2].toLong() } }
                else if (line.startsWith("p ")) line.split(' ').let { p -> runCatching { again[p[1]] = joined(coveredFor(p[1]) + listOf(p[2].toLong()..p[3].toLong())) } }
                else LookLines.read(line)?.let { looks[it.t] = it }
            }
            covered = joined(stretches)
            if (repair && whole.length != text.length) file.writeText(whole)
        }

        fun found() = Found(ArrayList(looks.values), covered)

        /**
         * What the person [tap] chose looks like, from the find under the finger at the look nearest the tap that has one (most
         * looks have only the person followed); null when none within a second says.
         */
        fun person(tap: FollowTap): Signature? {
            fun under(l: Look) = l.boxes.filter { it.sig != null && tap.x >= it.x && tap.x <= it.x + it.w && tap.y >= it.y && tap.y <= it.y + it.h }
            return looks.subMap(tap.atMs - 1000, true, tap.atMs + 1000, true).values.sortedBy { kotlin.math.abs(it.t - tap.atMs) }
                .firstNotNullOfOrNull { l -> under(l).minByOrNull { it.w * it.h }?.sig }
        }

        private fun write(line: String) {
            file.parentFile?.mkdirs()
            file.appendText(line + "\n")
        }

        fun add(l: Look) {
            looks[l.t] = l
            write(LookLines.write(l))
        }

        /** What a second look found at a time joins the look kept of it: its finds that weren't there. */
        fun addTo(l: Look) {
            val near = listOfNotNull(looks.floorEntry(l.t), looks.ceilingEntry(l.t)).minByOrNull { kotlin.math.abs(it.key - l.t) }?.value
            if (near == null || kotlin.math.abs(near.t - l.t) >= QUICK_MS) { add(l.copy(cut = null, motion = null, faded = null)); return }
            // (the detector's find of someone takes the place of where the picture alone said they were)
            val boxes = SubjectLooker.merge(near.boxes.filterNot { it.tracked } + l.boxes.filterNot { it.tracked })
            val guessed = (near.boxes + l.boxes).filter { g -> g.tracked && boxes.none { SubjectLooker.merge(listOf(it, g)).size == 1 } }.take(1)
            add(near.copy(boxes = boxes + guessed))
        }

        fun cover(from: Long, to: Long, who: String? = null) {
            if (who == null) {
                covered = joined(covered + listOf(from..to))
                write("c $from $to")
            } else {
                again[who] = joined(coveredFor(who) + listOf(from..to))
                write("p $who $from $to")
            }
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

    private fun faces(context: Context): FaceDetector = FaceDetector.createFromOptions(
        context,
        FaceDetector.FaceDetectorOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(FACES).build())
            .setRunningMode(RunningMode.IMAGE)
            .setMinDetectionConfidence(0.5f)
            .build(),
    )

    /** What a detector saw in a part, in pixels of the part: [SubjectLooker] puts it in its place in the picture. */
    private fun boxes(seen: List<Detection>) = seen.map {
        val b = it.boundingBox()
        Box(b.left.toDouble(), b.top.toDouble(), b.width().toDouble(), b.height().toDouble(), it.categories().first().score().toDouble())
    }

    /** The faces in one part of [picture], in pixels of the part. */
    private fun faceIn(d: FaceDetector, picture: Bitmap, part: IntArray): List<Box> {
        val image = BitmapImageBuilder(Bitmap.createBitmap(picture, part[0], part[1], part[2], part[3]).let { cut ->
            handed(cut === picture, cut, { it.copy(Bitmap.Config.ARGB_8888, false) }) { it }
        }).build()
        return try {
            boxes(d.detect(image).detections())
        } finally {
            image.close()
        }
    }

    /** The people in one part of [picture] (left, top, width, height), in pixels of the part. */
    private fun look(d: ObjectDetector, picture: Bitmap, part: IntArray): List<Box> {
        val whole = part[0] == 0 && part[1] == 0 && part[2] == picture.width && part[3] == picture.height
        val image = BitmapImageBuilder(handed(whole, picture, { it.copy(Bitmap.Config.ARGB_8888, false) }) {
            Bitmap.createBitmap(it, part[0], part[1], part[2], part[3])
        }).build()
        return try {
            boxes(d.detect(image).detections())
        } finally {
            image.close()
        }
    }

    /**
     * What of [picture] the detector gets: never the picture itself, as closing the detector's image recycles what it was
     * given, and the picture is still needed for the other parts.
     */
    internal fun <P> handed(whole: Boolean, picture: P, copy: (P) -> P, cut: (P) -> P): P = if (whole) copy(picture) else cut(picture)

    // --- the frames ---

    /**
     * Plays the video through the phone's decoder as fast as it goes and hands over a small picture
     * every [apart] ms of [stretch]. Much quicker than asking for single frames, each of which decodes
     * again from the last key frame. Frames no other frame is made from, and that no look is due at,
     * aren't decoded at all.
     */
    private inline fun decode(extractor: MediaExtractor, format: MediaFormat, stretch: LongRange, apart: () -> Long, give: (Long, Bitmap) -> Unit) {
        var due = (stretch.first + QUICK_MS - 1) / QUICK_MS * QUICK_MS
        extractor.seekTo(due * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val avc = format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_AVC
        val head = java.nio.ByteBuffer.allocate(64)
        // not playing it: the decoder may go as fast as it can
        format.setInteger(MediaFormat.KEY_PRIORITY, 1)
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
                    if (avc && extractor.sampleTime >= 0 && extractor.sampleTime / 1000 < due) {
                        head.clear()
                        val n = runCatching { extractor.readSampleData(head, 0) }.getOrDefault(-1)
                        if (n > 0 && unused(head.array(), n)) { extractor.advance(); continue }
                    }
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
                    val step = apart()
                    due = (t / step + 1) * step
                }
                if (end || t >= stretch.last) break
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            picture?.recycle()
        }
    }

    /**
     * Whether the H.264 sample starting with [data] is a picture no other is made from (its NAL says so), which can be
     * left out without harm. A sample that can't be told is kept.
     */
    internal fun unused(data: ByteArray, size: Int): Boolean {
        var i = 0
        while (i + 3 < size) {
            if (data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte()) {
                val nal = data[i + 3].toInt()
                val type = nal and 31
                // a slice of a picture: its "used by others" bits say
                if (type in 1..5) return nal and 0x60 == 0
                i += 4
            } else i++
        }
        return false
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
