package dev.sharptalons.obsdirector.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

/** From stored captions through [Translator] to the second lines, with a stand-in for the engine. */
class TranslatorTest {
    @get:Rule val tmp = TemporaryFolder()

    private val did = ArrayList<String>()
    private var broken = false
    private val engine = object : Translator.Engine {
        override fun open(first: String, second: String): Long { did += "open ${File(first).name}"; return 1 }
        override fun translate(handle: Long, text: String): Translated? { did += text; return if (broken) null else Translated("[$text]", emptyList()) }
        override fun close(handle: Long) { did += "close" }
    }

    @Before fun fresh() {
        CaptionStore.forget()
        CaptionStore.load(tmp.newFolder("captions"))
        ClipStore.init(tmp.newFolder("files"))
        ClipStore.startSession("s1")
        ClipStore.addClip("s1", Clip("c1", 0, 60_000, createdAt = 2_000))
        val bytes = "x".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        Languages.forTests = mapOf("en-fr" to listOf(Languages.File("en-fr", "model", 1, sha, 1, sha, "https://example.org/model.gz")))
        val models = tmp.newFolder("models")
        File(models, "en-fr").mkdirs(); File(models, "en-fr/model").writeBytes(bytes)
        LanguageStore.forTests(models, null)
        Translator.forget()
        Translator.engine = engine
        Translator.settleMs = 0
        CaptionStore.save(CaptionTracks.add(Captions("c1", "en", 0, 60_000, listOf(
            CaptionLine("a", 0, 2000, listOf(CaptionWord("Amen.", 0, 500))),
            CaptionLine("b", 3000, 5000, listOf(CaptionWord("Welcome.", 3000, 3500))))), "fr"))
    }

    @After fun leave() {
        Translator.forget()
        SafeWrite.flush()
        CaptionStore.forget()
        Languages.forTests = null
    }

    private fun pass(quiet: Boolean = true, room: Boolean = true) =
        Translator.pass({ CaptionNow(monitoring = !quiet, freeBytes = if (room) Long.MAX_VALUE else 0) }) { did += "before" }
    private fun french() = CaptionStore.of("c1")!!.tracks.single().lines.map { it.text }

    @Test fun loadedOnceForWhatWaitsThenLetGoAndTheListenerGoesFirst() {
        pass()
        assertEquals(listOf("before", "open en-fr", "Amen.", "Welcome.", "close"), did)
        assertEquals(listOf("[Amen.]", "[Welcome.]"), french())
        did.clear()
        pass()
        assertEquals(emptyList<String>(), did)
    }

    @Test fun notWhileThePhoneIsBusyOrShortOfMemory() {
        pass(quiet = false)
        assertEquals(emptyList<String>(), did)
        pass(room = false)
        assertEquals(listOf("before"), did)
        assertEquals(Translator.NO_MEMORY, Translator.now.value["c1" to "fr"]!!.why)
        // and it carries on when there is room
        pass()
        assertEquals(2, french().size)
    }

    @Test fun anEngineThatGivesUpIsSaidAndNotTriedForEver() {
        broken = true
        pass()
        assertEquals(Translator.STOPPED_WORKING, Translator.now.value["c1" to "fr"]!!.why)
        assertEquals("close", did.last())
        did.clear()
        pass()
        assertEquals(emptyList<String>(), did)
        broken = false
        Translator.tryAgain("c1", "fr")
        pass()
        assertEquals(2, french().size)
    }

    @Test fun nothingWithoutTheDownload() {
        LanguageStore.remove(listOf("en-fr"))
        LanguageStore.settle()
        pass()
        assertTrue(did.isEmpty())
    }

    @Test fun whatThePersonAskedForDoesNotWaitPolitelyAndCancelStopsIt() {
        val busy = CaptionNow(playing = true, powerSave = true, battery = 10, charging = false, busy = true, rescue = true, videoComing = true)
        Translator.pass({ busy }) {}
        assertTrue("by itself it waits, as captions do", did.isEmpty())
        Translator.ask("c1", "fr")
        Translator.cancel("c1", "fr")
        Translator.pass({ busy }) {}
        assertTrue(did.isEmpty())
        Translator.ask("c1", "fr")
        Translator.pass({ busy }) {}
        assertEquals(2, french().size)
        assertEquals("done: no longer asked", false, Translator.isAsked("c1", "fr"))
    }

