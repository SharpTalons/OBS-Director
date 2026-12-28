package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.AudioSeg
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.ObsRecordingSync
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Recording
import dev.sharptalons.obsdirector.core.SessionSwap
import dev.sharptalons.obsdirector.core.Sync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every session the phone kept has its own card; an OBS recording gets one of its own only when no session holds it. */
class SessionCardsTest {
    private val t0 = 1_766_200_000_000L
    private val min = 60_000L
    private val a = "2026-12-20 10-00-00.mkv"
    private val b = "2026-12-20 11-00-00.mkv"
    private fun seg(len: Long) = listOf(AudioSeg("x.aac", 0, len))
    private fun clip(id: String, at: Long, n: Int = 0) = Clip(id, at, at + min, number = n, createdAt = t0 + at)
    private fun span(file: String, from: Long, to: Long, swapped: Boolean = false, fileStart: Long = 0) = ObsSpan(file, from, to, fileStart, swapped = swapped)
    private fun obsA(len: Long = 30 * min) = ObsRecording(a, t0, len, false)
    private val obsB = ObsRecording(b, t0 + 60 * min, 30 * min, false)

    private val one = Recording("session-one", t0, 196 * min, session = true, segments = seg(196 * min),
        obs = listOf(span(a, 10 * min, 17 * min)), clips = listOf(clip("c2", 100 * min, 2), clip("c1", 12 * min, 1)))

    @Test fun aSessionOfOneRecordingIsOneCardOfItsOwn() {
        val (cards, loose) = listSessions(listOf(one), listOf(obsA(7 * min)), mapOf(a to mapOf("c1" to OnList(5, "Ama"))), "Me")
        val s = cards.single()
        assertEquals("session-one", s.id); assertEquals(one, s.kept); assertNull(s.obs)
        assertEquals(listOf(a), s.files.map { it.file })
        assertEquals(196 * min, s.lengthMs)
        assertEquals("each clip once, in the session's order", listOf("c1", "c2"), s.clips.map { it.c.id })
        assertEquals("the booth's number where it has one", listOf(5, 2), s.clips.map { it.n })
        assertEquals(listOf(a, null), s.clips.map { it.file })
        assertEquals("its place in the recording, for its video", 2 * min, s.clips[0].inFile!!.startMs)
        assertEquals("its place in the session, for the sound", 12 * min to 13 * min, s.place(s.clips[0]))
        assertEquals("every clip by the time of day, recorded by OBS or not", listOf(timeOfDay(t0 + 12 * min), timeOfDay(t0 + 100 * min)), s.clips.map { it.clock })
        assertTrue(loose.isEmpty())
    }

    @Test fun severalRecordingsAreOneCardNumberedInItsOwnOrder() {
        val r = one.copy(obs = listOf(span(a, 0, 30 * min), span(b, 60 * min, 90 * min)), clips = listOf(clip("late", 70 * min, 1), clip("early", 5 * min, 1)))
        val s = listSessions(listOf(r), listOf(obsA(), obsB), mapOf(b to mapOf("late" to OnList(9, "Kofi"))), "Me").first.single()
        assertEquals(listOf(a, b), s.files.map { it.file })
        assertEquals(listOf(1, 2), s.clips.map { it.n })
        assertEquals(listOf("Me", "Kofi"), s.clips.map { it.by })
    }

    @Test fun aRecordingWithNoSessionToHoldItKeepsItsCard() {
        val gone = one.copy(file = "session-gone", segments = emptyList())
        val (cards, _) = listSessions(listOf(gone), listOf(obsA(7 * min)), emptyMap(), "Me")
        assertEquals(listOf(a), cards.map { it.id })
        assertEquals(listOf("c1"), cards.single().clips.map { it.c.id })
    }

    @Test fun aSessionWithoutSoundBesideOneWithKeepsItsClipsOnTheRecording() {
        val gone = Recording("session-gone", t0, 30 * min, session = true, obs = listOf(span(a, 0, 7 * min)), clips = listOf(clip("g", min)))
        val (cards, loose) = listSessions(listOf(one, gone), listOf(obsA(7 * min)), emptyMap(), "Me")
        assertEquals(setOf("session-one", a), cards.map { it.id }.toSet())
        assertEquals(listOf("g"), cards.single { it.id == a }.clips.map { it.c.id })
        assertTrue(loose.isEmpty())
    }

