package dev.sharptalons.obsdirector.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Silence let go at a session's ends, empty sessions removed and split ones joined, also when stopped between the steps. */
class SessionTidyTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var dir: File
    private val min = 60_000L
    private val t0 = 1_800_000_000_000L
    private val a = "2027-01-03 10-00-00.mkv"

    private class Killed : Error()

    private inner class Host : TidyHost {
        override val dir: File get() = this@SessionTidyTest.dir
        var time = t0 + 24 * 60 * min
        override fun now() = time
        var held = emptySet<String>()
        override fun busy(file: String) = file in held
        var unreadable = emptySet<String>()
        override fun silentFile(piece: File) = piece.name !in unreadable
        var removed = 0
        override fun removedEmpty() { removed++ }
        val moved = ArrayList<String>()
        override fun moved(from: String, into: String, clip: Clip, by: Long) {
            moved += "$from>$into ${clip.id} $by"
            CaptionStore.shift(clip, by)
            SwapProjects.joined(from, into, clip.id, by)
        }
        override fun settle() = kotlinx.coroutines.runBlocking { StudioProjects.flush() }
        var killAt = ""
        var seen: () -> Unit = {}
        override fun step(name: String) { if (name == killAt) { killAt = ""; seen(); throw Killed() } }
    }

    @Before fun start() {
        dir = temp.newFolder()
        ClipStore.init(dir)
        CaptionStore.forget()
        StudioProjects.initIn(File(dir, "studio"))
    }

    @After fun end() { SafeWrite.flush(); CaptionStore.forget() }

    /** a session of [minutes] one-minute pieces with sound in the minutes [loud], else [floor] */
    private fun session(minutes: Int, vararg loud: Int, id: String = "session-1", at: Long = t0, floor: Float = 0f) = Recording(
        id, at, minutes * min, session = true, lastAt = at + minutes * min,
        segments = (0 until minutes).map { k ->
            val name = "$id-%03d.aac".format(k)
            File(ClipStore.sessionsDir, name).writeBytes(ByteArray(1_000))
            AudioSeg(name, k * min, (k + 1) * min)
        },
        envelope = List(minutes * 600) { i -> if (i / 600 in loud && i % 600 in 100..500) 0.5f else floor },
    )

    private fun keep(vararg recs: Recording) = recs.sortedBy { it.startedAt }.forEach { r -> ClipStore.startSession(r.file); ClipStore.update(r.file) { r } }
    private fun now(id: String = "session-1") = ClipStore.recordings.value.first { it.file == id }
    private fun files() = ClipStore.sessionsDir.list()!!.map { it.substringAfterLast('-').substringBefore('.').toInt() }.sorted()
    private fun kept(id: String = "session-1") = now(id).segments.map { (it.startMs / min).toInt() }
    private fun restart() { SafeWrite.flush(); ClipStore.init(dir) }

    @Test fun silenceAtBothEndsGoesAndAboutAMinuteStays() {
        val clip = Clip("c", 5 * min + 5_000, 5 * min + 30_000)
        keep(session(12, 5, 6).copy(clips = listOf(clip)))
        SessionTidy(Host()).pass()
        SafeWrite.flush()
        // sound from 5:10 to 6:50
        assertEquals(listOf(4, 5, 6, 7), kept())
        assertEquals(listOf(4, 5, 6, 7), files())
        val r = now()
        assertEquals(Silence(4 * min, 8 * min, 8 * min, 8_000, r.silence!!.files), r.silence)
        assertEquals("times and loudness don't move", 12 * min, r.durationMs)
        assertEquals(7_200, r.envelope.size)
        assertEquals(clip.startMs to clip.endMs, r.clips.single().startMs to r.clips.single().endMs)
        restart()
        assertEquals(listOf(4, 5, 6, 7), kept())
    }

    @Test fun silenceInTheMiddleAndUnderClipsAndRecordingsIsKept() {
        keep(session(12, 2, 9))
        SessionTidy(Host()).pass()
        assertEquals((1..10).toList(), kept())
        keep(session(12, 10, id = "session-2", at = t0 + 100 * min).copy(clips = listOf(Clip("c", 2 * min + 20_000, 2 * min + 40_000)),
            obs = listOf(ObsSpan(a, 4 * min, 6 * min, 0))))
        SessionTidy(Host()).pass()
        assertEquals(listOf(2, 4, 5, 9, 10, 11), kept("session-2"))
    }

    @Test fun aFaintHissIsSilenceAndAnythingInDoubtIsKept() {
        val hiss = kotlin.math.sqrt(0.004f)
        assertTrue(Quiet.silent(List(600) { hiss }, 0, min))
        assertTrue(Quiet.silent(List(600) { 0.03f }, 0, min))
        assertFalse("not flat: faint sound", Quiet.silent(List(600) { if (it == 7) hiss else 0.03f }, 0, min))
        assertFalse("too loud for a hiss", Quiet.silent(List(600) { 0.1f }, 0, min))
        assertFalse("the loudness isn't known here", Quiet.silent(List(300) { 0f }, 0, min))
    }

    @Test fun soundThatCannotBeReadIsNeverTakenForSilence() {
        // its loudness says nothing is there, as one drawn again does for a piece that couldn't be read
        keep(session(12, 5), session(3, id = "session-2", at = t0 + 100 * min))
        SessionTidy(Host().apply { unreadable = setOf("session-1-001.aac", "session-2-000.aac") }).pass()
        assertEquals(listOf(1, 4, 5, 6), kept())
        assertEquals("nor is its session empty", 2, ClipStore.recordings.value.size)
    }

    @Test fun theSessionStillLikelyToGoOnKeepsItsEnd() {
        val host = Host()
        keep(session(12, 5))
        host.time = t0 + 12 * min + 5 * min
        SessionTidy(host).pass()
        assertEquals((4..11).toList(), kept())
    }

    @Test fun aBusySessionIsLeftAlone() {
        keep(session(12, 5))
        SessionTidy(Host().apply { held = setOf("session-1") }).pass()
        assertEquals(12, kept().size)
    }

    @Test fun stoppedBeforeTheFilesGoNothingIsLost() {
        val host = Host()
        keep(session(12, 5))
        host.killAt = "noted"
        host.seen = { assertEquals("every file is there still", 12, files().size) }
        runCatching { SessionTidy(host).pass() }
        restart()
        assertEquals(listOf(4, 5, 6), kept())
        SessionTidy(host).pass()
        assertEquals(listOf(4, 5, 6), files())
    }

    @Test fun aKilledLiveSessionDoesNotTakeTheLetGoPiecesBack() {
        val r = session(12, 5)
        val cut = r.segments.take(4)
        keep(Quiet.without(r, cut, 4_000).copy(live = true))
        restart()
        assertEquals((4..11).toList(), kept())
        assertFalse(Rescue.orphans(dir, ClipStore.recordings.value, Deleted(), emptySet()))
    }

    @Test fun anEmptySessionGoesOnceItIsOver() {
        val host = Host()
        keep(session(3))
        host.time = t0 + 3 * min + 9 * min
        SessionTidy(host).pass()
        assertEquals(1, ClipStore.recordings.value.size)
        host.time = t0 + 3 * min + 11 * min
        SessionTidy(host).pass()
        SafeWrite.flush()
        assertTrue(ClipStore.recordings.value.isEmpty())
        assertTrue(files().isEmpty())
        assertEquals(1, host.removed)
    }

    @Test fun anySoundClipOrRecordingKeepsASession() {
        keep(session(3, 1), session(3, id = "session-2", at = t0 + min * 30).copy(clips = listOf(Clip("c", 0, 5_000))),
            session(3, id = "session-3", at = t0 + min * 60).copy(obs = listOf(ObsSpan(a, 0, min, 0))),
            session(3, id = "session-4", at = t0 + min * 90).copy(rebuilt = true))
        SessionTidy(Host()).pass()
        assertEquals(4, ClipStore.recordings.value.size)
    }

    /** two sessions an older version made of one recording that began when the first did: back after 10 more minutes */
    private fun split(): Pair<Recording, Recording> {
        val one = session(3, 0, 1, 2, id = "session-1").copy(lastAt = 0, obs = listOf(ObsSpan(a, 0, 3 * min, 0)),
            clips = listOf(Clip("x", min, min + 5_000, note = "Welcome", favourite = true)))
        val two = session(2, 0, 1, id = "session-2", at = t0 + 14 * min).copy(lastAt = 0, obs = listOf(ObsSpan(a, 0, 2 * min, 14 * min)),
            clips = listOf(Clip("y", 30_000, 40_000, note = "Choir", ownFile = "session-2-y-1700000.m4a", ownFromMs = 20_000, ownToMs = 50_000)))
        return one to two
    }

    private fun assertJoined() {
        val r = ClipStore.recordings.value.single()
        assertEquals("session-1", r.file)
        assertEquals(16 * min, r.durationMs)
        assertEquals(listOf("Welcome", "Choir"), r.clips.map { it.note })
        assertTrue(r.clips[0].favourite)
        assertEquals("the same words", 14 * min + 30_000, r.clips[1].startMs)
        assertEquals(14 * min + 20_000, r.clips[1].ownFromMs)
        assertEquals(listOf(Gap(3 * min, 11 * min)), r.away)
        assertEquals(listOf(0L, 1, 2, 14, 15), r.segments.map { it.startMs / min })
        assertEquals("session-2-000.aac", r.segments[3].name)
        assertEquals(listOf(0L to 0L, 14 * min to 14 * min), r.obs.map { it.fromMs to it.fileStartMs })
        assertEquals(16 * 600, r.envelope.size)
    }

    private fun words() = CaptionStore.of("y")!!.lines.single().words.single().fromMs

    private fun followers() {
        CaptionStore.save(Captions("y", "en", 30_000, 40_000, listOf(CaptionLine("l", 31_000, 32_000, listOf(CaptionWord("Holy", 31_000, 32_000))))))
        StudioProjects.save(StudioProject("session-2|y|p1", StudioProject.SOUND, 30_000, 40_000, clip = "session-2|y", parts = listOf(VideoPart("", 30_000, 40_000))))
    }

    private fun assertFollowed() {
        assertEquals(14 * min + 31_000, words())
        val p = StudioProjects.all().single()
        assertEquals("session-1|y|p1" to "session-1|y", p.key to p.clip)
        assertEquals(14 * min + 30_000, p.parts.single().fromMs)
    }

    @Test fun sessionsSplitInOneRecordingAreJoined() {
        val (one, two) = split()
        keep(one, two)
        followers()
        val host = Host()
        SessionTidy(host).pass()
        restart()
        assertJoined()
        assertFollowed()
        assertFalse(File(dir, "join-note.json").exists())
        // once only
        host.moved.clear()
        SessionTidy(host).pass()
        assertTrue(host.moved.isEmpty())
    }

    @Test fun aJoinStoppedAtAnyStepIsFinished() {
        for (at in listOf("join noted", "joined")) {
            start()
            val (one, two) = split()
            keep(one, two)
            followers()
            val host = Host().apply { killAt = at }
            runCatching { SessionTidy(host).pass() }
            restart()
            SessionTidy(host).pass()
            SafeWrite.flush()
            assertJoined()
            assertFollowed()
        }
    }

    @Test fun whenItCannotBeToldNothingIsJoined() {
        val (one, two) = split()
        val other = two.copy(obs = listOf(ObsSpan("other.mkv", 0, 2 * min, 14 * min)))
        assertNull("another recording", Sessions.joinAt(one, other))
        assertNull("the file began again", Sessions.joinAt(one, two.copy(obs = listOf(ObsSpan(a, 0, 2 * min, 0)))))
        assertNull("they don't agree when it began", Sessions.joinAt(one, two.copy(startedAt = t0 + 60 * min)))
        assertNull("its loudness isn't all there", Sessions.joinAt(one, two.copy(envelope = emptyList())))
        assertNull("put together by a rescue", Sessions.joinAt(one.copy(rebuilt = true), two))
        assertEquals(14 * min, Sessions.joinAt(one, two))
    }
}
