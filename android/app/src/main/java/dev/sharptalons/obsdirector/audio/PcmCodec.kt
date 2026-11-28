package dev.sharptalons.obsdirector.audio

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteOrder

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
    fun decode(file: File, fromMs: Double, toMs: Double): ShortArray? {
        val frames = ((toMs - fromMs) * RATE / 1000).toInt().coerceAtLeast(0)
        val out = ShortArray(frames * 2)
        if (frames == 0) return out
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(file.absolutePath)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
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
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val endUs = (toMs * 1000).toLong() + 100_000
            val info = MediaCodec.BufferInfo()
            val resampler = Resampler()
            val ratio = inRate.toDouble() / RATE
            var inputDone = false
            var floatPcm = false
            // where the next output frame (at 48 kHz) lands in [out]; set from the first buffer's time
            var place = Double.NaN
            while (true) {
                if (!inputDone) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = c.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0 || ex.sampleTime > endUs) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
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
                if (place.isNaN()) place = (info.presentationTimeUs / 1000.0 - fromMs) * RATE / 1000
                val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                c.releaseOutputBuffer(o, false)
                val put = { pcm: ShortArray, len: Int ->
                    for (k in 0 until len / 2) {
                        val at = place.toInt() + k
                        if (at in 0 until frames) { out[at * 2] = pcm[k * 2]; out[at * 2 + 1] = pcm[k * 2 + 1] }
                    }
                    place += len / 2
                }
                if (inRate == RATE) put(st, st.size) else resampler.process(st, ratio, put)
                if (eos || place >= frames) break
            }
            return out
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    /** Interleaved stereo to mono floats, for lining up. */
    fun mono(pcm: ShortArray): FloatArray = FloatArray(pcm.size / 2) { (pcm[it * 2] + pcm[it * 2 + 1]) / 65536f }

    /** Writes interleaved stereo 48 kHz [pcm] to [out] as an .m4a (AAC-LC, 160 kb/s). */
    fun encode(pcm: ShortArray, out: File): Boolean {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val c = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC) }.getOrNull() ?: return false
        var muxer: MediaMuxer? = null
        var track = -1
        return try {
            c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var eosQueued = false
            var done = false
            while (!done) {
                if (!eosQueued) {
                    val i = c.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = c.getInputBuffer(i)!!
                        buf.clear()
                        val n = minOf(buf.remaining() / 2, pcm.size - pos)
                        if (n <= 0) {
                            c.queueInputBuffer(i, 0, 0, pos / 2 * 1_000_000L / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eosQueued = true
                        } else {
                            buf.order(ByteOrder.nativeOrder()).asShortBuffer().put(pcm, pos, n)
                            c.queueInputBuffer(i, 0, n * 2, pos / 2 * 1_000_000L / RATE, 0)
                            pos += n
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(c.outputFormat); muxer.start() }
                    o >= 0 -> {
                        val buf = c.getOutputBuffer(o)!!
                        if (info.size > 0 && track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, buf, info)
                        c.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                    }
                }
            }
            muxer.stop()
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { c.stop() }
            runCatching { c.release() }
            runCatching { muxer?.release() }
        }
    }
}
