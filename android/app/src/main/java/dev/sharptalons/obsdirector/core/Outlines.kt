package dev.sharptalons.obsdirector.core

import android.content.Context
import android.os.PowerManager
import android.os.Process
import dev.sharptalons.obsdirector.audio.PeaksCache
import dev.sharptalons.obsdirector.ui.fileEnvelope
import dev.sharptalons.obsdirector.ui.roughPeaks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.CRC32
import kotlin.math.sqrt

/**
 * The outline of a clip's or a recording's sound from [fromMs] to [toMs]: at most [Outlines.MOST] values, a byte each (the
 * square root of the loudest sample, so quiet parts keep their shape; 255: nothing is known there, which is not silence).
 * [stamp] says what it was made from; [sound]: from the sound itself, not the loudness kept while recording. [done]: all
 * that can be read now was read. No values: there is no sound.
 */
class Outline(val stamp: String, val sound: Boolean, val fromMs: Long, val toMs: Long, val bytes: ByteArray, val done: Boolean = true) {
    /** the loudest sample (0..1) in each stretch; below zero where nothing is known */
    val peaks: FloatArray by lazy {
        FloatArray(bytes.size) { val b = bytes[it].toInt() and 255; if (b == UNKNOWN) -1f else (b / 254f).let { v -> v * v } }
    }
    internal companion object { const val UNKNOWN = 255 }
}

/** The outlines as files in filesDir/waveforms, one each, and all of them in memory once [load] has read them. */
class OutlineStore(private val dir: File?) {
    private val all = java.util.concurrent.ConcurrentHashMap<String, Outline>()
    val size: Int get() = all.size
    operator fun get(key: String): Outline? = all[key]
    /** what a read failed for in this run of the app ("key stamp"): tried again at the next start */
    internal val failed: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** A damaged file is left out, so it is made again. */
    fun load() {
        for (f in dir?.listFiles().orEmpty()) {
            if (!f.name.endsWith(END)) continue
            runCatching {
                val whole = f.readBytes()
                val body = whole.size - 4
                val crc = CRC32().apply { update(whole, 0, body) }.value.toInt()
                check(DataInputStream(ByteArrayInputStream(whole, body, 4)).readInt() == crc)
                val inp = DataInputStream(ByteArrayInputStream(whole, 0, body))
                check(inp.readByte() == VERSION)
                val key = inp.readUTF()
                val stamp = inp.readUTF()
                val sound = inp.readBoolean()
                val done = inp.readBoolean()
                val from = inp.readLong()
                val to = inp.readLong()
                val n = inp.readInt()
                check(n in 0..Outlines.MOST)
                all.putIfAbsent(key, Outline(stamp, sound, from, to, ByteArray(n).also { inp.readFully(it) }, done))
            }
        }
    }

    fun put(key: String, o: Outline) {
        all[key] = o
        val folder = dir ?: return
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeByte(VERSION.toInt()); writeUTF(key); writeUTF(o.stamp); writeBoolean(o.sound); writeBoolean(o.done); writeLong(o.fromMs); writeLong(o.toMs)
            writeInt(o.bytes.size); write(o.bytes)
        }
        val body = out.toByteArray()
        val crc = CRC32().apply { update(body) }.value.toInt()
        val name = key.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60) + "-" + key.hashCode().toUInt().toString(16) + END
        SafeWrite.write(File(folder, name)) { it.write(body); DataOutputStream(it).writeInt(crc) }
    }

    private companion object { const val VERSION: Byte = 2; const val END = ".wave" }
}

/**
 * Waveforms ready before they are asked for. Every clip and recording has an outline: from the loudness the phone kept, which
 * costs nothing and is done at once, else from the sound, one at a time at low priority, held back while monitoring, exporting
 * or saving battery. The ones on screen go first.
 */
object Outlines {
    const val MOST = 1000

    fun clipKey(clipId: String) = "clip:$clipId"
    fun obsKey(file: String) = "obs:$file"
    fun keptKey(entry: String) = "rec:$entry"

