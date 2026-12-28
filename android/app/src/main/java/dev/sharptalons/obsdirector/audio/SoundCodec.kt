package dev.sharptalons.obsdirector.audio

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File

/** The reading and writing of sound that [dev.sharptalons.obsdirector.core.SwapSound] needs: [PcmCodec] on a phone. */
interface SoundCodec {
    /** [PcmCodec.decode] */
    fun decode(file: File, fromMs: Double, toMs: Double): ShortArray?
    fun encoder(out: File, bitRate: Int): SoundOut?
    /** how long [file] plays; null when it can't be read */
    fun lengthMs(file: File): Long?
    /** [PcmCodec.loudness] */
    fun loudness(file: File, lengthMs: Long): FloatArray?
}

/** [PcmCodec.Encoder]'s two calls. */
interface SoundOut {
    fun write(pcm: ShortArray, len: Int): Boolean
    fun finish(): Boolean
}

object PhoneCodec : SoundCodec {
    override fun decode(file: File, fromMs: Double, toMs: Double): ShortArray? = PcmCodec.decode(file, fromMs, toMs)
    override fun encoder(out: File, bitRate: Int): SoundOut? = PcmCodec.Encoder.open(out, bitRate)?.let { e ->
        object : SoundOut {
            override fun write(pcm: ShortArray, len: Int) = e.write(pcm, len)
            override fun finish() = e.finish()
        }
    }
    override fun lengthMs(file: File): Long? = AdtsIndex.of(file)?.lengthMs ?: runCatching {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.absolutePath)
            (0 until ex.trackCount).map { ex.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?.getLong(MediaFormat.KEY_DURATION)?.let { it / 1000 }
        } finally { ex.release() }
    }.getOrNull()
    override fun loudness(file: File, lengthMs: Long): FloatArray? = PcmCodec.loudness(file, lengthMs)
}
