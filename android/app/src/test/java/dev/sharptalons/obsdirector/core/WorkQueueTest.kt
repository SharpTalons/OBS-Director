package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.WorkState.DONE
import dev.sharptalons.obsdirector.core.WorkState.NEEDS_YOU
import dev.sharptalons.obsdirector.core.WorkState.STOPPED
import dev.sharptalons.obsdirector.core.WorkState.WAITING
import dev.sharptalons.obsdirector.core.WorkState.WORKING
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Queue page's lines, worked out from what the app knows. */
class WorkQueueTest {
    private val now = 1_800_000_000_000L
    private fun job(id: String, state: String, clip: String = id, progress: Double = 0.0, kind: String = "", code: String = "", created: Long = now,
                    order: Int? = null, reason: String = "") =
        VideoJob(id, "a.mkv", clip, 1, "Clip $id", "Ama", "", state, progress, "", "", created, kind, order, errorCode = code, reason = reason, doneAt = created)
    private fun fact(name: String) = ClipFact(name, "Sunday 20 December · 10:00", now, "a.mkv", 60.0)
    private val clips = listOf("1", "2", "3", "4", "5").associateWith { fact("Clip $it") }
    private fun input(vararg jobs: VideoJob) = WorkInput(now = now, jobs = jobs.toList(), clips = clips, app = PcApp(true, false))
    private fun one(i: WorkInput) = WorkQueue.tasks(i).single()

    @Test fun `each state of a video job has its section, words and key`() {
        val working = one(input(job("1", "cutting", progress = 0.45)))
        assertEquals(listOf(WORKING, 45, "Clip 1", WorkKind.EXTRACT), listOf(working.state, working.percent, working.name, working.kind))
        assertEquals("In the queue · next", one(input(job("1", "waiting"))).why)
        assertEquals("In the queue · paused", one(input(job("1", "paused"))).why)
        val failed = one(input(job("1", "failed", code = "save_failed")))
        assertEquals(listOf(NEEDS_YOU, WorkKey.TRY_AGAIN), listOf(failed.state, failed.action))
        // asking again would end the same way: no key
        assertNull(one(input(job("1", "failed", code = "no_sound"))).action)
        assertNull(one(input(job("1", "missing", code = "recording_missing"))).action)
        assertEquals(WorkKey.TRY_AGAIN, one(input(job("1", "missing", reason = "video"))).action)
        val stopped = one(input(job("1", "cancelled")))
        assertEquals(listOf(STOPPED, WorkKey.DO_IT), listOf(stopped.state, stopped.action))
        assertTrue(WorkQueue.tasks(input(job("1", "done"))).isEmpty())
        assertEquals(WorkKind.PHONE_COPY, one(input(job("1", "waiting", kind = "phone"))).kind)
        assertEquals(WorkKind.PIECE, one(input(job("1", "waiting", kind = "piece"))).kind)
        // a clip deleted on this phone says nothing
        assertTrue(WorkQueue.tasks(input(job("1", "failed")).copy(deleted = setOf("1"))).isEmpty())
    }

