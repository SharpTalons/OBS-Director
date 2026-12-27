package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.SubjectTrack.Box
import dev.sharptalons.obsdirector.core.SubjectTrack.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SubjectFinderTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun keptLooksArePickedUpAndACutLineDropped() {
        val file = File(tmp.root, "subjects/a.looks")
        val first = SubjectFinder.Kept(file)
        first.read()
        assertTrue(first.found().looks.isEmpty())
        val looks = listOf(Look(0, listOf(Box(0.1, 0.2, 0.3, 0.4, 0.5))), Look(200, emptyList()))
        looks.forEach(first::add)
        first.cover(0, 200)
        file.appendText("400;0.1,0.2")
        val again = SubjectFinder.Kept(file)
        again.read()
        assertEquals(SubjectFinder.Found(looks, listOf(0L..200L)), again.found())
        // a later stretch, made first or not, keeps its place
        again.add(Look(5000, emptyList())); again.cover(5000, 6000)
        again.add(Look(400, emptyList())); again.cover(200, 400)
        val last = SubjectFinder.Kept(file)
        last.read()
        assertEquals(listOf(0L, 200L, 400L, 5000L), last.found().looks.map { it.t })
        assertEquals(listOf(0L..400L, 5000L..6000L), last.covered)
    }

    @Test fun onlyWhatIsNotKeptIsLookedAt() {
        assertEquals(listOf(0L..10_000L), SubjectFinder.missing(listOf(0L..4000L, 4100L..10_000L), emptyList()))
        assertEquals(listOf(1000L..2000L, 3000L..5000L), SubjectFinder.missing(listOf(0L..5000L), listOf(0L..1000L, 2000L..3000L)))
        assertTrue(SubjectFinder.missing(listOf(100L..900L), listOf(0L..1000L)).isEmpty())
    }

    @Test fun aFrameNothingIsMadeFromCanBeSkipped() {
        fun sample(vararg nal: Int) = byteArrayOf(0, 0, 0, 1, *nal.map { it.toByte() }.toByteArray(), 0, 0)
        assertTrue("a slice nothing refers to", SubjectFinder.unused(sample(0x01), 7))
        assertFalse("one that is referred to", SubjectFinder.unused(sample(0x41), 7))
        assertFalse("a key frame", SubjectFinder.unused(sample(0x65), 7))
        assertFalse("can't be told", SubjectFinder.unused(byteArrayOf(1, 2, 3, 4, 5, 6), 6))
        assertTrue("after the access unit delimiter", SubjectFinder.unused(byteArrayOf(0, 0, 1, 9, 0x10, 0, 0, 1, 1, 0, 0), 11))
    }

    @Test fun anotherSizeOrLengthIsAnotherFile() {
        val k = SubjectFinder.key("/a.mp4", 10, 1000)
        assertEquals(k, SubjectFinder.key("/a.mp4", 10, 1000))
        assertFalse(k == SubjectFinder.key("/a.mp4", 11, 1000))
        assertFalse(k == SubjectFinder.key("/a.mp4", 10, 1001))
    }

    @Test fun tilesCoverALongPicture() {
        assertEquals(listOf(listOf(0, 0, 360, 360), listOf(280, 0, 360, 360)), SubjectLooker.tiles(640, 360).map { it.toList() })
        assertEquals(listOf(listOf(0, 0, 360, 360), listOf(0, 280, 360, 360)), SubjectLooker.tiles(360, 640).map { it.toList() })
        assertTrue(SubjectLooker.tiles(640, 640).isEmpty())
        val right = SubjectLooker.tiles(640, 360)[1]
        assertTrue(SubjectLooker.cutByTile(Box(281.0, 100.0, 40.0, 80.0), right, 640, 360))
        assertFalse(SubjectLooker.cutByTile(Box(600.0, 100.0, 40.0, 80.0), right, 640, 360))
    }

    @Test fun oneBoxAPerson() {
        val a = Box(10.0, 10.0, 40.0, 100.0, 0.9)
        val same = Box(12.0, 12.0, 40.0, 100.0, 0.5)
        val beside = Box(60.0, 10.0, 40.0, 100.0, 0.7)
        assertEquals(listOf(a, beside), SubjectLooker.merge(listOf(same, beside, a)))
    }

    @Test fun readingWithoutRepairLeavesTheFileAndCountsAsUse() {
        val file = File(tmp.root, "a.looks")
        file.writeText("0\n200;0.1,0.2")
        file.setLastModified(1_000_000)
        val k = SubjectFinder.Kept(file)
        k.read(repair = false)
        assertEquals(listOf(0L), k.found().looks.map { it.t })
        assertEquals("0\n200;0.1,0.2", file.readText())
        assertTrue(file.lastModified() > 1_000_000)
    }

    @Test fun longUnusedGoFirstThenTheLeastRecentlyUsedOverTheLimit() {
        val day = 24 * 3600_000L
        val now = 1_000 * day
        fun file(name: String, daysAgo: Int, bytes: Int) = File(tmp.root, name).apply { writeBytes(ByteArray(bytes)); setLastModified(now - daysAgo * day) }
        val old = file("old.looks", 91, 1)
        val a = file("a.looks", 1, 40); val b = file("b.looks", 2, 40); val c = file("c.looks", 3, 40)
        val other = file("note.txt", 200, 500)
        SubjectFinder.prune(tmp.root, now, most = 100)
        assertEquals(listOf(false, true, true, false, true), listOf(old, a, b, c, other).map { it.exists() })
        SubjectFinder.prune(File(tmp.root, "none"), now)
    }

    @Test fun theDetectorNeverGetsThePictureItself() {
        val picture = "picture"
        fun copy(p: String) = String(p.toCharArray())
        assertFalse(SubjectFinder.handed(true, picture, ::copy) { it } === picture)
        assertEquals("part", SubjectFinder.handed(false, picture, ::copy) { "part" })
    }
}
