package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Second languages as layers of a Clip Studio project, and the finished mix. */
class SecondCaptionsTest {
    private fun line(id: String, from: Long, to: Long, text: String) =
        CaptionLine(id, from, to, text.split(' ').mapIndexed { i, w -> CaptionWord(w, from + i * 100, from + i * 100 + 90) })

    private val captions = CaptionTracks.add(Captions("c", "en", 0, 20_000,
        listOf(line("a", 1_000, 3_000, "Good morning."), line("b", 10_000, 12_000, "Please stand."))), "fr").let {
        it.copy(tracks = listOf(CaptionTrack("fr", listOf(
            TrackLine("fa", listOf("a"), "Bonjour à tous.", "Good morning."),
            TrackLine("fb", listOf("b"), "Levez-vous.", "Please stand.")))))
    }
    private val project = StudioProject("k", StudioProject.VIDEO, parts = listOf(VideoPart("v", 0, 20_000)), captions = CaptionStyle(on = true))
    private val source = { src: String -> if (src.isEmpty()) Layers.CaptionSource(captions.lines, captions) { it.fromMs } else null }
    private fun french(p: StudioProject) = Layers.secondOf(p, "fr", source).map { Triple(it.line.fromMs, it.line.toMs, it.line.text) }

    @Test fun aLanguageIsALayerWhoseTimesAreTheFirstCaptions() {
        assertEquals(listOf("fr"), Layers.languagesOf(project, source))
        assertEquals(listOf(Triple(1_000L, 3_000L, "Bonjour à tous."), Triple(10_000L, 12_000L, "Levez-vous.")), french(project))
        // the video trimmed: both move together
        val cut = project.copy(parts = listOf(VideoPart("v", 500, 20_000)))
        assertEquals(500L, french(cut).first().first)
        // the words share their line's time evenly
        val words = Layers.secondOf(project, "fr", source).first().line.words
        assertEquals(listOf(1_000L, 1_666L, 2_332L), words.map { it.fromMs })
        assertEquals("fr", Layers.langOf(Layers.secondOf(project, "fr", source).first().line.id))
        assertEquals("fa", Layers.trackLineId(Layers.secondOf(project, "fr", source).first().line.id))
    }

    @Test fun unlinkingWorksForOneLanguageAlone() {
        val free = Layers.unlinkCaptions(project, "", "fr")
        assertTrue(Layers.captionsUnlinked(free, "", "fr"))
        assertEquals(false, Layers.captionsUnlinked(free, ""))
        val cut = free.copy(parts = listOf(VideoPart("v", 500, 20_000)))
        assertEquals("the French stays", 1_000L, french(cut).first().first)
        assertEquals("the first captions move", 500L, Layers.captionsOf(cut, source).first().line.fromMs)
        val moved = Layers.moveCaptions(free, "", 400, "fa", "fr")
        assertEquals(listOf(1_400L, 10_000L), french(moved).map { it.first })
        assertEquals(1_000L, Layers.captionsOf(moved, source).first().line.fromMs)
        assertEquals(french(project), french(Layers.relinkCaptions(moved, "", "fr")))
        // linked still, it follows first captions that were unlinked and moved
        val first = Layers.moveCaptions(Layers.unlinkCaptions(project, ""), "", 700)
        assertEquals(1_700L, french(first).first().first)
        assertEquals("unlinked then, it stays where it was", 1_700L,
            french(Layers.moveCaptions(Layers.unlinkCaptions(first, "", "fr"), "", 300)).first().first)
    }

    @Test fun hiddenAndOwnLook() {
        val hidden = project.copy(hidden = setOf(Layers.languageLane("fr")))
        assertEquals(false, Layers.styleOf(Layers.visible(hidden), "fr").on)
        assertEquals(true, Layers.visible(hidden).captions.on)
        val big = Layers.withStyle(project, "fr", Layers.secondStyle(project, "fr").copy(scale = 1.4f))
        assertEquals(1f, big.captions.scale)
        assertEquals(1.4f, Layers.styleOf(big, "fr").scale)
        assertNotEquals(project.captions.look, Layers.styleOf(project, "fr").look)
    }