    /** [values] in at most [MOST] stretches, each its loudest; unknown (below zero) only where all of it is. */
    fun pool(values: FloatArray): FloatArray = if (values.size <= MOST) values else FloatArray(MOST) { k ->
        val a = (k.toLong() * values.size / MOST).toInt()
        var p = values[a]
        for (i in a + 1 until ((k + 1L) * values.size / MOST).toInt()) p = maxOf(p, values[i])
        p
    }

    /** The outline of [peaks]; null [peaks]: there is no sound. */
    fun outline(peaks: FloatArray?, stamp: String, sound: Boolean, fromMs: Long, toMs: Long, done: Boolean = true): Outline {
        val v = peaks?.let(::pool) ?: FloatArray(0)
        return Outline(stamp, sound, fromMs, toMs,
            ByteArray(v.size) { (if (v[it] < 0f) Outline.UNKNOWN else (sqrt(v[it].coerceAtMost(1f)) * 254f + 0.5f).toInt()).toByte() }, done)
    }

    /** A sound file that holds [fromMs]..[toMs] of a recording and begins at [atMs] of it; [read] gives its peaks every 10 ms. */
    class Piece(val fromMs: Long, val toMs: Long, val atMs: Long, val read: () -> FloatArray?)

    /** What was put together, every 100 ms (below zero: unknown), and whether a file that is there couldn't be read. */
    class Merged(val values: FloatArray, val failed: Boolean) {
        val known: Int get() = values.count { it >= 0f }
    }

    /**
     * [lengthMs] of sound from the kept loudness ([loud], as peaks every 100 ms, below zero where not known), then from
     * [pieces] in order, each read only where something is still unknown.
     */
    fun merge(lengthMs: Long, loud: FloatArray?, pieces: List<Piece>): Merged {
        val out = FloatArray((lengthMs / 100).toInt().coerceAtLeast(0)) { loud?.getOrNull(it) ?: -1f }
        var failed = false
        for (p in pieces) {
            val a = (p.fromMs / 100).toInt().coerceIn(0, out.size)
            val b = ((p.toMs + 99) / 100).coerceIn(0L, out.size.toLong()).toInt()
            if ((a until b).none { out[it] < 0f }) continue
            val peaks = p.read()
            // nothing, or it gave out well before its end: not finished with
            if (peaks == null || peaks.isEmpty()) { failed = true; continue }
            if (peaks.size * 10L < p.toMs - p.atMs - 2_000) failed = true
            for (i in a until b) {
                if (out[i] >= 0f) continue
                val from = (i * 100L - p.atMs) / 10
                var top = -1f
                for (j in maxOf(0L, from) until minOf(peaks.size.toLong(), from + 10)) top = maxOf(top, peaks[j.toInt()])
                out[i] = top
            }
        }
        return Merged(out, failed)
    }

    /** The loudness kept while recording, as peaks; silence to the last digit says nothing was measured there. */
    private fun measured(env: FloatArray): FloatArray = FloatArray(env.size) { if (env[it] > 0f) env[it] * env[it] else -1f }

    /** [peaks] (100 ms each) with 3 s and more of silence to the last digit marked unknown: nothing was measured there. */
    private fun gaps(peaks: FloatArray): FloatArray {
        var a = 0
        while (a < peaks.size) {
            if (peaks[a] != 0f) { a++; continue }
            var b = a
            while (b < peaks.size && peaks[b] == 0f) b++
            if (b - a >= 30) peaks.fill(-1f, a, b)
            a = b
        }
        return peaks
    }

    /** The entry's stretches in recording [file]: (entry's time from, to, the recording's time at from). */
    private fun stretches(r: Recording, file: String) = r.obsSpans().filter { it.file == file }

