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
        assertTrue(first.read().isEmpty())
        val looks = listOf(Look(0, listOf(Box(0.1, 0.2, 0.3, 0.4, 0.5))), Look(200, emptyList()))
        looks.forEach(first::add)
        file.appendText("400;0.1,0.2")
        val again = SubjectFinder.Kept(file)
        assertEquals(looks, again.read())
        assertFalse(again.done)
        again.add(Look(400, emptyList()))
        again.finish()
        val last = SubjectFinder.Kept(file)
        assertEquals(looks + Look(400, emptyList()), last.read())
        assertTrue(last.done)
    }

    @Test fun anotherSizeOrLengthIsAnotherFile() {
        val k = SubjectFinder.key("/a.mp4", 10, 1000)
        assertEquals(k, SubjectFinder.key("/a.mp4", 10, 1000))
        assertFalse(k == SubjectFinder.key("/a.mp4", 11, 1000))
        assertFalse(k == SubjectFinder.key("/a.mp4", 10, 1001))
    }

    @Test fun tilesCoverALongPicture() {
        assertEquals(listOf(listOf(0, 0, 360, 360), listOf(280, 0, 360, 360)), SubjectFinder.tiles(640, 360).map { it.toList() })
        assertEquals(listOf(listOf(0, 0, 360, 360), listOf(0, 280, 360, 360)), SubjectFinder.tiles(360, 640).map { it.toList() })
        assertTrue(SubjectFinder.tiles(640, 640).isEmpty())
        val right = SubjectFinder.tiles(640, 360)[1]
        assertTrue(SubjectFinder.cutByTile(Box(281.0, 100.0, 40.0, 80.0), right, 640, 360))
        assertFalse(SubjectFinder.cutByTile(Box(600.0, 100.0, 40.0, 80.0), right, 640, 360))
    }

    @Test fun oneBoxAPerson() {
        val a = Box(10.0, 10.0, 40.0, 100.0, 0.9)
        val same = Box(12.0, 12.0, 40.0, 100.0, 0.5)
        val beside = Box(60.0, 10.0, 40.0, 100.0, 0.7)
        assertEquals(listOf(a, beside), SubjectFinder.merge(listOf(same, beside, a)))
    }
}