    /** letters half as wide as they are tall */
    private val metrics = { _: CaptionLook -> object : WordsLayout.Metrics {
        override fun width(text: String, size: Float, bold: Boolean) = text.length * size * 0.5f
        override fun ascent(size: Float, bold: Boolean) = -size * 0.93f
        override fun descent(size: Float, bold: Boolean) = size * 0.24f
    } }

    @Test fun theSecondSitsUnderTheFirstAndNeverOnIt() {
        val long = "If this is your first time here we are very glad that you came to be with us"
        for ((w, h) in listOf(1920 to 1080, 1080 to 1920, 1080 to 1080, 1080 to 1440, 1080 to 1350))
            for (scale in listOf(1f, 1.6f)) for (look in CaptionLook.entries) {
                val layers = listOf(CaptionLayer(listOf(line("a", 0, 9_000, long)), CaptionStyle(on = true, look = look.id, scale = scale)),
                    CaptionLayer(listOf(line("fr~a", 0, 9_000, long)), Layers.SECOND_LOOK.copy(scale = scale), "fr"))
                val (first, second) = CaptionVideo.stack(w, h, layers, 4_000, metrics)
                val said = "$w×$h $scale ${look.id}: ${first.laid.box} ${second.laid.box}"
                assertTrue(said, second.laid.box.top >= first.laid.box.bottom - 0.5f)
                assertTrue(said, first.laid.box.top >= -0.5f && second.laid.box.bottom <= h + 0.5f)
            }
    }

    @Test fun aPlaceThePersonGaveIsKept() {
        val a = CaptionLayer(listOf(line("a", 0, 9_000, "Good morning")), CaptionStyle(on = true, x = 0.5f, y = 0.9f))
        val b = CaptionLayer(listOf(line("fr~a", 0, 9_000, "Bonjour")), Layers.SECOND_LOOK, "fr")
        val alone = CaptionVideo.stack(1920, 1080, listOf(a), 100, metrics).single().laid.box
        val (first, second) = CaptionVideo.stack(1920, 1080, listOf(a, b), 100, metrics)
        assertEquals(alone, first.laid.box)
        assertTrue(second.laid.box.bottom <= first.laid.box.top + 0.5f || second.laid.box.top >= first.laid.box.bottom - 0.5f)
    }

    @Test fun rightToLeftRowsReadFromTheRightAndNamesStayInOrder() {
        assertEquals(listOf("ג", "ב", "א"), CaptionVideo.visual(listOf("א", "ב", "ג")) { it })
        assertEquals(listOf("ב", "Saint", "Mark", "א"), CaptionVideo.visual(listOf("א", "Saint", "Mark", "ב")) { it })
        assertTrue(CaptionVideo.pieces("今天我们一起唱歌", "zh").size > 1)
    }

    @Test fun loudSoundsTogetherStayUnderFullScaleAndOneAloneIsLeft() {
        fun sound(key: String, at: Long) = Layers.Sound(key, key, 0, 2_000, at, 1f, 0, 0, at, at + 2_000, false, false)
        val plan = listOf(sound("a", 0), sound("b", 1_000))
        val mix = Layers.mixCurve(plan, 3_000) { _, _ -> 0.8f }
        assertEquals(1f, Layers.mixAt(mix, 500))
        assertTrue(1.6f * Layers.mixAt(mix, 1_500) <= 0.98f)
        assertTrue(1.6f * Layers.mixAt(mix, 1_000) <= 0.98f)
        assertEquals(1f, Layers.mixAt(mix, 2_900), 0.001f)
        assertEquals(0, Layers.mixCurve(plan, 3_000) { _, _ -> 0.3f }.size)
        assertEquals(0, Layers.mixCurve(listOf(sound("a", 0)), 3_000) { _, _ -> 1f }.size)
    }

