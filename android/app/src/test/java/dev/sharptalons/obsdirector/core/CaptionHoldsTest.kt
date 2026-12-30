package dev.sharptalons.obsdirector.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile

/** What holds captions back, for clips done by themselves and clips asked for; and that none is left without saying why. */
class CaptionHoldsTest {
    @get:Rule val tmp = TemporaryFolder()

    // ------------------------------------------------------------- the reasons

    private class Case(val now: CaptionNow, val auto: String?, val asked: String?, val forced: String? = asked,
                       val force: Boolean = true, val memoryRefused: Boolean = false, val noAudio: Boolean = false, val other: String? = null, val loaded: Boolean = true)

    private val memory = "Waiting for free memory. Close other apps, then tap Generate now."
    private val cases = listOf(
        Case(CaptionNow(), null, null),
        Case(CaptionNow(monitoring = true), "Waiting until you stop monitoring", "Waiting until you stop monitoring", forced = null),
        Case(CaptionNow(exporting = true), "Waiting for the export to finish", "Waiting for the export to finish", force = false),
        Case(CaptionNow(), "Waiting for Clip 4 to finish", "Waiting for Clip 4 to finish", force = false, other = "Waiting for Clip 4 to finish"),
        Case(CaptionNow(playing = true), "Waiting for the clip to stop playing", null),
        Case(CaptionNow(videoComing = true), "Waiting for a video to arrive", null),
        Case(CaptionNow(powerSave = true), "Waiting: power saving is on", null),
        Case(CaptionNow(battery = 14, charging = false), "Waiting: battery under 15%", null),
        Case(CaptionNow(battery = 14, charging = true), null, null),
        Case(CaptionNow(busy = true), "Waiting for a file to be made ready", null),
        Case(CaptionNow(rescue = true), "Waiting for the clip list to be checked", null),
        Case(CaptionNow(freeBytes = 800_000_000), memory, null),
        Case(CaptionNow(freeBytes = 699_000_000), memory, memory),
        Case(CaptionNow(lowMemory = true), memory, memory),
        Case(CaptionNow(), memory, memory, memoryRefused = true),
        Case(CaptionNow(), "Its audio isn't on this phone. Captions start when it arrives.", "Its audio isn't on this phone. Captions start when it arrives.", force = false, noAudio = true),
        Case(CaptionNow(), "Waiting for the clips to load", "Waiting for the clips to load", force = false, loaded = false),
    )

    @Test fun eachHoldSaysWhyForEachWayOfWanting() {
        for (c in cases) for ((how, want) in listOf(CaptionHow.AUTOMATIC to c.auto, CaptionHow.ASKED to c.asked, CaptionHow.FORCED to c.forced)) {
            val got = captionHold(how, c.now, c.loaded, c.other, c.memoryRefused, noAudio = c.noAudio)
            assertEquals("$how ${c.now}", want, got?.why)
            if (got != null) assertEquals("$how ${got.why}", c.force, got.canForce)
        }
        val empty = CaptionNow(battery = 4, charging = false)
        for (how in CaptionHow.entries) assertEquals("Waiting: battery under 5%. Charge the phone.", captionHold(how, empty)!!.why)
        // the order: the first true one is said
        assertEquals("Waiting until you stop monitoring", captionHold(CaptionHow.AUTOMATIC, CaptionNow(monitoring = true, exporting = true, powerSave = true))!!.why)
        assertNull(captionHold(CaptionHow.ASKED, CaptionNow(freeBytes = 1), needsRoom = false))
    }

    // ------------------------------------------------------------- the maker

    private var now = CaptionNow()
    private var audio = true
    private val notices = ArrayList<String?>()
    /** told each time a piece of sound is asked for: which clip is being listened to */
    private var decoding: () -> Unit = {}
    private val listened = ArrayList<String>()

    private inner class Computer : CaptionMaker.Phone {
        override val work: File = tmp.newFolder("work")
        override fun now() = this@CaptionHoldsTest.now
        override suspend fun audio(r: Recording, clip: Clip, fromMs: Long, toMs: Long): List<Pair<File, Long>> {
            listened += clip.id
            return if (audio) listOf(File("session") to 0L) else emptyList()
        }
        override fun decode(file: File, fromMs: Double, toMs: Double, go: () -> Boolean): ShortArray? {
            decoding()
            return if (go()) ShortArray(((toMs - fromMs) * 96).toInt()) else null
        }
    }

    private lateinit var computer: Computer

