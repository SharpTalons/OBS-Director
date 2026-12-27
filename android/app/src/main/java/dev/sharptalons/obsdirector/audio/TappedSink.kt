package dev.sharptalons.obsdirector.audio

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer

/**
 * The player's audio sink as it was, with [tap] told what goes through it: every PCM buffer with its time, and the position the
 * sink reports (the moment being heard; a Bluetooth delay is only allowed for as far as that position does). Everything is
 * passed on unchanged and the buffer is never moved; anything that goes wrong here stops the copying, not the sound.
 */
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
internal class TappedSink(sink: AudioSink, private val tap: SoundTap) : ForwardingAudioSink(sink) {
    private var failed = false

    private inline fun listen(work: () -> Unit) {
        if (!failed) try { work() } catch (e: Throwable) { failed = true; runCatching { tap.flush() } }
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        listen {
            val pcm = inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW &&
                (inputFormat.pcmEncoding == C.ENCODING_PCM_16BIT || inputFormat.pcmEncoding == C.ENCODING_PCM_FLOAT)
            tap.format(inputFormat.sampleRate, if (pcm) inputFormat.channelCount else 0, inputFormat.pcmEncoding == C.ENCODING_PCM_FLOAT)
        }
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        listen { tap.offer(buffer, presentationTimeUs) }
        val whole = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        listen { tap.taken(whole) }
        return whole
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val us = super.getCurrentPositionUs(sourceEnded)
        listen { if (us != AudioSink.CURRENT_POSITION_NOT_SET) tap.position(us) }
        return us
    }

    override fun play() { super.play(); listen { tap.playing(true) } }

    override fun pause() { super.pause(); listen { tap.playing(false) } }

    override fun handleDiscontinuity() { super.handleDiscontinuity(); listen { tap.discontinuity() } }

    override fun flush() { super.flush(); listen { tap.flush() } }

    override fun reset() { super.reset(); listen { tap.flush() } }
}