    // ------------------------------------------------------------- two clips, and an added video edited

    /** the added video "B": another clip with its own words, English and French, the same ids as the first clip's */
    private val other = captions.copy(clip = "d", lines = listOf(line("a", 101_000, 103_000, "Holy holy holy.")),
        tracks = listOf(CaptionTrack("fr", listOf(TrackLine("fa", listOf("a"), "Saint saint saint.", "Holy holy holy.")))))
    private val both = { src: String -> when (src) {
        "" -> Layers.CaptionSource(captions.lines, captions) { it.fromMs }
        "B" -> Layers.CaptionSource(other.lines, other) { if (it.fileMs >= 0) 100_000 + it.fileMs else null }
        else -> null
    } }
    /** 20 s of the own clip, then 10 s of B, then 4 s of black */
    private val two = project.copy(parts = listOf(VideoPart("v", 0, 20_000), VideoPart("b", 0, 10_000, 0, src = "B"),
        VideoPart("", 0, 4_000, still = true, src = "card-1")), added = listOf(AddedVideo("B", "b", "Choir")))
    private fun heard(p: StudioProject) = Layers.secondOf(p, "fr", both).map { Triple(it.src, it.line.fromMs, it.line.text) }
    private val own1 = Triple("", 1_000L, "Bonjour à tous.")
    private val own2 = Triple("", 10_000L, "Levez-vous.")
    private fun choir(at: Long) = Triple("B", at, "Saint saint saint.")

    @Test fun twoClipsShareOneLaneEachWithItsOwnWords() {
        assertEquals(listOf("fr"), Layers.languagesOf(two, both))
        assertEquals(listOf(own1, own2, choir(21_000)), heard(two))
        val ids = Layers.secondOf(two, "fr", both).map { it.line.id }
        assertEquals("blocks are told apart", ids.size, ids.toSet().size)
        // one look and one Hide for all of it
        val styled = Layers.withStyle(two, "fr", Layers.secondStyle(two, "fr").copy(scale = 1.3f))
        assertEquals(1.3f, Layers.styleOf(styled, "fr").scale)
        assertEquals(heard(two), heard(styled))
        assertEquals(false, Layers.styleOf(Layers.visible(styled.copy(hidden = setOf(Layers.languageLane("fr")))), "fr").on)
    }

    @Test fun splittingMovingAndDeletingTheAddedVideoTakeItsTranslationAlong() {
        // split between its words: one line still
        val split = two.copy(parts = Cuts.split(two.parts, 21_200))
        assertEquals(4, split.parts.size)
        assertEquals(listOf(own1, own2, choir(21_000)), heard(split))
        assertEquals(23_000L, Layers.secondOf(split, "fr", both).last().line.toMs)
        // moved to the front: its words first, the own clip's after it
        val moved = Layers.move(two, 1..1, 0)
        assertEquals(listOf(choir(1_000), Triple("", 11_000L, "Bonjour à tous."), Triple("", 20_000L, "Levez-vous.")), heard(moved))
        // its sound unlinked and moved: the words go where it is said
        val freed = Layers.moveSound(Layers.unlink(two, "B") { "s" }, "s", 5_000)
        assertEquals(6_000L, heard(freed).single { it.first == "B" }.second)
        // unlinked for French alone, it stays when the video moves
        assertEquals(21_000L, heard(Layers.move(Layers.unlinkCaptions(two, "B", "fr"), 1..1, 0)).single { it.first == "B" }.second)
        // deleted: its words are gone, the others stay; the language is the own clip's still
        val gone = two.copy(parts = Cuts.delete(two.parts, 1))
        assertEquals(listOf(own1, own2), heard(gone))
        assertEquals(listOf("fr"), Layers.languagesOf(gone, both))
    }
}

