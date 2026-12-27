package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.Adts
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

class RescueTest {
    @get:Rule val temp = TemporaryFolder()
    private val json = Json { encodeDefaults = true }
    private val dir by lazy { temp.newFolder("files") }

    private val session = "session-20261220-100000"
    private val began = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse("20261220-100000")!!.time
    private val one = Clip("aaaa1111", 60_000, 90_000, note = "Opening", number = 1, name = "2026-12-20 10-00-00", createdAt = 5,
        tags = listOf("choir"), favourite = true, ownFile = "$session-aaaa1111-1797761000000.m4a", ownFromMs = 50_000, ownToMs = 100_000)
    private val two = Clip("bbbb2222", 200_000, 230_000, note = "Sermon", number = 2, name = "2026-12-20 10-00-00", createdAt = 6,
        ownFile = "$session-bbbb2222-1797761200000.m4a", ownFromMs = 190_000, ownToMs = 240_000)
    private val full = listOf(Recording(session, began, durationMs = 300_000, clips = listOf(one, two), session = true,
        segments = listOf(AudioSeg("$session-000.aac", 0, 149_994), AudioSeg("$session-001.aac", 149_994, 299_988))))

    private fun put(path: String, bytes: ByteArray) = File(dir, path).apply { parentFile!!.mkdirs(); writeBytes(bytes) }
    private fun put(path: String, text: String) = put(path, text.toByteArray())
    private fun list(recs: List<Recording>) = json.encodeToString(recs)

    private fun adts(frames: Int): ByteArray {
        val out = ByteArrayOutputStream()
        repeat(frames) { out.write(Adts.header(1, 48_000, 2)); out.write(0) }
        return out.toByteArray()
    }

    private fun m4a(ms: Long): ByteArray {
        fun box(type: String, body: ByteArray) = ByteArrayOutputStream().also { o ->
            DataOutputStream(o).run { writeInt(8 + body.size); writeBytes(type); write(body) }
        }.toByteArray()
        val mvhd = ByteArrayOutputStream().also { o ->
            DataOutputStream(o).run { writeInt(0); writeInt(0); writeInt(0); writeInt(1000); writeInt(ms.toInt()) }
        }.toByteArray()
        return box("ftyp", ByteArray(8)) + box("moov", box("mvhd", mvhd))
    }

    /** the sound an older version leaves on the phone: two pieces of 150 s and the two clips' own copies */
    private fun sound() {
        put("sessions/$session-000.aac", adts(7031))
        put("sessions/$session-001.aac", adts(7031))
        put("clipaudio/${one.ownFile}", m4a(40_000))
        put("clipaudio/${two.ownFile}", m4a(40_000))
    }

    private fun files() = dir.walkTopDown().filter { it.isFile && it.parentFile!!.name in listOf("sessions", "clipaudio", "studio", "repaired") }
        .map { it.path to it.length() }.toSet()

    private fun open(): List<Recording> {
        ClipStore.init(dir)
        SafeWrite.flush()
        return ClipStore.recordings.value
    }

    private fun rescue() {
        assertTrue(ClipStore.rescued(Rescue.run(dir, ClipStore.recordings.value, ClipStore.deleted)))
    }

    private fun clips() = ClipStore.recordings.value.flatMap { it.clips }.associateBy { it.id }

    /** every sweep the app has, as it runs them */
    private fun sweeps() {
        if (ClipStore.loadedOk) {
            Sweeps.clipAudio(File(dir, "clipaudio"), ClipStore.recordings.value, ClipStore.deleted, ClipStore.keep, emptySet())
            LoudnessFiles(File(dir, "loudness")).sweep(ClipStore.recordings.value, ClipStore.deleted.entries, ClipStore.keep)
        }
        ClipStore.pruneOldAudio(1)
        SafeWrite.flush()
    }

    // ---------------------------------------------------------- a list that can't be read

