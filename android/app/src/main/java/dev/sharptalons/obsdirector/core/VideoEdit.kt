package dev.sharptalons.obsdirector.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.graphics.withSave
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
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
 * time in the OBS recording it starts at (-1 for the extra time at the ends, or a still picture). [src] is the source of the
 * project it is from: "" the project's own clip, else an [AddedVideo.id], or "card-…" for a closing photo or black.
 */
@Serializable
data class VideoPart(val path: String, val fromMs: Long, val toMs: Long, val fileMs: Long = -1, val still: Boolean = false, val src: String = "") {
    val lengthMs: Long get() = toMs - fromMs
    /** a closing photo or black ([path] ""): silent, and no moment of any clip */
    val card: Boolean get() = still && src.startsWith(CARD)

    // as it was before [src]: the mark kept with a video on the phone ([madeOf]) is made of this text
    override fun toString() = "VideoPart(path=$path, fromMs=$fromMs, toMs=$toMs, fileMs=$fileMs, still=$still" + (if (src.isEmpty()) ")" else ", src=$src)")

    companion object { const val CARD = "card-" }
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
    /** where its middle is, as a share of the frame's width and height (0..1); -1: the kind's own place */
    val x: Float = -1f,
    val y: Float = -1f,
    /** how big, 0.5..2 times the kind's own size */
    val scale: Float = 1f,
) {
    val label: String get() = when (kind) { "title" -> "Title"; "lower" -> "Lower third"; else -> "Text" }
}

/**
 * A photo over the video (Clip Studio's Picture, Photo): [path] is the app's own copy, shown
 * [fromMs]..[toMs]. [look]: full (covers the picture), corner (a framed photo in [corner], tl tr
 * bl br, of [size] s m l), or beside (the speaker moves left and the photo takes the right).
 */
