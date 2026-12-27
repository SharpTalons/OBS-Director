package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.Adts
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A phone as one was left: the list zero-filled by a restart, then a valid list of only the session begun after it. */
class PhoneRescueTest {
    @get:Rule val temp = TemporaryFolder()
    private val json = Json { encodeDefaults = true }
    private val dir by lazy { temp.newFolder("files") }

    private val a = "session-20261213-100000"
    private val b = "session-20261220-100000"
    private val later = "session-20261227-101000"
    private val obsA = "2026-12-13 10-00-00.mkv"
    private val obsB = "2026-12-20 10-00-00.mkv"
    private fun begun(id: String) = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse(id.removePrefix("session-"))!!.time
    private fun stamp(ms: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(ms))

    private fun put(path: String, bytes: ByteArray) = File(dir, path).apply { parentFile!!.mkdirs(); writeBytes(bytes) }
    private fun put(path: String, text: String) = put(path, text.toByteArray())

    private fun adts(seconds: Int) = ByteArrayOutputStream().also { o ->
        repeat(seconds * 48_000 / 1024) { o.write(Adts.header(1, 48_000, 2)); o.write(0) }
    }.toByteArray()

    private fun m4a(ms: Long): ByteArray {
        fun box(type: String, body: ByteArray) = ByteArrayOutputStream().also { o ->
            DataOutputStream(o).run { writeInt(8 + body.size); writeBytes(type); write(body) }
        }.toByteArray()
        val mvhd = ByteArrayOutputStream().also { o ->
            DataOutputStream(o).run { writeInt(0); writeInt(0); writeInt(0); writeInt(1000); writeInt(ms.toInt()) }
        }.toByteArray()
        return box("moov", box("mvhd", mvhd))
    }

    private val random = java.util.Random(7)
    private val loudB = List(12_000) { random.nextFloat() }

    private fun own(session: String, id: String, cutAtS: Long, lengthMs: Long): String {
        val name = "$session-$id-${begun(session) + cutAtS * 1000}.m4a"
        put("clipaudio/$name", m4a(lengthMs))
        return name
    }

    private class LogLines(val of: PhoneRescueTest) {
        val text = StringBuilder()
        fun line(at: Long, what: String) { text.append(of.stamp(at)).append(" I ").append(what).append('\n') }
        fun session(id: String) = line(of.begun(id), "session: Session $id started.")
        fun clip(id: String, atS: Long, lengthS: Long?) {
            line(of.begun(id) + atS * 1000 + 300, "clip: Clip started at $atS s of $id.")
            if (lengthS != null) line(of.begun(id) + (atS + lengthS) * 1000 + 300, "clip: Clip ended; it began at $atS s.")
        }
    }

    private lateinit var clipA1: String
    private lateinit var clipA2: String
    private lateinit var clipB1: String
    private lateinit var clipB2: String

