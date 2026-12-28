package dev.sharptalons.obsdirector.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/**
 * Where the frames of a raw AAC file ([Adts]) are, and so their exact times: a frame's time is the number of sample blocks
 * before it, times 1024, over the rate. (Android's own reader of such files counts in whole microseconds a frame, and is
 * a tenth of a second out after an hour.) Only every [EVERY]th frame's place is kept; from there the file is walked.
 *
 * A damaged header is passed over to the next that holds, counting about the frames that were lost, so what follows keeps
 * its time.
 */
class AdtsIndex private constructor(
    private val file: File,
    val rate: Int,
    /** how many blocks of 1024 samples the file holds */
    val blocks: Long,
    private val marks: List<Mark>,
) {
    /** A frame's payload, without its header, and the number of blocks before it. */
    class Frame(val block: Long, val data: ByteArray)

    /** a frame to walk on from: where, the blocks before it, and the length of the good frame before it */
    private class Mark(val at: Long, val block: Long, val before: Int)

    val lengthMs: Long get() = blocks * Adts.FRAME_SAMPLES * 1000 / rate

    /** The frames from the one that holds [sample] (counted per channel, at [rate]) on. */
    fun open(sample: Long): Walker {
        val block = (sample / Adts.FRAME_SAMPLES).coerceAtLeast(0)
        val found = marks.binarySearchBy(block) { it.block }.let { if (it >= 0) it else -it - 2 }
        val mark = marks[found.coerceAtLeast(0)]
        val walk = Walk(Window(file), rate, mark.at, mark.block, mark.before)
        return Walker(walk, block)
    }

    class Walker internal constructor(private val walk: Walk, private var from: Long) : Closeable {
        fun next(): Frame? {
            while (walk.next()) {
                if (walk.block + walk.count <= from) continue
                return Frame(walk.block, walk.payload())
            }
            return null
        }
        override fun close() = walk.window.close()
    }

    /** A piece of the file at a time in memory. */
    internal class Window(file: File) : Closeable {
        private val f = RandomAccessFile(file, "r")
        val size = f.length()
        private val buf = ByteArray(1 shl 16)
        private var start = 0L
        private var have = 0

        /** byte [at], 0..255; [at] must be inside the file */
        operator fun get(at: Long): Int {
            if (at < start || at >= start + have) fill(at)
            return buf[(at - start).toInt()].toInt() and 255
        }

        fun copy(at: Long, n: Int): ByteArray = ByteArray(n).also {
            if (at < start || at + n > start + have) fill(at)
            buf.copyInto(it, 0, (at - start).toInt(), (at - start).toInt() + n)
        }

        private fun fill(at: Long) {
            start = at
            have = minOf(buf.size.toLong(), size - at).toInt()
            f.seek(at)
            f.readFully(buf, 0, have)
        }

        override fun close() = f.close()
    }

    /** One frame after another from [pos] on. After [next] the frame is at [at], with [block] blocks before it. */
    internal class Walk(val window: Window, private val rate: Int, private var pos: Long, private var coming: Long, var before: Int) {
        var at = 0L
            private set
        var block = 0L
            private set
        var count = 1
            private set
        private var length = 0
        private var header = 7

        fun payload(): ByteArray = window.copy(at + header, length - header)

        /** The whole length of the frame whose header is at [p], or 0 when there is none that holds there. */
        private fun frameAt(p: Long): Int {
            if (p + 7 > window.size || window[p] != 0xFF || window[p + 1] and 0xF6 != 0xF0) return 0
            if (RATES.getOrNull((window[p + 2] shr 2) and 15) != rate) return 0
            val n = ((window[p + 3] and 3) shl 11) or (window[p + 4] shl 3) or (window[p + 5] shr 5)
            return if (n <= headerAt(p) || p + n > window.size) 0 else n
        }

        private fun headerAt(p: Long) = if (window[p + 1] and 1 == 1) 7 else 9

        /** whether something that begins like a header, or the end, is at [p] */
        private fun follows(p: Long) = p + 2 > window.size || window[p] == 0xFF && window[p + 1] and 0xF6 == 0xF0

        /** The next place from [from] where a frame holds and another (or the end) follows it. */
        private fun search(from: Long): Long? {
            var p = from
            while (p + 7 <= window.size) {
                val n = frameAt(p)
                if (n > 0 && follows(p + n)) return p
                p++
            }
            return null
        }

        fun next(): Boolean {
            var n = frameAt(pos)
            if (n == 0) {
                val to = search(pos + 1) ?: return false
                // about as many frames were lost as would fill what is passed over
                if (before > 0) coming += maxOf(1L, (to - pos + before / 2) / before)
                pos = to
                n = frameAt(pos)
            } else if (!follows(pos + n)) {
                // nothing that begins a frame behind it: if one begins inside it, its own length is what is damaged
                val to = search(pos + 1)
                if (to != null && to < pos + n) {
                    if (before > 0) coming += maxOf(1L, (to - pos + before / 2) / before)
                    pos = to
                    n = frameAt(pos)
                }
            }
            at = pos
            length = n
            header = headerAt(pos)
            count = (window[pos + 6] and 3) + 1
            block = coming
            coming += count
            pos += n
            before = n
            return true
        }
    }

    companion object {
        private const val EVERY = 64
        private const val MOST_KEPT = 4
        private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

        private val kept = object : LinkedHashMap<String, AdtsIndex>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AdtsIndex>) = size > MOST_KEPT
        }

        /** The time of the frame with [block] blocks before it, in microseconds, worked out afresh each time. */
        fun timeUs(block: Long, rate: Int): Long = block * Adts.FRAME_SAMPLES * 1_000_000L / rate

        /**
         * [file]'s index, from memory while the file is as it was; null when it isn't raw AAC (an .m4a, say) or can't be
         * read. A file named .aac may begin damaged; any other must begin with a header.
         */
        fun of(file: File): AdtsIndex? {
            val key = "${file.path}|${file.length()}|${file.lastModified()}"
            synchronized(kept) { kept[key] }?.let { return it }
            val made = runCatching { build(file) }.getOrNull() ?: return null
            synchronized(kept) { kept[key] = made }
            return made
        }

        private fun build(file: File): AdtsIndex? = Window(file).use { w ->
            fun rateAt(p: Long): Int? =
                if (p + 7 <= w.size && w[p] == 0xFF && w[p + 1] and 0xF6 == 0xF0) RATES.getOrNull((w[p + 2] shr 2) and 15) else null
            var start = 0L
            var rate = rateAt(0)
            if (rate == null) {
                if (!file.name.endsWith(".aac")) return null
                // two headers in a row, so a chance pair of bytes isn't taken for one
                while (start + 7 <= w.size) {
                    val r = rateAt(start)
                    if (r != null) {
                        val walk = Walk(w, r, start, 0, 0)
                        val n = ((w[start + 3] and 3) shl 11) or (w[start + 4] shl 3) or (w[start + 5] shr 5)
                        if (n > 9 && rateAt(start + n) == r && walk.next()) { rate = r; break }
                    }
                    start++
                }
                if (rate == null) return null
            }
            val walk = Walk(w, rate, start, 0, 0)
            val marks = ArrayList<Mark>()
            var frames = 0L
            var blocks = 0L
            var before = 0
            while (walk.next()) {
                if (frames % EVERY == 0L) marks += Mark(walk.at, walk.block, before)
                before = walk.before
                frames++
                blocks = walk.block + walk.count
            }
            if (marks.isEmpty()) null else AdtsIndex(file, rate, blocks, marks)
        }
    }
}