    @Test fun `syncs, saves, lining up, waveforms, files and lists`() {
        fun sync(state: String, error: String = "", token: String = "t") = ObsRecordingSync("a.mkv", state, 50, 100, token = token, error = error)
        fun of(s: ObsRecordingSync, change: (WorkInput) -> WorkInput = { it }) = one(change(WorkInput(now = now, syncs = mapOf("a.mkv" to s))))
        val fetching = of(sync(Sync.FETCHING))
        assertEquals(listOf(WORKING, 50, true), listOf(fetching.state, fetching.percent, fetching.cancel))
        assertEquals("Paused while you listen", of(sync(Sync.WANTED)) { it.copy(syncPaused = "listening") }.why)
        assertEquals(Cause.MONITORING, of(sync(Sync.WANTED)) { it.copy(syncPaused = "listening") }.cause)
        assertEquals("Saves when the PC is back", of(sync(Sync.WANTED)) { it.copy(connected = false) }.why)
        assertEquals(STOPPED, of(sync(Sync.GONE)).state)
        assertEquals("The PC no longer has its sound", of(sync(Sync.GONE)).why)
        assertEquals(WorkKey.TRY_AGAIN, of(sync(Sync.FAILED, "verify_failed")).action)
        assertTrue(WorkQueue.tasks(WorkInput(now = now, syncs = mapOf("a.mkv" to sync(Sync.SYNCED)))).isEmpty())
        val save = one(WorkInput(now = now, aacFailed = mapOf("a.mkv" to "no_audio")))
        assertEquals(listOf("That recording has no sound to save.", null), listOf(save.why, save.action))
        val room = one(WorkInput(now = now, swaps = mapOf("s" to SessionSwap.State.NoRoom(40))))
        assertEquals(listOf(NEEDS_YOU, Cause.ROOM, WorkKey.TRY_AGAIN), listOf(room.state, room.cause, room.action))
        val waves = one(WorkInput(now = now, drawWaits = "Waiting until you stop monitoring", monitoring = true))
        assertEquals(listOf(WAITING, Cause.MONITORING), listOf(waves.state, waves.cause))
        assertEquals("1 of 4 sessions drawn", one(WorkInput(now = now, drawing = Waveforms.Progress(1, 4))).why)
        val others = WorkQueue.tasks(WorkInput(now = now, exporting = true, checking = true, busy = setOf("logsave"), sending = setOf("a.mkv"),
            failedLists = mapOf("b.mkv" to "The PC couldn't save it.")))
        assertEquals(listOf("Saving the log", "Exporting a video", "Getting your recordings back", "a", "b"), others.map { it.name })
        assertEquals(WorkKey.TRY_AGAIN, others.last().action)
    }

    @Test fun `captions say what holds them, and what can be done`() {
        fun of(s: CaptionState) = WorkQueue.tasks(WorkInput(now = now, clips = clips, captions = mapOf("1" to s)))
        val held = of(CaptionState.Waiting("Waiting until you stop monitoring", true, true)).single()
        assertEquals(listOf(Cause.MONITORING, WorkKey.GENERATE_NOW, true), listOf(held.cause, held.action, held.cancel))
        assertTrue(of(CaptionState.Waiting("Next, after Clip 4", asked = true)).single().first)
        assertEquals(NEEDS_YOU, of(CaptionState.Waiting("Its audio isn't on this phone. Captions start when it arrives.")).single().state)
        assertNull(of(CaptionState.Failed(CaptionNative.CANT_RUN)).single().action)
        assertEquals(WorkKey.SETTINGS, of(CaptionState.NoModel()).single().action)
        assertEquals(Cause.WIFI, of(CaptionState.NoModel(why = "Not on Wi-Fi")).single().cause)
        // no speech is said for a day only
        assertTrue(of(CaptionState.NoSpeech).isEmpty())
        val quiet = WorkQueue.tasks(WorkInput(now = now, clips = clips, captions = mapOf("1" to CaptionState.NoSpeech), noSpeechAt = mapOf("1" to now - 1000))).single()
        assertEquals(listOf(STOPPED, "No speech found", WorkKey.DO_IT), listOf(quiet.state, quiet.why, quiet.action))
        val cancelled = WorkQueue.tasks(WorkInput(now = now, clips = clips, captions = mapOf("1" to CaptionState.Off), captionStopped = setOf("1"))).single()
        assertEquals("Captions cancelled", cancelled.why)
    }

    @Test fun `one cause shared by several is said once`() {
        val stream = WorkQueue.tasks(input(job("1", "waiting"), job("2", "waiting"), job("3", "waiting")).copy(app = PcApp(true, true, "stream")))
        val card = WorkQueue.fold(WorkQueue.section(stream, WAITING)).single()
        assertEquals("3 videos wait: OBS is streaming", card.title)
        assertNull(card.act)
        val captions = WorkQueue.tasks(WorkInput(now = now, clips = clips, captions = (1..3).associate {
            "$it" to CaptionState.Waiting("Waiting until you stop monitoring", true, true) }))
        val held = WorkQueue.fold(captions).single()
        assertEquals("3 wait: you are monitoring", held.title)
        assertEquals(WorkKey.GENERATE_NOW, held.act)
        // one alone is a plain row with its own words
        assertEquals("", WorkQueue.fold(listOf(captions.first())).single().title)
        val short = WorkQueue.tasks(WorkInput(now = now, noRoom = mapOf("a.mkv|1" to (700L shl 20), "a.mkv|2" to (500L shl 20)), clips = clips))
        val room = WorkQueue.fold(short, freeBytes = 0, keptBytes = 0).single()
        assertTrue(room.title, room.title.startsWith("2 need 1.3 GB more room"))
        assertEquals(WorkKey.FREE_SPACE, room.act)
    }

