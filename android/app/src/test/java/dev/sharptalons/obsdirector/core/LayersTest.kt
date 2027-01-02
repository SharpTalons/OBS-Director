package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Clip Studio's layers: moving, adding, unlinking, what is heard, what is hidden, captions of several videos. */
class LayersTest {
    private val music = StudioExport.Music("/m/song.mp3", "Song", 60_000, volume = 0.25f, duck = false, fade = false)

    /** Clip A (10 s, the project's own, in two parts) and clip B (6 s, added). */
    private fun project() = StudioProject("k", StudioProject.VIDEO,
        parts = listOf(VideoPart("a.mp4", 0, 4_000, 100), VideoPart("a.mp4", 4_000, 10_000, 4_100), VideoPart("b.mp4", 0, 6_000, 500, src = "B")),
        added = listOf(AddedVideo("B", "b.mp4", "Clip 2", "f|c2", 6_000)),
        words = listOf(WordBlock("w1", "text", "one", fromMs = 1_000, toMs = 3_000), WordBlock("w2", "text", "two", fromMs = 11_000, toMs = 13_000)),
        photos = listOf(PhotoBlock("p", "p.jpg", fromMs = 12_000, toMs = 14_000)), music = music, captions = CaptionStyle(on = true))

    private fun line(id: String, at: Long) = CaptionLine(id, at, at + 1_000, listOf(CaptionWord(id, at, at + 1_000)))

    /** A's captions at its file's 1 s and 5 s, B's at 2 s; a part's session time is its file time. */
    private val source: (String) -> Layers.CaptionSource = { src ->
        Layers.CaptionSource(if (src == "") listOf(line("a1", 1_100), line("a2", 5_100)) else listOf(line("b1", 2_500))) { it.fileMs }
    }

    private fun heard(p: StudioProject) = Layers.captionsOf(p, source).map { it.line.id to it.line.fromMs }

    @Test fun `stretches are the parts of one source that follow each other`() {
        assertEquals(listOf(0..1, 2..2), Layers.stretches(project().parts))
        val card = VideoPart("", 0, 5_000, still = true, src = VideoPart.CARD + "1")
        assertEquals(listOf(0..1, 2..2, 3..3), Layers.stretches(project().parts + card))
    }

    @Test fun `moving a stretch takes its words, photos and captions, not the music`() {
        val p = project()
        val now = Layers.move(p, 2..2, 0)
        assertEquals(listOf("B", "", ""), now.parts.map { it.src })
        // words over A go later by B's length, those over B earlier by A's
        assertEquals(listOf("w1" to 7_000L, "w2" to 1_000L), now.words.map { it.id to it.fromMs })
        assertEquals(2_000L, now.photos.single().fromMs)
        assertEquals(music, now.music)
        assertEquals(listOf("a1" to 1_000L, "a2" to 5_000L, "b1" to 12_000L), heard(p))
        assertEquals(listOf("b1" to 2_000L, "a1" to 7_000L, "a2" to 11_000L), heard(now))
        assertSame(p, Layers.move(p, 0..1, 0))
    }

    @Test fun `one part of a split video can be moved alone`() {
        val now = Layers.move(project(), 1..1, 2)
        assertEquals(listOf(0L, 6_000L, 4_100L).drop(2), listOf(now.parts.last().fileMs))
        assertEquals(listOf("a1" to 1_000L, "b1" to 6_000L, "a2" to 11_000L), heard(now))
    }

    @Test fun `adding after a video pushes what follows with its own words`() {
        val part = VideoPart("c.mp4", 0, 2_000, src = "C")
        val added = AddedVideo("C", "c.mp4", "Clip 3", lengthMs = 2_000)
        // after part 0: after the whole of A, not in the middle of it
        val now = Layers.insertAfter(project(), 0, listOf(part), listOf(added))
        assertEquals(listOf("", "", "C", "B"), now.parts.map { it.src })
        assertEquals(listOf(1_000L, 13_000L), now.words.map { it.fromMs })
        assertEquals(14_000L, now.photos.single().fromMs)
        assertEquals(listOf("B", "C"), now.added.map { it.id })
        val end = Layers.append(project(), listOf(part), listOf(added))
        assertEquals("C", end.parts.last().src)
        assertEquals(project().words, end.words)
    }

