package dev.sharptalons.obsdirector.audio

import android.content.Context
import dev.sharptalons.obsdirector.core.AppLog
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * The real waveform of a sound or video file: its loudest sample every [Waveform.BIN_MS], worked
 * out once and kept on the phone, so it is drawn straight away the next time. A file that changed
 * (another length or date) is worked out again; the oldest kept ones go when they take much room.
 */
object PeaksCache {
    /** the ones used last, up to [MOST_HELD] bytes of them */
    private val memory = LinkedHashMap<String, FloatArray>(64, 0.75f, true)
    private var held = 0L
    private const val MOST_HELD = 24L * 1024 * 1024
    private const val MOST_BYTES = 50L * 1024 * 1024
    @Volatile private var oldGone = false

    private fun keyOf(f: File) = "${f.absolutePath}|${f.length()}|${f.lastModified()}"

    /**
     * The waveform of [file]'s first [lengthMs], from memory, from the phone, or worked out now (call
     * off the main thread). [id] names what the sound is, for a file that is made again each time.
     */
    fun peaks(context: Context, file: File, lengthMs: Long, id: String = keyOf(file), go: () -> Boolean = { true }): FloatArray {
        if (!file.exists() || lengthMs <= 0) return FloatArray(0)
        return cached(context, id + "|" + lengthMs, lengthMs) { work(file, lengthMs, go) }
    }

    /** [peaks], read in the one place waveforms are read; [screen]: something shows it now. */
    suspend fun read(context: Context, file: File, lengthMs: Long, screen: Boolean = true): FloatArray =
        Reader.waves.read("file:${keyOf(file)}|$lengthMs", screen) { go -> peaks(context, file, lengthMs, go = go) }

    /** [forClip], read in the one place waveforms are read. */
    suspend fun readClip(context: Context, r: dev.sharptalons.obsdirector.core.Recording, c: dev.sharptalons.obsdirector.core.Clip,
                         fromMs: Long, toMs: Long, screen: Boolean = true): FloatArray =
        inMemory(r, c, fromMs, toMs) ?: Reader.waves.read(keyOf(r, c, fromMs, toMs), screen) { go -> forClip(context, r, c, fromMs, toMs, go) }

    /**
     * The waveform of a clip from [fromMs] to [toMs] of its recording, from the sound the phone
     * keeps for it (its own copy, the OBS copy once synced, or the session's sound). A clip still
     * being recorded is worked out afresh each time; any other is kept.
     */
    fun forClip(context: Context, r: dev.sharptalons.obsdirector.core.Recording, c: dev.sharptalons.obsdirector.core.Clip, fromMs: Long, toMs: Long,
                go: () -> Boolean = { true }): FloatArray {
        if (toMs <= fromMs) return FloatArray(0)
        fun compute(): FloatArray {
            val saved = dev.sharptalons.obsdirector.core.Director.savedClipAudio(r, c, fromMs, toMs)
            val at1 = Waveform.whole(saved, fromMs, toMs, go)
            at1?.takeIf { p -> p.any { it > 0f } }?.let { return it }
            var decoded = at1 != null
            // chunk by chunk, when one pass got nothing
            val out = FloatArray(((toMs - fromMs) / Waveform.BIN_MS).toInt())
            var a = fromMs
            while (a < toMs) {
                val got = Waveform.chunk(dev.sharptalons.obsdirector.core.Director.savedClipAudio(r, c, a, a + Waveform.CHUNK_MS), a, go)
                if (got != null) decoded = true
                if (got != null) for (i in got.indices) { val k = ((a - fromMs) / Waveform.BIN_MS).toInt() + i; if (k in out.indices) out[k] = got[i] }
                a += Waveform.CHUNK_MS
            }
            // nothing at all could be decoded: no values, which is not silence
            return if (decoded) out else FloatArray(0)
        }
        if (r.live) return compute()
        return cached(context, keyOf(r, c, fromMs, toMs)) { compute() }
    }

