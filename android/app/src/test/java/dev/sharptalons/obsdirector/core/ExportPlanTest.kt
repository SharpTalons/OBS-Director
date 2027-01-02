package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.Boost
import dev.sharptalons.obsdirector.audio.Loud
import dev.sharptalons.obsdirector.ui.madeOf
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** What the exporter is given: the pieces, their times and how loud each is at a moment, for everything the layers can do. */
class ExportPlanTest {
    private val song = StudioExport.Music("/m/song.mp3", "Song", 60_000, volume = 0.25f, duck = false, fade = false)

    /** clip A 10 s (own), clip B 6 s, black 2 s, clip C 4 s */
    private fun project() = StudioProject("k", StudioProject.VIDEO,
        parts = listOf(VideoPart("a.mp4", 0, 10_000, 0), VideoPart("b.mp4", 0, 6_000, 0, src = "B"), VideoPart("", 0, 2_000, still = true, src = "card-1"), VideoPart("c.mp4", 1_000, 5_000, 1_000, src = "C")),
        added = listOf(AddedVideo("B", "b.mp4", "Choir"), AddedVideo("C", "c.mp4", "Prayer")), music = song,
        layers = listOf(LayerOf(1, StudioLayerKind.WORDS), LayerOf(2, StudioLayerKind.PHOTOS)), captions = CaptionStyle(on = true))

    private fun pieces(p: StudioProject) = Layers.audioPlan(p).map { "${it.key} ${it.path} ${it.fromMs}-${it.toMs} at ${it.atMs}" }

    /** how loud each layer is at [t], as the export's rows are made */
    private fun heard(p: StudioProject, t: Long, duck: FloatArray = FloatArray(0)) =
        Layers.audioPlan(p).filter { t >= it.atMs && t < it.atMs + it.toMs - it.fromMs }.associate { it.key to Math.round(StudioExport.songGain(it, duck, t) * 1000) / 1000f }

    @Test fun `several videos one after another, silent where there is none`() {
        assertEquals(listOf(" a.mp4 0-10000 at 0", "B b.mp4 0-6000 at 10000", "C c.mp4 1000-5000 at 18000", "music /m/song.mp3 0-22000 at 0"), pieces(project()))
        assertEquals(mapOf("music" to 0.25f), heard(project(), 17_000))
    }

    @Test fun `each layer's level, fades, mute and only this, moment by moment`() {
        var p = project().copy(soundVolume = 0.5f)
        p = Layers.withTrack(p, "B", Track(volume = 1.5f, fadeInMs = 2_000, fadeOutMs = 1_000))
        p = Layers.withTrack(p, "C", Track(mute = true))
        assertEquals(mapOf("" to 0.5f, "music" to 0.25f), heard(p, 5_000))
        assertEquals(mapOf("B" to 0f, "music" to 0.25f), heard(p, 10_000))
        assertEquals(mapOf("B" to 0.75f, "music" to 0.25f), heard(p, 11_000))
        assertEquals(mapOf("B" to 1.5f, "music" to 0.25f), heard(p, 13_000))
        assertEquals(mapOf("B" to 0.75f, "music" to 0.25f), heard(p, 15_500))
        assertEquals("muted", mapOf("music" to 0.25f), heard(p, 19_000))
        val only = Layers.withTrack(p, "B", Layers.trackOf(p, "B").copy(only = true))
        assertEquals(emptyMap<String, Float>(), heard(only, 5_000))
        assertEquals(mapOf("B" to 1.5f), heard(only, 13_000))
        assertTrue(Layers.plansSound(only))
    }

    @Test fun `a moved video takes its sound, an unlinked sound keeps its own place`() {
        val moved = Layers.move(project(), 1..1, 0)
        assertEquals(listOf(" a.mp4 0-10000 at 6000", "B b.mp4 0-6000 at 0"), pieces(moved).take(2).sortedBy { it.first() != ' ' })
        val freed = Layers.moveSound(Layers.unlink(moved, "B") { "s" }, "s", 12_000)
        assertTrue("B b.mp4 0-6000 at 12000" in pieces(freed))
        assertEquals("nothing under its picture", setOf("music"), heard(freed, 2_000).keys)
        assertEquals(setOf("", "B", "music"), heard(freed, 13_000).keys)
        // two at once: a row each
        assertEquals(2, Layers.rows(Layers.audioPlan(freed).filter { it.key != Layers.MUSIC }).size)
    }

    @Test fun `captions go with a moved video, and stay with an unlinked sound`() {
        val source: (String) -> Layers.CaptionSource? = { src ->
            Layers.CaptionSource(listOf(CaptionLine("l", 1_000, 2_000, listOf(CaptionWord("hi", 1_000, 2_000))))) { it.fileMs }.takeIf { src == "B" }
        }
        fun at(p: StudioProject) = Layers.captionsOf(p, source).map { it.line.fromMs }
        assertEquals(listOf(11_000L), at(project()))
        val moved = Layers.move(project(), 1..1, 0)
        assertEquals(listOf(1_000L), at(moved))
        assertEquals(listOf(13_000L), at(Layers.moveSound(Layers.unlink(moved, "B") { "s" }, "s", 12_000)))
    }

