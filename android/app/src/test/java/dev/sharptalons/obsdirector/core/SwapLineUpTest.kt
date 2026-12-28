package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SwapLineUpTest {
    private fun sound(offset: (Long) -> Double?, gaps: List<LongRange> = emptyList(), quiet: Long? = null) = object : SwapLineUp.Sound {
        override fun gapped(fromMs: Long, toMs: Long) = gaps.any { it.first < toMs && it.last > fromMs }
        override fun measure(fromMs: Long, lengthMs: Long, marginMs: Int): Double? =
            offset(fromMs + lengthMs / 2)?.takeIf { kotlin.math.abs(it) <= marginMs }
        override fun quietest(ms: Long) = quiet ?: ms
    }
    private fun lined(r: SwapLineUp.Result) = (r as SwapLineUp.Result.Lined).stretches

    @Test fun endsThatAgreeTakeOneOffset() {
        val s = lined(SwapLineUp.lineUp(0, 600_000, sound({ if (it < 300_000) 40.0 else 56.0 }))).single()
        assertEquals(48.0, s.alignMs, 0.01)
    }

    @Test fun aChangeHalfWayIsFound() {
        val s = lined(SwapLineUp.lineUp(0, 600_000, sound({ if (it < 222_000) 40.0 else 110.0 })))
        assertEquals(listOf(40.0, 110.0), s.map { it.alignMs })
        assertEquals(222_000.0, s[0].toMs.toDouble(), 10_000.0)
        assertEquals(s[0].toMs, s[1].fromMs)
    }

    @Test fun quietAndGappedWindowsArePassedOver() {
        val s = lined(SwapLineUp.lineUp(0, 600_000, sound({ if (it < 30_000 || it > 580_000) null else 40.0 }, gaps = listOf(540_000L..560_000L)))).single()
        assertEquals(40.0, s.alignMs, 0.01)
    }

    @Test fun theEndIsSearchedWider() {
        val s = lined(SwapLineUp.lineUp(0, 600_000, sound({ if (it < 300_000) 40.0 else 900.0 })))
        assertEquals(900.0, s.last().alignMs, 0.01)
    }

    @Test fun nothingToMeasureFails() {
        assertEquals(SwapLineUp.Result.Failed, SwapLineUp.lineUp(0, 600_000, sound({ null })))
        assertEquals(SwapLineUp.Result.TooShort, SwapLineUp.lineUp(0, 4_000, sound({ 1.0 })))
    }

    @Test fun moreThanTwelveChangesIsNotLinedUp() {
        val r = SwapLineUp.lineUp(0, 600_000, sound({ (it / 30_000) * 30.0 }))
        assertTrue(r.toString(), r is SwapLineUp.Result.Failed)
    }
}