    private fun keyOf(r: dev.sharptalons.obsdirector.core.Recording, c: dev.sharptalons.obsdirector.core.Clip, fromMs: Long, toMs: Long) =
        "clip:${r.file}|${c.id}|$fromMs-$toMs|${c.repairedFile}|${c.ownFile}" + (if (c.fromOwn) "|${c.ownFromMs}" else "") +
            if (r.obs.any { it.swapped }) "|${r.segments.lastOrNull()?.name}" else ""

    /** [forClip]'s answer if it is in memory already, to draw in this same frame. */
    fun inMemory(r: dev.sharptalons.obsdirector.core.Recording, c: dev.sharptalons.obsdirector.core.Clip, fromMs: Long, toMs: Long): FloatArray? =
        synchronized(memory) { memory[keyOf(r, c, fromMs, toMs)] }

    /** Whether a waveform kept at [keptAt] is used: one that gave out before [lengthMs] is read again once a day, in case the reading had failed. */
    internal fun usable(size: Int, lengthMs: Long, keptAt: Long, now: Long): Boolean =
        size * Waveform.BIN_MS >= lengthMs - 2_000 || now - keptAt in 0 until 86_400_000L

    private fun cached(context: Context, key: String, lengthMs: Long = 0, work: () -> FloatArray): FloatArray {
        synchronized(memory) { memory[key]?.let { return it } }
        // kept with the app's files (before 0.38: in the cache, which Android empties as it likes)
        if (!oldGone) { oldGone = true; File(context.cacheDir, "peaks").deleteRecursively() }
        val dir = File(context.filesDir, "peaks").apply { mkdirs() }
        val kept = File(dir, Integer.toHexString(key.hashCode()) + ".bin")
        val read = runCatching {
            DataInputStream(kept.inputStream().buffered()).use { inp ->
                if (inp.readUTF() != key) null else FloatArray(inp.readInt()) { inp.readFloat() }
            }
        }.getOrNull()?.takeIf { p -> p.any { it > 0f } && usable(p.size, lengthMs, kept.lastModified(), System.currentTimeMillis()) } // silence may only be sound that wasn't there then
        val out = read ?: work().also { p ->
            runCatching {
                DataOutputStream(kept.outputStream().buffered()).use { o -> o.writeUTF(key); o.writeInt(p.size); p.forEach { o.writeFloat(it) } }
                trim(dir)
            }.onFailure { AppLog.w("peaks", "Couldn't keep a waveform: ${it.message}") }
        }
        hold(key, out)
        return out
    }

    private fun hold(key: String, peaks: FloatArray) = synchronized(memory) {
        held += peaks.size * 4L - (memory.put(key, peaks)?.size ?: 0) * 4L
        val oldest = memory.entries.iterator()
        while (held > MOST_HELD && memory.size > 1) { held -= oldest.next().value.size * 4L; oldest.remove() }
    }

    /** Keeps the folder under [MOST_BYTES]: the oldest go first. */
    private fun trim(dir: File) {
        val files = dir.listFiles() ?: return
        var all = files.sumOf { it.length() }
        for (f in files.sortedBy { it.lastModified() }) {
            if (all <= MOST_BYTES) break
            all -= f.length()
            f.delete()
        }
    }

    /** The loudest sample in every 10 ms of [file]'s first [lengthMs]: in one pass, else 10 s at a time. */
    private fun work(file: File, lengthMs: Long, go: () -> Boolean): FloatArray {
        PcmCodec.peaks(file, 0.0, lengthMs.toDouble(), go)?.takeIf { p -> p.any { it > 0f } }?.let { return it }
        val out = ArrayList<Float>()
        var a = 0L
        while (a < lengthMs) {
            val b = minOf(lengthMs, a + Waveform.CHUNK_MS)
            val pcm = PcmCodec.decode(file, a.toDouble(), b.toDouble(), go) ?: break
            Waveform.peaks(pcm).forEach { out += it }
            a = b
        }
        return out.toFloatArray()
    }

    /** What the loudest bars are scaled to: nearly the loudest of [peaks], so one bang doesn't flatten the rest. */
    fun scale(peaks: FloatArray): Float {
        if (peaks.isEmpty()) return 1f
        val sorted = peaks.copyOf().also { it.sort() }
        return sorted[((sorted.size - 1) * 0.98).toInt()].coerceAtLeast(0.02f)
    }
}
