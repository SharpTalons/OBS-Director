package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Looking once round the person followed finds the same path as looking three times at every look, for far fewer runs. */
class SubjectLookerTest {
    private val w = 640
    private val h = 360

    /** Who is there at a time, in pixels; [scene] changes when the picture cuts. */
    private class Scene(val ms: Long, val people: (Long) -> List<Box>, val shade: (Long) -> Int = { 100 })

    private fun person(cx: Double, tall: Double, feet: Double = 320.0) = Box(cx - tall * 0.19, feet - tall, tall * 0.38, tall, 0.9)
    private fun walk(t: Long, from: Long, to: Long, a: Double, b: Double) = a + (b - a) * ((t - from).toDouble() / (to - from)).coerceIn(0.0, 1.0)

    /** A detector that sees anyone at least 3/4 in the part and at least a seventh of its height (a small one needs a near look). */
    private fun seen(people: List<Box>, part: IntArray): List<Box> = people.mapNotNull { p ->
        val x = max(p.x, part[0].toDouble()); val y = max(p.y, part[1].toDouble())
        val r = min(p.x + p.w, (part[0] + part[2]).toDouble()); val b = min(p.y + p.h, (part[1] + part[3]).toDouble())
        if (r <= x || b <= y || (r - x) * (b - y) < 0.75 * p.w * p.h || p.h < part[3] / 7.0 || (part[2] == w && p.h < h / 4.5)) null
        else Box(x - part[0], y - part[1], r - x, b - y, p.score)
    }

    private class Run(val looks: List<Look>, val runs: Int)

    private fun three(s: Scene): Run {
        var runs = 0
        val looks = (0L..s.ms step 200).map { t ->
            val people = s.people(t)
            fun at(part: IntArray) = seen(people, part).map { it.copy(x = it.x + part[0], y = it.y + part[1]) }.also { runs++ }
            val found = ArrayList(at(intArrayOf(0, 0, w, h)))
            if (found.none { it.h >= 0.5 * h }) for (tile in SubjectLooker.tiles(w, h)) found += at(tile).filter { !SubjectLooker.cutByTile(it, tile, w, h) }
            Look(t, SubjectLooker.merge(found).map { Box(it.x / w, it.y / h, it.w / w, it.h / h, it.score) })
        }
        return Run(looks, runs)
    }

    private fun once(s: Scene): Run {
        var now = 0L
        val looker = SubjectLooker(w, h) { part -> seen(s.people(now), part) }
        val looks = (0L..s.ms step 200).map { t -> now = t; looker.look(t, IntArray(32 * 18) { s.shade(t) }) }
        return Run(looks, looker.runs)
    }

    /** The furthest the two paths are apart, in pictures, and both numbers of runs. */
    private fun compare(name: String, s: Scene, within: Double = 0.02) {
        val a = three(s); val b = once(s)
        for (canvas in listOf(9.0 / 16, 1.0)) {
            val p = SubjectTrack.path(a.looks, w, h, canvas, s.ms); val q = SubjectTrack.path(b.looks, w, h, canvas, s.ms)
            var apart = 0.0
            for (t in 0L..s.ms step 50) apart = max(apart, abs(p.x(t) - q.x(t)))
            println("LOOKS $name canvas=${"%.2f".format(canvas)} runs ${a.runs} -> ${b.runs}, paths apart at most ${"%.4f".format(apart)}")
            assertTrue("$name: the paths part by $apart", apart <= within)
            assertEquals("$name: lost stretches", p.lost, q.lost)
        }
        assertTrue("$name: fewer runs, ${a.runs} -> ${b.runs}", b.runs < a.runs * 0.6)
    }

    @Test fun aPreacherFarOffWalkingFromEdgeToEdge() = compare("walking", Scene(24_000, { t -> listOf(person(walk(t, 3000, 19_000, 70.0, 570.0), 110.0)) }))

    @Test fun someoneCrossingInFront() = compare("crossing", Scene(24_000, { t ->
        listOf(person(walk(t, 3000, 19_000, 120.0, 500.0), 120.0)) + if (t in 6000..18_000) listOf(person(walk(t, 6000, 18_000, 600.0, 60.0), 80.0, 340.0)) else emptyList()
    }))

    @Test fun aPictureCutToAnotherPlace() = compare("cut", Scene(20_000, { t -> listOf(if (t < 10_000) person(150.0, 110.0) else person(480.0, 90.0, 300.0)) },
        { t -> if (t < 10_000) 100 else 180 }))

    @Test fun runningAcross() = compare("running", Scene(8_000, { t -> listOf(person(walk(t, 2000, 4000, 80.0, 560.0), 120.0)) }), within = 0.03)

    @Test fun goneForAWhileAndBack() = compare("gone", Scene(20_000, { t -> if (t in 6000..13_000) emptyList() else listOf(person(if (t < 6000) 200.0 else 420.0, 110.0)) }))

    @Test fun theWindowHoldsThemAndTheirNextStep() {
        val b = person(300.0, 100.0)
        val part = SubjectLooker.window(b, w, h)
        assertEquals(200, part[2])
        assertTrue(part[0] <= b.x - 50 && part[0] + part[2] >= b.x + b.w + 50)
        assertEquals("someone large: the whole picture, once", listOf(0, 0, w, h), SubjectLooker.window(person(300.0, 250.0), w, h).toList())
    }
}
