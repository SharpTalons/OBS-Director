package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MendSpansTest {
    private val night = ObsSpan("Night.mkv", 0, 100_000, 0)

    @Test fun theStaleStartOfTheNextRecordingJoinsIt() {
        val got = mendSpans(listOf(night, ObsSpan("Night.mkv", 106_000, 106_400, 0), ObsSpan("Morning.mkv", 106_400, 200_000, 420, alignMs = 12.0)))
        assertEquals(listOf(night, ObsSpan("Morning.mkv", 106_000, 200_000, 20, alignMs = 12.0)), got)
    }

    @Test fun anythingElseIsLeftAlone() {
        for (spans in listOf(
            // a pause of the same file
            listOf(ObsSpan("a.mkv", 0, 3_000, 0), ObsSpan("a.mkv", 3_000, 9_000, 3_000)),
            // a short recording with a gap before the next
            listOf(ObsSpan("a.mkv", 0, 3_000, 0), ObsSpan("b.mkv", 9_000, 20_000, 3_000)),
            // the next file starts its own time
            listOf(ObsSpan("a.mkv", 0, 3_000, 0), ObsSpan("b.mkv", 3_000, 20_000, 0)),
            // too long to be the fault
            listOf(ObsSpan("a.mkv", 0, 8_000, 0), ObsSpan("b.mkv", 8_000, 20_000, 8_000)),
            // not at the start of a file
            listOf(ObsSpan("a.mkv", 0, 3_000, 60_000), ObsSpan("b.mkv", 3_000, 20_000, 63_000)),
        )) assertSame(spans, mendSpans(spans))
    }
}
