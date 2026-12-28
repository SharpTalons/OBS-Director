package dev.sharptalons.obsdirector.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * Decodes a stretch of an AAC file (the phone's session pieces, or an OBS copy) to 48 kHz stereo
 * 16-bit, and encodes such sound back into an .m4a. For lining copies up and putting a repaired
 * clip together; never on the audio thread.
 */
object PcmCodec {
    const val RATE = AudioEngine.RATE

    /**
     * [fromMs]..[toMs] of [file]'s own time as interleaved stereo at 48 kHz, exactly that long:
     * what the file doesn't have (before its start, after its end) is silence. Null if it can't be read.
     */
    fun decode(file: File, fromMs: Double, toMs: Double, go: () -> Boolean = { true }): ShortArray? {
        // both ends from the file's start, so that one stretch ends exactly where the next begins
        val frames = (Math.round(toMs * RATE / 1000) - Math.round(fromMs * RATE / 1000)).toInt().coerceAtLeast(0)
        val out = ShortArray(frames * 2)
        if (frames == 0) return out
        return if (read(file, fromMs, toMs, frames, go) { first, pcm, n ->
                for (k in 0 until n) {
                    val at = first + k
                    if (at in 0 until frames) { out[at * 2] = pcm[k * 2]; out[at * 2 + 1] = pcm[k * 2 + 1] }
                }
            }) out else null
    }

    /**
     * The loudest sample in every [Waveform.BIN_MS] of [fromMs]..[toMs] of [file], as [Waveform.peaks] of [decode] would
     * give it, but in one pass that never holds the sound whole. Null if it can't be read.
     */
    fun peaks(file: File, fromMs: Double, toMs: Double, go: () -> Boolean = { true }): FloatArray? {
        val frames = ((toMs - fromMs) * RATE / 1000).toInt().coerceAtLeast(0)
        val step = (RATE * Waveform.BIN_MS / 1000).toInt()
        val top = IntArray((frames + step - 1) / step)
        if (frames == 0) return FloatArray(0)
        val read = read(file, fromMs, toMs, frames, go) { first, pcm, n ->
            for (k in 0 until n) {
                val at = first + k
                if (at in 0 until frames) top[at / step] = maxOf(top[at / step], abs(pcm[k * 2].toInt()), abs(pcm[k * 2 + 1].toInt()))
            }
        }
        return if (read) FloatArray(top.size) { top[it] / 32768f } else null
    }

    /**
     * The loudness of [file]'s first [lengthMs], one value per 100 ms as a session's is kept, in one pass that never holds
     * the sound whole. [go] is asked all the way: false gives it up. Null if it can't be read, or was given up.
     */
    fun loudness(file: File, lengthMs: Long, go: () -> Boolean = { true }): FloatArray? {
        val step = RATE / 10
        val frames = (lengthMs * RATE / 1000).toInt()
        val top = IntArray(frames / step)
        val read = read(file, 0.0, lengthMs.toDouble(), frames, go) { first, pcm, n ->
            for (k in 0 until n) {
                val w = (first + k).let { if (it < 0) -1 else it / step }
                if (w in top.indices) top[w] = maxOf(top[w], abs(pcm[k * 2].toInt()), abs(pcm[k * 2 + 1].toInt()))
            }
        }
        return if (read) FloatArray(top.size) { kotlin.math.sqrt(top[it] / 32768f) } else null
    }

    /** Decodes [fromMs]..[toMs] of [file], giving [sink] each run of stereo frames with the output frame its first one is. */
    private fun read(file: File, fromMs: Double, toMs: Double, frames: Int, go: () -> Boolean = { true },
                     sink: (first: Int, pcm: ShortArray, n: Int) -> Unit): Boolean {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        var walker: AdtsIndex.Walker? = null
        try {
            ex.setDataSource(file.absolutePath)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return false
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val inRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val inCh = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            // a little before, so the decoder has settled by the first sample we keep
            val startUs = ((fromMs - 100).coerceAtLeast(0.0) * 1000).toLong()
            // raw AAC: the extractor's times drift, so the frames are found and timed by counting them ([AdtsIndex])
            val adts = AdtsIndex.of(file)
            if (adts == null) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            else walker = adts.open(startUs * adts.rate / 1_000_000)
            val endUs = (toMs * 1000).toLong() + 100_000
            val info = MediaCodec.BufferInfo()
            val placer = Placer(inRate, RATE, Math.round(fromMs * RATE / 1000))
            var started = false
            var inputDone = false
            var floatPcm = false
            while (true) {
                if (!go()) return false
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = c.getInputBuffer(i)!!
                        buf.clear()
                        var n = -1
                        var time = 0L
                        val w = walker
                        if (w != null) w.next()?.let { f -> buf.put(f.data); n = f.data.size; time = AdtsIndex.timeUs(f.block, adts!!.rate) }
                        else { n = ex.readSampleData(buf, 0); time = ex.sampleTime }
                        if (n < 0 || time > endUs) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(i, 0, n, time, 0)
                            if (w == null) ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    floatPcm = runCatching { c.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT }.getOrDefault(false)
                    continue
                }
                if (o < 0) { if (inputDone && o == MediaCodec.INFO_TRY_AGAIN_LATER) continue else continue }
                val buf = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                buf.position(info.offset); buf.limit(info.offset + info.size)
                // to stereo 16-bit at the file's rate
                val n = if (floatPcm) info.size / 4 / inCh else info.size / 2 / inCh
                val st = ShortArray(n * 2)
                if (floatPcm) {
                    val fb = buf.asFloatBuffer()
                    for (k in 0 until n) {
                        val l = fb.get(k * inCh); val r = if (inCh > 1) fb.get(k * inCh + 1) else l
                        st[k * 2] = (l * 32767).toInt().coerceIn(-32768, 32767).toShort()
                        st[k * 2 + 1] = (r * 32767).toInt().coerceIn(-32768, 32767).toShort()
                    }
                } else {
                    val sb = buf.asShortBuffer()
                    for (k in 0 until n) {
                        val l = sb.get(k * inCh); val r = if (inCh > 1) sb.get(k * inCh + 1) else l
                        st[k * 2] = l; st[k * 2 + 1] = r
                    }
                }
                // the first buffer says where it begins; in raw AAC one far from where it should be follows lost frames
                if (n > 0) {
                    val here = Placer.sample(info.presentationTimeUs, inRate)
                    if (!started || walker != null && kotlin.math.abs(here - placer.at) > Adts.FRAME_SAMPLES / 2) placer.start(here)
                    started = true
                }
                val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                c.releaseOutputBuffer(o, false)
                placer.feed(st, n, sink)
                if (eos || started && placer.end >= frames) break
            }
            return true
        } catch (e: ReadStopped) {
            throw e
        } catch (_: Exception) {
            return false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { walker?.close() }
            ex.release()
        }
    }

    /** Interleaved stereo to mono floats, for lining up. */
    fun mono(pcm: ShortArray): FloatArray = FloatArray(pcm.size / 2) { (pcm[it * 2] + pcm[it * 2 + 1]) / 65536f }

    /** Writes interleaved stereo 48 kHz [pcm] to [out] as an .m4a (AAC-LC, 160 kb/s). */
    fun encode(pcm: ShortArray, out: File): Boolean {
        val e = Encoder.open(out) ?: return false
        return e.write(pcm, pcm.size) && e.finish()
    }

    /**
     * Writes interleaved stereo 48 kHz sound to an .m4a (AAC-LC, 160 kb/s unless said) a piece at a time, so
     * a long clip never has to be held in memory whole. [write] as often as needed, then [finish]
     * (which also releases it); after a false from either, the file is no good.
     */
    class Encoder private constructor(private val c: MediaCodec, private val muxer: MediaMuxer) {
        private val info = MediaCodec.BufferInfo()
        private var track = -1
        private var frames = 0L // stereo frames queued so far, for the timestamps
        private var done = false
        private var released = false

        companion object {
            fun open(out: File, bitRate: Int = 160_000): Encoder? {
                val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                }
                val c = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC) }.getOrNull() ?: return null
                return try {
                    c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    c.start()
                    Encoder(c, MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4))
                } catch (_: Exception) {
                    runCatching { c.stop() }
                    runCatching { c.release() }
                    null
                }
            }
        }

        /** Queues the first [len] shorts of [pcm]; false if the encoder failed (it's released then). */
        fun write(pcm: ShortArray, len: Int): Boolean = guard {
            var pos = 0
            while (pos < len) {
                val i = c.dequeueInputBuffer(10_000)
                if (i >= 0) {
                    val buf = c.getInputBuffer(i)!!
                    buf.clear()
                    val n = minOf(buf.remaining() / 2, len - pos) and 1.inv() // whole frames
                    buf.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, pos, n)
                    c.queueInputBuffer(i, 0, n * 2, frames * 1_000_000L / RATE, 0)
                    pos += n
                    frames += n / 2
                }
                drain()
            }
        }

        /** Ends the stream and closes the file; true if it was written whole. */
        fun finish(): Boolean {
            val ok = guard {
                var eosQueued = false
                while (!done) {
                    if (!eosQueued) {
                        val i = c.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            c.queueInputBuffer(i, 0, 0, frames * 1_000_000L / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eosQueued = true
                        }
                    }
                    drain(10_000)
                }
                muxer.stop()
            }
            release()
            return ok
        }

        private fun drain(waitUs: Long = 0) {
            while (true) {
                val o = c.dequeueOutputBuffer(info, waitUs)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(c.outputFormat); muxer.start() }
                    o >= 0 -> {
                        val buf = c.getOutputBuffer(o)!!
                        if (info.size > 0 && track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, buf, info)
                        c.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { done = true; return }
                    }
                    else -> return
                }
            }
        }

        private inline fun guard(block: () -> Unit): Boolean = try { block(); true } catch (_: Exception) { release(); false }

        private fun release() {
            if (released) return
            released = true
            runCatching { c.stop() }
            runCatching { c.release() }
            runCatching { muxer.release() }
        }
    }
}
