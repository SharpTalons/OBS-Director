package dev.sharptalons.obsdirector.audio

import dev.sharptalons.obsdirector.core.AudioSeg
import dev.sharptalons.obsdirector.core.Gap
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Quiet
import dev.sharptalons.obsdirector.core.Recording
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The phone's own copy of a session: everything it hears from OBS while connected, whether or not
 * OBS is recording. Clips are timed against it, so they work any time.
 *
 * - **Time:** milliseconds from the session's first sample, counted in samples (lost packets are
 *   filled with silence on the way in), so the saved audio and clip times always line up.
 * - **Audio:** AAC (ADTS, see [Adts]) in one-minute pieces ([SEGMENT_MS]), so a clip can be played moments after it
 *   is made; [flush] closes the piece being written when a clip needs it sooner.
 * - **Loudness:** one value per 100 ms, for the trimmer's picture and its pauses.
 * - **OBS:** which stretches OBS was recording ([ObsSpan]), from the recording flag and file time
 *   in each packet; a pause, a new file or a jump in file time starts a new stretch. The name comes
 *   from the status, which can be half a second behind the sound: at the start of a new recording
 *   the stretch waits without a name until the new one is heard of.
 *
 * [write] runs on the audio thread and never blocks it; finishing a piece happens on its own thread.
 */