    @Test fun `the steps of one clip are one row`() {
        val i = input(job("1", "done")).copy(coming = mapOf("a.mkv|1" to PhoneVideos.Coming("Downloading", 0.3f)),
            captions = mapOf("1" to CaptionState.Waiting("Waiting for a video to arrive", true)))
        val row = one(i)
        assertEquals(listOf("Extracting", "Sending", "Captions"), row.steps.map { it.words })
        assertEquals(listOf(true, false, false), row.steps.map { it.done })
        assertEquals(listOf(false, true, false), row.steps.map { it.current })
        assertEquals(30, row.steps[1].percent)
        assertEquals(listOf("send:a.mkv|1", WORKING), listOf(row.id, row.state))
        // another clip's work stays its own row
        assertEquals(2, WorkQueue.tasks(i.copy(captions = mapOf("2" to CaptionState.Making(5)))).size)
    }

    @Test fun `a session's lining up joins its one clip's row, and done is newest first`() {
        val own = mapOf("1" to fact("Clip 1").copy(entry = "session-1"), "2" to fact("Clip 2").copy(entry = "session-1"))
        val i = WorkInput(now = now, clips = own, captions = mapOf("1" to CaptionState.Waiting("Waiting for the export to finish")),
            swaps = mapOf("session-1" to SessionSwap.State.Working(40)))
        val row = one(i)
        assertEquals(listOf("Lining up", "Captions"), row.steps.map { it.words })
        // two clips of that session: it stands on its own
        assertEquals(3, WorkQueue.tasks(i.copy(captions = i.captions + ("2" to CaptionState.Making(5)))).size)
        val done = listOf(WorkQueue.Past("a", "CAPTIONS", "old", at = now - 5000), WorkQueue.Past("b", "EXTRACT", "older", at = now - 9000),
            WorkQueue.Past("c", "CAPTIONS", "new", at = now - 1000)).map { WorkQueue.task(it)!! }
        assertEquals(listOf("new", "old", "older"), WorkQueue.section(done, DONE).map { it.name })
    }

    @Test fun `the chip's number is the one the line begins with`() {
        fun task(id: String, state: WorkState) = Task(id, WorkKind.EXTRACT, id, state = state)
        val needs = listOf(task("a", NEEDS_YOU), task("b", NEEDS_YOU), task("c", WORKING))
        assertEquals(2 to true, Work.countsOf(needs))
        assertTrue(WorkQueue.headline(needs).startsWith("2 need you."))
        assertEquals(2 to false, Work.countsOf(listOf(task("c", WORKING), task("d", WAITING), task("e", DONE))))
    }

    @Test fun `a video coming says its percent once`() {
        fun why(words: String, fraction: Float?) = one(input().copy(coming = mapOf("a.mkv|1" to PhoneVideos.Coming(words, fraction))))
        assertEquals("" to 60, why("Coming to the phone · 60%", 0.6f).let { it.why to it.percent })
        assertEquals("The PC is making a phone copy", why("Phone copy 40%", 0.4f).why)
        assertEquals("Coming to the phone · 12 MB", why("Coming to the phone · 12 MB", null).why)
    }

    @Test fun `a session's row has a name a person knows`() {
        fun row(file: String, sessions: Map<String, Pair<String, Long>> = emptyMap()) =
            one(WorkInput(now = now, sessions = sessions, syncs = mapOf(file to ObsRecordingSync(file, Sync.GONE))))
        val date = "Sunday 13 December · 10:00"
        // named only by when it began: the date and time, once
        assertEquals(date to "", row("2026-12-13 10-00-00.mkv", mapOf("2026-12-13 10-00-00.mkv" to (date to now))).let { it.name to it.session })
        val unknown = row("2026-12-13 10-00-00.mkv")
        assertTrue(unknown.name, unknown.name.endsWith("10:00") && unknown.session.isEmpty())
        // a name of its own stays, with when it was under it
        assertEquals("Harvest service" to date, row("Harvest service.mkv", mapOf("Harvest service.mkv" to (date to now))).let { it.name to it.session })
    }

