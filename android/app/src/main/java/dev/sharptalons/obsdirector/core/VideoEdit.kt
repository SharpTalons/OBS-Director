package dev.sharptalons.obsdirector.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import dev.sharptalons.obsdirector.audio.ClipAudio
import dev.sharptalons.obsdirector.net.data
import dev.sharptalons.obsdirector.net.ok
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.coroutines.resume

/**
 * One stretch of a phone video: [path] from [fromMs] to [toMs] of that file. [fileMs] is the
 * time in the OBS recording it starts at (-1 for the extra time at the ends, or a still picture).
 */
@Serializable
data class VideoPart(val path: String, val fromMs: Long, val toMs: Long, val fileMs: Long = -1, val still: Boolean = false) {
    val lengthMs: Long get() = toMs - fromMs
}

/** Words on a video (Clip Studio's Words): a Title, a Lower third (a name and a second line) or a Text, shown [fromMs]..[toMs]. */
@Serializable
data class WordBlock(
    val id: String,
    /** title, lower, text */
    val kind: String,
    val text: String,
    val line2: String = "",
    /** blue (church blue band), white (white band), plain (text with a shadow) */
    val look: String = "blue",
    val fromMs: Long,
    val toMs: Long,
) {
    val label: String get() = when (kind) { "title" -> "Title"; "lower" -> "Lower third"; else -> "Text" }
}

/**
 * Changes to a clip's video on the phone: words on it, parts taken out when the clip's sound got
 * shorter, the missing seconds filled in from the PC when it got longer (only those seconds are
 * cut, as "pieces"), and a still picture where OBS wasn't recording. The plain video the PC made
 * stays hidden as the original, so every save starts from it and "Start again" can go back.
 */
@OptIn(UnstableApi::class)
object VideoEdit {
    /** How a clip's sound now differs from its video. */
    data class Change(
        /** stretches of the video that are no longer in the clip (video times) */
        val removed: List<Pair<Long, Long>>,
        /** stretches of the OBS recording the clip now has that the video hasn't (file times) */
        val missing: List<Pair<Long, Long>>,
        /** sound with no picture (OBS wasn't recording): at the start and at the end, ms */
        val noPictureStart: Long,
        val noPictureEnd: Long,
    ) {
        val none: Boolean get() = removed.isEmpty() && missing.isEmpty() && noPictureStart < 300 && noPictureEnd < 300
        val grew: Long get() = missing.sumOf { it.second - it.first } + noPictureStart + noPictureEnd
        val shrank: Long get() = removed.sumOf { it.second - it.first }
    }

    /** A clip's kept stretches, in order. */
    fun kept(from: Long, to: Long, skips: List<Skip>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        var at = from
        for (k in skips.sortedBy { it.fromMs }) {
            if (k.fromMs > at) out += at to minOf(k.fromMs, to)
            at = maxOf(at, k.toMs)
        }
        if (at < to) out += at to to
        return out.filter { it.second > it.first }
    }

    /** [a] less [b], both lists of stretches in order. */
    fun minus(a: List<Pair<Long, Long>>, b: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for ((s, e) in a) {
            var at = s
            for ((bs, be) in b.sortedBy { it.first }) {
                if (be <= at || bs >= e) continue
                if (bs > at) out += at to bs
                at = maxOf(at, be)
            }
            if (at < e) out += at to e
        }
        return out.filter { it.second - it.first >= 40 }
    }

    /** The video's length, from the file. */
    fun lengthOf(path: String): Long = runCatching {
        val m = MediaMetadataRetriever()
        try { m.setDataSource(path); m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L } finally { m.release() }
    }.getOrDefault(0L)

    /** How [v] is put together now: its parts, or the plain video worked out from the clip it was made of. */
    fun partsOf(v: PhoneVideo): List<VideoPart> {
        if (v.parts.isNotEmpty()) return v.parts
        val path = v.original.ifEmpty { v.path }
        val len = lengthOf(path).takeIf { it > 0 } ?: v.lengthMs
        val k = kept(v.fromMs, v.toMs, v.skips)
        val keptMs = k.sumOf { it.second - it.first }
        if (k.isEmpty() || keptMs <= 0) return listOf(VideoPart(path, 0, len))
        // the PC puts a little extra time at both ends: as much as it could before the start
        val extra = ((len - keptMs) / 2).coerceAtLeast(0)
        val lead = minOf(extra, v.fromMs)
        val out = ArrayList<VideoPart>()
        if (lead > 0) out += VideoPart(path, 0, lead)
        var at = lead
        for ((a, b) in k) { out += VideoPart(path, at, at + (b - a), a); at += b - a }
        if (len > at + 40) out += VideoPart(path, at, len)
        return out
    }