    @Test fun `hidden layers are left out, text and photos in their own times`() {
        val p = project().copy(words = listOf(WordBlock("w", "title", "Hi", fromMs = 1_000, toMs = 3_000)),
            photos = listOf(PhotoBlock("p", "p.jpg", fromMs = 4_000, toMs = 6_000, fade = true)))
        assertEquals(p.words, Layers.visible(p).words)
        val shown = Layers.shownPhotos(Layers.visible(p)).single()
        assertEquals(listOf(0f, 0.5f, 1f, 0.5f, 0f), listOf(3_999L, 4_250L, 5_000L, 5_750L, 6_000L).map { VideoEdit.showing(shown, it) })
        val hidden = Layers.visible(p.copy(hidden = setOf("1", "2", "captions", "video")))
        assertTrue(hidden.words.isEmpty() && hidden.photos.isEmpty() && !hidden.captions.on && Layers.VIDEO_LANE in hidden.hidden)
        assertEquals("sound is not hidden with its picture", pieces(p), pieces(hidden.copy(parts = p.parts)))
    }

    @Test fun `with levels only, the rows the export keeps as before say the same as the plan`() {
        var p = project().copy(soundVolume = 0.8f, music = song.copy(fade = true, duck = true, startMs = 2_000))
        p = Layers.withTrack(p, "B", Track(volume = 1.3f))
        assertFalse(Layers.plansSound(p))
        val duck = FloatArray(2_200) { if (it % 500 < 200) 0.3f else 1f }
        val total = Cuts.total(p.parts)
        for (t in 0 until total step 130) {
            val plan = Layers.audioPlan(p)
            val under = plan.firstOrNull { it.key != Layers.MUSIC && t >= it.atMs && t < it.atMs + it.toMs - it.fromMs }
            val part = p.parts[Cuts.at(p.parts, t).first]
            if (!part.card) assertEquals(VideoEdit.levelOf(p, part.src), under!!.gain, 0f)
            assertEquals(StudioExport.musicGain(p.music!!, duck, t, total), StudioExport.songGain(plan.single { it.key == Layers.MUSIC }, duck, t), 0.0001f)
        }
    }

    @Test fun `over 100 percent the peaks are bent, never cut, and up to 100 nothing changes`() {
        for (x in listOf(-1f, -0.5f, 0f, 0.3f, 1f)) assertEquals(x * 0.8f, Loud.apply(x, 1f, 0.8f), 0f)
        var last = 0f
        for (i in 0..1_000) {
            val y = Loud.apply(i / 1_000f, 1.5f, 1.5f)
            assertTrue("rises all the way, under full scale", y >= last && y <= 1f && y - last < 0.002f)
            last = y
        }
        assertEquals(0.6f, Loud.apply(0.4f, 1.5f, 1.5f), 0.0001f)
        // a fade turns the softened sound down: the same shape at half as loud
        assertEquals(Loud.apply(0.9f, 1.5f, 1.5f) / 2, Loud.apply(0.9f, 1.5f, 0.75f), 0.0001f)
    }

    @Test fun `the preview boosts the same way`() {
        val boost = Boost()
        boost.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
        @Suppress("DEPRECATION") boost.flush()
        fun through(level: Float, vararg samples: Int): List<Int> {
            boost.level = level
            val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
            samples.forEach { input.putShort(it.toShort()) }
            input.flip()
            boost.queueInput(input)
            val out = boost.output.order(ByteOrder.nativeOrder())
            return List(out.remaining() / 2) { out.short.toInt() }
        }
        assertEquals(listOf(30_000, -30_000), through(1f, 30_000, -30_000))
        val loud = through(1.5f, 8_000, 30_000, -30_000)
        assertTrue(abs(loud[0] - 12_000) <= 1)
        assertTrue(loud[1] in 31_000..32_767 && loud[2] == -loud[1])
    }

