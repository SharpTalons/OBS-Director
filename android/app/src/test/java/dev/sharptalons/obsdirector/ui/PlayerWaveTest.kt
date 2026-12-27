package dev.sharptalons.obsdirector.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The player's big waveform: how far it zooms, where a drag takes the play place, and how it glides between reports. */
class PlayerWaveTest {
    @Test fun `zoom stays between 5 seconds and the whole clip`() {
        assertEquals(30_000L, waveSpan(30_000, 1f, 600_000))
        assertEquals(15_000L, waveSpan(30_000, 2f, 600_000))
        assertEquals(5_000L, waveSpan(30_000, 100f, 600_000))
        assertEquals(600_000L, waveSpan(30_000, 0.001f, 600_000))
        // a clip shorter than the usual stretch shows whole, and one shorter than 5 seconds too
        assertEquals(12_000L, waveSpan(30_000, 1f, 12_000))
        assertEquals(3_000L, waveSpan(30_000, 2f, 3_000))
    }

    @Test fun `a drag moves the sound with the finger`() {
        // 30 s across 300 px: 100 ms a pixel; to the right goes back
        assertEquals(50_000L, waveDrag(60_000, 100f, 300f, 30_000, 120_000))
        assertEquals(70_000L, waveDrag(60_000, -100f, 300f, 30_000, 120_000))
        assertEquals(0L, waveDrag(1_000, 500f, 300f, 30_000, 120_000))
        assertEquals(120_000L, waveDrag(119_000, -500f, 300f, 30_000, 120_000))
    }

    @Test fun `a report a little behind never pulls it back`() {
        assertEquals(1_100L, waveAnchor(shown = 1_100, report = 1_000))
        assertEquals(1_200L, waveAnchor(shown = 1_100, report = 1_200))
        // a seek back is followed at once
        assertEquals(1_000L, waveAnchor(shown = 9_000, report = 1_000))
    }
}
