package dev.sharptalons.obsdirector.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Each entry's loudness in a small file of its own (filesDir/loudness), not as text in recordings.json: a 5 hour session
 * has 190,000 values, and the list is read when the app opens and written every few seconds while a session runs.
 * A file is a version byte, the count, then each value (0..1) in 16 bits.
 */
internal class LoudnessFiles(private val dir: File) {
    /** what is in each entry's file now: the very list it was written from (or read as) */
    private val written = HashMap<String, List<Float>>()

    internal fun fileOf(entry: String): File {
        val safe = entry.replace(Regex("[^A-Za-z0-9._-]"), "_")
        // a name that had to be changed carries a mark of its own, so two never share a file
        return File(dir, (if (safe == entry) safe else "$safe-${Integer.toHexString(entry.hashCode())}") + ".bin")
    }

    /**
     * [list] as it was read from the JSON, with each entry's loudness from its file. Values still in the JSON (written
     * before 0.38, or because the file couldn't be written) are the newer ones and stay.
     */
    @Synchronized
    fun read(list: List<Recording>): List<Recording> = list.map { r ->
        if (r.envelope.isNotEmpty()) r else readOne(r.file)?.asList()?.let { written[r.file] = it; r.copy(envelope = it) } ?: r
    }

    fun readOne(entry: String): FloatArray? = runCatching {
        val f = fileOf(entry)
        if (!f.exists()) return null
        DataInputStream(f.inputStream().buffered()).use { inp ->
            if (inp.readByte() != VERSION) return null
            val n = inp.readInt()
            if (n < 0 || f.length() != 5L + 2L * n) return null
            val bytes = ByteArray(n * 2).also { inp.readFully(it) }
            FloatArray(n) { (((bytes[it * 2].toInt() and 255) shl 8) or (bytes[it * 2 + 1].toInt() and 255)) / 65535f }
        }
    }.getOrNull()

    /**
     * Writes the files of the entries whose loudness changed, and returns [list] as the JSON is to hold it: without the
     * values of every entry whose file has them. One that couldn't be written keeps them in the JSON.
     */
    @Synchronized
    fun write(list: List<Recording>): List<Recording> = list.map { r ->
        if (r.envelope.isEmpty()) return@map r
        if (written[r.file] !== r.envelope) {
            if (writeOne(r.file, r.envelope)) written[r.file] = r.envelope else written.remove(r.file)
        }
        if (written[r.file] === r.envelope) r.copy(envelope = emptyList()) else r
    }

    private fun writeOne(entry: String, values: List<Float>): Boolean = runCatching {
        dir.mkdirs()
        val out = fileOf(entry)
        val tmp = File(dir, out.name + ".tmp")
        val bytes = ByteArray(values.size * 2)
        var i = 0
        for (v in values) {
            val x = (v.coerceIn(0f, 1f) * 65535f + 0.5f).toInt()
            bytes[i++] = (x shr 8).toByte(); bytes[i++] = x.toByte()
        }
        java.io.FileOutputStream(tmp).use { raw ->
            DataOutputStream(raw).let { o -> o.writeByte(VERSION.toInt()); o.writeInt(values.size); o.write(bytes); o.flush() }
            raw.fd.sync()
        }
        tmp.renameTo(out)
    }.getOrDefault(false)

    /**
     * Removes the files of entries that aren't in [list] any more. Only for a list that can be trusted. [gone] are the
     * entries the person deleted; [keep] names what a rescue couldn't account for and leaves be.
     */
    @Synchronized
    fun sweep(list: List<Recording>, gone: Set<String> = emptySet(), keep: Set<String> = emptySet()) {
        val used = list.map { fileOf(it.file).name }.toSet()
        written.keys.retainAll(list.map { it.file }.toSet())
        val goneNames = gone.map { fileOf(it).name }.toSet()
        val files = dir.listFiles().orEmpty()
        val (explained, unexplained) = files.filter { it.name !in used && "loudness/${it.name}" !in keep }
            .partition { it.name in goneNames || it.name.endsWith(".tmp") }
        Sweeps.clear("loudness", files.size, explained, unexplained)
    }

    private companion object { const val VERSION: Byte = 1 }
}