    private fun unreadable(content: ByteArray?) {
        sound()
        put("recordings.json.1", list(full))
        if (content != null) put("recordings.json", content)
        val before = files()
        val got = open()
        assertFalse(ClipStore.loadedOk)
        assertEquals("Opening", clips().getValue(one.id).note)
        assertEquals(2, got[0].clips.size)
        assertTrue(ClipStore.startNote!!.contains("couldn't be read"))
        if (content != null && content.isNotEmpty()) assertEquals(content.toList(), File(dir, "recordings.broken.json").readBytes().toList())
        sweeps()
        assertEquals(before, files())
        // remembered across a start, even though the list saved meanwhile reads
        ClipStore.ensure("2026-12-21 09-00-00.mkv", live = false)
        SafeWrite.flush()
        open()
        assertFalse(ClipStore.loadedOk)
        rescue()
        assertTrue(ClipStore.loadedOk)
        open()
        assertTrue(ClipStore.loadedOk)
        assertEquals(before, files())
    }

    @Test fun anEmptyListFile() = unreadable(ByteArray(0))
    @Test fun aZeroFilledListFile() = unreadable(ByteArray(4096))
    @Test fun aCutOffListFile() = unreadable(list(full).take(200).toByteArray())
    @Test fun aMissingListFile() = unreadable(null)

    @Test fun aFreshInstallIsTrusted() {
        assertTrue(open().isEmpty())
        assertTrue(ClipStore.loadedOk)
        assertNull(ClipStore.startNote)
    }

    @Test fun aListThatWasNeverReadIsNotEmptyForTheSweeps() {
        sound()
        open()
        assertFalse(ClipStore.loadedOk)
        sweeps()
        assertEquals(4, files().size)
    }

    // ---------------------------------------------------------- the short valid list saved after the loss

    @Test fun theShortListOfTheSecondStartDeletesNothingAndIsRescued() {
        sound()
        put("studio/p.json", """{"key":"$session|${one.id}|1","kind":"sound","clipStart":60000,"clipEnd":90000,"dirty":true}""")
        val later = Recording("session-20261226-090000", began + 500_000_000, durationMs = 5000, session = true)
        put("recordings.json", list(listOf(later)))
        val before = files()
        open()
        assertFalse(ClipStore.loadedOk)
        sweeps()
        assertEquals(before, files())
        rescue()
        val c = clips()
        assertEquals(setOf(one.id, two.id), c.keys)
        // the project gives its exact times; the other one's are estimated
        assertEquals(60_000L, c.getValue(one.id).startMs)
        assertEquals(90_000L, c.getValue(one.id).endMs)
        assertFalse(c.getValue(one.id).unplaced)
        assertTrue(c.getValue(two.id).unplaced)
        assertEquals("", c.getValue(two.id).note)
        assertEquals(two.ownFile, c.getValue(two.id).ownFile)
        assertTrue(ClipStore.recordings.value.any { it.file == session && it.segments.size == 2 && it.startedAt == began && it.rebuilt })
        assertTrue(ClipStore.recordings.value.any { it.file == later.file })
        assertEquals(1, ClipStore.rescue.value.gotRecordings)
        assertEquals(2, ClipStore.rescue.value.gotClips)
        sweeps()
        assertEquals(before, files())
        // and the next start has nothing to do
        val saved = File(dir, "recordings.json").readText()
        open()
        assertTrue(ClipStore.loadedOk)
        assertEquals(saved, File(dir, "recordings.json").readText())
    }

    // ---------------------------------------------------------- merge

    @Test fun mergeNeverReplaces() {
        val mine = full.map { r -> r.copy(clips = listOf(one.copy(note = "Mine now", startMs = 61_000))) }
        val got = Rescue.merge(mine, full, Deleted())
        assertEquals("Mine now", got[0].clips[0].note)
        assertEquals(61_000L, got[0].clips[0].startMs)
        assertEquals(2, got[0].clips.size)
        assertEquals(mine, Rescue.merge(mine, mine, Deleted()))
    }

    @Test fun aBetterSourceFillsOnlyWhatWasGuessedAndNotSinceChanged() {
        sound()
        open()
        rescue()
        // the person writes a note on one; the copy turns up later
        ClipStore.updateClip(session, clips().getValue(one.id).copy(note = "Typed since"))
        assertTrue(ClipStore.rescued(Rescue.merge(emptyList(), full, ClipStore.deleted), done = false))
        val c = clips().getValue(one.id)
        assertEquals("Typed since", c.note)
        assertEquals(60_000L, c.startMs)
        assertEquals(listOf("choir"), c.tags)
        assertTrue(c.favourite)
        assertTrue(c.guessed.isEmpty())
        assertFalse(c.unplaced)
    }

