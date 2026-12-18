package dev.sharptalons.obsdirector.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class WaveformTest {
    @Test fun peaksAreTheLoudestSampleInEach10ms() {
        // 25 ms of stereo at 48 kHz: quiet, then a loud right-channel sample, then silence
        val pcm = ShortArray(1200 * 2)
        pcm[100 * 2] = 1000
        pcm[600 * 2 + 1] = -16384
        val p = Waveform.peaks(pcm)
        assertEquals(3, p.size)
        assertEquals(1000 / 32768f, p[0], 1e-6f)
        assertEquals(0.5f, p[1], 1e-6f)
        assertEquals(0f, p[2], 0f)
    }

    @Test fun peakUsesTheAudioWhereReadAndTheEnvelopeElsewhere() {
        val chunk = FloatArray(Waveform.BINS).also { it[5] = 0.4f } // 50–60 ms
        val chunks = mapOf(0L to chunk)
        val envelope = List(300) { 0.5f } // stored as the square root: 0.25 linear
        assertEquals(0.4f, Waveform.peak(50, 60, chunks, envelope), 1e-6f)
        // over 30 ms, one loud bin among quiet ones: mostly the average, with some of the peak
        val quiet = FloatArray(Waveform.BINS) { 0.1f }.also { it[5] = 0.4f }
        assertEquals(0.35f * 0.4f + 0.65f * 0.2f, Waveform.peak(40, 70, mapOf(0L to quiet), envelope), 1e-6f)
        // nothing read in that bin (not saved yet): the envelope
        assertEquals(0.25f, Waveform.peak(200, 210, chunks, envelope), 1e-6f)
        // no chunk at all: the envelope
        assertEquals(0.25f, Waveform.peak(12_000, 12_300, chunks, envelope), 1e-6f)
    }
}

class RulerTest {
    @Test fun shortLabelsBetweenWholeTimes() {
        assertEquals(":25", Ruler.short("23:45:25"))
        assertEquals("23:46:00", Ruler.short("23:46:00"))
    }

    @Test fun halfwayLabelsOnlyWhereTheyFit() {
        val r = Ruler(10_000, 1000)
        assertTrue(r.labelsHalves(halfPx = 80f, fullPx = 60f, shortPx = 20f, gapPx = 10f))
        assertFalse(r.labelsHalves(halfPx = 40f, fullPx = 60f, shortPx = 20f, gapPx = 10f))
        assertFalse(Ruler(1000, 100).labelsHalves(500f, 60f, 20f, 10f)) // under 2 s the full labels are fine enough
        assertFalse(Ruler(15_000, 5000).labelsHalves(500f, 60f, 20f, 10f)) // no halfway mark to label
    }

    @Test fun labelsAreSpreadAndSmallMarksAreFine() {
        // 30 s over 1000 px, labels at least 200 px apart: every 10 s, a mark every second
        val r = Ruler.pick(30_000, 1000f, 80f, 200f, 12f)
        assertEquals(10_000L, r.major)
        assertEquals(1_000L, r.minor)
        assertEquals(2, r.kind(20_000))
        assertEquals(1, r.kind(15_000))
        assertEquals(0, r.kind(17_000))
    }

    @Test fun aWholeRecordingIsMarkedInMinutes() {
        // 1 h 12 min over 360 px, labels 60 px apart: every 15 min, a mark every 5 (1 min marks would be only 5 px apart)
        val r = Ruler.pick(72 * 60_000L, 360f, 60f, 51f, 6f)
        assertEquals(900_000L, r.major)
        assertEquals(300_000L, r.minor)
    }
}
