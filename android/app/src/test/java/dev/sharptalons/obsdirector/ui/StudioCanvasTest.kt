package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudioCanvasTest {
    @Test fun theShapesFromTheMostUprightToTheWidestAndEveryOneIsThere() {
        assertEquals(listOf("9:16", "3:4", "1:1", "4:3", "16:9"), CANVAS_SHAPES.map { it.label })
        assertEquals(StudioExport.Shape.entries.toSet(), CANVAS_SHAPES.toSet())
    }

    @Test fun threeByFour() {
        val s = StudioExport.Shape.PORTRAIT
        assertEquals(StudioExport.Size(1080, 1440, 7_000_000), s.size(false))
        assertEquals(StudioExport.Size(720, 960, 1_300_000), s.size(true))
        assertEquals(0.75f, s.ratio)
        assertEquals("Upright, for feed posts.", s.hint)
        val p = StudioProject("k", StudioProject.VIDEO, shape = s)
        assertEquals(p, StudioProjects.json.decodeFromString<StudioProject>(StudioProjects.json.encodeToString(StudioProject.serializer(), p)))
    }

    /** As an app from before a shape reads a project with it: it opens, as filmed. */
    @Test fun aShapeThatIsNotKnownOpensAsFilmed() {
        assertNull(StudioProjects.json.decodeFromString<StudioProject>("""{"key":"k","kind":"video","shape":"A_LATER_ONE"}""").shape)
    }
}