    @Test fun aClipWhoseCopyWasLostTrackOfGetsItBack() {
        sound()
        put("recordings.json", list(full.map { r -> r.copy(clips = r.clips.map { if (it.id == one.id) it.copy(ownFile = "") else it }) }))
        open()
        ClipStore.rescueAgain()
        rescue()
        assertEquals(one.ownFile, clips().getValue(one.id).ownFile)
        assertEquals("Opening", clips().getValue(one.id).note)
    }

    // ---------------------------------------------------------- each source alone

    private fun fromCopy(path: String) {
        put(path, list(full))
        put("recordings.json", "")
        open()
        rescue()
        assertEquals(listOf("Opening", "Sermon"), ClipStore.recordings.value[0].clips.map { it.note })
    }

    @Test fun fromThePreviousCopy() = fromCopy("recordings.json.1")
    @Test fun fromADailyCopy() = fromCopy("recordings.day-2026-12-20.json")
    @Test fun fromTheTmp() = fromCopy("recordings.json.tmp")
    @Test fun fromTheBrokenCopy() = fromCopy("recordings.broken.json")

    @Test fun wholeClipsComeOutOfACutOffList() {
        val text = list(full)
        val got = ListCopies.salvage(text.substring(0, text.indexOf(two.id) + 4))
        assertEquals(session, got.single().file)
        assertEquals(listOf(one), got.single().clips)
        val second = full + full.map { it.copy(file = "session-20261221-100000") }
        val cut = list(second)
        assertEquals(full[0], ListCopies.salvage(cut.substring(0, cut.length - 40) + "\u0000\u0000")[0])
    }

    @Test fun fromSessionSoundAlone() {
        put("sessions/$session-000.aac", adts(7031))
        put("sessions/$session-001.aac", adts(7031))
        put("sessions/$session-002.aac", ByteArray(0))
        open()
        rescue()
        val r = ClipStore.recordings.value.single()
        assertEquals(began, r.startedAt)
        assertEquals(full[0].segments, r.segments)
        assertEquals(299_988L, r.durationMs)
        assertTrue(File(dir, "sessions/$session-002.aac").exists())
    }

    @Test fun fromAClipsOwnCopyAloneItPlaysAndSitsUnderItsSession() {
        put("clipaudio/${one.ownFile}", m4a(40_000))
        open()
        rescue()
        val r = ClipStore.recordings.value.single()
        val c = r.clips.single()
        assertEquals(session, r.file)
        assertEquals(one.ownFile, c.ownFile)
        assertEquals(30_000L, c.endMs - c.startMs)
        assertEquals(c.startMs - 10_000, c.ownFromMs)
        assertTrue(c.unplaced && c.rebuilt && "sound" in c.guessed)
        assertEquals("", c.note)
    }

    @Test fun theLoudnessFindsTheExactPlace() {
        val random = java.util.Random(1)
        val session = List(3000) { random.nextFloat() }
        val clip = session.subList(1234, 1634).toFloatArray()
        assertEquals(1234, Rescue.match(session, clip))
        assertNull(Rescue.match(List(3000) { 0.2f }, FloatArray(400) { 0.2f }))
        assertNull(Rescue.match(session, FloatArray(400) { (it % 13) / 13f }))
    }

    @Test fun fromAStudioProjectWithoutTheClipsCopy() {
        put("sessions/$session-000.aac", adts(7031))
        put("studio/p.json", """{"key":"$session|cccc3333|1","kind":"sound","clipStart":20000,"clipEnd":30000,"name":"Project 1"}""")
        open()
        rescue()
        val c = clips().getValue("cccc3333")
        assertEquals(20_000L to 30_000L, c.startMs to c.endMs)
        assertEquals("", c.note)
    }

    @Test fun fromTheListThatWasSent() {
        put("clipaudio/${one.ownFile}", m4a(40_000))
        put("sent-lists.json", """{"2026-12-20 10-00-00.mkv":{"at":1,"clips":2,"ids":["${one.id}","dddd4444"],"sigs":{
            "${one.id}":"5000,35000,|1|Opening | again|choir","dddd4444":"100000,110000,101000-102000,|2|Gone sound|"}}}""")
        open()
        rescue()
        val c = clips().getValue(one.id)
        assertEquals("Opening | again", c.note)
        assertEquals(1, c.number)
        assertEquals(listOf("choir"), c.tags)
        assertEquals(30_000L, c.endMs - c.startMs)
        // no sound of it anywhere: its details still come back
        assertEquals("Gone sound", clips().getValue("dddd4444").note)
    }

