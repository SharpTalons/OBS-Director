package dev.sharptalons.obsdirector.core

import android.content.SharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** From the maker through [CaptionNative] to stored lines, and the download's own memory of what happened. */
class CaptionPathTest {
    @get:Rule val tmp = TemporaryFolder()

    /** a build of the library for this computer and a folder with the models and gb.wav, when the run has them */
    private val built = System.getProperty("obsd.test.captions.lib").orEmpty().let { File(it) }.takeIf { it.isFile }
    private val real = System.getProperty("obsd.test.captions.models").orEmpty().let { File(it) }.takeIf { it.isDirectory }

    private lateinit var models: File

    @Before fun fresh() {
        System.clearProperty("obsd.captions.lib")
        CaptionNative.forget()
        CaptionStore.forget()
        CaptionStore.load(tmp.newFolder("captions"))
        ClipStore.init(tmp.newFolder("files"))
        CaptionSettings.set(on = false, language = "en")
        CaptionSettings.set(on = true, now = 1_000)
        models = tmp.newFolder("models")
    }

    @After fun leave() {
        CaptionMaker.on(null)
        SafeWrite.flush()
        CaptionStore.forget()
        CaptionNative.forget()
        System.clearProperty("obsd.captions.lib")
        CaptionSettings.set(on = false, language = "en")
    }

    private fun library(path: String) = System.setProperty("obsd.captions.lib", path)

    /** files as long as the models, holding nothing */
    private fun emptyModels() = CaptionModel.british.parts.forEach { p -> RandomAccessFile(File(models, p.name), "rw").use { it.setLength(p.bytes) } }

    private fun clip(endMs: Long): Recording {
        ClipStore.startSession("s1")
        ClipStore.addClip("s1", Clip("c1", 0, endMs, createdAt = 2_000))
        return ClipStore.recordings.value.single()
    }

    /** the phone's part, played by this computer: [wav] is 16 kHz mono and is handed over as 48 kHz stereo, as decoded sound is */
    private inner class Computer(private val wav: ShortArray) : CaptionMaker.Phone {
        override val work: File = tmp.newFolder("work")
        override fun quiet() = true
        override fun roomInMemory() = true
        override suspend fun audio(r: Recording, clip: Clip, fromMs: Long, toMs: Long) = listOf(File("session") to 0L)
        override fun decode(file: File, fromMs: Double, toMs: Double, go: () -> Boolean) =
            ShortArray(((toMs - fromMs) * 48).toInt() * 2) { i ->
                val at = (fromMs * 16).toInt() + i / 2 / 3
                if (at < wav.size) wav[at] else 0
            }
    }

