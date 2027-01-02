package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.AddedVideo
import dev.sharptalons.obsdirector.core.CaptionLine
import dev.sharptalons.obsdirector.core.CaptionStore
import dev.sharptalons.obsdirector.core.CaptionStyle
import dev.sharptalons.obsdirector.core.CaptionWord
import dev.sharptalons.obsdirector.core.Captions
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.Layers
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.PhotoBlock
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.Shot
import dev.sharptalons.obsdirector.core.StudioExport
import dev.sharptalons.obsdirector.core.StudioProject
import dev.sharptalons.obsdirector.core.StudioProjects
import dev.sharptalons.obsdirector.core.VideoEdit
import dev.sharptalons.obsdirector.core.VideoPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Videos added to a project: what goes in, what the export is made of, its captions and its photos. */
class AddVideoTest {
    private fun line(id: String, at: Long) = CaptionLine(id, at, at + 1_000, listOf(CaptionWord(id, at, at + 1_000)))

    private val own = VideoPart("/v/a.mp4", 0, 10_000, 60_000)
    private fun video(name: String, clip: String = "", obs: String = "") =
        NewVideo(AddedVideo(path = "/v/$name.mp4", name = name, clip = clip, obsFile = obs, lengthMs = 6_000), listOf(VideoPart("/v/$name.mp4", 0, 6_000, if (obs.isEmpty()) -1 else 1_000)))

    @Test fun severalGoInTheirOrderAfterTheVideoAsked() {
        val p = StudioProject("k", StudioProject.VIDEO, parts = listOf(own, VideoPart("/v/b.mp4", 0, 5_000, src = "B")), added = listOf(AddedVideo("B", "/v/b.mp4", "B")))
        var n = 0
        val got = withVideos(p, listOf(video("c"), video("d")), own) { "n${++n}" }
        assertEquals(listOf("", "n1", "n2", "B"), got.parts.map { it.src })
        assertEquals(listOf("B", "n1", "n2"), got.added.map { it.id })
        assertEquals(listOf("", "B", "n1"), withVideos(p, listOf(video("c")), null) { "n1" }.parts.map { it.src })
    }

    @Test fun anAddedClipBringsItsOwnCaptions() {
        CaptionStore.save(Captions("other", "en", 0, 100_000, listOf(line("o", 41_500))))
        val clip = Clip("other", 40_000, 46_000)
        // the other clip's recording: its OBS file starts at the session's 40 s
        val there = Recording("R2", 0, durationMs = 100_000, session = true, obs = listOf(ObsSpan("there.mkv", 40_000, 100_000, 0)), clips = listOf(clip))
        val p = StudioProject("k|mine|1", StudioProject.VIDEO, parts = listOf(own), clip = "R1|mine")
        val got = withVideos(p, listOf(video("c", "R2|other", "there.mkv")), null) { "X" }
        assertTrue("captions come on with the video that has them", got.captions.on)
        val heard = heardCaptions(null, got, listOf(there))
        // 1.5 s into the other recording is 0.5 s into its part, which starts 10 s in
        assertEquals(listOf("X" to 10_500L), heard.map { it.src to it.line.fromMs })
        CaptionStore.remove("other")
    }

    @Test fun aSoundProjectsFirstVideoKeepsItsDissolveAndZoom() {
        val p = StudioProject("k", StudioProject.SOUND, parts = listOf(VideoPart("", 0, 10_000, 0)), shots = listOf(Shot("/p/1"), Shot("/p/2")),
            between = StudioExport.Between.DISSOLVE)
        val got = withVideos(p, listOf(video("c")), null) { "X" }
        assertTrue(got.soundBased)
        val (a, b) = Layers.shownPhotos(got)
        assertEquals(listOf(0L, 400L, 0L), listOf(a.leadMs, a.inMs, a.outMs))
        assertEquals(listOf(700L, 0L, 400L), listOf(b.leadMs, b.inMs, b.outMs))
        assertTrue(a.zoom && a.shot)
        // the same as the sound picture: half way through the dissolve the next photo is half there, over the first
        assertEquals(0.5f, VideoEdit.showing(b, 4_650), 0.001f)
        assertEquals(1f, VideoEdit.showing(a, 4_650), 0.001f)
    }

    @Test fun cardsAreKeptAndAVideoNothingUsesIsLetGo() {
        val folder = java.nio.file.Files.createTempDirectory("studio-add").toFile()
        StudioProjects.initIn(folder)
        StudioProjects.save(StudioProject("k", StudioProject.VIDEO, parts = listOf(own, Layers.card("/m/card.jpg", "1"), VideoPart("/m/used.mp4", 0, 1_000, src = "U")),
            added = listOf(AddedVideo("U", "/m/used.mp4"), AddedVideo("G", "/m/gone.mp4")), updatedAt = 1))
        val used = StudioProjects.usedFiles()
        assertTrue("/m/card.jpg" in used && "/m/used.mp4" in used)
        assertFalse("/m/gone.mp4" in used)
        assertEquals(listOf("/m/used.mp4"), VideoEdit.missing(listOf(VideoPart("/m/used.mp4", 0, 1, src = "U"), Layers.card("", "2"))).map { it.path })
    }

    @Test fun thePhotoSheetKeepsASoundProjectsPhotoInItsRowWhileItCoversThePicture() {
        val shot = PhotoBlock("s", "/p", look = "full", fromMs = 0, toMs = 5_000, fade = false, shot = true, fx = 0.5f)
        assertEquals(shot, changedPhoto(shot, "full", 0, 5_000, shot.zoom, false))
        val corner = changedPhoto(shot, "corner", 0, 5_000, false, true)
        assertFalse(corner.shot)
        assertEquals(0f, corner.fx)
    }

    @Test fun anAddedVideoThatCameAnewIsCarriedOnWithByItsMoments() {
        val dir = java.nio.file.Files.createTempDirectory("mend").toFile()
        val fresh = File(dir, "newer.mp4").apply { writeText("v") }
        // the PC's new video starts 2 s later in the recording than the one that was added
        val v = dev.sharptalons.obsdirector.core.PhoneVideo("o.mkv", "c", "j", quality = "720", path = fresh.path, lengthMs = 20_000, fromMs = 62_000, toMs = 82_000)
        val old = File(dir, "old.mp4").path
        val p = StudioProject("k", StudioProject.VIDEO, parts = listOf(own, VideoPart(old, 5_000, 9_000, 65_000, src = "X")),
            added = listOf(AddedVideo("X", old, "Choir", "R|c", obsFile = "o.mkv")),
            words = listOf(dev.sharptalons.obsdirector.core.WordBlock("w", "text", "Hi", fromMs = 11_000, toMs = 12_000)))
        val got = mendAdded(p, listOf(v), emptyList())
        assertEquals(VideoPart(fresh.path, 3_000, 7_000, 65_000, src = "X"), got.parts.last())
        assertEquals(fresh.path, got.added.single().path)
        assertEquals(p.words, got.words)
        // saved over by Clip Studio: the kept plain video is the one
        val plain = File(dir, "original-newer.mp4").apply { writeText("o") }
        val saved = v.copy(original = plain.path)
        val on = mendAdded(got, listOf(saved), emptyList())
        assertEquals(listOf(plain.path), on.parts.filter { it.src == "X" }.map { it.path })
        // without the clip's video nothing changes
        assertEquals(p, mendAdded(p, emptyList(), emptyList()))
    }
}