    @Test fun `a project saved by the version before opens and exports as before`() {
        val video = StudioProjects.json.decodeFromString<StudioProject>(OLD_VIDEO)
        assertTrue(video.added.isEmpty() && video.tracks.isEmpty() && video.hidden.isEmpty() && video.freed.isEmpty() && video.links.isEmpty() && !video.soundBased)
        // the mark the version before kept with the video it saved on the phone
        assertEquals(OLD_MARK, madeOf(video))
        for (p in listOf(video, StudioProjects.json.decodeFromString<StudioProject>(OLD_SOUND))) {
            assertFalse("the sound is made the way it was", Layers.plansSound(p))
            assertEquals(p, Layers.visible(p))
            assertEquals(p.photos, Layers.shownPhotos(p))
            val total = Cuts.total(p.parts)
            val plan = Layers.audioPlan(p)
            assertEquals(p.parts.map { Triple(it.fromMs, it.toMs, it.path) }, plan.filter { it.key == "" }.map { Triple(it.fromMs, it.toMs, it.path) })
            assertTrue(plan.filter { it.key == "" }.all { it.gain == p.soundVolume && it.fadeInMs == 0L && it.fadeOutMs == 0L })
            val duck = FloatArray((total / 10).toInt()) { if (it % 300 < 100) 0.3f else 1f }
            for (t in 0 until total step 250) assertEquals(StudioExport.musicGain(p.music!!, duck, t, total), StudioExport.songGain(plan.single { it.key == Layers.MUSIC }, duck, t), 0.0001f)
        }
        val sound = StudioProjects.json.decodeFromString<StudioProject>(OLD_SOUND)
        assertEquals(StudioProject.SOUND, sound.kind)
        assertEquals(listOf(10_333L, 20_667L), StudioExport.durations(Cuts.total(sound.parts), sound.shots.map { it.weight }))
        assertNull(sound.shape)
    }

    private companion object {
        // written by the code of 12c22fd, the commit before the layers
        const val OLD_VIDEO = """{"key":"o.mkv|c|p1","kind":"video","clipStart":60000,"clipEnd":91000,"clipSkips":[{"fromMs":70000,"toMs":72000}],"parts":[{"path":"/v/a.mp4","fromMs":0,"toMs":10000,"fileMs":60000,"still":false},{"path":"/v/a.mp4","fromMs":12000,"toMs":31000,"fileMs":72000,"still":false}],"words":[{"id":"w","kind":"title","text":"Welcome","line2":"","look":"blue","fromMs":0,"toMs":5000,"x":-1.0,"y":-1.0,"scale":1.0}],"shots":[],"photos":[{"id":"p","path":"/m/p.jpg","look":"corner","corner":"tr","size":"m","fromMs":6000,"toMs":9000,"zoom":true,"fade":true}],"music":{"uri":"/m/song.mp3","name":"Morning song","lengthMs":90000,"startMs":2000,"only":false,"volume":0.3,"duck":true,"fade":true},"shape":null,"fill":true,"zoom":true,"between":"DISSOLVE","soundVolume":0.8,"cover":"/m/p.jpg","layers":[{"id":1,"kind":"WORDS"},{"id":2,"kind":"PHOTOS"},{"id":3,"kind":"VIDEO"},{"id":4,"kind":"VIDEO_SOUND"},{"id":5,"kind":"MUSIC"}],"fileName":"","small":false,"playheadMs":0,"tab":"","timelineZoom":0.0,"dirty":false,"updatedAt":5,"name":"Project 1","createdAt":0,"clip":"","source":"","sourceName":"","draft":null,"track":false,"captions":{"on":true,"look":"classic","lit":true,"x":-1.0,"y":-1.0,"scale":1.0,"textColour":null,"backColour":null,"noBack":false,"seeThrough":null,"spokenColour":null,"edgeColour":null},"follows":[],"movedTo":""}"""
        const val OLD_SOUND = """{"key":"f|c|p2","kind":"sound","clipStart":60000,"clipEnd":91000,"clipSkips":[],"parts":[{"path":"","fromMs":60000,"toMs":91000,"fileMs":60000,"still":false}],"words":[],"shots":[{"path":"/m/1.jpg","weight":1.0,"fx":0.5,"fy":0.0},{"path":"/m/2.jpg","weight":2.0,"fx":0.0,"fy":0.0}],"photos":[],"music":{"uri":"/m/song.mp3","name":"Morning song","lengthMs":90000,"startMs":2000,"only":false,"volume":0.5,"duck":true,"fade":true},"shape":null,"fill":true,"zoom":true,"between":"FADE","soundVolume":1.2,"cover":"","layers":[{"id":1,"kind":"WORDS"},{"id":2,"kind":"PHOTOS"},{"id":3,"kind":"VIDEO"},{"id":4,"kind":"VIDEO_SOUND"},{"id":5,"kind":"MUSIC"}],"fileName":"","small":false,"playheadMs":0,"tab":"","timelineZoom":0.0,"dirty":false,"updatedAt":6,"name":"Project 2","createdAt":0,"clip":"","source":"","sourceName":"","draft":null,"track":false,"captions":{"on":false,"look":"classic","lit":true,"x":-1.0,"y":-1.0,"scale":1.0,"textColour":null,"backColour":null,"noBack":false,"seeThrough":null,"spokenColour":null,"edgeColour":null},"follows":[],"movedTo":""}"""
        const val OLD_MARK = "5933f70b441e370942329dde364e01fc04ed7b8f"
    }
}
