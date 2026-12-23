package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class CutsTest {
    // an extracted video: 2 s of extra time, 10 s of the clip (the recording's 100 s on), 2 s of extra time at the end
    private val a = listOf(VideoPart("a", 0, 2000), VideoPart("a", 2000, 12000, fileMs = 100_000), VideoPart("a", 12000, 14000))

    @Test fun totalAndWhereATimeIs() {
        assertEquals(14_000L, Cuts.total(a))
        assertEquals(2_000L, Cuts.startOf(a, 1))
        assertEquals(1 to 2_000L, Cuts.at(a, 2_000))      // a boundary belongs to the part that starts there
        assertEquals(1 to 5_000L, Cuts.at(a, 5_000))
        assertEquals(2 to 14_000L, Cuts.at(a, 99_000))    // past the end: the end of the last part
        assertEquals(0 to 0L, Cuts.at(a, -5))
        assertEquals(0 to 0L, Cuts.at(emptyList(), 100))
    }

    @Test fun splitKeepsFileTimesRight() {
        val s = Cuts.split(a, 5_000)
        assertEquals(4, s.size)
        assertEquals(VideoPart("a", 2000, 5000, fileMs = 100_000), s[1])
        assertEquals(VideoPart("a", 5000, 12000, fileMs = 103_000), s[2])
        assertEquals(14_000L, Cuts.total(s))
        // extra time (no moment) stays without one
        assertEquals(-1L, Cuts.split(a, 1_000)[1].fileMs)
    }

    @Test fun splitNeverMakesAPartUnderThreeTenths() {
        assertSame(a, Cuts.split(a, 2_100))   // 0.1 s into a part
        assertSame(a, Cuts.split(a, 11_900))  // 0.1 s from its end
        assertSame(a, Cuts.split(a, 2_000))   // on a boundary
        assertSame(a, Cuts.split(a, 20_000))  // outside
        assertEquals(4, Cuts.split(a, 2_300).size)
    }

    @Test fun deleteKeepsTheLastPartAndOneSecond() {
        assertEquals(listOf(a[0], a[2]), Cuts.delete(a, 1))
        val one = listOf(VideoPart("a", 0, 5000))
        assertSame(one, Cuts.delete(one, 0))
        assertSame(a, Cuts.delete(a, 7))
        // 0.6 s and 0.9 s: taking either leaves under a second
        val two = listOf(VideoPart("a", 0, 600), VideoPart("a", 0, 900))
        assertSame(two, Cuts.delete(two, 0))
        assertSame(two, Cuts.delete(two, 1))
    }

    @Test fun cutRangeOverSeveralParts() {
        val out = Cuts.cutRange(a, 1_000, 8_000)
        assertEquals(listOf(VideoPart("a", 0, 1000), VideoPart("a", 8000, 12000, fileMs = 106_000), VideoPart("a", 12000, 14000)), out)
        assertEquals(7_000L, Cuts.total(out))
        // across all three
        val wide = Cuts.cutRange(a, 1_000, 13_000)
        assertEquals(listOf(VideoPart("a", 0, 1000), VideoPart("a", 13000, 14000)), wide)
        // a cut in the middle of one part splits it in two
        val mid = Cuts.cutRange(a, 5_000, 6_000)
        assertEquals(listOf(a[0], VideoPart("a", 2000, 5000, fileMs = 100_000), VideoPart("a", 6000, 12000, fileMs = 104_000), a[2]), mid)
    }

    @Test fun cutRangeDropsSliversAndRefusesToEmptyTheProject() {
        // 0.1 s of the first part would be left: it goes too
        assertEquals(listOf(VideoPart("a", 8000, 12000, fileMs = 106_000), a[2]), Cuts.cutRange(a, 100, 8_000))
        assertSame(a, Cuts.cutRange(a, 0, 14_000))
        assertSame(a, Cuts.cutRange(a, 0, 13_500))   // 0.5 s would be left
        assertSame(a, Cuts.cutRange(a, 5_000, 5_000))
        assertSame(a, Cuts.cutRange(a, 9_000, 3_000))
    }

    @Test fun trimsAreHeldByTheNeighbourTheFileAndTheLeastLengths() {
        val s = listOf(VideoPart("a", 0, 5000, fileMs = 100_000), VideoPart("a", 5000, 9000, fileMs = 105_000))
        // later: cuts more, fileMs follows
        assertEquals(VideoPart("a", 6000, 9000, fileMs = 106_000), Cuts.trimStart(s, 1, 6_000, 0)[1])
        // never closer than 0.3 s to its own end
        assertEquals(8_700L, Cuts.trimStart(s, 1, 99_999, 0)[1].fromMs)
        // earlier than the part before ends: held there
        assertSame(s, Cuts.trimStart(s, 1, 4_000, 0))
        // the end: the next part on the file holds it, so does the file's length
        assertSame(s, Cuts.trimEnd(s, 0, 7_000, 20_000))
        assertEquals(12_000L, Cuts.trimEnd(s, 1, 30_000, 12_000)[1].toMs)
        assertEquals(5_300L, Cuts.trimEnd(s, 1, 5_100, 0)[1].toMs)
        // a part that doesn't touch the other on the file may grow into the gap
        val gap = listOf(VideoPart("a", 0, 3000, fileMs = 100_000), VideoPart("a", 8000, 9000, fileMs = 108_000))
        assertEquals(VideoPart("a", 5000, 9000, fileMs = 105_000), Cuts.trimStart(gap, 1, 5_000, 0)[1])
        assertEquals(7_000L, Cuts.trimEnd(gap, 0, 7_000, 20_000)[0].toMs)
        // a file of unknown length (its source missing): no growing out at all, shortening still works
        assertSame(gap, Cuts.trimEnd(gap, 0, 7_000, 0))
        assertEquals(2_000L, Cuts.trimEnd(gap, 0, 2_000, 0)[0].toMs)
        // other files are no neighbours
        val other = listOf(VideoPart("b", 0, 5000), VideoPart("a", 5000, 9000))
        assertEquals(1_000L, Cuts.trimStart(other, 1, 1_000, 0)[1].fromMs)
    }

    @Test fun trimNeverGoesBeforeTheRecordingOrUnderOneSecond() {
        // the first moment is 0.4 s into the recording: it can go back 0.4 s and no further
        val p = listOf(VideoPart("a", 1000, 5000, fileMs = 400))
        val t = Cuts.trimStart(p, 0, 0, 0)[0]
        assertEquals(VideoPart("a", 600, 5000, fileMs = 0), t)
        // the whole project is 1.5 s: it may lose only 0.5 s
        val short = listOf(VideoPart("a", 0, 1500))
        assertEquals(1_000L, Cuts.trimEnd(short, 0, 100, 0)[0].toMs)
        assertEquals(500L, Cuts.trimStart(short, 0, 1_400, 0)[0].fromMs)
    }

    @Test fun momentsFollowTheCuts() {
        val cut = Cuts.cutRange(a, 1_000, 8_000)
        assertEquals(2_000L, Cuts.carry(9_000, a, cut))
        assertNull(Cuts.carry(5_000, a, cut))
        // where something stops, the moment before it is followed
        assertEquals(1_000L, Cuts.carry(1_000, a, cut, end = true))
        assertEquals(7_000L, Cuts.carry(14_000, a, cut))
    }

    @Test fun wordsStayWithTheirMomentsOrGo() {
        val cut = Cuts.cutRange(a, 1_000, 8_000)
        val inside = WordBlock("1", "text", "gone", fromMs = 1_500, toMs = 3_000)
        val partly = WordBlock("2", "text", "short", fromMs = 7_000, toMs = 10_000)
        val after = WordBlock("3", "lower", "moved", fromMs = 9_000, toMs = 11_000, x = 0.3f, scale = 1.5f)
        val before = WordBlock("4", "title", "same", fromMs = 0, toMs = 500)
        val out = Cuts.carryWords(listOf(inside, partly, after, before), a, cut)
        assertEquals(listOf("2", "3", "4"), out.map { it.id })
        assertEquals(1_000L to 3_000L, out[0].fromMs to out[0].toMs)
        assertEquals(2_000L to 4_000L, out[1].fromMs to out[1].toMs)
        // everything else about them stays
        assertEquals(0.3f, out[1].x, 0f); assertEquals(1.5f, out[1].scale, 0f)
        assertSame(before, out[2])
        // nothing changed: nothing touched
        val words = listOf(inside)
        assertSame(words, Cuts.carryWords(words, a, a))
    }

    @Test fun wordsShiftWhenAnEndIsPulledOutwards() {
        val s = listOf(VideoPart("a", 5000, 9000, fileMs = 105_000))
        val longer = Cuts.trimStart(s, 0, 4_000, 0)
        val w = WordBlock("1", "text", "x", fromMs = 1_000, toMs = 3_000)
        val out = Cuts.carryWords(listOf(w), s, longer).single()
        assertEquals(2_000L to 4_000L, out.fromMs to out.toMs)
    }

    @Test fun photosGoOrStayWhenTheirMomentIsCut() {
        val cut = Cuts.cutRange(a, 1_000, 8_000)
        val gone = PhotoBlock("g", "p", fromMs = 2_000, toMs = 4_000)
        val ok = PhotoBlock("k", "p", fromMs = 9_000, toMs = 11_000)
        assertEquals(listOf("k"), Cuts.carryPhotos(listOf(gone, ok), a, cut).map { it.id })
        // asked to keep: it shows as long as before from where its moment was
        val kept = Cuts.carryPhotos(listOf(gone), a, cut, setOf("g")).single()
        assertEquals(1_000L to 3_000L, kept.fromMs to kept.toMs)
    }

    @Test fun whatThePersonTookOutIsNotTheSoundChanging() {
        val cut = Cuts.cutRange(a, 1_000, 8_000)
        assertEquals(listOf(100_000L to 106_000L), Cuts.dropped(a, cut))
        assertEquals(emptyList<Pair<Long, Long>>(), Cuts.dropped(a, a))
        // extra time stands for no moment
        assertEquals(emptyList<Pair<Long, Long>>(), Cuts.dropped(a, listOf(a[1])))
    }

    @Test fun aSoundProjectStartsFromWhatTheClipKeeps() {
        val c = Clip("c", 1_000, 11_000, skips = listOf(Skip(4_000, 6_000)))
        assertEquals(listOf(VideoPart("", 1000, 4000, 1000), VideoPart("", 6000, 11000, 6000)), Cuts.ofClip(c))
    }

    @Test fun rebaseSoundKeepsTheCutsAndAddsWhatTheClipGained() {
        val old = Clip("c", 1_000, 11_000)
        // the person cut 5-7 s out; later the clip got 2 s longer at the end and 1 s shorter at the start
        val mine = listOf(VideoPart("", 1000, 5000, 1000), VideoPart("", 7000, 11000, 7000))
        val now = Clip("c", 2_000, 13_000)
        assertEquals(listOf(VideoPart("", 2000, 5000, 2000), VideoPart("", 7000, 13000, 7000)), Cuts.rebase(mine, old, now))
        // longer at the start: the new sound comes first, joined to the first part
        val earlier = Clip("c", 500, 11_000)
        assertEquals(listOf(VideoPart("", 500, 5000, 500), VideoPart("", 7000, 11000, 7000)), Cuts.rebase(mine, old, earlier))
        // a cut-out added to the clip takes that stretch out of the parts
        val withSkip = Clip("c", 1_000, 11_000, skips = listOf(Skip(8_000, 9_000)))
        assertEquals(listOf(mine[0], VideoPart("", 7000, 8000, 7000), VideoPart("", 9000, 11000, 9000)), Cuts.rebase(mine, old, withSkip))
        // nothing changed: the same list
        assertSame(mine, Cuts.rebase(mine, old, old))
        // everything it had is gone: start again from the clip
        assertEquals(listOf(VideoPart("", 20_000, 30_000, 20_000)), Cuts.rebase(mine, old, Clip("c", 20_000, 30_000)))
    }

    @Test fun rebaseVideoByTimeInTheRecording() {
        val old = Clip("c", 100_000, 110_000)
        val now = Clip("c", 101_000, 105_000)
        val out = Cuts.rebase(a, old, now)
        assertEquals(listOf(a[0], VideoPart("a", 3000, 7000, fileMs = 101_000), a[2]), out)
        // a video never gains sound by itself: that is the fill-in's job
        assertEquals(a, Cuts.rebase(a, old, Clip("c", 100_000, 112_000)))
    }

    @Test fun mergeRanges() {
        assertEquals(listOf(1L to 9L, 20L to 30L), Cuts.mergeRanges(listOf(20L to 30L, 1L to 5L, 4L to 9L)))
    }
}
