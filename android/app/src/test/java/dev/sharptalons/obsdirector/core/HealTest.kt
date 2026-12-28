package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.Adts
import dev.sharptalons.obsdirector.ui.Line
import dev.sharptalons.obsdirector.ui.ListFilter
import dev.sharptalons.obsdirector.ui.RecTimes
import dev.sharptalons.obsdirector.ui.dateKey
import dev.sharptalons.obsdirector.ui.listLines
import dev.sharptalons.obsdirector.ui.listSessions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/** A phone as the first rescue left it: recordings named with the date and time apart, listed as made just now. */
class HealTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir by lazy { temp.newFolder("files") }

    private fun at(s: String) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(s)!!.time
    private val now = at("2026-12-27 12:00:00")

    @Test fun `the date and time are read wherever they stand in the name`() {
        val want = at("2026-03-07 18:15:09")
        for (n in listOf("2026-03-07 18-15-09.mkv", "[ 2026-03-07 ]    Harbour Talk part 3   [ 18-15-09 ].mp4", "Harbour 20260307 talk 18.15.09.mov",
            "2026_03_07 - x - 18_15_09.mkv", "{2026-03-07} talk (06-15-09 PM).mp4", "2026-03-07 6-15-09pm.mp4", "18-15-09 Harbour 2026-03-07.mkv"))
            assertEquals(n, want, Rescue.nameDate(n))
        assertEquals(at("2026-03-07 00:05:00"), Rescue.nameDate("2026-03-07 12-05-00 AM.mkv"))
        for (n in listOf("Harbour talk.mp4", "2026-13-07 18-15-09.mkv", "2026-02-30 10-00-00.mkv", "2026-03-07 25-00-00.mkv", "2026-03-07 13-00-00 PM.mkv",
            "2026-03-07.mkv", "18-15-09.mkv", "part 120260307 18-15-09.mkv")) assertNull(n, Rescue.nameDate(n))
        // an impossible one is passed over for a good one
        assertEquals(want, Rescue.nameDate("9999-99-99 2026-03-07 99-99-99 18-15-09.mkv"))
    }

    // ------------------------------------------------------------- the phone

    private fun put(path: String, bytes: ByteArray = byteArrayOf(1)) = File(dir, path).apply { parentFile!!.mkdirs(); writeBytes(bytes) }
    private fun sid(s: String) = "session-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(at(s))
    private fun session(begun: String, minutes: Int, clips: List<Clip> = emptyList()): Recording {
        val id = sid(begun)
        put("sessions/$id-000.aac", ByteArrayOutputStream().also { o -> repeat(100) { o.write(Adts.header(1, 48_000, 2)); o.write(0) } }.toByteArray())
        return Recording(id, at(begun), durationMs = minutes * 60_000L, session = true, rebuilt = true, clips = clips,
            segments = listOf(AudioSeg("$id-000.aac", 0, minutes * 60_000L)))
    }

    private val one = "[ 2026-03-07 ]   Harbour Talk part 1   [ 10-00-00 ].mp4"
    private val two = "[ 2026-03-07 ]   Harbour Talk part 2   [ 11-30-00 ].mp4"
    private val three = "[ 2026-03-14 ]   Harbour Talk part 3   [ 10-05-00 ].mp4"
    private val lost = "Harbour extra.mp4"
    private val lone = "[ 2026-02-01 ]   Harbour Talk trial   [ 09-00-00 ].mp4"

    /** a clip the rescue made from a list: times in the recording, made "now" */
    private fun listed(id: String, fromS: Long, lengthS: Long, number: Int, own: String = "") = Clip(id, fromS * 1000, (fromS + lengthS) * 1000,
        note = "note $id", number = number, createdAt = now, rebuilt = true, ownFile = own,
        ownFromMs = if (own.isEmpty()) 0 else maxOf(0, fromS - 10) * 1000, ownToMs = if (own.isEmpty()) 0 else (fromS + lengthS + 10) * 1000,
        guessed = listOf("sound", "tags", "name", "favourite"))
    private fun entry(file: String, vararg clips: Clip) = Recording(file, now, durationMs = clips.maxOf { it.endMs }, clips = clips.toList(), rebuilt = true)

    private fun own(id: String) = "${sid("2026-03-07 09:58:00")}-$id-${at("2026-03-07 13:00:00")}.m4a".also { put("clipaudio/$it") }

    private fun phone(): List<Recording> {
        // (clip "o" was made from its sound alone, its place in the session estimated)
        val estimated = Clip("o", 3_000_000, 3_030_000, createdAt = at("2026-03-07 13:00:00"), rebuilt = true, unplaced = true,
            ownFile = own("o"), ownFromMs = 2_990_000, ownToMs = 3_040_000, guessed = Rescue.GUESS)
        put("sent-lists.json", """{"$one":{"at":1,"sigs":{"o":"600000,630000,|4|Opening|"}}}""".toByteArray())
        return listOf(
            entry(one, listed("a", 1200, 40, 2), listed("b", 300, 30, 1)),
            entry(two, listed("c", 100, 20, 1, own("c"))),
            entry(three, listed("d", 60, 30, 1)),
            entry(lone, listed("e", 60, 30, 1)),
            entry(lost, listed("f", 60, 30, 1)),
            session("2026-03-07 09:58:00", 180, listOf(estimated)),
            session("2026-03-14 10:00:00", 60),
            session("2026-03-21 10:00:00", 30),
        )
    }

    private fun heal(list: List<Recording>) = Rescue.heal(dir, list, Deleted(), emptyMap())

    @Test fun `dates are put right and clips go into their sessions`() {
        put("clipaudio/x-f-${at("2026-02-20 10:00:00")}.m4a")
        val before = phone()
        val after = heal(before)
        assertEquals("nothing left to do the second time", after, heal(after))
        val by = after.flatMap { r -> r.clips.map { it.id to (r to it) } }.toMap()
        assertEquals("each clip once", listOf("a", "b", "c", "d", "e", "f", "o"), after.flatMap { it.clips }.map { it.id }.sorted())
        // the emptied entries went, those with no session stayed, dated by their name or as a marked guess
        assertEquals(setOf(sid("2026-03-07 09:58:00"), sid("2026-03-14 10:00:00"), sid("2026-03-21 10:00:00"), lone, lost), after.map { it.file }.toSet())
        assertEquals(at("2026-02-01 09:00:00"), after.first { it.file == lone }.startedAt)
        val guess = after.first { it.file == lost }
        assertTrue(guess.startGuessed)
        assertTrue("never now", guess.startedAt < at("2026-03-01 00:00:00"))
        // moved: same clip, its note, number and sound, in the session's time
        val (s, a) = by.getValue("a")
        assertEquals(sid("2026-03-07 09:58:00"), s.file)
        assertEquals(1_320_000, a.startMs); assertEquals(40_000, a.lengthMs); assertEquals("note a", a.note); assertEquals(2, a.number)
        assertEquals(at("2026-03-07 10:20:00"), a.createdAt)
        assertEquals(listOf("b", "o", "a", "c"), s.clips.map { it.id })
        assertEquals("the session now holds that recording", 1_320_000L, s.fromObsFile(one, 1_200_000))
        // nothing says how long the recordings were: none of the session's sound drops out of reach
        assertEquals(listOf(one to 92 * 60_000L, two to 180 * 60_000L), s.obs.map { it.file to it.toMs })
        val c = by.getValue("c").second
        assertNotNull(c.ownFile); assertEquals(92 * 60_000L + 100_000 + 0, c.startMs)
        assertEquals("its own sound goes with it", 10_000, c.startMs - c.ownFromMs)
        // the estimate gives way to the sent list's time, though the clip has a sound file of its own
        val o = by.getValue("o").second
        assertEquals(720_000, o.startMs); assertEquals(30_000, o.lengthMs)
        assertEquals(10_000, o.startMs - o.ownFromMs)
        assertEquals("Opening", o.note)
    }

    @Test fun `the PC's start for a file wins over its name`() {
        val after = Rescue.heal(dir, listOf(entry(lone, listed("e", 60, 30, 1))), Deleted(), mapOf(lone to at("2026-02-01 09:00:07")))
        assertEquals(at("2026-02-01 09:00:07"), after.single().startedAt)
        assertEquals(at("2026-02-01 09:01:07"), after.single().clips.single().createdAt)
    }

    @Test fun `what the person trimmed keeps its length and sound`() {
        val trimmed = Clip("t", 3_005_000, 3_020_000, createdAt = now, rebuilt = true, unplaced = true, ownFile = own("t"),
            ownFromMs = 2_990_000, ownToMs = 3_040_000, guessed = listOf("note"))
        put("sent-lists.json", """{"$one":{"at":1,"sigs":{"t":"600000,630000,|4|Opening|"}}}""".toByteArray())
        val c = heal(listOf(session("2026-03-07 09:58:00", 180, listOf(trimmed)))).single().clips.single()
        assertEquals(trimmed.startMs, c.startMs); assertEquals(trimmed.endMs, c.endMs); assertEquals(trimmed.ownFromMs, c.ownFromMs)
    }

    @Test fun `the whole list is newest first, each day once, each clip once, in time order in its session`() {
        put("clipaudio/x-f-${at("2026-02-20 10:00:00")}.m4a")
        val all = heal(phone())
        // as Director.obsRecordings works them out
        val obs = all.flatMap { r ->
            if (!r.session) listOf(ObsRecording(r.file, r.startedAt, r.durationMs, false))
            else r.obs.map { ObsRecording(it.file, r.startedAt + it.fromMs - it.fileStartMs, it.fileStartMs + it.toMs - it.fromMs, false) }
        }.groupBy { it.file }.map { (_, l) -> l.minByOrNull { it.startedAt }!!.copy(durationMs = l.maxOf { it.durationMs }) }.sortedByDescending { it.startedAt }
        val (sessions, loose) = listSessions(all, obs, emptyMap(), "me", now)
        fun rows(lines: List<Line>) = lines.filterIsInstance<Line.Row>().map { it.x.c.id }
        for (filter in listOf(ListFilter(), ListFilter(query = "note"), ListFilter(query = "clip"))) {
            val lines = listLines(sessions, loose, { true }, filter, { false }, false, recorded = obs.map { RecTimes(it.file, it.startedAt, it.durationMs) })
            val days = lines.filterIsInstance<Line.DayHead>().map { it.day }
            assertEquals(days.distinct(), days)
            assertEquals(days.sortedDescending(), days)
            assertEquals(rows(lines).distinct(), rows(lines))
            val heads = lines.mapNotNull { (it as? Line.Head)?.s?.at ?: (it as? Line.Match)?.at ?: (it as? Line.Loose)?.at }
            assertEquals(heads.sortedDescending(), heads)
            for (s in sessions) {
                val ids = lines.filterIsInstance<Line.Row>().filter { it.s?.id == s.id }.map { it.x }
                assertEquals(ids.map { it.r.startedAt + it.c.startMs }.sorted(), ids.map { it.r.startedAt + it.c.startMs })
            }
        }
        val lines = listLines(sessions, loose, { true }, ListFilter(), { false }, false)
        // the two recordings of one session are one card, its clips in its own order
        assertEquals(listOf(2), sessions.filter { "b" in it.clips.map { x -> x.c.id } }.map { it.files.size })
        assertEquals(listOf("d", "b", "o", "a", "c", "f", "e"), rows(lines))
        assertEquals(listOf("2026-03-21", "2026-03-14", "2026-03-07", "2026-02-20", "2026-02-01"), lines.filterIsInstance<Line.DayHead>().map { it.day })
        assertTrue(sessions.none { dateKey(it.at) == dateKey(now) })
    }
}