    @Test fun whatReallyHoldsItIsSaidInTheCaptionsWordsWithItsOwnKey() {
        Translator.ask("c1", "fr")
        val listening = CaptionNow(monitoring = true)
        assertEquals("Waiting until you stop monitoring", Translator.hold("c1", "fr", listening)!!.why)
        // short of memory, it says so and names its own key
        pass(room = false)
        assertEquals("Waiting for free memory. Close other apps, then tap Translate now.", Translator.now.value["c1" to "fr"]!!.why)
        Translator.force("c1", "fr")
        assertEquals(null, Translator.hold("c1", "fr", listening))
        pass(quiet = false)
        assertEquals(2, french().size)
    }

    @Test fun theQueuePageIsToldWhereEachLanguageStandsAndHowFarItIs() {
        fun one() = Work.translations(setOf("c1")).single()
        assertEquals(listOf("fr", "French", true, false, false), one().let { listOf(it.lang, it.name, it.pending, it.stopped, it.working) })
        assertTrue("nothing missing", one().missing.isEmpty())
        Translator.cancel("c1", "fr")
        assertTrue(one().stopped)
        Translator.ask("c1", "fr")
        // how far it is, as each stretch begins
        val far = ArrayList<Int?>()
        Translator.engine = object : Translator.Engine by engine {
            override fun translate(handle: Long, text: String): Translated? { far += one().percent; return engine.translate(handle, text) }
        }
        pass()
        assertEquals(listOf<Int?>(0, 50), far)
        assertEquals(false, one().pending)
        LanguageStore.remove(listOf("en-fr"))
        LanguageStore.settle()
        assertEquals(1, one().missing.size)
    }

    // ------------------------------------------------------------- why it isn't done

    private var during: () -> Unit = {}
    private var reason = ""
    /** an engine that does [during] while it translates, fails when [broken], and then says [reason] */
    private fun watched() {
        Translator.engine = object : Translator.Engine by engine {
            override fun translate(handle: Long, text: String): Translated? { during(); return engine.translate(handle, text) }
            override fun why() = reason
        }
    }
    private fun why() = Translator.now.value["c1" to "fr"]?.why

    @Test fun cancelledWhileAPieceIsBeingTranslatedThatPieceIsNotWritten() {
        watched()
        during = { Translator.cancel("c1", "fr") }
        pass()
        assertTrue(french().isEmpty())
        assertEquals("not back to working", null, Translator.now.value["c1" to "fr"])
    }

    @Test fun shortOfMemoryInTheEngineWaitsAndCarriesOnByItself() {
        watched()
        broken = true; reason = "memory"
        pass()
        assertEquals("Waiting for free memory. Close other apps, then tap Translate now.", why())
        broken = false
        pass()
        assertEquals(2, french().size)
    }

    @Test fun anEngineThatSaysSomethingElseHasStoppedWorking() {
        watched()
        broken = true; reason = "bad allocation of tensors"
        pass()
        assertEquals("The translator stopped working on this clip. Try again.", why())
    }

    @Test fun aLanguageDeletedMeanwhileIsSaidAndForgottenOnceItIsBack() {
        watched()
        val model = File(LanguageStore.folder("en-fr"), "model")
        during = { during = {}; LanguageStore.remove(listOf("en-fr")); LanguageStore.settle() }
        pass()
        assertEquals("French was deleted from this phone while translating. Download it again.", why())
        pass()
        assertEquals("still said", "French was deleted from this phone while translating. Download it again.", why())
        model.parentFile!!.mkdirs(); model.writeBytes("x".toByteArray())
        LanguageStore.forTests(model.parentFile!!.parentFile!!, null)
        pass()
        assertEquals(2, french().size)
        assertEquals(null, why())
    }

    @Test fun withNoRoomToSaveItSaysSoAndCarriesOnWhenThereIs() {
        Translator.room = { 1_000 }
        pass()
        assertEquals("Not enough room on this phone to save the translation. Free up some space.", why())
        assertTrue(french().isEmpty())
        Translator.room = { Long.MAX_VALUE }
        pass()
        assertEquals(2, french().size)
    }

    @Test fun damagedFilesSayWhichLanguageAndHowToPutItRight() {
        File(LanguageStore.folder("en-fr"), "model").writeText("damaged")
        assertTrue(LanguageStore.check("en-fr"))
        assertEquals("The French files were damaged. Tap Try again to download them again.", LanguageStore.state("en-fr").why)
    }
}
