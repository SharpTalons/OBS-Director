package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioLayerKind
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import org.junit.Assert.assertEquals
import org.junit.Test

/** Clip Studio's tabs and the timeline's lanes. */
class StudioLanesTest {
    private fun project(kind: String) = StudioProject("k", kind, parts = listOf(VideoPart("", 0, 10_000)), layers = defaultLayers())

    @Test fun `six tabs, in order`() =
        assertEquals(listOf("Picture", "Words", "Captions", "Sound", "Trim", "Canvas"), StudioCat.entries.map { it.short })

    @Test fun `a sound project has no video lane, and empty lanes take 48`() {
        val lanes = studioLanes(project(StudioProject.SOUND))
        assertEquals(listOf(StudioLayerKind.WORDS, StudioLayerKind.PHOTOS, StudioLayerKind.VIDEO_SOUND, StudioLayerKind.MUSIC), lanes.map { it.kind })
        assertEquals(listOf(48.dp, 48.dp, 44.dp, 48.dp), lanes.map { it.height })
        // an empty lane's own margin keeps it apart: no gap is added beside it
        assertEquals(listOf(0.dp, 48.dp, 96.dp, 140.dp), lanes.map { it.top })
        assertEquals(44.dp + 188.dp, studioTimelineHeight(project(StudioProject.SOUND)))
    }

    @Test fun `filled lanes are as they were`() {
        val p = project(StudioProject.VIDEO).copy(words = listOf(WordBlock("w", "title", "Hi", fromMs = 0, toMs = 1000)))
        val lanes = studioLanes(p)
        assertEquals(listOf(30.dp, 48.dp, 52.dp, 44.dp, 48.dp), lanes.map { it.height })
        // under the thin words lane the gap stays, though an Add tile follows; between two filled lanes too
        assertEquals(36.dp, lanes[1].top)
        assertEquals(6.dp, lanes[3].top - (lanes[2].top + lanes[2].height))
    }
}