@Serializable
data class PhotoBlock(
    val id: String,
    val path: String,
    val look: String = "corner",
    val corner: String = "tr",
    val size: String = "m",
    val fromMs: Long,
    val toMs: Long,
    /** a slow drift in while it shows */
    val zoom: Boolean = true,
    /** half a second in and out */
    val fade: Boolean = true,
    /** where the crop sits when it covers the picture (-1..1), as a sound project's photo had it */
    val fx: Float = 0f,
    val fy: Float = 0f,
    /** it was a sound project's photo: it fills or fits as the canvas says, comes and goes to black over [inMs] and [outMs],
     * and dissolves in over the [leadMs] before it starts */
    val shot: Boolean = false,
    val leadMs: Long = 0,
    val inMs: Long = 0,
    val outMs: Long = 0,
) {
    // as it was before [fx] and [fy]: the mark kept with a video on the phone is made of this text
    override fun toString() = "PhotoBlock(id=$id, path=$path, look=$look, corner=$corner, size=$size, fromMs=$fromMs, toMs=$toMs, zoom=$zoom, fade=$fade" +
        (if (fx == 0f && fy == 0f) "" else ", fx=$fx, fy=$fy") + (if (shot) ", shot=$leadMs/$inMs/$outMs)" else ")")

    val lookName: String get() = when (look) { "full" -> "Whole screen"; "beside" -> "Beside the speaker"; else -> "In a corner" }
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

    /** [a] less [b], both lists of stretches in order; no stretch shorter than [least] ms is left. */
    fun minus(a: List<Pair<Long, Long>>, b: List<Pair<Long, Long>>, least: Long = 40): List<Pair<Long, Long>> {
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
        return out.filter { it.second - it.first >= least }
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
        // a clip that only moved by lining up is as the video has it
        val made = VideoQueue.cut(Clip(v.clipId, v.fromMs, v.toMs, skips = v.skips))
        @Suppress("NAME_SHADOWING")
        val inFile = if (Moved.of(v.obsFile, v.clipId).any { it.was == made && it.now == VideoQueue.cut(inFile) })
            inFile.copy(startMs = v.fromMs, endMs = v.toMs, skips = v.skips) else inFile
        val parts = partsOf(v)
        // what the person took out in Clip Studio (a part deleted, an end trimmed) is theirs, not a change of the sound
        val had = parts.filter { it.fileMs >= 0 }.map { it.fileMs to it.fileMs + it.lengthMs }
        val cutOut = v.cutOut.map { it.fromMs to it.toMs }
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
        // what the session itself doesn't hold of the file inside the clip was never in a video either
        val part = r.partIn(v.obsFile, inSession)
        val holes = ClipLists.of(listOf(r), v.obsFile).firstOrNull { it.id == inSession.id }?.skips.orEmpty() - part?.skips.orEmpty().toSet()
        val missing = minus(now, had + cutOut + holes.map { it.fromMs to it.toMs })
        // the clip's sound outside the OBS recording: no picture there
        // (in another recording is outside this one too)
        val start = r.toObsFile(inSession.startMs)?.first != v.obsFile
        val end = r.toObsFile(inSession.endMs - 1)?.first != v.obsFile
        val spans = r.obsSpans().filter { it.file == v.obsFile }
        val noStart = if (start && spans.isNotEmpty()) (spans.first().fromMs - inSession.startMs).coerceAtLeast(0) else 0L
        val noEnd = if (end && spans.isNotEmpty()) (inSession.endMs - spans.last().toMs).coerceAtLeast(0) else 0L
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
                if (j?.state == "failed" || j?.state == "missing" || j?.state == "cancelled") { Director.toast(Booth.failedWords(j, "The PC couldn't cut the missing part.", v.obsFile, v.clipId)); return null }
                if (System.currentTimeMillis() > deadline) { Director.toast("The missing part is taking too long. Try again later."); return null }
                PhoneVideos.tell(v.key, "The PC is cutting the missing part" + (j?.takeIf { it.state == "cutting" }?.let { " · ${(it.progress * 100).toInt()}%" } ?: ""),
                    j?.progress?.toFloat()?.takeIf { j.state == "cutting" })
                delay(1500)
            }
            val out = PhoneVideos.workFile("piece-$id-${v.quality}.mp4")
            if (!PhoneVideos.fetchJob(v.key, job, v.quality, out)) return null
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
                val piece = stillPart(context, edge, atStart, r, inSession, from, from + ms) ?: return null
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

    /**
     * [photos] moved with the picture they were over. One whose whole moment left the video goes,
     * unless it is in [keep]: then it shows for as long as before from where its moment was.
     */
    fun movePhotos(photos: List<PhotoBlock>, old: List<VideoPart>, now: List<VideoPart>, keep: Set<String> = emptySet()): List<PhotoBlock> {
        val len = now.sumOf { it.lengthMs }
        return photos.mapNotNull { b ->
            val a = remap(b.fromMs, old, now); val e = remap(b.toMs, old, now).coerceAtMost(len)
            when {
                e - a >= 300 -> b.copy(fromMs = a, toMs = e)
                b.id in keep -> { val d = b.toMs - b.fromMs; val s = a.coerceAtMost((len - d).coerceAtLeast(0)); b.copy(fromMs = s, toMs = minOf(len, s + d)) }
                else -> null
            }
        }
    }

    /** The photos whose whole moment is in [removed] (video times). */
    fun photosIn(photos: List<PhotoBlock>, removed: List<Pair<Long, Long>>): List<PhotoBlock> =
        photos.filter { p -> minus(listOf(p.fromMs to p.toMs), removed).sumOf { it.second - it.first } < 300 }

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
    private suspend fun stillPart(context: Context, edge: VideoPart, atStart: Boolean, r: Recording, c: Clip, from: Long, to: Long): VideoPart? {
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
        // the frame just taken is the video's own shape and size, upright or wide, 1080 lines or 360
        val (w, h, rate) = VideoSizes.still(frame.width, frame.height)
        val options = StudioExport.Options(listOf(Uri.fromFile(png)), listOf(to - from), StudioExport.Shape.WIDE,
            fill = false, zoom = false, between = StudioExport.Between.CUT, size = StudioExport.Size(w, h, rate))
        val err = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val t = StudioExport.start(context, options, sound, 0, to - from, out, progress = {}) { e -> if (cont.isActive) cont.resume(e) }
                cont.invokeOnCancellation { StudioExport.stop(t) }
            }
        }
        if (err != null) { Director.toast("Couldn't make the still picture ($err)."); return null }
        return VideoPart(out.path, 0, lengthOf(out.path).takeIf { it > 0 } ?: (to - from), -1, still = true)
    }

    private fun secs(ms: Long) = if (ms < 60_000) "${(ms + 500) / 1000} s" else "${ms / 60_000} min ${(ms / 1000) % 60} s"

    /** What the words and changes on a video are, in a few words each, for its box. */
    fun additions(words: List<WordBlock>, parts: List<VideoPart>, original: List<VideoPart>, photos: List<PhotoBlock> = emptyList()): List<String> = buildList {
        words.groupBy { it.label }.forEach { (label, w) -> add(if (w.size == 1) label.lowercase() else "${w.size} ${label.lowercase()}s") }
        if (photos.isNotEmpty()) add(if (photos.size == 1) "1 photo" else "${photos.size} photos")
        if (parts.any { it.still }) add("still picture")
        if (parts.any { p -> original.none { it.path == p.path } && !p.still }) add("missing parts filled in")
        if (parts.sumOf { it.lengthMs } < original.sumOf { it.lengthMs } - 300) add("parts removed")
    }

    /** A part shown as a picture, not played as a video: a closing photo or black, or a sound project's sound under black. */
    fun isPicture(p: VideoPart): Boolean = p.card || p.path.isEmpty()

    /** The videos among [parts] that aren't on the phone, by part: the export says which, and never starts without them. */
    fun missing(parts: List<VideoPart>): List<VideoPart> = parts.filter { it.path.isNotEmpty() && !File(it.path).exists() }

    /**
     * Makes the video from [parts] (a sound project's too: the picture then is a still or none) with [words] and [photos] on it,
     * into [out]. Call on the main thread; [progress] gets 0..100, [done] null when it worked, else what went wrong.
     *
     * [shape] null: the frame is the first video's. Otherwise the frame is the shape's size. Each picture is fitted in it with
     * bars, or with [fill] cut to cover it. Words and photos are drawn on the finished frame. [music] is mixed in under the
     * sound of the parts (its volume, fades and [duck] as [StudioExport.musicGain] says) or, with [StudioExport.Music.only],
     * takes its place; [soundVolume] (0..1.5) is how loud the clip's own sound is and [level] each source's. [clipSound] is
     * what parts with the path "" play ([clipSoundFromMs]: the recording's time its first sample stands for). [cover] (a path
     * or uri of a picture) shows over the first tenth of a second, so players and chats take it as the thumbnail.
     */
    fun render(context: Context, parts: List<VideoPart>, words: List<WordBlock>, small: Boolean, out: File,
               progress: (Int) -> Unit, photos: List<PhotoBlock> = emptyList(), shape: StudioExport.Shape? = null, fill: Boolean = true,
               music: StudioExport.Music? = null, duck: FloatArray = FloatArray(0), soundVolume: Float = 1f, cover: String = "",
               crops: Map<String, SubjectTrack.Path> = emptyMap(), captions: List<CaptionLine> = emptyList(), captionStyle: CaptionStyle = CaptionStyle(),
               clipSound: File? = null, clipSoundFromMs: Long = 0, level: (String) -> Float = { if (it.isEmpty()) soundVolume else 1f },
               plan: List<dev.sharptalons.obsdirector.core.Layers.Sound>? = null, blank: Boolean = false,
               more: List<CaptionLayer> = emptyList(), mix: FloatArray = FloatArray(0), done: (String?) -> Unit): Transformer {
        val first = firstVideo(parts)
        val (w, h) = if (shape != null) shape.size(small).let { it.w to it.h } else first?.let { sizeOf(it.path, small) } ?: if (small) 720 to 1280 else 1080 to 1920
        val bitrate = shape?.size(small)?.bitrate ?: if (small) 1_500_000 else 8_000_000
        val composition = composition(context, parts, words, w, h, photos, shape, fill, music, duck, cover, crops, captions, captionStyle, clipSound, clipSoundFromMs, level, plan, blank, StudioExport::hasSound, more, mix)
        var reported = false
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build())
                .setEnableFallback(true).build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (!reported) { reported = true; done(null) } }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    AppLog.w("video", "Saving the video failed: ${exportException.errorCodeName} ${exportException.message}")
                    if (!reported) { reported = true; done(exportException.errorCodeName) }
                }
            }).build()
        transformer.start(composition, out.absolutePath)
        StudioExport.follow(transformer)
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

    /** The first part that is a video: its shape is the video's when none is chosen. */
    fun firstVideo(parts: List<VideoPart>): VideoPart? = parts.firstOrNull { !it.still && it.path.isNotEmpty() } ?: parts.firstOrNull { !isPicture(it) }

    /**
     * What [render] makes: one row of the parts' pictures (each with its own sound at its source's level), the clip's sound
     * under its black parts as a row of its own, with silence elsewhere, and the song.
     */
    internal fun composition(context: Context, parts: List<VideoPart>, words: List<WordBlock>, w: Int, h: Int, photos: List<PhotoBlock>,
                             shape: StudioExport.Shape?, fill: Boolean, music: StudioExport.Music?, duck: FloatArray, cover: String,
                             crops: Map<String, SubjectTrack.Path>, captions: List<CaptionLine>, captionStyle: CaptionStyle,
                             clipSound: File?, clipSoundFromMs: Long, level: (String) -> Float, plan: List<dev.sharptalons.obsdirector.core.Layers.Sound>? = null,
                             blank: Boolean = false, hasSound: (String) -> Boolean = { true }, more: List<CaptionLayer> = emptyList(),
                             mix: FloatArray = FloatArray(0)): Composition {
        val mixed = plan != null || parts.any { it.src.isNotEmpty() || isPicture(it) }
        // videos of other shapes than the frame are filled or fitted as the canvas says
        val layout = if (fill && (shape != null || mixed)) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT
        val totalMs = Cuts.total(parts)
        val coverUri = cover.takeIf { it.isNotBlank() }?.let { coverOf(context, it, w.toFloat() / h, photos, fill) }
        val black = if (parts.any { it.path.isEmpty() }) StudioExport.blackFrame(File(context.cacheDir, "studio")) else null
        var at = 0L
        val items = parts.mapIndexed { i, p ->
            val offset = at
            at += p.lengthMs
            val picture = isPicture(p)
            val effects = ArrayList<Effect>()
            // Track subject: each frame cut where the person is, before it is sized (the path the preview shows)
            crops[p.path]?.takeIf { !picture && shape != null && fill }?.let { path ->
                val clock = LocalClock()
                effects += SubjectCrop(path) { us -> p.fromMs + clock.at(us) / 1000 }
            }
            effects += Presentation.createForWidthAndHeight(w, h, layout)
            // the video lane hidden: black under the photos and words, its sound still heard
            if (blank) effects += RgbMatrix { _, _ -> floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f) }
            if (photos.any { it.look == "beside" }) effects += Beside(photos, offset)
            val overlays = ArrayList<TextureOverlay>()
            if (words.isNotEmpty() || photos.isNotEmpty()) overlays += Layers(words, photos, w, h, offset, fill)
            if (CaptionVideo.within(captions, more, offset, offset + p.lengthMs)) overlays += CaptionVideo.Overlay(captions, captionStyle, w, h, offset, more)
            if (i == 0 && coverUri != null) overlays += StudioExport.Still(context, coverUri, w, h, fill, StudioExport.LocalClock(), StudioExport.COVER_US)
            if (overlays.isNotEmpty()) effects += OverlayEffect(overlays)
            if (picture) {
                val uri = if (p.path.isEmpty()) black!! else Uri.fromFile(File(p.path))
                EditedMediaItem.Builder(MediaItem.Builder().setUri(uri).setImageDurationMs(p.lengthMs).build())
                    .setFrameRate(30).setEffects(Effects(emptyList(), effects)).build()
            } else {
                val item = MediaItem.Builder().setUri(Uri.fromFile(File(p.path))).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(p.fromMs).setEndPositionMs(p.toMs).build()).build()
                val loud = level(p.src)
                // with a plan the sound is laid out on its own rows below, and the pictures are silent
                val removed = plan != null || music?.only == true || mixed && loud <= 0f
                EditedMediaItem.Builder(item)
                    .setRemoveAudio(removed)
                    .setEffects(Effects(if (!removed) listOf(StudioExport.Gain(loud, p.lengthMs) { loud }) else emptyList(), effects)).build()
            }
        }
        val row = EditedMediaItemSequence.Builder(items)
        // silence for what has no sound: pictures, and a video filmed without
        if (mixed) row.experimentalSetForceAudioTrack(true)
        val sequences = arrayListOf(row.build())
        fun ownSound(p: VideoPart) = p.path.isEmpty() && p.src.isEmpty()
        val loud = level("")
        if (plan == null && clipSound != null && music?.only != true && loud > 0f && parts.any(::ownSound)) {
            StudioExport.partSounds(parts, loud, { clipSoundFromMs }) { if (ownSound(it)) clipSound else null }?.let { sequences += it }
        }
        if (plan != null) sequences += StudioExport.soundSequences(plan, clipSound, clipSoundFromMs, duck, hasSound, mix)
        else music?.let { m -> StudioExport.songSequence(m, duck, totalMs)?.let { sequences += it } }
        val composition = Composition.Builder(sequences)
        // a bright-range (HDR) video among ordinary ones is brought into their range
        if (mixed) composition.setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
        return composition.build()
    }

    /** The thumbnail; a sound project's photo that was dragged in its frame is cut the same way. */
    private fun coverOf(context: Context, cover: String, ratio: Float, photos: List<PhotoBlock>, fill: Boolean): Uri {
        val uri = StudioExport.uriOf(cover)
        val shot = photos.firstOrNull { it.shot && it.path == cover && (it.fx != 0f || it.fy != 0f) }
        return if (!fill || shot == null) uri else StudioExport.precrop(context, uri, ratio, shot.fx, shot.fy, File(context.cacheDir, "studio").apply { mkdirs() }) ?: uri
    }

    /**
     * Makes the video of a project [p] of a clip's video: its parts, words, photos, music, shape (null: as filmed) and
     * thumbnail, as [render] does. [duck] is the song's lowering for speech ([StudioExport.duckCurve]) if wanted.
     */
    fun renderProject(context: Context, p: StudioProject, duck: FloatArray, out: File, progress: (Int) -> Unit, done: (String?) -> Unit,
                      crops: Map<String, SubjectTrack.Path> = emptyMap(), captions: List<CaptionLine> = emptyList(),
                      clipSound: File? = null, clipSoundFromMs: Long = 0, more: List<CaptionLayer> = emptyList(),
                      mix: FloatArray = FloatArray(0)): Transformer {
        // hidden lanes left out
        val v = dev.sharptalons.obsdirector.core.Layers.visible(p)
        return render(context, v.parts, v.words, v.small, out, progress, dev.sharptalons.obsdirector.core.Layers.shownPhotos(v), v.shape, v.fill, v.music, duck, v.soundVolume, v.cover, crops,
            if (v.captions.on) captions else emptyList(), v.captions, clipSound, clipSoundFromMs, { src -> levelOf(p, src) },
            if (dev.sharptalons.obsdirector.core.Layers.plansSound(p) || mix.isNotEmpty()) dev.sharptalons.obsdirector.core.Layers.audioPlan(p) else null,
            dev.sharptalons.obsdirector.core.Layers.VIDEO_LANE in p.hidden, more, mix, done)
    }

    /** How loud source [src] of [p] is in the finished video: nothing when its lane is muted. */
    fun levelOf(p: StudioProject, src: String): Float = dev.sharptalons.obsdirector.core.Layers.trackOf(p, src).let { if (it.mute) 0f else it.volume }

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

    /** The photos and words showing at each moment, drawn the size of the frame; redrawn every frame only while a photo moves or fades. */
    internal class Layers(private val words: List<WordBlock>, private val photos: List<PhotoBlock>, private val w: Int, private val h: Int,
                         private val offsetMs: Long, private val fill: Boolean = true) : BitmapOverlay() {
        private val clock = LocalClock()
        private var shown: String? = null
        private var bitmap: Bitmap? = null

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val t = offsetMs + clock.at(presentationTimeUs) / 1000
            val nowWords = words.filter { t >= it.fromMs && t < it.toMs }
            val nowPhotos = photos.filter { onAt(it, t) }
            val moving = nowPhotos.any { it.zoom || (it.fade && (t - it.fromMs < FADE_MS || it.toMs - t < FADE_MS)) || it.look == "beside" ||
                t < it.fromMs + it.inMs || t > it.toMs - it.outMs }
            val key = nowWords.joinToString { it.id } + "|" + nowPhotos.joinToString { it.id } + (if (moving) "|$t" else "")
            val b = bitmap
            if (b != null && key == shown) return b
            val out = b ?: androidx.core.graphics.createBitmap(w, h)
            out.eraseColor(android.graphics.Color.TRANSPARENT)
            val canvas = Canvas(out)
            drawPhotos(canvas, w, h, nowPhotos, t, lowerShowing = nowWords.any { it.kind == "lower" }, fill = fill)
            drawWords(canvas, w, h, nowWords)
            bitmap = out; shown = key
            return out
        }

        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = StaticOverlaySettings.Builder().build()

        override fun release() { super.release(); bitmap = null }
    }

    /** Moves the picture left while a photo shows beside the speaker, so the photo can take the right. */
    private class Beside(private val photos: List<PhotoBlock>, private val offsetMs: Long) : MatrixTransformation {
        private val clock = LocalClock()
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            val t = offsetMs + clock.at(presentationTimeUs) / 1000
            // in the frame's own units the picture is 2 wide: a quarter of its width is 0.5
            return Matrix().apply { setTranslate(-0.5f * besideAmount(photos, t), 0f) }
        }
    }

    const val FADE_MS = 500L

    /** Whether photo [p] is on the picture at [t], a dissolve into it included. */
    fun onAt(p: PhotoBlock, t: Long): Boolean = t >= p.fromMs - p.leadMs && t < p.toMs

    /** How far in (0..1) photo [p] is at [t]: fades in and out over half a second. */
    fun showing(p: PhotoBlock, t: Long): Float {
        if (!onAt(p, t)) return 0f
        if (p.shot) {
            if (t < p.fromMs) return ((t - (p.fromMs - p.leadMs)).toFloat() / p.leadMs).coerceIn(0f, 1f)
            val into = if (p.inMs > 0) (t - p.fromMs).toFloat() / p.inMs else 1f
            val left = if (p.outMs > 0) (p.toMs - t).toFloat() / p.outMs else 1f
            return minOf(1f, into, left).coerceIn(0f, 1f)
        }
        if (!p.fade) return 1f
        val len = (p.toMs - p.fromMs).coerceAtLeast(1)
        val edge = minOf(FADE_MS, len / 2)
        return minOf(1f, (t - p.fromMs).toFloat() / edge, (p.toMs - t).toFloat() / edge).coerceIn(0f, 1f)
    }

    /** How far (0..1) the speaker has moved left for a photo beside them at [t]. */
    fun besideAmount(photos: List<PhotoBlock>, t: Long): Float =
        photos.filter { it.look == "beside" }.maxOfOrNull { showing(it, t) } ?: 0f

    /** The app's copies of the photos, read once each, no bigger than needed; as many as an eighth of the app's memory holds. */
    private val photoCache = object : android.util.LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt().coerceAtLeast(16 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap) = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    /** The photo at [path] if it was read already, else null at once (the preview draws it once [loadPhotos] has it): never reads a file. */
    fun photoIfLoaded(path: String): Bitmap? = photoCache.get(path)

    /** Reads the photos at [paths] that aren't read yet, in that order (the first are kept if they don't all fit). Off the main thread. */
    suspend fun loadPhotos(paths: List<String>): Int = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        paths.distinct().count { photoCache.get(it) == null && photoBitmap(it) != null }
    }

    /** The photo at [path], read now if it hasn't been (call off the main thread: the export does). */
    fun photoBitmap(path: String): Bitmap? {
        photoCache.get(path)?.let { return it }
        val b = runCatching {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= 1920) sample *= 2
            android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull() ?: return null
        photoCache.put(path, b)
        return b
    }

    /** Where a corner photo of [p] sits on a [w]×[h] frame, for a photo [pw]×[ph]. */
    fun cornerRect(p: PhotoBlock, w: Int, h: Int, pw: Int, ph: Int, lowerShowing: Boolean): RectF {
        val u = minOf(w, h) / 1080f
        val bw = w * when (p.size) { "s" -> 0.26f; "l" -> 0.46f; else -> 0.36f }
        var bh = bw * ph / pw.coerceAtLeast(1)
        val maxH = h * 0.6f
        val fw = if (bh > maxH) { bh = maxH; maxH * pw / ph.coerceAtLeast(1) } else bw
        val m = 48 * u
        // a lower third sits at the lower left: a photo below keeps clear of it
        val bottom = if (lowerShowing && p.corner == "bl") h - 260 * u else h - m
        val left = if (p.corner.endsWith("l")) m else w - m - fw
        val top = if (p.corner.startsWith("t")) m else bottom - bh
        return RectF(left, top, left + fw, top + bh)
    }

    /** Draws [photos] as they are at [t] on a [w]×[h] frame (under the words). Also used for the preview, with [photo] = [photoIfLoaded]. */
    fun drawPhotos(canvas: Canvas, w: Int, h: Int, photos: List<PhotoBlock>, t: Long, lowerShowing: Boolean, fill: Boolean = true,
                   photo: (String) -> Bitmap? = ::photoBitmap) {
        val u = minOf(w, h) / 1080f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (p in photos) {
            val a = showing(p, t)
            if (a <= 0f) continue
            val bmp = photo(p.path) ?: continue
            if (p.shot) { drawShot(canvas, w, h, p, bmp, a, t, fill); continue }
            val grow = if (p.zoom) 1f + 0.08f * ((t - p.fromMs).toFloat() / (p.toMs - p.fromMs).coerceAtLeast(1)).coerceIn(0f, 1f) else 1f
            val box = when (p.look) {
                "full" -> RectF(0f, 0f, w.toFloat(), h.toFloat())
                "beside" -> RectF(w * 0.52f + (1 - a) * w * 0.1f, h * 0.08f, w * 0.96f + (1 - a) * w * 0.1f, h * 0.92f)
                else -> cornerRect(p, w, h, bmp.width, bmp.height, lowerShowing)
            }
            val radius = if (p.look == "full") 0f else 14 * u
            canvas.withSave {
                if (p.look != "full") {
                    // a soft shadow and a thin white frame
                    paint.color = android.graphics.Color.argb((110 * a).toInt(), 0, 0, 0)
                    canvas.drawRoundRect(RectF(box.left, box.top + 6 * u, box.right, box.bottom + 10 * u), radius, radius, paint)
                    if (p.look == "corner") {
                        paint.color = android.graphics.Color.argb((255 * a).toInt(), 255, 255, 255)
                        canvas.drawRoundRect(RectF(box.left - 5 * u, box.top - 5 * u, box.right + 5 * u, box.bottom + 5 * u), radius + 4 * u, radius + 4 * u, paint)
                    }
                }
                val clip = android.graphics.Path().apply { addRoundRect(box, radius, radius, android.graphics.Path.Direction.CW) }
                canvas.clipPath(clip)
                if (p.look == "full") canvas.drawColor(android.graphics.Color.argb((255 * a).toInt(), 0, 0, 0))
                // fill the box, cropped from the middle, a little bigger while it zooms
                val scale = maxOf(box.width() / bmp.width, box.height() / bmp.height) * grow
                val dw = bmp.width * scale; val dh = bmp.height * scale
                val dst = RectF(box.centerX() - dw / 2, box.centerY() - dh / 2, box.centerX() + dw / 2, box.centerY() + dh / 2)
                paint.alpha = (255 * a).toInt()
                canvas.drawBitmap(bmp, null, dst, paint)
                paint.alpha = 255
            }
        }
    }

    /** A sound project's photo: over the whole frame, filled or fitted on black, zooming, its crop where it was dragged. */
    private fun drawShot(canvas: Canvas, w: Int, h: Int, p: PhotoBlock, bmp: Bitmap, a: Float, t: Long, fill: Boolean) {
        val grow = if (p.zoom) 1f + 0.08f * ((t - p.fromMs).toFloat() / (p.toMs - p.fromMs).coerceAtLeast(1)).coerceIn(0f, 1f) else 1f
        // the whole picture, black and photo together, so much of it: a dissolve mixes the two evenly
        val count = canvas.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (255 * a).toInt())
        canvas.drawColor(android.graphics.Color.BLACK)
        val sx = w.toFloat() / bmp.width; val sy = h.toFloat() / bmp.height
        val scale = if (fill) maxOf(sx, sy) else minOf(sx, sy)
        val dw = bmp.width * scale; val dh = bmp.height * scale
        val left = (w - dw) * (p.fx + 1f) / 2f; val top = (h - dh) * (p.fy + 1f) / 2f
        canvas.scale(grow, grow, w / 2f, h / 2f)
        canvas.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restoreToCount(count)
    }

    /**
     * Draws [words] on a [w]×[h] frame, as [WordsLayout] places them: titles near the top, lower thirds at the lower left, texts in
     * the middle, or where their [WordBlock.x], [WordBlock.y] and [WordBlock.scale] say. Long words wrap (88% of the frame's width,
     * 3 lines) and then shrink; nothing is drawn outside the frame. The one drawing for the preview and the finished video.
     */
    fun drawWords(canvas: Canvas, w: Int, h: Int, words: List<WordBlock>) {
        val u = minOf(w, h) / 1080f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val metrics = PaintMetrics()
        val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (b in words) {
            val laid = WordsLayout.layout(b, w, h, metrics) ?: continue
            for (band in laid.bands) {
                if (band.bg != 0) {
                    bandPaint.color = band.bg
                    canvas.drawRoundRect(RectF(band.box.left, band.box.top, band.box.right, band.box.bottom), band.radius, band.radius, bandPaint)
                    paint.clearShadowLayer()
                } else paint.setShadowLayer(6 * u, 0f, 2 * u, android.graphics.Color.argb(200, 0, 0, 0))
                paint.color = band.ink
                for (line in band.lines) {
                    paint.typeface = if (line.bold) BOLD else Typeface.DEFAULT
                    paint.textSize = line.size
                    canvas.drawText(line.text, line.x, line.baseline, paint)
                }
            }
            paint.clearShadowLayer()
        }
    }

    /** Where each of [words] is on a [w]×[h] frame, the same as [drawWords] puts it (for touching them); ones with nothing to show are left out. */
    fun wordRects(w: Int, h: Int, words: List<WordBlock>): List<Pair<WordBlock, RectF>> {
        val metrics = PaintMetrics()
        return words.mapNotNull { b -> WordsLayout.layout(b, w, h, metrics)?.let { b to RectF(it.box.left, it.box.top, it.box.right, it.box.bottom) } }
    }

    private val BOLD: Typeface by lazy { Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }

    /** What a Paint says about text, for [WordsLayout]. */
    private class PaintMetrics : WordsLayout.Metrics {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private fun set(size: Float, bold: Boolean): Paint { paint.typeface = if (bold) BOLD else Typeface.DEFAULT; paint.textSize = size; return paint }
        override fun width(text: String, size: Float, bold: Boolean) = set(size, bold).measureText(text)
        override fun ascent(size: Float, bold: Boolean) = set(size, bold).fontMetrics.ascent
        override fun descent(size: Float, bold: Boolean) = set(size, bold).fontMetrics.descent
    }
}