    @Test fun `a sound project's first video makes it a video project that looks the same`() {
        val p = StudioProject("k", StudioProject.SOUND, parts = listOf(VideoPart("", 50_000, 60_000, 50_000)),
            shots = listOf(Shot("1.jpg", 1f, fx = 0.5f), Shot("2.jpg", 1f)), between = StudioExport.Between.FADE)
        val now = Layers.append(p, listOf(VideoPart("b.mp4", 0, 6_000, src = "B")), listOf(AddedVideo("B", "b.mp4", "Clip 2")))
        assertEquals(StudioProject.VIDEO, now.kind)
        assertEquals(p.parts.single(), now.parts.first())
        assertTrue(now.shots.isEmpty())
        assertEquals(listOf(Triple("1.jpg", 0L, 5_000L), Triple("2.jpg", 5_000L, 10_000L)), now.photos.map { Triple(it.path, it.fromMs, it.toMs) })
        assertEquals(listOf("full", "full"), now.photos.map { it.look })
        assertEquals(0.5f, now.photos.first().fx)
        assertTrue(now.photos.all { it.shot && it.inMs == 400L && it.outMs == 400L })
        assertEquals(StudioExport.Shape.TALL, now.shape)
    }

    @Test fun `an unlinked sound stays where it is, its picture silent, and its captions stay with it`() {
        var n = 0
        val p = Layers.unlink(project(), "") { "s${++n}" }
        // the two split parts are one sound
        assertEquals(listOf(SoundPart("s1", "", "a.mp4", 0, 10_000, 0, 100, ofFrom = 0, ofTo = 10_000)), p.freed)
        val now = Layers.move(p, 2..2, 0)
        assertEquals(listOf("B" to 0L, "" to 0L), Layers.audioPlan(now).filter { it.key != Layers.MUSIC }.sortedBy { it.key != "B" }.map { it.key to it.atMs })
        assertEquals(listOf("a1" to 1_000L, "b1" to 2_000L, "a2" to 5_000L), heard(now))
        // trimming the picture leaves the freed moments silent
        val cut = now.copy(parts = Cuts.split(now.parts, 8_000))
        assertEquals(1, Layers.soundPlaces(cut, "").size)
        val back = Layers.relink(now, "")
        assertTrue(back.freed.isEmpty())
        assertEquals(listOf(6_000L, 10_000L), Layers.soundPlaces(back, "").map { it.atMs })
    }

    @Test fun `unlinked captions don't move with the video, and can be moved alone or all`() {
        val p = Layers.unlinkCaptions(project(), "")
        val moved = Layers.move(p, 2..2, 0)
        assertEquals(listOf("a1" to 1_000L, "b1" to 2_000L, "a2" to 5_000L), heard(moved))
        val one = Layers.moveCaptions(moved, "", 500, "a2")
        assertEquals(listOf("a1" to 1_000L, "b1" to 2_000L, "a2" to 5_500L), heard(one))
        val all = Layers.moveCaptions(one, "", -200)
        assertEquals(listOf("a1" to 800L, "b1" to 2_000L, "a2" to 5_300L), heard(all))
        assertEquals(heard(Layers.move(project(), 2..2, 0)), heard(Layers.relinkCaptions(all, "")))
        // a corrected word still comes through
        val fixed = Layers.captionsOf(all) { src -> Layers.CaptionSource(listOf(line("a1", 1_100).copy(words = listOf(CaptionWord("new", 1_100, 2_100))))) { it.fileMs }.takeIf { src == "" } }
        assertEquals("new", fixed.single().line.text)
    }

    @Test fun `the same clip twice keeps its lines apart, and a trim doesn't see the other copy`() {
        val p = StudioProject("k", StudioProject.VIDEO, captions = CaptionStyle(on = true), added = listOf(AddedVideo("X", "a.mp4", "Again")),
            parts = listOf(VideoPart("a.mp4", 2_000, 4_000, 2_000), VideoPart("a.mp4", 0, 4_000, 0, src = "X")))
        val got = Layers.captionsOf(p) { Layers.CaptionSource(listOf(line("l", 2_500))) { it.fileMs } }
        assertEquals(listOf("l" to 500L, "l#X" to 4_500L), got.map { it.line.id to it.line.fromMs })
        // the copy's use of 0..4 s doesn't stop the own part being trimmed back to its file's start
        assertEquals(0L, Cuts.trimStart(p.parts, 0, 0, 10_000)[0].fromMs)
    }