    @Test fun fromTheVideosOnThePhone() {
        put("videos.json", """[{"obsFile":"2026-12-20 10-00-00.mkv","clipId":"eeee5555","job":"j","quality":"720","path":"/x",
            "fromMs":1000,"toMs":9000,"skips":[{"fromMs":2000,"toMs":3000}],"name":"2026-12-20 10-00-00 clip 4 – Drums.mp4"}]""")
        put("sessions/$session-000.aac", adts(7031))
        open()
        rescue()
        val c = clips().getValue("eeee5555")
        assertEquals("Drums", c.note)
        assertEquals(4, c.number)
        assertEquals(1000L to 9000L, c.startMs to c.endMs)
        assertEquals(listOf(Skip(2000, 3000)), c.skips)
    }

    @Test fun fromTheClipThatWasRunning() {
        put("sessions/$session-000.aac", adts(7031))
        put("running-clip.json", """{"session":"$session","startMs":100000,"name":"n","number":3}""")
        open()
        rescue()
        val c = clips().values.single()
        assertEquals(100_000L, c.startMs)
        assertEquals(3, c.number)
    }

    @Test fun thePcsListGivesTheDetailsByClipId() {
        sound()
        open()
        rescue()
        fun booth(id: String, n: Int, title: String, by: String) =
            BoothClip(id, n, 5_000, 35_000, emptyList(), title, listOf("choir"), by, "", "official", "", false, "")
        val pc = Rescue.pcHints(mapOf("2026-12-20 10-00-00.mkv" to listOf(booth(one.id, 7, "From the PC", "Phone"), booth("ffff6666", 8, "Someone else's", "Other"))), "Phone")
        assertTrue(ClipStore.rescued(Rescue.apply(dir, ClipStore.recordings.value, pc, ClipStore.deleted), done = false))
        val c = clips().getValue(one.id)
        assertEquals("From the PC", c.note)
        assertEquals(7, c.number)
        assertEquals(30_000L, c.endMs - c.startMs)
        assertFalse("sound" in c.guessed)
        assertFalse("ffff6666" in clips())
        assertEquals(1, ClipStore.recordings.value.sumOf { r -> r.clips.count { "sound" in it.guessed } })
    }

    // ---------------------------------------------------------- what the person deleted stays deleted

    @Test fun deleteAllDeletesAndNothingComesBack() {
        sound()
        put("recordings.json", list(full))
        put("videos.json", """[{"obsFile":"2026-12-20 10-00-00.mkv","clipId":"${one.id}","job":"j","quality":"720","path":"/x","fromMs":1,"toMs":900}]""")
        put("studio/p.json", """{"key":"$session|${two.id}|1","kind":"sound","clipStart":200000,"clipEnd":230000}""")
        open()
        put("recordings.broken.json", list(full))
        assertEquals(1, ClipStore.clearAll())
        SafeWrite.flush()
        assertTrue(File(dir, "sessions").list()!!.isEmpty())
        assertTrue(File(dir, "clipaudio").list()!!.isEmpty())
        assertTrue(ListCopies.all(dir).isEmpty())
        open()
        assertTrue(ClipStore.loadedOk)
        assertTrue(ClipStore.recordings.value.isEmpty())
        // even if the list is lost afterwards
        put("recordings.json", "")
        put("sessions/$session-000.aac", adts(100))
        open()
        rescue()
        assertTrue(ClipStore.recordings.value.isEmpty())
    }

    @Test fun aSingleDeleteIsNotUndoneByARescue() {
        sound()
        put("recordings.json", list(full))
        open()
        ClipStore.removeClip(session, one.id)
        SafeWrite.flush()
        // its own copy is still there (the app went before the sweep), and the copy of the list has it
        assertTrue(File(dir, "clipaudio/${one.ownFile}").exists())
        open()
        assertTrue(ClipStore.loadedOk)
        put("recordings.json", "")
        open()
        rescue()
        assertEquals(setOf(two.id), clips().keys)
        ClipStore.removeRecording(session)
        SafeWrite.flush()
        assertTrue(File(dir, "sessions").list()!!.isEmpty())
        put("recordings.json", "")
        open()
        rescue()
        assertTrue(ClipStore.recordings.value.isEmpty())
    }

