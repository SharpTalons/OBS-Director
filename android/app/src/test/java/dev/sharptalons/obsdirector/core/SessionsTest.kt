package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.audio.SessionCapture
import dev.sharptalons.obsdirector.ui.Line
import dev.sharptalons.obsdirector.ui.ListFilter
import dev.sharptalons.obsdirector.ui.listLines
import dev.sharptalons.obsdirector.ui.listSessions
import dev.sharptalons.obsdirector.ui.silenceWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** When a session goes on, when two are one, and what the list shows of it. */
class SessionsTest {
    @get:Rule val temp = TemporaryFolder()
    private val min = 60_000L
    private val t0 = 1_800_000_000_000L
    private val a = "2027-01-03 10-00-00.mkv"

    private fun ended(length: Long = 20 * min, spans: List<ObsSpan> = listOf(ObsSpan(a, 0, length, 0))) =
        Recording("session-one", t0, length, session = true, obs = spans, lastAt = t0 + length)

    @Test fun backWithinTenMinutesIsTheSameSession() {
        val r = ended(spans = emptyList())
        assertEquals(r, Sessions.resumable(listOf(r), t0 + 30 * min, false, "", 0))
        assertNull("longer, and nothing recording", Sessions.resumable(listOf(r), t0 + 30 * min + 1, false, "", 0))
        // an older version's didn't note when it ended
        assertEquals(r.copy(lastAt = 0), Sessions.resumable(listOf(r.copy(lastAt = 0)), t0 + 25 * min, false, "", 0))
    }

    @Test fun whileTheSameRecordingRunsItGoesOnHoweverLongAway() {
        val r = ended()
        val back = t0 + 60 * min
        assertEquals(r, Sessions.resumable(listOf(r), back, true, a, 60 * min))
        assertNull("another recording", Sessions.resumable(listOf(r), back, true, "other.mkv", 60 * min))
        assertNull("the file began again under its old name", Sessions.resumable(listOf(r), back, true, a, 5 * min))
        assertNull("more has been recorded than time has passed", Sessions.resumable(listOf(r), back, true, a, 200 * min))
        assertNull("not recording", Sessions.resumable(listOf(r), back, false, a, 60 * min))
        assertNull("only the last session goes on", Sessions.resumable(listOf(r, ended(spans = emptyList()).copy(file = "session-two", lastAt = t0 + 45 * min)), back, true, a, 60 * min))
    }

    @Test fun theClockIsPutOnByTheTimeAway() {
        val spans = listOf(ObsSpan(a, 0, 20 * min, 0))
        // the file's time says it to the millisecond
        assertEquals(6 * min + 40, Sessions.awayMs(spans, 20 * min, 6 * min, true, a, 26 * min + 40))
        // OBS was paused meanwhile: the phone's own clock counts
        assertEquals(6 * min, Sessions.awayMs(spans, 20 * min, 6 * min, true, a, 22 * min))
        assertEquals(6 * min, Sessions.awayMs(spans, 20 * min, 6 * min, false, "", 0))
    }

    @Test fun aSessionOpenedAgainCarriesOnWithTheTimeAwayAsAGap() {
        val dir = temp.newFolder()
        File(dir, "session-one-004.aac").writeBytes(ByteArray(1))
        val r = ended().copy(segments = listOf(AudioSeg("session-one-001.aac", 19 * min, 20 * min)), envelope = List(6_000) { 0.5f },
            silence = Silence(fromMs = 19 * min, cutMs = min, files = listOf("session-one-000.aac")))
        val cap = SessionCapture("session-one", dir, saveAudio = false, r) {}
        assertEquals(20 * min, cap.posMs)
        cap.skip(6 * min)
        assertEquals(26 * min, cap.posMs)
        assertEquals(listOf(Gap(20 * min, 6 * min)), cap.away())
        assertEquals(listOf(Gap(20 * min, 6 * min)), cap.sessionGaps())
        val e = cap.envelope()
        assertEquals(26 * 600, e.size)
        assertTrue("what wasn't saved of the loudness isn't taken for silence", !Quiet.silent(e, 15 * min, 16 * min))
        assertTrue(Quiet.silent(e, 21 * min, 22 * min))
        assertEquals(r.obs, cap.spans())
    }

    private fun clip(id: String, at: Long) = Clip(id, at, at + min, createdAt = t0 + at)

    @Test fun theListSaysWhatWasLetGoAndWhenThePhoneWasAway() {
        val r = ended(100 * min).copy(clips = listOf(clip("a", 42 * min), clip("b", 70 * min)), away = listOf(Gap(50 * min, 14 * min), Gap(80 * min, 30_000)),
            segments = listOf(AudioSeg("s.aac", 40 * min, 90 * min)), silence = Silence(fromMs = 40 * min, toMs = 90 * min, cutMs = 180 * min, bytes = 172_900_000))
        val (cards, loose) = listSessions(listOf(r), emptyList(), emptyMap(), "Me")
        val s = cards.single()
        assertEquals("the shown start and length are what is kept", t0 + 40 * min, s.at)
        assertEquals(50 * min, s.lengthMs)
        assertEquals(2 * min to 3 * min, s.place(s.clips[0]))
        val lines = listLines(cards, loose, { true }, ListFilter(), { false }, true)
        assertEquals(listOf("3 h of silence removed, 173 MB saved"), lines.filterIsInstance<Line.Silence>().map { it.words })
        assertEquals(listOf("row a", "away", "row b"), lines.mapNotNull { when (it) { is Line.Row -> "row ${it.x.c.id}"; is Line.Away -> "away"; else -> null } })
        assertTrue("no hairline above the time away", lines.filterIsInstance<Line.Row>().first().last)
    }

    @Test fun silenceInWords() {
        assertNull(silenceWords(50_000, 1))
        assertEquals("1 h 30 min of silence removed, 86 MB saved", silenceWords(90 * min, 86_000_000))
        assertEquals("12 min of silence removed, under 1 MB saved", silenceWords(12 * min, 10))
    }

    @Test fun anEmptyLiveSessionHasACardOfItsOwnKind() {
        val live = Recording("session-live", t0, 12 * min, live = true, session = true)
        val (cards, loose) = listSessions(listOf(live), emptyList(), emptyMap(), "Me")
        val empty = listLines(cards, loose, { true }, ListFilter(), { false }, true, empty = "session-live")
        assertEquals(1, empty.filterIsInstance<Line.Empty>().size)
        assertTrue(empty.none { it is Line.Head || it is Line.RingFoot })
        assertTrue(listLines(cards, loose, { true }, ListFilter(), { false }, true).none { it is Line.Empty })
    }
}
