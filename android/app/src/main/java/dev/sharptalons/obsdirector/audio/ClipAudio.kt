package dev.sharptalons.obsdirector.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * Cuts a clip's audio, with 10 s spare either side, out of the saved session audio without
 * re-encoding. The audio is in pieces; the parts of each that the clip covers are joined.
 */
object ClipAudio {
    const val SPARE_MS = 10_000L

    /**
     * [pieces]: each file with the time it starts at, in order. [skips]: parts cut out ([from, to) ms), left out of the file.
     * With [limits], only that much of each piece is taken (copies of whole recordings, which run past what is theirs), and
     * pieces that don't sound alike (rate, channels) can't be joined: false.
     */
    fun cut(pieces: List<Pair<File, Long>>, startMs: Long, endMs: Long, out: File, skips: List<Pair<Long, Long>> = emptyList(),
            spareMs: Long = SPARE_MS, limits: List<LongRange>? = null): Boolean {
        val gaps = skips.map { it.first * 1000 to it.second * 1000 }.sortedBy { it.first }
        if (pieces.isEmpty()) return false
        val fromUs = (startMs - spareMs).coerceAtLeast(0) * 1000
        val toUs = (endMs + spareMs) * 1000
        var muxer: MediaMuxer? = null
        var track = -1
        var base = -1L
        var lastUs = -1L
        var sounds: List<Int>? = null
        return try {
            val buf = ByteBuffer.allocate(1 shl 16)
            val info = MediaCodec.BufferInfo()
            for ((i, piece) in pieces.withIndex()) {
                val (file, pieceStartMs) = piece
                val limit = limits?.get(i)
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(file.absolutePath)
                    if (ex.trackCount == 0) continue
                    ex.selectTrack(0)
                    if (limit != null) {
                        val format = ex.getTrackFormat(0)
                        val like = listOf(MediaFormat.KEY_SAMPLE_RATE, MediaFormat.KEY_CHANNEL_COUNT).map { format.getInteger(it) }
                        if (sounds != null && sounds != like) return false
                        sounds = like
                    }
                    if (muxer == null) {
                        muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                        track = muxer.addTrack(ex.getTrackFormat(0))
                        muxer.start()
                    }
                    val offUs = pieceStartMs * 1000
                    ex.seekTo((fromUs - offUs).coerceAtLeast(0), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    while (true) {
                        info.size = ex.readSampleData(buf, 0)
                        if (info.size < 0) break
                        val t = ex.sampleTime + offUs
                        if (t > toUs) break
                        val cut = gaps.any { t >= it.first && t < it.second }
                        if (t >= fromUs && t > lastUs && !cut && (limit == null || t >= limit.first * 1000 && t < limit.last * 1000)) {
                            if (base < 0) base = t
                            info.offset = 0
                            // what's cut out before this moment closes up
                            val removed = gaps.sumOf { (a, b) -> if (b <= t) (b - maxOf(a, base)).coerceAtLeast(0) else 0L }
                            info.presentationTimeUs = t - base - removed
                            info.flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                            muxer!!.writeSampleData(track, buf, info)
                            lastUs = t
                        }
                        ex.advance()
                    }
                } finally {
                    ex.release()
                }
            }
            muxer?.stop()
            base >= 0
        } catch (_: Exception) {
            false
        } finally {
            runCatching { muxer?.release() }
        }
    }
}