    @Before fun fresh() {
        // a computer that can generate captions; only the tests that run one load a library
        System.setProperty("obsd.captions.lib", "not-loaded")
        CaptionNative.forget()
        CaptionStore.forget()
        CaptionStore.load(tmp.newFolder("captions"))
        ClipStore.init(tmp.newFolder("files"))
        CaptionSettings.set(on = false, language = "en")
        CaptionSettings.set(on = true, now = 1_000)
        val models = tmp.newFolder("models")
        CaptionModel.british.parts.forEach { p -> RandomAccessFile(File(models, p.name), "rw").use { it.setLength(p.bytes) } }
        CaptionModel.forTests(models, null)
        ClipStore.startSession("s1")
        ClipStore.addClip("s1", Clip("old", 0, 5_000, createdAt = 2_000))
        ClipStore.addClip("s1", Clip("new", 5_000, 10_000, createdAt = 3_000))
        computer = Computer()
        CaptionMaker.on(computer)
        CaptionMaker.notice = { notices += it?.clipId }
    }

    @After fun leave() {
        CaptionMaker.on(null)
        SafeWrite.flush()
        CaptionStore.forget()
        CaptionNative.forget()
        System.clearProperty("obsd.captions.lib")
        CaptionSettings.set(on = false, language = "en")
    }

    private fun state(id: String): CaptionState {
        val r = ClipStore.recordings.value.single()
        return CaptionMaker.state(r, r.clips.first { it.id == id })
    }

    /** After a tap or a pass, a wanted clip is being generated, says why not, or says it failed: never just nothing. */
    @Test fun noHoldLeavesAWantedClipWithoutAReason() {
        val holds = cases.filter { it.loaded && it.other == null && !it.memoryRefused && !it.noAudio }.map { it.now } +
            CaptionNow(battery = 3, charging = false)
        for (h in holds) for (tap in listOf<(String) -> Unit>({}, CaptionMaker::again, CaptionMaker::force)) {
            now = h
            CaptionMaker.on(computer)
            tap("old")
            val s = state("old")
            assertTrue("$h $s", s is CaptionState.Making || s is CaptionState.Waiting && s.why.isNotBlank())
        }
    }

    @Test fun anAskedClipShowsAtOnceAndGoesAheadOfTheAutomaticOnes() {
        CaptionMaker.again("old")
        assertEquals(CaptionState.Making(null, asked = true), state("old"))
        assertEquals(listOf<String?>("old"), notices)
        assertEquals(CaptionState.Waiting("Waiting for ${ClipStore.recordings.value.single().clips.first { it.id == "old" }.shortName()} to finish"), state("new"))
    }

    @Test fun askedOnesQueueInTheOrderAsked() {
        CaptionMaker.again("new")
        CaptionMaker.again("old")
        val first = ClipStore.recordings.value.single().clips.first { it.id == "new" }.shortName()
        assertEquals(CaptionState.Waiting("Next, after $first", asked = true), state("old"))
    }

    @Test fun generateNowOverridesMonitoringForThatClipOnly() {
        now = CaptionNow(monitoring = true)
        CaptionMaker.again("old")
        assertEquals(CaptionState.Waiting("Waiting until you stop monitoring", canForce = true, asked = true), state("old"))
        assertEquals(emptyList<String?>(), notices)
        CaptionMaker.force("old")
        assertEquals(CaptionState.Making(null, asked = true), state("old"))
        assertEquals(CaptionState.Waiting("Waiting until you stop monitoring", canForce = true), state("new"))
        assertEquals(listOf<String?>("old"), notices)
    }

    @Test fun tryAgainAfterGenerateNowWaitsForMonitoringAgain() {
        now = CaptionNow(monitoring = true)
        CaptionMaker.force("old")
        CaptionMaker.again("old")
        assertEquals(CaptionState.Waiting("Waiting until you stop monitoring", canForce = true, asked = true), state("old"))
    }

    @Test fun generateNowTriesHoweverLittleMemoryThereSeemsToBe() {
        now = CaptionNow(freeBytes = 300_000_000)
        CaptionMaker.again("old")
        assertEquals(CaptionState.Waiting(memory, canForce = true, asked = true), state("old"))
        CaptionMaker.force("old")
        assertEquals(CaptionState.Making(null, asked = true), state("old"))
    }

    @Test fun cancelLeavesNothingAndDoesNotStartAgainByItself() {
        CaptionMaker.again("new")
        CaptionMaker.cancel("new")
        assertEquals(CaptionState.Off, state("new"))
        assertEquals(listOf("new", null), notices)
        CaptionMaker.again("new")
        assertEquals(CaptionState.Making(null, asked = true), state("new"))
    }