    @Test fun undoPutsAClipBackForGood() {
        sound()
        put("recordings.json", list(full))
        open()
        ClipStore.removeClip(session, one.id)
        ClipStore.addClip(session, one)
        SafeWrite.flush()
        put("recordings.json", "")
        open()
        rescue()
        assertEquals(setOf(one.id, two.id), clips().keys)
    }

    // ---------------------------------------------------------- guards, copies, a healthy start

    @Test fun aSweepOfMostOfAFolderMovesNothing() {
        val files = (1..10).map { put("clipaudio/$session-id$it-1797761000000.m4a", "x") }
        Sweeps.clipAudio(File(dir, "clipaudio"), emptyList(), Deleted(), emptySet(), emptySet())
        assertTrue(files.all { it.exists() })
        // the person's own deletions go, however many
        Sweeps.clipAudio(File(dir, "clipaudio"), emptyList(), Deleted(clips = (1..10).map { "id$it" }.toSet()), emptySet(), emptySet())
        assertTrue(files.none { it.exists() })
    }

    @Test fun anEmptierListDoesNotReplaceAFullerCopy() {
        ListCopies.rotate(dir, full, 1_797_761_000_000)
        ListCopies.rotate(dir, full.map { it.copy(clips = emptyList()) }, 1_797_761_000_000 + 86_400_000)
        ListCopies.rotate(dir, emptyList())
        assertEquals(2, ListCopies.whole(ListCopies.previous(dir))!![0].clips.size)
        assertEquals(1, ListCopies.days(dir).size)
        repeat(10) { ListCopies.rotate(dir, full, 1_797_761_000_000 + (it + 2) * 86_400_000L) }
        assertEquals(7, ListCopies.days(dir).size)
    }

    @Test fun aHealthyStartChangesNothingAndIsQuick() {
        sound()
        put("recordings.json", list(full))
        put("loudness/$session.bin", byteArrayOf(1, 0, 0, 0, 1, 1, 1))
        File(dir, "recordings.json").setLastModified(began)
        val before = dir.walkTopDown().filter { it.isFile }.map { it.path to it.readBytes().toList() }.toSet()
        val t = System.nanoTime()
        ClipStore.init(dir)
        val ms = (System.nanoTime() - t) / 1_000_000
        SafeWrite.flush()
        assertTrue(ClipStore.loadedOk)
        assertNull(ClipStore.startNote)
        assertFalse(ClipStore.rescue.value.needed || ClipStore.rescue.value.askPc)
        assertEquals(began, File(dir, "recordings.json").lastModified())
        val after = dir.walkTopDown().filter { it.isFile }.map { it.path to it.readBytes().toList() }.toSet()
        assertTrue(after.containsAll(before))
        // all that is new is the copies of the list
        assertEquals(2, (after - before).size)
        assertTrue("$ms ms", ms < 2000)
    }

    @Test fun theLogPartHasNumbersOnly() {
        sound()
        put("recordings.json", list(full))
        open()
        val part = AppLog.recordingsPart(dir)
        assertTrue(part, "Entries: 1. Clips: 2." in part && "clipaudio: 2 files" in part && "recordings.json:" in part)
        assertFalse("Opening" in part || "Sermon" in part || session in part)
    }

    @Test fun whatSavingCosts() {
        // about what a long history's list comes to
        val big = (1..200).map { full[0].copy(file = "session-$it") }
        val text = list(big)
        fun time(job: () -> Unit) = (1..20).map { val t = System.nanoTime(); job(); (System.nanoTime() - t) / 1_000_000.0 }.sorted()[10]
        val plain = time { File(dir, "plain").writeText(text) }
        val safe = time { SafeWrite.text(File(dir, "safe"), text) }
        put("recordings.json", list(big))
        open()
        // what the caller waits, with the writing on its own thread
        val caller = time { ClipStore.update("session-1") { it.copy(durationMs = it.durationMs + 1) } }
        SafeWrite.flush()
        println("SAVE ${text.length / 1024} KB: plain $plain ms, safe $safe ms, caller waits $caller ms (medians of 20)")
        assertTrue(caller < 100)
        assertEquals(File(dir, "recordings.json").readText().isNotEmpty(), true)
    }
}