    @Test fun aSessionWithNothingToPlayAddsNoCardBesideTheOneThatHoldsItsRecording() {
        val empty = Recording("session-empty", t0, min, session = true, obs = listOf(span(a, 0, min)))
        assertEquals(listOf("session-one"), listSessions(listOf(one, empty), listOf(obsA(7 * min)), emptyMap(), "Me").first.map { it.id })
    }

    @Test fun theLiveSessionIsACardAndHoldsTheRecordingJustBegun() {
        val live = Recording("session-live", t0, 5 * min, live = true, session = true)
        val s = listSessions(listOf(live), listOf(ObsRecording(a, t0 + 4 * min, min, true)), emptyMap(), "Me").first.single()
        assertEquals("session-live", s.id); assertTrue(s.live)
        assertEquals(listOf(a), s.files.map { it.file })
    }

    @Test fun cardStartsAreTheSessions() {
        assertEquals(t0, cardStart(one, one.clips[0], listOf(ObsRecording(a, t0 + 10 * min, 7 * min, false))))
    }

    @Test fun theCardsLinesHaveOneSyncLineAndAClipListForEachRecording() {
        val r = one.copy(obs = listOf(span(a, 0, 30 * min), span(b, 60 * min, 90 * min)), clips = listOf(clip("late", 70 * min), clip("early", 5 * min)))
        val (cards, loose) = listSessions(listOf(r), listOf(obsA(), obsB), emptyMap(), "Me")
        val lines = listLines(cards, loose, { true }, ListFilter(), { false }, true)
        val keys = lines.map { it.key }
        assertEquals(1, keys.count { it == "sync-session-one" })
        assertEquals(listOf(a, b), lines.filterIsInstance<Line.SendLine>().map { it.file })
        assertEquals(keys.size, keys.toSet().size)
        assertEquals("1 recording · 2 clips", lines.filterIsInstance<Line.DayHead>().single().let { dayFacts(it.sessions, it.clips) })
        val none = listLines(cards, loose, { true }, ListFilter(), { false }, false).map { it.key }
        assertTrue("only-session-one" in none)
    }

    private fun line(r: Recording, syncs: Map<String, ObsRecordingSync> = emptyMap(), swap: SessionSwap.State? = null, connected: Boolean = true,
                     paused: String? = null, recording: String? = null) = swapLine(r, r.durationMs, syncs, swap, connected, paused, recording)

    private fun sync(state: String, done: Long = 0, total: Long = 0, taken: Boolean = false, matches: Boolean = true) =
        mapOf(a to ObsRecordingSync(a, state, done, total, token = "t", takenIn = taken, trackMatchesLive = matches))

    @Test fun theSyncLineSaysWhereOBSsSoundIs() {
        assertNull(line(one.copy(obs = emptyList())))
        line(one)!!.let { assertEquals("OBS's sound is on the PC", it.words); assertEquals(SwapAct.SYNC, it.act) }
        line(one, sync(Sync.FETCHING, 40, 100))!!.let { assertEquals("Getting OBS's sound… 40%", it.words); assertEquals(SwapAct.CANCEL, it.act); assertEquals(0.4f, it.progress!!, 0.001f) }
        assertEquals("Waiting for the PC", line(one, sync(Sync.WAITING_PC))!!.words)
        assertEquals("OBS's sound goes in when this session ends", line(one, sync(Sync.WANTED), recording = a)!!.words)
        assertEquals("OBS's sound goes in when this session ends", line(one, sync(Sync.SYNCED), SessionSwap.State.AfterSession)!!.words)
        line(one, sync(Sync.SYNCED), SessionSwap.State.Working(60))!!.let { assertEquals("Putting in OBS's sound… 60%", it.words); assertNull(it.act) }
        line(one, sync(Sync.SYNCED), SessionSwap.State.NoRoom(300))!!.let { assertEquals("Not enough room: free 300 MB", it.words); assertEquals(SwapAct.RETRY, it.act) }
        line(one, sync(Sync.SYNCED), SessionSwap.State.Failed(listOf(a), "no match"))!!.let {
            assertEquals("Couldn't line up OBS's sound, so it keeps the phone's", it.words); assertEquals(SwapAct.RETRY, it.act) }
        assertEquals(SwapAct.RETRY, line(one, sync(Sync.FAILED))!!.act)
        assertEquals("The PC no longer has OBS's sound", line(one, sync(Sync.GONE))!!.words)
    }

