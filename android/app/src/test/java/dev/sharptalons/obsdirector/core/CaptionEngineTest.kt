package dev.sharptalons.obsdirector.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** The store, the listening loop, what a clip needs, and the download: everything round the native part. */
class CaptionEngineTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun word(text: String, from: Long, to: Long = from + 400) = CaptionWord(text, from, to)
    private fun line(id: String, vararg words: CaptionWord, edited: Boolean = false) =
        CaptionLine(id, words.first().fromMs - 80, words.last().toMs + 200, words.toList(), edited)
    private fun clip(start: Long, end: Long, id: String = "c1", skips: List<Skip> = emptyList(), createdAt: Long = 100) =
        Clip(id, start, end, skips = skips, createdAt = createdAt)
    private fun captions(vararg lines: CaptionLine, from: Long = 10_000, to: Long = 30_000) = Captions("c1", "en", from, to, lines.toList())

    // ------------------------------------------------------------- as the clip is cut

    @Test fun linesShowInPlayingTimeWithCutOutsTakenAway() {
        val c = captions(line("a", word("before", 9_000)), line("b", word("one", 11_000), word("two", 12_000), word("three", 16_000)),
            line("c", word("gone", 13_000)), line("d", word("after", 20_000)))
        val cut = clip(10_000, 30_000, skips = listOf(Skip(11_800, 15_000)))
        val shown = c.playing(cut)
        assertEquals(listOf("b", "d"), shown.map { it.id })
        // across the cut it stays one line; "two" was inside it
        assertEquals("one three", shown[0].text)
        assertEquals(920L, shown[0].fromMs)
        assertEquals(16_600L - 10_000 - 3_200, shown[0].toMs)
        assertEquals(20_000L - 10_000 - 3_200, shown[1].words[0].fromMs)
    }

    @Test fun aLineThatLostItsFirstWordStartsAtTheNext() {
        val c = captions(line("a", word("um", 10_000), word("hello", 11_000)))
        assertEquals(500L, c.playing(clip(10_500, 30_000)).single().fromMs)
    }

    @Test fun playingTimeAndBack() {
        val c = clip(10_000, 30_000, skips = listOf(Skip(12_000, 15_000)))
        assertEquals(2_000L, c.playingAt(13_000))
        assertEquals(5_000L, c.playingAt(18_000))
        assertEquals(18_000L, c.sessionAt(5_000))
        assertEquals(15_000L, c.sessionAt(2_000))
        assertEquals(30_000L, c.sessionAt(99_000))
    }

    // ------------------------------------------------------------- kept

    @Test fun captionsAreKeptAFileEachAndRemoved() {
        val folder = tmp.newFolder("captions")
        CaptionStore.forget()
        CaptionStore.load(folder)
        CaptionStore.save(captions(line("a", word("hello", 11_000))))
        CaptionStore.copy("c1", "c2")
        SafeWrite.flush()
        CaptionStore.forget()
        CaptionStore.load(folder)
        assertEquals("hello", CaptionStore.of("c2")!!.lines.single().text)
        CaptionStore.remove("c1")
        SafeWrite.flush()
        assertEquals(listOf("c2.json"), folder.list()!!.toList())
        CaptionStore.forget()
    }

    @Test fun theRestoreFileCarriesThemAndOneWithoutStillReads() {
        val recs = listOf(Recording("s1", 1, clips = listOf(clip(10_000, 30_000))))
        val had = captions(line("a", word("hello", 11_000)))
        val with = RestoreFile.unpack(RestoreFile.pack(RestoreFile.Contents(recs, captions = listOf(had)), 5).inputStream())!!
        assertEquals(listOf(had), with.captions)
        assertEquals(emptyList<Captions>(), RestoreFile.unpack(RestoreFile.pack(RestoreFile.Contents(recs), 5).inputStream())!!.captions)
    }

    @Test fun captionsGoWithAClipThatIsMovedButNotWithOneThatIsTrimmed() {
        val folder = tmp.newFolder("moved")
        CaptionStore.forget()
        CaptionStore.load(folder)
        CaptionStore.save(captions(line("a", word("hello", 11_000))))
        val before = clip(10_000, 30_000).copy(ownFile = "own.m4a", ownFromMs = 0, ownToMs = 40_000)
        fun follow(c: Clip) = CaptionStore.follow(listOf(Recording("s1", 1, clips = listOf(c))))
        follow(before)
        // Edit audio: the ends change, the sound stays where it was
        follow(before.copy(startMs = 12_000, endMs = 32_000))
        assertEquals(11_000L, CaptionStore.of("c1")!!.lines[0].words[0].fromMs)
        SafeWrite.flush()
        // kept over a restart, then the rescue finds where it really was
        CaptionStore.forget()
        CaptionStore.load(folder)
        val moved = Rescue.shifted(before, 5_000)
        follow(moved)
        follow(moved)
        val after = CaptionStore.of("c1")!!
        assertEquals(16_000L, after.lines[0].words[0].fromMs)
        assertEquals(15_000L to 35_000L, after.fromMs to after.toMs)
        assertNull(CaptionListen.need(moved, after, true, 0, false))
        // a new own copy is only taken note of
        follow(moved.copy(ownFile = "cut-again.m4a", ownFromMs = 9_000))
        assertEquals(16_000L, CaptionStore.of("c1")!!.lines[0].words[0].fromMs)
        CaptionStore.forget()
    }

    // ------------------------------------------------------------- what a clip needs

    @Test fun onlyNewClipsByThemselvesAndOlderOnesWhenAsked() {
        assertEquals(CaptionNeed.NEW, CaptionListen.need(clip(0, 9_000, createdAt = 200), null, true, 100, false))
        assertNull(CaptionListen.need(clip(0, 9_000, createdAt = 50), null, true, 100, false))
        assertEquals(CaptionNeed.NEW, CaptionListen.need(clip(0, 9_000, createdAt = 50), null, false, 100, true))
        assertNull(CaptionListen.need(clip(0, 9_000, createdAt = 200), null, false, 100, false))
        assertEquals(CaptionNeed.AGAIN, CaptionListen.need(clip(10_000, 30_000), captions(), true, 100, true))
    }

    @Test fun aClipThatGrewIsListenedToOnlyWhereItGrew() {
        val had = captions(from = 10_000, to = 30_000)
        assertNull(CaptionListen.need(clip(12_000, 28_000), had, true, 0, false))
        assertEquals(CaptionNeed.GROWN, CaptionListen.need(clip(10_000, 40_000), had, true, 0, false))
        assertEquals(listOf(28_000L to 40_000L), CaptionListen.ranges(clip(10_000, 40_000), had, CaptionNeed.GROWN))
        assertEquals(listOf(5_000L to 12_000L, 28_000L to 40_000L), CaptionListen.ranges(clip(5_000, 40_000), had, CaptionNeed.GROWN))
    }

    private fun work(vararg lines: CaptionLine, ranges: List<Pair<Long, Long>>) =
        CaptionWork("AGAIN", "es", ranges, ranges.last().second, ranges.size, "", lines.toList())

    @Test fun madeAgainKeepsEditedLinesAndGrowingChangesNothingThere() {
        val had = captions(line("a", word("old", 11_000)), line("b", word("mine", 15_000), edited = true))
        val fresh = work(line("x", word("new", 11_100)), line("y", word("other", 15_050)), ranges = listOf(10_000L to 30_000L))
        val again = CaptionListen.finished("c1", had, fresh, CaptionNeed.AGAIN, 9)
        assertEquals(listOf("new", "mine"), again.lines.map { it.text })
        assertEquals("es", again.language)
        val grown = CaptionListen.finished("c1", had, work(line("z", word("more", 33_000)), ranges = listOf(28_000L to 40_000L)), CaptionNeed.GROWN, 9)
        assertEquals(listOf("old", "mine", "more"), grown.lines.map { it.text })
        assertEquals("en", grown.language)
        assertEquals(10_000L to 40_000L, grown.fromMs to grown.toMs)
        val wanted = CaptionListen.wanted(had, CaptionNeed.GROWN)
        assertTrue(wanted(word("later", 31_000)) && !wanted(word("heard before", 29_000)))
        assertTrue(!CaptionListen.wanted(had, CaptionNeed.AGAIN)(word("over mine", 15_100)))
    }

    // ------------------------------------------------------------- the loop, with a listener made up

    /** speaks for a second from every 25 s; says which second of the session it was */
    private class Ear(val stopAt: Int = -1) : CaptionEar {
        var window = 0L
        val heard = ArrayList<Long>()
        override fun speech(sound: FloatArray) = (Math.floorMod(1_000 - window, 25_000L)..sound.size / 16L - 1_000 step 25_000)
            .map { it to it + 1_000 }
        override fun hear(sound: FloatArray, atMs: Long, language: String): Heard? {
            if (heard.size == stopAt) return null
            heard += atMs
            return Heard(0f, "en", listOf(HeardToken(atMs, atMs + 900, 0.9f, -0.1f, " at${atMs / 1000}".toByteArray())))
        }
    }

    private fun listen(start: CaptionWork, ear: Ear, saved: (CaptionWork) -> Unit = {}): CaptionWork? {
        var n = 0
        return CaptionListen.listen(start, ear, { a, b -> assertTrue(b - a <= 60_000); ear.window = a; FloatArray(((b - a) * 16).toInt()) },
            { true }, { true }, saved, { "n${n++}" })
    }

    @Test fun aLongClipIsListenedToAPieceAtATimeAndCarriesOnWhereItStopped() {
        val start = CaptionWork("NEW", "auto", listOf(0L to 200_000L), 0)
        val whole = Ear()
        val done = listen(start, whole)!!
        assertEquals((0L until 8).map { it * 25_000 + 750 }, whole.heard)
        assertEquals("en", done.language)
        assertEquals(8, done.lines.size)

        var kept = start
        assertNull(listen(start, Ear(stopAt = 3)) { kept = it })
        assertEquals(0, kept.tries)
        assertEquals(3, kept.lines.size)
        val rest = Ear()
        assertEquals(done.lines.map { it.text }, listen(kept, rest)!!.lines.map { it.text })
        assertEquals(5, rest.heard.size)
        assertTrue(CaptionListen.percent(kept) in 1..50)
    }

    @Test fun speechAtTheEdgeOfAWindowIsHeardOnceAndWhole() {
        val ear = object : CaptionEar {
            var from = 0L
            val heard = ArrayList<Pair<Long, Int>>()
            override fun speech(sound: FloatArray): List<Pair<Long, Long>> {
                val a = maxOf(0, 59_000 - from)
                val b = minOf(sound.size / 16L, 63_000 - from)
                return if (b > a) listOf(a to b) else emptyList()
            }
            override fun hear(sound: FloatArray, atMs: Long, language: String): Heard {
                heard += atMs to sound.size / 16
                return Heard(0f, "en", emptyList())
            }
        }
        CaptionListen.listen(CaptionWork("NEW", "en", listOf(0L to 120_000L), 0), ear,
            { a, b -> ear.from = a; FloatArray(((b - a) * 16).toInt()) }, { true }, { true }, {}, { "x" })
        assertEquals(listOf(58_750L to 4_550), ear.heard)
    }

    @Test fun onlyBritishEnglishIsSpeltTheBritishWay() {
        val ear = object : CaptionEar {
            override fun speech(sound: FloatArray) = listOf(1_000L to 2_000L)
            override fun hear(sound: FloatArray, atMs: Long, language: String) =
                Heard(0f, "en", listOf(HeardToken(1_000, 1_900, 0.9f, -0.1f, " color".toByteArray())))
        }
        fun heard(language: String) = CaptionListen.listen(CaptionWork("NEW", language, listOf(0L to 5_000L), 0), ear,
            { a, b -> FloatArray(((b - a) * 16).toInt()) }, { true }, { true }, {}, { "x" })!!.lines.single()
        assertEquals("colour", heard("en").text)
        assertEquals("color", heard("auto").text)
        assertEquals(heard("auto").words[0].fromMs, heard("en").words[0].fromMs)
    }

    // ------------------------------------------------------------- what a screen is told

    @Test fun theStateSaysWhereAClipIs() {
        fun state(c: Captions? = null, on: Boolean = true, supported: Boolean = true, ready: Boolean = true, asked: Boolean = false,
                  making: Int? = null, failed: String? = null, createdAt: Long = 200) = CaptionMaker.stateOf(clip(0, 9_000, createdAt = createdAt),
            c, on, 100, supported, CaptionModel.State(ready = ready, why = if (ready) null else "No internet"), asked, making, failed)
        assertEquals(CaptionState.Waiting(""), state())
        assertEquals(CaptionState.Off, state(on = false))
        assertEquals(CaptionState.Off, state(supported = false))
        assertEquals(CaptionState.Off, state(createdAt = 50))
        assertEquals(CaptionState.Waiting(""), state(createdAt = 50, asked = true))
        assertEquals(CaptionState.NoModel(why = "No internet"), state(ready = false))
        assertEquals(CaptionState.Making(40), state(making = 40))
        assertEquals(CaptionState.Failed("x"), state(failed = "x"))
        assertEquals(CaptionState.NoSpeech, state(captions(), on = false))
        val some = captions(line("a", word("hi", 11_000)))
        assertEquals(CaptionState.Ready(some), state(some, supported = false))
    }

    // ------------------------------------------------------------- the sound

    @Test fun soundIsBroughtDownToSixteenThousandAndGapsAreSilent() {
        val asked = ArrayList<String>()
        val sound = CaptionSound.read(listOf(File("a") to 0L, File("b") to 3_000L), 2_000, 4_000, { true }) { f, from, to, _ ->
            asked += "${f.name} ${from.toLong()} ${to.toLong()}"
            if (f.name == "b") null else ShortArray(((to - from) * 96).toInt()) { 16_384 }
        }!!
        assertEquals(listOf("a 2000 3000", "b 0 1000"), asked)
        assertEquals(32_000, sound.size)
        assertEquals(0.5f, sound[8_000], 0.01f)
        assertEquals(0f, sound[24_000], 0f)
    }

    // ------------------------------------------------------------- the download

    private class Server(val data: ByteArray, val range: String?, val honours: Boolean) : HttpURLConnection(URL("https://example.org/m")) {
        val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()?.takeIf { honours } ?: 0
        override fun getResponseCode() = if (from > 0) 206 else 200
        override fun getInputStream(): InputStream = ByteArrayInputStream(data, from, data.size - from)
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
    }

    private val data = ByteArray(200_000) { (it % 251).toByte() }
    private val part = CaptionModel.Part("m.bin", "https://example.org/m", data.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) })

    private fun fetch(honours: Boolean = true, has: ByteArray? = null, served: ByteArray = data, asked: MutableList<Long> = ArrayList()): File {
        val folder = tmp.newFolder()
        has?.let { File(folder, "m.part").writeBytes(it) }
        CaptionModel.fetch(part, File(folder, "m.part"), File(folder, "m.bin"),
            { _, from -> asked += from; Server(served, if (from > 0) "bytes=$from-" else null, honours) }, { true }, {})
        return File(folder, "m.bin")
    }

    @Test fun theDownloadCarriesOnFromWhereItStopped() {
        val asked = ArrayList<Long>()
        assertArrayEquals(data, fetch(has = data.copyOf(70_000), asked = asked).readBytes())
        assertEquals(listOf(70_000L), asked)
        // a server that starts again is taken at its word
        assertArrayEquals(data, fetch(honours = false, has = data.copyOf(70_000)).readBytes())
    }

    @Test fun aDamagedDownloadIsNeverUsed() {
        val bad = data.copyOf().also { it[5] = 99 }
        val e = runCatching { fetch(served = bad) }.exceptionOrNull()
        assertNotNull(e)
        assertEquals("The download arrived damaged", e!!.message)
    }

    @Test fun theReasonsAreInPlainWords() {
        assertEquals("No internet", CaptionModel.reason(false))
        assertEquals("Not enough room: 490 MB is needed", CaptionModel.noRoom())
    }
}
