package dev.sharptalons.obsdirector.core

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import dev.sharptalons.obsdirector.audio.Loud
import kotlinx.coroutines.flow.update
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
import androidx.core.net.toUri
import kotlinx.serialization.Serializable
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
    private val exporting = kotlinx.coroutines.flow.MutableStateFlow<Set<Transformer>>(emptySet())
    /** the exports running now: captions wait for them */
    val running: kotlinx.coroutines.flow.StateFlow<Set<Transformer>> get() = exporting

    /** [t] has started: it counts until it ends or [stop] */
    internal fun follow(t: Transformer) {
        exporting.update { it + t }
        t.addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) = ended(t)
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) = ended(t)
        })
    }
    private fun ended(t: Transformer) = exporting.update { it - t }
    /** Stops an export: it says nothing more. */
    fun stop(t: Transformer?) { if (t != null) { t.cancel(); ended(t) } }

    /** the video's shape */
    enum class Shape(val label: String, val hint: String, private val full: Size, private val small: Size) {
        TALL("9:16", "Upright, for Status, Reels, Stories and Shorts.", Size(1080, 1920, 8_000_000), Size(720, 1280, 1_500_000)),
        PORTRAIT("3:4", "Upright, for feed posts.", Size(1080, 1440, 7_000_000), Size(720, 960, 1_300_000)),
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
    @Serializable
    data class Music(
        /** the song's file: the app's own copy (a path, or a file: uri); any uri still works */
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
        /** words as Clip Studio draws them (same drawing as its preview), over the video in the project's time; used with, or instead of, [words] */
        val wordBlocks: List<WordBlock> = emptyList(),
        /**
         * The project's parts (a sound project: path "" is the clip's own sound, which the audio file given to [start] holds from the
         * recording time soundFromMs on). When given they are the sound, and the video's length is theirs.
         */
        val parts: List<VideoPart> = emptyList(),
        /** the sounds as [Layers.audioPlan] lays them out, in place of [parts]' own and [music]; null: nothing is changed */
        val plan: List<Layers.Sound>? = null,
        /** how loud the clip's sound is, 0..1.5 */
        val soundVolume: Float = 1f,
        /** where each photo's crop sits (-1..1 across and down, as dragged in the preview) when it is filled; 0, 0 is the middle */
        val focus: List<Pair<Float, Float>> = emptyList(),
        /** the same for [cover] */
        val coverFocus: Pair<Float, Float> = 0f to 0f,
        /** a frame of its own instead of [shape]'s: a still picture takes its video's */
        val size: Size? = null,
        /** the clip's captions in the project's time (empty: none), drawn as [captionStyle] says */
        val captions: List<CaptionLine> = emptyList(),
        val captionStyle: CaptionStyle = CaptionStyle(),
        /** each second language that shows, with its own look */
        val moreCaptions: List<CaptionLayer> = emptyList(),
        /** what every sound is turned down by so that together they don't clip ([Layers.mixCurve]) */
        val mix: FloatArray = FloatArray(0),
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
     *
     * With [Options.parts] the sound is those parts laid end to end instead (and [soundMs] is ignored): a part
     * with the path "" is the clip's sound, [audio] from [soundFromMs] (the recording's time its first sample stands for);
     * [audio] may be null then and only the other parts and the song sound. Photos with a [Options.focus] are cut
     * to the frame first ([cropped], which is quicker when it was called off the main thread beforehand).
     */
    fun start(context: Context, options: Options, audio: File?, soundFromMs: Long, soundMs: Long, out: File, progress: (Int) -> Unit, done: (String?) -> Unit): Transformer {
        val o = cropped(context, options, File(context.cacheDir, "studio").apply { mkdirs() })
        val lengthMs = if (o.parts.isNotEmpty()) Cuts.total(o.parts) else soundMs
        val last = o.photos.lastIndex
        val size = o.size ?: o.shape.size(o.whatsApp)
        val items = o.photos.mapIndexed { i, uri ->
            val ms = o.durationsMs.getOrElse(i) { lengthMs / o.photos.size.coerceAtLeast(1) }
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
            // Clip Studio's words: the preview's own drawing, on the finished frame, in the project's time
            val mine = o.wordBlocks.filter { it.toMs > startMs && it.fromMs < startMs + ms }
            if (mine.isNotEmpty()) overlays += VideoEdit.Layers(mine, emptyList(), size.w, size.h, startMs)
            if (CaptionVideo.within(o.captions, o.moreCaptions, startMs, startMs + ms))
                overlays += CaptionVideo.Overlay(o.captions, o.captionStyle, size.w, size.h, startMs, o.moreCaptions)
            // the thumbnail, for the first tenth of a second of the video
            if (i == 0 && o.cover != null) overlays += Still(context, o.cover, size.w, size.h, o.fill, clock, COVER_US)
            if (overlays.isNotEmpty()) effects += OverlayEffect(overlays)
            EditedMediaItem.Builder(MediaItem.Builder().setUri(uri).setImageDurationMs(ms).build())
                .setFrameRate(30)
                .setEffects(Effects(emptyList(), effects))
                .build()
        }
        val sequences = ArrayList<EditedMediaItemSequence>()
        sequences += EditedMediaItemSequence.Builder(items).build()
        val m = o.music
        if (o.plan != null) sequences += soundSequences(o.plan, audio, soundFromMs, o.duck, mix = o.mix)
        else if (m == null || !m.only) {
            if (o.parts.isNotEmpty()) {
                partSounds(o.parts, o.soundVolume, { if (it.path.isEmpty()) soundFromMs else 0L }) { if (it.path.isEmpty()) audio else File(it.path) }
                    ?.let { sequences += it }
            } else if (audio != null) {
                val clip = MediaItem.Builder().setUri(Uri.fromFile(audio)).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(soundFromMs).setEndPositionMs(soundFromMs + lengthMs).build()).build()
                sequences += EditedMediaItemSequence.Builder(EditedMediaItem.Builder(clip)
                    .setEffects(Effects(if (o.soundVolume != 1f) listOf(Gain(o.soundVolume) { o.soundVolume }) else emptyList(), emptyList())).build()).build()
            }
        }
        if (m != null && o.plan == null) songSequence(m, o.duck, lengthMs)?.let { sequences += it }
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
        follow(transformer)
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

    /** the thumbnail shows for this long at the very start of a video */
    const val COVER_US = 100_000L

    /** [uri] (a song's, a thumbnail's) as a Uri: a plain path is a file of the app */
    fun uriOf(uri: String): Uri = if (uri.startsWith("/")) Uri.fromFile(File(uri)) else uri.toUri()

    /** How much of [fromMs]..[toMs] is before a file whose first sample stands for [fileFromMs]. */
    private fun lead(fromMs: Long, toMs: Long, fileFromMs: Long): Long = (fileFromMs - fromMs).coerceIn(0, maxOf(0, toMs - fromMs))

    /**
     * The sound of [parts] one after another at [level]: [file] of each (null: silence), whose first sample stands for [shift]
     * of it. Silence too before a file begins. Null: none of them is heard.
     */
    internal fun partSounds(parts: List<VideoPart>, level: Float, shift: (VideoPart) -> Long, file: (VideoPart) -> File?): EditedMediaItemSequence? {
        val sound = EditedMediaItemSequence.Builder(emptyList<EditedMediaItem>()).experimentalSetForceAudioTrack(true)
        var quiet = 0L
        var any = false
        for (p in parts) {
            val f = file(p)
            val late = if (f == null) p.lengthMs else lead(p.fromMs, p.toMs, shift(p))
            if (late >= p.lengthMs) { quiet += p.lengthMs; continue }
            if (quiet + late > 0) sound.addGap((quiet + late) * 1000)
            quiet = 0
            val item = MediaItem.Builder().setUri(Uri.fromFile(f)).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(p.fromMs + late - shift(p)).setEndPositionMs(p.toMs - shift(p)).build()).build()
            sound.addItem(EditedMediaItem.Builder(item).setRemoveVideo(true)
                .setEffects(Effects(listOf(Gain(level, p.lengthMs - late) { level }), emptyList())).build())
            any = true
        }
        if (quiet > 0) sound.addGap(quiet * 1000)
        return if (any) sound.build() else null
    }

    /**
     * [plan]'s sounds as rows of the export, as many as overlap, silence between them: each at its own level and fades, the
     * song lowered for speech by [duck]. A part with the path "" is [clipSound], whose first sample is at [clipSoundFromMs].
     */
    internal fun soundSequences(plan: List<Layers.Sound>, clipSound: File?, clipSoundFromMs: Long, duck: FloatArray,
                                hasSound: (String) -> Boolean = { true }, mix: FloatArray = FloatArray(0)): List<EditedMediaItemSequence> =
        Layers.rows(plan).mapNotNull { row ->
            val sound = EditedMediaItemSequence.Builder(emptyList<EditedMediaItem>()).experimentalSetForceAudioTrack(true)
            var end = 0L
            var any = false
            for (s in row) {
                val song = s.key == Layers.MUSIC
                val own = !song && s.path.isEmpty()
                // a video filmed without sound is silence in its row: it has nothing to give
                if (!song && !own && !hasSound(s.path)) continue
                val uri = if (song) uriOf(s.path) else Uri.fromFile(if (own) clipSound ?: continue else File(s.path))
                val shift = if (own) clipSoundFromMs else 0L
                val length = s.toMs - s.fromMs
                // a clip's sound can begin after its video does: silence for as long, then the file from its start
                val late = lead(s.fromMs, s.toMs, shift)
                if (late >= length) continue
                val from = s.atMs + late
                if (from > end) sound.addGap((from - end) * 1000)
                val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(s.fromMs + late - shift).setEndPositionMs(s.toMs - shift).build()).build()
                sound.addItem(EditedMediaItem.Builder(item).setRemoveVideo(true)
                    // (a file with less sound than its place is filled up with silence: nothing after it comes early)
                    .setEffects(Effects(listOf(Gain(s.gain, length - late) { t -> songGain(s, duck, from + t) * Layers.mixAt(mix, from + t) }), emptyList())).build())
                end = s.atMs + length
                any = true
            }
            if (any) sound.build() else null
        }

    private val sounds = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private fun mark(path: String) = File(path).let { "$path|${it.length()}|${it.lastModified()}" }

    /** Whether the file at [path] has sound, as [learnSounds] found; true when it hasn't been looked into. Opens nothing. */
    fun hasSound(path: String): Boolean = sounds[mark(path)] ?: true

    /** Looks into each file once, off the main thread, before an export is put together. */
    suspend fun learnSounds(paths: Collection<String>) = withContext(Dispatchers.IO) {
        for (path in paths.toSet()) if (path.isNotEmpty()) sounds.getOrPut(mark(path)) { probe(path) }
    }

    /** how a file is looked into; a test counts the looks */
    internal var probe: (String) -> Boolean = ::look

    private fun look(path: String): Boolean = runCatching {
        val x = android.media.MediaExtractor()
        try {
            x.setDataSource(path)
            x.trackCount == 0 || (0 until x.trackCount).any { x.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        } finally { x.release() }
    }.getOrDefault(true)

    /** How loud [s] is at project time [t]: its own level and fades, and lowered for speech where it is the song asked to be. */
    fun songGain(s: Layers.Sound, duck: FloatArray, t: Long): Float =
        s.gainAt(t) * if (s.duck && duck.isNotEmpty()) duck[(t / 10).toInt().coerceIn(0, duck.lastIndex)] else 1f

    /** The stretch of the song under a video [totalMs] long, its loudness following [musicGain]; null when the song has nothing there. */
    internal fun songSequence(m: Music, duck: FloatArray, totalMs: Long): EditedMediaItemSequence? {
        val end = minOf(m.lengthMs, m.startMs + totalMs)
        if (end <= m.startMs) return null
        val song = MediaItem.Builder().setUri(uriOf(m.uri)).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(m.startMs).setEndPositionMs(end).build()).build()
        return EditedMediaItemSequence.Builder(EditedMediaItem.Builder(song)
            .setRemoveVideo(true)
            .setEffects(Effects(listOf(Gain(m.volume) { t -> musicGain(m, duck, t, totalMs) }), emptyList()))
            .build()).build()
    }

    /**
     * [o] with every photo (and the cover) that has a [Options.focus] cut to the frame, as files in [dir] (made once, found again
     * by the next call). Blocking: call it off the main thread, ahead of [start], for a quick start.
     */
    fun cropped(context: Context, o: Options, dir: File): Options {
        if (!o.fill) return o
        val ratio = o.shape.ratio
        fun crop(uri: Uri, f: Pair<Float, Float>?): Uri = if (f == null || (f.first == 0f && f.second == 0f)) uri else precrop(context, uri, ratio, f.first, f.second, dir) ?: uri
        val photos = o.photos.mapIndexed { i, u -> crop(u, o.focus.getOrNull(i)) }
        val cover = o.cover?.let { crop(it, o.coverFocus) }
        return if (photos == o.photos && cover == o.cover) o else o.copy(photos = photos, cover = cover)
    }

    /** [uri] cut to [ratio] (width over height) round the part chosen by dragging ([fx], [fy] from -1 to 1), as a file in [dir]; null if it can't be read */
    fun precrop(context: Context, uri: Uri, ratio: Float, fx: Float, fy: Float, dir: File): Uri? = runCatching {
        val out = File(dir, "crop-${uri.hashCode()}-${(ratio * 1000).toInt()}-${(fx * 100).toInt()}-${(fy * 100).toInt()}.jpg")
        if (out.exists() && out.length() > 0) return@runCatching Uri.fromFile(out)
        val b = decodeSmall(context, uri, 2160f) ?: return@runCatching null
        val (w, h) = if (b.width.toFloat() / b.height > ratio) (b.height * ratio).toInt() to b.height else b.width to (b.width / ratio).toInt()
        val x = ((b.width - w) * (fx + 1f) / 2f).toInt().coerceIn(0, b.width - w)
        val y = ((b.height - h) * (fy + 1f) / 2f).toInt().coerceIn(0, b.height - h)
        out.outputStream().use { Bitmap.createBitmap(b, x, y, w, h).compress(Bitmap.CompressFormat.JPEG, 92, it) }
        Uri.fromFile(out)
    }.getOrNull()

    /** [uri] read no bigger than [longest] px */
    private fun decodeSmall(context: Context, uri: Uri, longest: Float): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            val s = longest / maxOf(info.size.width, info.size.height)
            if (s < 1f) d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()

    /** a small black picture (any frame size takes it), for a video with words but no photos */
    fun blackFrame(dir: File): Uri {
        val out = File(dir, "black.png")
        if (!out.exists()) {
            dir.mkdirs()
            out.outputStream().use { androidx.core.graphics.createBitmap(64, 64).apply { eraseColor(Color.BLACK) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return Uri.fromFile(out)
    }

    /**
     * Makes the video of a sound project [p] (its photos, parts, words, music, shape and thumbnail) into [out], as [start] does;
     * [clipSound] is the clip's sound file and [clipSoundFromMs] the recording's time its first sample stands for.
     * A project with no shape is made tall (9:16), the shape of Status and Reels.
     */
    fun startProject(context: Context, whole: StudioProject, clipSound: File?, clipSoundFromMs: Long, duck: FloatArray, out: File,
                     progress: (Int) -> Unit, done: (String?) -> Unit, captions: List<CaptionLine> = emptyList(),
                     more: List<CaptionLayer> = emptyList(), mix: FloatArray = FloatArray(0)): Transformer {
        // hidden lanes left out
        val p = Layers.visible(whole)
        val total = Cuts.total(p.parts)
        val dir = File(context.cacheDir, "studio").apply { mkdirs() }
        val photos = if (p.shots.isEmpty()) listOf(blackFrame(dir)) else p.shots.map { Uri.fromFile(File(it.path)) }
        val times = if (p.shots.isEmpty()) listOf(total) else durations(total, p.shots.map { it.weight })
        val options = Options(photos, times, p.shape ?: Shape.TALL, p.small, p.fill, p.zoom, p.between, "", p.music, duck,
            cover = p.cover.takeIf { it.isNotBlank() }?.let { uriOf(it) }, wordBlocks = p.words, parts = p.parts, soundVolume = p.soundVolume,
            focus = p.shots.map { it.fx to it.fy }, coverFocus = p.shots.firstOrNull { it.path == p.cover }?.let { it.fx to it.fy } ?: (0f to 0f),
            captions = if (p.captions.on) captions else emptyList(), captionStyle = p.captions, moreCaptions = more, mix = mix,
            // turned down together, the sounds are laid out from the plan
            plan = if (Layers.plansSound(whole) || mix.isNotEmpty()) Layers.audioPlan(whole) else null)
        return start(context, options, clipSound, clipSoundFromMs, total, out, progress, done)
    }

    /**
     * The song's loudness as it plays: [gainAt] for each moment (ms from the start of the stretch
     * used), worked out every 10 ms. 16-bit or float sound, any number of channels.
     */
    internal class Gain(private val level: Float = 1f, private val lengthMs: Long = 0, private val gainAt: (Long) -> Float) : BaseAudioProcessor() {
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
                    if (float) out.putFloat(Loud.apply(input.float, level, g))
                    // (up to 100% the sum is as it always was)
                    else if (level <= 1f) out.putShort((input.short * g).toInt().coerceIn(-32768, 32767).toShort())
                    else out.putShort((Loud.apply(input.short / 32768f, level, g) * 32767).toInt().coerceIn(-32768, 32767).toShort())
                }
                frames++
            }
            out.flip()
        }

        override fun onQueueEndOfStream() {
            val f = inputAudioFormat
            val short = lengthMs * f.sampleRate / 1000 - frames
            if (short <= 0) return
            val bytes = (short * f.channelCount * if (f.encoding == C.ENCODING_PCM_FLOAT) 4 else 2).toInt()
            val out = replaceOutputBuffer(bytes)
            // (the buffer is used again: filled with silence over whatever it held)
            repeat(bytes) { out.put(0) }
            out.flip()
            frames += short
        }

        override fun onFlush() { frames = 0 }
        override fun onReset() { frames = 0 }
    }

    /** a photo's own time: the first frame it sees is its 0 */
    internal class LocalClock {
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
    internal class Still(private val context: Context, private val uri: Uri, private val w: Int, private val h: Int,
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

    /** the name [name] (".mp4" added) would get in OBS Director › Clip Studio: itself, or with (2), (3)… if that is taken */
    fun freeName(context: Context, name: String): String = untaken(fileName(name), SavedFiles.takenNames(context, SavedFiles.STUDIO))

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
