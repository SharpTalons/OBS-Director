package dev.sharptalons.obsdirector.core

import dev.sharptalons.obsdirector.core.WorkState.DONE
import dev.sharptalons.obsdirector.core.WorkState.NEEDS_YOU
import dev.sharptalons.obsdirector.core.WorkState.WAITING
import dev.sharptalons.obsdirector.core.WorkState.WORKING
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Queue page decides: one retry, what is kept, what is dismissed, time left, the PC going and coming. */
class WorkBrainTest {
    private val start = 1_800_000_000_000L
    /** what is on the phone's disk: it stays when the app is closed */
    private class Disk : WorkBrain.Store {
        var text: String? = null
        val speeds = HashMap<String, String>()
        override fun read() = text
        override fun write(text: String) { this.text = text }
        override fun speeds(kind: String) = speeds[kind].orEmpty()
        override fun keepSpeeds(kind: String, text: String) { speeds[kind] = text }
    }
    private val disk = Disk()
    private var brain = WorkBrain(disk)
    private fun restart() { brain = WorkBrain(disk) }
    private fun look(i: WorkInput, looked: Boolean = true) = brain.look(i, true, true, looked) { "10:42" }

    private val clips = (1..3).associate { "$it" to ClipFact("Clip $it", "Sunday", start, "a.mkv", 60.0) }
    private fun failedSync(at: Long = start, updated: Long = 5) =
        WorkInput(now = at, syncs = mapOf("a.mkv" to ObsRecordingSync("a.mkv", Sync.FAILED, error = "timeout", updatedAt = updated)))
    private fun job(id: String, state: String, progress: Double = 0.0, done: Long = start, code: String = "") =
        VideoJob(id, "a.mkv", id, 1, "t", "Ama", "", state, progress, "", "", start, doneAt = done, errorCode = code)
    private fun jobs(at: Long, vararg j: VideoJob) = WorkInput(now = at, jobs = j.toList(), clips = clips, app = PcApp(true, false))

    @Test fun `a passing failure is tried once, also when the app is closed and opened again and again`() {
        assertEquals(listOf("sync:a.mkv"), look(failedSync()).again.map { it.id })
        // noted on disk before it is made
        assertTrue(disk.text!!.contains("sync:a.mkv"))
        repeat(3) {
            restart()
            val out = look(failedSync())
            assertTrue(out.again.isEmpty())
            assertEquals(NEEDS_YOU, out.tasks.single().state)
        }
    }

    @Test fun `not tried again after Cancel`() {
        brain.cancelled("sync:a.mkv")
        assertTrue(look(failedSync()).again.isEmpty())
        restart()
        assertTrue(look(failedSync()).again.isEmpty())
    }

    @Test fun `not tried again after Dismiss, and the row stays away`() {
        // (offline, it waits for the PC: it can't be dismissed yet; once tried and failed it can)
        look(failedSync())
        val failed = look(failedSync()).tasks.single()
        brain.dismiss(listOf(failed))
        disk.text = disk.text!!.replace("\"tried\":[\"sync:a.mkv\"]", "\"tried\":[]")
        restart()
        val out = look(failedSync())
        assertTrue(out.again.isEmpty())
        assertTrue(out.tasks.isEmpty())
    }

    @Test fun `the person's own Try again is a new try, with its own one retry`() {
        look(failedSync())
        brain.pressedAgain("sync:a.mkv")
        assertEquals(1, look(failedSync(updated = 9)).again.size)
    }

    @Test fun `a dismissed row stays away over a restart, and shows anew when the work fails anew or is tried anew`() {
        val failed = jobs(start, job("1", "failed", done = 100, code = "save_failed"))
        val undo = brain.dismiss(look(failed).tasks)
        assertTrue(look(failed).tasks.isEmpty())
        assertEquals(0 to false, Work.countsOf(look(failed).tasks))
        restart()
        // the list comes a while after the start: nothing listed yet forgets nothing
        look(jobs(start))
        assertTrue(look(failed).tasks.isEmpty())
        // the same job failing again
        assertEquals(NEEDS_YOU, look(jobs(start, job("1", "failed", done = 200, code = "save_failed"))).tasks.single().state)
        // tried anew, then failing with the very same stamp: shown
        brain.dismiss(look(failed).tasks)
        assertEquals(WAITING, look(jobs(start, job("1", "waiting"))).tasks.single().state)
        assertEquals(1, look(failed).tasks.size)
        undo()
    }