    /** Where file time [f] is in the video built of [parts]; null when it isn't in it. */
    private fun videoTime(parts: List<VideoPart>, f: Long): Long? {
        var at = 0L
        for (p in parts) {
            if (p.fileMs >= 0 && f >= p.fileMs && f <= p.fileMs + p.lengthMs) return at + (f - p.fileMs)
            at += p.lengthMs
        }
        return null
    }

    /**
     * How the clip ([inFile]: in the OBS recording's times; [inSession]: as the phone keeps it) now
     * differs from video [v].
     */
    fun change(v: PhoneVideo, inFile: Clip, r: Recording, inSession: Clip): Change {
        val parts = partsOf(v)
        val had = parts.filter { it.fileMs >= 0 }.map { it.fileMs to it.fileMs + it.lengthMs }
        val now = kept(inFile.startMs, inFile.endMs, inFile.cleanSkips())
        val gone = minus(had, now)
        val removed = ArrayList<Pair<Long, Long>>()
        for ((a, b) in gone) { val s = videoTime(parts, a) ?: continue; removed += s to (videoTime(parts, b) ?: (s + b - a)) }
        // the extra time at an end goes with it when that end moved in
        val total = parts.sumOf { it.lengthMs }
        val firstFile = parts.firstOrNull { it.fileMs >= 0 }
        val lastFile = parts.lastOrNull { it.fileMs >= 0 }
        if (firstFile != null && now.isNotEmpty() && now.first().first > firstFile.fileMs + 40) {
            val lead = parts.takeWhile { it.fileMs < 0 && !it.still }.sumOf { it.lengthMs }
            if (lead > 0) removed += 0L to lead
        }
        if (lastFile != null && now.isNotEmpty() && now.last().second < lastFile.fileMs + lastFile.lengthMs - 40) {
            val tail = parts.takeLastWhile { it.fileMs < 0 && !it.still }.sumOf { it.lengthMs }
            if (tail > 0) removed += (total - tail) to total
        }
        val missing = minus(now, had)
        // the clip's sound outside the OBS recording: no picture there
        val start = r.toObsFile(inSession.startMs) == null
        val end = r.toObsFile(inSession.endMs - 1) == null
        val span = r.obsSpans().firstOrNull { it.file == v.obsFile }
        val noStart = if (start && span != null) (span.fromMs - inSession.startMs).coerceAtLeast(0) else 0L
        val noEnd = if (end && span != null) (inSession.endMs - span.toMs).coerceAtLeast(0) else 0L
        val stillStart = parts.takeWhile { it.still }.sumOf { it.lengthMs }
        val stillEnd = parts.takeLastWhile { it.still }.sumOf { it.lengthMs }
        return Change(merge(removed), missing, (noStart - stillStart).coerceAtLeast(0), (noEnd - stillEnd).coerceAtLeast(0))
    }