    private fun phone() {
        put("sessions/$a-000.aac", adts(300)); put("sessions/$a-001.aac", adts(300))
        for (i in 0 until 4) put("sessions/$b-%03d.aac".format(i), adts(300))
        put("sessions/$later-000.aac", adts(60))
        LoudnessFiles(File(dir, "loudness")).write(listOf(Recording(b, begun(b), envelope = loudB, session = true)))
        // cut as each clip ended: ten seconds before it, the clip, and about a second more
        clipA1 = own(a, "a1a1a1a1", 142, 51_000)
        clipA2 = own(a, "a2a2a2a2", 331, 41_000)
        // trimmed from 200..260 to 210..250 an hour later, and cut again
        clipB1 = own(b, "b1b1b1b1", 3600, 60_000)
        // made before the oldest log line still kept
        clipB2 = own(b, "b2b2b2b2", 547, 56_000)
        put("studio/one.json", """{"key":"$a|a1a1a1a1|1","kind":"sound","clipStart":100000,"clipEnd":140000,"dirty":true}""")
        put("studio/two.json", """{"key":"$b|b1b1b1b1|1","kind":"sound","clipStart":210000,"clipEnd":250000,"dirty":true}""")
        put("sent-lists.json", """{"$obsA":{"at":1,"clips":1,"ids":["a1a1a1a1"],"sigs":{"a1a1a1a1":"100000,140000,|1|Welcome|choir"}}}""")
        put("videos.json", """[{"obsFile":"$obsB","clipId":"b2b2b2b2","job":"j","quality":"720","path":"/x","fromMs":500000,"toMs":545000,"name":"2026-12-20 10-00-00 clip 2 – Reading.mp4"}]""")
        put("logs/log.1.txt", LogLines(this).apply {
            session(a); clip(a, 100, 40); clip(a, 300, 30)
        }.text.toString())
        put("logs/log.txt", LogLines(this).apply {
            session(b); clip(b, 200, 60)
            clip(b, 700, 30)       // no sound file of its own, and nothing else on the phone knows it
            clip(b, 900, 1)        // a tap by mistake
            clip(b, 1000, null)    // cancelled
        }.text.toString())
        put("recordings.broken.json", ByteArray(48_000))
        put("recordings.json", json.encodeToString(listOf(Recording(later, begun(later), durationMs = 59_000, session = true,
            segments = listOf(AudioSeg("$later-000.aac", 0, 59_989))))))
    }

    private fun theirs() = listOf("sessions", "clipaudio", "studio", "loudness", "logs").flatMap { File(dir, it).listFiles().orEmpty().toList() }
        .map { it.path to it.length() }.toSet() +
        listOf("sent-lists.json", "videos.json", "recordings.broken.json").map { File(dir, it).path to File(dir, it).length() }

    /** the session's loudness from where the clip's own copy begins */
    private fun loudness(f: File): FloatArray? = when (Rescue.ownName(f.name)?.clip) {
        "b1b1b1b1" -> loudB.subList(2000, 2600).toFloatArray()
        "b2b2b2b2" -> loudB.subList(4900, 5460).toFloatArray()
        else -> null
    }

    /** as the app starts: the list is read, then a rescue if one is needed */
    private fun start() {
        ClipStore.init(dir)
        sweeps()
        if (ClipStore.rescue.value.needed) assertTrue(RescueRun.local(dir, ::loudness))
        sweeps()
    }

    private fun sweeps() {
        if (ClipStore.loadedOk) {
            Sweeps.clipAudio(File(dir, "clipaudio"), ClipStore.recordings.value, ClipStore.deleted, ClipStore.keep, emptySet())
            LoudnessFiles(File(dir, "loudness")).sweep(ClipStore.recordings.value, ClipStore.deleted.entries, ClipStore.keep)
        }
        ClipStore.pruneOldAudio(10_000)
        SafeWrite.flush()
    }

    private fun connect() {
        fun booth(id: String, n: Int, fromS: Long, toS: Long, title: String, by: String = "Phone") =
            BoothClip(id, n, fromS * 1000, toS * 1000, emptyList(), title, listOf("choir"), by, "", "official", "", false, "")
        assertTrue(RescueRun.withPc(dir, mapOf(
            obsA to listOf(booth("a1a1a1a1", 1, 100, 140, "Welcome"), booth("a2a2a2a2", 2, 300, 330, "Notices")),
            obsB to listOf(booth("b1b1b1b1", 1, 210, 250, "Song"), booth("b2b2b2b2", 2, 500, 545, "Reading"),
                booth("b3realid", 3, 701, 731, "Prayer"), booth("zzzzzzzz", 4, 1100, 1130, "Somebody else's", "Other"))), "Phone"))
    }

    private fun byId() = ClipStore.recordings.value.flatMap { r -> r.clips.map { it.id to (r to it) } }

