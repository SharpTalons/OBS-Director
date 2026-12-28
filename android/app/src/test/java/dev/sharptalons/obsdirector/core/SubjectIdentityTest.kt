package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import dev.sharptalons.obsdirector.core.SubjectTrack.Motion
import dev.sharptalons.obsdirector.core.SubjectTrack.Tap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

/** Keeping to the same person: by what they look like, through misses, losses, cuts, pans and a tap. */
class SubjectIdentityTest {
    @get:Rule val tmp = TemporaryFolder()

    private val w = 640
    private val h = 360
    private val red = 0xffc02020.toInt()
    private val blue = 0xff2030c0.toInt()
    private val wall = 0xff808080.toInt()

    /** A picture with a plain wall and, on it, people: a box in pixels and the colour they wear, with some cloth to it. */
    private fun picture(vararg people: Pair<Box, Int>) = Picture(w, h, IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        val on = people.firstOrNull { (b, _) -> x >= b.x && x < b.x + b.w && y >= b.y && y < b.y + b.h }
        if (on == null) wall
        // (an uneven pattern, fixed to them)
        else if (java.util.Random(((x - on.first.x.toInt()) / 7) * 131L + (y - on.first.y.toInt()) / 9).apply { nextInt() }.nextInt(4) == 0) 0xff101010.toInt() else on.second
    })

    private fun sig(colour: Int) = Signature.of(picture(Box(100.0, 50.0, 80.0, 250.0) to colour), Box(100.0, 50.0, 80.0, 250.0))!!

    private val subject = sig(red)
    private val other = sig(blue)

    /** In fractions of the picture: someone whose middle is at [cx], [tall] high. */
    private fun person(cx: Double, tall: Double = 0.6, who: Signature? = subject, score: Double = 0.9) =
        Box(cx - tall * 0.12, 0.25, tall * 0.24, tall, score, who)

    private fun looks(ms: Long, cuts: List<Long> = emptyList(), who: (Long) -> List<Box>) =
        (0L..ms step 100).map { Look(it, who(it), it in cuts, Motion(0.0, 0.0, 1.0)) }

    private fun path(looks: List<Look>, ms: Long, tap: Tap? = null) = SubjectTrack.path(looks, w, h, 9.0 / 16, ms, tap)

    @Test fun someoneElseIsLikeThemOrNot() {
        assertTrue(subject.like(sig(red)) > 0.99)
        assertTrue("red and blue: ${subject.like(other)}", subject.like(other) < SubjectTrack.UNLIKE)
    }

    @Test fun afterALossNobodyElseIsTakenForThem() {
        val l = looks(20_000) { if (it < 5000) listOf(person(0.3)) else if (it in 8000..11_000) listOf(person(0.75, who = other)) else emptyList() }
        val p = path(l, 20_000)
        for (t in 0L..20_000 step 100) assertEquals("at $t", 0.3, p.x(t), 0.01)
        assertTrue("said to be lost", p.lost.any { 12_000 > it.first && 12_000 < it.last })
    }

    @Test fun andTheyAreTakenUpAgainWhereverTheyComeBack() {
        val l = looks(20_000) { if (it < 5000) listOf(person(0.25)) else if (it < 9000) emptyList() else listOf(person(0.45, 0.62, other), person(0.8)) }
        assertEquals(0.8, path(l, 20_000).x(18_000), 0.02)
    }

    @Test fun someoneMissedAsOthersAppearIsNoPictureCut() {
        val l = looks(8000) { if (it in 3000..3900) listOf(person(0.85, who = other), person(0.1, who = other)) else listOf(person(0.45)) }
        val p = path(l, 8000)
        assertTrue("cuts: ${p.cuts}", p.cuts.isEmpty())
        assertEquals(0.45, p.x(3500), 0.01)
    }

    @Test fun afterACutTheSamePersonNotTheLargestOne() {
        val l = looks(20_000, listOf(8000)) { if (it < 8000) listOf(person(0.3)) else listOf(person(0.5, 0.7, other), person(0.82, 0.45)) }
        assertEquals(0.82, path(l, 20_000).x(15_000), 0.02)
    }

    @Test fun afterACutWithNobodyAlikeItIsTheProminentOneOnlyWithoutATap() {
        val l = looks(20_000, listOf(8000)) { if (it < 8000) listOf(person(0.3)) else listOf(person(0.6, 0.7, other)) }
        assertEquals(0.6, path(l, 20_000).x(15_000), 0.02)
        val tapped = path(l, 20_000, Tap(2000, 0.3, 0.5))
        assertEquals("a chosen person: the crop holds still", 0.3, tapped.x(15_000), 0.02)
        assertTrue(tapped.lost.any { 15_000 > it.first && 15_000 < it.last })
    }

    @Test fun aChosenPersonStaysChosenThroughEveryShot() {
        val l = looks(20_000, listOf(6000, 12_000)) { t ->
            when {
                t < 6000 -> listOf(person(0.3, 0.65, other), person(0.75, 0.45))
                t < 12_000 -> listOf(person(0.2, 0.45), person(0.6, 0.65, other))
                else -> listOf(person(0.45, 0.65, other), person(0.85, 0.45))
            }
        }
        val p = path(l, 20_000, Tap(2000, 0.75, 0.4))
        assertEquals(0.75, p.x(3000), 0.02); assertEquals(0.2, p.x(9000), 0.02); assertEquals(0.84, p.x(18_000), 0.03)
        val plan = SubjectPlan.track(SubjectPlan.Known(w, h, l, listOf(0L..20_000L)), 9.0 / 16, listOf(FollowTap("/a.mp4", 0, 2000, 0.75, 0.4)))
        assertEquals("and in the project", 0.84, plan.path.x(18_000), 0.03)
    }

    @Test fun aWeakFindGoesOnWithThemButStartsNobody() {
        val l = looks(8000) { listOf(person(0.3 + 0.3 * it / 8000, score = if (it < 1000) 0.9 else 0.15)) }
        val p = path(l, 8000)
        assertTrue(p.lost.isEmpty())
        assertEquals(0.6, p.x(8000), 0.03)
        val nobody = path(looks(8000) { listOf(person(0.8, score = 0.2)) }, 8000)
        assertEquals(0.5, nobody.x(4000), 0.01)
    }

    @Test fun theCamerasPanIsTakenOutBeforeLinking() {
        // the camera swings: everyone goes a fifth of the picture between two looks
        val l = (0L..4000 step 100).map { t ->
            val at = if (t < 2000) 0.3 else 0.62
            Look(t, listOf(person(at), person(at + 0.3, who = subject)), false, Motion(if (t == 2000L) 0.32 else 0.0, 0.0, 1.0))
        }
        val p = path(l, 4000, Tap(500, 0.3, 0.5))
        assertEquals(0.62, p.x(3500), 0.02)
    }

    @Test fun aSecondBoxMostlyInsideIsAPartOfThem() {
        val whole = Box(100.0, 20.0, 200.0, 330.0, 0.9)
        val half = Box(220.0, 30.0, 110.0, 320.0, 0.5)
        assertEquals(listOf(whole), SubjectLooker.merge(listOf(half, whole)))
    }

    @Test fun someoneNearIsAimedAtByTheirFace() {
        // the box reaches out to a hand: its middle is not where they are
        val l = looks(4000) { listOf(Box(0.2, 0.1, 0.7, 0.9, 0.9, subject, head = 0.35)) }
        assertEquals(0.35, path(l, 4000).x(2000), 0.05)
    }

    /** In a crowd of more than eight the followed one must not be left out, nor the weak finds that keep hold of them. */
    @Test fun theDetectorIsAskedForManyPeopleAndForWeakFinds() {
        assertTrue(SubjectFinder.MAX_FOUND >= 25)
        assertTrue(SubjectFinder.MIN_SCORE <= 0.12f)
    }

    // --- weak finds, scraps and cross-fades ---

    /** A signature made by hand: the same shares of its colours ([parts]: bin to share) for head, upper and lower body. */
    private fun made(vararg parts: Pair<Int, Double>) = Signature(ByteArray(36) { i ->
        (kotlin.math.sqrt(parts.firstOrNull { it.first == i % 12 }?.second ?: 0.0) * 255).toInt().toByte()
    })

    @Test fun aWeakFindBesideThemDoesNotTakeThemAway() {
        // missed from 3 s on, while something faintly like a person drifts off from beside them
        val l = looks(8000) { listOf(if (it < 3000) person(0.25) else person(0.36 + 0.3 * (it - 3000) / 5000, score = 0.16)) }
        val p = path(l, 8000)
        assertEquals(0.25, p.x(8000), 0.02)
    }

    @Test fun aScrapDoesNotShutOutSomeoneFarMoreInTheVideo() {
        val nearly = subject.mix(other, 0.2)
        assertTrue(subject.like(nearly) in SubjectTrack.SAME_LIKE..0.97)
        // after the cut a small figure looks exactly like them for two seconds; they themselves, a shade off, stay on
        val l = looks(20_000, listOf(5000)) {
            if (it < 5000) listOf(person(0.3)) else listOfNotNull(person(0.75, 0.6, nearly), person(0.15, 0.2).takeIf { _ -> it < 7000 })
        }
        assertEquals(0.75, path(l, 20_000).x(15_000), 0.03)
    }

    @Test fun whoGoesOnWhereTheyLeftOffIsNotTakenForSomebodyElse() {
        val learnt = made(0 to 0.62, 1 to 0.38)
        val facing = made(0 to 1.0)
        val turned = made(1 to 1.0)
        val beside = made(1 to 0.9, 2 to 0.1) // more like them turned than what is known of them is
        val l = looks(14_000, listOf(6000)) { t ->
            when {
                t < 6000 -> listOf(person(0.3, who = learnt))
                t <= 10_000 -> listOf(person(0.3, who = facing), person(0.75, who = beside))
                t < 10_500 -> listOf(person(0.75, who = beside))
                else -> listOf(person(0.37, 0.5, turned), person(0.75, who = beside))
            }
        }
        val shots = SubjectTrack.subject(l, w.toDouble() / h, 14_000, Tap(2000, 0.3, 0.5))
        assertTrue("still them after turning", shots.last().seen.any { it.first > 12_000 && it.second.cx < 0.5 })
    }

    /** The small grey picture of a look: a scene of blocks, one for each [seed]. */
    private fun scene(seed: Long) = java.util.Random(seed).let { r ->
        val block = IntArray(8 * 6) { 20 + r.nextInt(200) }
        IntArray(32 * 18) { block[it % 32 / 4 + it / 32 / 3 * 8] }
    }

    private fun watched(thumbs: (Long) -> IntArray): List<Long> {
        val watch = FadeWatch()
        return (0L..6000 step 100).mapNotNull { watch.look(it, thumbs(it)) }
    }

    @Test fun aCrossFadeIsOneCutInItsMiddle() {
        val a = scene(1); val b = scene(9)
        val found = watched { t -> val k = ((t - 2000) / 1000.0).coerceIn(0.0, 1.0); IntArray(a.size) { (a[it] + k * (b[it] - a[it])).toInt() } }
        assertEquals(1, found.size)
        assertEquals(2500.0, found[0].toDouble(), 200.0)
    }

    @Test fun aPanAWalkerOrAChangeOfLightIsNoCrossFade() {
        val a = scene(1)
        assertTrue("light", watched { t -> IntArray(a.size) { (a[it] * if (t < 3000) 1.0 else 0.5).toInt() } }.isEmpty())
        assertTrue("pan", watched { t -> IntArray(a.size) { i -> a[i / 32 * 32 + (i % 32 + (t / 100).toInt()) % 32] } }.isEmpty())
        assertTrue("walker", watched { t -> IntArray(a.size) { i -> val at = (t / 200).toInt(); if (i % 32 in at until at + 10) 250 else a[i] } }.isEmpty())
    }

    @Test fun theShotEndsWhereTheFadeWasAndItIsKept() {
        val l = looks(8000) { listOf(if (it < 4000) person(0.2) else person(0.8)) }.map { if (it.t == 4800L) it.copy(faded = 4000) else it }
        assertEquals(1, path(l, 8000).cuts.size)
        assertEquals(4000L, LookLines.read(LookLines.write(l.first { it.faded != null }))!!.faded)
    }

    // --- the looker ---

    private fun thumb() = IntArray(32 * 18) { 100 }

    /** A detector that sees those of [people] wholly inside the part it is given, and, where [tiny], only in a part that small. */
    private fun seen(people: List<Box>, part: IntArray, tiny: Int = w) = people.filter {
        it.x >= part[0] && it.y >= part[1] && it.x + it.w <= part[0] + part[2] && it.y + it.h <= part[1] + part[3] && part[2] <= tiny
    }.map { it.copy(x = it.x - part[0], y = it.y - part[1]) }

    @Test fun onceLostEveryLookSearchesCloserUntilTheyAreFound() {
        val far = Box(40.0, 30.0, 12.0, 40.0, 0.9)
        var t = 0L
        val looker = SubjectLooker(w, h) { part -> if (t >= 3000) seen(listOf(far), part, tiny = 240) else emptyList() }
        var found = 0L
        while (t < 8000 && found == 0L) { if (looker.look(t, thumb()).boxes.isNotEmpty()) found = t; t += 100 }
        assertTrue("found by ${found} ms", found in 3000..4500)
    }

    @Test fun whereTheDetectorMissesThemThePictureSaysWhereTheyWent() {
        var t = 0L
        fun at(ms: Long) = Box(200.0 + ms / 20.0, 90.0, 60.0, 200.0, 0.9)
        val looker = SubjectLooker(w, h) { part -> if (t in 2000..2900) emptyList() else seen(listOf(at(t)), part) }
        while (t <= 2900) {
            val look = looker.look(t, thumb(), picture(at(t) to red))
            if (t in 2100..2900) {
                val b = look.boxes.singleOrNull { it.tracked }
                assertNotNull("at $t", b)
                assertEquals("at $t", at(t).cx / w, b!!.cx, 0.03)
            }
            t += 100
        }
    }

    @Test fun aFaceIsReportedInPixelsOfThePartItWasLookedForIn() {
        val near = Box(w * 0.5, h * 0.1, w * 0.35, h * 0.85, 0.9)
        val face = Box(w * 0.55, h * 0.15, w * 0.06, h * 0.15, 0.9)
        val looker = SubjectLooker(w, h, null, { part -> seen(listOf(face), part) }) { part -> seen(listOf(near), part) }
        val b = looker.look(0, thumb(), picture(near to red)).boxes.single()
        assertEquals(face.cx / w, b.head!!, 0.01)
    }

    @Test fun thePersonChosenIsTheOneLookedRound() {
        val large = Box(60.0, 60.0, 80.0, 250.0, 0.9)
        val small = Box(480.0, 120.0, 40.0, 110.0, 0.9)
        val parts = ArrayList<IntArray>()
        val person = Signature.of(picture(small to red), small)!!
        var t = 0L
        val looker = SubjectLooker(w, h, person, null) { part -> parts += part; seen(listOf(large, small), part) }
        while (t <= 4000) { looker.look(t, thumb(), picture(large to blue, small to red)); t += 100 }
        val windows = parts.filter { it[2] < h }
        assertTrue("close looks", windows.size > 5)
        assertTrue("round the chosen one", windows.all { it[0] <= small.x && it[0] + it[2] >= small.x + small.w })
    }

    @Test fun thePictureSaysHowTheCameraMoved() {
        val noise = java.util.Random(3)
        val far = IntArray((w + 80) * h) { 0 }.also { a -> for (y in 0 until h step 12) for (x in 0 until w + 80 step 12) {
            val v = 0xff000000.toInt() or (noise.nextInt(200) * 0x010101)
            for (j in y until minOf(y + 12, h)) for (i in x until minOf(x + 12, w + 80)) a[j * (w + 80) + i] = v
        } }
        fun from(left: Int) = Picture(w, h, IntArray(w * h) { far[(it / w) * (w + 80) + left + it % w] })
        val m = PictureMotion()
        m.step(from(40))
        val moved = m.step(from(20)).motion
        assertEquals("the picture went right", 20.0 / w, moved.dx, 0.008)
        assertEquals(0.0, moved.dy, 0.01)
    }

    @Test fun looksAreKeptWithWhatIsKnownOfThemAndASecondLookAddsToThem() {
        val look = Look(200, listOf(person(0.3).copy(head = 0.31), person(0.7, who = other).copy(tracked = true), Box(0.1, 0.1, 0.1, 0.2, 0.15)), true, Motion(0.01, -0.02, 1.05))
        val back = LookLines.read(LookLines.write(look))!!
        assertEquals(listOf(true, Motion(0.01, -0.02, 1.05)), listOf(back.cut, back.motion))
        assertEquals(look.boxes.map { listOf(it.sig, it.tracked) }, back.boxes.map { listOf(it.sig, it.tracked) })
        assertEquals(0.31, back.boxes[0].head!!, 1e-4)
        assertNull(LookLines.read("400;0.1,0.2"))

        val file = File(tmp.root, "a.looks")
        val kept = SubjectFinder.Kept(file)
        kept.read()
        kept.add(Look(200, listOf(person(0.3)), false, Motion(0.0, 0.0, 1.0)))
        kept.cover(0, 200)
        val tap = FollowTap("/a.mp4", 0, 200, 0.3, 0.5)
        assertEquals(subject, kept.person(tap))
        kept.addTo(Look(200, listOf(person(0.3), person(0.8, who = other))))
        kept.cover(0, 200, "200,0.3,0.5")
        val again = SubjectFinder.Kept(file)
        again.read()
        assertEquals(2, again.found().looks.single().boxes.size)
        assertEquals(listOf(0L..200L), again.coveredFor("200,0.3,0.5"))
        assertTrue(abs(again.found().looks.single().motion!!.s - 1.0) < 1e-9)
    }

    @Test fun aTapTakesThePersonOfItsOwnMomentThoughTheNextLookHasOnlyTheOneFollowed() {
        val kept = SubjectFinder.Kept(File(tmp.root, "b.looks"))
        kept.read()
        kept.add(Look(200, listOf(person(0.3), person(0.8, who = other)), false, Motion(0.0, 0.0, 1.0)))
        kept.add(Look(280, listOf(person(0.3)), false, Motion(0.0, 0.0, 1.0)))
        assertEquals(other, kept.person(FollowTap("/a.mp4", 0, 200, 0.8, 0.5)))
        assertNull(kept.person(FollowTap("/a.mp4", 0, 200, 0.05, 0.5)))
    }
}
