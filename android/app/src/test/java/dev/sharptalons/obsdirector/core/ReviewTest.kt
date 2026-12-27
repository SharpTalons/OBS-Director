package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.Adts
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ReviewTest {
    @get:Rule val temp = TemporaryFolder()
    private val json = Json { encodeDefaults = true }
    private val dir by lazy { temp.newFolder("files") }
    private val latch = CountDownLatch(1)

    @After fun free() { latch.countDown(); SafeWrite.onWrite = null; SafeWrite.flush() }

    private val s = "session-20261220-100000"
    private val obs = "2026-12-20 10-00-00.mkv"
    private val begun = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse("20261220-100000")!!.time
    private fun stamp(ms: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(ms))
    private fun put(path: String, text: ByteArray) = File(dir, path).apply { parentFile!!.mkdirs(); writeBytes(text) }
    private fun put(path: String, text: String) = put(path, text.toByteArray())
    private fun adts(seconds: Int) = ByteArrayOutputStream().also { o ->
        repeat(seconds * 48_000 / 1024) { o.write(Adts.header(1, 48_000, 2)); o.write(0) }
    }.toByteArray()

    private val lines = StringBuilder()
    private fun line(atS: Long, what: String) { lines.append(stamp(begun + atS * 1000)).append(" I ").append(what).append('\n'); put("logs/log.txt", lines.toString()) }
    private fun logClip(atS: Long, lengthS: Long) {
        line(atS, "clip: Clip started at $atS s of $s.")
        line(atS + lengthS, "clip: Clip ended; it began at $atS s.")
    }

    /** a session's sound, the zeroed broken list and the one-clip log: the rescue makes the clip from the log */
    private fun logOnly() {
        put("sessions/$s-000.aac", adts(1200))
        put("recordings.broken.json", ByteArray(100))
        put("recordings.json", "[]")
        logClip(700, 30)
    }

    private fun start() {
        ClipStore.init(dir)
        if (ClipStore.rescue.value.needed) assertTrue(RescueRun.local(dir, { null }))
        SafeWrite.flush()
    }

    private fun booth(id: String, fromS: Long, toS: Long, title: String, by: String = "Phone", n: Int = 3) =
        BoothClip(id, n, fromS * 1000, toS * 1000, emptyList(), title, emptyList(), by, "", "official", "", false, "")

    private fun connect(vararg clips: BoothClip) = assertTrue(RescueRun.withPc(dir, mapOf(obs to clips.toList()), "Phone"))

    private fun clips() = ClipStore.recordings.value.flatMap { it.clips }
    private fun again() { ClipStore.rescueAgain(); start() }

    // ------------------------------------------------------------- 1: old and new ids are one clip

    private fun joined(): Pair<Clip, Clip> {
        logOnly()
        start()
        val old = clips().single()
        put("recordings.json.1", json.encodeToString(ClipStore.recordings.value))
        connect(booth("real0001", 700, 730, "Prayer"))
        val new = clips().single()
        assertEquals("real0001" to old.id, new.id to new.was)
        return old to new
    }

    @Test fun anOlderCopyWithTheOldIdAddsNothing() {
        joined()
        again()
        assertEquals(listOf("real0001"), clips().map { it.id })
    }

    @Test fun theOldAndTheNewIdMatchEitherWayRound() {
        val old = Clip("old00001", 1000, 9000, guessed = listOf("note", "id"))
        val new = old.copy(id = "real0001", was = "old00001", note = "Prayer", guessed = emptyList())
        fun list(vararg c: Clip) = listOf(Recording(s, begun, session = true, clips = c.toList()))
        fun ids(base: List<Recording>, found: List<Recording>) = Rescue.merge(base, found, Deleted()).flatMap { r -> r.clips.map { it.id } }
        assertEquals(listOf("real0001"), ids(list(new), list(old)))
        assertEquals(listOf("real0001"), ids(list(old), list(new)))
        assertEquals(listOf("real0001"), ids(emptyList(), list(new) + list(old)))
        // a list that somehow has both already: nothing is taken away, and no id comes to stand twice
        assertEquals(listOf("old00001", "real0001"), ids(list(old, new), list(new)).sorted())
    }

    @Test fun aBackupWithTheOldIdAddsNothing() {
        joined()
        assertEquals(0, ClipStore.importClips(ListCopies.whole(File(dir, "recordings.json.1"))!!))
    }

    @Test fun deletingTheRenamedClipNotesBothIdsAndUndoTakesBothBack() {
        val (old, new) = joined()
        ClipStore.removeClip(s, new.id)
        assertEquals(setOf(new.id, old.id), ClipStore.deleted.clips)
        ClipStore.addClip(s, new)
        assertTrue(ClipStore.deleted.clips.isEmpty())
        ClipStore.removeClip(s, new.id)
        again()
        assertEquals(emptyList<Clip>(), clips())
    }

    @Test fun removingItsRecordingAndDeleteAllNoteBothIds() {
        val (old, new) = joined()
        ClipStore.removeRecording(s)
        assertTrue(ClipStore.deleted.clips.containsAll(setOf(new.id, old.id)))
        SafeWrite.flush()
        File(dir, "deleted.json").delete()
        put("recordings.json", json.encodeToString(listOf(Recording(s, begun, session = true, clips = listOf(new)))))
        ClipStore.init(dir)
        ClipStore.clearAll()
        assertTrue(ClipStore.deleted.clips.containsAll(setOf(new.id, old.id)))
    }

    // ------------------------------------------------------------- 2: trimmed on the PC

    @Test fun aClipTrimmedOnThePcByMoreThanTenSecondsIsStillTheOneTheLogKnew() {
        logOnly()
        start()
        connect(booth("real0001", 713, 725, "Prayer"))
        val c = clips().single()
        assertEquals(listOf("real0001", "Prayer"), listOf(c.id, c.note))
        assertEquals(713_000L to 725_000L, c.startMs to c.endMs)
    }

    @Test fun aClipMadeLongerOnThePcIsStillTheOne() {
        logOnly()
        start()
        connect(booth("real0001", 680, 760, "Prayer"))
        assertEquals(listOf("real0001"), clips().map { it.id })
    }

    @Test fun twoClipsInsideOneAreNotMergedIntoIt() {
        logOnly()
        start()
        val old = clips().single().id
        connect(booth("real0001", 700, 712, "One half"), booth("real0002", 715, 730, "Other half"))
        assertEquals("", clips().single { it.id == old }.note)
        assertEquals(3, clips().size)
    }

    @Test fun theClipThatStartsWithItWinsOverOneInsideIt() {
        logOnly()
        start()
        connect(booth("part0001", 712, 720, "A part"), booth("real0001", 701, 731, "Prayer"))
        assertEquals(setOf("real0001" to "Prayer", "part0001" to "A part"), clips().map { it.id to it.note }.toSet())
    }

    @Test fun someoneElsesClipInsideItOrOneOnlyTouchingItIsNotIt() {
        logOnly()
        start()
        val old = clips().single().id
        connect(booth("other001", 712, 720, "Theirs", by = "Other"), booth("real0002", 725, 760, "Next"))
        assertEquals("", clips().single { it.id == old }.note)
    }

    // ------------------------------------------------------------- 3 and 4: what reaches storage

    @Test fun aRescueIsNotDoneUntilItsOwnWriteIs() {
        logOnly()
        ClipStore.init(dir)
        SafeWrite.flush()
        val found = Rescue.run(dir, ClipStore.recordings.value, ClipStore.deleted)
        SafeWrite.urgent { latch.await(20, TimeUnit.SECONDS) }
        assertFalse(ClipStore.rescued(found, waitMs = 200))
        assertTrue(ClipStore.rescue.value.needed)
        assertFalse(ClipStore.loadedOk)
        latch.countDown()
        assertTrue(ClipStore.rescued(found))
        assertTrue(ClipStore.loadedOk)
    }

    @Test fun theNoteOfADeletionIsOnStorageBeforeTheListWithoutIt() {
        val c = Clip("aaaa1111", 1000, 9000)
        put("recordings.json", json.encodeToString(listOf(Recording(s, begun, session = true, clips = listOf(c)))))
        ClipStore.init(dir)
        SafeWrite.flush()
        val order = Collections.synchronizedList(ArrayList<String>())
        SafeWrite.onWrite = { order += it.name }
        SafeWrite.urgent { latch.await(20, TimeUnit.SECONDS) }
        // a save already waiting keeps its earlier turn
        ClipStore.update(s) { it.copy(durationMs = 1) }
        ClipStore.removeClip(s, c.id)
        latch.countDown()
        SafeWrite.flush()
        assertTrue("$order", order.indexOf("deleted.json") in 0 until order.indexOf("recordings.json"))
    }

    // ------------------------------------------------------------- 5: weaker sources stay correctable

    @Test fun whatTheLogAndTheOtherFilesSayTheirPcCanStillCorrect() {
        put("clipaudio/$s-aaaa1111-${begun + 141_000}.m4a", mp4(51_000))
        put("videos.json", """[{"obsFile":"$obs","clipId":"aaaa1111","job":"j","quality":"720","path":"/x","fromMs":100000,"toMs":140000,"name":"x clip 5.mp4"}]""")
        put("recordings.json", "[]")
        logClip(100, 40)
        line(200, "toast: Clip 5 – Typed earlier saved")
        start()
        val before = clips().single()
        assertEquals("Typed earlier" to 5, before.note to before.number)
        assertTrue("note" in before.guessed && "number" in before.guessed && "times" in before.guessed)
        connect(booth("aaaa1111", 105, 135, "The real note", n = 6))
        val c = clips().single()
        assertEquals("The real note" to 6, c.note to c.number)
        assertEquals(105_000L to 135_000L, c.startMs to c.endMs)
        assertTrue(c.guessed.isEmpty())
    }

    @Test fun anEmptyTitleOnThePcDoesNotWipeANoteAndWhatThePersonTypesStays() {
        put("clipaudio/$s-aaaa1111-${begun + 141_000}.m4a", mp4(51_000))
        put("videos.json", """[{"obsFile":"$obs","clipId":"aaaa1111","job":"j","quality":"720","path":"/x","fromMs":100000,"toMs":140000,"name":"x clip 5 – From the video.mp4"}]""")
        put("recordings.json", "[]")
        logClip(100, 40)
        start()
        connect(booth("aaaa1111", 100, 140, ""))
        assertEquals("From the video", clips().single().note)
        ClipStore.updateClip(s, clips().single().copy(note = "Mine"))
        connect(booth("aaaa1111", 100, 140, "Theirs"))
        assertEquals("Mine", clips().single().note)
    }

    private fun mp4(ms: Int): ByteArray {
        fun box(type: String, body: ByteArray) = java.nio.ByteBuffer.allocate(8 + body.size).putInt(8 + body.size).put(type.toByteArray()).put(body).array()
        return box("moov", box("mvhd", java.nio.ByteBuffer.allocate(20).putInt(0).putInt(0).putInt(0).putInt(1000).putInt(ms).array()))
    }

    // ------------------------------------------------------------- 6: a healthy start doesn't read the projects

    @Test fun aHealthyStartGoesByTheProjectsNames() {
        put("recordings.json", json.encodeToString(listOf(Recording(s, begun, session = true, clips = listOf(Clip("aaaa1111", 1, 9000))))))
        // named for the clip that is there; were it opened, it would seem to belong to none
        put("studio/${s}_aaaa1111_1-1a2b.json", """{"key":"$s|zzzz9999|1"}""")
        put("studio/${s}_aaaa1111-3c4d.json.tmp", "half")
        ClipStore.init(dir)
        assertTrue(ClipStore.loadedOk)
    }

    // ------------------------------------------------------------- 7: matching is quick

    @Test fun thirtyClipsInFiveHoursAreFoundInSeconds() {
        val random = java.util.Random(3)
        // loudness as sound has it: it wanders, with jitter on top
        var level = 0.5f
        val session = List(180_000) { level = (level + (random.nextFloat() - 0.5f) * 0.12f).coerceIn(0.05f, 0.95f); (level + (random.nextFloat() - 0.5f) * 0.3f).coerceIn(0f, 1f) }
        val places = List(30) { 1000 + it * 5900 + random.nextInt(50) to 100 + random.nextInt(2900) }
        val clips = places.map { (at, n) -> FloatArray(n) { (session[at + it] + (random.nextFloat() - 0.5f) * 0.04f).coerceIn(0f, 1f) } }
        val t = System.nanoTime()
        val found = clips.map { Rescue.match(session, it) }
        val seconds = (System.nanoTime() - t) / 1e9
        println("MATCH 30 clips x 5 h: $seconds s")
        assertEquals(places.map { it.first }, found)
        assertTrue("$seconds s", seconds < 5)
    }

    @Test fun aStretchHeardTwiceIsNotPlaced() {
        val random = java.util.Random(4)
        val part = List(600) { random.nextFloat() }
        val session = List(50_000) { random.nextFloat() } + part + List(30_003) { random.nextFloat() } + part + List(100) { random.nextFloat() }
        assertEquals(null, Rescue.match(session, part.toFloatArray()))
    }

    // ------------------------------------------------------------- 8: a new clip doesn't wait

    @Test fun aNewClipIsWrittenWhileOtherWorkIsStillGoing() {
        put("recordings.json", "[]")
        ClipStore.init(dir)
        SafeWrite.flush()
        // a long copy or sweep
        SafeWrite.after { latch.await(20, TimeUnit.SECONDS) }
        ClipStore.startSession(s)
        ClipStore.addClip(s, Clip("aaaa1111", 1000, 9000))
        val end = System.currentTimeMillis() + 3000
        while ("aaaa1111" !in File(dir, "recordings.json").readText() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertTrue("aaaa1111" in File(dir, "recordings.json").readText())
    }
}