    @Test fun cancellingGenerateAgainKeepsTheCaptionsAndTheirUpkeep() {
        val had = Captions("new", "en", 5_000, 8_000, emptyList())
        CaptionStore.save(had)
        CaptionMaker.again("new")
        CaptionMaker.cancel("new")
        assertEquals(had, CaptionStore.of("new"))
        // the clip is longer than what was listened to: that is still done by itself
        assertTrue(CaptionMaker.states.value.getValue("new") is CaptionState.NoSpeech)
        ClipStore.addClip("s1", Clip("later", 10_000, 12_000, createdAt = 4_000))
        assertTrue(!CaptionMaker.isAsked("new"))
    }

    private fun library() {
        val built = System.getProperty("obsd.test.captions.lib").orEmpty().let { File(it) }.takeIf { it.isFile }
        if (built == null) println("Skipped: needs OBSD_CAPTIONS_HOST_LIB.")
        assumeTrue(built != null)
        System.setProperty("obsd.captions.lib", built!!.path)
    }

    @Test fun soundThatIsNotHereIsWaitedForAndSaid() {
        library()
        audio = false
        CaptionMaker.pass()
        for (id in listOf("old", "new")) assertEquals(CaptionState.Waiting("Its audio isn't on this phone. Captions start when it arrives."), state(id))
        assertNull(CaptionMaker.failure("new"))
    }

    @Test fun aModelThatWillNotOpenIsNeverSilent() {
        library()
        CaptionMaker.again("new")
        CaptionMaker.pass()
        assertNotNull(state("new") as? CaptionState.NoModel)
    }

    // ------------------------------------------------------------- with the real engine, listening to silence

    private fun realModels() {
        library()
        val real = System.getProperty("obsd.test.captions.models").orEmpty().let { File(it) }
        assumeTrue(File(real, "small.en.bin").isFile && File(real, "vad.bin").isFile)
        val models = tmp.newFolder("real")
        val (main, vad) = CaptionModel.british.parts
        java.nio.file.Files.createSymbolicLink(File(models, main.name).toPath(), File(real, "small.en.bin").toPath())
        java.nio.file.Files.createSymbolicLink(File(models, vad.name).toPath(), File(real, "vad.bin").toPath())
        CaptionModel.forTests(models, null)
    }

    private fun work() = computer.work.list().orEmpty().sorted()

    @Test(timeout = 180_000) fun anAutomaticOneIsSetAsideForAnAskedOneAndCarriedOn() {
        realModels()
        val seen = ArrayList<String>()
        var tapped = false
        decoding = {
            val at = listened.last()
            seen += "$at ${work()}"
            if (at == "new" && !tapped) { tapped = true; CaptionMaker.again("old") }
        }
        CaptionMaker.pass()
        // the automatic one began, the asked one went next with the first one's work kept, then the first was carried on
        assertEquals(listOf("new [new.json]", "old [new.json]", "new [new.json]"), seen)
        assertNotNull(CaptionStore.of("old"))
        assertNotNull(CaptionStore.of("new"))
        assertEquals(emptyList<String>(), work())
    }

    @Test(timeout = 180_000) fun generateNowReallyRunsWhileMonitoring() {
        realModels()
        now = CaptionNow(monitoring = true)
        CaptionMaker.force("old")
        CaptionMaker.pass()
        assertNotNull(CaptionStore.of("old"))
        assertNull(CaptionStore.of("new"))
        assertEquals(CaptionState.NoSpeech, state("old"))
    }

    @Test(timeout = 180_000) fun cancelWhileGeneratingKeepsNothing() {
        realModels()
        CaptionMaker.again("new")
        decoding = { if (listened.last() == "new") CaptionMaker.cancel("new") }
        CaptionMaker.pass()
        assertNull(CaptionStore.of("new"))
        assertEquals(CaptionState.Off, state("new"))
        assertEquals(emptyList<String>(), work().filter { it.startsWith("new") })
    }

    @Test fun theServiceIsKeptUpForAnAskedClipAndSaysHowFarItIs() {
        val said = ArrayList<String>()
        val keeper = dev.sharptalons.obsdirector.service.KeepInFront<dev.sharptalons.obsdirector.service.CaptionKept>(
            { said += "start ${it.clip?.percent}"; true }, { said += "update ${it.clip?.percent}" }, { said += "stop" })
        fun kept(percent: Int?) = dev.sharptalons.obsdirector.service.CaptionKept(null,
            dev.sharptalons.obsdirector.service.CaptionNotice("new", "s1", "Clip 2", percent))
        keeper.working(kept(null))
        keeper.working(kept(45))
        keeper.working(null)
        assertEquals(listOf("start null", "update 45", "stop"), said)
    }
}