    private fun check(ids: List<String>) {
        val got = byId()
        assertEquals("every clip once", ids.sorted(), got.map { it.first }.sorted())
        for ((id, pair) in got) {
            val (r, c) = pair
            assertEquals(id, if (id.startsWith("a")) a else b, r.file)
            val plays = c.ownFile.isNotEmpty() && File(dir, "clipaudio/${c.ownFile}").isFile ||
                ClipCopy.covered(r.segments, c.startMs, c.endMs) { File(dir, "sessions/$it").isFile }
            assertTrue("$id plays", plays)
            assertEquals("", c.repairedFile)
        }
        assertTrue(ClipStore.recordings.value.any { it.file == later })
        val keeps = studioKeeps(ClipStore.recordings.value)
        assertTrue(keeps("$a|a1a1a1a1|1") && keeps("$b|b1b1b1b1|1"))
    }

    private fun at(id: String) = byId().toMap().getValue(id).second.let { it.startMs / 1000 to (it.endMs + 500) / 1000 }

    @Test fun thisPhone() {
        phone()
        val before = theirs()
        ClipStore.init(dir)
        assertFalse("not trusted before anything can delete", ClipStore.loadedOk)
        sweeps()
        assertEquals(before, theirs())

        start()
        assertTrue(ClipStore.loadedOk)
        val logged = byId().map { it.first }.single { it !in listOf("a1a1a1a1", "a2a2a2a2", "b1b1b1b1", "b2b2b2b2") }
        check(listOf("a1a1a1a1", "a2a2a2a2", "b1b1b1b1", "b2b2b2b2", logged))
        assertEquals(100L to 140L, at("a1a1a1a1"))
        assertEquals("placed by the log", 300L to 330L, at("a2a2a2a2"))
        assertEquals("the project knows it was trimmed", 210L to 250L, at("b1b1b1b1"))
        assertEquals(500L to 545L, at("b2b2b2b2"))
        assertEquals(700L to 730L, at(logged))
        assertFalse(byId().any { it.second.second.unplaced })
        assertEquals("Welcome", byId().toMap().getValue("a1a1a1a1").second.note)
        assertTrue(theirs().containsAll(before))
        // the broken list and the one-session list were put aside before anything was written
        assertTrue(File(dir, "rescue").list()!!.count { it.startsWith("recordings.json-") } == 1)
        assertTrue(File(dir, "rescue").list()!!.any { it.startsWith("recordings.broken.json-") })

        val saved = File(dir, "recordings.json").readText()
        start()
        assertEquals(saved, File(dir, "recordings.json").readText())

        connect()
        check(listOf("a1a1a1a1", "a2a2a2a2", "b1b1b1b1", "b2b2b2b2", "b3realid"))
        val c = byId().toMap().mapValues { it.value.second }
        assertEquals(listOf("Welcome", "Notices", "Song", "Reading", "Prayer"),
            listOf("a1a1a1a1", "a2a2a2a2", "b1b1b1b1", "b2b2b2b2", "b3realid").map { c.getValue(it).note })
        assertEquals(listOf(1, 2, 1, 2, 3), listOf("a1a1a1a1", "a2a2a2a2", "b1b1b1b1", "b2b2b2b2", "b3realid").map { c.getValue(it).number })
        assertEquals(701L to 731L, at("b3realid"))
        assertTrue(c.values.none { "sound" in it.guessed })

        val after = File(dir, "recordings.json").readText()
        start()
        connect()
        assertEquals(after, File(dir, "recordings.json").readText())
        assertTrue(theirs().containsAll(before))
    }

    @Test fun killedBeforeTheMarkerWentNothingIsDoubled() {
        phone()
        start()
        val ids = byId().map { it.first }.sorted()
        ClipStore.rescueAgain()
        start()
        assertEquals(ids, byId().map { it.first }.sorted())
    }

    @Test fun aClipFromTheLogThatWasDeletedStaysDeleted() {
        phone()
        start()
        val logged = byId().first { it.second.second.startMs == 700_000L }
        ClipStore.removeClip(b, logged.first)
        SafeWrite.flush()
        ClipStore.rescueAgain()
        start()
        assertFalse(byId().any { it.second.second.startMs == 700_000L })
    }

    // ---------------------------------------------------------- the signs, and what must be left alone