    /**
     * Every sound file on this phone that holds some of recording [o], best first: the sessions' pieces, the recording's
     * [aac], then the clips' own copies at their places. [peaks] reads a file of the given length.
     */
    fun pieces(dir: File, o: ObsRecording, recs: List<Recording>, aac: File?, peaks: (File, Long) -> FloatArray?): List<Piece> {
        val out = ArrayList<Piece>()
        fun add(r: Recording, file: File, from: Long, to: Long) {
            if (to <= from || !file.isFile) return
            for (s in stretches(r, o.file)) {
                val a = maxOf(from, s.fromMs); val b = minOf(to, s.toMs)
                if (b > a) out += Piece(s.obsStartMs + a - s.fromMs, s.obsStartMs + b - s.fromMs, s.obsStartMs + from - s.fromMs) { peaks(file, to - from) }
            }
        }
        for (r in recs) for (s in r.audioSegments()) if (s.endMs < Long.MAX_VALUE / 8) add(r, File(File(dir, "sessions"), s.name), s.startMs, s.endMs)
        if (aac?.isFile == true) out += Piece(0, o.durationMs, 0) { peaks(aac, o.durationMs) }
        for (r in recs) for (c in r.clips) {
            // a clip whose place is only a guess says nothing about that place
            if (c.unplaced) continue
            if (c.ownFile.isNotEmpty()) add(r, File(File(dir, "clipaudio"), c.ownFile), c.ownFromMs, c.ownToMs)
            if (c.repairedFile.isNotEmpty()) add(r, File(File(dir, "repaired"), c.repairedFile), c.repairedFromMs, c.repairedToMs)
        }
        return out
    }

    /** Which of those files are there, so a recording is looked at again when one comes. */
    fun signature(dir: File, o: ObsRecording, recs: List<Recording>, aac: File?): String {
        var n = 0; var bytes = 0L
        fun count(f: File) { val l = f.length(); if (l > 0) { n++; bytes += l } }
        for (r in recs) {
            for (s in r.audioSegments()) count(File(File(dir, "sessions"), s.name))
            for (c in r.clips) {
                if (c.ownFile.isNotEmpty()) count(File(File(dir, "clipaudio"), c.ownFile))
                if (c.repairedFile.isNotEmpty()) count(File(File(dir, "repaired"), c.repairedFile))
            }
        }
        return "aac ${aac?.length() ?: 0}, $n files $bytes"
    }

    /** One outline that should be there. [loud] costs nothing; [sound] reads the audio; [sig]: what audio there is to read. */
    class Want(val key: String, val stamp: String, val fromMs: Long, val toMs: Long,
               val loud: () -> FloatArray?, val sound: () -> Read?, val sig: () -> String, val whole: Boolean = false, val name: String = "")

    /** What reading the sound gave. */
    class Read(val peaks: FloatArray?, val failed: Boolean)

    fun wants(recs: List<Recording>, obs: List<ObsRecording>, envelope: (Recording) -> List<Float>, mended: (Clip, List<Float>) -> List<Float>,
              clipSound: (Recording, Clip) -> FloatArray?, clipSig: (Recording, Clip) -> String,
              pieces: (ObsRecording, List<Recording>) -> List<Piece>, sig: (ObsRecording, List<Recording>) -> String): List<Want> {
        val out = ArrayList<Want>()
        for (r in recs) for (c in r.clips) if (c.endMs > c.startMs) out += Want(clipKey(c.id),
            "${c.startMs}-${c.endMs}|${c.audioSource}|${c.repairedFile}|${c.repairedFromMs}" + (if (c.fromOwn) "|${c.ownFile}|${c.ownFromMs}" else "") +
                if (r.obs.any { it.swapped }) "|${r.segments.lastOrNull()?.name}" else "",
            c.startMs, c.endMs,
            loud = {
                // a clip whose place is a guess has only its own copy to go by
                if (c.fromOwn) null else mended(c, envelope(r)).takeIf { it.size * 100L >= c.endMs - 1000 }?.let { roughPeaks(it, c.startMs, c.endMs) }?.let(::gaps)
            },
            sound = {
                val p = clipSound(r, c)?.takeIf { p -> p.any { it > 0f } }
                // nothing from files that are there: the decoder's doing, not silence
                Read(p, p == null && clipSig(r, c).isNotEmpty())
            }, sig = { clipSig(r, c) })
        for (o in obs) {
            if (o.live) continue
            val of = recs.filter { stretches(it, o.file).isNotEmpty() }
            // only the loudness inside this recording: a session that goes on after it doesn't change its outline
            val stamp = "${o.durationMs}|" + of.joinToString(";") { r ->
                val spans = stretches(r, o.file)
                "${r.file}:${minOf(r.envelope.size.toLong(), spans.maxOf { it.toMs } / 100)}:${spans.hashCode()}"
            } + "|" + sig(o, of)
            var files: Merged? = null
            fun loud(): FloatArray? = fileEnvelope(o.durationMs, of.map { r ->
                envelope(r) to stretches(r, o.file).map { Triple(it.fromMs, it.toMs, it.obsStartMs) }
            })?.let(::measured)
            out += Want(obsKey(o.file), stamp, 0, o.durationMs, loud = { loud() },
                sound = { merge(o.durationMs, loud(), pieces(o, of)).let { m -> files = m; Read(m.values.takeIf { m.known > 0 } ?: m.values, m.failed) } },
                sig = { "" }, whole = true, name = o.file)
        }
        for (r in recs) {
            if (!r.session || r.live || r.obs.isNotEmpty()) continue
            val length = r.durationMs.takeIf { it > 0 } ?: r.segments.maxOfOrNull { it.endMs } ?: continue
            // the session as a recording of its own, in its own time
            val own = r.copy(session = true, obs = listOf(ObsSpan(r.file, 0, length, 0)))
            val self = ObsRecording(r.file, r.startedAt, length, false)
            fun loud(): FloatArray? = envelope(r).takeIf { it.isNotEmpty() }?.let { e ->
                measured(FloatArray((length / 100).toInt()) { e.getOrElse(it) { 0f } })
            }
            out += Want(keptKey(r.file), "$length|${r.envelope.size}|" + sig(self, listOf(own)), 0, length, loud = { loud() },
                sound = { merge(length, loud(), pieces(self, listOf(own))).let { Read(it.values, it.failed) } },
                sig = { "" }, whole = true, name = r.file)
        }
        return out
    }

