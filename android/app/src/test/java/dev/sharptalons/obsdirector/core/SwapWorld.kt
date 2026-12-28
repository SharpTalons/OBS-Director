package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.SoundCodec
import dev.sharptalons.obsdirector.audio.SoundOut
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * A made-up morning for the swap's tests: one mix in "wall" time, heard by the phone while connected and recorded by OBS,
 * whose copy runs a little late. Sound files are raw 16-bit stereo, so what comes out can be compared sample for sample.
 */
object Mix {
    const val PER_MS = 48

    /** the mix at wall frame [f]: noise whose loudness changes every 100 ms, so there is one way it lines up */
    fun at(f: Long): Short {
        fun hash(x: Long): Long {
            var v = x * -0x61c8864680b583ebL
            v = (v xor (v ushr 30)) * -0x40a7b892e31b1a47L
            return v xor (v ushr 31)
        }
        val loud = 1500 + Math.floorMod(hash(Math.floorDiv(f, 4800L) + 99), 9000L)
        return (Math.floorMod(hash(f), 2 * loud + 1) - loud).toShort()
    }

    fun write(file: File, frames: Long, sample: (Long) -> Short) {
        file.parentFile?.mkdirs()
        file.outputStream().buffered().use { out ->
            var f = 0L
            val chunk = ByteBuffer.allocate(4 * 48_000).order(ByteOrder.LITTLE_ENDIAN)
            while (f < frames) {
                chunk.clear()
                while (chunk.hasRemaining() && f < frames) { val v = sample(f++); chunk.putShort(v); chunk.putShort(v) }
                out.write(chunk.array(), 0, chunk.position())
            }
        }
    }
}

/** [SoundCodec] over raw files. [delay]: the frames of silence its encoder puts in front, as a phone's does. */
open class RawCodec(private val delay: Int = 0) : SoundCodec {
    override fun decode(file: File, fromMs: Double, toMs: Double): ShortArray? {
        if (!file.isFile) return null
        val frames = ((toMs - fromMs) * Mix.PER_MS).toInt().coerceAtLeast(0)
        val from = Math.round(fromMs * Mix.PER_MS)
        val out = ShortArray(frames * 2)
        RandomAccessFile(file, "r").use { f ->
            val have = f.length() / 4
            val a = from.coerceIn(0, have); val b = (from + frames).coerceIn(0, have)
            if (b > a) {
                val bytes = ByteArray(((b - a) * 4).toInt())
                f.seek(a * 4); f.readFully(bytes)
                ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out, ((a - from) * 2).toInt(), bytes.size / 2)
            }
        }
        return out
    }

    override fun encoder(out: File, bitRate: Int): SoundOut? {
        val stream = out.outputStream().buffered()
        stream.write(ByteArray(delay * 4))
        return object : SoundOut {
            override fun write(pcm: ShortArray, len: Int): Boolean {
                val b = ByteBuffer.allocate(len * 2).order(ByteOrder.LITTLE_ENDIAN)
                b.asShortBuffer().put(pcm, 0, len)
                stream.write(b.array())
                return true
            }
            override fun finish(): Boolean { stream.close(); return true }
        }
    }

    override fun lengthMs(file: File): Long? = if (file.isFile) file.length() / 4 / Mix.PER_MS else null

    override fun loudness(file: File, lengthMs: Long): FloatArray? = FloatArray((lengthMs / 100).toInt()) { w ->
        val pcm = decode(file, w * 100.0, (w + 1) * 100.0) ?: return null
        kotlin.math.sqrt(pcm.maxOf { kotlin.math.abs(it.toInt()) } / 32768f)
    }
}

/** Where the phone was connected and OBS was recording, in wall ms, and the files that come of it. */
class Morning(
    val dir: File,
    /** the stretches the phone was connected for, one session's */
    private val connected: List<LongRange>,
    /** each recording: the stretches it recorded (more than one: paused between) */
    private val recordings: Map<String, List<LongRange>>,
    /** how late recording [String]'s copy runs at its file time [Long] */
    private val lag: (String, Long) -> Long = { _, _ -> 40L },
    private val name: String = "session-1",
) {
    private fun fileTime(file: String, wall: Long): Long {
        var t = 0L
        for (r in recordings.getValue(file)) { if (wall < r.last + 1) return t + (wall - r.first).coerceAtLeast(0); t += r.last + 1 - r.first }
        return t
    }

    /** the wall moment of session time [ms] */
    fun wall(ms: Long): Long {
        var t = ms
        for (c in connected) { val n = c.last + 1 - c.first; if (t < n) return c.first + t; t -= n }
        return connected.last().last + 1 + t
    }

    val length = connected.sumOf { it.last + 1 - it.first }

    fun session(): Recording {
        val spans = ArrayList<ObsSpan>()
        var at = 0L
        for (c in connected) {
            for ((file, parts) in recordings) for (p in parts) {
                val a = maxOf(c.first, p.first); val b = minOf(c.last + 1, p.last + 1)
                if (b > a) spans += ObsSpan(file, at + a - c.first, at + b - c.first, fileTime(file, a))
            }
            at += c.last + 1 - c.first
        }
        val pieces = (0 until (length + 59_999) / 60_000).map { k ->
            val from = k * 60_000; val to = minOf(length, from + 60_000)
            val piece = "$name-%03d.aac".format(k)
            Mix.write(File(File(dir, "sessions"), piece), (to - from) * Mix.PER_MS) { f ->
                Mix.at(wall(from + f / Mix.PER_MS) * Mix.PER_MS + f % Mix.PER_MS)
            }
            AudioSeg(piece, from, to)
        }
        return Recording(name, 1_000_000, durationMs = length, session = true, obs = spans.sortedBy { it.fromMs }, segments = pieces,
            envelope = List((length / 100).toInt()) { 0.3f })
    }

    /** [file]'s synced copy, as it would be on the phone */
    fun copy(file: String, sound: ((Long) -> Short)? = null): File {
        val parts = recordings.getValue(file)
        val total = parts.sumOf { it.last + 1 - it.first }
        val out = File(File(dir, "aac"), file.substringBeforeLast('.') + ".m4a")
        Mix.write(out, (total + 200) * Mix.PER_MS, sound ?: { f ->
            // copy time -> the recording's own time -> wall
            val ms = f / Mix.PER_MS
            var t = ms - lag(file, ms)
            var wallMs = -1L
            if (t >= 0) for (r in parts) { val n = r.last + 1 - r.first; if (t < n) { wallMs = r.first + t; break }; t -= n }
            if (wallMs < 0) 0 else Mix.at(wallMs * Mix.PER_MS + f % Mix.PER_MS)
        })
        return out
    }
}