    @Test fun `a video that fails again with the same words shows, though the last one was dismissed`() {
        fun failed(at: Long) = WorkInput(now = start + at, clips = clips,
            sendFailed = mapOf("a.mkv|1" to SendFailure("The video didn't come whole. Try again.", false, true, "j", "720", "t", 1, at = start + at)))
        brain.dismiss(look(failed(1)).tasks)
        assertTrue(look(failed(1)).tasks.isEmpty())
        restart()
        // after a restart the kept line is still the dismissed one
        assertTrue(look(WorkInput(now = start + 2, clips = clips)).tasks.isEmpty())
        assertTrue(look(failed(1)).tasks.isEmpty())
        assertEquals(1, look(failed(5)).tasks.size)
    }

    @Test fun `Undo brings a dismissed row back`() {
        val failed = jobs(start, job("1", "failed"))
        val undo = brain.dismiss(look(failed).tasks)
        assertTrue(look(failed).tasks.isEmpty())
        undo()
        assertEquals(1, look(failed).tasks.size)
    }

    @Test fun `Done is kept a day, and over a restart`() {
        look(jobs(start, job("1", "cutting")))
        look(jobs(start + 1000, job("1", "done")))
        restart()
        val hour = 3_600_000L
        assertEquals(listOf(DONE), look(jobs(start + 23 * hour)).tasks.map { it.state })
        assertTrue(look(jobs(start + 25 * hour)).tasks.isEmpty())
        restart()
        assertTrue(look(jobs(start + 25 * hour)).tasks.isEmpty())
    }

    @Test fun `time left comes only from runs that were measured, never from a guess`() {
        fun run(id: String, from: Long) {
            look(jobs(from, job(id, "cutting")), looked = false)
            look(jobs(from + 30_000, job(id, "done")), looked = false)
        }
        fun left() = look(jobs(start + 900_000, job("3", "cutting", 0.5))).tasks.first { it.id == "job:3" }.left
        assertNull(left())
        run("1", start)
        assertNull(left())
        run("2", start + 60_000)
        // 30 s of work for 60 s of clip, half done
        assertEquals(15L, left())
        // one first seen half way says nothing about speed
        val had = disk.speeds.getValue("EXTRACT")
        brain.look(jobs(start + 1_000_000, job("9", "cutting", 0.6)), true, true)
        look(jobs(start + 1_001_000, job("9", "done")))
        assertEquals(had, disk.speeds.getValue("EXTRACT"))
        // unseen, it isn't worked out at all
        assertNull(look(jobs(start, job("3", "cutting", 0.5)), looked = false).tasks.first { it.id == "job:3" }.left)
    }

    @Test fun `the PC going away leaves its last jobs, and coming back takes its word`() {
        assertEquals(WORKING, look(jobs(start, job("1", "cutting", 0.5), job("2", "waiting"))).tasks.first().state)
        // a lost connection: the app's own list is emptied
        val away = look(jobs(start + 60_000).copy(connected = false)).tasks
        assertEquals(listOf(WAITING, WAITING), away.map { it.state })
        assertTrue(away.all { it.dim && it.why == "As of 10:42" })
        val back = look(jobs(start + 120_000, job("1", "done"), job("2", "cutting"))).tasks
        assertEquals(listOf("job:2" to WORKING, "done:job:1" to DONE), back.map { it.id to it.state })
        assertTrue(back.none { it.dim })
    }

    @Test fun `unseen, only a beginning, an end or a failure wakes it`() = runBlocking {
        val looked = MutableStateFlow(false)
        val raw = MutableStateFlow("1%")
        val quiet = MutableStateFlow("begun")
        val got = ArrayList<String>()
        val job = launch { Work.woken(looked, raw, quiet).take(3).toList(got) }
        repeat(5) { yield() }
        raw.value = "2%"
        repeat(5) { yield() }
        assertEquals(listOf("begun"), got)
        looked.value = true
        repeat(5) { yield() }
        raw.value = "3%"
        job.join()
        assertEquals(listOf("begun", "2%", "3%"), got)
    }
}
