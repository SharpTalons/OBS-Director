package dev.sharptalons.obsdirector.audio

import android.content.Context
import dev.sharptalons.obsdirector.core.AppLog
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * The real waveform of a sound or video file: its loudest sample every [Waveform.BIN_MS], worked
 * out once and kept on the phone, so Clip Studio draws it straight away the next time. The kept
 * copy goes when the file changes (another length or date) or is no longer there.
 */
object PeaksCache {
    private val memory = HashMap<String, FloatArray>()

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
        return cached(context, "clip:${r.file}|${c.id}|$fromMs-$toMs|${c.repairedFile}|${c.ownFile}") { compute() }
    }

    private fun cached(context: Context, key: String, work: () -> FloatArray): FloatArray {
        synchronized(memory) { memory[key]?.let { return it } }
        val dir = File(context.cacheDir, "peaks").apply { mkdirs() }
        val kept = File(dir, Integer.toHexString(key.hashCode()) + ".bin")
        val read = runCatching {
            DataInputStream(kept.inputStream().buffered()).use { inp ->
                if (inp.readUTF() != key) null else FloatArray(inp.readInt()) { inp.readFloat() }
            }
        }.getOrNull()
        val out = read ?: work().also { p ->
            runCatching {
                DataOutputStream(kept.outputStream().buffered()).use { o -> o.writeUTF(key); o.writeInt(p.size); p.forEach { o.writeFloat(it) } }
            }.onFailure { AppLog.w("peaks", "Couldn't keep a waveform: ${it.message}") }
        }
        synchronized(memory) { if (memory.size > 24) memory.clear(); memory[key] = out }
        return out
    }

    /** The loudest sample in every 10 ms of [file]'s first [lengthMs], read 10 s at a time. */
    private fun work(file: File, lengthMs: Long): FloatArray {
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
        val sorted = peaks.sorted()
        return sorted[((sorted.size - 1) * 0.98).toInt()].coerceAtLeast(0.02f)
    }
}
