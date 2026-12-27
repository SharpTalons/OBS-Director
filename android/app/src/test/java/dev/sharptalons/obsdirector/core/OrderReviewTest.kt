package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.ui.Line
import dev.sharptalons.obsdirector.ui.ListFilter
import dev.sharptalons.obsdirector.ui.listLines
import dev.sharptalons.obsdirector.ui.listSessions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

class OrderReviewTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir by lazy { temp.newFolder("files") }
    private val random = java.util.Random(11)
    private val sound = FloatArray(36_000) { random.nextFloat() }

    private fun at(s: String) = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).parse(s)!!.time
    private fun put(path: String, text: String = "x") = File(dir, path).apply { parentFile!!.mkdirs(); writeText(text) }

    private val file = "[ 2026-03-07 ]   Harbour Talk   [ 10-00-00 ].mp4"
    private val id = "session-20260307-100000"
    private val own = "$id-x-1772877600000.m4a"

    /** an hour's session with saved sound; its clip's estimated place has its own copy 10 s either side */
    private fun session(vararg clips: Clip): Recording {
        put("sessions/$id-000.aac"); put("clipaudio/$own")
        return Recording(id, at("2026-03-07 10:00:00"), durationMs = 3_600_000, session = true, rebuilt = true, clips = clips.toList(),
            segments = listOf(AudioSeg("$id-000.aac", 0, 3_600_000)))
    }

    private fun estimated(guessed: List<String> = Rescue.GUESS) = Clip("x", 110_000, 130_000, rebuilt = true, unplaced = true, ownFile = own,
        ownFromMs = 100_000, ownToMs = 140_000, guessed = guessed)

    private fun sent() = put("sent-lists.json", """{"$file":{"at":1,"sigs":{"x":"600000,620000,|1|Opening|"}}}""")
    /** where the own copy really is in the session */
    private val found: (File) -> FloatArray? = { sound.copyOfRange(4000, 4400) }

    private fun store(r: Recording) {
        put("recordings.json", "[]")
        ClipStore.init(dir)
        ClipStore.swap(ClipStore.recordings.value, listOf(r))
    }
    private fun now() = ClipStore.recordings.value.single()
    private fun place(r: Recording) = Waveforms.place(dir, r, sound.asList(), found).clips.single()

    // 1 ------------------------------------------------------------

    @Test fun `times the person changes are no longer an estimate`() {
        store(session(estimated()))
        ClipStore.updateClip(id, now().clips.single().copy(startMs = 112_000, endMs = 130_000))
        val c = now().clips.single()
        assertFalse(c.unplaced)
        assertFalse("times" in c.guessed)
        assertTrue("it still plays what it was trimmed by", c.fromOwn)
        sent()
        for (after in listOf(Rescue.heal(dir, listOf(now()), Deleted(), emptyMap()).single().clips.single(), place(now())))
            assertEquals(Triple(112_000L, 130_000L, 100_000L), Triple(after.startMs, after.endMs, after.ownFromMs))
    }

    @Test fun `an estimate trimmed under the version before stays where the person put it`() {
        sent()
        // as 0.41.0 left it: "times" gone from what was guessed, still marked as estimated. Same length as the PC has it
        val mine = estimated(Rescue.GUESS - "times" - "sound").copy(startMs = 113_000, endMs = 133_000)
        val healed = Rescue.heal(dir, listOf(session(mine)), Deleted(), emptyMap()).single()
        val bare = Rescue.heal(dir, listOf(session(mine.copy(guessed = emptyList()))), Deleted(), emptyMap()).single()
        for (c in listOf(healed.clips.single(), place(healed), bare.clips.single(), place(bare)))
            assertEquals(Triple(113_000L, 133_000L, 100_000L), Triple(c.startMs, c.endMs, c.ownFromMs))
    }

    @Test fun `an estimate a PC gave the rest of still finds its place`() {
        // as 0.41.0 left one after the PC's list: nothing of it guessed any more, sitting exactly where the estimate put it
        sent()
        val c = Rescue.heal(dir, listOf(session(estimated(emptyList()))), Deleted(), emptyMap()).single().clips.single()
        assertEquals(600_000, c.startMs)
    }

    // 2 ------------------------------------------------------------

    @Test fun `sound is matched outside the list's lock, and a change made meanwhile is kept`() {
        store(session(estimated()).copy(envelope = sound.asList()))
        var free = false
        Waveforms.placeIn(dir, id) { f ->
            val other = Thread { ClipStore.updateClip(id, now().clips.single().copy(note = "typed meanwhile")) }
            other.start(); other.join(2_000)
            free = !other.isAlive
            found(f)
        }
        assertTrue("the list was locked while the sound was read", free)
        assertEquals("typed meanwhile", now().clips.single().note)
    }

    @Test fun `what was worked out from an older list isn't put over a newer one`() {
        store(session(estimated()))
        val was = ClipStore.recordings.value
        ClipStore.updateClip(id, now().clips.single().copy(note = "newer"))
        assertFalse(ClipStore.swap(was, was.map { it.copy(durationMs = 1) }))
        assertEquals("newer", now().clips.single().note)
    }

    @Test fun `nothing changed, nothing saved`() {
        store(session(estimated()).copy(envelope = sound.asList()))
        val ticket = ClipStore.ticket
        Waveforms.placeIn(dir, id) { null }
        assertEquals(ticket, ClipStore.ticket)
    }

    // 3 ------------------------------------------------------------

    @Test fun `a session too short to draw is done once`() {
        store(session().copy(segments = listOf(AudioSeg("$id-000.aac", 0, 60))))
        assertTrue(Waveforms.draw(dir, now(), { null }) { true })
        assertEquals(emptyList<Recording>(), Waveforms.wanted(ClipStore.recordings.value, dir))
    }

    // 4 ------------------------------------------------------------

    @Test fun `the time beside the date counts, not one in the title`() {
        val want = at("2026-03-07 18:15:09")
        for (n in listOf("[ 2026-03-07 ]  Ep 12-30-00 Talk  [ 18-15-09 ].mp4", "( 2026-03-07 ) [ 12-30-00 ] ( 18-15-09 ).mp4",
            "Talk 12-30-00 2026-03-07 18-15-09.mp4", "Talk 12-30-00 about 18-15-09 2026-03-07.mp4", "2026-03-07 Ep 12-30-00 Talk 18-15-09.mp4"))
            assertEquals(n, want, Rescue.nameDate(n))
    }

    @Test fun `a name alone never takes a clip into a session whose sound doesn't reach it`() {
        val clip = Clip("x", 2_000_000, 2_020_000, rebuilt = true, ownFile = own, ownFromMs = 1_990_000, ownToMs = 2_030_000, guessed = listOf("sound"))
        // the session's sound stops after ten minutes, its length says an hour
        val short = session().copy(segments = listOf(AudioSeg("$id-000.aac", 0, 600_000)))
        val entry = Recording(file, at("2026-03-07 10:00:00"), durationMs = 2_020_000, rebuilt = true, clips = listOf(clip))
        val after = Rescue.heal(dir, listOf(entry, short), Deleted(), emptyMap())
        assertEquals(listOf("x"), after.first { it.file == file }.clips.map { it.id })
        assertTrue(after.first { it.file == id }.clips.isEmpty())
    }

    // 5 ------------------------------------------------------------

    @Test fun `a search lists clips outside any recording newest first`() {
        val r = Recording("s", at("2026-03-07 10:00:00"), clips = listOf(Clip("old", 0, 1000, note = "n", createdAt = at("2026-03-07 10:00:00")),
            Clip("new", 5000, 6000, note = "n", createdAt = at("2026-03-07 11:00:00"))), session = true, live = true)
        val (sessions, loose) = listSessions(listOf(r), emptyList(), emptyMap(), "me")
        for (filter in listOf(ListFilter(), ListFilter(note = true)))
            assertEquals(listOf("new", "old"), listLines(sessions, loose, { true }, filter, { false }, false).filterIsInstance<Line.Row>().map { it.x.c.id })
    }
}
