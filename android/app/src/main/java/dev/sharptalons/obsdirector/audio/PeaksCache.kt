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
    private val memory = HashMap<String, FloatArray>()
    private const val MOST_BYTES = 50L * 1024 * 1024
    @Volatile private var oldGone = false

    private fun keyOf(f: File) = "${f.absolutePath}|${f.length()}|${f.lastModified()}"

    /**
     * The waveform of [file]'s first [lengthMs], from memory, from the phone, or worked out now (call
     * off the main thread). [id] names what the sound is, for a file that is made again each time.
     */
    fun peaks(context: Context, file: File, lengthMs: Long, id: String = keyOf(file)): FloatArray {
        if (!file.exists() || lengthMs <= 0) return FloatArray(0)
        return cached(context, id + "|" + lengthMs) { work(file, lengthMs) }
    }

    /**
     * The waveform of a clip from [fromMs] to [toMs] of its recording, from the sound the phone
     * keeps for it (its own copy, the OBS copy once synced, or the session's sound). A clip still
     * being recorded is worked out afresh each time; any other is kept.
     */
    fun forClip(context: Context, r: dev.sharptalons.obsdirector.core.Recording, c: dev.sharptalons.obsdirector.core.Clip, fromMs: Long, toMs: Long): FloatArray {
        if (toMs <= fromMs) return FloatArray(0)
        fun compute(): FloatArray {
            val saved = dev.sharptalons.obsdirector.core.Director.savedClipAudio(r, c, fromMs, toMs)
            Waveform.whole(saved, fromMs, toMs)?.takeIf { p -> p.any { it > 0f } }?.let { return it }
            // chunk by chunk, when one pass got nothing
            val out = FloatArray(((toMs - fromMs) / Waveform.BIN_MS).toInt())
            var a = fromMs
            while (a < toMs) {
                val got = Waveform.chunk(dev.sharptalons.obsdirector.core.Director.savedClipAudio(r, c, a, a + Waveform.CHUNK_MS), a)
                if (got != null) for (i in got.indices) { val k = ((a - fromMs) / Waveform.BIN_MS).toInt() + i; if (k in out.indices) out[k] = got[i] }
                a += Waveform.CHUNK_MS
            }
            return out
        }
        if (r.live) return compute()
        return cached(context, keyOf(r, c, fromMs, toMs)) { compute() }
    }

    private fun keyOf(r: dev.sharptalons.obsdirector.core.Recording, c: dev.sharptalons.obsdirector.core.Clip, fromMs: Long, toMs: Long) =
        "clip:${r.file}|${c.id}|$fromMs-$toMs|${c.repairedFile}|${c.ownFile}" + if (c.fromOwn) "|${c.ownFromMs}" else ""

    /** [forClip]'s answer if it is in memory already, to draw in this same frame. */
    fun inMemory(r: dev.sharptalons.obsdirector.core.Recording, c: dev.sharptalons.obsdirector.core.Clip, fromMs: Long, toMs: Long): FloatArray? =
        synchronized(memory) { memory[keyOf(r, c, fromMs, toMs)] }

    private fun cached(context: Context, key: String, work: () -> FloatArray): FloatArray {
        synchronized(memory) { memory[key]?.let { return it } }
        // kept with the app's files (before 0.38: in the cache, which Android empties as it likes)
        if (!oldGone) { oldGone = true; File(context.cacheDir, "peaks").deleteRecursively() }
        val dir = File(context.filesDir, "peaks").apply { mkdirs() }
        val kept = File(dir, Integer.toHexString(key.hashCode()) + ".bin")
        val read = runCatching {
            DataInputStream(kept.inputStream().buffered()).use { inp ->
                if (inp.readUTF() != key) null else FloatArray(inp.readInt()) { inp.readFloat() }
            }
        }.getOrNull()?.takeIf { p -> p.any { it > 0f } } // silence may only be sound that wasn't there then
        val out = read ?: work().also { p ->
            runCatching {
                DataOutputStream(kept.outputStream().buffered()).use { o -> o.writeUTF(key); o.writeInt(p.size); p.forEach { o.writeFloat(it) } }
                trim(dir)
            }.onFailure { AppLog.w("peaks", "Couldn't keep a waveform: ${it.message}") }
        }
        synchronized(memory) { if (memory.size > 24) memory.clear(); memory[key] = out }
        return out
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
    private fun work(file: File, lengthMs: Long): FloatArray {
        PcmCodec.peaks(file, 0.0, lengthMs.toDouble())?.takeIf { p -> p.any { it > 0f } }?.let { return it }
        val out = ArrayList<Float>()
        var a = 0L
        while (a < lengthMs) {
            val b = minOf(lengthMs, a + Waveform.CHUNK_MS)
            val pcm = PcmCodec.decode(file, a.toDouble(), b.toDouble()) ?: break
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