    @Test fun doneSaysWhichStretchWhenOnlyPart() {
        val some = one.copy(obs = listOf(span(a, 10 * min, 17 * min, swapped = true)))
        line(some, sync(Sync.SYNCED, taken = true))!!.let { assertEquals("OBS's sound is in for 7 of 196 min", it.words); assertNull(it.act) }
        val whole = one.copy(obs = listOf(span(a, 0, 196 * min - 20_000, swapped = true)))
        assertEquals("OBS's sound is in", line(whole)!!.words)
    }

    @Test fun aClipsLineIsAboutItsOwnPart() {
        val r = one.copy(obs = listOf(span(a, 10 * min, 17 * min, swapped = true), span(b, 60 * min, 90 * min)))
        fun words(c: Clip) = clipSoundLine(r, c, emptyMap(), null, true, null, null)?.words
        assertEquals("OBS's sound", words(clip("in", 12 * min)))
        assertEquals("Phone's sound", words(clip("other", 70 * min)))
        assertEquals("OBS and phone sound", words(clip("edge", 17 * min - 30_000)))
        assertNull("OBS didn't record it", words(clip("out", 40 * min)))
        assertEquals("OBS's sound", words(clip("old", 40 * min).copy(audioSource = "obs", repairedFile = "r.m4a")))
        assertEquals(SwapAct.SYNC, clipSoundLine(r, clip("other", 70 * min), emptyMap(), null, true, null, null)!!.act)
    }

    @Test fun thePlayersWordsFollow() {
        val r = one.copy(obs = listOf(span(a, 10 * min, 17 * min, swapped = true)))
        assertEquals("OBS sound", soundLabel(r, clip("in", 12 * min)))
        assertEquals("OBS and phone sound", soundLabel(r, clip("edge", 17 * min - 30_000)))
        assertEquals("Live sound", soundLabel(r, clip("out", 40 * min)))
        assertEquals("OBS sound", soundLabel(r, clip("old", 40 * min).copy(audioSource = "obs", repairedFile = "r.m4a")))
    }

    @Test fun theSwappedStretchesAreSaidForTheScreenReader() {
        val r = one.copy(obs = listOf(span(a, 12 * min, 60 * min, swapped = true), span(b, 60 * min, 100 * min + 10_000, swapped = true), span(a, 120 * min, 130 * min)))
        val got = swappedStretches(r)
        assertEquals(listOf(12 * min to 100 * min + 10_000), got)
        assertEquals("OBS sound from 0:12:00 to 1:40:10", swappedWords(got))
        assertNull(swappedWords(emptyList()))
    }

    @Test fun deletingSaysWhatGoesAndWhatStays() {
        assertEquals("Its 196 minutes of sound and its 2 clips are deleted from this phone. The recording stays on the PC.", deleteSessionWords(one, 1))
        assertEquals("Its 196 minutes of sound are deleted from this phone. The 2 recordings stay on the PC.", deleteSessionWords(one.copy(clips = emptyList()), 2))
        assertEquals("Its 196 minutes of sound and its 2 clips are deleted from this phone. OBS wasn't recording, so there is no other copy.", deleteSessionWords(one, 0))
        val short = one.copy(durationMs = 40_000)
        assertEquals("Its 1 minute of sound and its 2 clips are deleted from this phone. The recording stays on the PC.", deleteSessionWords(short, 1))
        assertEquals("Its 1 minute of sound is deleted from this phone. The recording stays on the PC.", deleteSessionWords(short.copy(clips = emptyList()), 1))
    }
}
