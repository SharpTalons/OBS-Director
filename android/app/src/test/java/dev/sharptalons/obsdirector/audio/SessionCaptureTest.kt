package dev.sharptalons.obsdirector.audio

import dev.sharptalons.obsdirector.core.ObsSpan
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The OBS stretches of a session, when the status naming the file lags the sound. */
class SessionCaptureTest {
    private val cap = SessionCapture("session-t", File("."), saveAudio = false) {}
    private val packet = AudioEngine.FRAMES_PER_PACKET * 1000L / AudioEngine.RATE
    private val pcm = ShortArray(AudioEngine.FRAMES_PER_PACKET * AudioEngine.CHANNELS)

    /** [ms] of sound, OBS recording from file time [from] under [name]; returns the file time after it. */
    private fun rec(ms: Long, name: String, from: Long): Long {
        var at = from
        repeat((ms / packet).toInt()) { cap.write(pcm, false, true, name, at); at += packet }
        return at
    }

    private fun idle(ms: Long) = repeat((ms / packet).toInt()) { cap.write(pcm, false, false, "", 0) }
    private fun spans() = cap.spans().map { listOf(it.file, it.fromMs, it.toMs, it.fileStartMs) }

    @Test fun aNewRecordingStillNamedAfterTheOldOneTakesTheNewName() {
        rec(60_000, "a.mkv", 0); idle(6_000)
        val at = rec(400, "a.mkv", 0)
        assertEquals("not given out under the old name", listOf(listOf("a.mkv", 0L, 60_000L, 0L)), spans())
        rec(1_000, "b.mkv", at)
        assertEquals(listOf(listOf("a.mkv", 0L, 60_000L, 0L), listOf("b.mkv", 66_000L, 67_400L, 0L)), spans())
    }

    @Test fun anEmptyNameAtTheStartWaitsAndOneLaterDoesNotEndIt() {
        var at = rec(400, "", 0)
        assertEquals(emptyList<ObsSpan>(), cap.spansRunningOn())
        at = rec(1_000, "a.mkv", at)
        rec(600, "", at)
        assertEquals(listOf(listOf("a.mkv", 0L, 2_000L, 0L)), spans())
    }

    @Test fun aRecordingStraightAfterAnotherWithNoPauseInTheSound() {
        rec(30_000, "a.mkv", 0)
        val at = rec(400, "a.mkv", 0)
        rec(1_000, "b.mkv", at)
        assertEquals(listOf(listOf("a.mkv", 0L, 30_000L, 0L), listOf("b.mkv", 30_000L, 31_400L, 0L)), spans())
    }

    @Test fun theSameNameIsTakenAfterFiveSeconds() {
        rec(30_000, "a.mkv", 0); idle(1_000)
        val at = rec(4_800, "a.mkv", 0)
        assertEquals(1, spans().size)
        rec(1_000, "a.mkv", at)
        assertEquals(listOf("a.mkv", 31_000L, 36_800L, 0L), spans().last())
    }

    @Test fun aPauseCarriesOnWithItsName() {
        val at = rec(10_000, "a.mkv", 0); idle(3_000); rec(1_000, "a.mkv", at)
        assertEquals(listOf(listOf("a.mkv", 0L, 10_000L, 0L), listOf("a.mkv", 13_000L, 14_000L, 10_000L)), spans())
    }

    @Test fun endingWithNoNameUsesTheLastOneGivenOrDropsIt() {
        rec(400, "", 0)
        cap.finish()
        assertEquals(emptyList<ObsSpan>(), cap.spans())
        val other = SessionCapture("session-u", File("."), saveAudio = false) {}
        other.write(pcm, false, true, "a.mkv", 60_000); other.write(pcm, false, false, "", 0)
        other.write(pcm, false, true, "a.mkv", 0)
        other.finish()
        assertEquals(listOf("a.mkv", "a.mkv"), other.spans().map { it.file })
    }
}