    private fun wav(file: File): ShortArray {
        val bytes = file.readBytes()
        var at = 12
        while (String(bytes, at, 4) != "data") at += 8 + ByteBuffer.wrap(bytes, at + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val data = ByteBuffer.wrap(bytes, at + 8, bytes.size - at - 8).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(data.remaining()) { data.get(it) }
    }

    @Test fun aRealClipGoesThroughTheRealLibraryToStoredLines() {
        val there = built != null && real != null && listOf("small.en.bin", "vad.bin", "gb.wav").all { File(real, it).isFile }
        if (!there) println("Skipped: the real captions run needs OBSD_CAPTIONS_HOST_LIB and OBSD_CAPTIONS_MODELS (src/test/cpp/CMakeLists.txt).")
        assumeTrue(there)
        library(built!!.path)
        val (main, vad) = CaptionModel.british.parts
        java.nio.file.Files.createSymbolicLink(File(models, main.name).toPath(), File(real, "small.en.bin").toPath())
        java.nio.file.Files.createSymbolicLink(File(models, vad.name).toPath(), File(real, "vad.bin").toPath())
        CaptionModel.forTests(models, null)
        val sound = wav(File(real, "gb.wav"))
        val r = clip(sound.size / 16L)
        CaptionMaker.on(Computer(sound))

        CaptionMaker.pass()

        assertEquals(null, CaptionMaker.failure("c1"))
        val made = CaptionStore.of("c1")!!
        made.lines.forEach { println("line ${it.fromMs} ${it.toMs} ${it.text}") }
        made.lines.flatMap { it.words }.forEach { assertTrue("${it.text} ${it.fromMs}..${it.toMs}", it.toMs >= it.fromMs) }
        assertTrue(made.lines.isNotEmpty())
        val said = made.lines.joinToString(" ") { it.text }.lowercase()
        assertTrue(said, "neighbour" in said && "colour" in said)
        assertEquals(CaptionState.Ready(made), CaptionMaker.state(r, r.clips.single()))
        SafeWrite.flush()
        CaptionStore.forget()
        CaptionStore.load(File(tmp.root, "captions"))
        assertEquals(made, CaptionStore.of("c1"))
    }

    @Test fun withoutTheLibraryItSaysSoAndDoesNotBlameTheMemory() {
        library(File(tmp.root, "no-such-library.so").path)
        emptyModels()
        CaptionModel.forTests(models, null)
        val r = clip(5_000)
        CaptionMaker.on(Computer(ShortArray(80_000)))
        CaptionMaker.pass()
        assertEquals(CaptionState.Failed("Captions can't run on this phone"), CaptionMaker.state(r, r.clips.single()))
        assertFalse(CaptionMaker.waitingForMemory)
        assertEquals(null, CaptionMaker.failure("c1"))
        assertTrue(CaptionNative.cantRun.value)
        // no work was begun, so nothing counts as a crash
        assertEquals(0, File(tmp.root, "work").list().orEmpty().size)
    }

    @Test fun aModelThatWillNotLoadIsCheckedAndOfferedAgain() {
        if (built == null) println("Skipped: needs OBSD_CAPTIONS_HOST_LIB.")
        assumeTrue(built != null)
        library(built!!.path)
        emptyModels()
        CaptionModel.forTests(models, null)
        val r = clip(5_000)
        CaptionMaker.on(Computer(ShortArray(80_000)))
        CaptionMaker.pass()
        assertEquals(CaptionState.NoModel(why = "The captions model was damaged"), CaptionMaker.state(r, r.clips.single()))
        assertFalse(CaptionMaker.waitingForMemory)
        assertFalse(File(models, CaptionModel.british.parts[0].name).exists())
    }

    // ------------------------------------------------------------- the download

    private class Prefs(val kept: HashMap<String, Any> = HashMap()) : SharedPreferences {
        override fun getAll() = kept
        override fun getString(key: String, def: String?) = kept[key] as String? ?: def
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, def: MutableSet<String>?) = kept[key] as MutableSet<String>? ?: def
        override fun getInt(key: String, def: Int) = kept[key] as Int? ?: def
        override fun getLong(key: String, def: Long) = kept[key] as Long? ?: def
        override fun getFloat(key: String, def: Float) = kept[key] as Float? ?: def
        override fun getBoolean(key: String, def: Boolean) = kept[key] as Boolean? ?: def
        override fun contains(key: String) = key in kept
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {}
        override fun edit() = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = also { kept[key] = value!! }
            override fun putStringSet(key: String, value: MutableSet<String>?) = also { kept[key] = value!! }
            override fun putInt(key: String, value: Int) = also { kept[key] = value }
            override fun putLong(key: String, value: Long) = also { kept[key] = value }
            override fun putFloat(key: String, value: Float) = also { kept[key] = value }
            override fun putBoolean(key: String, value: Boolean) = also { kept[key] = value }
            override fun remove(key: String) = also { kept.remove(key) }
            override fun clear() = also { kept.clear() }
            override fun commit() = true
            override fun apply() {}
        }
    }

    private val data = ByteArray(1_000) { (it % 251).toByte() }
    private fun pack(key: String) = CaptionModel.Pack(key, listOf(CaptionModel.Part("$key.bin", "https://example.org/$key", data.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) })))

    /** a network on mobile data; [hold] keeps a download waiting */
    private class Mobile(var served: ByteArray, val hold: java.util.concurrent.CountDownLatch? = null) : CaptionModel.Net {
        var asked = 0
        override fun online() = true
        override fun unmetered() = false
        override fun connect(url: URL): HttpURLConnection {
            asked++
            hold?.await()
            return object : HttpURLConnection(url) {
                override fun getResponseCode() = 200
                override fun getInputStream(): InputStream = ByteArrayInputStream(served)
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
            }
        }
    }

    @Test fun theWordToUseMobileDataIsOneDownloadsOwn() {
        val prefs = Prefs()
        val hold = java.util.concurrent.CountDownLatch(1)
        CaptionModel.forTests(models, prefs, Mobile(data, hold))
        val first = pack("first")
        val second = pack("second")
        CaptionModel.start(first, anyNetwork = true)
        CaptionModel.start(second, anyNetwork = false)
        assertEquals(true, prefs.getBoolean("first.anyNetwork", false))
        assertEquals(false, prefs.getBoolean("second.anyNetwork", false))
        hold.countDown()
        CaptionModel.settle()
        assertTrue(first.now.value.ready)
        assertTrue(second.now.value.mobile)
        // over: it isn't kept
        assertFalse(prefs.contains("first.anyNetwork"))
        assertFalse(prefs.contains("second.anyNetwork"))
        CaptionModel.start(second, anyNetwork = true)
        second.cancel()
        assertFalse(prefs.contains("second.anyNetwork"))
        CaptionModel.settle()
    }

    @Test fun aDamagedDownloadWaitsForThePersonAlsoAfterARestart() {
        val prefs = Prefs()
        val net = Mobile(data.copyOf().also { it[3] = 9 })
        CaptionModel.forTests(models, prefs, net)
        val first = pack("first")
        CaptionModel.start(first, anyNetwork = true)
        CaptionModel.settle()
        assertEquals("The download arrived damaged", first.now.value.why)
        // the app starts again
        val again = pack("first")
        CaptionModel.resume(listOf(again))
        CaptionModel.settle()
        assertEquals(1, net.asked)
        assertEquals("The download arrived damaged", again.now.value.why)
        assertTrue(again.now.value.damaged)
        // Try again
        net.served = data
        CaptionModel.start(again, anyNetwork = true)
        CaptionModel.settle()
        assertTrue(again.now.value.ready)
        assertFalse(prefs.contains("first.damaged"))
    }

    @Test fun aKeptModelThatHasChangedIsFoundOut() {
        CaptionModel.forTests(models, Prefs())
        val first = pack("first")
        File(models, "first.bin").writeBytes(data)
        assertFalse(CaptionModel.check(first))
        File(models, "first.bin").writeBytes(data.copyOf().also { it[0] = 7 })
        assertTrue(CaptionModel.check(first))
        assertTrue(first.now.value.damaged)
        assertFalse(File(models, "first.bin").exists())
    }

    // ------------------------------------------------------------- small things

    @Test fun nothingAskedForIsLostWhenAskedFromSeveralPlacesAtOnce() {
        CaptionMaker.on(null)
        val start = java.util.concurrent.CountDownLatch(1)
        val threads = (0 until 8).map { t -> Thread { start.await(); repeat(400) { CaptionMaker.again("$t-$it") } }.apply { start() } }
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(3_200, (0 until 8).sumOf { t -> (0 until 400).count { CaptionMaker.isAsked("$t-$it") } })
    }

    @Test fun aRefusedNotificationIsTriedAgainWhenTheAppIsInFront() {
        var allowed = false
        val said = ArrayList<String>()
        val keeper = dev.sharptalons.obsdirector.service.KeepInFront(
            { said += "start $it"; allowed }, { said += "update $it" }, { said += "stop" })
        keeper.working(0)
        keeper.working(10)
        assertEquals(listOf("start 0"), said)
        allowed = true
        keeper.front()
        keeper.working(20)
        keeper.front()
        keeper.working(null)
        assertEquals(listOf("start 0", "start 10", "update 20", "stop"), said)
    }
}