class SessionCapture(val id: String, private val dir: File, private val saveAudio: Boolean, resumed: Recording? = null,
                     private val onSegment: () -> Unit) {

    companion object {
        const val SEGMENT_MS = 60_000L
        private const val PACKET_MS = AudioEngine.FRAMES_PER_PACKET * 1000L / AudioEngine.RATE
        /** how long a stretch waits for a new name before the one given is taken (OBS may write over a file of the same name) */
        private const val NAME_WAIT_MS = 5_000L
        /** a shorter time away than this isn't marked */
        private const val AWAY_MS = 1_000L
        private const val PER_WINDOW = AudioEngine.RATE / 10
    }

    private val lock = Any()
    @Volatile private var frames = 0L
    /** Session time of the newest sample, in ms. */
    val posMs: Long get() = frames * 1000 / AudioEngine.RATE

    private val envelope = ArrayList<Float>()
    private var windowPeak = 0
    private var windowFrames = 0

    private val spans = ArrayList<ObsSpan>()
    /** the stretch OBS is recording now; its file is "" while its name isn't known yet */
    private var open: ObsSpan? = null
    /** while [open] has no name: the old one that may still be given for it */
    private var oldName = ""
    private var lastName = ""

    private val segments = ArrayList<AudioSeg>()
    /** Guards the piece being written: the audio thread writes it, [flush] may close it. */
    private val recLock = Any()
    /** lost packets that couldn't be got back, in session time */
    private val gapLog = GapLog()
    private var recorder: SessionRecorder? = null
    private var recorderStart = 0L
    private var recorderName = ""
    private var segmentCount = 0
    @Volatile private var flushWanted = false
    @Volatile private var finished = false

    /** where the phone was away, in session time */
    private val away = ArrayList<Gap>()
    /** how many minutes of the loudness were found silent: the first sound is looked for from there */
    private var quietMinutes = 0
    private var heard = false

    // a session opened again carries on from what was saved of it
    init {
        if (resumed != null) {
            val length = maxOf(resumed.durationMs, resumed.segments.maxOfOrNull { it.endMs } ?: 0)
            frames = length * AudioEngine.RATE / 1000
            envelope.addAll(resumed.envelope.take((length / 100).toInt()))
            while (envelope.size < length / 100) envelope.add(Quiet.UNKNOWN)
            spans.addAll(resumed.obs)
            lastName = resumed.obs.maxByOrNull { it.toMs }?.file.orEmpty()
            segments.addAll(resumed.segments)
            gapLog.restore(resumed.sessionGaps)
            away.addAll(resumed.away)
            // a name once used is never used again, also one whose piece was let go
            val used = segments.map { it.name } + resumed.silence?.files.orEmpty() + dir.list().orEmpty().toList()
            segmentCount = used.filter { it.startsWith("$id-") && it.endsWith(".aac") }
                .maxOfOrNull { (it.removePrefix("$id-").removeSuffix(".aac").toIntOrNull() ?: -1) + 1 } ?: 0
        }
    }

    /** The phone was away for [ms]: the clock is put on by that, and the time marked as a gap. On the audio thread. */
    fun skip(ms: Long) {
        if (ms <= 0 || finished) return
        synchronized(recLock) {
            closeSegment(posMs)
            synchronized(lock) {
                endStretch()
                if (ms >= AWAY_MS) { away.add(Gap(posMs, ms)); gapLog.add(posMs, ms) }
                frames += ms * AudioEngine.RATE / 1000
                while (envelope.size < frames / PER_WINDOW) envelope.add(0f)
                windowPeak = 0; windowFrames = 0
            }
        }
    }

    fun away(): List<Gap> = synchronized(lock) { ArrayList(away) }

    /** Whether any sound has come yet, looked at a minute at a time. */
    fun heardSound(): Boolean = synchronized(lock) {
        while (!heard && quietMinutes * 600 < envelope.size) {
            val from = quietMinutes * 60_000L
            val to = minOf((quietMinutes + 1) * 60_000L, envelope.size * 100L)
            if (!Quiet.silent(envelope, from, to)) heard = true
            else if (to < from + 60_000) break
            else quietMinutes++
        }
        heard
    }

    /** Pieces let go as silent are no longer the session's. */
    fun forget(names: Set<String>) = synchronized(lock) { segments.removeAll { it.name in names }; Unit }

    /** One packet of the mix: [file] ("" when not known) and [fileMs] are what OBS says it is recording, if [recording]. */
    fun write(pcm: ShortArray, gap: Boolean, recording: Boolean, file: String, fileMs: Long) {
        if (finished) return
        val t = posMs

        // the stretches OBS is recording
        synchronized(lock) { stretch(t, recording, file, fileMs) }

        if (gap) synchronized(lock) { gapLog.add(t, PACKET_MS) }

        // loudness, one value per 100 ms
        var i = 0
        while (i + 1 < pcm.size) {
            val v = max(abs(pcm[i].toInt()), abs(pcm[i + 1].toInt()))
            if (v > windowPeak) windowPeak = v
            if (++windowFrames >= AudioEngine.RATE / 10) {
                synchronized(lock) { envelope.add(sqrt(windowPeak / 32768f)) }
                windowPeak = 0; windowFrames = 0
            }
            i += 2
        }

        // the audio, in pieces (the piece being written can also be closed by [flush], so under [recLock])
        synchronized(recLock) {
            if (saveAudio) {
                if (recorder != null && (flushWanted || t - recorderStart >= SEGMENT_MS)) closeSegment(t)
                val r = recorder ?: run {
                    recorderStart = t
                    recorderName = "$id-${"%03d".format(segmentCount++)}.aac"
                    SessionRecorder(File(dir, recorderName), t).also { it.start(); recorder = it }
                }
                r.write(pcm, t, gap)
            }
            flushWanted = false
            frames += pcm.size / 2
        }
    }

    private fun stretch(t: Long, recording: Boolean, file: String, fileMs: Long) {
        if (!recording) { endStretch(); return }
        if (file.isNotEmpty()) lastName = file
        val o = open
        val drift = if (o == null) 0L else fileMs - (o.fileStartMs + (t - o.fromMs))
        if (o == null || abs(drift) > 250) {
            // a new stretch. Its name isn't known yet when none is given, or when the file time went back and the
            // name given is still the one of the stretch before
            val wentBack = if (o != null) drift < 0 else spans.lastOrNull()?.let { fileMs < it.fileStartMs + (it.toMs - it.fromMs) - 1000 } == true
            val before = o?.file?.ifEmpty { oldName } ?: spans.lastOrNull()?.file.orEmpty()
            endStretch()
            oldName = if (wentBack) before else ""
            open = ObsSpan(if (file == oldName) "" else file, t, t + PACKET_MS, fileMs)
        } else open = when {
            // the new name takes the stretch from its first moment
            o.file.isEmpty() -> o.copy(toMs = t + PACKET_MS, file = if (file != oldName || t - o.fromMs >= NAME_WAIT_MS) file else "")
            file.isNotEmpty() && file != o.file -> { spans.add(o); ObsSpan(file, t, t + PACKET_MS, fileMs) }
            else -> o.copy(toMs = t + PACKET_MS)
        }
    }

    /** Puts the running stretch away; one that never got a name takes the last one given, or goes. */
    private fun endStretch() {
        open?.let { o -> (if (o.file.isEmpty()) o.copy(file = lastName) else o).takeIf { it.file.isNotEmpty() }?.let { spans.add(it) } }
        open = null
    }

    /** Hands the piece being written to its own thread to finish, and starts a new one with the next packet. */
    private fun closeSegment(end: Long) {
        val r = recorder ?: return
        val seg = AudioSeg(recorderName, recorderStart, end)
        recorder = null
        Thread({
            r.finish()
            synchronized(lock) { segments.add(seg); segments.sortBy { it.startMs } }
            onSegment()
        }, "obs-director-segment").start()
    }

    /** Audio finished up to this session time. */
    fun savedUntilMs(): Long = synchronized(lock) { segments.maxOfOrNull { it.endMs } ?: 0 }

    /**
     * Makes sure the audio up to [untilMs] is in finished pieces, closing the one being written if
     * it holds any of it. Blocks (call it off the main thread) for up to 3 s.
     */
    fun flush(untilMs: Long) {
        if (!saveAudio || savedUntilMs() >= untilMs) return
        flushWanted = true
        val deadline = System.currentTimeMillis() + 3000
        // Normally the next packet closes the piece. When no more are coming (the Wi-Fi dropped,
        // listening stopped), close it here: otherwise a clip ended by the drop has "no audio" until
        // the phone reconnects, though its sound is safely on disk.
        val nudgeAt = System.currentTimeMillis() + 250
        var nudged = false
        while (savedUntilMs() < minOf(untilMs, posMs) && System.currentTimeMillis() < deadline) {
            if (!nudged && System.currentTimeMillis() >= nudgeAt) {
                nudged = true
                synchronized(recLock) { if (flushWanted && recorder != null) { closeSegment(posMs); flushWanted = false } }
            }
            Thread.sleep(30)
        }
    }

    fun envelope(): List<Float> = synchronized(lock) { ArrayList(envelope) }
    /** Only values [from] until [to] of the loudness (clamped), so a screen showing a part doesn't copy the whole session. */
    fun envelope(from: Int, to: Int): List<Float> = synchronized(lock) { val a = from.coerceIn(0, envelope.size); ArrayList(envelope.subList(a, to.coerceIn(a, envelope.size))) }
    fun spans(): List<ObsSpan> = synchronized(lock) { spans + listOfNotNull(open?.takeIf { it.file.isNotEmpty() }) }
    /** As [spans], with the stretch OBS is still recording running on: a clip may reach a moment past what is written. */
    fun spansRunningOn(): List<ObsSpan> = synchronized(lock) { spans + listOfNotNull(open?.takeIf { it.file.isNotEmpty() }?.copy(toMs = Long.MAX_VALUE / 4)) }
    fun segments(): List<AudioSeg> = synchronized(lock) { ArrayList(segments) }
    fun sessionGaps(): List<Gap> = synchronized(lock) { gapLog.snapshot() }

    /** Ends the session: the last piece is finished and the last OBS stretch closed. Blocks briefly. */
    fun finish() {
        if (finished) return
        finished = true
        synchronized(lock) { endStretch() }
        synchronized(recLock) {
            recorder?.let { r ->
                r.finish()
                synchronized(lock) { segments.add(AudioSeg(recorderName, recorderStart, posMs)); segments.sortBy { it.startMs } }
            }
            recorder = null
        }
    }
}
