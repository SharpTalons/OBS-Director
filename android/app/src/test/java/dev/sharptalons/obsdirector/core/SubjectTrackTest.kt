package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import dev.sharptalons.obsdirector.core.SubjectTrack.Path
import dev.sharptalons.obsdirector.core.SubjectTrack.Tap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class SubjectTrackTest {
    private val w = 1920
    private val h = 1080
    private val aspect = w.toDouble() / h
    private val tall = 9.0 / 16

    /** A person whose middle is at [cx], standing 0.6 of the picture high unless said. */
    private fun person(cx: Double, tallness: Double = 0.6, top: Double = 0.25) =
        Box(cx - tallness * 0.19, top, tallness * 0.38, tallness, 0.9)

    /** Looks every 200 ms up to [ms]; [who] says who is there at a time. */
    private fun looks(ms: Long, who: (Long) -> List<Box>) = (0L..ms step 200).map { Look(it, who(it)) }

    private fun path(looks: List<Look>, ms: Long, canvas: Double = tall, tap: Tap? = null) =
        SubjectTrack.path(looks, w, h, canvas, ms, tap)

    /** Where the subject truly is between looks, evenly. */
    private fun holds(p: Path, ms: Long, truth: (Long) -> Box?) {
        var f = 0
        while (f * 1000L / 60 <= ms) {
            val t = f * 1000L / 60
            f++
            val x = p.x(t)
            val y = p.y(t)
            assertTrue("x past the edge at $t: $x", x >= p.cropW / 2 - 1e-9 && x <= 1 - p.cropW / 2 + 1e-9)
            assertTrue("y past the edge at $t: $y", y >= p.cropH / 2 - 1e-9 && y <= 1 - p.cropH / 2 + 1e-9)
            val b = truth(t) ?: continue
            inside(t, "across", x, p.cropW, b.x + 0.2 * b.w, b.x + 0.8 * b.w)
            inside(t, "down", y, p.cropH, b.y, b.y + b.h / 3)
        }
    }

    private fun inside(t: Long, way: String, c: Double, size: Double, from: Double, to: Double) {
        if (size >= 1.0 - 1e-9) return
        val m = SubjectTrack.MARGIN * size
        // what the picture's edge allows
        val wantLo = (from - m).coerceAtLeast(0.0)
        val wantHi = (to + m).coerceAtMost(1.0)
        assertTrue("$way at $t: ${c - size / 2} > $wantLo", c - size / 2 <= wantLo + 1e-6)
        assertTrue("$way at $t: ${c + size / 2} < $wantHi", c + size / 2 >= wantHi - 1e-6)
    }

    private fun between(looks: List<Look>, pick: (List<Box>) -> Box?): (Long) -> Box? = { t ->
        val i = (t / 200).toInt().coerceAtMost(looks.lastIndex)
        val a = pick(looks[i].boxes)
        val b = looks.getOrNull(i + 1)?.let { pick(it.boxes) }
        val f = (t - looks[i].t) / 200.0
        if (a == null || b == null) null else Box(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.w + (b.w - a.w) * f, a.h + (b.h - a.h) * f)
    }

    /** The fastest the crop moves (pictures a second), and its sharpest change of acceleration. */
    private fun speedAndJerk(p: Path, from: Long, to: Long): Pair<Double, Double> {
        val x = (from..to step 50).map { p.x(it) }
        val v = x.zipWithNext { a, b -> (b - a) * 20 }
        val a = v.zipWithNext { c, d -> (d - c) * 20 }
        val j = a.zipWithNext { c, d -> (d - c) * 20 }
        return (v.maxOfOrNull { abs(it) } ?: 0.0) to (j.maxOfOrNull { abs(it) } ?: 0.0)
    }

    @Test fun standingStillIsPerfectlyStill() {
        val l = looks(10_000) { listOf(person(0.3)) }
        val p = path(l, 10_000)
        holds(p, 10_000, between(l) { it.first() })
        assertEquals(0.3, p.x(0), 1e-9)
        for (t in 0L..10_000 step 16) assertEquals(p.x(0), p.x(t), 0.0)
        assertTrue(p.lost.isEmpty())
    }

    @Test fun smallSwayDoesNotMoveIt() {
        // under 4% of the crop's width either side
        val cw = SubjectTrack.cropSize(w, h, tall).first
        val l = looks(20_000) { listOf(person(0.5 + 0.035 * cw * sin(it / 700.0))) }
        val p = path(l, 20_000)
        holds(p, 20_000, between(l) { it.first() })
        val (speed, jerk) = speedAndJerk(p, 0, 20_000)
        assertEquals(0.0, speed, 1e-12)
        assertEquals(0.0, jerk, 1e-12)
    }

    @Test fun slowWalkIsSmooth() {
        val l = looks(20_000) { listOf(person(0.2 + 0.6 * it / 20_000)) }
        val p = path(l, 20_000)
        holds(p, 20_000, between(l) { it.first() })
        val (speed, _) = speedAndJerk(p, 0, 20_000)
        assertTrue("speed $speed", speed < 0.06) // they walk at 0.03
        assertTrue(p.x(19_000) > p.x(1000) + 0.4)
        // no stop and go
        for (t in 3000L..17_000 step 500) assertTrue("stopped at $t", p.x(t + 500) > p.x(t) + 0.005)
    }

    @Test fun walkThenStandIsStillAgain() {
        val l = looks(20_000) { listOf(person((0.2 + 0.1 * (it - 4000) / 1000).coerceIn(0.2, 0.7))) }
        val p = path(l, 20_000)
        holds(p, 20_000, between(l) { it.first() })
        for (t in 12_000L..20_000 step 16) assertEquals(p.x(12_000), p.x(t), 0.0)
        for (t in 0L..2000 step 16) assertEquals(p.x(0), p.x(t), 0.0)
    }

    @Test fun fastRunAcrossStaysIn() {
        val l = looks(6000) { listOf(person((0.1 + 0.8 * (it - 2000) / 1500).coerceIn(0.1, 0.9))) }
        val p = path(l, 6000)
        holds(p, 6000, between(l) { it.first() })
        assertTrue(p.cuts.isEmpty())
    }

    @Test fun strangerCrossingDoesNotStealIt() {
        // the stranger passes in front at another size, hiding the speaker for three looks
        val stranger = { t: Long -> person(0.05 + 0.9 * t / 8000, 0.8, 0.15) }
        val l = looks(8000) { t ->
            val s = stranger(t)
            when {
                t < 1400 -> listOf(person(0.45)) // not in the picture yet
                abs(s.cx - 0.45) < 0.07 -> listOf(s)
                else -> listOf(person(0.45), s)
            }
        }
        val p = path(l, 8000)
        holds(p, 8000) { person(0.45) }
        for (t in 0L..8000 step 16) assertEquals(p.x(0), p.x(t), 1e-9)
    }

    @Test fun lossAndReturn() {
        val l = looks(20_000) { if (it in 6000..12_000) emptyList() else listOf(person(if (it < 6000) 0.25 else 0.7)) }
        val p = path(l, 20_000)
        holds(p, 20_000) { if (it < 6000) person(0.25) else if (it > 12_200) person(0.7) else null }
        assertEquals(1, p.lost.size)
        assertEquals(5800L, p.lost[0].first)
        assertEquals(12_200L, p.lost[0].last)
        assertEquals(p.x(6000), p.x(10_000), 1e-9) // it stays where they were last
        assertEquals(0.7, p.x(16_000), 0.02)
    }

    /** The crop's largest step in 100 ms: [FAST] is more than it ever takes following someone who runs. */
    private fun step(p: Path, ms: Long) = (0L..ms - 100 step 10).maxOf { abs(p.x(it + 100) - p.x(it)) }
    private val FAST = 0.06

    /** Gone, and back at [there]: in frame from the first look, and no quicker on the way than in following. */
    private fun comesBack(from: Double, there: Double, gone: LongRange = 6000L..12_000L) {
        val l = looks(20_000) { if (it in gone) emptyList() else listOf(person(if (it < gone.first) from else there)) }
        val p = path(l, 20_000)
        val back = l.first { it.t > gone.last }.t
        holds(p, 20_000) { if (it < gone.first - 200) person(from) else if (it >= back) person(there) else null }
        assertTrue("a step of ${step(p, 20_000)} from $from to $there", step(p, 20_000) <= FAST)
        if (gone.last - gone.first > 4000) assertEquals("it stays where they were until it goes over", p.x(gone.first), p.x(gone.first + 500), 1e-9)
    }

    @Test fun aReturnAtTheOtherSideIsGlidedTo() = comesBack(0.2, 0.8)

    @Test fun aReturnNearAnEdge() { comesBack(0.5, 0.06); comesBack(0.5, 0.94) }

    @Test fun aReturnAfterALossBarelyLongEnough() = comesBack(0.12, 0.88, 6000L..7800L)

    @Test fun lostAtTheVeryStartAndTheVeryEnd() {
        val l = looks(20_000) { if (it in 5000..9000) listOf(person(0.75)) else emptyList() }
        val p = path(l, 20_000)
        holds(p, 20_000) { if (it in 5000..9000) person(0.75) else null }
        for (t in 0L..20_000 step 16) assertEquals("at $t: there before they are, and after", 0.75, p.x(t), 0.02)
        assertTrue(step(p, 20_000) <= FAST)
    }

    @Test fun backOnlyForAMoment() {
        val l = looks(20_000) { if (it < 5000) listOf(person(0.25)) else if (it == 10_000L) listOf(person(0.75)) else if (it >= 15_000) listOf(person(0.25)) else emptyList() }
        val p = path(l, 20_000)
        holds(p, 20_000) { if (it < 4800) person(0.25) else if (it == 10_000L) person(0.75) else if (it >= 15_000) person(0.25) else null }
        assertTrue("a step of ${step(p, 20_000)}", step(p, 20_000) <= FAST)
    }

    /** Still being looked through, the return isn't known: it stays; once it is, the way there is smooth. */
    @Test fun whatIsNotKnownYetIsNotLookedAhead() {
        val l = looks(20_000) { if (it in 6000..12_000) emptyList() else listOf(person(if (it < 6000) 0.2 else 0.8)) }
        val soFar = path(l.filter { it.t <= 11_000 }, 11_000)
        for (t in 6000L..11_000 step 100) assertEquals(soFar.x(6000), soFar.x(t), 1e-9)
        assertTrue(step(soFar, 11_000) <= FAST)
    }

    @Test fun shortLossGoesEvenlyBetween() {
        val l = looks(6000) { if (it in 2000..3000) emptyList() else listOf(person(0.2 + 0.5 * it / 6000)) }
        val p = path(l, 6000)
        holds(p, 6000) { person(0.2 + 0.5 * it / 6000) }
        assertTrue(p.lost.isEmpty())
    }

    @Test fun pictureCutJumps() {
        val l = looks(10_000) { listOf(if (it < 5000) person(0.2) else person(0.8, 0.5)) }
        val p = path(l, 10_000)
        assertEquals(listOf(4900L), p.cuts)
        assertEquals(0.2, p.x(4899), 1e-9)
        assertEquals(0.8, p.x(4900), 1e-9)
        holds(p, 10_000) { if (it < 4900) person(0.2) else person(0.8, 0.5) }
    }

    @Test fun ofTwoPeopleTheBigCentralOneAndATapTakesTheOther() {
        val l = looks(8000) { listOf(person(0.12, 0.4, 0.4), person(0.55)) }
        val p = path(l, 8000)
        holds(p, 8000) { person(0.55) }
        assertEquals(0.55, p.x(4000), 1e-9)
        val other = path(l, 8000, tap = Tap(3000, 0.12, 0.6))
        holds(other, 8000) { person(0.12, 0.4, 0.4) }
        assertTrue(other.x(0) < 0.2)
        assertTrue(other.x(8000) < 0.2)
    }

    @Test fun subjectAtTheEdge() {
        val b = Box(0.0, 0.2, 0.15, 0.7)
        val l = looks(4000) { listOf(b) }
        val p = path(l, 4000)
        holds(p, 4000) { b }
        assertEquals(p.cropW / 2, p.x(2000), 1e-9)
        val right = Box(0.85, 0.2, 0.15, 0.7)
        val q = path(looks(4000) { listOf(right) }, 4000)
        assertEquals(1 - q.cropW / 2, q.x(2000), 1e-9)
    }

    @Test fun lowCanvasMovesDown() {
        // 16:9 canvas over a 4:3 picture: only up and down can move
        val l = looks(8000) { listOf(Box(0.4, 0.05 + 0.4 * it / 8000, 0.15, 0.3)) }
        val p = SubjectTrack.path(l, 1440, 1080, 16.0 / 9, 8000)
        assertEquals(1.0, p.cropW, 0.0)
        assertEquals(0.75, p.cropH, 1e-9)
        holds(p, 8000, between(l) { it.first() })
        assertTrue(p.y(7900) > p.y(100) + 0.05)
    }

    @Test fun nobodyAtAll() {
        val p = path(looks(5000) { emptyList() }, 5000)
        assertEquals(listOf(0L..5000L), p.lost)
        for (t in 0L..5000 step 16) assertEquals(0.5, p.x(t), 0.0)
        assertEquals(0.5, path(emptyList(), 0).x(0), 0.0)
    }

    @Test fun veryShort() {
        val p = path(listOf(Look(0, listOf(person(0.8)))), 100)
        holds(p, 100) { person(0.8) }
        assertEquals(0.8, p.x(50), 1e-9)
        assertTrue(p.lost.isEmpty())
    }

    @Test fun threeHoursIsQuick() {
        val ms = 3 * 3600_000L
        val l = looks(ms) { listOf(person(0.5 + 0.3 * sin(it / 9000.0) + 0.004 * sin(it / 130.0)), person(0.08, 0.3, 0.6)) }
        val start = System.nanoTime()
        val p = path(l, ms)
        val took = (System.nanoTime() - start) / 1_000_000
        println("3 hours: $took ms")
        assertTrue("took $took ms", took < 20_000)
        holds(p, ms, between(l) { it.first() })
    }

    @Test fun randomWalksKeepTheRule() {
        val rnd = java.util.Random(7)
        repeat(30) {
            var cx = 0.5
            var v = 0.0
            val xs = DoubleArray(301) {
                v = (v + (rnd.nextDouble() - 0.5) * 0.03).coerceIn(-0.06, 0.06)
                if (rnd.nextInt(20) == 0) v = 0.0
                cx = (cx + v).coerceIn(0.05, 0.95)
                cx
            }
            val l = looks(60_000) { listOf(person(xs[(it / 200).toInt()])) }
            for (canvas in listOf(tall, 1.0, 0.8)) holds(path(l, 60_000, canvas), 60_000, between(l) { it.first() })
        }
    }

    /** Looks at times that don't fall on the path's own samples. */
    @Test fun oddLookTimes() {
        val l = (0L..300).map { Look(it * 217, listOf(person(if (it % 7 < 3) 0.3 else 0.62))) }
        val p = path(l, 300 * 217)
        for (look in l) {
            val b = look.boxes.first()
            inside(look.t, "across", p.x(look.t), p.cropW, b.x + 0.2 * b.w, b.x + 0.8 * b.w)
        }
    }

    @Test fun transformPutsTheCropMiddleInTheMiddle() {
        val m = SubjectTrack.frameTransform(0.5, 1.0, 0.75, 0.5)
        // the picture point 0.75 is +0.5 in frame units; shifted and scaled it is the middle
        assertEquals(0.0, (0.5 + m[0]) * m[2], 1e-12)
        assertEquals(1.0, (1.0 + m[0]) * m[2], 1e-12) // the picture's right edge is the frame's
        assertEquals(0.0, m[1], 1e-12)
        val low = SubjectTrack.frameTransform(1.0, 0.5, 0.5, 0.75)
        assertEquals(0.0, (-0.5 + low[1]) * low[3], 1e-12) // lower in the picture is negative here
    }
}
