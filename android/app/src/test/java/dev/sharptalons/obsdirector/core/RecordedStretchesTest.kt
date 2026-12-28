package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.ui.listSessions
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A rebuilt session whose OBS stretches were lost is part of its recording again, only where time and evidence agree. */
class RecordedStretchesTest {
    @get:Rule val temp = TemporaryFolder()
    private val dir by lazy { temp.newFolder("files") }
    private val min = 60_000L
    private fun at(s: String) = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).parse(s)!!.time
    private val id = "session-20261213-100000"
    private val start = at("20261213-100000")
    private val file = "2026-12-13 10-00-05.mkv"

    private fun session(minutes: Int = 18, obs: List<ObsSpan> = emptyList(), clips: List<Clip> = emptyList(), rebuilt: Boolean = true) =
        Recording(id, start, durationMs = minutes * min, session = true, rebuilt = rebuilt, obs = obs, clips = clips,
            segments = listOf(AudioSeg("$id-000.aac", 0, minutes * min)))

    private fun log(recording: (Int) -> Boolean, minutes: Int = 18) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        File(dir, "logs").mkdirs()
        File(dir, "logs/log.txt").writeText((1 until minutes).joinToString("") { m ->
            "${stamp.format(Date(start + m * min))} I alive: heap 40/512 MB. link CONNECTED, listening true, clip running false, " +
                "session $id (${m * 60} s), recording ${recording(m)}, monitor service true\n"
        })
    }

    private fun sent() = File(dir, "sent-lists.json").writeText("""{"$file":{"at":1,"clips":0,"ids":[]}}""")

    private fun heal(list: List<Recording>, starts: Map<String, Long> = emptyMap(), lengths: Map<String, Long> = emptyMap()) =
        Rescue.heal(dir, list, Deleted(), starts, lengths)

    private fun listed(list: List<Recording>): List<String> {
        val obs = list.flatMap { r -> r.obs.map { ObsRecording(it.file, start, it.toMs, false) } }.distinctBy { it.file }
        return listSessions(list, obs, emptyMap(), "Me").first.map { it.id }
    }

    /** the recordings each card holds */
    private fun held(list: List<Recording>): List<List<String>> {
        val obs = list.flatMap { r -> r.obs.map { ObsRecording(it.file, start, it.toMs, false) } }.distinctBy { it.file }
        return listSessions(list, obs, emptyMap(), "Me").first.map { s -> s.files.map { it.file } }
    }

    @Test fun withThePcNeverConnectedTheNameAndTheLogAgree() {
        sent(); log({ true })
        val healed = heal(listOf(session()))
        val span = healed.single().obs.single()
        assertEquals(file, span.file)
        assertEquals(5_000, span.fromMs)
        assertEquals(listOf(id), listed(healed))
        assertEquals(listOf(listOf(file)), held(healed))
        assertEquals("run twice, nothing changes", healed, heal(healed))
    }

    @Test fun nothingIsMadeWithoutEvidenceUntilThePcSaysIt() {
        sent()
        val before = listOf(session())
        assertEquals(before, heal(before))
        assertEquals(listOf(id), listed(before))
        val after = heal(before, mapOf(file to start + 5_000), mapOf(file to 17 * min))
        assertEquals(ObsSpan(file, 5_000, 5_000 + 17 * min, 0), after.single().obs.single())
        assertEquals(after, heal(after, mapOf(file to start + 5_000), mapOf(file to 17 * min)))
    }

    @Test fun thePcAloneIsEnough() {
        val healed = heal(listOf(session()), mapOf(file to start + 5_000), mapOf(file to 17 * min))
        assertEquals(listOf(id), listed(healed))
        assertEquals(listOf(listOf(file)), held(healed))
    }

    @Test fun aLogThatSaysNotRecordingKeepsTheSession() {
        sent(); log({ false })
        assertEquals(listOf(id), listed(heal(listOf(session()), mapOf(file to start + 5_000), mapOf(file to 17 * min))))
    }

    @Test fun twoRecordingsForOneTimeAreNoGuess() {
        val other = "2026-12-13 10-01-00.mkv"
        val healed = heal(listOf(session()), mapOf(file to start + 5_000, other to start + 60_000), mapOf(file to 17 * min, other to 16 * min))
        assertEquals(emptyList<ObsSpan>(), healed.single().obs)
    }

    @Test fun recordedForThreeOfThirtyEightMinutesItIsInTheRecordingAsAPlainListHasIt() {
        sent(); log({ it <= 3 }, 38)
        val healed = heal(listOf(session(38)))
        val span = healed.single().obs.single()
        assertEquals(true, span.toMs - span.fromMs in 3 * min..4 * min)
        assertEquals(listOf(id), listed(healed))
        assertEquals(listOf(listOf(file)), held(healed))
        // the rule itself, for a list that was never lost: a session with its sound keeps its card, recorded or not
        assertEquals(listOf(id), listed(listOf(session(38, rebuilt = false, obs = listOf(ObsSpan(file, 0, 3 * min, 0))))))
        assertEquals(listOf(id), listed(listOf(session(38, rebuilt = false))))
        assertEquals("a list that was never lost is not touched", listOf(session(38, rebuilt = false)), heal(listOf(session(38, rebuilt = false))))
    }

    @Test fun itsClipsAreInTheRecordingOnce() {
        val clip = Clip("c", 2 * min, 3 * min)
        val entry = Recording(file, start + 5_000, durationMs = 5 * min, rebuilt = true, clips = listOf(clip.copy(startMs = 2 * min - 5_000, endMs = 3 * min - 5_000)))
        val healed = heal(listOf(session(clips = listOf(clip)), entry), mapOf(file to start + 5_000), mapOf(file to 17 * min))
        assertEquals(1, healed.sumOf { r -> r.clips.count { it.id == "c" } })
        assertEquals(listOf(id), listed(healed))
        assertEquals(listOf(listOf(file)), held(healed))
    }
}