    /**
     * Makes what of [wants] isn't in [store] as it should be: first all that loudness gives, then, while [may] says so, from the
     * sound. [first]: what is on screen. [made] is told after each stretch of work that changed something.
     */
    fun make(store: OutlineStore, wants: List<Want>, may: () -> Boolean, first: Set<String> = emptySet(), made: () -> Unit = {}) {
        fun current(w: Want): Boolean = store[w.key]?.let { it.stamp == w.stamp && it.bytes.isNotEmpty() && (it.done || "${w.key} ${w.stamp}" in store.failed) } == true
        val order = wants.sortedByDescending { it.key in first }
        val left = ArrayList<Pair<Want, FloatArray?>>()
        var changed = false
        for (w in order) {
            if (current(w)) continue
            val loud = runCatching { w.loud() }.getOrNull()
            val whole = loud != null && loud.none { it < 0f }
            if (!whole) left += w to loud
            // what is known already is shown meanwhile
            if (loud != null && loud.any { it >= 0f } && (whole || store[w.key]?.stamp != w.stamp)) {
                store.put(w.key, outline(loud, w.stamp, false, w.fromMs, w.toMs, done = whole)); changed = true
            }
        }
        if (changed) made()
        for ((w, loud) in left) {
            if (!may()) return
            // a clip looked for already with nothing there, and nothing new to look in
            val none = if (w.whole) w.stamp else "${w.stamp}|none:${runCatching { w.sig() }.getOrDefault("")}"
            if (!w.whole && store[w.key]?.let { it.stamp == none && (it.done || "${w.key} ${w.stamp}" in store.failed) } == true) continue
            val result = runCatching { w.sound() }
            result.exceptionOrNull()?.let { AppLog.w("waveforms", "Couldn't read a sound for its waveform: ${it.message}") }
            val read = result.getOrNull()
            if (read == null || read.failed) store.failed += "${w.key} ${w.stamp}"
            if (read == null) continue
            // no sound for a clip some of whose loudness is known: what is known stays
            val partly = !w.whole && read.peaks == null && loud != null && loud.any { it >= 0f }
            val empty = !w.whole && read.peaks == null && !partly
            store.put(w.key, outline(if (partly) loud else read.peaks, if (empty) none else w.stamp, !partly, w.fromMs, w.toMs, done = !read.failed))
            if (w.whole) say(w.name, read)
            made()
        }
    }