    private fun merge(x: List<Pair<Long, Long>>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (p in x.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && p.first <= last.second) out[out.lastIndex] = last.first to maxOf(last.second, p.second) else out += p
        }
        return out
    }

    /** The video's parts with [removed] (video times) taken out. */
    fun without(parts: List<VideoPart>, removed: List<Pair<Long, Long>>): List<VideoPart> {
        val out = ArrayList<VideoPart>()
        var at = 0L
        for (p in parts) {
            var keep = listOf(at to at + p.lengthMs)
            keep = minus(keep, removed)
            for ((a, b) in keep) {
                val d = a - at
                out += p.copy(fromMs = p.fromMs + d, toMs = p.fromMs + d + (b - a), fileMs = if (p.fileMs >= 0) p.fileMs + d else -1)
            }
            at += p.lengthMs
        }
        return out
    }

    /**
     * Fills in the clip's missing seconds: each stretch of the OBS recording the video lacks is
     * cut by the PC as a piece (only those seconds), brought over, and put in its place; with
     * [still], sound with no picture gets a still picture, else it's left out. Returns the new
     * parts, or null if it didn't work (the reason was said).
     */
    suspend fun fillIn(context: Context, v: PhoneVideo, ch: Change, r: Recording, inSession: Clip, still: Boolean): List<VideoPart>? {
        var parts = partsOf(v)
        val small = v.quality == "720"
        for ((i, m) in ch.missing.withIndex()) {
            PhoneVideos.tell(v.key, "Asking the PC for ${secs(m.second - m.first)} (${i + 1} of ${ch.missing.size})")
            val id = "${v.clipId}-p${m.first}"
            val clip = JsonObject(mapOf("id" to JsonPrimitive(id), "from" to JsonPrimitive(m.first), "to" to JsonPrimitive(m.second),
                "skips" to JsonArray(emptyList()), "title" to JsonPrimitive(""), "tags" to JsonArray(emptyList())))
            val res = Director.rpc("video.request", mapOf("file" to JsonPrimitive(v.obsFile), "clipId" to JsonPrimitive(id),
                "when" to JsonPrimitive("now"), "clip" to clip, "piece" to JsonPrimitive(true)))
            if (res == null) { Director.toast("Connect to the PC first."); return null }
            if (!res.ok()) { Director.toast(Booth.words(res["error"]?.jsonPrimitive?.content)); return null }
            val job = runCatching { res.data()?.get("job")?.jsonObject?.get("id")?.jsonPrimitive?.content }.getOrNull()
                ?: run { Director.toast("The PC didn't start the piece."); return null }
            // wait for the PC to cut it
            val deadline = System.currentTimeMillis() + 30 * 60 * 1000
            while (true) {
                val j = Booth.jobs.value.firstOrNull { it.id == job }
                if (j?.state == "done") break
                if (j?.state == "failed" || j?.state == "missing" || j?.state == "cancelled") { Director.toast("The PC couldn't cut the missing part."); return null }
                if (System.currentTimeMillis() > deadline) { Director.toast("The missing part is taking too long. Try again later."); return null }
                PhoneVideos.tell(v.key, "The PC is cutting the missing part" + (j?.takeIf { it.state == "cutting" }?.let { " · ${(it.progress * 100).toInt()}%" } ?: ""),
                    j?.progress?.toFloat()?.takeIf { j.state == "cutting" })
                delay(1500)
            }
            val out = PhoneVideos.workFile("piece-$id-${v.quality}.mp4")
            if (!PhoneVideos.fetchJob(v.key, job, small, out)) return null
            val len = lengthOf(out.path).takeIf { it > 0 } ?: (m.second - m.first)
            parts = insert(parts, VideoPart(out.path, 0, len, m.first))
        }
        if (still && (ch.noPictureStart > 0 || ch.noPictureEnd > 0)) {
            for (atStart in listOf(true, false)) {
                val ms = if (atStart) ch.noPictureStart else ch.noPictureEnd
                if (ms < 300) continue
                PhoneVideos.tell(v.key, "Making a still picture for ${secs(ms)}")
                val edge = if (atStart) parts.first() else parts.last()
                val from = if (atStart) inSession.startMs else inSession.endMs - ms
                val piece = stillPart(context, edge, atStart, r, inSession, from, from + ms, small) ?: return null
                parts = if (atStart) listOf(piece) + parts else parts + piece
            }
        }
        return parts
    }

    /** Where time [t] of the video made of [old] is in the one made of [now]: the same picture, or the next that's left. */
    fun remap(t: Long, old: List<VideoPart>, now: List<VideoPart>): Long {
        var at = 0L
        var pos: Pair<String, Long>? = null
        for (p in old) { if (t < at + p.lengthMs || p === old.last()) { pos = p.path to (p.fromMs + (t - at)); break }; at += p.lengthMs }
        val (path, ms) = pos ?: return t
        at = 0L
        var next: Long? = null
        for (p in now) {
            if (p.path == path && ms >= p.fromMs && ms <= p.toMs) return at + (ms - p.fromMs)
            if (next == null && p.path == path && p.fromMs > ms) next = at
            at += p.lengthMs
        }
        return (next ?: t).coerceIn(0, at)
    }

    /** [words] moved with the picture they were over, when the parts change; any left with no time go. */
    fun moveWords(words: List<WordBlock>, old: List<VideoPart>, now: List<VideoPart>): List<WordBlock> {
        val len = now.sumOf { it.lengthMs }
        return words.mapNotNull { b ->
            val a = remap(b.fromMs, old, now); val e = remap(b.toMs, old, now).coerceAtMost(len)
            if (e - a < 300) null else b.copy(fromMs = a, toMs = e)
        }
    }

    /** A short mark of the clip's sound in the recording, to see when it changes. */
    fun sigOf(c: Clip): String = "${c.startMs}-${c.endMs}-" + c.cleanSkips().joinToString(",") { "${it.fromMs}:${it.toMs}" }

    /** [p] (with a file time) put in order among [parts]. */
    private fun insert(parts: List<VideoPart>, p: VideoPart): List<VideoPart> {
        val i = parts.indexOfFirst { it.fileMs > p.fileMs }
        if (i >= 0) {
            // before the first recording part: after the extra time at the start, if that's all that's before it
            return parts.subList(0, i) + p + parts.subList(i, parts.size)
        }
        val tail = parts.takeLastWhile { it.fileMs < 0 }
        return parts.dropLast(tail.size) + p + tail
    }

    /** A still picture (the video's nearest frame) with the phone's sound from [from] to [to] (session times), as a little video. */
    private suspend fun stillPart(context: Context, edge: VideoPart, atStart: Boolean, r: Recording, c: Clip, from: Long, to: Long, small: Boolean): VideoPart? {
        val frame = withContext(Dispatchers.IO) {
            runCatching {
                val m = MediaMetadataRetriever()
                try {
                    m.setDataSource(edge.path)
                    m.getFrameAtTime((if (atStart) edge.fromMs else maxOf(edge.fromMs, edge.toMs - 100)) * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                } finally { m.release() }
            }.getOrNull()
        } ?: run { Director.toast("Couldn't take a picture from the video."); return null }
        val png = PhoneVideos.workFile("still-${c.id}-$from.png")
        withContext(Dispatchers.IO) { png.outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        val pieces = Director.clipAudio(r, c, from, to)
        val sound = PhoneVideos.workFile("still-${c.id}-$from.m4a")
        val ok = pieces.isNotEmpty() && withContext(Dispatchers.IO) { ClipAudio.cut(pieces, from, to, sound, spareMs = 0) }
        if (!ok) { Director.toast("This clip's sound for that part isn't on this phone."); return null }
        val out = PhoneVideos.workFile("still-${c.id}-$from.mp4")
        val options = StudioExport.Options(listOf(Uri.fromFile(png)), listOf(to - from), StudioExport.Shape.WIDE, whatsApp = small,
            fill = false, zoom = false, between = StudioExport.Between.CUT)
        val err = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val t = StudioExport.start(context, options, sound, 0, to - from, out, progress = {}) { e -> if (cont.isActive) cont.resume(e) }
                cont.invokeOnCancellation { t.cancel() }
            }
        }
        if (err != null) { Director.toast("Couldn't make the still picture ($err)."); return null }
        return VideoPart(out.path, 0, lengthOf(out.path).takeIf { it > 0 } ?: (to - from), -1, still = true)
    }

    private fun secs(ms: Long) = if (ms < 60_000) "${(ms + 500) / 1000} s" else "${ms / 60_000} min ${(ms / 1000) % 60} s"

    /** What the words and changes on a video are, in a few words each, for its box. */
    fun additions(words: List<WordBlock>, parts: List<VideoPart>, original: List<VideoPart>): List<String> = buildList {
        words.groupBy { it.label }.forEach { (label, w) -> add(if (w.size == 1) label.lowercase() else "${w.size} ${label.lowercase()}s") }
        if (parts.any { it.still }) add("still picture")
        if (parts.any { p -> original.none { it.path == p.path } && !p.still }) add("missing parts filled in")
        if (parts.sumOf { it.lengthMs } < original.sumOf { it.lengthMs } - 300) add("parts removed")
    }

    /**
     * Makes the video from [parts] with [words] on it, into [out]. Call on the main thread;
     * [progress] gets 0..100, [done] null when it worked, else what went wrong.
     */
    fun render(context: Context, parts: List<VideoPart>, words: List<WordBlock>, small: Boolean, out: File,
               progress: (Int) -> Unit, done: (String?) -> Unit): Transformer {
        val first = parts.firstOrNull { !it.still } ?: parts.first()
        val (w, h) = sizeOf(first.path, small)
        var at = 0L
        val items = parts.map { p ->
            val offset = at
            at += p.lengthMs
            val effects = ArrayList<Effect>()
            effects += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
            if (words.isNotEmpty()) effects += OverlayEffect(listOf(Words(words, w, h, offset)))
            val item = MediaItem.Builder().setUri(Uri.fromFile(File(p.path))).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(p.fromMs).setEndPositionMs(p.toMs).build()).build()
            EditedMediaItem.Builder(item).setEffects(Effects(emptyList(), effects)).build()
        }
        val composition = Composition.Builder(listOf(EditedMediaItemSequence.Builder(items).build())).build()
        var reported = false
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(if (small) 1_500_000 else 8_000_000).build())
                .setEnableFallback(true).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (!reported) { reported = true; done(null) } }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    AppLog.w("video", "Saving the video failed: ${exportException.errorCodeName} ${exportException.message}")
                    if (!reported) { reported = true; done(exportException.errorCodeName) }
                }
            }).build()
        transformer.start(composition, out.absolutePath)
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val holder = androidx.media3.transformer.ProgressHolder()
        handler.post(object : Runnable {
            override fun run() {
                if (reported) return
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress)
                handler.postDelayed(this, 250)
            }
        })
        return transformer
    }

    /** The video's frame size (upright), even numbers; 1280×720 or 1920×1080 when it can't be read. */
    fun sizeOf(path: String, small: Boolean): Pair<Int, Int> = runCatching {
        val m = MediaMetadataRetriever()
        try {
            m.setDataSource(path)
            var w = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
            var h = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
            val rot = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) { val t = w; w = h; h = t }
            (w / 2 * 2) to (h / 2 * 2)
        } finally { m.release() }
    }.getOrDefault(if (small) 1280 to 720 else 1920 to 1080)

    /** Each item's own clock: its first frame is 0, whatever Media3 counts from. */
    private class LocalClock {
        @Volatile private var first = Long.MAX_VALUE
        fun at(t: Long): Long { if (t < first) first = t; return t - first }
    }

    /** The words showing at each moment, drawn the size of the frame. */
    private class Words(private val words: List<WordBlock>, private val w: Int, private val h: Int, private val offsetMs: Long) : BitmapOverlay() {
        private val clock = LocalClock()
        private var shown: List<String>? = null
        private var bitmap: Bitmap? = null

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val t = offsetMs + clock.at(presentationTimeUs) / 1000
            val now = words.filter { t >= it.fromMs && t < it.toMs }
            val ids = now.map { it.id }
            val b = bitmap
            if (b != null && ids == shown) return b
            val out = b ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.eraseColor(android.graphics.Color.TRANSPARENT)
            drawWords(Canvas(out), w, h, now)
            bitmap = out; shown = ids
            return out
        }

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = StaticOverlaySettings.Builder().build()

        override fun release() { super.release(); bitmap = null }
    }

    /** Draws [words] on a [w]×[h] frame: titles near the top, lower thirds at the lower left, texts in the middle. Also used for the preview. */
    fun drawWords(canvas: Canvas, w: Int, h: Int, words: List<WordBlock>) {
        val u = minOf(w, h) / 1080f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (b in words) {
            val blue = android.graphics.Color.rgb(0, 71, 135)
            val (bg, ink) = when (b.look) { "white" -> android.graphics.Color.WHITE to android.graphics.Color.rgb(20, 20, 24); "plain" -> 0 to android.graphics.Color.WHITE
                else -> blue to android.graphics.Color.WHITE }
            when (b.kind) {
                "lower" -> {
                    paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); paint.textSize = 46 * u
                    val x = 64 * u; val pad = 18 * u
                    val y2 = h - 90 * u
                    val y1 = if (b.line2.isNotBlank()) y2 - 70 * u else y2
                    band(canvas, paint, b.text, x, y1, pad, bg, ink, u)
                    if (b.line2.isNotBlank()) {
                        paint.typeface = Typeface.DEFAULT; paint.textSize = 34 * u
                        // the second line on a light band under the name (plain: just text)
                        band(canvas, paint, b.line2, x, y2 + 8 * u, pad * 0.8f, if (b.look == "plain") 0 else android.graphics.Color.argb(235, 240, 240, 240),
                            if (b.look == "plain") android.graphics.Color.WHITE else android.graphics.Color.rgb(20, 20, 24), u)
                    }
                }
                "title" -> {
                    paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); paint.textSize = 64 * u
                    val tw = paint.measureText(b.text)
                    band(canvas, paint, b.text, (w - tw) / 2, 150 * u, 22 * u, if (b.look == "blue") blue else if (b.look == "white") bg else 0, ink, u)
                }
                else -> {
                    paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); paint.textSize = 52 * u
                    val tw = paint.measureText(b.text)
                    band(canvas, paint, b.text, (w - tw) / 2, h / 2f + 20 * u, 20 * u, bg, ink, u)
                }
            }
        }
    }

    /** One line of text with its baseline at [y], on a band of [bg] (none when 0: then a shadow). */
    private fun band(canvas: Canvas, paint: Paint, text: String, x: Float, y: Float, pad: Float, bg: Int, ink: Int, u: Float) {
        val tw = paint.measureText(text)
        val fm = paint.fontMetrics
        if (bg != 0) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
            canvas.drawRoundRect(RectF(x - pad, y + fm.ascent - pad * 0.6f, x + tw + pad, y + fm.descent + pad * 0.6f), 8 * u, 8 * u, p)
            paint.clearShadowLayer()
        } else paint.setShadowLayer(6 * u, 0f, 2 * u, android.graphics.Color.argb(200, 0, 0, 0))
        paint.color = ink
        canvas.drawText(text, x, y, paint)
    }
}
