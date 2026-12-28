package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.Skip
import dev.sharptalons.obsdirector.core.ClipLists
import dev.sharptalons.obsdirector.core.AudioSeg
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Recording
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLogicTest {
    private val off = VideoFacts(canExtract = true, controller = true)

    // ---------------------------------------------------------------- the video card: the first state that fits

    @Test fun noCardWithoutARecordingOrAVideo() {
        assertNull(videoCard(VideoFacts(canExtract = false, controller = true)))
        assertEquals(VideoStep.ON_PHONE, videoCard(VideoFacts(canExtract = false, controller = true, onPhone = true))!!.step)
    }

    @Test fun noneOffersExtractToTheControllerAndAskToAListener() {
        val c = videoCard(off)!!
        assertEquals(VideoStep.NONE, c.step); assertEquals(VideoAct.EXTRACT, c.act); assertEquals("Extract video using clip", c.buttonName)
        assertEquals("No video yet", c.short)
        val l = videoCard(off.copy(controller = false))!!
        assertEquals(VideoAct.ASK, l.act); assertEquals("Ask the booth", l.button); assertEquals("Ask the booth for the video", l.buttonName)
    }

    @Test fun everyStateInItsOrder() {
        assertEquals(VideoStep.DOWNLOADING, videoCard(off.copy(downloading = true, downloadFraction = 0.37f, job = "failed", onPhone = true, soundChanged = true))!!.step)
        assertEquals(VideoStep.CHANGED, videoCard(off.copy(onPhone = true, soundChanged = true, job = "failed"))!!.step)
        assertEquals(VideoStep.FAILED, videoCard(off.copy(job = "failed", error = "the recording ended early"))!!.step)
        assertEquals(VideoStep.FAILED, videoCard(off.copy(job = "missing"))!!.step)
        assertEquals(VideoStep.EXTRACTING, videoCard(off.copy(job = "cutting", progress = 0.45))!!.step)
        assertEquals(VideoStep.WAITING, videoCard(off.copy(job = "waiting"))!!.step)
        assertEquals(VideoStep.COMING, videoCard(off.copy(wanted = true))!!.step)
        assertEquals(VideoStep.READY, videoCard(off.copy(job = "done"))!!.step)
        assertEquals(VideoStep.ON_PHONE, videoCard(off.copy(job = "done", onPhone = true))!!.step)
        assertEquals(VideoStep.NONE, videoCard(off.copy(job = "cancelled"))!!.step)
    }

    @Test fun eachStateSaysItsWordsAndHasItsButton() {
        val d = videoCard(off.copy(downloading = true, downloadFraction = 0.37f, downloadWords = "31 of 84 MB"))!!
        assertEquals("37%", d.percent); assertEquals("31 of 84 MB", d.line); assertNull(d.button); assertEquals("Downloading 37%", d.short)
        val ch = videoCard(off.copy(onPhone = true, soundChanged = true, shrankMs = 25_000))!!
        assertEquals("0:25 was cut from the sound", ch.line); assertEquals(VideoAct.UPDATE, ch.act); assertEquals(VideoTone.AMBER, ch.tone)
        assertFalse("Update is the one key: it extracts again", ch.again)
        val f = videoCard(off.copy(job = "failed", error = "the recording ended early"))!!
        assertEquals("the recording ended early", f.line); assertEquals(VideoAct.EXTRACT_AGAIN, f.act); assertEquals("Extract video again", f.buttonName)
        assertEquals(VideoAct.ASK, videoCard(off.copy(job = "failed", controller = false))!!.act)
        assertTrue(videoCard(off.copy(job = "missing"))!!.line.startsWith("The PC can't find this recording"))
        val x = videoCard(off.copy(job = "cutting", progress = 0.45))!!
        assertEquals("45%", x.percent); assertEquals(0.45f, x.extracted, 0.001f); assertEquals(VideoAct.WHEN_READY, x.act)
        assertNull("a listener gets no download", videoCard(off.copy(job = "cutting", controller = false))!!.button)
        assertEquals("The PC starts it as soon as it can.", videoCard(off.copy(job = "waiting", wanted = true))!!.line)
        val r = videoCard(off.copy(job = "done"))!!
        assertEquals(VideoAct.DOWNLOAD, r.act); assertEquals("Download extracted video to this phone", r.buttonName)
        assertNull("a listener can't bring it to a phone", videoCard(off.copy(job = "done", controller = false))!!.button)
        val p = videoCard(off.copy(onPhone = true, quality = "1080p", bytes = 84_000_000))!!
        assertEquals("1080p · 84 MB", p.line); assertNull(p.button); assertEquals(1f, p.toPhone, 0f)
        assertTrue("the clip changed since the PC's video", videoCard(off.copy(job = "done", onPhone = true, jobOutdated = true))!!.again)
        assertFalse("nothing to do again while it runs", videoCard(off.copy(job = "cutting", onPhone = true, jobOutdated = true))!!.again)
    }

    /** While it waits or is extracted, the download can be asked for ahead of time; the size chosen is said. */
    @Test fun downloadWhenReadyIsTheMainActionWhileItWaits() {
        val w = videoCard(off.copy(job = "waiting"))!!
        assertEquals("Download when ready", w.button); assertEquals(VideoAct.WHEN_READY, w.act)
        assertEquals("Video queue", w.second); assertEquals(VideoAct.QUEUE, w.secondAct); assertNull(w.note)
        val chosen = videoCard(off.copy(job = "waiting", wanted = true, wantedSize = "720p"))!!
        assertEquals("Change size", chosen.button); assertTrue("two quiet keys once chosen", chosen.quiet && chosen.second == "Video queue"); assertEquals("Downloads when ready · 720p", chosen.note)
        val running = videoCard(off.copy(job = "cutting", wanted = true, wantedSize = "480p"))!!
        assertNull("only the download while it is made", running.second); assertEquals("Downloads when ready · 480p", running.note)
        val listener = videoCard(off.copy(job = "waiting", controller = false))!!
        assertEquals("Video queue", listener.button); assertEquals(VideoAct.QUEUE, listener.act); assertTrue(listener.quiet); assertNull(listener.second)
    }

    /** The card a real phone showed after a failed extraction: ffmpeg's own words, many lines of them. */
    private val ffmpeg = "ffmpeg: [matroska,webm @ 000001f4c8a3b2c0] Duplicate element\n" +
        "[matroska,webm @ 000001f4c8a3b2c0] Duplicate element\nC:\\Users\\booth\\Videos\\OBS Director\\.work\\1.mkv: Invalid data found when processing input"
    private val generic = "The PC couldn't make this video. Try Extract again. If it fails again, check the recording plays at 01:20:15 on the PC."
    private val at = 4_815_000L

    @Test fun aFailedVideoSaysOnePlainSentenceAndKeepsTheRestForDetails() {
        // Details keeps the PC's words, with folders cut off the file names
        val kept = ffmpeg.replace("C:\\Users\\booth\\Videos\\OBS Director\\.work\\", "")
        assertFalse('\\' in kept)
        assertEquals(Failure(generic, kept), failure(ffmpeg, "", false, at))
        assertEquals(Failure(generic, kept), failure(ffmpeg, "other", false, at))
        val card = videoCard(off.copy(job = "failed", error = ffmpeg, startMs = at))!!
        assertEquals("The video didn't work", card.title); assertEquals(generic, card.line); assertEquals(kept, card.details)
        assertEquals("Extract again", card.button); assertNull(card.note)
        for (technical in listOf("Duplicate element", "Error opening /home/booth/rec.mkv", "C:\\rec\\a.mkv: no", "[mov,mp4 @ 0x55d1] moov atom not found", "x".repeat(161), "two\nlines"))
            assertFalse(technical, plainWords(technical))
        for (plain in listOf("the recording ended early", "The clip starts after the recording ends.", "No space left")) assertTrue(plain, plainWords(plain))
        assertEquals(Failure("the recording ended early", null), failure("the recording ended early", "", false, at))
    }

    @Test fun thePcsOwnWordForWhyPicksTheAdvice() {
        assertEquals("The PC is out of space. Free some there, then try Extract again.", failure(ffmpeg, "disk_full", false, at).line)
        assertTrue(failure(ffmpeg, "recording_missing", false, at).line.startsWith("The PC can't find this recording"))
        for (code in listOf("piece_damaged", "recording_unreadable")) assertEquals("The PC couldn't read part of the recording. Check it plays at 01:20:15 on the PC.", failure(ffmpeg, code, false, at).line)
        for (code in listOf("wrong_length", "no_sound", "save_failed", "tools_missing")) assertTrue(code, failure(ffmpeg, code, false, at).line.let { it != generic && plainWords(it) })
        assertEquals("a newer PC's own sentence", "This clip is too long for the PC's drive.", failure("This clip is too long for the PC's drive.", "disk_full", false, at).line)
        assertEquals("a word this app doesn't know", generic, failure(ffmpeg, "something_new", false, at).line)
        // the PC app's own sentence for a damaged recording, longer than an older PC's words are trusted to be
        val said = "The PC couldn't make a clean copy of this part of the recording. Extract again, and if it fails again, play the recording at 00:01:39 " +
            "on the PC to see if it's damaged there."
        assertEquals(said, failure(said, "piece_damaged", false, at).line); assertEquals(said, failure(said, "other", false, at).line)
        assertEquals(generic, failure(said, "", false, at).line)
    }

    @Test fun theRowsStatusLine() {
        assertEquals("No video yet" to VideoTone.PLAIN, rowStatus(videoCard(off)))
        assertEquals("Extracting 64%" to VideoTone.BLUE, rowStatus(videoCard(off.copy(job = "cutting", progress = 0.64))))
        assertEquals("Video on this phone" to VideoTone.OK, rowStatus(videoCard(off.copy(onPhone = true))))
        assertEquals("Didn't work" to VideoTone.RED, rowStatus(videoCard(off.copy(job = "failed"))))
        assertEquals("Sound changed" to VideoTone.AMBER, rowStatus(videoCard(off.copy(onPhone = true, soundChanged = true))))
        assertEquals("Ready on the PC" to VideoTone.OK, rowStatus(videoCard(off.copy(job = "done"))))
        assertEquals("In the queue · next" to VideoTone.PLAIN, rowStatus(videoCard(off.copy(job = "waiting", queue = QueuePlace("In the queue · next")))))
        assertEquals("In the queue" to VideoTone.PLAIN, rowStatus(videoCard(off.copy(job = "waiting"))))
        assertEquals("Downloads when ready" to VideoTone.PLAIN, rowStatus(videoCard(off.copy(wanted = true))))
        assertEquals("Downloading" to VideoTone.BLUE, rowStatus(videoCard(off.copy(downloading = true))))
        assertNull(rowStatus(null))
    }

    // ---------------------------------------------------------------- numbers over the sound

    @Test fun numbersCloserThanTheGapShareAPill() {
        val p = mergeNumbers(listOf(1 to 10f, 2 to 100f, 3 to 110f, 4 to 125f, 5 to 300f), 22f)
        assertEquals(listOf("1", "2–4", "5"), p.map { it.label })
        assertEquals(listOf(1, 2, 3), p[1].clips)
        assertEquals(112.5f, p[1].x, 0.01f)
    }

    @Test fun numbersThatDontFollowOnAreListed() {
        assertEquals(listOf("3, 5"), mergeNumbers(listOf(3 to 50f, 5 to 60f), 22f).map { it.label })
        assertEquals(listOf("1", "2"), mergeNumbers(listOf(2 to 80f, 1 to 10f), 22f).map { it.label })
        assertTrue(mergeNumbers(emptyList(), 22f).isEmpty())
    }

    // ---------------------------------------------------------------- the session's sound

    @Test fun theSessionsSoundAcrossTheFile() {
        // a session whose OBS recording started 1 s in: its value at 1.0 s is the file's at 0.0 s
        val env = List(50) { if (it == 10) 0.8f else 0.1f }
        val e = fileEnvelope(3000, listOf(env to listOf(Triple(1000L, 4000L, 0L))))!!
        assertEquals(30, e.size); assertEquals(0.8f, e[0], 0f); assertEquals(0.1f, e[1], 0f)
        assertNull("nothing known: a flat line, not made-up bars", fileEnvelope(3000, listOf(List(50) { 0f } to listOf(Triple(0L, 3000L, 0L)))))
        assertNull(fileEnvelope(0, emptyList()))
    }

    @Test fun peaksKeepTheLoudest() {
        assertArrayEquals(floatArrayOf(0.9f, 0.5f), bucketPeaks(floatArrayOf(0.1f, 0.9f, 0.5f, 0.2f), 2), 0f)
        assertEquals(0, bucketPeaks(FloatArray(0), 4).size)
    }

    // ---------------------------------------------------------------- the list

    // a choppy clip says so in the one status line, where no video state is worth more
    @Test fun aChoppyClipSaysSo() {
        assertEquals("Choppy sound" to VideoTone.AMBER, rowStatus(videoCard(off), choppy = true))
        assertEquals("Choppy sound" to VideoTone.AMBER, rowStatus(null, choppy = true))
        assertEquals("Extracting 45%" to VideoTone.BLUE, rowStatus(videoCard(off.copy(job = "cutting", progress = 0.45)), choppy = true))
        assertEquals("Video on this phone" to VideoTone.OK, rowStatus(videoCard(off.copy(onPhone = true)), choppy = true))
    }

    @Test fun theNextClipNumberFollowsTheLast() {
        val r = Recording("s", 0, session = true, clips = listOf(Clip("x", 0, 1, name = "Sat", number = 1), Clip("y", 0, 1, name = "Sat", number = 4), Clip("z", 0, 1, name = "Sun", number = 9)))
        assertEquals(5, nextClipNumber(listOf(r), "Sat"))
        assertEquals(1, nextClipNumber(listOf(r), "Mon"))
    }

    @Test fun sharingSaysWhatHadNoSound() {
        assertNull(shareWords(3, 3))
        assertEquals("2 of 3 clips shared. 1 has no sound on this phone", shareWords(2, 3))
        assertEquals("1 of 4 clips shared. 3 have no sound on this phone", shareWords(1, 4))
        assertEquals("None of these clips has sound on this phone", shareWords(0, 3))
    }

    @Test fun undoOfRemoveAsksAgainOnlyForASoundOnItsWay() {
        for (st in listOf("wanted", "waiting_pc", "fetching", "verifying")) assertTrue(st, soundAsked(st))
        for (st in listOf(null, "none", "synced", "failed", "gone_on_pc")) assertFalse(st.toString(), soundAsked(st))
    }

    @Test fun eachVideoNotificationHasItsOwnId() {
        val n = dev.sharptalons.obsdirector.service.Notifier
        assertTrue(n.videoId("Video ready: Clip 2", "a.mkv|c1") != n.videoId("Video ready: Clip 2", "b.mkv|c7"))
    }

    private val day = 86_400_000L
    private val t0 = 1_766_200_000_000L
    private val fileA = "2026-12-20 10-00-00.mkv"
    private val fileB = "2026-12-13 10-00-00.mkv"
    private fun clip(id: String, n: Int, a: Long, b: Long, note: String = "", made: Long = t0, star: Boolean = false, tags: List<String> = emptyList()) =
        Clip(id, a, b, note = note, number = n, createdAt = made, favourite = star, tags = tags)
    private val recA = Recording("2026-12-20 10-00-00", t0, 6_000_000, session = true, obs = listOf(ObsSpan(fileA, 0, 6_000_000, 0)),
        clips = listOf(clip("a2", 2, 1_950_000, 4_210_000, "Sermon: Grace that holds", star = true, tags = listOf("sermon")),
            clip("a1", 1, 312_000, 540_000, "Welcome and notices"), clip("a3", 3, 4_300_000, 4_420_000, "Choir, second verse")))
    private val recB = Recording("2026-12-13 10-00-00", t0 - 7 * day, 5_000_000, session = true, obs = listOf(ObsSpan(fileB, 0, 5_000_000, 0)),
        clips = listOf(clip("b1", 1, 250_000, 450_000, "Amazing grace", made = t0 - 7 * day)))
    private val loose = Recording("session-2026-12-20-1130", t0 + 3_600_000, 1_800_000, session = true,
        clips = listOf(clip("l1", 0, 400_000, 520_000, "Grace before giving", made = t0 + 3_700_000)))
    private val kept = Recording("session-2026-12-12-1900", t0 - 8 * day, 3_130_000, session = true, segments = listOf(AudioSeg("x", 0, 3_130_000)))
    private val all = listOf(recA, recB, loose, kept)
    private val obs = listOf(ObsRecording(fileA, t0, 6_000_000, false), ObsRecording(fileB, t0 - 7 * day, 5_000_000, false))

    @Test fun sessionsGatherTheirClipsInOrderAndNumberThem() {
        val (sessions, rest) = listSessions(all, obs, mapOf(fileA to mapOf("a3" to OnList(7, "Ama"))), "This phone")
        assertEquals(listOf(fileA, fileB, kept.file), sessions.map { it.id })
        assertEquals(listOf("a1", "a2", "a3"), sessions[0].clips.map { it.c.id })
        assertEquals(listOf(1, 2, 7), sessions[0].clips.map { it.n })
        assertEquals(listOf("This phone", "This phone", "Ama"), sessions[0].clips.map { it.by })
        assertEquals(kept, sessions[2].kept); assertEquals(3_130_000L, sessions[2].lengthMs)
        assertEquals(listOf("l1"), rest.map { it.c.id }); assertNull(rest[0].file)
        assertEquals("$fileA|a1", sessions[0].clips[0].videoKey)
    }

    @Test fun byDayNewestFirstWithLooseClipsInTheirPlace() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        val lines = listLines(sessions, rest, { true }, ListFilter(), { false }, true)
        val keys = lines.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        // today's heading, then the loose clip made after the service in its own ring, a gap, then the service's
        val loose = "loose-" + dateKey(t0 + 3_700_000) + "|session-2026-12-20-1130|l1"
        val day = dateKey(t0)
        assertEquals(listOf("day-$day", loose, "clip-|session-2026-12-20-1130|l1", "foot-$loose", "ringfoot-$loose", "gap-head-$fileA", "head-$fileA"), keys.take(7))
        assertEquals(listOf("sound-$fileA", "send-$fileA"), keys.subList(7, 9))
        // the ring closes, and the week before has a heading of its own
        assertEquals(listOf("foot-$fileA", "end-$fileA", "ringfoot-head-$fileA", "day-" + dateKey(t0 - 7 * this.day), "head-$fileB"),
            keys.subList(keys.indexOf("clip-$fileA|${recA.file}|a3") + 1, keys.indexOf("head-$fileB") + 1))
        val boxes = lines.filterIsInstance<Line.DayHead>()
        assertEquals("1 recording · 4 clips", dayFacts(boxes[0].sessions, boxes[0].clips))
        assertEquals("a heading for each date", 3, boxes.size)
        // the kept session without clips: its sound and what to do, no clip list line
        val k = keys.indexOf("head-${kept.file}")
        assertEquals(listOf("sound-${kept.file}", "none-${kept.file}", "foot-${kept.file}", "end-${kept.file}"), keys.subList(k + 1, k + 5))
    }

    @Test fun aKeptSessionKeepsItsClipsUnderIt() {
        val withClips = kept.copy(clips = listOf(clip("k2", 2, 900_000, 960_000, made = t0 - 8 * day), clip("k1", 1, 300_000, 360_000, made = t0 - 8 * day)))
        val noSound = Recording("session-x", t0 - 9 * day, 600_000, session = true, clips = listOf(clip("n1", 0, 1000, 2000, "No sound", made = t0 - 9 * day)))
        val (sessions, rest) = listSessions(listOf(recA, withClips, noSound), obs.take(1), emptyMap(), "Me")
        val k = sessions.single { it.id == kept.file }
        assertEquals(listOf("k1", "k2"), k.clips.map { it.c.id }); assertEquals(listOf(1, 2), k.clips.map { it.n })
        assertTrue("an entry with no sound keeps its clips loose", rest.any { it.c.id == "n1" } && sessions.none { it.id == "session-x" })
        assertTrue(rest.none { it.r.file == kept.file })
        val keys = listLines(sessions, rest, { true }, ListFilter(), { false }, true).map { it.key }
        val h = keys.indexOf("head-${kept.file}")
        assertEquals(listOf("sound-${kept.file}", "clip-${kept.file}|${kept.file}|k1", "clip-${kept.file}|${kept.file}|k2", "foot-${kept.file}", "end-${kept.file}"), keys.subList(h + 1, h + 6))
        assertTrue(isKeptSession(withClips)); assertFalse(isKeptSession(noSound)); assertTrue(isKeptSession(kept))
    }

    @Test fun daysOfTheSameNameYearsApartDontClash() {
        val year = 365L * day
        val old = recB.copy(file = "old", startedAt = t0 - year * 7, obs = listOf(ObsSpan("old.mkv", 0, 1000, 0)))
        val (sessions, rest) = listSessions(listOf(recA, old), obs + ObsRecording("old.mkv", t0 - year * 7, 1000, false), emptyMap(), "Me")
        val keys = listLines(sessions, rest, { true }, ListFilter(), { false }, true, date = { "20 Dec" }).map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun aFoldedSessionShowsOnlyItsSound() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        val lines = listLines(sessions, rest, { it != fileA }, ListFilter(), { false }, true)
        val h = lines.indexOfFirst { it.key == "head-$fileA" }
        assertFalse((lines[h] as Line.Head).open)
        assertEquals(listOf("strip-$fileA", "foot-$fileA", "end-$fileA"), lines.subList(h + 1, h + 4).map { it.key })
        assertTrue(lines.none { it is Line.Row && it.s?.id == fileA })
    }

    @Test fun aListenerIsToldWhoGetsVideos() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        assertTrue(listLines(sessions, rest, { true }, ListFilter(), { false }, false).any { it.key == "only-$fileA" })
        assertTrue(listLines(sessions, rest, { true }, ListFilter(), { false }, true).none { it is Line.OnlyController })
    }

    @Test fun aSearchGivesTheSameCardsHoldingOnlyWhatMatches() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        val lines = listLines(sessions, rest, { false }, ListFilter(query = "grace"), { false }, true)
        // newest first: the loose clip's card, then each session's card with its matching clips, under its date
        assertEquals(listOf(null, fileA, fileB), lines.filterIsInstance<Line.Match>().map { it.s?.id })
        assertEquals(listOf(t0 + 3_700_000, t0, t0 - 7 * day), lines.filterIsInstance<Line.Match>().map { it.at })
        assertEquals(listOf("l1", "a2", "b1"), lines.filterIsInstance<Line.Row>().map { it.x.c.id })
        assertTrue("each card's one match is its last", lines.filterIsInstance<Line.Row>().all { it.last })
        assertEquals(3, lines.count { it is Line.Foot }); assertTrue(lines.first() is Line.DayHead)
        assertEquals("the loose clip and the morning share today's box", listOf(1 to 2, 1 to 1), lines.filterIsInstance<Line.DayHead>().map { it.sessions to it.clips })
        val count = lines.last() as Line.Count
        assertEquals(3, count.shown); assertEquals(5, count.total)
        assertTrue("no open-and-fold headers while searching", lines.none { it is Line.Head || it is Line.Sound || it is Line.Strip })
    }

    @Test fun looseClipsOfOneDayShareACardAndOtherDaysHaveTheirOwn() {
        val two = loose.copy(clips = loose.clips + clip("l2", 0, 600_000, 700_000, "Notices", made = t0 + 3_800_000))
        val other = Recording("session-2026-12-19-0900", t0 - day, 600_000, session = true, clips = listOf(clip("m1", 0, 1000, 2000, made = t0 - day)))
        val (sessions, rest) = listSessions(listOf(recA, two, other), obs.take(1), emptyMap(), "Me")
        val lines = listLines(sessions, rest, { true }, ListFilter(), { false }, true)
        val cards = lines.filterIsInstance<Line.Loose>()
        assertEquals(listOf(listOf("l2", "l1"), listOf("m1")), cards.map { c -> c.clips.map { it.c.id } })
        assertEquals(t0 + 3_800_000, cards[0].at)
        val rows = lines.filterIsInstance<Line.Row>().filter { it.s == null }
        assertEquals(listOf(false, true, true), rows.map { it.last })
        assertEquals("1 clip · not in an OBS recording", looseFacts(1)); assertEquals("2 clips · not in an OBS recording", looseFacts(2))
    }

    @Test fun aSearchCardSaysHowManyOfItsClipsItShows() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        val cards = listLines(sessions, rest, { true }, ListFilter(query = "grace"), { it.c.id == "a2" }, true).filterIsInstance<Line.Match>()
        // loose: 1 of 1; fileA: a2 of 3, with its video; fileB: 1 of 1
        assertEquals(listOf(Triple(1, 1, 0), Triple(1, 3, 1), Triple(1, 1, 0)), cards.map { Triple(it.shown, it.of, it.videos) })
        assertEquals("1:20:00 · 1 of 3 clips · 1 video", matchFacts(4_800_000, false, 1, 3, 1))
        assertEquals("1:23:40 so far · 1 of 1 clip", matchFacts(5_020_000, true, 1, 1, 0))
        assertEquals("1 of 2 clips · not in an OBS recording", looseFacts(1, 2))
    }

    /** Where a clip's session is named away from its card, it's by the card's date: the OBS recording's start, not the entry's. */
    @Test fun aClipsSessionBeganWhenItsCardSaysSo() {
        val uk = java.util.Locale.UK
        fun at(d: Int, h: Int, m: Int) = java.util.Calendar.getInstance().apply { set(2026, 11, d, h, m, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        // OBS began at 23:50; the phone connected 25 minutes later, past midnight, and its entry begins then
        val late = Recording("session-late", at(13, 0, 15), 1_000_000, session = true, obs = listOf(ObsSpan("late.mkv", 0, 1_000_000, 1_500_000)),
            clips = listOf(clip("c1", 1, 100_000, 200_000, made = at(13, 0, 20))))
        val began = ObsRecording("late.mkv", at(12, 23, 50), 2_500_000, false)
        val start = cardStart(late, late.clips[0], listOf(began))
        assertEquals(listSessions(listOf(late), listOf(began), emptyMap(), "Me").first.single().at, start)
        assertEquals("Saturday 12 Dec, 23:50", sessionDateWords(start, now = at(20, 12, 0), locale = uk))
        // a kept session: its own start; a clip in neither: when it was made, as the day of its card
        val k = kept.copy(clips = listOf(clip("k1", 1, 1000, 2000, made = t0)))
        assertEquals(kept.startedAt, cardStart(k, k.clips[0], emptyList()))
        assertEquals(loose.clips[0].createdAt, cardStart(loose, loose.clips[0], emptyList()))
    }

    /** Past midnight the titles move on with the day the screen gives them. */
    @Test fun theDayChangesTheTitles() {
        fun at(d: Int, h: Int) = java.util.Calendar.getInstance().apply { set(2026, 11, d, h, 0, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        val r = recA.copy(startedAt = at(20, 10))
        val o = listOf(ObsRecording(fileA, at(20, 10), 6_000_000, false))
        fun title(now: Long) = listSessions(listOf(r), o, emptyMap(), "Me", now).first.single().title.substringBefore(',')
        val names = listOf(at(20, 23), at(21, 0), at(22, 0)).map { title(it) }
        assertEquals(listOf("Today", "Yesterday"), names.take(2))
        assertTrue(names[2] != "Today" && names[2] != "Yesterday")
        assertEquals("Today", nearDay(at(20, 0), at(20, 23))); assertEquals("Yesterday", nearDay(at(20, 23), at(21, 0))); assertNull(nearDay(at(19, 23), at(21, 0)))
    }

    /** Two date boxes next to each other never have the same colour, or one a glance could take for it. */
    @Test fun neighbouringDatesDifferInColour() {
        fun at(d: Int) = java.util.Calendar.getInstance().apply { set(2026, 11, d, 10, 0, 0) }.timeInMillis
        // Thu 24, Wed 23, Tue 22, Mon 21, Sun 20, Sat 19, Fri 18, Sun 13
        val days = listOf(24, 23, 22, 21, 20, 19, 18, 13).map { at(it) }
        val hues = boxHues(days)
        for (i in 1 until hues.size) assertFalse("$hues at $i", alike(hues[i - 1], hues[i]))
        // a new day on top leaves the colours under it alone
        assertEquals(hues, boxHues(listOf(at(25)) + days).drop(1))
        assertEquals("an only day has its own", listOf(DayHue.SUNDAY), boxHues(listOf(at(20))))
    }

    @Test fun twoSessionsOnOneDayShareItsBox() {
        val evening = recB.copy(file = "eve", startedAt = t0 + 30_000, obs = listOf(ObsSpan("eve.mkv", 0, 1000, 0)), clips = emptyList())
        val (sessions, rest) = listSessions(listOf(recA, evening), obs.take(1) + ObsRecording("eve.mkv", t0 + 30_000, 1000, false), emptyMap(), "Me")
        val lines = listLines(sessions, rest, { false }, ListFilter(), { false }, true)
        assertEquals(1, lines.count { it is Line.DayHead })
        assertEquals(listOf("eve.mkv", fileA), lines.filterIsInstance<Line.Head>().map { it.s.id })
        assertEquals("2 recordings · 3 clips", lines.filterIsInstance<Line.DayHead>().single().let { dayFacts(it.sessions, it.clips) })
        assertEquals("1 clip", dayFacts(0, 1))
    }

    private fun dec(d: Int, h: Int, min: Int) = java.util.Calendar.getInstance().apply { clear(); set(2026, 11, d, h, min, 0) }.timeInMillis
    private val minute = 60_000L
    private fun span(file: String, at: Long, minutes: Int, live: Boolean = false) = RecTimes(file, at, minutes * minute, live)
    private fun boxOf(vararg r: RecTimes) = sessionDays(r.toList()).mapValues { dateKey(it.value).takeLast(2) }

    @Test fun aRecordingSoonAfterTheLastStaysInItsSession() {
        val a = span("a", dec(26, 21, 30), 145) // ends 23:55
        assertEquals("5 minutes, past midnight", "26", boxOf(a, span("b", dec(27, 0, 0), 30))["b"])
        assertEquals("exactly 10", "26", boxOf(a, span("b", dec(27, 0, 5), 30))["b"])
        assertEquals("11", "27", boxOf(a, span("b", dec(27, 0, 6), 30))["b"])
        assertEquals("before the last one ended", "26", boxOf(a, span("b", dec(26, 23, 50), 30), span("c", dec(27, 0, 25), 5))["c"])
        // a chain of three: the third follows the second
        assertEquals(mapOf("a" to "26", "b" to "26", "c" to "26"), boxOf(span("c", dec(27, 0, 45), 20), span("b", dec(27, 0, 5), 30), a))
        assertEquals("length unknown takes nothing in", "27", boxOf(span("a", dec(26, 23, 55), 0), span("b", dec(27, 0, 0), 30))["b"])
        assertEquals("still running: its length so far", "26", boxOf(span("a", dec(26, 23, 55), 10, live = true), span("b", dec(27, 0, 14), 1))["b"])
        assertEquals("just started", "26", boxOf(span("a", dec(26, 23, 55), 0, live = true), span("b", dec(27, 0, 0), 1))["b"])
        assertEquals("hours apart on one date", mapOf("a" to "26", "b" to "26"), boxOf(span("a", dec(26, 9, 0), 60), span("b", dec(26, 15, 0), 60)))
        // an hour's pause: it ended when OBS stopped, not at its start and length
        val paused = span("a", dec(26, 21, 30), 85)
        assertEquals("the end not known", "27", boxOf(paused, span("b", dec(27, 0, 0), 30))["b"])
        assertEquals("the end known", "26", boxOf(paused.copy(endedAt = dec(26, 23, 55)), span("b", dec(27, 0, 0), 30))["b"])
        assertEquals("only the PC knows the end", "26", boxOf(paused, paused.copy(endedAt = dec(26, 23, 55)), span("b", dec(27, 0, 0), 30))["b"])
        assertEquals("the end known, no length", "26", boxOf(span("a", dec(26, 21, 30), 0).copy(endedAt = dec(26, 23, 55)), span("b", dec(27, 0, 0), 30))["b"])
        // known twice (the phone heard only part of it, the PC knows it all): the longer length counts
        assertEquals("26", boxOf(span("a", dec(26, 21, 30), 20), a, span("b", dec(27, 0, 0), 30))["b"])
    }

    @Test fun aServicePastMidnightIsOneBoxAlsoInASearch() {
        fun rec(name: String, at: Long, minutes: Int, note: String) = Recording("session-$name", at, minutes * minute, session = true,
            obs = listOf(ObsSpan("$name.mkv", 0, minutes * minute, 0)), clips = listOf(Clip(name, 1000, 2000, note = note, createdAt = at + 1000)))
        val recs = listOf(rec("one", dec(26, 21, 30), 148, "alpha"), rec("two", dec(27, 0, 5), 30, "beta"))
        val all = recs.map { ObsRecording(it.obs[0].file, it.startedAt, it.durationMs, false) }
        val (sessions, rest) = listSessions(recs, all, emptyMap(), "Me")
        for (filter in listOf(ListFilter(), ListFilter(query = "beta"))) {
            val lines = listLines(sessions, rest, { true }, filter, { false }, true)
            assertEquals(listOf("day-2026-12-26"), lines.filterIsInstance<Line.DayHead>().map { it.key })
            assertTrue(lines.filter { it !is Line.Count }.all { it.boxKey == "2026-12-26" })
        }
        assertEquals("2 recordings · 2 clips", listLines(sessions, rest, { true }, ListFilter(), { false }, true)
            .filterIsInstance<Line.DayHead>().single().let { dayFacts(it.sessions, it.clips) })
        // the first one taken off the list still joins the second
        val (later, loose) = listSessions(recs.drop(1), all.drop(1), emptyMap(), "Me")
        val recorded = all.map { RecTimes(it.file, it.startedAt, it.durationMs) }
        assertEquals("day-2026-12-26", listLines(later, loose, { true }, ListFilter(), { false }, true, recorded = recorded).filterIsInstance<Line.DayHead>().single().key)
    }

    /** Each date is named over its own rings, in full, with no month heading between. */
    @Test fun eachDateHasItsOwnHeading() {
        val nov = recB.copy(file = "nov", startedAt = t0 - 40 * day, obs = listOf(ObsSpan("nov.mkv", 0, 1000, 0)), clips = emptyList())
        val (sessions, rest) = listSessions(listOf(recA, nov), obs.take(1) + ObsRecording("nov.mkv", t0 - 40 * day, 1000, false), emptyMap(), "Me")
        val lines = listLines(sessions, rest, { false }, ListFilter(), { false }, true)
        assertEquals(listOf("day-" + dateKey(t0), "head-$fileA", "strip-$fileA", "foot-$fileA", "end-$fileA", "ringfoot-head-$fileA",
            "day-" + dateKey(t0 - 40 * day), "head-nov.mkv", "strip-nov.mkv", "foot-nov.mkv", "end-nov.mkv", "ringfoot-head-nov.mkv"), lines.map { it.key })
    }

    /** A ring round each recording with its clips, and round each run of loose clips: none holds two, a gap parts them. */
    @Test fun everyRecordingHasItsOwnRing() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        for ((open, filter) in listOf(true to ListFilter(), false to ListFilter(), true to ListFilter(query = "grace"))) {
            val lines = listLines(sessions, rest, { open }, filter, { false }, true)
            var inRing = false
            var rings = 0
            lines.forEachIndexed { i, line ->
                when {
                    line is Line.Head || line is Line.Loose || line is Line.Match -> { assertFalse("two in one ring", inRing); inRing = true }
                    line.key.startsWith("ringfoot-") -> {
                        assertTrue(inRing); inRing = false; rings++
                        val next = lines.getOrNull(i + 1)
                        assertTrue("a gap, or the day ends: ${next?.key}", next == null || next is Line.DayHead || next is Line.Count || next.key.startsWith("gap-"))
                    }
                    line.key.startsWith("gap-") -> {
                        assertFalse(inRing)
                        assertTrue(lines[i + 1].let { it is Line.Head || it is Line.Loose || it is Line.Match })
                    }
                    line is Line.DayHead || line is Line.Count -> assertFalse(inRing)
                    else -> assertTrue("outside every ring: ${line.key}", inRing)
                }
            }
            assertEquals(lines.count { it is Line.Head || it is Line.Loose || it is Line.Match }, rings)
            assertFalse(inRing)
        }
    }

    @Test fun aDateIsWrittenInFullWithWhatItHoldsUnderIt() {
        fun at(d: Int, h: Int) = java.util.Calendar.getInstance().apply { clear(); set(2026, 11, d, h, 0, 0) }.timeInMillis
        assertEquals(java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL, java.util.Locale.US).format(java.util.Date(at(27, 10))), fullDate(at(27, 10), java.util.Locale.US))
        assertEquals("Sunday, December 27, 2026", fullDate(at(27, 10), java.util.Locale.US))
        assertEquals("dimanche 27 décembre 2026", fullDate(at(27, 10), java.util.Locale.FRANCE))
        assertEquals("Today · 2 recordings · 1 clip", dayLine(at(27, 9), 2, 1, now = at(27, 22)))
        assertEquals("Yesterday · 1 recording · no clips", dayLine(at(26, 9), 1, 0, now = at(27, 1)))
        assertEquals("1 recording · 3 clips", dayLine(at(20, 9), 1, 3, now = at(27, 1)))
        assertEquals("Today · 2 clips", dayLine(at(27, 9), 0, 2, now = at(27, 22)))
    }

    @Test fun aSessionSaysItsDayInWords() {
        val uk = java.util.Locale.UK
        val now = java.util.Calendar.getInstance().apply { set(2026, 11, 23, 12, 0, 0) }.timeInMillis
        fun at(y: Int, m: Int, d: Int, h: Int, min: Int) = java.util.Calendar.getInstance().apply { set(y, m, d, h, min, 0) }.timeInMillis
        assertEquals("Today, 09:30", sessionWords(at(2026, 11, 23, 9, 30), now = now, locale = uk))
        assertEquals("Yesterday, 19:00", sessionWords(at(2026, 11, 22, 19, 0), now = now, locale = uk))
        assertEquals("Sunday, 10:00", sessionWords(at(2026, 11, 13, 10, 0), now = now, locale = uk))
        assertEquals("Sunday, 10:00 · 2025", sessionWords(at(2025, 11, 14, 10, 0), now = now, locale = uk))
        assertEquals("Today", sessionWords(at(2026, 11, 23, 9, 30), time = false, now = now, locale = uk))
        assertEquals("Sunday 13 Dec, 10:00", sessionDateWords(at(2026, 11, 13, 10, 0), now = now, locale = uk))
        assertEquals("Sunday 14 Dec 2025, 10:00", sessionDateWords(at(2025, 11, 14, 10, 0), now = now, locale = uk))
        assertEquals(DayHue.SUNDAY, dayHue(at(2026, 11, 13, 10, 0)))
        assertEquals(DayHue.SATURDAY, dayHue(at(2026, 11, 12, 10, 0)))
        assertEquals(DayHue.WEEKDAY, dayHue(at(2026, 11, 23, 10, 0)))
    }

    /** Text on every day colour at least 4.5:1; tiles and the rail at least 3:1 against the card beside them. */
    @Test fun theDayColoursReadWell() {
        fun ratio(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Double {
            val x = a.luminance().toDouble(); val y = b.luminance().toDouble()
            return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
        }
        for (t in listOf(DayTones.sunday, DayTones.saturday, DayTones.weekday, DayTones.other)) {
            val header = t.header.compositeOver(T.surface)
            assertTrue("tile words $t", ratio(t.ink, t.container) >= 4.5)
            assertTrue("today's tile words $t", ratio(t.onBright, t.bright) >= 4.5)
            assertTrue("numbers $t", ratio(t.onBright, t.bright) >= 4.5)
            // a tile lies on the card's surface when folded and on the tinted header when open: each on its own
            assertTrue("tile on the card $t: ${ratio(t.container, T.surface)}", ratio(t.container, T.surface) >= 3.0)
            assertTrue("tile on the open header $t: ${ratio(t.container, header)}", ratio(t.container, header) >= 3.0)
            assertTrue("today's tile on the card $t", ratio(t.bright, T.surface) >= 3.0)
            assertTrue("today's tile on the open header $t", ratio(t.bright, header) >= 3.0)
            assertTrue("rail $t", ratio(t.bright, T.surface) >= 3.0)
            // the date box: its words, and the card and outline on it
            assertTrue("day's name on the box $t", ratio(T.text, t.box) >= 4.5)
            assertTrue("facts on the box $t: ${ratio(t.bright, t.box)}", ratio(t.bright, t.box) >= 4.5)
            assertTrue("time on its pill $t", ratio(t.ink, t.pill) >= 4.5)
            assertTrue("outline beside the card $t", ratio(t.bright, T.surface) >= 3.0 && ratio(t.bright, t.box) >= 3.0)
            for ((name, c) in listOf("title" to T.text, "facts" to T.text2, "file name" to T.muted))
                assertTrue("$name on the open header $t: ${ratio(c, header)}", ratio(c, header) >= 4.5)
        }
    }

    @Test fun theChipsFilterAndAllClearsThem() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        fun ids(f: ListFilter, video: (ListClip) -> Boolean = { false }) =
            listLines(sessions, rest, { true }, f, video, true).filterIsInstance<Line.Row>().map { it.x.c.id }.sorted()
        assertEquals(listOf("a2"), ids(ListFilter(starred = true)))
        assertEquals(listOf("a3"), ids(ListFilter(video = true)) { it.c.id == "a3" })
        assertEquals(listOf("a1", "a2", "a3", "b1", "l1"), ids(ListFilter(note = true)))
        assertEquals(listOf("a2"), ids(ListFilter(tag = "Sermon")))
        assertEquals(listOf("a1"), ids(ListFilter(query = "clip 1", starred = false)).filter { it.startsWith("a") })
        assertFalse(ListFilter().on)
        assertTrue(listLines(sessions, rest, { true }, ListFilter(), { false }, true).none { it is Line.Count })
        val none = listLines(sessions, rest, { true }, ListFilter(query = "zzz"), { false }, true)
        assertEquals(listOf("count"), none.map { it.key }); assertEquals(0, (none[0] as Line.Count).shown)
    }

    @Test fun wordsFoundAreLit() {
        assertEquals(listOf(0..4, 17..21), litRanges("Grace that holds grace", "GRACE"))
        assertTrue(litRanges("Grace", " ").isEmpty())
        assertTrue(clipMatches(recA, recA.clips[0], "sermon"))
        assertFalse(clipMatches(recA, recA.clips[1], "sermon"))
    }

    @Test fun theSessionsFacts() {
        assertEquals("1:42:10 · 4 clips · 2 videos", sessionFacts(6_130_000, false, 4, 2))
        assertEquals("1:23:40 so far · 1 clip", sessionFacts(5_020_000, true, 1, 0))
        assertEquals("52:10 · no clips · 1 video", sessionFacts(3_130_000, false, 0, 1))
    }

    // ---------------------------------------------------------------- the clip list line

    @Test fun everyStateOfTheClipList() {
        val now = mapOf("a" to "1", "b" to "2")
        fun st(connected: Boolean = true, controller: Boolean = true, hasController: Boolean = true, canSend: Boolean = true, at: String? = null,
               sigs: Map<String, String> = emptyMap(), ids: List<String> = emptyList(), sending: Boolean = false, failed: String? = null, list: Map<String, String> = now) =
            clipListState(list, connected, controller, hasController, canSend, at, sigs, ids, sending, failed)
        assertEquals(ListState(ListKind.LOCKED, "Connect to the PC to send the clip list.", "", "Send clip list to the PC"), st(connected = false))
        assertTrue(st(controller = false, hasController = false).words.startsWith("Nobody can send clip lists"))
        assertTrue(st(controller = false, canSend = false).let { it.kind == ListKind.LOCKED && it.words.startsWith("The booth hasn't let this phone") })
        assertEquals(ListState(ListKind.NEW, "Not on the PC yet", "Send", "Send clip list to the PC"), st())
        assertEquals("The booth doesn't have it yet", st(controller = false).words)
        assertEquals("Updating…", st(sending = true, at = "12:40").words)
        assertEquals("Try again", st(failed = "The clip list is too large to send.").key)
        val latest = st(at = "12:40", sigs = now, ids = now.keys.toList())
        assertEquals(ListKind.LATEST, latest.kind); assertEquals("The PC has your latest clip list · 12:40", latest.words); assertEquals("Send again", latest.key)
        // added, deleted and changed all count, one each
        assertEquals("The PC has an older list · 1 change", st(at = "12:40", sigs = mapOf("a" to "1")).words)
        assertEquals("a changed", "The PC has an older list · 1 change", st(at = "12:40", sigs = mapOf("a" to "0", "b" to "2")).words)
        val three = st(at = "12:40", sigs = mapOf("a" to "0", "c" to "3"))
        assertEquals("The PC has an older list · 3 changes", three.words); assertEquals("Update the PC", three.key)
        assertEquals("Update the booth", st(controller = false, at = "12:40", sigs = mapOf("a" to "0", "b" to "2")).key)
        // a note from before each clip was kept tells only which were there
        assertEquals("the same clips, but what they were isn't known", "Sent before this update", st(at = "12:40", ids = listOf("a", "b")).words)
        assertEquals("The PC has an older list · 2 changes", st(at = "12:40", ids = listOf("a", "c")).words)
    }

    /** What makes a list differ from the one sent: times, title, tags, cut-outs and number; not a star or a suggestion. */
    @Test fun whatCountsAsAChangeOfAClip() {
        val c = Clip("x", 1_000, 9_000, note = "Sermon", tags = listOf("key"), number = 2)
        val was = ClipLists.signature(c)
        for (other in listOf(c.copy(startMs = 2_000), c.copy(endMs = 8_000), c.copy(note = "Sermon 2"), c.copy(tags = emptyList()), c.copy(skips = listOf(Skip(2_000, 3_000))),
            c.copy(number = 3))) assertFalse("$other", was == ClipLists.signature(other))
        assertEquals(was, ClipLists.signature(c.copy(favourite = true, suggested = true, note = " Sermon ")))
    }

    // ---------------------------------------------------------------- choosing several

    @Test fun starAndTagOverTheChosen() {
        val a = clip("x", 1, 0, 1, star = true, tags = listOf("sermon")); val b = clip("y", 2, 0, 1, tags = listOf("Sermon", "worship"))
        assertTrue(starAll(listOf(a, b))); assertFalse(starAll(listOf(a)))
        assertEquals(true, tagOn(listOf(a, b), "SERMON")); assertNull(tagOn(listOf(a, b), "worship")); assertEquals(false, tagOn(listOf(a, b), "youth"))
    }

    @Test fun aClipListSentBeforeThisUpdateSaysSo() {
        val st = clipListState(mapOf("a" to "1"), true, true, true, true, "12:40", emptyMap(), listOf("a"), false, null)
        assertEquals("Sent before this update", st.words); assertEquals("Update the PC", st.key)
    }

    @Test fun allClipsOfASentListGoneIsStillSomethingToSend() {
        val old = clipListState(emptyMap(), true, true, true, true, "12:40", mapOf("a" to "1", "b" to "2"), listOf("a", "b"), false, null)
        assertEquals("The PC has an older list · 2 changes", old.words); assertEquals("Update the PC", old.key)
        val gone = clipListState(emptyMap(), true, true, true, true, "12:45", emptyMap(), emptyList(), false, null)
        assertEquals("The PC has your latest clip list · no clips", gone.words)
    }

    @Test fun aSentRecordingWithNoClipsLeftKeepsItsListLine() {
        val (sessions, rest) = listSessions(listOf(recA.copy(clips = emptyList())), obs, emptyMap(), "Me")
        fun has(sent: Set<String>) = listLines(sessions, rest, { true }, ListFilter(), { false }, true, sent = sent).any { it is Line.SendLine && it.s.id == fileA }
        assertTrue(has(setOf(fileA))); assertFalse("never sent and empty: nothing", has(emptySet()))
    }
}
