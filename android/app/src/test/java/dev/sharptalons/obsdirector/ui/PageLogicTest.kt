package dev.sharptalons.obsdirector.ui

import dev.sharptalons.obsdirector.core.AudioSeg
import dev.sharptalons.obsdirector.core.Clip
import dev.sharptalons.obsdirector.core.ObsRecording
import dev.sharptalons.obsdirector.core.ObsSpan
import dev.sharptalons.obsdirector.core.Recording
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
        assertTrue("Extract video again stays reachable", ch.again)
        val f = videoCard(off.copy(job = "failed", error = "the recording ended early"))!!
        assertEquals("the recording ended early", f.line); assertEquals(VideoAct.EXTRACT_AGAIN, f.act); assertEquals("Extract video again", f.buttonName)
        assertEquals(VideoAct.ASK, videoCard(off.copy(job = "failed", controller = false))!!.act)
        assertTrue(videoCard(off.copy(job = "missing"))!!.line.startsWith("The PC can't find this recording"))
        val x = videoCard(off.copy(job = "cutting", progress = 0.45))!!
        assertEquals("45%", x.percent); assertEquals(0.45f, x.extracted, 0.001f); assertNull(x.button)
        assertEquals("Extracts after the service", videoCard(off.copy(job = "waiting", after = true))!!.title)
        assertEquals("Comes to this phone when it's ready", videoCard(off.copy(job = "waiting", wanted = true))!!.line)
        val r = videoCard(off.copy(job = "done"))!!
        assertEquals(VideoAct.DOWNLOAD, r.act); assertEquals("Download extracted video to this phone", r.buttonName)
        assertNull("a listener can't bring it to a phone", videoCard(off.copy(job = "done", controller = false))!!.button)
        val p = videoCard(off.copy(onPhone = true, quality = "1080", bytes = 84_000_000))!!
        assertEquals("1080p · 84 MB", p.line); assertNull(p.button); assertEquals(1f, p.toPhone, 0f)
        assertTrue("the clip changed since the PC's video", videoCard(off.copy(job = "done", onPhone = true, jobOutdated = true))!!.again)
        assertFalse("nothing to do again while it runs", videoCard(off.copy(job = "cutting", onPhone = true, jobOutdated = true))!!.again)
    }

    @Test fun theRowsStatusLine() {
        assertEquals("No video yet" to VideoTone.PLAIN, rowStatus(videoCard(off), true))
        assertEquals("Extracting 64%" to VideoTone.BLUE, rowStatus(videoCard(off.copy(job = "cutting", progress = 0.64)), true))
        assertEquals("Video on this phone" to VideoTone.OK, rowStatus(videoCard(off.copy(onPhone = true)), true))
        assertEquals("Didn't work" to VideoTone.RED, rowStatus(videoCard(off.copy(job = "failed")), true))
        assertEquals("Sound changed" to VideoTone.AMBER, rowStatus(videoCard(off.copy(onPhone = true, soundChanged = true)), true))
        assertEquals("Ready on the PC" to VideoTone.OK, rowStatus(videoCard(off.copy(job = "done")), true))
        assertEquals("Waiting on the PC" to VideoTone.PLAIN, rowStatus(videoCard(off.copy(job = "waiting")), true))
        assertEquals("After the service" to VideoTone.PLAIN, rowStatus(videoCard(off.copy(job = "waiting", after = true)), true))
        assertEquals("Comes when it's ready" to VideoTone.PLAIN, rowStatus(videoCard(off.copy(wanted = true)), true))
        assertEquals("Downloading" to VideoTone.BLUE, rowStatus(videoCard(off.copy(downloading = true)), true))
        assertEquals("Not in an OBS recording" to VideoTone.AMBER, rowStatus(null, false))
        assertNull(rowStatus(null, true))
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
        assertEquals("Choppy sound" to VideoTone.AMBER, rowStatus(videoCard(off), true, choppy = true))
        assertEquals("Choppy sound" to VideoTone.AMBER, rowStatus(null, false, choppy = true))
        assertEquals("Extracting 45%" to VideoTone.BLUE, rowStatus(videoCard(off.copy(job = "cutting", progress = 0.45)), true, choppy = true))
        assertEquals("Video on this phone" to VideoTone.OK, rowStatus(videoCard(off.copy(onPhone = true)), true, choppy = true))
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
    private fun dayOf(at: Long) = "D" + ((at - (t0 - 10 * day)) / day)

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
        val lines = listLines(sessions, rest, { true }, ListFilter(), { false }, true, ::dayOf)
        val keys = lines.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        // the loose clip made after the service comes first on its day, then the service; older days follow
        assertEquals(listOf("day-" + dateKey(t0), "clip-|session-2026-12-20-1130|l1", "head-$fileA"), keys.take(3))
        assertEquals(listOf("sound-$fileA", "send-$fileA"), keys.subList(3, 5))
        assertTrue(keys.indexOf("end-$fileA") > keys.indexOf("clip-$fileA|${recA.file}|a3"))
        assertEquals(listOf("day-" + dateKey(t0 - 7 * day), "head-$fileB"), keys.subList(keys.indexOf("end-$fileA") + 1, keys.indexOf("end-$fileA") + 3))
        // the kept session without clips: its sound and what to do, no clip list line
        val k = keys.indexOf("head-${kept.file}")
        assertEquals(listOf("sound-${kept.file}", "none-${kept.file}", "end-${kept.file}"), keys.subList(k + 1, k + 4))
    }

    @Test fun aKeptSessionKeepsItsClipsUnderIt() {
        val withClips = kept.copy(clips = listOf(clip("k2", 2, 900_000, 960_000, made = t0 - 8 * day), clip("k1", 1, 300_000, 360_000, made = t0 - 8 * day)))
        val noSound = Recording("session-x", t0 - 9 * day, 600_000, session = true, clips = listOf(clip("n1", 0, 1000, 2000, "No sound", made = t0 - 9 * day)))
        val (sessions, rest) = listSessions(listOf(recA, withClips, noSound), obs.take(1), emptyMap(), "Me")
        val k = sessions.single { it.id == kept.file }
        assertEquals(listOf("k1", "k2"), k.clips.map { it.c.id }); assertEquals(listOf(1, 2), k.clips.map { it.n })
        assertTrue("an entry with no sound keeps its clips loose", rest.any { it.c.id == "n1" } && sessions.none { it.id == "session-x" })
        assertTrue(rest.none { it.r.file == kept.file })
        val keys = listLines(sessions, rest, { true }, ListFilter(), { false }, true, ::dayOf).map { it.key }
        val h = keys.indexOf("head-${kept.file}")
        assertEquals(listOf("sound-${kept.file}", "clip-${kept.file}|${kept.file}|k1", "clip-${kept.file}|${kept.file}|k2", "end-${kept.file}"), keys.subList(h + 1, h + 5))
        assertTrue(isKeptSession(withClips)); assertFalse(isKeptSession(noSound)); assertTrue(isKeptSession(kept))
    }

    @Test fun daysOfTheSameNameYearsApartDontClash() {
        val year = 365L * day
        val old = recB.copy(file = "old", startedAt = t0 - year * 7, obs = listOf(ObsSpan("old.mkv", 0, 1000, 0)))
        val (sessions, rest) = listSessions(listOf(recA, old), obs + ObsRecording("old.mkv", t0 - year * 7, 1000, false), emptyMap(), "Me")
        val keys = listLines(sessions, rest, { true }, ListFilter(), { false }, true, { "Sunday 20 Dec" }).map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun aFoldedSessionShowsOnlyItsSound() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        val lines = listLines(sessions, rest, { it != fileA }, ListFilter(), { false }, true, ::dayOf)
        val h = lines.indexOfFirst { it.key == "head-$fileA" }
        assertFalse((lines[h] as Line.Head).open)
        assertEquals(listOf("strip-$fileA", "end-$fileA"), lines.subList(h + 1, h + 3).map { it.key })
        assertTrue(lines.none { it is Line.Row && it.s?.id == fileA })
    }

    @Test fun aListenerIsToldWhoGetsVideos() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        assertTrue(listLines(sessions, rest, { true }, ListFilter(), { false }, false, ::dayOf).any { it.key == "only-$fileA" })
        assertTrue(listLines(sessions, rest, { true }, ListFilter(), { false }, true, ::dayOf).none { it is Line.OnlyController })
    }

    @Test fun aSearchGivesAFlatListUnderDayAndSession() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        val lines = listLines(sessions, rest, { false }, ListFilter(query = "grace"), { false }, true, ::dayOf)
        assertEquals(listOf("D10 · Not in an OBS recording", "D10 · 2026-12-20 10-00-00", "D3 · 2026-12-13 10-00-00"),
            lines.filterIsInstance<Line.Group>().map { it.label })
        assertEquals(listOf("l1", "a2", "b1"), lines.filterIsInstance<Line.Row>().map { it.x.c.id })
        val count = lines.last() as Line.Count
        assertEquals(3, count.shown); assertEquals(5, count.total)
        assertTrue("no headers while searching", lines.none { it is Line.Head || it is Line.Day })
        assertEquals(fileA, lines.filterIsInstance<Line.Group>()[1].s?.id)
    }

    @Test fun theChipsFilterAndAllClearsThem() {
        val (sessions, rest) = listSessions(all, obs, emptyMap(), "Me")
        fun ids(f: ListFilter, video: (ListClip) -> Boolean = { false }) =
            listLines(sessions, rest, { true }, f, video, true, ::dayOf).filterIsInstance<Line.Row>().map { it.x.c.id }.sorted()
        assertEquals(listOf("a2"), ids(ListFilter(starred = true)))
        assertEquals(listOf("a3"), ids(ListFilter(video = true)) { it.c.id == "a3" })
        assertEquals(listOf("a1", "a2", "a3", "b1", "l1"), ids(ListFilter(note = true)))
        assertEquals(listOf("a2"), ids(ListFilter(tag = "Sermon")))
        assertEquals(listOf("a1"), ids(ListFilter(query = "clip 1", starred = false)).filter { it.startsWith("a") })
        assertFalse(ListFilter().on)
        assertTrue(listLines(sessions, rest, { true }, ListFilter(), { false }, true, ::dayOf).none { it is Line.Count })
        val none = listLines(sessions, rest, { true }, ListFilter(query = "zzz"), { false }, true, ::dayOf)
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
        val ids = listOf("a", "b")
        fun st(connected: Boolean = true, controller: Boolean = true, hasController: Boolean = true, canSend: Boolean = true,
               at: String? = null, n: Int = 0, sent: List<String> = emptyList(), me: String = "") = sendState(ids, connected, controller, hasController, canSend, at, n, sent, me)
        assertEquals(SendState("Connect to the PC to send the clip list.", "Send to the PC", "Send clip list to the PC", true, false), st(connected = false))
        assertTrue(st(controller = false, hasController = false).words.startsWith("Nobody can send clip lists"))
        assertTrue(st(controller = false, canSend = false).let { it.locked && it.words.startsWith("The booth hasn't let this phone") })
        assertEquals(SendState("On the PC. Sent at 11:27 with all 2 clips", "Send again", "Send the clip list again", false, true), st(at = "11:27", n = 2, sent = ids))
        assertEquals("On the booth, under your name. Sent at 11:27 with its 1 clip", st(controller = false, at = "11:27", n = 1, sent = ids).words)
        assertEquals("1 new clip since you sent it at 11:27", st(at = "11:27", n = 1, sent = listOf("a")).words)
        assertEquals("2 new clips since you sent it at 11:27", st(at = "11:27", n = 0, sent = emptyList()).words)
        assertEquals("Not sent yet. It goes beside the recording on the PC", st().words)
        assertEquals(SendState("The booth sees it under your name, Ama", "Send to the booth", "Send my clip list to the booth", false, false), st(controller = false, me = "Ama"))
    }

    // ---------------------------------------------------------------- choosing several

    @Test fun starAndTagOverTheChosen() {
        val a = clip("x", 1, 0, 1, star = true, tags = listOf("sermon")); val b = clip("y", 2, 0, 1, tags = listOf("Sermon", "worship"))
        assertTrue(starAll(listOf(a, b))); assertFalse(starAll(listOf(a)))
        assertEquals(true, tagOn(listOf(a, b), "SERMON")); assertNull(tagOn(listOf(a, b), "worship")); assertEquals(false, tagOn(listOf(a, b), "youth"))
    }
}
