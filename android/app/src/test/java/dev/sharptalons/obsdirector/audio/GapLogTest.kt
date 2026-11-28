package dev.sharptalons.obsdirector.audio

import dev.sharptalons.obsdirector.core.Gap
import org.junit.Assert.assertEquals
import org.junit.Test

class GapLogTest {
    @Test fun runsOfFilledPacketsBecomeGapsInSessionTime() {
        val g = GapLog()
        // real packets 0..95 ms, filled 100..115, real again, filled 500..505
        for (t in 100L until 120L step 5) g.add(t, 5)
        g.add(500, 5)
        assertEquals(listOf(Gap(100, 20), Gap(500, 5)), g.snapshot())
    }

    @Test fun runsLessThan20MsApartAreOne() {
        val g = GapLog()
        g.add(100, 5)
        g.add(115, 5) // 10 ms of real sound between: same gap
        g.add(200, 5) // 80 ms later: a new one
        assertEquals(listOf(Gap(100, 20), Gap(200, 5)), g.snapshot())
    }

    @Test fun carriesOnFromWhatWasSaved() {
        val g = GapLog()
        g.restore(listOf(Gap(10, 5)))
        g.add(1000, 5)
        assertEquals(listOf(Gap(10, 5), Gap(1000, 5)), g.snapshot())
    }
}