    @Test fun `what is heard, with levels, mute, only this and fades`() {
        var p = project().copy(soundVolume = 0.5f)
        p = Layers.withTrack(p, "B", Track(volume = 0.7f, fadeInMs = 1_000, fadeOutMs = 2_000))
        val plan = Layers.audioPlan(p)
        assertEquals(listOf("" to 0L, "" to 4_000L, "B" to 10_000L, Layers.MUSIC to 0L), plan.map { it.key to it.atMs })
        assertEquals(listOf(0.5f, 0.5f, 0.7f, 0.25f), plan.map { it.gain })
        val b = plan[2]
        assertEquals(0f, b.gainAt(10_000), 0f)
        assertEquals(0.35f, b.gainAt(10_500), 0.001f)
        assertEquals(0.35f, b.gainAt(15_000), 0.001f)
        // muted, then heard alone
        assertEquals(setOf("B", Layers.MUSIC), Layers.audioPlan(Layers.withTrack(p, "", Layers.trackOf(p, "").copy(mute = true))).map { it.key }.toSet())
        assertEquals(setOf("B"), Layers.audioPlan(Layers.withTrack(p, "B", Layers.trackOf(p, "B").copy(only = true))).map { it.key }.toSet())
        // the song's own "music only" is its "Only this"
        assertEquals(setOf(Layers.MUSIC), Layers.audioPlan(p.copy(music = music.copy(only = true))).map { it.key }.toSet())
    }

    @Test fun `a fade is over the run, not each split part`() {
        val p = Layers.withTrack(project(), "", Track(fadeInMs = 5_000))
        val second = Layers.audioPlan(p).filter { it.key == "" }[1]
        assertEquals(0.8f, second.gainAt(4_000), 0.001f)
    }

    @Test fun `the clip's and the music's levels are kept once`() {
        val p = Layers.withTrack(Layers.withTrack(project(), "", Track(volume = 1.2f, mute = true)), Layers.MUSIC, Track(volume = 0.6f, only = true))
        assertEquals(1.2f, p.soundVolume)
        assertEquals(Track(mute = true), p.tracks[""])
        assertEquals(0.6f, p.music!!.volume)
        assertTrue(p.music!!.only)
        assertFalse(Layers.MUSIC in p.tracks)
        assertEquals(Track(volume = 1.2f, mute = true), Layers.trackOf(p, ""))
    }

    @Test fun `cards are silent and unlinked sound stops at the end`() {
        var p = Layers.append(project(), listOf(VideoPart("", 0, 5_000, still = true, src = VideoPart.CARD + "1")))
        assertEquals(21_000L, Cuts.total(p.parts))
        assertEquals(listOf("", "B", Layers.MUSIC), Layers.soundKeys(p))
        assertTrue(Layers.audioPlan(p).none { it.atMs >= 16_000 })
        p = p.copy(music = null, freed = listOf(SoundPart("s", "B", "b.mp4", 0, 6_000, 18_000)))
        assertEquals(3_000L, Layers.audioPlan(p).last().let { it.toMs - it.fromMs })
    }

    @Test fun `hidden lanes are left out`() {
        val p = project().copy(layers = listOf(LayerOf(1, StudioLayerKind.WORDS), LayerOf(2, StudioLayerKind.PHOTOS), LayerOf(3, StudioLayerKind.VIDEO)))
        assertSame(p, Layers.visible(p))
        val v = Layers.visible(p.copy(hidden = setOf("1", "captions", "video")))
        assertTrue(v.words.isEmpty())
        assertEquals(1, v.photos.size)
        assertFalse(v.captions.on)
        assertTrue("video" in v.hidden)
        assertEquals(3, v.parts.size)
    }