    @Test fun aBrokenListNeverRescuedIsASignOnItsOwnAndOnlyOnce() {
        put("recordings.json", "[]")
        put("recordings.broken.json", ByteArray(100))
        ClipStore.init(dir)
        assertFalse(ClipStore.loadedOk)
        assertTrue(RescueRun.local(dir, { null }))
        ClipStore.init(dir)
        assertTrue(ClipStore.loadedOk)
    }

    @Test fun loudnessOrAProjectOfNoEntryIsASign() {
        put("recordings.json", "[]")
        put("loudness/$a.bin", byteArrayOf(1, 0, 0, 0, 0))
        ClipStore.init(dir)
        assertFalse(ClipStore.loadedOk)
        File(dir, "loudness/$a.bin").delete()
        File(dir, "rescue-state.json").delete()
        put("studio/p.json", """{"key":"$a|a1a1a1a1|1","kind":"sound","clipStart":1,"clipEnd":9000}""")
        ClipStore.init(dir)
        assertFalse(ClipStore.loadedOk)
    }

    @Test fun aPieceWithNothingReadableIsNotTouched() {
        put("sessions/$a-000.aac", ByteArray(5000))
        put("sessions/$a-001.aac", adts(5) + ByteArray(300))
        put("recordings.json", json.encodeToString(listOf(Recording(a, begun(a), live = true, session = true))))
        put("recordings.broken.json", ByteArray(10))
        val sizes = File(dir, "sessions").listFiles()!!.associate { it.name to it.length() }
        ClipStore.init(dir)
        SafeWrite.flush()
        assertEquals(sizes, File(dir, "sessions").listFiles()!!.associate { it.name to it.length() })
        assertEquals(1, ClipStore.recordings.value.single().segments.size)
    }

    @Test fun aRescuedClipNeverPointsAtMendedSoundThatIsGone() {
        val c = Clip("a1a1a1a1", 1000, 9000, audioSource = "obs", repairedFile = "gone.m4a", repairedFromMs = 0, repairedToMs = 20_000, sourceChosen = true)
        put("sessions/$a-000.aac", adts(30))
        put("recordings.json.1", json.encodeToString(listOf(Recording(a, begun(a), session = true, clips = listOf(c),
            segments = listOf(AudioSeg("$a-000.aac", 0, 29_994))))))
        put("recordings.json", ByteArray(64))
        start()
        val got = ClipStore.recordings.value.single().clips.single()
        assertEquals("", got.repairedFile)
        assertFalse(got.obsCovers(1000, 9000))
        assertTrue("the choice stays, to be mended again", got.sourceChosen && got.audioSource == "obs")
    }

    // ---------------------------------------------------------- the log

    @Test fun aLostLinkOrAPauseLeavesTheLengthToTheSound() {
        put("logs/log.txt", LogLines(this).apply {
            clip(a, 10, 20)
            line(begun(a) + 100_300, "clip: Clip started at 100 s of $a.")
            line(begun(a) + 110_000, "link: Connection to the PC lost. Clip running: true.")
            line(begun(a) + 900_000, "clip: Clip ended; it began at 100 s.")
            line(begun(a) + 1_000_300, "clip: Clip started at 500 s of $a.")
            line(begun(a) + 1_005_000, "app: Started. OBS Director 0.40.0")
        }.text.toString())
        val log = RescueLog.read(dir)
        assertEquals(listOf(10_000L to 20_000L, 100_000L to null), log.clips.map { it.startMs to it.lengthMs })
    }

    @Test fun nothingFromBeforeADeleteAllAndNoSessionThatWasAutoDeleted() {
        put("logs/log.txt", LogLines(this).apply {
            clip(a, 10, 20)
            line(begun(a) + 50_000, "toast: 2 recordings deleted")
            clip(b, 10, 20)
            clip(later, 10, 20)
            line(begun(later) + 100_000, "store: Deleting $b: no clips, no OBS recording, older than 30 days.")
        }.text.toString())
        assertEquals(listOf(later), RescueLog.read(dir).clips.map { it.session })
    }
}