    /** One line for a recording whose waveform is left incomplete. */
    private fun say(name: String, read: Read) {
        val p = read.peaks ?: return
        val known = p.count { it >= 0f }
        if (p.isEmpty() || known >= p.size - p.size / 100 - 1) return
        AppLog.i("waveforms", "Waveform of $name: ${known * 100L / p.size}% known. " +
            if (read.failed) "Some sound files couldn't be read; they are tried again at the next start."
            else "This phone has no sound for the rest; it comes with the sound from the PC.")
    }

    // ------------------------------------------------------------- on the phone

    @Volatile private var store = OutlineStore(null)
    private val versionState = MutableStateFlow(0)
    /** goes up when outlines arrive */
    val version: StateFlow<Int> get() = versionState
    operator fun get(key: String): Outline? = store[key]

    private val wanted = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val again = Channel<Unit>(Channel.CONFLATED)
    private var power: PowerManager? = null

    /** A screen shows [key] and has no outline: it goes first. */
    fun want(key: String) { if (wanted.add(key)) again.trySend(Unit) }

    /** Whether reading sound is allowed now: not while monitoring, exporting or bringing a video, or saving battery. */
    private fun maySound(): Boolean = !Director.listening.value && Busy.now.value.isEmpty() && PhoneVideos.coming.value.isEmpty() &&
        !RescueRun.running.value && power?.isPowerSaveMode != true

    /** [load] at once, then whatever is missing, again as the list changes. */
    fun start(context: Context) {
        val app = context.applicationContext
        power = app.getSystemService(PowerManager::class.java)
        val kept = OutlineStore(File(app.filesDir, "waveforms"))
        store = kept
        val thread = java.util.concurrent.Executors.newSingleThreadExecutor { run -> Thread(run, "outlines") }
        val scope = CoroutineScope(SupervisorJob() + thread.asCoroutineDispatcher())
        scope.launch {
            val at = System.currentTimeMillis()
            kept.load()
            versionState.update { it + 1 }
            AppLog.i("waveforms", "${kept.size} waveforms read in ${System.currentTimeMillis() - at} ms.")
            // after the first screen is drawn
            kotlinx.coroutines.delay(1_500)
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            scope.launch { ClipStore.recordings.collect { again.trySend(Unit) } }
            scope.launch { SyncManager.syncs.collect { again.trySend(Unit) } }
            scope.launch { Director.aacJobs.collect { again.trySend(Unit) } }
            while (true) {
                runCatching { pass(app, kept) }.onFailure { AppLog.e("waveforms", "Making waveforms failed.", it) }
                // and now and then: monitoring or battery saver may have ended
                withTimeoutOrNull(20_000) { again.receive() }
            }
        }
    }

    private fun pass(app: Context, kept: OutlineStore) {
        if (!ClipStore.loadedOk) return
        val recs = ClipStore.recordings.value
        val obs = Director.obsRecordings(recs, Director.status.value)
        fun aac(o: ObsRecording) = Director.aacFile(o.file)
        val seen = wanted.toSet()
        // every read goes through the one place, so nothing is decoded twice and only one at a time
        fun <T> read(key: String, work: suspend () -> T): T = kotlinx.coroutines.runBlocking { work() }
        val wants = wants(recs, obs,
            envelope = { Director.liveEnvelope(it.file) ?: it.envelope }, mended = RepairManager::envelopeFor,
            clipSound = { r, c -> read(clipKey(c.id)) { PeaksCache.readClip(app, r, c, c.startMs, c.endMs, screen = clipKey(c.id) in seen) } },
            clipSig = { r, c -> Director.savedClipAudio(r, c, c.startMs, c.endMs).joinToString { "${it.first.name}:${it.first.length()}" } },
            pieces = { o, all -> pieces(app.filesDir, o, all, aac(o)) { f, ms -> read(f.name) { PeaksCache.read(app, f, ms, screen = obsKey(o.file) in seen || keptKey(o.file) in seen) } } },
            sig = { o, all -> signature(app.filesDir, o, all, aac(o)) })
        make(kept, wants, ::maySound, seen) { versionState.update { it + 1 } }
    }
}
