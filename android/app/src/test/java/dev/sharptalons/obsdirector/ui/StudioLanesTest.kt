package dev.sharptalons.obsdirector.ui

import androidx.compose.ui.unit.dp
import dev.sharptalons.obsdirector.core.AddedVideo
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.StudioLayerKind
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.Track
import dev.sharptalons.obsdirector.core.VideoPart
import dev.sharptalons.obsdirector.core.WordBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clip Studio's tabs and the timeline's lanes: their numbers, their room and what is said of them. */
class StudioLanesTest {
    private fun project(kind: String) = StudioProject("k", kind, parts = listOf(VideoPart("", 0, 10_000)), layers = defaultLayers())
    private val two = project(StudioProject.VIDEO).copy(parts = listOf(VideoPart("b", 0, 5_000, src = "B"), VideoPart("a", 0, 5_000)),
        added = listOf(AddedVideo("B", "b", "Choir")))
    private val full = two.copy(words = listOf(WordBlock("w", "title", "Hi", fromMs = 0, toMs = 1_000)), photos = listOf(PhotoBlock("p", "p", fromMs = 0, toMs = 1_000)),
        music = StudioExport.Music("/s.mp3", "Morning song", 60_000))

    private fun labels(p: StudioProject, captions: Boolean = false) = studioLanes(p, captions).map { if (it.hint) "+ ${it.group.title}" else it.label }

    private fun studioLanes(p: StudioProject, captions: Boolean = false) = studioRows(p, captions)

    @Test fun `six tabs, in order`() =
        assertEquals(listOf("Picture", "Words", "Captions", "Sound", "Trim", "Canvas"), StudioCat.entries.map { it.short })

    @Test fun `numbers count from the picture outwards, text and pictures up, sounds down`() {
        val rows = studioRows(full, captions = true)
        assertEquals(listOf("Text 2", "Text 1", "Video 2", "Video 1", "Audio 1", "Audio 2", "Audio 3"), rows.map { it.label })
        // the captions are next to the picture; the video row is Video 1; the clip's own sound first, the song last
        assertEquals(listOf(StudioLayerKind.WORDS, StudioLayerKind.CAPTIONS, StudioLayerKind.PHOTOS, StudioLayerKind.VIDEO), rows.take(4).map { it.kind })
        assertEquals(listOf("", "B", "music"), rows.drop(4).map { it.key })
        rows.zipWithNext().forEach { (a, b) -> assertEquals(if (a.group == b.group) 4.dp else 10.dp, b.top - (a.top + a.height)) }
    }

    @Test fun `an empty lane has no number, and only text and audio keep a thin row to add one`() {
        assertEquals(listOf("+ Text", "Video 1", "Audio 1", "Audio 2", "+ Audio"), labels(two))
        assertEquals(listOf("Text 1", "Video 1", "Audio 1", "Audio 2", "+ Audio"), labels(two, captions = true).filter { it != "+ Text" })
        assertTrue(studioRows(two).filter { it.hint }.all { it.height == 32.dp })
        // a sound project has no video row: its photos are Video 1
        assertEquals(listOf("+ Text", "Video 1", "Audio 1", "+ Audio"), labels(project(StudioProject.SOUND).copy(photos = listOf(PhotoBlock("p", "p", fromMs = 0, toMs = 1_000)))))
    }

    @Test fun `without headings everything fits what a wide picture leaves, and heads stay an icon and a number wide`() {
        // words, captions, photos, video, two sounds and the song
        assertTrue(studioTimelineHeight(full, true) <= 390.dp)
        assertEquals(52.dp, HEAD_WIDTH)
        assertTrue(studioRows(full, true, fontScale = 2f).first().height >= 40.dp)
    }

    @Test fun `the export sheet names what is left out by its number`() {
        var p = full.copy(hidden = setOf("captions", Layers.VIDEO_LANE))
        fun lines() = leftOut(p, studioRows(p, true)) { if (it.key == "B") "Choir" else "" }
        assertEquals(listOf("Hidden: Text 1, Video 1"), lines())
        p = Layers.withTrack(p.copy(hidden = emptySet()), "B", Track(only = true))
        assertEquals(listOf("Only Audio 2 (Choir) is heard"), lines())
        p = Layers.withTrack(p, "B", Track(only = true, mute = true))
        assertEquals(listOf("Muted: Audio 2 (Choir)", "No sound: what is heard alone is muted"), lines())
        p = Layers.withTrack(Layers.withTrack(p, "B", Track(only = true)), "", Track(only = true))
        assertEquals(listOf("Only Audio 1 and Audio 2 (Choir) are heard"), lines())
        assertTrue(leftOut(full, studioRows(full, true)) { "" }.isEmpty())
    }

    @Test fun `TalkBack says a lane by its number, a sound by its level and whether it is heard`() {
        fun says(p: StudioProject, label: String, name: String = "") = laneSays(p, studioRows(p, true).first { it.label == label }, name)
        val p = Layers.withTrack(full, "B", Track(volume = 0.7f))
        assertEquals("Audio 2, Choir, 70 per cent, sounding", says(p, "Audio 2", "Choir"))
        assertEquals("Video 1, main video", says(p, "Video 1"))
        assertEquals("Text 1, hidden", says(p.copy(hidden = setOf("captions")), "Text 1"))
        assertEquals("Audio 2, 70 per cent, muted", says(Layers.withTrack(p, "B", Track(volume = 0.7f, mute = true)), "Audio 2"))
        assertEquals("Audio 2, 70 per cent, silent", says(Layers.withTrack(p, "", Track(only = true)), "Audio 2"))
    }

    @org.junit.Test fun eachSecondLanguageIsATextLayerCountedUpFromTheCaptions() {
        val rows = studioRows(dev.sharptalons.obsdirector.core.StudioProject("k"), captions = true, languages = listOf("fr", "de"))
            .filter { it.group == LaneGroup.TEXT && !it.hint }
        org.junit.Assert.assertEquals(listOf("lang:de" to 3, "lang:fr" to 2, "captions" to 1), rows.map { it.key to it.number })
    }
}