    @Test fun `under a shared reason the rows don't say it again`() {
        val stream = WorkQueue.tasks(input(job("1", "waiting"), job("2", "waiting")).copy(app = PcApp(true, true, "stream")))
        assertEquals("", WorkQueue.underCause(stream.first(), false))
        val away = WorkQueue.tasks(input(job("1", "waiting"), job("2", "waiting")).copy(connected = false, asOf = "10:42")).first()
        assertEquals("As of 10:42" to "", WorkQueue.underCause(away, false) to WorkQueue.underCause(away, true))
        val short = WorkQueue.tasks(WorkInput(now = now, noRoom = mapOf("a.mkv|1" to (700L shl 20)), clips = clips)).single()
        assertTrue(WorkQueue.underCause(short, false).startsWith("Needs "))
    }

    @Test fun `the top line says the whole state`() {
        assertEquals("All done.", WorkQueue.headline(emptyList()))
        fun task(id: String, state: WorkState, left: Long? = null, cause: Cause? = null, kind: WorkKind = WorkKind.EXTRACT) =
            Task(id, kind, id, state = state, left = left, cause = cause)
        assertEquals("2 need you.", WorkQueue.headline(listOf(task("a", NEEDS_YOU), task("b", NEEDS_YOU))))
        val list = listOf(task("a", WORKING, 100), task("b", WAITING, 200), task("c", WAITING, 60, kind = WorkKind.CAPTIONS))
        assertEquals("1 working, 2 waiting. About 5 min left.", WorkQueue.headline(list))
        // while one has no figure, or is held back, it is the least it can be; none known, none said
        assertEquals("1 working, 1 waiting. At least 2 min left.", WorkQueue.headline(listOf(task("a", WORKING, 100), task("b", WAITING))))
        assertEquals("1 waiting. At least 2 min left.", WorkQueue.headline(listOf(task("a", WAITING, 100, Cause.STREAM))))
        assertEquals("2 waiting.", WorkQueue.headline(listOf(task("a", WAITING), task("b", WAITING))))
        assertEquals("1 needs you.", WorkQueue.headline(listOf(task("a", NEEDS_YOU), task("d", DONE))))
    }

    @Test fun `time left comes only from speed measured twice`() {
        var had = WorkQueue.measured(emptyList(), WorkKind.EXTRACT, 60.0, 30.0)
        val t = Task("a", WorkKind.EXTRACT, "a", state = WORKING, percent = 50, units = 120.0)
        assertNull(WorkQueue.left(t, WorkQueue.speed(had)))
        had = WorkQueue.measured(had, WorkKind.EXTRACT, 60.0, 30.0)
        assertEquals(30L, WorkQueue.left(t, WorkQueue.speed(had)))
        // the middle of the last five: one slow run doesn't move it
        for (took in listOf(30.0, 30.0, 3000.0)) had = WorkQueue.measured(had, WorkKind.EXTRACT, 60.0, took)
        assertEquals(0.5, WorkQueue.speed(had)!!, 0.001)
        assertEquals(5, had.size)
        // never a wild one
        assertNull(WorkQueue.left(t.copy(units = 1e9), 1.0))
        // bytes a second for a sync, of what is still to come
        val sync = Task("s", WorkKind.SYNC, "s", state = WORKING, percent = 90, units = 1000.0)
        assertEquals(10L, WorkQueue.left(sync, WorkQueue.speed(listOf(100.0, 100.0))))
    }