    @Test fun `old projects load the same, and their marks on the phone's video still match`() {
        val old = """{"key":"k","kind":"video","parts":[{"path":"a.mp4","fromMs":0,"toMs":4000}],"photos":[{"id":"p","path":"p.jpg","fromMs":0,"toMs":1000}]}"""
        val p = StudioProjects.json.decodeFromString<StudioProject>(old)
        assertTrue(p.added.isEmpty() && p.freed.isEmpty() && p.links.isEmpty() && p.tracks.isEmpty() && p.hidden.isEmpty())
        assertEquals("VideoPart(path=a.mp4, fromMs=0, toMs=4000, fileMs=-1, still=false)", p.parts.single().toString())
        assertEquals("PhotoBlock(id=p, path=p.jpg, look=corner, corner=tr, size=m, fromMs=0, toMs=1000, zoom=true, fade=true)", p.photos.single().toString())
        val full = Layers.unlinkCaptions(Layers.unlink(project(), "B") { "s" }, "")
        assertEquals(full, StudioProjects.json.decodeFromString<StudioProject>(StudioProjects.json.encodeToString(StudioProject.serializer(), full)))
    }

    @Test fun `cuts and brought-back cuts of the own clip leave added videos behind what they followed`() {
        val card = Layers.card("", "1")
        val p = project().parts + card
        val own = Layers.own(p)
        assertEquals(listOf("", ""), own.map { it.src })
        // the first own part goes: what followed the second stays behind it
        assertEquals(listOf("", "B", card.src), Layers.reseat(p, own.drop(1)).map { it.src })
        // a split in the first own part keeps the order
        assertEquals(listOf("", "", "", "B", card.src), Layers.reseat(p, Cuts.split(own, 2_000)).map { it.src })
        // an added video in front stays in front
        assertEquals(listOf("B", "", ""), Layers.reseat(Cuts.move(project().parts, 2..2, 0), own).map { it.src })
    }

    @Test fun `stretches of the own clip are found among the added videos`() {
        val parts = Cuts.move(project().parts, 2..2, 1) // A 0..4 s, B 4..10 s, A 10..16 s
        assertEquals(listOf(3_000L to 4_000L, 10_000L to 11_000L), Layers.ownToProject(parts, listOf(3_000L to 5_000L)))
    }

    @Test fun `a video goes earlier or later a video at a time, or where it is held`() {
        val p = project().parts + VideoPart("c.mp4", 0, 2_000, src = "C") // A (two parts) 10 s, B 6 s, C 2 s
        assertEquals(listOf(0, 2, 3), Layers.places(p, 2..2))
        assertEquals(0, Layers.step(p, 2..2, -1))
        assertEquals(3, Layers.step(p, 2..2, 1))
        assertEquals(null, Layers.step(p, 0..1, -1))
        // one part of a split video can't go between its own siblings' places: before them all, or after
        assertEquals(0, Layers.step(p, 1..1, -1))
        assertEquals(2, Layers.step(p, 1..1, 1))
        // held with its middle before A's middle, between A's and C's, past C's
        assertEquals(listOf(0, 2, 3), listOf(1_000L, 8_000L, 20_000L).map { Layers.placeAt(p, 2..2, it) })
    }

    @Test fun `trimming an unlinked sound leaves its picture silent where it was taken`() {
        var p = Layers.unlink(project(), "B") { "s" }
        p = Layers.trimSound(p, "s", true, 2_000, 0, 6_000)
        p = Layers.trimSound(p, "s", false, 4_000, 0, 6_000)
        val s = p.freed.single()
        // its end stays where it was heard when the start is trimmed
        assertEquals(listOf(2_000L, 4_000L, 12_000L), listOf(s.fromMs, s.toMs, s.atMs))
        assertEquals(listOf("s"), Layers.soundPlaces(p, "B").map { it.id })
        assertEquals(listOf(12_000L), Layers.audioPlan(p).filter { it.key == "B" }.map { it.atMs })
        assertTrue(Layers.audioPlan(p).single { it.key == "B" }.freed)
        // and put somewhere else, within the video
        assertEquals(15_700L, Layers.moveSound(p, "s", 99_000).freed.single().atMs)
        assertEquals(0L, Layers.moveSound(p, "s", -5).freed.single().atMs)
    }

    @Test fun `unlinked sounds that overlap go on rows of their own`() {
        var n = 0
        var p = Layers.unlink(Layers.unlink(project(), "") { "a${++n}" }, "B") { "b" }
        assertEquals(1, Layers.rows(Layers.audioPlan(p).filter { it.freed }).size)
        p = Layers.moveSound(p, "b", 3_000)
        assertEquals(2, Layers.rows(Layers.audioPlan(p).filter { it.freed }).size)
        assertTrue(Layers.plansSound(p))
        assertFalse(Layers.plansSound(project()))
    }

    @Test fun `a video that came anew takes its unlinked sound and words along`() {
        val p = Layers.unlink(project(), "B") { "s" }
        // B's new file starts 1 s earlier in the recording
        val got = Layers.onto(p, "B", listOf(VideoPart("b2.mp4", 0, 8_000, 0))) { it == "b.mp4" }
        assertEquals("b2.mp4", got.parts.last().path)
        assertEquals(500L to 6_500L, got.parts.last().let { it.fromMs to it.toMs })
        val s = got.freed.single()
        assertEquals("b2.mp4", s.path)
        assertEquals(500L to 6_500L, s.silences)
        assertEquals(10_000L, s.atMs)
        assertEquals(p.words, got.words)
        assertTrue(Layers.soundPlaces(got, "B").all { it.id.isNotEmpty() })
    }

    @Test fun `a sound project's row keeps its order and shared edges as photos over the video`() {
        val p = Layers.asVideo(StudioProject("k", StudioProject.SOUND, parts = listOf(VideoPart("", 0, 9_000, 0)),
            shots = listOf(Shot("1"), Shot("2"), Shot("3")), between = StudioExport.Between.DISSOLVE))
        assertEquals(listOf("2", "1", "3"), Layers.shots(Layers.moveShot(p, "shot-1", 0)).map { it.path })
        assertEquals(listOf(0L, 3_000L, 6_000L), Layers.shots(Layers.moveShot(p, "shot-1", 0)).map { it.fromMs })
        val edged = Layers.shots(Layers.shotEdge(p, "shot-0", false, 4_000))
        assertEquals(listOf(0L to 4_000L, 4_000L to 6_000L), edged.take(2).map { it.fromMs to it.toMs })
        assertEquals(500L, Layers.shots(Layers.shotEdge(p, "shot-0", false, 9_000))[1].let { it.toMs - it.fromMs })
        // chosen for all at once, as before
        assertEquals(listOf(0L, 700L, 700L), Layers.shownPhotos(p).map { it.leadMs })
        assertEquals(listOf(0L, 0L, 0L), Layers.shownPhotos(p.copy(between = StudioExport.Between.CUT)).map { it.leadMs })
        assertTrue(Layers.shownPhotos(p.copy(between = StudioExport.Between.FADE)).all { it.inMs == 400L && it.outMs == 400L })
    }

    @Test fun `fades are said by the two times, the song's own included`() {
        val own = music.copy(fade = true)
        var p = project().copy(music = own)
        // the song's own: a second and a half each way
        assertEquals(1_500L to 1_500L, Layers.fades(p, Layers.MUSIC))
        p = Layers.withFades(p, Layers.MUSIC, 0, 3_000)
        assertEquals(0L to 3_000L, Layers.fades(p, Layers.MUSIC))
        assertFalse(p.music!!.fade)
        val s = Layers.audioPlan(p).single { it.key == Layers.MUSIC }
        assertEquals(listOf(0L, 3_000L), listOf(s.fadeInMs, s.fadeOutMs))
        assertEquals(2_000L to 0L, Layers.fades(Layers.withFades(p, "B", 2_000, -5), "B"))
    }

    @Test fun `the song is lowered for speech only while some is heard`() {
        var p = project().copy(music = music.copy(duck = true))
        assertTrue(Layers.audioPlan(p).single { it.key == Layers.MUSIC }.duck)
        p = Layers.withTrack(Layers.withTrack(p, "", Track(mute = true)), "B", Track(mute = true))
        assertFalse(Layers.audioPlan(p).single().duck)
    }

    @Test fun `a hidden photo is not the thumbnail either`() {
        val p = project().copy(cover = "p.jpg", layers = listOf(LayerOf(1, StudioLayerKind.WORDS), LayerOf(2, StudioLayerKind.PHOTOS)))
        assertEquals("p.jpg", Layers.visible(p.copy(hidden = setOf("1"))).cover)
        assertEquals("", Layers.visible(p.copy(hidden = setOf("2"))).cover)
        // a project from before layers were kept
        assertTrue(Layers.visible(project().copy(hidden = setOf("1"))).words.isEmpty())
    }
}