    @Test fun `a passing failure is tried again once`() {
        val i = WorkInput(now = now, connected = false, syncs = mapOf("a.mkv" to ObsRecordingSync("a.mkv", Sync.FAILED, error = "timeout")))
        val waits = one(i)
        assertEquals(listOf(WAITING, Cause.PC_AWAY, null), listOf(waits.state, waits.cause, waits.action))
        assertTrue(waits.why, waits.why.endsWith("Tries again by itself when the PC is connected."))
        assertTrue(WorkQueue.retries(WorkQueue.failures(i), emptySet(), connected = false, online = true, unmetered = true).isEmpty())
        assertEquals(listOf("sync:a.mkv"), WorkQueue.retries(WorkQueue.failures(i), emptySet(), true, true, true).map { it.id })
        // once: after that it needs the person, and says it was tried
        assertTrue(WorkQueue.retries(WorkQueue.failures(i), setOf("sync:a.mkv"), true, true, true).isEmpty())
        val again = one(i.copy(connected = true, tried = setOf("sync:a.mkv")))
        assertEquals(listOf(NEEDS_YOU, WorkKey.TRY_AGAIN), listOf(again.state, again.action))
        assertTrue(again.why.startsWith(TRIED))
        // what would fail the same way is never tried by itself
        assertTrue(WorkQueue.failures(WorkInput(aacFailed = mapOf("a.mkv" to "no_audio"), syncs = mapOf("b.mkv" to ObsRecordingSync("b.mkv", Sync.FAILED, error = "write_failed")))).isEmpty())
        // a download that lost the internet waits for it
        val lost = WorkInput(downloads = listOf(Download("british", "Captions model", CaptionModel.State(why = "The connection was lost"), 10)))
        assertEquals(1, WorkQueue.retries(WorkQueue.failures(lost), emptySet(), false, true, false).size)
        assertTrue(WorkQueue.retries(WorkQueue.failures(lost), emptySet(), true, false, false).isEmpty())
    }

    @Test fun `with the PC away its last jobs stay, dimmed and never as running`() {
        val t = one(input(job("1", "cutting", progress = 0.5)).copy(connected = false, asOf = "10:42"))
        assertEquals(listOf(WAITING, true, "As of 10:42", null), listOf(t.state, t.dim, t.why, t.percent))
        val two = WorkQueue.tasks(input(job("1", "cutting"), job("2", "waiting")).copy(connected = false, asOf = "10:42"))
        val card = WorkQueue.fold(two).single()
        assertEquals("2 videos wait: the PC isn't connected" to WorkKey.CONNECT, card.title to card.act)
    }

    @Test fun `the PC's order is the page's order`() {
        val tasks = WorkQueue.tasks(input(job("1", "waiting", created = now - 3), job("2", "waiting", created = now - 2), job("3", "waiting", order = 1)))
        assertEquals(listOf("3", "1", "2"), WorkQueue.section(tasks, WAITING).map { it.clipId })
        val captions = WorkQueue.tasks(WorkInput(now = now, clips = clips, captionOrder = listOf("3", "1"),
            captions = listOf("1", "3").associateWith { CaptionState.Waiting("Waiting for the export to finish") }))
        assertEquals(listOf("3", "1"), WorkQueue.section(captions, WAITING).map { it.clipId })
    }

    @Test fun `what is finished or switched off is kept, a day and at most a hundred`() {
        val before = input(job("1", "cutting")).copy(syncs = mapOf("b.mkv" to ObsRecordingSync("b.mkv", Sync.WANTED)),
            captions = mapOf("2" to CaptionState.Making(50)))
        val after = input(job("1", "done")).copy(syncs = mapOf("b.mkv" to ObsRecordingSync("b.mkv", Sync.NONE)),
            captions = mapOf("2" to CaptionState.Ready(Captions("2", "en", 0, 1, emptyList()))))
        val past = WorkQueue.finished(before, after)
        assertEquals(listOf("job:1" to "DONE", "sync:b.mkv" to "STOPPED", "cap:2" to "DONE"), past.map { it.id to it.state })
        // taken off the list: that isn't the person switching a sync off
        assertTrue(WorkQueue.finished(before, after.copy(hiddenObs = setOf("b.mkv"), jobs = before.jobs, captions = before.captions)).isEmpty())
        val many = (1..150).map { WorkQueue.Past("p$it", "EXTRACT", "n", at = now - it) } + WorkQueue.Past("old", "EXTRACT", "n", at = now - 25 * 3_600_000L)
        val kept = WorkQueue.keep(emptyList(), many, now)
        assertEquals(100, kept.size)
        assertEquals("p1", kept.first().id)
        assertTrue(kept.none { it.id == "old" })
        assertEquals(DONE, WorkQueue.task(past.first())!!.state)
    }
}
